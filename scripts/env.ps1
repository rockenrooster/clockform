# Dot-source from every script. Per-process environment; never changes system or user settings.
$ErrorActionPreference = 'Stop'
$CF_ROOT = Split-Path -Parent $PSScriptRoot
$CF_JDK  = 'C:\Program Files\Eclipse Adoptium\jdk-17.0.21.9-hotspot'   # JAVA_HOME on this PC may be stale
$CF_SDK  = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "$env:LOCALAPPDATA\Android\Sdk" }
$CF_ADB  = Join-Path $CF_SDK 'platform-tools\adb.exe'
$CF_EMU  = Join-Path $CF_SDK 'emulator\emulator.exe'
$CF_AVD  = 'ClockForm_API35'
$CF_APP_ID = 'dev.clockform.clock.debug'
$CF_ACTIVITY = "$CF_APP_ID/dev.clockform.clock.MainActivity"
$CF_CAPTURES = Join-Path $CF_ROOT 'captures'
$env:JAVA_HOME = $CF_JDK
$env:ANDROID_HOME = $CF_SDK
# The 4-core rule: Gradle runs with --max-workers=4 and gradle.properties caps the daemon at 4 processors.
