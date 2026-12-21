# Starts the test emulator headless (no window, no audio) and waits for boot; -Stop shuts it down.
#   scripts\emulator.ps1 [-Stop] [-Window] [-Avd ClockForm_API30]   (API30 = Android 11, the oldest supported)
param([switch]$Stop, [switch]$Window, [string]$Avd)
. "$PSScriptRoot\env.ps1"
function Get-CfEmulatorSerial { $(foreach ($l in @(& $CF_ADB devices)) { if ($l -match '^(emulator-\d+)\s+device') { $Matches[1]; break } }) }
if ($Stop) { $s = Get-CfEmulatorSerial; if ($s) { & $CF_ADB -s $s emu kill | Out-Null; "stopped $s" }; return }
if (-not (Get-CfEmulatorSerial)) {
    $emuArgs = @('-avd', $(if ($Avd) { $Avd } else { $CF_AVD }), '-no-audio', '-no-boot-anim', '-no-snapshot-save', '-gpu', 'host')
    if (-not $Window) { $emuArgs += '-no-window' }
    Start-Process -FilePath $CF_EMU -ArgumentList $emuArgs -WindowStyle Hidden | Out-Null
}
$deadline = (Get-Date).AddMinutes(4)
do {
    Start-Sleep 3
    $s = Get-CfEmulatorSerial
    $booted = if ($s) { "$(& $CF_ADB -s $s shell getprop sys.boot_completed 2>$null)".Trim() } else { '' }
} until ($booted -eq '1' -or (Get-Date) -gt $deadline)
if ($booted -ne '1') { throw 'emulator did not boot' }
"ready $s"
