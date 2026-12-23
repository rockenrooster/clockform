// Event Horizon. The hour stands inside the shadow of a black hole. The path of light is integrated once ("lens"): for
// every direction where the ray first and next crosses the disc and where it finally goes. Each frame only looks things
// up, so the disc can turn, burn and brighten by its real Doppler shift while the stars behind it stay truly bent, and
// the hole can drift and grow with the numerals.
//@hero set=geo pen=0.050 stroke=1 track=0.12 change=0.95 stagger=0.09 small=0.28 cap=0.47 rise=0.55 fill=0.92 label=1.0 above=1
//@post exposure=1.05 bloom=0.80 threshold=0.95 knee=0.5 radius=0.60 vignette=0.22 grain=0.020 saturation=1.05 contrast=0.12
//@common
const float IN = 2.75, OUT = 10.0;   // disc radii in horizon radii
const float FAR = 60.0;
// The hole's own space (1 = its horizon) to the lens table: finer towards the middle.
vec2 toLens(vec2 q) { return q / (1.0 + 0.12 * length(q)) / 5.6 * 0.5 + 0.5; }
vec2 fromLens(vec2 uv) { vec2 m = (uv * 2.0 - 1.0) * 5.6; return m / max(1.0 - 0.12 * length(m), 0.06); }
//@bake lens size=1024x1024 format=rgba16f out=2 tile=128
// o: where the ray crosses the disc plane first and second (x, z each); o2: the direction it leaves in, w 0 = swallowed.
void main() {
    vec2 q = fromLens(bakeUv());
    float tilt = 0.40;                                   // height of the camera above the disc
    vec3 ro = vec3(0.0, sin(tilt), cos(tilt)) * 40.0, fw = -normalize(ro), rt = vec3(1.0, 0.0, 0.0), up = cross(rt, fw);
    vec3 v = normalize(fw * 40.0 + rt * q.x + up * q.y), p = ro;
    vec3 L = cross(p, v); float h2 = dot(L, L);
    vec2 hit0 = vec2(0.0), hit1 = vec2(0.0);
    int n = 0; float alive = 1.0;
    int steps = 460 + int(uT.y * 0.001);                 // not a constant: some compilers would unroll the loop
    for (int i = 0; i < steps; i++) {
        float r = length(p);
        if (r < 1.0) { alive = 0.0; break; }
        if (r > 60.0 && dot(p, v) > 0.0) break;
        float dt = clamp((r - 0.9) * 0.10, 0.010, 2.0);
        vec3 a = -1.5 * h2 * p / (r * r * r * r * r), v1 = v + a * dt * 0.5, p1 = p + v1 * dt;
        float r1 = max(length(p1), 0.5);
        v = v1 - 1.5 * h2 * p1 / (r1 * r1 * r1 * r1 * r1) * dt * 0.5;
        if (p.y * p1.y < 0.0) { vec2 c = mix(p, p1, p.y / (p.y - p1.y)).xz; if (n == 0) hit0 = c; else if (n == 1) hit1 = c; n++; }
        p = p1;
    }
    // Rays that never cross go on for ever in their direction: the table stays continuous.
    vec2 off = normalize(v.xz + 1e-5) * FAR * alive;
    if (n < 1) hit0 = off; if (n < 2) hit1 = off;
    hit0 *= min(1.0, FAR / max(length(hit0), 1e-3)); hit1 *= min(1.0, FAR / max(length(hit1), 1e-3));
    o = vec4(hit0, hit1);
    o2 = vec4(normalize(v), alive);
}
//@bake sky size=1024x1024 format=rgba8 mips=1 wrap=repeat tile=128
// Star clouds and dust in an octahedral map; rgb encoded as sqrt.
float clouds(vec3 d, float f) {
    float s = 0.0, a = 0.5;
    vec3 p = d * f;
    for (int i = 0; i < 6; i++) { s += a * (gnoise(p.xy + p.z * 1.7) + gnoise(p.yz - p.x * 1.3 + 5.0)); p = p * 2.03 + 3.1; a *= 0.52; }
    return s;
}
void main() {
    vec2 e = (gl_FragCoord.xy - 0.5) / 1023.0 * 2.0 - 1.0;          // edge texels are shared: no seam
    vec3 d = vec3(e, 1.0 - abs(e.x) - abs(e.y));
    if (d.z < 0.0) d.xy = (1.0 - abs(d.yx)) * sign(d.xy + 1e-6);
    d = normalize(d);
    vec3 band = normalize(vec3(0.35, 0.86, 0.36));
    float b = dot(d, band), core = exp(-b * b * 9.0);
    float n = clouds(d, 2.1), m = clouds(d.zxy + 7.0, 3.4), k = clouds(d.yzx - 3.0, 6.5);
    float glow = core * (0.35 + 0.9 * sat(n + 0.35));
    float dust = smoothstep(-0.05, 0.42, m + 0.45 * k - b * b * 1.6) * core;
    vec3 c = glow * mix(vec3(0.16, 0.13, 0.30), vec3(0.55, 0.36, 0.30), sat(0.5 + n)) * 0.55;
    c *= 1.0 - 0.88 * dust;
    c += vec3(0.42, 0.05, 0.20) * pow(sat(k * 0.9 + n * 0.8 - 0.05), 2.0) * core * 1.5;
    c += vec3(0.05, 0.06, 0.16) * pow(sat(0.45 + 0.8 * n), 3.0) * 0.55;
    o = vec4(sqrt(sat(c)), 1.0);
}
//@common
vec2 oct(vec3 d) { d /= abs(d.x) + abs(d.y) + abs(d.z); if (d.z < 0.0) d.xy = (1.0 - abs(d.yx)) * vec2(d.x < 0.0 ? -1.0 : 1.0, d.y < 0.0 ? -1.0 : 1.0); return (d.xy * 0.5 + 0.5) * (1023.0 / 1024.0) + 0.5 / 1024.0; }
/** The hole follows the numerals, a little behind them, and breathes with the alarm: px to its own space. */
vec2 holeSpace(vec2 P) { float U = unitPx(), size = max(uHero.z / U * 0.392, 0.17) * (1.0 + 0.10 * uAlarm.y); return rot(-0.16) * ((P - uHero.xy) / U + uTilt.xy * vec2(0.030, 0.024)) / size; }
vec3 drift(vec3 d) { d = normalize(d + vec3(uTilt.xy * 0.05, 0.0)); d.xz = rot(uT.z * 0.0016) * d.xz; return d; }
//@back scale=0.5 alpha=1
float discNoise(float r, float a, float t) {
    // Two layers of streaks sheared by Kepler rotation, cross-faded so that they never wind up.
    float w = 2.6 * pow(r / IN, -1.5), k = fract(t * 0.05), k2 = fract(t * 0.05 + 0.5);
    float s1 = texture(uFbm, vec2((a + w * k * 20.0) / TAU * 2.0, r * 0.085)).r;
    float s2 = texture(uFbm, vec2((a + w * k2 * 20.0) / TAU * 2.0 + 0.37, r * 0.085 + 0.5)).g;
    float n = mix(s1, s2, abs(k * 2.0 - 1.0));
    float f1 = texture(uFbm, vec2((a + w * k * 20.0) / TAU * 5.0, r * 0.30)).g, f2 = texture(uFbm, vec2((a + w * k2 * 20.0) / TAU * 5.0 + 0.7, r * 0.30)).r;
    return n * 0.62 + mix(f1, f2, abs(k * 2.0 - 1.0)) * 0.38;
}
vec3 ember(float t) {
    // Hot matter: deep red, orange, cream, blue-white.
    return mix(mix(vec3(0.55, 0.055, 0.010), vec3(1.0, 0.36, 0.085), smoothstep(0.05, 0.38, t)), mix(vec3(1.0, 0.78, 0.50), vec3(0.80, 0.90, 1.15), smoothstep(0.72, 1.25, t)), smoothstep(0.30, 0.78, t));
}
vec4 disc(vec2 c, float t) {
    float r = length(c);
    if (r < IN * 0.9 || r > OUT * 1.05) return vec4(0.0);
    float a = atan(c.y, c.x);
    // The timer eats the disc from the outside; the stopwatch and the alarm feed it.
    float left = mix(1.0, uTimer.x, uMode.z * uTimer.z), outer = mix(IN + 0.4, OUT, left);
    float e = smoothstep(IN * 0.97, IN * 1.10, r) * (1.0 - smoothstep(mix(IN, outer, 0.45), outer, r));
    float n = discNoise(r, a, t);
    float gaps = 0.50 + 0.50 * smoothstep(0.36, 0.62, texture(uFbm, vec2(0.31, r * 0.19)).r);
    float dens = e * gaps * pow(sat(n * 1.85 - 0.46), 1.6) * 3.6;
    float hot = pow(IN / r, 1.25);
    // Matter coming towards us is brighter and bluer.
    float beta = 0.50 * sqrt(IN / r), g = 1.0 / (1.0 + beta * c.x / r * 0.92), beam = pow(g, 3.2);
    vec3 col = ember(hot * mix(1.0, g, 0.7) * 0.92) * (0.10 + 2.5 * hot * hot * hot) * beam;
    // The seconds: a hot spot, once around in a minute, dragging a tail.
    float sa = PI * 0.5 - uClock.z / 60.0 * TAU, da = mod(a - sa + PI * 5.0, TAU) - PI;
    float tail = da > 0.0 ? exp(-da * 2.4) : exp(-da * da * 70.0), rs = IN * 1.36;
    float spot = exp(-sq((r - rs) / 0.40)) * tail * (uMode.x + 0.25 * uMode.y);
    col += vec3(1.0, 0.88, 0.72) * spot * 6.0 * beam;
    dens += spot * 1.7;
    return vec4(col * (1.0 + 1.3 * uWatch.y * uMode.w + 2.0 * uAlarm.y + 0.8 * uPulse2.y), sat(dens));
}
// Gas and star clouds: soft, so half the resolution will do. a = how much of the stars behind still shows.
vec4 back(vec2 P) {
    vec2 q = holeSpace(P), uv = toLens(q); vec4 hit = texture(b_lens, uv), esc = texture(b_lens2, uv);
    vec3 sky = textureLod(b_sky, oct(drift(esc.xyz)), 0.0).rgb; sky *= sky * 0.60; float open_ = smoothstep(0.35, 0.95, esc.w); vec3 c = sky * open_; float t = uWatch.z;
    vec4 b = disc(hit.zw, t); c = mix(c, b.rgb, b.a * 0.92); vec4 a = disc(hit.xy, t); c = mix(c, a.rgb, a.a * 0.95);
    // The alarm lights the jet.
    if (uAlarm.y > 0.001) { float y = abs(q.y), w = 0.30 + 0.05 * y, f = texture(uFbm, vec2(q.x * 0.10, y * 0.035 - uT.x * 0.35)).r; c += vec3(0.50, 0.66, 1.0) * exp(-sq(q.x / w)) * smoothstep(2.0, 4.5, y) * exp(-y * 0.05) * (0.6 + 1.8 * f) * uAlarm.y * 2.4; }
    return vec4(c, open_ * (1.0 - b.a * 0.92) * (1.0 - a.a * 0.95));
}
//@main
// Pin-sharp stars on cells of a direction cube; a few carry diffraction spikes.
vec3 stars(vec3 d, float scale, float dens, float bright) {
    vec3 a = abs(d); vec2 uv; float face;
    if (a.x > a.y && a.x > a.z) { uv = d.yz / a.x; face = d.x > 0.0 ? 1.0 : 2.0; }
    else if (a.y > a.z) { uv = d.xz / a.y; face = d.y > 0.0 ? 3.0 : 4.0; }
    else { uv = d.xy / a.z; face = d.z > 0.0 ? 5.0 : 6.0; }
    vec2 g = uv * scale, i = floor(g), f = fract(g) - 0.5;
    vec4 h = hash4(dot(i, vec2(1.0, 157.0)) + face * 911.0);
    if (h.x > dens) return vec3(0.0);
    vec2 w = vec2(length(dFdx(g)), length(dFdy(g)));
    float px = clamp(max(w.x, w.y), 1e-4, 0.35);
    vec2 r = f - (h.yz - 0.5) * 0.7;
    float mag = pow(h.w, 6.0) * 7.0 + 0.35;
    float tw = 1.0 + 0.35 * sin(uT.z * (1.5 + 5.0 * h.y) + h.z * 60.0);
    // Where the sky is squeezed together each star must share its pixel.
    float s = exp(-dot(r, r) / (px * px * 0.9)) * mag * tw * min(1.0, 0.0030 / (px * px));
    return mix(vec3(1.0, 0.72, 0.5), vec3(0.62, 0.78, 1.0), h.y) * s * bright;
}
vec3 world(vec2 P) {
    float U = unitPx(); vec2 q = holeSpace(P); vec4 g = texture(uBack, P / uOut.xy); vec3 c = g.rgb;
    if (g.a > 0.02) { vec3 d = drift(texture(b_lens2, toLens(q)).xyz); c += (stars(d, 46.0, 0.20, 1.6) + stars(d.yzx, 112.0, 0.22, 0.60)) * g.a; }
    // Photon ring: the last light that got away.
    float r = length(q), e = r - 2.625; if (abs(e) < 1.0) c += vec3(1.0, 0.82, 0.62) * (exp(-sq(e / 0.030)) * 0.9 + exp(-sq((e - 0.035) / 0.30)) * 0.05) * (0.7 + 0.6 * uAlarm.y) * (0.62 - 0.38 * q.x / max(r, 0.1));
    // A shock wave of light from touches and events.
    if (uPulse.z < 3.0) { float wv = length(P - uPulse.xy) / U - uPulse.z * 1.6; c += vec3(0.35, 0.42, 0.9) * exp(-wv * wv * 190.0) * exp(-uPulse.z * 2.4) * uPulse.w * 0.35; }
    return c + textureLod(uGlyphs, P / uOut.xy, 5.0).rgb * 0.05;
}
//@numerals
// Filaments: a white-hot core in a thin plasma sheath. Changing, the old figure is drawn back along its own path while
// the new one is written.
vec4 filament(Ink k, float shown, float head, float px) {
    float d = k.d * k.cap / px;
    float hw = 0.023;                                  // half the wire in caps
    float c = (k.d + hw) / hw;                         // 0 at the centre line, 1 at the edge
    float flick = 0.94 + 0.10 * texture(uFbm, vec2(k.u * 1.3 - uT.x * 0.21, k.seed)).r;
    float core = fill(d) * shown;
    float hot = exp(-c * c * 1.6);
    vec3 cool = mix(vec3(1.0, 0.62, 0.36), vec3(0.70, 0.62, 1.0), 0.5 + 0.5 * sin(k.u * 5.0 + k.seed * 6.0 + uT.z * 0.35));
    vec3 col = mix(cool * 2.1, vec3(2.6, 2.5, 2.7), hot) * flick * (1.0 + 0.9 * uAlarm.y + 1.2 * uTimer.w * uMode.z * (0.5 + 0.5 * cos(uT.x * TAU)));
    float sheath = exp(-max(k.d, 0.0) * 26.0) * smoothstep(0.24, 0.10, k.d) * shown;
    vec3 light = cool * sheath * 0.42;
    // The writing point burns brightest.
    float tip = exp(-sq((k.u - head) * 26.0)) * step(0.004, head) * step(head, 0.996);
    col += vec3(3.0, 2.6, 2.4) * tip; light += cool * tip * sheath * 3.0;
    return vec4(col * core + light * (1.0 - core), core);
}
vec4 numeral(vec2 P) {
    Ink n = inkNew(P), o = inkOld(P);
    float en = smoothstep(0.05, 1.0, n.t), eo = smoothstep(0.0, 0.72, o.t);
    vec4 a = filament(n, 1.0 - smoothstep(en * 1.06 - 0.05, en * 1.06, n.u), en, uPx);
    vec4 b = changing() ? filament(o, smoothstep(eo * 1.06 - 0.05, eo * 1.06, o.u) * step(o.d, 0.5) * step(o.t, 0.995), eo, uPx) : vec4(0.0);
    vec4 r = vec4(max(a.rgb, b.rgb), max(a.a, b.a));
    // A dark moat keeps the wire crisp against stars and disc.
    float d = min(n.d, o.d + step(0.995, o.t));
    float moat = exp(-max(d, 0.0) * (n.slot >= 8 ? 9.0 : 15.0)) * smoothstep(0.24, 0.06, d) * (n.slot >= 8 ? 0.80 : 0.45); // the seconds lie on the bright ring
    r.a = max(r.a, moat);
    return r;
}
