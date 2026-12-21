package dev.clockform.clock.audio

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min

/**
 * A pre-rendered one-shot: interleaved stereo 16-bit frames at the mixer's sample rate (half the memory of float;
 * peaks are normalised well below full scale, so quantisation noise sits ~90 dB down).
 */
internal class CueSample(val data: ShortArray, val frames: Int) {
    companion object { const val SCALE = 1f / 32767f }
}

/**
 * Offline stereo render buffer used to build cue one-shots on a background thread. Instruments (Instruments.kt)
 * add into it; effects process it in place; [toSample] trims, de-clicks and normalises.
 */
internal class Bus(val sr: Float, seconds: Float) {
    val n = max(64, (seconds * sr).toInt())
    val l = FloatArray(n)
    val r = FloatArray(n)

    fun i(t: Float): Int = (t * sr).toInt()

    fun lowpass(hz: Float, q: Float = 0.707f) {
        val a = Biquad().lowpass(hz, q, sr); val b = Biquad().lowpass(hz, q, sr)
        for (s in 0 until n) { l[s] = a.process(l[s]); r[s] = b.process(r[s]) }
    }

    fun highpass(hz: Float, q: Float = 0.707f) {
        val a = Biquad().highpass(hz, q, sr); val b = Biquad().highpass(hz, q, sr)
        for (s in 0 until n) { l[s] = a.process(l[s]); r[s] = b.process(r[s]) }
    }

    fun peakEq(hz: Float, q: Float, db: Float) {
        val a = Biquad().peak(hz, q, db, sr); val b = Biquad().peak(hz, q, db, sr)
        for (s in 0 until n) { l[s] = a.process(l[s]); r[s] = b.process(r[s]) }
    }

    fun highShelf(hz: Float, db: Float) {
        val a = Biquad().highShelf(hz, db, sr); val b = Biquad().highShelf(hz, db, sr)
        for (s in 0 until n) { l[s] = a.process(l[s]); r[s] = b.process(r[s]) }
    }

    /** Tape-style saturation; [level] is the expected peak so drive is applied relative to it. */
    fun saturate(drive: Float) {
        var pk = 1e-9f
        for (s in 0 until n) pk = max(pk, max(abs(l[s]), abs(r[s])))
        val norm = 1f / pk
        for (s in 0 until n) {
            l[s] = tapeSat(l[s] * norm, drive) * pk
            r[s] = tapeSat(r[s] * norm, drive) * pk
        }
    }

    /** Adds reverb (wet) to the dry signal in place. The reverb is cleared first. */
    fun reverb(rv: Reverb, wet: Float) {
        rv.clear()
        rv.process(l, r, l, r, n, wet)
    }

    /** 80s gated reverb: the wet signal is cut by an envelope that opens at [open] and closes after [hold]. */
    fun gatedReverb(rv: Reverb, wet: Float, open: Float, hold: Float, release: Float = 0.04f) {
        rv.clear()
        val wl = FloatArray(n); val wr = FloatArray(n)
        rv.process(l, r, wl, wr, n, wet)
        val a = i(open); val h = i(open + hold); val e = max(1, i(release))
        for (s in 0 until n) {
            val g = when {
                s < a -> 0f
                s < h -> 1f
                s < h + e -> { val u = (s - h).toFloat() / e; 0.5f + 0.5f * cos(u * PI_F) }
                else -> 0f
            }
            l[s] += wl[s] * g; r[s] += wr[s] * g
        }
    }

    fun echo(e: Echo, wet: Float) {
        e.clear()
        e.process(l, r, l, r, n, wet)
    }

    /** Tape stop: from [from] seconds the playback speed falls to zero over [dur] seconds (pitch and time sag). */
    fun tapeStop(from: Float, dur: Float) {
        val a = i(from).coerceIn(0, n - 1)
        val m = max(1, i(dur))
        val srcL = l.copyOf(); val srcR = r.copyOf()
        var pos = a.toDouble()
        for (s in a until n) {
            val u = (s - a).toFloat() / m
            if (u >= 1f) { l[s] = 0f; r[s] = 0f; continue }
            val ip = pos.toInt()
            if (ip + 1 >= n) { l[s] = 0f; r[s] = 0f; continue }
            val f = (pos - ip).toFloat()
            val fadeTail = if (u > 0.85f) (1f - u) / 0.15f else 1f
            l[s] = (srcL[ip] + (srcL[ip + 1] - srcL[ip]) * f) * fadeTail
            r[s] = (srcR[ip] + (srcR[ip + 1] - srcR[ip]) * f) * fadeTail
            val v = 1f - u
            pos += (v * kotlin.math.sqrt(v)).toDouble()
        }
    }

    /** Multiplies everything after [from] seconds by a cosine fade reaching silence at [to]. */
    fun fadeOut(from: Float, to: Float) {
        val a = i(from).coerceIn(0, n); val b = i(to).coerceIn(a + 1, n)
        for (s in a until n) {
            val g = if (s >= b) 0f else 0.5f + 0.5f * cos((s - a).toFloat() / (b - a) * PI_F)
            l[s] *= g; r[s] *= g
        }
    }

    /**
     * DC-blocks, trims the inaudible tail, fades the last stretch and normalises the peak to [peak].
     */
    fun toSample(peak: Float): CueSample {
        // DC blocker (one-pole HP ~12 Hz).
        val a = onePoleCoef(12f, sr)
        var zl = 0f; var zr = 0f
        var pk = 0f
        for (s in 0 until n) {
            zl += a * (l[s] - zl); zr += a * (r[s] - zr)
            l[s] -= zl; r[s] -= zr
            if (l[s].isNaN()) l[s] = 0f
            if (r[s].isNaN()) r[s] = 0f
            pk = max(pk, max(abs(l[s]), abs(r[s])))
        }
        if (pk < 1e-7f) return CueSample(ShortArray(2 * 64), 64)
        val floor = pk * 8e-4f // -62 dB below the peak: inaudible at UI levels
        var last = n - 1
        while (last > 64 && abs(l[last]) < floor && abs(r[last]) < floor) last--
        val frames = min(n, last + 1 + i(0.01f))
        val fade = min(i(0.3f), max(i(0.005f), frames / 7))
        val g = peak / pk
        val out = ShortArray(frames * 2)
        val fadeStart = frames - fade
        val fadeIn = 8
        for (s in 0 until frames) {
            var e = g
            if (s >= fadeStart) e *= 0.5f + 0.5f * cos((s - fadeStart).toFloat() / fade * PI_F)
            if (s < fadeIn) e *= s.toFloat() / fadeIn
            out[2 * s] = (l[s] * e * 32767f).toInt().coerceIn(-32767, 32767).toShort()
            out[2 * s + 1] = (r[s] * e * 32767f).toInt().coerceIn(-32767, 32767).toShort()
        }
        return CueSample(out, frames)
    }
}
