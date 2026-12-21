package dev.clockform.clock.ui

import android.graphics.Typeface
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.clockform.clock.core.FontSpec
import dev.clockform.clock.core.ThemeSpec

/** Overlay look for the current theme: its UiPalette as Compose colours plus its font family at three weights. */
@Immutable
class Ui(
    val ink: Color,
    val inkDim: Color,
    val accent: Color,
    val glass: Color,
    val glassEdge: Color,
    /** Light, for numerals and titles (the theme's own weight). */
    val display: FontFamily,
    /** Regular, for body text. */
    val body: FontFamily,
    /** Medium, for small-caps labels (thin weights vanish at label size). */
    val label: FontFamily,
    val italic: Boolean,
    /** True for a daylight palette (dark ink on light glass). Decided from the ink's luminance. */
    val light: Boolean = false,
) {
    /** What scrims, plates and panel sheets are made of: deep black for night worlds, warm white for daylight. */
    val scrim: Color get() = if (light) Color(0xFFF6F4EF) else Color.Black

    /** The text halo: a soft dark shadow under light ink, a soft light glow around dark ink. */
    val halo: Shadow get() = if (light) LIGHT_HALO else DARK_HALO

    /** Small caps: generous tracking, medium weight. Pass upper-case text. */
    fun caps(size: TextUnit = 11.sp, color: Color = inkDim, tracking: Float = 0.22f) =
        TextStyle(color = color, fontSize = size, fontFamily = label, letterSpacing = tracking.em, shadow = halo)

    fun text(size: TextUnit = 15.sp, color: Color = ink) =
        TextStyle(color = color, fontSize = size, fontFamily = body, letterSpacing = 0.01.em, shadow = halo)

    fun numerals(size: TextUnit, color: Color = ink) =
        TextStyle(
            color = color, fontSize = size, fontFamily = display, letterSpacing = 0.02.em,
            fontFeatureSettings = "tnum", shadow = halo,
        )
}

val LocalUi = compositionLocalOf<Ui> { error("No Ui provided") }

/**
 * A soft dark halo under all overlay text so small caps stay legible over the brightest scene art (Orrery's
 * polished gold, Neon Rain's signs) without boxing every label.
 */
private val DARK_HALO = Shadow(color = Color.Black.copy(alpha = 0.75f), offset = Offset(0f, 1f), blurRadius = 8f)
private val LIGHT_HALO = Shadow(color = Color.White.copy(alpha = 0.85f), offset = Offset(0f, 0.5f), blurRadius = 9f)

/** A palette is "light" when its ink is dark. */
fun isLightPalette(inkArgb: Long): Boolean = argb(inkArgb).luminance() < 0.4f

fun argb(v: Long): Color = Color(v.toInt())

private class Families(val display: FontFamily, val body: FontFamily, val label: FontFamily)

private fun families(font: FontSpec): Families {
    val base = Typeface.create(font.family, Typeface.NORMAL)
    fun at(weight: Int) = FontFamily(Typeface.create(base, weight.coerceIn(100, 900), font.italic))
    return Families(
        display = at(font.weight.coerceIn(200, 400)),
        body = at(400),
        label = at(500),
    )
}

/** The theme's overlay look, with colours cross-fading when the world changes. */
@Composable
fun rememberUi(spec: ThemeSpec): Ui {
    val fam = remember(spec.font) { families(spec.font) }
    val fade = tween<Color>(durationMillis = 900)
    val ink by animateColorAsState(argb(spec.ui.ink), fade, label = "ink")
    val inkDim by animateColorAsState(argb(spec.ui.inkDim), fade, label = "inkDim")
    val accent by animateColorAsState(argb(spec.ui.accent), fade, label = "accent")
    val glass by animateColorAsState(argb(spec.ui.glass), fade, label = "glass")
    val edge by animateColorAsState(argb(spec.ui.glassEdge), fade, label = "edge")
    return Ui(ink, inkDim, accent, glass, edge, fam.display, fam.body, fam.label, spec.font.italic, isLightPalette(spec.ui.ink))
}

/** Static overlay look for a theme that isn't current (theme gallery cards). */
fun staticUi(spec: ThemeSpec): Ui {
    val fam = families(spec.font)
    return Ui(
        argb(spec.ui.ink), argb(spec.ui.inkDim), argb(spec.ui.accent), argb(spec.ui.glass), argb(spec.ui.glassEdge),
        fam.display, fam.body, fam.label, spec.font.italic, isLightPalette(spec.ui.ink),
    )
}

@Composable
fun Caps(
    text: String,
    modifier: Modifier = Modifier,
    size: TextUnit = 11.sp,
    color: Color = LocalUi.current.inkDim,
    tracking: Float = 0.22f,
    align: TextAlign = TextAlign.Start,
) {
    BasicText(
        text.uppercase(),
        modifier,
        style = LocalUi.current.caps(size, color, tracking).copy(textAlign = align),
        maxLines = 1,
        overflow = TextOverflow.Clip,
    )
}

@Composable
fun Body(
    text: String,
    modifier: Modifier = Modifier,
    size: TextUnit = 15.sp,
    color: Color = LocalUi.current.ink,
    maxLines: Int = Int.MAX_VALUE,
    align: TextAlign = TextAlign.Start,
) {
    BasicText(
        text,
        modifier,
        style = LocalUi.current.text(size, color).copy(textAlign = align),
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
fun Numerals(text: String, size: TextUnit, modifier: Modifier = Modifier, color: Color = LocalUi.current.ink) {
    BasicText(text, modifier, style = LocalUi.current.numerals(size, color), maxLines = 1)
}
