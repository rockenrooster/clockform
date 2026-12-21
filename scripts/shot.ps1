# Installs the debug APK on the emulator, launches with optional extras, waits, screenshots to captures\.
#   scripts\shot.ps1 [-Theme NEBULA] [-Mode TIMER] [-Name x] [-Wait 4] [-NoInstall]
param([string]$Theme = '', [string]$Mode = '', [string]$Name = 'shot', [int]$Wait = 4, [switch]$NoInstall, [string]$Extra = '')
. "$PSScriptRoot\env.ps1"
$s = $(foreach ($l in @(& $CF_ADB devices)) { if ($l -match '^(emulator-\d+)\s+device') { $Matches[1]; break } })
if (-not $s) { throw 'no emulator: run scripts\emulator.ps1' }
if (-not $NoInstall) { & $CF_ADB -s $s install -r -t (Join-Path $CF_ROOT 'app\build\outputs\apk\debug\app-debug.apk') | Out-Null }
$ex = @()
if ($Theme) { $ex += @('--es', 'theme', $Theme) }
if ($Mode) { $ex += @('--es', 'mode', $Mode) }
if ($Extra) { $ex += ($Extra -split ' ') }
& $CF_ADB -s $s shell am start -S -n $CF_ACTIVITY @ex | Out-Null
Start-Sleep $Wait
New-Item -ItemType Directory -Force $CF_CAPTURES | Out-Null
$png = Join-Path $CF_CAPTURES "$Name.png"
# cmd keeps the PNG bytes intact
cmd /c "`"$CF_ADB`" -s $s exec-out screencap -p > `"$png`""
"$png"
