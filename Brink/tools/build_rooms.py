#!/usr/bin/env python3
"""Builds app/src/main/assets/rooms/world.json from tools/rooms.py (walkable areas of the room views).

  python3 tools/build_rooms.py [--check OUT.png]   also writes a contact sheet of the walk areas
"""
import json, os, sys
import cv2, numpy as np
from PIL import Image
from build_scenes import image_mask, rle
from rooms import ROOMS, LINKS, SPAWNS

OUT = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "app", "src", "main", "assets", "rooms")

def build():
    cams, areas = [], []
    for r in ROOMS:
        w, h = Image.open(os.path.join(OUT, r["id"] + ".webp")).size
        cams.append(dict(id=r["id"], name=r["name"], image=r["id"] + ".webp", width=w, height=h, area=r["id"],
                         ground=None, proj=None, eye=None, lean=1.0, horizon=[list(p) for p in r["horizon"]], r=r["r"],
                         nadir=None, sprites=r["sprites"], depthStretch=r["depth_stretch"],
                         walk=[[list(p) for p in poly] for poly in r["walk"]],
                         holes=[[list(p) for p in poly] for poly in r["holes"]],
                         occluders=[dict(id=o["id"], poly=[list(p) for p in o["poly"]], front=o["front"], base=[list(p) for p in o["base"]]) for o in r.get("occluders", [])]))
        m = image_mask(cams[-1])
        areas.append(dict(id=r["id"], metric=False, cell=6, x0=0, y0=0, cols=m.shape[1], rows=m.shape[0], runs=rle(m),
                          exits={k: list(v) for k, v in r["exits"].items()},
                          seats=[dict(id=t["id"], foot=list(t["foot"]), facing=list(t["facing"]), pose=t["pose"], excl=t["excl"]) for t in r["seats"]]))
    with open(os.path.join(OUT, "world.json"), "w") as f:
        json.dump(dict(cameras=cams, areas=areas, links=[dict(a=a, b=b, seconds=s) for a, b, s in LINKS], spawns=SPAWNS), f, separators=(",", ":"))
    return cams

if __name__ == "__main__":
    cams = build()
    if "--check" in sys.argv:
        tiles = []
        for c, r in zip(cams, ROOMS):
            img = cv2.imread(os.path.join(OUT, c["image"])); ov = img.copy()
            for p in c["walk"]: cv2.fillPoly(ov, [np.int32(p)], (60, 220, 60))
            for p in c["holes"]: cv2.fillPoly(ov, [np.int32(p)], (60, 60, 220))
            tiles.append(cv2.resize(cv2.addWeighted(img, 0.55, ov, 0.45, 0), (480, 360)))
        while len(tiles) % 3: tiles.append(np.zeros_like(tiles[0]))
        cv2.imwrite(sys.argv[sys.argv.index("--check") + 1], np.vstack([np.hstack(tiles[i:i + 3]) for i in range(0, len(tiles), 3)]))
    for c in cams: print(c["id"], c["width"], "x", c["height"])
