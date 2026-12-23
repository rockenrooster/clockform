package dev.clockform.clock.extras

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import dev.clockform.clock.R
import dev.clockform.clock.alarm.AlarmScheduler
import dev.clockform.clock.audio.Sound
import dev.clockform.clock.core.Mode
import dev.clockform.clock.core.SettingsStore
import dev.clockform.clock.styles.Styles
import dev.clockform.clock.ui.Worlds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Keeps the world's soundscape playing with the screen off until it has faded away. */
class SleepService : Service() {
    companion object {
        private const val CHANNEL = "sleep"
        private const val ID = 40
        private const val EXTRA_MINUTES = "minutes"

        fun start(context: Context, minutes: Int) { runCatching { context.startForegroundService(Intent(context, SleepService::class.java).putExtra(EXTRA_MINUTES, minutes)) }.onFailure { Log.w("ClockForm", "sleep sounds not started", it) } }
        fun stop(context: Context) { Sound.wakeUp(); context.stopService(Intent(context, SleepService::class.java)) }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var lock: PowerManager.WakeLock? = null
    private var watching = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val minutes = intent?.getIntExtra(EXTRA_MINUTES, 0) ?: 0
        val style = Worlds.now(SettingsStore.value)
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.sleep_sounds), NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        val end = System.currentTimeMillis() + minutes * 60_000L
        val off = PendingIntent.getService(this, 41, Intent(this, SleepService::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_stat_moon).setContentTitle(getString(R.string.sleep_sounds)).setContentText(Styles.of(style).title)
            .setCategory(Notification.CATEGORY_TRANSPORT).setOngoing(true).setLocalOnly(true).setOnlyAlertOnce(true)
            .setWhen(end).setShowWhen(true).setUsesChronometer(true).setChronometerCountDown(true)
            .setContentIntent(AlarmScheduler.showIntent(this, Mode.CLOCK))
            .addAction(Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_stat_moon), getString(R.string.action_stop), off).build()).build()
        try { startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) } catch (e: Exception) { Log.w("ClockForm", "sleep sounds not in the foreground", e) }
        // Without a length (the notification's Stop, or a restart by the system) there is nothing to play.
        if (minutes <= 0) { Sound.wakeUp(); stopSelf(); return START_NOT_STICKY }
        Sound.init(this, style)
        Sound.sleep(minutes)
        val l = lock ?: getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ClockForm:sleep").apply { setReferenceCounted(false) }.also { lock = it }
        l.acquire((Sound.sleepUntil.value - SystemClock.elapsedRealtime()).coerceAtLeast(0L) + 10_000L)
        if (!watching) { watching = true; scope.launch { Sound.sleepUntil.collect { if (it == 0L) stopSelf() } } }
        return START_NOT_STICKY
    }

    override fun onDestroy() { scope.cancel(); Sound.wakeUp(); lock?.let { if (it.isHeld) it.release() }; super.onDestroy() }
}
