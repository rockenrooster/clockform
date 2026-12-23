// Bakes one glyph into its atlas cell: every pen segment (or outline edge) as a quad, nearest wins by depth.
uniform float uPad;
uniform vec2 uCell;
//@vert
layout(location = 0) in vec4 aSeg;
layout(location = 1) in vec4 aR;
layout(location = 2) in vec4 aS;
layout(location = 3) in vec4 aE;
layout(location = 4) in vec4 aF;
out vec2 vP;
flat out vec4 vSeg; flat out vec4 vR; flat out vec4 vS; flat out vec4 vE; flat out vec4 vF;
void main() {
    vSeg = aSeg; vR = aR; vS = aS; vE = aE; vF = aF;
    vec2 d = aSeg.zw - aSeg.xy;
    float l = max(length(d), 1e-5), R = max(aR.x, aR.y) * 1.45 + uPad;
    vec2 t = d / l, n = vec2(-t.y, t.x), q = vec2(gl_VertexID & 1, gl_VertexID >> 1) * 2.0 - 1.0;
    vP = 0.5 * (aSeg.xy + aSeg.zw) + t * q.x * (0.5 * l + R) + n * q.y * R;
    gl_Position = vec4((vP + uPad) / uCell * 2.0 - 1.0, 0.0, 1.0);
}
//@frag
uniform float uOutline;
uniform sampler2D uMask;
in vec2 vP;
flat in vec4 vSeg; flat in vec4 vR; flat in vec4 vS; flat in vec4 vE; flat in vec4 vF;
layout(location = 0) out vec4 o;
void main() {
    vec2 pa = vP - vSeg.xy, ba = vSeg.zw - vSeg.xy;
    float h = sat(dot(pa, ba) / max(dot(ba, ba), 1e-10));
    vec2 off = pa - ba * h;
    float len = length(off), u = mix(vR.z, vR.w, h), d, v = 0.0, key;
    if (uOutline > 0.5) {
        key = len;
        d = texture(uMask, (vP + uPad) / uCell).r > 0.5 ? -len : len;
    } else {
        float r = max(mix(vR.x, vR.y, h), 1e-4);
        d = len - r;
        if (vF.y > 0.5) d = max(d, -dot(vP - vS.xy, vS.zw) - (vF.y > 1.5 ? vR.x : 0.0));
        if (vF.z > 0.5) d = max(d, dot(vP - vE.xy, vE.zw) - (vF.z > 1.5 ? vR.y : 0.0));
        v = clamp(sign(ba.x * pa.y - ba.y * pa.x) * len / r, -4.0, 4.0);
        key = d + 0.5;
    }
    if (d > uPad) discard;
    gl_FragDepth = sat(key);
    o = vec4(d, min(u, 0.998), v, vF.x);
}
