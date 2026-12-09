"""Bakes the street views for every time of day.

usage: python3 tools/grade_streets.py [--only NAME] [--out DIR]
       python3 tools/grade_streets.py --samples DIR [--only NAME]

Reads the evening street plates in art/streets, art/streets_ransacked and art/streets_bloody
(street_NN, street_rNN, street_bNN; left untouched) and writes into app/src/main/assets/streets
(or --out DIR) <name>.webp (evening, as drawn), <name>_morning.webp, <name>_day.webp,
<name>_overcast.webp, <name>_midnight.webp, <name>_lights.webp and one lights.json.

Like grade_plates.py the sky is found first (the purple overcast connected to the top edge, plus
the gaps in the tree line) and replaced with a gradient that keeps the plate's own cloud texture;
its edge is matted by colour so no purple fringe stays on roofs and trees. Lights are the bright
warm pixels (window panes, porch lanterns, street-lamp heads; tail-lights and the dry grass are
too dull to count), and a window whose second sash is curtained takes that sash with it:
  morning / day / overcast   panes are repainted as dull glass, lanterns and lamp lenses go grey, and
                  the warm glow they throw on walls is divided out; then the purple dusk cast is
                  graded away. Overcast is day under a flat grey sky.
  midnight        darkened and cooled in natural colour. Every house is dark; only the street lamps
                  burn, each with a faint pool on the ground under it. Reds are held back from the
                  darkening so blood stays red.
  lights          <name>_lights.webp is a transparent layer holding the lit windows and lanterns as
                  they look at midnight, with their bloom and the glow on the walls. lights.json
                  gives, per plate, the horizon row, the street lamps and one box per house front;
                  drawing the layer clipped to a box switches that house on (boxes never overlap and
                  the layer fades out inside each).
--samples DIR writes nothing but review material into DIR: a 3x3 sheet per plate (evening, morning,
day / overcast, midnight, midnight with one house lit / cold, fog, rain), the light layer and
lights.json. Cold, fog and rain are run-time overlays in the game; here they are imitated with the
same primitives a Canvas has (see cold(), fog(), rain()). Needs numpy, scipy and Pillow.
"""
import json
import sys
from pathlib import Path
import numpy as np
from PIL import Image, ImageDraw, ImageFont
from scipy import ndimage as ndi

ROOT = Path(__file__).resolve().parent.parent
SOURCES = [ROOT / "art/streets", ROOT / "art/streets_ransacked", ROOT / "art/streets_bloody"]
OUT = ROOT / "app/src/main/assets/streets"
QUALITY = 80

# name: (saturation, rgb scale, rgb offset, sky top, sky horizon, cloud tint per unit of texture)
TOD = {
    "morning":  (0.80, (1.30, 1.44, 1.30), (10, 8, 12),  (126, 158, 208), (246, 208, 172), (20, 17, 13)),
    "day":      (1.05, (1.50, 1.74, 1.42), (4, 4, 4),    (62, 128, 220),  (170, 206, 240), (30, 26, 16)),
    "overcast": (0.72, (1.20, 1.42, 1.24), (24, 24, 28), (150, 157, 168), (186, 190, 194), (9, 9, 9)),
    "midnight": (0.75, (0.36, 0.45, 0.64), (0, 0, 2),    (5, 7, 18),      (17, 21, 40),    (3, 3, 5)),
}
GLASS = {"morning": (74, 82, 96), "day": (72, 90, 114), "overcast": (82, 88, 98), "midnight": (15, 18, 29)}   # an unlit pane
LENS = {"morning": (150, 152, 156), "day": (176, 180, 184), "overcast": (158, 160, 164)}   # a street lamp that is off
WARM = np.array((1.0, 0.72, 0.34))       # colour of the lantern / window light
HOT = np.array((255.0, 228.0, 156.0))    # a street-lamp lens that is on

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
    # grow down into the pink glow on the horizon: whatever continues the colour of the sky it touches.
    # White gable trim is the same pink, so the growth must really touch (the dark roof edge between
    # trim and sky stops it); a patch that touches nothing counts only as a gap among tree foliage.
    limit = np.nonzero(m.any(1))[0].max() + 90
    foliage = ndi.uniform_filter(((g > b + 2) & (l < 110)).astype(float), 15)
    for _ in range(14):
        wgt = ndi.gaussian_filter(m.astype(float), 7)
        ext = np.stack([ndi.gaussian_filter(f[..., c] * m, 7) for c in range(3)], -1) / np.maximum(wgt, 1e-3)[..., None]
        add = (np.abs(f - ext).sum(-1) < 24) & (wgt > 0.04) & ~m
        add[limit:] = False
        add = ndi.binary_opening(add, iterations=1)
        touch = ndi.binary_propagation(m, mask=m | ndi.binary_erosion(add, iterations=1)) & ~m
        touch = ndi.binary_dilation(touch, iterations=2) & add
        add = touch | (add & (foliage > 0.45))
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

def lamp_heads(f, sky_hard):
    """(mask of street-lamp lenses, [(x, y, ground y under it)]). A head is a small block standing in
    the sky on a thin pole (lit or not), or, far off, just a warm speck against the sky."""
    h, w = sky_hard.shape
    heads = np.zeros((h, w), bool); lamp_list = []
    if not sky_hard.any(): return heads, lamp_list
    r, g, b = f[..., 0], f[..., 1], f[..., 2]; l = lum(f)
    horizon = np.nonzero(sky_hard.any(1))[0].max()
    warm = (r - b > 24) & (l > 115) & (g > 0.70 * r) & ~sky_hard
    block = ndi.binary_opening(~sky_hard, structure=np.ones((5, 11), bool))       # poles and arms are thinner
    speck = ndi.binary_opening(warm & ndi.binary_dilation(sky_hard, iterations=14), iterations=1)
    lab, n = ndi.label(block | speck)
    for i, sl in enumerate(ndi.find_objects(lab), 1):
        m = lab[sl] == i; area = m.sum()
        hh, ww = sl[0].stop - sl[0].start, sl[1].stop - sl[1].start
        if not 8 <= area <= 2600 or ww < 1.3 * hh or sl[0].stop > horizon - 30: continue
        y0, y1 = max(sl[0].start - 13, 0), min(sl[0].stop + 13, h); x0, x1 = max(sl[1].start - 13, 0), min(sl[1].stop + 13, w)
        blob = lab[y0:y1, x0:x1] == i
        ring = ndi.binary_dilation(blob, iterations=12) & ~ndi.binary_dilation(blob, iterations=4)
        if sky_hard[y0:y1, x0:x1][ring].mean() < 0.55: continue
        lens = blob & warm[y0:y1, x0:x1]
        if lens.sum() < 8:      # unlit: the lens is the underside of the block
            yy = np.nonzero(blob)[0]
            lens = blob & (np.arange(y1 - y0)[:, None] >= np.percentile(yy, 55)) & ndi.binary_erosion(blob, iterations=1, border_value=1)
            if lens.sum() < 6: lens = blob
        ys, xs = np.nonzero(lens); y = y0 + ys.mean(); x = x0 + xs.mean()
        heads[y0:y1, x0:x1] |= lens
        foot = pole_foot(f, sky_hard, x, y, horizon)
        lamp_list.append((float(x), float(y), float(foot if foot else min(horizon + 0.5 * (horizon - y), h - 1))))
    return heads, lamp_list

def house_lights(f, sky_hard, heads):
    """Hard mask of the lit panes and lanterns."""
    h, w = sky_hard.shape
    r, g, b = f[..., 0], f[..., 1], f[..., 2]; l = lum(f); rb = r - b
    ratio = g / np.maximum(r, 1)
    # yellow panes, and the more orange ones behind a blind; tail-lights are duller and redder than either
    strict = (((r > 185) & (rb > 45) & (ratio > 0.74)) | ((r > 158) & (rb > 62) & (ratio > 0.60))) & (ratio < 0.97)
    strict &= ~sky_hard & ~ndi.binary_dilation(heads, iterations=6)
    strict = ndi.binary_opening(strict, iterations=1)
    loose = (rb > 40) & (l > 76) & (ratio > 0.60) & (ratio < 0.97) & ~sky_hard
    core = strict.copy()
    lab, n = ndi.label(ndi.binary_closing(strict, iterations=3))
    for i, sl in enumerate(ndi.find_objects(lab), 1):
        seed = (lab[sl] == i) & strict[sl]; area = seed.sum()
        if area < 8: core[sl] &= ~seed; continue           # a single speck is a highlight, not a light
        if area < 220: continue
        # a pane is warm all over but bright only where the lamp inside is: follow the warmth out from
        # the bright part, but not onto the wall beside it, which is lit too and far dimmer
        y0, y1 = max(sl[0].start - 45, 0), min(sl[0].stop + 45, h); x0, x1 = max(sl[1].start - 45, 0), min(sl[1].stop + 45, w)
        win = (slice(y0, y1), slice(x0, x1))
        s = np.zeros((y1 - y0, x1 - x0), bool); s[sl[0].start - y0:sl[0].stop - y0, sl[1].start - x0:sl[1].stop - x0] = seed
        grown = ndi.binary_propagation(s, mask=s | (loose[win] & (l[win] > 0.5 * np.median(l[sl][seed]))))
        core[win] |= ndi.binary_opening(grown, iterations=1) | s
    # the other sash: a double-hung window with a curtain over one half shows that half only faintly
    # warm. It is the block of the same size straight above or below, warmer than what is beside it
    # (shutters or wall) and than what lies beyond it (wall again).
    lab, n = ndi.label(ndi.binary_closing(core, iterations=4))
    extra = np.zeros((h, w), bool)
    for i, sl in enumerate(ndi.find_objects(lab), 1):
        if ((lab[sl] == i) & core[sl]).sum() < 220: continue
        y0, y1, x0, x1 = sl[0].start, sl[0].stop, sl[1].start, sl[1].stop; hh, ww = y1 - y0, x1 - x0
        gap = int(0.04 * hh) + 2
        for a0, a1, c0, c1 in ((y1 + gap, y1 + gap + hh, y1 + gap + int(1.3 * hh), y1 + gap + int(1.7 * hh)),
                               (y0 - gap - hh, y0 - gap, y0 - gap - int(1.7 * hh), y0 - gap - int(1.3 * hh))):
            if a0 < 0 or a1 > h or c0 < 0 or c1 > h: continue
            t = (slice(a0, a1), slice(x0, x1))
            if core[t].mean() > 0.4: continue
            side = np.concatenate([rb[a0:a1, max(x0 - ww // 2, 0):max(x0 - ww // 10, 1)].ravel(), rb[a0:a1, min(x1 + ww // 10, w - 1):min(x1 + ww // 2, w)].ravel()])
            med = np.median(rb[t])
            if med < 12 or np.median(l[t]) < 85 or med - np.median(side) < 9 or med - np.median(rb[c0:c1, x0:x1]) < 7: continue
            extra[t] |= ndi.binary_opening((rb[t] > max(10, med - 12)) & (l[t] > 80) & ~sky_hard[t], iterations=1)
    return core | extra

def glow(f, core, sky_hard):
    """(reach of each light over the walls around it 0..1, how much warm light each pixel carries,
    mask of the lights small enough to be lanterns). The second is worked out from colour: next to a
    lantern the wall is redder than the same wall further off, and the lantern light that explains the
    difference is what day and morning remove; the lantern itself goes the same way and is left grey."""
    h, w = core.shape
    field = np.zeros((h, w)); amount = np.zeros((h, w)); lanterns = np.zeros((h, w), bool)
    q = f[..., 0] / np.maximum(f[..., 2], 1)
    lab, n = ndi.label(ndi.binary_closing(core, iterations=4))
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
        lanterns[win] |= sub
        free = (~core[win] | sub) & ~sky_hard[win]
        far = free & (d > 3.2 * reach) & (d < 5 * reach)
        if far.sum() < 50: continue
        k = np.clip(q[win] / np.percentile(q[win][far], 40), 1, 2.5)
        s = np.clip((k - 1) / (1 - 0.34 * k), 0, 5) * smooth(d, 4.2 * reach, 2.2 * reach) * free
        amount[win] = np.maximum(amount[win], ndi.gaussian_filter(s, 1.2))
    return field, amount, lanterns

def groups(core, shape):
    """One box per house front [x0, y0, x1, y1]: lights closer together than about their own size
    are one group. Boxes take in the bloom and never overlap one another."""
    h, w = shape
    lab, n = ndi.label(ndi.binary_closing(core, iterations=4))
    tight = [[sl[1].start, sl[0].start, sl[1].stop, sl[0].stop] for sl in ndi.find_objects(lab)]
    def gap(a, b): return max(a[0] - b[2], b[0] - a[2], a[1] - b[3], b[1] - a[3], 0)
    merged = True
    while merged:
        merged = False
        for i in range(len(tight)):
            for j in range(i + 1, len(tight)):
                a, b = tight[i], tight[j]
                reach = 0.9 * max(min(a[2] - a[0], a[3] - a[1]), min(b[2] - b[0], b[3] - b[1])) + 10
                if gap(a, b) < min(reach, 120):
                    tight[i] = [min(a[0], b[0]), min(a[1], b[1]), max(a[2], b[2]), max(a[3], b[3])]; del tight[j]; merged = True; break
            if merged: break
    boxes = []
    for i, a in enumerate(tight):
        room = min([gap(a, b) // 2 for j, b in enumerate(tight) if j != i] + [40])
        m = max(int(room), 2)
        boxes.append([max(a[0] - m, 0), max(a[1] - m, 0), min(a[2] + m, w), min(a[3] + m, h)])
    return sorted(boxes)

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

def analyse(f):
    sky = sky_mask(f)
    heads, lamp_list = lamp_heads(f, sky[1])
    core = house_lights(f, sky[1], heads)
    field, amount, lanterns = glow(f, core, sky[1])
    panes = np.clip(ndi.gaussian_filter((core & ~lanterns).astype(float), 0.7) * 1.3, 0, 1)
    horizon = int(np.nonzero(sky[1].any(1))[0].max()) if sky[1].any() else int(0.4 * f.shape[0])
    return {"sky": sky, "heads": heads, "lamps": lamp_list, "core": core, "panes": panes, "lanterns": lanterns,
            "field": field, "amount": amount, "boxes": groups(core, core.shape), "horizon": horizon}

def grade(f, name, an, seed=0, lit=False):
    """The plate at one time of day (float RGB, unclipped). Midnight has every house dark; lit=True gives
    midnight with every house light on, which is only used to cut the light layer."""
    alpha, hard, ext = an["sky"]
    heads, core, panes, field, amount = an["heads"], an["core"], an["panes"], an["field"], an["amount"]
    sat, sc, off, top, hor, tint = TOD[name]
    h, w = f.shape[:2]
    def lin(x):
        l = (0.213 * x[..., 0] + 0.715 * x[..., 1] + 0.072 * x[..., 2])[..., None]
        return (l + (x - l) * sat) * np.array(sc) + np.array(off)
    l = lum(f)
    if lit:
        graded = lin(f) * (1 + 1.5 * field[..., None] * WARM * np.array((1.9, 1.5, 0.9)))
    else:
        # lights off: the lantern glow is divided out of the walls, the faint spill round windows too
        k = (amount + 0.35 * field * (amount == 0))[..., None] * WARM
        graded = lin(f / (1 + k))
        # panes become dull glass that keeps the shading of blinds and curtains
        ref = np.percentile(l[core], 60) if core.any() else 200.0
        shade = np.clip(l / ref, 0.45, 1.15)[..., None]
        graded = graded * (1 - panes[..., None]) + np.array(GLASS[name]) * (0.50 + 0.80 * shade) * panes[..., None]
        if name != "midnight":      # a lamp lens goes pale grey
            hl = np.clip(l / max(np.percentile(l[heads], 60), 1.0), 0.6, 1.15)[..., None] if heads.any() else 1.0
            graded = np.where(heads[..., None], np.array(LENS[name]) * (0.70 + 0.35 * hl), graded)
    if name == "midnight":
        # blood would go black under the blue grade: it keeps its red, only darker
        red = (smooth(f[..., 0] / np.maximum(f[..., 1], 1), 1.5, 2.1) * smooth(f[..., 0], 40, 60))[..., None]
        graded = graded * (1 - red) + (f * np.array((0.82, 0.50, 0.55))) * red
    if hard.any():
        graded = graded + alpha[..., None] * (sky_paint(f, hard, name, seed) - lin(ext))
    if lit:
        s = np.clip(ndi.gaussian_filter(core.astype(float), 0.7) * 1.3, 0, 1)[..., None]
        graded = graded * (1 - s) + np.clip(f * np.array((1.06, 1.03, 0.96)) + 8, 0, 255) * s
        bloom = ndi.gaussian_filter(s[..., 0], 4) * 0.22 + ndi.gaussian_filter(s[..., 0], 14) * 0.30
        graded = graded + bloom[..., None] * np.array((255.0, 190.0, 105.0)) * (1 - s)
    if name == "midnight":      # the street lamps: lens, bloom and the pool on the ground under each
        yy, xx = np.mgrid[0:h, 0:w]
        pools = np.zeros((h, w))
        for x, y, gy in an["lamps"]:
            tall = gy - y
            rx, ry = 0.60 * tall + 24, 0.13 * tall + 7
            pools = np.maximum(pools, np.exp(-(((xx - x) / rx) ** 2 + ((yy - gy) / ry) ** 2)) * smooth(yy, gy - 2.6 * ry, gy - 1.6 * ry))
        pools *= 1 - alpha
        graded = graded * (1 + 2.2 * pools[..., None] * WARM * np.array((1.9, 1.5, 0.9))) + pools[..., None] * np.array((20.0, 13.0, 3.0))
        hs = ndi.gaussian_filter(heads.astype(float), 0.6)[..., None]
        graded = graded * (1 - hs) + HOT * hs
        bloom = ndi.gaussian_filter(heads.astype(float), 5) * 0.9 + ndi.gaussian_filter(heads.astype(float), 22) * 1.8
        graded = graded + np.clip(bloom, 0, 0.8)[..., None] * np.array((255.0, 190.0, 105.0)) * (1 - hs)
    return graded

def light_layer(dark, lit, boxes):
    """RGBA layer that turns the dark midnight plate into the lit one when drawn over it; it is empty
    outside the boxes and fades to nothing just inside their edges, so a box can be drawn on its own."""
    h, w = dark.shape[:2]
    d, l = np.clip(dark, 0, 255), np.clip(lit, 0, 255)
    need = np.max(np.maximum(l - d, 0) / np.maximum(255 - d, 1), -1)
    a = np.clip(need * 1.6 + (np.abs(l - d).max(-1) > 1.5) * 0.06, 0, 1)
    window = np.zeros((h, w))
    for x0, y0, x1, y1 in boxes:
        yy, xx = np.mgrid[y0:y1, x0:x1]
        edge = np.minimum(np.minimum(xx - x0, x1 - 1 - xx), np.minimum(yy - y0, y1 - 1 - yy))
        window[y0:y1, x0:x1] = smooth(edge, 0, min(10, (x1 - x0) / 4, (y1 - y0) / 4))
    a = a * window
    a = np.where(a < 0.02, 0, a)
    rgb = np.clip(d + (l - d) / np.maximum(a, 1e-3)[..., None], 0, 255) * (a > 0)[..., None]
    return np.dstack([rgb, a * 255]).astype(np.uint8)

def over(base, layer, box=None):
    out = base.astype(float); a = layer[..., 3:4].astype(float) / 255
    if box:
        clip = np.zeros(a.shape); clip[box[1]:box[3], box[0]:box[2]] = 1; a = a * clip
    return (out * (1 - a) + layer[..., :3] * a).astype(np.uint8)

# ---- run-time weather, imitated with what an Android Canvas has: a ColorMatrix on the plate, a flat
# ---- colour, a vertical LinearGradient, and lines. Positions are fractions of the plate height and
# ---- hz is the plate's horizon (lights.json), so the same numbers serve every plate.

def color_matrix(a, sat, scale, offset=(0, 0, 0)):
    f = a.astype(float); l = (0.213 * f[..., 0] + 0.715 * f[..., 1] + 0.072 * f[..., 2])[..., None]
    return np.clip((l + (f - l) * sat) * np.array(scale) + np.array(offset), 0, 255)

def vgradient(f, colour, stops):
    """Draws a vertical gradient of one colour over f; stops are (y fraction, alpha)."""
    h = f.shape[0]; ys = np.arange(h) / (h - 1)
    a = np.interp(ys, [s[0] for s in stops], [s[1] for s in stops])[:, None, None]
    return f * (1 - a) + np.array(colour, float) * a

def cold(a, hz):
    f = color_matrix(a, 0.55, (0.95, 1.00, 1.07), (8, 10, 14))
    return vgradient(f, (226, 236, 248), [(0, 0.30), (hz, 0.52), (min(hz + 0.12, 0.98), 0.34), (1, 0.10)])

def fog(a, hz):
    f = color_matrix(a, 0.60, (1, 1, 1))
    return vgradient(f, (199, 203, 207), [(0, 0.84), (hz, 0.93), (min(hz + 0.07, 0.97), 0.80), (min(hz + 0.22, 0.98), 0.50), (1, 0.16)])

def rain(a, hz, seed=0):
    f = color_matrix(a, 0.80, (0.74, 0.80, 0.92))
    f = f * (1 - 0.20) + np.array((58.0, 72.0, 98.0)) * 0.20
    f = vgradient(f, (150, 160, 176), [(0, 0.18), (hz, 0.40), (min(hz + 0.25, 0.98), 0.10), (1, 0.0)])
    h, w = f.shape[:2]
    layer = Image.new("RGBA", (w, h), (0, 0, 0, 0)); d = ImageDraw.Draw(layer)
    rng = np.random.default_rng(seed)
    for _ in range(1100):
        x, y = rng.uniform(-60, w), rng.uniform(-60, h); n = rng.uniform(22, 60)
        d.line([(x, y), (x + 0.21 * n, y + n)], fill=(205, 218, 236, int(rng.uniform(40, 105))), width=2 if n > 46 else 1)
    la = np.array(layer).astype(float); al = la[..., 3:4] / 255
    return f * (1 - al) + la[..., :3] * al

def frost(f_day, f, an):
    """Day plate with a light frost on grass, shrubs and roofs (baked: it needs to know where they are)."""
    alpha, hard, _ = an["sky"]
    r, g, b = f[..., 0], f[..., 1], f[..., 2]; l = lum(f); ratio = g / np.maximum(r, 1)
    grass = (r - b > 24) & (ratio > 0.62) & (ratio < 0.95) & (l > 38) & (l < 125) & ~an["core"] & ~hard
    grass = ndi.binary_opening(grass, iterations=2)
    roof = (b - g > 8) & (l < 72) & (l > 30) & ~hard
    roof[an["horizon"] + 20:] = False
    roof = ndi.binary_opening(roof, iterations=6)
    lab, n = ndi.label(roof)
    if n: roof = np.isin(lab, 1 + np.nonzero(ndi.sum(roof, lab, range(1, n + 1)) > 2500)[0])
    fine = l - ndi.gaussian_filter(l, 3)
    rng = np.random.default_rng(5)
    speck = np.kron(rng.random((f.shape[0] // 2 + 1, f.shape[1] // 2 + 1)), np.ones((2, 2)))[:f.shape[0], :f.shape[1]]
    amt = ndi.gaussian_filter(grass.astype(float), 1) * (0.16 + 0.30 * smooth(fine, -3, 5) + 0.22 * (speck > 0.72))
    amt = np.maximum(amt, ndi.gaussian_filter(roof.astype(float), 1.5) * (0.20 + 0.22 * smooth(fine, -2, 4) + 0.18 * (speck > 0.6)))
    return f_day * (1 - amt[..., None]) + np.array((214.0, 224.0, 236.0)) * amt[..., None]

# ---- output

def u8(x): return np.clip(x, 0, 255).astype(np.uint8)

def sheet(cells, cw=600):
    font = ImageFont.load_default(size=15)
    ch = cw * 3 // 4
    sh = Image.new("RGB", (cw * 3, ch * 3))
    for i, (label, im) in enumerate(cells):
        x, y = (i % 3) * cw, (i // 3) * ch
        sh.paste(Image.fromarray(u8(im)).resize((cw, ch), Image.LANCZOS), (x, y))
        d = ImageDraw.Draw(sh); tw = d.textlength(label, font=font)
        d.rectangle([x + 4, y + 4, x + 12 + tw, y + 25], fill=(0, 0, 0)); d.text((x + 8, y + 6), label, fill=(255, 255, 255), font=font)
    return sh

def main(argv):
    def opt(name): return argv[argv.index(name) + 1] if name in argv else None
    only, samples = opt("--only"), opt("--samples")
    out = Path(samples or opt("--out") or OUT); out.mkdir(parents=True, exist_ok=True)
    only = only.split(",") if only else None
    index, total = {}, 0
    for p in sorted(q for s in SOURCES for q in s.glob("street_*.png")):
        if only and p.stem not in only: continue
        a = np.array(Image.open(p).convert("RGB")); f = a.astype(float)
        an = analyse(f); seed = sum(map(ord, p.stem)); hz = an["horizon"] / a.shape[0]
        imgs = {name: u8(grade(f, name, an, seed)) for name in TOD}
        layer = light_layer(imgs["midnight"].astype(float), grade(f, "midnight", an, seed, lit=True), an["boxes"])
        index[p.stem] = {"size": [a.shape[1], a.shape[0]], "horizon": an["horizon"],
                         "lamps": [[round(x), round(y), round(gy)] for x, y, gy in an["lamps"]], "houses": an["boxes"]}
        Image.fromarray(layer).save(out / f"{p.stem}_lights.webp", quality=QUALITY, method=6, exact=False)
        total += (out / f"{p.stem}_lights.webp").stat().st_size
        if samples:
            one = max(an["boxes"], key=lambda bx: int(an["core"][bx[1]:bx[3], bx[0]:bx[2]].sum())) if an["boxes"] else None
            cells = [("evening", a), ("morning", imgs["morning"]), ("day", imgs["day"]),
                     ("overcast", imgs["overcast"]), ("midnight (dark)", imgs["midnight"]),
                     ("midnight (one house lit)", over(imgs["midnight"], layer, one) if one else imgs["midnight"]),
                     ("cold", cold(u8(frost(imgs["day"].astype(float), f, an)), hz)), ("fog", fog(imgs["overcast"], hz)),
                     ("rain", rain(imgs["overcast"], hz, seed))]
            sheet(cells).save(out / f"{p.stem}.png")
        else:
            for name, im in [("evening", a)] + list(imgs.items()):
                dst = out / (p.stem + ("" if name == "evening" else "_" + name) + ".webp")
                Image.fromarray(im).save(dst, quality=QUALITY, method=6); total += dst.stat().st_size
        print(f"{p.stem}: sky {an['sky'][1].mean():.1%}, houses {len(an['boxes'])}, street lamps {len(an['lamps'])}", flush=True)
    name = "lights.json" if not only else f"lights_{'_'.join(only)}.json"
    (out / name).write_text(json.dumps(index, separators=(",", ":")).replace('},"', '},\n"') + "\n")
    print(f"{total / 1e6:.2f} MB written to {out}")

if __name__ == "__main__":
    main(sys.argv[1:])
