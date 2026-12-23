// Night Glass. A window over a wet street, neon outside, breath on the pane. Small drops cling, large ones run and wipe
// their way clear; each shows the city upside down. The figures are glass tubes, rose for the hour, blue for the minute.
//@hero layout=stack set=geo pen=0.080 condense=1.04 stroke=1 track=0.20 leading=0.20 change=0.95 stagger=0.13 small=0.17 cap=0.385 rise=0.42 label=1.0
//@post exposure=1.05 bloom=1.05 threshold=0.80 knee=0.5 radius=0.66 vignette=0.32 grain=0.024 saturation=1.10 contrast=0.12
//@common
const vec3 ROSE = vec3(1.0, 0.075, 0.30), BLUE = vec3(0.045, 0.52, 1.0);
vec3 tubeColour(int slot) { return slot == 2 || slot == 3 || slot == 7 || slot == 5 || slot == 4 ? BLUE : slot >= 8 ? vec3(1.0, 0.42, 0.10) : ROSE; }
//@bake beads size=512x512 format=rgba8 wrap=repeat
// Clinging drops of two sizes: rg slope, b coverage, a random per drop.
void main() {
    vec2 u = bakeUv(); vec4 r = vec4(0.5, 0.5, 0.0, 0.0);
    for (int l = 0; l < 3; l++) {
        float n = l == 0 ? 30.0 : l == 1 ? 17.0 : 9.0; vec2 g = u * n, id = floor(g), f = fract(g);
        for (int y = -1; y <= 1; y++) for (int x = -1; x <= 1; x++) { vec2 o = vec2(x, y), c = mod(id + o, n); vec4 h = hash4(dot(c, vec2(1.0, 61.0)) + float(l) * 333.0); if (h.w > (l == 0 ? 0.62 : l == 1 ? 0.46 : 0.34)) continue; vec2 q = f - o - 0.2 - 0.6 * h.xy; float R = 0.10 + 0.24 * h.z * h.z; q *= vec2(1.0, 0.86 + 0.12 * q.y / R); q.x *= 1.0 + 0.25 * sin(h.x * 40.0 + q.y * 6.0); float d = length(q) / R; if (d < 1.0) { r = vec4(q / R * 0.5 + 0.5, smoothstep(1.0, 0.82, d), h.y); } }
    }
    o = r;
}
//@back scale=0.22 every=2
// The street, thrown out of focus: signs, windows, lamps as discs, traffic, all again in the wet road.
vec3 city(vec2 p, float H) {
    // p: unit space, street level at y = 0 going up.
    vec3 c = mix(vec3(0.060, 0.018, 0.075), vec3(0.008, 0.007, 0.026), smoothstep(-0.1, 1.9, p.y)); c += vec3(0.16, 0.030, 0.12) * exp(-sq((p.y - 0.12) * 2.2)) + vec3(0.02, 0.06, 0.12) * exp(-sq((p.y - 0.75) * 1.7)) * smoothstep(0.9, -0.6, p.x);
    // Buildings: darker blocks left and right of the street.
    float b = smoothstep(0.04, -0.04, 0.42 + 0.16 * p.y - abs(p.x + 0.05)) ; c *= mix(1.0, 0.42, b * smoothstep(-0.05, 0.1, p.y));
    // Long signs as smears of light.
    for (float i = 0.0; i < 5.0; i++) { vec4 h = hash4(i * 9.1 + 70.0); vec2 q = p - vec2((mod(i, 2.0) < 0.5 ? -1.0 : 1.0) * (0.55 + 0.35 * h.x), 0.42 + 0.33 * i + 0.1 * h.y); float d = sdRound(q, vec2(0.055 + 0.05 * h.z, 0.16 + 0.10 * h.w), 0.05); c += (h.z < 0.4 ? ROSE : h.z < 0.72 ? BLUE : vec3(1.0, 0.34, 0.06)) * smoothstep(0.075, -0.03, d) * 0.52 * (0.88 + 0.12 * sin(uT.z * 0.9 + i * 2.0)); }
    return c;
}
vec4 back(vec2 P) {
    vec2 p = unit(P); float H = uOut.y / min(uOut.x, uOut.y), y0 = -0.42 * H; p.y -= y0; vec3 c;
    if (p.y > 0.0) c = city(p, H); else { float d = -p.y; vec2 q = vec2(p.x + 0.05 * sin(d * 30.0 + uT.z * 1.4) * d, d * 1.12); c = city(q, H) * vec3(0.50, 0.46, 0.58) * mix(0.95, 0.40, sat(d * 1.1)); c += vec3(0.05, 0.012, 0.05) * exp(-d * 3.0); }
    c += vec3(0.42, 0.22, 0.16) * uAlarm.y * smoothstep(-0.2, 1.6, p.y) * 0.6; return vec4(c, 1.0);
}
//@sprites bokeh count=112 blend=add layer=back fixed=1
// Lamps, windows and traffic as discs, thrown far out of focus; the second half is their image in the wet road.
VARY vec2 vQ; flat VARY vec3 vC;
//@vert
void main() {
    int n = gl_InstanceID % 56; bool wet = gl_InstanceID >= 56; float i = float(n), H = uOut.y / min(uOut.x, uOut.y), r; vec2 at; vec3 k;
    if (n < 32) {
        vec4 h = hash4(i * 3.3 + 1.0); float side = h.x < 0.5 ? -1.0 : 1.0, depth = h.y; at = vec2(side * mix(0.12, 1.10, sq(1.0 - depth)) - 0.05, mix(0.05, 0.42 + 1.75 * (1.0 - depth), h.z)) - uTilt.xy * 0.03 * (1.0 - depth); r = mix(0.055, 0.135, 1.0 - depth) * (0.75 + 0.5 * h.w);
        k = h.w < 0.30 ? vec3(1.0, 0.09, 0.32) : h.w < 0.50 ? vec3(0.08, 0.48, 1.0) : h.w < 0.66 ? vec3(1.0, 0.46, 0.12) : h.w < 0.80 ? vec3(0.10, 0.95, 0.72) : vec3(1.0, 0.74, 0.46); k *= (0.10 + 0.20 * h.z) * (0.80 + 0.20 * sin(uT.z * (0.4 + 1.6 * h.y) + i) * (h.z > 0.86 ? step(0.25, fract(uT.z * 1.7 + h.x)) * 1.6 : 1.0));
    } else {
        // White coming, red going, two lamps to a car; the stopwatch makes them rush.
        float j = floor((i - 32.0) * 0.5), e = mod(i, 2.0) * 2.0 - 1.0; vec4 h = hash4(j * 5.7 + 33.0); float dir = mod(j, 2.0) < 0.5 ? 1.0 : -1.0, s = fract(h.x + uWatch.z * (0.030 + 0.035 * h.y) * 1.2), z = dir > 0.0 ? 1.0 - s : s, w = sq(1.0 - z); r = mix(0.018, 0.105, w); at = vec2(-0.05 + dir * mix(0.03, 0.62, w) + e * r * 0.95, 0.075 - 0.10 * w); k = (dir > 0.0 ? vec3(0.85, 0.73, 0.56) : vec3(0.95, 0.033, 0.028)) * smoothstep(0.0, 0.12, s) * smoothstep(1.0, 0.9, s) * 0.62;
    }
    float d = 0.0; vec2 size = vec2(r); if (wet) { d = max(at.y, 0.0); at.y = -d / 1.12; size.y = r * 1.5; k *= vec3(0.50, 0.46, 0.58) * mix(0.95, 0.40, sat(d)); }
    vQ = corner(); vC = k; gl_Position = place((at + vec2(0.0, -0.42 * H) + vQ * size) * unitPx() + 0.5 * uOut.xy);
}
//@frag
vec4 sprite() { float d = length(vQ); return vec4(vC * smoothstep(1.0, 0.88, d) * (0.62 + 0.55 * smoothstep(0.55, 0.95, d)), 0.0); }
//@main
vec3 world(vec2 P) {
    vec2 uv = P / uOut.xy; float U = unitPx(); vec3 c = texture(uBack, uv).rgb;
    // Breath on the glass, wiped by fingers and thinner towards the top.
    float fog = 0.42 + 0.40 * (texture(uFbm, P / U * 0.16 + 0.2).r - 0.35) + 0.25 * smoothstep(0.75, 0.1, uv.y); for (int i = 0; i < 8; i++) { vec4 r = uRipple[i]; if (r.z > 14.0) continue; float d = length(P - r.xy) / U; fog *= 1.0 - smoothstep(0.17, 0.10, d + 0.03 * texture(uFbm, P / U * 0.8).r) * exp(-r.z * 0.22); } fog *= 1.0 - 0.8 * smoothstep(0.20, 0.12, length(P - uTouch.xy) / U) * uTouch.z;
    vec3 glow = textureLod(uGlyphs, uv, 4.6).rgb, far = textureLod(uGlyphs, uv, 6.2).rgb; vec3 mist = texture(uBack, uv + (vec2(ign(gl_FragCoord.xy), ign(gl_FragCoord.yx)) - 0.5) * 0.045).rgb;
    c = mix(c, mist * 0.86 + vec3(0.014, 0.012, 0.022) + glow * 0.24 + far * 0.30, sat(fog));
    // Beads: three depths of the same sheet of drops; they come and go.
    for (int l = 0; l < 2; l++) {
        float s = l == 0 ? 1.0 : 1.9; vec2 g = P / uOut.z / 205.0 * s + float(l) * 0.37; vec4 b = texture(b_beads, g); if (b.b < 0.02) continue; float life = fract(b.a + uT.z * 0.011 * (1.0 + b.a)), a = b.b * smoothstep(0.0, 0.08, life) * smoothstep(1.0, 0.90, life) * (l == 0 ? 1.0 : 0.75);
        vec2 n = b.rg * 2.0 - 1.0; vec2 r = uv - n * vec2(0.13, 0.085); vec3 k = texture(uBack, r).rgb * 1.55 + textureLod(uGlyphs, uv - n * vec2(0.10, 0.06), 2.6).rgb * 0.55; float m = dot(n, n); k *= mix(1.15, 0.32, smoothstep(0.45, 1.0, m)); k += vec3(0.75, 0.80, 0.95) * smoothstep(0.20, 0.05, length(n - vec2(-0.38, 0.48))) * 0.55; c = mix(c, k, a);
    }
    // The figures burn in the fog around them.
    c += glow * 0.16 + textureLod(uGlyphs, uv, 3.2).rgb * 0.05;
    // A timer: a line of tube along the sill that burns down.
    float bar = uMode.z * uTimer.z; if (bar > 0.01) { vec2 q = P - vec2(uHero.x, uHero.y - uHero.w - 76.0 * uOut.z); float hw = 0.36 * uOut.x, d = sdSeg(q, vec2(-hw, 0.0), vec2(-hw + 2.0 * hw * uTimer.x, 0.0)) - 1.6 * uOut.z, d0 = sdSeg(q, vec2(-hw, 0.0), vec2(hw, 0.0)) - 1.6 * uOut.z; c = mix(c, vec3(0.03, 0.02, 0.04), fill(d0 / uPx) * bar); c += (ROSE * exp(-max(d, 0.0) / (7.0 * uOut.z)) * 0.9 + vec3(2.4, 1.6, 1.9) * fill(d / uPx)) * bar; }
    return c;
}
//@common
/** A running drop: xy place, z radius px, w tail length px. e: randoms, w presence. Drops stop, swell and slip. */
vec4 runner(float i, out vec4 e) {
    vec4 h = hash4(i * 1.9 + 7.0); float speed = mix(0.045, 0.115, h.y), t = uWatch.z * speed + h.x, lap = floor(t), f = fract(t); vec4 r = hash4(i * 0.77 + lap * 13.0);
    float y = f + 0.055 * sin(f * 38.0 + r.x * 9.0) + 0.030 * sin(f * 91.0 + r.y * 9.0), R = mix(4.0, 10.0, r.z * r.z) * uOut.z * (0.75 + 0.35 * smoothstep(0.0, 0.5, f)), x = r.w + 0.012 * sin(f * 21.0 + r.x * 30.0) + 0.006 * sin(f * 57.0);
    e = vec4(r.xyz, smoothstep(0.0, 0.03, f)); return vec4(x * uOut.x, uOut.y * (1.06 - 1.14 * y), R, R * mix(8.0, 20.0, r.y) * smoothstep(0.0, 0.10, f));
}
//@sprites trails count=60 blend=over layer=front
// A wiped streak with beads in it, left by each running drop.
VARY vec2 vQ; VARY vec2 vP; flat VARY vec4 vD; flat VARY vec4 vE;
//@vert
void main() { vec4 e, d = runner(float(gl_InstanceID), e); vec2 c = corner(), q = vec2(c.x * d.z * 0.60, c.y > 0.0 ? d.w : d.z * 0.7); vQ = q / d.z; vP = d.xy + q; vD = d; vE = e; gl_Position = d.w < 2.0 * d.z ? GONE : place(vP); }
//@frag
vec4 sprite() {
    vec2 q = vQ, uv = vP / uOut.xy; float v = q.y / (vD.w / vD.z), w = mix(0.58, 0.28, v); vec2 g = vec2(q.x, q.y * 0.52 + vE.x * 9.0); vec4 h = hash4(floor(g.y) + vE.y * 91.0); vec2 b = vec2(g.x - (h.x - 0.5) * 0.42, (fract(g.y) - 0.5) * 1.9); float r = (0.10 + 0.17 * h.y) * (1.0 - 0.45 * v), l = length(b) / r;
    if (l < 1.0 && h.z < 0.8) { vec2 n = b / r; vec3 k = texture(uBack, uv - n * vec2(0.17, 0.10)).rgb * 1.6 + textureLod(uGlyphs, uv - n * vec2(0.09, 0.05), 2.4).rgb * 0.7; k *= mix(1.1, 0.25, smoothstep(0.4, 1.0, l * l)); k += vec3(0.6, 0.65, 0.8) * smoothstep(0.4, 0.1, length(n - vec2(-0.35, 0.4))) * 0.5; float a = smoothstep(1.0, 0.8, l) * vE.w * smoothstep(1.0, 0.7, v); return vec4(k * a, a); }
    float s = smoothstep(w, w * 0.4, abs(q.x)) * (1.0 - v) * 0.16 * vE.w; return vec4((texture(uBack, uv).rgb * 0.9 + vec3(0.10, 0.09, 0.14) * smoothstep(w * 0.55, w * 0.95, abs(q.x))) * s, s);
}
//@sprites drops count=60 blend=over layer=front
// The drops themselves, over the tubes: each a lens that shows the street upside down.
VARY vec2 vQ; VARY vec2 vP; flat VARY vec4 vD; flat VARY vec4 vE;
//@vert
void main() { vec4 e, d = runner(float(gl_InstanceID), e); vec2 c = corner(), q = vec2(c.x * 1.10, c.y > 0.0 ? 1.45 : -1.10); vQ = q; vP = d.xy + q * d.z; vD = d; vE = e; gl_Position = place(vP); }
//@frag
vec4 sprite() {
    vec2 q = vQ, uv = vP / uOut.xy; float px = 1.0 / vD.z; vec2 e = q; e.x *= 1.0 + 0.20 * smoothstep(0.0, 1.1, q.y); e.y *= q.y > 0.0 ? 0.74 : 1.0; float d = length(e) - 1.0, a = sat(0.5 - d / px) * vE.w; if (a <= 0.0) return vec4(0.0);
    float m = dot(e, e); vec2 n = e * (0.55 + 0.45 * m); vec3 k = texture(uBack, vec2(uv.x - n.x * 0.26, uv.y - n.y * 0.16)).rgb * 1.7 + textureLod(uGlyphs, uv - n * vec2(0.15, 0.085), 2.0).rgb * 0.85;
    k *= mix(1.10, 0.16, smoothstep(0.55, 1.0, m)); k += vec3(0.85, 0.90, 1.0) * smoothstep(0.23, 0.08, length(e - vec2(-0.36, 0.42))) * 0.95 + vec3(0.30, 0.34, 0.45) * smoothstep(0.30, 0.0, abs(length(e - vec2(0.05, 0.10)) - 0.80)) * smoothstep(0.1, -0.7, e.y) * 0.35; return vec4(k * a, a);
}
//@numerals
// A bent glass tube: thick wall, burning gas, the wall behind it lit, clips that hold it. Striking: the gas catches
// from one end, stutters, and settles; the old tube goes dark but stays a moment as grey glass.
vec4 tube(Ink k, vec2 P, float gas, float shown) {
    vec3 col = tubeColour(k.slot); col = mix(col, vec3(1.0, 0.03, 0.02), sat(uMode.z * uTimer.w)); float hw = 0.040, px = uPx / k.cap; float c = (k.d + hw) / hw;             // 0 centre line .. 1 edge
    float body = fill(k.d / px) * shown; float x = k.v; float core = exp(-c * c * 2.3); vec3 g = (col * 2.1 + vec3(0.10, 0.06, 0.10)) * (0.42 + 0.58 * exp(-c * c * 0.8)) + mix(col, vec3(1.0), 0.72) * core * 2.7;
    // Glass: a highlight along the upper left of the tube, dark at the rim.
    vec3 off = vec3(0.055, 0.050, 0.075) * (0.4 + 0.9 * exp(-sq((c - 0.55) * 4.0))) ; vec3 t = mix(off, g, gas); t *= mix(1.0, 0.45, smoothstep(0.80, 1.0, c)); t += vec3(0.9, 0.95, 1.0) * exp(-sq((x + 0.46) * 5.5)) * smoothstep(1.0, 0.7, c) * (0.10 + 0.24 * gas);
    // Halo close by and the lit backing.
    float o = max(k.d, 0.0); vec3 halo = col * (exp(-o * 30.0) * 0.95 + exp(-o * 11.0) * 0.26) * smoothstep(0.24, 0.10, k.d) * gas * shown; return vec4(t * body + halo * (1.0 - body), body);
}
vec4 numeral(vec2 P) {
    Ink n = inkNew(P), o = inkOld(P); float hum = 0.965 + 0.035 * sin(uT.x * 118.0) + 0.03 * (texture(uFbm, vec2(uT.x * 0.31, n.seed)).r - 0.5); hum *= 1.0 + 0.5 * uAlarm.y; float t = n.t, gas = hum;
    if (t < 0.998) { float run = sat((t - 0.26) / 0.34) * 1.08; gas *= smoothstep(run, run - 0.05, n.u) * (0.35 + 0.65 * step(0.42, hash1(floor(t * 34.0) + n.seed * 50.0)) + 0.4 * step(0.72, t)) * step(0.26, t); gas = min(gas, 1.35); }
    // One tube in the sign has always been a little tired.
    if (n.slot == 1) gas *= 1.0 - 0.75 * step(0.985, hash1(floor(uT.x * 14.0))) * step(0.5, fract(uT.x * 0.07));
    vec4 a = tube(n, P, gas, smoothstep(0.10, 0.24, t) ); vec4 r = a; if (changing() && n.t < 0.998 && o.d < 0.24) { float die = (1.0 - smoothstep(0.0, 0.14, o.t)) * step(0.3, hash1(floor(o.t * 60.0))); vec4 b = tube(o, P, die, 1.0 - smoothstep(0.24, 0.42, o.t)); r = vec4(a.rgb + b.rgb * (1.0 - a.a), max(a.a, b.a)); }
    // Clips.
    float cu = abs(fract(n.u * 4.0 + 0.12) - 0.5), clip_ = smoothstep(0.022, 0.016, cu) * fill((n.d - 0.012) / (uPx / n.cap)) * step(n.d, 0.012) * step(0.998, t); r.rgb = mix(r.rgb, vec3(0.02, 0.018, 0.025) + 0.10 * tubeColour(n.slot), clip_ * 0.85); r.a = max(r.a, clip_ * 0.9);
    float d = min(n.d, o.d + step(0.6, o.t)); r.a = max(r.a, exp(-max(d, 0.0) * 9.0) * smoothstep(0.232, 0.05, d) * 0.42); return r;
}
