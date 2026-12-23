package dev.clockform.clock.engine

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.util.Log

/** One EGL context (ES 3, RGBA8888, no depth). The loader's context shares objects with the render thread's. */
internal class Egl(share: EGLContext?) {
    val display: EGLDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    private val config: EGLConfig
    val context: EGLContext
    private var pbuffer: EGLSurface = EGL14.EGL_NO_SURFACE

    init {
        val v = IntArray(2)
        check(EGL14.eglInitialize(display, v, 0, v, 1)) { "eglInitialize ${EGL14.eglGetError()}" }
        config = chooseConfig()
        // Both contexts at the normal priority: a low-priority loader gets nothing at all while the screen keeps the GPU busy.
        val c = EGL14.eglCreateContext(display, config, share ?: EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0)
        check(c != null && c != EGL14.EGL_NO_CONTEXT) { "eglCreateContext 0x${Integer.toHexString(EGL14.eglGetError())}" }
        context = c
    }

    /** RGBA8888 when offered, else the closest ES 3 config (drivers list them differently). */
    private fun chooseConfig(): EGLConfig {
        val want = intArrayOf(EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT, EGL14.EGL_NONE)
        val num = IntArray(1)
        val all = arrayOfNulls<EGLConfig>(128)
        check(EGL14.eglChooseConfig(display, want, 0, all, 0, all.size, num, 0) && num[0] > 0) { "no OpenGL ES 3 config" }
        val v = IntArray(1)
        fun a(c: EGLConfig, what: Int): Int = if (EGL14.eglGetConfigAttrib(display, c, what, v, 0)) v[0] else 0
        var best: EGLConfig? = null
        var bestScore = Int.MAX_VALUE
        for (i in 0 until num[0]) {
            val c = all[i] ?: continue
            val score = (Math.abs(a(c, EGL14.EGL_RED_SIZE) - 8) + Math.abs(a(c, EGL14.EGL_GREEN_SIZE) - 8) + Math.abs(a(c, EGL14.EGL_BLUE_SIZE) - 8)) * 16 +
                Math.abs(a(c, EGL14.EGL_ALPHA_SIZE) - 8) * 4 + a(c, EGL14.EGL_DEPTH_SIZE) / 8 + a(c, EGL14.EGL_STENCIL_SIZE) / 8 +
                (if (a(c, EGL14.EGL_SAMPLES) > 0) 64 else 0)
            if (score < bestScore) { bestScore = score; best = c }
        }
        return best ?: error("no OpenGL ES 3 config")
    }

    fun window(surface: Any): EGLSurface? {
        val s = try {
            EGL14.eglCreateWindowSurface(display, config, surface, intArrayOf(EGL14.EGL_NONE), 0)
        } catch (t: Throwable) {
            Log.w(Gl.TAG, "eglCreateWindowSurface: ${t.message}")
            null
        }
        return if (s == null || s == EGL14.EGL_NO_SURFACE) null else s
    }

    fun current(s: EGLSurface): Boolean = EGL14.eglMakeCurrent(display, s, s, context)

    /** Current without a window (loading, releasing). */
    fun offscreen(): Boolean {
        if (pbuffer == EGL14.EGL_NO_SURFACE) {
            pbuffer = EGL14.eglCreatePbufferSurface(display, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0) ?: EGL14.EGL_NO_SURFACE
        }
        return EGL14.eglMakeCurrent(display, pbuffer, pbuffer, context)
    }

    fun nothing() { EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT) }
    fun destroy(s: EGLSurface) { EGL14.eglDestroySurface(display, s) }

    /** EGL_SUCCESS, or the error (EGL_CONTEXT_LOST means: rebuild everything). */
    fun swap(s: EGLSurface): Int = if (EGL14.eglSwapBuffers(display, s)) EGL14.EGL_SUCCESS else EGL14.eglGetError()

    fun release() {
        nothing()
        if (pbuffer != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, pbuffer)
        pbuffer = EGL14.EGL_NO_SURFACE
        EGL14.eglDestroyContext(display, context)
        EGL14.eglReleaseThread()
    }
}
