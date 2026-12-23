package dev.clockform.clock.audio

import dev.clockform.clock.core.AlarmTone
import dev.clockform.clock.core.Cue
import dev.clockform.clock.core.StyleId
import java.io.DataOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import java.util.concurrent.Future
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sqrt
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Renders every sound of every world. With CF_AUDIO_DIR set, also writes them there as WAV files with a table of
 * levels and rendering times (scripts/listen.py draws their spectrograms).
 */
class AudioTest {
    private val sr = 48000f
    /** With CF_SEEDS=16 every soundscape is played sixteen times, each time with other chances; levels go to clockform-levels.txt in the temporary folder. */
    private val seeds = System.getenv("CF_SEEDS")?.toIntOrNull() ?: 1
    private val dir = System.getenv("CF_AUDIO_DIR")?.let { File(it).apply { mkdirs() } }
    private val table = StringBuffer()

    private fun each(n: Int, f: (Int) -> Unit) {
        val pool = Executors.newFixedThreadPool(4)
        val jobs: List<Future<*>> = (0 until n).map { pool.submit { Seeds.fix(7919L * (it + 1)); f(it) } }
        try { jobs.forEach { it.get() } } finally { pool.shutdown() }
        dir?.let { File(it, "table.txt").appendText(table.toString()) }
        if (seeds > 1) File(System.getProperty("java.io.tmpdir"), "clockform-levels.txt").appendText(table.toString())
    }

    private fun wav(name: String, d: ShortArray) {
        val f = File(dir ?: return, "$name.wav")
        val b = ByteBuffer.allocate(44 + d.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + d.size * 2).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(2).putInt(sr.toInt()).putInt(sr.toInt() * 4).putShort(4).putShort(16).put("data".toByteArray()).putInt(d.size * 2)
        for (s in d) b.putShort(s)
        DataOutputStream(f.outputStream()).use { it.write(b.array()) }
    }

    private fun db(x: Double) = if (x <= 0) -120.0 else 20 * log10(x)

    @Test fun everyCueOfEveryWorldSounds() = each(StyleId.entries.size) { i ->
        val style = StyleId.entries[i]
        val voice = StyleVoice.of(style, sr)
        val rng = Rng(42L + i)
        val all = ArrayList<Short>()
        for (cue in CueLevels.order) for (v in 0 until CueLevels.variants(cue)) {
            val t0 = System.nanoTime()
            val s = voice.render(cue, v, rng)
            val ms = (System.nanoTime() - t0) / 1e6
            var peak = 0; var sum = 0.0
            for (x in s.data) { peak = max(peak, abs(x.toInt())); sum += x.toDouble() * x }
            val rms = sqrt(sum / s.data.size) / 32767
            assertTrue("$style $cue $v is silent", peak / 32767f > CueLevels.peak(cue) * 0.45f)
            assertTrue("$style $cue $v clips", peak / 32767f < CueLevels.peak(cue) * 1.02f)
            assertTrue("$style $cue $v is empty", s.frames > 200)
            if (v == 0) table.append("%-12s %-18s %6.2f s  rms %6.1f dB  %6.0f ms%n".format(style, cue, s.frames / sr, db(rms), ms))
            if (dir != null && v == 0) { for (x in s.data) all.add(x); repeat(9600) { all.add(0) } }
        }
        if (dir != null) wav("cues-${style.name.lowercase()}", all.toShortArray())
    }

    @Test fun everySoundscapeStaysInItsRange() = each(StyleId.entries.size * seeds) { i ->
        val style = StyleId.entries[i % StyleId.entries.size]
        val e = AmbientEngine(sr); e.setStyle(style); e.targetGain = 1f
        val n = 256; val l = FloatArray(n); val r = FloatArray(n)
        val seconds = if (dir != null) 40 else 14
        val blocks = (seconds * sr / n).toInt()
        val out = if (dir != null) ShortArray(blocks * n * 2) else null
        var peak = 0f; var sum = 0.0; var count = 0
        val t0 = System.nanoTime()
        for (b in 0 until blocks) {
            l.fill(0f); r.fill(0f)
            e.render(l, r, n, (b * n * 1000L / sr).toLong())
            for (k in 0 until n) {
                assertTrue("$style produced a broken number", l[k].isFinite() && r[k].isFinite())
                if (b * n > sr * 4) { peak = max(peak, max(abs(l[k]), abs(r[k]))); sum += l[k].toDouble() * l[k] + r[k].toDouble() * r[k]; count += 2 }
                out?.let { it[(b * n + k) * 2] = (l[k] * 32767 * 2).toInt().coerceIn(-32767, 32767).toShort(); it[(b * n + k) * 2 + 1] = (r[k] * 32767 * 2).toInt().coerceIn(-32767, 32767).toShort() }
            }
        }
        val load = (System.nanoTime() - t0) / 1e9 / seconds * 100
        val rms = db(sqrt(sum / count))
        table.append("%-12s soundscape  rms %6.1f dB  peak %5.2f  %4.1f %% of a core%n".format(style, rms, peak, load))
        if (out != null) wav("ambient-${style.name.lowercase()}", out)
        else if (seeds == 1) {
            assertTrue("$style is too quiet: $rms dB", rms > -52)
            assertTrue("$style is too loud: $rms dB, peak $peak", rms < -18 && peak < 0.95f)
        }
    }

    @Test fun everyAlarmToneGrowsAndStaysClean() = each(AlarmTone.entries.size) { i ->
        val tone = AlarmTone.entries[i]
        val ramp = 20
        val s = AlarmSynth(sr, tone, ramp)
        val n = 1024; val l = FloatArray(n); val r = FloatArray(n)
        val seconds = if (dir != null) 40 else 24
        val blocks = (seconds * sr / n).toInt()
        val out = if (dir != null) ShortArray(blocks * n * 2) else null
        var early = 0.0; var late = 0.0; var ne = 0; var nl = 0; var peak = 0f
        val t0 = System.nanoTime()
        for (b in 0 until blocks) {
            s.render(l, r, n)
            val at = b * n / sr
            for (k in 0 until n) {
                assertTrue("$tone produced a broken number", l[k].isFinite() && r[k].isFinite())
                val e = l[k].toDouble() * l[k] + r[k].toDouble() * r[k]
                if (at < 3f) { early += e; ne += 2 } else if (at > ramp) { late += e; nl += 2 }
                peak = max(peak, max(abs(l[k]), abs(r[k])))
                out?.let { it[(b * n + k) * 2] = (l[k] * 32767).toInt().coerceIn(-32767, 32767).toShort(); it[(b * n + k) * 2 + 1] = (r[k] * 32767).toInt().coerceIn(-32767, 32767).toShort() }
            }
        }
        val load = (System.nanoTime() - t0) / 1e9 / seconds * 100
        val a = db(sqrt(early / ne)); val z = db(sqrt(late / nl))
        table.append("%-12s alarm  starts %6.1f dB  full %6.1f dB  peak %5.2f  %4.1f %% of a core%n".format(tone, a, z, peak, load))
        if (out != null) wav("alarm-${tone.name.lowercase()}", out)
        assertTrue("$tone does not grow: $a to $z dB", z > a + 15)
        assertTrue("$tone is too quiet when full: $z dB", z > -26)
        assertTrue("$tone clips: $peak", peak <= 1f)
    }
}
