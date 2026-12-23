package dev.clockform.clock.audio

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tan

// Small, allocation-free DSP toolkit. Everything is float, sample rate passed explicitly (the mixer runs at the
// device's native output rate so the low-latency path is used). Nothing here touches Android.

internal const val TWO_PI = 6.2831855f
internal const val PI_F = 3.1415927f
internal const val HALF_PI = 1.5707964f

/** Added inside feedback paths so recursive state never decays into denormals. Inaudible (-400 dB). */
internal const val ANTI_DENORMAL = 1e-20f

internal fun midiHz(m: Float): Float = 440f * 2f.pow((m - 69f) / 12f)
internal fun dbToGain(db: Float): Float = 10f.pow(db / 20f)
internal fun clamp01(x: Float): Float = if (x < 0f) 0f else if (x > 1f) 1f else x
internal fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
internal fun smoothstep(e0: Float, e1: Float, x: Float): Float {
    val t = clamp01((x - e0) / (e1 - e0))
    return t * t * (3f - 2f * t)
}

/** Per-sample multiplier that decays by 60 dB in [t60] seconds. */
internal fun t60Coef(t60: Float, sr: Float): Float = exp(-6.9077554f / (max(t60, 1e-4f) * sr))

/** One-pole smoothing coefficient for a cutoff of [hz]. */
internal fun onePoleCoef(hz: Float, sr: Float): Float = 1f - exp(-TWO_PI * min(hz, sr * 0.49f) / sr)

/** Equal-power pan, p in -1..1. Centre = 0.7071 per side. */
internal fun panL(p: Float): Float = cos((p.coerceIn(-1f, 1f) + 1f) * (PI_F / 4f))
internal fun panR(p: Float): Float = sin((p.coerceIn(-1f, 1f) + 1f) * (PI_F / 4f))

/** Smooth saturating clip (Padé tanh), unity slope at 0, reaches exactly ±1 at ±3 with zero slope. */
internal fun softClip(x: Float): Float {
    val c = if (x < -3f) -3f else if (x > 3f) 3f else x
    return c * (27f + c * c) / (27f + 9f * c * c)
}

/** Transparent below 0.7, then a smooth knee that never exceeds ±1 (slope-continuous at the knee). */
internal fun kneeClip(x: Float): Float {
    val ax = abs(x)
    if (ax <= 0.7f) return x
    val y = 0.7f + 0.3f * softClip((ax - 0.7f) / 0.3f)
    return if (x < 0f) -y else y
}

/** Tape-like saturation: gentle asymmetry adds even harmonics, normalised so small signals pass at unity. */
internal fun tapeSat(x: Float, drive: Float): Float {
    val d = max(drive, 0.01f)
    return softClip(x * d + 0.08f * x * x * d) / d
}

/** Raised-cosine window value for t in 0..1. */
internal fun hann(t: Float): Float = if (t <= 0f || t >= 1f) 0f else 0.5f - 0.5f * Sine.cos01(t)

/** Table sine: 4096 points + linear interpolation (error < 3e-7, ~ -130 dB). Phase in cycles. */
internal object Sine {
    private const val N = 4096
    private const val MASK = N - 1
    private val table = FloatArray(N + 1) { sin(it * (2.0 * Math.PI / N)).toFloat() }

    /** sin(2π·p) for any p. */
    fun of(p: Float): Float = at01(p - floor(p))

    /** sin(2π·p) for p in [0, 1). */
    fun at01(p: Float): Float {
        val x = p * N
        val i = x.toInt()
        val f = x - i
        val j = i and MASK
        val a = table[j]
        return a + (table[j + 1] - a) * f
    }

    /** cos(2π·p) for p in [0, 1). */
    fun cos01(p: Float): Float {
        var q = p + 0.25f
        if (q >= 1f) q -= 1f
        return at01(q)
    }
}

/** Where chance comes from: the clock, so that no evening sounds like the last; for tests a fixed row of numbers per thread. */
internal object Seeds {
    private val fixed = ThreadLocal<Long>()
    fun fix(seed: Long) = fixed.set(seed)
    fun next(): Long { val s = fixed.get() ?: return System.nanoTime(); fixed.set(s * 6364136223846793005L + 1442695040888963407L); return s }
}

/** xorshift64* — fast, decent quality, deterministic per seed. Not thread-safe: one per thread/engine. */
internal class Rng(seed: Long = Seeds.next()) {
    private var s: Long = (seed xor 0x5DEECE66DL).let { if (it == 0L) 0x2545F4914F6CDD1DL else it }

    fun nextLong(): Long {
        var x = s
        x = x xor (x ushr 12)
        x = x xor (x shl 25)
        x = x xor (x ushr 27)
        s = x
        return x * 0x2545F4914F6CDD1DL
    }

    /** Uniform [0, 1). */
    fun next(): Float = (nextLong() ushr 40).toInt() * (1f / 16777216f)

    /** Uniform [-1, 1). */
    fun bi(): Float = next() * 2f - 1f
    fun range(a: Float, b: Float): Float = a + (b - a) * next()
    fun int(n: Int): Int = if (n <= 1) 0 else ((nextLong() ushr 33) % n).toInt()
    fun chance(p: Float): Boolean = next() < p

    /** Approximately normal (Irwin–Hall of 4), unit variance. */
    fun gauss(): Float = (next() + next() + next() + next() - 2f) * 1.7320508f
}

/** One-pole lowpass / highpass. */
internal class OnePole {
    var a = 1f
    var z = 0f
    fun set(hz: Float, sr: Float) { a = onePoleCoef(hz, sr) }
    fun lp(x: Float): Float { z += a * (x - z) + ANTI_DENORMAL; return z }
    fun hp(x: Float): Float = x - lp(x)
    fun reset() { z = 0f }
}

/** RBJ biquad, transposed direct form II. */
internal class Biquad {
    private var b0 = 1f; private var b1 = 0f; private var b2 = 0f; private var a1 = 0f; private var a2 = 0f
    private var z1 = 0f; private var z2 = 0f

    fun process(x: Float): Float {
        val y = b0 * x + z1
        z1 = b1 * x - a1 * y + z2
        z2 = b2 * x - a2 * y + ANTI_DENORMAL
        return y
    }

    fun reset() { z1 = 0f; z2 = 0f }

    private fun setN(nb0: Float, nb1: Float, nb2: Float, na0: Float, na1: Float, na2: Float) {
        val inv = 1f / na0
        b0 = nb0 * inv; b1 = nb1 * inv; b2 = nb2 * inv; a1 = na1 * inv; a2 = na2 * inv
    }

    private fun w(hz: Float, sr: Float) = TWO_PI * hz.coerceIn(5f, sr * 0.49f) / sr

    fun lowpass(hz: Float, q: Float, sr: Float): Biquad {
        val w = w(hz, sr); val c = cos(w); val al = sin(w) / (2f * q)
        setN((1f - c) / 2f, 1f - c, (1f - c) / 2f, 1f + al, -2f * c, 1f - al); return this
    }

    fun highpass(hz: Float, q: Float, sr: Float): Biquad {
        val w = w(hz, sr); val c = cos(w); val al = sin(w) / (2f * q)
        setN((1f + c) / 2f, -(1f + c), (1f + c) / 2f, 1f + al, -2f * c, 1f - al); return this
    }

    /** Band-pass, 0 dB peak gain. */
    fun bandpass(hz: Float, q: Float, sr: Float): Biquad {
        val w = w(hz, sr); val c = cos(w); val al = sin(w) / (2f * q)
        setN(al, 0f, -al, 1f + al, -2f * c, 1f - al); return this
    }

    fun peak(hz: Float, q: Float, gainDb: Float, sr: Float): Biquad {
        val a = 10f.pow(gainDb / 40f); val w = w(hz, sr); val c = cos(w); val al = sin(w) / (2f * q)
        setN(1f + al * a, -2f * c, 1f - al * a, 1f + al / a, -2f * c, 1f - al / a); return this
    }

    fun lowShelf(hz: Float, gainDb: Float, sr: Float): Biquad {
        val a = 10f.pow(gainDb / 40f); val w = w(hz, sr); val c = cos(w); val s = sin(w)
        val al = s / 2f * 1.4142135f; val sa = 2f * kotlin.math.sqrt(a) * al
        setN(a * ((a + 1f) - (a - 1f) * c + sa), 2f * a * ((a - 1f) - (a + 1f) * c), a * ((a + 1f) - (a - 1f) * c - sa),
            (a + 1f) + (a - 1f) * c + sa, -2f * ((a - 1f) + (a + 1f) * c), (a + 1f) + (a - 1f) * c - sa)
        return this
    }

    fun highShelf(hz: Float, gainDb: Float, sr: Float): Biquad {
        val a = 10f.pow(gainDb / 40f); val w = w(hz, sr); val c = cos(w); val s = sin(w)
        val al = s / 2f * 1.4142135f; val sa = 2f * kotlin.math.sqrt(a) * al
        setN(a * ((a + 1f) + (a - 1f) * c + sa), -2f * a * ((a - 1f) + (a + 1f) * c), a * ((a + 1f) + (a - 1f) * c - sa),
            (a + 1f) - (a - 1f) * c + sa, 2f * ((a - 1f) - (a + 1f) * c), (a + 1f) - (a - 1f) * c - sa)
        return this
    }
}

/**
 * Zero-delay-feedback state-variable filter (Simper/Cytomic). Stable under fast modulation; call [set] at control
 * rate (every 16–64 samples), not per sample, in real-time code (it calls tan).
 */
internal class Svf {
    private var a1 = 0f; private var a2 = 0f; private var a3 = 0f; private var k = 1.4f
    private var ic1 = 0f; private var ic2 = 0f
    var lp = 0f; private set
    var bp = 0f; private set
    var hp = 0f; private set

    fun set(hz: Float, q: Float, sr: Float) {
        val g = tan(PI_F * hz.coerceIn(10f, sr * 0.47f) / sr)
        k = 1f / max(q, 0.05f)
        a1 = 1f / (1f + g * (g + k)); a2 = g * a1; a3 = g * a2
    }

    /** Returns the lowpass output; [bp] and [hp] are updated too. */
    fun process(v0: Float): Float {
        val v3 = v0 - ic2
        val v1 = a1 * ic1 + a2 * v3
        val v2 = ic2 + a2 * ic1 + a3 * v3
        ic1 = 2f * v1 - ic1 + ANTI_DENORMAL
        ic2 = 2f * v2 - ic2 + ANTI_DENORMAL
        lp = v2; bp = v1; hp = v0 - k * v1 - v2
        return v2
    }

    fun reset() { ic1 = 0f; ic2 = 0f }
}

/** PolyBLEP oscillator: alias-suppressed saw / square plus a pure table sine. */
internal class BlepOsc {
    var phase = 0f
    var inc = 0f
    private var tri = 0f

    fun setHz(hz: Float, sr: Float) { inc = min(hz / sr, 0.45f) }

    private fun blep(t: Float, dt: Float): Float = when {
        t < dt -> { val x = t / dt; x + x - x * x - 1f }
        t > 1f - dt -> { val x = (t - 1f) / dt; x * x + x + x + 1f }
        else -> 0f
    }

    private fun advance(): Float {
        val t = phase
        phase += inc
        if (phase >= 1f) phase -= 1f
        return t
    }

    fun saw(): Float {
        val t = advance()
        return 2f * t - 1f - blep(t, inc)
    }

    fun square(): Float {
        val t = advance()
        var y = if (t < 0.5f) 1f else -1f
        y += blep(t, inc)
        var t2 = t + 0.5f
        if (t2 >= 1f) t2 -= 1f
        y -= blep(t2, inc)
        return y
    }

    /** Band-limited triangle from an integrated BLEP square (leaky, so no DC wander). */
    fun triangle(): Float {
        val sq = square()
        tri = tri * 0.9995f + 4f * inc * sq
        return tri
    }

    fun sine(): Float = Sine.at01(advance())
}

/** White / pink noise (Paul Kellet's economy pink filter). */
internal class Noise(seed: Long = Seeds.next()) {
    private val rng = Rng(seed)
    private var b0 = 0f; private var b1 = 0f; private var b2 = 0f
    private var br = 0f

    fun white(): Float = rng.bi()

    fun pink(): Float {
        val w = rng.bi()
        b0 = 0.99765f * b0 + w * 0.0990460f
        b1 = 0.96300f * b1 + w * 0.2965164f
        b2 = 0.57000f * b2 + w * 1.0526913f
        return (b0 + b1 + b2 + w * 0.1848f) * 0.22f
    }

    /** Brown (integrated, leaky) noise, roughly unit-ish level. */
    fun brown(): Float {
        br = br * 0.996f + rng.bi() * 0.06f
        return br * 1.6f
    }
}

/** Power-of-two circular delay line with integer and fractional reads. */
internal class DelayLine(maxSamples: Int) {
    private val size = Integer.highestOneBit(max(maxSamples, 2) * 2 - 1).coerceAtLeast(4)
    private val buf = FloatArray(size)
    private val mask = size - 1
    private var w = 0

    fun write(x: Float) { buf[w] = x; w = (w + 1) and mask }

    /** Sample written [d] samples ago (d >= 1). */
    fun read(d: Int): Float = buf[(w - d) and mask]

    fun readFrac(d: Float): Float {
        val i = d.toInt()
        val f = d - i
        val a = buf[(w - i) and mask]
        val b = buf[(w - i - 1) and mask]
        return a + (b - a) * f
    }

    fun clear() { buf.fill(0f) }
}

/**
 * Two-pole resonator (one mode). An impulse of 1 produces a decaying sine of amplitude ~1.
 * Cheap enough for real-time modal clicks, drops and bells.
 */
internal class Reson {
    private var b1 = 0f; private var b2 = 0f; private var g = 0f
    private var y1 = 0f; private var y2 = 0f

    fun set(hz: Float, t60: Float, sr: Float) {
        val r = t60Coef(t60, sr)
        val w = TWO_PI * min(hz, sr * 0.45f) / sr
        b1 = 2f * r * cos(w); b2 = -r * r; g = sin(w)
    }

    fun process(x: Float): Float {
        val y = g * x + b1 * y1 + b2 * y2
        y2 = y1; y1 = y + ANTI_DENORMAL
        return y
    }

    fun energy(): Float = abs(y1) + abs(y2)
    fun reset() { y1 = 0f; y2 = 0f }
}

/** Linear-attack, exponential decay/release ADSR (click-free: attack starts from the current level). */
internal class Adsr(private val sr: Float) {
    private var stage = 0 // 0 idle, 1 attack, 2 decay/sustain, 3 release
    var value = 0f; private set
    private var aInc = 0f; private var dCoef = 0f; private var rCoef = 0f; private var sustain = 0f

    fun set(attack: Float, decay: Float, sustain: Float, release: Float) {
        aInc = 1f / max(attack * sr, 1f)
        dCoef = t60Coef(decay, sr)
        rCoef = t60Coef(release, sr)
        this.sustain = sustain
    }

    fun gateOn() { stage = 1 }
    fun gateOff() { if (stage != 0) stage = 3 }
    val active: Boolean get() = stage != 0

    fun next(): Float {
        when (stage) {
            1 -> { value += aInc; if (value >= 1f) { value = 1f; stage = 2 } }
            2 -> value = sustain + (value - sustain) * dCoef
            3 -> { value *= rCoef; if (value < 1e-5f) { value = 0f; stage = 0 } }
        }
        return value
    }
}

/** Linear parameter ramp for click-free gain changes at block rate. */
internal class Smoothed(initial: Float = 0f) {
    var current = initial; private set
    var target = initial
    /** Advance towards target by at most [maxStep]; returns the new value. */
    fun step(maxStep: Float): Float {
        val d = target - current
        current = if (abs(d) <= maxStep) target else current + if (d > 0f) maxStep else -maxStep
        return current
    }
    fun snap(v: Float) { current = v; target = v }
}

/**
 * Peak limiter (instant attack, smooth release) followed by a soft clip safety. Works on separate L/R arrays.
 * NaN/Inf from any upstream bug are replaced by silence so the device never receives garbage.
 */
internal class Limiter(sr: Float, private val ceiling: Float = 0.89f, releaseSec: Float = 0.15f) {
    private val rel = t60Coef(releaseSec, sr)
    private var gain = 1f

    fun process(l: FloatArray, r: FloatArray, n: Int) {
        for (i in 0 until n) {
            var a = l[i]; var b = r[i]
            if (a.isNaN() || a.isInfinite()) a = 0f
            if (b.isNaN() || b.isInfinite()) b = 0f
            val peak = max(abs(a), abs(b))
            val target = if (peak > ceiling) ceiling / peak else 1f
            gain = if (target < gain) target else target + (gain - target) * rel
            l[i] = kneeClip(a * gain)
            r[i] = kneeClip(b * gain)
        }
    }
}
