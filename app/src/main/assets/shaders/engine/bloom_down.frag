#version 300 es
// ClockForm engine: dual-filter downsample (5 bilinear taps).
precision highp float;

in vec2 vUv;
out vec4 o;

uniform sampler2D uSrc;
uniform vec2 uTexel;   // 1 / source size

void main() {
    vec3 s = texture(uSrc, vUv).rgb * 4.0;
    s += texture(uSrc, vUv - uTexel).rgb;
    s += texture(uSrc, vUv + uTexel).rgb;
    s += texture(uSrc, vUv + vec2(uTexel.x, -uTexel.y)).rgb;
    s += texture(uSrc, vUv - vec2(uTexel.x, -uTexel.y)).rgb;
    o = vec4(s * 0.125, 1.0);
}
