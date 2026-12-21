package dev.clockform.clock.render

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.opengl.GLSurfaceView
import android.os.Build
import android.os.PowerManager
import android.view.MotionEvent
import android.view.Surface
import android.view.SurfaceHolder
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLDisplay

/**
 * The whole ClockForm scene: an OpenGL ES 3.0 surface rendering at the display's native rate. Hosts call
 * [onResume]/[onPause]. It does not consume touches (the Compose overlay forwards them as SceneEvent.Touch).
 */
class ClockSurfaceView(context: Context) : GLSurfaceView(context) {
    private val engine = EngineRenderer(context)
    private val pacer = FramePacer(this, engine)
    private val power: PowerManager? = context.getSystemService(PowerManager::class.java)
    private val thermalListener = PowerManager.OnThermalStatusChangedListener { status -> engine.thermalStatus = status }
    private var thermalRegistered = false
    private var hostPaused = false
    private var attached = false

    init {
        setEGLContextClientVersion(3)
        setEGLConfigChooser(Es3ConfigChooser)
        preserveEGLContextOnPause = true
        setRenderer(engine)
        renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
        isFocusable = false
        isClickable = false
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean = false

    override fun onResume() {
        super.onResume()
        hostPaused = false
        if (attached) startDriving()
        requestRender()
    }

    override fun onPause() {
        hostPaused = true
        stopDriving()
        super.onPause()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        attached = true
        if (!hostPaused) startDriving()
    }

    override fun onDetachedFromWindow() {
        attached = false
        stopDriving()
        super.onDetachedFromWindow()
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        super.surfaceCreated(holder)
        applyFrameRate(pacer.effectiveCap())
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, w: Int, h: Int) {
        super.surfaceChanged(holder, format, w, h)
        applyFrameRate(pacer.effectiveCap())
    }

    private fun startDriving() {
        if (!thermalRegistered && power != null) {
            try {
                power.addThermalStatusListener(context.mainExecutor, thermalListener)
                engine.thermalStatus = power.currentThermalStatus
                thermalRegistered = true
            } catch (t: Throwable) {
                // Thermal API unavailable: keep the user's quality.
            }
        }
        pacer.start()
    }

    private fun stopDriving() {
        pacer.stop()
        if (thermalRegistered && power != null) {
            try { power.removeThermalStatusListener(thermalListener) } catch (t: Throwable) { }
            thermalRegistered = false
        }
    }

    /** Called by the pacer (main thread) when the effective fps cap changes. */
    internal fun onFrameCapChanged(cap: Int) {
        applyFrameRate(cap)
        findActivity()?.let { DisplayRate.apply(it) }
    }

    private fun applyFrameRate(cap: Int) {
        val surface = holder?.surface ?: return
        if (!surface.isValid) return
        val rate = if (cap > 0) cap.toFloat() else DisplayRate.maxRefresh(display)
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                surface.setFrameRate(rate, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT, Surface.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS)
            } else {
                surface.setFrameRate(rate, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT)
            }
        } catch (t: Throwable) {
            // Some surfaces reject a frame-rate hint; the preferred display mode still applies.
        }
    }

    private fun findActivity(): Activity? {
        var c: Context? = context
        while (c is ContextWrapper) {
            if (c is Activity) return c
            c = c.baseContext
        }
        return null
    }
}

/**
 * RGBA8888 when the driver offers it, else RGB888, else the closest OpenGL ES 3 window config: a fixed
 * (8, 8, 8, 8, 0, 0) request throws "eglChooseConfig failed" on drivers that list their configs differently.
 */
private object Es3ConfigChooser : GLSurfaceView.EGLConfigChooser {
    private const val EGL_OPENGL_ES3_BIT_KHR = 0x40

    override fun chooseConfig(egl: EGL10, display: EGLDisplay): EGLConfig {
        val attribs = intArrayOf(
            EGL10.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT_KHR,
            EGL10.EGL_SURFACE_TYPE, EGL10.EGL_WINDOW_BIT,
            EGL10.EGL_NONE,
        )
        val num = IntArray(1)
        if (!egl.eglChooseConfig(display, attribs, null, 0, num) || num[0] <= 0) {
            throw IllegalArgumentException("no OpenGL ES 3 window config")
        }
        val configs = arrayOfNulls<EGLConfig>(num[0])
        egl.eglChooseConfig(display, attribs, configs, num[0], num)
        val v = IntArray(1)
        fun attr(c: EGLConfig, a: Int): Int = if (egl.eglGetConfigAttrib(display, c, a, v)) v[0] else 0
        var best: EGLConfig? = null
        var bestScore = Int.MAX_VALUE
        for (c in configs) {
            if (c == null) continue
            val r = attr(c, EGL10.EGL_RED_SIZE)
            val g = attr(c, EGL10.EGL_GREEN_SIZE)
            val b = attr(c, EGL10.EGL_BLUE_SIZE)
            val a = attr(c, EGL10.EGL_ALPHA_SIZE)
            val score = (kotlin.math.abs(r - 8) + kotlin.math.abs(g - 8) + kotlin.math.abs(b - 8)) * 16 +
                kotlin.math.abs(a - 8) * 4 + attr(c, EGL10.EGL_DEPTH_SIZE) / 8 + attr(c, EGL10.EGL_STENCIL_SIZE) / 8 +
                (if (attr(c, EGL10.EGL_SAMPLES) > 0) 64 else 0)
            if (score < bestScore) { bestScore = score; best = c }
        }
        return best ?: throw IllegalArgumentException("no OpenGL ES 3 window config")
    }
}