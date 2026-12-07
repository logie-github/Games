#!/usr/bin/env python3
"""Composites humans into every room the way FeedView draws them (same projection, sprite pitch, heading and
occluders): one seated on every seat and a few standing on the floor. For checking cameras and seat placement.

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
FW, FH = hm["frame"]; AX, AY = hm["anchor"]; BODY = 1.75


def draw(plate, cam, p, facing, pose=None):
    P = np.array(cam["proj"]).reshape(3, 4); eye = cam["eye"]
    q = P @ [p[0], p[1], 0, 1]; foot = q[:2] / q[2]; q = P @ [p[0], p[1], BODY, 1]; head = q[:2] / q[2]
    elev = math.degrees(math.atan2(eye[2] - BODY / 2, math.hypot(p[0] - eye[0], p[1] - eye[1])))
    pitch = min(w["pitches"], key=lambda k: abs(w["pitches"][k] - elev))
    to = np.array([eye[0] - p[0], eye[1] - p[1]]); to /= np.linalg.norm(to); side = np.array([-to[1], to[0]])
    q = P @ [p[0] + side[0] * .05, p[1] + side[1] * .05, 0, 1]
    if q[0] / q[2] < foot[0]: side = -side
    hd = round(math.degrees(math.atan2(np.dot(facing, side), np.dot(facing, to))) / 45) % 8
    if pose: atlas = Image.open(os.path.join(A, "humans", f"{model}_pose_{pitch}.png")); col = hm["poses"].index(pose)
    else: atlas = Image.open(os.path.join(A, "humans", f"{model}_{pitch}.png")); col = 8
    frame = atlas.convert("RGBA").crop((col * FW, hd * FH, (col + 1) * FW, (hd + 1) * FH))
    k = np.linalg.norm(head - foot) / hm["bodyPx"][pitch]
    frame = frame.resize((max(1, round(FW * k)), max(1, round(FH * k))), Image.BILINEAR)
    big = Image.new("RGBA", plate.size, (0, 0, 0, 0)); big.paste(frame, (round(foot[0] - AX * k), round(foot[1] - AY * k)))
    return Image.alpha_composite(plate, big), foot


def occlude(plate, orig, cam, foot, cover=None):
    for o in cam["occluders"]:
        if cover is not None and o["id"] not in cover: continue
        if cover is not None: foot = (o["base"][0][0], -1e9)
        bx = [b[0] for b in o["base"]]; by = [b[1] for b in o["base"]]
        if bx[0] > bx[-1]: bx, by = bx[::-1], by[::-1]
        if o["front"] or foot[1] < np.interp(foot[0], bx, by):
            m = Image.new("L", plate.size, 0); ImageDraw.Draw(m).polygon([tuple(p) for p in o["poly"]], fill=255)
            plate = Image.composite(orig, plate, m)
    return plate


tiles = []
for cam, area in zip(w["cameras"], w["areas"]):
    orig = Image.open(os.path.join(A, "rooms", cam["id"] + "_day.webp")).convert("RGBA"); plate = orig.copy()
    # open cells of the floor grid, a few spread out, far ones first
    runs = area["runs"]; flat = []; v = 0
    for n in runs: flat += [v] * n; v ^= 1
    cells = [(area["x0"] + (i % area["cols"] + .5) * area["cell"], area["y0"] + (i // area["cols"] + .5) * area["cell"]) for i, o in enumerate(flat) if o]
    rng = np.random.default_rng(3); pick = [cells[i] for i in rng.choice(len(cells), min(4, len(cells)), replace=False)]
    people = [(p, (-p[0], -p[1]), None, None) for p in pick] + [(s["foot"], s["facing"], s["pose"], s.get("cover", [])) for s in area["seats"]]
    people.sort(key=lambda t: -math.hypot(t[0][0], t[0][1]))
    for p, f, pose, cover in people:
        plate, foot = draw(plate, cam, p, np.array(f, float), pose)
        plate = occlude(plate, orig, cam, foot, cover)
    tiles.append(plate.convert("RGB").resize((724, 543)))
sheet = Image.new("RGB", (724 * 2, 543 * ((len(tiles) + 1) // 2)))
for i, t in enumerate(tiles): sheet.paste(t, ((i % 2) * 724, (i // 2) * 543))
sheet.save(sys.argv[1])
