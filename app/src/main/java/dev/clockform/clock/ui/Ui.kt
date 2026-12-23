package dev.clockform.clock.ui

import android.graphics.Typeface
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.clockform.clock.engine.Dev
import dev.clockform.clock.styles.Palette
import dev.clockform.clock.styles.Style

/**
 * The world as its controls see it. Colours are read while drawing, never while composing, so the whole interface can
 * change from one world to the next without being composed again; only the typeface and the material switch at once.
 */
@Stable
class Ui(first: Style, hour: Float = 12f) {
    private var colours = first.colorsAt(hour)
    var style by mutableStateOf(first); private set
    var base by mutableStateOf(Color(colours.base)); private set
    var accent by mutableStateOf(Color(colours.accent)); private set
    var ink by mutableStateOf(Color(colours.ink)); private set
    var dim by mutableStateOf(Color(colours.dim)); private set
    var panel by mutableStateOf(Color(colours.panel)); private set
    var edge by mutableStateOf(Color(colours.edge)); private set
    var onAccent by mutableStateOf(Color(colours.onAccent)); private set
    /** 0 = dark world, 1 = light; between the two while changing. */
    var light by mutableFloatStateOf(if (first.lightAt(hour)) 1f else 0f); private set
    var material by mutableStateOf(Material.of(first)); private set
    var font by mutableStateOf(family(first)); private set
    /** 0 = no motion wanted. */
    var motion by mutableFloatStateOf(1f)
    private val t = Animatable(1f)

    val still: Boolean get() = motion < 0.05f

    /** Whether [become] would change anything. */
    fun wears(s: Style, hour: Float, night: Boolean = false) = s.id == style.id && (if (night) NIGHT else s.colorsAt(hour)) === colours

    /** [night]: the bedside, where every world is embers on black. */
    suspend fun become(to: Style, hour: Float, night: Boolean = false) {
        if (wears(to, hour, night)) return
        val from = listOf(base, accent, ink, dim, panel, edge, onAccent)
        val l0 = light; val l1 = if (!night && to.lightAt(hour)) 1f else 0f
        val c = if (night) NIGHT else to.colorsAt(hour); colours = c
        val goal = listOf(c.base, c.accent, c.ink, c.dim, c.panel, c.edge, c.onAccent).map { Color(it) }
        style = to; material = Material.of(to); font = family(to)
        t.snapTo(0f)
        t.animateTo(1f, tween(if (still) 120 else 520)) {
            fun at(i: Int) = lerp(from[i], goal[i], value)
            base = at(0); accent = at(1); ink = at(2); dim = at(3); panel = at(4); edge = at(5); onAccent = at(6)
            light = l0 + (l1 - l0) * value
        }
    }

    /** What lifts text off a scene of any brightness. */
    val halo: Shadow get() = Shadow(base.copy(alpha = if (light > 0.5f) 0.55f else 0.85f), blurRadius = 14f)

    companion object {
        /** The hour the scenes show, with its minutes as a fraction. */
        fun hour(): Float { val now = Dev.wall(); return Math.floorMod(now + java.util.TimeZone.getDefault().getOffset(now), 86_400_000L) / 3_600_000f }

        private val NIGHT = Palette(base = 0xFF0A0503, accent = 0xFFC06A34, ink = 0xFFDFA078, dim = 0x99A0683F, panel = 0xF2170C07, edge = 0x40C06A34, onAccent = 0xFF160803)

        private val families = HashMap<String, FontFamily>()
        fun family(s: Style): FontFamily = families.getOrPut("${s.label.family}/${s.label.weight}") {
            FontFamily(Typeface.create(Typeface.create(s.label.family, Typeface.NORMAL), s.label.weight, false))
        }
    }
}

val LocalUi = staticCompositionLocalOf<Ui> { error("no Ui") }

/** Words in the world's lettering. [color] is read while drawing. */
@Composable
fun Words(
    text: String, modifier: Modifier = Modifier, size: TextUnit = 14.sp, tracking: Float = 1f, caps: Boolean? = null, align: TextAlign = TextAlign.Start,
    lines: Int = 1, halo: Boolean = false, weight: FontWeight? = null, plain: Boolean = false, fit: Boolean = false, color: (Ui) -> Color = { it.ink },
) {
    val ui = LocalUi.current
    val f = ui.style.label
    val upper = caps ?: f.caps
    BasicText(
        if (upper) text.uppercase() else text, modifier,
        style = TextStyle(
            fontFamily = if (plain) FontFamily.SansSerif else ui.font, fontWeight = weight ?: FontWeight.Normal, fontStyle = if (f.italic && !plain) FontStyle.Italic else FontStyle.Normal,
            fontSize = size, letterSpacing = (f.tracking * tracking * if (upper) 0.62f else 0.18f).em, textAlign = align, lineHeight = size * 1.28f,
            shadow = if (halo) ui.halo else null,
        ),
        color = { color(ui) },
        maxLines = lines, overflow = TextOverflow.Ellipsis,
        autoSize = if (fit) TextAutoSize.StepBased(minFontSize = size * 0.6f, maxFontSize = size, stepSize = 0.5.sp) else null,
    )
}
