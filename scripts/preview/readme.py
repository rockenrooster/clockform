"""The picture in the README: all sixteen worlds as whole screens, from the preview bench (node scripts/preview/serve.mjs must
be running), into docs/worlds.jpg.   python scripts/preview/readme.py"""
import os, tempfile, urllib.request
from PIL import Image

NIGHT = ('neon_rain', 'hanami', 'borealis')
ALL = 'nebula orrery sumi neon_rain papercut quicksilver abyss departures hanami cathode borealis bauhaus forge prism kinetic rosace'.split()
W, H, GAP = 264, 572, 10
out = Image.new('RGB', (8 * (W + GAP) + GAP, 2 * (H + GAP) + GAP), (14, 14, 16))
for i, w in enumerate(ALL):
    png = os.path.join(tempfile.gettempdir(), f'cf-readme-{w}.png').replace('\\', '/')
    urllib.request.urlopen(f'http://localhost:8737/shot?file={png}&out={W * 2}&style={w}&at={"22" if w in NIGHT else "10"}:08:42', timeout=120).read()
    im = Image.open(png).convert('RGB').resize((W, H), Image.LANCZOS); os.remove(png)
    out.paste(im, (GAP + (i % 8) * (W + GAP), GAP + (i // 8) * (H + GAP))); print(w, flush=True)
path = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', 'docs', 'worlds.jpg')
out.save(path, quality=86, optimize=True); print(out.size, os.path.getsize(path) // 1024, 'KB')
