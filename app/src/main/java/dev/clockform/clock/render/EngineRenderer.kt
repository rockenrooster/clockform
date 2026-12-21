package dev.clockform.clock.render

import android.content.Context
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.os.PowerManager
import dev.clockform.clock.core.SceneBus
import dev.clockform.clock.core.ThemeId
import dev.clockform.clock.core.ThemeSpec
import dev.clockform.clock.theme.Themes
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** 0 = dark world, 1 = light (daylight) world, judged by the theme's UI ink: dark ink means a bright scene. */
internal fun lightnessOf(spec: ThemeSpec): Float {
    val ink = spec.ui.ink
    val r = ((ink shr 16) and 0xFF).toFloat() / 255f
    val g = ((ink shr 8) and 0xFF).toFloat() / 255f
    val b = (ink and 0xFF).toFloat() / 255f
    val l = 0.2126f * r + 0.7152f * g + 0.0722f * b
    return 1f - Ease.smoothstep(0.35f, 0.6f, l)
}

/** ARGB colour -> linear RGB into [out]. */
internal fun argbToLinear(argb: Long, out: FloatArray) {
    out[0] = srgbToLinear(((argb shr 16) and 0xFF).toFloat() / 255f)
    out[1] = srgbToLinear(((argb shr 8) and 0xFF).toFloat() / 255f)
    out[2] = srgbToLinear((argb and 0xFF).toFloat() / 255f)
}

private fun srgbToLinear(c: Float): Float =
    if (c <= 0.04045f) c / 12.92f else Math.pow(((c + 0.055f) / 1.055f).toDouble(), 2.4).toFloat()

/** One theme's world on screen: its program, font atlas, numerals and render targets (scene ping-pong for uPrev). */
internal class ThemeSlot(val id: ThemeId, val fallbackOnly: Boolean) {
    val spec: ThemeSpec = Themes.spec(id)
    /** 0 dark world .. 1 daylight world. */
    val light = lightnessOf(spec)
    /** Themed loading-scene palette (linear): base, accent, numeral ink. */
    val loadBase = FloatArray(3)
    val loadAccent = FloatArray(3)
    val loadInk = FloatArray(3)

    init {
        argbToLinear(spec.ui.accent, loadAccent)
        argbToLinear(spec.ui.ink, loadInk)
        // Dark worlds: a near-black tinted by the accent (warm black for embers, deep blue for space ...).
        // Light worlds: a marble daylight white with a breath of the accent.
        for (i in 0 until 3) {
            val dark = 0.010f + loadAccent[i] * 0.045f
            val day = 0.80f + loadAccent[i] * 0.06f
            loadBase[i] = Ease.lerp(dark, day, light)
        }
    }
    var program: ProgramEntry? = null
    var atlas: AtlasEntry? = null
    val hero = HeroText()
    val text = RenderTarget()
    private val sceneA = RenderTarget()
    private val sceneB = RenderTarget()
    var flip = false

    /** This frame's theme output. */
    val scene: RenderTarget get() = if (flip) sceneB else sceneA
    /** Last frame's theme output (uPrev). */
    val prev: RenderTarget get() = if (flip) sceneA else sceneB

    fun ensureTargets(w: Int, h: Int, hdr: Int) {
        text.ensure(w, h, GLES30.GL_RGBA8, GLES30.GL_R8)
        sceneA.ensure(w, h, hdr)
        sceneB.ensure(w, h, hdr)
    }

    fun entry(fallback: ProgramEntry?): ProgramEntry? {
        val p = program
        return if (p != null && p.ready) p else fallback
    }

    fun readyToShow(): Boolean = (fallbackOnly || program?.settled == true) && (atlas?.settled ?: true)

    fun release() {
        text.release(); sceneA.release(); sceneB.release()
    }

    fun forget() {
        text.forget(); sceneA.forget(); sceneB.forget()
    }
}

/**
 * The frame: SceneBus -> uniforms, text layer, theme pass(es), particles, bloom, composite. Handles theme and
 * quality changes (compile in the background of the frame loop, then a light-wipe cross-fade), adaptive render
 * scale, thermal throttling and context loss. Zero allocations per frame in steady state.
 */
internal class EngineRenderer(context: Context) : GLSurfaceView.Renderer {
    /** PowerManager thermal status (written by the view on the main thread). */
    @Volatile var thermalStatus = PowerManager.THERMAL_STATUS_NONE
    /** The intended frame interval (written by the pacer). */
    @Volatile var budgetNs = 16_666_667L

    private val density = context.resources.displayMetrics.density
    private val lib = ShaderLibrary(context)
    private val atlases = AtlasCache()
    private val bursts = BurstRing()
    private val inputs = SceneInputs(bursts)
    private val textLayer = TextLayer()
    private val particles = Particles()
    private val particleTarget = RenderTarget()
    private val post = PostChain()
    private val postParams = PostParams()
    private val adaptive = AdaptiveScale()

    private var fallback: ProgramEntry? = null
    private var fbBase = -1
    private var fbAccent = -1
    private var fbInk = -1
    private var fbLight = -1
    private var noiseTex = 0
    private var emptyVao = 0
    private var hdrFormat = GLES30.GL_RGBA8
    private var surfaceW = 1
    private var surfaceH = 1
    private var targetW = 0
    private var targetH = 0
    private var rs = 1f
    private var mipQuality = -1
    private var quality = 2

    private var current: ThemeSlot? = null
    private var incoming: ThemeSlot? = null
    private var fadeStart = -1.0
    private var qualityEntry: ProgramEntry? = null
    private var prewarmAt = 0.0

    private var lastFrameNs = 0L
    private var frame = 0
    private var fpsEma = 0f
    private var intervalEmaMs = 0f
    private var cpuEma = 0f
    private val glintColor = FloatArray(3)

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        // A new EGL context (first start or context loss): every GL object is gone; rebuild everything.
        val ext = GLES30.glGetString(GLES30.GL_EXTENSIONS) ?: ""
        lib.onContextCreated(ext)
        hdrFormat = GlUtil.pickHdrFormat(ext)
        noiseTex = GlUtil.createNoiseTexture()
        emptyVao = GlUtil.genVertexArray()
        fallback = lib.fallbackEntry()
        fallback?.let { fb ->
            fbBase = GLES30.glGetUniformLocation(fb.program, "uBase")
            fbAccent = GLES30.glGetUniformLocation(fb.program, "uAccent")
            fbInk = GLES30.glGetUniformLocation(fb.program, "uInk")
            fbLight = GLES30.glGetUniformLocation(fb.program, "uLight")
        }
        textLayer.forget(); textLayer.init(lib)
        particles.forget(); particles.init(lib)
        post.forget(); post.init(lib)
        particleTarget.forget()
        atlases.onContextCreated()
        current?.forget()
        incoming?.forget()
        current = null
        incoming = null
        fadeStart = -1.0
        qualityEntry = null
        targetW = 0
        targetH = 0
        mipQuality = -1
        lastFrameNs = 0L
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        surfaceW = max(1, width)
        surfaceH = max(1, height)
        targetW = 0
        targetH = 0
    }

    override fun onDrawFrame(gl: GL10?) {
        val t0 = System.nanoTime()
        val intervalNs = if (lastFrameNs == 0L) budgetNs else t0 - lastFrameNs
        lastFrameNs = t0
        val dt = (intervalNs / 1e9f).coerceIn(0f, 0.1f)
        if (intervalNs in 1_000_000L..250_000_000L) {
            // Average the interval, not its reciprocal: a mean of 1/interval overstates the rate when frames jitter.
            val ms = intervalNs / 1e6f
            intervalEmaMs = if (intervalEmaMs == 0f) ms else intervalEmaMs + (ms - intervalEmaMs) * 0.05f
            fpsEma = 1000f / intervalEmaMs
        }

        val ref = current
        inputs.update(dt, ref?.hero?.heroScreenX ?: (surfaceW * 0.5f), ref?.hero?.heroScreenY ?: (surfaceH * 0.42f))
        // The theme on (or coming on) screen builds first; pre-warm work only uses what is left.
        lib.pump(incoming?.program ?: qualityEntry ?: current?.program)
        atlases.pump()
        quality = effectiveQuality()
        manageThemes()
        adaptive.update(intervalNs, budgetNs, dt, SceneBus.adaptiveResolution, fadeStart >= 0.0 || frame < 30)
        ensureTargets()

        val cur = current
        if (cur == null || targetW == 0) {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            GLES30.glViewport(0, 0, surfaceW, surfaceH)
            GLES30.glClearColor(0f, 0f, 0f, 1f)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            return
        }
        val inc = if (fadeStart >= 0.0) incoming else null
        val fadeT = if (inc != null) ((inputs.time - fadeStart) / FADE_SECONDS).toFloat().coerceIn(0f, 1f) else -1f

        // Glyph puffs and rollover bursts come from the theme in front.
        val front = if (inc != null && fadeT > 0.5f) inc else cur
        renderSlot(cur, front === cur)
        if (inc != null) renderSlot(inc, front === inc)
        renderParticles(cur, inc, fadeT)

        // ---- post ----
        val glowSpec = inc?.spec ?: cur.spec
        val ca = glowSpec.particles.colorA
        val gr = if (ca.isNotEmpty()) ca[0] else 1f
        val gg = if (ca.size > 1) ca[1] else 1f
        val gb = if (ca.size > 2) ca[2] else 1f
        val gm = max(1e-3f, max(gr, max(gg, gb)))
        if (inc != null) postParams.lerp(cur.spec.post, inc.spec.post, Ease.smoothstep(0f, 1f, fadeT))
        else postParams.lerp(cur.spec.post, cur.spec.post, 0f)
        val fadeHero = inc?.hero ?: cur.hero
        // Glint light inside the numerals: white-hot, tinted by the front theme's particle colour. Dark worlds get an
        // HDR flare; light (daylight) worlds a subtle specular that never washes the numerals out.
        val tint = front.spec.particles.colorA
        val tm = max(1e-3f, max(comp(tint, 0), max(comp(tint, 1), comp(tint, 2))))
        val light = if (inc != null) Ease.lerp(cur.light, inc.light, Ease.smoothstep(0f, 1f, fadeT)) else cur.light
        val gain = Ease.lerp(GLINT_GAIN, GLINT_GAIN_LIGHT, light)
        for (i in 0 until 3) glintColor[i] = gain * Ease.lerp(1f, comp(tint, i) / tm, 0.45f)
        post.render(
            cur.scene.tex, inc?.scene?.tex ?: cur.scene.tex, particleTarget.tex, noiseTex, front.text.tex2, glintColor,
            GLINT_MUL_LIGHT * light, cur.spec.post.exposure, (inc ?: cur).spec.post.exposure,
            fadeT, fadeHero.heroX / targetW, fadeHero.heroY / targetH, gr / gm * 1.2f, gg / gm * 1.2f, gb / gm * 1.2f,
            postParams, inputs.veil, hdrFormat == GLES30.GL_RGBA8, frame, surfaceW, surfaceH,
        )

        // Tell the UI where the settled hero is (its timer dial centres on it); written only on change.
        val shown = if (inc != null && fadeT > 0.5f) inc.hero else cur.hero
        if (!shown.settledX.isNaN()) {
            if (SceneBus.heroCenterXPx != shown.settledX) SceneBus.heroCenterXPx = shown.settledX
            if (SceneBus.heroCenterYPx != shown.settledY) SceneBus.heroCenterYPx = shown.settledY
        }

        cur.flip = !cur.flip
        if (inc != null) inc.flip = !inc.flip
        frame++

        val cpu = (System.nanoTime() - t0) / 1e6f
        cpuEma = if (cpuEma == 0f) cpu else cpuEma + (cpu - cpuEma) * 0.05f
        RenderStats.fps = fpsEma
        RenderStats.frameMs = cpuEma
        RenderStats.renderScale = rs
        // Debug builds: a stats line every ~5 s for profiling (adb logcat -s ClockForm/GL).
        if (dev.clockform.clock.BuildConfig.DEBUG && frame % 600 == 0) {
            android.util.Log.i(GlUtil.TAG, "stats fps=%.1f cpuMs=%.2f scale=%.2f q=%d".format(fpsEma, cpuEma, rs, effectiveQuality()))
        }
    }

    private fun effectiveQuality(): Int {
        var q = SceneBus.quality.ordinal
        val th = thermalStatus
        if (th >= PowerManager.THERMAL_STATUS_CRITICAL) q = 0
        else if (th >= PowerManager.THERMAL_STATUS_SEVERE) q = max(0, q - 1)
        return q.coerceIn(0, 3)
    }

    private fun newSlot(id: ThemeId): ThemeSlot {
        val s = ThemeSlot(id, false)
        s.program = lib.request(id, quality)
        s.atlas = atlases.request(s.spec.font)
        return s
    }

    /** Theme / quality state machine. Allocates only when something changes. */
    private fun manageThemes() {
        val desired = SceneBus.theme
        var cur = current
        if (cur == null) {
            // Start on the built-in scene and cross-fade into the theme as soon as it is built.
            cur = ThemeSlot(desired, true)
            cur.atlas = atlases.request(cur.spec.font)
            current = cur
        }
        val inc = incoming
        if (fadeStart >= 0.0) {
            if (inc == null) {
                fadeStart = -1.0
            } else if (inputs.time - fadeStart >= FADE_SECONDS) {
                cur.release()
                current = inc
                incoming = null
                fadeStart = -1.0
                qualityEntry = null
            }
            return
        }
        if (inc == null) {
            if (cur.fallbackOnly || cur.id != desired) {
                incoming = newSlot(desired)
            } else {
                prewarm(cur)
                val e = cur.program
                if (e != null && e.quality != quality) {
                    var q = qualityEntry
                    if (q == null || q.quality != quality) {
                        q = lib.request(cur.id, quality)
                        qualityEntry = q
                    }
                    if (q.settled) {
                        // Swap without a cross-fade (if it failed, the slot shows the built-in scene, logged).
                        cur.program = q
                        qualityEntry = null
                    }
                }
            }
            return
        }
        if (inc.id != desired) {
            inc.release()
            incoming = if (!cur.fallbackOnly && cur.id == desired) null else newSlot(desired)
            return
        }
        val p = inc.program
        if (p != null && p.quality != quality) inc.program = lib.request(inc.id, quality)
        if (inc.readyToShow() && targetW > 0) {
            inc.ensureTargets(targetW, targetH, hdrFormat)
            fadeStart = inputs.time
        }
    }

    /**
     * While idle, builds the other themes' programs and font atlases in the background so a later theme change
     * starts its cross-fade at once. Only where the driver compiles in parallel (elsewhere it could hitch a frame).
     */
    private fun prewarm(cur: ThemeSlot) {
        if (!lib.parallelCompile || inputs.time < prewarmAt) return
        prewarmAt = inputs.time + 2.0
        if (cur.program?.settled != true || qualityEntry != null) return
        val all = ThemeId.entries
        for (i in 0 until all.size) {
            val t = all[i]
            if (lib.isRequested(t, quality)) continue
            lib.request(t, quality, background = true)
            atlases.request(Themes.spec(t).font, background = true)
            return
        }
    }

    private fun ensureTargets() {
        val short = min(surfaceW, surfaceH).toFloat()
        val base = min(1f, SHORT_SIDE[quality] / short)
        var scale = (base * adaptive.factor).coerceIn(0.35f, 1f)
        scale = (scale * 20f).roundToInt() / 20f
        val tw = max(2, (surfaceW * scale).roundToInt())
        val r = tw.toFloat() / surfaceW
        val th = max(2, (surfaceH * r).roundToInt())
        if (tw != targetW || th != targetH || mipQuality != quality) {
            targetW = tw
            targetH = th
            rs = r
            mipQuality = quality
            post.resize(tw, th, PostChain.MIPS_FOR_QUALITY[quality], hdrFormat)
        }
        particleTarget.ensure(targetW, targetH, hdrFormat)
        current?.ensureTargets(targetW, targetH, hdrFormat)
        if (fadeStart >= 0.0) incoming?.ensureTargets(targetW, targetH, hdrFormat)
    }

    private fun textSpread(): Float = max(4f, 0.032f * min(targetW, targetH))

    private fun renderSlot(slot: ThemeSlot, fx: Boolean) {
        val ad = slot.atlas
        val data = if (ad != null && ad.ready) ad.data else null
        val time = inputs.time.toFloat()
        val spread = textSpread()
        slot.hero.frame(
            inputs, slot.spec, data, textLayer, surfaceW.toFloat(), surfaceH.toFloat(), rs, inputs.dt, time,
            if (fx) bursts else null,
        )
        textLayer.draw(slot.text, if (data != null && ad != null) ad.tex else 0, data?.width ?: 1, data?.height ?: 1, spread, time)

        val e = slot.entry(fallback)
        val dst = slot.scene
        dst.bind(discard = true)
        if (e == null) {
            GLES30.glClearColor(0f, 0f, 0f, 1f)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            return
        }
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glUseProgram(e.program)
        val l = e.loc
        val h = surfaceH.toFloat()
        GLES30.glUniform2f(l[U.RES], targetW.toFloat(), targetH.toFloat())
        if (e === fallback) {
            // The themed loading scene: tinted from this slot's (pending) theme.
            GLES30.glUniform3f(fbBase, slot.loadBase[0], slot.loadBase[1], slot.loadBase[2])
            GLES30.glUniform3f(fbAccent, slot.loadAccent[0], slot.loadAccent[1], slot.loadAccent[2])
            GLES30.glUniform3f(fbInk, slot.loadInk[0], slot.loadInk[1], slot.loadInk[2])
            GLES30.glUniform1f(fbLight, slot.light)
        }
        GLES30.glUniform1f(l[U.TIME], time)
        GLES30.glUniform1f(l[U.DT], inputs.dt)
        GLES30.glUniform4fv(l[U.CLOCK], 1, inputs.clock, 0)
        GLES30.glUniform4fv(l[U.DAY], 1, inputs.day, 0)
        GLES30.glUniform4fv(l[U.MODE_W], 1, inputs.modeW, 0)
        GLES30.glUniform1f(l[U.MODE_POS], inputs.modePos)
        GLES30.glUniform4fv(l[U.TIMER], 1, inputs.timer, 0)
        GLES30.glUniform4fv(l[U.STOPWATCH], 1, inputs.stopwatch, 0)
        GLES30.glUniform4fv(l[U.ALARM], 1, inputs.alarm, 0)
        GLES30.glUniform4f(l[U.TOUCH], inputs.touchX * rs, (h - inputs.touchY) * rs, inputs.touchPressed, inputs.touchAge)
        GLES30.glUniform4f(l[U.BURST], inputs.burstX * rs, (h - inputs.burstY) * rs, inputs.burstAge, inputs.burstStrength)
        GLES30.glUniform1f(l[U.BURST_KIND], inputs.burstKind)
        GLES30.glUniform1f(l[U.ENERGY], inputs.energy)
        GLES30.glUniform1f(l[U.VEIL], inputs.veil)
        GLES30.glUniform1f(l[U.MOTION], inputs.motion)
        GLES30.glUniform1f(l[U.QUALITY], (if (e.theme != null) e.quality else quality).toFloat())
        GLES30.glUniform4f(l[U.HERO], slot.hero.heroX, slot.hero.heroY, slot.hero.heroHx, slot.hero.heroHy)
        GLES30.glUniform1f(l[U.TEXT_SPREAD], spread)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + U.UNIT_TEXT)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, slot.text.tex)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + U.UNIT_NOISE)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, noiseTex)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + U.UNIT_PREV)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, slot.prev.tex)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindVertexArray(emptyVao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
        GLES30.glBindVertexArray(0)
    }

    private fun renderParticles(cur: ThemeSlot, inc: ThemeSlot?, fadeT: Float) {
        val h = surfaceH.toFloat()
        val front = if (inc != null && fadeT > 0.5f) inc else cur
        particles.begin(
            particleTarget, front.text.tex, inputs.particleTime.toFloat(), density * rs,
            inputs.touchX * rs, (h - inputs.touchY) * rs, inputs.touchPressed, inputs.motion, inputs.energy,
        )
        val qs = Particles.QUALITY_SCALE[quality]
        val dim = 1f - 0.5f * inputs.veil
        if (inc != null) {
            particles.ambient(cur.spec.particles, (1f - fadeT) * dim, qs, cur.id.ordinal * 1.37f + 0.5f)
            particles.ambient(inc.spec.particles, fadeT * dim, qs, inc.id.ordinal * 1.37f + 0.5f)
        } else {
            particles.ambient(cur.spec.particles, dim, qs, cur.id.ordinal * 1.37f + 0.5f)
        }
        val hero = front.hero
        particles.bursts(
            bursts, front.spec.particles, inputs.particleTime, qs, rs, h, dim,
            hero.heroX, hero.heroY, hero.heroHx, hero.heroHy,
        )
        particles.end()
    }

    companion object {
        private const val FADE_SECONDS = 1.5
        /** HDR intensity of the engine glint (sweeps, rollover flash, ringing breath) inside the numerals. */
        private const val GLINT_GAIN = 2.2f
        private const val GLINT_GAIN_LIGHT = 0.25f
        private const val GLINT_MUL_LIGHT = 0.35f

        private fun comp(a: FloatArray, i: Int): Float = if (i < a.size) a[i] else 1f
        /** Render-target short side cap per quality tier (before the adaptive factor). */
        private val SHORT_SIDE = floatArrayOf(720f, 900f, 1200f, 1600f)
    }
}
