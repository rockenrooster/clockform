// The loading scene gives way to the world it stood for.
//@frag
uniform sampler2D uSrc;
uniform vec4 uA;
layout(location = 0) out vec4 o;
void main() {
    float a = 1.0 - smoothstep(0.0, 1.0, uA.x);
    o = vec4(texture(uSrc, here() / uOut.xy).rgb * a, a);
}
