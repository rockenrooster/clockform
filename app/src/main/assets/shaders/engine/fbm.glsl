// The shared tileable noise texture.
//@frag
layout(location = 0) out vec4 o;
vec2 gr(vec2 i, float per, float s) { return normalize(hash2(mod(i, per) + s * 37.0) * 2.0 - 1.0 + 1e-4); }
float pn(vec2 p, float per, float s) {
    vec2 i = floor(p), f = fract(p), u = f * f * f * (f * (f * 6.0 - 15.0) + 10.0);
    return mix(mix(dot(gr(i, per, s), f), dot(gr(i + vec2(1, 0), per, s), f - vec2(1, 0)), u.x),
               mix(dot(gr(i + vec2(0, 1), per, s), f - vec2(0, 1)), dot(gr(i + vec2(1, 1), per, s), f - vec2(1, 1)), u.x), u.y);
}
float cells(vec2 p, float per, float s) {
    vec2 i = floor(p), f = fract(p); float m = 1.0;
    for (int y = -1; y <= 1; y++) for (int x = -1; x <= 1; x++) { vec2 g = vec2(x, y); vec2 r = g + hash2(mod(i + g, per) + s * 53.0) - f; m = min(m, dot(r, r)); }
    return 1.0 - sqrt(m);
}
void main() {
    vec2 uv = gl_FragCoord.xy / 512.0;
    float a = 0.0, b = 0.0, r = 0.0, c = 0.0, amp = 0.5, per = 4.0, w = 1.0;
    for (int i = 0; i < 6; i++) {
        a += amp * pn(uv * per, per, 1.0 + float(i));
        b += amp * pn(uv * per, per, 11.0 + float(i));
        float n = 1.0 - abs(pn(uv * per, per, 21.0 + float(i))) * 2.2; n = sat(n); n *= n * w; w = sat(n * 1.6); r += amp * n;
        if (i < 4) c += amp * cells(uv * per * 1.5, per * 1.5, 31.0 + float(i));
        amp *= 0.5; per *= 2.0;
    }
    o = vec4(a * 0.9 + 0.5, b * 0.9 + 0.5, r, c * 1.1 - 0.12);
}
