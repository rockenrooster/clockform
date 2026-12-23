# ClockForm

A clock, alarm, timer and stopwatch for Android in which time is physically there: sixteen worlds, drawn, played and
felt in real time by the phone itself. No photographs, no recordings, no Material.

![All sixteen worlds at eight minutes past ten](docs/worlds.jpg)

## Worlds

| | |
|---|---|
| **Event Horizon** | A black hole bends the stars behind the hour; the numerals are hot filaments. |
| **Grand Complication** | A watch movement filling the screen: gold, steel, rubies, wound by hand. |
| **Sumi** | Ink on washi. The numerals are painted stroke by stroke, the landscape is new every day. |
| **Night Glass** | Rain on the window, neon in the street. Wipe the glass. |
| **Papercut** | A paper valley that follows the real time of day. |
| **Quicksilver** | Mercury in a white room; tilt the phone to pour it. |
| **Abyss** | Glass numerals in deep water, sinking with the sun. |
| **Departures** | The split-flap board of an empty terminal. |
| **Yozakura** | Cherry blossom by lantern light: numerals made of petals. |
| **Cathode** | Glowing wire in glass tubes, on walnut. |
| **Borealis** | The sky dances over a frozen lake. |
| **Bauhaus** | A poster that keeps moving. |
| **Forge** | Numerals cast in steel, melted down and poured again. |
| **Prism** | Sunlight taken apart by cut glass. |
| **Kinetic** | Three thousand clay pins, one hour. |
| **Rose Window** | Sixty panes of light for a minute. |

Every world has its own numerals, its own way of showing seconds, a running timer, a stopwatch and an alarm, its own
instruments, soundscape and alarm piece, and lends its material to the controls.

## What it does

- **Clock**: world clocks, next alarm and running timers at a glance, hour chime; everything but the world fades away
  when it is left alone. **Bedside**: embers on black (light worlds turn into their own negative), wandering slowly, with sleep
  sounds that fade out.
- **Alarms** that ring on time: before the first unlock after a restart, a little late if the phone was just starting, and on even
  if the app itself is killed: seventeen pieces that grow from silence, morning
  light before the sound, snooze length per alarm, *skip next*, and if you like a task (sums, shaking) before it stops.
- **Timers**: up to eight at once, named, with your own lengths; **intervals** of work and rest with a chime.
- **Stopwatch**: laps with the best and the slowest, sharing, volume keys.
- Worlds by hand, a new one every day, or one for the day and one for the night.
- Live wallpaper, screensaver, home-screen widget, quick-settings tile, shortcuts; understands "set an alarm for seven".
- 60 to 144 Hz; the picture adapts to the phone to stay smooth.

Swipe sideways for clock, alarm, timer and stopwatch; up and down for the next world; touch and hold for all of them.

## Install

On a phone with Android 11 or later, download **`clockform.apk`** from the
[latest release](https://github.com/rockenrooster/clockform/releases/latest) and open it; Android asks once to allow installs from
the browser. Every release lists its signing certificate's SHA-256 and a `clockform.apk.sha256`.

Installed copies update themselves: when a newer build is out, a pill appears at the top and **Settings → Updates** downloads it,
checks it (size, SHA-256, same app, same key, newer build) and hands it to Android's installer. The app asks GitHub when it opens
(*Check on launch* turns that off). This is its only use of the network.

## Build

JDK 17, Android SDK (platform 37.2), Python 3; `glslangValidator` (Vulkan SDK or glslang-tools) for the shader check.

```powershell
scripts\build.ps1 [-Config debug|staging|release]   # staging = release code with the debug id: judge smoothness with it
scripts\build.ps1 -Task testDebugUnitTest           # alarm times, timers, updater, and every sound of every world
python scripts\check-shaders.py [world ...]         # every shader at every quality
scripts\emulator.ps1 ; scripts\shot.ps1 -Install -Name x -Do 'style SUMI; mode TIMER' ; scripts\emulator.ps1 -Stop
node scripts\preview\serve.mjs                      # worlds in a desktop browser, from the same shader files
```

How it is made: [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Releases

Every push to `main` runs `.github/workflows/release.yml`: shader check, unit tests, signed release `build-<n>` (n = the commit
count = `versionCode`) with `clockform.apk`, its `.sha256` and `mapping.txt`. Signing uses the repository secrets
`CF_KEYSTORE_BASE64`, `CF_KEYSTORE_PASSWORD`, `CF_KEY_ALIAS`, `CF_KEY_PASSWORD`, made once by `scripts\release-key.ps1`. Without
them a build is debug-signed and not published. Local builds have build number 0 and never ask for updates.
