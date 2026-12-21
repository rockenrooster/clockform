package dev.clockform.clock.ui

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.clockform.clock.alarm.TimerController
import dev.clockform.clock.core.BurstKind
import dev.clockform.clock.core.Cue
import dev.clockform.clock.core.TimerSnapshot
import kotlinx.coroutines.delay

/** At most this many timers (TimerController's cap). */
private const val MAX_TIMERS = 8

/** Height of the portrait capsule row (reserved above the dial). */
internal val CAPSULE_ROW = 64.dp

private val CAPSULE_W = 118.dp
private val CAPSULE_H = 52.dp

/**
 * The timer fleet: one glass capsule per timer — a mini progress ring, the time left, its label — with the
 * focused one lit and lifted. Tap to focus (the dial swaps to it), the "+" capsule adds one, long-press to rename
 * or delete (the capsule shatters). A finished timer's capsule pulses until it's dealt with.
 * Portrait: a scrolling row. Landscape: a scrolling column in the right-hand panel.
 */
@Composable
fun TimerCapsules(
    timers: List<TimerSnapshot>,
    focusedId: Int,
    vertical: Boolean,
    pendingMs: Long,
    onOptions: (TimerSnapshot) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Deleted timers linger briefly as ghosts so their capsules can shatter in place.
    val ghosts = remember { mutableStateListOf<TimerSnapshot>() }
    val previous = remember { arrayOf(timers) }
    LaunchedEffect(timers) {
        val gone = previous[0].filter { old -> timers.none { it.id == old.id } }
        previous[0] = timers
        if (gone.isNotEmpty()) {
            ghosts.addAll(gone)
            delay(620)
            ghosts.removeAll(gone)
        }
    }
    val leaving = previous[0].filter { old -> timers.none { it.id == old.id } && ghosts.none { it.id == old.id } }
    val dying = (ghosts.map { it.id } + leaving.map { it.id }).toSet()
    val shown = (timers + ghosts + leaving).sortedBy { it.id }

    // One shared clock for every capsule's ring and time: 4 Hz, and only while something is running.
    val anyRunning = timers.any { it.state == TimerSnapshot.State.RUNNING }
    val now by produceState(SystemClock.elapsedRealtime(), anyRunning) {
        value = SystemClock.elapsedRealtime()
        while (anyRunning) {
            delay(250)
            value = SystemClock.elapsedRealtime()
        }
    }

    val add: () -> Unit = {
        TimerController.create(pendingMs.coerceAtLeast(60_000L), "", false)
        Fx.cue(Cue.TIMER_SET, 0.7f)
    }
    val canAdd = timers.size < MAX_TIMERS

    if (vertical) {
        LazyColumn(
            modifier,
            contentPadding = PaddingValues(vertical = 6.dp, horizontal = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            itemsIndexed(shown, key = { _, t -> t.id }) { i, t ->
                Capsule(t, t.id == focusedId, now, t.id in dying, onOptions, Modifier.animateItem().cascade(1 + i).fillMaxWidth())
            }
            if (canAdd) item(key = "add") { AddCapsule(add, Modifier.animateItem().cascade(1 + shown.size).fillMaxWidth()) }
        }
    } else {
        LazyRow(
            modifier,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            itemsIndexed(shown, key = { _, t -> t.id }) { i, t ->
                Capsule(t, t.id == focusedId, now, t.id in dying, onOptions, Modifier.animateItem().cascade(1 + i).width(CAPSULE_W))
            }
            if (canAdd) item(key = "add") { AddCapsule(add, Modifier.animateItem().cascade(1 + shown.size)) }
        }
    }
}

@Composable
private fun Capsule(
    t: TimerSnapshot,
    focused: Boolean,
    now: Long,
    dying: Boolean,
    onOptions: (TimerSnapshot) -> Unit,
    modifier: Modifier,
) {
    val ui = LocalUi.current
    val m = LocalMotion.current
    val lift by animateFloatAsState(
        if (focused) 1f else 0f, if (m < 0.05f) tween(150) else spring(dampingRatio = 0.45f, stiffness = 380f), label = "focus",
    )
    val ringing = t.state == TimerSnapshot.State.RINGING
    val pulse = if (ringing && m >= 0.05f) {
        rememberInfiniteTransition(label = "done").animateFloat(
            0f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "pulse",
        )
    } else null
    val death = remember { Animatable(0f) }
    LaunchedEffect(dying) { if (dying) death.animateTo(1f, tween(if (m < 0.05f) 200 else 560)) }
    val fraction = if (t.state == TimerSnapshot.State.IDLE) 1f else t.fractionAt(now)
    val remaining = t.remainingAt(now)
    val caption = when {
        t.label.isNotBlank() -> t.label
        ringing -> "Done"
        t.state == TimerSnapshot.State.PAUSED -> "Paused"
        t.state == TimerSnapshot.State.IDLE -> "Ready"
        else -> "Running"
    }

    Pressable(
        onClick = {
            if (!dying && !focused) {
                TimerController.focus(t.id)
                Fx.detent(true, 0.9f)
            }
        },
        onLongClick = {
            if (!dying) {
                Fx.cue(Cue.PANEL_OPEN, 0.6f)
                onOptions(t)
            }
        },
        modifier = modifier
            .height(CAPSULE_H)
            .graphicsLayer {
                val s = 1f + 0.06f * lift * m + (pulse?.value ?: 0f) * 0.05f
                scaleX = s; scaleY = s
                translationY = -3f * density * lift * m
                val d = death.value
                if (d > 0f) {
                    translationY += d * d * 80f * density * m
                    rotationZ = d * 10f * m
                    alpha = (1f - d * 1.15f).coerceIn(0f, 1f)
                }
            }
            .drawWithContent {
                drawContent()
                val d = death.value
                if (d > 0f && m >= 0.05f) shatter(ui.accent, ui.ink, d, t.id * 7919)
            },
        label = "Timer ${t.label} ${Format.countdown(remaining)}",
        fxRadius = CAPSULE_H / 2,
        burst = if (focused) null else BurstKind.TIMER_SET,
        burstStrength = 0.35f,
    ) { p ->
        Canvas(Modifier.matchParentSize()) {
            val r = size.height / 2f
            val pv = pulse?.value ?: 0f
            if (lift > 0.01f || pv > 0f) {
                // Focus aura / finished pulse, spilling just past the glass.
                val e = (4f * lift + 6f * pv) * density
                drawRoundRect(
                    ui.accent.copy(alpha = 0.22f * lift + 0.45f * pv),
                    topLeft = Offset(-e, -e), size = Size(size.width + 2 * e, size.height + 2 * e),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(r + e, r + e),
                    style = Stroke((1f + 2f * pv) * density),
                )
            }
            drawGlass(ui, r, p, selected = focused, fillBoost = 0.06f * lift + 0.2f * pv)
            // Mini progress ring.
            val rc = Offset(r, r)
            val rr = r - 10f * density
            drawCircle(ui.glassEdge, rr, rc, style = Stroke(2f * density))
            val col = when (t.state) {
                TimerSnapshot.State.PAUSED -> ui.inkDim
                TimerSnapshot.State.RINGING -> lerp(ui.accent, ui.ink, pv)
                else -> ui.accent
            }
            drawArc(
                col, -90f, -360f * fraction, false,
                Offset(rc.x - rr, rc.y - rr), Size(rr * 2, rr * 2),
                style = Stroke(2.6f * density, cap = StrokeCap.Round),
            )
            if (ringing) drawCircle(ui.accent.copy(alpha = 0.3f + 0.5f * pv), rr * 0.45f, rc)
            else drawCircle(col, 2f * density, rc)
        }
        Row(Modifier.fillMaxSize().padding(start = CAPSULE_H - 6.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Numerals(
                    if (ringing) "0:00" else Format.countdown(remaining), 15.sp,
                    color = if (focused) ui.ink else ui.ink.copy(alpha = 0.85f),
                )
                Caps(caption, size = 8.sp, tracking = 0.16f, color = if (ringing) ui.accent else ui.inkDim)
            }
        }
    }
}

@Composable
private fun AddCapsule(onAdd: () -> Unit, modifier: Modifier) {
    val ui = LocalUi.current
    Pressable(onAdd, modifier.height(CAPSULE_H).widthIn(min = CAPSULE_H), label = "New timer", burst = BurstKind.TIMER_SET, burstStrength = 0.5f) { p ->
        Canvas(Modifier.matchParentSize()) {
            val r = size.height / 2f
            drawGlass(ui, r, p)
            // A dashed orbit hinting at "another one".
            val dots = 14
            for (i in 0 until dots) {
                val a = i * (2 * Math.PI / dots).toFloat()
                drawCircle(
                    ui.accent.copy(alpha = 0.5f), 1.1f * density,
                    Offset(center.x + kotlin.math.cos(a) * (r - 8f * density), center.y + kotlin.math.sin(a) * (r - 8f * density)),
                )
            }
        }
        GlyphIcon(Glyph.PLUS, ui.accent, size = 18.dp)
    }
}

/**
 * Rename / delete a timer: a glass card that springs up over the timer screen. Delete shatters the capsule.
 */
@Composable
fun TimerOptions(timer: TimerSnapshot?, onDismiss: () -> Unit) {
    val m = LocalMotion.current
    val progress by animateFloatAsState(
        if (timer != null) 1f else 0f,
        if (timer != null && m >= 0.05f) spring(dampingRatio = 0.6f, stiffness = 320f) else tween(180), label = "opts",
    )
    val held = remember { arrayOfNulls<TimerSnapshot>(1) }
    if (timer != null) held[0] = timer
    val t = held[0] ?: return
    if (timer == null && progress <= 0.002f) return
    val ui = LocalUi.current
    val focus = LocalFocusManager.current
    var label by remember(t.id) { mutableStateOf(t.label) }
    BackHandler(enabled = timer != null) { onDismiss() }

    fun done() {
        focus.clearFocus()
        if (label != t.label) TimerController.rename(t.id, label.trim())
        Fx.cue(Cue.PANEL_CLOSE, 0.6f)
        onDismiss()
    }

    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = progress.coerceIn(0f, 1f) }
            .drawBehind { drawRect(ui.scrim.copy(alpha = 0.55f)) }
            .pointerInput(timer != null) { detectTapGestures { if (timer != null) done() } },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .widthIn(max = 360.dp)
                .fillMaxWidth()
                .padding(horizontal = 28.dp)
                .graphicsLayer {
                    val inv = 1f - progress
                    val s = 1f - inv * 0.15f * m
                    scaleX = s; scaleY = s
                    rotationX = inv * 24f * m
                    cameraDistance = 14f * density
                }
                .plate(ui, 26.dp)
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(horizontal = 20.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Caps("Timer · " + Format.duration(t.durationMs), size = 10.sp, color = ui.accent, tracking = 0.26f)
            Spacer(Modifier.height(14.dp))
            Box(Modifier.fillMaxWidth().height(50.dp).glass(ui, 16.dp), contentAlignment = Alignment.CenterStart) {
                BasicTextField(
                    value = label,
                    onValueChange = { label = it.take(24) },
                    singleLine = true,
                    textStyle = ui.text(16.sp),
                    cursorBrush = SolidColor(ui.accent),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { done() }),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    decorationBox = { inner ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (label.isEmpty()) Body("Name it — Tea, Pasta, Laundry", size = 15.sp, color = ui.inkDim.copy(alpha = 0.6f))
                            inner()
                        }
                    },
                )
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GlassButton(
                    "Delete",
                    onClick = {
                        focus.clearFocus()
                        TimerController.remove(t.id)
                        Fx.cue(Cue.ALARM_DELETE)
                        onDismiss()
                    },
                    modifier = Modifier.weight(1f),
                    glyph = Glyph.TRASH,
                    burst = BurstKind.RESET,
                )
                GlassButton("Done", ::done, Modifier.weight(1f), glyph = Glyph.CHECK, emphasis = true)
            }
        }
    }
}
