package dev.clockform.clock.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Process
import android.os.SystemClock
import dev.clockform.clock.core.AlarmTone
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.min

/**
 * Streams a generated alarm piece on the system ALARM stream (USAGE_ALARM), independent of the app's own volume
 * settings, building up over [rampSeconds] and evolving until [stop]. Everything runs on its own audio thread:
 * [start] and [stop] return immediately, never throw, and work from a cold foreground service.
 *
 * [level] is the build-up progress 0..1 for visuals.
 */
class AlarmVoice private constructor(
    context: Context,
    private val tone: AlarmTone,
    private val rampSeconds: Int,
    private val previewSeconds: Float,
    private val previewGain: Float,
) {
    constructor(context: Context, tone: AlarmTone, rampSeconds: Int) : this(context, tone, rampSeconds, 0f, 1f)

    private val appContext: Context = context.applicationContext ?: context
    private val started = AtomicBoolean(false)
    @Volatile private var stopRequested = false
    @Volatile private var levelValue = 0f

    /** Current loudness build-up 0..1 (0 = just started, 1 = ramp complete). */
    val level: Float get() = levelValue

    /** True once the voice has finished (stopped, or a preview ran out). */
    @Volatile var finished = false
        private set

    fun start() {
        if (!started.compareAndSet(false, true)) return
        try {
            Thread({ runSafely() }, "clockform-alarm").start()
        } catch (_: Throwable) {
            finished = true
        }
    }

    /** Softer while the sleeper works at the wake-up task; the build-up goes on underneath. */
    @Volatile var hush = false
    private var hushed = 1f

    fun stop() {
        stopRequested = true
    }

    private fun runSafely() {
        try {
            run()
        } catch (_: Throwable) {
            // Never propagate: the ring service keeps its notification/vibration regardless.
        } finally {
            finished = true
        }
    }

    private val isPreview get() = previewSeconds > 0f

    private fun run() {
        try { Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO) } catch (_: Throwable) { }
        val am = try { appContext.getSystemService(AudioManager::class.java) } catch (_: Throwable) { null }
        val sr = (try { am?.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull() } catch (_: Throwable) { null } ?: 48000)
            .coerceIn(22050, 96000)
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()

        val focus = if (!isPreview && am != null) requestFocus(am, attrs) else null
        if (!isPreview) Ringing.add(this)
        var leadGain = if (isPreview) 1f else 0f
        val synth = AlarmSynth(sr.toFloat(), tone, if (isPreview) 60 else rampSeconds, if (isPreview) 0.97f else 0f)
        val block = 1024
        val l = FloatArray(block)
        val r = FloatArray(block)
        val outF = FloatArray(block * 2)
        var outS: ShortArray? = null
        val startedAt = SystemClock.elapsedRealtime()

        var out: Output? = null
        var attempts = 0
        var stopFade = -1f // seconds of fade-out remaining once stopping; -1 = not stopping
        var elapsedSec = 0f
        val fadeOutSec = if (isPreview) 1.2f else 0.25f
        try {
            while (true) {
                if (out == null) {
                    out = openOutput(attrs, sr, block)
                    if (out == null) {
                        // Couldn't open the stream: retry, keep the visual level moving meanwhile.
                        attempts++
                        val sec = (SystemClock.elapsedRealtime() - startedAt) / 1000f
                        levelValue = if (rampSeconds <= 0) 1f else clamp01(sec / rampSeconds)
                        if (stopRequested || (isPreview && attempts > 3)) break
                        Thread.sleep(if (attempts < 5) 150L else 1000L)
                        continue
                    }
                    if (!out.float) outS = ShortArray(block * 2)
                }
                if (stopRequested && stopFade < 0f) { stopFade = fadeOutSec; Ringing.remove(this) }
                if (isPreview && stopFade < 0f && elapsedSec >= previewSeconds - fadeOutSec) stopFade = fadeOutSec

                synth.render(l, r, block)
                if (!isPreview) levelValue = synth.level

                val dt = block.toFloat() / sr
                // Only the longest-ringing voice is audible; the others stay silent (still evolving) and take
                // over with a crossfade when it stops, so simultaneous timers/alarms never stack or clash.
                val lead0 = leadGain
                val leadTarget = if (isPreview || Ringing.isLeader(this)) 1f else 0f
                leadGain = if (leadTarget > leadGain) min(leadTarget, leadGain + dt / 1.2f) else max(leadTarget, leadGain - dt / 0.6f)
                if (stopFade >= 0f && !isPreview) leadGain = lead0 // the stop fade handles the exit
                val leadStep = (leadGain - lead0) / block
                val hush0 = hushed; hushed += (if (hush) 0.22f else 1f).minus(hushed).coerceIn(-dt / 0.8f, dt / 1.6f); val hushStep = (hushed - hush0) / block
                for (i in 0 until block) {
                    val t = elapsedSec + i.toFloat() / sr
                    var g = if (Sound.mute) 0f else previewGain * (lead0 + leadStep * i) * (hush0 + hushStep * i)
                    if (isPreview) g *= min(1f, t / 0.35f)
                    if (stopFade >= 0f) g *= max(0f, (stopFade - i.toFloat() / sr) / fadeOutSec)
                    outF[2 * i] = l[i] * g
                    outF[2 * i + 1] = r[i] * g
                }
                elapsedSec += dt

                val o = out
                val ok = if (o.float) {
                    o.track.write(outF, 0, outF.size, AudioTrack.WRITE_BLOCKING) >= 0
                } else {
                    val s = outS!!
                    for (i in outF.indices) s[i] = (outF[i].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
                    o.track.write(s, 0, s.size, AudioTrack.WRITE_BLOCKING) >= 0
                }
                if (!o.playing) { try { o.track.play(); o.playing = true } catch (_: Throwable) { } }
                if (!ok) { o.close(); out = null; continue }

                if (stopFade >= 0f) {
                    stopFade -= dt
                    if (stopFade <= 0f) break
                }
            }
            // Let the device play out what is buffered (the fade tail), then stop.
            out?.let { o ->
                try { Thread.sleep(60L) } catch (_: InterruptedException) { }
                o.close()
            }
        } finally {
            if (!isPreview) Ringing.remove(this)
            out?.close()
            if (focus != null && am != null) try { am.abandonAudioFocusRequest(focus) } catch (_: Throwable) { }
        }
    }

    private class Output(val track: AudioTrack, val float: Boolean) {
        var playing = false
        private var closed = false
        fun close() {
            if (closed) return
            closed = true
            try { track.pause() } catch (_: Throwable) { }
            try { track.flush() } catch (_: Throwable) { }
            try { track.release() } catch (_: Throwable) { }
        }
    }

    private fun openOutput(attrs: AudioAttributes, sr: Int, block: Int): Output? {
        build(attrs, sr, block, AudioFormat.ENCODING_PCM_FLOAT, 4)?.let { return Output(it, true) }
        build(attrs, sr, block, AudioFormat.ENCODING_PCM_16BIT, 2)?.let { return Output(it, false) }
        return null
    }

    private fun build(attrs: AudioAttributes, sr: Int, block: Int, encoding: Int, bytesPerSample: Int): AudioTrack? = try {
        val fmt = AudioFormat.Builder().setEncoding(encoding).setSampleRate(sr).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build()
        val min = AudioTrack.getMinBufferSize(sr, AudioFormat.CHANNEL_OUT_STEREO, encoding)
        val bytes = max(if (min > 0) min * 2 else 0, block * 4 * 2 * bytesPerSample)
        val t = AudioTrack.Builder()
            .setAudioAttributes(attrs)
            .setAudioFormat(fmt)
            .setBufferSizeInBytes(bytes)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        if (t.state == AudioTrack.STATE_INITIALIZED) t else { t.release(); null }
    } catch (_: Throwable) {
        null
    }

    private fun requestFocus(am: AudioManager, attrs: AudioAttributes): AudioFocusRequest? = try {
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attrs)
            .setWillPauseWhenDucked(false)
            .setOnAudioFocusChangeListener { }
            .build()
        am.requestAudioFocus(req)
        req
    } catch (_: Throwable) {
        null
    }

    /** Non-preview voices in start order; the first one is the audible leader. */
    private object Ringing {
        private val voices = ArrayList<AlarmVoice>(4)
        @Volatile private var leader: AlarmVoice? = null
        fun add(v: AlarmVoice) = synchronized(this) { if (v !in voices) voices.add(v); leader = voices.firstOrNull() }
        fun remove(v: AlarmVoice) = synchronized(this) { voices.remove(v); leader = voices.firstOrNull() }
        fun isLeader(v: AlarmVoice): Boolean = leader.let { it == null || it === v }
    }

    internal companion object {
        /** A short preview (on the alarm stream) that starts already developed and fades out by itself. */
        fun preview(context: Context, tone: AlarmTone, seconds: Float = 10f, gain: Float = 0.6f): AlarmVoice =
            AlarmVoice(context, tone, 60, seconds, gain)
    }
}
