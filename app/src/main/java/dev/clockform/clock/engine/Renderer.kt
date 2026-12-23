package dev.clockform.clock.engine

import android.content.Context
import android.opengl.GLES30
import android.os.PowerManager
import android.util.Log
import dev.clockform.clock.core.Mode
import dev.clockform.clock.core.Quality
import dev.clockform.clock.core.SceneState
import dev.clockform.clock.core.TimerSnapshot
import dev.clockform.clock.styles.Style
import dev.clockform.clock.styles.Styles
import java.util.Random
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * One scene, one frame at a time, on the render thread: numerals into their field, the world's passes, glow, and the
 * final picture straight to the screen. See docs/ARCHITECTURE.md for the order of passes.
 */
internal class Renderer(private val context: Context, private val state: SceneState, egl: Egl, val tilt: Tilt) {
    private val density = context.resources.displayMetrics.density
    private val sources = Sources(context)
    private val programs = Programs(context, sources)
    private val loader = Loader(context, egl.context)
    val frame = Frame(state)
    private val numerals = Numerals()
    private val labels = Labels(context)
    private val bloom = Bloom(programs)
    private val timer = GpuTimer()
    private val fences = Fences()
    private val pulse = Pulse()
    /** The GPU has stopped drawing: this renderer and its context are of no use any more. */
    var lost = false; private set
    /** It has happened more than once: do without what strains it most. */
    var gentle = false
    /** Starting again has not helped: leave it be. */
    var resigned = false
    private val prefs = context.createDeviceProtectedStorageContext().getSharedPreferences("engine", Context.MODE_PRIVATE)
    private val scale = SceneScale({ prefs.getFloat(it, 0f) }, { k, v -> prefs.edit().putFloat(k, v).apply() })

    private val field = Target("field"); private val fieldOld = Target("outgoing field")
    /** The small figures again, at the screen's own resolution, while the others are painted smaller. */
    private val loupeField = Target("loupe field"); private val loupeOld = Target("loupe outgoing field"); private val loupeInk = Target("loupe")
    private val loupeAt = IntArray(4); private var loupe = false
    private val light = Target("numeral light")
    private val backA = Target("back a"); private val backB = Target("back b")
    private var backFlip = false
    private var backLook: Look? = null
    private val scene = Target("scene"); private val frozen = Target("frozen")
    private val msaa = Multisampled()
    private val ubos = IntArray(6)
    private var vao = 0
    private val noise: Int
    private val fbm: Int
    private val hdr: Int
    private val composite: Program
    private val heroFinal: Program
    private val plain: Program
    /** The numerals' colour and coverage, painted at the adaptive scale; brought to the screen with sharpened edges. */
    private val ink = Target("numerals")

    private var cur: Look? = null
    private var wanted: LookKey? = null
    private val kept = LinkedHashMap<LookKey, Look>()
    private var bootKey: LookKey? = null
    private var change = 1f
    private var changeSeconds = 1.1f
    private var soft = false
    private var reloads = 0
    private var count = 0
    /** One texel that says "nothing here": bound while no figure is leaving (some drivers drop a pass that only clears). */
    private val nothing: Int
    private var fieldLook: Look? = null

    /** The budget for one frame, ns (set by the thread that paces us). */
    var budgetNs = 16_666_667L
    @Volatile var thermal = PowerManager.THERMAL_STATUS_NONE
    private var lastNs = 0L
    private var intervalMs = 0f
    private var logAt = 0.0

    private val inkColor = FloatArray(4); private val accent = FloatArray(4); private val base = FloatArray(4); private val halo = FloatArray(4)
    private var inkOf: dev.clockform.clock.styles.Palette? = null

    init {
        val ext = GLES30.glGetString(GLES30.GL_EXTENSIONS) ?: ""
        val probe = Target("probe")
        hdr = when {
            ext.contains("GL_EXT_color_buffer_float") && probe.ensure(4, 4, Gl.R11G11B10F) -> Gl.R11G11B10F
            probe.ensure(4, 4, Gl.RGBA16F) -> Gl.RGBA16F
            else -> Gl.RGBA8
        }
        probe.release()
        val bytes = ByteArray(256 * 256 * 4)
        Random(0x5EED).nextBytes(bytes)
        val buf = Gl.direct(bytes.size); buf.put(bytes).position(0)
        val far = Gl.direct(16); far.asFloatBuffer().put(floatArrayOf(1f, 0f, 0f, 0.999f))
        nothing = Gl.dataTexture(1, 1, GLES30.GL_RGBA16F, GLES30.GL_RGBA, GLES30.GL_FLOAT, far)
        noise = Gl.dataTexture(256, 256, Gl.RGBA8, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buf, repeat = true)
        for (i in ubos.indices) {
            ubos[i] = Gl.buffer()
            GLES30.glBindBuffer(GLES30.GL_UNIFORM_BUFFER, ubos[i])
            GLES30.glBufferData(GLES30.GL_UNIFORM_BUFFER, Frame.VEC4S * 16, null, GLES30.GL_DYNAMIC_DRAW)
        }
        GLES30.glBindBufferBase(GLES30.GL_UNIFORM_BUFFER, 0, ubos[0])
        vao = Gl.vertexArray()
        GLES30.glBindVertexArray(vao)
        GLES30.glDisable(GLES30.GL_DITHER)
        val cloud = Target("fbm")
        cloud.ensure(512, 512, Gl.RGBA8, mips = true, wrap = true)
        cloud.bind()
        programs.engine("fbm").use()
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
        cloud.mipmap()
        fbm = cloud.takeTextures()[0]

        val fh = programs.fragmentHead(2)
        val fin = programs.include("final")
        val rect = programs.include("rect")
        composite = programs.build("composite", rect, fh + fin + "layout(location = 0) out vec4 o;\nvoid main() { vec2 P = here(); o = vec4(finish(behind(P), P), 1.0); }\n") ?: error("composite")
        heroFinal = programs.build("hero", rect, fh + fin + programs.include("hero")) ?: error("hero")
        plain = programs.build("plain", programs.fullscreen(), fh + programs.include("ink") + fin + "#define REACH 0.234\n" + sources.text("shaders/engine/plain.glsl") + Loader.HERO_MAIN) ?: error("plain")
    }

    /** Draws one frame into the current window. [nanos]: the vsync this frame is for. */
    fun draw(nanos: Long, w: Int, h: Int) {
        val gap = if (lastNs == 0L) budgetNs else nanos - lastNs
        lastNs = nanos
        val dt = (gap / 1e9f).coerceIn(0.0005f, 0.1f)
        if (gap in 1_000_000L..250_000_000L) { val ms = gap / 1e6f; intervalMs = if (intervalMs == 0f) ms else intervalMs + (ms - intervalMs) * 0.06f }

        frame.update(dt, w, h, density, scale.value, if (numerals.centerX == 0f) w * 0.5f else numerals.centerX, if (numerals.centerY == 0f) h * 0.42f else numerals.centerY, tilt)
        if (!Dev.tiltX.isNaN()) frame.put(11, Dev.tiltX, Dev.tiltY, Dev.tiltX, -1f)
        choose(w, h)
        val look = cur ?: return
        colors(look.style)
        numerals.update(frame, look.hero, look.atlas, w, h, density)
        frame.data[Frame.BEAT * 4 + 3] = if (numerals.changing) 1f else 0f
        if (look.style.id != state.shown && !look.boot) state.shown = look.style.id
        if (state.heroX != numerals.centerX) state.heroX = numerals.centerX
        if (state.heroY != numerals.centerY) state.heroY = numerals.centerY
        labels.update(frame, numerals, look.hero, look.style.label, density, w)
        look.sim?.step(frame, w, h, numerals)

        if (!resigned && !pulse.beat()) lost = true
        // The GPU is late when it has not finished the last frame but one by now.
        val late = fences.late()
        val busy = change < 1f
        if (scale.update(late, gap, budgetNs, dt, busy || look.boot || count < 20 || loader.building)) frame.data[3] = scale.value
        world(look, w, h)
        if (busy) change = min(1f, change + dt / changeSeconds)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(0, 0, w, h)
        GLES30.glInvalidateFramebuffer(GLES30.GL_FRAMEBUFFER, 1, BACKBUFFER, 0)
        timed("final")
        picture(look, w, h)
        if (change < 1f && frozen.fbo != 0) wipe() else if (frozen.fbo != 0) frozen.release()
        timer.next()
        fences.add()
        count++
        if (Dev.stats && frame.time > logAt) {
            logAt = frame.time + 2.0
            Log.i(Gl.TAG, "stats ${look.style.id} ${(1000f / intervalMs).roundToInt()} fps, late %.0f%%, scale %.2f  ".format(scale.lateShare * 100, scale.value) + timer.passes.entries.joinToString(" ") { "%s %.1f".format(it.key, it.value) })
        }
    }

    /** Whether something is going on that deserves every frame the display can show. */
    fun lively(): Boolean = change < 1f || numerals.changing || frame.time < frame.busyUntil || frame.ring > 0.001f || !state.modeDrag.isNaN() ||
        state.dialMs >= 0L || cur?.boot == true || (state.mode == Mode.STOPWATCH && frame.stopwatch.running) ||
        (state.mode == Mode.TIMER && frame.timer.state == TimerSnapshot.State.RUNNING)

    private fun timed(name: String) { if (Dev.stats) timer.begin(name) }

    // ---- which world ----------------------------------------------------------------------------------------------

    private fun keyFor(style: Style, w: Int, h: Int): LookKey {
        var q = state.quality.ordinal
        if (thermal >= PowerManager.THERMAL_STATUS_SEVERE) q = max(0, q - 1)
        if (thermal >= PowerManager.THERMAL_STATUS_CRITICAL) q = 0
        return LookKey(style, Quality.entries[q], w, h, if (style.daily) frame.epochDay else 0L, Dev.reload)
    }

    private fun choose(w: Int, h: Int) {
        if (Dev.reload != reloads) { reloads = Dev.reload; loader.reload() }
        val key = keyFor(Styles.of(state.style), w, h)
        val c = cur
        if (c != null && c.key == key && !c.boot) { wanted = key; preload(w, h); return }
        val old = wanted
        if (old != null && old != key) loader.cancel(old)
        wanted = key
        val done = kept[key] ?: loader.ready[key]?.also { loader.taken(key) }
        if (done != null) { show(done, w, h); return }
        if (loader.failed.containsKey(key)) {
            // A world that does not build stays on its loading scene (logged by the loader).
            if (c == null || (c.key.style != key.style)) loadingScene(key, w, h)
            return
        }
        loader.request(key, frame.data.copyOf(), noise, fbm, urgent = true)
        if (c == null || c.boot) loadingScene(key, w, h)
    }

    /** The world's colours and figures while the rest is being built. */
    private fun loadingScene(key: LookKey, w: Int, h: Int) {
        val figures = loader.figures[key]
        if (cur?.boot == true && bootKey == key) return
        if (figures == null) { if (cur == null) numerals.reset(); return }
        bootKey = key
        cur = Look(key, figures.first, BOOT_POST, figures.second, programs.engine("boot"), null, 0.25f, 0, 1, false, false, false, false, 0, emptyList(), plain, false, IntArray(0), 0, 0, null, boot = true)
        numerals.dirty = true
        scale.begin("boot", 0.5f)
    }

    private fun show(next: Look, w: Int, h: Int) {
        val prev = cur
        if (prev != null) freeze(prev, w, h)
        soft = prev?.boot == true
        changeSeconds = if (soft) 0.7f else 1.15f
        change = if (prev == null) 1f else 0f
        cur = next
        kept.remove(next.key); kept[next.key] = next
        // Keep the last few worlds of this size; drop the rest.
        val it = kept.entries.iterator()
        var extra = kept.size - KEEP
        while (it.hasNext()) {
            val e = it.next()
            if (e.value === next) continue
            if (extra > 0 || e.key.w != w || e.key.h != h || e.key.revision != next.key.revision) { e.value.release(); it.remove(); extra-- }
        }
        numerals.dirty = true
        if (prev?.style != next.style) numerals.restyle()
        timer.reset()
        count = 0
        scale.begin("${next.style.id}/${next.key.quality}/${min(w, h)}", MOST[next.key.quality.ordinal].coerceAtMost(MAX_SHORT[next.key.quality.ordinal] / min(w, h)))
        frame.data[3] = scale.value
        frame.busyUntil = max(frame.busyUntil, frame.time + 2.0)
    }

    private fun preload(w: Int, h: Int) {
        if (count < 90 || change < 1f || count % 30 != 0) return
        val s = state.next ?: return
        val key = keyFor(Styles.of(s), w, h)
        if (key == wanted || kept.containsKey(key) || loader.ready.containsKey(key) || loader.failed.containsKey(key) || loader.isWanted(key)) return
        // One world ahead is enough: those that were prepared and never visited would only pile up.
        for (k in loader.ready.keys) loader.cancel(k)
        loader.request(key, frame.data.copyOf(), noise, fbm, urgent = false)
    }

    /** The outgoing picture as a texture, for the change of world. */
    private fun freeze(look: Look, w: Int, h: Int) {
        if (scene.tex == 0) return
        frozen.ensure(w, h, Gl.RGBA8)
        frozen.bind()
        upload()
        picture(look, w, h)
    }

    private fun wipe() {
        val p = programs.engine(if (soft) "fade" else "wipe")
        p.use()
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glUniform1f(p.px, 1f)
        GLES30.glUniform4f(p.a, change, 0f, 0f, 0f)
        val g = if (base[3] > 0.5f) 0.25f else 0.8f
        GLES30.glUniform4f(p.b, accent[0].pow(0.45f) * g, accent[1].pow(0.45f) * g, accent[2].pow(0.45f) * g, 1f)
        Gl.bind(Units.SRC, frozen.tex)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    // ---- passes ---------------------------------------------------------------------------------------------------

    /** [second]: the frame's data once more, with something changed. */
    private fun upload(second: Boolean = false) {
        val u = ubos[count % 3 + if (second) 3 else 0]
        GLES30.glBindBuffer(GLES30.GL_UNIFORM_BUFFER, u)
        GLES30.glBufferData(GLES30.GL_UNIFORM_BUFFER, Frame.VEC4S * 16, frame.buffer(), GLES30.GL_DYNAMIC_DRAW)
        GLES30.glBindBufferBase(GLES30.GL_UNIFORM_BUFFER, 0, u)
    }

    private fun world(look: Look, w: Int, h: Int) {
        upload()
        GLES30.glBindVertexArray(vao)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        Gl.bind(Units.NOISE, noise)
        Gl.bind(Units.FBM, fbm)
        for (i in look.bakes.indices) Gl.bind(Units.BAKE0 + i, look.bakes[i])
        if (look.points != 0) Gl.bind(Units.POINTS, look.points)
        if (look.chars != 0) Gl.bind(Units.CHARS, look.chars)
        Gl.bind(Units.ATLAS, look.atlas.tex)

        timed("field")
        // The field is as fine as the numerals that are painted from it.
        val box = numerals.box
        val fine = if (look.boot) 1f else max(0.5f, scale.value)
        val fw = max(2, (box[2] * fine).roundToInt()); val fh = max(2, (box[3] * fine).roundToInt())
        val redrawn = numerals.dirty || fieldLook !== look || field.w != fw || field.h != fh
        if (redrawn) { figures(look, fw, fh); numerals.dirty = false; fieldLook = look }
        Gl.bind(Units.FIELD, field.tex)
        Gl.bind(Units.FIELD_OLD, if (numerals.changing) fieldOld.tex else nothing)

        // The numerals' light: a quarter of the size, with mips.
        light.ensure(max(1, w / 4), max(1, h / 4), Gl.RGBA16F, mips = true)
        light.clear(0f, 0f, 0f, 0f)
        val g = look.numerals
        g.use()
        val k = w.toFloat() / light.w
        GLES30.glViewport((box[0] / k).toInt(), (box[1] / k).toInt(), (box[2] / k).toInt() + 1, (box[3] / k).toInt() + 1)
        GLES30.glUniform1f(g.px, k)
        GLES30.glUniform2f(g.loc("uAt"), 0f, 0f)
        GLES30.glUniform1f(g.loc("uGlow"), 1f)
        atlas(g, look)
        post(g, look.post, soft = 0f)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
        light.mipmap()
        Gl.bind(Units.GLYPHS, light.tex)

        if (look.back != null && look.backEvery > 1 && backLook === look && (count % look.backEvery) != 0) Gl.bind(Units.BACK, backA.tex)
        else if (look.back != null) {
            timed("back")
            backLook = look
            val a = if (backFlip) backB else backA
            val b = if (backFlip) backA else backB
            if (look.history) backFlip = !backFlip
            val fmt = if (look.backAlpha || hdr == Gl.RGBA8) (if (hdr == Gl.RGBA8) Gl.RGBA8 else Gl.RGBA16F) else hdr
            if (look.backCells > 0) { val c = min(w, h) / look.backCells.toFloat(); a.ensure((w / c).toInt() + 3, (h / c).toInt() + 3, fmt) }
            else a.ensure((w * look.backScale).roundToInt(), (h * look.backScale).roundToInt(), fmt, mips = look.backMips)
            if (look.history) { b.ensure(a.w, a.h, fmt); Gl.bind(Units.PREV, b.tex) }
            a.bind()
            look.back.use()
            GLES30.glUniform1f(look.back.px, w.toFloat() / a.w)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
            for (s in look.sprites) if (s.layer == Layer.BACK) sprites(s, w.toFloat() / a.w, look.post)
            a.mipmap()
            Gl.bind(Units.BACK, a.tex)
        }

        timed("main")
        val sw = max(2, (w * scale.value).roundToInt()); val sh = max(2, (h * scale.value).roundToInt())
        val many = !gentle && look.msaa > 0 && msaa.ensure(sw, sh, hdr, look.msaa)
        scene.ensure(sw, sh, hdr, depthBuffer = look.solid && !many)
        if (many) msaa.bind() else { scene.bind(); if (look.solid) { GLES30.glDepthMask(true); GLES30.glClear(GLES30.GL_DEPTH_BUFFER_BIT) } }
        val levels = if (look.key.quality == Quality.LOW) 4 else 6
        bloom.begin(look.post, levels)
        Gl.bind(Units.BLOOM, bloom.tex)
        look.main.use()
        GLES30.glUniform1f(look.main.px, w.toFloat() / sw)
        GLES30.glUniform4f(look.main.loc("uPostA"), look.post.exposure, bloom.share, 0f, 0f)
        GLES30.glUniform4f(look.main.loc("uPostB"), 0f, 0f, 0f, bloom.norm)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
        for (s in look.sprites) if (s.layer == Layer.SCENE) sprites(s, w.toFloat() / sw, look.post)
        if (many) msaa.resolve(scene)

        timed("bloom")
        bloom.draw(look.post, w, h, scene, if (hdr == Gl.RGBA8) Gl.RGBA8 else hdr, levels)
        Gl.bind(Units.SCENE, scene.tex)
        Gl.bind(Units.BLOOM, bloom.tex)

        if (look.stencil) return
        // The numerals themselves, now that there is a world to refract.
        timed("ink")
        ink.ensure(fw, fh, Gl.RGBA16F)
        ink.bind()
        g.use()
        GLES30.glUniform1f(g.px, box[2].toFloat() / ink.w)
        GLES30.glUniform2f(g.loc("uAt"), box[0].toFloat(), box[1].toFloat())
        GLES30.glUniform1f(g.loc("uGlow"), 0f)
        post(g, look.post, smoothstep(0f, 1f, frame.veil) * 0.55f)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
        Gl.bind(Units.INK, ink.tex)
        loupe(look, fine < 0.95f && numerals.loupe[2] > 0, redrawn)
    }

    /** Seconds painted at half size are ragged, and at full size they cost next to nothing. */
    private fun loupe(look: Look, on: Boolean, redrawn: Boolean) {
        val was = loupe
        loupe = on
        if (!on) return
        val at = numerals.loupe; val b = numerals.box
        frame.put(Frame.FIELD_BOX, at[0].toFloat(), at[1].toFloat(), 1f / at[2], 1f / at[3])
        upload(second = true)
        if (redrawn || !was || !at.contentEquals(loupeAt)) {
            at.copyInto(loupeAt)
            begin(look)
            glyphs(loupeField, 0f, at[2], at[3], true)
            if (numerals.changing) glyphs(loupeOld, 1f, at[2], at[3], true)
            GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        }
        Gl.bind(Units.FIELD, loupeField.tex)
        Gl.bind(Units.FIELD_OLD, if (numerals.changing) loupeOld.tex else nothing)
        loupeInk.ensure(at[2], at[3], Gl.RGBA16F)
        loupeInk.bind()
        val g = look.numerals
        g.use()
        GLES30.glUniform1f(g.px, 1f)
        GLES30.glUniform2f(g.loc("uAt"), at[0].toFloat(), at[1].toFloat())
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
        frame.put(Frame.FIELD_BOX, b[0].toFloat(), b[1].toFloat(), 1f / b[2], 1f / b[3])
        GLES30.glBindBufferBase(GLES30.GL_UNIFORM_BUFFER, 0, ubos[count % 3])
    }

    private var oldLive = false

    /** The numerals as distances (only when they moved or changed). */
    private fun figures(look: Look, w: Int, h: Int) {
        val same = field.w == w && field.h == h
        begin(look)
        // Seconds change all the time and are small: redraw no more than the figures that moved.
        val part = numerals.dirtyRect
        val some = same && fieldLook === look && part[2] > 0
        if (some) {
            val kx = w.toFloat() / numerals.box[2]; val ky = h.toFloat() / numerals.box[3]
            val x = (part[0] * kx).toInt(); val y = (part[1] * ky).toInt()
            GLES30.glEnable(GLES30.GL_SCISSOR_TEST)
            GLES30.glScissor(x, y, ((part[0] + part[2]) * kx).toInt() + 1 - x, ((part[1] + part[3]) * ky).toInt() + 1 - y)
        }
        glyphs(field, 0f, w, h, !some)
        if (numerals.changing) {
            // Only while it is kept up to date does it hold nothing but the figures now leaving.
            val fresh = fieldOld.w != w || fieldOld.h != h || !some || !oldLive
            if (fresh) GLES30.glDisable(GLES30.GL_SCISSOR_TEST)
            glyphs(fieldOld, 1f, w, h, fresh)
        }
        oldLive = numerals.changing
        GLES30.glDisable(GLES30.GL_SCISSOR_TEST)
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
    }

    private fun begin(look: Look) {
        val p = programs.engine("field")
        p.use()
        atlas(p, look)
        GLES30.glUniform4f(p.b, GlyphAtlas.PAD, look.hero.roll, if (look.hero.glyphs.stroke) 1f else 0f, 0f)
        GLES30.glUniform1f(p.px, 1f)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthFunc(GLES30.GL_LESS)
    }

    /** The arriving (0) or the leaving (1) figures as distances. [all]: nothing of the last picture is kept. */
    private fun glyphs(into: Target, which: Float, w: Int, h: Int, all: Boolean) {
        into.ensure(w, h, Gl.RGBA16F, depthBuffer = true)
        into.clear(1f, 0f, 0f, which * 0.999f, discard = all)
        GLES30.glUniform4f(programs.engine("field").a, which, 0f, 0f, 0f)
        GLES30.glDrawArraysInstanced(GLES30.GL_TRIANGLE_STRIP, 0, 4, Numerals.SLOTS)
        into.dropDepth()
    }

    private fun atlas(p: Program, look: Look) {
        val g = p.loc("uGrid")
        if (g < 0) return
        GLES30.glUniform4f(g, look.atlas.grid[0], look.atlas.grid[1], look.atlas.grid[2], look.atlas.grid[3])
        GLES30.glUniform1fv(p.loc("uWidths"), look.atlas.widths.size, look.atlas.widths, 0)
    }

    private fun heroRect(p: Program, w: Int, h: Int, around: Boolean, b: IntArray = numerals.box) {
        GLES30.glUniform4f(p.a, b[0].toFloat(), b[1].toFloat(), b[2].toFloat(), b[3].toFloat())
        GLES30.glUniform4f(p.b, if (around) 1f else 0f, 0f, 0f, 0f)
        GLES30.glUniform4f(p.c, w.toFloat(), h.toFloat(), 0f, 0f)
    }

    private fun inkBox(p: Program, b: IntArray) = GLES30.glUniform4f(p.loc("uInkBox"), b[0].toFloat(), b[1].toFloat(), 1f / b[2], 1f / b[3])

    private fun post(p: Program, s: PostSpec, soft: Float) {
        GLES30.glUniform4f(p.loc("uPostA"), s.exposure, s.bloom, s.saturation, s.contrast)
        GLES30.glUniform4f(p.loc("uPostB"), s.vignette, s.grain, soft, bloom.norm)
    }

    /** World, numerals, labels and what flies in front of them, at the screen's own resolution. */
    private fun picture(look: Look, w: Int, h: Int) {
        GLES30.glBindVertexArray(vao)
        GLES30.glDisable(GLES30.GL_BLEND)
        val soft = smoothstep(0f, 1f, frame.veil) * 0.55f
        composite.use()
        GLES30.glUniform1f(composite.px, 1f)
        heroRect(composite, w, h, around = true)
        post(composite, look.post, soft)
        GLES30.glDrawArraysInstanced(GLES30.GL_TRIANGLE_STRIP, 0, 4, 4)
        val f = if (look.stencil) composite else heroFinal
        f.use()
        Gl.bind(Units.INK, ink.tex)
        GLES30.glUniform1f(f.px, 1f)
        heroRect(f, w, h, around = false)
        post(f, look.post, soft)
        if (!look.stencil) { GLES30.glUniform4f(f.loc("uFine"), 1f / ink.w, 1f / ink.h, if (ink.w >= numerals.box[2]) 0f else 1f, 0f); inkBox(f, numerals.box) }
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        if (!look.stencil && loupe) {
            Gl.bind(Units.INK, loupeInk.tex)
            heroRect(f, w, h, around = false, numerals.loupe); inkBox(f, numerals.loupe)
            GLES30.glUniform4f(f.loc("uFine"), 1f / loupeInk.w, 1f / loupeInk.h, 0f, 0f)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        }

        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        val l = programs.engine("label")
        l.use()
        GLES30.glUniform1f(l.px, 1f)
        if (look.hero.labels) labels.draw(l, h, labelInk(), shownHalo)
        for (s in look.sprites) if (s.layer == Layer.FRONT) sprites(s, 1f, look.post)
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    private fun sprites(s: Sprites, px: Float, post: PostSpec) {
        if (s.modes.isNotEmpty()) {
            var sum = 0f
            for (i in 0..3) if (s.modes.indexOf(MODE_LETTERS[i]) >= 0) sum += frame.modeW[i]
            if (sum < 0.01f) return
        }
        val p = s.program
        p.use()
        GLES30.glUniform1f(p.px, px)
        val n = if (s.count > 0) s.count else backA.w * backA.h
        GLES30.glUniform1f(p.loc("uCount"), n.toFloat())
        if (s.layer == Layer.FRONT) GLES30.glUniform4f(p.loc("uPostA"), post.exposure, 0f, 0f, 0f)
        if (s.blend == Blend.NONE) GLES30.glDisable(GLES30.GL_BLEND) else {
            GLES30.glEnable(GLES30.GL_BLEND)
            when (s.blend) {
                Blend.ADD -> GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE)
                Blend.MULTIPLY -> GLES30.glBlendFunc(GLES30.GL_DST_COLOR, GLES30.GL_ZERO)
                else -> GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
            }
        }
        if (s.depth) { GLES30.glEnable(GLES30.GL_DEPTH_TEST); GLES30.glDepthFunc(GLES30.GL_LEQUAL) }
        if (s.verts == 4) GLES30.glDrawArraysInstanced(GLES30.GL_TRIANGLE_STRIP, 0, 4, n)
        else GLES30.glDrawArraysInstanced(GLES30.GL_TRIANGLES, 0, s.verts, n)
        if (s.depth) GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    // ---- colours --------------------------------------------------------------------------------------------------

    private val shownInk = FloatArray(4); private val shownHalo = FloatArray(4)
    private fun labelInk(): FloatArray {
        // Labels bypass the tone map: dim them for the bedside and behind panels here.
        val n = frame.night; val v = 1f - 0.45f * frame.veil
        shownInk[0] = mix(inkColor[0], 0.60f, n) * v; shownInk[1] = mix(inkColor[1], 0.27f, n) * v; shownInk[2] = mix(inkColor[2], 0.13f, n) * v
        shownInk[3] = inkColor[3]
        // A glow round the letters would only blur them in the dark.
        halo.copyInto(shownHalo); shownHalo[3] = halo[3] * (1f - n)
        return shownInk
    }

    private fun colors(s: Style) {
        // A ringing world has its own morning.
        val hour = if (frame.ring > 0.3f) 6.6f else frame.hour + frame.minute / 60f
        val c = s.colorsAt(hour)
        if (c !== inkOf) {
            inkOf = c
            // Label colours stay display-encoded: they go straight to the screen.
            argb(c.ink, inkColor); argb(s.haloAt(hour), halo)
        }
        linear(c.base, base); base[3] = if (s.lightAt(hour)) 1f else 0f
        linear(c.accent, accent)
        linear(c.ink, tmp)
        frame.put(Frame.BASE, base[0], base[1], base[2], base[3])
        frame.put(Frame.ACCENT, accent[0], accent[1], accent[2], 1f)
        frame.put(Frame.INK, tmp[0], tmp[1], tmp[2], 1f)
    }

    private val tmp = FloatArray(4)
    private fun argb(c: Long, out: FloatArray) { out[3] = ((c shr 24) and 255) / 255f; out[0] = ((c shr 16) and 255) / 255f; out[1] = ((c shr 8) and 255) / 255f; out[2] = (c and 255) / 255f }
    private fun linear(c: Long, out: FloatArray) { argb(c, out); for (i in 0..2) out[i] = if (out[i] <= 0.04045f) out[i] / 12.92f else ((out[i] + 0.055f) / 1.055f).toDouble().pow(2.4).toFloat() }

    /** The scene was away: no long first step, nothing to catch up with. */
    /** The surface goes; until the next one there is no context to call. */
    fun detached() = fences.forget()

    fun resumed() { lastNs = 0L; intervalMs = 0f; fences.forget(); numerals.reset(); timer.reset() }

    /** The context is dead: what it held goes with it. */
    fun abandon() = loader.stop(abandon = true)

    fun release() {
        loader.stop()
        for (l in kept.values) l.release()
        kept.clear()
        labels.release(); bloom.release(); msaa.release(); pulse.release()
        for (t in arrayOf(field, fieldOld, light, ink, loupeField, loupeOld, loupeInk, backA, backB, scene, frozen)) t.release()
    }

    private companion object {
        const val KEEP = 3
        val BACKBUFFER = intArrayOf(GLES30.GL_COLOR)
        val MODE_LETTERS = charArrayOf('c', 'a', 't', 's')
        /** Largest scene scale and shorter side per quality. */
        val MOST = floatArrayOf(0.6f, 0.8f, 1f, 1f)
        val MAX_SHORT = floatArrayOf(640f, 860f, 1200f, 1800f)
        val BOOT_POST = PostSpec(null)
    }
}

/** Multisampled colour and depth, resolved into a [Target]: for worlds made of solid shapes. */
internal class Multisampled {
    private var fbo = 0; private var color = 0; private var depth = 0
    private var w = 0; private var h = 0; private var fmt = 0; private var n = 0
    private var broken = false

    fun ensure(width: Int, height: Int, format: Int, samples: Int): Boolean {
        if (broken) return false
        val s = min(samples, Gl.int(GLES30.GL_MAX_SAMPLES))
        if (fbo != 0 && w == width && h == height && fmt == format && n == s) return true
        release()
        w = width; h = height; fmt = format; n = s
        fbo = Gl.framebuffer(); color = Gl.renderbuffer(); depth = Gl.renderbuffer()
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
        GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, color)
        GLES30.glRenderbufferStorageMultisample(GLES30.GL_RENDERBUFFER, s, format, w, h)
        GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_RENDERBUFFER, color)
        GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, depth)
        GLES30.glRenderbufferStorageMultisample(GLES30.GL_RENDERBUFFER, s, GLES30.GL_DEPTH_COMPONENT24, w, h)
        GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT, GLES30.GL_RENDERBUFFER, depth)
        if (GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) != GLES30.GL_FRAMEBUFFER_COMPLETE) {
            Log.w(Gl.TAG, "no $s-sample target of format 0x${Integer.toHexString(format)}")
            release(); broken = true
            return false
        }
        return true
    }

    fun bind() {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
        GLES30.glViewport(0, 0, w, h)
        GLES30.glInvalidateFramebuffer(GLES30.GL_FRAMEBUFFER, 2, BOTH, 0)
        GLES30.glDepthMask(true)
        GLES30.glClear(GLES30.GL_DEPTH_BUFFER_BIT)
    }

    fun resolve(into: Target) {
        GLES30.glBindFramebuffer(GLES30.GL_READ_FRAMEBUFFER, fbo)
        GLES30.glBindFramebuffer(GLES30.GL_DRAW_FRAMEBUFFER, into.fbo)
        GLES30.glBlitFramebuffer(0, 0, w, h, 0, 0, w, h, GLES30.GL_COLOR_BUFFER_BIT, GLES30.GL_NEAREST)
        GLES30.glInvalidateFramebuffer(GLES30.GL_READ_FRAMEBUFFER, 2, BOTH, 0)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, into.fbo)
    }

    fun release() { Gl.deleteFramebuffer(fbo); Gl.deleteRenderbuffer(color); Gl.deleteRenderbuffer(depth); fbo = 0; color = 0; depth = 0 }

    private companion object { val BOTH = intArrayOf(GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_DEPTH_ATTACHMENT) }
}
