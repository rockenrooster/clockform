#version 300 es
// ClockForm engine: full-screen triangle without vertex buffers (draw 3 vertices with an empty VAO).
// Supplies vUv (0..1 across the render target) to theme and post-processing fragment shaders.
out vec2 vUv;

void main() {
    vec2 p = vec2(float((gl_VertexID << 1) & 2), float(gl_VertexID & 2));
    vUv = p;
    gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0);
}
