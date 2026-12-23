package dev.clockform.clock.styles

import dev.clockform.clock.core.StyleId
import dev.clockform.clock.core.StyleId.*

/** The sixteen worlds, in gallery order. */
object Styles {
    val all: List<Style> = listOf(
        Style(NEBULA, "Event Horizon", "A black hole bends the stars behind the hour", false, Skin.GLASS,
            LabelFont("sans-serif-light", 300, 0.26f),
            Palette(base = 0xFF05040A, accent = 0xFFFFA45C, ink = 0xFFF6F1FF, dim = 0x99C9C0E0, panel = 0xCC0B0914, edge = 0x33C8B8FF, onAccent = 0xFF1A0B02), 0xCC050308),
        Style(ORRERY, "Grand Complication", "Gold, steel and rubies, wound by hand", false, Skin.METAL,
            LabelFont("serif", 400, 0.20f),
            Palette(base = 0xFF0B0A0C, accent = 0xFFE3B565, ink = 0xFFF7E8C8, dim = 0x99CDB78E, panel = 0xD9100E0D, edge = 0x55E3B565, onAccent = 0xFF221503), 0xAA000000),
        Style(SUMI, "Sumi", "Ink on washi, a new landscape every day", true, Skin.INK,
            LabelFont("serif", 400, 0.16f),
            Palette(base = 0xFFEFE8DA, accent = 0xFFC23A22, ink = 0xFF1B1815, dim = 0xA64A423A, panel = 0xF2F3EDE0, edge = 0x401B1815, onAccent = 0xFFFFF6EC), 0xCCF1EADC, daily = true),
        Style(NEON_RAIN, "Night Glass", "Rain on the window, neon in the street", false, Skin.NEON,
            LabelFont("sans-serif-condensed", 500, 0.22f),
            Palette(base = 0xFF07060F, accent = 0xFFFF4FA0, ink = 0xFFFFE9F6, dim = 0x99D3A9D0, panel = 0xCC0C0816, edge = 0x55FF6CB4, onAccent = 0xFF2A0014), 0xD9090414),
        Style(PAPERCUT, "Papercut", "A paper valley that keeps your hours", true, Skin.PAPER,
            LabelFont("sans-serif-medium", 500, 0.10f),
            Palette(base = 0xFFF3E9DA, accent = 0xFFE8603C, ink = 0xFF2B2A3A, dim = 0xB3565468, panel = 0xFFFBF5EA, edge = 0x1F2B2A3A, onAccent = 0xFFFFF8F0), 0x00000000,
            night = Palette(base = 0xFF1D1A3A, accent = 0xFFFF9C7C, ink = 0xFFFFF2E4, dim = 0xB3DCC9DC, panel = 0xFF2C2853, edge = 0x33FFF2E4, onAccent = 0xFF35142A), nightHalo = 0xAA1D1A3A),
        Style(QUICKSILVER, "Quicksilver", "Mercury in a white room; tilt to pour", true, Skin.CLAY,
            LabelFont("sans-serif", 400, 0.14f),
            Palette(base = 0xFFE4E6EA, accent = 0xFF2F6BFF, ink = 0xFF14161B, dim = 0xA6484D59, panel = 0xF2F3F5F8, edge = 0x1F14161B, onAccent = 0xFFFFFFFF), 0x00000000),
        Style(ABYSS, "Abyss", "Glass numerals sinking with the sun", false, Skin.GLASS,
            LabelFont("sans-serif-light", 300, 0.24f),
            Palette(base = 0xFF021019, accent = 0xFF5CF2E0, ink = 0xFFE6FFFB, dim = 0x99A3D6D6, panel = 0xCC041520, edge = 0x3380F0E8, onAccent = 0xFF00211F), 0x6638D8D0),
        Style(DEPARTURES, "Departures", "The board in an empty terminal", false, Skin.FLAP,
            LabelFont("sans-serif-condensed", 700, 0.16f),
            Palette(base = 0xFF131315, accent = 0xFFFFC72C, ink = 0xFFF4EFE2, dim = 0x99B9B3A4, panel = 0xF2191A1C, edge = 0x26FFFFFF, onAccent = 0xFF1A1300), 0x99000000, fractions = false),
        Style(HANAMI, "Yozakura", "Blossom by lantern light, gone with the wind", false, Skin.PAPER,
            LabelFont("serif", 400, 0.18f),
            Palette(base = 0xFF0E0B1E, accent = 0xFFFF9DBB, ink = 0xFFFFEFF4, dim = 0x99D6B4CB, panel = 0xE6171230, edge = 0x33FFB6CD, onAccent = 0xFF3A0A1C), 0x66FF7FA8),
        Style(CATHODE, "Cathode", "Glowing wire in glass, on walnut", false, Skin.METAL,
            LabelFont("monospace", 400, 0.12f),
            Palette(base = 0xFF0D0705, accent = 0xFFFF8B32, ink = 0xFFFFE2C4, dim = 0x99CFA078, panel = 0xE6140B07, edge = 0x44FF9A4A, onAccent = 0xFF2A0E00), 0x88FF7A20, fractions = false),
        Style(BOREALIS, "Borealis", "The sky dances over a frozen lake", false, Skin.GLASS,
            LabelFont("sans-serif-light", 300, 0.24f),
            Palette(base = 0xFF050B18, accent = 0xFF6BF7B4, ink = 0xFFEAFBFF, dim = 0x99A8C9D8, panel = 0xCC07101F, edge = 0x3392F0D0, onAccent = 0xFF00281A), 0x6650F0B0),
        Style(BAUHAUS, "Bauhaus", "A poster that keeps moving", true, Skin.POSTER,
            LabelFont("sans-serif-black", 900, 0.04f),
            Palette(base = 0xFFEFE6D5, accent = 0xFFD8321F, ink = 0xFF141312, dim = 0xB3413E3A, panel = 0xFFF5EEE0, edge = 0xFF141312, onAccent = 0xFFF8F1E3), 0xE6EFE6D5, fractions = false),
        Style(FORGE, "Forge", "Steel poured, hammered, poured again", false, Skin.METAL,
            LabelFont("sans-serif-condensed", 700, 0.18f),
            Palette(base = 0xFF0A0706, accent = 0xFFFF7A1C, ink = 0xFFFFE8D2, dim = 0x99C7A48A, panel = 0xE6110B09, edge = 0x44FF8A3C, onAccent = 0xFF260C00), 0x99200800),
        Style(PRISM, "Prism", "Sunlight taken apart by cut glass", true, Skin.GLASS,
            LabelFont("sans-serif", 400, 0.20f),
            Palette(base = 0xFFEDEDEB, accent = 0xFF3B56D9, ink = 0xFF1B1F2A, dim = 0xA6535A6B, panel = 0xE6FAFAF8, edge = 0x261B1F2A, onAccent = 0xFFFFFFFF), 0x99F4F4F2),
        Style(KINETIC, "Kinetic", "Three thousand pins, one hour", true, Skin.CLAY,
            LabelFont("sans-serif-medium", 500, 0.12f),
            Palette(base = 0xFFE9DFD3, accent = 0xFFDD5B3A, ink = 0xFF33291F, dim = 0xB36B5C4D, panel = 0xF2F4ECE2, edge = 0x2633291F, onAccent = 0xFFFFF5EE), 0x99F4ECE2, fractions = false),
        Style(ROSACE, "Rose Window", "Sixty panes of light for a minute", false, Skin.GLASS,
            LabelFont("serif", 400, 0.20f),
            Palette(base = 0xFF08070B, accent = 0xFFF2B53D, ink = 0xFFFFF3DC, dim = 0x99CBB894, panel = 0xD90D0B12, edge = 0x40F2B53D, onAccent = 0xFF241600), 0x99000000),
    )

    private val byId = arrayOfNulls<Style>(StyleId.entries.size).also { a -> for (s in all) a[s.id.ordinal] = s }
    fun of(id: StyleId): Style = byId[id.ordinal]!!
}
