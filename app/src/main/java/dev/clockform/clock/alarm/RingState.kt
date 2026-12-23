package dev.clockform.clock.alarm

import dev.clockform.clock.core.Alarm
import dev.clockform.clock.core.AlarmTone
import dev.clockform.clock.core.StyleId
import dev.clockform.clock.core.WakeTask
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** DAWN: the silent light before an alarm. */
enum class RingKind { ALARM, TIMER, DAWN }

/** One thing ringing: one or more alarms that fired together, or the timer. */
data class RingSession(
    /** Unique per fire; guards against starting the same ring twice. */
    val token: Long,
    val kind: RingKind,
    /** The alarms ringing (empty for timers). */
    val alarms: List<Alarm>,
    /** Label, or "Alarm" / "Timer". */
    val title: String,
    /** The alarm's time ("7:00") or the timer's length ("5:00 timer"). */
    val subtitle: String,
    /** Wall-clock minute shown by the scene while ringing, -1 = none (timer). */
    val minuteOfDay: Int,
    val tone: AlarmTone,
    val rampSeconds: Int,
    val vibrate: Boolean,
    /** The world to wake up in. */
    val style: StyleId,
    /** elapsedRealtime when it fired. */
    val firedElapsed: Long,
    /** How many times this alarm has been snoozed before this ring (0 = its first ring). */
    val snoozes: Int = 0,
    /** The timers ringing (empty for alarms); several when they ended together. */
    val timerIds: List<Int> = emptyList(),
    val snoozeMinutes: Int = 9,
    val task: WakeTask = WakeTask.NONE,
    /** DAWN: when the light began and when the alarm itself is due, epoch millis. */
    val fromWall: Long = 0L,
    val untilWall: Long = 0L,
)

/**
 * What is ringing right now, for the ring screen (and anyone else who wants to know, e.g. the main screen).
 * Written by [RingService] on the main thread.
 */
object RingState {
    private val _session = MutableStateFlow<RingSession?>(null)
    val session: StateFlow<RingSession?> = _session.asStateFlow()

    @Volatile internal var levelSource: (() -> Float)? = null

    /** Current loudness ramp of the ringing voice, 0..1 (0 when nothing rings). Cheap; call every frame. */
    val level: Float get() = levelSource?.invoke()?.coerceIn(0f, 1f) ?: 0f

    /** Stop the current ring (alarm: done; timer: reset; dawn: already awake). The ring screen has seen to any task. Main thread. */
    fun dismiss() { RingService.instance?.dismiss() }

    /** Alarm: snooze (its own snooze length). Timer: +1 minute. Main thread. */
    fun snooze() { RingService.instance?.snoozeOrExtend() }

    /** Quieter while the wake-up task is being worked at. */
    fun hush(on: Boolean) { RingService.instance?.hush(on) }

    internal fun publish(s: RingSession?) { _session.value = s }

    private val claimed = ArrayDeque<Long>()

    /** True the first time [token] is seen (in this process). */
    internal fun claim(token: Long): Boolean {
        if (token != 0L && claimed.contains(token)) return false
        claimed.addLast(token)
        while (claimed.size > 32) claimed.removeFirst()
        return true
    }
}
