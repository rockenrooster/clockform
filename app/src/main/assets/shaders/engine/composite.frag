#version 300 es
// ClockForm engine: final composite to the screen. Scene (+ cross-fade) + particles, chromatic aberration, bloom,
// veil defocus, exposure, ACES (Hill fit) tone mapping, saturation, shadow tint, vignette, sRGB encode, film grain
// and triangular dither.
precision highp float;

in vec2 vUv;
out vec4 o;

uniform sampler2D uBloom;      // accumulated bloom chain (mip 0), divide by its weight sum
uniform float uBloomNorm;      // 1 / sum of chain weights
uniform float uBloomStrength;
uniform float uExposure;
uniform float uCA;
uniform float uVignette;
uniform float uGrain;
uniform float uSaturation;
uniform vec3  uShadowTint;
uniform float uVeil;
uniform float uDefocus;
uniform float uFrame;
uniform vec2  uOutRes;

uniform sampler2D uSceneA;   // current theme pass output (HDR)
uniform sampler2D uSceneB;   // incoming theme during a cross-fade
uniform sampler2D uParticles; // premultiplied particles
uniform sampler2D uNoise;
uniform float uFade;         // < 0: no cross-fade; else 0..1 progress
uniform vec2  uFadeCenter;   // uv of the incoming hero
uniform float uAspect;       // width / height
uniform vec3  uFadeGlow;     // HDR colour of the light front
uniform sampler2D uGlint;    // engine glint target of the theme in front (R)
uniform vec3  uGlintColor;   // HDR colour of the glint
uniform float uGlintMul;     // multiplicative part of the glint (light themes: subtle specular)
uniform float uExpA;         // exposure of each theme, applied before the cross-fade mix
uniform float uExpB;
uniform float uExpP;         // exposure of particles and glint (blend of the two)

// Cross-fade: a noisy light front expands from the hero numerals and reveals the incoming world.
vec3 sceneAt(vec2 uv) {
    vec3 c = texture(uSceneA, uv).rgb * uExpA;
    if (uFade >= 0.0) {
        vec3 b = texture(uSceneB, uv).rgb * uExpB;
        vec2 q = uv * vec2(uAspect, 1.0);
        float n = texture(uNoise, q * (5.0 / 256.0)).r * 0.55
                + texture(uNoise, q * (13.0 / 256.0) + 0.37).g * 0.30
                + texture(uNoise, q * (31.0 / 256.0) + 0.71).b * 0.15;
        float field = length((uv - uFadeCenter) * vec2(uAspect, 1.0)) * 1.15 + n * 0.45;
        float e = uFade * uFade * (3.0 - 2.0 * uFade);
        float front = mix(-0.12, 1.75, e);
        float m = 1.0 - smoothstep(front - 0.035, front + 0.035, field);
        c = mix(c, b, m);
        float x = (field - front) / 0.05;
        c += uFadeGlow * exp(-x * x) * sin(3.14159265 * uFade) * 3.0;
    }
    // Engine glint inside the numerals (digit-change sweep, rollover flash, ringing breath): HDR, so it blooms.
    float gl = texture(uGlint, uv).r;
    c = c * (1.0 + gl * uGlintMul) + uGlintColor * (gl * uExpP);
    vec4 p = texture(uParticles, uv);
    return c * (1.0 - clamp(p.a, 0.0, 1.0)) + p.rgb * uExpP;
}

const mat3 ACES_IN = mat3(0.59719, 0.07600, 0.02840, 0.35458, 0.90834, 0.13383, 0.04823, 0.01566, 0.83777);
const mat3 ACES_OUT = mat3(1.60475, -0.10208, -0.00327, -0.53108, 1.10813, -0.07276, -0.07367, -0.00605, 1.07602);

vec3 aces(vec3 c) {
    c = ACES_IN * c;
    vec3 a = c * (c + 0.0245786) - 0.000090537;
    vec3 b = c * (0.983729 * c + 0.4329510) + 0.238081;
    return clamp(ACES_OUT * (a / b), 0.0, 1.0);
}

vec3 toSrgb(vec3 c) {
    c = clamp(c, 0.0, 1.0);
    return mix(c * 12.92, 1.055 * pow(c, vec3(1.0 / 2.4)) - 0.055, step(vec3(0.0031308), c));
}

void main() {
    vec2 uv = vUv;
    vec3 col;
    if (uCA > 0.001) {
        vec2 d = uv - 0.5;
        vec2 off = d * length(d) * uCA * 0.03;
        col = vec3(sceneAt(uv - off).r, sceneAt(uv).g, sceneAt(uv + off).b);
    } else {
        col = sceneAt(uv);
    }
    vec3 bl = texture(uBloom, uv).rgb * uBloomNorm;
    col += bl * uBloomStrength * (1.0 - uDefocus);
    col = mix(col, bl, uDefocus);
    col *= 1.0 - 0.4 * uVeil;

    vec2 vq = (uv - 0.5) * vec2(mix(1.0, uAspect, 0.5), 1.0);
    float vig = smoothstep(0.95, 0.2, length(vq) * 1.15);
    col *= mix(1.0, vig, uVignette);

    col = aces(max(col * uExposure, vec3(0.0)));
    float l = dot(col, vec3(0.2126, 0.7152, 0.0722));
    col = max(mix(vec3(l), col, uSaturation), vec3(0.0));
    col += uShadowTint * pow(1.0 - clamp(l, 0.0, 1.0), 4.0);

    vec3 s = toSrgb(col);
    vec2 fo = vec2(fract(uFrame * 0.6180339), fract(uFrame * 0.7548776)) * 256.0;
    vec4 n = texture(uNoise, (gl_FragCoord.xy + floor(fo)) / 256.0);
    s += (n.r - 0.5) * uGrain * mix(1.0, 0.45, l);
    s += (n.g + n.b - 1.0) / 255.0;
    o = vec4(s, 1.0);
}
