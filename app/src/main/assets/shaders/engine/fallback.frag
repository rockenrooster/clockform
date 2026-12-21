#version 300 es
// ClockForm engine: the themed loading scene, shown while a theme's program compiles (or if it fails to build).
// Tinted from the pending theme's palette: a deep tinted black (dark worlds) or a marble daylight base (light
// worlds), a slow breathing light behind the theme's real numerals, and soft drifting light. Standalone (does not
// include common.glsl) so it works even if the shared prelude is broken.
precision highp float;

in vec2 vUv;
out vec4 fragColor;

uniform vec2  uRes;
uniform float uTime;
uniform vec4  uModeW;
uniform vec4  uTimer;
uniform vec4  uAlarm;
uniform vec4  uTouch;
uniform float uEnergy;
uniform float uVeil;
uniform vec4  uHero;
uniform float uTextSpread;
uniform sampler2D uText;
uniform sampler2D uNoise;
uniform vec3  uBase;    // background base colour (linear)
uniform vec3  uAccent;  // theme accent (linear)
uniform vec3  uInk;     // numeral colour (linear)
uniform float uLight;   // 0 dark world, 1 daylight world

float blob(vec2 p, vec2 c, float r) { vec2 d = p - c; return exp(-dot(d, d) / (r * r)); }
float tn(vec2 p) { return texture(uNoise, p / 256.0).r; }
float fbm(vec2 p) { return 0.5 * tn(p) + 0.25 * tn(p * 2.03 + 17.0) + 0.125 * tn(p * 4.1 + 41.0) + 0.0625 * tn(p * 8.3 + 7.0); }

void main() {
    vec2 frag = gl_FragCoord.xy;
    float s = 0.5 * min(uRes.x, uRes.y);
    vec2 p = (frag - 0.5 * uRes) / s;
    vec2 hp = (frag - uHero.xy) / s;
    float t = uTime * (0.06 - 0.04 * uVeil);
    float breath = 0.5 + 0.5 * sin(uTime * 1.25);

    // ---- background ----
    // Dark worlds: the base deepening towards the bottom, with two slow accent glows drifting.
    vec3 dark = uBase * mix(0.55, 1.25, vUv.y);
    dark += uAccent * 0.05 * blob(p, vec2(0.9 * sin(t * 2.3), 0.7 * cos(t * 1.7)), 1.1);
    dark += uAccent * 0.035 * blob(p, vec2(0.8 * cos(t * 1.3 + 2.0), -0.6 + 0.4 * sin(t * 2.9)), 0.9);
    // Light worlds: polished marble, soft grey veins slowly breathing in the daylight.
    vec2 q = p * 1.6;
    float n = fbm(q * 9.0 + vec2(t * 3.0, 0.0));
    float vein = 1.0 - smoothstep(0.0, 0.08, abs(sin((q.x + q.y * 0.6) * 2.4 + n * 7.0)));
    vec3 lightBg = uBase * (0.92 + 0.08 * vUv.y) - vec3(0.10, 0.10, 0.11) * vein * 0.6 + uAccent * 0.02 * n;
    vec3 col = mix(dark, lightBg, uLight);

    // ---- breathing light behind the hero ----
    float heroR = max(uHero.z, uHero.w) / s;
    float halo = exp(-dot(hp, hp) / (heroR * heroR * 1.8 + 0.02));
    col += uAccent * halo * (0.25 + 0.55 * breath) * mix(0.9, 0.12, uLight);
    // Wake-up warmth with the alarm ramp; touch light.
    col += uAccent * uAlarm.y * exp(-max(vUv.y, 0.0) * 3.0) * 0.6;
    vec2 tp = (uTouch.xy - 0.5 * uRes) / s;
    col += uAccent * 0.25 * uTouch.z * blob(p, tp, 0.35) * mix(1.0, 0.3, uLight);

    // ---- numerals: the theme's own ink, luminous in the dark, crisp with a soft accent shadow in daylight ----
    vec4 tx = texture(uText, frag / uRes);
    float d = (0.5 - tx.r) * 2.0 * uTextSpread;
    float d2 = (0.5 - tx.g) * 2.0 * uTextSpread;
    float fill = clamp(0.5 - d, 0.0, 1.0);
    float fill2 = clamp(0.5 - d2, 0.0, 1.0);
    float glow = exp(-max(d, 0.0) / max(uTextSpread * 0.45, 1.0)) * (1.0 - fill);
    vec3 inkDark = uInk * (1.4 + 0.5 * breath + 1.0 * tx.b + 0.6 * uEnergy);
    vec3 inkLight = uInk * (0.9 + 0.2 * tx.b);
    col += uAccent * glow * mix(0.35 + 0.25 * breath, 0.06, uLight);
    col = mix(col, mix(inkDark, inkLight, uLight), fill);
    col = mix(col, mix(uInk * 1.1, uInk, uLight), fill2 * 0.85);

    // Timer: a thin arc of remaining time around the hero.
    float r = length(hp);
    float ang = fract(atan(hp.x, hp.y) / 6.28318530718 + 1.0);
    float ringR = heroR + 0.12;
    float ring = exp(-pow((r - ringR) * 90.0, 2.0)) * step(ang, uTimer.x) * uModeW.z;
    col += uAccent * ring * mix(1.5, 0.4, uLight) * (1.0 + 2.0 * uTimer.w);

    col *= 1.0 - 0.45 * uVeil;
    col += (tn(frag) - 0.5) * 0.004;
    fragColor = vec4(max(col, vec3(0.0)), 1.0);
}
