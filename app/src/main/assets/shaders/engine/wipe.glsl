// A change of world: the old one, frozen in a texture, burns away from the numerals outwards.
//@frag
uniform sampler2D uSrc;
uniform vec4 uA;   // x progress 0..1
uniform vec4 uB;   // edge light, already display-encoded
layout(location = 0) out vec4 o;
void main() {
    vec2 P = here(), uv = P / uOut.xy, q = (P - uHero.xy) / uOut.y;
    float n = texture(uFbm, P / uOut.y * 0.55).r * 0.5 + texture(uFbm, P / uOut.y * 1.7 + 0.3).g * 0.18;
    float f = length(q) * 0.92 + n * 0.55 - 0.22;
    float e = uA.x * uA.x * (3.0 - 2.0 * uA.x), k = e * 1.35 - 0.12, x = f - k;
    float a = smoothstep(-0.012, 0.03, x);
    vec2 push = normalize(q + 1e-4) * exp(-x * x * 260.0) * 0.02;
    vec3 c = texture(uSrc, uv - push * vec2(uOut.y / uOut.x, 1.0)).rgb;
    float rim = exp(-x * x * 5200.0) + 0.35 * exp(-x * x * 700.0);
    o = vec4(c * a + uB.rgb * rim * (1.0 - e * 0.5), a);
}
