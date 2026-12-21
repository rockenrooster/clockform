package dev.clockform.clock.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.clockform.clock.core.BurstKind
import dev.clockform.clock.core.Cue
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin

// Precision-instrument controls with a showman's touch: hairlines, jewels and needles in the theme's palette,
// and every touch answered with spring, light and a ripple through the glass. All flourish scales with
// Settings.motion (LocalMotion); at 0 only short fades remain. Visuals move in layers and draw passes only,
// so hit targets never shift.

private fun Offset.mix(o: Offset, t: Float) = Offset(x + (o.x - x) * t, y + (o.y - y) * t)

/**
 * A press target with its own gesture: pressed while the finger is down and inside; fires on release.
 * Cancels if a parent (the mode pager, a scroller) takes the gesture. [content] gets the animated press 0..1.
 *
 * Flourish: squash to ~0.92 and spring back past 1 on release; a light ring blooms outward while held; a
 * specular glint sweeps across; the inner glow leans toward the finger; release sends a shockwave from the
 * touch point. [fxRadius] is the corner radius the effects clip to (null = pill / circle). [burst] also posts a
 * scene Burst at the control's centre on click, so the world answers where the button is.
 */
@Composable
fun Pressable(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    label: String? = null,
    role: Role = Role.Button,
    contentAlignment: Alignment = Alignment.Center,
    fxRadius: Dp? = null,
    burst: BurstKind? = null,
    burstStrength: Float = 0.6f,
    effects: Boolean = true,
    /** Long-press action (rename / delete menus); the click then doesn't fire. */
    onLongClick: (() -> Unit)? = null,
    content: @Composable BoxScope.(pressed: Float) -> Unit,
) {
    val ui = LocalUi.current
    val longClick by rememberUpdatedState(onLongClick)
    val m = LocalMotion.current
    val scope = rememberCoroutineScope()
    val press = remember { Animatable(0f) }
    val glint = remember { Animatable(1f) }
    val wave = remember { Animatable(1f) }
    val touch = remember { floatArrayOf(Float.NaN, Float.NaN) }
    val coords = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val click by rememberUpdatedState(onClick)
    val burstKind by rememberUpdatedState(burst)
    val fx = effects && m >= 0.05f

    Box(
        modifier
            .semantics {
                this.role = role
                if (label != null) contentDescription = label
                if (!enabled) disabled()
                this.onClick(label = null) { if (enabled) click(); enabled }
            }
            .onGloballyPositioned { coords[0] = it }
            .pointerInput(enabled, fx) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    // Consume the down so an enclosing press target (a slip around a toggle) stays still.
                    val down = awaitFirstDown().also { it.consume() }
                    touch[0] = down.position.x; touch[1] = down.position.y
                    scope.launch { press.animateTo(1f, spring(dampingRatio = 0.7f, stiffness = 1400f)) }
                    if (fx) scope.launch {
                        glint.snapTo(0f)
                        glint.animateTo(1f, tween((640 / m.coerceIn(0.5f, 1f)).toInt()))
                    }
                    var cancelled = false
                    val lc = longClick
                    val up = if (lc != null) {
                        withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                            waitForUpOrCancellation().also { if (it == null) cancelled = true }
                        }
                    } else {
                        waitForUpOrCancellation().also { if (it == null) cancelled = true }
                    }
                    scope.launch {
                        press.animateTo(0f, if (fx) spring(dampingRatio = 0.3f, stiffness = 520f) else tween(160))
                    }
                    if (up == null && !cancelled && lc != null) {
                        // Long press: a deeper shockwave, the action, then swallow the rest of the gesture.
                        if (fx) scope.launch {
                            wave.snapTo(0f)
                            wave.animateTo(1f, tween(700))
                        }
                        lc()
                        do {
                            val e = awaitPointerEvent()
                            e.changes.forEach { it.consume() }
                        } while (e.changes.any { it.pressed })
                        return@awaitEachGesture
                    }
                    if (up != null) {
                        up.consume()
                        touch[0] = up.position.x; touch[1] = up.position.y
                        if (fx) scope.launch {
                            wave.snapTo(0f)
                            wave.animateTo(1f, tween((420 + 260 * m).toInt()))
                        }
                        val kind = burstKind
                        val c = coords[0]
                        if (kind != null && c != null && c.isAttached) {
                            val pos = c.positionInRoot()
                            Fx.burst(kind, pos.x + c.size.width / 2f, pos.y + c.size.height / 2f, burstStrength)
                        }
                        click()
                    }
                }
            }
            .graphicsLayer {
                // press < 0 during the release overshoot: the control swells a touch past its size.
                val s = 1f - 0.08f * press.value * (if (fx) m else 0.5f)
                scaleX = s; scaleY = s
                alpha = if (enabled) 1f else 0.38f
            }
            .drawWithContent {
                drawContent()
                if (!fx) return@drawWithContent
                val v = press.value.coerceIn(0f, 1f)
                val g = glint.value
                val w = wave.value
                if (v <= 0.002f && g >= 1f && w >= 1f) return@drawWithContent
                val r = fxRadius?.toPx() ?: (size.minDimension / 2f)
                val c = Offset(size.width / 2f, size.height / 2f)
                val t = if (touch[0].isNaN()) c else Offset(touch[0], touch[1])
                val shape = Path().apply {
                    addRoundRect(RoundRect(0f, 0f, size.width, size.height, CornerRadius(r, r)))
                }
                clipPath(shape) {
                    if (v > 0.002f) {
                        // The glow leans toward the finger, as if drawn to it.
                        val mc = c.mix(t, 0.65f)
                        val rad = size.maxDimension * 0.8f
                        drawCircle(
                            Brush.radialGradient(listOf(ui.accent.copy(alpha = 0.4f * v), Color.Transparent), center = mc, radius = rad),
                            radius = rad, center = mc,
                        )
                    }
                    if (g < 1f) {
                        // A specular glint sweeping across the glass.
                        val x = -size.width * 0.4f + size.width * 1.8f * g
                        val k = size.height * 0.7f
                        drawRect(
                            Brush.linearGradient(
                                listOf(Color.Transparent, Color.White.copy(alpha = 0.3f * (1f - g * 0.6f)), Color.Transparent),
                                start = Offset(x - k, 0f), end = Offset(x + k * 0.3f, size.height),
                            ),
                        )
                    }
                }
                if (v > 0.002f) {
                    // The bloom ring, opening outward while held.
                    val e = 5f * density * v * m
                    drawRoundRect(
                        ui.accent.copy(alpha = 0.6f * v), topLeft = Offset(-e, -e), size = Size(size.width + 2 * e, size.height + 2 * e),
                        cornerRadius = CornerRadius(r + e, r + e), style = Stroke(1.4f * density),
                    )
                }
                if (w < 1f) {
                    // Release shockwave from the touch point.
                    val inv = 1f - w
                    drawCircle(
                        ui.accent.copy(alpha = 0.65f * inv * inv), size.maxDimension * (0.15f + 1.1f * w * m), t,
                        style = Stroke((0.6f + 3f * inv) * density),
                    )
                }
            },
        contentAlignment = contentAlignment,
    ) { content(press.value.coerceIn(0f, 1f)) }
}

/** The glass slip look: translucent fill, hairline edge, a faint top sheen. Pressed: accent fill and edge. */
fun Modifier.glass(ui: Ui, radius: Dp = 18.dp, press: Float = 0f, selected: Boolean = false, fillBoost: Float = 0f): Modifier =
    drawBehind { drawGlass(ui, radius.toPx(), press, selected, fillBoost) }

fun DrawScope.drawGlass(ui: Ui, radiusPx: Float, press: Float, selected: Boolean = false, fillBoost: Float = 0f) {
    val cr = CornerRadius(radiusPx, radiusPx)
    val base = ui.glass.copy(alpha = (ui.glass.alpha + fillBoost).coerceAtMost(1f))
    val fill = lerp(base, ui.accent.copy(alpha = 0.34f), press)
    drawRoundRect(fill, cornerRadius = cr)
    // Sheen: light catching the top edge of the glass.
    drawRoundRect(
        Brush.verticalGradient(0f to Color.White.copy(alpha = 0.07f), 0.35f to Color.Transparent),
        cornerRadius = cr,
    )
    val edge = when {
        press > 0f -> lerp(if (selected) ui.accent else ui.glassEdge, ui.accent, press)
        selected -> ui.accent
        else -> ui.glassEdge
    }
    val w = (if (selected) 1.5f else 1f) * density + press * density
    drawRoundRect(
        edge, topLeft = Offset(w / 2f, w / 2f), size = Size(size.width - w, size.height - w),
        cornerRadius = CornerRadius(radiusPx - w / 2f, radiusPx - w / 2f), style = Stroke(w),
    )
}

/** A dark glass plate behind a control cluster or list so it reads over the brightest scene art. */
fun Modifier.plate(ui: Ui, radius: Dp = 28.dp): Modifier = drawBehind {
    val r = radius.toPx()
    drawRoundRect(
        Brush.verticalGradient(listOf(ui.scrim.copy(alpha = 0.36f), ui.scrim.copy(alpha = 0.54f))),
        cornerRadius = CornerRadius(r, r),
    )
    drawGlass(ui, r, 0f)
}

/**
 * The idle "breathing" glow of the one primary action on screen: a slow swell of light around it. Composed only
 * when [on] and motion allows; returns a state read in draw only (no recomposition).
 */
@Composable
private fun breathing(on: Boolean): androidx.compose.runtime.State<Float>? {
    if (!on || LocalMotion.current < 0.05f) return null
    val tr = rememberInfiniteTransition(label = "breathe")
    return tr.animateFloat(
        0f, 1f, infiniteRepeatable(tween(2400, easing = androidx.compose.animation.core.FastOutSlowInEasing), RepeatMode.Reverse),
        label = "breath",
    )
}

/** A text (and optional glyph) button on glass. [emphasis] = the primary action, accent-lit. */
@Composable
fun GlassButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    glyph: Glyph? = null,
    emphasis: Boolean = false,
    enabled: Boolean = true,
    height: Dp = 48.dp,
    burst: BurstKind? = null,
    breathe: Boolean = false,
) {
    val ui = LocalUi.current
    val breath = breathing(breathe && enabled)
    Pressable(onClick, modifier.heightIn(min = height), enabled = enabled, label = text, fxRadius = height / 2, burst = burst) { p ->
        Box(
            Modifier
                .matchParentSize()
                .drawBehind {
                    val b = breath?.value
                    if (b != null) {
                        val e = (3f + 5f * b) * density
                        drawRoundRect(
                            ui.accent.copy(alpha = 0.10f + 0.22f * b), topLeft = Offset(-e, -e),
                            size = Size(size.width + 2 * e, size.height + 2 * e),
                            cornerRadius = CornerRadius(size.height / 2f + e, size.height / 2f + e), style = Stroke((1f + 2f * b) * density),
                        )
                    }
                }
                .glass(ui, height / 2, p, selected = emphasis, fillBoost = if (emphasis) 0.08f else 0f),
        )
        Row(
            Modifier.padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            val c = if (emphasis || p > 0.5f) ui.ink else ui.ink.copy(alpha = 0.92f)
            if (glyph != null) {
                GlyphIcon(glyph, if (emphasis) ui.accent else c, size = 16.dp)
                if (text.isNotEmpty()) Spacer(Modifier.width(10.dp))
            }
            if (text.isNotEmpty()) Caps(text, size = 12.sp, color = c, tracking = 0.2f)
        }
    }
}

/** A round glyph-only button (with a caption under it when [caption] is set). */
@Composable
fun RoundButton(
    glyph: Glyph,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 64.dp,
    emphasis: Boolean = false,
    enabled: Boolean = true,
    caption: Boolean = true,
    burst: BurstKind? = null,
    breathe: Boolean = false,
) {
    val ui = LocalUi.current
    val m = LocalMotion.current
    val breath = breathing(breathe && enabled)
    // The glyph pops in whenever it changes (play ↔ pause), with a twist.
    val pop = remember { Animatable(1f) }
    LaunchedEffect(glyph) {
        if (m >= 0.05f && pop.value != 0f) {
            pop.snapTo(0f)
            pop.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 420f))
        }
    }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Pressable(onClick, Modifier.size(size), enabled = enabled, label = label, burst = burst) { p ->
            Canvas(Modifier.size(size)) {
                val b = breath?.value
                if (b != null) {
                    val rr = this.size.minDimension / 2f + (4f + 7f * b) * density
                    drawCircle(ui.accent.copy(alpha = 0.12f + 0.25f * b), rr, style = Stroke((1f + 2.2f * b) * density))
                    drawCircle(
                        Brush.radialGradient(listOf(ui.accent.copy(alpha = 0.16f * b), Color.Transparent), center = center, radius = rr * 1.5f),
                        radius = rr * 1.5f,
                    )
                }
                drawGlass(ui, this.size.minDimension / 2f, p, selected = emphasis, fillBoost = if (emphasis) 0.06f else 0f)
                if (emphasis) {
                    drawCircle(
                        Brush.radialGradient(
                            listOf(ui.accent.copy(alpha = 0.22f + 0.2f * p), Color.Transparent),
                            center = center, radius = this.size.minDimension * 0.7f,
                        ),
                        radius = this.size.minDimension * 0.7f,
                    )
                }
            }
            GlyphIcon(
                glyph, if (emphasis) ui.accent else ui.ink,
                Modifier.graphicsLayer {
                    val v = pop.value
                    scaleX = 0.4f + 0.6f * v; scaleY = 0.4f + 0.6f * v
                    rotationZ = (1f - v) * -90f * m
                    alpha = v.coerceIn(0f, 1f)
                },
                size = size * 0.34f, stroke = 1.8.dp,
            )
        }
        if (caption) {
            Spacer(Modifier.height(8.dp))
            Caps(label, size = 10.sp, color = if (enabled) ui.inkDim else ui.inkDim.copy(alpha = 0.4f))
        }
    }
}

/**
 * The jewel switch: the jewel travels with overshoot, dragging a fading light trail; the track fills behind it
 * with a liquid wipe whose edge ripples while it moves.
 */
@Composable
fun JewelToggle(checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier, label: String = "") {
    val ui = LocalUi.current
    val m = LocalMotion.current
    val target = if (checked) 1f else 0f
    val t by animateFloatAsState(
        target, if (m < 0.05f) tween(140) else spring(dampingRatio = 0.4f, stiffness = 380f), label = "toggle",
    )
    Pressable(
        onClick = {
            val next = !checked
            Fx.cue(if (next) Cue.TOGGLE_ON else Cue.TOGGLE_OFF)
            onChange(next)
        },
        modifier = modifier.size(width = 52.dp, height = 44.dp).semantics { stateDescription = if (checked) "On" else "Off" },
        label = label,
        role = Role.Switch,
        effects = false,
    ) { p ->
        Canvas(Modifier.size(width = 46.dp, height = 26.dp)) {
            val h = size.height
            val r = h / 2f
            val cr = CornerRadius(r, r)
            val tc = t.coerceIn(0f, 1f)
            val moving = abs(target - t).coerceIn(0f, 1f) * m
            drawRoundRect(ui.glass, cornerRadius = cr)
            // Liquid wipe: the fill's leading edge is a travelling wave while the jewel moves.
            val capsule = Path().apply { addRoundRect(RoundRect(0f, 0f, size.width, h, cr)) }
            clipPath(capsule) {
                val edgeX = r + (size.width - 2 * r) * t
                val amp = 3.2f * density * moving
                val liquid = Path().apply {
                    moveTo(0f, 0f)
                    val steps = 10
                    for (i in 0..steps) {
                        val y = h * i / steps
                        lineTo(edgeX + amp * sin(i / steps.toFloat() * 2f * PI.toFloat() + t * 9f), y)
                    }
                    lineTo(0f, h)
                    close()
                }
                drawPath(
                    liquid,
                    Brush.horizontalGradient(listOf(ui.accent.copy(alpha = 0.12f * tc), ui.accent.copy(alpha = 0.42f * tc))),
                )
            }
            drawRoundRect(
                lerp(lerp(ui.glassEdge, ui.accent, tc), ui.ink, p * 0.6f), cornerRadius = cr,
                style = Stroke(1.2f * density),
            )
            val jr = r * 0.62f
            val cx = r + (size.width - 2 * r) * t
            val jc = Offset(cx, h / 2f)
            // Light trail behind the travelling jewel.
            if (moving > 0.02f) {
                val dir = if (target > 0.5f) -1f else 1f
                for (k in 1..5) {
                    val gx = cx + dir * k * 3.2f * density * (0.4f + moving * 2f)
                    drawCircle(ui.accent.copy(alpha = 0.32f * moving * (1f - k / 6f)), jr * (1f - k * 0.1f), Offset(gx, h / 2f))
                }
            }
            if (tc > 0.01f) {
                drawCircle(
                    Brush.radialGradient(listOf(ui.accent.copy(alpha = 0.55f * tc), Color.Transparent), center = jc, radius = r * 1.8f),
                    radius = r * 1.8f, center = jc,
                )
            }
            // The jewel squashes along its travel.
            val squash = 1f + 0.35f * moving
            drawOval(
                lerp(ui.inkDim, ui.accent, tc),
                topLeft = Offset(jc.x - jr * squash * (1f + 0.12f * p), jc.y - jr / squash * (1f + 0.12f * p)),
                size = Size(2 * jr * squash * (1f + 0.12f * p), 2 * jr / squash * (1f + 0.12f * p)),
            )
            drawCircle(Color.White.copy(alpha = 0.35f * tc), jr * 0.35f, Offset(jc.x - jr * 0.25f, jc.y - jr * 0.25f))
        }
    }
}

/**
 * A precision scale: hairline track with 21 ticks (majors every quarter), an accent fill and a needle.
 * Drag or tap anywhere on it. Detents sound every 5 %, major ones every 25 %. The needle stretches with the
 * finger's speed, and a sheen runs along the fill while it's held.
 */
@Composable
fun InstrumentSlider(
    value: Float,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    label: String = "",
) {
    val ui = LocalUi.current
    val m = LocalMotion.current
    val change by rememberUpdatedState(onChange)
    val current by rememberUpdatedState(value)
    var active by remember { mutableStateOf(false) }
    val lit by animateFloatAsState(if (active) 1f else 0f, tween(160), label = "lit")
    val shown by animateFloatAsState(
        value, if (m < 0.05f) tween(80) else spring(stiffness = 700f, dampingRatio = 0.55f), label = "shown",
    )
    val speed = remember { mutableFloatStateOf(0f) }
    val stretch by animateFloatAsState(speed.floatValue, spring(stiffness = 300f, dampingRatio = 0.5f), label = "stretch")
    val sheen = remember { Animatable(0f) }
    LaunchedEffect(active, m) {
        if (active && m >= 0.05f) {
            while (true) {
                sheen.snapTo(0f)
                sheen.animateTo(1f, tween(900, easing = LinearEasing))
            }
        } else {
            sheen.snapTo(0f)
        }
    }
    val widthPx = remember { mutableFloatStateOf(1f) }
    val padPx = with(LocalDensity.current) { 12.dp.toPx() }
    val last = remember { floatArrayOf(Float.NaN, 0f) }

    fun set(x: Float) {
        val now = System.nanoTime() / 1_000_000f
        if (!last[0].isNaN()) {
            val dt = (now - last[1]).coerceAtLeast(1f)
            speed.floatValue = (abs(x - last[0]) / dt / 3f).coerceIn(0f, 1f) * m
        }
        last[0] = x; last[1] = now
        val usable = (widthPx.floatValue - 2 * padPx).coerceAtLeast(1f)
        val v = (((x - padPx) / usable).coerceIn(0f, 1f) * 100f).roundToInt() / 100f
        val before = (current * 20f).roundToInt()
        val after = (v * 20f).roundToInt()
        if (before != after) Fx.detent(after % 5 == 0, 0.7f)
        if (v != current) change(v)
    }
    fun release() { active = false; speed.floatValue = 0f; last[0] = Float.NaN }

    Canvas(
        modifier
            .fillMaxWidth()
            .height(40.dp)
            .onSizeChanged { widthPx.floatValue = it.width.toFloat() }
            .semantics {
                contentDescription = label
                stateDescription = "${(value * 100).roundToInt()} percent"
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = { active = true; tryAwaitRelease(); release() },
                    onTap = { set(it.x) },
                )
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { active = true; set(it.x) },
                    onDragEnd = { release() },
                    onDragCancel = { release() },
                ) { change, _ -> change.consume(); set(change.position.x) }
            },
    ) {
        val pad = padPx
        val y = size.height * 0.42f
        val w = size.width - 2 * pad
        val x = pad + w * shown.coerceIn(0f, 1f)
        for (i in 0..20) {
            val tx = pad + w * i / 20f
            val major = i % 5 == 0
            val passed = tx <= x + 0.5f
            // Ticks near the needle lift toward it like filings to a magnet.
            val near = (1f - abs(tx - x) / (w * 0.12f)).coerceIn(0f, 1f) * lit * m
            val tickColor = if (passed) lerp(ui.inkDim, ui.accent, 0.55f + 0.45f * lit) else ui.inkDim.copy(alpha = 0.55f)
            drawLine(
                tickColor, Offset(tx, y + 6f * density), Offset(tx, y + ((if (major) 13f else 9f) + 5f * near) * density),
                strokeWidth = (if (major) 1.3f else 0.9f) * density, cap = StrokeCap.Round,
            )
        }
        drawLine(ui.glassEdge, Offset(pad, y), Offset(pad + w, y), 1.2f * density, StrokeCap.Round)
        drawLine(ui.accent, Offset(pad, y), Offset(x, y), (1.6f + 0.8f * lit) * density, StrokeCap.Round)
        if (active && sheen.value > 0f && x > pad + 4f) {
            val sx = pad + (x - pad) * sheen.value
            drawLine(
                Brush.horizontalGradient(
                    listOf(Color.Transparent, Color.White.copy(alpha = 0.8f), Color.Transparent),
                    startX = sx - 24f * density, endX = sx + 24f * density,
                ),
                Offset(maxOf(pad, sx - 24f * density), y), Offset(minOf(x, sx + 24f * density), y), 2.6f * density, StrokeCap.Round,
            )
        }
        drawCircle(
            Brush.radialGradient(listOf(ui.accent.copy(alpha = 0.35f + 0.3f * lit), Color.Transparent), center = Offset(x, y), radius = 18f * density),
            radius = 18f * density, center = Offset(x, y),
        )
        // The needle stretches with speed: a wider, flatter jewel head and a thicker shaft.
        val st = stretch.coerceIn(0f, 1f)
        drawLine(ui.ink, Offset(x, y - 11f * density), Offset(x, y + 15f * density), (1.5f + lit + 1.5f * st) * density, StrokeCap.Round)
        val hr = (4f + 2f * lit) * density
        drawOval(
            lerp(ui.ink, ui.accent, lit),
            topLeft = Offset(x - hr * (1f + 1.4f * st), y - 11f * density - hr / (1f + 0.6f * st)),
            size = Size(2 * hr * (1f + 1.4f * st), 2 * hr / (1f + 0.6f * st)),
        )
    }
}

/** A labelled settings row: small-caps label on the left, a readout that pops on change, the control under it. */
@Composable
fun SliderRow(label: String, value: Float, onChange: (Float) -> Unit, readout: (Float) -> String = { "${(it * 100).roundToInt()}" }) {
    val ui = LocalUi.current
    val m = LocalMotion.current
    val text = readout(value)
    val pop = remember { Animatable(1f) }
    val first = remember { booleanArrayOf(true) }
    LaunchedEffect(text) {
        if (first[0]) { first[0] = false; return@LaunchedEffect }
        if (m < 0.05f) return@LaunchedEffect
        pop.snapTo(1f + 0.35f * m)
        pop.animateTo(1f, spring(dampingRatio = 0.35f, stiffness = 600f))
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Caps(label, Modifier.weight(1f))
            Caps(
                text,
                Modifier.graphicsLayer {
                    scaleX = pop.value; scaleY = pop.value
                    transformOrigin = TransformOrigin(1f, 0.5f)
                },
                size = 11.sp, color = lerp(ui.ink, ui.accent, ((pop.value - 1f) * 3f).coerceIn(0f, 1f)), tracking = 0.08f,
            )
        }
        InstrumentSlider(value, onChange, label = label)
    }
}

/** Toggle row: label (and optional hint) on the left, jewel switch on the right. */
@Composable
fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit, hint: String? = null) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Caps(label)
            if (hint != null) {
                Spacer(Modifier.height(3.dp))
                Body(hint, size = 12.sp, color = LocalUi.current.inkDim.copy(alpha = 0.8f), maxLines = 2)
            }
        }
        JewelToggle(checked, onChange, label = label)
    }
}

/**
 * Discrete choice as a row of words with a sliding accent needle under the chosen one: the needle overshoots
 * and stretches in flight, leaving a short comet tail; the chosen word lifts.
 */
@Composable
fun Selector(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val ui = LocalUi.current
    val m = LocalMotion.current
    val pos by animateFloatAsState(
        selected.toFloat(), if (m < 0.05f) tween(140) else spring(dampingRatio = 0.5f, stiffness = 300f), label = "selector",
    )
    Box(
        modifier
            .fillMaxWidth()
            .height(46.dp)
            .drawBehind {
                val n = options.size
                val cell = size.width / n
                val y = size.height - 6f * density
                drawLine(ui.glassEdge, Offset(cell * 0.2f, y), Offset(size.width - cell * 0.2f, y), 1f * density)
                for (i in 0 until n) {
                    val cx = cell * (i + 0.5f)
                    drawCircle(ui.inkDim.copy(alpha = 0.5f), 1.6f * density, Offset(cx, y))
                }
                val cx = cell * (pos + 0.5f)
                val lag = (selected - pos)
                val flight = abs(lag).coerceIn(0f, 1f) * m
                drawCircle(
                    Brush.radialGradient(listOf(ui.accent.copy(alpha = 0.45f), Color.Transparent), center = Offset(cx, y), radius = cell * 0.4f),
                    radius = cell * 0.4f, center = Offset(cx, y),
                )
                if (flight > 0.02f) {
                    // Comet tail streaming behind the needle.
                    val tail = -sign(lag) * cell * 0.9f * flight
                    drawLine(
                        Brush.horizontalGradient(
                            listOf(ui.accent.copy(alpha = 0.6f), Color.Transparent),
                            startX = cx, endX = cx + tail,
                        ),
                        Offset(cx, y), Offset(cx + tail, y), 3f * density, StrokeCap.Round,
                    )
                }
                val half = cell * 0.22f * (1f + 0.8f * flight)
                drawLine(ui.accent, Offset(cx - half, y), Offset(cx + half, y), 2.2f * density, StrokeCap.Round)
            },
    ) {
        Row(Modifier.fillMaxWidth().height(40.dp)) {
            options.forEachIndexed { i, text ->
                Pressable(
                    onClick = {
                        if (i != selected) {
                            Fx.detent(true, 0.8f)
                            onSelect(i)
                        }
                    },
                    modifier = Modifier.weight(1f).height(40.dp),
                    label = text,
                    role = Role.RadioButton,
                    fxRadius = 12.dp,
                ) { p ->
                    val near = (1f - abs(pos - i)).coerceIn(0f, 1f)
                    Caps(
                        text,
                        Modifier.graphicsLayer {
                            val s = 1f + 0.08f * near * m
                            scaleX = s; scaleY = s
                            translationY = -2f * density * near * m
                        },
                        size = 11.sp, tracking = 0.16f,
                        color = lerp(lerp(ui.inkDim, ui.ink, near), ui.accent, p),
                    )
                }
            }
        }
    }
}

/** A compact glass chip (preset durations). */
@Composable
fun Chip(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, selected: Boolean = false, burst: BurstKind? = null) {
    val ui = LocalUi.current
    val m = LocalMotion.current
    val sel by animateFloatAsState(
        if (selected) 1f else 0f, if (m < 0.05f) tween(120) else spring(dampingRatio = 0.45f, stiffness = 500f), label = "chip",
    )
    Pressable(onClick, modifier.height(40.dp).widthIn(min = 44.dp), label = text, fxRadius = 20.dp, burst = burst, burstStrength = 0.4f) { p ->
        Box(
            Modifier
                .matchParentSize()
                .graphicsLayer { val s = 1f + 0.05f * sel * m; scaleX = s; scaleY = s }
                .glass(ui, 20.dp, p, selected = selected),
        )
        Caps(
            text, Modifier.padding(horizontal = 8.dp), size = 12.sp, tracking = 0.12f,
            color = lerp(ui.ink, ui.accent, sel.coerceIn(0f, 1f)),
        )
    }
}

/** A thin section heading with a hairline running out to the right (it draws itself in on entrance). */
@Composable
fun SectionHeading(text: String, modifier: Modifier = Modifier) {
    val ui = LocalUi.current
    val m = LocalMotion.current
    val draw = remember { Animatable(if (m < 0.05f) 1f else 0f) }
    LaunchedEffect(Unit) { draw.animateTo(1f, tween((700 * m).toInt().coerceAtLeast(1))) }
    Row(modifier.fillMaxWidth().padding(top = 22.dp, bottom = 6.dp, start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Caps(text, size = 10.sp, color = ui.accent, tracking = 0.3f)
        Spacer(Modifier.width(12.dp))
        Canvas(Modifier.weight(1f).height(1.dp)) {
            val end = size.width * draw.value
            drawLine(
                Brush.horizontalGradient(listOf(ui.glassEdge, Color.Transparent), startX = 0f, endX = size.width),
                Offset(0f, 0f), Offset(end, 0f), 1f * density,
            )
            if (draw.value < 1f) drawCircle(ui.accent, 1.6f * density, Offset(end, 0f))
        }
    }
}
