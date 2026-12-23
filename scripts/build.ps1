# Builds the APK on at most 4 workers.   scripts\build.ps1 [-Config debug|staging|release] [-Task <gradle tasks>]
# The whole log goes to a file (a Gradle daemon keeps an inherited pipe open for hours); errors are printed.
param([ValidateSet('debug', 'staging', 'release')][string]$Config = 'debug', [string[]]$Task = @())
. "$PSScriptRoot\env.ps1"
$cfg = (Get-Culture).TextInfo.ToTitleCase($Config)
$t = if ($Task) { $Task } else { @(":app:assemble$cfg") }
$log = Join-Path $env:TEMP 'clockform-build.log'
$err = Join-Path $env:TEMP 'clockform-build.err'
$p = Start-Process -FilePath (Join-Path $CF_ROOT 'gradlew.bat') -ArgumentList ($CF_GRADLE_ARGS + $t) -WorkingDirectory $CF_ROOT -NoNewWindow -PassThru -RedirectStandardOutput $log -RedirectStandardError $err
$null = $p.Handle
# A background session's shell is idle priority and its Gradle daemon would be too: minutes instead of seconds on a busy
# PC. Below normal is enough and still leaves the PC to its user.
$rounds = 0
while (-not $p.WaitForExit(1500)) {
    # Now and then: a second daemon may start while an earlier one is still busy.
    if ($rounds++ % 6 -lt 2) {
        Get-CimInstance Win32_Process -Filter "Name='java.exe'" | Where-Object { $_.CommandLine -match 'clockform-hs_err' } | ForEach-Object {
            try { $d = Get-Process -Id $_.ProcessId; if ($d.PriorityClass -eq 'Idle') { $d.PriorityClass = 'BelowNormal' } } catch { }
        }
    }
}
if ($p.ExitCode -ne 0) {
    Get-Content $log, $err | Where-Object { $_ -match '^e: |^w: .*\.kt|error:|FAILED|What went wrong|^> |Exception|ERROR' } | Select-Object -First 60 | Write-Host
    Write-Host "[build] FAILED ($($p.ExitCode)), log: $log"
    exit 1
}
if (-not $Task) {
    $apk = Get-ChildItem (Join-Path $CF_APKS "$Config\*.apk") | Select-Object -First 1
    Write-Host ("[build] {0} ({1:N1} MB)" -f $apk.FullName, ($apk.Length / 1MB))
}
