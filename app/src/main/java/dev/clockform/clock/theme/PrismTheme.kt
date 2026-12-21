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
 * Prism: the one light world. Sunlit white marble, a cut-crystal prism on a brass sundial, spectral fans and
 * suncatcher rainbows; numerals are cut-glass blocks. Shader: assets/shaders/themes/prism.frag.
 * Scene values are kept low (sunlit marble ~1.0) and lifted by exposure, so only speculars and caustics bloom.
 */
object PrismTheme {
    val spec: ThemeSpec = ThemeSpec(
        id = ThemeId.PRISM,
        title = "Prism",
        tagline = "Daylight, split into colour.",
        fragmentAsset = "shaders/themes/prism.frag",
        font = FontSpec(family = "serif", weight = 500, tracking = 0.03f, tabular = true),
        numeralMotion = NumeralMotion.MORPH,
        heroScale = 0.27f,
        heroY = 0.44f,
        particles = ParticleStyle(
            kind = ParticleKind.DUST,
            count = 260,
            colorA = floatArrayOf(2.4f, 1.85f, 1.1f),
            colorB = floatArrayOf(0.9f, 1.5f, 2.6f),
            size = 1.6f,
            speed = 6f,
            gravity = 0f,
            additive = true,
            burstKind = ParticleKind.SPARKS,
            burstCount = 420,
        ),
        post = PostFx(
            exposure = 2.2f,
            bloomStrength = 0.32f,
            bloomThreshold = 1.7f,
            bloomRadius = 0.55f,
            vignette = 0.08f,
            grain = 0.018f,
            chromaticAberration = 0.08f,
            saturation = 1.06f,
            shadowTint = floatArrayOf(0.004f, 0.005f, 0.008f),
        ),
        ui = UiPalette(
            ink = 0xFF1B1F2AL,
            inkDim = 0xFF6A7180L,
            accent = 0xFF1F4FD8L,
            glass = 0xCCFFFFFFL,
            glassEdge = 0xCCC9CED8L,
        ),
    )
}
