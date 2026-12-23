// Departures. A wall of split flaps in an empty terminal, morning light from a tall window on the left. The big flaps
// carry the time; small ones the date, the place and what is next (styles/Sims.kt, Board); one row counts the seconds.
//@hero layout=stack set=font family=sans-serif-condensed weight=700 condense=1.06 track=0.42 leading=0.44 change=0.85 stagger=0.13 small=0.001 cap=0.34 rise=0.36 fill=0.98 labels=0 chars=1 tabular=1
//@post exposure=1.0 bloom=0.22 threshold=0.9 knee=0.4 radius=0.7 vignette=0.34 grain=0.020 saturation=1.0 contrast=0.10
//@common
const vec3 CREAM = vec3(0.86, 0.82, 0.71);
const vec3 YELLOW = vec3(0.95, 0.50, 0.018);
// One flap pair. q: -1..1 across the pair, p px size half extents; returns shaded plastic, `half` 1 upper 0 lower.
float flapShape(vec2 d, vec2 h, float r) { return sdRound(d, h, r); }
vec3 plastic(vec2 q, float upper, vec2 P, float tint) {
    // Upper leaves lean towards the light, lower ones away; both catch the window.
    vec2 uv = P / uOut.xy;
    float win = smoothstep(1.35, 0.0, length((uv - vec2(-0.10 + uTilt.x * 0.10, 0.92 + uTilt.y * 0.08)) * vec2(0.9, 1.15)));
    float base = mix(0.0085, 0.0135, upper) + 0.0042 * q.y;
    float sheen = pow(sat(1.0 - abs(q.y - mix(-0.55, 0.62, upper)) * 0.9), 3.0) * mix(0.006, 0.013, upper);
    return vec3(1.0, 1.01, 1.04) * (base * (0.55 + 1.9 * win) + sheen * (0.3 + 1.7 * win)) + tint * YELLOW * (0.55 + 0.5 * win) * mix(0.74, 1.0, upper);
}
vec2 cellPx() { vec2 c = vec2(uOut.x / mix(12.0, 26.0, step(uOut.y, uOut.x))); c.y *= 1.46; return c; }
/** A leaf pair at rest, without letters: f -1..1 in its cell; stain, scuff: grime. */
vec3 rest(vec2 f, vec2 P, float px, vec2 wall, float lit) {
    vec2 hw = cellPx() * 0.5, hs = vec2(0.90, 0.93); float upper = step(0.0, f.y), aa = 1.0 / hw.x * px, body = sdRound(f * hw, hs * hw, 0.10 * hw.x);
    vec3 c = vec3(0.0022, 0.0022, 0.0025) * (1.0 + 2.0 * smoothstep(0.96, 1.0, abs(f.x))), leaf = plastic(f, upper, P, lit * 0.85); float gap = smoothstep(aa * 1.5 + 0.018, 0.010, abs(f.y)); leaf *= 1.0 - 0.88 * gap; leaf += 0.014 * smoothstep(aa * 1.2, 0.0, abs(f.y + 0.040)) * (0.5 - 0.5 * gap);
    float axle = sdRound(vec2(abs(f.x) - 0.93, f.y) * hw, vec2(0.055, 0.13) * hw, 1.0); leaf = mix(leaf, vec3(0.030, 0.030, 0.033), fill(axle / px)); leaf *= 1.0 - 0.22 * wall.x; leaf += 0.004 * wall.y; leaf += vec3(0.030, 0.031, 0.034) * smoothstep(aa * 2.2, 0.0, abs(body / hw.x + 0.02)) * smoothstep(0.2, 0.9, f.y); return mix(c, leaf, fill(body / px));
}
vec2 inCell(vec2 P, out vec2 id) { vec2 g = vec2(P.x, uOut.y - P.y) / cellPx(); id = floor(g); vec2 f = fract(g) * 2.0 - 1.0; f.y = -f.y; return f; }
//@bake wall size=screen scale=0.5 format=rg8
// Grime and scratches: r stains, g fine scuffs.
void main() {
    vec2 p = here() / uOut.z;
    float s = fbm(p * 0.010, 5) * 0.8 + 0.5, f = 0.0;
    for (float i = 0.0; i < 26.0; i++) { vec4 h = hash4(i * 3.7 + 1.0); vec2 a = h.xy * uOut.xy / uOut.z, d = normalize(h.zw - 0.5) * (8.0 + 40.0 * h.x); f = max(f, smoothstep(0.5, 0.0, sdSeg(p, a, a + d)) * h.z); }
    o = vec4(sat(s), sat(f * 0.7 + 0.5 * smoothstep(0.62, 1.0, hash1(floor(p * 1.5)))), 0.0, 1.0);
}
//@bake still size=screen scale=1 format=rgb10
// The whole wall at rest (square root of the light, times four).
void main() { vec2 P = here(), id, f = inCell(P, id); o = vec4(sqrt(rest(f, P, uPx, texture(b_wall, P / uOut.xy).rg, 0.0) * 4.0), 1.0); }
//@main
vec4 letterAt(int row, int col) {
    int i = row * 12 + col; vec4 v = uAct[i / 2];
    return (i & 1) == 0 ? vec4(mod(v.x, 64.0), floor(v.x / 64.0), v.y, 0.0) : vec4(mod(v.z, 64.0), floor(v.z / 64.0), v.w, 0.0);
}
float letter(float code, vec2 q, float px) {
    // q -1..1 in the cell, y up
    if (code < 0.5) return 0.0;
    vec2 c = vec2(mod(code, 8.0), floor(code / 8.0)), u = (c + 0.5 + vec2(q.x, -q.y) * vec2(0.40, 0.47)) / 8.0;
    return smoothstep(0.30, 0.70, textureLod(uChars, u, px).r);
}
vec3 world(vec2 P) {
    // The wall's cells line up with the screen; twelve across in portrait.
    float land = step(uOut.y, uOut.x), cols = mix(12.0, 26.0, land); vec2 cell = cellPx(), Q = P + uTilt.xy * uOut.z * 1.5, id, f = inCell(Q, id);
    vec3 c = texture(b_still, Q / uOut.xy).rgb; c *= c * 0.25;
    // Which row says what: text above and below the big flaps.
    float heroTop = floor((uOut.y - uHero.y - uHero.w * 1.08) / cell.y), heroBot = ceil((uOut.y - uHero.y + uHero.w * 1.08) / cell.y), secRow = heroBot + 2.0;
    int row = id.y == heroTop - 1.0 ? 0 : id.y == heroBot ? 1 : id.y == heroBot + 1.0 ? 2 : -1; float at = id.x - (land > 0.5 ? 1.0 : 0.0);
    vec4 L = vec4(0.0, 0.0, 1.0, 0.0); if (row >= 0 && at >= 0.0 && at < 12.0) L = letterAt(row, int(at));
    // Blank flaps flutter now and then; a wave runs over the wall every minute and on every event.
    float t = L.z;
    if (row < 0) {
        float seed = hash1(id + 3.0), beat = floor(uT.z * 0.5) + seed * 31.0; vec2 m = (id + 0.5) * cell;
        float wave = uBeat.y - length(m - vec2(uHero.x, uOut.y - uHero.y)) / uOut.x * 0.55 - seed * 0.10; if (wave > 0.0 && wave < 0.42) t = wave / 0.42;
        if (uPulse.w > 0.25) { float pw = uPulse.z - length(m - vec2(uPulse.x, uOut.y - uPulse.y)) / uOut.x * 0.7 - seed * 0.08; if (pw > 0.0 && pw < 0.42) t = min(t, pw / 0.42); }
        if (hash1(vec2(beat, seed * 91.0)) > 0.985) t = min(t, fract(uT.z * 0.5) * 2.4);
    }
    // Yellow leaves count: seconds on the clock, what is left on the timer.
    bool free = mod(uAct[18].x, 64.0) < 0.5; float lit = 0.0; if (id.y == secRow && uMode.y < 0.5 && free) lit = step(id.x + 0.5, (uMode.x * uClock.z / 60.0 + uMode.z * uTimer.x + uMode.w * fract(uWatch.x / 60.0)) * cols);
    if (uAlarm.y > 0.0) lit = max(lit, step(0.5, fract((id.x + id.y) * 0.5 + floor(uT.x * 2.0) * 0.5)) * step(abs(id.y - (free ? secRow : mod(uAct[6].x, 64.0) < 0.5 ? heroBot : -9.0)), 0.5)); // under the figures, where no words stand
    if (lit > 0.0 || t < 1.0 || L.x > 0.5 || L.y > 0.5) {
        vec2 hs = vec2(0.90, 0.93), wall = texture(b_wall, Q / uOut.xy).rg; float upper = step(0.0, f.y), lod = clamp(log2(uPx * 72.0 / cell.x * 0.8), 0.0, 4.0), in_ = fill(sdRound(f * cell * 0.5, hs * cell * 0.5, 0.05 * cell.x) / uPx);
        // Still leaves: above the new one, below the old one until the flap lands.
        vec3 ink = mix(CREAM, vec3(0.02), lit), leaf = rest(f, P, uPx, wall, lit); float code = upper > 0.5 ? L.x : (t < 1.0 ? L.y : L.x), cut = smoothstep(0.010, 0.035, abs(f.y)); leaf = mix(leaf, ink * mix(0.70, 0.92, upper), letter(code, f / hs, lod) * cut);
        if (t < 1.0) {
            float k = cos(t * PI), reach = abs(k); leaf *= upper > 0.5 ? 1.0 : mix(1.0, 0.35 + 0.65 * sat(t * 1.2 - 0.2), smoothstep(1.0, 0.2, reach + step(k, 0.0)));
            // The moving leaf: first the old upper half, then its back with the new lower half.
            bool inFlap = k > 0.0 ? f.y >= 0.0 && f.y < hs.y * reach : f.y <= 0.0 && -f.y < hs.y * reach;
            if (inFlap) { vec2 q = vec2(f.x, f.y / max(reach, 0.02)); leaf = mix(leaf, mix(plastic(q, step(0.0, k), P, lit * 0.85) * mix(1.7, 0.7, sat(t * 1.3)), ink * mix(1.0, 0.7, t), letter(k > 0.0 ? L.y : L.x, q / hs, lod + 0.6)), in_ * cut); }
        }
        c = leaf;
    }
    // The big flaps stand proud of the wall and shade it.
    float m = min(uHero.z, uHero.w), sh = sdRound(P - uHero.xy + vec2(-6.0, 8.4) * uOut.z, uHero.zw + vec2(0.30, 0.20) * m, 10.0 * uOut.z) / (30.0 * uOut.z); c *= mix(0.30, 1.0, smoothstep(-0.4, 1.0, sh));
    // Window bars of light, very slowly across the wall.
    vec2 b = rot(0.42) * (P / uOut.y); c *= 1.0 + 0.55 * sat(0.35 + 0.65 * uDay.y) * smoothstep(0.10, 0.16, abs(fract(b.x * 1.35 + uT.z * 0.0012) - 0.5)) * smoothstep(0.1, 1.0, P.y / uOut.y);
    return c * mix(1.0, 1.6, uAlarm.y * (0.5 + 0.5 * sin(uT.x * TAU)));
}
//@numerals reach=9.0
// Heavy leaves, twice as thick as the small ones. A change runs through a few figures before it lands.
vec4 numeral(vec2 P) {
    vec4 r = vec4(0.0); int i = -1; for (int k = 0; k < 10; k++) { vec4 s = uSlot[k]; if (uSlotB[k].x < -0.5 || uSlotB[k].x > 9.5 || s.z < 1.0) continue; vec2 e = abs(P - s.xy) - vec2(0.46, 0.68) * s.z; if (max(e.x, e.y) < 0.0) { i = k; break; } }
    if (i < 0) return r; { vec4 s = uSlot[i], b = uSlotB[i];
        float cap = s.z; bool small = i >= 8;
        vec2 h = vec2(small ? 0.44 : 0.435, small ? 0.66 : 0.64) * cap, d = P - s.xy;
        float body = sdRound(d, h, 0.055 * cap), cover = fill(body / uPx) * b.z;
        if (cover <= 0.0) return r;
        // Several leaves fall one after the other.
        float n = small ? 1.0 : 3.0, tt = s.w >= 0.999 ? n : s.w * n, k = min(floor(tt), n - 1.0), t = tt - k;
        int gNew = int(b.x), gOld = b.y < -0.5 ? 0 : int(b.y);
        int from = k < 0.5 ? gOld : int(mod(float(gNew) + n - k + 7.0 * b.w, 10.0)), to = k > n - 1.5 ? gNew : int(mod(float(gNew) + n - k - 1.0 + 7.0 * b.w, 10.0));
        if (s.w >= 0.999) { t = 1.0; from = gNew; to = gNew; }
        t = t * t * (1.6 - 0.6 * t);                              // gravity
        vec2 q = d / h, p = d / cap; float upper = step(0.0, q.y), px = uPx / cap;
        int g = upper > 0.5 ? to : (t < 1.0 ? from : to);
        vec3 leaf = plastic(q, upper, P, 0.0) * 1.5;
        float a = fill(glyphD(g, p) / px);
        vec3 paint = CREAM * (upper > 0.5 ? 1.02 : 0.80);
        if (small) paint = YELLOW * 1.1;
        paint = mix(paint, YELLOW * 1.35, sat(uMode.z * uTimer.w * 1.5));
        leaf = mix(leaf, paint, a);
        if (t < 1.0) {
            float ca = cos(t * PI), reach = abs(ca);
            // The falling leaf throws its shadow on the one below.
            leaf *= upper > 0.5 ? mix(0.55, 1.0, sat(t * 2.0)) : mix(1.0, 0.45, smoothstep(0.0, 0.5, t) * step(-q.y, 1.0));
            // Slight perspective: the leaf looks wider where it leans towards us.
            float lean = sin(t * PI), wide = 1.0 + 0.055 * lean * abs(q.y) / max(reach, 0.05);
            bool inF = ca > 0.0 ? (q.y >= 0.0 && q.y <= reach) : (q.y <= 0.0 && -q.y <= reach);
            if (inF && abs(q.x) <= wide) {
                vec2 e = vec2(p.x / wide, p.y / max(reach, 0.02));
                vec3 m = plastic(vec2(q.x, q.y / max(reach, 0.02)), step(0.0, ca), P, 0.0) * 1.5 * (ca > 0.0 ? 1.0 + 1.4 * lean : 0.55 + 0.45 * reach);
                m = mix(m, paint * (ca > 0.0 ? 1.0 - 0.35 * lean : 0.55 + 0.45 * reach), fill(glyphD(ca > 0.0 ? from : to, e) / (px * mix(1.0, 3.0, lean))));
                leaf = m;
            }
        }
        float split = abs(d.y) / uPx, ln = 0.010 * cap / uPx;
        leaf *= mix(0.06, 1.0, smoothstep(ln * 0.6, ln * 0.6 + 1.2, split));
        leaf += 0.028 * smoothstep(1.4, 0.0, abs(d.y / uPx + ln * 0.6 + 1.6));
        // Brass axle ends.
        vec2 ax = vec2(abs(d.x) - h.x + 0.012 * cap, d.y);
        float pin = sdRound(ax, vec2(0.022, 0.075) * cap, 0.010 * cap);
        vec3 brass = vec3(0.42, 0.28, 0.10) * (0.12 + 0.85 * sat(0.5 + ax.y / (0.15 * cap)));
        leaf = mix(leaf, small ? vec3(0.03) : brass, fill(pin / uPx));
        // Rim light above, dark below.
        leaf += vec3(0.055) * smoothstep(2.6, 0.0, abs(body / uPx + 1.5)) * smoothstep(0.1, 0.9, q.y);
        r = vec4(leaf * cover, cover);
    }
    return r;
}
