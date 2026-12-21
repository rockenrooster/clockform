// PRISM: "Prism". The one light world.
// A sunlit gallery floor of polished, book-matched white marble (grey veins, a few Calacatta gold ones, slab seams,
// calcite glints). Window light with mullion shadows (and leaf dapple at HIGH+) falls across it; a cut-crystal prism
// stands on an inlaid brass dial and throws a spectral fan; a suncatcher scatters rainbow streaks over the stone.
// The numerals are thick cut-glass blocks: two-step faceted bevels (from textGrad), a dark total-internal-reflection
// band, a bright sun-side rim, rainbow fringes on the sun-facing facets, refracted (HIGH+: dispersed) marble inside,
// and on the floor a dark contact shadow, a translucent long shadow and an RGB-split caustic line.
//
// Compositions (blended by uModeW; a ringing alarm pulls in ALARM):
//   CLOCK     a sundial: the prism's shadow points at the hour on the brass dial, the prism turns once an hour and
//             its rainbow fan is the minute hand; window light and rainbow streaks wheel round with the sun. The light
//             follows the day (uDay.y): golden morning and evening, white noon, silver night, long or short shadows.
//   ALARM     sunrise through a prism: a low beam from the left meets the prism in the corner; its fan spreads over
//             the room and warms from blue dawn to gold as the alarm nears; ringing floods the room with spectral light.
//   TIMER     a white beam from above enters the prism; the fan's width and brightness are the time left; urgency
//             flickers and tightens it; completion shatters it into prismatic shards.
//   STOPWATCH the prism spins once a second, its spectrum sweeping the 60-tick dial; laps flare.
//
// Scene values: ambient-lit marble ~0.5, sunlit ~1.0 (PostFx exposure 2.2, bloom threshold 1.7); only speculars,
// caustic hot spots and the beam cores exceed the threshold.
// Cost knobs per QUALITY: marble octaves, rainbow-streak layers, dispersion re-samples, facet quantisation, dapple,
// glints.

#if QUALITY == 0
#define MARBLE_OCT 3
#define REFR_OCT 2
#define SPOT_LAYERS 1
#define DISPERSE 0
#define FACETS 0
#define LEAVES 0
#define SPARKLE 0
#elif QUALITY == 1
#define MARBLE_OCT 4
#define REFR_OCT 2
#define SPOT_LAYERS 2
#define DISPERSE 0
#define FACETS 1
#define LEAVES 0
#define SPARKLE 1
#elif QUALITY == 2
#define MARBLE_OCT 5
#define REFR_OCT 3
#define SPOT_LAYERS 2
#define DISPERSE 1
#define FACETS 1
#define LEAVES 1
#define SPARKLE 1
#else
#define MARBLE_OCT 6
#define REFR_OCT 3
#define SPOT_LAYERS 3
#define DISPERSE 1
#define FACETS 1
#define LEAVES 1
#define SPARKLE 1
#endif

// Per-frame values shared with the helpers (set at the top of main).
float gPx;      // one render pixel in centered() units
vec2  gSd;      // shadow direction in the floor plane (unit, away from the sun)
float gLs;      // shadow length per unit of height

float sq(float x) { return x * x; }

/** Smooth value noise, four independent channels, one fetch. */
vec4 nz(vec2 x) {
    vec2 i = floor(x), f = fract(x);
    f = f * f * (3.0 - 2.0 * f);
    return textureLod(uNoise, (i + f + 0.5) / 256.0, 0.0);
}

/** Normalised fbm 0..1 from the noise texture, one fetch per octave. */
float fbmN(vec2 p, int oct) {
    float s = 0.0, a = 0.5, n = 0.0;
    for (int i = 0; i < 8; i++) {
        if (i >= oct) break;
        s += a * nz(p).r;
        n += a;
        p = mat2(1.6, 1.2, -1.2, 1.6) * p + vec2(13.7, 7.3);
        a *= 0.5;
    }
    return s / max(n, 1e-3);
}

/** Visible spectrum 0 (red) .. 1 (violet), linear, peaks ~1 per channel. */
vec3 spectral(float x) {
    x = sat(x);
    return vec3(sat(1.0 - sq((x - 0.18) / 0.30)) + 0.30 * sat(1.0 - sq((x - 0.98) / 0.14)),
                sat(1.0 - sq((x - 0.48) / 0.28)),
                sat(1.0 - sq((x - 0.80) / 0.26)));
}
/** Seamless spectrum loop (red -> violet -> red). */
vec3 spectralLoop(float x) { return spectral(abs(fract(x) * 2.0 - 1.0)); }

// ---- marble ---------------------------------------------------------------------------------------------------------

/** White Carrara albedo at pattern coordinate m: warped veins, hairlines, cloud, rare gold veins. */
vec3 marbleAlb(vec2 m, int oct) {
    vec4 w4 = nz(m * 1.3);
    vec4 w5 = nz(m * 2.9 + 31.0);
    vec2 w = (w4.xy + 0.5 * w5.xy) / 1.5 - 0.5;
    float f = fbmN(m * 0.85 + w * 1.5, oct);
    float s1 = sin((m.x * 0.45 + m.y * 0.8) * 2.2 + f * 6.5 + w.x * 2.0);
    float s2 = sin((m.y * 0.4 - m.x * 0.95) * 3.1 + f * 9.0 + w.y * 6.0);
    float strength = smoothstep(0.15, 0.6, w4.z) * (0.45 + 0.55 * smoothstep(0.2, 0.6, nz(m * 3.7 + 11.0).b));
    float as1 = abs(s1);
    float v1 = (exp(-as1 * 3.0) * 0.3 + exp(-as1 * (14.0 + 12.0 * w4.w)) * 0.85) * strength;
    float v2 = exp(-abs(s2) * 30.0) * 0.45 * smoothstep(0.45, 0.85, w5.z);
    float cloud = smoothstep(0.35, 0.85, f);
    vec3 a = vec3(0.95, 0.945, 0.93) - 0.07 * cloud * vec3(1.0, 1.0, 0.95);
    a = mix(a, vec3(0.5, 0.51, 0.54), sat(v1 + v2 * 0.5));
    float s3 = sin((m.x * 1.4 - m.y * 0.5) * 1.7 + f * 8.0 + 2.0);
    float g = exp(-abs(s3) * 22.0) * smoothstep(0.55, 0.8, w5.w);
    return mix(a, vec3(0.80, 0.63, 0.38), g * 0.7);
}

// ---- light ----------------------------------------------------------------------------------------------------------

/** Sun through a 3 x 2 pane window, cast on the floor around cw, stretched along the shadow direction. */
float windowLight(vec2 p, vec2 cw, float stretch, float soft, float t, float mot) {
    vec2 sp = vec2(-gSd.y, gSd.x);
    vec2 l = vec2(dot(p - cw, sp), dot(p - cw, gSd) / stretch) / 0.62;
    float s = soft / 0.62;
    float outer = 1.0 - smoothstep(-3.0 * s, 3.0 * s, max(abs(l.x) - 1.5, abs(l.y) - 1.5));
    vec2 mg = 0.5 - abs(fract(l + 0.5) - 0.5);
    float bars = (1.0 - smoothstep(0.035 - s, 0.035 + s, min(mg.x, mg.y))) * 0.75;
    float m = outer * (1.0 - bars);
#if LEAVES
    vec2 wind = vec2(t * 0.04, 0.12 * sin(t * 0.31)) * mot;
    float leaf = smoothstep(0.5, 0.62, fbmN(l * 1.7 + wind + 3.0, 2));
    m *= 1.0 - 0.4 * leaf;
#endif
    return m;
}

// ---- the prism ------------------------------------------------------------------------------------------------------

const vec2 TN0 = vec2(0.0, -1.0);
const vec2 TN1 = vec2(0.8660254, 0.5);
const vec2 TN2 = vec2(-0.8660254, 0.5);

/** Equilateral triangle (inradius ri, apex up) as max of edge planes; nk = outward normal of the nearest edge. */
float sdTri(vec2 q, float ri, out vec2 nk) {
    float d0 = dot(q, TN0), d1 = dot(q, TN1), d2 = dot(q, TN2);
    float m = max(d0, max(d1, d2));
    nk = m == d0 ? TN0 : (m == d1 ? TN1 : TN2);
    return m - ri;
}

/** The same triangle swept along v (its cast shadow): the convex hexagon as a max of planes. */
float sdTriSweep(vec2 q, float ri, vec2 v) {
    float d = max(max(dot(q, TN0) - ri - max(dot(v, TN0), 0.0), dot(q, TN1) - ri - max(dot(v, TN1), 0.0)),
                  dot(q, TN2) - ri - max(dot(v, TN2), 0.0));
    vec2 u = vec2(-v.y, v.x) / max(length(v), 1e-4);
    vec2 V0 = vec2(0.0, 2.0 * ri), V1 = vec2(-1.7320508 * ri, -ri), V2 = vec2(1.7320508 * ri, -ri);
    float h1 = max(max(dot(V0, u), dot(V1, u)), dot(V2, u));
    float h2 = max(max(-dot(V0, u), -dot(V1, u)), -dot(V2, u));
    return max(d, max(dot(q, u) - h1, -dot(q, u) - h2));
}

// ---- suncatcher rainbow streaks -------------------------------------------------------------------------------------

/** One cell layer: at most one small spectrum streak per cell, dispersed along ax. */
vec3 rainbowSpots(vec2 g, vec2 ax, float dens, float seed) {
    vec2 id = floor(g);
    vec2 f = fract(g) - 0.5;
    vec3 h = hash33(vec3(id, seed * 17.0 + 3.0));
    if (h.z > dens) return vec3(0.0);
    vec2 c = (h.xy - 0.5) * 0.4;
    vec2 a = rot((h.x - 0.5) * 0.6) * ax;
    vec2 v = f - c;
    float u = dot(v, a) / (0.18 + 0.1 * h.y);
    float w = dot(v, vec2(-a.y, a.x)) / (0.035 + 0.03 * h.x);
    float m = 1.0 - smoothstep(0.5, 1.0, u * u + w * w);
    return spectral(u * 0.5 + 0.5) * m * (0.45 + 0.75 * fract(h.z * 7.13));
}

/** Tick marks on the dial: N ticks clockwise from 12, radial span [r0, r1], half width hw (all units). */
float dialTicks(float a01, float dr, float N, float r0, float r1, float hw) {
    float x = abs(fract(a01 * N + 0.5) - 0.5) / N * TAU * dr;
    return (1.0 - smoothstep(hw - gPx, hw + gPx, x)) * smoothstep(r0 - gPx, r0 + gPx, dr) * (1.0 - smoothstep(r1 - gPx, r1 + gPx, dr));
}

void main() {
    vec2 frag = gl_FragCoord.xy;
    float minRes = min(uRes.x, uRes.y);
    gPx = 2.0 / minRes;
    float t = uTime;
    float mot = sat(uMotion);
    float sweepOn = step(0.5, mot);
    float veil = sat(uVeil);
    float E = sat(uEnergy);
    float aspX = uRes.x / minRes, aspY = uRes.y / minRes;
    vec2 p = centered(frag);

    // ---- mode weights: a ringing alarm pulls in the ALARM composition whatever the mode ----
    float ring = sat(uAlarm.y);
    float ringS = ring * ring * (3.0 - 2.0 * ring);
    vec4 W = uModeW * (1.0 - ring) + vec4(0.0, ring, 0.0, 0.0);
    float wC = W.x, wA = W.y, wT = W.z, wS = W.w;

    float tFrac = uTimer.z < 0.5 ? 1.0 : sat(uTimer.x);
    float urg = sat(uTimer.w);
    float near = uAlarm.x < 0.0 ? 0.0 : 1.0 - sat(uAlarm.x / 9.0);
    float dayY = sat(uDay.y);

    // ---- layout: the dial above the numerals (portrait) or beside them; ALARM moves the prism to the corner ----
    vec2 hero = uHero.z > 0.0 ? centered(uHero.xy) : vec2(0.0, 0.15);
    vec2 heroH = uHero.z > 0.0 ? uHero.zw * gPx : vec2(0.7, 0.15);
    float lAbove = smoothstep(1.2, 1.45, aspY);
    float Rr = mix(0.34, 0.42, lAbove);
    vec2 dialUp = vec2(hero.x, min(hero.y + heroH.y + Rr + 0.22, aspY - Rr - 0.12));
    vec2 dialSide = vec2(max(hero.x - heroH.x - Rr - 0.16, -aspX + Rr + 0.1), hero.y + 0.05);
    vec2 dialC = mix(dialSide, dialUp, lAbove);
    vec2 cornerA = vec2(-aspX + 0.32, min(hero.y + heroH.y + 0.6, aspY - 0.32));
    vec2 cP = dialC * (1.0 - wA) + cornerA * wA;
    float ri = 0.25 * Rr;

    // ---- the sun: direction, height, colour ----
    float hr = mod(uClock.x, 12.0) / 12.0 * TAU;
    vec2 sdC = vec2(sin(hr), cos(hr));                                    // CLOCK: the shadow points at the hour
    vec2 sdv = wC * sdC + wA * vec2(0.990, -0.139) + wT * vec2(0.215, -0.977) + wS * vec2(-0.371, -0.928);
    gSd = normalize(sdv + vec2(1e-3, -1e-2));
    vec2 sun = -gSd;
    float elev = wC * mix(0.36, 1.05, dayY) + wA * (mix(0.2, 0.42, near) + 0.45 * ringS) + wT * 0.95 + wS * 0.85;
    gLs = clamp(cos(elev) / max(sin(elev), 0.05), 0.3, 3.0);
    vec3 Lv = normalize(vec3(sun * cos(elev), sin(elev)));

    float warm = 1.0 - smoothstep(0.3, 0.75, dayY);
    float night = 1.0 - smoothstep(0.08, 0.3, dayY);
    vec3 sunCC = mix(mix(vec3(1.0, 0.92, 0.78), vec3(1.0, 0.72, 0.44), warm), vec3(0.62, 0.74, 1.0), night) * mix(0.62, 0.3, night);
    vec3 sunCA = mix(mix(vec3(0.6, 0.7, 1.0), vec3(1.0, 0.64, 0.36), near), vec3(1.0, 0.86, 0.66), ringS)
               * (mix(0.35, 0.72, near) + 0.25 * ringS);
    vec3 sunC = sunCC * wC + sunCA * wA + vec3(1.0, 0.97, 0.93) * 0.6 * wT + vec3(0.95, 0.97, 1.0) * 0.6 * wS;
    float coolSky = night * wC + (1.0 - near) * (1.0 - ringS) * wA;
    vec3 skyC = mix(vec3(0.86, 0.88, 0.94), vec3(0.72, 0.79, 0.96), coolSky);
    skyC = mix(skyC, vec3(0.95, 0.86, 0.76), 0.5 * ringS) * 0.6;

    // ---- where the floor is seen from: touch lens, burst ripples, glass refraction ----
    vec2 pS = p;
    vec2 tp = centered(uTouch.xy);
    float lens = max(sat(uTouch.z), 0.7 * exp(-max(uTouch.w, 0.0) * 1.4)) * (1.0 - 0.6 * veil);
    const float RL = 0.17;
    vec2 dtl = p - tp;
    float rtl = length(dtl);
    pS -= dtl * 0.35 * lens * sat(1.0 - rtl * rtl / (RL * RL));

    int kind = int(uBurstKind + 0.5);
    float bAge = max(uBurst.z, 0.0);
    float bStr = max(uBurst.w, 0.0);
    float isShatter = kind == 6 ? 1.0 : 0.0;
    vec2 bp = centered(uBurst.xy);
    vec2 db = p - bp;
    float rb = length(db);
    float burI = (1.0 - isShatter) * min(bStr, 1.5) * exp(-bAge * 1.6);
    float burR = kind == 4 ? max(0.75 - bAge * 0.9, 0.0) : bAge * 0.95;
    float burW = 0.035 + 0.04 * bAge;
    float burRing = burI * mot * exp(-sq((rb - burR) / burW));
    pS += db / max(rb, 1e-4) * burRing * 0.012;

    // Text layer: distances in pixels (negative inside), outward normal from textGrad.
    vec4 ts = textSample(frag);
    float spread = max(uTextSpread, 1.0);
    float td = (0.5 - ts.r) * 2.0 * spread;
    float td2 = (0.5 - ts.g) * 2.0 * spread;
#if QUALITY >= 1
    vec2 tg = textGrad(frag);
#else
    vec2 tg = vec2(dFdx(td), dFdy(td));
#endif
    float tgl = length(tg);
    vec2 tn = tg / max(tgl, 1e-4);
    vec2 nF = tn;
#if FACETS
    if (tgl > 1e-3) {
        float fa = atan(tn.y, tn.x);
        float fq = floor(fa / (TAU / 16.0) + 0.5) * (TAU / 16.0);
        nF = normalize(mix(tn, vec2(cos(fq), sin(fq)), 0.7));
    }
#endif
    float fill = fillAA(td);
    float depth = max(-td, 0.0);                       // px into the stroke (max = half the stroke width)
    float ph = sat(ts.b);
    float bw = max(0.42 * spread, 2.5);               // bevel width, px (thin strokes are all bevel)
    float kO = 1.0 - smoothstep(0.42 * bw - 0.6, 0.42 * bw + 0.6, depth);   // steep outer facet
    float kT = smoothstep(bw - 0.6, bw + 0.6, depth);                       // flat table
    float kI = max(1.0 - kO - kT, 0.0);                                     // shallow inner facet
    float slope = 1.1 * kO + 0.38 * kI;
    pS += (-nF * slope * 0.75 * spread * gPx - (p - hero) * 0.035) * fill;

    // ---- the floor ----
    vec2 pan = vec2(uModePos * 0.12 * mix(0.3, 1.0, mot), 0.0);
    vec2 q = pS + pan;
    vec2 slab = vec2(2.0, 1.5);
    vec2 qs = q - hero + vec2(1.0, 0.75);
    vec2 sid = floor(qs / slab);
    vec2 sl = qs - sid * slab;
    vec2 mq = vec2(mix(sl.x, slab.x - sl.x, mod(sid.x, 2.0)), sl.y) + hash22(vec2(3.7, sid.y)) * 40.0;  // book-matched
    vec3 alb = marbleAlb(mq, MARBLE_OCT);
    vec2 sd2 = 0.5 * slab - abs(sl - 0.5 * slab);
    float seam = 1.0 - smoothstep(0.0015, 0.0015 + 1.5 * gPx, min(sd2.x, sd2.y));
    alb *= 1.0 - 0.38 * seam;

    float stretch = clamp(gLs, 1.0, 2.6);
    vec2 cw = hero + gSd * (0.1 + 0.25 * stretch) + vec2(-gSd.y, gSd.x) * 0.31;
    float winAmt = wC + 0.85 * wS + 0.55 * wT + wA * mix(0.12, 1.0, ringS);
    float win = windowLight(pS, cw, stretch, 0.012 + 0.014 * gLs, t, mot) * winAmt;

    // Prism (local frame: object turned clockwise by pa).
    float pa = wC * (uClock.y / 60.0 * TAU) + wS * (uStopwatch.z * TAU * sweepOn) + wA * (0.35 + 0.05 * sin(t * 0.2) * mot);
    mat2 toL = rot(pa);
    vec2 qP = toL * (pS - cP);
    float shLen = 0.2 * gLs * (Rr / 0.42);
    vec2 vL = toL * (gSd * shLen);
    float dSh = sdTriSweep(qP, ri, vL);
    float fSh = sat(dot(qP, vL) / max(dot(vL, vL), 1e-5));
    float penSh = 0.005 + 0.12 * fSh * shLen;
    float pShadow = (1.0 - smoothstep(-penSh, penSh, dSh)) * 0.5 * (1.0 - 0.75 * fSh);

    float sunVis = win * (1.0 - pShadow);
    vec3 light = skyC * (0.86 + 0.28 * sat(0.5 + 0.3 * dot(p - hero, sun))) * (1.0 - 0.45 * pShadow) + sunC * sunVis;
    vec3 col = alb * light;
    float sunFrac = luma(sunC * sunVis) / max(luma(light), 1e-3);

    // Prism caustic: the focused, dispersed sun spot inside its shadow.
    {
        vec2 fc = cP + gSd * shLen * 0.72;
        vec2 fp = pS - fc;
        vec2 fsp = vec2(-gSd.y, gSd.x);
        vec3 ax = dot(fp, fsp) + vec3(-0.012, 0.0, 0.012);
        float al = dot(fp, gSd);
        vec3 spot = exp(-(ax * ax) / 0.0003 - al * al / 0.0012);
        col += sunC * spot * 2.6 * (1.0 - 0.5 * veil);
    }

    // Brass dial inlay (12 hour ticks, 60 stopwatch ticks, the timer's progress arc).
    float dialW = 1.0 - wA;
    vec2 dq = pS - dialC;
    float dr = length(dq);
    if (dialW > 0.01 && abs(dr - Rr) < 0.09) {
        float a01 = fract(atan(dq.x, dq.y + 1e-6) / TAU + 1.0);
        float m = 1.0 - smoothstep(-gPx, gPx, abs(dr - Rr) - 0.005);
        m = max(m, 1.0 - smoothstep(-gPx, gPx, abs(dr - Rr - 0.03) - 0.0012));
        float hrT = max(dialTicks(a01, dr, 12.0, Rr - 0.045, Rr - 0.008, 0.0032), dialTicks(a01, dr, 4.0, Rr - 0.075, Rr - 0.008, 0.0045));
        float secT = max(dialTicks(a01, dr, 60.0, Rr - 0.026, Rr - 0.008, 0.0022), dialTicks(a01, dr, 12.0, Rr - 0.05, Rr - 0.008, 0.0032));
        float wsum = max(wC + wT + wS, 1e-3);
        m = max(m, mix(hrT, secT, wS / wsum));
        float arcA = (tFrac - a01) * TAU * dr;
        float arc = smoothstep(-gPx, gPx, arcA) * (1.0 - smoothstep(-gPx, gPx, abs(dr - Rr - 0.017) - 0.006)) * wT / wsum;
        m = max(m, arc);
        vec3 brass = vec3(0.9, 0.62, 0.28);
        float aniso = pow(abs(dot(dq / max(dr, 1e-4), sun)), 10.0);
        vec3 bcol = brass * (light * 0.55 + sunC * sunVis * (0.6 + 1.8 * aniso + 1.2 * arc));
        col = mix(col * (1.0 - 0.25 * m), bcol, m * dialW);
    }

    // The incoming white beam (ALARM: from the low sun on the left; TIMER: from above).
    float beamW = wA + wT;
    if (beamW > 0.01) {
        vec2 rbm = pS - cP;
        float al = dot(rbm, sun);
        float ac = abs(dot(rbm, vec2(-sun.y, sun.x)));
        float bwid = ri * 0.9;
        float beam = (exp(-sq(ac / (bwid * 0.55))) * 0.8 + exp(-sq(ac / (bwid * 1.6))) * 0.35) * smoothstep(ri * 0.5, ri * 1.6, al);
        float motes = pow(nz(pS * 90.0 + sun * t * 1.5 * mot).r, 16.0) * 3.0;
        col = col * (1.0 - 0.15 * beam * beamW) + alb * sunC * beam * beamW * (1.3 + motes) * (1.0 - 0.4 * veil);
    }

    // The spectral fan: CLOCK the minute hand, ALARM the sunrise spill, TIMER the time left, STOPWATCH the sweep.
    float lapAge = max(uStopwatch.w, 0.0);
    float lapI = wS * exp(-lapAge * 1.5) * mix(0.3, 1.0, mot);
    {
        float am = uClock.y / 60.0 * TAU;
        float as = uStopwatch.z * TAU * sweepOn;
        vec2 fdv = wC * vec2(sin(am), cos(am)) + wA * vec2(0.958, -0.287) + wT * vec2(0.0, -1.0) + wS * vec2(sin(as), cos(as));
        float fdl = length(fdv);
        vec2 fd = fdv / max(fdl, 1e-3);
        float fanVis = sat(fdl * 2.0);
        float fw = wC * 0.24 + wA * (mix(0.32, 0.6, near) + 2.2 * ringS) + wT * mix(0.035, 0.62, tFrac) * (1.0 - 0.55 * urg) + wS * 0.2;
        float flick = 1.0 - urg * mot * 0.45 * (0.5 + 0.5 * sin(t * 29.0 + 3.0 * sin(t * 11.0)));
        float fI = (wC * 0.95 + wA * (0.45 + 0.9 * near + 1.6 * ringS) + wT * (0.6 + 0.7 * tFrac) * flick + wS * 1.05)
                 * (1.0 + 0.5 * E + 1.5 * lapI) * fanVis * (1.0 - 0.5 * veil);
        float decay = wC * 0.9 + wA * 0.45 + wT * 0.55 + wS * 0.8;
        vec2 O = cP + fd * ri * (1.0 + wC + wS);
        vec2 rel = pS - O;
        float along = dot(rel, fd);
        float across = dot(rel, vec2(-fd.y, fd.x));
        float s = atan(across, max(along, 1e-3)) / max(fw, 1e-3) + 0.5;
        float softS = min((0.015 + 0.05 * max(along, 0.0)) / (max(along, 0.02) * max(fw, 1e-3)), 0.5);
        float fanM = smoothstep(0.0, softS, s) * (1.0 - smoothstep(1.0 - softS, 1.0, s)) * smoothstep(0.0, 0.05, along) * exp(-max(along, 0.0) * decay);
        float amp = fI * clamp(0.3 / (fw + 0.08), 0.5, 2.2);
        float core = exp(-max(along, 0.0) * 9.0);
        vec3 spec = mix(spectral(s) * 1.9 + 0.06, vec3(1.0), core);
        col = col * mix(vec3(1.0), spec, sat(fanM * min(amp, 1.0) * 0.82)) + alb * spec * fanM * amp * (0.35 + 1.6 * core);
    }

    // Suncatcher rainbow streaks; CLOCK wheels the field round the dial with the sun, like a sundial.
    {
        float fa = wC * hr + 0.015 * t * mot * (1.0 - wC);
        mat2 rf = rot(fa);
        vec2 qsun = rf * (pS - cP) + mot * 0.025 * vec2(sin(t * 0.45), cos(t * 0.33));
        vec2 ax = rf * vec2(-gSd.y, gSd.x);
        float dens = 0.36 + 0.25 * ringS + 0.15 * E;
        vec3 sp = vec3(0.0);
        for (int i = 0; i < SPOT_LAYERS; i++) {
            float fi = float(i);
            sp += rainbowSpots(qsun * (2.2 + 1.7 * fi) + fi * 7.31, ax, dens, fi) * (1.0 - 0.25 * fi);
        }
        float gain = (wC * 1.15 + wA * (0.25 + 0.6 * near + 1.6 * ringS) + wT * 0.45 + wS * 0.55) * (1.0 + 0.8 * E) * (1.0 - 0.6 * veil);
        sp *= gain * (0.35 + 0.65 * win);
        col = col * mix(vec3(1.0), sp * 2.0 + 0.05, sat(luma(sp) * 1.6) * 0.8) + alb * sp * 0.7;
    }

    // Alarm ringing: spectral light floods the room from the prism (a wavefront, a turning wash, a flare).
    if (ringS > 0.001) {
        vec2 rp = pS - cP;
        float rr = length(rp);
        float ang = atan(rp.y, rp.x + 1e-6);
        float breath = 0.82 + 0.18 * sin(uAlarm.z * 1.6) * mot;
        vec3 wash = spectralLoop(ang / TAU * 2.0 + rr * 0.35 - t * 0.04 * mot);
        col = col * mix(vec3(1.0), wash * 1.4 + 0.12, 0.3 * ringS) + alb * wash * ringS * 0.3 * breath * (1.0 - 0.6 * veil);
        float xf = (rr - uAlarm.z * 1.1) / 0.12;
        col += spectral(0.5 + 0.3 * xf) * exp(-xf * xf) * ringS * exp(-uAlarm.z * 0.35) * 1.4 * mot;
    }

    // Prism flare: alarm ring and stopwatch laps.
    {
        float fl = ringS * (0.82 + 0.18 * sin(uAlarm.z * 1.6) * mot) + lapI;
        if (fl > 0.002) {
            vec2 fq = p - cP;
            float star = exp(-abs(fq.y) / 0.005) * exp(-abs(fq.x) / 0.45) + exp(-abs(fq.x) / 0.005) * exp(-abs(fq.y) / 0.3);
            col += sunC * fl * (star * 1.6 + exp(-length(fq) / 0.05) * 2.2);
            float xr = (length(p - dialC) - lapAge * 1.1) / 0.05;
            col += spectral(0.5 + 0.3 * xr) * exp(-xr * xr) * lapI * mot * 1.2;
        }
    }

    // Calcite glints in the polish.
#if SPARKLE
    {
        vec2 sg = q * 85.0;
        vec2 gid = floor(sg);
        vec3 sh = hash33(vec3(gid, 9.0));
        if (sh.z > 0.972) {
            vec2 sf = fract(sg) - 0.5 - (sh.xy - 0.5) * 0.6;
            float tw = mix(0.6, 0.5 + 0.5 * sin(t * (1.5 + 3.0 * sh.x) + sh.y * 40.0), mot);
            col += sunC * exp(-dot(sf, sf) * 25.0) * pow(tw, 6.0) * 3.0 * sunVis * (1.0 + E) * (1.0 - 0.7 * veil);
        }
    }
#endif

    // The prism itself: cut crystal, chamfers bright toward the sun and dark (internal reflection) away from it.
    {
        vec2 nk;
        float dP = sdTri(qP, ri, nk);
        col *= 1.0 - 0.3 * exp(-max(dP, 0.0) / 0.012) * step(0.0, dP);
        if (dP < 2.0 * gPx) {
            float inP = 1.0 - smoothstep(-gPx, gPx, dP);
            float dpth = max(-dP, 0.0);
            float cwid = 0.42 * ri;
            float chamf = 1.0 - smoothstep(cwid - gPx, cwid + gPx, dpth);
            vec2 nW = nk * toL;                        // back to the screen frame (inverse rotation)
            float facing = dot(nW, sun);
            float side = dot(nW, vec2(-sun.y, sun.x));
            vec3 N = normalize(vec3(nW * 0.9 * chamf, 1.0));
            vec3 R = reflect(vec3(0.0, 0.0, -1.0), N);
            float spec = pow(max(dot(R, Lv), 0.0), 40.0);
            float body = dot(qP, toL * sun) / (2.0 * ri) + 0.5;        // across the body toward the sun
            // table: the floor seen through the crystal, cool and a little dim, with the internal spectrum
            vec3 tableC = col * vec3(0.8, 0.88, 0.98) * 0.8 + spectral(1.0 - body) * sunC * 0.7;
            // chamfers: three distinct tones like cut crystal (lit, half-lit, dark by internal reflection)
            float tone = sat(facing) * 1.25 + (0.3 + 0.25 * side) * (1.0 - sat(facing));
            vec3 chamC = col * vec3(0.7, 0.8, 0.95) * mix(0.12, 0.9, sat(tone)) + spectral(dpth / cwid) * sunC * sat(facing) * 2.0;
            vec3 pc = mix(tableC, chamC, chamf) + spec * sunC * 6.0
                    + sunC * exp(-dpth / (1.2 * gPx)) * (0.2 + 2.6 * sat(facing))
                    + sunC * exp(-abs(dpth - cwid) / gPx) * (0.4 + 0.8 * sat(facing));
            pc *= 1.0 - 0.75 * exp(-dpth / (1.1 * gPx)) * (1.0 - sat(facing));
            col = mix(col, pc, inP);
        }
    }

    // ---- the numerals' footprint on the floor: contact shadow, long translucent shadow, RGB-split caustic ----
    vec3 floorCol = col;
    {
        float outside = 1.0 - fill;
        float dCt = textDist(frag - gSd * 0.16 * spread);
        float contact = 1.0 - smoothstep(-0.2 * spread, 0.2 * spread, dCt);
        float offL = 0.85 * spread * min(gLs, 1.3);
        vec2 offV = gSd * offL;
        float dL = textDist(frag - offV);
        float penL = 0.1 * spread + 0.22 * offL;
        float longS = 1.0 - smoothstep(-penL, penL, dL);
        float ao = exp(-max(td, 0.0) / (0.18 * spread));
        float shade = (1.0 - 0.5 * contact) * (1.0 - longS * (0.12 + 0.5 * sunFrac)) * (1.0 - 0.28 * ao);
#if DISPERSE
        vec3 dd = vec3(textDist(frag - offV - gSd * 0.05 * spread), dL, textDist(frag - offV + gSd * 0.05 * spread));
#else
        vec3 dd = vec3(dL);
#endif
        dd += 0.16 * spread;
        float cwd = 0.09 * spread;
        vec3 caus = exp(-(dd * dd) / (cwd * cwd)) * sunVis * (1.0 - 0.5 * veil);
        col = mix(col, col * shade + alb * sunC * caus * 1.2, outside);
    }

    // ---- the numerals: cut-glass blocks ----
    if (fill > 0.0) {
        vec3 N = normalize(vec3(nF * slope, 1.0));
        vec3 R = reflect(vec3(0.0, 0.0, -1.0), N);
        float facing = dot(nF, sun);
        float sunG = 0.35 + 0.65 * sunVis;
        vec3 sunGl = sunC / max(1.0, luma(sunC) / 0.7);   // the glass stays dark however bright the room gets
        vec3 thru = floorCol / (1.0 + 0.6 * luma(floorCol));
#if DISPERSE
        {
            vec2 dO = (nF * (0.25 + slope) + 0.4 * gSd) * 0.14 * spread * gPx;
            vec3 aR = marbleAlb(mq + dO, REFR_OCT);
            vec3 aB = marbleAlb(mq - dO, REFR_OCT);
            vec3 aG = marbleAlb(mq, REFR_OCT);
            thru.r *= aR.r / max(aG.r, 0.05);
            thru.b *= aB.b / max(aG.b, 0.05);
        }
#endif
        // Smoky-sapphire crystal. Table: the refracted floor, deep. Facets tilted to the sun carry a band of
        // dispersed sunlight; facets tilted away are near black (internal reflection) - carved relief, hard contrast.
        float lit = sat(facing);
        float tilt = 1.0 - kT;
        float toSun = sat((dot(N, Lv) - Lv.z) * 3.5) * tilt;
        float away = sat((Lv.z - dot(N, Lv)) * 3.5) * tilt;
        float T = mix(0.2, 0.05, tilt);
        T *= 1.0 - 0.6 * away;
        T *= 1.0 + 0.6 * ph;                            // re-forming glass clears a little, never a dark blob
        vec3 glass = thru * vec3(0.55, 0.72, 1.0) * T;
        float F = 0.04 + 0.3 * (1.0 - N.z);
        vec3 env = mix(vec3(0.015, 0.02, 0.035), skyC * 1.3 + sunGl * 0.3, sat(0.5 + 0.9 * dot(R.xy, sun)));
        glass = mix(glass, env, F * (1.0 - 0.7 * away));
        float band = depth / bw;
        glass += spectral(band * 0.9 + 0.05) * sunGl * toSun * sunG * (0.35 + 0.5 * (1.0 - band));
        glass += sunGl * spectral(0.6 + 0.3 * band) * away * kI * sunG * 0.12;
        glass += sunGl * pow(max(dot(R, Lv), 0.0), 36.0) * 4.0 * sunG * tilt;
        // the edge: a crisp dark line, except a hairline of sun on the lit side
        float edge = exp(-depth / 1.1);
        glass *= 1.0 - 0.9 * edge * (1.0 - 0.6 * lit);
        glass += sunGl * exp(-sq(depth - 1.0) / 0.5) * 1.6 * lit * lit * sunG;
        glass += env * 0.04 * kT;
        vec2 hp = heroSpace(frag);
        glass += spectral(fract(dot(hp, vec2(0.8, 0.6)) * 1.6 - ph * 1.3 + ts.a)) * ph * (1.0 - ph) * 1.3 * (0.5 + 0.5 * sunG);
        col = mix(col, glass, fill);
    }

    // ---- touch: a lens above the floor (magnifies via pS), with a spectral rim, its shadow and a burning focus ----
    if (lens > 0.003) {
        float inL = 1.0 - smoothstep(RL - 0.006, RL, rtl);
        col *= 1.0 + lens * 0.08 * inL;
        float rs = length(p - tp - gSd * 0.05) - RL;
        col *= 1.0 - lens * 0.28 * exp(-sq(rs / 0.014)) * (1.0 - inL);
        float x = (rtl - RL) / 0.006;
        col += spectral(0.5 + 0.22 * x) * lens * 1.1 * exp(-x * x * 0.25);
        vec2 fc = tp + gSd * 0.11;
        float fr2 = dot(p - fc, p - fc);
        col += sunC * lens * 3.5 * exp(-fr2 / 0.00025) + spectral(sqrt(fr2) / 0.05) * lens * 0.7 * exp(-fr2 / 0.002);
    }

    // ---- bursts: a prismatic ring (static glow under reduced motion) ----
    if (burI > 0.003) {
        float x = (rb - burR) / burW;
        col += spectral(0.5 + 0.5 * x) * exp(-x * x * 0.8) * burI * mot * 1.6 * (1.0 - 0.5 * veil);
        col += sunC * burI * exp(-rb * 10.0) * exp(-bAge * 3.0) * (0.4 + 0.8 * mot);
    }

    // ---- timer complete: the spectrum shatters into prismatic shards flying out from the numerals ----
    if (isShatter > 0.5 && bStr > 0.0 && bAge < 4.0) {
        float I = min(bStr, 1.5) * exp(-bAge * 0.9);
        vec2 qh = p - hero;
        float rq = length(qh);
        vec2 g = qh / (1.0 + bAge * 1.8 * mot) * 5.0;
        vec2 id = floor(g), f = fract(g);
        float d1 = 8.0, d2 = 8.0;
        vec2 best = id;
        vec2 bestC = vec2(0.0);
        for (int j = -1; j <= 1; j++) {
            for (int i = -1; i <= 1; i++) {
                vec2 o = vec2(float(i), float(j));
                vec2 c = o + hash22(id + o);
                float dd = length(f - c);
                if (dd < d1) { d2 = d1; d1 = dd; best = id + o; bestC = c; }
                else if (dd < d2) { d2 = dd; }
            }
        }
        float edge = d2 - d1;
        vec3 hs = hash33(vec3(best, 5.0));
        float front = 0.2 + bAge * 1.5 * mot + 0.6 * (1.0 - mot);
        float shell = smoothstep(front * 0.1, front * 0.45, rq) * (1.0 - smoothstep(front * 0.8, front, rq));
        float alive = step(hs.z, 0.65) * smoothstep(0.015, 0.05, edge);
        float facet = 0.5 + 0.5 * dot(normalize(f - bestC + 1e-4), rot(hs.y * TAU) * vec2(1.0, 0.0));
        vec3 shard = spectral(hs.x) * (0.4 + 1.6 * facet) + vec3(1.4) * exp(-edge / 0.03);
        col = mix(col, col * 0.6 + shard * 1.2, sat(shell * alive * I) * (1.0 - fill));
        float xf = (rq - front) / 0.05;
        col += spectral(0.5 + 0.35 * xf) * exp(-xf * xf) * I * 1.4 * mot * (1.0 - fill);
    }

    // ---- secondary text: dark ink etched in the marble, on a calm light plate ----
    {
        float fill2 = fillAA(td2);
        float halo2 = exp(-max(td2, 0.0) / (0.3 * spread)) * sat((spread - td2) / (0.35 * spread)) * (1.0 - fill2);
        col = mix(col, vec3(max(luma(col), 0.5)) * vec3(0.98, 0.99, 1.0), 0.5 * halo2);
        col = mix(col, vec3(0.03, 0.035, 0.05), fill2 * 0.94);
    }

    // ---- veil: recede into a soft, lower-contrast haze (the engine dims and defocuses on its own) ----
    vec3 soft = min(mix(vec3(luma(col)), col, 0.55), vec3(1.3));
    col = mix(col, soft * 0.9 + 0.08, veil * 0.7);

    fragColor = vec4(clamp(col, vec3(0.0), vec3(64.0)), 1.0);
}
