// Prism. A marble wall in the sun. A beam enters a cut prism and leaves as colours; the hour is ink-blue crystal whose
// edges take the light apart as well and throw it on the stone. The window's shadow crosses the wall with the day.
//@hero layout=stack set=geo pen=0.185 condense=1.08 track=0.13 leading=0.12 change=0.95 stagger=0.10 small=0.15 cap=0.41 rise=0.42 label=1.0
//@post exposure=1.0 bloom=0.30 threshold=1.15 knee=0.5 radius=0.66 vignette=0.10 grain=0.010 saturation=1.08 contrast=0.05
//@common
vec3 sunC() { float s = uDay.y; vec3 c = mix(vec3(1.10, 0.86, 0.66), vec3(1.0, 0.985, 0.95), smoothstep(0.0, 0.5, s)); c = mix(vec3(0.50, 0.58, 0.78), c, smoothstep(-0.28, 0.05, s)); return mix(c, vec3(1.18, 0.96, 0.78), uAlarm.y); }
float light_() { return mix(0.58, 1.0, smoothstep(-0.30, 0.20, uDay.y)); }
/** The prism: centre px, side px, turn. */
vec4 prismAt() { float land = step(uOut.y, uOut.x), W = min(uOut.x, uOut.y); vec2 c = mix(vec2(0.50 * uOut.x, min(uHero.y + uHero.w + 0.265 * W, uOut.y - 0.10 * W)), vec2(uHero.x + uHero.z + 0.22 * W, uOut.y * 0.74), land); float turn = 0.10 * sin(uT.z * 0.13) + uTilt.x * 0.10 + uMode.w * uWatch.x * PI / 30.0; return vec4(c, 0.150 * W, turn); }
//@bake marble size=screen scale=1 format=rgba8 tile=160
// Statuario: r grey clouds, g veins, b fine crystal sparkle, a warmth.
void main() {
    vec2 p = here() / min(uOut.x, uOut.y); vec2 w = vec2(fbm(p * 1.7 + 3.0, 6), fbm(p * 1.7 + 17.0, 6)); vec2 q = p + w * 0.55; float v = 0.0;
    float a = abs(gnoise(rot(0.65) * q * vec2(1.5, 3.4) + 2.0)); v += pow(sat(1.0 - a * 7.5), 2.6) * smoothstep(-0.20, 0.45, gnoise(q * 1.3 + 9.0)); a = abs(gnoise(rot(0.80) * (q + w * 0.25) * vec2(3.2, 6.5) + 7.0)); v += 0.55 * pow(sat(1.0 - a * 9.0), 2.2) * smoothstep(0.0, 0.5, gnoise(q * 2.1 + 4.0)); a = abs(gnoise((p + w * 0.2) * 13.0 + 1.0)); v += 0.16 * pow(sat(1.0 - a * 6.0), 2.0) * smoothstep(0.05, 0.4, gnoise(p * 3.0 + 20.0));
    float cl = smoothstep(-0.35, 0.75, fbm(q * vec2(1.2, 2.0) + 11.0, 6) + 0.25 * v); o = vec4(cl, sat(v), smoothstep(0.80, 1.0, vnoise(here() / uOut.z * 1.7)), sat(0.5 + fbm(p * 2.4 + 30.0, 4)));
}
//@back scale=0.5
float win(vec2 p, float soft) {
    // Tall panes with bars, sheared by the sun's angle; leaves move in front of them.
    vec2 g = p * vec2(1.55, 0.92); vec2 f = abs(fract(g) - 0.5); vec2 id = floor(g); float pane = smoothstep(0.455 + soft, 0.455 - soft, f.x) * smoothstep(0.470 + soft, 0.470 - soft, f.y); vec2 b = abs(fract(g * vec2(2.0, 3.0)) - 0.5); pane *= mix(1.0, smoothstep(0.012, 0.012 + soft * 2.0, 0.5 - b.x) * smoothstep(0.018, 0.018 + soft * 2.0, 0.5 - b.y), 0.85); return pane * step(-0.5, id.x) * step(id.x, 0.5);
}
vec3 fan(vec2 P, vec4 pr, float U, float open_, out float beam) {
    // White in from the upper left, colours out to the lower right.
    float in_a = -0.42 + 0.16 * sin((uDay.x - 0.5) * PI) + 0.05 * sin(uT.z * 0.09); vec2 di = vec2(cos(in_a), sin(in_a)), o0 = pr.xy - di * pr.z * 0.18; vec2 r = P - o0; float along = dot(r, di), across = dot(r, vec2(-di.y, di.x)); beam = smoothstep(6.0 * uOut.z, 2.5 * uOut.z, abs(across)) * step(along, 0.0) + 0.16 * exp(-abs(across) / (13.0 * uOut.z)) * step(along, 0.0);
    vec2 o1 = pr.xy + di * pr.z * 0.16; r = P - o1; float a0 = in_a - 0.72 - 0.10 * sin(uClock.z / 60.0 * TAU), a = atan(r.y, r.x) - a0, l = length(r); float x = 0.5 - a / open_; float w = smoothstep(-0.06, 0.06, x) * smoothstep(1.06, 0.94, x) * smoothstep(pr.z * 0.25, pr.z * 0.6, l); return spectrum(sat(x)) * w * (0.35 + 0.65 * exp(-l / U * 0.55));
}
// The light that falls on the wall: sun through the window, the crystal's shadow and colours, the beam and its rainbow.
vec4 back(vec2 P) {
    vec2 uv = P / uOut.xy; float U = unitPx(), W = min(uOut.x, uOut.y), li = light_(); vec3 sun = sunC();
    // The sun through the window: a slanted patch that travels with the day.
    float s = (uDay.x - 0.5) * 2.0; vec2 p = P / W; p = vec2(p.x - s * 0.95 + (p.y - 0.8) * (0.42 + s * 0.35) - 0.10, p.y * 0.52 + 0.04); float leaf = texture(uFbm, P / W * vec2(0.62, 0.50) + vec2(uT.z * 0.0035, 0.004 * sin(uT.z * 0.7))).r; float w = win(p, 0.012) * mix(0.30, 1.0, smoothstep(0.40, 0.55, leaf + 0.10 * smoothstep(1.0, 0.3, uv.y))); w = mix(w, 0.62, 1.0 - smoothstep(-0.25, 0.12, uDay.y)); w = mix(w, 1.0, uAlarm.y * 0.6);
    vec3 amb = mix(vec3(0.62, 0.67, 0.78), vec3(0.74, 0.76, 0.80), li) * mix(0.72, 0.94, li), c = amb + sun * w * 0.40 * li + 0.05;
    // Shadow and light of the crystal figures: tinted, split into colours along its edge.
    vec2 L = normalize(vec2(0.62 - s * 0.7, -0.80)) * vec2(uOut.y / uOut.x, 1.0) * 0.0165; float k = 0.75 + 0.25 * w; vec3 sh = vec3(textureLod(uGlyphs, uv - L * 0.86, 2.6).a, textureLod(uGlyphs, uv - L, 2.6).a, textureLod(uGlyphs, uv - L * 1.16, 2.6).a); float sf = textureLod(uGlyphs, uv - L * 0.55, 4.4).a; c *= 1.0 - (sh * vec3(0.46, 0.40, 0.26) * k + sf * vec3(0.20, 0.18, 0.13)) * mix(0.7, 1.0, li);
    float a0 = textureLod(uGlyphs, uv - L * 1.45, 1.8).a; for (int i = 0; i < 6; i++) { float x = (float(i) + 0.5) / 6.0, a1 = textureLod(uGlyphs, uv - L * mix(1.68, 2.9, x), 1.8).a; c += spectrum(x) * max(a1 - a0, 0.0) * 0.85 * li * k; a0 = a1; }
    // Beam and rainbow. A timer closes the fan; an event opens it.
    float beam, op = mix(0.62, 0.08 + 0.54 * uTimer.x, uMode.z * uTimer.z) * (1.0 + 0.1 * exp(-uBeat.x * 3.0) * uMode.x + 0.9 * uAlarm.y + 0.35 * uPulse2.y); vec3 f = fan(P, prismAt(), U, op, beam); c += c * f * 1.05 * li * (0.88 + 0.24 * texture(uFbm, P / U * 0.5).r) + f * 0.13 + vec3(1.0, 0.99, 0.95) * beam * 0.62 * li;
    if (uPulse.z < 3.0) { float wv = length(P - uPulse.xy) / U - uPulse.z * 1.25; c += spectrum(sat(0.5 + wv * 6.0)) * exp(-wv * wv * 260.0) * exp(-uPulse.z * 2.0) * uPulse.w * 0.42; }
    return vec4(c, 1.0);
}
//@main
vec3 world(vec2 P) {
    vec2 uv = P / uOut.xy; vec4 m = texture(b_marble, uv); vec3 stone = mix(vec3(0.800, 0.800, 0.795), vec3(0.655, 0.665, 0.690), m.r * 0.62); stone = mix(stone, vec3(0.300, 0.315, 0.350), m.g * 0.62); stone = mix(stone, stone * vec3(1.03, 0.99, 0.93), m.a * 0.35); vec3 c = stone * texture(uBack, uv).rgb;
    vec4 pr = prismAt(); vec2 q = rot(pr.w) * (P - pr.xy) / pr.z; if (dot(q, q) > 2.4) return c;
    float li = light_(); vec3 amb = mix(vec3(0.62, 0.67, 0.78), vec3(0.74, 0.76, 0.80), li) * mix(0.72, 0.94, li); float d = max(abs(q.x) * 0.866 + q.y * 0.5, -q.y) - 0.62; vec2 qs = rot(pr.w) * (P - pr.xy + vec2(-9.0, 12.0) * uOut.z) / pr.z; float ds = max(abs(qs.x) * 0.866 + qs.y * 0.5, -qs.y) - 0.62; c *= 1.0 - 0.30 * smoothstep(0.16, -0.10, ds) * step(0.0, d);
    float a = fill(d * pr.z / uPx); if (a > 0.0) {
        // Three facets seen from the end, clear glass with fire inside.
        vec2 n0 = q.y < -0.0 && -q.y > abs(q.x) * 0.866 + q.y * 0.5 ? vec2(0.0, -1.0) : vec2(sign(q.x) * 0.866, 0.5); float e = -d; float bev = smoothstep(0.15, 0.10, e); float seam = min(min(abs(q.x) * 1.0, 9.0), 9.0); vec2 off = n0 * mix(0.05, 0.38, bev) * pr.z; vec3 g; vec2 b = (P - off) / uOut.xy; vec4 mm = texture(b_marble, b); vec3 st = mix(vec3(0.86), vec3(0.60, 0.64, 0.72), mm.r) * (1.0 - 0.45 * mm.g); g = st * mix(0.86, 0.62, bev) * amb * 1.05;
        float h = atan(q.y, q.x) / TAU + 0.15 * length(q) + pr.w * 0.4 + uTilt.x * 0.2; g += (spectrum(fract(h * 2.0 + 0.1)) - 0.25) * (0.16 + 0.34 * bev) * li; float inner = abs(dot(q, normalize(vec2(1.0, 0.35))) - 0.10); g += vec3(1.0) * smoothstep(0.05, 0.0, inner) * 0.45; g += vec3(1.0) * bev * sat(dot(n0, normalize(vec2(-0.55, 0.83)))) * 0.55; g *= mix(1.0, 0.72, bev * sat(dot(n0, vec2(0.3, -0.95)))); g = mix(g, vec3(0.20, 0.24, 0.34), smoothstep(0.018, 0.0, abs(e - 0.125)) * 0.35); g += vec3(0.9) * smoothstep(0.022, 0.0, e) * 0.5; c = mix(c, g, a);
    }
    return c;
}
//@numerals
// Ink-blue lead crystal with a wide polished bevel. It darkens with thickness, so the figures read like print, and its
// bevels split what they bend.
vec4 numeral(vec2 P) {
    Ink k = inkNew(P); float cap = k.cap, px = uPx / cap, t = k.t, d = melt(P); if (t < 0.998) { float f = abs(fract((P.x + P.y) / cap * 3.0 + k.seed) - 0.5) * 2.0; d += 0.05 * f * sin(t * PI); }
    float a = fill(d / px); if (a <= 0.0) return vec4(0.0); vec2 e2 = vec2(1.5 * px + 0.004, 0.0); vec2 gr = t > 0.998 ? vec2(dNew(P + e2.xy * cap) - dNew(P - e2.xy * cap), dNew(P + e2.yx * cap) - dNew(P - e2.yx * cap)) / (2.0 * e2.x) : meltGrad(P, e2.x * cap) / (2.0 * e2.x);
    float B = 0.046, pw = px / B, x = sat(-d / B), bev = smoothstep(1.0, 1.0 - max(0.07, 1.7 * pw), x), rid = smoothstep(max(0.05, 1.4 * pw), 0.0, abs(-d / B - 0.97)) * min(1.0, 0.05 / (0.6 * pw)); vec3 n = normalize(vec3(gr * bev * 1.05, 1.0)); float thick = mix(1.0, 0.25 + 0.75 * x, bev);
    vec3 base; vec2 o = -n.xy * cap * 0.30; base.r = behind(P + o * 0.85).r; base.g = behind(P + o).g; base.b = behind(P + o * 1.18).b;
    vec3 tint = exp(-thick * mix(vec3(3.9, 3.2, 1.45), vec3(1.2, 3.6, 3.6), sat(uMode.z * uTimer.w))); vec3 c = base * tint; vec3 V = vec3(0.0, 0.0, 1.0), L = normalize(vec3(-0.50 + uTilt.x * 0.9, 0.78 + uTilt.y * 0.5, 0.62)); float nl = sat(dot(n, L));
    // Fire in the bevel: the hue runs with the edge's direction and the tilt.
    float ang = atan(gr.y, gr.x) / TAU; vec3 fire = spectrum(abs(fract(ang + uTilt.x * 0.18 + P.y / uOut.y * 0.4 + uClock.z / 60.0) * 2.0 - 1.0)); /* there and back: red never meets violet */ c += fire * bev * (0.12 + 0.50 * pow(nl, 3.0)) * light_(); c += vec3(1.0) * bev * pow(nl, 7.0) * 0.85; c += vec3(0.75, 0.85, 1.0) * rid * 0.30 * (0.35 + 0.65 * nl);
    // The window mirrored in the flat face.
    vec2 r = (P / uOut.xy + uTilt.xy * 0.06); float refl = smoothstep(0.02, 0.0, abs(fract(r.x * 1.1 + r.y * 0.55) - 0.42) - 0.075); c += vec3(0.62, 0.72, 0.95) * refl * (1.0 - bev) * 0.085; c = mix(c, c * 0.5, smoothstep(0.010 + px, 0.0, abs(d + 0.003)) * 0.6); c += vec3(0.8, 0.9, 1.0) * smoothstep(0.02, 0.0, abs(t - 0.5) - 0.47) * step(t, 0.998) * 0.0; return vec4(c * a, a);
}
