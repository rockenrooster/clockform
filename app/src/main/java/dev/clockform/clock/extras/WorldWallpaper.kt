package dev.clockform.clock.extras

import android.app.WallpaperColors
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.service.wallpaper.WallpaperService
import android.view.MotionEvent
import android.view.SurfaceHolder
import dev.clockform.clock.core.HeroBox
import dev.clockform.clock.core.SceneState
import dev.clockform.clock.core.SettingsStore
import dev.clockform.clock.engine.SceneThread
import dev.clockform.clock.engine.SceneView
import dev.clockform.clock.styles.Styles
import dev.clockform.clock.ui.Worlds

/** The current world behind the home screen, with the time in its upper half. At most 30 frames a second, no sensors. */
class WorldWallpaper : WallpaperService() {
    override fun onCreateEngine(): Engine = World()

    private inner class World : Engine() {
        private val state = SceneState(Worlds.now(SettingsStore.value)).apply { showSeconds = false }
        private val scene = if (SceneView.possible(this@WorldWallpaper)) SceneThread(this@WorldWallpaper, state, useTilt = false).apply { hostCap = 30 } else null
        private val main = Handler(Looper.getMainLooper())
        private val follow = object : Runnable { override fun run() { sync(); main.postDelayed(this, 30_000L) } }

        override fun onCreate(holder: SurfaceHolder) { super.onCreate(holder); setTouchEventsEnabled(true) }

        private fun sync() {
            val s = SettingsStore.value; val w = Worlds.now(s)
            state.quality = s.quality; state.motion = s.motion
            SettingsStore.refresh()
            if (w != state.style) { state.style = w; notifyColorsChanged() }
        }

        override fun onSurfaceCreated(holder: SurfaceHolder) { scene?.setSurface(holder.surface) }
        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            state.box = if (height > width) HeroBox(width * 0.09f, height * 0.11f, width * 0.91f, height * 0.50f) else HeroBox(width * 0.12f, height * 0.12f, width * 0.88f, height * 0.72f)
            scene?.setSize(width, height)
            if (scene == null) try { holder.lockCanvas()?.let { it.drawColor(Styles.of(state.style).colors.base.toInt()); holder.unlockCanvasAndPost(it) } } catch (_: Throwable) { }
        }
        override fun onSurfaceDestroyed(holder: SurfaceHolder) { scene?.setSurface(null) }
        override fun onVisibilityChanged(visible: Boolean) { main.removeCallbacks(follow); if (visible) follow.run(); scene?.setVisible(visible) }
        override fun onTouchEvent(event: MotionEvent) { state.touch(event.x, event.y, when (event.actionMasked) { MotionEvent.ACTION_DOWN -> 0; MotionEvent.ACTION_MOVE -> 1; else -> 2 }) }
        override fun onComputeColors(): WallpaperColors {
            val c = Styles.of(state.style).colors
            fun of(x: Long) = Color.valueOf((x or 0xFF000000L).toInt())
            return WallpaperColors(of(c.base), of(c.accent), of(c.ink))
        }
        override fun onDestroy() { main.removeCallbacks(follow); scene?.destroy(); super.onDestroy() }
    }
}
