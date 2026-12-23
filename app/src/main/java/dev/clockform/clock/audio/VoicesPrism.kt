package dev.clockform.clock.audio

import dev.clockform.clock.core.Cue

/**
 * PRISM — sunlit marble and cut crystal. Crystal pings, bowed-glass swells, glass harmonics and spectral
 * arpeggios that fan out like light through a prism, in a bright airy hall. Key: B major (pentatonic colours).
 */
internal class PrismVoice(sr: Float) : StyleVoice(sr) {
    private val b4 = 71; private val fs5 = 78; private val b5 = 83; private val cs6 = 85; private val ds6 = 87
    private val fs6 = 90; private val gs6 = 92; private val b6 = 95; private val cs7 = 97; private val ds7 = 99
    private val fs7 = 102

    /** The spectrum: B major pentatonic over three octaves. */
    private val spectrum = intArrayOf(b5, cs6, ds6, fs6, gs6, b6, cs7, ds7, fs7)
    private val dust = hzs(b6 + 12, ds7 + 12, fs7 + 12, cs7 + 12, gs6 + 12)

    private fun airy() = rv.set(1.5f, 2.4f, 11000f, 0.02f, 0.72f)
    private fun hall() = rv.set(2f, 3.6f, 10000f, 0.03f, 0.75f)

    /** Crystal ping: short bright glass with a sparkling octave grain. */
    private fun Bus.crystal(t: Float, m: Int, vel: Float, pan: Float, decay: Float = 0.8f) {
        glass(t, hz(m), vel, pan, decay = decay, bright = 1.1f)
        grain(t + 0.001f, hz(m + 12), 0.03f, vel * 0.12f, -pan)
    }

    /** A fast run through the spectrum, each note fanned across the stereo field. */
    private fun Bus.spectral(t: Float, from: Int, count: Int, step: Float, vel: Float, up: Boolean = true, decay: Float = 0.9f) {
        for (k in 0 until count) {
            val idx = if (up) from + k else from - k
            val m = spectrum[idx.coerceIn(0, spectrum.size - 1)]
            val pan = (-0.8f + 1.6f * k / (count - 1).coerceAtLeast(1)) * (if (up) 1f else -1f)
            glass(t + step * k, hz(m), vel * (0.8f + 0.2f * k / count), pan, decay = decay, bright = 1.1f)
        }
    }

    override fun render(cue: Cue, variant: Int, rng: Rng): CueSample = when (cue) {
        Cue.TAP -> make(1.3f) {
            val notes = intArrayOf(b6, fs6, ds7, cs7)
            crystal(0f, notes[variant % 4], 0.6f, 0.12f * (variant - 1.5f), decay = 0.5f)
            airy(); reverb(rv, 0.25f)
            fadeOut(0.8f, 1.3f)
        }.done(cue)

        Cue.DETENT -> make(0.6f) {
            val f = 7600f * (1f + 0.03f * rng.bi())
            noiseBurst(0f, 0.0004f, rng, 5000f, 18000f, 0.3f)
            modes(0f, f, fa(1f, 1.41f, 1.93f), fa(1f, 0.55f, 0.3f), fa(0.022f, 0.016f, 0.011f), 0.25f, pan = 0.1f * rng.bi())
            grain(0.0005f, f * 0.5f, 0.01f, 0.06f, 0f)
            airy(); reverb(rv, 0.12f)
            fadeOut(0.35f, 0.6f)
        }.done(cue)

        Cue.DETENT_MAJOR -> make(1.6f) {
            noiseBurst(0f, 0.0004f, rng, 5000f, 18000f, 0.3f)
            modes(0f, 6800f, fa(1f, 1.41f, 1.93f), fa(1f, 0.55f, 0.3f), fa(0.03f, 0.02f, 0.014f), 0.25f)
            crystal(0.002f, fs6, 0.4f, 0f, decay = 0.9f)
            airy(); reverb(rv, 0.22f)
            fadeOut(1.1f, 1.6f)
        }.done(cue)

        Cue.MODE_SWIPE -> make(1.8f) {
            val land = CueLevels.SWIPE_LAND
            whoosh(0f, 0.32f, 2000f, 9000f, 0.9f, 0.22f, -0.6f, 0.6f, rng, peak = 0.55f)
            for (k in 0 until 5) grain(0.02f + 0.035f * k, hz(spectrum[2 + k]), 0.05f, 0.12f, -0.6f + 0.3f * k)
            crystal(land, b6, 0.45f, 0.4f, decay = 0.9f)
            airy(); reverb(rv, 0.25f)
            fadeOut(1.2f, 1.8f)
        }.done(cue)

        Cue.THEME_CHANGE -> make(5f) {
            for ((k, m) in intArrayOf(b4, fs5, ds6).withIndex()) bowed(0f, hz(m), 2.8f, 0.6f, -0.4f + 0.4f * k, attackFrac = 0.25f)
            spectral(0.3f, 0, 9, 0.05f, 0.4f)
            sparkles(0.7f, 2.2f, rng, dust, 50, 0.05f)
            hall(); reverb(rv, 0.35f)
            fadeOut(4f, 5f)
        }.done(cue)

        Cue.PANEL_OPEN -> make(1.9f) {
            whoosh(0f, 0.28f, 1500f, 7000f, 1f, 0.1f, -0.3f, 0.3f, rng)
            bowed(0f, hz(fs5), 0.7f, 0.45f, -0.2f, attackFrac = 0.25f)
            bowed(0.07f, hz(b5), 0.8f, 0.5f, 0.2f, attackFrac = 0.25f)
            crystal(0.1f, b6, 0.2f, 0.3f, decay = 0.6f)
            airy(); reverb(rv, 0.25f)
            fadeOut(1.3f, 1.9f)
        }.done(cue)

        Cue.PANEL_CLOSE -> make(1.6f) {
            whoosh(0f, 0.25f, 7000f, 1500f, 1f, 0.1f, 0.3f, -0.3f, rng)
            bowed(0f, hz(b5), 0.6f, 0.45f, 0.2f, attackFrac = 0.2f)
            bowed(0.06f, hz(fs5), 0.7f, 0.45f, -0.2f, attackFrac = 0.2f)
            airy(); reverb(rv, 0.25f)
            fadeOut(1.1f, 1.6f)
        }.done(cue)

        Cue.TOGGLE_ON -> make(1.3f) {
            crystal(0f, b6, 0.45f, -0.15f, decay = 0.6f)
            crystal(CueLevels.TOGGLE_GAP, fs7, 0.5f, 0.15f, decay = 0.7f)
            airy(); reverb(rv, 0.22f)
            fadeOut(0.9f, 1.3f)
        }.done(cue)

        Cue.TOGGLE_OFF -> make(1.3f) {
            crystal(0f, fs7, 0.42f, 0.15f, decay = 0.5f)
            crystal(CueLevels.TOGGLE_GAP, b6, 0.45f, -0.15f, decay = 0.6f)
            airy(); reverb(rv, 0.22f)
            fadeOut(0.9f, 1.3f)
        }.done(cue)

        Cue.START -> make(2.6f) {
            spectral(0f, 0, 6, 0.03f, 0.5f)
            bowed(0f, hz(b5), 1.4f, 0.5f, 0f, attackFrac = 0.1f)
            airy(); reverb(rv, 0.28f)
            fadeOut(1.9f, 2.6f)
        }.done(cue)

        Cue.PAUSE -> make(1.8f) {
            crystal(0f, fs6, 0.45f, 0.15f, decay = 0.7f)
            glass(0.08f, hz(ds6), 0.4f, -0.15f, decay = 0.9f, bright = 0.6f)
            airy(); reverb(rv, 0.25f)
            fadeOut(1.2f, 1.8f)
        }.done(cue)

        Cue.RESUME -> make(1.8f) {
            crystal(0f, ds6, 0.42f, -0.15f, decay = 0.7f)
            crystal(0.07f, fs6, 0.45f, 0.15f, decay = 0.8f)
            airy(); reverb(rv, 0.25f)
            fadeOut(1.2f, 1.8f)
        }.done(cue)

        Cue.RESET -> make(2.2f) {
            whoosh(0f, 0.35f, 8000f, 1200f, 1f, 0.15f, 0.5f, -0.5f, rng, peak = 0.7f)
            spectral(0f, 8, 6, 0.04f, 0.35f, up = false, decay = 0.6f)
            glass(0.26f, hz(b5), 0.5f, 0f, decay = 1.2f)
            airy(); reverb(rv, 0.25f)
            fadeOut(1.6f, 2.2f)
        }.done(cue)

        Cue.LAP -> make(1.7f) {
            crystal(0f, ds7, 0.55f, 0.1f, decay = 0.8f)
            sparkles(0f, 0.3f, rng, dust, 8, 0.05f)
            airy(); reverb(rv, 0.25f)
            fadeOut(1.2f, 1.7f)
        }.done(cue)

        Cue.CLOCK_TICK -> make(0.4f) {
            grain(0f, if (variant == 0) 3520f else 3136f, 0.008f, 0.5f, if (variant == 0) -0.06f else 0.06f)
            noiseBurst(0f, 0.0003f, rng, 6000f, 18000f, 0.1f)
            airy(); reverb(rv, 0.1f)
            fadeOut(0.25f, 0.4f)
        }.done(cue)

        Cue.MINUTE_CHIME -> make(4f) {
            bowed(0f, hz(b5 - 12), 2.4f, 0.35f, 0f, attackFrac = 0.2f)
            crystal(0f, fs6, 0.7f, -0.25f, decay = 2.2f)
            crystal(0.45f, b6, 0.7f, 0.25f, decay = 2.4f)
            hall(); reverb(rv, 0.32f)
            fadeOut(3.1f, 4f)
        }.done(cue)

        Cue.HOUR_CHIME -> make(8.5f) {
            for ((k, m) in intArrayOf(b4, fs5, ds6).withIndex()) bowed(0f, hz(m), 5.5f, 0.45f, -0.4f + 0.4f * k, attackFrac = 0.2f)
            val mel = intArrayOf(b5, ds6, fs6, cs7)
            for ((k, m) in mel.withIndex()) crystal(0.5f * k, m, 0.65f, -0.45f + 0.3f * k, decay = 2.4f)
            crystal(2.2f, b6, 0.75f, 0f, decay = 3f)
            spectral(2.25f, 3, 6, 0.06f, 0.3f, decay = 1.5f)
            sparkles(2.3f, 3f, rng, dust, 35, 0.04f)
            hall(); reverb(rv, 0.35f)
            fadeOut(7.2f, 8.5f)
        }.done(cue)

        Cue.TIMER_SET -> make(1.8f) {
            for (k in 0 until 3) grain(0.035f * k, hz(spectrum[3 + k]), 0.06f, 0.18f, -0.4f + 0.4f * k)
            crystal(0.11f, b6, 0.5f, 0.3f, decay = 0.9f)
            airy(); reverb(rv, 0.25f)
            fadeOut(1.3f, 1.8f)
        }.done(cue)

        Cue.TIMER_FINAL_TICK -> make(1f) {
            crystal(0f, if (variant == 0) b6 else fs6, 0.6f, 0f, decay = 0.4f)
            noiseBurst(0f, 0.0004f, rng, 5000f, 18000f, 0.15f)
            airy(); reverb(rv, 0.18f)
            fadeOut(0.65f, 1f)
        }.done(cue)

        Cue.TIMER_COMPLETE -> make(6f) {
            spectral(0f, 0, 9, 0.045f, 0.55f, decay = 2f)
            for ((k, m) in intArrayOf(b4, fs5, cs6, ds6).withIndex()) bowed(0.1f, hz(m), 3.5f, 0.5f, -0.6f + 0.4f * k, attackFrac = 0.12f)
            for ((k, m) in intArrayOf(b5, ds6, fs6, b6).withIndex()) glass(0.45f + 0.02f * k, hz(m), 0.55f, -0.45f + 0.3f * k, decay = 3f)
            sparkles(0.3f, 3f, rng, dust, 110, 0.06f)
            hall(); reverb(rv, 0.38f)
            fadeOut(4.8f, 6f)
        }.done(cue)

        Cue.ALARM_SET -> make(2.8f) {
            bowed(0f, hz(b5), 1.6f, 0.45f, -0.2f, attackFrac = 0.15f)
            crystal(0.12f, ds6, 0.45f, 0.1f, decay = 1.2f)
            crystal(0.2f, fs6, 0.45f, 0.3f, decay = 1.4f)
            crystal(0.28f, b6, 0.4f, 0.5f, decay = 1.6f)
            hall(); reverb(rv, 0.3f)
            fadeOut(2.1f, 2.8f)
        }.done(cue)

        Cue.ALARM_DELETE -> make(1.8f) {
            spectral(0f, 6, 4, 0.05f, 0.4f, up = false, decay = 0.5f)
            whoosh(0f, 0.3f, 6000f, 800f, 1.1f, 0.1f, 0.3f, -0.3f, rng)
            lowpass(7000f)
            airy(); reverb(rv, 0.22f)
            fadeOut(1.3f, 1.8f)
        }.done(cue)

        Cue.ALARM_DISMISS -> make(5f) {
            for ((k, m) in intArrayOf(b4, fs5, ds6).withIndex()) bowed(0f, hz(m), 2.5f, 0.5f, -0.4f + 0.4f * k, attackFrac = 0.15f)
            spectral(0.1f, 2, 7, 0.07f, 0.45f, decay = 1.8f)
            sparkles(0.2f, 2f, rng, dust, 40, 0.05f)
            hall(); reverb(rv, 0.35f)
            fadeOut(4f, 5f)
        }.done(cue)

        Cue.ALARM_SNOOZE -> make(3.4f) {
            bowed(0f, hz(fs6), 1.6f, 0.45f, 0.2f, attackFrac = 0.3f, bright = 0.7f)
            bowed(0.4f, hz(ds6), 2f, 0.42f, -0.2f, attackFrac = 0.3f, bright = 0.6f)
            hall(); reverb(rv, 0.3f)
            fadeOut(2.6f, 3.4f)
        }.done(cue)
    }
}
