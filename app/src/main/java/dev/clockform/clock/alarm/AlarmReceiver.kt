package dev.clockform.clock.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Not exported. Receives the AlarmManager fires (alarm, timer) and every notification action. All work is short
 * and synchronous (state files are tiny), so no goAsync. Direct-boot aware: touches device-protected storage only.
 */
class AlarmReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_FIRE_ALARM = "dev.clockform.clock.alarm.action.FIRE_ALARM"
        const val ACTION_FIRE_DAWN = "dev.clockform.clock.alarm.action.FIRE_DAWN"
        const val ACTION_FIRE_TIMER = "dev.clockform.clock.alarm.action.FIRE_TIMER"
        const val ACTION_RING_DISMISS = "dev.clockform.clock.alarm.action.RING_DISMISS"
        /** Alarm: snooze. Timer: +1 minute. */
        const val ACTION_RING_SNOOZE = "dev.clockform.clock.alarm.action.RING_SNOOZE"
        const val ACTION_CANCEL_SNOOZE = "dev.clockform.clock.alarm.action.CANCEL_SNOOZE"
        const val ACTION_TIMER_PAUSE = "dev.clockform.clock.alarm.action.TIMER_PAUSE"
        const val ACTION_TIMER_RESUME = "dev.clockform.clock.alarm.action.TIMER_RESUME"
        const val ACTION_TIMER_RESET = "dev.clockform.clock.alarm.action.TIMER_RESET"
        const val ACTION_TIMER_ADD_MINUTE = "dev.clockform.clock.alarm.action.TIMER_ADD_MINUTE"
        const val ACTION_STOPWATCH_START = "dev.clockform.clock.alarm.action.STOPWATCH_START"
        const val ACTION_STOPWATCH_PAUSE = "dev.clockform.clock.alarm.action.STOPWATCH_PAUSE"
        const val ACTION_STOPWATCH_LAP = "dev.clockform.clock.alarm.action.STOPWATCH_LAP"
        const val ACTION_STOPWATCH_RESET = "dev.clockform.clock.alarm.action.STOPWATCH_RESET"
        const val EXTRA_ALARM_ID = "dev.clockform.clock.alarm.extra.ALARM_ID"
        /** Which timer a timer action acts on; absent = the focused timer. */
        const val EXTRA_TIMER_ID = "dev.clockform.clock.alarm.extra.TIMER_ID"
    }

    override fun onReceive(context: Context, intent: Intent) {
        AlarmRepository.init(context)
        when (intent.action) {
            ACTION_FIRE_ALARM -> AlarmRepository.onAlarmFired(context)
            ACTION_FIRE_DAWN -> AlarmRepository.onDawnFired(context)
            ACTION_FIRE_TIMER -> TimerController.onFired(context)

            ACTION_RING_DISMISS -> {
                val svc = RingService.instance
                if (svc != null) {
                    // With a wake-up task the notification only leads to it.
                    if (svc.needsTask) svc.openScreen() else svc.dismiss()
                } else {
                    // The ring service never started (fallback notification): settle the state directly.
                    if (kindOf(intent) == RingKind.TIMER) TimerController.dismissRung(idsOf(intent))
                    Notifications.cancelRing(context)
                }
            }
            ACTION_RING_SNOOZE -> {
                val svc = RingService.instance
                if (svc != null) {
                    svc.snoozeOrExtend()
                } else {
                    when (kindOf(intent)) {
                        RingKind.TIMER -> TimerController.restartRung(idsOf(intent), 60_000L)
                        RingKind.ALARM -> {
                            val ids = idsOf(intent)
                            val minutes = ids.firstNotNullOfOrNull { AlarmRepository.get(it)?.snoozeMinutes } ?: 9
                            AlarmRepository.snooze(ids, System.currentTimeMillis() + minutes * 60_000L)
                        }
                        else -> Unit
                    }
                    Notifications.cancelRing(context)
                }
            }
            ACTION_CANCEL_SNOOZE -> {
                val id = intent.getIntExtra(EXTRA_ALARM_ID, 0)
                if (id != 0) AlarmRepository.cancelSnooze(id)
            }

            ACTION_TIMER_PAUSE -> TimerController.pause(timerIdOf(intent))
            ACTION_TIMER_RESUME -> TimerController.resume(timerIdOf(intent))
            ACTION_TIMER_RESET -> TimerController.reset(timerIdOf(intent))
            ACTION_TIMER_ADD_MINUTE -> TimerController.addMs(60_000L, timerIdOf(intent))

            ACTION_STOPWATCH_START -> StopwatchController.start()
            ACTION_STOPWATCH_PAUSE -> StopwatchController.pause()
            ACTION_STOPWATCH_LAP -> StopwatchController.lap()
            ACTION_STOPWATCH_RESET -> StopwatchController.reset()

            else -> Log.w(TAG, "unknown action ${intent.action}")
        }
    }

    private fun idsOf(intent: Intent): List<Int> =
        intent.getIntArrayExtra(RingService.EXTRA_IDS)?.toList().orEmpty()

    private fun timerIdOf(intent: Intent): Int =
        intent.getIntExtra(EXTRA_TIMER_ID, 0).takeIf { it != 0 } ?: TimerController.focusedId.value

    private fun kindOf(intent: Intent): RingKind? =
        RingKind.entries.firstOrNull { it.name == intent.getStringExtra(RingService.EXTRA_KIND) }
}
