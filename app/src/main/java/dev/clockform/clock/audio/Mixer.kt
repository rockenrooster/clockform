package dev.clockform.clock.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTimestamp
import android.media.AudioTrack
import android.os.Process
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min

/**
 * One low-latency float AudioTrack at the device's native rate, fed by a dedicated urgent-audio thread that mixes
 * cue voices (per-voice gain, balance, playback rate, brightness) and the ambient engine, then limits the sum.
 * The track pauses when nothing is audible and the keep-alive window has passed, and resumes on demand.
 */
internal class Mixer(private val sr: Int, burstFrames: Int, private val ambient: AmbientEngine) {
    private class Cmd(val sample: CueSample, val gain: Float, val pan: Float, val rate: Float, val bright: Float, val tag: Int)

    private class Voice {
        var s: CueSample? = null
        var pos = 0.0
        var rate = 1.0
        var gl = 1f
        var gr = 1f
        var a = 1f
        var zl = 0f
        var zr = 0f
        var tag = -1
        var serial = 0L
        var fade = -1
    }

    private val block = burstFrames.coerceIn(64, 512)
    private val voices = Array(MAX_VOICES) { Voice() }
    private val cmds = ConcurrentLinkedQueue<Cmd>()
    private val pending = ArrayDeque<Cmd>(16)
    private val mixL = FloatArray(block)
    private val mixR = FloatArray(block)
    private val out = FloatArray(block * 2)
    private val limiter = Limiter(sr.toFloat(), 0.9f, 0.12f)
    @Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN")
    private val lock = Object()
    private var serial = 0L
    private var activeVoices = 0

    @Volatile private var running = false
    @Volatile private var foreground = false
    @Volatile private var keepAliveUntil = 0L
    @Volatile private var ducked = 1f

    /** Smoothed estimate of write-to-speaker latency in ms (what a newly queued cue waits before being heard). */
    @Volatile var latencyMs = 40f
        private set

    private var track: AudioTrack? = null
    private var framesWritten = 0L
    private var lastMaint = 0L
    private var lastUnderruns = 0
    private val ts = AudioTimestamp()
    private var duckNow = 1f

    fun start() {
        if (running) return
        running = true
        Thread(::loop, "clockform-mixer").apply { isDaemon = true; start() }
    }

    fun play(sample: CueSample, gain: Float, pan: Float, rate: Float, bright: Float, tag: Int) {
        cmds.add(Cmd(sample, gain, pan, rate, bright, tag))
        keepAliveUntil = System.nanoTime() + KEEP_ALIVE_NS
        wake()
    }

    fun setForeground(visible: Boolean) {
        foreground = visible
        if (visible) keepAliveUntil = System.nanoTime() + KEEP_ALIVE_NS
        wake()
    }

    /** Lowers everything this mixer plays (used while an alarm-tone preview plays on the alarm stream). */
    fun setDuck(gain: Float) { ducked = gain.coerceIn(0f, 1f); wake() }

    fun wake() { synchronized(lock) { lock.notifyAll() } }

    val isPlaying: Boolean get() = track?.playState == AudioTrack.PLAYSTATE_PLAYING

    private fun busy(): Boolean =
        cmds.isNotEmpty() || pending.isNotEmpty() || activeVoices > 0 || ambient.wantsAudio() ||
            (foreground && System.nanoTime() < keepAliveUntil)

    private fun loop() {
        try {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        } catch (_: Throwable) {
            try { Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO) } catch (_: Throwable) { }
        }
        while (running) {
            try {
                if (!busy()) {
                    pauseTrack()
                    synchronized(lock) { if (!busy()) lock.wait(500) }
                    continue
                }
                val t = ensureTrack()
                if (t == null) {
                    cmds.clear(); pending.clear()
                    Thread.sleep(400)
                    continue
                }
                if (t.playState != AudioTrack.PLAYSTATE_PLAYING) {
                    t.play()
                    framesWritten = 0L
                    lastMaint = System.nanoTime()
                }
                render()
                val w = t.write(out, 0, out.size, AudioTrack.WRITE_BLOCKING)
                if (w < 0) {
                    releaseTrack() // dead object (audio server restart, route change): rebuild next loop
                    continue
                }
                framesWritten += w / 2
                maintain(t)
            } catch (_: InterruptedException) {
                // keep going
            } catch (_: Throwable) {
                releaseTrack()
                try { Thread.sleep(200) } catch (_: InterruptedException) { }
            }
        }
        releaseTrack()
    }

    private fun ensureTrack(): AudioTrack? {
        track?.let { return it }
        val t = buildTrack() ?: return null
        track = t
        return t
    }

    private fun buildTrack(): AudioTrack? = try {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val fmt = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
            .setSampleRate(sr)
            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
            .build()
        val min = AudioTrack.getMinBufferSize(sr, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_FLOAT)
        val bytes = max(if (min > 0) min else 0, block * 8 * 4)
        val t = AudioTrack.Builder()
            .setAudioAttributes(attrs)
            .setAudioFormat(fmt)
            .setBufferSizeInBytes(bytes)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .build()
        if (t.state != AudioTrack.STATE_INITIALIZED) {
            t.release(); null
        } else {
            try { t.setBufferSizeInFrames(max(block * 2, (sr * 0.008f).toInt())) } catch (_: Throwable) { }
            lastUnderruns = try { t.underrunCount } catch (_: Throwable) { 0 }
            latencyMs = t.bufferSizeInFrames * 1000f / sr + 12f
            t
        }
    } catch (_: Throwable) {
        null
    }

    private fun pauseTrack() {
        val t = track ?: return
        try {
            if (t.playState == AudioTrack.PLAYSTATE_PLAYING) { t.pause(); t.flush() }
        } catch (_: Throwable) { releaseTrack() }
        framesWritten = 0L
    }

    private fun releaseTrack() {
        val t = track ?: return
        track = null
        try { t.pause() } catch (_: Throwable) { }
        try { t.release() } catch (_: Throwable) { }
        framesWritten = 0L
    }

    /** Every ~250 ms: measure output latency from the presentation timestamp; grow the buffer after underruns. */
    private fun maintain(t: AudioTrack) {
        val now = System.nanoTime()
        if (now - lastMaint < 250_000_000L) return
        lastMaint = now
        try {
            if (t.getTimestamp(ts) && ts.framePosition > 0) {
                val aheadNs = (framesWritten - ts.framePosition) * 1_000_000_000L / sr
                val ms = (ts.nanoTime + aheadNs - System.nanoTime()) / 1_000_000f
                if (ms in 2f..400f) latencyMs = latencyMs * 0.7f + ms * 0.3f
            }
            val u = t.underrunCount
            if (u > lastUnderruns) {
                lastUnderruns = u
                val cap = t.bufferCapacityInFrames
                if (t.bufferSizeInFrames + block <= cap) t.setBufferSizeInFrames(t.bufferSizeInFrames + block)
            }
        } catch (_: Throwable) { }
    }

    private fun startPending() {
        while (true) {
            val c = cmds.poll() ?: break
            pending.addLast(c)
        }
        while (pending.isNotEmpty()) {
            val c = pending.first()
            // Limit simultaneous instances of the same cue: fade the oldest out.
            var same = 0
            var oldestSame: Voice? = null
            for (v in voices) if (v.s != null && v.tag == c.tag && v.fade < 0) {
                same++
                if (oldestSame == null || v.serial < oldestSame.serial) oldestSame = v
            }
            if (same >= maxSameFor(c.tag)) oldestSame?.fade = STEAL_FADE

            var free: Voice? = null
            for (v in voices) if (v.s == null) { free = v; break }
            if (free == null) {
                // Steal: fade the oldest non-fading voice; start next block.
                var oldest: Voice? = null
                for (v in voices) if (v.fade < 0 && (oldest == null || v.serial < oldest.serial)) oldest = v
                oldest?.fade = STEAL_FADE
                return
            }
            pending.removeFirst()
            val g = c.gain
            val p = c.pan.coerceIn(-1f, 1f)
            free.s = c.sample
            free.pos = 0.0
            free.rate = c.rate.toDouble()
            free.gl = g * (if (p > 0f) cos(p * HALF_PI) else 1f)
            free.gr = g * (if (p < 0f) cos(-p * HALF_PI) else 1f)
            free.a = if (c.bright >= 0.98f) 1f else onePoleCoef(20000f * pow2((c.bright.coerceIn(0f, 1f) - 1f) * 4.5f), sr.toFloat())
            free.zl = 0f; free.zr = 0f
            free.tag = c.tag
            free.serial = ++serial
            free.fade = -1
        }
    }

    private fun pow2(x: Float): Float = Math.pow(2.0, x.toDouble()).toFloat()

    private fun maxSameFor(tag: Int): Int = if (tag in 0 until cueCount) CueLevels.maxSame(cues[tag]) else 4

    private fun render() {
        startPending()
        mixL.fill(0f); mixR.fill(0f)
        var active = 0
        for (v in voices) {
            val s = v.s ?: continue
            val d = s.data
            val last = s.frames - 1
            var pos = v.pos
            val rate = v.rate
            val a = v.a
            var zl = v.zl; var zr = v.zr
            var done = false
            for (i in 0 until block) {
                val ip = pos.toInt()
                if (ip >= last) { done = true; break }
                val f = (pos - ip).toFloat()
                val j = ip * 2
                val x0 = d[j].toFloat(); val y0 = d[j + 1].toFloat()
                var x = (x0 + (d[j + 2] - x0) * f) * CueSample.SCALE
                var y = (y0 + (d[j + 3] - y0) * f) * CueSample.SCALE
                if (a < 1f) { zl += a * (x - zl); zr += a * (y - zr); x = zl; y = zr }
                var g = 1f
                if (v.fade >= 0) {
                    g = v.fade.toFloat() / STEAL_FADE
                    if (--v.fade < 0) { done = true; break }
                }
                mixL[i] += x * v.gl * g
                mixR[i] += y * v.gr * g
                pos += rate
            }
            v.pos = pos; v.zl = zl; v.zr = zr
            if (done) { v.s = null; v.fade = -1 } else active++
        }
        activeVoices = active

        val target = ducked
        val step = 1f / (0.25f * sr) * block
        duckNow = if (target > duckNow) min(target, duckNow + step) else max(target, duckNow - step)
        ambient.render(mixL, mixR, block, System.currentTimeMillis() + latencyMs.toLong())
        if (duckNow < 0.999f) for (i in 0 until block) { mixL[i] *= duckNow; mixR[i] *= duckNow }
        limiter.process(mixL, mixR, block)
        for (i in 0 until block) { out[2 * i] = mixL[i]; out[2 * i + 1] = mixR[i] }
    }

    private companion object {
        const val MAX_VOICES = 24
        const val STEAL_FADE = 144
        const val KEEP_ALIVE_NS = 30_000_000_000L
        val cues = dev.clockform.clock.core.Cue.entries
        val cueCount = cues.size
    }
}
