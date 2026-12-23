package dev.clockform.clock.core

import android.text.format.DateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentLinkedQueue

/** Kinds of visual impulse; the ordinal reaches the shaders as uPulse2.x. */
enum class Pulse { TAP, LAP, START, STOP, RESET, TIMER_SET, TIMER_COMPLETE, MILESTONE, ALARM_SET, ALARM_DISMISS, STYLE, MODE }

sealed interface SceneEvent {
    /** action: 0 down, 1 move, 2 up. Surface pixels, origin top-left. */
    class Touch(val x: Float, val y: Float, val action: Int) : SceneEvent
    /** x, y in surface pixels (NaN = the numerals). strength 0..1+. */
    class Impulse(val kind: Pulse, val x: Float, val y: Float, val strength: Float) : SceneEvent
}

/** The rectangle the numerals may fill, in surface pixels, origin top-left. */
data class HeroBox(val left: Float, val top: Float, val right: Float, val bottom: Float)

/** Timers, stopwatch and the next alarm: one truth for every scene (activity, ring screen, screensaver, wallpaper). */
object TimeBus {
    @Volatile var timer: TimerSnapshot = TimerSnapshot()
    @Volatile var timers: List<TimerSnapshot> = emptyList()
    @Volatile var stopwatch: StopwatchSnapshot = StopwatchSnapshot()
    /** Epoch millis of the next enabled alarm, 0 = none. */
    @Volatile var nextAlarmAt: Long = 0L
    @Volatile var use24h: Boolean = false
}

/** How the phone's language writes a time of day, without a zero in front of the hour: "h:mm a", "H:mm", "H.mm". */
fun clockPattern(l: Locale, h24: Boolean): String = DateFormat.getBestDateTimePattern(l, if (h24) "Hm" else "hm").replace(Regex("([HhKk])\\1"), "$1")

/**
 * What one scene shows. The host (main thread) writes, the render thread reads every frame and does all smoothing
 * itself: nothing here needs to be animated by the writer.
 */
class SceneState(style: StyleId) {
    @Volatile var style: StyleId = style
    @Volatile var quality: Quality = Quality.HIGH
    /** 0 = adaptive (the display's rate while something happens, calmer at rest), -1 = always the display's rate, else a cap. */
    @Volatile var fpsCap: Int = 0
    @Volatile var motion: Float = 1f

    @Volatile var mode: Mode = Mode.CLOCK
    /** Mode position while the user drags between modes (1.4 = 40 % from ALARM to TIMER); NaN = settled on [mode]. */
    @Volatile var modeDrag: Float = Float.NaN
    /** Null until the host has laid out: the engine then uses a default box. */
    @Volatile var box: HeroBox? = null
    /** Bottom-right shows seconds small beside the clock. */
    @Volatile var showSeconds: Boolean = true
    /** Labels under and beside the numerals (off when the host draws its own). */
    @Volatile var showLabels: Boolean = true
    /** The clock of another place; null = here. */
    @Volatile var zone: TimeZone? = null
    /** Replaces the date line, e.g. a city's name. */
    @Volatile var caption: String? = null

    /** The duration under the finger while a timer is being dialled, -1 = not dialling. */
    @Volatile var dialMs: Long = -1L
    /** Epoch millis at which the alarm being edited would ring: shown in place of the next one. 0 = not editing. */
    @Volatile var editAt: Long = 0L
    /** 0 = not ringing, else the wake-up's strength 0..1. */
    @Volatile var ringing: Float = 0f
    /** Minute of the day shown while ringing, -1 = the current time. */
    @Volatile var ringingMinute: Int = -1
    /** 0..1: silent morning light before an alarm. */
    @Volatile var dawn: Float = 0f
    /** 0..1: a panel is open, the world recedes. */
    @Volatile var veil: Float = 0f
    /** Hardly anything of the scene can be seen (a sheet covers it): it may take its time and leave the GPU to the interface. */
    @Volatile var hidden = false
    /** 0..1: bedside; dim, warm, still. */
    @Volatile var night: Float = 0f

    /** Written by the engine: the settled centre of the numerals, surface pixels, origin top-left. */
    @Volatile var heroX: Float = Float.NaN
    @Volatile var heroY: Float = Float.NaN
    /** The world likely to be shown next: built in the background while this one is on screen. */
    @Volatile var next: StyleId? = null
    /** Written by the engine: the style now on screen (after loading), null before the first. */
    @Volatile var shown: StyleId? = null

    internal val events = ConcurrentLinkedQueue<SceneEvent>()

    fun touch(x: Float, y: Float, action: Int) { events.add(SceneEvent.Touch(x, y, action)) }
    fun pulse(kind: Pulse, x: Float = Float.NaN, y: Float = Float.NaN, strength: Float = 1f) { events.add(SceneEvent.Impulse(kind, x, y, strength)) }
}
