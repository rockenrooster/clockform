// NEBULA: "Event Horizon".
// Deep space. A raymarched emission/absorption nebula with multi-coloured dust lanes and embedded young stars,
// parallax star layers, and a black hole whose Doppler-beamed accretion disc carries the seconds. Everything behind
// the hole is gravitationally lensed (stars, gas, the far half of the disc, far orbiting bodies), and so is the space
// around the numerals and under the user's finger. Numerals are incandescent plasma: white-hot core, coloured corona.
//
// Compositions (blended by uModeW):
//   CLOCK     black hole above the numerals; hour planet and minute moon orbit in the disc plane; the seconds are a
//             hot spot sweeping the disc (beamed brighter as it swings toward us at 3 o'clock).
//   ALARM     a planet's limb under the numerals; a sun climbs toward the limb as the next alarm nears and crests it
//             on ringing (cosmic dawn: corona, flooded nebula, sky glow). The hole retreats to a corner.
//   TIMER     the hole moves behind the numerals; as time drains the horizon grows, the disc thins, matter spirals in
//             (faster with urgency); completion is a supernova shock ring.
//   STOPWATCH a pulsar: lighthouse beams sweeping once per second through the gas, dipole field lines, lap shocks.
//
// Cost knobs per QUALITY: nebula march steps / octaves, star layers, disc noise octaves / layers.

#if QUALITY == 0
#define NEB_STEPS 0
#define NEB_OCT 3
#define NEB_AMP 0.875
#define STAR_LAYERS 2
#define DISC_OCT 1
#elif QUALITY == 1
#define NEB_STEPS 6
#define NEB_OCT 3
#define NEB_AMP 0.875
#define STAR_LAYERS 3
#define DISC_OCT 1
#elif QUALITY == 2
#define NEB_STEPS 10
#define NEB_OCT 4
#define NEB_AMP 0.9375
#define STAR_LAYERS 3
#define DISC_OCT 2
#else
#define NEB_STEPS 16
#define NEB_OCT 5
#define NEB_AMP 0.96875
#define STAR_LAYERS 4
#define DISC_OCT 2
#endif

const mat3 NEB_M = mat3(0.00, 0.80, 0.60, -0.80, 0.36, -0.48, -0.60, -0.48, 0.64);

// Per-frame values shared with the helpers (set at the top of main).
float gPx;      // one render pixel in centered() units
float gTime;
float gRin, gRout, gSinI, gRotIn, gRotOut, gHeat, gHsR, gHsS;
vec4  gHs;      // x clock hot-spot angle, y its weight, z timer hot-spot angle, w its weight

float sq(float x) { return x * x; }
float dot2(vec2 v) { return dot(v, v); }
float wrapPi(float a) { return a - TAU * floor((a + PI) / TAU); }

/** Blackbody colour (chromaticity, max channel ~1, linear) for a temperature in kelvin. */
vec3 blackbody(float K) {
    float t = clamp(K, 1000.0, 40000.0) / 100.0;
    float r = t <= 66.0 ? 1.0 : 1.29293618606 * pow(max(t - 60.0, 1e-3), -0.1332047592);
    float g = t <= 66.0 ? 0.39008157876 * log(t) - 0.63184144378 : 1.12989086089 * pow(max(t - 60.0, 1e-3), -0.0755148492);
    float b = t >= 66.0 ? 1.0 : (t <= 19.0 ? 0.0 : 0.54320678911 * log(max(t - 10.0, 1e-3)) - 1.19625408914);
    vec3 c = clamp(vec3(r, g, b), 0.0, 1.0);
    return c * c;
}

/** Smooth value noise, four independent channels, one fetch. */
vec4 nz2(vec2 x) {
    vec2 i = floor(x), f = fract(x);
    f = f * f * (3.0 - 2.0 * f);
    return textureLod(uNoise, (i + f + 0.5) / 256.0, 0.0);
}
/** Smooth 3D value noise, four independent channels, two fetches. */
vec4 nz3(vec3 x) {
    vec3 i = floor(x), f = fract(x);
    f = f * f * (3.0 - 2.0 * f);
    vec2 uv = i.xy + vec2(37.0, 17.0) * i.z + f.xy + 0.5;
    vec4 a = textureLod(uNoise, uv / 256.0, 0.0);
    vec4 b = textureLod(uNoise, (uv + vec2(37.0, 17.0)) / 256.0, 0.0);
    return mix(a, b, f.z);
}

// ---- stars --------------------------------------------------------------------------------------------------------

/** One parallax layer: at most one star per cell, PSF never narrower than the (lensed) pixel footprint fw. */
vec3 starLayer(vec2 x, float cells, float seed, float fw, float gain, float twk) {
    vec2 g = x * cells + seed * 31.7;
    vec2 id = floor(g);
    vec2 f = fract(g) - 0.5;
    vec3 h = hash33(vec3(id, seed * 13.1));
    vec2 dv = f - (h.xy - 0.5) * 0.6;
    float s0 = 0.5 * gPx * cells;                       // tight points: PSF sigma ~0.5 px
    float s = max(s0, 0.5 * fw * cells);
    float k = s0 / s;
    float m = h.z;
    float b = gain * (0.05 + 3.4 * pow(m, 14.0)) * step(0.3, m);
    float core = exp(-dot(dv, dv) / (2.0 * s * s)) * k * k;
    float halo = exp(-length(dv) / (s * 3.0 + 0.015)) * 0.02 * step(0.95, m) * k;
    float tw = 1.0 + twk * sin(gTime * (1.7 + 4.0 * h.x) + h.y * 40.0);
    vec3 c = mix(mix(vec3(1.0, 0.62, 0.38), vec3(1.0, 0.95, 0.9), sat(h.y * 2.2)), vec3(0.62, 0.75, 1.0), sat(h.y * 2.2 - 1.2));
    return c * b * tw * (core + halo);
}

/** A young embedded star: tight core, soft halo, four diffraction spikes. */
vec3 youngStar(vec2 x, vec2 c, vec3 col, float I) {
    vec2 v = x - c;
    float r = length(v);
    float core = exp(-r * r / sq(1.6 * gPx));
    float halo = exp(-r / 0.025) * 0.12;
    vec2 vr = rot(0.26) * v;
    float w = 0.8 * gPx;
    float spikes = exp(-abs(vr.x) / w) * exp(-abs(vr.y) / 0.11) + exp(-abs(vr.y) / w) * exp(-abs(vr.x) / 0.11);
    return col * I * (core * 3.0 + halo + spikes * 0.35);
}

// ---- nebula -------------------------------------------------------------------------------------------------------

/** rg = emission-gas and dust fbm, normalised ~0..1. Stops after two octaves when neither can reach its threshold. */
vec2 nebFbm(vec3 q, float detail) {
    vec2 s = vec2(0.0);
    float a = 0.5;
    for (int k = 0; k < NEB_OCT; k++) {
        float w = k >= 2 ? a * detail : a;
        s += w * nz3(q).rg;
        if (k == 1) {
            float rem = NEB_AMP - 0.75;
            if (s.r + rem * 0.8 < 0.46 * NEB_AMP && s.g + rem * 0.8 < 0.53 * NEB_AMP) return (s + rem * 0.5) / NEB_AMP;
        }
        q = NEB_M * q * 2.03 + vec3(1.7, 9.2, 3.1);
        a *= 0.5;
    }
    return s / NEB_AMP;
}

// ---- accretion disc -----------------------------------------------------------------------------------------------

float discNoise(float rho, float a) {
    vec3 c = vec3(cos(a) * 2.4, sin(a) * 2.4, rho * 38.0);
    float n = nz3(c).r;
#if DISC_OCT > 1
    n = n * 0.58 + nz3(c * vec3(2.3, 2.3, 2.6) + vec3(7.0, 3.0, 1.0)).g * 0.42;
#endif
    return smoothstep(0.28, 0.78, n);                    // sharpen into distinct filaments and gaps
}

/** Disc radiance at disc-plane coords (y = far side). rgb HDR, a = opacity. Doppler beaming, blackbody profile. */
vec4 discLight(vec2 dpl) {
    float rho = length(dpl);
    float x = rho / gRin;
    if (x < 0.92 || rho > gRout * 1.02) return vec4(0.0);
    float phi = atan(dpl.x, dpl.y);                       // 0 = far side, increasing clockwise on screen
    float edge = smoothstep(0.96, 1.1, x) * (1.0 - smoothstep(gRout * 0.45, gRout, rho));
    float n = discNoise(rho, phi - gRotIn);
#if QUALITY >= 2
    n = mix(n, discNoise(rho, phi - gRotOut), smoothstep(gRin * 1.5, gRout * 0.8, rho));
#endif
    float streak = 0.1 + 1.9 * n * n;
    // Relativistic beaming: the right ansa approaches us (clockwise flow), the left recedes.
    float beta = min(0.62, 0.58 / sqrt(x));
    float vlos = beta * gSinI * dpl.x / max(rho, 1e-4);
    float g = sqrt(1.0 - beta * beta) / (1.0 - vlos);
    g *= mix(0.7, 1.0, sat((x - 1.0) * 0.5));              // gravitational redshift near the inner edge
    // Seconds hot spots: a bright knot with a cooling tail behind it.
    float dr = rho - gHsR;
    float rw = gHsS * gHsS;
    float a1 = wrapPi(phi - gHs.x);
    float a2 = wrapPi(phi - gHs.z);
    float hs1 = 4.5 * exp(-(sq(a1 * rho) + dr * dr) / rw)
              + 0.9 * exp(min(a1, 0.0) * 2.2) * sat(0.5 - a1 * rho / gHsS) * exp(-dr * dr / (rw * 0.6));
    float hs2 = 4.5 * exp(-(sq(a2 * rho) + dr * dr) / rw)
              + 0.9 * exp(min(a2, 0.0) * 2.2) * sat(0.5 - a2 * rho / gHsS) * exp(-dr * dr / (rw * 0.6));
    float hs = gHs.y * hs1 + gHs.w * hs2;
    float T = gHeat * pow(x, -0.75) * g * (1.0 + 0.4 * sat(hs));
    float I = (2.4 * pow(x, -1.8) * streak + hs) * edge * g * g * g;
    return vec4(blackbody(T) * I, edge * (0.3 + 0.55 * n));
}

// ---- orbiting bodies ----------------------------------------------------------------------------------------------

/** A small sphere lit from lp (premultiplied rgb, alpha). ringed > 0 adds a thin ring. */
vec4 orb(vec2 pos, vec2 c, float rad, vec2 lp, vec3 albedo, float lightI, float ringed) {
    vec2 v = (pos - c) / rad;
    float rr = length(v);
    float a = sat(0.5 - (rr - 1.0) * rad / gPx);
    float nzc = sqrt(max(1.0 - rr * rr, 0.0));
    vec3 n = vec3(v, nzc);
    vec2 lv = lp - c;
    vec3 L = normalize(vec3(lv, 0.25 * length(lv) + 1e-5));
    float dif = max(dot(n, L), 0.0);
    float band = 0.75 + 0.25 * sin(v.y * 9.0 + v.x * 1.5 + albedo.r * 10.0);
    vec3 c3 = albedo * band * dif * lightI + albedo * 0.015;
    c3 += mix(albedo, vec3(1.0), 0.5) * pow(1.0 - nzc, 3.0) * dif * 0.6 * lightI;
    vec4 o = vec4(c3 * a, a);
    if (ringed > 0.0) {
        vec2 rv = rot(0.35) * v;
        float rc = length(vec2(rv.x, rv.y / 0.3));
        float rb = smoothstep(1.35, 1.45, rc) * (1.0 - smoothstep(1.8, 1.95, rc));
        float front = rv.y < 0.0 ? 1.0 : 1.0 - a;
        float ra = rb * front * 0.6 * ringed;
        vec3 rcol = albedo * 0.5 * lightI * (0.4 + 0.6 * sat(dot(lv / max(length(lv), 1e-5), v / max(rr, 1e-3)) * -1.0 + 0.5));
        o = vec4(o.rgb * (1.0 - ra) + rcol * ra, o.a + ra * (1.0 - o.a));
    }
    return o;
}

// ---- main ---------------------------------------------------------------------------------------------------------

void main() {
    vec2 frag = gl_FragCoord.xy;
    float minRes = min(uRes.x, uRes.y);
    gPx = 2.0 / minRes;
    gTime = uTime;
    float t = uTime;
    float mot = sat(uMotion);
    float rate = mix(0.35, 1.0, mot);
    float veil = sat(uVeil);
    float E = sat(uEnergy);
    float aspX = uRes.x / minRes, aspY = uRes.y / minRes;
    vec2 p = centered(frag);

    // ---- mode weights: a ringing alarm pulls in the ALARM composition whatever the mode ----
    float ring = sat(uAlarm.y);
    float ringS = smoothstep(0.0, 1.0, ring);
    vec4 W = uModeW * (1.0 - ring) + vec4(0.0, ring, 0.0, 0.0);
    float wC = W.x, wA = W.y, wT = W.z, wS = W.w;

    // ---- layout (portrait: hole above the numerals; wide: to the right; square-ish: behind) ----
    vec2 hero = uHero.z > 0.0 ? centered(uHero.xy) : vec2(0.0, -0.05);
    float lAbove = smoothstep(1.15, 1.45, aspY);
    float lRight = smoothstep(1.45, 1.75, aspX);
    float lBehind = sat(1.0 - lAbove - lRight);
    float bScale = lAbove + 0.8 * lRight + 1.15 * lBehind;
    vec2 base = hero + lAbove * vec2(0.0, 1.0) + lRight * vec2(1.3, 0.04);
    base.y = min(base.y, aspY - 0.5);
    base.x = min(base.x, aspX - 0.6 * bScale);
    vec2 cornerA = vec2(-aspX + 0.45, aspY - 0.42);

    float tFrac = uTimer.z < 0.5 ? 1.0 : sat(uTimer.x);
    float drain = 1.0 - tFrac;
    float urg = sat(uTimer.w);

    vec2 cBH = base * (wC + wS) + cornerA * wA + hero * wT;
    float rs = bScale * (0.13 * wC + 0.045 * wA) + mix(0.15, 0.34, drain) * wT;
    float hasBH = sat(rs / 0.012);
    float routC = 0.55 * bScale;
    gRin = max(rs * 1.35, 0.015);
    gRout = max(bScale * (0.55 * wC + 0.2 * wA + 0.22 * wS) + mix(0.8, 0.5, drain) * wT, gRin * 1.35);
    float discAmt = (wC + 0.75 * wA + wT * (0.3 + 0.7 * tFrac) + 0.18 * wS) * (1.0 + 0.5 * E);
    float cosI = 0.36 * wC + 0.24 * wA + 0.22 * wT + 0.30 * wS;
    float ci = max(cosI, 0.05);
    gSinI = sqrt(1.0 - ci * ci);
    float tilt = -0.14 + mot * 0.03 * sin(t * 0.037);
    gRotIn = mod(t * 0.9 * rate, TAU);
    gRotOut = mod(t * 0.32 * rate, TAU);
    gHeat = 9500.0 * (1.0 + 0.15 * E);
    gHsR = mix(gRin, gRout, 0.32);
    gHsS = 0.022 * bScale + 0.03 * gRin;
    gHs = vec4(uClock.z / 60.0 * TAU, wC + 0.5 * wA, mod(uTimer.y, 60.0) / 60.0 * TAU, wT * step(0.5, uTimer.z) * 0.9);

    // ---- lensing: black hole, finger, numerals, shock waves ----
    vec2 d = p - cBH;
    float r = length(d);
    float thE = rs * 1.55 + 0.02 * wS;
    vec2 srcBH = p - d * (thE * thE) / max(r * r, rs * rs * 0.8 + 1e-4);

    vec2 tp = centered(uTouch.xy);
    float well = max(sat(uTouch.z), 0.5 * exp(-max(uTouch.w, 0.0) * 0.9)) * (1.0 - 0.5 * veil);
    vec2 dtv = p - tp;
    float rt2 = dot(dtv, dtv);
    float thT = 0.1 * well;
    vec2 src = srcBH - dtv * (thT * thT) / (rt2 + 0.005);

    vec4 ts = textSample(frag);
    float spread = max(uTextSpread, 1.0);
    float td = (0.5 - ts.r) * 2.0 * spread;
    float td2 = (0.5 - ts.g) * 2.0 * spread;
#if QUALITY >= 1
    vec2 tg = textGrad(frag);
#else
    vec2 tg = vec2(dFdx(td), dFdy(td));
#endif
    vec2 tn = tg / max(length(tg), 1e-3);
    float tFade = sat((spread - td) / (0.35 * spread));
    float tProx = exp(-max(td, 0.0) / (0.4 * spread)) * tFade;
    src -= tn * tProx * spread * gPx * (0.9 + 0.8 * E) * (1.0 - 0.5 * veil);

    int kind = int(uBurstKind + 0.5);
    float bAge = max(uBurst.z, 0.0);
    float bStr = max(uBurst.w, 0.0);
    float isNova = kind == 6 ? 1.0 : 0.0;
    float novaI = isNova * min(bStr, 1.5) * exp(-bAge * 0.42);
    float novaR = 2.4 * (1.0 - exp(-bAge * 0.55));
    float lapAge = max(uStopwatch.w, 0.0);
    float lapI = wS * exp(-lapAge * 1.25);
    float lapR = lapAge * 0.8;
    vec2 bp = centered(uBurst.xy);
    vec2 db = p - bp;
    float rb = length(db);
    float burI = (1.0 - isNova) * bStr * exp(-bAge * 1.8);
    float burR = kind == 4 ? max(0.7 - bAge * 0.9, 0.0) : bAge * 0.85;
    vec2 dn = d / max(r, 1e-4);
    src -= dn * (novaI * 0.035 * exp(-sq((r - novaR) / 0.06)) + lapI * 0.02 * exp(-sq((r - lapR) / 0.04)));
    src -= (db / max(rb, 1e-4)) * burI * 0.015 * exp(-sq((rb - burR) / 0.05));

    // Camera: the world slides with the mode drag, plus a slow drift.
    vec2 pan = vec2(uModePos * 0.22, uModePos * 0.035) * rate + mot * 0.025 * vec2(sin(t * 0.029), cos(t * 0.021));

    // ---- derivatives (uniform control flow) ----
    vec2 fws = fwidth(src);
    float fw = min(max(fws.x, fws.y), 0.25);
    mat2 toDisc = rot(-tilt);
    mat2 fromDisc = rot(tilt);
    vec2 q = toDisc * d;
    vec2 dpl = vec2(q.x, q.y / ci);
    vec2 qs = toDisc * (srcBH - cBH);
    vec2 dpls = vec2(qs.x, qs.y / ci);
    float rho = length(dpl);
    float fwRho = fwidth(rho);
    float beamA = uStopwatch.z * TAU;
    vec2 ax = vec2(sin(beamA), cos(beamA));
    float ct = dot(d, ax) / max(r, 1e-4);
    float kk = log(max(r / max(1.0 - ct * ct, 1e-3), 1e-4) / (0.045 * bScale)) * 1.7;
    float fwK = fwidth(kk);
    float jit = textureLod(uNoise, frag / 256.0, 0.0).a;

    // ---- stars ----
    float twk = 0.28 * mot * (1.0 - veil);
    vec3 stars = starLayer(src + pan * 0.55, 6.0, 1.0, fw, 1.3, twk)
               + starLayer(src + pan * 0.32, 15.0, 2.0, fw, 0.75, twk);
#if STAR_LAYERS >= 3
    stars += starLayer(src + pan * 0.18, 34.0, 3.0, fw, 0.45, twk);
#endif
#if STAR_LAYERS >= 4
    stars += starLayer(rot(0.4) * src + pan * 0.08, 72.0, 4.0, fw, 0.3, twk);
#endif
    stars *= (1.0 - 0.6 * veil) * (1.0 - 0.55 * ringS);

    // ---- nebula space: swirled toward the hole (more as the timer drains) ----
    vec2 ds = src - cBH;
    float swirlK = 0.2 * wC + 0.08 * wA + (0.25 + 1.5 * drain) * wT + 0.12 * wS;
    vec2 X = cBH + rot(swirlK * 0.3 / (length(ds) + 0.18)) * ds;
    vec2 Xp = X + pan * 0.45;
    const vec2 bandDir = vec2(0.62, 0.785);
    const vec2 bandN = vec2(-0.785, 0.62);
    const vec2 X0 = vec2(0.05, 0.1);
    vec4 low = nz2(Xp * 0.55 + vec2(41.0, 7.0));
    float bv = dot(Xp - X0, bandN) + (low.r - 0.5) * 0.9;
    float band = exp(-bv * bv * 1.6);
    float shape = 0.22 + 0.95 * band;
    float dustShape = 0.25 + band;
    vec3 colNear = mix(vec3(1.0, 0.16, 0.30), vec3(1.0, 0.52, 0.16), smoothstep(0.35, 0.7, low.g));   // H-alpha / SII
    vec3 colFar = mix(vec3(0.10, 0.70, 0.86), vec3(0.45, 0.22, 1.0), smoothstep(0.3, 0.7, low.b));    // OIII / violet

    // Lights in the volume.
    vec3 amb = vec3(0.07, 0.07, 0.09) * (1.0 + 0.7 * E);
    vec3 bhL = vec3(1.0, 0.68, 0.42) * (discAmt * 1.1 * hasBH) + vec3(0.8, 0.85, 1.0) * novaI * 5.0 * exp(-bAge * 0.5);
    float dbh2 = dot(ds, ds);
    vec2 ys1 = X0 - bandDir * 1.05 + bandN * 0.10;
    vec2 ys2 = X0 + bandDir * 0.42 - bandN * 0.08;
    vec2 ys3 = X0 + bandDir * 1.35 + bandN * 0.10;
    vec3 yd2 = vec3(dot2(Xp - ys1), dot2(Xp - ys2), dot2(Xp - ys3));
    const vec3 YZ = vec3(0.42, 0.62, 0.35);
    const vec3 yc1 = vec3(0.65, 0.78, 1.0) * 0.9;
    const vec3 yc2 = vec3(1.0, 0.82, 0.62) * 0.65;
    const vec3 yc3 = vec3(0.75, 0.85, 1.0);

    // Alarm geometry: planet limb under the numerals, sun climbing toward it.
    float Rp = 1.15 + 0.55 * aspX;
    float limbY = max(hero.y - 0.55, -aspY + 0.3);
    vec2 pc = vec2(hero.x + 0.35, limbY - Rp - (1.0 - wA) * 0.35);
    float hasAlarm = uAlarm.x >= 0.0 ? 1.0 : 0.0;
    float nearA = hasAlarm * (1.0 - sat(uAlarm.x / 12.0));
    float elev = mix(mix(-0.32, -0.035, nearA * nearA), 0.21, ringS);
    const vec2 sunDir = vec2(-0.19867, 0.98007);   // 0.2 rad left of the zenith
    vec2 sunPos = pc + sunDir * (Rp + elev);
    float sunR = 0.062 * (1.0 + 0.3 * ringS);
    float sunLift = smoothstep(-0.36, 0.03, elev) * wA;
    vec3 sunL = vec3(1.0, 0.74, 0.5) * (sunLift * 0.7 + ringS * 4.0 * wA);
    float dsun2 = dot2(X - sunPos);

    // Pulsar beams (sweep once per second with the stopwatch).
    float run = sat(uStopwatch.y);
    float angP = atan(d.x, d.y);
    float db1 = wrapPi(angP - beamA), db2 = wrapPi(angP - beamA - PI);
    float bw = 0.075 + 0.01 / (r + 0.02);
    float beam = (exp(-db1 * db1 / (bw * bw)) + exp(-db2 * db2 / (bw * bw))) / (1.0 + r * 2.0) * wS * (0.35 + 0.65 * run);
    vec3 beamL = vec3(0.45, 0.75, 1.0) * beam * 3.5;

    float detail = 1.0 - 0.6 * veil;
    float evA = TAU * fract(t / 14400.0);           // the gas slowly turns through the slab (periodic, 4 h)
    mat2 evR = rot(evA);
    vec3 neb = vec3(0.0);
    float T = 1.0;
#if NEB_STEPS > 0
    float dz = 1.0 / float(NEB_STEPS);
    for (int i = 0; i < NEB_STEPS; i++) {
        float z = (float(i) + jit) * dz;
        vec3 pos = vec3(X + pan * (0.75 - 0.5 * z), z * 1.25);
        pos.xz = evR * (pos.xz - vec2(5.0, 0.6)) + vec2(5.0, 0.6);
        vec2 f = nebFbm(pos * vec3(1.35, 1.35, 1.0) + vec3(11.0, 4.0, 0.0), detail);
        float zc = z - 0.5;
        float zp = 1.0 - zc * zc * 2.0;
        float dens = pow(sat((f.r - 0.47) * 4.0), 1.6) * shape * zp;
        float dust = sat((f.g - 0.53) * 5.0) * dustShape * zp;
        vec3 li = amb
            + bhL / (1.0 + 16.0 * (dbh2 + zc * zc))
            + sunL / (1.0 + 2.5 * (dsun2 + sq(z - 0.15)))
            + beamL * exp(-zc * zc * 5.0)
            + yc1 / (1.0 + 60.0 * (yd2.x + sq(z - YZ.x)))
            + yc2 / (1.0 + 60.0 * (yd2.y + sq(z - YZ.y)))
            + yc3 / (1.0 + 60.0 * (yd2.z + sq(z - YZ.z)));
        vec3 em = (mix(colNear, colFar, z) * dens + vec3(0.55, 0.42, 0.34) * dust * 0.12) * li;
        neb += T * em * (dz * 1.6);
        T *= exp(-(dens * 1.1 + dust * 5.0) * dz * 1.2);
    }
#else
    {
        vec2 qn = Xp * 1.35 + vec2(11.0, 4.0) + 2.2 * vec2(cos(evA), sin(evA));
        vec4 s = vec4(0.0);
        float a = 0.5;
        for (int k = 0; k < NEB_OCT; k++) {
            s += a * (k >= 2 ? detail : 1.0) * nz2(qn);
            qn = rot(0.6) * qn * 2.03 + 5.3;
            a *= 0.5;
        }
        s /= NEB_AMP;
        float dens = pow(sat((s.r - 0.47) * 4.0), 1.6) * shape;
        float dust = sat((s.g - 0.53) * 5.0) * dustShape;
        vec3 li = amb + bhL / (1.0 + 16.0 * dbh2) + sunL / (1.0 + 2.5 * (dsun2 + 0.12)) + beamL
            + yc1 / (1.0 + 60.0 * yd2.x) + yc2 / (1.0 + 60.0 * yd2.y) + yc3 / (1.0 + 60.0 * yd2.z);
        neb = (mix(colNear, colFar, s.b) * dens + vec3(0.55, 0.42, 0.34) * dust * 0.12) * li * 0.9;
        T = exp(-(dens * 1.1 + dust * 5.0) * 0.75);
    }
#endif

    // Clear the gas from behind the hero numerals (less fog, more contrast); stars stay.
    vec2 heroHalf = uHero.z > 0.0 ? uHero.zw * gPx : vec2(0.6, 0.25);
    vec2 hbox = max(abs(p - hero) - heroHalf, 0.0);
    neb *= 1.0 - 0.6 * exp(-length(hbox) / 0.22);
    vec3 col = vec3(0.0012, 0.0015, 0.0042) + stars * T + neb;
    col += (youngStar(Xp, ys1, yc1, 2.2) + youngStar(Xp, ys2, yc2, 1.6) + youngStar(Xp, ys3, yc3, 2.6)) * sqrt(T) * (1.0 - 0.5 * veil);
    col += vec3(0.05, 0.03, 0.02) * ringS;                                     // dawn sky glow

    // ---- ALARM: sun, corona, planet, atmosphere ----
    if (wA > 0.002) {
        vec2 sd = p - sunPos;
        float sr = length(sd);
        vec2 pd = p - pc;
        float pl = length(pd);
        float dP = pl - Rp;
        float planet = sat(0.5 - dP / gPx);
        float sunDisc = sat(0.5 - (sr - sunR) / gPx);
        float ld = sqrt(max(1.0 - sq(sr / sunR), 0.0));
        vec3 sunC = blackbody(5600.0 + 1500.0 * ringS) * (14.0 + 10.0 * ringS) * (0.55 + 0.45 * ld);
        float strm = nz2(sd / max(sr, 1e-4) * 3.2 + vec2(0.0, t * 0.03 * mot)).r;
        float corona = (0.35 + 1.3 * strm * strm) * exp(-max(sr - sunR, 0.0) / (0.045 + 0.32 * ringS)) * (0.25 + 3.0 * ringS);
        float glow = exp(-sr * 6.0) * 0.5 + exp(-sr * 22.0) * 1.2;
        col += (sunC * sunDisc + vec3(1.0, 0.72, 0.45) * (corona + glow) * (1.0 - sunDisc)) * wA * (1.0 - planet);

        vec2 pdir = pd / max(pl, 1e-4);
        float la = acos(clamp(dot(pdir, sunDir), -1.0, 1.0));
        float prox = exp(-la * la / 0.018) + 0.35 * exp(-la * la / 0.2);
        float crescent = exp(min(dP, 0.0) / 0.06) * prox * sunLift;
        vec4 pn = nz2(vec2(pd.x * 9.0, pd.y * 30.0) / Rp + 3.0);
        vec3 surf = vec3(0.004, 0.005, 0.008) + vec3(0.9, 0.55, 0.35) * crescent * (0.5 + 0.8 * pn.r) * (0.4 + 2.0 * ringS);
        col = mix(col, surf, planet * wA);
        float atmOut = exp(-max(dP, 0.0) / 0.028) * (1.0 - planet);
        float atmIn = exp(min(dP, 0.0) / 0.01) * planet;
        vec3 atmC = mix(vec3(0.16, 0.34, 1.0), vec3(1.0, 0.42, 0.14), sat(prox * 1.4));
        col += atmC * (atmOut + 0.8 * atmIn) * (0.05 + sunLift * (0.3 + 3.2 * prox * (0.45 + ringS))) * wA;
        float vis = smoothstep(-sunR, sunR, elev);
        col += vec3(1.0, 0.75, 0.5) * exp(-abs(p.y - sunPos.y) / 0.005) * exp(-abs(p.x - sunPos.x) / (0.35 + 0.9 * ringS))
             * vis * 0.5 * wA;
    }

    // ---- black hole: far bodies, lensed far disc, shadow, photon ring, near disc, near bodies ----
    float shadow = sat(0.5 - (r - rs) / gPx) * hasBH;
    float farW = smoothstep(-gPx, gPx, q.y);
    float lightB = 1.8 * discAmt * hasBH + 0.05;
    float hourAng = mod(uClock.x, 12.0) / 12.0 * TAU;
    float minAng = uClock.y / 60.0 * TAU;
    float Rh = routC * 1.2, Rm = routC * 1.5;
    vec2 hD = vec2(sin(hourAng), cos(hourAng)) * Rh;
    vec2 mD = vec2(sin(minAng), cos(minAng)) * Rm;
    float hFar = smoothstep(-0.15, 0.15, hD.y / Rh);
    float mFar = smoothstep(-0.15, 0.15, mD.y / Rm);
    vec4 hb = vec4(0.0), mb = vec4(0.0);
    if (wC > 0.002) {
        vec2 hP = cBH + fromDisc * vec2(hD.x, hD.y * ci);
        vec2 mP = cBH + fromDisc * vec2(mD.x, mD.y * ci);
        float hR = 0.048 * bScale * (1.0 - 0.12 * cos(hourAng) * gSinI);
        float mR = 0.028 * bScale * (1.0 - 0.12 * cos(minAng) * gSinI);
        hb = orb(mix(p, srcBH, hFar), hP, hR, cBH, vec3(0.95, 0.62, 0.38), lightB, 1.0) * wC;
        mb = orb(mix(p, srcBH, mFar), mP, mR, cBH, vec3(0.55, 0.75, 1.0), lightB, 0.0) * wC;
        col = col * (1.0 - hb.a * hFar) + hb.rgb * hFar;
        col = col * (1.0 - mb.a * mFar) + mb.rgb * mFar;
    }

    float discA = sat(discAmt);
    float wLens = max(smoothstep(-gPx, gPx, qs.y), sat((thE - r) / (2.0 * gPx)));
    if (wLens > 0.0) {
        vec4 dl = discLight(dpls);
        col = col * (1.0 - dl.a * wLens * 0.85 * discA) + dl.rgb * wLens * discAmt * 0.9;
    }
    col *= 1.0 - shadow;
    float prW = max(gPx * 0.9, rs * 0.014);
    col += vec3(1.0, 0.86, 0.68) * 2.4 * exp(-sq((r - rs * 1.035) / prW)) * hasBH
         * (1.0 + 0.6 * q.x / max(r, 1e-4) * gSinI) * (0.4 + 0.6 * discA);
    float wNear = 1.0 - farW;
    if (wNear > 0.0) {
        vec4 dd = discLight(dpl);
        col = col * (1.0 - dd.a * wNear * 0.85 * discA) + dd.rgb * wNear * discAmt;
    }

    // Clock face hints: faint orbits and twelve tick stars on the minute orbit (quarters brighter).
    float phiP = atan(dpl.x, dpl.y);
    if (wC > 0.002) {
        float ow = fwRho * 1.1 + 1e-5;
        float orbit = (exp(-sq((rho - Rh) / ow)) + exp(-sq((rho - Rm) / ow))) * 0.035;
        float tq = phiP / TAU * 12.0;
        float tk = abs(fract(tq + 0.5) - 0.5) * (TAU / 12.0) * rho;
        float quarter = mod(floor(tq + 0.5), 3.0) < 0.5 ? 1.8 : 1.0;
        float ticks = exp(-(tk * tk + sq(rho - Rm)) / sq(0.006 * bScale + gPx)) * 0.5 * quarter;
        col += vec3(0.75, 0.7, 1.0) * (orbit + ticks) * wC * (1.0 - shadow) * (1.0 - 0.5 * veil);
        col = col * (1.0 - hb.a * (1.0 - hFar)) + hb.rgb * (1.0 - hFar);
        col = col * (1.0 - mb.a * (1.0 - mFar)) + mb.rgb * (1.0 - mFar);
    }

    // ---- TIMER: matter spiralling into the horizon ----
    if (wT > 0.002) {
        float lr = log(max(rho, 1e-3));
        float phase = mod(t * 0.3 * rate, TAU) + urg * (-uTimer.y) * 2.2;
        float arms = pow(max(0.5 + 0.5 * sin(2.0 * phiP + 4.5 * lr + phase), 0.0), 5.0);
        float clump = nz2(dpl * 7.0 + 3.0).r;
        float radial = smoothstep(gRin * 0.9, gRin * 1.3, rho) * exp(-(rho - gRin) / 0.32);
        float heatI = exp(-max(rho - gRin, 0.0) / 0.12);
        vec3 ac = blackbody(2600.0 + 6500.0 * heatI) * (0.25 + 2.6 * heatI);
        col += ac * arms * (0.4 + 1.2 * clump) * radial * wT * (0.5 + 1.5 * urg) * (0.35 + 0.65 * drain) * (1.0 - shadow * farW);
    }

    // ---- STOPWATCH: pulsar, beams, magnetosphere, lap shocks ----
    if (wS > 0.002) {
        float flash = exp(-min(uStopwatch.z, 1.0 - uStopwatch.z) * 26.0) * run * mot;
        vec3 pcol = vec3(0.62, 0.8, 1.0);
        col += pcol * beam * (0.55 + 0.5 * E);
        float ns = exp(-r * r / sq(0.011 * bScale)) * 10.0 + exp(-r / (0.035 * bScale)) * (0.7 + 1.6 * flash);
        col += pcol * ns * wS;
        float dlk = abs(fract(kk + 0.5) - 0.5);
        float line = sat(1.0 - dlk / max(fwK * 1.5, 0.04)) * sat(0.06 / max(fwK, 1e-4));
        float mag = line * step(0.0, kk) * (1.0 - smoothstep(3.0, 4.5, kk)) * exp(-r * 2.0);
        col += vec3(0.5, 0.4, 1.0) * mag * 0.25 * wS * (1.0 + flash);
        float lw = max(0.012, 1.5 * gPx);
        col += vec3(0.55, 0.85, 1.0) * lapI * (2.2 * exp(-sq((r - lapR) / lw)) + 0.25 * exp(-max(lapR - r, 0.0) / 0.1) * sat((lapR - r) / lw + 0.5));
    }

    // ---- bursts: supernova on timer completion, ripples otherwise ----
    if (novaI > 0.001) {
        float nw = 0.02 + 0.03 * bAge;
        float rag = 0.5 + nz2(dn * 5.0 + 9.0).r;
        vec3 nov = vec3(0.65, 0.82, 1.0) * 3.0 * exp(-sq((r - novaR) / nw)) * rag
                 + vec3(1.0, 0.45, 0.2) * exp(-sq((r - novaR * 0.86) / (nw * 2.5))) * rag
                 + vec3(1.0, 0.85, 0.7) * exp(-bAge * 3.5) * exp(-r * 2.5) * 6.0 * mot;
        col += nov * novaI;
    }
    if (burI > 0.001) {
        vec3 bc = kind == 2 ? vec3(1.0, 0.72, 0.35) : kind == 3 ? vec3(1.0, 0.35, 0.25) : kind == 4 ? vec3(0.4, 0.8, 1.0)
                : kind == 7 ? vec3(1.0, 0.85, 0.55) : kind == 8 ? vec3(1.0, 0.6, 0.35) : kind == 9 ? vec3(1.0, 0.95, 0.9)
                : vec3(0.6, 0.45, 1.0);
        float bw2 = 0.012 + 0.02 * bAge;
        col += bc * burI * (1.4 * exp(-sq((rb - burR) / bw2)) + 0.6 * exp(-rb * 9.0) * exp(-bAge * 4.0) * mot);
    }

    // ---- touch: a gravity well (dark core, faint Einstein ring) ----
    col *= 1.0 - 0.45 * well * exp(-rt2 / 0.0016);
    col += vec3(0.55, 0.4, 1.0) * well * 0.35 * exp(-sq((sqrt(rt2) - thT * 1.1) / 0.012));

    // ---- numerals: incandescent plasma ----
    vec3 accent = wC * vec3(0.62, 0.3, 1.0) + wA * vec3(1.0, 0.5, 0.28)
                + wT * mix(vec3(0.3, 0.62, 1.0), vec3(1.0, 0.28, 0.16), urg) + wS * vec3(0.28, 0.85, 1.0);
    // Razor edge: AA over ~0.8 of the actual screen-space SDF slope (fwidth), not a fixed pixel.
    float aaW = clamp(fwidth(td), 0.35, 1.5) * 0.8;
    float fill = sat(0.5 - td / aaW);
    float depth = max(-td, 0.0);
    float ph = sat(ts.b);
    vec2 hp = heroSpace(frag);
    float flow = t * 0.6 * mot;
    vec4 pa = nz2(hp * 11.0 + vec2(ts.a * 41.0, -flow));
    vec4 pb = nz2(hp * 27.0 + vec2(flow * 0.7, ts.a * 13.0));
    float plasma = 0.8 + 0.4 * pa.r * pb.g * 2.0;
    // Hairline white-hot core from ~0.5 px inside the edge; the coloured sheath is only the outermost sliver.
    float core = smoothstep(0.2, 1.1, depth);
    vec3 sheath = mix(vec3(1.0, 0.62, 0.32), accent, 0.4) * 3.2 * plasma;
    vec3 hot = vec3(1.0, 0.97, 0.94) * (8.0 + 3.0 * ph);
    vec3 numC = mix(sheath, hot, core) * fill;
    // Tight corona: ~1.5 px decay, low amplitude (well under 0.4 of the stroke energy).
    float glow = exp(-max(td, 0.0) / max(1.4, 0.11 * spread)) * tFade * (1.0 - fill);
    vec3 corona = accent * glow * (0.55 + 0.4 * E + 1.2 * ph) * (0.8 + 0.3 * pa.g);
    // Dark moat: the backdrop is compressed and darkened around the strokes so the plasma pops in every mode.
    float halo = exp(-max(td, 0.0) / (0.5 * spread)) * tFade;
    col *= mix(1.0, 1.0 / (1.0 + 2.5 * luma(col)), halo);
    col *= (1.0 - fill) * (1.0 - 0.65 * halo);
    col += (numC + corona) * (1.0 - 0.35 * veil);

    // Secondary text: crisp cool starlight, a hairline of accent, a dark moat.
    float fill2 = sat(0.5 - td2 / (clamp(fwidth(td2), 0.35, 1.5) * 0.8));
    float near2 = sat((spread - td2) / (0.35 * spread));
    float glow2 = exp(-max(td2, 0.0) / max(1.2, 0.08 * spread)) * near2 * (1.0 - fill2);
    float halo2 = exp(-max(td2, 0.0) / (0.35 * spread)) * near2;
    col *= (1.0 - fill2) * (1.0 - 0.55 * halo2);
    col += vec3(0.88, 0.92, 1.0) * 1.5 * fill2 + accent * 0.18 * glow2;

    col *= 1.0 - 0.55 * veil;
    fragColor = vec4(max(col, vec3(0.0)), 1.0);
}
