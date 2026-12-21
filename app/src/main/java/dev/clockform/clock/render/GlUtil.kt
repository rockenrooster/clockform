package dev.clockform.clock.render

import android.opengl.GLES30
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Random

/** Small GL helpers. GL thread only. */
internal object GlUtil {
    const val TAG = "ClockForm/GL"

    private val tmp = IntArray(4)
    private val discardColor = intArrayOf(GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_COLOR_ATTACHMENT1)
    val drawBuffers2 = intArrayOf(GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_COLOR_ATTACHMENT1)

    fun compileShader(type: Int, source: String, label: String): Int {
        val s = GLES30.glCreateShader(type)
        if (s == 0) {
            Log.e(TAG, "$label: glCreateShader failed")
            return 0
        }
        GLES30.glShaderSource(s, source)
        GLES30.glCompileShader(s)
        GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, tmp, 0)
        if (tmp[0] == 0) {
            Log.e(TAG, "$label: shader compile failed:\n${GLES30.glGetShaderInfoLog(s)}")
            GLES30.glDeleteShader(s)
            return 0
        }
        return s
    }

    /** Links and returns the program, or 0 (logged). Does not delete the shaders. */
    fun linkProgram(vs: Int, fs: Int, label: String): Int {
        val p = GLES30.glCreateProgram()
        if (p == 0) {
            Log.e(TAG, "$label: glCreateProgram failed")
            return 0
        }
        GLES30.glAttachShader(p, vs)
        GLES30.glAttachShader(p, fs)
        GLES30.glLinkProgram(p)
        GLES30.glGetProgramiv(p, GLES30.GL_LINK_STATUS, tmp, 0)
        if (tmp[0] == 0) {
            Log.e(TAG, "$label: program link failed:\n${GLES30.glGetProgramInfoLog(p)}")
            GLES30.glDeleteProgram(p)
            return 0
        }
        GLES30.glDetachShader(p, vs)
        GLES30.glDetachShader(p, fs)
        return p
    }

    /** Compiles a fragment shader against an existing vertex shader and links. 0 on failure (logged). */
    fun buildProgram(vs: Int, fsSource: String, label: String): Int {
        if (vs == 0) return 0
        val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, fsSource, label)
        if (fs == 0) return 0
        val p = linkProgram(vs, fs, label)
        GLES30.glDeleteShader(fs)
        return p
    }

    fun genTexture(): Int { GLES30.glGenTextures(1, tmp, 0); return tmp[0] }
    fun genFramebuffer(): Int { GLES30.glGenFramebuffers(1, tmp, 0); return tmp[0] }
    fun genBuffer(): Int { GLES30.glGenBuffers(1, tmp, 0); return tmp[0] }
    fun genVertexArray(): Int { GLES30.glGenVertexArrays(1, tmp, 0); return tmp[0] }

    fun deleteTexture(id: Int) { if (id != 0) { tmp[0] = id; GLES30.glDeleteTextures(1, tmp, 0) } }
    fun deleteFramebuffer(id: Int) { if (id != 0) { tmp[0] = id; GLES30.glDeleteFramebuffers(1, tmp, 0) } }
    fun deleteBuffer(id: Int) { if (id != 0) { tmp[0] = id; GLES30.glDeleteBuffers(1, tmp, 0) } }
    fun deleteVertexArray(id: Int) { if (id != 0) { tmp[0] = id; GLES30.glDeleteVertexArrays(1, tmp, 0) } }

    fun getInt(pname: Int): Int { GLES30.glGetIntegerv(pname, tmp, 0); return tmp[0] }

    fun programInt(program: Int, pname: Int): Int { GLES30.glGetProgramiv(program, pname, tmp, 0); return tmp[0] }

    /** Tells a tiler the current framebuffer's colour need not be loaded (it is about to be overwritten). */
    fun discardColor(attachments: Int = 1) { GLES30.glInvalidateFramebuffer(GLES30.GL_FRAMEBUFFER, attachments, discardColor, 0) }

    fun setSampling(linear: Boolean, repeat: Boolean) {
        val f = if (linear) GLES30.GL_LINEAR else GLES30.GL_NEAREST
        val w = if (repeat) GLES30.GL_REPEAT else GLES30.GL_CLAMP_TO_EDGE
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, f)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, f)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, w)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, w)
    }

    /** 256x256 RGBA8 tileable white noise (independent channels), repeat + linear, as common.glsl documents. */
    fun createNoiseTexture(): Int {
        val bytes = ByteArray(256 * 256 * 4)
        Random(0x5EEDL).nextBytes(bytes)
        val buf = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder())
        buf.put(bytes).position(0)
        val tex = genTexture()
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex)
        GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, GLES30.GL_RGBA8, 256, 256)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
        GLES30.glTexSubImage2D(GLES30.GL_TEXTURE_2D, 0, 0, 0, 256, 256, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buf)
        setSampling(linear = true, repeat = true)
        return tex
    }

    /** RGBA16F when colour-renderable here (EXT_color_buffer_half_float / _float), else RGBA8. */
    fun pickHdrFormat(extensions: String): Int {
        if (!extensions.contains("GL_EXT_color_buffer_half_float") && !extensions.contains("GL_EXT_color_buffer_float")) {
            Log.w(TAG, "No half-float render targets: falling back to RGBA8 (LDR) scene targets")
            return GLES30.GL_RGBA8
        }
        val probe = RenderTarget()
        val ok = probe.ensure(4, 4, GLES30.GL_RGBA16F)
        probe.release()
        if (!ok) Log.w(TAG, "RGBA16F framebuffer incomplete: falling back to RGBA8 (LDR) scene targets")
        return if (ok) GLES30.GL_RGBA16F else GLES30.GL_RGBA8
    }
}

/** A colour texture with its framebuffer. GL thread only. */
internal class RenderTarget {
    var tex = 0
        private set
    var fbo = 0
        private set
    /** Optional second colour attachment (MRT), 0 if none. */
    var tex2 = 0
        private set
    var width = 0
        private set
    var height = 0
        private set
    private var format = 0
    private var format2 = 0

    val valid: Boolean get() = fbo != 0

    /** (Re)allocates when the size or format differs. Returns false if the framebuffer is unusable. */
    fun ensure(w: Int, h: Int, internalFormat: Int, secondFormat: Int = 0): Boolean {
        if (fbo != 0 && w == width && h == height && internalFormat == format && secondFormat == format2) return true
        release()
        width = w.coerceAtLeast(1)
        height = h.coerceAtLeast(1)
        format = internalFormat
        format2 = secondFormat
        tex = GlUtil.genTexture()
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex)
        GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, internalFormat, width, height)
        GlUtil.setSampling(linear = true, repeat = false)
        fbo = GlUtil.genFramebuffer()
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, tex, 0)
        if (secondFormat != 0) {
            tex2 = GlUtil.genTexture()
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex2)
            GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, secondFormat, width, height)
            GlUtil.setSampling(linear = true, repeat = false)
            GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT1, GLES30.GL_TEXTURE_2D, tex2, 0)
            GLES30.glDrawBuffers(2, GlUtil.drawBuffers2, 0)
        }
        val status = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER)
        if (status == GLES30.GL_FRAMEBUFFER_COMPLETE) {
            GLES30.glViewport(0, 0, width, height)
            GLES30.glClearColor(0f, 0f, 0f, 0f)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        if (status != GLES30.GL_FRAMEBUFFER_COMPLETE) {
            Log.e(GlUtil.TAG, "Framebuffer incomplete (0x${Integer.toHexString(status)}) for ${width}x$height format 0x${Integer.toHexString(internalFormat)}")
            release()
            return false
        }
        return true
    }

    /** Binds as the draw target with a matching viewport; [discard] skips loading old contents on tilers. */
    fun bind(discard: Boolean) {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
        GLES30.glViewport(0, 0, width, height)
        if (discard) GlUtil.discardColor(if (tex2 != 0) 2 else 1)
    }

    fun clear() {
        bind(discard = true)
        GLES30.glClearColor(0f, 0f, 0f, 0f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
    }

    fun release() {
        GlUtil.deleteFramebuffer(fbo)
        GlUtil.deleteTexture(tex)
        GlUtil.deleteTexture(tex2)
        forget()
    }

    /** After a context loss: the handles are already gone. */
    fun forget() {
        tex = 0
        tex2 = 0
        fbo = 0
        width = 0
        height = 0
        format = 0
        format2 = 0
    }
}
