// Shown for the moment a world takes to load: its colours, already moving.
//@frag
layout(location = 0) out vec3 o;
void main() {
    vec2 P = here(), p = unit(P), h = heroUnit(P);
    float n = texture(uFbm, p * 0.18 + uT.z * 0.008).r, m = texture(uFbm, p * 0.32 - uT.z * 0.012 + n * 0.2).g;
    float r = length(h * vec2(0.8, 1.0));
    vec3 dark = uBase.rgb * (0.55 + 0.9 * m) + uAccent.rgb * 0.10 * exp(-r * r * 1.8) * (0.6 + 0.8 * n);
    vec3 day = uBase.rgb * (0.94 + 0.12 * m) + uAccent.rgb * 0.03 * exp(-r * r * 2.0);
    o = mix(dark, day, uBase.w);
}
