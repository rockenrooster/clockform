package dev.clockform.clock.audio

import dev.clockform.clock.core.Cue

/**
 * ABYSS — under the sea. Resonant bubbles, sonar pings, muffled bells, whale-like glides, water swishes; a dark
 * damped space and a lowpassed finish so everything sounds heard through water. Key: C# minor.
 */
internal class AbyssVoice(sr: Float) : StyleVoice(sr) {
    private val cs4 = 61; private val e4 = 64; private val gs4 = 68; private val b4 = 71
    private val cs5 = 73; private val e5 = 76; private val gs5 = 80; private val b5 = 83; private val cs6 = 85

    private fun cave() = rv.set(1.8f, 3.5f, 1800f, 0.02f, 0.75f)
    private fun near() = rv.set(1.1f, 1.6f, 2200f, 0.012f, 0.7f)

    private fun Bus.bubbleTrail(t: Float, dur: Float, rng: Rng, count: Int, fLo: Float, fHi: Float, vel: Float, rising: Boolean = true) {
        for (k in 0 until count) {
            val u = k.toFloat() / count
            val f = if (rising) lerp(fLo, fHi, u) else lerp(fHi, fLo, u)
            bubble(t + u * dur + 0.01f * rng.next(), f * rng.range(0.85f, 1.15f), vel * rng.range(0.5f, 1f), rng.bi() * 0.6f, rise = rng.range(0.08f, 0.2f))
        }
    }

    override fun render(cue: Cue, variant: Int, rng: Rng): CueSample = when (cue) {
        Cue.TAP -> make(0.9f) {
            val f0 = floatArrayOf(620f, 760f, 540f, 880f)[variant % 4]
            bubble(0f, f0, 0.8f, 0.1f * rng.bi(), rise = 0.12f)
            bubble(0.012f, f0 * 1.6f, 0.22f, 0.2f * rng.bi(), rise = 0.15f)
            near(); reverb(rv, 0.2f)
            lowpass(6000f)
        }.done(cue)

        Cue.DETENT -> make(0.6f) {
            thump(0f, 300f * (1f + 0.04f * rng.bi()), 0.45f, decay = 0.03f, drop = 1.4f)
            noiseBurst(0f, 0.001f, rng, 800f, 4000f, 0.35f)
            bubble(0.002f, 1400f * rng.range(0.85f, 1.15f), 0.18f, 0.1f * rng.bi(), rise = 0.2f)
            near(); reverb(rv, 0.15f)
            lowpass(4500f)
        }.done(cue)

        Cue.DETENT_MAJOR -> make(2f) {
            thump(0f, 240f, 0.55f, decay = 0.05f, drop = 1.5f)
            noiseBurst(0f, 0.0012f, rng, 700f, 3500f, 0.35f)
            bell(0.003f, hz(cs6), 0.45f, 0f, rng, decay = 0.5f, bright = 0.5f)
            near(); reverb(rv, 0.25f)
            lowpass(3800f)
        }.done(cue)

        Cue.MODE_SWIPE -> make(1.6f) {
            whoosh(0f, 0.45f, 200f, 1500f, 0.8f, 0.45f, -0.6f, 0.6f, rng, peak = 0.42f)
            bubbleTrail(0.05f, 0.25f, rng, 8, 600f, 1600f, 0.3f)
            thump(CueLevels.SWIPE_LAND, 180f, 0.45f, decay = 0.08f, drop = 1.6f)
            bubble(CueLevels.SWIPE_LAND, 700f, 0.4f, 0.2f, rise = 0.12f)
            near(); reverb(rv, 0.25f)
            lowpass(5000f)
        }.done(cue)

        Cue.THEME_CHANGE -> make(6f) {
            swell(0f, 55f, 3.5f, 0.35f, attackFrac = 0.35f, harm = 0.8f)
            whale(0f, 220f, 330f, 2.6f, 0.55f, -0.3f)
            bubbleTrail(0.1f, 1.6f, rng, 25, 500f, 1800f, 0.3f)
            ping(0.2f, hz(cs6 + 5), 0.35f, 0.3f, decay = 2.5f)
            cave(); reverb(rv, 0.5f)
            lowpass(4200f)
            fadeOut(4.8f, 6f)
        }.done(cue)

        Cue.PANEL_OPEN -> make(1.6f) {
            bubbleTrail(0f, 0.3f, rng, 10, 500f, 1400f, 0.35f)
            whoosh(0f, 0.3f, 250f, 900f, 0.8f, 0.2f, -0.2f, 0.2f, rng)
            near(); reverb(rv, 0.22f)
            lowpass(5000f)
        }.done(cue)

        Cue.PANEL_CLOSE -> make(1.5f) {
            whoosh(0f, 0.3f, 900f, 200f, 0.8f, 0.3f, 0.2f, -0.2f, rng)
            bubbleTrail(0f, 0.2f, rng, 5, 500f, 1200f, 0.3f, rising = false)
            thump(0.2f, 120f, 0.3f, decay = 0.1f, drop = 1.6f)
            near(); reverb(rv, 0.22f)
            lowpass(4500f)
        }.done(cue)

        Cue.TOGGLE_ON -> make(0.9f) {
            bubble(0f, 700f, 0.7f, -0.1f, rise = 0.12f)
            bubble(CueLevels.TOGGLE_GAP, 1050f, 0.75f, 0.1f, rise = 0.15f)
            near(); reverb(rv, 0.2f)
            lowpass(6000f)
        }.done(cue)

        Cue.TOGGLE_OFF -> make(0.9f) {
            bubble(0f, 1050f, 0.7f, 0.1f, rise = 0.1f)
            bubble(CueLevels.TOGGLE_GAP, 640f, 0.75f, -0.1f, rise = 0.08f)
            near(); reverb(rv, 0.2f)
            lowpass(5000f)
        }.done(cue)

        Cue.START -> make(3.2f) {
            thump(0f, 110f, 0.45f, decay = 0.15f, drop = 1.8f)
            ping(0f, hz(gs5), 0.7f, 0f, decay = 1.6f)
            echoFx.set(0.32f, 0.33f, 0.35f, 1500f, 0.7f); echo(echoFx, 0.35f)
            cave(); reverb(rv, 0.35f)
            lowpass(4500f)
            fadeOut(2.4f, 3.2f)
        }.done(cue)

        Cue.PAUSE -> make(2.2f) {
            ping(0f, hz(e5), 0.5f, 0.15f, decay = 0.8f)
            ping(0.12f, hz(cs5), 0.42f, -0.15f, decay = 0.9f)
            cave(); reverb(rv, 0.3f)
            lowpass(3500f)
            fadeOut(1.6f, 2.2f)
        }.done(cue)

        Cue.RESUME -> make(2.2f) {
            ping(0f, hz(gs5), 0.55f, 0f, decay = 1.1f)
            bubble(0.01f, 900f, 0.2f, 0.3f)
            cave(); reverb(rv, 0.3f)
            lowpass(4500f)
            fadeOut(1.6f, 2.2f)
        }.done(cue)

        Cue.RESET -> make(2.2f) {
            whoosh(0f, 0.5f, 1500f, 120f, 0.7f, 0.5f, 0.6f, -0.6f, rng, peak = 0.3f)
            bubbleTrail(0f, 0.4f, rng, 18, 400f, 1700f, 0.3f)
            thump(0.35f, 70f, 0.7f, decay = 0.35f, drop = 2f)
            cave(); reverb(rv, 0.3f)
            lowpass(4000f)
            fadeOut(1.6f, 2.2f)
        }.done(cue)

        Cue.LAP -> make(2.2f) {
            ping(0f, hz(cs6), 0.6f, 0.1f, decay = 1.2f)
            bubble(0.005f, 1200f, 0.2f, -0.2f)
            cave(); reverb(rv, 0.3f)
            lowpass(5000f)
            fadeOut(1.6f, 2.2f)
        }.done(cue)

        Cue.CLOCK_TICK -> make(0.5f) {
            thump(0f, if (variant == 0) 420f else 360f, 0.5f, if (variant == 0) -0.06f else 0.06f, decay = 0.04f, drop = 1.3f)
            noiseBurst(0f, 0.0008f, rng, 600f, 2500f, 0.2f)
            near(); reverb(rv, 0.2f)
            lowpass(3000f)
        }.done(cue)

        Cue.MINUTE_CHIME -> make(4.6f) {
            bell(0f, hz(cs5), 0.75f, -0.2f, rng, decay = 1.5f, bright = 0.4f)
            bell(0.55f, hz(gs4), 0.7f, 0.2f, rng, decay = 1.5f, bright = 0.4f)
            cave(); reverb(rv, 0.45f)
            lowpass(2600f)
            fadeOut(3.6f, 4.6f)
        }.done(cue)

        Cue.HOUR_CHIME -> make(8.4f) {
            whale(0.5f, 180f, 260f, 4f, 0.3f, -0.4f, lp = 900f)
            val mel = intArrayOf(gs4, e5, cs5, b4)
            for ((k, m) in mel.withIndex()) bell(0.55f * k, hz(m), 0.7f, -0.3f + 0.2f * k, rng, decay = 1.4f, bright = 0.45f)
            bell(2.4f, hz(cs4 + 12), 0.85f, 0f, rng, decay = 1.8f, bright = 0.4f)
            swell(2.4f, hz(cs4 - 24), 4f, 0.3f, attackFrac = 0.2f, harm = 0.8f)
            ping(3.4f, hz(gs5), 0.25f, 0.4f, decay = 2f)
            cave(); reverb(rv, 0.45f)
            lowpass(2800f)
            fadeOut(7f, 8.4f)
        }.done(cue)

        Cue.TIMER_SET -> make(2.2f) {
            ping(0f, hz(cs5), 0.4f, -0.15f, decay = 0.6f)
            ping(0.09f, hz(gs5), 0.5f, 0.15f, decay = 1.2f)
            bubbleTrail(0.02f, 0.2f, rng, 5, 700f, 1500f, 0.2f)
            cave(); reverb(rv, 0.3f)
            lowpass(4500f)
            fadeOut(1.6f, 2.2f)
        }.done(cue)

        Cue.TIMER_FINAL_TICK -> make(1.2f) {
            ping(0f, if (variant == 0) hz(cs6) else hz(gs5), 0.7f, 0f, decay = 0.35f)
            thump(0f, 200f, 0.3f, decay = 0.05f, drop = 1.5f)
            near(); reverb(rv, 0.25f)
            lowpass(5000f)
            fadeOut(0.8f, 1.2f)
        }.done(cue)

        Cue.TIMER_COMPLETE -> make(7f) {
            thump(0f, 45f, 0.9f, decay = 0.9f, drop = 2.5f)
            swell(0f, 55f, 4f, 0.4f, attackFrac = 0.1f, harm = 0.8f)
            whale(0.1f, 260f, 520f, 2.2f, 0.45f, 0.3f)
            for ((k, m) in intArrayOf(cs5, e5, gs5).withIndex()) bell(0.05f + 0.03f * k, hz(m), 0.6f, -0.4f + 0.4f * k, rng, decay = 1.6f, bright = 0.5f)
            bubbleTrail(0f, 2f, rng, 40, 400f, 1800f, 0.25f)
            ping(0.4f, hz(gs5 + 12), 0.3f, -0.3f, decay = 2f)
            cave(); reverb(rv, 0.5f)
            lowpass(4000f)
            fadeOut(5.6f, 7f)
        }.done(cue)

        Cue.ALARM_SET -> make(3f) {
            bubbleTrail(0f, 0.25f, rng, 8, 600f, 1500f, 0.3f)
            ping(0.12f, hz(cs6), 0.5f, 0.2f, decay = 1.4f)
            bell(0.12f, hz(cs5), 0.35f, -0.2f, rng, decay = 1f, bright = 0.4f)
            cave(); reverb(rv, 0.35f)
            lowpass(4500f)
            fadeOut(2.2f, 3f)
        }.done(cue)

        Cue.ALARM_DELETE -> make(2f) {
            bubbleTrail(0f, 0.25f, rng, 6, 500f, 1300f, 0.3f, rising = false)
            whoosh(0f, 0.35f, 1200f, 150f, 0.8f, 0.3f, 0.3f, -0.3f, rng)
            thump(0.25f, 90f, 0.5f, decay = 0.2f, drop = 1.8f)
            cave(); reverb(rv, 0.3f)
            lowpass(3500f)
            fadeOut(1.5f, 2f)
        }.done(cue)

        Cue.ALARM_DISMISS -> make(5.2f) {
            for ((k, m) in intArrayOf(e5, gs5, b5).withIndex()) bell(0.06f * k, hz(m), 0.6f, -0.4f + 0.4f * k, rng, decay = 1.4f, bright = 0.5f)
            whale(0.1f, 300f, 450f, 1.8f, 0.35f, 0.2f)
            bubbleTrail(0.05f, 1.2f, rng, 20, 600f, 1800f, 0.22f)
            cave(); reverb(rv, 0.45f)
            lowpass(4200f)
            fadeOut(4.2f, 5.2f)
        }.done(cue)

        Cue.ALARM_SNOOZE -> make(3.6f) {
            bell(0f, hz(gs4), 0.55f, 0.2f, rng, decay = 1.3f, bright = 0.35f)
            bell(0.35f, hz(e4), 0.5f, -0.2f, rng, decay = 1.5f, bright = 0.35f)
            bubbleTrail(0.1f, 0.6f, rng, 4, 500f, 900f, 0.15f)
            cave(); reverb(rv, 0.42f)
            lowpass(2600f)
            fadeOut(2.8f, 3.6f)
        }.done(cue)
    }
}
