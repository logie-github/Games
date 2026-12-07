"""Reader + software renderer for ASCII Neverwinter Nights .mdl creature models.

Models are rigid part hierarchies (trimesh / danglymesh nodes) animated by per-node
position / orientation keys that live in the model or one of its supermodels.
"""
import math, os
import numpy as np
from PIL import Image


def axis_angle(x, y, z, a):
    n = math.sqrt(x * x + y * y + z * z)
    if n < 1e-9: return np.eye(3)
    x, y, z = x / n, y / n, z / n; c, s = math.cos(a), math.sin(a); t = 1 - c
    return np.array([[t*x*x + c, t*x*y - s*z, t*x*z + s*y], [t*x*y + s*z, t*y*y + c, t*y*z - s*x], [t*x*z - s*y, t*y*z + s*x, t*z*z + c]])


def quat(x, y, z, a):
    n = math.sqrt(x * x + y * y + z * z) or 1.0; s = math.sin(a / 2) / n
    return np.array([math.cos(a / 2), x * s, y * s, z * s])


def quat_mat(q):
    w, x, y, z = q / np.linalg.norm(q)
    return np.array([[1-2*(y*y+z*z), 2*(x*y-w*z), 2*(x*z+w*y)], [2*(x*y+w*z), 1-2*(x*x+z*z), 2*(y*z-w*x)], [2*(x*z-w*y), 2*(y*z+w*x), 1-2*(x*x+y*y)]])


def slerp(a, b, t):
    d = float(np.dot(a, b))
    if d < 0: b, d = -b, -d
    if d > 0.9995: return a + (b - a) * t
    th = math.acos(d)
    return (math.sin((1 - t) * th) * a + math.sin(t * th) * b) / math.sin(th)


class Node:
    def __init__(self, kind, name):
        self.kind, self.name, self.parent = kind, name.lower(), None
        self.pos, self.rot = np.zeros(3), (0.0, 0.0, 0.0, 0.0)
        self.verts = self.faces = self.tverts = None
        self.bitmap, self.render = None, True
        self.poskeys, self.rotkeys = [], []
        self.weights = None          # skin only: per vertex [(bone, weight), ...]


class Model:
    def __init__(self, path):
        self.name = os.path.splitext(os.path.basename(path))[0].lower()
        self.supermodel, self.nodes, self.anims = None, [], {}
        lines = open(path, errors="replace").read().splitlines()
        i, cur, anim = 0, None, None

        def block(count):
            nonlocal i
            rows = []
            if count is None:                      # keyed list terminated by "endlist"
                while lines[i + 1].split()[:1] != ["endlist"]:
                    i += 1; rows.append([float(v) for v in lines[i].split()])
                i += 1
            else:
                for _ in range(count):
                    i += 1; rows.append([float(v) for v in lines[i].split()])
            return rows

        while i < len(lines):
            t = lines[i].split()
            if t and not t[0].startswith("#"):
                k = t[0].lower()
                if k == "setsupermodel": self.supermodel = None if t[2].lower() == "null" else t[2].lower()
                elif k == "newanim": anim = dict(length=1.0, nodes={}); self.anims[t[1].lower()] = anim
                elif k == "doneanim": anim = None
                elif k == "length" and anim is not None and cur is None: anim["length"] = float(t[1])
                elif k == "node":
                    cur = Node(t[1].lower(), t[2])
                    if anim is None: self.nodes.append(cur)
                    else: anim["nodes"][cur.name] = cur
                elif k == "endnode": cur = None
                elif cur is not None:
                    if k == "parent": cur.parent = None if t[1].lower() == "null" else t[1].lower()
                    elif k == "position": cur.pos = np.array([float(v) for v in t[1:4]])
                    elif k == "orientation": cur.rot = tuple(float(v) for v in t[1:5])
                    elif k == "bitmap": cur.bitmap = t[1].lower()
                    elif k == "render": cur.render = t[1] != "0"
                    elif k == "verts": cur.verts = np.array(block(int(t[1])))[:, :3]
                    elif k == "tverts": cur.tverts = np.array(block(int(t[1])))[:, :2]
                    elif k == "faces": cur.faces = np.array(block(int(t[1])), dtype=float).astype(int)
                    elif k == "positionkey": cur.poskeys = block(int(t[1]) if len(t) > 1 else None)
                    elif k == "orientationkey": cur.rotkeys = block(int(t[1]) if len(t) > 1 else None)
                    elif k == "weights":
                        cur.weights = []
                        for _ in range(int(t[1])):
                            i += 1; w = lines[i].split()
                            cur.weights.append([(w[j].lower(), float(w[j + 1])) for j in range(0, len(w) - 1, 2)])
                    elif k in ("constraints", "colors", "normals") and len(t) > 1 and t[1].isdigit(): i += int(t[1])
            i += 1


class Library:
    """Loads models from a folder and resolves supermodel chains for animations."""
    def __init__(self, folder): self.folder, self.cache, self.tex = folder, {}, {}

    def model(self, name):
        name = name.lower()
        if name not in self.cache:
            p = os.path.join(self.folder, name + ".mdl")
            self.cache[name] = Model(p) if os.path.exists(p) else None
        return self.cache[name]

    def anim(self, model, name):
        m = model
        while m is not None:
            if name in m.anims: return m.anims[name]
            m = self.model(m.supermodel) if m.supermodel else None
        return None

    def texture(self, name):
        if name not in self.tex:
            p = os.path.join(self.folder, name + ".tga")
            self.tex[name] = np.asarray(Image.open(p).convert("RGBA"))[::-1] if os.path.exists(p) else None
        return self.tex[name]


def sample(keys, t, rot):
    if not keys: return None
    if t <= keys[0][0]: k = keys[0][1:]; return quat(*k) if rot else np.array(k[:3])
    for a, b in zip(keys, keys[1:]):
        if a[0] <= t <= b[0]:
            f = (t - a[0]) / (b[0] - a[0]) if b[0] > a[0] else 0.0
            if rot: return slerp(quat(*a[1:5]), quat(*b[1:5]), f)
            return np.array(a[1:4]) * (1 - f) + np.array(b[1:4]) * f
    k = keys[-1][1:]; return quat(*k) if rot else np.array(k[:3])


def _worlds(model, anim, t):
    world = {}
    for n in model.nodes:
        R, p = axis_angle(*n.rot), n.pos
        an = anim["nodes"].get(n.name) if anim else None
        if an is not None:
            q = sample(an.rotkeys, t, True); pp = sample(an.poskeys, t, False)
            if q is not None: R = quat_mat(q)
            if pp is not None: p = pp
        M = np.eye(4); M[:3, :3] = R; M[:3, 3] = p
        if n.parent in world: M = world[n.parent] @ M
        world[n.name] = M
    return world


def pose(lib, model, anim_name=None, phase=0.0):
    """World-space triangles for the model: (verts[n,3,3], uvs[n,3,2], texture name per tri)."""
    anim = lib.anim(model, anim_name) if anim_name else None
    world = _worlds(model, anim, phase * anim["length"] if anim else 0.0)
    bind = _worlds(model, None, 0.0) if anim else world
    tris, uvs, texs = [], [], []
    for n in model.nodes:
        if n.kind not in ("trimesh", "danglymesh", "skin") or not n.render or n.verts is None or n.faces is None or not n.bitmap or n.bitmap == "null": continue
        if n.kind == "skin" and n.weights and anim:
            # Linear blend skinning from the bind pose stored in the geometry block.
            vb = np.c_[n.verts @ bind[n.name][:3, :3].T + bind[n.name][:3, 3], np.ones(len(n.verts))]
            v = np.zeros((len(n.verts), 3)); skinM = {}
            for vi, ws in enumerate(n.weights):
                tot = sum(w for b, w in ws if b in world) or 1.0
                for b, w in ws:
                    if b not in world: continue
                    if b not in skinM: skinM[b] = world[b] @ np.linalg.inv(bind[b])
                    v[vi] += (w / tot) * (skinM[b] @ vb[vi])[:3]
        else:
            M = world[n.name]; v = n.verts @ M[:3, :3].T + M[:3, 3]
        tris.append(v[n.faces[:, :3]])
        uvs.append(n.tverts[n.faces[:, 4:7]] if n.tverts is not None else np.zeros((len(n.faces), 3, 2)))
        texs += [n.bitmap] * len(n.faces)
    return np.concatenate(tris), np.concatenate(uvs), texs


def render(lib, tris, uvs, texs, size=(256, 384), yaw=0.0, pitch=10.0, scale=None, center=None, light=(0.35, -0.6, 0.72)):
    """Orthographic render looking along the ground toward the model. Returns RGBA uint8.
    yaw 0 looks at the model's front (models face -Y); pitch tilts the lens down."""
    W, H = size
    cy, sy = math.cos(math.radians(yaw)), math.sin(math.radians(yaw)); cp, sp = math.cos(math.radians(pitch)), math.sin(math.radians(pitch))
    Rz = np.array([[cy, -sy, 0], [sy, cy, 0], [0, 0, 1]])
    right, fwd, up = np.array([1.0, 0, 0]), np.array([0, cp, -sp]), np.array([0, sp, cp])   # camera sits at -Y looking +Y
    V = np.stack([right, up, fwd]) @ Rz
    P = tris @ V.T                                   # x right, y up, z depth (bigger = farther)
    if scale is None:
        span = max(P[..., 0].max() - P[..., 0].min(), (P[..., 1].max() - P[..., 1].min()) * W / H)
        scale = W * 0.92 / span
    if center is None: center = ((P[..., 0].max() + P[..., 0].min()) / 2, (P[..., 1].max() + P[..., 1].min()) / 2)
    sx = (P[..., 0] - center[0]) * scale + W / 2; syy = H / 2 - (P[..., 1] - center[1]) * scale
    nrm = np.cross(tris[:, 1] - tris[:, 0], tris[:, 2] - tris[:, 0]); nrm /= (np.linalg.norm(nrm, axis=1, keepdims=True) + 1e-12)
    L = np.array(light) / np.linalg.norm(light)
    shade = 0.5 + 0.6 * np.abs(nrm @ (Rz.T @ L))
    img = np.zeros((H, W, 4), np.uint8); zb = np.full((H, W), 1e9)
    for i in range(len(tris)):
        x, y, z = sx[i], syy[i], P[i, :, 2]
        x0, x1 = max(int(math.floor(x.min())), 0), min(int(math.ceil(x.max())), W - 1)
        y0, y1 = max(int(math.floor(y.min())), 0), min(int(math.ceil(y.max())), H - 1)
        if x0 > x1 or y0 > y1: continue
        den = (y[1] - y[2]) * (x[0] - x[2]) + (x[2] - x[1]) * (y[0] - y[2])
        if abs(den) < 1e-9: continue
        gx, gy = np.meshgrid(np.arange(x0, x1 + 1) + 0.5, np.arange(y0, y1 + 1) + 0.5)
        a = ((y[1] - y[2]) * (gx - x[2]) + (x[2] - x[1]) * (gy - y[2])) / den
        b = ((y[2] - y[0]) * (gx - x[2]) + (x[0] - x[2]) * (gy - y[2])) / den
        c = 1 - a - b
        zz = a * z[0] + b * z[1] + c * z[2]
        m = (a >= -1e-4) & (b >= -1e-4) & (c >= -1e-4) & (zz < zb[y0:y1 + 1, x0:x1 + 1])
        if not m.any(): continue
        tex = lib.texture(texs[i])
        if tex is None: col = np.tile(np.array([150, 150, 150, 255.0]), (int(m.sum()), 1))
        else:
            u = (a * uvs[i, 0, 0] + b * uvs[i, 1, 0] + c * uvs[i, 2, 0])[m]; v = (a * uvs[i, 0, 1] + b * uvs[i, 1, 1] + c * uvs[i, 2, 1])[m]
            th, tw = tex.shape[:2]
            col = tex[(np.floor(v * th).astype(int)) % th, (np.floor(u * tw).astype(int)) % tw].astype(float)
        col[:, :3] = np.clip(col[:, :3] * shade[i], 0, 255); col[:, 3] = 255
        sub = img[y0:y1 + 1, x0:x1 + 1]; sub[m] = col.astype(np.uint8)
        zb[y0:y1 + 1, x0:x1 + 1][m] = zz[m]
    return img, scale, center
