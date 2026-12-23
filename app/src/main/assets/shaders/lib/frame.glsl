// ClockForm: what every shader knows about this moment (engine/Frame.kt fills it once per frame).
// Positions are SCREEN pixels with the origin at the bottom left, whatever size the pass renders at.
layout(std140) uniform Frame {
    vec4 uOut;       // xy screen size in px, z px per dp, w scene scale (scene px per screen px)
    vec4 uT;         // x seconds (wraps after 2 h), y seconds since the last frame, z calm seconds (slower behind panels), w motion setting 0..1
    vec4 uClock;     // x hours 0..24, y minutes 0..60, z seconds 0..60, all smooth; w weekday 0..7 (Monday 0)
    vec4 uDay;       // x day fraction 0..1, y sun height -1 midnight .. 1 noon, z day of year 0..1, w random per date 0..1
    vec4 uMode;      // weights of clock, alarm, timer, stopwatch; sum 1
    vec4 uTimer;     // x fraction left 1..0, y seconds left, z active 0..1, w urgency 0..1 (last ten seconds, ringing)
    vec4 uWatch;     // x stopwatch seconds, y running 0..1, z flow seconds (run faster with the stopwatch and while ringing), w seconds since the last lap
    vec4 uAlarm;     // x hours to the next alarm (-1 none), y ringing 0..1, z seconds since ringing began, w dawn 0..1
    vec4 uTouch;     // xy px, z pressed 0..1, w seconds since touch down
    vec4 uPulse;     // latest impulse: xy px, z age in s, w strength
    vec4 uPulse2;    // x impulse kind, y energy 0..1, z veil 0..1 (a panel is open), w night 0..1 (bedside)
    vec4 uTilt;      // xy tilt -1..1 (parallax, light), zw which way is down on the screen (for things that roll)
    vec4 uHero;      // numerals: xy centre, zw half size, px
    vec4 uBeat;      // seconds since the second (x), the minute (y), the hour (z) changed; w 1 while any figure is changing
    vec4 uFieldBox;  // numeral field: xy origin px, zw 1 / size px
    vec4 uBase;      // the world's base colour (linear), w 1 for light worlds
    vec4 uAccent;    // accent colour (linear)
    vec4 uInk;       // text colour (linear)
    vec4 uSlot[16];  // per figure: xy centre px, z cap height px, w transition 0..1 (1 = settled)
    vec4 uSlotB[16]; // per figure: x glyph (-1 none; 0-9, 10 colon, 11 dash, 12 dot), y outgoing glyph, z alpha, w random
    vec4 uRipple[8]; // recent touches and impulses: xy px, z age s, w strength
    vec4 uAct[32];   // the world's own simulation (styles/Sims.kt)
};
uniform float uPx;   // screen px per px of the target being drawn
uniform vec2 uAt;    // screen px of the target's lower left corner (0 unless it shows only a part)

#ifdef FRAGMENT
/** This fragment in screen px. */
vec2 here() { return gl_FragCoord.xy * uPx + uAt; }
#endif
/** Screen px to a square space: the shorter side spans -1..1, centre 0. */
vec2 unit(vec2 P) { return (P - 0.5 * uOut.xy) / (0.5 * min(uOut.x, uOut.y)); }
/** The same scale, centred on the numerals. */
vec2 heroUnit(vec2 P) { return (P - uHero.xy) / (0.5 * min(uOut.x, uOut.y)); }
/** Unit-space length to px. */
float unitPx() { return 0.5 * min(uOut.x, uOut.y); }
