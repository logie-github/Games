"""Bakes morning / day / night variants of the evening camera plates.

usage: python3 tools/grade_plates.py [feeds dir]

Reads app/src/main/assets/feeds/camNN_*.png (the evening plates, left untouched) and writes
camNN_*_morning.webp, _day.webp and _night.webp beside them. A colour matrix alone leaves
the overcast purple sky in every variant, so the sky is found first (bluish pixels connected
to the top edge, or the large patch seen through the porch opening) and replaced with a
gradient that keeps the plate's own cloud texture; the rest of the plate is then graded.
Night is an infrared camera image: monochrome with a faint green cast, foliage and walls
reflecting brightly, a near-black sky, and lit windows and the lantern blown out to white.
Needs numpy, scipy and Pillow.
"""
import sys
from pathlib import Path
import numpy as np
from PIL import Image
from scipy import ndimage as ndi

FEEDS = Path(__file__).resolve().parent.parent / "app/src/main/assets/feeds"

# name: (saturation, rgb scale, rgb offset, sky top, sky horizon, cloud strength)
TOD = {
    "morning": (0.95, (1.12, 1.05, 0.97), (12, 6, 4),   (140, 165, 215), (250, 195, 150), 0.55),
    "day":     (1.12, (1.20, 1.18, 1.00), (6, 6, 0),    (70, 135, 225),  (175, 210, 242), 0.9),
    "night":   (0.00, (0.92, 1.05, 0.96), (0, 0, 0),    (6, 8, 7),       (38, 44, 40),    0.30),
}

def sky_mask(a, porch):
    f = a.astype(float); r, g, b = f[..., 0], f[..., 1], f[..., 2]
    lum = 0.3 * r + 0.59 * g + 0.11 * b
    cand = ((b - g) > 14) & ((b - r) > -5) & (lum > 85) & (r > g)
    lab, n = ndi.label(cand)
    if porch:   # the sky is framed by the porch, so it never touches the top edge
        keep = [i for i in range(1, n + 1) if (lab == i).sum() > 5000]
    else:
        keep = [i for i in set(np.unique(lab[:3, :])) - {0} if (lab == i).sum() > 3000]
    m = np.isin(lab, list(keep))
    m = ndi.binary_fill_holes(ndi.binary_closing(m, iterations=2))
    return ndi.gaussian_filter(ndi.binary_dilation(m, iterations=1).astype(float), 0.8)

def emissive(a):
    f = a.astype(float); r, g, b = f[..., 0], f[..., 1], f[..., 2]
    lum = 0.3 * r + 0.59 * g + 0.11 * b
    return ((lum > 170) & (r - b > 50)) | ((g > 170) & (g - r > 80))

def grade(a, name, sky, rng):
    sat, sc, off, top, hor, cloud = TOD[name]
    f = a.astype(float)
    l = (0.213 * f[..., 0] + 0.715 * f[..., 1] + 0.072 * f[..., 2])[..., None]
    if name == "night":   # infrared: green reflects strongly, blue barely
        l = (0.25 * f[..., 0] + 0.60 * f[..., 1] + 0.15 * f[..., 2])[..., None]
        l = 255 * (l / 255) ** 0.8
    out = np.clip((l + (f - l) * sat) * np.array(sc) + np.array(off), 0, 255)
    if sky.max() > 0.05:
        ys = np.nonzero(sky > 0.5)[0]; y0, y1 = ys.min(), max(ys.max(), ys.min() + 1)
        t = np.clip((np.arange(a.shape[0]) - y0) / (y1 - y0), 0, 1)[:, None, None]
        grad = np.array(top) * (1 - t) + np.array(hor) * t
        sl = l[..., 0]; core = sky > 0.5
        tex = (sl - np.median(sl[core])) / (sl[core].std() + 1e-6)
        new = np.clip(grad + tex[..., None] * 14 * cloud * (1.6 if name != "night" else 1.0), 0, 255)
        out = out * (1 - sky[..., None]) + new * sky[..., None]
    if name == "night":
        em = emissive(a) & (sky < 0.2)
        glow = ndi.gaussian_filter(em.astype(float), 6)[..., None] * 0.35
        out = np.where(em[..., None], np.array([250, 255, 250]), out)
        out = np.clip(out + glow * np.array([230, 255, 230]), 0, 255)
    return Image.fromarray(out.astype(np.uint8))

def main(feeds=FEEDS):
    rng = np.random.default_rng(7)
    for p in sorted(Path(feeds).glob("cam??_*.png")):
        a = np.array(Image.open(p).convert("RGB")); sky = sky_mask(a, "cam03" in p.name)
        for name in TOD:
            grade(a, name, sky, rng).save(p.with_name(f"{p.stem}_{name}.webp"), quality=92, method=6)
        print(p.name, f"sky {float((sky > 0.5).mean()):.1%}")

if __name__ == "__main__":
    main(*sys.argv[1:])
