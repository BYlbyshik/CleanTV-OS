# Integration test for a disposable Android emulator. Changes and restores animation settings.
[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$Serial,
    [string]$Cli = "$PSScriptRoot/../out/cleantv-cli-windows-x86_64.exe",
    [switch]$Upgrade
)
$ErrorActionPreference = 'Stop'
if ($Serial -notmatch '^(emulator-\d+|127\.0\.0\.1:\d+)$') { throw 'Only an explicitly selected local emulator is accepted' }
function Invoke-CleanTVCheck {
    $result = & $Cli -s $Serial @args
    if ($LASTEXITCODE) {throw "CLI failed: $args"}
    return ($result -join [Environment]::NewLine | ConvertFrom-Json)
}
if ((Invoke-CleanTVCheck shell --command 'getprop ro.kernel.qemu' --yes) -ne '1') {throw 'Expected Android emulator'}
$profile = Invoke-CleanTVCheck inspect
if (!$profile.api -or !$profile.packages.Count) {throw 'No Android profile'}
$opts = @('plan','--profile','balanced')
if ($Upgrade) {$opts += '--upgrade'}
$plan = Invoke-CleanTVCheck @opts
if (!$plan.changes.Count) {throw 'Start with default animation settings'}
$apply = Invoke-CleanTVCheck apply --id $plan.id --yes
if (!$apply.backup -or !$apply.after.timestamp) {throw 'Incomplete report'}
try {
    foreach ($c in $plan.changes) {
        if ((Invoke-CleanTVCheck shell --command "settings get global $($c.key)" --yes) -ne $c.to) {throw "Apply mismatch $($c.key)"}
    }
    Invoke-CleanTVCheck restore --id $apply.backup --key $plan.changes[0].key --yes
} finally {
    Invoke-CleanTVCheck restore --id $apply.backup --yes
}
foreach ($c in $plan.changes) {
    if ((Invoke-CleanTVCheck shell --command "settings get global $($c.key)" --yes) -ne $c.from) {throw "Rollback mismatch $($c.key)"}
}
$shot=Invoke-CleanTVCheck screenshot
if (!(Test-Path -LiteralPath $shot)) {throw 'Missing screenshot'}
$sample=Invoke-CleanTVCheck sample
if (!$sample.ram_total_mb -or !$sample.processes.Count) {throw 'Missing metrics'}
'Emulator integration passed'
