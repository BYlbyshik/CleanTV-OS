# Run against an isolated AOSP emulator with CleanTV already installed.
param(
    [Parameter(Mandatory)][string]$Serial,
    [string]$Adb = 'adb'
)
$ErrorActionPreference = 'Stop'
if ($Serial -notmatch '^(emulator-\d+|127\.0\.0\.1:\d+)$') {
    throw 'Select an isolated Android emulator'
}

function Invoke-LauncherAdb {
    $result = & $Adb -s $Serial @args
    if ($LASTEXITCODE) { throw "ADB operation failed: $args" }
    return $result
}

function Read-LauncherHierarchy {
    $dump = (Invoke-LauncherAdb exec-out uiautomator dump /dev/fd/1) -join "`n"
    if ($dump -notmatch '(?s)<hierarchy .*</hierarchy>') { throw 'No UI hierarchy' }
    [xml]$tree = $Matches[0]
    if (!$tree.SelectSingleNode('//node[@package="org.cleantv.launcher"]')) {
        throw 'Launcher not visible. Dismiss emulator onboarding and immersive mode tips.'
    }
    return $tree
}

if ((Invoke-LauncherAdb shell getprop ro.kernel.qemu) -ne '1') { throw 'Emulator only' }
$null = Invoke-LauncherAdb shell am start -W -n org.cleantv.launcher/.MainActivity
Start-Sleep -Seconds 1
# DPAD_DOWN restores TV focus if the simulator starts in touch mode.
Invoke-LauncherAdb shell input keyevent KEYCODE_DPAD_DOWN
$grid = (Read-LauncherHierarchy).SelectSingleNode('//node[@class="android.widget.GridView"]')
if (!$grid -or $grid.focused -ne 'true' -or $grid.ChildNodes.Count -lt 2) {
    throw 'Use an emulator with at least two visible favourites and D-pad focus'
}
Invoke-LauncherAdb shell input keyevent KEYCODE_DPAD_UP
$tab = (Read-LauncherHierarchy).SelectSingleNode('//node[@class="android.widget.TextView" and @focused="true"]')
if (!$tab) { throw 'D-pad Up did not focus a tab' }
Invoke-LauncherAdb shell input keyevent KEYCODE_DPAD_DOWN
Invoke-LauncherAdb shell input keyevent --longpress KEYCODE_DPAD_CENTER
$menu = (Read-LauncherHierarchy).SelectSingleNode('//node[@class="android.widget.ListView"]')
if (!$menu -or $menu.ChildNodes.Count -lt 3) { throw 'Long OK did not show the app menu' }
Invoke-LauncherAdb shell input keyevent KEYCODE_BACK
if (!(Read-LauncherHierarchy).SelectSingleNode('//node[@class="android.widget.GridView" and @focused="true"]')) {
    throw 'Back did not restore grid focus'
}
Write-Output 'CleanTV launcher smoke test passed'
