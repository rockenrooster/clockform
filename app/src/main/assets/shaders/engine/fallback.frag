#version 300 es
// ClockForm engine: the built-in scene shown while a theme compiles or when a theme fails to build.
// Standalone (does not include common.glsl) so it works even if the shared prelude is broken.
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

float blob(vec2 p, vec2 c, float r) { vec2 d = p - c; return exp(-dot(d, d) / (r * r)); }

void main() {
    vec2 frag = gl_FragCoord.xy;
    float s = 0.5 * min(uRes.x, uRes.y);
    vec2 p = (frag - 0.5 * uRes) / s;
    float t = uTime * (0.06 - 0.04 * uVeil);

    // Deep night gradient with slowly drifting coloured light.
    vec3 col = mix(vec3(0.010, 0.012, 0.030), vec3(0.030, 0.020, 0.055), vUv.y);
    vec3 tintA = mix(vec3(0.20, 0.10, 0.45), vec3(0.05, 0.30, 0.45), uModeW.y + uModeW.w);
    vec3 tintB = mix(vec3(0.45, 0.18, 0.12), vec3(0.10, 0.35, 0.25), uModeW.z);
    col += tintA * 0.35 * blob(p, vec2(0.9 * sin(t * 2.3), 0.7 * cos(t * 1.7)), 1.1);
    col += tintB * 0.30 * blob(p, vec2(0.8 * cos(t * 1.3 + 2.0), -0.6 + 0.4 * sin(t * 2.9)), 0.9);
    // Wake-up: a warm horizon rising with the alarm ramp.
    col += vec3(1.2, 0.55, 0.22) * uAlarm.y * exp(-max(vUv.y, 0.0) * 3.0) * 0.8;
    // Touch light.
    vec2 tp = (uTouch.xy - 0.5 * uRes) / s;
    col += vec3(0.25, 0.30, 0.45) * uTouch.z * blob(p, tp, 0.35);

    // Numerals: luminous glass with a soft halo.
    vec4 tx = texture(uText, frag / uRes);
    float d = (0.5 - tx.r) * 2.0 * uTextSpread;
    float d2 = (0.5 - tx.g) * 2.0 * uTextSpread;
    float fill = clamp(0.5 - d, 0.0, 1.0);
    float fill2 = clamp(0.5 - d2, 0.0, 1.0);
    float halo = exp(-max(d, 0.0) / max(uTextSpread * 0.45, 1.0));
    float inner = clamp(-d / max(uTextSpread * 0.25, 1.0), 0.0, 1.0);
    vec3 glass = mix(vec3(2.4, 2.2, 2.0), vec3(0.9, 0.95, 1.2), inner);
    glass *= 1.0 + 1.5 * tx.b + 0.8 * uEnergy;
    col = mix(col, glass, fill);
    col += vec3(0.35, 0.30, 0.55) * halo * (1.0 - fill) * (0.6 + 0.8 * uEnergy);
    col = mix(col, vec3(0.85, 0.85, 0.95), fill2 * 0.85);

    // Timer: a thin arc of remaining time around the hero.
    vec2 hp = (frag - uHero.xy) / s;
    float r = length(hp);
    float ang = fract(atan(hp.x, hp.y) / 6.28318530718 + 1.0);
    float ringR = max(uHero.z, uHero.w) / s + 0.12;
    float ring = exp(-pow((r - ringR) * 90.0, 2.0)) * step(ang, uTimer.x) * uModeW.z;
    col += vec3(1.5, 0.9, 0.5) * ring * (1.0 + 2.0 * uTimer.w);

    col *= 1.0 - 0.45 * uVeil;
    col += (texture(uNoise, frag / 256.0).r - 0.5) * 0.004;
    fragColor = vec4(max(col, vec3(0.0)), 1.0);
}
