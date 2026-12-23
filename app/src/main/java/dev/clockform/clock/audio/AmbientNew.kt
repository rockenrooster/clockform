package dev.clockform.clock.audio

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

// Soundscapes of the ten newer worlds. Like Ambient.kt: rendered on the mixer thread, never repeating, no allocation
// after construction, chunks of at most 256 frames.

/** Scales a finished block. */
private fun lift(l: FloatArray, r: FloatArray, n: Int, g: Float) { for (i in 0 until n) { l[i] *= g; r[i] *= g } }

/** A pool of struck resonators for drops, knocks, clicks and creaks; [step] leaves the sum in [l] and [r]. */
internal class Pops(private val sr: Float, private val size: Int) {
    private val res = Array(size) { Reson() }
    private val burst = IntArray(size)
    private val amp = FloatArray(size)
    private val pl = FloatArray(size)
    private val pr = FloatArray(size)
    private var next = 0
    var l = 0f; private set
    var r = 0f; private set

    fun hit(f: Float, t60: Float, burstSec: Float, a: Float, pan: Float) {
        val k = next; next = (next + 1) % size
        res[k].set(f, t60, sr)
        burst[k] = (burstSec * sr).toInt() + 1; amp[k] = a
        pl[k] = panL(pan); pr[k] = panR(pan)
    }

    fun step(noise: Float) {
        var a = 0f; var b = 0f
        for (k in 0 until size) {
            var x = 0f
            if (burst[k] > 0) { x = noise * amp[k]; burst[k]-- } else if (res[k].energy() < 1e-7f) continue
            val y = res[k].process(x)
            a += y * pl[k]; b += y * pr[k]
        }
        l = a; r = b
    }
}

/** Plucked string for real-time use; [pluck] reuses its buffer. */
internal class LiveString(private val sr: Float) {
    private val buf = FloatArray(4096)
    private var w = 0
    private var d = 100f
    private var a = 0.5f
    private var g = 0.99f
    private var z = 0f
    private var burst = 0
    private var vel = 0f
    private val soft = OnePole()
    private var left = 0
    var gl = 0.7f; private set
    var gr = 0.7f; private set
    val active: Boolean get() = left > 0

    fun pluck(f: Float, t60: Float, v: Float, pan: Float, bright: Float) {
        a = lerp(0.3f, 0.95f, bright)
        val period = sr / f
        d = min(max(3f, period - (1f - a) / a), 4000f)
        g = 10f.pow(-3f * period / (sr * t60))
        burst = period.toInt(); vel = v
        soft.set(1000f + 7000f * bright, sr)
        gl = panL(pan); gr = panR(pan)
        left = (t60 * 1.1f * sr).toInt()
    }

    fun next(noise: Float): Float {
        if (left <= 0) return 0f
        left--
        val i = d.toInt(); val f = d - i
        val p = buf[(w - i) and 4095]; val q = buf[(w - i - 1) and 4095]
        z += a * (p + (q - p) * f - z)
        var x = 0f
        if (burst > 0) { burst--; x = soft.lp(noise) * vel }
        val o = z * g + x + ANTI_DENORMAL
        buf[w] = o; w = (w + 1) and 4095
        if (left == 0) buf.fill(0f)
        return o
    }
}

/** Chords held by oscillators through the formants of an open vowel; each voice comes and goes by itself. */
internal class ChoirPad(private val sr: Float, private val rng: Rng, private val notes: IntArray, dark: Float) {
    private val count = 4
    private val a = Array(count) { BlepOsc() }
    private val b = Array(count) { BlepOsc() }
    private val env = Array(count) { Drift(rng, -0.4f, 1f, 5f, 14f) }
    private val g = FloatArray(count)
    private val to = FloatArray(count)
    private val silent = BooleanArray(count) { true }
    private val hz = FloatArray(count)
    private val gl = FloatArray(count) { panL(-0.6f + 0.4f * it) }
    private val gr = FloatArray(count) { panR(-0.6f + 0.4f * it) }
    private val fl = Array(3) { Svf() }
    private val fr = Array(3) { Svf() }
    private var vib = 0f
    var l = 0f; private set
    var r = 0f; private set

    init {
        val f = floatArrayOf(lerp(760f, 430f, dark), lerp(1180f, 820f, dark), 2700f); val q = floatArrayOf(5f, 6f, 8f)
        for (k in 0..2) { fl[k].set(f[k], q[k], sr); fr[k].set(f[k] * 1.03f, q[k], sr) }
    }

    fun control(dt: Float) {
        vib += dt * 5f; if (vib >= 1f) vib -= 1f
        val v = 1f + 0.005f * Sine.at01(vib)
        for (k in 0 until count) {
            val e = max(0f, env[k].step(dt))
            if (e <= 0f) silent[k] = true
            else if (silent[k]) { silent[k] = false; hz[k] = midiHz(notes[rng.int(notes.size)].toFloat()) }
            to[k] = e * e
            a[k].setHz(hz[k] * v * 1.003f, sr); b[k].setHz(hz[k] * (2f - v) * 0.997f, sr)
        }
    }

    fun step() {
        var x = 0f; var y = 0f
        for (k in 0 until count) {
            g[k] += 0.0004f * (to[k] - g[k])
            if (g[k] < 1e-4f) continue
            val s = (a[k].saw() + b[k].saw()) * g[k]
            x += s * gl[k]; y += s * gr[k]
        }
        l = fl[0].process(x).let { fl[0].bp } + fl[1].process(x).let { fl[1].bp } * 0.55f + fl[2].process(x).let { fl[2].bp } * 0.10f
        r = fr[0].process(y).let { fr[0].bp } + fr[1].process(y).let { fr[1].bp } * 0.55f + fr[2].process(y).let { fr[2].bp } * 0.10f
    }
}

/** How often something happens and how many times in a row: [due] is true once per event. */
internal class Phrase(private val rng: Rng, private val sr: Float, private val pauseLo: Float, private val pauseHi: Float, private val few: Int, private val many: Int, private val gapLo: Float, private val gapHi: Float, first: Float) {
    private var wait = (first * sr).toInt()
    private var left = 0
    /** Position within the phrase, 0 for its first event. */
    var index = 0; private set
    val first: Boolean get() = index == 0

    fun due(n: Int): Boolean {
        wait -= n
        if (wait > 0) return false
        if (left == 0) { left = few + rng.int(many - few + 1); index = 0 } else index++
        left--
        wait = ((if (left == 0) rng.range(pauseLo, pauseHi) else rng.range(gapLo, gapHi)) * sr).toInt()
        return true
    }
}

private fun Rng.events(expected: Float): Int {
    var e = expected; var c = 0
    while (e > 0f) { if (next() < min(e, 1f)) c++; e -= 1f }
    return c
}

/** Someone talking, too far away to be understood: a buzzing throat through a formant that jumps with every syllable. */
private class Talker(private val sr: Float, private val rng: Rng, private val low: Float) {
    private val throat = BlepOsc()
    private val mouth = Svf()
    private val mouth2 = Svf()
    private val pitch = Drift(rng, low * 0.85f, low * 1.25f, 0.3f, 1.1f)
    private var level = 0f
    private var target = 0f
    private var wait = 0
    private var f1 = 500f
    private var goal = 500f
    val gl: Float; val gr: Float
    init { val p = rng.bi() * 0.8f; gl = panL(p); gr = panR(p) }

    fun control(n: Int, talkative: Float) {
        wait -= n
        if (wait <= 0) {
            val speak = target == 0f && rng.chance(talkative)
            target = if (speak) rng.range(0.4f, 1f) else 0f
            goal = rng.range(320f, 880f)
            wait = (rng.range(0.07f, 0.24f) * sr).toInt() + if (!speak && rng.chance(0.12f)) (rng.range(0.4f, 1.6f) * sr).toInt() else 0
        }
        f1 += 0.25f * (goal - f1)
        mouth.set(f1, 3.5f, sr); mouth2.set(f1 * 2.4f, 4f, sr)
        throat.setHz(pitch.step(n / sr), sr)
    }

    fun next(): Float {
        level += 0.0016f * (target - level)
        if (level < 1e-4f) return 0f
        val x = throat.saw() * level
        mouth.process(x); mouth2.process(x)
        return mouth.bp + mouth2.bp * 0.35f
    }
}

// ---------------------------------------------------------------- DEPARTURES

/** A station hall at a quiet hour: voices, the board turning over, someone walking past, a gong and an announcement, a train. */
internal class DeparturesAmbient(sr: Float) : AmbientScene(sr) {
    private val noise = Noise(rng.nextLong())
    private val low = OnePole().apply { set(140f, sr) }
    private val low2 = OnePole().apply { set(140f, sr) }
    private val air = Svf().apply { set(900f, 0.5f, sr) }
    private val airLevel = Drift(rng, 0.5f, 1f, 5f, 14f)
    private val people = Array(5) { Talker(sr, rng, if (it % 2 == 0) 118f else 196f) }
    private val crowd = Drift(rng, 0.25f, 0.6f, 6f, 20f)
    private val speaker = Talker(sr, rng, 188f)
    private var speech = 0
    private val flaps = Pops(sr, 12)
    private val board = Phrase(rng, sr, 7f, 24f, 9, 34, 0.018f, 0.075f, 2.5f)
    private val shoes = Pops(sr, 4)
    private val walk = Phrase(rng, sr, 12f, 34f, 8, 18, 0.50f, 0.56f, 6f)
    private var walkPan = 0f
    private var walkStep = 0.1f
    private val gong = Array(6) { RotVoice() }
    private val gongs = Phrase(rng, sr, 55f, 120f, 3, 3, 0.62f, 0.62f, 22f)
    private val tune = intArrayOf(69, 81, 78)
    private var train = 0f
    private var trainIn = sec(rng.range(25f, 60f))
    private val rv = Reverb(sr, 2.6f).apply { set(2.5f, 4.6f, 3200f, 0.05f, 0.75f) }

    override fun render(l: FloatArray, r: FloatArray, n: Int, wallMs: Long) {
        val dt = n / sr
        val al = airLevel.step(dt); val cr = crowd.step(dt)
        for (p in people) p.control(n, cr)
        speech -= n
        speaker.control(n, if (speech > 0) 0.9f else 0f)
        if (board.due(n)) { val p = rng.bi() * 0.6f; flaps.hit(rng.range(950f, 1400f), 0.018f, 0.0045f, rng.range(0.10f, 0.26f), p); flaps.hit(rng.range(1900f, 2700f), 0.010f, 0.001f, 0.12f, p) }
        if (walk.due(n)) {
            if (walk.first) { walkPan = if (rng.chance(0.5f)) -0.9f else 0.9f; walkStep = -walkPan * rng.range(0.07f, 0.13f) }
            shoes.hit(rng.range(1300f, 1700f), 0.012f, 0.006f, 0.16f, walkPan.coerceIn(-1f, 1f)); shoes.hit(150f, 0.05f, 0.004f, 0.28f, walkPan.coerceIn(-1f, 1f)); walkPan += walkStep
        }
        if (gongs.due(n)) {
            val f = midiHz(tune[gongs.index % 3].toFloat())
            gong[gongs.index % 3 * 2].trigger(f, 2.6f, 0.05f, -0.2f, sr); gong[gongs.index % 3 * 2 + 1].trigger(f * 4f, 0.5f, 0.008f, 0.2f, sr)
            if (gongs.index == 2) speech = sec(rng.range(4f, 8f))
        }
        trainIn -= n
        if (trainIn <= 0) trainIn = sec(rng.range(45f, 100f))
        train += (if (trainIn < sec(9f)) 0.16f else -0.12f) * dt; train = train.coerceIn(0f, 1f)

        for (i in 0 until n) {
            val pn = noise.pink(); val w = noise.white()
            val rumble = low2.lp(low.lp(noise.brown())) * (0.13f + 0.26f * train * train)
            air.process(pn)
            val hall = air.bp * 0.05f * al
            var tl = 0f; var tr = 0f
            for (p in people) { val y = p.next(); tl += y * p.gl; tr += y * p.gr }
            val say = speaker.next() * 0.035f
            flaps.step(w); shoes.step(w)
            var g = 0f
            for (v in gong) if (v.active) g += v.next()
            l[i] = rumble + hall + flaps.l * 0.35f + shoes.l * 0.10f + tl * 0.004f + g * 0.2f
            r[i] = rumble + hall * 0.9f + flaps.r * 0.35f + shoes.r * 0.10f + tr * 0.004f + g * 0.2f
            sendL[i] = tl * 0.024f + flaps.l * 0.35f + shoes.l * 0.22f + g + say
            sendR[i] = tr * 0.024f + flaps.r * 0.35f + shoes.r * 0.22f + g + say
        }
        rv.process(sendL, sendR, l, r, n, 0.6f)
        lift(l, r, n, 0.75f)
    }
}

// ---------------------------------------------------------------- CATHODE

/** A warm amplifier left on: mains hum that beats, static, glass ticking as it heats, a far station drifting in and out of tune. */
internal class CathodeAmbient(sr: Float) : AmbientScene(sr) {
    private val noise = Noise(rng.nextLong())
    private val ph = FloatArray(6)
    private val inc = floatArrayOf(50f, 100f, 100.31f, 200f, 300.4f, 400f).map { it / sr }.toFloatArray()
    private val amp = floatArrayOf(0.22f, 0.5f, 0.32f, 0.16f, 0.12f, 0.05f)
    private val hum = Drift(rng, 0.6f, 1f, 4f, 12f)
    private val statics = Pops(sr, 6)
    private val crackle = Drift(rng, 0.4f, 7f, 5f, 15f)
    private val glass = Array(3) { RotVoice() }
    private val ticks = Phrase(rng, sr, 9f, 26f, 1, 3, 0.4f, 1.6f, 5f)
    private val radio = Drift(rng, -0.7f, 1f, 7f, 18f)
    private val band = Svf()
    private val tuning = Drift(rng, 700f, 2300f, 2f, 7f)
    private var wh = 0f
    private val keys = Array(5) { RotVoice() }
    private val song = Phrase(rng, sr, 2.5f, 7f, 4, 9, 0.22f, 0.55f, 3f)
    private val scale = intArrayOf(60, 63, 65, 67, 70, 72, 75, 77, 79)
    private var at = 4
    private val radioBp = Biquad().bandpass(1100f, 0.6f, sr)
    private val rv = Reverb(sr, 1.2f).apply { set(0.7f, 1f, 3000f, 0.008f, 0.7f) }

    override fun render(l: FloatArray, r: FloatArray, n: Int, wallMs: Long) {
        val dt = n / sr
        val h = hum.step(dt)
        repeat(rng.events(crackle.step(dt) * dt)) { statics.hit(rng.range(1500f, 7000f), rng.range(0.002f, 0.008f), 0.0004f, rng.range(0.04f, 0.2f), rng.bi() * 0.7f) }
        if (ticks.due(n)) glass[ticks.index % 3].trigger(rng.range(2600f, 4200f), rng.range(0.2f, 0.5f), rng.range(0.008f, 0.02f), rng.bi() * 0.6f, sr)
        val on = max(0f, radio.step(dt)); val tune = tuning.step(dt)
        band.set(tune, 0.8f, sr)
        if (song.due(n)) { at = (at + rng.int(5) - 2).coerceIn(0, scale.size - 1); keys[song.index % 5].trigger(midiHz(scale[at] + 12f), 1.2f, 0.10f, 0f, sr) }
        val whistle = (abs(tune - 1500f) * 0.8f + 90f) / sr
        for (i in 0 until n) {
            var y = 0f
            for (k in 0 until 6) { var p = ph[k] + inc[k]; if (p >= 1f) p -= 1f; ph[k] = p; y += Sine.at01(p) * amp[k] }
            val buzz = max(0f, abs(Sine.at01(ph[1])) - 0.94f) * 0.5f
            y = (y * 0.075f + buzz * 0.10f) * h
            statics.step(noise.white())
            var g = 0f; var gr = 0f
            for (v in glass) if (v.active) { val x = v.next(); g += x * v.gl; gr += x * v.gr }
            var music = 0f
            for (v in keys) if (v.active) music += v.next()
            wh += whistle; if (wh >= 1f) wh -= 1f
            band.process(noise.pink())
            val rad = (radioBp.process(tapeSat(music * 2f, 2f)) * 0.22f + band.bp * 0.05f + Sine.at01(wh) * 0.006f) * on * on
            l[i] = y + statics.l * 0.22f + g + rad * 0.9f
            r[i] = y + statics.r * 0.22f + gr + rad
            sendL[i] = statics.l * 0.1f + g + rad; sendR[i] = statics.r * 0.1f + gr + rad
        }
        rv.process(sendL, sendR, l, r, n, 0.35f)
        lift(l, r, n, 2f)
    }
}

// ---------------------------------------------------------------- SUMI

/** A garden: a thread of water, the bamboo spout that fills and knocks, wind in the leaves, a few notes on a koto. */
internal class SumiAmbient(sr: Float) : AmbientScene(sr) {
    private val noise = Noise(rng.nextLong())
    private val water = Pops(sr, 14)
    private val flow = Drift(rng, 16f, 34f, 3f, 9f)
    private val leaves = Svf()
    private val gust = Drift(rng, 0.08f, 1f, 4f, 12f)
    private var fill = 0f
    private var fillTime = 16f
    private val tube = Svf()
    private val knock = Pops(sr, 6)
    private val koto = Array(4) { LiveString(sr) }
    private val phrase = Phrase(rng, sr, 16f, 40f, 2, 6, 0.32f, 0.9f, 7f)
    private val scale = intArrayOf(57, 62, 64, 65, 69, 70, 74, 76, 77)
    private var at = 3
    private val rv = Reverb(sr, 2f).apply { set(1.6f, 2.6f, 4200f, 0.03f, 0.74f) }

    override fun render(l: FloatArray, r: FloatArray, n: Int, wallMs: Long) {
        val dt = n / sr
        repeat(rng.events(flow.step(dt) * dt)) { water.hit(rng.range(700f, 3400f), rng.range(0.008f, 0.035f), 0.0006f, rng.range(0.05f, 0.24f), 0.25f + rng.bi() * 0.35f) }
        val g = gust.step(dt)
        leaves.set(1700f + 2600f * g, 0.6f, sr)
        fill += dt / fillTime
        tube.set(330f + 520f * fill * fill, 5f, sr)
        if (fill >= 1f) {
            fill = 0f; fillTime = rng.range(13f, 24f)
            for ((k, f) in KNOCK.withIndex()) knock.hit(f * rng.range(0.98f, 1.02f), 0.17f / (k + 1), 0.0022f, 0.30f / (k + 1), -0.3f)
        }
        if (phrase.due(n)) {
            at = (at + rng.int(5) - 2).coerceIn(0, scale.size - 1)
            koto[phrase.index % 4].pluck(midiHz(scale[at].toFloat()), 3.4f, rng.range(0.10f, 0.2f), rng.range(-0.1f, 0.6f), 0.5f)
        }
        for (i in 0 until n) {
            val w = noise.white(); val pn = noise.pink()
            water.step(w); knock.step(w)
            leaves.process(pn)
            val wind = leaves.bp * 0.055f * g * g
            tube.process(w)
            val pour = tube.bp * 0.010f * (0.4f + 0.6f * fill)
            var kl = 0f; var kr = 0f
            for (s in koto) if (s.active) { val y = s.next(noise.white()); kl += y * s.gl; kr += y * s.gr }
            l[i] = water.l * 0.16f + wind + pour * 0.8f + knock.l * 0.16f + kl * 0.35f
            r[i] = water.r * 0.16f + wind * 1.1f + pour * 0.5f + knock.r * 0.16f + kr * 0.35f
            sendL[i] = water.l * 0.05f + knock.l * 0.18f + kl * 0.5f; sendR[i] = water.r * 0.05f + knock.r * 0.18f + kr * 0.5f
        }
        rv.process(sendL, sendR, l, r, n, 0.5f)
        lift(l, r, n, 2.9f)
    }
    private companion object { val KNOCK = floatArrayOf(362f, 735f, 1130f) }
}

// ---------------------------------------------------------------- BOREALIS

/** Wind over snow, voices that might be the wind, the lake's ice singing as it cracks. */
internal class BorealisAmbient(sr: Float) : AmbientScene(sr) {
    private val noise = Noise(rng.nextLong())
    private val w1 = Svf(); private val w2 = Svf()
    private val f1 = Drift(rng, 220f, 700f, 4f, 11f); private val f2 = Drift(rng, 700f, 1700f, 3f, 9f)
    private val g1 = Drift(rng, 0.15f, 1f, 4f, 12f); private val g2 = Drift(rng, 0f, 1f, 5f, 14f)
    private val choir = ChoirPad(sr, rng, intArrayOf(52, 59, 64, 66, 68, 71, 76), 0.55f)
    private val ice = Phrase(rng, sr, 9f, 30f, 1, 4, 0.12f, 0.5f, 5f)
    private var iceT = 9f; private var ph = 0f; private var c = 0f; private var t0 = 0.08f; private var gl = 0f; private var gr = 0f; private var ia = 0f
    private val dust = Array(5) { RotVoice() }
    private val dusts = Phrase(rng, sr, 3f, 12f, 1, 4, 0.1f, 0.6f, 3f)
    private val rv = Reverb(sr, 2.6f).apply { set(2.6f, 8f, 5200f, 0.05f, 0.76f) }

    override fun render(l: FloatArray, r: FloatArray, n: Int, wallMs: Long) {
        val dt = n / sr
        w1.set(f1.step(dt), 1.8f, sr); w2.set(f2.step(dt), 3.2f, sr)
        val a = g1.step(dt); val b = g2.step(dt)
        choir.control(dt)
        if (ice.due(n)) {
            val bottom = rng.range(180f, 420f); val dur = rng.range(0.22f, 0.5f)
            t0 = dur / (sqrt(min(6500f, sr * 0.4f) / bottom) - 1f); c = bottom * (dur + t0) * (dur + t0)
            iceT = 0f; ia = rng.range(0.03f, 0.10f) / (1f + 0.6f * ice.index)
            val p = rng.bi() * 0.9f; gl = panL(p); gr = panR(p)
        }
        if (dusts.due(n)) dust[dusts.index % 5].trigger(midiHz(DUST[rng.int(DUST.size)].toFloat()), rng.range(0.8f, 2f), rng.range(0.008f, 0.022f), rng.bi() * 0.9f, sr)
        for (i in 0 until n) {
            val pn = noise.pink()
            w1.process(pn); w2.process(pn)
            val x = w1.bp * 0.16f * a; val y = w2.bp * 0.05f * b * b
            choir.step()
            var p = 0f
            if (iceT < 0.9f) {
                iceT += 1f / sr
                val f = c / ((iceT + t0) * (iceT + t0))
                ph += f / sr; if (ph >= 1f) ph -= 1f
                p = Sine.at01(ph) * exp(-iceT * 13f) * ia
            }
            var dl = 0f; var dr = 0f
            for (v in dust) if (v.active) { val s = v.next(); dl += s * v.gl; dr += s * v.gr }
            l[i] = x + y * 0.7f + choir.l * 0.010f + p * gl * 0.4f + dl * 0.4f
            r[i] = x * 0.9f + y * 1.2f + choir.r * 0.010f + p * gr * 0.4f + dr * 0.4f
            sendL[i] = x * 0.2f + choir.l * 0.030f + p * gl + dl; sendR[i] = x * 0.2f + choir.r * 0.030f + p * gr + dr
        }
        rv.process(sendL, sendR, l, r, n, 0.6f)
        lift(l, r, n, 2.9f)
    }
    private companion object { val DUST = intArrayOf(95, 97, 100, 102, 104, 107) }
}

// ---------------------------------------------------------------- PAPERCUT

/** A window open on a paper meadow: breeze, sheets lifting, birds, a thumb piano tried out now and then. */
internal class PapercutAmbient(sr: Float) : AmbientScene(sr) {
    private val noise = Noise(rng.nextLong())
    private val breeze = Svf().apply { set(1500f, 0.5f, sr) }
    private val gust = Drift(rng, 0.2f, 1f, 3f, 9f)
    private val creak = Drift(rng, -0.8f, 1f, 1.2f, 4f)
    private val hp = OnePole().apply { set(1700f, sr) }
    private var exc = 0f
    private val excK = t60Coef(0.0035f, sr)
    private var side = 0f
    private val birds = Phrase(rng, sr, 3f, 11f, 2, 7, 0.09f, 0.19f, 2f)
    private var bt = 1f; private var bLen = 0.06f; private var bf = 3400f; private var bd = 0.3f; private var bph = 0f; private var bl = 0.7f; private var br = 0.7f
    private val tongues = Array(6) { RotVoice() }
    private val over = Array(6) { RotVoice() }
    private val tune = Phrase(rng, sr, 11f, 30f, 3, 7, 0.24f, 0.26f, 6f)
    private val scale = intArrayOf(60, 64, 67, 69, 72, 74, 76, 79)
    private var at = 3
    private val rv = Reverb(sr, 1.2f).apply { set(0.8f, 1.1f, 6000f, 0.01f, 0.7f) }

    override fun render(l: FloatArray, r: FloatArray, n: Int, wallMs: Long) {
        val dt = n / sr
        val g = gust.step(dt); breeze.set(900f + 1800f * g, 0.5f, sr)
        val c = max(0f, creak.step(dt))
        repeat(rng.events(190f * c * c * dt)) { exc += rng.next().let { it * it } * 0.5f; side = rng.bi() * 0.7f }
        if (birds.due(n)) {
            if (birds.first) { bf = rng.range(2700f, 4400f); bd = rng.range(-0.3f, 0.5f); val p = rng.bi() * 0.9f; bl = panL(p); br = panR(p) }
            bt = 0f; bLen = rng.range(0.045f, 0.10f); bf *= rng.range(0.93f, 1.08f)
        }
        if (tune.due(n)) {
            at = (at + rng.int(5) - 2).coerceIn(0, scale.size - 1); val f = midiHz(scale[at].toFloat()); val k = tune.index % 6; val p = rng.bi() * 0.4f
            tongues[k].trigger(f, 1.3f, 0.055f, p, sr); over[k].trigger(f * 5.42f, 0.08f, 0.012f, p, sr)
        }
        for (i in 0 until n) {
            breeze.process(noise.pink())
            val w = breeze.bp * 0.06f * g
            val p = hp.hp(noise.white()) * exc; exc *= excK
            var b = 0f
            if (bt < bLen) {
                val u = bt / bLen; bt += 1f / sr
                bph += bf * (1f + bd * Sine.at01(min(u, 0.999f) * 0.5f)) / sr; if (bph >= 1f) bph -= 1f
                val e = sin(PI_F * u); b = Sine.at01(bph) * e * e * 0.022f
            }
            var kl = 0f; var kr = 0f
            for (k in 0 until 6) { val v = tongues[k]; if (v.active) { val y = v.next() + over[k].next(); kl += y * v.gl; kr += y * v.gr } }
            l[i] = w + p * (0.12f - 0.06f * side) + b * bl * 0.6f + kl
            r[i] = w * 0.95f + p * (0.12f + 0.06f * side) + b * br * 0.6f + kr
            sendL[i] = b * bl + kl * 0.5f + p * 0.05f; sendR[i] = b * br + kr * 0.5f + p * 0.05f
        }
        rv.process(sendL, sendR, l, r, n, 0.4f)
        lift(l, r, n, 5f)
    }
}

// ---------------------------------------------------------------- HANAMI

/** Night by the lake: insects, glass wind bells when a breeze comes, the festival's drum on the far shore, a string or two. */
internal class HanamiAmbient(sr: Float) : AmbientScene(sr) {
    private class Insect(val f: Float, val rate: Float, val gl: Float, val gr: Float) { var ph = 0f; var am = 0f; var left = 0; var on = false; var g = 0f }
    private val noise = Noise(rng.nextLong())
    private val insects = Array(4) { val p = rng.bi(); Insect(rng.range(3700f, 5000f), rng.range(26f, 44f), panL(p), panR(p)) }
    private val lap = OnePole().apply { set(420f, sr) }
    private val lapLevel = Drift(rng, 0.1f, 1f, 1.2f, 3.4f)
    private val gust = Drift(rng, -0.6f, 1f, 4f, 11f)
    private val leaves = Svf().apply { set(3000f, 0.5f, sr) }
    private val bells = Array(8) { RotVoice() }
    private var bell = 0
    private val drum = Phrase(rng, sr, 18f, 46f, 4, 11, 0.24f, 0.5f, 8f)
    private var dt0 = 9f; private var dph = 0f; private var da = 0f; private var df = 62f
    private val drumLp = OnePole().apply { set(260f, sr) }
    private val strings = Array(3) { LiveString(sr) }
    private val song = Phrase(rng, sr, 14f, 38f, 3, 7, 0.36f, 0.75f, 12f)
    private val scale = intArrayOf(57, 60, 62, 64, 67, 69, 72, 74, 76)
    private var at = 4
    private val rv = Reverb(sr, 2.2f).apply { set(2f, 3.6f, 5000f, 0.04f, 0.75f) }

    override fun render(l: FloatArray, r: FloatArray, n: Int, wallMs: Long) {
        val dt = n / sr
        for (b in insects) { b.left -= n; if (b.left <= 0) { b.on = !b.on; b.left = sec(if (b.on) rng.range(0.5f, 1.5f) else rng.range(0.4f, 3.2f)) } }
        val g = max(0f, gust.step(dt)); val lp = lapLevel.step(dt)
        repeat(rng.events(3.2f * g * g * dt)) {
            val f = midiHz(BELLS[rng.int(BELLS.size)].toFloat()); val p = rng.bi() * 0.9f; val a = rng.range(0.012f, 0.03f)
            bells[bell % 8].trigger(f, 1.7f, a, p, sr); bells[(bell + 1) % 8].trigger(min(f * 2.324f, 9000f), 0.8f, a * 0.4f, p, sr); bell += 2
        }
        if (drum.due(n)) { dt0 = 0f; da = if (rng.chance(0.35f)) 0.20f else 0.11f; df = if (rng.chance(0.3f)) 78f else 62f }
        if (song.due(n)) { at = (at + rng.int(5) - 2).coerceIn(0, scale.size - 1); strings[song.index % 3].pluck(midiHz(scale[at].toFloat()), 2.2f, rng.range(0.06f, 0.13f), -0.4f, 0.45f) }
        for (i in 0 until n) {
            var il = 0f; var ir = 0f
            for (b in insects) {
                b.g += 0.0012f * ((if (b.on) 1f else 0f) - b.g)
                if (b.g < 1e-3f) continue
                b.ph += b.f / sr; if (b.ph >= 1f) b.ph -= 1f
                b.am += b.rate / sr; if (b.am >= 1f) b.am -= 1f
                val e = 0.5f - 0.5f * Sine.cos01(b.am); val y = Sine.at01(b.ph) * e * e * b.g
                il += y * b.gl; ir += y * b.gr
            }
            val pn = noise.pink()
            val w = lap.lp(pn) * 0.16f * lp * lp
            leaves.process(pn)
            val lv = leaves.bp * 0.035f * g
            var bl = 0f; var br = 0f
            for (v in bells) if (v.active) { val y = v.next(); bl += y * v.gl; br += y * v.gr }
            var d = 0f
            if (dt0 < 0.9f) { dt0 += 1f / sr; dph += df * (1f + 0.6f * exp(-dt0 / 0.02f)) / sr; if (dph >= 1f) dph -= 1f; d = drumLp.lp((Sine.at01(dph) + noise.white() * 0.3f * exp(-dt0 / 0.012f)) * exp(-dt0 / 0.14f)) * da }
            var kl = 0f; var kr = 0f
            for (s in strings) if (s.active) { val y = s.next(noise.white()); kl += y * s.gl; kr += y * s.gr }
            l[i] = il * 0.006f + w + lv + bl * 0.6f + d * 0.5f + kl * 0.12f
            r[i] = ir * 0.006f + w * 0.85f + lv * 1.1f + br * 0.6f + d * 0.6f + kr * 0.12f
            sendL[i] = il * 0.0015f + bl * 0.6f + d + kl * 0.5f; sendR[i] = ir * 0.0015f + br * 0.6f + d + kr * 0.5f
        }
        rv.process(sendL, sendR, l, r, n, 0.55f)
        lift(l, r, n, 2.4f)
    }
    private companion object { val BELLS = intArrayOf(93, 96, 98, 100, 103) }
}

// ---------------------------------------------------------------- QUICKSILVER

/** A steel basin under a slow leak: heavy drops that ring, a hum below hearing, bowed water. */
internal class QuicksilverAmbient(sr: Float) : AmbientScene(sr) {
    private val noise = Noise(rng.nextLong())
    private val sub = FloatArray(3)
    private val subInc = floatArrayOf(36.71f, 55.2f, 73.6f).map { it / sr }.toFloatArray()
    private val subLevel = Array(3) { Drift(rng, 0f, 1f, 7f, 20f) }
    private val subNow = FloatArray(3)
    private val drops = Phrase(rng, sr, 0.8f, 5f, 1, 4, 0.06f, 0.4f, 1f)
    private val bp = FloatArray(6); private val bi = FloatArray(6); private val bk = FloatArray(6); private val ba = FloatArray(6); private val bRise = FloatArray(6); private val bl = FloatArray(6); private val brr = FloatArray(6)
    private var next = 0
    private val ring = Array(8) { RotVoice() }
    private var ringNext = 0
    private val phone = FloatArray(5); private val wob = FloatArray(5) { rng.next() }
    private val bowed = Drift(rng, -0.8f, 1f, 6f, 16f)
    private val dish = Array(6) { RotVoice() }
    private val song = Phrase(rng, sr, 14f, 36f, 1, 5, 0.5f, 1.1f, 6f)
    private val scale = intArrayOf(50, 57, 58, 60, 62, 64, 65, 69)
    private val rv = Reverb(sr, 2.6f).apply { set(2.4f, 6.5f, 4000f, 0.04f, 0.76f) }

    override fun render(l: FloatArray, r: FloatArray, n: Int, wallMs: Long) {
        val dt = n / sr
        for (k in 0..2) subNow[k] = subLevel[k].step(dt)
        if (drops.due(n)) {
            val f0 = rng.range(150f, 720f); val k = next; next = (next + 1) % 6
            val d = 0.13f * f0 + 0.0072f * f0.pow(1.5f)
            bp[k] = 0f; bi[k] = f0 / sr; bk[k] = exp(-d / sr); ba[k] = rng.range(0.06f, 0.16f); bRise[k] = 1f + 0.35f * d / sr * 0.2f
            val p = rng.bi() * 0.8f; bl[k] = panL(p); brr[k] = panR(p)
            for (m in RING) { ring[ringNext].trigger(f0 * m, rng.range(0.4f, 1.1f), 0.008f, -p, sr); ringNext = (ringNext + 1) % 8 }
        }
        if (song.due(n)) { val f = midiHz(scale[rng.int(scale.size)].toFloat()); val k = song.index % 2 * 3; val p = rng.bi() * 0.5f; dish[k].trigger(f, 3f, 0.05f, p, sr); dish[k + 1].trigger(f * 2f, 1.7f, 0.03f, p, sr); dish[k + 2].trigger(f * 3f, 1.1f, 0.015f, p, sr) }
        val bow = max(0f, bowed.step(dt)).let { it * it }
        for (k in 0..4) { wob[k] += dt * (0.13f + 0.07f * k); if (wob[k] >= 1f) wob[k] -= 1f }
        for (i in 0 until n) {
            var s = 0f
            for (k in 0..2) { var p = sub[k] + subInc[k]; if (p >= 1f) p -= 1f; sub[k] = p; s += Sine.at01(p) * subNow[k] * subNow[k] }
            var dl = 0f; var dr = 0f
            for (k in 0..5) { if (ba[k] < 1e-4f) continue; var p = bp[k] + bi[k]; if (p >= 1f) p -= 1f; bp[k] = p; bi[k] = min(bi[k] * bRise[k], 0.4f); val y = Sine.at01(p) * ba[k]; ba[k] *= bk[k]; dl += y * bl[k]; dr += y * brr[k] }
            var rl = 0f; var rr = 0f
            for (v in ring) if (v.active) { val y = v.next(); rl += y * v.gl; rr += y * v.gr }
            for (v in dish) if (v.active) { val y = v.next(); rl += y * v.gl; rr += y * v.gr }
            var w = 0f
            if (bow > 1e-3f) for (k in 0..4) { phone[k] += 294f * PHONE[k] * (1f + 0.045f * Sine.at01(wob[k])) / sr; if (phone[k] >= 1f) phone[k] -= 1f; w += Sine.at01(phone[k]) / (k + 1.4f) }
            w *= bow * 0.014f
            val h = noise.pink() * 0.0016f
            l[i] = s * 0.07f + dl * 0.8f + rl * 0.6f + w * 0.4f + h; r[i] = s * 0.07f + dr * 0.8f + rr * 0.6f + w * 0.4f + h
            sendL[i] = dl * 0.6f + rl + w; sendR[i] = dr * 0.6f + rr + w * 0.8f
        }
        rv.process(sendL, sendR, l, r, n, 0.6f)
        lift(l, r, n, 2.3f)
    }
    private companion object { val RING = floatArrayOf(2.6f, 3.95f); val PHONE = floatArrayOf(1f, 1.34f, 1.87f, 2.52f, 3.31f) }
}

// ---------------------------------------------------------------- KINETIC

/** A workshop toy that never stops: two cams out of step, a marble on its way down, a spring, a marimba idly tapped. */
internal class KineticAmbient(sr: Float) : AmbientScene(sr) {
    private val noise = Noise(rng.nextLong())
    private val wood = Pops(sr, 12)
    private var a = 0f; private var b = 0f; private var beat = 0
    private var marble = -1f
    private var marbleIn = sec(4f)
    private var joint = 0f
    private var tilt = 1f
    private val roll = Svf(); private val roll2 = Svf()
    private val lp = OnePole().apply { set(900f, sr) }
    private var popPh = 0f; private var popT = 1f; private var popF = 700f
    private val bars = Array(6) { RotVoice() }
    private val song = Phrase(rng, sr, 10f, 28f, 3, 8, 0.1875f, 0.1875f, 7f)
    private val scale = intArrayOf(53, 57, 60, 65, 67, 69, 72, 74, 77)
    private var at = 4
    private val rv = Reverb(sr, 1.2f).apply { set(0.8f, 0.9f, 5000f, 0.008f, 0.7f) }

    override fun render(l: FloatArray, r: FloatArray, n: Int, wallMs: Long) {
        val dt = n / sr
        a += dt / 1.5f; if (a >= 1f) { a -= 1f; wood.hit(if (beat % 2 == 0) 420f else 380f, 0.07f, 0.001f, 0.12f, -0.5f); beat++ }
        b += dt / 2f; if (b >= 1f) { b -= 1f; wood.hit(610f, 0.05f, 0.0008f, 0.09f, 0.5f); wood.hit(1650f, 0.015f, 0.0005f, 0.10f, 0.5f) }
        var speed = 0f
        if (marble < 0f) { marbleIn -= n; if (marbleIn <= 0) { marble = 0f; joint = 0f; tilt = if (rng.chance(0.5f)) 1f else -1f } }
        else {
            // Down the track: faster and faster, a click at every joint, then into the cup.
            marble += dt / 6f; speed = 0.15f + 0.85f * marble; joint += dt * (1.2f + 9f * marble)
            val p = ((marble * 3f % 2f).let { if (it > 1f) 2f - it else it } * 2f - 1f) * 0.8f * tilt
            if (joint >= 1f) { joint -= 1f; wood.hit(rng.range(1500f, 2300f), 0.012f, 0.0006f, 0.10f + 0.16f * speed, p) }
            if (marble >= 1f) { marble = -1f; marbleIn = sec(rng.range(7f, 22f)); popT = 0f; popF = rng.range(480f, 820f); wood.hit(300f, 0.09f, 0.002f, 0.2f, 0f) }
        }
        roll.set(380f + 500f * speed, 2.5f, sr); roll2.set(1100f + 1500f * speed, 2f, sr)
        if (song.due(n)) { at = (at + rng.int(5) - 2).coerceIn(0, scale.size - 1); bars[song.index % 6].trigger(midiHz(scale[at].toFloat()), 0.5f, 0.05f, rng.bi() * 0.4f, sr) }
        for (i in 0 until n) {
            val w = noise.white()
            wood.step(w)
            var ro = 0f
            if (speed > 0f) { val x = lp.lp(w); roll.process(x); roll2.process(w); ro = (roll.bp * 0.16f + roll2.bp * 0.018f) * speed }
            var po = 0f
            if (popT < 0.08f) { popT += 1f / sr; val u = min(1f, popT / 0.08f); popPh += popF * (0.55f + 1.1f * sqrt(u)) / sr; if (popPh >= 1f) popPh -= 1f; po = Sine.at01(popPh) * (1f - u) * (1f - u) * 0.10f }
            var bl = 0f; var br = 0f
            for (v in bars) if (v.active) { val y = v.next(); bl += y * v.gl; br += y * v.gr }
            l[i] = wood.l * 0.16f + ro + po + bl; r[i] = wood.r * 0.16f + ro * 0.9f + po + br
            sendL[i] = wood.l * 0.08f + po + bl * 0.5f + ro * 0.3f; sendR[i] = wood.r * 0.08f + po + br * 0.5f + ro * 0.3f
        }
        rv.process(sendL, sendR, l, r, n, 0.4f)
        lift(l, r, n, 2.8f)
    }
}

// ---------------------------------------------------------------- BAUHAUS

/** Three tapes of different length: circle, triangle and square repeat at 7, 5 and 8 steps, so the whole never does. */
internal class BauhausAmbient(sr: Float) : AmbientScene(sr) {
    private val loops = arrayOf(IntArray(7), IntArray(5), IntArray(8))
    private val osc = Array(3) { BlepOsc() }
    private val env = FloatArray(3)
    private val hold = FloatArray(3)
    private val decay = floatArrayOf(t60Coef(2.6f, sr), t60Coef(1.5f, sr), t60Coef(0.9f, sr))
    private val ramp = FloatArray(3)
    private val lp = Array(3) { OnePole().apply { set(2200f, sr) } }
    private val level = Array(3) { Drift(rng, 0.15f, 1f, 8f, 22f) }
    private val now = FloatArray(3)
    private var step = 0L
    private var clock = 0f
    private val noise = Noise(rng.nextLong())
    private val room = OnePole().apply { set(260f, sr) }
    private val rv = Reverb(sr, 1.6f).apply { set(1.2f, 1.9f, 5000f, 0.012f, 0.73f) }
    private val echo = Echo(sr, 1f).apply { set(0.375f, 0.5f, 0.34f, 3500f, 0.8f) }
    private val eL = FloatArray(256); private val eR = FloatArray(256)

    init { for (k in 0..2) for (i in loops[k].indices) loops[k][i] = pick(k) }
    private fun pick(k: Int): Int = if (rng.chance(0.42f)) 0 else SCALE[rng.int(SCALE.size)] + 12 * k

    override fun render(l: FloatArray, r: FloatArray, n: Int, wallMs: Long) {
        val dt = n / sr
        clock += dt
        if (clock >= 0.5f) {
            clock -= 0.5f; step++
            for (k in 0..2) {
                val i = (step % loops[k].size).toInt()
                if (rng.chance(0.03f)) loops[k][i] = pick(k)
                val m = loops[k][i]
                if (m > 0) { osc[k].setHz(midiHz(m.toFloat()), sr); hold[k] = env[k] * ramp[k]; env[k] = 1f; ramp[k] = 0f }
            }
        }
        for (k in 0..2) now[k] = level[k].step(dt)
        for (i in 0 until n) {
            for (k in 0..2) if (ramp[k] < 1f) ramp[k] = min(1f, ramp[k] + 1f / (0.012f * sr))
            val a = osc[0].sine() * env[0] * ramp[0] * now[0] * 0.05f
            val b = osc[1].triangle() * env[1] * ramp[1] * now[1] * 0.032f
            val c = lp[2].lp(osc[2].square()) * env[2] * ramp[2] * now[2] * 0.008f
            for (k in 0..2) env[k] *= decay[k]
            val h = room.lp(noise.brown()) * 0.05f
            l[i] = h + a + b * 0.4f + c * 0.7f; r[i] = h + a + b + c * 0.3f
            eL[i] = b * 0.6f + c; eR[i] = c * 0.6f + b
            sendL[i] = a * 0.6f + b * 0.5f; sendR[i] = a * 0.6f + c
        }
        echo.process(eL, eR, l, r, n, 0.5f)
        rv.process(sendL, sendR, l, r, n, 0.4f)
        lift(l, r, n, 2f)
    }
    private companion object { val SCALE = intArrayOf(48, 50, 52, 55, 57, 60, 62) }
}

// ---------------------------------------------------------------- ROSACE

/** An empty cathedral: the air itself, someone holding chords on the organ, the bell outside, doves in the tower. */
internal class RosaceAmbient(sr: Float) : AmbientScene(sr) {
    private class Pipe { val ph = FloatArray(4); var inc = 0f; var g = 0f; var to = 0f; var gl = 0.7f; var gr = 0.7f }
    private val noise = Noise(rng.nextLong())
    private val low = OnePole().apply { set(200f, sr) }
    private val air = Svf().apply { set(700f, 0.5f, sr) }
    private val airLevel = Drift(rng, 0.4f, 1f, 6f, 16f)
    private val pipes = Array(5) { Pipe() }
    private val loud = Drift(rng, -0.5f, 1f, 10f, 26f)
    private var chord = 0
    private var chordIn = sec(3f)
    private val bell = Array(6) { RotVoice() }
    private var bellIn = sec(rng.range(12f, 40f))
    private val dove = Phrase(rng, sr, 14f, 42f, 2, 5, 0.42f, 0.62f, 9f)
    private var dt0 = 1f; private var dLen = 0.3f; private var dph = 0f; private var df = 480f; private var dam = 0f; private var dgl = 0.7f; private var dgr = 0.7f
    private val steps = Pops(sr, 3)
    private val walk = Phrase(rng, sr, 40f, 90f, 6, 14, 0.58f, 0.66f, 25f)
    private val rv = Reverb(sr, 2.6f).apply { set(2.6f, 8.5f, 4200f, 0.06f, 0.77f) }

    override fun render(l: FloatArray, r: FloatArray, n: Int, wallMs: Long) {
        val dt = n / sr
        val al = airLevel.step(dt); val lo = max(0f, loud.step(dt))
        chordIn -= n
        if (chordIn <= 0) {
            chordIn = sec(rng.range(5f, 9f)); chord = (chord + 1 + rng.int(2)) % CHORDS.size
            for (k in 0..4) { val p = pipes[k]; p.inc = midiHz(CHORDS[chord][k].toFloat()) / sr; p.gl = panL(-0.5f + 0.25f * k); p.gr = panR(-0.5f + 0.25f * k) }
        }
        // Between two chords the pipes fall silent for a moment, like hands moving.
        val speak = if (chordIn < sec(0.25f)) 0f else 1f
        for (p in pipes) p.to = lo * lo * speak
        bellIn -= n
        if (bellIn <= 0) { bellIn = sec(rng.range(45f, 110f)); for ((k, m) in PART.withIndex()) bell[k].trigger(196f * m, TIME[k], AMP[k] * 0.05f, 0.5f, sr) }
        if (dove.due(n)) { if (dove.first) { df = rng.range(430f, 540f); val p = rng.bi() * 0.8f; dgl = panL(p); dgr = panR(p) }; dt0 = 0f; dLen = if (dove.index % 3 == 1) 0.42f else 0.24f }
        if (walk.due(n)) { val p = -0.8f + 0.12f * walk.index; steps.hit(1200f, 0.014f, 0.007f, 0.2f, p.coerceIn(-1f, 1f)); steps.hit(130f, 0.06f, 0.004f, 0.5f, p.coerceIn(-1f, 1f)) }
        for (i in 0 until n) {
            air.process(noise.pink())
            val a = low.lp(noise.brown()) * 0.20f + air.bp * 0.022f * al
            var ol = 0f; var or = 0f
            for (p in pipes) {
                p.g += 0.00025f * (p.to - p.g)
                if (p.g < 1e-4f || p.inc == 0f) continue
                var y = 0f
                for (h in 0..3) { var q = p.ph[h] + p.inc * (h + 1); if (q >= 1f) q -= 1f; p.ph[h] = q; y += Sine.at01(q) * RANK[h] }
                y *= p.g * 0.02f; ol += y * p.gl; or += y * p.gr
            }
            var b = 0f
            for (v in bell) if (v.active) b += v.next()
            var d = 0f
            if (dt0 < dLen) {
                val u = dt0 / dLen; dt0 += 1f / sr
                dph += df * (1f + 0.10f * Sine.at01(min(0.499f, u * 0.5f))) / sr; if (dph >= 1f) dph -= 1f
                dam += 21f / sr; if (dam >= 1f) dam -= 1f
                val e = sin(PI_F * u); d = Sine.at01(dph) * e * (0.7f + 0.3f * Sine.at01(dam)) * 0.012f
            }
            steps.step(noise.white())
            l[i] = a + ol * 0.4f + b * 0.15f + d * dgl * 0.4f; r[i] = a + or * 0.4f + b * 0.25f + d * dgr * 0.4f
            sendL[i] = a * 0.1f + ol + b * 0.5f + d * dgl + steps.l * 0.04f; sendR[i] = a * 0.1f + or + b * 0.8f + d * dgr + steps.r * 0.04f
        }
        rv.process(sendL, sendR, l, r, n, 0.7f)
    }
    private companion object {
        val CHORDS = arrayOf(intArrayOf(43, 50, 59, 62, 67), intArrayOf(48, 52, 60, 64, 67), intArrayOf(45, 52, 60, 64, 69), intArrayOf(50, 54, 57, 62, 69), intArrayOf(40, 52, 59, 64, 67))
        val RANK = floatArrayOf(1f, 0.55f, 0.28f, 0.22f)
        val PART = floatArrayOf(0.5f, 1f, 1.189f, 1.5f, 2f, 2.67f); val AMP = floatArrayOf(0.8f, 0.7f, 0.6f, 0.3f, 1f, 0.3f); val TIME = floatArrayOf(9f, 6f, 5f, 3.4f, 3f, 1.6f)
    }
}
