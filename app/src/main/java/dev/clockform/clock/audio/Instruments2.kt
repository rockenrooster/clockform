package dev.clockform.clock.audio

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

// The offline instruments of the ten newer worlds. Same conventions as Instruments.kt: each adds one gesture into a Bus.

/** Rises over [a] of its length, falls over the rest; both raised cosines. */
private fun arch(u: Float, a: Float): Float =
    if (u < a) { val v = sin(u / a * HALF_PI); v * v } else { val v = cos((u - a) / (1f - a) * HALF_PI); v * v }

/**
 * Plucked string (extended Karplus-Strong). [bright] 0..1 how slowly the highs die, [pick] where along the string it is
 * plucked, [sharp] how far a hard pluck starts above its pitch.
 */
internal fun Bus.string(
    t: Float, f: Float, vel: Float, pan: Float, rng: Rng, decay: Float = 2.5f, bright: Float = 0.6f, pick: Float = 0.13f, sharp: Float = 0.004f,
) {
    val start = i(t)
    if (start < 0 || start >= n || vel <= 0f) return
    val len = min(n - start, (decay * 1.2f * sr).toInt())
    val a = lerp(0.3f, 0.97f, bright)
    val period = sr / f
    val d0 = max(3f, period - (1f - a) / a)
    val line = DelayLine(period.toInt() + 16)
    val g = 10f.pow(-3f * period / (sr * decay))
    val burst = period.toInt().coerceAtLeast(8)
    val soft = OnePole().apply { set(1200f + 9000f * bright, sr) }
    val exc = FloatArray(burst) { soft.lp(rng.bi()) }
    val comb = (period * pick).toInt().coerceAtLeast(1)
    var z = 0f
    val gl = panL(pan) * vel; val gr = panR(pan) * vel
    for (j in 0 until len) {
        val y = line.readFrac(d0 * (1f - sharp * exp(-j / (0.045f * sr))))
        z += a * (y - z)
        var x = 0f
        if (j < burst + comb) { if (j < burst) x += exc[j]; if (j >= comb) x -= exc[j - comb] }
        val o = z * g + x * 1.05f + ANTI_DENORMAL
        line.write(o)
        l[start + j] += o * gl; r[start + j] += o * gr
    }
}

/** Breathy bamboo flute: a tone that scoops up to its pitch, late vibrato, air around the note. */
internal fun Bus.flute(t: Float, f: Float, dur: Float, vel: Float, pan: Float, rng: Rng, breath: Float = 0.35f) {
    val start = i(t)
    if (start < 0 || start >= n) return
    val len = min(n - start, (dur * sr).toInt())
    val air = Svf(); val nz = Noise(rng.nextLong())
    val gl = panL(pan) * vel; val gr = panR(pan) * vel
    var ph = rng.next(); var vib = 0f
    for (j in 0 until len) {
        val u = j.toFloat() / len; val tt = j / sr
        vib += 4.7f / sr; if (vib >= 1f) vib -= 1f
        val fm = f * (1f - 0.055f * exp(-tt / 0.07f)) * (1f + 0.008f * Sine.at01(vib) * smoothstep(0.25f, 0.6f, u))
        ph += fm / sr; if (ph >= 1f) ph -= 1f
        if ((j and 31) == 0) air.set(fm * 1.5f, 1.6f, sr)
        air.process(nz.white())
        val env = arch(u, 0.16f)
        val p2 = ph * 2f; val p3 = ph * 3f
        val y = (Sine.at01(ph) + 0.22f * Sine.at01(p2 - p2.toInt()) + 0.10f * Sine.at01(p3 - p3.toInt()) + air.bp * breath * (0.6f + 1.6f * exp(-tt / 0.05f))) * env
        l[start + j] += y * gl; r[start + j] += y * gr
    }
}

/** Voices singing an open vowel: every note by two singers with their own vibrato, partials shaped by the vowel's formants. */
internal fun Bus.choir(t: Float, freqs: FloatArray, dur: Float, gain: Float, rng: Rng, attack: Float = 0.3f, dark: Float = 0.4f) {
    val start = i(t)
    if (start < 0 || start >= n) return
    val len = min(n - start, (dur * sr).toInt())
    val f1 = lerp(780f, 430f, dark); val f2 = lerp(1180f, 820f, dark)
    val env = FloatArray(len) { arch(it.toFloat() / len, attack) }
    for ((k, f) in freqs.withIndex()) for (s in 0..1) {
        val fs = f * (1f + 0.0028f * (s * 2 - 1) + 0.001f * rng.bi())
        val count = min(24, (3600f / fs).toInt()).coerceAtLeast(1)
        val amp = FloatArray(count) { p ->
            val h = fs * (p + 1)
            fun formant(c: Float, w: Float, g: Float) = g / (1f + ((h - c) / w).let { it * it })
            (formant(f1, 110f, 1f) + formant(f2, 140f, 0.55f) + formant(2750f, 260f, 0.16f) + 0.05f) / (1f + 0.10f * p)
        }
        val pan = if (freqs.size > 1) -0.7f + 1.4f * k / (freqs.size - 1) + 0.22f * (s * 2 - 1) else 0.5f * (s * 2 - 1)
        val gl = panL(pan) * gain * 0.16f; val gr = panR(pan) * gain * 0.16f
        var ph = rng.next(); var vib = rng.next(); val vr = rng.range(4.6f, 5.6f)
        for (j in 0 until len) {
            vib += vr / sr; if (vib >= 1f) vib -= 1f
            ph += fs * (1f + 0.006f * Sine.at01(vib)) / sr; if (ph >= 1f) ph -= 1f
            var y = 0f
            for (p in 0 until count) y += Sine.of(ph * (p + 1)) * amp[p]
            y *= env[j]
            l[start + j] += y * gl; r[start + j] += y * gr
        }
    }
}

/** Flue pipes: a principal chorus with a short chiff, no vibrato, a release like a closing pallet. */
internal fun Bus.organ(t: Float, freqs: FloatArray, dur: Float, gain: Float, rng: Rng, attack: Float = 0.06f, release: Float = 0.25f, full: Float = 1f) {
    val start = i(t)
    if (start < 0 || start >= n) return
    val len = min(n - start, ((dur + release) * sr).toInt())
    val held = (dur * sr).toInt(); val rel = release * sr; val atk = attack * sr
    val stops = fa(1f, 0.62f, 0.34f, 0.30f, 0.10f, 0.16f, 0.05f, 0.13f)
    for ((k, f) in freqs.withIndex()) {
        val pan = if (freqs.size > 1) -0.55f + 1.1f * k / (freqs.size - 1) else 0f
        val gl = panL(pan) * gain * 0.2f; val gr = panR(pan) * gain * 0.2f
        for ((s, a) in stops.withIndex()) {
            val h = f * (s + 1) * (1f + 0.0009f * rng.bi())
            if (h > sr * 0.42f) continue
            val amp = if (s == 0) a else a * full
            var ph = rng.next(); val inc = h / sr
            // The higher ranks speak a little sooner.
            val at = atk * (1f - 0.06f * s)
            for (j in 0 until len) {
                val e = (if (j < at) 0.5f - 0.5f * cos(PI_F * j / at) else 1f) * (if (j > held) { val u = min(1f, (j - held) / rel); 0.5f + 0.5f * cos(PI_F * u) } else 1f)
                val y = Sine.at01(ph) * amp * e
                ph += inc; if (ph >= 1f) ph -= 1f
                l[start + j] += y * gl; r[start + j] += y * gr
            }
        }
        noiseBurst(t, 0.05f, rng, f * 2f, f * 7f, 0.02f * gain * full, pan, shape = 2f, attack = 0.012f)
    }
}

/** Electric piano: a tine struck by felt, the pickup's bite while it is loud. */
internal fun Bus.epiano(t: Float, f: Float, vel: Float, pan: Float, decay: Float = 2.2f) {
    fm(t, f, 1f, 1.5f * vel, decay, 0.42f * vel, pan, indexDecay = 0.4f, attack = 0.002f)
    fm(t, f * 1.0012f, 1f, 0.5f, decay * 0.9f, 0.2f * vel, -pan, indexDecay = 0.3f, attack = 0.003f)
    fm(t, f * 2f, 7f, 0.5f, 0.35f, 0.07f * vel, pan, indexDecay = 0.05f, attack = 0.0006f)
}

/** Volume tremolo, left and right in turn. */
internal fun Bus.tremolo(rate: Float, depth: Float) {
    var ph = 0f
    for (s in 0 until n) {
        val y = Sine.at01(ph) * depth
        ph += rate / sr; if (ph >= 1f) ph -= 1f
        l[s] *= 1f - depth + y; r[s] *= 1f - depth - y
    }
}

/** One leaf of a split-flap: it lets go, turns, and slaps onto the stack. */
internal fun Bus.flap(t: Float, vel: Float, pan: Float, rng: Rng, pitch: Float = 1f) {
    noiseBurst(t, 0.0008f, rng, 2400f, 9500f, 0.26f * vel, pan)
    val s = t + rng.range(0.008f, 0.013f)
    noiseBurst(s, 0.0055f, rng, 750f, 5600f, 0.55f * vel, pan, shape = 3f)
    modes(s, 1160f * pitch * (1f + 0.06f * rng.bi()), fa(1f, 1.83f, 2.94f), fa(1f, 0.6f, 0.35f), fa(0.02f, 0.012f, 0.007f), 0.40f * vel, pan)
    thump(s, 205f * pitch, 0.24f * vel, pan, decay = 0.03f, drop = 1.4f)
}

/** Many leaves turning, slowing down ([slow] > 1) towards the last one at [t] + [dur]. */
internal fun Bus.flutter(t: Float, dur: Float, count: Int, vel: Float, rng: Rng, width: Float = 0.7f, slow: Float = 1.6f) {
    for (k in 0 until count) {
        val u = (k + 1f) / count
        flap(t + dur * u.pow(slow), vel * rng.range(0.55f, 1f) * (0.6f + 0.4f * u), rng.bi() * width, rng, rng.range(0.85f, 1.2f))
    }
}

/** A small relay: the armature lands, the contacts bounce. */
internal fun Bus.relay(t: Float, vel: Float, pan: Float, rng: Rng, pitch: Float = 1f) {
    noiseBurst(t, 0.0009f, rng, 1500f, 12000f, 0.5f * vel, pan)
    modes(t, 2350f * pitch * (1f + 0.02f * rng.bi()), fa(1f, 1.72f, 2.61f), fa(1f, 0.6f, 0.3f), fa(0.024f, 0.015f, 0.009f), 0.3f * vel, pan)
    modes(t, 310f * pitch, fa(1f, 2.3f), fa(1f, 0.4f), fa(0.04f, 0.02f), 0.34f * vel, pan)
    val b = t + rng.range(0.0038f, 0.0055f)
    noiseBurst(b, 0.0005f, rng, 3000f, 13000f, 0.2f * vel, pan)
    modes(b, 3900f * pitch, fa(1f, 1.4f), fa(1f, 0.4f), fa(0.012f, 0.008f), 0.10f * vel, pan)
}

/** Gas striking in a tube: mains buzz that flickers, then holds. */
internal fun Bus.ignite(t: Float, dur: Float, vel: Float, pan: Float, rng: Rng, mains: Float = 100f) {
    val start = i(t)
    if (start < 0 || start >= n) return
    val len = min(n - start, (dur * sr).toInt())
    val gl = panL(pan) * vel; val gr = panR(pan) * vel
    var ph = 0f; var gate = 1f; var g = 0f
    val bp = Svf().apply { set(1500f, 0.9f, sr) }
    for (j in 0 until len) {
        val u = j.toFloat() / len
        if (j % 480 == 0) gate = if (u < 0.35f && rng.chance(0.45f)) 0.12f else 1f
        g += 0.02f * (gate - g)
        ph += mains / sr; if (ph >= 1f) ph -= 1f
        // A clipped sine: the lamp conducts only near the peaks of the mains.
        val s = Sine.at01(ph); val x = max(0f, abs(s) - 0.72f) * 3.5f * (if (s > 0f) 1f else -1f)
        bp.process(x + 0.02f * rng.bi())
        val y = (bp.bp * 1.2f + x * 0.12f) * g * arch(u, 0.05f)
        l[start + j] += y * gl; r[start + j] += y * gr
    }
}

/** A loaded brush drawn over paper: broad bristle noise, broken up as it dries. */
internal fun Bus.brush(t: Float, dur: Float, vel: Float, pan0: Float, pan1: Float, rng: Rng, dry: Float = 0.6f, hz: Float = 1500f) {
    val start = i(t)
    if (start < 0 || start >= n) return
    val len = min(n - start, (dur * sr).toInt())
    val f = Svf(); val low = OnePole().apply { set(420f, sr) }; val nz = Noise(rng.nextLong())
    val grain = OnePole().apply { set(90f, sr) }
    for (j in 0 until len) {
        val u = j.toFloat() / len
        if ((j and 31) == 0) f.set(hz * (1f + 1.4f * u), 0.55f, sr)
        val g = 1f - dry * u + dry * u * (grain.lp(rng.bi()) * 26f).coerceIn(-1f, 1f).let { it * it } * 2f
        val x = nz.pink()
        f.process(x)
        val y = (f.bp * 0.9f + low.lp(x) * 0.5f) * arch(u, 0.14f) * g * vel
        val p = lerp(pan0, pan1, u)
        l[start + j] += y * panL(p); r[start + j] += y * panR(p)
    }
}

/** Hardwood block or temple block. */
internal fun Bus.block(t: Float, f: Float, vel: Float, pan: Float, rng: Rng, decay: Float = 1f) {
    modes(t, f * (1f + 0.008f * rng.bi()), fa(1f, 2.71f, 5.15f), fa(1f, 0.32f, 0.12f), fa(0.10f * decay, 0.045f * decay, 0.02f), 0.55f * vel, pan)
    noiseBurst(t, 0.0012f, rng, 800f, 7000f, 0.25f * vel, pan)
}

/** The hollow knock of a bamboo spout falling back on its stone. */
internal fun Bus.bamboo(t: Float, vel: Float, pan: Float, rng: Rng, f: Float = 360f) {
    modes(t, f * (1f + 0.02f * rng.bi()), fa(1f, 2.03f, 3.12f, 4.7f), fa(1f, 0.5f, 0.3f, 0.12f), fa(0.16f, 0.08f, 0.05f, 0.03f), 0.55f * vel, pan)
    noiseBurst(t, 0.004f, rng, 300f, 3200f, 0.35f * vel, pan, shape = 3f)
    thump(t, 120f, 0.3f * vel, pan, decay = 0.06f, drop = 1.5f)
}

/** Lake ice: a crack far away arrives highest frequencies first ("pew"). */
internal fun Bus.icePew(t: Float, vel: Float, pan: Float, rng: Rng, top: Float = 6500f, bottom: Float = 260f, dur: Float = 0.4f) {
    val start = i(t)
    if (start < 0 || start >= n) return
    val len = min(n - start, (dur * 1.6f * sr).toInt())
    val q = sqrt(min(top, sr * 0.4f) / bottom)
    val t0 = dur / (q - 1f); val c = bottom * (dur + t0) * (dur + t0)
    val gl = panL(pan) * vel; val gr = panR(pan) * vel
    var ph = 0f
    for (j in 0 until len) {
        val tt = j / sr
        val f = c / ((tt + t0) * (tt + t0))
        ph += f / sr; if (ph >= 1f) ph -= 1f
        val y = Sine.at01(ph) * exp(-tt * 5.5f / dur) * min(1f, j / (0.0008f * sr))
        l[start + j] += y * gl; r[start + j] += y * gr
    }
    noiseBurst(t, 0.0015f, rng, 3000f, 14000f, 0.25f * vel, pan)
}

/** Paper moving: a cloud of tiny creaks, [density] per second. */
internal fun Bus.rustle(t: Float, dur: Float, vel: Float, rng: Rng, density: Float = 260f, pan0: Float = -0.4f, pan1: Float = 0.4f, low: Float = 900f) {
    var at = 0f
    while (at < dur) {
        val u = at / dur
        noiseBurst(t + at, rng.range(0.0006f, 0.0042f), rng, low * rng.range(0.8f, 2.4f), rng.range(4500f, 13000f), vel * arch(u, 0.35f) * rng.next().pow(1.6f) * 0.8f, (lerp(pan0, pan1, u) + 0.35f * rng.bi()).coerceIn(-1f, 1f), shape = 2f)
        at += -kotlin.math.ln(max(1e-4f, rng.next())) / density
    }
}

/** Scissors: the blades slide, meet, and the cut drops. */
internal fun Bus.snip(t: Float, vel: Float, pan: Float, rng: Rng) {
    whoosh(t, 0.055f, 4200f, 7800f, 2.2f, 0.5f * vel, pan, pan, rng, peak = 0.85f)
    val c = t + 0.05f
    noiseBurst(c, 0.0008f, rng, 3000f, 15000f, 0.5f * vel, pan)
    modes(c, 4650f * (1f + 0.03f * rng.bi()), fa(1f, 1.43f, 1.97f), fa(1f, 0.6f, 0.4f), fa(0.06f, 0.04f, 0.03f), 0.16f * vel, pan)
}

/** Thumb piano: a steel tongue over a wooden box. */
internal fun Bus.kalimba(t: Float, f: Float, vel: Float, pan: Float, rng: Rng, decay: Float = 1f) {
    val d = (1.5f * sqrt(440f / f)).coerceIn(0.5f, 2f) * decay
    modes(t, f, fa(1f, 1.0016f, 2.01f, 5.42f, 9.2f), fa(1f, 0.35f, 0.07f, 0.16f, 0.05f), fa(d, d * 0.9f, d * 0.4f, 0.09f, 0.03f), 0.42f * vel, pan, attack = 0.0008f)
    thump(t, 185f, 0.12f * vel, pan, decay = 0.05f, drop = 1.3f)
    noiseBurst(t, 0.002f, rng, 900f, 5000f, 0.05f * vel, pan)
}

/** Glass wind bell with its paper strip. */
internal fun Bus.furin(t: Float, f: Float, vel: Float, pan: Float, rng: Rng, decay: Float = 1f) {
    modes(t, f, fa(1f, 1.0036f, 2.32f, 2.327f, 4.25f, 6.63f), fa(1f, 0.8f, 0.4f, 0.3f, 0.16f, 0.06f), fa(1.9f * decay, 1.8f * decay, 0.9f * decay, 0.85f * decay, 0.3f, 0.12f), 0.3f * vel, pan, attack = 0.0005f, spread = 0.2f)
    noiseBurst(t, 0.0007f, rng, 5000f, 16000f, 0.08f * vel, pan)
}

/** Big drum heard from [far] 0..1 away. */
internal fun Bus.taiko(t: Float, f: Float, vel: Float, pan: Float, rng: Rng, far: Float = 0f) {
    thump(t, f, 0.9f * vel, pan, decay = 0.55f, drop = 1.7f)
    modes(t, f, fa(1.59f, 2.14f, 2.30f, 2.65f, 2.92f), fa(0.5f, 0.35f, 0.3f, 0.25f, 0.2f), fa(0.3f, 0.22f, 0.2f, 0.16f, 0.14f), 0.5f * vel, pan)
    if (far < 0.9f) noiseBurst(t, 0.012f, rng, 200f, 2600f * (1f - 0.7f * far), 0.35f * vel * (1f - far), pan, shape = 3f)
}

/** Hammered steel dish: fundamental, octave and twelfth in tune. */
internal fun Bus.handpan(t: Float, f: Float, vel: Float, pan: Float, rng: Rng, decay: Float = 1f) {
    val d = (2.4f * (220f / f).pow(0.35f)).coerceIn(0.8f, 3f) * decay
    modes(t, f, fa(1f, 1.0022f, 2.001f, 2.997f, 4.12f, 5.4f), fa(1f, 0.45f, 0.62f, 0.38f, 0.08f, 0.05f), fa(d, d * 0.9f, d * 0.55f, d * 0.4f, 0.14f, 0.08f), 0.36f * vel, pan, attack = 0.0022f, spread = 0.18f)
    thump(t, f * 0.5f, 0.10f * vel, pan, decay = 0.05f, drop = 1.2f)
    noiseBurst(t, 0.003f, rng, 300f, 2400f, 0.05f * vel, pan)
}

/** Bowed rods over water: inharmonic partials that bend as the water moves. */
internal fun Bus.waterphone(t: Float, f: Float, dur: Float, vel: Float, pan: Float, rng: Rng, bend: Float = 0.05f) {
    val start = i(t)
    if (start < 0 || start >= n) return
    val len = min(n - start, (dur * sr).toInt())
    val ratios = fa(1f, 1.34f, 1.87f, 2.52f, 3.31f); val amps = fa(1f, 0.7f, 0.45f, 0.28f, 0.14f)
    for (k in ratios.indices) {
        val fk = f * ratios[k]
        if (fk > sr * 0.4f) continue
        val p = (pan + 0.5f * rng.bi()).coerceIn(-1f, 1f)
        val gl = panL(p) * vel * amps[k] * 0.2f; val gr = panR(p) * vel * amps[k] * 0.2f
        var ph = rng.next(); var a = rng.next(); val ra = rng.range(0.35f, 0.9f)
        for (j in 0 until len) {
            val u = j.toFloat() / len
            a += ra / sr; if (a >= 1f) a -= 1f
            ph += fk * (1f + bend * Sine.at01(a) * (0.4f + 0.6f * u)) / sr; if (ph >= 1f) ph -= 1f
            val y = Sine.at01(ph) * arch(u, 0.3f)
            l[start + j] += y * gl; r[start + j] += y * gr
        }
    }
}

/** Liquid metal: a heavy drop that closes with a ring of steel. */
internal fun Bus.liquid(t: Float, f: Float, vel: Float, pan: Float, rng: Rng, ring: Float = 0.35f) {
    bubble(t, f * 0.5f, 0.55f * vel, pan, rise = 0.16f)
    bubble(t + 0.018f, f * 0.83f, 0.3f * vel, pan, rise = 0.3f)
    modes(t + 0.012f, f * 2.6f, fa(1f, 1.52f, 2.41f), fa(1f, 0.5f, 0.3f), fa(0.42f, 0.26f, 0.12f), 0.16f * ring * vel, pan, attack = 0.004f, spread = 0.3f)
}

/** A tone sliding from [f0] to [f1], as smooth as mercury. */
internal fun Bus.glide(t: Float, f0: Float, f1: Float, dur: Float, vel: Float, pan0: Float, pan1: Float, harm: Float = 0.25f, peak: Float = 0.5f) {
    val start = i(t)
    if (start < 0 || start >= n) return
    val len = min(n - start, (dur * sr).toInt())
    val ratio = f1 / f0
    var ph = 0f
    for (j in 0 until len) {
        val u = j.toFloat() / len
        ph += min(f0 * ratio.pow(smoothstep(0f, 1f, u)), sr * 0.4f) / sr; if (ph >= 1f) ph -= 1f
        val p2 = ph * 2f; val p3 = ph * 3f
        val y = (Sine.at01(ph) + harm * Sine.at01(p2 - p2.toInt()) + harm * 0.4f * Sine.at01(p3 - p3.toInt())) * arch(u, peak) * vel
        val p = lerp(pan0, pan1, u)
        l[start + j] += y * panL(p); r[start + j] += y * panR(p)
    }
}

/** Marimba bar over its tube. */
internal fun Bus.marimba(t: Float, f: Float, vel: Float, pan: Float, rng: Rng, decay: Float = 1f) {
    val d = (0.95f * sqrt(330f / f)).coerceIn(0.25f, 1.6f) * decay
    modes(t, f, fa(1f, 3.93f, 9.4f), fa(1f, 0.24f, 0.06f), fa(d, d * 0.22f, 0.03f), 0.5f * vel, pan, attack = 0.001f)
    noiseBurst(t, 0.0025f, rng, 200f, 2200f, 0.10f * vel, pan)
}

/** A cork, a cheek, a clay ball leaving a tube. */
internal fun Bus.pop(t: Float, f: Float, vel: Float, pan: Float) {
    val start = i(t)
    if (start < 0 || start >= n) return
    val len = min(n - start, (0.075f * sr).toInt())
    val gl = panL(pan) * vel; val gr = panR(pan) * vel
    var ph = 0f
    for (j in 0 until len) {
        val u = j.toFloat() / len
        ph += f * (0.55f + 1.1f * sqrt(u)) / sr; if (ph >= 1f) ph -= 1f
        val y = Sine.at01(ph) * (1f - u).pow(2.4f) * min(1f, j / (0.0008f * sr))
        l[start + j] += y * gl; r[start + j] += y * gr
    }
}

/** A spring let go: its pitch wobbles and settles. */
internal fun Bus.boing(t: Float, f: Float, vel: Float, pan: Float, dur: Float = 0.7f) {
    val start = i(t)
    if (start < 0 || start >= n) return
    val len = min(n - start, (dur * sr).toInt())
    var ph = 0f; var w = 0f
    for (j in 0 until len) {
        val u = j.toFloat() / len
        w += (26f - 14f * u) / sr; if (w >= 1f) w -= 1f
        ph += f * (1f + 0.20f * (1f - u) * (1f - u) * Sine.at01(w)) * (1f + 0.25f * (1f - u)) / sr; if (ph >= 1f) ph -= 1f
        val p2 = ph * 2.02f; val p3 = ph * 3.05f
        val y = (Sine.at01(ph) + 0.35f * Sine.of(p2) + 0.16f * Sine.of(p3)) * (1f - u).pow(2.2f) * min(1f, j / (0.001f * sr)) * vel
        val p = (pan + 0.35f * Sine.at01(w)).coerceIn(-1f, 1f)
        l[start + j] += y * panL(p); r[start + j] += y * panR(p)
    }
}

internal enum class Shape { CIRCLE, TRIANGLE, SQUARE }

/** A tone with nothing but its shape: sine, triangle or square, cut to length. */
internal fun Bus.tone(t: Float, f: Float, dur: Float, vel: Float, pan: Float, shape: Shape, decay: Float = 0f, attack: Float = 0.003f, release: Float = 0.02f) {
    val start = i(t)
    if (start < 0 || start >= n) return
    val len = min(n - start, ((dur + release) * sr).toInt())
    val held = (dur * sr).toInt()
    val top = min(sr * 0.42f, 9000f)
    val k = if (decay > 0f) t60Coef(decay, sr) else 1f
    val gl = panL(pan) * vel; val gr = panR(pan) * vel
    var h = 1
    while (f * h <= top && h <= 31) {
        val a = when (shape) {
            Shape.CIRCLE -> if (h == 1) 1f else 0f
            Shape.TRIANGLE -> 0.81f / (h * h) * (if (h % 4 == 1) 1f else -1f)
            Shape.SQUARE -> 0.62f / h * (1f - 0.5f * h / 31f)
        }
        if (a != 0f) {
            var ph = 0f; val inc = f * h / sr; var amp = 1f
            for (j in 0 until len) {
                val e = min(1f, j / (attack * sr)) * (if (j > held) max(0f, 1f - (j - held) / (release * sr)) else 1f)
                val y = Sine.at01(ph) * a * e * amp
                amp *= k
                ph += inc; if (ph >= 1f) ph -= 1f
                l[start + j] += y * gl; r[start + j] += y * gr
            }
        }
        h += 2
        if (shape == Shape.CIRCLE) break
    }
}

/** A sole on stone. */
internal fun Bus.footstep(t: Float, vel: Float, pan: Float, rng: Rng) {
    noiseBurst(t, 0.012f, rng, 500f, 3800f, 0.4f * vel, pan, shape = 3f)
    thump(t, 95f, 0.4f * vel, pan, decay = 0.07f, drop = 1.5f)
    noiseBurst(t + 0.07f, 0.02f, rng, 900f, 4500f, 0.12f * vel, pan, shape = 2f)
}

/** An iron latch dropping into its keep. */
internal fun Bus.latch(t: Float, vel: Float, pan: Float, rng: Rng, weight: Float = 0f) {
    val f = lerp(1750f, 1050f, weight) * (1f + 0.02f * rng.bi())
    noiseBurst(t, 0.001f, rng, 900f, 11000f, 0.5f * vel, pan)
    modes(t, f, fa(1f, 1.48f, 2.32f, 3.21f), fa(1f, 0.7f, 0.4f, 0.25f), fa(0.09f + 0.10f * weight, 0.07f, 0.04f, 0.025f), 0.26f * vel, pan, spread = 0.2f)
    thump(t, lerp(240f, 130f, weight), (0.3f + 0.3f * weight) * vel, pan, decay = 0.05f, drop = 1.4f)
}
