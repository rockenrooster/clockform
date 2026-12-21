// ABYSS: under the sea. Caustics on sand and glass, god rays from a rippling surface with Snell's window, depth fog
// with wavelength-dependent absorption (reds die first), bioluminescent jellies and plankton, marine snow, and
// liquid-glass numerals that refract the world behind them with dispersion.
//
// Modes (blended by uModeW, so every transition is a morph inside one world):
//   CLOCK      open water; light and tide follow the day (turquoise shallows at noon, indigo + bioluminescence at
//              night); a jelly orbits the minutes, a comb jelly with a luminous wake orbits the seconds.
//   ALARM      the deeper the further the next alarm; ringing is an ascent into the sunrise, surface breaking.
//   TIMER      the screen is a tank, the water level is the time left; urgency stirs it; completion blooms.
//   STOPWATCH  the deep, a sonar sweep: a ring every second, a ping wave on laps.

#if QUALITY == 0
#define CAUSTIC_IT 3
#define RAY_STEPS 0
#define SNOW_LAYERS 1
#define PLANK_LAYERS 1
#define JELLIES 1
#define TENTACLES 4
#define BUBBLE_LAYERS 1
#define DISPERSION 0
#define FLOOR_OCT 2
#elif QUALITY == 1
#define CAUSTIC_IT 4
#define RAY_STEPS 6
#define SNOW_LAYERS 2
#define PLANK_LAYERS 1
#define JELLIES 2
#define TENTACLES 5
#define BUBBLE_LAYERS 1
#define DISPERSION 0
#define FLOOR_OCT 3
#elif QUALITY == 2
#define CAUSTIC_IT 5
#define RAY_STEPS 10
#define SNOW_LAYERS 3
#define PLANK_LAYERS 2
#define JELLIES 3
#define TENTACLES 7
#define BUBBLE_LAYERS 2
#define DISPERSION 1
#define FLOOR_OCT 4
#else
#define CAUSTIC_IT 5
#define RAY_STEPS 16
#define SNOW_LAYERS 4
#define PLANK_LAYERS 3
#define JELLIES 4
#define TENTACLES 9
#define BUBBLE_LAYERS 3
#define DISPERSION 1
#define FLOOR_OCT 4
#endif

// ---- per-frame state (assigned once in main) -------------------------------------------------------------------
vec4  gW;          // normalised mode weights
vec2  gExt;        // half extents of the target in centered() units
float gPx;         // one pixel in centered() units
float gT;          // time
float gMot;        // motion setting
float gVeil;
vec2  gHero, gHeroH;
float gSurfY;      // screen y of the water surface (centered units; may be far off-screen)
float gMPU;        // metres of water per screen unit
vec3  gK;          // absorption per metre
vec3  gSun;        // light entering at the surface (linear HDR)
vec3  gNight;      // ambient floor of the deep
vec3  gBioCol;
float gBio;        // bioluminescence amount
float gUrg;        // timer urgency (weighted)
float gWaveAmp;
float gFloorY;
vec2  gSrc;        // where the god rays come from
vec2  gSunPos;     // the sun in the sky above the surface
float gSkyDay, gDawn, gAirW;
float gWin;        // Snell's window visibility
float gWallC;      // caustics on the background (tank wall / near surface)
float gRayK;
float gPan;        // parallax from the mode drag
float gAnchor;     // vertical world offset while ascending (alarm)
float gSurge;      // timer completion
vec2  gTouchP, gBurstP;
float gTouchT, gBurstT;
float gBurstComp;  // 1 when the latest burst is TIMER_COMPLETE
vec4  gJ[JELLIES];  // xy centre, z size, w visibility
vec4  gJC[JELLIES]; // rgb glow, a phase
// written by the full scene evaluation of this pixel
vec3  gLastDown, gLastWater;
float gLastShaft, gLastSonar, gLastYs;

float sq(float x) { return x * x; }
vec3  sq(vec3 x)  { return x * x; }
float n1(float x) { float i = floor(x), f = fract(x); return mix(hash11(i), hash11(i + 1.0), f * f * (3.0 - 2.0 * f)); }
vec4  txt(vec2 px) { return textureLod(uText, px / uRes, 0.0); }
vec2  toPx(vec2 p) { return p / gPx + 0.5 * uRes; }

// Water caustics (after Dave Hoskins' tileable caustic, rewritten without the division singularities and with a
// baseline that keeps the brightness independent of the iteration count). Returns ~0.05..1.6, bright webs.
float cst(vec2 uv, float t) {
    vec2 p = uv * TAU;
    vec2 i = p;
    float c = 0.0;
    for (int n = 0; n < CAUSTIC_IT; n++) {
        float tt = t * (1.0 - 3.5 / float(n + 1));
        i = p + vec2(cos(tt - i.x) + sin(tt + i.y), sin(tt - i.y) + cos(tt + i.x));
        float s = sin(i.x + tt), co = cos(i.y + tt);
        c += abs(s * co) / (1.25 * sqrt(s * s + co * co) + 1e-4);
    }
    c = 0.2 + c / float(CAUSTIC_IT);
    c = 1.17 - pow(c, 1.4);
    return pow(abs(c), 8.0);
}
vec3 cstV(vec2 uv, float t) {
#if QUALITY >= 3
    return vec3(cst(uv + vec2(0.011, 0.006), t), cst(uv, t), cst(uv - vec2(0.011, 0.006), t));
#else
    return vec3(cst(uv, t));
#endif
}

/** Height of the water surface above gSurfY at x: swell, chop, urgency slosh, touch ripples, wall meniscus. */
float surfWave(float x) {
    float h = sin(x * 2.3 + gT * 1.1) * 0.55 + sin(x * 5.7 - gT * 1.9 + 1.3) * 0.3 + sin(x * 12.1 + gT * 3.3 + 0.7) * 0.15;
    h *= gWaveAmp;
    h += gUrg * 0.035 * sin(gT * 2.6) * (x / gExt.x) * mix(0.3, 1.0, gMot);
    float dx = abs(x - gTouchP.x);
    float fr = gTouchT * 0.8;
    h += 0.018 * sin((dx - fr) * 28.0) * exp(-gTouchT * 1.4) * exp(-sq((dx - fr) / 0.25)) * exp(-abs(gTouchP.y - gSurfY) * 2.0);
    h += gW.z * 0.022 * exp(-(gExt.x - abs(x)) * 28.0);
    return h;
}

/** God-ray shafts: 1D noise in the angular coordinate around the light source, AA-faded by its footprint. */
float shafts(vec2 p) {
    float den = max(gSrc.y - p.y, 0.05);
    float a = (p.x - gSrc.x) / den;
    float da = (1.0 + abs(a)) / den * gPx;
    float n = n1(a * 13.0 + gT * 0.11) * 0.6 + n1(a * 31.0 - gT * 0.17 + 7.3) * 0.4;
    n = mix(n, 0.5, sat(da * 31.0));
    float s = smoothstep(0.42, 0.9, n);
    return s * (0.7 + 0.3 * n1(a * 5.0 + gT * 0.6));
}

/** Screen-space volumetric shadow of the glass numerals in the god rays (they block a little and focus at edges). */
float textShadow(vec2 p) {
#if RAY_STEPS > 0
    if (p.y > gHero.y + gHeroH.y + 0.05 || p.y < gHero.y - gHeroH.y - 0.9 || abs(p.x - gHero.x) > gHeroH.x + 0.5) return 1.0;
    vec2 dir = normalize(gSrc - p);
    float stp = 0.85 / float(RAY_STEPS);
    float j = hash12(gl_FragCoord.xy);
    float acc = 0.0;
    for (int i = 0; i < RAY_STEPS; i++) {
        float s = txt(toPx(p + dir * stp * (float(i) + j))).r;
        acc += 1.0 - 0.55 * smoothstep(0.46, 0.56, s) + 0.6 * exp(-sq((s - 0.5) * 14.0));
    }
    return acc / float(RAY_STEPS);
#else
    return 1.0;
#endif
}

/** Snell's window: the sky compressed into a rippling disc overhead, rainbow-fringed at its rim. */
vec3 snell(vec2 p, float Dp) {
    // wider than the screen and dipping only ~0.35 units in: a soft rippled ceiling of light, never a clipped disc
    float Rw = gExt.x * 1.7 + 0.4;
    vec2 q = p - vec2(gSrc.x * 0.15, gExt.y + Rw - 0.35);
    float r = length(q);
    float ang = atan(q.x, -q.y);
    float en = (n1(ang * 9.0 + gT * 0.33) - 0.5) * 0.05 + (n1(ang * 23.0 - gT * 0.9 + 3.0) - 0.5) * 0.02;
    vec3 re = vec3(Rw + en) + vec3(-0.006, 0.0, 0.006);
    vec3 ins = smoothstep(re + 0.06, re - 0.12, vec3(r));
    float rip = 0.75 + 0.5 * vnoise(q * 5.0 + vec2(gT * 0.5, -gT * 0.4));
    vec3 ring = exp(-sq((vec3(r) - re) / 0.06)) * mix(vec3(1.0), vec3(0.9, 1.0, 1.1), 0.5);
    vec3 sky = mix(vec3(0.55, 0.75, 1.0), vec3(1.0, 0.7, 0.45), gDawn * 0.7);
    return (ins * rip * 0.45 + ring * 0.3) * sky * luma(gSun) * 0.55 * exp(-gK * Dp * 0.8) * gWin;
}

/** What lies above the surface: the sky (clock, alarm sunrise) or the dark air of the tank (timer). */
vec3 skyAbove(vec2 p, float ys) {
    float h = sat((p.y - ys) / 1.4);
    vec3 night = mix(vec3(0.015, 0.02, 0.05), vec3(0.003, 0.004, 0.012), h);
    vec3 day = mix(vec3(0.85, 0.95, 1.05), vec3(0.22, 0.45, 0.95), pow(h, 0.6)) * 1.4;
    vec3 dawn = mix(vec3(1.6, 0.65, 0.30), vec3(0.18, 0.20, 0.48), pow(h, 0.5));
    vec3 c = night + day * gSkyDay + dawn * gDawn * (1.0 - 0.6 * gSkyDay);
    float sd = length(p - gSunPos);
    float up = smoothstep(-0.05, 0.05, gSunPos.y - ys) * (gDawn + gSkyDay);
    c += (vec3(14.0, 9.0, 5.0) * sat((0.068 - sd) / 0.008 + 0.5) + vec3(1.6, 0.8, 0.4) * exp(-sd * 6.0) + vec3(0.5, 0.3, 0.2) * exp(-sd * 1.6)) * up;
    vec3 air = vec3(0.010, 0.016, 0.024) + vec3(0.8, 0.9, 1.0) * 0.18 * exp(-(gExt.y - p.y) * 3.0)
             + vec3(0.5, 0.7, 0.8) * 0.12 * exp(-abs(abs(p.x) - (gExt.x - 0.035)) / (gPx * 1.5));
    return mix(c, air, gAirW);
}

/** Sonar: a ring every second, a rotating sweep (one turn a minute), a ping wave on laps. a = how lit things are. */
vec4 sonar(vec2 p) {
    vec2 q = p - gHero;
    float d = length(q);
    float run = 0.3 + 0.7 * uStopwatch.y;
    float rings = 0.0, lit = 0.0;
    for (int k = 0; k < 3; k++) {
        float age = uStopwatch.z + float(k);
        float r = age * 0.75;
        float fade = sq(1.0 - age / 3.0);
        rings += (exp(-sq((d - r) / 0.012)) + (d < r ? exp(-(r - d) * 7.0) * 0.22 : 0.0)) * fade;
        lit += exp(-sq((d - r) / 0.08)) * fade;
    }
    float delta = mod(TAU * fract(uStopwatch.x / 60.0) - atan(q.x, q.y), TAU);
    float beam = exp(-delta * 3.5) * smoothstep(0.0, 0.2, d) * exp(-d * 0.4);
    float pw = min(uStopwatch.w, 100.0);
    float pr = pw * 1.6;
    float ping = exp(-sq((d - pr) / 0.035)) * exp(-pw * 0.9);
    lit += exp(-sq((d - pr) / 0.15)) * exp(-pw * 0.9) * 2.0;
    vec3 c = vec3(0.25, 1.0, 0.78) * (rings * 0.35 * run + beam * 0.12 + ping * 3.0 * mix(0.4, 1.0, gMot));
    return vec4(c, lit * run + beam * 0.6) * gW.w;
}

/** Light of the latest burst travelling through the water; TIMER_COMPLETE is a wide bioluminescent bloom wave. */
vec3 burstLight(vec2 p) {
    if (uBurst.w <= 0.0) return vec3(0.0);
    float d = length(p - gBurstP);
    float spd = mix(1.3, 0.9, gBurstComp), wd = mix(0.05, 0.22, gBurstComp);
    float fr = exp(-sq((d - gBurstT * spd) / wd)) * exp(-gBurstT * mix(1.8, 0.55, gBurstComp)) * uBurst.w;
    vec3 c = mix(gBioCol, vec3(0.6, 0.35, 1.4), gBurstComp * sat(d * 0.5));
    return c * fr * mix(0.45, 1.4, gBurstComp) * mix(0.35, 1.0, gMot);
}

/** Sand, rocks and their caustics, in perspective, fogged per channel with distance. */
vec3 floorShade(vec2 p, float fy, float Dfl, vec3 water, float sonarLit) {
    float Z = 0.5 / (fy + 0.035);
    float foot = max(0.5 / sq(fy + 0.035), Z) * gPx;    // ground footprint of one pixel
    vec2 g = vec2(p.x * Z + gPan, Z);
    float rip = 0.5 + 0.5 * sin(g.y * 7.0 + g.x * 1.3 + vnoise(g * 1.3) * 4.0);
    rip = mix(rip, 0.5, sat(foot * 10.0));
    float rocks = smoothstep(0.52, 0.68, fbm(g * 0.55 + 3.1, FLOOR_OCT));
    vec3 alb = mix(vec3(0.62, 0.56, 0.44) * (0.82 + 0.18 * rip), vec3(0.20, 0.22, 0.22), rocks);
    alb *= 1.0 - 0.2 * hash12(floor(g * 40.0)) * sat(1.0 - foot * 30.0);
    float wet = smoothstep(-0.05, 0.3, Dfl);
    vec3 down = gSun * exp(-gK * max(Dfl, 0.0));
    vec3 cs = mix(vec3(0.35), cstV(g * 0.8, gT * 0.35), sat(1.0 - foot * 4.0));
    vec3 light = down * (0.30 + 1.5 * cs * wet * (1.0 - 0.5 * gVeil)) * mix(0.35, 1.0, wet) + gNight * 4.0;
    vec3 c = alb * light * 0.35 * (1.0 - 0.4 * rocks * (1.0 - rip));
    c += vec3(0.25, 1.0, 0.78) * sonarLit * 0.06 * (0.5 + alb);
    vec3 T = exp(-(gK * 1.2 + 0.04) * Z * 2.5 * (1.0 + gVeil * 1.5) * wet);
    return c * T + water * 0.8 * (1.0 - T);
}

/** A jellyfish: translucent pulsing bell, glowing gonads and margin, swaying tentacles and frilled oral arms. */
vec4 jelly(vec2 p, vec4 J, vec4 C, vec3 light, float sonarLit) {
    vec2 q = (p - J.xy) / J.z;
    if (J.w < 0.002 || abs(q.x) > 2.2 || q.y > 2.0 || q.y < -4.4) return vec4(0.0);
    float ph = C.a;
    q = rot(sin(gT * 0.31 + ph) * 0.16 * gMot) * q;
    float pulse = 0.5 + 0.5 * sin(gT * 1.7 + ph);
    float bw = 1.0 - 0.17 * pulse, bh = 0.70 + 0.14 * pulse;
    float aa = gPx / J.z * 1.2;
    float rE = length(vec2(q.x / bw, q.y / bh));
    float rim = -0.10 - 0.07 * pulse + 0.035 * cos(q.x / bw * 15.0 + ph);
    float inBell = sat((1.0 - rE) / (aa * 1.5) + 0.5) * sat((q.y - rim) / aa + 0.5);
    float shell = inBell * (0.18 + 0.82 * pow(sat(rE), 5.0));
    vec2 gq = vec2(q.x / bw, (q.y - 0.18) / bh);
    float gr = length(gq * vec2(1.0, 1.7));
    float gon = exp(-sq((gr - 0.36) / 0.08)) * (0.55 + 0.45 * cos(atan(gq.y, gq.x) * 4.0 + ph)) * inBell;
    float mrg = exp(-sq((q.y - rim) / 0.05)) * smoothstep(1.02, 0.8, abs(q.x) / bw);
    float ten = 0.0, tglow = 0.0;
    float yy = rim - q.y;
    if (yy > -0.05) {
        float sw = 0.35 + 0.65 * gMot;
        for (int i = 0; i < TENTACLES; i++) {
            float fi = float(i) / float(TENTACLES - 1);
            float L = 2.6 + 1.2 * hash11(fi * 13.1 + ph);
            float sway = (sin(yy * 2.1 - gT * 1.4 + ph + fi * 5.0) * 0.11 * yy + 0.04 * yy * yy * sin(gT * 0.4 + ph)) * sw;
            float dx = q.x - (fi - 0.5) * 1.75 * bw * (1.0 - 0.12 * min(yy, 2.0)) - sway;
            float along = sat(yy / L);
            float w = 0.03 * (1.0 - along) + 0.006;
            float vis = (1.0 - along) * smoothstep(-0.05, 0.05, yy);
            ten += sat((w - abs(dx)) / aa + 0.5) * vis;
            tglow += exp(-abs(dx) / 0.09) * vis;
        }
        for (int k = 0; k < 2; k++) {
            float s = float(k) * 2.0 - 1.0;
            float ax = s * (0.10 + 0.05 * yy) + 0.09 * sin(yy * 4.5 - gT * 1.1 + ph + s) * sw;
            float wa = (0.10 + 0.05 * sin(yy * 28.0 + s * 3.0)) * (1.0 - sat(yy / 1.7));
            ten += sat((wa - abs(q.x - ax)) / aa + 0.5) * 0.55 * smoothstep(1.7, 1.2, yy) * smoothstep(-0.05, 0.1, yy);
        }
    }
    float halo = exp(-length(q * vec2(0.9, 1.1) - vec2(0.0, 0.1)) * 1.7);
    float glow = gBio + sonarLit * 0.8;
    vec3 emit = C.rgb * (gon * 1.4 + mrg * 1.1 + shell * 0.3 + ten * 0.45 + tglow * 0.05 + halo * 0.10) * glow;
    vec3 lit = light * (shell * 0.55 + ten * 0.25 + gon * 0.2);
    float a = sat(shell * 0.55 + ten * 0.45 + gon * 0.25) * 0.65;
    return vec4(emit + lit, a) * J.w;
}

/** Clock dial inside the water: faint hour plankton, a comb jelly riding the seconds with a luminous wake. */
vec3 clockOrbit(vec2 p) {
    vec2 R = vec2(min(gHeroH.x + 0.12, gExt.x - 0.07), gHeroH.y + 0.2);
    vec2 q = (p - gHero) / R;
    float r = length(q);
    float ang = atan(q.x, q.y);
    float aS = TAU * uClock.z / 60.0;
    float line = exp(-sq(abs(r - 1.0) * min(R.x, R.y) / (gPx * 1.2 + 0.0015)));
    float trail = exp(-mod(aS - ang, TAU) * 2.2) * line;
    float seg = TAU / 12.0;
    float k = floor(ang / seg + 0.5);
    float dm = length((q - vec2(sin(k * seg), cos(k * seg))) * R);
    float marks = exp(-sq(dm / 0.008)) * (abs(k) < 0.5 ? 1.6 : 0.8);
    vec2 oq = p - (gHero + vec2(sin(aS), cos(aS)) * R);
    float od = length(oq);
    float body = sat((0.02 - od) / gPx + 0.5);
    vec3 irid = 0.55 + 0.45 * cos(TAU * (vec3(0.0, 0.33, 0.67) + oq.y * 40.0 + oq.x * 25.0 - gT * 1.5));
    vec3 c = gBioCol * (trail * 0.55 + line * 0.03 + marks * 0.25 + exp(-od / 0.03) * 0.5)
           + irid * body * 0.9 + vec3(1.2, 1.5, 1.6) * exp(-sq(od / 0.006)) * 1.5;
    return c * (0.6 + 0.4 * gBio) * (1.0 - 0.5 * gVeil);
}

/** The whole environment behind the numerals. full = the pixel's own evaluation (also records lighting). */
vec3 env(vec2 p, bool full) {
    float ys = gSurfY + surfWave(p.x);
    float dy = p.y - ys;
    float D = -dy * gMPU;
    float Dp = max(D, 0.0);
    vec3 down = gSun * exp(-gK * Dp);
    vec3 water = down * vec3(0.055, 0.23, 0.21) + gNight;
    water *= 0.86 + 0.28 * vnoise(p * 1.6 + vec2(gT * 0.031, gT * 0.013));

    float sh = shafts(p) * exp(-Dp * 0.075) * smoothstep(0.0, 0.7, D) * gRayK * (1.0 - 0.6 * gVeil);
    float shadow = full ? textShadow(p) : 1.0;
    water *= mix(1.0, shadow, 0.3);
    water += down * sh * shadow * 0.085;
    water += burstLight(p) + gBioCol * 0.10 * gSurge;
    vec3 col = water;

    if (gWin > 0.001 && p.y > gExt.y - 0.6) col += snell(p, Dp);
    if (gWallC > 0.01 && D > 0.0)
        col += down * cstV(p * vec2(0.9, 1.2) + vec2(gT * 0.01, 0.0), gT * 0.35) * 0.075 * gWallC * exp(-Dp * 0.22) * (1.0 - 0.5 * gVeil);

    vec4 so = vec4(0.0);
    if (gW.w > 0.001) { so = sonar(p); col += so.rgb; }

    // far reef silhouette, then the floor
    float rY = gFloorY + 0.06 + 0.17 * (vnoise(vec2(p.x * 1.3 + gPan * 0.35 + 3.0, 1.7)) * 0.7 + vnoise(vec2(p.x * 3.7 + gPan * 0.35, 5.3)) * 0.3);
    if (p.y < rY + gPx * 2.0) {
        float rc = sat((rY - p.y) / gPx * 0.5 + 0.5) * (1.0 - gW.z) * smoothstep(gFloorY - 0.10, gFloorY + 0.01, p.y);
        vec3 ridge = water * 0.5 + down * 0.02 * exp(-(rY - p.y) / 0.012) + vec3(0.25, 1.0, 0.78) * so.a * 0.03;
        col = mix(col, ridge, rc);
    }
    float fy = gFloorY - p.y;
    if (fy > 0.0) {
        float Dfl = (ys - gFloorY) * gMPU + 0.8;
        col = mix(col, floorShade(p, fy, Dfl, water, so.a), smoothstep(0.0, 0.02, fy));
    }

    vec3 jl = down * 0.5 + gNight;
    for (int i = 0; i < JELLIES; i++) {
        vec4 j = jelly(p, gJ[i], gJC[i], jl, so.a);
        col = col * (1.0 - j.a * 0.4) + j.rgb;
    }
    if (gW.x > 0.001) col += clockOrbit(p) * gW.x;

    if (dy > -0.35) {
        float above = sat(dy / (gPx * 1.5) + 0.5);
        col = mix(col, skyAbove(p, ys), above);
        float glint = 1.0 + 3.0 * exp(-abs(p.x - gSunPos.x) * 3.0) * gDawn;
        // soft silver meniscus (2-3 px, below bloom so the engine's chromatic aberration can't fringe it)
        col += exp(-sq(dy / (gPx * 2.4))) * (gSun * 0.16 + vec3(0.06, 0.11, 0.13)) * glint;
        col += (1.0 - above) * exp(min(dy, 0.0) / 0.045) * gSun * (0.05 + 0.05 * n1(p.x * 31.0 + gT * 2.3)) * (1.0 - 0.5 * gAirW);
    }
    if (full) { gLastDown = down; gLastWater = water; gLastShaft = sh * shadow; gLastSonar = so.a; gLastYs = ys; }
    return col;
}

// ---- foreground volume: marine snow, plankton, bubbles ---------------------------------------------------------

/** Marine snow: layers of drifting motes, sparkling in the shafts; the nearest layer is defocused bokeh. */
vec3 snow(vec2 p, int from, int to) {
    vec3 acc = vec3(0.0);
    vec3 light = gLastDown * (0.05 + 0.9 * gLastShaft) + gNight * 6.0;
    for (int L = 0; L < SNOW_LAYERS; L++) {
        if (L < from || L >= to) continue;
        float fl = float(L);
        float near = (SNOW_LAYERS > 2 && L == SNOW_LAYERS - 1) ? 1.0 : 0.0;
        float sc = mix(16.0 - fl * 3.5, 3.2, near);
        vec2 drift = vec2(gT * 0.010 * (1.0 + fl * 0.5) + sin(gT * 0.3 + fl) * 0.03 * gMot + gPan * (0.3 + 0.25 * fl)
                          + sin(gT * 1.9 + fl * 2.0) * 0.08 * gUrg,
                          -gT * 0.012 * (1.0 + fl * 0.5) - gAnchor * (0.6 + 0.3 * fl));
        vec2 q = (p + drift) * sc + fl * 17.3;
        vec2 id = floor(q), f = fract(q) - 0.5;
        vec3 h = hash33(vec3(id, fl + 3.0));
        vec2 o = (h.xy - 0.5) * 0.6;
        float d = length(f - o);
        float aa = gPx * sc * (1.0 + 2.0 * gVeil);
        float rad = mix(0.03 + 0.05 * h.z, 0.22, near);
        float m;
        if (near > 0.5) m = sat((rad - d) / (rad * 0.25) + 0.5) * (0.55 + 0.45 * smoothstep(rad * 0.4, rad, d)) * 0.25;
        else m = exp(-sq(d / max(rad, aa))) * min(1.0, sq(rad / aa));
        acc += light * m * step(0.5, h.x) * (0.6 + 0.8 * h.y) + vec3(0.25, 1.0, 0.78) * m * gLastSonar * 0.5;
    }
    return acc * (1.0 - 0.5 * gVeil);
}

/** How strongly the water at m is disturbed (touch, bursts, sonar, urgency): plankton flare with it. */
float disturb(vec2 m) {
    float r = length(m - gTouchP);
    float s = exp(-gTouchT * 1.1) * exp(-sq((r - gTouchT * 0.75) / 0.12)) * 1.5 + uTouch.z * exp(-r * r / 0.03) * 1.5;
    if (uBurst.w > 0.0) {
        float rb = length(m - gBurstP);
        s += exp(-gBurstT * mix(0.8, 0.45, gBurstComp)) * exp(-sq((rb - gBurstT * 1.0) / mix(0.2, 0.35, gBurstComp))) * uBurst.w * mix(1.0, 2.5, gBurstComp);
    }
    float dh = length(m - gHero);
    s += exp(-sq((dh - uStopwatch.z * 0.75) / 0.06)) * gW.w * (0.3 + 0.9 * uStopwatch.y);
    float pw = min(uStopwatch.w, 100.0);
    s += exp(-sq((dh - pw * 1.6) / 0.12)) * exp(-pw * 0.9) * 2.0 * gW.w;
    return s + gSurge * 1.5 + gUrg * 0.4 + uEnergy * 0.2;
}

/** Bioluminescent plankton: dim points that flare cyan-violet when disturbed, and twinkle on their own. */
vec3 plankton(vec2 p) {
    vec3 acc = vec3(0.0);
    for (int L = 0; L < PLANK_LAYERS; L++) {
        float fl = float(L);
        float sc = 7.0 + fl * 3.0;
        vec2 drift = vec2(gT * 0.013 * (1.0 + fl * 0.4) + gPan * (0.4 + fl * 0.2), gT * 0.02 - gAnchor * (0.7 + 0.2 * fl));
        vec2 q = (p + drift) * sc + fl * 13.7;
        vec2 id = floor(q), f = fract(q) - 0.5;
        vec3 h = hash33(vec3(id, fl + 11.0));
        vec2 o = (h.xy - 0.5) * 0.5 + 0.08 * vec2(sin(gT * 7.0 + h.x * TAU), cos(gT * 6.3 + h.y * TAU)) * (gUrg + 0.3 * uEnergy) * gMot;
        vec2 mp = (id + 0.5 + o - fl * 13.7) / sc - drift;
        float d = length(f - o) / sc;
        float tw = pow(sat(sin(gT * (0.7 + h.x) + h.y * 40.0)), 24.0) * gMot;
        float flare = gBio * (0.08 + 0.9 * tw) + disturb(mp) * mix(0.35, 1.0, gMot);
        // radii capped to the cell (the mote sits >= 0.25 cell from its edges) so no glow is ever cut into squares
        float core = min(gPx * (1.2 + fl * 0.6) * (1.0 + 2.0 * gVeil) + 0.002, 0.035 / sc);
        float g = exp(-sq(d / core)) * 2.0 + exp(-sq(d / min(core * 3.0, 0.08 / sc))) * 0.3;
        acc += mix(gBioCol, vec3(0.45, 0.4, 1.4), h.x * h.x) * g * flare * step(0.45, h.z);
    }
    return acc * (1.0 - 0.5 * gVeil);
}

vec3 bubble(vec2 dv, float rad, vec3 light) {
    float r = length(dv) / rad;
    float body = sat((1.0 - r) / (gPx / rad * 1.2) + 0.5);
    float hl = exp(-sq(length(dv / rad - vec2(-0.35, 0.42)) / 0.2));
    return (body * smoothstep(0.55, 1.0, r) * 0.5 + hl * 1.6 * body) * light;
}

/** Tank aerator column, and the bubble surge of a timer's completion. */
vec3 bubbles(vec2 p) {
    vec3 acc = vec3(0.0);
    vec3 light = gLastDown * 0.35 + vec3(0.05, 0.08, 0.1);
    if (gW.z > 0.01) {
        float x0 = -0.62 * gExt.x;
        if (abs(p.x - x0) < 0.08 && p.y < gLastYs && p.y > gFloorY - 0.2) {
            float cy = (p.y - gT * 0.42) * 8.0;
            float h = hash11(floor(cy) * 1.37 + 3.1);
            float bx = x0 + (h - 0.5) * 0.035 + sin(gT * 3.1 + h * TAU) * 0.018 * gMot;
            acc += bubble(vec2(p.x - bx, (fract(cy) - 0.5) / 8.0), 0.010 + 0.012 * h, light) * gW.z;
        }
    }
    if (gSurge > 0.01) {
        for (int L = 0; L < BUBBLE_LAYERS; L++) {
            float fl = float(L);
            float sc = 6.0 + fl * 4.0;
            float qx = p.x * sc + fl * 7.3;
            float cx = floor(qx);
            float hc = hash11(cx * 0.913 + fl * 5.1);
            float cy = (p.y + gExt.y + 0.25 - gBurstT * (0.9 + 0.7 * hc) * (1.0 + 0.3 * fl)) * sc;
            float id = floor(cy);
            if (id < 0.0 && id > -8.0) {
                vec3 h = hash33(vec3(cx, id, fl + 21.0));
                vec2 o = (h.xy - 0.5) * 0.3 + vec2(sin(gT * 4.0 + h.z * TAU) * 0.06 * gMot, 0.0);
                vec2 dv = (vec2(fract(qx), fract(cy)) - 0.5 - o) / sc;
                acc += bubble(dv, (0.12 + 0.2 * h.z) / sc, light * 1.5) * step(0.35, h.z) * gSurge;
            }
        }
    }
    return acc;
}

// ---- the numerals: water-filled crystal --------------------------------------------------------------------

vec2 txtGrad(vec2 px) {
    vec2 e = vec2(1.5, 0.0);
    return vec2(txt(px + e.xy).r - txt(px - e.xy).r, txt(px + e.yx).r - txt(px - e.yx).r) * (-2.0 * uTextSpread) / (2.0 * e.x);
}

vec3 numerals(vec3 col, vec2 p, vec2 pxT) {
    vec3 behind = col;                      // the scene behind the glass: the guard at the end never goes below it
    vec4 ts = txt(pxT);
    float dist = (0.5 - ts.r) * 2.0 * uTextSpread;
    float glyphS = max(uHero.w, 8.0);
    // DISSOLVE: the engine morphs old -> new; we only pit the strokes (bounded: never more than ~0.7 spread, so a
    // glyph is never emptied) and make the pitted parts glow, with a plankton front sweeping through and motes
    // rising off it. pulse = 0 when settled and at both ends of the phase, so nothing lingers.
    float e = sat(ts.b);
    float pulse = sin(PI * e);
    float nz = vnoise(pxT / (glyphS * 0.09 + 1.0) + ts.a * 91.0) * 0.65 + vnoise(pxT / (glyphS * 0.033 + 1.0) + 7.0) * 0.35;
    float er = pulse * 0.9 - nz - 0.15;
    float eat = smoothstep(-0.10, 0.06, er);
    float distE = dist + eat * uTextSpread * 0.7;
    float cov = fillAA(distE);
    float W = max(uTextSpread * 0.9, 2.0);

    // how dark the surrounding water is: in the deep the glass carries its own bioluminescent light so it always reads
    float dark = 1.0 - smoothstep(0.03, 0.22, luma(gLastWater));
    // contact halo: the glass gathers light from around itself (bright water), or glows into it (dark water)
    float halo = exp(-max(distE, 0.0) / (W + 1.0)) * (1.0 - cov) * (1.0 - pulse);
    col *= 1.0 - 0.28 * halo * (1.0 - dark);
    col += gBioCol * exp(-max(distE, 0.0) / (W * 1.6 + 2.0)) * (1.0 - cov) * 0.10 * dark * (1.0 - 0.5 * gVeil);

    if (cov > 0.0) {
        vec2 g = txtGrad(pxT);
        vec2 gn = g / max(length(g), 1e-4);
        float di = max(-distE, 0.0);
        float k = 1.0 - sat(di / W);
        float slope = min(k / sqrt(max(1.0 - k * k, 0.04)), 4.0);
        vec3 N = normalize(vec3(gn * slope * 0.7, 1.0));
        float wet = sat((gLastYs - p.y) / (gPx * 2.0) + 0.5);
        float thick = mix(0.05, 0.2, wet);
        vec2 lens = (gHero - p) * 0.12 * wet;     // the liquid magnifies what lies behind
        vec3 I = vec3(0.0, 0.0, -1.0);
        vec3 rG = refract(I, N, 1.0 / 1.33);
        vec3 refr;
#if DISPERSION
        vec3 rR = refract(I, N, 1.0 / 1.30), rB = refract(I, N, 1.0 / 1.37);
        refr = vec3(env(p + rR.xy * thick + lens, false).r, env(p + rG.xy * thick + lens, false).g, env(p + rB.xy * thick + lens, false).b);
#else
        refr = env(p + rG.xy * thick + lens, false);
#endif
        vec3 down = gLastDown;
        vec3 glass = refr * mix(vec3(0.92, 0.97, 1.0) * 0.8, vec3(0.70, 0.93, 1.0) * 1.18, wet);
        glass += down * cstV(p * 2.2 + N.xy * 0.25 + vec2(0.0, gT * 0.02), gT * 0.5) * 0.16 * wet * (1.0 - 0.5 * gVeil);
        float F = 0.03 + 0.97 * pow(max(1.0 - N.z, 0.0), 5.0);   // N.z can round past 1 in flat interiors: pow(<0) = NaN
        vec3 refl = mix(gLastWater * 0.6, down * 0.5 + gSun * 0.05 + gNight * 3.0, sat(gn.y * 0.5 + 0.5));
        glass = mix(glass, refl, F);
        float top = sq(sat(gn.y * 0.6 + 0.4));
        float men = exp(-di / (W * 0.22 + 0.5)) * (0.35 + 0.65 * top);
        glass += (down * 0.45 + vec3(0.10, 0.25, 0.30) + gBioCol * 0.25 * gBio) * men * mix(0.6, 1.0, wet);
        glass += (down * 0.12 + 0.02) * exp(-di / 0.9);
        // bioluminescent rim + inner caustic light, strongest in dark water (stopwatch deep, night, alarm far away)
        float edgeB = exp(-di / 1.6);
        vec3 bioRim = gBioCol * (edgeB * 1.1 + men * 0.55 + cst(p * 2.6 + N.xy * 0.3, gT * 0.45) * 0.10 + 0.05);
        glass += bioRim * mix(0.15, 1.0, dark) * (1.0 - 0.4 * gVeil) + vec3(0.25, 1.0, 0.78) * edgeB * gLastSonar * 0.6;
        vec3 Ld = normalize(vec3(normalize(gSrc - p) * 0.8, 0.6));
        glass += gSun * 0.35 * pow(max(dot(N, normalize(Ld + vec3(0.0, 0.0, 1.0))), 0.0), 90.0) * (0.5 + 0.5 * wet);
        // the liquid's own line where the tank's water level crosses the glyph
        glass += (gSun * 0.25 + 0.2) * exp(-sq((p.y - gLastYs) / (gPx * 1.5))) * gW.z;
        // plankton suspended inside the liquid at night
        vec2 cell = floor(pxT / 7.0);
        float hb = hash12(cell + 0.37);
        vec2 po = (cell + 0.5 + (hash22(cell) - 0.5) * 0.6) * 7.0;
        float tw = 0.5 + 0.5 * sin(gT * (1.0 + hb * 2.0) + hb * 30.0) * gMot;
        glass += gBioCol * exp(-sq(length(pxT - po) / 1.3)) * step(0.82, hb) * gBio * tw * 0.9 * wet;
        if (any(isnan(glass)) || any(isinf(glass))) glass = behind;
        col = mix(col, max(glass, behind), cov);   // glass only ever adds light to what is behind it
    }

    if (ts.b > 0.001) {
        // the dissolving front, and motes rising off the eaten parts
        // the engine's eroded field mostly sits below the 0.5 edge mid-phase, so light the whole body softly from
        // r (not from the hard edge): the glyph reads as glowing dust, never as a hole in the halo around it
        float inG = smoothstep(0.12, 0.5, ts.r);
        float glowK = (1.0 - 0.5 * gVeil);
        col += gBioCol * (exp(-sq(er / 0.05)) * 1.4 + eat * 0.45 + 0.30) * inG * pulse * glowK * (0.5 + 0.5 * dark);
        vec2 o = pxT - vec2(0.0, e * glyphS * 0.3);
        vec4 t2 = txt(o);
        float n2 = vnoise(o / (glyphS * 0.09 + 1.0) + t2.a * 91.0) * 0.65 + vnoise(o / (glyphS * 0.033 + 1.0) + 7.0) * 0.35;
        float eaten = step(0.5, t2.r) * step(0.0, sin(PI * sat(t2.b)) * 0.9 - n2 - 0.15);
        vec2 c5 = floor(o / 4.5);
        float hm = hash12(c5 + 1.7);
        vec2 mp = (c5 + 0.5 + (hash22(c5 + 4.1) - 0.5) * 0.5) * 4.5 + vec2(0.0, e * glyphS * 0.3);
        float fl = 0.6 + 0.4 * sin(gT * 9.0 + hm * 50.0) * gMot;
        col += mix(gBioCol, vec3(0.55, 0.4, 1.4), hm) * exp(-sq(length(pxT - mp) / 1.2)) * step(0.62, hm) * eaten * pulse * 2.2 * fl * glowK;
    }
    // Guard, for every phase and SDF value (the engine's dissolve leaves wide noisy near-edge plateaus): on and
    // around a glyph nothing may be darker than 0.9x the scene behind it, and a non-finite result falls back to it.
    // max() also returns the finite operand when the other is NaN on GLES GPUs (IEEE maxNum).
    col = mix(col, max(col, behind * 0.9), smoothstep(0.25, 0.45, ts.r));
    if (any(isnan(col)) || any(isinf(col))) col = behind;
    return col;
}

// ---- main ------------------------------------------------------------------------------------------------------

void main() {
    vec2 px = gl_FragCoord.xy;
    float mn = min(uRes.x, uRes.y);
    gW = uModeW / max(dot(uModeW, vec4(1.0)), 1e-3);
    float wC = gW.x, wA = gW.y, wT = gW.z, wS = gW.w;
    gExt = uRes / mn;
    gPx = 2.0 / mn;
    gT = uTime;
    gMot = sat(uMotion);
    gVeil = sat(uVeil);
    gHero = (uHero.xy - 0.5 * uRes) / (0.5 * mn);
    gHeroH = uHero.zw / (0.5 * mn);
    if (uHero.z < 1.0) { gHero = vec2(0.0, 0.1); gHeroH = vec2(0.8, 0.3); }
    gTouchP = centered(uTouch.xy);
    gTouchT = min(uTouch.w, 100.0);
    vec2 bo = uBurst.xy;
    if (any(isnan(bo))) bo = uHero.xy;
    gBurstP = centered(bo);
    gBurstT = min(uBurst.z, 100.0);
    gBurstComp = (abs(uBurstKind - 6.0) < 0.5 && uBurst.w > 0.0) ? 1.0 : 0.0;
    gSurge = gBurstComp * exp(-gBurstT * 0.45) * sat(uBurst.w);
    gPan = uModePos * 0.8;

    // daylight
    float dayS = smoothstep(0.12, 0.75, uDay.y);
    float dawnC = smoothstep(0.04, 0.3, uDay.y) * (1.0 - smoothstep(0.35, 0.65, uDay.y));
    vec3 sunC = mix(vec3(1.0, 0.62, 0.36), vec3(1.0, 0.97, 0.92), smoothstep(0.3, 0.8, uDay.y)) * 3.2 * dayS
              + vec3(0.35, 0.5, 0.9) * 0.06 * (1.0 - dayS);
    float sunXC = clamp((uClock.x - 12.0) / 6.0, -1.3, 1.3) * 0.8;

    // alarm mode: the deeper, the further away the next alarm
    float approach = uAlarm.x < 0.0 ? 0.0 : 1.0 - smoothstep(0.0, 10.0, uAlarm.x);
    float DheroA = mix(38.0, 6.0, approach);

    // timer: the tank's water level (idle shows it full; after completion it refills with the surge)
    float lev = uTimer.z < 0.5 ? 1.0 : sat(uTimer.x);
    float refill = gBurstComp > 0.5 ? smoothstep(0.3, 3.0, gBurstT) : 1.0;
    lev = mix(lev, 1.0, step(2.5, uTimer.z) * refill);
    // full = the surface just above the top edge (no dark air strip); the meniscus enters as soon as it drains
    float surfT = mix(-gExt.y + 0.12, gExt.y + 0.08, lev);

    float DheroC = mix(16.0, 7.0, dayS) + 0.9 * cos(TAU * uClock.x / 12.42);
    vec4 surfs = vec4(gHero.y + DheroC / 3.0, gHero.y + DheroA / 3.0, surfT, gHero.y + 32.0 / 3.0);
    gSurfY = dot(gW, surfs);
    gMPU = dot(gW, vec4(3.0, 3.0, 1.1, 3.0));
    gAnchor = wA * DheroA / 3.0;
    gUrg = sat(uTimer.w) * wT;

    gSun = wC * sunC + wA * sunC + wT * vec3(0.92, 0.97, 1.0) * 2.4 + wS * (sunC * 0.5 + vec3(0.02, 0.03, 0.05));
    gK = vec3(0.42, 0.11, 0.055) * mix(1.0, 0.6, wT) * (1.0 + gVeil * 0.8);
    gNight = vec3(0.006, 0.006, 0.026) * (1.0 - 0.6 * wT);
    gBioCol = vec3(0.15, 0.85, 1.25);
    gBio = dot(gW, vec4(mix(1.0, 0.22, dayS), mix(1.0, 0.35, approach), 0.35 + 0.65 * sat(uTimer.w), 0.85));
    gWaveAmp = 0.010 + 0.018 * wA + 0.03 * gUrg + 0.02 * uEnergy;
    gFloorY = dot(gW, vec4(-gExt.y + 0.62, -gExt.y + 0.62 - approach * 0.35, -gExt.y + 0.30, -gExt.y + 0.70));
    gSunPos = vec2(sunXC, gSurfY + 0.3 + 1.5 * dayS);
    gSrc = wC * vec2(sunXC, surfs.x + 1.8) + wA * vec2(0.3 * gExt.x, surfs.y + 1.8)
         + wT * vec2(0.0, surfT + 2.5) + wS * vec2(0.0, surfs.w + 2.0);
    gSkyDay = dayS;
    gDawn = dawnC;
    gAirW = wT;
    gWin = wC * (0.15 + 0.6 * dayS) + wA * (0.2 + 0.8 * approach) + wS * 0.08;
    gWallC = wT;
    gRayK = wC + wA * 0.8 + wT * 0.5 + wS * 0.35;

    // RINGING (any mode; RingActivity renders whatever mode it is in): a cinematic ascent. The ease-out makes the
    // first seconds of the ramp already climb; by ~60 % we are in bright sunlit shallows with the surface in view,
    // and the sun rises over the waterline for the last third.
    float ringR = sat(uAlarm.y);
    float asc = 1.0 - sq(1.0 - sat(ringR / 0.85));
    float sunUp = smoothstep(0.5, 1.0, ringR);
    float Dfin = (gHeroH.y + 0.3) * 3.0;
    float Dmode = (gSurfY - gHero.y) * gMPU;
    gMPU = mix(gMPU, 3.0, asc);
    gSurfY = gHero.y + mix(Dmode, Dfin, asc) / gMPU;     // identical to the mode's surface when asc = 0
    vec2 sunR = vec2(0.55 * gExt.x, gSurfY + mix(-0.12, 0.6, sunUp));
    gSun = mix(gSun, vec3(1.0, 0.85, 0.66) * mix(1.6, 4.2, ringR), asc);
    gSunPos = mix(gSunPos, sunR, asc);
    gSrc = mix(gSrc, vec2(sunR.x, max(sunR.y, gSurfY + 0.25)), asc);
    gDawn = mix(gDawn, 0.35 + 0.65 * sunUp, asc);
    gSkyDay = mix(gSkyDay, 0.2 * sunUp, asc);
    gAirW *= 1.0 - asc;
    gWin *= 1.0 - asc;
    gWallC += asc * 0.7;
    gRayK += asc * (1.2 + 2.5 * ringR);
    gFloorY -= asc * 1.2;
    gAnchor -= asc * 5.0;
    gBio *= 1.0 - 0.75 * asc;
    gWaveAmp += 0.02 * asc;
    gBio = (gBio + 0.5 * uEnergy) * (1.0 - 0.5 * gVeil);
    gWaveAmp *= (1.0 - 0.6 * gVeil) * mix(0.35, 1.0, gMot);

    // creatures: jelly 0 orbits the minutes in CLOCK; the rest wander; all morph between mode placements
    for (int i = 0; i < JELLIES; i++) {
        float fi = float(i);
        vec2 wander = vec2(sin(gT * 0.021 * (1.0 + 0.3 * fi) + fi * 2.3) * gExt.x * 0.75 + gPan * (0.25 + 0.1 * fi),
                           -gExt.y * 0.15 + sin(gT * 0.016 * (1.0 + 0.2 * fi) + fi * 1.7) * gExt.y * 0.6);
        vec2 posC = wander;
        if (i == 0) {
            float aM = TAU * uClock.y / 60.0;
            vec2 R2 = vec2(min(gHeroH.x + 0.28, gExt.x - 0.18), gHeroH.y + 0.55);
            posC = gHero + vec2(sin(aM), cos(aM)) * R2 + vec2(0.0, 0.02 * sin(gT * 0.8)) * gMot;
        }
        vec2 posA = wander - vec2(0.0, approach * 1.2 * (0.6 + 0.3 * fi));
        vec2 posT = vec2(wander.x * 0.8, max(min(wander.y, surfT - 0.35 - 0.1 * fi), -gExt.y + 0.55));
        vec2 posS = wander * vec2(1.0, 0.8);
        vec2 pos = wC * posC + wA * posA + wT * posT + wS * posS - vec2(0.0, asc * (1.4 + 0.6 * fi)) * (i == 0 ? wA : 1.0);
        float size = mix(0.11, 0.065, fi / 3.0) * (1.0 - 0.3 * wS);
        float vis = (1.0 - 0.15 * fi) * (1.0 - 0.45 * wS) * mix(1.0, sat((surfT - pos.y) * 4.0), wT) * (1.0 - 0.4 * gVeil) * (1.0 - 0.4 * asc);
        gJ[i] = vec4(pos, size, vis);
        vec3 jc = i == 0 ? vec3(0.35, 0.9, 1.3) : (i == 1 ? vec3(0.8, 0.35, 1.4) : (i == 2 ? vec3(0.2, 1.2, 0.8) : vec3(0.3, 0.5, 1.5)));
        gJC[i] = vec4(jc, fi * 2.7 + 0.4);
    }

    // touch disturbance: a ripple ring refracts the whole view (numerals included), pressing bulges the water
    vec2 dv = centered(px) - gTouchP;
    float rr = length(dv) + 1e-4;
    float fr = gTouchT * 0.85;
    float ripEnv = exp(-gTouchT * 1.6) * exp(-sq((rr - fr) / 0.16));
    float ripPh = (rr - fr) * 38.0;
    float wv = sin(ripPh) * ripEnv * 0.010 + sat(uTouch.z) * exp(-rr * rr / 0.025) * 0.018;
    float bd = length(centered(px) - gBurstP) + 1e-4;
    float bEnv = uBurst.w > 0.0 ? exp(-gBurstT * 2.0) * exp(-sq((bd - gBurstT * 1.1) / 0.12)) * sat(uBurst.w) : 0.0;
    vec2 rip = (dv / rr * wv + (centered(px) - gBurstP) / bd * sin((bd - gBurstT * 1.1) * 30.0) * bEnv * 0.008)
             * mix(0.4, 1.0, gMot) * (1.0 - 0.5 * gVeil);
    vec2 p = centered(px) + rip;
    vec2 pxT = px + rip / gPx;

    vec3 col = env(p, true);
    col += snow(p, 0, SNOW_LAYERS > 2 ? SNOW_LAYERS - 1 : SNOW_LAYERS);
    col += plankton(p);
    col += bubbles(p);
    col += gLastDown * 0.05 * max(cos(ripPh), 0.0) * ripEnv * gMot;

    col = numerals(col, p, pxT);
    if (SNOW_LAYERS > 2) col += snow(p, SNOW_LAYERS - 1, SNOW_LAYERS);

    // secondary text: pale luminous ink with a soft legibility halo
    vec4 tsm = txt(pxT);
    float d2 = (0.5 - tsm.g) * 2.0 * uTextSpread;
    float c2 = fillAA(d2);
    col *= 1.0 - 0.4 * exp(-max(d2, 0.0) / (3.0 + uTextSpread * 0.3)) * (1.0 - c2) * step(0.02, tsm.g);
    col = mix(col, vec3(0.80, 0.94, 1.05) + gBioCol * 0.15 * gBio, c2);

    // veil: recede into murk
    col = mix(col, gLastWater * 0.6, 0.35 * gVeil) * (1.0 - 0.3 * gVeil);

#if QUALITY >= 1
    // bioluminescent trails: the previous frame's cyan glow, drifting up and decaying (max, so it never accumulates)
    vec3 pv = texture(uPrev, vUv - vec2(0.0, 0.7 / uRes.y)).rgb;
    float bm = sat(((pv.g + pv.b) * 0.5 - pv.r * 1.6 - 0.35) * 1.5);
    bm *= 1.0 - smoothstep(0.25, 0.45, max(tsm.r, tsm.g));   // never on or around text: changing digits must not smear
    col = max(col, pv * bm * exp(-uDt * 4.5) * 0.9 * gMot * (1.0 - gVeil));
#endif

    col += (hash12(px + fract(uTime * 7.31) * vec2(113.0, 71.0)) - 0.5) * (1.0 / 255.0);
    fragColor = vec4(max(col, vec3(0.0)), 1.0);
}
