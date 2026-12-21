#version 300 es
// ClockForm engine: SDF glyph quads into the text layer (target pixels, bottom-left origin).
layout(location = 0) in vec2 aPos;   // target pixels
layout(location = 1) in vec4 aUv;    // xy glyph A atlas uv, zw glyph B atlas uv
layout(location = 2) in vec4 aA;     // x target px per atlas px, y channel (0 primary, 1 secondary), z phase, w id
layout(location = 3) in vec4 aB;     // x kind (0 plain, 1 morph, 2 dissolve, 3 glitch), y t, z alpha, w atlas spread (atlas px)
layout(location = 4) in vec4 aClip;  // clip rect in target px: xmin, ymin, xmax, ymax
layout(location = 5) in vec4 aC;     // kinds 0-3: x sweep position, y sweep strength; kind 4: x,y cell v range. zw quad-local 0..1

uniform vec2 uRes;

out vec4 vUv;
flat out vec4 vA;
flat out vec4 vB;
flat out vec4 vClip;
out vec4 vC;

void main() {
    vUv = aUv;
    vA = aA;
    vB = aB;
    vClip = aClip;
    vC = aC;
    gl_Position = vec4(aPos / uRes * 2.0 - 1.0, 0.0, 1.0);
}
