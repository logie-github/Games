#!/usr/bin/env python3
"""Makes the party's portraits from their own sprite atlases.

  python3 tools/make_portraits.py [--sheet OUT.png]

For each of the six (Leon and the five who can join, by growth id) the standing frame facing the lens is taken from
assets/humans/<id>_low.png, head and shoulders are cut from it, and the cut is worked over at twice its size: smoothed,
then put back onto the sprite's own colours (so the shading keeps the sprite's few tones), the face's eyes, brows and
mouth painted in by hand-placed marks (the sprite's face is about ten pixels across and does not read on its own), a
one-pixel dark outline, a thin amber rim on the lit side, and a dithered slate vignette behind. The result is drawn up
by an integer factor with nearest-neighbour and written to assets/portraits/<id>.webp (lossless). --sheet writes a
review sheet: each portrait beside the sprite it came from.
"""
import os, sys
import cv2
import numpy as np
from PIL import Image

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
HUMANS = os.path.join(ROOT, "app", "src", "main", "assets", "humans")
OUT = os.path.join(ROOT, "app", "src", "main", "assets", "portraits")
FRAME_W, FRAME_H = 152, 192   # one atlas cell (humans.json "frame"); the standing frame is column 8, row 0 faces the lens
CROP = 36                     # sprite pixels across the head-and-shoulders cut
ART = CROP * 2                # pixels across a portrait before it is drawn up
SCALE = 3                     # nearest-neighbour factor for the stored file
COLOURS = 22                  # tones kept from each sprite

# The game's menu colours (Ui.kt): slate for the ground, amber for the rim.
BG = (0x0C, 0x11, 0x16)
SLATE = [(0x0C, 0x11, 0x16), (0x12, 0x19, 0x20), (0x1A, 0x23, 0x2C), (0x24, 0x30, 0x3B), (0x2E, 0x3C, 0x48)]
GOLD = (0xF2, 0xB5, 0x44)
INK = (0x07, 0x0A, 0x0D)

# Hand-placed face marks, in sprite pixels of the standing frame (x across the 152 px cell, y down it): the centre of
# each eye, the brow lift above the eyes, the mouth's centre and half-width, and the nose's foot. Placed by looking
# at each face at 16x; everything is drawn at 2x so an eye is two pixels wide. [oval] is the face (centre x, centre y,
# half-width, half-height): skin inside it is repainted in four tones, lit from frame-right like the sprites.
FACES = {
    "leon":            dict(oval=(76.0, 42.5, 5.0, 5.0), eyes=((72.5, 41.0), (77.5, 41.0)), brow=1.5, mouth=(75.0, 45.5, 1.5), nose=(75.0, 43.5)),
    "jill":            dict(oval=(75.5, 44.0, 5.0, 5.0), eyes=((73.0, 42.0), (78.0, 42.0)), brow=1.5, mouth=(75.5, 46.0, 1.5), nose=(75.5, 44.5)),
    "ben":             dict(oval=(75.5, 41.5, 5.0, 6.0), eyes=((73.0, 40.5), (78.0, 40.5)), brow=1.5, mouth=(75.5, 44.5, 1.5), nose=(75.5, 43.0)),
    "claire":          dict(oval=(75.5, 46.0, 5.0, 4.5), eyes=((72.5, 44.0), (77.5, 44.0)), brow=1.5, mouth=(75.0, 48.0, 1.5), nose=(75.0, 46.5)),
    "brad":            dict(oval=(75.5, 43.0, 5.5, 5.5), eyes=((72.5, 41.0), (78.5, 41.0)), brow=1.5, mouth=(75.5, 45.5, 1.5), nose=(75.5, 43.5)),
    "briefcase_woman": dict(oval=(75.5, 43.0, 4.5, 4.5), eyes=((73.0, 42.0), (78.0, 42.0)), brow=1.5, mouth=(75.5, 45.5, 1.0), nose=(75.5, 44.0)),
}
ORDER = ["leon", "jill", "ben", "claire", "brad", "briefcase_woman"]


def standing(model):
    a = Image.open(os.path.join(HUMANS, f"{model}_low.png")).convert("RGBA")
    return a.crop((8 * FRAME_W, 0, 9 * FRAME_W, FRAME_H))


def kmeans(px, k, iters=25, seed=1):
    rng = np.random.default_rng(seed)
    px = px.astype(np.float32)
    k = min(k, len(np.unique(px, axis=0)))
    c = px[rng.choice(len(px), k, replace=False)]
    for _ in range(iters):
        lab = ((px[:, None, :] - c[None]) ** 2).sum(-1).argmin(1)
        for j in range(k):
            m = px[lab == j]
            if len(m): c[j] = m.mean(0)
    return c


def nearest(img, pal):
    flat = img.reshape(-1, 3).astype(np.float32)
    lab = ((flat[:, None, :] - pal[None]) ** 2).sum(-1).argmin(1)
    return pal[lab].reshape(img.shape).round().astype(np.uint8)


def bayer(x, y):
    return ((0, 2), (3, 1))[y & 1][x & 1] / 4.0 + 0.125


def background():
    """A slate vignette, lightest a little above the middle, in stepped bands dithered into each other."""
    bg = np.zeros((ART, ART, 3), np.uint8)
    cx, cy = ART * 0.5, ART * 0.42
    for y in range(ART):
        for x in range(ART):
            d = np.hypot((x + 0.5 - cx) / ART, (y + 0.5 - cy) / ART) / 0.72
            t = (1.0 - min(d, 1.0)) * (len(SLATE) - 1)
            i = int(t); f = t - i
            if f > bayer(x, y) and i + 1 < len(SLATE): i += 1
            bg[y, x] = SLATE[i]
    return bg


def luma(c):
    c = np.asarray(c, np.float32)
    return c[..., 0] * 0.299 + c[..., 1] * 0.587 + c[..., 2] * 0.114


def repaint_skin(big, col, am, oval, x0, y0):
    """Skin inside the face's oval, put into four tones of its own colour: the smoothed brightness of the sprite,
    leaned toward frame-right and darkened toward the oval's rim. Hair, and anything not near the skin's colour, is
    left. Greyish smears in the sprite's face texture count as skin. Returns the skin's middle colour."""
    cx, cy, rx, ry = (oval[0] - x0) * 2, (oval[1] - y0) * 2, oval[2] * 2, oval[3] * 2
    yy, xx = np.mgrid[0:ART, 0:ART]
    r = np.hypot((xx + 0.5 - cx) / rx, (yy + 0.5 - cy) / ry)
    inside = (r < 1.0) & am
    src = big.astype(np.float32); lum = luma(src)
    warm = (src[..., 0] > src[..., 2] + 8) & (src[..., 0] >= src[..., 1] - 4)
    core = inside & warm & (r < 0.75)
    mean = np.median(src[core], 0); ml = luma(mean)
    sat = (src.max(-1) - src.min(-1)) / np.maximum(src.max(-1), 1)
    near = np.sqrt(((src - mean) ** 2).sum(-1)) < 62
    grey = (sat < 0.22) & (lum > ml * 0.7)
    bright = (lum > ml * 1.1) & (src[..., 2] < src[..., 0] + 12)
    skin = inside & (near | grey | bright) & (lum > ml * 0.55)
    # four tones: the cluster centres of the skin, darkest to lightest
    tones = kmeans(src[skin & warm], 4)
    tones = tones[np.argsort(luma(tones))]
    # brightness, smoothed over skin only
    def blur(a):
        return cv2.GaussianBlur(a.astype(np.float32), (0, 0), 1.2)
    w = skin.astype(np.float32)
    sm = blur(lum * w) / np.maximum(blur(w), 1e-3)
    span = max(np.percentile(sm[skin], 90) - np.percentile(sm[skin], 10), 1.0)
    shade = 0.6 * (sm - np.percentile(sm[skin], 10)) / span + 0.2   # about 0..1, the texture's blotches damped
    shade += 0.25 * (xx + 0.5 - cx) / rx                       # the light comes from frame-right
    shade -= 0.9 * np.clip(r - 0.72, 0, None)                  # and falls off round the jaw and temples
    level = np.digitize(shade, [0.15, 0.5, 0.85])
    col[skin] = tones[level[skin]].round().astype(np.uint8)
    return tones[2]


def portrait(model):
    frame = np.array(standing(model))
    alpha = frame[:, :, 3] > 0
    ys, xs = np.nonzero(alpha)
    top = ys.min()
    head = alpha[top:top + 12]
    hx = int(round(np.nonzero(head)[1].mean()))
    x0, y0 = hx - CROP // 2, top - 3
    cut = frame[y0:y0 + CROP, x0:x0 + CROP]
    rgb = cut[:, :, :3].copy(); a = cut[:, :, 3] > 0
    pal = kmeans(rgb[a], COLOURS)

    # twice the size: colours spread into the clear pixels first so the smoothing does not drag the edge dark
    fill = rgb.astype(np.float32)
    known = a.copy()
    for _ in range(4):
        acc = np.zeros_like(fill); n = np.zeros(a.shape, np.float32)
        for dy, dx in ((0, 1), (0, -1), (1, 0), (-1, 0)):
            s = np.roll(np.roll(fill, dy, 0), dx, 1); k = np.roll(np.roll(known, dy, 0), dx, 1)
            acc += s * k[..., None]; n += k
        grow = (~known) & (n > 0)
        fill[grow] = acc[grow] / n[grow][:, None]; known |= grow
    big = Image.fromarray(fill.clip(0, 255).astype(np.uint8)).resize((ART, ART), Image.BICUBIC)
    big = cv2.medianBlur(np.array(big), 3)
    col = nearest(big, pal)
    am = np.array(Image.fromarray((a * 255).astype(np.uint8)).resize((ART, ART), Image.BICUBIC)) > 110
    # slits between hair and shoulder, or arm and side, are closed: an outline down one reads as a scar
    am = cv2.morphologyEx(am.astype(np.uint8), cv2.MORPH_CLOSE, np.ones((3, 3), np.uint8)).astype(bool)
    outside = np.pad(~am, 1, constant_values=True).astype(np.uint8)        # and holes the closing leaves are filled
    cv2.floodFill(outside, None, (0, 0), 2)
    am = outside[1:-1, 1:-1] != 2

    # the face, painted in at 2x
    f = FACES[model]
    def at(x, y): return int(round((x - x0) * 2)), int(round((y - y0) * 2))
    skin = repaint_skin(big, col, am, f["oval"], x0, y0)
    def tone(k): return tuple(int(v) for v in (skin * k).clip(0, 255))
    dark, shade, light = (0x1C, 0x12, 0x10), tone(0.62), tone(1.12)
    for ex, ey in f["eyes"]:
        px, py = at(ex, ey)
        lid = py - 1
        col[lid, px - 1:px + 2] = shade                 # the lid's shadow
        # the iris two pixels wide, with a pixel of white on the side away from the nose
        col[py, px - 1:px + 2] = (light, dark, dark) if ex < f["nose"][0] else (dark, dark, light)
        by = int(round(py - f["brow"] * 2))
        col[by, px - 1:px + 2] = tuple(int(v * 0.5) for v in skin)   # brow
    nx, ny = at(*f["nose"])
    col[ny, nx] = shade; col[ny, nx + 1] = tone(0.8)
    mx, my, mw = f["mouth"]; mx, my = at(mx, my); w = int(round(mw * 2))
    col[my, mx - w:mx + w] = tone(0.5); col[my + 1, mx - w + 1:mx + w - 1] = tone(0.85)

    # the light: an amber rim on the side the sprites are lit from (frame-right), one pixel in
    rim = am & ~np.roll(am, -1, 1)
    rim[:, -1] = False
    col[rim] = (col[rim] * 0.55 + np.array(GOLD) * 0.45).astype(np.uint8)

    img = background()
    img[am] = col[am]
    # one dark pixel round the figure, not along the bottom where it is cut
    ring = np.zeros_like(am)
    for dy, dx in ((0, 1), (0, -1), (1, 0), (-1, 0)):
        ring |= np.roll(np.roll(am, dy, 0), dx, 1)
    ring &= ~am; ring[-1, :] = False
    img[ring] = INK
    return Image.fromarray(img).resize((ART * SCALE, ART * SCALE), Image.NEAREST), standing(model)


def main():
    os.makedirs(OUT, exist_ok=True)
    made = []
    for m in ORDER:
        p, s = portrait(m)
        p.save(os.path.join(OUT, f"{m}.webp"), lossless=True, quality=100, method=6)
        made.append((m, p, s))
    if "--sheet" in sys.argv:
        path = sys.argv[sys.argv.index("--sheet") + 1]
        cell = ART * SCALE * 2
        sheet = Image.new("RGB", (len(made) * (cell + 24) + 24, cell + FRAME_H * 2 + 48), BG)
        for i, (m, p, s) in enumerate(made):
            x = 24 + i * (cell + 24)
            sheet.paste(p.resize((cell, cell), Image.NEAREST), (x, 24))
            spr = Image.new("RGBA", s.size, (0x1A, 0x23, 0x2C, 255)); spr.alpha_composite(s)
            spr = spr.resize((FRAME_W * 2, FRAME_H * 2), Image.NEAREST).convert("RGB")
            sheet.paste(spr, (x + (cell - FRAME_W * 2) // 2, cell + 36))
        sheet.save(path)


if __name__ == "__main__":
    main()
