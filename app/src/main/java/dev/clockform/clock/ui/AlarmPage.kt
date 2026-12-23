package dev.clockform.clock.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.clockform.clock.R
import dev.clockform.clock.alarm.AlarmMath
import dev.clockform.clock.alarm.AlarmRepository
import dev.clockform.clock.core.Alarm
import dev.clockform.clock.core.AlarmTone
import dev.clockform.clock.core.Cue
import dev.clockform.clock.core.Mode
import dev.clockform.clock.core.Pulse
import dev.clockform.clock.core.SettingsStore
import dev.clockform.clock.core.WakeTask
import java.util.Calendar
import kotlinx.coroutines.delay

/** Content fades out at the edges it scrolls under. */
fun Modifier.edges(top: Dp = 18.dp, bottom: Dp = 28.dp): Modifier = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
    drawContent()
    if (top > 0.dp) drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black), 0f, top.toPx()), blendMode = BlendMode.DstIn)
    if (bottom > 0.dp) drawRect(Brush.verticalGradient(listOf(Color.Black, Color.Transparent), size.height - bottom.toPx(), size.height), blendMode = BlendMode.DstIn)
}

/** A row that goes on beyond its ends fades out there, on each side only as long as there is more. */
fun Modifier.sides(s: ScrollState, w: Dp = 30.dp): Modifier = graphicsLayer { compositingStrategy = if (s.maxValue in 1 until Int.MAX_VALUE) CompositingStrategy.Offscreen else CompositingStrategy.Auto }.drawWithContent {
    drawContent()
    if (s.maxValue !in 1 until Int.MAX_VALUE) return@drawWithContent
    val f = w.toPx(); val l = (s.value / f).coerceIn(0f, 1f); val r = ((s.maxValue - s.value) / f).coerceIn(0f, 1f)
    if (l > 0f) drawRect(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 1f - l), Color.Black), 0f, f), size = Size(f, size.height), blendMode = BlendMode.DstIn)
    if (r > 0f) drawRect(Brush.horizontalGradient(listOf(Color.Black, Color.Black.copy(alpha = 1f - r)), size.width - f, size.width), Offset(size.width - f, 0f), Size(f, size.height), blendMode = BlendMode.DstIn)
}

/** What a new alarm starts as: tomorrow morning, or an hour from now during the day. */
fun freshAlarm(): Alarm {
    val c = Calendar.getInstance(); val h = c.get(Calendar.HOUR_OF_DAY)
    return if (h in 5..18) { c.add(Calendar.HOUR_OF_DAY, 1); Alarm(0, c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE) / 5 * 5, tone = AlarmTone.of(SettingsStore.value.style)) } else Alarm(0, 7, 0, tone = AlarmTone.of(SettingsStore.value.style))
}

/** Days in words: "Weekdays", "Mon Wed Fri", "Tomorrow". */
@Composable
fun daysText(a: Alarm, at: Long): String = when (a.days and AlarmMath.EVERY_DAY) {
    0 -> if (!a.enabled) stringResource(R.string.days_once) else when (Format.daysAhead(at)) { 0 -> stringResource(R.string.today); 1 -> stringResource(R.string.tomorrow); else -> Format.weekday(at) }
    AlarmMath.EVERY_DAY -> stringResource(R.string.days_every)
    AlarmMath.WEEKDAYS -> stringResource(R.string.days_week)
    AlarmMath.WEEKEND -> stringResource(R.string.days_weekend)
    else -> { val n = Format.names; (0..6).filter { a.days and (1 shl it) != 0 }.joinToString(" ") { n[it] } }
}

@Composable
fun BoxScope.AlarmPage() {
    val stage = LocalStage.current; val room = LocalRoom.current; val ui = LocalUi.current
    val alarms by AlarmRepository.alarms.collectAsState()
    val list = rememberLazyListState(); val opened = remember { android.os.SystemClock.uptimeMillis() }
    val add = @Composable { m: Modifier ->
        val turn = flow(stage.panel == Panel.ALARM)
        RoundButton(Icon.PLUS, stringResource(R.string.alarm_new), { stage.edit(freshAlarm()) }, m, 66.dp, on = true, t = { turn.value })
    }
    Controls(Mode.ALARM) {
        if (alarms.isEmpty()) {
            Column(
                Modifier.padding(horizontal = 24.dp).widthIn(max = 420.dp).fillMaxWidth().arrive(1).drawBehind { with(ui.material) { plate(ui, corner(size.height).coerceAtMost(24.dp.toPx()), 0f, 0f) } }.padding(horizontal = 24.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Words(stringResource(R.string.alarms_none), size = 19.sp, align = TextAlign.Center, fit = true)
                Words(stringResource(R.string.alarms_none_hint), Modifier.padding(top = 10.dp), 15.sp, caps = false, plain = true, align = TextAlign.Center, lines = 3) { it.ink.copy(alpha = 0.86f) }
            }
            add(Modifier.padding(top = 18.dp, bottom = 10.dp))
        } else {
            // Room for the rows there are, as far as the numerals can spare it.
            val rows: @Composable (Modifier) -> Unit = { m ->
                LazyColumn(m.edges(12.dp, 20.dp), list, PaddingValues(start = 16.dp, end = if (room.wide) 0.dp else 16.dp, top = 12.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    itemsIndexed(alarms, key = { _, a -> a.id }) { i, a -> AlarmRow(a, Modifier.animateItem(placementSpec = spring(0.8f, 320f)).arrive(i, since = if (i > 4) opened else 0L)) }
                }
            }
            val all = (84 * alarms.size + 18).dp
            if (room.wide) Row(Modifier.fillMaxWidth().height(all), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { rows(Modifier.weight(1f).fillMaxHeight()); add(Modifier) }
            else { rows(Modifier.fillMaxWidth().height(minOf(room.h * 0.36f, all))); add(Modifier.padding(top = 4.dp, bottom = 10.dp)) }
        }
    }
}

@Composable
private fun AlarmRow(a: Alarm, modifier: Modifier) {
    val stage = LocalStage.current; val ui = LocalUi.current
    val h24 = SettingsStore.is24h()
    val (time, half) = Format.clock(a.hour, a.minute, h24)
    val at = if (a.enabled) AlarmRepository.scheduledAt(a.id).takeIf { it > 0L } ?: AlarmRepository.nextTrigger(a, System.currentTimeMillis()) else 0L
    val snoozed = a.enabled && a.snoozeUntil > System.currentTimeMillis(); val skipping = a.enabled && a.skipUntil > System.currentTimeMillis()
    val days = daysText(a, at)
    val sub = when {
        snoozed -> stringResource(R.string.snoozed_until_short, Format.clockText(a.snoozeUntil, h24))
        skipping -> stringResource(R.string.skipping_until, Format.date(at))
        else -> days
    }
    val bright = flow(a.enabled, 1f, 300f)
    Press({ stage.edit(a) }, modifier.fillMaxWidth().height(74.dp), "$time $half, $sub ${a.label}", cue = Cue.TAP) { press ->
        Box(Modifier.matchParentSize().body(ui, { press.value }, { 0f }))
        Row(Modifier.fillMaxSize().padding(start = 20.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).graphicsLayer { alpha = 0.48f + 0.52f * bright.value }.clearAndSetSemantics { }) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Words(time, size = 30.sp, tracking = 0.25f)
                    if (half.isNotEmpty()) Words(half, Modifier.padding(start = 6.dp, bottom = 5.dp), 12.sp)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (snoozed) Glyph(Icon.SNOOZE, Modifier.padding(end = 6.dp), 13.dp) { it.accent }
                    // When it rings comes first; the label takes what is left.
                    Words(sub, size = 12.sp, tracking = 0.4f) { if (snoozed || skipping) it.accent else it.ink.copy(alpha = 0.80f) }
                    if (a.label.isNotEmpty()) Words("  ·  " + a.label, Modifier.weight(1f, false), 12.sp, caps = false, plain = true) { it.ink.copy(alpha = 0.80f) }
                    if (a.dawnMinutes > 0) Glyph(Icon.SUN, Modifier.padding(start = 8.dp), 13.dp) { it.accent }
                    if (a.task == WakeTask.SHAKE) Glyph(Icon.SHAKE, Modifier.padding(start = 6.dp), 13.dp) { it.accent }
                    if (a.task == WakeTask.SUMS) Glyph(Icon.SUM, Modifier.padding(start = 6.dp), 13.dp) { it.accent }
                }
            }
            if (snoozed) BareButton(Icon.STOP, stringResource(R.string.snooze_cancel), { AlarmRepository.cancelSnooze(a.id) }, size = 18.dp)
            else if (a.enabled && a.days != 0) {
                val skipTold = stringResource(R.string.skipped_next); val undo = stringResource(R.string.undo)
                BareButton(if (skipping) Icon.RESET else Icon.SKIP, stringResource(if (skipping) R.string.skip_undo else R.string.skip_next), {
                    if (skipping) AlarmRepository.unskip(a.id) else { AlarmRepository.skipNext(a.id); stage.tell(skipTold, undo) { AlarmRepository.unskip(a.id) } }
                }, size = 17.dp) { it.ink.copy(alpha = 0.8f) }
            }
            val gate = LocalGate.current
            Toggle(a.enabled, { on ->
                AlarmRepository.setEnabled(a.id, on)
                if (on) { Fx.pulse(Pulse.ALARM_SET, strength = 0.6f); gate.onScheduled() }
            }, "$time $half")
        }
    }
}
