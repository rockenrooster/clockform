package dev.clockform.clock.alarm

import android.content.Context
import android.os.SystemClock
import android.util.Log
import dev.clockform.clock.core.Alarm
import dev.clockform.clock.core.AlarmTone
import dev.clockform.clock.core.TimeBus
import dev.clockform.clock.core.StyleId
import dev.clockform.clock.core.WakeTask
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.time.ZoneId

/**
 * The alarms: persisted (device-protected, atomic), rescheduled on every change, mirrored into
 * [TimeBus.nextAlarmAt]. Call from the main thread (receivers, services and UI all run there).
 *
 * Every enabled alarm has a stored trigger instant ("nextAt", persisted). The AlarmManager holds one entry: the
 * earliest of them. When it fires, every alarm whose nextAt is due rings together; each then advances (repeating)
 * or disables itself (one-shot). Stored triggers that passed more than [AlarmMath.RING_GRACE_MS] ago (device off,
 * clock moved forward, app force-stopped) are reported as missed and never rung late.
 */
object AlarmRepository {
    private const val FILE = "alarms.json"

    private val lock = Any()
    private lateinit var app: Context
    private lateinit var store: JsonFile
    @Volatile private var initialized = false

    private val _alarms = MutableStateFlow<List<Alarm>>(emptyList())
    val alarms: StateFlow<List<Alarm>> = _alarms.asStateFlow()

    private val _nextAlarmAt = MutableStateFlow(0L)
    /** Epoch millis of the next ring of any enabled alarm (snoozes included), 0 = none. Same as [TimeBus.nextAlarmAt]. */
    val nextAlarmAt: StateFlow<Long> = _nextAlarmAt.asStateFlow()

    /** id -> scheduled trigger (epoch ms) of each enabled alarm. */
    private val nextAt = HashMap<Int, Long>()
    private var nextId = 1

    fun init(context: Context) {
        synchronized(lock) {
            if (initialized) return
            app = context.applicationContext
            // Without its channel a notification does not only stay away: it takes the ring service down with it.
            Notifications.ensureChannels(app)
            store = JsonFile(app, FILE)
            load()
            initialized = true
        }
        TimerController.init(app)
        StopwatchController.init(app)
        reconcile()
    }

    /** Insert ([Alarm.id] 0 = new, an id is assigned) or replace. Returns the stored alarm. */
    fun upsert(alarm: Alarm): Alarm {
        val saved: Alarm
        synchronized(lock) {
            val list = _alarms.value.toMutableList()
            val index = list.indexOfFirst { it.id == alarm.id }
            val old = list.getOrNull(index)
            val id = if (alarm.id <= 0) nextId++ else alarm.id
            if (id >= nextId) nextId = id + 1
            // A pending snooze survives only edits that keep the schedule (label, tone ...).
            val keepSnooze = old != null && alarm.enabled && old.enabled &&
                old.hour == alarm.hour && old.minute == alarm.minute && old.days == alarm.days
            saved = alarm.copy(
                id = id,
                hour = alarm.hour.coerceIn(0, 23),
                minute = alarm.minute.coerceIn(0, 59),
                days = alarm.days and AlarmMath.EVERY_DAY,
                rampSeconds = alarm.rampSeconds.coerceIn(0, 600),
                snoozeUntil = if (keepSnooze) old!!.snoozeUntil else 0L,
                skipUntil = if (keepSnooze) old!!.skipUntil else 0L,
                snoozeMinutes = alarm.snoozeMinutes.coerceIn(1, 60),
                dawnMinutes = alarm.dawnMinutes.coerceIn(0, 60),
            )
            if (index >= 0) list[index] = saved else list += saved
            nextAt.remove(id)
            commitLocked(list, System.currentTimeMillis())
        }
        if (saved.snoozeUntil == 0L) Notifications.cancelSnoozed(app, saved.id)
        return saved
    }

    fun delete(id: Int) {
        synchronized(lock) {
            val list = _alarms.value.filterNot { it.id == id }
            nextAt.remove(id)
            commitLocked(list, System.currentTimeMillis())
        }
        Notifications.cancelSnoozed(app, id)
        Notifications.cancelMissedAlarm(app, id)
    }

    fun setEnabled(id: Int, enabled: Boolean) {
        synchronized(lock) {
            val list = _alarms.value.toMutableList()
            val i = list.indexOfFirst { it.id == id }
            if (i < 0 || list[i].enabled == enabled && enabled) return
            list[i] = list[i].copy(enabled = enabled, snoozeUntil = 0L, skipUntil = 0L)
            nextAt.remove(id)
            commitLocked(list, System.currentTimeMillis())
        }
        Notifications.cancelSnoozed(app, id)
    }

    /** The next time [alarm] would ring if enabled (a pending snooze wins if earlier), in the current time zone. */
    fun nextTrigger(alarm: Alarm, nowMs: Long): Long = AlarmMath.nextTrigger(alarm, nowMs, ZoneId.systemDefault())

    fun get(id: Int): Alarm? = _alarms.value.firstOrNull { it.id == id }

    /** Repeating alarms: the next occurrence does not ring; the one after it does. */
    fun skipNext(id: Int) {
        synchronized(lock) {
            val list = _alarms.value.toMutableList()
            val i = list.indexOfFirst { it.id == id }
            if (i < 0 || !list[i].enabled || AlarmMath.isOneShot(list[i])) return
            val at = nextAt[id] ?: return
            list[i] = list[i].copy(skipUntil = at + 1_000L, snoozeUntil = 0L)
            nextAt.remove(id)
            commitLocked(list, System.currentTimeMillis())
        }
        Notifications.cancelSnoozed(app, id)
    }

    /** Takes a "skip next" back. */
    fun unskip(id: Int) {
        synchronized(lock) {
            val list = _alarms.value.toMutableList()
            val i = list.indexOfFirst { it.id == id }
            if (i < 0 || list[i].skipUntil == 0L) return
            list[i] = list[i].copy(skipUntil = 0L)
            nextAt.remove(id)
            commitLocked(list, System.currentTimeMillis())
        }
    }

    /** Up before the alarm: this occurrence is done (a one-shot alarm switches off). */
    fun alreadyAwake(id: Int) {
        val a = get(id) ?: return
        if (AlarmMath.isOneShot(a)) setEnabled(id, false) else skipNext(id)
    }

    /** When an enabled alarm rings next, epoch millis, 0 = it does not. */
    fun scheduledAt(id: Int): Long = synchronized(lock) { nextAt[id] ?: 0L }

    /** Ends a pending snooze early ("dismiss now"). A one-shot alarm is then done. */
    fun cancelSnooze(id: Int) {
        synchronized(lock) {
            val list = _alarms.value.toMutableList()
            val i = list.indexOfFirst { it.id == id }
            if (i < 0 || list[i].snoozeUntil == 0L) return@synchronized
            val a = list[i]
            list[i] = a.copy(snoozeUntil = 0L, enabled = a.enabled && !AlarmMath.isOneShot(a))
            nextAt.remove(id)
            commitLocked(list, System.currentTimeMillis())
        }
        Notifications.cancelSnoozed(app, id)
    }

    // ---- package-internal: the ring path and system events ----

    /** Snoozes [ids] until [untilMs]. A one-shot alarm is re-enabled for the snooze and disables itself after it. */
    internal fun snooze(ids: List<Int>, untilMs: Long) {
        val snoozed = ArrayList<Alarm>()
        synchronized(lock) {
            val list = _alarms.value.toMutableList()
            for (id in ids) {
                val i = list.indexOfFirst { it.id == id }
                if (i < 0) continue
                list[i] = list[i].copy(enabled = true, snoozeUntil = untilMs)
                nextAt.remove(id)
                snoozed += list[i]
            }
            if (snoozed.isEmpty()) return
            commitLocked(list, System.currentTimeMillis())
        }
        for (a in snoozed) Notifications.postSnoozed(app, a)
    }

    /** The AlarmManager entry fired: ring what is due, report what is too late, advance both, reschedule. */
    internal fun onAlarmFired(context: Context) {
        val now = System.currentTimeMillis()
        val ring = ArrayList<Alarm>()
        val missed = ArrayList<Alarm>()
        var fromSnooze = false
        synchronized(lock) {
            val list = _alarms.value.toMutableList()
            for (i in list.indices) {
                val a = list[i]
                if (!a.enabled) continue
                val t = nextAt[a.id] ?: continue
                when (AlarmMath.classify(t, now, AlarmMath.LATE_GRACE_MS)) {
                    AlarmMath.Due.FUTURE -> Unit
                    AlarmMath.Due.RING -> {
                        ring += a
                        if (a.snoozeUntil > 0L && t == a.snoozeUntil) fromSnooze = true
                        list[i] = advanceLocked(a, t, now)
                    }
                    AlarmMath.Due.MISSED -> {
                        missed += a
                        list[i] = advanceLocked(a, t, now)
                    }
                }
            }
            commitLocked(list, now)
        }
        // Sound first: everything below is cosmetic.
        if (ring.isNotEmpty()) RingService.ringAlarms(context, ring.map { it.id }.toIntArray(), fromSnooze)
        for (a in ring) Notifications.cancelSnoozed(context, a.id)
        for (a in missed) Notifications.postMissedAlarm(context, a)
        if (ring.isEmpty() && missed.isEmpty()) Log.i(TAG, "alarm fired with nothing due (stale entry); rescheduled")
    }

    /** The dawn entry fired: light for the alarm whose morning light starts now. */
    internal fun onDawnFired(context: Context) {
        val now = System.currentTimeMillis()
        val a = synchronized(lock) {
            _alarms.value.firstOrNull { a ->
                val t = nextAt[a.id] ?: return@firstOrNull false
                a.enabled && a.dawnMinutes > 0 && now >= t - a.dawnMinutes * 60_000L - AlarmMath.EARLY_TOLERANCE_MS && now < t - 5_000L
            }
        }
        if (a != null) RingService.dawn(context, a.id, scheduledAt(a.id))
        synchronized(lock) { commitLocked(_alarms.value, now) }
    }

    /**
     * Re-derives every trigger from the wall clock and zone now (boot, time set, time zone change, package
     * replaced, exact-alarm permission change, process start). Due-within-grace triggers stay and fire at once;
     * older ones are reported missed and advanced.
     */
    internal fun reconcile() {
        if (!initialized) return
        val now = System.currentTimeMillis()
        val up = SystemClock.elapsedRealtime()
        val missed = ArrayList<Alarm>()
        synchronized(lock) {
            val list = _alarms.value.toMutableList()
            for (i in list.indices) {
                val a = list[i]
                if (!a.enabled) { nextAt.remove(a.id); continue }
                val t = nextAt[a.id] ?: continue
                when (AlarmMath.classify(t, now, AlarmMath.graceAfterStart(t, now, up))) {
                    AlarmMath.Due.FUTURE -> nextAt.remove(a.id) // recomputed below from the current zone
                    AlarmMath.Due.RING -> Unit                  // stays; AlarmManager delivers it immediately
                    AlarmMath.Due.MISSED -> {
                        missed += a
                        list[i] = advanceLocked(a, t, now)
                    }
                }
            }
            commitLocked(list, now)
        }
        for (a in missed) {
            Notifications.cancelSnoozed(app, a.id)
            Notifications.postMissedAlarm(app, a)
        }
    }

    /** System event from [BootReceiver]: re-derive alarms and the timer, refresh ongoing notifications. */
    internal fun onSystemEvent() {
        reconcile()
        TimerController.reschedule()
        StopwatchController.refreshNotification()
    }

    // ---- internals ----

    /** After [a] rang (or was missed) for trigger [t]: one-shots are done, repeating alarms move to their next day. */
    private fun advanceLocked(a: Alarm, t: Long, now: Long): Alarm {
        nextAt.remove(a.id)
        if (AlarmMath.isOneShot(a)) return a.copy(enabled = false, snoozeUntil = 0L)
        val next = a.copy(snoozeUntil = 0L)
        // Strictly after both the trigger and now, so a fall-back overlap or an early delivery cannot ring twice.
        nextAt[a.id] = AlarmMath.nextOccurrence(a.hour, a.minute, a.days, maxOf(now, t) + 1_000L, ZoneId.systemDefault())
        return next
    }

    private fun commitLocked(list: List<Alarm>, now: Long) {
        val sorted = list.sortedWith(compareBy<Alarm>({ it.hour }, { it.minute }, { it.id }))
        val enabledIds = sorted.filter { it.enabled }.mapTo(HashSet()) { it.id }
        nextAt.keys.retainAll(enabledIds)
        val zone = ZoneId.systemDefault()
        for (a in sorted) if (a.enabled && nextAt[a.id] == null) nextAt[a.id] = AlarmMath.nextTrigger(a, now, zone)
        // A skip that has passed is history.
        val kept = sorted.map { if (it.skipUntil in 1L..now) it.copy(skipUntil = 0L) else it }
        _alarms.value = kept
        save(kept)
        val next = nextAt.values.minOrNull() ?: 0L
        _nextAlarmAt.value = next
        TimeBus.nextAlarmAt = next
        try {
            if (next > 0L) AlarmScheduler.scheduleAlarm(app, next) else AlarmScheduler.cancelAlarm(app)
            // The morning light has its own entry; if that one fails, the alarm itself still rings.
            val dawn = kept.filter { it.enabled && it.dawnMinutes > 0 && it.snoozeUntil <= now }
                .mapNotNull { a -> nextAt[a.id]?.minus(a.dawnMinutes * 60_000L)?.takeIf { it > now } }.minOrNull() ?: 0L
            if (dawn > 0L) AlarmScheduler.scheduleDawn(app, dawn) else AlarmScheduler.cancelDawn(app)
        } catch (e: Exception) {
            Log.e(TAG, "scheduling failed", e)
        }
    }

    private fun load() {
        val root = store.read() ?: return
        nextId = root.optInt("nextId", 1).coerceAtLeast(1)
        val arr = root.optJSONArray("alarms") ?: JSONArray()
        val list = ArrayList<Alarm>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val a = try { decode(o) } catch (e: Exception) { Log.w(TAG, "skipping bad alarm", e); continue }
            list += a
            if (a.id >= nextId) nextId = a.id + 1
            val t = o.optLong("nextAt", 0L)
            if (a.enabled && t > 0L) nextAt[a.id] = t
        }
        _alarms.value = list.sortedWith(compareBy<Alarm>({ it.hour }, { it.minute }, { it.id }))
    }

    private fun save(list: List<Alarm>) {
        val arr = JSONArray()
        for (a in list) arr.put(encode(a).put("nextAt", nextAt[a.id] ?: 0L))
        store.write(JSONObject().put("v", 1).put("nextId", nextId).put("alarms", arr))
    }

    private fun encode(a: Alarm): JSONObject = JSONObject()
        .put("id", a.id)
        .put("hour", a.hour)
        .put("minute", a.minute)
        .put("days", a.days)
        .put("enabled", a.enabled)
        .put("label", a.label)
        .put("tone", a.tone.name)
        .put("ramp", a.rampSeconds)
        .put("vibrate", a.vibrate)
        .put("theme", a.style?.name ?: "")
        .put("snoozeUntil", a.snoozeUntil)
        .put("snoozeMinutes", a.snoozeMinutes)
        .put("skipUntil", a.skipUntil)
        .put("dawn", a.dawnMinutes)
        .put("task", a.task.name)

    private fun decode(o: JSONObject): Alarm {
        val d = Alarm(id = 0, hour = 0, minute = 0)
        return Alarm(
            id = o.getInt("id"),
            hour = o.getInt("hour").coerceIn(0, 23),
            minute = o.getInt("minute").coerceIn(0, 59),
            days = o.optInt("days", 0) and AlarmMath.EVERY_DAY,
            enabled = o.optBoolean("enabled", true),
            label = o.optString("label", ""),
            tone = AlarmTone.entries.firstOrNull { it.name == o.optString("tone") } ?: d.tone,
            rampSeconds = o.optInt("ramp", d.rampSeconds),
            vibrate = o.optBoolean("vibrate", d.vibrate),
            style = StyleId.of(o.optString("theme")),
            snoozeUntil = o.optLong("snoozeUntil", 0L),
            snoozeMinutes = o.optInt("snoozeMinutes", d.snoozeMinutes),
            skipUntil = o.optLong("skipUntil", 0L),
            dawnMinutes = o.optInt("dawn", d.dawnMinutes),
            task = WakeTask.entries.firstOrNull { it.name == o.optString("task") } ?: d.task,
        )
    }
}
