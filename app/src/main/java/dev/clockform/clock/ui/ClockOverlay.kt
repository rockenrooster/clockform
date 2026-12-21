package dev.clockform.clock.ui

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.clockform.clock.alarm.AlarmRepository
import dev.clockform.clock.core.Alarm
import dev.clockform.clock.core.BurstKind
import dev.clockform.clock.core.Cue
import kotlinx.coroutines.delay

/**
 * The clock is the art: nothing but the date in small caps, the next alarm, and a bezel glyph in the corner.
 * Tap anywhere sends a ripple through the world; long-press (or the bezel) opens Settings. A glowing pill joins the
 * bezel when an update is available ([UpdatePill]).
 */
@Composable
fun ClockOverlay(frame: Frame, is24h: Boolean, onOpenSettings: () -> Unit, onOpenUpdates: () -> Unit = onOpenSettings) {
    val ui = LocalUi.current
    val motion = LocalMotion.current
    val now by rememberMinuteTick()
    val alarms by AlarmRepository.alarms.collectAsState()
    val next = nextAlarm(alarms, now)

    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { p -> Fx.moment(Cue.TAP, BurstKind.TAP, p.x, p.y, 0.8f) },
                    onLongPress = { onOpenSettings() },
                )
            },
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = frame.top + 6.dp, start = frame.start + 22.dp, end = frame.end + 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // The engine draws the date under the hero; only the settings bezel (and, when a newer build is out,
            // the update pill beside it) lives up here.
            Spacer(Modifier.weight(1f))
            UpdatePill(onOpenUpdates, Modifier.cascade(0).padding(end = 4.dp))
            Pressable(onOpenSettings, Modifier.size(48.dp).cascade(0), label = "Settings") { p ->
                // The bezel turns a notch as it's pressed.
                GlyphIcon(
                    Glyph.APERTURE, lerp(ui.inkDim, ui.accent, p),
                    Modifier.graphicsLayer { rotationZ = p * 30f * motion },
                    size = 22.dp, stroke = 1.3.dp,
                )
            }
        }

        if (next != null) {
            val (alarm, at) = next
            val (time, ampm) = Format.clock(alarm.hour, alarm.minute, is24h)
            // Under the hero: centred on screen in portrait, centred in the left hero band in landscape.
            val place = if (frame.landscape) {
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = frame.start, end = frame.heroRight, bottom = frame.bottom + 14.dp)
                    .fillMaxWidth()
            } else {
                Modifier.align(Alignment.BottomCenter).padding(bottom = frame.chrome + 14.dp)
            }
            Row(
                place.cascade(1),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Box(
                    Modifier.size(6.dp).drawBehind {
                        drawCircle(ui.accent, size.minDimension / 2f, Offset(size.width / 2f, size.height / 2f))
                    },
                )
                Spacer(Modifier.width(10.dp))
                Caps("$time ${ampm}".trim(), size = 11.sp, color = ui.ink, tracking = 0.2f)
                Spacer(Modifier.width(10.dp))
                Caps(Format.until(at - now), size = 10.sp, tracking = 0.2f)
            }
        }
    }
}


/** Wall-clock millis that updates on each minute boundary (cheap: one recomposition a minute). */
@Composable
fun rememberMinuteTick(): State<Long> = produceState(System.currentTimeMillis()) {
    while (true) {
        val now = System.currentTimeMillis()
        delay(60_000L - now % 60_000L + 20L)
        value = System.currentTimeMillis()
    }
}

/** The next enabled alarm and when it rings (epoch ms), or null. */
fun nextAlarm(alarms: List<Alarm>, nowMs: Long): Pair<Alarm, Long>? =
    alarms.asSequence()
        .filter { it.enabled }
        .map { it to AlarmRepository.nextTrigger(it, nowMs) }
        .filter { it.second > nowMs }
        .minByOrNull { it.second }
