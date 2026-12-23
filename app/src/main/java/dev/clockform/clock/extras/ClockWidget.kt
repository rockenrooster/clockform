package dev.clockform.clock.extras

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import android.widget.RemoteViews
import dev.clockform.clock.R
import dev.clockform.clock.alarm.AlarmRepository
import dev.clockform.clock.alarm.AlarmScheduler
import dev.clockform.clock.core.Mode
import dev.clockform.clock.core.SettingsStore
import dev.clockform.clock.styles.Style
import dev.clockform.clock.styles.Styles
import dev.clockform.clock.ui.Format
import dev.clockform.clock.ui.Worlds

/** Time, date and the next alarm in the colours of the current world. The system keeps the time itself running. */
class ClockWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) { for (id in ids) manager.updateAppWidget(id, views(context)) }

    companion object {
        /** Alarms or the world have changed. */
        fun refresh(context: Context) {
            try {
                val m = AppWidgetManager.getInstance(context) ?: return
                val ids = m.getAppWidgetIds(ComponentName(context, ClockWidget::class.java))
                if (ids.isNotEmpty()) m.updateAppWidget(ids, views(context))
            } catch (_: Throwable) { } // no widgets before the first unlock
        }

        private fun views(context: Context): RemoteViews {
            val s = Styles.of(Worlds.now(SettingsStore.value)); val c = s.colors
            val next = AlarmRepository.nextAlarmAt.value
            return RemoteViews(context.packageName, R.layout.widget_clock).apply {
                setImageViewBitmap(R.id.widget_back, ground(s))
                val date = android.text.format.DateFormat.getBestDateTimePattern(java.util.Locale.getDefault(), "EEEEMMMMd")
                setCharSequence(R.id.widget_date, "setFormat12Hour", date); setCharSequence(R.id.widget_date, "setFormat24Hour", date)
                setTextColor(R.id.widget_time, c.ink.toInt()); setTextColor(R.id.widget_date, c.ink.toInt()); setTextColor(R.id.widget_alarm, if (s.light) c.accent.toInt() else c.ink.toInt())
                val soon = next > 0L && next - System.currentTimeMillis() < 7 * 86_400_000L
                setViewVisibility(R.id.widget_alarm_row, if (soon) View.VISIBLE else View.GONE)
                setInt(R.id.widget_bell, "setColorFilter", c.accent.toInt())
                if (soon) setTextViewText(R.id.widget_alarm, (if (Format.daysAhead(next) > 1) Format.weekday(next) + " " else "") + Format.clockText(next, SettingsStore.is24h()))
                setOnClickPendingIntent(R.id.widget_root, AlarmScheduler.showIntent(context, Mode.CLOCK))
                setOnClickPendingIntent(R.id.widget_alarm_row, AlarmScheduler.showIntent(context, Mode.ALARM))
            }
        }

        private fun ground(s: Style): Bitmap {
            val w = 480; val h = 240; val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(b); val p = Paint(Paint.ANTI_ALIAS_FLAG)
            val base = s.colors.base.toInt(); val accent = s.colors.accent.toInt(); val r = RectF(1f, 1f, w - 1f, h - 1f)
            p.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), base, (s.colors.panel or 0xFF000000L).toInt(), Shader.TileMode.CLAMP); c.drawRoundRect(r, 44f, 44f, p)
            p.shader = RadialGradient(w * 0.82f, h * 0.05f, w * 0.75f, (accent and 0xFFFFFF) or (0x66 shl 24), accent and 0xFFFFFF, Shader.TileMode.CLAMP); c.drawRoundRect(r, 44f, 44f, p)
            p.shader = null; p.style = Paint.Style.STROKE; p.strokeWidth = 2f; p.color = s.colors.edge.toInt(); c.drawRoundRect(r, 44f, 44f, p)
            return b
        }
    }
}
