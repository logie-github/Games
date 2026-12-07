"""Bakes the time-of-day plates of the room views.

usage: python3 tools/grade_rooms.py [rooms dir]

<id>.webp is the evening plate (lamps on, dusk in the windows) and is left untouched.
Writes <id>_morning.webp, _day.webp, _night.webp (lights off, dark windows) and
_nightlight.webp (night with the room's light on). Window panes are re-lit by finding the
bluish blind pixels inside each window polygon; lamp shades are turned off by desaturating
and darkening their patch. Needs numpy, scipy, opencv and Pillow.
"""
import sys
from pathlib import Path
import cv2
import numpy as np
from PIL import Image
from scipy import ndimage as ndi
from rooms import ROOMS

DIR = Path(__file__).resolve().parent.parent / "app/src/main/assets/rooms"

# name: (rgb scale, rgb offset, window colour, window gain range)
DAYS = {
    "morning": ((1.20, 1.10, 0.98), (12, 6, 2), (255, 222, 180), (0.62, 1.00)),
    "day":     ((1.32, 1.24, 1.06), (8, 6, 0),  (255, 255, 250), (0.78, 1.00)),
}

def poly_mask(shape, polys):
    m = np.zeros(shape[:2], np.uint8)
    for p in polys: cv2.fillPoly(m, [np.int32(p)], 1)
    return m.astype(bool)

def window_mask(a, polys):
    f = a.astype(float)
    return poly_mask(a.shape, polys) & (f[..., 2] >= f[..., 0] - 8)

def lamp_mask(shape, lamps):
    m = np.zeros(shape[:2], np.uint8)
    for cx, cy, rx, ry in lamps: cv2.ellipse(m, (cx, cy), (rx, ry), 0, 0, 360, 1, -1)
    return ndi.gaussian_filter(m.astype(float), 3)

def lum(f): return 0.3 * f[..., 0] + 0.59 * f[..., 1] + 0.11 * f[..., 2]

def lamps_off(f, lm):
    """Turns the lit lamp patches into unlit ones: less colour, less light."""
    l = lum(f)[..., None]
    dull = (l + (f - l) * 0.25) * 0.62
    return f * (1 - lm[..., None]) + dull * lm[..., None]

def grade(f, scale, off):
    return np.clip(f * np.array(scale) + np.array(off), 0, 255)

def relight_windows(out, orig, wm, colour, gain):
    wl = lum(orig); lo, hi = np.percentile(wl[wm], [5, 95]) if wm.any() else (0, 1)
    t = np.clip((wl - lo) / max(hi - lo, 1), 0, 1)[..., None]       # keeps the blind slats
    new = np.array(colour) * (gain[0] + (gain[1] - gain[0]) * t)
    w = ndi.gaussian_filter(wm.astype(float), 1.0)[..., None]
    return out * (1 - w) + new * w

def bake(room):
    src = DIR / f"{room['id']}.webp"
    a = np.array(Image.open(src).convert("RGB")); f = a.astype(float)
    wm = window_mask(a, room["windows"]); lm = lamp_mask(a.shape, room["lamps"])
    off = lamps_off(f, lm)
    out = {}
    for name, (sc, of, wc, wg) in DAYS.items():
        o = grade(off, sc, of)
        out[name] = relight_windows(o, f, wm, wc, wg)
    # night: lights off, moonlight on the blinds
    n = grade(off, (0.27, 0.31, 0.50), (-2, -1, 9))
    out["night"] = relight_windows(n, f, wm, (40, 52, 88), (0.30, 0.75))
    # night with the light on: the plate itself, warmer and darker, plus a glow around each source
    h, w = a.shape[:2]; yy, xx = np.mgrid[0:h, 0:w]
    glow = np.zeros((h, w))
    for cx, cy, r in room["lights"]: glow += np.exp(-(((xx - cx) ** 2 + (yy - cy) ** 2) / (r * 0.6) ** 2))
    glow = np.clip(glow, 0, 1.4)[..., None]
    base = grade(f, (0.62, 0.52, 0.42), (0, -2, -4))
    lit = np.clip(base * (1 + 0.95 * glow * np.array([1.0, 0.82, 0.55])) + glow * np.array([14, 8, 0]), 0, 255)
    out["nightlight"] = relight_windows(lit, f, wm, (20, 26, 44), (0.30, 0.80))
    for name, img in out.items():
        Image.fromarray(np.clip(img, 0, 255).astype(np.uint8)).save(DIR / f"{room['id']}_{name}.webp", quality=92, method=6)

if __name__ == "__main__":
    if len(sys.argv) > 1: DIR = Path(sys.argv[1])
    for r in ROOMS: bake(r); print(r["id"])
