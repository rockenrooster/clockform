package dev.clockform.clock.ui

import android.icu.text.TimeZoneNames
import android.os.SystemClock
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.clockform.clock.R
import dev.clockform.clock.alarm.AlarmRepository
import dev.clockform.clock.alarm.StopwatchController
import dev.clockform.clock.alarm.TimerController
import dev.clockform.clock.core.Cue
import dev.clockform.clock.core.Mode
import dev.clockform.clock.core.SettingsStore
import dev.clockform.clock.core.TimerSnapshot
import java.util.Locale
import java.util.TimeZone

/** The city a time zone is named after, in the phone's language. */
fun cityName(zone: String): String = try { TimeZoneNames.getInstance(Locale.getDefault()).getExemplarLocationName(zone) } catch (_: Throwable) { null } ?: zone.substringAfterLast('/').replace('_', ' ')

/** The clock's complications: what comes next, what is running, what time it is elsewhere. */
@Composable
fun BoxScope.ClockPage() {
    val stage = LocalStage.current; val ui = LocalUi.current; val room = LocalRoom.current
    val s by SettingsStore.state.collectAsState()
    val next by AlarmRepository.nextAlarmAt.collectAsState()
    val timers by TimerController.timers.collectAsState()
    val watch by StopwatchController.state.collectAsState()
    val h24 = SettingsStore.is24h()
    var place by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(place, s.cities) {
        if (place != null && place !in s.cities) place = null
        stage.scene.zone = place?.let { TimeZone.getTimeZone(it) }; stage.scene.caption = place?.let { cityName(it) }
    }
    LaunchedEffect(stage.mode) { if (stage.mode != Mode.CLOCK) place = null }
    val away = stage.quiet
    val all = animateFloatAsState(if (stage.bedside || stage.greeting) 0f else 1f, tween(500), label = "row")
    val quiet = animateFloatAsState(if (away) 0f else 1f, tween(if (away) 1400 else 260), label = "quiet")
    Controls(Mode.CLOCK) {
        val scroll = rememberScrollState()
        var globe by remember { mutableIntStateOf(0) }
        var view by remember { mutableIntStateOf(0) }
        Box(Modifier.graphicsLayer { alpha = all.value }.height(64.dp).onSizeChanged { view = it.width }, Alignment.Center) {
            Row(
                // Left alone, only what tells something stays, and it moves to the middle.
                Modifier.graphicsLayer {
                    val gone = globe + 10.dp.toPx(); val rest = view + scroll.maxValue - gone
                    translationX = (1f - quiet.value) * (if (scroll.maxValue == 0) gone / 2f else if (rest <= view) (view - rest) / 2f + scroll.value else 0f)
                }.sides(scroll).horizontalScroll(scroll).padding(horizontal = 18.dp, vertical = 8.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
            ) {
                if (next > 0L) {
                    val at = Format.clockText(next, h24); val d = Format.daysAhead(next)
                    val text = if (d in 0..1 && next - System.currentTimeMillis() < 20 * 3_600_000L) at else "${Format.weekday(next)} $at"
                    Chip(Icon.ALARM, text, stringResource(R.string.next_alarm_at, text), { if (away) 0.62f else 1f }) { stage.go(Mode.ALARM) }
                }
                for (t in timers) if (t.state == TimerSnapshot.State.RUNNING || t.state == TimerSnapshot.State.PAUSED) {
                    val left = if (t.state == TimerSnapshot.State.RUNNING) { now(1000L); t.remainingAt(SystemClock.elapsedRealtime()) } else t.remainingMs
                    Chip(Icon.TIMER, (if (t.label.isNotEmpty()) "${t.label}  " else "") + Format.countdown(left), stringResource(R.string.mode_timer), { if (away) 0.62f else 1f }, ring = t.fractionAt(SystemClock.elapsedRealtime())) { TimerController.focus(t.id); stage.go(Mode.TIMER) }
                }
                if (watch.running) { now(1000L); Chip(Icon.STOPWATCH, Format.countdown(watch.elapsedAt(SystemClock.elapsedRealtime()) - 999L), stringResource(R.string.mode_stopwatch), { if (away) 0.62f else 1f }) { stage.go(Mode.STOPWATCH) } }
                if (s.cities.isNotEmpty()) {
                    val at = now(60_000L)
                    for (c in s.cities) {
                        val z = TimeZone.getTimeZone(c); val shift = Math.floorDiv(at + z.getOffset(at), 86_400_000L) - Math.floorDiv(at + TimeZone.getDefault().getOffset(at), 86_400_000L)
                        Chip(null, "${cityName(c)}  ${Format.clockText(at, h24, z)}" + if (shift > 0) " +1" else if (shift < 0) " \u22121" else "", cityName(c), { 0.62f + 0.38f * quiet.value }, on = place == c) { place = if (place == c) null else c; Fx.cue(Cue.DETENT_MAJOR) }
                    }
                }
                Chip(Icon.GLOBE, if (s.cities.isEmpty()) stringResource(R.string.world_clock) else null, stringResource(R.string.cities_edit), { quiet.value }, Modifier.onSizeChanged { globe = it.width }) { stage.open(Panel.CITIES) }
            }
        }
    }
}

@Composable
private fun Chip(icon: Icon?, text: String?, label: String, shown: () -> Float, modifier: Modifier = Modifier, on: Boolean = false, ring: Float = -1f, onClick: () -> Unit) {
    val ui = LocalUi.current
    Plate(onClick, modifier.height(48.dp).graphicsLayer { alpha = shown() }.padding(vertical = 4.dp), on, label, pad = PaddingValues(horizontal = if (text == null) 10.dp else 14.dp)) { lit, _ ->
        if (icon != null) Box(contentAlignment = Alignment.Center) {
            Glyph(icon, Modifier.padding(if (ring >= 0f) 5.dp else 0.dp), size = if (ring >= 0f) 13.dp else 17.dp) { it.material.ink(it, lit.value) }
            if (ring >= 0f) Box(Modifier.matchParentSize().drawBehind { val w = 2.dp.toPx(); drawArc(ui.accent.copy(alpha = 0.25f), 0f, 360f, false, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), style = Stroke(w)); drawArc(ui.accent, -90f, -360f * ring, false, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), style = Stroke(w, cap = StrokeCap.Round)) })
        }
        if (icon != null && text != null) Spacer(Modifier.width(8.dp))
        if (text != null) Words(text, Modifier.clearAndSetSemantics { }, 13.sp, tracking = 0.5f) { it.material.ink(it, lit.value) }
    }
}
