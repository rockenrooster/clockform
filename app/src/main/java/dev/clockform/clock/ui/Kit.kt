package dev.clockform.clock.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.clockform.clock.core.Cue
import dev.clockform.clock.core.Pulse
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

// The controls every page is built from. They know the material's body and answer; what they look like is Material.kt.

/** Runs from 0 to 1 when [on]; springy unless motion is unwanted. */
@Composable
fun flow(on: Boolean, bounce: Float = 0.72f, stiff: Float = 420f): State<Float> {
    val still = LocalUi.current.still
    return animateFloatAsState(if (on) 1f else 0f, if (still) tween(90) else spring(bounce, stiff), label = "flow")
}

/**
 * A touch target. [press] springs to 1 under a finger and stands at a little less than half for a pointer over it or
 * the keyboard's focus. A click sounds, is felt, and is seen by the world behind it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Press(
    onClick: () -> Unit, modifier: Modifier = Modifier, label: String? = null, role: Role = Role.Button, enabled: Boolean = true, cue: Cue? = Cue.TAP, strength: Float = 1f,
    ripple: Float = 0.35f, onLong: (() -> Unit)? = null, moves: Boolean = true, content: @Composable BoxScope.(State<Float>) -> Unit,
) {
    val ui = LocalUi.current
    val src = remember { MutableInteractionSource() }
    val down by src.collectIsPressedAsState(); val over by src.collectIsHoveredAsState(); val focus by src.collectIsFocusedAsState()
    val goal = if (!enabled) 0f else if (down) 1f else if (over || focus) 0.42f else 0f
    // A light touch still has to be seen: quick down, soft and slightly bouncy up.
    val press = animateFloatAsState(goal, if (ui.still) tween(60) else if (goal >= 1f) spring(0.9f, 2600f) else spring(0.38f, 480f), label = "press")
    var at by remember { mutableStateOf(Offset.Zero) }
    Box(
        modifier
            .onGloballyPositioned { at = it.positionInRoot() + Offset(it.size.width / 2f, it.size.height / 2f) }
            .graphicsLayer {
                if (!moves) return@graphicsLayer
                val m = ui.material; val p = press.value
                val s = 1f - (1f - m.shrink) * p
                scaleX = s; scaleY = s
                val d = m.sink * p * density
                translationY = d; if (m.angular) translationX = d
            }
            .combinedClickable(src, null, enabled, label, role, onLongClick = onLong?.let { { Fx.cue(Cue.DETENT_MAJOR); it() } }, hapticFeedbackEnabled = false) {
                if (cue != null) Fx.cue(cue, strength, Fx.panAt(at.x))
                if (ripple > 0f) Fx.pulse(Pulse.TAP, at.x, at.y, ripple)
                onClick()
            }
            .semantics { if (label != null) contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { content(press) }
}

/** The material's body behind a control. */
fun Modifier.body(ui: Ui, press: () -> Float, on: () -> Float, round: Boolean = false): Modifier = drawBehind {
    with(ui.material) { plate(ui, if (round && !angular) size.minDimension / 2f else corner(size.height), press().coerceIn(-0.15f, 1f).coerceAtLeast(0f), on().coerceIn(0f, 1f)) }
}

/** A control with a body: whatever is inside gets its ink colour. */
@Composable
fun Plate(
    onClick: () -> Unit, modifier: Modifier = Modifier, on: Boolean = false, label: String? = null, role: Role = Role.Button, enabled: Boolean = true, cue: Cue? = Cue.TAP, round: Boolean = false,
    onLong: (() -> Unit)? = null, pad: PaddingValues = PaddingValues(horizontal = 16.dp), content: @Composable RowScope.(on: State<Float>, press: State<Float>) -> Unit,
) {
    val ui = LocalUi.current
    val lit = flow(on)
    val fade by animateFloatAsState(if (enabled) 1f else 0.38f, label = "enabled")
    Press(onClick, modifier.graphicsLayer { alpha = fade }.semantics { if (role != Role.Button) selected = on }, label, role, enabled, cue, onLong = onLong) { press ->
        Box(Modifier.matchParentSize().body(ui, { press.value }, { lit.value }, round))
        Row(Modifier.padding(pad), Arrangement.Center, Alignment.CenterVertically) { content(lit, press) }
    }
}

/** Words on a body, with an icon before them if there is one. */
@Composable
fun Button(
    text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: Icon? = null, on: Boolean = false, enabled: Boolean = true, cue: Cue? = Cue.TAP, size: TextUnit = 13.sp, height: Dp = 46.dp,
    role: Role = Role.Button, onLong: (() -> Unit)? = null, iconT: () -> Float = { 0f }, pad: Dp = 18.dp,
) = Plate(onClick, modifier.height(height), on, text, role, enabled, cue, onLong = onLong, pad = PaddingValues(horizontal = pad)) { lit, _ ->
    if (icon != null) { Glyph(icon, size = 18.dp, t = iconT) { it.material.ink(it, lit.value) }; Spacer(Modifier.width(9.dp)) }
    Words(text, Modifier.clearAndSetSemantics { }, size, align = TextAlign.Center, fit = true) { it.material.ink(it, lit.value) }
}

/** An icon on a round body (or a square one, where the world has no round things). */
@Composable
fun RoundButton(
    icon: Icon, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 52.dp, on: Boolean = false, enabled: Boolean = true, cue: Cue? = Cue.TAP, iconSize: Dp = size * 0.44f,
    onLong: (() -> Unit)? = null, t: () -> Float = { 0f },
) = Plate(onClick, modifier.size(size), on, label, enabled = enabled, cue = cue, round = true, onLong = onLong, pad = PaddingValues(0.dp)) { lit, _ -> Glyph(icon, size = iconSize, t = t) { it.material.ink(it, lit.value) } }

/** An icon with nothing around it but light from the world's ink; at least 48 dp to touch. */
@Composable
fun BareButton(icon: Icon, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 24.dp, cue: Cue? = Cue.TAP, t: () -> Float = { 0f }, color: (Ui) -> Color = { it.ink }) {
    val ui = LocalUi.current
    Press(onClick, modifier.size(48.dp), label, cue = cue) { press ->
        Box(Modifier.matchParentSize().drawBehind { val p = press.value.coerceIn(0f, 1f); if (p > 0.01f) drawCircle(ui.accent.copy(alpha = 0.34f * p), this.size.minDimension * (0.34f + 0.14f * p)) })
        Glyph(icon, size = size, t = t, color = color)
    }
}

/** On or off. */
@Composable
fun Toggle(on: Boolean, onChange: (Boolean) -> Unit, label: String, modifier: Modifier = Modifier) {
    val ui = LocalUi.current
    val x = flow(on, 0.55f, 380f)
    Press({ onChange(!on); Fx.cue(if (!on) Cue.TOGGLE_ON else Cue.TOGGLE_OFF) }, modifier.size(62.dp, 48.dp).semantics { toggleableState = if (on) ToggleableState.On else ToggleableState.Off }, label, Role.Switch, cue = null, moves = false) { press ->
        Box(Modifier.size(54.dp, 28.dp).drawBehind {
            with(ui.material) {
                val r = size.height / 2f; val v = x.value; val p = press.value.coerceIn(0f, 1f)
                groove(ui, r, if (v < 0.02f) 0f else v.coerceIn(0f, 1f))
                // The knob stretches while it travels.
                knob(ui, Offset(r + (size.width - 2 * r) * v, r), r * (0.94f + 0.12f * p), p, v.coerceIn(0f, 1f))
            }
        })
    }
}

/** A value between 0 and 1. [notches] = clicks along the way. */
@Composable
fun Slide(value: Float, onChange: (Float) -> Unit, label: String, modifier: Modifier = Modifier, notches: Int = 10, onDone: () -> Unit = {}) {
    val ui = LocalUi.current
    val change by rememberUpdatedState(onChange); val done by rememberUpdatedState(onDone)
    val shown = remember { Animatable(value) }
    var held by remember { mutableStateOf(false) }
    val press = flow(held, 0.6f, 700f)
    var notch by remember { mutableIntStateOf((value * notches).roundToInt()) }
    LaunchedEffect(value) { if (held) shown.snapTo(value) else shown.animateTo(value, spring(0.8f, 500f)) }
    Box(
        modifier.height(48.dp).fillMaxWidth()
            .semantics { contentDescription = label; progressBarRangeInfo = ProgressBarRangeInfo(value, 0f..1f, notches - 1); setProgress { change(it.coerceIn(0f, 1f)); done(); true } }
            .pointerInput(Unit) {
                val r = 14.dp.toPx()
                fun at(x: Float) = ((x - r) / (size.width - 2 * r)).coerceIn(0f, 1f)
                awaitEachGesture {
                    val d = awaitFirstDown()
                    fun go(x: Float) { val v = at(x); change(v); val k = (v * notches).roundToInt(); if (k != notch) { notch = k; Fx.detent(k == 0 || k == notches, 0.4f + 0.5f * v) } }
                    var over = 0f
                    val s = awaitHorizontalTouchSlopOrCancellation(d.id) { c, o -> over = o; c.consume() }
                    if (s != null) { held = true; go(s.position.x); horizontalDrag(s.id) { it.consume(); go(it.position.x) }; held = false; done() }
                    else if (currentEvent.changes.all { !it.pressed && !it.isConsumed && (it.position - d.position).getDistance() < viewConfiguration.touchSlop }) { go(d.position.x); done() }
                }
            }
            .drawBehind {
                val r = 14.dp.toPx(); val h = 9.dp.toPx(); val v = shown.value.coerceIn(0f, 1f); val x = r + (size.width - 2 * r) * v
                inset(r, (size.height - h) / 2f) { with(ui.material) { groove(ui, h / 2f, v) } }
                with(ui.material) { knob(ui, Offset(x, size.height / 2f), r * (0.9f + 0.16f * press.value), press.value.coerceIn(0f, 1f), if (v > 0.004f) 1f else 0f) }
            },
    )
}

/** One of a few: a plate slides under the chosen words. */
@Composable
fun Pick(options: List<String>, chosen: Int, onPick: (Int) -> Unit, modifier: Modifier = Modifier, height: Dp = 44.dp, size: TextUnit = 12.sp) {
    val ui = LocalUi.current
    val x = animateFloatAsState(chosen.toFloat(), if (ui.still) tween(90) else spring(0.68f, 460f), label = "pick")
    Box(modifier.height(height).fillMaxWidth()) {
        Box(Modifier.matchParentSize().drawBehind {
            with(ui.material) {
                val all = this@drawBehind.size
                bed(ui, corner(all.height))
                if (chosen >= 0) {
                    val w = all.width / options.size; val g = 3.dp.toPx(); val v = x.value
                    val stretch = abs(v - v.roundToInt()) * w * 0.18f
                    inset(w * v + g - stretch, g, all.width - w * (v + 1) + g - stretch, g) { plate(ui, corner(this.size.height), 0f, 1f) }
                }
            }
        })
        Row(Modifier.matchParentSize()) {
            options.forEachIndexed { i, o ->
                Press({ if (i != chosen) { onPick(i) } }, Modifier.weight(1f).height(height).semantics { selected = i == chosen }, o, Role.RadioButton, cue = Cue.DETENT_MAJOR, ripple = 0.2f) {
                    Words(o, Modifier.padding(horizontal = 4.dp).clearAndSetSemantics { }, size, align = TextAlign.Center, fit = true, tracking = 0.6f) { u -> val n = (1f - abs(x.value - i)).coerceIn(0f, 1f); u.material.ink(u, n).let { c -> if (n < 0.5f) lerp(u.dim.copy(alpha = 0.9f), c, n) else c } }
                }
            }
        }
    }
}

/** Fewer, a number, more. Holding a side repeats. */
@Composable
fun Step(text: String, onStep: (Int) -> Unit, label: String, modifier: Modifier = Modifier, width: Dp = 96.dp) = Row(modifier.semantics { contentDescription = label; stateDescription = text }, verticalAlignment = Alignment.CenterVertically) {
    RoundButton(Icon.MINUS, "$label −", { onStep(-1) }, size = 42.dp, cue = Cue.DETENT)
    Box(Modifier.width(width), Alignment.Center) { Words(text, size = 15.sp, align = TextAlign.Center, fit = true) }
    RoundButton(Icon.PLUS, "$label +", { onStep(1) }, size = 42.dp, cue = Cue.DETENT)
}

/** One line of text in a recess. */
@Composable
fun Field(text: String, onText: (String) -> Unit, hint: String, modifier: Modifier = Modifier, icon: Icon? = null, max: Int = 40, onDone: () -> Unit = {}) {
    val ui = LocalUi.current
    val focus = LocalFocusManager.current
    Row(modifier.height(50.dp).fillMaxWidth().drawBehind { with(ui.material) { bed(ui, corner(size.height)) } }.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { Glyph(icon, size = 18.dp) { it.dim }; Spacer(Modifier.width(12.dp)) }
        Box(Modifier.weight(1f), Alignment.CenterStart) {
            if (text.isEmpty()) Words(hint, Modifier.clearAndSetSemantics { }, 15.sp, caps = false, plain = true) { it.dim }
            BasicTextField(
                text, { if (it.length <= max) onText(it.replace("\n", "")) }, Modifier.fillMaxWidth().semantics { contentDescription = hint }, singleLine = true,
                textStyle = TextStyle(color = ui.ink, fontSize = 16.sp), cursorBrush = SolidColor(ui.accent),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done), keyboardActions = KeyboardActions { focus.clearFocus(); onDone() },
            )
        }
    }
}

/** A heading in a sheet. */
@Composable
fun Heading(text: String, modifier: Modifier = Modifier, icon: Icon? = null) = Row(modifier.fillMaxWidth().padding(top = 26.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    val ui = LocalUi.current
    if (icon != null) { Glyph(icon, size = 17.dp) { it.accent }; Spacer(Modifier.width(10.dp)) }
    Words(text, size = 12.sp, tracking = 1.5f) { it.accent }
    Spacer(Modifier.width(14.dp))
    Box(Modifier.weight(1f).height(1.dp).drawBehind { drawRect(ui.edge) })
}

/** What a setting is, what it does, and the control for it. */
@Composable
fun Item(title: String, hint: String? = null, modifier: Modifier = Modifier, icon: Icon? = null, onClick: (() -> Unit)? = null, control: @Composable (() -> Unit)? = null) {
    val body: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 56.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) { Glyph(icon, size = 20.dp) { it.dim.copy(alpha = 1f) }; Spacer(Modifier.width(14.dp)) }
            Column(Modifier.weight(1f)) {
                Words(title, size = 16.sp, caps = false, lines = 3)
                if (hint != null) Words(hint, Modifier.padding(top = 2.dp), 13.sp, caps = false, lines = 3, plain = true) { it.dim.copy(alpha = 1f) }
            }
            if (control != null) { Spacer(Modifier.width(12.dp)); control() }
        }
    }
    if (onClick != null) Press(onClick, modifier.fillMaxWidth(), title, moves = false) { p -> val ui = LocalUi.current; Box(Modifier.drawBehind { val v = p.value.coerceIn(0f, 1f); if (v > 0.01f) drawRect(ui.accent.copy(alpha = 0.16f * v), Offset(-12.dp.toPx(), 0f), Size(size.width + 24.dp.toPx(), size.height)) }) { body() } } else Box(modifier) { body() }
}

/**
 * Things arrive one after another: rises and fades in when first shown, [order]th in line. In a list that scrolls,
 * [since] is when the list appeared (uptimeMillis): what scrolls in later is simply there.
 */
@Composable
fun Modifier.arrive(order: Int, from: Dp = 26.dp, key: Any? = Unit, since: Long = 0L): Modifier {
    val ui = LocalUi.current
    val a = remember(key) { Animatable(if (since > 0L && android.os.SystemClock.uptimeMillis() - since > 500L) 1f else 0f) }
    LaunchedEffect(key) {
        if (a.value == 1f) return@LaunchedEffect
        if (ui.still) a.animateTo(1f, tween(120)) else { kotlinx.coroutines.delay(minOf(order, 12) * 38L); a.animateTo(1f, spring(0.62f, 260f)) }
    }
    val d = with(LocalDensity.current) { from.toPx() }
    return graphicsLayer { val v = a.value; alpha = v.coerceIn(0f, 1f); if (!ui.still) { translationY = (1f - v) * d; val s = 0.94f + 0.06f * v; scaleX = s; scaleY = s } }
}
