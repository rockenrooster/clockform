package dev.clockform.clock.audio

import dev.clockform.clock.core.Cue
import dev.clockform.clock.core.StyleId

/**
 * A world's timbre family: renders every [Cue] as a one-shot (several variants for repeated cues so repeats never
 * sound identical). Rendering is offline, on the cue bank's background thread; each instance is single-threaded.
 */
internal abstract class StyleVoice(protected val sr: Float) {
    protected val rv = Reverb(sr, 2.6f)
    protected val echoFx = Echo(sr, 1.2f)

    abstract fun render(cue: Cue, variant: Int, rng: Rng): CueSample

    protected fun make(seconds: Float, block: Bus.() -> Unit): Bus = Bus(sr, seconds).apply(block)

    protected fun Bus.done(cue: Cue): CueSample = toSample(CueLevels.peak(cue))

    companion object {
        fun of(style: StyleId, sr: Float): StyleVoice = when (style) {
            StyleId.ORRERY -> OrreryVoice(sr)
            StyleId.NEBULA -> NebulaVoice(sr)
            StyleId.ABYSS -> AbyssVoice(sr)
            StyleId.NEON_RAIN -> NeonRainVoice(sr)
            StyleId.PRISM -> PrismVoice(sr)
            StyleId.FORGE -> ForgeVoice(sr)
            StyleId.DEPARTURES -> DeparturesVoice(sr)
            StyleId.CATHODE -> CathodeVoice(sr)
            StyleId.SUMI -> SumiVoice(sr)
            StyleId.BOREALIS -> BorealisVoice(sr)
            StyleId.PAPERCUT -> PapercutVoice(sr)
            StyleId.HANAMI -> HanamiVoice(sr)
            StyleId.QUICKSILVER -> QuicksilverVoice(sr)
            StyleId.KINETIC -> KineticVoice(sr)
            StyleId.BAUHAUS -> BauhausVoice(sr)
            StyleId.ROSACE -> RosaceVoice(sr)
        }
    }
}

/** Per-cue loudness, variant counts, repeat behaviour and the shared accent timings haptics align to. */
internal object CueLevels {
    /** Seconds from cue start to the "landing" accent of MODE_SWIPE (all worlds). */
    const val SWIPE_LAND = 0.19f
    /** Seconds between the two clicks of TOGGLE_ON / TOGGLE_OFF (all worlds). */
    const val TOGGLE_GAP = 0.045f

    fun peak(c: Cue): Float = when (c) {
        Cue.DETENT -> 0.34f
        Cue.DETENT_MAJOR -> 0.46f
        Cue.TAP -> 0.38f
        Cue.CLOCK_TICK -> 0.24f
        Cue.TIMER_FINAL_TICK -> 0.5f
        Cue.MODE_SWIPE, Cue.PANEL_OPEN, Cue.PANEL_CLOSE -> 0.36f
        Cue.TOGGLE_ON, Cue.TOGGLE_OFF -> 0.4f
        Cue.START, Cue.PAUSE, Cue.RESUME, Cue.RESET, Cue.LAP -> 0.5f
        Cue.MINUTE_CHIME -> 0.5f
        Cue.HOUR_CHIME -> 0.62f
        Cue.TIMER_SET -> 0.48f
        Cue.TIMER_COMPLETE -> 0.8f
        Cue.ALARM_SET -> 0.55f
        Cue.ALARM_DELETE -> 0.48f
        Cue.ALARM_DISMISS -> 0.72f
        Cue.ALARM_SNOOZE -> 0.55f
        Cue.THEME_CHANGE -> 0.62f
    }

    fun variants(c: Cue): Int = when (c) {
        Cue.DETENT -> 8
        Cue.DETENT_MAJOR, Cue.TAP -> 4
        Cue.CLOCK_TICK, Cue.TIMER_FINAL_TICK -> 2
        else -> 1
    }

    /** Random playback-rate deviation (fraction) applied per play, on top of the rendered variants. */
    fun rateJitter(c: Cue): Float = when (c) {
        Cue.DETENT -> 0.012f
        Cue.DETENT_MAJOR -> 0.005f
        Cue.TAP -> 0.01f
        Cue.CLOCK_TICK -> 0.002f
        else -> 0f
    }

    /** Random level deviation (fraction) per play. */
    fun levelJitter(c: Cue): Float = when (c) {
        Cue.DETENT, Cue.TAP -> 0.08f
        Cue.DETENT_MAJOR, Cue.CLOCK_TICK -> 0.04f
        else -> 0f
    }

    /** Max simultaneous voices of the same cue before the oldest is faded out. */
    fun maxSame(c: Cue): Int = when (c) {
        Cue.DETENT, Cue.DETENT_MAJOR, Cue.TAP -> 4
        Cue.CLOCK_TICK, Cue.TIMER_FINAL_TICK -> 2
        else -> 2
    }

    /** Render order: the most immediate interaction sounds first, long chimes last. */
    val order: List<Cue> = listOf(
        Cue.TAP, Cue.THEME_CHANGE, Cue.DETENT, Cue.DETENT_MAJOR, Cue.MODE_SWIPE, Cue.PANEL_OPEN, Cue.PANEL_CLOSE,
        Cue.TOGGLE_ON, Cue.TOGGLE_OFF, Cue.START, Cue.PAUSE, Cue.RESUME, Cue.RESET, Cue.LAP, Cue.CLOCK_TICK,
        Cue.TIMER_SET, Cue.TIMER_FINAL_TICK, Cue.ALARM_SET, Cue.ALARM_DELETE, Cue.ALARM_SNOOZE, Cue.ALARM_DISMISS,
        Cue.MINUTE_CHIME, Cue.TIMER_COMPLETE, Cue.HOUR_CHIME,
    )
}
