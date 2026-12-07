#!/usr/bin/env python3
"""Fits each room plate's camera from its straight lines.

The rooms are boxes, so nearly every long line follows one of three orthogonal directions. The fit searches
focal length, pitch, roll and yaw for the camera whose three vanishing points explain the most line length,
then refines it. The result (f, pitch, roll, yaw) plus a camera height gives the ground homography and the
projection used by tools/build_rooms.py.

  python3 tools/camera_fit.py [room ...] [--debug OUT_DIR]     prints the fit; --debug writes overlays
"""
import os, sys, math, json
import numpy as np, cv2

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
PLATES = os.path.join(os.path.dirname(os.path.abspath(__file__)), "room_plates")   # the clean renders, not the graded plates
FITS = os.path.join(os.path.dirname(os.path.abspath(__file__)), "room_cameras.json")


def segments(img, min_len=45):
    g = cv2.GaussianBlur(cv2.cvtColor(img, cv2.COLOR_BGR2GRAY), (3, 3), 0)
    lines = cv2.createLineSegmentDetector(cv2.LSD_REFINE_ADV).detect(g)[0].reshape(-1, 4)
    return lines[np.hypot(lines[:, 2] - lines[:, 0], lines[:, 3] - lines[:, 1]) >= min_len]


def axes(pitch, roll, yaw):
    """World axes in camera coordinates (x right, y down, z forward): two horizontal directions and up."""
    st, ct = math.sin(pitch), math.cos(pitch)
    right = np.array([1.0, 0, 0]); fwd = np.array([0, -st, ct]); up = np.array([0, -ct, -st])
    cr, sr = math.cos(roll), math.sin(roll); Rz = np.array([[cr, -sr, 0], [sr, cr, 0], [0, 0, 1]])
    right, fwd, up = Rz @ right, Rz @ fwd, Rz @ up
    d1 = math.cos(yaw) * right + math.sin(yaw) * fwd; d2 = -math.sin(yaw) * right + math.cos(yaw) * fwd
    return d1, d2, up


def seg_angles(segs, c, f, dirs):
    """Angle (deg) between each segment and each direction's vanishing point; shape (n, len(dirs))."""
    mid = np.c_[(segs[:, 0] + segs[:, 2]) / 2 - c[0], (segs[:, 1] + segs[:, 3]) / 2 - c[1]]
    d = np.c_[segs[:, 2] - segs[:, 0], segs[:, 3] - segs[:, 1]]; d /= np.linalg.norm(d, axis=1, keepdims=True)
    out = []
    for v in dirs:
        # direction on the image of the line from mid towards the vanishing point (f*vx/vz, f*vy/vz)
        t = np.c_[f * v[0] - mid[:, 0] * v[2], f * v[1] - mid[:, 1] * v[2]]
        n = np.linalg.norm(t, axis=1); n[n < 1e-9] = 1e-9
        out.append(np.degrees(np.arcsin(np.clip(np.abs(d[:, 0] * t[:, 1] - d[:, 1] * t[:, 0]) / n, 0, 1))))
    return np.stack(out, axis=1)


def score(segs, wt, c, p, tol=1.5):
    a = seg_angles(segs, c, p[0], axes(p[1], p[2], p[3])).min(axis=1)
    return float((wt * np.clip(1 - a / tol, 0, 1)).sum())


def fit(name):
    img = cv2.imread(os.path.join(PLATES, name + ".webp")); h, w = img.shape[:2]
    segs = segments(img); wt = np.hypot(segs[:, 2] - segs[:, 0], segs[:, 3] - segs[:, 1]); c = (w / 2, h / 2)
    best, bs = None, -1
    for f in np.geomspace(600, 2600, 16):
        for pitch in np.radians(np.arange(-4, 42, 2.0)):
            for yaw in np.radians(np.arange(0, 90, 2.0)):
                s = score(segs, wt, c, (f, pitch, 0.0, yaw), tol=3.0)
                if s > bs: best, bs = (f, pitch, 0.0, yaw), s
    p = np.array(best); step = np.array([best[0] * 0.08, math.radians(1.5), math.radians(1.0), math.radians(1.5)])
    cur = score(segs, wt, c, p)
    for _ in range(60):                                  # coordinate descent with shrinking steps
        moved = False
        for k in range(4):
            for sgn in (1, -1):
                q = p.copy(); q[k] += sgn * step[k]; s = score(segs, wt, c, q)
                if s > cur: p, cur, moved = q, s, True
        if not moved: step *= 0.6
    ang = seg_angles(segs, c, p[0], axes(p[1], p[2], p[3]))
    lab = np.where(ang.min(axis=1) < 1.5, ang.argmin(axis=1), -1)
    return dict(f=float(p[0]), pitch=float(p[1]), roll=float(p[2]), yaw=float(p[3]), width=w, height=h,
                explained=float(wt[lab >= 0].sum() / wt.sum())), segs, lab, img


def camera(fitd, cam_h):
    """K, the world axes, the ground homography (metres -> px) and the 3x4 projection for a camera cam_h metres up.
    Ground coordinates: origin under the lens, x and y along the room's two horizontal directions."""
    f = fitd["f"]; K = np.array([[f, 0, fitd["width"] / 2], [0, f, fitd.get("cy", fitd["height"] / 2)], [0, 0, 1]])   # cy: a shifted lens (house rooms)
    d1, d2, up = axes(fitd["pitch"], fitd["roll"], fitd["yaw"])
    P = K @ np.c_[d1, d2, up, -cam_h * up]
    G = P[:, [0, 1, 3]]
    return K, (d1, d2, up), G, P


def overlay(img, fitd, cam_h, out, segs=None, lab=None):
    K, (d1, d2, up), G, P = camera(fitd, cam_h); o = img.copy()
    if segs is not None:
        for s, l in zip(segs, lab):
            if l >= 0: cv2.line(o, (int(s[0]), int(s[1])), (int(s[2]), int(s[3])), [(0, 0, 255), (255, 0, 0), (0, 255, 0)][l], 2)
    def px(x, y, z=0.0):
        q = P @ np.array([x, y, z, 1.0]); return None if q[2] <= 0.05 else (int(q[0] / q[2]), int(q[1] / q[2]))
    for i in np.arange(-10, 10.01, 0.5):                 # half-metre floor grid, metre lines brighter
        for a, b in (((i, -10), (i, 10)), ((-10, i), (10, i))):
            pts = [px(a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t) for t in np.linspace(0, 1, 81)]
            for p, q in zip(pts, pts[1:]):
                if p and q and max(abs(p[0]), abs(p[1]), abs(q[0]), abs(q[1])) < 6000:
                    cv2.line(o, p, q, (0, 255, 255) if abs(i - round(i)) < 1e-6 else (0, 150, 150), 1)
    hy = lambda x: (K @ (d1 * 0 + (np.cross(up, [1, 0, 0]))))  # unused
    cv2.imwrite(out, o)


if __name__ == "__main__":
    a = sys.argv[1:]; dbg = a[a.index("--debug") + 1] if "--debug" in a else None
    if dbg: os.makedirs(dbg, exist_ok=True)
    names = [x for x in a if not x.startswith("-") and x != dbg] or ["kitchen", "living", "office", "game", "workshop"]
    fits = json.load(open(FITS)) if os.path.exists(FITS) else {}
    for n in names:
        d, segs, lab, img = fit(n)
        hz = d["height"] / 2 - d["f"] * math.tan(d["pitch"])
        print(f"{n}: f={d['f']:.0f}px pitch={math.degrees(d['pitch']):.1f} roll={math.degrees(d['roll']):.2f} yaw={math.degrees(d['yaw']):.1f} "
              f"horizon y={hz:.0f} explained={d['explained']:.2f}")
        d["cam_h"] = fits.get(n, {}).get("cam_h", 1.7); fits[n] = d
        if dbg: overlay(img, d, d["cam_h"], os.path.join(dbg, n + "_fit.png"), segs, lab)
    json.dump(fits, open(FITS, "w"), indent=1)
