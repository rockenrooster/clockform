package dev.clockform.clock.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * A rotary drum: the values sit on the face of a cylinder seen edge-on. Flick it and it spins with inertia,
 * clicking a detent at every value (a major one every [majorEvery]), and settles onto the nearest value.
 * [wrap] makes it endless (hours, minutes); otherwise it stops at both ends with a firm spring.
 */
@Composable
fun Drum(
    labels: List<String>,
    value: Int,
    onValueChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    wrap: Boolean = true,
    majorEvery: Int = 0,
    textSize: TextUnit = 44.sp,
    rowHeight: Dp = 54.dp,
    width: Dp = 92.dp,
    visibleRows: Int = 5,
    description: String = "",
) {
    val ui = LocalUi.current
    val motion = LocalMotion.current
    val count = labels.size
    val scope = rememberCoroutineScope()
    val commit by rememberUpdatedState(onValueChange)
    val anim = remember { Animatable(value.toFloat()) }
    val drag = remember { mutableFloatStateOf(value.toFloat()) }
    var dragging by remember { mutableStateOf(false) }
    var lastIndex by remember { mutableStateOf(value) }
    fun pos(): Float = if (dragging) drag.floatValue else anim.value
    fun indexOf(p: Float): Int {
        val r = p.roundToInt()
        return if (wrap) Math.floorMod(r, count) else r.coerceIn(0, count - 1)
    }
    fun tick(p: Float) {
        val r = p.roundToInt()
        if (r != lastIndex) {
            lastIndex = r
            val i = indexOf(p)
            Fx.detent(majorEvery > 0 && i % majorEvery == 0, 0.8f)
        }
    }

    // Follow external changes (e.g. AM/PM flipped by the hour drum) when idle.
    LaunchedEffect(value) {
        if (!dragging && !anim.isRunning && indexOf(anim.value) != value) {
            val base = anim.value.roundToInt()
            val target = if (wrap) base + nearestDelta(Math.floorMod(base, count), value, count) else value
            lastIndex = target
            anim.animateTo(target.toFloat(), spring(dampingRatio = 0.85f, stiffness = 300f))
        }
    }

    suspend fun settleFrom(p: Float, velocity: Float) {
        // Project the flick with friction, land on a whole value; the spring carries the flick's own speed.
        var target = (p + velocity * 0.32f).roundToInt().toFloat()
        if (!wrap) target = target.coerceIn(0f, (count - 1).toFloat())
        anim.snapTo(p)
        anim.animateTo(target, spring(dampingRatio = 0.86f, stiffness = 90f), velocity) { tick(this.value) }
        commit(indexOf(target))
    }

    val measurer = rememberTextMeasurer()
    // Colour is applied at draw time, so theme cross-fades don't re-measure every label.
    val style = ui.numerals(textSize, Color.White)
    val layouts = remember(labels, style) { labels.map { measurer.measure(it, style) } }

    Canvas(
        modifier
            .width(width)
            .height(rowHeight * visibleRows)
            .semantics {
                contentDescription = description
                stateDescription = labels.getOrElse(value) { "" }
                setProgress { target ->
                    val i = target.roundToInt().coerceIn(0, count - 1)
                    commit(i); true
                }
            }
            .pointerInput(count, wrap) {
                val rowPx = rowHeight.toPx()
                val slop = viewConfiguration.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    val start = pos()
                    scope.launch { anim.stop() }
                    val tracker = VelocityTracker()
                    tracker.addPosition(down.uptimeMillis, down.position)
                    var acc = 0f
                    var moved = false
                    var upY = down.position.y
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        tracker.addPosition(ch.uptimeMillis, ch.position)
                        if (!ch.pressed) { upY = ch.position.y; ch.consume(); break }
                        acc += ch.positionChange().y
                        if (!moved && abs(acc) > slop) {
                            moved = true
                            drag.floatValue = start
                            dragging = true
                        }
                        ch.consume()
                        if (moved) {
                            var p = start - acc / rowPx
                            if (!wrap) {
                                val max = (count - 1).toFloat()
                                if (p < 0f) p = -rubber(-p) else if (p > max) p = max + rubber(p - max)
                            }
                            drag.floatValue = p
                            tick(p)
                        }
                    }
                    if (moved) {
                        val v = -tracker.calculateVelocity().y / rowPx
                        val p = drag.floatValue
                        scope.launch {
                            anim.snapTo(p)
                            dragging = false
                            settleFrom(p, v.coerceIn(-40f, 40f))
                        }
                    } else {
                        // A tap above or below the centre steps one value that way.
                        val rel = (upY - size.height / 2f) / rowPx
                        val step = when { rel < -0.5f -> -1; rel > 0.5f -> 1; else -> 0 }
                        val target = start.roundToInt() + step
                        scope.launch {
                            dragging = false
                            if (step == 0) {
                                settleFrom(start, 0f)
                            } else {
                                val t = if (wrap) target else target.coerceIn(0, count - 1)
                                anim.snapTo(start)
                                anim.animateTo(t.toFloat(), spring(dampingRatio = 0.8f, stiffness = 380f)) { tick(this.value) }
                                commit(indexOf(t.toFloat()))
                            }
                        }
                    }
                }
            },
    ) {
        val rowPx = rowHeight.toPx()
        val cy = size.height / 2f
        val p = pos()
        // Selection: a soft, even band behind the chosen row with an under-light pooling at its lower edge, and
        // hairlines only at the band's edges, never through the glyphs.
        val band = rowPx * 0.5f
        drawRect(
            Brush.verticalGradient(
                0f to Color.Transparent, 0.5f to ui.accent.copy(alpha = 0.07f), 1f to Color.Transparent,
                startY = cy - band, endY = cy + band,
            ),
            topLeft = Offset(0f, cy - band), size = androidx.compose.ui.geometry.Size(size.width, band * 2),
        )
        val pool = Offset(size.width / 2f, cy + band)
        drawOval(
            Brush.radialGradient(listOf(ui.accent.copy(alpha = 0.22f), Color.Transparent), center = pool, radius = size.width * 0.5f),
            topLeft = Offset(0f, cy + band - rowPx * 0.18f),
            size = androidx.compose.ui.geometry.Size(size.width, rowPx * 0.36f),
        )
        drawLine(ui.glassEdge, Offset(size.width * 0.08f, cy - band), Offset(size.width * 0.92f, cy - band), 1f * density)
        drawLine(ui.glassEdge, Offset(size.width * 0.08f, cy + band), Offset(size.width * 0.92f, cy + band), 1f * density)

        val theta = 0.42f // radians per row on the cylinder
        val radius = rowPx / theta
        val half = (Math.PI / 2 / theta).toInt() + 1
        val base = floor(p).toInt()
        for (k in base - half..base + half + 1) {
            if (!wrap && (k < 0 || k >= count)) continue
            val rel = k - p
            val a = rel * theta
            if (abs(a) >= Math.PI / 2) continue
            val idx = Math.floorMod(k, count)
            val layout = layouts[idx]
            val y = cy + radius * sin(a)
            val squash = cos(a)
            val focus = (1f - abs(rel)).coerceIn(0f, 1f)
            val color = lerp(ui.inkDim, ui.ink, focus)
            val alpha = (squash * squash).coerceIn(0f, 1f)
            // The value in the loupe swells a little, like a lens over the wheel.
            val swell = 1f + 0.12f * focus * focus * motion
            scale(swell, squash * swell, pivot = Offset(size.width / 2f, y)) {
                drawText(
                    layout, color = color, alpha = alpha,
                    topLeft = Offset((size.width - layout.size.width) / 2f, y - layout.size.height / 2f),
                )
            }
        }
    }
}

private fun rubber(x: Float): Float = 0.35f * (1f - kotlin.math.exp(-x * 2f))

/** Shortest signed step from [from] to [to] on a ring of [count]. */
private fun nearestDelta(from: Int, to: Int, count: Int): Int {
    var d = Math.floorMod(to - from, count)
    if (d > count / 2) d -= count
    return d
}
