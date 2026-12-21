# Builds the APK on at most 4 workers.   scripts\build.ps1 [-Config debug|staging|release] [-Task <gradle task>]
param([ValidateSet('debug', 'staging', 'release')][string]$Config = 'debug', [string]$Task = '')
. "$PSScriptRoot\env.ps1"
Push-Location $CF_ROOT
try {
    $cfg = (Get-Culture).TextInfo.ToTitleCase($Config)
    $t = if ($Task) { $Task } else { ":app:assemble$cfg" }
    & .\gradlew.bat --max-workers=4 --console=plain -q $t
    if ($LASTEXITCODE -ne 0) { throw "gradle failed ($LASTEXITCODE)" }
    if (-not $Task) {
        $apk = Get-ChildItem "app\build\outputs\apk\$Config\*.apk" | Select-Object -First 1
        Write-Host ("[build] {0} ({1:N1} MB)" -f $apk.FullName, ($apk.Length / 1MB))
    }
} finally { Pop-Location }
