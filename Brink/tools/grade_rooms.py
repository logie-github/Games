"""Bakes the room plates for every time of day, in the gritty interior grade.

usage: python3 tools/grade_rooms.py [--only ROOM] [--out DIR]

tools/room_plates/<id>.webp is the clean evening render (lamps on, dusk in the windows). From it this writes
assets/rooms/<id>.webp (evening), _morning, _day, _night (lights off, dark windows) and _nightlight (night
with the room's light on). Window panes are the exact quadrilaterals in rooms.py; re-lighting follows that
shape, keeps the slat shading, skips whatever stands in front (found by colour and darkness) and spills a
little glow onto the frame and wall by day. Lamp shades are turned off by desaturating
and darkening their patch. Every plate then gets the grit pass: drained colour, green-grey shadows, stains,
vignette and film grain. Needs numpy, scipy, opencv and Pillow.
"""
import sys
from pathlib import Path
import cv2
import numpy as np
from PIL import Image
from scipy import ndimage as ndi
from rooms import ROOMS

DIR = Path(__file__).resolve().parent.parent / "app/src/main/assets/rooms"
SRC = Path(__file__).resolve().parent / "room_plates"

# name: (rgb scale, rgb offset, window colour, window gain range)
DAYS = {
    "morning": ((1.20, 1.10, 0.98), (12, 6, 2), (255, 226, 186), (0.55, 1.00)),
    "day":     ((1.32, 1.24, 1.06), (8, 6, 0),  (255, 255, 250), (0.60, 1.00)),
}

def poly_mask(shape, polys):
    m = np.zeros(shape[:2], np.uint8)
    for p in polys: cv2.fillPoly(m, [np.int32(p)], 1)
    return m.astype(bool)

def window_mask(a, polys):
    """Soft mask (0..1) of the blinds in the window quadrilaterals (RGB evening plate), minus whatever stands
    in front of them: the blinds are bluish in the dusk plate (wood and lamp shades are not), and taps, chair
    backs and lamp poles are much darker than any slat."""
    h, w = a.shape[:2]; g = lum(a.astype(np.float32))
    el = lambda n: cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (n, n))
    out = np.zeros((h, w), np.float32)
    for p in polys:
        quad = np.zeros((h, w), np.uint8); cv2.fillPoly(quad, [np.int32(p)], 1)
        level = np.median(g[quad > 0])
        blind = (a[..., 2].astype(np.int32) >= a[..., 0].astype(np.int32) - 8) & (g > 0.55 * level)
        front = quad & ~blind.astype(np.uint8) & 1
        front = cv2.morphologyEx(cv2.morphologyEx(front, cv2.MORPH_OPEN, el(5)), cv2.MORPH_CLOSE, el(7))
        n, lab, st, _ = cv2.connectedComponentsWithStats(front)
        for i in range(1, n):
            if st[i, cv2.CC_STAT_AREA] < 120: front[lab == i] = 0          # specks between slats are not objects
        aa = np.zeros((h * 4, w * 4), np.uint8); cv2.fillPoly(aa, [np.int32(np.array(p) * 4)], 255)   # anti-aliased edges
        soft = cv2.resize(aa, (w, h), interpolation=cv2.INTER_AREA).astype(np.float32) / 255
        out = np.maximum(out, soft * (1 - cv2.GaussianBlur(front.astype(np.float32), (0, 0), 0.8)))
    return out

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

def relight_windows(out, orig, wm, colour, gain, bloom=0.0):
    """Paints the panes in the window colour, keeping the slat shading; bloom spills light onto the frame and wall."""
    hard = wm > 0.5
    wl = lum(orig); lo, hi = np.percentile(wl[hard], [5, 95]) if hard.any() else (0, 1)
    t = np.clip((wl - lo) / max(hi - lo, 1), 0, 1)[..., None]       # keeps the blind slats
    new = np.array(colour) * (gain[0] + (gain[1] - gain[0]) * t)
    w = wm[..., None]
    res = out * (1 - w) + new * w
    if bloom > 0:
        glow = ndi.gaussian_filter(wm, 14) * 0.6 + ndi.gaussian_filter(wm, 60) * 0.4
        res = 255 - (255 - res) * (1 - bloom * glow[..., None] * np.array(colour) / 255.0)     # screen blend
    return res

def fbm(rng, h, w, octaves=5, base=6):
    """Soft multi-scale noise 0..1 for stains and uneven dirt."""
    out = np.zeros((h, w), np.float32); amp = 1.0; tot = 0
    for o in range(octaves):
        n = rng.random((base * 2 ** o + 1, int(base * 2 ** o * w / h) + 1)).astype(np.float32)
        out += amp * cv2.resize(n, (w, h), interpolation=cv2.INTER_CUBIC); tot += amp; amp *= 0.55
    out /= tot; return (out - out.min()) / (out.max() - out.min())

def grit(img, seed, dark=False, clean=None):
    """The gritty grade (RGB 0..255 in and out). Stains and grain depend only on seed, so a room's dirt stays
    put across times of day. dark = an already dark plate: skip the extra tonal crush."""
    rng = np.random.default_rng(seed); h, w = img.shape[:2]; f = np.clip(img, 0, 255).astype(np.float32) / 255.0
    l = lum(f)[..., None]
    f = l + (f - l) * 0.72                                        # drain some of the warm colour
    sh = np.array([0.003, 0.022, 0.015], np.float32); hi = np.array([0.005, 0.003, -0.040], np.float32)
    f = np.clip(f + sh * (1 - l) ** 2 + hi * l ** 2, 0, 1)        # green-grey shadows, sickly pale highlights
    if not dark:
        f = np.clip((f - 0.018) / 0.95, 0, 1) ** 1.02
        f = f * f * (3 - 2 * f) * 0.3 + f * 0.7
    dirt = fbm(rng, h, w); streak = cv2.GaussianBlur(fbm(rng, h, w, 4, 14), (0, 0), 3)
    yy, xx = np.mgrid[0:h, 0:w].astype(np.float32)
    rad = np.sqrt(((xx - w / 2) / (w / 2)) ** 2 + ((yy - h / 2) / (h / 2)) ** 2) / 1.414
    grime = (np.clip((dirt - 0.45) * 2.2, 0, 1) * 0.17 + np.clip((streak - 0.55) * 3, 0, 1) * 0.09) * (0.55 + 0.45 * yy / h)
    if clean is not None: grime = grime * (1 - 0.85 * clean)      # no dirt painted over a glowing pane
    f *= (1 - grime)[..., None]
    vig = (0.15 if dark else 0.22) * np.clip(rad, 0, 1) ** 2.2    # light: the app lays its own vignette over the room
    if clean is not None: vig = vig * (1 - 0.75 * clean)          # a daylit pane in a corner stays bright
    f *= (1 - vig)[..., None]
    g = cv2.GaussianBlur(rng.normal(0, 1, (h, w)).astype(np.float32), (0, 0), 0.8)
    l2 = f.mean(axis=2); f += (g * 0.03 * (0.35 + 1.3 * l2 * (1 - l2) * 4))[..., None]
    return np.clip(f, 0, 1) * 255.0

def bake(room):
    src = SRC / f"{room['id']}.webp"
    a = np.array(Image.open(src).convert("RGB")); f = a.astype(float)
    lm = lamp_mask(a.shape, room["lamps"]); wm = window_mask(a, room["windows"])
    # a small shade standing in front of a pane (the workshop floor lamp) is a lamp, not window
    small = lamp_mask(a.shape, [l for l in room["lamps"] if l[2] <= 45])
    wm = wm * (1 - np.clip(small * 1.5, 0, 1))
    off = lamps_off(f, lm)
    out = {}
    for name, (sc, of, wc, wg) in DAYS.items():
        o = grade(off, sc, of)
        out[name] = relight_windows(o, f, wm, wc, wg, bloom=0.5)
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
    out[""] = f
    seed = sum(map(ord, room["id"]))
    for name, img in out.items():
        img = grit(img, seed, dark=name in ("", "night", "nightlight"), clean=wm if name in DAYS else None)
        Image.fromarray(np.clip(img, 0, 255).astype(np.uint8)).save(DIR / (room["id"] + ("_" + name if name else "") + ".webp"), quality=92, method=6)

if __name__ == "__main__":
    a = sys.argv[1:]
    if "--out" in a: DIR = Path(a[a.index("--out") + 1]); DIR.mkdir(parents=True, exist_ok=True)
    only = a[a.index("--only") + 1] if "--only" in a else None
    for r in ROOMS:
        if only in (None, r["id"]): bake(r); print(r["id"])
