package dev.clockform.clock.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.clockform.clock.alarm.Notifications

/**
 * Asks for what alarms need, at the moment it matters (the first alarm or timer), never at launch:
 * POST_NOTIFICATIONS (API 33+), then — on API 34+ if the user hasn't granted it — an in-theme offer to open the
 * full-screen-intent setting so alarms can take over the lock screen.
 */
class PermissionGate internal constructor(
    private val context: Context,
    private val state: StageState,
    private val requestNotifications: () -> Unit,
) {
    private var askedNotifications = false

    fun onScheduled() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            !askedNotifications
        ) {
            askedNotifications = true
            requestNotifications()
        } else {
            checkFullScreen()
        }
    }

    internal fun checkFullScreen() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        if (Notifications.canUseFullScreenIntent(context)) return
        if (prefs(context).getBoolean(KEY_FSI_DECLINED, false)) return
        state.fullScreenPrompt = true
    }

    companion object {
        internal const val KEY_FSI_DECLINED = "fsiDeclined"
        internal fun prefs(context: Context) =
            context.applicationContext.getSharedPreferences("ui", Context.MODE_PRIVATE)
    }
}

@Composable
fun rememberPermissionGate(state: StageState): PermissionGate {
    val context = LocalContext.current
    val holder = remember { arrayOfNulls<PermissionGate>(1) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        holder[0]?.checkFullScreen()
    }
    return remember(state, launcher) {
        PermissionGate(context, state) { launcher.launch(Manifest.permission.POST_NOTIFICATIONS) }.also { holder[0] = it }
    }
}

/** The in-theme offer to open the full-screen-intent setting (API 34+). */
@Composable
fun FullScreenPrompt(visible: Boolean, frame: Frame, onDismiss: () -> Unit) {
    val progress by animateFloatAsState(
        if (visible) 1f else 0f, if (visible) spring(dampingRatio = 0.8f, stiffness = 300f) else tween(200), label = "fsi",
    )
    if (!visible && progress <= 0.002f) return
    val ui = LocalUi.current
    val context = LocalContext.current

    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = progress.coerceIn(0f, 1f) }
            .drawBehind { drawRect(Color.Black.copy(alpha = 0.45f)) }
            .pointerInput(Unit) { detectTapGestures { } }
            .padding(start = frame.start + 24.dp, end = frame.end + 24.dp, top = frame.top, bottom = frame.bottom),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .graphicsLayer {
                    val s = 0.94f + 0.06f * progress
                    scaleX = s; scaleY = s
                    translationY = (1f - progress) * 24.dp.toPx()
                }
                .glass(ui, 26.dp, fillBoost = 0.35f)
                .padding(horizontal = 24.dp, vertical = 26.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // A sun breaking a horizon line: the wake-up the permission enables.
            Canvas(Modifier.size(64.dp)) {
                val c = Offset(size.width / 2f, size.height * 0.62f)
                val r = size.minDimension * 0.28f
                drawCircle(
                    Brush.radialGradient(listOf(ui.accent.copy(alpha = 0.55f), Color.Transparent), center = c, radius = r * 2.2f),
                    radius = r * 2.2f, center = c,
                )
                drawArc(ui.accent, 180f, 180f, false, Offset(c.x - r, c.y - r), Size(r * 2, r * 2), style = Stroke(1.8f * density))
                drawLine(ui.ink, Offset(0f, c.y), Offset(size.width, c.y), 1.2f * density, StrokeCap.Round)
            }
            Spacer(Modifier.height(14.dp))
            Caps("Let alarms wake the screen", size = 11.sp, color = ui.ink, tracking = 0.24f, align = TextAlign.Center)
            Spacer(Modifier.height(10.dp))
            Body(
                "Android asks before an app may fill the lock screen. Allow it so your alarms rise over everything " +
                    "— otherwise they ring as a notification.",
                size = 14.sp, color = ui.inkDim, align = TextAlign.Center,
            )
            Spacer(Modifier.height(22.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GlassButton(
                    "Not now",
                    onClick = {
                        PermissionGate.prefs(context).edit().putBoolean(PermissionGate.KEY_FSI_DECLINED, true).apply()
                        onDismiss()
                    },
                    modifier = Modifier.weight(1f),
                )
                GlassButton(
                    "Allow",
                    onClick = {
                        onDismiss()
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:${context.packageName}")),
                                )
                            }
                        }
                    },
                    modifier = Modifier.weight(1f),
                    emphasis = true,
                )
            }
        }
    }
}
