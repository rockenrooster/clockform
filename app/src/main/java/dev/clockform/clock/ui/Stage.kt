package dev.clockform.clock.ui

import android.os.SystemClock
import android.view.accessibility.AccessibilityManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.clockform.clock.R
import dev.clockform.clock.alarm.AlarmRepository
import dev.clockform.clock.alarm.StopwatchController
import dev.clockform.clock.alarm.TimerController
import dev.clockform.clock.audio.Sound
import dev.clockform.clock.core.Alarm
import dev.clockform.clock.core.Cue
import dev.clockform.clock.core.HeroBox
import dev.clockform.clock.core.Mode
import dev.clockform.clock.core.Pulse
import dev.clockform.clock.core.SceneState
import dev.clockform.clock.core.SettingsStore
import dev.clockform.clock.core.StyleId
import dev.clockform.clock.styles.Styles
import kotlin.math.abs
import kotlin.math.sign
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class Panel { NONE, GALLERY, SETTINGS, ALARM, CITIES, INTERVAL }

/** A line at the bottom that goes away by itself, with something to take back if there is. */
class Note(val text: String, val action: String? = null, val onAction: () -> Unit = {})

/** Everything the interface remembers while it is on screen. Main thread. */
@Stable
class Stage(val scene: SceneState, val ui: Ui, private val scope: CoroutineScope) {
    internal fun scope() = scope
    var mode by mutableStateOf(Mode.CLOCK); private set
    /** Where the pages stand, 0..3, also between two of them. */
    val pos = Animatable(0f)
    var panel by mutableStateOf(Panel.NONE); private set
    /** Nobody has touched the clock for a while: only the world is left. */
    var rest by mutableStateOf(false)
    var bedside by mutableStateOf(false)
    /** The introduction is on screen. */
    var greeting by mutableStateOf(false)
    /** Only the world: no bars, no complications. */
    val quiet: Boolean get() = rest || bedside || greeting
    /** A sheet that has nothing to do with the world covers it. */
    val covered: Boolean get() = panel == Panel.SETTINGS || panel == Panel.CITIES
    /** Sheets come from the side and leave half of the world in sight. */
    var wide = false
    /** The alarm on the editing sheet; id 0 = a new one. */
    var draft by mutableStateOf<Alarm?>(null)
    /** What it was when the sheet opened, and who is told when the sheet goes away without its changes being saved. */
    private var drafted: Alarm? = null
    var onUnsaved: ((Alarm) -> Unit)? = null
    /** The first round of the intervals being set up, shown by the numerals; -1 = none. */
    var round by mutableLongStateOf(-1L)
    var note by mutableStateOf<Note?>(null)
    /** Where the controls of this page begin, px from the top: a note stands above them. */
    var brink by mutableFloatStateOf(Float.NaN)
    /** Counts touches, to start the quiet period anew. */
    var touches by mutableIntStateOf(0)
    /** The vertical pull towards another world, px, and which one it leads to. */
    val pull = Animatable(0f)
    var pulled by mutableStateOf<StyleId?>(null)

    fun wake() { rest = false; touches++ }

    fun go(m: Mode, quiet: Boolean = false) {
        wake()
        val far = m != mode
        mode = m
        scene.modeDrag = Float.NaN
        scene.mode = m
        if (far && !quiet) { Fx.cue(Cue.MODE_SWIPE); Fx.pulse(Pulse.MODE, strength = 0.8f) }
        scope.launch { if (ui.still) pos.snapTo(m.ordinal.toFloat()) else pos.animateTo(m.ordinal.toFloat(), spring(0.82f, 260f)) }
    }

    fun open(p: Panel) { if (panel == p) return; wake(); panel = p; Fx.cue(Cue.PANEL_OPEN) }
    fun close(quiet: Boolean = false) {
        if (panel == Panel.NONE) return
        val lost = draft?.takeIf { panel == Panel.ALARM && it != drafted }
        wake(); panel = Panel.NONE; draft = null; scene.editAt = 0L; Sound.stopPreview()
        if (lost != null) onUnsaved?.invoke(lost)
        if (!quiet) Fx.cue(Cue.PANEL_CLOSE)
    }

    /** A new alarm, or [a] on the editing sheet. */
    fun edit(a: Alarm) { draft = a; drafted = a; if (mode != Mode.ALARM) go(Mode.ALARM); open(Panel.ALARM) }

    fun tell(text: String, action: String? = null, onAction: () -> Unit = {}) { note = Note(text, action, onAction) }

    /** The world chosen by hand. */
    fun show(s: StyleId) {
        if (s == scene.style) return
        Fx.cue(Cue.MODE_SWIPE, 0.7f)
        Worlds.pick(s)
    }
}

val LocalStage = staticCompositionLocalOf<Stage> { error("no stage") }

/** The room there is: window size, cutouts, and where things go in it. */
data class Room(val w: Dp, val h: Dp, val top: Dp, val bottom: Dp, val left: Dp, val right: Dp) {
    val wide = w > h * 1.05f
    /** Height of the bar at the top and of the dock. */
    val bar = top + 60.dp
    val dock = bottom + 78.dp
    /** A phone on its side: every line counts. */
    val tight = wide && h < 420.dp
    /** In a wide window the controls have the right-hand side to themselves. */
    val side = if (wide) minOf(w * 0.46f, 420.dp) else 0.dp
}

val LocalRoom = staticCompositionLocalOf<Room> { error("no room") }

/** The time, ticking on the second (or the minute). */
@Composable
fun now(everyMs: Long = 1000L): Long = produceState(System.currentTimeMillis(), everyMs) {
    while (true) { delay(everyMs - System.currentTimeMillis() % everyMs + 4L); value = System.currentTimeMillis() }
}.value

@Composable
fun StageScreen(stage: Stage, world: @Composable () -> Unit) {
    val ui = stage.ui
    val settings by SettingsStore.state.collectAsState()
    val density = LocalDensity.current
    ui.motion = settings.motion
    CompositionLocalProvider(LocalUi provides ui, LocalStage provides stage) {
        BoxWithConstraints(
            Modifier.fillMaxSize().onSizeChanged { Fx.width = it.width.toFloat().coerceAtLeast(1f) }
                .pointerInput(Unit) { awaitPointerEventScope { while (true) { val e = awaitPointerEvent(PointerEventPass.Initial); if (e.changes.any { it.pressed && !it.previousPressed }) stage.wake() } } },
        ) {
            val cut = WindowInsets.displayCutout.asPaddingValues(); val dir = LocalLayoutDirection.current
            val room = Room(maxWidth, maxHeight, maxOf(cut.calculateTopPadding(), 6.dp), maxOf(cut.calculateBottomPadding(), 10.dp), cut.calculateStartPadding(dir), cut.calculateEndPadding(dir))
            SideEffect { stage.wide = room.wide }
            CompositionLocalProvider(LocalRoom provides room) {
                world()
                Shade()
                Box(Modifier.fillMaxSize().pointerInput(stage) { stageGestures(stage) }) {
                    Pages()
                    Bars()
                }
                Pull()
                Sheets()
                NoteLine()
                if (stage.bedside) Bedside()
                stage.greeting = !settings.introduced
                if (!settings.introduced) Intro()
            }
        }
    }

    // ---- what the scene is told ----
    // The bedside is dark and empty, whichever way it was asked for.
    LaunchedEffect(stage.bedside) { if (stage.bedside && stage.panel != Panel.NONE) stage.close(quiet = true) }
    LaunchedEffect(stage) {
        androidx.compose.runtime.snapshotFlow { when (stage.panel) { Panel.SETTINGS, Panel.CITIES -> if (stage.wide) 0.45f else 0.75f; Panel.ALARM, Panel.INTERVAL -> 0.12f; else -> 0f } }.collect { stage.scene.veil = it; stage.scene.hidden = it > 0.7f && !stage.wide }
    }
    LaunchedEffect(settings, stage.bedside) {
        stage.scene.quality = settings.quality
        stage.scene.fpsCap = settings.fpsCap
        stage.scene.motion = settings.motion
        stage.scene.showSeconds = settings.showSeconds && !stage.bedside
        stage.scene.night = if (stage.bedside) 1f else 0f
    }
    // The world on stage follows the settings (chosen by hand, a new one every day, or by day and night) ...
    LaunchedEffect(settings.style, settings.auto, settings.dayStyle, settings.nightStyle, settings.favourites) {
        while (true) {
            val s = Worlds.now(settings)
            if (s != stage.scene.style) { stage.scene.style = s; Sound.setStyle(s, arrive = true) }
            val r = Worlds.ring(settings); val i = r.indexOf(s)
            stage.scene.next = r.getOrNull((i + 1) % r.size)?.takeIf { it != s }
            delay(20_000)
        }
    }
    // ... and the interface changes when the new world is actually there.
    LaunchedEffect(stage) {
        while (true) {
            val s = stage.scene.shown ?: stage.scene.style
            val to = Styles.of(s); val hour = Ui.hour()
            val night = stage.bedside
            if (!ui.wears(to, hour, night)) { if (s != ui.style.id) Fx.pulse(Pulse.STYLE); ui.become(to, hour, night) }
            delay(60)
        }
    }
    // Left alone, the clock is only a clock.
    val explore = LocalContext.current.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled == true
    LaunchedEffect(stage.touches, stage.mode, stage.panel, stage.bedside, settings.introduced) {
        stage.rest = false
        if (stage.mode != Mode.CLOCK || stage.panel != Panel.NONE || explore || !settings.introduced) return@LaunchedEffect
        delay(if (stage.bedside) 4000L else 7000L)
        stage.rest = true
    }
    BackHandler(stage.panel != Panel.NONE || stage.bedside || stage.mode != Mode.CLOCK) {
        when { stage.panel == Panel.CITIES || stage.panel == Panel.INTERVAL -> stage.close(); stage.panel != Panel.NONE -> stage.close(); stage.bedside -> { stage.bedside = false; stage.wake() }; else -> stage.go(Mode.CLOCK) }
    }
}

// ---------------------------------------------------------------- gestures

/**
 * Sideways: from mode to mode, under the finger. Up and down on the clock: from world to world. A tap or a held finger
 * belongs to the world. Controls keep what starts on them, unless the finger clearly sets off sideways.
 */
private suspend fun PointerInputScope.stageGestures(stage: Stage) = awaitEachGesture {
    val scene = stage.scene
    val down = awaitFirstDown(false)
    val free = !down.isConsumed
    if (free) scene.touch(down.position.x, down.position.y, 0)
    val slop = viewConfiguration.touchSlop
    var axis = 0
    val from = stage.pos.value
    val speed = VelocityTracker()
    val t0 = SystemClock.uptimeMillis()
    var held = false
    var last = down.position
    while (true) {
        // A finger is never quite still: the time counts, not the absence of events.
        val left = viewConfiguration.longPressTimeoutMillis + 120 - (SystemClock.uptimeMillis() - t0)
        val e = if (held || axis != 0 || !free) awaitPointerEvent() else if (left > 0) withTimeoutOrNull(left) { awaitPointerEvent() } else null
        if (e == null) {
            held = true
            if (stage.mode == Mode.CLOCK && (last - down.position).getDistance() < slop && !stage.bedside) { Fx.cue(Cue.DETENT_MAJOR); stage.open(Panel.GALLERY) }
            continue
        }
        val c = e.changes.firstOrNull { it.id == down.id } ?: break
        if (c.pressed) last = c.position
        speed.addPointerInputChange(c) // with everything the finger did between two frames
        val d = c.position - down.position
        if (!c.pressed) { last = c.position; break }
        if (axis == 0 && !held) {
            if (c.isConsumed) { if (!free) break }
            else if (abs(d.x) > slop && abs(d.x) > abs(d.y) * 1.3f && !stage.bedside) axis = 1
            else if (abs(d.y) > slop && free && stage.mode == Mode.CLOCK && !stage.bedside) axis = 2
        }
        when (axis) {
            1 -> {
                c.consume()
                val raw = from - (d.x - slop * sign(d.x)) / size.width
                // Past the ends it gives, but not far.
                val p = if (raw < 0f) raw * 0.25f else if (raw > 3f) 3f + (raw - 3f) * 0.25f else raw
                stage.follow(p)
            }
            2 -> { c.consume(); stage.pullTo((d.y - slop * sign(d.y)), size.height * 0.16f) }
        }
        if (free) scene.touch(c.position.x, c.position.y, 1)
        last = c.position
    }
    if (free) scene.touch(last.x, last.y, 2)
    val v = speed.calculateVelocity()
    when (axis) {
        1 -> {
            // Counted from the finger, not from the page: that may still be a frame behind.
            val gone = -(last.x - down.position.x) / size.width; val p = from + gone; val flick = -v.x / size.width
            val goal = (if (abs(flick) > 0.55f) (if (flick > 0) kotlin.math.floor(p + 0.999f) else kotlin.math.ceil(p - 0.999f)) else kotlin.math.round(p + sign(gone) * 0.17f)).toInt().coerceIn(0, 3)
            stage.go(Mode.entries[goal])
        }
        2 -> stage.letGo(v.y, size.height * 0.16f)
    }
}

private fun Stage.follow(p: Float) { scope().launch { pos.snapTo(p) }; scene.modeDrag = p.coerceIn(0f, 3f) }

private fun Stage.pullTo(y: Float, far: Float) {
    val r = Worlds.ring(SettingsStore.value); val i = r.indexOf(scene.style).coerceAtLeast(0)
    val to = r[Math.floorMod(i + if (y < 0f) 1 else -1, r.size)]
    if (to != pulled) { pulled = to; scene.next = to }
    val was = abs(pull.value) >= far; val y2 = sign(y) * far * 1.6f * (1f - kotlin.math.exp(-abs(y) / (far * 1.6f)))
    if (abs(y) >= far != was) Fx.detent(abs(y) >= far)
    scope().launch { pull.snapTo(y2) }
}

private fun Stage.letGo(speed: Float, far: Float) {
    val to = pulled
    if (to != null && (abs(pull.value) >= far * 0.98f || abs(speed) > 1800f && sign(speed) == sign(pull.value))) show(to)
    scope().launch { pull.animateTo(0f, spring(0.7f, 300f)); pulled = null }
}

/** The name of the world a vertical pull leads to, rising towards the middle; a ring closes when letting go is enough. */
@Composable
private fun BoxScope.Pull() {
    val stage = LocalStage.current; val room = LocalRoom.current
    val to = stage.pulled ?: return
    val far = with(LocalDensity.current) { room.h.toPx() * 0.16f }
    val up = stage.pull.value < 0f
    val s = Styles.of(to)
    Row(
        Modifier.align(if (up) Alignment.BottomCenter else Alignment.TopCenter)
            .padding(top = room.bar + 20.dp, bottom = room.dock + 24.dp)
            .graphicsLayer { val v = abs(stage.pull.value) / far; alpha = (v * 1.6f).coerceIn(0f, 1f); translationY = stage.pull.value * 0.55f; val k = 0.86f + 0.14f * v.coerceAtMost(1f); scaleX = k; scaleY = k }
            .drawBehind { with(stage.ui.material) { plate(stage.ui, corner(size.height), 0f, if (abs(stage.pull.value) >= far * 0.98f) 1f else 0f) } }
            .padding(horizontal = 22.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val on = { if (abs(stage.pull.value) >= far * 0.98f) 1f else 0f }
        Glyph(Icon.DOWN, size = 20.dp, t = { if (up) 1f else 0f }) { it.material.ink(it, on()) }
        Spacer(Modifier.width(10.dp))
        Words(s.title, size = 16.sp) { it.material.ink(it, on()) }
    }
}

// ---------------------------------------------------------------- pages

@Composable
private fun BoxScope.Pages() {
    val stage = LocalStage.current; val room = LocalRoom.current
    // What a sheet lies on top of would only shine through it.
    val open = animateFloatAsState(if (stage.panel != Panel.NONE) 0f else 1f, spring(1f, 500f), label = "pages")
    for (m in Mode.entries) {
        val near by remember(m) { derivedStateOf { abs(stage.pos.value - m.ordinal) < 0.98f } }
        if (!near && stage.mode != m) continue
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                val d = m.ordinal - stage.pos.value
                translationX = d * size.width * 0.62f
                alpha = (1f - abs(d) * 1.35f).coerceIn(0f, 1f) * open.value.coerceIn(0f, 1f)
            },
        ) {
            when (m) {
                Mode.CLOCK -> ClockPage()
                Mode.ALARM -> AlarmPage()
                Mode.TIMER -> TimerPage()
                Mode.STOPWATCH -> StopwatchPage()
            }
        }
    }
}

/**
 * The controls of a page: at the bottom above the dock, or on the right in a wide window. Whatever room they leave
 * belongs to the numerals.
 */
@Composable
fun BoxScope.Controls(mode: Mode, modifier: Modifier = Modifier, wideAlign: Alignment.Vertical = Alignment.Bottom, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    val stage = LocalStage.current; val room = LocalRoom.current; val density = LocalDensity.current
    val sheetH = sheetHeight(stage.panel)
    var top by remember { mutableStateOf(Float.NaN) }
    fun report() {
        if (stage.mode != mode || top.isNaN() || stage.bedside) return
        stage.brink = top
        with(density) {
            val l = room.left.toPx(); val t = room.bar.toPx()
            stage.scene.box = when {
                stage.panel != Panel.NONE && (room.wide || !stage.covered) ->
                    if (room.wide) HeroBox(l + 20.dp.toPx(), t, (room.w - room.right - sheetWidth(room)).toPx() - 20.dp.toPx(), (room.h - room.bottom - 24.dp).toPx())
                    else HeroBox(20.dp.toPx(), t, room.w.toPx() - 20.dp.toPx(), (room.h - sheetH - 14.dp).toPx())
                room.wide && mode == Mode.CLOCK -> HeroBox(l + 28.dp.toPx(), t * 0.55f, (room.w - room.right - 28.dp).toPx(), top - 6.dp.toPx())
                room.wide -> HeroBox(l + 24.dp.toPx(), t, (room.w - room.right - room.side - 16.dp).toPx(), (room.h - room.bottom - 20.dp).toPx())
                else -> HeroBox(20.dp.toPx(), t + 6.dp.toPx(), (room.w - 20.dp).toPx(), top - 10.dp.toPx())
            }
        }
    }
    LaunchedEffect(stage.mode, stage.panel, stage.bedside, room) { report() }
    Column(
        modifier.align(if (room.wide && mode != Mode.CLOCK) Alignment.CenterEnd else Alignment.BottomCenter)
            .padding(end = if (room.wide) room.right + 12.dp else 0.dp, bottom = room.dock)
            .then(if (room.wide && mode != Mode.CLOCK) Modifier.width(room.side).fillMaxHeight().padding(top = room.bar).then(if (mode == Mode.TIMER) Modifier.verticalScroll(rememberScrollState(), reverseScrolling = true) else Modifier) else Modifier.fillMaxWidth())
            .onGloballyPositioned { c -> val y = c.positionInRoot().y; if (y != top) { top = y; report() } },
        if (room.wide && mode != Mode.CLOCK) Arrangement.spacedBy(0.dp, wideAlign) else Arrangement.Bottom, Alignment.CenterHorizontally, content,
    )
}

// ---------------------------------------------------------------- bars

/** The world darkens (or pales) towards its edges just enough to read what lies there. */
@Composable
private fun Shade() {
    val stage = LocalStage.current; val ui = LocalUi.current; val room = LocalRoom.current
    val a = animateFloatAsState(if (stage.quiet || stage.covered) 0f else 1f, tween(900), label = "shade")
    Box(Modifier.fillMaxSize().drawBehind {
        val k = a.value * (0.84f - 0.06f * ui.light); if (k <= 0.01f) return@drawBehind
        val t = room.bar.toPx() * 1.25f; val b = room.dock.toPx() * 2.1f
        drawRect(Brush.verticalGradient(listOf(ui.base.copy(alpha = k * 0.8f), ui.base.copy(alpha = 0f)), 0f, t), size = Size(size.width, t))
        if (!room.wide) drawRect(Brush.verticalGradient(listOf(ui.base.copy(alpha = 0f), ui.base.copy(alpha = k)), size.height - b, size.height), Offset(0f, size.height - b), Size(size.width, b))
        else scale(1f, 0.34f, Offset(0f, size.height)) {
            // In a wide window only under the dock itself: beside it stand the numerals.
            val r = room.side.toPx() * 0.72f; val c = Offset(size.width - room.right.toPx() - room.side.toPx() * 0.5f, size.height)
            drawCircle(Brush.radialGradient(0f to ui.base.copy(alpha = k), 0.55f to ui.base.copy(alpha = k * 0.7f), 1f to ui.base.copy(alpha = 0f), center = c, radius = r), r, c)
        }
    })
}

@Composable
private fun BoxScope.Bars() {
    val stage = LocalStage.current; val room = LocalRoom.current
    val a = animateFloatAsState(if (stage.quiet || stage.covered) 0f else 1f, if (stage.rest) tween(1400) else spring(1f, 500f), label = "bars")
    val d = animateFloatAsState(if (stage.quiet || stage.panel != Panel.NONE) 0f else 1f, if (stage.rest) tween(1400) else spring(1f, 500f), label = "dock")
    val shown by remember { derivedStateOf { a.value > 0.02f } }; val docked by remember { derivedStateOf { d.value > 0.02f } }
    if (shown) Row(
        Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(start = room.left + 12.dp, end = room.right + 12.dp, top = room.top).height(60.dp)
            .graphicsLayer { alpha = a.value; translationY = -(1f - a.value) * 18.dp.toPx() },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The buttons beside it always have their room; a long name gives way.
        Box(Modifier.weight(1f), Alignment.CenterStart) { WorldName() }
        UpdatePill { stage.open(Panel.SETTINGS) }
        BareButton(Icon.MOON, stringResource(R.string.bedside), { stage.go(Mode.CLOCK, quiet = true); stage.bedside = true; Fx.cue(Cue.PANEL_CLOSE) })
        val open = flow(stage.panel == Panel.SETTINGS)
        BareButton(Icon.TUNE, stringResource(R.string.settings), { stage.open(Panel.SETTINGS) }, t = { open.value })
    }
    if (docked) Dock(Modifier.align(if (room.wide) Alignment.BottomEnd else Alignment.BottomCenter).padding(bottom = room.bottom, end = if (room.wide) room.right + 12.dp else 0.dp)
        .then(if (room.wide) Modifier.width(room.side) else Modifier.fillMaxWidth().widthIn(max = 460.dp)).graphicsLayer { alpha = d.value; translationY = (1f - d.value) * 24.dp.toPx() })
}

/** Which world this is; touch it for all of them. While the next one is still being built, light runs through it. */
@Composable
private fun WorldName() {
    val stage = LocalStage.current; val ui = LocalUi.current
    val busy by produceState(false, stage) { while (true) { value = stage.scene.shown.let { it != null && it != stage.scene.style }; delay(120) } }
    val run = remember { Animatable(0f) }
    LaunchedEffect(busy) { if (busy) while (true) { run.snapTo(0f); run.animateTo(1f, tween(900)) } else run.snapTo(0f) }
    Press({ stage.open(Panel.GALLERY) }, label = stringResource(R.string.worlds_open, Styles.of(ui.style.id).title)) { press ->
        Row(
            Modifier.height(48.dp).drawBehind {
                val p = press.value.coerceIn(0f, 1f)
                if (p > 0.01f) drawRoundRect(ui.accent.copy(alpha = 0.22f * p), cornerRadius = androidx.compose.ui.geometry.CornerRadius(12.dp.toPx()))
                if (run.value > 0f) { val x = size.width * run.value; drawLine(Brush.horizontalGradient(listOf(Color.Transparent, ui.accent, Color.Transparent), x - 60.dp.toPx(), x + 60.dp.toPx()), Offset(8.dp.toPx(), size.height - 9.dp.toPx()), Offset(size.width - 8.dp.toPx(), size.height - 9.dp.toPx()), 2.dp.toPx()) }
            }.padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Words(ui.style.title, Modifier.weight(1f, false).clearAndSetSemantics { }, 14.sp, halo = true, fit = true)
            Spacer(Modifier.width(6.dp))
            val open = flow(stage.panel == Panel.GALLERY)
            Glyph(Icon.DOWN, size = 14.dp, t = { open.value }) { it.accent }
        }
    }
}

@Composable
private fun Dock(modifier: Modifier) {
    val stage = LocalStage.current; val ui = LocalUi.current
    val timer by TimerController.state.collectAsState(); val watch by StopwatchController.state.collectAsState()
    Row(modifier.height(68.dp).drawBehind { with(ui.material) { val w = size.width / 4f; mark(ui, w * (stage.pos.value + 0.5f), w) } }) {
        for (m in Mode.entries) {
            val name = stringResource(when (m) { Mode.CLOCK -> R.string.mode_clock; Mode.ALARM -> R.string.mode_alarm; Mode.TIMER -> R.string.mode_timer; Mode.STOPWATCH -> R.string.mode_stopwatch })
            val here = stage.mode == m
            val ring = remember { Animatable(1f) }
            LaunchedEffect(here) { if (here && !ui.still) { ring.snapTo(0f); ring.animateTo(1f, tween(700)) } }
            val t: () -> Float = when (m) {
                Mode.CLOCK -> { val at = now(60_000L); val z = java.util.TimeZone.getDefault(); val x = ((at + z.getOffset(at)) / 60_000L % 720L) / 720f; { x } }
                Mode.ALARM -> { { ring.value } }
                Mode.TIMER -> { now(1000L); val f = if (timer.state == dev.clockform.clock.core.TimerSnapshot.State.IDLE) 1f else timer.fractionAt(SystemClock.elapsedRealtime()); { f } }
                Mode.STOPWATCH -> { val e = if (watch.running) { now(1000L); watch.elapsedAt(SystemClock.elapsedRealtime()) } else watch.elapsedAt(0L); val f = e / 1000L % 60L / 60f; { f } }
            }
            Press({ if (!here) stage.go(m) else if (m == Mode.CLOCK) stage.scene.zone = null }, Modifier.weight(1f).fillMaxHeight().semantics { selected = here }, name, Role.Tab, cue = if (here) Cue.TAP else null) { press ->
                Column(
                    Modifier.graphicsLayer { val n = (1f - abs(stage.pos.value - m.ordinal)).coerceIn(0f, 1f); val s = 1f + 0.10f * n - 0.05f * press.value; scaleX = s; scaleY = s; translationY = -3.dp.toPx() * n },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    fun tint(u: Ui): Color { val n = (1f - abs(stage.pos.value - m.ordinal)).coerceIn(0f, 1f); return lerp(u.ink.copy(alpha = 0.72f), if (u.light > 0.5f) u.accent else u.accent.lighter(0.25f), n) }
                    Glyph(when (m) { Mode.CLOCK -> Icon.CLOCK; Mode.ALARM -> Icon.ALARM; Mode.TIMER -> Icon.TIMER; Mode.STOPWATCH -> Icon.STOPWATCH }, size = 24.dp, t = t, color = ::tint)
                    Words(name, Modifier.padding(start = 7.dp, end = 7.dp, top = 4.dp).clearAndSetSemantics { }, 10.sp, tracking = 0.5f, halo = true, align = TextAlign.Center, fit = true, color = ::tint)
                }
            }
        }
    }
}

@Composable
private fun BoxScope.NoteLine() {
    val stage = LocalStage.current; val ui = LocalUi.current; val room = LocalRoom.current
    val n = stage.note
    var shown by remember { mutableStateOf<Note?>(null) }
    if (n != null) shown = n
    val a = flow(n != null, 0.66f, 340f)
    val patience = LocalAccessibilityManager.current
    LaunchedEffect(n) {
        if (n == null) return@LaunchedEffect
        val ms = if (n.action != null) 8000L else 3200L
        delay(patience?.calculateRecommendedTimeoutMillis(ms, containsText = true, containsControls = n.action != null) ?: ms); stage.note = null
    }
    val gone by remember { derivedStateOf { a.value < 0.01f } }
    val s = shown ?: return
    if (gone && n == null) return
    // It covers words, never a button: above the controls, beside them in a wide window, on a sheet at its lower end.
    val free = stage.panel == Panel.NONE && !stage.bedside
    val up = if (free && !room.wide && !stage.brink.isNaN()) room.h - with(LocalDensity.current) { stage.brink.toDp() } + 8.dp else if (free && room.wide) room.bottom + 14.dp else room.dock + 10.dp
    Row(
        Modifier.align(if (free && room.wide) Alignment.BottomStart else Alignment.BottomCenter).padding(bottom = up, start = 16.dp + room.left, end = 16.dp + if (free && room.wide) room.side + room.right else 0.dp).widthIn(max = 440.dp)
            .graphicsLayer { alpha = a.value.coerceIn(0f, 1f); translationY = (1f - a.value) * 40.dp.toPx() }
            .drawBehind { with(ui.material) { sheet(ui, corner(size.height).coerceAtMost(22.dp.toPx())) } }
            .padding(start = 20.dp, end = if (s.action != null) 6.dp else 20.dp).height(54.dp).semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Words(s.text, Modifier.weight(1f, false), 14.sp, caps = false, plain = true, lines = 2)
        if (s.action != null) { Spacer(Modifier.width(12.dp)); Button(s.action, { s.onAction(); stage.note = null }, height = 40.dp, size = 12.sp, on = true) }
    }
}
