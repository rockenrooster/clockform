package dev.clockform.clock.engine

import android.annotation.SuppressLint
import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.os.PowerManager
import android.view.Display
import android.view.MotionEvent
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import dev.clockform.clock.core.SceneState
import kotlin.math.abs
import kotlin.math.roundToInt

/** A world on screen. The interface lies on top of it and forwards touches through [SceneState]. */
@SuppressLint("ViewConstructor")
class SceneView(context: Context, val state: SceneState) : SurfaceView(context), SurfaceHolder.Callback {
    val scene = SceneThread(context, state)

    init {
        holder.setFormat(PixelFormat.RGBX_8888)
        holder.addCallback(this)
        isFocusable = false
    }

    override fun surfaceCreated(h: SurfaceHolder) { scene.display = display; scene.setSurface(h.surface) }

    override fun surfaceChanged(h: SurfaceHolder, format: Int, width: Int, height: Int) {
        scene.display = display
        scene.setSize(width, height)
        try {
            val hz = Refresh.best(display, state.fpsCap)
            if (Build.VERSION.SDK_INT >= 31) h.surface.setFrameRate(hz, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT, Surface.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS)
            else h.surface.setFrameRate(hz, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT)
        } catch (_: Throwable) { }
    }

    override fun surfaceDestroyed(h: SurfaceHolder) { scene.setSurface(null) }

    fun resume() { scene.display = display; scene.setVisible(true) }
    fun pause() = scene.setVisible(false)

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean = false

    companion object {
        /** The worlds are GLSL ES 3.00; without OpenGL ES 3 hosts use [FlatScene]. */
        fun possible(context: Context): Boolean =
            (context.getSystemService(ActivityManager::class.java)?.deviceConfigurationInfo?.reqGlEsVersion ?: 0) >= 0x30000
    }
}

/** Asks for the display's fastest mode at its present resolution (or the slowest that fits a cap). */
object Refresh {
    fun apply(activity: Activity, cap: Int) {
        val display = try { activity.display } catch (_: Throwable) { null } ?: return
        val saving = activity.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
        val mode = pick(display, if (saving) 60 else cap) ?: return
        val lp = activity.window?.attributes ?: return
        if (lp.preferredDisplayModeId != mode.modeId) { lp.preferredDisplayModeId = mode.modeId; activity.window.attributes = lp }
    }

    fun best(display: Display?, cap: Int): Float = display?.let { pick(it, cap)?.refreshRate } ?: 60f

    private fun pick(display: Display, cap: Int): Display.Mode? {
        val now = display.mode
        val same = display.supportedModes.filter { it.physicalWidth == now.physicalWidth && it.physicalHeight == now.physicalHeight }
        val top = same.maxByOrNull { it.refreshRate }
        if (cap <= 0) return top
        return same.filter { it.refreshRate >= cap - 0.5f && abs(it.refreshRate / cap - (it.refreshRate / cap).roundToInt()) < 0.05f }.minByOrNull { it.refreshRate } ?: top
    }
}
