package dev.clockform.clock.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.SystemClock
import android.util.Log
import dev.clockform.clock.BuildConfig
import dev.clockform.clock.core.AlarmTone
import dev.clockform.clock.core.Cue
import dev.clockform.clock.core.Settings
import dev.clockform.clock.core.SettingsStore
import dev.clockform.clock.core.StyleId
import java.io.File
import java.util.concurrent.ThreadLocalRandom
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.pow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * The app's sound: the world's cues (rendered ahead, mixed on a low-latency thread), its soundscape (while visible, or
 * asleep to it: [sleep]) and alarm tone previews. Every call returns at once and never throws; the work happens on
 * background threads.
 */
object Sound {
    private const val TAG = "ClockForm.Sound"
    private val started = AtomicBoolean(false)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val style = MutableStateFlow<StyleId?>(null)
    @Volatile private var app: Context? = null
    @Volatile private var mixer: Mixer? = null
    @Volatile private var bank: CueBank? = null
    @Volatile private var ambient: AmbientEngine? = null
    @Volatile private var settings: Settings = Settings()
    @Volatile private var foreground = false
    /** Someone else's music was already playing when the app came up: the soundscape stays out of its way. */
    @Volatile private var othersPlay = false
    private val previewLock = Any()
    private var preview: AlarmVoice? = null

    /** Development builds only: no sound and no vibration at all, for tests on a phone someone is using. */
    @Volatile var mute = false
        set(v) { field = v && BuildConfig.DEV; applyLevels() }

    fun init(context: Context, first: StyleId) {
        style.value = first
        if (!started.compareAndSet(false, true)) return
        app = context.applicationContext ?: context
        scope.launch { try { setup() } catch (t: Throwable) { Log.e(TAG, "no sound", t) } }
    }

    /** The world whose voices are heard from now on; [arrive] = it introduces itself as soon as it can speak. */
    fun setStyle(s: StyleId, arrive: Boolean = false) { if (arrive && s != style.value) arriving = s; style.value = s }
    @Volatile private var arriving: StyleId? = null

    /** Plays a cue. intensity 0..1 scales loudness and brightness; pan -1..1. */
    fun play(cue: Cue, intensity: Float = 1f, pan: Float = 0f) { playInternal(cue, intensity, pan) }

    /** The soundscape is heard while the app is visible (and switched on). */
    fun setForeground(visible: Boolean) {
        foreground = visible
        mixer?.setForeground(visible)
        scope.launch {
            if (visible) othersPlay = try { app?.getSystemService(AudioManager::class.java)?.isMusicActive == true && mixer?.isPlaying != true } catch (_: Throwable) { false }
            applyLevels()
        }
    }

    // ------------------------------------------------------------------ previews

    /** The tone being previewed, null = none. */
    private val _previewing = MutableStateFlow<AlarmTone?>(null)
    val previewing: StateFlow<AlarmTone?> = _previewing.asStateFlow()

    /** Plays about ten seconds of an alarm tone on the alarm stream (instead of any running preview). */
    fun previewTone(tone: AlarmTone) {
        val ctx = app ?: return
        try {
            val v = AlarmVoice.preview(ctx, tone)
            synchronized(previewLock) { preview?.stop(); preview = v; _previewing.value = tone }
            mixer?.setDuck(0.15f)
            v.start()
            scope.launch {
                while (!v.finished) delay(80)
                synchronized(previewLock) { if (preview === v) { preview = null; _previewing.value = null; mixer?.setDuck(1f) } }
            }
        } catch (t: Throwable) { Log.w(TAG, "preview failed", t) }
    }

    fun stopPreview() { synchronized(previewLock) { preview?.stop() } }

    // ------------------------------------------------------------------ falling asleep to it

    /** elapsedRealtime at which the soundscape has faded away, 0 = not sleeping. */
    private val _sleepUntil = MutableStateFlow(0L)
    val sleepUntil: StateFlow<Long> = _sleepUntil.asStateFlow()
    private var focus: AudioFocusRequest? = null
    private const val FADE_MS = 90_000L

    /** Plays the soundscape for [minutes], also with the screen off, and lets it fade away (audio/SleepService keeps the process). */
    internal fun sleep(minutes: Int) {
        _sleepUntil.value = SystemClock.elapsedRealtime() + minutes * 60_000L
        othersPlay = false
        val am = app?.getSystemService(AudioManager::class.java)
        if (focus == null) focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setOnAudioFocusChangeListener { if (it == AudioManager.AUDIOFOCUS_LOSS) wakeUp() }.build().also { try { am?.requestAudioFocus(it) } catch (_: Throwable) { } }
        scope.launch {
            while (_sleepUntil.value > 0L) {
                if (SystemClock.elapsedRealtime() >= _sleepUntil.value) { wakeUp(); break }
                applyLevels(); delay(1000)
            }
        }
        applyLevels()
    }

    fun wakeUp() {
        if (_sleepUntil.value == 0L) return
        _sleepUntil.value = 0L
        focus?.let { try { app?.getSystemService(AudioManager::class.java)?.abandonAudioFocusRequest(it) } catch (_: Throwable) { } }
        focus = null
        applyLevels()
    }

    // ------------------------------------------------------------------

    /** Returns true when the cue will actually be heard (used to align haptics with the sound). */
    internal fun playInternal(cue: Cue, intensity: Float, pan: Float): Boolean {
        try {
            val s = settings
            if (mute || cue == Cue.CLOCK_TICK && !s.clockTick) return false
            val vol = (s.masterVolume * s.uiVolume).coerceIn(0f, 1f)
            if (vol <= 0.002f) return false
            val m = mixer ?: return false
            val sample = bank?.pick(cue) ?: return false
            val it = intensity.coerceIn(0f, 1.25f)
            if (it <= 0.001f) return false
            val rnd = ThreadLocalRandom.current()
            val lj = CueLevels.levelJitter(cue)
            val rj = CueLevels.rateJitter(cue)
            // Square law: the sliders feel even in loudness.
            var gain = vol * vol * 1.6f * it.pow(0.8f)
            if (lj > 0f) gain *= 1f + lj * (rnd.nextFloat() * 2f - 1f)
            val rate = if (rj > 0f) 1f + rj * (rnd.nextFloat() * 2f - 1f) else 1f
            m.play(sample, gain, pan.coerceIn(-1f, 1f), rate, if (it >= 1f) 1f else 0.5f + 0.5f * it, cue.ordinal)
            return true
        } catch (_: Throwable) { return false }
    }

    /** Estimated delay between a cue being queued and it leaving the speaker. */
    internal fun outputLatencyMs(): Float = mixer?.latencyMs ?: 0f

    private suspend fun setup() {
        val ctx = app ?: return
        val am = ctx.getSystemService(AudioManager::class.java)
        fun prop(name: String, fallback: Int) = try { am?.getProperty(name)?.toIntOrNull() } catch (_: Throwable) { null } ?: fallback
        val sr = prop(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE, 48000).coerceIn(22050, 96000)
        val burst = prop(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER, 192).coerceIn(32, 2048)
        // Device-protected: the ring screen makes sounds before the first unlock.
        val dir = try { File(ctx.createDeviceProtectedStorageContext().cacheDir, "cues") } catch (_: Throwable) { null }
        val amb = AmbientEngine(sr.toFloat())
        val b = CueBank(sr.toFloat(), dir)
        val m = Mixer(sr, burst, amb)
        ambient = amb; bank = b; mixer = m
        settings = SettingsStore.value
        m.setForeground(foreground)
        m.start()
        applyLevels()
        scope.launch { SettingsStore.state.collect { settings = it; applyLevels() } }
        style.collectLatest { s ->
            if (s == null) return@collectLatest
            // Someone leafing through the worlds: nothing is rendered for those that only pass by.
            if (amb.playing) delay(260)
            amb.setStyle(s)
            applyLevels()
            delay(240)
            val asked = SystemClock.elapsedRealtime()
            b.load(s) { dev.clockform.clock.haptics.Haptics.style = s; if (arriving == s) { arriving = null; if (foreground && SystemClock.elapsedRealtime() - asked < 2500L) Feedback.cue(Cue.THEME_CHANGE) } }
        }
    }

    private fun applyLevels() {
        val amb = ambient ?: return
        val s = settings
        amb.clockTickOn = s.clockTick
        val asleep = _sleepUntil.value
        val v = if (asleep > 0L) {
            val left = ((asleep - SystemClock.elapsedRealtime()).toFloat() / FADE_MS).coerceIn(0f, 1f)
            (s.masterVolume * maxOf(s.ambientVolume, 0.25f)).coerceIn(0f, 1f) * left
        } else if (foreground && s.ambientOn && !othersPlay) (s.masterVolume * s.ambientVolume).coerceIn(0f, 1f) else 0f
        amb.targetGain = if (mute) 0f else v.pow(1.5f) * 1.5f
        mixer?.wake()
    }
}
