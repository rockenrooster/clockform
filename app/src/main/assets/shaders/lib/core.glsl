// ClockForm: helpers.
#define PI 3.14159265359
#define TAU 6.28318530718
// Sprites declare what their two stages share once:  VARY vec2 vQ; flat VARY vec4 vB;
#ifdef VERTEX
#define VARY out
#else
#define VARY in
#endif
uniform sampler2D uNoise;   // 256 px white noise, 4 independent channels, repeat
uniform sampler2D uFbm;     // 512 px tileable: r, g cloud noise (mean 0.5), b ridged, a billowy cells; mips, repeat

float sat(float x) { return clamp(x, 0.0, 1.0); }
vec2 sat(vec2 x) { return clamp(x, 0.0, 1.0); }
vec3 sat(vec3 x) { return clamp(x, 0.0, 1.0); }
mat2 rot(float a) { float c = cos(a), s = sin(a); return mat2(c, s, -s, c); }
float luma(vec3 c) { return dot(c, vec3(0.2126, 0.7152, 0.0722)); }
vec3 hex(int c) { vec3 s = vec3((c >> 16) & 255, (c >> 8) & 255, c & 255) / 255.0; return mix(s / 12.92, pow((s + 0.055) / 1.055, vec3(2.4)), step(0.04045, s)); }
float remap(float x, float a, float b, float c, float d) { return c + (d - c) * sat((x - a) / (b - a)); }
float sq(float x) { return x * x; }

float hash1(float p) { p = fract(p * 0.1031); p *= p + 33.33; p *= p + p; return fract(p); }
float hash1(vec2 p) { vec3 q = fract(vec3(p.xyx) * 0.1031); q += dot(q, q.yzx + 33.33); return fract((q.x + q.y) * q.z); }
vec2 hash2(float p) { vec3 q = fract(vec3(p) * vec3(0.1031, 0.1030, 0.0973)); q += dot(q, q.yzx + 33.33); return fract((q.xx + q.yz) * q.zy); }
vec2 hash2(vec2 p) { vec3 q = fract(vec3(p.xyx) * vec3(0.1031, 0.1030, 0.0973)); q += dot(q, q.yzx + 33.33); return fract((q.xx + q.yz) * q.zy); }
vec3 hash3(float p) { vec3 q = fract(vec3(p) * vec3(0.1031, 0.1030, 0.0973)); q += dot(q, q.yzx + 33.33); return fract((q.xxy + q.yzz) * q.zyx); }
vec4 hash4(float p) { vec4 q = fract(vec4(p) * vec4(0.1031, 0.1030, 0.0973, 0.1099)); q += dot(q, q.wzxy + 33.33); return fract((q.xxyz + q.yzzw) * q.zywx); }

/** Value noise, 0..1. */
float vnoise(vec2 p) {
    vec2 i = floor(p), f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash1(i), hash1(i + vec2(1, 0)), f.x), mix(hash1(i + vec2(0, 1)), hash1(i + vec2(1, 1)), f.x), f.y);
}
/** Gradient noise, about -1..1. */
float gnoise(vec2 p) {
    vec2 i = floor(p), f = fract(p), u = f * f * f * (f * (f * 6.0 - 15.0) + 10.0);
    vec2 a = hash2(i) * 2.0 - 1.0, b = hash2(i + vec2(1, 0)) * 2.0 - 1.0, c = hash2(i + vec2(0, 1)) * 2.0 - 1.0, d = hash2(i + vec2(1, 1)) * 2.0 - 1.0;
    return mix(mix(dot(a, f), dot(b, f - vec2(1, 0)), u.x), mix(dot(c, f - vec2(0, 1)), dot(d, f - vec2(1, 1)), u.x), u.y);
}
float fbm(vec2 p, int n) {
    float a = 0.5, s = 0.0;
    for (int i = 0; i < n; i++) { s += a * gnoise(p); p = rot(0.6) * p * 2.02 + 19.7; a *= 0.5; }
    return s;
}
/** Even dither, for banding and ray steps. */
float ign(vec2 px) { return fract(52.9829189 * fract(dot(px, vec2(0.06711056, 0.00583715)))); }

float smin(float a, float b, float k) { float h = max(k - abs(a - b), 0.0) / k; return min(a, b) - h * h * k * 0.25; }
float smax(float a, float b, float k) { return -smin(-a, -b, k); }
float sdBox(vec2 p, vec2 b) { vec2 d = abs(p) - b; return length(max(d, 0.0)) + min(max(d.x, d.y), 0.0); }
float sdRound(vec2 p, vec2 b, float r) { return sdBox(p, b - r) - r; }
float sdSeg(vec2 p, vec2 a, vec2 b) { vec2 pa = p - a, ba = b - a; return length(pa - ba * sat(dot(pa, ba) / dot(ba, ba))); }
/** Edge coverage from a signed distance in px. */
float fill(float dPx) { return sat(0.5 - dPx); }
/** A line of width w px from a distance in px. */
float line(float dPx, float w) { return sat(0.5 + 0.5 * w - abs(dPx)); }

/** Specular term D*V*F of a GGX surface; f0 per channel. */
vec3 ggx(vec3 n, vec3 v, vec3 l, float rough, vec3 f0) {
    vec3 h = normalize(v + l);
    float nl = sat(dot(n, l)), nv = max(dot(n, v), 1e-3), nh = sat(dot(n, h)), vh = sat(dot(v, h));
    float a = rough * rough, a2 = a * a, d = nh * nh * (a2 - 1.0) + 1.0;
    float k = (rough + 1.0) * (rough + 1.0) * 0.125;
    float vis = 0.25 / ((nl * (1.0 - k) + k) * (nv * (1.0 - k) + k));
    float f = pow(1.0 - vh, 5.0);
    return (f0 + (1.0 - f0) * f) * (a2 / (PI * d * d) * vis * nl);
}
/** Colour of a hot body; t 0 dark red .. 1 white .. 1.5 blue-white (linear, not normalised for brightness). */
vec3 heat(float t) {
    return vec3(smoothstep(0.0, 0.45, t), smoothstep(0.22, 0.95, t) * 0.92, smoothstep(0.55, 1.35, t)) * (0.2 + 1.3 * t * t);
}
/** Spectrum, x 0 red .. 1 violet; sums to about white. */
vec3 spectrum(float x) {
    vec3 c = (x - vec3(0.18, 0.5, 0.82)) * vec3(3.2, 3.4, 3.4); c = 1.0 - c * c;
    return max(c, 0.0);
}
