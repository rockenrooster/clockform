package dev.clockform.clock.render

import dev.clockform.clock.core.BurstKind
import dev.clockform.clock.core.NumeralMotion
import dev.clockform.clock.core.SceneBus
import dev.clockform.clock.core.ThemeSpec
import dev.clockform.clock.core.TimerSnapshot
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** A fixed-capacity character buffer filled without allocation. */
internal class TextRun(capacity: Int) {
    val chars = CharArray(capacity)
    var len = 0
        private set

    fun clear() { len = 0 }
    fun str(): String = String(chars, 0, len)
    fun add(c: Char) { if (len < chars.size) chars[len++] = c }
    fun add2(n: Int) { add('0' + (n / 10) % 10); add('0' + n % 10) }
    fun addInt(n: Long) { if (n >= 10L) addInt(n / 10L); add('0' + (n % 10L).toInt()) }
    fun addInt(n: Int) = addInt(n.toLong())
    fun addStr(s: String) {
        var i = 0
        while (i < s.length) { add(s[i]); i++ }
    }
}

/**
 * Per-character animation state, indexed from the right end of a run (so numbers keep their slots). Each change
 * waits for its cascade delay, then runs the transition spring plus a "pop" spring (scale overshoot with a
 * secondary wobble), a light sweep and a particle puff.
 */
internal class GlyphSlots(val n: Int) {
    val cur = CharArray(n) { ' ' }
    val prev = CharArray(n) { ' ' }
    val prog = FloatArray(n) { 1f }
    val vel = FloatArray(n)
    val x = FloatArray(n)
    val xv = FloatArray(n)
    val seed = FloatArray(n)
    val placed = BooleanArray(n)
    val delay = FloatArray(n)
    val started = BooleanArray(n) { true }
    val pop = FloatArray(n)
    val popV = FloatArray(n)
    val sweepAt = FloatArray(n) { -1e9f }
    val puff = BooleanArray(n)
    /** Results of the last [sync]: animated changes, and the leftmost changed slot (-1 = none). */
    var changed = 0
        private set
    var topChanged = -1
        private set
    private var counter = 0

    /** Takes the run's new characters; animated changes cascade left to right, [stagger] seconds apart. */
    fun sync(run: TextRun, animate: Boolean, stagger: Float, rankStart: Int) {
        changed = 0
        topChanged = -1
        for (k in n - 1 downTo 0) {
            val c = if (k < run.len) run.chars[run.len - 1 - k] else ' '
            if (c == cur[k]) continue
            if (animate) {
                prev[k] = cur[k]
                prog[k] = 0f
                vel[k] = 0f
                seed[k] = (counter++ % 101) * 0.6180339f
                delay[k] = (rankStart + changed) * stagger
                started[k] = false
                if (prev[k] == ' ') placed[k] = false
                changed++
                if (k > topChanged) topChanged = k
            } else {
                prev[k] = ' '
                prog[k] = 1f
                vel[k] = 0f
                delay[k] = 0f
                started[k] = true
                pop[k] = 0f
                popV[k] = 0f
                placed[k] = false
            }
            cur[k] = c
        }
    }

    /** Advances delays and springs (substepped for stability). [kick] is the pop impulse at a change's start. */
    fun step(dt: Float, omega: Float, zeta: Float, time: Float, kick: Float) {
        val steps = ceil(dt * 240f).toInt().coerceIn(1, 32)
        val h = dt / steps
        for (k in 0 until n) {
            if (!started[k]) {
                delay[k] -= dt
                if (delay[k] > 0f) continue
                started[k] = true
                popV[k] += kick
                sweepAt[k] = time
                puff[k] = cur[k] != ' '
            }
            var p = prog[k]
            var v = vel[k]
            var q = pop[k]
            var qv = popV[k]
            val moving = !(p >= 1f && v == 0f)
            val popping = q != 0f || qv != 0f
            if (!moving && !popping) continue
            for (i in 0 until steps) {
                if (moving) {
                    val a = -omega * omega * (p - 1f) - 2f * zeta * omega * v
                    v += a * h
                    p += v * h
                }
                if (popping) {
                    val a = -POP_OMEGA * POP_OMEGA * q - 2f * POP_ZETA * POP_OMEGA * qv
                    qv += a * h
                    q += qv * h
                }
            }
            if (moving && abs(1f - p) < 0.002f && abs(v) < 0.02f) {
                p = 1f
                v = 0f
                if (cur[k] == ' ') placed[k] = false
            }
            if (popping && abs(q) < 0.001f && abs(qv) < 0.01f) {
                q = 0f
                qv = 0f
            }
            prog[k] = p
            vel[k] = v
            pop[k] = q
            popV[k] = qv
        }
    }

    fun settled(k: Int): Boolean = started[k] && prog[k] >= 1f && vel[k] == 0f

    companion object {
        private const val POP_OMEGA = 17f
        private const val POP_ZETA = 0.28f
    }
}

/**
 * The numerals and labels of all four modes for one theme: composes the strings, lays them out (theme heroScale /
 * heroY, insets, portrait or landscape), animates them and emits quads into the TextLayer. Also yields uHero.
 *
 * Animation (all amplitudes and durations scale with the motion setting; 0 = plain fades):
 * - digit changes per NumeralMotion with spring overshoot, a scale "pop" with secondary wobble, a light sweep
 *   (written into the text layer's b channel) and a particle puff from the glyph;
 * - simultaneous changes cascade left to right; minute / hour rollovers pulse the whole hero, sweep light across
 *   it and burst particles from its edge;
 * - mode changes: the incoming hero assembles glyph by glyph from depth, the outgoing one disperses;
 * - labels reveal letter by letter when they change; the ringing hero breathes with the alarm;
 * - running stopwatch hundredths roll continuously on motion-blurred reels.
 * Allocation-free per frame.
 */
internal class HeroText {
    private class ModeText {
        val main = TextRun(16)
        val small = TextRun(8)
        val sec = TextRun(64)
        val tag = TextRun(8)
        val mainSlots = GlyphSlots(16)
        val smallSlots = GlyphSlots(8)
        var smallAnimated = true
        /** Stopwatch hundredths roll on reels (running). */
        var reels = false
        var composed = false
        var prevWeight = 0f
        var entering = true
        var pulse = 0f
        var pulseV = 0f
        var sweepAt = -1e9f
        var flash = 0f
        val secPrev = CharArray(64)
        var secPrevLen = -1
        val secReveal = FloatArray(64) { -1e9f }
        val secChanged = FloatArray(64) { -1e9f }
        val secOld = CharArray(64)
        val secRoll = FloatArray(64) { -1e9f }
        val tagPrev = CharArray(8)
        var tagPrevLen = -1
        val tagReveal = FloatArray(8) { -1e9f }
        val tagChanged = FloatArray(8) { -1e9f }
        val tagOld = CharArray(8)
        val tagRoll = FloatArray(8) { -1e9f }
    }

    private val modes = Array(4) { ModeText() }

    /** uHero in target pixels (bottom-left origin). */
    var heroX = 0f
        private set
    var heroY = 0f
        private set
    var heroHx = 1f
        private set
    var heroHy = 1f
        private set
    /** Hero centre in surface pixels (top-left origin), for bursts without a position. */
    var heroScreenX = 0f
        private set
    var heroScreenY = 0f
        private set
    /** Settled (target, post-clamp, unslid) hero centre of SceneBus.mode, surface pixels; NaN before layout. */
    var settledX = Float.NaN
        private set
    var settledY = Float.NaN
        private set

    private var rs = 1f
    private var screenH = 1f
    private var motionAmt = 1f
    private var time = 0f

    // Current transforms (surface px): group scale about the hero centre, then per-glyph scale/offset.
    private var groupCx = 0f
    private var groupCy = 0f
    private var groupS = 1f
    private var tcx = 0f
    private var tcy = 0f
    private var gS = 1f
    private var gOffX = 0f
    private var gOffY = 0f
    /** Engine glint floor for the hero this mode (rollover flash, ringing breath); goes to the glint target, not b. */
    private var phaseFloor = 0f
    // Entrance outputs.
    private var eAlpha = 1f
    private var eScale = 1f
    private var eOffX = 0f
    private var eOffY = 0f

    private var fxRing: BurstRing? = null
    /** The idle timer is being dialled: its digit changes get puffs but no rollover flourish. */
    private var dialing = false
    private var fxTime = 0.0

    fun frame(
        s: SceneInputs, spec: ThemeSpec, atlas: AtlasData?, layer: TextLayer,
        screenW: Float, screenHeight: Float, renderScale: Float, dt: Float, time: Float,
        fx: BurstRing?,
    ) {
        rs = renderScale
        screenH = screenHeight
        this.time = time
        motionAmt = s.motion.coerceIn(0f, 1f)
        fxRing = fx
        fxTime = s.particleTime
        dialing = s.dialPreviewMs >= 0L && s.timerSnap.state == TimerSnapshot.State.IDLE
        layer.begin()
        layer.noExtras()
        val motion: NumeralMotion? = if (s.motion < 0.5f) null else spec.numeralMotion
        val omega: Float
        val zeta: Float
        when (motion) {
            NumeralMotion.ROLL -> { omega = 15f; zeta = 0.42f }
            NumeralMotion.FLIP -> { omega = 13f; zeta = 0.7f }
            NumeralMotion.DISSOLVE -> { omega = 6.5f; zeta = 1f }
            NumeralMotion.MORPH -> { omega = 8.5f; zeta = 0.6f }
            NumeralMotion.GLITCH -> { omega = 16f; zeta = 1f }
            null -> { omega = 9f; zeta = 1f }
        }
        val zetaEff = Ease.lerp(1f, zeta, motionAmt)
        val stagger = CASCADE * motionAmt
        val kick = POP_KICK * motionAmt
        val w = screenW
        val h = screenHeight
        val minSide = min(w, h)
        // The band left free by the UI. The hero sits exactly where the UI expects it (its timer dial is centred
        // on it): centred between the side insets, at heroY within the vertical band, sized to fit the band and
        // clamped so neither the numerals nor the label below cross an edge or an inset.
        val top = max(0f, s.insetTop).coerceAtMost(h * 0.6f)
        val bottom = max(top + h * 0.2f, h - max(0f, s.insetBottom))
        val bandL = max(0f, s.insetLeft).coerceAtMost(w * 0.7f)
        val bandR = max(bandL + w * 0.3f, w - max(0f, s.insetRight))
        val bandW = bandR - bandL
        val bandH = bottom - top
        val cx = (bandL + bandR) * 0.5f
        val margin = 0.05f * minSide
        val cy0 = top + spec.heroY * bandH
        val ringing = s.ringingRaw.coerceIn(0f, 1f)
        val breath = 0.5f + 0.5f * sin(time * (2f * PI.toFloat() * 0.75f))

        var accX = 0f
        var accY = 0f
        var accHx = 0f
        var accHy = 0f
        for (m in 0 until 4) {
            val mt = modes[m]
            compose(m, mt, s)
            val weight = s.modeW[m]
            val visible = weight > 0.002f && atlas != null
            val animate = visible && mt.composed
            mt.mainSlots.sync(mt.main, animate, stagger, 0)
            mt.smallSlots.sync(mt.small, animate && mt.smallAnimated, stagger, mt.mainSlots.changed)
            mt.secPrevLen = trackReveal(mt.sec, mt.secPrev, mt.secPrevLen, mt.secReveal, mt.secChanged, mt.secOld, mt.secRoll, animate)
            mt.tagPrevLen = trackReveal(mt.tag, mt.tagPrev, mt.tagPrevLen, mt.tagReveal, mt.tagChanged, mt.tagOld, mt.tagRoll, animate)
            if (animate && weight > 0.5f) flourish(m, mt)
            mt.composed = true
            val dw = weight - mt.prevWeight
            if (dw > 1e-4f) mt.entering = true else if (dw < -1e-4f) mt.entering = false
            mt.prevWeight = weight
            if (visible) {
                mt.mainSlots.step(dt, omega, zetaEff, time, kick)
                mt.smallSlots.step(dt, omega, zetaEff, time, kick * 0.7f)
            }
            // Hero pulse (underdamped) and rollover flash decay.
            if (mt.pulse != 0f || mt.pulseV != 0f) {
                val steps = ceil(dt * 240f).toInt().coerceIn(1, 32)
                val hh = dt / steps
                for (i in 0 until steps) {
                    val a = -PULSE_OMEGA * PULSE_OMEGA * mt.pulse - 2f * PULSE_ZETA * PULSE_OMEGA * mt.pulseV
                    mt.pulseV += a * hh
                    mt.pulse += mt.pulseV * hh
                }
                if (abs(mt.pulse) < 0.0005f && abs(mt.pulseV) < 0.005f) { mt.pulse = 0f; mt.pulseV = 0f }
            }
            mt.flash *= exp(-dt / 0.35f)

            // ---- layout ----
            var cap = min(spec.heroScale * minSide, (bandH - 2f * margin) / (1f + SEC_BELOW)).coerceAtLeast(8f)
            var emMain: Float
            var mainW: Float
            var smallW: Float
            if (atlas != null) {
                emMain = cap * atlas.big.em / atlas.big.capHeight
                mainW = runWidth(atlas, mt.main, true, emMain, 0f)
                smallW = runWidth(atlas, mt.small, true, emMain * SMALL, 0f)
            } else {
                emMain = cap / 0.7f
                mainW = cap * 0.62f * mt.main.len
                smallW = cap * 0.62f * SMALL * mt.small.len
            }
            var gap = if (mt.small.len > 0) cap * 0.1f else 0f
            var groupW = mainW + gap + smallW
            val maxW = bandW * 0.9f
            if (groupW > maxW) {
                val k = maxW / groupW
                cap *= k; emMain *= k; mainW *= k; smallW *= k; gap *= k
                groupW = maxW
            }
            val slide = (m - s.modePos) * bandW * 0.3f * motionAmt
            val left = cx - groupW * 0.5f
            val lo = top + margin + cap * 0.5f
            val hi = bottom - margin - cap * (0.5f + SEC_BELOW)
            val cy = if (hi > lo) cy0.coerceIn(lo, hi) else (lo + hi) * 0.5f
            val baseline = cy + cap * 0.5f
            if (m == SceneBus.mode.ordinal) {
                settledX = cx
                settledY = cy
            }
            accX += weight * (left + groupW * 0.5f + slide)
            accY += weight * (baseline - cap * 0.5f)
            accHx += weight * groupW * 0.5f
            accHy += weight * cap * 0.5f

            if (!visible || atlas == null) continue

            // ---- hero group transform: rollover pulse and ringing breath ----
            groupCx = cx + slide
            groupCy = cy
            groupS = (1f + PULSE_AMP * mt.pulse) * (1f + 0.06f * motionAmt * ringing * breath)
            phaseFloor = max(mt.flash, 0.35f * ringing * breath * motionAmt)
            val nTotal = mt.main.len + mt.small.len

            // ---- primary numerals ----
            emitAnimatedRun(layer, atlas, mt, mt.main, mt.mainSlots, left, slide, baseline, emMain, cap, weight, 0f, motion, dt, 0, nTotal, PUFF_MAIN)
            val smallX = left + mainW + gap
            if (mt.smallAnimated) {
                emitAnimatedRun(layer, atlas, mt, mt.small, mt.smallSlots, smallX, slide, baseline, emMain * SMALL, cap * SMALL, weight, 0.5f, motion, dt, mt.main.len, nTotal, PUFF_SMALL)
            } else if (mt.reels && motionAmt > 0.05f) {
                emitReels(layer, atlas, mt, s, smallX + slide, baseline, emMain * SMALL, cap * SMALL, cap, weight, mt.main.len, nTotal, dt)
            } else {
                emitStatic(layer, atlas, mt, mt.small, smallX + slide, baseline, emMain * SMALL, true, 0f, weight, 0f, mt.main.len, nTotal, cap, null, true)
            }
            groupS = 1f
            phaseFloor = 0f

            // ---- AM/PM marker, top-aligned at the right of the numerals ----
            if (mt.tag.len > 0) {
                val tagEm = cap * 0.16f
                val tagCap = tagEm * atlas.small.capHeight / atlas.small.em
                val tagX = if (mt.small.len > 0) smallX else left + mainW + cap * 0.08f
                emitStatic(layer, atlas, mt, mt.tag, tagX + slide, baseline - cap + tagCap, tagEm, false, 1f, weight, 0.08f, nTotal, nTotal + mt.tag.len, cap, mt.tagReveal, false, mt.tagOld, mt.tagRoll)
            }

            // ---- secondary line below ----
            if (mt.sec.len > 0) {
                var secEm = max(cap * 0.17f, minSide * 0.03f)
                var secW = runWidth(atlas, mt.sec, false, secEm, SEC_TRACK)
                if (secW > maxW) {
                    secEm *= maxW / secW
                    secW = maxW
                }
                val secCap = secEm * atlas.small.capHeight / atlas.small.em
                val secBase = min(baseline + cap * 0.32f + secCap * 1.6f, bottom - secEm * 0.35f)
                emitStatic(layer, atlas, mt, mt.sec, cx - secW * 0.5f + slide, secBase, secEm, false, 1f, weight, SEC_TRACK, 0, mt.sec.len, secEm * 3f, mt.secReveal, false, mt.secOld, mt.secRoll)
            }
        }
        heroScreenX = accX
        heroScreenY = accY
        heroX = accX * rs
        heroY = (screenH - accY) * rs
        heroHx = max(1f, accHx * rs)
        heroHy = max(1f, accHy * rs)
        layer.noClip()
        layer.noExtras()
        fxRing = null
    }

    /** Minute / hour rollovers (and a new next alarm): whole-hero pulse, light sweep, flash and an edge burst. */
    private fun flourish(m: Int, mt: ModeText) {
        val changed = mt.mainSlots.changed
        if (changed == 0 || (m == 2 && dialing)) return
        val top = mt.mainSlots.topChanged
        val level = when (m) {
            0 -> if (top >= 3) 2 else 1
            1 -> 1
            else -> if (top >= 6) 2 else if (top >= 3) 1 else 0
        }
        if (level == 0) return
        mt.pulseV += (if (level == 2) 5.5f else 3.2f) * motionAmt
        mt.sweepAt = time
        mt.flash = max(mt.flash, (if (level == 2) 1f else 0.6f) * motionAmt)
        if (motionAmt > 0.05f) {
            fxRing?.add(BurstKind.MILESTONE.ordinal, 0f, 0f, if (level == 2) 0.8f else 0.35f, fxTime, true)
        }
    }

    /**
     * Label change tracking: a structural change (length or any non-digit) reveals every letter with a stagger.
     * Digit-only changes never hide a character: they cross-roll (old out, new in, overlapping), or swap instantly
     * when that character changes faster than twice a second. Returns the new remembered length.
     */
    private fun trackReveal(
        run: TextRun, prev: CharArray, prevLen: Int, reveal: FloatArray, changed: FloatArray,
        old: CharArray, roll: FloatArray, animate: Boolean,
    ): Int {
        val n = min(run.len, prev.size)
        if (!animate || prevLen < 0) {
            for (j in 0 until n) { reveal[j] = -1e9f; roll[j] = -1e9f; prev[j] = run.chars[j] }
            return n
        }
        var structural = prevLen != n
        if (!structural) {
            for (j in 0 until n) {
                val a = run.chars[j]
                val b = prev[j]
                if (a != b && (!a.isDigit() || !b.isDigit())) { structural = true; break }
            }
        }
        val st = REVEAL_STAGGER * motionAmt
        for (j in 0 until n) {
            val c = run.chars[j]
            if (structural) {
                reveal[j] = time + j * st
                roll[j] = -1e9f
                changed[j] = time
            } else if (c != prev[j]) {
                if (time - changed[j] >= 0.5f) {
                    old[j] = prev[j]
                    roll[j] = time
                } else {
                    roll[j] = -1e9f
                }
                changed[j] = time
            }
            prev[j] = c
        }
        return n
    }

    /** Per-glyph entrance / exit for mode changes: fly in from depth with a stagger, or disperse. */
    private fun entrance(w: Float, j: Int, n: Int, entering: Boolean, cap: Float, seed: Float) {
        if (motionAmt < 0.01f) {
            eAlpha = w; eScale = 1f; eOffX = 0f; eOffY = 0f
            return
        }
        val st = if (n > 1) min(0.07f, 0.45f / (n - 1)) * motionAmt else 0f
        val p = ((w - j * st) / (1f - (n - 1) * st)).coerceIn(0f, 1f)
        if (p >= 1f) {
            eAlpha = 1f; eScale = 1f; eOffX = 0f; eOffY = 0f
            return
        }
        if (entering) {
            val e = backOut(p)
            eScale = 1f + (1f - e) * 0.9f * motionAmt
            eOffX = 0f
            eOffY = (1f - e) * cap * 0.25f * motionAmt
            eAlpha = Ease.smoothstep(0f, 0.55f, p)
        } else {
            val q = 1f - p
            eScale = 1f + 0.25f * q * motionAmt
            eOffX = (hash(seed + j * 1.37f) - 0.5f) * cap * 1.4f * q * motionAmt
            eOffY = -(0.3f + 0.7f * hash(seed + j * 2.11f + 1.7f)) * cap * 0.9f * q * motionAmt
            eAlpha = 1f - Ease.smoothstep(0f, 0.75f, q)
        }
    }

    private fun backOut(p: Float): Float {
        val c1 = 1.70158f
        val c3 = c1 + 1f
        val t = p - 1f
        return 1f + c3 * t * t * t + c1 * t * t
    }

    // ---- composition ------------------------------------------------------------------------------------------------

    private val flat = ModeText()

    /**
     * For [FlatSceneView] (no OpenGL ES 3): the same words the engine would show for mode [m], as plain strings in
     * [out]: 0 main numerals, 1 small (seconds / hundredths), 2 secondary line, 3 AM/PM tag. Allocates; not for the GL loop.
     */
    internal fun plain(m: Int, s: SceneInputs, out: Array<String>) {
        compose(m, flat, s)
        out[0] = flat.main.str(); out[1] = flat.small.str(); out[2] = flat.sec.str(); out[3] = flat.tag.str()
    }

    private fun compose(m: Int, mt: ModeText, s: SceneInputs) {
        mt.main.clear(); mt.small.clear(); mt.sec.clear(); mt.tag.clear()
        mt.smallAnimated = true
        mt.reels = false
        if (s.ringingRaw > 0f && s.ringingMinuteOfDay >= 0) {
            appendClock(mt.main, s.ringingMinuteOfDay, s, mt.tag)
            mt.sec.addStr(s.dateString)
            return
        }
        when (m) {
            0 -> {
                appendClock(mt.main, s.hour * 60 + s.minute, s, mt.tag)
                mt.small.add2(s.second)
                mt.sec.addStr(s.dateString)
            }
            1 -> {
                val next = s.nextAlarmAt
                if (next > 0L) {
                    val local = next + s.offsetAt(next)
                    appendClock(mt.main, Math.floorMod(local / 60_000L, 1440L).toInt(), s, mt.tag)
                    val mins = max(0L, (next - s.nowWall + 59_999L) / 60_000L)
                    val d = mins / 1440L
                    val hh = (mins % 1440L) / 60L
                    val mm = mins % 60L
                    mt.sec.addStr("IN ")
                    if (d > 0L) {
                        mt.sec.addInt(d); mt.sec.add('D')
                        if (hh > 0L) { mt.sec.add(' '); mt.sec.addInt(hh); mt.sec.add('H') }
                    } else if (hh > 0L) {
                        mt.sec.addInt(hh); mt.sec.add('H')
                        if (mm > 0L) { mt.sec.add(' '); mt.sec.addInt(mm); mt.sec.add('M') }
                    } else {
                        mt.sec.addInt(max(1L, mm)); mt.sec.add('M')
                    }
                } else {
                    mt.main.addStr("--:--")
                    mt.sec.addStr("NO ALARM")
                }
            }
            2 -> {
                val snap = s.timerSnap
                val preview = s.dialPreviewMs
                val rem = if (preview >= 0L) preview else snap.remainingAt(s.nowElapsed)
                val total = (rem + 999L) / 1000L
                val hh = total / 3600L
                if (hh > 0L) { mt.main.addInt(hh); mt.main.add(':') }
                mt.main.add2(((total / 60L) % 60L).toInt())
                mt.main.add(':')
                mt.main.add2((total % 60L).toInt())
                // Other timers (never the focused one, which the hero shows) take the label line when there are any.
                if (appendOtherTimers(mt.sec, s)) {
                    // shown
                } else if (preview < 0L) when (snap.state) {
                    TimerSnapshot.State.RUNNING -> {
                        val end = s.nowWall + rem
                        val local = end + s.offsetAt(end)
                        mt.sec.addStr("ENDS ")
                        appendClock(mt.sec, Math.floorMod(local / 60_000L, 1440L).toInt(), s, null)
                    }
                    TimerSnapshot.State.PAUSED -> mt.sec.addStr("PAUSED")
                    TimerSnapshot.State.RINGING -> mt.sec.addStr("TIME'S UP")
                    TimerSnapshot.State.IDLE -> {}
                }
            }
            else -> {
                val snap = s.swSnap
                val el = snap.elapsedAt(s.nowElapsed)
                appendDuration(mt.main, mt.small, el)
                mt.smallAnimated = false
                mt.reels = snap.running
                val laps = snap.laps
                if (laps.isNotEmpty()) {
                    mt.sec.addStr("LAP ")
                    mt.sec.addInt(laps.size + 1)
                    mt.sec.addStr("  ")
                    appendDuration(mt.sec, mt.sec, el - laps[laps.size - 1])
                }
            }
        }
    }

    /**
     * The non-focused, non-idle timers, soonest end first (ringing, then running, then paused), e.g.
     * "TEA 2:31 · 8:02 · +2". False when there are none. Allocation-free.
     */
    private fun appendOtherTimers(run: TextRun, s: SceneInputs): Boolean {
        val list = s.timers
        val focus = s.timerSnap.id
        val now = s.nowElapsed
        var count = 0
        var best1 = -1
        var best2 = -1
        var k1 = Long.MAX_VALUE
        var k2 = Long.MAX_VALUE
        for (i in 0 until list.size) {
            val t = list[i]
            if (t.id == focus || t.state == TimerSnapshot.State.IDLE) continue
            count++
            val key = when (t.state) {
                TimerSnapshot.State.RINGING -> -1L
                TimerSnapshot.State.RUNNING -> t.remainingAt(now)
                else -> 1_000_000_000_000L + t.remainingAt(now)
            }
            if (key < k1) {
                best2 = best1; k2 = k1; best1 = i; k1 = key
            } else if (key < k2) {
                best2 = i; k2 = key
            }
        }
        if (count == 0) return false
        appendTimer(run, list[best1], now)
        if (best2 >= 0) { run.addStr(" \u00B7 "); appendTimer(run, list[best2], now) }
        if (count > 2) { run.addStr(" \u00B7 +"); run.addInt(count - 2) }
        return true
    }

    private fun appendTimer(run: TextRun, t: TimerSnapshot, now: Long) {
        val label = t.label
        var n = 0
        var i = 0
        while (i < label.length && n < 8) {
            val c = label[i]
            if (!c.isWhitespace() || n > 0) { run.add(c.uppercaseChar()); n++ }
            i++
        }
        if (n > 0) run.add(' ')
        if (t.state == TimerSnapshot.State.RINGING) {
            run.addStr("DONE")
            return
        }
        val total = (t.remainingAt(now) + 999L) / 1000L
        val hh = total / 3600L
        if (hh > 0L) {
            run.addInt(hh); run.add(':'); run.add2(((total / 60L) % 60L).toInt())
        } else {
            run.addInt(total / 60L)
        }
        run.add(':')
        run.add2((total % 60L).toInt())
    }

    /** H:MM or HH:MM; 12-hour marker goes to [tag] (or after a space in [run] when tag is null). */
    private fun appendClock(run: TextRun, minuteOfDay: Int, s: SceneInputs, tag: TextRun?) {
        val hour = (minuteOfDay / 60) % 24
        val minute = minuteOfDay % 60
        if (s.use24h) {
            run.add2(hour)
        } else {
            var h12 = hour % 12
            if (h12 == 0) h12 = 12
            run.addInt(h12)
        }
        run.add(':')
        run.add2(minute)
        if (!s.use24h) {
            val marker = if (hour < 12) s.amString else s.pmString
            if (tag != null) tag.addStr(marker) else { run.add(' '); run.addStr(marker) }
        }
    }

    /** [H:]MM:SS into [run], then .cc into [cs]. */
    private fun appendDuration(run: TextRun, cs: TextRun, ms0: Long) {
        val ms = max(0L, ms0)
        val totalS = ms / 1000L
        val hh = totalS / 3600L
        if (hh > 0L) { run.addInt(hh); run.add(':') }
        run.add2(((totalS / 60L) % 60L).toInt())
        run.add(':')
        run.add2((totalS % 60L).toInt())
        cs.add('.')
        cs.add2(((ms / 10L) % 100L).toInt())
    }

    // ---- layout helpers ---------------------------------------------------------------------------------------------

    private fun advance(atlas: AtlasData, g: Int, em: Float): Float {
        if (g < 0) return em * 0.28f
        val t = atlas.tier(g)
        return (atlas.glyphAdv[g] + t.tracking) * em / t.em
    }

    private fun runWidth(atlas: AtlasData, run: TextRun, preferBig: Boolean, em: Float, extraTrack: Float): Float {
        var width = 0f
        for (i in 0 until run.len) width += advance(atlas, glyphOf(atlas, run.chars[i], preferBig), em) + extraTrack * em
        if (run.len > 0) width -= extraTrack * em
        return width
    }

    private fun glyphOf(atlas: AtlasData, c: Char, preferBig: Boolean): Int = if (c == ' ') -1 else atlas.glyph(c, preferBig)

    // ---- emission ---------------------------------------------------------------------------------------------------

    /**
     * Unanimated characters (labels, markers, paused hundredths) with the mode entrance and, when [reveal] is given,
     * the per-letter reveal. [hero] marks hero numerals (group transform and phase floor apply).
     */
    private fun emitStatic(
        layer: TextLayer, atlas: AtlasData, mt: ModeText, run: TextRun, startX: Float, baseY: Float, em: Float,
        preferBig: Boolean, channel: Float, weight: Float, extraTrack: Float, jBase: Int, nTotal: Int, cap: Float,
        reveal: FloatArray?, hero: Boolean, old: CharArray? = null, roll: FloatArray? = null,
    ) {
        var pen = startX
        layer.noClip()
        layer.noExtras()
        layer.channel = channel
        layer.kind = 0f
        layer.t = 0f
        layer.phase = 0f
        layer.glow = if (hero) phaseFloor else 0f
        val saveGroup = groupS
        if (!hero) groupS = 1f
        for (i in 0 until run.len) {
            val g = glyphOf(atlas, run.chars[i], preferBig)
            val adv = advance(atlas, g, em)
            if (g >= 0) {
                entrance(weight, jBase + i, nTotal, mt.entering, cap, 0.37f + i * 0.618034f)
                var alpha = eAlpha
                var sc = eScale
                var oy = eOffY
                if (reveal != null && i < reveal.size) {
                    val rp = ((time - reveal[i]) / REVEAL_TIME).coerceIn(0f, 1f)
                    if (rp < 1f) {
                        val e = backOut(rp)
                        alpha *= Ease.smoothstep(0f, 0.6f, rp)
                        sc *= 1f + (1f - e) * 0.6f * motionAmt
                        oy += (1f - e) * em * 0.7f * motionAmt
                    }
                }
                layer.id = fract(0.37f + i * 0.618034f)
                tcx = pen + adv * 0.5f
                tcy = baseY - em * 0.35f
                gS = sc
                gOffX = eOffX
                // Digit-only change: cross-roll, the old character rising out while the new one rises in.
                val u = if (roll != null && old != null && i < roll.size && motionAmt > 0.01f) (time - roll[i]) / ROLL_TIME else 1f
                if (u in 0f..1f && old != null) {
                    val d = em * 0.45f * motionAmt
                    val gOld = glyphOf(atlas, old[i], preferBig)
                    if (gOld >= 0) {
                        layer.alpha = alpha * (1f - Ease.smoothstep(0.45f, 1f, u))
                        gOffY = oy - u * d
                        glyphQuad(layer, atlas, gOld, -1, pen, baseY, em, 0f, 1f, 0f)
                    }
                    layer.alpha = alpha * Ease.smoothstep(0f, 0.55f, u)
                    gOffY = oy + (1f - u) * d
                } else {
                    layer.alpha = alpha
                    gOffY = oy
                }
                glyphQuad(layer, atlas, g, -1, pen, baseY, em, 0f, 1f, 0f)
            }
            pen += adv + extraTrack * em
        }
        groupS = saveGroup
        resetGlyph()
    }

    private fun resetGlyph() {
        gS = 1f; gOffX = 0f; gOffY = 0f
    }

    private fun emitAnimatedRun(
        layer: TextLayer, atlas: AtlasData, mt: ModeText, run: TextRun, slots: GlyphSlots, startX: Float, slide: Float,
        baseY: Float, em: Float, cap: Float, weight: Float, idBase: Float, motion: NumeralMotion?, dt: Float,
        jBase: Int, nTotal: Int, puffCount: Int,
    ) {
        // Glide every slot to its pen position (numbers that change width re-centre smoothly).
        var pen = startX
        val om = 13f
        val f = 1f + 2f * dt * om
        val hoo = dt * om * om
        val hhoo = dt * hoo
        val inv = 1f / (f + hhoo)
        for (i in 0 until run.len) {
            val k = run.len - 1 - i
            if (k >= slots.n) { pen += advance(atlas, glyphOf(atlas, run.chars[i], true), em); continue }
            if (!slots.placed[k]) {
                slots.x[k] = pen
                slots.xv[k] = 0f
                slots.placed[k] = true
            } else {
                val x = slots.x[k]
                val v = slots.xv[k]
                slots.x[k] = (f * x + dt * v + hhoo * pen) * inv
                slots.xv[k] = (v + hoo * (pen - x)) * inv
            }
            pen += advance(atlas, glyphOf(atlas, run.chars[i], true), em)
        }
        layer.channel = 0f
        for (k in 0 until slots.n) {
            if (slots.cur[k] == ' ' && (slots.prev[k] == ' ' || slots.settled(k))) continue
            if (!slots.placed[k]) continue
            val j = (jBase + run.len - 1 - k).coerceAtLeast(jBase)
            val penX = slots.x[k] + slide
            val gN = glyphOf(atlas, if (slots.cur[k] != ' ') slots.cur[k] else slots.prev[k], true)
            val adv = advance(atlas, gN, em)
            entrance(weight, j, nTotal, mt.entering, cap, slots.seed[k] + idBase)
            tcx = penX + adv * 0.5f
            tcy = baseY - cap * 0.5f
            val pop = slots.pop[k]
            gS = eScale * (1f + POP_AMP * pop)
            gOffX = eOffX
            gOffY = eOffY - pop * cap * 0.06f

            // Light sweep: this glyph's own (after its change) or the hero-wide rollover sweep, whichever is brighter.
            val u = (time - slots.sweepAt[k]) / SWEEP_TIME
            var sPos = 0f
            var sAmt = 0f
            if (u in 0f..1f) { sPos = -0.25f + 1.5f * u; sAmt = (1f - u) * motionAmt }
            val ug = (time - mt.sweepAt - j * 0.05f) / (SWEEP_TIME * 1.3f)
            if (ug in 0f..1f) {
                val amt = (1f - ug) * 1.2f * motionAmt
                if (amt > sAmt) { sAmt = amt; sPos = -0.25f + 1.5f * ug }
            }
            layer.c0 = sPos
            layer.c1 = sAmt

            // Particle puff from the glyph as its change begins (front theme only).
            if (slots.puff[k]) {
                slots.puff[k] = false
                val ring = fxRing
                if (ring != null && weight > 0.6f && motionAmt > 0.05f) {
                    ring.add(BurstKind.TAP.ordinal, tcx, tcy, 0.7f * motionAmt, fxTime, false, puffCount, 0.35f)
                }
            }
            emitSlot(layer, atlas, slots, k, penX, baseY, em, cap, weight * eAlpha,
                fract(0.13f + (k + 1) * 0.618034f + idBase), motion)
        }
        layer.noExtras()
        resetGlyph()
    }

    /** Running stopwatch hundredths: '.', then two digit reels rolling continuously with motion blur. */
    private fun emitReels(
        layer: TextLayer, atlas: AtlasData, mt: ModeText, s: SceneInputs, startX: Float, baseY: Float, em: Float,
        cap: Float, heroCap: Float, weight: Float, jBase: Int, nTotal: Int, dt: Float,
    ) {
        val el = s.swSnap.elapsedAt(s.nowElapsed)
        var pen = startX
        layer.noExtras()
        layer.channel = 0f
        val gDot = glyphOf(atlas, '.', true)
        val advDot = advance(atlas, gDot, em)
        if (gDot >= 0) {
            entrance(weight, jBase, nTotal, mt.entering, heroCap, 0.5f)
            layer.noClip()
            layer.alpha = weight * eAlpha
            layer.kind = 0f
            layer.t = 0f
            layer.phase = 0f
            layer.glow = phaseFloor
            layer.id = 0.71f
            tcx = pen + advDot * 0.5f
            tcy = baseY - cap * 0.5f
            gS = eScale; gOffX = eOffX; gOffY = eOffY
            glyphQuad(layer, atlas, gDot, -1, pen, baseY, em, 0f, 1f, 0f)
        }
        pen += advDot
        val frameT = dt.coerceIn(1f / 144f, 1f / 30f)
        for (r in 0 until 2) {
            // r = 0: tenths reel (10 digits/s); r = 1: hundredths reel (100 digits/s).
            val u = if (r == 0) (el % 1000L) / 100f else (el % 100L) / 10f
            val rate = if (r == 0) 10f else 100f
            val d0 = floor(u).toInt() % 10
            val frac = u - floor(u)
            val g0 = glyphOf(atlas, '0' + d0, true)
            val g1 = glyphOf(atlas, '0' + (d0 + 1) % 10, true)
            val adv = advance(atlas, g0, em)
            if (g0 >= 0 && g1 >= 0) {
                entrance(weight, jBase + 1 + r, nTotal, mt.entering, heroCap, 1.3f + r)
                val tier = atlas.tier(g0)
                val sc = em / tier.em
                val dist = cap * 1.25f
                // Motion blur of one frame's travel, capped so the reel reads as blurred digits, not a smear.
                val blurAtlas = (rate * dist * frameT * motionAmt).coerceAtMost(cap * 0.45f) / sc
                tcx = pen + adv * 0.5f
                tcy = baseY - cap * 0.5f
                gS = eScale; gOffX = eOffX; gOffY = eOffY
                layer.phase = 0f
                layer.glow = phaseFloor
                layer.id = fract(0.29f + r * 0.618034f)
                layer.kind = 4f
                layer.t = blurAtlas
                layer.noClip()
                // A drum of digits, no clip: the neighbours above and below compress and erode away smoothly.
                val radius = cap * DRUM_RADIUS
                for (k in -1..2) {
                    val gk = glyphOf(atlas, '0' + Math.floorMod(d0 + k, 10), true)
                    if (gk >= 0) drumGlyph(layer, atlas, gk, pen, baseY, em, cap, radius, (k - frac) * DRUM_STEP, weight * eAlpha)
                }
            }
            pen += adv
        }
        layer.kind = 0f
        layer.t = 0f
        layer.noExtras()
        resetGlyph()
    }

    private fun emitSlot(
        layer: TextLayer, atlas: AtlasData, slots: GlyphSlots, k: Int, penX: Float, baseY: Float, em: Float,
        cap: Float, alphaMode: Float, id: Float, motion: NumeralMotion?,
    ) {
        val gN = glyphOf(atlas, slots.cur[k], true)
        layer.id = id
        layer.glow = phaseFloor
        layer.noClip()
        layer.kind = 0f
        layer.t = 0f
        if (slots.settled(k)) {
            if (gN >= 0) {
                layer.phase = 0f
                layer.alpha = alphaMode
                glyphQuad(layer, atlas, gN, -1, penX, baseY, em, 0f, 1f, 0f)
            }
            return
        }
        val waiting = !slots.started[k]
        val pr = slots.prog[k]
        val q = pr.coerceIn(0f, 1f)
        val gO = glyphOf(atlas, slots.prev[k], true)
        // b = this glyph's NumeralMotion transition phase only (contract); 0 while waiting in the cascade.
        layer.phase = if (waiting) 0f else abs(1f - pr).coerceIn(0f, 1f)
        val sameTier = gO >= 0 && gN >= 0 && atlas.tier(gO) === atlas.tier(gN)
        if (gO < 0 || gN < 0 || motion == null || !sameTier) {
            // Appear / vanish / reduced motion: a soft fade (by SDF erosion).
            if (gO >= 0) { layer.alpha = alphaMode * (1f - q); glyphQuad(layer, atlas, gO, -1, penX, baseY, em, 0f, 1f, 0f) }
            if (gN >= 0) { layer.alpha = alphaMode * q; glyphQuad(layer, atlas, gN, -1, penX, baseY, em, 0f, 1f, 0f) }
            return
        }
        when (motion) {
            NumeralMotion.ROLL -> {
                // Odometer drum: the old digit turns up and away, the new one turns in from below (overshoot = the
                // drum rocking past centre). Unclipped: digits compress and erode to nothing before the horizon.
                val r = cap * DRUM_RADIUS
                // Step = the erosion horizon, so the incoming digit starts and the outgoing one ends fully invisible.
                drumGlyph(layer, atlas, gO, penX, baseY, em, cap, r, -pr * DRUM_FADE1, alphaMode)
                drumGlyph(layer, atlas, gN, penX, baseY, em, cap, r, (1f - pr) * DRUM_FADE1, alphaMode)
            }
            NumeralMotion.FLIP -> {
                val tier = atlas.tier(gN)
                val sc = em / tier.em
                val cellTop = baseY - tier.baseline * sc
                val cellBottom = cellTop + tier.cellH * sc
                val yc = baseY - cap * 0.5f
                val hTop = yc - cellTop
                val hBot = cellBottom - yc
                layer.alpha = alphaMode
                if (q < 0.5f) {
                    val fold = cos(q * PI.toFloat())
                    clipScreen(layer, -1e6f, -1e6f, 1e6f, yc - fold * hTop)
                    glyphQuad(layer, atlas, gN, -1, penX, baseY, em, 0f, 1f, 0f)
                    clipScreen(layer, -1e6f, -1e6f, 1e6f, yc)
                    glyphQuad(layer, atlas, gO, -1, penX, baseY, em, 0f, fold, yc)
                    clipScreen(layer, -1e6f, yc, 1e6f, 1e6f)
                    glyphQuad(layer, atlas, gO, -1, penX, baseY, em, 0f, 1f, 0f)
                } else {
                    val fold = -cos(q * PI.toFloat())
                    clipScreen(layer, -1e6f, -1e6f, 1e6f, yc)
                    glyphQuad(layer, atlas, gN, -1, penX, baseY, em, 0f, 1f, 0f)
                    clipScreen(layer, -1e6f, yc, 1e6f, 1e6f)
                    glyphQuad(layer, atlas, gN, -1, penX, baseY, em, 0f, fold, yc)
                    clipScreen(layer, -1e6f, yc + fold * hBot, 1e6f, 1e6f)
                    glyphQuad(layer, atlas, gO, -1, penX, baseY, em, 0f, 1f, 0f)
                }
            }
            NumeralMotion.DISSOLVE -> {
                layer.alpha = alphaMode
                layer.kind = 2f
                layer.t = q
                glyphQuad(layer, atlas, gO, -1, penX, baseY, em, 0f, 1f, 0f)
                layer.t = 1f - q
                glyphQuad(layer, atlas, gN, -1, penX, baseY, em, 0f, 1f, 0f)
            }
            NumeralMotion.MORPH -> {
                layer.alpha = alphaMode
                layer.kind = 1f
                layer.t = pr
                glyphQuad(layer, atlas, gO, gN, penX, baseY, em, 0f, 1f, 0f)
            }
            NumeralMotion.GLITCH -> {
                layer.alpha = alphaMode
                layer.kind = 3f
                layer.t = q
                val jitter = if (waiting) 0f else (hash(slots.seed[k] + floor(time * 30f)) - 0.5f) * cap * 0.08f * (1f - q)
                glyphQuad(layer, atlas, gO, gN, penX + jitter, baseY, em, 0f, 1f, 0f)
            }
        }
        layer.noClip()
    }

    /**
     * One digit on a drum at angle [theta] (radians, positive = below the centre line): offset by r·sin, compressed
     * vertically by cos, and eroded (alpha by SDF erosion) to nothing well before the horizon, so nothing is ever
     * clipped or cut.
     */
    private fun drumGlyph(
        layer: TextLayer, atlas: AtlasData, g: Int, penX: Float, baseY: Float, em: Float, cap: Float,
        radius: Float, theta: Float, alpha: Float,
    ) {
        val fade = 1f - Ease.smoothstep(DRUM_FADE0, DRUM_FADE1, abs(theta))
        val c = cos(theta)
        if (fade <= 0.002f || c <= 0.05f) return
        layer.alpha = alpha * fade
        val off = radius * sin(theta)
        glyphQuad(layer, atlas, g, -1, penX, baseY, em, off, c, baseY - cap * 0.5f + off)
    }

    // Surface-pixel transform: per-glyph scale/offset about (tcx, tcy), then the group scale about the hero centre.
    private fun tx(x: Float): Float = groupCx + (tcx + (x - tcx) * gS + gOffX - groupCx) * groupS
    private fun ty(y: Float): Float = groupCy + (tcy + (y - tcy) * gS + gOffY - groupCy) * groupS

    /** Clip in surface pixels (top-left origin, before transforms) -> target pixels. */
    private fun clipScreen(layer: TextLayer, x0: Float, yTop: Float, x1: Float, yBottom: Float) {
        layer.clip(tx(x0) * rs, (screenH - ty(yBottom)) * rs, tx(x1) * rs, (screenH - ty(yTop)) * rs)
    }

    /** A glyph cell placed by its pen origin (surface pixels), optionally offset and squashed vertically about [yc]. */
    private fun glyphQuad(
        layer: TextLayer, atlas: AtlasData, gA: Int, gB: Int, penX: Float, baseY: Float, em: Float,
        offY: Float, yScale: Float, yc: Float,
    ) {
        if (yScale <= 0.002f || layer.alpha <= 0.002f) return
        val tier = atlas.tier(gA)
        val s = em / tier.em
        val left = penX - tier.penX * s
        var top = baseY + offY - tier.baseline * s
        var bottom = top + tier.cellH * s
        val right = left + tier.cellW * s
        if (yScale != 1f) {
            top = yc + (top - yc) * yScale
            bottom = yc + (bottom - yc) * yScale
        }
        layer.scale = s * rs * gS * groupS
        layer.spread = tier.spread
        val aw = atlas.width.toFloat()
        val ah = atlas.height.toFloat()
        val b = if (gB >= 0) gB else gA
        if (layer.kind == 4f) {
            layer.c0 = atlas.glyphY[gA] / ah
            layer.c1 = (atlas.glyphY[gA] + tier.cellH) / ah
        }
        layer.quad(
            tx(left) * rs, (screenH - ty(bottom)) * rs, tx(right) * rs, (screenH - ty(top)) * rs,
            atlas.glyphX[gA] / aw, atlas.glyphY[gA] / ah, (atlas.glyphX[gA] + tier.cellW) / aw, (atlas.glyphY[gA] + tier.cellH) / ah,
            atlas.glyphX[b] / aw, atlas.glyphY[b] / ah, (atlas.glyphX[b] + tier.cellW) / aw, (atlas.glyphY[b] + tier.cellH) / ah,
        )
    }

    private fun fract(x: Float): Float = x - floor(x)
    private fun hash(x: Float): Float = fract(sin(x * 12.9898f) * 43758.547f)

    companion object {
        /** Seconds / centiseconds size relative to the hero numerals. */
        private const val SMALL = 0.36f
        /** Room kept below the numerals for the label line, in hero cap heights. */
        private const val SEC_BELOW = 0.62f
        /** Extra letter spacing (em) of the uppercase labels. */
        private const val SEC_TRACK = 0.14f
        /** Cascade offset between simultaneously changing digits (s, at full motion). */
        private const val CASCADE = 0.04f
        /** Pop impulse and amplitude (glyph scale overshoot with wobble). */
        private const val POP_KICK = 2.6f
        private const val POP_AMP = 1f
        /** Whole-hero pulse spring on rollovers. */
        private const val PULSE_OMEGA = 10f
        private const val PULSE_ZETA = 0.3f
        private const val PULSE_AMP = 0.08f
        private const val SWEEP_TIME = 0.5f
        private const val REVEAL_TIME = 0.45f
        private const val REVEAL_STAGGER = 0.03f
        /** Digit drum (ROLL motion and stopwatch reels): angle between digits, radius in cap heights, erosion band. */
        private const val DRUM_STEP = 0.9f
        private const val DRUM_RADIUS = 1.25f
        private const val DRUM_FADE0 = 0.45f
        private const val DRUM_FADE1 = 1.05f
        /** Cross-roll of a label digit that changed (s). */
        private const val ROLL_TIME = 0.24f
        /** Puff particles at ULTRA (scaled by quality) for hero digits and small digits. */
        private const val PUFF_MAIN = 18
        private const val PUFF_SMALL = 7
    }
}
