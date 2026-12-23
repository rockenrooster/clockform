package dev.clockform.clock.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Icons are drawn, not stored, so that they can move: most take a number that turns a hand, a lid or play into pause. */
enum class Icon {
    CLOCK, ALARM, TIMER, STOPWATCH, MOON, TUNE, PLUS, MINUS, PLAY, STOP, RESET, FLAG, SHARE, TRASH, GLOBE, CHECK, DOWN, RIGHT, HEART,
    SOUND, VIBRATE, SUN, SHAKE, SUM, REPEAT, SKIP, NOTE, GET, GRID, SEARCH, SNOOZE, TAG, WAVES, EYE,
}

/** Draws on a 24 x 24 grid with the material's own line. */
internal class Pen(private val d: DrawScope, private val u: Float, private val o: Offset, private val c: Color, private val w: Float, private val cap: StrokeCap, private val glow: Color?) {
    private val join = if (cap == StrokeCap.Butt) StrokeJoin.Miter else StrokeJoin.Round
    private fun at(x: Float, y: Float) = Offset(o.x + x * u, o.y + y * u)

    fun stroke(p: Path, k: Float = 1f) {
        if (glow != null) { d.drawPath(p, glow.copy(alpha = 0.22f), style = Stroke(w * u * 4.4f * k, cap = cap, join = join)); d.drawPath(p, glow.copy(alpha = 0.5f), style = Stroke(w * u * 2.2f * k, cap = cap, join = join)) }
        d.drawPath(p, c, style = Stroke(w * u * k, cap = cap, join = join))
    }
    fun line(vararg p: Float) = stroke(path(p, false))
    fun loop(vararg p: Float) = stroke(path(p, true))
    fun solid(vararg p: Float) { val q = path(p, true); if (glow != null) d.drawPath(q, glow.copy(alpha = 0.35f), style = Stroke(w * u * 3f, join = join)); d.drawPath(q, c); if (cap == StrokeCap.Round) d.drawPath(q, c, style = Stroke(1.1f * u, join = StrokeJoin.Round)) }
    fun arc(cx: Float, cy: Float, r: Float, from: Float, sweep: Float, k: Float = 1f) = stroke(Path().apply { arcTo(androidx.compose.ui.geometry.Rect(at(cx - r, cy - r), at(cx + r, cy + r)), from, sweep.coerceIn(-359.9f, 359.9f), true) }, k)
    fun ring(cx: Float, cy: Float, r: Float) = stroke(Path().apply { addOval(androidx.compose.ui.geometry.Rect(at(cx - r, cy - r), at(cx + r, cy + r))) })
    fun dot(cx: Float, cy: Float, r: Float) = d.drawCircle(c, r * u, at(cx, cy))
    /** A hand from (cx, cy), [turn] 0..1 clockwise from noon. */
    fun hand(cx: Float, cy: Float, len: Float, turn: Float) { val a = turn * 2f * PI.toFloat(); line(cx, cy, cx + len * sin(a), cy - len * cos(a)) }
    fun curve(build: Path.((Float, Float) -> Offset) -> Unit) = stroke(Path().apply { build(::at) })
    fun fill(alpha: Float, build: Path.((Float, Float) -> Offset) -> Unit) = d.drawPath(Path().apply { build(::at) }, c.copy(alpha = c.alpha * alpha.coerceIn(0f, 1f)))
    fun turned(deg: Float, cx: Float, cy: Float, f: Pen.() -> Unit) = d.rotate(deg, at(cx, cy)) { f() }
    private fun path(p: FloatArray, close: Boolean) = Path().apply { for (i in p.indices step 2) { val q = at(p[i], p[i + 1]); if (i == 0) moveTo(q.x, q.y) else lineTo(q.x, q.y) }; if (close) close() }
}

private fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t

private val heart: Path.((Float, Float) -> Offset) -> Unit = { a ->
    fun c(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) { val p = a(x1, y1); val q = a(x2, y2); val r = a(x3, y3); cubicTo(p.x, p.y, q.x, q.y, r.x, r.y) }
    val s = a(12f, 19.6f)
    moveTo(s.x, s.y)
    c(2.4f, 13.2f, 2.8f, 5.4f, 7.7f, 4.9f); c(9.7f, 4.7f, 11.2f, 5.8f, 12f, 7.4f)
    c(12.8f, 5.8f, 14.3f, 4.7f, 16.3f, 4.9f); c(21.2f, 5.4f, 21.6f, 13.2f, 12f, 19.6f)
    close()
}

internal fun DrawScope.icon(i: Icon, color: Color, m: Material, t: Float = 0f, box: Size = size, at: Offset = Offset.Zero) {
    val u = minOf(box.width, box.height) / 24f
    val p = Pen(this, u, at + Offset((box.width - 24f * u) / 2f, (box.height - 24f * u) / 2f), color, m.line, m.cap, if (m.glows) color else null)
    with(p) {
        when (i) {
            Icon.CLOCK -> { ring(12f, 12f, 8.6f); hand(12f, 12f, 3.9f, t); hand(12f, 12f, 5.7f, t * 12f) }
            Icon.ALARM -> turned(10f * sin(t * 2f * PI.toFloat() * 3f) * (1f - t), 12f, 13f) { ring(12f, 13f, 6.9f); line(12f, 9.4f, 12f, 13f, 14.6f, 14.8f); line(3.8f, 7.4f, 7f, 4.4f); line(20.2f, 7.4f, 17f, 4.4f); line(7f, 18.4f, 5.6f, 20.2f); line(17f, 18.4f, 18.4f, 20.2f) }
            // t = what is left of it
            Icon.TIMER -> turned(0f, 12f, 12f) {
                line(6f, 3.4f, 18f, 3.4f); line(6f, 20.6f, 18f, 20.6f)
                line(7.4f, 3.4f, 7.4f, 6.4f, 11.1f, 12f, 7.4f, 17.6f, 7.4f, 20.6f); line(16.6f, 3.4f, 16.6f, 6.4f, 12.9f, 12f, 16.6f, 17.6f, 16.6f, 20.6f)
                val h = mix(17.9f, 15.4f, 1f - t); if (t < 0.98f) line(9.6f, 18.4f, 12f, h, 14.4f, 18.4f)
                if (t > 0.05f) line(10.2f - t * 0.9f, 9.2f - t * 2.1f, 13.8f + t * 0.9f, 9.2f - t * 2.1f)
            }
            Icon.STOPWATCH -> { ring(12f, 13.4f, 7.2f); line(10f, 2.9f, 14f, 2.9f); line(12f, 2.9f, 12f, 6.2f); line(17.9f, 6.6f, 19.2f, 5.3f); hand(12f, 13.4f, 4.4f, t) }
            Icon.MOON -> curve { a -> val s = a(19.6f, 14.3f); moveTo(s.x, s.y); val b1 = a(17.9f, 15f); val b2 = a(16.1f, 15.2f); val b3 = a(14.4f, 14.8f); cubicTo(b1.x, b1.y, b2.x, b2.y, b3.x, b3.y); val c1 = a(9.9f, 13.8f); val c2 = a(7.4f, 9.3f); val c3 = a(9.2f, 4.4f); cubicTo(c1.x, c1.y, c2.x, c2.y, c3.x, c3.y); val d1 = a(4.6f, 6f); val d2 = a(2.6f, 11.4f); val d3 = a(5.2f, 15.8f); cubicTo(d1.x, d1.y, d2.x, d2.y, d3.x, d3.y); val e1 = a(8.4f, 21.2f); val e2 = a(16.8f, 21f); cubicTo(e1.x, e1.y, e2.x, e2.y, s.x, s.y); close() }
            Icon.TUNE -> { for (k in 0..2) { val y = 6f + 6f * k; val x = floatArrayOf(mix(15.5f, 9f, t), mix(8.5f, 15.5f, t), mix(14f, 8f, t))[k]; line(4f, y, x - 2.4f, y); line(x + 2.4f, y, 20f, y); ring(x, y, 2.2f) } }
            Icon.PLUS -> turned(45f * t, 12f, 12f) { line(12f, 5f, 12f, 19f); line(5f, 12f, 19f, 12f) }
            Icon.MINUS -> line(5.5f, 12f, 18.5f, 12f)
            // 0 = play, 1 = pause
            Icon.PLAY -> {
                solid(mix(7.6f, 6.6f, t), mix(4.9f, 5.2f, t), mix(13.4f, 10.2f, t), mix(8.4f, 5.2f, t), mix(13.4f, 10.2f, t), mix(15.6f, 18.8f, t), mix(7.6f, 6.6f, t), mix(19.1f, 18.8f, t))
                solid(mix(13.2f, 13.8f, t), mix(8.3f, 5.2f, t), mix(19.2f, 17.4f, t), mix(12f, 5.2f, t), mix(19.2f, 17.4f, t), mix(12f, 18.8f, t), mix(13.2f, 13.8f, t), mix(15.7f, 18.8f, t))
            }
            Icon.STOP -> solid(6.8f, 6.8f, 17.2f, 6.8f, 17.2f, 17.2f, 6.8f, 17.2f)
            Icon.RESET -> turned(-360f * t, 12f, 12f) { arc(12f, 12f, 7.4f, -60f, 300f); line(15.4f, 1.9f, 16f, 5.7f, 12.2f, 6.6f) }
            Icon.FLAG -> { line(6.4f, 3.6f, 6.4f, 20.6f); line(6.4f, 4.6f, 17.8f, 4.6f, 15.2f, 8.7f, 17.8f, 12.8f, 6.4f, 12.8f) }
            Icon.SHARE -> { line(12f, 14.6f, 12f, 3.6f); line(8.2f, 7.2f, 12f, 3.4f, 15.8f, 7.2f); line(7.2f, 10.8f, 5f, 10.8f, 5f, 20.4f, 19f, 20.4f, 19f, 10.8f, 16.8f, 10.8f) }
            Icon.TRASH -> { turned(-16f * t, 5f, 6.6f) { line(4.4f, 6.6f, 19.6f, 6.6f); line(9.4f, 6.4f, 9.4f, 3.8f, 14.6f, 3.8f, 14.6f, 6.4f) }; line(6.4f, 6.8f, 7.4f, 20.4f, 16.6f, 20.4f, 17.6f, 6.8f); line(10.4f, 10.4f, 10.7f, 16.8f); line(13.6f, 10.4f, 13.3f, 16.8f) }
            Icon.GLOBE -> { ring(12f, 12f, 8.4f); line(3.8f, 12f, 20.2f, 12f); curve { a -> val n = a(12f, 3.6f); val s = a(12f, 20.4f); moveTo(n.x, n.y); val q = a(6.2f, 9f); val r = a(6.2f, 15f); cubicTo(q.x, q.y, r.x, r.y, s.x, s.y); val v = a(17.8f, 15f); val w = a(17.8f, 9f); cubicTo(v.x, v.y, w.x, w.y, n.x, n.y) } }
            Icon.CHECK -> line(4.8f, 12.6f, 9.8f, 17.6f, 19.4f, 6.8f)
            Icon.DOWN -> turned(180f * t, 12f, 12f) { line(6f, 9.4f, 12f, 15.2f, 18f, 9.4f) }
            Icon.RIGHT -> line(9.2f, 5.8f, 15.2f, 12f, 9.2f, 18.2f)
            Icon.HEART -> { if (t > 0f) fill(t, heart); curve(heart) }
            Icon.SOUND -> { loop(4f, 9.4f, 7.6f, 9.4f, 12f, 5.4f, 12f, 18.6f, 7.6f, 14.6f, 4f, 14.6f); arc(12.4f, 12f, 3.4f, -48f, 96f); arc(12.4f, 12f, 7f, -48f, 96f) }
            Icon.VIBRATE -> { loop(8.4f, 4.4f, 15.6f, 4.4f, 15.6f, 19.6f, 8.4f, 19.6f); line(5.2f, 8.6f, 5.2f, 15.4f); line(2.4f, 10.4f, 2.4f, 13.6f); line(18.8f, 8.6f, 18.8f, 15.4f); line(21.6f, 10.4f, 21.6f, 13.6f) }
            Icon.SUN -> turned(45f * t, 12f, 12f) { ring(12f, 12f, 3.9f); for (k in 0..7) { val a = k * PI.toFloat() / 4f; line(12f + 6.6f * cos(a), 12f + 6.6f * sin(a), 12f + 9f * cos(a), 12f + 9f * sin(a)) } }
            Icon.SHAKE -> turned(-14f + 28f * t, 12f, 12f) { loop(8.2f, 5f, 15.8f, 5f, 15.8f, 19f, 8.2f, 19f); arc(12f, 12f, 9.6f, -28f, 56f); arc(12f, 12f, 9.6f, 152f, 56f) }
            Icon.SUM -> { line(4.4f, 7f, 10f, 7f); line(7.2f, 4.2f, 7.2f, 9.8f); line(14f, 7f, 19.6f, 7f); line(5.2f, 15f, 9.2f, 19f); line(9.2f, 15f, 5.2f, 19f); line(14f, 15.6f, 19.6f, 15.6f); line(14f, 18.8f, 19.6f, 18.8f) }
            Icon.REPEAT -> { line(5f, 11f, 5f, 7.4f, 18.4f, 7.4f); line(15.6f, 4.2f, 18.8f, 7.4f, 15.6f, 10.6f); line(19f, 13f, 19f, 16.6f, 5.6f, 16.6f); line(8.4f, 13.4f, 5.2f, 16.6f, 8.4f, 19.8f) }
            Icon.SKIP -> { solid(5.4f, 5.8f, 14.4f, 12f, 5.4f, 18.2f); line(18f, 5.6f, 18f, 18.4f) }
            Icon.NOTE -> { line(9.2f, 17.4f, 9.2f, 5.4f, 19f, 3.6f, 19f, 15.4f); ring(6.7f, 17.4f, 2.5f); ring(16.5f, 15.4f, 2.5f) }
            Icon.GET -> { line(12f, 3.8f, 12f, 15f); line(7.6f, 10.8f, 12f, 15.2f, 16.4f, 10.8f); line(4.6f, 20f, 19.4f, 20f) }
            Icon.GRID -> { for (k in 0..3) { val x = if (k % 2 == 0) 4.4f else 13.6f; val y = if (k < 2) 4.4f else 13.6f; loop(x, y, x + 6f, y, x + 6f, y + 6f, x, y + 6f) } }
            Icon.SEARCH -> { ring(10.4f, 10.4f, 6f); line(15f, 15f, 20.2f, 20.2f) }
            Icon.SNOOZE -> { line(4.6f, 6f, 11.4f, 6f, 4.6f, 14.6f, 11.4f, 14.6f); line(14f, 11.6f, 19.4f, 11.6f, 14f, 18.4f, 19.4f, 18.4f) }
            Icon.TAG -> { line(4.4f, 12.4f, 4.4f, 4.4f, 12.4f, 4.4f, 20f, 12f, 12f, 20f, 4.4f, 12.4f); dot(8.4f, 8.4f, 1.3f) }
            Icon.WAVES -> for (k in 0..2) curve { a -> val y = 7f + 5f * k; val s = a(3.6f, y); moveTo(s.x, s.y); for (j in 0..1) { val x = 3.6f + 8.4f * j; val c1 = a(x + 2.1f, y - 3f); val c2 = a(x + 6.3f, y + 3f); val e = a(x + 8.4f, y); cubicTo(c1.x, c1.y, c2.x, c2.y, e.x, e.y) } }
            Icon.EYE -> { curve { a -> val l = a(2.8f, 12f); val r = a(21.2f, 12f); moveTo(l.x, l.y); val c1 = a(7f, 4.6f); val c2 = a(17f, 4.6f); cubicTo(c1.x, c1.y, c2.x, c2.y, r.x, r.y); val c3 = a(17f, 19.4f); val c4 = a(7f, 19.4f); cubicTo(c3.x, c3.y, c4.x, c4.y, l.x, l.y); close() }; ring(12f, 12f, 3f) }
        }
    }
}

/** An icon by itself. [t] and [color] are read while drawing. */
@Composable
fun Glyph(i: Icon, modifier: Modifier = Modifier, size: Dp = 22.dp, t: () -> Float = { 0f }, color: (Ui) -> Color = { it.ink }) {
    val ui = LocalUi.current
    Canvas(modifier.size(size)) { icon(i, color(ui), ui.material, t()) }
}
