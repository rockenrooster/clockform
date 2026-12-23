package dev.clockform.clock.ui

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.util.LruCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import dev.clockform.clock.core.StyleId
import dev.clockform.clock.styles.Skin
import dev.clockform.clock.styles.Style
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * What a world's controls are made of. Everything is drawn from three numbers that may move freely: how far a control
 * is pressed, how far it is switched on, and the light on it. Sizes come from the DrawScope.
 */
abstract class Material {
    /** Corner radius of a control [h] px high. */
    open fun DrawScope.corner(h: Float): Float = h / 2f
    /** How a control answers a finger: it shrinks to this scale and sinks by this many dp. */
    open val shrink = 0.955f
    open val sink = 0f
    /** Line weight and ends of the icons, in 24ths of their size. */
    open val line = 1.6f
    open val cap = StrokeCap.Round

    /** A control's body. [on] 0..1 = switched on or the main action. */
    abstract fun DrawScope.plate(ui: Ui, r: Float, press: Float, on: Float)
    /** A sheet that holds controls. [top] = only its upper corners are round. */
    abstract fun DrawScope.sheet(ui: Ui, r: Float)
    /** The recess something slides in; [fill] 0..1 of it is lit from the left. */
    abstract fun DrawScope.groove(ui: Ui, r: Float, fill: Float)
    /** The recess behind several choices, a dial or a line of text: quiet enough to read on. */
    open fun DrawScope.bed(ui: Ui, r: Float) = groove(ui, r, 0f)
    /** What slides in a groove. */
    abstract fun DrawScope.knob(ui: Ui, c: Offset, r: Float, press: Float, on: Float)
    /** The mark under the current mode in the dock, centred on [x]. */
    abstract fun DrawScope.mark(ui: Ui, x: Float, w: Float)
    /** The pointer of a tape dial. */
    open fun DrawScope.pointer(ui: Ui, x: Float) {
        drawLine(ui.accent.copy(alpha = 0.25f), Offset(x, 0f), Offset(x, size.height), 6f * density, StrokeCap.Round)
        drawLine(ui.accent, Offset(x, size.height * 0.06f), Offset(x, size.height * 0.94f), 2.2f * density, StrokeCap.Round)
    }
    open fun ink(ui: Ui, on: Float): Color = lerp(ui.ink, ui.onAccent, on)
    /** Lines shine. */
    open val glows = false
    /** Even round things have corners. */
    open val angular = false
    /** Space between a control's edge and what surrounds it, for shadows and glows, dp. */
    open val bleed = 10f

    companion object {
        fun of(s: Style): Material = when (s.skin) {
            Skin.GLASS -> if (s.id == StyleId.PRISM) Crystal else Glass
            Skin.METAL -> Metal
            Skin.INK -> InkOnPaper
            Skin.FLAP -> Flap
            Skin.POSTER -> Poster
            Skin.NEON -> Neon
            Skin.PAPER -> Card
            Skin.CLAY -> Clay
        }
    }
}

internal fun white(a: Float) = Color(1f, 1f, 1f, a.coerceIn(0f, 1f))
internal fun black(a: Float) = Color(0f, 0f, 0f, a.coerceIn(0f, 1f))
internal fun Color.lighter(t: Float) = lerp(this.copy(alpha = 1f), Color.White, t).copy(alpha = alpha)
internal fun Color.darker(t: Float) = lerp(this.copy(alpha = 1f), Color.Black, t).copy(alpha = alpha)

private val soft = Paint(Paint.ANTI_ALIAS_FLAG)

/** A blurred rounded rectangle under the current size: shadows, glows. */
internal fun DrawScope.haze(color: Color, blur: Float, r: Float, dy: Float = 0f, grow: Float = 0f, at: Rect = Rect(Offset.Zero, size)) {
    if (color.alpha <= 0.003f) return
    drawIntoCanvas {
        soft.color = color.toArgb()
        soft.maskFilter = blurOf(blur)
        it.nativeCanvas.drawRoundRect(RectF(at.left - grow, at.top - grow + dy, at.right + grow, at.bottom + grow + dy), r + grow, r + grow, soft)
        soft.maskFilter = null
    }
}
private val blurs = LruCache<Int, BlurMaskFilter>(24)
private fun blurOf(px: Float): BlurMaskFilter { val k = (px * 2f).toInt().coerceAtLeast(1); return blurs.get(k) ?: BlurMaskFilter(k / 2f, BlurMaskFilter.Blur.NORMAL).also { blurs.put(k, it) } }

/** Small tiling textures, made once: brushed steel, paper fibre. */
internal object Grain {
    private fun tile(w: Int, h: Int, f: (Int, Int) -> Int): ShaderBrush {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        for (y in 0 until h) for (x in 0 until w) { val v = f(x, y); b.setPixel(x, y, if (v >= 0) (v shl 24) or 0xFFFFFF else (-v) shl 24) }
        return ShaderBrush(ImageShader(b.asImageBitmap(), TileMode.Repeated, TileMode.Repeated))
    }
    private val rnd = java.util.Random(11)
    val brushed: ShaderBrush by lazy {
        val rows = IntArray(128) { ((rnd.nextGaussian() * 11).toInt()).coerceIn(-28, 28) }
        tile(8, 128) { _, y -> rows[y] }
    }
    val fibre: ShaderBrush by lazy {
        val n = Array(96) { IntArray(96) { (rnd.nextGaussian() * 7).toInt().coerceIn(-18, 18) } }
        tile(96, 96) { x, y -> (n[y][x] * 2 + n[y][(x + 1) % 96] * 2 + n[(y + 1) % 96][x]) / 4 }
    }
}

private fun DrawScope.rr(r: Float) = CornerRadius(r, r)
private fun DrawScope.rim(brush: Brush, r: Float, w: Float, inset: Float = 0f, a: Float = 1f) {
    val o = inset + w / 2f
    if (size.width <= 2 * o || size.height <= 2 * o) return
    drawRoundRect(brush, Offset(o, o), Size(size.width - 2 * o, size.height - 2 * o), rr((r - o).coerceAtLeast(0f)), a, Stroke(w))
}

// ---------------------------------------------------------------- GLASS

/** Dark glass with a lit rim; switched on, it fills with the world's light. */
private object Glass : Material() {
    override fun DrawScope.plate(ui: Ui, r: Float, press: Float, on: Float) {
        haze(ui.accent.copy(alpha = 0.42f * on + 0.22f * press), 14f * density, r, grow = 1f * density)
        drawRoundRect(ui.panel.copy(alpha = (ui.panel.alpha * 0.78f + 0.1f * press).coerceIn(0f, 1f)), cornerRadius = rr(r))
        if (on > 0f) drawRoundRect(Brush.verticalGradient(listOf(ui.accent.lighter(0.28f), ui.accent, ui.accent.darker(0.14f))), cornerRadius = rr(r), alpha = on)
        drawRoundRect(Brush.verticalGradient(0f to white(0.20f + 0.16f * press), 0.46f to white(0.045f), 0.54f to white(0f), 1f to white(0.07f + 0.10f * press)), cornerRadius = rr(r))
        rim(Brush.linearGradient(listOf(white(0.62f + 0.3f * press), white(0.10f), ui.accent.copy(alpha = 0.55f)), Offset.Zero, Offset(size.width, size.height)), r, 1f * density)
    }
    override fun DrawScope.sheet(ui: Ui, r: Float) {
        haze(black(0.55f), 26f * density, r, dy = 6f * density)
        drawRoundRect(ui.panel.copy(alpha = 0.93f), cornerRadius = rr(r))
        drawRoundRect(Brush.radialGradient(listOf(ui.accent.copy(alpha = 0.16f), Color.Transparent), Offset(size.width * 0.5f, 0f), size.width * 0.8f), cornerRadius = rr(r))
        rim(Brush.verticalGradient(0f to white(0.5f), 0.12f to white(0.12f), 1f to white(0.04f)), r, 1f * density)
    }
    override fun DrawScope.groove(ui: Ui, r: Float, fill: Float) {
        drawRoundRect(black(0.42f), cornerRadius = rr(r))
        if (fill > 0f) clipRect(right = size.width * fill) { drawRoundRect(Brush.horizontalGradient(listOf(ui.accent.copy(alpha = 0.55f), ui.accent.lighter(0.15f)), endX = size.width * fill), cornerRadius = rr(r)) }
        rim(Brush.verticalGradient(listOf(black(0.6f), white(0.26f))), r, 1f * density)
    }
    override fun DrawScope.knob(ui: Ui, c: Offset, r: Float, press: Float, on: Float) {
        drawCircle(Brush.radialGradient(listOf(ui.accent.copy(alpha = 0.55f * on + 0.35f * press), Color.Transparent), c, r * 2.3f), r * 2.3f, c)
        drawCircle(Brush.radialGradient(listOf(Color.White, lerp(ui.ink, ui.accent, 0.25f * on)), c + Offset(-r * 0.3f, -r * 0.4f), r * 1.5f), r, c)
        drawCircle(white(0.9f), r - 0.5f * density, c, style = Stroke(1f * density))
    }
    override fun DrawScope.mark(ui: Ui, x: Float, w: Float) {
        val y = size.height - 5f * density
        drawCircle(Brush.radialGradient(listOf(ui.accent.copy(alpha = 0.55f), Color.Transparent), Offset(x, y), w), w, Offset(x, y))
        drawLine(ui.accent.lighter(0.4f), Offset(x - w * 0.32f, y), Offset(x + w * 0.32f, y), 2.4f * density, StrokeCap.Round)
    }
}

/** Clear cut crystal in daylight: white, with the spectrum along its edge. */
private object Crystal : Material() {
    private val spectrum = listOf(Color(0xFFFF4D5E), Color(0xFFFFB648), Color(0xFF7BE07A), Color(0xFF43C9F2), Color(0xFF5B6BF5), Color(0xFFC45CF0), Color(0xFFFF4D5E))
    override fun DrawScope.corner(h: Float) = min(h / 2f, 18f * density)
    override fun DrawScope.plate(ui: Ui, r: Float, press: Float, on: Float) {
        haze(ui.ink.copy(alpha = 0.20f - 0.10f * press), 10f * density, r, dy = (5f - 3f * press) * density)
        drawRoundRect(ui.panel.copy(alpha = 0.90f), cornerRadius = rr(r))
        if (on > 0f) drawRoundRect(Brush.linearGradient(listOf(ui.accent.lighter(0.22f), ui.accent, ui.accent.darker(0.1f))), cornerRadius = rr(r), alpha = on)
        drawRoundRect(Brush.linearGradient(0f to white(0.9f * (1f - 0.6f * on)), 0.35f to white(0.1f), 0.36f to white(0.45f * (1f - 0.6f * on)), 1f to white(0f)), cornerRadius = rr(r))
        rim(Brush.sweepGradient(spectrum), r, (1.4f + 1.2f * press) * density, a = 0.85f)
        rim(Brush.verticalGradient(listOf(white(1f), white(0.2f))), r, 1f * density, 1.4f * density)
    }
    override fun DrawScope.sheet(ui: Ui, r: Float) {
        haze(ui.ink.copy(alpha = 0.28f), 26f * density, r, dy = 4f * density)
        drawRoundRect(ui.panel.copy(alpha = 0.965f), cornerRadius = rr(r))
        rim(Brush.sweepGradient(spectrum), r, 1.6f * density, a = 0.7f)
    }
    override fun DrawScope.groove(ui: Ui, r: Float, fill: Float) {
        drawRoundRect(ui.ink.copy(alpha = 0.10f), cornerRadius = rr(r))
        if (fill > 0f) clipRect(right = size.width * fill) { drawRoundRect(Brush.horizontalGradient(spectrum.drop(1), endX = size.width), cornerRadius = rr(r)) }
        rim(Brush.verticalGradient(listOf(ui.ink.copy(alpha = 0.28f), white(0.9f))), r, 1f * density)
    }
    override fun DrawScope.knob(ui: Ui, c: Offset, r: Float, press: Float, on: Float) {
        haze(ui.ink.copy(alpha = 0.35f), 5f * density, r, dy = 2f * density, at = Rect(c, r))
        drawCircle(Color.White, r, c)
        drawCircle(Brush.sweepGradient(spectrum, c), r - 1.2f * density, c, style = Stroke((2f + press) * density))
    }
    override fun DrawScope.mark(ui: Ui, x: Float, w: Float) {
        val y = size.height - 5f * density
        drawLine(Brush.horizontalGradient(spectrum, x - w * 0.4f, x + w * 0.4f), Offset(x - w * 0.38f, y), Offset(x + w * 0.38f, y), 3f * density, StrokeCap.Round)
    }
}

// ---------------------------------------------------------------- METAL

/** Turned and brushed metal in the world's own colour; the lit side changes when it is pressed. */
private object Metal : Material() {
    override val line = 1.8f
    override fun DrawScope.corner(h: Float) = min(h / 2f, 26f * density)
    override fun DrawScope.plate(ui: Ui, r: Float, press: Float, on: Float) {
        haze(black(0.65f - 0.3f * press), 9f * density, r, dy = (4f - 3f * press) * density)
        haze(ui.accent.copy(alpha = 0.40f * on), 14f * density, r)
        val body = lerp(ui.base, ui.accent, 0.10f)
        drawRoundRect(Brush.verticalGradient(listOf(body.lighter(0.20f - 0.12f * press), body.lighter(0.05f), body.darker(0.25f))), cornerRadius = rr(r))
        if (on > 0f) drawRoundRect(Brush.verticalGradient(0f to ui.accent.lighter(0.42f), 0.45f to ui.accent, 0.55f to ui.accent.darker(0.16f), 1f to ui.accent.darker(0.02f)), cornerRadius = rr(r), alpha = on)
        drawRoundRect(Grain.brushed, cornerRadius = rr(r), alpha = 0.9f)
        val hi = ui.accent.lighter(0.55f); val lo = ui.accent.darker(0.62f)
        rim(Brush.verticalGradient(listOf(lerp(hi, lo, press), ui.accent.darker(0.2f), lerp(lo, hi, press))), r, 1.7f * density)
        rim(Brush.verticalGradient(listOf(black(0.55f), white(0.10f))), r, 1f * density, 1.7f * density)
    }
    override fun DrawScope.sheet(ui: Ui, r: Float) {
        haze(black(0.7f), 24f * density, r, dy = 4f * density)
        val body = lerp(ui.base, ui.accent, 0.045f)
        drawRoundRect(Brush.verticalGradient(listOf(body.lighter(0.09f), body.lighter(0.02f), body.darker(0.2f))), cornerRadius = rr(r))
        drawRoundRect(Grain.brushed, cornerRadius = rr(r), alpha = 0.55f)
        rim(Brush.linearGradient(listOf(ui.accent.lighter(0.5f), ui.accent.darker(0.55f), ui.accent.lighter(0.15f)), Offset.Zero, Offset(size.width, size.height * 0.5f)), r, 1.6f * density)
    }
    override fun DrawScope.groove(ui: Ui, r: Float, fill: Float) {
        drawRoundRect(Brush.verticalGradient(listOf(black(0.85f), ui.base.lighter(0.08f))), cornerRadius = rr(r))
        if (fill > 0f) clipRect(right = size.width * fill) { drawRoundRect(Brush.verticalGradient(listOf(ui.accent.darker(0.35f), ui.accent.lighter(0.2f), ui.accent.darker(0.15f))), cornerRadius = rr(r)) }
        rim(Brush.verticalGradient(listOf(black(0.9f), ui.accent.copy(alpha = 0.55f))), r, 1.2f * density)
    }
    override fun DrawScope.knob(ui: Ui, c: Offset, r: Float, press: Float, on: Float) {
        haze(black(0.75f), 5f * density, r, dy = 2.5f * density, at = Rect(c, r))
        // Turned on the lathe: the light runs round the face.
        val m = lerp(ui.accent, Color(0xFFC9CCD2), 0.35f)
        val a = m.lighter(0.55f); val b = m.darker(0.45f)
        drawCircle(Brush.sweepGradient(listOf(a, b, a, m, a, b, m, a), c), r, c)
        drawCircle(Brush.linearGradient(listOf(m.lighter(0.6f), m.darker(0.6f)), c - Offset(0f, r), c + Offset(0f, r)), r - 0.8f * density, c, style = Stroke(1.6f * density))
        drawCircle(lerp(black(0.65f), ui.accent.lighter(0.4f), on), r * 0.16f, c)
    }
    override fun DrawScope.mark(ui: Ui, x: Float, w: Float) {
        val y = size.height - 6f * density; val h = 3.4f * density
        val p = Path().apply { moveTo(x - h * 1.5f, y); lineTo(x, y - h); lineTo(x + h * 1.5f, y); lineTo(x, y + h); close() }
        haze(ui.accent.copy(alpha = 0.6f), 6f * density, h, at = Rect(Offset(x, y), h * 1.2f))
        drawPath(p, Brush.verticalGradient(listOf(ui.accent.lighter(0.6f), ui.accent.darker(0.3f)), y - h, y + h))
        drawLine(Brush.horizontalGradient(listOf(Color.Transparent, ui.accent, Color.Transparent), x - w * 0.5f, x + w * 0.5f), Offset(x - w * 0.5f, y), Offset(x + w * 0.5f, y), 1f * density)
    }
}

// ---------------------------------------------------------------- INK

/** Drawn with a brush on the paper: no line is quite straight, a filled shape is one wet stroke, the main action a seal. */
private object InkOnPaper : Material() {
    override val line = 2f
    override val shrink = 0.94f
    override fun DrawScope.corner(h: Float) = min(h / 2f, 16f * density)
    private val outlines = LruCache<Long, Array<Path>>(48)

    /** A rounded rectangle as a hand draws it: the outer and the inner edge wander separately. */
    private fun DrawScope.outline(r: Float): Array<Path> {
        val key = size.width.toInt().toLong() * 100_003L + size.height.toInt() * 31L + r.toInt()
        return outlines.get(key) ?: Array(2) { k ->
            val rnd = java.util.Random(key + k)
            val base = Path().apply { addRoundRect(RoundRect(0f, 0f, size.width, size.height, rr(r))) }
            val m = androidx.compose.ui.graphics.PathMeasure().apply { setPath(base, true) }
            val n = (m.length / (7f * density)).toInt().coerceIn(16, 220)
            val c = Offset(size.width / 2f, size.height / 2f)
            var w = 0f
            Path().apply {
                for (i in 0..n) {
                    val u = i / n.toFloat()
                    val p = m.getPosition(m.length * (u % 1f)); val nrm = m.getTangent(m.length * (u % 1f)).let { Offset(-it.y, it.x) }
                    w = w * 0.72f + (rnd.nextGaussian().toFloat() * 0.45f)
                    // The brush starts loaded and lifts at the end.
                    val body = (0.4f + 1.0f * (1f - u) * (1f - u) + 0.35f * sin(u * PI.toFloat() * 5f)) * density
                    val q = p + nrm * (w * density * 0.55f + if (k == 0) -body * 0.7f else body * 0.7f)
                    val o = if (u >= 0.995f && i == n) q + (c - q) * 0.02f else q
                    if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y)
                }
                close()
            }
        }.also { outlines.put(key, it) }
    }

    override fun DrawScope.plate(ui: Ui, r: Float, press: Float, on: Float) {
        val (out, inn) = outline(r)
        drawPath(out, ui.panel.copy(alpha = 0.86f * (1f - on)))
        if (on > 0f) {
            drawPath(out, lerp(ui.accent, ui.ink, 0.12f * press), alpha = on)
            clipPath(out) { drawRect(Grain.fibre, alpha = 0.9f * on) }
        }
        val ring = Path().apply { fillType = androidx.compose.ui.graphics.PathFillType.EvenOdd; addPath(out); addPath(inn) }
        drawPath(ring, ui.ink.copy(alpha = 0.92f * (1f - on)))
        if (press > 0f) drawPath(out, ui.ink.copy(alpha = 0.16f * press))
    }
    override fun DrawScope.sheet(ui: Ui, r: Float) {
        haze(ui.ink.copy(alpha = 0.30f), 22f * density, r, dy = 3f * density)
        drawRoundRect(ui.panel.copy(alpha = 0.985f), cornerRadius = rr(r))
        drawRoundRect(Grain.fibre, cornerRadius = rr(r))
        drawLine(ui.ink.copy(alpha = 0.85f), Offset(r, 1f * density), Offset(size.width - r, 2.2f * density), 1.8f * density, StrokeCap.Round)
    }
    override fun DrawScope.groove(ui: Ui, r: Float, fill: Float) {
        val y = size.height / 2f
        drawLine(ui.ink.copy(alpha = 0.32f), Offset(0f, y), Offset(size.width, y + 0.6f * density), 1.6f * density, StrokeCap.Round)
        if (fill > 0f) {
            val x = size.width * fill; val h = min(size.height * 0.36f, 5f * density)
            val p = Path().apply { moveTo(0f, y - h * 0.4f); cubicTo(x * 0.3f, y - h, x * 0.7f, y - h * 0.8f, x, y - h * 0.15f); cubicTo(x * 0.7f, y + h * 0.7f, x * 0.3f, y + h, 0f, y + h * 0.5f); close() }
            drawPath(p, ui.ink)
        }
    }
    override fun DrawScope.bed(ui: Ui, r: Float) { val out = outline(r)[0]; drawPath(out, ui.ink.copy(alpha = 0.075f)); drawPath(out, ui.ink.copy(alpha = 0.50f), style = Stroke(1.1f * density)) }
    override fun DrawScope.knob(ui: Ui, c: Offset, r: Float, press: Float, on: Float) {
        val s = r * (0.92f + 0.12f * press)
        val p = Path().apply {
            for (i in 0..28) { val a = i / 28f * 2f * PI.toFloat(); val q = s * (1f + 0.045f * sin(a * 3f + 0.7f) + 0.03f * sin(a * 7f)); val o = c + Offset(cos(a) * q, sin(a) * q); if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) }
            close()
        }
        drawPath(p, lerp(ui.ink, ui.accent, on))
        drawCircle(ui.panel.copy(alpha = 0.35f), s * 0.24f, c + Offset(-s * 0.3f, -s * 0.32f))
    }
    override fun DrawScope.mark(ui: Ui, x: Float, w: Float) {
        val y = size.height - 6f * density; val h = 3.2f * density; val e = w * 0.36f
        val p = Path().apply { moveTo(x - e, y); cubicTo(x - e * 0.4f, y - h, x + e * 0.4f, y - h * 0.6f, x + e, y - h * 0.4f); cubicTo(x + e * 0.4f, y + h * 0.5f, x - e * 0.4f, y + h, x - e, y); close() }
        drawPath(p, ui.accent)
    }
}

// ---------------------------------------------------------------- FLAP

/** Leaves of a departure board: matt black, split across the middle, hinged at the sides. */
private object Flap : Material() {
    override val line = 2f
    override val angular = true
    override val shrink = 0.97f
    override fun DrawScope.corner(h: Float) = 5f * density
    override fun DrawScope.plate(ui: Ui, r: Float, press: Float, on: Float) {
        haze(black(0.7f), 6f * density, r, dy = 3f * density)
        val top = lerp(ui.panel.copy(alpha = 1f).lighter(0.16f), ui.accent.lighter(0.12f), on); val bottom = lerp(ui.panel.copy(alpha = 1f).lighter(0.07f), ui.accent.darker(0.06f), on)
        val m = size.height / 2f
        drawRoundRect(bottom, cornerRadius = rr(r))
        // The upper leaf falls a little way when it is pressed.
        clipRect(bottom = m) { drawRoundRect(Brush.verticalGradient(listOf(top.darker(0.35f * press), top.darker(0.10f + 0.5f * press)), 0f, m), cornerRadius = rr(r)) }
        // On something small the slit would strike its words out: there it is only a change of shade.
        val slit = if (size.height < 62f * density) 0.34f else 1f
        clipRect(top = m) { drawRoundRect(Brush.verticalGradient(listOf(black((0.34f + 0.3f * press) * (0.4f + 0.6f * slit)), black(0f)), m, m + size.height * (0.16f + 0.2f * press)), cornerRadius = rr(r)) }
        drawLine(black(0.9f * slit), Offset(0f, m), Offset(size.width, m), (0.8f + 0.8f * slit) * density)
        drawLine(white(0.10f * slit), Offset(0f, m + 1.3f * density), Offset(size.width, m + 1.3f * density), 0.8f * density)
        val k = 3f * density
        for (x in floatArrayOf(0f, size.width - k)) drawRect(ui.dim.copy(alpha = 0.55f), Offset(x, m - k * 1.2f), Size(k, k * 2.4f))
        drawLine(white(0.22f), Offset(r, 0.6f * density), Offset(size.width - r, 0.6f * density), 1f * density)
    }
    override fun DrawScope.sheet(ui: Ui, r: Float) {
        haze(black(0.75f), 22f * density, r, dy = 4f * density)
        val c = ui.panel.copy(alpha = 1f)
        drawRoundRect(Brush.verticalGradient(listOf(c.lighter(0.05f), c.darker(0.25f))), cornerRadius = rr(8f * density))
        drawRoundRect(Grain.fibre, cornerRadius = rr(8f * density), alpha = 0.5f)
        rim(Brush.verticalGradient(listOf(white(0.26f), white(0.04f))), 8f * density, 1f * density)
        drawRect(ui.accent, Offset(0f, 10f * density), Size(3f * density, 26f * density))
    }
    override fun DrawScope.groove(ui: Ui, r: Float, fill: Float) {
        drawRoundRect(black(0.75f), cornerRadius = rr(3f * density))
        // A row of little leaves turned to yellow.
        val n = (size.width / (9f * density)).toInt().coerceAtLeast(2); val w = size.width / n; val g = 1.2f * density
        for (i in 0 until n) { val lit = ((fill * n) - i).coerceIn(0f, 1f); drawRect(lerp(white(0.10f), ui.accent, lit), Offset(i * w + g / 2, size.height * 0.2f), Size(w - g, size.height * 0.6f)) }
    }
    override fun DrawScope.bed(ui: Ui, r: Float) { val k = 5f * density; drawRoundRect(black(0.62f), cornerRadius = rr(k)); drawRoundRect(Brush.verticalGradient(listOf(black(0.6f), black(0f)), 0f, 7f * density), cornerRadius = rr(k)); rim(Brush.verticalGradient(listOf(black(0.8f), white(0.16f))), k, 1f * density) }
    override fun DrawScope.knob(ui: Ui, c: Offset, r: Float, press: Float, on: Float) {
        val h = r * 1.0f; val w = r * 0.82f
        haze(black(0.8f), 4f * density, 3f * density, dy = 2f * density, at = Rect(c.x - w, c.y - h, c.x + w, c.y + h))
        val body = lerp(Color(0xFFE9E4D6), ui.accent, on)
        drawRoundRect(body, Offset(c.x - w, c.y - h), Size(2 * w, 2 * h), rr(3f * density))
        drawRect(Brush.verticalGradient(listOf(black(0.30f), black(0f)), c.y, c.y + h * 0.7f), Offset(c.x - w, c.y), Size(2 * w, h * 0.7f))
        drawLine(black(0.8f), Offset(c.x - w, c.y), Offset(c.x + w, c.y), 1.4f * density)
    }
    override fun DrawScope.mark(ui: Ui, x: Float, w: Float) = drawRect(ui.accent, Offset(x - w * 0.36f, size.height - 6f * density), Size(w * 0.72f, 3f * density))
    override fun DrawScope.pointer(ui: Ui, x: Float) {
        val a = 6f * density
        drawLine(ui.accent, Offset(x, 0f), Offset(x, size.height), 2f * density)
        for (s in 0..1) { val y = if (s == 0) 0f else size.height; val d = if (s == 0) 1f else -1f; drawPath(Path().apply { moveTo(x - a, y); lineTo(x + a, y); lineTo(x, y + d * a); close() }, ui.accent) }
    }
}

// ---------------------------------------------------------------- POSTER

/** Flat colour and a black line; pressing it closes the gap to its own shadow. */
private object Poster : Material() {
    override val line = 2.8f
    override val angular = true
    override val cap = StrokeCap.Butt
    override val shrink = 1f
    override val sink = 4f
    private val blue = Color(0xFF1F4E9E); private val yellow = Color(0xFFF2B91D)
    override fun DrawScope.corner(h: Float) = 0f
    override fun DrawScope.plate(ui: Ui, r: Float, press: Float, on: Float) {
        val d = 4f * density
        // The control itself moves by [sink]; its shadow stays where it was.
        translate(d * (1f - press), d * (1f - press)) { drawRoundRect(ui.ink, cornerRadius = rr(r)) }
        drawRoundRect(lerp(ui.panel, ui.accent, on), cornerRadius = rr(r))
        if (press > 0f) drawRoundRect(yellow.copy(alpha = 0.9f * press * (1f - on)), cornerRadius = rr(r))
        drawRoundRect(ui.ink, Offset(d * 0.28f, d * 0.28f), Size(size.width - d * 0.56f, size.height - d * 0.56f), rr(r), style = Stroke(d * 0.56f))
    }
    override fun DrawScope.sheet(ui: Ui, r: Float) {
        drawRect(ui.panel.copy(alpha = 1f))
        drawRect(Grain.fibre, alpha = 0.6f)
        drawRect(ui.ink, size = Size(size.width, 5f * density))
        val s = 22f * density
        drawRect(ui.accent, Offset(size.width - 3 * s, 5f * density), Size(s, s)); drawRect(yellow, Offset(size.width - 2 * s, 5f * density), Size(s, s)); drawRect(blue, Offset(size.width - s, 5f * density), Size(s, s))
    }
    override fun DrawScope.groove(ui: Ui, r: Float, fill: Float) {
        val w = 2.2f * density
        if (fill > 0f) drawRect(blue, size = Size(size.width * fill, size.height))
        drawRect(ui.ink, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), style = Stroke(w))
    }
    override fun DrawScope.knob(ui: Ui, c: Offset, r: Float, press: Float, on: Float) {
        drawCircle(lerp(lerp(ui.panel, ui.accent, on), yellow, press * 0.8f), r, c)
        drawCircle(ui.ink, r - 1.2f * density, c, style = Stroke(2.4f * density))
    }
    override fun DrawScope.mark(ui: Ui, x: Float, w: Float) = drawRect(ui.accent, Offset(x - w * 0.42f, size.height - 8f * density), Size(w * 0.84f, 6f * density))
    override fun DrawScope.pointer(ui: Ui, x: Float) {
        drawRect(ui.accent, Offset(x - 2f * density, 0f), Size(4f * density, size.height))
        drawCircle(ui.accent, 7f * density, Offset(x, 0f))
    }
    override val bleed = 6f
}

// ---------------------------------------------------------------- NEON

/** Bent tubes on black glass: dim until touched, burning when on. */
private object Neon : Material() {
    override val line = 1.7f
    override val glows = true
    override fun DrawScope.corner(h: Float) = min(h / 2f, 22f * density)
    private fun DrawScope.tube(ui: Ui, r: Float, power: Float, c: Color = ui.accent) {
        val i = 3f * density
        val o = Offset(i, i); val s = Size(size.width - 2 * i, size.height - 2 * i); val k = rr((r - i).coerceAtLeast(0f))
        drawRoundRect(c.copy(alpha = 0.16f * power), o, s, k, Stroke(9f * density))
        drawRoundRect(c.copy(alpha = 0.34f * power), o, s, k, Stroke(5f * density))
        drawRoundRect(c.copy(alpha = 0.35f + 0.6f * power), o, s, k, Stroke(2.4f * density))
        drawRoundRect(white(0.90f * power), o, s, k, Stroke(1f * density))
    }
    override fun DrawScope.plate(ui: Ui, r: Float, press: Float, on: Float) {
        drawRoundRect(ui.panel.copy(alpha = 0.80f), cornerRadius = rr(r))
        val power = (0.38f + 0.62f * maxOf(on, press)).coerceIn(0f, 1f)
        if (on > 0f || press > 0f) drawRoundRect(Brush.radialGradient(listOf(ui.accent.copy(alpha = 0.55f * on + 0.3f * press), ui.accent.copy(alpha = 0.10f * on)), center, size.maxDimension * 0.6f), cornerRadius = rr(r))
        haze(ui.accent.copy(alpha = 0.30f * power), 12f * density, r)
        tube(ui, r, power)
    }
    override fun ink(ui: Ui, on: Float): Color = lerp(ui.ink, Color.White, on)
    override fun DrawScope.sheet(ui: Ui, r: Float) {
        haze(ui.accent.copy(alpha = 0.30f), 22f * density, r)
        drawRoundRect(ui.panel.copy(alpha = 0.955f), cornerRadius = rr(r))
        tube(ui, r, 0.75f)
    }
    override fun DrawScope.groove(ui: Ui, r: Float, fill: Float) {
        val y = size.height / 2f
        drawLine(white(0.18f), Offset(0f, y), Offset(size.width, y), 4f * density, StrokeCap.Round)
        if (fill > 0f) { val e = Offset(size.width * fill, y); for ((w, a) in listOf(12f to 0.18f, 7f to 0.35f, 4f to 1f)) drawLine(ui.accent.copy(alpha = a), Offset(0f, y), e, w * density, StrokeCap.Round); drawLine(white(0.9f), Offset(0f, y), e, 1.4f * density, StrokeCap.Round) }
    }
    override fun DrawScope.bed(ui: Ui, r: Float) { drawRoundRect(black(0.5f), cornerRadius = rr(r)); tube(ui, r, 0.12f) }
    override fun DrawScope.knob(ui: Ui, c: Offset, r: Float, press: Float, on: Float) {
        val p = 0.45f + 0.55f * maxOf(on, press); val col = lerp(Color(0xFF59C8FF), ui.accent, on)
        drawCircle(Brush.radialGradient(listOf(col.copy(alpha = 0.6f * p), Color.Transparent), c, r * 2.2f), r * 2.2f, c)
        drawCircle(ui.panel.copy(alpha = 1f), r, c)
        drawCircle(col, r - 1.5f * density, c, style = Stroke(3f * density)); drawCircle(white(0.9f * p), r - 1.5f * density, c, style = Stroke(1.1f * density))
    }
    override fun DrawScope.mark(ui: Ui, x: Float, w: Float) {
        val y = size.height - 6f * density; val e = w * 0.34f
        for ((s, a) in listOf(14f to 0.14f, 8f to 0.30f, 3.4f to 1f)) drawLine(ui.accent.copy(alpha = a), Offset(x - e, y), Offset(x + e, y), s * density, StrokeCap.Round)
        drawLine(Color.White, Offset(x - e, y), Offset(x + e, y), 1.2f * density, StrokeCap.Round)
    }
}

// ---------------------------------------------------------------- PAPER

/** Cut card: it throws a soft shadow, and lies flat when pressed. */
private object Card : Material() {
    override val line = 2f
    override val shrink = 0.98f
    override val sink = 2.5f
    override fun DrawScope.corner(h: Float) = min(h / 2f, 20f * density)
    override fun DrawScope.plate(ui: Ui, r: Float, press: Float, on: Float) {
        val lift = 1f - press
        val shade = if (ui.light > 0.5f) ui.ink else Color.Black
        haze(shade.copy(alpha = 0.16f + 0.10f * lift), (2f + 7f * lift) * density, r, dy = (1f + 5f * lift) * density)
        haze(shade.copy(alpha = 0.22f), 1.5f * density, r, dy = 1f * density)
        val body = ui.panel.copy(alpha = 1f)
        // A second sheet shows under the first.
        translate(0f, 2.2f * density * lift) { drawRoundRect(lerp(body.darker(0.12f), ui.accent.darker(0.22f), 0.35f + 0.65f * on), cornerRadius = rr(r)) }
        drawRoundRect(lerp(body.lighter(if (ui.light > 0.5f) 0f else 0.07f), ui.accent, on), cornerRadius = rr(r))
        drawRoundRect(Grain.fibre, cornerRadius = rr(r), alpha = 0.8f)
        rim(Brush.verticalGradient(listOf(white(0.55f + 0.2f * ui.light), white(0f))), r, 1f * density)
    }
    override fun DrawScope.sheet(ui: Ui, r: Float) {
        val shade = if (ui.light > 0.5f) ui.ink else Color.Black
        haze(shade.copy(alpha = 0.34f), 20f * density, r, dy = -2f * density)
        val body = ui.panel.copy(alpha = 1f)
        translate(0f, -5f * density) { drawRoundRect(lerp(body, ui.accent, 0.72f), cornerRadius = rr(r)) }
        translate(0f, -2.2f * density) { drawRoundRect(lerp(body, ui.accent, 0.35f), cornerRadius = rr(r)) }
        drawRoundRect(body, cornerRadius = rr(r))
        drawRoundRect(Grain.fibre, cornerRadius = rr(r))
        rim(Brush.verticalGradient(0f to white(0.7f), 0.08f to white(0f)), r, 1f * density)
    }
    override fun DrawScope.groove(ui: Ui, r: Float, fill: Float) {
        val shade = if (ui.light > 0.5f) ui.ink else Color.Black
        drawRoundRect(shade.copy(alpha = 0.16f + 0.25f * (1f - ui.light)), cornerRadius = rr(r))
        if (fill > 0f) clipRect(right = size.width * fill) { drawRoundRect(ui.accent, cornerRadius = rr(r)) }
        // Cut out of the sheet: the shadow falls inwards from above.
        drawRoundRect(Brush.verticalGradient(listOf(shade.copy(alpha = 0.32f), Color.Transparent), 0f, 4f * density), cornerRadius = rr(r))
    }
    override fun DrawScope.knob(ui: Ui, c: Offset, r: Float, press: Float, on: Float) {
        haze(black(0.38f), (5f - 2f * press) * density, r, dy = (3f - 1.5f * press) * density, at = Rect(c, r))
        drawCircle(if (ui.light > 0.5f) Color(0xFFFFFDF8) else lerp(ui.ink, ui.accent, 0.12f), r, c)
        drawCircle(lerp(ui.dim, ui.accent, on), r * 0.34f, c)
    }
    override fun DrawScope.mark(ui: Ui, x: Float, w: Float) {
        // A folded paper tab.
        val y = size.height; val e = w * 0.30f; val h = 7f * density
        val p = Path().apply { moveTo(x - e, y); lineTo(x - e * 0.62f, y - h); lineTo(x + e * 0.62f, y - h); lineTo(x + e, y); close() }
        haze(black(0.25f), 3f * density, 2f * density, dy = 1f * density, at = Rect(x - e * 0.7f, y - h, x + e * 0.7f, y))
        drawPath(p, ui.accent)
    }
}

// ---------------------------------------------------------------- CLAY

/** Soft and heavy: light rolls over the shoulder of every control, a finger leaves a dent. */
private object Clay : Material() {
    override val line = 2.4f
    override val shrink = 0.965f
    override fun DrawScope.corner(h: Float) = min(h / 2f, 28f * density)
    override fun DrawScope.plate(ui: Ui, r: Float, press: Float, on: Float) {
        val lift = 1f - press
        haze(ui.ink.copy(alpha = 0.26f * lift + 0.08f), (5f + 9f * lift) * density, r, dy = (2f + 6f * lift) * density)
        haze(white(0.75f * lift), 8f * density, r, dy = -4f * density * lift)
        val body = lerp(ui.panel.copy(alpha = 1f), ui.accent, on)
        drawRoundRect(Brush.linearGradient(listOf(body.lighter(0.30f * lift), body, body.darker(0.13f + 0.05f * press)), Offset.Zero, Offset(size.width * 0.4f, size.height * 1.1f)), cornerRadius = rr(r))
        rim(Brush.verticalGradient(0f to white(0.85f * lift), 0.4f to white(0f), 0.7f to Color.Transparent, 1f to black(0.16f)), r, 2.6f * density)
        if (press > 0f) rim(Brush.verticalGradient(0f to black(0.30f * press), 0.35f to Color.Transparent, 1f to white(0.6f * press)), r, 3.4f * density)
    }
    override fun DrawScope.sheet(ui: Ui, r: Float) {
        haze(ui.ink.copy(alpha = 0.32f), 26f * density, r, dy = 2f * density)
        val body = ui.panel.copy(alpha = 1f)
        drawRoundRect(Brush.verticalGradient(listOf(body.lighter(0.35f), body, body.darker(0.05f))), cornerRadius = rr(r))
        rim(Brush.verticalGradient(0f to white(1f), 0.06f to white(0.2f), 1f to white(0f)), r, 2.4f * density)
    }
    override fun DrawScope.groove(ui: Ui, r: Float, fill: Float) {
        drawRoundRect(ui.ink.copy(alpha = 0.15f), cornerRadius = rr(r))
        if (fill > 0f) clipRect(right = size.width * fill) { drawRoundRect(Brush.verticalGradient(listOf(ui.accent.lighter(0.22f), ui.accent, ui.accent.darker(0.1f))), cornerRadius = rr(r)) }
        rim(Brush.verticalGradient(0f to ui.ink.copy(alpha = 0.32f), 0.5f to Color.Transparent, 1f to white(0.9f)), r, 1.8f * density)
    }
    override fun DrawScope.knob(ui: Ui, c: Offset, r: Float, press: Float, on: Float) {
        haze(ui.ink.copy(alpha = 0.45f - 0.15f * press), (6f - 2f * press) * density, r, dy = (4f - 2f * press) * density, at = Rect(c, r))
        val body = lerp(Color.White, ui.panel.copy(alpha = 1f), 0.25f)
        drawCircle(Brush.radialGradient(listOf(Color.White, body, body.darker(0.18f)), c + Offset(-r * 0.35f, -r * 0.45f), r * 1.9f), r, c)
        if (on > 0f) drawCircle(ui.accent, r * 0.30f, c, alpha = on)
    }
    override fun DrawScope.mark(ui: Ui, x: Float, w: Float) {
        val c = Offset(x, size.height - 7f * density); val r = 4.4f * density
        haze(ui.ink.copy(alpha = 0.35f), 3f * density, r, dy = 2f * density, at = Rect(c, r))
        drawCircle(Brush.radialGradient(listOf(ui.accent.lighter(0.5f), ui.accent, ui.accent.darker(0.2f)), c + Offset(-r * 0.4f, -r * 0.4f), r * 1.8f), r, c)
    }
}
