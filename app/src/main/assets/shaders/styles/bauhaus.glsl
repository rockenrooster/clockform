// Bauhaus. A silk-screened poster that never stops arranging itself. A red disc is the hour hand, a black bar the
// minute hand, a yellow triangle ticks the seconds. Inks overprint, a hair out of register, on rough cream stock.
//@hero layout=stack set=block pen=0.255 condense=1.12 ends=square tabular=1 track=0.085 leading=0.095 change=0.85 stagger=0.10 small=0.001 cap=0.47 rise=0.34 label=1.12 roll=0
//@post exposure=1.0 bloom=0.0 threshold=9 vignette=0.04 grain=0.012 saturation=1.0
//@common
const vec3 PAPER = vec3(0.865, 0.795, 0.665);
const vec3 cRED = vec3(0.70, 0.052, 0.028), cBLUE = vec3(0.020, 0.105, 0.36), cYEL = vec3(0.90, 0.52, 0.030), cBLK = vec3(0.014, 0.013, 0.013);
/** Lay an ink over what is there: transparent, a little starved on the high spots of the paper. */
vec3 ink(vec3 c, vec3 k, float a, float tooth) { return mix(c, c * mix(k / PAPER * 1.06, vec3(1.0), 0.03) , a * (1.0 - tooth)); }
float tick(float x) { float f = fract(x); f = sat(f / 0.32); float e = 1.0 - pow(1.0 - f, 3.0); return floor(x) + e + 0.10 * sin(f * PI * 2.0) * (1.0 - f); }
//@bake stock size=screen scale=1 format=rg8
// r: tooth of the paper, g: worn spots in solid ink.
void main() {
    vec2 p = here() / uOut.z;
    float f = gnoise(p * 1.1) * 0.5 + gnoise(p * 2.3 + 3.0) * 0.4 + fbm(p * 0.05, 4) * 0.5;
    float w = smoothstep(0.30, 0.62, gnoise(p * 0.9 + 11.0) * 0.6 + gnoise(p * 2.7) * 0.5 + fbm(p * 0.018, 3) * 0.55);
    o = vec4(sat(0.5 + 0.5 * f), w, 0.0, 1.0);
}
//@main
float quarter(vec2 q) { return length(q + 1.0) - 2.0; }
vec3 tile(vec2 id, vec2 q, float px, vec3 c, float tooth, float worn) {
    // The frieze: every few seconds one tile turns a quarter.
    vec4 h = hash4(dot(id, vec2(1.0, 57.0)) + floor(uDay.w * 40.0));
    float n = tick(uT.z * 0.22 + h.x * 9.0) + floor(h.y * 4.0), spin = n * PI * 0.5;
    if (h.w > 0.55) spin += floor(uClock.y) * PI * 0.5;
    q = rot(spin) * q;
    vec3 a = h.z < 0.30 ? cRED : h.z < 0.58 ? cBLUE : h.z < 0.80 ? cYEL : cBLK, b = h.z < 0.30 ? cYEL : h.z < 0.58 ? cBLK : h.z < 0.80 ? cBLUE : cRED;
    float k = h.y * 7.0, d = 1.0, e = 1.0;
    if (k < 1.6) { d = quarter(q); e = length(q + 1.0) - 0.9; }
    else if (k < 2.6) { d = max(length(q) - 1.0, q.x); e = max(1.0 - length(q), -1.0) + 9.0; }
    else if (k < 3.6) { d = (q.x + q.y) * 0.7071; e = 9.0; }
    else if (k < 4.6) { d = abs(fract(q.x * 2.0) - 0.5) * 0.5 - 0.125; e = 9.0; }
    else if (k < 5.4) { d = length(q) - 0.62; e = length(q) - 0.26; b = PAPER; }
    else if (k < 6.2) { d = quarter(q); e = quarter(-q); }
    else return c;
    c = ink(c, a, fill(d / px), tooth * 0.10 + worn * 0.35);
    if (b == PAPER) c = mix(c, PAPER * 0.98, fill(e / px)); else c = ink(c, b, fill(e / px), tooth * 0.10 + worn * 0.35);
    return c;
}
vec3 world(vec2 P) {
    vec2 st = texture(b_stock, P / uOut.xy).rg; float tooth = st.r, worn = st.g;
    vec3 c = PAPER * (0.955 + 0.075 * tooth);
    float U = unitPx(), px = uPx / U; vec2 p = (P - uHero.xy) / U, reg = vec2(0.0035, -0.0026);
    float land = step(uOut.y, uOut.x), H = uOut.y / uOut.x;
    vec2 p2 = p + reg, p3 = p - reg * 0.8;
    float push = uAlarm.y;
    // ---- hour: the red disc on its orbit ----
    float ha = uClock.x / 12.0 * TAU, hr = mix(0.52, 0.0, push);
    if (uMode.y > 0.0) ha = mix(ha, 0.0, 0.0);
    vec2 hc = vec2(sin(ha), cos(ha)) * hr * vec2(1.0, 1.12);
    float R = mix(0.50, 1.02 + 0.03 * sin(uT.x * 5.0), push), disc = length(p2 - hc) - R;
    // A timer bites its share out of the disc.
    float bite = uMode.z * uTimer.z;
    if (bite > 0.0) { vec2 q = p2 - hc; float a = fract(atan(q.x, q.y) / TAU + 1.0); disc = mix(disc, max(disc, (a - uTimer.x) * max(length(q), 0.05) * TAU), step(0.5, bite)); }
    c = ink(c, cRED, fill(disc / px), tooth * 0.08 + worn * 0.30);
    // ---- a ring of blue, still, holding the composition ----
    vec2 bc = -hc * 0.85 + vec2(0.0, -0.20);
    float ring = abs(length(p3 - bc) - 0.70) - 0.045; c = ink(c, cBLUE, fill(ring / px) * (1.0 - push), tooth * 0.08 + worn * 0.30);
    // ---- minutes: a bar through the centre of the disc's orbit ----
    float ma = (uMode.w * tick(uWatch.x) / 60.0 + (1.0 - uMode.w) * uClock.y / 60.0) * TAU; vec2 mq = rot(ma) * p;
    float bar = sdBox(mq - vec2(0.0, 0.55), vec2(0.036, 1.02)); c = ink(c, cBLK, fill(bar / px), tooth * 0.06 + worn * 0.22);
    // ---- seconds: the triangle, one jump each ----
    float sa = tick(uClock.z) / 60.0 * TAU; vec2 sc = vec2(sin(sa), cos(sa)) * 0.90, sq0 = rot(sa) * (p2 - sc);
    float tri = max(abs(sq0.x) * 0.866 + sq0.y * 0.5, -sq0.y) - 0.085; c = ink(c, cYEL, fill(tri / px), tooth * 0.08 + worn * 0.25);
    // ---- stripes, dots: the typesetter's leftovers ----
    vec2 g = (P - vec2(uOut.x * 0.075, uOut.y - 150.0 * uOut.z)) / U;
    if (land < 0.5) {
        float s = max(sdBox(g - vec2(0.16, 0.0), vec2(0.16, 0.10)), abs(fract(g.y / 0.05) - 0.5) * 0.05 - 0.0125); c = ink(c, cBLK, fill(s / px), worn * 0.2);
        vec2 dq = g - vec2(1.42, 0.02); vec2 di = floor(dq / 0.052); float dr = (0.010 + 0.0125 * sat((di.x + 4.0) / 8.0));
        if (abs(di.x + 0.5) < 5.0 && abs(di.y + 0.5) < 3.0) c = ink(c, cBLUE, fill((length(fract(dq / 0.052) - 0.5) * 0.052 - dr) / px), worn * 0.3);
        // ---- the frieze along the foot of the sheet ----
        float T = uOut.x / 5.0, y0 = 3.0 * T; vec2 f = vec2(P.x, P.y) / T;
        if (P.y < y0) { vec2 id = floor(f), q = fract(f) * 2.0 - 1.0; c = tile(id, q, uPx / T * 2.0, c, tooth, worn); }
        c = ink(c, cBLK, fill((abs(P.y - y0) - 2.6 * uOut.z) / uPx), worn * 0.15);
    } else {
        float T = uOut.y / 5.0; vec2 f = vec2(uOut.x - P.x, P.y) / T;
        if (f.x < 2.0) { vec2 id = floor(f), q = fract(f) * 2.0 - 1.0; c = tile(id, q, uPx / T * 2.0, c, tooth, worn); }
        c = ink(c, cBLK, fill((abs(uOut.x - P.x - 2.0 * T) - 2.6 * uOut.z) / uPx), worn * 0.15);
    }
    // Stamps where the poster is touched.
    for (int i = 0; i < 4; i++) { vec4 r = uRipple[i]; if (r.z > 0.9) continue; float l = length(P - r.xy) / U, w = r.z / 0.9; c = ink(c, i % 2 == 0 ? cBLUE : cRED, fill((abs(l - 0.28 * (1.0 - pow(1.0 - w, 3.0))) - 0.035 * (1.0 - w)) / px) * min(r.w * 1.5, 1.0), worn * 0.3); }
    return c;
}
//@numerals reach=9.0
// Two flat parts per figure, printed one after the other: where they cross the ink is darker. A change slides the parts
// of the old figure apart and brings in the new ones from the other side.
float part(int g, vec2 p, float t, float dir) {
    // The atlas knows the whole figure; the halves come from a cut that opens while it changes.
    float e = 1.0 - pow(1.0 - t, 3.0), gone = dir > 0.0 ? 1.0 - e : e, s = dir > 0.0 ? -1.0 : 1.0;
    vec2 q = p; float side = p.y > 0.0 ? 1.0 : -1.0;
    q.x -= side * s * gone * 0.95;
    return max(glyphD(g, q), abs(p.x) - 0.40);
}
vec4 numeral(vec2 P) {
    float a = 0.0; vec2 st = texture(b_stock, P / uOut.xy).rg;
    for (int i = 0; i < 8; i++) {
        vec4 s = uSlot[i], b = uSlotB[i]; if (b.x < -0.5 || s.z < 1.0) continue;
        vec2 p = (P - s.xy) / s.z; if (abs(p.x) > 0.60 || abs(p.y) > 0.62) continue;
        float px = uPx / s.z, d;
        if (s.w >= 0.999) d = glyphD(int(b.x), p); else { d = part(int(b.x), p, sat(s.w * 1.5 - 0.5), 1.0); if (b.y > -0.5) d = min(d, part(int(b.y), p, sat(s.w * 1.5), -1.0)); }
        a = max(a, fill(d / px) * b.z);
    }
    a *= 1.0 - st.g * 0.10 - 0.03 * st.r;
    vec3 k = mix(cBLK, cRED * 0.9, sat(uMode.z * uTimer.w) * step(0.5, fract(uT.x)));
    return vec4(k * a, a);
}
