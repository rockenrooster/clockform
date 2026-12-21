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
