package dev.clockform.clock.ui

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.clockform.clock.alarm.StopwatchController
import dev.clockform.clock.core.BurstKind
import dev.clockform.clock.core.Cue

private val LAP_ROW = 41.dp

/** Height of the lap plate for [laps] rows: hugs its content, capped at the list's maximum height. */
internal fun lapPlateHeight(frame: Frame, laps: Int): Dp =
    if (laps == 0) 0.dp else (LAP_ROW * laps + 16.dp).coerceAtMost(lapListHeight(frame))

private class LapRow(val number: Int, val lapMs: Long, val totalMs: Long, val deltaMs: Long?, val best: Boolean, val worst: Boolean)

private fun lapRows(laps: List<Long>): List<LapRow> {
    if (laps.isEmpty()) return emptyList()
    val durations = laps.mapIndexed { i, t -> t - (if (i == 0) 0L else laps[i - 1]) }
    val ranked = durations.size >= 2
    val best = if (ranked) durations.min() else -1L
    val worst = if (ranked) durations.max() else -1L
    return durations.mapIndexed { i, d ->
        LapRow(
            number = i + 1, lapMs = d, totalMs = laps[i],
            deltaMs = if (i == 0) null else d - durations[i - 1],
            best = ranked && d == best && best != worst,
            worst = ranked && d == worst && best != worst,
        )
    }.asReversed()
}

/**
 * Stopwatch: the whole screen is the button — tap anywhere to start or stop, and the world answers where you
 * touched. Lap and reset sit below; laps scroll with momentum, fastest lit in the accent, slowest marked.
 */
@Composable
fun StopwatchOverlay(frame: Frame) {
    val ui = LocalUi.current
    val sw by StopwatchController.state.collectAsState()
    val rows = remember(sw.laps) { lapRows(sw.laps) }
    val elapsedIdle = sw.elapsedAt(SystemClock.elapsedRealtime())

    // From a tap anywhere the world answers at the touch point; from the button, the button posts its own burst.
    fun toggle(x: Float = Float.NaN, y: Float = Float.NaN) {
        val fromButton = x.isNaN()
        if (sw.running) {
            StopwatchController.pause()
            if (fromButton) Fx.cue(Cue.PAUSE, 0.8f) else Fx.moment(Cue.PAUSE, BurstKind.STOP, x, y, 0.8f)
        } else {
            StopwatchController.start()
            if (fromButton) Fx.cue(Cue.START) else Fx.moment(Cue.START, BurstKind.START, x, y, 1f)
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) { detectTapGestures(onTap = { p -> toggle(p.x, p.y) }) },
    ) {
      ControlArea(frame) {
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .padding(
                    bottom = frame.chrome + 4.dp,
                    start = frame.areaStart + (if (frame.landscape) 8.dp else 16.dp),
                    end = frame.end + (if (frame.landscape) 8.dp else 16.dp),
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (rows.isNotEmpty()) {
                // The plate hugs its rows (40 dp + a 1 dp hairline each, 16 dp padding), grows smoothly with each
                // lap up to the list's maximum height, then scrolls.
                val wanted = lapPlateHeight(frame, rows.size)
                val plateHeight by animateDpAsState(wanted, spring(dampingRatio = 0.85f, stiffness = 320f), label = "laps")
                LazyColumn(
                    Modifier.fillMaxWidth().height(plateHeight).plate(ui, 22.dp),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                ) {
                    itemsIndexed(rows, key = { _, r -> r.number }) { i, row ->
                        LapLine(
                            row,
                            Modifier
                                .animateItem(
                                    fadeInSpec = tween(300),
                                    placementSpec = spring(dampingRatio = 0.6f, stiffness = 320f),
                                    fadeOutSpec = tween(200),
                                )
                                .cascade(i.coerceAtMost(8), from = -1f),
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
            } else if (!sw.running && elapsedIdle == 0L) {
                Caps("Tap anywhere to start", Modifier.cascade(1), size = 10.sp, tracking = 0.3f)
                Spacer(Modifier.height(18.dp))
            }

            Row(
                Modifier.fillMaxWidth().height(STOPWATCH_CONTROLS - 10.dp).cascade(0).plate(ui, 30.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RoundButton(
                    Glyph.RESET, "Reset",
                    onClick = {
                        StopwatchController.reset()
                        Fx.cue(Cue.RESET, 0.7f)
                    },
                    enabled = !sw.running && (elapsedIdle > 0L || sw.laps.isNotEmpty()),
                    burst = BurstKind.RESET,
                )
                RoundButton(
                    if (sw.running) Glyph.PAUSE else Glyph.PLAY, if (sw.running) "Stop" else "Start",
                    onClick = { toggle() }, size = 72.dp, emphasis = true,
                    burst = if (sw.running) BurstKind.STOP else BurstKind.START,
                    breathe = !sw.running && elapsedIdle == 0L,
                )
                RoundButton(
                    Glyph.LAP, "Lap",
                    onClick = {
                        StopwatchController.lap()
                        Fx.cue(Cue.LAP, 0.8f)
                    },
                    enabled = sw.running,
                    burst = BurstKind.LAP,
                )
            }
        }
      }
    }
}

@Composable
private fun LapLine(row: LapRow, modifier: Modifier = Modifier) {
    val ui = LocalUi.current
    val m = LocalMotion.current
    val lapColor = when {
        row.best -> ui.accent
        row.worst -> ui.ink.copy(alpha = 0.7f)
        else -> ui.ink
    }
    // A flash of light as the row lands; fastest and slowest get a shimmer that sweeps across twice, then rests.
    val flash = remember { Animatable(if (m < 0.05f) 0f else 1f) }
    LaunchedEffect(Unit) { flash.animateTo(0f, tween(900)) }
    val shimmer = remember { Animatable(1f) }
    LaunchedEffect(row.best, row.worst, m) {
        if ((row.best || row.worst) && m >= 0.05f) {
            repeat(2) {
                shimmer.snapTo(0f)
                shimmer.animateTo(1f, tween(1100, easing = LinearEasing))
            }
        }
    }
    Row(
        modifier
            .fillMaxWidth()
            .height(40.dp)
            .drawBehind {
                val f = flash.value
                val r = CornerRadius(12f * density, 12f * density)
                if (f > 0f) drawRoundRect(ui.accent.copy(alpha = 0.38f * f), cornerRadius = r)
                val sh = shimmer.value
                if (sh < 1f) {
                    val x = -size.width * 0.3f + size.width * 1.6f * sh
                    val tint = if (row.best) ui.accent else ui.ink
                    drawRoundRect(
                        Brush.horizontalGradient(
                            listOf(Color.Transparent, tint.copy(alpha = 0.28f), Color.Transparent),
                            startX = x - size.width * 0.25f, endX = x + size.width * 0.25f,
                        ),
                        cornerRadius = r,
                    )
                }
            }
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LapMarker(row.best, row.worst)
        Spacer(Modifier.width(10.dp))
        Caps("%02d".format(row.number), Modifier.width(30.dp), size = 10.sp, tracking = 0.1f)
        Numerals(Format.stopwatch(row.lapMs), 18.sp, Modifier.weight(1f), color = lapColor)
        val delta = row.deltaMs
        if (delta != null) {
            Caps(
                Format.delta(delta), Modifier.width(78.dp), size = 10.sp, tracking = 0.06f,
                color = if (delta <= 0) ui.accent.copy(alpha = 0.9f) else ui.inkDim,
            )
        } else {
            Spacer(Modifier.width(78.dp))
        }
        // Lap 1's split is its total: show the one number.
        if (row.number > 1) Body(Format.stopwatch(row.totalMs), size = 13.sp, color = ui.inkDim, maxLines = 1)
    }
    // Hairline separator.
    Canvas(Modifier.fillMaxWidth().height(1.dp).padding(horizontal = 10.dp)) {
        drawLine(ui.glassEdge.copy(alpha = ui.glassEdge.alpha * 0.6f), Offset(0f, 0f), Offset(size.width, 0f), 1f)
    }
}

/** Fastest: a lit diamond. Slowest: a hollow ring. Others: a dim point. */
@Composable
private fun LapMarker(best: Boolean, worst: Boolean) {
    val ui = LocalUi.current
    Canvas(Modifier.size(8.dp)) {
        val c = Offset(size.width / 2f, size.height / 2f)
        val r = size.minDimension / 2f
        when {
            best -> {
                val p = Path().apply {
                    moveTo(c.x, c.y - r); lineTo(c.x + r, c.y); lineTo(c.x, c.y + r); lineTo(c.x - r, c.y); close()
                }
                drawPath(p, ui.accent)
            }
            worst -> drawCircle(ui.inkDim, r * 0.8f, c, style = Stroke(1.2f * density))
            else -> drawCircle(ui.inkDim.copy(alpha = 0.5f), r * 0.3f, c)
        }
    }
}
