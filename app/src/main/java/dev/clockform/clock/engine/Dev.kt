package dev.clockform.clock.engine

import dev.clockform.clock.BuildConfig

/** Development switches (debug and staging builds; set by dev/DevReceiver). In a release they are never touched. */
internal object Dev {
    val on: Boolean = BuildConfig.DEV
    /** Added to the wall clock the scenes show. */
    @Volatile var clockOffsetMs = 0L
    /** > 0: the scenes show this moment, standing still. */
    @Volatile var frozenWallMs = 0L
    /** What the scenes take for now. */
    fun wall(): Long = if (frozenWallMs > 0L) frozenWallMs else System.currentTimeMillis() + clockOffsetMs
    /** Goes up to make every scene reload its shaders. */
    @Volatile var reload = 0
    /** Fixed scene scale, 0 = adaptive. */
    @Volatile var scale = 0f
    /** Log GPU time per pass every few seconds. */
    @Volatile var stats = false
    /** Tilt for screenshots; NaN = the sensor. */
    @Volatile var tiltX = Float.NaN
    @Volatile var tiltY = Float.NaN
}
