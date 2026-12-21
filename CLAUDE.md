# ClockForm — notes for Claude sessions

Android clock / alarm / timer / stopwatch built for the experience: OpenGL ES 3 scenes per theme (HDR, bloom,
SDF numerals), runtime-synthesised sound, synchronized haptics; Compose (foundation only, no Material) overlay.
Architecture, contracts and package ownership: `docs/ARCHITECTURE.md`. Shader uniform contract: `app/src/main/assets/shaders/common.glsl`.

## Commands
- Build: `scripts\build.ps1 [-Config debug|staging|release]` (4 workers max). Judge smoothness on `staging`, never debug.
- Shaders offline: `scripts\check-shaders.ps1 [-Theme nebula]` (glslangValidator from C:\VulkanSDK, all 4 QUALITY levels).
- Emulator: `scripts\emulator.ps1` (headless AVD `ClockForm_API35`, no audio) / `scripts\emulator.ps1 -Stop` when done.
  `-Avd ClockForm_API30` is Android 11, the minimum (minSdk 30: guard every API 31+ call; lint's NewApi lists them).
  On this host its image offers only OpenGL ES 2, which tests the flat no-GL scene; for the GL engine put
  `GLESDynamicVersion = on` in `%USERPROFILE%\.android\advancedFeatures.ini` while testing, then remove it.
- Screenshot: `scripts\shot.ps1 -Theme NEBULA -Mode TIMER -Name nebula-timer` → `captures\`.
- Frame pacing: `scripts\pacing.ps1 [-Serial <adb serial>] -Theme NEBULA -Mode CLOCK` (SurfaceFlinger present times). The emulator can be set to 120 Hz (`hw.lcd.vsync=120` in the AVD config) but cannot present a steady 120 Hz: judge 90/120 Hz pacing on a phone.
- Intent extras: `--es theme <ThemeId> --es mode <Mode> --es quality <Quality> --ez panel true`.

## Rules
- Alarm/timer reliability never depends on the renderer or the activity (setAlarmClock, device-protected storage, BootReceiver).
- No downloaded assets: system fonts, synthesised audio, shader imagery.
- Zero per-frame allocations in the GL loop and the audio threads.
- Shut the emulator down when not testing. Never touch the owner's phones without being asked.

## Releases and the in-app updater
- Public repository `rockenrooster/clockform`. `.github/workflows/release.yml`: every push to `main` checks the theme
  shaders, runs the unit tests and publishes release `build-<commit count>` with `clockform.apk` (+ `.sha256`,
  `mapping.txt`); `versionCode` = that build number (`CF_BUILD_NUMBER`; local builds are 0 and never ask GitHub).
- In-app updater: `update/` (ported from Trueform, `..\Trueform\docs\in-app-updater.md`, by way of Skyform) and
  `ui/UpdateUi.kt` (pill by the settings bezel, Settings → Updates). It is the only network use in the app.
- Signing: secrets `CF_KEYSTORE_BASE64`/`CF_KEYSTORE_PASSWORD`/`CF_KEY_ALIAS`/`CF_KEY_PASSWORD`, made once by
  `scripts\release-key.ps1` (keystore in `keys\`). Never change the package id or the signing key, never let a build
  make a new key.
- **Push only when the owner asks.** A push to `main` publishes a release that installed copies offer as an update.
- Never read, print, copy or commit anything under `keys\`. The repository is public: no device serials, tokens or
  owner details anywhere in it.
- Test updates with release builds (install the previous release from GitHub, then update it in the app): a debug or
  differently signed copy is refused ("signed with another key").
