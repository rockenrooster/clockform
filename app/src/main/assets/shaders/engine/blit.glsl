//@frag
uniform sampler2D uSrc;
layout(location = 0) out vec4 o;
void main() { o = vec4(texture(uSrc, here() / uOut.xy).rgb, 1.0); }
