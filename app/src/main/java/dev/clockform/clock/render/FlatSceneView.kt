package dev.clockform.clock.render

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import dev.clockform.clock.core.Mode
import dev.clockform.clock.core.SceneBus
import dev.clockform.clock.core.ThemeId
import dev.clockform.clock.theme.Themes
import kotlin.math.max
import kotlin.math.min

/** The scene view for this device: the GL engine when OpenGL ES 3 is available, else [FlatSceneView]. */
object SceneViews {
    /** The whole engine is GLSL ES 3.00; a device without OpenGL ES 3 gets the flat scene instead of a crash. */
    fun hasGles3(context: Context): Boolean =
        (context.getSystemService(ActivityManager::class.java)?.deviceConfigurationInfo?.reqGlEsVersion ?: 0) >= 0x30000

    fun create(context: Context): View = if (hasGles3(context)) ClockSurfaceView(context) else FlatSceneView(context)

    fun resume(view: View?) {
        when (view) {
            is ClockSurfaceView -> view.onResume()
            is FlatSceneView -> view.resume()
        }
    }

    fun pause(view: View?) {
        when (view) {
            is ClockSurfaceView -> view.onPause()
            is FlatSceneView -> view.pause()
        }
    }
}

/**
 * The scene without OpenGL ES 3: the theme's palette as a gradient and the same numerals and lines the engine shows
 * (via [HeroText.plain]), drawn with Canvas. Every control, alarm and timer works as usual; only the shader world is
 * missing. Like the GL view it never consumes touches and keeps SceneBus.heroCenter* current for the timer dial.
 */
class FlatSceneView(context: Context) : View(context) {
    private val inputs = SceneInputs(BurstRing())
    private val hero = HeroText()
    private val text = arrayOf("", "", "", "")
    private val mainPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val smallPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.LEFT }
    private val secPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; letterSpacing = 0.12f }
    private val bgPaint = Paint()
    private val glowPaint = Paint()
    private var theme: ThemeId? = null
    private var shaderW = 0
    private var shaderH = 0
    private var lastFrame = 0L
    private var running = true

    fun resume() { running = true; lastFrame = 0L; invalidate() }
    fun pause() { running = false }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean = false

    private fun applyTheme(id: ThemeId, w: Int, h: Int) {
        if (id == theme && w == shaderW && h == shaderH) return
        theme = id; shaderW = w; shaderH = h
        val spec = Themes.spec(id)
        val ui = spec.ui
        val ink = ui.ink.toInt()
        val accent = ui.accent.toInt()
        val light = luminance(ink) < 0.5f // dark ink = a light world (Prism)
        val base = if (light) 0xFFF2F0EB.toInt() else 0xFF07080C.toInt()
        val top = mix(base, accent, if (light) 0.10f else 0.16f)
        val bottom = mix(base, accent, if (light) 0.02f else 0.05f)
        bgPaint.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), top, bottom, Shader.TileMode.CLAMP)
        val glow = (accent and 0x00FFFFFF) or ((if (light) 0x22 else 0x30) shl 24)
        glowPaint.shader = RadialGradient(w * 0.5f, h * spec.heroY, max(1f, min(w, h) * 0.75f), glow, accent and 0x00FFFFFF, Shader.TileMode.CLAMP)
        val family = Typeface.create(spec.font.family, Typeface.NORMAL)
        val face = Typeface.create(family, spec.font.weight.coerceIn(1, 1000), spec.font.italic)
        for (p in arrayOf(mainPaint, smallPaint)) {
            p.typeface = face
            p.color = ink
            p.letterSpacing = spec.font.tracking
            p.fontFeatureSettings = if (spec.font.tabular) "tnum" else null
        }
        secPaint.typeface = Typeface.create(family, 500, false)
        secPaint.color = ui.inkDim.toInt()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width
        val h = height
        if (w <= 0 || h <= 0) return
        val now = SystemClock.uptimeMillis()
        val dt = if (lastFrame == 0L) 0.016f else ((now - lastFrame) / 1000f).coerceIn(0.001f, 0.25f)
        lastFrame = now
        val spec = Themes.spec(SceneBus.theme)
        applyTheme(SceneBus.theme, w, h)

        val left = SceneBus.insetLeftPx.coerceAtLeast(0f)
        val right = w - SceneBus.insetRightPx.coerceAtLeast(0f)
        val topIn = SceneBus.insetTopPx.coerceAtLeast(0f)
        val bottomIn = h - SceneBus.insetBottomPx.coerceAtLeast(0f)
        val cx = (left + right) * 0.5f
        val cy = (h * spec.heroY).coerceIn(topIn + h * 0.08f, max(topIn + h * 0.08f, bottomIn - h * 0.08f))
        SceneBus.heroCenterXPx = cx
        SceneBus.heroCenterYPx = cy

        inputs.update(dt, cx, cy)
        val mode = SceneBus.mode // while ringing, compose() shows the ring time itself
        hero.plain(mode.ordinal, inputs, text)

        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), glowPaint)

        // Numerals: cap height from the theme, shrunk to fit the band between the insets.
        val band = (right - left) * 0.9f
        var size = spec.heroScale * min(w, h) / 0.72f
        mainPaint.textSize = size
        smallPaint.textSize = size * 0.34f
        val mainW = mainPaint.measureText(text[0])
        val sideW = max(smallPaint.measureText(text[1]), smallPaint.measureText(text[3]))
        val total = mainW + if (sideW > 0f) sideW + size * 0.08f else 0f
        if (total > band && total > 0f) {
            size *= band / total
            mainPaint.textSize = size
            smallPaint.textSize = size * 0.34f
        }
        val mw = mainPaint.measureText(text[0])
        val sw = max(smallPaint.measureText(text[1]), smallPaint.measureText(text[3]))
        val shift = if (sw > 0f) (sw + size * 0.08f) * 0.5f else 0f
        val baseline = cy + size * 0.36f
        val mx = cx - shift
        canvas.drawText(text[0], mx, baseline, mainPaint)
        val sx = mx + mw * 0.5f + size * 0.08f
        if (text[3].isNotEmpty()) canvas.drawText(text[3], sx, baseline - size * 0.46f, smallPaint)
        if (text[1].isNotEmpty()) canvas.drawText(text[1], sx, baseline, smallPaint)
        if (text[2].isNotEmpty()) {
            secPaint.textSize = max(12f, size * 0.13f)
            canvas.drawText(text[2], cx, baseline + size * 0.42f, secPaint)
        }

        if (!running || !isAttachedToWindow) return
        // Running stopwatch hundredths need every frame; everything else changes at most every second.
        if (mode == Mode.STOPWATCH && SceneBus.stopwatch.running) postInvalidateOnAnimation() else postInvalidateDelayed(100L)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        lastFrame = 0L
        invalidate()
    }

    private fun luminance(c: Int): Float =
        (0.2126f * ((c shr 16) and 0xFF) + 0.7152f * ((c shr 8) and 0xFF) + 0.0722f * (c and 0xFF)) / 255f

    private fun mix(a: Int, b: Int, t: Float): Int {
        fun ch(s: Int) = (((a shr s) and 0xFF) * (1f - t) + ((b shr s) and 0xFF) * t).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }
}
