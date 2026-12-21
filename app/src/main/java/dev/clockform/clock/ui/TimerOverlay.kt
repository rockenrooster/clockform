package dev.clockform.clock.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.animation.core.Animatable
import kotlinx.coroutines.launch
import kotlin.math.exp
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.clockform.clock.alarm.TimerController
import dev.clockform.clock.core.BurstKind
import dev.clockform.clock.core.Cue
import dev.clockform.clock.core.Mode
import dev.clockform.clock.core.SceneBus
import dev.clockform.clock.core.TimerSnapshot
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The dial's scale is non-linear: fine steps where precision matters, coarse ones where it doesn't.
 * 5 s to a minute, 30 s to ten minutes, 1 min to an hour, 5 min to three hours, 15 min to twelve hours.
 */
private val STEPS: LongArray = run {
    val out = ArrayList<Long>()
    var t = 0L
    out += t
    fun upTo(limit: Long, step: Long) { while (t < limit) { t += step; out += t } }
    upTo(60_000L, 5_000L)
    upTo(10 * 60_000L, 30_000L)
    upTo(60 * 60_000L, 60_000L)
    upTo(3 * 3_600_000L, 5 * 60_000L)
    upTo(12 * 3_600_000L, 15 * 60_000L)
    out.toLongArray()
}

/** 36 detents per turn: one turn ≈ 0–13 min, two ≈ 50 min. */
private const val STEPS_PER_TURN = 36
private val STEP_ANGLE = (2 * PI / STEPS_PER_TURN).toFloat()

private fun stepFor(ms: Long): Int {
    var best = 0
    var bestD = Long.MAX_VALUE
    for (i in STEPS.indices) {
        val d = abs(STEPS[i] - ms)
        if (d < bestD) { bestD = d; best = i }
    }
    return best
}

/** Round numbers get the heavier detent. */
private fun isMajor(ms: Long): Boolean = when {
    ms == 0L -> true
    ms < 60_000L -> ms % 15_000L == 0L
    ms < 10 * 60_000L -> ms % 60_000L == 0L
    ms < 3_600_000L -> ms % (5 * 60_000L) == 0L
    else -> ms % (30 * 60_000L) == 0L
}

private val PRESETS = longArrayOf(60_000L, 3 * 60_000L, 5 * 60_000L, 10 * 60_000L, 30 * 60_000L)
private val PRESET_LABELS = listOf("1 m", "3 m", "5 m", "10 m", "30 m")

/**
 * Timer: turn the ring that circles the hero to set a duration (the hero previews it live), or pick a preset.
 * Start, pause, resume, add a minute, reset — each with its sound, haptic and burst.
 */
@Composable
fun TimerOverlay(frame: Frame, dial: Dial, stage: StageState, onStarted: () -> Unit) {
    val ui = LocalUi.current
    val timer by TimerController.state.collectAsState()
    val timers by TimerController.timers.collectAsState()
    val focusedId by TimerController.focusedId.collectAsState()
    var optionsFor by remember { mutableStateOf<Int?>(null) }
    val idle = timer.state == TimerSnapshot.State.IDLE
    var dialling by remember { mutableStateOf(false) }
    val dialStep = remember { mutableIntStateOf(stepFor(stage.timerPendingMs)) }
    LaunchedEffect(stage.timerPendingMs) {
        if (!dialling) dialStep.intValue = stepFor(stage.timerPendingMs)
    }
    val active by animateFloatAsState(if (idle) 1f else 0.35f, tween(500), label = "dialActive")
    val grip by animateFloatAsState(if (dialling) 1f else 0f, tween(180), label = "grip")
    val m = LocalMotion.current
    val scope = rememberCoroutineScope()
    // Flourish state: a ripple running out from each detent, the handle's comet tail, the ignition on Start,
    // and the ring drawing itself in on arrival.
    val ripple = remember { Animatable(1f) }
    val rippleAt = remember { floatArrayOf(0f) }
    val comet = remember { Animatable(0f) }
    val ignite = remember { Animatable(1f) }
    val drawIn = remember { Animatable(0f) }
    val present = LocalPresence.current.value
    // Switching the focused timer spins the dial away and back in, and the world answers at the hero.
    val swap = remember { Animatable(0f) }
    val firstFocus = remember { booleanArrayOf(true) }
    LaunchedEffect(focusedId) {
        val f = timers.firstOrNull { it.id == focusedId }
        if (f != null && f.state == TimerSnapshot.State.IDLE && f.durationMs > 0L) stage.timerPendingMs = f.durationMs
        if (firstFocus[0]) { firstFocus[0] = false; return@LaunchedEffect }
        if (m >= 0.05f) {
            swap.snapTo(1f)
            swap.animateTo(0f, spring(dampingRatio = 0.55f, stiffness = 170f))
        }
    }
    LaunchedEffect(present, m) {
        if (present) drawIn.animateTo(1f, tween(if (m < 0.05f) 150 else (1100 * m).toInt().coerceAtLeast(200)))
        else drawIn.animateTo(0f, tween(200))
    }
    fun flourishStep(step: Int, delta: Int) {
        if (m < 0.05f) return
        rippleAt[0] = (step % STEPS_PER_TURN) * STEP_ANGLE - (PI / 2).toFloat()
        scope.launch {
            ripple.snapTo(0f)
            ripple.animateTo(1f, tween((520 + 300 * m).toInt()))
        }
        scope.launch {
            comet.snapTo((comet.value + delta * 12f * m).coerceIn(-150f, 150f))
            comet.animateTo(0f, tween(520))
        }
    }

    // The ring centres on where the engine actually put the hero (it clamps it clear of the edges); until it has
    // reported, on our own estimate. Polled a few times a second, and only adopted while settled on TIMER.
    val density = LocalDensity.current
    val estimate = with(density) { Offset(dial.centerX.toPx(), dial.centerY.toPx()) }
    var reported by remember { mutableStateOf<Offset?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            if (SceneBus.mode == Mode.TIMER && SceneBus.modeDrag.isNaN()) {
                val x = SceneBus.heroCenterXPx
                val y = SceneBus.heroCenterYPx
                if (!x.isNaN() && !y.isNaN()) {
                    val o = Offset(x, y)
                    val old = reported
                    if (old == null || (old - o).getDistance() > 0.5f) reported = o
                }
            }
            delay(120)
        }
    }
    val center = rememberUpdatedState(reported ?: estimate)

    // The drawn radius never lets the ring and its decorations leave the safe area, even if the engine has
    // moved the hero off our estimate.
    val limits = with(density) {
        floatArrayOf(
            (frame.start + DIAL_OUTSET).toPx(), (frame.top + DIAL_OUTSET).toPx(),
            (frame.width - frame.end - DIAL_OUTSET).toPx(), (frame.height - frame.bottom - DIAL_OUTSET).toPx(),
        )
    }
    fun fitRadius(c: Offset, r: Float): Float =
        minOf(r, c.x - limits[0], c.y - limits[1], limits[2] - c.x, limits[3] - c.y).coerceAtLeast(r * 0.5f)

    // While idle the hero shows what Start would start; -1 hands it back to the timer state.
    DisposableEffect(idle, stage.timerPendingMs) {
        SceneBus.dialPreviewMs = if (idle) stage.timerPendingMs else -1L
        onDispose { SceneBus.dialPreviewMs = -1L }
    }

    fun setPending(ms: Long, x: Float = Float.NaN, y: Float = Float.NaN) {
        stage.timerPendingMs = ms
        Fx.moment(Cue.TIMER_SET, BurstKind.TIMER_SET, x, y, 0.55f)
    }

    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(idle && optionsFor == null, dial) {
                if (!idle || optionsFor != null) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val c = center.value
                    val r = fitRadius(c, dial.radius.toPx())
                    val d0 = down.position - c
                    val dist = d0.getDistance()
                    if (dist < r * 0.55f || dist > r * 1.3f) return@awaitEachGesture
                    down.consume()
                    dialling = true
                    val start = dialStep.intValue
                    var step = start
                    var last = atan2(d0.y, d0.x)
                    var acc = 0f
                    SceneBus.dialPreviewMs = STEPS[step]
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) { ch.consume(); break }
                        ch.consume()
                        val d = ch.position - c
                        if (d.getDistance() < r * 0.12f) continue // too near the centre to read an angle
                        val a = atan2(d.y, d.x)
                        var da = a - last
                        if (da > PI) da -= (2 * PI).toFloat() else if (da < -PI) da += (2 * PI).toFloat()
                        last = a
                        acc += da
                        var next = start + (acc / STEP_ANGLE).roundToInt()
                        if (next < 0 || next > STEPS.lastIndex) {
                            // Hard stop at both ends; reversing responds at once.
                            next = next.coerceIn(0, STEPS.lastIndex)
                            acc = (next - start) * STEP_ANGLE
                        }
                        if (next != step) {
                            flourishStep(next, next - step)
                            step = next
                            dialStep.intValue = step
                            SceneBus.dialPreviewMs = STEPS[step]
                            Fx.detent(isMajor(STEPS[step]), 0.85f, Fx.panAt(ch.position.x))
                        }
                    }
                    dialling = false
                    if (STEPS[step] != stage.timerPendingMs) {
                        val a = step * STEP_ANGLE - (PI / 2).toFloat()
                        setPending(STEPS[step], c.x + cos(a) * r, c.y + sin(a) * r)
                    } else {
                        SceneBus.dialPreviewMs = stage.timerPendingMs
                    }
                }
            },
    ) {
        // The ring.
        Canvas(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val sw = swap.value
                    if (sw != 0f) {
                        val c = center.value
                        transformOrigin = TransformOrigin(c.x / size.width, c.y / size.height)
                        rotationZ = -150f * sw * m
                        val sc = 1f - 0.18f * sw * m
                        scaleX = sc; scaleY = sc
                        alpha = (1f - 0.6f * sw).coerceIn(0f, 1f)
                    }
                }
                .semantics { contentDescription = "Timer dial, ${Format.duration(stage.timerPendingMs)}" },
        ) {
            val c = center.value
            val r = fitRadius(c, dial.radius.toPx())
            val step = dialStep.intValue
            val turnFrac = (step % STEPS_PER_TURN) / STEPS_PER_TURN.toFloat()
            val turns = step / STEPS_PER_TURN
            val alpha = active
            val rp = ripple.value
            val front = rp * PI.toFloat()
            val din = drawIn.value
            // 72 ticks, majors every 30°. They draw themselves in around the circle on arrival, and each detent
            // sends a ripple out from the handle: ticks leap outward and flash as the wave passes.
            for (i in 0 until 72) {
                if (i / 72f > din) break
                val a = i * (2 * PI / 72).toFloat() - (PI / 2).toFloat()
                val major = i % 6 == 0
                val lit = idle && (turns > 0 || i / 72f < turnFrac + 1e-4f)
                var dAng = abs(a - rippleAt[0]) % (2 * PI).toFloat()
                if (dAng > PI) dAng = (2 * PI).toFloat() - dAng
                val wave = if (rp < 1f) exp(-((dAng - front) * (dAng - front)) / 0.06f) * (1f - rp) * m else 0f
                val r0 = r - (if (major) 12f else 6f) * this.density
                val r1 = r + 10f * this.density * wave
                val base = if (lit) lerp(ui.inkDim, ui.accent, 0.8f) else ui.inkDim.copy(alpha = 0.45f)
                val col = lerp(base, ui.ink, wave.coerceIn(0f, 1f))
                drawLine(
                    col.copy(alpha = (col.alpha * alpha + wave).coerceAtMost(1f)),
                    Offset(c.x + cos(a) * r0, c.y + sin(a) * r0), Offset(c.x + cos(a) * r1, c.y + sin(a) * r1),
                    ((if (major) 1.6f else 1f) + 1.2f * wave) * this.density, StrokeCap.Round,
                )
            }
            val ig = ignite.value
            if (ig < 1f) {
                // Ignition: a ring of fire racing around the circumference, then flaring out.
                val inv = 1f - ig
                val rr = r + 10f * this.density + 18f * this.density * ig * m
                drawArc(
                    ui.accent.copy(alpha = inv), -90f, 360f * (ig * 1.6f).coerceAtMost(1f), false,
                    Offset(c.x - rr, c.y - rr), Size(rr * 2, rr * 2),
                    style = Stroke((2f + 7f * inv) * this.density, cap = StrokeCap.Round),
                )
                drawCircle(
                    Brush.radialGradient(
                        listOf(Color.Transparent, ui.accent.copy(alpha = 0.35f * inv), Color.Transparent),
                        center = c, radius = rr * 1.25f,
                    ),
                    radius = rr * 1.25f, center = c,
                )
            }
            if (idle) {
                val outer = r + 10f * this.density
                // Completed turns as faint outer rings, the current turn as an accent arc.
                for (k in 0 until turns.coerceAtMost(4)) {
                    val rr = outer + (k + 1) * 4f * this.density
                    drawCircle(ui.accent.copy(alpha = 0.18f), rr, c, style = Stroke(1f * this.density))
                }
                drawArc(
                    ui.accent.copy(alpha = 0.9f), -90f, 360f * turnFrac, false,
                    Offset(c.x - outer, c.y - outer), Size(outer * 2, outer * 2),
                    style = Stroke((2f + 1.5f * grip) * this.density, cap = StrokeCap.Round),
                )
                // The handle: a jewel on the ring, trailing a comet tail along the way it came.
                val ha = turnFrac * 2f * PI.toFloat() - (PI / 2).toFloat()
                val hp = Offset(c.x + cos(ha) * outer, c.y + sin(ha) * outer)
                val tail = comet.value
                if (abs(tail) > 0.5f) {
                    val hd = ha * 180f / PI.toFloat()
                    for (k in 0 until 8) {
                        val f0 = k / 8f
                        drawArc(
                            ui.accent.copy(alpha = 0.75f * (1f - f0)),
                            hd - tail * f0, -tail / 8f, false,
                            Offset(c.x - outer, c.y - outer), Size(outer * 2, outer * 2),
                            style = Stroke((6f * (1f - f0) + 1f) * this.density, cap = StrokeCap.Round),
                        )
                    }
                }
                val glow = (22f + 14f * grip) * this.density
                drawCircle(
                    Brush.radialGradient(listOf(ui.accent.copy(alpha = 0.5f), Color.Transparent), center = hp, radius = glow),
                    radius = glow, center = hp,
                )
                drawCircle(ui.ink, (5f + 2f * grip) * this.density, hp)
            }
        }

        // The timer fleet: a row above the dial (portrait) or a column atop the right-hand panel (landscape).
        if (frame.landscape) {
            ControlArea(frame) {
                TimerCapsules(
                    timers, focusedId, vertical = true, pendingMs = stage.timerPendingMs,
                    onOptions = { optionsFor = it.id },
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = frame.top + 8.dp, start = 8.dp, end = frame.end + 8.dp)
                        .fillMaxWidth()
                        .height((frame.height - frame.top - frame.chrome - TIMER_CONTROLS - 24.dp).coerceAtLeast(CAPSULE_ROW)),
                )
            }
        } else {
            TimerCapsules(
                timers, focusedId, vertical = false, pendingMs = stage.timerPendingMs,
                onOptions = { optionsFor = it.id },
                modifier = Modifier
                    .padding(top = frame.top + 2.dp, start = frame.start, end = frame.end)
                    .fillMaxWidth()
                    .height(CAPSULE_ROW),
            )
        }

        // A hint under the ring while idle; the engine draws the end time and every duration itself.
        val cx = with(density) { center.value.x.toDp() }
        val cy = with(density) { center.value.y.toDp() }
        val hintRoom = frame.height - frame.bottom - (cy + dial.radius + 24.dp) > 16.dp
        if (idle && !dialling && hintRoom) {
            Box(
                Modifier
                    .offset(x = cx - 120.dp, y = cy + dial.radius + 24.dp)
                    .width(240.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                Caps("Turn the ring", size = 10.sp, tracking = 0.3f, color = ui.inkDim)
            }
        }

        // Controls (the right-hand column in landscape).
        ControlArea(frame) {
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .widthIn(max = 520.dp)
                    .fillMaxWidth()
                    .padding(bottom = frame.chrome + 4.dp, start = frame.areaStart + (if (frame.landscape) 8.dp else 18.dp), end = frame.end + (if (frame.landscape) 8.dp else 18.dp))
                    .height(TIMER_CONTROLS),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Bottom,
            ) {
                // A dark glass plate so the controls read over busy scene art.
                Column(
                    Modifier
                        .fillMaxWidth()
                        .cascade(0)
                        .plate(ui, 30.dp)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (idle) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PRESETS.forEachIndexed { i, ms ->
                                Chip(
                                    PRESET_LABELS[i],
                                    onClick = { setPending(ms) },
                                    modifier = Modifier.weight(1f).cascade(1 + i),
                                    selected = stage.timerPendingMs == ms,
                                )
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        when (timer.state) {
                            TimerSnapshot.State.IDLE -> {
                                RoundButton(
                                    Glyph.PLAY, "Start",
                                    onClick = {
                                        TimerController.start(stage.timerPendingMs)
                                        Fx.cue(Cue.START)
                                        Fx.burst(BurstKind.START, center.value.x, center.value.y, 0.9f)
                                        if (m >= 0.05f) scope.launch {
                                            ignite.snapTo(0f)
                                            ignite.animateTo(1f, tween((900 + 500 * m).toInt()))
                                        }
                                        onStarted()
                                    },
                                    size = 72.dp, emphasis = true, enabled = stage.timerPendingMs > 0L,
                                    burst = BurstKind.START, breathe = true,
                                )
                            }
                            TimerSnapshot.State.RUNNING, TimerSnapshot.State.PAUSED -> {
                                val running = timer.state == TimerSnapshot.State.RUNNING
                                RoundButton(Glyph.RESET, "Reset", {
                                    TimerController.reset()
                                    Fx.cue(Cue.RESET, 0.7f)
                                }, burst = BurstKind.RESET)
                                RoundButton(
                                    if (running) Glyph.PAUSE else Glyph.PLAY, if (running) "Pause" else "Resume",
                                    onClick = {
                                        if (running) {
                                            TimerController.pause()
                                            Fx.cue(Cue.PAUSE, 0.6f)
                                        } else {
                                            TimerController.resume()
                                            Fx.cue(Cue.RESUME, 0.8f)
                                        }
                                    },
                                    size = 72.dp, emphasis = true,
                                    burst = if (running) BurstKind.STOP else BurstKind.START,
                                )
                                RoundButton(Glyph.PLUS_ONE, "+1 min", {
                                    TimerController.addMs(60_000L)
                                    Fx.cue(Cue.TIMER_SET, 0.5f)
                                }, burst = BurstKind.TIMER_SET)
                            }
                            TimerSnapshot.State.RINGING -> {
                                RoundButton(
                                    Glyph.CLOSE, "Stop",
                                    onClick = {
                                        TimerController.reset()
                                        Fx.cue(Cue.RESET, 0.6f)
                                    },
                                    size = 72.dp, emphasis = true, burst = BurstKind.RESET,
                                )
                            }
                        }
                    }
                }
            }
        }

        TimerOptions(timers.firstOrNull { it.id == optionsFor }, onDismiss = { optionsFor = null })
    }
}
