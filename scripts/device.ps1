# The shared test phones. Other sessions use them at the same time:
#  - every adb command names its phone; nothing device-wide (no kill-server, reboot, logcat -c, settings, volume);
#  - a lock file per phone (30 minutes, shared with the other projects). The Moto is a development phone its owner does not
#    use, so the launcher, Settings or a sleeping screen count as free; any other app in front may be another session at work;
#  - the test copy (dev.clockform.clock.debug) runs muted; Home is pressed when done.
# Serials are in the untracked scripts\devices.local.ps1:  $CF_DEVICES = @{ moto = '<ro.serialno>' }
#
#   scripts\device.ps1 -Do <free|lock|unlock|install|start|stop|home|serial> [-Name moto] [-Config staging] [-Extra '--es theme SUMI']
param([Parameter(Mandatory)][ValidateSet('free', 'lock', 'unlock', 'install', 'start', 'stop', 'home', 'serial')][string]$Do,
      [string]$Name = 'moto', [ValidateSet('debug', 'staging', 'release')][string]$Config = 'staging', [string]$Extra = '', [int]$WaitSeconds = 0)
. "$PSScriptRoot\env.ps1"
$CF_DEVICES = @{}
if (Test-Path "$PSScriptRoot\devices.local.ps1") { . "$PSScriptRoot\devices.local.ps1" }
$LOCKS = 'D:\Stuff\DevFolder\Android_Games\Raveform\captures\locks'

function Get-HardwareId([string]$Serial) { "$(& $CF_ADB -s $Serial shell getprop ro.serialno 2>$null)".Trim() }
$want = $CF_DEVICES[$Name]
if (-not $want) { throw "no '$Name' in scripts\devices.local.ps1" }
$serial = $null
foreach ($l in @(& $CF_ADB devices)) {
    if ($l -match '^(.+?)\t+device$') { $c = $Matches[1]; if ($c -eq $want -or (Get-HardwareId $c) -eq $want) { $serial = $c; break } }
}
if (-not $serial) { throw "$Name is not connected" }
$lock = Join-Path $LOCKS "$want.lock"

function Get-Front {
    $l = (& $CF_ADB -s $serial shell "dumpsys activity activities | grep -E 'topResumedActivity|mResumedActivity'") | Select-Object -First 1
    if ("$l" -match 'u0 ([\w\.]+)/') { $Matches[1] } else { '' }
}
function Get-HomePackage {
    (((& $CF_ADB -s $serial shell 'cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME') | Select-Object -Last 1) -split '/')[0].Trim()
}
# '' = free for us; else why not.
function Get-Busy {
    if (Test-Path $lock) {
        $owner = "$(Get-Content $lock -ErrorAction SilentlyContinue)"
        if ($owner -notlike 'clockform*' -and ((Get-Date) - (Get-Item $lock).LastWriteTime).TotalMinutes -lt 30) { return "locked by '$owner'" }
    }
    $f = Get-Front
    if ($f -and $f -notin @((Get-HomePackage), 'com.android.settings', 'com.android.systemui') -and $f -notlike 'dev.clockform.clock*') { return "in front: '$f'" }
    return ''
}

switch ($Do) {
    'serial'  { $serial }
    'free'    { $b = Get-Busy; if ($b) { "busy ($b)" } else { 'free' } }
    'lock'    {
        $deadline = (Get-Date).AddSeconds($WaitSeconds)
        while ($true) { $b = Get-Busy; if (-not $b) { break }; if ((Get-Date) -ge $deadline) { throw "$Name is busy: $b" }; Start-Sleep 10 }
        "clockform $(Get-Date -Format s)" | Set-Content $lock
        & $CF_ADB -s $serial shell input keyevent KEYCODE_WAKEUP | Out-Null
        "locked $Name"
    }
    'unlock'  { if ((Test-Path $lock) -and "$(Get-Content $lock)" -like 'clockform*') { Remove-Item $lock -Force; "unlocked $Name" } }
    'install' {
        $apk = Get-ChildItem (Join-Path $CF_APKS "$Config\*.apk") | Select-Object -First 1
        & $CF_ADB -s $serial install -r -t $apk.FullName | Select-Object -Last 1
    }
    'start'   { $ex = if ($Extra) { $Extra -split ' ' } else { @() }; & $CF_ADB -s $serial shell am start -n $CF_ACTIVITY @ex | Out-Null }
    'stop'    { & $CF_ADB -s $serial shell am force-stop $CF_APP_ID | Out-Null }
    'home'    { & $CF_ADB -s $serial shell input keyevent KEYCODE_HOME | Out-Null }
}
