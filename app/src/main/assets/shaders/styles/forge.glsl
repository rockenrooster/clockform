// Forge. A black wall of hammered plate over a bed of coals. The figures are poured steel: white at the heart, orange,
// then a crust that cracks and drifts. A change is a new pour, bottom to top, with the slag running off the old one.
//@hero layout=stack set=geo pen=0.215 condense=1.10 ends=flat track=0.10 leading=0.085 change=1.25 stagger=0.14 small=0.15 cap=0.42 rise=0.40 label=1.0
//@post exposure=1.05 bloom=0.72 threshold=0.95 knee=0.5 radius=0.64 vignette=0.36 grain=0.026 saturation=1.05 contrast=0.14
//@common
/** Steel by temperature: 0 cold .. 1 white. */
vec3 steel(float t) { t = max(t, 0.0); vec3 c = vec3(1.0, 0.020, 0.002) * smoothstep(0.10, 0.45, t) * 0.65; c += vec3(1.0, 0.26, 0.020) * smoothstep(0.32, 0.70, t) * 1.25; c += vec3(1.0, 0.72, 0.28) * smoothstep(0.60, 0.95, t) * 2.0; return c + vec3(1.0, 0.95, 0.85) * smoothstep(0.88, 1.12, t) * 1.8; }
float hearthY() { return uOut.y * mix(0.245, 0.22, step(uOut.y, uOut.x)); }
//@bake wall size=screen scale=0.8 format=rgba8 tile=192
// Hammered plate, riveted: rg slope, b height, a scale and soot.
float dents(vec2 p) { vec2 i = floor(p), f = fract(p); float m = 9.0, h = 0.0; for (int y = -1; y <= 1; y++) for (int x = -1; x <= 1; x++) { vec2 g = vec2(x, y); vec4 r = hash4(dot(i + g, vec2(1.0, 57.0))); float d = length(g + r.xy - f) / (0.55 + 0.35 * r.z); h += smoothstep(1.0, 0.0, d) * -0.5; m = min(m, d); } return h * 0.75 + m * 0.22; }
float plateH(vec2 P) {
    float W = min(uOut.x, uOut.y); vec2 p = P / W; float h = dents(p * 11.0) * 0.55 + dents(p * 23.0 + 7.0) * 0.18 + fbm(p * 30.0, 4) * 0.10;
    // Seams between plates and their rivets.
    vec2 g = vec2(p.x * 1.0, p.y * 1.55 + 0.35), c = abs(fract(g - vec2(0.0, 0.0)) - 0.5); float seam = min((0.5 - c.x) * W * 1.0, (0.5 - c.y) * W / 1.55) / uOut.z; h += -1.5 * smoothstep(2.2, 0.0, seam) + 0.35 * smoothstep(34.0, 30.0, seam);
    vec2 q = P / uOut.z; vec2 e = vec2((0.5 - c.x) * W / uOut.z, (0.5 - c.y) * W / 1.55 / uOut.z); vec2 rv = e.x < e.y ? vec2(e.x - 17.0, (fract(q.y / 44.0) - 0.5) * 44.0) : vec2((fract(q.x / 44.0) - 0.5) * 44.0, e.y - 17.0); float r = length(rv); return h + 1.5 * sqrt(max(1.0 - sq(r / 7.0), 0.0)) - 0.5 * smoothstep(10.0, 7.0, r) * step(7.0, r);
}
void main() { vec2 P = here(); float e = uPx, h = plateH(P); vec2 g = vec2(plateH(P + vec2(e, 0)) - plateH(P - vec2(e, 0)), plateH(P + vec2(0, e)) - plateH(P - vec2(0, e))) / (2.0 * e) * uOut.z; o = vec4(clamp(g * 1.6, -1.0, 1.0) * 0.5 + 0.5, sat(0.5 + 0.3 * h), sat(0.55 + 0.9 * fbm(P / uOut.z * 0.012, 5))); }
//@bake coals size=1024x512 format=rgba8 mips=1 wrap=repeat tile=128
// Lumps of coal, tiling in x: rg slope, b height, a crack (where the fire shows).
vec2 lump(vec2 p) { vec2 per = vec2(18.0, 9.0), i = floor(p), f = fract(p); float d1 = 9.0, d2 = 9.0; for (int y = -1; y <= 1; y++) for (int x = -1; x <= 1; x++) { vec2 g = vec2(x, y), r = g + 0.15 + 0.7 * hash2(mod(i + g, per)) - f; float d = dot(r, r); if (d < d1) { d2 = d1; d1 = d; } else d2 = min(d2, d); } return vec2(sqrt(d1), sqrt(d2) - sqrt(d1)); }
float cH(vec2 p) { vec2 l = lump(p); return smoothstep(0.0, 0.42, l.y) * (1.0 - 0.45 * l.x) + 0.10 * gnoise(p * 7.0) * smoothstep(0.05, 0.3, l.y); }
void main() { vec2 p = bakeUv() * vec2(18.0, 9.0); float e = 0.02; vec2 g = vec2(cH(p + vec2(e, 0)) - cH(p - vec2(e, 0)), cH(p + vec2(0, e)) - cH(p - vec2(0, e))) / (2.0 * e); o = vec4(clamp(g * 0.35, -1.0, 1.0) * 0.5 + 0.5, sat(cH(p)), smoothstep(0.26, 0.0, lump(p).y)); }
//@back scale=0.25
// Flames and smoke, soft.
vec4 back(vec2 P) {
    float hy = hearthY(), W = min(uOut.x, uOut.y); vec2 p = vec2(P.x, P.y - hy) / W; float t = uT.x * uT.w + uT.z * (1.0 - uT.w), heat_ = mix(0.72, 1.25, uAlarm.y) * mix(1.0, 0.45 + 0.65 * uTimer.x, uMode.z * uTimer.z) * (1.0 + 0.35 * uWatch.y * uMode.w + 0.5 * uPulse2.y); vec3 c = vec3(0.0);
    float n = texture(uFbm, vec2(p.x * 0.72, p.y * 0.40 - t * 0.19)).r, m = texture(uFbm, vec2(p.x * 1.7 + 0.3, p.y * 0.85 - t * 0.36)).g; float base = 0.16 + 0.20 * texture(uFbm, vec2(p.x * 0.55 + t * 0.010, 0.2)).r; float f = (n * 0.62 + m * 0.42) * 1.75 - 0.58 - max(p.y, 0.0) / base * 0.58; f = sat(f) * smoothstep(-0.10, 0.02, p.y) * heat_; c += steel(0.18 + f * 0.85) * sat(f * 1.8) * 0.75;
    c += vec3(1.0, 0.24, 0.035) * 0.26 * heat_ * exp(-max(p.y, 0.0) * 2.6) * (0.85 + 0.15 * sin(t * 7.0) * sin(t * 4.3)); return vec4(c, 1.0);
}
//@main
vec3 world(vec2 P) {
    float hy = hearthY(), W = min(uOut.x, uOut.y), t = uT.x; vec2 uv = P / uOut.xy;
    // Hot air bends what is behind it.
    float hz = smoothstep(0.55, 0.0, (P.y - hy) / uOut.y) * uT.w; vec2 sh = (vec2(texture(uFbm, vec2(uv.x * 1.6, uv.y * 1.4 - t * 0.10)).r, texture(uFbm, vec2(uv.x * 1.6 + 0.5, uv.y * 1.4 - t * 0.12)).g) - 0.5) * hz * 0.010;
    float heat_ = mix(0.80, 1.35, uAlarm.y) * mix(1.0, 0.42 + 0.68 * uTimer.x, uMode.z * uTimer.z) * (1.0 + 0.30 * uWatch.y * uMode.w + 0.45 * uPulse2.y), beat = exp(-uBeat.x * 5.0) * 0.18 * uMode.x; vec3 c;
    vec4 w = texture(b_wall, uv + sh + uTilt.xy * vec2(-0.004, -0.003)); vec3 n = normalize(vec3(-(w.rg * 2.0 - 1.0) * 1.7, 1.0)), V = vec3(0.0, 0.0, 1.0); vec3 iron = vec3(0.030, 0.029, 0.031) * (0.45 + 0.9 * w.a);
    // Two lights: the fire from below, a cold skylight from above; and the steel itself.
    vec2 fp = vec2(uOut.x * (0.5 + 0.04 * sin(t * 1.7)), hy - 0.05 * W); vec3 lf = normalize(vec3((fp - P) / W, 0.45)); float df = length(fp - P) / W; vec3 fire = vec3(1.0, 0.30, 0.055) * heat_ * (4.6 / (0.45 + df * df * 2.4)) * (0.92 + 0.08 * sin(t * 11.0) * sin(t * 7.3)); vec3 ls = normalize(vec3(-0.35 + uTilt.x, 0.85, 0.42));
    c = iron * (fire * sat(dot(n, lf)) + vec3(0.40, 0.52, 0.72) * sat(dot(n, ls)) * 0.95 + 0.05) + ggx(n, V, lf, 0.42, vec3(0.30)) * fire * 0.085 + ggx(n, V, ls, 0.36, vec3(0.36)) * vec3(0.42, 0.55, 0.78) * 0.42;
    vec3 g1 = textureLod(uGlyphs, uv, 4.2).rgb, g2 = textureLod(uGlyphs, uv, 5.8).rgb; vec2 gd = vec2(luma(textureLod(uGlyphs, uv + vec2(0.012, 0.0), 4.4).rgb) - luma(textureLod(uGlyphs, uv - vec2(0.012, 0.0), 4.4).rgb), luma(textureLod(uGlyphs, uv + vec2(0.0, 0.007), 4.4).rgb) - luma(textureLod(uGlyphs, uv - vec2(0.0, 0.007), 4.4).rgb)); float facing = sat(0.55 + 2.4 * dot(n.xy, normalize(gd + 1e-4)));
    c += (iron * 5.5 + 0.018) * (g1 * 0.9 + g2 * 1.1) * facing;
    // The figures burnt a dark halo of scale into the plate.
    float scorch = textureLod(uGlyphs, uv, 3.4).a; c *= 1.0 - 0.35 * scorch;
    c += texture(uBack, uv + sh * 2.0).rgb;
    // ---- coals ----
    float top = hy + 0.018 * W * sin(uv.x * 9.0) + 0.012 * W * sin(uv.x * 23.0 + 2.0), d = (top - P.y) / W; if (d > -0.03) {
        float z = max(d, 0.0) * 1.9 + 0.32; vec2 g = vec2((uv.x - 0.5 - uTilt.x * 0.01) * uOut.x / W / z * 0.36, -0.42 / z); vec4 k = texture(b_coals, g + 0.5); float edge = smoothstep(-0.022, 0.0, d - 0.030 * (0.6 - k.b)); vec3 kn = normalize(vec3(-(k.rg * 2.0 - 1.0) * 2.6, 1.0)); float br = texture(uFbm, g * 0.55 + vec2(uT.z * 0.004, 0.0)).r, br2 = texture(uFbm, g * 1.3 - uT.z * 0.007).g; float T = (0.38 + 1.05 * smoothstep(0.36, 0.68, br * 0.7 + br2 * 0.42) + beat) * heat_; T *= 0.88 + 0.12 * sin(t * 2.3 + br * 30.0);
        vec3 ash = mix(vec3(0.020, 0.018, 0.018), vec3(0.17, 0.155, 0.15), smoothstep(0.55, 0.85, k.b) * smoothstep(0.35, 0.7, br2)); vec3 cc = ash * (0.10 + 0.55 * sat(kn.y) + fire * 0.10) + steel(T * (0.22 + 0.72 * k.a * k.a)) * (0.10 + 0.70 * k.a * k.a) + steel(T * 0.60) * (1.0 - k.b) * 0.22; cc *= mix(1.0, 0.36, smoothstep(0.05, 0.46, d)); c = mix(c, cc, edge); }
    // Hammer blows: a ring of light through the plate.
    float wv = length(P - uPulse.xy) / unitPx() - uPulse.z * 1.7; c += (iron * 10.0 + 0.01) * vec3(1.0, 0.45, 0.15) * exp(-wv * wv * 90.0) * exp(-uPulse.z * 3.0) * uPulse.w * 1.6; return c;
}
//@sprites sparks count=150 blend=add layer=front
VARY vec2 vQ; flat VARY vec4 vC;
//@vert
void main() {
    // Most rise from the fire; when steel is poured many fly from it; the stopwatch is a grinding wheel.
    float i = float(gl_InstanceID); vec4 h = hash4(i * 1.9 + 6.0), g = hash4(i * 0.7 + 31.0); float W = min(uOut.x, uOut.y); int s = int(mod(i, 4.0)); vec4 A = uSlot[s]; bool pour = A.w < 0.998 && h.w < 0.75 && uSlotB[s].x > -0.5; float grind = uMode.w * uWatch.y; bool wheel = !pour && h.w < 0.62 * grind; vec2 P, v; float life, T, len;
    if (pour) { float t = sat((A.w - 0.45 * h.x) / 0.50); life = t; vec2 o = A.xy + vec2((h.y - 0.5) * 0.7, mix(-0.5, 0.5, sat(A.w * 1.2)) ) * A.z; v = vec2((g.x - 0.5) * 2.6, 0.7 + 1.9 * g.y) * W; float e = t * 0.62; P = o + v * e + vec2(0.0, -2.4 * W) * e * e; v += vec2(0.0, -4.8 * W) * e; len = 0.012; T = 1.15 - 0.8 * t; if (t <= 0.0 || t >= 1.0) life = -1.0; }
    else if (wheel) { float t = fract(uT.x * (1.3 + g.z) + h.x); life = t; float a = 2.5 + (g.x - 0.5) * 0.55; vec2 o = vec2(1.02 * uOut.x, hearthY() + 0.32 * W); v = vec2(cos(a), sin(a)) * W * (1.4 + 1.6 * g.y); float e = t * 0.55; P = o + v * e + vec2(0.0, -2.0 * W) * e * e; v += vec2(0.0, -4.0 * W) * e; len = 0.016; T = 1.2 - 0.9 * t; }
    else { float sp = mix(0.10, 0.30, h.z), t = fract(uWatch.z * sp + h.y); life = t; float sw = sin(t * 9.0 + h.x * 20.0) * 0.05 + sin(t * 23.0 + g.x * 20.0) * 0.015; P = vec2(h.x * uOut.x + (sw + (g.y - 0.5) * 0.35 * t) * W, hearthY() + (t * (0.55 + 0.95 * g.z) - 0.02) * W); v = vec2(cos(t * 9.0 + h.x * 20.0) * 0.25, 1.0) * W; len = 0.0075; T = 1.05 - 0.75 * t; }
    if (life < 0.0) { gl_Position = GONE; return; }
    vec2 d = normalize(v + 1e-3), n = vec2(-d.y, d.x), c = corner(); float r = mix(0.5, 1.35, g.w) * uOut.z * smoothstep(1.0, 0.6, life); vQ = c; vC = vec4(steel(T) * 1.4, sat(smoothstep(0.0, 0.04, life) * (0.55 + 0.45 * sin(uT.x * 30.0 + h.x * 50.0)))); gl_Position = place(P + n * c.x * r * 1.8 + d * c.y * (r * 1.8 + len * W));
}
//@frag
vec4 sprite() { float a = exp(-vQ.x * vQ.x * 5.0) * sq(1.0 - vQ.y * vQ.y); return vec4(vC.rgb * a * vC.a, 0.0); }
//@numerals
vec4 numeral(vec2 P) {
    Ink k = inkNew(P); float cap = k.cap, px = uPx / cap, t = k.t; vec2 q = P / cap; float yy = (P.y - uSlot[k.slot].y) / cap + 0.5;
    // The pour: metal rises in the mould; the old casting sags and runs away below.
    float rag = (texture(uFbm, vec2(q.x * 0.9, k.seed + uT.x * 0.05)).r - 0.5) * 0.10, d = k.d, fresh = 0.0;
    if (t < 0.998) { float level = smoothstep(0.22, 0.92, t) * 1.12 - 0.06; float a = max(k.d, (yy - level - rag) * 0.9); fresh = 1.0 - smoothstep(0.75, 1.0, t); float fall = t * t * 0.9; float dO = dOld(P + vec2(0.0, fall * 0.35 * cap)) + 0.20 * smoothstep(0.05, 0.60, t + rag * 2.0) + 0.5 * step(0.62, t); d = smin(a, dO, 0.04); }
    float a = fill(d / px); if (a <= 0.0 && !changing()) { float o = max(d, 0.0), hl = exp(-o * 19.0) * smoothstep(0.234, 0.08, d), cl = mix(1.0, 0.34 + 0.70 * uTimer.x, uMode.z * uTimer.z); return vec4(vec3(1.0, 0.20, 0.025) * hl * 0.46 * cl + vec3(1.0, 0.34, 0.06) * smoothstep(0.012 + px, 0.0, o) * 0.4 * cl, smoothstep(0.10, 0.0, o) * 0.45); }
    float x = sat(-d / 0.107);                                   // 0 edge .. 1 middle of the stroke
    float cool = mix(1.0, 0.34 + 0.70 * uTimer.x, uMode.z * uTimer.z), n1 = texture(uFbm, q * 0.24 + vec2(uT.z * 0.0032, k.seed)).r, n2 = texture(uFbm, q * 0.62 - vec2(0.0, uT.z * 0.0045)).g, cr = texture(uFbm, q * 0.36 + vec2(uT.z * 0.0022, uT.z * 0.0012) + k.seed).b;
    // Heat lives in the middle; the crust starts at the rim and breaks into floes.
    float T = (0.40 + 0.50 * smoothstep(0.05, 0.85, x) + 0.95 * (n1 - 0.5) + 0.45 * (n2 - 0.5)) * cool; float crust = smoothstep(0.62, 0.26, x + 0.55 * (n2 - 0.5) + 0.25 * (n1 - 0.5)) + 0.80 * smoothstep(0.50, 0.64, texture(uFbm, q * 0.42 + k.seed * 2.0).a + 0.35 * (0.5 - x)) * smoothstep(1.0, 0.45, x) ; crust *= 1.0 - 0.85 * fresh; crust = sat(crust * mix(1.25, 0.82, cool)); float vein = smoothstep(0.42, 0.62, cr); T += 0.45 * uAlarm.y + 0.35 * fresh + 0.10 * exp(-uBeat.x * 5.0) * uMode.x; T += sat(uMode.z * uTimer.w) * 0.35 * (0.5 + 0.5 * sin(uT.x * TAU));
    vec3 hot = steel(T); float e = 1.5 * px + 0.005; vec2 gr = d > -0.065 && t > 0.998 ? vec2(dNew(P + vec2(e, 0) * cap) - dNew(P - vec2(e, 0) * cap), dNew(P + vec2(0, e) * cap) - dNew(P - vec2(0, e) * cap)) / (2.0 * e) : vec2(0.0); vec3 n = normalize(vec3(gr * smoothstep(0.55, 0.0, x) * 1.3 + (vec2(n2, n1) - 0.5) * 1.3, 1.0));
    vec3 scale = vec3(0.022, 0.019, 0.019) * (0.6 + 0.8 * n2) + vec3(0.42, 0.54, 0.75) * pow(sat(dot(n, normalize(vec3(-0.35 + uTilt.x, 0.80, 0.55)))), 9.0) * 0.17 + steel(T * 0.62) * 0.16; scale = mix(scale, steel(T * 1.02), vein * 0.80);
    vec3 c = mix(hot, scale, crust); c += steel(1.15) * smoothstep(0.05, 0.0, abs(yy - (smoothstep(0.22, 0.92, t) * 1.12 - 0.06) - rag)) * step(t, 0.92) * step(0.05, t) * 0.9 * a;
    // The mould's lip: a bright line where light gets under the edge.
    c += vec3(1.0, 0.34, 0.06) * smoothstep(0.012 + px, 0.0, abs(d)) * 0.75 * cool; float o = max(d, 0.0), halo = exp(-o * 19.0) * smoothstep(0.24, 0.08, d); vec3 h = vec3(1.0, 0.20, 0.025) * halo * 0.46 * cool; float dark = smoothstep(0.10, 0.0, o) * 0.45; return vec4(c * a + h * (1.0 - a), max(a, dark * (1.0 - a)));
}
