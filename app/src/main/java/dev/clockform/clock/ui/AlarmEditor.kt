package dev.clockform.clock.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.clockform.clock.alarm.AlarmRepository
import dev.clockform.clock.audio.Sound
import dev.clockform.clock.core.Alarm
import dev.clockform.clock.core.AlarmTone
import dev.clockform.clock.core.BurstKind
import dev.clockform.clock.core.Cue
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sign

private val RAMPS = intArrayOf(10, 30, 60, 120, 300)
private val RAMP_LABELS = listOf("10 s", "30 s", "1 min", "2 min", "5 min")
private val HOURS_24 = (0 until 24).map { "%02d".format(it) }
private val HOURS_12 = (0 until 12).map { if (it == 0) "12" else "$it" }
private val MINUTES = (0 until 60).map { "%02d".format(it) }
private val MERIDIEM = listOf("AM", "PM")

/** Keeps the editor composed through its exit animation, then lets it go. */
@Composable
fun AlarmEditorHost(alarm: Alarm?, frame: Frame, is24h: Boolean, onClose: () -> Unit, onSaved: (isNew: Boolean) -> Unit) {
    val m = LocalMotion.current
    val progress by animateFloatAsState(
        if (alarm != null) 1f else 0f,
        when {
            alarm == null -> tween(240)
            m < 0.05f -> tween(180)
            else -> spring(dampingRatio = 0.7f, stiffness = 210f)
        },
        label = "editor",
    )
    val retained = remember { arrayOfNulls<Alarm>(1) }
    if (alarm != null) retained[0] = alarm
    val shown = retained[0] ?: return
    if (alarm == null && progress <= 0.002f) {
        retained[0] = null
        return
    }
    AlarmEditor(shown, progress, frame, is24h, interactive = alarm != null, onClose, onSaved)
}

@Composable
private fun AlarmEditor(
    initial: Alarm,
    progress: Float,
    frame: Frame,
    is24h: Boolean,
    interactive: Boolean,
    onClose: () -> Unit,
    onSaved: (Boolean) -> Unit,
) {
    val ui = LocalUi.current
    val m = LocalMotion.current
    val present = rememberUpdatedState(interactive)
    var draft by remember(initial) { mutableStateOf(initial) }
    var previewing by remember(initial) { mutableStateOf<AlarmTone?>(null) }
    var confirmDelete by remember(initial) { mutableStateOf(false) }
    val now by rememberMinuteTick()
    val focus = LocalFocusManager.current
    val isNew = initial.id == 0

    DisposableEffect(initial) { onDispose { Sound.stopPreview() } }
    LaunchedEffect(previewing) {
        if (previewing != null) {
            delay(12_000)
            Sound.stopPreview()
            previewing = null
        }
    }

    fun save() {
        if (!interactive) return
        Sound.stopPreview()
        focus.clearFocus()
        AlarmRepository.upsert(draft.copy(enabled = true, snoozeUntil = 0L))
        Fx.cue(Cue.ALARM_SET) // the Save button itself bursts into the scene at its position
        onSaved(isNew)
    }

    fun delete() {
        if (!interactive) return
        if (!confirmDelete) {
            confirmDelete = true
            Fx.cue(Cue.TAP, 0.6f)
            return
        }
        Sound.stopPreview()
        AlarmRepository.delete(initial.id)
        Fx.cue(Cue.ALARM_DELETE)
        onSaved(false)
    }

    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = progress.coerceIn(0f, 1f) }
            .drawBehind { drawRect(ui.scrim.copy(alpha = 0.72f)) }
            // Swallow touches so nothing underneath reacts while the editor is up.
            .pointerInput(Unit) { detectTapGestures { } },
        // Portrait: a centred sheet. Landscape: the right-hand column, the dimmed world still visible on the left.
        contentAlignment = if (frame.landscape) Alignment.TopEnd else Alignment.TopCenter,
    ) { ProvidePresence(present) {
        Column(
            Modifier
                .widthIn(max = if (frame.landscape) (frame.column + frame.end).coerceAtLeast(380.dp) else 540.dp)
                .fillMaxWidth()
                .fillMaxHeight()
                .graphicsLayer {
                    // Unfurls from its top edge like a card tipping up toward you.
                    val inv = 1f - progress
                    translationY = inv * 96.dp.toPx()
                    rotationX = inv * 32f * m
                    val sc = 1f - inv * 0.08f * m
                    scaleX = sc; scaleY = sc
                    transformOrigin = TransformOrigin(0.5f, 0f)
                    cameraDistance = 16f * density
                }
                .imePadding()
                .padding(top = frame.top + 8.dp, start = frame.areaStart + 18.dp, end = frame.end + 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Header (fixed).
            Row(Modifier.fillMaxWidth().cascade(0), verticalAlignment = Alignment.CenterVertically) {
                RoundButton(Glyph.BACK, "Close", onClose, size = 44.dp, caption = false, enabled = interactive)
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Caps(if (isNew) "New alarm" else "Edit alarm", size = 11.sp, color = ui.ink, tracking = 0.3f)
                    Spacer(Modifier.height(3.dp))
                    val at = AlarmRepository.nextTrigger(draft.copy(enabled = true, snoozeUntil = 0L), now)
                    Caps("Rings " + Format.until(at - now), size = 10.sp, color = ui.accent, tracking = 0.2f)
                }
                Spacer(Modifier.size(44.dp))
            }

            // Everything between the header and the actions scrolls.
            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(Modifier.height(14.dp))

                // The drums, on a dark plate so nothing in the scene reads through them.
                Row(
                    Modifier
                        .cascade(1)
                        .drawBehind {
                            val r = 28.dp.toPx()
                            drawRoundRect(ui.scrim.copy(alpha = 0.6f), cornerRadius = CornerRadius(r, r))
                            drawGlass(ui, r, 0f)
                        }
                        .padding(horizontal = 14.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    if (is24h) {
                        Drum(
                            HOURS_24, draft.hour, { h -> draft = draft.copy(hour = h) },
                            majorEvery = 6, description = "Hour",
                        )
                    } else {
                        Drum(
                            HOURS_12, draft.hour % 12,
                            { h -> draft = draft.copy(hour = (draft.hour / 12) * 12 + h) },
                            majorEvery = 3, description = "Hour",
                        )
                    }
                    Numerals(":", 40.sp, Modifier.padding(horizontal = 2.dp).padding(bottom = 6.dp), color = ui.inkDim)
                    Drum(
                        MINUTES, draft.minute, { m -> draft = draft.copy(minute = m) },
                        majorEvery = 5, description = "Minute",
                    )
                    if (!is24h) {
                        Spacer(Modifier.width(8.dp))
                        Drum(
                            MERIDIEM, draft.hour / 12,
                            { pm -> draft = draft.copy(hour = draft.hour % 12 + pm * 12) },
                            wrap = false, textSize = 18.sp, width = 60.dp, majorEvery = 1, description = "AM or PM",
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))

                // Days.
                SectionHeading("Repeat · " + Format.days(draft.days), Modifier.cascade(2))
                Row(Modifier.fillMaxWidth().cascade(3).padding(horizontal = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Format.dayLetters.forEachIndexed { i, letter ->
                        val on = draft.days and (1 shl i) != 0
                        DayToggle(letter, Format.dayNames[i], on) {
                            draft = draft.copy(days = draft.days xor (1 shl i))
                            Fx.cue(if (!on) Cue.TOGGLE_ON else Cue.TOGGLE_OFF, 0.6f)
                        }
                    }
                }

                // Label.
                SectionHeading("Label", Modifier.cascade(4))
                Box(
                    Modifier
                        .cascade(5)
                        .fillMaxWidth()
                        .height(52.dp)
                        .glass(ui, 16.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    BasicTextField(
                        value = draft.label,
                        onValueChange = { draft = draft.copy(label = it.take(40)) },
                        singleLine = true,
                        textStyle = ui.text(16.sp),
                        cursorBrush = SolidColor(ui.accent),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp),
                        decorationBox = { inner ->
                            Box(contentAlignment = Alignment.CenterStart) {
                                if (draft.label.isEmpty()) Body("Wake up, gently", size = 16.sp, color = ui.inkDim.copy(alpha = 0.6f))
                                inner()
                            }
                        },
                    )
                }

                // Tone.
                SectionHeading("Tone", Modifier.cascade(6))
                Row(
                    Modifier.cascade(7).fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    AlarmTone.entries.forEach { tone ->
                        ToneTile(tone, selected = draft.tone == tone, playing = previewing == tone) {
                            if (previewing == tone) {
                                Sound.stopPreview()
                                previewing = null
                            } else {
                                draft = draft.copy(tone = tone)
                                Sound.previewTone(tone)
                                previewing = tone
                            }
                        }
                    }
                }

                // Wake-up ramp.
                SectionHeading("Rise to full volume", Modifier.cascade(8))
                val rampIndex = RAMPS.indices.minBy { abs(RAMPS[it] - draft.rampSeconds) }
                Selector(RAMP_LABELS, rampIndex, { draft = draft.copy(rampSeconds = RAMPS[it]) }, Modifier.cascade(9))

                Spacer(Modifier.height(6.dp))
                Stagger(10) { ToggleRow("Vibrate", draft.vibrate, { draft = draft.copy(vibrate = it) }) }
            }

            // Actions, pinned above the navigation bar.
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp, bottom = frame.bottom + 14.dp).cascade(11),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (!isNew) {
                    GlassButton(
                        if (confirmDelete) "Delete?" else "Delete", ::delete,
                        Modifier.weight(1f), glyph = Glyph.TRASH, enabled = interactive, height = 52.dp,
                        burst = if (confirmDelete) BurstKind.RESET else null,
                    )
                }
                GlassButton(
                    "Save", ::save, Modifier.weight(1.4f), glyph = Glyph.CHECK, emphasis = true,
                    enabled = interactive, height = 52.dp, burst = BurstKind.ALARM_SET,
                )
            }
        }
    } }
}

@Composable
private fun DayToggle(letter: String, name: String, on: Boolean, onClick: () -> Unit) {
    val ui = LocalUi.current
    val t by animateFloatAsState(if (on) 1f else 0f, spring(dampingRatio = 0.6f, stiffness = 500f), label = "day")
    Pressable(onClick, Modifier.size(42.dp), label = name, role = Role.Checkbox) { p ->
        Canvas(Modifier.size(40.dp)) {
            val r = size.minDimension / 2f - 1.5f * density
            drawCircle(lerp(ui.glass, ui.accent.copy(alpha = 0.3f), t), r * (1f - 0.06f * p))
            drawCircle(lerp(lerp(ui.glassEdge, ui.accent, t), ui.ink, p * 0.5f), r * (1f - 0.06f * p), style = Stroke(1.2f * density))
        }
        Caps(letter, size = 12.sp, tracking = 0f, color = lerp(ui.inkDim, ui.ink, t))
    }
}

/** A tone as a tile with its own procedural waveform; it animates while the tone previews. */
@Composable
private fun ToneTile(tone: AlarmTone, selected: Boolean, playing: Boolean, onClick: () -> Unit) {
    val ui = LocalUi.current
    Pressable(onClick, Modifier.width(128.dp).height(92.dp), label = tone.title, fxRadius = 18.dp) { p ->
        Box(Modifier.matchParentSize().glass(ui, 18.dp, p, selected = selected))
        Column(Modifier.fillMaxSize().padding(12.dp)) {
            ToneWave(tone, playing, if (selected) ui.accent else ui.inkDim, Modifier.fillMaxWidth().weight(1f))
            Spacer(Modifier.height(8.dp))
            Caps(tone.title, size = 9.sp, tracking = 0.14f, color = if (selected) ui.ink else ui.inkDim)
        }
    }
}

@Composable
private fun ToneWave(tone: AlarmTone, playing: Boolean, color: Color, modifier: Modifier) {
    val phase = if (playing) {
        val tr = rememberInfiniteTransition(label = "wave")
        tr.animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart), label = "phase").value
    } else 0f
    Canvas(modifier) {
        val n = 72
        val mid = size.height / 2f
        val amp = size.height * 0.46f
        val path = Path()
        for (i in 0..n) {
            val x = i / n.toFloat()
            val y = waveSample(tone, x, phase)
            val px = x * size.width
            val py = mid - y * amp
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        if (playing) {
            drawPath(path, Brush.horizontalGradient(listOf(color.copy(alpha = 0.2f), color, color.copy(alpha = 0.2f))), style = Stroke(5f * density, cap = StrokeCap.Round))
        }
        drawPath(path, color, style = Stroke(1.4f * density, cap = StrokeCap.Round))
        drawLine(color.copy(alpha = 0.25f), Offset(0f, mid), Offset(size.width, mid), 0.8f * density)
    }
}

private fun waveSample(tone: AlarmTone, x: Float, phase: Float): Float {
    val tau = (2 * PI).toFloat()
    return when (tone) {
        // A swell from silence: the sun clearing the horizon.
        AlarmTone.DAWN -> (x * x) * sin(tau * 5f * x - phase)
        // Struck bells decaying, three of them.
        AlarmTone.CELESTA -> sin(tau * 16f * x - phase * 2f) * exp(-((x * 3f) % 1f) * 4.5f)
        // Long slow waves with a shimmer riding them.
        AlarmTone.TIDE -> 0.7f * sin(tau * 1.5f * x - phase) * (0.65f + 0.35f * sin(tau * 9f * x))
        // Pulsing square synth.
        AlarmTone.NEON -> 0.75f * sign(sin(tau * 4f * x - phase)) * (0.55f + 0.45f * sin(tau * x))
        // An escapement: tick, tock.
        // Pure crystal partials beating slowly against each other.
        AlarmTone.GLASS -> 0.65f * sin(tau * 22f * x - phase * 2f) * (0.45f + 0.55f * kotlin.math.cos(tau * 2f * x - phase * 0.5f))
        // A slow swell from coals, crackling as it rises.
        AlarmTone.EMBER -> x * (0.7f * sin(tau * 2.5f * x - phase) + 0.3f * sin(tau * 41f * x + phase * 3f) * sign(sin(tau * 7f * x)))
        AlarmTone.HOROLOGY -> {
            val beat = ((x * 6f + phase / tau) % 1f)
            exp(-beat * 9f) * sin(tau * 28f * x) * (if (((x * 6f + phase / tau).toInt()) % 2 == 0) 1f else 0.6f)
        }
    }
}
