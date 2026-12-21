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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.clockform.clock.core.Mode
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Hand-drawn line glyphs (no icon fonts, no vector assets): crisp hairlines in a unit box. */
enum class Glyph { PLUS, CLOSE, PLAY, PAUSE, RESET, LAP, TRASH, CHECK, BACK, APERTURE, PLUS_ONE }

@Composable
fun GlyphIcon(glyph: Glyph, color: Color, modifier: Modifier = Modifier, size: Dp = 18.dp, stroke: Dp = 1.6.dp) {
    Canvas(modifier.size(size)) { drawGlyph(glyph, color, stroke.toPx()) }
}

fun DrawScope.drawGlyph(glyph: Glyph, color: Color, strokePx: Float) {
    val s = min(size.width, size.height)
    val o = Offset((size.width - s) / 2f, (size.height - s) / 2f)
    fun p(x: Float, y: Float) = Offset(o.x + x * s, o.y + y * s)
    val st = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)
    fun line(x0: Float, y0: Float, x1: Float, y1: Float) =
        drawLine(color, p(x0, y0), p(x1, y1), strokeWidth = strokePx, cap = StrokeCap.Round)

    when (glyph) {
        Glyph.PLUS -> { line(0.5f, 0.14f, 0.5f, 0.86f); line(0.14f, 0.5f, 0.86f, 0.5f) }
        Glyph.CLOSE -> { line(0.2f, 0.2f, 0.8f, 0.8f); line(0.8f, 0.2f, 0.2f, 0.8f) }
        Glyph.PLAY -> {
            val path = Path().apply { moveTo(p(0.3f, 0.16f).x, p(0.3f, 0.16f).y); lineTo(p(0.84f, 0.5f).x, p(0.84f, 0.5f).y); lineTo(p(0.3f, 0.84f).x, p(0.3f, 0.84f).y); close() }
            drawPath(path, color, style = st)
        }
        Glyph.PAUSE -> { line(0.36f, 0.18f, 0.36f, 0.82f); line(0.64f, 0.18f, 0.64f, 0.82f) }
        Glyph.RESET -> {
            drawArc(color, -60f, 300f, false, p(0.16f, 0.16f), Size(0.68f * s, 0.68f * s), style = st)
            val tip = p(0.5f + 0.34f * cos(-PI / 3).toFloat(), 0.5f + 0.34f * sin(-PI / 3).toFloat())
            drawLine(color, tip, Offset(tip.x - 0.2f * s, tip.y - 0.02f * s), strokePx, StrokeCap.Round)
            drawLine(color, tip, Offset(tip.x + 0.02f * s, tip.y - 0.2f * s), strokePx, StrokeCap.Round)
        }
        Glyph.LAP -> {
            // A split marker: a vertical staff with a notch of time cut off it.
            line(0.3f, 0.12f, 0.3f, 0.88f)
            val path = Path().apply {
                moveTo(p(0.3f, 0.16f).x, p(0.3f, 0.16f).y); lineTo(p(0.8f, 0.3f).x, p(0.8f, 0.3f).y)
                lineTo(p(0.3f, 0.46f).x, p(0.3f, 0.46f).y)
            }
            drawPath(path, color, style = st)
        }
        Glyph.TRASH -> {
            line(0.18f, 0.26f, 0.82f, 0.26f); line(0.4f, 0.14f, 0.6f, 0.14f)
            val path = Path().apply {
                moveTo(p(0.26f, 0.26f).x, p(0.26f, 0.26f).y); lineTo(p(0.32f, 0.86f).x, p(0.32f, 0.86f).y)
                lineTo(p(0.68f, 0.86f).x, p(0.68f, 0.86f).y); lineTo(p(0.74f, 0.26f).x, p(0.74f, 0.26f).y)
            }
            drawPath(path, color, style = st)
        }
        Glyph.CHECK -> {
            val path = Path().apply {
                moveTo(p(0.16f, 0.52f).x, p(0.16f, 0.52f).y); lineTo(p(0.42f, 0.76f).x, p(0.42f, 0.76f).y)
                lineTo(p(0.86f, 0.24f).x, p(0.86f, 0.24f).y)
            }
            drawPath(path, color, style = st)
        }
        Glyph.BACK -> {
            val path = Path().apply {
                moveTo(p(0.62f, 0.16f).x, p(0.62f, 0.16f).y); lineTo(p(0.28f, 0.5f).x, p(0.28f, 0.5f).y)
                lineTo(p(0.62f, 0.84f).x, p(0.62f, 0.84f).y)
            }
            drawPath(path, color, style = st)
        }
        Glyph.APERTURE -> {
            // A bezel: ring with twelve ticks, the four cardinals long. Reads as "instrument settings".
            val c = p(0.5f, 0.5f)
            drawCircle(color, 0.2f * s, c, style = st)
            for (i in 0 until 12) {
                val a = i * PI.toFloat() / 6f
                val r0 = if (i % 3 == 0) 0.3f * s else 0.36f * s
                val r1 = 0.46f * s
                drawLine(
                    color, Offset(c.x + cos(a) * r0, c.y + sin(a) * r0), Offset(c.x + cos(a) * r1, c.y + sin(a) * r1),
                    strokePx * (if (i % 3 == 0) 1f else 0.7f), StrokeCap.Round,
                )
            }
        }
        Glyph.PLUS_ONE -> {
            line(0.1f, 0.5f, 0.46f, 0.5f); line(0.28f, 0.32f, 0.28f, 0.68f)
            line(0.7f, 0.2f, 0.7f, 0.82f); line(0.7f, 0.2f, 0.58f, 0.32f)
        }
    }
}

/** The four mode marks of the constellation indicator, drawn in a unit box. */
fun DrawScope.drawModeGlyph(mode: Mode, color: Color, strokePx: Float, c: Offset = center, s: Float = size.minDimension) {
    val st = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)
    when (mode) {
        Mode.CLOCK -> {
            drawCircle(color, s * 0.42f, c, style = st)
            drawLine(color, c, Offset(c.x, c.y - s * 0.28f), strokePx, StrokeCap.Round)
            drawLine(color, c, Offset(c.x + s * 0.17f, c.y + s * 0.06f), strokePx, StrokeCap.Round)
        }
        Mode.ALARM -> {
            // Sunrise: a half disc on the horizon with three rays.
            val hy = c.y + s * 0.16f
            drawLine(color, Offset(c.x - s * 0.46f, hy), Offset(c.x + s * 0.46f, hy), strokePx, StrokeCap.Round)
            drawArc(color, 180f, 180f, false, Offset(c.x - s * 0.24f, hy - s * 0.24f), Size(s * 0.48f, s * 0.48f), style = st)
            for (k in -1..1) {
                val a = (-PI / 2 + k * PI / 4).toFloat()
                val r0 = s * 0.34f; val r1 = s * 0.46f
                drawLine(color, Offset(c.x + cos(a) * r0, hy + sin(a) * r0), Offset(c.x + cos(a) * r1, hy + sin(a) * r1), strokePx, StrokeCap.Round)
            }
        }
        Mode.TIMER -> {
            // Hourglass.
            val w = s * 0.3f; val h = s * 0.42f
            val path = Path().apply {
                moveTo(c.x - w, c.y - h); lineTo(c.x + w, c.y - h); lineTo(c.x - w, c.y + h); lineTo(c.x + w, c.y + h); close()
            }
            drawPath(path, color, style = st)
        }
        Mode.STOPWATCH -> {
            val cy = c.y + s * 0.06f
            drawCircle(color, s * 0.36f, Offset(c.x, cy), style = st)
            drawLine(color, Offset(c.x, cy - s * 0.36f), Offset(c.x, cy - s * 0.5f), strokePx, StrokeCap.Round)
            drawLine(color, Offset(c.x - s * 0.08f, cy - s * 0.5f), Offset(c.x + s * 0.08f, cy - s * 0.5f), strokePx, StrokeCap.Round)
            drawLine(color, Offset(c.x, cy), Offset(c.x + s * 0.16f, cy - s * 0.16f), strokePx, StrokeCap.Round)
        }
    }
}
