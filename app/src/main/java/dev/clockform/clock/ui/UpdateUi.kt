package dev.clockform.clock.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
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
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import dev.clockform.clock.BuildConfig
import dev.clockform.clock.R
import dev.clockform.clock.core.BurstKind
import dev.clockform.clock.core.Cue
import dev.clockform.clock.update.Installer
import dev.clockform.clock.update.Release
import dev.clockform.clock.update.UpdateState
import dev.clockform.clock.update.Updater
import dev.clockform.clock.update.Updates
import dev.clockform.clock.update.release
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

// The in-app updater's face (the flow is update/Updates.kt): a glowing pill by the settings bezel when a newer build
// is out, and an "Updates" section in Settings with the build, "Check now" and the update card (download progress
// on a precision scale, then Android's own install dialog). Everything in the theme's palette and type.

/** The activity behind a Compose context (some hosts wrap it). The installer and settings pages need it. */
internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * Always composed by the stage: the launch check on each resume (rate-limited), the install as soon as a requested
 * download is verified, and the return from Android's "Install unknown apps" page. Reads no state in composition.
 */
@Composable
fun UpdateDriver() {
    if (!Updates.enabled) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        val updater = Updates.updater(context)
        combine(updater.state, Updates.installRequested) { s, requested -> s is UpdateState.Ready && requested }
            .distinctUntilChanged()
            .collect { go ->
                if (go) {
                    Fx.cue(Cue.TOGGLE_ON, 0.6f)
                    Fx.burst(BurstKind.MILESTONE, strength = 0.5f)
                    context.findActivity()?.let { Updates.install(it) }
                }
            }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        Updates.onResume(context)
        context.findActivity()?.let { a -> scope.launch { Updates.onReturn(a) } }
    }
}

/** The idle swell of light (0..1) the update affordances breathe with; null when motion is off. */
@Composable
private fun rememberBreath(periodMs: Int = 2200): State<Float>? {
    if (LocalMotion.current < 0.05f) return null
    val tr = rememberInfiniteTransition(label = "updateBreath")
    return tr.animateFloat(0f, 1f, infiniteRepeatable(tween(periodMs, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "breath")
}

/** A small jewel of accent light with a breathing halo. */
private fun DrawScope.jewel(ui: Ui, b: Float) {
    val c = Offset(size.width / 2f, size.height / 2f)
    val halo = size.minDimension / 2f
    drawCircle(
        Brush.radialGradient(listOf(ui.accent.copy(alpha = 0.35f + 0.35f * b), Color.Transparent), center = c, radius = halo),
        radius = halo, center = c,
    )
    drawCircle(ui.accent, (2.4f + 0.6f * b) * density, c)
    drawCircle(Color.White.copy(alpha = 0.85f), 0.9f * density, c)
}

/**
 * The prompt by the settings bezel: a capsule of glass that grows out of the bezel when a newer build is found,
 * breathing, with a glint running along its lit edge every few seconds; it fills with light while the update
 * downloads. Tap: Settings, scrolled to Updates. Nothing when there is no update (or in local builds).
 */
@Composable
fun UpdatePill(onOpen: () -> Unit, modifier: Modifier = Modifier) {
    if (!Updates.enabled) return
    val context = LocalContext.current
    val updater = remember { Updates.updater(context) }
    val state by updater.state.collectAsState()
    val ui = LocalUi.current
    val m = LocalMotion.current
    val release = state.release
    val show = release != null
    val v by animateFloatAsState(
        if (show) 1f else 0f,
        when {
            !show -> tween(220)
            m < 0.05f -> tween(200)
            else -> spring(dampingRatio = 0.55f, stiffness = 220f)
        },
        label = "updatePill",
    )
    // The release it last showed, so the pill can still draw while it leaves.
    val last = remember { arrayOfNulls<Release>(1) }
    if (release != null) last[0] = release
    val r = last[0]
    if (r == null || (!show && v <= 0.002f)) return

    val text = when (val s = state) {
        is UpdateState.Downloading -> stringResource(R.string.update_pill_downloading, (s.fraction * 100).roundToInt())
        is UpdateState.Ready -> stringResource(R.string.update_pill_ready)
        is UpdateState.Failed -> stringResource(R.string.update_pill_failed)
        else -> stringResource(R.string.update_pill, r.build)
    }
    val target = when (val s = state) {
        is UpdateState.Downloading -> s.fraction
        is UpdateState.Ready -> 1f
        else -> 0f
    }
    val fill by animateFloatAsState(target, tween(260), label = "pillFill")
    val breath = rememberBreath()
    val glint = if (m >= 0.05f) {
        rememberInfiniteTransition(label = "pillGlint")
            .animateFloat(0f, 1f, infiniteRepeatable(tween(3600, easing = LinearEasing)), label = "glint")
    } else null

    Pressable(
        onOpen,
        modifier
            .graphicsLayer {
                // Grows out of the bezel to its right.
                val e = v
                alpha = e.coerceIn(0f, 1f)
                val s = 0.7f + 0.3f * e
                scaleX = s; scaleY = s
                translationX = (1f - e) * 28.dp.toPx() * m
                transformOrigin = TransformOrigin(1f, 0.5f)
            }
            .height(34.dp),
        enabled = show,
        label = text,
        fxRadius = 17.dp,
        burst = BurstKind.TAP,
        burstStrength = 0.4f,
    ) { p ->
        Box(
            Modifier
                .matchParentSize()
                .drawBehind {
                    val w = size.width
                    val h = size.height
                    val rad = h / 2f
                    val cr = CornerRadius(rad, rad)
                    val b = breath?.value ?: 0.5f
                    if (breath != null) {
                        val e = (2f + 5f * b) * density
                        drawRoundRect(
                            ui.accent.copy(alpha = 0.10f + 0.24f * b), topLeft = Offset(-e, -e),
                            size = Size(w + 2 * e, h + 2 * e), cornerRadius = CornerRadius(rad + e, rad + e),
                            style = Stroke((1f + 1.6f * b) * density),
                        )
                    }
                    drawRoundRect(ui.scrim.copy(alpha = 0.34f), cornerRadius = cr)
                    drawGlass(ui, rad, p, selected = true, fillBoost = 0.06f)
                    if (fill > 0.001f) {
                        // The capsule fills with light as the download arrives; a bright meniscus leads it.
                        val shape = Path().apply { addRoundRect(RoundRect(0f, 0f, w, h, cr)) }
                        clipPath(shape) {
                            val x = w * fill
                            drawRect(ui.accent.copy(alpha = 0.30f), size = Size(x, h))
                            drawLine(ui.accent, Offset(x, 0f), Offset(x, h), 1.4f * density)
                        }
                    }
                    val g = glint?.value
                    if (g != null && g < 0.45f) {
                        // A glint running along the lit edge.
                        val x = -w * 0.3f + w * 1.6f * (g / 0.45f)
                        val k = h * 1.6f
                        val sw = 1.6f * density
                        drawRoundRect(
                            Brush.linearGradient(
                                listOf(Color.Transparent, ui.accent, Color.White.copy(alpha = 0.9f), ui.accent, Color.Transparent),
                                start = Offset(x - k, 0f), end = Offset(x + k, h),
                            ),
                            topLeft = Offset(sw / 2f, sw / 2f), size = Size(w - sw, h - sw),
                            cornerRadius = CornerRadius(rad - sw / 2f, rad - sw / 2f), style = Stroke(sw),
                        )
                    }
                },
        )
        Row(Modifier.padding(start = 10.dp, end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(12.dp)) { jewel(ui, breath?.value ?: 0.6f) }
            Spacer(Modifier.width(7.dp))
            Caps(text, size = 10.sp, color = ui.ink, tracking = 0.2f)
        }
    }
}

/**
 * The Settings section: this build, "Check on launch", "Check now" and, when a newer build is out, the update card.
 * [index] is the section's place in the panel's entrance cascade.
 */
@Composable
fun UpdatesSection(index: Int) {
    val ui = LocalUi.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    SectionHeading(stringResource(R.string.update_section), Modifier.cascade(index))
    val build = when {
        !Updates.enabled -> stringResource(R.string.update_local_build)
        BuildConfig.COMMIT.isNotEmpty() -> stringResource(R.string.update_build_commit, BuildConfig.BUILD_NUMBER, BuildConfig.COMMIT)
        else -> stringResource(R.string.update_build, BuildConfig.BUILD_NUMBER)
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 36.dp).padding(horizontal = 12.dp).cascade(index),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Caps(stringResource(R.string.update_this_build), Modifier.weight(1f))
        Caps(build, size = 11.sp, color = ui.ink, tracking = 0.1f)
    }
    if (!Updates.enabled) {
        Body(
            stringResource(R.string.update_local_hint), Modifier.padding(horizontal = 12.dp, vertical = 4.dp).cascade(index),
            size = 12.sp, color = ui.inkDim.copy(alpha = 0.8f), maxLines = 3,
        )
        return
    }

    val updater = remember { Updates.updater(context) }
    val state by updater.state.collectAsState()
    val auto by Updates.checkOnLaunch.collectAsState()
    Stagger(index) {
        ToggleRow(
            stringResource(R.string.update_check_on_launch), auto, { on -> Updates.setCheckOnLaunch(context, on) },
            hint = stringResource(R.string.update_check_on_launch_hint),
        )
    }

    val release = state.release
    if (release != null) {
        Stagger(index) { UpdateCard(state, release) }
    }

    var checking by remember { mutableStateOf(false) }
    // The last "Check now": true = GitHub answered, false = it could not be reached, null = none yet.
    var answered by remember { mutableStateOf<Boolean?>(null) }
    Row(
        Modifier.fillMaxWidth().padding(start = 8.dp, end = 12.dp, top = 8.dp).cascade(index),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlassButton(
            stringResource(R.string.update_check_now),
            onClick = {
                if (!checking) scope.launch {
                    checking = true
                    answered = null
                    answered = Updates.checkNow(context)
                    checking = false
                }
            },
            glyph = Glyph.RESET,
            enabled = !checking,
            height = 40.dp,
        )
        Spacer(Modifier.width(14.dp))
        if (checking) {
            Spinner()
            Spacer(Modifier.width(8.dp))
        }
        val status = when {
            checking -> stringResource(R.string.update_checking)
            answered == false -> stringResource(R.string.update_offline)
            answered == true && release == null -> stringResource(R.string.update_up_to_date)
            else -> ""
        }
        if (status.isNotEmpty()) Caps(status, size = 10.sp, color = ui.inkDim, tracking = 0.18f)
    }
}

/**
 * The update itself: a plate of glass that unfolds into the panel with the new build's number in the theme's
 * numerals, its notes, a precision scale that fills as it downloads, and the one action that matters now.
 */
@Composable
private fun UpdateCard(state: UpdateState, release: Release) {
    val ui = LocalUi.current
    val m = LocalMotion.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val awaiting by Updates.awaitingPermission.collectAsState()
    val enter = remember { Animatable(if (m < 0.05f) 1f else 0f) }
    LaunchedEffect(Unit) { enter.animateTo(1f, spring(dampingRatio = 0.62f, stiffness = 180f)) }
    val breath = rememberBreath(2600)
    val notes = remember(release.notes) { Updater.notesText(release.notes) }

    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 8.dp)
            .graphicsLayer {
                // Unfolds downward from its top edge, like a page turning toward you.
                val e = enter.value
                alpha = e.coerceIn(0f, 1f)
                rotationX = (1f - e) * -38f * m
                scaleY = 0.9f + 0.1f * e
                transformOrigin = TransformOrigin(0.5f, 0f)
                cameraDistance = 14f * density
            }
            .plate(ui, 22.dp)
            .drawBehind {
                // An accent aura in the top corner, breathing.
                val b = breath?.value ?: 0.5f
                val c = Offset(size.width * 0.12f, 0f)
                val rad = size.width * (0.55f + 0.1f * b)
                drawCircle(
                    Brush.radialGradient(listOf(ui.accent.copy(alpha = 0.10f + 0.08f * b), Color.Transparent), center = c, radius = rad),
                    radius = rad, center = c,
                )
            }
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(12.dp)) { jewel(ui, breath?.value ?: 0.6f) }
            Spacer(Modifier.width(8.dp))
            Caps(stringResource(R.string.update_available), Modifier.weight(1f), size = 10.sp, color = ui.accent, tracking = 0.28f)
            if (release.apkSize > 0) Caps(stringResource(R.string.update_size, release.apkSize / 1e6), size = 10.sp, tracking = 0.12f)
        }
        Spacer(Modifier.height(4.dp))
        Numerals(stringResource(R.string.update_build, release.build), 30.sp)
        if (notes.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Body(notes, size = 12.sp, color = ui.inkDim, maxLines = 6)
        }

        when (state) {
            is UpdateState.Downloading -> {
                Spacer(Modifier.height(14.dp))
                DownloadScale(state.fraction, done = false)
            }
            is UpdateState.Ready -> {
                Spacer(Modifier.height(14.dp))
                DownloadScale(1f, done = true)
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GlyphIcon(Glyph.CHECK, ui.accent, size = 14.dp, stroke = 1.6.dp)
                    Spacer(Modifier.width(8.dp))
                    Caps(stringResource(R.string.update_verified), size = 10.sp, color = ui.ink, tracking = 0.16f)
                }
            }
            is UpdateState.Failed -> {
                Spacer(Modifier.height(12.dp))
                Caps(stringResource(R.string.update_failed), size = 10.sp, color = ui.accent, tracking = 0.24f)
                Spacer(Modifier.height(3.dp))
                Body(state.reason, size = 12.sp, color = ui.ink, maxLines = 3)
            }
            else -> Unit
        }

        val hint = when {
            awaiting -> stringResource(R.string.update_allow_hint)
            state is UpdateState.Available && !Installer.allowed(context) -> stringResource(R.string.update_first_time)
            else -> null
        }
        if (hint != null) {
            Spacer(Modifier.height(10.dp))
            Body(hint, size = 12.sp, color = ui.inkDim.copy(alpha = 0.85f), maxLines = 3)
        }

        Spacer(Modifier.height(14.dp))
        when (state) {
            is UpdateState.Available -> GlassButton(
                stringResource(R.string.update_download_install), { Updates.downloadAndInstall(context, release) },
                Modifier.fillMaxWidth(), emphasis = true, breathe = true, height = 44.dp, burst = BurstKind.START,
            )
            is UpdateState.Ready -> GlassButton(
                stringResource(R.string.update_install),
                { context.findActivity()?.let { a -> scope.launch { Updates.install(a) } } },
                Modifier.fillMaxWidth(), glyph = Glyph.CHECK, emphasis = true, breathe = true, height = 44.dp,
            )
            is UpdateState.Failed -> GlassButton(
                stringResource(R.string.update_try_again), { Updates.downloadAndInstall(context, release) },
                Modifier.fillMaxWidth(), glyph = Glyph.RESET, emphasis = true, height = 44.dp,
            )
            else -> Unit
        }
        if (release.pageUrl.isNotEmpty()) {
            val notesLabel = stringResource(R.string.update_release_notes)
            Pressable(
                { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(release.pageUrl))) } },
                Modifier.align(Alignment.CenterHorizontally).padding(top = 4.dp).height(36.dp),
                label = notesLabel,
                fxRadius = 18.dp,
            ) { p ->
                Caps(
                    notesLabel, Modifier.padding(horizontal = 14.dp), size = 10.sp, tracking = 0.22f,
                    color = androidx.compose.ui.graphics.lerp(ui.inkDim, ui.accent, p),
                )
            }
        }
    }
}

/**
 * Download progress as an instrument: a hairline scale with 21 ticks lit as the fill passes them, an accent needle
 * with a glowing head, and a sheen running along the fill while bytes arrive.
 */
@Composable
private fun DownloadScale(fraction: Float, done: Boolean) {
    val ui = LocalUi.current
    val m = LocalMotion.current
    val f by animateFloatAsState(fraction, tween(260), label = "download")
    val sheen = if (m >= 0.05f && !done) {
        rememberInfiniteTransition(label = "downloadSheen")
            .animateFloat(0f, 1f, infiniteRepeatable(tween(1300, easing = LinearEasing)), label = "sheen")
    } else null
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Caps(stringResource(R.string.update_downloading), Modifier.weight(1f), size = 10.sp)
            Caps(stringResource(R.string.update_percent, (fraction * 100).roundToInt()), size = 11.sp, color = ui.ink, tracking = 0.08f)
        }
        Spacer(Modifier.height(6.dp))
        Canvas(Modifier.fillMaxWidth().height(18.dp)) {
            val w = size.width
            val y = size.height / 2f
            val x = w * f.coerceIn(0f, 1f)
            drawLine(ui.glassEdge, Offset(0f, y), Offset(w, y), 1f * density)
            for (i in 0..20) {
                val tx = w * i / 20f
                val major = i % 5 == 0
                val hh = (if (major) 5f else 2.5f) * density
                drawLine(
                    if (tx <= x) ui.accent else ui.inkDim.copy(alpha = 0.45f),
                    Offset(tx, y - hh), Offset(tx, y + hh), (if (major) 1.2f else 0.8f) * density,
                )
            }
            if (x > 0.5f) {
                drawLine(ui.accent, Offset(0f, y), Offset(x, y), 2.2f * density, StrokeCap.Round)
                val s = sheen?.value
                if (s != null) {
                    val sx = x * s
                    val k = 26f * density
                    drawLine(
                        Brush.horizontalGradient(
                            listOf(Color.Transparent, Color.White.copy(alpha = 0.85f), Color.Transparent),
                            startX = sx - k, endX = sx + k,
                        ),
                        Offset((sx - k).coerceAtLeast(0f), y), Offset((sx + k).coerceAtMost(x), y), 2.2f * density, StrokeCap.Round,
                    )
                }
            }
            val glow = 11f * density
            drawCircle(
                Brush.radialGradient(listOf(ui.accent.copy(alpha = 0.55f), Color.Transparent), center = Offset(x, y), radius = glow),
                radius = glow, center = Offset(x, y),
            )
            drawCircle(ui.accent, 3.2f * density, Offset(x, y))
            drawCircle(Color.White.copy(alpha = 0.9f), 1.2f * density, Offset(x, y))
        }
    }
}

/** A small arc turning while GitHub is asked. */
@Composable
private fun Spinner() {
    val ui = LocalUi.current
    val turn = rememberInfiniteTransition(label = "spinner")
        .animateFloat(0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "turn")
    Canvas(Modifier.size(14.dp)) {
        val sw = 1.6f * density
        rotate(turn.value) {
            drawArc(
                ui.accent, 0f, 260f, false, topLeft = Offset(sw / 2f, sw / 2f),
                size = Size(size.width - sw, size.height - sw), style = Stroke(sw, cap = StrokeCap.Round),
            )
        }
    }
}
