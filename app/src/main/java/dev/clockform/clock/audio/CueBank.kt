package dev.clockform.clock.audio

import android.util.Log
import dev.clockform.clock.core.Cue
import dev.clockform.clock.core.StyleId
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.ThreadLocalRandom
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicIntegerArray
import java.util.concurrent.atomic.AtomicReferenceArray

/**
 * Pre-rendered one-shots for the current world. [load] renders every cue (all variants) on a low-priority background
 * thread, most immediate cues first; until a cue is ready the previous world's version is used. The finished set is
 * kept on disk ([dir]), so the worlds used lately are ready at once. [pick] may be called from any thread.
 */
internal class CueBank(private val sr: Float, private val dir: File?) {
    private class CueSet(val style: StyleId) { val cues = AtomicReferenceArray<Array<CueSample>?>(Cue.entries.size) }

    @Volatile private var current: CueSet? = null
    @Volatile private var previous: CueSet? = null
    private val generation = AtomicInteger()
    private val counters = AtomicIntegerArray(Cue.entries.size)
    private val exec: ExecutorService = Executors.newSingleThreadExecutor { r -> Thread(r, "clockform-cues").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }

    /** [ready] is called (cue thread) as soon as [first] can be heard in the new world's voice. */
    fun load(style: StyleId, first: Cue = Cue.THEME_CHANGE, ready: () -> Unit = {}) {
        if (current?.style == style) { if (current?.cues?.get(first.ordinal) != null) ready(); return }
        val gen = generation.incrementAndGet()
        exec.execute {
            if (generation.get() != gen) return@execute
            val set = CueSet(style)
            val t0 = System.nanoTime()
            if (read(set)) { current = set; previous = null; ready(); return@execute }
            // The old set stays reachable cue by cue while the new one grows.
            current?.let { if (it.cues.get(Cue.TAP.ordinal) != null) previous = it }
            current = set
            val voice = StyleVoice.of(style, sr)
            val rng = Rng()
            for (cue in CueLevels.order) {
                if (generation.get() != gen) return@execute
                // A broken recipe must never take the app down; the cue simply stays silent.
                val arr = try { Array(CueLevels.variants(cue)) { v -> voice.render(cue, v, rng) } } catch (t: Throwable) { Log.e(TAG, "$style $cue", t); null }
                if (arr != null) set.cues.set(cue.ordinal, arr)
                if (cue == first) ready()
            }
            if (generation.get() == gen) previous = null
            Log.i(TAG, "$style rendered in ${(System.nanoTime() - t0) / 1_000_000} ms")
            write(set)
        }
    }

    /** Ticks alternate (tick/tock); other multi-variant cues pick randomly but never repeat the previous variant. */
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

    private fun file(style: StyleId) = dir?.let { File(it, "${style.name.lowercase()}-${sr.toInt()}-$VERSION.pcm") }

    private fun read(set: CueSet): Boolean = try {
        val f = file(set.style)
        if (f == null || !f.exists()) false else RandomAccessFile(f, "r").use { io ->
            val b = ByteBuffer.allocate(io.length().toInt()).order(ByteOrder.LITTLE_ENDIAN)
            io.readFully(b.array())
            if (b.int != MAGIC || b.int != Cue.entries.size) false else {
                for (c in Cue.entries) {
                    val arr = Array(b.int) { val frames = b.int; val d = ShortArray(frames * 2); b.asShortBuffer().get(d); b.position(b.position() + d.size * 2); CueSample(d, frames) }
                    if (arr.isNotEmpty()) set.cues.set(c.ordinal, arr)
                }
                f.setLastModified(System.currentTimeMillis())
                true
            }
        }
    } catch (t: Throwable) { Log.w(TAG, "stored cues unusable", t); false }

    private fun write(set: CueSet) {
        val f = file(set.style) ?: return
        try {
            f.parentFile?.mkdirs()
            // Older versions and the worlds not heard for longest go.
            f.parentFile?.listFiles()?.sortedByDescending { it.lastModified() }?.forEachIndexed { i, old -> if (i >= KEEP - 1 || !old.name.endsWith("-$VERSION.pcm")) old.delete() }
            val tmp = File(f.path + ".new")
            RandomAccessFile(tmp, "rw").use { io ->
                io.setLength(0)
                val head = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putInt(MAGIC).putInt(Cue.entries.size); io.write(head.array())
                for (c in Cue.entries) {
                    val arr = set.cues.get(c.ordinal)
                    io.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(arr?.size ?: 0).array())
                    for (s in arr ?: continue) { val b = ByteBuffer.allocate(4 + s.data.size * 2).order(ByteOrder.LITTLE_ENDIAN).putInt(s.frames); b.asShortBuffer().put(s.data); io.write(b.array()) }
                }
            }
            tmp.renameTo(f)
        } catch (t: Throwable) { Log.w(TAG, "cues not stored", t) }
    }

    private companion object {
        const val TAG = "ClockForm.Sound"
        const val MAGIC = 0x43554531
        /** Raise when any cue sounds different, so stored sets are made anew. */
        const val VERSION = 1
        const val KEEP = 3
    }
}
