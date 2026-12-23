package dev.clockform.clock.ui

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.clockform.clock.R
import dev.clockform.clock.alarm.TimerController
import dev.clockform.clock.core.Cue
import dev.clockform.clock.core.Mode
import dev.clockform.clock.core.Pulse
import dev.clockform.clock.core.SettingsStore
import dev.clockform.clock.core.TimerSnapshot
import dev.clockform.clock.core.TimerSnapshot.State
import kotlinx.coroutines.delay

/** The one large button of a page: play and pause in one shape, and a ring for how far things are. */
@Composable
fun BigButton(running: Boolean, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 98.dp, ring: () -> Float = { -1f }) {
    val ui = LocalUi.current
    val t = flow(running, 0.7f, 380f)
    Box(modifier.size(size), Alignment.Center) {
        Box(Modifier.matchParentSize().drawBehind {
            val f = ring(); if (f < 0f) return@drawBehind
            val all = this.size; val w = 3.dp.toPx(); val o = Offset(w / 2, w / 2); val s = Size(all.width - w, all.height - w)
            if (ui.material.angular) { drawRect(ui.ink.copy(alpha = 0.22f), Offset(0f, all.height - w), Size(all.width, w)); drawRect(ui.accent, Offset(0f, all.height - w), Size(all.width * f, w)) }
            else { drawArc(ui.ink.copy(alpha = 0.20f), 0f, 360f, false, o, s, style = Stroke(w)); drawArc(ui.accent, -90f, 360f * f, false, o, s, style = Stroke(w, cap = StrokeCap.Round)) }
        })
        RoundButton(Icon.PLAY, label, onClick, size = size * 0.816f, on = true, cue = null, iconSize = size * 0.35f, t = { t.value })
    }
}

@Composable
fun BoxScope.TimerPage() {
    val stage = LocalStage.current; val gate = LocalGate.current; val room = LocalRoom.current
    val s by SettingsStore.state.collectAsState()
    val timers by TimerController.timers.collectAsState()
    val t by TimerController.state.collectAsState()
    val active = timers.filter { it.state != State.IDLE }
    /** Dialling a further timer while others run. */
    var adding by remember { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var dial by rememberSaveable { mutableIntStateOf(-1) }
    if (dial < 0) dial = Lengths.timer.near(t.durationMs.takeIf { it > 0L && !t.isInterval } ?: 300_000L)
    val dialling = adding || t.state == State.IDLE
    val gone = stringResource(R.string.timer_removed); val undo = stringResource(R.string.undo)
    val ms = Lengths.timer.ms(dial)
    LaunchedEffect(dialling, ms, stage.mode, stage.round) { stage.scene.dialMs = if (stage.mode != Mode.TIMER) -1L else if (stage.round > 0L) stage.round else if (dialling) ms else -1L }
    // A new timer has come (an interval, one set by voice): the draft has had its time.
    val newest = timers.maxOfOrNull { it.id } ?: 0; var known by remember { mutableIntStateOf(newest) }
    LaunchedEffect(newest) { if (newest > known) adding = false; known = newest }
    BackHandler(adding) { adding = false }
    // A timer at rest keeps its name; the field shows it, so it can be changed or taken away.
    LaunchedEffect(t.id, t.state, adding) { if (!adding && t.state == State.IDLE) name = t.label }

    fun begin(length: Long) {
        if (active.size >= 8) return
        val label = name.trim()
        if (active.isEmpty() && label == t.label) TimerController.start(length) else { val id = TimerController.create(length, label); if (id != 0) for (x in timers) if (x.state == State.IDLE) TimerController.remove(x.id) }
        adding = false; name = ""
        Fx.moment(Cue.START, Pulse.START); gate.onScheduled()
    }

    Controls(Mode.TIMER) {
        // Also when a timer that has had its day is in front: what still runs is never out of sight.
        val beside = active.size > 1 || active.isNotEmpty() && dialling
        if (beside) Capsules(active, if (dialling) 0 else t.id, { TimerController.focus(it); adding = false }, if (dialling) { { adding = false; if (t.state == State.IDLE) TimerController.focus(active.first().id) } } else null)
        if (dialling) {
            val said = Format.length(ms)
            Column(Modifier.fillMaxWidth().widthIn(max = 460.dp).padding(horizontal = 20.dp)) {
                Tape(Lengths.timer.scale, dial, { dial = it }, stringResource(R.string.timer_length), said, Modifier.arrive(0), if (room.tight) 60.dp else 74.dp)
                val presetKept = stringResource(R.string.preset_kept, said); val presetGone = stringResource(R.string.preset_removed); val undo = stringResource(R.string.undo)
                val scroll = rememberScrollState()
                // On a phone on its side the other timers need this line.
                if (!room.tight || !beside) Row(Modifier.fillMaxWidth().padding(vertical = if (room.tight) 4.dp else 8.dp).sides(scroll).horizontalScroll(scroll).arrive(1), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    for (p in s.presets) Button(Format.length(p), { dial = Lengths.timer.near(p); Fx.cue(Cue.TIMER_SET, 0.7f) }, height = 40.dp, size = 12.sp, on = p == ms, cue = null, pad = 14.dp, onLong = {
                        val old = s.presets; SettingsStore.update { it.copy(presets = it.presets - p) }; stage.tell(presetGone, undo) { SettingsStore.update { it.copy(presets = old) } }
                    })
                    if (ms !in s.presets && s.presets.size < 12) RoundButton(Icon.PLUS, stringResource(R.string.preset_keep), { SettingsStore.update { it.copy(presets = (it.presets + ms).sorted()) }; stage.tell(presetKept) }, size = 40.dp)
                }
            }
            var naming by remember { mutableStateOf(false) }
            if (naming || name.isNotEmpty()) Field(name, { name = it }, stringResource(R.string.timer_name), Modifier.widthIn(max = 420.dp).padding(horizontal = 20.dp, vertical = 4.dp), Icon.TAG, onDone = { naming = false })
            Row(Modifier.fillMaxWidth().padding(top = if (room.tight) 0.dp else 6.dp, bottom = if (room.tight) 2.dp else 10.dp).arrive(2), Arrangement.spacedBy(22.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
                RoundButton(Icon.REPEAT, stringResource(R.string.intervals), { stage.open(Panel.INTERVAL) }, size = 56.dp)
                BigButton(false, stringResource(R.string.start), { begin(ms) }, size = if (room.tight) 84.dp else 98.dp)
                RoundButton(Icon.TAG, stringResource(R.string.timer_name), { naming = !naming }, size = 56.dp, on = naming)
            }
        } else {
            val running = t.state == State.RUNNING
            val left = remember { Animatable(1f) }
            val around = with(LocalDensity.current) { 98.dp.toPx() } * 3.14f
            LaunchedEffect(t) {
                // The ring moves with the time itself, a pixel at a time: more often would only be work.
                left.animateTo(t.fractionAt(SystemClock.elapsedRealtime() + if (running) 300L else 0L), if (running) tween(300) else spring(1f, 300f))
                val pixel = (t.durationMs / around).toLong().coerceIn(16L, 1000L)
                while (running) { left.snapTo(t.fractionAt(SystemClock.elapsedRealtime())); delay(pixel) }
            }
            Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 14.dp).arrive(0, key = t.id), Arrangement.spacedBy(22.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
                RoundButton(Icon.RESET, stringResource(R.string.reset), { dial = Lengths.timer.near(t.durationMs.takeIf { !t.isInterval } ?: ms); Fx.moment(Cue.RESET, Pulse.RESET); if (active.size > 1) stage.drop(t, gone, undo) else TimerController.reset(t.id) }, size = 56.dp, cue = null)
                BigButton(running, stringResource(if (running) R.string.action_pause else R.string.action_resume), {
                    if (running) { Fx.moment(Cue.PAUSE, Pulse.STOP, strength = 0.7f); TimerController.pause(t.id) } else if (t.state == State.RINGING) TimerController.reset(t.id) else { Fx.moment(Cue.RESUME, Pulse.START, strength = 0.7f); TimerController.resume(t.id); gate.onScheduled() }
                }, ring = { left.value })
                if (t.isInterval) RoundButton(Icon.PLUS, stringResource(R.string.timer_another), { adding = true }, size = 56.dp, enabled = active.size < 8)
                else Plate({ TimerController.addMs(60_000L, t.id); Fx.moment(Cue.TIMER_SET, Pulse.TIMER_SET, strength = 0.5f) }, Modifier.size(56.dp), label = stringResource(R.string.action_add_minute), cue = null, round = true, pad = PaddingValues(0.dp)) { lit, _ -> Words("+1:00", Modifier.clearAndSetSemantics { }, 13.sp, tracking = 0f, align = TextAlign.Center) { it.material.ink(it, lit.value) } }
            }
            if (!t.isInterval) Button(stringResource(R.string.timer_another), { adding = true; name = "" }, Modifier.padding(bottom = 10.dp).arrive(1, key = t.id), Icon.PLUS, height = 42.dp, size = 12.sp, enabled = active.size < 8)
        }
    }
}

/** Every timer that is not at rest, each with its own ring; behind them the one being added, if there is one: a touch drops it. */
@Composable
private fun Capsules(list: List<TimerSnapshot>, focused: Int, onFocus: (Int) -> Unit, onDrop: (() -> Unit)?) {
    val stage = LocalStage.current; val ui = LocalUi.current
    now(1000L)
    val gone = stringResource(R.string.timer_removed); val undo = stringResource(R.string.undo)
    val scroll = rememberScrollState()
    LaunchedEffect(onDrop != null) { if (onDrop != null) { withFrameNanos { }; scroll.animateScrollTo(scroll.maxValue) } }
    Row(Modifier.fillMaxWidth().sides(scroll).horizontalScroll(scroll).padding(horizontal = 18.dp, vertical = if (LocalRoom.current.tight) 4.dp else 10.dp), Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)) {
        for (t in list) androidx.compose.runtime.key(t.id) {
            val e = SystemClock.elapsedRealtime(); val f = t.fractionAt(e)
            Plate({ onFocus(t.id) }, Modifier.height(50.dp).arrive(0, key = t.id), t.id == focused, t.label.ifEmpty { Format.length(t.durationMs) }, cue = Cue.DETENT_MAJOR, onLong = { stage.drop(t, gone, undo) }, pad = PaddingValues(horizontal = 14.dp)) { lit, _ ->
                Box(Modifier.size(20.dp).drawBehind { val c = ui.material.ink(ui, lit.value); val w = 2.4.dp.toPx(); drawArc(c.copy(alpha = 0.25f), 0f, 360f, false, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), style = Stroke(w)); drawArc(c, -90f, -360f * f, false, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), style = Stroke(w, cap = StrokeCap.Round)) }, Alignment.Center) { if (t.state == State.PAUSED) Glyph(Icon.PLAY, size = 9.dp, t = { 1f }) { it.material.ink(it, lit.value) } }
                Spacer(Modifier.width(10.dp))
                Column {
                    if (t.label.isNotEmpty() || t.isInterval) Words(if (t.isInterval) (if (t.label.isNotEmpty()) t.label + " " else "") + "${t.round}/${t.rounds}" else t.label, Modifier.widthIn(max = 110.dp), 10.sp, tracking = 0.3f, caps = false, plain = true) { it.material.ink(it, lit.value).copy(alpha = 0.85f) }
                    Words(Format.countdown(t.remainingAt(e)), size = 15.sp, tracking = 0.2f) { it.material.ink(it, lit.value) }
                }
            }
        }
        if (onDrop != null) Plate(onDrop, Modifier.height(50.dp).arrive(0), true, stringResource(R.string.timer_new_cancel), cue = Cue.TOGGLE_OFF, pad = PaddingValues(start = 16.dp, end = 12.dp)) { lit, _ ->
            Words(stringResource(R.string.timer_new), Modifier.clearAndSetSemantics { }, 13.sp, tracking = 0.4f) { it.material.ink(it, lit.value) }
            Spacer(Modifier.width(8.dp)); Glyph(Icon.PLUS, size = 14.dp, t = { 1f }) { it.material.ink(it, lit.value) }
        }
    }
}

/** Removes a timer; a touch on the note brings it back. */
private fun Stage.drop(t: TimerSnapshot, said: String, undo: String) {
    TimerController.remove(t.id)
    if (t.state == State.RINGING) tell(said) else tell(said, undo) { TimerController.restore(t) }
}

// ---------------------------------------------------------------- intervals

private class Drill(val name: Int, val work: Long, val rest: Long, val rounds: Int)
private val drills = listOf(Drill(R.string.drill_focus, 1_500_000L, 300_000L, 4), Drill(R.string.drill_tabata, 20_000L, 10_000L, 8), Drill(R.string.drill_circuit, 45_000L, 15_000L, 10), Drill(R.string.drill_boxing, 180_000L, 60_000L, 6), Drill(R.string.drill_breath, 10_000L, 5_000L, 12))

/** Work and rest in turn, with a chime between them. */
@Composable
fun ColumnScope.IntervalSheet() {
    val stage = LocalStage.current; val ui = LocalUi.current; val gate = LocalGate.current
    var work by rememberSaveable { mutableIntStateOf(Lengths.span.near(1_500_000L)) }
    var rest by rememberSaveable { mutableIntStateOf(Lengths.span.near(300_000L)) }
    var rounds by rememberSaveable { mutableIntStateOf(4) }
    val w = Lengths.span.ms(work).coerceAtLeast(5000L); val r = Lengths.span.ms(rest); val total = w * rounds + r * (rounds - 1)
    // The numerals show the first round as it will be.
    val open = stage.panel == Panel.INTERVAL; val first = stringResource(R.string.hero_round, 1, rounds)
    LaunchedEffect(open, w, first) { stage.round = if (open) w else -1L; stage.scene.caption = if (open) first else null }
    Title(stringResource(R.string.intervals)) {
        Button(stringResource(R.string.start), {
            val idle = TimerController.timers.value.filter { it.state == State.IDLE }
            if (TimerController.createInterval(w, r, rounds) != 0) { idle.forEach { TimerController.remove(it.id) }; Fx.moment(Cue.START, Pulse.START); stage.close(quiet = true); gate.onScheduled() }
        }, icon = Icon.PLAY, on = true, cue = null)
    }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 30.dp)) {
        val scroll = rememberScrollState()
        Row(Modifier.sides(scroll).horizontalScroll(scroll).padding(vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
            for (d in drills) Button(stringResource(d.name), { work = Lengths.span.near(d.work); rest = Lengths.span.near(d.rest); rounds = d.rounds }, height = 40.dp, size = 12.sp, on = d.work == w && d.rest == r && d.rounds == rounds, cue = Cue.DETENT_MAJOR, pad = 14.dp)
        }
        // What it will look like: a tall bar for each round, a low one for each rest.
        val a = animateFloatAsState(w.toFloat() / total, spring(0.8f, 300f), label = "work"); val b = animateFloatAsState(r.toFloat() / total, spring(0.8f, 300f), label = "rest")
        Box(Modifier.fillMaxWidth().padding(vertical = 10.dp).height(44.dp).drawBehind {
            var x = 0f; val g = 2.dp.toPx()
            for (k in 0 until rounds) {
                val ww = a.value * size.width; drawRect(ui.accent, Offset(x, 0f), Size((ww - g).coerceAtLeast(1f), size.height)); x += ww
                if (k < rounds - 1) { val rw = b.value * size.width; if (rw > 0.5f) drawRect(ui.ink.copy(alpha = 0.45f), Offset(x, size.height * 0.62f), Size((rw - g).coerceAtLeast(0.5f), size.height * 0.38f)); x += rw }
            }
        })
        Words(stringResource(R.string.interval_total, Format.length(total)), size = 13.sp, tracking = 0.6f) { it.dim.copy(alpha = 1f) }
        Item(stringResource(R.string.interval_work) + "  ·  " + Format.length(w))
        Tape(Lengths.span.scale, work, { work = it }, stringResource(R.string.interval_work), Format.length(w), height = 66.dp)
        Item(stringResource(R.string.interval_rest) + "  ·  " + if (r == 0L) stringResource(R.string.off) else Format.length(r))
        Tape(Lengths.span.scale, rest, { rest = it }, stringResource(R.string.interval_rest), Format.length(r), height = 66.dp)
        Item(stringResource(R.string.interval_rounds)) { Step("$rounds", { rounds = (rounds + it).coerceIn(1, 99) }, stringResource(R.string.interval_rounds), width = 64.dp) }
    }
}
