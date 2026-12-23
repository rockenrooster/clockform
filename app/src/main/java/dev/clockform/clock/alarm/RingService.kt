package dev.clockform.clock.alarm

import android.app.ActivityManager
import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import dev.clockform.clock.R
import dev.clockform.clock.audio.AlarmVoice
import dev.clockform.clock.core.AlarmTone
import dev.clockform.clock.core.SettingsStore
import dev.clockform.clock.core.WakeTask
import dev.clockform.clock.core.TimerSnapshot
import dev.clockform.clock.haptics.Haptics
import java.time.ZoneId

/**
 * The ringing engine. Started by [AlarmReceiver] with startForegroundService the moment an alarm or the timer
 * fires (setAlarmClock grants the background FGS-start exemption), it goes foreground (mediaPlayback) with the
 * full-screen-intent notification, holds a partial wake lock, plays [AlarmVoice] on the alarm stream, pulses
 * vibration, and keeps ringing whether or not [RingActivity] ever appears. Dismiss / snooze come from the
 * activity or the notification. Alarms auto-silence after 10 minutes (reported missed), the timer after 5.
 *
 * Overlaps: alarms firing within a minute of the current alarm join it; an alarm pre-empts a ringing timer;
 * anything else queues and rings when the current one ends (unless it has gone stale, then it is reported missed).
 * During a phone call the voice waits and a quiet in-call cue plays instead.
 *
 * Every method runs on the main thread.
 */
class RingService : Service() {

    companion object {
        const val ACTION_RING = "dev.clockform.clock.alarm.action.RING"
        const val EXTRA_KIND = "dev.clockform.clock.alarm.extra.KIND"
        const val EXTRA_IDS = "dev.clockform.clock.alarm.extra.IDS"
        const val EXTRA_SNOOZED = "dev.clockform.clock.alarm.extra.SNOOZED"
        const val EXTRA_TOKEN = "dev.clockform.clock.alarm.extra.TOKEN"
        const val EXTRA_UNTIL = "dev.clockform.clock.alarm.extra.UNTIL"
        const val EXTRA_FIRED_AT = "dev.clockform.clock.alarm.extra.FIRED_AT"

        const val ALARM_SILENCE_MS = 10 * 60_000L
        const val TIMER_SILENCE_MS = 5 * 60_000L
        private const val MERGE_WINDOW_MS = 60_000L
        private const val TICK_MS = 100L
        /** How long a quiet ring notification waits for the directly launched ring screen before going full-screen. */
        private const val ESCALATE_MS = 1_500L
        private const val TIMER_RAMP_SECONDS = 3
        /** The light stays this long past the alarm's time if, against all odds, the alarm does not take over. */
        private const val DAWN_SLACK_MS = 90_000L

        /** The running service (main thread), null when not ringing. */
        @Volatile internal var instance: RingService? = null
            private set

        internal fun ringAlarms(context: Context, ids: IntArray, snoozed: Boolean) =
            launch(context, ringIntent(context, RingKind.ALARM, ids, snoozed))

        /** Timers [ids] just finished (ended together: they ring as one). */
        internal fun ringTimers(context: Context, ids: IntArray) =
            launch(context, ringIntent(context, RingKind.TIMER, ids, false))

        /** Morning light for alarm [id], which is due at [untilWall]. */
        internal fun dawn(context: Context, id: Int, untilWall: Long) =
            launch(context, ringIntent(context, RingKind.DAWN, intArrayOf(id), false).putExtra(EXTRA_UNTIL, untilWall))

        /** Timer [timerId] was handled elsewhere (reset, restarted, removed): stop ringing it without side effects. */
        internal fun endTimerQuietly(timerId: Int) {
            instance?.endTimerQuietlyInternal(timerId)
        }

        private fun ringIntent(context: Context, kind: RingKind, ids: IntArray, snoozed: Boolean): Intent =
            Intent(context, RingService::class.java)
                .setAction(ACTION_RING)
                .putExtra(EXTRA_KIND, kind.name)
                .putExtra(EXTRA_IDS, ids)
                .putExtra(EXTRA_SNOOZED, snoozed)
                .putExtra(EXTRA_TOKEN, SystemClock.elapsedRealtimeNanos())
                .putExtra(EXTRA_FIRED_AT, System.currentTimeMillis())

        private fun launch(context: Context, intent: Intent) {
            val svc = instance
            if (svc != null) {
                svc.handleRing(intent)
                return
            }
            try {
                context.startForegroundService(intent)
            } catch (e: Exception) {
                if (intent.getStringExtra(EXTRA_KIND) == RingKind.DAWN.name) { Log.w(TAG, "no dawn light: the service may not start", e); return }
                // e.g. ForegroundServiceStartNotAllowedException when the alarm was delivered inexactly.
                Log.e(TAG, "ring service could not start; posting the full-screen notification instead", e)
                val session = buildSession(context, intent) ?: return
                Notifications.postRingFallback(context, session, intent)
            }
        }

        /** Builds the session an [ACTION_RING] intent describes, or null if nothing is left to ring. */
        internal fun buildSession(context: Context, intent: Intent): RingSession? {
            val kind = RingKind.entries.firstOrNull { it.name == intent.getStringExtra(EXTRA_KIND) } ?: return null
            val token = intent.getLongExtra(EXTRA_TOKEN, 0L)
            val firedAt = intent.getLongExtra(EXTRA_FIRED_AT, System.currentTimeMillis())
            // Map the fire's wall time onto elapsedRealtime (robust when the session is built later, e.g. fallback).
            val firedElapsed = SystemClock.elapsedRealtime() - (System.currentTimeMillis() - firedAt).coerceAtLeast(0L)
            val appStyle = SettingsStore.value.style
            return when (kind) {
                RingKind.ALARM -> {
                    val ids = intent.getIntArrayExtra(EXTRA_IDS) ?: return null
                    val alarms = ids.toList().mapNotNull { AlarmRepository.get(it) }
                    if (alarms.isEmpty()) return null
                    val first = alarms.first()
                    val snoozed = intent.getBooleanExtra(EXTRA_SNOOZED, false)
                    val minute = if (snoozed) AlarmMath.minuteOfDay(firedAt, ZoneId.systemDefault()) else first.hour * 60 + first.minute
                    if (!snoozed) alarms.forEach { snoozeCounts.remove(it.id) }
                    val snoozes = if (snoozed) (snoozeCounts[first.id] ?: 1).coerceAtLeast(1) else 0
                    RingSession(
                        token = token,
                        kind = kind,
                        alarms = alarms,
                        title = alarmTitle(context, alarms.map { it.label }),
                        subtitle = TimeText.clock(context, minute / 60, minute % 60),
                        minuteOfDay = minute,
                        tone = first.tone,
                        rampSeconds = first.rampSeconds,
                        vibrate = alarms.any { it.vibrate },
                        style = first.style ?: appStyle,
                        firedElapsed = firedElapsed,
                        snoozes = snoozes,
                        snoozeMinutes = first.snoozeMinutes,
                        task = alarms.map { it.task }.maxByOrNull { it.ordinal } ?: WakeTask.NONE,
                    )
                }
                RingKind.DAWN -> {
                    val a = intent.getIntArrayExtra(EXTRA_IDS)?.firstOrNull()?.let { AlarmRepository.get(it) } ?: return null
                    val until = intent.getLongExtra(EXTRA_UNTIL, 0L)
                    if (until <= System.currentTimeMillis()) return null
                    RingSession(
                        token = token, kind = kind, alarms = listOf(a),
                        title = a.label.ifBlank { context.getString(R.string.dawn_title) },
                        subtitle = context.getString(R.string.dawn_until, TimeText.clockAt(context, until)),
                        minuteOfDay = -1, tone = a.tone, rampSeconds = 0, vibrate = false, style = a.style ?: appStyle,
                        firedElapsed = firedElapsed, fromWall = firedAt, untilWall = until,
                    )
                }
                RingKind.TIMER -> {
                    val ids = intent.getIntArrayExtra(EXTRA_IDS)?.toList().orEmpty()
                    val rung = ringingTimers(ids)
                    if (rung.isEmpty()) return null
                    val (title, subtitle) = timerTexts(context, rung)
                    RingSession(
                        token = token,
                        kind = kind,
                        alarms = emptyList(),
                        title = title,
                        subtitle = subtitle,
                        minuteOfDay = -1,
                        tone = AlarmTone.of(appStyle),
                        rampSeconds = TIMER_RAMP_SECONDS,
                        vibrate = true,
                        style = appStyle,
                        firedElapsed = firedElapsed,
                        timerIds = rung.map { it.id },
                    )
                }
            }
        }

        /** The timers among [ids] that are still ringing. */
        private fun ringingTimers(ids: List<Int>): List<TimerSnapshot> =
            ids.distinct().mapNotNull { TimerController.get(it) }.filter { it.state == TimerSnapshot.State.RINGING }

        /** One timer: its label (or "Time's up") over its length. Several: "Time's up" over their names. */
        private fun timerTexts(context: Context, rung: List<TimerSnapshot>): Pair<String, String> {
            val done = context.getString(R.string.timer_done)
            if (rung.size == 1) {
                val t = rung[0]
                return t.label.ifBlank { done } to context.getString(R.string.timer_running, TimeText.duration(t.durationMs))
            }
            return done to rung.joinToString(" · ") { Notifications.timerName(context, it) }
        }

        /** Snoozes so far per alarm id, for the ring screen's caption (in memory; "snoozed" if the process died). */
        private val snoozeCounts = HashMap<Int, Int>()

        private fun alarmTitle(context: Context, labels: List<String>): String {
            val named = labels.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            return if (named.isEmpty()) context.getString(R.string.alarm_title) else named.joinToString(" · ")
        }
    }

    private enum class EndReason { DISMISS, SNOOZE, ADD_MINUTE, TIMEOUT, PREEMPTED, QUIET }

    private class Active(var session: RingSession) {
        val startedElapsed: Long = SystemClock.elapsedRealtime()
        var voice: AlarmVoice? = null
        var ringtone: Ringtone? = null
        var focus: AudioFocusRequest? = null
        var callTone: ToneGenerator? = null
        var inCall = false
        var voiceStarts = 0
        var ticks = 0
    }

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var audio: AudioManager
    private var wakeLock: PowerManager.WakeLock? = null
    private var current: Active? = null
    private val queue = ArrayDeque<RingSession>()
    private var isForeground = false
    private var noteId = Notifications.ID_RING
    private var lastStartId = 0
    private var notice = Notifications.RingNotice.FULL_SCREEN

    private val alarmAttributes: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        audio = getSystemService(AudioManager::class.java)
        AlarmRepository.init(this)
        Notifications.ensureChannels(this) // whatever happened to them since: nothing below may fail for want of one
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        instance = this
        lastStartId = startId
        if (flags and START_FLAG_REDELIVERY != 0) Log.w(TAG, "the process died while this rang; ringing on")
        if (intent?.action == ACTION_RING) handleRing(intent)
        if (current == null) {
            // Nothing (left) to ring: still honour the startForegroundService contract, then leave.
            if (!isForeground) promote(placeholder())
            shutdown()
        }
        // If the process dies while an alarm rings, Android starts the service again with the same order. (A timer that has
        // rung is reported by TimerController; the morning light is not worth it.)
        return if (current?.session?.kind == RingKind.ALARM) START_REDELIVER_INTENT else START_NOT_STICKY
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        val a = current
        current = null
        if (a != null) {
            stopSound(a)
            if (a.session.kind == RingKind.TIMER) TimerController.silenceRung(a.session.timerIds, missed = false)
        }
        // Timers waiting their turn are in RINGING state too: don't leave them stuck there.
        for (q in queue) if (q.kind == RingKind.TIMER) TimerController.silenceRung(q.timerIds, missed = false)
        queue.clear()
        handler.removeCallbacksAndMessages(null)
        RingState.levelSource = null
        RingState.publish(null)
        try { Haptics.alarmPulse(0f) } catch (_: Throwable) { }
        releaseWakeLock()
        JsonFile.settle()
        super.onDestroy()
    }

    // ---- entry points (main thread) ----

    internal fun handleRing(intent: Intent) {
        val firedAt = intent.getLongExtra(EXTRA_FIRED_AT, System.currentTimeMillis())
        if (System.currentTimeMillis() - firedAt > ALARM_SILENCE_MS) {
            Log.i(TAG, "stale ring request ignored")
            return
        }
        if (!RingState.claim(intent.getLongExtra(EXTRA_TOKEN, 0L))) return
        val session = buildSession(this, intent) ?: return
        accept(session)
    }

    internal fun dismiss() = end(EndReason.DISMISS)

    /** The current alarm wants proof of being awake: only the ring screen can stop it. */
    internal val needsTask: Boolean get() = current?.session?.let { it.kind == RingKind.ALARM && it.task != WakeTask.NONE } == true

    internal fun hush(on: Boolean) { current?.voice?.hush = on }

    /** Brings the ring screen up (from the notification's Dismiss when there is a task to do). */
    internal fun openScreen() {
        try {
            startActivity(Intent(this, RingActivity::class.java).putExtra(RingActivity.EXTRA_TASK, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION))
        } catch (e: Exception) { Log.i(TAG, "ring screen refused", e) }
    }

    internal fun snoozeOrExtend() =
        end(if (current?.session?.kind == RingKind.TIMER) EndReason.ADD_MINUTE else EndReason.SNOOZE)

    private fun endTimerQuietlyInternal(timerId: Int) {
        // Drop it from waiting sessions (and drop sessions left empty).
        val waiting = queue.map { q ->
            if (q.kind == RingKind.TIMER && timerId in q.timerIds) q.copy(timerIds = q.timerIds - timerId) else q
        }.filterNot { it.kind == RingKind.TIMER && it.timerIds.isEmpty() }
        queue.clear()
        queue.addAll(waiting)

        val a = current ?: return
        if (a.session.kind != RingKind.TIMER || timerId !in a.session.timerIds) return
        val remaining = a.session.timerIds - timerId
        if (remaining.isEmpty()) {
            stopActive(EndReason.QUIET)
            next()
            return
        }
        // Others that ended with it keep ringing, renamed.
        retitleTimers(a, remaining)
    }

    // ---- sessions ----

    private fun accept(session: RingSession) {
        val a = current
        when {
            a == null -> begin(session)
            // Whatever really rings takes over from the morning light, seamlessly.
            a.session.kind == RingKind.DAWN -> if (session.kind != RingKind.DAWN) { stopActive(EndReason.QUIET); begin(session) }
            session.kind == RingKind.DAWN -> Unit
            a.session.kind == RingKind.ALARM && session.kind == RingKind.ALARM &&
                session.firedElapsed - a.startedElapsed < MERGE_WINDOW_MS -> merge(a, session)
            // Another timer finished while one rings: they ring together (named together).
            a.session.kind == RingKind.TIMER && session.kind == RingKind.TIMER -> {
                retitleTimers(a, (a.session.timerIds + session.timerIds).distinct())
                // The newcomer gets its full ring time before the shared auto-silence.
                handler.removeCallbacks(silencer)
                handler.postDelayed(silencer, TIMER_SILENCE_MS)
            }
            a.session.kind == RingKind.TIMER && session.kind == RingKind.ALARM -> {
                // An alarm outranks a finished timer: the timer is reported, the alarm takes the stage.
                stopActive(EndReason.PREEMPTED)
                begin(session)
            }
            else -> queue.addLast(session)
        }
    }

    private fun merge(a: Active, extra: RingSession) {
        val alarms = (a.session.alarms + extra.alarms).distinctBy { it.id }
        a.session = a.session.copy(
            alarms = alarms,
            title = alarmTitle(this, alarms.map { it.label }),
            vibrate = a.session.vibrate || extra.vibrate,
            task = maxOf(a.session.task, extra.task),
        )
        RingState.publish(a.session)
        present(a.session)
    }

    /** Points timer session [a] at [ids] (still ringing ones only) and refreshes its names everywhere. */
    private fun retitleTimers(a: Active, ids: List<Int>) {
        val rung = ringingTimers(ids)
        if (rung.isEmpty()) {
            stopActive(EndReason.QUIET)
            next()
            return
        }
        val (title, subtitle) = timerTexts(this, rung)
        a.session = a.session.copy(timerIds = rung.map { it.id }, title = title, subtitle = subtitle)
        RingState.publish(a.session)
        present(a.session)
    }

    private fun begin(session: RingSession) {
        val a = Active(session)
        current = a
        acquireWakeLock()
        present(session)
        val silent = session.kind == RingKind.DAWN
        if (silent) Unit else if (isInCall()) enterCall(a) else startVoice(a)
        RingState.levelSource = if (silent) null else ({ levelOf(a) })
        RingState.publish(session)
        handler.removeCallbacks(ticker)
        if (!silent) handler.post(ticker)
        handler.removeCallbacks(silencer)
        handler.postDelayed(silencer, when (session.kind) {
            RingKind.ALARM -> ALARM_SILENCE_MS
            RingKind.TIMER -> TIMER_SILENCE_MS
            RingKind.DAWN -> (session.untilWall - System.currentTimeMillis()).coerceAtLeast(0L) + DAWN_SLACK_MS
        })
    }

    private fun end(reason: EndReason) {
        if (current == null) {
            if (queue.isEmpty()) shutdown()
            return
        }
        stopActive(reason)
        next()
    }

    /** Silences the current session and applies the outcome of [reason]. Does not start the next one. */
    private fun stopActive(reason: EndReason) {
        val a = current ?: return
        current = null
        RingState.levelSource = null
        handler.removeCallbacks(ticker)
        handler.removeCallbacks(silencer)
        stopSound(a)
        val s = a.session
        when (s.kind) {
            RingKind.ALARM -> when (reason) {
                EndReason.SNOOZE, EndReason.ADD_MINUTE -> {
                    s.alarms.forEach { snoozeCounts[it.id] = (snoozeCounts[it.id] ?: 0) + 1 }
                    AlarmRepository.snooze(s.alarms.map { it.id }, System.currentTimeMillis() + s.snoozeMinutes * 60_000L)
                }
                EndReason.TIMEOUT, EndReason.PREEMPTED -> {
                    s.alarms.forEach { snoozeCounts.remove(it.id) }
                    s.alarms.forEach { Notifications.postMissedAlarm(this, it) }
                }
                EndReason.DISMISS -> s.alarms.forEach { snoozeCounts.remove(it.id) }
                EndReason.QUIET -> Unit
            }
            RingKind.TIMER -> when (reason) {
                EndReason.ADD_MINUTE, EndReason.SNOOZE -> TimerController.restartRung(s.timerIds, 60_000L)
                EndReason.TIMEOUT, EndReason.PREEMPTED -> TimerController.silenceRung(s.timerIds, missed = true)
                EndReason.DISMISS -> TimerController.dismissRung(s.timerIds)
                EndReason.QUIET -> Unit
            }
            RingKind.DAWN -> if (reason == EndReason.DISMISS) s.alarms.forEach { AlarmRepository.alreadyAwake(it.id) }
        }
    }

    /** Starts the next queued session, or shuts down. */
    private fun next() {
        val now = SystemClock.elapsedRealtime()
        while (queue.isNotEmpty()) {
            val s = queue.removeFirst()
            val limit = if (s.kind == RingKind.ALARM) ALARM_SILENCE_MS else TIMER_SILENCE_MS
            if (now - s.firedElapsed > limit) {
                if (s.kind == RingKind.ALARM) {
                    s.alarms.forEach { Notifications.postMissedAlarm(this, it) }
                } else {
                    TimerController.silenceRung(s.timerIds, missed = true)
                }
                continue
            }
            begin(s)
            return
        }
        shutdown()
    }

    private fun shutdown() {
        // New ring requests from here on go through startForegroundService (they may race with our stop).
        if (instance === this) instance = null
        handler.removeCallbacks(ticker)
        handler.removeCallbacks(silencer)
        handler.removeCallbacks(escalate)
        notice = Notifications.RingNotice.FULL_SCREEN
        RingState.levelSource = null
        RingState.publish(null)
        try { Haptics.alarmPulse(0f) } catch (_: Throwable) { }
        releaseWakeLock()
        stopForeground(STOP_FOREGROUND_REMOVE)
        isForeground = false
        noteId = Notifications.ID_RING
        // Only stops if no newer start request is pending (that one will then ring).
        stopSelf(lastStartId)
    }

    // ---- sound, vibration, calls ----

    private val ticker = object : Runnable {
        override fun run() {
            val a = current ?: return
            a.ticks++
            val level = levelOf(a)
            if (a.ticks % 10 == 0) {
                val call = isInCall()
                if (call && !a.inCall) {
                    stopVoice(a)
                    enterCall(a)
                } else if (!call && a.inCall) {
                    leaveCall(a)
                    startVoice(a)
                }
            }
            if (a.inCall) {
                if (a.ticks % 40 == 1) {
                    try { a.callTone?.startTone(ToneGenerator.TONE_PROP_BEEP2, 400) } catch (_: Exception) { }
                }
            } else if (a.session.vibrate && a.ticks % 15 == 1) {
                try { Haptics.alarmPulse(level.coerceAtLeast(0.35f)) } catch (t: Throwable) { Log.w(TAG, "alarm pulse failed", t) }
            }
            handler.postDelayed(this, TICK_MS)
        }
    }

    private val silencer = Runnable { end(EndReason.TIMEOUT) }

    private fun levelOf(a: Active): Float {
        a.voice?.let { v -> return try { v.level } catch (_: Throwable) { 1f } }
        return when {
            a.ringtone != null -> 1f
            a.inCall -> 0.15f
            else -> 0f
        }
    }

    private fun startVoice(a: Active) {
        dev.clockform.clock.audio.Sound.stopPreview()
        dev.clockform.clock.audio.Sound.wakeUp()
        requestFocus(a)
        // After a call interruption, come back sooner than the full gentle ramp.
        val ramp = if (a.voiceStarts > 0) minOf(a.session.rampSeconds, 10) else a.session.rampSeconds
        a.voiceStarts++
        try {
            a.voice = AlarmVoice(this, a.session.tone, ramp).also { it.start() }
        } catch (t: Throwable) {
            Log.e(TAG, "alarm voice failed; falling back to the system alarm sound", t)
            a.voice = null
            a.ringtone = systemRingtone()?.also {
                try { it.play() } catch (e: Exception) { Log.e(TAG, "system alarm sound failed too", e) }
            }
        }
    }

    private fun stopVoice(a: Active) {
        // The wake vibration loops until told to stop: stop it with the sound (dismiss, snooze, timeout, a call).
        try { Haptics.alarmPulse(0f) } catch (t: Throwable) { Log.w(TAG, "alarm pulse stop failed", t) }
        try { a.voice?.stop() } catch (t: Throwable) { Log.w(TAG, "voice stop failed", t) }
        a.voice = null
        try { a.ringtone?.stop() } catch (_: Exception) { }
        a.ringtone = null
        a.focus?.let { try { audio.abandonAudioFocusRequest(it) } catch (_: Exception) { } }
        a.focus = null
    }

    private fun stopSound(a: Active) {
        stopVoice(a)
        leaveCall(a)
    }

    private fun requestFocus(a: Active) {
        if (a.focus != null) return
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(alarmAttributes)
            .setOnAudioFocusChangeListener({ /* alarms keep ringing; calls are handled via the audio mode */ }, handler)
            .build()
        try {
            audio.requestAudioFocus(req)
            a.focus = req
        } catch (e: Exception) {
            Log.w(TAG, "audio focus request failed", e)
        }
    }

    private fun systemRingtone(): Ringtone? = try {
        val uri = RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        RingtoneManager.getRingtone(this, uri)?.apply {
            audioAttributes = alarmAttributes
            isLooping = true
        }
    } catch (e: Exception) {
        Log.e(TAG, "no system alarm sound available", e)
        null
    }

    private fun isInCall(): Boolean = when (audio.mode) {
        AudioManager.MODE_IN_CALL, AudioManager.MODE_IN_COMMUNICATION,
        AudioManager.MODE_RINGTONE, AudioManager.MODE_CALL_SCREENING -> true
        else -> false
    }

    private fun enterCall(a: Active) {
        a.inCall = true
        if (a.callTone == null) {
            a.callTone = try { ToneGenerator(AudioManager.STREAM_VOICE_CALL, 35) } catch (e: Exception) { null }
        }
    }

    private fun leaveCall(a: Active) {
        a.inCall = false
        try { a.callTone?.release() } catch (_: Exception) { }
        a.callTone = null
    }

    /**
     * Posts the ring notification at the right loudness and brings up the ring screen. With our ring screen on
     * top (or about to be: the app is visible, so the direct launch below succeeds) the notification goes to the
     * quiet channel: a heads-up would only duplicate the controls over the scene. If the screen has not appeared
     * after [ESCALATE_MS], it is re-posted with the full-screen intent. Otherwise (asleep, locked, another app)
     * the full-screen intent is the way in.
     */
    private fun present(session: RingSession) {
        handler.removeCallbacks(escalate)
        val screenUp = RingActivity.visible
        val launching = !screenUp && appVisible()
        notice = if (screenUp || launching) Notifications.RingNotice.QUIET else Notifications.RingNotice.FULL_SCREEN
        post(Notifications.ring(this, session, notice))
        showRingScreen()
        if (launching) handler.postDelayed(escalate, ESCALATE_MS)
    }

    private val escalate = Runnable {
        val a = current ?: return@Runnable
        if (RingActivity.visible) return@Runnable
        notice = Notifications.RingNotice.FULL_SCREEN
        post(Notifications.ring(this, a.session, notice))
    }

    /**
     * The ring screen became visible (quiet notification) or was left while still ringing (heads-up again, but no
     * full-screen intent, so leaving it never relaunches it in a loop).
     */
    internal fun onRingScreenVisible(visible: Boolean) {
        val a = current ?: return
        handler.removeCallbacks(escalate)
        val want = if (visible) Notifications.RingNotice.QUIET else Notifications.RingNotice.HEADS_UP
        if (want == notice) return
        notice = want
        promote(Notifications.ring(this, a.session, want))
    }

    /** True while one of our activities is in the foreground (visible and resumed or about to be). */
    private fun appVisible(): Boolean = try {
        val info = ActivityManager.RunningAppProcessInfo()
        ActivityManager.getMyMemoryState(info)
        info.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
    } catch (_: Exception) {
        false
    }

    /**
     * The full-screen intent only launches [RingActivity] when the device is idle or locked; while someone is
     * using the phone (e.g. with ClockForm open) Android shows just the heads-up. So also try a direct launch:
     * allowed while the app has a visible window, silently refused otherwise (then the notification stays the
     * way in). Skipped when the ring screen is already up; singleInstance makes any repeat a harmless onNewIntent.
     */
    private fun showRingScreen() {
        if (RingActivity.active) return
        try {
            startActivity(
                Intent(this, RingActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION),
            )
        } catch (e: Exception) {
            Log.i(TAG, "ring screen not launched directly (${e.javaClass.simpleName}); the notification remains", e)
        }
    }

    // ---- foreground, wake lock ----

    /**
     * Android opens the full screen (and wakes the display) only for a notification that is new. After an ignored timer or
     * the morning light one is already there, perhaps with the display off: what follows takes the other number. The
     * service stays in the foreground all the while.
     */
    private fun post(n: Notification) {
        if (isForeground && notice == Notifications.RingNotice.FULL_SCREEN) noteId = if (noteId == Notifications.ID_RING) Notifications.ID_RING_NEXT else Notifications.ID_RING
        promote(n)
    }

    private fun promote(n: Notification) {
        try {
            startForeground(noteId, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            isForeground = true
        } catch (e: Exception) {
            Log.e(TAG, "startForeground failed", e)
        }
    }

    private fun placeholder(): Notification =
        Notification.Builder(this, Notifications.CHANNEL_UPCOMING)
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setContentTitle(getString(R.string.alarm_title))
            .setCategory(Notification.CATEGORY_ALARM)
            .setLocalOnly(true)
            .build()

    private fun acquireWakeLock() {
        val wl = wakeLock ?: getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ClockForm:ring")
            .also {
                it.setReferenceCounted(false)
                wakeLock = it
            }
        // Re-armed per session; the timeout is a safety net, shutdown releases it.
        wl.acquire(maxOf(ALARM_SILENCE_MS, (current?.session?.untilWall ?: 0L) - System.currentTimeMillis()) + 120_000L)
    }

    private fun releaseWakeLock() {
        wakeLock?.let { if (it.isHeld) try { it.release() } catch (_: Exception) { } }
    }
}
