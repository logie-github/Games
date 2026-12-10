"""Draws the pictures of the everyday loot (engine Gear.kt) in the style of the imported item set.

usage: python3 tools/draw_item_icons.py [--sheet out.png]

Every icon is 40x30 RGBA with a fully transparent background and binary alpha, like the sprites
tools/import_items.py brings in. Shapes are built from shaded primitives (lit from the top left,
front-on), drawn at 6x and box-reduced to 40x30, so edges and highlights get the soft, rendered
look of the rest of the set; alpha is then cut at half coverage and the outer edge is darkened
toward the navy fringe the imported sprites keep from their backdrop (heavier on the lower right).
Output: app/src/main/assets/items/<id>.png, one per Gear item id (handgun keeps browning_hp).
"""
import math, sys
from pathlib import Path
import numpy as np
from PIL import Image

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "app/src/main/assets/items"
W, H, SS = 40, 30, 6
L = np.array([-0.55, -0.7, 0.75]); L = L / np.linalg.norm(L)
HV = L + np.array([0, 0, 1.0]); HV = HV / np.linalg.norm(HV)
FRINGE = np.array([22, 20, 40], float)


def rgb(h):
    return np.array([(h >> 16) & 255, (h >> 8) & 255, h & 255], float)


class Canvas:
    def __init__(self, w=W, h=H):
        self.w, self.h = w, h
        ys, xs = np.mgrid[0:h * SS, 0:w * SS]
        self.X = (xs + 0.5) / SS; self.Y = (ys + 0.5) / SS
        self.col = np.zeros((h * SS, w * SS, 3)); self.a = np.zeros((h * SS, w * SS))

    def put(self, mask, color):
        """color: (3,) or (n,3) per masked pixel."""
        self.col[mask] = color; self.a[mask] = 1.0

    # ---- shading
    @staticmethod
    def lit(col, n, metal=0.0, amb=0.42, k=1.0):
        """col (3,), n (...,3) normals -> (...,3) colours."""
        n = np.asarray(n, float)
        d = np.clip(n @ L, 0, 1)
        s = np.clip(n @ HV, 0, 1) ** (18 if metal else 8)
        c = col * (amb + 0.78 * d)[..., None] * k + (255 * (0.75 * metal + 0.12))* s[..., None]
        return np.clip(c, 0, 255)

    # ---- primitives
    def mask(self, pts):
        import cv2
        m = np.zeros(self.X.shape, np.uint8)
        p = np.round((np.asarray(pts, float) * SS - 0.5) * 16).astype(np.int32)
        cv2.fillPoly(m, [p], 1, lineType=cv2.LINE_8, shift=4)
        return m.astype(bool)

    def poly(self, pts, col, shade=1.0, metal=0.0, normal=None):
        m = self.mask(pts)
        if normal is None: c = np.clip(np.asarray(col, float) * shade, 0, 255)
        else:
            nn = np.asarray(normal, float); nn = nn / np.linalg.norm(nn)
            c = self.lit(np.asarray(col, float), nn, metal) * shade
        self.put(m, np.clip(c, 0, 255)); return m

    def grad(self, pts, col, p0, p1, s0, s1):
        """Polygon with a linear shade ramp from p0 (shade s0) to p1 (shade s1)."""
        m = self.mask(pts)
        dx, dy = p1[0] - p0[0], p1[1] - p0[1]; ll = dx * dx + dy * dy
        t = np.clip(((self.X - p0[0]) * dx + (self.Y - p0[1]) * dy) / ll, 0, 1)[m]
        self.put(m, np.clip(np.asarray(col, float) * (s0 + (s1 - s0) * t)[:, None], 0, 255)); return m

    def rod(self, pts, radii, col, metal=0.0, flat=1.0, k=1.0):
        """A round bar along a polyline; radii per point (tapers). flat<1 squashes it into a strap."""
        pts = np.asarray(pts, float); radii = np.broadcast_to(np.asarray(radii, float), (len(pts),))
        best = np.full(self.X.shape, np.inf); nx = np.zeros_like(best); ny = np.zeros_like(best)
        for i in range(len(pts) - 1):
            a, b = pts[i], pts[i + 1]; d = b - a; ll = max(d @ d, 1e-9)
            t = np.clip(((self.X - a[0]) * d[0] + (self.Y - a[1]) * d[1]) / ll, 0, 1)
            r = radii[i] + (radii[i + 1] - radii[i]) * t
            vx = self.X - (a[0] + t * d[0]); vy = self.Y - (a[1] + t * d[1])
            q = np.hypot(vx, vy) / r
            upd = q < best; best[upd] = q[upd]; nx[upd] = (vx / r)[upd]; ny[upd] = (vy / r)[upd]
        m = best < 1
        s2 = np.clip(1 - best[m] ** 2, 0, 1)
        n = np.stack([nx[m] * flat, ny[m] * flat, np.sqrt(s2) + (1 - flat)], -1)
        n /= np.linalg.norm(n, axis=-1, keepdims=True)
        self.put(m, self.lit(np.asarray(col, float), n, metal, k=k)); return m

    def ellipse(self, cx, cy, rx, ry, col, dome=0.0, shade=1.0, metal=0.0, inner=None):
        q = ((self.X - cx) / rx) ** 2 + ((self.Y - cy) / ry) ** 2
        m = q < 1
        if inner is not None: m &= ((self.X - cx) / inner[0]) ** 2 + ((self.Y - cy) / inner[1]) ** 2 >= 1
        if dome:
            ux = (self.X[m] - cx) / rx * dome; uy = (self.Y[m] - cy) / ry * dome
            n = np.stack([ux, uy, np.sqrt(np.clip(1 - ux ** 2 - uy ** 2, 0.05, 1))], -1)
            c = self.lit(np.asarray(col, float), n, metal) * shade
        else: c = np.asarray(col, float) * shade
        self.put(m, np.clip(c, 0, 255)); return m

    def line(self, p0, p1, w, col, shade=1.0):
        return self.rod([p0, p1], [w / 2, w / 2], col, flat=0.0, k=shade)

    def box(self, x, y, w, h, dx, dy, col, top=1.12, front=0.86, side=0.62):
        """An oblique box: front face x,y,w,h; top and right faces pushed back by (dx, -dy)."""
        self.poly([(x, y), (x + dx, y - dy), (x + w + dx, y - dy), (x + w, y)], col, top)
        self.poly([(x + w, y), (x + w + dx, y - dy), (x + w + dx, y + h - dy), (x + w, y + h)], col, side)
        self.grad([(x, y), (x + w, y), (x + w, y + h), (x, y + h)], col, (x, y), (x + w * 0.3, y + h), front * 1.05, front * 0.85)

    # ---- finish
    def image(self, noise=3.0, seed=0):
        h, w = self.h, self.w
        a = self.a.reshape(h, SS, w, SS).mean((1, 3))
        pc = (self.col * self.a[..., None]).reshape(h, SS, w, SS, 3).sum((1, 3))
        cnt = self.a.reshape(h, SS, w, SS).sum((1, 3))
        col = pc / np.maximum(cnt, 1e-9)[..., None]
        op = a >= 0.5
        rng = np.random.default_rng(seed)
        col = col + rng.normal(0, noise, (h, w, 1))
        # fringe: edge pixels lean toward navy, more where the outside is right/below (shadow side)
        pad = np.pad(op, 1)
        left, right = ~pad[1:-1, :-2], ~pad[1:-1, 2:]
        up, down = ~pad[:-2, 1:-1], ~pad[2:, 1:-1]
        k = np.zeros((h, w))
        k = np.maximum(k, np.where(left | up, 0.30, 0))
        k = np.maximum(k, np.where(right | down, 0.55, 0))
        k *= op
        col = col * (1 - k[..., None]) + FRINGE * k[..., None]
        out = np.zeros((h, w, 4), np.uint8)
        out[..., :3] = np.clip(col, 0, 255).astype(np.uint8); out[..., 3] = op * 255
        out[~op, :3] = 0
        return Image.fromarray(out, "RGBA")


def along(p0, p1):
    """Local frame: (u, v) -> point, u along p0->p1 in pixels, v to its right."""
    p0 = np.asarray(p0, float); d = np.asarray(p1, float) - p0; d /= np.linalg.norm(d)
    n = np.array([-d[1], d[0]])
    return lambda u, v: tuple(p0 + d * u + n * v)


# ---------------------------------------------------------------- palette
STEEL = rgb(0xA4A8B0); DSTEEL = rgb(0x5C6068); CHROME = rgb(0xC4C8D0); BLACK = rgb(0x2E2E34)
RED = rgb(0xB8302A); WOOD = rgb(0x9C6A3C); LWOOD = rgb(0xC09060); BRASS = rgb(0xC8A048); COPPER = rgb(0xB06A3A)
PAPER = rgb(0xE2DCC8); OLIVE = rgb(0x6E7A48); NAVY = rgb(0x34406A); ORANGE = rgb(0xD07A28)


def crowbar(c):
    C = (33.0, 9.0); r = 3.3; th0 = math.atan2(-0.8, -0.6)
    arc = [(C[0] + r * math.cos(th0 + a), C[1] + r * math.sin(th0 + a)) for a in np.linspace(0, math.radians(205), 12)]
    pts = [(3.0, 27.2), (6.0, 25.0)] + [(arc[0][0] - 0.01, arc[0][1])] + arc[1:]
    rad = [0.9, 1.35] + [1.35] * 11 + [0.85]
    c.rod(pts, [r + 0.25 for r in rad], RED, metal=0.4)
    c.rod([pts[-2], pts[-1]], [1.1, 0.8], STEEL, metal=1)
    c.rod([(3.0, 27.2), (5.0, 25.7)], [0.9, 1.2], STEEL, metal=1, flat=0.5)


def machete(c):
    f = along((33.5, 25.0), (4.0, 4.0))
    c.rod([f(0, 0), f(8, 0)], [1.5, 1.4], BLACK, metal=0.2)
    for u in (2.5, 5.5): c.ellipse(*f(u, 0), 0.5, 0.5, BRASS, dome=0.8, metal=1)
    c.rod([f(8.5, -1.6), f(8.5, 2.0)], 0.7, DSTEEL, metal=1)
    spine = -1.1
    blade = [f(9, spine), f(33, spine), f(35.4, spine + 0.6), f(35.2, 2.0), f(33.4, 3.4), f(20, 3.2), f(9, 1.9)]
    c.grad(blade, STEEL, f(9, spine), f(9, 3), 1.12, 0.78)
    c.poly([f(9, 1.2), f(20, 2.3), f(33.2, 2.5), f(35.0, 1.6), f(35.2, 2.0), f(33.4, 3.4), f(20, 3.2), f(9, 1.9)], CHROME, 1.15)
    c.line(f(9, spine + 0.2), f(33, spine + 0.2), 0.4, DSTEEL, 1.0)


def axe(c):
    f = along((7.0, 28.0), (30.0, 5.0))
    c.rod([f(0, 0), f(31, 0)], [1.25, 1.05], LWOOD, metal=0.1)
    c.line(f(1, 0.3), f(8, 0.3), 1.6, WOOD, 0.75)
    h = lambda u, v: f(28.5 + u, v)
    head = [h(-2.2, -2.0), h(2.2, -2.0), h(2.0, 2.4), h(-2.0, 2.4)]
    c.poly(head, DSTEEL, normal=(0.1, -0.3, 1), metal=1)
    blade = [h(-2.2, -2.0), h(-3.0, -6.0), h(-5.0, -9.8), h(0.0, -10.4), h(5.2, -10.0), h(3.4, -6.0), h(2.2, -2.0)]
    c.grad(blade, RED, h(0, -2), h(0, -9), 1.1, 0.85)
    c.poly([h(-4.5, -8.6), h(4.7, -8.8), h(5.2, -10.0), h(0.0, -10.4), h(-5.0, -9.8)], CHROME, 1.12)
    c.line(h(-2.6, -2.2), h(2.6, -2.2), 0.6, rgb(0x3A3A40), 1)


def tyre_iron(c):
    a = [(5.5, 26.5), (34.5, 4.0)]; b = [(7.5, 4.5), (33.0, 26.0)]
    for (p, q) in (b, a):
        c.rod([p, q], 1.45, CHROME, metal=1)
        for e, o in ((p, q), (q, p)):
            d = np.subtract(o, e); d = d / np.linalg.norm(d)
            c.rod([e, tuple(np.add(e, d * 3.2))], 2.3, DSTEEL, metal=1)
            c.ellipse(e[0], e[1], 1.6, 1.6, rgb(0x1A1A20))
    c.ellipse(20.2, 15.3, 2.4, 2.4, DSTEEL, dome=0.8, metal=1)


def bat(c):
    f = along((4.5, 27.0), (36.0, 4.0))
    n = 30; us = np.linspace(0, 38.5, n)
    def rad(u):
        t = u / 38.5
        return 1.7 if t < 0.03 else 0.95 if t < 0.32 else 0.95 + (2.55 - 0.95) * min(1, (t - 0.32) / 0.45)
    c.rod([f(u, 0) for u in us], [rad(u) for u in us], CHROME, metal=0.9)
    c.rod([f(1.2, 0), f(12, 0)], [1.05, 1.05], BLACK, metal=0.1)
    c.rod([f(0, 0), f(1.0, 0)], [1.75, 1.75], DSTEEL, metal=0.8)
    c.rod([f(22.5, 0), f(24, 0)], [rad(23.3) + 0.05] * 2, RED, metal=0.3)


def rifle_rounds(c):
    c.box(3, 7, 17, 11, 4, 3, OLIVE)
    c.poly([(5, 9.5), (15, 9.5), (15, 15), (5, 15)], PAPER, 0.95)
    c.line((6.3, 11.4), (13.7, 11.4), 1.2, RED, 1.0)
    c.line((6.3, 13.5), (11.5, 13.5), 0.8, rgb(0x404040), 1.0)
    for (x, y) in [(6.5, 24.0), (9.0, 28.2), (18.5, 20.5)]:
        f = along((x, y), (x + 15, y - 3.5))
        c.rod([f(0, 0), f(12.5, 0)], [1.55, 1.55], BRASS, metal=1)
        c.rod([f(12.5, 0), f(14.0, 0), f(18.0, 0)], [1.25, 1.15, 0.3], COPPER, metal=1)
        c.rod([f(-0.2, 0), f(0.6, 0)], [1.65, 1.65], rgb(0x8A6A30), metal=1)


def bottled_water(c):
    def bottle(cx, top, bot, rw, k):
        body = rgb(0x9CC4E4); cap = rgb(0x2A5CC0)
        c.rod([(cx, top + 4.5), (cx, top + 7.5)], [0.9, rw], body, metal=0.7, k=k)
        c.rod([(cx, top + 7.5), (cx, bot - rw)], [rw, rw], body, metal=0.7, k=k)
        c.poly([(cx - rw, top + 8), (cx + rw, top + 8), (cx + rw, bot - 0.8), (cx - rw, bot - 0.8)], body, 0.0)
        c.rod([(cx, top + 7.5), (cx, bot - 0.8)], [rw, rw], body, metal=0.7, k=k)
        c.rod([(cx, top + 1.2), (cx, top + 3.8)], [1.25, 1.25], cap, metal=0.3, k=k)
        lab_top, lab_bot = top + 11.5, top + 17.5
        m = (abs(c.X - cx) < rw) & (c.Y > lab_top) & (c.Y < lab_bot)
        s = np.clip((c.X[m] - cx) / rw, -1, 1)
        n = np.stack([s, np.zeros_like(s), np.sqrt(1 - s * s)], -1)
        c.put(m, Canvas.lit(rgb(0xE8ECF0), n, k=k))
        m2 = m & (abs(c.Y - (lab_top + lab_bot) / 2) < 1.0)
        s = np.clip((c.X[m2] - cx) / rw, -1, 1)
        c.put(m2, Canvas.lit(rgb(0x2F6CD0), np.stack([s, 0 * s, np.sqrt(1 - s * s)], -1), k=k))
        for y in (top + 20.5, top + 23.0):
            c.line((cx - rw + 0.4, y), (cx + rw - 0.4, y), 0.5, rgb(0x7AA4C8), k)
    bottle(14.5, 1.5, 27.0, 3.7, 0.85)
    bottle(23.5, 2.5, 28.7, 4.0, 1.0)


def bandages(c):
    c.box(5, 8, 16, 11, 5, 4, rgb(0xE6E6E0))
    c.poly([(11.5, 10), (14.5, 10), (14.5, 12.3), (16.8, 12.3), (16.8, 14.7), (14.5, 14.7), (14.5, 17), (11.5, 17),
            (11.5, 14.7), (9.2, 14.7), (9.2, 12.3), (11.5, 12.3)], rgb(0xC82828))
    gauze = rgb(0xF0EEE4)
    c.poly([(19, 26.5), (13, 28.6), (8.5, 28.0), (5.5, 26.8), (11, 25.3), (17, 23.5)], gauze, 0.82)
    c.poly([(22, 16.3), (31, 14.3), (31, 26.0), (22, 28.0)], gauze, 0.95)
    c.rod([(22, 16.3), (22, 28.0)], 0.01, gauze)
    m = ((c.X - 22) / 3.6) ** 2 + ((c.Y - 22.15) / 5.9) ** 2 < 1
    c.put(m, gauze * 0.88)
    c.rod([(31, 14.3), (31, 26.0)], [0.01, 0.01], gauze)
    c.ellipse(31, 20.15, 3.6, 5.9, gauze, shade=1.05)
    for r in (2.6, 1.6):
        c.ellipse(31, 20.15, r, r * 1.62, gauze, shade=0.85, inner=(r - 0.35, (r - 0.35) * 1.62))
    c.ellipse(31, 20.15, 0.6, 1.0, rgb(0x9A9890))
    for x in (24.5, 27.5): c.line((x, 15.6 - (x - 22) * 0.22), (x, 27.4 - (x - 22) * 0.22), 0.35, gauze * 0.86)


def razor(c):
    f = along((12.0, 28.5), (27.5, 9.0))
    c.rod([f(0, 0), f(17, 0)], [1.6, 1.3], CHROME, metal=1)
    for u in np.arange(2.5, 13, 1.4):
        c.line(f(u, -1.15), f(u, 1.15), 0.35, DSTEEL)
    c.rod([f(-0.3, 0), f(1.2, 0)], [1.5, 1.5], CHROME, metal=1)
    h = lambda u, v: f(19.5 + u, v)
    c.rod([h(-2.3, 0), h(-0.8, 0)], [0.8, 0.8], CHROME, metal=1)
    c.poly([h(-1.6, -7.5), h(1.6, -7.7), h(1.6, 7.7), h(-1.6, 7.5)], CHROME, normal=(0.2, -0.5, 1), metal=1)
    c.line(h(-1.75, -7.6), h(-1.75, 7.6), 0.5, rgb(0xE8ECF2), 1)
    c.line(h(1.75, -7.8), h(1.75, 7.8), 0.5, rgb(0xE8ECF2), 0.9)
    c.poly([h(1.6, -7.7), h(2.8, -6.8), h(2.8, 6.8), h(1.6, 7.7)], DSTEEL, 0.9)


def matches(c):
    sleeve = rgb(0xD8B23A); tray = rgb(0xD4C8A8); head = rgb(0xC02424); stick = rgb(0xE0C088)
    c.poly([(33, 13), (39, 8), (39, 13), (33, 18)], tray, 0.75)
    c.poly([(17, 13), (33, 13), (33, 18), (17, 18)], tray, 0.92)
    c.poly([(17.6, 13), (23.6, 8), (39, 8), (33, 13)], tray * 0.45)
    for i in range(6):
        x = 21.0 + i * 2.0
        c.line((x - 1.5, 12.6), (x + 4.0, 9.0), 1.0, stick, 1.0)
        c.ellipse(x + 4.3, 8.9, 1.2, 1.0, head, dome=0.8)
    c.box(2, 13, 18, 10, 6, 5, sleeve)
    c.poly([(2, 16), (20, 16), (20, 19.5), (2, 19.5)], RED, 0.95)
    c.poly([(6, 16.8), (15, 16.8), (15, 18.7), (6, 18.7)], PAPER, 0.95)
    for (p, q) in (((9, 26.8), (25, 24.8)), ((14, 28.8), (30, 27.2))):
        c.line(p, q, 1.2, stick, 1.0)
        c.ellipse(p[0], p[1], 1.35, 1.2, head, dome=0.8)


def fuel_can(c):
    red = rgb(0xB42620)
    x, y, w, h, dx, dy = 5, 9, 22, 19, 6, 4
    c.box(x, y, w, h, dx, dy, red)
    for (p, q) in (((x + 2, y + 2), (x + w - 2, y + h - 2)), ((x + w - 2, y + 2), (x + 2, y + h - 2))):
        c.line(p, q, 2.0, red * 1.15)
        c.line((p[0], p[1] + 0.9), (q[0], q[1] + 0.9), 0.6, red * 0.68)
    c.poly([(x, y + h / 2 - 0.4), (x + w, y + h / 2 - 0.4), (x + w, y + h / 2 + 0.4), (x, y + h / 2 + 0.4)], red, 0.7)
    c.rod([(13.0, 7.4), (14.5, 2.8), (26.5, 2.8), (28.0, 7.4)], 0.95, red, metal=0.3)
    c.rod([(20.5, 3.0), (20.5, 6.6)], 0.8, red, metal=0.3, k=0.8)
    c.rod([(8.5, 7.8), (7.6, 4.2)], [1.9, 1.7], red, metal=0.3)
    c.ellipse(7.5, 3.6, 1.9, 1.1, rgb(0x2A2A2A), dome=0.4)


def generator_part(c):
    body = rgb(0x8A8E96)
    c.rod([(9, 14), (27, 14)], 7.0, body, metal=0.7, flat=0.85)
    for x in (12, 15, 18, 21):
        c.line((x, 7.4), (x, 20.6), 0.5, body * 0.6)
    c.ellipse(9, 14, 3.0, 7.0, rgb(0x6A6E76), dome=0.5, metal=0.6)
    c.ellipse(9, 14, 1.6, 3.6, rgb(0x3C3E44), dome=0.6, metal=0.6)
    c.ellipse(8.6, 13.0, 0.6, 1.0, CHROME, dome=0.8, metal=1)
    c.rod([(27, 14), (31, 14)], [6.2, 5.6], rgb(0x3A3C42), metal=0.6, flat=0.85)
    c.rod([(31, 14), (35.5, 14)], [1.5, 1.5], CHROME, metal=1)
    for i in range(6):
        y = 11.6 + i * 0.9
        c.line((33.0, y), (36.0, y), 0.35, DSTEEL)
    c.poly([(11, 21), (25, 21), (27, 26), (9, 26)], DSTEEL, normal=(0, -0.3, 1), metal=0.6)
    for x in (11.5, 24.5): c.ellipse(x, 24.2, 0.9, 0.7, CHROME, dome=0.8, metal=1)
    c.rod([(20, 7.5), (22, 3.5), (29, 2.2), (35, 4.5), (37.5, 9)], 0.75, rgb(0xC02424), metal=0.2)
    c.rod([(23, 7.5), (25, 5.5), (30, 5.6), (33.5, 8.5)], 0.75, rgb(0x262626), metal=0.2)
    c.rod([(37.5, 9), (38.3, 11)], 0.8, COPPER, metal=1)
    c.rod([(16, 7.4), (16, 6.2)], [1.4, 1.4], BRASS, metal=1)


def tool_kit(c):
    red = rgb(0xB8302A)
    c.box(4, 13, 27, 14, 6, 5, red)
    c.poly([(4, 16.4), (31, 16.4), (37, 11.4), (37, 12.4), (31, 17.4), (4, 17.4)], red, 0.5)
    for x in (8, 26):
        c.poly([(x, 15.3), (x + 2.2, 15.3), (x + 2.2, 18.6), (x, 18.6)], CHROME, normal=(0, -0.4, 1), metal=1)
    c.rod([(12.5, 10.7), (14.0, 4.5), (25.0, 4.5), (26.5, 10.7)], 1.0, BLACK, metal=0.3)
    c.rod([(16.5, 4.7), (22.5, 4.7)], 1.4, BLACK, metal=0.3)
    for (x0, x1) in ((6, 9), (28, 31)):
        c.poly([(x0, 13), (x0 + 1.2, 12), (x1 + 1.2, 12), (x1, 13)], DSTEEL, 1.0)


def duct_tape(c):
    tape = rgb(0x9CA0A8)
    cx, cy, rx, ry, hgt = 18.5, 12.0, 13.0, 8.0, 6.0
    m = (abs(c.X - cx) < rx) & (c.Y > cy) & (c.Y < cy + hgt)
    m |= ((c.X - cx) / rx) ** 2 + ((c.Y - cy - hgt) / ry) ** 2 < 1
    s = np.clip((c.X[m] - cx) / rx, -1, 1)
    n = np.stack([s, 0.2 * np.ones_like(s), np.sqrt(1 - s * s)], -1)
    c.put(m, Canvas.lit(tape, n, metal=0.5))
    for k in range(1, 4):
        y = cy + hgt * k / 4
        mm = m & (abs(((c.X - cx) / rx) ** 2 + ((c.Y - y) / ry) ** 2 - 1) < 0.02)
        c.put(mm, tape * 0.72)
    c.ellipse(cx, cy, rx, ry, tape, shade=1.15)
    c.ellipse(cx, cy, 6.8, 4.2, rgb(0xB08A5A), shade=0.95)
    c.ellipse(cx, cy, 5.8, 3.4, rgb(0x2A2622))
    m = (abs(c.X - cx) < 5.8) & (c.Y > cy) & (c.Y < cy + 1.5) & (((c.X - cx) / 5.8) ** 2 + ((c.Y - cy) / 3.4) ** 2 < 1)
    c.put(m & (((c.X - cx) / 5.8) ** 2 + ((c.Y - cy - 1.6) / 3.4) ** 2 >= 1), rgb(0x8A6A44))
    c.poly([(30.5, 16.5), (31.5, 13.0), (36.0, 22.5), (37.0, 27.5), (34.0, 28.8), (33.0, 23.5)], tape, normal=(0.4, -0.2, 1), metal=0.4)
    c.line((34.3, 28.6), (37.0, 27.3), 0.5, tape * 0.6)


def rope(c):
    col = rgb(0xD6BE88)
    rings = [(19.0, 17.5, 15.5, 9.5), (19.5, 16.5, 13.8, 8.4), (20.0, 15.5, 12.2, 7.4)]
    for i, (cx, cy, rx, ry) in enumerate(rings):
        th = np.linspace(0, 2 * math.pi, 60)
        pts = [(cx + rx * math.cos(t), cy + ry * math.sin(t)) for t in th]
        c.rod(pts, 1.55, col, metal=0.2, k=0.9 + 0.06 * i)
        for t in th[::2]:
            x, y = cx + rx * math.cos(t), cy + ry * math.sin(t)
            tx, ty = -math.sin(t), math.cos(t)
            c.line((x - tx * 0.4 - ty * 1.2, y - ty * 0.4 + tx * 1.2), (x + tx * 0.4 + ty * 1.2, y + ty * 0.4 - tx * 1.2), 0.45, col * 0.62)
    c.rod([(33.5, 18.0), (36.5, 24.0), (34.0, 28.3), (27.0, 28.6)], 1.55, col, metal=0.2)
    c.ellipse(26.6, 28.4, 1.6, 1.4, col, shade=0.75)


def nails_boards(c):
    for i, (y, x0, x1) in enumerate([(19.5, 2.0, 36.0), (14.5, 4.0, 37.5), (9.5, 1.5, 34.0)]):
        f = along((x0, y + 5), (x1, y - 2))
        wood = [WOOD, LWOOD, rgb(0xB07C48)][i]
        top = [f(0, -2.6), f(34, -2.6), f(34, 0.9), f(0, 0.9)]
        c.poly(top, wood, 1.05)
        c.poly([f(0, 0.9), f(34, 0.9), f(34, 2.4), f(0, 2.4)], wood, 0.65)
        c.poly([f(34, -2.6), f(34.9, -2.8), f(34.9, 2.2), f(34, 2.4)], wood, 0.85)
        for j, v in enumerate((-1.6, -0.2)):
            c.line(f(3 + 5 * j, v), f(22 + 6 * j, v + 0.4), 0.35, wood * 0.72)
    for (x, y, a) in [(9, 3.5, 0.3), (18, 5.5, -0.45), (27, 2.5, 0.2), (30, 23.5, 0.5), (6, 26.0, -0.25)]:
        d = (math.cos(a), math.sin(a))
        c.rod([(x, y), (x + d[0] * 6.5, y + d[1] * 6.5)], [0.6, 0.25], CHROME, metal=1)
        c.rod([(x - d[1] * 1.3, y + d[0] * 1.3), (x + d[1] * 1.3, y - d[0] * 1.3)], 0.7, CHROME, metal=1)


def spare_parts(c):
    # coil spring
    f = along((3.0, 22.0), (19.0, 3.5))
    pts = [f(u, 2.6 * math.sin(u * 2.3)) for u in np.linspace(0, 23, 70)]
    c.rod(pts, 0.6, STEEL, metal=1)
    # hinge
    c.poly([(16, 14), (26, 12.5), (27, 21.5), (17, 23)], CHROME, normal=(0.1, -0.3, 1), metal=0.8)
    c.poly([(26, 12.5), (35, 11.5), (36, 20.5), (27, 21.5)], CHROME, normal=(-0.2, -0.3, 1), metal=0.8)
    c.rod([(26, 12.0), (27, 22.0)], 1.0, CHROME, metal=1)
    for (x, y) in [(19.5, 16.5), (21.5, 20.0), (31, 14.5), (32, 18.5)]:
        c.ellipse(x, y, 0.8, 0.8, rgb(0x202024))
    # bolt and nut
    f = along((8.0, 28.5), (24.0, 26.0))
    c.rod([f(0, 0), f(12, 0)], 1.2, DSTEEL, metal=1)
    for u in np.arange(1.0, 11, 1.0): c.line(f(u, -1.2), f(u + 0.4, 1.2), 0.3, DSTEEL * 0.6)
    hx = f(13.5, 0)
    c.poly([(hx[0] - 1.6, hx[1] - 2.6), (hx[0] + 1.4, hx[1] - 2.8), (hx[0] + 2.0, hx[1]), (hx[0] + 1.6, hx[1] + 2.4),
            (hx[0] - 1.4, hx[1] + 2.6), (hx[0] - 2.0, hx[1])], STEEL, normal=(0, -0.3, 1), metal=1)
    nx, ny = 33.5, 26.0
    hexa = [(nx + 3.2 * math.cos(t), ny + 2.4 * math.sin(t)) for t in np.linspace(0, 2 * math.pi, 7)[:-1] + 0.3]
    c.poly([(x, y + 1.4) for x, y in hexa], BRASS, 0.6)
    c.poly(hexa, BRASS, normal=(0, -0.2, 1), metal=1)
    c.ellipse(nx, ny, 1.3, 1.0, rgb(0x2A2418))


def warm_clothes(c):
    knit = rgb(0x9A3A30)
    body = [(13, 5.5), (27, 5.5), (32.5, 8), (38.5, 22), (35, 23.6), (30, 13.5), (30, 26.5), (10, 26.5), (10, 13.5),
            (5, 23.6), (1.5, 22), (7.5, 8)]
    c.grad(body, knit, (8, 5), (30, 27), 1.15, 0.8)
    c.ellipse(20, 5.5, 4.2, 2.6, rgb(0x6E2620))
    c.ellipse(20, 5.5, 4.2, 2.6, knit, shade=1.2, inner=(3.2, 1.7))
    c.poly([(10, 24.0), (30, 24.0), (30, 26.5), (10, 26.5)], knit, 0.75)
    for x in np.arange(10.6, 30, 1.1): c.line((x, 24.2), (x, 26.3), 0.35, knit * 0.5)
    for (p, q) in (((1.5, 22), (5, 23.6)), ((38.5, 22), (35, 23.6))):
        c.line(p, q, 1.8, knit * 0.72)
    for y in (12.5, 15.5):
        for x in np.arange(11.0, 29.5, 2.0):
            c.line((x, y), (x + 1, y + 1.2), 0.55, rgb(0xE8E0C8)); c.line((x + 2, y), (x + 1, y + 1.2), 0.55, rgb(0xE8E0C8))
    c.line((10.3, 18.6), (29.7, 18.6), 0.7, knit * 0.6)
    c.line((10.3, 10.0), (29.7, 10.0), 0.7, knit * 0.6)
    c.line((10.0, 13.5), (10.0, 24), 0.45, knit * 0.6); c.line((30.0, 13.5), (30.0, 24), 0.45, knit * 0.6)


def cash_box(c):
    tin = rgb(0x4E6A58)
    c.box(4, 14, 26, 13, 6, 5, tin)
    c.poly([(4, 14), (30, 14), (30, 15.2), (4, 15.2)], tin, 1.3)
    c.poly([(3.6, 12.6), (10, 6.0), (36.4, 6.0), (30, 12.6)], tin, 0.55)
    note = rgb(0x8AB070)
    c.poly([(9, 12.2), (13, 4.0), (26, 3.2), (24, 12.2)], note, 1.0)
    c.poly([(13.6, 11.8), (19, 2.0), (31, 2.4), (28, 11.8)], note, 0.9)
    c.ellipse(22.5, 7.0, 2.4, 1.8, note * 0.75, inner=(1.5, 1.0))
    c.poly([(3.0, 12.6), (30.6, 12.6), (30.6, 14), (3.0, 14)], tin, 0.9)
    c.ellipse(17, 20.5, 2.4, 2.4, CHROME, dome=0.6, metal=1)
    c.poly([(16.5, 19.5), (17.5, 19.5), (17.5, 22.0), (16.5, 22.0)], rgb(0x1A1A1A))
    c.ellipse(17, 19.4, 0.8, 0.8, rgb(0x1A1A1A))
    c.ellipse(9.0, 25.3, 2.4, 1.6, BRASS, dome=0.5, metal=1)
    c.rod([(12, 26.5), (12, 27.6)], 2.4, BRASS, metal=0.8, flat=0.4)


def books(c):
    def book(x, y, w, h, d, col):
        c.poly([(x, y), (x + d, y - d * 0.7), (x + w + d, y - d * 0.7), (x + w, y)], col, 1.12)
        c.poly([(x, y), (x + w, y), (x + w, y + h), (x, y + h)], col, 0.82)
        c.poly([(x + w, y), (x + w + d, y - d * 0.7), (x + w + d, y + h - d * 0.7), (x + w, y + h)], PAPER, 0.9)
        for k in (0.33, 0.66):
            c.line((x + w + 0.2, y + h * k), (x + w + d - 0.2, y + h * k - d * 0.7), 0.3, PAPER * 0.75)
        c.line((x + 2, y + h * 0.5), (x + w * 0.45, y + h * 0.5), 0.6, col * 1.5)
    book(5, 22, 26, 5, 8, rgb(0x2E4C86))
    book(8, 17, 22, 5, 7, rgb(0xA43228))
    book(4, 12, 25, 5, 7, rgb(0x3A6A40))
    c.poly([(16, 7.5), (19.5, 5.0), (21.5, 5.0), (18, 7.5)], rgb(0xD8D0B0), 1.0)


def radio(c):
    body = rgb(0xD8842C)
    c.rod([(29.5, 9.0), (36.8, 0.8)], [0.6, 0.45], CHROME, metal=1)
    c.box(3, 10, 28, 16, 5, 4, body)
    c.poly([(5, 12.5), (17, 12.5), (17, 24), (5, 24)], rgb(0x2E2E30), 1.0)
    for y in np.arange(13.6, 24, 1.6):
        for x in np.arange(6.0, 16.6, 1.6): c.ellipse(x, y, 0.5, 0.5, rgb(0x56565A))
    c.poly([(19, 13), (29, 13), (29, 17.6), (19, 17.6)], rgb(0xE8E0B8), 1.0)
    for x in np.arange(20, 28.6, 1.3): c.line((x, 13.4), (x, 14.6 if int(x) % 2 else 15.4), 0.3, rgb(0x303030))
    c.line((24.5, 13.2), (24.5, 17.4), 0.45, rgb(0xC02020))
    c.ellipse(21.8, 21.5, 2.2, 2.2, rgb(0x303032), dome=0.7, metal=0.5)
    c.ellipse(27.0, 21.5, 1.6, 1.6, rgb(0x303032), dome=0.7, metal=0.5)
    c.rod([(10, 5.0), (10, 3.6), (22, 3.6), (22, 5.0)], 0.8, rgb(0x303032), metal=0.3)
    c.rod([(33.5, 16.0), (37.5, 21.5)], 0.8, rgb(0x303032), metal=0.3)
    c.rod([(37.5, 21.5), (38.0, 24.5)], 1.0, rgb(0x303032), metal=0.3)


def binoculars(c):
    blk = rgb(0x34343A)
    for (ex, ey, ox, oy) in [(12.5, 6.0, 9.5, 21.5), (28.5, 5.0, 31.0, 20.5)]:
        c.rod([(ex, ey), (ex + (ox - ex) * 0.35, ey + (oy - ey) * 0.35)], [2.6, 3.4], blk, metal=0.4)
        c.rod([(ex + (ox - ex) * 0.4, ey + (oy - ey) * 0.4), (ox, oy)], [4.2, 4.6], blk, metal=0.4)
        c.ellipse(ex, ey - 0.4, 2.1, 1.3, rgb(0x1A1A1E))
        c.ellipse(ox, oy + 1.0, 4.4, 3.2, rgb(0x55555C), dome=0.5, metal=0.6)
        c.ellipse(ox, oy + 1.0, 3.4, 2.4, rgb(0x4A3A7A), dome=0.9, metal=1)
        c.ellipse(ox - 1.2, oy + 0.2, 1.0, 0.7, rgb(0xC8D8F0))
    c.rod([(15.0, 9.5), (26.0, 9.0)], 1.5, DSTEEL, metal=0.8)
    c.rod([(20.5, 6.5), (20.5, 11.5)], 1.6, DSTEEL, metal=0.8)
    c.ellipse(20.5, 6.4, 1.8, 1.2, CHROME, dome=0.7, metal=1)


def road_map(c):
    base = rgb(0xDCD6BC); grass = rgb(0x9CBA80)
    xs = [2, 11, 20, 29, 38]; top = [8, 4, 8, 4, 8]; bot = [26, 22, 26, 22, 26]
    for i in range(4):
        pts = [(xs[i], top[i]), (xs[i + 1], top[i + 1]), (xs[i + 1], bot[i + 1]), (xs[i], bot[i])]
        sh = 1.08 if top[i] > top[i + 1] else 0.82
        c.poly(pts, base, sh)
        def P(u, v, i=i):  # u 0..1 across panel, v 0..1 down
            x = xs[i] + (xs[i + 1] - xs[i]) * u
            y0 = top[i] + (top[i + 1] - top[i]) * u; y1 = bot[i] + (bot[i + 1] - bot[i]) * u
            return (x, y0 + (y1 - y0) * v)
        c.poly([P(0.0, 0.55), P(0.6, 0.62), P(0.7, 1.0), P(0.0, 1.0)] if i % 2 else [P(0.3, 0.0), P(1.0, 0.0), P(1.0, 0.3), P(0.5, 0.35)], grass, sh)
    for i in range(4):
        sh = 1.08 if top[i] > top[i + 1] else 0.82
        def P(u, v, i=i):
            x = xs[i] + (xs[i + 1] - xs[i]) * u
            y0 = top[i] + (top[i + 1] - top[i]) * u; y1 = bot[i] + (bot[i + 1] - bot[i]) * u
            return (x, y0 + (y1 - y0) * v)
        c.line(P(0, 0.42 + 0.04 * (i % 2)), P(1, 0.42 + 0.04 * ((i + 1) % 2)), 1.2, rgb(0xE0B030), sh)
        c.line(P(0.55 - 0.1 * i, 0), P(0.45 - 0.1 * i + 0.3, 1), 0.7, rgb(0xFFFFFF), sh)
        c.line(P(0, 0.8), P(1, 0.72 + 0.1 * (i % 2)), 0.7, rgb(0x5080C0), sh)
    c.ellipse(24.5, 13.8, 3.0, 2.4, rgb(0xC81E1E), inner=(2.2, 1.6))
    c.line((14, 16), (17, 19), 0.55, rgb(0xC81E1E)); c.line((17, 16), (14, 19), 0.55, rgb(0xC81E1E))


def hunting_rifle(c):
    blued = rgb(0x44464E)
    c.rod([(0.8, 13.0), (22.0, 13.0)], 0.9, blued, metal=1)
    c.poly([(9.0, 13.6), (21.5, 13.6), (22.0, 16.3), (10.0, 15.6)], WOOD, normal=(0, -0.2, 1))
    c.poly([(19.5, 11.6), (28.5, 11.6), (28.5, 15.0), (19.5, 15.0)], blued, normal=(0, -0.4, 1), metal=0.8)
    c.poly([(21.5, 13.8), (29, 13.8), (31.5, 16.0), (39.5, 16.5), (39.5, 23.0), (36.5, 23.2), (30.5, 19.2), (26.5, 19.0), (24.5, 16.6), (21.5, 16.4)],
           WOOD, normal=(0, -0.3, 1))
    c.line((30.6, 16.2), (39.3, 16.6), 0.6, LWOOD)
    c.poly([(39.4, 16.5), (40.0, 16.5), (40.0, 23.0), (39.4, 23.0)], rgb(0x202020))
    c.rod([(24.5, 16.8), (26.0, 19.0), (28.0, 19.0)], 0.45, blued, metal=1)
    c.rod([(26.0, 12.4), (27.0, 15.0)], 0.5, CHROME, metal=1)
    c.ellipse(27.3, 15.3, 0.8, 0.8, CHROME, dome=0.8, metal=1)
    c.rod([(16.5, 9.2), (28.5, 9.2)], 1.15, BLACK, metal=0.7)
    c.rod([(14.5, 9.2), (17.0, 9.2)], 1.7, BLACK, metal=0.7)
    c.rod([(28.0, 9.2), (30.5, 9.2)], 1.45, BLACK, metal=0.7)
    c.ellipse(14.4, 9.2, 0.6, 1.5, rgb(0x6A7AB0), dome=0.8, metal=1)
    for x in (20, 25.5): c.poly([(x, 10.0), (x + 1.5, 10.0), (x + 1.5, 11.8), (x, 11.8)], blued, 0.9)


def pump_shotgun(c):
    blued = rgb(0x4A4C54)
    c.rod([(0.8, 12.0), (24.0, 12.0)], 0.85, blued, metal=1)
    c.rod([(2.5, 14.3), (20.0, 14.3)], 0.75, blued, metal=0.8)
    c.rod([(7.0, 14.0), (16.0, 14.0)], [1.55, 1.55], WOOD, metal=0.2)
    for x in np.arange(8.0, 15.5, 1.1): c.line((x, 12.8), (x, 15.3), 0.3, WOOD * 0.65)
    c.ellipse(1.0, 11.5, 0.4, 0.5, CHROME)
    c.poly([(19.5, 10.6), (28.5, 10.6), (28.5, 16.2), (19.5, 16.2)], blued, normal=(0, -0.4, 1), metal=0.8)
    c.line((21.0, 13.0), (26.5, 13.0), 0.5, blued * 0.55)
    c.poly([(28.5, 11.0), (30.0, 11.0), (39.6, 14.0), (39.6, 21.0), (36.5, 21.2), (31.0, 16.8), (28.5, 16.4)], WOOD, normal=(0, -0.3, 1))
    c.line((30.0, 11.3), (39.4, 14.2), 0.6, LWOOD)
    c.poly([(39.2, 14.0), (40.0, 14.0), (40.0, 21.0), (39.2, 21.0)], rgb(0x202020))
    c.rod([(24.0, 16.2), (25.0, 18.4), (27.5, 18.4), (28.3, 16.2)], 0.4, blued, metal=1)
    c.line((26.0, 16.0), (25.6, 17.6), 0.45, blued * 0.6)


ICONS = {
    "crowbar": crowbar, "machete": machete, "axe": axe, "tyre_iron": tyre_iron, "bat": bat,
    "rifle_rounds": rifle_rounds, "bottled_water": bottled_water, "bandages": bandages, "razor": razor,
    "matches": matches, "fuel_can": fuel_can, "generator_part": generator_part, "tool_kit": tool_kit,
    "duct_tape": duct_tape, "rope": rope, "nails_boards": nails_boards, "spare_parts": spare_parts,
    "warm_clothes": warm_clothes, "cash_box": cash_box, "books": books, "radio": radio,
    "binoculars": binoculars, "road_map": road_map, "hunting_rifle": hunting_rifle, "pump_shotgun": pump_shotgun,
}


def draw(name):
    c = Canvas(); ICONS[name](c)
    return c.image(seed=sum(map(ord, name)))


def sheet(images, out):
    """All new icons at 1x and 4x, then six of the imported ones for comparison, on the dark game panel."""
    ref = ["knife", "manhole_opener", "browning_hp", "hand_gun_bullets", "lighter", "blue_case"]
    cells = [(n, im) for n, im in images.items()] + [("ref:" + r, Image.open(OUT / f"{r}.png").convert("RGBA")) for r in ref]
    cw, ch, cols = 40 * 4 + 60, 30 * 4 + 10, 5
    rows = (len(cells) + cols - 1) // cols
    sh = Image.new("RGBA", (cols * cw, rows * ch), (36, 38, 46, 255))
    for i, (n, im) in enumerate(cells):
        x, y = (i % cols) * cw, (i // cols) * ch
        bg = (54, 50, 44, 255) if n.startswith("ref:") else (36, 38, 46, 255)
        sh.paste(Image.new("RGBA", (cw - 4, ch - 4), bg), (x + 2, y + 2))
        sh.alpha_composite(im, (x + 8, y + 8))
        sh.alpha_composite(im.resize((160, 120), Image.NEAREST), (x + 54, y + 5))
    sh.save(out)


if __name__ == "__main__":
    images = {n: draw(n) for n in ICONS}
    if "--sheet" in sys.argv:
        sheet(images, sys.argv[sys.argv.index("--sheet") + 1])
    else:
        for n, im in images.items(): im.save(OUT / f"{n}.png")
        print(f"wrote {len(images)} icons to {OUT}")
