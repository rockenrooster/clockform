// ClockForm: the numeral field of the final pass: world, then the painted numerals. They may have been painted smaller
// than they are shown; sharpening between the neighbours' extremes gives the outlines their edge back.
uniform sampler2D uInkTex;
uniform vec4 uFine;   // xy 1 / size of uInkTex, z 1 when it is smaller than the screen
uniform vec4 uInkBox; // where uInkTex lies: xy origin px, zw 1 / size px
layout(location = 0) out vec4 o;
void main() {
    vec2 P = here(), uv = (P - uInkBox.xy) * uInkBox.zw;
    mediump vec4 n = texture(uInkTex, uv);
    if (uFine.z > 0.5) {
        mediump vec4 a = texture(uInkTex, uv + vec2(uFine.x, 0.0)), b = texture(uInkTex, uv - vec2(uFine.x, 0.0)), c = texture(uInkTex, uv + vec2(0.0, uFine.y)), d = texture(uInkTex, uv - vec2(0.0, uFine.y));
        n = clamp(n + (n * 4.0 - a - b - c - d) * 0.42, min(n, min(min(a, b), min(c, d))), max(n, max(max(a, b), max(c, d))));
    }
    o = vec4(finish(behind(P) * (1.0 - clamp(n.a, 0.0, 1.0)) + n.rgb, P), 1.0);
}
