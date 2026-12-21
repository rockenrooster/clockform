package dev.clockform.clock.audio

import dev.clockform.clock.core.Cue

/**
 * FORGE — black iron and molten metal. Hammer on anvil (heavy modal steel), bellows breaths, crackling embers,
 * quenching hiss and deep iron resonance, in a warm stone workshop. Key: D minor (with a Phrygian edge).
 */
internal class ForgeVoice(sr: Float) : ThemeVoice(sr) {
    private val d3 = 50; private val f3 = 53; private val a3 = 57; private val d4 = 62; private val f4 = 65
    private val a4 = 69; private val c5 = 72; private val d5 = 74; private val a5 = 81

    private fun smithy() = rv.set(1.2f, 1.6f, 3500f, 0.012f, 0.7f)
    private fun hall() = rv.set(1.7f, 2.6f, 3200f, 0.02f, 0.72f)

    /** Bellows breath: low band-passed air that swells and sighs. */
    private fun Bus.bellows(t: Float, dur: Float, gain: Float, inhale: Boolean, rng: Rng) {
        if (inhale) whoosh(t, dur, 220f, 760f, 0.6f, gain, -0.2f, 0.2f, rng, peak = 0.7f)
        else whoosh(t, dur, 760f, 220f, 0.6f, gain, 0.2f, -0.2f, rng, peak = 0.3f)
    }

    /** Small iron clink (chain link, tongs). */
    private fun Bus.clink(t: Float, f: Float, vel: Float, pan: Float, rng: Rng) {
        anvil(t, f * (1f + 0.02f * rng.bi()), vel, pan, rng, decay = 0.08f, bright = 0.9f)
    }

    override fun render(cue: Cue, variant: Int, rng: Rng): CueSample = when (cue) {
        Cue.TAP -> make(0.6f) {
            anvil(0f, floatArrayOf(2200f, 2350f, 2080f, 2480f)[variant % 4], 0.6f, 0.1f * rng.bi(), rng, decay = 0.15f, bright = 0.8f)
            smithy(); reverb(rv, 0.15f)
        }.done(cue)

        Cue.DETENT -> make(0.5f) {
            clink(0f, 3000f, 0.8f, 0.1f * rng.bi(), rng)
            thump(0f, 180f * (1f + 0.04f * rng.bi()), 0.3f, decay = 0.03f, drop = 1.4f)
            if (rng.chance(0.35f)) crackle(0.005f, 0.06f, rng, 2, 0.1f)
            smithy(); reverb(rv, 0.12f)
        }.done(cue)

        Cue.DETENT_MAJOR -> make(1.4f) {
            anvil(0f, 1400f * (1f + 0.01f * rng.bi()), 0.8f, 0f, rng, decay = 0.35f)
            thump(0f, 120f, 0.5f, decay = 0.06f, drop = 1.6f)
            smithy(); reverb(rv, 0.18f)
        }.done(cue)

        Cue.MODE_SWIPE -> make(1.5f) {
            val land = CueLevels.SWIPE_LAND
            bellows(0f, 0.3f, 0.45f, inhale = true, rng = rng)
            anvil(land, 1100f, 0.8f, 0.3f, rng, decay = 0.35f)
            crackle(land, 0.25f, rng, 8, 0.12f)
            smithy(); reverb(rv, 0.2f)
            fadeOut(1.1f, 1.5f)
        }.done(cue)

        Cue.THEME_CHANGE -> make(5f) {
            thump(0f, 55f, 0.8f, decay = 0.6f, drop = 2.5f)
            anvil(0f, 900f, 1f, 0f, rng, decay = 1.6f)
            swell(0f, hz(d3 - 12), 3.2f, 0.35f, attackFrac = 0.1f, harm = 0.8f)
            crackle(0.05f, 1.6f, rng, 70, 0.18f)
            hiss(0.45f, 1.4f, 0.12f, 0.2f, rng)
            hall(); reverb(rv, 0.3f)
            fadeOut(4f, 5f)
        }.done(cue)

        Cue.PANEL_OPEN -> make(1.4f) {
            bellows(0f, 0.32f, 0.4f, inhale = true, rng = rng)
            anvil(0.05f, 1800f, 0.3f, 0.2f, rng, decay = 0.4f, bright = 0.6f)
            smithy(); reverb(rv, 0.2f)
            fadeOut(1f, 1.4f)
        }.done(cue)

        Cue.PANEL_CLOSE -> make(1.2f) {
            bellows(0f, 0.3f, 0.4f, inhale = false, rng = rng)
            thump(0.05f, 110f, 0.4f, decay = 0.1f, drop = 1.6f)
            smithy(); reverb(rv, 0.2f)
            fadeOut(0.85f, 1.2f)
        }.done(cue)

        Cue.TOGGLE_ON -> make(0.9f) {
            clink(0f, 2400f, 0.7f, -0.1f, rng)
            clink(CueLevels.TOGGLE_GAP, 3000f, 0.85f, 0.1f, rng)
            smithy(); reverb(rv, 0.15f)
        }.done(cue)

        Cue.TOGGLE_OFF -> make(0.9f) {
            clink(0f, 3000f, 0.7f, 0.1f, rng)
            clink(CueLevels.TOGGLE_GAP, 2000f, 0.8f, -0.1f, rng)
            smithy(); reverb(rv, 0.15f)
        }.done(cue)

        Cue.START -> make(2.2f) {
            anvil(0f, 1200f, 1f, 0f, rng, decay = 0.7f)
            thump(0f, 80f, 0.6f, decay = 0.2f, drop = 2f)
            bellows(0.02f, 0.35f, 0.25f, inhale = false, rng = rng)
            crackle(0.02f, 0.35f, rng, 14, 0.16f)
            smithy(); reverb(rv, 0.22f)
            fadeOut(1.6f, 2.2f)
        }.done(cue)

        Cue.PAUSE -> make(1.4f) {
            anvil(0f, 1500f, 0.8f, 0f, rng, decay = 0.2f, bright = 0.5f)
            hiss(0.02f, 0.25f, 0.12f, 0.2f, rng)
            smithy(); reverb(rv, 0.18f)
            fadeOut(1f, 1.4f)
        }.done(cue)

        Cue.RESUME -> make(1.6f) {
            anvil(0f, 1300f, 0.85f, 0f, rng, decay = 0.45f)
            crackle(0.01f, 0.2f, rng, 6, 0.14f)
            smithy(); reverb(rv, 0.2f)
            fadeOut(1.1f, 1.6f)
        }.done(cue)

        Cue.RESET -> make(1.8f) {
            hiss(0f, 0.6f, 0.22f, 0f, rng, f0 = 7000f, f1 = 1800f)
            for (k in 0 until 6) bubble(0.05f + 0.06f * k + 0.02f * rng.next(), rng.range(600f, 1400f), 0.12f, rng.bi() * 0.5f, rise = 0.2f)
            thump(0.05f, 70f, 0.6f, decay = 0.3f, drop = 1.8f)
            smithy(); reverb(rv, 0.2f)
            fadeOut(1.3f, 1.8f)
        }.done(cue)

        Cue.LAP -> make(1.6f) {
            anvil(0f, 1600f, 0.9f, -0.1f, rng, decay = 0.5f)
            anvil(0.09f, 1600f, 0.45f, 0.1f, rng, decay = 0.35f, bright = 0.6f)
            smithy(); reverb(rv, 0.2f)
            fadeOut(1.1f, 1.6f)
        }.done(cue)

        Cue.CLOCK_TICK -> make(0.4f) {
            anvil(0f, if (variant == 0) 2600f else 2300f, 0.5f, if (variant == 0) -0.06f else 0.06f, rng, decay = 0.05f, bright = 0.5f)
            smithy(); reverb(rv, 0.1f)
            lowpass(6000f)
        }.done(cue)

        Cue.MINUTE_CHIME -> make(4.2f) {
            bell(0f, hz(d5), 0.7f, -0.2f, rng, decay = 1.2f, bright = 0.7f)
            anvil(0f, hz(d5) * 2f, 0.2f, -0.2f, rng, decay = 0.6f)
            bell(0.5f, hz(a4), 0.7f, 0.2f, rng, decay = 1.3f, bright = 0.7f)
            hall(); reverb(rv, 0.28f)
            fadeOut(3.3f, 4.2f)
        }.done(cue)

        Cue.HOUR_CHIME -> make(8f) {
            // A smith's rhythm on tuned anvils, answered by a deep iron bell and embers.
            val strikes = intArrayOf(a4, f4, d4, a3, d4, f4, a4, d5)
            val times = floatArrayOf(0f, 0.36f, 0.72f, 1.08f, 1.62f, 1.98f, 2.34f, 2.7f)
            for (k in strikes.indices) anvil(times[k], hz(strikes[k]) * 2f, if (k % 4 == 0) 0.9f else 0.65f, -0.3f + 0.6f * (k % 2), rng, decay = 0.9f)
            bell(3.3f, hz(d4), 0.9f, 0f, rng, decay = 1.5f, bright = 0.6f)
            swell(3.3f, hz(d3 - 12), 4f, 0.35f, attackFrac = 0.1f, harm = 0.8f)
            crackle(3.3f, 2.5f, rng, 50, 0.1f)
            hall(); reverb(rv, 0.3f)
            fadeOut(6.8f, 8f)
        }.done(cue)

        Cue.TIMER_SET -> make(1.6f) {
            anvil(0f, 1700f, 0.6f, -0.15f, rng, decay = 0.3f)
            anvil(0.08f, 2000f, 0.8f, 0.15f, rng, decay = 0.4f)
            crackle(0.08f, 0.2f, rng, 6, 0.12f)
            smithy(); reverb(rv, 0.2f)
            fadeOut(1.1f, 1.6f)
        }.done(cue)

        Cue.TIMER_FINAL_TICK -> make(0.9f) {
            anvil(0f, if (variant == 0) 2000f else 1700f, 0.8f, 0f, rng, decay = 0.2f)
            thump(0f, 140f, 0.35f, decay = 0.05f, drop = 1.5f)
            smithy(); reverb(rv, 0.15f)
            fadeOut(0.6f, 0.9f)
        }.done(cue)

        Cue.TIMER_COMPLETE -> make(6.4f) {
            thump(0f, 48f, 1f, decay = 0.8f, drop = 3f)
            anvil(0f, 700f, 1f, 0f, rng, decay = 2.5f)
            bell(0.02f, hz(d4), 0.6f, 0f, rng, decay = 1.4f, bright = 0.7f)
            crackle(0f, 1.8f, rng, 110, 0.2f, width = 1f)
            hiss(0.6f, 1.6f, 0.14f, -0.2f, rng)
            swell(0f, hz(d3 - 12), 4f, 0.35f, attackFrac = 0.06f, harm = 0.8f)
            hall(); reverb(rv, 0.32f)
            fadeOut(5.2f, 6.4f)
        }.done(cue)

        Cue.ALARM_SET -> make(2.6f) {
            bellows(0f, 0.35f, 0.3f, inhale = true, rng = rng)
            anvil(0.2f, hz(d5) * 2f, 0.7f, -0.2f, rng, decay = 0.9f)
            anvil(0.2f, hz(a5) * 2f, 0.55f, 0.2f, rng, decay = 0.9f)
            crackle(0.2f, 0.3f, rng, 8, 0.1f)
            hall(); reverb(rv, 0.25f)
            fadeOut(2f, 2.6f)
        }.done(cue)

        Cue.ALARM_DELETE -> make(1.6f) {
            hiss(0f, 0.45f, 0.18f, 0.1f, rng)
            clink(0.02f, 2600f, 0.6f, 0.2f, rng)
            clink(0.09f, 2100f, 0.55f, 0f, rng)
            clink(0.16f, 1700f, 0.5f, -0.2f, rng)
            smithy(); reverb(rv, 0.18f)
            fadeOut(1.1f, 1.6f)
        }.done(cue)

        Cue.ALARM_DISMISS -> make(5f) {
            for ((k, m) in intArrayOf(d4, f4, a4, d5).withIndex()) anvil(0.12f * k, hz(m) * 2f, 0.7f + 0.08f * k, -0.45f + 0.3f * k, rng, decay = 1.2f)
            bell(0.5f, hz(d4), 0.6f, 0f, rng, decay = 1.3f, bright = 0.7f)
            crackle(0.2f, 1.8f, rng, 40, 0.12f)
            hall(); reverb(rv, 0.3f)
            fadeOut(4f, 5f)
        }.done(cue)

        Cue.ALARM_SNOOZE -> make(3.4f) {
            bellows(0f, 1.2f, 0.25f, inhale = true, rng = rng)
            swell(0f, hz(d3), 2.6f, 0.25f, attackFrac = 0.4f, harm = 0.6f)
            anvil(0.2f, hz(a4) * 2f, 0.4f, 0.1f, rng, decay = 0.9f, bright = 0.5f)
            crackle(0.3f, 2f, rng, 14, 0.06f)
            hall(); reverb(rv, 0.25f)
            fadeOut(2.6f, 3.4f)
        }.done(cue)
    }
}
