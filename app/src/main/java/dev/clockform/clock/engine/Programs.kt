package dev.clockform.clock.engine

import android.content.Context
import android.opengl.GLES30
import android.util.Log
import java.io.File
import java.nio.ByteBuffer
import java.security.MessageDigest

/** Fixed texture units: every program's samplers are bound to these by name when it is linked. */
internal object Units {
    const val NOISE = 0      // uNoise: 256 px white noise, repeat
    const val FBM = 1        // uFbm: tileable cloud (r, g), ridged (b), billow (a) noise
    const val FIELD = 2      // uField: numerals, new glyphs
    const val FIELD_OLD = 3  // uFieldOld: numerals, outgoing glyphs
    const val GLYPHS = 4     // uGlyphs: the numerals' light and coverage at 1/4 size, with mips
    const val BACK = 5       // uBack: the world's soft pass
    const val SCENE = 6      // uScene: the world
    const val BLOOM = 7      // uBloom
    const val SRC = 8        // uSrc: whatever an engine pass reads
    const val PREV = 9       // uPrev: the world's soft pass, one frame ago
    const val MASK = 10      // uMask: font glyph coverage (loader only)
    const val CHARS = 10     // uChars: small capital letters of the label font, 8 x 8 grid from the space on
    const val ATLAS = 11     // uAtlas: glyph atlas
    const val INK = 29       // uInkTex: the painted numerals
    const val POINTS = 12    // uPoints: points inside the figures, for sprites that form them
    const val BAKE0 = 13     // b_<name>: the world's bakes, in file order

    fun of(name: String): Int = when (name) {
        "uNoise" -> NOISE; "uFbm" -> FBM; "uField" -> FIELD; "uFieldOld" -> FIELD_OLD; "uGlyphs" -> GLYPHS; "uBack" -> BACK
        "uScene" -> SCENE; "uBloom" -> BLOOM; "uSrc" -> SRC; "uPrev" -> PREV; "uMask" -> MASK; "uAtlas" -> ATLAS; "uPoints" -> POINTS; "uInkTex" -> INK; "uChars" -> CHARS
        else -> -1
    }
}

/** A linked program and its uniform locations. */
internal class Program(val id: Int, val label: String) {
    private val locs = HashMap<String, Int>()
    fun loc(name: String): Int = locs.getOrPut(name) { GLES30.glGetUniformLocation(id, name) }
    /** Screen pixels per target pixel. */
    val px = loc("uPx")
    /** General parameters of engine passes. */
    val a = loc("uA")
    val b = loc("uB")
    val c = loc("uC")
    fun use() = GLES30.glUseProgram(id)
    fun release() = GLES30.glDeleteProgram(id)
}

/** Shader and data text: assets, or (development builds) a newer copy pushed to the app's external files. */
internal class Sources(private val context: Context) {
    private val override: File? = if (Dev.on) context.getExternalFilesDir("dev") else null

    fun text(path: String): String {
        override?.let { File(it, path) }?.takeIf { it.isFile }?.let { return it.readText() }
        return context.assets.open(path).use { it.readBytes().decodeToString() }
    }
}

/** Assembles, compiles and links programs; keeps the driver's binaries on disk so that only the first start compiles. */
internal class Programs(private val context: Context, val sources: Sources) {
    private val dir = File(context.cacheDir, "gl2")
    private val driver = "${GLES30.glGetString(GLES30.GL_RENDERER)}|${GLES30.glGetString(GLES30.GL_VERSION)}"
    private val binaries = Gl.int(GLES30.GL_NUM_PROGRAM_BINARY_FORMATS) > 0
    private val engine = HashMap<String, Program>()
    private val libs = HashMap<String, String>()
    /** Milliseconds spent compiling (not loading binaries) since the last reset. */
    var compileMs = 0L

    /** After a hot reload. */
    fun forgetSources() { libs.clear() }

    private fun lib(name: String): String = libs.getOrPut(name) { sources.text("shaders/lib/$name.glsl") }

    /** An engine program: shaders/engine/<name>.glsl with a `//@vert` and a `//@frag` part (or only a fragment). */
    fun engine(name: String): Program = engine.getOrPut(name) {
        val parts = Sections.split(sources.text("shaders/engine/$name.glsl"))
        val head = parts.firstOrNull { it.kind == "" }?.code ?: ""
        val vert = parts.firstOrNull { it.kind == "vert" }?.code
        val frag = parts.first { it.kind == "frag" }.code
        build("engine/$name", vert?.let { vertexHead(3) + head + it } ?: fullscreen(), fragmentHead(3) + head + frag)
            ?: error("engine shader $name does not compile")
    }

    fun vertexHead(quality: Int) = "#version 300 es\n#define VERTEX 1\n#define QUALITY $quality\nprecision highp float;\nprecision highp int;\nprecision highp sampler2D;\n" + lib("frame") + "\n" + lib("core") + "\n"
    fun fragmentHead(quality: Int) = "#version 300 es\n#define FRAGMENT 1\n#define QUALITY $quality\nprecision highp float;\nprecision highp int;\nprecision highp sampler2D;\n" + lib("frame") + "\n" + lib("core") + "\n"
    fun include(name: String) = lib(name) + "\n"
    fun fullscreen(head: String = "#version 300 es\n", first: String = "") = head + "void main() { $first vec2 p = vec2((gl_VertexID << 1) & 2, gl_VertexID & 2); gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0); }\n"

    /** Null (logged) when it does not compile or link. [bakes]: names of the world's bakes in unit order. */
    fun build(label: String, vs: String, fs: String, bakes: List<String> = emptyList()): Program? {
        val key = sha(vs + "\u0000" + fs)
        val file = File(dir, key)
        var id = load(file)
        if (id == 0) {
            val t0 = System.nanoTime()
            val v = compile(GLES30.GL_VERTEX_SHADER, vs, "$label.vert")
            val f = if (v != 0) compile(GLES30.GL_FRAGMENT_SHADER, fs, "$label.frag") else 0
            if (v == 0 || f == 0) { if (v != 0) GLES30.glDeleteShader(v); return null }
            id = GLES30.glCreateProgram()
            GLES30.glAttachShader(id, v)
            GLES30.glAttachShader(id, f)
            if (binaries) GLES30.glProgramParameteri(id, GLES30.GL_PROGRAM_BINARY_RETRIEVABLE_HINT, 1)
            GLES30.glLinkProgram(id)
            GLES30.glDeleteShader(v)
            GLES30.glDeleteShader(f)
            if (Gl.programInt(id, GLES30.GL_LINK_STATUS) == 0) {
                Log.e(Gl.TAG, "$label: link failed\n${GLES30.glGetProgramInfoLog(id)}")
                GLES30.glDeleteProgram(id)
                return null
            }
            compileMs += (System.nanoTime() - t0) / 1_000_000
            save(id, file)
        }
        val block = GLES30.glGetUniformBlockIndex(id, "Frame")
        if (block != GLES30.GL_INVALID_INDEX) GLES30.glUniformBlockBinding(id, block, 0)
        GLES30.glUseProgram(id)
        val n = Gl.programInt(id, GLES30.GL_ACTIVE_UNIFORMS)
        // Into a buffer of our own: the variant that returns a String trusts a maximum length some drivers get wrong.
        val size = IntArray(1); val type = IntArray(1); val length = IntArray(1); val chars = ByteArray(128)
        for (i in 0 until n) {
            GLES30.glGetActiveUniform(id, i, chars.size, length, 0, size, 0, type, 0, chars, 0)
            val name = String(chars, 0, length[0].coerceIn(0, chars.size), Charsets.US_ASCII)
            if (type[0] != GLES30.GL_SAMPLER_2D) continue
            val unit = if (name.startsWith("b_")) bakes.indexOf(name.substring(2)).let { if (it < 0) -1 else Units.BAKE0 + it } else Units.of(name)
            if (unit < 0) Log.w(Gl.TAG, "$label: no texture unit for $name") else GLES30.glUniform1i(GLES30.glGetUniformLocation(id, name), unit)
        }
        GLES30.glUseProgram(0)
        return Program(id, label)
    }

    private fun compile(type: Int, src: String, label: String): Int {
        val s = GLES30.glCreateShader(type)
        GLES30.glShaderSource(s, src)
        GLES30.glCompileShader(s)
        if (Gl.shaderOk(s)) return s
        Log.e(Gl.TAG, "$label: compile failed\n${GLES30.glGetShaderInfoLog(s)}")
        GLES30.glDeleteShader(s)
        return 0
    }

    private fun load(file: File): Int {
        if (!binaries || !file.isFile) return 0
        try {
            val bytes = file.readBytes()
            if (bytes.size > 8) {
                val buf = Gl.direct(bytes.size)
                buf.put(bytes).position(0)
                val format = buf.int
                val id = GLES30.glCreateProgram()
                GLES30.glProgramBinary(id, format, buf.slice(), bytes.size - 4)
                if (Gl.programInt(id, GLES30.GL_LINK_STATUS) != 0) { file.setLastModified(System.currentTimeMillis()); return id }
                GLES30.glDeleteProgram(id)
                while (GLES30.glGetError() != GLES30.GL_NO_ERROR) Unit
            }
        } catch (t: Throwable) {
            Log.w(Gl.TAG, "discarding an unreadable program binary", t)
        }
        file.delete()
        return 0
    }

    private fun save(id: Int, file: File) {
        if (!binaries) return
        try {
            val len = Gl.programInt(id, GLES30.GL_PROGRAM_BINARY_LENGTH)
            if (len <= 0) return
            val buf: ByteBuffer = Gl.direct(len)
            val size = IntArray(1); val format = IntArray(1)
            GLES30.glGetProgramBinary(id, len, size, 0, format, 0, buf)
            if (GLES30.glGetError() != GLES30.GL_NO_ERROR || size[0] <= 0) return
            val bytes = ByteArray(size[0] + 4)
            Gl.direct(4).apply { putInt(format[0]); position(0) }.get(bytes, 0, 4)
            buf.position(0)
            buf.get(bytes, 4, size[0])
            dir.mkdirs()
            val tmp = File(dir, file.name + ".tmp" + Thread.currentThread().id)
            tmp.writeBytes(bytes)
            if (!tmp.renameTo(file)) tmp.delete()
            trim()
        } catch (t: Throwable) {
            Log.w(Gl.TAG, "program binary not saved", t)
        }
    }

    /** Old binaries (other app versions, edited shaders) go, least recently used first. */
    private fun trim() {
        val all = dir.listFiles() ?: return
        if (all.size <= 220) return
        all.sortBy { it.lastModified() }
        for (i in 0 until all.size - 180) all[i].delete()
    }

    private fun sha(src: String): String {
        val d = MessageDigest.getInstance("SHA-1").digest((driver + "\u0000" + src).toByteArray())
        val sb = StringBuilder(40)
        for (b in d) { sb.append(Character.forDigit((b.toInt() shr 4) and 15, 16)); sb.append(Character.forDigit(b.toInt() and 15, 16)) }
        return sb.toString()
    }
}

/** A part of a shader file: `//@kind name key=value ...` up to the next such line. The part before the first has kind "". */
internal class Section(val kind: String, val name: String, val args: Map<String, String>, val code: String, val line: Int) {
    fun float(key: String, or: Float) = args[key]?.toFloatOrNull() ?: or
    fun int(key: String, or: Int) = args[key]?.toIntOrNull() ?: or
    /** The code with its line numbers as in the file, for readable compiler messages. */
    val numbered: String get() = "#line $line\n$code"
}

internal object Sections {
    fun split(text: String): List<Section> {
        val out = ArrayList<Section>()
        var kind = ""; var name = ""; var args: Map<String, String> = emptyMap()
        val code = StringBuilder()
        var start = 1
        var n = 0
        fun flush() { if (kind != "" || code.isNotBlank()) out.add(Section(kind, name, args, code.toString(), start)); code.setLength(0) }
        for (l in text.lineSequence()) {
            n++
            if (l.startsWith("//@")) {
                flush()
                val t = l.substring(3).trim().split(' ', '\t').filter { it.isNotEmpty() }
                kind = t[0]
                name = t.getOrNull(1)?.takeIf { '=' !in it } ?: ""
                args = t.drop(1).filter { '=' in it }.associate { it.substringBefore('=') to it.substringAfter('=') }
                start = n + 1
            } else code.append(l).append('\n')
        }
        flush()
        return out
    }
}
