package dev.clockform.clock.render

import android.opengl.GLES30
import dev.clockform.clock.core.BurstKind
import dev.clockform.clock.core.ParticleStyle
import kotlin.math.max

/** Recent bursts (surface pixels, top-left origin; start on the particle clock). */
internal class BurstRing {
    val size = 32
    val kind = IntArray(size)
    val x = FloatArray(size)
    val y = FloatArray(size)
    val strength = FloatArray(size)
    val start = DoubleArray(size) { -1e9 }
    val seed = FloatArray(size)
    /** Posted without a position: centred on the hero (spawned on its edge, re-centred each frame). */
    val fromHero = BooleanArray(size)
    /** Particles at ULTRA (scaled by quality); 0 = by BurstKind share of ParticleStyle.burstCount. */
    val count = IntArray(size)
    /** Speed multiplier. */
    val speed = FloatArray(size) { 1f }
    private var head = 0
    private var counter = 0

    fun add(kind: Int, x: Float, y: Float, strength: Float, t: Double, hero: Boolean, count: Int = 0, speed: Float = 1f) {
        val i = head
        fromHero[i] = hero
        this.count[i] = count
        this.speed[i] = speed
        this.kind[i] = kind
        this.x[i] = x
        this.y[i] = y
        this.strength[i] = strength
        start[i] = t
        seed[i] = (counter++ % 997) * 0.7310586f + 3.1f
        head = (head + 1) % size
    }

    fun clear() {
        for (i in 0 until size) start[i] = -1e9
    }
}

/**
 * Stateless GPU particles: ambient fields per ParticleStyle and event bursts, drawn instanced into a premultiplied
 * HDR target (cleared each frame) that the post chain composites over the theme. GL thread only.
 */
internal class Particles {
    private var program = 0
    private var vao = 0
    private var lRes = -1
    private var lTime = -1
    private var lPxPerDp = -1
    private var lKind = -1
    private var lBurstMode = -1
    private var lSeed = -1
    private var lColorA = -1
    private var lColorB = -1
    private var lSize = -1
    private var lSpeed = -1
    private var lGravity = -1
    private var lIntensity = -1
    private var lOrigin = -1
    private var lTouch = -1
    private var lMotion = -1
    private var lEnergy = -1
    private var lAdditive = -1
    private var lSpawn = -1
    private var lBurstSpeed = -1
    private var lText = -1
    private var lTextFade = -1
    private var active = false

    fun init(lib: ShaderLibrary) {
        program = lib.program(VS, FS)
        vao = GlUtil.genVertexArray()
        if (program == 0) return
        lRes = GLES30.glGetUniformLocation(program, "uRes")
        lTime = GLES30.glGetUniformLocation(program, "uTime")
        lPxPerDp = GLES30.glGetUniformLocation(program, "uPxPerDp")
        lKind = GLES30.glGetUniformLocation(program, "uKind")
        lBurstMode = GLES30.glGetUniformLocation(program, "uBurstMode")
        lSeed = GLES30.glGetUniformLocation(program, "uSeed")
        lColorA = GLES30.glGetUniformLocation(program, "uColorA")
        lColorB = GLES30.glGetUniformLocation(program, "uColorB")
        lSize = GLES30.glGetUniformLocation(program, "uSize")
        lSpeed = GLES30.glGetUniformLocation(program, "uSpeed")
        lGravity = GLES30.glGetUniformLocation(program, "uGravity")
        lIntensity = GLES30.glGetUniformLocation(program, "uIntensity")
        lOrigin = GLES30.glGetUniformLocation(program, "uOrigin")
        lTouch = GLES30.glGetUniformLocation(program, "uTouch")
        lMotion = GLES30.glGetUniformLocation(program, "uMotion")
        lEnergy = GLES30.glGetUniformLocation(program, "uEnergy")
        lAdditive = GLES30.glGetUniformLocation(program, "uAdditive")
        lSpawn = GLES30.glGetUniformLocation(program, "uSpawn")
        lBurstSpeed = GLES30.glGetUniformLocation(program, "uBurstSpeed")
        lText = GLES30.glGetUniformLocation(program, "uText")
        lTextFade = GLES30.glGetUniformLocation(program, "uTextFade")
    }

    fun forget() {
        program = 0
        vao = 0
    }

    /**
     * Clears [target] and prepares state; the draws below are no-ops if the program is missing. [textTex] is the
     * text layer (same size): particles fade ~70% over the numerals.
     */
    fun begin(
        target: RenderTarget, textTex: Int, time: Float, pxPerDp: Float,
        touchX: Float, touchY: Float, touchPressed: Float, motion: Float, energy: Float,
    ) {
        target.clear()
        active = program != 0
        if (!active) return
        GLES30.glUseProgram(program)
        GLES30.glBindVertexArray(vao)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendEquation(GLES30.GL_FUNC_ADD)
        GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glUniform2f(lRes, target.width.toFloat(), target.height.toFloat())
        GLES30.glUniform1f(lTime, time)
        GLES30.glUniform1f(lPxPerDp, pxPerDp)
        GLES30.glUniform4f(lTouch, touchX, touchY, touchPressed, 0f)
        GLES30.glUniform1f(lMotion, motion)
        GLES30.glUniform1f(lEnergy, energy)
        GLES30.glUniform4f(lSpawn, 0f, 0f, 0f, 0f)
        GLES30.glUniform1i(lText, 0)
        GLES30.glUniform1f(lTextFade, if (textTex != 0) TEXT_FADE else 0f)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textTex)
    }

    private fun style(s: ParticleStyle, intensity: Float) {
        GLES30.glUniform3f(lColorA, comp(s.colorA, 0), comp(s.colorA, 1), comp(s.colorA, 2))
        GLES30.glUniform3f(lColorB, comp(s.colorB, 0), comp(s.colorB, 1), comp(s.colorB, 2))
        GLES30.glUniform1f(lSize, s.size)
        GLES30.glUniform1f(lSpeed, s.speed)
        GLES30.glUniform1f(lGravity, s.gravity)
        GLES30.glUniform1f(lIntensity, intensity)
        GLES30.glUniform1f(lAdditive, if (s.additive) 1f else 0f)
    }

    /** The ambient field of a theme; [qualityScale] multiplies ParticleStyle.count (ULTRA = 1, LOW = 1/8). */
    fun ambient(s: ParticleStyle, intensity: Float, qualityScale: Float, seed: Float) {
        if (!active || intensity <= 0.002f) return
        val count = (s.count * qualityScale).toInt()
        if (count <= 0) return
        style(s, intensity)
        GLES30.glUniform1i(lKind, s.kind.ordinal)
        GLES30.glUniform1i(lBurstMode, 0)
        GLES30.glUniform1f(lSeed, seed)
        GLES30.glDrawArraysInstanced(GLES30.GL_TRIANGLE_STRIP, 0, 4, count)
    }

    /** All live bursts from [ring], drawn with the theme style [s]. Coordinates converted to target pixels. */
    fun bursts(
        ring: BurstRing, s: ParticleStyle, now: Double, qualityScale: Float,
        renderScale: Float, surfaceH: Float, intensity: Float,
        heroX: Float, heroY: Float, heroHx: Float, heroHy: Float,
    ) {
        if (!active) return
        var styled = false
        for (i in 0 until ring.size) {
            val age = (now - ring.start[i]).toFloat()
            if (age < 0f || age > MAX_AGE) continue
            val str = ring.strength[i]
            // Counts scale with strength (the UI posts very weak ticks); tiny bursts may vanish entirely.
            val fixed = ring.count[i]
            val count = if (fixed > 0) max(2, (fixed * qualityScale).toInt())
            else (s.burstCount * KIND_SCALE[ring.kind[i]] * qualityScale * str.coerceAtMost(2f)).toInt().coerceAtMost(8000)
            if (count < 2) continue
            if (!styled) {
                style(s, intensity)
                GLES30.glUniform1i(lKind, s.burstKind.ordinal)
                GLES30.glUniform1i(lBurstMode, 1)
                styled = true
            }
            GLES30.glUniform1f(lSeed, ring.seed[i])
            GLES30.glUniform1f(lBurstSpeed, ring.speed[i])
            if (ring.fromHero[i]) {
                GLES30.glUniform4f(lOrigin, heroX, heroY, age, str)
                GLES30.glUniform4f(lSpawn, heroHx, heroHy, 1f, 0f)
            } else {
                GLES30.glUniform4f(lOrigin, ring.x[i] * renderScale, (surfaceH - ring.y[i]) * renderScale, age, str)
                GLES30.glUniform4f(lSpawn, 0f, 0f, 0f, 0f)
            }
            GLES30.glDrawArraysInstanced(GLES30.GL_TRIANGLE_STRIP, 0, 4, count)
        }
    }

    fun end() {
        if (!active) return
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glBindVertexArray(0)
        active = false
    }

    companion object {
        private const val VS = "shaders/engine/particles.vert"
        private const val FS = "shaders/engine/particles.frag"
        private const val MAX_AGE = 4.5f
        private const val TEXT_FADE = 0.7f

        /** Particle counts per ambient quality tier (LOW = 1/8). */
        val QUALITY_SCALE = floatArrayOf(0.125f, 0.3f, 0.6f, 1f)

        /** Share of ParticleStyle.burstCount per BurstKind ordinal. */
        private val KIND_SCALE = FloatArray(BurstKind.entries.size) { i ->
            when (BurstKind.entries[i]) {
                BurstKind.TAP -> 0.12f
                BurstKind.LAP -> 0.35f
                BurstKind.START -> 0.3f
                BurstKind.STOP -> 0.2f
                BurstKind.RESET -> 0.3f
                BurstKind.TIMER_SET -> 0.25f
                BurstKind.TIMER_COMPLETE -> 1f
                BurstKind.MILESTONE -> 0.5f
                BurstKind.ALARM_SET -> 0.4f
                BurstKind.ALARM_DISMISS -> 0.8f
                BurstKind.THEME_CHANGE -> 0.7f
                BurstKind.MODE_CHANGE -> 0.15f
            }
        }

        private fun comp(a: FloatArray, i: Int): Float = if (i < a.size) a[i] else 1f
    }
}
