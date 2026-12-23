package dev.clockform.clock.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import dev.clockform.clock.BuildConfig
import dev.clockform.clock.R
import dev.clockform.clock.core.Cue
import dev.clockform.clock.core.Pulse
import dev.clockform.clock.update.Installer
import dev.clockform.clock.update.Release
import dev.clockform.clock.update.UpdateState
import dev.clockform.clock.update.Updater
import dev.clockform.clock.update.Updates
import dev.clockform.clock.update.release
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

// The face of the in-app updater (the flow is update/Updates.kt).

/** The activity behind a Compose context (some hosts wrap it). */
internal tailrec fun Context.findActivity(): Activity? = when (this) { is Activity -> this; is ContextWrapper -> baseContext.findActivity(); else -> null }

/**
 * The look for a newer build on each visit, the install once a wanted download is verified, the way back from Android's
 * permission page, and a word when a new build has arrived.
 */
@Composable
fun UpdateDriver(stage: Stage) {
    if (!Updates.enabled) return
    val context = LocalContext.current; val scope = rememberCoroutineScope()
    val arrived = stringResource(R.string.update_arrived, BuildConfig.BUILD_NUMBER); val news = stringResource(R.string.update_news)
    LaunchedEffect(Unit) { if (Updates.justUpdated(context)) { delay(2500); stage.tell(arrived, news) { context.go(Intent(Intent.ACTION_VIEW, Uri.parse(Updates.page))) } } }
    LaunchedEffect(Unit) {
        combine(Updates.updater(context).state, Updates.installRequested) { s, wanted -> s is UpdateState.Ready && wanted }.distinctUntilChanged().collect { go ->
            if (go) { Fx.moment(Cue.TOGGLE_ON, Pulse.MILESTONE, strength = 0.6f); context.findActivity()?.let { Updates.install(it) } }
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { Updates.onResume(context); context.findActivity()?.let { a -> scope.launch { Updates.onReturn(a) } } }
}

private var noticed = false

/** Three breaths to be noticed, once; then it rests: a glow that never stops keeps the whole interface drawing. */
@Composable
private fun breath(): androidx.compose.runtime.State<Float> {
    val ui = LocalUi.current; val a = remember { Animatable(0.5f) }
    LaunchedEffect(Unit) { if (!ui.still && !noticed) { noticed = true; repeat(3) { a.animateTo(1f, tween(1300)); a.animateTo(0.1f, tween(1300)) }; a.animateTo(0.5f, tween(1300)) } }
    return a.asState()
}

/** A newer build is out. */
@Composable
fun updateWaiting(): Boolean {
    if (!Updates.enabled) return false
    val context = LocalContext.current
    val state by remember { Updates.updater(context) }.state.collectAsState()
    return state.release != null
}

/** In the bar at the top while a newer build is out; it fills with light as the download comes in. */
@Composable
fun UpdatePill(onOpen: () -> Unit) {
    if (!Updates.enabled) return
    val context = LocalContext.current; val ui = LocalUi.current
    val state by remember { Updates.updater(context) }.state.collectAsState()
    val r = state.release ?: return
    val b = breath()
    val done = animateFloatAsState(when (val s = state) { is UpdateState.Downloading -> s.fraction; is UpdateState.Ready -> 1f; else -> 0f }, tween(260), label = "got")
    val text = when (val s = state) {
        is UpdateState.Downloading -> stringResource(R.string.update_pill_downloading, (s.fraction * 100).roundToInt())
        is UpdateState.Ready -> stringResource(R.string.update_pill_ready)
        is UpdateState.Failed -> stringResource(R.string.update_pill_failed)
        else -> stringResource(R.string.update_pill_short)
    }
    Press(onOpen, Modifier.height(48.dp).arrive(2, key = r.build), if (state is UpdateState.Available) stringResource(R.string.update_pill, r.build) else text) { press ->
        Box(Modifier.matchParentSize().padding(vertical = 7.dp).drawBehind {
            haze(ui.accent.copy(alpha = 0.30f + 0.35f * b.value), 10f * density, size.height / 2f)
            with(ui.material) { plate(ui, corner(size.height), press.value.coerceIn(0f, 1f), 0f) }
            if (done.value > 0f) drawLine(ui.accent, Offset(8.dp.toPx(), size.height - 3.dp.toPx()), Offset(8.dp.toPx() + (size.width - 16.dp.toPx()) * done.value, size.height - 3.dp.toPx()), 2.dp.toPx())
        })
        Row(Modifier.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) { Glyph(Icon.GET, size = 14.dp) { it.accent }; Spacer(Modifier.width(7.dp)); Words(text, Modifier.clearAndSetSemantics { }, 11.sp, tracking = 0.4f) }
    }
}

/** In Settings: which build this is, whether there is a newer one, and getting it. */
@Composable
fun UpdateSection() {
    val context = LocalContext.current; val ui = LocalUi.current; val scope = rememberCoroutineScope()
    Heading(stringResource(R.string.update_section), icon = Icon.GET)
    if (!Updates.enabled) { Item(stringResource(R.string.update_local_build), stringResource(R.string.update_local_hint)); return }
    val state by remember { Updates.updater(context) }.state.collectAsState()
    val auto by Updates.checkOnLaunch.collectAsState()
    val waiting by Updates.awaitingPermission.collectAsState()
    var said by remember { mutableStateOf<Int?>(null) }
    val build = if (BuildConfig.COMMIT.isEmpty()) stringResource(R.string.update_build, BuildConfig.BUILD_NUMBER) else stringResource(R.string.update_build_commit, BuildConfig.BUILD_NUMBER, BuildConfig.COMMIT.take(7))
    val r = state.release
    if (r != null) Card(r, state, waiting)
    Item(build, said?.let { stringResource(it) }) {
        Button(stringResource(R.string.update_check_now), { said = R.string.update_checking; scope.launch { val ok = Updates.checkNow(context); said = if (!ok) R.string.update_offline else if (Updates.current?.state?.value?.release == null) R.string.update_up_to_date else null } }, height = 42.dp, size = 12.sp, enabled = said != R.string.update_checking)
    }
    Item(stringResource(R.string.update_whats_new), onClick = { context.go(Intent(Intent.ACTION_VIEW, Uri.parse(Updates.page))) }) { Glyph(Icon.RIGHT, size = 18.dp) { it.dim.copy(alpha = 1f) } }
    Item(stringResource(R.string.update_check_on_launch), stringResource(R.string.update_check_on_launch_hint)) { Toggle(auto, { Updates.setCheckOnLaunch(context, it) }, stringResource(R.string.update_check_on_launch)) }
}

@Composable
private fun Card(r: Release, state: UpdateState, waiting: Boolean) {
    val context = LocalContext.current; val ui = LocalUi.current; val scope = rememberCoroutineScope()
    val b = breath()
    var open by remember { mutableStateOf(false) }
    val notes = remember(r) { Updater.notesText(r.notes) }
    Column(
        Modifier.fillMaxWidth().padding(vertical = 6.dp).arrive(1, key = r.build).drawBehind {
            haze(ui.accent.copy(alpha = 0.18f + 0.18f * b.value), 12f * density, 18.dp.toPx())
            with(ui.material) { plate(ui, corner(60.dp.toPx()).coerceAtMost(18.dp.toPx()), 0f, 0f) }
        }.padding(18.dp),
    ) {
        Words(stringResource(R.string.update_available), size = 12.sp, tracking = 1.2f) { it.accent }
        Row(Modifier.padding(top = 4.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Words(stringResource(R.string.update_build, r.build), Modifier.weight(1f), 20.sp, tracking = 0.4f)
            Words(stringResource(R.string.update_size, r.apkSize / 1_048_576f), size = 13.sp, plain = true, caps = false) { it.ink.copy(alpha = 0.8f) }
        }
        // What is new is the reason to get it: most of it at once, a long list on a touch.
        val long = notes.length > 420
        if (notes.isNotBlank()) Press({ open = !open }, Modifier.fillMaxWidth(), stringResource(R.string.update_release_notes) + ". " + notes, enabled = long, moves = false) {
            Column(Modifier.fillMaxWidth().padding(bottom = 14.dp)) {
                Words(notes, Modifier.clearAndSetSemantics { }, 14.sp, caps = false, plain = true, lines = if (open || !long) 60 else 9) { it.ink.copy(alpha = 0.88f) }
                if (long) Words(stringResource(if (open) R.string.less else R.string.more), Modifier.padding(top = 6.dp).clearAndSetSemantics { }, 12.sp) { it.accent }
            }
        }
        when (state) {
            is UpdateState.Downloading -> {
                val f = animateFloatAsState(state.fraction, tween(260, easing = LinearEasing), label = "got")
                Words(stringResource(R.string.update_downloading) + "  " + stringResource(R.string.update_percent, (state.fraction * 100).roundToInt()), size = 12.sp)
                Box(Modifier.fillMaxWidth().padding(top = 10.dp).height(10.dp).drawBehind { with(ui.material) { groove(ui, size.height / 2f, f.value.coerceIn(0f, 1f)) } })
            }
            is UpdateState.Ready -> { Words(stringResource(if (waiting) R.string.update_allow_hint else R.string.update_verified), Modifier.padding(bottom = 10.dp), 13.sp, caps = false, plain = true, lines = 3); Button(stringResource(R.string.update_install), { context.findActivity()?.let { a -> scope.launch { Updates.install(a) } } }, Modifier.fillMaxWidth(), Icon.GET, true) }
            is UpdateState.Failed -> { Words(stringResource(R.string.update_failed) + ": " + state.reason, Modifier.padding(bottom = 10.dp), 13.sp, caps = false, plain = true, lines = 4); Button(stringResource(R.string.update_try_again), { Updates.downloadAndInstall(context, r) }, Modifier.fillMaxWidth(), Icon.RESET, true) }
            else -> {
                Button(stringResource(R.string.update_download_install), { Updates.downloadAndInstall(context, r) }, Modifier.fillMaxWidth(), Icon.GET, true)
                if (!remember { Installer.allowed(context) }) Words(stringResource(R.string.update_first_time), Modifier.padding(top = 10.dp), 13.sp, caps = false, plain = true, lines = 2) { it.dim.copy(alpha = 1f) }
            }
        }
    }
}
