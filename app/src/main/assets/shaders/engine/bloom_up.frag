#version 300 es
// ClockForm engine: 9-tap tent upsample, added (blend ONE, ONE) onto the next larger mip, scaled by uWeight.
precision highp float;

in vec2 vUv;
out vec4 o;

uniform sampler2D uSrc;
uniform vec2  uTexel;  // 1 / source size
uniform float uWeight;

void main() {
    vec4 d = vec4(uTexel.x, uTexel.y, -uTexel.x, 0.0);
    vec3 s = texture(uSrc, vUv - d.xy).rgb;
    s += texture(uSrc, vUv - d.wy).rgb * 2.0;
    s += texture(uSrc, vUv - d.zy).rgb;
    s += texture(uSrc, vUv + d.zw).rgb * 2.0;
    s += texture(uSrc, vUv).rgb * 4.0;
    s += texture(uSrc, vUv + d.xw).rgb * 2.0;
    s += texture(uSrc, vUv + d.zy).rgb;
    s += texture(uSrc, vUv + d.wy).rgb * 2.0;
    s += texture(uSrc, vUv + d.xy).rgb;
    o = vec4(s * (uWeight / 16.0), 1.0);
}
