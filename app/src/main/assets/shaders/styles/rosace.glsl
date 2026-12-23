// Rose Window. A dark nave and one great window. The rose above is itself a clock: sixty small panes for the seconds,
// twelve petals for the hours. Below it the time stands in gold glass among cobalt and ruby, all set in lead. The sun
// goes round outside: colour and angle follow the hour, and the glass throws its light down the wall.
//@hero layout=stack set=pen pen=0.185 thin=0.060 nib=40 condense=1.06 track=0.16 leading=0.12 change=1.0 stagger=0.12 small=0.13 cap=0.37 rise=1.0 label=1.0
//@post exposure=1.05 bloom=0.62 threshold=0.85 knee=0.5 radius=0.72 vignette=0.30 grain=0.022 saturation=1.10 contrast=0.10
//@common
// One tall window: numerals in the lancet, the rose in the head of the arch. xy centre of the rose, z its radius,
// w half the width of the window; px.
vec4 frame_() {
    float land = step(uOut.y, uOut.x), W = uOut.x;
    vec4 p = vec4(uHero.x, uHero.y + uHero.w + 0.16 * uSlot[2].z + 0.395 * W, 0.395 * W, 0.468 * W);
    p.x = mix(p.x, 0.5 * W, 0.65);
    return mix(p, vec4(uHero.x, uHero.y + uHero.w * 0.30, 0.0, uHero.z + 0.40 * uSlot[2].z), land);
}
float bottom_() { return uHero.y - uHero.w - 0.42 * uSlot[2].z; }
/** Signed distance (about) to the window's outline in px, negative inside. */
float outline_(vec2 P, vec4 f) {
    vec2 q = vec2(abs(P.x - f.x), P.y - f.y); float hw = f.w;
    return q.y > 0.0 ? length(q + vec2(0.30 * hw, 0.0)) - 1.30 * hw : max(q.x - hw, bottom_() - P.y);
}
vec3 glassColour(float h) {
    // Cobalt and ruby carry the window; emerald, violet and amber are rare.
    return h < 0.46 ? vec3(0.008, 0.045, 0.50) : h < 0.58 ? vec3(0.55, 0.006, 0.022) : h < 0.76 ? vec3(0.012, 0.14, 0.52) : h < 0.82 ? vec3(0.012, 0.24, 0.12) : h < 0.90 ? vec3(0.17, 0.02, 0.36) : vec3(0.95, 0.40, 0.035);
}
vec3 sunTint() {
    float s = uDay.y; vec3 noon = vec3(1.05, 1.02, 0.96), low = vec3(1.25, 0.78, 0.46), moon = vec3(0.58, 0.66, 0.98);
    vec3 c = s > 0.0 ? mix(low, noon, smoothstep(0.0, 0.55, s)) : mix(low * 0.55, moon, smoothstep(0.0, 0.30, -s));
    return mix(c, vec3(1.6, 1.15, 0.70), uAlarm.y);
}
//@bake shards size=screen scale=0.8 format=rgba8 tile=192
// The mosaic behind the numerals and everywhere in the lancet: r distance to the lead, g piece, b thickness, a streaks.
void main() {
    vec2 p = here() / uOut.x * 11.0;
    vec2 i = floor(p), f = fract(p); float d1 = 9.0; vec2 best = vec2(0.0), bo = vec2(0.0);
    for (int y = -1; y <= 1; y++) for (int x = -1; x <= 1; x++) { vec2 g = vec2(x, y), o = g + 0.5 + (hash2(i + g) - 0.5) * 0.78 - f; float d = dot(o, o); if (d < d1) { d1 = d; best = i + g; bo = o; } }
    float e = 9.0;
    for (int y = -2; y <= 2; y++) for (int x = -2; x <= 2; x++) { vec2 g = vec2(x, y), o = g + 0.5 + (hash2(i + g) - 0.5) * 0.78 - f; vec2 r = o - bo; if (dot(r, r) > 1e-5) e = min(e, dot(0.5 * (bo + o), normalize(r))); }
    float th = fbm(p * 0.9 + hash2(best) * 20.0, 4) * 0.5 + 0.5, a = hash1(best + 9.0) * PI;
    vec2 q = rot(a) * p; float st = fbm(q * vec2(0.6, 5.0) + hash1(best) * 40.0, 4) * 0.5 + 0.5;
    float bub = smoothstep(0.10, 0.03, length(fract(p * 3.0 + hash2(best)) - 0.5) / (0.3 + hash1(floor(p * 3.0 + hash2(best))))) * step(0.72, hash1(floor(p * 3.0 + hash2(best)) + 5.0));
    o = vec4(sat(e * 2.0), hash1(best + 3.0), sat(th + 0.35 * bub), st);
}
//@bake stone size=512x512 format=rg8 mips=1 wrap=repeat
void main() {
    vec2 p = bakeUv() * 8.0; float n = 0.0, a = 0.5, per = 8.0; vec2 q = p;
    for (int i = 0; i < 6; i++) { vec2 c = floor(q), f = fract(q); f = f * f * (3.0 - 2.0 * f); n += a * mix(mix(hash1(mod(c, per)), hash1(mod(c + vec2(1, 0), per)), f.x), mix(hash1(mod(c + vec2(0, 1), per)), hash1(mod(c + vec2(1, 1), per)), f.x), f.y); q *= 2.0; per *= 2.0; a *= 0.55; }
    o = vec4(n, smoothstep(0.75, 0.95, hash1(floor(p * 40.0))), 0.0, 1.0);
}
//@common
struct Pane { float lead; float id; float lit; };
Pane roseAt(vec2 q, float r, float a) {
    // q in units of the radius; r, a polar. Returns the distance to the lead (same unit), a colour number, how lit it is.
    Pane p; p.lead = 0.0; p.id = 0.0; p.lit = 1.0;
    float s = uMode.w * mod(uWatch.x, 60.0) + (1.0 - uMode.w) * uClock.z, h = mod(uClock.x, 12.0);
    float an = a / TAU; an -= floor(an);
    if (r > 0.865) {
        // Sixty panes.
        float k = an * 60.0, id = floor(k), f = abs(fract(k) - 0.5); p.lead = min((0.5 - f) / 60.0 * TAU * r, min(r - 0.875, 0.985 - r));
        float on = step(id + 0.5, s) , now = exp(-max(s - id, 0.0) * 0.6) * step(id, s);
        float left = step(id + 0.5, uTimer.x * 60.0);
        on = mix(on, left, uMode.z * uTimer.z); now *= 1.0 - uMode.z; on = mix(on, 0.55, uMode.y);
        p.id = mod(id, 5.0) < 0.5 ? 0.95 : mod(id, 2.0) < 0.5 ? 0.50 : 0.20; p.lit = mix(0.10, 1.0, on) + 2.4 * now;
    } else if (r > 0.40) {
        // Twelve petals with round heads, small quatrefoils between them.
        float k = an * 12.0, id = floor(k), f = fract(k) - 0.5; vec2 e = r * vec2(sin(f / 12.0 * TAU), cos(f / 12.0 * TAU));
        float w = mix(0.055, 0.165, smoothstep(0.42, 0.70, e.y)); float d = min(w - abs(e.x), e.y - 0.43);
        if (e.y > 0.685) d = 0.165 - length(e - vec2(0.0, 0.685));
        float inner = min(abs(d - 0.045) + (d < 0.045 ? 0.0 : 0.0), d); float core = d - 0.052;
        if (d > 0.0) { p.lead = core > 0.0 ? min(core, 0.05) : min(d, -core); float cur = step(id, h) * step(h, id + 1.0); p.id = core > 0.0 ? (mod(id, 2.0) < 0.5 ? 0.45 : 0.65) : 0.95; p.lit = mix(0.42, 0.85, step(id + 0.5, h)) + cur * 2.2 * (0.8 + 0.2 * sin(uT.z * 1.7)); }
        else {
            float g = fract(k + 0.5) - 0.5; vec2 u = r * vec2(sin(g / 12.0 * TAU), cos(g / 12.0 * TAU)) - vec2(0.0, 0.795); float c = 0.052 - length(u);
            p.lead = c > 0.0 ? c : min(min(-d, -c), min(0.865 - r, r - 0.405)); p.id = c > 0.0 ? 0.80 : 0.10; p.lit = c > 0.0 ? 1.1 : 0.60;
        }
    } else {
        // The eye: six petals round a boss.
        float k = an * 6.0, f = fract(k) - 0.5; vec2 e = r * vec2(sin(f / 6.0 * TAU), cos(f / 6.0 * TAU)); float d = 0.118 - length((e - vec2(0.0, 0.245)) * vec2(1.0, 0.80));
        float b = 0.105 - r; p.lead = b > 0.0 ? b : d > 0.0 ? min(d, -b) : min(min(-d, -b), 0.385 - r); p.id = b > 0.0 ? 0.95 : d > 0.0 ? 0.50 : 0.05; p.lit = b > 0.0 ? 1.7 : 0.95;
    }
    return p;
}
vec2 sunAt() { return vec2(0.5 - 0.42 * cos((uDay.x - 0.25) * TAU), 0.72 + 0.20 * max(uDay.y, 0.0)) * uOut.xy; }
//@back scale=0.125 mips=1
// What comes through the glass, colours only: the wall below catches it.
vec4 back(vec2 P) {
    vec4 f = frame_(); float w = outline_(P, f);
    if (w > 0.0) return vec4(0.0);
    vec2 q = (P - f.xy) / max(f.z, 1.0); float r = length(q);
    vec4 sh = textureLod(b_shards, P / uOut.xy, 0.0);
    vec3 c = glassColour(sh.g * 0.86) * 0.9;
    if (f.z > 1.0 && r < 0.99) { Pane p = roseAt(q, r, atan(q.x, q.y)); c = glassColour(p.id) * min(p.lit, 2.0); }
    vec4 g = textureLod(uGlyphs, P / uOut.xy, 1.0); c = c * (1.0 - g.a) + g.rgb * 0.22;
    return vec4(c * sunTint(), 1.0);
}
//@main
vec3 stoneAt(vec2 P) { vec2 t = texture(b_stone, P / uOut.z / 210.0).rg; float j = texture(b_stone, P / uOut.z / 900.0 + 0.3).r; return vec3(0.078, 0.068, 0.064) * (0.25 + 1.1 * t.r) * (0.6 + 0.8 * j) * (1.0 - 0.3 * t.g); }
float joints(vec2 P) {
    // Ashlar courses.
    vec2 b = P / uOut.z / vec2(118.0, 62.0); b.x += 0.5 * mod(floor(b.y), 2.0); vec2 f = abs(fract(b) - 0.5); return smoothstep(0.0, 0.035, min((0.5 - f.x) * 1.9, 0.5 - f.y));
}
vec3 world(vec2 P) {
    vec4 f = frame_(); vec2 par = uTilt.xy * uOut.z * 3.0;
    vec2 q = (P - f.xy + par) / max(f.z, 1.0); float r = f.z > 1.0 ? length(q) : 9.0, a = atan(q.x, q.y), px = uPx / max(f.z, 1.0), cap = uSlot[2].z;
    vec4 sh = texture(b_shards, (P + par) / uOut.xy);
    vec3 sun = sunTint(); vec2 sp = sunAt(); float day = 0.70 + 0.30 * smoothstep(-0.15, 0.35, uDay.y) + 1.1 * uAlarm.y;
    float glow = 0.42 + 1.20 * exp(-dot(P - sp, P - sp) / sq(0.60 * uOut.x)) + 0.6 * (texture(uFbm, P / uOut.y * 0.35 + uT.z * 0.004).r - 0.5);
    float win = outline_(P, f), bot = bottom_();
    // ---- wall and the window's light on it ----
    vec3 stone = stoneAt(P) * mix(0.45, 1.0, joints(P)), c = stone * 0.11;
    float fall = bot - P.y;
    if (fall > 0.0) {
        float lean = (sp.x - 0.5 * uOut.x) / uOut.x * 0.9;
        vec2 s = vec2(P.x + lean * fall, bot + 0.10 * cap + fall * 1.55); float lod = 2.0 + 1.3 * smoothstep(0.0, 0.25 * uOut.y, fall); vec3 l = (textureLod(uBack, s / uOut.xy, lod).rgb + textureLod(uBack, (s + vec2(0.05, 0.02) * uOut.x) / uOut.xy, lod + 0.7).rgb) * 0.5;
        l *= step(0.0, uOut.y - s.y);
        c += stone * l * 9.0 * day * exp(-fall / (0.22 * uOut.y));
    }
    // ---- the carved frame ----
    float w1 = win / (0.030 * uOut.x);
    if (w1 > 0.0 && w1 < 1.0) { float t = w1; vec2 n = normalize(vec2(P.x - f.x, max(P.y - f.y, 0.0) + 1.0)); c = stoneAt(P) * (0.30 + 1.1 * sq(sin(t * PI)) * (0.45 + 0.55 * dot(n, normalize(vec2(-0.55, 0.83))) * cos(t * PI))); c += stoneAt(P) * texture(uBack, (P - n * 0.05 * uOut.x) / uOut.xy).rgb * 6.0 * (1.0 - t) * day; }
    vec3 lead = vec3(0.007, 0.007, 0.009);
    if (win < 0.0) {
        float m = -win; vec3 k; float cell, B = 0.040 * uOut.x;
        if (m < B && P.y < f.y) {
            // A border of small squares down the sides and along the foot.
            bool foot = P.y - bot < m + 0.5; float u = (foot ? P.x - f.x : P.y - bot) / B, id = floor(u);
            k = glassColour(mod(id, 3.0) < 0.5 ? 0.95 : mod(id, 3.0) < 1.5 ? 0.50 : 0.10); cell = min(min((0.5 - abs(fract(u) - 0.5)) * B, m), B - m) / uPx - 1.2;
        } else { k = glassColour(sh.g * 0.86); cell = (sh.r - 0.055) * 0.045 * uOut.x / uPx; cell = min(cell, (P.y < f.y ? m - B : m) / uPx - 1.2); }
        vec3 g = k * (0.40 + 0.75 * sh.b) * (0.70 + 0.55 * sh.a) * sun * glow * day * 0.80;
        c = mix(lead, g * mix(0.5, 1.0, smoothstep(0.0, 7.0, cell)), sat(cell + 0.5));
        c *= mix(0.22, 1.0, sat((abs(P.y - uHero.y) - 0.010 * cap) / uPx));
        // ---- the rose ----
        if (r < 1.0) {
            Pane p = roseAt(q, r, a); vec3 gc = glassColour(p.id);
            vec3 g2 = gc * (0.55 + 0.75 * sh.b) * (0.75 + 0.45 * sh.a) * sun * (0.55 + 0.6 * glow) * day * p.lit * 1.3 + gc * p.lit * 0.9 * uAlarm.y;
            float l = p.lead - 0.0085; c = mix(lead + vec3(0.055) * smoothstep(0.006, 0.0, abs(l + 0.005)) * sat(q.y * 0.6 + 0.4), g2 * mix(0.5, 1.0, smoothstep(0.0, 0.03, l)), fill(-l / px));
        } else if (r < 1.035) c = mix(lead, stoneAt(P) * (0.35 + 0.9 * dot(normalize(q), vec2(-0.5, 0.86)) * sin((r - 1.0) / 0.035 * PI)), 0.9);
    }
    // ---- shafts of light standing in the air ----
    vec2 d = normalize(vec2(uOut.x * 0.5 - sp.x, -uOut.y * 0.50)), o = P - vec2(f.x, f.y); float across = dot(o, vec2(-d.y, d.x)) / (0.45 * uOut.x), along = dot(o, d) / uOut.y;
    float beam = smoothstep(1.05, 0.3, abs(across)) * smoothstep(-0.02, 0.22, along) * exp(-along * 2.2);
    float str = texture(uFbm, vec2(across * 0.20, 0.13 + uT.z * 0.0022)).r * 0.7 + texture(uFbm, vec2(across * 0.50, along * 0.10 - uT.z * 0.004)).g * 0.5;
    c += mix(vec3(0.05, 0.08, 0.20), vec3(0.22, 0.12, 0.05), 0.5 + 0.5 * sin(across * 5.0)) * sun * beam * pow(sat(str * 1.7 - 0.50), 1.5) * 0.85 * day;
    // A touch makes the glass ring.
    float wv = length(P - uPulse.xy) / unitPx() - uPulse.z * 1.3; c *= 1.0 + 0.9 * exp(-wv * wv * 60.0) * exp(-uPulse.z * 2.2) * uPulse.w;
    return c;
}
//@numerals
// Gold glass cut to the figures, in a double line of lead. A change melts the gold from piece to piece.
vec4 numeral(vec2 P) {
    Ink n = inkNew(P); float cap = n.cap, px = uPx / cap;
    vec4 sh = texture(b_shards, P / uOut.xy);
    // Pieces change colour one after the other rather than all at once.
    float lag = sh.g * 0.55, tn = sat((n.t - lag) / 0.45), to = sat((inkOld(P).t - lag) / 0.45);
    float dn = n.d, dO = dOld(P);
    float d = mix(dO < 0.5 ? dO : dn + 0.0, dn, step(0.5, tn)); if (n.t > 0.998) d = dn;
    float flash = (1.0 - abs(tn * 2.0 - 1.0)) * step(n.t, 0.998);
    float in_ = fill((d + 0.012) / px), lead = fill((abs(d) - 0.013) / px);
    float cells = sat((sh.r - 0.040) * 0.045 * uOut.x / uPx + 0.5);
    float sunny = 0.75 + 0.6 * exp(-dot(P - vec2(0.42, 0.74) * uOut.xy, P - vec2(0.42, 0.74) * uOut.xy) / sq(0.55 * uOut.x));
    vec3 gold = mix(vec3(1.0, 0.36, 0.020), vec3(1.0, 0.74, 0.22), sh.b * 0.7 + 0.45 * sh.a - 0.12);
    gold = mix(gold, vec3(1.0, 0.07, 0.02), sat(uMode.z * uTimer.w));
    vec3 g = gold * (0.75 + 0.75 * sh.b) * sunny * mix(vec3(1.0), sunTint(), 0.55) * (2.1 + 1.4 * uAlarm.y + 2.5 * flash);
    g += gold * smoothstep(0.05, 0.0, -d) * 0.10;
    vec3 c = mix(vec3(0.010), g, cells);
    vec3 le = vec3(0.012, 0.012, 0.014) + vec3(0.10, 0.10, 0.11) * smoothstep(0.006, 0.0, abs(d + 0.004)) * 0.6;
    float a = max(in_, lead);
    // A quiet, darker ground right round the figure.
    float halo = smoothstep(0.20, 0.0, d) * 0.72;
    vec3 col = mix(c, le, lead) * a;
    return vec4(col, max(a, halo * (1.0 - a) + a));
}
