// Abyss. How deep we are depends on the hour: at noon the figures hang in turquoise under a dancing surface, by night
// in the black where only living things give light. A timer is a dive; the alarm brings us up into the sun.
//@hero layout=stack set=geo pen=0.158 condense=1.08 track=0.15 leading=0.13 change=1.3 stagger=0.14 small=0.15 cap=0.41 rise=0.42 label=1.0
//@post exposure=1.05 bloom=0.80 threshold=0.72 knee=0.5 radius=0.72 vignette=0.34 grain=0.020 saturation=1.06 contrast=0.14
//@common
/** 0 just under the surface .. 1 where no light comes. */
float depth_() { float d = mix(0.90, 0.22, smoothstep(-0.55, 0.75, uDay.y)); d = mix(d, mix(1.0, 0.10, uTimer.x), uMode.z * uTimer.z); return mix(d, 0.0, uAlarm.y * 0.95); }
vec3 water(float y, float d) {
    // y 0 foot .. 1 top of the screen.
    vec3 top = mix(vec3(0.10, 0.62, 0.66), vec3(0.0065, 0.060, 0.105), smoothstep(0.0, 0.85, d)), mid = mix(vec3(0.012, 0.225, 0.300), vec3(0.0022, 0.0185, 0.040), smoothstep(0.0, 0.85, d)), low = mix(vec3(0.0035, 0.060, 0.105), vec3(0.0009, 0.0050, 0.0135), smoothstep(0.0, 0.85, d));
    vec3 c = mix(low, mid, smoothstep(0.0, 0.55, y)); return mix(c, top, smoothstep(0.42, 1.08, y));
}
//@back scale=0.25
vec4 back(vec2 P) {
    vec2 uv = P / uOut.xy, p = unit(P); float H = uOut.y / min(uOut.x, uOut.y), d = depth_(), t = uWatch.z; vec3 c = water(uv.y, d);
    // Shafts from the surface: they lean, cross and fade with depth.
    vec2 src = vec2(-0.55 + 0.4 * sin(uDay.x * TAU) + uTilt.x * 0.15, H + 0.75); vec2 q = p - src; float a = atan(q.x, -q.y), l = length(q); float r = texture(uFbm, vec2(a * 0.62 + t * 0.0042, 0.17 + t * 0.0010)).r * 0.62 + texture(uFbm, vec2(a * 1.55 - t * 0.0060, 0.55)).g * 0.45; float shaft = pow(sat(r * 2.3 - 0.80), 2.0) * exp(-max(l - 0.7, 0.0) * mix(0.62, 1.5, d));
    c += mix(vec3(0.34, 0.95, 0.90), vec3(0.05, 0.34, 0.46), sat(d * 1.2)) * shaft * mix(0.75, 0.10, smoothstep(0.1, 0.95, d));
    // The underside of the surface.
    float s = smoothstep(0.80, 1.02, uv.y) * (1.0 - smoothstep(0.15, 0.55, d)); if (s > 0.0) { float z = 1.0 / max(1.10 - uv.y, 0.06); vec2 g = vec2(p.x * z * 0.30, z * 0.36); float w = texture(uFbm, g * 0.42 + t * 0.010).b + texture(uFbm, g * 0.63 - t * 0.013).b; c += vec3(0.75, 1.0, 0.95) * pow(sat(w * 0.95 - 0.35), 3.0) * s * 1.7; }
    // Something large passes far below, now and then.
    float wt = fract(uT.z * 0.0058 + 0.62); vec2 wp = p - vec2(mix(-2.4, 2.4, wt), -0.30 * H + 0.10 * sin(wt * 9.0)); wp.y += 0.05 * sin(wp.x * 2.5 - uT.z * 0.7) * smoothstep(0.2, -1.0, wp.x); float body = length(wp * vec2(0.62, 2.7 + 1.4 * smoothstep(0.3, -0.9, wp.x))) - 0.40, fl = sdSeg(wp, vec2(-0.86, 0.0), vec2(-1.04, 0.09 * sin(uT.z * 0.7) + 0.07)) - 0.03; fl = min(fl, sdSeg(wp, vec2(-0.86, 0.0), vec2(-1.04, 0.09 * sin(uT.z * 0.7) - 0.07)) - 0.03); fl = min(fl, sdSeg(wp, vec2(0.18, -0.08), vec2(-0.02, -0.26)) - 0.035); c *= 1.0 - 0.42 * smoothstep(0.10, -0.06, smin(body, fl, 0.10));
    return vec4(c, 1.0);
}
//@bake reef size=screen scale=0.6 format=rgba8 tile=256
// The sea bed: r rock, g its light, b kelp far, a kelp near.
void main() {
    vec2 P = here(); float W = min(uOut.x, uOut.y); vec2 p = P / W; float px = uPx / W, L = uOut.x / W;
    float h = 0.050 + 0.075 * (fbm(vec2(p.x * 2.1, 3.0), 5) + 0.30) + 0.085 * smoothstep(0.45, 0.0, p.x / L) + 0.14 * smoothstep(0.78, 1.02, p.x / L); float rock = smoothstep(px, -px, p.y - h), n = fbm(p * 11.0, 5), n2 = fbm(p * 11.0 + vec2(-0.05, 0.08), 5); float light = sat(0.45 + (n - n2) * 3.4) * exp(-(h - p.y) * 9.0);
    float k1 = 0.0, k2 = 0.0; for (float i = 0.0; i < 26.0; i++) { vec4 r = hash4(i + 5.0); bool near = i > 15.0; float x0 = (near ? (r.x < 0.5 ? r.x * 0.36 : 1.0 - (1.0 - r.x) * 0.36) : r.x) * L, len = (near ? 0.55 : 0.34) * (0.5 + 0.8 * r.y), y = p.y - 0.02; if (y < 0.0 || y > len) continue; float u = y / len, x = x0 + 0.028 * sin(u * 5.0 + r.z * 9.0) + 0.010 * sin(u * 13.0 + r.w * 9.0); float side = p.x > x ? 1.0 : -1.0, dx = abs(p.x - x), lw = (near ? 0.050 : 0.030) * (1.0 - u * 0.65), n = near ? 15.0 : 12.0; float v = (y - dx * 0.95) / len * n + 0.5 * step(0.0, side) + r.z, lf = fract(v) - 0.5, t = dx / lw; float w = 0.42 * sin(sat(t) * PI) * (0.55 + 0.45 * (1.0 - t)); float a = max(smoothstep(px, -px, dx - 0.0018), t < 1.0 ? smoothstep(0.05, -0.05, abs(lf) - w * 0.62) : 0.0); if (near) k2 = max(k2, a); else k1 = max(k1, a); }
    o = vec4(rock, light, k1, k2);
}
//@main
vec3 world(vec2 P) {
    vec2 uv = P / uOut.xy; float d = depth_(), U = unitPx(); vec3 c = texture(uBack, uv).rgb; float sw = sin(uT.z * 0.55 + uv.y * 9.0) * 0.006 * smoothstep(0.0, 0.25, uv.y);
    vec4 r0 = texture(b_reef, uv + vec2(sw * 0.8, 0.0) + uTilt.xy * vec2(-0.006, 0.0)), r1 = texture(b_reef, uv + vec2(sw * 1.7, 0.0) + uTilt.xy * vec2(-0.014, -0.002)), rk = texture(b_reef, uv + uTilt.xy * vec2(-0.010, -0.002));
    vec3 deep = texture(uBack, vec2(uv.x, 0.02)).rgb; c = mix(c, mix(c * 0.42, deep, 0.3), r0.b * 0.75);
    float cs = texture(uFbm, P / U * 0.30 + uT.z * 0.011).b * texture(uFbm, P / U * 0.41 - uT.z * 0.009).b; vec3 rock = deep * 0.35 + (mix(vec3(0.05, 0.30, 0.30), vec3(0.004, 0.028, 0.040), sat(d * 1.15)) * rk.g + vec3(0.30, 0.95, 0.85) * cs * 1.6 * rk.g * (1.0 - sat(d * 1.3))) ; rock += textureLod(uGlyphs, vec2(uv.x, 0.35), 6.0).rgb * rk.g * 0.10; c = mix(c, rock, rk.r);
    // Anemones that shine by themselves in the deep.
    vec2 g = P / uOut.z / 34.0, id = floor(g); vec4 h = hash4(dot(id, vec2(1.0, 77.0)) + 3.0); float gl = smoothstep(0.32, 0.0, length(fract(g) - 0.25 - 0.5 * h.yz)) * step(h.x, 0.20) * rk.r * smoothstep(0.45, 0.9, d); c += mix(vec3(0.05, 0.9, 0.75), vec3(0.85, 0.12, 0.65), step(0.7, h.w)) * gl * (0.35 + 0.35 * sin(uT.z * (0.6 + h.y) + h.z * 20.0)) * 0.9;
    c = mix(c, deep * 0.32, r1.a);
    // Ripples of light from a touch: plankton wakes up.
    for (int i = 0; i < 6; i++) { vec4 r = uRipple[i]; if (r.z > 3.5) continue; vec2 e = (P - r.xy) / U; float l = length(e), w = l - 0.34 * (1.0 - exp(-r.z * 1.5)); vec2 s = P / uOut.z / 9.0, si = floor(s); float sp = smoothstep(0.42, 0.0, length(fract(s) - hash2(si) * 0.6 - 0.2)) * step(0.55, hash1(si + 3.0)); c += vec3(0.10, 0.75, 0.95) * (exp(-w * w * 300.0) * 0.35 + sp * smoothstep(0.02, -0.25, w) * 1.5) * exp(-r.z * 1.25) * min(r.w, 1.2) * mix(0.35, 1.0, d); }
    c += textureLod(uGlyphs, uv, 5.0).rgb * 0.09 + textureLod(uGlyphs, uv, 6.5).rgb * 0.10; return c;
}
//@sprites jelly count=5 blend=over fixed=1
// Jellyfish: a beating bell, frills, long threads. They light up as it gets dark.
VARY vec2 vQ; flat VARY vec4 vJ; flat VARY vec3 vK;
//@vert
void main() {
    float i = float(gl_InstanceID); vec4 h = hash4(i * 4.1 + 2.0); float z = 0.35 + 0.65 * fract(i * 0.618 + 0.2), size = mix(0.10, 0.235, z * z) * min(uOut.x, uOut.y), t = uT.z * mix(0.010, 0.018, h.x) * (1.0 + 0.0) + h.y; float lap = floor(t), f = fract(t); vec4 r = hash4(i + lap * 5.3);
    float beat = uT.z * mix(1.1, 1.9, h.z) + h.w * 9.0; vec2 P = vec2(mix(0.02, 0.98, i < 2.0 ? (r.x < 0.5 ? r.x * 0.3 : 0.72 + r.x * 0.28) : r.x) + 0.05 * sin(f * 9.0 + r.y * 9.0), mix(-0.18, 1.22, f)) * uOut.xy; P.y += size * 0.16 * sin(beat); P += uTilt.xy * uOut.z * 22.0 * z; vQ = corner() * vec2(1.0, 1.9) + vec2(0.0, -0.95); vJ = vec4(beat, z, h.w, h.x); vK = mix(vec3(0.20, 0.85, 0.95), vec3(0.98, 0.34, 0.62), step(0.55, h.y)); float lean = 0.18 * cos(f * 9.0 + r.y * 9.0); gl_Position = place(P + rot(-lean) * vQ * size);
}
//@frag
vec4 sprite() {
    float b = sin(vJ.x), open_ = 0.86 + 0.13 * b, z = vJ.y, d = depth_(); vec2 q = vQ; vec4 r = vec4(0.0); float glow = mix(0.28, 1.0, smoothstep(0.25, 0.85, d));
    // Threads first, behind.
    float y = -q.y; if (y > 0.0) for (float k = 0.0; k < 7.0; k++) { float u = (k - 3.0) / 3.0, len = 1.5 + 1.1 * hash1(k + vJ.z * 50.0); float x = u * 0.62 * open_ * (1.0 - 0.18 * y) + 0.10 * sin(y * 3.4 - vJ.x * 1.1 + k * 1.7) * y; float w = 0.012 + 0.020 * exp(-y * 1.6); float a = smoothstep(w + 0.02, w, abs(q.x - x)) * smoothstep(len, len * 0.55, y) * 0.50; r.rgb += vK * a * (0.30 + 0.70 * exp(-y * 1.4)) * glow * 0.55; r.a = max(r.a, a * 0.22); }
    // Frilled arms in the middle.
    if (y > -0.1) { float x = q.x / (0.24 * (1.0 + 0.3 * y)) + 0.7 * sin(y * 5.0 - vJ.x * 1.3); float a = smoothstep(1.0, 0.2, abs(x)) * smoothstep(1.35, 0.3, y) * smoothstep(-0.1, 0.12, y) * (0.55 + 0.45 * sin(y * 34.0 + x * 6.0)); r.rgb += mix(vK, vec3(1.0), 0.35) * a * 0.42 * glow; r.a = max(r.a, a * 0.40); }
    // Bell.
    vec2 e = vec2(q.x / (0.92 * open_), (q.y + 0.02) / (0.80 - 0.10 * b)); float l = length(e), rim = -0.02 + 0.045 * cos(q.x * 21.0 / open_) * smoothstep(0.0, 0.9, abs(q.x)); float in_ = smoothstep(1.0, 0.975, l) * smoothstep(rim - 0.03, rim + 0.01, q.y);
    if (in_ > 0.0) { float edge = smoothstep(0.55, 1.0, l), a1 = atan(e.x, e.y + 0.25), ribs = 0.5 + 0.5 * cos(a1 * 17.0); vec3 c = vK * (0.14 + 0.85 * edge * edge + 0.24 * ribs * smoothstep(0.2, 0.9, l)) + vec3(1.0) * 0.30 * smoothstep(0.10, 0.0, abs(l - 0.94)) * smoothstep(-0.2, 0.8, e.y); float org = smoothstep(0.30, 0.10, abs(length(e - vec2(0.0, 0.30)) - 0.24) + 0.10 * cos(atan(e.y - 0.30, e.x) * 4.0)); c += mix(vK, vec3(1.0, 0.8, 0.6), 0.5) * org * 0.50; float a = in_ * (0.20 + 0.42 * edge); r = vec4(r.rgb * (1.0 - a) + c * in_ * glow * (0.85 + 0.35 * max(b, 0.0)), max(r.a, a)); }
    vec3 haze = water(0.5, d); r.rgb = r.rgb * mix(0.40, 1.0, z) + haze * r.a * (1.0 - z) * 0.6; return r;
}
//@sprites motes count=150 blend=add layer=front
VARY vec2 vQ; flat VARY vec3 vC;
//@vert
void main() {
    // Marine snow sinks; from a changing figure bubbles rise instead.
    float i = float(gl_InstanceID); vec4 h = hash4(i * 1.31 + 4.0); float z = pow(h.z, 3.0), size = mix(1.0, 7.5, z) * uOut.z, t = uWatch.z * mix(0.008, 0.026, h.w) + h.y; vec2 P = vec2(fract(h.x + 0.035 * sin(uT.z * 0.21 + h.y * 20.0) + uTilt.x * 0.02 * z), 1.02 - 1.05 * fract(t)) * uOut.xy; vQ = corner(); vC = mix(vec3(0.35, 0.80, 0.85), vec3(0.20, 0.95, 0.90), h.x) * mix(0.42, 0.055, smoothstep(0.1, 1.0, z)) * (0.6 + 0.4 * sin(uT.z * (0.5 + h.x) + h.w * 30.0)); gl_Position = place(P + vQ * size);
}
//@frag
vec4 sprite() { float r = dot(vQ, vQ); return vec4(vC * exp(-r * 3.4) * step(r, 1.0), 0.0); }
//@sprites bubbles count=230 blend=over layer=front points=1
VARY vec2 vQ; flat VARY vec2 vA;
//@vert
void main() {
    float i = float(gl_InstanceID); vec4 h = hash4(i * 2.3 + 8.0); int s = int(mod(i, 6.0)); if (s > 3) s = s + 4; vec4 A = uSlot[s], B = uSlotB[s]; float t = A.w; if (t > 0.998 || B.x < -0.5 || B.x > 9.5) { gl_Position = GONE; return; }
    int g = B.y > -0.5 && h.w < 0.7 ? int(B.y) : int(B.x); vec4 p = texelFetch(uPoints, ivec2(int(h.x * 1023.0), g), 0); float life = sat((t - 0.35 * h.y) / 0.65), up = life * life * (1.0 + 0.9 * h.z) * 1.5; vec2 P = A.xy + (p.xy - vec2(0.0, 0.5)) * A.z + vec2(0.05 * sin(life * 14.0 + h.w * 20.0) * A.z, up * A.z); float size = mix(1.5, 8.0, h.z * h.z) * uOut.z * smoothstep(0.0, 0.15, life) * smoothstep(1.0, 0.85, life) * (0.8 + 0.5 * life); vQ = corner(); vA = vec2(size, h.w); gl_Position = place(P + vQ * size);
}
//@frag
vec4 sprite() { float l = length(vQ), px = 1.0 / vA.x, a = sat((1.0 - l) / px); vec3 c = texture(uBack, gl_FragCoord.xy / uOut.xy - vQ * 0.05).rgb * 1.3; float rim = smoothstep(0.55, 1.0, l); c = mix(c, vec3(0.55, 1.0, 0.98), rim * 0.55) + vec3(1.0) * smoothstep(0.24, 0.08, length(vQ - vec2(-0.34, 0.40))) * 0.9; a *= mix(0.30, 0.95, rim); return vec4(c * a, a); }
//@numerals
// Cast glass: the sea seen through it bends, light gathers in the lower edges, and in the dark it glows by itself.
vec4 numeral(vec2 P) {
    Ink k = inkNew(P); float cap = k.cap, px = uPx / cap, D = depth_(), t = k.t;
    // Changing glass boils away and closes again.
    vec2 q = P / cap; float n1 = texture(uFbm, q * 0.42 + vec2(0.0, -uT.x * 0.05) + k.seed).r, d = k.d; if (t < 0.998) { float a = k.d + 0.17 * (1.0 - smoothstep(0.35, 0.95, t + (n1 - 0.5) * 0.7)), b = dOld(P) + 0.17 * smoothstep(0.0, 0.55, t + (n1 - 0.5) * 0.7) + 0.5 * step(0.7, t); d = smin(a, b, 0.05); } d += 0.0022 * sin(q.x * 9.0 + uT.z * 1.3) * sin(q.y * 8.0 - uT.z);
    float a = fill(d / px); if (a <= 0.0) return vec4(0.0, 0.0, 0.0, smoothstep(0.24, 0.0, d) * mix(0.62, 0.42, D)); vec2 gr; float e = 2.0 * px + 0.004; if (t > 0.998) gr = vec2(dNew(P + vec2(e, 0) * cap) - dNew(P - vec2(e, 0) * cap), dNew(P + vec2(0, e) * cap) - dNew(P - vec2(0, e) * cap)) / (2.0 * e); else gr = meltGrad(P, e * cap) / (2.0 * e);
    float R = 0.070, x = sat(-d / R), s = 1.0 - x, slope = s / sqrt(max(1.0 - s * s, 0.03)); vec3 n = normalize(vec3(gr * min(slope, 4.0), 1.0));
    vec3 thru = behind(P - n.xy * cap * 0.30 * (0.35 + s)); float thick = sqrt(sat(1.0 - s * s)); vec3 tint = mix(vec3(0.52, 0.98, 0.94), vec3(0.30, 0.90, 0.96), D);
    vec3 c = thru * mix(vec3(1.0), tint, 0.75 * thick) * 1.15; vec3 up = texture(uBack, vec2(P.x / uOut.x + n.x * 0.2, 0.96)).rgb;
    // Caustic: light from above focused in the lower inside edge.
    float fall_ = sat(-n.y * 1.1), gather = pow(sat(dot(n.xy, vec2(0.25, -0.97))), 2.0) * smoothstep(0.0, 0.45, s) * smoothstep(1.0, 0.5, s); vec3 lum = mix(vec3(0.55, 1.0, 0.95), vec3(0.10, 0.92, 0.90), smoothstep(0.3, 0.9, D)); c += (lum * mix(0.85, 0.75, D) + up * 1.2) * gather * 1.25;
    // Living light in the core, breathing with the seconds.
    float veins = pow(sat(texture(uFbm, q * 0.36 + uT.z * 0.006 + k.seed).b * 1.25), 2.0); c += lum * (mix(0.08, 0.20, smoothstep(0.25, 0.9, D)) + 0.95 * veins * mix(0.25, 1.0, D)) * thick * (0.86 + 0.16 * exp(-uBeat.x * 3.0)) * mix(0.80, 1.0, x);
    // In bright shallow water the glass is milky with light, so that it stands out from the water around it.
    c = mix(c, vec3(1.02, 1.36, 1.32), 0.27 * (1.0 - smoothstep(0.15, 0.75, D)) * thick);
    float fres = pow(s, 3.0); c = mix(c, up * 1.3 + lum * 0.62, fres * 0.70); vec3 L = normalize(vec3(-0.45 + uTilt.x, 0.80 + uTilt.y * 0.4, 0.55)); c += vec3(1.0) * pow(sat(dot(reflect(vec3(0.0, 0.0, -1.0), n), L)), 40.0) * 2.2; c += vec3(0.75, 1.0, 1.0) * smoothstep(0.010 + px, 0.0, abs(d + 0.004)) * 0.75;
    c = mix(c, c * vec3(1.6, 0.42, 0.40) + vec3(0.30, 0.02, 0.01) * thick, sat(uMode.z * uTimer.w)); c *= 1.0 + 0.5 * uAlarm.y;
    float moat = smoothstep(0.24, 0.0, d) * mix(0.62, 0.42, D); return vec4(c * a, max(a, moat * (1.0 - a)));
}
