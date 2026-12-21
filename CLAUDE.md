# ClockForm — notes for Claude sessions

Android clock / alarm / timer / stopwatch built for the experience: OpenGL ES 3 scenes per theme (HDR, bloom,
SDF numerals), runtime-synthesised sound, synchronized haptics; Compose (foundation only, no Material) overlay.
Architecture, contracts and package ownership: `docs/ARCHITECTURE.md`. Shader uniform contract: `app/src/main/assets/shaders/common.glsl`.

## Commands
- Build: `scripts\build.ps1 [-Config debug|staging|release]` (4 workers max). Judge smoothness on `staging`, never debug.
- Shaders offline: `scripts\check-shaders.ps1 [-Theme nebula]` (glslangValidator from C:\VulkanSDK, all 4 QUALITY levels).
- Emulator: `scripts\emulator.ps1` (headless AVD `ClockForm_API35`, no audio) / `scripts\emulator.ps1 -Stop` when done.
- Screenshot: `scripts\shot.ps1 -Theme NEBULA -Mode TIMER -Name nebula-timer` → `captures\`.
- Frame pacing: `scripts\pacing.ps1 [-Serial <adb serial>] -Theme NEBULA -Mode CLOCK` (SurfaceFlinger present times). The emulator can be set to 120 Hz (`hw.lcd.vsync=120` in the AVD config) but cannot present a steady 120 Hz: judge 90/120 Hz pacing on a phone.
- Intent extras: `--es theme <ThemeId> --es mode <Mode> --es quality <Quality> --ez panel true`.

## Rules
- Alarm/timer reliability never depends on the renderer or the activity (setAlarmClock, device-protected storage, BootReceiver).
- No downloaded assets: system fonts, synthesised audio, shader imagery.
- Zero per-frame allocations in the GL loop and the audio threads.
- Shut the emulator down when not testing. Never touch the owner's phones without being asked.
