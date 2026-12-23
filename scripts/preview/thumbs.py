"""The gallery's pictures: renders every world on the preview bench (node scripts/preview/serve.mjs must be running) and
crops the numerals into app/src/main/assets/thumbs/<id>.webp.   python scripts/preview/thumbs.py [id ...]"""
import io, os, sys, tempfile, urllib.request
from PIL import Image

root = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..')
# time shown, and where the picture's top edge is (fraction of the height)
worlds = dict(nebula=('10:08:42', .20), orrery=('10:08:36', .17), sumi=('10:08:42', .15), neon_rain=('22:08:42', .13), papercut=('10:08:42', .13), quicksilver=('10:08:42', .13), abyss=('10:08:42', .13), departures=('10:08:42', .14),
              hanami=('21:08:42', .10), cathode=('10:08:42', .15), borealis=('22:08:42', .15), bauhaus=('10:08:42', .10), forge=('10:08:42', .13), prism=('10:08:42', .14), kinetic=('10:08:42', .14), rosace=('10:08:42', .15))
out = os.path.join(root, 'app/src/main/assets/thumbs'); os.makedirs(out, exist_ok=True)
for w in sys.argv[1:] or worlds:
    at, top = worlds[w]
    png = os.path.join(tempfile.gettempdir(), f'cf-thumb-{w}.png').replace('\\', '/')
    r = urllib.request.urlopen(f'http://localhost:8737/shot?file={png}&out=720&style={w}&at={at}&labels=0', timeout=120).read().decode()
    im = Image.open(png).convert('RGB'); h = round(im.width / .78); y = min(round(im.height * top), im.height - h)
    im.crop((0, y, im.width, y + h)).resize((336, round(336 / .78)), Image.LANCZOS).save(os.path.join(out, w + '.webp'), quality=82, method=6)
    print(w, r.strip().split(' ')[1], 'ms', os.path.getsize(os.path.join(out, w + '.webp')) // 1024, 'KB', flush=True)
