package dev.clockform.clock.haptics

import android.os.VibrationEffect.Composition
import dev.clockform.clock.core.Cue
import dev.clockform.clock.core.StyleId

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

    /** What a control is made of can be felt: hard things click, soft ones thud, glass only ticks. */
    private enum class Feel { HARD, SOFT, GLASS }
    private fun feel(s: StyleId) = when (s) {
        StyleId.ORRERY, StyleId.FORGE, StyleId.DEPARTURES, StyleId.CATHODE, StyleId.BAUHAUS -> Feel.HARD
        StyleId.SUMI, StyleId.PAPERCUT, StyleId.HANAMI, StyleId.KINETIC, StyleId.QUICKSILVER -> Feel.SOFT
        else -> Feel.GLASS
    }
    private val soft = mapOf(
        Cue.TAP to arrayOf(Hit(LOW_TICK, 0.9f)), Cue.DETENT to arrayOf(Hit(LOW_TICK, 0.7f)), Cue.DETENT_MAJOR to arrayOf(Hit(THUD, 0.45f)),
        Cue.TOGGLE_ON to arrayOf(Hit(LOW_TICK, 0.6f), Hit(THUD, 0.5f, 34)), Cue.TOGGLE_OFF to arrayOf(Hit(THUD, 0.4f), Hit(LOW_TICK, 0.7f, 30)), Cue.LAP to arrayOf(Hit(THUD, 0.7f), Hit(TICK, 0.4f, 8)),
    )
    private val glass = mapOf(
        Cue.TAP to arrayOf(Hit(TICK, 0.95f)), Cue.DETENT to arrayOf(Hit(TICK, 0.6f)), Cue.DETENT_MAJOR to arrayOf(Hit(CLICK, 0.75f), Hit(TICK, 0.35f, 24)),
    )

    /** A run of [n] taps, [gaps] ms apart. */
    private fun run(prim: Int, n: Int, scale: (Int) -> Float, gap: (Int) -> Int) = Array(n) { Hit(prim, scale(it), if (it == 0) 0 else gap(it)) }

    /** Arriving in a world, in time with its THEME_CHANGE sound. */
    private fun arrival(s: StyleId): Array<Hit> = when (s) {
        StyleId.DEPARTURES -> run(TICK, 14, { 0.35f + 0.04f * it }, { 60 + it * 11 })                                  // the board turns over and settles
        StyleId.CATHODE -> arrayOf(Hit(THUD, 0.9f), Hit(CLICK, 0.4f, 320), Hit(CLICK, 0.4f, 118), Hit(CLICK, 0.45f, 118), Hit(CLICK, 0.5f, 118), Hit(CLICK, 0.55f, 118), Hit(CLICK, 0.6f, 118))
        StyleId.SUMI -> arrayOf(Hit(SLOW_RISE, 0.55f), Hit(QUICK_FALL, 0.5f, 60))
        StyleId.BOREALIS -> arrayOf(Hit(CLICK, 0.9f), Hit(CLICK, 0.55f, 205), Hit(TICK, 0.5f, 165))
        StyleId.PAPERCUT -> arrayOf(Hit(CLICK, 0.6f), Hit(CLICK, 0.65f, 158), Hit(CLICK, 0.6f, 148), Hit(LOW_TICK, 0.6f, 335), Hit(LOW_TICK, 0.6f, 188), Hit(LOW_TICK, 0.6f, 188), Hit(LOW_TICK, 0.7f, 188))
        StyleId.HANAMI -> arrayOf(Hit(THUD, 0.9f), Hit(THUD, 0.5f, 400), Hit(THUD, 0.75f, 190))
        StyleId.QUICKSILVER -> run(LOW_TICK, 9, { 0.3f + 0.05f * it }, { 24 + it * 18 }) + Hit(THUD, 1f, 40)          // drops run together
        StyleId.KINETIC -> run(CLICK, 9, { 0.9f - 0.08f * it }, { (400 * Math.pow(0.74, it - 1.0)).toInt() - 10 })     // a ball let go
        StyleId.BAUHAUS -> arrayOf(Hit(CLICK, 0.8f), Hit(CLICK, 0.8f, 238), Hit(CLICK, 0.8f, 238), Hit(THUD, 1f, 238))
        StyleId.ROSACE -> arrayOf(Hit(CLICK, 0.8f), Hit(LOW_TICK, 0.6f, 265), Hit(LOW_TICK, 0.6f, 325), Hit(SLOW_RISE, 0.4f, 60))
        StyleId.ORRERY -> run(TICK, 7, { 0.5f }, { 88 }) + Hit(THUD, 0.7f, 90)
        StyleId.FORGE -> arrayOf(Hit(THUD, 1f), Hit(TICK, 0.4f, 60), Hit(THUD, 0.8f, 320))
        StyleId.NEON_RAIN -> arrayOf(Hit(CLICK, 0.7f), Hit(TICK, 0.5f, 60), Hit(TICK, 0.4f, 34), Hit(CLICK, 0.8f, 130))
        StyleId.PRISM -> run(TICK, 8, { 0.35f + 0.06f * it }, { 42 })
        StyleId.ABYSS -> arrayOf(Hit(SLOW_RISE, 0.5f), Hit(THUD, 0.4f, 40))
        StyleId.NEBULA -> arrayOf(Hit(THUD, 0.7f), Hit(SLOW_RISE, 0.45f, 60), Hit(TICK, 0.6f, 40))
    }
    private val arrivals = arrayOfNulls<Array<Hit>>(StyleId.entries.size)

    fun of(c: Cue, s: StyleId): Array<Hit> {
        if (c == Cue.THEME_CHANGE) return arrivals[s.ordinal] ?: arrival(s).also { arrivals[s.ordinal] = it }
        return when (feel(s)) { Feel.HARD -> null; Feel.SOFT -> soft[c]; Feel.GLASS -> glass[c] } ?: table[c.ordinal]
    }
}
