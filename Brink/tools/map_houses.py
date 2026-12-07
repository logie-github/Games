#!/usr/bin/env python3
"""Finds the houses and the walkable ground on the neighbourhood map.

Writes app/src/main/assets/map/houses.json (one entry per roof: centre, the roof's size along its own axes and
the unit vector of its front, the side with the driveway and path) and map/nav.json (a coarse cost grid).

  python3 tools/map_houses.py [--debug OUT.png]
"""
import os, sys, json, math
import cv2, numpy as np

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = os.path.join(ROOT, "app/src/main/assets/map/neighborhood.jpg")
OUT = os.path.join(ROOT, "app/src/main/assets/map")
CELL = 4
BASE_AT = (575, 455)                     # the roof the base lives under
# Roofs the colour test misses (pale roofs) or splits: centre, size along the long axes, rotation in degrees.
EXTRA = [dict(c=(398, 160), size=(64, 68), rot=-22)]
# Fronts the driveway test gets wrong: roof centre -> 'circle' (the roof side facing the cul-de-sac) or a unit vector.
FRONT = {(398, 160): "circle", (650, 468): (0, 1)}
CIRCLE = (229, 83)
SKIP = [(229, 82)]                       # the cul-de-sac circle looks like a roof to the colour test


def load():
    im = cv2.imread(SRC); hsv = cv2.cvtColor(im, cv2.COLOR_BGR2HSV)
    return im, hsv


def roofs(im, hsv):
    h, s, v = cv2.split(hsv)
    m = ((h >= 120) & (h <= 155) & (s >= 28) & (s <= 80) & (v >= 55) & (v <= 150)).astype(np.uint8) * 255
    m = cv2.morphologyEx(m, cv2.MORPH_OPEN, np.ones((5, 5), np.uint8))
    m = cv2.morphologyEx(m, cv2.MORPH_CLOSE, np.ones((5, 5), np.uint8))
    n, lab, st, cen = cv2.connectedComponentsWithStats(m)
    out, road = [], np.zeros_like(m)
    for i in range(1, n):
        x, y, w, hh, a = st[i]
        if a > 20000: road[lab == i] = 255; continue
        if a < 1200: continue
        if any(math.hypot(cen[i][0] - sx, cen[i][1] - sy) < 40 for sx, sy in SKIP): continue
        pts = np.column_stack(np.where(lab == i))[:, ::-1].astype(np.float32)
        out.append(cv2.minAreaRect(pts))
    for e in EXTRA:
        out.append((e["c"], e["size"], e["rot"]))
    return out, m, road


def concrete(hsv):
    h, s, v = cv2.split(hsv)
    return ((h >= 160) & (h <= 185) & (s >= 25) & (s <= 60) & (v >= 120)).astype(np.uint8)


def front_of(rect, conc, centre_of_circle=(229, 83)):
    """The side of the roof with the most pale concrete just outside it (driveway and path)."""
    (cx, cy), (w, d), ang = rect
    t = math.radians(ang); ax = np.array([math.cos(t), math.sin(t)]); ay = np.array([-math.sin(t), math.cos(t)])
    best, bs = None, -1
    for vec, half in ((ax, w / 2), (-ax, w / 2), (ay, d / 2), (-ay, d / 2)):
        perp = np.array([-vec[1], vec[0]]); span = (d if abs(vec @ ax) > .5 else w) / 2
        score = 0
        for k in range(4, 22):
            for u in np.linspace(-span * .8, span * .8, 15):
                p = np.array([cx, cy]) + vec * (half + k) + perp * u
                x, y = int(p[0]), int(p[1])
                if 0 <= x < conc.shape[1] and 0 <= y < conc.shape[0]: score += conc[y, x]
        if score > bs: best, bs = vec, score
    return best, bs


def main():
    im, hsv = load(); rects, mask, road = roofs(im, hsv); conc = concrete(hsv)
    houses = []
    for rect in rects:
        (cx, cy), (w, d), ang = rect
        f, score = front_of(rect, conc)
        for (fx_, fy_), how in FRONT.items():
            if math.hypot(cx - fx_, cy - fy_) < 25:
                t_ = math.radians(ang); axes = [np.array(v) for v in ((math.cos(t_), math.sin(t_)), (-math.cos(t_), -math.sin(t_)),
                                                                   (-math.sin(t_), math.cos(t_)), (math.sin(t_), -math.cos(t_)))]
                want = np.array((CIRCLE[0] - cx, CIRCLE[1] - cy)) if how == "circle" else np.array(how, float)
                f = max(axes, key=lambda a_: float(a_ @ want / np.linalg.norm(want)))
        # roof size along (right, front) axes of the house
        r = np.array([f[1], -f[0]])
        t = math.radians(ang); ax = np.array([math.cos(t), math.sin(t)])
        along_front = w if abs(f @ ax) > .5 else d
        across = d if abs(f @ ax) > .5 else w
        houses.append(dict(cx=round(cx, 1), cy=round(cy, 1), w=round(float(across), 1), d=round(float(along_front), 1),
                           fx=round(float(f[0]), 3), fy=round(float(f[1]), 3), score=int(score)))
    houses.sort(key=lambda h: (round(h["cy"] / 120), h["cx"]))
    for i, h in enumerate(houses):
        h["id"] = i + 1
        h["base"] = math.hypot(h["cx"] - BASE_AT[0], h["cy"] - BASE_AT[1]) < 30
    json.dump(houses, open(os.path.join(OUT, "houses.json"), "w"), indent=0)
    # cost grid
    H, W = im.shape[:2]; gh, gw = (H + CELL - 1) // CELL, (W + CELL - 1) // CELL
    cost = np.full((H, W), 2, np.uint8)                                # lawn
    hh_, ss_, vv_ = cv2.split(hsv)
    cost[(hh_ >= 35) & (hh_ <= 70) & (vv_ < 70)] = 0                   # trees
    cost[(hh_ >= 80) & (hh_ <= 110) & (ss_ > 60)] = 0                  # pools
    cost[cv2.dilate(conc, np.ones((3, 3), np.uint8)) > 0] = 1          # paths and drives
    cost[road > 0] = 1                                                 # streets
    roof = np.zeros((H, W), np.uint8)
    for (c, sz, ang) in rects:
        cv2.fillPoly(roof, [cv2.boxPoints((c, sz, ang)).astype(np.int32)], 1)
    cost[roof > 0] = 0                                                 # roofs
    small = cv2.resize(cost, (gw, gh), interpolation=cv2.INTER_NEAREST)
    # a cell is blocked if more than a third of its pixels are
    blocked = cv2.resize((cost == 0).astype(np.float32), (gw, gh), interpolation=cv2.INTER_AREA) > 0.34
    small[blocked] = 0
    rows = ["".join(str(int(x)) for x in row) for row in small]
    json.dump(dict(cell=CELL, w=gw, h=gh, rows=rows), open(os.path.join(OUT, "nav.json"), "w"))
    print(len(houses), "houses", sum(1 for h in houses if h["base"]), "base")
    if "--debug" in sys.argv:
        o = im.copy()
        tint = np.zeros_like(o); tint[cost == 0] = (0, 0, 255); tint[cost == 1] = (255, 200, 0)
        o = cv2.addWeighted(o, .75, tint, .25, 0)
        for h in houses:
            c = (int(h["cx"]), int(h["cy"]))
            cv2.circle(o, c, 4, (0, 255, 255), -1)
            cv2.arrowedLine(o, c, (int(c[0] + h["fx"] * 45), int(c[1] + h["fy"] * 45)), (0, 255, 0), 2, tipLength=.3)
            cv2.putText(o, str(h["id"]), (c[0] - 8, c[1] + 18), cv2.FONT_HERSHEY_SIMPLEX, .5, (255, 255, 255), 2)
        cv2.imwrite(sys.argv[sys.argv.index("--debug") + 1], o)


main()
