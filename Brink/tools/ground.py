"""Shared ground plane for the front of the house (metres; X east, Y north from the front door).

CAM 03 is a level pinhole view from the door, so it defines the plane analytically. The
other front cameras are tied to it by landmarks that are visible in both views.
"""
import math
import numpy as np, cv2
from scipy.optimize import least_squares

# CAM 03: lens 1.2 m above the ground at the door, principal column 724. Its horizon row is
# refined by the joint solve below.
F3, CX3, CAMH3 = 628.0, 724.0, 1.2

# Landmarks seen by more than one yard camera (pixel positions per view).
#   G garage corner at the ground      J where walkway, driveway and lawn meet
#   B utility box                      D driveway / lawn corner at the kerb
SHARED = {
 "cam03": dict(G=(490, 780), J=(545, 700), B=(1134, 646), D=(578, 642)),
 "cam04": dict(G=(1238, 585), J=(1032, 606), B=(885, 300), D=(432, 352)),
 "cam05": dict(G=(363, 524), J=(500, 490), D=(900, 382)),
}

# CAM 01 looks steeply down at the doorstep: a free homography from floor landmarks.
CAM01_POINTS = [((-1.62, 0.00), (740, 665)),   # porch corner under the HOME sign
                (( 0.00, 0.00), (318, 800)),   # below the doorbell
                ((-1.23, 0.02), (640, 690)), ((-0.30, 0.02), (405, 768)),    # doormat corners
                ((-1.23, 0.62), (710, 795)), ((-0.30, 0.62), (460, 885))]

# CAM 04 / 05 are wide lenses mounted high and tilted down. Mounting height and the horizon
# line are read off the plate; position, heading and focal length are solved together with
# the landmark positions. Tilt follows from the horizon row and focal length.
PINHOLE = {
 "cam04": dict(horizon=((0, 118), (1448, 193)), height=2.6, start=(-7.0, 3.7, 35.0, 650.0)),
 "cam05": dict(horizon=((0, 183), (1448, 183)), height=3.1, start=(6.0, 3.8, 153.0, 650.0)),
}
PX, PY = 724.0, 543.0   # principal point (plate centre)

def pinhole_matrix(cfg, params):
    """3x4 projection, world (X, Y, Z up) in metres -> homogeneous pixel."""
    cx, cy, yaw, f = params
    (ax, ay), (bx, by) = cfg["horizon"]; rho = math.atan2(by - ay, bx - ax)
    hy = ay + (by - ay) * (PX - ax) / (bx - ax)
    th = math.radians(yaw); ph = math.atan2(PY - hy, f)                       # tilt below level
    r = np.array([math.sin(th), -math.cos(th), 0.0])
    fw = np.array([math.cos(th) * math.cos(ph), math.sin(th) * math.cos(ph), -math.sin(ph)])
    up = np.cross(r, fw)
    R = np.stack([r, -up, fw])                                                # camera axes: x right, y down, z forward
    c, sn = math.cos(rho), math.sin(rho)
    K = np.array([[f * c, -f * sn, PX], [f * sn, f * c, PY], [0, 0, 1.0]])    # focal length with roll about the centre
    C = np.array([cx, cy, cfg["height"]])
    return K @ np.c_[R, -R @ C]

def pinhole_project(cfg, params, X, Y, Z=0.0):
    v = pinhole_matrix(cfg, params) @ np.array([X, Y, Z, 1.0])
    return None if v[2] <= 1e-6 else (v[0] / v[2], v[1] / v[2])

def solve():
    """Least-squares over landmark positions, CAM 04/05 pose and the CAM 03 horizon row."""
    names = sorted(SHARED["cam03"])
    def unpack(p):
        return {n: (p[2 * i], p[2 * i + 1]) for i, n in enumerate(names)}, p[8:12], p[12:16], p[16]
    def res(p):
        W, c4, c5, hy = unpack(p); r = []
        for n, (x, y) in SHARED["cam03"].items():
            X, Y = W[n]
            r += [1e3, 1e3] if Y <= 0.1 else [CX3 + F3 * X / Y - x, 3.0 * (hy + F3 * CAMH3 / Y - y)]
        for cam, c in (("cam04", c4), ("cam05", c5)):
            for n, (x, y) in SHARED[cam].items():
                q = pinhole_project(PINHOLE[cam], c, *W[n]); r += [1e3, 1e3] if q is None else [q[0] - x, q[1] - y]
        return r + [0.5 * (hy - 568.0)]
    p0 = []
    for n in names:
        x, y = SHARED["cam03"][n]; Y = F3 * CAMH3 / (y - 568.0); p0 += [(x - CX3) * Y / F3, Y]
    p0 += list(PINHOLE["cam04"]["start"]) + list(PINHOLE["cam05"]["start"]) + [568.0]
    # Bounded: the plates only pin these down loosely, so stay near physically sensible values.
    # Both lenses hang on a front wall, so their Y is tied to the wall line.
    lo = [v - 3.0 for v in p0[:8]] + [p0[8] - 1.5, p0[9] - 0.3, p0[10] - 40, 600] + [p0[12] - 3, p0[13] - 2, p0[14] - 40, 600] + [558.0]
    hi = [v + 3.0 for v in p0[:8]] + [p0[8] + 1.5, p0[9] + 0.3, p0[10] + 40, 1000] + [p0[12] + 3, p0[13] + 2, p0[14] + 40, 1000] + [572.0]
    sol = least_squares(res, p0, bounds=(lo, hi), x_scale=[1] * 8 + [1, 1, 10, 100] * 2 + [5])
    W, c4, c5, hy = unpack(sol.x)
    return W, dict(cam04=c4, cam05=c5), hy, res(sol.x)

_cache = None
def homographies(verbose=False):
    """World (metres) -> image pixel, 3x3 per front camera. Also returns the CAM 03 horizon row."""
    global _cache
    if _cache is None:
        W, cams, hy, r = solve()
        out = {"cam03": np.array([[F3, CX3, 0.0], [0.0, hy, F3 * CAMH3], [0.0, 1.0, 0.0]])}
        src = np.float32([p[0] for p in CAM01_POINTS]); dst = np.float32([p[1] for p in CAM01_POINTS])
        out["cam01"] = cv2.findHomography(src, dst, 0)[0]
        proj = {"cam03": np.array([[F3, CX3, 0.0, 0.0], [0.0, hy, -F3, F3 * CAMH3], [0.0, 1.0, 0.0, 0.0]])}
        eyes = {"cam03": (0.0, 0.0, CAMH3)}
        for cam, p in cams.items():
            P = pinhole_matrix(PINHOLE[cam], p)
            proj[cam] = P; out[cam] = P[:, [0, 1, 3]]          # the ground plane (Z = 0) part
            eyes[cam] = (float(p[0]), float(p[1]), PINHOLE[cam]["height"])
        _cache = (out, hy, W, cams, r, proj, eyes)
    out, hy, W, cams, r, proj, eyes = _cache
    if verbose:
        print("landmarks", {k: (round(v[0], 2), round(v[1], 2)) for k, v in W.items()}, "cam03 horizon", round(hy, 1))
        for cam, p in cams.items(): print(cam, "pos (%.1f, %.1f) yaw %.0f f %.0f" % tuple(p))
        print("residuals px", [int(round(v)) for v in r])
    return out

def cam03_horizon(): homographies(); return _cache[1]

def projections():
    """Full 3x4 world -> pixel matrices and lens positions, for cameras that have them."""
    homographies(); return _cache[5], _cache[6]

def project(H, X, Y):
    v = H @ np.array([X, Y, 1.0])
    return None if v[2] <= 1e-6 else (v[0] / v[2], v[1] / v[2])

def unproject(H, x, y):
    v = np.linalg.inv(H) @ np.array([x, y, 1.0])
    return (v[0] / v[2], v[1] / v[2])
