package dev.clockform.clock.styles

import android.icu.text.Transliterator
import android.text.format.DateFormat
import dev.clockform.clock.core.Mode
import dev.clockform.clock.core.StyleId
import dev.clockform.clock.core.TimeBus
import dev.clockform.clock.core.TimerSnapshot
import dev.clockform.clock.engine.Frame
import dev.clockform.clock.engine.Numerals
import dev.clockform.clock.engine.Sim
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Random
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** The worlds that move things of their own (uAct in the shaders). */
internal object Sims {
    fun of(id: StyleId): Sim? = when (id) {
        StyleId.DEPARTURES -> Board()
        StyleId.QUICKSILVER -> Drops()
        else -> null
    }
}

/**
 * Departures: the words on the small flaps: the date above the figures, two lines below. Five rows of twelve; uAct[i] holds two flaps: x = code + 64 * old code,
 * y = progress of the flip, z and w the same for the next one. Codes are ASCII minus 32. A line without room between the
 * figures and the controls stays blank; the fourth row's first flap tells the shader to leave out the yellow row too.
 */
private class Board : Sim {
    private val code = IntArray(CELLS)
    private val old = IntArray(CELLS)
    private val t = FloatArray(CELLS) { 1f }
    private val wait = FloatArray(CELLS)
    private val rows = Array(ROWS) { "" }
    private var key = 0L
    private val rnd = Random(4)
    private val latin: Transliterator? = try { Transliterator.getInstance("Any-Latin; Latin-ASCII; Upper") } catch (_: Throwable) { null }

    override fun step(f: Frame, w: Int, h: Int, numerals: Numerals) {
        val st = f.state
        val timer = f.timer
        val laps = f.stopwatch.laps.size
        val room = room(f, w, h, numerals)
        val k = room + 16L * (((((f.dateKey * 31L + st.mode.ordinal) * 31L + (f.nextAlarmAt / 60_000L)) * 31L + timer.state.ordinal) * 31L + laps) * 31L + timer.label.hashCode() + (if (TimeBus.use24h) 1 else 0) + (st.caption?.hashCode() ?: 0) + (if (st.ringing > 0f) 77 else 0))
        if (k != key) { key = k; write(f, laps, room) }
        for (i in 0 until CELLS) if (t[i] < 1f) { if (wait[i] > 0f) wait[i] -= f.dt else t[i] = minOf(1f, t[i] + f.dt / 0.42f) }
        for (i in 0 until CELLS / 2) {
            val a = i * 2; val b = a + 1
            f.put(Frame.ACT + i, (code[a] + 64 * old[a]).toFloat(), t[a], (code[b] + 64 * old[b]).toFloat(), t[b])
        }
    }

    /** Which lines fit: 1 = the date above the figures, 2 and 4 = the two below, 8 = the yellow row under them. Cells as in the shader. */
    private fun room(f: Frame, w: Int, h: Int, n: Numerals): Int {
        val b = f.state.box ?: return 15
        val c = w / (if (w > h) 26f else 12f) * 1.46f
        val top = floor((n.centerY - n.halfH * 1.08f) / c); val end = ceil((n.centerY + n.halfH * 1.08f) / c)
        fun fits(row: Float) = row * c >= b.top - 0.2f * c && (row + 1f) * c <= b.bottom + 0.5f * c
        return (if (fits(top - 1f)) 1 else 0) + (if (fits(end)) 2 else 0) + (if (fits(end + 1f)) 4 else 0) + if (fits(end + 2f)) 8 else 0
    }

    private fun write(f: Frame, laps: Int, room: Int) {
        val l = f.locale
        val now = Date(f.nowWall)
        fun fmt(p: String, d: Date = now) = SimpleDateFormat(p, l).apply { timeZone = f.zone }.format(d)
        val hm = if (TimeBus.use24h) "H:mm" else "h:mm a"
        rows[0] = (fmt("EEE") + " " + fmt(if (DateFormat.getBestDateTimePattern(l, "MMMd").startsWith("M")) "MMM d" else "d MMM")).replace(".", "")
        val place = f.state.caption ?: f.zone.id.substringAfterLast('/').replace('_', ' ')
        val timer = f.timer
        val status = when {
            f.state.ringing > 0f -> listOf("NOW", "BOARDING")
            f.state.mode == Mode.ALARM -> if (f.nextAlarmAt > 0L) listOf("NEXT CALL", fmt(hm, Date(f.nextAlarmAt))) else listOf("NO CALLS", "SCHEDULED")
            f.state.mode == Mode.TIMER -> when (timer.state) {
                TimerSnapshot.State.RUNNING -> listOf(timer.label.ifEmpty { "DEPARTS" }, fmt(hm, Date(f.nowWall + timer.remainingAt(f.nowElapsed))))
                TimerSnapshot.State.PAUSED -> listOf(timer.label.ifEmpty { "TIMER" }, "DELAYED")
                TimerSnapshot.State.RINGING -> listOf(timer.label.ifEmpty { "TIMER" }, "ARRIVED")
                else -> listOf("SET TIMER", "STAND BY")
            }
            f.state.mode == Mode.STOPWATCH -> if (laps > 0) listOf("LAP ${laps + 1}", "EN ROUTE") else listOf("STOPWATCH", if (f.stopwatch.running) "EN ROUTE" else "STAND BY")
            else -> listOf(place, "ON TIME")
        }
        rows[1] = status[0]; rows[2] = status[1]
        for (r in 0..2) if (room and (1 shl r) == 0) rows[r] = ""
        rows[3] = if (room and 8 == 0) "-" else ""
        for (r in 0 until ROWS) {
            val s = (latin?.transliterate(rows[r]) ?: rows[r]).uppercase()
            for (c in 0 until COLS) {
                val i = r * COLS + c
                val g = (s.getOrNull(c)?.code ?: 32) - 32
                val v = if (g in 0..63) g else 0
                if (v == code[i]) continue
                old[i] = code[i]; code[i] = v; t[i] = 0f; wait[i] = c * 0.045f + r * 0.09f + rnd.nextFloat() * 0.12f
            }
        }
    }

    private companion object { const val COLS = 12; const val ROWS = 5; const val CELLS = COLS * ROWS }
}

/**
 * Quicksilver: drops of mercury that roll with the phone. uAct[i] = x, y (px, origin bottom left), radius px, speed.
 * A drop that reaches a figure is drawn in; every second another one falls from the top.
 */
private class Drops : Sim {
    private val x = FloatArray(N); private val y = FloatArray(N); private val vx = FloatArray(N); private val vy = FloatArray(N)
    private val r = FloatArray(N); private val goal = FloatArray(N)
    private val rnd = Random(11)
    private var ready = false
    private var second = -1

    override fun step(f: Frame, w: Int, h: Int, numerals: Numerals) {
        val unit = min(w, h).toFloat()
        val density = f.data[2]
        if (!ready) {
            ready = true
            for (i in 0 until N) if (i < 7) spawn(i, w * (0.08f + 0.84f * rnd.nextFloat()), h * (0.05f + 0.30f * rnd.nextFloat()), unit)
        }
        val dt = min(f.dt, 0.034f)
        val m = f.motion
        // Down on the screen, eased so that a phone lying flat still has a lazy current.
        val gx = f.data[11 * 4 + 2]; val gy = f.data[11 * 4 + 3]
        val ax = (gx * 1.5f + 0.10f * sin(f.time * 0.31).toFloat()) * unit * m
        val ay = (gy * 1.5f + 0.10f * sin(f.time * 0.23 + 2.0).toFloat()) * unit * m
        if (f.second != second) { second = f.second; if (f.modeW[0] > 0.5f) for (i in 7 until N) if (r[i] < 0.5f && goal[i] == 0f) { spawn(i, w * (0.15f + 0.7f * rnd.nextFloat()), h * 0.97f, unit * 0.6f); vy[i] = -unit * 0.5f; break } }
        val hx = numerals.nowX; val hy = h - numerals.nowY
        val hw = f.data[Frame.HERO * 4 + 2]; val hh = f.data[Frame.HERO * 4 + 3]
        val floor = 0.012f * unit
        for (i in 0 until N) {
            if (goal[i] <= 0f && r[i] < 0.5f) continue
            r[i] += (goal[i] - r[i]) * min(1f, dt * 5f)
            vx[i] += ax * dt; vy[i] += ay * dt
            // The figures attract what comes close, then swallow it.
            val dx = (hx - x[i]).let { if (abs(it) < hw) 0f else it - hw * (if (it > 0) 1f else -1f) }
            val dy = (hy - y[i]).let { if (abs(it) < hh) 0f else it - hh * (if (it > 0) 1f else -1f) }
            val d = sqrt(dx * dx + dy * dy)
            if (d < unit * 0.10f && d > 1f) { vx[i] += dx / d * unit * 1.4f * dt; vy[i] += dy / d * unit * 1.4f * dt }
            if (d <= 1f && goal[i] > 0f && abs(hy - y[i]) < hh * 0.8f && i >= 7) goal[i] = 0f
            val damp = 1f - min(1f, dt * 0.9f)
            vx[i] *= damp; vy[i] *= damp
            x[i] += vx[i] * dt; y[i] += vy[i] * dt
            val b = 0.55f
            if (x[i] < r[i] + floor) { x[i] = r[i] + floor; vx[i] = abs(vx[i]) * b }
            if (x[i] > w - r[i] - floor) { x[i] = w - r[i] - floor; vx[i] = -abs(vx[i]) * b }
            if (y[i] < r[i] + floor) { y[i] = r[i] + floor; vy[i] = abs(vy[i]) * b; if (i >= 7 && f.time % 3.0 < 0.05) goal[i] = 0f }
            if (y[i] > h - r[i] - floor) { y[i] = h - r[i] - floor; vy[i] = -abs(vy[i]) * b }
        }
        // Drops push each other apart softly (the shader joins those that touch).
        for (i in 0 until N) for (j in i + 1 until N) {
            if (r[i] < 1f || r[j] < 1f) continue
            val dx = x[j] - x[i]; val dy = y[j] - y[i]
            val d = sqrt(dx * dx + dy * dy); val o = r[i] + r[j] - d
            if (o <= 0f || d < 0.01f) continue
            val k = o * 6f * dt / d
            vx[i] -= dx * k * 6f; vy[i] -= dy * k * 6f; vx[j] += dx * k * 6f; vy[j] += dy * k * 6f
            x[i] -= dx / d * o * 0.12f; y[i] -= dy / d * o * 0.12f; x[j] += dx / d * o * 0.12f; y[j] += dy / d * o * 0.12f
        }
        if (f.pulsesNow > 0) for (i in 0 until N) { vx[i] += (rnd.nextFloat() - 0.5f) * unit * 1.2f; vy[i] += (0.2f + rnd.nextFloat()) * unit * 0.8f }
        for (i in 0 until N) f.put(Frame.ACT + i, x[i], y[i], if (r[i] < 0.02f * unit * 0.2f) 0f else r[i], max(abs(vx[i]), abs(vy[i])) / (density * 100f))
        // The ones that can touch the figures, for the figures' own shader.
        var n = 0
        val b = numerals.box
        for (i in 0 until N) {
            val e = r[i] + 8f * density
            if (r[i] < 0.004f * unit || x[i] < b[0] - e || x[i] > b[0] + b[2] + e || y[i] < b[1] - e || y[i] > b[1] + b[3] + e) continue
            f.put(Frame.ACT + 16 + n, x[i], y[i], r[i], 0f); n++
        }
        f.put(Frame.ACT + 31, n.toFloat(), 0f, 0f, 0f)
    }

    private fun spawn(i: Int, px: Float, py: Float, unit: Float) { x[i] = px; y[i] = py; vx[i] = 0f; vy[i] = 0f; r[i] = 1f; goal[i] = unit * (0.018f + 0.040f * rnd.nextFloat() * rnd.nextFloat()) }

    private companion object { const val N = 12 }
}
