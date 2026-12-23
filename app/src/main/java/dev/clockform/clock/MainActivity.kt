package dev.clockform.clock

import android.content.Intent
import android.os.Bundle
import android.provider.AlarmClock
import android.view.KeyEvent
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import dev.clockform.clock.alarm.AlarmScheduler
import dev.clockform.clock.alarm.RingActivity
import dev.clockform.clock.alarm.RingState
import dev.clockform.clock.audio.Sound
import dev.clockform.clock.core.Mode
import dev.clockform.clock.core.SceneState
import dev.clockform.clock.core.SettingsStore
import dev.clockform.clock.core.StyleId
import dev.clockform.clock.dev.DevReceiver
import dev.clockform.clock.dev.Tools
import dev.clockform.clock.engine.Refresh
import dev.clockform.clock.engine.WorldHost
import dev.clockform.clock.extras.Ask
import dev.clockform.clock.extras.ClockWidget
import dev.clockform.clock.extras.Shortcuts
import dev.clockform.clock.styles.Styles
import dev.clockform.clock.ui.Conductor
import dev.clockform.clock.ui.Fx
import dev.clockform.clock.ui.LocalGate
import dev.clockform.clock.ui.Stage
import dev.clockform.clock.ui.StageScreen
import dev.clockform.clock.ui.Ui
import dev.clockform.clock.ui.UpdateDriver
import dev.clockform.clock.ui.Watch
import dev.clockform.clock.ui.Worlds
import dev.clockform.clock.ui.freshAlarm
import dev.clockform.clock.ui.rememberGate
import java.lang.ref.WeakReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** The one screen of the app: a world, and the interface over it. */
class MainActivity : ComponentActivity() {
    private lateinit var world: WorldHost
    private lateinit var stage: Stage

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setDecorFitsSystemWindows(false)
        hideBars()
        if (BuildConfig.DEV) {
            if (intent.hasExtra("mute")) Tools.mute(this, intent.getBooleanExtra("mute", false))
            StyleId.of(intent.getStringExtra("style"))?.let { s -> SettingsStore.update { it.copy(style = s, auto = dev.clockform.clock.core.AutoStyle.OFF) } }
            if (intent.hasExtra("introduced")) SettingsStore.update { it.copy(introduced = intent.getBooleanExtra("introduced", true)) }
        }
        val style = Worlds.now(SettingsStore.value)
        val scene = SceneState(style)
        // Animations need the display's frame clock, which the plain lifecycle scope does not have.
        stage = Stage(scene, Ui(Styles.of(style), Ui.hour()), CoroutineScope(lifecycleScope.coroutineContext + AndroidUiDispatcher.Main))
        Sound.init(this, style)
        world = WorldHost.of(this, scene)
        ask(intent, first = savedInstanceState == null)
        lifecycleScope.launch { SettingsStore.state.map { it.fpsCap }.distinctUntilChanged().collect { Refresh.apply(this@MainActivity, it) } }
        lifecycleScope.launch { SettingsStore.state.map { it.keepScreenOn }.distinctUntilChanged().collect { if (it) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) } }
        lifecycleScope.launch { SettingsStore.state.map { Worlds.now(it) }.distinctUntilChanged().collect { ClockWidget.refresh(this@MainActivity) } }
        setContent {
            Tools.Sized { CompositionLocalProvider(LocalGate provides rememberGate(stage)) { StageScreen(stage) { AndroidView({ world.view }, Modifier.fillMaxSize()) } } }
            UpdateDriver(stage)
        }
        window.decorView.post { Shortcuts.publish(this) }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); ask(intent, first = true) }

    /** What the notification, widget, tile, shortcut or assistant that opened this wants to see. */
    private fun ask(i: Intent?, first: Boolean) {
        if (i == null || !first) return
        val mode = when (i.action) { AlarmClock.ACTION_SHOW_ALARMS -> Mode.ALARM; AlarmClock.ACTION_SHOW_TIMERS -> Mode.TIMER; else -> Mode.entries.firstOrNull { it.name == i.getStringExtra(AlarmScheduler.EXTRA_MODE) } }
        if (mode != null) { stage.bedside = false; stage.close(quiet = true); stage.go(mode, quiet = true) }
        if (i.getBooleanExtra(Ask.BEDSIDE, false)) stage.bedside = true
        if (i.getBooleanExtra(Ask.NEW_ALARM, false)) stage.edit(freshAlarm())
    }

    // The world lives as long as it can be seen: also behind a system dialog and beside another app.
    override fun onStart() {
        super.onStart(); world.resume(); Conductor.start(stage.scene)
        // Whoever opens the app while something rings wants to stop it.
        if (RingState.session.value != null && !RingActivity.visible) startActivity(Intent(this, RingActivity::class.java))
    }
    override fun onStop() { Conductor.stop(); world.pause(); super.onStop() }

    override fun onResume() {
        super.onResume()
        hideBars()
        SettingsStore.refresh()
        Fx.scene = stage.scene
        Sound.setStyle(stage.scene.style); Sound.setForeground(true)
        if (BuildConfig.DEV) { DevReceiver.scene = WeakReference(stage.scene); DevReceiver.stage = WeakReference(stage); DevReceiver.activity = WeakReference(this) }
    }

    override fun onPause() { Sound.setForeground(false); Sound.stopPreview(); super.onPause() }
    override fun onDestroy() { world.destroy(); if (Fx.scene === stage.scene) Fx.scene = null; super.onDestroy() }
    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if (hasFocus) hideBars() }

    /** On the stopwatch the volume keys start, stop and lap it: up = lap, down = start and stop. */
    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val up = e.keyCode == KeyEvent.KEYCODE_VOLUME_UP
        if ((!up && e.keyCode != KeyEvent.KEYCODE_VOLUME_DOWN) || stage.mode != Mode.STOPWATCH || !SettingsStore.value.volumeKeys) return super.dispatchKeyEvent(e)
        if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) { stage.wake(); if (up) Watch.lap() else Watch.toggle() }
        return true
    }

    private fun hideBars() {
        window.decorView.windowInsetsController?.let { it.hide(WindowInsets.Type.systemBars()); it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE }
    }
}
