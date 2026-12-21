package dev.clockform.clock.render

/** Live renderer statistics (written by the GL thread, read by anyone, e.g. a debug overlay). */
object RenderStats {
    /** Frames rendered per second (smoothed). */
    @Volatile var fps: Float = 0f
    /** CPU milliseconds spent issuing one frame (smoothed). */
    @Volatile var frameMs: Float = 0f
    /** Scene render-target size as a fraction of the screen (0.35..1). */
    @Volatile var renderScale: Float = 1f
}
