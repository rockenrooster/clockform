// The numerals while a world loads (and for one that fails to): plain ink. Not an engine pass by itself, see Loader.
vec4 numeral(vec2 P) {
    float d = melt(P), cap = inkNew(P).cap;
    float a = fill(d * cap / uPx);
    float glow = exp(-max(d, 0.0) * 16.0) * smoothstep(0.24, 0.12, d) * 0.25 * (1.0 - uBase.w);
    return vec4(uInk.rgb * (a + 0.0) + uAccent.rgb * glow * (1.0 - a), a);
}
