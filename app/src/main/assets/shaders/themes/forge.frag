// Forge: black hammered iron and soot, seams of molten metal creeping through it, a coal hearth breathing under
// bellows, a crucible of liquid metal (TIMER), a grinding wheel throwing a sheaf of sparks (STOPWATCH), a cold forge
// that ignites (ALARM), and numerals cast in liquid steel: white-hot cores, orange flanks, a dark crust at the edge.
// A cool blue window light is the only cold thing in the room: it rims the crust and the iron for contrast.
// Contrast rule: iron stays at 0.02..0.1, incandescent things are well above 1, and the numerals sit in a pool of
// their own shadow so nothing bright ever crowds them.

#if QUALITY == 0
#define Q_VORO   0
#define Q_OCT    2
#define Q_SPARK  2
#define Q_FLAME  2
#define Q_DETAIL 0
#define Q_SPIT   2
#elif QUALITY == 1
#define Q_VORO   1
#define Q_OCT    3
#define Q_SPARK  3
#define Q_FLAME  2
#define Q_DETAIL 1
#define Q_SPIT   3
#elif QUALITY == 2
#define Q_VORO   1
#define Q_OCT    3
#define Q_SPARK  4
#define Q_FLAME  3
#define Q_DETAIL 2
#define Q_SPIT   4
#else
#define Q_VORO   1
#define Q_OCT    3
#define Q_SPARK  6
#define Q_FLAME  3
#define Q_DETAIL 3
#define Q_SPIT   6
#endif

// ---- globals (set once in main) -------------------------------------------------------------------------------
vec4  gW;                       // normalised mode weights
float gT, gMot, gVeil, gEn, gPx, gMn;
vec2  gExt, gHC, gHH;           // screen half extents, hero centre / half extents (centered units)
float gBreath, gStrike, gApp, gIgn, gFrac, gUrg, gLap, gDone, gDoneT, gFlick;
float gHeat, gFlameH, gBedY, gNumT, gMetT, gSeamBase;
vec3  gWinCol;                  // window light (cool)
vec3  gCru;                     // crucible: rim centre xy, outer half width
float gCruH, gCruDl, gCruA;     // body depth, metal depth below the rim, alpha
vec3  gWh;                      // grinding wheel: centre xy, radius
float gWhA, gWhRun, gWhSpin, gWhCA;
vec2  gContact;                 // wheel contact point
vec2  gTouchP; float gTouchK;
vec2  gBurstP; float gBurstT, gBurstS;

const vec2 WIN_DIR = vec2(-0.75, 0.66);   // toward the window (upper left), image plane
const vec3 WARM = vec3(1.0, 0.40, 0.11);

float sq(float x) { return x * x; }
float wrapPi(float a) { return a - TAU * floor(a / TAU + 0.5); }
float sdBox(vec2 p, vec2 b) { vec2 d = abs(p) - b; return length(max(d, 0.0)) + min(max(d.x, d.y), 0.0); }

/** Blackbody-ish ramp: 0 black, 0.3 deep red, 0.5 orange, 0.75 yellow, 1 white-hot (~6), 1.3 blinding. */
vec3 bb(float t) {
    t = clamp(t, 0.0, 1.6);
    vec3 c = vec3(sat(t * 1.9), pow(sat(t * 1.45 - 0.33), 1.5), pow(sat(t * 1.6 - 0.85), 1.4));
    return c * (6.0 * t * t * t + 0.2 * t);
}

/** Cellular noise: x F1, y F2, z cell hash; toC = vector from p to the nearest centre (cell units). */
vec3 voro(vec2 p, out vec2 toC) {
    vec2 ip = floor(p), fp = p - ip;
    float d1 = 8.0, d2 = 8.0, id = 0.0;
    toC = vec2(0.0);
    for (int j = -1; j <= 1; j++) {
        for (int i = -1; i <= 1; i++) {
            vec2 o = vec2(float(i), float(j));
            vec2 h = hash22(ip + o);
            vec2 v = o + 0.12 + 0.76 * h - fp;
            float d = dot(v, v);
            if (d < d1) { d2 = d1; d1 = d; toC = v; id = h.x; } else if (d < d2) { d2 = d; }
        }
    }
    return vec3(sqrt(d1), sqrt(d2), id);
}

// ---- sparks ----------------------------------------------------------------------------------------------------
/**
 * A fan of glowing streaks from O around direction ang0 (+-spread), binned by launch angle (O(layers), no per-spark
 * loop). spd units/s, grav units/s^2 (down), life s. oneShot 1 = a single burst started tm seconds ago.
 */
vec3 sparkFan(vec2 P, vec2 O, float ang0, float spread, float spd, float grav, float life, float tm, float dens,
              float seed, float oneShot) {
    vec3 acc = vec3(0.0);
    vec2 v0 = P - O;
    float r0 = length(v0);
    if (r0 > spd * life * 1.3 + 0.1) return acc;
    for (int L = 0; L < Q_SPARK; L++) {
        float fl = float(L);
        float s = spd * (0.55 + 0.22 * fl);
        float tt = r0 / s;
        vec2 v = v0 + vec2(0.0, 0.5 * grav * tt * tt);   // undo the fall so a spark bins by its launch angle
        float r = length(v);
        float a = wrapPi(atan(v.y, v.x + 1e-6) - ang0);
        if (abs(a) < spread) {
            float N = 22.0 + 12.0 * fl;
            float x = (a / spread * 0.5 + 0.5) * N;
            float id = floor(x);
            vec3 h = hash33(vec3(id + 3.0, fl * 7.1 + seed, seed * 3.7 + 1.0));
            if (h.x < dens) {
                float rate = 0.8 + 0.4 * h.y;
                float ph = mix(fract(tm / life * rate + h.z), min(tm / life * rate, 1.0), oneShot);
                float head = s * life * ph * (1.0 - 0.35 * ph);           // drag
                float len = (0.03 + 0.09 * h.y) * (1.0 - 0.6 * ph) * (0.5 + 0.5 * spd);
                float along = head - r;                                    // > 0 behind the head
                float perp = abs(fract(x) - 0.5 - (h.z - 0.5) * 0.5) * (2.0 * spread / N) * r;
                float w = 0.0020 + 0.0018 * (1.0 - ph) + gPx * 0.35;
                float m = exp(-sq(perp / w)) * smoothstep(-0.006, 0.0, along) * sat(1.0 - along / max(len, 1e-3));
                float fade = (1.0 - ph) * smoothstep(0.0, 0.04, ph);
                acc += bb(1.08 - 0.5 * ph - 0.25 * sat(along / max(len, 1e-3))) * m * fade;
            }
        }
    }
    return acc;
}

// ---- the iron wall ---------------------------------------------------------------------------------------------
float windowPatch(vec2 Pb) {
    vec2 wq = Pb - vec2(-0.55 * gExt.x - 0.15, 0.58 * gExt.y);
    wq.x += wq.y * 0.55;                                          // sheared: the light comes down from the left
    vec2 hb = vec2(0.36, 0.56);
    float box = 1.0 - smoothstep(-0.07, 0.07, sdBox(wq, hb));
    vec2 c = (wq + hb) / vec2(hb.x, hb.y * 2.0 / 3.0);            // 2 x 3 panes
    vec2 dd = abs(c - floor(c + 0.5)) * vec2(hb.x, hb.y * 2.0 / 3.0);
    float bars = smoothstep(0.010, 0.032, min(dd.x, dd.y));
    return box * bars;
}

vec3 wall(vec2 P, vec2 Pb, float hsd) {
    // hammered iron: each dimple is a shallow cup, the ridges between them catch the light
    vec2 nxy;
    float ridge;
#if Q_VORO
    vec2 toC;
    vec3 vo = voro(Pb * 9.0, toC);
    nxy = toC * 0.62;
    ridge = 1.0 - smoothstep(0.0, 0.09, vo.y - vo.x);
#else
    vec2 tp = Pb * 44.0;
    float n0 = tnoise(tp);
    nxy = vec2(tnoise(tp + vec2(0.6, 0.0)) - n0, tnoise(tp + vec2(0.0, 0.6)) - n0) * -2.6;
    ridge = 0.0;
#endif
    float gr = tnoise(Pb * 150.0);
    float soot = 0.6 * vnoise(Pb * 1.4 + 5.0) + 0.4 * vnoise(Pb * 4.1 + 9.0);
    float alb = 0.052 * mix(0.30, 1.25, soot) * (0.8 + 0.4 * gr);
    vec3 N = normalize(vec3(nxy + (gr - 0.5) * 0.12, 1.0));

    // seams: a level set of fbm, measured in pixels so lines stay crisp at any scale
    float n = fbm(Pb * 1.25 + vec2(3.1, 7.7), Q_OCT);
    float fw = max(fwidth(n), 1e-5);
    float dpx = abs(n - 0.47) / fw;
    float wpx = (0.5 + 1.5 * vnoise(Pb * 3.3 + 11.0)) * max(gMn / 1080.0, 0.5);
    float mask = smoothstep(0.32, 0.60, vnoise(Pb * 0.75 + 21.0));
    float core = sat(wpx + 0.5 - dpx) * mask;
    float halo = exp(-dpx / (wpx * 3.0 + 2.0)) * mask;
    alb *= 1.0 - 0.75 * core;

    // seam temperature per mode
    float a = sat((P.y + gExt.y) / (2.0 * gExt.y) * 0.82 + 0.18 * vnoise(Pb * 2.3 + 4.0));
    float since = fract(uClock.z / 60.0 - a);                    // minutes since the creeping front passed here
    float Tc = 0.26 + 0.34 * exp(-since * 4.5) + 0.40 * exp(-since * 90.0);
    Tc *= 0.92 + 0.12 * gBreath;
    float Ta = 0.10 + 0.30 * gApp;
    float igF = sat((gIgn * 1.35 - a) * 5.0);                    // ignition races up the seams
    Ta = max(Ta, (0.42 + 0.26 * gIgn) * igF);
    float Tt = 0.22 + 0.34 * gFrac;
    float Ts = 0.24 + 0.40 * gLap;
    float T = dot(gW, vec4(Tc, Ta, Tt, Ts)) + 0.15 * gEn;
    float tch = gTouchK * exp(-dot(P - gTouchP, P - gTouchP) / 0.03);
    float rb = length(P - gBurstP) - gBurstT * 1.25;
    float shock = exp(-rb * rb * 140.0) * exp(-gBurstT * 2.4) * gBurstS;
    T += 0.45 * tch + 0.35 * shock;
    T *= 1.0 - 0.55 * exp(-max(hsd, 0.0) * 6.0);               // keep the numerals' surroundings dark
    T *= 1.0 - 0.45 * gVeil;

    // lights: the window (cool, through mullions) and warm sources below / around
    vec3 Lw = normalize(vec3(WIN_DIR, 0.55));
    float win = windowPatch(Pb);
    float ndW = max(dot(N, Lw), 0.0);
    vec3 H = normalize(Lw + vec3(0.0, 0.0, 1.0));
    float spW = pow(max(dot(N, H), 0.0), 28.0);
    vec3 cool = gWinCol * ((0.12 + 1.4 * win) * ndW * alb + (0.010 + 0.10 * win) * spW * (0.4 + 0.6 * ridge));

    vec3 warmL = vec3(0.0);
    // hearth below
    vec2 hp = vec2(P.x * 0.7, gBedY - 0.15);
    float Ih = gHeat * 0.85 * exp(-max(P.y - gBedY, 0.0) * 2.2);
    vec3 L1 = normalize(vec3(hp - P, 0.45));
    // touch: heat follows the finger
    vec3 L2 = normalize(vec3(gTouchP - P, 0.25));
    float It = gTouchK * 1.3 * exp(-length(P - gTouchP) * 4.0);
    // the cast numerals light the iron around them
    vec3 L3 = normalize(vec3(gHC - P, 0.6));
    float In = 0.30 * gNumT * exp(-max(hsd, 0.0) * 3.5);
    // crucible / wheel contact
    vec2 cp = vec2(gCru.x, gCru.y - gCruDl);
    vec3 L4 = normalize(vec3(cp - P, 0.4));
    float Ic = gCruA * 0.9 * gMetT * exp(-length((P - cp) * vec2(0.8, 1.0)) * 2.6);
    vec3 L5 = normalize(vec3(gContact - P, 0.3));
    float Iw = gWhA * gWhRun * 1.2 * exp(-length(P - gContact) * 3.0);
    float d1 = max(dot(N, L1), 0.0) * Ih, d2 = max(dot(N, L2), 0.0) * It, d3 = max(dot(N, L3), 0.0) * In;
    float d4 = max(dot(N, L4), 0.0) * Ic, d5 = max(dot(N, L5), 0.0) * Iw;
    float s1 = pow(max(dot(N, normalize(L1 + vec3(0.0, 0.0, 1.0))), 0.0), 20.0) * Ih;
    float s4 = pow(max(dot(N, normalize(L4 + vec3(0.0, 0.0, 1.0))), 0.0), 20.0) * Ic;
    float s5 = pow(max(dot(N, normalize(L5 + vec3(0.0, 0.0, 1.0))), 0.0), 20.0) * Iw;
    warmL = WARM * ((d1 + d2 + d3 + d4 + d5) * alb + (s1 + s4 + s5) * 0.035 * (0.5 + 0.5 * ridge));
    warmL += vec3(1.0, 0.86, 0.6) * d5 * alb * 0.6;              // the sparks' light is whiter

    vec3 col = cool + warmL + vec3(0.004, 0.0045, 0.006) * alb * 20.0;
    // molten seams + the iron glowing around them
    T = min(T, 0.78);
    col += bb(T) * core + bb(T * 0.85) * halo * 0.30;
    // heat on the iron itself: under the finger, behind a shockwave
    col += bb(0.22 + 0.42 * min(tch + shock, 1.2)) * min(tch + shock, 1.2) * 0.5;
    return col;
}

/** A cold shaft of window light hanging in the smoky air. */
vec3 shaft(vec2 P, float k) {
    vec2 d = normalize(-WIN_DIR);
    vec2 o = vec2(-0.6 * gExt.x, 0.75 * gExt.y);
    vec2 v = P - o;
    float along = dot(v, d), perp = dot(v, vec2(-d.y, d.x));
    float beam = exp(-sq(perp / (0.30 + 0.12 * along))) * smoothstep(-0.4, 0.5, along) * exp(-max(along, 0.0) * 0.38);
    float smoke = 0.55 + 0.45 * vnoise(P * 3.0 + vec2(gT * 0.06, -gT * 0.03));
    return gWinCol * 0.05 * beam * smoke * k;
}

// ---- hearth ----------------------------------------------------------------------------------------------------
vec3 hearth(vec3 col, vec2 P) {
    float yTop = gBedY + 0.05 * (vnoise(vec2(P.x * 4.0, 3.7)) - 0.5) + 0.02 * (vnoise(vec2(P.x * 13.0, 9.1)) - 0.5);
    float hy = P.y - yTop;
    // the fire's own light in the smoky air above the bed
    col += WARM * gHeat * 0.06 * exp(-max(hy, 0.0) * 3.5);
    // flames
    float fh = gFlameH;
    if (hy > -0.06 && hy < fh * 1.8 + 0.12) {
        float sp = gT * mix(0.35, 1.0, gMot) * (1.2 + 0.8 * gIgn);
        vec2 fq = vec2(P.x * 3.4, hy * 1.7 - sp * 1.4);
        fq.x += 0.35 * sin(fq.y * 1.3 + gT * 0.7 * gMot);
        float n = fbm(fq, Q_FLAME);
        float fl = sat((n - 0.22) * 2.4 - max(hy, 0.0) / max(fh, 0.02));
        fl *= fl;
        col += bb(0.40 + 0.50 * fl * sat(gHeat / 1.6) + 0.15 * gIgn) * fl * 0.8 * sat(hy / 0.02 + 1.0);
    }
    if (hy < 0.04) {
        vec2 toC;
        vec3 vo = voro(P * vec2(8.0, 10.0) + vec2(13.0, 0.0), toC);
        float depth = max(-hy, 0.0);
        float hk = min(gHeat * exp(-depth * 1.9), 1.7);
        float gap = 1.0 - smoothstep(0.015, 0.09, vo.y - vo.x);
        float lumpH = 0.35 + 0.65 * hash11(vo.z * 917.0);
        hk *= lumpH;
        vec3 Nc = normalize(vec3(-toC * 1.4, 1.0));                // convex lumps
        float lit = sat(dot(Nc, normalize(vec3(0.0, 0.7, 0.7))));
        float ember = smoothstep(0.62, 0.92, tnoise(P * 55.0 + vo.z * 97.0 + vec2(0.0, gT * 0.3)))
                    * (0.65 + 0.35 * sin(gT * 2.7 + vo.z * 40.0) * gMot);
        vec3 coal = vec3(0.020, 0.019, 0.021) * (0.4 + lit * (0.6 + 1.5 * gHeat))
                  + bb(0.20 + 0.40 * hk) * gap
                  + bb(0.26 + 0.34 * hk) * ember * 0.55 * (1.0 - gap) * step(0.55, lumpH);
        float cov = sat((-hy + 0.035 * (0.55 - vo.x)) / gPx + 0.5);
        col = mix(col, coal, cov);
    }
    return col;
}

// ---- crucible (TIMER) ------------------------------------------------------------------------------------------
vec3 crucible(vec3 col, vec2 P) {
    float Rx = gCru.z, Ry = Rx * 0.36, Hb = gCruH;
    vec2 q = P - gCru.xy;
    if (abs(q.x) > Rx * 1.25 || q.y > Ry * 1.6 || q.y < -Hb - 0.08) return col;
    // body: a tapered pot with a rounded foot, topped by the rim ellipse
    float s = sat(-q.y / Hb);
    float hw = Rx * (1.0 - 0.24 * s * s);
    vec2 bq = vec2(abs(q.x) - hw, -q.y - Hb);
    float rr = Rx * 0.35;
    float dBody = q.y > 0.0 ? 1.0 : length(max(bq + rr, 0.0)) + min(max(bq.x + rr, bq.y + rr), 0.0) - rr;
    float eo = (length(q / vec2(Rx, Ry)) - 1.0) * Ry;
    float covBody = max(fillAA(dBody / gPx), fillAA(eo / gPx));
    // a soft contact shadow around the pot
    col *= 1.0 - 0.55 * gCruA * exp(-max(min(dBody, eo), 0.0) / 0.05);
    if (covBody <= 0.0) return col;

    // shell: dark graphite, rimmed blue by the window, glowing dull red low down where it sits in the coals
    float nx = clamp(q.x / max(hw, 1e-3), -1.0, 1.0);
    vec3 N = normalize(vec3(nx, -0.12, sqrt(max(1.0 - nx * nx, 0.0)) + 0.05));
    vec3 Lw = normalize(vec3(WIN_DIR, 0.5));
    float rimW = pow(sat(dot(N, Lw)), 3.0);
    float warmUp = sat(dot(N, normalize(vec3(0.0, -1.0, 0.4))));
    float hot = gMetT * smoothstep(0.55, 1.0, s);
    vec3 shell = vec3(0.016, 0.015, 0.016)
               + WARM * 0.025 * warmUp * gHeat
               + gWinCol * 0.16 * rimW * rimW
               + bb(0.16 + 0.28 * hot) * 0.5;
    // rim lip and the opening
    float ei = (length(q / vec2(Rx * 0.88, Ry * 0.80)) - 1.0) * Ry * 0.80;
    float covOpen = fillAA(ei / gPx);
    vec3 lip = vec3(0.03) * (0.3 + gWinCol * 2.0 * sat(-q.x / Rx + 0.3)) + bb(gMetT * 0.62) * 0.20 * sat(q.y / Ry + 0.5);
    float onLip = fillAA(eo / gPx) * (1.0 - covOpen) * step(-Ry * 1.2, q.y);
    vec3 c = mix(shell, lip, onLip);

    if (covOpen > 0.0) {
        float dl = gCruDl;
        float sL = sat(dl / Hb);
        float hwL = Rx * 0.88 * (1.0 - 0.24 * sL * sL);
        float RyL = hwL * Ry / Rx;
        vec2 qm = q + vec2(0.0, dl);
        float em = (length(qm / vec2(hwL, RyL)) - 1.0) * RyL;
        float onMetal = max(fillAA(em / gPx), step(qm.y, 0.0));
        // far inner wall, lit by the metal below it
        float above = max(qm.y, 0.0);
        vec3 inner = vec3(0.02, 0.018, 0.018) + bb(gMetT * 0.85) * 0.16 * exp(-above / (Ry * 0.45 + 0.01));
        // molten surface
        vec2 uv = qm / vec2(hwL, RyL);
        float ru = length(uv);
        float n1 = vnoise(uv * 3.4 + vec2(gT * 0.12, -gT * 0.09));
        float n2 = vnoise(uv * 8.5 - vec2(gT * 0.25, gT * 0.17));
        float Tm = gMetT * (1.0 - 0.16 * ru * ru) + 0.08 * (n1 - 0.5) + 0.04 * (n2 - 0.5);
        vec3 metal = bb(Tm);
        // crust plates grow from the cool wall inward as time drains
        vec2 toC;
        vec3 vc = voro(uv * vec2(4.0, 4.0) + vec2(0.0, gT * 0.02), toC);
        float thr = mix(1.30, 0.42, sat(1.0 - gFrac));
        float plate = smoothstep(thr, thr + 0.10, vc.z * 0.55 + 0.55 * ru + 0.25 * n1);
        float crack = 1.0 - smoothstep(0.0, 0.07, vc.y - vc.x);
        vec3 crust = vec3(0.030, 0.028, 0.027) + bb(Tm * 0.45) * 0.5 + bb(Tm * 0.92) * crack;
        metal = mix(metal, crust, plate * (1.0 - crack * 0.6));
        // the window mirrored in the liquid
        metal += gWinCol * 0.6 * exp(-sq((uv.y - 0.45) / 0.18) - sq((uv.x + 0.30) / 0.30)) * (1.0 - plate);
        // meniscus at the wall
        metal += bb(gMetT) * 0.10 * exp(-sq(em / (gPx * 2.5)));
        c = mix(c, mix(inner, metal, onMetal), covOpen);
    }
    return mix(col, c, covBody * gCruA);
}

/** Spits from an urgent crucible, and the pour + spark fountain of a completed timer. Additive, over the numerals' back layer. */
vec3 crucibleFx(vec2 P) {
    vec3 acc = vec3(0.0);
    vec2 sc = vec2(gCru.x, gCru.y - gCruDl);
    float hwL = gCru.z * 0.85;
    if (gUrg > 0.01) {
        for (int i = 0; i < Q_SPIT; i++) {
            float fi = float(i);
            float per = 0.55 + 0.35 * hash11(fi * 3.1);
            float cyc = gT / per + hash11(fi * 7.7);
            float ph = fract(cyc);
            vec3 h = hash33(vec3(fi, floor(cyc), 5.0));
            if (h.z < 0.35 + 0.6 * gUrg) {
                vec2 p0 = sc + vec2((h.x - 0.5) * hwL * 1.4, 0.0);
                float vy = 0.6 + 0.6 * h.y, vx = (h.y - 0.5) * 0.6;
                float tt = ph * per;
                vec2 pp = p0 + vec2(vx * tt, vy * tt - 2.4 * tt * tt);
                float dd = length(P - pp);
                acc += bb(1.0 - 0.4 * ph) * exp(-sq(dd / (0.006 + gPx))) * (1.0 - ph) * gUrg * gMot;
            }
        }
    }
    if (gDone > 0.5 && gDoneT < 4.5) {
        // a stream of white metal falls from above into the pot
        float topY = gExt.y + 0.1;
        float head = topY - gDoneT * 5.0;
        float tail = topY - max(gDoneT - 2.3, 0.0) * 5.0;
        float sx = sc.x - gCru.z * 0.35 + 0.012 * sin(P.y * 9.0 + gT * 7.0) * gMot;
        if (P.y > max(head, sc.y) && P.y < tail) {
            float w = 0.011 + 0.006 * sat((P.y - sc.y) * 0.5);
            float dx = abs(P.x - sx);
            float band = 0.85 + 0.15 * vnoise(vec2(P.x * 60.0, P.y * 9.0 + gDoneT * 30.0));
            acc += bb(1.06 * band) * fillAA((dx - w) / gPx) * gCruA;
            acc += WARM * 0.5 * exp(-dx / 0.05) * gCruA;
        }
        // splash fountain where it lands
        float fk = smoothstep(0.15, 0.4, gDoneT) * (1.0 - smoothstep(2.4, 3.6, gDoneT));
        if (fk > 0.0) acc += sparkFan(P, vec2(sx, sc.y), 0.5 * PI, 1.05, 2.6, 3.4, 0.8, gDoneT, 0.75, 11.0, 0.0) * fk * gCruA * 0.7;
    }
    return acc;
}

// ---- grinding wheel (STOPWATCH) --------------------------------------------------------------------------------
vec3 wheel(vec3 col, vec2 P) {
    vec2 q = P - gWh.xy;
    float R = gWh.z;
    float r = length(q);
    col *= 1.0 - 0.6 * gWhA * exp(-max(r - R, 0.0) / 0.05);
    if (r > R + 2.0 * gPx) return col;
    float rn = r / R;
    vec2 dir = q / max(r, 1e-5);
    float blur = sat(gWhRun);
    vec2 qr = rot(gWhSpin) * q;
    // abrasive stone: grain, spun into rings while it runs
    float grain = mix(tnoise(qr * 170.0), tnoise(vec2(r * 170.0, 17.0)), blur * 0.9);
    float coarse = mix(vnoise(qr * 9.0), vnoise(vec2(r * 9.0, 3.0)), blur);
    float ang = atan(q.y, q.x + 1e-6);
    float behind = mod(gWhCA - ang, TAU);
    float trail = exp(-behind * 1.6) * smoothstep(0.80, 0.99, rn) * gWhRun;
    float contactL = exp(-length(P - gContact) * 3.2) * gWhRun;
    vec3 stone = vec3(0.034, 0.033, 0.034) * (0.45 + 1.1 * grain) * mix(0.7, 1.25, coarse);
    vec3 face = stone * (0.35 + gWinCol * 0.45 + WARM * 2.6 * contactL);
    // dressing grooves
    face *= 0.85 + 0.15 * sin(rn * 70.0);
    // hub: turned steel flange with bolts
    float hubC = fillAA((r - 0.34 * R) / gPx);
    float aniso = pow(abs(dot(dir, normalize(WIN_DIR))), 10.0);
    vec3 steel = vec3(0.030, 0.031, 0.035) + gWinCol * 0.22 * aniso + WARM * 0.25 * contactL;
    steel *= 0.9 + 0.1 * sin(r * 900.0 / max(R, 0.1));
    float ba = atan(qr.y, qr.x + 1e-6);
    float sector = floor(ba / (TAU / 5.0) + 0.5) * (TAU / 5.0);
    vec2 bp = vec2(cos(sector), sin(sector)) * 0.24 * R;
    float bolt = fillAA((length(qr - bp) - 0.035 * R) / gPx);
    float boltRing = exp(-sq((rn - 0.24) / 0.03)) * 0.5;
    bolt = mix(bolt, boltRing, blur * 0.9);
    steel = mix(steel, vec3(0.09, 0.09, 0.10) + gWinCol * 0.25, bolt);
    face = mix(face, steel, hubC);
    // chamfered rim: blue on the window side
    float rim = smoothstep(0.955, 0.985, rn);
    face += rim * (gWinCol * 0.40 * sat(dot(dir, normalize(WIN_DIR))) + WARM * 0.5 * contactL);
    // the rim carries the heat of the contact around behind it
    face += bb(0.42 + 0.45 * trail) * trail * 0.9;
    face += bb(1.12) * exp(-sq(length(P - gContact) / 0.022)) * gWhRun;
    face += bb(1.0) * 0.35 * gLap * exp(-sq(length(P - gContact) / 0.08)) * mix(0.3, 1.0, gMot);
    return mix(col, face, fillAA((r - R) / gPx) * gWhA);
}

/** The workpiece pressed to the wheel (it sweeps round like a seconds hand), then the sheaf of sparks. */
vec3 wheelFront(vec3 col, vec2 P) {
    vec2 dirc = normalize(gContact - gWh.xy + vec2(1e-5));
    vec2 a = gContact + dirc * 0.004, b = gContact + dirc * 0.30;
    vec2 pa = P - a, ba = b - a;
    float h = sat(dot(pa, ba) / dot(ba, ba));
    float dd = length(pa - ba * h) - 0.018;
    float cov = fillAA(dd / gPx) * gWhA;
    if (cov > 0.0) {
        float sideW = sat(dot(normalize(pa - ba * h + vec2(1e-5)), normalize(WIN_DIR)));
        vec3 bar = vec3(0.04, 0.042, 0.046) + gWinCol * 0.35 * sideW * sideW;
        float heat = exp(-h * 0.30 / 0.05) * gWhRun;
        bar += bb(0.45 + 0.6 * heat) * heat;
        col = mix(col, bar, cov);
    }
    if (gWhRun > 0.01) {
        vec2 tang = vec2(dirc.y, -dirc.x);                        // clockwise spin
        vec2 sd = normalize(tang + 0.30 * dirc);
        col += sparkFan(P, gContact, atan(sd.y, sd.x), 0.30, 2.6, 2.2, 0.55, gT, 0.8, 3.0, 0.0) * gWhRun * gWhA * 0.9;
    }
    if (gLap > 0.01) col += sparkFan(P, gContact, atan(dirc.y, dirc.x), 1.3, 1.8, 2.6, 0.6, uStopwatch.w, 0.7, 7.0, 1.0) * gWhA;
    return col;
}

// ---- numerals: cast in liquid steel ----------------------------------------------------------------------------
vec3 numerals(vec3 col, vec2 pxT) {
    vec3 behind = col;
    vec4 ts = texture(uText, pxT / uRes);
    float d = (0.5 - ts.r) * 2.0 * uTextSpread;                 // px, negative inside
    vec2 gd = vec2(dFdx(d), dFdy(d));
    // half stroke width of the heavy condensed figures (the depth -d peaks there)
    float W = clamp(uHero.w * 0.20, 2.5, uTextSpread);
    float bE = sat(ts.b);
    float melt = smoothstep(0.0, 0.35, bE) * (1.0 - smoothstep(0.85, 1.0, bE) * 0.3);
    // the cast sits in its own shadow (black iron) with a thin seep of heat at the edge
    float prox = sq(sat(1.0 - max(d, 0.0) / uTextSpread)) * step(0.004, ts.r);
    col *= 1.0 - 0.72 * prox;
    col += vec3(1.0, 0.30, 0.06) * 0.30 * gNumT * prox * prox * prox;

    float cov = fillAA(d);
    float soft = smoothstep(0.30, 0.50, ts.r) * melt * 0.85;   // mid-morph plateaus read as molten, never as holes
    float a = max(cov, soft);
    if (a > 0.0) {
        float di = max(-d, 0.0);
        float k = sat(di / W);
        vec2 gn = gd / max(length(gd), 1e-5);                     // outward
        float id = ts.a * 61.0;
        vec2 fp = pxT / W;
        float fs = mix(1.0, 3.5, melt) * mix(0.3, 1.0, gMot);
        float n1 = vnoise(fp * 0.55 + vec2(id, gT * 0.22 * fs));
        float n2 = vnoise(fp * 1.40 + vec2(gT * 0.31 * fs, id * 1.7));
        float n = 0.62 * n1 + 0.38 * n2;
        float T = gNumT * mix(0.54, 1.0, pow(smoothstep(0.0, 1.0, k), 0.85)) + 0.14 * (n - 0.5)
                + (fract(id * 0.37) - 0.5) * 0.04 + 0.12 * melt * (1.0 - 0.5 * k);
        vec3 metal = bb(T);
        // crust: a dark skin at the edge and slag rafts on the cooler flanks
        float cw = W * 0.16 + 0.7;
        float rim = 1.0 - smoothstep(cw * 0.55, cw * 1.25, di);
        float rafts = smoothstep(0.66, 0.74, n + 0.32 * (1.0 - k) - 0.15 * gIgn) * (1.0 - smoothstep(0.35, 0.7, k));
        float crust = max(rim, rafts) * (1.0 - melt);
        vec3 crustC = vec3(0.022, 0.020, 0.022) + bb(T * 0.42) * 0.7
                    + gWinCol * 0.45 * pow(sat(dot(gn, normalize(WIN_DIR))), 2.0) * rim;
        metal = mix(metal, crustC, crust);
        // glowing meniscus where the liquid meets its skin, brightest on top edges
        float men = exp(-sq((di - cw * 1.3) / (W * 0.07 + 0.7))) * (0.35 + 0.65 * sat(gn.y * 0.8 + 0.2));
        metal += bb(1.0) * 0.10 * men * (1.0 - 0.6 * crust);
#if Q_DETAIL >= 1
        // slag flecks drifting on the melt
        float cs = W * 0.55;
        vec2 fq = (pxT + vec2(gT * 0.9, gT * 0.5) * W * 0.10 * mix(0.3, 1.0, gMot)) / cs;
        vec2 cI = floor(fq);
        vec2 h2 = hash22(cI + id * 3.1);
        float fd = length(fq - cI - 0.25 - 0.5 * h2) * cs;
        float fr = W * (0.06 + 0.07 * h2.y);
        float fleck = (1.0 - smoothstep(fr * 0.55, fr, fd)) * step(0.83, h2.x) * smoothstep(0.30, 0.65, k) * (1.0 - melt);
        metal = mix(metal, vec3(0.03, 0.026, 0.022) + bb(T * 0.5) * 0.4, fleck);
#endif
        col = mix(col, metal, a);
    }
    if (any(isnan(col)) || any(isinf(col))) col = behind;
    return col;
}

// ---- main ------------------------------------------------------------------------------------------------------
void main() {
    vec2 fc = gl_FragCoord.xy;
    gMn = min(uRes.x, uRes.y);
    gPx = 2.0 / gMn;
    gExt = uRes / gMn;
    gW = uModeW / max(dot(uModeW, vec4(1.0)), 1e-3);
    float wC = gW.x, wA = gW.y, wT = gW.z, wS = gW.w;
    gT = uTime;
    gMot = sat(uMotion);
    gVeil = sat(uVeil);
    gEn = sat(uEnergy);
    gHC = (uHero.xy - 0.5 * uRes) / (0.5 * gMn);
    gHH = uHero.zw / (0.5 * gMn);
    if (uHero.z < 1.0) { gHC = vec2(0.0, 0.25); gHH = vec2(0.7, 0.25); }
    vec2 P = centered(fc);

    // ---- the forge's clocks
    gBreath = 0.5 - 0.5 * cos(TAU * gT / 4.8);                     // bellows
    float secP = exp(-fract(uClock.z) * 5.0);                      // each second
    float sec = uClock.z;
    gStrike = sec < 3.0 ? exp(-sec * 2.6) : 0.0;                   // the hammer at the top of the minute
    gApp = uAlarm.x < 0.0 ? 0.0 : 1.0 - smoothstep(0.0, 10.0, uAlarm.x);
    float ring = sat(uAlarm.y);
    gIgn = 1.0 - sq(1.0 - ring);
    gDone = (abs(uBurstKind - 6.0) < 0.5 && uBurst.w > 0.0) ? 1.0 : 0.0;
    gDoneT = min(uBurst.z, 100.0);
    float refill = gDone > 0.5 ? smoothstep(0.6, 2.6, gDoneT) : 1.0;
    float lev = uTimer.z < 0.5 ? 1.0 : sat(uTimer.x);
    lev = mix(lev, 1.0, step(2.5, uTimer.z) * refill);
    gFrac = lev;
    gUrg = sat(uTimer.w) * wT;
    gFlick = (hash11(floor(gT * 24.0)) - 0.5) * gMot;
    gLap = uStopwatch.w < 4.0 ? exp(-uStopwatch.w * 2.8) : 0.0;

    // touch & bursts
    gTouchP = centered(uTouch.xy);
    gTouchK = max(sat(uTouch.z), 0.7 * exp(-min(uTouch.w, 100.0) * 1.3)) * (1.0 - 0.5 * gVeil);
    vec2 bo = uBurst.xy;
    if (any(isnan(bo))) bo = uHero.xy;
    gBurstP = centered(bo);
    gBurstT = min(uBurst.z, 100.0);
    gBurstS = uBurst.w > 0.0 ? min(uBurst.w, 1.5) : 0.0;

    // ---- heat budget per mode
    float veilK = 1.0 - 0.5 * gVeil;
    gHeat = (dot(gW, vec4(0.62 + 0.32 * gBreath + 0.06 * secP, 0.06 + 0.60 * gApp, 0.85, 0.32)) + 1.5 * gIgn + 0.3 * gEn) * veilK;
    gFlameH = (dot(gW, vec4(0.13 + 0.10 * gBreath, 0.02 + 0.20 * gApp, 0.10, 0.05)) + 1.6 * gIgn + 0.1 * gEn) * veilK;
    float numA = mix(0.80, 0.95, gApp);
    float numT = mix(0.78, 0.96, gFrac) + 0.06 * gFlick * gUrg;
    gNumT = dot(gW, vec4(0.93 + 0.03 * gBreath + 0.03 * secP, numA, numT, 0.93))
          + 0.20 * gIgn + 0.12 * gStrike * wC + 0.12 * gLap * wS + 0.05 * gEn - 0.12 * gVeil;
    float heatT = uTimer.z < 0.5 ? 0.85 : sat(uTimer.x);
    heatT = mix(heatT, 1.08, step(2.5, uTimer.z) * refill);
    gMetT = (mix(0.56, 1.0, heatT) + 0.12 * gFlick * gUrg + 0.12 * gIgn + 0.04 * gEn) * (1.0 - 0.2 * gVeil);
    gWinCol = vec3(0.42, 0.60, 1.0) * (0.55 + 0.45 * uDay.y) * (1.0 + 0.9 * wA * (1.0 - gApp))
            * (1.0 - 0.6 * gIgn) * (1.0 - 0.45 * gVeil);

    // ---- placements (all hero-relative; objects rise / spin in with their mode weight)
    float Rx = clamp(gHH.x * 0.62, 0.30, 0.62);
    gCruH = Rx * 1.0;
    float rimY = gHC.y - gHH.y - 0.34 - Rx * 0.36;
    rimY = max(rimY, -gExt.y + gCruH * 0.6);
    gCru = vec3(gHC.x, rimY - (1.0 - wT) * 1.6, Rx);
    gCruA = smoothstep(0.0, 0.5, wT);
    gCruDl = mix(gCruH * 0.86, Rx * 0.36 * 0.25, 0.10 + 0.90 * gFrac);
    float bedT = gCru.y - gCruH * 0.78;
    gBedY = dot(gW, vec4(-gExt.y + 0.30, -gExt.y + 0.28, bedT, -gExt.y + 0.22)) + 0.25 * gIgn;

    float Rw = clamp(gHH.x + 0.10, 0.45, min(gExt.x, gExt.y) - 0.04) * (0.75 + 0.25 * wS);
    gWh = vec3(gHC, Rw);
    gWhA = smoothstep(0.0, 0.6, wS);
    gWhRun = sat(uStopwatch.y) * wS * (1.0 - 0.5 * gVeil);
    gWhSpin = -mod(uStopwatch.x * 14.0, TAU);
    gWhCA = 0.5 * PI - TAU * uStopwatch.z;
    gContact = gWh.xy + vec2(cos(gWhCA), sin(gWhCA)) * Rw;
    if (wS < 0.004) gContact = vec2(0.0, -10.0);

    // ---- camera shake on strikes (never with reduced motion)
    float kick = gStrike * wC + gLap * wS + gDone * exp(-gDoneT * 3.0) + gBurstS * exp(-gBurstT * 9.0) * 0.4;
    vec2 shake = vec2(sin(gT * 83.0), cos(gT * 71.0)) * 0.006 * kick * gMot;

    // ---- heat shimmer: the air above hot things bends the iron behind it (numerals only slightly)
    vec2 hbx = abs(P - gHC) - gHH;
    float hsd = length(max(hbx, 0.0)) + min(max(hbx.x, hbx.y), 0.0);
    float Hf = gHeat * 0.8 * exp(-max(P.y - gBedY, 0.0) * 1.6)
             + 0.45 * gNumT * exp(-max(hsd, 0.0) * 4.0) * sat((P.y - gHC.y) * 1.5 + 0.8)
             + gCruA * gMetT * exp(-length((P - vec2(gCru.x, gCru.y)) * vec2(1.0, 0.6)) * 2.5)
             + gTouchK * 1.5 * exp(-length(P - gTouchP) * 5.0) + 0.6 * gIgn + 0.2 * gEn;
    float amp = 0.0032 * min(Hf, 2.2) * mix(0.25, 1.0, gMot) * (1.0 - 0.7 * gVeil);
    vec2 sp = P * vec2(26.0, 13.0) - vec2(0.0, gT * 8.0 * mix(0.3, 1.0, gMot));
    vec2 sh = vec2(tnoise(sp), tnoise(sp + vec2(73.0, 151.0))) - 0.5;
#if QUALITY >= 2
    sh += 0.5 * (vec2(tnoise(sp * 2.1 + 31.0), tnoise(sp * 2.1 + vec2(11.0, 97.0))) - 0.5);
#endif
    vec2 shim = sh * amp * 2.0;
    vec2 Pe = P + shake + shim;
    vec2 Pb = Pe + vec2(uModePos * 0.22, 0.0);                     // the wall pans as the modes slide
    vec2 pxT = fc + shim * 0.30 / gPx;

    // ---- the room
    vec3 col = wall(Pe, Pb, hsd);
    col += shaft(Pe, (0.45 + 1.3 * wA * (1.0 - gApp)) * (1.0 - 0.7 * gIgn) * (1.0 - 0.5 * gVeil));
    col = hearth(col, Pe);
    if (gCruA > 0.002) col = crucible(col, Pe);
    if (gWhA > 0.002) col = wheel(col, Pe);
    if (gCruA > 0.002) col += crucibleFx(Pe);

    // hammer strike at the top of the minute (CLOCK) and any burst: a flash where it lands
    float fl = gStrike * wC;
    vec2 sPt = gHC - vec2(0.0, gHH.y + 0.03);
    if (fl > 0.01) {
        float dd = length(Pe - sPt);
        col += bb(1.0) * 0.12 * fl * exp(-dd * dd * 70.0) * mix(0.25, 1.0, gMot);
        float rr = dd - sec * 1.3;
        col += bb(0.55) * 0.35 * fl * exp(-rr * rr * 500.0);
    }
    if (gBurstS > 0.0 && gBurstT < 1.0) {
        float dd = length(Pe - gBurstP);
        col += bb(1.0) * 0.18 * gBurstS * exp(-gBurstT * 9.0) * exp(-dd * dd * 40.0) * gMot;
    }

    col = numerals(col, pxT);

    // in front: the workpiece and sheaf, strike sparks
    if (gWhA > 0.002) col = wheelFront(col, Pe);
    if (fl > 0.01 && sec < 1.2) col += sparkFan(Pe, sPt, 0.5 * PI, 1.25, 1.9, 3.0, 0.7, sec, 0.55, 5.0, 1.0) * wC;
    if (gBurstS > 0.0 && gBurstT < 1.0) col += sparkFan(Pe, gBurstP, 0.5 * PI, PI, 1.5, 2.8, 0.6, gBurstT, 0.35, 9.0, 1.0) * min(gBurstS, 1.0) * 0.8;

    // secondary text: warm off-white, stamped clean on a soft dark halo
    vec4 tsm = texture(uText, pxT / uRes);
    float d2 = (0.5 - tsm.g) * 2.0 * uTextSpread;
    float c2 = fillAA(d2);
    col *= 1.0 - 0.55 * exp(-max(d2, 0.0) / (2.0 + uTextSpread * 0.25)) * (1.0 - c2) * step(0.02, tsm.g);
    col = mix(col, vec3(0.98, 0.84, 0.66), c2);

    // veil: the forge cools and dims
    col *= mix(1.0, 0.45, gVeil);
    if (any(isnan(col)) || any(isinf(col))) col = vec3(0.0);
    col += (hash12(fc + fract(uTime * 7.31) * vec2(113.0, 71.0)) - 0.5) * (1.0 / 255.0);
    fragColor = vec4(max(col, vec3(0.0)), 1.0);
}
