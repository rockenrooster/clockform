//@frag
uniform sampler2D uSrc;
uniform vec4 uA;   // xy source texel, zw 1 / target size
layout(location = 0) out vec3 o;
void main() {
    vec2 uv = gl_FragCoord.xy * uA.zw, e = uA.xy;
    vec3 s = texture(uSrc, uv).rgb * 4.0;
    s += texture(uSrc, uv + e * vec2(-1, -1)).rgb + texture(uSrc, uv + e * vec2(1, -1)).rgb;
    s += texture(uSrc, uv + e * vec2(-1, 1)).rgb + texture(uSrc, uv + e).rgb;
    o = s * 0.125;
}
