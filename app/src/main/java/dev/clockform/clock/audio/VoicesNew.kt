package dev.clockform.clock.audio

import dev.clockform.clock.core.Cue

/** DEPARTURES — a great station hall: the split-flap board, a vibraphone gong, footsteps and air. D major. */
internal class DeparturesVoice(sr: Float) : KitVoice(sr) {
    override val scale = intArrayOf(62, 64, 66, 69, 71, 74, 76, 78, 81, 83, 86)
    override val chord = intArrayOf(50, 57, 61, 66)
    override val hourTune = intArrayOf(3, 8, 7, 5)
    override val minuteTune = intArrayOf(7, 5)
    override val doneTune = intArrayOf(3, 5, 7, 8)
    override fun small() = rv.set(1.6f, 1.8f, 4200f, 0.03f, 0.72f)
    override fun large() = rv.set(2.5f, 4.2f, 3800f, 0.05f, 0.75f)
    override fun Bus.note(t: Float, m: Int, vel: Float, pan: Float, decay: Float, rng: Rng) {
        celesta(t, hz(m), vel, pan, rng, decay, 0.6f)
        modes(t, hz(m), fa(1f, 4f), fa(1f, 0.10f), fa(1.8f * decay, 0.3f), 0.18f * vel, -pan, attack = 0.002f)
    }
    override fun Bus.click(t: Float, vel: Float, weight: Float, pan: Float, rng: Rng, variant: Int) {
        flap(t, vel, pan, rng, floatArrayOf(1f, 0.93f, 1.07f, 0.97f, 1.12f, 0.9f, 1.03f, 0.95f)[variant % 8] * (1f - 0.25f * weight))
        if (weight > 0.55f) flap(t + 0.03f, vel * 0.7f, -pan, rng, 0.8f)
    }
    override fun Bus.sweep(t: Float, dur: Float, up: Boolean, vel: Float, rng: Rng) = flutter(t, dur * 0.62f, (dur * 40f).toInt().coerceAtLeast(5), vel * 0.8f, rng, slow = if (up) 1.5f else 0.8f)
    override fun Bus.bed(t: Float, notes: IntArray, dur: Float, vel: Float, rng: Rng) = pad(t, hzs(*notes), dur * 0.6f, dur * 0.25f, dur * 0.4f, 0.10f * vel, 700f, rng)
    override fun Bus.dust(t: Float, dur: Float, count: Int, vel: Float, rng: Rng) = flutter(t, dur, count / 2, vel * 0.5f, rng, width = 1f, slow = 1.2f)
    override fun signature(cue: Cue, variant: Int, rng: Rng): CueSample? = when (cue) {
        // Every row of the board turns over, then the gong.
        Cue.THEME_CHANGE -> cue(cue, 5f, big = true) {
            flutter(0f, 1.9f, 90, 0.75f, rng, width = 1f, slow = 1.7f)
            run(1.25f, intArrayOf(3, 8, 7), 0.34f, 0.7f, 1.6f, rng, 0.3f)
            bed(1.2f, chord, 3f, 0.4f, rng)
        }
        Cue.CLOCK_TICK -> cue(cue, 0.4f, amount = 0.16f) { flap(0f, 0.6f, if (variant == 0) -0.05f else 0.05f, rng, if (variant == 0) 1f else 0.9f) }
        Cue.TIMER_COMPLETE -> cue(cue, 5.5f, big = true) {
            flutter(0f, 1.2f, 46, 0.6f, rng, slow = 1.5f)
            run(0f, intArrayOf(3, 8, 7, 5), 0.3f, 0.75f, 1.8f, rng, 0.4f)
            run(1.5f, intArrayOf(3, 8, 7, 5), 0.3f, 0.6f, 2f, rng, 0.4f)
            bed(0f, chord, 4f, 0.4f, rng)
        }
        else -> null
    }
}

/** CATHODE — glowing gas and valves: relays, mains hum, an electric piano through a warm amplifier. C minor. */
internal class CathodeVoice(sr: Float) : KitVoice(sr) {
    override val scale = intArrayOf(60, 63, 65, 67, 70, 72, 75, 77, 79, 82, 84)
    override val chord = intArrayOf(48, 55, 58, 63, 67)
    override val hourTune = intArrayOf(5, 4, 3, 6, 5)
    override val doneTune = intArrayOf(0, 3, 4, 5, 7)
    override fun small() = rv.set(0.7f, 0.9f, 3600f, 0.008f, 0.7f)
    override fun large() = rv.set(1.5f, 2.4f, 3200f, 0.02f, 0.72f)
    override fun Bus.colour() { saturate(1.6f); highShelf(6000f, -4f); if (n > sr * 1.8f) tremolo(4.6f, 0.13f) }
    override fun Bus.note(t: Float, m: Int, vel: Float, pan: Float, decay: Float, rng: Rng) = epiano(t, hz(m), vel, pan, 1.5f * decay + 0.2f)
    override fun Bus.click(t: Float, vel: Float, weight: Float, pan: Float, rng: Rng, variant: Int) = relay(t, vel, pan, rng, (1.12f - 0.4f * weight) * floatArrayOf(1f, 0.95f, 1.05f, 0.98f)[variant % 4])
    override fun Bus.sweep(t: Float, dur: Float, up: Boolean, vel: Float, rng: Rng) {
        // Tuning across the band.
        glide(t, if (up) 420f else 1500f, if (up) 1500f else 420f, dur, 0.10f * vel, -0.4f, 0.4f, harm = 0.12f)
        whoosh(t, dur, if (up) 900f else 3000f, if (up) 3000f else 900f, 1.2f, 0.3f * vel, -0.5f, 0.5f, rng)
    }
    override fun Bus.bed(t: Float, notes: IntArray, dur: Float, vel: Float, rng: Rng) {
        pad(t, hzs(*notes), dur * 0.6f, dur * 0.2f, dur * 0.4f, 0.10f * vel, 520f, rng)
        ignite(t, dur, 0.10f * vel, 0f, rng)
    }
    override fun Bus.dust(t: Float, dur: Float, count: Int, vel: Float, rng: Rng) = crackle(t, dur, rng, count, 0.12f * vel)
    override fun signature(cue: Cue, variant: Int, rng: Rng): CueSample? = when (cue) {
        // Mains on: the transformer thumps, six tubes strike one after another.
        Cue.THEME_CHANGE -> cue(cue, 5f, big = true) {
            thump(0f, 55f, 0.9f, 0f, decay = 0.4f, drop = 1.6f); relay(0f, 0.9f, 0f, rng, 0.7f)
            swell(0f, 100f, 3.6f, 0.10f, attackFrac = 0.3f, harm = 0.8f)
            for (k in 0..5) { val at = 0.35f + 0.13f * k; relay(at, 0.45f, -0.7f + 0.28f * k, rng, 1.1f); ignite(at, 0.8f, 0.30f, -0.7f + 0.28f * k, rng) }
            for ((k, m) in chord.withIndex()) epiano(1.2f + 0.018f * k, hz(m + 12), 0.5f, -0.4f + 0.2f * k, 3f)
        }
        Cue.TOGGLE_ON -> cue(cue, 0.9f) { relay(0f, 0.7f, -0.1f, rng); relay(CueLevels.TOGGLE_GAP, 0.8f, 0.1f, rng, 0.85f); ignite(CueLevels.TOGGLE_GAP, 0.35f, 0.4f, 0f, rng); epiano(CueLevels.TOGGLE_GAP, hz(s(5)), 0.3f, 0f, 0.6f) }
        else -> null
    }
}

/** SUMI — ink, paper, water, wood: koto strings, a bamboo flute, the brush. D hirajoshi. */
internal class SumiVoice(sr: Float) : KitVoice(sr) {
    override val scale = intArrayOf(62, 64, 65, 69, 70, 74, 76, 77, 81, 82, 86)
    override val chord = intArrayOf(38, 50, 57)
    override val pace = 0.095f
    override val hourTune = intArrayOf(5, 4, 3, 5, 8)
    override val minuteTune = intArrayOf(8, 5)
    override val doneTune = intArrayOf(0, 2, 3, 5, 7, 8)
    override fun small() = rv.set(0.9f, 1.1f, 5200f, 0.012f, 0.7f)
    override fun large() = rv.set(1.9f, 3.4f, 4200f, 0.03f, 0.74f)
    override fun Bus.note(t: Float, m: Int, vel: Float, pan: Float, decay: Float, rng: Rng) = string(t, hz(m), 0.55f * vel, pan, rng, 1.5f * decay + 0.4f, 0.62f, 0.09f, 0.010f)
    override fun Bus.click(t: Float, vel: Float, weight: Float, pan: Float, rng: Rng, variant: Int) {
        if (weight > 0.75f) bamboo(t, vel, pan, rng) else block(t, (980f - 420f * weight) * floatArrayOf(1f, 0.94f, 1.06f, 0.97f, 1.03f, 0.91f, 1.09f, 0.99f)[variant % 8], vel * 0.8f, pan, rng, 0.45f + 0.7f * weight)
    }
    override fun Bus.sweep(t: Float, dur: Float, up: Boolean, vel: Float, rng: Rng) = brush(t, dur * 1.5f, 0.8f * vel, if (up) -0.6f else 0.6f, if (up) 0.6f else -0.6f, rng, hz = if (up) 1500f else 1000f)
    override fun Bus.bed(t: Float, notes: IntArray, dur: Float, vel: Float, rng: Rng) {
        flute(t + 0.05f, hz(notes.last() + 12), dur * 0.8f, 0.20f * vel, 0.2f, rng)
        swell(t, hz(notes[0]), dur, 0.12f * vel)
    }
    override fun Bus.dust(t: Float, dur: Float, count: Int, vel: Float, rng: Rng) { repeat(count / 6 + 1) { drop(t + rng.next() * dur, rng, 0.35f * vel, rng.bi() * 0.7f, 0.7f) } }
    override fun signature(cue: Cue, variant: Int, rng: Rng): CueSample? = when (cue) {
        // One stroke across the sheet, a run down the strings, the flute answers.
        Cue.THEME_CHANGE -> cue(cue, 5f, big = true) {
            brush(0f, 1.1f, 1f, -0.8f, 0.8f, rng, dry = 0.85f)
            for (k in 0..10) string(0.55f + 0.045f * k, hz(scale[10 - k]), 0.32f, 0.6f - 0.12f * k, rng, 2.4f, 0.6f, 0.09f)
            flute(1.2f, hz(81), 1.9f, 0.28f, 0.15f, rng); swell(0.4f, hz(38), 3f, 0.14f)
        }
        Cue.HOUR_CHIME -> cue(cue, 8f, big = true) {
            bell(0f, 174f, 0.9f, 0f, rng, 1.3f, 0.5f)                       // the temple bell, once
            run(1.1f, hourTune, 0.5f, 0.55f, 1.8f, rng, 0.4f)
            flute(3.4f, hz(81), 2f, 0.16f, 0.3f, rng)
        }
        else -> null
    }
}

/** BOREALIS — ice, wind, distant voices. E major, open. */
internal class BorealisVoice(sr: Float) : KitVoice(sr) {
    override val scale = intArrayOf(64, 66, 71, 73, 76, 78, 80, 83, 85, 88, 90)
    override val chord = intArrayOf(52, 59, 64, 68)
    override val pace = 0.10f
    override val wet = 0.34f
    override val wetBig = 0.46f
    override val hourTune = intArrayOf(4, 7, 6, 2, 4)
    override val doneTune = intArrayOf(2, 4, 5, 7, 9)
    override fun small() = rv.set(2f, 2.8f, 7000f, 0.03f, 0.75f)
    override fun large() = rv.set(2.6f, 6.5f, 6000f, 0.05f, 0.76f)
    override fun Bus.note(t: Float, m: Int, vel: Float, pan: Float, decay: Float, rng: Rng) { glass(t, hz(m), 0.8f * vel, pan, 1.6f * decay, 0.003f, 0.8f); grain(t, hz(m + 12), 0.04f, 0.07f * vel, -pan) }
    override fun Bus.click(t: Float, vel: Float, weight: Float, pan: Float, rng: Rng, variant: Int) {
        noiseBurst(t, 0.0012f + 0.003f * weight, rng, 2600f - 1500f * weight, 13000f, 0.4f * vel, pan)
        modes(t, (5200f - 2600f * weight) * (1f + 0.05f * rng.bi()), fa(1f, 1.37f, 1.91f), fa(1f, 0.6f, 0.35f), fa(0.03f + 0.03f * weight, 0.02f, 0.012f), 0.22f * vel, pan)
        if (weight > 0.55f) thump(t, 120f, 0.4f * vel * weight, pan, decay = 0.10f, drop = 1.6f)
    }
    override fun Bus.sweep(t: Float, dur: Float, up: Boolean, vel: Float, rng: Rng) {
        whoosh(t, dur * 1.5f, if (up) 500f else 2400f, if (up) 2600f else 450f, 1.6f, 0.7f * vel, -0.6f, 0.6f, rng)
        if (up) icePew(t + 0.02f, 0.10f * vel, 0.4f, rng, 5200f, 420f, 0.3f)
    }
    override fun Bus.bed(t: Float, notes: IntArray, dur: Float, vel: Float, rng: Rng) = choir(t, hzs(*notes), dur, 0.55f * vel, rng, 0.35f, 0.45f)
    override fun Bus.dust(t: Float, dur: Float, count: Int, vel: Float, rng: Rng) = sparkles(t, dur, rng, hzs(100, 102, 104, 107, 109), count, 0.09f * vel)
    override fun signature(cue: Cue, variant: Int, rng: Rng): CueSample? = when (cue) {
        // The lake cracks from shore to shore and the sky answers.
        Cue.THEME_CHANGE -> cue(cue, 5.4f, big = true) {
            icePew(0f, 0.5f, -0.6f, rng, 6500f, 200f, 0.5f); icePew(0.22f, 0.32f, 0.5f, rng, 6000f, 260f, 0.42f); icePew(0.4f, 0.2f, 0f, rng, 5200f, 320f, 0.36f)
            choir(0.35f, hzs(52, 59, 64, 68, 71), 3.8f, 0.6f, rng, 0.3f, 0.35f)
            sparkles(1f, 2.6f, rng, hzs(100, 102, 104, 107, 109), 44, 0.04f)
        }
        else -> null
    }
}

/** PAPERCUT — card, scissors, a thumb piano on the table. C major. */
internal class PapercutVoice(sr: Float) : KitVoice(sr) {
    override val scale = intArrayOf(60, 62, 64, 67, 69, 72, 74, 76, 79, 81, 84)
    override val chord = intArrayOf(48, 55, 64)
    override val wet = 0.14f
    override val wetBig = 0.2f
    override val hourTune = intArrayOf(5, 7, 8, 5, 3, 5)
    override val doneTune = intArrayOf(0, 2, 3, 5, 7, 8)
    override fun small() = rv.set(0.45f, 0.5f, 6500f, 0.004f, 0.7f)
    override fun large() = rv.set(0.8f, 1.2f, 6000f, 0.01f, 0.7f)
    override fun Bus.note(t: Float, m: Int, vel: Float, pan: Float, decay: Float, rng: Rng) = kalimba(t, hz(m), vel, pan, rng, 0.35f + 0.6f * decay)
    override fun Bus.click(t: Float, vel: Float, weight: Float, pan: Float, rng: Rng, variant: Int) {
        // A crease: the card gives, then snaps flat.
        noiseBurst(t, 0.0016f + 0.004f * weight, rng, 1200f - 500f * weight, 9000f, 0.6f * vel, pan, shape = 2.6f)
        modes(t, (760f - 260f * weight) * (1f + 0.05f * rng.bi()), fa(1f, 1.9f), fa(1f, 0.4f), fa(0.022f + 0.02f * weight, 0.012f), 0.34f * vel, pan)
        rustle(t, 0.02f + 0.03f * weight, 0.3f * vel, rng, 500f, pan, pan)
    }
    override fun Bus.sweep(t: Float, dur: Float, up: Boolean, vel: Float, rng: Rng) = rustle(t, dur, 0.75f * vel, rng, 420f, if (up) -0.6f else 0.6f, if (up) 0.6f else -0.6f)
    override fun Bus.bed(t: Float, notes: IntArray, dur: Float, vel: Float, rng: Rng) = pad(t, hzs(*notes), dur * 0.5f, dur * 0.2f, dur * 0.4f, 0.06f * vel, 600f, rng)
    override fun Bus.dust(t: Float, dur: Float, count: Int, vel: Float, rng: Rng) = rustle(t, dur, 0.22f * vel, rng, 60f, -0.8f, 0.8f, 2000f)
    override fun signature(cue: Cue, variant: Int, rng: Rng): CueSample? = when (cue) {
        // A page is cut and folds up into a landscape.
        Cue.THEME_CHANGE -> cue(cue, 4.4f, big = true) {
            snip(0f, 0.7f, -0.4f, rng); snip(0.17f, 0.8f, 0f, rng); snip(0.33f, 0.7f, 0.4f, rng)
            for (k in 0..3) { rustle(0.5f + 0.2f * k, 0.18f, 0.6f, rng, 480f, -0.6f + 0.4f * k, -0.3f + 0.4f * k); click(0.68f + 0.2f * k, 0.8f, 0.5f, -0.45f + 0.3f * k, rng, k) }
            run(0.68f, intArrayOf(0, 3, 5, 7), 0.2f, 0.6f, 1.2f, rng, 0.5f); run(1.55f, intArrayOf(8, 7, 9, 10), 0.10f, 0.45f, 1.2f, rng, 0.3f)
        }
        Cue.ALARM_DELETE -> cue(cue, 1.3f) { snip(0f, 0.8f, 0f, rng); rustle(0.09f, 0.3f, 0.5f, rng, 260f, 0f, 0.4f); note(0.1f, s(2), 0.35f, 0f, 0.3f, rng); note(0.18f, s(0), 0.35f, 0f, 0.4f, rng) }
        else -> null
    }
}

/** HANAMI — a festival night by the water: glass wind bells, strings, a drum across the lake. A minor pentatonic. */
internal class HanamiVoice(sr: Float) : KitVoice(sr) {
    override val scale = intArrayOf(57, 60, 62, 64, 67, 69, 72, 74, 76, 79, 81)
    override val chord = intArrayOf(45, 52, 57, 60)
    override val pace = 0.10f
    override val hourTune = intArrayOf(8, 7, 5, 6, 8)
    override val doneTune = intArrayOf(3, 5, 6, 8, 10)
    override fun small() = rv.set(1.3f, 1.6f, 7500f, 0.02f, 0.73f)
    override fun large() = rv.set(2.1f, 3.8f, 5800f, 0.035f, 0.75f)
    private val high = hzs(93, 96, 98, 100, 103)
    override fun Bus.note(t: Float, m: Int, vel: Float, pan: Float, decay: Float, rng: Rng) { string(t, hz(m + 12), 0.36f * vel, pan, rng, 1.2f * decay + 0.3f, 0.55f, 0.14f); furin(t, hz(m + 24), 0.22f * vel, -pan, rng, 0.6f * decay + 0.15f) }
    override fun Bus.click(t: Float, vel: Float, weight: Float, pan: Float, rng: Rng, variant: Int) {
        block(t, 1250f - 700f * weight, 0.55f * vel, pan, rng, 0.4f + 0.6f * weight)
        furin(t, high[variant % high.size] * 1.5f, 0.10f * vel, pan, rng, 0.12f)
        if (weight > 0.75f) taiko(t, 78f, 0.55f * vel, pan, rng, 0.5f)
    }
    override fun Bus.sweep(t: Float, dur: Float, up: Boolean, vel: Float, rng: Rng) {
        whoosh(t, dur * 1.3f, if (up) 1400f else 3600f, if (up) 4200f else 1200f, 0.7f, 0.35f * vel, -0.5f, 0.5f, rng)
        repeat(7) { furin(t + dur * rng.next(), high[rng.int(high.size)], 0.06f * vel, rng.bi() * 0.8f, rng, 0.35f) }
    }
    override fun Bus.bed(t: Float, notes: IntArray, dur: Float, vel: Float, rng: Rng) {
        flute(t + 0.1f, hz(notes.last() + 12), dur * 0.75f, 0.16f * vel, -0.2f, rng, 0.45f)
        pad(t, hzs(*notes), dur * 0.5f, dur * 0.3f, dur * 0.4f, 0.06f * vel, 480f, rng)
    }
    override fun Bus.dust(t: Float, dur: Float, count: Int, vel: Float, rng: Rng) { repeat(count / 4 + 1) { furin(t + dur * rng.next(), high[rng.int(high.size)], 0.10f * vel, rng.bi() * 0.9f, rng, 0.5f) } }
    override fun signature(cue: Cue, variant: Int, rng: Rng): CueSample? = when (cue) {
        // The drum, and the lanterns light one by one.
        Cue.THEME_CHANGE -> cue(cue, 5.2f, big = true) {
            taiko(0f, 66f, 0.9f, -0.2f, rng, 0.45f); taiko(0.42f, 66f, 0.55f, 0.2f, rng, 0.5f); taiko(0.63f, 66f, 0.75f, 0f, rng, 0.45f)
            for (k in 0..6) furin(0.7f + 0.15f * k, hz(intArrayOf(81, 84, 86, 88, 91, 93, 96)[k]), 0.34f, -0.8f + 0.27f * k, rng, 1.1f)
            flute(1.1f, hz(76), 2.2f, 0.22f, 0.1f, rng, 0.45f); pad(0.3f, hzs(45, 52, 57, 60), 2f, 0.8f, 1.6f, 0.05f, 480f, rng)
        }
        Cue.TIMER_COMPLETE -> cue(cue, 5.5f, big = true) {
            for ((k, at) in fa(0f, 0.24f, 0.36f, 0.6f, 0.84f, 0.96f, 1.2f).withIndex()) taiko(at, if (k % 2 == 0) 72f else 82f, if (k == 6) 0.9f else 0.5f, 0.3f * (k % 3 - 1), rng, 0.35f)
            run(0f, intArrayOf(3, 5, 6, 8, 10), 0.24f, 0.6f, 1.6f, rng, 0.6f); dust(1.2f, 2.4f, 50, 0.6f, rng); flute(1.25f, hz(81), 1.9f, 0.2f, 0f, rng)
        }
        else -> null
    }
}

/** QUICKSILVER — heavy liquid: drops that ring, a steel dish, slow bowed water. D minor. */
internal class QuicksilverVoice(sr: Float) : KitVoice(sr) {
    override val scale = intArrayOf(62, 65, 67, 69, 72, 74, 77, 79, 81, 84, 86)
    override val chord = intArrayOf(38, 50, 57, 60)
    override val pace = 0.09f
    override val wet = 0.3f
    override val wetBig = 0.4f
    override val hourTune = intArrayOf(5, 3, 4, 2, 0)
    override val doneTune = intArrayOf(0, 3, 4, 5, 8)
    override fun small() = rv.set(1.5f, 2.2f, 5200f, 0.02f, 0.75f)
    override fun large() = rv.set(2.4f, 5f, 4400f, 0.04f, 0.76f)
    override fun Bus.note(t: Float, m: Int, vel: Float, pan: Float, decay: Float, rng: Rng) = handpan(t, hz(m), vel, pan, rng, 0.35f + 0.65f * decay)
    override fun Bus.click(t: Float, vel: Float, weight: Float, pan: Float, rng: Rng, variant: Int) = liquid(t, (1500f - 900f * weight) * floatArrayOf(1f, 1.12f, 0.9f, 1.06f, 0.95f, 1.18f, 0.86f, 1.02f)[variant % 8], vel, pan, rng, 0.8f)
    override fun Bus.sweep(t: Float, dur: Float, up: Boolean, vel: Float, rng: Rng) {
        glide(t, if (up) 150f else 420f, if (up) 440f else 120f, dur * 1.2f, 0.4f * vel, -0.4f, 0.4f, harm = 0.3f)
        repeat(5) { liquid(t + dur * rng.next(), rng.range(500f, 1400f), 0.22f * vel, rng.bi() * 0.6f, rng) }
    }
    override fun Bus.bed(t: Float, notes: IntArray, dur: Float, vel: Float, rng: Rng) {
        waterphone(t, hz(notes.last()), dur, 0.5f * vel, 0f, rng); swell(t, hz(notes[0]), dur, 0.16f * vel, harm = 0.5f)
    }
    override fun Bus.dust(t: Float, dur: Float, count: Int, vel: Float, rng: Rng) { repeat(count / 3 + 1) { liquid(t + dur * rng.next(), rng.range(700f, 2200f), 0.16f * vel, rng.bi() * 0.8f, rng) } }
    override fun signature(cue: Cue, variant: Int, rng: Rng): CueSample? = when (cue) {
        // Everything runs together into one drop.
        Cue.THEME_CHANGE -> cue(cue, 5.4f, big = true) {
            for (k in 0..11) { val u = k / 11f; liquid(0.75f * u * u, 1900f - 1300f * u, 0.25f + 0.35f * u, rng.bi() * (0.9f - 0.8f * u), rng) }
            glide(0.1f, 320f, 62f, 0.9f, 0.55f, 0f, 0f, harm = 0.4f, peak = 0.7f)
            liquid(0.92f, 260f, 1f, 0f, rng, 1f); thump(0.92f, 48f, 0.7f, 0f, decay = 0.6f, drop = 1.8f)
            waterphone(0.9f, hz(62), 3.4f, 0.5f, 0f, rng); run(1.15f, intArrayOf(0, 3, 5), 0.16f, 0.5f, 1.8f, rng, 0.5f)
        }
        else -> null
    }
}

/** KINETIC — clay, corks, springs and a marimba. F major. */
internal class KineticVoice(sr: Float) : KitVoice(sr) {
    override val scale = intArrayOf(65, 67, 69, 72, 74, 77, 79, 81, 84, 86, 89)
    override val chord = intArrayOf(41, 53, 60, 69)
    override val pace = 0.075f
    override val wet = 0.15f
    override val wetBig = 0.2f
    override val hourTune = intArrayOf(5, 3, 7, 5, 8)
    override val doneTune = intArrayOf(0, 3, 5, 7, 8, 10)
    override fun small() = rv.set(0.6f, 0.6f, 6000f, 0.006f, 0.7f)
    override fun large() = rv.set(1f, 1.3f, 5400f, 0.012f, 0.72f)
    override fun Bus.note(t: Float, m: Int, vel: Float, pan: Float, decay: Float, rng: Rng) = marimba(t, hz(m), vel, pan, rng, 0.5f + 0.6f * decay)
    override fun Bus.click(t: Float, vel: Float, weight: Float, pan: Float, rng: Rng, variant: Int) {
        pop(t, (860f - 520f * weight) * floatArrayOf(1f, 1.12f, 0.92f, 1.2f, 0.96f, 1.08f, 0.88f, 1.15f)[variant % 8], 0.7f * vel, pan)
        if (weight > 0.3f) block(t + 0.004f, 520f - 200f * weight, 0.4f * vel, pan, rng, 0.8f)
    }
    /** A ball let go: every bounce shorter and softer. */
    private fun Bus.bounce(t: Float, m: Int, vel: Float, pan: Float, first: Float, rng: Rng, keep: Float = 0.72f) {
        var at = t; var gap = first; var v = vel
        while (gap > 0.022f && v > 0.05f) { marimba(at, hz(m), v, pan, rng, 0.7f); pop(at, hz(m) * 0.8f, 0.3f * v, pan); at += gap; gap *= keep; v *= 0.84f }
    }
    override fun Bus.sweep(t: Float, dur: Float, up: Boolean, vel: Float, rng: Rng) = glide(t, if (up) 210f else 640f, if (up) 720f else 170f, dur, 0.34f * vel, -0.4f, 0.4f, harm = 0.4f, peak = 0.4f)
    override fun Bus.bed(t: Float, notes: IntArray, dur: Float, vel: Float, rng: Rng) { for ((k, m) in notes.withIndex()) tone(t, hz(m), dur * 0.5f, 0.08f * vel, -0.4f + 0.27f * k, Shape.TRIANGLE, decay = dur, attack = 0.08f, release = 0.4f) }
    override fun Bus.dust(t: Float, dur: Float, count: Int, vel: Float, rng: Rng) { repeat(count / 4 + 1) { pop(t + dur * rng.next(), rng.range(500f, 1500f), 0.12f * vel, rng.bi() * 0.8f) } }
    override fun signature(cue: Cue, variant: Int, rng: Rng): CueSample? = when (cue) {
        Cue.THEME_CHANGE -> cue(cue, 4.6f, big = true) {
            for ((k, m) in intArrayOf(0, 3, 5, 7).withIndex()) bounce(0.16f * k, s(m), 0.7f, -0.6f + 0.4f * k, 0.40f - 0.03f * k, rng)
            boing(0f, 130f, 0.4f, 0f, 0.9f); bed(1.7f, chord, 2f, 0.7f, rng); run(1.75f, intArrayOf(5, 7, 8, 10), 0.07f, 0.6f, 1f, rng, 0.5f)
        }
        Cue.RESET -> cue(cue, 1.8f) { sweep(0f, 0.32f, false, 0.8f, rng); boing(0.28f, 110f, 0.7f, 0f, 0.6f); click(0.28f, 0.9f, 1f, 0f, rng, variant) }
        Cue.PANEL_OPEN -> cue(cue, 1.3f) { boing(0f, 240f, 0.4f, 0f, 0.35f); note(0.05f, s(3), 0.4f, -0.2f, 0.5f, rng); note(0.12f, s(5), 0.45f, 0.2f, 0.6f, rng) }
        else -> null
    }
}

/** BAUHAUS — circle, triangle, square: three pure tones and strict time. C major. */
internal class BauhausVoice(sr: Float) : KitVoice(sr) {
    override val scale = intArrayOf(60, 62, 64, 67, 69, 72, 74, 76, 79, 81, 84)
    override val chord = intArrayOf(48, 55, 64, 71)
    override val pace = 0.0625f
    override val wet = 0.10f
    override val wetBig = 0.18f
    override val hourTune = intArrayOf(5, 3, 0, 3, 7, 5)
    override val doneTune = intArrayOf(0, 3, 5, 7, 8, 10)
    private var turn = 0
    override fun small() = rv.set(0.5f, 0.5f, 7000f, 0.004f, 0.7f)
    override fun large() = rv.set(1.1f, 1.4f, 6500f, 0.012f, 0.72f)
    private fun shape(k: Int) = Shape.entries[k % 3]
    private fun Bus.voice(t: Float, m: Int, vel: Float, pan: Float, dur: Float, sh: Shape) =
        tone(t, hz(m), dur, vel * (when (sh) { Shape.CIRCLE -> 0.62f; Shape.TRIANGLE -> 0.6f; Shape.SQUARE -> 0.26f }), pan, sh, decay = dur * 2.6f)
    override fun Bus.note(t: Float, m: Int, vel: Float, pan: Float, decay: Float, rng: Rng) = voice(t, m, vel, pan, 0.10f + 0.5f * decay, shape(turn++))
    override fun Bus.click(t: Float, vel: Float, weight: Float, pan: Float, rng: Rng, variant: Int) {
        tone(t, (1960f - 1300f * weight) * floatArrayOf(1f, 1.122f, 0.891f, 1.26f, 1f, 1.122f, 0.891f, 1.26f)[variant % 8], 0.012f + 0.022f * weight, 0.5f * vel, pan, if (weight > 0.5f) Shape.TRIANGLE else Shape.CIRCLE, attack = 0.0008f, release = 0.006f)
        noiseBurst(t, 0.0006f, rng, 3000f, 12000f, 0.16f * vel, pan)
    }
    /** Not a slide but steps: a scale played too fast to count. */
    override fun Bus.sweep(t: Float, dur: Float, up: Boolean, vel: Float, rng: Rng) { for (k in 0..7) voice(t + dur * k / 8f, scale[if (up) k + 2 else 9 - k], 0.32f * vel, -0.6f + 0.17f * k, dur / 9f, Shape.TRIANGLE) }
    override fun Bus.bed(t: Float, notes: IntArray, dur: Float, vel: Float, rng: Rng) { for ((k, m) in notes.withIndex()) tone(t, hz(m) * (1f + 0.0012f * (k - 1)), dur * 0.7f, 0.12f * vel, -0.5f + 0.33f * k, if (k == 0) Shape.TRIANGLE else Shape.CIRCLE, attack = 0.12f, release = dur * 0.3f) }
    override fun Bus.dust(t: Float, dur: Float, count: Int, vel: Float, rng: Rng) { val q = 0.0625f; repeat(count / 4 + 1) { voice(t + (rng.next() * dur / q).toInt() * q, scale[5 + rng.int(6)] + 12, 0.14f * vel, rng.bi() * 0.8f, 0.03f, shape(rng.int(3))) } }
    override fun signature(cue: Cue, variant: Int, rng: Rng): CueSample? = when (cue) {
        // The circle, the triangle, the square; then all three.
        Cue.THEME_CHANGE -> cue(cue, 4.2f, big = true) {
            for (k in 0..2) { voice(0.25f * k, s(intArrayOf(0, 3, 5)[k]), 0.8f, -0.6f + 0.6f * k, 0.18f, shape(k)); thump(0.25f * k, 60f, 0.5f, 0f, decay = 0.12f, drop = 1.5f) }
            for (k in 0..2) voice(0.75f, s(intArrayOf(0, 3, 7)[k]), 0.7f, -0.6f + 0.6f * k, 1.4f, shape(k))
            sweep(0.75f, 0.5f, true, 0.7f, rng); bed(0.75f, chord, 2.4f, 0.7f, rng); thump(0.75f, 52f, 0.7f, 0f, decay = 0.3f, drop = 1.8f)
        }
        else -> null
    }
}

/** ROSACE — stone and coloured light: tower bells, pipes, a latch on an oak door. G major. */
internal class RosaceVoice(sr: Float) : KitVoice(sr) {
    override val scale = intArrayOf(67, 69, 71, 74, 76, 79, 81, 83, 86, 88, 91)
    override val chord = intArrayOf(43, 50, 59, 62, 67)
    override val pace = 0.11f
    override val wet = 0.34f
    override val wetBig = 0.5f
    override val hourTune = intArrayOf(7, 5, 6, 3)
    override val minuteTune = intArrayOf(5, 3)
    override val doneTune = intArrayOf(0, 2, 3, 5, 7)
    override fun small() = rv.set(2.1f, 2.6f, 5200f, 0.035f, 0.75f)
    override fun large() = rv.set(2.6f, 7.5f, 4600f, 0.06f, 0.77f)
    override fun Bus.note(t: Float, m: Int, vel: Float, pan: Float, decay: Float, rng: Rng) = bell(t, hz(m), 0.8f * vel, pan, rng, 0.25f + 0.45f * decay, 0.8f)
    override fun Bus.click(t: Float, vel: Float, weight: Float, pan: Float, rng: Rng, variant: Int) {
        if (weight > 0.3f) latch(t, vel, pan, rng, weight)
        else { glass(t, 3400f * floatArrayOf(1f, 1.12f, 0.89f, 1.26f, 1.06f, 0.94f, 1.19f, 1f)[variant % 8], 0.35f * vel, pan, 0.10f, 0.0004f, 1f); noiseBurst(t, 0.0007f, rng, 2500f, 13000f, 0.3f * vel, pan) }
    }
    override fun Bus.sweep(t: Float, dur: Float, up: Boolean, vel: Float, rng: Rng) {
        whoosh(t, dur * 1.6f, if (up) 350f else 1300f, if (up) 1500f else 300f, 0.7f, 0.6f * vel, -0.5f, 0.5f, rng)
        for (k in 0..4) glass(t + dur * k / 5f, hz(scale[if (up) 3 + k else 8 - k] + 12), 0.12f * vel, -0.6f + 0.3f * k, 0.6f)
    }
    override fun Bus.bed(t: Float, notes: IntArray, dur: Float, vel: Float, rng: Rng) = organ(t, hzs(*notes), dur * 0.75f, 0.42f * vel, rng, 0.12f, dur * 0.25f, 0.8f)
    override fun Bus.dust(t: Float, dur: Float, count: Int, vel: Float, rng: Rng) { repeat(count / 3 + 1) { glass(t + dur * rng.next(), hz(scale[rng.int(scale.size)] + 12), 0.07f * vel, rng.bi() * 0.9f, 0.8f) } }
    override fun signature(cue: Cue, variant: Int, rng: Rng): CueSample? = when (cue) {
        // The doors open, the organ is already playing, the tower joins in.
        Cue.THEME_CHANGE -> cue(cue, 6f, big = true) {
            latch(0f, 0.7f, 0f, rng, 1f); footstep(0.28f, 0.4f, -0.1f, rng); footstep(0.62f, 0.4f, 0.1f, rng)
            organ(0.3f, hzs(43, 50, 59, 62, 67, 71), 2.8f, 0.4f, rng, 0.25f, 0.9f)
            run(1f, intArrayOf(7, 5, 6, 3, 5), 0.2f, 0.5f, 1.4f, rng, 0.6f); dust(0.6f, 2.4f, 24, 0.7f, rng)
        }
        Cue.HOUR_CHIME -> cue(cue, 9f, big = true) {
            run(0f, hourTune, 0.52f, 0.6f, 1.8f, rng, 0.4f)
            bell(2.4f, hz(55), 0.9f, 0f, rng, 1.2f, 0.7f)
            organ(2.4f, hzs(43, 50, 55, 59, 62), 2.6f, 0.2f, rng, 0.4f, 1.2f, 0.5f)
        }
        else -> null
    }
}
