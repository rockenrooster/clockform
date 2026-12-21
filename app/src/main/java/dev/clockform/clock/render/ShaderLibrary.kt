package dev.clockform.clock.render

import android.content.Context
import android.opengl.GLES30
import android.util.Log
import dev.clockform.clock.core.ThemeId
import dev.clockform.clock.theme.Themes
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** One background thread for the engine's CPU work: shader sources, binary cache I/O, SDF atlas generation. */
internal object EngineWorker {
    private val executor: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "ClockForm-Engine").apply {
            isDaemon = true
            priority = Thread.NORM_PRIORITY - 1
        }
    }

    /** Background work that must never delay the current theme (pre-warming other themes). */
    private val low: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "ClockForm-Prewarm").apply {
            isDaemon = true
            priority = Thread.MIN_PRIORITY
        }
    }

    fun post(task: Runnable) = executor.execute(task)

    fun postLow(task: Runnable) = low.execute(task)
}

/** Theme-shader uniforms (common.glsl), by index into [ProgramEntry.loc]. */
internal object U {
    const val RES = 0
    const val TIME = 1
    const val DT = 2
    const val CLOCK = 3
    const val DAY = 4
    const val MODE_W = 5
    const val MODE_POS = 6
    const val TIMER = 7
    const val STOPWATCH = 8
    const val ALARM = 9
    const val TOUCH = 10
    const val BURST = 11
    const val BURST_KIND = 12
    const val ENERGY = 13
    const val VEIL = 14
    const val MOTION = 15
    const val QUALITY = 16
    const val HERO = 17
    const val TEXT_SPREAD = 18
    const val TEXT = 19
    const val NOISE = 20
    const val PREV = 21
    const val COUNT = 22

    val NAMES = arrayOf(
        "uRes", "uTime", "uDt", "uClock", "uDay", "uModeW", "uModePos", "uTimer", "uStopwatch", "uAlarm", "uTouch",
        "uBurst", "uBurstKind", "uEnergy", "uVeil", "uMotion", "uQuality", "uHero", "uTextSpread", "uText", "uNoise", "uPrev",
    )

    /** Texture units of the theme samplers. */
    const val UNIT_TEXT = 0
    const val UNIT_NOISE = 1
    const val UNIT_PREV = 2
}

/** A scene program (a theme at one QUALITY, or the built-in fallback), built incrementally without stalling frames. */
internal class ProgramEntry(val label: String, val theme: ThemeId?, val quality: Int) {
    @Volatile var prepared = false
    @Volatile var source: String? = null
    @Volatile var themeFirstLine = 0
    @Volatile var cacheFile: File? = null
    @Volatile var binary: ByteArray? = null
    @Volatile var binaryFormat = 0

    var state = PREPARING
    var program = 0
    var fs = 0
    val loc = IntArray(U.COUNT) { -1 }

    val ready: Boolean get() = state == DONE
    val settled: Boolean get() = state == DONE || state == FAILED

    companion object {
        const val PREPARING = 0
        const val COMPILING = 1   // parallel compile in flight (KHR_parallel_shader_compile)
        const val LINK_NEXT = 2   // no parallel compile: link on the next frame
        const val CHECK_NEXT = 3  // ... and query the result on the one after
        const val DONE = 4
        const val FAILED = 5
    }
}

/**
 * Assembles, compiles and caches scene programs. Theme sources are assembled exactly as common.glsl describes
 * (prelude + QUALITY + common.glsl + theme). Program binaries are cached keyed by a hash of the sources and driver.
 * GL methods: GL thread only.
 */
internal class ShaderLibrary(context: Context) {
    private val app = context.applicationContext
    private val texts = ConcurrentHashMap<String, String>()
    private val cacheDir: File? = try {
        // Device-protected so the ring screen can use it before the first unlock.
        File(app.createDeviceProtectedStorageContext().cacheDir, "gl_programs")
    } catch (t: Throwable) {
        null
    }
    private val entries = arrayOfNulls<ProgramEntry>(ThemeId.entries.size * 4)

    var vsFullscreen = 0
        private set
    /** True when the driver compiles in the background (KHR_parallel_shader_compile): building never hitches. */
    var parallelCompile = false
        private set
    @Volatile private var binaryCaching = false
    @Volatile private var driverKey = ""

    fun onContextCreated(extensions: String) {
        entries.fill(null)
        parallelCompile = extensions.contains("GL_KHR_parallel_shader_compile")
        binaryCaching = cacheDir != null && GlUtil.getInt(GLES30.GL_NUM_PROGRAM_BINARY_FORMATS) > 0
        driverKey = "${GLES30.glGetString(GLES30.GL_RENDERER)}|${GLES30.glGetString(GLES30.GL_VERSION)}"
        vsFullscreen = GlUtil.compileShader(GLES30.GL_VERTEX_SHADER, asset(VS_FULLSCREEN), VS_FULLSCREEN)
    }

    fun asset(path: String): String {
        texts[path]?.let { return it }
        val text = app.assets.open(path).bufferedReader().use { it.readText() }
        texts[path] = text
        return text
    }

    /** Builds a small engine program synchronously against the full-screen vertex shader. 0 on failure (logged). */
    fun fullscreenProgram(fragAsset: String): Int =
        try { GlUtil.buildProgram(vsFullscreen, asset(fragAsset), fragAsset) } catch (t: Throwable) {
            Log.e(GlUtil.TAG, "$fragAsset: cannot load", t); 0
        }

    /** Builds an engine program from two assets synchronously. 0 on failure (logged). */
    fun program(vertAsset: String, fragAsset: String): Int = try {
        val vs = GlUtil.compileShader(GLES30.GL_VERTEX_SHADER, asset(vertAsset), vertAsset)
        val p = GlUtil.buildProgram(vs, asset(fragAsset), fragAsset)
        if (vs != 0) GLES30.glDeleteShader(vs)
        p
    } catch (t: Throwable) {
        Log.e(GlUtil.TAG, "$vertAsset/$fragAsset: cannot load", t); 0
    }

    /** The built-in scene, synchronously; null if even that fails (then the engine just clears). */
    fun fallbackEntry(): ProgramEntry? {
        val p = fullscreenProgram(FS_FALLBACK)
        if (p == 0) return null
        val e = ProgramEntry("fallback", null, 0)
        e.program = p
        finishOk(e)
        return e
    }

    /**
     * Starts (or returns) the build of [theme] at [quality]. Call on changes only, not every frame. [background]
     * (pre-warm) prepares on the low-priority worker so it never delays the current theme.
     */
    fun request(theme: ThemeId, quality: Int, background: Boolean = false): ProgramEntry {
        val i = theme.ordinal * 4 + quality
        entries[i]?.let { return it }
        val e = ProgramEntry("${theme.name} (QUALITY $quality)", theme, quality)
        entries[i] = e
        if (background) EngineWorker.postLow { prepare(e) } else EngineWorker.post { prepare(e) }
        return e
    }

    fun isRequested(theme: ThemeId, quality: Int): Boolean = entries[theme.ordinal * 4 + quality] != null

    /**
     * Advances builds in flight: at most one blocking GL step per frame. [priority] (the theme on or about to come
     * on screen) is served first, so pre-warm work never delays it.
     */
    fun pump(priority: ProgramEntry?) {
        budget = 1
        if (priority != null && !priority.settled) advance(priority)
        for (e in entries) {
            if (e == null || e.settled || e === priority) continue
            advance(e)
        }
    }

    private var budget = 0

    private fun advance(e: ProgramEntry) {
        when (e.state) {
            ProgramEntry.PREPARING -> if (e.prepared && budget > 0) {
                budget--
                startBuild(e)
            }
            ProgramEntry.COMPILING -> if (GlUtil.programInt(e.program, GL_COMPLETION_STATUS_KHR) != 0) finishLink(e)
            ProgramEntry.LINK_NEXT -> if (budget > 0) {
                budget--
                GLES30.glLinkProgram(e.program)
                e.state = ProgramEntry.CHECK_NEXT
            }
            ProgramEntry.CHECK_NEXT -> if (budget > 0) {
                budget--
                finishLink(e)
            }
        }
    }

    // ---- worker side ----------------------------------------------------------------------------------------------

    private fun prepare(e: ProgramEntry) {
        try {
            val theme = e.theme ?: return
            val header = "#version 300 es\nprecision highp float;\nprecision highp int;\nprecision highp sampler2D;\n#define QUALITY ${e.quality}\n"
            val head = header + asset(COMMON) + "\n"
            val src = head + asset(Themes.spec(theme).fragmentAsset)
            e.themeFirstLine = head.count { it == '\n' } + 1
            if (binaryCaching) {
                val dir = cacheDir
                if (dir != null) {
                    val file = File(dir, sha256(driverKey + "\n" + asset(VS_FULLSCREEN) + "\n" + src) + ".bin")
                    e.cacheFile = file
                    // A cached binary is only a shortcut: a truncated or unreadable file (power loss, a restored
                    // snapshot, a full disk) is deleted and the theme compiles from source instead of failing.
                    if (file.isFile) {
                        try {
                            if (file.length() <= 4L) throw java.io.EOFException("empty program binary")
                            DataInputStream(FileInputStream(file).buffered()).use { input ->
                                val format = input.readInt()
                                val bytes = ByteArray((file.length() - 4).toInt())
                                input.readFully(bytes)
                                e.binaryFormat = format
                                e.binary = bytes
                            }
                        } catch (t: Throwable) {
                            Log.w(GlUtil.TAG, "${e.label}: discarding an unreadable program binary ($t)")
                            e.binary = null
                            try { file.delete() } catch (_: Throwable) { }
                        }
                    }
                }
            }
            e.source = src
        } catch (t: Throwable) {
            Log.e(GlUtil.TAG, "${e.label}: cannot assemble the theme shader", t)
        } finally {
            e.prepared = true
        }
    }

    private fun saveBinary(file: File, format: Int, bytes: ByteArray) = EngineWorker.post {
        // Some drivers (the emulator's among them) report a zero-length binary for large programs: nothing to keep.
        if (bytes.isEmpty()) return@post
        try {
            val dir = file.parentFile ?: return@post
            dir.mkdirs()
            val tmp = File(dir, file.name + ".tmp")
            DataOutputStream(FileOutputStream(tmp).buffered()).use { out ->
                out.writeInt(format)
                out.write(bytes)
            }
            if (!tmp.renameTo(file)) tmp.delete()
            // Keep the cache small: drop the oldest binaries beyond a few dozen (old driver or source versions).
            val all = dir.listFiles(java.io.FileFilter { f -> f.name.endsWith(".bin") }) ?: return@post
            if (all.size > MAX_CACHED) all.sortedBy { it.lastModified() }.take(all.size - MAX_CACHED).forEach { it.delete() }
        } catch (t: Throwable) {
            Log.w(GlUtil.TAG, "Program binary cache write failed: $t")
        }
    }

    // ---- GL side ----------------------------------------------------------------------------------------------------

    private fun startBuild(e: ProgramEntry) {
        val src = e.source
        if (src == null) {
            e.state = ProgramEntry.FAILED
            return
        }
        val bin = e.binary
        e.binary = null
        if (bin != null && loadBinary(e, bin)) return

        e.fs = GLES30.glCreateShader(GLES30.GL_FRAGMENT_SHADER)
        GLES30.glShaderSource(e.fs, src)
        GLES30.glCompileShader(e.fs)
        e.program = GLES30.glCreateProgram()
        GLES30.glAttachShader(e.program, vsFullscreen)
        GLES30.glAttachShader(e.program, e.fs)
        if (binaryCaching) GLES30.glProgramParameteri(e.program, GLES30.GL_PROGRAM_BINARY_RETRIEVABLE_HINT, 1)
        if (parallelCompile) {
            GLES30.glLinkProgram(e.program)
            e.state = ProgramEntry.COMPILING
        } else {
            e.state = ProgramEntry.LINK_NEXT
        }
    }

    private fun loadBinary(e: ProgramEntry, bin: ByteArray): Boolean {
        val p = GLES30.glCreateProgram()
        val buf = ByteBuffer.allocateDirect(bin.size).order(ByteOrder.nativeOrder())
        buf.put(bin).position(0)
        GLES30.glProgramBinary(p, e.binaryFormat, buf, bin.size)
        while (GLES30.glGetError() != GLES30.GL_NO_ERROR) { /* drain: a rejected binary may raise INVALID_ENUM */ }
        if (GlUtil.programInt(p, GLES30.GL_LINK_STATUS) != 0) {
            e.program = p
            finishOk(e)
            return true
        }
        GLES30.glDeleteProgram(p)
        val file = e.cacheFile
        if (file != null) EngineWorker.post { file.delete() }
        return false
    }

    private fun finishLink(e: ProgramEntry) {
        val p = e.program
        if (GlUtil.programInt(p, GLES30.GL_LINK_STATUS) == 0) {
            val sb = StringBuilder()
            sb.append("Theme ").append(e.label).append(" failed to build (theme source starts at line ")
                .append(e.themeFirstLine).append(" of the assembled shader); using the built-in scene.\n")
            val compiled = IntArray(1)
            GLES30.glGetShaderiv(e.fs, GLES30.GL_COMPILE_STATUS, compiled, 0)
            if (compiled[0] == 0) sb.append("Compile log:\n").append(GLES30.glGetShaderInfoLog(e.fs)).append('\n')
            sb.append("Link log:\n").append(GLES30.glGetProgramInfoLog(p))
            Log.e(GlUtil.TAG, sb.toString())
            GLES30.glDeleteProgram(p)
            GLES30.glDeleteShader(e.fs)
            e.program = 0
            e.fs = 0
            e.state = ProgramEntry.FAILED
            return
        }
        GLES30.glDetachShader(p, vsFullscreen)
        GLES30.glDetachShader(p, e.fs)
        GLES30.glDeleteShader(e.fs)
        e.fs = 0
        finishOk(e)
        val file = e.cacheFile
        if (binaryCaching && file != null) {
            val len = GlUtil.programInt(p, GLES30.GL_PROGRAM_BINARY_LENGTH)
            if (len > 0) {
                val buf = ByteBuffer.allocateDirect(len).order(ByteOrder.nativeOrder())
                val outLen = IntArray(1)
                val format = IntArray(1)
                GLES30.glGetProgramBinary(p, len, outLen, 0, format, 0, buf)
                if (outLen[0] > 0) {
                    val bytes = ByteArray(outLen[0])
                    buf.position(0)
                    buf.get(bytes)
                    saveBinary(file, format[0], bytes)
                }
            }
        }
    }

    private fun finishOk(e: ProgramEntry) {
        val p = e.program
        for (i in 0 until U.COUNT) e.loc[i] = GLES30.glGetUniformLocation(p, U.NAMES[i])
        GLES30.glUseProgram(p)
        if (e.loc[U.TEXT] >= 0) GLES30.glUniform1i(e.loc[U.TEXT], U.UNIT_TEXT)
        if (e.loc[U.NOISE] >= 0) GLES30.glUniform1i(e.loc[U.NOISE], U.UNIT_NOISE)
        if (e.loc[U.PREV] >= 0) GLES30.glUniform1i(e.loc[U.PREV], U.UNIT_PREV)
        e.state = ProgramEntry.DONE
        Log.i(GlUtil.TAG, "Scene program ready: ${e.label}")
    }

    private fun sha256(s: String): String {
        val d = MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(d.size * 2)
        for (b in d) {
            val v = b.toInt() and 0xFF
            sb.append(HEX[v ushr 4]).append(HEX[v and 15])
        }
        return sb.toString()
    }

    companion object {
        const val COMMON = "shaders/common.glsl"
        const val VS_FULLSCREEN = "shaders/engine/fullscreen.vert"
        const val FS_FALLBACK = "shaders/engine/fallback.frag"
        private const val GL_COMPLETION_STATUS_KHR = 0x91B1
        private const val MAX_CACHED = 32
        private val HEX = "0123456789abcdef".toCharArray()
    }
}
