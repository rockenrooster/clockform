// Quicksilver. Liquid mercury in a white studio. The figures are one fluid with the drops around them: drops roll the
// way the phone is tilted, touch a figure and are drawn in (styles/Sims.kt, Drops). Light comes from three soft boxes.
//@hero layout=stack set=geo pen=0.225 condense=1.16 track=0.11 leading=0.10 change=0.95 stagger=0.08 small=0.15 cap=0.42 rise=0.36 label=1.0
//@post exposure=1.0 bloom=0.10 threshold=1.6 radius=0.4 vignette=0.10 grain=0.010 saturation=1.0 contrast=0.06
//@common
// The room as a mirror sees it: white walls, long soft boxes, dark flags between them. That contrast is the metal.
vec3 studio(float a, float up) {
    float ring = uAlarm.y, dusk = 1.0 - smoothstep(-0.45, 0.35, uDay.y);
    vec3 c = mix(vec3(0.60, 0.62, 0.66), vec3(0.93, 0.94, 0.96), smoothstep(-0.6, 0.9, up));
    // floor
    c = mix(vec3(0.30, 0.31, 0.34), c, smoothstep(-0.50, -0.12, up));
    // dark flags
    float flag = smoothstep(0.10, 0.02, abs(up - 0.06 - 0.16 * sin(a * 1.0 + 0.6))) * 0.94;
    flag = max(flag, smoothstep(0.24, 0.12, abs(a - 1.35)) * smoothstep(-0.35, 0.1, up) * 0.90);
    flag = max(flag, smoothstep(0.16, 0.07, abs(a + 1.75)) * smoothstep(-0.55, -0.1, up) * 0.85);
    c = mix(c, vec3(0.018, 0.020, 0.026), flag);
    // soft boxes
    float key = smoothstep(0.50, 0.40, abs(a + 0.55 - uTilt.x * 0.5)) * smoothstep(0.17, 0.10, abs(up - 0.60 - uTilt.y * 0.2));
    float strip = smoothstep(0.10, 0.06, abs(a - 0.62 - uTilt.x * 0.5)) * smoothstep(0.62, 0.50, abs(up - 0.18));
    float low = smoothstep(0.9, 0.7, abs(a)) * smoothstep(0.06, 0.03, abs(up + 0.34));
    vec3 warm = mix(vec3(1.0), vec3(1.0, 0.80, 0.62), max(dusk, ring * 0.7));
    c += warm * (key * 2.6 + strip * 1.9) * (0.75 + 0.8 * ring) + mix(vec3(0.55, 0.68, 1.0), vec3(1.0, 0.45, 0.30), ring) * low * 0.75;
    return c;
}
#ifdef FRAGMENT
/** What the metal shows in direction d: looked up in the panorama that //@back paints once per frame, and as blurred as this pixel's piece of metal is curved. */
vec3 mirror(vec3 d) {
    vec2 uv = vec2(atan(d.x, d.z) / TAU + 0.5, d.y * 0.5 + 0.5), dx = dFdx(uv), dy = dFdy(uv); dx.x -= floor(dx.x + 0.5); dy.x -= floor(dy.x + 0.5);
    return textureGrad(uBack, uv, clamp(dx * 0.6, -0.12, 0.12), clamp(dy * 0.6, -0.12, 0.12)).rgb;
}
#endif
vec3 room(vec2 uv) {
    // Seamless backdrop: floor sweeps up into the wall; warmer in the evening.
    float y = uv.y, dusk = 1.0 - smoothstep(-0.45, 0.35, uDay.y);
    vec3 top = mix(vec3(0.80, 0.815, 0.845), vec3(0.60, 0.60, 0.66), dusk), mid = mix(vec3(0.735, 0.75, 0.785), vec3(0.55, 0.535, 0.575), dusk), low = mix(vec3(0.60, 0.615, 0.655), vec3(0.42, 0.41, 0.455), dusk);
    vec3 c = mix(low, mid, smoothstep(0.0, 0.42, y)); c = mix(c, top, smoothstep(0.38, 1.0, y));
    float pool = exp(-dot((uv - vec2(0.36, 0.66)) * vec2(1.3, 1.0), (uv - vec2(0.36, 0.66)) * vec2(1.3, 1.0)) * 5.0);
    c *= 1.0 + 0.16 * pool;
    // Ringing: morning in the studio, from the floor up.
    float r = uAlarm.y; vec3 sky = mix(vec3(1.22, 0.66, 0.40), vec3(1.04, 0.90, 0.80), smoothstep(0.0, 0.85, y)); float sun = exp(-dot((uv - vec2(0.5, 0.08 + 0.10 * r)) * vec2(1.0, 1.9), (uv - vec2(0.5, 0.08 + 0.10 * r)) * vec2(1.0, 1.9)) * 7.0);
    return mix(c, c * sky, r * 0.92) + vec3(1.0, 0.52, 0.24) * sun * r * (0.52 + 0.06 * sin(uT.x * TAU));
}
// The drops: uAct[i] = xy px, radius px, stretch.
const int DROPS = 12;
//@back scale=0.2 mips=1
// The studio all around: left to right the way round, bottom to top.
vec4 back(vec2 P) { vec2 uv = P / uOut.xy * 2.0 - 1.0; return vec4(studio(uv.x * PI, uv.y), 1.0); }
//@main
vec3 world(vec2 P) {
    vec2 uv = P / uOut.xy;
    vec3 c = room(uv);
    // Contact shadow and the light the metal throws on the wall behind it.
    vec2 off = vec2(0.012, -0.013) + uTilt.xy * vec2(-0.006, -0.006);
    float s1 = textureLod(uGlyphs, uv - off * 0.45, 2.2).a, s2 = textureLod(uGlyphs, uv - off, 4.2).a, s3 = textureLod(uGlyphs, uv - off * 2.2, 5.6).a;
    float sh = 0.46 * s1 + 0.42 * s2 + 0.34 * s3;
    float drop = 0.0;
    for (int i = 0; i < DROPS; i++) {
        vec4 b = uAct[i]; if (b.z < 0.5) continue;
        vec2 d = P - b.xy + off * uOut.y * 0.35 * min(b.z / (0.05 * uOut.x), 1.0);
        drop = max(drop, exp(-dot(d, d) / (b.z * b.z) * 0.95) * 0.62);
    }
    c *= 1.0 - max(sat(sh), drop) * vec3(0.62, 0.60, 0.55);
    float caustic = textureLod(uGlyphs, uv + off * 1.5, 3.4).a * (1.0 - sat(s2 * 2.0)) * 0.16;
    c += vec3(1.0, 0.98, 0.94) * caustic;
    // The timer: a shallow pool that drains.
    float pool = uMode.z * uTimer.z;
    if (pool > 0.01) {
        vec2 q = (P - vec2(uOut.x * 0.5, uHero.y - uHero.w - 74.0 * uOut.z)) / uOut.x;
        float d = sdRound(q, vec2(0.36 * uTimer.x + 0.004, 0.008), 0.008) * uOut.x, h = sat(-d / (0.008 * uOut.x));
        vec3 n = normalize(vec3(0.0, sign(q.y) * (1.0 - h) * 1.2, 0.5 + h));
        c = mix(c, mirror(reflect(vec3(0.0, 0.0, -1.0), n)), fill(d / uPx) * pool);
    }
    return c;
}
//@numerals reach=9.0
// Everything liquid: x the distance in px (negative inside), yz its slope. Two fluids that flow into each other share the
// slope as they share the distance, so it is carried along instead of measuring the whole fluid five times.
void join(inout vec3 a, vec3 b, float k) { float h = clamp(0.5 + 0.5 * (b.x - a.x) / k, 0.0, 1.0); a = vec3(mix(b.x, a.x, h) - k * h * (1.0 - h), mix(b.yz, a.yz, h)); }
vec3 liquid(vec2 P, float cap, int near, float wob, float t, float e) {
    vec2 ex = vec2(e, 0.0), ey = vec2(0.0, e); float s = cap / (2.0 * e);
    vec3 f = vec3(dNew(P) * cap, (dNew(P + ex) - dNew(P - ex)) * s, (dNew(P + ey) - dNew(P - ey)) * s);
    // The old figure thins out while the new one swells in, with a liquid neck between them.
    if (changing()) {
        float u = fract(readOld(P).w); f.x += 0.16 * cap * (1.0 - smoothstep(0.1, 0.75, t));
        join(f, vec3((dOld(P) + 0.16 * smoothstep(0.15, 0.8, u) + 0.5 * step(0.995, u)) * cap, (dOld(P + ex) - dOld(P - ex)) * s, (dOld(P + ey) - dOld(P - ey)) * s), 0.11 * cap);
    }
    // Surface tension wobbles while a figure changes or the phone is touched.
    if (wob > 0.01) { vec2 w = vec2(P.x / cap * 13.0 + uT.x * 9.0, P.y / cap * 11.0 - uT.x * 7.0); f += 0.012 * wob * vec3(sin(w.x) * sin(w.y) * cap, 13.0 * cos(w.x) * sin(w.y), 11.0 * sin(w.x) * cos(w.y)); }
    // Drops close to the figures, listed from uAct[16] on: they join the fluid.
    float kk = 0.085 * max(cap, 40.0);
    for (int i = 0; i < near; i++) { vec4 b = uAct[16 + i]; vec2 q = P - b.xy; float l = max(length(q), 1e-3); join(f, vec3(l - b.z, q / l), max(kk * min(b.z / (0.09 * cap), 1.0), 1.0)); }
    return f;
}
vec4 numeral(vec2 P) {
    int near = int(uAct[31].x + 0.5); vec4 f = readNew(P); if (near == 0 && !changing() && f.x > 0.03) return vec4(0.0);
    Ink k = unpackInk(f, 0.0); float cap = k.cap, wob = (1.0 - k.t) * step(k.t, 0.995) + uPulse2.y * 0.35;
    float e = max(uPx * (uPx > 1.3 ? 1.5 : 1.0), cap * 0.006); // painted small: a wider step, or the ridge between two slopes turns into dots
    vec3 fluid = liquid(P, cap, near, wob, fract(f.w), e); float d = fluid.x; vec2 g = fluid.yz;
    bool small = k.slot >= 8;
    float R = max(0.112 * (small ? cap : uSlot[2].z), 6.0);  // how far the bulge reaches in from the edge
    float a = fill(d / uPx);
    if (a <= 0.0) return vec4(0.0);
    // A drop's profile: steep at the rim, flat in the middle.
    float x = sat(-d / R), s = 1.0 - x;
    // Level before the middle of the stroke is reached: no ridge where the two sides meet.
    s *= smoothstep(1.0, 0.55, x);
    float slope = s / sqrt(max(1.0 - s * s, 0.02));
    vec2 G = g * min(slope, 6.0);
    float l = length(P - uTouch.xy) / unitPx();
    G += normalize(P - uTouch.xy + 1e-3) * sin(l * 42.0 - uT.x * 12.0) * exp(-l * 6.0) * 0.35 * uTouch.z;
    vec3 n = normalize(vec3(G, 1.0));
    vec3 v = normalize(vec3((P - 0.5 * uOut.xy) / uOut.y * 0.55, -1.0));
    vec3 r = reflect(v, n);
    vec3 col = mirror(r);
    // The metal reflects itself and the wall close by.
    float fres = 0.80 + 0.20 * pow(1.0 - sat(-dot(v, n)), 3.0);
    col = mix(col * fres, behind(P + r.xy * 60.0 * uOut.z) * 0.95, 0.10 * (1.0 - abs(r.z)));
    col *= vec3(0.965, 0.98, 1.0);
    // Deep crease at the very rim: the line that makes it stand off the wall.
    col *= mix(0.30, 1.0, smoothstep(0.0, 0.13, x));
    // The small seconds are of darker metal: they have to be read, not admired.
    if (small) col *= vec3(0.50, 0.52, 0.56);
    // At the bedside the picture is shown as its negative: dark metal is what glows there.
    col *= mix(1.0, 0.13, uPulse2.w);
    // Urgency warms the metal from within.
    col = mix(col, col * vec3(1.6, 0.42, 0.25), sat(uMode.z * uTimer.w) * (0.45 + 0.35 * sin(uT.x * TAU)));
    return vec4(col * a, a);
}
//@sprites drops count=12 blend=over layer=front fixed=1
VARY vec2 vP; flat VARY vec4 vB;
//@vert
void main() {
    vec4 b = uAct[gl_InstanceID]; vB = b;
    vec2 c = corner(), hb = 0.5 / uFieldBox.zw, m = uFieldBox.xy + hb;
    vP = b.xy + c * (b.z + 2.0);
    // Drops inside the numeral field are part of the fluid there.
    vec2 o = abs(b.xy - m) - hb + b.z + 2.0;
    gl_Position = b.z < 0.5 || max(o.x, o.y) < 0.0 ? GONE : place(vP);
}
//@frag
vec4 sprite() {
    vec2 inside = (gl_FragCoord.xy - uFieldBox.xy) * uFieldBox.zw;
    if (all(greaterThan(inside, vec2(0.0))) && all(lessThan(inside, vec2(1.0)))) discard;
    vec2 q = (vP - vB.xy) / vB.z; float r2 = dot(q, q), a = fill((sqrt(r2) - 1.0) * vB.z);
    if (a <= 0.0) discard;
    float s = min(sqrt(r2), 0.995);
    vec3 n = normalize(vec3(q / max(s, 1e-3) * min(s / sqrt(1.0 - s * s), 6.0), 1.0));
    vec3 v = normalize(vec3((vP - 0.5 * uOut.xy) / uOut.y * 0.55, -1.0));
    vec3 c = mirror(reflect(v, n)) * vec3(0.965, 0.98, 1.0);
    c *= mix(0.30, 1.0, smoothstep(0.0, 0.13, 1.0 - s));
    return vec4(c * a, a);
}
