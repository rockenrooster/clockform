// Borealis. An aurora over a frozen lake, pines on the shore, snow in the air. The numerals are blocks of clear ice that
// stand in the sky and drink its light; when one changes it cracks, falls to powder and freezes anew.
//@hero layout=stack set=geo pen=0.150 condense=1.06 track=0.15 leading=0.14 change=1.25 stagger=0.14 small=0.15 cap=0.40 rise=0.42 label=1.0
//@post exposure=1.10 bloom=0.62 threshold=0.75 knee=0.5 radius=0.74 vignette=0.26 grain=0.020 saturation=1.08 contrast=0.12
//@common
float shoreY() { return uOut.y * mix(0.285, 0.20, step(uOut.y, uOut.x)); }
float night_() { return 1.0 - 0.0 * uDay.y; }
//@bake land size=screen scale=0.9 format=rgba8 tile=192
// r far mountains (coverage), g their snow, b pines (coverage), a distance order of the pines.
float ridge(float x, float f, float s) { float a = 0.5, h = 0.0; x = x * f + s; for (int i = 0; i < 7; i++) { h += a * (1.0 - abs(gnoise(vec2(x, s + float(i) * 5.0))) * 2.0); x = x * 2.05 + 1.7; a *= 0.48; } return h; }
float pine(vec2 q, float h, float seed) {
    if (abs(q.x) > h * 0.24 || q.y < -0.02 || q.y > h) return 0.0;
    float y = q.y / h, x = abs(q.x + 0.004 * sin(q.y * 40.0 + seed * 9.0)) / h, k = y * (11.0 + 5.0 * seed), f = fract(k), w = (1.0 - y) * 0.17 * (0.55 + 0.55 * (1.0 - f)) * smoothstep(0.03, 0.10, y);
    w *= 0.82 + 0.36 * vnoise(vec2(q.y * 420.0, sign(q.x) * 7.0 + seed * 50.0)); return max(smoothstep(w + 0.004, w - 0.004, x), smoothstep(0.008, 0.004, x) * step(y, 0.97));
}
void main() {
    vec2 P = here(); float W = uOut.x, x = P.x / W, y = (P.y - shoreY()) / W;
    float px = 1.4 / W, h1 = 0.050 + 0.260 * ridge(x, 1.25, 3.3) * mix(1.0, 0.55, smoothstep(0.2, 0.9, x)) - 0.03, h2 = -0.01 + 0.170 * ridge(x, 2.0, 11.7) * mix(0.55, 1.0, x);
    float far = smoothstep(px, -px, y - h1), mid = smoothstep(px, -px, y - h2);
    // Snow lies on the slopes that face left; rock shows along the ribs.
    float e = 0.004, s1 = (ridge(x + e, 1.25, 3.3) - ridge(x - e, 1.25, 3.3)) / e, rib = ridge(x + (h1 - y) * 0.75, 6.0, 5.0) + 0.55 * gnoise(vec2(x * 26.0 + y * 30.0, y * 34.0)), snow = smoothstep(0.30, 0.72, rib + 0.10 * gnoise(vec2(x * 60.0, y * 90.0)) + clamp(-s1 * 0.02, -0.12, 0.16));
    float rib2 = ridge(x - (h2 - y) * 0.9, 7.0, 21.0) + 0.5 * gnoise(vec2(x * 34.0 - y * 40.0, y * 46.0)), snow2 = smoothstep(0.34, 0.74, rib2 + 0.12 * gnoise(vec2(x * 70.0, y * 110.0)));
    float t = 0.0, order = 0.0;
    for (int l = 0; l < 3; l++) { float fl = float(l), n = mix(46.0, 15.0, fl / 2.0), id = floor(x * n); for (float c = -1.0; c <= 1.0; c++) { vec4 r = hash4(id + c + fl * 91.0); float edge = abs(((id + c + 0.5) / n) - 0.5) * 2.0; float hh = mix(0.045, 0.200, fl / 2.0) * (0.55 + 0.75 * r.x) * mix(1.0, smoothstep(0.30, 0.95, edge) + 0.10, fl / 2.0); if (l == 2 && edge < 0.35) continue; float p = pine(vec2(x - (id + c + 0.2 + 0.6 * r.y) / n, y + 0.006 * fl), hh, r.z); if (p > t) { t = p; order = (fl + 1.0) / 3.0; } } }
    o = vec4(max(far, mid), mix(snow * 0.55, snow2 * 0.9, mid), t, order);
}
//@bake ice size=512x512 format=rgba8 wrap=repeat
// Inside the ice: r distance to the nearest crack, g piece, b bubbles, a second random per piece.
void main() { vec2 g = bakeUv() * 14.0, ip = floor(g), fp = fract(g); float m1 = 9.0, m2 = 9.0; vec2 id = ip; for (int y = -1; y <= 1; y++) for (int x = -1; x <= 1; x++) { vec2 o = vec2(x, y), c = mod(ip + o, 14.0), r = o + hash2(c) - fp; float e = dot(r, r); if (e < m1) { m2 = m1; m1 = e; id = c; } else if (e < m2) m2 = e; } vec2 b = bakeUv() * 36.0, bi = floor(b); float bub = smoothstep(0.20, 0.05, length(fract(b) - 0.2 - 0.6 * hash2(bi))) * step(0.80, hash1(bi + 9.0)); o = vec4(sat(sqrt(m2) - sqrt(m1)), hash1(id + 3.0), bub, hash1(id + 11.0)); }
//@back scale=0.18 every=2
// The curtains, marched through a slab of sky; a cheaper mirror of the same is what the ice reflects.
float curtain(vec2 p, float t) {
    // Ribbons that run from left to right and fold back on themselves.
    float a = texture(uFbm, vec2(p.x * 0.052 + t * 0.0042, 0.11 + t * 0.0016)).r - 0.5, b = texture(uFbm, vec2(p.x * 0.135 - t * 0.0060, 0.62)).g - 0.5, f = texture(uFbm, vec2(p.x * 0.34 + t * 0.011, 0.31 + p.y * 0.03)).r - 0.5;
    float r1 = p.y - 1.15 - a * 3.4 - b * 1.1 - f * 0.34, r2 = p.y - 2.55 + a * 3.0 - b * 1.9 - f * 0.40, r3 = p.y - 4.6 - a * 4.0 + b * 1.4;
    return exp(-abs(r1) * mix(8.0, 24.0, step(r1, 0.0))) + 0.80 * exp(-abs(r2) * mix(5.0, 16.0, step(r2, 0.0))) + 0.5 * exp(-abs(r3) * 3.4);
}
vec4 back(vec2 P) {
    vec2 uv = P / uOut.xy; float sy = shoreY() / uOut.y, y = (uv.y - sy) / (1.0 - sy);
    vec3 c = mix(vec3(0.0085, 0.030, 0.052), vec3(0.0022, 0.0048, 0.017), smoothstep(0.0, 0.7, y));
    float asp = uOut.x / uOut.y; vec3 rd = normalize(vec3((uv.x - 0.5) * asp * 2.0 + uTilt.x * 0.03, 0.10 + 1.05 * y + uTilt.y * 0.02, 1.0));
    float t = uWatch.z, jit = ign(gl_FragCoord.xy); vec3 s = vec3(0.0);
    float power = mix(1.0, 0.12 + 0.88 * uTimer.x, uMode.z * uTimer.z) * (0.80 + 0.35 * exp(-uBeat.x * 2.2) * (uMode.x + uMode.z) * 0.5 + 0.5 * uPulse2.y + 0.6 * uAlarm.y);
    int n = QUALITY > 2 ? 34 : QUALITY > 1 ? 25 : 18;
    for (int i = 0; i < n; i++) {
        float k = (float(i) + jit) / float(n), h = 1.0 + 1.9 * k; vec2 q = rd.xz / max(rd.y, 0.09) * h;
        float d = curtain(vec2(q.x * 1.25, q.y), t); float rays = 0.45 + 0.95 * texture(uFbm, vec2(q.x * 0.62 + q.y * 0.07, t * 0.005)).g;
        // Green at the hem, teal, then violet and red where the air is thinnest.
        vec3 col = mix(mix(vec3(0.10, 1.0, 0.42), vec3(0.06, 0.75, 0.62), smoothstep(0.0, 0.35, k)), mix(vec3(0.40, 0.22, 0.95), vec3(0.95, 0.12, 0.42), smoothstep(0.55, 1.0, k)), smoothstep(0.22, 0.72, k));
        s += col * d * rays * exp(-k * 2.7) * smoothstep(0.0, 0.06, k);
    }
    s *= 6.4 / float(n) * smoothstep(-0.02, 0.10, y) * power; c += s * smoothstep(1.35, 0.4, y);
    c += vec3(0.05, 0.12, 0.10) * exp(-sq(y * 9.0)) * power * 0.5;
    c += (vec3(0.62, 0.26, 0.14) * exp(-max(y, 0.0) * 5.0) + vec3(0.10, 0.09, 0.20)) * uAlarm.y * 0.8;
    return vec4(c, 1.0);
}
//@main
vec3 starsAt(vec2 P) { vec3 c = vec3(0.0); for (int l = 0; l < 2; l++) { vec2 g = P / uOut.z / (l == 0 ? 11.0 : 23.0) + float(l) * 9.0, id = floor(g); vec4 h = hash4(dot(id, vec2(1.0, 113.0)) + float(l) * 77.0); if (h.x > 0.17) continue; float d = length(fract(g) - 0.15 - 0.7 * h.yz) * (l == 0 ? 11.0 : 23.0) * uOut.z / uPx; c += mix(vec3(1.0, 0.86, 0.74), vec3(0.72, 0.84, 1.0), h.y) * exp(-d * d * (l == 0 ? 1.4 : 0.7)) * (0.12 + pow(h.w, 5.0) * 1.8) * (0.65 + 0.35 * sin(uT.z * (1.0 + 3.0 * h.y) + h.z * 60.0)); } return c; }
vec3 sceneAt(vec2 P) {
    vec2 uv = P / uOut.xy; vec3 sky = texture(uBack, uv).rgb, c = sky + starsAt(P) * exp(-luma(sky) * 5.0);
    vec4 l = texture(b_land, uv + uTilt.xy * vec2(-0.004, -0.001)); vec3 above = texture(uBack, vec2(uv.x, 0.66)).rgb;
    vec3 m = mix(vec3(0.0035, 0.0075, 0.014), vec3(0.030, 0.060, 0.085) + above * 0.50, l.g); m = mix(m, sky * 0.55, 0.30); c = mix(c, m, l.r);
    vec4 l2 = texture(b_land, uv + uTilt.xy * vec2(-0.011, -0.002)); vec3 tr = vec3(0.0018, 0.0042, 0.0062) + above * 0.035 * smoothstep(0.55, 0.9, texture(uFbm, P / uOut.x * 2.6).r); tr = mix(sky * 0.18 + tr, tr, smoothstep(0.3, 1.0, l2.a)); return mix(c, tr, l2.b);
}
vec3 world(vec2 P) {
    float sy = shoreY(); vec3 c;
    if (P.y >= sy) c = sceneAt(P);
    else {
        // Black ice: a dark mirror, frosted, with deep cracks that lead away from us.
        float d = (sy - P.y) / sy, z = 1.0 / (0.10 + d); vec2 g = vec2((P.x / uOut.x - 0.5 + uTilt.x * 0.01) * z * 2.4, z);
        vec2 w = (vec2(texture(uFbm, g * vec2(0.10, 0.22)).r, texture(uFbm, g * vec2(0.13, 0.30) + 0.3).g) - 0.5) * 0.018; vec2 uv = vec2(P.x, sy + (sy - P.y) * 1.55) / uOut.xy + w;
        vec3 r = texture(uBack, uv).rgb * 0.92; vec4 l = texture(b_land, uv); vec4 lb = texture(b_land, uv + vec2(0.0, 0.004)); r *= 1.0 - 0.88 * max(l.b, lb.b * 0.7); r = mix(r, vec3(0.010, 0.022, 0.034) + r * 0.3, l.r * 0.7);
        { vec2 gq = vec2(P.x, sy + (sy - P.y) * 2.3) / uOut.xy + w * 1.6; vec2 jt = (vec2(ign(gl_FragCoord.xy), ign(gl_FragCoord.yx + 17.0)) - 0.5) * vec2(0.030, 0.022); r += (textureLod(uGlyphs, gq + jt, 3.0).rgb + textureLod(uGlyphs, gq - jt * 0.6, 4.0).rgb) * 0.20; }
        float fres = mix(0.95, 0.42, smoothstep(0.0, 1.0, d)); c = vec3(0.0028, 0.0085, 0.0145) + r * fres;
        float a = texture(uFbm, g * 0.055).b, b = texture(uFbm, g * vec2(0.13, 0.10) + 0.4).b, crack = smoothstep(0.56, 0.70, a) * 0.8 + smoothstep(0.62, 0.74, b) * 0.35, frost = smoothstep(0.42, 0.75, texture(uFbm, g * vec2(0.21, 0.34)).r + 0.15 * texture(uFbm, g * 1.1).g);
        vec3 light = texture(uBack, vec2(P.x / uOut.x, 0.72)).rgb * 0.9 + vec3(0.018, 0.034, 0.046); c = mix(c, light * vec3(0.72, 0.95, 1.05), crack * 0.55 * smoothstep(1.0, 0.1, d) + frost * 0.22);
        // The minute runs through the ice as a flash along the cracks.
        float run = exp(-sq((length(vec2(P.x - uHero.x, (P.y - sy) * 2.0)) / uOut.x - uBeat.y * 0.9) * 5.0)) * exp(-uBeat.y * 1.2) + 0.7 * exp(-sq((length(P - uPulse.xy) / uOut.x - uPulse.z * 0.9) * 6.0)) * exp(-uPulse.z * 1.8) * uPulse.w; c += vec3(0.30, 0.95, 0.75) * crack * run * 1.6;
        c += vec3(0.06, 0.11, 0.12) * exp(-d * 34.0) * (0.35 + luma(light) * 4.0);
    }
    // Breath of cold just over the shore.
    float mist = exp(-sq((P.y - sy) / uOut.y * 26.0)) * smoothstep(0.35, 0.7, texture(uFbm, vec2(P.x / uOut.x * 0.35 + uT.z * 0.004, P.y / uOut.y * 2.0)).r); c += texture(uBack, vec2(P.x / uOut.x, 0.6)).rgb * mist * 0.35 + vec3(0.010, 0.017, 0.022) * mist;
    return c;
}
//@sprites snow count=190 blend=over layer=front
VARY vec2 vQ; flat VARY vec3 vC;
//@vert
void main() {
    float i = float(gl_InstanceID); vec4 h = hash4(i * 1.7 + 2.0); float z = pow(h.z, 2.6), size = mix(0.9, 5.5, z) * uOut.z, sp = mix(0.020, 0.062, z), t = uWatch.z * sp + h.y; vec4 r = hash4(i + floor(t) * 3.1);
    vec2 P = vec2(fract(r.x + 0.06 * sin(uT.z * 0.35 + h.x * 9.0) * (0.4 + z) + uWatch.z * 0.004) * 1.1 - 0.05, 1.03 - 1.08 * fract(t)) * uOut.xy + uTilt.xy * uOut.z * 30.0 * z;
    vec2 a = P - uTouch.xy; P += normalize(a + 1e-3) * exp(-dot(a, a) / sq(80.0 * uOut.z)) * 50.0 * uOut.z * uTouch.z; vQ = corner(); vC = vec3(mix(0.9, 0.24, smoothstep(0.25, 1.0, z)), z, h.w); gl_Position = place(P + vQ * size);
}
//@frag
vec4 sprite() { float r = dot(vQ, vQ), a = mix(exp(-r * 3.2), smoothstep(1.0, 0.55, r) * 0.55, smoothstep(0.35, 0.8, vC.y)) * vC.x * step(r, 1.0); return vec4(vec3(0.70, 0.90, 0.95) * a * 0.62, a * 0.62); }
//@numerals
// Clear ice: bright rims where it is cut, a slow inner light from the sky behind, white veils and bubbles inside.
vec4 numeral(vec2 P) {
    Ink k = inkNew(P); float cap = k.cap, t = k.t, d0 = k.d, dO = dOld(P), seed = k.seed;
    // Change: shards fall out of the old block while frost creeps along the new one.
    vec2 q = P / cap; vec4 ic = texture(b_ice, q * 0.64 + seed * 7.0); float cell = ic.g, crack = ic.r, d = d0;
    if (t < 0.998) { float grow = sat((t - 0.30) / 0.62) * 1.5 - cell * 0.5; float n = d0 + 0.16 * (1.0 - sat(grow * 1.6)) + 0.4 * step(grow, 0.0); float gone = sat(t / 0.55) * 1.6 - cell * 0.6; float o = dO + 0.5 * step(0.55, gone) + 0.10 * sat(gone); d = min(n, o); }
    float px = uPx / cap, a = fill(d / px); if (a <= 0.0 && !changing()) return vec4(0.0, 0.0, 0.0, smoothstep(0.20, 0.0, d) * 0.46); float e = 1.4 * px + 0.006; vec2 gr = vec2(0.0); if (d < 0.02) { if (t > 0.998) gr = vec2(dNew(P + vec2(e, 0) * cap) - dNew(P - vec2(e, 0) * cap), dNew(P + vec2(0, e) * cap) - dNew(P - vec2(0, e) * cap)) / (2.0 * e); else gr = meltGrad(P, e * cap) / (2.0 * e); }
    // Chamfered block with facets.
    float bev = 0.040, x = sat(-d / bev), side = smoothstep(1.0, 0.86, x); float fac = floor((atan(gr.y, gr.x) / TAU + 0.5) * 14.0 + cell * 2.0); vec2 fn = gr + (hash2(vec2(fac, floor(ic.a * 60.0))) - 0.5) * 0.38;
    vec3 n = normalize(vec3(fn * side * 1.25 + (vec2(texture(uFbm, q * 0.42 + seed).r, texture(uFbm, q * 0.42 + 0.5).g) - 0.5) * 0.30, 1.0));
    vec3 sky = texture(uBack, vec2(P.x / uOut.x + n.x * 0.30, 0.66 + n.y * 0.26)).rgb; vec3 thru = behind(P - n.xy * cap * 0.16) * 0.95;
    float veil = smoothstep(0.46, 0.78, texture(uFbm, q * vec2(0.55, 0.34) + seed * 3.0).r + 0.16 * (1.0 - x)), bub = ic.b;
    vec3 body = thru * vec3(0.62, 0.86, 0.90) + sky * 0.85 + vec3(0.125, 0.215, 0.240); body += (vec3(0.36, 0.55, 0.60) + sky * 1.4) * veil * 0.42 + vec3(0.40, 0.55, 0.58) * bub * 0.4; body += vec3(0.45, 0.62, 0.66) * smoothstep(0.035, 0.0, crack) * 0.18;
    vec3 L = normalize(vec3(-0.45 + uTilt.x, 0.75 + uTilt.y * 0.5, 0.55)); float sp = pow(sat(dot(reflect(vec3(0, 0, -1), n), L)), 24.0);
    float rim = side * (0.30 + 0.70 * sat(dot(n.xy, normalize(vec2(-0.4, 0.9))) * 0.9 + 0.35)); vec3 c = mix(body, vec3(0.62, 0.92, 0.96) * (0.55 + 2.2 * luma(sky)) + sky * 1.6, rim * 0.78); c += vec3(0.90, 1.0, 1.0) * sp * 1.5; c = mix(c, c * 0.38, smoothstep(0.012, 0.0, abs(d + bev)) * 0.55);
    c += vec3(0.9, 1.0, 1.0) * smoothstep(0.012 + px, 0.0, abs(d)) * 0.42; c = mix(c, c * vec3(1.5, 0.45, 0.40) + vec3(0.18, 0.01, 0.0), sat(uMode.z * uTimer.w)); c += sky * uAlarm.y * 0.5;
    if (t < 0.998) c += vec3(0.55, 0.95, 1.0) * smoothstep(0.07, 0.0, crack) * 1.4 * (1.0 - abs(2.0 * t - 1.0));
    // Powder falling from the break.
    float powder = 0.0; if (t < 0.85) { vec2 s = q * 46.0 + vec2(0.0, t * t * 60.0); vec2 id = floor(s); float dd = dOld(P + vec2(0.0, t * t * 1.1 * cap)); powder = smoothstep(0.35, 0.0, length(fract(s) - 0.5)) * step(0.70, hash1(id)) * smoothstep(0.02, -0.02, dd) * smoothstep(0.85, 0.3, t) * smoothstep(0.02, 0.15, t); }
    float moat = smoothstep(0.20, 0.0, d) * 0.46 * (1.0 - a); return vec4(c * a + vec3(0.60, 0.88, 0.95) * powder * (1.0 - a), max(a + (1.0 - a) * powder * 0.8, moat));
}
