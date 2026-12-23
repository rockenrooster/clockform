package dev.clockform.clock.ui

import android.content.Intent
import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.clockform.clock.R
import dev.clockform.clock.alarm.StopwatchController
import dev.clockform.clock.core.Cue
import dev.clockform.clock.core.Mode
import dev.clockform.clock.core.Pulse
import dev.clockform.clock.core.StopwatchSnapshot
import kotlinx.coroutines.delay

/** What the buttons and the volume keys do to the stopwatch, with everything that belongs to it. */
object Watch {
    fun toggle() { if (StopwatchController.state.value.running) { StopwatchController.pause(); Fx.moment(Cue.PAUSE, Pulse.STOP, strength = 0.7f) } else { val fresh = StopwatchController.state.value.accumulatedMs == 0L; StopwatchController.start(); Fx.moment(if (fresh) Cue.START else Cue.RESUME, Pulse.START) } }
    fun lap() { if (StopwatchController.state.value.running) { StopwatchController.lap(); Fx.moment(Cue.LAP, Pulse.LAP) } }
    fun reset() { StopwatchController.reset(); Fx.moment(Cue.RESET, Pulse.RESET) }
}

@Composable
fun BoxScope.StopwatchPage() {
    val room = LocalRoom.current; val context = LocalContext.current
    val s by StopwatchController.state.collectAsState()
    val zero = !s.running && s.accumulatedMs == 0L
    Controls(Mode.STOPWATCH) {
        if (!LocalUi.current.style.fractions) Hundredths(s)
        // In a wide window the laps get what the buttons leave them.
        if (s.laps.isNotEmpty()) Laps(s.laps, if (room.wide) Modifier.weight(1f, false) else Modifier.height(minOf(room.h * 0.30f, (46 * s.laps.size + 24).dp)))
        // Once round a minute, like the hand of a real one.
        val hand = remember { Animatable(0f) }; val pixel = (60_000f / (with(LocalDensity.current) { 98.dp.toPx() } * 3.14f)).toLong().coerceAtLeast(16L)
        LaunchedEffect(s) {
            fun at(e: Long) = s.elapsedAt(e) % 60_000L / 60_000f
            if (!s.running) hand.animateTo(at(0L), spring(1f, 300f))
            // A pixel at a time.
            else while (true) { hand.snapTo(at(SystemClock.elapsedRealtime())); delay(pixel) }
        }
        // Before the first start there is only one thing to do; the other two buttons come with it.
        val there = flow(!zero, 0.58f, 260f)
        fun side(from: Float) = Modifier.graphicsLayer { val v = there.value; alpha = v.coerceIn(0f, 1f); translationX = (1f - v) * from * 60.dp.toPx(); val k = 0.5f + 0.5f * v; scaleX = k; scaleY = k }
            .then(if (zero) Modifier.clearAndSetSemantics { } else Modifier)
        Row(Modifier.fillMaxWidth().padding(top = if (room.tight) 6.dp else 14.dp, bottom = if (room.tight) 4.dp else 16.dp).arrive(0), Arrangement.spacedBy(22.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
            if (s.running) RoundButton(Icon.FLAG, stringResource(R.string.action_lap), Watch::lap, side(1f), size = 60.dp, cue = null)
            else RoundButton(Icon.RESET, stringResource(R.string.reset), Watch::reset, side(1f), size = 60.dp, cue = null, enabled = !zero)
            BigButton(s.running, stringResource(if (s.running) R.string.action_pause else if (zero) R.string.start else R.string.action_resume), Watch::toggle, size = if (room.tight) 84.dp else 98.dp, ring = { if (zero) -1f else hand.value })
            val title = stringResource(R.string.mode_stopwatch)
            RoundButton(Icon.SHARE, stringResource(R.string.share), { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, report(title, s.elapsedAt(SystemClock.elapsedRealtime()), s.laps)), null)) }, side(-1f), size = 60.dp, enabled = !zero)
        }
    }
}

private fun report(title: String, total: Long, laps: List<Long>) = buildString {
    append(title).append("  ").append(Format.split(total)).append('\n')
    laps.forEachIndexed { i, t -> append("%2d   %s   %s%n".format(i + 1, Format.split(t - (laps.getOrNull(i - 1) ?: 0L)), Format.split(t))) }
}

/** For worlds whose figures have no small ones: two digits, drawn each frame from ready-made shapes. */
@Composable
private fun Hundredths(s: StopwatchSnapshot) {
    val ui = LocalUi.current; val words = rememberTextMeasurer()
    val digits = remember(ui.style.id, ui.light > 0.5f) { val t = TextStyle(fontFamily = ui.font, fontSize = 34.sp, shadow = ui.halo); Array(11) { words.measure(if (it == 10) "." else "$it", t) } }
    val wide = digits.maxOf { it.size.width }
    val frame = remember { mutableLongStateOf(0L) }
    LaunchedEffect(s.running) { while (s.running) withFrameNanos { frame.longValue = it } }
    val density = LocalDensity.current
    Box(Modifier.size(with(density) { (wide * 3).toDp() }, with(density) { digits[0].size.height.toDp() }).drawBehind {
        frame.longValue
        val c = (s.elapsedAt(SystemClock.elapsedRealtime()) / 10L % 100L).toInt()
        drawText(digits[10], ui.ink, Offset(wide * 0.5f - digits[10].size.width * 0.5f, 0f))
        for (k in 0..1) { val d = digits[if (k == 0) c / 10 else c % 10]; drawText(d, ui.ink, Offset(wide * (k + 1f) + (wide - d.size.width) / 2f, 0f)) }
    })
}

/** Newest first; the bar shows each lap against the slowest, the fastest wears the accent. */
@Composable
private fun Laps(laps: List<Long>, modifier: Modifier) {
    val ui = LocalUi.current
    val each = laps.mapIndexed { i, t -> t - (laps.getOrNull(i - 1) ?: 0L) }
    val best = if (each.size > 1) each.min() else -1L; val worst = each.max()
    val list = rememberLazyListState()
    LaunchedEffect(laps.size) { list.animateScrollToItem(0) }
    LazyColumn(modifier.fillMaxWidth().widthIn(max = 460.dp).edges(8.dp, 18.dp), list, PaddingValues(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items(each.indices.reversed().toList(), key = { it }) { i ->
            val fast = each[i] == best; val slow = each.size > 2 && each[i] == worst
            val len = animateFloatAsState(each[i].toFloat() / worst, spring(0.75f, 260f), label = "lap")
            Row(
                Modifier.animateItem(placementSpec = spring(0.78f, 360f)).arrive(0, from = (-18).dp).fillMaxWidth().height(40.dp).drawBehind {
                    val r = CornerRadius(if (ui.material.angular) 0f else 10.dp.toPx())
                    drawRoundRect(ui.panel.copy(alpha = 0.74f), cornerRadius = r)
                    drawRoundRect((if (fast) ui.accent else ui.ink).copy(alpha = if (fast) 0.34f else 0.10f), size = Size(size.width * len.value.coerceIn(0f, 1f), size.height), cornerRadius = r)
                }.padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Words("${i + 1}", Modifier.width(34.dp), 13.sp, tracking = 0f) { it.ink.copy(alpha = 0.75f) }
                Words(Format.split(each[i]), Modifier.weight(1f), 16.sp, tracking = 0.15f) { if (fast) (if (it.light > 0.5f) it.accent.darker(0.1f) else it.accent.lighter(0.25f)) else it.ink }
                if (fast || slow) Words(stringResource(if (fast) R.string.lap_best else R.string.lap_worst), Modifier.padding(end = 12.dp), 10.sp, tracking = 0.6f) { it.ink.copy(alpha = 0.8f) }
                Words(Format.split(laps[i]), size = 13.sp, tracking = 0.1f, align = TextAlign.End) { it.ink.copy(alpha = 0.75f) }
            }
        }
    }
}
