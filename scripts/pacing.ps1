# Frame pacing from SurfaceFlinger present timestamps of the GL surface (works on emulators and phones).
#   scripts\pacing.ps1 [-Serial emulator-5554] [-Theme NEBULA] [-Mode CLOCK] [-Settle 12]
param([string]$Serial = 'emulator-5554', [string]$Theme = 'NEBULA', [string]$Mode = 'CLOCK', [int]$Settle = 12, [string]$Extra = '')
. "$PSScriptRoot\env.ps1"
$s = $Serial
$ex = @('--es', 'theme', $Theme, '--es', 'mode', $Mode); if ($Extra) { $ex += ($Extra -split ' ') }
& $CF_ADB -s $s shell am start -S -n $CF_ACTIVITY @ex | Out-Null
Start-Sleep $Settle
$raw = & $CF_ADB -s $s shell "dumpsys SurfaceFlinger --list" | Where-Object { $_ -match 'SurfaceView\[dev\.clockform.*\(BLAST\)#\d+' } | Select-Object -First 1
$name = [regex]::Match($raw, 'SurfaceView\[[^\]]+\]\(BLAST\)#\d+').Value
& $CF_ADB -s $s shell "dumpsys SurfaceFlinger --latency-clear" | Out-Null
Start-Sleep 3
$out = @(& $CF_ADB -s $s shell "dumpsys SurfaceFlinger --latency '$name'")
$period = [double]$out[0] / 1e6
$t = @($out | Select-Object -Skip 1 | ForEach-Object { ($_.Trim() -split '\s+')[1] } | Where-Object { $_ -and $_ -ne '0' -and $_ -ne '9223372036854775807' } | ForEach-Object { [double]$_ })
$d = @(for ($i = 1; $i -lt $t.Count; $i++) { ($t[$i] - $t[$i - 1]) / 1e6 })
$sorted = $d | Sort-Object
$stats = & $CF_ADB -s $s logcat -d -s "ClockForm/GL:I" | Select-String 'stats' | Select-Object -Last 1
"{0} {1}: vsync {2:N2} ms | {3} frames | interval median {4:N2} p95 {5:N2} max {6:N2} ms | >1.5x vsync: {7}" -f $Theme, $Mode, $period, $t.Count, $sorted[[int]($sorted.Count / 2)], $sorted[[int]($sorted.Count * 0.95)], ($sorted | Select-Object -Last 1), @($d | Where-Object { $_ -gt 1.5 * $period }).Count
if ($stats) { "  " + ($stats.Line -replace '^.*stats', 'stats') }
