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
HORIZON = 0.457                          # the eye-level line of every plate, as a fraction of its height (the tree line hides it)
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
    # trim and sky stops it); a patch that touches nothing counts only away from roofs, among the trees.
    limit = np.nonzero(m.any(1))[0].max() + 90
    roofs = ndi.uniform_filter(((b - g > 4) & (l < 78)).astype(float), 15)
    near_roof = ndi.uniform_filter(((b - g > 4) & (l < 78)).astype(float), 41)
    for _ in range(14):
        wgt = ndi.gaussian_filter(m.astype(float), 7)
        ext = np.stack([ndi.gaussian_filter(f[..., c] * m, 7) for c in range(3)], -1) / np.maximum(wgt, 1e-3)[..., None]
        add = (np.abs(f - ext).sum(-1) < 24) & (wgt > 0.04) & ~m
        add[limit:] = False
        add = ndi.binary_opening(add, iterations=1)
        touch = ndi.binary_propagation(m, mask=m | ndi.binary_erosion(add, iterations=1)) & ~m
        touch = ndi.binary_dilation(touch, iterations=2) & add
        add = touch | (add & (roofs < 0.2))
        # a strip too thin to be open sky, beside a roof, is the trim itself however it was reached
        wide = ndi.binary_dilation(ndi.binary_opening(m | add, iterations=12), iterations=14)
        add &= wide | (near_roof < 0.05)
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

def lamp_heads(f, sky_hard):
    """(mask of street-lamp lenses, [(x, y, ground y under it)]). A lens is a warm bright patch standing
    in the sky; a lamp drawn unlit is a small block in the sky at the end of an arm, off its pole. One
    head per pole: the lit one if there is one, else the block furthest out along the arm."""
    h, w = sky_hard.shape
    heads = np.zeros((h, w), bool); lamp_list = []
    if not sky_hard.any(): return heads, lamp_list
    r, g, b = f[..., 0], f[..., 1], f[..., 2]; l = lum(f)
    horizon = np.nonzero(sky_hard.any(1))[0].max()
    warm = (r - b > 24) & (l > 115) & (g > 0.70 * r) & ~sky_hard
    block = ndi.binary_opening(~sky_hard, structure=np.ones((5, 11), bool))       # poles and arms are thinner
    found = []      # (lit, x, y, pole x or None, window, lens mask)
    for lit, cand in ((True, ndi.binary_opening(warm, iterations=1)), (False, block)):
        lab, n = ndi.label(cand)
        for i, sl in enumerate(ndi.find_objects(lab), 1):
            hh, ww = sl[0].stop - sl[0].start, sl[1].stop - sl[1].start
            if sl[0].stop > horizon - 12 or ww > 260 or hh > 90: continue
            y0, y1 = max(sl[0].start - 15, 0), min(sl[0].stop + 15, h); x0, x1 = max(sl[1].start - 15, 0), min(sl[1].stop + 15, w)
            blob = lab[y0:y1, x0:x1] == i; area = blob.sum()
            if not (6 if lit else 30) <= area <= 9000 or ww < (1.0 if lit else 1.3) * hh: continue
            ring = ndi.binary_dilation(blob, iterations=14) & ~ndi.binary_dilation(blob, iterations=4)
            if sky_hard[y0:y1, x0:x1][ring].mean() < (0.42 if lit else 0.55): continue
            if lit: lens = blob
            else:       # the lens is the underside of the block
                yy = np.nonzero(blob)[0]
                lens = blob & (np.arange(y1 - y0)[:, None] >= np.percentile(yy, 55)) & ndi.binary_erosion(blob, iterations=1, border_value=1)
                if lens.sum() < 6: lens = blob
            ys, xs = np.nonzero(lens); y = y0 + ys.mean(); x = x0 + xs.mean()
            found.append([lit, x, y, pole_x(sky_hard, x, y, horizon), (slice(y0, y1), slice(x0, x1)), lens])
    used = [False] * len(found)
    for i, a in enumerate(found):
        if used[i]: continue
        group = [j for j, c in enumerate(found) if not used[j] and abs(c[1] - a[1]) < 110 and abs(c[2] - a[2]) < 0.45 * (horizon - min(c[2], a[2])) + 12]
        for j in group: used[j] = True
        lit = [j for j in group if found[j][0]]
        if lit: best = min(lit, key=lambda j: found[j][2])
        else:
            off = lambda j: abs(found[j][1] - found[j][3]) if found[j][3] is not None else -1
            best = max(group, key=off)
            if off(best) < 9: continue           # every block sits on the pole: collars and caps, no head
        _, x, y, px, win, lens = found[best]
        heads[win] |= lens
        # the foot of a pole of ordinary height, seen from eye height, lies this far under the true horizon
        lamp_list.append((float(x), float(y), float(min(HORIZON * h + 0.35 * (HORIZON * h - y), h - 1))))
    return heads, lamp_list

def pole_x(sky_hard, x, y, horizon):
    """Column of the pole under the lamp head at (x, y): the thin column of not-sky below it, or None."""
    h, w = sky_hard.shape
    y0, y1 = int(y) + 12, int(horizon) - 8
    if y1 - y0 < 12: return None
    x0, x1 = max(int(x) - 100, 8), min(int(x) + 100, w - 8)
    thin = ~sky_hard[y0:y1, x0:x1] & sky_hard[y0:y1, x0 - 8:x1 - 8] & sky_hard[y0:y1, x0 + 8:x1 + 8]
    count = thin.sum(0)
    if count.max() < 0.4 * (y1 - y0): return None
    return x0 + float(np.median(np.nonzero(count >= 0.8 * count.max())[0]))

def house_lights(f, sky_hard, heads):
    """Hard mask of the lit panes and lanterns."""
    h, w = sky_hard.shape
    r, g, b = f[..., 0], f[..., 1], f[..., 2]; l = lum(f); rb = r - b
    ratio = g / np.maximum(r, 1)
    # yellow panes, and the more orange ones behind a blind; tail-lights are duller and redder than either
    strict = (((r > 185) & (rb > 45) & (ratio > 0.74)) | ((r > 158) & (rb > 62) & (ratio > 0.60))) & (ratio < 0.97)
    strict &= ~sky_hard & ~ndi.binary_dilation(heads, iterations=6)
    strict = ndi.binary_opening(strict, iterations=1)
    white = (l > 215) & (rb > 6) & ~sky_hard & ~ndi.binary_dilation(heads, iterations=6)      # the blown-out glass of a lantern
    strict |= ndi.binary_propagation(ndi.binary_dilation(strict, iterations=3) & white, mask=white & ndi.binary_dilation(strict, iterations=25))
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
    # a pane paler or dimmer than its neighbour (net curtain, lamp further off) is still plainly warm
    # and bright: a bright window takes in such glass next to it, across a glazing bar, out to about
    # its own size on each side. Siding and trim are greyer than this, grass and tail-lights darker.
    cand = (((l > 92) & (rb > 28) & (ratio > 0.6) & (ratio < 0.99)) | ((l > 185) & (rb > 12) & (g >= b))) & ~sky_hard
    cand &= ~ndi.binary_dilation(heads, iterations=6)
    cand = ndi.binary_opening(cand, iterations=1)
    windows = np.zeros((h, w), bool)
    # far down the street a lit window is a few dim pixels: any small sharp warm patch above the ground
    lab, n = ndi.label(cand & ~ndi.binary_dilation(core, iterations=6))
    for i, sl in enumerate(ndi.find_objects(lab), 1):
        m = lab[sl] == i; area = m.sum()
        if not 10 <= area <= 500 or sl[0].stop > HORIZON * h + 45 or np.median(l[sl][m]) < 112: continue
        if area > 0.45 * m.size and sharp(rb[sl], m): core[sl] |= m
    lab, n = ndi.label(ndi.binary_closing(core, iterations=3))
    for i, sl in enumerate(ndi.find_objects(lab), 1):
        seed = (lab[sl] == i) & core[sl]
        if seed.sum() < 8: continue
        box = [sl[0].start, sl[0].stop, sl[1].start, sl[1].stop]
        for _ in range(3):
            hh, ww = box[1] - box[0], box[3] - box[2]
            py, px = max(10, int(0.9 * hh)), max(10, int(0.9 * ww))
            y0, y1 = max(box[0] - py, 0), min(box[1] + py, h); x0, x1 = max(box[2] - px, 0), min(box[3] + px, w)
            win = (slice(y0, y1), slice(x0, x1))
            s = np.zeros((y1 - y0, x1 - x0), bool); s[sl[0].start - y0:sl[0].stop - y0, sl[1].start - x0:sl[1].stop - x0] = seed
            c = cand[win]
            grown = ndi.binary_propagation((ndi.binary_dilation(s, iterations=max(4, min(9, ww // 3))) & c) | s, mask=c | s)
            ys, xs = np.nonzero(grown)
            new = [y0 + ys.min(), y0 + ys.max() + 1, x0 + xs.min(), x0 + xs.max() + 1]
            if new == box: break
            box = new
        fill = grown.sum() / ((box[1] - box[0]) * (box[3] - box[2]))
        if fill > 0.5 and sharp(rb[win], grown) and not blown(l[win], grown) and grown.sum() < 40000:
            core[win] |= grown; windows[win] |= grown
    # the other sash: a window with a curtain over one half shows that half only faintly warm. It is
    # the block of the same size straight above, below or beside the bright one, warmer than what flanks
    # it (shutters or wall) and than what lies beyond it (wall again). Done twice, for a dim half and
    # then a dim row.
    for _ in range(2):
        lab, n = ndi.label(ndi.binary_closing(core, iterations=4))
        extra = np.zeros((h, w), bool)
        for i, sl in enumerate(ndi.find_objects(lab), 1):
            m = (lab[sl] == i) & core[sl]
            if m.sum() < 220 or not sharp(rb[sl], m) or blown(l[sl], m): continue
            for flip in (False, True):      # flip: work on the transposed plate, so "below" means "beside"
                RB, L, C, S, E = (x.T if flip else x for x in (rb, l, core, sky_hard, extra))
                (y0, y1), (x0, x1) = ((sl[1].start, sl[1].stop), (sl[0].start, sl[0].stop)) if flip else ((sl[0].start, sl[0].stop), (sl[1].start, sl[1].stop))
                hh, ww = y1 - y0, x1 - x0; gap = int(0.04 * hh) + 2; H = RB.shape[0]; W = RB.shape[1]
                for a0, a1, c0, c1 in ((y1 + gap, y1 + gap + hh, y1 + gap + int(1.3 * hh), y1 + gap + int(1.7 * hh)),
                                       (y0 - gap - hh, y0 - gap, y0 - gap - int(1.7 * hh), y0 - gap - int(1.3 * hh))):
                    if a0 < 0 or a1 > H or c0 < 0 or c1 > H: continue
                    t = (slice(a0, a1), slice(x0, x1))
                    if C[t].mean() > 0.4: continue
                    side = np.concatenate([RB[a0:a1, max(x0 - ww // 2, 0):max(x0 - ww // 10, 1)].ravel(), RB[a0:a1, min(x1 + ww // 10, W - 1):min(x1 + ww // 2, W)].ravel()])
                    med = np.median(RB[t])
                    if med < 12 or np.median(L[t]) < 85 or med - np.median(side) < 9 or med - np.median(RB[c0:c1, x0:x1]) < 7: continue
                    E[t] |= ndi.binary_opening((RB[t] > max(10, med - 12)) & (L[t] > 80) & ~S[t], iterations=1)
        core = core | extra; windows |= extra
    return core, windows

def blown(l, m):
    """Whether the patch has a small white-hot centre: the glass of a lantern in the wall it lights."""
    hot = (l > 228) & m
    return 6 <= hot.sum() < 0.3 * m.sum()

def sharp(rb, m):
    """Whether the warm patch m ends at a hard edge, as a pane does at its frame; a lantern with the wall
    it lights just fades away."""
    inner = m & ~ndi.binary_erosion(m, iterations=2)
    outer = ndi.binary_dilation(m, iterations=4) & ~ndi.binary_dilation(m, iterations=1)
    return outer.any() and np.median(rb[inner]) - np.median(rb[outer]) > 28

def glow(f, core, sky_hard, windows):
    """(reach of each light over the walls around it 0..1, how much warm light each pixel carries,
    mask of the lights small enough to be lanterns). The second is worked out from colour: next to a
    lantern the wall is redder than the same wall further off, and the lantern light that explains the
    difference is what day and morning remove; the lantern itself goes the same way and is left grey."""
    h, w = core.shape
    field = np.zeros((h, w)); amount = np.zeros((h, w)); lanterns = np.zeros((h, w), bool); bulbs = np.zeros((h, w), bool)
    q = f[..., 0] / np.maximum(f[..., 2], 1); rb = f[..., 0] - f[..., 2]
    lab, n = ndi.label(ndi.binary_closing(core, iterations=4))
    for i, sl in enumerate(ndi.find_objects(lab), 1):
        m = (lab[sl] == i) & core[sl]; area = m.sum()
        if area == 0: continue
        reach = np.clip(np.sqrt(area) * 1.6, 6, 30)   # px over which the glow dies off
        pad = int(reach * 5) + 2
        y0, y1 = max(sl[0].start - pad, 0), min(sl[0].stop + pad, h); x0, x1 = max(sl[1].start - pad, 0), min(sl[1].stop + pad, w)
        sub = np.zeros((y1 - y0, x1 - x0), bool)
        sub[sl[0].start - y0:sl[0].stop - y0, sl[1].start - x0:sl[1].stop - x0] = m
        d = ndi.distance_transform_edt(~sub)
        win = (slice(y0, y1), slice(x0, x1))
        lantern = (windows[win] & sub).sum() < 0.5 * area and (area >= 24 or blown(lum(f[win]), sub)) and (not sharp(rb[win], sub) or blown(lum(f[win]), sub))
        field[win] = np.maximum(field[win], (1.0 if lantern else 0.4) * np.exp(-d / reach))
        if not lantern: continue
        lanterns[win] |= sub
        bulbs[win] |= sub & (lum(f[win]) > max(175, 0.85 * lum(f[win])[sub].max()))
        free = (~core[win] | sub) & ~sky_hard[win]
        far = free & (d > 3.2 * reach) & (d < 5 * reach)
        if far.sum() < 50: continue
        k = np.clip(q[win] / np.percentile(q[win][far], 40), 1, 2.5)
        s = np.clip((k - 1) / (1 - 0.34 * k), 0, 5) * smooth(d, 4.2 * reach, 2.2 * reach) * free
        amount[win] = np.maximum(amount[win], ndi.gaussian_filter(s, 1.2))
    return field, amount, lanterns, bulbs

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
    core, windows = house_lights(f, sky[1], heads)
    field, amount, lanterns, bulbs = glow(f, core, sky[1], windows)
    panes = np.clip(ndi.gaussian_filter((core & ~lanterns).astype(float), 0.7) * 1.3, 0, 1)
    horizon = int(np.nonzero(sky[1].any(1))[0].max()) if sky[1].any() else int(0.4 * f.shape[0])
    an = {"sky": sky, "heads": heads, "lamps": lamp_list, "core": core, "panes": panes, "lanterns": lanterns, "bulbs": bulbs,
          "field": field, "amount": amount, "boxes": groups(core, core.shape), "horizon": horizon}
    an["sf"] = sf = surfaces(f, an)
    an["ground"] = ndi.gaussian_filter(ndi.binary_closing(sf["grass"] | sf["concrete"] | sf["asphalt"], iterations=4).astype(float), 2.5)
    return an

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
    halo = None
    if lit:
        graded = lin(f) * (1 + 1.5 * field[..., None] * WARM * np.array((1.9, 1.5, 0.9)))
    else:
        # lights off: the lantern glow is divided out of the walls, the faint spill round windows too
        k = (amount + 0.35 * field * (amount == 0))[..., None] * WARM
        off_plate = f / (1 + k)
        graded = lin(off_plate)
        # panes become dull glass that keeps the shading of blinds and curtains
        ref = np.percentile(l[core], 60) if core.any() else 200.0
        shade = np.clip(l / ref, 0.45, 1.15)[..., None]
        graded = graded * (1 - panes[..., None]) + np.array(GLASS[name]) * (0.50 + 0.80 * shade) * panes[..., None]
        dull = np.array(LENS.get(name, (40, 44, 56))) * 0.55          # the glass of a lantern that is off
        graded = np.where(an["bulbs"][..., None], dull * (0.8 + 0.3 * shade), graded)
        if name != "midnight":      # a lamp lens goes pale grey
            hl = np.clip(l / max(np.percentile(l[heads], 60), 1.0), 0.6, 1.15)[..., None] if heads.any() else 1.0
            graded = np.where(heads[..., None], np.array(LENS[name]) * (0.70 + 0.35 * hl), graded)
            # the housing round a lit lens is lit too, and the glow hangs in the sky under it
            near = ndi.binary_dilation(heads, iterations=11) & ~heads & ~hard & (f[..., 0] - f[..., 2] > 8) & (l > 80)
            if near.any():
                grey = lum(graded)[..., None] * np.array((0.62, 0.64, 0.68))
                graded = np.where(near[..., None], grey, graded)
                halo = np.zeros((h, w), bool)
                for k in range(1, 13): halo[k:] |= heads[:-k]
                halo &= near
    if name == "midnight":
        # blood would go black under the blue grade: it keeps its red, only darker
        src = f if lit else off_plate
        red = (smooth(src[..., 0] / np.maximum(src[..., 1], 1), 1.5, 2.1) * smooth(src[..., 0], 40, 60) * (1 - panes))[..., None]
        red = red * (1 - smooth(src[..., 0], 150, 190))[..., None]       # tail-lights and indicators are brighter than blood: they go dark
        graded = graded * (1 - red) + (src * np.array((0.82, 0.50, 0.55))) * red
    if hard.any():
        sp = sky_paint(f, hard, name, seed)
        graded = graded + alpha[..., None] * (sp - lin(ext))
        if halo is not None: graded = np.where(halo[..., None], sp, graded)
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
            rx, ry = 0.42 * tall + 6, 0.12 * tall + 2
            pools = np.maximum(pools, np.exp(-(((xx - x) / rx) ** 2 + ((yy - gy) / np.where(yy < gy, 0.5 * ry, ry)) ** 2)))
        pools *= an["ground"]              # light pools on the ground, not on the fence or wall behind it
        graded = graded * (1 + 1.25 * pools[..., None] * WARM * np.array((1.9, 1.5, 0.9))) + pools[..., None] * np.array((10.0, 6.5, 1.5))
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
    sf = an["sf"]; l = lum(f)
    fine = l - ndi.gaussian_filter(l, 3)
    rng = np.random.default_rng(5)
    speck = np.kron(rng.random((f.shape[0] // 2 + 1, f.shape[1] // 2 + 1)), np.ones((2, 2)))[:f.shape[0], :f.shape[1]]
    amt = sf["grass"] * (0.20 + 0.15 * (speck > 0.45) + 0.15 * (speck > 0.82)) * smooth(fine, -14, -4)
    amt = np.maximum(amt, sf["roof"] * (0.14 + 0.10 * (speck > 0.55)))
    return f_day * (1 - amt[..., None]) + np.array((214.0, 224.0, 236.0)) * amt[..., None]

# ---- snow. One layer per plate, painted in the evening plate's own light, so that the game can draw it
# ---- over any time of day through that time's colour matrix (lin() in grade()). Its alpha is 255 where
# ---- a light dusting already lies and 170 where only heavy snow does: remapping alpha picks the depth.

SNOW_LIT, SNOW_SHADE = np.array((178.0, 163.0, 194.0)), np.array((126.0, 117.0, 160.0))
FOCAL, EYE = 0.85, 2.0      # focal length as a fraction of the plate width, eye height in metres
# sample trails: plate -> (horizon row, [fresh trail, older trail]) as points on the ground in plate pixels
TRAILS = {
    "street_01": (490, [[(330, 1075), (420, 900), (300, 835), (40, 815)], [(600, 1040), (800, 770), (955, 615)]]),
    "street_05": (500, [[(655, 1070), (612, 800), (592, 665), (650, 565)], [(560, 770), (400, 690), (290, 640)]]),
    "street_09": (488, [[(765, 578), (792, 605), (800, 655), (760, 900), (700, 965), (500, 1012)], [(60, 990), (1400, 985)]]),
    "street_r02": (497, [[(905, 1020), (1150, 800), (1335, 640)], [(700, 935), (400, 700), (250, 592), (190, 548)]]),
    "street_r10": (503, [[(700, 1065), (720, 900), (560, 610), (330, 575), (290, 548)], [(150, 965), (1300, 965)]]),
    "street_b05": (500, [[(620, 1065), (650, 905), (760, 725), (812, 645)], [(335, 935), (255, 705), (232, 565)]]),
}

def surfaces(f, an):
    """Where snow can lie, as masks: grass (with shrubs), concrete, asphalt, roof, and the caps on top of
    things that stand on the ground (cars, fences, hydrants). Colour says what a pixel may be; position
    (below the horizon, reached from the frame's lower edge without crossing a hard edge) says whether a
    grey or pink pixel is ground or a wall, door or car."""
    alpha, hard, _ = an["sky"]
    h, w = hard.shape; hz = an["horizon"]
    r, g, b = f[..., 0], f[..., 1], f[..., 2]; l = lum(f); ratio = g / np.maximum(r, 1)
    below = np.zeros((h, w), bool); below[hz + 6:] = True
    lights = ndi.binary_dilation(an["core"], iterations=2)
    blood = ndi.binary_dilation((r > 1.5 * g) & (r > 40) & (r - b > 20) & (b < 0.75 * r) & (ratio < 0.6), iterations=1)
    grass = (r - b > 26) & (b < 0.64 * r) & (ratio > 0.58) & (ratio < 0.95) & (l > 30) & (l < 125) & below & ~lights & ~blood
    grass = ndi.binary_opening(grass, iterations=2)
    lab, n = ndi.label(grass)
    if n: grass = np.isin(lab, 1 + np.nonzero(ndi.sum(grass, lab, range(1, n + 1)) > 900)[0])
    paved = (l > 40) & (l < 150) & (b - g > -4) & (r - g > 6) & (r - b < 34) & below & ~grass & ~lights & ~blood
    edges = ndi.gaussian_gradient_magnitude(l, 1.0) > 9
    seed = np.zeros((h, w), bool); seed[-3:] = True
    lo = hz + int(0.3 * (h - hz)); seed[lo:, :3] = True; seed[lo:, -3:] = True
    seed |= ndi.binary_dilation(grass, iterations=5)
    open_ = paved & ~edges
    ground = ndi.binary_propagation(seed & open_, mask=open_)
    ground = ndi.binary_closing(ground, iterations=3) & paved
    ground = ndi.binary_opening(ground, iterations=2)
    asphalt = ground & (l < 78); concrete = ground & ~asphalt
    dark = (b - g > 6) & (l > 28) & (l < 74) & ~hard & ~ground
    dark[hz + 40:] = False
    dark = ndi.binary_opening(dark, iterations=5)
    trees = (g >= b + 3) & (l < 75) & ~hard
    trees[hz:] = False
    near = ndi.binary_dilation(hard | ndi.binary_opening(trees, iterations=2), iterations=9)
    lab, n = ndi.label(dark)
    roof = np.zeros((h, w), bool)
    for i, sl in enumerate(ndi.find_objects(lab), 1):
        m = lab[sl] == i
        if m.sum() > 1800 and near[sl][m].mean() > 0.03 and sl[0].start < hz: roof[sl] |= m
    roof = ndi.binary_dilation(roof, iterations=2) & ~hard & ~ground
    # caps: the top few rows of anything that has ground (or grass) right above it
    base = grass | ground
    solid = ~base & ~hard & ~roof & below & ~blood
    depth = np.clip((np.arange(h) - hz) / max(h - hz, 1), 0, 1)
    cap = np.zeros((h, w), bool)
    for k in range(1, 15):
        up = np.zeros((h, w), bool); up[k:] = base[:-k]
        cap |= solid & up & ((2 + 12 * depth) >= k)[:, None]
    cap = ndi.binary_opening(cap, structure=np.ones((1, 5), bool))
    return {"grass": grass, "concrete": concrete, "asphalt": asphalt, "roof": roof, "cap": cap, "blood": blood}

def snow_layer(f, an, sf):
    """RGBA snow in evening light; alpha 255 = lies after a dusting, 170 = only after heavy snow, 0 = bare."""
    h, w = f.shape[:2]; l = lum(f)
    rng = np.random.default_rng(11)
    cell = np.kron(rng.random((h // 2 + 1, w // 2 + 1)), np.ones((2, 2)))[:h, :w]           # 2 px grain, pixel-art edge
    patch = ndi.gaussian_filter(rng.random((h, w)), 14); patch = (patch - patch.min()) / (np.ptp(patch) + 1e-9)
    blot = ndi.gaussian_filter(rng.random((h, w)), (5, 30)); blot = (blot - blot.min()) / (np.ptp(blot) + 1e-9)   # slush lies in streaks along a road
    noise = 0.45 * cell + 0.55 * patch
    gl = np.median(l[sf["grass"]]) if sf["grass"].any() else 60.0
    tops = smooth(ndi.gaussian_filter(l, 2) / gl, 0.55, 0.9)         # the dark inside of a shrub holds no snow
    ys = np.arange(h)[:, None] * np.ones((1, w))
    ridge = np.zeros((h, w))
    lab, n = ndi.label(sf["roof"])
    for i, sl in enumerate(ndi.find_objects(lab), 1):                # a dusting lies on the upper part of a roof first
        ridge[sl] = np.where(lab[sl] == i, 1 - (ys[sl] - sl[0].start) / max(sl[0].stop - sl[0].start, 1), ridge[sl])
    dust = sf["grass"] * 0.50 * tops + sf["roof"] * (0.15 + 0.55 * ridge) + sf["concrete"] * 0.16 + sf["asphalt"] * 0.05 + sf["cap"] * 0.55
    heavy = sf["grass"] * (0.55 + 0.6 * tops) + sf["roof"] * 1.2 + sf["concrete"] * 1.05 + sf["asphalt"] * (0.25 + 0.75 * blot) + sf["cap"] * 1.2
    soft = lambda x: ndi.gaussian_filter(np.asarray(x, float), 1.2)
    d = soft(dust) > noise; hv = (soft(heavy) > 0.25 + 0.6 * noise) | d
    hv &= ~sf["blood"]; d &= ~sf["blood"]
    low = ndi.gaussian_filter(l, 6); ref = ndi.gaussian_filter(l, 60)
    shade = smooth(low / np.maximum(ref, 1), 0.70, 1.05)[..., None]            # what was dark stays a blue hollow
    rgb = SNOW_SHADE * (1 - shade) + SNOW_LIT * shade
    rgb = rgb + (0.30 * (l - ndi.gaussian_filter(l, 2)))[..., None] + ((cell - 0.5) * 7)[..., None]     # joints and kerbs show through
    a = np.where(d, 255, np.where(hv, 170, 0))
    return np.dstack([np.clip(rgb, 0, 255) * (a > 0)[..., None], a]).astype(np.uint8)

def ground_point(x, y, hz, w):
    """Plate pixel on the ground -> metres (sideways, ahead) from the camera, for a level camera."""
    z = FOCAL * w * EYE / max(y - hz, 1e-3)
    return (x - w / 2) * z / (FOCAL * w), z

def plate_point(X, Z, hz, w):
    return w / 2 + FOCAL * w * X / Z, hz + FOCAL * w * EYE / Z

def footprints(shape, hz, trail, alpha=215, stride=0.68, shrink=1.0, seed=0):
    """RGBA layer of boot prints along a trail given in plate pixels: one print every `stride` metres on
    the ground plane, left and right of the line in turn, each a sole and a heel seen in perspective."""
    h, w = shape
    layer = Image.new("RGBA", (w, h), (0, 0, 0, 0)); d = ImageDraw.Draw(layer)
    pts = np.array([ground_point(x, y, hz, w) for x, y in trail])
    seg = np.linalg.norm(np.diff(pts, axis=0), axis=1); total = seg.sum()
    rng = np.random.default_rng(seed)
    for i, dist in enumerate(np.arange(0.2, total, stride)):
        j = min(np.searchsorted(np.cumsum(seg), dist), len(seg) - 1)
        t = (dist - (np.cumsum(seg)[j] - seg[j])) / seg[j]
        p = pts[j] + (pts[j + 1] - pts[j]) * t
        fwd = (pts[j + 1] - pts[j]) / seg[j]; side = np.array((fwd[1], -fwd[0]))
        c = p + side * (0.11 if i % 2 else -0.11) + rng.normal(0, 0.015, 2)
        for along, length, width in ((0.055, 0.17 * shrink, 0.105 * shrink), (-0.095, 0.085 * shrink, 0.085 * shrink)):
            ang = np.linspace(0, 2 * np.pi, 14, endpoint=False)
            ring = c + fwd * along + np.outer(np.cos(ang) * length / 2, fwd) + np.outer(np.sin(ang) * width / 2, side)
            if (ring[:, 1] < 0.8).any(): continue
            poly = [plate_point(X, Z, hz, w) for X, Z in ring]
            d.polygon(poly, fill=(96, 90, 134, alpha))
            lowest = max(poly, key=lambda q: q[1])               # a lit lip on the near edge of the hollow
            d.line([(lowest[0] - 2, lowest[1] + 1), (lowest[0] + 2, lowest[1] + 1)], fill=(200, 188, 214, alpha))
    return np.array(layer)

def flakes(shape, n, sizes, drift, seed):
    """RGBA layer of falling snow; sizes is a list of (pixels, share): small flakes are the far ones."""
    h, w = shape
    layer = Image.new("RGBA", (w, h), (0, 0, 0, 0)); d = ImageDraw.Draw(layer)
    rng = np.random.default_rng(seed)
    for size, share in sizes:
        for _ in range(int(n * share)):
            x, y = rng.uniform(0, w), rng.uniform(0, h); a = int(rng.uniform(150, 245))
            d.rectangle([x, y, x + size - 1, y + size - 1], fill=(236, 232, 246, a))
            if size >= 4: d.rectangle([x - drift * size, y - size, x - drift * size + size - 2, y - 1], fill=(236, 232, 246, a // 3))
    return np.array(layer)

def blend(base, layer, opacity=1.0, mask=None):
    a = layer[..., 3:4].astype(float) / 255 * opacity
    if mask is not None: a = a * mask[..., None]
    return np.asarray(base, float) * (1 - a) + layer[..., :3] * a

def tinted(layer, name):
    """A layer painted in evening light, shown at another time of day: that time's colour matrix."""
    sat, sc, off = TOD[name][:3]
    rgb = color_matrix(layer[..., :3], sat, sc, off)
    return np.dstack([rgb, layer[..., 3]]).astype(np.uint8)

def depth_alpha(layer, level):
    """Alpha remap that picks the snow depth: 'dust' keeps only the 255 pixels, 'heavy' all of them."""
    a = layer[..., 3].astype(float)
    out = layer.copy(); out[..., 3] = np.clip((a - 200) * 6, 0, 255) if level == "dust" else np.clip(a * 2, 0, 255)
    return out

def snow_cells(name, a, f, an, imgs, seed):
    h, w = a.shape[:2]
    hz_true, trails = TRAILS.get(name, (an["horizon"], [[(w * 0.45, h - 20), (w * 0.5, an["horizon"] + 0.35 * (h - an["horizon"]))]] * 2))
    sf = an["sf"]; layer = snow_layer(f, an, sf)
    lying = (layer[..., 3] > 0).astype(float)
    dust, heavy = depth_alpha(layer, "dust"), depth_alpha(layer, "heavy")
    hz = an["horizon"] / h
    c1 = blend(blend(a, dust, 0.85), flakes((h, w), 420, [(2, 0.8), (3, 0.2)], 0.3, seed))
    c2 = blend(a, heavy)
    c2 = vgradient(c2, (168, 158, 190), [(0, 0.42), (hz, 0.62), (min(hz + 0.15, 0.98), 0.34), (1, 0.06)])
    c2 = blend(c2, flakes((h, w), 3600, [(2, 0.62), (3, 0.26), (5, 0.10), (7, 0.02)], 0.5, seed + 1))
    c3 = blend(imgs["day"], tinted(heavy, "day"))
    c4 = blend(imgs["midnight"], tinted(heavy, "midnight"))
    yy, xx = np.mgrid[0:h, 0:w]
    for x, y, gy in an["lamps"]:        # the lamp pool on the snow: a squashed radial gradient, added
        tall = gy - y; rx, ry = 0.42 * tall + 6, 0.12 * tall + 2
        pool = np.exp(-(((xx - x) / rx) ** 2 + ((yy - gy) / np.where(yy < gy, 0.5 * ry, ry)) ** 2)) * lying
        c4 = c4 + pool[..., None] * np.array((92.0, 66.0, 26.0))
    fresh = footprints((h, w), hz_true, trails[0], seed=seed)
    old = footprints((h, w), hz_true, trails[1], alpha=95, shrink=0.82, seed=seed + 1)
    old_soft = np.dstack([ndi.gaussian_filter(old[..., c].astype(float), 1.1) for c in range(4)])
    old_soft[..., :3] = np.array((96, 90, 134))
    both = np.maximum(fresh[..., 3], 0)
    second = footprints((h, w), hz_true, trails[1], seed=seed + 1)
    c5 = blend(blend(c3, tinted(fresh, "day"), mask=lying), tinted(second, "day"), mask=lying)
    c6 = blend(blend(blend(a, heavy), old_soft.astype(np.uint8), mask=lying), fresh, mask=lying)
    dbg = (a * 0.35).astype(np.uint8)
    for key, col in (("grass", (60, 200, 60)), ("concrete", (220, 220, 90)), ("asphalt", (90, 120, 255)), ("roof", (255, 90, 200)), ("cap", (255, 255, 255)), ("blood", (255, 0, 0))):
        dbg[sf[key]] = (0.5 * dbg[sf[key]] + 0.5 * np.array(col)).astype(np.uint8)
    cells = [("snow: light dusting, falling (evening)", c1), ("snow: heavy fall (evening)", c2), ("snow: settled (day)", c3),
             ("snow: settled (midnight)", c4), ("snow: settled, footprints (day)", c5), ("snow: old trail + fresh trail (evening)", c6)]
    return cells, layer, dbg

# ---- output

def u8(x): return np.clip(x, 0, 255).astype(np.uint8)

def sheet(cells, cw=600):
    font = ImageFont.load_default(size=15)
    ch = cw * 3 // 4
    sh = Image.new("RGB", (cw * 3, ch * ((len(cells) + 2) // 3)))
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
            if "--snow" in argv:
                cells, snow, dbg = snow_cells(p.stem, a, f, an, imgs, seed)
                sheet(cells).save(out / f"{p.stem}_snow.png")
                Image.fromarray(snow).save(out / f"{p.stem}_snowlayer.webp", quality=QUALITY, method=6)
                Image.fromarray(dbg).resize((a.shape[1] // 2, a.shape[0] // 2)).save(out / f"{p.stem}_snowmask.png")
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
