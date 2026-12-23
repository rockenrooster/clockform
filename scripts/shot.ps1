# A screenshot of the running development build, after telling it what to show (dev/DevReceiver.kt lists the commands).
#   scripts\shot.ps1 -Name sumi-timer [-Do 'style SUMI; mode TIMER; at 10:08:42'] [-Phone moto] [-Wait 3] [-Install]
# Without -Phone: ClockForm's own emulator (scripts\emulator.ps1). A phone must be locked first (scripts\device.ps1).
param([Parameter(Mandatory)][string]$Name, [string]$Do = '', [string]$Phone = '', [int]$Wait = 3, [switch]$Install)
. "$PSScriptRoot\env.ps1"
$s = if ($Phone) { & "$PSScriptRoot\device.ps1" -Do serial -Name $Phone } else { $CF_EMU_SERIAL }
if ($Install) { & $CF_ADB -s $s install -r -t (Join-Path $CF_APKS 'debug\app-debug.apk') | Select-Object -Last 1 }
& $CF_ADB -s $s shell am start -n $CF_ACTIVITY --ez mute true --ez introduced true | Out-Null
if ($Do) { & $CF_ADB -s $s shell "am broadcast -n $CF_APP_ID/dev.clockform.clock.dev.DevReceiver --es do '$Do'" | Out-Null }
Start-Sleep $Wait
New-Item -ItemType Directory -Force $CF_CAPTURES | Out-Null
$png = Join-Path $CF_CAPTURES "$Name.png"
cmd /c "`"$CF_ADB`" -s $s exec-out screencap -p > `"$png`""   # cmd keeps the PNG's bytes intact
$png
