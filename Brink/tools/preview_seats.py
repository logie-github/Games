#!/usr/bin/env python3
"""Composites a posed human on every seat of every room, the way FeedView draws them, to check seat placement.

  python3 tools/preview_seats.py OUT.png [model]
"""
import json, math, os, sys
import numpy as np
from PIL import Image, ImageDraw

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
A = os.path.join(ROOT, "app", "src", "main", "assets")
w = json.load(open(os.path.join(A, "rooms", "world.json")))
hm = json.load(open(os.path.join(A, "humans", "humans.json")))
model = sys.argv[2] if len(sys.argv) > 2 else "claire"
FW, FH = hm["frame"]; AX, AY = hm["anchor"]
tiles = []
for cam, area in zip(w["cameras"], w["areas"]):
    plate = Image.open(os.path.join(A, "rooms", cam["id"] + "_day.webp")).convert("RGBA")
    pitch = cam["sprites"]; body = hm["bodyPx"][pitch]
    atlas = Image.open(os.path.join(A, "humans", f"{model}_pose_{pitch}.png")).convert("RGBA")
    hz = cam["horizon"]; hy = hz[0][1]
    for seat in area["seats"]:
        fx, fy = seat["foot"]; length = cam["r"] * max(0.0, fy - hy)          # body height in plate px
        dx, dy = seat["facing"]; head = round((math.degrees(math.atan2(dx, dy * cam["depthStretch"])) / 45)) % 8
        col = hm["poses"].index(seat["pose"])
        frame = atlas.crop((col * FW, head * FH, (col + 1) * FW, (head + 1) * FH))
        k = length / body
        frame = frame.resize((round(FW * k), round(FH * k)), Image.BILINEAR)
        plate.alpha_composite(frame, (round(fx - AX * k), round(fy - AY * k)))
    # standing people at a few walkable points, with occluders repainted over them
    walk_atlas = Image.open(os.path.join(A, "humans", f"{model}_{pitch}.png")).convert("RGBA")
    orig = plate.copy()
    pts = [tuple(p) for poly in cam["walk"] for p in poly]
    for fx, fy in pts[::3][:6]:
        length = cam["r"] * max(0.0, fy - hy); k = length / body
        frame = walk_atlas.crop((8 * FW, 0, 9 * FW, FH)).resize((round(FW * k), round(FH * k)), Image.BILINEAR)
        layer = plate.copy(); layer.alpha_composite(frame, (round(fx - AX * k), round(fy - AY * k)))
        plate = layer
        for o in cam["occluders"]:
            if fy < np.interp(fx, [p[0] for p in o["base"]], [p[1] for p in o["base"]]):
                m = Image.new("L", plate.size, 0); ImageDraw.Draw(m).polygon([tuple(p) for p in o["poly"]], fill=255)
                plate = Image.composite(orig, plate, m)
    tiles.append(plate.convert("RGB").resize((724, 543)))
sheet = Image.new("RGB", (724 * 2, 543 * 3))
for i, t in enumerate(tiles): sheet.paste(t, ((i % 2) * 724, (i // 2) * 543))
sheet.save(sys.argv[1])
