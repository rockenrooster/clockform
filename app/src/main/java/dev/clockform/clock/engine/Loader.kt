package dev.clockform.clock.engine

import android.content.Context
import android.opengl.EGLContext
import android.opengl.GLES30
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.util.Log
import dev.clockform.clock.core.Quality
import dev.clockform.clock.styles.Sims
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Builds worlds on its own thread and its own GL context (objects shared with the render thread), so the screen keeps
 * moving while shaders compile and textures bake.
 */
internal class Loader(private val context: Context, share: EGLContext) {
    private val thread = HandlerThread("cf-loader", Process.THREAD_PRIORITY_DEFAULT).apply { start() }
    private val handler = Handler(thread.looper)
    private lateinit var egl: Egl
    private lateinit var sources: Sources
    private lateinit var programs: Programs
    private lateinit var glyphs: GlyphBaker
    private var ubo = 0
    private var vao = 0
    /** Finished and waiting for the render thread. */
    val ready = ConcurrentHashMap<LookKey, Look>()
    /** Figures alone, for the loading scene: they are there long before the world is. */
    val figures = ConcurrentHashMap<LookKey, Pair<HeroSpec, GlyphAtlas>>()
    val failed = ConcurrentHashMap<LookKey, Boolean>()
    private val wanted = ConcurrentHashMap<LookKey, Boolean>()
    @Volatile private var dead = false
    /** A world is being built right now. */
    @Volatile var building = false; private set

    init {
        handler.post {
            egl = Egl(share)
            egl.offscreen()
            sources = Sources(context)
            programs = Programs(context, sources)
            glyphs = GlyphBaker(sources)
            ubo = Gl.buffer()
            GLES30.glBindBuffer(GLES30.GL_UNIFORM_BUFFER, ubo)
            GLES30.glBufferData(GLES30.GL_UNIFORM_BUFFER, Frame.VEC4S * 16, null, GLES30.GL_DYNAMIC_DRAW)
            GLES30.glBindBufferBase(GLES30.GL_UNIFORM_BUFFER, 0, ubo)
            vao = Gl.vertexArray()
        }
    }

    fun isWanted(key: LookKey) = wanted.containsKey(key)

    /** [frame]: a copy of the frame block (bakes may use the date and the palette). [urgent]: someone is waiting for it. */
    fun request(key: LookKey, frame: FloatArray, noise: Int, fbm: Int, urgent: Boolean) {
        if (wanted.putIfAbsent(key, true) != null) return
        val job = Runnable {
            if (dead || !wanted.containsKey(key)) return@Runnable
            val t0 = System.nanoTime()
            building = true
            try {
                val look = build(key, frame, noise, fbm, urgent)
                if (look == null) failed[key] = true
                else if (dead || !wanted.containsKey(key)) look.release()
                else ready[key] = look
            } catch (t: Throwable) {
                Log.e(Gl.TAG, "${key.style.id}: loading failed", t)
                failed[key] = true
            }
            building = false
            if (Dev.on) Log.i(Gl.TAG, "loaded ${key.style.id} ${key.quality} in ${(System.nanoTime() - t0) / 1_000_000} ms (compiling ${programs.compileMs} ms)")
        }
        if (urgent) handler.postAtFrontOfQueue(job) else handler.post(job)
    }

    /** No longer needed (a job already running is thrown away when it ends). */
    fun cancel(key: LookKey) { wanted.remove(key); failed.remove(key); ready.remove(key)?.let { l -> handler.post { l.release() } } }

    /** The render thread took (or gave up) this look. */
    fun taken(key: LookKey) { wanted.remove(key); ready.remove(key) }

    fun reload() { handler.post { programs.forgetSources(); glyphs.forget() } }

    /** [abandon]: after a GPU fault, when no GL command may be given any more. */
    fun stop(abandon: Boolean = false) {
        dead = true
        handler.post {
            if (!abandon) for (l in ready.values) l.release()
            ready.clear()
            egl.release()
        }
        thread.quitSafely()
    }

    private fun build(key: LookKey, frame: FloatArray, noise: Int, fbm: Int, urgent: Boolean): Look? {
        programs.compileMs = 0
        val style = key.style
        val parts = Sections.split(sources.text(style.file))
        val hero = HeroSpec(parts.firstOrNull { it.kind == "hero" })
        val post = PostSpec(parts.firstOrNull { it.kind == "post" })

        // The frame block for bakes: this screen, this day, these colours.
        val buf = Gl.direct(Frame.VEC4S * 16)
        buf.asFloatBuffer().put(frame)
        GLES30.glBindBuffer(GLES30.GL_UNIFORM_BUFFER, ubo)
        GLES30.glBufferSubData(GLES30.GL_UNIFORM_BUFFER, 0, Frame.VEC4S * 16, buf)
        GLES30.glBindBufferBase(GLES30.GL_UNIFORM_BUFFER, 0, ubo)
        Gl.bind(Units.NOISE, noise)
        Gl.bind(Units.FBM, fbm)
        GLES30.glBindVertexArray(vao)
        GLES30.glDisable(GLES30.GL_BLEND)

        val short = minOf(key.w, key.h)
        val capPx = (if (hero.stack) 0.36f else 0.27f) * short * if (hero.glyphs.stroke) 0.8f else 1f
        val atlas = glyphs.bake(hero.glyphs, capPx.roundToInt().coerceIn(120, 460), programs)
        GLES30.glFinish()
        figures[key] = hero to atlas
        val points = if (parts.any { it.kind == "sprites" && it.args["points"] != null }) FigurePoints.make(sources, hero.glyphs) else 0
        val chars = if (hero.chars) Capitals.make(style.label) else 0
        GLES30.glBindVertexArray(vao)

        val q = key.quality.ordinal
        val vh = programs.vertexHead(q)
        val fh = programs.fragmentHead(q)
        val common = parts.filter { it.kind == "common" }.joinToString("\n") { it.numbered }
        val bakeParts = parts.filter { it.kind == "bake" }
        val names = ArrayList<String>()
        for (b in bakeParts) { names.add(b.name); if (b.int("out", 1) > 1) names.add(b.name + "2") }
        fun samplers(upTo: Int) = buildString { for (i in 0 until upTo) append("uniform highp sampler2D b_").append(names[i]).append(";\n") }
        val textures = IntArray(names.size)
        var made = 0
        fun undo(): Look? { for (t in textures) Gl.deleteTexture(t); Gl.deleteTexture(points); Gl.deleteTexture(chars); figures.remove(key); atlas.release(); return null }

        // ---- bakes, each may read the ones before it ----
        for (b in bakeParts) {
            val outs = b.int("out", 1)
            val fs = fh + samplers(made) + "uniform vec4 uBake;\nvec2 bakeUv() { return gl_FragCoord.xy * uBake.zw; }\nlayout(location = 0) out vec4 o;\n" +
                (if (outs > 1) "layout(location = 1) out vec4 o2;\n" else "") + common + "\n" + b.numbered
            val p = programs.build("${style.id}/bake ${b.name}", programs.fullscreen(), fs, names) ?: return undo()
            val scale = b.float("scale", 1f)
            val size = b.args["size"] ?: "screen"
            val bw: Int; val bh: Int
            if (size == "screen") { bw = (key.w * scale).roundToInt(); bh = (key.h * scale).roundToInt() }
            else { bw = size.substringBefore('x').toInt(); bh = size.substringAfter('x', size.substringBefore('x')).toInt() }
            val t = Target("${style.id}/${b.name}")
            val fmt = format(b.args["format"])
            val mips = b.args["mips"] == "1"
            if (!t.ensure(bw, bh, fmt, if (outs > 1) fmt else 0, mips = mips, wrap = b.args["wrap"] == "repeat")) { p.release(); return undo() }
            for (i in 0 until made) Gl.bind(Units.BAKE0 + i, textures[i])
            p.use()
            GLES30.glUniform1f(p.px, key.w.toFloat() / bw)
            GLES30.glUniform4f(p.loc("uBake"), bw.toFloat(), bh.toFloat(), 1f / bw, 1f / bh)
            t.bind()
            tiles(bw, bh, b.int("tile", 256), urgent)
            t.mipmap()
            p.release()
            val tx = t.takeTextures()
            textures[made++] = tx[0]
            if (outs > 1) textures[made++] = tx[1]
            GLES30.glFlush()
        }

        // ---- programs ----
        // What is the same for the whole picture (//@frame) is worked out once per frame, in the vertex shader.
        val once = parts.filter { it.kind == "frame" }.flatMap { it.code.lines() }.mapNotNull { ONCE.matchEntire(it.substringBefore("//").trim())?.groupValues }
        fun flat(way: String) = once.joinToString("") { "flat $way ${it[1]} ${it[2]};\n" }
        val flat = flat("in")
        val screen = if (once.isEmpty()) programs.fullscreen() else programs.fullscreen(vh + flat("out") + common + "\n", once.joinToString(" ") { "${it[2]} = ${it[3]};" })
        val all = samplers(names.size)
        val pass = fh + all + "uniform sampler2D uGlyphs;\nuniform sampler2D uBack;\nuniform sampler2D uPrev;\nuniform sampler2D uChars;\n" + flat + common + "\n"
        val backPart = parts.firstOrNull { it.kind == "back" }
        val backAlpha = backPart?.args?.get("alpha") == "1"
        val back = backPart?.let {
            programs.build("${style.id}/back", screen, pass + it.numbered +
                "\nlayout(location = 0) out vec4 o;\nvoid main() { vec4 c = back(here()); c.rgb = max(c.rgb, 0.0) * (1.0 + (ign(gl_FragCoord.xy) - 0.5) * vec3(0.016, 0.016, 0.032)); o = c; }\n", names) ?: return undo()
        }
        val mainPart = parts.first { it.kind == "main" }
        val main = programs.build("${style.id}/main", screen, pass + mainPart.numbered +
            "\nuniform sampler2D uBloom;\nuniform vec4 uPostA;\nuniform vec4 uPostB;\nlayout(location = 0) out vec4 o;\nvoid main() { vec3 c = max(world(here()), 0.0) + texture(uBloom, here() / uOut.xy).rgb * (uPostA.y * uPostB.w); o = vec4(c * (1.0 + (ign(gl_FragCoord.xy) - 0.5) * vec3(0.016, 0.016, 0.032)), 1.0); }\n", names)
            ?: run { back?.release(); return undo() }
        val numPart = parts.firstOrNull { it.kind == "numerals" }
        // Worlds whose material reaches further than the figures' own margin say so.
        val num = "#define REACH ${numPart?.args?.get("reach") ?: "0.234"}\n" + (numPart?.numbered ?: sources.text("shaders/engine/plain.glsl"))
        val ink = programs.include("ink")
        val fin = programs.include("final")
        val figuresP = programs.build("${style.id}/numerals", screen, fh + all + "uniform sampler2D uGlyphs;\nuniform sampler2D uBack;\n" + ink + fin + flat + common + "\n" + num + HERO_MAIN, names)
        if (figuresP == null) { back?.release(); main.release(); return undo() }

        val sprites = ArrayList<Sprites>()
        val share = floatArrayOf(0.4f, 0.65f, 1f, 1.5f)[q]
        var i = 0
        while (i < parts.size) {
            val s = parts[i++]
            if (s.kind != "sprites") continue
            val v = parts.getOrNull(i)?.takeIf { it.kind == "vert" }
            val f = parts.getOrNull(i + 1)?.takeIf { it.kind == "frag" }
            if (v == null || f == null) { Log.e(Gl.TAG, "${style.id}/${s.name}: needs //@vert and //@frag"); continue }
            val front = s.args["layer"] == "front"
            val decl = all + "uniform sampler2D uGlyphs;\nuniform sampler2D uBack;\nuniform sampler2D uScene;\nuniform highp sampler2D uPoints;\nuniform float uCount;\n"
            val tail = if (front) "\nuniform vec4 uPostA;\nlayout(location = 0) out vec4 o;\nvoid main() { vec4 s = sprite(); s.rgb *= mix(vec3(1.0), vec3(0.3, 0.1, 0.05), uPulse2.w) * (1.0 - 0.45 * uPulse2.z) * uPostA.x; if (s.a > 0.004) { vec3 c = s.rgb / s.a; o = vec4(encode(tone(c)) * s.a, s.a); } else o = vec4(encode(tone(s.rgb)), s.a); }\n"
            else "\nlayout(location = 0) out vec4 o;\nvoid main() { o = sprite(); }\n"
            val toneCode = if (front) FRONT_TONE else ""
            val p = programs.build("${style.id}/${s.name}", vh + decl + PLACE + common + "\n" + s.numbered + "\n" + v.numbered,
                fh + decl + toneCode + common + "\n" + s.numbered + "\n" + f.numbered + tail, names)
            if (p == null) { back?.release(); main.release(); figuresP.release(); sprites.forEach { it.program.release() }; return undo() }
            val count = s.int("count", 0)
            sprites.add(Sprites(s.name, p, if (s.args["fixed"] == "1" || count == 0) count else max(1, (count * share).roundToInt()), s.int("verts", 4),
                when (s.args["blend"]) { "add" -> Blend.ADD; "multiply" -> Blend.MULTIPLY; "none" -> Blend.NONE; else -> Blend.OVER },
                if (front) Layer.FRONT else if (s.args["layer"] == "back") Layer.BACK else Layer.SCENE, s.args["depth"] == "1", s.args["modes"] ?: ""))
        }
        if (Dev.on) Gl.check("${style.id} load")
        GLES30.glFinish()   // everything is done when the render thread sees it
        figures.remove(key)
        return Look(key, hero, post, atlas, main, back, backPart?.float("scale", 0.25f) ?: 0.25f, backPart?.int("cells", 0) ?: 0, backPart?.int("every", 1) ?: 1, backPart?.args?.get("mips") == "1", backAlpha, backPart?.args?.get("history") == "1",
            mainPart.args["depth"] == "1", mainPart.int("msaa", 0), sprites, figuresP, numPart?.args?.get("stencil") == "1", textures, points, chars, Sims.of(style.id), boot = false)
    }

    /** Draws the bound program over the bound target in small pieces, so that the screen's own frames get in between. */
    private fun tiles(w: Int, h: Int, size: Int, urgent: Boolean) {
        GLES30.glEnable(GLES30.GL_SCISSOR_TEST)
        var y = 0
        while (y < h) {
            var x = 0
            while (x < w) {
                GLES30.glScissor(x, y, size, size)
                GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
                if (urgent) GLES30.glFlush() else GLES30.glFinish()
                x += size
            }
            y += size
        }
        GLES30.glDisable(GLES30.GL_SCISSOR_TEST)
    }

    companion object {
        fun format(name: String?): Int = when (name) {
            "rgba16f" -> Gl.RGBA16F
            "rg16f" -> GLES30.GL_RG16F
            "r16f" -> GLES30.GL_R16F
            "hdr" -> Gl.R11G11B10F
            "r8" -> GLES30.GL_R8
            "rg8" -> GLES30.GL_RG8
            "rgb10" -> GLES30.GL_RGB10_A2
            else -> Gl.RGBA8
        }

        /** A line of a world's //@frame section: type, name, value. */
        private val ONCE = Regex("(float|vec2|vec3|vec4) (\\w+) = (.+);")
        /** What a sprite's vertex shader uses to set its place: screen px. */
        const val PLACE = "vec4 place(vec2 P) { return vec4(P / uOut.xy * 2.0 - 1.0, 0.0, 1.0); }\nvec2 corner() { return vec2(gl_VertexID & 1, (gl_VertexID >> 1) & 1) * 2.0 - 1.0; }\nconst vec4 GONE = vec4(2.0, 2.0, 2.0, 1.0);\n"
        const val HERO_MAIN = "\nlayout(location = 0) out vec4 o;\nvoid main() { vec2 P = here(); o = min(dNew(P), dOld(P)) < REACH ? numeral(P) : vec4(0.0); }\n"
        const val FRONT_TONE = "mediump vec3 encode(mediump vec3 c) { c = clamp(c, 0.0, 1.0); return mix(c * 12.92, 1.055 * pow(c, vec3(0.41666)) - 0.055, step(vec3(0.0031308), c)); }\nmediump vec3 tone(mediump vec3 c) { mediump float m = max(c.r, max(c.g, c.b)); if (m <= 0.6) return c; mediump float k = 1.0 - 0.4 * exp(1.5 - 2.5 * min(m, 8.0)); return mix(c * (k / m), vec3(k), 0.9 * smoothstep(1.2, 9.0, m)); }\n"
    }
}

/** The label font's capitals and signs, codes 32 to 95, white on black, for signs inside a world. */
internal object Capitals {
    private const val CELL = 72

    fun make(font: dev.clockform.clock.styles.LabelFont): Int {
        val n = CELL * 8
        val bmp = android.graphics.Bitmap.createBitmap(n, n, android.graphics.Bitmap.Config.ALPHA_8)
        val c = android.graphics.Canvas(bmp)
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.create(font.family, android.graphics.Typeface.NORMAL), font.weight, false)
            textAlign = android.graphics.Paint.Align.CENTER
            textSize = CELL * 0.86f
        }
        val b = android.graphics.Rect()
        p.getTextBounds("H", 0, 1, b)
        for (i in 0 until 64) c.drawText((32 + i).toChar().toString(), (i % 8 + 0.5f) * CELL, (i / 8 + 0.5f) * CELL + b.height() * 0.5f, p)
        val buf = Gl.direct(bmp.rowBytes * n)
        bmp.copyPixelsToBuffer(buf)
        buf.position(0)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ROW_LENGTH, bmp.rowBytes)
        val t = Gl.dataTexture(n, n, GLES30.GL_R8, GLES30.GL_RED, GLES30.GL_UNSIGNED_BYTE, buf, mips = true)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ROW_LENGTH, 0)
        bmp.recycle()
        return t
    }
}

/** Points spread evenly through each figure, for worlds whose numerals are made of many small things. */
internal object FigurePoints {
    const val PER_GLYPH = 1024

    /** RGBA16F, one row per glyph: x from the glyph's middle, y from its foot in caps, a random number, distance to the edge in caps. */
    fun make(sources: Sources, spec: GlyphSpec): Int {
        val n = PER_GLYPH
        val rows = GlyphAtlas.CHARS.length
        val out = Gl.direct(n * rows * 16)
        val f = out.asFloatBuffer()
        val baker = GlyphBaker(sources)
        for (r in 0 until rows) {
            val seg = baker.path(GlyphAtlas.CHARS[r], spec); val half = baker.width(GlyphAtlas.CHARS[r], spec) * 0.5f
            baker.scatter(seg, n, r) { x, y, rnd, edge -> f.put(x - half); f.put(y); f.put(rnd); f.put(edge) }
        }
        return Gl.dataTexture(n, rows, GLES30.GL_RGBA16F, GLES30.GL_RGBA, GLES30.GL_FLOAT, out, linear = false)
    }
}
