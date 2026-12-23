package dev.clockform.clock.core

import android.content.Context
import android.content.SharedPreferences
import android.text.format.DateFormat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** When the world changes by itself. */
enum class AutoStyle { OFF, DAILY, DAY_NIGHT }

/** The owner's choices. Volumes and strengths 0..1. */
data class Settings(
    val style: StyleId = StyleId.NEBULA,
    val auto: AutoStyle = AutoStyle.OFF,
    val dayStyle: StyleId = StyleId.PAPERCUT,
    val nightStyle: StyleId = StyleId.HANAMI,
    val favourites: Set<StyleId> = emptySet(),
    val quality: Quality = Quality.HIGH,
    /** 0 = adaptive (the display's rate while things happen, 60 at rest), -1 = always the display's rate, else a cap. */
    val fpsCap: Int = 0,
    /** 0 = reduced motion: no parallax, shake or drift. */
    val motion: Float = 1f,
    val masterVolume: Float = 0.8f,
    val uiVolume: Float = 0.7f,
    val ambientOn: Boolean = true,
    val ambientVolume: Float = 0.45f,
    /** Audible seconds on the clock. */
    val clockTick: Boolean = false,
    val hourChime: Boolean = true,
    /** 0 = haptics off. */
    val haptics: Float = 0.8f,
    /** null = the system's setting. */
    val use24h: Boolean? = null,
    val showSeconds: Boolean = true,
    val keepScreenOn: Boolean = true,
    /** Time zone ids of the world clock, in order. */
    val cities: List<String> = emptyList(),
    /** Timer lengths offered on the timer page, ms. */
    val presets: List<Long> = listOf(60_000L, 180_000L, 300_000L, 600_000L, 1_800_000L),
    /** Volume keys start, stop and lap the stopwatch while it is on screen. */
    val volumeKeys: Boolean = true,
    /** Has seen the short introduction to the gestures. */
    val introduced: Boolean = false,
)

/** Settings in device-protected storage (the ring screen needs them before the first unlock). Main thread writes. */
object SettingsStore {
    private lateinit var prefs: SharedPreferences
    private lateinit var app: Context
    private val _state = MutableStateFlow(Settings())
    val state: StateFlow<Settings> = _state.asStateFlow()
    val value: Settings get() = _state.value

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        app = context.applicationContext
        prefs = app.createDeviceProtectedStorageContext().getSharedPreferences("settings", Context.MODE_PRIVATE)
        _state.value = read()
        TimeBus.use24h = is24h()
    }

    fun update(change: (Settings) -> Settings) {
        val next = change(_state.value)
        if (next == _state.value) return
        _state.value = next
        write(next)
        TimeBus.use24h = is24h()
    }

    /** The effective 24-hour choice; call [refresh] when the system's may have changed. */
    fun is24h(): Boolean = value.use24h ?: DateFormat.is24HourFormat(app)
    fun refresh() { TimeBus.use24h = is24h() }

    // Keys from version 1 keep their names ("theme" ...), so an update keeps everything.
    private fun read(): Settings {
        val d = Settings()
        return Settings(
            style = StyleId.of(prefs.getString("theme", null)) ?: d.style,
            auto = enumOr(prefs.getString("auto", null), d.auto),
            dayStyle = StyleId.of(prefs.getString("dayStyle", null)) ?: d.dayStyle,
            nightStyle = StyleId.of(prefs.getString("nightStyle", null)) ?: d.nightStyle,
            favourites = (prefs.getString("favourites", "") ?: "").split(',').mapNotNull { StyleId.of(it) }.toSet(),
            quality = enumOr(prefs.getString("quality", null), d.quality),
            fpsCap = prefs.getInt("fpsCap", d.fpsCap),
            motion = prefs.getFloat("motion", d.motion),
            masterVolume = prefs.getFloat("masterVolume", d.masterVolume),
            uiVolume = prefs.getFloat("uiVolume", d.uiVolume),
            ambientOn = prefs.getBoolean("ambientOn", d.ambientOn),
            ambientVolume = prefs.getFloat("ambientVolume", d.ambientVolume),
            clockTick = prefs.getBoolean("clockTick", d.clockTick),
            hourChime = prefs.getBoolean("hourChime", d.hourChime),
            haptics = prefs.getFloat("haptics", d.haptics),
            use24h = when (prefs.getInt("use24h", -1)) { 0 -> false; 1 -> true; else -> null },
            showSeconds = prefs.getBoolean("showSeconds", d.showSeconds),
            keepScreenOn = prefs.getBoolean("keepScreenOn", d.keepScreenOn),
            cities = (prefs.getString("cities", "") ?: "").split(',').filter { it.isNotBlank() },
            presets = (prefs.getString("presets", null) ?: "").split(',').mapNotNull { it.toLongOrNull() }.ifEmpty { d.presets },
            volumeKeys = prefs.getBoolean("volumeKeys", d.volumeKeys),
            introduced = prefs.getBoolean("introduced", d.introduced),
        )
    }

    private fun write(s: Settings) {
        prefs.edit()
            .putString("theme", s.style.name)
            .putString("auto", s.auto.name)
            .putString("dayStyle", s.dayStyle.name)
            .putString("nightStyle", s.nightStyle.name)
            .putString("favourites", s.favourites.joinToString(",") { it.name })
            .putString("quality", s.quality.name)
            .putInt("fpsCap", s.fpsCap)
            .putFloat("motion", s.motion)
            .putFloat("masterVolume", s.masterVolume)
            .putFloat("uiVolume", s.uiVolume)
            .putBoolean("ambientOn", s.ambientOn)
            .putFloat("ambientVolume", s.ambientVolume)
            .putBoolean("clockTick", s.clockTick)
            .putBoolean("hourChime", s.hourChime)
            .putFloat("haptics", s.haptics)
            .putInt("use24h", when (s.use24h) { null -> -1; false -> 0; true -> 1 })
            .putBoolean("showSeconds", s.showSeconds)
            .putBoolean("keepScreenOn", s.keepScreenOn)
            .putString("cities", s.cities.joinToString(","))
            .putString("presets", s.presets.joinToString(","))
            .putBoolean("volumeKeys", s.volumeKeys)
            .putBoolean("introduced", s.introduced)
            .apply()
    }

    private inline fun <reified E : Enum<E>> enumOr(name: String?, fallback: E): E =
        name?.let { n -> enumValues<E>().firstOrNull { it.name == n } } ?: fallback
}
