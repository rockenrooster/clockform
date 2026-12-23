package dev.clockform.clock.engine

import android.opengl.GLES30
import java.nio.ByteBuffer

/**
 * Whether the GPU still listens. After a fault some drivers (Adreno 6xx for one) accept every command and draw nothing any
 * more, without an error, a lost context or a failed swap: the clock would show the same minute for ever. So once a second
 * one texel is painted in a new colour and read back a few frames later, without waiting for it. Its silence only counts on a
 * GPU that has answered before: one that cannot do this at all must not be taken for dead.
 */
internal class Pulse {
    private val dot = Target("pulse")
    private var pbo = 0
    private var colour = 0
    private var asked = 0
    private var frames = EVERY - 10 // the first question comes at once
    private var misses = 0

    /** Call once per frame. False: the GPU has not answered twice in a row. */
    fun beat(): Boolean {
        frames++
        if (asked == 0) { if (frames >= EVERY) ask() }
        else if (frames >= asked + PATIENCE) {
            if (answered()) { misses = 0; proven = true } else misses++
            asked = 0
            frames = if (misses > 0) EVERY - 10 else 0 // doubt is settled quickly
        }
        return misses < 2 || !proven
    }

    private fun ask() {
        if (pbo == 0) {
            pbo = Gl.buffer()
            GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, pbo)
            GLES30.glBufferData(GLES30.GL_PIXEL_PACK_BUFFER, 4, null, GLES30.GL_STREAM_READ)
        }
        if (!dot.ensure(1, 1, Gl.RGBA8)) return
        colour = colour % 250 + 1
        dot.clear(colour / 255f, 0f, 0f, 1f)
        GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, pbo)
        GLES30.glReadPixels(0, 0, 1, 1, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, 0)
        GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, 0)
        asked = frames
    }

    private fun answered(): Boolean {
        GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, pbo)
        val b = GLES30.glMapBufferRange(GLES30.GL_PIXEL_PACK_BUFFER, 0, 4, GLES30.GL_MAP_READ_BIT) as? ByteBuffer
        val got = if (b != null && b.capacity() >= 1) b.get(0).toInt() and 255 else -1
        if (b != null) GLES30.glUnmapBuffer(GLES30.GL_PIXEL_PACK_BUFFER)
        GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, 0)
        return kotlin.math.abs(got - colour) <= 1
    }

    fun release() { dot.release(); Gl.deleteBuffer(pbo); pbo = 0; asked = 0 }

    private companion object {
        /** Frames between two questions, and until the answer is looked at (by then it is there, nobody waits). */
        const val EVERY = 60
        /** This phone's GPU has answered before (it stays the same one, whatever happens to the context). */
        @Volatile var proven = false
        const val PATIENCE = 6
    }
}
