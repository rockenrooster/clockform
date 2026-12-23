package dev.clockform.clock.engine

import android.opengl.GLES30
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Small GL ES 3 helpers. Call on a thread with a current context (the render thread or the loader). */
internal object Gl {
    const val TAG = "ClockForm/GL"
    const val R11G11B10F = 0x8C3A
    const val RGBA16F = GLES30.GL_RGBA16F
    const val RGBA8 = GLES30.GL_RGBA8

    private val tmp = ThreadLocal.withInitial { IntArray(4) }

    fun int(pname: Int): Int { val t = tmp.get()!!; GLES30.glGetIntegerv(pname, t, 0); return t[0] }

    fun texture(): Int { val t = tmp.get()!!; GLES30.glGenTextures(1, t, 0); return t[0] }
    fun framebuffer(): Int { val t = tmp.get()!!; GLES30.glGenFramebuffers(1, t, 0); return t[0] }
    fun renderbuffer(): Int { val t = tmp.get()!!; GLES30.glGenRenderbuffers(1, t, 0); return t[0] }
    fun buffer(): Int { val t = tmp.get()!!; GLES30.glGenBuffers(1, t, 0); return t[0] }
    fun vertexArray(): Int { val t = tmp.get()!!; GLES30.glGenVertexArrays(1, t, 0); return t[0] }

    fun deleteTexture(id: Int) { if (id != 0) { val t = tmp.get()!!; t[0] = id; GLES30.glDeleteTextures(1, t, 0) } }
    fun deleteFramebuffer(id: Int) { if (id != 0) { val t = tmp.get()!!; t[0] = id; GLES30.glDeleteFramebuffers(1, t, 0) } }
    fun deleteRenderbuffer(id: Int) { if (id != 0) { val t = tmp.get()!!; t[0] = id; GLES30.glDeleteRenderbuffers(1, t, 0) } }
    fun deleteBuffer(id: Int) { if (id != 0) { val t = tmp.get()!!; t[0] = id; GLES30.glDeleteBuffers(1, t, 0) } }
    fun deleteVertexArray(id: Int) { if (id != 0) { val t = tmp.get()!!; t[0] = id; GLES30.glDeleteVertexArrays(1, t, 0) } }

    fun shaderOk(s: Int): Boolean { val t = tmp.get()!!; GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, t, 0); return t[0] != 0 }
    fun programInt(p: Int, what: Int): Int { val t = tmp.get()!!; GLES30.glGetProgramiv(p, what, t, 0); return t[0] }

    /** Sets the filter and wrap of the texture bound to GL_TEXTURE_2D. */
    fun sampling(linear: Boolean, repeat: Boolean, mips: Boolean) {
        val mag = if (linear) GLES30.GL_LINEAR else GLES30.GL_NEAREST
        val min = if (mips) GLES30.GL_LINEAR_MIPMAP_LINEAR else mag
        val wrap = if (repeat) GLES30.GL_REPEAT else GLES30.GL_CLAMP_TO_EDGE
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, min)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, mag)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, wrap)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, wrap)
    }

    fun mipLevels(w: Int, h: Int): Int { var n = 1; var m = maxOf(w, h); while (m > 1) { m = m shr 1; n++ }; return n }

    /** A data texture. [bytes] is a direct buffer, tightly packed. */
    fun dataTexture(w: Int, h: Int, internal: Int, format: Int, type: Int, bytes: ByteBuffer?, linear: Boolean = true, repeat: Boolean = false, mips: Boolean = false): Int {
        val tex = texture()
        bind(Units.SRC, tex)
        GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, if (mips) mipLevels(w, h) else 1, internal, w, h)
        if (bytes != null) {
            GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
            GLES30.glTexSubImage2D(GLES30.GL_TEXTURE_2D, 0, 0, 0, w, h, format, type, bytes)
        }
        if (mips) GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
        sampling(linear, repeat, mips)
        return tex
    }

    fun bind(unit: Int, tex: Int) {
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + unit)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex)
    }

    fun direct(bytes: Int): ByteBuffer = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder())

    /** Logs pending GL errors (development builds call this after each stage of a load). */
    fun check(where: String) {
        var n = 0
        while (n++ < 8) {
            val e = GLES30.glGetError()
            if (e == GLES30.GL_NO_ERROR) return
            Log.e(TAG, "GL error 0x${Integer.toHexString(e)} at $where")
        }
    }
}

/** A colour texture (optionally two, a depth buffer, mips) with its framebuffer. */
internal class Target(private val label: String) {
    var fbo = 0; private set
    var tex = 0; private set
    var tex2 = 0; private set
    private var depth = 0
    var w = 0; private set
    var h = 0; private set
    private var format = 0
    private var format2 = 0
    private var hasMips = false
    private var hasDepth = false
    private var repeat = false

    /** (Re)allocates when anything differs. False = the driver refused the framebuffer. */
    fun ensure(width: Int, height: Int, fmt: Int, fmt2: Int = 0, depthBuffer: Boolean = false, mips: Boolean = false, wrap: Boolean = false): Boolean {
        val nw = width.coerceAtLeast(1)
        val nh = height.coerceAtLeast(1)
        if (fbo != 0 && nw == w && nh == h && fmt == format && fmt2 == format2 && depthBuffer == hasDepth && mips == hasMips && wrap == repeat) return true
        release()
        w = nw; h = nh; format = fmt; format2 = fmt2; hasDepth = depthBuffer; hasMips = mips; repeat = wrap
        tex = color(fmt)
        if (fmt2 != 0) tex2 = color(fmt2)
        fbo = Gl.framebuffer()
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, tex, 0)
        if (tex2 != 0) {
            GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT1, GLES30.GL_TEXTURE_2D, tex2, 0)
            GLES30.glDrawBuffers(2, TWO, 0)
        }
        if (depthBuffer) {
            depth = Gl.renderbuffer()
            GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, depth)
            GLES30.glRenderbufferStorage(GLES30.GL_RENDERBUFFER, GLES30.GL_DEPTH_COMPONENT24, w, h)
            GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT, GLES30.GL_RENDERBUFFER, depth)
        }
        val status = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER)
        if (status != GLES30.GL_FRAMEBUFFER_COMPLETE) {
            Log.e(Gl.TAG, "$label: framebuffer 0x${Integer.toHexString(status)} for ${w}x$h format 0x${Integer.toHexString(fmt)}")
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            release()
            return false
        }
        clear(0f, 0f, 0f, 0f)
        return true
    }

    private fun color(fmt: Int): Int {
        val t = Gl.texture()
        Gl.bind(Units.SRC, t) // never whatever unit happens to be active: a frame's textures stay where they were put
        GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, if (hasMips) Gl.mipLevels(w, h) else 1, fmt, w, h)
        Gl.sampling(linear = true, repeat = repeat, mips = hasMips)
        return t
    }

    /** Binds as the draw target; [discard] tells a tiler not to load the old contents. */
    fun bind(discard: Boolean = true) {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
        GLES30.glViewport(0, 0, w, h)
        if (discard) GLES30.glInvalidateFramebuffer(GLES30.GL_FRAMEBUFFER, if (hasDepth) (if (tex2 != 0) 3 else 2) else (if (tex2 != 0) 2 else 1), if (hasDepth) (if (tex2 != 0) CCD else CD) else CC, 0)
    }

    fun clear(r: Float, g: Float, b: Float, a: Float, discard: Boolean = true) {
        bind(discard)
        GLES30.glClearColor(r, g, b, a)
        GLES30.glClear(if (hasDepth) GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT else GLES30.GL_COLOR_BUFFER_BIT)
    }

    /** After drawing: the depth contents are not needed (saves a tiler's resolve). */
    fun dropDepth() { if (hasDepth) GLES30.glInvalidateFramebuffer(GLES30.GL_FRAMEBUFFER, 1, D, 0) }

    fun mipmap() {
        if (!hasMips) return
        Gl.bind(Units.SRC, tex); GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
        if (tex2 != 0) { Gl.bind(Units.SRC, tex2); GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D) }
    }

    /** Gives up the framebuffer but hands the textures to the caller (loader -> render thread; framebuffers are not shared). */
    fun takeTextures(): IntArray {
        val out = intArrayOf(tex, tex2)
        Gl.deleteFramebuffer(fbo); Gl.deleteRenderbuffer(depth)
        fbo = 0; depth = 0; tex = 0; tex2 = 0; w = 0; h = 0
        return out
    }

    fun release() {
        Gl.deleteFramebuffer(fbo); Gl.deleteTexture(tex); Gl.deleteTexture(tex2); Gl.deleteRenderbuffer(depth)
        forget()
    }

    /** The context is gone, and the handles with it. */
    fun forget() { fbo = 0; tex = 0; tex2 = 0; depth = 0; w = 0; h = 0; format = 0; format2 = 0 }

    private companion object {
        val TWO = intArrayOf(GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_COLOR_ATTACHMENT1)
        val CC = intArrayOf(GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_COLOR_ATTACHMENT1)
        val CD = intArrayOf(GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_DEPTH_ATTACHMENT)
        val CCD = intArrayOf(GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_COLOR_ATTACHMENT1, GLES30.GL_DEPTH_ATTACHMENT)
        val D = intArrayOf(GLES30.GL_DEPTH_ATTACHMENT)
    }
}
