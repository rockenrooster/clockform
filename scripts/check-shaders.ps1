# Validates scene shaders offline exactly as the engine assembles them (prelude + common.glsl + theme), at every
# QUALITY, with the Vulkan SDK's glslangValidator.   scripts\check-shaders.ps1 [-Theme orrery] [-Path <any .frag/.vert>]
# -Path checks a standalone engine shader (it must carry its own #version line).
param([string]$Theme = '', [string]$Path = '')
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$glslang = Get-ChildItem 'C:\VulkanSDK' -Recurse -Filter glslangValidator.exe -ErrorAction SilentlyContinue | Select-Object -First 1 -ExpandProperty FullName
if (-not $glslang) { throw 'glslangValidator not found under C:\VulkanSDK' }
$tmp = Join-Path $env:TEMP 'clockform-shaders'; New-Item -ItemType Directory -Force $tmp | Out-Null
$failed = 0
if ($Path) {
    $stage = if ($Path -match '\.vert$') { 'vert' } else { 'frag' }
    & $glslang -S $stage $Path; if ($LASTEXITCODE -ne 0) { $failed++ }
} else {
    $common = Get-Content -Raw (Join-Path $root 'app\src\main\assets\shaders\common.glsl')
    $themes = Get-ChildItem (Join-Path $root 'app\src\main\assets\shaders\themes\*.frag') | Where-Object { -not $Theme -or $_.BaseName -eq $Theme }
    foreach ($t in $themes) {
        foreach ($q in 0..3) {
            $src = "#version 300 es`nprecision highp float;`nprecision highp int;`nprecision highp sampler2D;`n#define QUALITY $q`n" + $common + "`n" + (Get-Content -Raw $t.FullName)
            $out = Join-Path $tmp "$($t.BaseName)-q$q.frag"
            [IO.File]::WriteAllText($out, $src)
            $msg = & $glslang -S frag $out 2>&1
            if ($LASTEXITCODE -ne 0) { $failed++; Write-Host "[FAIL] $($t.Name) QUALITY=$q"; $msg | Write-Host } else { Write-Host "[ok] $($t.Name) QUALITY=$q" }
        }
    }
}
if ($failed) { exit 1 }
