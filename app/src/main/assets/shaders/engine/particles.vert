#version 300 es
// ClockForm engine: stateless GPU particles. Every particle is a pure function of (instance id, seed, time), so the
// CPU uploads only a handful of uniforms per draw. Instanced triangle strip, 4 vertices, no vertex buffers.
precision highp float;
precision highp int;

uniform vec2  uRes;        // target px
uniform float uTime;       // particle clock (s)
uniform float uPxPerDp;    // target px per dp
uniform int   uKind;       // ParticleKind: 0 DUST 1 SPARKS 2 RAIN 3 BUBBLES 4 STARS
uniform int   uBurstMode;  // 0 ambient field, 1 burst
uniform float uSeed;
uniform vec3  uColorA;
uniform vec3  uColorB;
uniform float uSize;       // dp at depth 1
uniform float uSpeed;      // dp/s
uniform float uGravity;    // dp/s^2, positive pulls down
uniform float uIntensity;
uniform vec4  uOrigin;     // burst: xy origin (target px), z age (s), w strength
uniform vec4  uTouch;      // xy target px, z pressed 0..1
uniform float uMotion;
uniform float uEnergy;
uniform float uBurstSpeed; // burst speed multiplier (glyph puffs are gentle)
uniform vec4  uSpawn;      // burst from the hero: xy half extents of the hero box (target px), z 1 = spawn on its edge

out vec2 vQ;
out vec4 vColor;
flat out int vShape;       // 0 soft dot, 1 bubble ring, 2 streak, 3 glint

const float TAU = 6.28318530718;

vec4 hash41(float n) {
    vec4 p4 = fract(vec4(n) * vec4(0.1031, 0.1030, 0.0973, 0.1099));
    p4 += dot(p4, p4.wzxy + 33.33);
    return fract((p4.xxyz + p4.yzzw) * p4.zywx);
}

vec2 touchPush(vec2 pos, float z) {
    vec2 dv = pos - uTouch.xy;
    float dl = length(dv) + 1e-3;
    float rad = 150.0 * uPxPerDp;
    return pos + dv / dl * uTouch.z * 46.0 * uPxPerDp * z * exp(-dl * dl / (rad * rad));
}

void main() {
    vec2 corner = vec2(float(gl_VertexID & 1), float(gl_VertexID >> 1)) * 2.0 - 1.0;
    float id = float(gl_InstanceID);
    vec4 h = hash41(id * 1.6180339 + uSeed * 97.13 + 1.0);
    vec4 h2 = hash41(id * 2.7182818 + uSeed * 31.71 + 7.0);
    float dp = uPxPerDp;
    float t = uTime;

    vec2 pos = vec2(0.0);
    vec2 axis = vec2(1.0, 0.0);
    float halfLen = 1.0;
    float halfWid = 1.0;
    float alpha = 0.0;
    int shape = 0;
    vec3 col = mix(uColorA, uColorB, h2.x);

    if (uBurstMode == 0) {
        float z = mix(0.35, 1.0, h.z);
        float sz = uSize * dp * z * (0.5 + h.w);
        if (uKind == 0) {
            // DUST: slow drifting motes catching the light.
            vec2 drift = vec2(cos(h2.y * TAU), sin(h2.y * TAU)) * uSpeed * dp * z;
            vec2 wob = vec2(sin(t * 0.37 * (0.5 + h2.z) + h.y * 20.0), cos(t * 0.29 * (0.5 + h2.w) + h.x * 20.0)) * 16.0 * dp * z;
            vec2 span = uRes + vec2(4.0 * sz);
            pos = mod(h.xy * span + drift * t + wob, span) - 2.0 * sz;
            pos = touchPush(pos, z);
            float tw = 0.5 + 0.5 * sin(t * (0.6 + 1.4 * h2.z) + h.w * 30.0);
            alpha = (0.25 + 0.75 * tw * tw) * z;
            halfLen = sz; halfWid = sz;
            shape = 0;
        } else if (uKind == 1) {
            // SPARKS: embers rising from below, cooling as they climb.
            float life = 2.0 + 3.0 * h.w;
            float ph = fract(t / life + h.z);
            float age = ph * life;
            vec2 start = vec2(h.x * uRes.x, (h.y * 0.6 - 0.1) * uRes.y);
            vec2 v0 = vec2((h2.y - 0.5) * 0.5, 1.0) * uSpeed * dp * z;
            pos = start + v0 * age;
            pos.y -= 0.5 * uGravity * dp * age * age;
            pos.x += sin(age * 2.1 + h2.z * TAU) * 14.0 * dp * z;
            vec2 vel = v0 + vec2(cos(age * 2.1 + h2.z * TAU) * 29.0 * dp * z, -uGravity * dp * age);
            axis = normalize(vel + vec2(1e-4, 0.0));
            float fl = 0.75 + 0.25 * sin(t * 13.0 + h.x * 50.0);
            alpha = smoothstep(0.0, 0.08, ph) * (1.0 - smoothstep(0.55, 1.0, ph)) * fl * z;
            col = mix(uColorA * 1.5, uColorB, ph);
            sz *= 0.6;
            halfLen = sz + length(vel) * 0.03; halfWid = sz * 0.6;
            shape = 2;
        } else if (uKind == 2) {
            // RAIN: wind-slanted streaks that splash on the bottom edge.
            float vy = uSpeed * dp * z * (0.8 + 0.4 * h.w);
            float wind = -0.12 * vy;
            float floorY = uRes.y * 0.02 * h2.z;
            float fallH = uRes.y * 1.05 + 2.0 * sz - floorY;
            float period = fallH / max(vy, 1.0);
            float splash = 0.32;
            float cyc = period + splash;
            float tt = fract(t / cyc + h.y) * cyc;
            float x0 = h.x * uRes.x * 1.25 - 0.1 * uRes.x;
            if (tt < period) {
                pos = vec2(x0 + wind * tt, uRes.y * 1.05 + 2.0 * sz - vy * tt);
                axis = normalize(vec2(wind, -vy));
                halfLen = sz * 0.6 + vy * 0.014; halfWid = max(sz * 0.28, 0.6);
                alpha = 0.55 * z;
                shape = 2;
            } else {
                float age = (tt - period) / splash;
                pos = vec2(x0 + wind * period, floorY);
                float r = sz * (0.8 + age * 9.0);
                halfLen = r; halfWid = r * 0.32;
                alpha = (1.0 - age) * 0.5 * z;
                shape = 1;
            }
        } else if (uKind == 3) {
            // BUBBLES: rising, wobbling, refracting spheres.
            float vy = uSpeed * dp * z * (0.6 + 0.8 * h2.y);
            float span = uRes.y + 4.0 * sz;
            float ph = fract(t * vy / span + h.y);
            pos = vec2(h.x * uRes.x + sin(t * (1.2 + h2.z) + h.w * TAU) * 10.0 * dp * z, -2.0 * sz + ph * span);
            pos = touchPush(pos, z);
            sz *= 0.8 + 0.4 * ph;
            halfLen = sz; halfWid = sz;
            alpha = 0.6 * z * smoothstep(0.0, 0.05, ph) * (1.0 - smoothstep(0.93, 1.0, ph));
            shape = 1;
        } else {
            // STARS: twinkling points with parallax depth.
            float zs = mix(0.15, 1.0, h.z * h.z);
            vec2 drift = vec2(sin(t * 0.031 + 1.3), cos(t * 0.023)) * 36.0 * dp * uMotion;
            float m = 40.0 * dp;
            pos = h.xy * (uRes + 2.0 * m) - m + drift * zs;
            float tw = 0.5 + 0.5 * sin(t * (0.7 + 2.5 * h.w) + h2.y * TAU);
            tw = mix(0.75, tw, 0.25 + 0.75 * uMotion);
            alpha = mix(0.3, 1.0, tw) * zs;
            sz = uSize * dp * (0.35 + 0.8 * zs);
            shape = 0;
            if (h2.w > 0.93) { shape = 3; sz *= 3.5; }
            halfLen = sz; halfWid = sz;
        }
        alpha *= 1.0 + 0.6 * uEnergy;
    } else {
        // Bursts: ballistic motion with linear drag (closed form), per kind.
        float age = uOrigin.z;
        float str = uOrigin.w;
        float ang = h.x * TAU;
        vec2 dir = vec2(cos(ang), sin(ang));
        float sp; float k; float g; float life;
        float sz = uSize * dp * (0.5 + 0.9 * h.w);
        if (uKind == 1) {
            sp = (380.0 + 900.0 * h.y * h.y) * (0.6 + 0.4 * str); k = 2.2; g = 700.0 + max(uGravity, 0.0); life = 0.5 + 1.1 * h.z; shape = 2;
            sz *= 0.6;
        } else if (uKind == 0) {
            sp = (60.0 + 260.0 * h.y) * (0.7 + 0.3 * str); k = 1.6; g = -20.0; life = 1.6 + 2.0 * h.z; shape = 0;
            sz *= 1.6;
        } else if (uKind == 2) {
            dir = normalize(vec2(cos(ang), abs(sin(ang)) + 0.35));
            sp = (250.0 + 600.0 * h.y) * (0.6 + 0.4 * str); k = 0.8; g = 1600.0; life = 0.6 + 0.6 * h.z; shape = 2;
            sz *= 0.5;
        } else if (uKind == 3) {
            sp = (80.0 + 260.0 * h.y) * (0.7 + 0.3 * str); k = 2.5; g = -260.0; life = 2.0 + 2.5 * h.z; shape = 1;
            sz *= 1.2;
        } else {
            sp = (250.0 + 80.0 * h.y) * (0.6 + 0.4 * str); k = 2.0; g = 0.0; life = 0.9 + 0.8 * h.z; shape = h2.w > 0.7 ? 3 : 0;
            if (shape == 3) sz *= 2.5;
        }
        sp *= dp * uBurstSpeed; g *= dp;
        // Bursts of the hero start on a ring just outside its box and fly outward, keeping the numerals clear.
        vec2 o = uOrigin.xy;
        if (uSpawn.z > 0.5) {
            if (uKind == 3) dir.y = abs(dir.y);
            float edge = min(uSpawn.x / max(abs(dir.x), 1e-3), uSpawn.y / max(abs(dir.y), 1e-3));
            o += dir * (edge + (6.0 + 26.0 * h2.w) * dp);
        }
        float e = exp(-k * age);
        pos = o + dir * sp * (1.0 - e) / k;
        pos.y -= g / k * (age - (1.0 - e) / k);
        vec2 vel = dir * sp * e - vec2(0.0, g * (1.0 - e) / k);
        if (uKind == 3) pos.x += sin(age * 4.0 + h2.z * TAU) * 8.0 * dp * min(age, 1.0);
        float ph = age / life;
        alpha = (1.0 - smoothstep(0.55, 1.0, ph)) * step(ph, 1.0) * smoothstep(0.0, 0.03, age) * (0.45 + 0.55 * min(str, 1.6));
        if (uKind == 4) alpha *= mix(0.6, 0.5 + 0.5 * sin(age * 25.0 + h2.y * TAU), uMotion);
        col = mix(mix(uColorA, uColorB, h2.x) * 2.0, mix(uColorA, uColorB, h2.x), smoothstep(0.0, 0.4, ph));
        if (shape == 2) {
            axis = normalize(vel + vec2(1e-4, 0.0));
            halfLen = sz + length(vel) * 0.025; halfWid = sz * 0.55;
        } else {
            halfLen = sz; halfWid = sz;
        }
    }

    vQ = corner;
    vColor = vec4(col * uIntensity, alpha);
    vShape = shape;
    if (alpha <= 0.002) {
        gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
        return;
    }
    vec2 side = vec2(-axis.y, axis.x);
    vec2 p = pos + axis * corner.x * halfLen + side * corner.y * halfWid;
    gl_Position = vec4(p / uRes * 2.0 - 1.0, 0.0, 1.0);
}
