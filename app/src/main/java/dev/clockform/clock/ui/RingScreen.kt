package dev.clockform.clock.ui

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.clockform.clock.R
import dev.clockform.clock.alarm.RingKind
import dev.clockform.clock.alarm.RingSession
import dev.clockform.clock.alarm.RingState
import dev.clockform.clock.core.Cue
import dev.clockform.clock.core.HeroBox
import dev.clockform.clock.core.Pulse
import dev.clockform.clock.core.SceneState
import dev.clockform.clock.core.WakeTask
import kotlin.math.abs
import kotlin.math.sqrt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The controls of a ringing alarm or timer over its world: snoozing is one touch anywhere on a wide plate, stopping is
 * a pull to the right (and a task, if the alarm asks for one).
 */
@Composable
fun RingScreen(ui: Ui, scene: SceneState, s: RingSession, leaving: Boolean, taskFirst: Boolean, onSnooze: () -> Unit, onStop: () -> Unit) {
    var working by remember(s.token) { mutableStateOf(taskFirst && s.task != WakeTask.NONE) }
    LaunchedEffect(taskFirst) { if (taskFirst && s.task != WakeTask.NONE) working = true } // asked for while the screen was already there
    CompositionLocalProvider(LocalUi provides ui) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val wide = maxWidth > maxHeight; val density = LocalDensity.current; val w = maxWidth; val h = maxHeight
            var under by remember { mutableFloatStateOf(Float.NaN) }
            LaunchedEffect(w, h, working, leaving, under) {
                if (!wide && under.isNaN()) return@LaunchedEffect
                with(density) {
                    scene.box = when {
                        leaving -> HeroBox(24.dp.toPx(), h.toPx() * 0.24f, w.toPx() - 24.dp.toPx(), h.toPx() * 0.72f)
                        wide -> HeroBox(32.dp.toPx(), h.toPx() * 0.12f, w.toPx() * 0.54f, h.toPx() * 0.86f)
                        else -> HeroBox(20.dp.toPx(), h.toPx() * 0.08f, w.toPx() - 20.dp.toPx(), minOf(h.toPx() * if (working) 0.42f else 0.55f, under - 12.dp.toPx()))
                    }
                }
            }
            Box(Modifier.fillMaxSize().pointerInput(Unit) { awaitEachGesture { val d = awaitFirstDown(); scene.touch(d.position.x, d.position.y, 0); while (true) { val c = awaitPointerEvent().changes.first(); scene.touch(c.position.x, c.position.y, if (c.pressed) 1 else 2); if (!c.pressed) break } } })
            val a = animateFloatAsState(if (leaving) 0f else 1f, tween(420), label = "ring")
            Column(
                Modifier.align(if (wide) Alignment.CenterEnd else Alignment.BottomCenter).then(if (wide) Modifier.width(w * 0.42f) else Modifier.fillMaxWidth().widthIn(max = 520.dp))
                    .onGloballyPositioned { if (!leaving) under = it.positionInRoot().y }
                    .graphicsLayer { alpha = a.value; translationY = (1f - a.value) * 50.dp.toPx() }.padding(start = 24.dp, end = 24.dp, bottom = if (wide) 12.dp else 40.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (working && !leaving) {
                    if (s.task == WakeTask.SHAKE && hasMotion(LocalContext.current)) Shaking(onStop) else Sums(h < 440.dp, onStop)
                    if (s.kind == RingKind.ALARM) Button(stringResource(R.string.ring_snooze, s.snoozeMinutes), onSnooze, Modifier.padding(top = if (h < 440.dp) 6.dp else 14.dp), Icon.SNOOZE, height = if (h < 440.dp) 42.dp else 50.dp, cue = null)
                    return@Column
                }
                Words(s.title, Modifier.arrive(1), 26.sp, align = TextAlign.Center, lines = 2, halo = true, fit = true)
                val sub = when { s.kind == RingKind.DAWN -> s.subtitle; s.kind == RingKind.TIMER -> s.subtitle + since(s.firedElapsed); s.snoozes == 1 -> stringResource(R.string.ring_caption_snoozed_once); s.snoozes > 1 -> stringResource(R.string.ring_caption_snoozed, s.snoozes); else -> "" }
                if (sub.isNotEmpty()) Words(sub, Modifier.padding(top = 8.dp).arrive(2), 14.sp, tracking = 0.8f, align = TextAlign.Center, halo = true) { it.ink.copy(alpha = 0.88f) }
                Spacer(Modifier.height(26.dp))
                when (s.kind) {
                    RingKind.DAWN -> Wide(stringResource(R.string.action_awake), Icon.SUN, true, onStop, 3)
                    RingKind.TIMER -> { Wide(stringResource(R.string.action_stop), Icon.STOP, true, onStop, 3); Spacer(Modifier.height(16.dp)); Wide(stringResource(R.string.action_add_minute), Icon.PLUS, false, onSnooze, 4) }
                    RingKind.ALARM -> { Wide(stringResource(R.string.ring_snooze, s.snoozeMinutes), Icon.SNOOZE, false, onSnooze, 3); Spacer(Modifier.height(16.dp)); Pullout(stringResource(if (s.task == WakeTask.NONE) R.string.ring_slide else R.string.ring_slide_task), Modifier.arrive(4)) { if (s.task == WakeTask.NONE) onStop() else { working = true; Fx.cue(Cue.PANEL_OPEN) } } }
                }
            }
        }
    }
}

/** "  ·  0:12 ago": how long the pasta has been ready. */
@Composable
private fun since(fired: Long): String {
    val ago by produceState(0L, fired) { while (true) { val e = SystemClock.elapsedRealtime() - fired; value = e / 1000L; delay(1000L - e % 1000L) } }
    return if (ago < 1L) "" else "  ·  " + stringResource(R.string.timer_ago, Format.countdown(ago * 1000L))
}

/** A plate as wide as the screen: hard to miss with closed eyes. */
@Composable
private fun Wide(text: String, icon: Icon, on: Boolean, onClick: () -> Unit, order: Int) = Plate(onClick, Modifier.fillMaxWidth().height(86.dp).arrive(order), on, text, cue = null) { lit, _ ->
    Glyph(icon, size = 26.dp) { it.material.ink(it, lit.value) }; Spacer(Modifier.width(14.dp))
    Words(text, Modifier.clearAndSetSemantics { }, 19.sp, tracking = 0.6f) { it.material.ink(it, lit.value) }
}

/** Pull the knob to the right end; let go early and it runs back. */
@Composable
private fun Pullout(text: String, modifier: Modifier, onDone: () -> Unit) {
    val ui = LocalUi.current; val scope = rememberCoroutineScope(); val done by rememberUpdatedState(onDone)
    val x = remember { Animatable(0f) }
    val held = remember { mutableStateOf(false) }; val press = flow(held.value, 0.7f, 600f)
    val hint = remember { Animatable(0f) }
    LaunchedEffect(Unit) { while (true) { delay(1500); if (!held.value && !ui.still) { hint.animateTo(1f, tween(500)); hint.animateTo(0f, spring(0.35f, 200f)) } } }
    Box(
        modifier.fillMaxWidth().height(78.dp).semantics { contentDescription = text; onClick { done(); true } }
            .pointerInput(Unit) {
                val r = size.height / 2f; val run = size.width - 2 * r
                awaitEachGesture {
                    val d = awaitFirstDown()
                    if (abs(d.position.x - r - x.value * run) > r * 1.7f) return@awaitEachGesture
                    d.consume(); held.value = true; Fx.cue(Cue.TAP)
                    var from = d.position.x; var step = 0; var fired = false
                    horizontalDrag(d.id) { c ->
                        c.consume(); val v = (x.value + (c.position.x - from) / run).coerceIn(0f, 1f); from = c.position.x
                        scope.launch { x.snapTo(v) }
                        val k = (v * 12f).toInt(); if (k != step) { step = k; Fx.detent(k == 12, 0.4f + 0.6f * v) }
                        if (v >= 0.985f && !fired) { fired = true; done() }
                    }
                    held.value = false
                    if (!fired) scope.launch { x.animateTo(0f, spring(0.62f, 300f)) }
                }
            }
            .drawBehind {
                val h = size.height; val g = 9.dp.toPx(); val r = h / 2f; val v = x.value + 0.035f * hint.value * (1f - x.value); val cx = r + (size.width - 2 * r) * v
                haze(ui.accent.copy(alpha = 0.35f * v), 16f * density, r)
                drawRoundRect(ui.panel.copy(alpha = 0.72f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(if (ui.material.angular) 0f else r))
                // The words lie on a quiet bed; only what the knob has passed is lit.
                inset(0f, g) { with(ui.material) { val k = if (angular) 0f else this@inset.size.height / 2f; bed(ui, k); if (v > 0.01f) clipRect(right = cx) { groove(ui, k, (cx / this@inset.size.width).coerceIn(0f, 1f)) } } }
                with(ui.material) { knob(ui, Offset(cx, r), r * (0.82f + 0.08f * press.value), press.value.coerceIn(0f, 1f), v) }
            },
        Alignment.Center,
    ) {
        Words(text, Modifier.padding(start = 76.dp, end = 18.dp).graphicsLayer { alpha = (1f - x.value * 2.2f).coerceIn(0f, 1f) }.clearAndSetSemantics { }, 16.sp, tracking = 0.6f, halo = true, align = TextAlign.Center, fit = true)
    }
}

// ---------------------------------------------------------------- tasks

/** Three sums, answered on large keys. The alarm is quieter while keys are being pressed. */
@Composable
private fun Sums(tight: Boolean, onDone: () -> Unit) {
    val ui = LocalUi.current
    val rnd = remember { java.util.Random() }
    fun next(k: Int): Triple<Int, Int, Boolean> = if (k == 1) Triple(3 + rnd.nextInt(7), 6 + rnd.nextInt(7), true) else Triple(12 + rnd.nextInt(68), 13 + rnd.nextInt(27), false)
    var done by remember { mutableIntStateOf(0) }
    var q by remember { mutableStateOf(next(0)) }
    var typed by remember { mutableStateOf("") }
    var touch by remember { mutableIntStateOf(0) }
    val shake = remember { Animatable(0f) }
    LaunchedEffect(touch) { RingState.hush(true); delay(14_000); RingState.hush(false) }
    DisposableEffect(Unit) { onDispose { RingState.hush(false) } }
    val answer = if (q.third) q.first * q.second else q.first + q.second
    LaunchedEffect(typed) {
        if (typed.length < answer.toString().length) return@LaunchedEffect
        delay(160)
        if (typed.toInt() == answer) { done++; typed = ""; if (done == 3) { onDone(); return@LaunchedEffect }; Fx.moment(Cue.TOGGLE_ON, Pulse.MILESTONE); q = next(done) }
        else { Fx.cue(Cue.TOGGLE_OFF); shake.snapTo(1f); typed = ""; shake.animateTo(0f, spring(0.18f, 900f)) }
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.padding(bottom = 10.dp), Arrangement.spacedBy(10.dp)) { for (k in 0..2) { val on = flow(k < done); Box(Modifier.size(12.dp).drawBehind { drawCircle(ui.ink.copy(alpha = 0.45f), style = Stroke(1.5.dp.toPx())); drawCircle(ui.accent, size.minDimension / 2f * on.value.coerceAtLeast(0f)) }) } }
        Words("${q.first} ${if (q.third) "×" else "+"} ${q.second} = ${typed.ifEmpty { "?" }}", Modifier.graphicsLayer { translationX = shake.value * 18.dp.toPx() }.padding(bottom = if (tight) 6.dp else 14.dp), if (tight) 28.sp else 34.sp, tracking = 0.2f, align = TextAlign.Center, halo = true)
        for (row in listOf("123", "456", "789", " 0<")) Row(Modifier.fillMaxWidth().padding(vertical = if (tight) 3.dp else 5.dp), Arrangement.spacedBy(10.dp)) {
            for (c in row) if (c == ' ') Spacer(Modifier.weight(1f)) else Plate({ touch++; typed = if (c == '<') typed.dropLast(1) else if (typed.length < 4) typed + c else typed }, Modifier.weight(1f).height(if (tight) 42.dp else 56.dp), label = if (c == '<') stringResource(R.string.delete) else "$c", cue = Cue.TAP) { lit, _ -> Words(if (c == '<') "\u232B" else "$c", Modifier.clearAndSetSemantics { }, 22.sp, tracking = 0f) { it.material.ink(it, lit.value) } }
        }
    }
}

private fun hasMotion(c: Context) = c.getSystemService(SensorManager::class.java)?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null

/** Shake until the ring is closed; it empties slowly when nothing happens. */
@Composable
private fun Shaking(onDone: () -> Unit) {
    val ui = LocalUi.current; val context = LocalContext.current; val done by rememberUpdatedState(onDone)
    var got by remember { mutableFloatStateOf(0f) }
    val shown = animateFloatAsState(got, spring(0.6f, 500f), label = "shaken")
    DisposableEffect(Unit) {
        val sm = context.getSystemService(SensorManager::class.java)
        val l = object : SensorEventListener {
            private var gx = 0f; private var gy = 0f; private var gz = 0f; private var last = 0L; private var over = false; private var fired = false
            override fun onSensorChanged(e: SensorEvent) {
                gx += 0.1f * (e.values[0] - gx); gy += 0.1f * (e.values[1] - gy); gz += 0.1f * (e.values[2] - gz)
                val x = e.values[0] - gx; val y = e.values[1] - gy; val z = e.values[2] - gz; val f = sqrt(x * x + y * y + z * z)
                val t = e.timestamp / 1_000_000L
                if (f > 11f && !over && t - last > 90) { over = true; last = t; got = (got + 1f / 30f).coerceAtMost(1f); RingState.hush(true); Fx.detent(got >= 1f, 0.5f + 0.5f * got); if (got >= 1f && !fired) { fired = true; done() } }
                if (f < 6f) over = false
                if (t - last > 1500 && got in 0.001f..0.999f) { got = (got - 0.004f).coerceAtLeast(0f); if (t - last > 6000) RingState.hush(false) }
            }
            override fun onAccuracyChanged(s: Sensor?, a: Int) {}
        }
        sm?.registerListener(l, sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER), SensorManager.SENSOR_DELAY_GAME)
        onDispose { sm?.unregisterListener(l); RingState.hush(false) }
    }
    val wob = remember { Animatable(0f) }
    LaunchedEffect(Unit) { while (true) { wob.animateTo(1f, tween(130)); wob.animateTo(0f, tween(130)) } }
    Box(Modifier.size(210.dp).drawBehind {
        val w = 12.dp.toPx(); val o = Offset(w / 2, w / 2); val s = Size(size.width - w, size.height - w)
        haze(ui.accent.copy(alpha = 0.4f * shown.value.coerceIn(0f, 1f)), 26f * density, size.width / 2f)
        drawCircle(ui.panel.copy(alpha = 0.7f)); drawArc(ui.ink.copy(alpha = 0.22f), 0f, 360f, false, o, s, style = Stroke(w)); drawArc(ui.accent, -90f, 360f * shown.value.coerceIn(0f, 1f), false, o, s, style = Stroke(w, cap = StrokeCap.Round))
    }, Alignment.Center) { Glyph(Icon.SHAKE, size = 76.dp, t = { wob.value }) }
    Words(stringResource(R.string.ring_shake), Modifier.padding(top = 16.dp), 18.sp, align = TextAlign.Center, halo = true)
}
