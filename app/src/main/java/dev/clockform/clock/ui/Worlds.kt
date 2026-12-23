package dev.clockform.clock.ui

import dev.clockform.clock.core.AutoStyle
import dev.clockform.clock.core.Settings
import dev.clockform.clock.core.SettingsStore
import dev.clockform.clock.core.StyleId
import dev.clockform.clock.styles.Styles
import java.time.LocalDateTime

/** Which world it is time for. */
object Worlds {
    private fun day(t: LocalDateTime) = t.hour in 7..18

    /** Chosen by hand, a new one every day, or one for the day and one for the night. */
    fun now(s: Settings, t: LocalDateTime = LocalDateTime.now()): StyleId = when (s.auto) {
        AutoStyle.OFF -> s.style
        AutoStyle.DAILY -> { val r = ring(s); r[Math.floorMod(t.toLocalDate().toEpochDay() * 7L, r.size.toLong()).toInt().let { if (r.size % 7 == 0) Math.floorMod(t.toLocalDate().toEpochDay(), r.size.toLong()).toInt() else it }] }
        AutoStyle.DAY_NIGHT -> if (day(t)) s.dayStyle else s.nightStyle
    }

    /** The worlds a swipe leads through: the favourites, if there are at least two, else all of them. */
    fun ring(s: Settings): List<StyleId> {
        val all = Styles.all.map { it.id }
        val f = all.filter { it in s.favourites }
        return if (f.size >= 2) f else all
    }

    /** A world chosen by hand: with day and night it becomes the one for this half of the day, otherwise it stays. */
    fun pick(style: StyleId) = SettingsStore.update { s ->
        when (s.auto) {
            AutoStyle.OFF -> s.copy(style = style)
            AutoStyle.DAILY -> s.copy(style = style, auto = AutoStyle.OFF)
            AutoStyle.DAY_NIGHT -> if (day(LocalDateTime.now())) s.copy(style = style, dayStyle = style) else s.copy(style = style, nightStyle = style)
        }
    }

    fun favourite(style: StyleId) = SettingsStore.update { it.copy(favourites = if (style in it.favourites) it.favourites - style else it.favourites + style) }
}
