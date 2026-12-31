# Windows PowerShell 5.1+ or PowerShell 7. Requires a real, explicitly selected Android TV.
# Repeatedly cold-starts only org.cleantv.launcher. Never selects HOME or reboots the TV.
[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$Cli,
    [Parameter(Mandatory)][string]$Serial,
    [Parameter(Mandatory)][string]$BoardRevision,
    [Parameter(Mandatory)][string]$OutputDirectory,
    [switch]$RestartLauncher
)
$ErrorActionPreference = 'Stop'
if (!$RestartLauncher) {throw 'Review the hardware protocol. Pass -RestartLauncher to allow five launches of the CleanTV activity.'}
$exe = (Resolve-Path -LiteralPath $Cli).Path
function Invoke-TVMeasurement {
    param([Parameter(Mandatory)][string]$AndroidCommand)
    $response = & $exe shell -s $Serial --command $AndroidCommand --yes
    if ($LASTEXITCODE) {throw "Unable to collect $AndroidCommand"}
    return ($response -join [Environment]::NewLine | ConvertFrom-Json)
}
function Read-TVNumber {
    param([string]$Raw,[string]$Pattern)
    $match = [regex]::Match($Raw,$Pattern)
    if ($match.Success) {return [int64]$match.Groups[1].Value}
    return $null
}
$qemu = Invoke-TVMeasurement 'getprop ro.kernel.qemu'
$bootQemu = Invoke-TVMeasurement 'getprop ro.boot.qemu'
$model = Invoke-TVMeasurement 'getprop ro.product.model'
$features = Invoke-TVMeasurement 'pm list features'
if ($qemu -eq '1' -or $bootQemu -eq '1' -or $model -match '(?i)emulator|android sdk built|sdk_gphone' -or $Serial -like 'emulator-*') {
    throw 'Emulator refused. Physical TV measurements only.'
}
if ($features -notmatch 'android\.(software\.leanback|hardware\.type\.television)') {throw 'TV features not confirmed'}
if (!(Invoke-TVMeasurement 'pm path org.cleantv.launcher').StartsWith('package:')) {throw 'Install and test CleanTV manually first'}
if ([string]::IsNullOrWhiteSpace($BoardRevision)) {throw 'Record the verified board revision first'}
$dir=Join-Path $OutputDirectory ("CleanTV-TV-" + [DateTime]::UtcNow.ToString('yyyyMMddTHHmmssfffZ'))
New-Item -ItemType Directory -Path $dir | Out-Null
$runs = @()
foreach ($n in 1..5) {
    $reply=Invoke-TVMeasurement 'am start -S -W -n org.cleantv.launcher/.MainActivity'
    if ($reply -notmatch '(?m)^Status:\s*ok\b' -or $reply -match '(?i)Warning:|Error:') {throw "Android could not confirm run $n"}
    $state = [regex]::Match($reply,'(?m)^LaunchState:\s*(\w+)')
    if ($state.Success -and $state.Groups[1].Value -ne 'COLD') {throw "Run $n was not cold"}
    $runs += [pscustomobject]@{
        Run=$n
        AndroidTotalTimeMs=Read-TVNumber $reply '(?m)^TotalTime:\s*(\d+)'
        LaunchState=$state.Groups[1].Value
    }
    Start-Sleep -Seconds 3
}
Write-Output 'Leave the remote untouched for 60 seconds.'
Start-Sleep -Seconds 60
$memory=Invoke-TVMeasurement 'dumpsys meminfo org.cleantv.launcher'
$pss=Read-TVNumber $memory '(?m)^\s*TOTAL PSS:\s*(\d+)'
if ($null -eq $pss) {$pss=Read-TVNumber $memory '(?m)^\s*TOTAL\s+(\d+)\s+'}
$null=Invoke-TVMeasurement 'dumpsys gfxinfo org.cleantv.launcher reset'
Write-Output 'For 30 seconds navigate tiles and open and close menus with the TV remote.'
Start-Sleep -Seconds 30
$frames=Invoke-TVMeasurement 'dumpsys gfxinfo org.cleantv.launcher framestats'
$frames | Set-Content -LiteralPath (Join-Path $dir 'gfxinfo.txt') -Encoding utf8
$memory | Set-Content -LiteralPath (Join-Path $dir 'meminfo.txt') -Encoding utf8
$report = [ordered]@{
    TimestampUTC=[DateTime]::UtcNow.ToString('o')
    Model=$model
    BoardRevision=$BoardRevision
    Build=Invoke-TVMeasurement 'getprop ro.build.display.id'
    LauncherPackage='org.cleantv.launcher'
    Runs=$runs
    IdleTotalPssKiB=$pss
    TotalRenderedFrames=Read-TVNumber $frames '(?m)^\s*Total frames rendered:\s*(\d+)'
    JankyFrames=Read-TVNumber $frames '(?m)^\s*Janky frames:\s*(\d+)'
    FrameTimeP95Ms=Read-TVNumber $frames '(?m)^\s*95th percentile:\s*(\d+)ms'
}
$report | ConvertTo-Json -Depth 6 | Set-Content -LiteralPath (Join-Path $dir 'measurements.json') -Encoding utf8
Write-Output "Review local evidence in $dir. Missing fields are unknown. Measure input latency with high-speed video."
