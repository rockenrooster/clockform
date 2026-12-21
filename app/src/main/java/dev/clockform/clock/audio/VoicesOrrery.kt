package dev.clockform.clock.audio

import dev.clockform.clock.core.Cue

/**
 * ORRERY — luxury horology in macro. Escapement ticks, jewelled ratchet detents, music-box tines, a celesta,
 * minute-repeater wire gongs (Westminster-like hour), all in a warm small salon. Key: E major.
 */
internal class OrreryVoice(sr: Float) : ThemeVoice(sr) {
    private val e4 = 64; private val b4 = 71; private val e5 = 76; private val fs5 = 78; private val gs5 = 80
    private val a5 = 81; private val b5 = 83; private val cs6 = 85; private val e6 = 88; private val gs6 = 92
    private val b6 = 95; private val e7 = 100

    private fun room() = rv.set(0.55f, 0.9f, 5200f, 0.008f, 0.7f)
    private fun salon() = rv.set(0.95f, 1.9f, 4500f, 0.014f, 0.72f)

    override fun render(cue: Cue, variant: Int, rng: Rng): CueSample = when (cue) {
        Cue.TAP -> make(0.5f) {
            val p = 1f + 0.035f * (variant - 1.5f)
            noiseBurst(0f, 0.0007f, rng, 2200f, 15000f, 0.45f)
            modes(0f, 5200f * p, fa(1f, 1.47f, 2.09f), fa(1f, 0.5f, 0.3f), fa(0.035f, 0.025f, 0.015f), 0.22f)
            thump(0f, 520f * p, 0.18f, decay = 0.025f, drop = 1.3f)
            room(); reverb(rv, 0.16f)
        }.done(cue)

        Cue.DETENT -> make(0.4f) {
            ratchet(0.001f, rng, 1f, weight = 0.1f * rng.next(), pan = 0.08f * rng.bi(), pitch = 1f + 0.02f * rng.bi())
            room(); reverb(rv, 0.11f)
        }.done(cue)

        Cue.DETENT_MAJOR -> make(1.6f) {
            ratchet(0.001f, rng, 1f, weight = 1f, pitch = 0.94f + 0.02f * rng.bi())
            tine(0.004f, hz(e6) * (1f + 0.0015f * rng.bi()), 0.32f, 0f, rng, decay = 0.55f)
            room(); reverb(rv, 0.16f)
        }.done(cue)

        Cue.MODE_SWIPE -> make(1.0f) {
            val land = CueLevels.SWIPE_LAND
            whoosh(0f, 0.3f, 900f, 3800f, 1.2f, 0.3f, -0.5f, 0.5f, rng, peak = 0.6f)
            // Gear train spinning up, then the escapement lands.
            var t = 0.03f
            for (k in 0 until 7) {
                ratchet(t, rng, 0.25f + 0.04f * k, pan = -0.4f + 0.12f * k, pitch = 0.9f + 0.04f * k)
                t += 0.03f - 0.0032f * k
            }
            escapement(land - 0.0045f, rng, 1f, pitch = 1.05f)
            ratchet(land, rng, 0.6f, weight = 0.8f)
            room(); reverb(rv, 0.15f)
        }.done(cue)

        Cue.THEME_CHANGE -> make(4.8f) {
            gong(0f, hz(e4 - 12), 0.75f, -0.1f, rng, decay = 1.3f, bright = 0.6f)
            val arp = intArrayOf(e5, b5, e6, gs6, b6)
            for ((k, m) in arp.withIndex()) celesta(0.06f + 0.09f * k, hz(m), 0.4f + 0.07f * k, -0.5f + 0.25f * k, rng)
            tine(0.58f, hz(e7), 0.22f, 0.4f, rng, decay = 0.8f)
            salon(); reverb(rv, 0.3f)
        }.done(cue)

        Cue.PANEL_OPEN -> make(1.7f) {
            whoosh(0f, 0.25f, 600f, 2600f, 0.9f, 0.22f, -0.2f, 0.2f, rng)
            celesta(0.03f, hz(b5), 0.33f, -0.15f, rng, decay = 0.6f)
            celesta(0.11f, hz(e6), 0.42f, 0.15f, rng, decay = 0.7f)
            room(); reverb(rv, 0.2f)
        }.done(cue)

        Cue.PANEL_CLOSE -> make(1.5f) {
            whoosh(0f, 0.22f, 2400f, 700f, 0.9f, 0.2f, 0.2f, -0.2f, rng)
            celesta(0.02f, hz(e6), 0.33f, 0.15f, rng, decay = 0.5f)
            celesta(0.09f, hz(b5), 0.3f, -0.15f, rng, decay = 0.6f)
            room(); reverb(rv, 0.2f)
        }.done(cue)

        Cue.TOGGLE_ON -> make(1.2f) {
            val g = CueLevels.TOGGLE_GAP
            ratchet(0f, rng, 0.6f, pitch = 0.95f)
            ratchet(g, rng, 0.85f, weight = 0.3f, pitch = 1.12f)
            tine(g + 0.002f, hz(gs6), 0.22f, 0.1f, rng, decay = 0.4f)
            room(); reverb(rv, 0.14f)
        }.done(cue)

        Cue.TOGGLE_OFF -> make(1.0f) {
            val g = CueLevels.TOGGLE_GAP
            ratchet(0f, rng, 0.7f, pitch = 1.08f)
            ratchet(g, rng, 0.6f, weight = 0.6f, pitch = 0.85f)
            tine(g + 0.002f, hz(cs6), 0.14f, -0.1f, rng, decay = 0.3f, bright = 0.6f)
            room(); reverb(rv, 0.14f)
        }.done(cue)

        Cue.START -> make(2.4f) {
            ratchet(0f, rng, 1f, weight = 0.7f)
            val notes = intArrayOf(e5, gs5, b5, e6)
            for ((k, m) in notes.withIndex()) tine(0.02f + 0.035f * k, hz(m), 0.45f + 0.05f * k, -0.3f + 0.2f * k, rng, decay = 0.8f)
            room(); reverb(rv, 0.2f)
        }.done(cue)

        Cue.PAUSE -> make(1.8f) {
            ratchet(0f, rng, 0.9f, weight = 0.6f, pitch = 0.9f)
            tine(0.02f, hz(b5), 0.4f, 0.1f, rng, decay = 0.5f)
            tine(0.1f, hz(gs5), 0.36f, -0.1f, rng, decay = 0.6f, bright = 0.7f)
            room(); reverb(rv, 0.2f)
        }.done(cue)

        Cue.RESUME -> make(1.8f) {
            ratchet(0f, rng, 0.9f, weight = 0.5f)
            tine(0.02f, hz(b5), 0.38f, -0.1f, rng, decay = 0.5f)
            tine(0.07f, hz(e6), 0.42f, 0.1f, rng, decay = 0.6f)
            room(); reverb(rv, 0.2f)
        }.done(cue)

        Cue.RESET -> make(1.4f) {
            // Fly-back: a fast rewinding ratchet that slows into a firm stop.
            var t = 0f
            for (k in 0 until 14) {
                val u = k / 13f
                ratchet(t, rng, 0.75f - 0.35f * u, pan = 0.4f - 0.6f * u, pitch = 1.15f - 0.3f * u)
                t += 0.014f + 0.016f * u * u
            }
            thump(t + 0.02f, 150f, 0.6f, decay = 0.09f, drop = 1.8f)
            escapement(t + 0.02f, rng, 0.9f, pitch = 0.9f)
            room(); reverb(rv, 0.16f)
        }.done(cue)

        Cue.LAP -> make(1.8f) {
            noiseBurst(0f, 0.001f, rng, 1500f, 12000f, 0.4f)
            ratchet(0f, rng, 1f, weight = 0.4f)
            ratchet(0.018f, rng, 0.5f, pitch = 1.2f)
            tine(0.02f, hz(e6), 0.4f, 0.15f, rng, decay = 0.7f)
            room(); reverb(rv, 0.18f)
        }.done(cue)

        Cue.CLOCK_TICK -> make(0.35f) {
            escapement(0f, rng, 1f, pitch = if (variant == 0) 1f else 0.9f, pan = if (variant == 0) -0.06f else 0.06f)
            room(); reverb(rv, 0.1f)
        }.done(cue)

        Cue.MINUTE_CHIME -> make(4.2f) {
            gong(0f, hz(gs5), 0.85f, 0.15f, rng)
            gong(0.42f, hz(e5), 0.75f, -0.15f, rng)
            salon(); reverb(rv, 0.28f)
        }.done(cue)

        Cue.HOUR_CHIME -> make(8.8f) {
            // Two Westminster changes on repeater gongs, then the deep hour gong.
            val change1 = intArrayOf(gs5, fs5, e5, b4)
            val change2 = intArrayOf(e5, gs5, fs5, b4)
            for ((k, m) in change1.withIndex()) gong(0.45f * k, hz(m), if (k == 3) 0.9f else 0.75f, 0.2f - 0.12f * k, rng, decay = 0.9f)
            for ((k, m) in change2.withIndex()) gong(2.1f + 0.45f * k, hz(m), if (k == 3) 0.9f else 0.75f, -0.2f + 0.12f * k, rng, decay = 0.9f)
            gong(4.3f, hz(e4 - 12), 1f, 0f, rng, decay = 1.4f, bright = 0.7f)
            bell(4.3f, hz(e4), 0.35f, 0f, rng, decay = 0.8f, bright = 0.5f)
            salon(); reverb(rv, 0.3f)
            fadeOut(7.6f, 8.8f)
        }.done(cue)

        Cue.TIMER_SET -> make(1.9f) {
            for (k in 0 until 3) ratchet(0.03f * k, rng, 0.6f + 0.15f * k, pitch = 0.95f + 0.06f * k)
            celesta(0.08f, hz(b5), 0.4f, -0.15f, rng, decay = 0.6f)
            celesta(0.15f, hz(e6), 0.48f, 0.15f, rng, decay = 0.7f)
            room(); reverb(rv, 0.2f)
        }.done(cue)

        Cue.TIMER_FINAL_TICK -> make(1.0f) {
            escapement(0f, rng, 1f, pitch = if (variant == 0) 1.06f else 0.98f)
            tine(0.004f, hz(if (variant == 0) e6 else b5), 0.24f, 0f, rng, decay = 0.35f)
            room(); reverb(rv, 0.14f)
        }.done(cue)

        Cue.TIMER_COMPLETE -> make(5.8f) {
            gong(0f, hz(e4 - 24), 1f, 0f, rng, decay = 1.2f, bright = 0.8f)
            bell(0f, hz(e5), 0.6f, 0f, rng, decay = 0.9f)
            val cascade = intArrayOf(b6, gs6, e6, b5, gs5, e5)
            for ((k, m) in cascade.withIndex()) celesta(0.08f + 0.075f * k, hz(m), 0.5f, 0.5f - 0.2f * k, rng, decay = 0.8f)
            val bloom = intArrayOf(e5, gs5, b5, e6)
            for ((k, m) in bloom.withIndex()) celesta(0.62f + 0.025f * k, hz(m), 0.55f, -0.45f + 0.3f * k, rng, decay = 1.2f)
            tine(0.75f, hz(e7), 0.25f, 0.5f, rng, decay = 0.9f)
            tine(0.9f, hz(b6), 0.2f, -0.5f, rng, decay = 0.9f)
            salon(); reverb(rv, 0.32f)
            fadeOut(4.8f, 5.8f)
        }.done(cue)

        Cue.ALARM_SET -> make(2.6f) {
            for (k in 0 until 5) ratchet(0.034f * k, rng, 0.5f + 0.1f * k, pitch = 0.9f + 0.05f * k)
            celesta(0.2f, hz(e5), 0.45f, -0.2f, rng)
            celesta(0.2f, hz(b5), 0.4f, 0.2f, rng)
            tine(0.3f, hz(gs6), 0.3f, 0.3f, rng, decay = 0.7f)
            salon(); reverb(rv, 0.22f)
        }.done(cue)

        Cue.ALARM_DELETE -> make(1.6f) {
            tine(0f, hz(b5), 0.4f, 0.2f, rng, decay = 0.25f, bright = 0.5f)
            tine(0.07f, hz(gs5), 0.38f, 0f, rng, decay = 0.25f, bright = 0.45f)
            tine(0.14f, hz(e5), 0.36f, -0.2f, rng, decay = 0.3f, bright = 0.4f)
            thump(0.14f, 160f, 0.35f, decay = 0.08f, drop = 1.5f)
            ratchet(0.14f, rng, 0.4f, weight = 0.9f, pitch = 0.8f)
            room(); reverb(rv, 0.18f)
        }.done(cue)

        Cue.ALARM_DISMISS -> make(4.8f) {
            gong(0f, hz(e4), 0.7f, 0f, rng, decay = 0.9f, bright = 0.7f)
            val chord = intArrayOf(e5, gs5, b5)
            for ((k, m) in chord.withIndex()) celesta(0.03f * k, hz(m), 0.5f, -0.35f + 0.35f * k, rng, decay = 1.1f)
            tine(0.2f, hz(e6), 0.38f, 0.2f, rng)
            tine(0.35f, hz(gs6), 0.34f, 0.35f, rng)
            tine(0.5f, hz(b6), 0.3f, 0.5f, rng)
            salon(); reverb(rv, 0.3f)
            fadeOut(3.9f, 4.8f)
        }.done(cue)

        Cue.ALARM_SNOOZE -> make(3.2f) {
            celesta(0f, hz(gs5), 0.5f, 0.15f, rng, decay = 1.1f, bright = 0.7f)
            celesta(0.28f, hz(e5), 0.45f, -0.15f, rng, decay = 1.3f, bright = 0.6f)
            tine(0.56f, hz(b4 + 12), 0.15f, 0f, rng, decay = 0.8f, bright = 0.5f)
            salon(); reverb(rv, 0.26f)
        }.done(cue)
    }
}
