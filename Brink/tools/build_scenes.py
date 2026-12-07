#!/usr/bin/env python3
"""Builds app assets from tools/scenes.py and renders review overlays.

  python3 tools/build_scenes.py            -> app/src/main/assets/feeds/world.json
  python3 tools/build_scenes.py --map OUT.png   also writes a top-down map of the front area
"""
import json, os, sys
import cv2, numpy as np
from scenes import CAMERAS, LINKS, SPAWNS, FRONT_EXITS, FRONT_BLOCKED, FRONT_EXTRA
import ground

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ASSETS = os.path.join(ROOT, "app", "src", "main", "assets", "feeds")
ART = ASSETS   # the plates live with the app assets

def grabcut_mask(img, m, band=7):
    """Object mask from a rough mask: pixels well inside stay object, pixels well outside
    stay background, and GrabCut decides the band in between from colour."""
    h, w = img.shape[:2]; k = np.ones((3, 3), np.uint8)
    sure_fg = cv2.erode(m, k, iterations=band); maybe = cv2.dilate(m, k, iterations=band)
    mask = np.full((h, w), cv2.GC_BGD, np.uint8)
    mask[maybe > 0] = cv2.GC_PR_BGD; mask[m > 0] = cv2.GC_PR_FGD; mask[sure_fg > 0] = cv2.GC_FGD
    ys, xs = np.nonzero(maybe); pad = 40
    x0, y0, x1, y1 = max(0, xs.min()-pad), max(0, ys.min()-pad), min(w, xs.max()+pad), min(h, ys.max()+pad)
    sub, subm = img[y0:y1, x0:x1].copy(), mask[y0:y1, x0:x1].copy()
    if not ((subm == cv2.GC_FGD).any() or (subm == cv2.GC_PR_FGD).any()): return m
    cv2.grabCut(sub, subm, None, np.zeros((1, 65)), np.zeros((1, 65)), 8, cv2.GC_INIT_WITH_MASK)
    out = np.zeros((h, w), np.uint8)
    out[y0:y1, x0:x1] = ((subm == cv2.GC_FGD) | (subm == cv2.GC_PR_FGD)).astype(np.uint8)
    return out

def outline(img, o, done={}):
    """Final cut-out polygon of an occluder.
    Straight hand-drawn edges are first slid onto the nearest colour boundary (snap);
    `refine=True` then re-segments the whole outline by colour, and
    `refine=[(x0,y0,x1,y1), ...]` does so only inside those boxes."""
    h, w = img.shape[:2]
    poly = o["poly"]
    s = o.get("snap", 14)
    if s and o.get("refine") is not True: poly = snap(img, poly, s)
    r = o.get("refine"); minus = [done[i] for i in o.get("minus", [])]
    if not r and not minus: return poly
    m = np.zeros((h, w), np.uint8); cv2.fillPoly(m, [np.int32(np.round(poly))], 1)
    out = m
    if r:
        g = grabcut_mask(img, m, o.get("band", 7))
        if r is True: out = g
        else:
            out = m.copy()
            for x0, y0, x1, y1 in r: out[y0:y1, x0:x1] = g[y0:y1, x0:x1]
    k = np.ones((3, 3), np.uint8)
    out = cv2.morphologyEx(cv2.morphologyEx(out, cv2.MORPH_CLOSE, k, iterations=2), cv2.MORPH_OPEN, k)
    for other in minus:
        om = np.zeros((h, w), np.uint8); cv2.fillPoly(om, [np.int32(np.round(other))], 1); out[om > 0] = 0
    cs, _ = cv2.findContours(out, cv2.RETR_EXTERNAL, cv2.CHAIN_APPROX_SIMPLE)
    if not cs: return poly
    c = max(cs, key=cv2.contourArea)
    if cv2.contourArea(c) < 0.4 * cv2.contourArea(np.int32(poly)): return poly
    c = cv2.approxPolyDP(c, 0.8, True).reshape(-1, 2)
    return [(int(px), int(py)) for px, py in c]

def snap(img, poly, search=14, closed=True):
    """Slide each straight edge of a hand-drawn outline sideways onto the strongest colour
    boundary within `search` px, then rebuild the corners where the moved edges meet."""
    h, w = img.shape[:2]
    lab = cv2.GaussianBlur(cv2.cvtColor(img, cv2.COLOR_BGR2LAB), (0, 0), 1.0).astype(np.float32)
    P = np.array(poly, np.float32); n = len(P)
    def on_border(q): return q[0] <= 1 or q[1] <= 1 or q[0] >= w - 2 or q[1] >= h - 2
    def sample(pts):
        x = np.clip(pts[:, 0], 0, w - 1).astype(int); y = np.clip(pts[:, 1], 0, h - 1).astype(int)
        return lab[y, x]
    lines = []
    for i in range(n if closed else n - 1):
        a, b = P[i], P[(i + 1) % n]; d = b - a; L = float(np.hypot(*d))
        if L < 1e-3: lines.append((a, d, 0.0)); continue
        nrm = np.array([-d[1], d[0]]) / L; best = 0.0
        if L >= 10 and not (on_border(a) and on_border(b)):
            t = np.linspace(0.12, 0.88, max(6, int(L / 2)))[:, None]; pts = a + d * t
            scores = []
            for k in range(-search, search + 1):
                q = pts + nrm * k
                diff = np.linalg.norm(sample(q + nrm * 2) - sample(q - nrm * 2), axis=1)
                scores.append(np.median(diff) - 0.25 * abs(k))
            k = int(np.argmax(scores)) - search
            if scores[k + search] > scores[search] + 2.0: best = float(k)
        lines.append((a + nrm * best, d, best))
    out = []
    for i in range(n):
        if not closed and i in (0, n - 1):
            a, d, k = lines[0] if i == 0 else lines[-1]
            out.append(tuple(a) if i == 0 else tuple(a + d)); continue
        (a1, d1, k1), (a2, d2, k2) = lines[i - 1], lines[i]
        q = P[i]
        if on_border(q) and k1 == 0 and k2 == 0: out.append(tuple(q)); continue
        den = d1[0] * d2[1] - d1[1] * d2[0]
        if abs(den) > 0.2 * np.hypot(*d1) * np.hypot(*d2) and np.hypot(*d1) > 0 and np.hypot(*d2) > 0:
            t = ((a2[0] - a1[0]) * d2[1] - (a2[1] - a1[1]) * d2[0]) / den; r = a1 + d1 * t
        else:
            r = (a1 + d1 + a2) / 2
        if np.hypot(*(r - q)) > 2.0 * search: r = q
        if on_border(q):   # stay on the frame edge it was drawn on
            if q[0] <= 1 or q[0] >= w - 2: r = np.array([q[0], r[1]])
            if q[1] <= 1 or q[1] >= h - 2: r = np.array([r[0], q[1]])
        out.append((float(np.clip(r[0], 0, w)), float(np.clip(r[1], 0, h))))
    return [(round(float(x), 1), round(float(y), 1)) for x, y in out]

def inside(polys, x, y):
    return any(cv2.pointPolygonTest(np.float32(p), (float(x), float(y)), False) >= 0 for p in polys)

def rle(mask):
    """Row-major run lengths, starting with a closed run."""
    flat = mask.ravel().astype(np.int8); edges = np.flatnonzero(np.diff(flat)) + 1
    runs = np.diff(np.concatenate([[0], edges, [flat.size]])).tolist()
    return runs if flat[0] == 0 else [0] + runs

FRONT_CELL, FRONT_BOUNDS = 0.12, (-14.0, -0.2, 18.0, 22.0)   # metres

def front_mask(cams, Hs):
    """A ground cell is walkable when some front plate shows walkable ground there and no
    plate shows an obstacle there."""
    x0, y0, x1, y1 = FRONT_BOUNDS
    cols, rows = int(round((x1 - x0) / FRONT_CELL)), int(round((y1 - y0) / FRONT_CELL))
    xs = x0 + (np.arange(cols) + 0.5) * FRONT_CELL; ys = y0 + (np.arange(rows) + 0.5) * FRONT_CELL
    X, Y = np.meshgrid(xs, ys); P = np.stack([X.ravel(), Y.ravel(), np.ones(X.size)])
    ok = np.zeros(X.size, bool); bad = np.zeros(X.size, bool)
    for c in cams:
        if c["area"] != "front": continue
        q = Hs[c["id"]] @ P; front = q[2] > 1e-6
        u = np.where(front, q[0] / np.where(front, q[2], 1), -1e6); v = np.where(front, q[1] / np.where(front, q[2], 1), -1e6)
        w, h = c["width"], c["height"]
        walk = np.zeros((h, w), np.uint8); hole = np.zeros((h, w), np.uint8)
        for poly in c["walk"]: cv2.fillPoly(walk, [np.int32(poly)], 1)
        for poly in c["holes"]: cv2.fillPoly(hole, [np.int32(poly)], 1)
        inimg = front & (u >= 0) & (u < w - 1) & (v >= 0) & (v < h - 1)
        ui, vi = np.clip(u, 0, w - 1).astype(int), np.clip(v, 0, h - 1).astype(int)
        ok |= inimg & (walk[vi, ui] > 0) & (hole[vi, ui] == 0); bad |= inimg & (hole[vi, ui] > 0)
    mask = (ok & ~bad).reshape(rows, cols).astype(np.uint8)
    for poly in FRONT_EXTRA: cv2.fillPoly(mask, [np.int32([((x - x0) / FRONT_CELL, (y - y0) / FRONT_CELL) for x, y in poly])], 1)
    for poly in FRONT_BLOCKED: cv2.fillPoly(mask, [np.int32([((x - x0) / FRONT_CELL, (y - y0) / FRONT_CELL) for x, y in poly])], 0)
    # keep the one connected piece that contains the lawn
    n, lab = cv2.connectedComponents(mask, connectivity=8)
    keep = lab[int((6.0 - y0) / FRONT_CELL), int((3.0 - x0) / FRONT_CELL)]
    return (lab == keep).astype(np.uint8) if keep else mask

def image_mask(c, cell=6):
    cols, rows = -(-c["width"] // cell), -(-c["height"] // cell)
    m = np.zeros((rows, cols), np.uint8)
    for r in range(rows):
        for q in range(cols):
            x, y = (q + .5) * cell, (r + .5) * cell
            m[r, q] = inside(c["walk"], x, y) and not inside(c["holes"], x, y)
    return m

def build():
    os.makedirs(ASSETS, exist_ok=True)
    Hs = ground.homographies(); hy3 = ground.cam03_horizon(); Ps, eyes = ground.projections()
    cams = []
    for c in CAMERAS:
        img = cv2.imread(os.path.join(ART, c["image"])); h, w = img.shape[:2]
        occ = []; done = {}
        for o in c["occluders"]:
            poly = outline(img, o, done); done[o["id"]] = poly
            occ.append(dict(id=o["id"], poly=[list(p) for p in poly],
                            front=o["base"] == "front",
                            base=[] if o["base"] == "front" else [list(p) for p in o["base"]]))
        horizon = [list(p) for p in c["horizon"]]
        if c["id"] == "cam03": horizon = [[0, round(hy3, 1)], [w, round(hy3, 1)]]
        cams.append(dict(id=c["id"], name=c["name"], image=c["image"], width=w, height=h, area=c["area"],
                         ground=[round(float(v), 9) for v in (Hs[c["id"]] / np.abs(Hs[c["id"]]).max()).ravel()] if c["id"] in Hs else None,
                         proj=[round(float(v), 6) for v in Ps[c["id"]].ravel()] if c["id"] in Ps else None,
                         eye=[round(v, 3) for v in eyes[c["id"]]] if c["id"] in eyes else None, lean=c.get("lean", 1.0),
                         horizon=horizon, r=c["r"],
                         nadir=list(c["nadir"]) if c.get("nadir") else None,
                         sprites=c["sprites"], depthStretch=c["depth_stretch"],
                         walk=[[list(p) for p in (snap(img, poly, c["snap_walk"]) if c.get("snap_walk") else poly)] for poly in c["walk"]],
                         holes=[[list(p) for p in poly] for poly in c.get("holes", [])],
                         occluders=occ))
    areas = []
    fm = front_mask(cams, Hs)
    areas.append(dict(id="front", metric=True, cell=FRONT_CELL, x0=FRONT_BOUNDS[0], y0=FRONT_BOUNDS[1],
                      cols=fm.shape[1], rows=fm.shape[0], runs=rle(fm),
                      exits={k: [round(v, 3) for v in ground.unproject(Hs[cam], *px)] for k, (cam, px) in FRONT_EXITS.items()}))
    for c, src in zip(cams, CAMERAS):
        if c["area"] == "front": continue
        m = image_mask(c)
        areas.append(dict(id=c["area"], metric=False, cell=6, x0=0, y0=0, cols=m.shape[1], rows=m.shape[0], runs=rle(m),
                          exits={k: list(v) for k, v in src["exits"].items()}))
    world = dict(cameras=cams, areas=areas, links=[dict(a=a, b=b, seconds=s) for a, b, s in LINKS], spawns=SPAWNS)
    with open(os.path.join(ASSETS, "world.json"), "w") as f:
        json.dump(world, f, separators=(",", ":"))
    return world

def unrle(a):
    out = np.zeros(a["cols"] * a["rows"], np.uint8); i = 0; v = 0
    for n in a["runs"]: out[i:i + n] = v; i += n; v ^= 1
    return out.reshape(a["rows"], a["cols"])

def front_map(world, path, scale=5):
    """Top-down picture of the shared front area: walkable cells, exits, north up."""
    a = world["areas"][0]; m = unrle(a)
    img = np.full((*m.shape, 3), 40, np.uint8); img[m > 0] = (70, 150, 70)
    img = cv2.resize(img, None, fx=scale, fy=scale, interpolation=cv2.INTER_NEAREST)
    def px(x, y): return (int((x - a["x0"]) / a["cell"] * scale), int((y - a["y0"]) / a["cell"] * scale))
    for x in range(-14, 19, 2): cv2.putText(img, str(x), (px(x, 0)[0], 12), cv2.FONT_HERSHEY_SIMPLEX, .4, (200, 200, 200), 1)
    for y in range(0, 23, 2): cv2.putText(img, str(y), (2, px(0, y)[1]), cv2.FONT_HERSHEY_SIMPLEX, .4, (200, 200, 200), 1)
    for k, (x, y) in a["exits"].items():
        cv2.circle(img, px(x, y), 5, (255, 255, 255), -1); cv2.putText(img, k, (px(x, y)[0] + 7, px(x, y)[1] + 4), cv2.FONT_HERSHEY_SIMPLEX, .45, (255, 255, 255), 1)
    cv2.imwrite(path, img[::-1].copy() if False else img)

# ---- projection rules, mirrored by engine/Scene.kt ----
BODY_M = 1.75
PITCHES = (("low", 6.0), ("mid", 28.0), ("high", 55.0))

def base_y(base, x):
    if x <= base[0][0] and base[0][0] <= base[-1][0]: return base[0][1]
    for (x0, y0), (x1, y1) in zip(base, base[1:]):
        if min(x0, x1) <= x <= max(x0, x1) and x1 != x0: return y0 + (y1 - y0) * (x - x0) / (x1 - x0)
    return base[0][1] if x < base[0][0] else base[-1][1]

def head_of(cam, foot):
    """Image-space height model for cameras without a 3D projection."""
    (ax, ay), (bx, by) = cam["horizon"]; fx, fy = foot
    if cam["nadir"]:
        nx, ny = cam["nadir"]; dx, dy = fx - nx, fy - ny; sF = (dx*dx + dy*dy) ** .5; ux, uy = dx / sF, dy / sF
        den = ux * (by - ay) - uy * (bx - ax)
        invH = 0.0 if abs(den) < 1e-6 else den / ((ax - nx) * (by - ay) - (ay - ny) * (bx - ax))
        s = 1 / (1 / sF + cam["r"] * (invH - 1 / sF))
        return (nx + ux * s, ny + uy * s)
    hy = ay + (by - ay) * (fx - ax) / (bx - ax)
    return (fx, fy - cam["r"] * max(0.0, fy - hy))

def to_image(cam, p):
    """Area position -> plate pixel, or None when behind the lens."""
    if not cam["ground"]: return p
    g = cam["ground"]; w = g[6] * p[0] + g[7] * p[1] + g[8]
    if w <= 1e-6: return None
    return ((g[0] * p[0] + g[1] * p[1] + g[2]) / w, (g[3] * p[0] + g[4] * p[1] + g[5]) / w)

def to_area(cam, px):
    if not cam["ground"]: return px
    v = np.linalg.inv(np.array(cam["ground"]).reshape(3, 3)) @ np.array([px[0], px[1], 1.0])
    return (v[0] / v[2], v[1] / v[2])

def sees(cam, foot, tol=30.0):
    """The foot is on, or within a small tolerance of, ground this plate shows as walkable."""
    if not (-tol <= foot[0] <= cam["width"] + tol and -tol <= foot[1] <= cam["height"] + tol): return False
    if inside(cam["holes"], *foot): return False
    return any(cv2.pointPolygonTest(np.float32(p), (float(foot[0]), float(foot[1])), True) >= -tol for p in cam["walk"])

def view(cam, p):
    """(foot, head, sprite set) of an actor standing at area position p, or None if not in view."""
    foot = to_image(cam, p)
    if foot is None or not sees(cam, foot): return None
    if cam["proj"]:
        P = np.array(cam["proj"]).reshape(3, 4); h = P @ np.array([p[0], p[1], BODY_M, 1.0])
        if h[2] <= 1e-6: return None
        dx, dy = h[0] / h[2] - foot[0], h[1] / h[2] - foot[1]; L = (dx * dx + dy * dy) ** .5
        if L < 1e-3: return None
        k = cam["lean"]; ux, uy = dx / L * k, dy / L * k - (1 - k); n = (ux * ux + uy * uy) ** .5
        head = (foot[0] + ux / n * L, foot[1] + uy / n * L)
        ex, ey, ez = cam["eye"]; elev = np.degrees(np.arctan2(ez - BODY_M / 2, ((p[0] - ex) ** 2 + (p[1] - ey) ** 2) ** .5))
        return foot, head, min(PITCHES, key=lambda q: abs(q[1] - elev))[0]
    return foot, head_of(cam, foot), cam["sprites"]

if __name__ == "__main__":
    w = build()
    if "--map" in sys.argv: front_map(w, sys.argv[sys.argv.index("--map") + 1])
    for a in w["areas"]: print(a["id"], a["cols"], "x", a["rows"], "cells,", sorted(a["exits"]))
