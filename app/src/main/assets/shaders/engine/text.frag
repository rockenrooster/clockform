#version 300 es
// ClockForm engine: writes one glyph into the text layer (MAX blended). Channel layout per common.glsl:
// r primary SDF, g secondary SDF, b transition phase, a glyph id. Atlas distances are rescaled so that the ramp
// from 0.5 to 0 always spans uTextSpread target pixels, whatever the glyph's size.
// A second output (engine-only "glint" target, never seen by themes) carries the light sweep after a digit change,
// the rollover flash and the ringing breath, inside the primary glyphs; the composite turns it into HDR light.
precision highp float;

uniform sampler2D uAtlas;
uniform vec2  uAtlasSize;
uniform float uTextSpread;
uniform float uTime;

in vec4 vUv;
flat in vec4 vA;
flat in vec4 vB;
flat in vec4 vClip;
in vec4 vC;

layout(location = 0) out vec4 o;
layout(location = 1) out vec4 oGlint;

float h12(vec2 p) { vec3 p3 = fract(vec3(p.xyx) * 0.1031); p3 += dot(p3, p3.yzx + 33.33); return fract((p3.x + p3.y) * p3.z); }
float vn(vec2 p) {
    vec2 i = floor(p), f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    return mix(mix(h12(i), h12(i + vec2(1.0, 0.0)), u.x), mix(h12(i + vec2(0.0, 1.0)), h12(i + vec2(1.0, 1.0)), u.x), u.y);
}

// Atlas SDF value -> target-normalised SDF value (0.5 = edge), fading to exactly 0 where the atlas ramp ends.
float toTarget(float v) {
    float dTarget = (0.5 - v) * 2.0 * vB.w * vA.x;
    return clamp(0.5 - dTarget / (2.0 * uTextSpread), 0.0, 1.0) * smoothstep(0.0, 0.1, v);
}

void main() {
    vec2 fc = gl_FragCoord.xy;
    // Soft window for rolling digits: fade (in the SDF value) over ~25% of the digit height inside a clip edge,
    // instead of a hard cut. Quad height from the derivative of the quad-local coordinate.
    float quadH = 1.0 / max(abs(dFdy(vC.w)), 1e-6);
    float feather = max(0.16 * min(vClip.w - vClip.y, quadH), 0.75);
    float edgeFade = 1.0;
    if (vClip.y > -1e5) edgeFade *= smoothstep(vClip.y, vClip.y + feather, fc.y);
    if (vClip.w < 1e5) edgeFade *= smoothstep(vClip.w, vClip.w - feather, fc.y);
    if (fc.x < vClip.x || fc.y < vClip.y || fc.x > vClip.z || fc.y > vClip.w) discard;

    int kind = int(vB.x + 0.5);
    float t = vB.y;
    vec2 local = vUv.xy * uAtlasSize;
    float v;
    float sweep = 0.0;
    if (kind == 4) {
        // Motion blur along the glyph's vertical axis (rolling reels): average 7 taps over t atlas pixels,
        // clamped to the glyph's own cell so neighbouring atlas cells never bleed in.
        float sum = 0.0;
        for (int i = 0; i < 7; i++) {
            float off = (float(i) / 6.0 - 0.5) * t;
            vec2 uv = vec2(vUv.x, clamp(vUv.y + off / uAtlasSize.y, vC.x, vC.y));
            sum += toTarget(texture(uAtlas, uv).r);
        }
        v = min(sum / 7.0 * 1.1, 1.0);
    } else {
        if (kind == 1) {
            // MORPH: the old glyph melts (erodes) as the new one condenses, always a union of two real glyph
            // shapes plus a soft union halo below the fill threshold. (A linear distance blend is never used: it
            // crosses 0.5 in L1 "diamonds" where strokes cross.)
            // Erosion ramps overlap around the middle (s 0.4..0.6) so even hairline strokes (r ~ 0.6) never leave
            // a frame with nothing filled; 0.5 erosion hides any stroke completely at the ends.
            float s = clamp(t, 0.0, 1.0);
            float a = toTarget(texture(uAtlas, vUv.xy).r);
            float b = toTarget(texture(uAtlas, vUv.zw).r);
            float eo = 0.5 * smoothstep(0.45, 0.95, s);
            float en = 0.5 * (1.0 - smoothstep(0.05, 0.55, s));
            float melt = max((a - eo) * (1.0 - smoothstep(0.85, 1.0, s)), (b - en) * smoothstep(0.0, 0.15, s));
            float glow = min(max(a, b), 0.44) * sin(3.14159265 * s);
            v = max(max(melt, 0.0), glow);
        } else if (kind == 3) {
            // GLITCH: horizontal slices jump sideways; each slice flips from old to new at its own moment.
            float k = 1.0 - clamp(t, 0.0, 1.0);
            float band = floor(local.y / 6.0);
            float fr = floor(uTime * 30.0);
            float h = h12(vec2(band + vA.w * 91.0, fr));
            float shift = (h - 0.5) * step(0.45, h12(vec2(band * 1.73, fr + 5.0))) * k * min(0.8 * vB.w, 14.0);
            bool useNew = h12(vec2(band * 0.37 + fr, 3.1 + vA.w * 17.0)) < clamp(t * 1.25 - 0.1, 0.0, 1.0);
            vec2 uv = (useNew ? vUv.zw : vUv.xy) + vec2(shift / uAtlasSize.x, 0.0);
            v = toTarget(texture(uAtlas, uv).r);
        } else {
            v = toTarget(texture(uAtlas, vUv.xy).r);
            if (kind == 2) {
                // DISSOLVE: noise anchored to the glyph erodes it (t = 1 gone).
                float n = 0.65 * vn(local * 0.09) + 0.35 * vn(local * 0.23 + 7.0);
                v = max((v - t * (0.28 + 0.55 * n)) * (1.0 - t * t * t), 0.0);
            }
        }
        // Light sweep: a diagonal band crossing the quad.
        float d = vC.z * 0.55 + (1.0 - vC.w) * 0.45;
        float x = (d - vC.x) / 0.09;
        sweep = exp(-x * x) * vC.y;
    }
    // Fade by erosion: strokes thin out, then the halo vanishes.
    float a = clamp(vB.z, 0.0, 1.0);
    v = max((v - (1.0 - a) * 0.2) * smoothstep(0.0, 0.5, a), 0.0);
    v *= edgeFade;

    float on = step(0.02, v);
    if (vA.y < 0.5) {
        // Primary: vA.y <= 0 carries the glow floor (rollover flash, ringing breath) as -vA.y.
        o = vec4(v, 0.0, vA.z * on, vA.w * on);
        float glint = max(sweep, max(-vA.y, 0.0)) * smoothstep(0.5, 0.62, v);
        oGlint = vec4(glint, 0.0, 0.0, 0.0);
    } else {
        o = vec4(0.0, v, 0.0, 0.0);
        oGlint = vec4(0.0);
    }
}
