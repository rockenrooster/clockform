// Night Glass (NEON_RAIN): a rain-streaked window over a neon city at night.
//
// Back to front:
//   city      sky + rain clouds (sunrise when an alarm rings, lightning on timer completion), parallax towers with
//             windows and roof beacons, the minute train, hexagonal/circular sign bokeh, traffic light trails,
//             and the wet sill at the bottom reflecting all of it plus the neon numerals.
//   sign      the numerals as neon tubes hung just behind the glass (white-hot core, coloured sheath, blockout bands
//             with glowing electrode ends, hanging wires), the timer's neon frame, the stopwatch's laser scans.
//   rain      on the outside of the glass: static beads, running drops with trails, drips pushed off by the finger.
//             Every drop is a lens showing a sharper, inverted view of everything behind it.
//   fog       condensation on the inside of the glass. PERSISTENT STATE in fragColor.a (1 = fogged)
//             (stored as 1 - 0.75 * wipe; a cleared target reads as fogged). The finger wipes it, it re-fogs over ~12 s,
//             read back next frame from uPrev.a. Without alpha the glass simply stays evenly fogged.
//
// Scene units: the shorter screen side spans 2 (centered()); gS converts to pixels.

#if QUALITY == 0
#define N_BOKEH 2
#define N_RUN 1
#define N_BEAD 1
#define N_TOWER 1
#define N_LANE 2
#define N_RIPPLE 0
#define N_GLOW 0
#define N_CLOUD 1
#define N_REFL 1
#elif QUALITY == 1
#define N_BOKEH 3
#define N_RUN 2
#define N_BEAD 1
#define N_TOWER 2
#define N_LANE 3
#define N_RIPPLE 1
#define N_GLOW 0
#define N_CLOUD 2
#define N_REFL 1
#elif QUALITY == 2
#define N_BOKEH 4
#define N_RUN 2
#define N_BEAD 2
#define N_TOWER 3
#define N_LANE 3
#define N_RIPPLE 1
#define N_GLOW 6
#define N_CLOUD 3
#define N_REFL 2
#else
#define N_BOKEH 6
#define N_RUN 3
#define N_BEAD 2
#define N_TOWER 3
#define N_LANE 4
#define N_RIPPLE 2
#define N_GLOW 8
#define N_CLOUD 3
#define N_REFL 3
#endif

// ---- frame state (set once in main) ----------------------------------------------------------------------------
float gS;          // pixels per scene unit
vec2  gExt;        // half screen size, scene units
float gStreet;     // street / horizon line (scene y)
float gLedge;      // top edge of the wet sill (scene y)
float gPan;        // camera pan, follows the mode drag
float gT;          // animation time
float gMot;        // motion allowance (uMotion, calmed by the veil)
float gRing;       // alarm sunrise 0..1
float gDawn;       // warmth at the horizon
float gOff;        // fraction of signs switched off
float gLit;        // fraction of lit windows (hour of the night)
float gHue;        // hour-driven sign palette drift
float gSurge;      // timer completion: every sign surges
float gFlash;      // lightning (0 when motion is reduced)
float gShake;      // drops shaken off the glass
float gShakeWarp;  // running drops jump down on the shake
float gRain;       // rain amount on the glass
float gUrg;        // timer urgency, weighted by the timer mode
float gSignI;      // overall neon level
float gWipe;       // wiped condensation 0..1 at this pixel
vec3  gNeon;       // numeral tube colour
vec3  gHaze;       // light-polluted horizon colour

// ---- glass state (set by glassDrops) ---------------------------------------------------------------------------
vec2  dOff;        // refraction offset of the view behind (scene units)
vec2  dN;          // drop surface normal xy (unit disc)
float dM;          // drop coverage
float dR;          // radius of the top drop (pixels)
float dTrail;      // cleared track behind running drops

// smoothstep that also accepts reversed edges (a > b), which GLSL leaves undefined
float ss(float a, float b, float x) { float t = sat((x - a) / (b - a)); return t * t * (3.0 - 2.0 * t); }
float sdBox2(vec2 p, vec2 b) { vec2 d = abs(p) - b; return length(max(d, 0.0)) + min(max(d.x, d.y), 0.0); }
float sdRBox(vec2 p, vec2 b, float r) { return sdBox2(p, b - r) - r; }
float sdHex(vec2 p, float r) {
    const vec3 k = vec3(-0.866025404, 0.5, 0.577350269);
    p = abs(p);
    p -= 2.0 * min(dot(k.xy, p), 0.0) * k.xy;
    p -= vec2(clamp(p.x, -k.z * r, k.z * r), r);
    return length(p) * sign(p.y);
}
vec2 toPx(vec2 q) { return q * gS + 0.5 * uRes; }
/** Persistent wipe stored in the scene alpha: 1 fogged .. 0.25 wiped; < 0.125 (a freshly cleared target) = fogged. */
float wipeAt(vec2 uv) { float a = texture(uPrev, uv).a; return a < 0.125 ? 0.0 : sat((1.0 - a) / 0.75); }

/** Sign colours, biased to magenta, cyan, amber, violet, red. */
vec3 neonPal(float h) {
    h = fract(h);
    vec3 c = mix(vec3(1.0, 0.07, 0.40), vec3(0.07, 0.68, 1.0), ss(0.22, 0.27, h));
    c = mix(c, vec3(1.0, 0.42, 0.07), ss(0.47, 0.52, h));
    c = mix(c, vec3(0.52, 0.16, 1.0), ss(0.68, 0.73, h));
    c = mix(c, vec3(1.0, 0.10, 0.10), ss(0.84, 0.88, h));
    c = mix(c, vec3(1.0, 0.07, 0.40), ss(0.96, 1.0, h));
    return c;
}

/** Halo outside an SDF edge that reaches exactly 0 where the text SDF saturates (no flat floor). */
float haloT(float d, float k) {
    float od = max(d, 0.0);
    return exp(-od / (k * uTextSpread)) * ss(uTextSpread * 0.98, uTextSpread * 0.5, od);
}

vec2 sunPos() {
    float hx = (uHero.x - 0.5 * uRes.x) / gS;
    return vec2(clamp(hx + 0.45, -0.8 * gExt.x, 0.8 * gExt.x) - gPan * 0.04, gStreet - 0.25 + gRing * 0.8);
}

// ================================================================================================================
// City
// ================================================================================================================

vec3 sky(vec2 q, float blur) {
    float h = sat((q.y - gStreet) / max(gExt.y - gStreet, 0.2));
    vec3 zen = mix(vec3(0.006, 0.006, 0.020), vec3(0.10, 0.11, 0.14), uDay.y * 0.5);
    vec3 col = mix(gHaze, zen, pow(h, 0.45));
    // low rain clouds, lit from below by the city
    float c = 0.0, a = 0.5;
    vec2 p = vec2(q.x * 1.1 + gPan * 0.15 + gT * 0.012, q.y * 2.4) * 3.0;
    for (int i = 0; i < N_CLOUD; i++) { c += a * tnoise(p); p = p * 2.07 + vec2(5.3, 1.7); a *= 0.5; }
    c /= 1.0 - 2.0 * a;
    float cl = ss(0.42, 0.68, c) * ss(0.05, 0.35, h);
    col = mix(col, gHaze * 0.9 + zen, cl * 0.55);
    // pre-dawn warmth, then the sunrise
    vec3 dawnLo = mix(vec3(0.30, 0.10, 0.10), vec3(1.9, 0.80, 0.30), gRing);
    col += dawnLo * gDawn * exp(-h * 4.0) * (1.0 + cl);
    vec3 ringSky = mix(vec3(1.5, 0.62, 0.24), vec3(0.20, 0.13, 0.26), pow(h, 0.5)) * (1.0 + 0.3 * cl);
    col = mix(col, ringSky, gRing * 0.85);
    float sd = length(q - sunPos());
    col += vec3(1.0, 0.55, 0.22) * gRing * (5.0 * ss(0.075 + 0.02 * blur, 0.06, sd) + 0.6 * exp(-sd * 3.5));
    // lightning: sky fill and a bolt
    if (gFlash > 0.001) {
        col += vec3(0.50, 0.55, 0.95) * gFlash * (0.5 + 1.2 * h);
        float bx = -0.45 * gExt.x - gPan * 0.1 + (tnoise(vec2(q.y * 5.0, 3.0)) - 0.5) * 0.45
                 + (tnoise(vec2(q.y * 31.0, 9.0)) - 0.5) * 0.08;
        float bd = abs(q.x - bx) * gS;
        float bolt = (3.0 * exp(-bd / (1.5 + 4.0 * blur)) + 0.5 * exp(-bd / (0.06 * gS))) * ss(0.15, 0.45, h);
        col += vec3(0.75, 0.8, 1.0) * bolt * gFlash;
    }
    return col;
}

vec3 towers(vec2 q, vec3 col, float blur) {
    float span = max(gExt.y - gStreet, 0.4);
    for (int i = 0; i < N_TOWER; i++) {
        float li = float(i + 3 - N_TOWER);            // 0 far .. 2 near
        float k = li * 0.5;
        float x = q.x + gPan * mix(0.25, 1.0, k) + li * 1.37;
        float cw = mix(0.24, 0.46, k);
        float cx = floor(x / cw);
        float fx = fract(x / cw);
        float hb = hash11(cx * 7.13 + li * 31.7);
        float hb2 = hash11(cx * 3.91 + li * 11.3 + 5.0);
        float hb3 = hash11(cx * 5.37 + li * 3.9 + 2.0);
        // fewer, lower towers of varied width, with open sky between them
        float exists = step(mix(0.15, 0.40, k), hb3);
        float roof = gStreet + span * mix(mix(0.30, 0.12, k), mix(0.70, 0.42, k), hb * hb);
        float bw = blur * mix(0.012, 0.030, k) + 1.0 / gS;
        float bwx = bw / cw;
        float lE = 0.04 + 0.22 * hb2, rE = 0.96 - 0.22 * hb3;
        float crown = step(0.62, hb2);
        float mid = 0.5 * (lE + rE);
        float roofY = roof + crown * span * 0.05 * ss(0.12 + bwx, 0.12 - bwx, abs(fx - mid));
        float inside = ss(roofY + bw, roofY - bw, q.y) * ss(lE, lE + bwx + 0.01, fx) * ss(rE, rE - bwx - 0.01, fx) * exists;
        vec3 body = mix(gHaze * 0.40, vec3(0.002, 0.002, 0.005), mix(0.40, 0.97, k));
        body += vec3(0.10, 0.10, 0.16) * gFlash * (1.0 - 0.5 * k);
        // windows: sparse, out of focus; only some towers are lit at all
        vec2 wp = vec2(x / (cw / 5.0), (q.y - gStreet) / mix(0.045, 0.07, k));
        vec2 wid = floor(wp);
        vec2 wf = fract(wp) - 0.5;
        float wh = hash12(wid + li * 17.0);
        float litP = gLit * step(0.35, hb2) * mix(0.5, 1.0, hb);
        float lit = step(wh, litP) * step(gOff * 1.05, hash12(wid * 1.3 + 7.0));
        float ws = 0.30 + blur * 0.60;
        float wb = length(wf / vec2(0.30, 0.34));
        float win = ss(1.0 + ws, max(1.0 - ws, 0.0), wb);
        float defocus = sat(blur * 0.8 - 0.15);       // behind the pane: windows melt into a soft facade glow
        float wl = mix(win * lit, litP * 0.30, defocus);
        vec3 wc = mix(vec3(1.0, 0.58, 0.26), vec3(0.50, 0.70, 1.0), step(0.7, hash12(wid + 3.3)))
                * mix(0.05, 0.18, 0.5 * k + 0.5 * wh) * (1.0 + gSurge);
        vec3 bc = body + wc * wl;
        bc = mix(bc, gHaze * 0.45, (1.0 - k) * 0.55);  // atmospheric depth
        col = mix(col, bc, inside);
        // red aviation beacons on the tall ones (steady when motion is reduced)
        float bd = length(vec2(x - (cx + mid) * cw, q.y - roofY - 0.012)) * gS;
        float blink = mix(1.0, step(0.0, sin(gT * 2.6 + hb * 40.0)), gMot);
        col += vec3(1.6, 0.06, 0.04) * step(0.72, hb) * exists * blink * (1.0 - gOff) * exp(-bd / (1.5 + blur * 6.0));
    }
    return col;
}

/** The elevated train that crosses once a minute (CLOCK). rgb emission, a coverage. */
vec4 train(vec2 q, float blur) {
    float s = fract(uClock.y);                         // fraction of the current minute
    float head = -gExt.x - 0.3 + sat(s / 0.24) * (2.0 * gExt.x + 3.0);
    float len = 2.2;
    float ty = gStreet + 0.16 * max(gExt.y - gStreet, 0.4);
    float u = head - (q.x + gPan * 0.8);               // 0 at the head .. len at the tail
    float bw = blur * 0.008 + 1.0 / gS;
    float inX = ss(-bw, bw, u) * ss(len + bw, len - bw, u);
    float dy = q.y - ty;
    float body = ss(0.026 + bw, 0.026 - bw, abs(dy)) * inX;
    float car = fract(u / 0.44);
    float wx = fract(u / 0.055);
    float wsx = 0.05 + bw / 0.055;
    float win = ss(0.25 + wsx, 0.25 - wsx, abs(wx - 0.5)) * ss(0.011 + bw, 0.011 - bw, abs(dy - 0.003))
              * ss(0.0, 0.06, car) * ss(1.0, 0.94, car);
    vec3 em = vec3(0.70, 0.92, 1.0) * 0.9 * win * inX;
    float hd = length(vec2(u, dy * 2.0));
    em += vec3(1.0, 0.95, 0.8) * (2.5 * exp(-hd * gS / (2.0 + blur * 8.0)) + 0.25 * exp(-hd * 10.0));
    float rail = ss(0.004 + bw, 0.0, abs(dy + 0.034));
    em += vec3(0.6, 0.8, 1.0) * rail * 0.35 * exp(-abs(u - 0.5 * len) * 1.2);
    return vec4(em, body) * uModeW.x;
}

vec3 bokeh(vec2 q, float blur) {
    vec3 acc = vec3(0.0);
    float top = max(gExt.y - gStreet, 0.4) * 0.9;
    for (int i = 0; i < N_BOKEH; i++) {
        float fi = float(i);
        float k = fi / max(float(N_BOKEH - 1), 1.0);   // 0 near and large .. 1 far and small
        float cs = mix(0.46, 0.13, k);
        vec2 p = vec2(q.x + gPan * mix(1.0, 0.35, k) + fi * 3.71, q.y - gStreet + fi * 1.31) / cs;
        p.x += hash11(floor(p.y) * 3.1 + fi * 7.0) * 0.7;  // stagger the rows
        vec2 id = floor(p);
        vec2 f = fract(p) - 0.5;
        vec2 h1 = hash22(id + fi * 17.17);
        vec2 h2 = hash22(id * 1.71 + fi * 5.31 + 11.0);
        float yq = (id.y + 0.5) * cs - fi * 1.31;      // cell centre above the street
        float band = ss(-0.25, 0.05, yq) * (1.0 - 0.8 * ss(0.2, top, yq));
        float on = step(h2.x, 0.42 * band);
        // at sunrise the signs go dark one by one; the next to go stutters
        float key = hash12(id + fi * 3.3 + 0.5);
        float kd = key + 0.05 - gOff * 1.15;
        on *= step(0.0, kd);
        float stut = hash11(floor(uTime * 18.0) + key * 91.0);
        on *= mix(1.0, step(0.5, stut), gMot * ss(0.04, 0.0, kd));
        on *= 1.0 - gUrg * gMot * 0.6 * step(0.75, hash11(floor(uTime * 20.0) + key * 31.0));
        float r = mix(0.12, 0.32, h2.y) * mix(0.8, 1.15, sat(blur * 0.6));
        vec2 c = (h1 - 0.5) * (1.0 - 2.0 * 0.37);
        vec2 d = f - c;
        float aa = 1.0 / (gS * cs);
        float sd = mix(length(d) - r, sdHex(d * rot(fi * 0.35), r * 0.94), 0.7);
        float soft = aa + r * 0.10 * blur;
        float disc = ss(soft, -soft, sd);
        float rim = ss(-r * 0.30, 0.0, sd);
        float tex = 0.92 + 0.16 * tnoise(d * 90.0 / max(r, 0.05) + id * 13.0);
        float body = disc * (0.70 + 0.55 * rim * rim) * tex;
        vec3 nc = neonPal(hash12(id + fi * 9.1) + gHue);
        nc = mix(nc, vec3(1.0, 0.72, 0.42), step(0.82, h1.y * 1.4 - h2.x * 0.3)); // a few sodium lamps
        float lum = mix(0.16, 1.1, pow(hash12(id * 2.3 + fi), 3.0)) * mix(1.0, 0.6, k) / (0.5 + 0.5 * blur);
        float chase = 0.35 + 0.65 * step(0.5, fract(gT * 0.4 + h2.x * 5.0));
        lum *= mix(1.0, chase, step(0.8, h1.y) * gMot);
        acc += nc * lum * body * on;
    }
    return acc * (1.0 + gSurge * 2.5) * (1.0 + 0.35 * uEnergy);
}

vec3 traffic(vec2 q, float blur) {
    vec3 acc = vec3(0.0);
    for (int l = 0; l < N_LANE; l++) {
        float fl = float(l);
        float ly = gStreet - 0.015 - fl * 0.032;
        float dir = mod(fl, 2.0) * 2.0 - 1.0;
        float th = (0.006 + fl * 0.003) * (1.0 + blur * 1.6);
        float dy = (q.y - ly) / th;
        float vert = exp(-dy * dy);
        float s = (q.x + gPan * (0.9 + fl * 0.15)) * mix(1.4, 0.9, fl / 3.0) + dir * gT * (0.35 + fl * 0.12);
        float id = floor(s);
        float f = fract(s);
        float hh = hash11(id * 13.1 + fl * 71.0);
        float len = mix(0.25, 0.85, hh);
        float seg = ss(0.0, 0.15, f) * ss(len, len - 0.3, f) * (0.5 + 0.5 * ss(0.0, len, dir > 0.0 ? f : len - f));
        vec3 lc = dir > 0.0 ? vec3(0.75, 0.04, 0.02) : vec3(0.65, 0.50, 0.34);
        acc += lc * seg * vert * step(0.25, hash11(id * 5.7 + fl * 13.0));
    }
    acc += (gHaze * 0.6 + vec3(0.25, 0.10, 0.05)) * 0.25 * exp(-abs(q.y - gStreet + 0.05) * 14.0);
    return acc * (1.0 - 0.6 * gOff);
}

vec3 city(vec2 q, float blur) {
    vec3 col = sky(q, blur);
    col = towers(q, col, blur);
    if (uModeW.x > 0.002) {
        vec4 tr = train(q, blur);
        col = mix(col, vec3(0.006, 0.006, 0.010), tr.a) + tr.rgb;
    }
    col += bokeh(q, blur);
    col += traffic(q, blur);
    return col * (1.0 - 0.22 * uModeW.z);              // the timer's frame owns the stage
}

/** Raindrop rings on the sill (gradient of the ripple height), foreshortened. */
vec2 ripple(vec2 q, float dl) {
    vec2 g = vec2(0.0);
#if N_RIPPLE > 0
    vec2 p = vec2(q.x * 9.0, dl * 26.0);
    for (int i = 0; i < N_RIPPLE; i++) {
        vec2 id = floor(p);
        vec2 f = fract(p) - 0.5;
        vec3 h = hash33(vec3(id, float(i) * 7.0 + 1.0));
        float age = fract(gT * (0.6 + 0.5 * h.z) + h.x * 9.0);
        vec2 dv = f - (h.xy - 0.5) * 0.4;
        float r = length(dv);
        float x = (r - age * 0.42) * 9.0;
        float wave = sin(x * 5.0) * exp(-x * x);
        float env = (1.0 - age) * (1.0 - age) * step(h.z, 0.55 * gRain + 0.1);
        g += dv / max(r, 1e-3) * wave * env;
        p = p * 1.63 + vec2(3.1, 1.7);
    }
#endif
    return g;
}

/** Everything behind the glass except the sign: the city, or the wet sill reflecting it. */
vec3 scene(vec2 q, float blur) {
    float dl = gLedge - q.y;                           // depth into the sill
    vec2 rp = vec2(0.0);
    vec2 qc = q;
    float b = blur;
    if (dl > 0.0) {
        rp = ripple(q, dl);
        qc = vec2(q.x + rp.x * 0.025, gLedge + dl * 0.55 + rp.y * 0.03);
        b = blur + 0.6 + dl * 3.0;
    }
    vec3 col = city(qc, b);
    if (dl > 0.0) {
        float fres = 0.12 + 0.30 * exp(-dl * 5.0);
        float st = tnoise(vec2(q.x * 60.0, dl * 140.0));
        float wet = 0.75 + 0.25 * tnoise(vec2(q.x * 4.0, dl * 2.0) + 30.0);
        col = vec3(0.010, 0.010, 0.014) * (0.7 + 0.6 * st) + col * fres * wet;
        // the neon numerals, reflected and stretched
        vec2 pp = toPx(q);
        float ledgePx = gLedge * gS + 0.5 * uRes.y;
        float srcY = uHero.y - uHero.w + (ledgePx - pp.y) * 0.85;
        float refl = 0.0;
        for (int i = 0; i < N_REFL; i++) {
            float o = (float(i) - 0.5 * float(N_REFL - 1)) * (3.0 + dl * gS * 0.04);
            float d = textDist(vec2(pp.x + rp.x * 0.025 * gS, srcY + o + rp.y * 0.03 * gS));
            refl += fillAA(d) * 1.4 + 0.5 * haloT(d, 0.6);
        }
        // kept faint: the mode bar sits over the sill
        col += gNeon * gSignI * (refl / float(N_REFL)) * fres * 0.22 * exp(-dl * 3.0);
        // the sill's lip catches the neon and the city
        col += (gNeon * 0.08 * gSignI + gHaze * 0.25) * exp(-dl * gS / (0.02 * gS + 2.0));
    }
    return col;
}

// ================================================================================================================
// The neon sign behind the glass
// ================================================================================================================

/** A laser beam across the frame at pixel distance d: hot near-white core, coloured glow, wide haze scatter. */
vec3 laserBeam(float d, float widen, float haze, vec3 c) {
    float cw = max(0.9, 0.0018 * gS) * widen;
    float core = exp(-d * d / (2.0 * cw * cw)) / widen;
    float glow = exp(-abs(d) / (0.008 * gS * widen));
    float wide = exp(-abs(d) / (0.05 * gS));
    return mix(c, vec3(1.0), 0.6) * core * 2.2 + c * (0.45 * glow + 0.10 * wide * haze);
}

float neonFlicker(float gid, float ph) {
    float n = hash12(vec2(floor(uTime * 26.0), gid * 97.0 + 1.0));
    float change = mix(1.0, 0.12 + 0.88 * step(0.42, n), ss(0.0, 0.25, ph));   // re-striking on a digit change
    float drift = tnoise(vec2(uTime * 1.3, gid * 61.0 + 9.0));
    float idle = 1.0 - 0.55 * ss(0.80, 0.88, drift) * step(0.35, n);          // an old tube's occasional buzz
    float urg = 1.0 - gUrg * 0.8 * step(0.86 - gUrg * 0.3, n);
    return mix(1.0, change * idle * urg, gMot);
}

/** rgb emission, a opacity over the city. px/q are the refracted position. */
vec4 neonSign(vec2 px, vec2 q) {
    vec3 e = vec3(0.0);
    float a = 0.0;

    // hanging wires and clips
    float wd = min(abs(px.x - (uHero.x - uHero.z * 0.72)), abs(px.x - (uHero.x + uHero.z * 0.72)));
    float top = uHero.y + uHero.w * 1.05;
    float wire = ss(1.3, 0.3, wd) * step(top, px.y);
    e += (vec3(0.015) + gNeon * gSignI * 0.18 * exp(-(px.y - top) / (0.25 * gS))) * wire;
    a = max(a, wire * 0.9);
    float clip = ss(1.0, 0.0, sdBox2(vec2(wd, px.y - top), vec2(0.012, 0.006) * gS));
    e += (vec3(0.03) + gNeon * gSignI * 0.25) * clip;
    a = max(a, clip);

    // numerals: tubes
    vec4 ts = textSample(px);
    float d = (0.5 - ts.r) * 2.0 * uTextSpread;
    float hw = clamp(0.065 * uHero.w, 1.5, uTextSpread * 0.9);
    float cov = fillAA(d);
    float depth = sat(-d / hw);
    float lit = gSignI * neonFlicker(ts.a, ts.b);
    vec3 core = mix(gNeon, vec3(0.62, 0.55, 1.0), sat(ts.b * 2.0));           // freshly struck gas looks pale
    vec3 tube = core * (1.1 + 2.0 * depth) + vec3(1.0, 0.93, 0.96) * pow(depth, 2.2) * 2.8;
    tube += vec3(0.3) * ss(0.0, 0.1, depth) * ss(0.35, 0.15, depth);          // glass sheath
    // blockout band (painted tube where it passes through the backing) with glowing electrode ends
    float hasBand = step(0.55, hash11(ts.a * 91.0 + 2.0));
    float by = uHero.y + (hash11(ts.a * 173.0 + 0.3) - 0.5) * 1.1 * uHero.w;
    float bh = 0.045 * uHero.w;
    float bdy = abs(px.y - by);
    float band = ss(bh + 1.0, bh - 1.0, bdy) * hasBand;
    vec3 tubeE = tube * lit * (1.0 - band * 0.96) + vec3(0.03, 0.03, 0.035) * band;
    tubeE += vec3(0.8, 0.85, 1.0) * 2.0 * hasBand * (1.0 - band) * exp(-max(bdy - bh, 0.0) / 2.0) * lit;
    e += tubeE * cov;
    a = max(a, cov);
    e += core * lit * (0.55 * haloT(d, 0.3) + 0.25 * haloT(d, 1.0)) * (1.0 - cov);
    // faint second reflection of the tubes in the double glazing
    float dg = textDist(px + vec2(-0.010, 0.016) * gS);
    e += gNeon * gSignI * 0.10 * fillAA(dg + 1.0) * (1.0 - cov);

    // secondary text: cold-cathode white
    float d2 = (0.5 - ts.g) * 2.0 * uTextSpread;
    float c2 = fillAA(d2);
    e += mix(vec3(0.70, 0.80, 1.0), gNeon, 0.35) * (1.1 * c2 + 0.35 * haloT(d2, 0.35) * (1.0 - c2)) * (0.6 + 0.4 * gSignI);
    a = max(a, c2 * 0.8);

    // TIMER: a neon frame around the numerals that drains clockwise
    float wT = uModeW.z;
    if (wT > 0.002) {
        vec2 hp = px - uHero.xy;
        vec2 he = uHero.zw + vec2(0.22 * uHero.w + 0.035 * gS);
        float rad = min(he.x, he.y) * 0.45;
        float tr = max(1.6, 0.0085 * gS);
        float td = abs(sdRBox(hp, he, rad)) - tr;
        float tc = fillAA(td);
        float tdep = sat(-td / tr);
        float u = fract(atan(hp.x / he.x, hp.y / he.y + 1e-6) / TAU + 1.0);   // 0 at the top, clockwise
        float perim = 4.0 * (he.x + he.y) - (8.0 - TAU) * rad;
        float ringing = step(2.5, uTimer.z);
        float idle = step(uTimer.z, 0.5);
        float paused = step(1.5, uTimer.z) * (1.0 - ringing);
        float fr = max(uTimer.x, ringing);
        float litT = sat((fr - u) * perim / 2.0 + 0.5);
        float n = hash11(floor(uTime * 30.0) + 7.0);
        float buzz = 1.0 - gMot * uTimer.w * (0.25 * n + 0.5 * step(0.82 - 0.3 * uTimer.w, n));
        float breathe = mix(1.0, 0.6 + 0.4 * sin(uTime * 2.4), paused * (0.4 + 0.6 * gMot));
        float pulse = mix(1.0, 0.75 + 0.5 * sin(uTime * 9.0), ringing * gMot);
        float lvl = mix(1.0, 0.45, idle) * breathe * pulse * buzz * gSignI;
        vec3 rc = mix(vec3(0.06, 0.72, 1.0), vec3(1.0, 0.07, 0.05), uTimer.w);
        vec3 lt = (rc * (1.0 + 1.8 * tdep) + vec3(1.0, 0.95, 1.0) * pow(tdep, 2.2) * 2.2) * lvl;
        vec3 dk = vec3(0.018, 0.02, 0.026) + rc * 0.05 + vec3(0.04) * ss(0.5, 0.75, tdep) * ss(1.0, 0.8, tdep);
        vec3 ringE = mix(dk, lt, litT);
        float hd = abs(u - fr) * perim;
        ringE += vec3(1.0, 0.9, 0.8) * 3.0 * exp(-hd / (0.012 * gS)) * step(0.001, fr) * (1.0 - ringing) * (1.0 - idle);
        e += ringE * tc * wT;
        e += rc * lvl * litT * 0.5 * exp(-max(td, 0.0) / (0.012 * gS)) * (1.0 - tc) * wT;
        a = max(a, tc * wT);
    }

    // STOPWATCH: thin laser beams (hot core, soft glow, scattering in the rain): one sweeps down every second,
    // one crosses once a minute; a lap leaves a fading afterimage
    float wS = uModeW.w;
    if (wS > 0.002) {
        float lv = mix(0.25, 1.0, uStopwatch.y) * wS;
        float topY = gExt.y * 0.95, botY = gLedge + 0.03;
        vec3 lc = vec3(0.15, 1.0, 0.35);
        // rain streaks crossing the beam light up: vertical streak texture drifting down
        float hs = tnoise(vec2(q.x * 90.0, q.y * 3.0 + uTime * 5.0 * gMot));
        float haze = 0.35 + 1.4 * hs * hs * hs;
        float z = uStopwatch.z;
        float env = ss(0.0, 0.08, z) * ss(1.0, 0.88, z);   // fades in at the top, out at the bottom: no pop
        float dyp = (q.y - mix(topY, botY, z)) * gS;
        e += laserBeam(dyp, 1.0, haze, lc) * lv * env;
        e += vec3(0.7, 1.0, 0.8) * cov * exp(-abs(dyp) / (0.02 * gS)) * 1.2 * lv * env;   // the scan excites the tubes
        float fm = fract(uStopwatch.x / 60.0);
        float dxp = (q.x - mix(-gExt.x, gExt.x, fm)) * gS;
        e += laserBeam(dxp, 1.0, haze, lc) * lv * 0.45 * ss(0.0, 0.03, fm) * ss(1.0, 0.97, fm);
        float lw = uStopwatch.w;
        if (lw < 15.0) {
            float dL = (q.y - mix(topY, botY, fract(uStopwatch.x - lw))) * gS;
            e += laserBeam(dL, 1.0 + lw * 1.5, haze, vec3(1.0, 0.25, 0.75)) * exp(-lw * 0.45) * 0.8 * wS;
        }
    }
    return vec4(e, a);
}

/** Wide glow of the numerals for light scattered in the condensation. */
float heroGlow(vec2 px) {
    float bd = max(sdBox2(px - uHero.xy, uHero.zw * vec2(0.92, 0.8)), 0.0) / gS;
    float g = exp(-bd * 4.0) * 0.6;
#if N_GLOW > 0
    float acc = 0.0;
    for (int i = 0; i < N_GLOW; i++) {
        float an = float(i) * (TAU / float(N_GLOW)) + 0.3;
        vec2 o = vec2(cos(an), sin(an)) * gS * (0.035 + 0.03 * float(i % 2));
        acc += ss(0.35, 0.6, texture(uText, (px + o) / uRes).r);
    }
    g = mix(g, acc / float(N_GLOW) * 1.3 + g * 0.3, 0.75);
#endif
    return g;
}

// ================================================================================================================
// Rain on the glass
// ================================================================================================================

void dropOver(vec2 dq, float r, float m, float mag) {
    vec2 n = dq / max(r, 1e-4);
    float lens = 1.0 + mag * (1.0 + 0.5 * dot(n, n));  // inverted, wide-angle view through the drop
    dOff = mix(dOff, -dq * lens, m);
    dN = mix(dN, n, m);
    dR = mix(dR, r * gS, m);
    dM = max(dM, m);
}

/** Static beads that grow and drain away; the finger wipes them. */
void beads(vec2 q, float cells, float dens, float seed) {
    vec2 p = q * cells + seed * vec2(7.31, 3.17);
    vec2 id = floor(p);
    vec2 f = fract(p) - 0.5;
    vec3 h = hash33(vec3(id, seed));
    float life = fract(gT * mix(0.02, 0.06, h.z) + h.x * 7.0);
    float pres = hash12(id + seed * 3.1);
    float r = mix(0.10, 0.33, h.y * h.y) * sqrt(ss(0.0, 0.6, life)) * ss(1.0, 0.94, life) * ss(pres - 0.06, pres, dens);
    vec2 d = f - (hash22(id + seed * 5.7) - 0.5) * (1.0 - 2.0 * 0.34);
    d.y *= d.y < 0.0 ? 0.88 : 1.12;                    // sagging: fuller at the bottom
    float aa = cells / gS;
    float m = ss(r, r - 1.5 * aa, length(d)) * sat(r / aa - 0.6) * (1.0 - 0.9 * gWipe);
    dropOver(d / cells, max(r, 1e-3) / cells, m, 1.3);
}

/** Running drops: stick-slip fall along a meandering path, a cleared trail and beads left behind. */
void runners(vec2 q, float cols, float dens, float seed, float tw) {
    const float AS = 3.2;                              // cell height / width
    vec2 p = q * vec2(cols, cols / AS);
    float colId = floor(p.x);
    p.y += hash11(colId * 3.71 + seed * 11.3) * 7.0;
    vec2 id = floor(p);
    vec2 st = fract(p);
    vec4 h = vec4(hash22(id + seed * 13.1), hash22(id * 1.31 + seed * 7.7 + 4.0));
    float ti = fract(tw * mix(0.10, 0.22, h.z) + h.x * 5.0);
    float prog = ti - sin(ti * TAU * 2.0) / (TAU * 2.0) * 0.85;
    float y = 0.90 - 0.80 * prog;
    float x0 = 0.5 + (h.x - 0.5) * 0.36;
    float xAt = x0 + 0.06 * sin(st.y * 13.0 + h.y * TAU);
    float xD = x0 + 0.06 * sin(y * 13.0 + h.y * TAU);
    float fade = ss(0.0, 0.05, ti) * ss(1.0, 0.90, ti) * ss(h.w - 0.05, h.w, dens);
    float aa = cols / gS * 1.5;
    vec2 d = vec2(st.x - xD, (st.y - y) * AS);
    d.y *= d.y > 0.0 ? 0.70 : 1.12;                    // teardrop, tail up
    float R = mix(0.15, 0.25, h.y);
    float m = ss(R, R - aa, length(d)) * fade;
    float above = (st.y - y) * AS;
    float tw2 = R * 0.6;
    float trail = ss(tw2, tw2 * 0.3, abs(st.x - xAt)) * ss(-0.05, 0.1, above) * exp(-max(above, 0.0) * 0.45) * fade;
    float k = st.y * AS / 0.24;
    vec2 hk = hash22(vec2(floor(k) + id.y * 17.0, colId * 1.7 + seed * 31.0));
    float rd = mix(0.035, 0.085, hk.x) * step(hk.y, 0.75) * ss(0.12, 0.3, above) * exp(-max(above, 0.0) * 0.35);
    vec2 db = vec2(st.x - xAt - (hk.y - 0.5) * 0.10, (fract(k) - 0.5) * 0.24);
    float mb = ss(rd, rd - aa, length(db)) * sat(rd / aa - 0.3) * fade;
    dropOver(db / cols, max(rd, 1e-3) / cols, mb, 1.2);
    dropOver(d / cols, R / cols, m, 2.4);
    dTrail = max(dTrail, trail);
}

/** Water pushed by the finger runs off in a few drips. */
void drips(vec2 q) {
    float w = uTouch.w;
    if (w > 9.0) return;
    vec2 tq = (uTouch.xy - 0.5 * uRes) / gS;
    for (int i = 0; i < 3; i++) {
        float fi = float(i);
        vec2 h = hash22(vec2(fi * 7.3, 1.9));
        vec2 c0 = tq + vec2((h.x - 0.5) * 0.14, -0.05 - 0.03 * h.y);
        float fall = (0.03 + 0.05 * h.y) * w + (0.02 + 0.03 * h.x) * w * w;
        vec2 c = c0 - vec2(0.006 * sin(w * 2.0 + fi), fall);
        float R = mix(0.014, 0.022, h.y) * (1.0 - 0.4 * sat(w / 9.0));
        float fade = ss(9.0, 6.0, w) * ss(0.0, 0.25, w);
        vec2 dq = q - c;
        dq.y *= dq.y > 0.0 ? 0.70 : 1.12;
        float m = ss(R, R - 1.5 / gS, length(dq)) * fade;
        float tr = ss(R * 0.6, R * 0.2, abs(q.x - c.x)) * ss(c.y - 0.005, c.y + 0.01, q.y) * ss(c0.y + 0.02, c0.y, q.y) * fade;
        dropOver(dq, R, m, 2.4);
        dTrail = max(dTrail, tr);
    }
}

void glassDrops(vec2 q) {
    dOff = vec2(0.0); dN = vec2(0.0); dM = 0.0; dR = 0.0; dTrail = 0.0;
    float tw = gT + gShakeWarp;
    float beadD = gRain * (1.0 - gShake);
    beads(q, 15.0, beadD * 0.35, 2.0);
#if N_BEAD > 1
    beads(q, 34.0, beadD * 0.55, 1.0);
#endif
#if N_RUN > 2
    runners(q, 11.0, gRain * 0.45 * (1.0 - gShake), 5.0, tw);
#endif
#if N_RUN > 1
    runners(q, 7.0, gRain * 0.5 * (1.0 - 0.7 * gShake), 4.0, tw);
#endif
    runners(q, 4.2, gRain * 0.55, 3.0, tw);
    drips(q);
}

// ================================================================================================================

void main() {
    vec2 px = gl_FragCoord.xy;
    gS = 0.5 * min(uRes.x, uRes.y);
    gExt = 0.5 * uRes / gS;
    gT = uTime;
    gMot = uMotion * (1.0 - 0.7 * uVeil);

    // time of night: busy evening, thinning towards 4 am; the haze drifts from magenta to blue
    float night = 0.5 + 0.5 * cos((uClock.x - 3.5) / 24.0 * TAU);
    gLit = mix(0.35, 0.12, night);
    gHue = uClock.x / 24.0 * 0.35 + uDay.x * 0.1;
    gHaze = mix(vec3(0.15, 0.04, 0.13), vec3(0.04, 0.06, 0.14), night);
    gHaze = mix(gHaze, vec3(0.16, 0.17, 0.20), uDay.y * 0.6);

    // alarm: dawn as the next alarm nears (ALARM mode), sunrise while ringing (always)
    gRing = sat(uAlarm.y);
    float near = uAlarm.x >= 0.0 ? exp(-uAlarm.x / 2.5) : 0.0;
    gDawn = max(near * uModeW.y * 0.8, gRing);
    gOff = sat(gRing + near * uModeW.y * 0.15);

    // bursts: timer completion = surge, lightning, drops shaken off
    float bt = uBurst.z;
    float bs = sat(uBurst.w);
    float isC = step(abs(uBurstKind - 6.0), 0.5) * step(0.001, bs);
    gSurge = isC * bs * exp(-bt * 1.1);
    float strike = exp(-bt * 6.0) + 0.8 * exp(-(bt - 0.32) * (bt - 0.32) * 196.0) + 0.5 * exp(-(bt - 0.55) * (bt - 0.55) * 324.0);
    gFlash = isC * bs * strike * uMotion * step(bt, 2.0);
    gShake = isC * sat(bt * 5.0) * exp(-bt * 0.35);
    gShakeWarp = isC * (1.0 - exp(-bt * 2.0)) * 1.6;
    gRain = (0.85 - 0.72 * gRing) * (1.0 + 0.15 * uEnergy);
    gUrg = uTimer.w * uModeW.z;

    // composition per mode: the camera pans across the city with the mode drag and tilts per mode
    gPan = uModePos * 0.55 + 0.04 * sin(uTime * 0.05) * gMot;
    gLedge = -gExt.y * 0.76;
    gStreet = gLedge + 0.16 + 0.10 * uModeW.z - 0.10 * uModeW.y + 0.05 * uModeW.w;

    vec3 cAlarm = mix(vec3(1.0, 0.38, 0.08), vec3(1.0, 0.62, 0.30), gRing);
    vec3 cTimer = mix(vec3(0.06, 0.72, 1.0), vec3(1.0, 0.07, 0.05), uTimer.w);
    gNeon = vec3(1.0, 0.10, 0.42) * uModeW.x + cAlarm * uModeW.y + cTimer * uModeW.z + vec3(0.45, 0.30, 1.0) * uModeW.w;
    gNeon = mix(gNeon, cAlarm, gRing * 0.6);
    gSignI = (1.0 - 0.35 * uVeil) * (1.0 + 0.6 * gSurge) * (1.0 + 0.15 * uEnergy);

    // ---- condensation: persistent wipe mask in alpha ----
    float wipe = wipeAt(vUv);
#if N_GLOW > 0
    vec2 o = 2.0 / uRes;
    float nb = wipeAt(vUv + vec2(o.x, 0.0)) + wipeAt(vUv - vec2(o.x, 0.0)) + wipeAt(vUv + vec2(0.0, o.y)) + wipeAt(vUv - vec2(0.0, o.y));
    wipe = mix(wipe, 0.25 * nb, sat(uDt * 12.0));   // wiped patches soften and close in from the edges
#endif
    wipe -= uDt * (0.08 + 0.6 * uVeil);
    vec2 q = (px - 0.5 * uRes) / gS;
    vec2 tq = (uTouch.xy - 0.5 * uRes) / gS;
    wipe = sat(max(wipe, ss(0.11, 0.04, length(q - tq)) * sat(uTouch.z * 1.5)));
    gWipe = wipe;

    // ---- rain on the glass ----
    glassDrops(q);

    float fb = 0.25 * tnoise(q * 2.5) + 0.5 * tnoise(q * 9.0 + 3.0) + 0.25 * tnoise(q * 23.0 + 11.0);
    float edge = ss(0.55, 1.0, abs(q.x) / gExt.x) + ss(-0.35, -0.95, q.y / gExt.y);
    float fogBase = sat(0.42 + 0.9 * (fb - 0.5) + 0.35 * edge);
    float inner = fogBase * (1.0 - wipe);
    float film = 0.12 * gRain * (1.0 - dTrail);
    float fog = max(sat(inner + film * (1.0 - inner)), uVeil * 0.85);

    // ---- the world behind the glass, seen through the drops ----
    vec2 qr = q + dOff;
    // behind the numerals the city recedes: darker and further out of focus, so the neon reads at once
    float heroK = exp(-max(sdBox2(px - uHero.xy, uHero.zw * vec2(1.0, 0.9)), 0.0) / (0.18 * gS));
    float blur = mix(1.0 + fog * 2.2 + uVeil * 1.5, 0.3 + uVeil, dM) + 0.9 * heroK;
    vec3 col = scene(qr, blur) * (1.0 - 0.5 * heroK);
    vec4 sg = neonSign(toPx(qr), qr);
    col = col * (1.0 - sg.a) + sg.rgb;

    // ---- drop shading: dark refracting rim, neon glints, light focused through the lower edge ----
    float nl = length(dN);
    float rim = ss(0.45, 1.0, nl);
    col *= 1.0 - dM * (0.08 + 0.6 * rim * rim);
    float heroNear = exp(-max(sdBox2(px - uHero.xy, uHero.zw), 0.0) / (0.5 * gS));
    vec3 glintC = gNeon * gSignI * (0.5 + 1.0 * heroNear) + gHaze * 1.5 + vec3(1.0, 0.6, 0.3) * gRing * 1.5;
    vec2 hl = dN - vec2(-0.35, 0.42);
    col += dM * sat(dR / 4.0) * exp(-dot(hl, hl) * 30.0) * glintC * (0.7 + 0.5 * uEnergy);
    col += dM * ss(0.7, 0.95, nl) * ss(0.0, -0.7, dN.y) * (gHaze + gNeon * heroNear * 0.4) * 0.35;

    // ---- condensation on the inside ----
    vec3 amb = gHaze * 0.45 + vec3(0.045, 0.040, 0.060) + gNeon * gSignI * heroGlow(px) * 0.45;
    vec2 sp = sunPos();
    amb += vec3(1.0, 0.5, 0.2) * gRing * 0.3 * exp(-length(q - sp) * 1.2);
    float frost = texture(uNoise, px / 384.0 + 0.61).b;   // fine frosted grain
    float fogV = fog * 0.70 * (0.75 + 0.5 * frost);
    col = mix(col, vec3(luma(col)), fogV * 0.4);        // milky: desaturated, lifted, softened
    col = mix(col, amb, fogV);
    col += sg.rgb * fogV * 0.55;                       // the tubes are close behind the glass: they cut through
#if QUALITY >= 2
    float spk = ss(0.80, 0.98, texture(uNoise, px / 512.0 + 0.37).g);
    col += spk * fog * (1.0 - wipe) * (amb * 0.8);     // micro-droplets catching the light
#endif
    col += amb * wipe * (1.0 - wipe) * fogBase;        // wet rim where a wipe ends

    // ---- glass-level light: burst rings in the fog, lightning, sun glare ----
    if (uBurst.w > 0.0 && uBurst.z < 3.0) {
        vec2 bo = any(isnan(uBurst.xy)) ? uHero.xy : uBurst.xy;
        float rr = length(q - (bo - 0.5 * uRes) / gS);
        float x = (rr - uBurst.z * 0.9) * 10.0;
        vec3 bc = isC > 0.5 ? vec3(1.0, 0.85, 0.7) : (abs(uBurstKind - 1.0) < 0.5 ? vec3(1.0, 0.3, 0.8) : gNeon);
        col += bc * exp(-x * x) * exp(-uBurst.z * 1.8) * bs * (0.25 + 0.6 * fog) * mix(0.4, 1.0, gMot);
    }
    col += vec3(0.55, 0.6, 1.0) * gFlash * (0.08 + 0.5 * dM + 0.3 * fog);
    if (gRing > 0.001) {
        vec2 dv = q - sp;
        float gl = 0.6 * exp(-length(dv) * 2.2) + 0.5 * exp(-abs(dv.y) * 55.0) * exp(-abs(dv.x) * 1.2);
        col += vec3(1.0, 0.55, 0.25) * gRing * gl * (1.0 + 2.0 * dM);
    }

    col *= 1.0 - 0.45 * uVeil;
    col += (hash12(px + fract(uTime * 7.13) * 97.0) - 0.5) * 0.002;   // pre-tonemap dither
    if (any(isnan(col))) col = vec3(0.0);
    float aOut = 1.0 - 0.75 * wipe + (hash12(px.yx + fract(uTime * 3.71) * 61.0) - 0.5) / 255.0;  // unbiased in 8 bits
    fragColor = vec4(max(col, 0.0), sat(aOut));
}
