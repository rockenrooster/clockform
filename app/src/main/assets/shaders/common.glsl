// ClockForm scene-shader prelude. The engine compiles every theme fragment shader as:
//
//   #version 300 es
//   precision highp float;
//   precision highp int;
//   precision highp sampler2D;
//   #define QUALITY <0..3>        (Quality ordinal: LOW, MEDIUM, HIGH, ULTRA; the program is rebuilt when it changes)
//   <this file>
//   <the theme's .frag>
//
// The theme writes linear HDR colour (values above 1 bloom) to fragColor.a = 1. The engine then adds particles,
// bloom, tone mapping, vignette, grain and the theme cross-fade. All coordinates are render-target pixels with the
// origin bottom-left (gl_FragCoord convention); the render target may be smaller than the screen (render scale).
// The vertex stage passes vUv (0..1 across the target).

in vec2 vUv;
out vec4 fragColor;

uniform vec2  uRes;        // render-target size in pixels
uniform float uTime;       // seconds since the renderer started, continuous (pauses while the app is hidden)
uniform float uDt;         // seconds since the previous frame (clamped to 0..0.1)
uniform vec4  uClock;      // x hours 0..24, y minutes 0..60, z seconds 0..60: all fractional and smooth (z sweeps); w weekday 0..7 (Monday 0, fractional)
uniform vec4  uDay;        // x day of year 0..1, y daylight 0 (midnight) .. 1 (noon) as a cosine curve, z month 0..12, w reserved
uniform vec4  uModeW;      // smooth weights of CLOCK, ALARM, TIMER, STOPWATCH; sum to 1 (cross-fade during a mode change)
uniform float uModePos;    // continuous mode position 0..3 (follows the user's drag)
uniform vec4  uTimer;      // x fraction left 1..0 (smooth), y seconds left, z state 0 idle 1 running 2 paused 3 ringing, w urgency 0..1 over the last 10 s
uniform vec4  uStopwatch;  // x elapsed seconds, y running 0..1 (smoothed), z fraction of the current second 0..1, w seconds since the last lap (large = none)
uniform vec4  uAlarm;      // x hours until the next alarm (-1 = none), y ringing ramp 0..1, z seconds since ringing began, w reserved
uniform vec4  uTouch;      // xy last touch (pixels), z pressed 0..1 (smoothed), w seconds since the last touch down (large = none)
uniform vec4  uBurst;      // xy origin of the latest burst (pixels), z seconds since it, w strength (0 = none yet)
uniform float uBurstKind;  // BurstKind ordinal of the latest burst: 0 TAP 1 LAP 2 START 3 STOP 4 RESET 5 TIMER_SET 6 TIMER_COMPLETE 7 MILESTONE 8 ALARM_SET 9 ALARM_DISMISS 10 THEME_CHANGE 11 MODE_CHANGE
uniform float uEnergy;     // 0..1 global excitement: rises with bursts, ringing and a timer's last seconds; decays
uniform float uVeil;       // 0..1 an overlay panel is open: recede (darken, calm, defocus your own detail)
uniform float uMotion;     // 0..1 the motion setting (0 = reduced motion: no camera drift, shake or flashing)
uniform float uQuality;    // 0..3, same as QUALITY
uniform vec4  uHero;       // xy centre of the hero numerals (pixels), zw half extents (pixels)
uniform float uTextSpread; // pixels covered by the SDF ramp from 0.5 to 0 (or to 1): distance scale of uText
uniform sampler2D uText;   // text layer at target size: r primary SDF (0.5 = edge, > 0.5 inside), g secondary-text SDF,
                           // b per-glyph transition phase 0..1 (0 = settled), a per-glyph id 0..1 (varies per character)
uniform sampler2D uNoise;  // 256x256 RGBA8 tileable noise (r,g,b,a independent white noise; repeat, linear filter)
uniform sampler2D uPrev;   // the previous frame's scene output (this pass, before particles and bloom), for feedback effects

// ---- helpers --------------------------------------------------------------------------------------------------

#define PI  3.14159265359
#define TAU 6.28318530718

float sat(float x) { return clamp(x, 0.0, 1.0); }
vec3  sat(vec3 x)  { return clamp(x, 0.0, 1.0); }
mat2  rot(float a) { float c = cos(a), s = sin(a); return mat2(c, s, -s, c); }
float luma(vec3 c) { return dot(c, vec3(0.2126, 0.7152, 0.0722)); }

/** Pixel position centred on the screen, scaled so the shorter side spans -1..1. */
vec2 centered(vec2 fragPx) { return (fragPx - 0.5 * uRes) / (0.5 * min(uRes.x, uRes.y)); }
/** Pixel position relative to the hero numerals' centre, same scale as centered(). */
vec2 heroSpace(vec2 fragPx) { return (fragPx - uHero.xy) / (0.5 * min(uRes.x, uRes.y)); }

float hash11(float p) { p = fract(p * 0.1031); p *= p + 33.33; p *= p + p; return fract(p); }
float hash12(vec2 p) { vec3 p3 = fract(vec3(p.xyx) * 0.1031); p3 += dot(p3, p3.yzx + 33.33); return fract((p3.x + p3.y) * p3.z); }
vec2  hash22(vec2 p) { vec3 p3 = fract(vec3(p.xyx) * vec3(0.1031, 0.1030, 0.0973)); p3 += dot(p3, p3.yzx + 33.33); return fract((p3.xx + p3.yz) * p3.zy); }
vec3  hash33(vec3 p) { p = fract(p * vec3(0.1031, 0.1030, 0.0973)); p += dot(p, p.yxz + 33.33); return fract((p.xxy + p.yxx) * p.zyx); }

/** Smooth value noise from the noise texture (cheap). */
float tnoise(vec2 p) { return texture(uNoise, p / 256.0).r; }
float vnoise(vec2 p) {
    vec2 i = floor(p), f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash12(i), hash12(i + vec2(1, 0)), u.x), mix(hash12(i + vec2(0, 1)), hash12(i + vec2(1, 1)), u.x), u.y);
}
float vnoise3(vec3 p) {
    vec3 i = floor(p), f = fract(p);
    vec3 u = f * f * (3.0 - 2.0 * f);
    float n000 = hash12(i.xy + i.z * 57.0), n100 = hash12(i.xy + vec2(1, 0) + i.z * 57.0);
    float n010 = hash12(i.xy + vec2(0, 1) + i.z * 57.0), n110 = hash12(i.xy + vec2(1, 1) + i.z * 57.0);
    float n001 = hash12(i.xy + (i.z + 1.0) * 57.0), n101 = hash12(i.xy + vec2(1, 0) + (i.z + 1.0) * 57.0);
    float n011 = hash12(i.xy + vec2(0, 1) + (i.z + 1.0) * 57.0), n111 = hash12(i.xy + vec2(1, 1) + (i.z + 1.0) * 57.0);
    return mix(mix(mix(n000, n100, u.x), mix(n010, n110, u.x), u.y), mix(mix(n001, n101, u.x), mix(n011, n111, u.x), u.y), u.z);
}
float fbm(vec2 p, int octaves) {
    float a = 0.5, s = 0.0;
    for (int i = 0; i < 8; i++) { if (i >= octaves) break; s += a * vnoise(p); p = rot(0.5) * p * 2.03 + 17.1; a *= 0.5; }
    return s;
}

/** Text: signed distance in pixels to the primary numerals' edge (negative inside). */
float textDist(vec2 fragPx) { return (0.5 - texture(uText, fragPx / uRes).r) * 2.0 * uTextSpread; }
/** Text: signed distance in pixels to the secondary text (labels, date, splits). */
float textDist2(vec2 fragPx) { return (0.5 - texture(uText, fragPx / uRes).g) * 2.0 * uTextSpread; }
/** Text: the whole layer sample (see uText). */
vec4 textSample(vec2 fragPx) { return texture(uText, fragPx / uRes); }
/** Text: outward normal of the primary SDF (pixels), for bevels, refraction and lighting. */
vec2 textGrad(vec2 fragPx) {
    vec2 e = vec2(1.5, 0.0);
    return vec2(textDist(fragPx + e.xy) - textDist(fragPx - e.xy), textDist(fragPx + e.yx) - textDist(fragPx - e.yx)) / (2.0 * e.x);
}
/** Antialiased fill from a pixel distance. */
float fillAA(float distPx) { return sat(0.5 - distPx); }
