package dev.clockform.clock.audio

import android.content.Context
import android.media.AudioManager
import dev.clockform.clock.core.AlarmTone
import dev.clockform.clock.core.Cue
import dev.clockform.clock.core.SceneBus
import dev.clockform.clock.core.Settings
import dev.clockform.clock.core.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.ThreadLocalRandom
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.pow

/**
 * The app's sound: themed UI cues (pre-rendered per theme, mixed on a low-latency thread), the ambient soundscape
 * (only while visible and enabled) and alarm-tone previews. Every call returns immediately and never throws;
 * all work happens on background threads. Storage is never touched (safe before the first unlock).
 */
object Sound {
    private val initialized = AtomicBoolean(false)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @Volatile private var appContext: Context? = null
    @Volatile private var mixer: Mixer? = null
    @Volatile private var bank: CueBank? = null
    @Volatile private var ambient: AmbientEngine? = null
    @Volatile private var settings: Settings = Settings()
    @Volatile private var foreground = false
    @Volatile private var ambientSuppressed = false
    private val previewLock = Any()
    private var preview: AlarmVoice? = null

    fun init(context: Context) {
        if (!initialized.compareAndSet(false, true)) return
        try {
            appContext = context.applicationContext ?: context
            scope.launch { setup() }
        } catch (_: Throwable) {
        }
    }

    /** Plays a themed cue. intensity 0..1 scales loudness and brightness; pan -1..1. */
    fun play(cue: Cue, intensity: Float = 1f, pan: Float = 0f) {
        playInternal(cue, intensity, pan)
    }

    /** The ambient soundscape runs only while visible (and enabled in settings). */
    fun setForeground(visible: Boolean) {
        foreground = visible
        try {
            mixer?.setForeground(visible)
            scope.launch {
                try {
                    if (visible) {
                        // Don't talk over the user's own music: if something else is already playing, stay quiet.
                        val am = appContext?.getSystemService(AudioManager::class.java)
                        ambientSuppressed = am?.isMusicActive == true && mixer?.isPlaying != true
                    }
                    applyLevels()
                } catch (_: Throwable) {
                }
            }
        } catch (_: Throwable) {
        }
    }

    /** Plays an ~8 s preview of an alarm tone on the alarm stream (replacing any running preview). */
    fun previewTone(tone: AlarmTone) {
        val ctx = appContext ?: return
        try {
            val v = AlarmVoice.preview(ctx, tone)
            synchronized(previewLock) {
                preview?.stop()
                preview = v
            }
            mixer?.setDuck(0.3f)
            v.start()
            scope.launch {
                try {
                    while (!v.finished) delay(100)
                    synchronized(previewLock) { if (preview === v) { preview = null; mixer?.setDuck(1f) } }
                } catch (_: Throwable) {
                }
            }
        } catch (_: Throwable) {
        }
    }

    fun stopPreview() {
        try {
            synchronized(previewLock) { preview?.stop() }
        } catch (_: Throwable) {
        }
    }

    /** Returns true when the cue will actually be heard (used to align haptics with the sound). */
    internal fun playInternal(cue: Cue, intensity: Float, pan: Float): Boolean {
        try {
            val s = settings
            if (cue == Cue.CLOCK_TICK && !s.clockTick) return false
            val vol = (s.masterVolume * s.uiVolume).coerceIn(0f, 1f)
            if (vol <= 0.002f) return false
            val m = mixer ?: return false
            val sample = bank?.pick(cue) ?: return false
            val it = intensity.coerceIn(0f, 1.25f)
            if (it <= 0.001f) return false
            val rnd = ThreadLocalRandom.current()
            val lj = CueLevels.levelJitter(cue)
            val rj = CueLevels.rateJitter(cue)
            // Square law: the settings sliders feel even in loudness.
            var gain = vol * vol * 1.6f * it.pow(0.8f)
            if (lj > 0f) gain *= 1f + lj * (rnd.nextFloat() * 2f - 1f)
            val rate = if (rj > 0f) 1f + rj * (rnd.nextFloat() * 2f - 1f) else 1f
            val bright = if (it >= 1f) 1f else 0.5f + 0.5f * it
            m.play(sample, gain, pan.coerceIn(-1f, 1f), rate, bright, cue.ordinal)
            return true
        } catch (_: Throwable) {
            return false
        }
    }

    /** Estimated delay between a cue being queued and it leaving the speaker. */
    internal fun outputLatencyMs(): Float = mixer?.latencyMs ?: 0f

    private suspend fun setup() {
        try {
            val ctx = appContext ?: return
            val am = try { ctx.getSystemService(AudioManager::class.java) } catch (_: Throwable) { null }
            val sr = (try { am?.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull() } catch (_: Throwable) { null } ?: 48000)
                .coerceIn(22050, 96000)
            val burst = (try { am?.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)?.toIntOrNull() } catch (_: Throwable) { null } ?: 192)
                .coerceIn(32, 2048)
            val amb = AmbientEngine(sr.toFloat())
            val b = CueBank(sr.toFloat())
            val m = Mixer(sr, burst, amb)
            ambient = amb
            bank = b
            mixer = m
            settings = SettingsStore.value
            val theme0 = SceneBus.theme
            b.load(theme0)
            amb.setTheme(theme0)
            m.setForeground(foreground)
            m.start()
            applyLevels()

            scope.launch {
                try {
                    SettingsStore.state.collect { s ->
                        settings = s
                        applyLevels()
                    }
                } catch (_: Throwable) {
                }
            }
            // Follow the scene's theme (settings, or e.g. an alarm's own theme on the ring screen).
            var current = theme0
            while (true) {
                val t = SceneBus.theme
                if (t != current) {
                    current = t
                    try { b.load(t); amb.setTheme(t) } catch (_: Throwable) { }
                    applyLevels()
                }
                delay(200)
            }
        } catch (_: Throwable) {
        }
    }

    private fun applyLevels() {
        val amb = ambient ?: return
        val s = settings
        amb.clockTickOn = s.clockTick
        val v = (s.masterVolume * s.ambientVolume).coerceIn(0f, 1f)
        amb.targetGain = if (foreground && s.ambientOn && !ambientSuppressed) v.pow(1.5f) * 1.5f else 0f
        mixer?.wake()
    }
}
