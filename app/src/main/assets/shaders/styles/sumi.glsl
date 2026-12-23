// Sumi. Washi, ink and one red sun. The landscape is painted once a day from the date; the seconds draw an enso.
//@hero layout=stack set=pen pen=0.165 thin=0.062 nib=52 condense=1.02 taper=0.85 stroke=1 track=0.13 leading=0.10 change=1.15 stagger=0.16 small=0.15 cap=0.425 rise=0.40 label=1.0
//@post exposure=1.10 bloom=0.0 threshold=4 vignette=0.10 grain=0.016 saturation=1.0
//@common
const vec3 INK = vec3(0.018, 0.017, 0.020);
const vec3 RED = vec3(0.60, 0.050, 0.020);
float paperGrain(vec2 P) { return texture(uFbm, P / 900.0).r; }
//@bake paper size=screen scale=1 format=rgba8
// Long bast fibres, clouds of pulp, a few flecks. rgb = colour (sqrt), a = tooth (how the brush catches).
float fibres(vec2 p, float n) {
    float s = 0.0;
    for (float i = 0.0; i < n; i++) {
        vec2 c = p * (1.0 + i * 0.31) + hash2(i + 3.0) * 50.0, g = floor(c), f = fract(c);
        for (int y = -1; y <= 1; y++) for (int x = -1; x <= 1; x++) {
            vec2 o = vec2(x, y); vec4 h = hash4(dot(g + o, vec2(1.0, 113.0)) + i * 71.0);
            if (h.w > 0.42) continue;
            float a = h.x * TAU, len = 0.25 + 0.65 * h.y;
            vec2 d = vec2(cos(a), sin(a)), q = f - o - h.yz; q += vec2(-d.y, d.x) * sin(dot(q, d) * 5.0 + h.x * 9.0) * 0.07;
            float l = sdSeg(q, -d * len * 0.5, d * len * 0.5);
            s += smoothstep(0.012, 0.0, l) * (0.35 + 0.65 * h.z);
        }
    }
    return s;
}
void main() {
    vec2 P = here(), p = P / uOut.z;                       // dp
    float cloud = fbm(p * 0.006, 5) * 0.5 + fbm(p * 0.03 + 9.0, 4) * 0.28;
    float tooth = gnoise(p * 0.9) * 0.5 + gnoise(p * 1.9 + 4.0) * 0.35 + gnoise(p * 3.7) * 0.2;
    float f = fibres(p * 0.018, 5.0), g = fibres(p * 0.045 + 20.0, 4.0);
    vec3 c = hex(0xEFE8DA) * (1.0 + 0.060 * cloud + 0.022 * tooth);
    c = mix(c, c * vec3(0.90, 0.86, 0.78), sat(0.42 * f));
    c = mix(c, c * 1.05, sat(0.5 * g));
    float fleck = smoothstep(0.985, 1.0, hash1(floor(p * 0.55))) * smoothstep(0.5, 0.2, length(fract(p * 0.55) - 0.5));
    c = mix(c, vec3(0.36, 0.27, 0.17), 0.45 * fleck);
    vec2 e = abs(P / uOut.xy - 0.5) * 2.0;
    c *= 1.0 - 0.10 * smoothstep(0.75, 1.05, max(e.x, e.y));
    o = vec4(sqrt(sat(c)), sat(0.5 + 0.5 * tooth + 0.3 * f));
}
//@bake land size=screen scale=0.8 format=rg8
// r: ink of the mountains, g: how near (for parallax and mist).
float peaks(float x, float f, float s) {
    float a = 0.55, h = 0.0; x = x * f + s;
    for (int i = 0; i < 6; i++) { h += a * (1.0 - abs(gnoise(vec2(x, s * 3.1 + float(i) * 7.0))) * 2.0); x = x * 2.07 + 3.3; a *= i == 0 ? 0.42 : 0.50; }
    return h;
}
float tree(vec2 q, float h, float seed) {
    // A pine in a few dabs: a leaning trunk, tiers of needles.
    if (q.y < -0.02 * h || q.y > h * 1.05 || abs(q.x) > h * 0.45) return 0.0;
    float y = q.y / h, lean = (seed - 0.5) * 0.25 * q.y;
    float x = (q.x - lean) / h, t = 0.0;
    t = smoothstep(0.022, 0.008, abs(x)) * step(y, 0.95);
    float tiers = fract(y * (5.0 + 3.0 * seed) + 0.25 * sin(x * 30.0 + seed * 50.0));
    float w = (1.02 - y) * 0.30 * (0.65 + 0.5 * tiers) * step(0.16, y); w = max(w, 1e-4);
    float n = gnoise(q * 420.0 / 0.4 * 0.35 + seed * 90.0);
    t = max(t, smoothstep(w, w * 0.35, abs(x) + 0.05 * n) * smoothstep(0.95, 0.25, tiers) * step(0.16, y) * step(y, 1.0));
    return t;
}
void main() {
    vec2 P = here(); float H = uOut.y / uOut.x;
    vec2 p = P / uOut.x;                                   // x 0..1, y 0..H
    float land = step(uOut.y, uOut.x), base = mix(0.60, 0.16, land) * min(H / 2.2, 1.0);
    float ds = uDay.w * 40.0, ink = 0.0, near = 0.0;
    for (int i = 0; i < 5; i++) {
        float fi = float(i), k = fi / 4.0;
        float f = mix(1.15, 2.3, k), s = ds + fi * 17.3;
        float lift = base + mix(0.23, -0.21, k) + 0.05 * sin(s * 5.0);
        float side = 0.10 * sin(p.x * 3.1 + s) + mix(0.0, 0.12 * cos(p.x * TAU * 0.5 + s * 2.0), k);
        float amp = mix(0.16, 0.105, k);
        float h = lift + side + amp * (peaks(p.x, f, s) - 0.55);
        float d = h - p.y;                                  // depth below the ridge
        float rough = 0.0022 * gnoise(p * 210.0 + s) + 0.0012 * gnoise(p * 480.0);
        float body = smoothstep(-0.0012, 0.0014 + 0.002 * (1.0 - k), d + rough * (0.5 + k));
        // Wrinkles: split-brush strokes running down from the ridge.
        vec2 w = vec2(p.x + d * (0.55 * sin(p.x * 12.0 + s) + 0.35 * sin(p.x * 31.0)), d) * vec2(mix(46.0, 58.0, k), 11.0);
        float cun = pow(sat(0.5 + 0.75 * gnoise(w + s) + 0.45 * gnoise(w * 2.3)), 2.2);
        float tone = mix(0.20, 1.10, pow(k, 1.2));
        float wash = exp(-d * mix(8.0, 9.0, k)) * 0.74 + exp(-d * 55.0) * 0.42;
        float t = tone * wash * mix(0.85, 0.45 + 1.05 * cun, 0.35 + 0.65 * k);
        // Mist swallows the feet of every range.
        float mist = fbm(vec2(p.x * 3.0 + s, p.y * 8.0), 4);
        t *= smoothstep(mix(0.30, 0.22, k), 0.02, d + 0.10 * mist);
        ink = mix(ink * mix(1.0, 0.25, body), t, body * 0.97);
        near = mix(near, k, body);
        if (i >= 3) for (float c = -1.0; c <= 1.0; c++) {
            float g = floor(p.x * mix(22.0, 13.0, k)) + c; vec3 r = hash3(g + s * 7.0);
            if (r.x > 0.55) continue;
            float x = (g + 0.2 + 0.6 * r.y) / mix(22.0, 13.0, k);
            float hh = lift + 0.10 * sin(x * 3.1 + s) + mix(0.0, 0.12 * cos(x * TAU * 0.5 + s * 2.0), k) + amp * (peaks(x, f, s) - 0.55);
            ink = max(ink, tree(p - vec2(x, hh - 0.004), mix(0.030, 0.062, r.z) * (0.7 + 0.5 * k), r.y) * mix(0.55, 0.9, k));
        }
    }
    // The lake: a few horizontal strokes, a boat.
    float lakeY = base - 0.21;
    float str = smoothstep(0.55, 0.85, texture(uFbm, vec2(p.x * 0.35 + ds, p.y * 9.0)).r) * smoothstep(lakeY + 0.02, lakeY - 0.10, p.y) * smoothstep(-0.05, 0.12, p.y);
    ink = max(ink, str * 0.16);
    vec2 b = (p - vec2(0.24 + 0.5 * fract(ds * 3.7), lakeY - 0.055)) * vec2(1.0, 1.0) / 0.075;
    b.x *= fract(ds * 1.3) > 0.5 ? 1.0 : -1.0;
    float hull = max(length(b - vec2(0.0, 0.92)) - 1.0, -(length(b - vec2(0.0, 1.32)) - 1.24)); hull = max(hull, abs(b.x) - 0.62);
    float man = min(length((b - vec2(0.12, 0.26)) * vec2(1.0, 0.72)) - 0.105, sdSeg(b, vec2(0.02, 0.44), vec2(0.24, 0.40)) - 0.018);
    man = min(man, sdSeg(b, vec2(0.2, 0.3), vec2(0.86, 0.66)) - 0.007);
    ink = max(ink, smoothstep(0.012, -0.012, min(hull, man)) * 0.86);
    ink = max(ink, smoothstep(0.05, 0.0, abs(b.y + 0.12 + 0.02 * sin(b.x * 9.0))) * smoothstep(0.75, 0.3, abs(b.x)) * 0.22);
    o = vec4(sat(ink), near, 0.0, 1.0);
}
//@main
float sunPath(out vec2 c) {
    // By day the sun crosses above the mountains; at night a bare moon.
    float land = step(uOut.y, uOut.x), day = sat((uClock.x - 5.5) / 13.0);
    float H = uOut.y / uOut.x, up = sin(day * PI);
    c = vec2(mix(0.84, 0.16, day), mix(0.60, 0.16, land) * min(H / 2.2, 1.0) + 0.08 + 0.74 * up);
    return smoothstep(5.2, 6.0, uClock.x) * (1.0 - smoothstep(18.3, 19.2, uClock.x));
}
float brushRing(vec2 q, float R, float from, float sweep, float seed, out float wet) {
    // Ink of a circular stroke: angle from `from`, clockwise over `sweep` turns.
    float r = length(q), a = fract((atan(q.x, q.y) - from) / TAU);
    float along = a / max(sweep, 1e-3);
    float wob = 0.016 * sin(a * TAU + 1.0) + 0.010 * sin(a * 2.0 * TAU + seed);
    float hw = mix(0.050, 0.022, smoothstep(0.0, 1.0, a)) * (0.80 + 0.35 * texture(uFbm, vec2(a * 0.9 + seed, 0.2)).r);
    float v = (r - R - wob) / hw;
    float bristle = texture(uFbm, vec2(a * 0.55 + seed, v * 0.10 + 0.5)).r * 0.65 + texture(uFbm, vec2(a * 1.4, v * 0.30 + seed)).g * 0.45;
    float dry = smoothstep(0.18, 0.95, a);
    float edge = smoothstep(1.05, 0.72, abs(v) + 0.32 * (bristle - 0.5));
    float ink = edge * mix(1.0, smoothstep(0.50, 0.66, bristle + 0.10 * (1.0 - abs(v))), dry * 0.92);
    ink *= step(a, sweep) * smoothstep(0.0, 0.012, a);
    wet = exp(-(sweep - a) * 26.0) * step(a, sweep);
    return ink * mix(0.92, 0.62, dry) + wet * edge * 0.25;
}
vec3 world(vec2 P) {
    vec2 uv = P / uOut.xy, p = P / uOut.x;
    vec4 pp = texture(b_paper, uv); vec3 paper = pp.rgb * pp.rgb;
    float night = 1.0 - smoothstep(-0.25, 0.25, uDay.y);
    paper *= mix(vec3(1.0), vec3(0.90, 0.915, 0.945), night * 0.8);
    vec3 c = paper;
    // ---- sun or moon ----
    vec2 sc; float day = sunPath(sc);
    vec2 hero = uHero.xy / uOut.x;
    float ring = uAlarm.y, grow = smoothstep(0.0, 1.0, ring);
    sc = mix(sc, hero, grow); float sr = mix(0.118, 0.46, grow);
    vec2 sq0 = p - sc - uTilt.xy * 0.004;
    float sn = texture(uFbm, p * 1.6).r - 0.5, sd = length(sq0) - sr - 0.012 * sn;
    float pool = 0.80 + 0.22 * smoothstep(-0.05, 0.0, sd) + 0.35 * (texture(uFbm, p * 0.9 + 0.3).g - 0.5);
    float sun = smoothstep(0.003, -0.003, sd) * pool * max(day, grow) * mix(1.0, 0.92, pp.a);
    c = mix(c, c * mix(vec3(1.0), RED, 0.95), sat(sun));
    float moon = smoothstep(0.010, 0.0, abs(length(p - vec2(0.80, hero.y + 0.42)) - 0.055 - 0.004 * sn)) * (1.0 - day) * (1.0 - grow) * 0.30;
    c *= 1.0 - moon;
    // ---- mountains, mist drifting over them ----
    vec2 land = texture(b_land, uv + uTilt.xy * 0.0035).rg;
    land = texture(b_land, uv + uTilt.xy * vec2(-0.006, 0.0) * land.y).rg;
    float mist = texture(uFbm, vec2(p.x * 0.35 - uT.z * 0.0035, p.y * 0.95)).r * 0.6 + texture(uFbm, vec2(p.x * 0.8 + uT.z * 0.0052, p.y * 1.7)).g * 0.4;
    float veil = smoothstep(0.44, 0.66, mist) * mix(0.75, 0.25, land.y);
    float ink = land.x * (1.0 - veil);
    ink *= 0.92 + 0.16 * (pp.a - 0.5);
    c = mix(c, INK * 1.6, sat(ink));
    // ---- the enso ----
    vec2 q = (P - uHero.xy) / (unitPx() * mix(0.90, 0.80, step(uOut.y, uOut.x)));
    float along = max(uHero.w, 1.0), wet, wet2;
    float sweep = uMode.x * uClock.z / 60.0 + uMode.z * uTimer.x + uMode.w * fract(uWatch.x / 60.0);
    float shown = 1.0 - uMode.y;
    float e = 0.0, band = abs(length(q) - 1.0); if (band < 0.12) e = brushRing(q, 1.0, PI * 1.12, max(sweep, 0.0001), uDay.w * 9.0 + floor(uClock.y) * 0.37 * uMode.x, wet) * shown * step(0.002, sweep);
    // The finished circle of the last minute is washed out.
    if (band < 0.14 && uMode.x > 0.01 && uBeat.y < 4.0) {
        float gone = uBeat.y / 4.0, bl = texture(uFbm, P / uOut.x * 1.1).r;
        e = max(e, brushRing(q * (1.0 + 0.02 * gone), 1.0, PI * 1.12, 0.9999, uDay.w * 9.0 + (floor(uClock.y) - 1.0) * 0.37, wet2) * smoothstep(gone * 1.3 - 0.35, gone * 1.3, bl) * (1.0 - gone) * uMode.x);
    }
    e *= 0.92;
    vec3 ensoInk = mix(INK * 1.4, RED * 0.8, uMode.z * uTimer.w);
    c = mix(c, ensoInk, sat(e) * mix(0.82, 1.0, pp.a));
    // ---- drops of ink where the paper is touched ----
    for (int i = 0; i < 8; i++) {
        vec4 r = uRipple[i];
        if (r.z > 5.0) continue;
        vec2 d = (P - r.xy) / unitPx(); float l = length(d), R = 0.05 + 0.17 * (1.0 - exp(-r.z * 1.6)) * (0.6 + 0.5 * r.w);
        if (l > R * 1.7) continue;
        float n = texture(uFbm, d * 0.9 + r.xy * 0.001).r + 0.35 * texture(uFbm, vec2(atan(d.y, d.x) * 0.4, l)).g;
        float blot = smoothstep(R, R * 0.80, l * (0.55 + 0.75 * n)) * (0.35 + 0.65 * smoothstep(R * 0.5, R, l * (0.55 + 0.75 * n)));
        c = mix(c, INK * 2.0, blot * exp(-r.z * 0.85) * 0.55 * min(r.w, 1.0));
    }
    // The figures' damp shadow on the fibres.
    c *= 1.0 - 0.10 * textureLod(uGlyphs, uv + vec2(-0.002, 0.0015), 3.0).a;
    return c;
}
//@sprites birds count=7 blend=over fixed=1
VARY vec2 vQ; flat VARY vec4 vB;
//@vert
void main() {
    float i = float(gl_InstanceID); vec4 h = hash4(i + 3.0 + floor(uDay.w * 90.0));
    float span = 46.0, t = uT.z / span + 0.05, lap = floor(t), f = fract(t);
    vec2 lead = vec2(mix(-0.25, 1.25, f), 0.0), form = vec2(-abs(i - 3.0) * 0.040, (i - 3.0) * 0.021) + (h.xy - 0.5) * 0.024;
    vec2 at = lead + form; at.y += 0.90 * min(uOut.y / uOut.x / 2.2, 1.0) * 1.0 + 0.03 * sin(f * 9.0 + h.x) + 0.10 * hash1(lap) + 0.62 * step(uOut.y, uOut.x) * 0.0;
    float size = (0.013 + 0.006 * h.z);
    vQ = corner(); vB = vec4(uT.z * (5.0 + 2.0 * h.w) + h.x * 20.0, h);
    gl_Position = place((at + vQ * size) * uOut.x);
}
//@frag
vec4 sprite() {
    float flap = sin(vB.x) * 0.5 + 0.12;
    vec2 q = vQ; float x = abs(q.x);
    float y = flap * x * (1.7 - x) - 0.10 * x;
    float w = 0.13 * (1.0 - x) + 0.02;
    float a = smoothstep(w, w * 0.4, abs(q.y - y)) * step(x, 0.98);
    a = max(a, smoothstep(0.16, 0.10, length(q * vec2(1.0, 0.62) + vec2(0.0, 0.02))));
    a *= 0.78;
    return vec4(vec3(0.03, 0.028, 0.03) * a, a);
}
//@numerals
// A loaded brush: wet and dark where it lands, running dry towards the end, feathering into the paper.
vec2 brush(Ink k, vec2 P, float wrote, float px) {
    vec2 q = P / k.cap;
    if (k.d > 0.06) return vec2(0.0);
    float feather = (texture(uFbm, q * 0.55 + k.seed).r - 0.5) * 0.034 + (texture(uFbm, q * 2.1).g - 0.5) * 0.014;
    float d = k.d + feather;
    float body = fill(d * k.cap / px);
    // Bristles follow the stroke.
    float br = texture(uFbm, vec2(k.u * 0.95 + k.seed, k.v * 0.085 + 0.31 + k.seed)).r * 0.6 + texture(uFbm, vec2(k.u * 2.3, k.v * 0.24 + k.seed * 3.0)).g * 0.45;
    float dry = smoothstep(0.35, 1.0, k.u) * 0.75;
    float ink = mix(1.0, smoothstep(0.44, 0.60, br + 0.12 * (1.0 - abs(k.v))), dry);
    float pool = 0.86 + 0.14 * smoothstep(-0.05, 0.0, d) + 0.10 * (texture(uFbm, q * 0.4).r - 0.5);
    // The brush is still moving: nothing beyond its tip, wettest right behind it.
    float tip = smoothstep(wrote + 0.004, wrote - 0.014, k.u + 0.012 * k.v * k.v);
    float wet = exp(-max(wrote - k.u, 0.0) * 14.0) * step(wrote, 0.9999);
    ink = mix(ink, 1.0, wet);
    return vec2(body * pow(sat(ink * pool), 0.42) * tip, wet * body);
}
vec4 numeral(vec2 P) {
    Ink n = inkNew(P), o = inkOld(P);
    float wrote = n.t >= 0.999 ? 2.0 : smoothstep(0.0, 1.0, sat((n.t - 0.16) / 0.84)) * 1.02;
    vec2 a = brush(n, P, wrote, uPx);
    // The old figure is lifted off with water: it spreads, pales and breaks up.
    float g = sat(o.t * 1.35), blot = texture(uFbm, P / o.cap * 0.75 + o.seed).r;
    vec2 b = vec2(0.0); if (changing() && o.d < 0.2) { Ink w = o; w.d -= 0.045 * g * blot * 1.6; b = brush(w, P, 2.0, uPx * (1.0 + g * 10.0)) * (1.0 - g) * smoothstep(g * 1.2 - 0.45, g * 1.2, blot) * step(o.t, 0.995); }
    float ink = max(a.x * 0.985, b.x * 0.7);
    vec3 col = INK;
    // The last ten seconds of a timer are written in cinnabar.
    // ... and black again on the red sun that rises when it rings.
    col = mix(col, RED * 0.85, sat(uMode.z * uTimer.w * 1.4) * (1.0 - sat(uAlarm.y * 1.5)));
    // Small seconds in red, like a seal.
    if (n.slot >= 8 && n.slot <= 10) col = RED;
    float shine = a.y * 0.10 * exp(-sq(n.v + 0.35) * 14.0);
    return vec4(col * ink + shine, ink);
}
