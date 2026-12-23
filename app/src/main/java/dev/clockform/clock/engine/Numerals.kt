package dev.clockform.clock.engine

import dev.clockform.clock.core.HeroBox
import dev.clockform.clock.core.Mode
import dev.clockform.clock.core.TimerSnapshot
import java.util.Random
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * The big figures: which ones, where, how large, and how far each is through its change. Eleven slots keep their
 * identity across modes (hours tens, hours ones, ... small seconds), so figures travel and turn into one another.
 */
internal class Numerals {
    val glyph = IntArray(SLOTS) { -1 }
    val old = IntArray(SLOTS) { -1 }
    /** Progress of each figure's change, 0..1; 1 = settled. */
    val t = FloatArray(SLOTS) { 1f }
    val x = Array(SLOTS) { Spring() }
    val y = Array(SLOTS) { Spring() }
    val cap = Array(SLOTS) { Spring() }
    val alpha = Array(SLOTS) { Spring() }
    private val delay = FloatArray(SLOTS)
    private val length = FloatArray(SLOTS) { 0.5f }
    private val seed = FloatArray(SLOTS)
    private val want = IntArray(SLOTS)
    private val tx = FloatArray(SLOTS); private val ty = FloatArray(SLOTS); private val tc = FloatArray(SLOTS)
    private val rnd = Random(7)

    /** The field's rectangle: x, y (bottom left origin), width, height in whole px. */
    val box = IntArray(4)
    /** The small figures' own rectangle (seconds, hundredths), the same way; width 0 = there are none. */
    val loupe = IntArray(4)
    /** What the figures need, before rounding up. */
    private var needW = 0f; private var needH = 0f
    /** Settled block in px, origin top left: centre and half size. */
    var centerX = 0f; private set
    var centerY = 0f; private set
    var halfW = 0f; private set
    var halfH = 0f; private set
    private val hx = Spring(); private val hy = Spring(); private val hw = Spring(); private val hh = Spring()
    /** Cap height of the settled large figures, px. */
    var bigCap = 0f; private set
    /** Where labels go, px, origin top left: below the block (centre x, top y), and the AM/PM tag (left x, cap line y). */
    var labelX = 0f; private set
    var labelY = 0f; private set
    var tagX = 0f; private set
    var tagY = 0f; private set
    var hasTag = false; private set
    var tagSize = 0f; private set
    /** Some figure is changing. */
    var changing = false; private set
    /** The field must be drawn again. */
    var dirty = true
    private val drawn = FloatArray(SLOTS * 8 + 4)
    /** What to redraw: x, y, width, height in field px; width 0 = everything. */
    val dirtyRect = IntArray(4)
    private var fresh = true
    private var lastMode = -1

    fun reset() { fresh = true; dirty = true }

    /** Another world's figures: every one of them arrives anew, in place. */
    fun restyle() { for (i in 0 until SLOTS) if (glyph[i] >= 0) { old[i] = -1; t[i] = 0f; delay[i] = 0f; length[i] = 0.9f; seed[i] = rnd.nextFloat() }; dirty = true }

    fun update(f: Frame, hero: HeroSpec, atlas: GlyphAtlas, w: Int, h: Int, density: Float) {
        val st = f.state
        val box0 = st.box ?: HeroBox(w * 0.06f, h * 0.2f, w * 0.94f, h * 0.68f)
        val ringing = st.ringing > 0f && st.ringingMinute >= 0
        val mode = if (ringing) Mode.CLOCK else st.mode
        java.util.Arrays.fill(want, -1)
        var small = false
        var still = 0      // slots from this one on change without animation (hundredths)
        hasTag = false
        val stack = hero.stack && (box0.bottom - box0.top) > (box0.right - box0.left) * 0.72f
        when (mode) {
            Mode.CLOCK, Mode.ALARM -> {
                val at = when {
                    ringing -> st.ringingMinute
                    mode == Mode.CLOCK -> f.hour * 60 + f.minute
                    f.nextAlarmAt > 0L -> Math.floorMod((f.nextAlarmAt + f.offsetAt(f.nextAlarmAt)) / 60_000L, 1440L).toInt()
                    else -> -1
                }
                if (at < 0) { for (i in 0..3) want[i] = GlyphAtlas.DASH }
                else {
                    val h24 = at / 60
                    val h12 = if (h24 % 12 == 0) 12 else h24 % 12
                    val hh = if (dev.clockform.clock.core.TimeBus.use24h) h24 else h12
                    want[0] = if (hh >= 10) hh / 10 else -1 // 8:05, never 08:05
                    want[1] = hh % 10
                    want[2] = at % 60 / 10
                    want[3] = at % 60 % 10
                    hasTag = !dev.clockform.clock.core.TimeBus.use24h && st.showLabels
                }
                if (mode == Mode.CLOCK && !ringing && st.showSeconds) { small = true; want[8] = f.second / 10; want[9] = f.second % 10 }
            }
            Mode.TIMER -> {
                val left = if (f.dialMs >= 0L) f.dialMs else f.timer.remainingAt(f.nowElapsed)
                figures((left + 999L) / 1000L)
            }
            Mode.STOPWATCH -> {
                val el = f.stopwatch.elapsedAt(f.nowElapsed)
                figures(el / 1000L)
                small = true
                want[8] = (el / 100L % 10L).toInt(); want[9] = (el / 10L % 10L).toInt()
                want[10] = GlyphAtlas.DOT
                still = 8
            }
        }
        layout(hero, atlas, box0, stack, small, density, (mode == Mode.CLOCK || mode == Mode.ALARM) && !hero.tabular)
        animate(f, hero, mode, still)
        block(f, w, h, max(GlyphAtlas.PAD, hero.margin))
    }

    private fun figures(total: Long) {
        val hours = (total / 3600L).coerceAtMost(99L).toInt()
        val m = (total / 60L % 60L).toInt(); val s = (total % 60L).toInt()
        if (hours > 0) {
            want[0] = if (hours >= 10) hours / 10 else -1; want[1] = hours % 10
            want[2] = m / 10; want[3] = m % 10; want[4] = s / 10; want[5] = s % 10
        } else { want[0] = if (m >= 10) m / 10 else -1; want[1] = m % 10; want[2] = s / 10; want[3] = s % 10 }
    }

    private fun layout(hero: HeroSpec, atlas: GlyphAtlas, b: HeroBox, stack: Boolean, small: Boolean, density: Float, proportional: Boolean) {
        val widths = atlas.widths
        var digit = 0f
        for (i in 0..9) digit = max(digit, widths[i])
        fun adv(slot: Int): Float { val g = want[slot]; return if (g < 0) 0f else if (proportional || g > 9) widths[g] else digit }
        val groups = if (want[5] >= 0) 3 else 2
        val bw = b.right - b.left
        val bh = b.bottom - b.top
        val short = min(bw / 0.88f, bh * 2f)
        val labelRoom = LABEL_ROOM * density * hero.labelSize
        val smallDigit = digit * hero.small
        val pointW = if (want[10] >= 0) widths[GlyphAtlas.DOT] * hero.small + 0.05f else 0f
        val column = max(if (small) smallDigit * 2 + hero.track * hero.small + pointW else 0f, if (hasTag) 0.16f + 0.18f * hero.small / 0.3f else 0f)
        val gap = if (column > 0f) 0.12f else 0f

        fun groupWidth(g: Int): Float {
            val a = adv(g * 2); val c = adv(g * 2 + 1)
            return a + c + if (a > 0f && c > 0f) hero.track else 0f
        }
        val top: Float
        val blockW: Float; val blockH: Float
        if (stack) {
            var gw = 0f
            for (g in 0 until groups) gw = max(gw, groupWidth(g))
            blockH = groups + (groups - 1) * hero.leading
            // The small column hangs beside the last row; it only pushes the figures aside when it has to.
            val c = min((bh - labelRoom) / blockH, min(bw / gw, bw / (gw + gap + column))) * hero.fill
            bigCap = min(c, hero.cap * short)
            blockW = gw
            val free = (bw - (gw + 2f * (gap + column)) * bigCap)
            val shift = if (free >= 0f) 0f else min(-free * 0.5f, (gap + column) * 0.5f * bigCap)
            val cx = (b.left + b.right) * 0.5f - shift
            val total = blockH * bigCap + labelRoom
            top = b.top + (bh - total) * hero.rise + if (hero.labelAbove) labelRoom else 0f
            var hourEnd = cx
            for (g in 0 until groups) {
                val y0 = top + (g * (1f + hero.leading) + 0.5f) * bigCap
                val wg = groupWidth(g)
                var px = cx - wg * 0.5f * bigCap
                for (i in g * 2..g * 2 + 1) {
                    val a = adv(i); if (a <= 0f) continue
                    set(i, px + a * 0.5f * bigCap, y0, bigCap); px += (a + hero.track) * bigCap
                }
                if (g == 0) hourEnd = px - hero.track * bigCap
            }
            val right = cx + gw * 0.5f * bigCap + gap * bigCap
            val base = top + blockH * bigCap
            smallFigures(hero, widths, smallDigit, right, base, pointW)
            tagX = hourEnd + gap * bigCap; tagY = top // AM belongs to the hour, also to a narrow one
            centerX = cx; labelX = cx
        } else {
            val colonW = widths[GlyphAtlas.COLON] + 2f * hero.colon
            var total = 0f
            for (g in 0 until groups) total += groupWidth(g)
            total += (groups - 1) * colonW
            val c = min(bw / (total + gap + column), (bh - labelRoom)) * hero.fill
            bigCap = min(c, hero.cap * short)
            blockW = total; blockH = 1f
            var px = (b.left + b.right) * 0.5f - (total + gap + column) * 0.5f * bigCap
            val left = px
            val all = bigCap + labelRoom
            top = b.top + (bh - all) * hero.rise + if (hero.labelAbove) labelRoom else 0f
            val y0 = top + 0.5f * bigCap
            for (g in 0 until groups) {
                if (g > 0) {
                    want[5 + g] = if (want[1] == GlyphAtlas.DASH || want[1] >= 0) GlyphAtlas.COLON else -1
                    set(5 + g, px + colonW * 0.5f * bigCap, y0, bigCap); px += colonW * bigCap
                }
                for (i in g * 2..g * 2 + 1) {
                    val a = adv(i); if (a <= 0f) continue
                    set(i, px + a * 0.5f * bigCap, y0, bigCap); px += a * bigCap
                    if (i % 2 == 0) px += hero.track * bigCap
                }
            }
            val right = px + gap * bigCap
            smallFigures(hero, widths, smallDigit, right, top + bigCap, pointW)
            tagX = right; tagY = top
            centerX = (left + px + (gap + column) * bigCap) * 0.5f; labelX = centerX
        }
        tagSize = max(0.20f * bigCap * min(1.25f, hero.small / 0.3f) * hero.tag, 13.5f * density).coerceAtMost(34f * density)
        centerY = top + blockH * bigCap * 0.5f
        halfW = blockW * 0.5f * bigCap + (gap + column) * 0.5f * bigCap
        halfH = blockH * 0.5f * bigCap
        val space = max(0.13f * bigCap, 14f * density).coerceAtMost(30f * density) + hero.labelGap * bigCap
        labelY = if (hero.labelAbove) top - space - 24f * density * hero.labelSize else top + blockH * bigCap + space
    }

    private fun smallFigures(hero: HeroSpec, widths: FloatArray, digit: Float, right: Float, baseline: Float, pointW: Float) {
        val c = bigCap * hero.small
        var px = right
        if (want[10] >= 0) { set(10, px + widths[GlyphAtlas.DOT] * c * 0.5f, baseline - c * 0.5f, c); px += pointW * bigCap }
        for (i in 8..9) if (want[i] >= 0) { set(i, px + digit * 0.5f * bigCap, baseline - c * 0.5f, c); px += (digit + hero.track * hero.small) * bigCap }
    }

    private fun set(slot: Int, x: Float, y: Float, c: Float) { tx[slot] = x; ty[slot] = y; tc[slot] = c }

    private fun animate(f: Frame, hero: HeroSpec, mode: Mode, still: Int) {
        val dt = f.dt
        val fast = mode == Mode.TIMER || mode == Mode.STOPWATCH
        val modeChange = mode.ordinal != lastMode
        lastMode = mode.ordinal
        changing = false
        var order = 0
        for (i in SLOTS - 1 downTo 0) {
            val g = want[i]
            val direct = still > 0 && i >= still && !modeChange
            if (g >= 0) {
                if (glyph[i] < 0 || alpha[i].x < 0.02f) {
                    // Arrives in place.
                    x[i].snap(tx[i]); y[i].snap(ty[i]); cap[i].snap(tc[i])
                    old[i] = -1; glyph[i] = g
                    begin(i, hero, order++, fast, fresh)
                    if (fresh) alpha[i].snap(1f)
                } else if (glyph[i] != g) {
                    if (direct || f.dialMs >= 0L || f.state.editAt > 0L) { glyph[i] = g; old[i] = -1; t[i] = 1f }
                    else {
                        if (t[i] > 0.45f) old[i] = glyph[i]
                        glyph[i] = g
                        begin(i, hero, order++, fast, false)
                    }
                }
            }
            if (fresh) { x[i].snap(tx[i]); y[i].snap(ty[i]); cap[i].snap(tc[i]); alpha[i].snap(if (g >= 0) 1f else 0f) }
            alpha[i].update(if (g >= 0) 1f else 0f, 13f, dt)
            if (g >= 0) { x[i].update(tx[i], 13f, dt, 0.86f); y[i].update(ty[i], 13f, dt, 0.86f); cap[i].update(tc[i], 13f, dt, 0.86f) }
            else if (alpha[i].x < 0.01f) glyph[i] = -1
            if (t[i] < 1f) {
                if (delay[i] > 0f) delay[i] -= dt else t[i] = min(1f, t[i] + dt / length[i])
                if (t[i] >= 1f) old[i] = -1
                changing = true
            }
        }
        fresh = false
    }

    private fun begin(i: Int, hero: HeroSpec, order: Int, fast: Boolean, instant: Boolean) {
        seed[i] = rnd.nextFloat()
        if (instant) { t[i] = 1f; delay[i] = 0f; return }
        t[i] = 0f
        length[i] = if (fast || i >= 8) min(hero.change, 0.5f) else hero.change
        delay[i] = if (fast || i >= 8) 0f else order * hero.stagger
    }

    /** Writes the frame block's numeral part and works out the field's rectangle. */
    private fun block(f: Frame, w: Int, h: Int, margin: Float) {
        var l = 1e9f; var r = -1e9f; var tp = 1e9f; var bt = -1e9f
        var sl = 1e9f; var sr = -1e9f; var st = 1e9f; var sb = -1e9f
        for (i in 0 until SLOTS) {
            val on = glyph[i] >= 0 && alpha[i].x > 0.004f
            f.put(Frame.SLOT_A + i, x[i].x, h - y[i].x, if (on) cap[i].x else 0f, t[i])
            f.put(Frame.SLOT_B + i, if (on) glyph[i].toFloat() else -1f, if (on && t[i] < 1f) old[i].toFloat() else -1f, alpha[i].x.coerceIn(0f, 1f), seed[i])
            if (!on) continue
            val c = cap[i].x
            val m = margin * c
            l = min(l, x[i].x - 0.45f * c - m); r = max(r, x[i].x + 0.45f * c + m)
            tp = min(tp, y[i].x - 0.5f * c - m); bt = max(bt, y[i].x + 0.5f * c + m)
            if (i >= SMALL && alpha[i].x > 0.02f) { sl = min(sl, x[i].x - 0.62f * c); sr = max(sr, x[i].x + 0.62f * c); st = min(st, y[i].x - 0.64f * c); sb = max(sb, y[i].x + 0.64f * c) }
        }
        if (l > r) { l = 0f; r = 64f; tp = 0f; bt = 64f }
        needW = min(w.toFloat(), r - l); needH = min(h.toFloat(), bt - tp)
        val gw = min(w, ceil(needW / 64f).toInt() * 64); val gh = min(h, ceil(needH / 64f).toInt() * 64)
        // Grow at once, shrink only when much too large and nothing moves.
        val shrink = !changing && (gw < box[2] * 0.7f || gh < box[3] * 0.7f) && abs(x[1].v) < 1f
        val bw = if (shrink) gw else max(gw, min(box[2], w)); val bh = if (shrink) gh else max(gh, min(box[3], h))
        val cx = (max(0f, l) + min(w.toFloat(), r)) * 0.5f; val cy = (max(0f, tp) + min(h.toFloat(), bt)) * 0.5f
        box[0] = (cx - bw * 0.5f).toInt().coerceIn(0, w - bw)
        box[1] = (h - cy - bh * 0.5f).toInt().coerceIn(0, h - bh)
        box[2] = bw; box[3] = bh
        if (sr > sl) {
            // Whole blocks of 32, so that moving figures do not ask for a new texture every frame; never outside the field.
            val sw = min(bw, ceil((sr - sl) / 32f + 0.25f).toInt() * 32); val sh = min(bh, ceil((sb - st) / 32f + 0.25f).toInt() * 32)
            loupe[0] = ((sl + sr) * 0.5f - sw * 0.5f).toInt().coerceIn(box[0], box[0] + bw - sw); loupe[1] = (h - (st + sb) * 0.5f - sh * 0.5f).toInt().coerceIn(box[1], box[1] + bh - sh)
            loupe[2] = sw; loupe[3] = sh
        } else loupe[2] = 0
        f.put(Frame.FIELD_BOX, box[0].toFloat(), box[1].toFloat(), 1f / bw, 1f / bh)
        val dt = f.dt
        if (hw.x == 0f) { hx.snap(centerX); hy.snap(centerY); hw.snap(halfW); hh.snap(halfH) }
        hx.update(centerX, 13f, dt, 0.86f); hy.update(centerY, 13f, dt, 0.86f); hw.update(halfW, 13f, dt, 0.86f); hh.update(halfH, 13f, dt, 0.86f)
        f.put(Frame.HERO, hx.x, h - hy.x, hw.x, hh.x)

        // Same picture as last time? Then the field need not be drawn again.
        val n = SLOTS * 8
        val at = Frame.SLOT_A * 4
        var moved = 0
        for (i in 0..3) if (drawn[n + i] != box[i].toFloat()) moved = -1
        var x0 = 1e9f; var y0 = 1e9f; var x1 = -1e9f; var y1 = -1e9f
        for (i in 0 until SLOTS) {
            var differs = false
            for (k in 0..3) if (abs(f.data[at + i * 4 + k] - drawn[i * 4 + k]) > 0.02f || abs(f.data[at + SLOTS * 4 + i * 4 + k] - drawn[SLOTS * 4 + i * 4 + k]) > 0.02f) differs = true
            // A change that ends exactly between two steps still has to be drawn once more.
            if (!differs && (f.data[at + i * 4 + 3] >= 1f) != (drawn[i * 4 + 3] >= 1f)) differs = true
            if (!differs) continue
            if (moved >= 0) moved++
            for (pass in 0..1) {
                val sx: Float; val sy: Float; val c: Float
                if (pass == 0) { sx = f.data[at + i * 4]; sy = f.data[at + i * 4 + 1]; c = f.data[at + i * 4 + 2] } else { sx = drawn[i * 4]; sy = drawn[i * 4 + 1]; c = drawn[i * 4 + 2] }
                if (c <= 0f) continue
                x0 = min(x0, sx - 0.80f * c); x1 = max(x1, sx + 0.80f * c); y0 = min(y0, sy - 1.3f * c); y1 = max(y1, sy + 1.3f * c)
            }
        }
        if (moved != 0) {
            // Several redraws can be asked for before one is made: then all of it.
            if (moved < 0 || dirty || x1 <= x0) dirtyRect[2] = 0
            else {
                dirtyRect[0] = (x0 - box[0]).toInt().coerceIn(0, box[2] - 1); dirtyRect[1] = (y0 - box[1]).toInt().coerceIn(0, box[3] - 1)
                dirtyRect[2] = ((x1 - box[0]).toInt() + 1).coerceIn(dirtyRect[0] + 1, box[2]) - dirtyRect[0]
                dirtyRect[3] = ((y1 - box[1]).toInt() + 1).coerceIn(dirtyRect[1] + 1, box[3]) - dirtyRect[1]
            }
            System.arraycopy(f.data, at, drawn, 0, n)
            for (i in 0..3) drawn[n + i] = box[i].toFloat()
            dirty = true
        }
    }

    /** Animated centre, px, origin top left. */
    val nowX: Float get() = hx.x
    val nowY: Float get() = hy.x

    companion object {
        const val SLOTS = Frame.SLOTS
        /** Slots from here on are the small figures (the shaders know the same number). */
        const val SMALL = 8
        /** Height kept for the label under the figures, dp. */
        const val LABEL_ROOM = 46f
    }
}

/** What the engine's status line says about a timer. */
internal fun timerPhrase(t: TimerSnapshot): Int = when (t.state) {
    TimerSnapshot.State.RUNNING -> 1
    TimerSnapshot.State.PAUSED -> 2
    TimerSnapshot.State.RINGING -> 3
    TimerSnapshot.State.IDLE -> 0
}
