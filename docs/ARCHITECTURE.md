# ClockForm 2 — architecture

One activity shows one of sixteen worlds; the interface is a thin Compose layer over it. Alarms and timers never depend
on either. Kotlin, Compose *foundation* only (no Material), OpenGL ES 3.0, minSdk 30.

```
core/      Types (Mode, StyleId, Cue, timers, alarms), SceneState (what one scene shows), TimeBus (time shared by all scenes), SettingsStore
styles/    the registry of worlds (titles, colours, material, label font) and the small simulations two of them need
engine/    the renderer; one SceneThread per surface. FlatScene draws a plain clock where there is no OpenGL ES 3
audio/     synthesis: cues, soundscapes, alarm pieces; Mixer (low latency), AlarmVoice (alarm stream)
haptics/   one pattern per cue; the breathing wake-up vibration
alarm/     alarms, timers, stopwatch, scheduling, the ring service and the ring screen
ui/        the interface: Stage (gestures, bars), pages, sheets, controls (Kit), materials (Material), icons, RingScreen
extras/    live wallpaper, screensaver, sleep sounds, home-screen widget, tile, shortcuts, assistant intents
update/    the in-app updater (GitHub releases); its face is ui/UpdateUi.kt
dev/       remote control for debug and staging builds
```

## One truth for time

`TimeBus` holds the timers, the stopwatch and the next alarm (elapsedRealtime based where it matters). The controllers in
`alarm/` write it, every scene reads it each frame. A scene itself is described by a `SceneState`: the host writes plain
volatile fields (mode, box for the numerals, veil, night, ringing ...), the engine does all smoothing. So the activity, the
ring screen, the screensaver and the wallpaper are the same code with different hosts.

## Engine

A world is one GLSL file, `assets/shaders/styles/<id>.glsl`, divided by `//@` lines:

| Section | What it is |
|---|---|
| `//@hero` | the numerals: line or stack, glyph set, pen, weight, how they change |
| `//@post` | exposure, bloom, vignette, grain, saturation, contrast |
| `//@common` | code for all sections |
| `//@frame` | values that are the same for the whole picture, one `type name = value;` a line: worked out once per frame (in the vertex shader), there for back, main and numerals |
| `//@bake NAME` | a texture made once per size on the loader thread, in tiles: a whole `void main()` that writes `o` |
| `//@back` | soft things at 1/4 size: `vec4 back(vec2 P)` |
| `//@main` | the scene at the adaptive scale: `vec3 world(vec2 P)` |
| `//@sprites NAME` | instanced quads: `//@vert`, `//@frag` with `vec4 sprite()` |
| `//@numerals` | the numerals' material: `vec4 numeral(vec2 P)`, premultiplied, HDR |

`P` is in screen pixels from the bottom left. `lib/frame.glsl` documents the uniform block all programs share; `lib/core.glsl`,
`lib/ink.glsl` and `lib/hero.glsl` have the tools (noise, distance to the numerals, their light).

A frame: **field** (distance to the numerals, as fine as they are painted, only the figures that changed) → **glyph light** (the numerals small and blurred: what
they throw on the world) → **back** → **main** + sprites (HDR, adaptive scale; the last frame's bloom is added here) → **bloom** →
**ink** (the numerals' material) → **final** (native size: tone mapping, crisp outlines, labels, front sprites).

- *Glyphs* are pen strokes (`assets/glyphs/*.txt`) or a system font's outlines, turned into atlases on the GPU. No image files.
- *Loader*: its own thread and shared context; compiles, bakes, warms up; the old world runs on until the new one is ready, then
  is frozen into a texture and wiped away. Program binaries are cached in `cacheDir/gl2`.
- *Load control*: GL fences measure how long the GPU takes; `SceneScale` moves the scale of main, field and ink (outlines are
  sharpened when they are brought to the screen). It is remembered per world. Small figures would suffer: the *loupe* paints
  them once more at the screen's own resolution, which costs next to nothing.
- *Frame pacing*: a Choreographer on the render thread; the display's rate while something happens, calmer at rest, 30 at night and
  behind a sheet that covers the world.
- *Night*: the final pass turns everything to embers; a light world (`uBase.w`) becomes its own negative, or it would light the room.
- Nothing is allocated per frame.

What keeps a world fast on a phone (all of it learned the hard way; `stats on` logs the GPU time of every pass):

- A `continue` or `return` inside a loop over things saves nothing: the compiler computes both sides for every pixel. What covers
  little of the screen (clouds, screws, sails) belongs in `//@sprites`, not in `//@main`.
- What does not depend on the pixel belongs in `//@frame`: positions, palettes, angles.
- Tables are `const` and outside functions. An array filled inside a function is copied to memory for every pixel: one such table
  made a pass take 319 ms instead of 5.
- When the GPU is full, the interface waits for it too: a slow world makes scrolling stutter.
- Vertices that each look round for themselves, with multisampling, can bring a GPU down altogether (Kinetic did, on an
  Adreno 619 at 30 fps, whenever the system wanted the GPU in between). What is the same for a whole pin is worked out once.

**A lost GPU.** After a fault some drivers go on accepting commands and draw nothing any more, without telling anyone. `Pulse` paints
one texel a second and reads it back; when it does not arrive, `SceneThread` starts again with a new context, the second time
without multisampling. The dead context may only be let go and destroyed: making it current once more ends the process.

## Sound and touch

`Feedback.cue(cue)` plays both, the vibration delayed by the measured audio latency. Each world has a `StyleVoice` that renders
every `Cue` ahead of time (`CueBank`, kept in `cacheDir/cues`; raise `CueBank.VERSION` when any cue changes). The ten newer worlds
describe their instruments (`KitVoice`) and compose only their signature cues themselves. `AmbientEngine` plays the soundscapes on
the mixer thread. `AlarmSynth` performs a `Score` that grows over the alarm's ramp. `AudioTest` renders everything; with
`CF_AUDIO_DIR` set it writes WAV files that `scripts/listen.py` turns into spectrograms.

## Alarms

The rules that must not break:

1. `setAlarmClock` for alarms and timers, one entry per timer; everything is stored in device-protected JSON (`JsonFile`, atomic),
   so it works before the first unlock. `BootReceiver` re-derives all triggers after a reboot, an update, a clock or zone change.
   What was due while the phone was off or starting still rings up to 15 minutes late (`AlarmMath.graceAfterStart`).
   `JsonFile` writes on its own thread (a full disk once froze the app for seven seconds); whoever ends right after a change, a
   broadcast or a service, calls `JsonFile.settle()` first.
2. `RingService` rings, vibrates and times out by itself. `RingActivity` only shows and passes on decisions; opening the app while
   something rings leads to it.
3. If the service may not start, the full-screen notification starts it through the activity (`postRingFallback`).
   Android opens the full screen, and wakes the display, only for a notification that is *new*: a ring that follows another one
   (an ignored timer, the morning light) takes the other number (`RingService.post`). Test it with the display off.
4. A vibration must be renewed or it stops by itself (`Haptics.alarmPulse`).
   If the process dies while an alarm rings, Android hands the same order to a new `RingService` (`START_REDELIVER_INTENT`).
5. Only one voice is ever heard; overlapping alarms join or queue.
6. Class names, JSON keys and `StyleId`/`AlarmTone` names are stored on phones: never rename them.

New in 2: skip the next occurrence, snooze length per alarm, morning light (`RingKind.DAWN`: a silent session before the alarm, with
its own scheduler entry, so its failure cannot touch the alarm), wake-up tasks (only the ring screen can stop such an alarm),
interval timers (`TimerBook.advance`).

## Interface

`Stage` is the state (mode, panel, bedside, the alarm being edited); `StageScreen` lays out the layers and translates state into
`SceneState`. Pages use `Controls`, which measures them and gives the numerals whatever room is left. The current world lends the
interface its colours, lettering and `Material` (glass, crystal, metal, ink, flaps, poster, neon, card, clay); controls only
report how far they are pressed and switched on. Colours are read while drawing, so changing worlds does not recompose.
`Fx` fires sound, touch and a pulse in the world together. Motion scales with `Settings.motion`.

- Nothing in the interface moves for ever. One glow that never stopped kept all of it drawing at 60 fps; rings advance a pixel at
  a time, glows come to rest. `dumpsys gfxinfo <package> reset`, five seconds, `dumpsys gfxinfo <package>`: a page at rest draws
  one frame a second.
- Times read x:xx without a zero in front (8:05, 5:00, 0:07.45), in figures, words, notifications and the widget, in 12 and 24
  hours: `Numerals`, `Format`, `clockPattern`; `FormatTest` watches over it.
- A note stands above the controls (`Stage.brink`), never on them; what is removed can be taken back.

## Development

`scripts/preview` renders worlds in a browser (`node scripts/preview/serve.mjs`, then `/shot?file=...&style=...`) with the same
shader sources; `check-shaders.py` compiles every shader as the engine assembles it. On a device `DevReceiver` changes worlds,
freezes the time, shows load statistics, reloads shaders pushed to `files/dev` and pretends to be a smaller phone with larger
type (`room 1.23 1.3`).
