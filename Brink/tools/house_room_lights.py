"""Light masks for the house-room plates, so the app can darken or tint a room at run time
and still leave its lamps glowing, instead of baking a plate per time of day.

usage: python3 tools/house_room_lights.py [--sheet FILE.png]

For every app/src/main/assets/house_rooms/<plate>.webp this writes house_rooms/lights/<plate>.webp:
a greyscale mask at 1/8 size (181x136), white where the plate has a light that is on (ceiling
fixtures, lit lamp shades, lit windows of the houses outside, screens), soft at the edges and black
elsewhere. Plates with no light get no file; lights/index.json lists the plates that have one.
A light is a patch that is bright and warm, or near white, and clearly the brightest thing around
it; pale things that are merely light-coloured (toilets, sinks, paper, fences) fail the last test.
The dusk sky in the windows is not a light and is left to the run-time tint.
--sheet writes a review sheet of twelve plates beside their masks.
Needs numpy, scipy and Pillow.
"""
import json
import sys
from pathlib import Path
import numpy as np
from PIL import Image
from scipy import ndimage as ndi

DIR = Path(__file__).resolve().parent.parent / "app/src/main/assets/house_rooms"
OUT = DIR / "lights"
SIZE = (181, 136)

def light_mask(a):
    """Full-size soft mask 0..1 of the lights in an RGB plate, or None."""
    f = a.astype(float); r, g, b = f[..., 0], f[..., 1], f[..., 2]
    l = 0.3 * r + 0.59 * g + 0.11 * b
    hot = ((l > 196) & (r - b > 34) & (g > 0.74 * r)) | (l > 236)
    hot = ndi.binary_opening(hot, iterations=1)
    if not hot.any(): return None
    lab, n = ndi.label(ndi.binary_closing(hot, iterations=3))
    around = ndi.uniform_filter(l, 161)                 # how bright the plate is around each pixel
    keep = np.zeros(hot.shape, bool)
    for i, sl in enumerate(ndi.find_objects(lab), 1):
        m = (lab[sl] == i) & hot[sl]; area = m.sum()
        if area < 60: continue
        peak = np.percentile(l[sl][m], 90)
        if peak < 222 or peak - around[sl][m].mean() < 80: continue
        if area > 0.05 * hot.size: continue             # a whole pale wall or fence is not a lamp
        keep[sl] |= m
    if not keep.any(): return None
    # take in the dimmer rim of each light (the rest of the shade or pane)
    rim = (l > 170) & ((r - b > 26) | (l > 215)) & ndi.binary_dilation(keep, iterations=10)
    keep = ndi.binary_propagation(keep, mask=keep | rim)
    return np.clip(ndi.gaussian_filter(keep.astype(float), 3) * 1.6, 0, 1)

def main(argv):
    sheet = Path(argv[argv.index("--sheet") + 1]) if "--sheet" in argv else None
    OUT.mkdir(exist_ok=True)
    for old in OUT.glob("*.webp"): old.unlink()
    names, total, shown = [], 0, []
    for p in sorted(DIR.glob("*.webp")):
        a = np.array(Image.open(p).convert("RGB"))
        m = light_mask(a)
        if m is None: continue
        small = Image.fromarray((m * 255).astype(np.uint8)).resize(SIZE, Image.BOX)
        if np.array(small).max() < 96: continue
        dst = OUT / p.name
        small.save(dst, quality=70, method=6); total += dst.stat().st_size
        names.append(p.stem); shown.append((a, small))
    (OUT / "index.json").write_text(json.dumps(names, indent=0) + "\n")
    print(f"{len(names)} of {len(list(DIR.glob('*.webp')))} plates have lights, {total / 1e3:.0f} kB in {OUT}")
    if sheet and shown:
        pick = [shown[i] for i in np.linspace(0, len(shown) - 1, 12).astype(int)]
        tw, th = 362, 272
        sh = Image.new("RGB", (4 * tw, 6 * th))
        for i, (a, small) in enumerate(pick):
            x, y = (i % 4) * tw, (i // 4) * 2 * th
            sh.paste(Image.fromarray(a).resize((tw, th), Image.LANCZOS), (x, y))
            sh.paste(small.resize((tw, th), Image.NEAREST).convert("RGB"), (x, y + th))
        sh.save(sheet)

if __name__ == "__main__":
    main(sys.argv[1:])
