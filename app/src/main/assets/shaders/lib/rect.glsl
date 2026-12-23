#version 300 es
// Screen rectangles for the final pass: uA = x, y, w, h of the numeral field in px. uB.x 0: the field itself; 1: the
// four rectangles around it (instances 0 below, 1 above, 2 left, 3 right).
precision highp float;
uniform vec4 uA;
uniform vec4 uB;
uniform vec4 uC;   // xy screen size
void main() {
    vec2 q = vec2(gl_VertexID & 1, gl_VertexID >> 1), a = uA.xy, b = uA.xy + uA.zw;
    if (uB.x > 0.5) {
        if (gl_InstanceID == 0) { b = vec2(uC.x, a.y); a = vec2(0.0); }
        else if (gl_InstanceID == 1) { a = vec2(0.0, b.y); b = uC.xy; }
        else if (gl_InstanceID == 2) { b = vec2(a.x, b.y); a = vec2(0.0, a.y); }
        else { a = vec2(b.x, a.y); b = vec2(uC.x, b.y); }
    }
    gl_Position = vec4(mix(a, b, q) / uC.xy * 2.0 - 1.0, 0.0, 1.0);
}
