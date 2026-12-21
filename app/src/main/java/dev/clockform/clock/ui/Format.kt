package dev.clockform.clock.ui

import java.time.DayOfWeek
import java.util.Locale

/** Text formatting for the overlay (the GL engine formats the hero numerals itself). */
object Format {
    /** "07:05" or "7:05" with the AM/PM marker returned separately ("" in 24-hour). */
    fun clock(hour: Int, minute: Int, is24h: Boolean): Pair<String, String> =
        if (is24h) "%02d:%02d".format(hour, minute) to ""
        else {
            val h = if (hour % 12 == 0) 12 else hour % 12
            "%d:%02d".format(h, minute) to if (hour < 12) "AM" else "PM"
        }

    /** Stopwatch: "mm:ss.cc", or "h:mm:ss.cc" past the hour. */
    fun stopwatch(ms: Long): String {
        val t = ms.coerceAtLeast(0L)
        val cs = (t / 10) % 100
        val s = (t / 1000) % 60
        val m = (t / 60_000) % 60
        val h = t / 3_600_000
        return if (h > 0) "%d:%02d:%02d.%02d".format(h, m, s, cs) else "%02d:%02d.%02d".format(m, s, cs)
    }

    /** Countdown text, rounded up to the second: "4:59", "1:02:03". */
    fun countdown(ms: Long): String {
        val t = ((ms.coerceAtLeast(0L) + 999L) / 1000L)
        val h = t / 3600
        val m = (t % 3600) / 60
        val s = t % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }

    /** Signed lap delta: "+0.42", "−1.07", "+1:02.3". */
    fun delta(ms: Long): String {
        val sign = if (ms < 0) "\u2212" else "+"
        val a = kotlin.math.abs(ms)
        return if (a < 60_000) "%s%d.%02d".format(sign, a / 1000, (a / 10) % 100)
        else "%s%d:%02d.%d".format(sign, a / 60_000, (a / 1000) % 60, (a / 100) % 10)
    }

    /** Short duration words for presets and captions: "45 s", "5 min", "1 h 30". */
    fun duration(ms: Long): String {
        val s = (ms / 1000).toInt()
        return when {
            s < 60 -> "$s s"
            s < 3600 -> if (s % 60 == 0) "${s / 60} min" else "%d:%02d".format(s / 60, s % 60)
            else -> {
                val h = s / 3600
                val m = (s % 3600) / 60
                if (m == 0) "$h h" else "$h h %02d".format(m)
            }
        }
    }

    /** "in 7 h 12 min", "in 45 min", "in under a minute". */
    fun until(ms: Long): String {
        val min = ((ms + 59_999) / 60_000).toInt()
        return when {
            ms < 60_000 -> "in under a minute"
            min < 60 -> "in $min min"
            min < 24 * 60 -> if (min % 60 == 0) "in ${min / 60} h" else "in ${min / 60} h ${min % 60} min"
            else -> {
                val d = min / (24 * 60)
                val h = (min % (24 * 60)) / 60
                if (h == 0) "in $d d" else "in $d d $h h"
            }
        }
    }

    /** Narrow day letters, Monday first (matching the Alarm.days bitmask). */
    val dayLetters: List<String> by lazy {
        DayOfWeek.entries.map { it.getDisplayName(java.time.format.TextStyle.NARROW, Locale.getDefault()) }
    }
    val dayNames: List<String> by lazy {
        DayOfWeek.entries.map { it.getDisplayName(java.time.format.TextStyle.SHORT, Locale.getDefault()) }
    }

    /** "Once", "Every day", "Weekdays", "Weekends", or "Mon Wed Fri". */
    fun days(mask: Int): String = when (mask and 0x7F) {
        0 -> "Once"
        0x7F -> "Every day"
        0x1F -> "Weekdays"
        0x60 -> "Weekends"
        else -> (0 until 7).filter { mask and (1 shl it) != 0 }.joinToString(" ") { dayNames[it] }
    }
}
