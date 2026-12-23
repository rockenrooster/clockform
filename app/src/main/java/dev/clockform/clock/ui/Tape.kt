package dev.clockform.clock.ui

import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.animateTo
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** What is written on a tape: [count] marks, endless if [loops]. [label] null = no words at this mark; [rank] 0 small, 1 middle, 2 tall. */
@Stable
class Scale(val count: Int, val loops: Boolean, val step: Dp, val label: (Int) -> String?, val rank: (Int) -> Int)

/**
 * A strip of marks running over a drum under a fixed pointer. It has weight: a flick sends it spinning, every mark
 * clicks past, and it always comes to rest on one.
 */
@Composable
fun Tape(scale: Scale, value: Int, onValue: (Int) -> Unit, name: String, said: String, modifier: Modifier = Modifier, height: Dp = 74.dp, onHold: (Boolean) -> Unit = {}) {
    val ui = LocalUi.current
    val change by rememberUpdatedState(onValue); val hold by rememberUpdatedState(onHold)
    val scope = rememberCoroutineScope()
    val words = rememberTextMeasurer(64)
    val cache = remember(scale, ui.style.id) { HashMap<Int, TextLayoutResult>() }
    /** Position in marks; grows without bound on an endless tape. */
    var at by remember { mutableFloatStateOf(value.toFloat()) }
    var mark by remember { mutableStateOf(value) }
    var busy by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    val held = flow(busy, 0.8f, 500f)

    fun wrap(i: Int) = if (scale.loops) Math.floorMod(i, scale.count) else i.coerceIn(0, scale.count - 1)
    fun move(to: Float, loud: Boolean = true) {
        at = if (scale.loops) to else to.coerceIn(-0.45f, scale.count - 0.55f)
        val m = wrap(at.roundToInt())
        if (m != mark) { mark = m; if (loud) Fx.detent(scale.rank(m) == 2, if (scale.rank(m) == 0) 0.75f else 1f); change(m) }
    }
    // Set from outside (a preset, another alarm): run there, the short way round.
    LaunchedEffect(value, scale) {
        if (busy || value == mark) { if (value != mark && !busy) at = value.toFloat(); return@LaunchedEffect }
        var goal = value.toFloat()
        if (scale.loops) { val d = Math.floorMod(value - wrap(at.roundToInt()) + scale.count / 2, scale.count) - scale.count / 2; goal = at.roundToInt() + d.toFloat() }
        mark = value
        if (ui.still) at = goal else AnimationState(at).animateTo(goal, spring(0.86f, 130f)) { at = this.value }
    }

    Box(
        modifier.height(height).fillMaxWidth()
            .semantics {
                contentDescription = name; stateDescription = said
                progressBarRangeInfo = ProgressBarRangeInfo(mark.toFloat(), 0f..(scale.count - 1f), scale.count - 2)
                setProgress { v -> move(v.roundToInt().toFloat()); true }
            }
            .pointerInput(scale) {
                val step = scale.step.toPx()
                awaitEachGesture {
                    val d = awaitFirstDown()
                    val spinning = job?.isActive == true
                    job?.cancel()
                    if (spinning) d.consume()
                    val speed = VelocityTracker().apply { addPointerInputChange(d) }
                    var x = d.position.x
                    val s = awaitHorizontalTouchSlopOrCancellation(d.id) { c, _ -> c.consume() }
                    if (s != null) {
                        busy = true; hold(true); x = s.position.x
                        horizontalDrag(s.id) { c -> speed.addPointerInputChange(c); move(at - (c.position.x - x) / step); x = c.position.x; c.consume() }
                        val v = -speed.calculateVelocity().x / step
                        job = scope.launch {
                            val run = AnimationState(at, v)
                            if (!ui.still && abs(v) > 6f) run.animateDecay(exponentialDecay(1.15f, 3.5f)) { move(this.value); if (!scale.loops && (this.value <= 0f || this.value >= scale.count - 1f)) cancelAnimation() }
                            AnimationState(at, run.velocity * 0.4f).animateTo(at.roundToInt().toFloat().let { if (scale.loops) it else it.coerceIn(0f, scale.count - 1f) }, spring(0.7f, 320f)) { move(this.value) }
                            busy = false; hold(false)
                        }
                    } else {
                        val c = currentEvent.changes.firstOrNull { it.id == d.id }
                        // A touch beside the pointer brings that mark to it.
                        val by = if (!spinning && c != null && !c.pressed && !c.isConsumed) ((d.position.x - size.width / 2f) / step).roundToInt() else 0
                        if (by != 0 || spinning) job = scope.launch {
                            busy = true; hold(true)
                            AnimationState(at).animateTo((at.roundToInt() + by).toFloat().let { if (scale.loops) it else it.coerceIn(0f, scale.count - 1f) }, spring(0.8f, 300f)) { move(this.value) }
                            busy = false; hold(false)
                        }
                    }
                }
            }
            .drawBehind {
                val m = ui.material; val r = with(m) { corner(size.height) }.coerceAtMost(24.dp.toPx())
                with(m) { bed(ui, r) }
                val shape = Path().apply { addRoundRect(RoundRect(0f, 0f, size.width, size.height, CornerRadius(r, r))) }
                val drum = size.width * 0.58f; val turn = scale.step.toPx() / drum; val cx = size.width / 2f
                val style = TextStyle(fontFamily = ui.font, fontSize = 15.sp)
                clipPath(shape) {
                    val reach = (1.38f / turn).toInt() + 1; val mid = at.roundToInt()
                    for (i in mid - reach..mid + reach) {
                        if (!scale.loops && (i < 0 || i >= scale.count)) continue
                        val a = (i - at) * turn
                        if (abs(a) > 1.38f) continue
                        val c = cos(a); val x = cx + drum * sin(a) * 0.92f
                        val near = (1f - abs(i - at) / 1.2f).coerceIn(0f, 1f)
                        val k = wrap(i); val rank = scale.rank(k)
                        val h = size.height * (if (rank == 2) 0.34f else if (rank == 1) 0.25f else 0.16f) * (0.85f + 0.15f * near)
                        val col = lerp(ui.ink.copy(alpha = (0.25f + 0.75f * c * c) * (if (rank == 0) 0.62f else 0.95f)), ui.accent, near)
                        drawLine(col, Offset(x, size.height * 0.10f), Offset(x, size.height * 0.10f + h), (if (rank == 2) 2.2f else 1.4f) * density * (0.5f + 0.5f * c), m.cap)
                        val text = scale.label(k) ?: continue
                        val t = cache.getOrPut(k) { words.measure(text, style) }
                        val s = 0.62f + 0.38f * c + 0.30f * near
                        withTransform({ translate(x - t.size.width / 2f, size.height * 0.74f - t.size.height / 2f); scale(s * (0.4f + 0.6f * c), s, Offset(t.size.width / 2f, t.size.height / 2f)) }) {
                            drawText(t, lerp(ui.ink, ui.accent, near).copy(alpha = (0.15f + 0.85f * c * c)))
                        }
                    }
                    // The drum turns away at both ends.
                    val dark = if (ui.light > 0.5f) ui.ink.copy(alpha = 0.20f) else ui.base.copy(alpha = 0.72f)
                    drawRect(Brush.horizontalGradient(0f to dark, 0.22f to dark.copy(alpha = 0f), 0.78f to dark.copy(alpha = 0f), 1f to dark))
                    if (held.value > 0.01f) drawRect(Brush.radialGradient(listOf(ui.accent.copy(alpha = 0.22f * held.value.coerceIn(0f, 1f)), ui.accent.copy(alpha = 0f)), Offset(cx, size.height / 2f), size.width * 0.3f))
                }
                inset(0f, 0f, 0f, size.height * 0.44f) { with(m) { pointer(ui, cx) } }
            },
    )
}

/** Lengths of time on a tape: fine steps where they are short, coarse ones where they are long. */
class Lengths(vararg runs: IntArray) {
    private val s: IntArray = runs.flatMap { it.toList() }.toIntArray()
    fun ms(i: Int): Long = s[i.coerceIn(0, s.size - 1)] * 1000L
    fun near(ms: Long): Int { val t = (ms / 1000L).toInt(); var best = 0; for (i in s.indices) if (abs(s[i] - t) < abs(s[best] - t)) best = i; return best }

    private fun every(t: Int) = when { t <= 60 && s[1] - s[0] < 15 -> 15; t <= 300 -> 60; t <= 3600 -> 300; t <= 10800 -> 1800; else -> 3600 }
    private fun name(t: Int) = when { t == 0 -> "0"; t < 60 -> "${t}s"; t < 3600 -> "${t / 60}"; t % 3600 == 0 -> "${t / 3600}h"; else -> "${t / 3600}:30" }
    val scale = Scale(s.size, false, 13.dp, { i -> if (s[i] % every(s[i]) == 0) name(s[i]) else null }, { i -> if (s[i] % every(s[i]) == 0) 2 else if (s[i] % (every(s[i]) / if (every(s[i]) == 60) 2 else 5).coerceAtLeast(1) == 0 && every(s[i]) >= 60) 1 else 0 })

    companion object {
        private fun run(from: Int, to: Int, step: Int) = IntArray((to - from) / step + 1) { from + it * step }
        /** 15 s steps to five minutes, minutes to an hour, five minutes to three hours, then quarters to twelve. */
        val timer = Lengths(run(15, 300, 15), run(360, 3600, 60), run(3900, 10800, 300), run(11700, 43200, 900))
        /** For intervals: 5 s steps to a minute, 15 s to ten minutes, minutes to an hour and a half. */
        val span = Lengths(run(0, 60, 5), run(75, 600, 15), run(660, 5400, 60))
    }
}
