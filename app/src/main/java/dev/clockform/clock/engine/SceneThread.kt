package dev.clockform.clock.engine

import android.content.Context
import android.opengl.EGL14
import android.opengl.EGLSurface
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.Choreographer
import android.view.Display
import android.view.Surface
import dev.clockform.clock.core.SceneState
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min

/**
 * The render thread of one scene: owns its GL context, follows vsync on its own Choreographer, and draws while there
 * is a surface and the host is visible. Hosts: the activity and ring screen ([SceneView]), the screensaver, the live
 * wallpaper. All public methods are for the main thread.
 */
class SceneThread(context: Context, private val state: SceneState, private val useTilt: Boolean = true) : Choreographer.FrameCallback {
    private val app = context.applicationContext
    private val thread = HandlerThread("cf-render", Process.THREAD_PRIORITY_DISPLAY).apply { start() }
    private val handler = Handler(thread.looper)
    private val power: PowerManager? = app.getSystemService(PowerManager::class.java)
    private val tilt = Tilt(app)

    // ---- render thread ----
    private var egl: Egl? = null
    private var window: EGLSurface? = null
    private var renderer: Renderer? = null
    private var surface: Surface? = null
    private var w = 0; private var h = 0
    private var visible = false
    private var posted = false
    private var failures = 0
    private var lostAt = 0L
    private var losses = 0
    private var gentle = false
    private var due = 0L
    private var checkedAt = 0L
    private var saving = false
    private var periodNs = 16_666_667L
    private var askedHz = 0f

    /** Where the refresh rate comes from; set by the host. */
    @Volatile var display: Display? = null
    /** Draws at most this often whatever the settings say (wallpaper), 0 = no limit. */
    @Volatile var hostCap = 0
    /** Told once, on the main thread, when the first real frame is on screen. */
    @Volatile var onFirstFrame: (() -> Unit)? = null

    private val thermal = PowerManager.OnThermalStatusChangedListener { s -> renderer?.thermal = s }

    /** A surface to draw to, or null: then this returns only when the old one is no longer in use. */
    fun setSurface(s: Surface?) {
        if (s != null) { handler.post { detach(); surface = s; attach(); schedule() }; return }
        val done = CountDownLatch(1)
        handler.post { detach(); surface = null; done.countDown() }
        done.await(3, TimeUnit.SECONDS)
    }

    fun setSize(width: Int, height: Int) { handler.post { w = width; h = height; schedule() } }

    fun setVisible(on: Boolean) {
        handler.post {
            if (visible == on) return@post
            visible = on
            if (on) {
                if (useTilt) { tilt.rotation = display?.rotation ?: 0; tilt.start(handler) }
                try { power?.addThermalStatusListener(app.mainExecutor, thermal) } catch (_: Throwable) { }
                renderer?.resumed()
                checkedAt = 0L; due = 0L
                schedule()
            } else {
                tilt.stop()
                try { power?.removeThermalStatusListener(thermal) } catch (_: Throwable) { }
            }
        }
    }

    /** Memory is short and nobody is looking: give everything back; the next surface builds it again. */
    fun trim() { handler.post { if (!visible) dropContext() } }

    fun destroy() {
        handler.post {
            visible = false
            tilt.stop()
            dropContext()
            surface = null
            thread.quitSafely()
        }
    }

    // ---- render thread only from here ------------------------------------------------------------------------------

    private fun attach() {
        val s = surface ?: return
        if (!s.isValid) return
        try {
            val e = egl ?: Egl(null).also { egl = it }
            val win = e.window(s) ?: return
            if (!e.current(win)) { e.destroy(win); return }
            window = win
            if (renderer == null) renderer = Renderer(app, state, e, tilt).also { it.thermal = power?.currentThermalStatus ?: 0; it.gentle = gentle; it.resigned = losses > 5 }
            askedHz = 0f
        } catch (t: Throwable) {
            Log.e(Gl.TAG, "no scene", t)
            dropContext()
            // A driver may need a moment after a context loss; three tries, then the host's plain background stays.
            if (++failures < 3) handler.postDelayed({ if (surface != null && window == null) { attach(); schedule() } }, 400L)
        }
    }

    private fun detach() {
        val win = window ?: return
        window = null
        renderer?.detached()
        egl?.nothing() // (see dropContext: nobody knows whether it still lives)
        egl?.destroy(win)
    }

    /**
     * [dead]: after a GPU fault. Such a context may only be let go and destroyed: when it is made current once more, if only
     * to tidy up, Adreno's driver ends the whole process, and a ringing alarm with it.
     */
    private fun dropContext(dead: Boolean = false) {
        val e = egl ?: return
        try {
            if (dead) { e.nothing(); renderer?.abandon() }
            else { e.offscreen(); renderer?.release() }
        } catch (t: Throwable) { Log.w(Gl.TAG, "release", t) }
        renderer = null
        window?.let { e.destroy(it) }
        window = null
        e.release()
        egl = null
    }

    private fun schedule() {
        if (posted || !visible || window == null || w <= 0 || h <= 0) return
        posted = true
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun doFrame(nanos: Long) {
        posted = false
        val win = window ?: return
        val r = renderer ?: return
        val e = egl ?: return
        if (!visible || w <= 0 || h <= 0) return
        schedule()
        if (nanos - checkedAt > 1_000_000_000L) {
            checkedAt = nanos
            saving = power?.isPowerSaveMode == true
            val hz = display?.refreshRate ?: 60f
            if (hz >= 10f) periodNs = (1e9 / hz).toLong()
            if (useTilt) tilt.rotation = display?.rotation ?: 0
        }
        val interval = interval(r)
        if (interval > periodNs + periodNs / 10) {
            // Evenly spaced frames below the display's rate.
            if (due == 0L || nanos - due > interval * 2) due = nanos
            if (nanos < due - periodNs / 2) return
            due += interval
        } else due = 0L
        r.budgetNs = max(interval, periodNs)
        try {
            r.draw(nanos, w, h)
        } catch (t: Throwable) {
            Log.e(Gl.TAG, "frame failed", t)
            if (++failures > 5) { dropContext(); return }
        }
        if (r.lost) {
            val now = SystemClock.elapsedRealtime()
            if (lostAt != 0L && now - lostAt < 180_000L) { gentle = true; losses++ } else losses = 1
            lostAt = now
            Log.w(Gl.TAG, "the GPU has stopped drawing; starting again" + if (gentle) ", gently" else "")
            dropContext(dead = true); attach(); schedule()
            return
        }
        when (val err = e.swap(win)) {
            EGL14.EGL_SUCCESS -> { onFirstFrame?.let { f -> if (state.shown != null) { onFirstFrame = null; app.mainExecutor.execute(f) } } }
            EGL14.EGL_CONTEXT_LOST -> { Log.w(Gl.TAG, "context lost"); dropContext(dead = true); attach(); schedule() }
            else -> { Log.w(Gl.TAG, "swap 0x${Integer.toHexString(err)}"); detach() }
        }
    }

    /** Nanoseconds per frame wanted now: the display's own rate while something happens, calmer at rest. */
    private fun interval(r: Renderer): Long {
        val cap = state.fpsCap
        var fps = when {
            cap > 0 -> cap
            cap < 0 -> 0
            state.night > 0.5f && !r.lively() -> 30
            r.lively() -> 0
            else -> 60
        }
        if (saving) fps = if (fps == 0) 60 else min(fps, 60)
        if (state.hidden && r.frame.veil > 0.7f) fps = 30
        val host = hostCap
        if (host > 0) fps = if (fps == 0) host else min(fps, host)
        return if (fps <= 0) periodNs else 1_000_000_000L / fps
    }
}
