"""Bakes the street views for every time of day.

usage: python3 tools/grade_streets.py [--only NAME,...] [--out DIR] [--contact DIR]
       python3 tools/grade_streets.py --samples DIR [--only NAME] [--snow] [--sidewalk STYLE]

Reads the evening street plates in art/streets, art/streets_ransacked and art/streets_bloody
(street_NN, street_rNN, street_bNN; left untouched) and writes into app/src/main/assets/streets
(or --out DIR), per plate: <name>.webp (evening, as drawn), <name>_morning.webp, <name>_day.webp,
<name>_overcast.webp, <name>_midnight.webp, <name>_lights.webp + <name>_lights.json, and the lying
snow masks <name>_snow.webp (paving trodden, SIDEWALK) and <name>_snow_shovelled.webp. The file
scheme is described for the game in app/src/main/assets/streets/README.txt. --contact DIR also draws
a QA sheet per plate from the written files.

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
                  they look at midnight, with their bloom and the glow on the walls. <name>_lights.json
                  gives the horizon row, the street lamps and one box per house front;
                  drawing the layer clipped to a box switches that house on (boxes never overlap and
                  the layer fades out inside each).
--samples DIR writes nothing but review material into DIR: a 3x3 sheet per plate (evening, morning,
day / overcast, midnight, midnight with one house lit / cold, fog, rain), the light layer and
lights.json. Cold, fog and rain are run-time overlays in the game; here they are imitated with the
same primitives a Canvas has (see cold(), fog(), rain()). With --snow it also writes <name>_snow.png
(light dusting, heavy fall, settled by day and at midnight, footprints fresh and aged), the
quarter-size snow mask the game would ship (<name>_snowcover.webp, see snow_file()), a check of that
mask drawn the way the game would, and the surface classes (<name>_snowmask.png).
--sidewalk NAME picks how snow lies on the paving (plain, lawn, thin, shovelled, crisp; see SIDEWALKS).
--dusting NAME picks how the first snow lies on the paving (bare, the default as shipped; even; wet; see DUSTINGS).
Needs numpy, scipy and Pillow.
"""
import argparse
import json
import re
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
        add &= (b - g) > (ext[..., 2] - ext[..., 1]) - 9      # pale trim is as light as the sky but greyer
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
            if lit:     # and further out a lamp has mostly sky round it; the bright corner of a sign has the sign
                Y0, Y1, X0, X1 = max(sl[0].start - 45, 0), min(sl[0].stop + 45, h), max(sl[1].start - 45, 0), min(sl[1].stop + 45, w)
                bl = np.zeros((Y1 - Y0, X1 - X0), bool); bl[sl[0].start - Y0:sl[0].stop - Y0, sl[1].start - X0:sl[1].stop - X0] = lab[sl] == i
                far = ndi.binary_dilation(bl, iterations=40) & ~ndi.binary_dilation(bl, iterations=4)
                if sky_hard[Y0:Y1, X0:X1][far].mean() < 0.7: continue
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
    # a pane missed by all that but lying wholly inside the frame of a window found (the dimmer of the
    # two lower panes, say) is part of it
    # (warm and bright enough: a third of the window's own warmth and half its lightness; glazing bars, frame and wall
    # are greyer). The frame may reach a little past the panes found, below most of all.
    lab, n = ndi.label(ndi.binary_closing(windows, iterations=4))
    for i, sl in enumerate(ndi.find_objects(lab), 1):
        if (lab[sl] == i).sum() < 220: continue
        m = (lab[sl] == i) & windows[sl]
        hh, ww = sl[0].stop - sl[0].start, sl[1].stop - sl[1].start
        ex = (slice(max(sl[0].start - hh // 4, 0), min(sl[0].stop + hh // 3, h)), slice(max(sl[1].start - ww // 10, 0), min(sl[1].stop + ww // 10, w)))
        dim = (rb[ex] > max(12, 0.3 * np.median(rb[sl][m]))) & (l[ex] > 0.45 * np.median(l[sl][m])) & ~sky_hard[ex]
        inside = (cand[ex] | dim) & ~core[ex]
        il, k = ndi.label(inside)
        for j, isl in enumerate(ndi.find_objects(il), 1):
            blob = il[isl] == j
            if blob.sum() < 20 or isl[0].start == 0 or isl[1].start == 0 or isl[0].stop == inside.shape[0] or isl[1].stop == inside.shape[1]: continue
            sub = (slice(ex[0].start + isl[0].start, ex[0].start + isl[0].stop), slice(ex[1].start + isl[1].start, ex[1].start + isl[1].stop))
            core[sub] |= blob; windows[sub] |= blob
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
    if name == "midnight" and an.get("blood", True):
        # blood would go black under the blue grade: it keeps its red, only darker. Only on the bloodied
        # plates: elsewhere the red is a car's paint, which should darken like everything else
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
        graded = graded * (1 + 1.6 * pools[..., None] * WARM * np.array((1.9, 1.5, 0.9))) + pools[..., None] * np.array((10.0, 6.5, 1.5))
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
    amt = amt * (0.25 + 0.75 * smooth(f[..., 1] / np.maximum(f[..., 0], 1), 0.90, 0.80))      # a hedge is greener than the lawn and takes less
    amt = np.maximum(amt, sf["roof"] * (0.14 + 0.10 * (speck > 0.55)))
    return f_day * (1 - amt[..., None]) + np.array((214.0, 224.0, 236.0)) * amt[..., None]

# ---- snow. Per plate the tool works out where snow lies (cover) and how it is shaded; the colours come
# ---- from a ramp per time of day, so one mask serves evening, day and midnight.

SNOW = {    # time of day: (snow in the light, snow in shade, slush where tyres have worn the road)
    "evening":  ((204, 194, 222), (134, 126, 174), (112, 102, 134)),
    "day":      ((243, 246, 251), (168, 190, 226), (140, 144, 158)),
    "midnight": ((80, 92, 130),   (36, 44, 78),    (34, 38, 60)),
}
FOCAL, EYE = 0.85, 2.0      # focal length as a fraction of the plate width, eye height in metres
# sample trails: plate -> [trail to a door, trail along the pavement], points on the ground in plate pixels
TRAILS = {
    "street_01": [[(330, 1075), (420, 900), (300, 835), (40, 815)], [(600, 1040), (800, 770), (955, 615)]],
    "street_05": [[(655, 1070), (612, 800), (592, 665), (650, 565)], [(560, 770), (400, 690), (290, 640)]],
    "street_09": [[(765, 578), (792, 605), (800, 655), (760, 900), (700, 965), (500, 1012)], [(60, 972), (1400, 968)]],
    "street_r02": [[(905, 1020), (1150, 800), (1335, 640)], [(700, 935), (400, 700), (250, 592), (190, 548)]],
    "street_r10": [[(700, 1065), (720, 900), (560, 610), (330, 575), (290, 548)], [(150, 965), (1300, 965)]],
    "street_b05": [[(620, 1065), (650, 905), (760, 725), (812, 645)], [(335, 935), (255, 705), (232, 565)]],
}

def surfaces(f, an):
    """Where snow can lie, as masks: grass (with shrubs), concrete, asphalt, roof, and the caps on top of
    things that stand on the ground (cars, bins, hydrants). Colour says what a pixel may be: the paving
    is pinkish (red well over blue), the road a dark neutral purple, and doors, trim and grey siding
    are none of these. Position does the rest: ground lies under the eye-level line and hangs together
    with the lawns and the frame's lower edge; tan siding, which has the paving's colour, is known by
    its boards."""
    alpha, hard, _ = an["sky"]
    h, w = hard.shape; hz = int(HORIZON * h)
    r, g, b = f[..., 0], f[..., 1], f[..., 2]; l = lum(f); ratio = g / np.maximum(r, 1)
    below = np.zeros((h, w), bool); below[hz + 4:] = True
    lights = ndi.binary_dilation(an["core"], iterations=2)
    blood = ndi.binary_dilation((r > 1.5 * g) & (r > 40) & (r - b > 20) & (b < 0.75 * r) & (ratio < 0.6), iterations=1)
    grass = (r - b > 26) & (b < 0.64 * r) & (ratio > 0.58) & (ratio < 0.95) & (l > 30) & (l < 125) & below & ~lights & ~blood
    # siding in a lantern's light is as warm as a lawn: what is lit counts only as part of a lawn reaching
    # out of the light
    grass = ndi.binary_propagation(ndi.binary_opening(grass & (an["amount"] < 0.04), iterations=2), mask=grass)
    grass = ndi.binary_opening(grass, iterations=2)
    lab, n = ndi.label(grass)
    if n: grass = np.isin(lab, 1 + np.nonzero(ndi.sum(grass, lab, range(1, n + 1)) > 900)[0])
    # tan siding has the paving's colour but is ruled with boards: far more change down it than along it.
    # A joint across a path looks the same for a few rows, so such a stretch is passed over, not climbed.
    gy, gx = np.abs(ndi.sobel(l, 0)), np.abs(ndi.sobel(l, 1))
    ev, eh = ndi.uniform_filter(gy, 25), ndi.uniform_filter(gx, 25)
    boards = (ev > 1.8 * eh) & (ev > 14)
    conc_c = (r - b > 9) & (r - b < 38) & (r - g > 12) & (r - g < 50) & (l > 66) & (l < 165) & below & ~grass & ~lights & ~blood
    conc_c &= (an["field"] < 0.12) & (an["amount"] < 0.04)                                       # a door or wall in lantern light is as pink as paving
    asph_c = (l > 34) & (l < 86) & (np.abs(r - b) < 10) & (r - g > 4) & below & ~grass & ~blood
    edges = ndi.gaussian_gradient_magnitude(l, 1.0) > 9
    open_ = asph_c & ~edges
    seed = np.zeros((h, w), bool); seed[-3:] = True
    kerb = ndi.binary_dilation(ndi.binary_opening(conc_c & ~boards, iterations=2), iterations=12)
    lab, n = ndi.label(open_)
    if n:       # a stretch of road is big and runs along paving; a dark wall or car side does neither
        area = ndi.sum(open_, lab, range(1, n + 1)); along = ndi.sum(kerb & open_, lab, range(1, n + 1))
        seed |= np.isin(lab, 1 + np.nonzero(((area > 6000) & (along > 250)) | (area > 60000))[0])
    asphalt = ndi.binary_propagation(seed & open_, mask=open_)
    if asphalt.sum() > 5000:        # a road is one even colour; a dark car beside it is not
        med = np.median(f[asphalt], 0)
        even = np.abs(np.stack([ndi.gaussian_filter(f[..., c], 5) for c in range(3)], -1) - med).sum(-1) < 26
        asphalt &= even
    asphalt = ndi.binary_closing(asphalt, iterations=3) & asph_c
    asphalt = ndi.binary_opening(asphalt, iterations=3)
    # the grey bumper or sill of a car next to the road is as even as the road, but only a short strip
    # of it, between the body above and the shadow below: road in the near ground runs further down
    # (it stands over the car's dark shadow, where a strip of road between a car and the kerb does not)
    road = asphalt | ndi.binary_dilation(blood, iterations=4)      # blood on the road cuts it into strips too
    runs, k = ndi.label(road, structure=[[0, 1, 0], [0, 1, 0], [0, 1, 0]])
    if k:
        idx = range(1, k + 1); rows = np.arange(h)[:, None] * np.ones((1, w), int)
        tall = np.concatenate([[0], ndi.sum(road, runs, idx)])[runs]
        foot = np.concatenate([[0], ndi.maximum(rows, runs, idx)]).astype(int)        # last row of each run
        cols = np.concatenate([[0], ndi.minimum(np.arange(w)[None, :] * np.ones((h, 1), int), runs, idx)]).astype(int)
        under = l[np.minimum(foot + 3, h - 1), cols]; under[foot >= h - 4] = 255
        near = rows - hz
        asphalt &= ~((tall < np.minimum(0.15 * near, 40)) & (near > 60) & (under[runs] < 45))
        asphalt = ndi.binary_opening(asphalt, iterations=2)
    # and a small patch on its own in the near ground is a car window or a shadow, not a stretch of road
    lab, n = ndi.label(asphalt)
    if n:
        objs = ndi.find_objects(lab)
        area = ndi.sum(asphalt, lab, range(1, n + 1)); top = np.array([sl[0].start for sl in objs])
        box = np.array([(sl[0].stop - sl[0].start) * (sl[1].stop - sl[1].start) for sl in objs])
        # (or, thin and slanting across its box, the foot of a wall)
        asphalt &= ~np.isin(lab, 1 + np.nonzero(((area < 2500) | ((area < 12000) & (area < 0.3 * box))) & (top > hz + 60))[0])
    holes = ndi.binary_fill_holes(asphalt) & ~asphalt & ~blood        # patches and drain covers; a car is bigger
    lab, n = ndi.label(holes)
    if n: asphalt |= np.isin(lab, 1 + np.nonzero(ndi.sum(holes, lab, range(1, n + 1)) < 1500)[0])
    # paving stands on ground: going up each column from the lawn, the road or the frame's lower edge it
    # may skip a joint or a kerb's shadow (6 rows) but not the dark gap under a garage door or a wall's
    # footing. Round a pool of blood the paving is redder (a film of it) and too busy for the boards test.
    film = (r - b >= 38) & (r - b < 90) & (r - g > 20) & (l > 50) & (l < 150) & below & ~blood & ~grass
    spatter = ndi.uniform_filter(blood.astype(float), 61) > 0.04
    pink = r - g > 32                           # redder than any siding: paving for certain
    cand = (conc_c & (~boards | spatter | pink)) | (film & spatter) | (blood & below & spatter)
    cand = ndi.binary_opening(cand, iterations=1)
    ruled = conc_c & boards & ~cand
    # and it keeps the colour of the paving below it, give or take: a garage door or wall standing
    # straight on a driveway, with no dark footing between, is paler or bluer than the paving
    soft = np.stack([ndi.gaussian_filter(f[..., c], 1.0) for c in range(3)], -1)
    def climb(found, cand):
        reach = np.zeros(w, int); ruled_run = np.zeros(w, int)       # rows since ground was last seen in this column, and rows of ruled paving passed
        last = np.zeros((w, 3)); free = np.ones(w, bool)             # colour of the paving last found in the column; or it was lawn or road
        # road seen under something that stands on it (a mailbox, a car) does not lie on ground in the
        # column, as a road does; nothing climbs from such a patch
        on_road = np.zeros(w, bool); held = np.ones(w, bool); from_road = np.zeros(w, bool)
        for y in range(h - 1, int(hz), -1):
            held = np.where(asphalt[y] & ~on_road, reach <= 8, held); on_road = asphalt[y]
            alike = free | (np.abs(soft[y] - last).sum(-1) < 62) | spatter[y]
            row = found[y] | (cand[y] & (reach <= np.where(from_road, 4, 6)) & (ruled_run <= 34) & alike)     # a kerb rises straight off the road; a mailbox over it has a dark underside
            found[y] = row
            # the reference follows the paving slowly, so it cannot creep up the soft edge of a door
            last = np.where((row & free)[:, None], soft[y], np.where(row[:, None], 0.8 * last + 0.2 * soft[y], last))
            last = np.where((asphalt[y] & ~held)[:, None], -1000.0, last)
            free = np.where(row, grass[y] | (asphalt[y] & held), free); from_road = np.where(row, asphalt[y], from_road)
            skip = ruled[y] & ~row
            reach = np.where(row, 0, np.where(skip, reach, reach + 1))
            ruled_run = np.where(row, 0, ruled_run + skip)
        return found
    found = climb(grass | asphalt, cand)
    # a climb from a flower bed up the corner of a wall or a door frame is a sliver a few columns wide
    found = grass | asphalt | ndi.binary_opening(found & ~grass & ~asphalt, structure=np.ones((1, 9), bool))
    # a driveway or cross path further off is ruled by its slab joints as densely as siding is by its
    # boards, so the climb stops in it and leaves drips. But paving lies level with the paving found
    # beside it, running on along the same row; siding stands behind a footing or trim that breaks the
    # row, and it rests straight on the paving below it, where a door or wall has the dark gap of its
    # footing between. So ruled paving joined along its row to paving already found, and propped from
    # below by paving with no more than a joint's width of gap, counts, and the climb goes on from there.
    level = ((l > 48) & (r - b > 4) & (l < 175) | (blood & spatter)) & below & ~grass & ~asphalt       # any paving colour, joints and stains included
    # a garage door or wall in the dusk light is bluer than the paving it stands on (blue over green),
    # even where its shading matches the paving's lightness
    bg = ndi.uniform_filter(b - g, 9); laid = found & ~grass & ~asphalt & ~blood
    lavender = (bg > np.median(bg[laid]) + 6) & ~spatter if laid.sum() > 500 else np.zeros((h, w), bool)
    level &= ~lavender; cand = cand & ~lavender
    first = found.copy()
    for _ in range(12):
        flat = found & ~grass & ~asphalt
        # and it is the colour of that paving, which a garage door standing on it is not
        wgt = ndi.gaussian_filter(flat.astype(float), 15)
        ext = np.stack([ndi.gaussian_filter(f[..., c] * flat, 15) for c in range(3)], -1) / np.maximum(wgt, 1e-4)[..., None]
        alike = level & (wgt > 0.005) & (np.abs(f - ext).sum(-1) < 70)
        propped = found.copy(); gap = np.zeros(w, int)
        for y in range(h - 2, int(hz), -1):
            propped[y] |= level[y] & (gap <= 3)
            gap = np.where(propped[y], 0, gap + 1)
        side = ndi.binary_propagation(flat, mask=flat | (alike & propped))
        side = ndi.binary_opening(side, structure=np.ones((1, 25), bool)) | flat       # not up a post or porch column
        grown = climb(found | (side & propped), cand | (side & propped))
        if (grown & ~found).sum() < 50: found = grown; break
        found = grown
    # and whatever the climb took from there is kept only where it is broader than a post
    found = first | (ndi.binary_opening(found & ~grass & ~asphalt, structure=np.ones((1, 41), bool)) & found)
    concrete = ndi.binary_opening(found & ~grass & ~asphalt, iterations=3)
    film &= concrete
    paving = below & ~grass & ~asphalt & (l > 48) & (r - b > 4) & ~lavender
    concrete |= ndi.binary_closing(concrete, structure=np.ones((37, 1), bool)) & (conc_c | film) & paving       # the stretches passed over
    concrete |= ndi.binary_closing(concrete, iterations=4) & paving                                             # joints
    concrete |= ndi.binary_closing(concrete, structure=np.ones((1, 15), bool)) & level & ~boards                # slivers between paving on one row
    holes = ndi.binary_fill_holes(concrete) & ~concrete & level                                                  # a stain or drain in the paving
    lab, n = ndi.label(holes)
    if n: concrete |= np.isin(lab, 1 + np.nonzero(ndi.sum(holes, lab, range(1, n + 1)) < 1500)[0])
    # the far sidewalk, seen square on, is ruled by its own edges like siding and the climb passes it by;
    # but it is a long flat band of paving colour lying straight on the far side of the road
    band = conc_c & ~grass & ~asphalt & ~concrete & ~lavender
    band = ndi.binary_opening(band, iterations=1)
    on_road = np.zeros((h, w), bool)
    for k in range(1, 7): on_road[:-k] |= asphalt[k:]
    lab, n = ndi.label(band)
    for i, sl in enumerate(ndi.find_objects(lab), 1):
        m = lab[sl] == i; ww, hh = sl[1].stop - sl[1].start, sl[0].stop - sl[0].start
        if ww < 40 or ww < 3 * hh: continue
        cols = m.any(0); touch = (m & on_road[sl]).any(0)
        if touch.sum() > 0.4 * cols.sum(): concrete[sl] |= m
    concrete &= ~blood
    concrete &= ~upright(concrete, asphalt)
    # ground seen near the horizon is far off and thin unless it runs towards the middle; a column of it
    # that starts there, off to the side, and runs on down for 120 rows is a post, a gate or a wall
    runs, n = ndi.label(concrete | (blood & ~asphalt), structure=[[0, 1, 0], [0, 1, 0], [0, 1, 0]])     # drips do not cut it
    if n:
        objs = ndi.find_objects(runs)
        top = np.array([sl[0].start for sl in objs]); tall = np.array([sl[0].stop - sl[0].start for sl in objs])
        col = np.array([sl[1].start for sl in objs])
        bad = (top < hz + 40) & (tall > 120) & (np.abs(col - w / 2) > 150)
        band = ndi.binary_opening(np.isin(runs, 1 + np.nonzero(bad)[0]), structure=np.ones((1, 15), bool))   # not the narrow tip of a path
        lab, n = ndi.label(band)
        for i, sl in enumerate(ndi.find_objects(lab), 1):
            ys = np.arange(sl[0].start, sl[0].stop)
            left = concrete[ys, max(sl[1].start - 4, 0)]; right = concrete[ys, min(sl[1].stop + 3, w - 1)]
            if (left & right).mean() < 0.5: concrete[sl] &= lab[sl] != i          # paving on both sides: a slab of a path
    ground = concrete | asphalt
    dark = (b - g > 6) & (l > 28) & (l < 74) & ~hard & ~ground
    dark[hz:] = False
    dark = ndi.binary_opening(dark, iterations=3)
    trees = (g >= b + 3) & (l < 75) & ~hard
    trees[hz:] = False
    near = ndi.binary_dilation(hard | ndi.binary_opening(trees, iterations=2), iterations=9)
    lab, n = ndi.label(dark)
    roof = np.zeros((h, w), bool); lsoft = ndi.uniform_filter(l, 7)
    for i, sl in enumerate(ndi.find_objects(lab), 1):
        m = lab[sl] == i
        ww, hh = sl[1].stop - sl[1].start, sl[0].stop - sl[0].start
        cols = m.any(0); topy = m.argmax(0)[cols]; xs = np.nonzero(cols)[0]
        open_top = near[sl][topy, xs].mean() if xs.size else 0     # sky or trees along its upper edge, not an eave
        if m.sum() > 500 and (near[sl] & m).sum() > 1.0 * ww and near[sl][m].mean() > 0.03 and ww > (1.2 if m.sum() < 4000 else 0.6) * hh \
                and open_top > 0.25:
            # shingles are an even dark tone; the siding of a gable joined to them is lighter and ruled
            roof[sl] |= m & (lsoft[sl] < np.median(l[sl][m]) + 10)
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
    return {"grass": grass, "concrete": concrete, "asphalt": asphalt, "roof": roof, "cap": cap, "blood": blood, "film": film}

def upright(mask, road=None, rows=24):
    """The parts of mask that stand upright: rows of it that begin and end in the same columns as the
    rows above and below them, for at least `rows` rows, as a garage door, a gate or a post does.
    Paving lying on the ground narrows with distance, so its sides slant (or are the frame's edges)."""
    h, w = mask.shape
    def straight(edge):     # edge pixels on a near-vertical line at least `rows` long
        band = ndi.binary_opening(ndi.binary_dilation(edge, structure=np.ones((1, 5), bool)), structure=np.ones((rows, 1), bool))
        return edge & band
    start = mask & ~np.roll(mask, 1, axis=1); start[:, 0] = mask[:, 0]
    end = mask & ~np.roll(mask, -1, axis=1); end[:, -1] = mask[:, -1]
    # a slab joint is a dark line with paving again just beyond it; the side of a door has none
    before = np.zeros((h, w), bool); after = np.zeros((h, w), bool)
    for k in range(2, 7): before[:, k:] |= mask[:, :-k]; after[:, :-k] |= mask[:, k:]
    s_ok, e_ok = straight(start & ~before), straight(end & ~after)
    s_ok[:, :12] = False; e_ok[:, w - 12:] = False          # the frame's edge, which the paving may stop just short of
    runs, n = ndi.label(mask, structure=[[0, 0, 0], [1, 1, 1], [0, 0, 0]])
    if not n: return np.zeros((h, w), bool)
    good_s = np.zeros(n + 1, bool); good_e = np.zeros(n + 1, bool)
    good_s[runs[s_ok]] = True; good_e[runs[e_ok]] = True
    up = (good_s & good_e)[runs] & mask
    up = ndi.binary_opening(up, structure=np.ones((rows // 2, 1), bool))
    near = ndi.binary_dilation(road, structure=np.ones((17, 1), bool)) if road is not None else np.zeros((h, w), bool)
    rest = mask & ~up
    lab, n = ndi.label(up)
    for i, sl in enumerate(ndi.find_objects(lab), 1):
        o = lab[sl] == i; cols = o.any(0); top = o.argmax(0); bot = o.shape[0] - 1 - o[::-1].argmax(0)
        y0, x0 = sl[0].start, sl[1].start; xs = np.arange(o.shape[1])[cols] + x0
        def side(ys, sgn):      # paving goes on for 10 rows beyond it, not just a groove between door panels
            r = np.ones(xs.size, bool)
            for k in (2, 6, 10): r &= rest[np.clip(ys + sgn * k, 0, h - 1), xs]
            return r.mean() if xs.size else 0
        if side(y0 + top[cols], -1) > 0.5 and side(y0 + bot[cols], 1) > 0.5: up[sl] &= ~o   # a slice of wider paving
        elif sl[1].stop - sl[1].start > 3 * (sl[0].stop - sl[0].start) and \
                (o & near[sl]).any(0).sum() > 0.4 * cols.sum(): up[sl] &= ~o   # a long low kerb along the road
    return up

def ground_metres(mask, h, w):
    """For every plate pixel under the horizon, how far it is in metres along the ground from the edge of
    mask (the road, say, from its kerb): the mask is laid out flat as seen from above, measured there and
    read back. What lies outside the frame counts as more of the same."""
    hz, fw, res = HORIZON * h, FOCAL * w, 0.1
    z0 = fw * EYE / (h - hz)
    Z = z0 + res * np.arange(int((70 - z0) / res))[:, None]; X = -45 + res * np.arange(900)[None, :]
    y = np.rint(hz + fw * EYE / Z).astype(int) + 0 * X.astype(int); x = np.rint(w / 2 + fw * X / Z).astype(int)
    inside = (x >= 0) & (x < w) & (y < h)
    top = np.where(inside, mask[np.clip(y, 0, h - 9), np.clip(x, 8, w - 9)], True)        # the mask is ragged at the frame
    d = ndi.distance_transform_edt(top) * res
    yy, xx = np.mgrid[0:h, 0:w]
    zz = fw * EYE / np.maximum(yy - hz, 1e-3)
    i = np.clip(np.rint((zz - z0) / res), 0, d.shape[0] - 1).astype(int)
    j = np.clip(np.rint(((xx - w / 2) * zz / fw + 45) / res), 0, 899).astype(int)
    return np.where((yy > hz + 1) & (zz < 70), d[i, j], 0.0)

def metres_in(mask, h, w):
    """How far each pixel of mask lies inside it, in metres on the ground: the distance to its edge
    straight across the plate and straight down it, each scaled by what a pixel spans at that depth,
    whichever is less. Coarser than ground_metres for slanted edges but exact to the pixel."""
    dz = np.maximum(np.arange(h) - HORIZON * h, 1.0)[:, None]
    across = ndi.distance_transform_edt(mask, sampling=(1000, 1)) * EYE / dz
    down = ndi.distance_transform_edt(mask, sampling=(1, 1000)) * FOCAL * w * EYE / dz ** 2
    return np.minimum(across, down) * mask

def snow_cover(f, an, sidewalk=None, dusting=None):
    """{"dust": mask of a light dusting, "settled": mask of lying snow, "tone": 0..1 how lit each snow
    pixel is, "wear": 0..1 how much tyres or feet have dirtied it}. The masks are cut with a 2 px grain
    so the snow's edge is as blocky as the plate. sidewalk (default SIDEWALK) picks how snow lies on the
    paving, see SIDEWALKS. dusting (default DUSTING) picks how the first snow lies on the paving, see DUSTINGS;
    it adds "wet", where bare paving looks wet and cold under a dusting (all False except "wet")."""
    sf = an["sf"]; h, w = f.shape[:2]; l = lum(f)
    rng = np.random.default_rng(11)
    cell = np.kron(rng.random((h // 2 + 1, w // 2 + 1)), np.ones((2, 2)))[:h, :w]
    def cloud(sig):
        x = ndi.gaussian_filter(rng.random((h, w)), sig); return (x - x.min()) / (np.ptp(x) + 1e-9)
    patch, lump = cloud(14), cloud(9)
    noise = 0.45 * cell + 0.55 * patch
    gl = np.median(l[sf["grass"]]) if sf["grass"].any() else 60.0
    tops = smooth(ndi.gaussian_filter(l, 2) / gl, 0.55, 0.9)         # the dark inside of a shrub holds no snow
    ys = np.arange(h)[:, None] * np.ones((1, w))
    ridge = np.zeros((h, w))
    lab, n = ndi.label(sf["roof"])
    for i, sl in enumerate(ndi.find_objects(lab), 1):                # a dusting lies on the upper part of a roof first
        ridge[sl] = np.where(lab[sl] == i, 1 - (ys[sl] - sl[0].start) / max(sl[0].stop - sl[0].start, 1), ridge[sl])
    u = ground_metres(sf["asphalt"], h, w)
    wear = smooth(u, 0.45, 1.0) * sf["asphalt"]
    band = lambda c: np.clip(1 - np.abs(u - c) / 0.34, 0, 1)
    track = np.maximum(band(1.25), band(2.85)) * sf["asphalt"]
    dust = sf["grass"] * 0.50 * tops + sf["roof"] * (0.15 + 0.55 * ridge) + sf["concrete"] * 0.16 + sf["asphalt"] * 0.05 + sf["cap"] * 0.55
    streak = cloud(5)
    full = sf["grass"] * (0.45 + 0.9 * tops) + sf["roof"] * 1.3 + sf["concrete"] * 1.3 + sf["cap"] * 1.3
    full = full + sf["asphalt"] * (1.25 - 0.22 * wear - 0.75 * track * smooth(streak, 0.25, 0.55) - 0.35 * wear * smooth(patch, 0.5, 0.8))
    d = (dust > noise) & ~sf["blood"]
    settled = ((full > 0.30 + 0.62 * (0.5 * cell + 0.5 * lump)) | d) & ~sf["blood"]
    # tone: hollows that were dark stay blue, lawns roll a little, joints and kerbs still show, and the
    # lower lip of every sheet of snow is in shade, which gives it thickness
    low = ndi.gaussian_filter(l, 5); ref = ndi.gaussian_filter(l, 60)
    tone = 0.35 + 0.65 * smooth(low / np.maximum(ref, 1), 0.62, 1.0)
    tone += (lump - 0.5) * 0.45 * sf["grass"] + (cell - 0.5) * 0.14
    dip = (ndi.gaussian_filter(l, 4) - ndi.gaussian_filter(l, 1)) / np.maximum(ndi.gaussian_filter(l, 4), 1)
    tone -= 0.9 * smooth(dip, 0.03, 0.14) * (sf["concrete"] | sf["asphalt"])
    settled, tone, pwear = sidewalk_snow(sidewalk or SIDEWALK, sf, settled, tone, low / np.maximum(ref, 1), smooth(dip, 0.03, 0.14), cell, lump, patch, rng)
    d, wet = paving_dust(dusting or DUSTING, sf, d, low / np.maximum(ref, 1), smooth(dip, 0.03, 0.14), cell, patch)
    settled = settled | d                                            # a dusting is always also lying snow
    lip = np.zeros((h, w), bool)
    for k in (1, 2, 3): lip[:-k] |= settled[:-k] & ~settled[k:] & ~sf["asphalt"][:-k]
    lip &= ~ndi.binary_opening(~settled, iterations=2) | True
    tone = np.where(lip & (sf["roof"] | sf["cap"]), np.minimum(tone, 0.15), tone)
    tone = np.round(np.clip(tone, 0, 1) * 6) / 6
    onground = ndi.uniform_filter((sf["grass"] | sf["concrete"] | sf["asphalt"]).astype(float), 31) > 0.3      # not a red car
    return {"dust": d, "wet": wet, "settled": settled, "tone": tone, "wear": np.clip(np.maximum(wear * 0.75 + track * 0.5, pwear), 0, 1),
            "stain": ndi.binary_dilation(sf["blood"] & onground & (ndi.uniform_filter(sf["blood"].astype(float), 41) > 0.08), iterations=4) | sf["film"]}

# The owner chose C or D: "crisp" (trodden) is the default; "shovelled" is the second mask per plate, for when the
# house in view is lived in, since somebody clears their own path.
SIDEWALK = "crisp"
SIDEWALKS = {    # --sidewalk NAME: how snow lies on the paving (sidewalks, paths, driveways, kerbs)
    "plain":     "an even sheet at the top of the ramp, every slab joint drawn as a dark line",
    "lawn":      "the lawns' snow carried over: same tones and lumps, joints buried",
    "thin":      "a thin, broken cover: paving shows through, the middle of the path trodden",
    "shovelled": "path cleared to packed grey snow, banks thrown up along both edges",
    "crisp":     "the lawns' snow, a lightly trodden middle and the joints as faint broken dimples",
}

def sidewalk_snow(style, sf, settled, tone, rel, dip, cell, lump, patch, rng):
    """(settled, tone, wear) with the paving done in the given SIDEWALKS style. rel is the plate's
    lightness against its surroundings (shadow of a car or wall < 1), dip how much a pixel is a joint."""
    h, w = settled.shape
    pave = sf["concrete"] & ~sf["blood"]
    wear = np.zeros((h, w))
    if style == "plain" or not pave.any(): return settled, tone, wear
    def cloud(sig):
        x = ndi.gaussian_filter(rng.random((h, w)), sig); return (x - x.min()) / (np.ptp(x) + 1e-9)
    fine = cloud(3)
    lit = 0.35 + 0.65 * smooth(rel, 0.62, 1.0)                     # shade cast on it stays, the joints do not
    lumpy = lit - 0.12 + (lump - 0.5) * 0.45 + (cell - 0.5) * 0.14  # the lawn's own roll and grain
    inside = metres_in(pave, h, w)                                 # metres in from the edge of the paving
    middle = smooth(inside, 0.18, 0.45)
    if style == "lawn":
        tp = lumpy
        cover = settled | pave
    elif style == "crisp":
        tp = lumpy - 0.22 * ((dip > 0.3) & (cell > 0.3))            # a joint shows as a soft broken dimple
        wear = 0.50 * middle * smooth(0.6 * patch + 0.4 * fine, 0.3, 0.65) * pave
        cover = settled | pave
    elif style == "thin":
        tp = lumpy - 0.04
        n = 0.85 * cloud(6) + 0.15 * cell                            # clumps, not single grains
        cover = (n > 0.30 + 0.16 * middle) | (dip > 0.3)            # snow drifts into the joints
        wear = (0.20 + 0.40 * smooth(patch, 0.4, 0.7)) * middle * pave
    elif style == "shovelled":
        out = metres_in(~pave, h, w)                               # metres out from the paving's edge
        bank = (pave & (inside < 0.20)) | (sf["grass"] & (out > 0) & (out < 0.25))
        lane = pave & ~bank
        tp = np.where(bank, lit - 0.04 + (lump - 0.5) * 0.45 + (cell - 0.5) * 0.14,
                      lit - 0.22 + (lump - 0.5) * 0.35 + (fine - 0.5) * 0.30 + (cell - 0.5) * 0.12)
        face = np.zeros((h, w), bool)                              # the side of a bank seen from the street is in shade
        for k in (1, 2, 3, 4): face[:-k] |= bank[:-k] & lane[k:]
        slope = bank & ndi.binary_dilation(lane, iterations=2)     # and so is its inner slope, beside the cleared lane
        tp = np.where(face, np.minimum(tp, 0.30), np.where(slope, np.minimum(tp, lit - 0.30), tp))
        scraped = (0.7 * cloud(3) + 0.3 * cell) > 0.74              # where the shovel went down to the paving
        cover = np.where(lane, ~scraped, True) | (sf["grass"] & bank)
        wear = np.where(lane, 0.35 + 0.30 * smooth(fine, 0.3, 0.7), 0.0)
        settled = np.where(bank & sf["grass"], True, settled)
        tone = np.where(bank & sf["grass"], tp, tone)
    else:
        raise ValueError(f"unknown sidewalk style {style!r}: one of {', '.join(SIDEWALKS)}")
    settled = np.where(pave, cover, settled)
    tone = np.where(pave, np.round(np.clip(tp, 0, 1) * 6) / 6, tone)
    wear = np.round(np.clip(wear * 3 + (cell - 0.5) * 0.9, 0, 3)) / 3 * pave       # in steps, dithered on the 2 px grain
    return settled, tone, wear

# How the first snow (the dusting) lies on paving. "bare" is what ships: paving takes the general 0.16 dust
# chance, so sidewalks and drives stay warm bare tan with sparse specks. --dusting NAME (samples) or DUSTING
# (game files) picks another; see snow_file for what each changes in <name>_snow.webp.
DUSTING = "bare"
DUSTINGS = {
    "bare": "as shipped: sparse specks, the paving bare and warm",
    "even": "a thin even dust like the lawns' first snow; slab joints and the paving's edges catch more",
    "wet":  "dust only along the edges and joints where open to the sky; the middle bare but wet, cooler and greyer",
}
WET = (0.74, 0.78, 0.86)     # multiply on bare paving that is wet under a dusting (cooler, darker)

def paving_dust(style, sf, d, rel, dip, cell, patch):
    """(dust, wet) with the dusting on paving done in the given DUSTINGS style. rel < 1 where the paving lies in
    the shade of a car, wall or tree (taken as sheltered from the fall), dip how much a pixel is a joint."""
    h, w = d.shape
    pave = sf["concrete"] & ~sf["blood"]
    wet = np.zeros((h, w), bool)
    if style == "bare" or not pave.any(): return d, wet
    rng = np.random.default_rng(23)                                  # its own stream: "bare" output is unchanged
    fine = ndi.gaussian_filter(rng.random((h, w)), 3); fine = (fine - fine.min()) / (np.ptp(fine) + 1e-9)
    inside = metres_in(pave, h, w)
    edge = 1 - smooth(inside, 0.05, 0.16)                            # the last ~15 cm in from a kerb or lawn
    joint = dip > 0.3
    open_sky = smooth(rel, 0.70, 0.90)                               # shaded (car, eaves, tree) = sheltered
    noise = 0.45 * cell + 0.55 * patch
    if style == "even":
        p = (0.50 + 0.30 * joint + 0.22 * edge) * (0.55 + 0.45 * open_sky)
        new = pave & (p > noise)
    elif style == "wet":
        p = (0.75 * joint + 0.70 * edge) * open_sky
        new = pave & (p > 0.25 + 0.5 * noise + 0.25 * fine) & (joint | (edge > 0.3))
        wet = pave & ~new & (inside > 0.04)
    else:
        raise ValueError(f"unknown dusting style {style!r}: one of {', '.join(DUSTINGS)}")
    return np.where(pave, new, d), wet

def snow_paint(base, cov, level, tod):
    """base with snow of the given level ("dust" or "settled") in the colours of a time of day."""
    lit, shade, slush = (np.array(c, float) for c in SNOW[tod])
    t = cov["tone"][..., None]
    rgb = shade + (lit - shade) * t
    wr = (0.62 * cov["wear"])[..., None]
    rgb = rgb * (1 - wr) + slush * wr
    rgb = np.where(cov["stain"][..., None], rgb * np.array((1.0, 0.70, 0.72)), rgb)     # blood soaks a little into the snow round it
    m = cov[level][..., None]
    base = np.asarray(base, float)
    if level == "dust" and cov.get("wet") is not None and cov["wet"].any():
        base = np.where(cov["wet"][..., None], base * np.array(WET), base)
    return np.where(m, rgb if level == "settled" else 0.25 * base + 0.75 * rgb, base)

def snow_file(cov, div=4):
    """The snow of one plate as the game would ship it: a grey + alpha image at 1/div size. Grey is the
    tone (0 = snow in shade, 255 = in the light, tyre wear mixed in as darkness); alpha is 255 where a
    dusting lies, 128 where only settled snow does, 0 where the ground stays bare. Drawn scaled up without
    filtering, through a ColorMatrix that maps grey onto the shade-to-light ramp of the time of day and
    alpha onto the depth wanted (see snow_from_file).
    DUSTING: "bare" (shipped) and "even" keep this encoding; "even" only turns more paving cells from 128 to 255.
    "wet" also does that along edges and joints, and marks the wet middle of the paving 192 (settled snow
    there like 128: x4 -> opaque; the dusting matrix 8a-1600 leaves it out, as 128). The app needs one more pass
    to show the wet look: before the dusting pass, the same bitmap with colour rows [0,0,0,0,WET*255] and alpha row
    [0,0,0,16,-2817] (0 and 128 -> 0, 192 -> 255; 255 -> 255 too, but the dusting then covers those at 0.75)
    drawn with PorterDuff MULTIPLY. Today's app, with no such pass, draws a "wet" file exactly like "even"."""
    h, w = cov["settled"].shape; hh, ww = h // div * div, w // div * div
    def pool(x): return x[:hh, :ww].astype(float).reshape(hh // div, div, ww // div, div).mean((1, 3))
    lying = pool(cov["settled"]); dust = pool(cov["dust"])
    tone = pool(cov["tone"] * (1 - 0.5 * cov["wear"]) * cov["settled"]) / np.maximum(lying, 1e-3)
    wet = pool(cov["wet"]) if cov.get("wet") is not None else np.zeros_like(lying)
    alpha = np.where(dust > 0.5, 255, np.where(lying > 0.5, np.where(wet > 0.5, 192, 128), 0))
    return Image.fromarray(np.dstack([np.round(tone * 6) / 6 * 255 * (alpha > 0), alpha]).astype(np.uint8), "LA")

def snow_from_file(base, img, level, tod):
    """What the game does with snow_file's image: scale up unfiltered, ColorMatrix, draw over the plate."""
    h, w = base.shape[:2]
    la = np.array(img.convert("LA").resize((img.width * (w // img.width), img.height * (w // img.width)), Image.NEAREST)).astype(float)
    full = np.zeros((h, w, 2)); full[:la.shape[0], :la.shape[1]] = la[:h, :w]
    lit, shade, _ = (np.array(c, float) for c in SNOW[tod])
    rgb = shade + (lit - shade) * full[..., :1] / 255                      # rows 1-3 of the matrix: scale and offset of grey
    a = np.clip((full[..., 1:] - 200) * 8 if level == "dust" else full[..., 1:] * 4, 0, 255) / 255 * (0.75 if level == "dust" else 1)
    base = np.asarray(base, float)
    if level == "dust":     # the wet pass (only "wet" files have 192): alpha 16a-2817 keeps exactly 192, multiplied
        wa = np.clip(full[..., 1:] * 16 - 2817, 0, 255) / 255
        base = base * (1 - wa) + base * np.array(WET) * wa
    return base * (1 - a) + rgb * a

def ground_point(x, y, hz, w):
    """Plate pixel on the ground -> metres (sideways, ahead) from the camera, for a level camera."""
    z = FOCAL * w * EYE / max(y - hz, 1e-3)
    return (x - w / 2) * z / (FOCAL * w), z

def plate_point(X, Z, hz, w):
    return w / 2 + FOCAL * w * X / Z, hz + FOCAL * w * EYE / Z

AGES = {    # how a boot print looks as it ages: (opacity, size, share of its pixels still there, heel still separate)
    "fresh": (0.92, 1.0, 1.0, True),
    "hours": (0.55, 1.15, 0.80, True),
    "old":   (0.30, 1.35, 0.55, False),
}

def footprints(shape, trail, age="fresh", shift=0.0, stride=0.70, seed=0):
    """(alpha 0..1 of the hollows, mask of the lit lips) for boot prints along a trail given in plate
    pixels: one print every `stride` metres on the ground plane, left and right of the line in turn, each
    a sole and a heel seen in perspective. shift moves the whole trail sideways by that many metres.
    An older print is shallower, wider, rounder and partly snowed in."""
    h, w = shape; hz = HORIZON * h
    opacity, size, share, heel = AGES[age]
    hollow = Image.new("L", (w, h), 0); lips = Image.new("L", (w, h), 0)
    d, dl = ImageDraw.Draw(hollow), ImageDraw.Draw(lips)
    pts = np.array([ground_point(x, y, hz, w) for x, y in trail])
    seg = np.linalg.norm(np.diff(pts, axis=0), axis=1); total = seg.sum(); ends = np.cumsum(seg)
    rng = np.random.default_rng(seed)
    parts = ((0.055, 0.17, 0.105), (-0.095, 0.085, 0.085)) if heel else ((0.0, 0.27, 0.11),)
    for i, dist in enumerate(np.arange(0.2, total, stride)):
        j = min(np.searchsorted(ends, dist), len(seg) - 1)
        t = (dist - (ends[j] - seg[j])) / seg[j]
        fwd = (pts[j + 1] - pts[j]) / seg[j]; side = np.array((fwd[1], -fwd[0]))
        c = pts[j] + (pts[j + 1] - pts[j]) * t + side * (shift + (0.11 if i % 2 else -0.11)) + rng.normal(0, 0.02, 2)
        for along, length, width in parts:
            ang = np.linspace(0, 2 * np.pi, 14, endpoint=False)
            ring = c + fwd * along + np.outer(np.cos(ang) * length * size / 2, fwd) + np.outer(np.sin(ang) * width * size / 2, side)
            if (ring[:, 1] < 0.8).any(): continue
            poly = [plate_point(X, Z, hz, w) for X, Z in ring]
            d.polygon(poly, fill=255)
            if age == "fresh":       # a lit lip on the near edge of the hollow
                lowest = max(poly, key=lambda q: q[1]); half = max(1.0, 0.04 * FOCAL * w / c[1])
                dl.line([(lowest[0] - half, lowest[1] + 1), (lowest[0] + half, lowest[1] + 1)], fill=255)
    cell = np.kron(np.random.default_rng(seed + 7).random((h // 2 + 1, w // 2 + 1)), np.ones((2, 2)))[:h, :w]
    a = (np.array(hollow) > 127) * (cell < share) * opacity
    return a, np.array(lips) > 127

def prints_paint(base, cov, tod, trails):
    """Draws [(trail, age, shift)] into the lying snow of a painted plate."""
    lit, shade, _ = (np.array(c, float) for c in SNOW[tod])
    out = np.asarray(base, float).copy(); lying = cov["settled"]
    for k, (trail, age, shift) in enumerate(trails):
        a, lips = footprints(lying.shape, trail, age, shift, seed=k)
        a = (a * lying)[..., None]
        out = out * (1 - a) + shade * 0.70 * a
        out = np.where((lips & lying)[..., None], lit, out)
    return out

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

def snow_cells(name, a, f, an, imgs, seed):
    h, w = a.shape[:2]; hzr = HORIZON * h
    trails = TRAILS.get(name, [[(w * 0.45, h - 20), (w * 0.5, hzr + 0.35 * (h - hzr))]] * 2)
    cov = snow_cover(f, an); sf = an["sf"]
    hz = an["horizon"] / h
    c1 = blend(snow_paint(a, cov, "dust", "evening"), flakes((h, w), 420, [(2, 0.8), (3, 0.2)], 0.3, seed))
    c2 = snow_paint(a, cov, "settled", "evening")
    c2 = vgradient(c2, (168, 158, 190), [(0, 0.42), (hz, 0.62), (min(hz + 0.15, 0.98), 0.34), (1, 0.06)])
    c2 = blend(c2, flakes((h, w), 3600, [(2, 0.62), (3, 0.26), (5, 0.10), (7, 0.02)], 0.5, seed + 1))
    c3 = snow_paint(imgs["day"], cov, "settled", "day")
    c4 = snow_paint(imgs["midnight"].astype(float) * 1.22, cov, "settled", "midnight")
    yy, xx = np.mgrid[0:h, 0:w]
    for x, y, gy in an["lamps"]:        # the lamp pool on the snow: a squashed radial gradient, added
        tall = gy - y; rx, ry = 0.42 * tall + 6, 0.12 * tall + 2
        pool = np.exp(-(((xx - x) / rx) ** 2 + ((yy - gy) / np.where(yy < gy, 0.5 * ry, ry)) ** 2)) * cov["settled"]
        c4 = c4 + pool[..., None] * np.array((96.0, 70.0, 30.0))
    c5 = prints_paint(c3, cov, "day", [(trails[0], "fresh", 0.0), (trails[1], "fresh", 0.0)])
    c6 = prints_paint(snow_paint(a, cov, "settled", "evening"), cov, "evening",
                      [(trails[1], "old", -0.6), (trails[1], "hours", 0.0), (trails[1], "fresh", 0.6), (trails[0], "old", 0.0)])
    im = Image.fromarray(u8(c6)); dr = ImageDraw.Draw(im); font = ImageFont.load_default(size=30)
    p0, p1 = (np.array(ground_point(x, y, hzr, w)) for x, y in trails[1][:2])
    side = np.array(((p1 - p0)[1], -(p1 - p0)[0])) / np.linalg.norm(p1 - p0)
    for label, shift in (("old", -0.6), ("hours", 0.0), ("fresh", 0.6)):       # which trail is which
        x, y = plate_point(*(p0 + (p1 - p0) * 0.04 + side * (shift + 0.22)), hzr, w)
        dr.text((x, y), label, fill=(40, 30, 70), font=font, anchor="mm")
    c6 = np.array(im)
    dbg = (a * 0.35).astype(np.uint8)
    for key, col in (("grass", (60, 200, 60)), ("concrete", (220, 220, 90)), ("asphalt", (90, 120, 255)), ("roof", (255, 90, 200)), ("cap", (255, 255, 255)), ("blood", (255, 0, 0))):
        dbg[sf[key]] = (0.5 * dbg[sf[key]] + 0.5 * np.array(col)).astype(np.uint8)
    cells = [("a  light dusting, falling (evening)", c1), ("b  heavy snowfall (evening)", c2), ("c  settled snow (day)", c3),
             ("d  settled snow (midnight)", c4), ("e  settled, fresh footprints (day)", c5), ("f  trails: old | hours old | fresh (evening)", c6)]
    return cells, cov, dbg

# ---- output

def u8(x): return np.clip(x, 0, 255).astype(np.uint8)

def sheet(cells, cw=600, cols=3):
    font = ImageFont.load_default(size=15)
    ch = cw * 3 // 4
    sh = Image.new("RGB", (cw * 3, ch * ((len(cells) + 2) // 3)))
    for i, (label, im) in enumerate(cells):
        x, y = (i % 3) * cw, (i // 3) * ch
        sh.paste(Image.fromarray(u8(im)).resize((cw, ch), Image.LANCZOS), (x, y))
        d = ImageDraw.Draw(sh); tw = d.textlength(label, font=font)
        d.rectangle([x + 4, y + 4, x + 12 + tw, y + 25], fill=(0, 0, 0)); d.text((x + 8, y + 6), label, fill=(255, 255, 255), font=font)
    return sh

PLATE = re.compile(r"street_[rb]?\d\d")      # street_19, street_r05, street_b01; not street_r05_orig

def plates(only=None):
    return [q for q in sorted(q for s in SOURCES for q in s.glob("street_*.png")) if PLATE.fullmatch(q.stem) and (not only or q.stem in only)]

def contact(out, name, sheet_dir):
    """QA sheet of one plate drawn only from the files the game ships, the way the game draws them."""
    load = lambda suffix: np.array(Image.open(out / f"{name}{suffix}.webp").convert("RGB"))
    ev = load(""); mid = load("_midnight")
    layer = np.array(Image.open(out / f"{name}_lights.webp").convert("RGBA"))
    info = json.loads((out / f"{name}_lights.json").read_text())
    def lit_sum(bx): return int(layer[bx[1]:bx[3], bx[0]:bx[2], 3].astype(int).sum())
    one = max(info["houses"], key=lit_sum) if info["houses"] else None
    day = load("_day")
    crisp, shov = (Image.open(out / f"{name}{s}.webp") for s in ("_snow", "_snow_shovelled"))
    cells = [("evening", ev), ("morning", load("_morning")), ("day", day), ("overcast", load("_overcast")),
             ("midnight", mid), ("midnight, one house lit (box %s)" % (one,) if one else "midnight, no house boxes", over(mid, layer, one) if one else mid),
             ("settled snow, day (crisp mask)", snow_from_file(day, crisp, "settled", "day")),
             ("settled snow, day (shovelled mask)", snow_from_file(day, shov, "settled", "day")),
             ("midnight, every house lit, boxes drawn", over(mid, layer))]
    im = Image.fromarray(u8(cells[-1][1])); d = ImageDraw.Draw(im)
    for x0, y0, x1, y1 in info["houses"]: d.rectangle([x0, y0, x1 - 1, y1 - 1], outline=(0, 255, 120), width=2)
    for x, y, gy in info["lamps"]: d.ellipse([x - 8, y - 8, x + 8, y + 8], outline=(255, 60, 60), width=2); d.line([x, y, x, gy], fill=(255, 60, 60))
    cells[-1] = (cells[-1][0], np.array(im))
    sheet(cells).save(sheet_dir / f"{name}.png")

def main(argv):
    global SIDEWALK, DUSTING
    ap = argparse.ArgumentParser(description=__doc__.split("\n\n")[0], formatter_class=argparse.RawDescriptionHelpFormatter, epilog=__doc__.split("\n\n", 1)[1])
    ap.add_argument("--only", help="comma-separated plate names (street_01,street_r05)")
    ap.add_argument("--out", help=f"output folder (default {OUT.relative_to(ROOT)})")
    ap.add_argument("--samples", metavar="DIR", help="write review sheets into DIR instead of game files")
    ap.add_argument("--snow", action="store_true", help="with --samples: also the snow sheets")
    ap.add_argument("--sidewalk", choices=list(SIDEWALKS), help=f"with --samples: how snow lies on the paving (default {SIDEWALK})")
    ap.add_argument("--dusting", choices=list(DUSTINGS), help=f"how the first snow lies on paving (default {DUSTING}); see DUSTINGS")
    ap.add_argument("--contact", metavar="DIR", help="after writing the game files, also a QA contact sheet per plate into DIR, drawn from those files")
    args = ap.parse_args(argv)
    if args.sidewalk: SIDEWALK = args.sidewalk
    if args.dusting: DUSTING = args.dusting
    samples = args.samples
    out = Path(samples or args.out or OUT); out.mkdir(parents=True, exist_ok=True)
    only = args.only.split(",") if args.only else None
    index, total = {}, 0
    def save(im, dst, **kw):
        nonlocal total
        im.save(dst, method=6, **kw); total += dst.stat().st_size
    for p in plates(only):
        a = np.array(Image.open(p).convert("RGB")); f = a.astype(float)
        an = analyse(f); seed = sum(map(ord, p.stem)); hz = an["horizon"] / a.shape[0]
        an["blood"] = p.parent.name == "streets_bloody"
        imgs = {name: u8(grade(f, name, an, seed)) for name in TOD}
        layer = light_layer(imgs["midnight"].astype(float), grade(f, "midnight", an, seed, lit=True), an["boxes"])
        info = {"size": [a.shape[1], a.shape[0]], "horizon": an["horizon"], "eye_line": round(HORIZON * a.shape[0]),
                "lamps": [[round(x), round(y), round(gy)] for x, y, gy in an["lamps"]], "houses": [list(map(int, b)) for b in an["boxes"]]}
        index[p.stem] = info
        save(Image.fromarray(layer), out / f"{p.stem}_lights.webp", quality=QUALITY, exact=False)
        if samples:
            one = max(an["boxes"], key=lambda bx: int(an["core"][bx[1]:bx[3], bx[0]:bx[2]].sum())) if an["boxes"] else None
            cells = [("evening", a), ("morning", imgs["morning"]), ("day", imgs["day"]),
                     ("overcast", imgs["overcast"]), ("midnight (dark)", imgs["midnight"]),
                     ("midnight (one house lit)", over(imgs["midnight"], layer, one) if one else imgs["midnight"]),
                     ("cold", cold(u8(frost(imgs["day"].astype(float), f, an)), hz)), ("fog", fog(imgs["overcast"], hz)),
                     ("rain", rain(imgs["overcast"], hz, seed))]
            sheet(cells).save(out / f"{p.stem}.png")
            if args.snow:
                cells, cov, dbg = snow_cells(p.stem, a, f, an, imgs, seed)
                sheet(cells, cols=3).save(out / f"{p.stem}_snow.png")
                img = snow_file(cov); img.save(out / f"{p.stem}_snowcover.webp", lossless=True, method=6)
                both = np.concatenate([cells[2][1], snow_from_file(imgs["day"], img, "settled", "day")], 1)
                Image.fromarray(u8(both)).resize((1448, 543), Image.LANCZOS).save(out / f"{p.stem}_snowfile_check.png")
                Image.fromarray(dbg).resize((a.shape[1] // 2, a.shape[0] // 2)).save(out / f"{p.stem}_snowmask.png")
        else:
            for name, im in [("evening", a)] + list(imgs.items()):
                save(Image.fromarray(im), out / (p.stem + ("" if name == "evening" else "_" + name) + ".webp"), quality=QUALITY)
            for style, suffix in ((SIDEWALK, "_snow"), ("shovelled", "_snow_shovelled")):
                save(snow_file(snow_cover(f, an, style)), out / f"{p.stem}{suffix}.webp", lossless=True)
            (out / f"{p.stem}_lights.json").write_text(json.dumps(info, separators=(",", ":")) + "\n")
            total += (out / f"{p.stem}_lights.json").stat().st_size
            if args.contact:
                Path(args.contact).mkdir(parents=True, exist_ok=True); contact(out, p.stem, Path(args.contact))
        print(f"{p.stem}: sky {an['sky'][1].mean():.1%}, houses {len(an['boxes'])}, street lamps {len(an['lamps'])}", flush=True)
    if samples:
        name = "lights.json" if not only else f"lights_{'_'.join(only)}.json"
        (out / name).write_text(json.dumps(index, separators=(",", ":")).replace('},"', '},\n"') + "\n")
    print(f"{total / 1e6:.2f} MB written to {out}")

if __name__ == "__main__":
    main(sys.argv[1:])
