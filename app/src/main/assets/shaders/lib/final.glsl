// ClockForm: the last pass, straight to the screen: world + bloom -> tone map -> grain. Also part of every world's
// numeral program, which paints in HDR over what `behind()` returns.
uniform sampler2D uScene;
uniform sampler2D uBloom;
uniform vec4 uPostA;  // x exposure, y bloom strength, z saturation, w contrast
uniform vec4 uPostB;  // x vignette, y grain, z softness (0 crisp .. 1 defocused), w bloom normalisation
uniform float uGlow;  // 1 while the numerals are painted only for the light they give
/** The world at a place, HDR, bloom included: what glass numerals refract. */
vec3 behind(vec2 P) {
    if (uGlow > 0.5) return vec3(0.0);
    vec2 uv = P / uOut.xy;
    mediump vec3 c = texture(uScene, uv).rgb;           // the last frame's bloom is already in it
    if (uPostB.z > 0.0) c = mix(c, texture(uBloom, uv).rgb * uPostB.w, uPostB.z);
    return c;
}
mediump vec3 encode(mediump vec3 c) { c = clamp(c, 0.0, 1.0); return mix(c * 12.92, 1.055 * pow(c, vec3(0.41666)) - 0.055, step(vec3(0.0031308), c)); }
/** Linear up to 0.6, then a shoulder on the brightest channel: hues survive, white-hot cores burn out to white. */
mediump vec3 tone(mediump vec3 c) {
    mediump float m = max(c.r, max(c.g, c.b));
    if (m <= 0.6) return c;
    mediump float k = 1.0 - 0.4 * exp(1.5 - 2.5 * min(m, 8.0));
    return mix(c * (k / m), vec3(k), 0.9 * smoothstep(1.2, 9.0, m));
}
mediump vec3 finish(mediump vec3 c, vec2 P) {
    mediump vec2 q = (P / uOut.xy - 0.5) * vec2(mix(1.0, uOut.x / uOut.y, 0.6), 1.0);
    c *= mix(1.0, smoothstep(0.92, 0.18, length(q) * 1.12), uPostB.x);
    c *= uPostA.x * (1.0 - 0.45 * uPulse2.z);
    // Bedside: dim, and the blue goes. A light world would still light the room: it turns into its own negative.
    if (uPulse2.w > 0.0) {
        mediump float y = luma(c); if (uBase.w > 0.5) { y = 1.0 - sqrt(clamp(y, 0.0, 1.0)); y *= y * 1.25; }
        c = mix(c, vec3(y) * vec3(1.0, 0.36, 0.14) * 0.30, uPulse2.w);
    }
    c = tone(max(c, 0.0));
    mediump float l = dot(c, vec3(0.2126, 0.7152, 0.0722));
    mediump vec3 s = encode(mix(vec3(l), c, uPostA.z));
    s = mix(s, s * s * (3.0 - 2.0 * s), uPostA.w);
    // Grain that moves, and enough of it everywhere to hide the steps of eight bits.
    mediump float n = ign(gl_FragCoord.xy + 5.588 * mod(uT.x * 60.0, 64.0)) - 0.5;
    s += n * (uPostB.y * (1.0 - 0.6 * l) + 1.0 / 255.0);
    return s;
}
