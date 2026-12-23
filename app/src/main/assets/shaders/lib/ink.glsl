// ClockForm: the numerals as a distance field, only inside uFieldBox and as fine as they are painted.
uniform highp sampler2D uField;     // new glyphs: x signed distance in caps (negative inside), y part + position along the pen's path 0..1, z across the stroke -1..1, w slot + progress
uniform highp sampler2D uFieldOld;  // outgoing glyphs, same layout (cleared when nothing changes)
uniform highp sampler2D uAtlas;     // every glyph, for worlds that place them themselves
uniform vec4 uGrid;                 // atlas columns, rows, cell size in caps
uniform float uWidths[13];          // outer glyph widths in caps
/** Signed distance in caps to glyph g; p in caps from the glyph's centre, y up. */
float glyphD(int g, vec2 p) {
    if (g < 0) return 1.0;
    vec2 q = (p + vec2(uWidths[g], 1.0) * 0.5 + 0.24) / uGrid.zw;
    if (q.x <= 0.004 || q.y <= 0.004 || q.x >= 0.996 || q.y >= 0.996) return 0.24;
    return texture(uAtlas, (vec2(g % 5, g / 5) + q) / uGrid.xy).x;
}

struct Ink {
    float d;      // signed distance to the edge in caps, negative inside
    float u;      // position along the pen's path 0..1 (stroke worlds)
    float v;      // across the stroke -1..1 (stroke worlds)
    float t;      // transition 0..1: new glyphs arrive, old ones leave
    float cap;    // cap height in px
    float seed;   // random per figure and change
    int slot;
    int glyph;
};
Ink unpackInk(vec4 f, float which) {
    Ink k;
    k.d = f.x; k.v = f.z; k.u = fract(f.y);
    k.slot = clamp(int(f.w), 0, 15);
    k.t = fract(f.w) * 1.002;
    vec4 a = uSlot[k.slot], b = uSlotB[k.slot];
    // Texels beyond every figure name slot 0, and that one may be empty (a single-digit hour): then this is simply far away.
    if (a.z < 1.0) { k.d = 1.0; k.t = 1.0; a.z = 100.0; }
    k.cap = a.z;
    k.seed = b.w;
    k.glyph = int(which < 0.5 ? b.x : b.y);
    return k;
}
vec2 fieldUv(vec2 P) { return (P - uFieldBox.xy) * uFieldBox.zw; }
bool changing() { return uBeat.w > 0.5; }
// Distances may be blended between texels, but the packed numbers (y: part + position, w: slot + progress) may not:
// half way between two figures they would name a third. Those come from the nearest texel.
ivec2 fieldTexel(vec2 uv, ivec2 size) { return clamp(ivec2(uv * vec2(size)), ivec2(0), size - 1); }
vec4 readNew(vec2 P) { vec2 uv = fieldUv(P); vec4 f = texture(uField, uv); f.yw = texelFetch(uField, fieldTexel(uv, textureSize(uField, 0)), 0).yw; return f; }
vec4 readOld(vec2 P) { vec2 uv = fieldUv(P); vec4 f = texture(uFieldOld, uv); f.yw = texelFetch(uFieldOld, fieldTexel(uv, textureSize(uFieldOld, 0)), 0).yw; return f; }
Ink inkNew(vec2 P) { return unpackInk(readNew(P), 0.0); }
Ink inkOld(vec2 P) { return unpackInk(changing() ? readOld(P) : vec4(1.0, 0.0, 0.0, 0.999), 1.0); }
float dNew(vec2 P) { return texture(uField, fieldUv(P)).x; }
float dOld(vec2 P) { return changing() ? texture(uFieldOld, fieldUv(P)).x : 1.0; }

/** Old glyph thins out while the new one swells in: never a gap, never a doubled figure. */
float melt(vec2 P) {
    if (!changing()) return dNew(P);
    vec4 a = readNew(P), b = readOld(P);
    float t = fract(a.w), s = fract(b.w);
    float n = a.x + 0.16 * (1.0 - smoothstep(0.1, 0.75, t));
    float o = b.x + 0.16 * smoothstep(0.15, 0.8, s) + 0.5 * step(0.995, s);
    return min(n, o);
}
/** The same, with a liquid neck between the two. */
float meltLiquid(vec2 P, float k) {
    if (!changing()) return dNew(P);
    vec4 a = readNew(P), b = readOld(P);
    float t = fract(a.w), s = fract(b.w);
    float n = a.x + 0.16 * (1.0 - smoothstep(0.1, 0.75, t));
    float o = b.x + 0.16 * smoothstep(0.15, 0.8, s) + 0.5 * step(0.995, s);
    return smin(n, o, k);
}
vec2 meltGrad(vec2 P, float e) {
    return vec2(melt(P + vec2(e, 0)) - melt(P - vec2(e, 0)), melt(P + vec2(0, e)) - melt(P - vec2(0, e)));
}
