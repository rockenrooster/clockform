package dev.clockform.clock.ui

import android.os.SystemClock
import dev.clockform.clock.audio.Feedback
import dev.clockform.clock.core.Cue
import dev.clockform.clock.core.Pulse
import dev.clockform.clock.core.SceneState

/**
 * The interface's one door to sound, touch and the world behind it, so that what is heard, felt and seen always
 * happens together. Main thread.
 */
object Fx {
    /** The scene in front and its width in px (for stereo position). */
    var scene: SceneState? = null
    var width = 1f
    private var lastDetent = 0L

    fun panAt(x: Float): Float = if (x.isNaN()) 0f else ((x / width) * 2f - 1f).coerceIn(-1f, 1f) * 0.6f

    fun cue(cue: Cue, strength: Float = 1f, pan: Float = 0f) = Feedback.cue(cue, strength, pan.coerceIn(-1f, 1f))

    /** Detents follow each other fast under a flick; they must not smear into noise. */
    fun detent(major: Boolean, strength: Float = 1f, pan: Float = 0f) {
        val now = SystemClock.uptimeMillis()
        if (now - lastDetent < if (major) 12L else 24L) return
        lastDetent = now
        cue(if (major) Cue.DETENT_MAJOR else Cue.DETENT, strength, pan)
    }

    fun pulse(kind: Pulse, x: Float = Float.NaN, y: Float = Float.NaN, strength: Float = 1f) { scene?.pulse(kind, x, y, strength) }

    fun moment(cue: Cue, kind: Pulse, x: Float = Float.NaN, y: Float = Float.NaN, strength: Float = 1f) {
        cue(cue, strength.coerceIn(0f, 1f), panAt(x))
        pulse(kind, x, y, strength)
    }
}
