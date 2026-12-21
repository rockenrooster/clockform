package dev.clockform.clock.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.clockform.clock.core.BurstKind
import dev.clockform.clock.core.Cue
import dev.clockform.clock.core.Mode
import dev.clockform.clock.core.SceneBus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt

private val MODES = Mode.entries
private val LAST = (MODES.size - 1).toFloat()

/**
 * Continuous position across the four modes (0 = CLOCK ... 3 = STOPWATCH). Drives the overlays' parallax and the
 * GL scene's morph: while moving it writes [SceneBus.modeDrag]; when settled it writes [SceneBus.mode] and NaN.
 */
@Stable
class ModePagerState(initial: Mode) {
    private val anim = Animatable(initial.ordinal.toFloat())
    private val dragPos = mutableFloatStateOf(initial.ordinal.toFloat())
    var dragging by mutableStateOf(false)
        private set

    /** The mode the pager rests on (or is heading to once released). */
    var mode by mutableStateOf(initial)
        private set

    /** Snapshot-readable continuous position. Read it in draw / layer blocks to avoid recomposition. */
    val value: Float get() = if (dragging) dragPos.floatValue else anim.value

    /** Per-mode insets (px) the overlays want kept clear; lerped with the position into SceneBus. */
    val insetTop = FloatArray(MODES.size)
    val insetBottom = FloatArray(MODES.size)
    val insetLeft = FloatArray(MODES.size)
    val insetRight = FloatArray(MODES.size)

    /** True while the user drags or the settle animation runs. */
    val moving: Boolean get() = dragging || anim.isRunning

    private var lastDetent = initial.ordinal
    private var generation = 0

    init {
        SceneBus.mode = initial
        SceneBus.modeDrag = Float.NaN
    }

    fun publish(p: Float = value, settled: Boolean = !moving) {
        val c = p.coerceIn(0f, LAST)
        val i = c.toInt().coerceAtMost(MODES.size - 2)
        val f = c - i
        SceneBus.insetTopPx = insetTop[i] + (insetTop[i + 1] - insetTop[i]) * f
        SceneBus.insetBottomPx = insetBottom[i] + (insetBottom[i + 1] - insetBottom[i]) * f
        SceneBus.insetLeftPx = insetLeft[i] + (insetLeft[i + 1] - insetLeft[i]) * f
        SceneBus.insetRightPx = insetRight[i] + (insetRight[i + 1] - insetRight[i]) * f
        SceneBus.modeDrag = if (settled) Float.NaN else c
    }

    internal fun beginDrag(scope: CoroutineScope) {
        dragPos.floatValue = anim.value
        dragging = true
        lastDetent = anim.value.roundToInt()
        scope.launch { anim.stop() }
    }

    internal fun dragTo(raw: Float) {
        // Rubber band past the first and last modes: resistance grows, never more than ~a fifth of a page.
        val p = when {
            raw < 0f -> -rubber(-raw)
            raw > LAST -> LAST + rubber(raw - LAST)
            else -> raw
        }
        dragPos.floatValue = p
        val nearest = p.roundToInt().coerceIn(0, MODES.size - 1)
        if (nearest != lastDetent) {
            lastDetent = nearest
            Fx.detent(false, 0.4f)
        }
        publish(p, settled = false)
    }

    internal fun release(scope: CoroutineScope, startIndex: Int, velocityPagesPerSec: Float, motion: Float) {
        val p = dragPos.floatValue
        val projected = p + velocityPagesPerSec * 0.22f
        val target = projected.roundToInt().coerceIn(startIndex - 1, startIndex + 1).coerceIn(0, MODES.size - 1)
        scope.launch {
            anim.snapTo(p)
            dragging = false
            settle(MODES[target], velocityPagesPerSec, motion)
        }
    }

    /** Animate to [target] (from a tap on the indicator, an intent, or a released drag). */
    suspend fun animateTo(target: Mode, velocity: Float = 0f, motion: Float = 1f) {
        if (dragging) return
        settle(target, velocity, motion)
    }

    private suspend fun settle(target: Mode, velocity: Float, motion: Float) {
        val my = ++generation
        if (target != mode) {
            val pan = ((target.ordinal - mode.ordinal).coerceIn(-1, 1)) * 0.5f
            Fx.cue(Cue.MODE_SWIPE, 1f, pan)
            Fx.burst(BurstKind.MODE_CHANGE, strength = 0.6f + 0.4f * motion)
            mode = target
        }
        val damping = if (motion < 0.3f) 1f else 0.8f
        try {
            anim.animateTo(target.ordinal.toFloat(), spring(dampingRatio = damping, stiffness = 210f), velocity) {
                publish(value, settled = false)
            }
        } finally {
            if (!dragging && my == generation) {
                SceneBus.mode = mode
                publish(mode.ordinal.toFloat(), settled = true)
            }
        }
    }

    private fun rubber(x: Float): Float = 0.2f * (1f - exp(-x * 2.2f))
}

/**
 * Horizontal swipe anywhere switches modes. Only claims a gesture that is clearly horizontal and that no child
 * (dial, drum, list, slider) has already consumed, so every control keeps its own gesture.
 */
fun Modifier.modeSwipe(state: ModePagerState, scope: CoroutineScope, enabled: Boolean, motion: () -> Float): Modifier =
    pointerInput(state, enabled) {
        if (!enabled) return@pointerInput
        val slop = viewConfiguration.touchSlop
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val id = down.id
            var dx = 0f
            var dy = 0f
            var claimed = false
            var released = false
            val startIndex = state.mode.ordinal
            var startPos = 0f
            val tracker = VelocityTracker()
            tracker.addPosition(down.uptimeMillis, down.position)
            val w = size.width.toFloat().coerceAtLeast(1f)
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Main)
                val ch = event.changes.firstOrNull { it.id == id } ?: break
                if (!ch.pressed) {
                    if (claimed) {
                        tracker.addPosition(ch.uptimeMillis, ch.position)
                        val vx = tracker.calculateVelocity().x
                        state.release(scope, startIndex, -vx / w, motion())
                        released = true
                        ch.consume()
                    }
                    break
                }
                if (!claimed) {
                    if (ch.isConsumed) break // a child owns this gesture
                    val d = ch.positionChange()
                    dx += d.x; dy += d.y
                    tracker.addPosition(ch.uptimeMillis, ch.position)
                    if (abs(dx) > slop && abs(dx) > abs(dy) * 1.25f) {
                        claimed = true
                        state.beginDrag(scope)
                        startPos = state.value
                        // Keep the finger's offset beyond the slop so the page doesn't jump.
                        dx = if (dx > 0) dx - slop else dx + slop
                        ch.consume()
                        state.dragTo(startPos - dx / w)
                    } else if (abs(dy) > slop * 1.5f) {
                        break // vertical: not ours
                    }
                } else {
                    dx += ch.positionChange().x
                    tracker.addPosition(ch.uptimeMillis, ch.position)
                    ch.consume()
                    state.dragTo(startPos - dx / w)
                }
            }
            if (claimed && !released) {
                // Cancelled (pointer lost): settle where we are.
                state.release(scope, startIndex, 0f, motion())
            }
        }
    }

/**
 * Hosts one mode's overlay: composed only while within a page of the current position, drifting with parallax
 * and fading so the GL world's morph leads and the controls follow.
 */
@Composable
fun ModeLayer(index: Int, pager: ModePagerState, content: @Composable () -> Unit) {
    val near by remember(pager) { derivedStateOf { abs(pager.value - index) < 0.999f } }
    if (!near) return
    val m = LocalMotion.current
    // Present once the pager rests on (or has been released toward) this mode: the incoming overlay cascades in
    // while the outgoing one cascades out in reverse.
    val present = remember(pager) { derivedStateOf { pager.mode.ordinal == index } }
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                val d = index - pager.value
                // Parallax sweep: controls travel further than the world and tip away like cards.
                translationX = d * size.width * (0.45f + 0.25f * m)
                alpha = (1f - abs(d) * 1.6f).coerceIn(0f, 1f)
                val s = 1f - abs(d) * (0.05f + 0.1f * m)
                scaleX = s; scaleY = s
                rotationY = -d * 18f * m
                cameraDistance = 14f * density
            },
    ) { ProvidePresence(present) { content() } }
}

/**
 * The constellation: four hand-drawn mode marks strung on a hairline; a glowing ring slides between them with the
 * pager. Tap a mark to travel there. The current mode's name sits beneath in small caps.
 */
@Composable
fun ModeIndicator(pager: ModePagerState, onSelect: (Mode) -> Unit, modifier: Modifier = Modifier) {
    val ui = LocalUi.current
    val motion = LocalMotion.current
    val spacing = 54.dp
    val nearest by remember(pager) { derivedStateOf { pager.value.roundToInt().coerceIn(0, MODES.size - 1) } }
    // Arrival pulse: a ring bursting out of the glyph the bead lands on.
    val pulse = remember { Animatable(1f) }
    LaunchedEffect(pager.mode) {
        if (motion >= 0.05f) {
            pulse.snapTo(0f)
            pulse.animateTo(1f, tween((700 + 300 * motion).toInt()))
        }
    }
    // The bead's recent positions for its motion trail (updated in draw; drawing only runs while it moves).
    val trail = remember { FloatArray(6) { pager.value } }
    Column(modifier.cascade(0), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.width(spacing * MODES.size).height(40.dp)) {
            Canvas(Modifier.fillMaxSize()) {
                val step = spacing.toPx()
                val y = size.height / 2f
                val x0 = step / 2f
                val p = pager.value.coerceIn(-0.3f, LAST + 0.3f)
                if (pager.moving) {
                    for (k in trail.size - 1 downTo 1) trail[k] = trail[k - 1]
                    trail[0] = p
                } else {
                    trail.fill(p) // settled: the trail collapses into the bead (this read also redraws on settle)
                }
                drawLine(
                    Brush.horizontalGradient(
                        0f to Color.Transparent, 0.15f to ui.glassEdge, 0.85f to ui.glassEdge, 1f to Color.Transparent,
                    ),
                    Offset(0f, y), Offset(size.width, y), 1f * density,
                )
                val cx = x0 + step * p
                // Motion trail: fading ghosts of the bead along the track, lit by its speed.
                if (motion >= 0.05f) {
                    for (k in 1 until trail.size) {
                        val gx = x0 + step * trail[k]
                        if (abs(gx - cx) < 0.5f) continue
                        val a = (1f - k / trail.size.toFloat()) * 0.4f * motion
                        drawCircle(ui.accent.copy(alpha = a), (6f - k * 0.6f) * density, Offset(gx, y))
                    }
                    val tailX = x0 + step * trail[trail.size - 1]
                    if (abs(tailX - cx) > 1f) {
                        drawLine(
                            Brush.horizontalGradient(listOf(ui.accent.copy(alpha = 0.7f), Color.Transparent), startX = cx, endX = tailX),
                            Offset(cx, y), Offset(tailX, y), 3f * density, StrokeCap.Round,
                        )
                    }
                }
                drawCircle(
                    Brush.radialGradient(listOf(ui.accent.copy(alpha = 0.32f), Color.Transparent), center = Offset(cx, y), radius = 26f * density),
                    radius = 26f * density, center = Offset(cx, y),
                )
                // The bead: a ring stretched along its travel.
                val speed = (abs(trail[0] - trail[trail.size - 1]) * 3f).coerceIn(0f, 1f) * motion
                drawOval(
                    ui.accent,
                    topLeft = Offset(cx - 15f * density * (1f + 0.5f * speed), y - 15f * density / (1f + 0.3f * speed)),
                    size = Size(30f * density * (1f + 0.5f * speed), 30f * density / (1f + 0.3f * speed)),
                    style = Stroke(1.2f * density),
                )
                drawCircle(ui.accent, 2.2f * density, Offset(cx, y - 15f * density / (1f + 0.3f * speed)))
                val pv = pulse.value
                if (pv < 1f) {
                    val ax = x0 + step * pager.mode.ordinal
                    drawCircle(ui.accent.copy(alpha = 0.7f * (1f - pv) * (1f - pv)), (15f + 22f * pv) * density, Offset(ax, y), style = Stroke((2.5f * (1f - pv) + 0.5f) * density))
                }
                val g = 16f * density
                MODES.forEachIndexed { i, mode ->
                    val near = (1f - abs(p - i)).coerceIn(0f, 1f)
                    val color = lerp(ui.inkDim.copy(alpha = 0.6f), ui.ink, near)
                    // The active glyph swells and stands up straight; the others lean back a little.
                    val swell = 1f + 0.28f * near * motion + (if (i == pager.mode.ordinal && pv < 1f) 0.25f * (1f - pv) * motion else 0f)
                    val gc = Offset(x0 + step * i, y)
                    rotate((1f - near) * -8f * motion, gc) {
                        drawModeGlyph(mode, color, 1.4f * density, gc, g * swell)
                    }
                }
            }
            Row(Modifier.fillMaxSize()) {
                MODES.forEach { m ->
                    Pressable(
                        onClick = { onSelect(m) },
                        modifier = Modifier.width(spacing).height(40.dp),
                        label = m.title,
                        role = Role.Tab,
                        effects = false,
                    ) { p ->
                        if (p > 0.01f) {
                            Canvas(Modifier.size(36.dp)) { drawCircle(ui.accent.copy(alpha = 0.3f * p)) }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Box(
            Modifier.graphicsLayer {
                val off = abs(pager.value - nearest)
                alpha = 1f - (off * 2.2f).coerceIn(0f, 1f)
                translationY = off * 10f * density * motion
                val s = 1f - off * 0.3f * motion
                scaleX = s; scaleY = s
            },
        ) {
            Caps(MODES[nearest].title, size = 10.sp, tracking = 0.34f, color = ui.inkDim)
        }
    }
}

val Mode.title: String
    get() = when (this) {
        Mode.CLOCK -> "Clock"
        Mode.ALARM -> "Alarm"
        Mode.TIMER -> "Timer"
        Mode.STOPWATCH -> "Stopwatch"
    }
