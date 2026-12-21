package dev.clockform.clock.core

import android.content.Context
import android.content.SharedPreferences
import android.text.format.DateFormat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** User settings, persisted in shared preferences, mirrored into [SceneBus]. Main thread writes; anyone reads. */
object SettingsStore {
    private lateinit var prefs: SharedPreferences
    private lateinit var appContext: Context
    private val _state = MutableStateFlow(Settings())
    val state: StateFlow<Settings> = _state.asStateFlow()
    val value: Settings get() = _state.value

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        appContext = context.applicationContext
        // Device-protected so the ring screen can read the theme before the first unlock after a reboot.
        prefs = appContext.createDeviceProtectedStorageContext().getSharedPreferences("settings", Context.MODE_PRIVATE)
        _state.value = read()
        mirror(_state.value)
    }

    fun update(change: (Settings) -> Settings) {
        val next = change(_state.value)
        if (next == _state.value) return
        _state.value = next
        write(next)
        mirror(next)
    }

    /** The effective 24-hour choice. */
    fun is24h(): Boolean = value.use24h ?: DateFormat.is24HourFormat(appContext)

    private fun mirror(s: Settings) {
        SceneBus.theme = s.theme
        SceneBus.quality = s.quality
        SceneBus.fpsCap = s.fpsCap
        SceneBus.adaptiveResolution = s.adaptiveResolution
        SceneBus.motion = s.motion
        SceneBus.use24h = is24h()
    }

    private fun read(): Settings {
        val d = Settings()
        return Settings(
            theme = enumOr(prefs.getString("theme", null), d.theme),
            quality = enumOr(prefs.getString("quality", null), d.quality),
            fpsCap = prefs.getInt("fpsCap", d.fpsCap),
            adaptiveResolution = prefs.getBoolean("adaptiveResolution", d.adaptiveResolution),
            motion = prefs.getFloat("motion", d.motion),
            masterVolume = prefs.getFloat("masterVolume", d.masterVolume),
            uiVolume = prefs.getFloat("uiVolume", d.uiVolume),
            ambientOn = prefs.getBoolean("ambientOn", d.ambientOn),
            ambientVolume = prefs.getFloat("ambientVolume", d.ambientVolume),
            clockTick = prefs.getBoolean("clockTick", d.clockTick),
            haptics = prefs.getFloat("haptics", d.haptics),
            use24h = when (prefs.getInt("use24h", -1)) { 0 -> false; 1 -> true; else -> null },
        )
    }

    private fun write(s: Settings) {
        prefs.edit()
            .putString("theme", s.theme.name)
            .putString("quality", s.quality.name)
            .putInt("fpsCap", s.fpsCap)
            .putBoolean("adaptiveResolution", s.adaptiveResolution)
            .putFloat("motion", s.motion)
            .putFloat("masterVolume", s.masterVolume)
            .putFloat("uiVolume", s.uiVolume)
            .putBoolean("ambientOn", s.ambientOn)
            .putFloat("ambientVolume", s.ambientVolume)
            .putBoolean("clockTick", s.clockTick)
            .putFloat("haptics", s.haptics)
            .putInt("use24h", when (s.use24h) { null -> -1; false -> 0; true -> 1 })
            .apply()
    }

    private inline fun <reified E : Enum<E>> enumOr(name: String?, fallback: E): E =
        name?.let { n -> enumValues<E>().firstOrNull { it.name == n } } ?: fallback
}
