package dev.clockform.clock.styles

import dev.clockform.clock.core.StyleId

/** Colours a world lends to its controls and its loading scene. ARGB. */
class Palette(
    /** The world's ground: darkest for dark worlds, paper or wall for light ones. */
    val base: Long,
    val accent: Long,
    val ink: Long,
    /** Secondary text. */
    val dim: Long,
    /** Panels over the scene. */
    val panel: Long,
    val edge: Long,
    /** Text and icons on the accent colour. */
    val onAccent: Long,
)

/** What a world's controls are made of. */
enum class Skin { GLASS, METAL, INK, FLAP, POSTER, NEON, PAPER, CLAY }

/** The system font for a world's labels. */
class LabelFont(val family: String, val weight: Int, val tracking: Float, val caps: Boolean = true, val italic: Boolean = false)

/** One world, as far as Kotlin is concerned; how it looks is in assets/shaders/styles. */
class Style(
    val id: StyleId,
    val title: String,
    val line: String,
    val light: Boolean,
    val skin: Skin,
    val label: LabelFont,
    val colors: Palette,
    /** Colour and strength of the halo (dark worlds) or shadow (light worlds) behind labels; strength in the alpha byte. */
    val labelHalo: Long,
    /** Bakes a new scene every day. */
    val daily: Boolean = false,
    /** For a world that keeps the real hour: its colours after sunset. */
    val night: Palette? = null,
    val nightHalo: Long = labelHalo,
    /** Its numerals include small ones (seconds, hundredths); if not, the stopwatch page writes the hundredths. */
    val fractions: Boolean = true,
) {
    fun isNight(hour: Float): Boolean = night != null && (hour < 7.4f || hour >= 18.5f)
    fun colorsAt(hour: Float): Palette = if (isNight(hour)) night!! else colors
    fun lightAt(hour: Float): Boolean = light && !isNight(hour)
    fun haloAt(hour: Float): Long = if (isNight(hour)) nightHalo else labelHalo
    val file: String get() = "shaders/styles/${id.name.lowercase()}.glsl"
}
