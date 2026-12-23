package dev.clockform.clock.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import dev.clockform.clock.R
import dev.clockform.clock.alarm.AlarmScheduler
import dev.clockform.clock.alarm.Notifications

/** What Android may still withhold from an alarm clock, and where to grant it. */
enum class Need(val title: Int, val why: Int, val act: Int = R.string.allow) {
    NOTIFICATIONS(R.string.need_notifications, R.string.need_notifications_why),
    EXACT(R.string.need_exact, R.string.need_exact_why),
    FULL_SCREEN(R.string.need_full_screen, R.string.need_full_screen_why),
    VOLUME(R.string.need_volume, R.string.need_volume_why, R.string.need_volume_act);

    fun missing(c: Context): Boolean = when (this) {
        NOTIFICATIONS -> !Notifications.areEnabled(c)
        EXACT -> !AlarmScheduler.canScheduleExact(c)
        FULL_SCREEN -> !Notifications.canUseFullScreenIntent(c)
        VOLUME -> c.getSystemService(AudioManager::class.java).let { it.getStreamVolume(AudioManager.STREAM_ALARM) <= it.getStreamMaxVolume(AudioManager.STREAM_ALARM) / 7 }
    }

    fun open(c: Context) {
        if (this == VOLUME) { runCatching { val am = c.getSystemService(AudioManager::class.java); am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM) * 2 / 3, 0) }; return }
        val app = Uri.parse("package:${c.packageName}")
        c.go(when (this) {
            NOTIFICATIONS -> Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, c.packageName)
            EXACT -> if (Build.VERSION.SDK_INT >= 31) Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, app) else return
            FULL_SCREEN -> if (Build.VERSION.SDK_INT >= 34) Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, app) else return
            VOLUME -> return
        })
    }
}

/** Asks for what alarms need at the moment it matters: when the first alarm or timer is set, never at the start. */
class Gate internal constructor(private val context: Context, private val stage: Stage, private val texts: Map<Need, Pair<String, String>>, private val ask: () -> Unit) {
    private var asked = false
    private var told = false

    fun onScheduled() {
        if (Build.VERSION.SDK_INT >= 33 && !asked && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) { asked = true; ask() } else remind()
    }

    /** One line, once per visit; Settings lists whatever is missing until it is granted. */
    internal fun remind() {
        if (told) return
        val n = Need.entries.firstOrNull { it.missing(context) } ?: return
        told = true
        if (n == Need.VOLUME) {
            // Some keep it low on purpose: once a week is enough.
            val p = context.getSharedPreferences("gate", Context.MODE_PRIVATE); val now = System.currentTimeMillis()
            if (now - p.getLong("volume", 0L) in 0L..7 * 86_400_000L) return
            p.edit().putLong("volume", now).apply()
        }
        val (text, act) = texts.getValue(n)
        stage.tell(text, act) { n.open(context) }
    }
}

val LocalGate = staticCompositionLocalOf<Gate> { error("no gate") }

@Composable
fun rememberGate(stage: Stage): Gate {
    val context = LocalContext.current
    val holder = remember { arrayOfNulls<Gate>(1) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { holder[0]?.remind() }
    val texts = Need.entries.associateWith { stringResource(it.title) to stringResource(it.act) }
    return remember(stage, launcher) { Gate(context, stage, texts) { launcher.launch(Manifest.permission.POST_NOTIFICATIONS) }.also { holder[0] = it } }
}

/** In Settings, above everything else: what alarms still lack. Nothing when all is well. */
@Composable
fun Needs() {
    val context = LocalContext.current
    var round by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { round++ }
    val missing = remember(round) { Need.entries.filter { it.missing(context) } }
    if (missing.isEmpty()) return
    Heading(stringResource(R.string.needs), icon = Icon.ALARM)
    Column(Modifier.fillMaxWidth().padding(bottom = 4.dp)) { for (n in missing) Item(stringResource(n.title), stringResource(n.why)) { Button(stringResource(n.act), { n.open(context); round++ }, on = true, height = 42.dp) } }
}
