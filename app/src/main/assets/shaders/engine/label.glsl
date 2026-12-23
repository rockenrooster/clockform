// A line of text drawn by the system (any script), tinted by the world, with a soft halo or shadow behind it.
//@vert
uniform vec4 uA;   // px: x, y (bottom left), width, height
out vec2 vUv;
void main() {
    vec2 q = vec2(gl_VertexID & 1, gl_VertexID >> 1);
    vUv = vec2(q.x, 1.0 - q.y);
    gl_Position = vec4((uA.xy + q * uA.zw) / uOut.xy * 2.0 - 1.0, 0.0, 1.0);
}
//@frag
uniform sampler2D uSrc;
uniform vec4 uB;   // colour, alpha
uniform vec4 uC;   // halo colour, strength
in vec2 vUv;
layout(location = 0) out vec4 o;
void main() {
    float a = texture(uSrc, vUv).r * uB.a;
    float h = (textureLod(uSrc, vUv, 2.0).r * 0.5 + textureLod(uSrc, vUv, 3.0).r * 0.9 + textureLod(uSrc, vUv, 4.0).r * 0.8) * uC.a * uB.a;
    h = min(h, 1.0) * (1.0 - a);
    o = vec4(uB.rgb * a + uC.rgb * h, a + h * (1.0 - uC.w * 0.0));
}
