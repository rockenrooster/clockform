# ClockForm — notes for Claude sessions

Android clock / alarm / timer / stopwatch built for the experience: sixteen worlds (OpenGL ES 3, one GLSL file each), sound
synthesised at runtime, haptics timed to it; Compose (foundation only, no Material) interface in each world's own material.
Architecture and the rules alarms depend on: `docs/ARCHITECTURE.md`.

## Commands
- Build: `scripts\build.ps1 [-Config debug|staging|release] [-Task testDebugUnitTest]` (4 workers; output in
  `%TEMP%\clockform-build.log`/`.err`; never pipe Gradle through Git Bash, its daemon keeps the pipe open).
  Judge smoothness on `staging`, never debug.
- Shaders: `python scripts\check-shaders.py [world ...] [--quality 2]`; look at a world without a device on the preview bench
  (`node scripts\preview\serve.mjs`, end it with `curl localhost:8737/quit`). Gallery pictures: `scripts\preview\thumbs.py`; the README's:
  `scripts\preview\readme.py`.
- Emulator: `scripts\emulator.ps1` (headless AVD `ClockForm_API35`, port 5590, silent), `-Stop` when done.
  `-Avd ClockForm_API30` is Android 11, the minimum (minSdk 30: guard every API 31+ call). On this host its image offers only
  OpenGL ES 2, which tests `FlatScene`.
- Phone: `scripts\device.ps1 -Do lock|install|start|home|unlock` (shared with other sessions: its header has the rules).
- Remote control (debug, staging): `scripts\shot.ps1 -Name x -Do 'style SUMI; mode TIMER; at 10:08:42'`; commands in
  `dev/DevReceiver.kt` (`mute on` first on a phone; `alarm 20` rings a real alarm in 20 s; `stats on` logs fps, scale and GPU time;
  `room 1.23 1.3` lays out as on a small phone with large type).
- Pictures: `T=<serial> python scripts\snap.py <name> 'style SUMI; open SETTINGS @3' 'tap 540 1200 @1'` makes a contact sheet from a
  device (commands and real touches, refused when ClockForm is not in front); `scripts\preview\sheet.py` does it on the bench.
- Sounds: `CF_AUDIO_DIR=<dir>` with the unit tests writes WAV files, `scripts/listen.py` draws them.

## Rules
- Alarm/timer reliability never depends on the renderer or the activity (setAlarmClock, device-protected storage, BootReceiver).
- Names stored on phones never change: `StyleId`, `AlarmTone`, preference and JSON keys, the classes PendingIntents point to.
- No downloaded assets: system fonts, stroke glyphs, synthesised audio, shader imagery.
- Zero per-frame allocations in the GL loop and the audio threads.
- Raise `CueBank.VERSION` when any cue sounds different.
- Times always read x:xx without a zero in front (8:05, 5:00, 0:07.45; the owner's rule): `Format`, `clockPattern`, `Numerals`.
- No endless animations in the interface (they keep all of it drawing); check with `dumpsys gfxinfo`.
- Shut the emulator down when not testing. Never touch the owner's phones without being asked.

## Releases and the in-app updater
- Public repository `rockenrooster/clockform`. `.github/workflows/release.yml`: every push to `main` checks all
  shaders, runs the unit tests and publishes release `build-<commit count>` with `clockform.apk` (+ `.sha256`,
  `mapping.txt`); `versionCode` = that build number (`CF_BUILD_NUMBER`; local builds are 0 and never ask GitHub).
- In-app updater: `update/` (ported from Trueform, `..\Trueform\docs\in-app-updater.md`, by way of Skyform) and
  `ui/UpdateUi.kt` (pill in the top bar, Settings → Updates). It is the only network use in the app.
- Signing: secrets `CF_KEYSTORE_BASE64`/`CF_KEYSTORE_PASSWORD`/`CF_KEY_ALIAS`/`CF_KEY_PASSWORD`, made once by
  `scripts\release-key.ps1` (keystore in `keys\`). Never change the package id or the signing key, never let a build
  make a new key.
- **Push only when the owner asks.** A push to `main` publishes a release that installed copies offer as an update.
- Never read, print, copy or commit anything under `keys\`. The repository is public: no device serials, tokens or
  owner details anywhere in it.
- Test updates with release builds (install the previous release from GitHub, then update it in the app): a debug or
  differently signed copy is refused ("signed with another key").
