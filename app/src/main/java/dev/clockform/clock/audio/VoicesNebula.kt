package dev.clockform.clock.audio

import dev.clockform.clock.core.Cue

/**
 * NEBULA — deep space. Glass tones with beating doublets, granular star-dust, sub swells (with harmonics so phone
 * speakers still carry them) and a vast modulated hall. Key: D Lydian.
 */
internal class NebulaVoice(sr: Float) : ThemeVoice(sr) {
    private val d4 = 62; private val a4 = 69; private val d5 = 74; private val fs5 = 78; private val a5 = 81
    private val cs6 = 85; private val d6 = 86; private val e6 = 88; private val fs6 = 90; private val gs6 = 92
    private val a6 = 93; private val d7 = 98

    /** Star-dust palette: high Lydian tones. */
    private val dust = hzs(d6 + 12, e6 + 12, fs6 + 12, a6 + 12, cs6 + 12, gs6 + 12, d7 + 12)

    private fun hall() = rv.set(2.3f, 6f, 7000f, 0.03f, 0.75f)
    private fun nearHall() = rv.set(1.6f, 3f, 6500f, 0.02f, 0.72f)

    override fun render(cue: Cue, variant: Int, rng: Rng): CueSample = when (cue) {
        Cue.TAP -> make(1.9f) {
            val notes = intArrayOf(d6, a6, fs6, e6)
            glass(0f, hz(notes[variant % 4]), 0.6f, 0.15f * (variant - 1.5f), decay = 0.9f)
            grain(0.002f, hz(notes[variant % 4] + 12), 0.05f, 0.08f, 0f)
            nearHall(); reverb(rv, 0.35f)
            fadeOut(1.1f, 1.9f)
        }.done(cue)

        Cue.DETENT -> make(0.8f) {
            val f = 6200f * (1f + 0.03f * rng.bi())
            noiseBurst(0f, 0.0005f, rng, 4000f, 16000f, 0.35f)
            modes(0f, f, fa(1f, 1.43f, 2.07f), fa(1f, 0.6f, 0.35f), fa(0.03f, 0.022f, 0.015f), 0.25f, pan = 0.1f * rng.bi())
            grain(0.001f, f * 0.5f, 0.012f, 0.05f, 0f)
            thump(0f, 220f, 0.12f, decay = 0.02f, drop = 1.5f)
            nearHall(); reverb(rv, 0.16f)
            fadeOut(0.45f, 0.8f)
        }.done(cue)

        Cue.DETENT_MAJOR -> make(2.2f) {
            noiseBurst(0f, 0.0005f, rng, 4000f, 16000f, 0.35f)
            modes(0f, 5600f, fa(1f, 1.43f, 2.07f), fa(1f, 0.6f, 0.35f), fa(0.04f, 0.03f, 0.02f), 0.25f)
            thump(0f, 160f, 0.2f, decay = 0.04f, drop = 1.6f)
            glass(0.002f, hz(a6) * (1f + 0.001f * rng.bi()), 0.35f, 0f, decay = 1.2f)
            nearHall(); reverb(rv, 0.3f)
            fadeOut(1.4f, 2.2f)
        }.done(cue)

        Cue.MODE_SWIPE -> make(2.4f) {
            val land = CueLevels.SWIPE_LAND
            whoosh(0f, 0.4f, 300f, 5000f, 1.5f, 0.3f, -0.6f, 0.6f, rng, peak = 0.48f)
            swell(0f, 110f, 0.5f, 0.2f, attackFrac = 0.38f, harm = 0.5f)
            glass(land, hz(d6), 0.32f, 0.3f, decay = 1.3f)
            sparkles(land, 0.35f, rng, dust, 12, 0.05f)
            nearHall(); reverb(rv, 0.35f)
            fadeOut(1.5f, 2.4f)
        }.done(cue)

        Cue.THEME_CHANGE -> make(5.6f) {
            swell(0f, hz(d4 - 24), 3.6f, 0.45f, attackFrac = 0.3f, harm = 0.6f)
            pad(0f, hzs(d4, a4, d5 + 2, fs5, gs6 - 12), 1.6f, 0.8f, 1.8f, 0.16f, 2500f, rng)
            glass(0f, hz(d5), 0.5f, 0f, decay = 4f, attack = 0.25f)
            sparkles(0.3f, 2.6f, rng, dust, 60, 0.07f)
            hall(); reverb(rv, 0.45f)
            fadeOut(4.4f, 5.6f)
        }.done(cue)

        Cue.PANEL_OPEN -> make(2.5f) {
            whoosh(0f, 0.35f, 500f, 3000f, 1.2f, 0.12f, -0.3f, 0.3f, rng)
            glass(0f, hz(a5), 0.45f, -0.2f, decay = 1.5f, attack = 0.08f)
            glass(0.06f, hz(d6), 0.45f, 0.2f, decay = 1.5f, attack = 0.08f)
            nearHall(); reverb(rv, 0.35f)
            fadeOut(1.7f, 2.5f)
        }.done(cue)

        Cue.PANEL_CLOSE -> make(2.2f) {
            whoosh(0f, 0.3f, 3000f, 500f, 1.2f, 0.12f, 0.3f, -0.3f, rng)
            glass(0f, hz(d6), 0.42f, 0.2f, decay = 1.2f, attack = 0.05f)
            glass(0.07f, hz(a5), 0.42f, -0.2f, decay = 1.4f, attack = 0.05f)
            nearHall(); reverb(rv, 0.35f)
            fadeOut(1.5f, 2.2f)
        }.done(cue)

        Cue.TOGGLE_ON -> make(1.9f) {
            glass(0f, hz(a6), 0.45f, -0.15f, decay = 1.1f)
            glass(CueLevels.TOGGLE_GAP, hz(d7), 0.5f, 0.15f, decay = 1.2f)
            nearHall(); reverb(rv, 0.3f)
            fadeOut(1.3f, 1.9f)
        }.done(cue)

        Cue.TOGGLE_OFF -> make(1.9f) {
            glass(0f, hz(a6), 0.45f, 0.15f, decay = 1f)
            glass(CueLevels.TOGGLE_GAP, hz(e6), 0.42f, -0.15f, decay = 1.1f, bright = 0.6f)
            nearHall(); reverb(rv, 0.3f)
            fadeOut(1.3f, 1.9f)
        }.done(cue)

        Cue.START -> make(3.2f) {
            thump(0f, 90f, 0.4f, decay = 0.25f, drop = 2f)
            for ((k, m) in intArrayOf(d5, a5, e6).withIndex()) glass(0.01f * k, hz(m), 0.45f, -0.4f + 0.4f * k, decay = 2f, attack = 0.03f)
            sparkles(0.05f, 0.8f, rng, dust, 18, 0.06f, fade = 0f)
            hall(); reverb(rv, 0.4f)
            fadeOut(2.3f, 3.2f)
        }.done(cue)

        Cue.PAUSE -> make(2.4f) {
            glass(0f, hz(fs6), 0.45f, 0.15f, decay = 1f, bright = 0.7f)
            glass(0.08f, hz(d6), 0.42f, -0.15f, decay = 1.3f, bright = 0.5f)
            nearHall(); reverb(rv, 0.35f)
            fadeOut(1.7f, 2.4f)
        }.done(cue)

        Cue.RESUME -> make(2.4f) {
            glass(0f, hz(d6), 0.45f, -0.15f, decay = 1.2f)
            glass(0.06f, hz(a6), 0.45f, 0.15f, decay = 1.3f)
            nearHall(); reverb(rv, 0.35f)
            fadeOut(1.7f, 2.4f)
        }.done(cue)

        Cue.RESET -> make(2.6f) {
            whoosh(0f, 0.36f, 6000f, 220f, 1.1f, 0.35f, 0.5f, -0.3f, rng, peak = 0.8f)
            swell(0f, 110f, 0.38f, 0.18f, attackFrac = 0.9f, harm = 0.6f)
            thump(0.34f, 85f, 0.6f, decay = 0.4f, drop = 2.2f)
            glass(0.34f, hz(d5), 0.25f, 0f, decay = 1.6f, bright = 0.5f)
            hall(); reverb(rv, 0.35f)
            fadeOut(1.8f, 2.6f)
        }.done(cue)

        Cue.LAP -> make(2.2f) {
            glass(0f, hz(fs6), 0.55f, 0.1f, decay = 1.5f)
            sparkles(0f, 0.4f, rng, dust, 10, 0.06f)
            nearHall(); reverb(rv, 0.35f)
            fadeOut(1.5f, 2.2f)
        }.done(cue)

        Cue.CLOCK_TICK -> make(0.8f) {
            val f = if (variant == 0) hz(a6) else hz(d6)
            grain(0f, f, 0.014f, 0.5f, if (variant == 0) -0.08f else 0.08f)
            noiseBurst(0f, 0.0004f, rng, 6000f, 16000f, 0.12f)
            nearHall(); reverb(rv, 0.14f)
            fadeOut(0.45f, 0.8f)
        }.done(cue)

        Cue.MINUTE_CHIME -> make(5.2f) {
            glass(0f, hz(a5), 0.75f, -0.25f, decay = 3.5f)
            glass(0.5f, hz(d6), 0.75f, 0.25f, decay = 3.5f)
            sparkles(0.5f, 1.5f, rng, dust, 16, 0.04f)
            hall(); reverb(rv, 0.42f)
            fadeOut(4f, 5.2f)
        }.done(cue)

        Cue.HOUR_CHIME -> make(9f) {
            swell(0f, hz(d4 - 24), 5.5f, 0.3f, attackFrac = 0.35f, harm = 0.7f)
            pad(0.2f, hzs(d4 - 12, a4 - 12, e6 - 24), 3.5f, 1.5f, 2.5f, 0.12f, 1600f, rng)
            val mel = intArrayOf(d5, a5, e6, fs6)
            for ((k, m) in mel.withIndex()) glass(0.55f * k, hz(m), 0.7f, -0.45f + 0.3f * k, decay = 3.5f, attack = 0.01f)
            glass(2.4f, hz(cs6), 0.75f, 0f, decay = 4.5f, attack = 0.03f)
            sparkles(2.4f, 3f, rng, dust, 40, 0.05f)
            hall(); reverb(rv, 0.45f)
            fadeOut(7.6f, 9f)
        }.done(cue)

        Cue.TIMER_SET -> make(2.4f) {
            val run = intArrayOf(d6, e6, fs6, a6, d7)
            for ((k, m) in run.withIndex()) grain(0.04f * k, hz(m), 0.08f, 0.22f, -0.5f + 0.25f * k)
            glass(0.18f, hz(a6), 0.5f, 0.3f, decay = 1.4f)
            nearHall(); reverb(rv, 0.35f)
            fadeOut(1.7f, 2.4f)
        }.done(cue)

        Cue.TIMER_FINAL_TICK -> make(1.4f) {
            grain(0f, hz(a6), 0.016f, 0.6f, 0f)
            glass(0.001f, hz(if (variant == 0) a6 else d7), 0.4f, 0f, decay = 0.55f)
            noiseBurst(0f, 0.0005f, rng, 5000f, 16000f, 0.18f)
            nearHall(); reverb(rv, 0.25f)
            fadeOut(0.9f, 1.4f)
        }.done(cue)

        Cue.TIMER_COMPLETE -> make(7f) {
            thump(0f, 58f, 0.9f, decay = 0.9f, drop = 3f)
            swell(0f, hz(d4 - 24), 4.5f, 0.4f, attackFrac = 0.08f, harm = 0.7f)
            whoosh(0f, 1.6f, 9000f, 300f, 0.9f, 0.35f, 0f, 0f, rng, peak = 0.04f)
            for ((k, m) in intArrayOf(d5, fs5, a5, cs6, e6).withIndex()) glass(0.05f + 0.04f * k, hz(m), 0.6f, -0.6f + 0.3f * k, decay = 4.5f)
            pad(0.05f, hzs(d4, a4, e6 - 12, gs6 - 12), 2f, 0.5f, 2.5f, 0.12f, 3000f, rng)
            sparkles(0.05f, 3f, rng, dust, 120, 0.06f)
            hall(); reverb(rv, 0.48f)
            fadeOut(5.6f, 7f)
        }.done(cue)

        Cue.ALARM_SET -> make(3.2f) {
            val run = intArrayOf(d6, fs6, a6, cs6 + 12, d7)
            for ((k, m) in run.withIndex()) grain(0.035f * k, hz(m), 0.09f, 0.2f, -0.6f + 0.3f * k)
            glass(0.16f, hz(d6), 0.5f, -0.2f, decay = 2f)
            glass(0.16f, hz(a6), 0.45f, 0.2f, decay = 2f)
            hall(); reverb(rv, 0.4f)
            fadeOut(2.3f, 3.2f)
        }.done(cue)

        Cue.ALARM_DELETE -> make(2.2f) {
            glass(0f, hz(e6), 0.5f, 0.1f, decay = 0.9f, bright = 0.5f)
            whoosh(0f, 0.4f, 4000f, 300f, 1.2f, 0.15f, 0.3f, -0.3f, rng, peak = 0.2f)
            val fall = intArrayOf(d7, a6, fs6, d6)
            for ((k, m) in fall.withIndex()) grain(0.05f + 0.05f * k, hz(m), 0.06f, 0.14f - 0.025f * k, 0.4f - 0.25f * k)
            nearHall(); reverb(rv, 0.35f)
            fadeOut(1.5f, 2.2f)
        }.done(cue)

        Cue.ALARM_DISMISS -> make(5.4f) {
            pad(0f, hzs(d4, a4, e6 - 12, fs5), 1f, 0.3f, 2f, 0.16f, 2800f, rng)
            for ((k, m) in intArrayOf(fs6, a6, d7).withIndex()) glass(0.12f + 0.12f * k, hz(m), 0.55f, -0.3f + 0.3f * k, decay = 2.5f)
            sparkles(0.1f, 2f, rng, dust, 45, 0.05f)
            hall(); reverb(rv, 0.45f)
            fadeOut(4.3f, 5.4f)
        }.done(cue)

        Cue.ALARM_SNOOZE -> make(3.8f) {
            glass(0f, hz(fs6), 0.5f, 0.2f, decay = 2.2f, attack = 0.02f, bright = 0.7f)
            glass(0.35f, hz(d6), 0.45f, -0.2f, decay = 2.6f, attack = 0.02f, bright = 0.6f)
            hall(); reverb(rv, 0.42f)
            fadeOut(2.8f, 3.8f)
        }.done(cue)
    }
}
