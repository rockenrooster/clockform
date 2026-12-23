// The numerals of this frame, glyph by glyph, into the field (lib/ink.glsl describes the layout). uA.x 0 new, 1 old.
uniform vec4 uA;
uniform vec4 uGrid;        // atlas columns, rows, cell size in caps
uniform vec4 uB;           // x glyph margin in caps, y vertical travel of a change in caps, z 1 = four-channel atlas
uniform float uWidths[13];
uniform highp sampler2D uAtlas;
//@vert
out vec2 vUv;
flat out vec4 vI;   // slot + t, cap, alpha, unused
flat out vec4 vCell;
void main() {
    vec4 a = uSlot[gl_InstanceID], b = uSlotB[gl_InstanceID];
    float g = uA.x < 0.5 ? b.x : b.y;
    float t = a.w;
    vI = vec4(float(gl_InstanceID) + min(t, 0.998), a.z, b.z, 0.0);
    if (g < -0.5 || a.z < 1.0 || b.z < 0.004 || (uA.x > 0.5 && t >= 0.999)) { gl_Position = vec4(2.0, 2.0, 2.0, 1.0); vUv = vec2(0.0); vCell = vec4(0.0); return; }
    vec2 q = vec2(gl_VertexID & 1, gl_VertexID >> 1);
    vec2 p = q * uGrid.zw - uB.x;
    float e = 1.0 - pow(1.0 - t, 3.0);
    float travel = uA.x < 0.5 ? -(1.0 - e) : e;
    vec2 P = a.xy + (p - vec2(uWidths[int(g)], 1.0) * 0.5) * a.z + vec2(0.0, travel * uB.y * a.z);
    gl_Position = vec4((P - uFieldBox.xy) * uFieldBox.zw * 2.0 - 1.0, 0.0, 1.0);
    vec2 cell = vec2(mod(g, uGrid.x), floor(g / uGrid.x));
    vUv = (cell + q) / uGrid.xy;
    vCell = vec4(cell, cell + 1.0) / uGrid.xyxy;
}
//@frag
in vec2 vUv;
flat in vec4 vI;
flat in vec4 vCell;
layout(location = 0) out vec4 o;
// B-spline reconstruction in four taps: smooth slopes, so light rolls evenly over an enlarged figure.
float smoothD(vec2 uv) {
    vec2 size = vec2(textureSize(uAtlas, 0)), p = uv * size - 0.5, f = fract(p), i = floor(p);
    vec2 w0 = (1.0 - f) * (1.0 - f) * (1.0 - f) / 6.0, w1 = (4.0 - 6.0 * f * f + 3.0 * f * f * f) / 6.0;
    vec2 w3 = f * f * f / 6.0, w2 = 1.0 - w0 - w1 - w3, g0 = w0 + w1, g1 = w2 + w3;
    vec2 a = (i - 0.5 + w1 / g0) / size, b = (i + 1.5 + w3 / g1) / size;
    vec2 lo = vCell.xy + 0.5 / size, hi = vCell.zw - 0.5 / size;
    a = clamp(a, lo, hi); b = clamp(b, lo, hi);
    return g0.y * (g0.x * texture(uAtlas, a).x + g1.x * texture(uAtlas, vec2(b.x, a.y)).x) + g1.y * (g0.x * texture(uAtlas, vec2(a.x, b.y)).x + g1.x * texture(uAtlas, b).x);
}
void main() {
    float d = smoothD(vUv);
    if (d > uB.x) discard;
    d += (1.0 - vI.z) * 0.3;
    vec4 s = texture(uAtlas, vUv);
    gl_FragDepth = sat(d * vI.y / 512.0 + 0.5);
    o = vec4(d, uB.z > 0.5 ? s.w + min(s.y, 0.998) : 0.0, s.z, vI.x);
}
