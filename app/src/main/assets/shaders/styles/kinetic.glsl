// Kinetic. A wall of clay pins, each a real block that slides in and out. The numerals are nothing but pins pushed
// forward: their paint shows and they throw shadows. Waves run through the wall from every touch and every second.
//@hero layout=stack set=geo pen=0.215 condense=1.14 track=0.13 leading=0.17 change=0.95 stagger=0.12 small=0.001 cap=0.42 rise=0.42 fill=0.98 label=1.0
//@post exposure=1.0 bloom=0.06 threshold=2.0 vignette=0.14 grain=0.010 saturation=1.04 contrast=0.05
//@common
// Pins per row and their size in px.
float pitch() { return min(uOut.x, uOut.y) / 36.0; }
const float TALL = 2.3;                       // height of a fully raised pin in pitches
const vec2 LEAN = vec2(-0.36, 0.40);         // the wall is seen at a slant: what is higher moves this way
vec2 cells() { return floor(uOut.xy / pitch()) + 3.0; }
/** Towards the sun: it wanders over the wall with the hour and rises with the alarm. */
vec3 sunDir() {
    float day = sat((uClock.x - 6.0) / 12.0), a = mix(2.55, 0.60, day) - uTilt.x * 0.3; if (uDay.y < -0.05) a = 2.2; a = mix(a, 2.4, uAlarm.y);
    return normalize(vec3(cos(a) * 0.95, 0.74 + 0.10 * uTilt.y, 0.80));
}
vec2 centre(vec2 id) { return (id - 0.5 * (cells() - 1.0)) * pitch() + 0.5 * uOut.xy; }
/** How far a pin stands out (1 = fully), and how much of its paint shows: worked out once per pin and frame. */
vec2 push(vec2 id) {
    vec2 c = centre(id); float p = pitch();
    float k = textureLod(uGlyphs, c / uOut.xy, 1.0).a, h = smoothstep(0.42, 0.62, k);
    float r = hash1(id + 7.0), U = unitPx();
    // The wall at rest is never quite still.
    float idle = 1.9 * max(texture(uFbm, id * 0.0062 + vec2(uT.z * 0.0055, -uT.z * 0.0038)).r - 0.44, 0.0) + 0.05 * r;
    float d = length(c - uHero.xy) / U;
    float beat = exp(-sq((d - uBeat.x * 2.6) * 5.0)) * 0.10 * exp(-uBeat.x * 1.6) * (uMode.x + uMode.z * uTimer.z);
    float big = exp(-sq((d - uBeat.y * 1.5) * 3.2)) * 0.55 * exp(-uBeat.y * 0.9);
    float w = 0.0;
    for (int i = 0; i < 4; i++) { vec4 q = uRipple[i]; if (q.z > 3.0) continue; float e = length(c - q.xy) / U; w += sin((e - q.z * 1.5) * 15.0) * exp(-sq((e - q.z * 1.5) * 3.0)) * exp(-q.z * 1.5) * 0.24 * min(q.w, 1.2); }
    float t = length(c - uTouch.xy) / U; w -= 0.30 * uTouch.z * exp(-t * t * 22.0);
    // A timer is a row of pins that sinks back from the right.
    float row = 0.0, bar = step(abs(c.y - (uHero.y - uHero.w - 7.0 * p)), 0.5 * p) * step(abs(c.x - uHero.x), 13.5 * p) * uMode.z * uTimer.z;
    row = bar * smoothstep(0.0, 0.06, uTimer.x - (c.x - uHero.x + 13.5 * p) / (27.0 * p));
    float flow = uMode.w * uWatch.y * 0.16 * sin(c.x / p * 0.42 - uWatch.x * 5.0 + c.y / p * 0.16) * (1.0 - h);
    h = h * mix(1.0, 0.72 + 0.28 * sin(uT.x * TAU * 1.0), uMode.z * uTimer.w) + 0.55 * row;
    float alarm = uAlarm.y * 0.35 * sin(d * 9.0 - uT.x * 5.0) * (1.0 - 0.7 * h);
    return vec2(max(0.06 + idle * (1.0 - h) * smoothstep(0.0, 0.25, 0.42 - k) + h * 0.94 + (beat + big + w + flow + alarm) * mix(1.0, 0.35, h), 0.0), max(smoothstep(0.42, 0.62, k), row));
}
// How far the evening has come. Not at the bedside: there the picture is shown as its negative, and that needs a bright wall.
float evening() { return (1.0 - smoothstep(-0.30, 0.45, uDay.y)) * (1.0 - uPulse2.w); }
vec3 wallTint() { return mix(vec3(0.80, 0.735, 0.660), vec3(0.50, 0.44, 0.50), evening() * 0.75) * (1.0 + 0.2 * uPulse2.w); }
vec3 paint(vec2 id) {
    // Terracotta running to rose over the wall.
    float k = sat((centre(id).y - uHero.y) / max(uHero.w * 2.2, 1.0) + 0.5);
    vec3 a = mix(vec3(0.70, 0.110, 0.045), vec3(0.86, 0.235, 0.070), k);
    return mix(a, vec3(0.80, 0.03, 0.02), uMode.z * uTimer.w) * (1.0 - 0.85 * uPulse2.w);
}
/** The same, looked up. */
//@back cells=36 alpha=1
// One texel per pin: height, paint, and how much higher the pins between it and the sun are. All that a vertex needs to know
// comes from here: 63 000 vertices that each look round for themselves, with multisampling, are more than some GPUs survive.
vec4 back(vec2 P) {
    vec2 id = floor(gl_FragCoord.xy), h = push(id); vec3 L = sunDir(); float up = 0.0;
    for (int j = 1; j < 4; j++) { vec2 s = id + round(L.xy / L.z * float(j) * 0.62); up = max(up, max(push(s).x, max(push(s + vec2(1, 0)).x, push(s - vec2(1, 0)).x)) - h.x); }
    return vec4(h, up, 1.0);
}
//@common
vec3 lift(vec2 id) { return texelFetch(uBack, ivec2(clamp(id, vec2(0.0), cells() - 1.0)), 0).xyz; }
//@main msaa=4
vec3 world(vec2 P) { return wallTint() * 0.10; }
//@sprites pins count=0 verts=18 blend=none depth=1
VARY vec3 vN; VARY vec2 vF; VARY float vZ; flat VARY vec2 vId; flat VARY vec2 vH; VARY vec2 vW; flat VARY vec4 vL;
//@vert
void main() {
    vec2 n = cells(); float i = float(gl_InstanceID);
    vec2 id = vec2(mod(i, n.x), floor(i / n.x));
    if (id.y >= n.y) { gl_Position = GONE; return; }
    int face = gl_VertexID / 6, k = gl_VertexID % 6;
    vec2 q = k == 0 ? vec2(-1, -1) : k == 1 || k == 3 ? vec2(1, -1) : k == 2 || k == 5 ? vec2(-1, 1) : vec2(1, 1);
    vec3 h = lift(id); float p = pitch(), r = p * 0.468, z1 = h.x * p * TALL;
    vec3 v, m;
    if (face == 0) { v = vec3(q * r, z1); m = vec3(0, 0, 1); }
    else if (face == 1) { v = vec3(r, q.x * r, q.y > 0.0 ? z1 : 0.0); m = vec3(1, 0, 0); }          // the slant shows only right and lower sides
    else { v = vec3(q.x * r, -r, q.y > 0.0 ? z1 : 0.0); m = vec3(0, -1, 0); }
    vec2 c = centre(id); vec3 w = vec3(c + v.xy, v.z);
    // Camera straight ahead, a little below the middle; it moves with the tilt.
    float D = 2.4 * max(uOut.x, uOut.y) * 0.5; vec2 eye = 0.5 * uOut.xy;
    float s = D / (D - w.z); vec2 S = eye + (w.xy - eye) * s + (LEAN + uTilt.xy * vec2(-0.45, -0.45)) * w.z - LEAN * p * 0.5;
    vN = m; vF = q; vZ = v.z / p; vId = id; vH = h.xy; vW = w.xy; vL = vec4(sunDir(), h.z); // w: can anything between it and this pin shade it?
    gl_Position = vec4(S / uOut.xy * 2.0 - 1.0, 0.9 - (w.z + dot(m.xy, vec2(0.0))) / (p * 9.0), 1.0);
}
//@frag
vec4 sprite() {
    float p = pitch(), z = vZ; vec3 n = vN;
    vec3 base = mix(wallTint() * (0.94 + 0.10 * hash1(vId)), paint(vId), vH.y);
    // Sides are raw clay, painted near the front where the pin belongs to a figure.
    if (n.z < 0.5) base = mix(wallTint() * 0.80, paint(vId) * 0.80, vH.y * smoothstep(0.10, 0.45, z / max(vH.x * TALL, 0.01)));
    vec3 L = vL.xyz;
    vec3 sun = mix(vec3(1.30, 1.18, 1.02), vec3(0.62, 0.52, 0.66), evening()) * (1.0 + 0.5 * uAlarm.y);
    // Shadow: walk towards the light over the neighbours.
    vec2 st = L.xy / L.z; float lit = 1.0;
    vec3 o = vec3(vW + n.xy * 0.02 * p, z * p);
    if (dot(n, L) > 0.0 && (vL.w > 0.05 || n.z < 0.5)) for (int i = 0; i < 7; i++) {
        float t = (float(i) + 0.55) * 0.37 * p; vec3 w = o + vec3(st * t, t);
        vec2 id = floor((w.xy - 0.5 * uOut.xy) / p + 0.5 * cells());
        if (id == vId && n.z > 0.5) continue;
        float h = lift(id).x * TALL * p;
        lit = min(lit, 1.0 - smoothstep(-0.02 * p, (0.05 + 0.05 * float(i)) * p, h - w.z));
    }
    // Open sky in front: pins that stand deep between tall ones get less of it.
    float occ = 0.0;
    if (n.z > 0.5) {
        vec2 f = vF; vec4 nb = max(vec4(lift(vId - vec2(1, 0)).x, lift(vId + vec2(1, 0)).x, lift(vId + vec2(0, 1)).x, lift(vId - vec2(0, 1)).x) - vH.x, 0.0);
        occ += dot(min(nb * 1.5, 1.0), exp(vec4(-1.0 - f.x, f.x - 1.0, f.y - 1.0, -1.0 - f.y) * 1.1));
        occ = min(occ * 0.55, 0.75);
    } else occ = 0.72 * exp(-max(z - 0.10, 0.0) * 2.6);
    // By night the cracks would glow like a grid of fire: only a hint of them.
    occ *= 1.0 - 0.6 * uPulse2.w; lit = mix(lit, 1.0, 0.6 * uPulse2.w);
    vec3 sky = mix(vec3(0.60, 0.66, 0.76), vec3(0.30, 0.29, 0.44), evening()), bounce = vec3(0.52, 0.42, 0.34);
    vec3 amb = mix(bounce, sky, 0.5 + 0.5 * n.y) * (0.62 + 0.10 * n.z);
    vec3 c = base * (amb * (1.0 - occ) + sun * max(dot(n, L), 0.0) * lit * 0.92);
    if (n.z > 0.5) {
        // A bevel that catches the sun, a fingerprint of the mould.
        vec2 e = 1.0 - abs(vF); float b = smoothstep(0.16, 0.0, min(e.x, e.y));
        vec2 dir = e.x < e.y ? vec2(sign(vF.x), 0.0) : vec2(0.0, sign(vF.y));
        c += base * b * (0.42 * max(dot(dir, normalize(L.xy)), 0.0) * lit - 0.20 * max(-dot(dir, normalize(L.xy)), 0.0));
        c *= 0.975 + 0.05 * texture(uNoise, vW / 256.0 / uOut.z).r;
    }
    return vec4(c, 1.0);
}
//@numerals stencil=1
// Only a stencil: the pins read it from the numerals' light.
vec4 numeral(vec2 P) {
    if (uGlow < 0.5) return vec4(0.0);
    float d = melt(P); Ink k = inkNew(P);
    return vec4(0.0, 0.0, 0.0, sat(0.5 - d * k.cap / uPx));
}
