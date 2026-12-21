// =====================================================================================================================
// ORRERY — "Grand Complication". Luxury horology in macro: a living watch movement under a sapphire crystal.
//
// A 2.5D layered scene. Every part is an analytic SDF that also returns its gradient (sdg = vec3(distance, grad.xy)),
// composited back-to-front into ONE surface per pixel (material, normal, brush tangent, key-light visibility, AO,
// emission) which is then shaded once: anisotropic GGX for a warm key light and a cool rim light plus an analytic
// studio environment (key softbox, rim strip, a light tent with the lens hole at the zenith).
// Shadows: each raised part casts onto the stack below it with a first-order (Taylor) shift of its own SDF toward the
// key light; the penumbra grows with the height difference. The numerals cast a true shadow (offset SDF lookup).
// Heights are scene units (the shorter half-screen side = 1); they drive parallax (camera drift) and shadow length.
//
// The dial is centred on the hero numerals. Modes are an iris of concentric plates: each mode owns an annulus of the
// dial sized by its weight (CLOCK innermost), so a drag between modes opens one plate as the other closes.
//   CLOCK     midnight-blue guilloché, three rotating rings (hours/minutes/seconds) with lance pointers, a tourbillon.
//   ALARM     a celestial complication: aventurine sky disc with sun and moon behind a rose-gold horizon; the sun
//             approaches the horizon as the alarm nears and the ringing ramp is a sunrise flooding the movement.
//   TIMER     an open mainspring barrel unwinding with the time left, a luminous power-reserve arc draining.
//   STOPWATCH a chronograph: sweeping centre seconds, 30-minute and 1-second sub-dials, a column wheel in the movement.
// Outside the dial: perlage plate, gear train, Côtes de Genève bridges, ruby jewels, blued screws, balance + escapement.
// =====================================================================================================================

#if QUALITY == 0
#define Q_ENV_TAPS 1
#define Q_BEAM_STEPS 0
#define Q_COILS 7
#define Q_SPRING 5
#define Q_DETAIL 0
#elif QUALITY == 1
#define Q_ENV_TAPS 1
#define Q_BEAM_STEPS 0
#define Q_COILS 9
#define Q_SPRING 7
#define Q_DETAIL 1
#elif QUALITY == 2
#define Q_ENV_TAPS 3
#define Q_BEAM_STEPS 8
#define Q_COILS 12
#define Q_SPRING 9
#define Q_DETAIL 2
#else
#define Q_ENV_TAPS 3
#define Q_BEAM_STEPS 16
#define Q_COILS 14
#define Q_SPRING 11
#define Q_DETAIL 3
#endif

// heights (scene units)
#define H_PLATE  -0.100
#define H_WHEEL  -0.072
#define H_FORK   -0.066
#define H_BAL    -0.058
#define H_SPRING -0.052
#define H_BRIDGE -0.036
#define H_JEWEL  -0.031
#define H_DIAL    0.000
#define H_SEAM    0.009
#define H_CHAP    0.012
#define H_BATON   0.015
#define H_BEZEL   0.040
#define H_NUM     0.036

// specular colours (metals) — linear F0
const vec3 M_GOLD  = vec3(1.00, 0.76, 0.40);
const vec3 M_ROSE  = vec3(0.98, 0.66, 0.54);
const vec3 M_WGOLD = vec3(0.86, 0.85, 0.82);
const vec3 M_RHOD  = vec3(0.74, 0.74, 0.76);
const vec3 M_STEEL = vec3(0.56, 0.57, 0.58);
const vec3 M_RUTH  = vec3(0.30, 0.30, 0.31);
const vec3 M_BLUED = vec3(0.07, 0.15, 0.50);
const vec3 M_NIGHT = vec3(0.022, 0.050, 0.150);   // deep midnight enamel
const vec3 M_SLATE = vec3(0.060, 0.060, 0.066);
const vec3 M_BLACK = vec3(0.030, 0.030, 0.036);   // black lacquer
const vec3 M_GUN   = vec3(0.15, 0.15, 0.16);
const vec3 M_PIT   = vec3(0.045, 0.045, 0.052);   // blackened barrel floor

// ---- per-frame state (set at the top of main) -----------------------------------------------------------------------
float gPx;        // scene units per pixel
float gMinRes;
vec2  gC;         // dial centre (units)
float gRd;        // dial radius (units)
float gSc;        // movement scale (gRd / 0.92)
vec2  gTilt;      // parallax shift per unit height
vec2  gShadow;    // shadow shift per unit height (toward the key light)
vec3  gKeyDir;
vec3  gKeyCol;
vec3  gRimDir;
vec3  gRimCol;
vec3  gAmbCol;
float gRough;     // roughness lift (veil defocus)
float gBal;       // balance-wheel angle
float gBalW;      // its angular velocity, rad/s
float gBeat;      // escapement beats (continuous)
float gTrain;     // gear-train phase
float gSpin;      // burst spin impulse (rises and returns to 0)
float gMask;      // coverage multiplier for the current mode's plate (iris)
float gHero;      // 0..1 soft mask of the hero numerals' box (per pixel)
float gHeroSd;    // signed distance to the hero box (units)
float gTuck;      // 0..1: tuck the balance away from the bottom controls (TIMER / STOPWATCH, portrait)

// ---- surface stack --------------------------------------------------------------------------------------------------
struct Surf { vec3 f0; vec3 dif; vec3 emit; vec3 n; vec2 t; float rough; float aniso; float h; float vis; float ao; };

Surf mkSurf(vec3 f0, vec3 dif, float rough, float h) {
    Surf s;
    s.f0 = f0; s.dif = dif; s.emit = vec3(0.0); s.n = vec3(0.0, 0.0, 1.0); s.t = vec2(1.0, 0.0);
    s.rough = rough; s.aniso = 0.0; s.h = h; s.vis = 1.0; s.ao = 1.0;
    return s;
}

/** Lays surface l over the stack with coverage a (times the iris mask). */
void layer(inout Surf s, Surf l, float a) {
    a *= gMask;
    if (a <= 0.0) return;
    s.f0 = mix(s.f0, l.f0, a); s.dif = mix(s.dif, l.dif, a); s.emit = mix(s.emit, l.emit, a);
    s.n = mix(s.n, l.n, a); s.t = mix(s.t, l.t, a); s.rough = mix(s.rough, l.rough, a);
    s.aniso = mix(s.aniso, l.aniso, a); s.h = mix(s.h, l.h, a); s.vis = mix(s.vis, l.vis, a); s.ao = mix(s.ao, l.ao, a);
}

/** A part at height h whose sdg at this pixel is g casts a soft key-light shadow and contact AO on the stack below. */
void castOnB(inout Surf s, vec3 g, float h, float k, float blur) {
    float dh = h - s.h;
    if (dh <= 0.0) return;
    k *= gMask;
    float ds = g.x + dot(g.yz, gShadow * dh);
    float pen = dh * 0.55 + gPx + blur;
    s.vis *= 1.0 - k * sat(0.5 - ds / pen);
    s.ao *= 1.0 - 0.5 * k * exp(-max(g.x, 0.0) / (dh * 1.2 + gPx));
}
void castOn(inout Surf s, vec3 g, float h, float k) { castOnB(s, g, h, k, 0.0); }

// ---- SDF with gradient ----------------------------------------------------------------------------------------------
vec3 sgCircle(vec2 p, float r) { float l = length(p); return vec3(l - r, p / max(l, 1e-5)); }
vec3 sgAnnulus(vec2 p, float r0, float r1) {
    float l = length(p); vec2 n = p / max(l, 1e-5);
    float a = r0 - l, b = l - r1;
    return a > b ? vec3(a, -n) : vec3(b, n);
}
vec3 sgSeg(vec2 p, vec2 a, vec2 b, float r) {
    vec2 pa = p - a, ba = b - a;
    float h = sat(dot(pa, ba) / dot(ba, ba));
    vec2 d = pa - ba * h; float l = length(d);
    return vec3(l - r, d / max(l, 1e-5));
}
vec3 sgU(vec3 a, vec3 b) { return a.x < b.x ? a : b; }
vec3 sgI(vec3 a, vec3 b) { return a.x > b.x ? a : b; }
vec3 sgS(vec3 a, vec3 b) { return sgI(a, -b); }
vec3 sgScale(vec3 g, float k) { return vec3(g.x * k, g.yz); }
/** Box in a local frame whose x axis is ax (unit, world); gradient returned in world space. */
vec3 sgBoxF(vec2 lp, vec2 b, vec2 ax) {
    vec2 d = abs(lp) - b;
    vec2 gl;
    float dist;
    if (d.x > 0.0 && d.y > 0.0) { dist = length(d); gl = sign(lp) * d / dist; }
    else if (d.x > d.y) { dist = d.x; gl = vec2(sign(lp.x), 0.0); }
    else { dist = d.y; gl = vec2(0.0, sign(lp.y)); }
    return vec3(dist, ax * gl.x + vec2(-ax.y, ax.x) * gl.y);
}

float cover(float d) { return sat(0.5 - d / gPx); }
float coverW(float d, float w) { return sat(0.5 - d / w); }

/** Flat top with a polished chamfer (anglage) of width w at the edge. */
vec3 bevelN(vec3 g, float w, float slope) {
    float band = sat((g.x + w) / gPx + 0.5);
    return normalize(vec3(g.yz * slope * band, 1.0));
}
/** Rounded (cushion) edge. */
vec3 roundN(vec3 g, float w, float k) {
    float t = sat(1.0 + g.x / w);
    return normalize(vec3(g.yz * k * t * t, 1.0));
}
float txd(vec2 fpx) { return (0.5 - textureLod(uText, fpx / uRes, 0.0).r) * 2.0 * uTextSpread; }
float nz(vec2 p) { return textureLod(uNoise, p / 256.0, 0.0).r; }
float wrapPi(float a) { return a - TAU * floor(a / TAU + 0.5); }

/** Gear wheel: pitch radius R, N trapezoid teeth, rotation ang, S spokes (0 = solid). */
vec3 sgGear(vec2 p, float R, float N, float ang, float S) {
    float r = length(p);
    vec2 rad = p / max(r, 1e-5);
    float a = atan(p.y, p.x) - ang;
    float seg = TAU / N;
    float da = (fract(a / seg + 0.5) - 0.5) * seg;
    float cs = cos(da), sn = sin(da);
    vec2 tp = vec2(r * sn, r * cs);
    vec2 axis = vec2(rad.x * cs + rad.y * sn, rad.y * cs - rad.x * sn);
    vec2 across = vec2(-axis.y, axis.x);
    float pitch = seg * R;
    float hh = pitch * 0.38;
    float yTip = R + hh, yRoot = R - hh;
    float wTip = pitch * 0.15, wBase = pitch * 0.29;
    float k = (wBase - wTip) / (2.0 * hh);
    float inv = inversesqrt(1.0 + k * k);
    float flank = (abs(tp.x) - wTip - (yTip - tp.y) * k) * inv;
    float tip = tp.y - yTip;
    vec3 dt = flank > tip ? vec3(flank, (across * sign(tp.x) + axis * k) * inv) : vec3(tip, axis);
    vec3 g = sgU(vec3(r - yRoot, rad), dt);
    if (S > 0.5) {
        float rRim = yRoot - pitch * 0.6, rHub = R * 0.24 + 0.012;
        float sseg = TAU / S;
        float sda = (fract(a / sseg + 0.5) - 0.5) * sseg;
        float xs = r * sin(sda);
        float sw = R * 0.07 + 0.006;
        vec2 tg = vec2(-rad.y, rad.x);
        vec3 win = sgI(sgI(vec3(rHub - r, -rad), vec3(r - rRim, rad)), vec3(sw - abs(xs), -tg * sign(xs)));
        g = sgS(g, win);
    }
    return g;
}

// ---- shading --------------------------------------------------------------------------------------------------------
vec3 envMap(vec3 r, float ro) {
    float e = 0.015 + ro * 0.6;
    float nrm = 1.0 / (1.0 + ro * 4.0);
    vec2 rh = r.xy / max(length(r.xy), 1e-4);
    vec2 kxy = normalize(gKeyDir.xy + vec2(1e-4));
    float side = 0.5 + 0.5 * dot(rh, kxy);
    side = 0.25 + 0.75 * side * side;
    // a light tent around the lens: bright ring, dark lens hole at the zenith (blurred away on rough metal)
    float tent = smoothstep(0.30, 0.86, r.z) * (1.0 - 0.85 * smoothstep(0.972 - e, 0.993 + e * 0.2, r.z) / (1.0 + ro * 6.0));
    vec3 c = gAmbCol * tent * side;
    // warm key softbox
    c += gKeyCol * 0.55 * smoothstep(0.935 - e, 0.955 + e * 0.15, dot(r, gKeyDir)) * nrm;
    // cool strip light (a long bar along a great circle through the rim direction)
    float u = dot(r, gRimDir);
    vec3 ax = normalize(cross(gRimDir, vec3(0.0, 0.0, 1.0)));
    float v = dot(r, ax);
    c += gRimCol * 0.55 * smoothstep(0.965 - e, 0.985, u + 0.5 * v * v) * smoothstep(0.8, 0.3, abs(v)) * nrm;
    // a dim warm fill card opposite the key
    c += gAmbCol * 0.30 * smoothstep(0.55 - e, 0.85, dot(r, normalize(vec3(-gKeyDir.xy, 0.5)))) * nrm;
    return c;
}

vec3 envAniso(vec3 n, vec3 V, vec3 b3, float an, float ro) {
    vec3 r = reflect(-V, n);
#if Q_ENV_TAPS >= 3
    if (an > 0.02) {
        float sp = an * 0.30;
        vec3 r1 = reflect(-V, normalize(n + b3 * sp));
        vec3 r2 = reflect(-V, normalize(n - b3 * sp));
        return (envMap(r, ro) * 2.0 + envMap(r1, ro) + envMap(r2, ro)) * 0.25;
    }
#endif
    return envMap(r, ro + an * 0.12);
}

float dAniso(float NoH, float ToH, float BoH, float at, float ab) {
    float a2 = at * ab;
    vec3 v = vec3(ab * ToH, at * BoH, a2 * NoH);
    float v2 = dot(v, v);
    float w2 = a2 / v2;
    return a2 * w2 * w2 * (1.0 / PI);
}

vec3 lightTerm(vec3 n, vec3 V, vec3 L, vec3 t3, vec3 b3, float at, float ab, vec3 f0, vec3 dif, float NoV) {
    float NoL = dot(n, L);
    if (NoL <= 0.0) return vec3(0.0);
    vec3 H = normalize(L + V);
    float D = dAniso(max(dot(n, H), 0.0), dot(t3, H), dot(b3, H), at, ab);
    float a2 = at * ab;
    float vis = 0.5 / (NoL * sqrt(NoV * NoV * (1.0 - a2) + a2) + NoV * sqrt(NoL * NoL * (1.0 - a2) + a2));
    vec3 F = f0 + (1.0 - f0) * pow(1.0 - max(dot(L, H), 0.0), 5.0);
    return (min(D * vis, 24.0) * F + dif * (1.0 / PI)) * NoL;
}

vec3 shade(Surf s, vec3 V) {
    vec3 n = normalize(s.n);
    // specular anti-aliasing from the screen-space normal variance (uniform control flow here)
    vec3 ndx = dFdx(n), ndy = dFdy(n);
    float nv = min(dot(ndx, ndx) + dot(ndy, ndy), 0.25);
    float ro = clamp(s.rough + gRough, 0.03, 1.0);
    float al = ro * ro;
    al = sqrt(al * al + nv * 0.5);
    ro = sqrt(al);
    vec3 t3 = vec3(s.t, 0.0);
    t3 -= n * dot(n, t3);
    t3 /= max(length(t3), 1e-4);
    vec3 b3 = cross(n, t3);
    float an = sat(s.aniso);
    // brushed along T: smooth along the brush, rough across it
    float at = max(al * (1.0 - 0.75 * an), 0.035);
    float ab = clamp(al * (1.0 + 2.5 * an), 0.035, 1.0);
    float NoV = max(dot(n, V), 1e-3);
    vec3 col = lightTerm(n, V, gKeyDir, t3, b3, at, ab, s.f0, s.dif, NoV) * gKeyCol * s.vis;
    col += lightTerm(n, V, gRimDir, t3, b3, at, ab, s.f0, s.dif, NoV) * gRimCol * mix(1.0, s.ao, 0.5);
    vec3 Fe = s.f0 + (max(vec3(1.0 - ro), s.f0) - s.f0) * pow(1.0 - NoV, 5.0);
    col += envAniso(n, V, b3, an, ro) * Fe * s.ao * mix(0.55, 1.0, s.vis);
    col += s.dif * gAmbCol * 0.35 * s.ao * (0.5 + 0.5 * n.z);
    return col + s.emit;
}

// ---- movement parts -------------------------------------------------------------------------------------------------
void wheel(inout Surf s, vec2 P, vec2 c, float R, float N, float ang, float S, float h, vec3 f0) {
    vec2 p = P - gTilt * h - c;
    float bnd = R + 0.09;
    if (dot(p, p) > bnd * bnd) return;
    vec3 g = sgGear(p, R, N, ang, S);
    castOn(s, g, h, 0.9);
    float a = cover(g.x);
    if (a <= 0.0) return;
    Surf l = mkSurf(f0, vec3(0.0), 0.30, h);
    float r = length(p);
    l.t = p / max(r, 1e-5);      // soleil (sunray) finish
    l.aniso = 0.75;
    l.n = bevelN(g, 0.006, 0.85);
    layer(s, l, a);
}

void jewel(inout Surf s, vec2 P, vec2 c, float rj, float h) {
    vec2 p = P - gTilt * h - c;
    float bnd = rj * 1.6 + 0.05;
    if (dot(p, p) > bnd * bnd) return;
    vec3 gc = sgCircle(p, rj * 1.55);
    castOn(s, gc, h, 0.6);
    float a = cover(gc.x);
    if (a <= 0.0) return;
    Surf ch = mkSurf(M_RHOD, vec3(0.0), 0.06, h);       // polished steel chaton
    ch.n = roundN(gc, rj * 0.55, 1.3);
    layer(s, ch, a);
    vec3 gr = sgCircle(p, rj);
    float ar = cover(gr.x);
    if (ar <= 0.0) return;
    vec2 q = p / rj;
    Surf ru = mkSurf(vec3(0.075, 0.03, 0.035), vec3(0.40, 0.012, 0.03), 0.05, h + 0.003);
    ru.n = normalize(vec3(q * 0.9, sqrt(max(1.0 - dot(q, q) * 0.81, 0.0)) + 0.1));
    // internal refraction: the light enters the dome and focuses on the far side as a red caustic
    vec2 hot = -gKeyDir.xy * 0.48;
    float c1 = exp(-dot(q - hot, q - hot) * 7.0);
    float rimG = smoothstep(0.55, 0.95, length(q));
    float pit = exp(-dot(q, q) * 60.0);   // pivot hole
    ru.emit = vec3(1.0, 0.06, 0.09) * (c1 * 1.5 + rimG * 0.30 + 0.06) * (luma(gKeyCol) * 0.42) * (1.0 + uEnergy) * (1.0 - 0.8 * pit);
    layer(s, ru, ar);
}

void screw(inout Surf s, vec2 P, vec2 c, float rs, float h, float slotAng) {
    vec2 p = P - gTilt * h - c;
    float bnd = rs * 1.5 + 0.04;
    if (dot(p, p) > bnd * bnd) return;
    vec3 g = sgCircle(p, rs);
    castOn(s, g, h, 0.6);
    float a = cover(g.x);
    if (a <= 0.0) return;
    vec2 q = p / rs;
    Surf l = mkSurf(M_BLUED, vec3(0.0), 0.10, h);
    l.n = normalize(vec3(q * 0.75, 1.0));
    vec2 sd = vec2(cos(slotAng), sin(slotAng));
    float sm = cover(abs(dot(p, vec2(-sd.y, sd.x))) - rs * 0.16) * step(length(q), 0.92);
    l.f0 = mix(l.f0, vec3(0.02), sm);
    l.ao = 1.0 - 0.8 * sm;
    layer(s, l, a);
}

/** Côtes de Genève finish for bridges: parallel ribbons, each a shallow polished cylinder. */
void cotes(inout Surf l, vec2 p, vec2 dir) {
    vec2 pr = vec2(-dir.y, dir.x);
    float w = 0.07;
    float f = fract(dot(p, pr) / w) - 0.5;
    float seam = sat((0.5 - abs(f)) * w / gPx * 2.0);
    vec3 n = l.n;
#if Q_DETAIL >= 1
    n.xy += pr * f * 0.55 * seam;
#endif
    l.n = normalize(n);
    l.t = dir; l.aniso = 0.6;
}

void plate(inout Surf s, vec2 P) {
    float cell = 0.105 * gSc;
    vec2 pp = (P - gTilt * H_PLATE) / cell;
    // footprint AA: the graining fades to a plain satin finish as its cells approach the pixel size
    // (analytic d(pp)/dpx = gPx / cell: this runs in non-uniform control flow, where fwidth is undefined)
    float fade = sat((cell / gPx - 14.0) / 30.0);
#if Q_DETAIL >= 2
    // overlapping perlage spots stamped row by row: the latest spot containing the pixel wins
    vec2 ci = floor(pp);
    vec2 cand = ci + vec2(1.0, 1.0);
    if (length(pp - cand) > 0.78) cand = ci + vec2(0.0, 1.0);
    if (length(pp - cand) > 0.78) cand = ci + vec2(1.0, 0.0);
    if (length(pp - cand) > 0.78) cand = ci;
#else
    vec2 cand = floor(pp + 0.5);
#endif
    vec2 lq = pp - cand;
    float hs = hash12(cand + 31.0);
    float pool = mix(0.45, 1.0, smoothstep(gRd * 2.6, gRd * 1.05, length(P - gC)));   // light pools around the case
    s.f0 = vec3(0.115, 0.108, 0.100) * (0.97 + 0.06 * hs * fade) * pool; s.dif = vec3(0.0); s.emit = vec3(0.0);
    s.rough = 0.42 + 0.04 * hs; s.aniso = 0.25 * fade; s.h = H_PLATE;
    s.t = normalize(vec2(-lq.y, lq.x) + vec2(1e-4, 0.0));
    s.n = normalize(vec3(-lq * 0.028 * fade, 1.0));
}

void balanceWheel(inout Surf s, vec2 P, vec2 B, float rB) {
    vec2 p = P - gTilt * H_BAL - B;
    float r = length(p);
    float bnd = rB * 1.1 + 0.09;
    if (r > bnd) return;
    vec2 rad = p / max(r, 1e-5), tg = vec2(-rad.y, rad.x);
    float a = atan(p.y, p.x) - gBal;
    vec3 g = sgAnnulus(p, rB * 0.86, rB);
    float sseg = TAU / 3.0;
    float sa = (fract(a / sseg + 0.5) - 0.5) * sseg;
    float xs = r * sin(sa);
    g = sgU(g, sgI(vec3(abs(xs) - rB * 0.045, tg * sign(xs)), vec3(r - rB * 0.9, rad)));
    g = sgU(g, sgCircle(p, rB * 0.15));
    // timing screws
    float sseg2 = TAU / 14.0;
    float sb = (fract(a / sseg2 + 0.5) - 0.5) * sseg2;
    vec2 lp = vec2(r * cos(sb) - rB, r * sin(sb));
    float ll = length(lp);
    vec3 scr = vec3(ll - rB * 0.055, (rad * lp.x + tg * lp.y) / max(ll, 1e-5));
    bool onScr = scr.x < g.x;
    g = sgU(g, scr);
    // motion blur: widen the edge by how far it travels in half a frame
    float blur = min(abs(gBalW) * uDt * 0.5 * r * abs(dot(g.yz, tg)), 0.15);
    castOnB(s, g, H_BAL, 0.85, blur);
    float cv = coverW(g.x, gPx + blur);
    if (cv <= 0.0) return;
    Surf l = mkSurf(M_GOLD, vec3(0.0), 0.14, H_BAL);
    l.n = onScr ? normalize(vec3(lp / (rB * 0.055) * 0.8, 1.0)) : roundN(g, rB * 0.05, 1.0);
    l.t = tg; l.aniso = 0.35;
    layer(s, l, cv);
}

void hairspring(inout Surf s, vec2 P, vec2 B, float rB) {
    vec2 p = P - gTilt * H_SPRING - B;
    float r = length(p);
    float r0 = rB * 0.17, r1 = rB * 0.66;
    if (r > r1 + 0.04 || r < r0 - 0.04) return;
    float n = float(Q_SPRING);
    float pitch = (r1 - r0) / n;
    float a = atan(p.y, p.x);
    float k = sat((r - r0) / (r1 - r0));
    // inner end on the collet turns with the balance; outer end held at the stud: the coils breathe
    float sp = (r - r0) / pitch - (a - gBal * (1.0 - k)) / TAU;
    float fs = fract(sp + 0.5) - 0.5;
    float hw0 = pitch * 0.11;
    float hw = max(hw0, 0.6 * gPx);
    vec2 rad = p / max(r, 1e-5);
    vec3 g = sgI(vec3(abs(fs) * pitch - hw, rad * sign(fs)), sgAnnulus(p, r0, r1));
    castOn(s, g, H_SPRING, 0.5);
    float cv = cover(g.x) * min(hw0 / hw, 1.0);
    if (cv <= 0.0) return;
    Surf l = mkSurf(M_BLUED, vec3(0.0), 0.10, H_SPRING);
    l.t = vec2(-rad.y, rad.x); l.aniso = 0.4;
    l.n = normalize(vec3(rad * sign(fs) * sat(abs(fs) * pitch / hw) * 0.8, 1.0));
    layer(s, l, cv);
}

void palletFork(inout Surf s, vec2 P, vec2 F, vec2 dirE, float sc) {
    vec2 p = P - gTilt * H_FORK - F;
    float bnd = 0.30 * sc;
    if (dot(p, p) > bnd * bnd) return;
    float par = mod(floor(gBeat), 2.0) * 2.0 - 1.0;
    float e = smoothstep(0.0, 0.16, fract(gBeat));
    float fa = 0.10 * mix(-par, par, e);
    vec2 de = vec2(cos(fa) * dirE.x - sin(fa) * dirE.y, sin(fa) * dirE.x + cos(fa) * dirE.y);
    vec2 pe = vec2(-de.y, de.x);
    vec3 g = sgSeg(p, vec2(0.0), -de * 0.17 * sc, 0.012 * sc);
    g = sgU(g, sgCircle(p + de * 0.17 * sc, 0.022 * sc));
    g = sgU(g, sgSeg(p, vec2(0.0), (de * 0.10 + pe * 0.075) * sc, 0.011 * sc));
    g = sgU(g, sgSeg(p, vec2(0.0), (de * 0.10 - pe * 0.075) * sc, 0.011 * sc));
    g = sgU(g, sgCircle(p, 0.026 * sc));
    vec3 st = sgU(sgSeg(p, (de * 0.10 + pe * 0.075) * sc, (de * 0.14 + pe * 0.06) * sc, 0.010 * sc),
                  sgSeg(p, (de * 0.10 - pe * 0.075) * sc, (de * 0.14 - pe * 0.06) * sc, 0.010 * sc));
    float onSt = step(st.x, g.x);
    g = sgU(g, st);
    castOn(s, g, H_FORK, 0.8);
    float a = cover(g.x);
    if (a <= 0.0) return;
    Surf l = mkSurf(mix(M_STEEL, vec3(0.075, 0.03, 0.035), onSt), mix(vec3(0.0), vec3(0.4, 0.012, 0.03), onSt), 0.10, H_FORK);
    l.n = roundN(g, 0.008 * sc, 1.0);
    l.emit = vec3(1.0, 0.06, 0.09) * onSt * 0.25 * luma(gKeyCol) * 0.4;
    layer(s, l, a);
}

void columnWheel(inout Surf s, vec2 P, vec2 c, float R) {
    float isSS = (abs(uBurstKind - 2.0) < 0.5 || abs(uBurstKind - 3.0) < 0.5) && uBurst.w > 0.0 ? 1.0 : 0.0;
    float bz = uBurst.z;
    float ang = -uStopwatch.y * TAU / 14.0 + isSS * 0.09 * sin(bz * 22.0) * exp(-bz * 5.0) * uMotion;
    wheel(s, P, c, R, 21.0, ang, 0.0, H_WHEEL + 0.004, M_STEEL);
    vec2 p = P - gTilt * H_BRIDGE - c;
    float bnd = R + 0.09;
    if (dot(p, p) > bnd * bnd) return;
    float r = length(p);
    vec2 rad = p / max(r, 1e-5);
    float a = atan(p.y, p.x) - ang;
    float seg = TAU / 7.0;
    float sa = (fract(a / seg + 0.5) - 0.5) * seg;
    float cs = cos(sa), sn = sin(sa);
    vec2 axis = vec2(rad.x * cs + rad.y * sn, rad.y * cs - rad.x * sn);
    vec3 g = sgBoxF(vec2(r * cs - R * 0.62, r * sn), vec2(R * 0.17, R * 0.13), axis);
    g = sgU(g, sgCircle(p, R * 0.36));
    castOn(s, g, H_BRIDGE, 0.85);
    float cv = cover(g.x);
    if (cv <= 0.0) return;
    Surf l = mkSurf(M_STEEL * 1.2, vec3(0.0), 0.08, H_BRIDGE);
    l.n = bevelN(g, 0.006 * gSc, 0.9);
    layer(s, l, cv);
}

void bridge(inout Surf s, vec2 P, vec3 g0, vec2 cotesDir) {
    castOn(s, g0, H_BRIDGE, 0.9);
    float a = cover(g0.x);
    if (a <= 0.0) return;
    Surf l = mkSurf(M_RHOD, vec3(0.0), 0.22, H_BRIDGE);
    l.n = bevelN(g0, 0.009 * gSc, 0.95);
    float band = sat((g0.x + 0.009 * gSc) / gPx + 0.5);
    cotes(l, P, cotesDir);
    l.n = normalize(mix(l.n, bevelN(g0, 0.009 * gSc, 0.95), band));
    l.rough = mix(l.rough, 0.06, band);    // the anglage is mirror polished
    layer(s, l, a);
}

void movement(inout Surf s, vec2 P) {
    float o = smoothstep(0.9, 1.1, uRes.x / uRes.y);
    vec2 sd = normalize(mix(vec2(0.0, -1.0), vec2(1.0, 0.0), o));   // balance side
    vec2 Y = -sd, X = vec2(-sd.y, sd.x);
    float sc = gSc;
    plate(s, P);

    // ---- going train (design space: dial radius 0.92, x across, y away from the dial; R = N / 100)
    const float NA = 30.0, NB = 18.0, NC = 24.0, ND = 36.0;
    const float pAB = -0.2618, pBC = 0.35, pCD = -0.5236;       // contact directions
    // keep the cluster clear of the status bar: if the screen edge (less ~0.2 units of inset) is closer than the
    // cluster's reach (1.60), slide the whole train under the dial (centre distances, hence meshing, are kept)
    vec2 ext = uRes / gMinRes;
    float dT = 1e3;   // distance from the dial centre to the screen edge along Y
    if (abs(Y.x) > 1e-3) dT = min(dT, (ext.x - gC.x * sign(Y.x)) / abs(Y.x));
    if (abs(Y.y) > 1e-3) dT = min(dT, (ext.y - gC.y * sign(Y.y)) / abs(Y.y));
    float slide = clamp(1.60 - (dT - 0.20) / sc, 0.0, 0.40);
    vec2 dA = vec2(-0.66, 1.18 - slide);
    vec2 dB = dA + 0.48 * vec2(cos(pAB), sin(pAB));
    vec2 dC = dB + 0.42 * vec2(cos(pBC), sin(pBC));
    vec2 dD = dC + 0.60 * vec2(cos(pCD), sin(pCD));
    vec2 cA = gC + (X * dA.x + Y * dA.y) * sc;
    vec2 cB = gC + (X * dB.x + Y * dB.y) * sc;
    vec2 cC = gC + (X * dC.x + Y * dC.y) * sc;
    vec2 cD = gC + (X * dD.x + Y * dD.y) * sc;
    // world angle of the design frame's x axis (contact directions rotate with the frame)
    float fr = atan(X.y, X.x);
    float offA = 0.0;
    float offB = (pAB + fr) + PI + (((pAB + fr) - offA) * NA - PI) / NB;
    float offC = (pBC + fr) + PI + (((pBC + fr) - offB) * NB - PI) / NC;
    float offD = (pCD + fr) + PI + (((pCD + fr) - offC) * NC - PI) / ND;
    float aA = gTrain + offA;
    float aB = -gTrain * NA / NB + offB;
    float aC = gTrain * NA / NC + offC;
    float aD = -gTrain * NA / ND + offD;
    wheel(s, P, cA, 0.30 * sc, NA, aA, 5.0, H_WHEEL, M_GOLD);
    wheel(s, P, cB, 0.18 * sc, NB, aB, 0.0, H_WHEEL, M_GOLD);
    wheel(s, P, cC, 0.24 * sc, NC, aC, 4.0, H_WHEEL, M_GOLD);
#if Q_DETAIL >= 1
    wheel(s, P, cD, 0.36 * sc, ND, aD, 6.0, H_WHEEL, M_GOLD);
    // ratchet wheel on the barrel arbor, with its blued screw
    wheel(s, P, cD, 0.15 * sc, 40.0, aD, 0.0, H_BRIDGE, M_STEEL * 1.15);
    screw(s, P, cD, 0.035 * sc, H_BRIDGE + 0.004, aD + 0.6);
    columnWheel(s, P, gC + (X * 0.62 + Y * (1.46 - slide)) * sc, 0.12 * sc);
#endif
    // train bridge over the pivots, with jewels and screws
    {
        vec2 pb = P - gTilt * H_BRIDGE;
        if (dot(pb - cB, pb - cB) < 0.75 * 0.75 * sc * sc) {
            vec2 eA = cA - normalize(cB - cA) * 0.10 * sc;
            vec2 eC = cC + normalize(cC - cB) * 0.10 * sc;
            vec3 gbr = sgU(sgSeg(pb, eA, cB, 0.075 * sc), sgSeg(pb, cB, eC, 0.075 * sc));
            bridge(s, P, gbr, normalize(X + Y * 0.6));
            jewel(s, P, cA, 0.022 * sc, H_JEWEL);
            jewel(s, P, cB, 0.020 * sc, H_JEWEL);
            jewel(s, P, cC, 0.021 * sc, H_JEWEL);
#if Q_DETAIL >= 1
            screw(s, P, mix(cA, cB, 0.5), 0.028 * sc, H_JEWEL, 0.7);
            screw(s, P, mix(cB, cC, 0.55), 0.028 * sc, H_JEWEL, 2.1);
#endif
        }
    }

    // ---- balance side
    float rB = 0.40 * sc;
    float d0 = gRd * 1.085;
    float d1 = 1e3;   // distance from the dial centre to the screen edge along sd
    if (abs(sd.x) > 1e-3) d1 = min(d1, (ext.x - gC.x * sign(sd.x)) / abs(sd.x));
    if (abs(sd.y) > 1e-3) d1 = min(d1, (ext.y - gC.y * sign(sd.y)) / abs(sd.y));
    float dist = max(0.5 * (d0 + d1), d0 + rB * 0.75);
    vec2 B = gC + sd * dist;
    // TIMER / STOPWATCH in portrait: the controls own the bottom of the screen, so the balance tucks up beside
    // the dial (mostly under the case) and leaves the lower quarter to the quiet plate
    // tucked: beside the case, mostly under it (portrait: lower right; landscape: right and below the centre)
    B = mix(B, gC + (X * 0.78 * mix(1.0, -1.0, o) + sd * 0.98) * sc, smoothstep(0.0, 1.0, gTuck));
    vec2 E = B + X * (rB + 0.30 * sc);
    vec2 F = B + X * (rB + 0.09 * sc);
    if (dot(P - B, P - B) < (rB + 0.55 * sc) * (rB + 0.55 * sc)) {
#if Q_DETAIL >= 1
        float esc = -(floor(gBeat) + smoothstep(0.0, 0.2, fract(gBeat))) * TAU / 30.0;
        wheel(s, P, E, 0.13 * sc, 15.0, esc, 3.0, H_WHEEL, M_GOLD);
        palletFork(s, P, F, X, sc);
        jewel(s, P, E, 0.016 * sc, H_JEWEL - 0.02);
#endif
        balanceWheel(s, P, B, rB);
#if Q_DETAIL >= 1
        hairspring(s, P, B, rB);
#endif
        // balance cock
        vec2 pb = P - gTilt * H_BRIDGE;
        vec2 foot = B - X * (rB + 0.20 * sc) + sd * 0.04 * sc;
        vec3 gk = sgU(sgSeg(pb, B, foot, 0.05 * sc), sgCircle(pb - foot, 0.10 * sc));
        gk = sgU(gk, sgCircle(pb - B, 0.065 * sc));
        bridge(s, P, gk, normalize(Y - X * 0.4));
        jewel(s, P, B, 0.024 * sc, H_JEWEL);
        screw(s, P, foot, 0.032 * sc, H_JEWEL, 1.2);
    }
}

// ---- dial: CLOCK ----------------------------------------------------------------------------------------------------
void tourbillon(inout Surf s, vec2 P, vec2 tw, float tr) {
    float hf = -0.06;
    vec2 q0 = (P - gTilt * hf - gC) / gRd - tw;
    float r0 = length(q0);
    Surf fl = mkSurf(M_GUN, vec3(0.0), 0.36, hf);
    fl.t = vec2(-q0.y, q0.x) / max(r0, 1e-5); fl.aniso = 0.6;
    layer(s, fl, 1.0);
    float cg = -uClock.z / 60.0 * TAU;      // the cage turns once a minute
#if Q_DETAIL >= 1
    {   // balance inside the cage
        float hb = -0.046;
        vec2 q = (P - gTilt * hb - gC) / gRd - tw;
        float r = length(q);
        vec2 rad = q / max(r, 1e-5), tg = vec2(-rad.y, rad.x);
        float a = atan(q.y, q.x) - cg - gBal;
        float sa = (fract(a / PI + 0.5) - 0.5) * PI;
        float xs = r * sin(sa);
        vec3 g = sgU(sgAnnulus(q, tr * 0.56, tr * 0.66), sgI(vec3(abs(xs) - 0.006, tg * sign(xs)), vec3(r - tr * 0.6, rad)));
        g = sgScale(g, gRd);
        float blur = min(abs(gBalW) * uDt * 0.5 * r * gRd * abs(dot(g.yz, tg)), 0.06);
        castOnB(s, g, hb, 0.8, blur);
        Surf l = mkSurf(M_GOLD, vec3(0.0), 0.14, hb);
        l.n = roundN(g, 0.008 * gRd, 1.0);
        layer(s, l, coverW(g.x, gPx + blur));
    }
#endif
    {   // cage: three-armed polished bridge with a ring
        float hc = -0.028;
        vec2 q = (P - gTilt * hc - gC) / gRd - tw;
        float r = length(q);
        vec2 rad = q / max(r, 1e-5), tg = vec2(-rad.y, rad.x);
        float a = atan(q.y, q.x) - cg;
        float seg = TAU / 3.0;
        float sa = (fract(a / seg + 0.5) - 0.5) * seg;
        float xs = r * sin(sa);
        vec3 g = sgAnnulus(q, tr * 0.80, tr * 0.92);
        g = sgU(g, sgI(vec3(abs(xs) - 0.010 * (1.0 - 0.5 * r / tr), tg * sign(xs)), vec3(r - tr * 0.85, rad)));
        g = sgU(g, sgCircle(q, tr * 0.20));
        g = sgScale(g, gRd);
        castOn(s, g, hc, 0.85);
        Surf l = mkSurf(M_RHOD, vec3(0.0), 0.07, hc);
        l.n = bevelN(g, 0.006 * gRd, 0.95);
        layer(s, l, cover(g.x));
    }
    jewel(s, P, gC + tw * gRd, tr * 0.12 * gRd, -0.024);
}

void ringPointer(inout Surf s, vec2 P, float r0, float r1, float ang, float tip, float h, int kind) {
    vec2 q = (P - gTilt * h - gC) / gRd;
    float r = length(q);
    if (r < r0 - 0.06 || r > tip + 0.06) return;
    vec2 rad = q / max(r, 1e-5), tg = vec2(-rad.y, rad.x);
    vec3 gR = sgAnnulus(q, r0, r1);
    vec2 dir = vec2(cos(ang), sin(ang)), acr = vec2(-dir.y, dir.x);
    vec2 lp = vec2(dot(q, dir), dot(q, acr));
    float u0 = r1 - 0.025, w0 = 0.028;
    float kk = w0 / (tip - u0), inv = inversesqrt(1.0 + kk * kk);
    float fl = (abs(lp.y) - (tip - lp.x) * kk) * inv;
    vec3 pt = fl > (u0 - lp.x) ? vec3(fl, (acr * sign(lp.y) + dir * kk) * inv) : vec3(u0 - lp.x, -dir);
    vec3 g = sgScale(sgU(gR, pt), gRd);
    castOn(s, g, h, 0.85);
    float a = cover(g.x);
    if (a <= 0.0) return;
    float pm = sat((gR.x - pt.x) * gRd / gPx + 0.5);   // 1 on the pointer
    float al = atan(q.y, q.x) - ang;                   // ring-fixed angle: the engraving turns with the ring
    Surf l;
    if (kind == 0) {          // hours: rhodium clous de Paris
        l = mkSurf(M_RHOD, vec3(0.0), 0.22, h);
#if Q_DETAIL >= 1
        vec2 uv = vec2(al / TAU * 96.0, (r - r0) / (r1 - r0) * 3.0);
        vec2 f = fract(uv) - 0.5;
        float cellPx = (r1 - r0) / 3.0 * gRd / gPx;
        float wx = sat((abs(f.x) - abs(f.y)) * cellPx * 2.0 + 0.5);
        float edge = sat((0.5 - max(abs(f.x), abs(f.y))) * cellPx * 2.0);
        float fade = sat((cellPx - 12.0) / 24.0);
        l.n = normalize(vec3(mix(rad * sign(f.y), tg * sign(f.x), wx) * 0.30 * edge * fade, 1.0));
#endif
    } else if (kind == 1) {   // minutes: blued steel with 60 engraved lines
        l = mkSurf(M_BLUED, vec3(0.0), 0.12, h);
        float sa = (fract(al / TAU * 60.0 + 0.5) - 0.5) * TAU / 60.0 * r * gRd;
        float gm = sat(1.0 - abs(sa) / (0.0035 + gPx));
        l.n = normalize(vec3(tg * sign(sa) * gm * 0.6, 1.0));
        l.t = tg; l.aniso = 0.3;
    } else {                  // seconds: turned gold with 300 fine marks at the rim
        l = mkSurf(M_NIGHT * 1.1, vec3(0.0), 0.16, h);
        l.t = tg; l.aniso = 0.8;
        float sa = (fract(al / TAU * 300.0 + 0.5) - 0.5) * TAU / 300.0 * r * gRd;
        float gm = sat(1.0 - abs(sa) / (0.0012 + gPx)) * step(r1 - 0.035, r);
        l.f0 = mix(l.f0, M_GOLD, gm * 0.85);
    }
    // polished anglage on the ring edges
    float band = sat((gR.x * gRd + 0.004) / gPx + 0.5);
    l.n = normalize(mix(l.n, vec3(gR.yz * 0.9, 1.0), band * (1.0 - pm)));
    // pointer: diamond-cut dauphine lance
    vec3 pf0 = kind == 0 ? M_GOLD : (kind == 1 ? M_RHOD : M_GOLD);
    float redTip = kind == 2 ? smoothstep(tip - 0.09, tip - 0.08, lp.x) : 0.0;
    Surf pl = mkSurf(mix(pf0, vec3(0.05, 0.02, 0.02), redTip), vec3(0.45, 0.02, 0.02) * redTip, 0.05, h);
    pl.n = normalize(vec3(acr * sign(lp.y) * 0.55 + pt.yz * 0.6 * sat((pt.x * gRd + 0.003) / gPx + 0.5), 1.0));
    pl.emit = vec3(0.6, 0.05, 0.03) * redTip * 0.12;
    l.f0 = mix(l.f0, pl.f0, pm); l.dif = mix(l.dif, pl.dif, pm); l.n = normalize(mix(l.n, pl.n, pm));
    l.rough = mix(l.rough, pl.rough, pm); l.aniso = mix(l.aniso, 0.0, pm); l.emit = mix(l.emit, pl.emit, pm);
    l.ao = mix(l.ao, 1.0, pm);
    layer(s, l, a);
}

void clockContent(inout Surf s, vec2 P, vec2 hq, int stage) {
    vec2 q = (P - gC) / gRd;
    float r = length(q);
    if (stage == 0) {
        vec2 tw = vec2(0.0, -clamp(hq.y / gRd + 0.19, 0.28, 0.36));
        float tr = 0.135;
        vec2 tq = q - tw;
        if (length(tq) < tr + 0.08) tourbillon(s, P, tw, tr);
        vec3 gw = sgScale(-sgCircle(tq, tr), gRd);
        castOn(s, gw, H_DIAL, 0.9);
        float ab = cover(gw.x);
        if (ab <= 0.0) return;
        vec2 rad = q / max(r, 1e-5);
        float a = atan(q.y, q.x);
        Surf l = mkSurf(M_NIGHT, vec3(0.0), 0.24, H_DIAL);
        l.t = rad; l.aniso = 0.85;             // sunburst
        vec2 nxy = vec2(0.0);
#if Q_DETAIL >= 1
        nxy = rad * sin((r + 0.010 * sin(a * 24.0)) * 170.0) * 0.07;   // rose-engine guilloché
#endif
        float band = sat((gw.x + 0.006 * gRd) / gPx + 0.5);
        nxy = mix(nxy, gw.yz * 0.9, band);     // polished anglage around the tourbillon aperture
        l.n = normalize(vec3(nxy, 1.0));
        l.rough = mix(l.rough, 0.05, band); l.aniso *= 1.0 - band;
        layer(s, l, ab);
    } else {
        float sp = gSpin;
        float hA = PI * 0.5 - mod(uClock.x, 12.0) / 12.0 * TAU - sp * 0.4;
        float mA = PI * 0.5 - uClock.y / 60.0 * TAU + sp * 0.7;
        float sA = PI * 0.5 - uClock.z / 60.0 * TAU - sp;
        ringPointer(s, P, 0.745, 0.86, hA, 0.93, 0.016, 0);
        ringPointer(s, P, 0.625, 0.745, mA, 0.965, 0.022, 1);
        ringPointer(s, P, 0.50, 0.625, sA, 0.985, 0.028, 2);
    }
}

// ---- dial: ALARM ----------------------------------------------------------------------------------------------------
void alarmContent(inout Surf s, vec2 P, vec2 hq) {
    float hy = -clamp(hq.y / gRd + 0.07, 0.14, 0.30);
    vec2 D = vec2(0.0, hy);
    float x = uAlarm.x, ring = uAlarm.y;
    float has = step(0.0, x);
    // sun at the nadir 12 h before the alarm, at the left horizon when it fires; ringing raises it (sunrise)
    float phiA = mix(1.5 * PI + 0.04 * sin(uTime * 0.05), PI + 0.5 * PI * sat(x / 12.0), has);
    float phi = mix(phiA, PI - ring * 0.95, smoothstep(0.0, 0.15, ring));
    float elev = sin(phi);
    vec2 so = 0.50 * vec2(cos(phi), sin(phi));
    float dawn = max(sat(1.0 - abs(elev + 0.12) * 2.4) * has, ring);

    // aventurine sky disc, sunk below the plate
    float hs = -0.030;
    vec2 q = (P - gTilt * hs - gC) / gRd;
    vec2 dq = q - D;
    if (length(dq) < 0.84) {
        Surf sky = mkSurf(vec3(0.02, 0.03, 0.075), vec3(0.0), 0.12, hs);
#if Q_DETAIL >= 1
        float cph = cos(-phi), sph = sin(-phi);
        vec2 gq = vec2(cph * dq.x - sph * dq.y, sph * dq.x + cph * dq.y) / 0.021;
        vec2 cid = floor(gq);
        vec2 cf = fract(gq) - 0.5;
        vec3 hh = hash33(vec3(cid, 7.0));
        float cpx = 0.021 * gRd / gPx;
        float fl = sat((0.17 - length(cf - (hh.xy - 0.5) * 0.5)) * cpx + 0.5) * step(0.45, hh.z);
        vec3 hn = hash33(vec3(cid, 3.0));
        sky.n = normalize(mix(sky.n, normalize(vec3((hn.xy - 0.5) * 0.9, 1.0)), fl));
        sky.f0 = mix(sky.f0, vec3(1.0, 0.86, 0.55), fl);
        sky.rough = mix(0.12, 0.05, fl);
#endif
        float hgt = sat((q.y - hy) / 0.6);
        vec3 skyE = vec3(0.004, 0.008, 0.022) + dawn * mix(vec3(1.0, 0.38, 0.12) * 0.55, vec3(0.25, 0.35, 0.75) * 0.22, sqrt(hgt)) * (0.6 + 1.6 * ring);
        vec2 sv = dq - so;
        skyE += vec3(1.0, 0.6, 0.3) * exp(-dot(sv, sv) * 6.0) * (0.12 * dawn + 1.3 * ring);
        sky.emit = skyE;
        layer(s, sky, 1.0);
        // sun: engraved gold with flame rays; it glows as it rises
        vec2 sp = dq - so;
        float sl = length(sp);
        if (sl < 0.22) {
            float hsun = hs + 0.008;
            vec3 gs = sgScale(sgCircle(sp, 0.115), gRd);
            castOn(s, gs, hsun, 0.7);
            vec2 sr = sp / max(sl, 1e-5);
            float ra = atan(sp.y, sp.x) - phi;
            Surf su = mkSurf(M_GOLD, vec3(0.0), 0.18, hsun);
            su.t = sr; su.aniso = 0.9;
            su.n = normalize(vec3(sr * (sl / 0.115) * 0.45 + vec2(-sr.y, sr.x) * sin(ra * 16.0) * 0.15 * smoothstep(0.03, 0.08, sl), 1.0));
            su.emit = vec3(1.0, 0.62, 0.28) * (ring * 3.4 + dawn * 0.22);
            layer(s, su, cover(gs.x));
        }
        // moon: silver with soft crater relief and a cool glow
        vec2 mp = dq + so;
        float ml = length(mp);
        if (ml < 0.2) {
            float hm = hs + 0.008;
            vec3 gm = sgScale(sgCircle(mp, 0.10), gRd);
            castOn(s, gm, hm, 0.7);
            Surf mo = mkSurf(M_RHOD * 0.9, vec3(0.0), 0.32, hm);
            vec2 nn = mp / 0.10 * 0.4;
#if Q_DETAIL >= 2
            vec2 cm = mp / 0.10 * 3.5 + 11.0;
            nn += (vec2(vnoise(cm), vnoise(cm + 17.0)) - 0.5) * 0.6;
#endif
            mo.n = normalize(vec3(nn, 1.0));
            mo.emit = vec3(0.55, 0.65, 0.85) * 0.06 * (1.0 - ring);
            layer(s, mo, cover(gm.x));
        }
    }
    // rose-gold horizon plate with a hilly engraved horizon; the aperture is a chamfered window
    q = (P - gC) / gRd;
    dq = q - D;
    float hc = hy + 0.020 * sin(q.x * 11.0 + 0.6) + 0.011 * sin(q.x * 27.0 + 2.0);
    float dhc = 0.22 * cos(q.x * 11.0 + 0.6) + 0.297 * cos(q.x * 27.0 + 2.0);
    float ninv = inversesqrt(1.0 + dhc * dhc);
    vec3 gh = vec3((hc - q.y) * ninv, vec2(dhc, -1.0) * ninv);
    vec3 gp = sgScale(-sgI(sgCircle(dq, 0.80), gh), gRd);
    castOn(s, gp, H_DIAL, 0.9);
    float a = cover(gp.x);
    if (a <= 0.0) return;
    Surf pl = mkSurf(M_ROSE, vec3(0.0), 0.20, H_DIAL);
    vec2 nxy = vec2(0.0);
#if Q_DETAIL >= 1
    // clous de Paris
    vec2 uv = vec2(q.x + q.y, q.y - q.x) * (0.7071 / 0.048);
    vec2 f = fract(uv) - 0.5;
    float cellPx = 0.048 * gRd / gPx;
    float wx = sat((abs(f.x) - abs(f.y)) * cellPx * 2.0 + 0.5);
    float edge = sat((0.5 - max(abs(f.x), abs(f.y))) * cellPx * 2.0);
    float fade = sat((cellPx - 12.0) / 24.0);
    vec2 ax = vec2(0.7071, -0.7071), ay = vec2(0.7071, 0.7071);
    nxy = mix(ay * sign(f.y), ax * sign(f.x), wx) * 0.28 * edge * fade;
#endif
    float band = sat((gp.x + 0.006 * gRd) / gPx + 0.5);
    pl.n = normalize(vec3(mix(nxy, gp.yz * 0.9, band), 1.0));
    pl.rough = mix(0.20, 0.05, band);
    layer(s, pl, a);
}

// ---- dial: TIMER ----------------------------------------------------------------------------------------------------
void timerContent(inout Surf s, vec2 P) {
    float f = sat(uTimer.x);
    float urg = uTimer.w;
    float barA = (1.0 - f) * TAU * 1.25 + gSpin * 1.5;
    float tj = floor(uTime * 30.0);
    vec2 jit = (vec2(hash11(tj), hash11(tj + 0.5)) - 0.5) * 0.004 * urg * uMotion;
    // barrel floor: dark gunmetal, turned
    float hf = -0.035;
    vec2 q = (P - gTilt * hf - gC) / gRd + jit;
    float r = length(q);
    vec2 rad = q / max(r, 1e-5), tg = vec2(-rad.y, rad.x);
    Surf fl = mkSurf(M_PIT, vec3(0.0), 0.24, hf);
    fl.t = tg; fl.aniso = 0.7;
#if Q_DETAIL >= 1
    fl.n = normalize(vec3(rad * sin(r * 240.0) * 0.06, 1.0));
#endif
    layer(s, fl, 1.0);
    // mainspring: a blued strip on edge; wound tight on the arbor when full, lying against the wall when spent
    float hsp = -0.02;
    q = (P - gTilt * hsp - gC) / gRd + jit;
    r = length(q);
    rad = q / max(r, 1e-5);
    float a = atan(q.y, q.x);
    float ra = 0.135, rw = 0.69, n = float(Q_COILS), sp = 0.022;
    float inner = ra + n * f * sp, outer = rw - n * (1.0 - f) * sp;
    float sv, pitch;
    if (r < inner) { pitch = sp; sv = (r - ra) / sp - a / TAU; }
    else if (r > outer) { pitch = sp; sv = (r - rw) / sp - (a - barA) / TAU; }
    else { pitch = max(outer - inner, sp); sv = (r - inner) / pitch - (a - barA * 0.5) / TAU; }
    float fs = fract(sv + 0.5) - 0.5;
    float hw0 = 0.0042;
    float hw = max(hw0, 0.55 * gPx / gRd);
    vec3 gs = sgScale(sgI(vec3(abs(fs) * pitch - hw, rad * sign(fs)), sgAnnulus(q, ra, rw)), gRd);
    castOn(s, gs, hsp, 0.75);
    Surf spr = mkSurf(M_BLUED, vec3(0.0), 0.10, hsp);
    spr.t = vec2(-rad.y, rad.x); spr.aniso = 0.5;
    spr.n = normalize(vec3(rad * sign(fs) * sat(abs(fs) * pitch / hw) * 0.7, 1.0));
    layer(s, spr, cover(gs.x) * min(hw0 / hw, 1.0) * (1.0 - 0.65 * gHero));   // coils recede behind the digits
    // barrel drum: toothed gold wall
    float hb = 0.004;
    q = (P - gTilt * hb - gC) / gRd + jit;
    r = length(q);
    if (r > 0.62) {
        vec3 gb = sgScale(sgS(sgGear(q, 0.80, 96.0, barA, 0.0), sgCircle(q, 0.70)), gRd);
        castOn(s, gb, hb, 0.9);
        Surf br = mkSurf(M_GOLD, vec3(0.0), 0.16, hb);
        rad = q / max(r, 1e-5);
        br.t = vec2(-rad.y, rad.x); br.aniso = 0.6;
        br.n = bevelN(gb, 0.005 * gRd, 0.9);
        float al = atan(q.y, q.x) - barA;
        float mk = (fract(al / TAU * 24.0 + 0.5) - 0.5) * TAU / 24.0 * r * gRd;
        br.ao = 1.0 - 0.6 * sat(1.0 - abs(mk) / (0.003 + gPx)) * step(0.715, r) * step(r, 0.765);
        layer(s, br, cover(gb.x));
    }
    // arbor
    {
        float ha = 0.006;
        vec2 qa = (P - gTilt * ha - gC) / gRd;
        vec3 ga = sgScale(sgCircle(qa, 0.12), gRd);
        castOn(s, ga, ha, 0.8);
        Surf ar = mkSurf(M_STEEL * 1.2, vec3(0.0), 0.08, ha);
        ar.n = roundN(ga, 0.03 * gRd, 1.0);
        vec2 sq = abs(qa) - vec2(0.035);
        ar.ao = 1.0 - 0.8 * cover(max(sq.x, sq.y) * gRd);
        layer(s, ar, cover(ga.x));
    }
}

// ---- dial: STOPWATCH ------------------------------------------------------------------------------------------------
void subDial(inout Surf s, vec2 P, vec2 c, float sr, float ang, float nTicks, float major, float omega) {
    float hf = -0.012;
    vec2 q = (P - gTilt * hf - gC) / gRd - c;
    float r = length(q);
    if (r > sr + 0.06) return;
    vec2 rad = q / max(r, 1e-5), tg = vec2(-rad.y, rad.x);
    Surf fl = mkSurf(M_RHOD * 0.95, vec3(0.0), 0.30, hf);
    fl.t = tg; fl.aniso = 0.7;
#if Q_DETAIL >= 1
    fl.n = normalize(vec3(rad * sin(r * 260.0) * 0.22, 1.0));   // azurage
#endif
    float cw = fract(0.25 - atan(q.y, q.x) / TAU);
    float k = fract(cw * nTicks + 0.5) - 0.5;
    float isMaj = step(abs(floor(cw * nTicks + 0.5) / major - floor(floor(cw * nTicks + 0.5) / major + 0.5)), 0.01);
    float arc = abs(k) / nTicks * TAU * r * gRd;
    float len = mix(0.035, 0.06, isMaj);
    float w = max(mix(0.0018, 0.0035, isMaj), 0.5 * gPx);
    float ink = cover(max(arc - w, (abs(r - (sr - 0.02 - len * 0.5)) - len * 0.5) * gRd));
    fl.f0 = mix(fl.f0, vec3(0.02), ink); fl.rough = mix(fl.rough, 0.5, ink); fl.aniso *= 1.0 - ink;
    layer(s, fl, 1.0);
    // blued sword hand with a counterweight
    float hh = -0.004;
    q = (P - gTilt * hh - gC) / gRd - c;
    r = length(q);
    vec2 dir = vec2(cos(ang), sin(ang));
    vec3 g = sgU(sgSeg(q, -dir * 0.05, dir * (sr - 0.03), 0.006), sgCircle(q, 0.018));
    g = sgScale(g, gRd);
    tg = vec2(-q.y, q.x) / max(r, 1e-5);
    float blur = min(abs(omega) * uDt * 0.5 * r * gRd * abs(dot(g.yz, tg)), 0.05);
    castOnB(s, g, hh, 0.8, blur);
    Surf hl = mkSurf(M_BLUED, vec3(0.0), 0.08, hh);
    hl.n = roundN(g, 0.004 * gRd, 1.0);
    layer(s, hl, coverW(g.x, gPx + blur));
}

void chronoContent(inout Surf s, vec2 P, vec2 hq, int stage) {
    vec2 q = (P - gC) / gRd;
    float r = length(q);
    float el = uStopwatch.x;
    if (stage == 0) {
        // sub-dials above the hero band, left and right, clear of the digits and of the lap line below them
        float sr = 0.18;
        float sy = clamp(hq.y / gRd + 0.23, 0.38, 0.55);
        vec2 s1 = vec2(-0.36, sy), s2 = vec2(0.36, sy);
        float run = uStopwatch.y;
        if (length(q - s1) < sr + 0.08) subDial(s, P, s1, sr, PI * 0.5 - fract(el / 1800.0) * TAU, 30.0, 5.0, run * TAU / 1800.0);
        if (length(q - s2) < sr + 0.08) subDial(s, P, s2, sr, PI * 0.5 - uStopwatch.z * TAU, 10.0, 5.0, run * TAU);
        vec3 gd = sgScale(-sgU(sgCircle(q - s1, sr), sgCircle(q - s2, sr)), gRd);
        castOn(s, gd, H_DIAL, 0.9);
        float ab = cover(gd.x);
        if (ab <= 0.0) return;
        vec2 rad = q / max(r, 1e-5);
        Surf l = mkSurf(M_BLACK, vec3(0.0), 0.20, H_DIAL);
        l.t = rad; l.aniso = 0.45;
        float band = sat((gd.x + 0.006 * gRd) / gPx + 0.5);
        l.n = normalize(vec3(gd.yz * 0.9 * band, 1.0));
        l.rough = mix(l.rough, 0.05, band); l.aniso *= 1.0 - band;
        layer(s, l, ab);
    } else {
        // centre chronograph seconds: polished steel, red-lacquered tip, counterweight
        float hh = 0.030;
        vec2 qh = (P - gTilt * hh - gC) / gRd;
        float th = PI * 0.5 - fract(el / 60.0) * TAU;
        vec2 dir = vec2(cos(th), sin(th));
        vec3 g = sgSeg(qh, -dir * 0.20, dir * 0.84, 0.0045);
        g = sgU(g, sgAnnulus(qh + dir * 0.15, 0.012, 0.024));
        g = sgU(g, sgCircle(qh, 0.03));
        g = sgScale(g, gRd);
        // under the hero the hand dims and parts around the glyphs, so it never cuts through a digit
        vec2 fpx = (P - gTilt * H_NUM) * (0.5 * gMinRes) + 0.5 * uRes;
        float clear = smoothstep(0.0, max(uTextSpread * 1.4, 4.0), txd(fpx));
        float hf = mix(1.0, 0.45 * clear, gHero);
        castOn(s, g, hh, 0.85 * hf);
        float a = cover(g.x) * hf;
        if (a <= 0.0) return;
        float u = dot(qh, dir);
        float red = smoothstep(0.66, 0.67, u);
        Surf l = mkSurf(mix(M_RHOD, vec3(0.05, 0.02, 0.02), red), vec3(0.5, 0.02, 0.02) * red, 0.06, hh);
        l.n = roundN(g, 0.004 * gRd, 1.1);
        l.emit = vec3(0.8, 0.05, 0.03) * red * 0.10;
        layer(s, l, a);
        jewel(s, P, gC, 0.014 * gRd, hh + 0.004);
    }
}

// ---- chapter ring, batons, bezel -----------------------------------------------------------------------------------
float tickInk(float cw, float n, float r, float r0, float r1, float hw) {
    float arc = abs(fract(cw * n + 0.5) - 0.5) / n * TAU * r * gRd;
    float rr = (abs(r - 0.5 * (r0 + r1)) - 0.5 * (r1 - r0)) * gRd;
    float w = max(hw, 0.5 * gPx);
    return cover(max(arc - w, rr)) * min(hw / w, 1.0);
}

void chapter(inout Surf s, vec2 P, vec4 w) {
    vec2 q = (P - gTilt * H_CHAP - gC) / gRd;
    float r = length(q);
    if (r < 0.80 || r > 1.06) return;
    vec3 g = sgScale(sgAnnulus(q, 0.86, 1.0), gRd);
    castOn(s, g, H_CHAP, 0.7);
    float a = cover(g.x);
    vec2 rad = q / max(r, 1e-5), tg = vec2(-rad.y, rad.x);
    float ang = atan(q.y, q.x);
    float cw = fract(0.25 - ang / TAU);   // 0 at 12 o'clock, clockwise
    if (a > 0.0) {
        Surf l = mkSurf(M_RHOD * 0.85, vec3(0.0), 0.32, H_CHAP);
        l.t = tg; l.aniso = 0.55;
        l.n = bevelN(g, 0.004 * gRd, 0.7);
        float ink = tickInk(cw, 60.0, r, 0.935, 0.975, 0.0018) * (1.0 - w.z);
        ink = max(ink, tickInk(cw, 300.0, r, 0.955, 0.975, 0.0008) * w.w);
        vec3 emit = vec3(0.0);
        // TIMER: power reserve, 270 degrees from 7:30 clockwise, draining with the time left
        if (w.z > 0.001) {
            float t = fract(cw - 0.625) / 0.75;
            float f = sat(uTimer.x), urg = uTimer.w;
            float inR = step(t, 1.0);
            float chan = cover((abs(r - 0.90) - 0.016) * gRd) * inR;
            ink = max(ink, chan * w.z * 0.85);
            float fill = chan * sat((f - t) * 0.75 * TAU * 0.9 * gRd / gPx + 0.5);
            vec3 hot = mix(vec3(1.0, 0.62, 0.22), vec3(1.0, 0.22, 0.10), urg);
            float pulse = 1.0 + 0.6 * urg * uMotion * pow(0.5 + 0.5 * cos(TAU * uTimer.y), 3.0);
            float head = exp(-pow((t - f) * 0.75 * TAU * 0.9 / 0.02, 2.0));
            emit += hot * fill * (0.9 + 0.6 * t) * pulse * w.z;
            emit += hot * head * chan * 3.5 * pulse * w.z;
            ink = max(ink, tickInk(fract(cw - 0.625) / 0.75 * 0.75, 40.0 / 3.0, r, 0.93, 0.955, 0.0018) * inR * w.z);
        }
        // ALARM: a luminous arc from now to the next alarm (12-hour scale) with a ruby marker at the alarm
        if (w.y > 0.001 && uAlarm.x >= 0.0) {
            float now = fract(uClock.x / 12.0);
            float len = min(uAlarm.x, 11.99) / 12.0;
            float t = fract(cw - now);
            float chan = cover((abs(r - 0.895) - 0.009) * gRd);
            float on = sat((len - t) * TAU * 0.9 * gRd / gPx + 0.5) * chan;
            emit += vec3(1.0, 0.70, 0.35) * on * (0.6 + 1.6 * t / max(len, 1e-3)) * (1.0 + 2.0 * uAlarm.y) * w.y;
            ink = max(ink, chan * w.y * 0.7);
            float de = abs(wrapPi((t - len) * TAU)) * 0.895 * gRd;
            emit += vec3(1.0, 0.08, 0.1) * 2.0 * cover(length(vec2(de, (r - 0.895) * gRd)) - 0.016 * gRd) * w.y;
        }
        l.f0 = mix(l.f0, vec3(0.03), ink); l.rough = mix(l.rough, 0.5, ink); l.aniso *= 1.0 - ink;
        l.emit = emit;
        layer(s, l, a);
    }
    // applied gold batons (retract on the timer screen)
    float bw = 1.0 - w.z;
    if (bw > 0.001) {
        vec2 qb = (P - gTilt * H_BATON - gC) / gRd;
        float rb = length(qb);
        float cb = fract(0.25 - atan(qb.y, qb.x) / TAU);
        float seg = cb * 12.0, k = floor(seg + 0.5);
        float da = (seg - k) / 12.0 * TAU;
        float th = PI * 0.5 - k / 12.0 * TAU;
        vec2 ra = vec2(cos(th), sin(th));
        vec2 acr = vec2(sin(th), -cos(th));
        float isQ = step(mod(k, 3.0), 0.5);
        vec2 lp = vec2(rb * sin(da), rb * cos(da) - 0.93);
        // local x = clockwise tangent (acr), local y = perp(acr) = radial
        vec3 gb = sgBoxF(lp * gRd, vec2(mix(0.014, 0.024, isQ), 0.043) * gRd, acr);
        float sgn = sign(lp.x);
        castOn(s, gb, H_BATON, 0.8 * bw);
        float ab = cover(gb.x) * bw;
        if (ab > 0.0) {
            Surf l = mkSurf(M_GOLD, vec3(0.0), 0.06, H_BATON);
            vec2 roof = acr * sgn * 0.5;
            float band = sat((gb.x + 0.004 * gRd) / gPx + 0.5);
            l.n = normalize(vec3(mix(roof, gb.yz * 0.9, band), 1.0));
            layer(s, l, ab);
        }
    }
}

void bezel(inout Surf s, vec2 P) {
    vec2 q = (P - gTilt * H_BEZEL - gC) / gRd;
    float r = length(q);
    if (r < 0.92 || r > 1.25) return;
    vec3 g = sgScale(sgAnnulus(q, 1.0, 1.085), gRd);
    castOn(s, g, H_BEZEL, 0.9);
    float a = cover(g.x);
    if (a <= 0.0) return;
    vec2 rad = q / max(r, 1e-5), tg = vec2(-rad.y, rad.x);
    float t = clamp((r - 1.0425) / 0.0425, -1.0, 1.0);
    Surf l = mkSurf(M_GOLD, vec3(0.0), 0.07, H_BEZEL);
    vec2 tilt = rad * t * 0.85;
#if Q_DETAIL >= 1
    tilt += tg * sin(atan(q.y, q.x) * 180.0) * 0.35 * smoothstep(0.1, 0.5, t);   // coin-edge fluting
#endif
    l.n = normalize(vec3(tilt, max(1.0 - 0.6 * t * t, 0.2)));
    layer(s, l, a);
}

void seam(inout Surf s, vec2 P, float c) {
    if (c < 0.004 || c > 0.996) return;
    vec2 q = (P - gTilt * H_SEAM - gC) / gRd;
    float r = length(q);
    vec3 g = vec3((abs(r - c * 0.86) - 0.007) * gRd, (q / max(r, 1e-5)) * sign(r - c * 0.86));
    castOn(s, g, H_SEAM, 0.8);
    float a = cover(g.x);
    if (a <= 0.0) return;
    Surf l = mkSurf(M_RHOD, vec3(0.0), 0.05, H_SEAM);
    l.n = roundN(g, 0.007 * gRd, 1.2);
    layer(s, l, a);
}

void dialAll(inout Surf s, vec2 P, vec4 w, vec2 hq) {
    vec2 q = (P - gC) / gRd;
    float r = length(q);
    vec3 gd = sgScale(sgCircle(q, 1.0), gRd);
    castOn(s, gd, H_DIAL, 0.9);
    float ad = cover(gd.x);
    if (ad > 0.0) {
        Surf b = mkSurf(M_SLATE, vec3(0.0), 0.3, H_DIAL);
        b.t = q / max(r, 1e-5); b.aniso = 0.6;
        layer(s, b, ad);
    }
    // iris: each mode owns an annulus of the content area (radius 0.86), CLOCK innermost
    float c1 = w.x, c2 = c1 + w.y, c3 = c2 + w.z;
    float rr = r / 0.86;
    float aa = gPx / (gRd * 0.86);
    float m0 = sat((c1 - rr) / aa + 0.5);
    float m1 = sat((rr - c1) / aa + 0.5) * sat((c2 - rr) / aa + 0.5);
    float m2 = sat((rr - c2) / aa + 0.5) * sat((c3 - rr) / aa + 0.5);
    float m3 = sat((rr - c3) / aa + 0.5);
    bool inside = r < 0.875;
    if (inside) {
        if (m0 > 0.0 && w.x > 0.001) { gMask = m0; clockContent(s, P, hq, 0); }
        if (m1 > 0.0 && w.y > 0.001) { gMask = m1; alarmContent(s, P, hq); }
        if (m2 > 0.0 && w.z > 0.001) { gMask = m2; timerContent(s, P); }
        if (m3 > 0.0 && w.w > 0.001) { gMask = m3; chronoContent(s, P, hq, 0); }
        gMask = 1.0;
        seam(s, P, c1); seam(s, P, c2); seam(s, P, c3);
    }
    chapter(s, P, w);
    // raised parts reach over the chapter ring: their masks follow the pointer roots' radius
    if (r < 1.02) {
        // pointer tips beyond the content area follow the CLOCK plate's own edge
        if (w.x > 0.001) { gMask = r < 0.86 ? m0 : smoothstep(0.86, 1.0, c1); if (gMask > 0.0) clockContent(s, P, hq, 1); }
        if (w.w > 0.001 && r < 0.87) { gMask = m3; if (gMask > 0.0) chronoContent(s, P, hq, 1); }
        gMask = 1.0;
    }
}

// ---- numerals -------------------------------------------------------------------------------------------------------

void numerals(inout Surf s, vec2 Pw, vec4 w) {
    vec2 tp = Pw - gTilt * H_NUM;
    vec2 fpx = tp * (0.5 * gMinRes) + 0.5 * uRes;
    vec4 tx = textureLod(uText, fpx / uRes, 0.0);
    float d = (0.5 - tx.r) * 2.0 * uTextSpread;
    float d2 = (0.5 - tx.g) * 2.0 * uTextSpread;
    // true drop shadow: look the SDF up toward the light
    // the dial under the hero sinks into a darker field (stronger while ringing) so the gold always reads
    float field = (1.0 - smoothstep(-0.02, 0.14, gHeroSd)) * mix(0.32, 0.62, uAlarm.y);
    s.vis *= 1.0 - field; s.ao *= 1.0 - field; s.emit *= 1.0 - 0.5 * field;
    float dh = H_NUM - s.h;
    if (dh > 0.0) {
        float ds = txd(fpx + gShadow * dh / gPx);
        float pen = clamp(dh * 0.6 / gPx, 1.0, uTextSpread * 1.6);
        s.vis *= 1.0 - 0.92 * sat(0.5 - ds / pen);
        s.ao *= 1.0 - mix(0.58, 0.80, smoothstep(0.05, 0.45, uAlarm.y)) * exp(-max(d, 0.0) / max(pen * 1.4, 1.0));
    }
    s.ao *= 1.0 - 0.72 * exp(-max(d2, 0.0) / max(3.5, uTextSpread * 0.45));   // dark halo behind the print
    float a = fillAA(d);
    if (a > 0.0) {
        vec2 e = vec2(1.5, 0.0);
        vec2 gr = vec2(txd(fpx + e.xy) - txd(fpx - e.xy), txd(fpx + e.yx) - txd(fpx - e.yx)) / 3.0;
        float bev = clamp(min(uTextSpread * 0.85, uHero.w * 0.09), 2.0, 64.0);
        float facet = sat(d + bev + 0.5);                 // 1 in the diamond-cut bevel
        vec2 nxy = gr * 0.95 * facet;
        float ph = tx.b;
        float turn = sin(ph * PI);
        nxy.y -= turn * 0.9;                              // a rolling digit sweeps the light across its face
        vec3 f0 = M_GOLD * (w.x + w.z) + M_ROSE * w.y + M_WGOLD * w.w;
        Surf l = mkSurf(f0, vec3(0.0), mix(0.15, 0.04, facet), H_NUM);
        // while ringing the sunrise floods the dial: the faces fill with black grand-feu enamel and only the
        // polished gold bevels keep the light, so the digits stay a dark, gold-rimmed shape on a bright ground
        float enamel = smoothstep(0.05, 0.45, uAlarm.y) * (1.0 - facet);
        l.f0 = mix(l.f0, vec3(0.035, 0.036, 0.045), enamel);
        l.dif = vec3(0.006, 0.007, 0.012) * enamel;
        l.rough = mix(l.rough, 0.10, enamel);
        l.n = normalize(vec3(nxy, 1.0));
        l.t = vec2(1.0, 0.0); l.aniso = 0.6 * (1.0 - facet) * (1.0 - enamel);
        l.emit = gKeyCol * 0.05 * pow(turn, 6.0) + f0 * (0.07 * (1.0 - enamel) + 0.10 * facet) * (1.0 - 0.5 * uVeil);   // polished rim catches the room
        layer(s, l, a);
    }
    float a2 = fillAA(d2);
    if (a2 > 0.0) {
        // lume-filled print: legible over any part of the movement
        Surf l = mkSurf(vec3(0.04), vec3(0.90, 0.85, 0.72), 0.45, H_NUM);
        l.emit = vec3(0.95, 0.88, 0.72) * 0.42 + vec3(0.30, 0.42, 0.36) * 0.25 * (1.0 - uDay.y);
        layer(s, l, a2);
    }
}

// ---- atmosphere -----------------------------------------------------------------------------------------------------
vec3 beams(vec2 P, vec2 fpx) {
    vec2 ld = normalize(gKeyDir.xy + vec2(1e-4));
    vec2 src = gC + ld * 3.0;
    vec2 v = P - src;
    float dist = length(v);
    float ang = atan(v.y, v.x);
    float da = wrapPi(ang - atan(gC.y - src.y, gC.x - src.x));
    float cone = smoothstep(0.62, 0.06, abs(da));
    float sh = 0.6 * nz(vec2(ang * 28.0, uTime * 0.11)) + 0.4 * nz(vec2(ang * 71.0 + 40.0, uTime * 0.23));
    sh = smoothstep(0.30, 0.85, sh);
    float dust = 0.55 + 0.45 * nz(P * 22.0 + vec2(uTime * 0.35, uTime * 0.12));
    float vis = 1.0;
#if Q_BEAM_STEPS > 0
    // light shafts shadowed by the numerals: march toward the light through the text layer
    vec2 stepPx = -v / max(dist, 1e-4) * (0.42 / float(Q_BEAM_STEPS)) / gPx;
    float jit = hash12(fpx);
    float occ = 0.0;
    for (int i = 0; i < Q_BEAM_STEPS; i++) {
        vec2 sp = fpx + stepPx * (float(i) + jit);
        occ += sat((textureLod(uText, sp / uRes, 0.0).r - 0.45) * 10.0);
    }
    vis = 1.0 - 0.7 * occ / float(Q_BEAM_STEPS);
#endif
    float inten = 0.036 * (1.0 + 1.3 * uEnergy) * (1.0 + 1.4 * uAlarm.y) * (1.0 - 0.75 * uVeil);
    inten *= 1.0 - gHero * mix(0.65, 0.92, uAlarm.y);   // never wash the numerals out
    return gKeyCol * inten * sh * cone * dust * vis * exp(-dist * 0.12);
}

vec3 crystal(vec2 P, vec3 V) {
    vec2 q = (P - gC) / gRd;
    float r = length(q);
    vec3 col = vec3(0.0);
    if (r < 1.0) {
        float edge = smoothstep(0.55, 1.0, r);
        vec3 n = normalize(vec3(q * (0.10 + edge * edge * 0.35), 1.0));
        vec3 rf = reflect(-V, n);
        float F = 0.02 + 0.98 * pow(1.0 - max(dot(n, V), 0.0), 5.0);
        col += envMap(rf, 0.03) * F * 2.0 * vec3(0.75, 0.85, 1.25);       // AR coating: a violet-blue cast
        float sw = fract(uTime / 16.0) * 3.4 - 1.7;
        float band = dot(q, normalize(vec2(1.0, -0.55))) - sw;
        col += vec3(1.0, 0.95, 0.88) * 0.09 * exp(-band * band * 30.0) * (1.0 - 0.8 * uVeil) * mix(0.4, 1.0, uMotion);
        vec2 kd = normalize(gKeyDir.xy + vec2(1e-4));
        col += gKeyCol * 0.06 * smoothstep(0.965, 0.995, r) * (0.35 + 0.65 * sat(dot(q / max(r, 1e-4), kd)));
    }
    // lens glint at the finger
    vec2 tch = (uTouch.xy - 0.5 * uRes) / (0.5 * gMinRes);
    float gl = max(uTouch.z, exp(-uTouch.w * 3.0)) * mix(0.4, 1.0, uMotion);
    if (gl > 0.002) {
        vec2 dv = P - tch;
        col += vec3(1.0, 0.86, 0.62) * gl * (exp(-dot(dv, dv) * 900.0) * 2.5 + exp(-dv.y * dv.y * 4000.0) * exp(-abs(dv.x) * 7.0) * 0.5);
    }
    return col;
}

// ---- main -----------------------------------------------------------------------------------------------------------
void main() {
    vec2 fc = gl_FragCoord.xy;
    gMinRes = min(uRes.x, uRes.y);
    gPx = 2.0 / gMinRes;
    gMask = 1.0;
    vec2 P = centered(fc);
    vec2 ext = uRes / gMinRes;
    vec4 w = uModeW / max(dot(uModeW, vec4(1.0)), 1e-3);
    float veil = uVeil, mot = uMotion, ringAmt = uAlarm.y;
    float t = uTime;

    // dial centred on the hero numerals
    gC = uHero.z > 1.0 ? (uHero.xy - 0.5 * uRes) / (0.5 * gMinRes) : vec2(0.0, 0.12);
    vec2 hq = uHero.zw / (0.5 * gMinRes);
    float room = min(ext.x - abs(gC.x), ext.y - abs(gC.y));
    // the content area (0.86 of the radius) must hold the numerals with a margin; prefer the screen fit otherwise
    gRd = clamp(max(room - 0.08, (hq.x + 0.07) / 0.86), 0.55, 1.0);
    gSc = gRd / 0.92;

    // camera: slow drift (motion setting), leaning toward a pressed finger
    vec2 tch = (uTouch.xy - 0.5 * uRes) / (0.5 * gMinRes);
    float press = uTouch.z;
    vec2 drift = vec2(sin(t * 0.071) + 0.5 * sin(t * 0.183 + 1.3), cos(t * 0.059) + 0.5 * sin(t * 0.137 + 0.4)) * 0.16;
    gTilt = (drift * (1.0 - 0.7 * veil) + (tch - gC) * 0.06 * press) * mot;
    vec3 V = normalize(vec3(-(P - gC) * 0.20 - gTilt * 1.5, 1.0));

    // lights
    vec3 key = normalize(vec3(-0.52, 0.62, 0.62));
    key = normalize(mix(key, normalize(vec3(tch - P, 0.9)), 0.65 * press));           // the light follows the finger
    vec3 sun = normalize(vec3(-0.86, 0.22, mix(0.30, 0.55, ringAmt)));
    key = normalize(mix(key, sun, smoothstep(0.0, 0.35, ringAmt)));                    // sunrise: low grazing light
    gKeyDir = key;
    gShadow = key.xy / max(key.z, 0.42);
    float urg = uTimer.w * w.z;
    vec3 kc = mix(vec3(1.0, 0.80, 0.58), mix(vec3(1.0, 0.42, 0.16), vec3(1.0, 0.80, 0.55), ringAmt), smoothstep(0.0, 0.3, ringAmt));
    kc = mix(kc, vec3(1.0, 0.45, 0.25), urg * 0.6);
    float ki = 2.9 * (1.0 + 0.45 * uEnergy) * mix(1.0, 2.4, ringAmt) * (1.0 - 0.55 * veil);
    float spotR = mix(6.0, 1.15, urg) * gRd;
    ki *= mix(1.0, smoothstep(spotR, spotR * 0.35, length(P - gC)), urg);
    ki *= 1.0 + 0.3 * urg * mot * pow(0.5 + 0.5 * cos(TAU * uTimer.y), 4.0);
    // waves of light: laps run out from the chronograph centre, bursts from their origin
    float wave = 0.0;
    float lw = uStopwatch.w;
    if (lw < 3.0) { float rr = length(P - gC) - lw * 1.4; wave += exp(-rr * rr * 90.0) * exp(-lw * 1.2) * w.w; }
    vec2 bo = (uBurst.xy - 0.5 * uRes) / (0.5 * gMinRes);
    if (uBurst.w > 0.0 && uBurst.z < 3.0) {
        float rr = length(P - bo) - uBurst.z * 1.8;
        wave += exp(-rr * rr * 60.0) * exp(-uBurst.z * 1.5) * min(uBurst.w, 1.5) * 0.7;
    }
    ki *= 1.0 + 2.2 * wave * mix(0.4, 1.0, mot);
    gKeyCol = kc * ki;
    gRimDir = normalize(vec3(0.72, -0.48, 0.42));
    gRimCol = vec3(0.42, 0.60, 1.0) * 1.5 * (1.0 - 0.6 * ringAmt) * (1.0 - 0.5 * veil) * (1.0 - 0.5 * urg);
    gAmbCol = mix(vec3(1.0, 0.90, 0.78), vec3(1.0, 0.72, 0.45), ringAmt) * 0.34 * mix(1.0, 1.6, ringAmt)
            * (1.0 - 0.6 * veil) * mix(1.0, 0.35, urg) * mix(0.85, 1.08, uDay.y);
    gRough = veil * 0.25;
    // soft box around the hero numerals: the sunrise flood is capped behind them
    vec2 hbx = abs(P - gC) - hq;
    float hsd = length(max(hbx, 0.0)) + min(max(hbx.x, hbx.y), 0.0);
    gHeroSd = hsd;
    gHero = 1.0 - smoothstep(-0.04, 0.22, hsd);
    gKeyCol *= 1.0 - 0.35 * ringAmt * gHero;
    gAmbCol *= 1.0 - 0.50 * ringAmt * gHero;

    // escapement: 4 Hz balance; the timer's last 10 s quicken it toward 6 Hz (phase offsets are whole turns,
    // and the escape wheel's 3 spokes make every such jump invisible)
    float u10 = clamp(10.0 - uTimer.y, 0.0, 10.0);
    float ph = TAU * 4.0 * mod(t, 1500.0) + TAU * 2.0 * (u10 * u10 / 20.0);
    float A = 1.75 * (1.0 - 0.45 * veil) * mix(0.55, 1.0, mot) * (1.0 + 0.2 * urg);
    gBal = A * sin(ph);
    gBalW = A * TAU * 4.0 * (1.0 + 0.05 * u10) * cos(ph);
    gBeat = ph / PI;
    float isDone = (abs(uBurstKind - 6.0) < 0.5 && uBurst.w > 0.0) ? 1.0 : 0.0;
    float bz = uBurst.z;
    gSpin = isDone * 7.0 * bz * exp(-bz * 1.4) * mix(0.3, 1.0, mot);
    gTrain = t * 0.22 + uModePos * 0.9 + gSpin;
    float land = smoothstep(0.9, 1.1, uRes.x / uRes.y);
    gTuck = max(max((w.z + w.w) * (1.0 - land), smoothstep(0.0, 0.04, ringAmt)), land);

    // sapphire crystal: the domed edge pulls the image inward; a tap sends a ripple through it
    vec2 dq = (P - gC) / gRd;
    float rq = length(dq);
    vec2 Pw = P;
    if (rq < 1.0) { float k = smoothstep(0.62, 1.0, rq); Pw = gC + dq / max(rq, 1e-4) * (rq + 0.035 * k * k) * gRd; }
    if (uBurst.w > 0.0 && uBurst.z < 1.6) {
        vec2 v = Pw - bo; float l = length(v);
        float rr = l - uBurst.z * 1.1;
        Pw += v / max(l, 1e-3) * 0.012 * sin(rr * 60.0) * exp(-rr * rr * 40.0) * exp(-uBurst.z * 2.5) * mot;
    }

    Surf s = mkSurf(M_RUTH, vec3(0.0), 0.35, H_PLATE);
    float rw = length(Pw - gC) / gRd;
    if (rw > 1.02) movement(s, Pw);
    if (rw < 1.06) dialAll(s, Pw, w, hq);
    bezel(s, Pw);
    numerals(s, Pw, w);

    vec3 col = shade(s, V);
    col += beams(P, fc);
    col += crystal(P, V);
    // timer completion: a flare of light from the dial
    float fl = isDone * exp(-bz * 1.6) * mix(0.35, 1.0, mot);
    if (fl > 0.001) {
        vec2 d = P - gC;
        col += vec3(1.0, 0.75, 0.45) * fl * (3.0 * exp(-dot(d, d) * 2.5) + 1.2 * exp(-d.y * d.y * 300.0) * exp(-abs(d.x) * 1.2));
    }
    col *= mix(1.0, 0.45, veil);
    fragColor = vec4(max(col, vec3(0.0)), 1.0);
}
