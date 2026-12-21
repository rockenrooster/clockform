package dev.clockform.clock.ui

import android.text.format.DateFormat
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChangedIgnoreConsumed
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.clockform.clock.alarm.StopwatchController
import dev.clockform.clock.audio.Sound
import dev.clockform.clock.core.Alarm
import dev.clockform.clock.core.Cue
import dev.clockform.clock.core.Mode
import dev.clockform.clock.core.SceneBus
import dev.clockform.clock.core.SceneEvent
import dev.clockform.clock.core.SettingsStore
import dev.clockform.clock.theme.Themes
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min

/** UI state that outlives recomposition (held by the activity). Main thread only. */
@Stable
class StageState(initialMode: Mode) {
    val pager = ModePagerState(initialMode)
    var settingsOpen by mutableStateOf(false)
        private set
    /** Settings was opened from the update pill: it scrolls to its Updates section. */
    var settingsAtUpdates by mutableStateOf(false)
        private set
    /** The alarm being edited (id 0 = new); null = editor closed. */
    var editing by mutableStateOf<Alarm?>(null)
        private set
    /** The duration the timer dial / presets hold, ready for Start. */
    var timerPendingMs by mutableLongStateOf(5 * 60_000L)
    /** A mode switch requested from outside (intent); consumed by the stage. */
    var modeRequest by mutableStateOf<Mode?>(null)
    /** The in-theme "let alarms wake the screen" prompt (API 34+ full-screen intent access). */
    var fullScreenPrompt by mutableStateOf(false)

    val panelOpen: Boolean get() = settingsOpen || editing != null || fullScreenPrompt

    fun openSettings() {
        if (settingsOpen) return
        settingsOpen = true
        Fx.cue(Cue.PANEL_OPEN)
    }

    /** The update pill: Settings, scrolled to Updates. */
    fun openUpdates() {
        settingsAtUpdates = true
        openSettings()
    }

    fun closeSettings() {
        if (!settingsOpen) return
        settingsOpen = false
        settingsAtUpdates = false
        Fx.cue(Cue.PANEL_CLOSE)
    }

    fun openEditor(alarm: Alarm) {
        editing = alarm
        Fx.cue(Cue.PANEL_OPEN, 0.8f)
    }

    fun closeEditor(silent: Boolean = false) {
        if (editing == null) return
        editing = null
        Sound.stopPreview()
        if (!silent) Fx.cue(Cue.PANEL_CLOSE, 0.8f)
    }
}

/** Safe-area and layout metrics every overlay shares (dp). */
@Stable
class Frame(
    val width: Dp,
    val height: Dp,
    val top: Dp,
    val bottom: Dp,
    val start: Dp,
    val end: Dp,
    /** Height reserved at the bottom (above [bottom]) for the mode constellation. */
    val indicator: Dp,
    /** Vertical centre of the hero numerals per the theme. */
    val heroY: Dp,
    /** The theme's heroY fraction (0 = top, 1 = bottom of the hero band). */
    val heroFrac: Float = 0.42f,
) {
    /** Bottom padding that clears the indicator and the navigation area. */
    val chrome: Dp get() = bottom + indicator

    /** Landscape: hero on the left, every control in a right-hand column. */
    val landscape: Boolean get() = width > height && width >= 480.dp

    /** Width of the right-hand control column (landscape), excluding the right safe inset; 0 in portrait. */
    val column: Dp get() = if (landscape) max(width.value * 0.42f, 300f).coerceAtMost(width.value * 0.55f).dp else 0.dp

    /** Distance from the right screen edge to the hero band's right edge. */
    val heroRight: Dp get() = if (landscape) column + end else 0.dp
}

/**
 * Where an overlay's controls live: the whole screen in portrait, the right-hand column in landscape (including
 * the right safe inset, which the content pads itself via [Frame.end]).
 */
@Composable
fun BoxScope.ControlArea(frame: Frame, content: @Composable BoxScope.() -> Unit) {
    val m = if (frame.landscape) {
        Modifier.align(Alignment.TopEnd).width(frame.column + frame.end).fillMaxHeight()
    } else {
        Modifier.fillMaxSize()
    }
    Box(m, content = content)
}

/** Left padding for content inside [ControlArea]: the safe inset in portrait, nothing in the right column. */
val Frame.areaStart: Dp get() = if (landscape) 0.dp else start

/**
 * The whole interaction layer: the GL scene underneath, the four mode overlays drifting with the pager, the mode
 * constellation, and the panels (alarm editor, settings, permission prompt) above.
 */
@Composable
fun Stage(state: StageState, surface: View, onFpsCapChanged: () -> Unit) {
    val settings by SettingsStore.state.collectAsState()
    val spec = Themes.spec(settings.theme)
    val ui = rememberUi(spec)
    val context = LocalContext.current
    val is24h = settings.use24h ?: DateFormat.is24HourFormat(context)
    val scope = rememberCoroutineScope()
    val gate = rememberPermissionGate(state)
    val pager = state.pager
    val motion by rememberUpdatedState(settings.motion)
    val fpsChanged by rememberUpdatedState(onFpsCapChanged)

    LaunchedEffect(settings.fpsCap) { fpsChanged() }
    LaunchedEffect(state.modeRequest) {
        val m = state.modeRequest ?: return@LaunchedEffect
        // Clear only afterwards: changing the key relaunches (and would cancel) this effect.
        pager.animateTo(m, motion = motion)
        state.modeRequest = null
    }
    // The scene recedes behind panels (the engine smooths the change).
    SideEffect {
        SceneBus.veil = when {
            state.settingsOpen -> 1f
            state.editing != null -> 1f
            state.fullScreenPrompt -> 1f
            else -> 0f
        }
    }

    val chrome = animateFloatAsState(if (state.panelOpen) 0f else 1f, tween(if (state.panelOpen) 160 else 320), label = "chrome")

    BackHandler(enabled = state.panelOpen || pager.mode != Mode.CLOCK) {
        when {
            state.fullScreenPrompt -> state.fullScreenPrompt = false
            state.editing != null -> state.closeEditor()
            state.settingsOpen -> state.closeSettings()
            else -> { scope.launch { pager.animateTo(Mode.CLOCK, motion = motion) } }
        }
        Unit
    }

    // The in-app updater: launch check on resume, install once a requested download is verified.
    UpdateDriver()

    CompositionLocalProvider(LocalUi provides ui, LocalMotion provides settings.motion.coerceIn(0f, 1f)) {
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .forwardTouches()
                .modeSwipe(pager, scope, enabled = !state.panelOpen) { motion },
        ) {
            val density = LocalDensity.current
            val insets = WindowInsets.safeDrawing
            val dir = LayoutDirection.Ltr
            val frame = with(density) {
                Frame(
                    width = maxWidth,
                    height = maxHeight,
                    top = insets.getTop(this).toDp(),
                    bottom = insets.getBottom(this).toDp(),
                    start = insets.getLeft(this, dir).toDp(),
                    end = insets.getRight(this, dir).toDp(),
                    indicator = 76.dp,
                    heroY = maxHeight * spec.heroY,
                    heroFrac = spec.heroY,
                )
            }
            val dial = timerDial(frame)
            val laps = StopwatchController.state.collectAsState().value.laps.size

            // Publish what each mode keeps clear so the hero numerals avoid the controls.
            SideEffect {
                with(density) {
                    Fx.surfaceWidth = frame.width.toPx()
                    val top = frame.top.toPx()
                    val chrome = frame.chrome.toPx()
                    val left = if (frame.landscape) frame.start.toPx() else 0f
                    val right = frame.heroRight.toPx()
                    for (m in Mode.entries) {
                        pager.insetLeft[m.ordinal] = left
                        pager.insetRight[m.ordinal] = right
                    }
                    if (frame.landscape) {
                        // Hero in the left band, full height; the right column holds every control.
                        val t = top + 16.dp.toPx()
                        val b = frame.bottom.toPx() + 16.dp.toPx()
                        pager.insetTop[Mode.CLOCK.ordinal] = top + 40.dp.toPx()
                        pager.insetBottom[Mode.CLOCK.ordinal] = frame.bottom.toPx() + 40.dp.toPx()
                        pager.insetTop[Mode.ALARM.ordinal] = t
                        pager.insetBottom[Mode.ALARM.ordinal] = b
                        pager.insetTop[Mode.STOPWATCH.ordinal] = t
                        pager.insetBottom[Mode.STOPWATCH.ordinal] = b
                    } else {
                        pager.insetTop[Mode.CLOCK.ordinal] = top + 48.dp.toPx()
                        pager.insetBottom[Mode.CLOCK.ordinal] = chrome + 40.dp.toPx()
                        pager.insetTop[Mode.ALARM.ordinal] = top + 72.dp.toPx()
                        pager.insetBottom[Mode.ALARM.ordinal] = chrome + alarmListHeight(frame).toPx()
                        pager.insetTop[Mode.STOPWATCH.ordinal] = top + 48.dp.toPx()
                        pager.insetBottom[Mode.STOPWATCH.ordinal] =
                            chrome + (STOPWATCH_CONTROLS + lapPlateHeight(frame, laps) + (if (laps > 0) 10.dp else 0.dp)).toPx()
                    }
                    // The engine centres the hero at insetTop + heroY * band: pick a band of the dial's diameter
                    // placed so that point is exactly the dial's centre, for any theme's heroY. In landscape the
                    // horizontal band is the dial's diameter too, so the hero sits (and is sized) inside the ring.
                    val band = 2f * dial.radius.toPx()
                    val timerTop = dial.centerY.toPx() - spec.heroY * band
                    pager.insetTop[Mode.TIMER.ordinal] = timerTop
                    pager.insetBottom[Mode.TIMER.ordinal] = frame.height.toPx() - timerTop - band
                    if (frame.landscape) {
                        pager.insetLeft[Mode.TIMER.ordinal] = (dial.centerX - dial.radius).toPx()
                        pager.insetRight[Mode.TIMER.ordinal] = (frame.width - dial.centerX - dial.radius).toPx()
                    }
                    if (!pager.moving) pager.publish()
                }
            }

            AndroidView(factory = { surface }, modifier = Modifier.fillMaxSize())

            // The mode overlays and the constellation step aside while a panel is up (the panels above take every
            // touch, so nothing faded here can be hit).
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = chrome.value }) {
                ModeLayer(Mode.CLOCK.ordinal, pager) {
                    ClockOverlay(frame, is24h, onOpenSettings = state::openSettings, onOpenUpdates = state::openUpdates)
                }
                ModeLayer(Mode.ALARM.ordinal, pager) {
                    AlarmOverlay(frame, is24h, onEdit = state::openEditor)
                }
                ModeLayer(Mode.TIMER.ordinal, pager) {
                    TimerOverlay(frame, dial, state, onStarted = gate::onScheduled)
                }
                ModeLayer(Mode.STOPWATCH.ordinal, pager) {
                    StopwatchOverlay(frame)
                }

                ControlArea(frame) {
                    ModeIndicator(
                        pager,
                        onSelect = { m ->
                            if (m != pager.mode) scope.launch { pager.animateTo(m, motion = motion) }
                        },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = frame.bottom + 8.dp, end = if (frame.landscape) frame.end else 0.dp),
                    )
                }
            }

            AlarmEditorHost(
                alarm = state.editing,
                frame = frame,
                is24h = is24h,
                onClose = { state.closeEditor() },
                onSaved = { isNew ->
                    state.closeEditor(silent = true)
                    if (isNew) gate.onScheduled()
                },
            )
            SettingsPanelHost(
                open = state.settingsOpen, frame = frame, onClose = state::closeSettings,
                atUpdates = state.settingsAtUpdates,
            )
            FullScreenPrompt(visible = state.fullScreenPrompt, frame = frame, onDismiss = { state.fullScreenPrompt = false })
        }
    }
}

/** Every pointer change goes to the scene as a Touch (surface px), before any control sees it; never consumed. */
private fun Modifier.forwardTouches(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            for (c in event.changes) {
                val action = when {
                    c.changedToDownIgnoreConsumed() -> 0
                    c.changedToUpIgnoreConsumed() -> 2
                    c.pressed && c.positionChangedIgnoreConsumed() -> 1
                    else -> -1
                }
                if (action >= 0) SceneBus.post(SceneEvent.Touch(c.position.x, c.position.y, action))
            }
        }
    }
}

/** The timer dial ring around the hero, kept clear of the top safe area and the bottom controls. */
data class Dial(val centerX: Dp, val centerY: Dp, val radius: Dp)

internal val TIMER_CONTROLS = 170.dp

/** How far the dial's decorations reach beyond its radius (turn arc, turn rings, handle glow). */
internal val DIAL_OUTSET = 34.dp
internal val STOPWATCH_CONTROLS = 112.dp

internal fun timerDial(f: Frame): Dial {
    if (f.landscape) {
        // Centre of the left hero band, by the engine's own rule: x mid-band, y = top + heroY * band height.
        val left = f.start
        val right = f.heroRight
        val top = f.top + 8.dp
        val bottom = f.bottom + 8.dp
        val bandW = f.width - left - right
        val bandH = f.height - top - bottom
        // Leave room outside the ring for the turn arc, completed-turn rings and the handle's glow (~34 dp).
        val r = max(min(bandW.value * 0.5f - DIAL_OUTSET.value, bandH.value * 0.5f - DIAL_OUTSET.value), 64f).dp
        val cx = left + bandW / 2
        val cy = (top + bandH * f.heroFrac).coerceIn(top + r, max((top + r).value, (f.height - bottom - r).value).dp)
        return Dial(cx, cy, r)
    }
    val controlsTop = f.height - f.chrome - TIMER_CONTROLS
    // The timer capsule row sits above the dial in portrait.
    val top = f.top + CAPSULE_ROW
    val usable = controlsTop - top - 16.dp
    val r = max(min(f.width.value * 0.42f, usable.value * 0.5f - 8f), 88f).dp
    val cy = f.heroY.coerceIn(top + 8.dp + r, max((top + 8.dp + r).value, (controlsTop - r - 8.dp).value).dp)
    return Dial(f.width / 2, cy, r)
}

internal fun alarmListHeight(f: Frame): Dp =
    if (f.landscape) (f.height - f.top - f.chrome - 64.dp).coerceAtLeast(96.dp)
    else (f.height * 0.46f).coerceIn(200.dp, 460.dp)

internal fun lapListHeight(f: Frame): Dp =
    if (f.landscape) (f.height - f.top - f.chrome - STOPWATCH_CONTROLS - 16.dp).coerceAtLeast(72.dp)
    else (f.height * 0.28f).coerceIn(120.dp, 300.dp)
