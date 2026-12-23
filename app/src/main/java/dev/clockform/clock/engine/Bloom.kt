package dev.clockform.clock.engine

import android.opengl.GLES30
import kotlin.math.max
import kotlin.math.min

/** Glow: bright parts of the world and the numerals, from a quarter of the size down a chain of halves and back up. */
internal class Bloom(private val programs: Programs) {
    private val chain = Array(LEVELS) { Target("bloom $it") }
    private var last = Target("bloom, last frame")
    /** How much bloom the scene pass adds: none in a world's first frame. */
    var share = 0f; private set
    private var of: PostSpec? = null
    /** Multiply the result by this. */
    var norm = 1f; private set
    val tex: Int get() = chain[0].tex

    /** Call before the scene is drawn: [share] and [norm] for world [p]. */
    fun begin(p: PostSpec, levels: Int) {
        share = if (of === p && chain[0].tex != 0) p.bloom else 0f
        of = p
        val weight = mix(0.45f, 1.05f, p.radius)
        var sum = 1f; var ww = 1f
        for (i in 1 until levels.coerceIn(2, LEVELS)) { ww *= weight; sum += ww }
        norm = 1f / sum
    }

    fun draw(p: PostSpec, w: Int, h: Int, scene: Target, format: Int, levels: Int) {
        val t = chain[0]; chain[0] = last; last = t
        val n = levels.coerceIn(2, LEVELS)
        var tw = max(1, w / 4); var th = max(1, h / 4)
        for (i in 0 until n) { chain[i].ensure(tw, th, format); tw = max(1, tw / 2); th = max(1, th / 2) }
        GLES30.glDisable(GLES30.GL_BLEND)
        val pre = programs.engine("bloom_pre")
        pre.use()
        chain[0].bind()
        GLES30.glUniform1f(pre.px, w.toFloat() / chain[0].w)
        GLES30.glUniform4f(pre.a, p.threshold, p.knee, 1f / scene.w, 1f / scene.h)
        Gl.bind(Units.SCENE, scene.tex)
        Gl.bind(Units.BLOOM, last.tex)
        GLES30.glUniform4f(pre.b, share * norm, 0f, 0f, 0f)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
        val down = programs.engine("bloom_down")
        down.use()
        for (i in 1 until n) {
            chain[i].bind()
            GLES30.glUniform4f(down.a, 1f / chain[i - 1].w, 1f / chain[i - 1].h, 1f / chain[i].w, 1f / chain[i].h)
            Gl.bind(Units.SRC, chain[i - 1].tex)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
        }
        val up = programs.engine("bloom_up")
        up.use()
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE)
        val weight = mix(0.45f, 1.05f, p.radius)
        GLES30.glUniform4f(up.b, weight, 0f, 0f, 0f)
        for (i in n - 2 downTo 0) {
            chain[i].bind(discard = false)
            GLES30.glUniform4f(up.a, 1f / chain[i + 1].w, 1f / chain[i + 1].h, 1f / chain[i].w, 1f / chain[i].h)
            Gl.bind(Units.SRC, chain[i + 1].tex)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
        }
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    fun release() { chain.forEach { it.release() }; last.release(); of = null }

    private companion object { const val LEVELS = 6 }
}

/** GPU time of the frame (and, for development, of each pass) without waiting for it. */
internal class GpuTimer {
    private val ok = (GLES30.glGetString(GLES30.GL_EXTENSIONS) ?: "").contains("GL_EXT_disjoint_timer_query")
    private val ids = IntArray(RING * PASSES)
    private val used = IntArray(RING)
    private val names = Array(RING) { arrayOfNulls<String>(PASSES) }
    private var frame = 0
    private var open = false
    private val out = IntArray(1)
    /** Smoothed milliseconds per frame, 0 = unknown. */
    var ms = 0f; private set
    val passes = LinkedHashMap<String, Float>()

    init { if (ok) GLES30.glGenQueries(ids.size, ids, 0) }

    val available: Boolean get() = ok

    fun begin(name: String) {
        if (!ok) return
        end()
        val s = frame % RING
        val i = used[s]
        if (i >= PASSES) return
        names[s][i] = name
        GLES30.glBeginQuery(TIME_ELAPSED, ids[s * PASSES + i])
        used[s] = i + 1
        open = true
    }

    fun end() { if (open) { GLES30.glEndQuery(TIME_ELAPSED); open = false } }

    /** Once per frame, after everything is drawn: reads the oldest finished frame. */
    fun next() {
        if (!ok) return
        end()
        frame++
        val s = frame % RING
        val n = used[s]
        if (n > 0) {
            GLES30.glGetQueryObjectuiv(ids[s * PASSES + n - 1], GLES30.GL_QUERY_RESULT_AVAILABLE, out, 0)
            if (out[0] != 0) {
                GLES30.glGetIntegerv(GPU_DISJOINT, out, 0)
                val valid = out[0] == 0
                var total = 0f
                for (i in 0 until n) {
                    GLES30.glGetQueryObjectuiv(ids[s * PASSES + i], GLES30.GL_QUERY_RESULT, out, 0)
                    val v = (out[0].toLong() and 0xFFFFFFFFL) / 1e6f
                    total += v
                    if (valid && Dev.stats) { val k = names[s][i]!!; val o = passes[k]; passes[k] = if (o == null) v else o + (v - o) * 0.06f }
                }
                if (valid && total in 0.01f..500f) ms = if (ms == 0f) total else ms + (total - ms) * 0.1f
            }
        }
        used[s] = 0
    }

    fun reset() { ms = 0f; passes.clear() }

    private companion object {
        const val RING = 5
        const val PASSES = 14
        const val TIME_ELAPSED = 0x88BF
        const val GPU_DISJOINT = 0x8FBB
    }
}

/** Whether the GPU keeps up: a fence after every frame; one that is still open when the next frame but one starts is late. */
internal class Fences {
    private val open = LongArray(8)
    private var head = 0
    private var size = 0

    fun add() {
        if (size == open.size) { GLES30.glDeleteSync(open[head]); head = (head + 1) % open.size; size-- }
        open[(head + size) % open.size] = GLES30.glFenceSync(GLES30.GL_SYNC_GPU_COMMANDS_COMPLETE, 0)
        size++
    }

    /** Call at the start of a frame. */
    fun late(): Boolean {
        while (size > 0) {
            val s = GLES30.glClientWaitSync(open[head], 0, 0L)
            if (s != GLES30.GL_ALREADY_SIGNALED && s != GLES30.GL_CONDITION_SATISFIED) break
            GLES30.glDeleteSync(open[head]); head = (head + 1) % open.size; size--
        }
        return size >= 2
    }

    fun forget() { while (size > 0) { GLES30.glDeleteSync(open[head]); head = (head + 1) % open.size; size-- } }
}

/**
 * How large the scene is drawn relative to the screen, so that every frame is ready in time. The numerals are always
 * drawn at full size. Goes down quickly when frames are late and up again carefully: a step up that fails doubles the
 * wait before the next try. What a world settled on is remembered for the next time.
 */
internal class SceneScale(private val load: (String) -> Float, private val save: (String, Float) -> Unit) {
    var value = 1f; private set
    /** Share of late frames lately. */
    var lateShare = 0f; private set
    private var key = ""
    private var most = 1f
    private var hold = 0f
    private var good = 0f
    private var patience = 6f
    private var sinceUp = 99f
    private var strain = 0f

    fun begin(name: String, max: Float) {
        if (name == key && max == most) return
        key = name; most = max
        val known = load(name)
        value = if (known > 0f) known.coerceIn(LEAST, max) else min(max, FIRST)
        hold = 0.8f; good = 0f; strain = 0f; lateShare = 0f; patience = 6f; sinceUp = 99f
    }

    /** True when the scale changed. [pause]: something unusual is going on, do not judge by it. */
    fun update(late: Boolean, gapNs: Long, budgetNs: Long, dt: Float, pause: Boolean): Boolean {
        if (Dev.scale > 0f) { val c = value != Dev.scale; value = Dev.scale; return c }
        sinceUp += dt
        if (pause) { hold = max(hold, 0.5f); lateShare = 0f; return false }
        val bad = if (late || gapNs > budgetNs + budgetNs / 2) 1f else 0f
        lateShare += (bad - lateShare) * min(1f, dt * 2.2f)
        hold -= dt
        if (hold > 0f) return false
        good = if (lateShare < 0.04f) good + dt else 0f
        strain = if (lateShare > 0.045f) strain + dt else max(0f, strain - dt * 2f)
        val old = value
        // One frame in eight is the most that still passes for smooth, and one in twenty only for a while.
        if ((lateShare > 0.13f || strain > 3.5f) && value > LEAST) {
            value = (value - if (lateShare > 0.6f) 0.15f else 0.05f).coerceAtLeast(LEAST)
            if (sinceUp < 5f) patience = min(patience * 2f, 240f)
        } else if (good > patience && value < most) {
            value = (value + 0.05f).coerceAtMost(most)
            sinceUp = 0f
        }
        if (value == old) return false
        hold = 0.7f; good = 0f; strain = 0f; lateShare = 0f
        save(key, value)
        return true
    }

    private companion object {
        const val LEAST = 0.40f
        /** Where a world starts on a phone that has never shown it. */
        const val FIRST = 0.75f
    }
}
