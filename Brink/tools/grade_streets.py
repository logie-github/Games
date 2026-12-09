"""Bakes the street views for every time of day.

usage: python3 tools/grade_streets.py [--only NAME] [--sheets DIR] [--masks DIR]

Reads the evening street plates in art/streets, art/streets_ransacked and art/streets_bloody
(street_NN, street_rNN, street_bNN; left untouched) and writes into app/src/main/assets/streets
<name>.webp (evening, as drawn), <name>_morning.webp, <name>_day.webp and <name>_midnight.webp.

Like grade_plates.py the sky is found first (the purple overcast connected to the top edge, plus
the gaps in the tree line) and replaced with a gradient that keeps the plate's own cloud texture;
its edge is matted by colour so no purple fringe stays on roofs and trees. Lights are the bright
saturated yellow pixels (window panes, porch lanterns, street-lamp heads; tail-lights are too
orange and the dry grass too dark to count):
  morning / day   panes are repainted as dull glass, lantern and lamp heads go grey, and the warm
                  glow they throw on walls is divided out; then the purple dusk cast is graded away.
  midnight        the scene is darkened and cooled in natural colour, lights stay as drawn with a
                  bloom, walls near them keep their glow and each street lamp throws a faint pool
                  on the ground under it. Reds are held back from the darkening so blood stays red.
--sheets DIR writes a 2x2 review sheet per plate, --masks DIR the sky / light masks.
Needs numpy, scipy and Pillow.
"""
import sys
from pathlib import Path
import numpy as np
from PIL import Image
from scipy import ndimage as ndi

ROOT = Path(__file__).resolve().parent.parent
SOURCES = [ROOT / "art/streets", ROOT / "art/streets_ransacked", ROOT / "art/streets_bloody"]
OUT = ROOT / "app/src/main/assets/streets"
QUALITY = 80

# name: (saturation, rgb scale, rgb offset, sky top, sky horizon, cloud tint per unit of texture)
TOD = {
    "morning":  (0.80, (1.30, 1.44, 1.30), (10, 8, 12),  (126, 158, 208), (246, 208, 172), (20, 17, 13)),
    "day":      (1.05, (1.50, 1.74, 1.42), (4, 4, 4),    (62, 128, 220),  (170, 206, 240), (30, 26, 16)),
    "midnight": (0.75, (0.36, 0.45, 0.64), (0, 0, 2),    (5, 7, 18),      (17, 21, 40),    (3, 3, 5)),
}
GLASS = {"morning": (74, 82, 96), "day": (72, 90, 114)}        # an unlit pane, mid tone
LENS = {"morning": (150, 152, 156), "day": (176, 180, 184)}    # the lens of a street lamp that is off
WARM = np.array((1.0, 0.72, 0.34))       # colour of the lantern / window light

def lum(f): return 0.3 * f[..., 0] + 0.59 * f[..., 1] + 0.11 * f[..., 2]
def smooth(x, lo, hi): return np.clip((x - lo) / (hi - lo), 0, 1)

def sky_mask(f):
    """(alpha 0..1, hard mask, sky colour extended past the edge). f is the float evening plate."""
    h, w = f.shape[:2]
    r, g, b = f[..., 0], f[..., 1], f[..., 2]; l = lum(f)
    purple = (b - g > 26) & (r - g > 10) & (l > 70) & (l < 145)
    cand = ndi.binary_opening(purple, iterations=1)
    lab, n = ndi.label(cand)
    area = ndi.sum(cand, lab, range(1, n + 1)); cy = np.array(ndi.center_of_mass(cand, lab, range(1, n + 1)))[:, 0] if n else []
    top = set(np.unique(lab[:3])) - {0}
    keep = [i for i in range(1, n + 1) if (i in top and area[i - 1] > 3000) or (area[i - 1] > 25000 and cy[i - 1] < 0.36 * h)]
    m = np.isin(lab, keep)
    if not m.any(): return np.zeros((h, w)), m, f
    # grow down into the pink glow on the horizon and the gaps in the tree line: whatever continues the
    # colour of the sky next to it (house trim is the same pink, but never next to sky of that colour)
    limit = np.nonzero(m.any(1))[0].max() + 90
    for _ in range(14):
        wgt = ndi.gaussian_filter(m.astype(float), 7)
        ext = np.stack([ndi.gaussian_filter(f[..., c] * m, 7) for c in range(3)], -1) / np.maximum(wgt, 1e-3)[..., None]
        add = (np.abs(f - ext).sum(-1) < 24) & (wgt > 0.04) & ~m
        add[limit:] = False
        add = ndi.binary_opening(add, iterations=1)
        if add.sum() < 30: break
        m |= add
    holes = ndi.binary_fill_holes(m) & ~m      # lamp glow and specks inside the sky; real objects are bigger
    hl, hn = ndi.label(holes)
    if hn: m |= np.isin(hl, 1 + np.nonzero(ndi.sum(holes, hl, range(1, hn + 1)) < 40)[0])
    # sky colour carried a few pixels past the edge, to matte the blended edge pixels by colour: an edge
    # pixel darker than the sky is part tree or roof and takes its share of the new sky, a lighter one is
    # white trim, which is close to the sky's own pink and must stay as it is
    wgt = ndi.gaussian_filter(m.astype(float), 4)
    ext = np.stack([ndi.gaussian_filter(f[..., c] * m, 4) for c in range(3)], -1) / np.maximum(wgt, 1e-3)[..., None]
    ext = np.where(m[..., None], f, ext)
    band = ndi.binary_dilation(m, iterations=3) & ~m
    dist = np.abs(f - ext).sum(-1)
    edge = np.where(l < lum(ext), 1 - smooth(dist, 12, 150), 1 - smooth(dist, 8, 36))
    alpha = np.where(m, 1.0, np.where(band, edge, 0.0))
    return alpha, m, ext

def pole_foot(f, sky_hard, x, y, horizon):
    """Row where the pole of the lamp head at (x, y) meets the ground, or None: the pole is the thin
    column of not-sky under the head, followed down by its colour once it leaves the sky."""
    h, w = sky_hard.shape
    y0, y1 = int(y) + 12, int(horizon) - 8
    if y1 - y0 < 20: return None
    x0, x1 = max(int(x) - 90, 8), min(int(x) + 90, w - 8)
    thin = ~sky_hard[y0:y1, x0:x1] & sky_hard[y0:y1, x0 - 8:x1 - 8] & sky_hard[y0:y1, x0 + 8:x1 + 8]
    count = thin.sum(0)
    if count.max() < 0.5 * (y1 - y0): return None
    cols = np.nonzero(count >= 0.8 * count.max())[0]; px = x0 + int(np.median(cols))
    colour = np.median(f[y0:y1, px][thin[:, px - x0]], 0)
    miss, foot = 0, y1
    for yy in range(y1, h):
        if np.abs(f[yy, px - 1:px + 2] - colour).sum(-1).min() < 34: miss, foot = 0, yy
        else:
            miss += 1
            if miss > 6: break
    return foot if foot > horizon + 4 else None

def light_masks(f, sky_hard):
    """(soft light weight 0..1, hard core, street lamps, lamp-head mask).
    A street lamp is (x of the head, y of the head, y of the ground under it)."""
    h, w = sky_hard.shape
    r, g, b = f[..., 0], f[..., 1], f[..., 2]; l = lum(f)
    ratio = g / np.maximum(r, 1)
    yellow = (ratio > 0.74) & (ratio < 0.97)        # tail-lights and indicators are more orange than this
    strict = (((r > 185) & (r - b > 45)) | ((r > 158) & (r - b > 62))) & yellow & ~sky_hard
    strict = ndi.binary_opening(strict, iterations=1)
    # a pane is warm all over but bright only where the lamp inside is: follow the warmth out from the
    # bright part, far for a window, hardly at all for a lantern (the wall it lights is as warm as it is)
    loose = (r - b > 40) & (l > 76) & (ratio > 0.66) & (ratio < 0.97) & ~sky_hard
    lab, n = ndi.label(strict)
    big = np.isin(lab, 1 + np.nonzero(ndi.sum(strict, lab, range(1, n + 1)) >= 220)[0]) if n else strict
    reach = ndi.binary_dilation(big, iterations=45) | ndi.binary_dilation(strict, iterations=4)
    core = ndi.binary_propagation(strict, mask=loose & reach)
    core = ndi.binary_opening(core, iterations=1) | strict
    # street-lamp heads: a warm blob standing in the sky, lit or not quite
    heads = np.zeros((h, w), bool); lamp_list = []
    if sky_hard.any():
        horizon = np.nonzero(sky_hard.any(1))[0].max()
        warm = (r - b > 24) & (l > 115) & (ratio > 0.70) & ~sky_hard & ndi.binary_dilation(sky_hard, iterations=14)
        warm = ndi.binary_opening(warm, iterations=1)
        lab, n = ndi.label(warm)
        for i, sl in enumerate(ndi.find_objects(lab), 1):
            m = lab[sl] == i; area = m.sum()
            if not 8 <= area <= 1500: continue
            y0, y1 = max(sl[0].start - 13, 0), min(sl[0].stop + 13, h); x0, x1 = max(sl[1].start - 13, 0), min(sl[1].stop + 13, w)
            blob = lab[y0:y1, x0:x1] == i
            ring = ndi.binary_dilation(blob, iterations=12) & ~ndi.binary_dilation(blob, iterations=4)
            ys, xs = np.nonzero(m); y = sl[0].start + ys.mean(); x = sl[1].start + xs.mean()
            if sky_hard[y0:y1, x0:x1][ring].mean() < 0.45 or y > horizon - 30 or (sl[1].stop - sl[1].start) < 1.3 * (sl[0].stop - sl[0].start): continue
            heads[y0:y1, x0:x1] |= blob
            foot = pole_foot(f, sky_hard, x, y, horizon)
            lamp_list.append((x, y, foot if foot else min(horizon + 0.5 * (horizon - y), h - 1)))
    core |= heads
    lab, n = ndi.label(ndi.binary_closing(core, iterations=3))
    if n:   # single specks are highlights, not lights
        area = ndi.sum(core, lab, range(1, n + 1))
        core &= np.isin(lab, 1 + np.nonzero(area >= 8)[0])
    near = ndi.binary_dilation(core, iterations=2)
    soft = np.maximum(near * smooth(r - b, 20, 45) * smooth(l, 100, 150), core.astype(float))
    return soft, core, lamp_list, heads

def glow(f, core, heads, sky_hard):
    """(reach of each light over the walls around it 0..1, how much warm light each pixel carries).
    The second is worked out from colour: next to a lantern the wall is redder than the same wall
    further off, and the lantern light that explains the difference is what day and morning remove."""
    h, w = core.shape
    field = np.zeros((h, w)); amount = np.zeros((h, w))
    q = f[..., 0] / np.maximum(f[..., 2], 1)
    lab, n = ndi.label(ndi.binary_closing(core & ~heads, iterations=4))
    for i, sl in enumerate(ndi.find_objects(lab), 1):
        m = (lab[sl] == i) & core[sl]; area = m.sum()
        if area == 0: continue
        lantern = area < 700                          # a window spills far less than a bare lantern
        reach = np.clip(np.sqrt(area) * 1.6, 6, 30)   # px over which the glow dies off
        pad = int(reach * 5) + 2
        y0, y1 = max(sl[0].start - pad, 0), min(sl[0].stop + pad, h); x0, x1 = max(sl[1].start - pad, 0), min(sl[1].stop + pad, w)
        sub = np.zeros((y1 - y0, x1 - x0), bool)
        sub[sl[0].start - y0:sl[0].stop - y0, sl[1].start - x0:sl[1].stop - x0] = m
        d = ndi.distance_transform_edt(~sub)
        win = (slice(y0, y1), slice(x0, x1))
        field[win] = np.maximum(field[win], (1.0 if lantern else 0.4) * np.exp(-d / reach))
        if not lantern: continue
        free = ~core[win] & ~sky_hard[win]
        far = free & (d > 3.2 * reach) & (d < 5 * reach)
        if far.sum() < 50: continue
        k = np.clip(q[win] / np.percentile(q[win][far], 40), 1, 2.4)
        s = np.clip((k - 1) / (1 - 0.34 * k), 0, 4) * smooth(d, 4.2 * reach, 2.2 * reach) * free
        amount[win] = np.maximum(amount[win], ndi.gaussian_filter(s, 1.2))
    return field, amount

def sky_paint(f, hard, name, seed):
    sat, sc, off, top, hor, tint = TOD[name]
    h, w = hard.shape
    bottom = np.nonzero(hard.any(1))[0].max()
    t = np.clip(np.arange(h) / max(bottom, 1), 0, 1)[:, None, None] ** 1.25
    grad = np.array(top, float) * (1 - t) + np.array(hor, float) * t
    l = lum(f)
    wgt = np.maximum(ndi.gaussian_filter(hard.astype(float), 50), 1e-3)
    base = ndi.gaussian_filter(l * hard, 50) / wgt
    tex = np.where(hard, l - base, 0.0)
    tex = tex / (tex[hard].std() + 1e-6)
    tex = np.clip(0.75 * ndi.gaussian_filter(tex, 2.0) + 0.25 * tex, -2.5, 2.5)
    if name == "day": tex = np.where(tex > 0, tex * 1.25, tex * 0.6)      # white cloud on blue, not dark bands
    new = grad + tex[..., None] * np.array(tint, float) * (1 - 0.35 * t)
    if name == "midnight":       # a few stars where the cloud is thin
        rng = np.random.default_rng(seed)
        ys = rng.integers(0, max(int(bottom * 0.8), 1), 260) // 2 * 2; xs = rng.integers(0, w - 2, 260) // 2 * 2
        for y, x in zip(ys, xs):
            if hard[y:y + 2, x:x + 2].all() and tex[y, x] < 0.1:
                new[y:y + 2, x:x + 2] += rng.uniform(28, 95) * np.array((0.9, 0.95, 1.0)) * (1 - y / bottom)
    return new

def grade(f, name, an, seed=0):
    alpha, hard, ext = an["sky"]
    soft, core, lamp_list, heads, field, amount = an["lights"]
    sat, sc, off, top, hor, tint = TOD[name]
    h, w = f.shape[:2]
    def lin(x):
        l = (0.213 * x[..., 0] + 0.715 * x[..., 1] + 0.072 * x[..., 2])[..., None]
        return (l + (x - l) * sat) * np.array(sc) + np.array(off)
    if name == "midnight":
        base = lin(f)
        # blood would go black under the blue grade: it keeps its red, only darker
        red = (smooth(f[..., 0] / np.maximum(f[..., 1], 1), 1.5, 2.1) * smooth(f[..., 0], 40, 60))[..., None]
        base = base * (1 - red) + (f * np.array((0.82, 0.50, 0.55))) * red
        # light thrown on walls, and the pool under each street lamp
        yy, xx = np.mgrid[0:h, 0:w]
        pools = np.zeros((h, w))
        for x, y, gy in lamp_list:
            tall = gy - y
            rx, ry = 0.60 * tall + 24, 0.13 * tall + 7
            pools = np.maximum(pools, np.exp(-(((xx - x) / rx) ** 2 + ((yy - gy) / ry) ** 2)) * smooth(yy, gy - 2.6 * ry, gy - 1.6 * ry))
        illum = 1.5 * field + 1.7 * pools
        graded = base * (1 + illum[..., None] * WARM * np.array((1.9, 1.5, 0.9))) + pools[..., None] * np.array((14.0, 9.0, 2.0))
    elif name in ("morning", "day"):
        # lights off: the lantern glow is divided out of the walls, the faint spill round windows too
        k = (amount + 0.35 * field * (amount == 0))[..., None] * WARM
        graded = lin(f / (1 + k))
        # panes become dull glass that keeps the shading of blinds and curtains; a lamp lens goes pale grey
        l = lum(f)
        ref = np.percentile(l[core], 60) if core.any() else 200.0
        shade = np.clip(l / ref, 0.45, 1.15)[..., None]
        glass = np.array(GLASS[name]) * (0.50 + 0.80 * shade)
        lens = np.array(LENS[name]) * (0.70 + 0.35 * shade)
        off_look = np.where(heads[..., None], lens, glass)
        graded = graded * (1 - soft[..., None]) + off_look * soft[..., None]
    else:
        graded = f.copy()
    if hard.any() and name != "evening":
        new = sky_paint(f, hard, name, seed)
        graded = graded + alpha[..., None] * (new - lin(ext))
    if name == "midnight":
        s = soft[..., None]
        lit = np.clip(f * np.array((1.06, 1.03, 0.96)) + 8, 0, 255)
        hot = np.array((255.0, 228.0, 156.0))
        lit = np.where(heads[..., None], lit * 0.3 + hot * 0.7, lit)      # a lamp head that is dim at dusk is on by now
        graded = graded * (1 - s) + lit * s
        bloom = ndi.gaussian_filter(soft, 4) * 0.22 + ndi.gaussian_filter(soft, 14) * 0.30 + ndi.gaussian_filter(heads.astype(float), 22) * 1.6
        graded = graded + bloom[..., None] * np.array((255.0, 190.0, 105.0)) * (1 - s)
    return np.clip(graded, 0, 255).astype(np.uint8)

def analyse(f):
    sky = sky_mask(f)
    soft, core, lamp_list, heads = light_masks(f, sky[1])
    return {"sky": sky, "lights": (soft, core, lamp_list, heads) + glow(f, core, heads, sky[1])}

def main(argv):
    only = argv[argv.index("--only") + 1] if "--only" in argv else None
    sheets = Path(argv[argv.index("--sheets") + 1]) if "--sheets" in argv else None
    masks = Path(argv[argv.index("--masks") + 1]) if "--masks" in argv else None
    OUT.mkdir(parents=True, exist_ok=True)
    for d in (sheets, masks):
        if d: d.mkdir(parents=True, exist_ok=True)
    total = 0
    for p in sorted(q for s in SOURCES for q in s.glob("street_*.png")):
        if only and p.stem != only: continue
        a = np.array(Image.open(p).convert("RGB")); f = a.astype(float)
        an = analyse(f); sky, lights = an["sky"], an["lights"]
        seed = sum(map(ord, p.stem))
        imgs = {"evening": a}
        for name in TOD: imgs[name] = grade(f, name, an, seed)
        for name, im in imgs.items():
            dst = OUT / (p.stem + ("" if name == "evening" else "_" + name) + ".webp")
            Image.fromarray(im).save(dst, quality=QUALITY, method=6); total += dst.stat().st_size
        if sheets:
            hw, hh = a.shape[1] // 2, a.shape[0] // 2
            sh = Image.new("RGB", (hw * 2, hh * 2))
            for i, name in enumerate(("evening", "morning", "day", "midnight")):
                sh.paste(Image.fromarray(imgs[name]).resize((hw, hh), Image.LANCZOS), ((i % 2) * hw, (i // 2) * hh))
            sh.save(sheets / f"{p.stem}.png")
        if masks:
            dbg = (a * 0.35).astype(np.uint8)
            dbg[..., 2] = np.maximum(dbg[..., 2], (sky[0] * 200).astype(np.uint8))
            dbg[..., 1] = np.maximum(dbg[..., 1], (np.clip(lights[4] * 0.6 + lights[5] * 0.4, 0, 1) * 160).astype(np.uint8))
            dbg[..., 0] = np.maximum(dbg[..., 0], (lights[0] * 255).astype(np.uint8))
            for x, y, gy in lights[2]: dbg[int(gy) - 3:int(gy) + 3, max(int(x) - 30, 0):int(x) + 30] = (255, 255, 255)
            Image.fromarray(dbg).resize((a.shape[1] // 2, a.shape[0] // 2), Image.LANCZOS).save(masks / f"{p.stem}_mask.png")
        print(f"{p.stem}: sky {sky[1].mean():.1%}, lights {ndi.label(ndi.binary_closing(lights[1], iterations=4))[1]}, street lamps {len(lights[2])}")
    print(f"{total / 1e6:.1f} MB written to {OUT}")

if __name__ == "__main__":
    main(sys.argv[1:])
