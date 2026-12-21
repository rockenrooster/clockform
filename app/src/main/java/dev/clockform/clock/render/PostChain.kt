package dev.clockform.clock.render

import android.opengl.GLES30
import dev.clockform.clock.core.PostFx
import kotlin.math.max

/** PostFx values for this frame (lerped between themes during a cross-fade). */
internal class PostParams {
    var exposure = 1f
    var bloomStrength = 0.6f
    var bloomThreshold = 1f
    var bloomRadius = 0.7f
    var vignette = 0.35f
    var grain = 0.04f
    var chromaticAberration = 0f
    var saturation = 1f
    val shadowTint = FloatArray(3)

    fun lerp(a: PostFx, b: PostFx, t: Float) {
        exposure = Ease.lerp(a.exposure, b.exposure, t)
        bloomStrength = Ease.lerp(a.bloomStrength, b.bloomStrength, t)
        bloomThreshold = Ease.lerp(a.bloomThreshold, b.bloomThreshold, t)
        bloomRadius = Ease.lerp(a.bloomRadius, b.bloomRadius, t)
        vignette = Ease.lerp(a.vignette, b.vignette, t)
        grain = Ease.lerp(a.grain, b.grain, t)
        chromaticAberration = Ease.lerp(a.chromaticAberration, b.chromaticAberration, t)
        saturation = Ease.lerp(a.saturation, b.saturation, t)
        for (i in 0 until 3) shadowTint[i] = Ease.lerp(comp(a.shadowTint, i), comp(b.shadowTint, i), t)
    }

    private fun comp(a: FloatArray, i: Int): Float = if (i < a.size) a[i] else 0f
}

/**
 * Bloom (soft-knee prefilter at half resolution, dual-filter down chain, tent up chain accumulated in place) and the
 * final composite to the default framebuffer. GL thread only.
 */
internal class PostChain {
    private val mips = Array(MAX_MIPS) { RenderTarget() }
    private var mipCount = 0
    private var srcW = 0
    private var srcH = 0
    private var format = 0

    private var vao = 0
    private var pPre = 0
    private var pDown = 0
    private var pUp = 0
    private var pComp = 0
    private val preLoc = IntArray(SCENE_UNIFORMS.size + 3)
    private val compLoc = IntArray(SCENE_UNIFORMS.size + 14)
    private var downTexel = -1
    private var upTexel = -1
    private var upWeight = -1

    fun init(lib: ShaderLibrary) {
        vao = GlUtil.genVertexArray()
        pPre = lib.fullscreenProgram("shaders/engine/bloom_prefilter.frag")
        pDown = lib.fullscreenProgram("shaders/engine/bloom_down.frag")
        pUp = lib.fullscreenProgram("shaders/engine/bloom_up.frag")
        pComp = lib.fullscreenProgram("shaders/engine/composite.frag")
        if (pPre != 0) {
            sceneLocations(pPre, preLoc)
            val n = SCENE_UNIFORMS.size
            preLoc[n] = GLES30.glGetUniformLocation(pPre, "uTexel")
            preLoc[n + 1] = GLES30.glGetUniformLocation(pPre, "uThreshold")
            preLoc[n + 2] = GLES30.glGetUniformLocation(pPre, "uKnee")
        }
        if (pDown != 0) {
            downTexel = GLES30.glGetUniformLocation(pDown, "uTexel")
            GLES30.glUseProgram(pDown)
            GLES30.glUniform1i(GLES30.glGetUniformLocation(pDown, "uSrc"), 0)
        }
        if (pUp != 0) {
            upTexel = GLES30.glGetUniformLocation(pUp, "uTexel")
            upWeight = GLES30.glGetUniformLocation(pUp, "uWeight")
            GLES30.glUseProgram(pUp)
            GLES30.glUniform1i(GLES30.glGetUniformLocation(pUp, "uSrc"), 0)
        }
        if (pComp != 0) {
            sceneLocations(pComp, compLoc)
            val n = SCENE_UNIFORMS.size
            for (i in COMP_UNIFORMS.indices) compLoc[n + i] = GLES30.glGetUniformLocation(pComp, COMP_UNIFORMS[i])
            GLES30.glUniform1i(GLES30.glGetUniformLocation(pComp, "uBloom"), UNIT_BLOOM)
        }
    }

    private fun sceneLocations(p: Int, loc: IntArray) {
        for (i in SCENE_UNIFORMS.indices) loc[i] = GLES30.glGetUniformLocation(p, SCENE_UNIFORMS[i])
        GLES30.glUseProgram(p)
        GLES30.glUniform1i(loc[S_SCENE_A], 0)
        GLES30.glUniform1i(loc[S_SCENE_B], 1)
        GLES30.glUniform1i(loc[S_PARTICLES], 2)
        GLES30.glUniform1i(loc[S_NOISE], 3)
        GLES30.glUniform1i(loc[S_GLINT], UNIT_GLINT)
    }

    fun forget() {
        for (m in mips) m.forget()
        mipCount = 0
        srcW = 0
        srcH = 0
        vao = 0
        pPre = 0; pDown = 0; pUp = 0; pComp = 0
    }

    /** Allocates the mip chain for a [w]x[h] scene with [count] bloom levels. */
    fun resize(w: Int, h: Int, count: Int, internalFormat: Int) {
        var n = 0
        var mw = w
        var mh = h
        while (n < count.coerceIn(1, MAX_MIPS)) {
            mw = max(1, mw / 2)
            mh = max(1, mh / 2)
            if (n > 0 && (mw < 2 || mh < 2)) break
            mips[n].ensure(mw, mh, internalFormat)
            n++
        }
        for (i in n until MAX_MIPS) mips[i].release()
        mipCount = n
        srcW = w
        srcH = h
        format = internalFormat
    }

    fun release() {
        for (m in mips) m.release()
        mipCount = 0
    }

    private var glintR = 0f
    private var glintG = 0f
    private var glintB = 0f
    private var glintMul = 0f
    private var expA = 1f
    private var expB = 1f
    private var expP = 1f

    private fun setScene(loc: IntArray, fade: Float, fadeCx: Float, fadeCy: Float, aspect: Float, glowR: Float, glowG: Float, glowB: Float) {
        GLES30.glUniform3f(loc[S_GLINT_COLOR], glintR, glintG, glintB)
        GLES30.glUniform1f(loc[S_GLINT_MUL], glintMul)
        GLES30.glUniform1f(loc[S_EXP_A], expA)
        GLES30.glUniform1f(loc[S_EXP_B], expB)
        GLES30.glUniform1f(loc[S_EXP_P], expP)
        GLES30.glUniform1f(loc[S_FADE], fade)
        GLES30.glUniform2f(loc[S_FADE_CENTER], fadeCx, fadeCy)
        GLES30.glUniform1f(loc[S_ASPECT], aspect)
        GLES30.glUniform3f(loc[S_FADE_GLOW], glowR, glowG, glowB)
    }

    private fun drawFullscreen() {
        GLES30.glBindVertexArray(vao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
    }

    private fun bindTex(unit: Int, tex: Int) {
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + unit)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex)
    }

    /**
     * Runs bloom and composites to the default framebuffer ([outW]x[outH]). [fade] < 0 means no cross-fade;
     * [fadeCx]/[fadeCy] are uv. [veil] is the smoothed uVeil. [glint] is the front theme's glint target (R8).
     */
    fun render(
        sceneA: Int, sceneB: Int, particles: Int, noise: Int, glint: Int, glintColor: FloatArray, glintMultiply: Float,
        exposureA: Float, exposureB: Float,
        fade: Float, fadeCx: Float, fadeCy: Float, glowR: Float, glowG: Float, glowB: Float,
        p: PostParams, veil: Float, ldr: Boolean, frame: Int, outW: Int, outH: Int,
    ) {
        GLES30.glDisable(GLES30.GL_BLEND)
        val aspect = srcW.toFloat() / max(1, srcH)
        bindTex(0, sceneA)
        bindTex(1, sceneB)
        bindTex(2, particles)
        bindTex(3, noise)
        bindTex(UNIT_GLINT, glint)
        glintR = glintColor[0]
        glintG = glintColor[1]
        glintB = glintColor[2]
        glintMul = glintMultiply
        // Each theme's exposure is applied to its own scene before the cross-fade mix (a light-to-dark wipe never
        // over- or under-exposes the half still showing the other world); particles and glint use the blend.
        expA = exposureA
        expB = exposureB
        expP = p.exposure

        // Bloom radius: weight of each smaller mip in the accumulated chain.
        val w = Ease.lerp(0.45f, 0.95f, p.bloomRadius.coerceIn(0f, 1f))
        var wsum = 0f
        var wi = 1f
        for (i in 0 until mipCount) { wsum += wi; wi *= w }
        val defocus = Ease.smoothstep(0f, 1f, veil)
        val bloomOk = mipCount > 0 && pPre != 0 && pDown != 0 && pUp != 0

        if (bloomOk) {
            // The veil lowers the threshold toward 0, so the chain becomes a full-scene blur for the defocus.
            val v1 = 1f - veil
            // Scenes arrive already exposed, so the threshold is scaled to keep each theme's tuning.
            val threshold = max(0f, p.bloomThreshold) * p.exposure * (if (ldr) 0.8f else 1f) * v1 * v1
            mips[0].bind(discard = true)
            GLES30.glUseProgram(pPre)
            setScene(preLoc, fade, fadeCx, fadeCy, aspect, glowR, glowG, glowB)
            val n = SCENE_UNIFORMS.size
            GLES30.glUniform2f(preLoc[n], 1f / max(1, srcW), 1f / max(1, srcH))
            GLES30.glUniform1f(preLoc[n + 1], threshold)
            GLES30.glUniform1f(preLoc[n + 2], threshold * 0.5f + 1e-3f)
            drawFullscreen()

            GLES30.glUseProgram(pDown)
            for (i in 1 until mipCount) {
                mips[i].bind(discard = true)
                bindTex(0, mips[i - 1].tex)
                GLES30.glUniform2f(downTexel, 1f / mips[i - 1].width, 1f / mips[i - 1].height)
                drawFullscreen()
            }

            GLES30.glUseProgram(pUp)
            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glBlendEquation(GLES30.GL_FUNC_ADD)
            GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE)
            GLES30.glUniform1f(upWeight, w)
            for (i in mipCount - 2 downTo 0) {
                mips[i].bind(discard = false)
                bindTex(0, mips[i + 1].tex)
                GLES30.glUniform2f(upTexel, 1f / mips[i + 1].width, 1f / mips[i + 1].height)
                drawFullscreen()
            }
            GLES30.glDisable(GLES30.GL_BLEND)
            bindTex(0, sceneA)
        }

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(0, 0, outW, outH)
        if (pComp == 0) {
            GLES30.glClearColor(0f, 0f, 0f, 1f)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            return
        }
        bindTex(UNIT_BLOOM, if (bloomOk) mips[0].tex else noise)
        GLES30.glUseProgram(pComp)
        setScene(compLoc, fade, fadeCx, fadeCy, aspect, glowR, glowG, glowB)
        val n = SCENE_UNIFORMS.size
        GLES30.glUniform1f(compLoc[n + C_BLOOM_NORM], if (bloomOk) 1f / wsum else 0f)
        GLES30.glUniform1f(compLoc[n + C_BLOOM_STRENGTH], if (bloomOk) p.bloomStrength else 0f)
        GLES30.glUniform1f(compLoc[n + C_EXPOSURE], 1f)
        GLES30.glUniform1f(compLoc[n + C_CA], p.chromaticAberration.coerceIn(0f, 1f))
        GLES30.glUniform1f(compLoc[n + C_VIGNETTE], p.vignette)
        GLES30.glUniform1f(compLoc[n + C_GRAIN], p.grain)
        GLES30.glUniform1f(compLoc[n + C_SATURATION], p.saturation)
        GLES30.glUniform3f(compLoc[n + C_SHADOW_TINT], p.shadowTint[0], p.shadowTint[1], p.shadowTint[2])
        GLES30.glUniform1f(compLoc[n + C_VEIL], veil)
        GLES30.glUniform1f(compLoc[n + C_DEFOCUS], if (bloomOk) defocus else 0f)
        GLES30.glUniform1f(compLoc[n + C_FRAME], (frame and 1023).toFloat())
        GLES30.glUniform2f(compLoc[n + C_OUT_RES], outW.toFloat(), outH.toFloat())
        drawFullscreen()
        GLES30.glBindVertexArray(0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
    }

    companion object {
        const val MAX_MIPS = 7
        private const val UNIT_BLOOM = 4

        private val SCENE_UNIFORMS = arrayOf("uSceneA", "uSceneB", "uParticles", "uNoise", "uFade", "uFadeCenter", "uAspect", "uFadeGlow", "uGlint", "uGlintColor", "uGlintMul", "uExpA", "uExpB", "uExpP")
        private const val S_SCENE_A = 0
        private const val S_SCENE_B = 1
        private const val S_PARTICLES = 2
        private const val S_NOISE = 3
        private const val S_FADE = 4
        private const val S_FADE_CENTER = 5
        private const val S_ASPECT = 6
        private const val S_FADE_GLOW = 7
        private const val S_GLINT = 8
        private const val S_GLINT_COLOR = 9
        private const val S_GLINT_MUL = 10
        private const val S_EXP_A = 11
        private const val S_EXP_B = 12
        private const val S_EXP_P = 13
        private const val UNIT_GLINT = 5

        private val COMP_UNIFORMS = arrayOf(
            "uBloomNorm", "uBloomStrength", "uExposure", "uCA", "uVignette", "uGrain", "uSaturation", "uShadowTint",
            "uVeil", "uDefocus", "uFrame", "uOutRes",
        )
        private const val C_BLOOM_NORM = 0
        private const val C_BLOOM_STRENGTH = 1
        private const val C_EXPOSURE = 2
        private const val C_CA = 3
        private const val C_VIGNETTE = 4
        private const val C_GRAIN = 5
        private const val C_SATURATION = 6
        private const val C_SHADOW_TINT = 7
        private const val C_VEIL = 8
        private const val C_DEFOCUS = 9
        private const val C_FRAME = 10
        private const val C_OUT_RES = 11

        /** Bloom levels per quality tier. */
        val MIPS_FOR_QUALITY = intArrayOf(4, 5, 6, 7)
    }
}
