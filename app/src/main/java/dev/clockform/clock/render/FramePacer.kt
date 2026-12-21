package dev.clockform.clock.render

import android.os.PowerManager
import android.view.Choreographer
import dev.clockform.clock.core.SceneBus
import kotlin.math.max
import kotlin.math.min

/**
 * Drives rendering from vsync (Choreographer, main thread): one requestRender per vsync at native refresh, or an
 * evenly spaced subset when an fps cap (setting or battery saver -> 60) is lower than the refresh rate.
 */
internal class FramePacer(private val view: ClockSurfaceView, private val engine: EngineRenderer) : Choreographer.FrameCallback {
    private val power: PowerManager? = view.context.getSystemService(PowerManager::class.java)
    private var running = false
    private var periodNs = 16_666_667L
    private var nextDueNs = 0L
    private var lastCap = -1
    private var checkAt = 0L
    private var powerSave = false

    fun start() {
        if (running) return
        running = true
        nextDueNs = 0L
        checkAt = 0L
        lastCap = -1
        Choreographer.getInstance().postFrameCallback(this)
    }

    fun stop() {
        if (!running) return
        running = false
        Choreographer.getInstance().removeFrameCallback(this)
    }

    /** The cap in effect: the user's setting, limited to 60 in battery saver. 0 = native. */
    fun effectiveCap(): Int {
        val cap = SceneBus.fpsCap
        if (!powerSave) return max(0, cap)
        return if (cap <= 0) 60 else min(cap, 60)
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!running) return
        Choreographer.getInstance().postFrameCallback(this)
        if (frameTimeNanos - checkAt > 1_000_000_000L) {
            checkAt = frameTimeNanos
            powerSave = power?.isPowerSaveMode == true
            val hz = view.display?.refreshRate ?: 60f
            if (hz >= 10f) periodNs = (1e9f / hz).toLong()
        }
        val cap = effectiveCap()
        if (cap != lastCap) {
            lastCap = cap
            view.onFrameCapChanged(cap)
        }
        val intervalNs = if (cap > 0) 1_000_000_000L / cap else 0L
        if (intervalNs <= periodNs + periodNs / 20) {
            engine.budgetNs = periodNs
            view.requestRender()
            return
        }
        engine.budgetNs = intervalNs
        if (nextDueNs == 0L || frameTimeNanos - nextDueNs > intervalNs) nextDueNs = frameTimeNanos
        if (frameTimeNanos >= nextDueNs - periodNs / 2) {
            view.requestRender()
            nextDueNs += intervalNs
        }
    }
}

/**
 * Adaptive render scale: an EMA of the frame interval against the budget, stepping down quickly when frames are
 * missed and probing back up slowly (the probe delay doubles when a step up immediately fails: hysteresis).
 */
internal class AdaptiveScale {
    var factor = 1f
        private set
    private var emaMs = 0f
    private var overT = 0f
    private var underT = 0f
    private var cooldown = 0f
    private var upDelay = 5f
    private var sinceUp = 100f

    /** Returns true when [factor] changed. [hold] pauses adaptation (e.g. during a theme cross-fade). */
    fun update(intervalNs: Long, budgetNs: Long, dt: Float, enabled: Boolean, hold: Boolean): Boolean {
        if (!enabled) {
            val changed = factor != 1f
            factor = 1f
            overT = 0f
            underT = 0f
            return changed
        }
        val ms = intervalNs / 1e6f
        if (ms <= 0f || ms > 250f) return false
        emaMs = if (emaMs == 0f) ms else emaMs + (ms - emaMs) * 0.08f
        cooldown -= dt
        sinceUp += dt
        if (hold) {
            overT = 0f
            underT = 0f
            return false
        }
        val budget = budgetNs / 1e6f
        when {
            emaMs > budget * 1.2f -> { overT += dt; underT = 0f }
            emaMs < budget * 1.06f -> { underT += dt; overT = 0f }
            else -> { overT = 0f; underT = 0f }
        }
        if (cooldown > 0f) return false
        if (overT > 0.6f && factor > 0.5f) {
            factor = max(0.5f, factor - 0.1f)
            cooldown = 1.5f
            overT = 0f
            if (sinceUp < 4f) upDelay = min(upDelay * 2f, 60f)
            return true
        }
        if (underT > upDelay && factor < 1f) {
            factor = min(1f, factor + 0.05f)
            cooldown = 2f
            underT = 0f
            sinceUp = 0f
            return true
        }
        return false
    }
}
