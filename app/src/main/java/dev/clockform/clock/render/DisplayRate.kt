package dev.clockform.clock.render

import android.app.Activity
import android.os.PowerManager
import android.view.Display
import dev.clockform.clock.core.SceneBus
import kotlin.math.abs
import kotlin.math.roundToInt

/** Picks the display mode with the highest refresh rate at the current resolution, honouring the fps cap. */
object DisplayRate {
    /** Call in onCreate and again when the fps setting changes. */
    fun apply(activity: Activity) {
        val display = try { activity.display } catch (t: Throwable) { null } ?: return
        val power = activity.getSystemService(PowerManager::class.java)
        var cap = SceneBus.fpsCap
        if (power?.isPowerSaveMode == true) cap = if (cap <= 0) 60 else minOf(cap, 60)
        val mode = pickMode(display, cap) ?: return
        val window = activity.window ?: return
        val lp = window.attributes
        if (lp.preferredDisplayModeId != mode.modeId) {
            lp.preferredDisplayModeId = mode.modeId
            window.attributes = lp
        }
    }

    /** The highest refresh rate available at the display's current resolution (0 if unknown). */
    internal fun maxRefresh(display: Display?): Float {
        if (display == null) return 0f
        var best = 0f
        for (m in sameSize(display)) if (m.refreshRate > best) best = m.refreshRate
        return best
    }

    private fun sameSize(display: Display): List<Display.Mode> {
        val cur = display.mode
        return display.supportedModes.filter { it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight }
    }

    private fun pickMode(display: Display, cap: Int): Display.Mode? {
        val modes = sameSize(display)
        if (modes.isEmpty()) return null
        val highest = modes.maxByOrNull { it.refreshRate }
        if (cap <= 0) return highest
        // The slowest mode that is an integer multiple of the cap (60 for a 60 cap, 120 for a 30 cap without 30/60...).
        return modes.filter { it.refreshRate >= cap - 0.5f }
            .filter { val r = it.refreshRate / cap; abs(r - r.roundToInt()) < 0.05f }
            .minByOrNull { it.refreshRate } ?: highest
    }
}
