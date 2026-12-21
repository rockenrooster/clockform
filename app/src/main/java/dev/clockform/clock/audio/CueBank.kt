package dev.clockform.clock.audio

import dev.clockform.clock.core.Cue
import dev.clockform.clock.core.ThemeId
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.ThreadLocalRandom
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicIntegerArray
import java.util.concurrent.atomic.AtomicReferenceArray

/**
 * Pre-rendered one-shots for the current theme. [load] renders every cue (all variants) on a low-priority
 * background thread, most immediate cues first; until a cue is ready the previous theme's version is used.
 * Thread-safe: [pick] may be called from any thread.
 */
internal class CueBank(private val sr: Float) {
    private class CueSet(val theme: ThemeId) {
        val cues = AtomicReferenceArray<Array<CueSample>?>(Cue.entries.size)
    }

    @Volatile private var current: CueSet? = null
    @Volatile private var previous: CueSet? = null
    private val generation = AtomicInteger()
    private val counters = AtomicIntegerArray(Cue.entries.size)
    private val exec: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "clockform-cues").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }
    }

    val theme: ThemeId? get() = current?.theme

    fun load(theme: ThemeId) {
        if (current?.theme == theme) return
        val gen = generation.incrementAndGet()
        val set = CueSet(theme)
        previous = current
        current = set
        exec.execute {
            if (generation.get() != gen) return@execute
            val voice = ThemeVoice.of(theme, sr)
            val rng = Rng()
            for (cue in CueLevels.order) {
                if (generation.get() != gen) return@execute
                val count = CueLevels.variants(cue)
                val arr = try {
                    Array(count) { v -> voice.render(cue, v, rng) }
                } catch (t: Throwable) {
                    null // a broken recipe must never take the app down; the cue simply stays silent
                }
                if (arr != null) set.cues.set(cue.ordinal, arr)
            }
            if (generation.get() == gen) previous = null
        }
    }

    /**
     * Chooses the variant to play. Ticks alternate (tick/tock); other multi-variant cues pick randomly but never
     * repeat the previous variant.
     */
    fun pick(cue: Cue): CueSample? {
        val arr = current?.cues?.get(cue.ordinal) ?: previous?.cues?.get(cue.ordinal) ?: return null
        if (arr.size == 1) return arr[0]
        val c = counters.get(cue.ordinal)
        val next = when (cue) {
            Cue.CLOCK_TICK, Cue.TIMER_FINAL_TICK -> (c + 1) % arr.size
            else -> (c + 1 + ThreadLocalRandom.current().nextInt(arr.size - 1)) % arr.size
        }
        counters.set(cue.ordinal, next)
        return arr[next]
    }
}
