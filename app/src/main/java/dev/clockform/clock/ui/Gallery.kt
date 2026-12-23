package dev.clockform.clock.ui

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.clockform.clock.R
import dev.clockform.clock.core.AutoStyle
import dev.clockform.clock.core.Cue
import dev.clockform.clock.core.SettingsStore
import dev.clockform.clock.core.StyleId
import dev.clockform.clock.styles.Styles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Pictures of the worlds, taken from the worlds themselves (scripts/preview). */
object Thumbs {
    private val kept = HashMap<StyleId, ImageBitmap>()
    fun cached(id: StyleId): ImageBitmap? = synchronized(kept) { kept[id] }
    suspend fun load(context: Context, id: StyleId): ImageBitmap? = cached(id) ?: withContext(Dispatchers.IO) {
        try { context.assets.open("thumbs/${id.name.lowercase()}.webp").use { BitmapFactory.decodeStream(it) }?.asImageBitmap()?.also { synchronized(kept) { kept[id] = it } } } catch (_: Throwable) { null }
    }
}

/** All sixteen. The chosen one appears behind the sheet at once. */
@Composable
fun ColumnScope.Gallery() {
    val stage = LocalStage.current; val room = LocalRoom.current
    val s by SettingsStore.state.collectAsState()
    Title(stringResource(R.string.worlds)) {}
    Pick(
        listOf(stringResource(R.string.auto_off), stringResource(R.string.auto_daily), stringResource(R.string.auto_day_night)), s.auto.ordinal,
        { SettingsStore.update { x -> x.copy(auto = AutoStyle.entries[it]) } }, Modifier.padding(horizontal = 20.dp),
    )
    Words(
        stringResource(when (s.auto) { AutoStyle.OFF -> R.string.auto_off_hint; AutoStyle.DAILY -> if (s.favourites.size >= 2) R.string.auto_daily_fav_hint else R.string.auto_daily_hint; AutoStyle.DAY_NIGHT -> R.string.auto_day_night_hint }),
        Modifier.padding(horizontal = 24.dp).padding(top = 8.dp), 13.sp, caps = false, plain = true, lines = 2,
    ) { it.dim.copy(alpha = 1f) }
    val now = Worlds.now(s)
    val grid = rememberLazyGridState(); val opened = androidx.compose.runtime.remember { android.os.SystemClock.uptimeMillis() }
    LaunchedEffect(Unit) { val i = Styles.all.indexOfFirst { it.id == now }; if (i >= 6) grid.scrollToItem((i / 3 - 1) * 3) }
    val told = stringResource(R.string.favourite_added); val untold = stringResource(R.string.favourite_removed)
    LazyVerticalGrid(GridCells.Fixed(3), Modifier.weight(1f).edges(12.dp, 24.dp), grid, PaddingValues(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 30.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        itemsIndexed(Styles.all, key = { _, x -> x.id }) { i, x ->
            Box(Modifier.arrive(i, since = opened)) {
                WorldCard(
                    x.id, x.id == now, Dp.Unspecified, favourite = x.id in s.favourites,
                    badge = if (s.auto != AutoStyle.DAY_NIGHT) null else if (x.id == s.dayStyle) Icon.SUN else if (x.id == s.nightStyle) Icon.MOON else null,
                    onHeart = { val on = x.id !in s.favourites; Worlds.favourite(x.id); Fx.cue(if (on) Cue.TOGGLE_ON else Cue.TOGGLE_OFF); stage.tell(if (on) told else untold) },
                ) { stage.show(x.id) }
            }
        }
    }
}

/** One world as a card; null = "the current one". */
@Composable
fun WorldCard(id: StyleId?, chosen: Boolean, width: Dp, favourite: Boolean = false, badge: Icon? = null, onHeart: (() -> Unit)? = null, onClick: () -> Unit) {
    val ui = LocalUi.current; val context = LocalContext.current
    val x = id?.let { Styles.of(it) }
    val pic by produceState(id?.let { Thumbs.cached(it) }, id) { if (value == null && id != null) value = Thumbs.load(context, id) }
    val lit = flow(chosen, 0.55f, 380f)
    val name = x?.title ?: stringResource(R.string.world_same)
    Column(if (width == Dp.Unspecified) Modifier.fillMaxWidth() else Modifier.width(width), horizontalAlignment = Alignment.CenterHorizontally) {
        Press(onClick, Modifier.fillMaxWidth().aspectRatio(0.78f).semantics { selected = chosen }, if (x != null) "$name. ${x.line}" else name, Role.RadioButton, cue = Cue.TAP, onLong = onHeart) { press ->
            Box(Modifier.matchParentSize().drawBehind {
                val r = if (ui.material.angular) 3.dp.toPx() else 16.dp.toPx(); val a = lit.value.coerceIn(0f, 1f)
                haze(if (chosen) ui.accent.copy(alpha = 0.55f * a) else black(0.30f), (7f + 6f * a) * density, r, dy = 3.dp.toPx() * (1f - a))
                val clip = Path().apply { addRoundRect(RoundRect(0f, 0f, size.width, size.height, CornerRadius(r, r))) }
                val b = pic
                clipPath(clip) {
                    if (b != null) {
                        // The picture leans in a little when it is touched or chosen.
                        val k = 1f + 0.05f * press.value + 0.05f * lit.value; val s = maxOf(size.width / b.width, size.height / b.height) * k
                        val w = (b.width * s).toInt(); val h = (b.height * s).toInt()
                        drawImage(b, dstOffset = IntOffset(((size.width - w) / 2f).toInt(), ((size.height - h) / 2f).toInt()), dstSize = IntSize(w, h), filterQuality = androidx.compose.ui.graphics.FilterQuality.Medium)
                    } else if (x != null) { val c = x.colors; drawRect(Brush.verticalGradient(listOf(Color(c.base).lighter(0.08f), Color(c.base)))); drawCircle(Color(c.accent).copy(alpha = 0.5f), size.width * 0.22f, center) }
                    else { drawRect(ui.panel.copy(alpha = 1f)); drawRect(Brush.linearGradient(listOf(ui.accent.copy(alpha = 0.55f), ui.accent.copy(alpha = 0.05f)))) }
                    drawRect(white(0.18f * press.value.coerceIn(0f, 1f)))
                }
                val w = (1f + 2.4f * a) * density
                drawRoundRect(androidx.compose.ui.graphics.lerp(ui.edge.copy(alpha = 0.55f), ui.accent, a), Offset(w / 2, w / 2), Size(size.width - w, size.height - w), CornerRadius(r - w / 2), style = Stroke(w))
            })
            if (x == null) Glyph(Icon.GRID, size = 26.dp)
            if (badge != null) Box(Modifier.align(Alignment.TopStart).padding(8.dp)) { Badge(badge) }
            if (favourite) Box(Modifier.align(Alignment.TopEnd).padding(8.dp)) { Badge(Icon.HEART, 1f) }
        }
        Words(name, Modifier.fillMaxWidth().padding(top = 6.dp).clearAndSetSemantics { }, 11.sp, tracking = 0.3f, align = TextAlign.Center, fit = true) { if (chosen) (if (it.light > 0.5f) it.accent else it.accent.lighter(0.2f)) else it.ink }
    }
}

@Composable
private fun Badge(i: Icon, t: Float = 0f) { Box(Modifier.drawBehind { drawCircle(black(0.55f), size.minDimension / 2f) }.padding(4.dp)) { Glyph(i, size = 14.dp, t = { t }) { Color.White } } }
