package dev.clockform.clock.audio

import dev.clockform.clock.core.Cue

/**
 * NEON_RAIN — synthwave behind wet glass. Analog plucks (PolyBLEP + resonant SVF), tape-saturated clicks,
 * raindrops on glass, gated reverb and ping-pong echoes. Key: A minor.
 */
internal class NeonRainVoice(sr: Float) : StyleVoice(sr) {
    private val a2 = 45; private val f2 = 41; private val a3 = 57; private val e4 = 64; private val a4 = 69
    private val c5 = 72; private val e5 = 76; private val g5 = 79; private val a5 = 81; private val c6 = 84
    private val e6 = 88; private val a6 = 93

    private fun room() = rv.set(1.3f, 2.2f, 6000f, 0.015f, 0.72f)
    private fun bigRoom() = rv.set(1.9f, 2.8f, 5500f, 0.02f, 0.75f)
    private fun Bus.pingPong(wet: Float, fb: Float = 0.35f) {
        echoFx.set(0.28f, 0.42f, fb, 3200f, 0.85f)
        echo(echoFx, wet)
    }

    override fun render(cue: Cue, variant: Int, rng: Rng): CueSample = when (cue) {
        Cue.TAP -> make(0.5f) {
            tapeClick(0f, 0.8f, 0f, rng, tone = floatArrayOf(1f, 1.08f, 0.94f, 1.15f)[variant % 4])
            drop(0.002f, rng, 0.35f, 0.15f * rng.bi(), size = 0.2f)
            saturate(1.6f)
            room(); reverb(rv, 0.1f)
        }.done(cue)

        Cue.DETENT -> make(0.4f) {
            drop(0f, rng, 1f, 0.12f * rng.bi(), size = 0.15f + 0.1f * rng.next())
            tapeClick(0f, 0.35f, 0f, rng, tone = 1.4f + 0.1f * rng.bi())
            saturate(1.3f)
            room(); reverb(rv, 0.12f)
        }.done(cue)

        Cue.DETENT_MAJOR -> make(1.4f) {
            tapeClick(0f, 0.6f, 0f, rng, tone = 1.1f)
            pluck(0.001f, hz(a5), 0.55f, 0f, decay = 0.08f, cutoff = 1500f, envHz = 3000f)
            saturate(1.4f)
            pingPong(0.18f, 0.25f)
            room(); reverb(rv, 0.12f)
        }.done(cue)

        Cue.MODE_SWIPE -> make(1.2f) {
            whoosh(0f, 0.3f, 1500f, 7000f, 2f, 0.3f, -0.6f, 0.6f, rng, peak = 0.6f)
            tapeClick(CueLevels.SWIPE_LAND, 0.8f, 0.3f, rng)
            hat(CueLevels.SWIPE_LAND, 0.5f, 0.3f, rng)
            pluck(CueLevels.SWIPE_LAND, hz(e5), 0.35f, 0.3f, decay = 0.07f, cutoff = 1200f, envHz = 2500f)
            saturate(1.5f)
            room(); reverb(rv, 0.14f)
        }.done(cue)

        Cue.THEME_CHANGE -> make(4.2f) {
            snare(0f, 0.8f, 0f, rng)
            kick(0f, 0.8f)
            gatedReverb(rv.also { bigRoom() }, 0.7f, 0f, 0.22f)
            pad(0f, hzs(a3, c5 - 12, e4, g5 - 12, 71), 1.2f, 0.25f, 1.5f, 0.12f, 2500f, rng, detuneCents = 12f)
            val arp = intArrayOf(a4, c5, e5, a5, c6, e6)
            for ((k, m) in arp.withIndex()) pluck(0.07f * k, hz(m), 0.5f, -0.5f + 0.2f * k, decay = 0.15f, cutoff = 1000f, envHz = 4000f)
            pingPong(0.3f)
            saturate(1.4f)
            room(); reverb(rv, 0.15f)
            fadeOut(3.3f, 4.2f)
        }.done(cue)

        Cue.PANEL_OPEN -> make(1.3f) {
            for (m in intArrayOf(a4, c5, e5)) pluck(0f, hz(m), 0.35f, 0f, decay = 0.25f, cutoff = 400f, envHz = 3000f, q = 1.6f, width = 0.5f)
            whoosh(0f, 0.25f, 800f, 5000f, 1.5f, 0.15f, -0.3f, 0.3f, rng)
            saturate(1.4f)
            room(); reverb(rv, 0.15f)
        }.done(cue)

        Cue.PANEL_CLOSE -> make(1.1f) {
            for (m in intArrayOf(e4, a4, c5)) pluck(0f, hz(m), 0.32f, 0f, decay = 0.18f, cutoff = 300f, envHz = 1800f, q = 1.4f, width = 0.5f)
            whoosh(0f, 0.22f, 5000f, 800f, 1.5f, 0.15f, 0.3f, -0.3f, rng)
            saturate(1.4f)
            room(); reverb(rv, 0.15f)
        }.done(cue)

        Cue.TOGGLE_ON -> make(1.1f) {
            pluck(0f, hz(e5), 0.5f, -0.1f, decay = 0.1f, cutoff = 1200f, envHz = 3500f)
            pluck(CueLevels.TOGGLE_GAP, hz(a5), 0.6f, 0.1f, decay = 0.12f, cutoff = 1400f, envHz = 4000f)
            tapeClick(0f, 0.3f, 0f, rng, tone = 1.3f)
            saturate(1.4f)
            pingPong(0.15f, 0.2f)
            room(); reverb(rv, 0.12f)
        }.done(cue)

        Cue.TOGGLE_OFF -> make(1.1f) {
            pluck(0f, hz(a5), 0.5f, 0.1f, decay = 0.1f, cutoff = 1100f, envHz = 3000f)
            pluck(CueLevels.TOGGLE_GAP, hz(e5), 0.55f, -0.1f, decay = 0.1f, cutoff = 800f, envHz = 2000f)
            tapeClick(0f, 0.3f, 0f, rng, tone = 1.1f)
            saturate(1.4f)
            room(); reverb(rv, 0.12f)
        }.done(cue)

        Cue.START -> make(2.2f) {
            kick(0f, 0.9f)
            snare(0f, 0.6f, 0f, rng)
            gatedReverb(rv.also { bigRoom() }, 0.6f, 0f, 0.2f)
            for (m in intArrayOf(a3, e4, a4)) pluck(0f, hz(m), 0.45f, 0f, decay = 0.3f, cutoff = 900f, envHz = 5000f, sub = 0.3f, width = 0.4f)
            saturate(1.6f)
            room(); reverb(rv, 0.12f)
            fadeOut(1.6f, 2.2f)
        }.done(cue)

        Cue.PAUSE -> make(1.2f) {
            tapeClick(0f, 0.6f, 0f, rng)
            pluck(0f, hz(a4), 0.6f, 0f, decay = 0.5f, cutoff = 1200f, envHz = 2500f, sub = 0.3f)
            tapeStop(0.03f, 0.4f)
            saturate(1.5f)
            room(); reverb(rv, 0.12f)
        }.done(cue)

        Cue.RESUME -> make(1.4f) {
            hat(0f, 0.5f, 0.2f, rng)
            pluck(0f, hz(a4), 0.5f, -0.1f, decay = 0.12f, cutoff = 1300f, envHz = 4000f)
            pluck(0.05f, hz(e5), 0.55f, 0.1f, decay = 0.15f, cutoff = 1500f, envHz = 4500f)
            saturate(1.4f)
            pingPong(0.15f, 0.25f)
            room(); reverb(rv, 0.12f)
        }.done(cue)

        Cue.RESET -> make(1.4f) {
            whoosh(0f, 0.32f, 8000f, 300f, 1.4f, 0.3f, 0.5f, -0.5f, rng, peak = 0.9f)
            for (k in 0 until 8) pluck(0.035f * k, hz(a6 - 3 * k), 0.18f, 0.4f - 0.1f * k, decay = 0.02f, cutoff = 2500f, envHz = 2000f)
            tapeClick(0.31f, 0.9f, 0f, rng, tone = 0.8f)
            kick(0.31f, 0.5f)
            saturate(1.6f)
            room(); reverb(rv, 0.12f)
        }.done(cue)

        Cue.LAP -> make(1.6f) {
            hat(0f, 0.5f, -0.2f, rng)
            pluck(0f, hz(c6), 0.6f, 0.1f, decay = 0.12f, cutoff = 1500f, envHz = 4500f)
            saturate(1.4f)
            pingPong(0.25f, 0.3f)
            room(); reverb(rv, 0.12f)
        }.done(cue)

        Cue.CLOCK_TICK -> make(0.25f) {
            hat(0f, 0.8f, if (variant == 0) -0.08f else 0.08f, rng, dur = if (variant == 0) 0.03f else 0.024f)
            drop(0f, rng, 0.25f, 0f, size = 0.1f)
            saturate(1.3f)
            room(); reverb(rv, 0.06f)
        }.done(cue)

        Cue.MINUTE_CHIME -> make(3.2f) {
            pad(0f, hzs(a4, e5), 0.4f, 0.1f, 1.2f, 0.08f, 2000f, rng)
            pluck(0f, hz(e5), 0.6f, -0.2f, decay = 0.25f, cutoff = 1300f, envHz = 4000f)
            pluck(0.28f, hz(a5), 0.65f, 0.2f, decay = 0.3f, cutoff = 1500f, envHz = 4500f)
            saturate(1.3f)
            pingPong(0.35f)
            room(); reverb(rv, 0.18f)
            fadeOut(2.5f, 3.2f)
        }.done(cue)

        Cue.HOUR_CHIME -> make(6.2f) {
            val step = 0.14f
            val bar1 = intArrayOf(a4, c5, e5, g5, a5, g5, e5, c5)
            val bar2 = intArrayOf(f2 + 24, a4, c5, e5, a5, e5, c5, a4)
            for ((k, m) in bar1.withIndex()) pluck(step * k, hz(m), 0.5f, -0.4f + 0.1f * k, decay = 0.14f, cutoff = 1100f, envHz = 3500f)
            for ((k, m) in bar2.withIndex()) pluck(1.12f + step * k, hz(m), 0.5f, 0.4f - 0.1f * k, decay = 0.14f, cutoff = 1100f, envHz = 3500f)
            pluck(0f, hz(a2), 0.5f, 0f, decay = 0.5f, cutoff = 300f, envHz = 800f, sub = 0.5f, width = 0f)
            pluck(1.12f, hz(f2), 0.5f, 0f, decay = 0.5f, cutoff = 300f, envHz = 800f, sub = 0.5f, width = 0f)
            pad(0f, hzs(a3, c5 - 12, e4), 1.1f, 0.2f, 0.4f, 0.08f, 2200f, rng, detuneCents = 12f)
            pad(1.12f, hzs(f2 + 12, a3, c5 - 12, e4), 1.5f, 0.2f, 1.8f, 0.08f, 2200f, rng, detuneCents = 12f)
            pluck(2.24f, hz(e6), 0.55f, 0f, decay = 0.5f, cutoff = 1500f, envHz = 4000f)
            saturate(1.4f)
            pingPong(0.3f)
            room(); reverb(rv, 0.2f)
            fadeOut(5.2f, 6.2f)
        }.done(cue)

        Cue.TIMER_SET -> make(1.4f) {
            hat(0f, 0.4f, 0f, rng)
            pluck(0f, hz(a5), 0.5f, -0.15f, decay = 0.08f, cutoff = 1500f, envHz = 4000f)
            pluck(0.06f, hz(e6), 0.6f, 0.15f, decay = 0.12f, cutoff = 1800f, envHz = 5000f)
            saturate(1.4f)
            pingPong(0.2f, 0.25f)
            room(); reverb(rv, 0.12f)
        }.done(cue)

        Cue.TIMER_FINAL_TICK -> make(0.6f) {
            hat(0f, 0.7f, 0f, rng, dur = 0.035f)
            thump(0f, 900f, 0.35f, decay = 0.025f, drop = 1.2f)
            drop(0f, rng, 0.5f, 0f, size = if (variant == 0) 0.2f else 0.5f)
            saturate(1.5f)
            room(); reverb(rv, 0.1f)
        }.done(cue)

        Cue.TIMER_COMPLETE -> make(5f) {
            kick(0f, 1f)
            snare(0f, 0.9f, 0f, rng)
            gatedReverb(rv.also { bigRoom() }, 0.8f, 0f, 0.26f)
            for (m in intArrayOf(a3, e4, a4, c5, e5)) pluck(0f, hz(m), 0.4f, 0f, decay = 0.6f, cutoff = 600f, envHz = 6000f, q = 0.9f, width = 0.6f)
            for ((k, m) in intArrayOf(a5, c6, e6, a6).withIndex()) pluck(0.3f + 0.07f * k, hz(m), 0.45f, -0.4f + 0.27f * k, decay = 0.2f, cutoff = 1500f, envHz = 4500f)
            for (k in 0 until 15) drop(0.3f + rng.next() * 1.5f, rng, 0.3f, rng.bi() * 0.8f, size = rng.next())
            pingPong(0.3f)
            saturate(1.5f)
            room(); reverb(rv, 0.18f)
            fadeOut(4f, 5f)
        }.done(cue)

        Cue.ALARM_SET -> make(2.4f) {
            hat(0f, 0.4f, 0f, rng)
            for ((k, m) in intArrayOf(a4, c5, e5).withIndex()) pluck(0.06f * k, hz(m), 0.5f + 0.05f * k, -0.3f + 0.3f * k, decay = 0.15f, cutoff = 1200f, envHz = 4000f)
            saturate(1.4f)
            pingPong(0.3f)
            room(); reverb(rv, 0.15f)
            fadeOut(1.8f, 2.4f)
        }.done(cue)

        Cue.ALARM_DELETE -> make(1.4f) {
            pluck(0f, hz(e5), 0.5f, 0.1f, decay = 0.4f, cutoff = 1200f, envHz = 2500f)
            pluck(0.06f, hz(c5), 0.5f, -0.1f, decay = 0.4f, cutoff = 1000f, envHz = 2000f)
            tapeStop(0.08f, 0.35f)
            thump(0.1f, 90f, 0.5f, decay = 0.2f, drop = 1.8f)
            saturate(1.5f)
            room(); reverb(rv, 0.12f)
        }.done(cue)

        Cue.ALARM_DISMISS -> make(4.6f) {
            kick(0f, 0.7f)
            snare(0f, 0.6f, 0f, rng)
            gatedReverb(rv.also { bigRoom() }, 0.6f, 0f, 0.22f)
            pad(0f, hzs(f2 + 12, a3, c5 - 12, e4, g5 - 12), 1.2f, 0.2f, 2f, 0.12f, 2600f, rng, detuneCents = 12f)
            for ((k, m) in intArrayOf(c5, e5, g5, c6, e6).withIndex()) pluck(0.1f + 0.08f * k, hz(m), 0.5f, -0.5f + 0.25f * k, decay = 0.18f, cutoff = 1300f, envHz = 4500f)
            pingPong(0.3f)
            saturate(1.4f)
            room(); reverb(rv, 0.18f)
            fadeOut(3.6f, 4.6f)
        }.done(cue)

        Cue.ALARM_SNOOZE -> make(3f) {
            pluck(0f, hz(e5), 0.45f, 0.15f, decay = 0.3f, cutoff = 900f, envHz = 2000f)
            pluck(0.3f, hz(c5), 0.42f, -0.15f, decay = 0.4f, cutoff = 800f, envHz = 1800f)
            for (k in 0 until 6) drop(0.1f + rng.next() * 1.2f, rng, 0.25f, rng.bi() * 0.8f, size = rng.next() * 0.6f)
            saturate(1.3f)
            pingPong(0.3f)
            room(); reverb(rv, 0.2f)
            fadeOut(2.3f, 3f)
        }.done(cue)
    }
}
