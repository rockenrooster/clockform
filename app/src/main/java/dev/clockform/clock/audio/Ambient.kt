package dev.clockform.clock.audio

import dev.clockform.clock.core.StyleId
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Real-time ambient soundscapes. Scenes are generated block by block on the mixer thread with no allocation:
 * evolving and non-repeating (every event is drawn from smooth random processes), a few % of one core at most.
 *
 * Control (any thread): [setStyle], [targetGain], [clockTickOn]. Audio thread: [render].
 */
internal class AmbientEngine(private val sr: Float) {
    /** The scenes made lately: their reverbs are not small, so only a few are kept. */
    private val scenes = LinkedHashMap<StyleId, AmbientScene>()
    @Volatile private var requested: AmbientScene? = null
    /** master × ambient volume, 0 when off or the app is not visible. Smoothed on the audio thread. */
    @Volatile var targetGain = 0f
    @Volatile var clockTickOn = false

    private var a: AmbientScene? = null
    private var b: AmbientScene? = null
    private var ga = 0f
    private var gb = 0f
    private var master = 0f
    private val chunk = 256
    private val tl = FloatArray(chunk)
    private val tr = FloatArray(chunk)
    private val xfStep = 1f / (2.5f * sr)
    private val masterStep = 1f / (1.2f * sr)

    /** Creates the scene off the audio thread (it allocates delay lines) and requests a cross-fade to it. */
    @Synchronized fun setStyle(style: StyleId) {
        val s = scenes.remove(style) ?: create(style).also { it.trim = level(style) }
        scenes[style] = s
        if (scenes.size > 3) scenes.remove(scenes.keys.first())
        requested = s
    }

    /** So that no world is much louder than the next, as heard from a phone's speaker (measured over many runs: AudioTest with CF_SEEDS). */
    private fun level(style: StyleId): Float = when (style) {
        StyleId.BOREALIS -> 0.65f
        StyleId.FORGE -> 0.72f
        StyleId.ORRERY, StyleId.ROSACE -> 0.85f
        StyleId.NEON_RAIN -> 0.80f
        StyleId.DEPARTURES -> 1.15f
        StyleId.PAPERCUT, StyleId.SUMI -> 1.25f // no more: single knocks and birds would startle
        else -> 1f
    }

    private fun create(style: StyleId): AmbientScene = when (style) {
        StyleId.ORRERY -> OrreryAmbient(sr)
        StyleId.NEBULA -> NebulaAmbient(sr)
        StyleId.ABYSS -> AbyssAmbient(sr)
        StyleId.NEON_RAIN -> NeonRainAmbient(sr)
        StyleId.PRISM -> PrismAmbient(sr)
        StyleId.FORGE -> ForgeAmbient(sr)
        StyleId.DEPARTURES -> DeparturesAmbient(sr)
        StyleId.CATHODE -> CathodeAmbient(sr)
        StyleId.SUMI -> SumiAmbient(sr)
        StyleId.BOREALIS -> BorealisAmbient(sr)
        StyleId.PAPERCUT -> PapercutAmbient(sr)
        StyleId.HANAMI -> HanamiAmbient(sr)
        StyleId.QUICKSILVER -> QuicksilverAmbient(sr)
        StyleId.KINETIC -> KineticAmbient(sr)
        StyleId.BAUHAUS -> BauhausAmbient(sr)
        StyleId.ROSACE -> RosaceAmbient(sr)
    }

    val playing: Boolean get() = requested != null

    /** True while anything is (or should become) audible. */
    fun wantsAudio(): Boolean = targetGain > 1e-4f || master > 1e-4f

    /** Adds the ambience into l/r. [wallMs] = wall-clock time at which the first frame will be heard. */
    fun render(l: FloatArray, r: FloatArray, n: Int, wallMs: Long) {
        val req = requested
        if (req != null && req !== a) {
            if (req === b) { val s = a; a = b; b = s; val g = ga; ga = gb; gb = g }
            else if (a == null) { a = req; ga = 0f }
            else if (gb <= ga || b == null) { b = a; gb = ga; a = req; ga = 0f }
            else { a = req; ga = 0f }
        }
        val tgt = targetGain
        if (tgt <= 1e-4f && master <= 1e-4f) { master = 0f; return }
        var off = 0
        while (off < n) {
            val m = min(chunk, n - off)
            val m0 = master
            master = if (tgt > master) min(tgt, master + masterStep * m) else max(tgt, master - masterStep * m)
            val curA = a
            if (curA != null) {
                val g0 = ga
                ga = min(1f, ga + xfStep * m)
                addScene(curA, l, r, off, m, wallMs + (off * 1000f / sr).toLong(), g0 * m0, ga * master)
            }
            val curB = b
            if (curB != null && gb > 0f) {
                val g0 = gb
                gb = max(0f, gb - xfStep * m)
                addScene(curB, l, r, off, m, wallMs + (off * 1000f / sr).toLong(), g0 * m0, gb * master)
                if (gb <= 0f) b = null
            }
            off += m
        }
    }

    private fun addScene(s: AmbientScene, l: FloatArray, r: FloatArray, off: Int, m: Int, wallMs: Long, g0: Float, g1: Float) {
        s.clockTickOn = clockTickOn
        s.render(tl, tr, m, wallMs)
        val d = (g1 - g0) / m
        var g = g0
        for (i in 0 until m) {
            g += d
            // A thunderclap may be loud, but it must not push everything else down.
            l[off + i] += kneeClip(tl[i] * s.trim) * g
            r[off + i] += kneeClip(tr[i] * s.trim) * g
        }
    }
}

/** Smooth random walk between random targets (smoothstep interpolation), advanced at control rate. */
internal class Drift(private val rng: Rng, private val lo: Float, private val hi: Float, private val minSec: Float, private val maxSec: Float) {
    private var a = rng.range(lo, hi)
    private var b = rng.range(lo, hi)
    private var t = 0f
    private var dur = rng.range(minSec, maxSec)
    var value = a; private set

    fun step(dt: Float): Float {
        t += dt
        if (t >= dur) {
            t -= dur
            a = b; b = rng.range(lo, hi); dur = rng.range(minSec, maxSec)
            if (t > dur) t = 0f
        }
        val u = t / dur
        value = a + (b - a) * u * u * (3f - 2f * u)
        return value
    }
}

/** A scene OVERWRITES l/r[0 until n] (n <= 256). */
internal abstract class AmbientScene(protected val sr: Float) {
    /** Evens out the worlds' loudness (AmbientEngine.level). */
    var trim = 1f
    protected val rng = Rng()
    @Volatile var clockTickOn = false
    protected val sendL = FloatArray(256)
    protected val sendR = FloatArray(256)
    abstract fun render(l: FloatArray, r: FloatArray, n: Int, wallMs: Long)
    protected fun sec(s: Float): Int = (s * sr).toInt()
}

/** Decaying sine (rotator) voice used for distant pings and sparkles; allocation-free retrigger. */
internal class RotVoice {
    private var re = 0f; private var im = 0f; private var c = 1f; private var s = 0f
    var gl = 0f; var gr = 0f
    var active = false; private set
    private var left = 0

    fun trigger(f: Float, t60: Float, amp: Float, pan: Float, sr: Float) {
        val r = t60Coef(t60, sr); val w = TWO_PI * min(f, sr * 0.45f) / sr
        c = r * kotlin.math.cos(w); s = r * kotlin.math.sin(w)
        re = amp; im = 0f
        gl = panL(pan); gr = panR(pan)
        left = (t60 * sr).toInt(); active = true
    }

    fun next(): Float {
        if (!active) return 0f
        val y = im
        val nr = re * c - im * s
        im = re * s + im * c
        re = nr
        if (--left <= 0) active = false
        return y
    }
}

// ---------------------------------------------------------------- ORRERY

/** Warm room tone, a quiet mantel-clock movement locked to the wall clock, distant music-box phrases. */
internal class OrreryAmbient(sr: Float) : AmbientScene(sr) {
    private val noise = Noise(rng.nextLong())
    private val tone1 = OnePole().apply { set(320f, sr) }
    private val tone2 = OnePole().apply { set(320f, sr) }
    private val air = Svf().apply { set(3200f, 0.6f, sr) }
    private val toneDrift = Drift(rng, 0.55f, 1f, 4f, 12f)
    private val rv = Reverb(sr, 1.3f).apply { set(0.6f, 1.1f, 4500f, 0.01f, 0.7f) }

    private val tick = Array(4) { Reson() }
    private val tickF = floatArrayOf(3150f, 4870f, 7120f, 640f)
    private val tickT = floatArrayOf(0.05f, 0.035f, 0.025f, 0.03f)
    private val tickG = floatArrayOf(0.35f, 0.25f, 0.16f, 0.5f)
    private val evAt = IntArray(8)
    private val evAmp = FloatArray(8)
    private var evCount = 0
    private var exc = 0f
    private val excK = t60Coef(0.0015f, sr)
    private var lastBeat = Long.MIN_VALUE

    private val tineF = Array(4) { Reson() }
    private val tineH = Array(4) { Reson() }
    private val tinePan = FloatArray(4)
    private val tineImp = FloatArray(4)
    private var tineNext = 0
    private val scale = intArrayOf(76, 78, 80, 83, 85, 88, 90, 92)
    private var phraseIn = sec(rng.range(8f, 20f))
    private var notesLeft = 0
    private var noteIn = 0

    private fun schedule(offset: Int, amp: Float) {
        if (evCount < evAt.size) { evAt[evCount] = offset; evAmp[evCount] = amp; evCount++ }
    }

    override fun render(l: FloatArray, r: FloatArray, n: Int, wallMs: Long) {
        val dt = n / sr
        val tg = toneDrift.step(dt)

        // Beats every 500 ms locked to wall-clock half seconds; the full second is skipped when the UI ticks.
        val msPerSample = 1000f / sr
        val boundary = (wallMs / 500L + 1L) * 500L
        val offset = ((boundary - wallMs) / msPerSample).toInt()
        val beat = boundary / 500L
        if (offset < n && beat != lastBeat) {
            lastBeat = beat
            val onSecond = beat % 2L == 0L
            if (!(onSecond && clockTickOn)) {
                val p = if (onSecond) 1f else 0.9f
                val v = 1f + 0.015f * rng.bi()
                for (k in 0 until 4) tick[k].set(tickF[k] * p * v, tickT[k], sr)
                val lvl = rng.range(0.85f, 1f)
                schedule(offset, 0.3f * lvl)
                schedule(offset + sec(0.0045f + 0.001f * rng.next()), 1f * lvl)
                schedule(offset + sec(0.011f + 0.002f * rng.next()), 0.25f * lvl)
            }
        }

        // Distant music-box phrases.
        phraseIn -= n
        if (phraseIn <= 0 && notesLeft == 0) {
            notesLeft = 1 + rng.int(4)
            noteIn = 0
            phraseIn = sec(rng.range(14f, 42f))
        }
        if (notesLeft > 0) {
            noteIn -= n
            if (noteIn <= 0) {
                val k = tineNext; tineNext = (tineNext + 1) % 4
                val f = midiHz(scale[rng.int(scale.size)].toFloat())
                tineF[k].set(f, 2.2f, sr); tineH[k].set(f * 6.27f, 0.2f, sr)
                tinePan[k] = rng.bi() * 0.7f
                tineImp[k] = rng.range(0.5f, 1f)
                notesLeft--
                noteIn = sec(rng.range(0.28f, 0.6f))
            }
        }

        for (i in 0 until n) {
            // Room tone.
            val pn = noise.pink()
            val warm = tone2.lp(tone1.lp(pn)) * 0.5f * tg
            air.process(pn)
            val hiss = air.bp * 0.006f

            // Escapement events.
            var e = 0
            while (e < evCount) {
                if (--evAt[e] < 0) {
                    exc += evAmp[e]
                    evCount--
                    evAt[e] = evAt[evCount]; evAmp[e] = evAmp[evCount]
                } else e++
            }
            val x = noise.white() * exc
            exc *= excK
            var tk = 0f
            for (k in 0 until 4) tk += tick[k].process(x) * tickG[k]
            tk *= 0.14f

            // Tines.
            var tl = 0f; var tr = 0f
            for (k in 0 until 4) {
                val imp = tineImp[k]; tineImp[k] = 0f
                val y = (tineF[k].process(imp) + 0.2f * tineH[k].process(imp)) * 0.02f
                tl += y * panL(tinePan[k]); tr += y * panR(tinePan[k])
            }

            l[i] = warm + hiss + tk * 0.8f + tl
            r[i] = warm + hiss + tk * 0.8f + tr
            sendL[i] = tk + tl * 1.3f
            sendR[i] = tk + tr * 1.3f
        }
        rv.process(sendL, sendR, l, r, n, 0.45f)
    }
}

// ---------------------------------------------------------------- NEBULA

/** Slowly breathing Lydian drones (voices fade in/out and re-pitch independently), a sub swell, star-dust pings. */
internal class NebulaAmbient(sr: Float) : AmbientScene(sr) {
    private class Drone {
        val ph = FloatArray(8)
        val inc = FloatArray(8)
        val amp = FloatArray(8)
        var env = 0f
        var envInc = 0f
        var stage = 3 // 0 in, 1 hold, 2 out, 3 wait
        var left = 0
        var gl = 0.7f
        var gr = 0.7f
    }

    private val pool = intArrayOf(38, 45, 50, 52, 54, 57, 61, 64, 66, 68, 69, 73)
    private val drones = Array(5) { Drone() }
    private val lpL = Svf()
    private val lpR = Svf()
    private val cut = Drift(rng, 450f, 2200f, 8f, 22f)
    private val rv = Reverb(sr, 2.6f).apply { set(2.4f, 9f, 5000f, 0.04f, 0.75f) }
    private val dust = Array(6) { RotVoice() }
    private var dustNext = 0
    private var dustIn = sec(2f)
    private var subPh = 0f
    private val subInc = midiHz(26f) / sr
    private val subLvl = Drift(rng, 0f, 1f, 12f, 30f)

    init {
        for ((k, d) in drones.withIndex()) { d.stage = 3; d.left = sec(0.5f + 3f * k) }
    }

    private fun retune(d: Drone, index: Int) {
        val m = if (index == 0) (if (rng.chance(0.6f)) 38 else 45) else pool[2 + rng.int(pool.size - 2)]
        val f = midiHz(m.toFloat())
        for (p in 0 until 4) for (s in 0 until 2) {
            val j = p * 2 + s
            val cents = if (s == 0) -4f else 4f
            d.inc[j] = f * (p + 1) * 2f.pow(cents / 1200f) / sr
            d.amp[j] = 0.5f / (p + 1f).pow(1.5f)
            d.ph[j] = rng.next()
        }
        val pan = rng.bi() * 0.7f
        d.gl = panL(pan); d.gr = panR(pan)
    }

    override fun render(l: FloatArray, r: FloatArray, n: Int, wallMs: Long) {
        val dt = n / sr
        val c = cut.step(dt)
        lpL.set(c, 0.6f, sr); lpR.set(c * 1.04f, 0.6f, sr)
        val sub = subLvl.step(dt)

        for ((k, d) in drones.withIndex()) {
            d.left -= n
            if (d.left <= 0) when (d.stage) {
                3 -> { retune(d, k); d.stage = 0; d.left = sec(rng.range(8f, 15f)); d.envInc = (1f - d.env) / d.left }
                0 -> { d.stage = 1; d.left = sec(rng.range(10f, 25f)); d.envInc = 0f }
                1 -> { d.stage = 2; d.left = sec(rng.range(8f, 15f)); d.envInc = -d.env / d.left }
                2 -> { d.stage = 3; d.env = 0f; d.envInc = 0f; d.left = sec(rng.range(1f, 6f)) }
            }
        }

        dustIn -= n
        if (dustIn <= 0) {
            val v = dust[dustNext]; dustNext = (dustNext + 1) % dust.size
            v.trigger(midiHz((pool[rng.int(pool.size)] + 36).toFloat()).coerceAtMost(6000f), rng.range(1.2f, 2.8f), rng.range(0.015f, 0.04f), rng.bi() * 0.9f, sr)
            dustIn = sec(rng.range(1.5f, 6.5f))
        }

        for (i in 0 until n) {
            var sl = 0f; var sr2 = 0f
            for (d in drones) {
                if (d.stage == 3) continue
                d.env = (d.env + d.envInc).coerceIn(0f, 1f)
                val e = d.env * d.env
                var y = 0f
                for (j in 0 until 8) {
                    var p = d.ph[j] + d.inc[j]
                    if (p >= 1f) p -= 1f
                    d.ph[j] = p
                    y += Sine.at01(p) * d.amp[j]
                }
                y *= e * 0.14f
                sl += y * d.gl; sr2 += y * d.gr
            }
            subPh += subInc; if (subPh >= 1f) subPh -= 1f
            val p2 = subPh * 2f
            val sb = (Sine.at01(subPh) + 0.5f * Sine.at01(p2 - p2.toInt())) * sub * sub * 0.06f
            val fl = lpL.process(sl) + sb
            val fr = lpR.process(sr2) + sb
            var dl = 0f; var dr = 0f
            for (v in dust) if (v.active) { val y = v.next(); dl += y * v.gl; dr += y * v.gr }
            l[i] = fl + dl * 0.4f
            r[i] = fr + dr * 0.4f
            sendL[i] = fl * 0.7f + dl
            sendR[i] = fr * 0.7f + dr
        }
        rv.process(sendL, sendR, l, r, n, 0.65f)
    }
}

// ---------------------------------------------------------------- ABYSS

/** Deep water rumble and surge, bubble streams (with occasional bursts), distant whale calls and sonar. */
internal class AbyssAmbient(sr: Float) : AmbientScene(sr) {
    private val noise = Noise(rng.nextLong())
    private val rumbleLp = OnePole().apply { set(160f, sr) }
    private val rumbleLp2 = OnePole().apply { set(160f, sr) }
    private val rumbleHp = OnePole().apply { set(36f, sr) } // what lies below is not heard, only costs headroom
    private val water = Svf().apply { set(380f, 0.7f, sr) }
    private val surge = Drift(rng, 0.35f, 1f, 5f, 14f)
    private val waterLvl = Drift(rng, 0.3f, 1f, 8f, 20f)
    private val rate = Drift(rng, 0.2f, 1.8f, 6f, 18f)
    private val rv = Reverb(sr, 2.2f).apply { set(1.8f, 4.5f, 1400f, 0.03f, 0.75f) }

    private val bPh = FloatArray(8); private val bInc = FloatArray(8); private val bRise = FloatArray(8)
    private val bAmp = FloatArray(8); private val bK = FloatArray(8); private val bL = FloatArray(8); private val bR = FloatArray(8)
    private var bNext = 0
    private var burstLeft = 0
    private var burstIn = 0

    private var whaleOn = false
    private var whaleJ = 0
    private var whaleLen = 1
    private var whaleF0 = 200f
    private var whaleRatio = 1.3f
    private var whalePh = 0f
    private var whaleVib = 0f
    private var whaleGl = 0.7f
    private var whaleGr = 0.7f
    private var whaleAmp = 0.1f
    private val whaleLp = Biquad().lowpass(900f, 0.8f, sr)
    private var whaleIn = sec(rng.range(10f, 30f))

    private val ping = RotVoice()
    private var pingIn = sec(rng.range(30f, 70f))

    private fun spawnBubble(vel: Float) {
        val k = bNext; bNext = (bNext + 1) % 8
        val f0 = rng.range(350f, 1500f)
        val d = 0.13f * f0 + 0.0072f * f0.pow(1.5f)
        bPh[k] = 0f
        bInc[k] = f0 / sr
        bRise[k] = f0 * rng.range(0.06f, 0.18f) * d / (sr * sr)
        bAmp[k] = vel
        bK[k] = exp(-d / sr)
        val p = rng.bi() * 0.8f
        bL[k] = panL(p); bR[k] = panR(p)
    }

    override fun render(l: FloatArray, r: FloatArray, n: Int, wallMs: Long) {
        val dt = n / sr
        val sg = surge.step(dt)
        val wl = waterLvl.step(dt)
        val rt = rate.step(dt)

        if (burstLeft > 0) {
            burstIn -= n
            if (burstIn <= 0) { spawnBubble(rng.range(0.03f, 0.09f)); burstLeft--; burstIn = sec(rng.range(0.03f, 0.12f)) }
        } else if (rng.next() < rt * dt) {
            spawnBubble(rng.range(0.02f, 0.07f))
            if (rng.chance(0.06f)) burstLeft = 6 + rng.int(10)
        }

        whaleIn -= n
        if (whaleIn <= 0 && !whaleOn) {
            whaleOn = true; whaleJ = 0
            whaleLen = sec(rng.range(2f, 5f))
            whaleF0 = rng.range(150f, 480f)
            whaleRatio = rng.range(0.7f, 1.6f)
            whaleAmp = rng.range(0.05f, 0.11f)
            val p = rng.bi() * 0.8f
            whaleGl = panL(p); whaleGr = panR(p)
            whaleIn = sec(rng.range(25f, 70f))
        }

        pingIn -= n
        if (pingIn <= 0) {
            ping.trigger(rng.range(900f, 1500f), 3f, 0.025f, rng.bi() * 0.6f, sr)
            pingIn = sec(rng.range(50f, 120f))
        }

        for (i in 0 until n) {
            val rb = rumbleHp.hp(rumbleLp2.lp(rumbleLp.lp(noise.brown()))) * 0.4f * sg
            water.process(noise.pink())
            val wa = water.bp * 0.16f * wl * (0.6f + 0.4f * sg)

            var bl = 0f; var br = 0f
            for (k in 0 until 8) {
                val a = bAmp[k]
                if (a < 1e-4f) continue
                var p = bPh[k] + bInc[k]
                if (p >= 1f) p -= 1f
                bPh[k] = p
                bInc[k] = min(bInc[k] + bRise[k], 0.45f)
                val y = Sine.at01(p) * a
                bAmp[k] = a * bK[k]
                bl += y * bL[k]; br += y * bR[k]
            }

            var wh = 0f
            if (whaleOn) {
                val u = whaleJ.toFloat() / whaleLen
                whaleVib += 4.3f / sr; if (whaleVib >= 1f) whaleVib -= 1f
                val f = whaleF0 * whaleRatio.pow(smoothstep(0.05f, 0.85f, u)) * (1f + 0.007f * Sine.at01(whaleVib) * smoothstep(0.2f, 0.6f, u))
                whalePh += f / sr; if (whalePh >= 1f) whalePh -= 1f
                val p2 = whalePh * 2f
                val env = kotlin.math.sin(PI_F * u)
                wh = whaleLp.process((Sine.at01(whalePh) + 0.35f * Sine.at01(p2 - p2.toInt())) * env * env * whaleAmp)
                if (++whaleJ >= whaleLen) whaleOn = false
            }
            val pg = ping.next()

            l[i] = rb + wa + bl + wh * 0.3f * whaleGl
            r[i] = rb + wa + br + wh * 0.3f * whaleGr
            sendL[i] = rb * 0.1f + wa * 0.5f + bl * 0.5f + wh * whaleGl + pg * ping.gl
            sendR[i] = rb * 0.1f + wa * 0.5f + br * 0.5f + wh * whaleGr + pg * ping.gr
        }
        rv.process(sendL, sendR, l, r, n, 0.6f)
    }
}

// ---------------------------------------------------------------- NEON_RAIN

/** Rain on a window (bed + individual drops + a gutter drip), distant city and traffic, a far-off synth. */
internal class NeonRainAmbient(sr: Float) : AmbientScene(sr) {
    private val noise = Noise(rng.nextLong())
    private val bed = Svf().apply { set(2600f, 0.5f, sr) }
    private val bedHp = OnePole().apply { set(500f, sr) }
    private val gust = Drift(rng, 0.5f, 1f, 5f, 14f)
    private val dropRate = Drift(rng, 6f, 22f, 6f, 16f)
    private val rv = Reverb(sr, 1.6f).apply { set(1.4f, 2.2f, 4000f, 0.015f, 0.72f) }
    private val echo = Echo(sr, 1f).apply { set(0.36f, 0.54f, 0.45f, 2200f, 0.9f) }
    private val echoL = FloatArray(256)
    private val echoR = FloatArray(256)

    private val drops = Array(8) { Reson() }
    private val dropBurst = IntArray(8)
    private val dropAmp = FloatArray(8)
    private val dropL = FloatArray(8)
    private val dropR = FloatArray(8)
    private var dropNext = 0

    private val gutter = Reson()
    private var gutterIn = sec(1.3f)
    private val gutterPeriod = Drift(rng, 1.1f, 1.7f, 10f, 30f)
    private var gutterImp = 0f

    private val cityLp = OnePole().apply { set(220f, sr) }
    private val cityLp2 = OnePole().apply { set(220f, sr) }
    private val car = Svf()
    private var carOn = false
    private var carJ = 0
    private var carLen = 1
    private var carIn = sec(rng.range(5f, 20f))
    private var carDir = 1f

    private val syn1 = Array(3) { BlepOsc() }
    private val syn2 = Array(3) { BlepOsc() }
    private val synF = Array(3) { Svf() }
    private val synEnv = FloatArray(3)
    private val synT = IntArray(3)
    private var synNext = 0
    private var phraseIn = sec(rng.range(20f, 45f))
    private var phraseLeft = 0
    private var noteIn = 0
    private val scale = intArrayOf(69, 72, 74, 76, 79, 81)
    private val synDecayK = t60Coef(1.4f, sr)

    override fun render(l: FloatArray, r: FloatArray, n: Int, wallMs: Long) {
        val dt = n / sr
        val gs = gust.step(dt)
        val rate = dropRate.step(dt) * gs

        // Drops (Poisson, possibly several per block).
        var expected = rate * dt
        while (expected > 0f) {
            if (rng.next() < min(expected, 1f)) {
                val k = dropNext; dropNext = (dropNext + 1) % drops.size
                val big = rng.chance(0.12f)
                drops[k].set(if (big) rng.range(1200f, 2200f) else rng.range(2400f, 6000f), if (big) 0.05f else rng.range(0.015f, 0.04f), sr)
                dropBurst[k] = sec(0.0012f) + 1
                dropAmp[k] = rng.range(0.15f, 0.5f) * (if (big) 1.4f else 1f)
                val p = rng.bi() * 0.9f
                dropL[k] = panL(p); dropR[k] = panR(p)
            }
            expected -= 1f
        }

        gutterIn -= n
        if (gutterIn <= 0) {
            gutter.set(rng.range(950f, 1150f), 0.07f, sr)
            gutterImp = rng.range(0.6f, 1f)
            gutterIn = sec(gutterPeriod.step(1f))
        }

        carIn -= n
        if (carIn <= 0 && !carOn) { carOn = true; carJ = 0; carLen = sec(rng.range(6f, 10f)); carDir = if (rng.chance(0.5f)) 1f else -1f; carIn = sec(rng.range(10f, 30f)) }
        var carGain = 0f
        var carPan = 0f
        if (carOn) {
            val u = carJ.toFloat() / carLen
            car.set(lerp(420f, 680f, if (u < 0.5f) u * 2f else 2f - u * 2f), 0.9f, sr)
            val e = kotlin.math.sin(PI_F * u)
            carGain = e * e * 0.12f
            carPan = (u * 2f - 1f) * carDir * 0.8f
            carJ += n
            if (carJ >= carLen) carOn = false
        }

        phraseIn -= n
        if (phraseIn <= 0 && phraseLeft == 0) { phraseLeft = 3 + rng.int(4); noteIn = 0; phraseIn = sec(rng.range(35f, 80f)) }
        if (phraseLeft > 0) {
            noteIn -= n
            if (noteIn <= 0) {
                val k = synNext; synNext = (synNext + 1) % 3
                val f = midiHz(scale[rng.int(scale.size)].toFloat())
                syn1[k].setHz(f * 1.003f, sr); syn2[k].setHz(f * 0.997f, sr)
                synEnv[k] = 1f; synT[k] = 0
                phraseLeft--
                noteIn = sec(if (rng.chance(0.3f)) 0.64f else 0.32f)
            }
        }
        for (k in 0 until 3) if (synEnv[k] > 1e-4f) synF[k].set(500f + 1600f * exp(-synT[k] / (0.25f * sr)), 1.2f, sr)

        val cl = panL(carPan); val cr = panR(carPan)
        for (i in 0 until n) {
            val pn = noise.pink()
            bed.process(pn)
            val rain = bedHp.hp(bed.bp) * 0.16f * gs

            var dl = 0f; var dr = 0f
            for (k in 0 until drops.size) {
                var x = 0f
                if (dropBurst[k] > 0) { x = noise.white() * dropAmp[k]; dropBurst[k]-- }
                val y = drops[k].process(x)
                dl += y * dropL[k]; dr += y * dropR[k]
            }
            dl *= 0.25f; dr *= 0.25f

            val gImp = gutterImp; gutterImp = 0f
            val gt = gutter.process(gImp) * 0.03f

            val city = cityLp2.lp(cityLp.lp(noise.brown())) * 0.18f
            val cv = if (carGain > 0f) car.process(pn).let { car.bp * carGain } else 0f

            var sy = 0f
            for (k in 0 until 3) {
                val e = synEnv[k]
                if (e <= 1e-4f) continue
                synT[k]++
                val a = if (synT[k] < 200) synT[k] / 200f else 1f
                sy += synF[k].process(syn1[k].saw() + syn2[k].saw()) * e * a
                synEnv[k] = e * synDecayK
            }
            sy *= 0.012f

            l[i] = rain + dl + gt * 0.8f + city + cv * cl
            r[i] = rain + dr + gt * 1.2f + city + cv * cr
            echoL[i] = sy; echoR[i] = sy
            sendL[i] = dl * 0.6f + gt + sy + rain * 0.2f
            sendR[i] = dr * 0.6f + gt + sy + rain * 0.2f
        }
        echo.process(echoL, echoR, l, r, n, 0.6f)
        for (i in 0 until n) { l[i] += echoL[i] * 0.5f; r[i] += echoR[i] * 0.5f }
        rv.process(sendL, sendR, l, r, n, 0.4f)
    }
}
