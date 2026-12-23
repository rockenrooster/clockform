package dev.clockform.clock.audio

import dev.clockform.clock.core.AlarmTone
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Streaming generative performance of one [Score] with a long atmospheric build-up:
 *  p = 0    : near-silent, dark pad + atmosphere only
 *  p ≈ 0.12 : sparse melody fragments (structural notes only)
 *  p ≈ 0.3  : arpeggio fades in
 *  p ≈ 0.45 : the full melody
 *  p ≈ 0.5  : bass; the filter keeps opening
 *  p ≈ 0.7  : rhythm
 *  p >= 1   : full, then keeps evolving per 8-bar cycle (octave shifts, counter-melody, arp patterns, breaths).
 * Allocation-free after construction; renders in 32-sample control chunks. Not thread-safe (one owner thread).
 */
internal class AlarmSynth(private val sr: Float, tone: AlarmTone, rampSeconds: Int, private val startProgress: Float = 0f) {
    private val score = Scores.of(tone)
    private val hasCounter = score.ctrNote.any { it >= 0 }
    private val rng = Rng()
    private val rampSamples = max(rampSeconds, 0) * sr
    private var elapsed = 0f
    @Volatile var level = 0f; private set
    var progress = 0f; private set

    private val stepLen = sr * 60f / score.bpm / 4f
    private var toStep = 1f
    private var step = -1L

    private val bells = BellPool(sr, 24)
    private val pad = PadSynth(sr, score.pad)
    private val plucks = PluckPool(sr, 10)
    private val drums = DrumKit(sr, rng).apply { tickPitch = score.tickPitch }
    private val atmos = AtmosGen(sr, score.atmos, rng)
    private val rv = Reverb(sr, 2.6f).apply { set(score.reverbSize, score.reverbDecay, score.reverbDamp, 0.025f, 0.75f) }
    private val echo = Echo(sr, 1f).apply {
        val beat = 60f / score.bpm
        set(beat * 0.75f, beat * 1.5f, 0.38f, 3000f, 0.85f)
    }
    private val limiter = Limiter(sr, 0.85f, 0.2f)

    private val ch = 32
    private val dl = FloatArray(ch); private val dr = FloatArray(ch)
    private val sl = FloatArray(ch); private val sr2 = FloatArray(ch)
    private val el = FloatArray(ch); private val er = FloatArray(ch)

    // Section levels (smoothed at control rate).
    private var gMel = 0f; private var gArp = 0f; private var gBass = 0f; private var gDrums = 0f; private var gCtr = 0f
    private var bright = 0f
    private var evolvePh = 0f
    private var masterGain = 0f
    private var primed = false

    /** Overwrites l/r[0 until n]. */
    fun render(l: FloatArray, r: FloatArray, n: Int) {
        var off = 0
        while (off < n) {
            val m = min(ch, n - off)
            control(m)
            dl.fill(0f); dr.fill(0f); sl.fill(0f); sr2.fill(0f); el.fill(0f); er.fill(0f)
            var start = 0
            while (start < m) {
                // Split the chunk at step boundaries so notes start sample-accurately.
                val untilStep = kotlin.math.ceil(toStep).toInt().coerceAtLeast(1)
                val len = min(m - start, untilStep)
                bells.render(dl, dr, sl, sr2, start, len)
                pad.render(dl, dr, sl, sr2, start, len)
                plucks.render(dl, dr, sl, sr2, el, er, start, len)
                drums.render(dl, dr, sl, sr2, start, len)
                atmos.render(dl, dr, sl, sr2, start, len)
                toStep -= len
                start += len
                if (toStep <= 0f) { toStep += stepLen; onStep() }
            }
            if (score.echo) echo.process(el, er, dl, dr, m, 0.5f)
            for (i in 0 until m) { sl[i] += el[i] * 0.4f; sr2[i] += er[i] * 0.4f; dl[i] += el[i]; dr[i] += er[i] }
            rv.process(sl, sr2, dl, dr, m, 0.55f)
            val g0 = masterGain
            masterGain = gainFor(progress)
            val gd = (masterGain - g0) / m
            var g = g0
            for (i in 0 until m) { g += gd; dl[i] *= g; dr[i] *= g }
            limiter.process(dl, dr, m)
            System.arraycopy(dl, 0, l, off, m)
            System.arraycopy(dr, 0, r, off, m)
            elapsed += m
            off += m
        }
    }

    /** -38 dB at the very start, rising along a curve that feels linear in loudness, 0 dB at the end of the ramp. */
    private fun gainFor(p: Float): Float {
        val q = clamp01(p)
        return dbToGain(-38f * (1f - q).pow(1.5f)) * 0.9f
    }

    private fun control(m: Int) {
        val p = startProgress + if (rampSamples <= 0f) 1f else elapsed / rampSamples
        progress = p
        level = clamp01(p)
        val dt = m / sr
        evolvePh += dt / 47f; if (evolvePh >= 1f) evolvePh -= 1f
        val cycle = if (step < 0) 0L else step / score.steps
        val breath = p >= 1f && cycle % 4L == 3L
        val k = if (primed) min(1f, dt / 1.5f) else 1f
        primed = true
        gMel += k * (smoothstep(0.1f, 0.25f, p) - gMel)
        gArp += k * (smoothstep(0.28f, 0.55f, p) * (if (breath) 0.45f else 1f) - gArp)
        gBass += k * (smoothstep(0.48f, 0.7f, p) - gBass)
        gDrums += k * (smoothstep(0.68f, 0.92f, p) * (if (breath) 0.25f else 1f) - gDrums)
        gCtr += k * ((if (p >= 1f && cycle % 2L == 1L) 1f else 0f) - gCtr)
        val evolve = 0.88f + 0.12f * Sine.at01(evolvePh)
        bright = smoothstep(-0.05f, 1.05f, p) * evolve
        pad.setBrightness(bright, if (score.pad == PadKind.SAW) 0.85f else 1f)
        atmos.level = 0.35f + 0.65f * smoothstep(0f, 0.3f, p)
        atmos.progress = p
        drums.level = gDrums
    }

    private fun onStep() {
        step++
        val s = (step % score.steps).toInt()
        val bar = s / score.barSteps
        val pos = s % score.barSteps
        val cycle = step / score.steps
        val p = progress
        val chord = score.chords[bar]
        val beat = 60f / score.bpm
        val stepSec = beat / 4f

        if (pos == 0) {
            pad.chord(chord, 0.55f + 0.2f * bright)
            if (gBass > 0.02f) {
                val b = score.bass[bar]
                if (score.bassBell != null) bells.noteOn(midiHz(b.toFloat()), 0.55f * gBass, 0f, score.bassBell, 0.5f + 0.4f * bright, 1f, 0)
                else if (!score.pluckArp) plucks.noteOn(midiHz(b.toFloat()), 0.5f * gBass, 0f, 0.9f, 220f, 900f * bright, 0.8f, 0.4f, 0)
            }
        }
        // Synthwave bass: pulsing 8ths with octave jumps.
        if (score.pluckArp && gBass > 0.02f && pos % 2 == 0) {
            val b = score.bass[bar] - 12 + (if (pos % 4 == 2) 12 else 0)
            plucks.noteOn(midiHz(b.toFloat()), 0.45f * gBass, 0f, 0.16f, 180f, 1400f * bright, 1f, 0.5f, 0)
        }

        // Melody: before p 0.45 only structural notes (on beats 1 and 3), quieter; then all of it.
        val mn = score.melNote[s]
        if (mn >= 0 && gMel > 0.02f) {
            val structural = pos % (score.barSteps / 2) == 0
            val full = p >= 0.45f
            if (full || (structural && (p >= 0.25f || bar % 4 == 0))) {
                val octave = if (p >= 1f && cycle % 4L == 2L) 12 else 0
                val accent = if (pos % 4 == 0) 1f else 0.85f
                val vel = gMel * accent * (if (full) 0.8f else 0.6f) * (0.92f + 0.08f * rng.bi())
                val f = midiHz((mn + octave).toFloat())
                val pan = ((mn % 12) / 11f - 0.5f) * 0.5f
                val delay = (rng.next() * 0.006f * sr).toInt()
                if (score.pluckLead && p >= 0.45f) {
                    val len = score.melLen[s] * stepSec
                    plucks.noteOn(f, vel * 0.75f, pan, max(0.25f, len * 0.6f), 700f, 2600f * bright + 600f, 0.9f, 0.25f, delay)
                    if (cycle % 2L == 1L) bells.noteOn(f * 2f, vel * 0.25f, -pan, score.melodyKind, bright, 0.8f, delay)
                } else {
                    bells.noteOn(f, vel, pan, score.melodyKind, 0.35f + 0.65f * bright, 1f, delay)
                }
            }
        }

        // Counter-line on alternate cycles once fully awake.
        val cn = score.ctrNote[s]
        if (cn >= 0 && gCtr > 0.05f) bells.noteOn(midiHz(cn.toFloat()), 0.35f * gCtr, -0.3f, score.counterKind, 0.6f * bright, 1.2f, 0)
        if (!hasCounter && gCtr > 0.05f && mn >= 0 && score.pluckLead) {
            bells.noteOn(midiHz((mn + 12).toFloat()), 0.18f * gCtr, 0.4f, score.counterKind, bright, 0.7f, 0)
        }

        // Arpeggio: pattern rotates every cycle; denser instruments thin out during a breath.
        if (gArp > 0.02f && pos % score.arpRate == 0) {
            val idx = (pos / score.arpRate) % score.arp.size
            val rot = (cycle % 3L).toInt()
            val chordIdx = (score.arp[(idx + rot) % score.arp.size]) % chord.size
            val octaveUp = if (p >= 1f && cycle % 4L == 1L && idx % 4 == 3) 12 else 0
            val m = chord[chordIdx] + score.arpShift + octaveUp
            val f = midiHz(m.toFloat())
            val pan = -0.6f + 1.2f * (idx.toFloat() / max(1, score.arp.size - 1))
            val vel = gArp * (if (pos % 4 == 0) 0.55f else 0.42f) * (0.9f + 0.1f * rng.bi())
            if (score.pluckArp) plucks.noteOn(f, vel, pan, 0.11f, 600f, 3200f * bright + 400f, 1.1f, 0.25f, 0, toEcho = true)
            else score.arpKind?.let { bells.noteOn(f, vel * 0.8f, pan, it, 0.3f + 0.6f * bright, 0.7f, 0) }
        }

        // Rhythm.
        val d = score.drums
        val gd = gDrums
        if (d.tick[pos] > 0f) {
            // The escapement is there from the start (quiet), and grows with the piece.
            drums.tick(d.tick[pos] * (0.25f + 0.75f * smoothstep(0f, 0.8f, p)), pos % 4 == 0)
        }
        if (gd > 0.02f) {
            if (d.kick[pos] > 0f) drums.kick(d.kick[pos] * gd)
            if (d.snare[pos] > 0f) drums.snare(d.snare[pos] * gd)
            if (d.hat[pos] > 0f) drums.hat(d.hat[pos] * gd * (0.85f + 0.15f * rng.bi()))
            if (d.shaker[pos] > 0f) drums.shaker(d.shaker[pos] * gd * (0.8f + 0.2f * rng.bi()))
        }
    }
}

/** Polyphonic modal (struck) voices: complex rotators, a soft mallet attack and automatic voice reuse. */
private class BellPool(private val sr: Float, private val size: Int) {
    private val modes = 6
    private val re = FloatArray(size * modes); private val im = FloatArray(size * modes)
    private val c = FloatArray(size * modes); private val s = FloatArray(size * modes)
    private val count = IntArray(size)
    private val gl = FloatArray(size); private val gr = FloatArray(size)
    private val send = FloatArray(size)
    private val left = IntArray(size); private val wait = IntArray(size)
    private val env = FloatArray(size); private val envInc = FloatArray(size)
    private var next = 0

    fun noteOn(f: Float, vel: Float, pan: Float, kind: BellKind, bright: Float, decay: Float, delay: Int) {
        if (vel <= 1e-4f) return
        var v = -1
        for (k in 0 until size) if (left[k] <= 0) { v = k; break }
        if (v < 0) { v = next; next = (next + 1) % size }
        val base = kind.baseDecay(f) * decay
        var n = 0
        var longest = 0f
        for (k in kind.ratios.indices) {
            if (n >= modes) break
            val fk = f * kind.ratios[k]
            if (fk >= sr * 0.44f) continue
            val a = kind.amps[k] * (if (k >= 2) bright.coerceIn(0.1f, 1.2f) else 1f) * vel * 0.25f
            val t = base * kind.t60[k]
            val r = t60Coef(t, sr)
            val w = TWO_PI * fk / sr
            val j = v * modes + n
            c[j] = r * cos(w); s[j] = r * sin(w); re[j] = a; im[j] = 0f
            longest = max(longest, t)
            n++
        }
        count[v] = n
        gl[v] = panL(pan); gr[v] = panR(pan)
        send[v] = 0.5f
        left[v] = (longest * sr).toInt() + 1
        wait[v] = delay
        env[v] = 0f
        envInc[v] = 1f / (0.0015f * sr)
    }

    fun render(dl: FloatArray, dr: FloatArray, sl: FloatArray, srr: FloatArray, off: Int, n: Int) {
        for (v in 0 until size) {
            if (left[v] <= 0) continue
            val base = v * modes
            val cnt = count[v]
            var e = env[v]
            val inc = envInc[v]
            var w = wait[v]
            val l = gl[v]; val r = gr[v]; val snd = send[v]
            for (i in off until off + n) {
                if (w > 0) { w--; continue }
                var y = 0f
                for (k in base until base + cnt) {
                    val a = re[k]; val b = im[k]
                    y += b
                    re[k] = a * c[k] - b * s[k]
                    im[k] = a * s[k] + b * c[k]
                }
                if (e < 1f) { e = min(1f, e + inc); y *= e }
                dl[i] += y * l; dr[i] += y * r
                sl[i] += y * l * snd; srr[i] += y * r * snd
            }
            wait[v] = w
            env[v] = e
            left[v] -= n
        }
    }
}

/** Chordal pad: two detuned oscillators per note with slow ADSR, through a shared stereo low-pass. */
private class PadSynth(private val sr: Float, private val kind: PadKind) {
    private val size = 12
    private val o1 = Array(size) { BlepOsc() }
    private val o2 = Array(size) { BlepOsc() }
    private val env = Array(size) { Adsr(sr).apply { set(2.2f, 1f, 1f, 2.6f) } }
    private val gl = FloatArray(size); private val gr = FloatArray(size)
    private val vel = FloatArray(size)
    private val age = LongArray(size)
    private var serial = 0L
    private val fl = Svf(); private val fr = Svf()
    private var cutoff = 400f
    private val ml = Array(3) { Svf() }; private val mr = Array(3) { Svf() }
    private val rank = floatArrayOf(1f, 0.6f, 0.3f, 0.26f, 0.08f)

    fun setBrightness(b: Float, scale: Float) {
        cutoff = (300f + 3200f * b * b) * scale
        fl.set(cutoff, 0.7f, sr); fr.set(cutoff * 1.05f, 0.7f, sr)
        // The mouths open as the light grows.
        if (kind == PadKind.CHOIR) for (k in 0..2) { val f = when (k) { 0 -> 420f + 340f * b; 1 -> 820f + 340f * b; else -> 2700f }; ml[k].set(f, 4.5f + k, sr); mr[k].set(f * 1.03f, 4.5f + k, sr) }
    }

    fun chord(notes: IntArray, v: Float) {
        for (e in env) e.gateOff()
        for ((i, m) in notes.withIndex()) {
            var k = -1
            for (j in 0 until size) if (!env[j].active) { k = j; break }
            if (k < 0) { var oldest = 0; for (j in 1 until size) if (age[j] < age[oldest]) oldest = j; k = oldest }
            val f = midiHz(m.toFloat())
            o1[k].setHz(f * 1.0035f, sr); o2[k].setHz(f * 0.9965f, sr)
            val pan = if (notes.size > 1) -0.6f + 1.2f * i / (notes.size - 1) else 0f
            gl[k] = panL(pan); gr[k] = panR(pan)
            vel[k] = v * when (kind) { PadKind.SAW -> 0.05f; PadKind.CHOIR -> 0.11f; PadKind.ORGAN -> 0.06f; PadKind.SOFT -> 0.11f }
            age[k] = ++serial
            env[k].gateOn()
        }
    }

    fun render(dl: FloatArray, dr: FloatArray, sl: FloatArray, srr: FloatArray, off: Int, n: Int) {
        for (i in off until off + n) {
            var a = 0f; var b = 0f
            for (k in 0 until size) {
                val e = env[k]
                if (!e.active) continue
                val g = e.next() * vel[k]
                val y = when (kind) {
                    PadKind.SAW, PadKind.CHOIR -> (o1[k].saw() + o2[k].saw()) * g
                    PadKind.SOFT -> (o1[k].triangle() + o2[k].triangle()) * g
                    PadKind.ORGAN -> { val p = o1[k].phase; o1[k].sine(); var x = 0f; for (h in rank.indices) { val q = p * (h + 1); x += Sine.at01(q - q.toInt()) * rank[h] }; x * g }
                }
                a += y * gl[k]; b += y * gr[k]
            }
            var yl: Float; var yr: Float
            if (kind == PadKind.CHOIR) {
                yl = 0f; yr = 0f
                for (k in 0..2) { ml[k].process(a); mr[k].process(b); val w = if (k == 0) 1.1f else if (k == 1) 0.6f else 0.12f; yl += ml[k].bp * w; yr += mr[k].bp * w }
            } else { yl = fl.process(a); yr = fr.process(b) }
            dl[i] += yl; dr[i] += yr
            sl[i] += yl * 0.7f; srr[i] += yr * 0.7f
        }
    }
}

/** Analog pluck / bass / lead voices: two detuned saws (+ sub square), enveloped resonant SVF, tape saturation. */
private class PluckPool(private val sr: Float, private val size: Int) {
    private val o1 = Array(size) { BlepOsc() }
    private val o2 = Array(size) { BlepOsc() }
    private val o3 = Array(size) { BlepOsc() }
    private val flt = Array(size) { Svf() }
    private val amp = FloatArray(size); private val ampK = FloatArray(size)
    private val fenv = FloatArray(size); private val fenvK = FloatArray(size)
    private val base = FloatArray(size); private val envHz = FloatArray(size); private val q = FloatArray(size)
    private val sub = FloatArray(size)
    private val gl = FloatArray(size); private val gr = FloatArray(size)
    private val toEcho = BooleanArray(size)
    private val wait = IntArray(size); private val atk = IntArray(size)
    private var next = 0

    fun noteOn(f: Float, vel: Float, pan: Float, decay: Float, cutoff: Float, env: Float, res: Float, subAmt: Float, delay: Int, toEcho: Boolean = false) {
        if (vel <= 1e-4f) return
        var v = -1
        for (k in 0 until size) if (amp[k] < 1e-4f) { v = k; break }
        if (v < 0) { v = next; next = (next + 1) % size }
        o1[v].setHz(f * 1.004f, sr); o2[v].setHz(f * 0.996f, sr); o3[v].setHz(f * 0.5f, sr)
        amp[v] = vel * 0.22f
        ampK[v] = exp(-1f / (decay * sr))
        fenv[v] = 1f
        fenvK[v] = exp(-1f / (decay * 0.45f * sr))
        base[v] = cutoff; envHz[v] = env; q[v] = res; sub[v] = subAmt
        gl[v] = panL(pan); gr[v] = panR(pan)
        this.toEcho[v] = toEcho
        wait[v] = delay
        atk[v] = 0
        flt[v].reset()
    }

    fun render(dl: FloatArray, dr: FloatArray, sl: FloatArray, srr: FloatArray, el: FloatArray, er: FloatArray, off: Int, n: Int) {
        for (v in 0 until size) {
            if (amp[v] < 1e-4f) continue
            val f = flt[v]
            f.set(base[v] + envHz[v] * fenv[v], q[v], sr)
            var a = amp[v]; val ak = ampK[v]
            var w = wait[v]
            val atkN = 0.002f * sr
            for (i in off until off + n) {
                if (w > 0) { w--; continue }
                val at = atk[v]
                val ramp = if (at < atkN) at / atkN else 1f
                atk[v] = at + 1
                val x = o1[v].saw() + o2[v].saw() + (if (sub[v] > 0f) o3[v].square() * sub[v] else 0f)
                val y = tapeSat(f.process(x) * a * ramp, 1.4f)
                a *= ak
                val yl = y * gl[v]; val yr = y * gr[v]
                if (toEcho[v]) { el[i] += yl * 0.5f; er[i] += yr * 0.5f }
                dl[i] += yl; dr[i] += yr
                sl[i] += yl * 0.3f; srr[i] += yr * 0.3f
            }
            wait[v] = w
            amp[v] = a
            fenv[v] *= fenvK[v].pow(n.toFloat())
        }
    }
}

/** Kick, snare (into a short gated room), hats, shaker and an escapement tick. */
private class DrumKit(private val sr: Float, private val rng: Rng) {
    var level = 0f
    private var kAmp = 0f; private var kPh = 0f; private var kT = 0
    private val kK = t60Coef(0.35f, sr)
    private var sAmp = 0f; private var sTone = 0f; private var sPh = 0f
    private val sK = t60Coef(0.18f, sr); private val sTK = t60Coef(0.09f, sr)
    private val sBp = Svf().apply { set(1800f, 0.6f, sr) }
    private var hAmp = 0f; private var hK = t60Coef(0.05f, sr)
    private val hHp = Biquad().highpass(7000f, 0.7f, sr)
    private var shAmp = 0f
    private val shK = t60Coef(0.06f, sr)
    private val shBp = Svf().apply { set(6000f, 1.2f, sr) }
    private val tick = Array(3) { Reson() }
    private var tickExc = 0f
    private val tickExcK = t60Coef(0.002f, sr)

    fun kick(v: Float) { kAmp = v * 0.55f; kPh = 0f; kT = 0 }
    fun snare(v: Float) { sAmp = v * 0.22f; sTone = v * 0.2f; sPh = 0f }
    fun hat(v: Float) { hAmp = v * 0.08f; hK = t60Coef(if (rng.chance(0.12f)) 0.2f else 0.05f, sr) }
    fun shaker(v: Float) { shAmp = v * 0.06f }
    var tickPitch = 1f

    fun tick(v: Float, tick: Boolean) {
        val p = (if (tick) 1f else 0.9f) * tickPitch
        this.tick[0].set(3150f * p, 0.05f, sr); this.tick[1].set(4870f * p, 0.035f, sr); this.tick[2].set(640f * p, 0.03f, sr)
        tickExc += v * 0.5f
    }

    fun render(dl: FloatArray, dr: FloatArray, sl: FloatArray, srr: FloatArray, off: Int, n: Int) {
        for (i in off until off + n) {
            var mono = 0f
            var send = 0f
            if (kAmp > 1e-4f) {
                val tt = kT / sr
                kPh += 48f * (1f + 2.4f * exp(-tt / 0.03f)) / sr
                if (kPh >= 1f) kPh -= 1f
                mono += Sine.at01(kPh) * kAmp
                kAmp *= kK; kT++
            }
            if (sAmp > 1e-4f || sTone > 1e-4f) {
                sBp.process(rng.bi())
                sPh += 190f / sr; if (sPh >= 1f) sPh -= 1f
                val y = sBp.bp * sAmp * 2f + Sine.at01(sPh) * sTone
                mono += y; send += y * 1.5f
                sAmp *= sK; sTone *= sTK
            }
            var hats = 0f
            if (hAmp > 1e-4f) { hats += hHp.process(rng.bi()) * hAmp; hAmp *= hK }
            if (shAmp > 1e-4f) { shBp.process(rng.bi()); hats += shBp.bp * shAmp * 2f; shAmp *= shK }
            var tk = 0f
            if (tickExc > 1e-5f || tick[0].energy() > 1e-6f) {
                val x = rng.bi() * tickExc
                tickExc *= tickExcK
                tk = (tick[0].process(x) * 0.35f + tick[1].process(x) * 0.25f + tick[2].process(x) * 0.5f) * 0.25f
            }
            dl[i] += mono + hats * 0.8f + tk * 0.9f
            dr[i] += mono + hats * 1.2f + tk * 1.1f
            sl[i] += send + tk * 0.6f + hats * 0.2f
            srr[i] += send + tk * 0.6f + hats * 0.2f
        }
    }
}

/** The place a tone is played in: birds at dawn, the sea, rain, a garden, a warm amplifier, a night of insects ... */
private class AtmosGen(private val sr: Float, private val kind: Atmos, private val rng: Rng) {
    var level = 0.3f
    var progress = 0f
    private val noise = Noise(rng.nextLong())
    private val lp = Svf().apply { set(1200f, 0.6f, sr) }
    private val lp2 = OnePole().apply { set(300f, sr) }
    private var wavePh = rng.next()
    private var waveRate = 1f / 9f
    private var ctl = 0

    // Birds.
    private var birdIn = (6f * sr).toInt()
    private var chirpsLeft = 0
    private var chirpT = 0
    private var chirpLen = 1
    private var chirpGap = 0
    private var chirpF = 3000f
    private var chirpDepth = 0.3f
    private var chirpPh = 0f
    private var birdPan = 0f

    // Shimmer.
    private val dust = Array(4) { RotVoice() }
    private val dustNotes = intArrayOf(93, 97, 100, 102, 104, 105)
    private var gust = 0.5f

    // Fire: crackle pops on four resonators; they grow denser as the piece builds.
    private val pops = Array(4) { Reson() }
    private val popBurst = IntArray(4)
    private val popAmp = FloatArray(4)
    private val popL = FloatArray(4)
    private val popR = FloatArray(4)
    private var popNext = 0

    private fun spawnPops(n: Int) {
        var expected = (when (kind) { Atmos.GARDEN -> 20f; Atmos.HUM -> 2.5f; else -> 2f + 14f * clamp01(progress) }) * n / sr
        while (expected > 0f) {
            if (rng.next() < min(expected, 1f)) {
                val k = popNext; popNext = (popNext + 1) % 4
                if (kind == Atmos.GARDEN) pops[k].set(rng.range(800f, 3400f), rng.range(0.008f, 0.03f), sr) else pops[k].set(rng.range(600f, 3800f), rng.range(0.003f, 0.012f), sr)
                popBurst[k] = (rng.range(0.0003f, 0.001f) * sr).toInt() + 1
                popAmp[k] = rng.range(0.2f, 0.8f)
                val p = rng.bi() * 0.8f
                popL[k] = panL(p); popR[k] = panR(p)
            }
            expected -= 1f
        }
    }
    private var dustNext = 0
    private var dustIn = (2f * sr).toInt()

    // Mains hum; insects.
    private var hum = 0f
    private val bug = FloatArray(3); private val bugAm = FloatArray(3); private val bugG = FloatArray(3); private val bugLeft = IntArray(3); private val bugOn = BooleanArray(3)

    private fun pop4(): Float {
        var y = 0f
        for (k in 0 until 4) { var x = 0f; if (popBurst[k] > 0) { x = noise.white() * popAmp[k]; popBurst[k]-- }; y += pops[k].process(x) }
        return y
    }

    fun render(dl: FloatArray, dr: FloatArray, sl: FloatArray, srr: FloatArray, off: Int, n: Int) {
        if (kind == Atmos.FIRE || kind == Atmos.GARDEN || kind == Atmos.HUM) spawnPops(n)
        if (kind == Atmos.NIGHT) for (k in 0..2) { bugLeft[k] -= n; if (bugLeft[k] <= 0) { bugOn[k] = !bugOn[k]; bugLeft[k] = ((if (bugOn[k]) rng.range(0.5f, 1.4f) else rng.range(0.4f, 2.6f)) * sr).toInt() } }
        ctl -= n
        if (ctl <= 0) {
            ctl = 256
            when (kind) {
                Atmos.OCEAN -> {
                    val w = Sine.at01(wavePh)
                    lp.set(350f + 1400f * w * w, 0.5f, sr)
                }
                Atmos.RAIN -> lp.set(2600f, 0.5f, sr)
                Atmos.WIND -> { gust = 0.25f + 0.75f * Sine.at01(wavePh).let { it * it }; lp.set(260f + 520f * gust, 1.8f, sr) }
                Atmos.BREEZE, Atmos.GARDEN -> { gust = 0.3f + 0.7f * Sine.at01(wavePh).let { it * it }; lp.set(2500f + 2500f * gust, 0.7f, sr) }
                else -> lp.set(1200f, 0.6f, sr)
            }
        }
        for (i in off until off + n) {
            var yl = 0f; var yr = 0f; var send = 0f
            when (kind) {
                Atmos.AIR_BIRDS -> {
                    lp.process(noise.pink())
                    val y = lp.lp * 0.025f * level
                    yl += y; yr += y
                }
                Atmos.OCEAN -> {
                    wavePh += waveRate / sr; if (wavePh >= 1f) { wavePh -= 1f; waveRate = 1f / rng.range(7f, 12f) }
                    val w = Sine.at01(wavePh) * 0.5f + 0.5f
                    lp.process(noise.pink())
                    val y = lp.lp * (0.04f + 0.11f * w * w) * level
                    yl += y; yr += y * 0.9f + lp.bp * 0.01f * level
                    send += y * 0.3f
                }
                Atmos.RAIN -> {
                    lp.process(noise.pink())
                    val y = lp.bp * 0.08f * level
                    yl += y; yr += y
                }
                Atmos.WIND -> {
                    wavePh += waveRate / sr; if (wavePh >= 1f) { wavePh -= 1f; waveRate = 1f / rng.range(7f, 13f) }
                    lp.process(noise.pink())
                    val y = lp.bp * 0.13f * gust * level
                    yl += y; yr += y * 0.85f + lp.lp * 0.01f * level
                    send += y * 0.35f
                }
                Atmos.HUM -> {
                    hum += 100f / sr; if (hum >= 1f) hum -= 1f
                    val p2 = hum * 2f
                    val h = (Sine.at01(hum) + 0.4f * Sine.at01(p2 - p2.toInt())) * 0.012f * level
                    val p = pop4()
                    yl += h + p * 0.05f * level; yr += h + p * 0.05f * level
                }
                Atmos.NIGHT -> {
                    val y = lp2.lp(noise.pink()) * 0.05f * level
                    yl += y; yr += y
                    for (k in 0..2) {
                        bugG[k] += 0.0012f * ((if (bugOn[k]) 1f else 0f) - bugG[k])
                        bug[k] += (4100f + 420f * k) / sr; if (bug[k] >= 1f) bug[k] -= 1f
                        bugAm[k] += (29f + 5f * k) / sr; if (bugAm[k] >= 1f) bugAm[k] -= 1f
                        val e = 0.5f - 0.5f * Sine.cos01(bugAm[k]); val b = Sine.at01(bug[k]) * e * e * bugG[k] * 0.010f * level
                        yl += b * (0.4f + 0.3f * k); yr += b * (1f - 0.3f * k)
                    }
                }
                Atmos.GARDEN -> {
                    wavePh += waveRate / sr; if (wavePh >= 1f) { wavePh -= 1f; waveRate = 1f / rng.range(6f, 11f) }
                    lp.process(noise.pink())
                    val y = lp.bp * 0.03f * gust * level; val p = pop4() * 0.045f * level
                    yl += y + p * 0.6f; yr += y + p
                    send += p * 0.6f
                }
                Atmos.BREEZE -> {
                    wavePh += waveRate / sr; if (wavePh >= 1f) { wavePh -= 1f; waveRate = 1f / rng.range(6f, 11f) }
                    val pn = noise.pink()
                    lp.process(pn - lp2.lp(pn))
                    val y = lp.bp * 0.05f * gust * level
                    yl += y * 0.8f; yr += y * 1.2f
                    send += y * 0.3f
                }
                Atmos.FIRE -> {
                    val roar = lp2.lp(noise.brown()) * 0.12f * level * (0.4f + 0.6f * clamp01(progress))
                    var pl = 0f; var pr = 0f
                    for (k in 0 until 4) {
                        var x = 0f
                        if (popBurst[k] > 0) { x = noise.white() * popAmp[k]; popBurst[k]-- }
                        val y = pops[k].process(x)
                        pl += y * popL[k]; pr += y * popR[k]
                    }
                    yl += roar + pl * 0.1f * level; yr += roar + pr * 0.1f * level
                    send += (pl + pr) * 0.03f * level
                }
                Atmos.ROOM, Atmos.SHIMMER -> {
                    val y = lp2.lp(noise.brown()) * 0.1f * level
                    yl += y; yr += y
                }
            }
            dl[i] += yl; dr[i] += yr
            sl[i] += send; srr[i] += send
        }
        if (kind == Atmos.AIR_BIRDS && progress > 0.5f) birds(dl, dr, sl, srr, off, n)
        if (kind == Atmos.SHIMMER || kind == Atmos.BREEZE) shimmer(dl, dr, sl, srr, off, n)
    }

    private fun birds(dl: FloatArray, dr: FloatArray, sl: FloatArray, srr: FloatArray, off: Int, n: Int) {
        val vol = 0.035f * smoothstep(0.5f, 0.9f, progress)
        val gl = panL(birdPan); val gr = panR(birdPan)
        for (i in off until off + n) {
            if (chirpsLeft <= 0) {
                if (--birdIn <= 0) {
                    chirpsLeft = 3 + rng.int(4)
                    chirpF = rng.range(2600f, 4200f)
                    chirpDepth = rng.range(0.15f, 0.45f)
                    birdPan = rng.bi() * 0.8f
                    chirpT = 0; chirpGap = 0
                    chirpLen = (rng.range(0.04f, 0.09f) * sr).toInt()
                    birdIn = (rng.range(3f, 9f) * sr).toInt()
                }
                continue
            }
            if (chirpGap > 0) { chirpGap--; continue }
            val u = chirpT.toFloat() / chirpLen
            val f = chirpF * (1f + chirpDepth * Sine.at01(min(u, 0.999f) * 0.5f))
            chirpPh += f / sr; if (chirpPh >= 1f) chirpPh -= 1f
            val e = sin(PI_F * u)
            val y = Sine.at01(chirpPh) * e * e * vol
            dl[i] += y * gl; dr[i] += y * gr
            sl[i] += y; srr[i] += y
            if (++chirpT >= chirpLen) {
                chirpT = 0
                chirpsLeft--
                chirpGap = (rng.range(0.03f, 0.08f) * sr).toInt()
                chirpLen = (rng.range(0.04f, 0.09f) * sr).toInt()
                chirpF *= rng.range(0.92f, 1.08f)
            }
        }
    }

    private fun shimmer(dl: FloatArray, dr: FloatArray, sl: FloatArray, srr: FloatArray, off: Int, n: Int) {
        dustIn -= n
        if (dustIn <= 0) {
            val v = dust[dustNext]; dustNext = (dustNext + 1) % dust.size
            v.trigger(midiHz(dustNotes[rng.int(dustNotes.size)].toFloat()), rng.range(1f, 2.5f), rng.range(0.01f, 0.025f) * level, rng.bi() * 0.9f, sr)
            dustIn = (rng.range(1f, 4f) * sr).toInt()
        }
        for (v in dust) {
            if (!v.active) continue
            for (i in off until off + n) {
                val y = v.next()
                dl[i] += y * v.gl * 0.5f; dr[i] += y * v.gr * 0.5f
                sl[i] += y * v.gl; srr[i] += y * v.gr
            }
        }
    }
}
