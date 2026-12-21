# ClockForm — architecture and contracts

An Android clock / alarm / timer / stopwatch whose point is the experience: real-time GPU scenes, HDR bloom,
procedural sound, synchronized haptics. Form over function, but alarms and timers must be **exactly as reliable as
the system clock app**, whatever the renderer is doing.

Kotlin, Jetpack Compose (foundation only — **no Material, no stock components**), OpenGL ES 3.0, AudioTrack.
minSdk 30 (Android 11; API 31+ calls are guarded), targetSdk 36, compileSdk 37. Package `dev.clockform.clock` (debug: `dev.clockform.clock.debug`).
No third-party libraries beyond what `gradle/libs.versions.toml` lists. No downloaded assets: fonts are system fonts,
all sound is synthesised at runtime, all imagery is shaders.

## Shared code (owned by the lead; read, don't edit)

- `core/Contracts.kt` — `Mode`, `ThemeId`, `Quality`, `Settings`, `Cue`, `AlarmTone`, `Alarm`, `TimerSnapshot`,
  `StopwatchSnapshot`, `BurstKind`, `SceneEvent`, **`SceneBus`** (app → renderer, volatile fields + event queue).
- `core/SettingsStore.kt` — `SettingsStore.init/state/value/update/is24h`; mirrors settings into `SceneBus`.
- `core/ThemeSpec.kt` — `ThemeSpec`, `FontSpec`, `NumeralMotion`, `ParticleStyle`, `ParticleKind`, `PostFx`, `UiPalette`.
- `theme/Themes.kt` — registry: `Themes.spec(id)`, `Themes.all`.
- `ClockFormApp.kt` — init order: SettingsStore, Notifications.ensureChannels, AlarmRepository.init, Haptics.init, Sound.init.
- `assets/shaders/common.glsl` — the scene-shader prelude: **every uniform a theme may use** and helper functions.
- `AndroidManifest.xml` — every component and permission (component class names below are fixed by it).
- `scripts/check-shaders.ps1` — validates theme shaders offline with glslangValidator exactly as the engine
  assembles them. `scripts/check-shaders.ps1 -Path x.frag` checks a standalone shader.

If a contract needs to change, don't edit the shared file: say so in your final report and work around it.

## Ownership (each agent writes only its own files)

| Package / files | Owner |
|---|---|
| `render/**`, `assets/shaders/engine/**` | Engine |
| `theme/OrreryTheme.kt`, `assets/shaders/themes/orrery.frag` | Theme: Orrery |
| `theme/NebulaTheme.kt`, `assets/shaders/themes/nebula.frag` | Theme: Nebula |
| `theme/AbyssTheme.kt`, `assets/shaders/themes/abyss.frag` | Theme: Abyss |
| `theme/NeonRainTheme.kt`, `assets/shaders/themes/neon_rain.frag` | Theme: Neon Rain |
| `theme/PrismTheme.kt`, `assets/shaders/themes/prism.frag` | Theme: Prism |
| `theme/ForgeTheme.kt`, `assets/shaders/themes/forge.frag` | Theme: Forge |
| `audio/**`, `haptics/**` | Sound & haptics |
| `alarm/**` (incl. `RingActivity`, `RingService`, receivers, notifications) | Time & reliability |
| `MainActivity.kt`, `ui/**`, launcher icon (`res/mipmap-anydpi/ic_launcher.xml`, `res/drawable/ic_launcher_*.xml`) | UI shell |

## Public APIs (exact names — other packages call these)

### Engine — `dev.clockform.clock.render`
- `class ClockSurfaceView(context: Context) : GLSurfaceView` — the whole scene. Hosts make it with `SceneViews.create()`
  and call `SceneViews.resume()`/`pause()`: without OpenGL ES 3 they get `FlatSceneView` instead (Canvas: the theme
  palette and the same hero text via `HeroText.plain`, every control working).
  It does not consume touches (the Compose overlay forwards them as `SceneEvent.Touch`). Reads `SceneBus` each frame.
- `object DisplayRate { fun apply(activity: Activity) }` — picks the display's highest refresh mode (honouring
  `SceneBus.fpsCap`); call in `onCreate` and again when the fps setting changes.
- `object RenderStats { @Volatile var fps: Float; @Volatile var frameMs: Float; @Volatile var renderScale: Float }`.

### Sound & haptics — `dev.clockform.clock.audio`, `dev.clockform.clock.haptics`
- `object Sound { fun init(context: Context); fun play(cue: Cue, intensity: Float = 1f, pan: Float = 0f);
  fun setForeground(visible: Boolean); fun previewTone(tone: AlarmTone); fun stopPreview() }` — ambient soundscape
  runs only while foreground and `Settings.ambientOn`; follows `SceneBus.theme` and settings changes on its own
  (collect `SettingsStore.state`).
- `object Haptics { fun init(context: Context); fun play(cue: Cue, intensity: Float = 1f); fun alarmPulse(level: Float) }`.
- `object Feedback { fun cue(cue: Cue, intensity: Float = 1f, pan: Float = 0f) }` — sound + haptic together, in sync.
  **UI code calls `Feedback.cue`**, not Sound/Haptics directly.
- `class AlarmVoice(context: Context, tone: AlarmTone, rampSeconds: Int) { fun start(); fun stop();
  val level: Float /* current loudness ramp 0..1, for visuals */ }` — streams on `USAGE_ALARM`, plays even when
  the app's own volume settings are 0 (alarm volume is the system alarm stream), loops until stopped.

### Time & reliability — `dev.clockform.clock.alarm`
- `object Notifications { fun ensureChannels(context: Context) }`
- `object AlarmRepository { fun init(context: Context); val alarms: StateFlow<List<Alarm>>; fun upsert(alarm: Alarm): Alarm
  /* id 0 = new */; fun delete(id: Int); fun setEnabled(id: Int, enabled: Boolean); fun nextTrigger(alarm: Alarm, nowMs: Long): Long }`
  — persists, reschedules on every change, keeps `SceneBus.nextAlarmAt` current. `init` also inits the two below.
- `object TimerController` — SEVERAL TIMERS AT ONCE (max 8), each an independent `TimerSnapshot` with a unique `id`:
  `val timers: StateFlow<List<TimerSnapshot>>` (creation order); `val focusedId: StateFlow<Int>` (0 = none; the one
  the hero shows); `val state: StateFlow<TimerSnapshot>` (= the focused timer, compat);
  `fun create(durationMs: Long, label: String = "", start: Boolean = true): Int` (returns id, focuses it);
  `fun start(durationMs: Long)` (compat: starts the focused IDLE timer, else creates a new one); `fun focus(id: Int)`;
  `fun pause(id: Int = focusedId.value)`; `fun resume(id: Int = focusedId.value)`; `fun reset(id: Int = focusedId.value)`;
  `fun addMs(ms: Long, id: Int = focusedId.value)`; `fun remove(id: Int)`; `fun rename(id: Int, label: String)`.
  Each running timer has its own exact alarm and ongoing notification; timers ending together ring together.
  Mirrors into `SceneBus.timer` (focused) and `SceneBus.timers` (all).
- `object StopwatchController { val state: StateFlow<StopwatchSnapshot>; fun start(); fun pause(); fun reset(); fun lap() }`
  — mirrors into `SceneBus.stopwatch`.
- Components: `AlarmReceiver`, `BootReceiver`, `RingService`, `RingActivity` (hosts `ClockSurfaceView`, drives
  `SceneBus.ringing` from `AlarmVoice.level`).

### UI shell — `dev.clockform.clock` / `.ui`
- `MainActivity` hosts `ClockSurfaceView` under a Compose overlay. Debug/test intent extras:
  `--es theme <ThemeId>`, `--es mode <Mode>`, `--es quality <Quality>`, `--ez panel true` (opens settings).
- Layout contract: the UI publishes `SceneBus.insetTopPx/insetBottomPx/insetLeftPx/insetRightPx` (landscape puts
  controls in a right-hand column). The engine centres the hero at x = insetLeft + (W - insetLeft - insetRight) / 2,
  y = insetTop + heroY * (H - insetTop - insetBottom), sized to fit that band.
- `ui/Conductor` — the timeline of timed audiovisual moments while the app is visible: clock tick (if enabled),
  minute and hour chimes, timer final-10-second ticks, stopwatch minute milestones. Each moment fires
  `Feedback.cue(...)` and `SceneBus.post(Burst(...))` together.

## Rendering pipeline (engine)

1. **Text layer** (RGBA8, scene resolution): SDF glyph quads from a CPU-generated SDF atlas of the theme's
   `FontSpec`, MAX-blended. Channels per `common.glsl` (`r` primary SDF, `g` secondary SDF, `b` per-glyph
   transition phase, `a` glyph id). The engine composes the strings per mode and animates glyph changes per
   `ThemeSpec.numeralMotion` with spring physics.
2. **Theme pass**: full-screen triangle, theme fragment shader assembled as described in `common.glsl`, into an
   HDR target (RGBA16F when renderable, else RGBA8 with a pre-exposure), at render scale. The theme draws
   everything: environment, hero object, and **the numerals' material** (it samples `uText`), so numerals can be
   refracted, lit, reflected, dissolved by the theme.
3. **Particles** (engine): ambient `ParticleStyle` + event bursts, additive or alpha, into the HDR target.
4. **Bloom**: soft-knee threshold, down/up mip chain; **composite**: exposure, filmic tone map, bloom, chromatic
   aberration, vignette, grain + dither, veil defocus, theme cross-fade (both themes rendered during a change).
5. `uPrev` = the previous theme-pass output (ping-pong), for trails and feedback.

Frame pacing: render at the display's native rate (60/90/120/144) via `Surface.setFrameRate` and the preferred
display mode; `fpsCap` drops frames evenly; adaptive render scale holds the frame budget; thermal status and
battery saver lower quality. Rendering stops when not visible.

## Themes (each a world, not a palette)

| Id | Title | Identity |
|---|---|---|
| ORRERY | Grand Complication | Luxury horology in macro: brass, steel, sapphire, ruby jewels, guilloché, warm key light, volumetric dust beams. |
| NEBULA | Event Horizon | Deep space: raymarched volumetric nebula, a black hole whose accretion disc is the seconds, lensing around the numerals. |
| ABYSS | Abyss | Under the sea: caustics, god rays, bioluminescence, liquid-glass numerals, the timer as draining water. |
| NEON_RAIN | Night Glass | Rain on a window over a neon city: droplets refracting bokeh, neon-tube numerals, wet reflections. |
| PRISM | Prism | Bright daylight: white marble, cut-glass prisms, spectral caustics and rainbow dispersion; the one light theme. |
| FORGE | Forge | Black iron and molten metal: glowing seams, pouring metal, embers, heat shimmer; numerals cast in liquid steel. |

A theme = `ThemeSpec` (Kotlin) + one fragment shader. It must respond visibly to every uniform group:
mode weights (each mode has its own composition inside the world), timer fraction/urgency/completion, stopwatch
sweep and laps, alarm ringing ramp (a sunrise-like awakening), touch, bursts, energy, veil, motion.

## Reliability rules (time & reliability)

- Alarms and timer ends use `AlarmManager.setAlarmClock()` (exact, Doze-exempt). Times are recomputed from the
  wall clock for alarms and from `elapsedRealtime` for timers; state is persisted in **device-protected** storage
  so it survives reboot before first unlock; `BootReceiver` reschedules.
- Ringing: `AlarmReceiver` → foreground `RingService` (wake lock, `AlarmVoice`, vibration, full-screen-intent
  notification) → `RingActivity`. The sound must start even if the activity never shows. Dismiss/snooze work from
  the notification too. Missed alarms (fired while powered off) are not rung late.
- Nothing about alarm accuracy may depend on the renderer, the activity, or the app being in memory.
