#!/usr/bin/env python3
"""Compiles every shader the engine can build, assembled exactly as engine/Loader.kt and Programs.kt do, with
glslangValidator, at every quality.   python scripts/check-shaders.py [style ...] [--quality 2]"""
import concurrent.futures as cf, glob, os, re, shutil, subprocess, sys, tempfile

ROOT = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), 'app', 'src', 'main', 'assets', 'shaders')
KT = os.path.join(ROOT, '..', '..', 'java', 'dev', 'clockform', 'clock', 'engine', 'Loader.kt')

def read(p):
    with open(os.path.join(ROOT, p), encoding='utf-8') as f: return f.read()

def const(name):
    """A string constant of Loader.kt, so that both sides always use the same text."""
    src = open(KT, encoding='utf-8').read()
    m = re.search(r'const val %s = "((?:[^"\\]|\\.)*)"' % name, src)
    return m.group(1).encode().decode('unicode_escape')

def tail(which):
    src = open(KT, encoding='utf-8').read()
    m = re.search(r'val tail = if \(front\) "((?:[^"\\]|\\.)*)"\s*else "((?:[^"\\]|\\.)*)"', src)
    return m.group(1 if which else 2).encode().decode('unicode_escape')

def sections(text):
    out, cur = [], dict(kind='', name='', args={}, line=1, code=[])
    for n, l in enumerate(text.split('\n'), 1):
        if l.startswith('//@'):
            out.append(cur)
            t = l[3:].split()
            cur = dict(kind=t[0], name=t[1] if len(t) > 1 and '=' not in t[1] else '', args=dict(x.split('=', 1) for x in t[1:] if '=' in x), line=n + 1, code=[])
        else: cur['code'].append(l)
    out.append(cur)
    for s in out: s['src'] = '#line %d\n%s' % (s['line'], '\n'.join(s['code']))
    return [s for s in out if s['kind'] or ''.join(s['code']).strip()]

FRAME, CORE = read('lib/frame.glsl'), read('lib/core.glsl')
def head(kind, q): return '#version 300 es\n#define %s 1\n#define QUALITY %d\nprecision highp float;\nprecision highp int;\nprecision highp sampler2D;\n%s\n%s\n' % (kind, q, FRAME, CORE)

def jobs_for(path, qualities):
    style = os.path.splitext(os.path.basename(path))[0]
    parts = sections(read('styles/' + os.path.basename(path)))
    common = '\n'.join(s['src'] for s in parts if s['kind'] == 'common')
    bakes = [s for s in parts if s['kind'] == 'bake']
    names = []
    for b in bakes: names += [b['name']] + ([b['name'] + '2'] if int(b['args'].get('out', 1)) > 1 else [])
    samplers = lambda n: ''.join('uniform highp sampler2D b_%s;\n' % x for x in names[:n])
    ink, fin = read('lib/ink.glsl') + '\n', read('lib/final.glsl') + '\n'
    # //@frame: values that are the same for the whole picture, worked out once per frame in the vertex shader.
    once = []
    for s in parts:
        if s['kind'] != 'frame': continue
        for l in s['code']:
            l = l.split('//')[0].strip()
            if not l: continue
            m = re.fullmatch(r'(float|vec2|vec3|vec4) (\w+) = (.+);', l)
            assert m, '%s: //@frame takes "type name = value;", one a line: %s' % (style, l)
            once.append(m.groups())
    flat = lambda way: ''.join('flat %s %s %s;\n' % (way, t, n) for t, n, _ in once)
    for q in qualities:
        fh, vh = head('FRAGMENT', q), head('VERTEX', q)
        if once: yield style, 'frame', q, 'vert', vh + flat('out') + common + '\nvoid main() { ' + ' '.join('%s = %s;' % (n, e) for _, n, e in once) + ' gl_Position = vec4(0.0); }\n'
        made = 0
        for b in bakes:
            two = int(b['args'].get('out', 1)) > 1
            yield style, 'bake ' + b['name'], q, 'frag', fh + samplers(made) + 'uniform vec4 uBake;\nvec2 bakeUv() { return gl_FragCoord.xy * uBake.zw; }\nlayout(location = 0) out vec4 o;\n' + ('layout(location = 1) out vec4 o2;\n' if two else '') + common + '\n' + b['src']
            made += 2 if two else 1
        every = samplers(len(names))
        pas = fh + every + 'uniform sampler2D uGlyphs;\nuniform sampler2D uBack;\nuniform sampler2D uPrev;\nuniform sampler2D uChars;\n' + flat('in') + common + '\n'
        for s in parts:
            if s['kind'] == 'back': yield style, 'back', q, 'frag', pas + s['src'] + '\nlayout(location = 0) out vec4 o;\nvoid main() { o = back(here()); }\n'
            if s['kind'] == 'main': yield style, 'main', q, 'frag', pas + s['src'] + '\nuniform sampler2D uBloom;\nuniform vec4 uPostA;\nuniform vec4 uPostB;\nlayout(location = 0) out vec4 o;\nvoid main() { o = vec4(world(here()) + texture(uBloom, here() / uOut.xy).rgb * (uPostA.y * uPostB.w), 1.0); }\n'
        np = next((s for s in parts if s['kind'] == 'numerals'), None)
        num = '#define REACH %s\n' % (np['args'].get('reach', '0.234') if np else '0.234') + (np['src'] if np else read('engine/plain.glsl'))
        body = every + 'uniform sampler2D uGlyphs;\nuniform sampler2D uBack;\n' + ink + fin + flat('in') + common + '\n' + num + const('HERO_MAIN')
        yield style, 'numerals', q, 'frag', fh + body
        decl = every + 'uniform sampler2D uGlyphs;\nuniform sampler2D uBack;\nuniform sampler2D uScene;\nuniform highp sampler2D uPoints;\nuniform float uCount;\n'
        for i, s in enumerate(parts):
            if s['kind'] != 'sprites': continue
            v, f = parts[i + 1], parts[i + 2]
            assert v['kind'] == 'vert' and f['kind'] == 'frag', '%s/%s needs //@vert and //@frag' % (style, s['name'])
            front = s['args'].get('layer') == 'front'
            yield style, s['name'], q, 'vert', vh + decl + const('PLACE') + common + '\n' + s['src'] + '\n' + v['src']
            yield style, s['name'], q, 'frag', fh + decl + (const('FRONT_TONE') if front else '') + common + '\n' + s['src'] + '\n' + f['src'] + tail(front)

def engine_jobs():
    for p in sorted(glob.glob(os.path.join(ROOT, 'engine', '*.glsl'))):
        name = os.path.splitext(os.path.basename(p))[0]
        parts = sections(read('engine/' + os.path.basename(p)))
        top = next((s['src'] for s in parts if s['kind'] == ''), '')
        for s in parts:
            if s['kind'] in ('vert', 'frag'): yield 'engine', name, 2, s['kind'], head('VERTEX' if s['kind'] == 'vert' else 'FRAGMENT', 2) + top + '\n' + s['src']
    yield 'engine', 'rect', 2, 'vert', read('lib/rect.glsl')
    yield 'engine', 'hero', 2, 'frag', head('FRAGMENT', 2) + read('lib/final.glsl') + '\n' + read('lib/hero.glsl')
    yield 'engine', 'plain', 2, 'frag', head('FRAGMENT', 2) + read('lib/ink.glsl') + '\n' + read('lib/final.glsl') + '\n#define REACH 0.234\n' + read('engine/plain.glsl') + const('HERO_MAIN')

def main():
    args = sys.argv[1:]
    qualities = range(4)
    if '--quality' in args: i = args.index('--quality'); qualities = [int(args[i + 1])]; del args[i:i + 2]
    tool = shutil.which('glslangValidator') or next(iter(sorted(glob.glob(r'C:\VulkanSDK\*\Bin\glslangValidator.exe'), reverse=True)), None)
    if not tool: sys.exit('glslangValidator not found')
    files = [p for p in sorted(glob.glob(os.path.join(ROOT, 'styles', '*.glsl'))) if not args or os.path.splitext(os.path.basename(p))[0] in args]
    jobs = ([] if args else list(engine_jobs())) + [j for p in files for j in jobs_for(p, qualities)]
    tmp = tempfile.mkdtemp(prefix='cf-shaders-')
    def run(k):
        style, name, q, stage, src = jobs[k]
        f = os.path.join(tmp, '%d.%s' % (k, stage))
        with open(f, 'w', encoding='utf-8', newline='\n') as h: h.write(src)
        r = subprocess.run([tool, '-S', stage, f], capture_output=True, text=True)
        return None if r.returncode == 0 else '[FAIL] %s / %s.%s quality %d\n%s' % (style, name, stage, q, '\n'.join(l for l in r.stdout.splitlines() if 'ERROR' in l)[:1800])
    with cf.ThreadPoolExecutor(4) as pool: bad = [b for b in pool.map(run, range(len(jobs))) if b]
    shutil.rmtree(tmp, ignore_errors=True)
    print('\n'.join(bad) if bad else 'ok: %d shaders, %d worlds' % (len(jobs), len(files)))
    sys.exit(1 if bad else 0)

main()
