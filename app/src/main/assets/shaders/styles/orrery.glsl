// Grand Complication. The movement of a great watch seen from inside: wheels cut from brass and steel, striped bridges,
// blued screws, rubies. At the foot the tourbillon turns once a minute around a beating balance. The figures are solid
// gold on a plate of black enamel. Wheels are baked once as relief and lit every frame.
//@hero set=didone pen=0.170 thin=0.024 nib=0 condense=1.02 ends=flat track=0.10 colon=0.12 change=0.85 stagger=0.09 small=0.26 cap=0.40 rise=0.36 fill=0.86 label=1.0 tag=0.74 margin=0.42 gap=0.10
//@post exposure=1.05 bloom=0.38 threshold=1.05 knee=0.5 radius=0.60 vignette=0.40 grain=0.020 saturation=1.04 contrast=0.12
//@common
const vec3 BRASS = vec3(0.95, 0.64, 0.27), GOLD = vec3(1.0, 0.70, 0.30), STEEL = vec3(0.62, 0.65, 0.70), ROSE_ = vec3(0.96, 0.52, 0.34), BLUED = vec3(0.045, 0.13, 0.62);
/** What polished metal sees: a dark atelier, a warm window high on the left, a cool one right, a lamp that follows the tilt. */
vec3 atelier(vec3 r, float rough) {
    float s = 0.05 + rough * 0.55; vec2 k = r.xy + uTilt.xy * vec2(0.45, 0.35); vec3 c = mix(vec3(0.030, 0.026, 0.026), vec3(0.16, 0.14, 0.13), smoothstep(-0.7, 0.9, r.y));
    float w1 = smoothstep(0.24 + s, 0.24 - s, abs(k.x + 0.48)) * smoothstep(0.26 + s, 0.26 - s, abs(k.y - 0.46)), w2 = smoothstep(0.10 + s, 0.10 - s, abs(k.x - 0.62)) * smoothstep(0.50 + s, 0.50 - s, abs(k.y - 0.10)), lo = smoothstep(0.05 + s, 0.05 - s, abs(k.y + 0.56)) * smoothstep(0.9, 0.5, abs(k.x));
    float e = 1.0 / (1.0 + 2.2 * rough); return c + (vec3(1.0, 0.90, 0.76) * w1 * 2.3 + vec3(0.62, 0.76, 1.0) * w2 * 1.05 + vec3(1.0, 0.62, 0.34) * lo * (0.55 + 4.2 * uAlarm.y)) * e * (1.0 + 1.1 * uAlarm.y) * mix(vec3(1.0), vec3(1.22, 0.98, 0.70), uAlarm.y);
}
vec3 metal(vec3 n, vec3 f0, float rough, vec2 P) { vec3 v = normalize(vec3((0.5 * uOut.xy - P) / uOut.y * 0.6, 1.0)); vec3 r = reflect(-v, n); float f = pow(1.0 - sat(dot(n, v)), 5.0); return (f0 + (1.0 - f0) * f * 0.6) * atelier(r, rough); }
// Wheels: xy centre (share of the shorter side, from the middle of the screen), radius, design + direction; second: teeth, metal, height, phase.
const int WHEELS = 11;
void wheel(int i, out vec2 c, out float R, out float design, out float speed, out vec3 tint, out float z) {
    float H = uOut.y / min(uOut.x, uOut.y), s = uMode.w * uWatch.x + (1.0 - uMode.w) * (uClock.y * 60.0 + uClock.z); float run = uWatch.z;
    // Back to front.
    if (i == 0) { c = vec2(-0.30, H * 0.36); R = 0.40; design = 0.0; speed = 0.020 * run; tint = BRASS * 0.62; z = 0.15; }
    else if (i == 1) { c = vec2(0.36, H * 0.31); R = 0.30; design = 1.0; speed = -0.0266 * run + 0.05; tint = STEEL * 0.62; z = 0.2; }
    else if (i == 2) { c = vec2(-0.44, -H * 0.17); R = 0.34; design = 2.0; speed = -0.030 * run; tint = STEEL * 0.60; z = 0.2; }
    else if (i == 3) { c = vec2(0.46, -H * 0.165); R = 0.31; design = 0.0; speed = 0.034 * run; tint = BRASS * 0.66; z = 0.25; }
    else if (i == 4) { c = vec2(0.03, H * 0.425); R = 0.235; design = 3.0; speed = 0.052 * run + 0.10; tint = ROSE_; z = 0.45; }
    else if (i == 5) { c = vec2(-0.335, H * 0.235); R = 0.165; design = 1.0; speed = -0.080 * run; tint = BRASS; z = 0.5; }
    else if (i == 6) { c = vec2(0.335, H * 0.405); R = 0.125; design = 2.0; speed = -0.120 * run; tint = STEEL; z = 0.55; }
    else if (i == 7) { c = vec2(0.375, -H * 0.045); R = 0.150; design = 3.0; speed = 0.110 * run; tint = BRASS; z = 0.6; }
    else if (i == 8) { c = vec2(-0.365, -H * 0.055); R = 0.115; design = 1.0; speed = 0.150 * run + 0.2; tint = ROSE_; z = 0.6; }
    else if (i == 9) { c = vec2(-0.40, H * 0.455); R = 0.110; design = 3.0; speed = -0.165 * run; tint = BRASS; z = 0.7; }
    else { c = vec2(0.26, -H * 0.365); R = 0.105; design = 2.0; speed = -0.19 * run; tint = BRASS; z = 0.7; }
    // On the timer the great wheel is the mainspring barrel: it unwinds with the time left.
    if (i == 0) speed += uMode.z * uTimer.x * TAU * 1.0; }
vec2 wheelPx(vec2 c, float z) { return 0.5 * uOut.xy + c * min(uOut.x, uOut.y) + uTilt.xy * uOut.z * 16.0 * (z - 0.4); }
//@bake wheels size=1024x1024 format=rgba8 mips=1 tile=128
// Four wheels, two by two: rg slope, b height (alpha of the cut), a brushing.
float wheelH(vec2 q, float k) {
    // q -1..1; height 0 = nothing there.
    float r = length(q), a = atan(q.y, q.x), n = k < 0.5 ? 96.0 : k < 1.5 ? 64.0 : k < 2.5 ? 72.0 : 48.0, arms = k < 0.5 ? 5.0 : k < 1.5 ? 4.0 : k < 2.5 ? 6.0 : 3.0; float f = abs(fract(a / TAU * n) - 0.5) * 2.0, w = TAU / n * 0.96; float tip = 0.965 - 0.062 * smoothstep(0.30, 0.74, f) - 0.012 * smoothstep(0.0, 0.35, f) * 0.6; float d = r - tip; float in1 = k < 2.5 ? 0.765 : 0.70; float ring = max(d, in1 - r);
    float ar = 9.0; float tw = k < 0.5 ? 0.35 : k > 2.5 ? 0.9 : 0.0; for (float i = 0.0; i < arms; i++) { vec2 p = rot(i / arms * TAU + tw * (1.0 - r)) * q; float ww = mix(0.055, 0.036, sat(p.x / 0.7)) * (k > 2.5 ? 1.3 : 1.0); ar = min(ar, max(abs(p.y) - ww - 0.05 * smoothstep(0.55, 0.78, p.x), -p.x)); } float hub = r - (k < 0.5 ? 0.20 : 0.17); float body = min(min(ring, max(ar, r - 0.80)), hub); if (k > 0.5 && k < 1.5) { float hole = length(vec2(fract(a / TAU * 12.0) - 0.5, 0.0) * vec2(TAU / 12.0 * r, 0.0) + vec2(0.0, r - 0.835)) - 0.024; body = max(body, -hole); }
    if (body > 0.0) return 0.0; float h = 0.62 + 0.20 * smoothstep(0.0, 0.020, -body); h += 0.10 * smoothstep(0.010, 0.0, abs(r - in1 - 0.045) - 0.004) * -1.0; if (hub < 0.0) h = 0.90 + 0.08 * smoothstep(0.0, 0.02, -hub); if (r < 0.058) h = 0.45; return h;
}
void main() {
    vec2 u = bakeUv() * 2.0, id = floor(u), q = (fract(u) * 2.0 - 1.0) * 1.03; float k = id.x + 2.0 * id.y, e = 2.06 / 512.0 * 1.0; float h = 0.0; vec2 g = vec2(0.0); for (int y = 0; y < 3; y++) for (int x = 0; x < 3; x++) { vec2 o = (vec2(x, y) - 1.0) / 3.0 * e; h += wheelH(q + o, k) > 0.0 ? 1.0 : 0.0; } h /= 9.0; float hx = wheelH(q + vec2(e, 0), k) - wheelH(q - vec2(e, 0), k), hy = wheelH(q + vec2(0, e), k) - wheelH(q - vec2(0, e), k); float r = length(q), a = atan(q.y, q.x); float br = vnoise(vec2(r * 240.0, a * 3.0)) * 0.6 + vnoise(vec2(r * 520.0, a * 5.0)) * 0.4; o = vec4(clamp(vec2(hx, hy) * 1.5, -1.0, 1.0) * 0.5 + 0.5, h, br);
}
//@bake plate size=screen scale=1 format=rgba8 tile=192
// The main plate and bridges: rg slope, b which metal (0 recess, 1 bridge), a darkening.
float bridge(vec2 p, float H) { // p in shorter sides from the middle; negative = on a bridge
    float d = length(p - vec2(0.62, H * 0.18)) - 0.42; d = smin(d, length(p - vec2(-0.60, H * 0.09)) - 0.30, 0.12); d = smin(d, length((p - vec2(0.0, -H * 0.42)) * vec2(0.62, 1.0)) - 0.36, 0.14); d = min(d, length(p - vec2(-0.62, H * 0.50)) - 0.34); return max(d, -(length(p - vec2(0.02, -H * 0.265)) - 0.330)); }
float screwH(vec2 q, float r) { float l = length(q) / r; return l > 1.0 ? 0.0 : 1.0; }
float plateHt(vec2 P) {
    float W = min(uOut.x, uOut.y), H = uOut.y / W; vec2 p = (P - 0.5 * uOut.xy) / W; float d = bridge(p, H), on = step(d, 0.0), h = 0.0;
    if (on > 0.5) { h = 2.2 * smoothstep(0.0, 0.006, -d); vec2 s = rot(0.62) * p; float st = fract(s.x * 19.0); h += 0.16 * (st < 0.5 ? st : 1.0 - st) + 0.03 * vnoise(vec2(s.y * 26.0 + st * 9.0, s.x * 300.0)); }
    else { vec2 g = p * 33.0; g.x += 0.5 * mod(floor(g.y), 2.0); vec2 f = fract(g) - 0.5; float l = length(f); h = 0.030 * sin(l * 46.0) * smoothstep(0.62, 0.40, l) - 0.12 * l; }
    return h; }
void main() { vec2 P = here(); float e = uPx, W = min(uOut.x, uOut.y); vec2 g = vec2(plateHt(P + vec2(e, 0)) - plateHt(P - vec2(e, 0)), plateHt(P + vec2(0, e)) - plateHt(P - vec2(0, e))) / (2.0 * e) * uOut.z; float d = bridge((P - 0.5 * uOut.xy) / W, uOut.y / W); o = vec4(clamp(g * 1.1, -1.0, 1.0) * 0.5 + 0.5, step(d, 0.0), sat(0.35 + 0.65 * smoothstep(0.0, 0.07, d) + step(d, 0.0))); }
//@main
vec3 world(vec2 P) {
    float W = min(uOut.x, uOut.y), H = uOut.y / W; vec2 uv = P / uOut.xy; vec4 t = texture(b_plate, uv + uTilt.xy * vec2(0.004, 0.002)); vec3 n = normalize(vec3(-(t.rg * 2.0 - 1.0) * 1.15, 1.0)); vec3 f0 = mix(vec3(0.105, 0.098, 0.100), vec3(0.275, 0.262, 0.258), t.b); vec3 c = metal(n, f0, mix(0.55, 0.38, t.b), P) * t.a; c *= 0.62;
    // Ringing: the sun comes up behind the movement and shines through between the wheels.
    if (uAlarm.y > 0.002) {
        vec2 q = (P - 0.5 * uOut.xy) / W - vec2(0.0, -H * 0.5 - 0.10 + 0.62 * uAlarm.y); float l = length(q), an = atan(q.x, q.y);
        float ray = texture(uFbm, vec2(an * 0.55 + uT.z * 0.006, uT.z * 0.010)).r, ray2 = texture(uFbm, vec2(an * 1.7 - uT.z * 0.010, 0.4)).r;
        c += (vec3(1.0, 0.52, 0.16) * exp(-l * 2.1) * (0.55 + 1.3 * ray * ray2) * 1.7 + vec3(1.0, 0.80, 0.46) * exp(-l * 7.0) * 2.2) * uAlarm.y * (0.90 + 0.10 * sin(uT.x * TAU));
    }
    return c;
}
//@sprites screws count=6 blend=over fixed=1
// Blued screws and two rubies on the plate. Apart from it: six small things need not be looked for in every pixel.
VARY vec2 vQ; VARY vec2 vP; flat VARY vec4 vS;
//@vert
vec2 screwAt(int i, float H) { return i == 0 ? vec2(0.415, H * 0.255) : i == 1 ? vec2(-0.455, H * 0.165) : i == 2 ? vec2(0.385, H * 0.125) : i == 3 ? vec2(-0.40, -H * 0.395) : i == 4 ? vec2(0.41, -H * 0.445) : vec2(-0.43, H * 0.385); }
void main() { int i = gl_InstanceID; float W = min(uOut.x, uOut.y), r = i == 2 || i == 5 ? 0.024 : 0.030, a = float(i) * 1.7 + 0.4; vQ = corner() * 1.75; vS = vec4(r * W, i == 2 || i == 5 ? 1.0 : 0.0, cos(a), sin(a)); vP = 0.5 * uOut.xy + screwAt(i, uOut.y / W) * W + vQ * vS.x; gl_Position = place(vP); }
//@frag
vec4 sprite() {
    vec2 q = vQ; float l = length(q), a = fill((l - 1.0) * vS.x / uPx), shade = 0.6 * smoothstep(1.7, 1.0, l) * step(1.0, l); vec3 g;
    if (vS.y > 0.5) { // a ruby in a gold chaton
        g = metal(normalize(vec3(q * smoothstep(0.62, 1.0, l) * 1.2 * (l > 0.80 ? 1.0 : -1.0), 1.0)), GOLD, 0.18, vP);
        if (l < 0.66) { vec3 rn = normalize(vec3(q * 0.9, 1.0)); g = vec3(0.50, 0.006, 0.040) * (0.35 + 1.6 * pow(sat(dot(rn, normalize(vec3(0.5, -0.7, 0.6)))), 2.0)) + atelier(reflect(vec3(0, 0, -1), rn), 0.05) * 0.16; if (l < 0.17) g = vec3(0.01); }
    } else g = metal(normalize(vec3(q * smoothstep(0.72, 1.0, l) * 1.3, 1.0)), BLUED * 1.6 + 0.03, 0.12, vP) * 1.15 * mix(0.10, 1.0, smoothstep(0.10, 0.14, abs(dot(q, vS.wz))));
    return vec4(g * a, 1.0 - (1.0 - a) * (1.0 - shade));
}
//@sprites train count=22 blend=over fixed=1
// Every wheel twice: its shadow, then itself.
VARY vec2 vQ; VARY vec2 vP; flat VARY vec4 vI; flat VARY vec3 vT; flat VARY vec3 vFlat; flat VARY vec4 vRot;
//@vert
void main() { int i = gl_InstanceID / 2; bool shade = gl_InstanceID % 2 == 0; vec2 c; float R, design, sp, z; vec3 tint; wheel(i, c, R, design, sp, tint, z); float W = min(uOut.x, uOut.y); vec2 at = wheelPx(c, z) + (shade ? vec2(9.0, -13.0) * uOut.z * (0.5 + z) - uTilt.xy * uOut.z * 5.0 : vec2(0.0)); vQ = corner(); vI = vec4(design, sp, shade ? 1.0 : 0.0, z); vT = tint; vP = at + vQ * R * W * 1.03; vFlat = metal(vec3(0.0, 0.0, 1.0), tint, 0.31, at); vRot = vec4(cos(sp), sin(sp), normalize(vec3(-0.48 - uTilt.x * 0.6, 0.62 + uTilt.y * 0.4, 0.62)).xy); gl_Position = place(vP); }
//@frag
vec4 sprite() {
    mat2 ro = mat2(vRot.x, vRot.y, -vRot.y, vRot.x); vec2 q = ro * vQ; if (dot(q, q) > 0.97) discard; vec2 cell = vec2(mod(vI.x, 2.0), floor(vI.x * 0.5)); vec2 uv = (cell + clamp(q * 0.5 + 0.5, 0.004, 0.996)) * 0.5; 
    if (vI.z > 0.5) { float s = textureLod(b_wheels, uv, 3.2).b; return vec4(vec3(0.0), s * 0.62); }
    vec4 t = texture(b_wheels, uv); if (t.b < 0.01) discard; vec2 g = (t.rg * 2.0 - 1.0); float r = length(q); vec2 rad = vQ / max(r, 1e-3); vec3 c = vFlat;
    // Circular brushing stretches the light into two rays.
    if (dot(g, g) > 0.004) c = metal(normalize(vec3((g * ro) * -1.35, 1.0)), vT, 0.30, vP); else { float an = abs(dot(rad, normalize(vRot.zw))); an *= an; an *= an; an *= an; an *= an; c = c * (0.90 + 0.20 * t.a) + vT * an * 0.95 * (0.55 + 0.65 * t.a) * smoothstep(0.05, 0.3, r) * (1.0 + 0.7 * uAlarm.y); }
    if (r < 0.105) { vec3 rn = normalize(vec3(vQ / 0.105 * 0.8, 1.0)); c = r < 0.066 ? vec3(0.50, 0.006, 0.040) * (0.35 + 1.6 * pow(sat(dot(rn, normalize(vec3(0.5, -0.7, 0.6)))), 2.0)) + atelier(reflect(vec3(0, 0, -1), rn), 0.05) * 0.16 : metal(normalize(vec3(rad * (r > 0.085 ? 0.8 : -0.8), 1.0)), GOLD, 0.15, vP); }
    c *= mix(0.55, 1.0, vI.w); return vec4(c * t.b, t.b);
}
//@sprites tourbillon count=1 blend=over fixed=1
VARY vec2 vQ; VARY vec2 vP;
//@vert
void main() { float W = min(uOut.x, uOut.y), H = uOut.y / W, land = step(uOut.y, uOut.x); vec2 at = 0.5 * uOut.xy + mix(vec2(0.02, -H * 0.265), vec2(0.60, 0.0), land) * W + uTilt.xy * uOut.z * 10.0; vQ = corner() * 1.08; vP = at + vQ * 0.300 * W; gl_Position = place(vP); }
//@frag
float armD(vec2 q, float n, float w0, float w1, float r0, float r1) { float a = atan(q.y, q.x), k = floor(a / TAU * n + 0.5); vec2 p = rot(k / n * TAU) * q; return max(abs(p.y) - mix(w0, w1, sat((p.x - r0) / (r1 - r0))), max(r0 - p.x, p.x - r1)); }
void lay(inout vec4 c, vec3 k, float d, float px) { float a = fill(d / px); c.rgb = mix(c.rgb, k, a); c.a = max(c.a, a); }
vec4 sprite() {
    vec2 q = vQ; float r = length(q), px = uPx / (0.300 * min(uOut.x, uOut.y)); vec2 rad = q / max(r, 1e-3); vec4 c = vec4(0.0); float sh = smoothstep(1.08, 0.98, r); c = vec4(0.0, 0.0, 0.0, sh * 0.72); vec3 L = normalize(vec3(-0.48 - uTilt.x * 0.6, 0.62, 0.62));
    // The well.
    if (r < 1.0) { c = vec4(vec3(0.0045, 0.0042, 0.0050) * (1.0 + 2.0 * smoothstep(0.6, 1.0, r)), 1.0); }
    vec3 bez = metal(normalize(vec3(rad * (r > 0.965 ? 1.0 : -0.9), 1.0)), GOLD, 0.12, vP); lay(c, bez, abs(r - 0.965) - 0.030, px);
    // Sixty marks; the cage's pointer runs over them.
    float a = atan(q.x, q.y), m = abs(fract(a / TAU * 60.0) - 0.5); if (r < 0.925 && r > 0.855) { float k = floor(a / TAU * 60.0 + 0.5), big = step(abs(mod(k + 60.0, 5.0)), 0.5); float d = (0.5 - abs(m)) ; d = (abs(fract(a / TAU * 60.0 + 0.5) - 0.5) / 60.0 * TAU * r) - mix(0.0040, 0.0085, big); lay(c, GOLD * 0.75, max(d, 0.880 - 0.022 * big - r), px); }
    float s = uMode.w * uWatch.x + (1.0 - uMode.w) * uClock.z, tick = floor(s * 6.0) / 6.0 + smoothstep(0.0, 0.30, fract(s * 6.0)) / 6.0, cage = -tick / 60.0 * TAU; float beat = sin(s * PI * 6.0) * (1.0 - 0.0);
    // Balance wheel: swings three times a second; hairspring breathes with it.
    vec2 b = rot(beat * 2.3) * q; float rim = abs(r - 0.545) - 0.030; lay(c, metal(normalize(vec3(rad * sign(r - 0.545) * smoothstep(0.012, 0.030, abs(r - 0.545)) * 1.1, 1.0)), GOLD, 0.16, vP) * 0.95, rim, px); lay(c, metal(vec3(0.0, 0.0, 1.0), GOLD, 0.30, vP) + GOLD * 0.35 * pow(abs(dot(rad, normalize(L.xy))), 14.0), armD(b, 2.0, 0.030, 0.022, 0.0, 0.53), px); { float k = atan(b.y, b.x) / TAU * 12.0, id = floor(k + 0.5); vec2 e = rot(id / 12.0 * TAU) * b - vec2(0.592, 0.0); lay(c, metal(normalize(vec3(e / 0.024, 1.0)), GOLD, 0.15, vP), length(e) - 0.021, px); }
    { float th = atan(q.y, q.x) / TAU, tight = 1.0 + 0.055 * beat, rr = (r - 0.09) / (0.036 * tight), w = abs(fract(rr - th) - 0.5) * 0.036; if (r > 0.10 && r < 0.40) lay(c, mix(BLUED * 1.7 + 0.03, vec3(0.45, 0.60, 1.0), pow(abs(dot(rad, normalize(L.xy))), 10.0)), 0.0032 - 0.0 + (0.018 - w) * 1.0 - 0.0042, px); }
    // Cage: three curved arms, polished steel, one with the pointer.
    vec2 g = rot(-cage + PI * 0.5) * q; vec2 g2 = rot(0.35 * (1.0 - r)) * g; float cd = min(armD(g2, 3.0, 0.050, 0.026, 0.0, 0.80), abs(r - 0.795) - 0.022); vec3 st = metal(normalize(vec3(rad * smoothstep(0.012, 0.022, abs(r - 0.795)) * sign(r - 0.795) * step(0.75, r), 1.0)), STEEL * 1.15, 0.20, vP) + STEEL * 0.55 * pow(abs(dot(normalize(g2 + 1e-4), normalize((rot(-cage + PI * 0.5) * L.xy)))), 22.0); c.rgb *= 1.0 - 0.45 * smoothstep(0.05, 0.0, cd) * step(0.0, cd) * step(r, 0.95); lay(c, st, cd, px); vec2 pt = g - vec2(0.835, 0.0); lay(c, BLUED * 1.4 + vec3(0.10, 0.16, 0.45) * sat(0.5 + pt.y * 20.0), max(abs(pt.y) - 0.024 * (1.0 - (pt.x + 0.05) / 0.12), abs(pt.x - 0.01) - 0.06), px);
    // The jewel in the middle.
    lay(c, metal(normalize(vec3(rad * (r > 0.085 ? 1.0 : -0.7), 1.0)), GOLD, 0.14, vP), r - 0.105, px); vec3 rn = normalize(vec3(q / 0.07 * 0.8, 1.0)); lay(c, vec3(0.62, 0.008, 0.050) * (0.35 + 1.7 * pow(sat(dot(rn, normalize(vec3(0.5, -0.7, 0.6)))), 2.0)) + atelier(reflect(vec3(0, 0, -1), rn), 0.05) * 0.18, r - 0.066, px);
    // Sapphire over it all.
    if (r < 0.94) c.rgb += vec3(0.65, 0.78, 1.0) * smoothstep(0.015, 0.0, abs(length(q - vec2(-0.32, 0.50) - uTilt.xy * 0.2) - 0.92) - 0.05) * 0.030; return c;
}
//@numerals reach=9.0
// The enamel plate and the applied gold figures on it.
vec4 numeral(vec2 P) {
    vec2 q = P - uHero.xy; float cap = uSlot[2].z, dp = uOut.z; vec2 hs = vec2(min(uHero.z + 0.20 * cap, 0.485 * uOut.x), 0.5 * cap + 0.215 * cap); float pd = sdRound(q, hs, 0.24 * cap); vec4 r = vec4(0.0);
    float rim = abs(pd + 0.020 * cap) - 0.020 * cap; if (pd > 0.18 * cap) return r;
    float sh = smoothstep(0.17 * cap, 0.0, sdRound(q - vec2(5.0, -8.0) * dp, hs, 0.24 * cap)) * 0.72; r = vec4(vec3(0.0), sh);
    float a = fill(pd / uPx); if (a > 0.0) {
        // Black enamel, deep and wet, with engine turning under it that only shows where light strikes.
        float ang = atan(q.y, q.x), l = length(q) / cap; float gu = sin(l * 105.0 + 1.6 * sin(ang * 24.0)); vec3 v = normalize(vec3((0.5 * uOut.xy - P) / uOut.y * 0.6, 1.0)); vec2 gd = normalize(q + 1e-3) * gu; float gl = pow(sat(dot(normalize(vec3(gd * 0.42, 1.0)), normalize(vec3(-0.42 - uTilt.x, 0.60 + uTilt.y, 0.85)))), 16.0); vec3 c = vec3(0.0040, 0.0040, 0.0058) + vec3(0.050, 0.044, 0.050) * gl * 0.55; c += atelier(reflect(-v, normalize(vec3(q / cap * 0.10, 1.0))), 0.10) * 0.030;
        vec3 rn = normalize(vec3(normalize(q / hs + 1e-4) * clamp((pd + 0.020 * cap) / (0.020 * cap), -1.0, 1.0) * 1.1, 1.0)); c = mix(c, metal(rn, GOLD, 0.13, P), fill(rim / uPx)); c = mix(c, GOLD * 0.30, fill((abs(pd + 0.075 * cap) - 0.0045 * cap) / uPx)); r = vec4(mix(r.rgb, c, a), max(r.a, a)); }
    // Figures.
    Ink k = inkNew(P); float kc = k.cap, px = uPx / kc, t = k.t; float d = melt(P); vec2 so = vec2(0.020, -0.028) * kc; float ds = melt(P - so); if (k.slot >= 8) { d -= 0.026; ds -= 0.026; } /* the small seconds: hairlines a reader can see */ r.rgb *= 1.0 - 0.62 * smoothstep(0.030, -0.018, ds) * a; float f = fill(d / px); if (f > 0.0) {
        float e = 1.2 * px + 0.0035; vec2 g = meltGrad(P, e * kc) / (2.0 * e); float soft_ = smoothstep(0.0035, 0.0075, px), B = mix(0.032, max(0.050, 6.0 * px), soft_), x = sat(-d / B); /* painted small: a rounder edge, or its highlights fall between the pixels */ vec3 n = normalize(vec3(g * mix(1.25 * (1.0 - smoothstep(0.55, 1.0, x)), 1.15 * (1.0 - x), soft_), 1.0)); vec3 c = metal(n, GOLD * 1.05, mix(0.10, 0.34, soft_), P) * mix(1.28, 1.50, soft_); float br = texture(uNoise, vec2(P.x * 0.06, P.y * mix(1.1, 0.45, soft_)) / 256.0).r; c += GOLD * mix(0.10, 0.07, soft_) * br * smoothstep(0.9, 1.0, x); c += GOLD * (0.18 + 0.22 * smoothstep(-0.6, 0.6, (P.y - uHero.y) / kc)); vec3 L = normalize(vec3(-0.48 - uTilt.x * 0.7, 0.70, 0.55)); c += vec3(1.0, 0.92, 0.74) * pow(sat(dot(n, L)), mix(26.0, 12.0, soft_)) * mix(2.0, 1.1, soft_);
        // A glint runs over the gold on the minute.
        float gl = exp(-sq(((P.x - uHero.x) * 0.8 + (P.y - uHero.y) * 0.5) / uHero.z + 1.3 - uBeat.y * 1.7) * 60.0) * step(uBeat.y, 2.0); c += vec3(1.0, 0.90, 0.66) * gl * 2.2; c = mix(c, c * vec3(1.35, 0.42, 0.30), sat(uMode.z * uTimer.w) * (0.6 + 0.4 * sin(uT.x * TAU))); if (t < 0.998) c += GOLD * (1.0 - abs(2.0 * t - 1.0)) * 1.2; r = vec4(mix(r.rgb, c, f), max(r.a, f)); }
    return vec4(r.rgb, r.a);
}
