package dev.clockform.clock.audio

import kotlin.math.exp
import kotlin.math.max

/**
 * Stereo reverb: pre-delay → 4 series allpass diffusers → 8-line feedback delay network with a Hadamard mixing
 * matrix, per-line frequency-dependent decay (gain from T60 + one-pole damping) and two slowly modulated lines
 * against metallic ringing. Allocation-free after construction; ~70 flops per sample.
 *
 * [process] ADDS the wet signal into the output arrays, so it can be used in place (out === in) or as a send.
 */
internal class Reverb(private val sr: Float, maxSize: Float = 2.6f) {
    private val baseSec = floatArrayOf(0.0297f, 0.0371f, 0.0411f, 0.0437f, 0.0533f, 0.0599f, 0.0671f, 0.0734f)
    private val modDepth = 0.00025f * sr
    private val lines: Array<FloatArray>
    private val masks = IntArray(8)
    private val lens = IntArray(8)
    private val gains = FloatArray(8)
    private val damp = FloatArray(8)
    private var dampA = 0.5f

    private val apLenBase = floatArrayOf(0.0047f, 0.0036f, 0.0127f, 0.0093f)
    private val ap: Array<FloatArray>
    private val apMask = IntArray(4)
    private val apLen = IntArray(4)
    private var apG = 0.7f

    private val pre: FloatArray
    private val preMask: Int
    private var preLen = 1

    private var w = 0
    private var lfo1 = 0f
    private var lfo2 = 0.37f
    private val lfoInc1 = 0.43f / sr
    private val lfoInc2 = 0.71f / sr
    private var hpZ = 0f
    private val hpA = onePoleCoef(45f, sr)

    init {
        lines = Array(8) { k ->
            val size = pow2(((baseSec[k] * maxSize * sr) + modDepth + 8f).toInt())
            masks[k] = size - 1
            FloatArray(size)
        }
        ap = Array(4) { k ->
            val size = pow2((apLenBase[k] * 1.6f * sr).toInt() + 4)
            apMask[k] = size - 1
            FloatArray(size)
        }
        val ps = pow2((0.12f * sr).toInt() + 4)
        pre = FloatArray(ps)
        preMask = ps - 1
        set(1f, 1.5f, 6000f)
    }

    private fun pow2(n: Int): Int = Integer.highestOneBit(max(n, 2) * 2 - 1)

    /**
     * size 0.3..maxSize scales line lengths (room size), decay = T60 seconds at low/mid frequencies,
     * dampHz = how quickly highs die, preDelay seconds (<= 0.12), diffusion 0..0.8.
     */
    fun set(size: Float, decay: Float, dampHz: Float, preDelay: Float = 0.012f, diffusion: Float = 0.7f) {
        for (k in 0 until 8) {
            val maxLen = lines[k].size - modDepth.toInt() - 4
            lens[k] = (baseSec[k] * size * sr).toInt().coerceIn(16, maxLen)
            gains[k] = exp(-6.9077554f * lens[k] / (max(decay, 0.05f) * sr))
        }
        dampA = onePoleCoef(dampHz, sr)
        for (k in 0 until 4) apLen[k] = (apLenBase[k] * (0.6f + 0.4f * size.coerceAtMost(2.5f)) * sr).toInt().coerceIn(8, ap[k].size - 1)
        apG = diffusion.coerceIn(0f, 0.8f)
        preLen = (preDelay * sr).toInt().coerceIn(1, pre.size - 1)
    }

    fun clear() {
        for (l in lines) l.fill(0f)
        for (a in ap) a.fill(0f)
        pre.fill(0f)
        damp.fill(0f)
        hpZ = 0f
    }

    fun process(inL: FloatArray, inR: FloatArray, outL: FloatArray, outR: FloatArray, n: Int, wet: Float, offset: Int = 0) {
        val l0 = lines[0]; val l1 = lines[1]; val l2 = lines[2]; val l3 = lines[3]
        val l4 = lines[4]; val l5 = lines[5]; val l6 = lines[6]; val l7 = lines[7]
        val m0 = masks[0]; val m1 = masks[1]; val m2 = masks[2]; val m3 = masks[3]
        val m4 = masks[4]; val m5 = masks[5]; val m6 = masks[6]; val m7 = masks[7]
        val g0 = gains[0]; val g1 = gains[1]; val g2 = gains[2]; val g3 = gains[3]
        val g4 = gains[4]; val g5 = gains[5]; val g6 = gains[6]; val g7 = gains[7]
        val da = dampA
        val outScale = wet * 0.42f
        for (s in offset until offset + n) {
            var x = (inL[s] + inR[s]) * 0.5f
            hpZ += hpA * (x - hpZ) + ANTI_DENORMAL
            x -= hpZ
            pre[w and preMask] = x
            x = pre[(w - preLen) and preMask]
            for (k in 0 until 4) {
                val buf = ap[k]; val m = apMask[k]
                val d = buf[(w - apLen[k]) and m]
                val v = x + apG * d
                buf[w and m] = v
                x = d - apG * v
            }

            // Two modulated reads (lines 0 and 5), linear interpolation.
            lfo1 += lfoInc1; if (lfo1 >= 1f) lfo1 -= 1f
            lfo2 += lfoInc2; if (lfo2 >= 1f) lfo2 -= 1f
            val p0 = lens[0] + modDepth * (1f + Sine.at01(lfo1))
            val i0 = p0.toInt(); val f0 = p0 - i0
            val a0 = l0[(w - i0) and m0]; val d0 = a0 + (l0[(w - i0 - 1) and m0] - a0) * f0
            val p5 = lens[5] + modDepth * (1f + Sine.at01(lfo2))
            val i5 = p5.toInt(); val f5 = p5 - i5
            val a5 = l5[(w - i5) and m5]; val d5 = a5 + (l5[(w - i5 - 1) and m5] - a5) * f5
            val d1 = l1[(w - lens[1]) and m1]; val d2 = l2[(w - lens[2]) and m2]
            val d3 = l3[(w - lens[3]) and m3]; val d4 = l4[(w - lens[4]) and m4]
            val d6 = l6[(w - lens[6]) and m6]; val d7 = l7[(w - lens[7]) and m7]

            // Decay + damping per line.
            damp[0] += da * (d0 * g0 - damp[0]) + ANTI_DENORMAL; val s0 = damp[0]
            damp[1] += da * (d1 * g1 - damp[1]) + ANTI_DENORMAL; val s1 = damp[1]
            damp[2] += da * (d2 * g2 - damp[2]) + ANTI_DENORMAL; val s2 = damp[2]
            damp[3] += da * (d3 * g3 - damp[3]) + ANTI_DENORMAL; val s3 = damp[3]
            damp[4] += da * (d4 * g4 - damp[4]) + ANTI_DENORMAL; val s4 = damp[4]
            damp[5] += da * (d5 * g5 - damp[5]) + ANTI_DENORMAL; val s5 = damp[5]
            damp[6] += da * (d6 * g6 - damp[6]) + ANTI_DENORMAL; val s6 = damp[6]
            damp[7] += da * (d7 * g7 - damp[7]) + ANTI_DENORMAL; val s7 = damp[7]

            // 8-point fast Walsh–Hadamard (orthogonal after scaling by 1/sqrt(8)).
            val a0h = s0 + s1; val a1h = s0 - s1; val a2h = s2 + s3; val a3h = s2 - s3
            val a4h = s4 + s5; val a5h = s4 - s5; val a6h = s6 + s7; val a7h = s6 - s7
            val b0 = a0h + a2h; val b2 = a0h - a2h; val b1 = a1h + a3h; val b3 = a1h - a3h
            val b4 = a4h + a6h; val b6 = a4h - a6h; val b5 = a5h + a7h; val b7 = a5h - a7h
            val sc = 0.35355339f
            l0[w and m0] = (b0 + b4) * sc + x
            l1[w and m1] = (b1 + b5) * sc - x
            l2[w and m2] = (b2 + b6) * sc + x
            l3[w and m3] = (b3 + b7) * sc - x
            l4[w and m4] = (b0 - b4) * sc + x
            l5[w and m5] = (b1 - b5) * sc - x
            l6[w and m6] = (b2 - b6) * sc + x
            l7[w and m7] = (b3 - b7) * sc - x

            outL[s] += (d0 - d2 + d4 + d6 - d1 * 0.3f) * outScale
            outR[s] += (d1 + d3 - d5 + d7 - d2 * 0.3f) * outScale
            w++
        }
        w = w and 0xFFFFFF // masks only use low bits; keeps the index from ever overflowing
    }
}

/** Stereo feedback echo with damping in the loop and adjustable ping-pong cross-feed. Adds into outputs. */
internal class Echo(private val sr: Float, maxSec: Float = 1.5f) {
    private val size = Integer.highestOneBit(max((maxSec * sr).toInt(), 2) * 2 - 1)
    private val mask = size - 1
    private val bl = FloatArray(size)
    private val br = FloatArray(size)
    private var w = 0
    private var dl = 1
    private var dr = 1
    private var fb = 0.3f
    private var cross = 0.5f
    private var a = 0.5f
    private var zl = 0f
    private var zr = 0f

    fun set(timeL: Float, timeR: Float, feedback: Float, dampHz: Float, pingPong: Float) {
        dl = (timeL * sr).toInt().coerceIn(1, size - 1)
        dr = (timeR * sr).toInt().coerceIn(1, size - 1)
        fb = feedback.coerceIn(0f, 0.92f)
        a = onePoleCoef(dampHz, sr)
        cross = pingPong.coerceIn(0f, 1f)
    }

    fun clear() { bl.fill(0f); br.fill(0f); zl = 0f; zr = 0f }

    fun process(inL: FloatArray, inR: FloatArray, outL: FloatArray, outR: FloatArray, n: Int, wet: Float, offset: Int = 0) {
        for (s in offset until offset + n) {
            val yl = bl[(w - dl) and mask]
            val yr = br[(w - dr) and mask]
            zl += a * ((yl * (1f - cross) + yr * cross) * fb - zl) + ANTI_DENORMAL
            zr += a * ((yr * (1f - cross) + yl * cross) * fb - zr) + ANTI_DENORMAL
            val x = (inL[s] + inR[s]) * 0.5f
            bl[w and mask] = inL[s] * (1f - cross) + x * cross + zl
            br[w and mask] = inR[s] * (1f - cross) + zr
            outL[s] += yl * wet
            outR[s] += yr * wet
            w = (w + 1) and mask
        }
    }
}
