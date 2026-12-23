// The preview bench: serves the page, drives one headless browser, answers /shot requests with files.
//   node scripts/preview/serve.mjs                       (keeps running; /quit ends it)
//   curl "localhost:8737/shot?style=sumi&mode=timer&at=21:40:12&file=C:/tmp/a.png"     options: see preview.js render()
import http from 'node:http'; import fs from 'node:fs'; import path from 'node:path'; import os from 'node:os'; import { spawn } from 'node:child_process'; import { fileURLToPath } from 'node:url';
const here = path.dirname(fileURLToPath(import.meta.url)), root = path.join(here, '..', '..', 'app', 'src', 'main'), PORT = 8737, DBG = 8738;
const map = { '/assets/': path.join(root, 'assets'), '/kt/': path.join(root, 'java', 'dev', 'clockform', 'clock'), '/preview/': here };
const browser = ['C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe', 'C:/Program Files/Google/Chrome/Application/chrome.exe', '/usr/bin/google-chrome'].find(f => fs.existsSync(f));
const profile = fs.mkdtempSync(path.join(os.tmpdir(), 'cf-preview-'));
let seq = 0, ws, child; const waiting = new Map();
const call = (method, params = {}) => new Promise((ok, no) => { const id = ++seq; waiting.set(id, [ok, no]); ws.send(JSON.stringify({ id, method, params })); });
async function evaluate(expression) { const r = await call('Runtime.evaluate', { expression, awaitPromise: true, returnByValue: true }); if (r.exceptionDetails) throw Error(r.exceptionDetails.exception?.description || r.exceptionDetails.text); return r.result.value; }
let line = Promise.resolve();
const server = http.createServer((q, s) => {
    const u = new URL(q.url, 'http://x');
    for (const [k, dir] of Object.entries(map)) if (u.pathname.startsWith(k)) { const f = path.join(dir, u.pathname.slice(k.length)); if (!f.startsWith(dir) || !fs.existsSync(f)) { s.writeHead(404); return s.end(); } s.writeHead(200, { 'content-type': f.endsWith('.js') ? 'text/javascript' : 'text/plain' }); return s.end(fs.readFileSync(f)); }
    if (u.pathname === '/') { s.writeHead(200, { 'content-type': 'text/html' }); return s.end('<!doctype html><canvas id=c></canvas><script type=module src=/preview/preview.js></script>'); }
    if (u.pathname === '/quit') { s.end('bye'); child?.kill(); setTimeout(() => process.exit(0), 200); return; }
    if (u.pathname === '/reload') { line = line.then(() => call('Page.navigate', { url: `http://127.0.0.1:${PORT}/` })).then(() => new Promise(r => setTimeout(r, 700))).then(() => s.end('ok'), e => s.end(String(e))); return; }
    if (u.pathname !== '/shot') { s.writeHead(404); return s.end(); }
    const o = {}; for (const [k, v] of u.searchParams) o[k] = v === '' || isNaN(v) ? (v.startsWith('[') ? JSON.parse(v) : v) : +v;
    line = line.then(async () => { const t = Date.now(), r = JSON.parse(await evaluate(`render(${JSON.stringify(o)})`)); fs.mkdirSync(path.dirname(o.file), { recursive: true }); fs.writeFileSync(o.file, Buffer.from(r.png, 'base64')); s.end(`${path.basename(o.file)} ${Date.now() - t} ms (bakes ${r.bakeMs}, programs ${r.compileMs})\n`); }).catch(e => { s.writeHead(500); s.end(String(e.message || e).split('\n').filter(l => !/^\s+at /.test(l)).slice(0, 24).join('\n') + '\n'); });
});
try { os.setPriority(0, os.constants.priority.PRIORITY_BELOW_NORMAL); } catch { }
server.listen(PORT, '127.0.0.1', async () => {
    child = spawn(browser, ['--headless=new', `--remote-debugging-port=${DBG}`, `--user-data-dir=${profile}`, '--use-gl=angle', `--use-angle=${process.env.ANGLE || 'd3d11'}`, '--ignore-gpu-blocklist', '--enable-gpu', '--force_high_performance_gpu', '--disable-software-rasterizer', '--disable-gpu-watchdog', '--no-first-run', '--mute-audio', '--disable-extensions', `http://127.0.0.1:${PORT}/`], { stdio: 'ignore' });
    for (let i = 0; i < 400; i++) { await new Promise(r => setTimeout(r, 300)); try { const t = (await (await fetch(`http://127.0.0.1:${DBG}/json`)).json()).find(x => x.type === 'page' && x.url.includes(String(PORT))); if (t) { ws = new WebSocket(t.webSocketDebuggerUrl); break; } } catch { } }
    await new Promise(r => ws.onopen = r); ws.onmessage = m => { const d = JSON.parse(m.data), w = waiting.get(d.id); if (w) { waiting.delete(d.id); d.error ? w[1](Error(d.error.message)) : w[0](d.result); } };
    // Background shells run at idle priority; a browser at idle takes minutes to do anything on a busy PC.
    try { os.setPriority(child.pid, os.constants.priority.PRIORITY_BELOW_NORMAL); } catch { }
    for (let i = 0; i < 300; i++) { if (await evaluate('window.ready === true').catch(() => false)) break; if (i % 40 === 0) await call('Page.navigate', { url: `http://127.0.0.1:${PORT}/` }).catch(() => 0); await new Promise(r => setTimeout(r, 300)); }
    console.log('ready', await evaluate(`(() => { const g = document.getElementById('c').getContext('webgl2'), e = g.getExtension('WEBGL_debug_renderer_info'); return g.getParameter(e ? e.UNMASKED_RENDERER_WEBGL : g.RENDERER); })()`));
});
