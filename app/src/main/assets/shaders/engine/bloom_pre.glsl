// World + numerals, a quarter of the size, only what is bright enough to glow.
//@frag
uniform sampler2D uScene;
uniform sampler2D uGlyphs;
uniform sampler2D uBloom;   // the last frame's, which the scene already contains
uniform vec4 uB;            // x how much of it
uniform vec4 uA;   // x threshold, y knee, zw scene texel
layout(location = 0) out vec3 o;
void main() {
    vec2 uv = here() / uOut.xy, e = uA.zw;
    vec3 a = texture(uScene, uv + e * vec2(-1, -1)).rgb, b = texture(uScene, uv + e * vec2(1, -1)).rgb;
    vec3 c = texture(uScene, uv + e * vec2(-1, 1)).rgb, d = texture(uScene, uv + e).rgb;
    float wa = 1.0 / (1.0 + luma(a)), wb = 1.0 / (1.0 + luma(b)), wc = 1.0 / (1.0 + luma(c)), wd = 1.0 / (1.0 + luma(d));
    vec3 s = (a * wa + b * wb + c * wc + d * wd) / (wa + wb + wc + wd);
    s = max(s - texture(uBloom, uv).rgb * uB.x, 0.0);
    vec4 g = texture(uGlyphs, uv);
    s = s * (1.0 - sat(g.a)) + g.rgb;
    s = min(max(s, 0.0), vec3(48.0));
    float m = max(s.r, max(s.g, s.b)), k = clamp(m - uA.x + uA.y, 0.0, 2.0 * uA.y);
    k = k * k / (4.0 * uA.y + 1e-4);
    o = s * max(k, m - uA.x) / max(m, 1e-4);
}
