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
 * Grand Complication: a watch movement seen in macro under sapphire. The numerals are diamond-cut applied gold
 * (rose gold on the alarm, white gold on the chronograph) that roll like a date disc; warm dust drifts in the key
 * light's beams and bursts throw sparks.
 */
object OrreryTheme {
    val spec = ThemeSpec(
        id = ThemeId.ORRERY,
        title = "Grand Complication",
        tagline = "Brass, sapphire and ruby, ticking at four beats a second",
        fragmentAsset = "shaders/themes/orrery.frag",
        // a regular-weight serif: strokes wide enough for the bevelled, faceted applied-index look
        font = FontSpec(family = "serif", weight = 400, tracking = 0.02f, tabular = true),
        numeralMotion = NumeralMotion.ROLL,
        heroScale = 0.17f,   // numerals + seconds sit inside the dial's content area (0.86 R) with room to breathe
        heroY = 0.40f,
        particles = ParticleStyle(
            kind = ParticleKind.DUST,
            count = 240,
            colorA = floatArrayOf(1.60f, 1.15f, 0.60f),
            colorB = floatArrayOf(0.95f, 0.78f, 0.50f),
            size = 2.2f,
            speed = 5f,
            gravity = -0.6f,
            additive = true,
            burstKind = ParticleKind.SPARKS,
            burstCount = 520,
        ),
        post = PostFx(
            exposure = 1.05f,
            bloomStrength = 0.55f,
            bloomThreshold = 1.0f,
            bloomRadius = 0.65f,
            vignette = 0.42f,
            grain = 0.035f,
            chromaticAberration = 0.12f,
            saturation = 1.05f,
            shadowTint = floatArrayOf(0.006f, 0.0045f, 0.003f),
        ),
        ui = UiPalette(
            ink = 0xFFF1E4C8,
            inkDim = 0x99D9C7A3,
            accent = 0xFFD9A441,
            glass = 0x661A140E,
            glassEdge = 0x55E8D3A6,
        ),
    )
}
