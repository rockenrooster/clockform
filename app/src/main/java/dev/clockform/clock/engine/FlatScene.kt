package dev.clockform.clock.engine

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.os.SystemClock
import android.text.format.DateFormat
import android.view.View
import dev.clockform.clock.core.HeroBox
import dev.clockform.clock.core.Mode
import dev.clockform.clock.core.SceneState
import dev.clockform.clock.core.TimeBus
import dev.clockform.clock.styles.Styles
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.min

/** What an activity needs from the thing that draws the world. */
interface WorldHost {
    val view: View
    fun resume()
    fun pause()
    fun destroy()

    companion object {
        /** The world itself, or its colours and plain numerals where there is no OpenGL ES 3. */
        fun of(context: Context, state: SceneState): WorldHost =
            if (SceneView.possible(context)) SceneView(context, state).let { v -> object : WorldHost { override val view: View = v; override fun resume() = v.resume(); override fun pause() = v.pause(); override fun destroy() = v.scene.destroy() } }
            else FlatScene(context, state)
    }
}

/** The clock without a graphics engine: always right, never pretty, enough to wake someone. */
@SuppressLint("ViewConstructor")
private class FlatScene(context: Context, private val state: SceneState) : View(context), WorldHost {
    override val view: View get() = this
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val glow = Paint()
    private var on = false

    override fun resume() { on = true; invalidate() }
    override fun pause() { on = false }
    override fun destroy() { on = false }

    override fun onDraw(c: Canvas) {
        state.shown = state.style
        val s = Styles.of(state.style); val p = s.colors
        val b = state.box ?: HeroBox(width * 0.06f, height * 0.2f, width * 0.94f, height * 0.6f)
        val cx = (b.left + b.right) / 2f; val cy = (b.top + b.bottom) / 2f
        c.drawColor(p.base.toInt())
        glow.shader = RadialGradient(cx, cy, height * (0.35f + 0.25f * state.ringing), (p.accent.toInt() and 0xFFFFFF) or (((40 + 110 * maxOf(state.ringing, state.dawn)) * (1f - 0.7f * state.night)).toInt() shl 24), 0, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), glow)
        val wall = System.currentTimeMillis(); val e = SystemClock.elapsedRealtime(); val zone = state.zone ?: TimeZone.getDefault()
        fun span(ms: Long): String { val t = ms / 1000L; return if (t >= 3600) "%d:%02d:%02d".format(t / 3600, t / 60 % 60, t % 60) else "%02d:%02d".format(t / 60, t % 60) }
        fun clock(at: Long): String { val k = Calendar.getInstance(zone).apply { timeInMillis = at }; val h = k.get(Calendar.HOUR_OF_DAY); return "%d:%02d".format(if (TimeBus.use24h) h else if (h % 12 == 0) 12 else h % 12, k.get(Calendar.MINUTE)) }
        val text: String; val line: String
        val alarm = if (state.editAt > 0L) state.editAt else TimeBus.nextAlarmAt
        when {
            state.ringing > 0f && state.ringingMinute >= 0 -> { val m = state.ringingMinute; text = "%d:%02d".format(if (TimeBus.use24h) m / 60 else (m / 60 % 12).let { if (it == 0) 12 else it }, m % 60); line = "" }
            state.mode == Mode.ALARM -> { text = if (alarm > 0L) clock(alarm) else "–:––"; line = "" }
            state.mode == Mode.TIMER -> { text = span(((if (state.dialMs >= 0L) state.dialMs else TimeBus.timer.remainingAt(e)) + 999L) / 1000L * 1000L); line = TimeBus.timer.label }
            state.mode == Mode.STOPWATCH -> { val t = TimeBus.stopwatch.elapsedAt(e); text = span(t) + ".%02d".format(t / 10 % 100); line = "" }
            else -> { text = clock(wall); val l = Locale.getDefault(); line = state.caption ?: SimpleDateFormat(DateFormat.getBestDateTimePattern(l, "EEEEMMMMd"), l).apply { timeZone = zone }.format(Date(wall)) }
        }
        paint.typeface = Typeface.create(Typeface.create(s.label.family, Typeface.NORMAL), s.label.weight, false)
        paint.color = p.ink.toInt(); paint.alpha = (255 * (1f - 0.6f * state.night)).toInt()
        paint.textSize = 100f
        paint.textSize = min(100f * (b.right - b.left) * 0.94f / paint.measureText(text), (b.bottom - b.top) * 0.8f)
        val size = paint.textSize
        c.drawText(text, cx, cy + size * 0.35f, paint)
        if (line.isNotEmpty()) { paint.textSize = 15f * resources.displayMetrics.scaledDensity; c.drawText(line, cx, cy + size * 0.42f + paint.textSize * 2f, paint) }
        if (on) postInvalidateDelayed(if (state.mode == Mode.STOPWATCH && TimeBus.stopwatch.running) 33L else if (state.ringing > 0f || state.mode == Mode.TIMER) 100L else 250L)
    }
}
