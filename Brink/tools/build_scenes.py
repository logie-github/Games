#!/usr/bin/env python3
"""Builds app assets from tools/scenes.py and renders review overlays.

  python3 tools/build_scenes.py            -> app/src/main/assets/feeds/world.json
  python3 tools/build_scenes.py --preview DIR   also writes overlay PNGs
"""
import json, os, sys
import cv2, numpy as np
from scenes import CAMERAS, LINKS, SPAWNS

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ASSETS = os.path.join(ROOT, "app", "src", "main", "assets", "feeds")
ART = ASSETS   # the plates live with the app assets

def refine(img, poly):
    """Snap a rough outline to the object's real edge with GrabCut."""
    h, w = img.shape[:2]
    m = np.zeros((h, w), np.uint8); cv2.fillPoly(m, [np.int32(poly)], 1)
    k = np.ones((3, 3), np.uint8)
    sure_fg = cv2.erode(m, k, iterations=7)
    maybe = cv2.dilate(m, k, iterations=5)
    mask = np.full((h, w), cv2.GC_BGD, np.uint8)
    mask[maybe > 0] = cv2.GC_PR_BGD; mask[m > 0] = cv2.GC_PR_FGD; mask[sure_fg > 0] = cv2.GC_FGD
    x, y, bw, bh = cv2.boundingRect(np.int32(poly)); pad = 40
    x0, y0, x1, y1 = max(0, x-pad), max(0, y-pad), min(w, x+bw+pad), min(h, y+bh+pad)
    sub, subm = img[y0:y1, x0:x1].copy(), mask[y0:y1, x0:x1].copy()
    cv2.grabCut(sub, subm, None, np.zeros((1, 65)), np.zeros((1, 65)), 6, cv2.GC_INIT_WITH_MASK)
    out = ((subm == cv2.GC_FGD) | (subm == cv2.GC_PR_FGD)).astype(np.uint8)
    out = cv2.morphologyEx(out, cv2.MORPH_CLOSE, k, iterations=2)
    cs, _ = cv2.findContours(out, cv2.RETR_EXTERNAL, cv2.CHAIN_APPROX_SIMPLE)
    if not cs: return poly
    c = max(cs, key=cv2.contourArea)
    if cv2.contourArea(c) < 0.4 * cv2.contourArea(np.int32(poly)): return poly
    c = cv2.approxPolyDP(c, 1.3, True).reshape(-1, 2)
    return [(int(px + x0), int(py + y0)) for px, py in c]

def build():
    os.makedirs(ASSETS, exist_ok=True)
    cams = []
    for c in CAMERAS:
        img = cv2.imread(os.path.join(ART, c["image"])); h, w = img.shape[:2]
        occ = []
        for o in c["occluders"]:
            poly = refine(img, o["poly"]) if o.get("refine") else o["poly"]
            occ.append(dict(id=o["id"], poly=[list(p) for p in poly],
                            front=o["base"] == "front",
                            base=[] if o["base"] == "front" else [list(p) for p in o["base"]]))
        cams.append(dict(id=c["id"], name=c["name"], image=c["image"], width=w, height=h,
                         horizon=[list(p) for p in c["horizon"]], r=c["r"],
                         nadir=list(c["nadir"]) if c.get("nadir") else None,
                         sprites=c["sprites"], depthStretch=c["depth_stretch"],
                         walk=[[list(p) for p in poly] for poly in c["walk"]],
                         holes=[[list(p) for p in poly] for poly in c.get("holes", [])],
                         occluders=occ,
                         exits={k: list(v) for k, v in c["exits"].items()}))
    world = dict(cameras=cams, links=[dict(a=a, b=b, seconds=s) for a, b, s in LINKS], spawns=SPAWNS)
    with open(os.path.join(ASSETS, "world.json"), "w") as f:
        json.dump(world, f, separators=(",", ":"))
    return world

# ---- preview (mirrors the app's projection + occlusion rules) ----
def base_y(base, x):
    if x <= base[0][0]: return base[0][1]
    for (x0, y0), (x1, y1) in zip(base, base[1:]):
        if x0 <= x <= x1 and x1 > x0: return y0 + (y1 - y0) * (x - x0) / (x1 - x0)
        if x1 <= x <= x0 and x0 > x1: return y0 + (y1 - y0) * (x - x0) / (x1 - x0)
    return base[-1][1]

def head_of(cam, foot):
    (ax, ay), (bx, by) = cam["horizon"]; fx, fy = foot
    if cam["nadir"]:
        nx, ny = cam["nadir"]; dx, dy = fx - nx, fy - ny; sF = (dx*dx + dy*dy) ** .5; ux, uy = dx / sF, dy / sF
        den = ux * (by - ay) - uy * (bx - ax)
        sH = ((ax - nx) * (by - ay) - (ay - ny) * (bx - ax)) / den if abs(den) > 1e-6 else 1e9
        inv = 1 / sF + cam["r"] * (1 / sH - 1 / sF)
        s = 1 / inv
        return (nx + ux * s, ny + uy * s)
    hy = ay + (by - ay) * (fx - ax) / (bx - ax)
    return (fx, fy - cam["r"] * max(0.0, fy - hy))

def draw_actor(canvas, cam, foot, color=(40, 30, 200)):
    hx, hy = head_of(cam, foot); fx, fy = foot
    L = ((hx - fx) ** 2 + (hy - fy) ** 2) ** .5
    if L < 2: return
    ux, uy = (hx - fx) / L, (hy - fy) / L; px, py = -uy, ux; hw = L * 0.13
    layer = np.zeros(canvas.shape[:2], np.uint8)
    body = np.int32([(fx - px*hw, fy - py*hw), (fx + px*hw, fy + py*hw),
                     (fx + ux*L*.8 + px*hw*1.3, fy + uy*L*.8 + py*hw*1.3), (fx + ux*L*.8 - px*hw*1.3, fy + uy*L*.8 - py*hw*1.3)])
    cv2.fillPoly(layer, [body], 255)
    cv2.circle(layer, (int(fx + ux*L*.89), int(fy + uy*L*.89)), max(1, int(L * .11)), 255, -1)
    for o in cam["occluders"]:
        if o["front"] or fy < base_y(o["base"], fx):
            cv2.fillPoly(layer, [np.int32(o["poly"])], 0)
    canvas[layer > 0] = color

def preview(world, outdir, samples):
    os.makedirs(outdir, exist_ok=True)
    for cam in world["cameras"]:
        img = cv2.imread(os.path.join(ART, cam["image"]))
        ov = img.copy()
        for p in cam["walk"]: cv2.fillPoly(ov, [np.int32(p)], (60, 200, 60))
        for p in cam["holes"]: cv2.fillPoly(ov, [np.int32(p)], (40, 40, 40))
        a = cv2.addWeighted(ov, 0.35, img, 0.65, 0)
        for o in cam["occluders"]:
            col = (255, 160, 0) if o["front"] else (255, 0, 255)
            cv2.polylines(a, [np.int32(o["poly"])], True, col, 2)
            if o["base"]: cv2.polylines(a, [np.int32(o["base"])], False, (0, 255, 255), 2)
        cv2.line(a, tuple(map(int, cam["horizon"][0])), tuple(map(int, cam["horizon"][1])), (0, 0, 255), 1)
        for k, (x, y) in cam["exits"].items():
            cv2.circle(a, (int(x), int(y)), 7, (255, 255, 255), -1); cv2.putText(a, k, (int(x) + 9, int(y) + 4), cv2.FONT_HERSHEY_SIMPLEX, .5, (255, 255, 255), 2)
        cv2.imwrite(os.path.join(outdir, cam["id"] + "_layers.png"), a)
        b = img.copy()
        for foot in sorted(samples.get(cam["id"], []), key=lambda f: f[1]):
            draw_actor(b, cam, foot); draw_actor(a, cam, foot)
        cv2.imwrite(os.path.join(outdir, cam["id"] + "_both.png"), a)
        cv2.imwrite(os.path.join(outdir, cam["id"] + "_actors.png"), b)

SAMPLES = {
 "cam01": [(540, 830), (850, 1000), (90, 925), (300, 1040)],
 "cam02": [(540, 470), (700, 800), (960, 440), (1090, 330), (640, 300), (780, 270), (1250, 900), (975, 600)],
 "cam03": [(330, 1000), (600, 830), (440, 690), (830, 800), (1000, 720), (1130, 632), (1220, 760), (660, 622)],
 "cam04": [(300, 800), (700, 560), (1190, 610), (950, 290), (1150, 268), (500, 260), (1240, 420), (1120, 760)],
 "cam05": [(900, 800), (300, 560), (330, 420), (450, 560), (500, 310), (800, 420), (560, 880), (1200, 440), (385, 540)],
 "cam06": [(300, 600), (760, 560), (980, 430), (1100, 420), (600, 300), (1000, 700), (1150, 600), (950, 1020), (1200, 380)],
}

if __name__ == "__main__":
    w = build()
    if "--preview" in sys.argv:
        preview(w, sys.argv[sys.argv.index("--preview") + 1], SAMPLES)
    print("built", len(w["cameras"]), "cameras")
