#version 300 es
// ClockForm engine: bloom prefilter. Combines theme(s) + particles, downsamples to half resolution with a
// firefly-suppressing Karis average, then applies a soft-knee threshold.
precision highp float;

in vec2 vUv;
out vec4 o;

uniform vec2  uTexel;      // 1 / source (render target) size
uniform float uThreshold;
uniform float uKnee;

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

float luma(vec3 c) { return dot(c, vec3(0.2126, 0.7152, 0.0722)); }

void main() {
    vec3 a = sceneAt(vUv + uTexel * vec2(-1.0, -1.0));
    vec3 b = sceneAt(vUv + uTexel * vec2(1.0, -1.0));
    vec3 c = sceneAt(vUv + uTexel * vec2(-1.0, 1.0));
    vec3 d = sceneAt(vUv + uTexel * vec2(1.0, 1.0));
    float wa = 1.0 / (1.0 + luma(a)), wb = 1.0 / (1.0 + luma(b)), wc = 1.0 / (1.0 + luma(c)), wd = 1.0 / (1.0 + luma(d));
    vec3 col = (a * wa + b * wb + c * wc + d * wd) / (wa + wb + wc + wd);
    col = min(col, vec3(64.0));
    float br = max(col.r, max(col.g, col.b));
    float rq = clamp(br - uThreshold + uKnee, 0.0, 2.0 * uKnee);
    rq = rq * rq / (4.0 * uKnee + 1e-4);
    float contrib = max(rq, br - uThreshold) / max(br, 1e-4);
    o = vec4(col * contrib, 1.0);
}
