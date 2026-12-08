#!/usr/bin/env python3
"""Builds app/src/main/assets/rooms/world.json from tools/rooms.py and the fitted cameras (room_cameras.json).

Every room is a calibrated lens over a metric floor: the area grid, exits and seats are stored in ground
metres, the walk polygons in plate pixels.

  python3 tools/build_rooms.py [--check OUT.png]   also writes a contact sheet of the walk areas and a floor grid
"""
import json, math, os, sys
import cv2, numpy as np
from PIL import Image
from build_scenes import inside, rle
from camera_fit import camera, FITS
from rooms import ROOMS, LINKS, SPAWNS

OUT = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "app", "src", "main", "assets", "rooms")
CELL = 0.1
PITCHES = dict(low=6.0, lowmid=17.0, mid=28.0)      # the human atlases (tools/bake_humans.py)


class Lens:
    def __init__(self, fit):
        self.h = fit["cam_h"]; self.K, (d1, d2, up), self.G, self.P = camera(fit, self.h)
        self.R = np.c_[d1, d2, up]; self.Kinv = np.linalg.inv(self.K)
        self.w, self.ht = fit["width"], fit["height"]
        self.horizon = [[0, float(self.hy(0))], [self.w, float(self.hy(self.w))]]

    def hy(self, x):
        l = np.cross(self.K @ self.R[:, 0], self.K @ self.R[:, 1])   # line through the two horizontal vanishing points
        return -(l[0] * x + l[2]) / l[1]

    def ground(self, px, z=0.0):
        """Plate pixel -> ground (x, y) of the point at height z seen there."""
        d = self.R.T @ (self.Kinv @ np.array([px[0], px[1], 1.0])); t = (z - self.h) / d[2]
        return [float(d[0] * t), float(d[1] * t)]

    def pixel(self, g, z=0.0):
        q = self.P @ np.array([g[0], g[1], z, 1.0]); return [float(q[0] / q[2]), float(q[1] / q[2])]


def build():
    fits = json.load(open(FITS)); cams, areas, lenses = [], [], {}
    for r in ROOMS:
        L = lenses[r["id"]] = Lens(fits[r["id"]])
        walk = [[list(p) for p in poly] for poly in r["walk"]] + [[L.pixel(p) for p in poly] for poly in r.get("walk_m", [])]
        holes = [[list(p) for p in poly] for poly in r["holes"]]
        cams.append(dict(id=r["id"], name=r["name"], image=r["id"] + ".webp", width=L.w, height=L.ht, area=r["id"],
                         ground=[float(v) for v in L.G.ravel()], proj=[float(v) for v in L.P.ravel()], eye=[0.0, 0.0, L.h], lean=1.0,
                         horizon=L.horizon, r=1.75 / L.h, nadir=None, sprites="mid", depthStretch=2.0, trueHeading=True,
                         walk=walk, holes=holes,
                         occluders=[dict(id=o["id"], poly=[list(p) for p in o["poly"]], front=o["front"], base=[list(p) for p in o["base"]]) for o in r.get("occluders", [])]))
        # metric grid over the floor the walk polygons cover
        g = np.array([L.ground(p) for poly in r["walk"] for p in poly] + [list(p) for poly in r.get("walk_m", []) for p in poly])
        x0, y0 = np.floor(g.min(0) / CELL) * CELL; cols, rows = (np.ceil((g.max(0) - [x0, y0]) / CELL)).astype(int) + 1
        m = np.zeros((rows, cols), np.uint8)
        for j in range(rows):
            for i in range(cols):
                x, y = L.pixel((x0 + (i + .5) * CELL, y0 + (j + .5) * CELL))
                m[j, i] = inside(walk, x, y) and not inside(holes, x, y)
        seats = []
        for t in r["seats"]:
            foot = L.ground(t["at"], t["height"]); fp = L.pixel(foot)
            ahead = L.ground((fp[0] + t["facing"][0] * 8, fp[1] + t["facing"][1] * 8))
            d = np.array(ahead) - foot; d /= np.linalg.norm(d)
            seats.append(dict(id=t["id"], foot=foot, facing=[float(d[0]), float(d[1])], pose=t["pose"], excl=t["excl"], cover=t.get("cover", []), **({"scale": t["scale"]} if "scale" in t else {})))
        exits = {k: L.ground(v) for k, v in r["exits"].items()}; exits.update({k: list(v) for k, v in r.get("exits_m", {}).items()})
        areas.append(dict(id=r["id"], metric=True, cell=CELL, x0=float(x0), y0=float(y0), cols=int(cols), rows=int(rows), runs=rle(m),
                          exits=exits, seats=seats))
    with open(os.path.join(OUT, "world.json"), "w") as f:
        json.dump(dict(cameras=cams, areas=areas, links=[dict(a=a, b=b, seconds=s) for a, b, s in LINKS], spawns=SPAWNS, pitches=PITCHES),
                  f, separators=(",", ":"))
    return cams, areas, lenses


if __name__ == "__main__":
    cams, areas, lenses = build()
    if "--check" in sys.argv:
        tiles = []
        for c, a in zip(cams, areas):
            L = lenses[c["id"]]; img = cv2.imread(os.path.join(OUT, c["id"] + "_day.webp")); ov = img.copy()
            for p in c["walk"]: cv2.fillPoly(ov, [np.int32(p)], (60, 220, 60))
            for p in c["holes"]: cv2.fillPoly(ov, [np.int32(p)], (60, 60, 220))
            img = cv2.addWeighted(img, 0.6, ov, 0.4, 0)
            for i in np.arange(-8, 8.01, 1.0):                       # metre grid on the floor
                for a0, b0 in (((i, -8), (i, 8)), ((-8, i), (8, i))):
                    pts = []
                    for t in np.linspace(0, 1, 65):
                        g = (a0[0] + (b0[0] - a0[0]) * t, a0[1] + (b0[1] - a0[1]) * t); q = L.P @ np.array([g[0], g[1], 0, 1.0])
                        pts.append((int(q[0] / q[2]), int(q[1] / q[2])) if q[2] > 0.1 else None)
                    for p, q in zip(pts, pts[1:]):
                        if p and q and max(map(abs, p + q)) < 5000: cv2.line(img, p, q, (0, 255, 255), 1)
            tiles.append(cv2.resize(img, (724, 543)))
        while len(tiles) % 2: tiles.append(np.zeros_like(tiles[0]))
        cv2.imwrite(sys.argv[sys.argv.index("--check") + 1], np.vstack([np.hstack(tiles[i:i + 2]) for i in range(0, len(tiles), 2)]))
    for c, a in zip(cams, areas): print(c["id"], "camera %.2f m" % c["eye"][2], "grid", a["cols"], "x", a["rows"])
