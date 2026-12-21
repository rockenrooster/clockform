package dev.clockform.clock.alarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.os.SystemClock
import dev.clockform.clock.R
import dev.clockform.clock.core.Alarm
import dev.clockform.clock.core.Mode
import dev.clockform.clock.core.StopwatchSnapshot
import dev.clockform.clock.core.TimerSnapshot

/**
 * Channels and every notification of the alarm package. Posting silently does nothing when the user has not
 * granted POST_NOTIFICATIONS (the UI shell requests it, and the full-screen-intent permission; see
 * [canUseFullScreenIntent]). The ringing sound never depends on a notification being shown.
 */
object Notifications {
    const val CHANNEL_RINGING = "ringing"
    const val CHANNEL_TIMER = "timer"
    const val CHANNEL_STOPWATCH = "stopwatch"
    const val CHANNEL_UPCOMING = "upcoming"
    const val CHANNEL_MISSED = "missed"

    internal const val ID_RING = 1
    internal const val ID_TIMER = 2
    internal const val ID_STOPWATCH = 3
    private const val TAG_SNOOZED = "snoozed"
    private const val TAG_MISSED = "missed"
    private const val TAG_MISSED_TIMER = "missed_timer"

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        val ringing = NotificationChannel(CHANNEL_RINGING, context.getString(R.string.channel_ringing), NotificationManager.IMPORTANCE_HIGH).apply {
            description = context.getString(R.string.channel_ringing_desc)
            setSound(null, null)           // we synthesise our own alarm voice on the alarm stream
            enableVibration(false)         // and drive vibration in sync with it
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        val timer = NotificationChannel(CHANNEL_TIMER, context.getString(R.string.channel_timer), NotificationManager.IMPORTANCE_LOW).apply {
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        val stopwatch = NotificationChannel(CHANNEL_STOPWATCH, context.getString(R.string.channel_stopwatch), NotificationManager.IMPORTANCE_LOW).apply {
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        val upcoming = NotificationChannel(CHANNEL_UPCOMING, context.getString(R.string.channel_upcoming), NotificationManager.IMPORTANCE_LOW).apply {
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        val missed = NotificationChannel(CHANNEL_MISSED, context.getString(R.string.channel_missed), NotificationManager.IMPORTANCE_DEFAULT)
        nm.createNotificationChannels(listOf(ringing, timer, stopwatch, upcoming, missed))
    }

    /** Whether a ringing alarm may take over the screen (API 34+ lets the user revoke USE_FULL_SCREEN_INTENT). */
    fun canUseFullScreenIntent(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= 34) {
            context.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()
        } else {
            true
        }

    /** Whether notifications can be shown at all (POST_NOTIFICATIONS and the app-level switch). */
    fun areEnabled(context: Context): Boolean =
        context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()

    // ---- ringing ----

    /** The foreground notification of [RingService]: full-screen intent to [RingActivity] plus the two actions. */
    internal fun ring(context: Context, session: RingSession): Notification =
        ringBuilder(context, session, ringActivityIntent(context, null)).build()

    /**
     * Posted by the receiver when the ring service could not be started from the background: the full-screen
     * activity starts the service itself once visible. Actions still work without the service.
     */
    internal fun postRingFallback(context: Context, session: RingSession, ringIntent: Intent) {
        val n = ringBuilder(context, session, ringActivityIntent(context, ringIntent)).build()
        notify(context, null, ID_RING, n)
    }

    internal fun cancelRing(context: Context) = cancel(context, null, ID_RING)

    private fun ringBuilder(context: Context, s: RingSession, fullScreen: PendingIntent): Notification.Builder {
        val isTimer = s.kind == RingKind.TIMER
        val b = Notification.Builder(context, CHANNEL_RINGING)
            .setSmallIcon(if (isTimer) R.drawable.ic_stat_timer else R.drawable.ic_stat_alarm)
            .setContentTitle(s.title)
            .setContentText(s.subtitle)
            .setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setShowWhen(false)
            .setLocalOnly(true)
            .setFullScreenIntent(fullScreen, true)
            .setContentIntent(fullScreen)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        val ids = s.alarms.map { it.id }.toIntArray()
        if (isTimer) {
            b.addAction(action(context, R.drawable.ic_stat_timer, R.string.action_add_minute, AlarmReceiver.ACTION_RING_SNOOZE, AlarmScheduler.REQ_RING_SNOOZE, s.kind, ids))
            b.addAction(action(context, R.drawable.ic_stat_alarm, R.string.action_stop, AlarmReceiver.ACTION_RING_DISMISS, AlarmScheduler.REQ_RING_DISMISS, s.kind, ids))
        } else {
            b.addAction(action(context, R.drawable.ic_stat_alarm, R.string.action_snooze, AlarmReceiver.ACTION_RING_SNOOZE, AlarmScheduler.REQ_RING_SNOOZE, s.kind, ids))
            b.addAction(action(context, R.drawable.ic_stat_alarm, R.string.action_dismiss, AlarmReceiver.ACTION_RING_DISMISS, AlarmScheduler.REQ_RING_DISMISS, s.kind, ids))
        }
        return b
    }

    private fun ringActivityIntent(context: Context, ringIntent: Intent?): PendingIntent {
        val i = Intent(context, RingActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
        if (ringIntent != null) ringIntent.extras?.let { i.putExtras(it) }
        val req = if (ringIntent != null) AlarmScheduler.REQ_RING_FALLBACK else AlarmScheduler.REQ_RING_FULLSCREEN
        return PendingIntent.getActivity(context, req, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun action(
        context: Context, icon: Int, title: Int, action: String, req: Int, kind: RingKind, ids: IntArray,
    ): Notification.Action {
        val intent = Intent(context, AlarmReceiver::class.java)
            .setAction(action)
            .putExtra(RingService.EXTRA_KIND, kind.name)
            .putExtra(RingService.EXTRA_IDS, ids)
        val pi = PendingIntent.getBroadcast(context, req, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification.Action.Builder(Icon.createWithResource(context, icon), context.getString(title), pi).build()
    }

    private fun receiverAction(context: Context, icon: Int, title: Int, action: String, req: Int, extraId: Int = 0): Notification.Action {
        val intent = Intent(context, AlarmReceiver::class.java).setAction(action).putExtra(AlarmReceiver.EXTRA_ALARM_ID, extraId)
        val pi = PendingIntent.getBroadcast(context, req, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification.Action.Builder(Icon.createWithResource(context, icon), context.getString(title), pi).build()
    }

    // ---- timer ----

    /** Keeps the ongoing timer notification in step with [s] (RUNNING: live countdown chronometer). */
    internal fun updateTimer(context: Context, s: TimerSnapshot, endWall: Long) {
        when (s.state) {
            TimerSnapshot.State.RUNNING -> {
                val n = timerBuilder(context, s)
                    .setWhen(endWall)
                    .setShowWhen(true)
                    .setUsesChronometer(true)
                    .setChronometerCountDown(true)
                    .setContentText(context.getString(R.string.timer_running, TimeText.duration(s.durationMs)))
                    .addAction(receiverAction(context, R.drawable.ic_stat_timer, R.string.action_pause, AlarmReceiver.ACTION_TIMER_PAUSE, AlarmScheduler.REQ_TIMER_PAUSE))
                    .addAction(receiverAction(context, R.drawable.ic_stat_timer, R.string.action_add_minute, AlarmReceiver.ACTION_TIMER_ADD_MINUTE, AlarmScheduler.REQ_TIMER_ADD))
                    .addAction(receiverAction(context, R.drawable.ic_stat_timer, R.string.action_reset, AlarmReceiver.ACTION_TIMER_RESET, AlarmScheduler.REQ_TIMER_RESET))
                    .build()
                notify(context, null, ID_TIMER, n)
            }
            TimerSnapshot.State.PAUSED -> {
                val n = timerBuilder(context, s)
                    .setShowWhen(false)
                    .setContentText(context.getString(R.string.timer_paused, TimeText.duration(s.remainingMs)))
                    .addAction(receiverAction(context, R.drawable.ic_stat_timer, R.string.action_resume, AlarmReceiver.ACTION_TIMER_RESUME, AlarmScheduler.REQ_TIMER_RESUME))
                    .addAction(receiverAction(context, R.drawable.ic_stat_timer, R.string.action_reset, AlarmReceiver.ACTION_TIMER_RESET, AlarmScheduler.REQ_TIMER_RESET))
                    .build()
                notify(context, null, ID_TIMER, n)
            }
            TimerSnapshot.State.IDLE, TimerSnapshot.State.RINGING -> cancel(context, null, ID_TIMER)
        }
    }

    private fun timerBuilder(context: Context, s: TimerSnapshot): Notification.Builder =
        Notification.Builder(context, CHANNEL_TIMER)
            .setSmallIcon(R.drawable.ic_stat_timer)
            .setContentTitle(context.getString(R.string.timer_title))
            .setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setLocalOnly(true)
            .setSortKey("1-timer")
            .setContentIntent(AlarmScheduler.showIntent(context, Mode.TIMER))

    internal fun postMissedTimer(context: Context, durationMs: Long) {
        val n = Notification.Builder(context, CHANNEL_MISSED)
            .setSmallIcon(R.drawable.ic_stat_timer)
            .setContentTitle(context.getString(R.string.missed_timer_title))
            .setContentText(context.getString(R.string.timer_running, TimeText.duration(durationMs)))
            .setCategory(Notification.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setShowWhen(true)
            .setContentIntent(AlarmScheduler.showIntent(context, Mode.TIMER))
            .build()
        notify(context, TAG_MISSED_TIMER, 0, n)
    }

    // ---- stopwatch ----

    internal fun updateStopwatch(context: Context, s: StopwatchSnapshot) {
        val nowE = SystemClock.elapsedRealtime()
        val elapsed = s.elapsedAt(nowE)
        if (!s.running && elapsed <= 0L) {
            cancel(context, null, ID_STOPWATCH)
            return
        }
        val b = Notification.Builder(context, CHANNEL_STOPWATCH)
            .setSmallIcon(R.drawable.ic_stat_stopwatch)
            .setContentTitle(context.getString(R.string.stopwatch_title))
            .setCategory(Notification.CATEGORY_STOPWATCH)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(s.running)
            .setOnlyAlertOnce(true)
            .setLocalOnly(true)
            .setSortKey("2-stopwatch")
            .setContentIntent(AlarmScheduler.showIntent(context, Mode.STOPWATCH))
        if (s.running) {
            b.setWhen(System.currentTimeMillis() - elapsed)
                .setShowWhen(true)
                .setUsesChronometer(true)
                .setChronometerCountDown(false)
            if (s.laps.isNotEmpty()) b.setContentText(context.getString(R.string.stopwatch_laps, s.laps.size))
            b.addAction(receiverAction(context, R.drawable.ic_stat_stopwatch, R.string.action_pause, AlarmReceiver.ACTION_STOPWATCH_PAUSE, AlarmScheduler.REQ_STOPWATCH_PAUSE))
            b.addAction(receiverAction(context, R.drawable.ic_stat_stopwatch, R.string.action_lap, AlarmReceiver.ACTION_STOPWATCH_LAP, AlarmScheduler.REQ_STOPWATCH_LAP))
        } else {
            b.setShowWhen(false)
                .setContentText(context.getString(R.string.stopwatch_paused, AlarmMath.formatDuration(elapsed, roundUp = false)))
            b.addAction(receiverAction(context, R.drawable.ic_stat_stopwatch, R.string.action_resume, AlarmReceiver.ACTION_STOPWATCH_START, AlarmScheduler.REQ_STOPWATCH_START))
            b.addAction(receiverAction(context, R.drawable.ic_stat_stopwatch, R.string.action_reset, AlarmReceiver.ACTION_STOPWATCH_RESET, AlarmScheduler.REQ_STOPWATCH_RESET))
        }
        notify(context, null, ID_STOPWATCH, b.build())
    }

    // ---- snoozed / missed alarms ----

    internal fun postSnoozed(context: Context, a: Alarm) {
        val title = a.label.ifBlank { context.getString(R.string.alarm_title) }
        val n = Notification.Builder(context, CHANNEL_UPCOMING)
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setContentTitle(context.getString(R.string.snoozed_title, title))
            .setContentText(context.getString(R.string.snoozed_until, TimeText.clockAt(context, a.snoozeUntil)))
            .setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setShowWhen(false)
            .setLocalOnly(true)
            .setContentIntent(AlarmScheduler.showIntent(context, Mode.ALARM))
            .addAction(
                receiverAction(
                    context, R.drawable.ic_stat_alarm, R.string.action_dismiss_now, AlarmReceiver.ACTION_CANCEL_SNOOZE,
                    AlarmScheduler.REQ_SNOOZE_CANCEL_BASE + a.id, a.id,
                ),
            )
            .build()
        notify(context, TAG_SNOOZED, a.id, n)
    }

    internal fun cancelSnoozed(context: Context, id: Int) = cancel(context, TAG_SNOOZED, id)

    internal fun postMissedAlarm(context: Context, a: Alarm) {
        val time = TimeText.clock(context, a.hour, a.minute)
        val text = if (a.label.isBlank()) time else "$time · ${a.label}"
        val n = Notification.Builder(context, CHANNEL_MISSED)
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setContentTitle(context.getString(R.string.missed_alarm_title))
            .setContentText(text)
            .setCategory(Notification.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setShowWhen(true)
            .setContentIntent(AlarmScheduler.showIntent(context, Mode.ALARM))
            .build()
        notify(context, TAG_MISSED, a.id, n)
    }

    internal fun cancelMissedAlarm(context: Context, id: Int) = cancel(context, TAG_MISSED, id)

    // ---- plumbing ----

    private fun notify(context: Context, tag: String?, id: Int, n: Notification) {
        try {
            context.getSystemService(NotificationManager::class.java).notify(tag, id, n)
        } catch (e: Exception) {
            android.util.Log.w(TAG, "notify failed", e) // e.g. SecurityException without POST_NOTIFICATIONS on odd builds
        }
    }

    private fun cancel(context: Context, tag: String?, id: Int) {
        try {
            context.getSystemService(NotificationManager::class.java).cancel(tag, id)
        } catch (_: Exception) {
        }
    }
}
