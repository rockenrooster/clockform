package dev.clockform.clock.audio

import dev.clockform.clock.core.Cue
import dev.clockform.clock.haptics.Haptics

/**
 * Sound + haptic together. The haptic is delayed by the measured audio output latency (minus the actuator's own
 * spin-up) so the click is felt exactly when it is heard. UI code calls this, not Sound/Haptics directly.
 */
object Feedback {
    private const val ACTUATOR_LAG_MS = 10f

    fun cue(cue: Cue, intensity: Float = 1f, pan: Float = 0f) {
        val audible = Sound.playInternal(cue, intensity, pan)
        val delay = if (audible) (Sound.outputLatencyMs() - ACTUATOR_LAG_MS).toInt().coerceIn(0, 200) else 0
        Haptics.playDelayed(cue, intensity, delay)
    }
}
