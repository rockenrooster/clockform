package dev.clockform.clock.core

import java.util.concurrent.ConcurrentLinkedQueue

// Shared types every package agrees on. See docs/ARCHITECTURE.md. Change only with every owner's callers in mind.

/** The four experiences. Index order is the swipe order and the uModeW component order in shaders. */
enum class Mode { CLOCK, ALARM, TIMER, STOPWATCH }

/** Radically different worlds, not palettes. Index = uTheme in shaders (unused by themes themselves). */
enum class ThemeId { ORRERY, NEBULA, ABYSS, NEON_RAIN, PRISM, FORGE }

/** Graphics quality. Engine: render scale, bloom mips, particle counts, shader loop counts (uQuality = ordinal). */
enum class Quality { LOW, MEDIUM, HIGH, ULTRA }

/** User settings. Volumes and strengths 0..1. motion 0 = reduced motion (no camera drift, no shake, soft fades). */
data class Settings(
    val theme: ThemeId = ThemeId.ORRERY,
    val quality: Quality = Quality.HIGH,
    /** 0 = the display's native rate (60/90/120/144); otherwise a cap, e.g. 60 or 30. */
    val fpsCap: Int = 0,
    /** Lets the engine lower the render scale to hold the frame budget. */
    val adaptiveResolution: Boolean = true,
    val motion: Float = 1f,
    val masterVolume: Float = 0.8f,
    val uiVolume: Float = 0.7f,
    val ambientOn: Boolean = true,
    val ambientVolume: Float = 0.45f,
    /** Audible seconds tick on the clock screen. */
    val clockTick: Boolean = false,
    /** 0 = haptics off. */
    val haptics: Float = 0.8f,
    /** null = follow the system's 24-hour setting. */
    val use24h: Boolean? = null,
)

/** Interaction and event sounds. The sound engine voices each one in the current theme's timbre. */
enum class Cue {
    TAP, DETENT, DETENT_MAJOR, MODE_SWIPE, THEME_CHANGE, PANEL_OPEN, PANEL_CLOSE, TOGGLE_ON, TOGGLE_OFF,
    START, PAUSE, RESUME, RESET, LAP,
    CLOCK_TICK, MINUTE_CHIME, HOUR_CHIME,
    TIMER_SET, TIMER_FINAL_TICK, TIMER_COMPLETE,
    ALARM_SET, ALARM_DELETE, ALARM_DISMISS, ALARM_SNOOZE,
}

/** Melodic alarm voices with long atmospheric build-ups (synthesised in alarm audio, never sample files). */
enum class AlarmTone(val title: String) {
    DAWN("First Light"), CELESTA("Celesta Orbit"), TIDE("Tidal Bells"), NEON("Night Drive"), HOROLOGY("Grand Complication"),
    GLASS("Glass Harmonics"), EMBER("Ember Rise")
}

/** Days are a bitmask, Monday = bit 0 ... Sunday = bit 6. 0 = one-shot (next occurrence of hour:minute). */
data class Alarm(
    val id: Int,
    val hour: Int,
    val minute: Int,
    val days: Int = 0,
    val enabled: Boolean = true,
    val label: String = "",
    val tone: AlarmTone = AlarmTone.DAWN,
    /** Seconds from silence to full volume. */
    val rampSeconds: Int = 60,
    val vibrate: Boolean = true,
    /** null = the current app theme. */
    val theme: ThemeId? = null,
    /** Epoch millis of a pending snooze, 0 = none. */
    val snoozeUntil: Long = 0L,
)

/** Timer state. Times are SystemClock.elapsedRealtime() millis so they survive sleep and wall-clock changes. */
data class TimerSnapshot(
    /** Unique per timer (several can run at once); 0 = none. */
    val id: Int = 0,
    /** Optional user label, e.g. "Tea". */
    val label: String = "",
    val state: State = State.IDLE,
    /** The full length set by the user. */
    val durationMs: Long = 0L,
    /** RUNNING: elapsedRealtime at which it ends. */
    val endElapsed: Long = 0L,
    /** PAUSED: what was left. */
    val remainingMs: Long = 0L,
) {
    enum class State { IDLE, RUNNING, PAUSED, RINGING }

    fun remainingAt(nowElapsed: Long): Long = when (state) {
        State.RUNNING -> (endElapsed - nowElapsed).coerceAtLeast(0L)
        State.PAUSED -> remainingMs
        State.IDLE -> durationMs
        State.RINGING -> 0L
    }

    /** 1 = full, 0 = done. */
    fun fractionAt(nowElapsed: Long): Float =
        if (durationMs <= 0L) 0f else (remainingAt(nowElapsed).toFloat() / durationMs).coerceIn(0f, 1f)
}

/** Stopwatch state, elapsedRealtime-based. */
data class StopwatchSnapshot(
    val running: Boolean = false,
    /** elapsedRealtime when the current run started (valid while running). */
    val startElapsed: Long = 0L,
    /** Time banked by previous runs. */
    val accumulatedMs: Long = 0L,
    /** Lap split totals (elapsed at each lap press), oldest first. */
    val laps: List<Long> = emptyList(),
) {
    fun elapsedAt(nowElapsed: Long): Long = accumulatedMs + if (running) nowElapsed - startElapsed else 0L
}

enum class BurstKind { TAP, LAP, START, STOP, RESET, TIMER_SET, TIMER_COMPLETE, MILESTONE, ALARM_SET, ALARM_DISMISS, THEME_CHANGE, MODE_CHANGE }

sealed interface SceneEvent {
    /** action: 0 down, 1 move, 2 up. Coordinates in surface pixels. */
    data class Touch(val x: Float, val y: Float, val action: Int) : SceneEvent
    /** A visual impulse; x,y in surface pixels (NaN = centre of the hero numerals). strength 0..1+. */
    data class Burst(val kind: BurstKind, val x: Float = Float.NaN, val y: Float = Float.NaN, val strength: Float = 1f) : SceneEvent
}

/**
 * The one-way channel from the app (main thread) to the renderer (GL thread). Fields are read every frame; the
 * engine smooths every change itself (no field here needs to be animated by the writer).
 */
object SceneBus {
    @Volatile var theme: ThemeId = ThemeId.ORRERY
    @Volatile var mode: Mode = Mode.CLOCK
    /** Continuous mode position while the user drags between modes (e.g. 1.4 = 40% from ALARM to TIMER); NaN = settled on [mode]. */
    @Volatile var modeDrag: Float = Float.NaN
    @Volatile var quality: Quality = Quality.HIGH
    @Volatile var fpsCap: Int = 0
    @Volatile var adaptiveResolution: Boolean = true
    @Volatile var motion: Float = 1f
    @Volatile var use24h: Boolean = false

    /** The focused timer (the one the hero shows and uTimer describes). */
    @Volatile var timer: TimerSnapshot = TimerSnapshot()
    /** Every timer, focused one included, in creation order. Several may run at once. */
    @Volatile var timers: List<TimerSnapshot> = emptyList()
    @Volatile var stopwatch: StopwatchSnapshot = StopwatchSnapshot()
    /** Epoch millis of the next enabled alarm, 0 = none. */
    @Volatile var nextAlarmAt: Long = 0L
    /** While the user turns the timer dial: the duration to preview in ms; -1 = not dialling. */
    @Volatile var dialPreviewMs: Long = -1L

    /** 0 = not ringing; else the alarm/timer wake intensity ramp 0..1 (set by the ring screen each frame or so). */
    @Volatile var ringing: Float = 0f
    /** Wall-clock hour:minute shown while ringing (the alarm's own time), -1 = none. */
    @Volatile var ringingMinuteOfDay: Int = -1
    /** 0..1: an overlay panel is open; the scene recedes (defocus, dim, slow down). */
    @Volatile var veil: Float = 0f
    /** Pixels the UI wants kept clear at the bottom (controls) and top (status bar), for hero text layout. */
    @Volatile var insetBottomPx: Float = 0f
    @Volatile var insetTopPx: Float = 0f
    /** Pixels kept clear at the sides (landscape: the UI puts controls in a side column). The hero is centred
     *  horizontally between insetLeftPx and width - insetRightPx, and sized to fit that band. */
    @Volatile var insetLeftPx: Float = 0f
    @Volatile var insetRightPx: Float = 0f
    /** Written by the engine (renderer → UI): where the settled hero numerals actually are, in surface pixels, after
     *  clamping (the target position, not mid-animation). NaN until the first layout. The timer dial centres on it. */
    @Volatile var heroCenterXPx: Float = Float.NaN
    @Volatile var heroCenterYPx: Float = Float.NaN

    val events = ConcurrentLinkedQueue<SceneEvent>()
    fun post(event: SceneEvent) { events.add(event) }
}
