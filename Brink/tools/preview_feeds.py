#!/usr/bin/env python3
"""Composites baked zombies into each feed exactly as the app does (same projection and
occlusion rules), for checking scene data without a device.

  python3 tools/preview_feeds.py OUT_DIR
"""
import json, os, sys
import cv2, numpy as np
from build_scenes import view, to_image, base_y, ART, ROOT, BODY_M

A = os.path.join(ROOT, "app", "src", "main", "assets")
world = json.load(open(os.path.join(A, "feeds", "world.json")))
meta = json.load(open(os.path.join(A, "zombies", "zombies.json")))
FW, FH = meta["frame"]; AX, AY = meta["anchor"]
_atlas = {}

def atlas(model, pitch):
    k = f"{model}_{pitch}"
    if k not in _atlas: _atlas[k] = cv2.imread(os.path.join(A, "zombies", k + ".png"), cv2.IMREAD_UNCHANGED)
    return _atlas[k]

def heading(cam, p, move):
    """Sprite row for an actor at area position p moving along `move` (area units)."""
    a, b = to_image(cam, p), to_image(cam, (p[0] + move[0] * 0.05, p[1] + move[1] * 0.05))
    if a is None or b is None: return 0
    deg = np.degrees(np.arctan2(b[0] - a[0], (b[1] - a[1]) * cam["depthStretch"]))
    return int(round(deg / 45.0)) % 8

def draw(img, cam, model, p, move, col):
    v = view(cam, p)
    if v is None: return
    (fx, fy), (hx, hy), pitch = v
    ux, uy = hx - fx, hy - fy; L = (ux * ux + uy * uy) ** .5
    if L < 3: return
    body = meta["bodyPx"][pitch]
    M = cv2.getAffineTransform(np.float32([[AX, AY], [AX, AY - body], [AX + body, AY]]),
                               np.float32([[fx, fy], [hx, hy], [fx - uy, fy + ux]]))
    row = heading(cam, p, move)
    fr = atlas(model, pitch)[row * FH:(row + 1) * FH, col * FW:(col + 1) * FW]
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
    return fy

# (model, area position, direction of travel, atlas column). Front positions are metres on
# the shared ground plane, so the same zombie shows up in every front feed that can see it.
CAST = {
 "front": [("c_zombi_m_01", (-0.8, 3.2), (0, -1), 2),      # on the walkway, heading for the porch
           ("c_zombi_f_01", (2.5, 6.0), (-1, 0), 5),       # mid lawn
           ("c_zombi_m_05", (5.5, 8.0), (-1, -1), 1),      # lawn, east
           ("c_zombi_m_16", (-4.5, 7.0), (1, -1), 3),      # driveway
           ("c_zombi_f_07", (-3.5, 11.0), (1, 0), 6),      # driveway apron
           ("c_zombi_m_09", (1.0, 14.5), (-1, 0), 4),      # street
           ("c_zombi_m_13", (-0.7, 1.6), (0, -1), 8),      # porch
           ("c_zombi_f_02", (-0.8, 0.5), (0, -1), 8)],     # at the door
 "side": [("c_zombi_m_07", (720, 800), (0, 1), 2), ("c_zombi_f_05", (540, 470), (1, 0), 5), ("c_zombi_m_03", (960, 440), (-1, 0), 1),
          ("c_zombi_m_12", (790, 272), (-1, 0), 4), ("c_zombi_m_20", (1280, 880), (-1, 1), 8), ("c_zombi_f_09", (1060, 330), (-1, 0), 6)],
 "back": [("c_zombi_m_01", (300, 600), (1, 1), 2), ("c_zombi_f_04", (760, 560), (1, 0), 5), ("c_zombi_m_05", (985, 430), (-1, 0), 1),
          ("c_zombi_m_09", (600, 300), (0, 1), 6), ("c_zombi_f_01", (1000, 720), (-1, 0), 3), ("c_zombi_m_16", (1150, 610), (0, 1), 8)],
}

if __name__ == "__main__":
    out = sys.argv[1]; os.makedirs(out, exist_ok=True)
    for cam in world["cameras"]:
        img = cv2.imread(os.path.join(ART, cam["image"]))
        cast = [(c, to_image(cam, c[1])) for c in CAST[cam["area"]]]
        for c, f in sorted([x for x in cast if x[1] is not None], key=lambda x: x[1][1]):
            draw(img, cam, *c)
        cv2.imwrite(os.path.join(out, cam["id"] + ".png"), img)
    print("ok")
