package dev.clockform.clock.ui

import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.text.format.DateFormat
import java.text.SimpleDateFormat
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

/** Times and lengths in words and figures, the way the phone's language writes them. */
object Format {
    /** "7:05" and "AM", or "7:05" and "". No time in the app has a zero in front. */
    fun clock(hour: Int, minute: Int, h24: Boolean): Pair<String, String> =
        if (h24) "%d:%02d".format(hour, minute) to "" else "%d:%02d".format(if (hour % 12 == 0) 12 else hour % 12, minute) to java.text.DateFormatSymbols.getInstance().amPmStrings[if (hour < 12) 0 else 1]

    fun clockAt(ms: Long, h24: Boolean, zone: TimeZone = TimeZone.getDefault()): Pair<String, String> { val c = Calendar.getInstance(zone).apply { timeInMillis = ms }; return clock(c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), h24) }
    fun clockText(ms: Long, h24: Boolean, zone: TimeZone = TimeZone.getDefault()): String = clockAt(ms, h24, zone).let { if (it.second.isEmpty()) it.first else "${it.first} ${it.second}" }

    /** "4:59", "1:02:03"; rounded up, as countdowns read. */
    fun countdown(ms: Long): String { val t = (ms.coerceAtLeast(0L) + 999L) / 1000L; val h = t / 3600; val m = t / 60 % 60; val s = t % 60; return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s) }

    /** "2:07.45", "1:02:07.45". */
    fun split(ms: Long): String { val t = ms.coerceAtLeast(0L); val h = t / 3_600_000; val m = t / 60_000 % 60; val s = t / 1000 % 60; val c = t / 10 % 100; return if (h > 0) "%d:%02d:%02d.%02d".format(h, m, s, c) else "%d:%02d.%02d".format(m, s, c) }

    fun delta(ms: Long): String { val a = abs(ms); return (if (ms < 0) "\u2212" else "+") + if (a < 60_000) "%d.%02d".format(a / 1000, a / 10 % 100) else "%d:%02d".format(a / 60_000, a / 1000 % 60) }

    /** "45 s", "5 min", "1 h 30 min". */
    fun length(ms: Long, l: Locale = Locale.getDefault()): String {
        val t = ms / 1000L; val parts = ArrayList<Measure>(3)
        if (t >= 3600) parts.add(Measure(t / 3600, MeasureUnit.HOUR))
        if (t / 60 % 60 > 0) parts.add(Measure(t / 60 % 60, MeasureUnit.MINUTE))
        if (t % 60 > 0 || parts.isEmpty()) parts.add(Measure(t % 60, MeasureUnit.SECOND))
        return MeasureFormat.getInstance(l, MeasureFormat.FormatWidth.SHORT).formatMeasures(*parts.toTypedArray())
    }

    /** "7h 20m". */
    fun span(ms: Long, l: Locale = Locale.getDefault()): String {
        val min = ((ms + 59_999L) / 60_000L).coerceAtLeast(1L); val parts = ArrayList<Measure>(3)
        if (min >= 1440) parts.add(Measure(min / 1440, MeasureUnit.DAY))
        if (min % 1440 / 60 > 0) parts.add(Measure(min % 1440 / 60, MeasureUnit.HOUR))
        if (min < 1440 && min % 60 > 0) parts.add(Measure(min % 60, MeasureUnit.MINUTE))
        return MeasureFormat.getInstance(l, MeasureFormat.FormatWidth.NARROW).formatMeasures(*parts.toTypedArray())
    }

    /** One letter per day, Monday first like the days of an alarm. */
    val letters: List<String> get() = DayOfWeek.entries.map { it.getDisplayName(TextStyle.NARROW_STANDALONE, Locale.getDefault()) }
    val names: List<String> get() = DayOfWeek.entries.map { it.getDisplayName(TextStyle.SHORT_STANDALONE, Locale.getDefault()) }

    fun weekday(ms: Long): String = SimpleDateFormat("EEE", Locale.getDefault()).format(Date(ms))
    fun date(ms: Long, zone: TimeZone = TimeZone.getDefault()): String { val l = Locale.getDefault(); return SimpleDateFormat(DateFormat.getBestDateTimePattern(l, "EEEMMMd"), l).apply { timeZone = zone }.format(Date(ms)) }

    /** Whole days between today and [ms], 0 = today. */
    fun daysAhead(ms: Long, now: Long = System.currentTimeMillis()): Int { val z = TimeZone.getDefault(); return (Math.floorDiv(ms + z.getOffset(ms), 86_400_000L) - Math.floorDiv(now + z.getOffset(now), 86_400_000L)).toInt() }
}
