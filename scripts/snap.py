#!/usr/bin/env python3
"""A contact sheet of the running development build: one picture per step, straight from the device into captures/<name>.jpg.
  python scripts/snap.py <name> [--phone SERIAL] [--cols 4] [--width 440] [--crop l,t,r,b] 'style SUMI; open SETTINGS @3' 'mode TIMER' ...
A step is a list of DevReceiver commands (dev/DevReceiver.kt), then @seconds to wait before the picture (default 3).
'tap x y', 'swipe x1 y1 x2 y2 ms' and 'key NAME' (screen pixels) are sent as real input; an empty step only waits."""
import argparse, io, os, re, subprocess, sys, time
from PIL import Image, ImageDraw

ap = argparse.ArgumentParser(); ap.add_argument('name'); ap.add_argument('steps', nargs='+'); ap.add_argument('--phone', default=os.environ.get('T', 'emulator-5590'))
ap.add_argument('--cols', type=int, default=4); ap.add_argument('--width', type=int, default=440); ap.add_argument('--crop', default='')
a = ap.parse_args()
adb = os.path.join(os.environ['LOCALAPPDATA'], 'Android', 'Sdk', 'platform-tools', 'adb.exe')
def sh(*c, **k): return subprocess.run([adb, '-s', a.phone, *c], capture_output=True, **k).stdout
def ours():
    # Real input goes to whatever is in front: if ClockForm crashed or was left, that is somebody else's screen.
    front = sh('shell', "dumpsys activity activities | grep -E 'ResumedActivity'").decode(errors='replace')
    if 'dev.clockform.clock' not in front: sys.exit('stopped: ClockForm is not in front (' + (re.findall(r'u0 (\S+)', front) or ['nothing'])[0] + ')')
pics = []
for s in a.steps:
    m = re.match(r'(.*?)(?:@([\d.]+))?\s*$', s, re.S); cmds, wait = m.group(1).strip(), float(m.group(2) or 3)
    real = [c.strip() for c in cmds.split(';') if re.match(r'\s*(tap|swipe|key) ', c)]; dev = '; '.join(c.strip() for c in cmds.split(';') if c.strip() and c.strip() not in real)
    line = []
    if dev: line.append(f"am broadcast -n dev.clockform.clock.debug/dev.clockform.clock.dev.DevReceiver --es do '{dev}' > /dev/null")
    if real: ours()
    for c in real: line.append('input ' + (c if not c.startswith('key ') else 'keyevent KEYCODE_' + c[4:]))
    if line: sh('shell', '; '.join(line))
    time.sleep(wait)
    im = Image.open(io.BytesIO(sh('exec-out', 'screencap', '-p'))).convert('RGB')
    if a.crop: l, t, r, b = map(float, a.crop.split(',')); im = im.crop((int(l * im.width), int(t * im.height), int(r * im.width), int(b * im.height)))
    pics.append(im.resize((a.width, round(im.height * a.width / im.width)), Image.LANCZOS))
h = max(p.height for p in pics); rows = (len(pics) + a.cols - 1) // a.cols; cols = min(a.cols, len(pics))
out = Image.new('RGB', (cols * (a.width + 6) - 6, rows * (h + 6) - 6), (40, 40, 40))
for i, p in enumerate(pics): out.paste(p, ((i % cols) * (a.width + 6), (i // cols) * (h + 6)))
d = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), 'captures'); os.makedirs(d, exist_ok=True)
out.save(os.path.join(d, a.name + '.jpg'), quality=88); print(a.name, out.size)
