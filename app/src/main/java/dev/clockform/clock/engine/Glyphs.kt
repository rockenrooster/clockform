package dev.clockform.clock.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.graphics.Typeface
import android.opengl.GLES30
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/** One part of a glyph in pen strokes: a polyline of the centre line, or a dot. Units: 1/1000 cap, y up, baseline 0. */
internal class Stroke(val xy: FloatArray, val dotRadius: Float)
internal class Skeleton(val width: Float, val strokes: List<Stroke>)

/** How a world draws its figures (from the `//@hero` line of its shader file). */
internal data class GlyphSpec(
    /** A skeleton in assets/glyphs, or "font". */
    val set: String = "geo",
    /** Stroke width across the pen, in caps. */
    val pen: Float = 0.1f,
    /** Stroke width along the pen; equal to [pen] for a round pen. */
    val thin: Float = 0.1f,
    /** Pen angle in degrees: 0 = vertical strokes thick, horizontal strokes thin. */
    val nib: Float = 0f,
    val condense: Float = 1f,
    /** 0..1: strokes start and end thinner (a brush). */
    val taper: Float = 0f,
    /** 0 round, 1 flat, 2 square ends. */
    val ends: Int = 0,
    val family: String = "sans-serif",
    val weight: Int = 700,
    val italic: Boolean = false,
    /** Keep the position along and across the stroke (four channels instead of one). */
    val stroke: Boolean = false,
)

/** The ten figures, colon, dash and dot of one world as distance fields. */
internal class GlyphAtlas(
    val tex: Int, private val cols: Int, private val rows: Int,
    /** Cell size in caps, margin included. */
    val cellW: Float, val cellH: Float,
    /** Outer width of each glyph in caps. */
    val widths: FloatArray,
) {
    val grid = floatArrayOf(cols.toFloat(), rows.toFloat(), cellW, cellH)

    fun release() = Gl.deleteTexture(tex)

    companion object {
        const val CHARS = "0123456789:-."
        const val COLON = 10
        const val DASH = 11
        const val DOT = 12
        /** Margin around a glyph in caps: how far outside the edge distances are known. */
        const val PAD = 0.24f
        const val COLS = 5
        const val ROWS = 3
    }
}

/** Reads skeletons and bakes atlases. Loader thread (needs a current context). */
internal class GlyphBaker(private val sources: Sources) {
    private val sets = HashMap<String, Map<Char, Skeleton>>()

    fun forget() = sets.clear()

    private fun skeleton(c: Char, spec: GlyphSpec): Skeleton = sets.getOrPut(spec.set) { parse(sources.text("glyphs/${spec.set}.txt")) }.getValue(c)
    /** Outer width of a stroke glyph in caps. */
    fun width(c: Char, spec: GlyphSpec): Float { val w = skeleton(c, spec).width; return if (w > 0f) w / 1000f * spec.condense else spec.pen * DOT_W }

    /** [capPx]: cap height in atlas pixels. */
    fun bake(spec: GlyphSpec, capPx: Int, programs: Programs): GlyphAtlas {
        val widths = FloatArray(GlyphAtlas.CHARS.length)
        val outlines = if (spec.set == "font") FontGlyphs(spec) else null
        val segs = ArrayList<FloatArray>(GlyphAtlas.CHARS.length)
        if (outlines != null) {
            for ((i, c) in GlyphAtlas.CHARS.withIndex()) { widths[i] = outlines.width(c); segs.add(outlines.segments(c)) }
        } else {
            for ((i, c) in GlyphAtlas.CHARS.withIndex()) { widths[i] = width(c, spec); segs.add(path(c, spec)) }
        }
        val pad = GlyphAtlas.PAD
        val cw = widths.max() + 2 * pad
        val ch = 1f + 2 * pad
        val cellPxW = ceil(cw * capPx).toInt()
        val cellPxH = ceil(ch * capPx).toInt()
        val target = Target("glyphs")
        val fmt = if (spec.stroke) Gl.RGBA16F else GLES30.GL_RG16F
        target.ensure(cellPxW * GlyphAtlas.COLS, cellPxH * GlyphAtlas.ROWS, fmt, depthBuffer = true)
        target.clear(1f, 0f, 0f, 0f)

        val prog = programs.engine("glyph")
        val mask = outlines?.mask(cellPxW, cellPxH, capPx)
        val vao = Gl.vertexArray()
        val vbo = Gl.buffer()
        GLES30.glBindVertexArray(vao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        for (a in 0 until ATTRS) {
            GLES30.glEnableVertexAttribArray(a)
            GLES30.glVertexAttribPointer(a, 4, GLES30.GL_FLOAT, false, FLOATS * 4, a * 16)
            GLES30.glVertexAttribDivisor(a, 1)
        }
        GLES30.glUseProgram(prog.id)
        GLES30.glUniform1f(prog.loc("uPad"), pad)
        GLES30.glUniform1f(prog.loc("uOutline"), if (outlines != null) 1f else 0f)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthFunc(GLES30.GL_LESS)
        GLES30.glEnable(GLES30.GL_SCISSOR_TEST)
        for (i in segs.indices) {
            val s = segs[i]
            val buf = Gl.direct(s.size * 4)
            buf.asFloatBuffer().put(s)
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, s.size * 4, buf, GLES30.GL_STATIC_DRAW)
            val x = (i % GlyphAtlas.COLS) * cellPxW
            val y = (i / GlyphAtlas.COLS) * cellPxH
            GLES30.glViewport(x, y, cellPxW, cellPxH)
            GLES30.glScissor(x, y, cellPxW, cellPxH)
            GLES30.glUniform2f(prog.loc("uCell"), cw, ch)
            if (mask != null) Gl.bind(Units.MASK, mask[i])
            GLES30.glDrawArraysInstanced(GLES30.GL_TRIANGLE_STRIP, 0, 4, s.size / FLOATS)
            if (i % 4 == 3) GLES30.glFlush()
        }
        GLES30.glDisable(GLES30.GL_SCISSOR_TEST)
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        target.dropDepth()
        GLES30.glBindVertexArray(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        Gl.deleteVertexArray(vao)
        Gl.deleteBuffer(vbo)
        mask?.forEach { Gl.deleteTexture(it) }
        val tex = target.takeTextures()[0]
        return GlyphAtlas(tex, GlyphAtlas.COLS, GlyphAtlas.ROWS, cw, ch, widths)
    }

    /**
     * The pen's path as segments, [FLOATS] numbers each:
     * a.xy b.xy | ra rb ua ub | start.xy dir.xy | end.xy dir.xy | part, start flag, end flag, unused.
     */
    private fun segments(sk: Skeleton, spec: GlyphSpec): FloatArray {
        val hw = spec.pen * 0.5f
        val nibbed = spec.thin < spec.pen
        val hh = (if (nibbed && abs(spec.nib) < 1f) spec.thin else spec.pen) * 0.5f
        val w = sk.width / 1000f * spec.condense
        val sx = if (w > 0f) (w - 2 * hw) / (sk.width / 1000f) else 1f
        val na = spec.nib * PI.toFloat() / 180f
        fun mx(x: Float) = if (w > 0f) hw + x / 1000f * sx else spec.pen * DOT_W * 0.5f + x / 1000f
        fun my(y: Float) = hh + y / 1000f * (1f - 2 * hh)
        var total = 0f
        for (s in sk.strokes) for (i in 2 until s.xy.size step 2) total += hypot2(mx(s.xy[i]) - mx(s.xy[i - 2]), my(s.xy[i + 1]) - my(s.xy[i - 1]))
        if (total <= 0f) total = 1f
        val out = FloatList()
        var run = 0f
        for ((part, s) in sk.strokes.withIndex()) {
            if (s.dotRadius > 0f) {
                val x = mx(s.xy[0]); val y = my(s.xy[1]); val r = s.dotRadius * hw
                out.add(x, y, x + 1e-4f, y); out.add(r, r, run / total, run / total)
                out.add(0f, 0f, 1f, 0f); out.add(0f, 0f, 1f, 0f); out.add(part.toFloat(), 0f, 0f, 0f)
                continue
            }
            val n = s.xy.size / 2
            val px = FloatArray(n) { mx(s.xy[it * 2]) }
            val py = FloatArray(n) { my(s.xy[it * 2 + 1]) }
            val at = FloatArray(n)
            for (i in 1 until n) at[i] = at[i - 1] + hypot2(px[i] - px[i - 1], py[i] - py[i - 1])
            val len = max(at[n - 1], 1e-5f)
            fun radius(i: Int): Float {
                val a = max(0, i - 1); val b = minOf(n - 1, i + 1)
                val ang = atan2(py[b] - py[a], px[b] - px[a])
                var r = if (nibbed) (spec.thin + (spec.pen - spec.thin) * abs(sin(ang - na))) * 0.5f else hw
                if (spec.taper > 0f) {
                    val u = at[i] / len
                    val inn = 0.55f + 0.45f * (u / 0.12f).coerceIn(0f, 1f)
                    val outt = 0.32f + 0.68f * smoothstep(0f, 1f, (1f - u) / 0.26f)
                    r *= mix(1f, inn * outt, spec.taper)
                }
                return r
            }
            fun unit(ax: Float, ay: Float, bx: Float, by: Float): FloatArray { val l = max(1e-6f, hypot2(bx - ax, by - ay)); return floatArrayOf((bx - ax) / l, (by - ay) / l) }
            val ds = unit(px[0], py[0], px[1], py[1])
            val de = unit(px[n - 2], py[n - 2], px[n - 1], py[n - 1])
            val closed = hypot2(px[n - 1] - px[0], py[n - 1] - py[0]) < 1e-3f
            for (i in 0 until n - 1) {
                val ra = radius(i); val rb = radius(i + 1)
                val reach = 2.2f * hw
                val fs = if (spec.ends != 0 && !closed && (i == 0 || at[i + 1] < reach)) spec.ends.toFloat() else 0f
                val fe = if (spec.ends != 0 && !closed && (i == n - 2 || len - at[i] < reach)) spec.ends.toFloat() else 0f
                // Square ends: the outermost pieces reach half a pen further, a plane cuts them there.
                val ea = if (fs == 2f && i == 0) ra else 0f; val eb = if (fe == 2f && i == n - 2) rb else 0f
                out.add(px[i] - ds[0] * ea, py[i] - ds[1] * ea, px[i + 1] + de[0] * eb, py[i + 1] + de[1] * eb)
                out.add(ra, rb, (run + at[i]) / total, (run + at[i + 1]) / total)
                out.add(px[0], py[0], ds[0], ds[1])
                out.add(px[n - 1], py[n - 1], de[0], de[1])
                out.add(part.toFloat(), fs, fe, 0f)
            }
            run += len
        }
        return out.toArray()
    }

    /** The pen's path of one figure (see [segments]); empty for fonts. */
    fun path(c: Char, spec: GlyphSpec): FloatArray {
        if (spec.set == "font") return FontGlyphs(spec).segments(c)
        return segments(skeleton(c, spec), spec)
    }

    /** Spreads [n] points evenly over the area a pen path covers: x, y, a random number, distance to the edge (caps). */
    inline fun scatter(seg: FloatArray, n: Int, seed: Int, put: (Float, Float, Float, Float) -> Unit) {
        val count = seg.size / FLOATS
        val area = FloatArray(count + 1)
        for (i in 0 until count) {
            val o = i * FLOATS
            area[i + 1] = area[i] + (hypot2(seg[o + 2] - seg[o], seg[o + 3] - seg[o + 1]) + 1e-3f) * (seg[o + 4] + seg[o + 5] + 1e-3f)
        }
        val rnd = java.util.Random(977L * seed + 13L)
        var k = 0
        for (i in 0 until n) {
            // Stratified along the path: neighbours in the list are neighbours on the figure.
            val at = (i + rnd.nextFloat()) / n * area[count]
            while (k < count - 1 && area[k + 1] < at) k++
            val o = k * FLOATS
            val h = ((at - area[k]) / max(1e-6f, area[k + 1] - area[k])).coerceIn(0f, 1f)
            val dx = seg[o + 2] - seg[o]; val dy = seg[o + 3] - seg[o + 1]
            val l = max(1e-6f, hypot2(dx, dy))
            val r = mix(seg[o + 4], seg[o + 5], h)
            val off = (rnd.nextFloat() * 2f - 1f) * r
            put(seg[o] + dx * h - dy / l * off, seg[o + 1] + dy * h + dx / l * off, rnd.nextFloat(), r - abs(off))
        }
    }

    private fun parse(text: String): Map<Char, Skeleton> {
        val out = HashMap<Char, Skeleton>()
        var width = 600f
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty() || line[0] == '#') continue
            val t = line.split(' ').filter { it.isNotEmpty() }
            if (t[0] == "w") { width = t[1].toFloat(); continue }
            var w = width
            var i = 1
            if (t[i] == "w") { w = t[i + 1].toFloat(); i += 2 }
            val strokes = ArrayList<Stroke>()
            var cur: FloatList? = null
            fun close() { cur?.let { strokes.add(Stroke(it.toArray(), 0f)) }; cur = null }
            fun f(k: Int) = t[i + k].toFloat()
            while (i < t.size) {
                when (t[i++]) {
                    "M" -> { close(); cur = FloatList().also { it.add(f(0), f(1)) }; i += 2 }
                    "L" -> { cur!!.add(f(0), f(1)); i += 2 }
                    "C" -> {
                        val c = cur!!
                        val x0 = c[c.size - 2]; val y0 = c[c.size - 1]
                        for (k in 1..CURVE) {
                            val s = k / CURVE.toFloat(); val m = 1f - s
                            c.add(m * m * m * x0 + 3 * m * m * s * f(0) + 3 * m * s * s * f(2) + s * s * s * f(4),
                                m * m * m * y0 + 3 * m * m * s * f(1) + 3 * m * s * s * f(3) + s * s * s * f(5))
                        }
                        i += 6
                    }
                    "O" -> { close(); strokes.add(Stroke(floatArrayOf(f(0), f(1)), f(2))); i += 3 }
                    else -> error("glyph data: ${t[i - 1]} in $line")
                }
            }
            close()
            out[line[0]] = Skeleton(w, strokes)
        }
        return out
    }

    companion object {
        const val FLOATS = 20
        const val ATTRS = 5
        /** Width of a dot or colon in pen widths. */
        const val DOT_W = 1.3f
        /** Pieces per curve: few enough to bake fast, enough that polished metal shows no facets. */
        private const val CURVE = 36
    }
}

/** Figures from an installed font: outlines as edges, inside from a drawn mask. */
private class FontGlyphs(spec: GlyphSpec) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.create(spec.family, Typeface.NORMAL), spec.weight.coerceIn(1, 1000), spec.italic)
        textSize = 1000f
        fontFeatureSettings = "lnum"
        textScaleX = spec.condense
    }
    private val bounds = RectF()
    private val scale: Float

    init {
        val p = Path()
        paint.getTextPath("7", 0, 1, 0f, 0f, p)
        p.computeBounds(bounds, true)
        scale = 1f / max(1f, bounds.height())
    }

    /** The glyph's outline in caps, y up, left edge at 0, baseline at 0 (the colon and dash centred on the figures). */
    private fun path(c: Char): Path {
        val p = Path()
        paint.getTextPath(c.toString(), 0, 1, 0f, 0f, p)
        val q = Path()
        q.op(p, p, Path.Op.UNION)
        q.computeBounds(bounds, true)
        val lift = when (c) { ':' -> 0.5f + (bounds.top + bounds.bottom) * 0.5f * scale; '-' -> 0.5f + (bounds.top + bounds.bottom) * 0.5f * scale; else -> 0f }
        q.transform(Matrix().apply { setValues(floatArrayOf(scale, 0f, -bounds.left * scale, 0f, -scale, lift, 0f, 0f, 1f)) })
        return q
    }

    fun width(c: Char): Float { val p = path(c); p.computeBounds(bounds, true); return bounds.width() }

    fun segments(c: Char): FloatArray {
        val pm = PathMeasure(path(c), true)
        val out = FloatList()
        val pos = FloatArray(2)
        do {
            val len = pm.length
            if (len < 1e-3f) continue
            val n = max(12, ceil(len / 0.012f).toInt())
            var x = 0f; var y = 0f
            for (i in 0..n) {
                pm.getPosTan(len * i / n, pos, null)
                if (i > 0) {
                    out.add(x, y, pos[0], pos[1]); out.add(0f, 0f, (i - 1f) / n, i.toFloat() / n)
                    out.add(0f, 0f, 1f, 0f); out.add(0f, 0f, 1f, 0f); out.add(0f, 0f, 0f, 0f)
                }
                x = pos[0]; y = pos[1]
            }
        } while (pm.nextContour())
        return out.toArray()
    }

    /** One coverage texture per glyph, the size of its atlas cell. */
    fun mask(w: Int, h: Int, capPx: Int): IntArray {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8)
        val canvas = Canvas(bmp)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        val m = Matrix().apply { setValues(floatArrayOf(capPx.toFloat(), 0f, GlyphAtlas.PAD * capPx, 0f, capPx.toFloat(), GlyphAtlas.PAD * capPx, 0f, 0f, 1f)) }
        val out = IntArray(GlyphAtlas.CHARS.length)
        val buf = Gl.direct(bmp.rowBytes * h)
        for ((i, c) in GlyphAtlas.CHARS.withIndex()) {
            bmp.eraseColor(0)
            val p = path(c)
            p.transform(m)      // row 0 of the bitmap = bottom of the cell, as GL wants it
            canvas.drawPath(p, fill)
            buf.position(0)
            bmp.copyPixelsToBuffer(buf)
            buf.position(0)
            GLES30.glPixelStorei(GLES30.GL_UNPACK_ROW_LENGTH, bmp.rowBytes)
            out[i] = Gl.dataTexture(w, h, GLES30.GL_R8, GLES30.GL_RED, GLES30.GL_UNSIGNED_BYTE, buf)
            GLES30.glPixelStorei(GLES30.GL_UNPACK_ROW_LENGTH, 0)
        }
        bmp.recycle()
        return out
    }
}

/** A growing float array. */
internal class FloatList {
    private var a = FloatArray(256)
    var size = 0; private set
    operator fun get(i: Int) = a[i]
    private fun room(n: Int) { if (size + n > a.size) a = a.copyOf(max(a.size * 2, size + n)) }
    fun add(x: Float, y: Float) { room(2); a[size++] = x; a[size++] = y }
    fun add(x: Float, y: Float, z: Float, w: Float) { room(4); a[size++] = x; a[size++] = y; a[size++] = z; a[size++] = w }
    fun toArray(): FloatArray = a.copyOf(size)
}
