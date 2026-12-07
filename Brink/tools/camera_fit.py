#!/usr/bin/env python3
"""Estimates each room plate's camera from its straight lines: three orthogonal vanishing points (two horizontal,
one vertical), then the horizon line, the vertical vanishing point (nadir) and the focal length.

  python3 tools/camera_fit.py [room ...] [--debug OUT_DIR]
"""
import os, sys, math
import numpy as np, cv2

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
PLATES = os.path.join(ROOT, "app", "src", "main", "assets", "rooms")


def segments(img):
    g = cv2.GaussianBlur(cv2.cvtColor(img, cv2.COLOR_BGR2GRAY), (3, 3), 0)
    lsd = cv2.createLineSegmentDetector(cv2.LSD_REFINE_ADV)
    lines = lsd.detect(g)[0].reshape(-1, 4)
    out = []
    for (x1, y1, x2, y2) in lines:
        if math.hypot(x2 - x1, y2 - y1) >= 40: out.append((x1, y1, x2, y2))
    return np.array(out)


def homog(segs):
    p = np.c_[segs[:, 0], segs[:, 1], np.ones(len(segs))]; q = np.c_[segs[:, 2], segs[:, 3], np.ones(len(segs))]
    l = np.cross(p, q); n = np.linalg.norm(l[:, :2], axis=1, keepdims=True); return l / np.maximum(n, 1e-9)


def residual(segs, lines, v):
    """Angle (deg) between each segment and the direction towards vanishing point v."""
    mid = np.c_[(segs[:, 0] + segs[:, 2]) / 2, (segs[:, 1] + segs[:, 3]) / 2]
    d = np.c_[segs[:, 2] - segs[:, 0], segs[:, 3] - segs[:, 1]]
    if abs(v[2]) < 1e-9: t = np.tile(v[:2], (len(segs), 1))
    else: t = v[:2] / v[2] - mid
    c = np.abs(d[:, 0] * t[:, 1] - d[:, 1] * t[:, 0]) / (np.linalg.norm(d, axis=1) * np.linalg.norm(t, axis=1) + 1e-9)
    return np.degrees(np.arcsin(np.clip(c, 0, 1)))


def ransac_vp(segs, lines, weights, mask, rng, iters=4000, tol=1.2):
    idx = np.flatnonzero(mask); best, bs = None, 0
    for _ in range(iters):
        a, b = rng.choice(idx, 2, replace=False)
        v = np.cross(lines[a], lines[b])
        if np.linalg.norm(v) < 1e-9: continue
        r = residual(segs[idx], lines[idx], v / np.linalg.norm(v))
        s = weights[idx][r < tol].sum()
        if s > bs: best, bs = v / np.linalg.norm(v), s
    inl = np.zeros(len(segs), bool); inl[idx] = residual(segs[idx], lines[idx], best) < tol
    # refine: least-squares intersection of the inlier lines
    _, _, vt = np.linalg.svd(lines[inl] * weights[inl, None]); v = vt[-1]
    return v / np.linalg.norm(v), inl


def fit(name, debug=None):
    img = cv2.imread(os.path.join(PLATES, name + "_day.webp")); h, w = img.shape[:2]
    segs = segments(img); lines = homog(segs)
    wt = np.hypot(segs[:, 2] - segs[:, 0], segs[:, 3] - segs[:, 1])
    ang = np.degrees(np.arctan2(np.abs(segs[:, 3] - segs[:, 1]), np.abs(segs[:, 2] - segs[:, 0])))
    rng = np.random.default_rng(1)
    vert = ang > 65                                               # verticals stay near-vertical in these shots
    vv, vin = ransac_vp(segs, lines, wt, vert, rng)
    rest = ~vin & (ang < 65)
    v1, in1 = ransac_vp(segs, lines, wt, rest, rng)
    v2, in2 = ransac_vp(segs, lines, wt, rest & ~in1, rng)
    c = np.array([w / 2, h / 2])
    P = lambda v: v[:2] / v[2] if abs(v[2]) > 1e-9 else v[:2] * 1e9
    p1, p2, pv = P(v1), P(v2), P(vv)
    f2 = -np.dot(p1 - c, p2 - c)
    f = math.sqrt(f2) if f2 > 0 else float("nan")
    # horizon: the line through the two horizontal vanishing points, as y at the plate edges
    m = (p2[1] - p1[1]) / (p2[0] - p1[0]) if abs(p2[0] - p1[0]) > 1e-6 else 0.0
    y0 = p1[1] + m * (0 - p1[0]); y1 = p1[1] + m * (w - p1[0])
    print(f"{name}: lines={len(segs)} vertical-inliers={vin.sum()} h1={in1.sum()} h2={in2.sum()}")
    print(f"  vp1=({p1[0]:.0f},{p1[1]:.0f}) vp2=({p2[0]:.0f},{p2[1]:.0f}) vertical=({pv[0]:.0f},{pv[1]:.0f}) f={f:.0f}px")
    print(f"  horizon y at x=0: {y0:.0f}, at x={w}: {y1:.0f}")
    if debug:
        out = img.copy()
        for grp, col in ((vin, (0, 255, 0)), (in1, (0, 0, 255)), (in2, (255, 0, 0))):
            for s in segs[grp]: cv2.line(out, (int(s[0]), int(s[1])), (int(s[2]), int(s[3])), col, 2)
        cv2.line(out, (0, int(y0)), (w, int(y1)), (0, 255, 255), 3)
        cv2.imwrite(os.path.join(debug, name + "_vp.png"), cv2.resize(out, (w // 2, h // 2)))
    return dict(horizon=(y0, y1), nadir=pv, f=f, vp=(p1, p2))


if __name__ == "__main__":
    a = sys.argv[1:]; dbg = a[a.index("--debug") + 1] if "--debug" in a else None
    if dbg: os.makedirs(dbg, exist_ok=True)
    names = [x for x in a if not x.startswith("-") and x != dbg] or ["kitchen", "living", "office", "game", "workshop"]
    for n in names: fit(n, dbg)
