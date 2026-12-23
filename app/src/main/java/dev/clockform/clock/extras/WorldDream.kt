package dev.clockform.clock.extras

import android.os.Handler
import android.os.Looper
import android.service.dreams.DreamService
import dev.clockform.clock.core.HeroBox
import dev.clockform.clock.core.SceneState
import dev.clockform.clock.core.SettingsStore
import dev.clockform.clock.engine.WorldHost
import dev.clockform.clock.ui.Worlds
import java.time.LocalTime
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** The screensaver: the current world while the phone charges; dim and warm at night, always wandering a little. */
class WorldDream : DreamService() {
    private var world: WorldHost? = null
    private lateinit var state: SceneState
    private val main = Handler(Looper.getMainLooper())
    private var step = 0
    private val follow = object : Runnable {
        override fun run() {
            val s = SettingsStore.value; val night = LocalTime.now().hour.let { it >= 22 || it < 7 }
            state.style = Worlds.now(s); state.quality = s.quality; state.motion = s.motion
            state.night = if (night) 1f else 0f; state.showSeconds = s.showSeconds && !night
            isScreenBright = !night
            val v = world?.view ?: return
            val w = v.width.toFloat(); val h = v.height.toFloat(); val a = step++ * 2f * PI.toFloat() / 60f
            if (w > 0f) { val x = w * 0.022f * cos(a); val y = h * 0.02f * sin(2f * a); state.box = HeroBox(w * 0.09f + x, h * 0.2f + y, w * 0.91f + x, h * 0.76f + y) }
            main.postDelayed(this, if (w > 0f) 60_000L else 100L)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isInteractive = false
        isFullscreen = true
        SettingsStore.init(this)
        state = SceneState(Worlds.now(SettingsStore.value))
        world = WorldHost.of(this, state).also { setContentView(it.view) }
    }

    override fun onDreamingStarted() { super.onDreamingStarted(); world?.resume(); follow.run() }
    override fun onDreamingStopped() { main.removeCallbacks(follow); world?.pause(); super.onDreamingStopped() }
    override fun onDetachedFromWindow() { world?.destroy(); world = null; super.onDetachedFromWindow() }
}
