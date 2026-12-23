package dev.clockform.clock.alarm

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import dev.clockform.clock.audio.Sound
import dev.clockform.clock.core.Cue
import dev.clockform.clock.core.Mode
import dev.clockform.clock.core.Pulse
import dev.clockform.clock.core.SceneState
import dev.clockform.clock.core.SettingsStore
import dev.clockform.clock.dev.DevReceiver
import dev.clockform.clock.dev.Tools
import dev.clockform.clock.engine.Refresh
import dev.clockform.clock.engine.WorldHost
import dev.clockform.clock.haptics.Haptics
import dev.clockform.clock.styles.Styles
import dev.clockform.clock.ui.Fx
import dev.clockform.clock.ui.RingScreen
import dev.clockform.clock.ui.Ui
import java.lang.ref.WeakReference
import kotlinx.coroutines.delay

/**
 * The wake-up, over the lock screen (it never asks to unlock). It only shows and passes on decisions: sound, timeouts
 * and state live in [RingService], so nothing is lost if this never appears or is killed. Direct-boot aware: only
 * device-protected storage is touched.
 */
class RingActivity : ComponentActivity() {
    companion object {
        /** Opened to do the wake-up task (from the notification). */
        const val EXTRA_TASK = "dev.clockform.clock.alarm.extra.TASK"
        /** True from a successful onCreate until onDestroy: the ring screen exists. */
        @Volatile internal var active = false; private set
        /** True between onStart and onStop: it is what the user sees. */
        @Volatile internal var visible = false; private set
        private const val MORNING = 6.6f
    }

    private var world: WorldHost? = null
    private lateinit var scene: SceneState
    private lateinit var ui: Ui
    /** The ring that has been answered; the scene plays its goodbye before the screen goes. */
    private var answered by mutableStateOf<Long?>(null)
    private var taskFirst by mutableStateOf(false)
    /** uptimeMillis until which a ring service started from here may still be on its way. */
    private var graceUntil = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.setDecorFitsSystemWindows(false)
        hideBars()
        SettingsStore.init(this)
        AlarmRepository.init(this)
        val fallback = intent?.hasExtra(RingService.EXTRA_KIND) == true
        startFromFallback(intent)
        val s = RingState.session.value
        if (s == null && !fallback) { finish(); return }
        taskFirst = intent?.getBooleanExtra(EXTRA_TASK, false) == true
        active = true
        val style = s?.style ?: SettingsStore.value.style
        val set = SettingsStore.value
        scene = SceneState(style).apply { quality = set.quality; motion = set.motion; showSeconds = false }
        // A ringing world has its own morning, whatever the hour.
        ui = Ui(Styles.of(style), MORNING).apply { motion = set.motion }
        Sound.init(this, style); Sound.setStyle(style); Haptics.init(this)
        Refresh.apply(this, set.fpsCap)
        // Decisions are made with the controls, the volume keys or the notification, never by backing out.
        onBackPressedDispatcher.addCallback(this) { }
        val w = WorldHost.of(this, scene).also { world = it }
        setContent { Tools.Sized { Screen(w) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(EXTRA_TASK, false)) taskFirst = true
        startFromFallback(intent)
    }

    override fun onStart() { super.onStart(); world?.resume(); visible = true; RingService.instance?.onRingScreenVisible(true) }
    override fun onStop() { visible = false; RingService.instance?.onRingScreenVisible(false); world?.pause(); super.onStop() }
    override fun onResume() { super.onResume(); hideBars(); if (::scene.isInitialized) { Fx.scene = scene; DevReceiver.scene = WeakReference(scene); DevReceiver.activity = WeakReference(this) } }
    override fun onDestroy() {
        active = false // singleInstance: there is never a second one
        world?.destroy()
        if (Fx.scene === (if (::scene.isInitialized) scene else null)) Fx.scene = null
        super.onDestroy()
    }

    /** Volume keys: snooze an alarm, stop a timer (the gentler reflex for each). */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_VOLUME_UP && event.keyCode != KeyEvent.KEYCODE_VOLUME_DOWN && event.keyCode != KeyEvent.KEYCODE_VOLUME_MUTE) return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) when (RingState.session.value?.kind) { RingKind.TIMER -> stop(); RingKind.ALARM -> snooze(); else -> Unit }
        return true
    }

    @Composable
    private fun Screen(w: WorldHost) {
        val session by RingState.session.collectAsState()
        // The one on stage stays until its controls have faded.
        var shown by remember { mutableStateOf(RingState.session.value) }
        LaunchedEffect(session?.token, session?.kind) {
            val s = session ?: return@LaunchedEffect
            shown = s
            if (answered != null && answered != s.token) answered = null // the next in line took the stage
            if (s.style != scene.style) { scene.style = s.style; Sound.setStyle(s.style); ui.become(Styles.of(s.style), MORNING) }
            scene.mode = if (s.kind == RingKind.TIMER) Mode.TIMER else Mode.CLOCK
            scene.ringingMinute = if (s.kind == RingKind.ALARM) s.minuteOfDay else -1
            // The world brightens with the voice, or with the morning before it.
            while (RingState.session.value?.token == s.token && answered == null) {
                if (s.kind == RingKind.DAWN) { val now = System.currentTimeMillis(); scene.dawn = ((now - s.fromWall).toFloat() / (s.untilWall - s.fromWall).coerceAtLeast(1L)).coerceIn(0.02f, 1f); scene.ringing = 0f; brightness(0.05f + 0.95f * scene.dawn * scene.dawn) }
                else { scene.ringing = RingState.level.coerceAtLeast(0.03f); scene.dawn = 0f; brightness(-1f) }
                delay(50)
            }
        }
        // Leave when nothing rings any more: after the goodbye if someone answered, soon if it ended elsewhere.
        LaunchedEffect(session == null, answered) {
            if (session != null) return@LaunchedEffect
            scene.ringing = 0f; scene.dawn = 0f; scene.ringingMinute = -1
            delay(if (answered != null) 1500L else 400L + (graceUntil - SystemClock.uptimeMillis()).coerceAtLeast(0L))
            if (RingState.session.value == null) finish()
        }
        Box(Modifier.fillMaxSize()) {
            AndroidView({ w.view }, Modifier.fillMaxSize())
            val s = shown
            if (s != null) key(s.token) { RingScreen(ui, scene, session?.takeIf { it.token == s.token } ?: s, answered != null || session == null, taskFirst, ::snooze, ::stop) }
        }
    }

    private fun brightness(v: Float) { val p = window.attributes; if (p.screenBrightness != v) { p.screenBrightness = v; window.attributes = p } }

    private fun stop() {
        val s = RingState.session.value ?: return
        if (answered != null) return
        // A volume key or an old tap cannot replace the task; only the task itself ends here with the answer.
        answered = s.token
        scene.ringing = 0f; brightness(-1f)
        Fx.moment(if (s.kind == RingKind.TIMER) Cue.RESET else Cue.ALARM_DISMISS, Pulse.ALARM_DISMISS)
        RingState.dismiss()
    }

    private fun snooze() {
        val s = RingState.session.value ?: return
        if (answered != null || s.kind == RingKind.DAWN) return
        answered = s.token
        scene.ringing = 0f
        if (s.kind == RingKind.TIMER) Fx.moment(Cue.TIMER_SET, Pulse.TIMER_SET, strength = 0.7f) else Fx.moment(Cue.ALARM_SNOOZE, Pulse.STOP, strength = 0.6f)
        RingState.snooze()
    }

    /** The receiver could not start the service from the background: this activity, being visible, can. */
    private fun startFromFallback(intent: Intent?) {
        if (intent?.hasExtra(RingService.EXTRA_KIND) != true || RingState.session.value != null) return
        val start = Intent(this, RingService::class.java).setAction(RingService.ACTION_RING)
        intent.extras?.let { start.putExtras(it) }
        try { startForegroundService(start); graceUntil = SystemClock.uptimeMillis() + 3_000L } catch (e: Exception) { Log.e(TAG, "could not start the ring service from the ring screen", e) }
        intent.removeExtra(RingService.EXTRA_KIND) // a re-delivery of this intent must not ring again
    }

    private fun hideBars() {
        window.decorView.windowInsetsController?.let { it.hide(WindowInsets.Type.systemBars()); it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE }
    }
}
