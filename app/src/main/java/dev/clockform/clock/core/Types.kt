package dev.clockform.clock.core

/** The four experiences, in swipe order; also the order of uMode's components in shaders. */
enum class Mode { CLOCK, ALARM, TIMER, STOPWATCH }

/**
 * The worlds. Names are stored in settings and alarms and never change; new ones are appended.
 * What each one is: styles/Styles.kt. Its shaders: assets/shaders/styles/<name in lower case>.glsl.
 */
enum class StyleId {
    ORRERY, NEBULA, ABYSS, NEON_RAIN, PRISM, FORGE,
    DEPARTURES, CATHODE, SUMI, BOREALIS, PAPERCUT, HANAMI, QUICKSILVER, KINETIC, BAUHAUS, ROSACE;

    companion object {
        fun of(name: String?): StyleId? = entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
    }
}

/** Shader detail, sprite counts and the highest render scale. The adaptive scale works below it. */
enum class Quality { LOW, MEDIUM, HIGH, ULTRA }

/** Interaction and event sounds; each world voices them with its own instruments. */
enum class Cue {
    TAP, DETENT, DETENT_MAJOR, MODE_SWIPE, THEME_CHANGE, PANEL_OPEN, PANEL_CLOSE, TOGGLE_ON, TOGGLE_OFF,
    START, PAUSE, RESUME, RESET, LAP,
    CLOCK_TICK, MINUTE_CHIME, HOUR_CHIME,
    TIMER_SET, TIMER_FINAL_TICK, TIMER_COMPLETE,
    ALARM_SET, ALARM_DELETE, ALARM_DISMISS, ALARM_SNOOZE,
}

/** One timer. Times are SystemClock.elapsedRealtime() millis, so they survive sleep and wall-clock changes. */
data class TimerSnapshot(
    /** Unique per timer (several can run at once); 0 = none. */
    val id: Int = 0,
    val label: String = "",
    val state: State = State.IDLE,
    /** The full length of the current step. */
    val durationMs: Long = 0L,
    /** RUNNING: elapsedRealtime at which it ends. */
    val endElapsed: Long = 0L,
    /** PAUSED: what was left. */
    val remainingMs: Long = 0L,
    /** Interval timers: work and rest lengths and rounds; [rounds] = 0 for a plain timer. */
    val workMs: Long = 0L,
    val restMs: Long = 0L,
    val rounds: Int = 0,
    /** Interval timers: the step now running, 0 = first work, 1 = first rest, 2 = second work ... */
    val step: Int = 0,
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

    val isInterval: Boolean get() = rounds > 0
    val isRest: Boolean get() = rounds > 0 && restMs > 0L && step % 2 == 1
    val round: Int get() = if (restMs > 0L) step / 2 + 1 else step + 1
    /** Steps in all: the last round has no rest after it. */
    val steps: Int get() = if (rounds <= 0) 1 else if (restMs > 0L) rounds * 2 - 1 else rounds
}

/** The stopwatch, elapsedRealtime based. */
data class StopwatchSnapshot(
    val running: Boolean = false,
    /** elapsedRealtime when the current run started (valid while running). */
    val startElapsed: Long = 0L,
    /** Time banked by earlier runs. */
    val accumulatedMs: Long = 0L,
    /** Elapsed totals at each lap press, oldest first. */
    val laps: List<Long> = emptyList(),
) {
    fun elapsedAt(nowElapsed: Long): Long = accumulatedMs + if (running) nowElapsed - startElapsed else 0L
}

/** Melodic alarm voices with long build-ups, synthesised (audio/). One for every world, and one for all of them. */
enum class AlarmTone(val title: String, val style: StyleId?) {
    DAWN("First Light", null), CELESTA("Celesta Orbit", StyleId.NEBULA), TIDE("Tidal Bells", StyleId.ABYSS), NEON("Night Drive", StyleId.NEON_RAIN),
    HOROLOGY("Grand Complication", StyleId.ORRERY), GLASS("Glass Harmonics", StyleId.PRISM), EMBER("Ember Rise", StyleId.FORGE),
    BOARDING("Boarding Call", StyleId.DEPARTURES), VALVES("Warm Valves", StyleId.CATHODE), KOTO("Morning Koto", StyleId.SUMI), CHOIR("Northern Choir", StyleId.BOREALIS),
    KALIMBA("Paper Morning", StyleId.PAPERCUT), LANTERN("Lantern Waltz", StyleId.HANAMI), MERCURY("Liquid Bells", StyleId.QUICKSILVER), MARIMBA("Clay Steps", StyleId.KINETIC),
    PRIMARY("Primary Colours", StyleId.BAUHAUS), CARILLON("Carillon", StyleId.ROSACE);

    companion object {
        fun of(style: StyleId): AlarmTone = entries.firstOrNull { it.style == style } ?: DAWN
    }
}

/** What it takes to stop an alarm for good (snoozing stays one touch). */
enum class WakeTask { NONE, SUMS, SHAKE }

/** Days are a bitmask, Monday = bit 0 ... Sunday = bit 6. 0 = once (the next time it is hour:minute). */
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
    /** The world to wake up in; null = the current one. */
    val style: StyleId? = null,
    /** Epoch millis of a pending snooze, 0 = none. */
    val snoozeUntil: Long = 0L,
    val snoozeMinutes: Int = 9,
    /** Epoch millis: occurrences up to here are skipped ("skip next"), 0 = none. */
    val skipUntil: Long = 0L,
    /** Silent light before the alarm, minutes. */
    val dawnMinutes: Int = 0,
    val task: WakeTask = WakeTask.NONE,
)
