// Cathode. Nixie tubes on a walnut chassis: ten wire figures stand one behind the other in each tube and one of them
// glows. A dekatron ring under them counts the seconds. A dark workshop behind, rim-lit in teal against the orange.
//@hero set=geo pen=0.062 condense=0.70 stroke=1 tabular=1 track=0.40 colon=0.16 change=0.55 stagger=0.05 small=0.001 cap=0.30 rise=0.36 fill=0.97 label=1.0 margin=0.44 gap=0.70
//@post exposure=1.0 bloom=0.95 threshold=0.9 knee=0.5 radius=0.62 vignette=0.40 grain=0.024 saturation=1.05 contrast=0.10
//@common
const vec3 NEON = vec3(1.0, 0.27, 0.035);
const vec3 HOT = vec3(1.0, 0.62, 0.26);
const vec3 TEAL = vec3(0.05, 0.30, 0.34);
// The tube around a figure: half width and heights in caps, measured from the figure's centre.
const float TW = 0.355, TUP = 0.86, TDN = 0.80;
float tubeD(vec2 p) {
    // A cylinder seen from the front, with a dome and a pip.
    float y = clamp(p.y, -TDN, TUP - TW);
    float d = p.y > TUP - TW ? length(vec2(p.x, (p.y - (TUP - TW)) * 1.0)) - TW : max(abs(p.x) - TW, -p.y - TDN);
    float pip = length((p - vec2(0.0, TUP + 0.02)) * vec2(1.0, 0.75)) - 0.055;
    return smin(d, pip, 0.05);
}
float tableY() { return uSlot[2].y - uSlot[2].z * (TDN + 0.13); }
//@bake wood size=1024x512 format=rgba8 mips=1 wrap=repeat
// Quarter-sawn walnut, grain along x: rgb colour (sqrt), a gloss. Tiles in both directions.
float tn(vec2 p, vec2 per) { vec2 i = floor(p), f = fract(p); f = f * f * (3.0 - 2.0 * f); return mix(mix(hash1(mod(i, per)), hash1(mod(i + vec2(1, 0), per)), f.x), mix(hash1(mod(i + vec2(0, 1), per)), hash1(mod(i + vec2(1, 1), per)), f.x), f.y); }
void main() {
    vec2 u = bakeUv(), p = u * vec2(4.0, 2.0);
    float warp = tn(p * vec2(1.0, 2.0), vec2(4.0, 4.0)) * 0.55 + tn(p * vec2(2.0, 6.0) + 7.0, vec2(8.0, 12.0)) * 0.22;
    float ring = u.y * 22.0 + warp * 3.0, g = fract(ring), late = smoothstep(0.15, 0.93, g) * (1.0 - smoothstep(0.95, 1.0, g));
    float fine = tn(u * vec2(24.0, 420.0), vec2(24.0, 420.0)) * 0.6 + tn(u * vec2(60.0, 900.0), vec2(60.0, 900.0)) * 0.4;
    float pore = smoothstep(0.80, 0.93, tn(u * vec2(70.0, 520.0) + 3.0, vec2(70.0, 520.0)));
    float cloud = tn(p * vec2(1.0, 1.0) + 3.0, vec2(4.0, 2.0));
    vec3 c = mix(vec3(0.150, 0.066, 0.027), vec3(0.052, 0.0195, 0.0085), late * 0.85);
    c *= (0.72 + 0.50 * fine) * (0.78 + 0.44 * cloud); c *= 1.0 - 0.45 * pore;
    o = vec4(sqrt(c), 0.60 + 0.3 * fine - 0.4 * pore);
}
//@back scale=0.2 every=3
// The workshop, far out of focus: shelves, a lamp, a window at night, dials.
vec4 back(vec2 P) {
    vec2 p = unit(P) + uTilt.xy * 0.05; vec3 c = vec3(0.0);
    float H = uOut.y / uOut.x;
    c += TEAL * 0.16 * exp(-dot((p - vec2(-0.75, 0.70 * H)) * vec2(0.8, 0.5), (p - vec2(-0.75, 0.70 * H)) * vec2(0.8, 0.5)) * 1.4);
    c += vec3(0.42, 0.13, 0.03) * 0.20 * exp(-dot((p - vec2(0.75, 0.45 * H)) * vec2(0.9, 0.6), (p - vec2(0.75, 0.45 * H)) * vec2(0.9, 0.6)) * 1.8);
    for (float i = 0.0; i < 22.0; i++) {
        vec4 h = hash4(i * 5.1 + 2.0);
        vec2 at = vec2(h.x * 2.4 - 1.2, mix(-0.05, 1.0, h.y) * H); float r = mix(0.05, 0.17, h.z * h.z);
        vec2 q = p - at - uTilt.xy * 0.05 * h.w;
        float d = max(abs(q.x) * 0.866 + abs(q.y) * 0.5, abs(q.y)) - r;           // a six-bladed iris
        vec3 k = h.w < 0.42 ? vec3(1.0, 0.42, 0.10) : h.w < 0.72 ? vec3(0.12, 0.62, 0.66) : vec3(1.0, 0.78, 0.45);
        float tw = 0.75 + 0.25 * sin(uT.z * (0.3 + h.x) + h.y * 30.0);
        c += k * smoothstep(0.012, -0.012, d) * (0.55 + 0.45 * smoothstep(-r * 0.6, 0.0, d)) * 0.085 * tw * (0.35 + h.y);
    }
    // Shelf edges.
    for (float i = 0.0; i < 3.0; i++) c *= 1.0 - 0.45 * smoothstep(0.05, 0.02, abs(p.y - (0.30 + 0.30 * i) * H));
    return vec4(c * (1.0 + 0.6 * uAlarm.y), 1.0);
}
//@main
vec3 world(vec2 P) {
    float cap = max(uSlot[2].z, 1.0), ty = tableY(), dp = uOut.z;
    vec2 uv = P / uOut.xy;
    vec3 c = texture(uBack, uv).rgb;
    // ---- the case: a polished top seen at a slant, a front panel, brass feet, and the desk it stands on ----
    float top = ty, lip = top - 0.26 * cap, W = uOut.x, half_ = min(uHero.z + 0.42 * cap, 0.5 * W - 10.0 * dp);
    float foot = lip - 1.42 * min(cap, 0.24 * W), desk = foot - 0.10 * cap, X = P.x - uHero.x;
    vec2 e0 = vec2(P.x, P.y);
    if (P.y < desk + 0.55 * cap) {
        // Desk: near black lacquer that mirrors the case and the tubes far below their feet.
        float d = max(desk + 0.55 * cap - P.y, 0.0), z = d / uOut.y;
        vec2 m = vec2(uv.x, (2.0 * desk - P.y) / uOut.y);
        vec3 refl = textureLod(uGlyphs, m + vec2(0.0, 0.02), 3.6 + 9.0 * z).rgb * 0.40 + texture(uBack, vec2(uv.x, 0.42 + z * 0.8)).rgb * 0.35;
        float grain = texture(uFbm, vec2(uv.x * 1.2, uv.y * 7.0)).r;
        vec3 t = vec3(0.0075, 0.0055, 0.0055) * (0.7 + 0.6 * grain) + refl * (0.22 + 0.2 * grain);
        // The case's own dark mirror image and shadow.
        float under = smoothstep(half_ * 1.06, half_ * 0.90, abs(X)) * smoothstep(desk - 1.5 * cap, desk, P.y);
        t *= 1.0 - 0.80 * under;
        t += NEON * 0.020 * exp(-sq(X / half_) * 1.2) * exp(-z * 7.0) * (1.0 + 2.0 * uAlarm.y);
        c = mix(c, t, smoothstep(desk + 0.55 * cap, desk + 0.40 * cap, P.y));
    }
    float side = abs(X) - half_, body = sdRound(P - vec2(uHero.x, 0.5 * (lip + foot)), vec2(half_, 0.5 * (lip - foot)), 0.10 * cap);
    if (P.y < top && P.y > lip - 0.12 * cap) {
        float z = sat((top - P.y) / (top - lip)), wide = half_ * mix(0.955, 1.0, z);
        vec4 t = texture(b_wood, vec2(X / wide * 0.42 + 0.5, z * 0.16)); vec3 wood = t.rgb * t.rgb;
        // Reflections of the glowing wires, stretched and blurred with distance.
        vec3 refl = textureLod(uGlyphs, vec2(uv.x, (top + (top - P.y) * 2.3) / uOut.y), 2.2 + 2.2 * z).rgb;
        vec3 rb = texture(uBack, vec2(uv.x, (top + (top - P.y) * 3.0) / uOut.y)).rgb;
        vec3 k = wood * (vec3(0.16, 0.13, 0.12) + refl * 2.6) + refl * t.a * 0.36 * (1.0 - 0.5 * z) + rb * t.a * 0.32;
        k *= mix(0.55, 1.0, smoothstep(0.0, 0.35, z)); k += vec3(1.0, 0.72, 0.45) * 0.07 * smoothstep(0.90, 1.0, z);
        c = mix(c, k, fill((abs(X) - wide) / uPx) * step(lip - 1.0, P.y));
    }
    if (body < 2.0) {
        vec2 w = vec2(X, P.y - foot) / (2.0 * half_) * vec2(0.86, 0.86) + vec2(0.45, 0.1);
        vec4 t = texture(b_wood, w); vec3 wood = t.rgb * t.rgb;
        float y = (lip - P.y) / max(lip - foot, 1.0);
        vec3 k = wood * (0.95 * exp(-y * 1.7) + 0.16) + wood * textureLod(uGlyphs, vec2(uv.x, (uHero.y - uHero.w) / uOut.y), 6.0).rgb * exp(-y * 3.0) * 4.0;
        // Oil-rubbed sheen that follows the tilt.
        k += vec3(0.30, 0.20, 0.13) * 0.16 * exp(-sq((X / half_ + 0.35 - uTilt.x * 0.5) * 2.1 + y * 0.6)) * (1.0 - y) * t.a;
        k *= mix(0.35, 1.0, smoothstep(0.0, 0.10 * cap, -body));
        // A thin brass inlay.
        float inlay = abs(body + 0.115 * cap) - 0.006 * cap;
        k = mix(k, vec3(0.80, 0.50, 0.18) * (0.10 + 0.55 * exp(-sq((X / half_ + 0.3 - uTilt.x * 0.4) * 2.2)) + 0.14 * (1.0 - y)), fill(inlay / uPx));
        c = mix(c, k, fill(body / uPx));
    }
    vec2 ft = vec2(abs(X) - half_ * 0.78, P.y - 0.5 * (foot + desk)); float fd = sdRound(ft, vec2(0.15, 0.055) * cap, 0.02 * cap);
    c = mix(c, vec3(0.62, 0.38, 0.13) * (0.05 + 0.40 * sq(sat(1.0 - abs(ft.x / (0.15 * cap) + 0.3)))), fill(fd / uPx));
    // ---- dekatron: thirty pins in a ring behind a round window; the glow steps from pin to pin ----
    vec2 dc = vec2(uHero.x, mix(lip, foot, 0.60)); float R = 0.345 * min(cap, 0.24 * W);
    vec2 q = P - dc; float l = length(q);
    if (l < R * 1.5) {
        float bez = abs(l - R * 1.20) - R * 0.085;
        float a = atan(q.x, q.y), pins = 30.0, k = a / TAU * pins, id = floor(k + 0.5), f = (k - id) / pins * TAU * R * 0.80;
        vec3 g = mix(vec3(0.006, 0.005, 0.006), vec3(0.020, 0.010, 0.007), smoothstep(R * 1.1, 0.0, l));
        float pin = length(vec2(f, (l - R * 0.80) * 0.55)) - R * 0.030;
        float s = uMode.w * uWatch.x * 1.0 + (uMode.x + uMode.y) * uClock.z + uMode.z * (1.0 - uTimer.x) * 60.0, at = mod(floor(s) * 0.5, pins), at2 = mod(floor(s * 10.0) , pins);
        float idp = mod(id + pins, pins), on = 1.0 - smoothstep(0.0, 0.6, abs(idp - floor(at)));
        float trail = exp(-mod(floor(at) - idp + pins, pins) * 0.75) * 0.30;
        float fast = exp(-mod(at2 - idp + pins, pins) * 0.55) * uMode.w * uWatch.y;
        float lit = max(max(on, trail), fast) + uMode.z * uTimer.z * step(idp, uTimer.x * pins) * 0.55 + uAlarm.y * 0.8;
        g += vec3(0.09, 0.075, 0.065) * fill(pin / uPx) * 0.6;
        g += (HOT * 3.2 * fill(pin / uPx) + NEON * 1.5 * exp(-max(pin, 0.0) / (R * 0.075))) * lit;
        g += NEON * 0.035 * exp(-l * l / (R * R) * 2.0) * (1.0 + uAlarm.y * 3.0);
        // Glass over it.
        g += vec3(0.35, 0.42, 0.45) * 0.10 * smoothstep(0.06, 0.0, abs(length(q - vec2(-0.10, 0.16) * R + uTilt.xy * R * 0.06) - R * 0.86) / R) * smoothstep(0.2, 0.9, q.y / R - q.x / R * 0.4);
        c = mix(c, g, fill((l - R * 1.13) / uPx));
        float ang = a + 0.7 - uTilt.x; vec3 metal = vec3(0.86, 0.55, 0.22) * (0.10 + 0.55 * sq(sq(0.5 + 0.5 * cos(ang * 2.0))) + 0.25 * sat(q.y / R));
        metal *= 0.55 + 0.45 * smoothstep(0.0, R * 0.085, -bez);
        c = mix(c, metal, fill(bez / uPx));
        c *= 1.0 - 0.45 * smoothstep(R * 0.35, 0.0, bez) * step(0.0, bez) * step(R * 1.2, l);
    }
    // ---- the light the tubes throw into the room ----
    c += textureLod(uGlyphs, uv, 5.5).rgb * 0.045;
    // Contact shadow of the bases.
    for (int i = 0; i < 6; i++) {
        vec4 s = uSlot[i]; if (uSlotB[i].x < 0.0) continue;
        vec2 e = (P - vec2(s.x, ty - 0.02 * cap)) / (cap * vec2(TW * 1.25, 0.10));
        c *= 1.0 - 0.75 * exp(-dot(e, e)) * step(P.y, top + 1.0) * uSlotB[i].z;
    }
    return c;
}
//@numerals reach=9.0
// Tubes back to front: rear glass, anode, the dark figures at their depths, the burning one, mesh, front glass.
vec4 wire(int g, vec2 p, float px, float lit, float depth, float seed) {
    float d = glyphD(g, p), hw = 0.031;
    float core = fill((d + hw * 0.62) / px * 1.0);                       // the wire is thinner than its glow
    float sheath = exp(-max(d + hw * 0.5, 0.0) * 34.0) * smoothstep(0.24, 0.08, d);
    vec3 metal = vec3(0.105, 0.075, 0.060) * (0.35 + 0.65 * depth);
    float fl = 0.93 + 0.07 * sin(uT.x * 47.0 + seed * 40.0) * sin(uT.x * 31.0 + seed * 9.0);
    vec3 c = metal * core * (1.0 - lit) + (mix(NEON * 2.6, HOT * 3.4, smoothstep(0.0, -hw, d)) * core + NEON * 1.45 * sheath) * lit * fl;
    return vec4(c, core * max(0.55, lit));
}
vec4 numeral(vec2 P) {
    // Tubes stand side by side: only the nearest one can be here.
    vec4 r = vec4(0.0); int i = -1; float best = 1e9; for (int k = 0; k < 8; k++) { float x = uSlotB[k].x < -0.5 || uSlot[k].z < 1.0 ? 1e9 : abs(P.x - uSlot[k].x) / (uSlot[k].z * (uSlotB[k].x > 9.5 ? 0.09 : TW)); if (x < best) { best = x; i = k; } }
    if (i < 0) return r; { vec4 s = uSlot[i], b = uSlotB[i]; if (b.z < 0.01) return r;
        float cap = s.z, px = uPx / cap; vec2 p = (P - s.xy) / cap;
        if (b.x > 9.5) {
            // The colon: two neon lamps.
            float d = min(length(p - vec2(0.0, 0.20)), length(p + vec2(0.0, 0.20))) - 0.034;
            float blink = 0.55 + 0.45 * smoothstep(0.55, 0.35, abs(uBeat.x - 0.25) * 1.2) * uMode.x + 0.45 * (1.0 - uMode.x);
            float a = fill(d / px), h = exp(-max(d, 0.0) * 30.0) * smoothstep(0.24, 0.1, d);
            return vec4((HOT * 3.0 * a + NEON * 1.3 * h) * blink * b.z, a * b.z);
        }
        float td = tubeD(p);
        if (td > px) return r;
        float in_ = fill(td / px);
        vec3 c = vec3(0.0); float a = 0.0;
        vec2 par = uTilt.xy * vec2(-1.0, -1.0);
        int now = int(b.x), old = int(b.y); float t = s.w;
        // Rear wall and the glow that fills the tube.
        float burn = mix(0.25, 1.0, smoothstep(0.0, 0.5, t));
        a = in_ * 0.62; c = vec3(0.010, 0.0065, 0.006) * in_;
        c += NEON * 0.090 * exp(-dot(p * vec2(1.9, 1.25), p * vec2(1.9, 1.25)) * 2.0) * in_ * burn;
        // Dark cathodes: every other figure, each on its own plane.
        if (abs(p.x) < 0.27 && abs(p.y) < 0.52) for (int k = 0; k < 2; k++) {
            int g = (now + 3 + 4 * k) % 10; float z = float(g) / 9.0;
            c = mix(c, vec3(0.105, 0.075, 0.060) * (0.35 + 0.65 * z), fill((glyphD(g, p + par * (z - 0.5) * 0.050) + 0.0192) / px) * 0.23);
        }
        if (old >= 0 && t < 0.999) {
            float z = float(old) / 9.0, lit = (1.0 - smoothstep(0.10, 0.42, t)) * (0.7 + 0.3 * step(0.4, fract(t * 23.0)));
            vec4 w = wire(old, p + par * (z - 0.5) * 0.050, px, lit, z, b.w); c = c * (1.0 - w.a) + w.rgb; a = max(a, w.a);
        }
        {
            float z = float(now) / 9.0, lit = t > 0.998 ? 1.0 : smoothstep(0.18, 0.40, t) * (0.65 + 0.35 * step(0.35, fract(t * 31.0 + b.w))) * mix(1.3, 1.0, t);
            lit *= mix(1.0, 0.30 + 0.70 * step(0.5, fract(uT.x * 2.0)), uMode.z * uTimer.w * 0.8);
            vec4 w = wire(now, p + par * (z - 0.5) * 0.050, px, lit * (1.0 + 0.5 * uAlarm.y), z, b.w); c = c * (1.0 - w.a) + w.rgb; a = max(a, w.a);
        }
        // Anode mesh in front: a fine honeycomb, only seen against the glow.
        vec2 h = p * 17.0; vec2 h1 = mod(h, vec2(1.0, 1.732)) - vec2(0.5, 0.866), h2 = mod(h - vec2(0.5, 0.866), vec2(1.0, 1.732)) - vec2(0.5, 0.866);
        vec2 hh = dot(h1, h1) < dot(h2, h2) ? h1 : h2; float hx = max(abs(hh.x), abs(hh.x) * 0.5 + abs(hh.y) * 0.866);
        float mesh = smoothstep(0.5 - 0.055 - px * 17.0, 0.5 - 0.02, hx) * step(abs(p.x), TW * 0.90) * step(abs(p.y), 0.66);
        c *= 1.0 - 0.34 * mesh * in_;
        // Mica discs and pins at the foot.
        float foot = smoothstep(-0.66, -0.70, p.y) * in_; float pins = smoothstep(0.012, 0.004, abs(fract(p.x * 14.0) - 0.5) / 14.0 * 1.0);
        c = mix(c, vec3(0.07, 0.055, 0.05) * (0.4 + 0.9 * pins) * (0.6 + 0.8 * sat(1.0 - abs(p.x) / TW)), foot * 0.75); a = max(a, foot * 0.9);
        // Glass: dark rim, long highlights left and right, a teal edge from the window.
        float e = -td;
        a = max(a, in_ * smoothstep(0.10, 0.0, e) * 0.80);
        c *= mix(0.45, 1.0, smoothstep(0.0, 0.05, e));
        float x = p.x / TW, dome = smoothstep(TUP - TW, TUP - 0.06, p.y);
        float hl = exp(-sq((x + 0.70 - uTilt.x * 0.10) / 0.055)) * smoothstep(-0.72, -0.40, p.y) * smoothstep(0.74, 0.40, p.y);
        float hr = exp(-sq((x - 0.80 - uTilt.x * 0.06) / 0.030)) * smoothstep(-0.70, -0.30, p.y) * smoothstep(0.62, 0.30, p.y);
        c += (vec3(0.72, 0.86, 0.90) * hl * 0.26 + TEAL * 2.2 * hr * 0.55) * in_;
        c += vec3(0.75, 0.85, 0.88) * 0.32 * in_ * exp(-dot((p - vec2(-0.13, TUP - 0.15)) * vec2(9.0, 16.0), (p - vec2(-0.13, TUP - 0.15)) * vec2(9.0, 16.0)));
        c += (TEAL * 0.9 + NEON * 0.28) * smoothstep(0.022 + px, 0.0, abs(e - 0.010)) * in_ * (0.45 + 0.55 * dome);
        r = vec4(c * b.z, a * b.z);
    }
    return r;
}
