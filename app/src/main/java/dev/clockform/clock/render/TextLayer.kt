package dev.clockform.clock.render

import android.opengl.GLES30
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * Batches SDF glyph quads and MAX-blends them into an RGBA8 text target (channel layout per common.glsl).
 * Per-quad attributes are taken from the public style fields at the time [quad] is called. GL thread only.
 */
internal class TextLayer {
    // ---- style of the next quads ----
    /** Target pixels per atlas pixel. */
    var scale = 1f
    /** 0 primary (r), 1 secondary (g). */
    var channel = 0f
    var phase = 0f
    /** Primary glyphs: engine glint floor (rollover flash, ringing breath), 0..1. Never reaches the themes. */
    var glow = 0f
    var id = 0f
    /** 0 plain, 1 morph, 2 dissolve, 3 glitch. */
    var kind = 0f
    var t = 0f
    var alpha = 1f
    /** Atlas spread (atlas pixels) of the glyph's tier. */
    var spread = 1f
    /** Kinds 0-3: sweep position and strength. Kind 4 (blur): the cell's v range. */
    var c0 = 0f
    var c1 = 0f
    private var clipX0 = -1e9f
    private var clipY0 = -1e9f
    private var clipX1 = 1e9f
    private var clipY1 = 1e9f

    private val data: FloatBuffer =
        ByteBuffer.allocateDirect(MAX_QUADS * 4 * STRIDE).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private var quads = 0

    private var program = 0
    private var vao = 0
    private var vbo = 0
    private var ibo = 0
    private var lRes = -1
    private var lAtlas = -1
    private var lAtlasSize = -1
    private var lSpread = -1
    private var lTime = -1

    fun init(lib: ShaderLibrary) {
        program = lib.program(VS, FS)
        if (program != 0) {
            lRes = GLES30.glGetUniformLocation(program, "uRes")
            lAtlas = GLES30.glGetUniformLocation(program, "uAtlas")
            lAtlasSize = GLES30.glGetUniformLocation(program, "uAtlasSize")
            lSpread = GLES30.glGetUniformLocation(program, "uTextSpread")
            lTime = GLES30.glGetUniformLocation(program, "uTime")
        }
        vao = GlUtil.genVertexArray()
        vbo = GlUtil.genBuffer()
        ibo = GlUtil.genBuffer()
        GLES30.glBindVertexArray(vao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, MAX_QUADS * 4 * STRIDE, null, GLES30.GL_STREAM_DRAW)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, STRIDE, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 4, GLES30.GL_FLOAT, false, STRIDE, 8)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 4, GLES30.GL_FLOAT, false, STRIDE, 24)
        GLES30.glEnableVertexAttribArray(3)
        GLES30.glVertexAttribPointer(3, 4, GLES30.GL_FLOAT, false, STRIDE, 40)
        GLES30.glEnableVertexAttribArray(4)
        GLES30.glVertexAttribPointer(4, 4, GLES30.GL_FLOAT, false, STRIDE, 56)
        GLES30.glEnableVertexAttribArray(5)
        GLES30.glVertexAttribPointer(5, 4, GLES30.GL_FLOAT, false, STRIDE, 72)
        val idx = ByteBuffer.allocateDirect(MAX_QUADS * 6 * 2).order(ByteOrder.nativeOrder()).asShortBuffer()
        for (q in 0 until MAX_QUADS) {
            val b = q * 4
            idx.put(b.toShort()).put((b + 1).toShort()).put((b + 2).toShort())
            idx.put((b + 2).toShort()).put((b + 1).toShort()).put((b + 3).toShort())
        }
        idx.position(0)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ibo)
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, MAX_QUADS * 6 * 2, idx, GLES30.GL_STATIC_DRAW)
        GLES30.glBindVertexArray(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
    }

    fun forget() {
        program = 0
        vao = 0
        vbo = 0
        ibo = 0
    }

    fun begin() {
        quads = 0
        data.clear()
        noClip()
    }

    /** Resets per-quad extras (sweep / blur range). */
    fun noExtras() {
        c0 = 0f
        c1 = 0f
        glow = 0f
    }

    fun noClip() {
        clipX0 = -1e9f; clipY0 = -1e9f; clipX1 = 1e9f; clipY1 = 1e9f
    }

    /** Clip rectangle in target pixels (bottom-left origin). */
    fun clip(x0: Float, y0: Float, x1: Float, y1: Float) {
        clipX0 = x0; clipY0 = y0; clipX1 = x1; clipY1 = y1
    }

    /**
     * One glyph quad in target pixels (bottom-left origin; y0 bottom, y1 top). UV rects: u0/v0 is the cell's
     * top-left in the atlas (v grows downwards), for glyph A and glyph B (same cell geometry).
     */
    fun quad(
        x0: Float, y0: Float, x1: Float, y1: Float,
        ua0: Float, va0: Float, ua1: Float, va1: Float,
        ub0: Float, vb0: Float, ub1: Float, vb1: Float,
    ) {
        if (quads >= MAX_QUADS) return
        vertex(x0, y0, ua0, va1, ub0, vb1, 0f, 0f)
        vertex(x1, y0, ua1, va1, ub1, vb1, 1f, 0f)
        vertex(x0, y1, ua0, va0, ub0, vb0, 0f, 1f)
        vertex(x1, y1, ua1, va0, ub1, vb0, 1f, 1f)
        quads++
    }

    private fun vertex(x: Float, y: Float, ua: Float, va: Float, ub: Float, vb: Float, qx: Float, qy: Float) {
        data.put(x).put(y)
        data.put(ua).put(va).put(ub).put(vb)
        data.put(scale).put(if (channel >= 0.5f) channel else -glow).put(phase).put(id)
        data.put(kind).put(t).put(alpha).put(spread)
        data.put(clipX0).put(clipY0).put(clipX1).put(clipY1)
        data.put(c0).put(c1).put(qx).put(qy)
    }

    /** Clears [target] and draws the batch into it. */
    fun draw(target: RenderTarget, atlasTex: Int, atlasW: Int, atlasH: Int, textSpread: Float, time: Float) {
        target.clear()
        if (quads == 0 || program == 0 || atlasTex == 0) return
        data.position(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, MAX_QUADS * 4 * STRIDE, null, GLES30.GL_STREAM_DRAW)
        GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, quads * 4 * STRIDE, data)
        GLES30.glUseProgram(program)
        GLES30.glUniform2f(lRes, target.width.toFloat(), target.height.toFloat())
        GLES30.glUniform2f(lAtlasSize, atlasW.toFloat(), atlasH.toFloat())
        GLES30.glUniform1f(lSpread, textSpread)
        GLES30.glUniform1f(lTime, time)
        GLES30.glUniform1i(lAtlas, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, atlasTex)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendEquation(GLES30.GL_MAX)
        GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE)
        GLES30.glBindVertexArray(vao)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, quads * 6, GLES30.GL_UNSIGNED_SHORT, 0)
        GLES30.glBindVertexArray(0)
        GLES30.glBlendEquation(GLES30.GL_FUNC_ADD)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
    }

    companion object {
        const val MAX_QUADS = 1024
        /** 22 floats per vertex: pos2, uv4, a4, b4, clip4, c4. */
        private const val STRIDE = 22 * 4
        private const val VS = "shaders/engine/text.vert"
        private const val FS = "shaders/engine/text.frag"
    }
}
