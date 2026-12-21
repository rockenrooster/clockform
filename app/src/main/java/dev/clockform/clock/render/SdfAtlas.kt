package dev.clockform.clock.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.opengl.GLES30
import android.text.format.DateFormat
import android.util.Log
import dev.clockform.clock.core.FontSpec
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.DateFormatSymbols
import java.text.SimpleDateFormat
import java.util.Arrays
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TreeSet
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Uniform glyph cells of one size class. All values in atlas pixels. */
internal class AtlasTier(
    val em: Float,
    /** Atlas pixels covered by the SDF ramp from 0.5 to 0. */
    val spread: Float,
    val cellW: Int,
    val cellH: Int,
    /** Pen origin inside every cell. */
    val penX: Float,
    val baseline: Float,
    val capHeight: Float,
    /** FontSpec.tracking in atlas pixels. */
    val tracking: Float,
)

/** A built SDF atlas (CPU side): R8 pixels plus glyph metrics. Immutable once built. */
internal class AtlasData(
    val width: Int,
    val height: Int,
    val pixels: ByteBuffer,
    val big: AtlasTier,
    val small: AtlasTier,
    val glyphX: IntArray,
    val glyphY: IntArray,
    val glyphAdv: FloatArray,
    private val glyphBig: BooleanArray,
    private val bigAscii: IntArray,
    private val smallAscii: IntArray,
    private val extraChars: CharArray,
    private val extraIdx: IntArray,
) {
    /** Glyph index for [c] (big hero tier when [preferBig] and available), -1 if missing. Allocation-free. */
    fun glyph(c: Char, preferBig: Boolean): Int {
        val code = c.code
        if (code < 128) {
            if (preferBig) {
                val g = bigAscii[code]
                if (g >= 0) return g
            }
            return smallAscii[code]
        }
        val i = Arrays.binarySearch(extraChars, c)
        return if (i >= 0) extraIdx[i] else -1
    }

    fun tier(glyph: Int): AtlasTier = if (glyphBig[glyph]) big else small
}

/** Locale-aware date line and AM/PM markers (allocates; call rarely). */
internal object DateText {
    fun format(millis: Long, locale: Locale): String = try {
        val pattern = DateFormat.getBestDateTimePattern(locale, "EEEEdMMMM")
        SimpleDateFormat(pattern, locale).format(Date(millis)).uppercase(locale)
    } catch (t: Throwable) {
        ""
    }

    fun amPm(locale: Locale): Array<String> = try {
        val s = DateFormatSymbols.getInstance(locale).amPmStrings
        arrayOf(s[0].uppercase(locale), s[1].uppercase(locale))
    } catch (t: Throwable) {
        arrayOf("AM", "PM")
    }

    /** Every string the date line and markers can produce in [locale], so the atlas holds their characters. */
    fun samples(locale: Locale): List<String> {
        val out = ArrayList<String>(24)
        val cal = Calendar.getInstance(locale)
        for (m in 0 until 12) {
            cal.set(2026, m, 1 + m, 12, 0, 0)
            out.add(format(cal.timeInMillis, locale))
        }
        for (d in 0 until 7) {
            cal.set(2026, Calendar.JANUARY, 5 + d, 12, 0, 0)
            out.add(format(cal.timeInMillis, locale))
        }
        out.addAll(amPm(locale))
        return out
    }
}

/** Builds SDF atlases from a FontSpec with android.graphics, on the engine worker thread. */
internal object SdfAtlasBuilder {
    const val BIG_CHARS = "0123456789:.-"
    private const val WIDTH = 2048
    private const val BIG_EM = 192f
    private const val BIG_EM_THIN = 256f
    private const val BIG_SPREAD = 20f
    private const val SMALL_EM = 72f
    private const val SMALL_SPREAD = 12f
    private const val INF = 1e20

    fun typeface(font: FontSpec): Typeface {
        val base = Typeface.create(font.family, if (font.italic) Typeface.ITALIC else Typeface.NORMAL)
        return Typeface.create(base, font.weight.coerceIn(1, 1000), font.italic)
    }

    private fun paint(tf: Typeface, em: Float, font: FontSpec): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = tf
        textSize = em
        color = Color.WHITE
        hinting = Paint.HINTING_OFF
        if (font.tabular) fontFeatureSettings = "tnum"
    }

    private class Layout(val chars: CharArray, val tier: AtlasTier, val cols: Int, val rows: Int, val adv: FloatArray)

    private fun measure(paint: Paint, chars: CharArray, em: Float, spread: Float, capChars: String, tracking: Float): Layout {
        val r = Rect()
        val one = CharArray(1)
        var minL = 0f
        var maxR = 0f
        var minT = 0f
        var maxB = 0f
        val adv = FloatArray(chars.size)
        for (i in chars.indices) {
            one[0] = chars[i]
            paint.getTextBounds(one, 0, 1, r)
            adv[i] = paint.measureText(one, 0, 1)
            if (!r.isEmpty) {
                minL = min(minL, r.left.toFloat())
                maxR = max(maxR, r.right.toFloat())
                minT = min(minT, r.top.toFloat())
                maxB = max(maxB, r.bottom.toFloat())
            }
            maxR = max(maxR, adv[i])
        }
        var cap = 0f
        for (c in capChars) {
            one[0] = c
            paint.getTextBounds(one, 0, 1, r)
            cap = max(cap, -r.top.toFloat())
        }
        if (cap <= 0f) cap = em * 0.7f
        val pad = ceil(spread).toInt() + 2
        val cellW = ceil(maxR - minL).toInt() + 2 * pad
        val cellH = ceil(maxB - minT).toInt() + 2 * pad
        val tier = AtlasTier(em, spread, cellW, cellH, pad - minL, pad - minT, cap, tracking * em)
        val cols = max(1, WIDTH / cellW)
        val rows = (chars.size + cols - 1) / cols
        return Layout(chars, tier, cols, rows, adv)
    }

    fun build(font: FontSpec, locale: Locale): AtlasData {
        val tf = typeface(font)
        // Thin weights get a larger hero tier so their few-pixel strokes are resolved cleanly in the atlas.
        val bigEm = if (font.weight <= 250) BIG_EM_THIN else BIG_EM
        val bigPaint = paint(tf, bigEm, font)
        val smallPaint = paint(tf, SMALL_EM, font)

        val set = TreeSet<Char>()
        for (c in 33..126) set.add(c.toChar())
        set.add('\u00B7')
        for (s in DateText.samples(locale)) for (ch in s) {
            if (!ch.isWhitespace() && !ch.isSurrogate()) set.add(ch)
        }
        val smallChars = set.toCharArray()
        val bigChars = BIG_CHARS.toCharArray()

        val big = measure(bigPaint, bigChars, bigEm, BIG_SPREAD, "0123456789", font.tracking)
        val small = measure(smallPaint, smallChars, SMALL_EM, SMALL_SPREAD, "H0", font.tracking)
        val height = big.rows * big.tier.cellH + small.rows * small.tier.cellH
        val out = ByteArray(WIDTH * height)

        val n = bigChars.size + smallChars.size
        val gx = IntArray(n)
        val gy = IntArray(n)
        val gadv = FloatArray(n)
        val gbig = BooleanArray(n)
        render(big, bigPaint, out, 0, 0, gx, gy, gadv, gbig, true)
        render(small, smallPaint, out, big.rows * big.tier.cellH, bigChars.size, gx, gy, gadv, gbig, false)

        val bigAscii = IntArray(128) { -1 }
        val smallAscii = IntArray(128) { -1 }
        for (i in bigChars.indices) bigAscii[bigChars[i].code] = i
        val extra = ArrayList<Int>()
        for (i in smallChars.indices) {
            val c = smallChars[i]
            if (c.code < 128) smallAscii[c.code] = bigChars.size + i else extra.add(i)
        }
        // TreeSet order is ascending char order, so the extras are already sorted for binary search.
        val extraChars = CharArray(extra.size) { smallChars[extra[it]] }
        val extraIdx = IntArray(extra.size) { bigChars.size + extra[it] }

        val buf = ByteBuffer.allocateDirect(out.size).order(ByteOrder.nativeOrder())
        buf.put(out).position(0)
        return AtlasData(WIDTH, height, buf, big.tier, small.tier, gx, gy, gadv, gbig, bigAscii, smallAscii, extraChars, extraIdx)
    }

    private fun render(
        l: Layout, paint: Paint, out: ByteArray, y0: Int, base: Int,
        gx: IntArray, gy: IntArray, gadv: FloatArray, gbig: BooleanArray, big: Boolean,
    ) {
        val t = l.tier
        val w = t.cellW
        val h = t.cellH
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val px = IntArray(w * h)
        val outer = DoubleArray(w * h)
        val inner = DoubleArray(w * h)
        val m = max(w, h)
        val f = DoubleArray(m)
        val v = IntArray(m)
        val z = DoubleArray(m + 1)
        val one = CharArray(1)
        for (i in l.chars.indices) {
            val cx = (i % l.cols) * w
            val cy = y0 + (i / l.cols) * h
            val g = base + i
            gx[g] = cx
            gy[g] = cy
            gadv[g] = l.adv[i]
            gbig[g] = big
            bmp.eraseColor(0)
            one[0] = l.chars[i]
            canvas.drawText(one, 0, 1, t.penX, t.baseline, paint)
            bmp.getPixels(px, 0, w, 0, 0, w, h)
            for (k in 0 until w * h) {
                val a = (px[k] ushr 24) / 255.0
                if (a >= 0.999) {
                    outer[k] = 0.0; inner[k] = INF
                } else if (a <= 0.001) {
                    outer[k] = INF; inner[k] = 0.0
                } else {
                    val d = 0.5 - a
                    outer[k] = if (d > 0) d * d else 0.0
                    inner[k] = if (d < 0) d * d else 0.0
                }
            }
            edt(outer, w, h, f, v, z)
            edt(inner, w, h, f, v, z)
            val scale = 1.0 / (2.0 * t.spread)
            for (yy in 0 until h) {
                val row = (cy + yy) * WIDTH + cx
                for (xx in 0 until w) {
                    val k = yy * w + xx
                    val d = sqrt(outer[k]) - sqrt(inner[k])
                    val value = (0.5 - d * scale).coerceIn(0.0, 1.0)
                    out[row + xx] = (value * 255.0).roundToInt().toByte()
                }
            }
        }
        bmp.recycle()
    }

    /** 2D squared Euclidean distance transform (Felzenszwalb & Huttenlocher), in place. */
    private fun edt(grid: DoubleArray, w: Int, h: Int, f: DoubleArray, v: IntArray, z: DoubleArray) {
        for (x in 0 until w) edt1d(grid, x, w, h, f, v, z)
        for (y in 0 until h) edt1d(grid, y * w, 1, w, f, v, z)
    }

    private fun edt1d(grid: DoubleArray, offset: Int, stride: Int, length: Int, f: DoubleArray, v: IntArray, z: DoubleArray) {
        v[0] = 0
        z[0] = -INF
        z[1] = INF
        f[0] = grid[offset]
        var k = 0
        for (q in 1 until length) {
            f[q] = grid[offset + q * stride]
            val q2 = q.toDouble() * q
            var s: Double
            while (true) {
                val r = v[k]
                s = (f[q] - f[r] + q2 - r.toDouble() * r) / (q - r) / 2.0
                if (s <= z[k] && k > 0) {
                    k--
                    continue
                }
                break
            }
            k++
            v[k] = q
            z[k] = s
            z[k + 1] = INF
        }
        k = 0
        for (q in 0 until length) {
            while (z[k + 1] < q) k++
            val r = v[k]
            val qr = (q - r).toDouble()
            grid[offset + q * stride] = f[r] + qr * qr
        }
    }

}

/** An atlas for one FontSpec: built on the worker, uploaded on the GL thread. */
internal class AtlasEntry(val font: FontSpec, val locale: Locale) {
    @Volatile var data: AtlasData? = null
    @Volatile var failed = false
    var tex = 0

    val ready: Boolean get() = tex != 0
    val settled: Boolean get() = tex != 0 || failed
}

/** Keeps a few atlases (one per theme font) so switching themes back and forth is instant. GL thread only. */
internal class AtlasCache {
    private val entries = ArrayList<AtlasEntry>(4)

    /** [background] (pre-warm) builds on the low-priority worker. */
    fun request(font: FontSpec, background: Boolean = false): AtlasEntry {
        val locale = Locale.getDefault()
        for (e in entries) if (e.font == font && e.locale == locale && !e.failed) return e
        val e = AtlasEntry(font, locale)
        if (entries.size >= MAX) {
            val old = entries.removeAt(0)
            GlUtil.deleteTexture(old.tex)
        }
        entries.add(e)
        val build = Runnable {
            try {
                val t0 = System.nanoTime()
                e.data = SdfAtlasBuilder.build(font, locale)
                Log.i(GlUtil.TAG, "SDF atlas for ${font.family} ${font.weight} built in ${(System.nanoTime() - t0) / 1_000_000} ms")
            } catch (t: Throwable) {
                Log.e(GlUtil.TAG, "SDF atlas build failed for $font", t)
                e.failed = true
            }
        }
        if (background) EngineWorker.postLow(build) else EngineWorker.post(build)
        return e
    }

    /** Uploads at most one finished atlas per frame. */
    fun pump() {
        for (i in 0 until entries.size) {
            val e = entries[i]
            if (e.tex != 0) continue
            val d = e.data ?: continue
            val tex = GlUtil.genTexture()
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex)
            GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, GLES30.GL_R8, d.width, d.height)
            GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
            d.pixels.position(0)
            GLES30.glTexSubImage2D(GLES30.GL_TEXTURE_2D, 0, 0, 0, d.width, d.height, GLES30.GL_RED, GLES30.GL_UNSIGNED_BYTE, d.pixels)
            GlUtil.setSampling(linear = true, repeat = false)
            e.tex = tex
            return
        }
    }

    /** New context: textures are gone; the CPU data is kept and re-uploaded. */
    fun onContextCreated() {
        for (e in entries) e.tex = 0
    }

    companion object {
        private const val MAX = 8
    }
}
