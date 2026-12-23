package dev.clockform.clock.audio

import dev.clockform.clock.core.Cue

/**
 * A world described by its instruments: a pitched voice, a click, a sweep, a sustained bed, a scatter of small sounds
 * and two rooms. [compose] writes every cue for them; [signature] lets a world write its own version of the cues that
 * are its character.
 */
internal abstract class KitVoice(sr: Float) : StyleVoice(sr) {
    /** The world's scale from its middle tonic upwards, MIDI, at least ten notes. */
    protected abstract val scale: IntArray
    /** Low middle register: what [bed] holds. */
    protected abstract val chord: IntArray
    /** Seconds between the notes of a run. */
    protected open val pace = 0.07f
    /** Reverb amounts for small gestures and for chimes. */
    protected open val wet = 0.24f
    protected open val wetBig = 0.34f
    /** The hour, the minute and a finished timer, as steps of the scale. */
    protected abstract val hourTune: IntArray
    protected open val minuteTune = intArrayOf(4, 7)
    protected abstract val doneTune: IntArray

    protected abstract fun Bus.note(t: Float, m: Int, vel: Float, pan: Float, decay: Float, rng: Rng)
    /** [weight] 0 = the smallest detent, 1 = something large locking. */
    protected abstract fun Bus.click(t: Float, vel: Float, weight: Float, pan: Float, rng: Rng, variant: Int)
    protected abstract fun Bus.sweep(t: Float, dur: Float, up: Boolean, vel: Float, rng: Rng)
    protected abstract fun Bus.bed(t: Float, notes: IntArray, dur: Float, vel: Float, rng: Rng)
    protected open fun Bus.dust(t: Float, dur: Float, count: Int, vel: Float, rng: Rng) = Unit
    protected abstract fun small()
    protected abstract fun large()
    /** The colour of the whole, before the room. */
    protected open fun Bus.colour() = Unit
    protected open fun signature(cue: Cue, variant: Int, rng: Rng): CueSample? = null

    protected fun s(k: Int): Int = scale[k.coerceIn(0, scale.size - 1)]

    protected fun Bus.run(t: Float, steps: IntArray, every: Float, vel: Float, decay: Float, rng: Rng, spread: Float = 0.5f) {
        for ((k, d) in steps.withIndex()) {
            val u = if (steps.size > 1) k / (steps.size - 1f) else 0.5f
            note(t + every * k, s(d), vel * (0.8f + 0.2f * u), (u * 2f - 1f) * spread, decay, rng)
        }
    }

    /** Builds a cue: the gesture, the world's colour, its room, a fade over the last quarter. */
    protected fun cue(c: Cue, seconds: Float, big: Boolean = false, amount: Float = if (big) wetBig else wet, block: Bus.() -> Unit): CueSample =
        make(seconds) {
            block()
            colour()
            if (big) large() else small()
            reverb(rv, amount)
            fadeOut(seconds * 0.72f, seconds)
        }.done(c)

    final override fun render(cue: Cue, variant: Int, rng: Rng): CueSample = signature(cue, variant, rng) ?: compose(cue, variant, rng)

    private fun compose(c: Cue, v: Int, rng: Rng): CueSample = when (c) {
        Cue.TAP -> cue(c, 0.9f) { click(0f, 0.8f, 0.25f, 0.08f * (v - 1.5f), rng, v); note(0.004f, s(intArrayOf(4, 2, 5, 3)[v % 4]), 0.28f, 0.1f * (v - 1.5f), 0.35f, rng) }
        Cue.DETENT -> cue(c, 0.45f, amount = wet * 0.5f) { click(0f, 0.7f, 0f, 0.1f * rng.bi(), rng, v) }
        Cue.DETENT_MAJOR -> cue(c, 1.2f, amount = wet * 0.8f) { click(0f, 0.8f, 0.6f, 0f, rng, v); note(0.003f, s(4 + v % 2), 0.34f, 0f, 0.55f, rng) }
        Cue.MODE_SWIPE -> cue(c, 1.5f) {
            sweep(0f, 0.34f, true, 0.7f, rng)
            click(CueLevels.SWIPE_LAND, 0.6f, 0.5f, 0.3f, rng, v)
            note(CueLevels.SWIPE_LAND, s(5), 0.4f, 0.3f, 0.6f, rng)
        }
        Cue.THEME_CHANGE -> cue(c, 5f, big = true) {
            sweep(0f, 0.9f, true, 0.5f, rng)
            bed(0f, chord, 3f, 0.5f, rng)
            run(0.35f, intArrayOf(0, 2, 4, 5, 7, 9), pace * 1.4f, 0.5f, 1.4f, rng, 0.7f)
            dust(0.7f, 2.4f, 40, 0.3f, rng)
        }
        Cue.PANEL_OPEN -> cue(c, 1.4f) { sweep(0f, 0.26f, true, 0.4f, rng); note(0.05f, s(2), 0.34f, -0.2f, 0.5f, rng); note(0.05f + pace, s(5), 0.4f, 0.2f, 0.6f, rng) }
        Cue.PANEL_CLOSE -> cue(c, 1.3f) { sweep(0f, 0.24f, false, 0.4f, rng); note(0.04f, s(5), 0.34f, 0.2f, 0.45f, rng); note(0.04f + pace, s(2), 0.38f, -0.2f, 0.55f, rng) }
        Cue.TOGGLE_ON -> cue(c, 0.9f) { click(0f, 0.6f, 0.2f, -0.12f, rng, 0); click(CueLevels.TOGGLE_GAP, 0.75f, 0.4f, 0.12f, rng, 1); note(CueLevels.TOGGLE_GAP, s(5), 0.4f, 0.12f, 0.45f, rng) }
        Cue.TOGGLE_OFF -> cue(c, 0.9f) { click(0f, 0.7f, 0.4f, 0.12f, rng, 1); click(CueLevels.TOGGLE_GAP, 0.55f, 0.1f, -0.12f, rng, 0); note(CueLevels.TOGGLE_GAP, s(2), 0.36f, -0.12f, 0.4f, rng) }
        Cue.START -> cue(c, 2.2f) { click(0f, 0.9f, 0.8f, 0f, rng, v); run(0.01f, intArrayOf(0, 4, 7), pace * 0.8f, 0.55f, 1f, rng, 0.4f); bed(0f, intArrayOf(chord[0], chord[chord.size / 2]), 1f, 0.35f, rng) }
        Cue.PAUSE -> cue(c, 1.4f) { click(0f, 0.7f, 0.5f, 0f, rng, v); note(0f, s(5), 0.45f, 0.15f, 0.6f, rng); note(pace, s(3), 0.42f, -0.15f, 0.7f, rng) }
        Cue.RESUME -> cue(c, 1.4f) { click(0f, 0.7f, 0.5f, 0f, rng, v); note(0f, s(3), 0.42f, -0.15f, 0.6f, rng); note(pace, s(5), 0.48f, 0.15f, 0.8f, rng) }
        Cue.RESET -> cue(c, 1.9f) { sweep(0f, 0.36f, false, 0.6f, rng); run(0f, intArrayOf(9, 7, 5, 4, 2), pace * 0.6f, 0.34f, 0.4f, rng, 0.5f); click(0.3f, 0.9f, 1f, 0f, rng, v); note(0.3f, s(0), 0.5f, 0f, 0.9f, rng) }
        Cue.LAP -> cue(c, 1.3f) { click(0f, 0.75f, 0.4f, 0f, rng, v); note(0f, s(8), 0.55f, 0.1f, 0.7f, rng); dust(0.02f, 0.3f, 6, 0.3f, rng) }
        Cue.CLOCK_TICK -> cue(c, 0.4f, amount = wet * 0.5f) { click(0f, if (v == 0) 0.6f else 0.5f, if (v == 0) 0.1f else 0f, if (v == 0) -0.06f else 0.06f, rng, v) }
        Cue.MINUTE_CHIME -> cue(c, 3.4f, big = true) { run(0f, minuteTune, 0.42f, 0.6f, 1.6f, rng, 0.25f); dust(0.2f, 1.2f, 8, 0.2f, rng) }
        Cue.HOUR_CHIME -> cue(c, 7f, big = true) {
            bed(0f, chord, 4.6f, 0.4f, rng)
            run(0.05f, hourTune, 0.46f, 0.62f, 2f, rng, 0.45f)
            note(0.05f + 0.46f * hourTune.size, s(hourTune.last()) - 12, 0.5f, 0f, 2.6f, rng)
            dust(1.5f, 3f, 26, 0.24f, rng)
        }
        Cue.TIMER_SET -> cue(c, 1.4f) { click(0f, 0.8f, 0.7f, 0f, rng, v); run(0.02f, intArrayOf(3, 5), pace, 0.45f, 0.7f, rng, 0.3f) }
        Cue.TIMER_FINAL_TICK -> cue(c, 0.8f, amount = wet * 0.7f) { click(0f, 0.8f, 0.5f, 0f, rng, v); note(0f, s(if (v == 0) 7 else 5), 0.5f, 0f, 0.35f, rng) }
        Cue.TIMER_COMPLETE -> cue(c, 5.5f, big = true) {
            click(0f, 1f, 1f, 0f, rng, v)
            run(0f, doneTune, pace * 1.3f, 0.6f, 1.6f, rng, 0.6f)
            val end = pace * 1.3f * doneTune.size + 0.12f
            for ((k, m) in intArrayOf(0, 2, 4, 7).withIndex()) note(end + 0.012f * k, s(m), 0.55f, -0.45f + 0.3f * k, 2f, rng)
            bed(0f, chord, 3.4f, 0.45f, rng)
            dust(0.3f, 3f, 60, 0.32f, rng)
        }
        Cue.ALARM_SET -> cue(c, 2.4f, big = true) { click(0f, 0.7f, 0.6f, 0f, rng, v); run(0.03f, intArrayOf(0, 4, 5, 7), pace * 1.1f, 0.48f, 1.2f, rng, 0.45f); bed(0f, intArrayOf(chord[0], chord.last()), 1.4f, 0.28f, rng) }
        Cue.ALARM_DELETE -> cue(c, 1.5f) { sweep(0f, 0.32f, false, 0.6f, rng); run(0.02f, intArrayOf(4, 2, 0), pace * 0.9f, 0.4f, 0.4f, rng, 0.35f); click(0.26f, 0.7f, 0.8f, 0f, rng, v) }
        Cue.ALARM_DISMISS -> cue(c, 4.4f, big = true) {
            bed(0f, chord, 2.6f, 0.5f, rng)
            run(0.04f, intArrayOf(0, 2, 4, 5, 7, 9), pace * 1.2f, 0.5f, 1.5f, rng, 0.6f)
            sweep(0f, 0.7f, true, 0.4f, rng)
            dust(0.4f, 2f, 30, 0.28f, rng)
        }
        Cue.ALARM_SNOOZE -> cue(c, 3f, big = true) { note(0f, s(4), 0.45f, 0.2f, 1.3f, rng); note(0.34f, s(2), 0.42f, -0.1f, 1.4f, rng); note(0.72f, s(0), 0.4f, 0f, 1.6f, rng); bed(0.1f, intArrayOf(chord[0]), 1.8f, 0.24f, rng) }
    }
}
