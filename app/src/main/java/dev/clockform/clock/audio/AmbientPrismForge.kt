package dev.clockform.clock.audio

import kotlin.math.min

// ---------------------------------------------------------------- PRISM

/** Airy sunlit room: faint crystal tinkles (singles and little clusters), and far below them soft air, breeze swishes and a warm glow. */
internal class PrismAmbient(sr: Float) : AmbientScene(sr) {
    private val noise = Noise(rng.nextLong())
    private val airHp = OnePole().apply { set(1500f, sr) }
    private val airLp = OnePole().apply { set(5000f, sr) }
    private val swish = Svf()
    private val breeze = Drift(rng, 0.25f, 1f, 3f, 9f)
    private val swishF = Drift(rng, 1800f, 5200f, 4f, 11f)
    private val glow = Drift(rng, 0f, 1f, 10f, 25f)
    private val rv = Reverb(sr, 2f).apply { set(1.5f, 3f, 9000f, 0.02f, 0.72f) }

    private val tinkle = Array(8) { RotVoice() }
    private var tinkleNext = 0
    private var singleIn = sec(rng.range(1f, 4f))
    private var clusterIn = sec(rng.range(8f, 20f))
    private var clusterLeft = 0
    private var clusterNoteIn = 0
    private val scale = intArrayOf(83, 85, 87, 90, 92, 95, 97, 99, 102, 104)

    private var g1 = 0f; private var g2 = 0f; private var g3 = 0f
    private val i1 = midiHz(71f) / sr
    private val i2 = midiHz(78f) * 1.0008f / sr
    private val i3 = midiHz(71f) * 1.0012f / sr

    private fun tink(amp: Float) {
        val v = tinkle[tinkleNext]; tinkleNext = (tinkleNext + 1) % tinkle.size
        v.trigger(min(midiHz(scale[rng.int(scale.size)].toFloat()), 7000f), rng.range(1.2f, 2.6f), amp, rng.bi() * 0.9f, sr)
    }

    override fun render(l: FloatArray, r: FloatArray, n: Int, wallMs: Long) {
        val dt = n / sr
        val b = breeze.step(dt)
        swish.set(swishF.step(dt), 0.8f, sr)
        val gl = glow.step(dt)

        singleIn -= n
        if (singleIn <= 0) { tink(rng.range(0.05f, 0.12f)); singleIn = sec(rng.range(2f, 7f)) }
        clusterIn -= n
        if (clusterIn <= 0 && clusterLeft == 0) { clusterLeft = 3 + rng.int(4); clusterNoteIn = 0; clusterIn = sec(rng.range(15f, 40f)) }
        if (clusterLeft > 0) {
            clusterNoteIn -= n
            if (clusterNoteIn <= 0) { tink(rng.range(0.05f, 0.1f)); clusterLeft--; clusterNoteIn = sec(rng.range(0.06f, 0.14f)) }
        }

        for (i in 0 until n) {
            val pn = noise.pink()
            // Hiss is where a phone and the ear are loudest: a little is plenty, more of it buries the crystal.
            val air = airLp.lp(airHp.hp(pn)) * 0.06f * b
            swish.process(pn)
            val sw = swish.bp * 0.05f * b * b
            g1 += i1; if (g1 >= 1f) g1 -= 1f
            g2 += i2; if (g2 >= 1f) g2 -= 1f
            g3 += i3; if (g3 >= 1f) g3 -= 1f
            val glowY = (Sine.at01(g1) * 0.6f + Sine.at01(g2) * 0.4f + Sine.at01(g3) * 0.5f) * 0.03f * gl
            var tl = 0f; var tr = 0f
            for (v in tinkle) if (v.active) { val y = v.next(); tl += y * v.gl; tr += y * v.gr }
            l[i] = air + sw * 0.7f + glowY + tl * 0.5f
            r[i] = air + sw * 1.1f + glowY + tr * 0.5f
            sendL[i] = tl + air * 0.2f + glowY
            sendR[i] = tr + air * 0.2f + glowY
        }
        rv.process(sendL, sendR, l, r, n, 0.55f)
    }
}

// ---------------------------------------------------------------- FORGE

/** Crackling fire and low roar, bellows breathing in spells, a smith's hammer somewhere across the yard. */
internal class ForgeAmbient(sr: Float) : AmbientScene(sr) {
    private val noise = Noise(rng.nextLong())
    private val roarLp = OnePole().apply { set(280f, sr) }
    private val roarLp2 = OnePole().apply { set(280f, sr) }
    private val flame = Svf().apply { set(600f, 0.5f, sr) }
    private val flicker = Drift(rng, 0.55f, 1f, 0.15f, 0.6f)
    private val popRate = Drift(rng, 5f, 24f, 4f, 12f)
    private val rv = Reverb(sr, 2f).apply { set(1.4f, 2f, 3000f, 0.015f, 0.72f) }

    private val pops = Array(8) { Reson() }
    private val popBurst = IntArray(8)
    private val popAmp = FloatArray(8)
    private val popL = FloatArray(8)
    private val popR = FloatArray(8)
    private var popNext = 0

    private val bellows = Svf()
    private var bellowsOn = false
    private var bellowsLeft = sec(rng.range(10f, 30f))
    private var breathPh = 0f
    private val breathInc = 1f / (4.6f * sr)

    private val hammer = Array(4) { Reson() }
    private val hammerLp = OnePole().apply { set(3000f, sr) }
    private var hammerExc = 0f
    private val hammerK = t60Coef(0.0015f, sr)
    private var setIn = sec(rng.range(5f, 14f))
    private var strikesLeft = 0
    private var strikeIn = 0
    private var hammerPan = 0f

    override fun render(l: FloatArray, r: FloatArray, n: Int, wallMs: Long) {
        val dt = n / sr
        val fl = flicker.step(dt)

        // Crackle pops (Poisson, possibly several per block).
        var expected = popRate.step(dt) * dt
        while (expected > 0f) {
            if (rng.next() < min(expected, 1f)) {
                val k = popNext; popNext = (popNext + 1) % pops.size
                val big = rng.chance(0.15f)
                pops[k].set(if (big) rng.range(300f, 700f) else rng.range(700f, 4000f), if (big) 0.02f else rng.range(0.003f, 0.012f), sr)
                popBurst[k] = sec(rng.range(0.0003f, 0.001f)) + 1
                popAmp[k] = rng.range(0.2f, 0.7f) * (if (big) 1.3f else 1f)
                val p = rng.bi() * 0.8f
                popL[k] = panL(p); popR[k] = panR(p)
            }
            expected -= 1f
        }

        // Bellows: spells of breathing, then rest.
        bellowsLeft -= n
        if (bellowsLeft <= 0) {
            bellowsOn = !bellowsOn
            bellowsLeft = if (bellowsOn) sec(rng.range(14f, 35f)) else sec(rng.range(25f, 70f))
        }
        val inhale = breathPh < 0.4f
        val u = if (inhale) breathPh / 0.4f else if (breathPh < 0.8f) (breathPh - 0.4f) / 0.4f else 1f
        bellows.set(if (inhale) 250f + 450f * u else 700f - 450f * u, 0.6f, sr)

        // Distant hammer sets.
        setIn -= n
        if (setIn <= 0 && strikesLeft == 0) {
            strikesLeft = 2 + rng.int(3); strikeIn = 0
            hammerPan = rng.bi() * 0.7f
            val f0 = rng.range(800f, 1200f)
            hammer[0].set(f0, 1.2f, sr); hammer[1].set(f0 * 1.51f, 0.9f, sr)
            hammer[2].set(f0 * 2.31f, 0.6f, sr); hammer[3].set(f0 * 2.98f, 0.4f, sr)
            setIn = sec(rng.range(7f, 18f))
        }
        if (strikesLeft > 0) {
            strikeIn -= n
            if (strikeIn <= 0) { hammerExc += rng.range(0.5f, 1f); strikesLeft--; strikeIn = sec(rng.range(0.55f, 0.7f)) }
        }
        val hl = panL(hammerPan); val hr = panR(hammerPan)

        for (i in 0 until n) {
            var breath = 0f
            if (bellowsOn || breathPh > 0f) {
                breathPh += breathInc
                if (breathPh >= 1f) breathPh = if (bellowsOn) breathPh - 1f else 0f
            }
            if (breathPh > 0f && breathPh < 0.8f) {
                val w = if (breathPh < 0.4f) breathPh / 0.4f else (breathPh - 0.4f) / 0.4f
                val e = kotlin.math.sin(PI_F * w)
                breath = e * e
            }
            val exhale = if (breathPh >= 0.4f && breathPh < 0.8f) breath else 0f

            val pn = noise.pink()
            val roar = roarLp2.lp(roarLp.lp(noise.brown())) * 0.28f * fl * (1f + 0.6f * exhale)
            flame.process(pn)
            val fire = flame.bp * 0.05f * fl * (1f + exhale)
            bellows.process(pn)
            val bw = bellows.bp * 0.09f * breath

            var pl = 0f; var pr = 0f
            for (k in pops.indices) {
                var x = 0f
                if (popBurst[k] > 0) { x = noise.white() * popAmp[k]; popBurst[k]-- }
                val y = pops[k].process(x)
                pl += y * popL[k]; pr += y * popR[k]
            }
            pl *= 0.12f; pr *= 0.12f

            val hx = noise.white() * hammerExc
            hammerExc *= hammerK
            val hm = hammerLp.lp(hammer[0].process(hx) + hammer[1].process(hx) * 0.7f + hammer[2].process(hx) * 0.5f + hammer[3].process(hx) * 0.3f) * 0.03f

            l[i] = roar + fire + bw + pl + hm * hl * 0.4f
            r[i] = roar + fire + bw * 0.85f + pr + hm * hr * 0.4f
            sendL[i] = pl * 0.4f + fire * 0.5f + bw * 0.3f + hm * hl
            sendR[i] = pr * 0.4f + fire * 0.5f + bw * 0.3f + hm * hr
        }
        rv.process(sendL, sendR, l, r, n, 0.5f)
    }
}
