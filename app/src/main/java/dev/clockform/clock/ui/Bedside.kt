package dev.clockform.clock.ui

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.clockform.clock.R
import dev.clockform.clock.alarm.AlarmRepository
import dev.clockform.clock.audio.Sound
import dev.clockform.clock.core.Cue
import dev.clockform.clock.core.HeroBox
import dev.clockform.clock.core.Mode
import dev.clockform.clock.core.SettingsStore
import dev.clockform.clock.extras.SleepService
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.delay

/** Beside the bed: dim, warm, slowly wandering so that nothing burns in. A touch brings brightness and sleep sounds. */
@Composable
fun BoxScope.Bedside() {
    val stage = LocalStage.current; val ui = LocalUi.current; val room = LocalRoom.current; val density = LocalDensity.current
    val context = LocalContext.current; val window = context.findActivity()?.window
    var light by rememberSaveable { mutableFloatStateOf(0.10f) }
    DisposableEffect(window) { onDispose { window?.let { w -> w.attributes = w.attributes.also { it.screenBrightness = -1f } } } }
    LaunchedEffect(light) { window?.let { w -> w.attributes = w.attributes.also { it.screenBrightness = 0.004f + 0.5f * light * light } } }
    // Once round a small ellipse in an hour and a half. In a wide window the numerals step up while the controls are there.
    val up = room.wide && !stage.rest
    LaunchedEffect(room, up) {
        while (true) {
            val a = (SystemClock.elapsedRealtime() / 60_000L % 90L) * 2f * PI.toFloat() / 90f
            with(density) {
                val x = 14.dp.toPx() * cos(a); val y = (if (up) 0f else 26.dp.toPx()) * sin(a * 2f); val h = room.h.toPx()
                val top = if (up) 0.07f else if (room.wide) 0.16f else 0.24f; val end = if (up) 1f - (room.bottom + 124.dp) / room.h else if (room.wide) 0.84f else 0.70f
                stage.scene.box = HeroBox(34.dp.toPx() + x, h * top + y, room.w.toPx() - 34.dp.toPx() + x, h * end + y)
            }
            delay(60_000L)
        }
    }
    val next by AlarmRepository.nextAlarmAt.collectAsState()
    val wait = stringResource(R.string.next_alarm_at, Format.clockText(next, SettingsStore.is24h()))
    LaunchedEffect(next) { stage.scene.caption = if (next > 0L && next - System.currentTimeMillis() < 86_400_000L) wait else null }
    DisposableEffect(Unit) { onDispose { stage.scene.caption = null } }

    val a = animateFloatAsState(if (stage.rest) 0f else 1f, tween(if (stage.rest) 1200 else 240), label = "bedside")
    val until by Sound.sleepUntil.collectAsState()
    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { stage.wake() } }) {
        if (a.value > 0.01f) Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().graphicsLayer { alpha = a.value; translationY = (1f - a.value) * 30.dp.toPx() }
                .drawBehind { drawRect(Brush.verticalGradient(listOf(ui.base.copy(alpha = 0f), ui.base.copy(alpha = 0.8f)))) }
                .padding(start = 24.dp, end = 24.dp, bottom = room.bottom + if (room.wide) 4.dp else 18.dp, top = if (room.wide) 12.dp else 30.dp)
                .wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = if (room.wide) 860.dp else 520.dp).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val left = if (until > 0L) { now(30_000L); until - SystemClock.elapsedRealtime() } else 0L
            Words(if (until > 0L) stringResource(R.string.sleep_fades, Format.span(left)) else stringResource(R.string.sleep_sounds), size = 12.sp, tracking = 1.1f, align = TextAlign.Center) { it.ink.copy(alpha = 0.85f) }
            val sleep: @Composable (Modifier) -> Unit = { mod -> Row(mod.padding(vertical = 12.dp), Arrangement.spacedBy(8.dp)) {
                for (m in intArrayOf(0, 15, 30, 60, 480)) {
                    val on = if (m == 0) until == 0L else until > 0L && left <= m * 60_000L && left > when (m) { 15 -> 0; 30 -> 15; 60 -> 30; else -> 60 } * 60_000L
                    Button(if (m == 0) stringResource(R.string.off) else if (m == 480) "8 h" else "$m", { if (m == 0) SleepService.stop(context) else SleepService.start(context, m) }, Modifier.weight(1f), on = on, size = 13.sp, height = 44.dp, pad = 4.dp)
                }
            } }
            val shine: @Composable (Modifier) -> Unit = { mod -> Row(mod, verticalAlignment = Alignment.CenterVertically) { Glyph(Icon.SUN, size = 20.dp) { it.ink.copy(alpha = 0.8f) }; Slide(light, { light = it }, stringResource(R.string.brightness), Modifier.weight(1f).padding(horizontal = 6.dp)) } }
            val leave: @Composable (Modifier) -> Unit = { mod -> Button(stringResource(R.string.bedside_leave), { stage.bedside = false; stage.wake() }, mod, icon = Icon.SUN) }
            if (room.wide) Row(verticalAlignment = Alignment.CenterVertically) { sleep(Modifier.weight(1.5f)); shine(Modifier.weight(1f).padding(horizontal = 14.dp)); leave(Modifier) }
            else { sleep(Modifier.fillMaxWidth()); shine(Modifier); leave(Modifier.padding(top = 10.dp)) }
        }
    }
}

/** Shown once: the three gestures there are, each played by a small light. */
@Composable
fun BoxScope.Intro() {
    val stage = LocalStage.current; val ui = LocalUi.current; val room = LocalRoom.current
    var page by remember { mutableIntStateOf(0) }
    val texts = listOf(R.string.intro_side to R.string.intro_side_hint, R.string.intro_up to R.string.intro_up_hint, R.string.intro_hold to R.string.intro_hold_hint)
    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } }) {
        val t = remember { Animatable(0f) }
        LaunchedEffect(page) { while (true) { t.snapTo(0f); t.animateTo(1f, tween(if (ui.still) 4000 else 1900, easing = FastOutSlowInEasing)); delay(250) } }
        Box(Modifier.align(Alignment.Center).fillMaxWidth().height(260.dp).drawBehind {
            val v = t.value; val e = (sin(PI.toFloat() * v)).coerceIn(0f, 1f); val c = Offset(size.width / 2f, size.height / 2f)
            val p = when (page) { 0 -> c + Offset((0.5f - v) * size.width * 0.55f, 0f); 1 -> c + Offset(0f, (0.5f - v) * size.height * 0.8f); else -> c }
            val r = 17.dp.toPx() * (if (page == 2) 0.9f + 0.35f * v else 1f)
            if (page != 2) for (k in 1..9) { val b = when (page) { 0 -> Offset(k * 9.dp.toPx() * v, 0f); else -> Offset(0f, k * 9.dp.toPx() * v) }; drawCircle(ui.accent.copy(alpha = 0.16f * e * (1f - k / 10f)), r, p + b) }
            drawCircle(ui.ink.copy(alpha = 0.92f * e), r, p); drawCircle(ui.accent.copy(alpha = 0.9f * e), r * (1.35f + if (page == 2) 1.3f * v else 0f), p, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
        })
        Column(
            Modifier.align(Alignment.BottomCenter).padding(bottom = room.bottom + 20.dp, start = 20.dp, end = 20.dp).widthIn(max = 440.dp).fillMaxWidth().arrive(0)
                .drawBehind { with(ui.material) { sheet(ui, corner(size.height).coerceAtMost(28.dp.toPx())) } }.padding(26.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Words(stringResource(texts[page].first), Modifier.arrive(0, key = page), 20.sp, align = TextAlign.Center, fit = true)
            Words(stringResource(texts[page].second), Modifier.padding(top = 10.dp, bottom = 22.dp).arrive(1, key = page), 15.sp, caps = false, plain = true, align = TextAlign.Center, lines = 3) { it.dim.copy(alpha = 1f) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f), Arrangement.spacedBy(8.dp)) { for (k in 0..2) { val on = flow(k == page); Box(Modifier.height(8.dp).padding(0.dp).widthIn(min = 8.dp).drawBehind { drawCircle(androidx.compose.ui.graphics.lerp(ui.dim, ui.accent, on.value.coerceIn(0f, 1f)), size.minDimension * (0.36f + 0.14f * on.value)) }) } }
                Button(stringResource(if (page < 2) R.string.next else R.string.intro_begin), { if (page < 2) page++ else { SettingsStore.update { it.copy(introduced = true) }; Fx.cue(Cue.THEME_CHANGE); stage.wake() } }, on = true)
            }
        }
    }
}
