package dev.clockform.clock.dev

import android.content.Context
import dev.clockform.clock.BuildConfig
import dev.clockform.clock.audio.Sound

/** Development builds remember to be silent, also when an alarm starts the process (tests on a phone in use). */
object Tools {
    private fun prefs(c: Context) = c.applicationContext.createDeviceProtectedStorageContext().getSharedPreferences("dev", Context.MODE_PRIVATE)
    fun init(c: Context) { if (BuildConfig.DEV) Sound.mute = prefs(c).getBoolean("mute", false) }
    fun mute(c: Context, on: Boolean) { if (BuildConfig.DEV) { prefs(c).edit().putBoolean("mute", on).commit(); Sound.mute = on } }
}
