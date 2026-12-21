package dev.clockform.clock

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.provider.AlarmClock
import android.view.WindowInsets
import android.view.WindowInsetsController
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import dev.clockform.clock.audio.Sound
import dev.clockform.clock.core.Mode
import dev.clockform.clock.core.Quality
import dev.clockform.clock.core.SettingsStore
import dev.clockform.clock.core.ThemeId
import dev.clockform.clock.render.SceneViews
import dev.clockform.clock.render.DisplayRate
import dev.clockform.clock.ui.Conductor
import dev.clockform.clock.ui.Stage
import dev.clockform.clock.ui.StageState

/**
 * Hosts the GL scene ([dev.clockform.clock.render.ClockSurfaceView], or the flat scene without OpenGL ES 3) under the Compose interaction layer, edge to edge with the status bar
 * hidden (swipe to reveal). Debug/test extras: `--es theme <ThemeId> --es mode <Mode> --es quality <Quality>
 * --ez panel true`; SHOW_ALARMS / SHOW_TIMERS switch mode.
 */
class MainActivity : ComponentActivity() {
    private lateinit var surface: View
    private lateinit var stage: StageState

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setDecorFitsSystemWindows(false)
        window.decorView.windowInsetsController?.let {
            it.hide(WindowInsets.Type.statusBars())
            it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        DisplayRate.apply(this)

        applySettingsExtras(intent)
        stage = StageState(modeFrom(intent) ?: Mode.CLOCK)
        if (intent?.getBooleanExtra(EXTRA_PANEL, false) == true) stage.openSettings()

        surface = SceneViews.create(this)
        setContent {
            Stage(stage, surface, onFpsCapChanged = { DisplayRate.apply(this) })
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        applySettingsExtras(intent)
        modeFrom(intent)?.let { stage.modeRequest = it }
        if (intent.getBooleanExtra(EXTRA_PANEL, false)) stage.openSettings()
    }

    override fun onStart() {
        super.onStart()
        Sound.setForeground(true)
        Conductor.start()
    }

    override fun onResume() {
        super.onResume()
        SceneViews.resume(surface)
    }

    override fun onPause() {
        SceneViews.pause(surface)
        super.onPause()
    }

    override fun onStop() {
        Conductor.stop()
        Sound.stopPreview()
        Sound.setForeground(false)
        super.onStop()
    }

    private fun applySettingsExtras(intent: Intent?) {
        intent ?: return
        enumExtra<ThemeId>(intent, EXTRA_THEME)?.let { t -> SettingsStore.update { it.copy(theme = t) } }
        enumExtra<Quality>(intent, EXTRA_QUALITY)?.let { q -> SettingsStore.update { it.copy(quality = q) } }
    }

    private fun modeFrom(intent: Intent?): Mode? {
        intent ?: return null
        return when (intent.action) {
            AlarmClock.ACTION_SHOW_ALARMS -> Mode.ALARM
            AlarmClock.ACTION_SHOW_TIMERS -> Mode.TIMER
            else -> enumExtra<Mode>(intent, EXTRA_MODE)
        }
    }

    private inline fun <reified E : Enum<E>> enumExtra(intent: Intent, key: String): E? {
        val name = intent.getStringExtra(key) ?: return null
        return enumValues<E>().firstOrNull { it.name.equals(name, ignoreCase = true) }
    }

    private companion object {
        const val EXTRA_THEME = "theme"
        const val EXTRA_MODE = "mode"
        const val EXTRA_QUALITY = "quality"
        const val EXTRA_PANEL = "panel"
    }
}
