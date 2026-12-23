"""A contact sheet of worlds from the preview bench (node scripts/preview/serve.mjs must be running), into captures/<name>.jpg.
  python scripts/preview/sheet.py timer "mode=timer&timer=0.4" [--worlds sumi,forge] [--cols 8] [--width 300] [--size 1080x2400]"""
import argparse, os, sys, tempfile, urllib.request
from PIL import Image
ALL = 'nebula orrery sumi neon_rain papercut quicksilver abyss departures hanami cathode borealis bauhaus forge prism kinetic rosace'.split()
ap = argparse.ArgumentParser(); ap.add_argument('name'); ap.add_argument('query'); ap.add_argument('--worlds', default=','.join(ALL)); ap.add_argument('--cols', type=int, default=8); ap.add_argument('--width', type=int, default=300); ap.add_argument('--size', default='')
a = ap.parse_args(); d = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', 'captures'); os.makedirs(d, exist_ok=True); pics = []
for w in a.worlds.split(','):
    p = os.path.abspath(os.path.join(d, f'bench-{w}.png')).replace('\\', '/'); q = f'&w={a.size.split("x")[0]}&h={a.size.split("x")[1]}' if a.size else ''
    t = urllib.request.urlopen(f'http://localhost:8737/shot?file={p}&out={a.width}&style={w}&{a.query}{q}', timeout=100).read().decode()
    if not t.strip().split(' ')[0].endswith('.png'): print(w, t[:200], flush=True); continue
    pics.append(Image.open(p).convert('RGB')); pics[-1].load(); os.remove(p)
h = max(p.height for p in pics); W = max(p.width for p in pics); n = min(a.cols, len(pics)); r = (len(pics) + n - 1) // n
o = Image.new('RGB', (n * (W + 6) - 6, r * (h + 6) - 6), (40, 40, 40))
for i, p in enumerate(pics): o.paste(p, ((i % n) * (W + 6), (i // n) * (h + 6)))
o.save(os.path.join(d, a.name + '.jpg'), quality=88); print(a.name, o.size)
