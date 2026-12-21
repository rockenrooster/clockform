package dev.clockform.clock.alarm

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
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
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import dev.clockform.clock.audio.Feedback
import dev.clockform.clock.core.BurstKind
import dev.clockform.clock.core.Cue
import dev.clockform.clock.core.Mode
import dev.clockform.clock.core.SceneBus
import dev.clockform.clock.core.SceneEvent
import dev.clockform.clock.core.SettingsStore
import dev.clockform.clock.render.SceneViews
import dev.clockform.clock.render.DisplayRate
import dev.clockform.clock.theme.Themes
import kotlinx.coroutines.delay

/**
 * The cinematic wake-up, over the lock screen (it stays over the keyguard; it never asks to dismiss it).
 * Hosts the full scene with the ring overlay on top. It only presents and forwards decisions: the sound, the
 * timeouts and the state all live in [RingService], so nothing breaks if this never shows or is killed.
 * Direct-boot aware: only device-protected state is touched.
 */
class RingActivity : ComponentActivity() {

    companion object {
        /** True from a successful onCreate until onDestroy (main thread): the ring screen exists. */
        @Volatile internal var active = false
            private set

        /** True between onStart and onStop: the ring screen is what the user sees. */
        @Volatile internal var visible = false
            private set
    }

    /** What the user chose, kept while the scene's burst plays out before finishing. */
    private data class Exit(val action: RingAction, val token: Long)

    private var surface: View? = null
    private var exit by mutableStateOf<Exit?>(null)
    private var savedMode: Mode = Mode.CLOCK
    private var savedInsetTop = 0f
    private var savedInsetBottom = 0f
    private var savedInsetLeft = 0f
    private var savedInsetRight = 0f
    private var savedVeil = 0f
    private var sceneTaken = false
    /** uptimeMillis until which a just-started ring service may still be on its way (fallback path). */
    private var startGraceUntil = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.setDecorFitsSystemWindows(false)
        hideSystemBars()

        AlarmRepository.init(this)
        val fallback = hasRingExtras(intent)
        startFromFallback(intent)
        if (RingState.session.value == null && !fallback) {
            finish()
            return
        }

        savedMode = SceneBus.mode
        savedInsetTop = SceneBus.insetTopPx
        savedInsetBottom = SceneBus.insetBottomPx
        savedInsetLeft = SceneBus.insetLeftPx
        savedInsetRight = SceneBus.insetRightPx
        savedVeil = SceneBus.veil
        sceneTaken = true
        active = true
        // The wake-up owns the whole scene: no veil from an open panel, no half-finished mode drag, no side insets
        // until the overlay reports its own.
        SceneBus.veil = 0f
        SceneBus.modeDrag = Float.NaN
        SceneBus.insetLeftPx = 0f
        SceneBus.insetRightPx = 0f
        DisplayRate.apply(this)

        // Decisions are made with the gesture (or volume keys / notification), never by backing out.
        onBackPressedDispatcher.addCallback(this) { }

        val view = SceneViews.create(this)
        surface = view
        setContent { RingScreen(view) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        startFromFallback(intent)
    }

    override fun onStart() {
        super.onStart()
        visible = true
        RingService.instance?.onRingScreenVisible(true)
    }

    override fun onStop() {
        visible = false
        RingService.instance?.onRingScreenVisible(false)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        SceneViews.resume(surface)
    }

    override fun onPause() {
        SceneViews.pause(surface)
        super.onPause()
    }

    override fun onDestroy() {
        active = false // singleInstance: there is never a second ring screen alive
        restoreScene()
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    /** Volume keys: snooze an alarm, stop a timer (the gentler reflex for each). */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE -> {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    val s = RingState.session.value
                    if (s != null) commit(if (s.kind == RingKind.TIMER) RingAction.DISMISS else RingAction.SNOOZE)
                }
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    @Composable
    private fun RingScreen(view: View) {
        val session by RingState.session.collectAsState()
        // The session on stage: stays after it ends so the overlay can fade out over the burst.
        var shown by remember { mutableStateOf(RingState.session.value) }
        val settings by SettingsStore.state.collectAsState()

        LaunchedEffect(session?.token) {
            val s = session ?: return@LaunchedEffect
            shown = s
            if (exit != null && exit?.token != s.token) exit = null // a queued ring took the stage
            SceneBus.mode = if (s.kind == RingKind.TIMER) Mode.TIMER else Mode.CLOCK
            SceneBus.theme = s.theme
        }

        // The awakening follows the voice, frame by frame.
        LaunchedEffect(Unit) {
            while (true) {
                withFrameNanos { }
                if (exit == null && RingState.session.value != null) {
                    SceneBus.ringing = RingState.level.coerceAtLeast(0.002f)
                }
            }
        }

        // Leave when nothing rings any more: after the burst if the user chose, quickly if it ended elsewhere.
        LaunchedEffect(session == null, exit) {
            if (session == null) {
                val serviceGrace = (startGraceUntil - SystemClock.uptimeMillis()).coerceAtLeast(0L)
                delay(if (exit != null) 1100L else 400L + serviceGrace)
                if (RingState.session.value == null) finishRing()
            }
        }

        Box(Modifier.fillMaxSize()) {
            AndroidView(factory = { view }, modifier = Modifier.fillMaxSize())
            val s = shown
            if (s != null) key(s.token) {
                RingOverlay(
                    session = s,
                    palette = Themes.spec(s.theme).ui,
                    fontFamily = Themes.spec(s.theme).font.family,
                    motion = settings.motion,
                    visible = exit == null && session != null,
                    onInsets = ::applyInsets,
                    onCommit = ::commit,
                )
            }
        }
    }

    private fun commit(action: RingAction) {
        val s = RingState.session.value ?: return
        if (exit != null) return
        exit = Exit(action, s.token)
        SceneBus.ringing = 0f
        val timer = s.kind == RingKind.TIMER
        when (action) {
            RingAction.DISMISS -> {
                Feedback.cue(Cue.ALARM_DISMISS)
                SceneBus.post(SceneEvent.Burst(BurstKind.ALARM_DISMISS))
                RingState.dismiss()
            }
            RingAction.SNOOZE -> {
                if (timer) {
                    Feedback.cue(Cue.TIMER_SET)
                    SceneBus.post(SceneEvent.Burst(BurstKind.TIMER_SET, strength = 0.7f))
                } else {
                    Feedback.cue(Cue.ALARM_SNOOZE)
                    SceneBus.post(SceneEvent.Burst(BurstKind.STOP, strength = 0.6f))
                }
                RingState.snooze()
            }
        }
    }

    private fun finishRing() {
        restoreScene()
        finish()
    }

    private fun restoreScene() {
        if (!sceneTaken) return
        sceneTaken = false
        SceneBus.mode = savedMode
        SceneBus.theme = SettingsStore.value.theme
        SceneBus.insetTopPx = savedInsetTop
        SceneBus.insetBottomPx = savedInsetBottom
        SceneBus.insetLeftPx = savedInsetLeft
        SceneBus.insetRightPx = savedInsetRight
        SceneBus.veil = savedVeil
        SceneBus.modeDrag = Float.NaN
        // Only the service may keep the scene ringing (it still rings if this screen was closed some other way).
        if (RingState.session.value == null) {
            SceneBus.ringing = 0f
            SceneBus.ringingMinuteOfDay = -1
        }
    }

    /** Where the overlay's controls sit; ignored once the scene has been handed back (late layout passes). */
    private fun applyInsets(insets: RingInsets) {
        if (!sceneTaken) return
        SceneBus.insetTopPx = insets.top
        SceneBus.insetBottomPx = insets.bottom
        SceneBus.insetLeftPx = 0f
        SceneBus.insetRightPx = insets.right
    }

    /** Fallback path: the receiver could not start the service, so this (visible) activity starts it. */
    private fun startFromFallback(intent: Intent?) {
        if (intent == null || !hasRingExtras(intent) || RingState.session.value != null) return
        val start = Intent(this, RingService::class.java).setAction(RingService.ACTION_RING)
        intent.extras?.let { start.putExtras(it) }
        try {
            startForegroundService(start)
            startGraceUntil = SystemClock.uptimeMillis() + 3_000L
        } catch (e: Exception) {
            android.util.Log.e(TAG, "could not start the ring service from the ring screen", e)
        }
        // Consume the extras so a later re-delivery of this intent cannot ring again.
        intent.removeExtra(RingService.EXTRA_KIND)
    }

    private fun hasRingExtras(intent: Intent?): Boolean = intent?.hasExtra(RingService.EXTRA_KIND) == true

    private fun hideSystemBars() {
        window.decorView.windowInsetsController?.let {
            it.hide(WindowInsets.Type.systemBars())
            it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }
}
