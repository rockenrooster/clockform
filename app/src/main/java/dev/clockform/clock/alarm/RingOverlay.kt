package dev.clockform.clock.alarm

import android.graphics.Typeface
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.clockform.clock.R
import dev.clockform.clock.audio.Feedback
import dev.clockform.clock.core.Cue
import dev.clockform.clock.core.SceneBus
import dev.clockform.clock.core.SceneEvent
import dev.clockform.clock.core.UiPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

enum class RingAction { DISMISS, SNOOZE }

/** The awakening plays alone first; the controls condense in after this (or at the first touch). */
private const val REVEAL_DELAY_MS = 2_600L
/** How far the orb must travel (of its half-track) to commit. */
private const val COMMIT_AT = 0.82f
private const val HOLD_MS = 1_400

/** What the overlay asks the scene to keep clear, in surface pixels. */
internal data class RingInsets(val top: Float, val bottom: Float, val right: Float)

/**
 * Legibility follows the palette's ink: light ink (dark worlds) gets a dark shadow over a dark scrim; dark ink
 * (light worlds such as Prism) gets a soft light halo over a light scrim, so text never sits pale on pale.
 */
private class RingLook(ink: Color) {
    val darkInk = ink.luminance() < 0.5f
    val shadow = if (darkInk) {
        Shadow(color = Color.White.copy(alpha = 0.9f), offset = Offset.Zero, blurRadius = 14f)
    } else {
        Shadow(color = Color.Black.copy(alpha = 0.75f), offset = Offset(0f, 2f), blurRadius = 12f)
    }
    val scrim = if (darkInk) Color.White else Color.Black
    /** Resting alpha of secondary text (labels, caption, hint). */
    val secondary = if (darkInk) 0.88f else 0.78f
}

/**
 * The ring screen's controls: the alarm's label with its voice (or snooze count) above, and one glowing glass
 * track whose orb slides right to dismiss (or is held still to dismiss) and left to snooze (timer: +1 minute).
 * The hero numerals belong to the scene, so no time is repeated here. Portrait: heading on top, controls at the
 * bottom over a soft dark scrim. Landscape: heading and controls share a right-hand column over a side scrim.
 * Foundation only, drawn on Canvas in the theme's [UiPalette]. Every touch is forwarded to the scene.
 */
@Composable
internal fun RingOverlay(
    session: RingSession,
    palette: UiPalette,
    fontFamily: String,
    motion: Float,
    visible: Boolean,
    onInsets: (RingInsets) -> Unit,
    onCommit: (RingAction) -> Unit,
) {
    val ink = Color(palette.ink)
    val inkDim = Color(palette.inkDim)
    val accent = Color(palette.accent)
    val family = remember(fontFamily) { FontFamily(Typeface.create(fontFamily, Typeface.NORMAL)) }
    val look = remember(palette.ink) { RingLook(ink) }
    val scrim = look.scrim
    val reportInsets by rememberUpdatedState(onInsets)

    var revealed by remember(session.token) { mutableStateOf(false) }
    LaunchedEffect(session.token) {
        delay(REVEAL_DELAY_MS)
        revealed = true
    }
    val appear by animateFloatAsState(
        targetValue = if (revealed && visible) 1f else 0f,
        animationSpec = tween(if (visible) 1_800 else 450, easing = FastOutSlowInEasing),
        label = "ringOverlayAppear",
    )

    val caption = when {
        session.kind == RingKind.TIMER -> session.subtitle
        session.snoozes == 1 -> stringResource(R.string.ring_caption_snoozed_once)
        session.snoozes > 1 -> stringResource(R.string.ring_caption_snoozed, session.snoozes)
        else -> session.tone.title
    }.uppercase()

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .pointerInput(session.token) {
                // Observe (never consume) every touch: reveal the controls and let the scene ripple.
                awaitPointerEventScope {
                    while (true) {
                        val ev = awaitPointerEvent(PointerEventPass.Initial)
                        val c = ev.changes.firstOrNull() ?: continue
                        val action = when {
                            c.changedToDownIgnoreConsumed() -> 0
                            c.changedToUpIgnoreConsumed() -> 2
                            else -> 1
                        }
                        if (action == 0) revealed = true
                        SceneBus.post(SceneEvent.Touch(c.position.x, c.position.y, action))
                    }
                }
            },
    ) {
        val landscape = maxWidth > maxHeight
        val rootHeightPx = constraints.maxHeight.toFloat()
        val track = @Composable { modifier: Modifier ->
            SlideTrack(
                modifier = modifier,
                isTimer = session.kind == RingKind.TIMER,
                enabled = visible && revealed,
                ink = ink,
                inkDim = inkDim,
                accent = accent,
                glass = Color(palette.glass),
                glassEdge = Color(palette.glassEdge),
                family = family,
                motion = motion.coerceIn(0f, 1f),
                look = look,
                onCommit = onCommit,
            )
        }

        if (landscape) {
            val columnWidth = (maxWidth * 0.4f).coerceIn(300.dp, 440.dp)
            val columnPx = with(LocalDensity.current) { columnWidth.toPx() }
            // The hero centres itself in the band left of the column, at full height.
            LaunchedEffect(columnPx) { reportInsets(RingInsets(top = 0f, bottom = 0f, right = columnPx)) }
            Column(
                Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .width(columnWidth)
                    .alpha(appear)
                    .background(
                        Brush.horizontalGradient(
                            0f to scrim.copy(alpha = 0f),
                            0.28f to scrim.copy(alpha = 0.42f),
                            1f to scrim.copy(alpha = 0.68f),
                        ),
                    )
                    .safeDrawingPadding()
                    .padding(start = 40.dp, end = 28.dp, top = 28.dp, bottom = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Heading(caption, session.title, ink, family, look, Modifier.fillMaxWidth())
                track(Modifier.fillMaxWidth())
            }
        } else {
            var topInset by remember { mutableFloatStateOf(0f) }
            var bottomInset by remember { mutableFloatStateOf(0f) }
            Heading(
                caption, session.title, ink, family, look,
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .alpha(appear)
                    .background(Brush.verticalGradient(0f to scrim.copy(alpha = 0.38f), 1f to scrim.copy(alpha = 0f)))
                    .safeDrawingPadding()
                    .padding(start = 32.dp, end = 32.dp, top = 28.dp, bottom = 36.dp)
                    .onGloballyPositioned { c ->
                        topInset = c.positionInRoot().y + c.size.height
                        reportInsets(RingInsets(top = topInset, bottom = bottomInset, right = 0f))
                    },
            )
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .alpha(appear)
                    .background(
                        Brush.verticalGradient(
                            0f to scrim.copy(alpha = 0f),
                            0.35f to scrim.copy(alpha = 0.45f),
                            1f to scrim.copy(alpha = 0.7f),
                        ),
                    )
                    .safeDrawingPadding()
                    .padding(start = 28.dp, end = 28.dp, top = 72.dp, bottom = 28.dp),
            ) {
                track(
                    Modifier
                        .fillMaxWidth()
                        .onGloballyPositioned { c ->
                            bottomInset = (rootHeightPx - c.positionInRoot().y).coerceAtLeast(0f)
                            reportInsets(RingInsets(top = topInset, bottom = bottomInset, right = 0f))
                        },
                )
            }
        }
    }
}

@Composable
private fun Heading(caption: String, title: String, ink: Color, family: FontFamily, look: RingLook, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        BasicText(
            text = caption,
            style = TextStyle(
                color = ink.copy(alpha = ink.alpha * look.secondary), fontSize = 13.sp, letterSpacing = 0.3.em,
                fontFamily = family, textAlign = TextAlign.Center, shadow = look.shadow,
            ),
        )
        Spacer(Modifier.height(8.dp))
        BasicText(
            text = title,
            maxLines = 2,
            style = TextStyle(
                color = ink, fontSize = 28.sp, fontWeight = FontWeight.Light, letterSpacing = 0.04.em,
                fontFamily = family, textAlign = TextAlign.Center, shadow = look.shadow,
            ),
        )
    }
}

@Composable
private fun SlideTrack(
    modifier: Modifier,
    isTimer: Boolean,
    enabled: Boolean,
    ink: Color,
    inkDim: Color,
    accent: Color,
    glass: Color,
    glassEdge: Color,
    family: FontFamily,
    motion: Float,
    look: RingLook,
    onCommit: (RingAction) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var drag by remember { mutableFloatStateOf(0f) }        // -1 snooze ... 0 rest ... 1 dismiss
    var holding by remember { mutableStateOf(false) }
    var committed by remember { mutableStateOf(false) }
    var armed by remember { mutableIntStateOf(0) }
    val hold = remember { Animatable(0f) }
    val commitNow by rememberUpdatedState(onCommit)

    fun commit(action: RingAction) {
        if (committed) return
        committed = true
        holding = false
        commitNow(action)
    }

    LaunchedEffect(holding) {
        if (holding) {
            hold.animateTo(1f, tween(HOLD_MS, easing = LinearEasing))
            commit(RingAction.DISMISS)
        } else if (!committed) {
            hold.animateTo(0f, tween(260))
        }
    }

    val breathing = rememberInfiniteTransition(label = "ringTrack")
    val breath by breathing.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2_600, easing = LinearEasing)),
        label = "ringTrackBreath",
    )

    val leftLabel = if (isTimer) stringResource(R.string.action_add_minute) else stringResource(R.string.ring_snooze_label, RingService.SNOOZE_MINUTES)
    val rightLabel = if (isTimer) stringResource(R.string.action_stop) else stringResource(R.string.action_dismiss)
    val hint = if (isTimer) stringResource(R.string.ring_hint_timer) else stringResource(R.string.ring_hint_alarm)
    val labelStyle = TextStyle(fontSize = 14.sp, letterSpacing = 0.16.em, fontFamily = family, shadow = look.shadow)
    val labelRest = ink.copy(alpha = ink.alpha * look.secondary)

    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            BasicText(leftLabel.uppercase(), style = labelStyle.copy(color = lerp(labelRest, ink, (-drag).coerceIn(0f, 1f))))
            BasicText(rightLabel.uppercase(), style = labelStyle.copy(color = lerp(labelRest, accent, drag.coerceIn(0f, 1f))))
        }
        Spacer(Modifier.height(12.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(76.dp)
                .semantics {
                    contentDescription = hint
                    customActions = listOf(
                        CustomAccessibilityAction(rightLabel) { commit(RingAction.DISMISS); true },
                        CustomAccessibilityAction(leftLabel) { commit(RingAction.SNOOZE); true },
                    )
                }
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (committed) return@awaitEachGesture
                        holding = true
                        val travel = (size.width / 2f - size.height / 2f).coerceAtLeast(1f)
                        val slop = viewConfiguration.touchSlop
                        var dragging = false
                        var total = 0f
                        while (true) {
                            val ev = awaitPointerEvent()
                            val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                            if (!c.pressed) break
                            val dx = c.position.x - c.previousPosition.x
                            total += dx
                            if (!dragging && abs(total) > slop) {
                                dragging = true
                                holding = false
                            }
                            if (dragging) {
                                drag = (drag + dx / travel).coerceIn(-1f, 1f)
                                val side = when {
                                    drag >= COMMIT_AT -> 1
                                    drag <= -COMMIT_AT -> -1
                                    else -> 0
                                }
                                if (side != armed) {
                                    armed = side
                                    Feedback.cue(if (side != 0) Cue.DETENT_MAJOR else Cue.DETENT, if (side != 0) 0.8f else 0.4f)
                                }
                                c.consume()
                            }
                        }
                        holding = false
                        if (committed) return@awaitEachGesture
                        val from = drag
                        when {
                            from >= COMMIT_AT -> {
                                commit(RingAction.DISMISS)
                                scope.launch { animate(from, 1f, animationSpec = tween(200)) { v, _ -> drag = v } }
                            }
                            from <= -COMMIT_AT -> {
                                commit(RingAction.SNOOZE)
                                scope.launch { animate(from, -1f, animationSpec = tween(200)) { v, _ -> drag = v } }
                            }
                            else -> scope.launch {
                                armed = 0
                                animate(from, 0f, animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMediumLow)) { v, _ -> drag = v }
                            }
                        }
                    }
                },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                drawTrack(drag, hold.value, breath, motion, ink, inkDim, accent, glass, glassEdge, look.darkInk)
            }
        }
        Spacer(Modifier.height(14.dp))
        BasicText(
            hint,
            style = TextStyle(
                color = ink.copy(alpha = ink.alpha * maxOf(look.secondary, 0.85f)), fontSize = 14.sp, letterSpacing = 0.04.em,
                fontFamily = family, textAlign = TextAlign.Center, shadow = look.shadow,
            ),
        )
    }
}

private fun DrawScope.drawTrack(
    drag: Float, hold: Float, breath: Float, motion: Float,
    ink: Color, inkDim: Color, accent: Color, glass: Color, glassEdge: Color,
    /** Light world: the pale glass needs an ink hairline to read against a light scrim. */
    outlineWithInk: Boolean,
) {
    val w = size.width
    val h = size.height
    val r = h / 2f
    val cy = h / 2f
    val travel = (w / 2f - r).coerceAtLeast(1f)
    val orbX = w / 2f + drag * travel
    val corner = CornerRadius(r, r)
    val dismissPull = drag.coerceIn(0f, 1f)
    val snoozePull = (-drag).coerceIn(0f, 1f)

    // Glass body, then light gathering on the side the orb travels to.
    drawRoundRect(color = glass, size = Size(w, h), cornerRadius = corner)
    if (dismissPull > 0f) {
        drawRoundRect(
            brush = Brush.horizontalGradient(listOf(Color.Transparent, accent.copy(alpha = 0.6f * dismissPull)), startX = w / 2f, endX = w),
            size = Size(w, h), cornerRadius = corner,
        )
    }
    if (snoozePull > 0f) {
        drawRoundRect(
            brush = Brush.horizontalGradient(listOf(Color.Transparent, ink.copy(alpha = 0.35f * snoozePull)), startX = w / 2f, endX = 0f),
            size = Size(w, h), cornerRadius = corner,
        )
    }
    drawRoundRect(color = glassEdge, size = Size(w, h), cornerRadius = corner, style = Stroke(width = 1.dp.toPx()))
    if (outlineWithInk) {
        drawRoundRect(color = ink.copy(alpha = 0.22f), size = Size(w, h), cornerRadius = corner, style = Stroke(width = 1.dp.toPx()))
    }

    // Chevrons drifting outward from the orb, fading as it is pulled.
    val rest = 1f - abs(drag)
    val stroke = 1.6.dp.toPx()
    for (side in intArrayOf(-1, 1)) {
        for (i in 0 until 3) {
            val p = if (motion > 0f) (breath + i / 3f) % 1f else (i + 0.5f) / 3f
            val x = w / 2f + side * (r * 1.5f + p * (travel - r * 1.1f).coerceAtLeast(0f))
            val a = sin(p * PI).toFloat() * 0.6f * rest
            val color = if (side > 0) accent else ink
            chevron(x, cy, side.toFloat(), r * 0.22f, color.copy(alpha = color.alpha * a), stroke)
        }
    }

    // End marks: a bright bead (dismiss), a quiet ring (snooze).
    drawCircle(color = accent.copy(alpha = 0.3f + 0.7f * dismissPull), radius = r * 0.14f, center = Offset(w - r, cy))
    drawCircle(
        color = inkDim.copy(alpha = 0.5f + 0.5f * snoozePull), radius = r * 0.16f, center = Offset(r, cy),
        style = Stroke(width = 1.5.dp.toPx()),
    )

    // The orb: a breathing halo and a glowing core lit from the upper left.
    val pulse = if (motion > 0f) 0.5f + 0.5f * sin(breath * 2f * PI).toFloat() else 0.5f
    val orbR = r * 0.74f
    val center = Offset(orbX, cy)
    val haloR = orbR * (2.1f + 0.5f * pulse * motion + 0.6f * abs(drag))
    drawCircle(
        brush = Brush.radialGradient(listOf(accent.copy(alpha = 0.42f + 0.25f * pulse), Color.Transparent), center = center, radius = haloR),
        radius = haloR, center = center,
    )
    drawCircle(
        brush = Brush.radialGradient(
            listOf(Color.White.copy(alpha = 0.95f), accent, accent.copy(alpha = 0.7f)),
            center = Offset(orbX - orbR * 0.3f, cy - orbR * 0.3f),
            radius = orbR * 1.4f,
        ),
        radius = orbR, center = center,
    )

    // Hold progress: a ring closing around the orb.
    if (hold > 0f) {
        val ringR = orbR * 1.32f
        drawArc(
            color = accent, startAngle = -90f, sweepAngle = 360f * hold, useCenter = false,
            topLeft = Offset(orbX - ringR, cy - ringR), size = Size(ringR * 2f, ringR * 2f),
            style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round),
        )
    }
}

private fun DrawScope.chevron(x: Float, y: Float, dir: Float, s: Float, color: Color, stroke: Float) {
    val path = Path().apply {
        moveTo(x - dir * s * 0.5f, y - s)
        lineTo(x + dir * s * 0.5f, y)
        lineTo(x - dir * s * 0.5f, y + s)
    }
    drawPath(path, color, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
}
