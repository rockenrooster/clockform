package dev.clockform.clock.theme

import dev.clockform.clock.core.ThemeId
import dev.clockform.clock.core.ThemeSpec

/** The registry. Each theme lives in its own file (<Name>Theme.kt) with its shader in assets/shaders/themes/. */
object Themes {
    val all: List<ThemeSpec> by lazy { ThemeId.entries.map { spec(it) } }

    fun spec(id: ThemeId): ThemeSpec = when (id) {
        ThemeId.ORRERY -> OrreryTheme.spec
        ThemeId.NEBULA -> NebulaTheme.spec
        ThemeId.ABYSS -> AbyssTheme.spec
        ThemeId.NEON_RAIN -> NeonRainTheme.spec
        ThemeId.PRISM -> PrismTheme.spec
        ThemeId.FORGE -> ForgeTheme.spec
    }
}
