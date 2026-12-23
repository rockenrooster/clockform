package dev.clockform.clock.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.clockform.clock.R
import dev.clockform.clock.alarm.AlarmMath
import dev.clockform.clock.alarm.AlarmRepository
import dev.clockform.clock.audio.Sound
import dev.clockform.clock.core.Alarm
import dev.clockform.clock.core.AlarmTone
import dev.clockform.clock.core.Cue
import dev.clockform.clock.core.Pulse
import dev.clockform.clock.core.SettingsStore
import dev.clockform.clock.core.StyleId
import dev.clockform.clock.core.WakeTask
import dev.clockform.clock.styles.Styles
import kotlin.math.PI
import kotlin.math.sin

private val hours12 = Scale(12, true, 38.dp, { if (it == 0) "12" else "$it" }, { 2 })
private val hours24 = Scale(24, true, 34.dp, { "$it" }, { if (it % 6 == 0) 2 else 1 })
private val minutes = Scale(60, true, 14.dp, { if (it % 5 == 0) "%02d".format(it) else null }, { if (it % 15 == 0) 2 else if (it % 5 == 0) 1 else 0 })

/** Sets one alarm, while the world's own numerals show the time being dialled. */
@Composable
fun ColumnScope.AlarmSheet() {
    val stage = LocalStage.current; val room = LocalRoom.current; val gate = LocalGate.current
    // The last draft stays on the sheet while it slides away.
    var kept by remember { mutableStateOf(stage.draft) }
    stage.draft?.let { kept = it }
    val a = kept ?: return
    fun set(b: Alarm) { if (stage.draft != null) stage.draft = b }
    val h24 = SettingsStore.is24h()
    val at = AlarmMath.nextOccurrence(a.hour, a.minute, a.days, System.currentTimeMillis(), java.time.ZoneId.systemDefault())
    LaunchedEffect(stage.draft?.hour, stage.draft?.minute, stage.draft?.days, stage.draft == null) { if (stage.draft != null) stage.scene.editAt = at }

    val deleted = stringResource(R.string.alarm_deleted); val undo = stringResource(R.string.undo)
    val savedText = stringResource(R.string.alarm_rings_in, Format.span(at - System.currentTimeMillis()))
    fun save() {
        val b = stage.draft ?: return
        AlarmRepository.upsert(b.copy(enabled = true)); stage.draft = null
        Fx.moment(Cue.ALARM_SET, Pulse.ALARM_SET); stage.close(quiet = true); stage.tell(savedText); gate.onScheduled()
    }
    // Pulled away with changes on it: they can still be kept.
    val notSaved = stringResource(if (a.id == 0) R.string.alarm_not_saved else R.string.alarm_changes_lost); val keep = stringResource(R.string.save)
    DisposableEffect(notSaved) {
        stage.onUnsaved = { b -> stage.tell(notSaved, keep) { AlarmRepository.upsert(b.copy(enabled = true)); Fx.moment(Cue.ALARM_SET, Pulse.ALARM_SET); gate.onScheduled() } }
        onDispose { stage.onUnsaved = null }
    }

    Title(stringResource(if (a.id == 0) R.string.alarm_new else R.string.alarm_edit)) {
        if (a.id != 0) BareButton(Icon.TRASH, stringResource(R.string.delete), {
            val old = AlarmRepository.get(a.id)
            AlarmRepository.delete(a.id); stage.draft = null; Fx.moment(Cue.ALARM_DELETE, Pulse.RESET, strength = 0.7f); stage.close(quiet = true)
            stage.tell(deleted, undo) { if (old != null) AlarmRepository.upsert(old) }
        }, cue = null)
        Button(stringResource(R.string.save), ::save, icon = Icon.CHECK, on = true, cue = null)
    }
    Column(Modifier.weight(1f).edges(10.dp, 30.dp).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(top = 10.dp, bottom = 40.dp)) {
        // ---- when ----
        val hourName = stringResource(R.string.hour); val minuteName = stringResource(R.string.minute)
        if (h24) Tape(hours24, a.hour, { h -> stage.draft?.let { set(it.copy(hour = h)) } }, hourName, "${a.hour}", Modifier.arrive(0))
        else Row(Modifier.arrive(0), verticalAlignment = Alignment.CenterVertically) {
            Tape(hours12, a.hour % 12, { h -> stage.draft?.let { set(it.copy(hour = it.hour / 12 * 12 + h)) } }, hourName, "${a.hour}", Modifier.weight(1f))
            Spacer(Modifier.width(10.dp))
            val ap = java.text.DateFormatSymbols.getInstance().amPmStrings
            Column(Modifier.width(62.dp), Arrangement.spacedBy(4.dp)) { for (k in 0..1) Button(ap[k], { set(a.copy(hour = a.hour % 12 + 12 * k)) }, Modifier.fillMaxWidth(), on = a.hour / 12 == k, height = 35.dp, size = 12.sp, role = Role.RadioButton, cue = Cue.DETENT_MAJOR, pad = 6.dp) }
        }
        Spacer(Modifier.height(10.dp))
        Tape(minutes, a.minute, { m -> stage.draft?.let { set(it.copy(minute = m)) } }, minuteName, "${a.minute}", Modifier.arrive(1))
        Spacer(Modifier.height(16.dp))
        // ---- which days ----
        Row(Modifier.fillMaxWidth().arrive(2), Arrangement.SpaceBetween) {
            val letters = Format.letters; val names = Format.names
            // The week starts where the phone's language starts it.
            val first = (java.util.Calendar.getInstance().firstDayOfWeek + 5) % 7
            for (k in 0..6) { val d = (first + k) % 7; val on = a.days and (1 shl d) != 0
                Plate({ set(a.copy(days = a.days xor (1 shl d))); Fx.cue(if (on) Cue.TOGGLE_OFF else Cue.TOGGLE_ON, 0.8f) }, Modifier.size(42.dp), on, names[d], Role.Checkbox, cue = null, round = true, pad = androidx.compose.foundation.layout.PaddingValues(0.dp)) { lit, _ -> Words(letters[d], Modifier.clearAndSetSemantics { }, 14.sp, tracking = 0f, align = TextAlign.Center) { it.material.ink(it, lit.value) } }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 10.dp).arrive(3), verticalAlignment = Alignment.CenterVertically) {
            Words(daysText(a.copy(enabled = true), at), Modifier.weight(1f), 13.sp, tracking = 0.5f) { it.dim.copy(alpha = 1f) }
            for ((t, m) in listOf(R.string.days_week to AlarmMath.WEEKDAYS, R.string.days_every to AlarmMath.EVERY_DAY)) { Spacer(Modifier.width(8.dp)); Button(stringResource(t), { set(a.copy(days = if (a.days == m) 0 else m)) }, height = 36.dp, size = 11.sp, on = a.days == m, pad = 12.dp) }
        }
        Spacer(Modifier.height(18.dp))
        Field(a.label, { t -> stage.draft?.let { set(it.copy(label = t)) } }, stringResource(R.string.label), Modifier.arrive(4), Icon.TAG)

        // ---- how it sounds ----
        Heading(stringResource(R.string.sound), icon = Icon.NOTE)
        Tones(a.tone) { set(a.copy(tone = it)) }
        val ramps = listOf(0, 15, 30, 60, 120, 300)
        Item(stringResource(R.string.alarm_ramp), stringResource(R.string.alarm_ramp_hint)) { Step(if (a.rampSeconds == 0) stringResource(R.string.off) else Format.length(a.rampSeconds * 1000L), { d -> val i = ramps.indexOfFirst { it >= a.rampSeconds }.coerceAtLeast(0); set(a.copy(rampSeconds = ramps[(i + d).coerceIn(0, ramps.size - 1)])) }, stringResource(R.string.alarm_ramp), width = 78.dp) }
        Item(stringResource(R.string.vibrate), null) { Toggle(a.vibrate, { set(a.copy(vibrate = it)) }, stringResource(R.string.vibrate)) }

        // ---- how it wakes ----
        Heading(stringResource(R.string.waking), icon = Icon.SUN)
        Item(stringResource(R.string.dawn), stringResource(R.string.dawn_hint))
        val dawns = listOf(0, 5, 10, 20, 30)
        Pick(dawns.map { if (it == 0) stringResource(R.string.off) else stringResource(R.string.minutes_short, it) }, dawns.indexOf(a.dawnMinutes).coerceAtLeast(0), { set(a.copy(dawnMinutes = dawns[it])) })
        Spacer(Modifier.height(14.dp))
        Item(stringResource(R.string.task), stringResource(when (a.task) { WakeTask.NONE -> R.string.task_none_hint; WakeTask.SUMS -> R.string.task_sums_hint; WakeTask.SHAKE -> R.string.task_shake_hint }))
        Pick(listOf(stringResource(R.string.task_none), stringResource(R.string.task_sums), stringResource(R.string.task_shake)), a.task.ordinal, { set(a.copy(task = WakeTask.entries[it])) })
        Spacer(Modifier.height(10.dp))
        Item(stringResource(R.string.snooze_length)) { Step(stringResource(R.string.minutes_short, a.snoozeMinutes), { d -> set(a.copy(snoozeMinutes = (a.snoozeMinutes + d).coerceIn(1, 30))) }, stringResource(R.string.snooze_length), width = 78.dp) }

        // ---- where it wakes ----
        Heading(stringResource(R.string.alarm_world), icon = Icon.EYE)
        val scroll = rememberScrollState()
        Row(Modifier.sides(scroll).horizontalScroll(scroll).padding(vertical = 6.dp), Arrangement.spacedBy(10.dp)) {
            WorldCard(null, a.style == null, 92.dp) { set(a.copy(style = null)) }
            for (s in Styles.all) WorldCard(s.id, a.style == s.id, 92.dp) { set(a.copy(style = s.id, tone = if (a.tone == AlarmTone.of(a.style ?: stage.scene.style)) AlarmTone.of(s.id) else a.tone)) }
        }
    }
}

/** The seventeen alarm tones; touching one chooses it and lets it be heard. */
@Composable
private fun Tones(chosen: AlarmTone, onPick: (AlarmTone) -> Unit) {
    val playing by Sound.previewing.collectAsState()
    val scroll = rememberScrollState()
    val here = LocalStage.current.scene.style
    // The world's own piece first, then the one for all of them, then the others.
    val order = remember(here) { listOf(AlarmTone.of(here), AlarmTone.DAWN) + AlarmTone.entries.filter { it != AlarmTone.DAWN && it.style != here } }
    LaunchedEffect(Unit) { val i = order.indexOf(chosen); if (i > 1) scroll.scrollTo(i * 380) }
    Row(Modifier.sides(scroll).horizontalScroll(scroll).padding(vertical = 8.dp), Arrangement.spacedBy(10.dp)) {
        for (t in order) {
            val live = playing == t
            Plate({ if (live) Sound.stopPreview() else { if (t != chosen) onPick(t); Sound.previewTone(t) } }, Modifier.height(50.dp), t == chosen, t.title, Role.RadioButton, cue = null) { lit, _ ->
                Playing(live) { it.material.ink(it, lit.value) }
                Spacer(Modifier.width(10.dp))
                Words(t.title, Modifier.clearAndSetSemantics { }, 13.sp, tracking = 0.4f) { it.material.ink(it, lit.value) }
            }
        }
    }
}

/** Five bars: still when silent, dancing while a tone plays. */
@Composable
private fun Playing(live: Boolean, color: (Ui) -> androidx.compose.ui.graphics.Color) {
    val ui = LocalUi.current
    val a = flow(live, 1f, 200f)
    val t = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(live) { if (live) while (true) { t.snapTo(0f); t.animateTo(1f, androidx.compose.animation.core.tween(2000, easing = androidx.compose.animation.core.LinearEasing)) } }
    Box(Modifier.size(20.dp, 16.dp).drawBehind {
        val w = size.width / 9f; val c = color(ui)
        for (k in 0..4) { val v = 0.22f + 0.10f * (k % 3) + a.value * 0.62f * (0.5f + 0.5f * sin((t.value * (3 + k % 3) + k * 0.23f) * 2f * PI.toFloat())); val h = size.height * v.coerceIn(0.12f, 1f); drawRect(c, androidx.compose.ui.geometry.Offset(k * 2f * w, (size.height - h) / 2f), androidx.compose.ui.geometry.Size(w * 1.1f, h)) }
    })
}
