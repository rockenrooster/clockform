package dev.clockform.clock.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.animation.core.Animatable
import kotlinx.coroutines.delay
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.clockform.clock.alarm.AlarmRepository
import dev.clockform.clock.alarm.AlarmScheduler
import dev.clockform.clock.alarm.Notifications
import dev.clockform.clock.core.Alarm
import dev.clockform.clock.core.BurstKind

/**
 * Alarms as glass slips floating under the hero (the GL scene shows the next alarm large). Each slip toggles in
 * place with its jewel; tap a slip to open the editor; the plus sets a new one.
 */
@Composable
fun AlarmOverlay(frame: Frame, is24h: Boolean, onEdit: (Alarm) -> Unit) {
    val ui = LocalUi.current
    val alarms by AlarmRepository.alarms.collectAsState()
    // Deleted alarms linger a moment as "ghosts" so their slips can shatter and sweep away in place.
    val ghosts = remember { mutableStateListOf<Alarm>() }
    val previous = remember { arrayOf(alarms) }
    LaunchedEffect(alarms) {
        val gone = previous[0].filter { old -> alarms.none { it.id == old.id } }
        previous[0] = alarms
        if (gone.isNotEmpty()) {
            ghosts.addAll(gone)
            delay(620)
            ghosts.removeAll(gone)
        }
    }
    // Computed in composition too, so a deleted slip never leaves the list for even one frame.
    val leaving = previous[0].filter { old -> alarms.none { it.id == old.id } && ghosts.none { it.id == old.id } }
    val dyingIds = (ghosts.map { it.id } + leaving.map { it.id }).toSet()
    val sorted = (alarms + ghosts + leaving).sortedWith(compareBy({ it.hour }, { it.minute }, { it.id }))
    val exact by AlarmScheduler.exactAvailable.collectAsState()
    val context = LocalContext.current

    fun newAlarm() {
        val t = java.time.LocalTime.now().plusHours(1)
        onEdit(Alarm(id = 0, hour = t.hour, minute = 0))
    }

    val notificationsOff = alarms.isNotEmpty() && !Notifications.areEnabled(context)
    val banner = !exact || notificationsOff

    Box(Modifier.fillMaxSize()) { ControlArea(frame) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = frame.top + 10.dp, start = frame.areaStart + 22.dp, end = frame.end + 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // The engine draws "in 7 h 12 min" / "no alarm" under the hero; the header is just the title.
            Caps("Alarms", Modifier.weight(1f).cascade(0), size = 11.sp, color = ui.ink.copy(alpha = 0.86f), tracking = 0.3f)
            RoundButton(Glyph.PLUS, "New alarm", ::newAlarm, Modifier.cascade(1), size = 48.dp, emphasis = true, caption = false, burst = BurstKind.TAP)
        }

        if (!exact) {
            ReliabilityNote(
                "Exact alarms off",
                Modifier.padding(top = frame.top + 64.dp, start = frame.areaStart + 16.dp, end = frame.end + 16.dp),
            ) {
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}")),
                    )
                }
            }
        } else if (notificationsOff) {
            ReliabilityNote(
                "Notifications off",
                Modifier.padding(top = frame.top + 64.dp, start = frame.areaStart + 16.dp, end = frame.end + 16.dp),
            ) {
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                    )
                }
            }
        }

        // In landscape the list shares the column's height with a warning banner when one is showing.
        val listHeight = alarmListHeight(frame) - (if (frame.landscape && banner) 44.dp else 0.dp)
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(listHeight + frame.chrome)
                .fadeTopEdge(),
        ) {
            if (sorted.isEmpty()) {
                EmptySlip(
                    onClick = ::newAlarm,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 24.dp, start = frame.areaStart + 18.dp, end = frame.end + 18.dp),
                )
            } else {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = frame.areaStart + 16.dp, end = frame.end + 16.dp, top = 18.dp, bottom = frame.chrome + 8.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    itemsIndexed(sorted, key = { _, a -> a.id }) { i, alarm ->
                        val dying = alarm.id in dyingIds
                        AlarmSlip(
                            alarm, is24h,
                            onClick = { if (!dying) onEdit(alarm) },
                            dying = dying,
                            modifier = Modifier
                                .animateItem(
                                    fadeInSpec = tween(320),
                                    placementSpec = spring(dampingRatio = 0.62f, stiffness = 300f),
                                    fadeOutSpec = tween(200),
                                )
                                .cascade(2 + i),
                        )
                    }
                }
            }
        }
    } }
}

@Composable
private fun AlarmSlip(alarm: Alarm, is24h: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, dying: Boolean = false) {
    val ui = LocalUi.current
    val m = LocalMotion.current
    val (time, ampm) = Format.clock(alarm.hour, alarm.minute, is24h)
    val on = alarm.enabled
    // Deletion: the slip cracks into glass shards that fly off while the slip itself sweeps away and fades.
    val death = remember { Animatable(0f) }
    LaunchedEffect(dying) { if (dying) death.animateTo(1f, tween(if (m < 0.05f) 200 else 560)) }
    Pressable(
        onClick,
        modifier
            .fillMaxWidth()
            .heightIn(min = 84.dp)
            .graphicsLayer {
                val d = death.value
                if (d > 0f) {
                    translationX = d * d * size.width * 0.7f * m
                    rotationZ = d * 7f * m
                    alpha = (1f - d * 1.15f).coerceIn(0f, 1f)
                }
            }
            .drawWithContent {
                drawContent()
                val d = death.value
                if (d > 0f && m >= 0.05f) shatter(ui.accent, ui.ink, d, alarm.id)
            },
        label = "Alarm $time $ampm, ${Format.days(alarm.days)}",
        fxRadius = 22.dp,
    ) { p ->
        Box(Modifier.matchParentSize().glass(ui, 22.dp, p, selected = false, fillBoost = if (on) 0.04f else 0f))
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).graphicsLayer { alpha = if (on) 1f else 0.5f }) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Numerals(time, 34.sp, color = ui.ink)
                    if (ampm.isNotEmpty()) {
                        Spacer(Modifier.width(6.dp))
                        Caps(ampm, Modifier.padding(bottom = 7.dp), size = 10.sp, color = ui.inkDim)
                    }
                    if (alarm.label.isNotBlank()) {
                        Spacer(Modifier.width(14.dp))
                        Body(alarm.label, Modifier.padding(bottom = 6.dp).weight(1f, fill = false), size = 14.sp, color = ui.inkDim, maxLines = 1)
                    }
                }
                Spacer(Modifier.height(6.dp))
                DayDots(alarm.days)
            }
            JewelToggle(
                checked = on,
                onChange = { v ->
                    AlarmRepository.setEnabled(alarm.id, v)
                    if (v) Fx.burst(BurstKind.ALARM_SET, strength = 0.5f)
                },
                label = "Alarm on",
            )
        }
    }
}

/** M T W T F S S with the chosen days lit; "once" alarms show the word instead. */
@Composable
private fun DayDots(mask: Int) {
    val ui = LocalUi.current
    if (mask and 0x7F == 0) {
        Caps("Once", size = 10.sp, tracking = 0.24f)
        return
    }
    Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        Format.dayLetters.forEachIndexed { i, letter ->
            val lit = mask and (1 shl i) != 0
            Caps(letter, size = 10.sp, tracking = 0f, color = if (lit) ui.accent else ui.inkDim.copy(alpha = 0.4f))
        }
    }
}

@Composable
private fun EmptySlip(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val ui = LocalUi.current
    Pressable(onClick, modifier.fillMaxWidth().height(84.dp).cascade(2), label = "Set an alarm", fxRadius = 22.dp) { p ->
        Box(Modifier.matchParentSize().glass(ui, 22.dp, p))
        Row(verticalAlignment = Alignment.CenterVertically) {
            GlyphIcon(Glyph.PLUS, ui.accent, size = 16.dp)
            Spacer(Modifier.width(12.dp))
            Caps("Set an alarm", size = 12.sp, color = ui.ink, tracking = 0.24f)
        }
    }
}

/** Slips dissolve into the scene at the top of the list instead of being cut by a hard edge. */
private fun Modifier.fadeTopEdge(): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val fade = 28.dp.toPx()
        drawRect(
            Brush.verticalGradient(0f to Color.Transparent, fade / size.height to Color.Black, startY = 0f, endY = size.height),
            blendMode = BlendMode.DstIn,
        )
    }

/** A one-line in-theme warning about alarm reliability; tap to fix it in system settings. */
@Composable
private fun ReliabilityNote(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val ui = LocalUi.current
    Pressable(onClick, modifier.fillMaxWidth().height(40.dp).cascade(1), label = text, fxRadius = 20.dp) { p ->
        Box(Modifier.matchParentSize().glass(ui, 20.dp, p, selected = true))
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(6.dp).drawWithContent {
                    drawCircle(ui.accent, size.minDimension / 2f)
                },
            )
            Spacer(Modifier.width(10.dp))
            Caps(text, Modifier.weight(1f), size = 10.sp, color = ui.ink, tracking = 0.14f)
            Caps("Fix", size = 10.sp, color = ui.accent, tracking = 0.24f)
        }
    }
}

/** Glass shards bursting from a deleted slip: deterministic per alarm, flung outward and spinning as they fade. */
private fun DrawScope.shatter(accent: Color, ink: Color, d: Float, seed: Int) {
    var r = (seed * 1103515245 + 12345) and 0x7FFFFFFF
    fun rnd(): Float { r = (r * 1103515245 + 12345) and 0x7FFFFFFF; return (r % 10000) / 10000f }
    val fade = (1f - d).coerceIn(0f, 1f)
    for (i in 0 until 14) {
        val ox = rnd() * size.width
        val oy = rnd() * size.height
        val vx = (rnd() - 0.3f) * size.width * 0.9f
        val vy = (rnd() - 0.5f) * size.height * 2.2f
        val s = (4f + rnd() * 10f) * density
        val c = Offset(ox + vx * d, oy + vy * d + 60f * density * d * d)
        rotate(rnd() * 360f + d * 400f, c) {
            drawRect(
                (if (i % 3 == 0) ink else accent).copy(alpha = 0.7f * fade),
                topLeft = Offset(c.x - s / 2f, c.y - s / 3f), size = Size(s, s * 0.66f),
            )
        }
    }
}
