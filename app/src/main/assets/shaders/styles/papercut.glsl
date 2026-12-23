// Papercut. A valley in a shadow box: every hill, cloud and tree is a sheet of card with its own soft shadow. The sky
// keeps the real hour, from ink blue to peach to noon; a mill turns once a minute. The numerals are stacked card.
//@hero layout=stack set=geo pen=0.235 condense=1.16 track=0.09 leading=0.085 change=0.90 stagger=0.09 small=0.15 cap=0.42 rise=0.34 label=1.05
//@post exposure=1.0 bloom=0.10 threshold=1.4 radius=0.6 vignette=0.10 grain=0.012 saturation=1.05 contrast=0.05
//@common
const float MILL = 0.85; // where the mill stands, share of the width: clear of the date
// Six palettes round the day: 0 night, 1 dawn, 2 morning, 3 noon, 4 sunset, 5 dusk.
// An alarm brings the dawn: from whatever hour of the night it is, onwards. By day there is nothing to bring.
float dayAt() { float h = uClock.x > 18.5 ? uClock.x - 24.0 : uClock.x; return mod(mix(h, max(h, 6.6), uAlarm.y), 24.0); }
// Rows: 0 sky top, 1 sky foot, 2 far hill, 3 near hill, 4 cloud, 5 numerals face, 6 numerals under-sheets, 7 sun or moon
const ivec3 T[48] = ivec3[48](
        ivec3(0x12, 0x18, 0x3A), ivec3(0x5E, 0x5B, 0x96), ivec3(0x86, 0xC5, 0xDA), ivec3(0x6F, 0xBE, 0xE0), ivec3(0x6B, 0x5F, 0xA6), ivec3(0x2C, 0x2C, 0x66),
        ivec3(0x2B, 0x35, 0x66), ivec3(0xF7, 0xB2, 0x8C), ivec3(0xF6, 0xE3, 0xBE), ivec3(0xD9, 0xF0, 0xEA), ivec3(0xFB, 0x9A, 0x62), ivec3(0xC5, 0x6B, 0x86),
        ivec3(0x34, 0x43, 0x74), ivec3(0xC9, 0x8A, 0x9A), ivec3(0x9F, 0xC4, 0xA2), ivec3(0x96, 0xC9, 0x9C), ivec3(0xC4, 0x73, 0x7E), ivec3(0x6B, 0x55, 0x8C),
        ivec3(0x13, 0x1C, 0x36), ivec3(0x55, 0x45, 0x63), ivec3(0x3C, 0x7D, 0x66), ivec3(0x2E, 0x86, 0x62), ivec3(0x5A, 0x38, 0x5C), ivec3(0x25, 0x22, 0x4A),
        ivec3(0x3C, 0x48, 0x7E), ivec3(0xFB, 0xDC, 0xC8), ivec3(0xFD, 0xF7, 0xEC), ivec3(0xFF, 0xFF, 0xFA), ivec3(0xFC, 0xC6, 0xA0), ivec3(0x9C, 0x6C, 0xA0),
        ivec3(0xFD, 0xF3, 0xDC), ivec3(0xFF, 0xFB, 0xF2), ivec3(0xF4, 0x6A, 0x45), ivec3(0xF2, 0x5E, 0x3C), ivec3(0xFF, 0xF6, 0xE4), ivec3(0xFF, 0xF0, 0xD6),
        ivec3(0xF0, 0xA0, 0x4C), ivec3(0xE8, 0x6A, 0x5C), ivec3(0xFB, 0xC2, 0x5E), ivec3(0xFC, 0xC4, 0x50), ivec3(0xE2, 0x4E, 0x5A), ivec3(0xF2, 0x7A, 0x5E),
        ivec3(0xFB, 0xF2, 0xD4), ivec3(0xFF, 0xD7, 0x9A), ivec3(0xFF, 0xD2, 0x5C), ivec3(0xFF, 0xDC, 0x62), ivec3(0xFF, 0xB0, 0x4E), ivec3(0xFF, 0x9C, 0x6A));
const float K[7] = float[7](0.0, 6.4, 9.0, 12.5, 18.2, 20.3, 24.0);
vec3 pal(int row, float h) {
    int i = 0; for (int k = 0; k < 6; k++) if (h >= K[k]) i = k; float f = smoothstep(0.0, 1.0, (h - K[i]) / (K[i + 1] - K[i]));
    if (i == 0) f = smoothstep(0.72, 1.0, (h - K[0]) / (K[1] - K[0])); if (i == 5) f = smoothstep(0.0, 0.45, (h - K[5]) / (K[6] - K[5]));
    vec3 a = vec3(T[row * 6 + i]) / 255.0, b = vec3(T[row * 6 + (i + 1) % 6]) / 255.0, m = mix(a, b, f); return m * m * (0.70 + 0.30 * m);
}
float horizon() { return uOut.y * mix(0.36, 0.30, step(uOut.y, uOut.x)); }
float wideUp(float w) { return mix(1.0, w, step(uOut.y, uOut.x)); }
float dayPart() { float h = dayAt(); return smoothstep(5.4, 6.4, h) * (1.0 - smoothstep(19.0, 20.0, h)); }
/** Sun or moon. As a timer runs the sun goes down behind the hills. */
vec2 bodyAt() {
    float W = min(uOut.x, uOut.y), hz = horizon(), day = sat((dayAt() - 5.6) / 13.6);
    vec2 sun = vec2(mix(0.10, 0.90, day) * uOut.x, hz + (0.10 + 1.02 * sin(day * PI) * wideUp(0.55)) * W), moon = vec2(0.22 * uOut.x, hz + 1.18 * W * wideUp(0.5));
    return mix(mix(moon, sun, step(0.5, dayPart())), vec2(0.5 * uOut.x, hz + mix(-0.14, 0.72, uTimer.x) * W * wideUp(0.6)), smoothstep(0.0, 1.0, uMode.z * uTimer.z));
}
/** Cloud i: place in px, size in px, depth. They hang on threads and pass. */
vec4 cloudAt(float i) {
    vec4 r = hash4(i + 61.0); float W = min(uOut.x, uOut.y);
    vec2 at = vec2((fract(r.x + uWatch.z * mix(0.006, 0.016, r.z)) * 1.5 - 0.25) * uOut.x, horizon() + (0.20 + 1.35 * fract(i * 0.381 + 0.1) * wideUp(0.6)) * W + 3.0 * uOut.z * sin(uT.z * 0.5 + i));
    return vec4(at + uTilt.xy * uOut.z * 7.0 * r.z, mix(0.070, 0.135, r.z) * W, r.z);
}
/** Bird i: place in px, how far its wings are down. */
vec3 birdAt(float i) { float t = fract(uT.z * 0.012 + i * 0.022); return vec3(mix(-0.1, 1.1, t) * uOut.x, horizon() + (0.40 + 0.05 * i + 0.03 * sin(t * 20.0 + i)) * min(uOut.x, uOut.y), abs(fract(uT.z * (1.3 + 0.2 * i)) - 0.5) * 1.8 - 0.25); }
/** The mill's hub (px) and the turn of its sails: once a minute, faster when time presses. */
vec4 millAt() {
    float W = min(uOut.x, uOut.y), x = MILL * uOut.x / W, y = -0.205 + 0.050 * (sin(x * 3.4 + 2.2) * 0.55 + sin(x * 7.82 + 3.74) * 0.25 + sin(x * 2.04 + 6.82) * 0.35) - 0.012, an = -uClock.z / 60.0 * TAU - (uMode.w * uWatch.x + uAlarm.z * uAlarm.y * 2.0 + uMode.z * (1.0 - uTimer.x) * 30.0) * 0.8;
    return vec4(vec2(x, y + 0.150) * W + vec2(0.0, horizon()) + uTilt.xy * uOut.z * 9.0, cos(an), sin(an));
}
//@frame
// The hour's colours.
vec3 kTop = pal(0, dayAt());
vec3 kFoot = pal(1, dayAt());
vec3 kFar = pal(2, dayAt());
vec3 kNear = pal(3, dayAt());
vec3 kFace = pal(5, dayAt());
vec3 kUnder = pal(6, dayAt());
vec3 kSun = pal(7, dayAt());
vec4 kBody = vec4(bodyAt(), dayPart(), 1.0 - smoothstep(-0.25, 0.10, sin((dayAt() - 6.0) / 12.0 * PI)));
vec4 kRing = 0.006 * sin(uT.z * 0.4 + vec4(1.0, 2.0, 3.0, 4.0));
//@bake sheets size=screen scale=1 format=rgba8 mips=1 tile=256
// Cut-outs, one per channel, far to near: r far hills, g middle hills with trees, b near hills with houses, a front grass.
float hills(float x, float f, float s) { return sin(x * f + s) * 0.55 + sin(x * f * 2.3 + s * 1.7) * 0.25 + sin(x * f * 0.6 + s * 3.1) * 0.35; }
float firTree(vec2 q, float h) { float y = q.y / h; if (y < 0.0 || y > 1.0) return 1.0; float f = fract(y * 3.0 + 0.001), w = (1.0 - y * 0.82) * 0.24 * (1.05 - 0.55 * f) * step(0.14, y); return (abs(q.x) / h - max(w, 0.022 * step(y, 0.2))) * h; }
float roundTree(vec2 q, float h) { return min(length(q - vec2(0.0, h * 0.68)) - h * 0.32, max(abs(q.x) - h * 0.035, abs(q.y - h * 0.25) - h * 0.25)); }
float house(vec2 q, float s) { q /= s; float b = max(abs(q.x) - 0.5, abs(q.y - 0.35) - 0.35), r = max(abs(q.x) * 0.72 + (q.y - 1.18) * 0.70, 0.66 - q.y), ch = max(abs(q.x - 0.28) - 0.07, abs(q.y - 1.05) - 0.17), w = max(abs(abs(q.x) - 0.22) - 0.085, abs(q.y - 0.42) - 0.12); return max(min(min(b, r), ch), -w) * s; }
void main() {
    vec2 P = here(); float W = min(uOut.x, uOut.y), hz = horizon(); vec2 p = vec2(P.x, P.y - hz) / W; float px = uPx / W; vec4 c = vec4(1.0);
    float h0 = 0.030 + 0.060 * hills(p.x, 4.2, 1.0), h1 = -0.075 + 0.055 * hills(p.x, 5.1, 4.0), h2 = -0.205 + 0.050 * hills(p.x, 3.4, 2.2), h3 = -0.395 + 0.040 * hills(p.x, 4.0, 5.5);
    float d0 = p.y - h0, d1 = p.y - h1, d2 = p.y - h2, d3 = p.y - h3; float L = uOut.x / W;
    for (float i = 0.0; i < 15.0; i++) { vec4 r = hash4(i + 3.0); float x = r.x * L, y = -0.075 + 0.055 * hills(x, 5.1, 4.0) - 0.006; d1 = min(d1, r.w < 0.65 ? firTree(p - vec2(x, y), 0.055 + 0.035 * r.y) : roundTree(p - vec2(x, y), 0.050 + 0.025 * r.y)); }
    for (float i = 0.0; i < 6.0; i++) { vec4 r = hash4(i + 40.0); float x = (0.10 + 0.13 * i + 0.05 * r.x) * L; if (abs(x - MILL * L) < 0.10) continue; float y = -0.205 + 0.050 * hills(x, 3.4, 2.2) - 0.012; d2 = min(d2, r.w < 0.62 ? house(p - vec2(x, y), 0.058 + 0.016 * r.y) : firTree(p - vec2(x, y), 0.115 + 0.05 * r.y)); }
    // The mill's tower (its sails turn in the scene).
    { float x = MILL * L, y = -0.205 + 0.050 * hills(x, 3.4, 2.2) - 0.012; vec2 q = p - vec2(x, y); d2 = min(d2, max(abs(q.x) - mix(0.036, 0.022, sat(q.y / 0.15)), abs(q.y - 0.075) - 0.075)); d2 = min(d2, max(length(q - vec2(0.0, 0.150)) - 0.025, 0.150 - q.y)); d2 = max(d2, -(length((q - vec2(0.0, 0.055)) * vec2(1.6, 1.0)) - 0.012)); }
    for (float i = 0.0; i < 46.0; i++) { vec4 r = hash4(i + 90.0); float x = r.x * L, y = -0.395 + 0.040 * hills(x, 4.0, 5.5); vec2 q = p - vec2(x, y - 0.01); float h = 0.035 + 0.055 * r.y; float b = (r.z - 0.5) * 0.9; float t = sat(q.y / h); d3 = min(d3, max(abs(q.x - b * h * t * t) - 0.0052 * (1.0 - t * 0.85), abs(q.y - h * 0.5) - h * 0.5)); if (r.w > 0.72) d3 = min(d3, length(q - vec2(b * h, h)) - 0.0085); }
    o = vec4(smoothstep(px, -px, d0), smoothstep(px, -px, d1), smoothstep(px, -px, d2), smoothstep(px, -px, d3));
}
//@bake card size=512x512 format=rg8 mips=1 wrap=repeat
void main() { vec2 p = bakeUv() * 32.0; float n = 0.0, a = 0.5, per = 32.0; vec2 q = p; for (int i = 0; i < 4; i++) { vec2 c = floor(q), f = fract(q); f = f * f * (3.0 - 2.0 * f); n += a * mix(mix(hash1(mod(c, per)), hash1(mod(c + vec2(1, 0), per)), f.x), mix(hash1(mod(c + vec2(0, 1), per)), hash1(mod(c + vec2(1, 1), per)), f.x), f.y); q *= 2.0; per *= 2.0; a *= 0.6; } o = vec4(n * 0.95, 0.0, 0.0, 1.0); }
//@main
float card(vec2 P) { return 0.955 + 0.09 * (texture(b_card, P / uOut.z / 150.0).r - 0.5) * 2.0 * 0.6; }
/** The numerals' own shadow on everything behind them. */
vec3 figureShade(vec2 uv) { vec2 off = vec2(-0.010, 0.0085) + uTilt.xy * 0.006; return 1.0 - (0.22 * textureLod(uGlyphs, uv + off * 0.5, 2.0).a + 0.30 * textureLod(uGlyphs, uv + off, 3.4).a) * vec3(1.0, 0.93, 0.82); }
vec3 sheet(vec3 c, float a, float sh, vec3 k, vec2 P, float lift_) {
    // Shadow first, then the card with a lit upper edge.
    c *= 1.0 - 0.40 * sat(sh) * (1.0 - a) * vec3(1.0, 0.92, 0.80); return mix(c, k * card(P), a);
}
vec3 sky(vec2 P, float W, float hz) {
    vec2 body = kBody.xy; float isDay = kBody.z, dark = kBody.w, sd = length(P - body) / W, paper = card(P); vec3 c = mix(kFoot, kTop, smoothstep(0.0, 0.95, (P.y - hz) / (uOut.y - hz))), ringC = mix(kFoot, kSun, 0.5);
    // Concentric sheets round the sun, each a step lighter.
    vec4 d4 = (sd - (0.095 + 0.135 * vec4(1.0, 2.0, 3.0, 4.0) + kRing)) * W, a4 = clamp(0.5 - d4 / uPx, 0.0, 1.0), s4 = smoothstep(9.0 * uOut.z, 0.0, d4) * (1.0 - a4); float p2 = card(P + 270.0) * 1.02;
    for (int i = 3; i >= 0; i--) { c *= 1.0 - 0.10 * s4[i]; c = mix(c, mix(c, ringC, 0.19) * ((i & 1) == 0 ? p2 : paper * 1.02), a4[i]); }
    // Stars on threads by night.
    if (dark > 0.0) { vec2 g = P / uOut.z / 58.0, id = floor(g); vec4 r = hash4(dot(id, vec2(1.0, 37.0)) + 8.0); if (r.x < 0.42 && P.y > hz + 0.25 * W) { vec2 q = (fract(g) - 0.25 - 0.5 * r.yz) * 58.0 * uOut.z; float l = length(q), R = mix(3.4, 7.0, r.w) * uOut.z; if (l < R + 2.0 * uPx) { q = rot(0.5 * sin(uT.z * 0.6 + r.w * 9.0)) * q; float st = l - R * (0.62 + 0.38 * cos(atan(q.x, q.y) * 5.0)); c = mix(c, vec3(0.95, 0.86, 0.60) * paper, fill(st / uPx) * dark); } } }
    // Sun or moon, two sheets.
    float R = mix(0.078, 0.095, isDay) * W, d = sd * W - R; if (d < 16.0 * uOut.z) {
        c *= 1.0 - 0.22 * smoothstep(8.0 * uOut.z, 0.0, length(P - body + vec2(-3.0, 5.0) * uOut.z) - R) * step(0.0, d); vec3 k = kSun * paper; k = mix(k, k * 0.93, fill((sd * W - R * 0.72) / uPx) * 0.6);
        if (isDay < 0.5) { k = mix(k, k * 0.86, fill((length(P - body - vec2(0.030, 0.022) * W) - 0.016 * W) / uPx)); k = mix(k, k * 0.86, fill((length(P - body + vec2(0.026, 0.012) * W) - 0.022 * W) / uPx)); }
        c = mix(c, k, fill(d / uPx)); }
    return c;
}
vec3 world(vec2 P) {
    float W = min(uOut.x, uOut.y), hz = horizon(); vec2 uv = P / uOut.xy, tilt = uTilt.xy * uOut.z / uOut.xy, sh = vec2(-0.0045, 0.0060) * vec2(uOut.y / uOut.x, 1.0) * 0.55;
    vec2 u0 = uv - tilt * 2.0, u1 = uv - tilt * 5.0, u2 = uv - tilt * 9.0, u3 = uv - tilt * 15.0; float breeze = sin(uT.z * 1.1 + uv.x * 14.0) * 0.0011;
    float a0 = texture(b_sheets, u0).r, a1 = texture(b_sheets, u1).g, a2 = texture(b_sheets, u2).b, a3 = texture(b_sheets, u3 + vec2(breeze, 0.0)).a, near2 = max(a2, a3);
    // No sky behind the hills, and nothing at all behind the grass.
    vec3 c = max(max(a0, a1), near2) > 0.999 ? kFoot : sky(P, W, hz);
    if (max(a1, near2) < 0.999) c = sheet(c, a0, textureLod(b_sheets, u0 - sh, 3.6).r, mix(kFar, kFoot, 0.28), P, 0.0);
    if (near2 < 0.999) c = sheet(c, a1, textureLod(b_sheets, u1 - sh * 1.2, 3.6).g, mix(kFar, kNear, 0.38), P + 77.0, 0.0);
    if (a3 < 0.999) {
        c = sheet(c, a2, textureLod(b_sheets, u2 - sh * 1.4, 3.8).b, mix(kFar, kNear, 0.72), P + 31.0, 0.0);
        // Lit windows by night: what is behind the cut-out is a lamp.
        if (kBody.w > 0.0 && uv.y * uOut.y < hz - 0.02 * W) c = mix(c, vec3(1.0, 0.70, 0.28), sat((1.0 - a2) * textureLod(b_sheets, u2, 4.6).b * 1.6 - 0.75) * smoothstep(0.15, -0.25, sin((dayAt() - 6.0) / 12.0 * PI)));
    }
    c = sheet(c, a3, a3 < 0.999 ? textureLod(b_sheets, u3 - sh * 2.0, 4.2).a : 0.0, kNear, P + 13.0, 0.0); if (a3 > 0.5) c *= mix(1.0, 0.72, smoothstep(0.42, 0.0, uv.y / (hz / uOut.y)) * 0.6);
    return c * figureShade(uv);
}
//@sprites hung count=9 fixed=1 blend=over
// What hangs in front of the sky: five clouds, three birds, and the sails of the mill. Drawn apart, so that they cost
// nothing where they are not.
VARY vec2 vP; flat VARY vec4 vK; flat VARY vec3 vC; flat VARY vec3 vHub; flat VARY float vKind;
//@vert
void main() {
    float W = min(uOut.x, uOut.y), i = float(gl_InstanceID), h = dayAt(); vec2 at, size; vHub = vec3(0.0);
    if (gl_InstanceID < 5) { vKind = 0.0; vK = cloudAt(i); vC = pal(4, h); at = vK.xy + vec2(0.14 * vK.z, 0.0); size = vec2(1.14, 0.56) * vK.z + 12.0 * uOut.z; }
    else if (gl_InstanceID < 8) { vKind = 1.0; vK = vec4(birdAt(i - 5.0), 0.0); vC = pal(3, h) * 0.55; at = vK.xy; size = vec2(0.026 * W + 2.0); }
    else { vKind = 2.0; vK = millAt(); vC = pal(3, h) * 0.72; vHub = pal(7, h); at = vK.xy; size = vec2(0.125 * W); }
    vP = at + corner() * size; gl_Position = place(vP);
}
//@frag
float card(vec2 P) { return 0.955 + 0.09 * (texture(b_card, P / uOut.z / 150.0).r - 0.5) * 2.0 * 0.6; }
/** The numerals' own shadow on everything behind them. */
vec3 figureShade(vec2 uv) { vec2 off = vec2(-0.010, 0.0085) + uTilt.xy * 0.006; return 1.0 - (0.22 * textureLod(uGlyphs, uv + off * 0.5, 2.0).a + 0.30 * textureLod(uGlyphs, uv + off, 3.4).a) * vec3(1.0, 0.93, 0.82); }
float cloudD(vec2 q, float s) { q /= s; float d = length(q) - 0.50; d = min(d, length(q - vec2(0.55, -0.12)) - 0.36); d = min(d, length(q + vec2(0.56, 0.14)) - 0.34); d = min(d, length(q - vec2(1.0, -0.26)) - 0.22); return max(d, -q.y - 0.42) * s; }
/** The sails: four spars, each with a lattice. */
float sailsD(vec2 q) { float d = 9.0; for (int i = 0; i < 4; i++) { q = vec2(q.y, -q.x); vec2 v = q - vec2(0.0125, 0.063); d = min(d, min(max(abs(q.x) - 0.0026, abs(q.y - 0.052) - 0.052), max(sdBox(v, vec2(0.0105, 0.036)), -(max(abs(fract(v.y / 0.012) - 0.5) * 0.012 - 0.0038, abs(v.x) - 0.0072))))); } return d; }
vec4 sprite() {
    float W = min(uOut.x, uOut.y), a, shade; vec2 q = vP - vK.xy; vec3 c = vC;
    if (vKind < 0.5) { float s = vK.z; a = fill(cloudD(q, s) / uPx); shade = 0.22 * smoothstep(9.0 * uOut.z, -3.0 * uOut.z, cloudD(q + vec2(-4.0, 7.0) * uOut.z, s)); c *= card(vP + vK.w * 300.0) * (0.96 + 0.05 * smoothstep(-s * 0.3, s * 0.3, q.y)); }
    else if (vKind < 1.5) { q /= 0.022 * W; float x = abs(q.x); a = fill(max(abs(q.y - vK.z * x) - 0.20 * (1.0 - x), x - 1.0) * 0.022 * W / uPx); shade = 0.0; }
    else { float d = sailsD(mat2(vK.z, vK.w, -vK.w, vK.z) * q / W) * W, hub = fill((length(q) - 0.0065 * W) / uPx); a = fill(d / uPx); shade = 0.25 * smoothstep(5.0 * uOut.z, 0.0, d); c = mix(c * card(vP), vHub, hub); a = max(a, hub); }
    return vec4(c * figureShade(vP / uOut.xy) * a, 1.0 - (1.0 - a) * (1.0 - shade));
}
//@numerals reach=0.10
// Four sheets of card, glued one on the other, each a little smaller. New figures drop into place sheet by sheet.
vec4 numeral(vec2 P) {
    Ink n = inkNew(P); float cap = n.cap, px = uPx / cap, step_ = n.slot >= 8 ? 0.030 : 0.0215, t = n.t, warn = sat(uMode.z * uTimer.w); bool still = !changing();
    if (still && n.d > 0.06 + px) return vec4(0.0);
    vec3 sum = vec3(0.0); float open_ = 1.0, cover = 0.0;
    // From the top sheet down: where it covers, nothing below has to be drawn.
    for (int i = 3; i >= 0; i--) {
        float fi = float(i), z = fi / 3.0, ins = step_ * fi; vec2 Q = P - (vec2(0.0065, -0.0080) * -fi * 0.9 + uTilt.xy * 0.010 * fi) * cap, so = vec2(0.012, -0.015) * cap * (0.7 + 0.5 * z);
        // Each sheet leaves and lands on its own time, with a bounce.
        float tn = sat((t - 0.30 - 0.12 * fi) / 0.36), to = sat((t - 0.10 * (3.0 - fi)) / 0.34), late = t > 0.998 ? 0.0 : exp(-tn * 5.5) * cos(tn * 9.0) * 0.17; if (t > 0.998) to = 1.0; float gone = to * 0.17 + step(0.998, to) * 0.5;
        float d = still ? dNew(Q) + ins : min(dNew(Q) + ins + late, dOld(Q) + ins + gone), a = fill(d / px);
        if (a > 0.0) {
            vec3 k = i == 3 ? kFace : i == 0 ? mix(kUnder, kNear, 0.55) : mix(mix(kUnder, kNear, 0.28), mix(kUnder, kFace, 0.34), z);
            k *= (0.955 + 0.09 * (texture(b_card, P / uOut.z / 150.0 + fi * 0.31).r - 0.5) * 1.2) * (1.0 + 0.06 * smoothstep(-0.012, 0.0, d) * (i == 3 ? 1.0 : 0.6));
            k = mix(k, i == 3 ? vec3(0.86, 0.10, 0.06) : k * vec3(1.0, 0.55, 0.45), warn); sum += k * a * open_; cover = max(cover, a);
        }
        open_ *= 1.0 - a; if (open_ < 0.004) break;
        // Its shadow on the sheets below.
        if (i > 0) { float ds = still ? dNew(Q - so) + ins : min(dNew(Q - so) + ins + late, dOld(Q - so) + ins + gone); open_ *= 1.0 - 0.34 * smoothstep(0.018, -0.022, ds); }
    }
    return vec4(sum, cover);
}
