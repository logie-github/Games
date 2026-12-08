#!/usr/bin/env python3
"""Builds app/src/main/assets/house_rooms/world.json and dots.json from tools/house_rooms.py.

Each plate's camera is fitted from its straight lines (camera_fit.py, cached in house_room_cameras.json) and set at
the height that makes the room's reference object (a door, a dresser) its real size. The floor is then a metric
plane like the base rooms: walk areas, the way in and a navigation grid per room.

  python3 tools/build_house_rooms.py [--refit] [--check OUT_DIR]   --check writes contact sheets of the result
"""
import json, math, os, sys
import cv2, numpy as np
import camera_fit
from build_scenes import inside, rle
from build_rooms import Lens, CELL, PITCHES
from house_rooms import ROOMS

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(os.path.dirname(HERE), "app", "src", "main", "assets", "house_rooms")
FITS = os.path.join(HERE, "house_room_cameras.json")


def height_from(fit, ref):
    """Camera height at which something ref[3] metres tall standing at pixel (ref[0], ref[1]) tops out at y = ref[2]."""
    x, yb, yt, metres = ref; lo, hi = 0.6, 3.2
    for _ in range(40):
        h = (lo + hi) / 2; L = Lens(dict(fit, cam_h=h)); top = L.pixel(L.ground((x, yb)), metres)[1]
        if top < yt: lo = h          # drawn too tall: the camera is higher than this
        else: hi = h
    return round((lo + hi) / 2, 2)


def fit_shifted(name):
    """camera_fit.fit with one more unknown: the height of the principal point. These plates are drawn like shift-lens
    shots (the horizon well above the middle while verticals stay upright), which a centred lens cannot explain."""
    img = cv2.imread(os.path.join(OUT, name + ".webp")); h, w = img.shape[:2]
    segs = camera_fit.segments(img); wt = np.hypot(segs[:, 2] - segs[:, 0], segs[:, 3] - segs[:, 1])
    sc = lambda p, tol=1.5: camera_fit.score(segs, wt, (w / 2, p[4]), p[:4], tol)
    best, bs = None, -1
    for f in np.geomspace(700, 2400, 8):
        for pitch in np.radians(np.arange(-2, 15, 2.0)):
            for cy in h / 2 + np.arange(-250, 51, 50.0):
                for yaw in np.radians(np.arange(0, 90, 2.0)):
                    p = (f, pitch, 0.0, yaw, cy); s = sc(p, 3.0)
                    if s > bs: best, bs = p, s
    p = np.array(best); step = np.array([best[0] * 0.08, math.radians(1.5), math.radians(1.0), math.radians(1.5), 25.0]); cur = sc(p)
    for _ in range(70):
        moved = False
        for k in range(5):
            for sgn in (1, -1):
                q = p.copy(); q[k] += sgn * step[k]; s = sc(q)
                if s > cur: p, cur, moved = q, s, True
        if not moved: step *= 0.6
    f, pitch, roll, yaw, cy = map(float, p); hz = cy - f * math.tan(pitch)
    y = math.degrees(yaw) % 90
    if min(y, 90 - y) < 6:
        # one vanishing point on the horizon says nothing about the focal length: take an ordinary one, keeping
        # the horizon and the point the verticals meet at where they are
        f2 = 1250.0
        if abs(pitch) > 1e-3:
            D = f * (math.tan(pitch) + 1 / math.tan(pitch)); pitch = 0.5 * math.asin(max(-1.0, min(1.0, 2 * f2 / D)))
        f, cy = f2, hz + f2 * math.tan(pitch)
    ang = camera_fit.seg_angles(segs, (w / 2, cy), f, camera_fit.axes(pitch, roll, yaw))
    return dict(f=f, pitch=pitch, roll=roll, yaw=yaw, cy=cy, width=w, height=h, horizon=hz,
                explained=float(wt[ang.min(axis=1) < 1.5].sum() / wt.sum()))


def fits(refit=False):
    done = json.load(open(FITS)) if os.path.exists(FITS) and not refit else {}
    for r in ROOMS:
        if r["id"] not in done:
            done[r["id"]] = fit_shifted(r["id"]); print("fitted", r["id"], "horizon %.0f f %.0f explained %.2f" % tuple(done[r["id"]][k] for k in ("horizon", "f", "explained")), flush=True)
            json.dump(done, open(FITS, "w"), indent=1)
    for r in ROOMS:
        d = done[r["id"]]; d.setdefault("cy_fit", d["cy"]); d.setdefault("horizon_fit", d["horizon"])
        d["cy"], d["horizon"] = d["cy_fit"], d["horizon_fit"]; d["cam_h"] = height_from(d, r["ref"])
        if r.get("cam") or not 1.0 <= d["cam_h"] <= 1.7:
            # the fitted horizon puts the camera somewhere no one would hold it: keep the reference object its
            # real size where it stands and move the horizon to where a camera at a sensible height would see it
            x, yb, yt, metres = r["ref"]; want = r.get("cam") or 1.35
            lo, hi = -500.0, 500.0
            for _ in range(30):
                mid = (lo + hi) / 2; t = dict(d, cy=d["cy_fit"] + mid, horizon=d["horizon_fit"] + mid)
                if height_from(t, r["ref"]) > want: lo = mid      # camera too high: the horizon must come down
                else: hi = mid
            d["cy"], d["horizon"] = d["cy_fit"] + mid, d["horizon_fit"] + mid; d["cam_h"] = height_from(d, r["ref"])
    json.dump(done, open(FITS, "w"), indent=1)
    return done


def battle_stands(L, m, c, px, door):
    """Where a fight is staged on the plate: two spots for the player's side and four for the other, each [x, y, h]
    as shares of the plate (feet, and the height of a 1.75 m figure there). The fight screen shows a band 0.66 of the
    plate tall, so the spots are picked from the band that holds the most floor, the sides are split across the
    picture (or by depth where the floor is narrow), and the spots on a side are kept apart."""
    rows, cols = m.shape; pad = np.pad(m, 1)
    core = np.ones_like(m)
    for dj in (0, 1, 2):
        for di in (0, 1, 2): core &= pad[dj:dj + rows, di:di + cols]
    jj, ii = np.nonzero(m)
    def cands(mask):
        out = []
        for k in range(len(c)):
            if not mask[jj[k], ii[k]]: continue
            x, y = px[k][0] / L.w, px[k][1] / L.ht; h = (px[k][1] - L.pixel(tuple(c[k]), 1.75)[1]) / L.ht
            if 0.07 <= x <= 0.93 and 0.14 <= h <= 0.62 and y - h >= 0.01 and y <= 0.97: out.append((x, y, h))
        return np.array(out).reshape(-1, 3)
    a = cands(core)
    if len(a) < 12: a = cands(m)
    if len(a) == 0: return None
    best = None
    for B in np.arange(0.97, 0.5, -0.02):
        k = (a[:, 1] <= B) & (a[:, 1] - a[:, 2] >= B - 0.66)
        if best is None or k.sum() > best.sum() * 1.15: best = k
    if best.sum() >= 6: a = a[best]
    xs = a[:, 0]; lo, hi = xs.min(), xs.max()
    dx = L.pixel(tuple(door))[0] / L.w
    if hi - lo >= 0.3:
        left = dx < (lo + hi) / 2
        near = a[xs <= lo + (hi - lo) * 0.3] if left else a[xs >= hi - (hi - lo) * 0.3]
        far = a[xs >= lo + (hi - lo) * 0.56] if left else a[xs <= hi - (hi - lo) * 0.56]
    else:
        ys = a[:, 1]; y0, y1 = ys.min(), ys.max()
        near = a[ys >= y1 - (y1 - y0) * 0.4]; far = a[ys <= y0 + (y1 - y0) * 0.5]
    if len(near) == 0: near = a
    if len(far) == 0: far = a
    def spread(q, n):
        d = lambda u, v: np.hypot((u[:, 0] - v[0]) * 1448, (u[:, 1] - v[1]) * 1086 * 1.6)
        pick = [int(np.argmin(d(q, q.mean(0))))]
        while len(pick) < n:
            dist = np.min([d(q, q[k]) for k in pick], 0); pick.append(int(np.argmax(dist)))
        return [[round(float(v), 4) for v in q[k]] for k in pick]
    return dict(p=spread(near, 2), e=spread(far, 4))


def build(refit=False):
    cams, areas, lenses, dots, stands = [], [], {}, {}, {}; fit = fits(refit)
    for r in ROOMS:
        L = lenses[r["id"]] = Lens(fit[r["id"]])
        walk = [[list(p) for p in poly] for poly in r["walk"]]; holes = [[list(p) for p in poly] for poly in r["holes"]]
        cams.append(dict(id=r["id"], name="BACKYARD" if r["id"].startswith("yard_") else "GARAGE" if r["id"].startswith("garage_") else "BATHROOM" if r["id"].startswith("bath_") else "LIVING ROOM" if r["id"].startswith("living_") else "MASTER BEDROOM" if r["id"].startswith("master_") else "KITCHEN" if r["id"].startswith("kitchen_") else "KIDS' BEDROOM", image=r["id"] + ".webp", width=L.w, height=L.ht, area=r["id"],
                         ground=[float(v) for v in L.G.ravel()], proj=[float(v) for v in L.P.ravel()], eye=[0.0, 0.0, L.h], lean=1.0,
                         horizon=L.horizon, r=1.75 / L.h, nadir=None, sprites="mid", depthStretch=2.0, trueHeading=True,
                         walk=walk, holes=holes, occluders=[]))
        g = np.array([L.ground(p) for poly in r["walk"] for p in poly])
        x0, y0 = np.floor(g.min(0) / CELL) * CELL; cols, rows = (np.ceil((g.max(0) - [x0, y0]) / CELL)).astype(int) + 1
        m = np.zeros((rows, cols), np.uint8)
        for j in range(rows):
            for i in range(cols):
                x, y = L.pixel((x0 + (i + .5) * CELL, y0 + (j + .5) * CELL))
                m[j, i] = inside(walk, x, y) and not inside(holes, x, y)
        # the way in, pulled onto the nearest open cell
        e = np.array(L.ground(r["exit"])); jj, ii = np.nonzero(m)
        c = np.c_[x0 + (ii + .5) * CELL, y0 + (jj + .5) * CELL]; e = c[np.argmin(((c - e) ** 2).sum(1))]
        areas.append(dict(id=r["id"], metric=True, cell=CELL, x0=float(x0), y0=float(y0), cols=int(cols), rows=int(rows), runs=rle(m),
                          exits=dict(door=[float(e[0]), float(e[1])]), seats=[]))
        # each dot also gets the floor spot to use it from: the open cell that looks nearest to it in the picture
        px = np.array([L.pixel(tuple(p)) for p in c])
        st = battle_stands(L, m, c, px, e)
        if st: stands[r["id"]] = st
        def stand(x, y): k = int(np.argmin(((px - [x, y]) ** 2).sum(1))); return [round(float(c[k][0]), 3), round(float(c[k][1]), 3)]
        dots[r["id"]] = [dict(id=i, name=n, x=round(x / L.w, 4), y=round(y / L.ht, 4), stand=stand(x, y)) for i, n, x, y in r["dots"]]
    with open(os.path.join(OUT, "world.json"), "w") as f:
        json.dump(dict(cameras=cams, areas=areas, links=[], spawns=[r["id"] + ".door" for r in ROOMS], pitches=PITCHES), f, separators=(",", ":"))
    with open(os.path.join(OUT, "dots.json"), "w") as f: json.dump(dots, f, separators=(",", ":"))
    with open(os.path.join(OUT, "stands.json"), "w") as f: json.dump(stands, f, separators=(",", ":"))
    lenses["stands"] = stands
    return cams, areas, lenses


def check(cams, areas, lenses, out):
    os.makedirs(out, exist_ok=True); tiles = []
    for c, a, r in zip(cams, areas, ROOMS):
        L = lenses[c["id"]]; img = cv2.imread(os.path.join(OUT, c["image"])); ov = img.copy()
        for p in c["walk"]: cv2.fillPoly(ov, [np.int32(p)], (60, 220, 60))
        for p in c["holes"]: cv2.fillPoly(ov, [np.int32(p)], (60, 60, 220))
        img = cv2.addWeighted(img, 0.6, ov, 0.4, 0)
        def person(g):                                   # a 1.75 m figure standing at ground point g
            f, hd = L.pixel(g), L.pixel(g, 1.75); w = abs(f[1] - hd[1]) * 0.17
            cv2.rectangle(img, (int(f[0] - w), int(hd[1])), (int(f[0] + w), int(f[1])), (0, 255, 255), 3)
        person(a["exits"]["door"])
        pts = np.array([p for poly in c["walk"] for p in poly], float); person(L.ground(pts.mean(0)))
        far = min((p for poly in c["walk"] for p in poly), key=lambda p: p[1]); person(L.ground((far[0] + 15, far[1] + 25)))
        for i, n, x, y in r["dots"]:
            cv2.circle(img, (x, y), 30, (20, 20, 30), -1); cv2.circle(img, (x, y), 30, (255, 255, 255), 3); cv2.circle(img, (x, y), 9, (255, 255, 255), -1)
            cv2.putText(img, n, (x - 60, y + 62), cv2.FONT_HERSHEY_SIMPLEX, 0.9, (255, 255, 255), 2)
        for key, col in (("p", (255, 160, 0)), ("e", (0, 0, 255))):
            for x, y, h in lenses["stands"].get(c["id"], {}).get(key, []):
                X, Y, H = x * L.w, y * L.ht, h * L.ht
                cv2.rectangle(img, (int(X - H * .17), int(Y - H)), (int(X + H * .17), int(Y)), col, 5)
        cv2.putText(img, "%s  cam %.2f m" % (c["id"], L.h), (20, 40), cv2.FONT_HERSHEY_SIMPLEX, 1.1, (255, 255, 255), 3)
        tiles.append(cv2.resize(img, (724, 543)))
    for k in range(0, len(tiles), 6):
        t = tiles[k:k + 6]
        while len(t) % 2: t.append(np.zeros_like(t[0]))
        cv2.imwrite(os.path.join(out, "house_rooms_%d.jpg" % (k // 6 + 1)), np.vstack([np.hstack(t[i:i + 2]) for i in range(0, len(t), 2)]), [cv2.IMWRITE_JPEG_QUALITY, 82])


if __name__ == "__main__":
    cams, areas, lenses = build("--refit" in sys.argv)
    if "--check" in sys.argv: check(cams, areas, lenses, sys.argv[sys.argv.index("--check") + 1])
    for c, a in zip(cams, areas): print(c["id"], "camera %.2f m" % c["eye"][2], "grid", a["cols"], "x", a["rows"])
