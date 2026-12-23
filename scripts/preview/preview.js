// The engine's pipeline (engine/Loader.kt, Renderer.kt, Glyphs.kt, Numerals.kt) in WebGL2, for looking at worlds on the
// PC: same shader files, same assembly, same passes. render(options) -> PNG data URL.
const text = async p => { const r = await fetch('/assets/' + p + '?' + Math.random()); if (!r.ok) throw Error(p); return r.text(); };
const canvas = document.getElementById('c');
const gl = canvas.getContext('webgl2', { antialias: false, alpha: false, preserveDrawingBuffer: true, powerPreference: 'high-performance' });
gl.getExtension('EXT_color_buffer_float'); gl.getExtension('EXT_float_blend'); gl.getExtension('OES_texture_float_linear');
const U = { uNoise: 0, uFbm: 1, uField: 2, uFieldOld: 3, uGlyphs: 4, uBack: 5, uScene: 6, uBloom: 7, uSrc: 8, uPrev: 9, uMask: 10, uChars: 10, uAtlas: 11, uPoints: 12, uInkTex: 29 }, BAKE0 = 13;
const FRAME = 90, SLOT_A = 18, SLOT_B = 34, RIPPLE = 50, ACT = 58, PAD = 0.24, CHARS = '0123456789:-.', COLS = 5, ROWS = 3;
const F = { rgba8: gl.RGBA8, rgba16f: gl.RGBA16F, rg16f: gl.RG16F, r16f: gl.R16F, hdr: gl.R11F_G11F_B10F, r8: gl.R8, rg8: gl.RG8, rgb10: gl.RGB10_A2 };
const libs = {}, cache = new Map();
const vao = gl.createVertexArray();

function sections(src) {
    const out = []; let cur = { kind: '', name: '', args: {}, line: 1, code: [] };
    src.replace(/\r/g, '').split('\n').forEach((l, n) => {
        if (l.startsWith('//@')) {
            out.push(cur); const t = l.slice(3).trim().split(/\s+/);
            cur = { kind: t[0], name: t[1] && !t[1].includes('=') ? t[1] : '', args: Object.fromEntries(t.slice(1).filter(x => x.includes('=')).map(x => [x.slice(0, x.indexOf('=')), x.slice(x.indexOf('=') + 1)])), line: n + 2, code: [] };
        } else cur.code.push(l);
    });
    out.push(cur);
    for (const s of out) s.src = '#line ' + s.line + '\n' + s.code.join('\n');
    return out.filter(s => s.kind || s.code.join('').trim());
}
function shader(type, src, label) {
    const s = gl.createShader(type); gl.shaderSource(s, src); gl.compileShader(s);
    if (!gl.getShaderParameter(s, gl.COMPILE_STATUS)) throw Error(label + '\n' + gl.getShaderInfoLog(s));
    return s;
}
function program(label, vs, fs, bakes = []) {
    const key = vs + '\0' + fs + '\0' + bakes; if (cache.has(key)) return cache.get(key);
    const p = gl.createProgram(); gl.attachShader(p, shader(gl.VERTEX_SHADER, vs, label + '.vert')); gl.attachShader(p, shader(gl.FRAGMENT_SHADER, fs, label + '.frag')); gl.linkProgram(p);
    if (!gl.getProgramParameter(p, gl.LINK_STATUS)) throw Error(label + ' link\n' + gl.getProgramInfoLog(p));
    const b = gl.getUniformBlockIndex(p, 'Frame'); if (b !== gl.INVALID_INDEX) gl.uniformBlockBinding(p, b, 0);
    gl.useProgram(p);
    const loc = {}; const n = gl.getProgramParameter(p, gl.ACTIVE_UNIFORMS);
    for (let i = 0; i < n; i++) {
        const u = gl.getActiveUniform(p, i), name = u.name.replace('[0]', ''); const l = gl.getUniformLocation(p, u.name); if (!l) continue; loc[name] = l;
        if (u.type === gl.SAMPLER_2D) gl.uniform1i(l, name.startsWith('b_') ? BAKE0 + bakes.indexOf(name.slice(2)) : U[name]);
    }
    const r = { p, loc, use() { gl.useProgram(p); }, f(k, ...v) { if (loc[k]) gl['uniform' + v.length + 'f'](loc[k], ...v); } };
    cache.set(key, r); return r;
}
const bind = (u, t) => { gl.activeTexture(gl.TEXTURE0 + u); gl.bindTexture(gl.TEXTURE_2D, t); };
function tex(w, h, fmt, mips, wrap) {
    const t = gl.createTexture(); gl.bindTexture(gl.TEXTURE_2D, t); gl.texStorage2D(gl.TEXTURE_2D, mips ? 1 + Math.floor(Math.log2(Math.max(w, h))) : 1, fmt, w, h);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, mips ? gl.LINEAR_MIPMAP_LINEAR : gl.LINEAR); gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
    const m = wrap ? gl.REPEAT : gl.CLAMP_TO_EDGE; gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, m); gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, m); return t;
}
function target(w, h, fmt, o = {}) {
    w = Math.max(1, Math.round(w)); h = Math.max(1, Math.round(h)); gl.activeTexture(gl.TEXTURE0 + 30);
    const t = { w, h, tex: tex(w, h, fmt, o.mips, o.wrap), fbo: gl.createFramebuffer(), mips: o.mips }; if (o.two) t.tex2 = tex(w, h, fmt, o.mips, o.wrap);
    gl.bindFramebuffer(gl.FRAMEBUFFER, t.fbo); gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.COLOR_ATTACHMENT0, gl.TEXTURE_2D, t.tex, 0);
    if (o.two) { gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.COLOR_ATTACHMENT1, gl.TEXTURE_2D, t.tex2, 0); gl.drawBuffers([gl.COLOR_ATTACHMENT0, gl.COLOR_ATTACHMENT1]); }
    if (o.depth) { t.rb = gl.createRenderbuffer(); gl.bindRenderbuffer(gl.RENDERBUFFER, t.rb); gl.renderbufferStorage(gl.RENDERBUFFER, gl.DEPTH_COMPONENT24, w, h); gl.framebufferRenderbuffer(gl.FRAMEBUFFER, gl.DEPTH_ATTACHMENT, gl.RENDERBUFFER, t.rb); }
    t.bind = () => { gl.bindFramebuffer(gl.FRAMEBUFFER, t.fbo); gl.viewport(0, 0, w, h); };
    t.clear = (...c) => { t.bind(); gl.clearColor(...c); gl.clear(gl.COLOR_BUFFER_BIT | (o.depth ? gl.DEPTH_BUFFER_BIT : 0)); };
    t.mip = () => { gl.activeTexture(gl.TEXTURE0 + 30); for (const x of [t.tex, t.tex2]) if (x) { gl.bindTexture(gl.TEXTURE_2D, x); gl.generateMipmap(gl.TEXTURE_2D); } };
    t.free = () => { gl.deleteFramebuffer(t.fbo); gl.deleteTexture(t.tex); if (t.tex2) gl.deleteTexture(t.tex2); if (t.rb) gl.deleteRenderbuffer(t.rb); };
    if (gl.checkFramebufferStatus(gl.FRAMEBUFFER) !== gl.FRAMEBUFFER_COMPLETE) throw Error('framebuffer ' + fmt);
    return t;
}
const chk = w => { const e = gl.getError(); if (e) throw Error('GL error 0x' + e.toString(16) + ' at ' + w); };
const tri = () => gl.drawArrays(gl.TRIANGLES, 0, 3);

// ---- glyphs (Glyphs.kt) ----
const mix = (a, b, t) => a + (b - a) * t, clamp = (x, a, b) => Math.min(b, Math.max(a, x)), sstep = (a, b, x) => { const t = clamp((x - a) / (b - a), 0, 1); return t * t * (3 - 2 * t); };
function skeletons(src) {
    const out = {}; let width = 600;
    for (const raw of src.split('\n')) {
        const line = raw.trim(); if (!line || line[0] === '#') continue; const t = line.split(/\s+/); if (t[0] === 'w') { width = +t[1]; continue; }
        let w = width, i = 1, cur = null; if (t[i] === 'w') { w = +t[i + 1]; i += 2; } const st = [], f = k => +t[i + k], close = () => { if (cur) st.push({ xy: cur, r: 0 }); cur = null; };
        while (i < t.length) switch (t[i++]) {
            case 'M': close(); cur = [f(0), f(1)]; i += 2; break;
            case 'L': cur.push(f(0), f(1)); i += 2; break;
            case 'C': { const x0 = cur.at(-2), y0 = cur.at(-1); for (let k = 1; k <= 36; k++) { const s = k / 36, m = 1 - s; cur.push(m ** 3 * x0 + 3 * m * m * s * f(0) + 3 * m * s * s * f(2) + s ** 3 * f(4), m ** 3 * y0 + 3 * m * m * s * f(1) + 3 * m * s * s * f(3) + s ** 3 * f(5)); } i += 6; break; }
            case 'O': close(); st.push({ xy: [f(0), f(1)], r: f(2) }); i += 3; break;
        }
        close(); out[line[0]] = { width: w, strokes: st };
    }
    return out;
}
function segments(sk, s) {
    const hw = s.pen / 2, nibbed = s.thin < s.pen, hh = (nibbed && Math.abs(s.nib) < 1 ? s.thin : s.pen) / 2, w = sk.width / 1000 * s.condense, sx = w > 0 ? (w - 2 * hw) / (sk.width / 1000) : 1, na = s.nib * Math.PI / 180;
    const mx = x => w > 0 ? hw + x / 1000 * sx : s.pen * 0.65 + x / 1000, my = y => hh + y / 1000 * (1 - 2 * hh), out = []; let total = 0, run = 0;
    for (const k of sk.strokes) for (let i = 2; i < k.xy.length; i += 2) total += Math.hypot(mx(k.xy[i]) - mx(k.xy[i - 2]), my(k.xy[i + 1]) - my(k.xy[i - 1])); total = total || 1;
    sk.strokes.forEach((k, part) => {
        if (k.r > 0) { const x = mx(k.xy[0]), y = my(k.xy[1]), r = k.r * hw; out.push(x, y, x + 1e-4, y, r, r, run / total, run / total, 0, 0, 1, 0, 0, 0, 1, 0, part, 0, 0, 0); return; }
        const n = k.xy.length / 2, px = [], py = [], at = [0]; for (let i = 0; i < n; i++) { px.push(mx(k.xy[2 * i])); py.push(my(k.xy[2 * i + 1])); if (i) at.push(at[i - 1] + Math.hypot(px[i] - px[i - 1], py[i] - py[i - 1])); }
        const len = Math.max(at[n - 1], 1e-5);
        const rad = i => { const a = Math.max(0, i - 1), b = Math.min(n - 1, i + 1), ang = Math.atan2(py[b] - py[a], px[b] - px[a]); let r = nibbed ? (s.thin + (s.pen - s.thin) * Math.abs(Math.sin(ang - na))) / 2 : hw; if (s.taper > 0) { const u = at[i] / len; r *= mix(1, (0.55 + 0.45 * clamp(u / 0.12, 0, 1)) * (0.32 + 0.68 * sstep(0, 1, (1 - u) / 0.26)), s.taper); } return r; };
        const un = (a, b, c, d) => { const l = Math.max(1e-6, Math.hypot(c - a, d - b)); return [(c - a) / l, (d - b) / l]; }, ds = un(px[0], py[0], px[1], py[1]), de = un(px[n - 2], py[n - 2], px[n - 1], py[n - 1]);
        const cl = Math.hypot(px[n - 1] - px[0], py[n - 1] - py[0]) < 1e-3; const sq = s.ends === 2 && !cl; for (let i = 0; i < n - 1; i++) out.push(px[i] - (sq && !i ? ds[0] * rad(0) : 0), py[i] - (sq && !i ? ds[1] * rad(0) : 0), px[i + 1] + (sq && i === n - 2 ? de[0] * rad(n - 1) : 0), py[i + 1] + (sq && i === n - 2 ? de[1] * rad(n - 1) : 0), rad(i), rad(i + 1), (run + at[i]) / total, (run + at[i + 1]) / total, px[0], py[0], ...ds, px[n - 1], py[n - 1], ...de, part, s.ends && !cl && (!i || at[i + 1] < 2.2 * hw) ? s.ends : 0, s.ends && !cl && (i === n - 2 || len - at[i] < 2.2 * hw) ? s.ends : 0, 0);
        run += len;
    });
    return new Float32Array(out);
}
function fontGlyph(c, s, capPx, cw, ch) {
    // No outlines in a browser: distances from a raster (exact Euclidean transform), good enough to look at.
    const W = Math.ceil(cw * capPx), H = Math.ceil(ch * capPx), cv = new OffscreenCanvas(W, H), x = cv.getContext('2d', { willReadFrequently: true });
    x.font = `${s.italic ? 'italic ' : ''}${s.weight} 1000px ${family(s.family)}`; const m7 = x.measureText('7'), k = capPx / (m7.actualBoundingBoxAscent + m7.actualBoundingBoxDescent), m = x.measureText(c);
    const wd = (m.actualBoundingBoxLeft + m.actualBoundingBoxRight) * k * s.condense / capPx; if (!cw) return wd;
    x.setTransform(k * s.condense, 0, 0, -k, PAD * capPx + m.actualBoundingBoxLeft * k * s.condense, PAD * capPx);
    let lift = 0; if (c === ':' || c === '-') lift = capPx / 2 / k - (m.actualBoundingBoxAscent - m.actualBoundingBoxDescent) / 2; x.scale(1, 1); x.fillText(c, 0, -lift);
    const d = x.getImageData(0, 0, W, H).data, INF = 1e9, edt = inside => { const f = new Float64Array(W * H); for (let i = 0; i < W * H; i++) f[i] = (d[i * 4 + 3] > 127) === inside ? 0 : INF; const v = new Int32Array(Math.max(W, H)), z = new Float64Array(Math.max(W, H) + 1); const pass = (n, get, set) => { let q0 = 0; v[0] = 0; z[0] = -INF; z[1] = INF; for (let q = 1; q < n; q++) { let t; do { t = ((get(q) + q * q) - (get(v[q0]) + v[q0] * v[q0])) / (2 * q - 2 * v[q0]); } while (t <= z[q0] && --q0 > -1); q0++; v[q0] = q; z[q0] = t; z[q0 + 1] = INF; } q0 = 0; const o = new Float64Array(n); for (let q = 0; q < n; q++) { while (z[q0 + 1] < q) q0++; o[q] = (q - v[q0]) ** 2 + get(v[q0]); } for (let q = 0; q < n; q++) set(q, o[q]); }; for (let i = 0; i < W; i++) pass(H, q => f[q * W + i], (q, v) => f[q * W + i] = v); for (let j = 0; j < H; j++) pass(W, q => f[j * W + q], (q, v) => f[j * W + q] = v); return f; };
    const a = edt(true), b = edt(false), out = new Float32Array(W * H * 4); for (let i = 0; i < W * H; i++) out[i * 4] = Math.min((a[i] > 0 ? Math.sqrt(a[i]) - 0.5 : 0.5 - Math.sqrt(b[i])) / capPx, 1);
    return { W, H, out };
}
const family = f => ({ 'sans-serif-condensed': '"Roboto Condensed","Arial Narrow",Bahnschrift', 'sans-serif': 'Roboto,Arial', 'sans-serif-light': '"Segoe UI Light",Roboto', 'sans-serif-medium': 'Roboto,"Segoe UI Semibold"', 'sans-serif-black': 'Roboto,"Arial Black"', serif: '"Noto Serif",Georgia', monospace: 'Consolas' }[f] || f);
async function atlas(s, capPx) {
    const widths = [], cells = []; let sets;
    if (s.set !== 'font') { sets = skeletons(await text(`glyphs/${s.set}.txt`)); for (const c of CHARS) { widths.push(sets[c].width > 0 ? sets[c].width / 1000 * s.condense : s.pen * 1.3); cells.push(segments(sets[c], s)); } }
    else for (const c of CHARS) widths.push(fontGlyph(c, s, 300, 0, 0));
    const cw = Math.max(...widths) + 2 * PAD, ch = 1 + 2 * PAD, W = Math.ceil(cw * capPx), H = Math.ceil(ch * capPx), t = target(W * COLS, H * ROWS, gl.RGBA16F, { depth: true }); t.clear(1, 0, 0, 0);
    if (sets) {
        const g = await engine('glyph'), va = gl.createVertexArray(), vb = gl.createBuffer(); gl.bindVertexArray(va); gl.bindBuffer(gl.ARRAY_BUFFER, vb);
        for (let a = 0; a < 5; a++) { gl.enableVertexAttribArray(a); gl.vertexAttribPointer(a, 4, gl.FLOAT, false, 80, a * 16); gl.vertexAttribDivisor(a, 1); }
        g.use(); g.f('uPad', PAD); g.f('uOutline', 0); g.f('uCell', cw, ch); gl.disable(gl.BLEND); gl.enable(gl.DEPTH_TEST); gl.depthFunc(gl.LESS); gl.enable(gl.SCISSOR_TEST);
        cells.forEach((c, i) => { gl.bufferData(gl.ARRAY_BUFFER, c, gl.STATIC_DRAW); gl.viewport(i % COLS * W, Math.floor(i / COLS) * H, W, H); gl.scissor(i % COLS * W, Math.floor(i / COLS) * H, W, H); gl.drawArraysInstanced(gl.TRIANGLE_STRIP, 0, 4, c.length / 20); });
        gl.disable(gl.SCISSOR_TEST); gl.disable(gl.DEPTH_TEST); gl.bindVertexArray(vao);
    } else [...CHARS].forEach((c, i) => { const r = fontGlyph(c, s, capPx, cw, ch); gl.activeTexture(gl.TEXTURE0 + 30); gl.bindTexture(gl.TEXTURE_2D, t.tex); gl.texSubImage2D(gl.TEXTURE_2D, 0, i % COLS * W, Math.floor(i / COLS) * H, r.W, r.H, gl.RGBA, gl.FLOAT, r.out); });
    return { tex: t.tex, grid: [COLS, ROWS, cw, ch], widths, sets };
}
async function points(sets, s) {
    const n = 1024, d = new Float32Array(n * CHARS.length * 4); let o = 0, seed = 1; const rnd = () => { seed = (seed * 16807) % 2147483647; return seed / 2147483647; };
    for (const c of CHARS) { const g = segments(sets[c], s), half = (sets[c].width > 0 ? sets[c].width / 1000 * s.condense : s.pen * 1.3) / 2, m = g.length / 20, ar = [0]; for (let i = 0; i < m; i++) { const p = i * 20; ar.push(ar[i] + (Math.hypot(g[p + 2] - g[p], g[p + 3] - g[p + 1]) + 1e-3) * (g[p + 4] + g[p + 5] + 1e-3)); }
        let k = 0; for (let i = 0; i < n; i++) { const at = (i + rnd()) / n * ar[m]; while (k < m - 1 && ar[k + 1] < at) k++; const p = k * 20, h = clamp((at - ar[k]) / Math.max(1e-6, ar[k + 1] - ar[k]), 0, 1), dx = g[p + 2] - g[p], dy = g[p + 3] - g[p + 1], l = Math.max(1e-6, Math.hypot(dx, dy)), r = mix(g[p + 4], g[p + 5], h), q = (rnd() * 2 - 1) * r; d[o++] = g[p] + dx * h - dy / l * q - half; d[o++] = g[p + 1] + dy * h + dx / l * q; d[o++] = rnd(); d[o++] = r - Math.abs(q); } }
    gl.activeTexture(gl.TEXTURE0 + 30); const t = tex(n, CHARS.length, gl.RGBA16F); gl.texSubImage2D(gl.TEXTURE_2D, 0, 0, 0, n, CHARS.length, gl.RGBA, gl.FLOAT, d); gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.NEAREST); gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.NEAREST); return t;
}

// ---- programs ----
let KT = null;
const kconst = n => JSON.parse('"' + KT.match(new RegExp('const val ' + n + ' = "((?:[^"\\\\]|\\\\.)*)"'))[1] + '"');
const ktail = front => JSON.parse('"' + KT.match(/val tail = if \(front\) "((?:[^"\\]|\\.)*)"\s*else "((?:[^"\\]|\\.)*)"/)[front ? 1 : 2] + '"');
const head = (k, q) => `#version 300 es\n#define ${k} 1\n#define QUALITY ${q}\nprecision highp float;\nprecision highp int;\nprecision highp sampler2D;\n${libs.frame}\n${libs.core}\n`;
const FULL = '#version 300 es\nvoid main() { vec2 p = vec2((gl_VertexID << 1) & 2, gl_VertexID & 2); gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0); }\n';
async function engine(name) { const p = sections(await text(`shaders/engine/${name}.glsl`)), top = p.find(s => s.kind === '')?.src || '', v = p.find(s => s.kind === 'vert'), f = p.find(s => s.kind === 'frag'); return program('engine/' + name, v ? head('VERTEX', 2) + top + '\n' + v.src : FULL, head('FRAGMENT', 2) + top + '\n' + f.src); }

const lin = c => c <= 0.04045 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4, rgb = c => [(c >> 16 & 255) / 255, (c >> 8 & 255) / 255, (c & 255) / 255];
let noiseTex, fbmTex;
const world = {};   // the loaded look, kept while nothing changed

window.render = async o => {
    const W = canvas.width = o.w || 1080, H = canvas.height = o.h || 2400, dp = (o.dp || 2.5) * Math.min(W, H) / 1080, q = o.quality ?? 2;
    KT = await (await fetch('/kt/engine/Loader.kt?' + Math.random())).text(); const styles = await (await fetch('/kt/styles/Styles.kt?' + Math.random())).text();
    for (const l of ['frame', 'core', 'ink', 'final', 'rect', 'hero']) libs[l] = await text(`shaders/lib/${l}.glsl`);
    const id = o.style.toUpperCase(), sk = styles.slice(styles.indexOf(`Style(${id},`)); const light = /^Style\([^)]*?", (true|false), Skin/.exec(sk)[1] === 'true';
    const col = k => parseInt(sk.match(new RegExp(k + ' = 0x([0-9A-F]{8})'))[1].slice(2), 16), halo = sk.match(/\), 0x([0-9A-F]{8})/)[1], lf = sk.match(/LabelFont\("([^"]+)", (\d+), ([\d.]+)f/);
    gl.bindVertexArray(vao); gl.disable(gl.BLEND); gl.disable(gl.DEPTH_TEST);
    const ubo = world.ubo ||= gl.createBuffer(); gl.bindBuffer(gl.UNIFORM_BUFFER, ubo); gl.bufferData(gl.UNIFORM_BUFFER, FRAME * 16, gl.DYNAMIC_DRAW); gl.bindBufferBase(gl.UNIFORM_BUFFER, 0, ubo);
    if (!noiseTex) {
        const r = new Uint8Array(256 * 256 * 4); let s = 24301; for (let i = 0; i < r.length; i++) { s = (s * 48271) % 2147483647; r[i] = s >> 8; } gl.activeTexture(gl.TEXTURE0); noiseTex = tex(256, 256, gl.RGBA8, false, true); gl.texSubImage2D(gl.TEXTURE_2D, 0, 0, 0, 256, 256, gl.RGBA, gl.UNSIGNED_BYTE, r);
        bind(0, noiseTex); const t = target(512, 512, gl.RGBA8, { mips: true, wrap: true }); t.bind(); (await engine('fbm')).use(); tri(); t.mip(); fbmTex = t.tex;
    }
    // ---- the frame block (Frame.kt) ----
    const d = new Float32Array(FRAME * 4), put = (i, ...v) => d.set(v, i * 4), mode = ['clock', 'alarm', 'timer', 'stopwatch'].indexOf(o.mode || 'clock');
    const [hh, mm, ss] = (o.at || '10:08:42').split(':').map(Number), time = o.time ?? 37, hours = hh + mm / 60 + (ss || 0) / 3600, day = o.day ?? 0.37;
    put(0, W, H, dp, o.scale || 1); put(1, time, 1 / 60, time, 1); put(2, hours, mm + ss / 60, ss + 0.3, 1.4); put(3, hours / 24, Math.sin((hours - 6) / 12 * Math.PI), 0.95, day); put(4, ...[0, 1, 2, 3].map(i => i === mode ? 1 : 0));
    const left = o.timer ?? 0.62; put(5, left, 300 * left, o.idle ? 0 : 1, o.urgent || 0); put(6, o.watch ?? 83.47, 1, time * 1.7, 9); put(7, 7.3, o.ring || 0, o.ring ? 9 : 0, o.dawn || 0);
    put(8, W * 0.3, H * 0.3, o.touch ? 1 : 0, o.touch ? 0.5 : 1e4); put(9, W * 0.5, H * 0.6, o.pulse ?? 1e4, o.pulse != null ? 1 : 0); put(10, 0, o.energy || 0, o.veil || 0, o.night || 0); put(11, o.tx || 0, o.ty || 0, o.tx || 0, -1); put(13, 0.3, o.minute ?? 42, 500, (o.change ?? 1) < 1 ? 1 : 0);
    const b = rgb(col('base')).map(lin), ac = rgb(col('accent')).map(lin), ik = rgb(col('ink')).map(lin); put(15, ...b, light ? 1 : 0); put(16, ...ac, 1); put(17, ...ik, 1);
    for (let i = 0; i < 8; i++) put(RIPPLE + i, 0, 0, 1e4, 0); if (o.ripple != null) { put(RIPPLE, W * 0.3, H * 0.25, o.ripple, 1); put(RIPPLE + 1, W * 0.72, H * 0.6, o.ripple + 0.7, 0.8); }

    const src = await text(`shaders/styles/${o.style.toLowerCase()}.glsl`), parts = sections(src), ha = parts.find(s => s.kind === 'hero')?.args || {}, pa = parts.find(s => s.kind === 'post')?.args || {}, hf = (k, v) => ha[k] != null ? +ha[k] : v, pf = (k, v) => pa[k] != null ? +pa[k] : v;
    const spec = { set: ha.set || 'geo', pen: hf('pen', 0.1), thin: hf('thin', hf('pen', 0.1)), nib: hf('nib', 0), condense: hf('condense', 1), taper: hf('taper', 0), ends: { flat: 1, square: 2 }[ha.ends] || 0, family: ha.family || 'sans-serif', weight: ha.weight || 700, italic: ha.italic === '1' }, stack = ha.layout === 'stack' && H > W;
    const short = Math.min(W, H), stroke = ha.stroke === '1', capA = Math.round(clamp((ha.layout === 'stack' ? 0.36 : 0.27) * short * (stroke ? 0.8 : 1), 120, 460));
    const akey = JSON.stringify([spec, capA]); if (world.akey !== akey) { world.atlas = await atlas(spec, capA); world.akey = akey; world.points = spec.set !== 'font' ? await points(world.atlas.sets, spec) : null; }
    const at = world.atlas;

    // ---- numerals (Numerals.kt) ----
    const want = Array(16).fill(-1), box = o.box || (H > W ? [0.06 * W, 0.13 * H, 0.94 * W, (mode === 0 ? 0.70 : 0.56) * H] : [0.05 * W, 0.1 * H, 0.62 * W, 0.85 * H]), track = hf('track', 0.09), small = hf('small', 0.3), lead = hf('leading', 0.13); let hasSmall = false, tag = false;
    const fig = s => { s = Math.floor(s); const h = Math.floor(s / 3600), m = Math.floor(s / 60) % 60; s %= 60; if (h) { want[0] = h >= 10 ? h / 10 | 0 : -1; want[1] = h % 10; want[2] = m / 10 | 0; want[3] = m % 10; want[4] = s / 10 | 0; want[5] = s % 10; } else { want[0] = m / 10 | 0; want[1] = m % 10; want[2] = s / 10 | 0; want[3] = s % 10; } };
    if (mode < 2) { let hx = mode ? 7 : hh, mx = mode ? 30 : mm; if (o.none) for (let i = 0; i < 4; i++) want[i] = 11; else { const h12 = o.h24 ? hx : (hx % 12 || 12); want[0] = h12 >= 10 || stack || o.h24 ? h12 / 10 | 0 : -1; want[1] = h12 % 10; want[2] = mx / 10 | 0; want[3] = mx % 10; tag = !o.h24; } if (!mode && !o.noseconds) { hasSmall = true; want[8] = ss / 10 | 0; want[9] = ss % 10; } }
    else if (mode === 2) fig(Math.ceil(o.secs ?? 300 * left)); else { const e = o.watch ?? 83.47; fig(e); hasSmall = true; want[8] = Math.floor(e * 10) % 10; want[9] = Math.floor(e * 100 + 1e-6) % 10; want[10] = 12; }
    const wd = at.widths, digit = Math.max(...wd.slice(0, 10)), prop = mode < 2 && ha.tabular !== '1', adv = s => want[s] < 0 ? 0 : prop || want[s] > 9 ? wd[want[s]] : digit, groups = want[5] >= 0 ? 3 : 2, bw = box[2] - box[0], bh = box[3] - box[1], sh = Math.min(bw / 0.88, bh * 2), room = 46 * dp * hf('label', 1);
    const point = want[10] >= 0 ? wd[12] * small + 0.05 : 0, column = Math.max(hasSmall ? digit * small * 2 + track * small + point : 0, tag ? 0.16 + 0.18 * small / 0.3 : 0), gap = column > 0 ? 0.12 : 0, gw = g => { const a = adv(2 * g), c = adv(2 * g + 1); return a + c + (a > 0 && c > 0 ? track : 0); };
    const S = []; let cap, top, right, cx, base, bW, bH; const set = (i, x, y, c) => S[i] = [x, y, c];
    if (stack) { let g = 0; for (let i = 0; i < groups; i++) g = Math.max(g, gw(i)); bH = groups + (groups - 1) * lead; cap = Math.min(Math.min((bh - room) / bH, bw / g, bw / (g + gap + column)) * hf('fill', 1), hf('cap', 0.62) * sh); bW = g; const free = bw - (g + 2 * (gap + column)) * cap, shift = free >= 0 ? 0 : Math.min(-free / 2, (gap + column) / 2 * cap); cx = (box[0] + box[2]) / 2 - shift; top = box[1] + (bh - bH * cap - room) * hf('rise', 0.5) + (ha.above === '1' ? room : 0); for (let i = 0; i < groups; i++) { const y = top + (i * (1 + lead) + 0.5) * cap; let px = cx - gw(i) / 2 * cap; for (const k of [2 * i, 2 * i + 1]) { const a = adv(k); if (a <= 0) continue; set(k, px + a / 2 * cap, y, cap); px += (a + track) * cap; } } right = cx + g / 2 * cap + gap * cap; base = top + bH * cap; }
    else { const cw = wd[10] + 2 * hf('colon', 0.13); let tot = (groups - 1) * cw; for (let i = 0; i < groups; i++) tot += gw(i); cap = Math.min(Math.min(bw / (tot + gap + column), bh - room) * hf('fill', 1), hf('cap', 0.62) * sh); bW = tot; bH = 1; let px = (box[0] + box[2]) / 2 - (tot + gap + column) / 2 * cap; const l = px; top = box[1] + (bh - cap - room) * hf('rise', 0.5) + (ha.above === '1' ? room : 0); const y = top + cap / 2; for (let g = 0; g < groups; g++) { if (g) { want[5 + g] = 10; set(5 + g, px + cw / 2 * cap, y, cap); px += cw * cap; } for (const k of [2 * g, 2 * g + 1]) { const a = adv(k); if (a <= 0) continue; set(k, px + a / 2 * cap, y, cap); px += a * cap; if (k % 2 === 0) px += track * cap; } } right = px + gap * cap; base = top + cap; cx = (l + px + (gap + column) * cap) / 2; }
    { let px = right; const c = cap * small; if (want[10] >= 0) { set(10, px + wd[12] * c / 2, base - c / 2, c); px += point * cap; } for (const i of [8, 9]) if (want[i] >= 0) { set(i, px + digit * small / 2 * cap, base - c / 2, c); px += (digit * small + track * small) * cap; } }
    let l = 1e9, r = -1e9, t = 1e9, bt = -1e9; const T = o.change ?? 1;
    for (let i = 0; i < 16; i++) { const on = S[i] && want[i] >= 0; const ch = on && T < 1 && (o.all || i === 3 || i === 2 || i === 9); put(SLOT_A + i, on ? S[i][0] : 0, on ? H - S[i][1] : 0, on ? S[i][2] : 0, ch ? T : 1); put(SLOT_B + i, on ? want[i] : -1, ch && want[i] < 10 ? (want[i] + 9 - (i === 2 ? 1 : 0)) % 10 : -1, 1, (i * 0.37 + 0.21) % 1); if (!on) continue; const c = S[i][2], m = Math.max(PAD, hf('margin', 0)) * c; l = Math.min(l, S[i][0] - 0.45 * c - m); r = Math.max(r, S[i][0] + 0.45 * c + m); t = Math.min(t, S[i][1] - 0.5 * c - m); bt = Math.max(bt, S[i][1] + 0.5 * c + m); }
    const fw = Math.min(W, Math.ceil(Math.min(W, r - l) / 64) * 64), fh2 = Math.min(H, Math.ceil(Math.min(H, bt - t) / 64) * 64), bx = clamp(Math.floor((Math.max(0, l) + Math.min(W, r)) / 2 - fw / 2), 0, W - fw), by = clamp(Math.floor(H - (Math.max(0, t) + Math.min(H, bt)) / 2 - fh2 / 2), 0, H - fh2);
    put(14, bx, by, 1 / fw, 1 / fh2); const heroY = top + bH * cap / 2; put(12, cx, H - heroY, bW / 2 * cap + (gap + column) / 2 * cap, bH / 2 * cap);
    if (window.sims[id]) window.sims[id](put, { bx, by, fw, fh2, W, H, dp, mode, time, ACT, o, want, cx, cy: H - heroY, hw: d[12 * 4 + 2], hh: d[12 * 4 + 3] });
    gl.bindBuffer(gl.UNIFORM_BUFFER, ubo); gl.bufferData(gl.UNIFORM_BUFFER, d, gl.DYNAMIC_DRAW); gl.bindBufferBase(gl.UNIFORM_BUFFER, 0, ubo);

    // ---- bakes and programs (Loader.kt) ----
    bind(0, noiseTex); bind(1, fbmTex); bind(U.uAtlas, at.tex); if (world.points) bind(U.uPoints, world.points);
    const common = parts.filter(s => s.kind === 'common').map(s => s.src).join('\n'), bakes = parts.filter(s => s.kind === 'bake'), names = []; for (const k of bakes) { names.push(k.name); if (+(k.args.out || 1) > 1) names.push(k.name + '2'); }
    const samplers = n => names.slice(0, n).map(x => `uniform highp sampler2D b_${x};\n`).join(''), fh = head('FRAGMENT', q), vh = head('VERTEX', q);
    const bkey = JSON.stringify([o.style, W, H, q, day, bakes.map(k => k.src), common, libs.core, bakes.map(k => k.args)]), t0 = performance.now(); let made = 0;
    if (world.bkey !== bkey) {
        for (const x of world.bakes || []) gl.deleteTexture(x); world.bakes = [];
        for (const k of bakes) {
            const two = +(k.args.out || 1) > 1, p = program('bake ' + k.name, FULL, fh + samplers(made) + 'uniform vec4 uBake;\nvec2 bakeUv() { return gl_FragCoord.xy * uBake.zw; }\nlayout(location = 0) out vec4 o;\n' + (two ? 'layout(location = 1) out vec4 o2;\n' : '') + common + '\n' + k.src, names);
            const z = k.args.size || 'screen', sc = +(k.args.scale || 1), w = z === 'screen' ? Math.round(W * sc) : +z.split('x')[0], h = z === 'screen' ? Math.round(H * sc) : +(z.split('x')[1] || z.split('x')[0]), g = target(w, h, F[k.args.format || 'rgba8'], { mips: k.args.mips === '1', wrap: k.args.wrap === 'repeat', two });
            world.bakes.forEach((x, i) => bind(BAKE0 + i, x)); p.use(); p.f('uPx', W / w); p.f('uBake', w, h, 1 / w, 1 / h); g.bind(); tri(); chk('bake ' + k.name); g.mip(); chk('mips ' + k.name); world.bakes.push(g.tex); if (two) world.bakes.push(g.tex2); made = world.bakes.length; gl.deleteFramebuffer(g.fbo);
        }
        world.bkey = bkey;
    }
    world.bakes.forEach((x, i) => bind(BAKE0 + i, x)); gl.finish(); const bakeMs = performance.now() - t0;
    chk('bakes');
    const once = parts.filter(s => s.kind === 'frame').flatMap(s => s.src.split('\n')).map(l => l.split('//')[0].trim().match(/^(float|vec2|vec3|vec4) (\w+) = (.+);$/)).filter(Boolean), flat = w => once.map(m => `flat ${w} ${m[1]} ${m[2]};\n`).join(''), SCR = once.length ? vh + flat('out') + common + `\nvoid main() { ${once.map(m => `${m[2]} = ${m[3]};`).join(' ')} vec2 p = vec2((gl_VertexID << 1) & 2, gl_VertexID & 2); gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0); }\n` : FULL;
    const all = samplers(names.length), pass = fh + all + 'uniform sampler2D uGlyphs;\nuniform sampler2D uBack;\nuniform sampler2D uPrev;\nuniform sampler2D uChars;\n' + flat('in') + common + '\n', backS = parts.find(s => s.kind === 'back'), mainS = parts.find(s => s.kind === 'main');
    if (ha.chars === '1') { const cv = new OffscreenCanvas(576, 576), x = cv.getContext('2d'); x.fillStyle = '#fff'; x.font = `${lf[2]} 62px ${family(lf[1])}`; x.textAlign = 'center'; x.textBaseline = 'alphabetic'; for (let i = 0; i < 64; i++) x.fillText(String.fromCharCode(32 + i), (i % 8 + 0.5) * 72, (Math.floor(i / 8) + 0.5) * 72 + 22); const im = x.getImageData(0, 0, 576, 576).data, a = new Uint8Array(576 * 576); for (let i = 0; i < a.length; i++) a[i] = im[i * 4 + 3]; gl.activeTexture(gl.TEXTURE0 + 30); const ct = tex(576, 576, gl.R8, true); gl.pixelStorei(gl.UNPACK_ALIGNMENT, 1); gl.texSubImage2D(gl.TEXTURE_2D, 0, 0, 0, 576, 576, gl.RED, gl.UNSIGNED_BYTE, a); gl.generateMipmap(gl.TEXTURE_2D); bind(U.uChars, ct); }
    const DITHER = ' * (1.0 + (ign(gl_FragCoord.xy) - 0.5) * vec3(0.016, 0.016, 0.032))', back = backS && program('back', SCR, pass + backS.src + `\nlayout(location = 0) out vec4 o;\nvoid main() { vec4 c = back(here()); c.rgb = max(c.rgb, 0.0)${DITHER}; o = c; }\n`, names), main = program('main', SCR, pass + mainS.src + `\nuniform sampler2D uBloom;\nuniform vec4 uPostA;\nuniform vec4 uPostB;\nlayout(location = 0) out vec4 o;\nvoid main() { vec3 c = max(world(here()), 0.0) + texture(uBloom, here() / uOut.xy).rgb * (uPostA.y * uPostB.w); o = vec4(c${DITHER}, 1.0); }\n`, names);
    const np = parts.find(s => s.kind === 'numerals'), num = `#define REACH ${np?.args.reach || '0.234'}\n` + (np?.src || await text('shaders/engine/plain.glsl')), nb = all + 'uniform sampler2D uGlyphs;\nuniform sampler2D uBack;\n' + libs.ink + '\n' + libs.final + '\n' + flat('in') + common + '\n' + num + kconst('HERO_MAIN'), numP = program('numerals', SCR, fh + nb, names), heroP = program('hero', libs.rect, head('FRAGMENT', 2) + libs.final + '\n' + libs.hero);
    const comp = program('composite', libs.rect, head('FRAGMENT', 2) + libs.final + '\nlayout(location = 0) out vec4 o;\nvoid main() { vec2 P = here(); o = vec4(finish(behind(P), P), 1.0); }\n');
    const sprites = []; parts.forEach((s, i) => { if (s.kind !== 'sprites') return; const front = s.args.layer === 'front', decl = all + 'uniform sampler2D uGlyphs;\nuniform sampler2D uBack;\nuniform sampler2D uScene;\nuniform highp sampler2D uPoints;\nuniform float uCount;\n'; sprites.push({ p: program(s.name, vh + decl + kconst('PLACE') + common + '\n' + s.src + '\n' + parts[i + 1].src, fh + decl + (front ? kconst('FRONT_TONE') : '') + common + '\n' + s.src + '\n' + parts[i + 2].src + ktail(front), names), front, back: s.args.layer === 'back', count: s.args.count === '0' ? -1 : s.args.fixed === '1' ? +s.args.count : Math.max(1, Math.round(+s.args.count * [0.4, 0.65, 1, 1.5][q])), blend: s.args.blend || 'over', verts: +(s.args.verts || 4), depth: s.args.depth === '1', modes: s.args.modes || '' }); });
    const compileMs = performance.now() - t0 - bakeMs;

    // ---- passes (Renderer.kt) ----
    const A = p => { if (p.loc.uGrid) { p.f('uGrid', ...at.grid); gl.uniform1fv(p.loc.uWidths, at.widths); } }, hold = [], tg = (...a) => { const t = target(...a); hold.push(t); return t; };
    const tgm = t => { const m = tg(t.w, t.h, gl.R11F_G11F_B10F, { mips: true }); gl.bindFramebuffer(gl.READ_FRAMEBUFFER, t.fbo); gl.bindFramebuffer(gl.DRAW_FRAMEBUFFER, m.fbo); gl.blitFramebuffer(0, 0, t.w, t.h, 0, 0, t.w, t.h, gl.COLOR_BUFFER_BIT, gl.NEAREST); m.mip(); return m; };
    const field = await engine('field'), f1 = tg(fw, fh2, gl.RGBA16F, { depth: true }), f2 = tg(fw, fh2, gl.RGBA16F, { depth: true });
    field.use(); A(field); field.f('uB', PAD, hf('roll', 0), stroke ? 1 : 0, 0); field.f('uPx', 1); gl.enable(gl.DEPTH_TEST); gl.depthFunc(gl.LESS); f1.clear(1, 0, 0, 0); field.f('uA', 0, 0, 0, 0); gl.drawArraysInstanced(gl.TRIANGLE_STRIP, 0, 4, 16); f2.clear(1, 0, 0, 0.999); field.f('uA', 1, 0, 0, 0); if (T < 1) gl.drawArraysInstanced(gl.TRIANGLE_STRIP, 0, 4, 16); gl.disable(gl.DEPTH_TEST);
    chk('field'); bind(U.uField, f1.tex); bind(U.uFieldOld, f2.tex);
    const rect = (p, around) => { p.f('uA', bx, by, fw, fh2); p.f('uB', around ? 1 : 0, 0, 0, 0); p.f('uC', W, H, 0, 0); }; let norm = 1; const post = (p, soft) => { p.f('uPostA', pf('exposure', 1), pf('bloom', 0.6), pf('saturation', 1), pf('contrast', 0)); p.f('uPostB', pf('vignette', 0.3), pf('grain', 0.02), soft, norm); };
    const lt = tg(W / 4, H / 4, gl.RGBA16F, { mips: true }); lt.clear(0, 0, 0, 0); const kl = W / lt.w; gl.viewport(Math.floor(bx / kl), Math.floor(by / kl), Math.floor(fw / kl) + 1, Math.floor(fh2 / kl) + 1); numP.use(); numP.f('uPx', kl); numP.f('uAt', 0, 0); numP.f('uGlow', 1); A(numP); post(numP, 0); tri(); lt.mip(); bind(U.uGlyphs, lt.tex);
    const spr = (s, px) => { if (s.modes && !s.modes.includes('cats'[mode])) return; const cnt = s.count < 0 ? world.cells : s.count; s.p.use(); s.p.f('uPx', px); s.p.f('uCount', cnt); s.p.f('uPostA', pf('exposure', 1), 0, 0, 0); if (s.blend === 'none') gl.disable(gl.BLEND); else { gl.enable(gl.BLEND); gl.blendFunc(...(s.blend === 'add' ? [gl.ONE, gl.ONE] : s.blend === 'multiply' ? [gl.DST_COLOR, gl.ZERO] : [gl.ONE, gl.ONE_MINUS_SRC_ALPHA])); } if (s.depth) { gl.enable(gl.DEPTH_TEST); gl.depthFunc(gl.LEQUAL); } if (s.verts === 4) gl.drawArraysInstanced(gl.TRIANGLE_STRIP, 0, 4, cnt); else gl.drawArraysInstanced(gl.TRIANGLES, 0, s.verts, cnt); gl.disable(gl.DEPTH_TEST); gl.disable(gl.BLEND); };
    chk('glow'); if (back) { const s = +(backS.args.scale || 0.25), fmt = backS.args.alpha === '1' ? gl.RGBA16F : gl.R11F_G11F_B10F; const cl = +(backS.args.cells || 0), cp = cl ? Math.min(W, H) / cl : 0, bw2 = cl ? Math.floor(W / cp) + 3 : W * s, bh2 = cl ? Math.floor(H / cp) + 3 : H * s; world.cells = Math.round(bw2) * Math.round(bh2); let a = tg(bw2, bh2, fmt), c = tg(bw2, bh2, fmt); for (let i = 0; i < (backS.args.history === '1' ? (o.frames || 30) : 1); i++) { bind(U.uPrev, c.tex); a.bind(); back.use(); back.f('uPx', W / a.w); tri(); for (const z of sprites) if (z.back) spr(z, W / a.w);[a, c] = [c, a]; } if (backS.args.mips === '1') { c = tgm(c); } bind(U.uBack, c.tex); }
    const sc = o.scale || 1, scene = tg(W * sc, H * sc, gl.R11F_G11F_B10F), ms = +(mainS.args.msaa || 0); let mf;
    const n = 6, black = tg(1, 1, gl.RGBA8); black.clear(0, 0, 0, 1); let bloomTex = black.tex; { let sm = 1, wq = 1; const wv = mix(0.45, 1.05, pf('radius', 0.6)); for (let i = 1; i < n; i++) { wq *= wv; sm += wq; } norm = 1 / sm; }
    for (let round = 0; round < 2; round++) { bind(U.uBloom, bloomTex);
    if (ms) { mf = gl.createFramebuffer(); gl.bindFramebuffer(gl.FRAMEBUFFER, mf); for (const [a, f] of [[gl.COLOR_ATTACHMENT0, gl.R11F_G11F_B10F], [gl.DEPTH_ATTACHMENT, gl.DEPTH_COMPONENT24]]) { const rb = gl.createRenderbuffer(); gl.bindRenderbuffer(gl.RENDERBUFFER, rb); gl.renderbufferStorageMultisample(gl.RENDERBUFFER, ms, f, scene.w, scene.h); gl.framebufferRenderbuffer(gl.FRAMEBUFFER, a, gl.RENDERBUFFER, rb); } gl.viewport(0, 0, scene.w, scene.h); gl.clear(gl.DEPTH_BUFFER_BIT); } else scene.bind();
    main.use(); main.f('uPx', W / scene.w); main.f('uPostA', 1, round ? pf('bloom', 0.6) : 0, 0, 0); main.f('uPostB', 0, 0, 0, norm); tri();
    for (const s of sprites) if (!s.front && !s.back) spr(s, W / scene.w);
    if (ms) { gl.bindFramebuffer(gl.READ_FRAMEBUFFER, mf); gl.bindFramebuffer(gl.DRAW_FRAMEBUFFER, scene.fbo); gl.blitFramebuffer(0, 0, scene.w, scene.h, 0, 0, scene.w, scene.h, gl.COLOR_BUFFER_BIT, gl.NEAREST); gl.deleteFramebuffer(mf); }
    chk('scene'); const ch = []; let tw = W / 4, th = H / 4; for (let i = 0; i < n; i++) { ch.push(tg(Math.floor(tw), Math.floor(th), gl.R11F_G11F_B10F)); tw = Math.floor(tw) / 2; th = Math.floor(th) / 2; }
    const pre = await engine('bloom_pre'), down = await engine('bloom_down'), up = await engine('bloom_up'); bind(U.uScene, scene.tex); pre.use(); ch[0].bind(); pre.f('uPx', W / ch[0].w); pre.f('uB', round ? pf('bloom', 0.6) * norm : 0, 0, 0, 0); pre.f('uA', pf('threshold', 1), pf('knee', 0.5), 1 / scene.w, 1 / scene.h); tri();
    down.use(); for (let i = 1; i < n; i++) { ch[i].bind(); down.f('uA', 1 / ch[i - 1].w, 1 / ch[i - 1].h, 1 / ch[i].w, 1 / ch[i].h); bind(U.uSrc, ch[i - 1].tex); tri(); }
    const wg = mix(0.45, 1.05, pf('radius', 0.6)); up.use(); gl.enable(gl.BLEND); gl.blendFunc(gl.ONE, gl.ONE); up.f('uB', wg, 0, 0, 0); for (let i = n - 2; i >= 0; i--) { ch[i].bind(); up.f('uA', 1 / ch[i + 1].w, 1 / ch[i + 1].h, 1 / ch[i].w, 1 / ch[i].h); bind(U.uSrc, ch[i + 1].tex); tri(); } gl.disable(gl.BLEND);
    bloomTex = ch[0].tex; }
    bind(U.uBloom, bloomTex); bind(U.uScene, scene.tex);
    const fine = Math.max(0.5, sc), inkT = tg(fw * fine, fh2 * fine, gl.RGBA16F); inkT.bind(); numP.use(); numP.f('uPx', fw / inkT.w); numP.f('uAt', bx, by); numP.f('uGlow', 0); post(numP, sstep(0, 1, o.veil || 0) * 0.55); tri(); bind(29, inkT.tex); chk('numerals');
    gl.bindFramebuffer(gl.FRAMEBUFFER, null); gl.viewport(0, 0, W, H); const soft = sstep(0, 1, o.veil || 0) * 0.55;
    comp.use(); comp.f('uPx', 1); rect(comp, true); post(comp, soft); gl.drawArraysInstanced(gl.TRIANGLE_STRIP, 0, 4, 4); heroP.use(); heroP.f('uPx', 1); rect(heroP, false); post(heroP, soft); heroP.f('uFine', 1 / inkT.w, 1 / inkT.h, inkT.w >= fw ? 0 : 1, 0); heroP.f('uInkBox', bx, by, 1 / fw, 1 / fh2); gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4);
    chk('final');
    // ---- labels ----
    if (ha.labels !== '0' && !o.nolabels) {
        const lab = await engine('label'), lines = [], ls = clamp(cap * 0.075, 13.5 * dp * hf('label', 1), 17 * dp * hf('label', 1)), main2 = ['TUESDAY, DECEMBER 22', o.none ? 'NO ALARM SET' : 'IN 7H 20M', 'ENDS 10:14 AM', ''][mode], caps = !/LabelFont\([^)]*caps = false/.test(sk);
        if (main2) lines.push([main2, ls, cx, ha.above === '1' ? top - clamp(0.13 * cap, 14 * dp, 30 * dp) - 24 * dp * hf('label', 1) : base + clamp(0.13 * cap, 14 * dp, 30 * dp) + hf('gap', 0) * cap, true]); if (tag) lines.push([(mode ? 7 : hh) >= 12 ? 'PM' : 'AM', clamp(0.2 * cap * Math.min(1.25, small / 0.3) * hf('tag', 1), 11 * dp, 34 * dp), right, top, false]);
        lab.use(); lab.f('uPx', 1); gl.enable(gl.BLEND); gl.blendFunc(gl.ONE, gl.ONE_MINUS_SRC_ALPHA);
        for (const [s, z, x, y, mid] of lines) { const cv = new OffscreenCanvas(8, 8), c = cv.getContext('2d'), font = `${lf[2]} ${z}px ${family(lf[1])}`, pad = Math.ceil(z * 0.9); c.font = font; c.letterSpacing = z * lf[3] + 'px'; const w = Math.ceil(c.measureText(s).width + 2 * pad), h = Math.ceil(z * 1.2 + 1.2 * pad); cv.width = w; cv.height = h; c.font = font; c.letterSpacing = z * lf[3] + 'px'; c.fillStyle = '#fff'; c.fillText(s, pad + z * lf[3] / 2, pad * 0.6 + z * 0.95); const im = c.getImageData(0, 0, w, h).data, a = new Uint8Array(w * h); for (let i = 0; i < a.length; i++) a[i] = im[i * 4 + 3]; gl.activeTexture(gl.TEXTURE0 + 30); const lx = tex(w, h, gl.R8, true); gl.pixelStorei(gl.UNPACK_ALIGNMENT, 1); gl.texSubImage2D(gl.TEXTURE_2D, 0, 0, 0, w, h, gl.RED, gl.UNSIGNED_BYTE, a); gl.generateMipmap(gl.TEXTURE_2D); bind(U.uSrc, lx); const X = mid ? x - w / 2 : x - pad * 0.0, Y = mid ? y - pad * 0.6 : y - h * 0.12 - pad * 0.3; lab.f('uA', X, H - Y - h, w, h); lab.f('uB', ...rgb(col('ink')), 1); lab.f('uC', ...rgb(parseInt(halo.slice(2), 16)), parseInt(halo.slice(0, 2), 16) / 255); gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4); gl.deleteTexture(lx); }
        gl.disable(gl.BLEND);
    }
    for (const s of sprites) if (s.front) spr(s, 1);
    gl.finish(); for (const t of hold) t.free(); const e = gl.getError(); if (e) throw Error('GL error 0x' + e.toString(16));
    const z = o.out || W, cv = new OffscreenCanvas(z, Math.round(H * z / W)), c = cv.getContext('2d'); c.imageSmoothingQuality = 'high'; const crop = o.crop || [0, 0, 1, 1]; cv.height = Math.round(H * crop[3] / (W * crop[2]) * z); c.imageSmoothingQuality = 'high'; c.drawImage(canvas, crop[0] * W, crop[1] * H, crop[2] * W, crop[3] * H, 0, 0, cv.width, cv.height);
    const bl = await cv.convertToBlob({ type: 'image/png' }), by8 = new Uint8Array(await bl.arrayBuffer()); let s = ''; for (let i = 0; i < by8.length; i += 32768) s += String.fromCharCode(...by8.subarray(i, i + 32768)); return JSON.stringify({ png: btoa(s), bakeMs: Math.round(bakeMs), compileMs: Math.round(compileMs) });
};

// Stand-ins for styles/Sims.kt.
window.sims = {
    DEPARTURES(put, c) { const rows = ['TUE DEC 22', ['NEW YORK', 'NEXT CALL', 'TEA', 'LAP 3'][c.mode], ['ON TIME', '7:30 AM', '10:14 AM', 'EN ROUTE'][c.mode], '', ''], g = (r, k) => { const v = (rows[r].charCodeAt(k) || 32) - 32; return v; }; for (let i = 0; i < 30; i++) { const a = i * 2, b = a + 1, f = i => g(Math.floor(i / 12), i % 12), t = c.o.flap ?? 1; put(c.ACT + i, f(a) + 64 * 18, a % 5 === 2 ? t : 1, f(b) + 64 * 18, b % 4 === 1 ? t : 1); } },
    QUICKSILVER(put, c) { const u = Math.min(c.W, c.H), p = [[0.16, 0.10, 0.055], [0.30, 0.055, 0.030], [0.52, 0.085, 0.042], [0.72, 0.05, 0.026], [0.86, 0.12, 0.060], [0.62, 0.18, 0.018], [0.40, 0.21, 0.022], [0.55, 0.9, 0.020]]; p.forEach((q, i) => put(c.ACT + i, q[0] * c.W, q[1] * c.H, q[2] * u, 0)); const x = c.cx + c.hw * 0.62, y = c.cy + c.hh * 1.12; put(c.ACT + 8, x, y, 0.03 * u, 0); put(c.ACT + 16, x, y, 0.03 * u, 0); put(c.ACT + 31, 1, 0, 0, 0); },
};
window.ready = true;
