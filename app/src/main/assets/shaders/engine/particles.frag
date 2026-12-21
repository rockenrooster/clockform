#version 300 es
// ClockForm engine: soft HDR particle sprites, premultiplied. Additive particles write alpha 0, so one blend state
// (ONE, ONE_MINUS_SRC_ALPHA) serves both additive and alpha-blended styles.
precision highp float;

uniform float uAdditive;
uniform vec2  uRes;
uniform sampler2D uText;   // the text layer: particles fade over the numerals so they stay legible
uniform float uTextFade;

in vec2 vQ;
in vec4 vColor;
flat in int vShape;

out vec4 o;

void main() {
    float r2 = dot(vQ, vQ);
    float a;
    if (vShape == 2) {
        // Streak along +x (direction of travel): bright head, fading tail.
        float along = vQ.x * 0.5 + 0.5;
        a = exp(-vQ.y * vQ.y * 4.0) * (1.0 - smoothstep(0.55, 1.0, abs(vQ.x))) * mix(0.3, 1.0, along);
    } else {
        if (r2 >= 1.0) discard;
        if (vShape == 0) {
            a = exp(-r2 * 3.5) * (1.0 - r2);
        } else if (vShape == 1) {
            float r = sqrt(r2);
            a = smoothstep(1.0, 0.86, r) * (0.10 + 0.90 * smoothstep(0.55, 0.95, r));
            vec2 hl = vQ - vec2(-0.38, 0.38);
            a += 0.9 * exp(-dot(hl, hl) * 40.0);
        } else {
            float spikes = exp(-abs(vQ.x) * 24.0) * exp(-vQ.y * vQ.y * 2.5) + exp(-abs(vQ.y) * 24.0) * exp(-vQ.x * vQ.x * 2.5);
            a = exp(-r2 * 16.0) + 0.6 * spikes * (1.0 - r2);
        }
    }
    a *= vColor.a;
    float tr = texture(uText, gl_FragCoord.xy / uRes).r;
    a *= 1.0 - uTextFade * smoothstep(0.38, 0.56, tr);
    o = vec4(vColor.rgb * a, a * (1.0 - uAdditive));
}
