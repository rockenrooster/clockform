package dev.clockform.clock.haptics

import android.os.VibrationEffect.Composition
import dev.clockform.clock.core.Cue

/** One primitive: [delayMs] is the gap after the previous primitive ends (composition semantics). */
internal class Hit(val prim: Int, val scale: Float, val delayMs: Int = 0)

/**
 * Haptic designs, one per cue, timed to the sound designs (see CueLevels.SWIPE_LAND / TOGGLE_GAP: the swipe lands
 * at 190 ms, toggles click twice 45 ms apart). Scales are before Settings.haptics × intensity.
 */
internal object HapticPatterns {
    private const val CLICK = Composition.PRIMITIVE_CLICK
    private const val TICK = Composition.PRIMITIVE_TICK
    private const val LOW_TICK = Composition.PRIMITIVE_LOW_TICK
    private const val THUD = Composition.PRIMITIVE_THUD
    private const val SPIN = Composition.PRIMITIVE_SPIN
    private const val QUICK_RISE = Composition.PRIMITIVE_QUICK_RISE
    private const val SLOW_RISE = Composition.PRIMITIVE_SLOW_RISE
    private const val QUICK_FALL = Composition.PRIMITIVE_QUICK_FALL

    private val none = emptyArray<Hit>()
    private val table: Array<Array<Hit>> = Array(Cue.entries.size) { none }

    init {
        fun set(c: Cue, vararg h: Hit) { table[c.ordinal] = arrayOf(*h) }
        set(Cue.TAP, Hit(CLICK, 0.5f))
        set(Cue.DETENT, Hit(TICK, 0.75f))
        set(Cue.DETENT_MAJOR, Hit(CLICK, 0.95f), Hit(LOW_TICK, 0.5f, 20))
        set(Cue.MODE_SWIPE, Hit(TICK, 0.3f), Hit(CLICK, 0.85f, 180))
        set(Cue.THEME_CHANGE, Hit(THUD, 0.7f), Hit(SLOW_RISE, 0.45f, 60), Hit(TICK, 0.6f, 40))
        set(Cue.PANEL_OPEN, Hit(QUICK_RISE, 0.45f), Hit(TICK, 0.4f, 20))
        set(Cue.PANEL_CLOSE, Hit(QUICK_FALL, 0.5f))
        set(Cue.TOGGLE_ON, Hit(TICK, 0.6f), Hit(CLICK, 0.8f, 38))
        set(Cue.TOGGLE_OFF, Hit(CLICK, 0.6f), Hit(LOW_TICK, 0.8f, 36))
        set(Cue.START, Hit(CLICK, 1f), Hit(QUICK_RISE, 0.4f, 20))
        set(Cue.PAUSE, Hit(CLICK, 0.8f), Hit(QUICK_FALL, 0.4f, 30))
        set(Cue.RESUME, Hit(CLICK, 0.85f), Hit(TICK, 0.5f, 40))
        set(Cue.RESET, Hit(SPIN, 0.5f), Hit(THUD, 0.8f, 40))
        set(Cue.LAP, Hit(CLICK, 1f), Hit(TICK, 0.5f, 8))
        // CLOCK_TICK: deliberately silent to the touch — a vibration every second would be wearing.
        set(Cue.MINUTE_CHIME, Hit(LOW_TICK, 0.5f), Hit(LOW_TICK, 0.4f, 400))
        set(Cue.HOUR_CHIME, Hit(THUD, 0.6f))
        set(Cue.TIMER_SET, Hit(CLICK, 0.7f), Hit(LOW_TICK, 0.5f, 50))
        set(Cue.TIMER_FINAL_TICK, Hit(TICK, 0.9f))
        set(Cue.TIMER_COMPLETE, Hit(THUD, 1f), Hit(SPIN, 0.6f, 60), Hit(QUICK_RISE, 0.8f, 120), Hit(CLICK, 1f, 20))
        set(Cue.ALARM_SET, Hit(CLICK, 0.8f), Hit(SLOW_RISE, 0.4f, 60))
        set(Cue.ALARM_DELETE, Hit(QUICK_FALL, 0.7f), Hit(THUD, 0.5f, 40))
        set(Cue.ALARM_DISMISS, Hit(THUD, 0.8f), Hit(QUICK_FALL, 0.5f, 40))
        set(Cue.ALARM_SNOOZE, Hit(LOW_TICK, 0.6f), Hit(LOW_TICK, 0.4f, 260))
    }

    fun of(c: Cue): Array<Hit> = table[c.ordinal]
}
