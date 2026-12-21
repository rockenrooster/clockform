package dev.clockform.clock.ui

import android.os.SystemClock
import dev.clockform.clock.audio.Feedback
import dev.clockform.clock.core.BurstKind
import dev.clockform.clock.core.Cue
import dev.clockform.clock.core.SceneBus
import dev.clockform.clock.core.SceneEvent

/**
 * The UI's single door to sound + haptics + scene impulses. Every interaction goes through here so that the
 * audible, tactile and visual halves of a moment always fire together.
 */
object Fx {
    /** Surface width in px, kept current by the stage, for stereo pan from touch x. */
    @Volatile var surfaceWidth: Float = 1f

    private var lastDetentAt = 0L

    fun cue(cue: Cue, intensity: Float = 1f, pan: Float = 0f) {
        Feedback.cue(cue, intensity, pan.coerceIn(-1f, 1f))
    }

    /** Detents fire fast under a flick; keep them from smearing into noise (and from flooding the vibrator). */
    fun detent(major: Boolean, intensity: Float = 1f, pan: Float = 0f) {
        val now = SystemClock.uptimeMillis()
        if (!major && now - lastDetentAt < 22L) return
        lastDetentAt = now
        cue(if (major) Cue.DETENT_MAJOR else Cue.DETENT, intensity, pan)
    }

    fun burst(kind: BurstKind, x: Float = Float.NaN, y: Float = Float.NaN, strength: Float = 1f) {
        SceneBus.post(SceneEvent.Burst(kind, x, y, strength))
    }

    /** Cue and burst together; the cue is panned to where the burst happens. */
    fun moment(cue: Cue, kind: BurstKind, x: Float = Float.NaN, y: Float = Float.NaN, strength: Float = 1f) {
        cue(cue, strength.coerceIn(0f, 1f), panAt(x))
        burst(kind, x, y, strength)
    }

    fun panAt(x: Float): Float = if (x.isNaN()) 0f else ((x / surfaceWidth) * 2f - 1f).coerceIn(-1f, 1f) * 0.6f
}
