#!/usr/bin/env python3
"""Composites baked zombies into each feed exactly as the app does (same projection and
occlusion rules), for checking scene data without a device.

  python3 tools/preview_feeds.py OUT_DIR
"""
import json, os, sys
import cv2, numpy as np
from build_scenes import head_of, base_y, ART, ROOT

A = os.path.join(ROOT, "app", "src", "main", "assets")
world = json.load(open(os.path.join(A, "feeds", "world.json")))
meta = json.load(open(os.path.join(A, "zombies", "zombies.json")))
FW, FH = meta["frame"]; AX, AY = meta["anchor"]
_atlas = {}

def atlas(model, pitch):
    k = f"{model}_{pitch}"
    if k not in _atlas: _atlas[k] = cv2.imread(os.path.join(A, "zombies", k + ".png"), cv2.IMREAD_UNCHANGED)
    return _atlas[k]

def heading(cam, dx, dy):
    deg = np.degrees(np.arctan2(dx, dy * cam["depthStretch"]))
    return int(round(deg / 45.0)) % 8

def draw(img, plate, cam, model, foot, move, col):
    fx, fy = foot; hx, hy = head_of(cam, foot); ux, uy = hx - fx, hy - fy
    L = (ux * ux + uy * uy) ** .5
    if L < 3: return
    body = meta["bodyPx"][cam["sprites"]]
    src = np.float32([[AX, AY], [AX, AY - body], [AX + body, AY]])
    dst = np.float32([[fx, fy], [hx, hy], [fx - uy, fy + ux]])
    M = cv2.getAffineTransform(src, dst)
    row = heading(cam, *move)
    fr = atlas(model, cam["sprites"])[row * FH:(row + 1) * FH, col * FW:(col + 1) * FW]
    h, w = img.shape[:2]
    warped = cv2.warpAffine(fr, M, (w, h), flags=cv2.INTER_NEAREST, borderValue=(0, 0, 0, 0))
    mask = warped[..., 3] > 127
    shadow = np.zeros((h, w), np.uint8); cv2.ellipse(shadow, (int(fx), int(fy)), (int(L * .22), int(L * .06)), 0, 0, 360, 255, -1)
    for o in cam["occluders"]:
        if o["front"] or fy < base_y(o["base"], fx):
            cut = np.zeros((h, w), np.uint8); cv2.fillPoly(cut, [np.int32(o["poly"])], 1)
            mask &= cut == 0; shadow[cut > 0] = 0
    sh = (shadow > 0) & ~mask
    img[sh] = (img[sh] * 0.6).astype(np.uint8)
    img[mask] = warped[..., :3][mask]

# (model, foot, screen motion, atlas column) per feed
CAST = {
 "cam01": [("c_zombi_m_16", (560, 840), (0, -1), 3), ("c_zombi_f_02", (300, 1010), (1, -1), 8)],
 "cam02": [("c_zombi_m_07", (720, 800), (0, 1), 2), ("c_zombi_f_05", (540, 470), (1, 0), 5), ("c_zombi_m_03", (960, 440), (-1, 0), 1), ("c_zombi_m_12", (790, 272), (-1, 0), 4), ("c_zombi_m_20", (1280, 880), (-1, 1), 8), ("c_zombi_f_09", (1060, 330), (-1, 0), 6)],
 "cam03": [("c_zombi_m_01", (600, 840), (1, 2), 2), ("c_zombi_f_01", (830, 800), (1, 0), 5), ("c_zombi_m_05", (1000, 720), (-1, 0), 1), ("c_zombi_m_09", (1210, 770), (-1, 0), 6), ("c_zombi_f_07", (660, 624), (1, 0), 3), ("c_zombi_m_14", (430, 690), (1, 0), 4), ("c_zombi_m_18", (1150, 628), (-1, 0), 7)],
 "cam04": [("c_zombi_m_04", (320, 800), (1, 1), 2), ("c_zombi_f_03", (700, 560), (-1, 1), 5), ("c_zombi_m_10", (1185, 612), (-1, 0), 1), ("c_zombi_m_13", (950, 290), (1, 0), 6), ("c_zombi_f_08", (1150, 268), (-1, 0), 3), ("c_zombi_m_17", (500, 262), (1, 0), 4), ("c_zombi_m_02", (1120, 780), (-1, -1), 8)],
 "cam05": [("c_zombi_m_06", (900, 800), (-1, 1), 2), ("c_zombi_f_06", (300, 560), (1, 0), 5), ("c_zombi_m_08", (330, 420), (1, 0), 1), ("c_zombi_m_11", (800, 420), (1, 1), 6), ("c_zombi_f_10", (570, 890), (0, 1), 3), ("c_zombi_m_15", (1200, 440), (-1, 0), 4), ("c_zombi_m_19", (500, 312), (1, 0), 7)],
 "cam06": [("c_zombi_m_01", (300, 600), (1, 1), 2), ("c_zombi_f_04", (760, 560), (1, 0), 5), ("c_zombi_m_05", (985, 430), (-1, 0), 1), ("c_zombi_m_09", (600, 300), (0, 1), 6), ("c_zombi_f_01", (1000, 720), (-1, 0), 3), ("c_zombi_m_16", (1150, 610), (0, 1), 8), ("c_zombi_m_20", (950, 1030), (1, -1), 4)],
}

if __name__ == "__main__":
    out = sys.argv[1]; os.makedirs(out, exist_ok=True)
    for cam in world["cameras"]:
        plate = cv2.imread(os.path.join(ART, cam["image"])); img = plate.copy()
        for model, foot, move, col in sorted(CAST[cam["id"]], key=lambda c: c[1][1]):
            draw(img, plate, cam, model, foot, move, col)
        cv2.imwrite(os.path.join(out, cam["id"] + ".png"), img)
    print("ok")
