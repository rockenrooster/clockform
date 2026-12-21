package dev.clockform.clock.core

// What a theme hands the engine besides its fragment shader. See docs/ARCHITECTURE.md "Themes".

/** How a numeral changes to the next. The engine animates per glyph and writes the phase into the text layer. */
enum class NumeralMotion {
    /** Odometer: old digit rolls up and out, new one rolls in from below, with spring overshoot. */
    ROLL,
    /** Split-flap / mechanical drop: top half folds down. */
    FLIP,
    /** Old digit dissolves (noise threshold on its SDF), new one condenses in. */
    DISSOLVE,
    /** SDF morph: old and new distance fields blend through a soft, bloomy midpoint. */
    MORPH,
    /** Horizontal slice displacement and RGB split for a few frames. */
    GLITCH,
}

/** A system font (no font files are bundled). family: "sans-serif-thin", "sans-serif-light", "serif", "monospace", "sans-serif-condensed" ... */
data class FontSpec(
    val family: String,
    val weight: Int = 300,
    val italic: Boolean = false,
    /** Extra letter spacing in em. */
    val tracking: Float = 0f,
    /** Tabular figures (font-feature-settings "tnum") so digits do not jitter. */
    val tabular: Boolean = true,
)

enum class ParticleKind {
    /** Slow drifting motes catching light. */
    DUST,
    /** Fast short-lived embers with gravity, for bursts. */
    SPARKS,
    /** Streaks falling with slight wind; splash on the bottom edge. */
    RAIN,
    /** Rising, wobbling, refracting spheres. */
    BUBBLES,
    /** Twinkling points with parallax depth. */
    STARS,
}

data class ParticleStyle(
    val kind: ParticleKind,
    /** Ambient particle count at ULTRA; the engine scales it down per quality (LOW = 1/8). */
    val count: Int,
    /** Linear HDR colours (may exceed 1 for bloom). Particles pick between A and B. */
    val colorA: FloatArray,
    val colorB: FloatArray,
    /** Size in dp at depth 1. */
    val size: Float,
    val speed: Float,
    /** dp/s^2, positive pulls down. */
    val gravity: Float = 0f,
    val additive: Boolean = true,
    /** The kind used for event bursts (completion, lap ...). */
    val burstKind: ParticleKind = ParticleKind.SPARKS,
    val burstCount: Int = 600,
)

data class PostFx(
    val exposure: Float = 1f,
    val bloomStrength: Float = 0.6f,
    /** Luminance where bloom starts (soft knee). */
    val bloomThreshold: Float = 1f,
    /** 0..1, how far the bloom spreads (weights of the lower mips). */
    val bloomRadius: Float = 0.7f,
    val vignette: Float = 0.35f,
    val grain: Float = 0.04f,
    val chromaticAberration: Float = 0f,
    /** Saturation multiplier after tone mapping. */
    val saturation: Float = 1f,
    /** Lift applied to shadows, linear RGB. */
    val shadowTint: FloatArray = floatArrayOf(0f, 0f, 0f),
)

/** Colours the Compose overlay uses so its controls belong to the theme. ARGB longs. */
data class UiPalette(
    val ink: Long,
    val inkDim: Long,
    val accent: Long,
    val glass: Long,
    val glassEdge: Long,
)

data class ThemeSpec(
    val id: ThemeId,
    val title: String,
    val tagline: String,
    /** Asset path of the scene fragment shader, e.g. "shaders/themes/orrery.frag". */
    val fragmentAsset: String,
    val font: FontSpec,
    val numeralMotion: NumeralMotion,
    /** Hero numeral cap height as a fraction of the shorter screen side. */
    val heroScale: Float = 0.30f,
    /** Vertical centre of the hero numerals, 0 = top, 1 = bottom. */
    val heroY: Float = 0.42f,
    val particles: ParticleStyle,
    val post: PostFx,
    val ui: UiPalette,
)
