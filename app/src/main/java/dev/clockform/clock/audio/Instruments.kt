package dev.clockform.clock.audio

import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

// Offline instruments: each adds one gesture into a Bus. Used by the theme voices to pre-render cues.
// Times are seconds from the start of the bus, frequencies Hz, vel/gain linear, pan -1..1.

/** Float array literal shorthand for mode tables. */
internal fun fa(vararg v: Float): FloatArray = v

/**
 * Struck modal object: a sum of exponentially decaying sines (one per mode) computed with exact complex
 * rotators. Modes above ~0.46·sr are skipped and those approaching Nyquist faded, so bright metal never aliases.
 * [spread] fans higher modes across the stereo field.
 */
internal fun Bus.modes(
    t: Float, f0: Float, ratios: FloatArray, amps: FloatArray, t60: FloatArray, gain: Float,
    pan: Float = 0f, attack: Float = 0f, spread: Float = 0f, decayScale: Float = 1f, maxSec: Float = 12f,
) {
    val start = i(t)
    if (start >= n || start < 0 || gain <= 0f) return
    for (k in ratios.indices) {
        val f = f0 * ratios[k]
        if (f <= 15f || f >= sr * 0.46f) continue
        val a = amps[k] * gain * (1f - smoothstep(sr * 0.36f, sr * 0.46f, f))
        if (a < 1e-6f) continue
        val p = (pan + spread * (if (k % 2 == 0) 1f else -1f) * min(1f, 0.3f * k)).coerceIn(-1f, 1f)
        val gl = panL(p) * a
        val gr = panR(p) * a
        val tt = t60[k] * decayScale
        val rr = t60Coef(tt, sr)
        val w = TWO_PI * f / sr
        val c = rr * cos(w)
        val s = rr * sin(w)
        var re = 1f
        var im = 0f
        val len = min(n - start, (min(tt * 1.05f, maxSec) * sr).toInt())
        val atk = max(1, (attack * sr).toInt())
        for (j in 0 until len) {
            val y = if (j < atk) im * (j.toFloat() / atk) else im
            l[start + j] += y * gl
            r[start + j] += y * gr
            val nr = re * c - im * s
            im = re * s + im * c
            re = nr
        }
    }
}

/** Band-limited noise burst with a power-curve decay. */
internal fun Bus.noiseBurst(
    t: Float, dur: Float, rng: Rng, hp: Float, lp: Float, gain: Float, pan: Float = 0f,
    shape: Float = 2f, attack: Float = 0.0002f,
) {
    val start = i(t)
    if (start < 0 || start >= n) return
    val len = min(n - start, max(2, (dur * sr).toInt()))
    val h = Biquad().highpass(hp, 0.707f, sr)
    val lo = Biquad().lowpass(lp, 0.707f, sr)
    val gl = panL(pan) * gain
    val gr = panR(pan) * gain
    val atk = max(1, (attack * sr).toInt())
    for (j in 0 until len) {
        val env = (1f - j.toFloat() / len).pow(shape) * min(1f, j.toFloat() / atk)
        val y = lo.process(h.process(rng.bi())) * env
        l[start + j] += y * gl
        r[start + j] += y * gr
    }
}

/** Pitch-dropping sine thump (weight, kicks, case knocks). */
internal fun Bus.thump(t: Float, f: Float, vel: Float, pan: Float = 0f, decay: Float = 0.15f, drop: Float = 2f) {
    val start = i(t)
    if (start < 0 || start >= n) return
    val len = min(n - start, (decay * 1.05f * sr).toInt())
    val gl = panL(pan) * vel
    val gr = panR(pan) * vel
    val k = t60Coef(decay, sr)
    var amp = 1f
    var ph = 0f
    val atk = max(1, (0.0008f * sr).toInt())
    for (j in 0 until len) {
        val tt = j / sr
        val fr = f * (1f + (drop - 1f) * exp(-tt / 0.014f))
        ph += fr / sr
        if (ph >= 1f) ph -= 1f
        val y = Sine.at01(ph) * amp * min(1f, j.toFloat() / atk)
        amp *= k
        l[start + j] += y * gl
        r[start + j] += y * gr
    }
}

/** Swiss-lever escapement tick: unlock, impulse and drop sub-events on hardened-steel modes plus a case knock. */
internal fun Bus.escapement(t: Float, rng: Rng, vel: Float, pitch: Float = 1f, pan: Float = 0f) {
    val metal = fa(1f, 1.546f, 2.26f, 3.01f)
    val metalA = fa(1f, 0.7f, 0.5f, 0.32f)
    val metalT = fa(0.055f, 0.04f, 0.028f, 0.018f)
    val f = 3150f * pitch * (1f + 0.015f * rng.bi())
    val tImp = t + 0.0042f + 0.0012f * rng.next()
    val tDrop = tImp + 0.0065f + 0.002f * rng.next()
    noiseBurst(t, 0.0006f, rng, 2500f, 14000f, 0.22f * vel, pan)
    modes(t, f * 1.07f, metal, metalA, metalT, 0.1f * vel, pan)
    noiseBurst(tImp, 0.0009f, rng, 1800f, 16000f, 0.55f * vel, pan)
    modes(tImp, f, metal, metalA, metalT, 0.32f * vel, pan, spread = 0.15f)
    modes(tImp, 640f * pitch, fa(1f, 2.21f), fa(1f, 0.5f), fa(0.03f, 0.02f), 0.2f * vel, pan)
    noiseBurst(tDrop, 0.0005f, rng, 3000f, 12000f, 0.18f * vel, pan)
    modes(tDrop, f * 0.83f, metal, metalA, metalT, 0.09f * vel, pan)
}

/** Jewelled ratchet detent: pawl click, steel "ting", sapphire glint, body thock and a settle micro-click. */
internal fun Bus.ratchet(t: Float, rng: Rng, vel: Float, weight: Float = 0f, pan: Float = 0f, pitch: Float = 1f) {
    val f = 2950f * pitch * (1f + 0.025f * rng.bi())
    noiseBurst(t, 0.0005f, rng, 2000f, 16000f, 0.65f * vel, pan)
    val dk = 1f + 0.4f * weight
    modes(t, f, fa(1f, 1.58f, 2.31f, 3.17f), fa(1f, 0.6f, 0.45f, 0.28f),
        fa(0.07f * dk, 0.05f * dk, 0.035f * dk, 0.02f * dk), 0.3f * vel, pan, spread = 0.2f)
    modes(t, 8200f * (1f + 0.03f * rng.bi()), fa(1f), fa(1f), fa(0.012f), 0.1f * vel, pan)
    val bodyF = lerp(260f, 175f, weight) * (1f + 0.02f * rng.bi())
    modes(t, bodyF, fa(1f, 2.4f), fa(1f, 0.4f), fa(0.035f + 0.035f * weight, 0.02f), (0.35f + 0.45f * weight) * vel, pan)
    noiseBurst(t + 0.0025f + 0.0015f * rng.next(), 0.0004f, rng, 3000f, 12000f, 0.16f * vel, pan)
}

/** Music-box comb tine (clamped-free bar modes) with a slightly detuned twin for shimmer. */
internal fun Bus.tine(t: Float, f: Float, vel: Float, pan: Float, rng: Rng, decay: Float = 1f, bright: Float = 1f) {
    val base = (2.6f - (f - 500f) / 900f).coerceIn(0.7f, 2.8f) * decay
    modes(t, f, fa(1f, 1.0013f, 2f, 6.27f, 17.55f), fa(1f, 0.3f, 0.05f, 0.22f * bright, 0.05f * bright),
        fa(base, base * 0.9f, base * 0.4f, 0.22f, 0.05f), 0.4f * vel, pan, spread = 0.1f)
    noiseBurst(t, 0.0006f, rng, 4000f, 15000f, 0.1f * vel * bright, pan)
}

/** Celesta: steel bar over a wooden resonator, felt hammer. */
internal fun Bus.celesta(t: Float, f: Float, vel: Float, pan: Float, rng: Rng, decay: Float = 1f, bright: Float = 1f) {
    val base = (3.4f - f / 700f).coerceIn(0.7f, 3f) * decay
    modes(t, f, fa(1f, 1.0009f, 2f, 2.76f, 5.40f, 8.93f),
        fa(1f, 0.35f, 0.08f, 0.2f * bright, 0.09f * bright, 0.035f * bright),
        fa(base, base * 0.95f, base * 0.5f, 0.4f, 0.17f, 0.08f), 0.4f * vel, pan, attack = 0.0015f, spread = 0.12f)
    noiseBurst(t, 0.004f, rng, 200f, 1800f, 0.06f * vel, pan)
}

/** Church/carillon bell (minor-third bell partials). [f] is the strike note (the nominal). */
internal fun Bus.bell(t: Float, f: Float, vel: Float, pan: Float, rng: Rng, decay: Float = 1f, bright: Float = 1f) {
    val sc = (440f / f).pow(0.5f).coerceIn(0.4f, 2.2f) * decay
    modes(t, f, fa(0.25f, 0.5f, 0.5946f, 0.75f, 1f, 1.0016f, 1.25f, 1.335f, 1.5f, 2f),
        fa(0.3f, 0.5f, 0.42f, 0.18f, 1f, 0.45f, 0.25f * bright, 0.2f * bright, 0.15f * bright, 0.09f * bright),
        fa(7f * sc, 5f * sc, 4f * sc, 2.5f * sc, 3f * sc, 2.8f * sc, 1.5f * sc, 1.2f * sc, 0.9f * sc, 0.5f * sc),
        0.3f * vel, pan, attack = 0.0008f, spread = 0.25f)
    noiseBurst(t, 0.003f, rng, 1500f, 9000f, 0.05f * vel * bright, pan)
}

/** Coiled wire gong of a minute repeater: inharmonic bending modes in beating doublets. */
internal fun Bus.gong(t: Float, f: Float, vel: Float, pan: Float, rng: Rng, decay: Float = 1f, bright: Float = 1f) {
    val d = decay * (600f / f).pow(0.35f).coerceIn(0.5f, 2.5f)
    modes(t, f, fa(1f, 1.0024f, 2.42f, 2.426f, 4.53f, 7.21f, 10.3f),
        fa(1f, 0.6f, 0.45f * bright, 0.3f * bright, 0.3f * bright, 0.15f * bright, 0.07f * bright),
        fa(4.5f * d, 4.2f * d, 2.2f * d, 2f * d, 1.2f * d, 0.6f * d, 0.35f * d), 0.35f * vel, pan, attack = 0.0004f, spread = 0.3f)
    noiseBurst(t, 0.0015f, rng, 2500f, 12000f, 0.12f * vel * bright, pan)
}

/** Glass (wine glass / glass harmonica): beating doublets, optional slow "rubbed" attack. */
internal fun Bus.glass(t: Float, f: Float, vel: Float, pan: Float, decay: Float = 2.5f, attack: Float = 0.002f, bright: Float = 1f) {
    modes(t, f, fa(1f, 1.0021f, 2.61f, 2.616f, 4.83f, 7.62f),
        fa(1f, 0.7f, 0.35f * bright, 0.2f * bright, 0.15f * bright, 0.06f * bright),
        fa(decay, decay * 0.95f, decay * 0.6f, decay * 0.55f, decay * 0.35f, decay * 0.2f),
        0.32f * vel, pan, attack = attack, spread = 0.35f)
}

/** One windowed sine grain (fast attack, soft tail) with a hint of octave. */
internal fun Bus.grain(t: Float, f: Float, len: Float, gain: Float, pan: Float) {
    val start = i(t)
    if (start < 0 || start >= n || f >= sr * 0.45f) return
    val m = min(n - start, max(8, (len * sr).toInt()))
    val gl = panL(pan) * gain
    val gr = panR(pan) * gain
    val inc = f / sr
    val inc2 = min(2f * inc, 0.45f)
    var p = 0f
    var p2 = 0f
    for (j in 0 until m) {
        val u = j.toFloat() / m
        val env = if (u < 0.12f) { val v = sin(u / 0.12f * HALF_PI); v * v } else { val v = (1f - u) / 0.88f; v * v }
        val y = (Sine.at01(p) + 0.18f * Sine.at01(p2)) * env
        p += inc; if (p >= 1f) p -= 1f
        p2 += inc2; if (p2 >= 1f) p2 -= 1f
        l[start + j] += y * gl
        r[start + j] += y * gr
    }
}

/** A cloud of high sine grains drawn from [notes]; [fade] > 0 front-loads the density. */
internal fun Bus.sparkles(
    t: Float, dur: Float, rng: Rng, notes: FloatArray, count: Int, gain: Float,
    width: Float = 0.9f, grainMin: Float = 0.03f, grainMax: Float = 0.12f, fade: Float = 1f,
) {
    repeat(count) {
        val u = if (fade > 0f) rng.next().pow(1f + fade) else rng.next()
        val f = notes[rng.int(notes.size)]
        val g = gain * (1f - 0.6f * u) * rng.range(0.35f, 1f)
        grain(t + u * dur, f, rng.range(grainMin, grainMax), g, rng.bi() * width)
    }
}

/** Slow sine swell with a few harmonics so small speakers still convey it. */
internal fun Bus.swell(t: Float, f: Float, dur: Float, gain: Float, attackFrac: Float = 0.4f, harm: Float = 0.3f, pan: Float = 0f) {
    val start = i(t)
    if (start < 0 || start >= n) return
    val len = min(n - start, (dur * sr).toInt())
    val gl = panL(pan) * gain
    val gr = panR(pan) * gain
    var ph = 0f
    val inc = f / sr
    for (j in 0 until len) {
        val u = j.toFloat() / len
        val env = if (u < attackFrac) { val v = sin(u / attackFrac * HALF_PI); v * v }
        else { val v = cos((u - attackFrac) / (1f - attackFrac) * HALF_PI); v * v }
        val p2 = ph * 2f
        val p3 = ph * 3f
        val y = (Sine.at01(ph) + harm * 0.6f * Sine.at01(p2 - p2.toInt()) + harm * 0.3f * Sine.at01(p3 - p3.toInt())) * env
        ph += inc; if (ph >= 1f) ph -= 1f
        l[start + j] += y * gl
        r[start + j] += y * gr
    }
}

/** Additive, inherently band-limited pad: detuned saw-spectrum partials rolled off above [bright] Hz. */
internal fun Bus.pad(
    t: Float, freqs: FloatArray, dur: Float, attack: Float, release: Float, gain: Float, bright: Float, rng: Rng,
    width: Float = 0.6f, detuneCents: Float = 8f,
) {
    val start = i(t)
    if (start < 0 || start >= n) return
    val total = min(n - start, ((dur + release) * sr).toInt())
    val atkN = max(1, (attack * sr).toInt())
    val relStart = (dur * sr).toInt()
    val relN = max(1, (release * sr).toInt())
    val env = FloatArray(total) { j ->
        val a = if (j < atkN) 0.5f - 0.5f * cos(PI_F * j / atkN) else 1f
        val rl = if (j < relStart) 1f else { val u = ((j - relStart).toFloat() / relN).coerceAtMost(1f); 0.5f + 0.5f * cos(PI_F * u) }
        a * rl
    }
    val limit = min(bright * 4f, sr * 0.42f)
    for ((ni, f) in freqs.withIndex()) {
        for (d in 0..1) {
            val fd = f * 2f.pow((if (d == 0) -detuneCents else detuneCents) / 1200f)
            val p = (width * (if ((ni + d) % 2 == 0) -1f else 1f) * (0.3f + 0.7f * (ni + 1f) / freqs.size)).coerceIn(-1f, 1f)
            val gl = panL(p)
            val gr = panR(p)
            var k = 1
            while (k <= 40) {
                val fk = fd * k
                if (fk > limit) break
                val ak = gain * 0.5f / k * exp(-fk / bright)
                if (ak > 1e-5f) {
                    var ph = rng.next()
                    val inc = fk / sr
                    for (j in 0 until total) {
                        val y = Sine.at01(ph) * ak * env[j]
                        ph += inc; if (ph >= 1f) ph -= 1f
                        l[start + j] += y * gl
                        r[start + j] += y * gr
                    }
                }
                k++
            }
        }
    }
}

/** Analog-style pluck: two detuned PolyBLEP saws (+ optional square sub) through an enveloped resonant SVF. */
internal fun Bus.pluck(
    t: Float, f: Float, vel: Float, pan: Float, decay: Float = 0.35f, cutoff: Float = 900f, envHz: Float = 4000f,
    q: Float = 1.1f, detune: Float = 7f, sub: Float = 0f, drive: Float = 1.5f, width: Float = 0.25f,
) {
    val start = i(t)
    if (start < 0 || start >= n) return
    val len = min(n - start, (decay * 5f * sr).toInt())
    val o1 = BlepOsc(); val o2 = BlepOsc(); val o3 = BlepOsc()
    o1.setHz(f * 2f.pow(detune / 1200f), sr)
    o2.setHz(f * 2f.pow(-detune / 1200f), sr)
    o3.setHz(f * 0.5f, sr)
    o2.phase = 0.37f
    val fl = Svf(); val fr = Svf()
    val atk = max(1, (0.0015f * sr).toInt())
    val gL1 = panL(pan - width) * vel; val gR1 = panR(pan - width) * vel
    val gL2 = panL(pan + width) * vel; val gR2 = panR(pan + width) * vel
    for (j in 0 until len) {
        val tt = j / sr
        if ((j and 15) == 0) {
            val c = cutoff + envHz * vel * exp(-tt / (decay * 0.45f))
            fl.set(c, q, sr); fr.set(c * 1.03f, q, sr)
        }
        val amp = exp(-tt / decay) * min(1f, j.toFloat() / atk)
        val s3 = if (sub > 0f) o3.square() * sub else 0f
        val a = fl.process(o1.saw() + s3) * amp
        val b = fr.process(o2.saw() + s3) * amp
        val ya = tapeSat(a * 0.5f, drive)
        val yb = tapeSat(b * 0.5f, drive)
        l[start + j] += ya * gL1 + yb * gL2
        r[start + j] += ya * gR1 + yb * gR2
    }
}

/** FM bell / electric-piano tone; the index is capped so sidebands stay below Nyquist. */
internal fun Bus.fm(
    t: Float, f: Float, ratio: Float, index: Float, decay: Float, vel: Float, pan: Float,
    indexDecay: Float = decay * 0.3f, attack: Float = 0.002f,
) {
    val start = i(t)
    if (start < 0 || start >= n) return
    val len = min(n - start, (decay * 1.05f * sr).toInt())
    val maxIndex = max(0f, ((sr * 0.42f / f) - 1f) / ratio - 1f)
    val idx = min(index, maxIndex)
    val gl = panL(pan) * vel
    val gr = panR(pan) * vel
    val ka = t60Coef(decay, sr)
    val ki = exp(-1f / (indexDecay * sr))
    var amp = 1f
    var ix = idx / TWO_PI
    var pc = 0f
    var pm = 0f
    val ic = f / sr
    val im = f * ratio / sr
    val atk = max(1, (attack * sr).toInt())
    for (j in 0 until len) {
        val y = Sine.of(pc + ix * Sine.at01(pm)) * amp * min(1f, j.toFloat() / atk)
        pc += ic; if (pc >= 1f) pc -= 1f
        pm += im; if (pm >= 1f) pm -= 1f
        amp *= ka; ix *= ki
        l[start + j] += y * gl
        r[start + j] += y * gr
    }
}

/** Tape-saturated click (apply Bus.saturate afterwards for the full effect). */
internal fun Bus.tapeClick(t: Float, vel: Float, pan: Float, rng: Rng, tone: Float = 1f) {
    noiseBurst(t, 0.0025f, rng, 1500f * tone, 9000f * tone, 0.6f * vel, pan, shape = 3f)
    thump(t, 140f * tone, 0.45f * vel, pan, decay = 0.03f, drop = 1.6f)
    modes(t, 2300f * tone, fa(1f, 1.7f), fa(1f, 0.4f), fa(0.012f, 0.008f), 0.15f * vel, pan)
}

/** A raindrop on glass: tiny high transient, a glassy ping and (for bigger drops) a little "plip". */
internal fun Bus.drop(t: Float, rng: Rng, vel: Float, pan: Float, size: Float = 0.3f) {
    noiseBurst(t, 0.0007f, rng, 5000f, 16000f, 0.3f * vel, pan)
    val f = rng.range(2600f, 5200f) * (1.15f - 0.5f * size)
    modes(t, f, fa(1f, 1.71f, 2.93f), fa(1f, 0.45f, 0.2f), fa(0.025f + 0.02f * size, 0.016f, 0.01f), 0.22f * vel, pan)
    if (size > 0.45f) bubble(t + 0.004f, 1100f + 900f * (1f - size), 0.2f * vel * size, pan, rise = 0.25f)
}

/** Resonant bubble (van den Doel): decaying sine whose pitch rises as the bubble nears the surface. */
internal fun Bus.bubble(t: Float, f0: Float, vel: Float, pan: Float, rise: Float = 0.1f) {
    val start = i(t)
    if (start < 0 || start >= n) return
    val d = 0.13f * f0 + 0.0072f * f0.pow(1.5f)
    val len = min(n - start, (7f / d * sr).toInt())
    val gl = panL(pan) * vel
    val gr = panR(pan) * vel
    val atk = max(1, (0.0005f * sr).toInt())
    val k = exp(-d / sr)
    var amp = 1f
    var ph = 0f
    for (j in 0 until len) {
        val tt = j / sr
        ph += min(f0 * (1f + rise * d * tt), sr * 0.45f) / sr
        if (ph >= 1f) ph -= 1f
        val y = Sine.at01(ph) * amp * min(1f, j.toFloat() / atk)
        amp *= k
        l[start + j] += y * gl
        r[start + j] += y * gr
    }
}

/** Sonar ping: soft-attack sine with a faint metallic overtone and a slight downward drift. */
internal fun Bus.ping(t: Float, f: Float, vel: Float, pan: Float, decay: Float = 0.9f, drift: Float = 0.015f) {
    val start = i(t)
    if (start < 0 || start >= n) return
    val len = min(n - start, (decay * 1.05f * sr).toInt())
    val gl = panL(pan) * vel
    val gr = panR(pan) * vel
    val k = t60Coef(decay, sr)
    val atk = max(1, (0.004f * sr).toInt())
    var amp = 1f
    var p1 = 0f
    var p2 = 0f
    for (j in 0 until len) {
        val tt = j / sr
        val fr = f * (1f - drift * (1f - exp(-tt / 0.25f)))
        p1 += fr / sr; if (p1 >= 1f) p1 -= 1f
        p2 += fr * 2.003f / sr; if (p2 >= 1f) p2 -= 1f
        val a = j.toFloat() / atk
        val y = (Sine.at01(p1) + 0.06f * Sine.at01(p2)) * amp * (if (a < 1f) a * a else 1f)
        amp *= k
        l[start + j] += y * gl
        r[start + j] += y * gr
    }
}

/** Whale-like call: harmonic glide with delayed vibrato, lowpassed as if heard through water. */
internal fun Bus.whale(t: Float, f0: Float, f1: Float, dur: Float, vel: Float, pan: Float, lp: Float = 1300f) {
    val start = i(t)
    if (start < 0 || start >= n) return
    val len = min(n - start, (dur * sr).toInt())
    val gl = panL(pan) * vel
    val gr = panR(pan) * vel
    val bq = Biquad().lowpass(lp, 0.8f, sr)
    var ph = 0f
    var vib = 0f
    val ratio = f1 / f0
    for (j in 0 until len) {
        val u = j.toFloat() / len
        vib += 4.3f / sr; if (vib >= 1f) vib -= 1f
        val fr = f0 * ratio.pow(smoothstep(0.05f, 0.85f, u)) * (1f + 0.007f * Sine.at01(vib) * smoothstep(0.2f, 0.6f, u))
        ph += fr / sr; if (ph >= 1f) ph -= 1f
        val e = sin(PI_F * u)
        val env = e * kotlin.math.sqrt(e)
        val p2 = ph * 2f
        val p3 = ph * 3f
        val y = (Sine.at01(ph) + 0.35f * Sine.at01(p2 - p2.toInt()) + 0.12f * Sine.at01(p3 - p3.toInt())) * env
        val z = bq.process(y)
        l[start + j] += z * gl
        r[start + j] += z * gr
    }
}

/** Filtered-noise whoosh with a swept band-pass and a pan glide. */
internal fun Bus.whoosh(
    t: Float, dur: Float, f0: Float, f1: Float, q: Float, gain: Float, pan0: Float, pan1: Float, rng: Rng, peak: Float = 0.5f,
) {
    val start = i(t)
    if (start < 0 || start >= n) return
    val len = min(n - start, (dur * sr).toInt())
    val nz = Noise(rng.nextLong())
    val f = Svf()
    val ratio = f1 / f0
    for (j in 0 until len) {
        val u = j.toFloat() / len
        if ((j and 31) == 0) f.set(f0 * ratio.pow(u), q, sr)
        val env = if (u < peak) { val v = sin(u / peak * HALF_PI); v * v } else { val v = cos((u - peak) / (1f - peak) * HALF_PI); v * v }
        f.process(nz.pink())
        val y = f.bp * env * gain
        val p = lerp(pan0, pan1, u)
        l[start + j] += y * panL(p)
        r[start + j] += y * panR(p)
    }
}

internal fun Bus.hat(t: Float, vel: Float, pan: Float, rng: Rng, dur: Float = 0.045f) =
    noiseBurst(t, dur, rng, 7000f, 16000f, 0.5f * vel, pan, shape = 3f)

internal fun Bus.snare(t: Float, vel: Float, pan: Float, rng: Rng, tone: Float = 190f) {
    noiseBurst(t, 0.17f, rng, 900f, 9000f, 0.55f * vel, pan, shape = 4f)
    thump(t, tone, 0.45f * vel, pan, decay = 0.12f, drop = 1.5f)
}

internal fun Bus.kick(t: Float, vel: Float) {
    thump(t, 50f, vel, 0f, decay = 0.38f, drop = 3.2f)
    noiseBurst(t, 0.002f, Rng(7L), 1500f, 6000f, 0.15f * vel)
}

/** Anvil / heavy steel: dense inharmonic modes with long ringing lows, a hard hammer transient and a body thud. */
internal fun Bus.anvil(t: Float, f: Float, vel: Float, pan: Float, rng: Rng, decay: Float = 1f, bright: Float = 1f) {
    val d = decay * (1100f / f).pow(0.3f).coerceIn(0.5f, 2f)
    modes(t, f * (1f + 0.004f * rng.bi()), fa(1f, 1.0031f, 1.51f, 2.31f, 2.98f, 3.87f, 4.42f, 5.73f),
        fa(1f, 0.55f, 0.7f, 0.6f * bright, 0.45f * bright, 0.35f * bright, 0.25f * bright, 0.15f * bright),
        fa(2.5f * d, 2.3f * d, 1.8f * d, 1.4f * d, 1.0f * d, 0.7f * d, 0.5f * d, 0.35f * d), 0.3f * vel, pan, spread = 0.3f)
    noiseBurst(t, 0.0015f, rng, 800f, 15000f, 0.5f * vel * bright, pan, shape = 2.5f)
    thump(t, f * 0.11f, 0.35f * vel, pan, decay = 0.09f, drop = 1.8f)
}

/** Ember crackle: a scatter of tiny sparks and pops over [dur] seconds. */
internal fun Bus.crackle(t: Float, dur: Float, rng: Rng, count: Int, gain: Float, width: Float = 0.8f) {
    repeat(count) {
        val u = rng.next()
        val tt = t + u * dur
        val p = rng.bi() * width
        val g = gain * rng.range(0.25f, 1f) * (1f - 0.5f * u)
        if (rng.chance(0.75f)) {
            noiseBurst(tt, rng.range(0.0002f, 0.0007f), rng, 1500f, 11000f, g, p, shape = 2f)
        } else {
            val f = rng.range(900f, 3500f)
            modes(tt, f, fa(1f, 1.7f), fa(1f, 0.4f), fa(0.008f, 0.005f), g * 0.8f, p)
            thump(tt, rng.range(180f, 420f), g * 0.4f, p, decay = 0.012f, drop = 1.3f)
        }
    }
}

/** Quench / steam hiss: bright noise with a crackling amplitude flutter and a falling band. */
internal fun Bus.hiss(t: Float, dur: Float, gain: Float, pan: Float, rng: Rng, f0: Float = 6000f, f1: Float = 2500f) {
    val start = i(t)
    if (start < 0 || start >= n) return
    val len = min(n - start, (dur * sr).toInt())
    val f = Svf()
    val hp = OnePole().apply { set(1200f, sr) }
    var flutter = 1f
    val ratio = f1 / f0
    for (j in 0 until len) {
        val u = j.toFloat() / len
        if ((j and 31) == 0) {
            f.set(f0 * ratio.pow(u), 0.7f, sr)
            flutter = 0.55f + 0.45f * rng.next()
        }
        val env = (if (u < 0.04f) u / 0.04f else (1f - u).pow(1.6f)) * flutter
        f.process(hp.hp(rng.bi()))
        val y = (f.bp * 0.8f + f.hp * 0.25f) * env * gain
        val p = (pan + 0.25f * rng.bi()).coerceIn(-1f, 1f)
        l[start + j] += y * panL(p)
        r[start + j] += y * panR(p)
    }
}

/** Bowed glass: sustained beating glass partials with slow raised-cosine attack/release and a faint vibrato. */
internal fun Bus.bowed(t: Float, f: Float, dur: Float, vel: Float, pan: Float, attackFrac: Float = 0.35f, bright: Float = 1f) {
    val start = i(t)
    if (start < 0 || start >= n) return
    val len = min(n - start, (dur * sr).toInt())
    val ratios = fa(1f, 1.0024f, 2.61f, 2.616f, 4.83f)
    val amps = fa(1f, 0.8f, 0.3f * bright, 0.22f * bright, 0.1f * bright)
    val ph = FloatArray(ratios.size)
    val gl = panL(pan) * vel * 0.22f
    val gr = panR(pan) * vel * 0.22f
    var vib = 0f
    for (j in 0 until len) {
        val u = j.toFloat() / len
        val env = if (u < attackFrac) { val v = sin(u / attackFrac * HALF_PI); v * v } else { val v = cos((u - attackFrac) / (1f - attackFrac) * HALF_PI); v * v }
        vib += 5.1f / sr; if (vib >= 1f) vib -= 1f
        val fm = f * (1f + 0.0025f * Sine.at01(vib) * u)
        var y = 0f
        for (k in ratios.indices) {
            val fk = fm * ratios[k]
            if (fk >= sr * 0.44f) continue
            var p = ph[k] + fk / sr
            if (p >= 1f) p -= 1f
            ph[k] = p
            y += Sine.at01(p) * amps[k]
        }
        y *= env
        l[start + j] += y * gl
        r[start + j] += y * gr
    }
}

internal fun hz(midi: Int): Float = midiHz(midi.toFloat())
internal fun hzs(vararg midi: Int): FloatArray = FloatArray(midi.size) { midiHz(midi[it].toFloat()) }
