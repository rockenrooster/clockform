package dev.clockform.clock.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.provider.AlarmClock
import android.os.Build
import android.util.Log
import dev.clockform.clock.core.Mode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The only code that talks to AlarmManager. One AlarmManager entry for "the next alarm" (earliest of every
 * enabled alarm and pending snooze) and one for the timer end, each with its own fixed request code, so a
 * reschedule always replaces and never duplicates.
 *
 * Exactness: setAlarmClock (exact, Doze-exempt, shows the system's next-alarm icon, and grants the receiver the
 * foreground-service start exemption). USE_EXACT_ALARM is granted on 33+; on 31/32 SCHEDULE_EXACT_ALARM can be
 * revoked by the user, in which case we fall back to setExactAndAllowWhileIdle (allowed for power-allowlisted
 * apps) and then to setAndAllowWhileIdle (inexact), and report it through [exactAvailable].
 */
object AlarmScheduler {
    // Request codes: every PendingIntent in this package has its own.
    internal const val REQ_ALARM_FIRE = 100
    internal const val REQ_ALARM_SHOW = 101
    internal const val REQ_DAWN_FIRE = 102
    /** The single-timer build's fire request code: only cancelled now (migration). */
    private const val REQ_TIMER_FIRE_LEGACY = 200
    internal const val REQ_TIMER_SHOW = 201
    // Per-timer request codes: base + timer id (ids stay below TimerBook.MAX_ID = 999).
    internal const val REQ_TIMER_FIRE_BASE = 20_000
    internal const val REQ_TIMER_PAUSE_BASE = 21_000
    internal const val REQ_TIMER_RESUME_BASE = 22_000
    internal const val REQ_TIMER_RESET_BASE = 23_000
    internal const val REQ_TIMER_ADD_BASE = 24_000
    internal const val REQ_RING_FULLSCREEN = 300
    internal const val REQ_RING_DISMISS = 301
    internal const val REQ_RING_SNOOZE = 302
    internal const val REQ_RING_FALLBACK = 303
    internal const val REQ_STOPWATCH_SHOW = 400
    internal const val REQ_STOPWATCH_START = 401
    internal const val REQ_STOPWATCH_PAUSE = 402
    internal const val REQ_STOPWATCH_LAP = 403
    internal const val REQ_STOPWATCH_RESET = 404
    internal const val REQ_MISSED_SHOW = 500
    /** + alarm id: "dismiss the pending snooze" on the snoozed notification. */
    internal const val REQ_SNOOZE_CANCEL_BASE = 10_000

    private val _exactAvailable = MutableStateFlow(true)

    /** False while exact alarms are not permitted (31/32 with SCHEDULE_EXACT_ALARM revoked): alarms may ring late. */
    val exactAvailable: StateFlow<Boolean> = _exactAvailable.asStateFlow()

    /** Always true before Android 12, where exact alarms need no permission. */
    fun canScheduleExact(context: Context): Boolean =
        Build.VERSION.SDK_INT < 31 || context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    internal fun scheduleAlarm(context: Context, atMs: Long) {
        setClock(context, atMs, fireIntent(context, AlarmReceiver.ACTION_FIRE_ALARM, REQ_ALARM_FIRE), showIntent(context, Mode.ALARM))
    }

    internal fun cancelAlarm(context: Context) {
        context.getSystemService(AlarmManager::class.java)
            .cancel(fireIntent(context, AlarmReceiver.ACTION_FIRE_ALARM, REQ_ALARM_FIRE))
    }

    /** Exact too, but not an alarm clock entry: the system shows those as the next alarm. */
    internal fun scheduleDawn(context: Context, atMs: Long) {
        val am = context.getSystemService(AlarmManager::class.java)
        val op = fireIntent(context, AlarmReceiver.ACTION_FIRE_DAWN, REQ_DAWN_FIRE)
        try {
            if (canScheduleExact(context)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, op)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, op)
        } catch (e: SecurityException) { Log.w(TAG, "dawn light not scheduled", e) }
    }

    internal fun cancelDawn(context: Context) {
        context.getSystemService(AlarmManager::class.java).cancel(fireIntent(context, AlarmReceiver.ACTION_FIRE_DAWN, REQ_DAWN_FIRE))
    }

    /** One exact entry per running timer, each with its own request code. */
    internal fun scheduleTimer(context: Context, timerId: Int, atMs: Long) {
        setClock(context, atMs, timerFireIntent(context, timerId), showIntent(context, Mode.TIMER))
    }

    internal fun cancelTimer(context: Context, timerId: Int) {
        context.getSystemService(AlarmManager::class.java).cancel(timerFireIntent(context, timerId))
    }

    internal fun cancelLegacyTimer(context: Context) {
        context.getSystemService(AlarmManager::class.java)
            .cancel(fireIntent(context, AlarmReceiver.ACTION_FIRE_TIMER, REQ_TIMER_FIRE_LEGACY))
    }

    private fun timerFireIntent(context: Context, timerId: Int): PendingIntent =
        PendingIntent.getBroadcast(
            context, REQ_TIMER_FIRE_BASE + timerId,
            Intent(context, AlarmReceiver::class.java)
                .setAction(AlarmReceiver.ACTION_FIRE_TIMER)
                .putExtra(AlarmReceiver.EXTRA_TIMER_ID, timerId),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun setClock(context: Context, atMs: Long, operation: PendingIntent, show: PendingIntent) {
        val am = context.getSystemService(AlarmManager::class.java)
        if (canScheduleExact(context)) {
            try {
                am.setAlarmClock(AlarmManager.AlarmClockInfo(atMs, show), operation)
                _exactAvailable.value = true
                return
            } catch (e: SecurityException) {
                Log.w(TAG, "setAlarmClock refused", e)
            }
        }
        _exactAvailable.value = false
        try {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, operation)
            return
        } catch (e: SecurityException) {
            Log.w(TAG, "setExactAndAllowWhileIdle refused; using an inexact alarm", e)
        }
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, operation)
    }

    internal fun fireIntent(context: Context, action: String, requestCode: Int): PendingIntent =
        PendingIntent.getBroadcast(
            context, requestCode,
            Intent(context, AlarmReceiver::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    /**
     * Opens the main screen on [mode] (MainActivity is resolved through its SHOW_ALARMS / SHOW_TIMERS / launcher
     * filters within our package; the "mode" extra is the same one the debug intents use).
     */
    internal fun showIntent(context: Context, mode: Mode): PendingIntent {
        val (action, req) = when (mode) {
            Mode.ALARM -> AlarmClock.ACTION_SHOW_ALARMS to REQ_ALARM_SHOW
            Mode.TIMER -> AlarmClock.ACTION_SHOW_TIMERS to REQ_TIMER_SHOW
            Mode.STOPWATCH -> Intent.ACTION_MAIN to REQ_STOPWATCH_SHOW
            Mode.CLOCK -> Intent.ACTION_MAIN to REQ_MISSED_SHOW
        }
        val intent = Intent(action)
            .setPackage(context.packageName)
            .putExtra(EXTRA_MODE, mode.name)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        if (action == Intent.ACTION_MAIN) intent.addCategory(Intent.CATEGORY_LAUNCHER)
        return PendingIntent.getActivity(context, req, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    /** String extra naming a [Mode] on intents that open MainActivity. */
    const val EXTRA_MODE = "mode"
}
