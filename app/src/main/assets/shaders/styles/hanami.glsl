// Yozakura. Cherry trees by night, paper lanterns, a pond. The numerals are petals, hundreds to a figure, resting on the
// air; when a figure changes the wind takes them and brings new ones.
//@hero layout=stack set=geo pen=0.175 condense=1.10 track=0.15 leading=0.14 change=2.2 stagger=0.22 small=0.16 cap=0.40 rise=0.42 label=1.0
//@post exposure=1.05 bloom=0.55 threshold=0.95 knee=0.5 radius=0.72 vignette=0.32 grain=0.020 saturation=1.06 contrast=0.08
//@common
float pondY() { return uOut.y * mix(0.215, 0.12, step(uOut.y, uOut.x)); }
vec3 skyAt(vec2 P) {
    float y = P.y / uOut.y; float dusk = smoothstep(17.0, 18.5, uClock.x) * (1.0 - smoothstep(19.0, 21.5, uClock.x));
    vec3 c = mix(vec3(0.105, 0.040, 0.115), vec3(0.020, 0.016, 0.062), smoothstep(0.18, 0.62, y)); c = mix(c, vec3(0.0075, 0.0085, 0.034), smoothstep(0.50, 1.0, y));
    c += vec3(0.30, 0.09, 0.06) * dusk * exp(-sq((y - 0.24) * 4.5));
    c += vec3(0.42, 0.20, 0.10) * uAlarm.y * exp(-sq((y - 0.22) * 2.6));
    return c;
}
vec2 moonAt() { return vec2(0.30, 0.880) * uOut.xy + uTilt.xy * uOut.z * 4.0; }
// Lanterns on a string: centre px and radius px.
vec3 lantern(float i) {
    float land = step(uOut.y, uOut.x), t = (i + 0.5) / 6.0; vec2 p = vec2(t * 1.16 - 0.08, 0.0);
    p.y = mix(0.905, 0.90, land) - 0.055 * sin(PI * (t * 0.92 + 0.10)) * mix(1.0, 1.6, land) - 0.03 * t;
    vec2 P = p * uOut.xy; float sway = sin(uT.z * 0.7 + i * 1.9) * 0.05; P.x += sway * 40.0 * uOut.z; return vec3(P + uTilt.xy * uOut.z * 9.0, (15.0 + 4.0 * fract(i * 0.61)) * uOut.z);
}
//@bake tree size=screen scale=0.9 format=rgba8 tile=192
// Branches and clusters in bloom, reaching in from both upper corners: rgb blossom light (sqrt), a coverage.
float limb(vec2 p, vec2 a, vec2 b, float ra, float rb) { vec2 pa = p - a, ba = b - a; float h = sat(dot(pa, ba) / dot(ba, ba)); return length(pa - ba * h + vec2(0.0, 0.010 * sin(h * 9.0 + a.x * 20.0))) - mix(ra, rb, h); }
vec4 flower(vec2 q, float r, float rnd) {
    // One blossom, five notched petals, seen a little from the side.
    q = rot(rnd * TAU) * q; q.y *= 1.0 + 0.55 * fract(rnd * 7.0); float l = length(q) / r; if (l > 1.05) return vec4(0.0);
    float a = atan(q.y, q.x) / TAU * 5.0, f = fract(a) - 0.5, e = 0.80 + 0.20 * cos(f * TAU) - 0.10 * smoothstep(0.10, 0.0, abs(f));
    float c = smoothstep(e, e - 0.09, l), vein = 0.90 + 0.10 * cos(f * 40.0) * l;
    vec3 k = mix(vec3(0.95, 0.40, 0.55), vec3(1.0, 0.86, 0.91), smoothstep(0.05, 0.75, l)) * vein * (0.80 + 0.25 * cos(f * TAU));
    float st = smoothstep(0.035, 0.0, abs(fract(a * 2.0) - 0.5) * 0.12) * smoothstep(0.42, 0.10, l); k = mix(k, vec3(1.0, 0.72, 0.30), st * 0.8);
    return vec4(k, c);
}
void main() {
    vec2 P = here(); float W = uOut.x, H = uOut.y; vec2 p = P / W; float h = H / W; vec4 c = vec4(0.0);
    // two boughs
    vec2 A[8]; A[0] = vec2(1.10, h * 0.985); A[1] = vec2(0.82, h * 0.945); A[2] = vec2(0.58, h * 0.955); A[3] = vec2(0.34, h * 0.915); A[4] = vec2(-0.08, h * 0.80); A[5] = vec2(0.10, h * 0.815); A[6] = vec2(0.20, h * 0.775); A[7] = vec2(0.27, h * 0.70);
    float d = 9.0; for (int i = 0; i < 7; i++) { if (i == 3) continue; d = min(d, limb(p, A[i], A[i + 1], i < 3 ? 0.013 - 0.0032 * float(i) : 0.010 - 0.0022 * float(i - 4), i < 3 ? 0.010 - 0.0030 * float(i) : 0.008 - 0.0022 * float(i - 4))); }
    for (float i = 0.0; i < 9.0; i++) { vec4 r = hash4(i + 21.0); int s = int(mod(i, 3.0)) + (i > 5.0 ? 4 : 0); vec2 a = mix(A[s], A[s + 1], r.x), b = a + vec2((r.y - 0.5) * 0.24, -0.05 - 0.11 * r.z); d = min(d, limb(p, a, b, 0.0042, 0.0012)); }
    float px = 1.0 / W; vec3 bark = vec3(0.055, 0.030, 0.040) * (0.6 + 0.8 * vnoise(p * vec2(60.0, 160.0))); float ba = smoothstep(px, -px, d); c = vec4(bark, ba);
    // Blossoms crowd where the wood is.
    for (int layer = 0; layer < 3; layer++) {
        float fl = float(layer), sc = 15.0 + 5.0 * fl; vec2 g = p * sc + fl * 3.7, id = floor(g), f = fract(g);
        for (int y = -1; y <= 1; y++) for (int x = -1; x <= 1; x++) {
            vec2 o = vec2(x, y), n = id + o; vec4 r = hash4(dot(n, vec2(1.0, 131.0)) + fl * 501.0); vec2 at = (n + 0.15 + 0.7 * r.xy - fl * 3.7) / sc;
            float near = 9.0; for (int i = 0; i < 7; i++) { if (i == 3) continue; near = min(near, limb(at, A[i], A[i + 1], 0.0, 0.0)); }
            float crowd = smoothstep(0.125, 0.01, near + 0.05 * gnoise(at * 9.0)); if (r.z > crowd * 0.95) continue;
            vec4 b = flower(p - at, (0.024 + 0.020 * r.w) * (1.0 - 0.12 * fl), r.w); float shade = mix(0.42, 1.0, fl / 2.0) * (0.72 + 0.45 * r.x);
            b.rgb *= shade; c.rgb = mix(c.rgb, b.rgb, b.a); c.a = max(c.a, b.a);
        }
    }
    o = vec4(sqrt(sat(c.rgb)) * step(0.001, c.a), c.a);
}
//@back scale=0.25 alpha=1
// Sky, glow, far trees; a = how much lantern light falls here. Below the shore: the lanterns' long reflections.
vec4 back(vec2 P) {
    float shore = pondY(); if (P.y < shore) { float d = (shore - P.y) / shore, n = 0.05 + 0.24 * smoothstep(0.3, 0.75, texture(uFbm, vec2(P.x / uOut.x * 0.7, d * 5.0 - uT.z * 0.02)).r); vec3 r = vec3(0.0); for (float i = 0.0; i < 6.0; i++) { vec3 l = lantern(i); float x = (P.x - l.x) / l.z; r += vec3(1.0, 0.34, 0.12) * exp(-x * x * 0.42) * mix(1.0, step(i + 0.5, uTimer.x * 6.0 + 0.5), uMode.z * uTimer.z); } return vec4(r * n * exp(-d * 1.4), 0.0); }
    vec3 c = skyAt(P); vec2 m = P - moonAt(); float U = unitPx();
    c += vec3(0.62, 0.55, 0.72) * (0.16 * exp(-length(m) / (0.20 * U)) + 0.055 * exp(-length(m) / (0.75 * U)));
    // Thin cloud across the moon.
    float cl = texture(uFbm, vec2(P.x / uOut.x * 0.30 - uT.z * 0.0022, P.y / uOut.y * 1.15)).r; c += vec3(0.10, 0.075, 0.14) * smoothstep(0.50, 0.75, cl) * smoothstep(0.45, 0.85, P.y / uOut.y);
    // Far trees in bloom, out of focus, lit from below by the lanterns' reflection.
    float py = pondY(), y = (P.y - py) / uOut.y, hill = 0.075 + 0.055 * texture(uFbm, vec2(P.x / uOut.x * 0.22, 0.3)).r + 0.05 * texture(uFbm, vec2(P.x / uOut.x * 0.9, 0.7)).g;
    float t = smoothstep(hill + 0.022, hill - 0.012, y) * step(0.0, y); vec3 puff = mix(vec3(0.055, 0.020, 0.062), vec3(0.34, 0.12, 0.22), smoothstep(0.36, 0.70, texture(uFbm, P / uOut.x * 0.75).r) * smoothstep(0.0, 0.10, y)); c = mix(c, puff, t);
    float warm = 0.0;
    for (float i = 0.0; i < 6.0; i++) { vec3 l = lantern(i); float d = length(P - l.xy) / U; warm += 0.05 / (0.05 + d * d * 5.0); float on = mix(1.0, step(i + 0.5, uTimer.x * 6.0 + 0.5), uMode.z * uTimer.z) * (0.85 + 0.15 * sin(uT.z * 1.3 + i * 2.0)) * (1.0 + 1.5 * uAlarm.y); c += vec3(1.0, 0.33, 0.12) * on * (0.060 / (0.06 + d * d * 6.0) - 0.004) * 0.55 * smoothstep(1.6, 0.0, d); }
    return vec4(max(c, 0.0), warm);
}
//@main
vec3 scene(vec2 P, float sharp) {
    vec2 uv = P / uOut.xy; vec3 c = texture(uBack, uv).rgb;
    vec2 m = (P - moonAt()) / (0.115 * unitPx()); float ml = length(m); vec3 mc = vec3(0.98, 0.93, 0.90) * (0.86 + 0.28 * (texture(uFbm, m * 0.10 + 0.2).r - 0.5) * 2.0);
    c = mix(c, mc, fill((ml - 1.0) * 0.115 * unitPx() / uPx) * (1.0 - 0.35 * smoothstep(0.52, 0.72, texture(uFbm, vec2(uv.x * 0.30 - uT.z * 0.0022, uv.y * 1.15)).r)));
    // Stars.
    vec2 g = P / uOut.z / 17.0, id = floor(g); vec4 h = hash4(dot(id, vec2(1.0, 91.0))); if (h.x < 0.16) { float d = length(fract(g) - 0.2 - 0.6 * h.yz) * 17.0 * uOut.z / uPx; c += vec3(0.8, 0.85, 1.0) * exp(-d * d * 0.8) * h.w * h.w * smoothstep(0.40, 0.8, uv.y) * (0.6 + 0.4 * sin(uT.z * 2.0 * h.y + h.z * 40.0)); }
    return c;
}
vec3 world(vec2 P) {
    float py = pondY(); vec3 c;
    if (P.y > py) {
        c = scene(P, 1.0);
        float sway = sin(uT.z * 0.55 + P.y / uOut.y * 5.0) * 0.0016 + sin(uT.z * 1.3 + P.x / uOut.x * 9.0) * 0.0006;
        vec4 t = texture(b_tree, P / uOut.xy + vec2(sway, 0.0) + uTilt.xy * vec2(-0.010, -0.005)); vec3 k = t.rgb * t.rgb;
        float warm = texture(uBack, P / uOut.xy).a;
        k *= vec3(0.42, 0.40, 0.58) + vec3(1.0, 0.52, 0.34) * warm * 0.72 + 0.35 * textureLod(uGlyphs, P / uOut.xy, 5.0).rgb; c = mix(c, k, smoothstep(0.35, 0.75, t.a));
        c = mix(c, vec3(0.012, 0.008, 0.018), smoothstep(3.5 * uOut.z, 0.0, P.y - py) * 0.8);
    } else {
        // The pond: everything again, upside down, broken by slow ripples.
        float d = (py - P.y) / py; vec2 w = vec2(texture(uFbm, vec2(P.x / uOut.x * 0.5, d * 1.6 + uT.z * 0.010)).r - 0.5, texture(uFbm, vec2(P.x / uOut.x * 0.8 + 0.4, d * 3.0 - uT.z * 0.014)).g - 0.5) * (0.010 + 0.05 * d);
        for (int i = 0; i < 4; i++) { vec4 r = uRipple[i]; if (r.z > 4.0) continue; vec2 o = (P - vec2(r.x, min(r.y, py * 0.6))) / unitPx() * vec2(1.0, 2.6); float l = length(o), k = l - r.z * 0.32; w += normalize(o + 1e-4) * sin(k * 60.0) * exp(-k * k * 260.0) * exp(-r.z * 0.9) * 0.02; }
        vec2 q = vec2(P.x, py + (py - P.y) * 1.9) + w * uOut.x; c = texture(uBack, q / uOut.xy).rgb * vec3(0.72, 0.76, 0.90) * mix(0.95, 0.5, d);
        c += textureLod(uGlyphs, vec2(q.x, py + (py - P.y) * 2.6) / uOut.xy, 3.5).rgb * 0.18 * mix(1.0, 0.2, d);
        c += texture(uBack, P / uOut.xy + vec2(w.x * 2.4, 0.0)).rgb;
        // Petals afloat.
        vec2 g = vec2(P.x / uOut.x * 15.0 + uT.z * 0.05, pow(d, 0.55) * 11.0), id = floor(g); vec4 h = hash4(dot(id, vec2(1.0, 71.0)) + 5.0); vec2 f = fract(g) - 0.5 - (h.xy - 0.5) * 0.5; f = rot(h.z * 6.0 + 0.15 * sin(uT.z * 0.5 + h.x * 9.0)) * f; float e = length(f * vec2(1.0, 1.9)) - 0.17 * (0.6 + 0.6 * h.x);
        if (h.w < 0.40) c = mix(c, mix(vec3(0.55, 0.24, 0.36), vec3(0.95, 0.60, 0.70), h.x) * mix(0.62, 0.35, d), smoothstep(0.03, -0.02, e) * 0.92);
        c += vec3(0.20, 0.13, 0.20) * smoothstep(0.05, 0.0, d) * 0.15;
    }
    return c;
}
//@sprites lamps count=6 blend=over fixed=1
VARY vec2 vQ; flat VARY vec3 vL; flat VARY float vOn;
//@vert
void main() { float i = float(gl_InstanceID); vL = lantern(i); vec2 c = corner(); vQ = vec2(c.x * 1.15, c.y > 0.0 ? 2.6 : -1.45); vOn = mix(0.10, 1.0, mix(1.0, step(i + 0.5, uTimer.x * 6.0 + 0.5), uMode.z * uTimer.z)) * (0.9 + 0.1 * sin(uT.z * 1.3 + i * 2.0)) * (1.0 + 0.9 * uAlarm.y); gl_Position = place(vL.xy + vQ * vL.z); }
//@frag
vec4 sprite() {
    vec2 q = vQ; float px = uPx / vL.z; vec4 c = vec4(0.0); float str = fill((abs(q.x) - 0.030) / px) * step(1.1, q.y); c = vec4(vec3(0.03, 0.018, 0.02) * str, str);
    float body = max(length(q * vec2(1.0, 0.80)) - 1.0, abs(q.y) - 1.08), a = fill(body / px); if (a > 0.0) { float rib = 0.86 + 0.14 * cos(q.y * 19.0), x = sqrt(max(1.0 - q.x * q.x, 0.0)); vec3 k = mix(vec3(0.95, 0.13, 0.035), vec3(1.0, 0.56, 0.22), smoothstep(0.9, 0.0, length(q - vec2(0.0, -0.15)))) * (0.35 + 1.55 * x) * rib * vOn * 1.15; c = mix(c, vec4(k, 1.0), a); }
    float cap = fill(sdBox(q - vec2(0.0, sign(q.y) * 1.12), vec2(0.42, 0.09)) / px); return mix(c, vec4(0.020, 0.012, 0.012, 1.0), cap);
}
//@sprites fall count=100 blend=over layer=front
// Loose petals, drifting down in front of everything; the stopwatch and the alarm bring wind.
VARY vec2 vQ; flat VARY vec4 vC; flat VARY float vB;
//@vert
void main() {
    float i = float(gl_InstanceID); vec4 h = hash4(i * 1.37 + 11.0), g = hash4(i * 2.11 + 3.0);
    float z = pow(h.w, 2.2), size = mix(4.0, 15.0, z) * uOut.z, wind = 0.35 + 1.5 * uWatch.y * uMode.w + 1.8 * uAlarm.y;
    float fallT = mix(16.0, 7.5, z), t = uWatch.z / fallT + h.x, life = fract(t); float lap = floor(t); vec4 r = hash4(i + lap * 7.7);
    vec2 P = vec2((r.x * 1.5 - 0.45 + life * (0.40 + 0.25 * wind)) * uOut.x, (1.08 - 1.2 * life) * uOut.y);
    P += vec2(sin(t * fallT * 1.1 + g.x * 9.0) * 26.0, sin(t * fallT * 1.7 + g.y * 9.0) * 9.0) * uOut.z * mix(0.5, 1.4, z) + uTilt.xy * uOut.z * 26.0 * z;
    vec2 a = P - uTouch.xy; P += normalize(a + 1e-3) * exp(-dot(a, a) / sq(90.0 * uOut.z)) * 60.0 * uOut.z * uTouch.z;
    float ph = t * fallT * (1.2 + g.z) + g.w * 20.0; vec2 c = corner(); vQ = c; vB = mix(1.6, 6.0, sq(max(z - 0.72, 0.0) / 0.28)) / (size / uOut.z);
    vec2 q = vec2(c.x, c.y * (0.30 + 0.70 * abs(cos(ph)))); q = rot(ph * 0.6 + g.x * 6.0) * q;
    vC = vec4(mix(vec3(0.86, 0.38, 0.52), vec3(1.0, 0.80, 0.86), g.y) * (0.45 + 0.55 * sq(sin(ph))) * mix(0.55, 0.95, z), mix(0.75, 0.95, z) * smoothstep(0.0, 0.05, life));
    gl_Position = place(P + q * size * 1.15);
}
//@frag
vec4 sprite() {
    vec2 q = vQ * 1.15; float notch = 0.20 * smoothstep(0.22, 0.0, abs(q.x)) * step(0.0, q.y); float r = length(q * vec2(1.22 - 0.25 * q.y, 1.0)) + notch;
    float a = smoothstep(1.0, 1.0 - max(vB, 0.10), r) * vC.a; vec3 c = vC.rgb * (0.78 + 0.30 * q.y + 0.10 * cos(q.x * 14.0) * (1.0 - r)); return vec4(c * a, a);
}
//@sprites figures count=2600 blend=over layer=front points=1
// The petals that are the numerals. Each belongs to a place on a figure; between figures it travels on the wind.
VARY vec2 vQ; flat VARY vec4 vC;
//@vert
void main() {
    // Eight large slots share most of the petals, the small ones take the rest.
    float i = float(gl_InstanceID), per = floor(uCount / 7.0); int k = int(i / per); float n = mod(i, per);
    int s = k < 6 ? k : (n < per * 0.5 ? 8 : 9); if (k > 6) { gl_Position = GONE; return; }
    vec4 A = uSlot[s], B = uSlotB[s]; if (k >= 6) n = mod(n, floor(per * 0.5)) * 2.0;
    if (B.x < -0.5 || B.x > 9.5 || A.z < 1.0) { gl_Position = GONE; return; }
    vec4 h = hash4(i * 1.13 + 5.0), g = hash4(i * 0.71 + 77.0); float col = mod(n * 7.0 + 3.0, 1024.0);
    ivec2 at = ivec2(int(n * 1024.0 / per), int(B.x)); vec4 p1 = texelFetch(uPoints, at, 0), p0 = B.y > -0.5 ? texelFetch(uPoints, ivec2(at.x, int(B.y)), 0) : p1;
    float cap = A.z; bool small = s >= 8;     // points are measured from the middle of the glyph's foot
    vec2 to = A.xy + (p1.xy - vec2(0.0, 0.5)) * cap, from = A.xy + (p0.xy - vec2(0.0, 0.5)) * cap;
    float t = A.w, lag = 0.30 * h.x + 0.22 * (1.0 - p1.y), e1 = sat((t - 0.30 - lag * 0.55) / 0.42), e0 = sat((t - lag * 0.5) / 0.55);
    vec2 P; float a = 1.0, loose = 0.0;
    bool arriving = t < 0.999;
    if (!arriving) P = to;
    else if (h.y < 0.5 || B.y < -0.5) {
        // Comes in from the upper left.
        float u = 1.0 - pow(1.0 - e1, 3.0); vec2 far = to + vec2(-0.75 - 0.5 * g.x, 0.55 * g.y - 0.05) * uOut.x; vec2 bend = vec2(0.0, sin(u * PI) * (0.10 + 0.16 * g.z)) * uOut.x; P = mix(far, to, u) + bend * (g.w - 0.35) * 2.0; a = smoothstep(0.0, 0.25, e1); loose = 1.0 - u;
    } else {
        // Leaves to the right and down, tumbling.
        float u = e0 * e0; P = from + vec2(0.9 + 0.7 * g.x, -0.55 * g.y + 0.12) * uOut.x * u + vec2(0.0, sin(e0 * 5.0 + g.z * 6.0) * 0.05) * uOut.x * e0; a = 1.0 - smoothstep(0.55, 0.95, e0); loose = e0;
        if (e0 >= 0.95) { float u2 = sat((t - 0.62) / 0.38); P = to; a = smoothstep(0.0, 1.0, u2); loose = 0.0; }
    }
    // They never lie quite still.
    float flut = sin(uT.z * (0.8 + h.z) + h.w * 30.0); P += vec2(flut, cos(uT.z * 0.9 + g.x * 20.0)) * cap * 0.0035 * (1.0 + 3.0 * uWatch.y * uMode.w + 4.0 * uAlarm.y);
    vec2 d = P - uTouch.xy; P += normalize(d + 1e-3) * exp(-dot(d, d) / sq(60.0 * uOut.z)) * 44.0 * uOut.z * uTouch.z;
    float size = cap * mix(0.035, 0.057, g.y) * (small ? 1.5 : 1.0), ph = loose * 14.0 + g.w * 20.0 + flut * 0.12;
    vec2 c = corner(); vQ = c; vec2 q = vec2(c.x, c.y * mix(0.62 + 0.38 * g.z, 0.25 + 0.75 * abs(cos(ph)), sat(loose * 3.0))); q = rot(g.x * TAU + loose * 6.0) * q;
    float edge = smoothstep(0.0, 0.05, p1.w), lit = 0.62 + 0.50 * h.z;
    vec3 tint = mix(vec3(1.0, 0.50, 0.64), vec3(1.0, 0.90, 0.93), g.z) * lit * mix(1.0, 0.86, edge) * (1.18 + 0.6 * uAlarm.y);
    tint = mix(tint, tint * vec3(1.3, 0.35, 0.30), sat(uMode.z * uTimer.w));
    vC = vec4(tint, a * B.z); gl_Position = place(P + q * size * 1.15);
}
//@frag
vec4 sprite() {
    vec2 q = vQ * 1.15; float notch = 0.20 * smoothstep(0.22, 0.0, abs(q.x)) * step(0.0, q.y); float r = length(q * vec2(1.22 - 0.25 * q.y, 1.0)) + notch;
    float a = smoothstep(1.0, 0.86, r) * vC.a; vec3 c = vC.rgb * (0.80 + 0.26 * q.y) * mix(1.0, 0.72, smoothstep(0.55, 1.0, r)); return vec4(c * a, a);
}
//@numerals
// Under the petals only a breath of light, so that the figures read from afar, and a dark hush around them.
vec4 numeral(vec2 P) {
    Ink k = inkNew(P); float d = melt(P), s = smoothstep(0.45, 0.95, k.t) + (k.t > 0.998 ? 1.0 : 0.0); s = min(s, 1.0);
    float in_ = smoothstep(-0.050, -0.090, d) * mix(0.35, 1.0, s); // well inside: round the ends of a stroke the petals lie less densely
    if (uGlow > 0.5) return vec4(vec3(1.0, 0.55, 0.68) * in_ * 0.85, in_);
    float hush = smoothstep(0.24, 0.0, d) * 0.38;
    vec3 c = vec3(0.62, 0.22, 0.34) * in_ * 0.72; return vec4(c, max(in_ * 0.80, hush * (1.0 - in_)));
}
