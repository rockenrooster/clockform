package dev.clockform.clock.haptics

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibrationEffect.Composition
import android.os.Vibrator
import android.os.VibratorManager
import dev.clockform.clock.core.Cue
import dev.clockform.clock.core.SettingsStore
import dev.clockform.clock.core.StyleId
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max

/**
 * Designed haptics for every cue, played on a dedicated thread. Uses rich composition primitives when the
 * actuator supports them, else amplitude waveforms, else predefined effects. UI strength = Settings.haptics.
 * [alarmPulse] is a breathing wake pattern for the ring service and ignores Settings.haptics (alarm vibration is
 * controlled per alarm). Never throws; touches no storage.
 */
object Haptics {
    private val initialized = AtomicBoolean(false)
    /** The world being touched (set along with its sound). */
    @Volatile var style = StyleId.NEBULA
    @Volatile private var vibrator: Vibrator? = null
    @Volatile private var handler: Handler? = null
    @Volatile private var supported = BooleanArray(9)
    @Volatile private var amplitudeControl = false

    fun init(context: Context) {
        if (!initialized.compareAndSet(false, true)) return
        try {
            val app = context.applicationContext ?: context
            val t = HandlerThread("clockform-haptics")
            t.start()
            val h = Handler(t.looper)
            handler = h
            h.post { setup(app) }
        } catch (_: Throwable) {
        }
    }

    private fun setup(context: Context) {
        try {
            val v = if (Build.VERSION.SDK_INT >= 31) {
                context.getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Vibrator::class.java)
            }
            if (v == null || !v.hasVibrator()) return
            // THUD, SPIN and LOW_TICK are Android 12 primitives: Android 11 rejects them, so never ask for them there
            // (they stay unsupported and resolve() maps them to the closest Android 11 primitive).
            @Suppress("WrongConstant", "InlinedApi")
            val ids = if (Build.VERSION.SDK_INT >= 31) intArrayOf(
                Composition.PRIMITIVE_CLICK, Composition.PRIMITIVE_THUD, Composition.PRIMITIVE_SPIN,
                Composition.PRIMITIVE_QUICK_RISE, Composition.PRIMITIVE_SLOW_RISE, Composition.PRIMITIVE_QUICK_FALL,
                Composition.PRIMITIVE_TICK, Composition.PRIMITIVE_LOW_TICK,
            ) else intArrayOf(
                Composition.PRIMITIVE_CLICK, Composition.PRIMITIVE_QUICK_RISE, Composition.PRIMITIVE_SLOW_RISE,
                Composition.PRIMITIVE_QUICK_FALL, Composition.PRIMITIVE_TICK,
            )
            val ok = try { v.arePrimitivesSupported(*ids) } catch (_: Throwable) { BooleanArray(ids.size) }
            val sup = BooleanArray(9)
            for ((i, id) in ids.withIndex()) if (id in 0..8 && i < ok.size) sup[id] = ok[i]
            supported = sup
            amplitudeControl = try { v.hasAmplitudeControl() } catch (_: Throwable) { false }
            vibrator = v
        } catch (_: Throwable) {
        }
    }

    /** Plays the cue's haptic now. intensity 0..1 scales it; Settings.haptics is the master strength. */
    fun play(cue: Cue, intensity: Float = 1f) = playDelayed(cue, intensity, 0)

    internal fun playDelayed(cue: Cue, intensity: Float, delayMs: Int) {
        try {
            val strength = SettingsStore.value.haptics.coerceIn(0f, 1f) * intensity.coerceIn(0f, 1.2f)
            if (strength <= 0.01f) return
            val hits = HapticPatterns.of(cue, style)
            if (hits.isEmpty()) return
            val h = handler ?: return
            val r = Runnable { perform(hits, strength) }
            if (delayMs > 0) h.postDelayed(r, delayMs.toLong()) else h.post(r)
        } catch (_: Throwable) {
        }
    }

    // ------------------------------------------------------------------ alarm breathing

    @Volatile private var pulseLevel = 0f
    private var pulseRunning = false // handler thread only
    @Volatile private var pulseRenewedAt = 0L
    private const val PULSE_EXPIRY_MS = 5_000L

    private val breath = object : Runnable {
        override fun run() {
            try {
                if (!pulseRunning) return
                val lv = pulseLevel
                // Watchdog: the ring service renews the pulse every ~1.5 s while ringing. If nobody has renewed it
                // for PULSE_EXPIRY_MS (a missed stop, a crashed caller), stop instead of vibrating forever.
                val stale = SystemClock.uptimeMillis() - pulseRenewedAt > PULSE_EXPIRY_MS
                if (lv <= 0f || stale) {
                    pulseRunning = false
                    vibrator?.cancel()
                    return
                }
                playBreath(lv)
                // Calm breathing that quickens as the alarm builds.
                handler?.postDelayed(this, (3200f - 1600f * lv).toLong())
            } catch (_: Throwable) {
            }
        }
    }

    /**
     * Breathing wake vibration at intensity [level] (0..1, typically AlarmVoice.level). Call it repeatedly as the
     * level changes; 0 stops it. Independent of Settings.haptics.
     */
    fun alarmPulse(level: Float) {
        try {
            pulseLevel = if (level.isNaN()) 0f else level.coerceIn(0f, 1f)
            pulseRenewedAt = SystemClock.uptimeMillis()
            val h = handler ?: return
            h.post {
                try {
                    if (pulseLevel <= 0f) {
                        if (pulseRunning) {
                            pulseRunning = false
                            h.removeCallbacks(breath)
                            vibrator?.cancel()
                        }
                    } else if (!pulseRunning) {
                        pulseRunning = true
                        h.post(breath)
                    }
                } catch (_: Throwable) {
                }
            }
        } catch (_: Throwable) {
        }
    }

    private fun playBreath(level: Float) {
        val v = vibrator ?: return
        val s = 0.3f + 0.7f * level
        val effect: VibrationEffect = if (sup(Composition.PRIMITIVE_SLOW_RISE) && sup(Composition.PRIMITIVE_QUICK_FALL)) {
            val c = VibrationEffect.startComposition()
                .addPrimitive(Composition.PRIMITIVE_SLOW_RISE, s * 0.9f)
                .addPrimitive(Composition.PRIMITIVE_QUICK_FALL, s * 0.7f)
            if (level > 0.5f && sup(Composition.PRIMITIVE_THUD)) {
                c.addPrimitive(Composition.PRIMITIVE_THUD, level, 140)
                c.addPrimitive(Composition.PRIMITIVE_THUD, level * 0.7f, 90)
            }
            c.compose()
        } else if (amplitudeControl) {
            val t = LongArray(12) { if (it < 7) 60L else 50L }
            val a = IntArray(12) { i ->
                val f = if (i < 7) (i + 1) / 7f else (11 - i) / 5f
                (f * s * 255f).toInt().coerceIn(1, 255)
            }
            VibrationEffect.createWaveform(t, a, -1)
        } else {
            VibrationEffect.createWaveform(longArrayOf(0, (250 + 350 * level).toLong()), -1)
        }
        vibrate(v, effect, alarm = true)
    }

    // ------------------------------------------------------------------ cue rendering

    private fun sup(id: Int): Boolean = id in 0..8 && supported[id]

    /** Maps an unsupported primitive to the closest supported one, or -1. */
    private fun resolve(id: Int): Int {
        if (sup(id)) return id
        val chain = when (id) {
            Composition.PRIMITIVE_LOW_TICK -> intArrayOf(Composition.PRIMITIVE_TICK, Composition.PRIMITIVE_CLICK)
            Composition.PRIMITIVE_TICK -> intArrayOf(Composition.PRIMITIVE_CLICK)
            Composition.PRIMITIVE_THUD -> intArrayOf(Composition.PRIMITIVE_CLICK)
            Composition.PRIMITIVE_SPIN -> intArrayOf(Composition.PRIMITIVE_QUICK_RISE, Composition.PRIMITIVE_CLICK)
            Composition.PRIMITIVE_SLOW_RISE -> intArrayOf(Composition.PRIMITIVE_QUICK_RISE, Composition.PRIMITIVE_CLICK)
            Composition.PRIMITIVE_QUICK_RISE -> intArrayOf(Composition.PRIMITIVE_CLICK)
            Composition.PRIMITIVE_QUICK_FALL -> intArrayOf(Composition.PRIMITIVE_TICK, Composition.PRIMITIVE_CLICK)
            else -> IntArray(0)
        }
        for (c in chain) if (sup(c)) return c
        return -1
    }

    private fun perform(hits: Array<Hit>, strength: Float) {
        try {
            val v = vibrator ?: return
            val effect = if (sup(Composition.PRIMITIVE_CLICK)) compose(hits, strength)
            else if (amplitudeControl) waveform(hits, strength)
            else predefined(hits, strength)
            if (effect != null) vibrate(v, effect, alarm = false)
        } catch (_: Throwable) {
        }
    }

    private fun compose(hits: Array<Hit>, strength: Float): VibrationEffect? {
        val c = VibrationEffect.startComposition()
        var any = false
        var carry = 0
        for (h in hits) {
            val id = resolve(h.prim)
            val scale = (h.scale * strength).coerceIn(0f, 1f)
            if (id < 0 || scale < 0.02f) { carry += h.delayMs; continue }
            c.addPrimitive(id, scale, h.delayMs + carry)
            carry = 0
            any = true
        }
        return if (any) c.compose() else null
    }

    private fun waveform(hits: Array<Hit>, strength: Float): VibrationEffect? {
        val times = ArrayList<Long>(24)
        val amps = ArrayList<Int>(24)
        for (h in hits) {
            if (h.delayMs > 0) { times.add(h.delayMs.toLong()); amps.add(0) }
            val shape = shapeOf(h.prim)
            var i = 0
            while (i < shape.size) {
                times.add(shape[i].toLong())
                amps.add((shape[i + 1] / 100f * h.scale * strength * 255f).toInt().coerceIn(0, 255))
                i += 2
            }
        }
        if (amps.none { it > 0 }) return null
        return VibrationEffect.createWaveform(times.toLongArray(), amps.toIntArray(), -1)
    }

    private fun predefined(hits: Array<Hit>, strength: Float): VibrationEffect? {
        var peak = 0f
        for (h in hits) peak = max(peak, h.scale)
        val s = peak * strength
        if (s < 0.15f) return null
        val id = when {
            s < 0.5f -> VibrationEffect.EFFECT_TICK
            s < 0.85f -> VibrationEffect.EFFECT_CLICK
            else -> VibrationEffect.EFFECT_HEAVY_CLICK
        }
        return VibrationEffect.createPredefined(id)
    }

    /** Waveform approximation of each primitive: (ms, amplitude %) pairs. */
    private fun shapeOf(prim: Int): IntArray = when (prim) {
        Composition.PRIMITIVE_CLICK -> intArrayOf(10, 100)
        Composition.PRIMITIVE_TICK -> intArrayOf(6, 70)
        Composition.PRIMITIVE_LOW_TICK -> intArrayOf(12, 45)
        Composition.PRIMITIVE_THUD -> intArrayOf(14, 100, 14, 60, 14, 30)
        Composition.PRIMITIVE_SPIN -> intArrayOf(20, 30, 20, 50, 20, 70, 20, 50, 20, 30)
        Composition.PRIMITIVE_QUICK_RISE -> intArrayOf(20, 20, 20, 45, 20, 70, 15, 100)
        Composition.PRIMITIVE_SLOW_RISE -> intArrayOf(60, 15, 60, 30, 60, 50, 50, 70)
        Composition.PRIMITIVE_QUICK_FALL -> intArrayOf(15, 100, 20, 60, 20, 30, 20, 12)
        else -> intArrayOf(10, 80)
    }

    private fun vibrate(v: Vibrator, effect: VibrationEffect, alarm: Boolean) {
        try {
            if (dev.clockform.clock.audio.Sound.mute) return
            if (Build.VERSION.SDK_INT >= 33) {
                v.vibrate(effect, VibrationAttributes.createForUsage(if (alarm) VibrationAttributes.USAGE_ALARM else VibrationAttributes.USAGE_TOUCH))
            } else {
                val aa = AudioAttributes.Builder()
                    .setUsage(if (alarm) AudioAttributes.USAGE_ALARM else AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .build()
                @Suppress("DEPRECATION")
                v.vibrate(effect, aa)
            }
        } catch (_: Throwable) {
        }
    }
}
