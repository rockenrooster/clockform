//@frag
uniform sampler2D uSrc;
uniform vec4 uA;   // xy source texel, zw 1 / target size
uniform vec4 uB;   // x weight
layout(location = 0) out vec3 o;
void main() {
    vec2 uv = gl_FragCoord.xy * uA.zw, e = uA.xy;
    vec3 s = (texture(uSrc, uv + e * vec2(-0.5, 0.5)).rgb + texture(uSrc, uv + e * vec2(0.5, 0.5)).rgb + texture(uSrc, uv + e * vec2(0.5, -0.5)).rgb + texture(uSrc, uv + e * vec2(-0.5, -0.5)).rgb) * 2.0;
    s += texture(uSrc, uv + vec2(-e.x, 0)).rgb + texture(uSrc, uv + vec2(e.x, 0)).rgb + texture(uSrc, uv + vec2(0, e.y)).rgb + texture(uSrc, uv - vec2(0, e.y)).rgb;
    o = s / 12.0 * uB.x;
}
