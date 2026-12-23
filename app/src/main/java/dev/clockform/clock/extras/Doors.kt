package dev.clockform.clock.extras

import android.annotation.SuppressLint
import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.provider.AlarmClock
import android.service.quicksettings.TileService
import android.widget.Toast
import dev.clockform.clock.MainActivity
import dev.clockform.clock.R
import dev.clockform.clock.alarm.AlarmMath
import dev.clockform.clock.alarm.AlarmRepository
import dev.clockform.clock.alarm.AlarmScheduler
import dev.clockform.clock.alarm.RingKind
import dev.clockform.clock.alarm.RingState
import dev.clockform.clock.alarm.TimerController
import dev.clockform.clock.core.Alarm
import dev.clockform.clock.core.AlarmTone
import dev.clockform.clock.core.Mode
import dev.clockform.clock.core.SettingsStore
import dev.clockform.clock.core.WakeTask
import dev.clockform.clock.ui.Format
import java.util.Calendar

// The other ways in: assistants and other apps, the launcher's shortcuts, the quick settings tile.

/** What MainActivity may be asked to do as it opens. */
object Ask {
    const val BEDSIDE = "bedside"
    const val NEW_ALARM = "newAlarm"

    fun open(c: Context, mode: Mode, extra: String? = null): Intent = Intent(c, MainActivity::class.java).setAction(Intent.ACTION_VIEW).putExtra(AlarmScheduler.EXTRA_MODE, mode.name)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).apply { if (extra != null) putExtra(extra, true) }
}

/** "Wake me at seven", "set a timer for five minutes", "snooze": the standard alarm intents. Shows nothing itself. */
class IntentActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try { handle(intent) } catch (e: Exception) { android.util.Log.w("ClockForm", "alarm intent not understood", e) }
        finish()
    }

    private fun tell(text: String) = Toast.makeText(applicationContext, text, Toast.LENGTH_LONG).show()

    private fun handle(i: Intent) {
        val quiet = i.getBooleanExtra(AlarmClock.EXTRA_SKIP_UI, false)
        when (i.action) {
            AlarmClock.ACTION_SET_ALARM -> {
                val hour = i.getIntExtra(AlarmClock.EXTRA_HOUR, -1); val minute = i.getIntExtra(AlarmClock.EXTRA_MINUTES, 0)
                if (hour !in 0..23 || minute !in 0..59) { startActivity(Ask.open(this, Mode.ALARM, Ask.NEW_ALARM)); return }
                var days = 0
                // Calendar's days start on Sunday = 1, an alarm's on Monday = bit 0.
                for (d in i.getIntegerArrayListExtra(AlarmClock.EXTRA_DAYS).orEmpty()) if (d in Calendar.SUNDAY..Calendar.SATURDAY) days = days or (1 shl (d + 5) % 7)
                val label = i.getStringExtra(AlarmClock.EXTRA_MESSAGE).orEmpty().take(40)
                val same = AlarmRepository.alarms.value.firstOrNull { it.hour == hour && it.minute == minute && it.days == days && it.label == label }
                val a = AlarmRepository.upsert((same ?: Alarm(0, hour, minute, days, label = label, tone = AlarmTone.of(SettingsStore.value.style))).copy(enabled = true, vibrate = i.getBooleanExtra(AlarmClock.EXTRA_VIBRATE, same?.vibrate ?: true)))
                val at = AlarmMath.nextTrigger(a, System.currentTimeMillis(), java.time.ZoneId.systemDefault())
                tell(getString(R.string.alarm_rings_in, Format.span(at - System.currentTimeMillis())))
                if (!quiet) startActivity(Ask.open(this, Mode.ALARM))
            }
            AlarmClock.ACTION_SET_TIMER -> {
                val s = i.getIntExtra(AlarmClock.EXTRA_LENGTH, 0)
                if (s !in 1..86_400) { startActivity(Ask.open(this, Mode.TIMER)); return }
                TimerController.create(s * 1000L, i.getStringExtra(AlarmClock.EXTRA_MESSAGE).orEmpty())
                if (quiet) tell(getString(R.string.timer_started, Format.length(s * 1000L))) else startActivity(Ask.open(this, Mode.TIMER))
            }
            AlarmClock.ACTION_SNOOZE_ALARM -> if (RingState.session.value?.kind == RingKind.ALARM) RingState.snooze()
            AlarmClock.ACTION_DISMISS_ALARM -> {
                val s = RingState.session.value
                if (s != null) { if (s.task == WakeTask.NONE) RingState.dismiss() }
                else AlarmRepository.alarms.value.filter { it.enabled && AlarmRepository.scheduledAt(it.id) > 0L }.minByOrNull { AlarmRepository.scheduledAt(it.id) }?.let { AlarmRepository.alreadyAwake(it.id); tell(getString(R.string.skipped_next)) }
                if (!quiet) startActivity(Ask.open(this, Mode.ALARM))
            }
            AlarmClock.ACTION_DISMISS_TIMER -> if (RingState.session.value?.kind == RingKind.TIMER) RingState.dismiss()
        }
    }
}

/** Long-press on the app's icon. */
object Shortcuts {
    fun publish(c: Context) = try {
        fun one(id: String, name: Int, icon: Int, i: Intent) = ShortcutInfo.Builder(c, id).setShortLabel(c.getString(name)).setIcon(Icon.createWithResource(c, icon)).setIntent(i).build()
        c.getSystemService(ShortcutManager::class.java)?.dynamicShortcuts = listOf(
            one("alarm", R.string.alarm_new, R.drawable.ic_short_alarm, Ask.open(c, Mode.ALARM, Ask.NEW_ALARM)),
            one("timer", R.string.mode_timer, R.drawable.ic_short_timer, Ask.open(c, Mode.TIMER)),
            one("stopwatch", R.string.mode_stopwatch, R.drawable.ic_short_stopwatch, Ask.open(c, Mode.STOPWATCH)),
            one("bedside", R.string.bedside, R.drawable.ic_short_moon, Ask.open(c, Mode.CLOCK, Ask.BEDSIDE)),
        )
    } catch (_: Throwable) { } // rate limits, before the first unlock
}

/** Quick settings: the bedside clock. */
class BedsideTile : TileService() {
    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        super.onClick()
        val i = Ask.open(this, Mode.CLOCK, Ask.BEDSIDE)
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 77, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        else @Suppress("DEPRECATION") startActivityAndCollapse(i)
    }
}
