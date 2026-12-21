package dev.clockform.clock.theme

import dev.clockform.clock.core.FontSpec
import dev.clockform.clock.core.NumeralMotion
import dev.clockform.clock.core.ParticleKind
import dev.clockform.clock.core.ParticleStyle
import dev.clockform.clock.core.PostFx
import dev.clockform.clock.core.ThemeId
import dev.clockform.clock.core.ThemeSpec
import dev.clockform.clock.core.UiPalette

/**
 * Abyss: under the sea. Caustics, god rays through a rippling surface, wavelength-dependent absorption,
 * bioluminescent jellies and plankton, liquid-glass numerals. Shader: assets/shaders/themes/abyss.frag.
 */
object AbyssTheme {
    val spec = ThemeSpec(
        id = ThemeId.ABYSS,
        title = "Abyss",
        tagline = "Light falls slowly here.",
        fragmentAsset = "shaders/themes/abyss.frag",
        font = FontSpec(family = "sans-serif-light", weight = 300, tracking = 0.02f),
        numeralMotion = NumeralMotion.DISSOLVE,
        heroScale = 0.28f,
        heroY = 0.42f,
        particles = ParticleStyle(
            kind = ParticleKind.BUBBLES,
            count = 70,
            colorA = floatArrayOf(0.55f, 0.85f, 1.0f),
            colorB = floatArrayOf(0.35f, 1.05f, 1.25f),
            size = 6f,
            speed = 28f,
            gravity = -14f,
            additive = true,
            burstKind = ParticleKind.BUBBLES,
            burstCount = 90,
        ),
        post = PostFx(
            exposure = 1.0f,
            bloomStrength = 0.55f,
            bloomThreshold = 1.1f,
            bloomRadius = 0.8f,
            vignette = 0.38f,
            grain = 0.03f,
            chromaticAberration = 0.15f,
            saturation = 1.05f,
            shadowTint = floatArrayOf(0.0f, 0.006f, 0.014f),
        ),
        ui = UiPalette(
            ink = 0xFFE6F7FF,
            inkDim = 0x99A8CFE0,
            accent = 0xFF4FE3E0,
            glass = 0x6608202E,
            glassEdge = 0x5580E0F0,
        ),
    )
}
