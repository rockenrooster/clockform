package dev.clockform.clock.ui

import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import dev.clockform.clock.BuildConfig
import dev.clockform.clock.core.BurstKind
import dev.clockform.clock.core.Cue
import dev.clockform.clock.core.Quality
import dev.clockform.clock.core.SettingsStore
import dev.clockform.clock.core.ThemeId
import dev.clockform.clock.core.ThemeSpec
import dev.clockform.clock.render.RenderStats
import dev.clockform.clock.theme.Themes
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private val FPS_CAPS = intArrayOf(0, 60, 30)

/**
 * Settings unfurl from the right edge like a door of dark glass swinging toward you (a 3D hinge on its right
 * edge), its sections cascading in after it; the world recedes behind (SceneBus.veil).
 */
@Composable
fun SettingsPanelHost(open: Boolean, frame: Frame, onClose: () -> Unit, atUpdates: Boolean = false) {
    val m = LocalMotion.current
    val progress by animateFloatAsState(
        if (open) 1f else 0f,
        when {
            !open -> tween(260)
            m < 0.05f -> tween(180)
            else -> spring(dampingRatio = 0.7f, stiffness = 190f)
        },
        label = "settings",
    )
    val present = rememberUpdatedState(open)
    if (progress <= 0.002f && !open) return
    val ui = LocalUi.current
    val panelWidth = min(frame.width, 440.dp)

    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = progress.coerceIn(0f, 1f) }
            .drawBehind { drawRect(ui.scrim.copy(alpha = 0.38f)) }
            .pointerInput(open) { detectTapGestures { if (open) onClose() } },
    ) {
        Box(
            Modifier
                .align(Alignment.CenterEnd)
                .width(panelWidth)
                .fillMaxHeight()
                .graphicsLayer {
                    val inv = 1f - progress
                    translationX = inv * size.width * (0.3f + 0.3f * m)
                    rotationY = inv * -40f * m
                    transformOrigin = TransformOrigin(1f, 0.5f)
                    cameraDistance = 16f * density
                }
                .drawBehind {
                    // A dark glass sheet with a lit leading edge; a bead of light runs down it as it opens.
                    drawRect(Brush.horizontalGradient(listOf(ui.scrim.copy(alpha = 0.55f), ui.scrim.copy(alpha = 0.78f))))
                    drawRect(ui.glass)
                    drawLine(
                        Brush.verticalGradient(listOf(Color.Transparent, ui.accent.copy(alpha = 0.6f), Color.Transparent)),
                        Offset(0f, 0f), Offset(0f, size.height), 1.2f * density,
                    )
                    val pr = progress.coerceIn(0f, 1f)
                    if (pr < 0.995f && m >= 0.05f) {
                        val by = size.height * pr
                        drawCircle(
                            Brush.radialGradient(listOf(ui.accent.copy(alpha = 0.8f), Color.Transparent), center = Offset(0f, by), radius = 40f * density),
                            radius = 40f * density, center = Offset(0f, by),
                        )
                    }
                }
                // Swallow taps inside the sheet so they don't close it.
                .pointerInput(Unit) { detectTapGestures { } },
        ) {
            ProvidePresence(present) { SettingsContent(frame, onClose, interactive = open, atUpdates = atUpdates) }
        }
    }
}

@Composable
private fun SettingsContent(frame: Frame, onClose: () -> Unit, interactive: Boolean, atUpdates: Boolean) {
    val ui = LocalUi.current
    val s by SettingsStore.state.collectAsState()
    val scroll = rememberScrollState()
    // Opened from the update pill: once the sheet has swung in, glide down to Updates (the last section).
    LaunchedEffect(atUpdates) {
        if (!atUpdates) return@LaunchedEffect
        delay(420)
        scroll.animateScrollTo(scroll.maxValue, spring(dampingRatio = 0.9f, stiffness = 120f))
    }
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(top = frame.top + 8.dp, bottom = frame.bottom + 24.dp, end = frame.end + 12.dp, start = 12.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp).cascade(0), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Caps("Settings", size = 12.sp, color = ui.ink, tracking = 0.34f)
                Spacer(Modifier.height(2.dp))
                Caps("ClockForm ${BuildConfig.VERSION_NAME}", size = 9.sp, tracking = 0.2f)
            }
            RoundButton(Glyph.CLOSE, "Close", onClose, size = 44.dp, caption = false, enabled = interactive)
        }

        SectionHeading("World", Modifier.cascade(1))
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Themes.all.forEachIndexed { i, spec ->
                ThemeCard(spec, selected = s.theme == spec.id, Modifier.cascade(2 + i)) {
                    if (s.theme != spec.id) {
                        SettingsStore.update { it.copy(theme = spec.id) }
                        Fx.moment(Cue.THEME_CHANGE, BurstKind.THEME_CHANGE)
                    }
                }
            }
        }

        SectionHeading("Graphics", Modifier.cascade(6))
        Caps("Quality", Modifier.padding(start = 12.dp, top = 4.dp).cascade(7))
        Selector(
            modifier = Modifier.cascade(7),
            options =
            listOf("Low", "Medium", "High", "Ultra"), selected = s.quality.ordinal,
            onSelect = { i -> SettingsStore.update { it.copy(quality = Quality.entries[i]) } },
        )
        Caps("Frame rate", Modifier.padding(start = 12.dp, top = 10.dp).cascade(8))
        Selector(
            listOf("Native", "60", "30"), FPS_CAPS.indexOf(s.fpsCap).coerceAtLeast(0),
            { i -> SettingsStore.update { it.copy(fpsCap = FPS_CAPS[i]) } },
            Modifier.cascade(8),
        )
        Stagger(9) { ToggleRow(
            "Adaptive resolution", s.adaptiveResolution,
            { v -> SettingsStore.update { it.copy(adaptiveResolution = v) } },
            hint = "Lowers render scale to hold a smooth frame rate",
        ) }
        Stagger(10) { SliderRow(
            "Motion", s.motion, { v -> SettingsStore.update { it.copy(motion = v) } },
            readout = { if (it < 0.05f) "Still" else "${(it * 100).roundToInt()}" },
        ) }

        SectionHeading("Sound", Modifier.cascade(11))
        Stagger(12) { SliderRow("Master volume", s.masterVolume, { v -> SettingsStore.update { it.copy(masterVolume = v) } }) }
        Stagger(13) { SliderRow("Interface", s.uiVolume, { v -> SettingsStore.update { it.copy(uiVolume = v) } }) }
        Stagger(14) { ToggleRow("Ambient soundscape", s.ambientOn, { v -> SettingsStore.update { it.copy(ambientOn = v) } }) }
        if (s.ambientOn) {
            Stagger(14) { SliderRow("Ambient volume", s.ambientVolume, { v -> SettingsStore.update { it.copy(ambientVolume = v) } }) }
        }
        Stagger(14) { ToggleRow(
            "Clock tick", s.clockTick, { v -> SettingsStore.update { it.copy(clockTick = v) } },
            hint = "An audible second on the clock face",
        ) }

        SectionHeading("Touch", Modifier.cascade(14))
        Stagger(14) { SliderRow(
            "Haptics", s.haptics, { v -> SettingsStore.update { it.copy(haptics = v) } },
            readout = { if (it < 0.01f) "Off" else "${(it * 100).roundToInt()}" },
        ) }

        SectionHeading("Time", Modifier.cascade(14))
        Caps("Hour format", Modifier.padding(start = 12.dp, top = 4.dp).cascade(14))
        Selector(
            listOf("System", "12 h", "24 h"),
            when (s.use24h) { null -> 0; false -> 1; true -> 2 },
            { i -> SettingsStore.update { it.copy(use24h = when (i) { 1 -> false; 2 -> true; else -> null }) } },
            Modifier.cascade(14),
        )

        UpdatesSection(index = 14)

        Spacer(Modifier.height(26.dp))
        RenderReadout()
    }
}

/** A quiet instrument readout of the engine, polled twice a second while the panel is open. */
@Composable
private fun RenderReadout() {
    val ui = LocalUi.current
    val text by produceState("") {
        while (true) {
            value = "%d fps  ·  %.1f ms  ·  %.2f× scale".format(
                RenderStats.fps.roundToInt(), RenderStats.frameMs, RenderStats.renderScale,
            )
            delay(500)
        }
    }
    Caps(text, Modifier.fillMaxWidth(), size = 9.sp, tracking = 0.18f, color = ui.inkDim.copy(alpha = 0.7f), align = TextAlign.Center)
}

/**
 * A window into a world: its emblem drawn in its own palette, its title in its own type. The card tilts toward
 * the finger with parallax (emblem and text at different depths); the chosen card's border shimmers as it
 * becomes the world, then settles into a steady accent edge.
 */
@Composable
private fun ThemeCard(spec: ThemeSpec, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val own = remember(spec) { staticUi(spec) }
    val m = LocalMotion.current
    val glow by animateFloatAsState(if (selected) 1f else 0f, tween(400), label = "card")
    var tiltTarget by remember { mutableStateOf(Offset.Zero) }
    val tiltX by animateFloatAsState(tiltTarget.x, spring(dampingRatio = 0.5f, stiffness = 260f), label = "tiltX")
    val tiltY by animateFloatAsState(tiltTarget.y, spring(dampingRatio = 0.5f, stiffness = 260f), label = "tiltY")
    val shimmer = remember { Animatable(1f) }
    LaunchedEffect(selected) {
        if (selected && m >= 0.05f) {
            shimmer.snapTo(0f)
            shimmer.animateTo(1f, tween(2400, easing = LinearEasing))
        }
    }
    Box(
        modifier
            .graphicsLayer {
                // Tilt toward the finger: the touched side dips away, like pressing a floating pane.
                rotationY = tiltX * 14f * m
                rotationX = -tiltY * 14f * m
                cameraDistance = 12f * density
            }
            .pointerInput(m) {
                if (m < 0.05f) return@pointerInput
                awaitPointerEventScope {
                    while (true) {
                        val e = awaitPointerEvent(PointerEventPass.Initial)
                        val c = e.changes.firstOrNull() ?: continue
                        tiltTarget = if (c.pressed) {
                            Offset(
                                ((c.position.x / size.width) * 2f - 1f).coerceIn(-1f, 1f),
                                ((c.position.y / size.height) * 2f - 1f).coerceIn(-1f, 1f),
                            )
                        } else Offset.Zero
                    }
                }
            },
    ) {
        Pressable(onClick, Modifier.width(164.dp).height(244.dp), label = spec.title, role = Role.RadioButton, fxRadius = 20.dp) { p ->
            Canvas(Modifier.matchParentSize()) {
                val r = 20f * density
                drawRoundRect(if (own.light) Color(0xFFF3F1EC) else Color(0xFF05060A), cornerRadius = CornerRadius(r, r))
                // The emblem sits deeper than the glass: it slides against the tilt.
                translate(-tiltX * 8f * density * m, -tiltY * 8f * density * m) {
                    drawEmblem(spec.id, own, glow, Size(size.width, size.height * 0.46f))
                }
                drawGlass(own, r, p, selected = selected)
                val sh = shimmer.value
                if (selected && sh < 1f) {
                    // A shimmering border: a comet of light circling the card's edge, fading as it settles.
                    rotate(sh * 720f) {
                        drawRoundRect(
                            Brush.sweepGradient(
                                listOf(Color.Transparent, own.accent, Color.White, own.accent, Color.Transparent, Color.Transparent),
                            ),
                            cornerRadius = CornerRadius(r, r),
                            style = Stroke((2.5f * (1f - sh) + 1f) * density),
                            alpha = (1f - sh * sh),
                        )
                    }
                }
            }
            CompositionLocalProvider(LocalUi provides own) {
                Column(
                    Modifier
                        .matchParentSize()
                        .graphicsLayer {
                            translationX = tiltX * 4f * density * m
                            translationY = tiltY * 4f * density * m
                        }
                        .padding(14.dp),
                    verticalArrangement = Arrangement.Bottom,
                ) {
                    Body(spec.title, size = 15.sp, color = own.ink, maxLines = 2)
                    Spacer(Modifier.height(4.dp))
                    Body(spec.tagline, size = 11.sp, color = own.inkDim, maxLines = 3)
                    Spacer(Modifier.height(8.dp))
                    Box(Modifier.height(12.dp)) {
                        if (selected) Caps("Current world", size = 8.sp, color = own.accent, tracking = 0.28f)
                    }
                }
            }
        }
    }
}

/** Each world's mark, drawn in the top part of its card. */
private fun DrawScope.drawEmblem(id: ThemeId, ui: Ui, glow: Float, area: Size) {
    val c = Offset(area.width / 2f, area.height * 0.55f)
    val R = area.minDimension * 0.36f
    val d = density
    drawCircle(
        Brush.radialGradient(listOf(ui.accent.copy(alpha = 0.28f + 0.22f * glow), Color.Transparent), center = c, radius = R * 1.7f),
        radius = R * 1.7f, center = c,
    )
    when (id) {
        ThemeId.ORRERY -> {
            // Guilloché rings, a ruby jewel, two hands.
            for (k in 1..4) drawCircle(ui.inkDim.copy(alpha = 0.5f), R * k / 4f, c, style = Stroke(0.8f * d))
            for (i in 0 until 60) {
                val a = i * (2 * PI / 60).toFloat()
                val r0 = if (i % 5 == 0) R * 0.86f else R * 0.93f
                drawLine(ui.ink.copy(alpha = 0.7f), Offset(c.x + cos(a) * r0, c.y + sin(a) * r0), Offset(c.x + cos(a) * R, c.y + sin(a) * R), 0.8f * d)
            }
            drawLine(ui.ink, c, Offset(c.x + R * 0.5f, c.y - R * 0.45f), 1.6f * d, StrokeCap.Round)
            drawLine(ui.ink, c, Offset(c.x - R * 0.1f, c.y - R * 0.8f), 1.1f * d, StrokeCap.Round)
            drawCircle(ui.accent, 3.2f * d, c)
        }
        ThemeId.NEBULA -> {
            // An accretion disc seen at an angle around a black core.
            for (k in 0 until 5) {
                val w = R * (1.9f - k * 0.18f)
                val h = w * 0.28f
                drawOval(
                    ui.accent.copy(alpha = 0.18f + k * 0.12f),
                    topLeft = Offset(c.x - w / 2f, c.y - h / 2f), size = Size(w, h), style = Stroke((1f + k * 0.4f) * d),
                )
            }
            drawCircle(Color.Black, R * 0.34f, c)
            drawCircle(ui.ink.copy(alpha = 0.8f), R * 0.36f, c, style = Stroke(1f * d))
            for (i in 0 until 14) {
                val a = i * 2.39996f
                val rr = R * (0.5f + (i % 5) * 0.22f)
                drawCircle(ui.ink.copy(alpha = 0.6f), (0.6f + (i % 3) * 0.4f) * d, Offset(c.x + cos(a) * rr * 1.1f, c.y + sin(a) * rr * 0.9f))
            }
        }
        ThemeId.ABYSS -> {
            // Caustic waves above, rising bubbles.
            for (k in 0 until 5) {
                val path = Path()
                val y0 = c.y - R + k * R * 0.42f
                for (i in 0..40) {
                    val x = c.x - R * 1.3f + i * (R * 2.6f / 40f)
                    val y = y0 + sin(i * 0.5f + k * 1.3f) * R * 0.08f
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, ui.accent.copy(alpha = 0.55f - k * 0.08f), style = Stroke(1f * d))
            }
            for (i in 0 until 6) {
                drawCircle(
                    ui.ink.copy(alpha = 0.7f), (1.5f + i % 3) * d,
                    Offset(c.x + sin(i * 2.1f) * R * 0.7f, c.y + R * 0.9f - i * R * 0.28f), style = Stroke(0.8f * d),
                )
            }
        }
        ThemeId.NEON_RAIN -> {
            // A neon bar behind rain streaks.
            drawRoundRect(
                ui.accent, topLeft = Offset(c.x - R * 0.9f, c.y - R * 0.1f), size = Size(R * 1.8f, R * 0.2f),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(R * 0.1f, R * 0.1f), style = Stroke(1.6f * d),
            )
            for (i in 0 until 22) {
                val x = c.x - R * 1.4f + (i * 37 % 100) / 100f * R * 2.8f
                val y = c.y - R * 1.2f + (i * 53 % 100) / 100f * R * 2.2f
                drawLine(ui.ink.copy(alpha = 0.45f), Offset(x, y), Offset(x - R * 0.04f, y + R * 0.22f), 0.9f * d, StrokeCap.Round)
            }
        }
        ThemeId.PRISM -> {
            // Daylight through a crystal: a white beam enters a prism and fans out as a spectrum.
            val apex = Offset(c.x - R * 0.15f, c.y - R * 0.85f)
            val left = Offset(c.x - R * 0.8f, c.y + R * 0.55f)
            val right = Offset(c.x + R * 0.5f, c.y + R * 0.55f)
            val prism = Path().apply {
                moveTo(apex.x, apex.y); lineTo(right.x, right.y); lineTo(left.x, left.y); close()
            }
            drawPath(prism, Color.White.copy(alpha = 0.55f))
            drawPath(prism, ui.ink.copy(alpha = 0.75f), style = Stroke(1.2f * d))
            val entry = Offset(c.x - R * 0.48f, c.y - R * 0.15f)
            drawLine(ui.ink.copy(alpha = 0.6f), Offset(c.x - R * 1.5f, c.y - R * 0.5f), entry, 1.4f * d, StrokeCap.Round)
            val exit = Offset(c.x + R * 0.18f, c.y - R * 0.12f)
            val spectrum = listOf(
                Color(0xFFE5484D), Color(0xFFF2994A), Color(0xFFF2C94C), Color(0xFF6FCF97), Color(0xFF56CCF2), Color(0xFF7B61FF),
            )
            spectrum.forEachIndexed { i, col ->
                val spread = (i - 2.5f) * 0.11f
                drawLine(
                    col.copy(alpha = 0.85f), exit,
                    Offset(c.x + R * 1.5f, c.y + R * (0.05f + spread * 2.4f)), 2f * d, StrokeCap.Round,
                )
            }
            drawLine(Color.White.copy(alpha = 0.9f), entry, exit, 1.2f * d, StrokeCap.Round)
        }
        ThemeId.FORGE -> {
            // Black iron split by a molten seam, embers rising off it.
            val plate = Path().apply {
                moveTo(c.x - R * 1.3f, c.y + R * 0.1f)
                for (i in 0..24) {
                    val x = c.x - R * 1.3f + i * (R * 2.6f / 24f)
                    lineTo(x, c.y + R * 0.1f + sin(i * 0.9f) * R * 0.05f)
                }
                lineTo(c.x + R * 1.3f, c.y + R * 0.9f); lineTo(c.x - R * 1.3f, c.y + R * 0.9f); close()
            }
            drawPath(plate, Color(0xFF15110F))
            val seam = Path().apply {
                for (i in 0..24) {
                    val x = c.x - R * 1.3f + i * (R * 2.6f / 24f)
                    val y = c.y + R * 0.1f + sin(i * 0.9f) * R * 0.05f
                    if (i == 0) moveTo(x, y) else lineTo(x, y)
                }
            }
            drawPath(seam, ui.accent.copy(alpha = 0.45f), style = Stroke(6f * d, cap = StrokeCap.Round))
            drawPath(seam, Color(0xFFFFD28A), style = Stroke(1.6f * d, cap = StrokeCap.Round))
            for (i in 0 until 16) {
                val x = c.x - R * 1.1f + (i * 41 % 100) / 100f * R * 2.2f
                val y = c.y - (i * 67 % 100) / 100f * R * 1.1f
                val e = 0.6f + (i % 4) * 0.45f
                drawCircle(ui.accent.copy(alpha = 0.35f), e * 2.4f * d, Offset(x, y))
                drawCircle(Color(0xFFFFC27A), e * d, Offset(x, y))
            }
        }
    }
}
