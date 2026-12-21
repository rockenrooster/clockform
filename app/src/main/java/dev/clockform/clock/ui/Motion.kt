package dev.clockform.clock.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import kotlinx.coroutines.delay

// The choreography layer: every entrance, exit and flourish scales with Settings.motion
// (0 = reduced motion: plain short fades, no travel, no overshoot).

/** Settings.motion, 0..1. */
val LocalMotion = compositionLocalOf { 1f }

private val ALWAYS = mutableStateOf(true)

/**
 * Whether the surrounding stage is "present": the mode layer is the current mode, the panel is open. Elements
 * using [cascade] fly in when it turns true and fly out (in reverse order) when it turns false.
 */
val LocalPresence = compositionLocalOf<State<Boolean>> { ALWAYS }

@Composable
fun ProvidePresence(present: State<Boolean>, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalPresence provides present, content = content)
}

/**
 * Staggered entrance/exit: alpha + rise + scale + a few degrees of spin, springing in with overshoot after
 * [index] × 55 ms; out in reverse (later indices leave first). Layer-only, so hit targets never move in layout.
 */
@Composable
fun Modifier.cascade(index: Int, from: Float = 1f): Modifier {
    val m = LocalMotion.current
    val present = LocalPresence.current.value
    val a = remember { Animatable(0f) }
    LaunchedEffect(present, m) {
        if (present) {
            if (m < 0.05f) {
                a.animateTo(1f, tween(160))
            } else {
                delay((index.coerceIn(0, 14) * 55f * m).toLong())
                a.animateTo(1f, spring(dampingRatio = 0.58f, stiffness = 240f))
            }
        } else {
            if (m >= 0.05f) delay(((12 - index).coerceIn(0, 12) * 16f * m).toLong())
            a.animateTo(0f, tween(if (m < 0.05f) 120 else 170))
        }
    }
    return this.graphicsLayer {
        val v = a.value
        alpha = v.coerceIn(0f, 1f)
        if (m >= 0.05f) {
            val inv = 1f - v
            translationY = inv * 30.dp.toPx() * m * from
            val s = 1f - inv * 0.16f * m
            scaleX = s; scaleY = s
            rotationZ = inv * -5f * m * from
        }
    }
}

/** Wraps content that has no modifier parameter in a cascading box. */
@Composable
fun Stagger(index: Int, content: @Composable () -> Unit) {
    Box(Modifier.cascade(index)) { content() }
}

/** Glass shards bursting from a deleted slip: deterministic per alarm, flung outward and spinning as they fade. */
internal fun DrawScope.shatter(accent: Color, ink: Color, d: Float, seed: Int) {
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
