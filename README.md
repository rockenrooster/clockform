# ClockForm

A clock, alarm, timer and stopwatch for Android built for the experience of time rather than feature count:
real-time GPU worlds, procedurally synthesised sound, and haptics timed to the sound.

## Worlds

| Theme | Identity |
|---|---|
| **Grand Complication** | A luxury watch movement in macro: brass gears, ruby jewels, a sapphire-domed dial, warm light beams. |
| **Event Horizon** | Deep space: a black hole whose accretion disc carries the seconds, lensing around the numerals. |
| **Abyss** | Under the sea: caustics, god rays, jellyfish; liquid-glass numerals; the timer is a draining tank. |
| **Night Glass** | Neon numerals behind a rain-streaked window over a city; wipe the condensation with a finger. |

Each world composes every mode differently: clock, alarm (time to the next alarm; ringing is a sunrise-like
awakening), timer (a visual of time running out, with a finale) and stopwatch (laps leave a mark).

## Features

- OpenGL ES 3 renderer: HDR scene, bloom, filmic tone mapping, chromatic aberration, grain, particles, and SDF
  numerals the theme can refract and light. Digit changes animate per theme (roll, flip, dissolve, morph, glitch).
- Choreographed motion everywhere: digit changes ripple left to right with spring overshoot, light sweeps and
  particle puffs; minute and hour rollovers flourish; heroes assemble on mode switches; every button squashes,
  blooms and sends a shockwave into the scene; panels unfurl in 3D with staggered contents. All of it scales with
  the Motion setting (0 = simple fades).
- Native refresh rate (60/90/120/144 Hz) with optional caps, adaptive resolution, four quality tiers, and
  throttling when hot or in battery saver.
- All audio is synthesised on the device: interaction sounds and an ambient soundscape per theme, plus five
  melodic alarm tones that build up over a chosen ramp.
- Haptics designed per cue and timed to land with the sound (separate strength setting).
- Reliable alarms: `AlarmManager.setAlarmClock`, device-protected storage (works before first unlock), reschedule
  on boot, time and timezone changes, a foreground ring service with a full-screen wake screen, snooze (9 min) and
  auto-silence.
- No Material components, no downloaded assets, no third-party libraries beyond AndroidX Compose.

## Build

Requirements: JDK 17, Android SDK (compileSdk 37), Vulkan SDK `glslangValidator` for offline shader checks.

```powershell
scripts\build.ps1                    # debug APK (dev.clockform.clock.debug)
scripts\build.ps1 -Config staging    # R8, not debuggable: judge smoothness with this
scripts\check-shaders.ps1            # validate every theme shader at all quality levels
.\gradlew.bat :app:testDebugUnitTest # alarm scheduling tests (repeat days, DST, snooze)
```

## Test on the emulator

```powershell
scripts\emulator.ps1                              # headless AVD ClockForm_API35
scripts\shot.ps1 -Theme NEBULA -Mode TIMER -Name x # install, launch, screenshot to captures\
scripts\emulator.ps1 -Stop
```

Launch extras: `--es theme ORRERY|NEBULA|ABYSS|NEON_RAIN`, `--es mode CLOCK|ALARM|TIMER|STOPWATCH`,
`--es quality LOW|MEDIUM|HIGH|ULTRA`, `--ez panel true`. Debug builds log `stats fps=… cpuMs=… scale=…` under the
`ClockForm/GL` tag every ~600 frames.

Design and package ownership: [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).
