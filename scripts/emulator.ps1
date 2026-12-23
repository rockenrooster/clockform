# ClockForm's own test emulator, headless and silent, on its own port (other sessions run emulators too: never touch
# those).   scripts\emulator.ps1 [-Stop] [-Window] [-Avd ClockForm_API30]   (API30 = Android 11, the oldest supported)
param([switch]$Stop, [switch]$Window, [string]$Avd)
. "$PSScriptRoot\env.ps1"
$s = $CF_EMU_SERIAL
function Test-Up { [bool](@(& $CF_ADB devices) -match "^$s\s+(device|offline)") }
if ($Stop) { if (Test-Up) { & $CF_ADB -s $s emu kill | Out-Null; "stopped $s" }; return }
if (-not (Test-Up)) {
    $emuArgs = @('-avd', $(if ($Avd) { $Avd } else { $CF_AVD }), '-port', ($s -replace '\D', ''), '-no-audio', '-no-boot-anim', '-no-snapshot', '-gpu', 'host')
    if (-not $Window) { $emuArgs += '-no-window' }
    Start-Process -FilePath $CF_EMU -ArgumentList $emuArgs -WindowStyle Hidden | Out-Null
    # A shell of a background session is idle priority, and so would be its emulator (CPU and disk): it would take
    # many minutes to boot. Below normal still leaves the PC to its user.
    foreach ($try in 1..10) {
        Start-Sleep 1
        $mine = @(Get-CimInstance Win32_Process -Filter "Name like 'qemu-system%' or Name='emulator.exe'" | Where-Object { $_.CommandLine -match "-port $($s -replace '\D', '')" })
        foreach ($m in $mine) { try { (Get-Process -Id $m.ProcessId).PriorityClass = 'BelowNormal' } catch { } }
        if ($mine.Count -ge 2) { break }
    }
}
$ErrorActionPreference = 'Continue'   # adb complains until the device shows up
$deadline = (Get-Date).AddMinutes(4)
do {
    Start-Sleep 2
    $up = "$(& $CF_ADB -s $s shell 'getprop sys.boot_completed; service check package' 2>$null)"
} until ($up -match '^1.*: found' -or (Get-Date) -gt $deadline)
if ($up -notmatch '^1') { throw 'emulator did not boot' }
"ready $s"
