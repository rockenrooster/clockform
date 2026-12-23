package dev.clockform.clock.dev

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import dev.clockform.clock.BuildConfig
import dev.clockform.clock.audio.Sound

/** Development builds remember to be silent, also when an alarm starts the process (tests on a phone in use). */
object Tools {
    private fun prefs(c: Context) = c.applicationContext.createDeviceProtectedStorageContext().getSharedPreferences("dev", Context.MODE_PRIVATE)
    fun init(c: Context) { if (BuildConfig.DEV) Sound.mute = prefs(c).getBoolean("mute", false) }
    fun mute(c: Context, on: Boolean) { if (BuildConfig.DEV) { prefs(c).edit().putBoolean("mute", on).commit(); Sound.mute = on } }

    var zoom by mutableFloatStateOf(1f)
    var font by mutableFloatStateOf(1f)

    /** The interface as on a phone [zoom] times smaller, with type [font] times larger: small screens without having one. */
    @Composable
    fun Sized(content: @Composable () -> Unit) {
        if (!BuildConfig.DEV) { content(); return }
        val d = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(d.density * zoom, d.fontScale * font), content = content)
    }
}
