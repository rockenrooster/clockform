package dev.clockform.clock.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.opengl.GLES30
import android.text.format.DateFormat
import dev.clockform.clock.R
import dev.clockform.clock.core.Mode
import dev.clockform.clock.core.TimeBus
import dev.clockform.clock.core.TimerSnapshot
import dev.clockform.clock.core.clockPattern
import dev.clockform.clock.styles.LabelFont
import java.text.SimpleDateFormat
import java.util.ArrayList
import java.util.Date
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * The words beside the figures: the date, AM/PM, what the alarm or timer is up to. Drawn by the system's text engine
 * (every script) into small textures when they change, cross-faded, tinted by the world. Render thread only.
 */
internal class Labels(private val context: Context) {
    private class Line {
        var key = Int.MIN_VALUE
        var text = ""
        var tex = 0; var w = 0; var h = 0
        var oldTex = 0; var oldW = 0; var oldH = 0
        var fade = 1f
        var x = 0f; var y = 0f
        /** Empty border around the words, for their halo. */
        var pad = 0f
    }

    private val below = Line()
    private val tag = Line()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private var font: LabelFont? = null

    fun update(f: Frame, n: Numerals, hero: HeroSpec, style: LabelFont, density: Float, w: Int) {
        val st = f.state
        val dt = f.dt
        val fontChanged = font !== style
        font = style
        val dp = density * hero.labelSize
        val size = (n.bigCap * 0.075f).coerceIn(13.5f * dp, 17f * dp)
        val sizeKey = (size * 2f).toInt()

        // ---- the line below ----
        val key = when {
            !st.showLabels -> 0
            st.ringing > 0f && st.mode == Mode.TIMER -> 6
            st.mode == Mode.CLOCK || st.ringing > 0f -> 31 * (31 * f.dateKey + (st.caption?.hashCode() ?: 0)) + 1
            st.mode == Mode.ALARM -> if (f.nextAlarmAt <= 0L) 2 else 31 * minutesLeft(f).toInt() + 3
            st.mode == Mode.TIMER -> timerKey(f)
            else -> 5
        } * 31 + sizeKey
        if (key != below.key || fontChanged) { below.key = key; set(below, if (!st.showLabels) "" else text(f), style, size, w * 0.92f) }
        step(below, dt)
        below.x = n.labelX - below.w * 0.5f; below.y = n.labelY

        // ---- AM / PM ----
        val pm = when {
            st.ringing > 0f && st.ringingMinute >= 0 -> st.ringingMinute >= 720
            st.mode == Mode.ALARM && f.nextAlarmAt > 0L -> Math.floorMod((f.nextAlarmAt + f.offsetAt(f.nextAlarmAt)) / 60_000L, 1440L) >= 720L
            else -> f.hour >= 12
        }
        val tagKey = (if (!n.hasTag) 0 else if (pm) 2 else 1) * 100_003 + (n.tagSize * 2f).toInt() * 31 + f.locale.hashCode()
        if (tagKey != tag.key || fontChanged) { tag.key = tagKey; set(tag, if (n.hasTag) amPm(f.locale, pm) else "", style, n.tagSize, w * 0.3f) }
        step(tag, dt)
        // Beside the figures; where the box ends they come closer instead of leaving it.
        val right = (st.box?.right ?: (w * 0.94f)) + 4f * density
        tag.x = min(n.tagX, right - (tag.w - tag.pad)).coerceAtLeast(n.tagX - tag.pad); tag.y = n.tagY - tag.h * 0.12f
    }

    private fun step(l: Line, dt: Float) {
        if (l.fade < 1f) { l.fade = min(1f, l.fade + dt / 0.32f); if (l.fade >= 1f) { Gl.deleteTexture(l.oldTex); l.oldTex = 0 } }
    }

    /** Draws both lines with the label program (blending is on, premultiplied). */
    fun draw(p: Program, screenH: Int, ink: FloatArray, halo: FloatArray) {
        for (l in lines) {
            val e = smoothstep(0f, 1f, l.fade)
            if (l.oldTex != 0) quad(p, l.oldTex, l.x + (l.w - l.oldW) * 0.5f, l.y - e * l.oldH * 0.25f, l.oldW, l.oldH, screenH, ink, halo, 1f - e)
            if (l.tex != 0) quad(p, l.tex, l.x, l.y + (1f - e) * l.h * 0.25f, l.w, l.h, screenH, ink, halo, e)
        }
    }

    private val lines = arrayOf(below, tag)

    private fun quad(p: Program, tex: Int, x: Float, y: Float, w: Int, h: Int, screenH: Int, ink: FloatArray, halo: FloatArray, a: Float) {
        Gl.bind(Units.SRC, tex)
        GLES30.glUniform4f(p.a, x, screenH - y - h, w.toFloat(), h.toFloat())
        GLES30.glUniform4f(p.b, ink[0], ink[1], ink[2], ink[3] * a)
        GLES30.glUniform4f(p.c, halo[0], halo[1], halo[2], halo[3])
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
    }

    private fun set(l: Line, text: String, font: LabelFont, sizePx: Float, maxW: Float) {
        if (l.tex != 0) { Gl.deleteTexture(l.oldTex); l.oldTex = l.tex; l.oldW = l.w; l.oldH = l.h; l.tex = 0 }
        l.fade = 0f
        l.text = text
        l.w = 0; l.h = 0; l.pad = 0f
        if (text.isEmpty()) return
        paint.typeface = Typeface.create(Typeface.create(font.family, Typeface.NORMAL), font.weight, font.italic)
        paint.textSize = sizePx
        paint.letterSpacing = font.tracking
        val wide = paint.measureText(text)
        if (wide > maxW) paint.textSize = sizePx * maxW / wide
        val m = paint.fontMetrics
        val pad = ceil(sizePx * 0.9f)
        l.pad = pad
        val w = ceil(paint.measureText(text) + 2 * pad).toInt()
        val h = ceil(m.descent - m.ascent + 2 * pad * 0.6f).toInt()
        val bmp = Bitmap.createBitmap(max(1, w), max(1, h), Bitmap.Config.ALPHA_8)
        // The trailing letter space would push the text off centre.
        Canvas(bmp).drawText(text, pad + font.tracking * paint.textSize * 0.5f, pad * 0.6f - m.ascent, paint)
        val buf = Gl.direct(bmp.rowBytes * h)
        bmp.copyPixelsToBuffer(buf)
        buf.position(0)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ROW_LENGTH, bmp.rowBytes)
        Gl.bind(Units.SRC, 0)
        l.tex = Gl.dataTexture(w, h, GLES30.GL_R8, GLES30.GL_RED, GLES30.GL_UNSIGNED_BYTE, buf, mips = true)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ROW_LENGTH, 0)
        bmp.recycle()
        l.w = w; l.h = h
    }

    private fun minutesLeft(f: Frame): Long = max(0L, (f.nextAlarmAt - f.nowWall + 59_999L) / 60_000L)

    private fun timerKey(f: Frame): Int {
        val t = f.timer
        val end = if (t.state == TimerSnapshot.State.RUNNING) (f.nowWall + t.remainingAt(f.nowElapsed) + 30_000L) / 60_000L else 0L
        return 31 * (31 * (31 * timerPhrase(t) + end.toInt()) + t.step) + t.label.hashCode() + if (f.dialMs >= 0L) 7 + (f.state.caption?.hashCode() ?: 0) else 0
    }

    private fun text(f: Frame): String {
        val st = f.state
        val l = f.locale
        val s = when {
            // What has ended is said beside the button that stops it.
            st.ringing > 0f && st.mode == Mode.TIMER -> ""
            st.mode == Mode.CLOCK || st.ringing > 0f -> {
                val pattern = DateFormat.getBestDateTimePattern(l, if (st.caption != null) "EEEd" else "EEEEMMMMd")
                val date = SimpleDateFormat(pattern, l).apply { timeZone = f.zone }.format(Date(f.nowWall))
                st.caption?.let { "$it  ·  $date" } ?: date
            }
            st.mode == Mode.ALARM -> if (f.nextAlarmAt <= 0L) context.getString(R.string.hero_no_alarm) else context.getString(R.string.hero_alarm_in, span(minutesLeft(f), l))
            // While dialling, the name stands in its field, and what another timer is up to does not belong here.
            st.mode == Mode.TIMER && f.dialMs >= 0L -> st.caption ?: ""
            st.mode == Mode.TIMER -> {
                val t = f.timer
                val what = when {
                    t.state == TimerSnapshot.State.RUNNING -> {
                        val end = Date(f.nowWall + t.remainingAt(f.nowElapsed))
                        val pattern = clockPattern(l, TimeBus.use24h)
                        context.getString(R.string.hero_ends_at, SimpleDateFormat(pattern, l).apply { timeZone = f.zone }.format(end))
                    }
                    t.state == TimerSnapshot.State.PAUSED -> context.getString(R.string.hero_paused)
                    t.state == TimerSnapshot.State.RINGING -> context.getString(R.string.hero_times_up)
                    else -> ""
                }
                val round = if (t.isInterval && t.state != TimerSnapshot.State.IDLE) context.getString(if (t.isRest) R.string.hero_rest else R.string.hero_round, t.round, t.rounds) else ""
                listOf(t.label, round, what).filter { it.isNotEmpty() }.joinToString("  ·  ")
            }
            else -> ""
        }
        return if (font?.caps == true) s.uppercase(l) else s
    }

    /** "7h 20m", as the language writes it. */
    private fun span(minutes: Long, l: Locale): String {
        val d = minutes / 1440; val h = minutes % 1440 / 60; val m = minutes % 60
        val parts = ArrayList<Measure>(3)
        if (d > 0) parts.add(Measure(d, MeasureUnit.DAY))
        if (h > 0) parts.add(Measure(h, MeasureUnit.HOUR))
        if (d == 0L && (m > 0 || h == 0L)) parts.add(Measure(max(m, 1L).let { if (h > 0L) m else it }, MeasureUnit.MINUTE))
        return MeasureFormat.getInstance(l, MeasureFormat.FormatWidth.NARROW).formatMeasures(*parts.toTypedArray())
    }

    private fun amPm(l: Locale, pm: Boolean): String {
        val a = java.text.DateFormatSymbols.getInstance(l).amPmStrings
        val s = a[if (pm) 1 else 0]
        return if (font?.caps == true) s.uppercase(l) else s
    }

    fun release() {
        for (l in lines) { Gl.deleteTexture(l.tex); Gl.deleteTexture(l.oldTex) }
        forget()
    }

    fun forget() { for (l in lines) { l.tex = 0; l.oldTex = 0; l.key = Int.MIN_VALUE; l.fade = 1f } }
}
