package dev.clockform.clock.ui

import android.app.WallpaperManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.icu.util.TimeZone
import android.media.AudioManager
import android.net.Uri
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.clockform.clock.BuildConfig
import dev.clockform.clock.R
import dev.clockform.clock.audio.Sound
import dev.clockform.clock.core.AlarmTone
import dev.clockform.clock.core.Cue
import dev.clockform.clock.core.Mode
import dev.clockform.clock.core.Quality
import dev.clockform.clock.core.Settings
import dev.clockform.clock.core.SettingsStore
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun change(f: (Settings) -> Settings) = SettingsStore.update(f)

@Composable
fun ColumnScope.SettingsSheet() {
    val stage = LocalStage.current; val context = LocalContext.current
    val s by SettingsStore.state.collectAsState()
    Title(stringResource(R.string.settings)) { BareButton(Icon.PLUS, stringResource(R.string.close), { stage.close() }, t = { 1f }, cue = null) }
    val scroll = rememberScrollState()
    Column(Modifier.weight(1f).edges(10.dp, 30.dp).verticalScroll(scroll).padding(horizontal = 24.dp).padding(bottom = 48.dp)) {
        Needs()
        // On top while there is something to get; found meanwhile, it stays where the finger is.
        val waiting = updateWaiting(); val news = remember { waiting }
        if (news) UpdateSection()

        Heading(stringResource(R.string.set_clock), icon = Icon.CLOCK)
        Item(stringResource(R.string.set_24h))
        Pick(listOf(stringResource(R.string.set_24h_system), stringResource(R.string.set_24h_12), stringResource(R.string.set_24h_24)), when (s.use24h) { null -> 0; false -> 1; true -> 2 }, { i -> change { it.copy(use24h = when (i) { 0 -> null; 1 -> false; else -> true }) } })
        Item(stringResource(R.string.set_seconds)) { Toggle(s.showSeconds, { v -> change { it.copy(showSeconds = v) } }, stringResource(R.string.set_seconds)) }
        Item(stringResource(R.string.set_awake), stringResource(R.string.set_awake_hint)) { Toggle(s.keepScreenOn, { v -> change { it.copy(keepScreenOn = v) } }, stringResource(R.string.set_awake)) }
        Item(stringResource(R.string.world_clock), if (s.cities.isEmpty()) stringResource(R.string.cities_none) else s.cities.joinToString(", ") { cityName(it) }, onClick = { stage.open(Panel.CITIES) }) { Glyph(Icon.RIGHT, size = 18.dp) { it.dim.copy(alpha = 1f) } }

        Heading(stringResource(R.string.sound), icon = Icon.SOUND)
        AlarmLevel()
        Level(stringResource(R.string.set_volume), s.masterVolume) { v -> change { it.copy(masterVolume = v) } }
        Level(stringResource(R.string.set_volume_ui), s.uiVolume) { v -> change { it.copy(uiVolume = v) } }
        Item(stringResource(R.string.set_ambient), stringResource(R.string.set_ambient_hint)) { Toggle(s.ambientOn, { v -> change { it.copy(ambientOn = v) } }, stringResource(R.string.set_ambient)) }
        if (s.ambientOn) Level(stringResource(R.string.volume), s.ambientVolume, said = stringResource(R.string.set_volume_ambient)) { v -> change { it.copy(ambientVolume = v) } }
        Item(stringResource(R.string.set_tick)) { Toggle(s.clockTick, { v -> change { it.copy(clockTick = v) } }, stringResource(R.string.set_tick)) }
        Item(stringResource(R.string.set_chime), stringResource(R.string.set_chime_hint)) { Toggle(s.hourChime, { v -> change { it.copy(hourChime = v) } }, stringResource(R.string.set_chime)) }

        Heading(stringResource(R.string.set_touch), icon = Icon.VIBRATE)
        Level(stringResource(R.string.set_haptics), s.haptics, { Fx.cue(Cue.DETENT_MAJOR) }) { v -> change { it.copy(haptics = v) } }
        Item(stringResource(R.string.set_volume_keys), stringResource(R.string.set_volume_keys_hint)) { Toggle(s.volumeKeys, { v -> change { it.copy(volumeKeys = v) } }, stringResource(R.string.set_volume_keys)) }

        Heading(stringResource(R.string.set_picture), icon = Icon.EYE)
        Item(stringResource(R.string.set_quality), stringResource(R.string.set_quality_hint))
        Pick(listOf(R.string.q_low, R.string.q_medium, R.string.q_high, R.string.q_ultra).map { stringResource(it) }, s.quality.ordinal, { i -> change { it.copy(quality = Quality.entries[i]) } })
        Spacer(Modifier.height(10.dp))
        Item(stringResource(R.string.set_fps), stringResource(R.string.set_fps_hint))
        val caps = listOf(0, 60, -1)
        Pick(listOf(stringResource(R.string.fps_adaptive), "60", stringResource(R.string.fps_max)), caps.indexOf(s.fpsCap).coerceAtLeast(0), { i -> change { it.copy(fpsCap = caps[i]) } })
        Item(stringResource(R.string.set_motion), stringResource(R.string.set_motion_hint)) { Toggle(s.motion < 0.5f, { v -> change { it.copy(motion = if (v) 0f else 1f) } }, stringResource(R.string.set_motion)) }

        Heading(stringResource(R.string.set_elsewhere), icon = Icon.MOON)
        Item(stringResource(R.string.bedside), stringResource(R.string.bedside_hint), onClick = { stage.close(quiet = true); stage.go(Mode.CLOCK, quiet = true); stage.bedside = true }) { Glyph(Icon.RIGHT, size = 18.dp) { it.dim.copy(alpha = 1f) } }
        Item(stringResource(R.string.set_dream), stringResource(R.string.set_dream_hint), onClick = { context.go(Intent(android.provider.Settings.ACTION_DREAM_SETTINGS)) }) { Glyph(Icon.RIGHT, size = 18.dp) { it.dim.copy(alpha = 1f) } }
        Item(stringResource(R.string.set_wallpaper), stringResource(R.string.set_wallpaper_hint), onClick = {
            context.go(Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, ComponentName(context, dev.clockform.clock.extras.WorldWallpaper::class.java)))
        }) { Glyph(Icon.RIGHT, size = 18.dp) { it.dim.copy(alpha = 1f) } }

        val widgets = remember { AppWidgetManager.getInstance(context) }
        if (remember { widgets.isRequestPinAppWidgetSupported }) Item(stringResource(R.string.set_widget), stringResource(R.string.set_widget_hint), onClick = {
            try { widgets.requestPinAppWidget(ComponentName(context, dev.clockform.clock.extras.ClockWidget::class.java), null, null) } catch (_: RuntimeException) { }
        }) { Glyph(Icon.PLUS, size = 18.dp) { it.dim.copy(alpha = 1f) } }

        if (!news) UpdateSection()
        Heading(stringResource(R.string.set_about), icon = Icon.HEART)
        Item("ClockForm ${BuildConfig.VERSION_NAME}", stringResource(R.string.about_line))
        Item(stringResource(R.string.about_intro), onClick = { stage.close(quiet = true); stage.go(Mode.CLOCK, quiet = true); change { it.copy(introduced = false) } }) { Glyph(Icon.RIGHT, size = 18.dp) { it.dim.copy(alpha = 1f) } }
        Item(stringResource(R.string.about_source), "github.com/${BuildConfig.REPO}", onClick = { context.go(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/${BuildConfig.REPO}"))) }) { Glyph(Icon.RIGHT, size = 18.dp) { it.dim.copy(alpha = 1f) } }
    }
}

internal fun Context.go(i: Intent) { runCatching { startActivity(i) } }

@Composable
private fun Level(name: String, value: Float, onDone: () -> Unit = { Fx.cue(Cue.TAP) }, said: String = name, onChange: (Float) -> Unit) = Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
    Words(name, Modifier.width(118.dp), 15.sp, caps = false, lines = 2)
    Slide(value, onChange, said, Modifier.weight(1f), onDone = onDone)
}

/** The phone's own alarm volume: alarms and timers ring with it, whatever the app's sounds are set to. Letting go plays a little of it. */
@Composable
private fun AlarmLevel() {
    val context = LocalContext.current; val am = remember { context.getSystemService(AudioManager::class.java) }; val scope = rememberCoroutineScope()
    val top = remember { am.getStreamMaxVolume(AudioManager.STREAM_ALARM).coerceAtLeast(1) }; val least = remember { am.getStreamMinVolume(AudioManager.STREAM_ALARM) }
    var v by remember { mutableIntStateOf(am.getStreamVolume(AudioManager.STREAM_ALARM)) }
    // Others change it too: the volume keys, the warning above, Android's own settings.
    LaunchedEffect(Unit) { while (true) { v = am.getStreamVolume(AudioManager.STREAM_ALARM); delay(400) } }
    val sample = remember { arrayOfNulls<Job>(1) }
    DisposableEffect(Unit) { onDispose { if (sample[0]?.isActive == true) Sound.stopPreview() } }
    Level(stringResource(R.string.set_volume_alarm), v / top.toFloat(), {
        sample[0]?.cancel()
        sample[0] = scope.launch { Sound.previewTone(AlarmTone.of(SettingsStore.value.style)); delay(2600); Sound.stopPreview() }
    }) { x ->
        val i = (x * top).roundToInt().coerceIn(least, top)
        if (i != v) runCatching { am.setStreamVolume(AudioManager.STREAM_ALARM, i, 0); v = i }
    }
}

// ---------------------------------------------------------------- cities

private class City(val zone: String, val name: String, val country: String) {
    /** What is searched: without accents, so that "Sao Paulo" and "Zurich" are found. */
    val plain = plain("$name $country")
}

private fun plain(s: String) = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase()

/** Offered first, before anything is typed. */
private val often = listOf("America/New_York", "America/Los_Angeles", "Europe/London", "Europe/Paris", "Europe/Berlin", "Asia/Dubai", "Asia/Kolkata", "Asia/Singapore", "Asia/Shanghai", "Asia/Tokyo", "Australia/Sydney", "America/Sao_Paulo")

private fun cities(): List<City> {
    val names = android.icu.text.TimeZoneNames.getInstance(java.util.Locale.getDefault())
    return TimeZone.getAvailableIDs(TimeZone.SystemTimeZoneType.CANONICAL_LOCATION, null, null).mapNotNull { id ->
        val region = try { TimeZone.getRegion(id) } catch (_: Throwable) { "" }
        val name = names.getExemplarLocationName(id) ?: return@mapNotNull null
        City(id, name, if (region.length == 2) java.util.Locale("", region).displayCountry else "")
    }.sortedWith(compareBy(java.text.Collator.getInstance()) { it.name })
}

@Composable
fun ColumnScope.CitiesSheet() {
    val stage = LocalStage.current
    val s by SettingsStore.state.collectAsState()
    val all by produceState(emptyList<City>()) { value = withContext(Dispatchers.Default) { cities() } }
    var ask by remember { mutableStateOf("") }
    val at = now(60_000L); val h24 = SettingsStore.is24h()
    Title(stringResource(R.string.world_clock)) { Button(stringResource(R.string.done), { stage.close() }, icon = Icon.CHECK, on = true, cue = null) }
    Field(ask, { ask = it }, stringResource(R.string.cities_search), Modifier.padding(horizontal = 20.dp), Icon.SEARCH)
    val q = plain(ask.trim())
    // The chosen ones and those many people look for, then all the others; or whatever matches. What is touched now stays
    // where it is and gets its tick; it moves to the top the next time.
    val chosen = remember { s.cities }
    val near = remember(all, q) { if (q.isNotEmpty()) emptyList() else (chosen + (often - TimeZone.getDefault().id)).distinct().mapNotNull { z -> all.firstOrNull { it.zone == z } } }
    val found = remember(all, q, near) { if (q.isEmpty()) all - near.toSet() else all.filter { it.plain.contains(q) }.sortedBy { !it.plain.startsWith(q) } }
    if (q.isNotEmpty() && all.isNotEmpty() && found.isEmpty()) Words(stringResource(R.string.cities_nothing), Modifier.padding(horizontal = 24.dp, vertical = 20.dp), 14.sp, caps = false, plain = true, lines = 3) { it.dim.copy(alpha = 1f) }
    val list = rememberLazyListState()
    LaunchedEffect(q) { list.scrollToItem(0) }
    LazyColumn(Modifier.weight(1f).edges(12.dp, 24.dp), list, PaddingValues(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 40.dp)) {
        fun LazyListScope.places(some: List<City>) = items(some, key = { it.zone }) { c ->
            val on = c.zone in s.cities; val z = java.util.TimeZone.getTimeZone(c.zone)
            Item(c.name, listOf(c.country, Format.clockText(at, h24, z)).filter { it.isNotEmpty() }.joinToString("  ·  "), Modifier.animateItem(), onClick = {
                change { it.copy(cities = if (on) it.cities - c.zone else it.cities + c.zone) }; Fx.cue(if (on) Cue.TOGGLE_OFF else Cue.TOGGLE_ON, 0.8f)
            }) { val lit = flow(on, 0.5f, 400f); Glyph(if (on) Icon.CHECK else Icon.PLUS, size = 20.dp) { androidx.compose.ui.graphics.lerp(it.dim.copy(alpha = 0.8f), it.accent, lit.value.coerceIn(0f, 1f)) } }
        }
        places(near)
        if (near.isNotEmpty()) item("all") { Heading(stringResource(R.string.cities_all), Modifier.animateItem()) }
        places(found)
    }
}
