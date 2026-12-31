# Requires PowerShell 7, a dedicated AVD and the SDK platform-tools.
[CmdletBinding()]
param(
    [Parameter(Mandatory)][ValidatePattern('^emulator-[0-9]{4,5}$')][string]$Serial,
    [Parameter(Mandatory)][ValidateSet('SUCCESS','FAILURE')][string]$Expected,
    [ValidateRange(1,65535)][int]$ServerPort = 5043,
    [switch]$Install
)
$ErrorActionPreference = 'Stop'
if (!$env:ANDROID_HOME) { throw 'Set ANDROID_HOME to the Android SDK directory' }
$adb = Join-Path $env:ANDROID_HOME $(if ($IsWindows) { 'platform-tools/adb.exe' } else { 'platform-tools/adb' })
if (!(Test-Path -LiteralPath $adb -PathType Leaf)) { throw 'Missing SDK adb' }

function Invoke-ProbeAdb {
    $output = & $adb -P $ServerPort -s $Serial @args
    if ($LASTEXITCODE) { throw "ADB operation failed: $args" }
    return $output
}

$avd = (Invoke-ProbeAdb emu avd name | Select-Object -First 1).Trim()
if ($avd -cne 'CleanTVShield35' -or (Invoke-ProbeAdb shell getprop ro.kernel.qemu) -ne '1') {
    throw 'Only the dedicated CleanTVShield35 emulator is allowed'
}
if ((Invoke-ProbeAdb shell getprop sys.boot_completed) -ne '1') { throw 'Wait for boot to finish' }

if ($Install) {
    $apks = @(Get-ChildItem -LiteralPath "$PSScriptRoot/build/outputs/apk/debug" -Filter '*-debug.apk' -File)
    if ($apks.Count -ne 1) { throw 'Build the standalone probe with assembleDebug first' }
    Invoke-ProbeAdb install -t -r $apks[0].FullName
}

$null = Invoke-ProbeAdb shell am start -S -W -n org.cleantv.netprobe/.ProbeActivity
Start-Sleep -Seconds 5
$probePid = (Invoke-ProbeAdb shell pidof org.cleantv.netprobe | Out-String).Trim()
if ($probePid -notmatch '^[0-9]+$') { throw 'Probe is not running' }
$records = Invoke-ProbeAdb logcat -d "--pid=$probePid" -v raw -s 'CleanTVProbe:I'
$status = $records | Where-Object { $_ -cmatch '^(SUCCESS|FAILURE)$' } | Select-Object -Last 1
if (!$status) { throw 'No result from the current probe process' }
Write-Output $status
if ($status -ne $Expected) { throw "Expected $Expected, received $status" }
