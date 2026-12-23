"""Spectrograms of the sounds AudioTest wrote (CF_AUDIO_DIR), to look at what cannot be heard here.
  python scripts/listen.py <dir> <out.png> cues-sumi ambient-sumi ...   one row per file: level on top, 40 Hz - 16 kHz below"""
import sys, wave
import numpy as np
from PIL import Image, ImageDraw

def spec(path, w=1500, h=170):
    with wave.open(path) as f:
        sr = f.getframerate(); x = np.frombuffer(f.readframes(f.getnframes()), np.int16).reshape(-1, 2).astype(np.float32).mean(1) / 32768
    n = 4096; hop = max(1, (len(x) - n) // w)
    win = np.hanning(n); idx = np.arange(w) * hop
    fr = np.stack([x[i:i + n] * win if i + n <= len(x) else np.zeros(n, np.float32) for i in idx])
    m = 20 * np.log10(np.abs(np.fft.rfft(fr, axis=1)) / (n / 4) + 1e-7)
    f = np.geomspace(16000, 40, h); b = np.clip((f / sr * n).astype(int), 1, n // 2)
    v = np.clip((m[:, b].T + 90) / 80, 0, 1)
    img = np.stack([np.clip(v * 2.2 - 0.6, 0, 1), np.clip(v * 1.7 - 0.25, 0, 1) * v, np.clip(1.6 * v * (1.3 - v), 0, 1)], -1)
    im = Image.fromarray((img * 255).astype(np.uint8)); full = Image.new('RGB', (w, h + 34), (12, 12, 16)); full.paste(im, (0, 34))
    d = ImageDraw.Draw(full); e = np.array([np.abs(x[i:i + hop]).max() if i < len(x) else 0 for i in idx]) if hop > 1 else np.zeros(w)
    for k in range(w): d.line((k, 33, k, 33 - int(e[k] * 32)), fill=(120, 200, 160))
    for hz in (100, 1000, 10000): y = 34 + int(np.argmin(np.abs(f - hz))); d.line((0, y, 8, y), fill=(255, 255, 255))
    d.text((12, 2), f"{path.replace(chr(92), '/').split('/')[-1]}  {len(x) / sr:.1f} s", fill=(255, 255, 255))
    return full

rows = [spec(f"{sys.argv[1]}/{n}.wav") for n in sys.argv[3:]]
out = Image.new('RGB', (rows[0].width, sum(r.height + 6 for r in rows)), (40, 40, 40)); y = 0
for r in rows: out.paste(r, (0, y)); y += r.height + 6
out.save(sys.argv[2])
