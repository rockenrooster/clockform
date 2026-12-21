package dev.clockform.clock.theme

import dev.clockform.clock.core.FontSpec
import dev.clockform.clock.core.NumeralMotion
import dev.clockform.clock.core.ParticleKind
import dev.clockform.clock.core.ParticleStyle
import dev.clockform.clock.core.PostFx
import dev.clockform.clock.core.ThemeId
import dev.clockform.clock.core.ThemeSpec
import dev.clockform.clock.core.UiPalette

/** Night Glass: a rain-streaked window over a neon city; the numerals are neon tubes hung behind the glass. */
object NeonRainTheme {
    val spec: ThemeSpec = ThemeSpec(
        id = ThemeId.NEON_RAIN,
        title = "Night Glass",
        tagline = "Neon through rain on the window",
        fragmentAsset = "shaders/themes/neon_rain.frag",
        font = FontSpec(family = "sans-serif-condensed", weight = 300, tracking = 0.04f, tabular = true),
        numeralMotion = NumeralMotion.GLITCH,
        heroScale = 0.30f,
        heroY = 0.40f,
        particles = ParticleStyle(
            kind = ParticleKind.RAIN,
            count = 700,
            colorA = floatArrayOf(0.45f, 0.55f, 0.85f),
            colorB = floatArrayOf(0.95f, 0.30f, 0.70f),
            size = 1.2f,
            speed = 900f,
            gravity = 0f,
            additive = true,
            burstKind = ParticleKind.SPARKS,
            burstCount = 500,
        ),
        post = PostFx(
            exposure = 1.0f,
            bloomStrength = 0.85f,
            bloomThreshold = 0.9f,
            bloomRadius = 0.8f,
            vignette = 0.45f,
            grain = 0.05f,
            chromaticAberration = 0.45f,
            saturation = 1.1f,
            shadowTint = floatArrayOf(0.004f, 0.002f, 0.010f),
        ),
        ui = UiPalette(
            ink = 0xFFF6EEFFL,
            inkDim = 0xA0B9AEDBL,
            accent = 0xFFFF2E88L,
            glass = 0x66100A1EL,
            glassEdge = 0x80FF5AAEL,
        ),
    )
}
