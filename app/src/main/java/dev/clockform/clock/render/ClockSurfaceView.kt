package dev.clockform.clock.render

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.opengl.GLSurfaceView
import android.os.PowerManager
import android.view.MotionEvent
import android.view.Surface
import android.view.SurfaceHolder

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
        setEGLConfigChooser(8, 8, 8, 8, 0, 0)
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
            surface.setFrameRate(rate, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT, Surface.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS)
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
