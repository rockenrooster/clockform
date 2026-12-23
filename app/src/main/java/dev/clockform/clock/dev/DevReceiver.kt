package dev.clockform.clock.dev

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.provider.AlarmClock
import dev.clockform.clock.alarm.AlarmRepository
import dev.clockform.clock.core.Alarm
import dev.clockform.clock.core.Mode
import dev.clockform.clock.core.Quality
import dev.clockform.clock.core.SceneState
import dev.clockform.clock.core.StyleId
import dev.clockform.clock.core.TimeBus
import dev.clockform.clock.core.TimerSnapshot
import dev.clockform.clock.core.WakeTask
import dev.clockform.clock.engine.Dev
import dev.clockform.clock.extras.Ask
import dev.clockform.clock.extras.IntentActivity
import dev.clockform.clock.ui.Panel
import dev.clockform.clock.ui.Stage
import java.lang.ref.WeakReference
import java.util.Calendar

/**
 * Remote control for development (debug and staging builds; only the shell may send it):
 *   adb shell am broadcast -n dev.clockform.clock.debug/dev.clockform.clock.dev.DevReceiver --es do "style SUMI; mode TIMER; at 10:08:42"
 * Commands: style, mode, quality, at HH:MM:SS (freeze), at off, shift <ms>, reload, scale <0..1>, stats on|off, tilt x y,
 * turn land|port|free (this activity only), room <zoom> [font] (as on a phone that much smaller, with that much larger type), mute on|off (kept), open <panel>, bedside on|off, settle, alarm <s> [task] [style], sunrise [style], ask <timer|alarm|snooze|dismiss|stop|bedside|new> …, clear, ring <0..1>, veil <0..1>, night <0..1>, timer <fraction left> (a pretend timer), watch <seconds>, tap x y, seconds on|off.
 */
class DevReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!Dev.on) return
        for (c in (intent.getStringExtra("do") ?: "").split(';')) run(context, c.trim().split(' ').filter { it.isNotEmpty() })
    }

    private fun ask(c: Context, a: List<String>) {
        val i = Intent(c, IntentActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        when (a.getOrNull(1)) {
            "timer" -> i.setAction(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, a.getOrNull(2)?.toIntOrNull() ?: 10).putExtra(AlarmClock.EXTRA_MESSAGE, a.getOrNull(3) ?: "")
            "alarm" -> i.setAction(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, a.getOrNull(2)?.toIntOrNull() ?: 7).putExtra(AlarmClock.EXTRA_MINUTES, a.getOrNull(3)?.toIntOrNull() ?: 0).putExtra(AlarmClock.EXTRA_MESSAGE, a.getOrNull(4) ?: "Test")
            "snooze" -> i.setAction(AlarmClock.ACTION_SNOOZE_ALARM)
            "dismiss" -> i.setAction(AlarmClock.ACTION_DISMISS_ALARM)
            "stop" -> i.setAction(AlarmClock.ACTION_DISMISS_TIMER)
            "bedside" -> { c.startActivity(Ask.open(c, Mode.CLOCK, Ask.BEDSIDE)); return }
            else -> { c.startActivity(Ask.open(c, Mode.ALARM, Ask.NEW_ALARM)); return }
        }
        c.startActivity(i)
    }

    private fun run(context: Context, a: List<String>) {
        if (a.isEmpty()) return
        val s = scene?.get()
        fun f(i: Int) = a.getOrNull(i)?.toFloatOrNull() ?: 0f
        when (a[0]) {
            "style" -> StyleId.of(a.getOrNull(1))?.let { if (stage?.get() != null) dev.clockform.clock.ui.Worlds.pick(it) else s?.style = it }
            "mode" -> Mode.entries.firstOrNull { it.name.equals(a.getOrNull(1), true) }?.let { m -> stage?.get()?.let { it.close(true); it.go(m) } ?: run { s?.mode = m } }
            "turn" -> activity?.get()?.requestedOrientation = when (a.getOrNull(1)) { "land" -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE; "port" -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT; else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
            "mute" -> Tools.mute(context, a.getOrNull(1) != "off")
            "open" -> Panel.entries.firstOrNull { it.name.equals(a.getOrNull(1), true) }?.let { p -> stage?.get()?.let { if (p == Panel.NONE) it.close() else if (p == Panel.ALARM) it.edit(dev.clockform.clock.ui.freshAlarm()) else it.open(p) } }
            "bedside" -> stage?.get()?.bedside = a.getOrNull(1) != "off"
            "settle" -> stage?.get()?.rest = true
            // alarm <seconds from now> [NONE|SUMS|SHAKE] [style]: a real alarm through the real path (minutes are whole, so it is set as a snooze)
            "alarm" -> { val at = System.currentTimeMillis() + (f(1) * 1000).toLong(); val c = Calendar.getInstance().apply { timeInMillis = at + 3_600_000L }
                val saved = AlarmRepository.upsert(Alarm(0, c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), label = "Test", rampSeconds = 15, task = WakeTask.entries.firstOrNull { it.name.equals(a.getOrNull(2), true) } ?: WakeTask.NONE, style = StyleId.of(a.getOrNull(3))))
                AlarmRepository.snooze(listOf(saved.id), at) }
            // sunrise: an alarm with a minute of morning light before it, at the full minute after the next
            "sunrise" -> { val c = Calendar.getInstance().apply { add(Calendar.MINUTE, 2) }; AlarmRepository.upsert(Alarm(0, c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), label = "Test", rampSeconds = 15, dawnMinutes = 1, style = StyleId.of(a.getOrNull(1)))) }
            // ask timer <s> [label] | alarm <h> <m> [label] | snooze | dismiss | stop | bedside | new: the way in for assistants and shortcuts
            "ask" -> ask(context, a)
            "clear" -> { AlarmRepository.alarms.value.filter { it.label == "Test" }.forEach { AlarmRepository.delete(it.id) } }
            "quality" -> Quality.entries.firstOrNull { it.name.equals(a.getOrNull(1), true) }?.let { s?.quality = it }
            "at" -> if (a.getOrNull(1) == "off") Dev.frozenWallMs = 0L else {
                val t = a[1].split(':').map { it.toInt() }
                Dev.frozenWallMs = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, t[0]); set(Calendar.MINUTE, t[1]); set(Calendar.SECOND, t.getOrElse(2) { 0 }); set(Calendar.MILLISECOND, 300) }.timeInMillis
            }
            "shift" -> Dev.clockOffsetMs = a[1].toLong()
            "reload" -> Dev.reload++
            "scale" -> Dev.scale = f(1)
            "stats" -> Dev.stats = a.getOrNull(1) == "on"
            "tilt" -> { Dev.tiltX = if (a.size > 2) f(1) else Float.NaN; Dev.tiltY = f(2) }
            "ring" -> { s?.ringing = f(1); s?.ringingMinute = if (f(1) > 0f) 7 * 60 else -1 }
            "dawn" -> s?.dawn = f(1)
            "veil" -> s?.veil = f(1)
            "night" -> s?.night = f(1)
            "timer" -> TimeBus.timer = if (f(1) <= 0f) TimerSnapshot() else TimerSnapshot(1, "", TimerSnapshot.State.PAUSED, 300_000L, 0L, (300_000L * f(1)).toLong())
            "watch" -> TimeBus.stopwatch = TimeBus.stopwatch.copy(accumulatedMs = (f(1) * 1000).toLong())
            "tap" -> { s?.touch(f(1), f(2), 0); s?.touch(f(1), f(2), 2) }
            "room" -> { Tools.zoom = f(1).coerceIn(0.5f, 2f); Tools.font = if (a.size > 2) f(2) else 1f }
            "seconds" -> s?.showSeconds = a.getOrNull(1) != "off"
        }
    }

    companion object {
        /** The scene in front, and the interface over it if there is one. */
        var scene: WeakReference<SceneState>? = null
        var stage: WeakReference<Stage>? = null
        var activity: WeakReference<Activity>? = null
    }
}
