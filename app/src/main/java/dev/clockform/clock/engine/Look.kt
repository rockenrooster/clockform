package dev.clockform.clock.engine

import dev.clockform.clock.core.Quality
import dev.clockform.clock.styles.Style

/** How the numerals are set, from `//@hero` in the world's shader file. */
internal class HeroSpec(s: Section?) {
    private val a: Map<String, String> = s?.args ?: emptyMap()
    private fun f(k: String, or: Float) = a[k]?.toFloatOrNull() ?: or
    /** HH over MM instead of HH:MM (portrait only). */
    val stack = a["layout"] == "stack"
    /** Share of the box the figures fill. */
    val fill = f("fill", 1f)
    /** Space between figures, in caps. */
    val track = f("track", 0.09f)
    val colon = f("colon", 0.13f)
    /** Space between the rows of a stack. */
    val leading = f("leading", 0.13f)
    /** Size of the small seconds. */
    val small = f("small", 0.30f)
    /** Size of AM/PM against what the small seconds suggest. */
    val tag = f("tag", 1f)
    /** Vertical travel of a changing figure, in caps. */
    val roll = f("roll", 0f)
    /** Seconds a change takes, and the delay from one figure to the next. */
    val change = f("change", 0.7f)
    val stagger = f("stagger", 0.07f)
    /** Largest cap height as a share of the shorter side. */
    val cap = f("cap", 0.62f)
    /** Where in its box the block sits, 0 top .. 1 bottom. */
    val rise = f("rise", 0.5f)
    val labelSize = f("label", 1f)
    /** Room around the figures that their material may paint in, in caps, and more space before the label. */
    val margin = f("margin", GlyphAtlas.PAD)
    val labelGap = f("gap", 0f)
    /** The line of text stands over the figures instead of under them. */
    val labelAbove = a["above"] == "1"
    /** Every figure takes the same room (worlds that put each on a plate). */
    val tabular = a["tabular"] == "1"
    /** 0: the world shows the date and the like itself. */
    val labels = a["labels"] != "0"
    /** Wants the label font's capitals as a texture (uChars). */
    val chars = a["chars"] == "1"
    val glyphs = GlyphSpec(
        set = a["set"] ?: "geo",
        pen = f("pen", 0.1f),
        thin = f("thin", f("pen", 0.1f)),
        nib = f("nib", 0f),
        condense = f("condense", 1f),
        taper = f("taper", 0f),
        ends = when (a["ends"]) { "flat" -> 1; "square" -> 2; else -> 0 },
        family = a["family"] ?: "sans-serif",
        weight = a["weight"]?.toIntOrNull() ?: 700,
        italic = a["italic"] == "1",
        stroke = a["stroke"] == "1",
    )
}

/** The picture's finish, from `//@post`. */
internal class PostSpec(s: Section?) {
    private val a: Map<String, String> = s?.args ?: emptyMap()
    private fun f(k: String, or: Float) = a[k]?.toFloatOrNull() ?: or
    val exposure = f("exposure", 1f)
    val bloom = f("bloom", 0.6f)
    val threshold = f("threshold", 1f)
    val knee = f("knee", 0.5f)
    /** 0 tight .. 1 wide. */
    val radius = f("radius", 0.6f)
    val vignette = f("vignette", 0.3f)
    val grain = f("grain", 0.02f)
    val saturation = f("saturation", 1f)
    val contrast = f("contrast", 0f)
}

internal enum class Blend { OVER, ADD, MULTIPLY, NONE }
internal enum class Layer { BACK, SCENE, FRONT }

/** Instanced quads (or solids) of a world. */
internal class Sprites(
    /** [count] 0: one for every cell of the soft pass. */
    val name: String, val program: Program, val count: Int, val verts: Int, val blend: Blend, val layer: Layer, val depth: Boolean,
    /** Mode weights are multiplied in: a layer that belongs to some modes only is skipped in the others ("" = all). */
    val modes: String,
)

/** Which build of a world: rebuilt when any of these changes. */
internal data class LookKey(val style: Style, val quality: Quality, val w: Int, val h: Int, val day: Long, val revision: Int)

/** A world ready to draw: programs, bakes, figures. Made by the [Loader], used by the render thread. */
internal class Look(
    val key: LookKey,
    val hero: HeroSpec,
    val post: PostSpec,
    val atlas: GlyphAtlas,
    val main: Program,
    val back: Program?,
    /** Size of the soft pass relative to the screen; 1 history buffer when it reads its own last frame. */
    val backScale: Float,
    /** > 0: the soft pass is a table with this many cells along the shorter side (and three to spare) instead. */
    val backCells: Int,
    /** Drawn every so many frames only (what is far out of focus does not need more), and with smaller copies for blurring. */
    val backEvery: Int,
    val backMips: Boolean,
    val backAlpha: Boolean,
    val history: Boolean,
    val depth: Boolean,
    val msaa: Int,
    val sprites: List<Sprites>,
    /** Paints the numerals: at the adaptive scale for the eye, at a quarter of the size for the light they give. */
    val numerals: Program,
    /** The numerals exist only as light and coverage for the scene; nothing is painted over it. */
    val stencil: Boolean,
    val bakes: IntArray,
    val points: Int,
    val chars: Int,
    val sim: Sim?,
    /** The loading scene, not the world itself. */
    val boot: Boolean,
) {
    /** Something in the scene is solid and hides what is behind it. */
    val solid = depth || sprites.any { it.depth && it.layer == Layer.SCENE }

    val style: Style get() = key.style

    fun release() {
        if (boot) return   // shared with the renderer
        main.release(); back?.release(); numerals.release()
        for (s in sprites) s.program.release()
        for (t in bakes) Gl.deleteTexture(t)
        Gl.deleteTexture(points)
        Gl.deleteTexture(chars)
        atlas.release()
        sim?.close()
    }
}

/** A world's own simulation on the render thread; writes up to 32 vec4 into the frame block (uAct). */
internal interface Sim {
    fun step(f: Frame, w: Int, h: Int, numerals: Numerals)
    fun close() {}
}
