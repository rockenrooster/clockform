package dev.clockform.clock.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/** How much of a tall window a sheet takes; the numerals keep the rest. */
@Composable
fun sheetHeight(p: Panel): Dp { val room = LocalRoom.current; return if (room.wide) room.h else room.h * when (p) { Panel.GALLERY -> 0.62f; Panel.ALARM -> 0.66f; Panel.INTERVAL -> 0.56f; else -> 0.90f } }
fun sheetWidth(room: Room): Dp = minOf(room.w * 0.52f, 460.dp)

@Composable
fun BoxScope.Sheets() {
    val stage = LocalStage.current
    Sheet(Panel.GALLERY) { Gallery() }
    Sheet(Panel.ALARM) { AlarmSheet() }
    Sheet(Panel.SETTINGS) { SettingsSheet() }
    Sheet(Panel.CITIES) { CitiesSheet() }
    Sheet(Panel.INTERVAL) { IntervalSheet() }
    if (stage.panel != Panel.NONE) Unit
}

/** Rises from below (from the right in a wide window), can be pulled away again, and is made of the world's material. */
@Composable
private fun BoxScope.Sheet(which: Panel, content: @Composable ColumnScope.() -> Unit) {
    val stage = LocalStage.current; val ui = LocalUi.current; val room = LocalRoom.current
    val open = stage.panel == which
    /** 0 = in place, 1 = gone. */
    val y = remember { Animatable(1f) }
    val there by remember { derivedStateOf { y.value < 0.999f } }
    LaunchedEffect(open) { if (ui.still) y.animateTo(if (open) 0f else 1f, tween(140)) else y.animateTo(if (open) 0f else 1f, if (open) spring(0.80f, 330f) else spring(1f, 480f)) }
    if (!open && !there) return
    val scope = rememberCoroutineScope()
    val h = sheetHeight(which)
    var px by remember { mutableFloatStateOf(1f) }
    fun by(d: Float) { scope.launch { y.snapTo((y.value + d / px).coerceIn(-0.02f, 1f)) } }
    fun settle(v: Float) { if (y.value > 0.28f && v > -200f || v > 1500f) stage.close() else scope.launch { y.animateTo(0f, spring(0.8f, 400f), v / px) } }
    // A list that has reached its top hands the rest of the pull to the sheet.
    val nested = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset { if (y.value > 0.001f && available.y < 0f) { by(available.y); return Offset(0f, available.y) }; return Offset.Zero }
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset { if (available.y > 0f && source == NestedScrollSource.UserInput) { by(available.y); return Offset(0f, available.y) }; return Offset.Zero }
            override suspend fun onPreFling(available: Velocity): Velocity { if (y.value > 0.001f) { settle(available.y); return available }; return Velocity.Zero }
        }
    }
    // Beside the sheet is the way out.
    if (open) Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { stage.close() } })
    val extra = 36.dp
    Column(
        Modifier.align(if (room.wide) Alignment.CenterEnd else Alignment.BottomCenter)
            .then(if (room.wide) Modifier.width(sheetWidth(room)).height(h) else Modifier.fillMaxWidth().height(h))
            .onSizeChanged { px = (if (room.wide) it.width else it.height).toFloat().coerceAtLeast(1f) }
            .graphicsLayer { if (room.wide) translationX = y.value * size.width * 1.06f else translationY = y.value * size.height * 1.06f }
            .drawBehind {
                val r = 28.dp.toPx(); val e = extra.toPx()
                // Its lower corners are out of sight.
                if (room.wide) inset(0f, -e, -e, -e) { with(ui.material) { sheet(ui, r) } } else inset(0f, 0f, 0f, -e) { with(ui.material) { sheet(ui, r) } }
            }
            .pointerInput(Unit) { detectTapGestures { } }
            .nestedScroll(nested)
            .semantics { dismiss { stage.close(); true } }
            .padding(end = if (room.wide) room.right else 0.dp).imePadding(),
    ) {
        Box(
            Modifier.fillMaxWidth().height(if (room.wide) 14.dp else 26.dp).draggable(rememberDraggableState { by(it) }, Orientation.Vertical, onDragStopped = { settle(it) }),
            Alignment.Center,
        ) { if (!room.wide) Box(Modifier.size(44.dp, 4.dp).drawBehind { drawRoundRect(ui.dim.copy(alpha = 0.75f), cornerRadius = CornerRadius(if (ui.material.angular) 0f else size.height)) }) }
        content()
    }
}

/** The line at the top of a sheet: what it is, and what can be done with all of it. */
@Composable
fun Title(text: String, modifier: Modifier = Modifier, actions: @Composable () -> Unit = {}) = Row(modifier.fillMaxWidth().height(54.dp).padding(start = 24.dp, end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
    Words(text, Modifier.weight(1f).semantics { heading() }, 19.sp, fit = true)
    actions()
}
