package dev.clockform.clock.theme

import dev.clockform.clock.core.FontSpec
import dev.clockform.clock.core.NumeralMotion
import dev.clockform.clock.core.ParticleKind
import dev.clockform.clock.core.ParticleStyle
import dev.clockform.clock.core.PostFx
import dev.clockform.clock.core.ThemeId
import dev.clockform.clock.core.ThemeSpec
import dev.clockform.clock.core.UiPalette

/** Event Horizon: deep space, a lensing black hole whose accretion disc carries the seconds, plasma numerals. */
object NebulaTheme {
    val spec: ThemeSpec = ThemeSpec(
        id = ThemeId.NEBULA,
        title = "Event Horizon",
        tagline = "Time bends around a black hole.",
        fragmentAsset = "shaders/themes/nebula.frag",
        font = FontSpec(family = "sans-serif-thin", weight = 100, tracking = 0.02f, tabular = true),
        numeralMotion = NumeralMotion.MORPH,
        heroScale = 0.27f,
        heroY = 0.46f,
        particles = ParticleStyle(
            kind = ParticleKind.STARS,
            count = 700,
            colorA = floatArrayOf(0.85f, 0.92f, 1.45f),
            colorB = floatArrayOf(1.5f, 0.95f, 0.62f),
            size = 1.4f,
            speed = 0.06f,
            gravity = 0f,
            additive = true,
            burstKind = ParticleKind.SPARKS,
            burstCount = 700,
        ),
        post = PostFx(
            exposure = 1.0f,
            bloomStrength = 0.85f,
            bloomThreshold = 0.9f,
            bloomRadius = 0.8f,
            vignette = 0.45f,
            grain = 0.035f,
            chromaticAberration = 0.25f,
            saturation = 1.08f,
            shadowTint = floatArrayOf(0.003f, 0.0025f, 0.01f),
        ),
        ui = UiPalette(
            ink = 0xFFEEEBFFL,
            inkDim = 0x99B4AED6L,
            accent = 0xFFFFB06BL,
            glass = 0x3A120D26L,
            glassEdge = 0x66A58BFFL,
        ),
    )
}
