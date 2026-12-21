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
 * Forge: black hammered iron and soot, seams of molten metal creeping through it, a coal hearth under bellows, a
 * crucible (timer), a grinding wheel throwing sparks (stopwatch), a cold forge that ignites (alarm). The numerals are
 * cast in liquid steel: white-hot cores, orange flanks, a dark crust; they melt and recast (MORPH) on every change.
 * Shader: assets/shaders/themes/forge.frag.
 */
object ForgeTheme {
    val spec = ThemeSpec(
        id = ThemeId.FORGE,
        title = "Forge",
        tagline = "Black iron, white-hot steel, and sparks off the wheel",
        fragmentAsset = "shaders/themes/forge.frag",
        // heavy condensed figures: strokes wide enough for the white-hot core to crusted edge ramp
        font = FontSpec(family = "sans-serif-condensed", weight = 700, tracking = 0.03f, tabular = true),
        numeralMotion = NumeralMotion.MORPH,
        heroScale = 0.30f,
        heroY = 0.40f,
        particles = ParticleStyle(
            kind = ParticleKind.SPARKS,
            count = 150,
            colorA = floatArrayOf(4.0f, 1.7f, 0.42f),
            colorB = floatArrayOf(2.2f, 0.55f, 0.10f),
            size = 2.0f,
            speed = 42f,
            gravity = -14f,
            additive = true,
            burstKind = ParticleKind.SPARKS,
            burstCount = 640,
        ),
        post = PostFx(
            exposure = 1.0f,
            bloomStrength = 0.48f,
            bloomThreshold = 1.0f,
            bloomRadius = 0.5f,
            vignette = 0.45f,
            grain = 0.035f,
            chromaticAberration = 0.08f,
            saturation = 1.08f,
            shadowTint = floatArrayOf(0.002f, 0.0025f, 0.004f),
        ),
        ui = UiPalette(
            ink = 0xFFF6E8D8,
            inkDim = 0x99CDB8A2,
            accent = 0xFFFF8A2A,
            glass = 0x800C0A0A,
            glassEdge = 0x55FFA060,
        ),
    )
}
