#!/usr/bin/env python3
"""Bakes static OBJ characters made of rigid body parts (PS1-era rips) into walking sprite atlases.

  python3 tools/bake_parts.py zombies ROOT [id ...] [--preview OUT.png]   -> assets/zombies (low, mid, high)
  python3 tools/bake_parts.py npcs ROOT [id ...] [--preview OUT.png]      -> assets/npcs (low, lowmid, mid + poses)

ROOT holds the unpacked archives (SETS below gives each model's OBJ under it; COLLADA files go through
dae_to_obj.py first). The meshes have no skeleton and no part names, so the parts are found as connected
pieces of the mesh and given a role by where they sit on the body (head, torso, upper arm, forearm and hand,
thigh, shin and foot); the joints are read off where those pieces meet. A mesh that is one welded skin is
split triangle by triangle instead. The walk and the seated poses are bake_humans.py's.
"""
import sys, os, json, math
from multiprocessing import Pool
import numpy as np
from PIL import Image, ImageFilter
import bake_zombies as bz
import bake_humans as bh

H = bh.HEIGHT
ASSETS = os.path.join(bh.ROOT, "app", "src", "main", "assets")
Z = lambda i: (f"zombie_{i:02d}", dict(obj=f"Zombie{i}.obj", walk=1.667))
G = "npc/"; P = "npc2/"
SETS = {
    "zombies": dict(out="zombies", index="zombies.json", pitch=bz.PITCH, poses=["lunge"], names=["attack"], models=dict(Z(i) for i in range(1, 7))),
    "npcs": dict(out="npcs", index="npcs.json", pitch=bh.PITCH, poses=bh.POSES, names=bh.POSES, looks=True, models={
        "birdman": dict(obj=G + "Birdman/Birdman.obj"), "cain": dict(fixed=True, obj=G + "Cain/Cain.obj"),
        "crovic": dict(undress=True, obj=G + "Crovic/Crovic.obj"), "drunk_man": dict(undress=True, obj=G + "Drunk_Man/Drunk Man.obj"),
        "joule": dict(undress=True, obj=G + "Joule/Joule.obj"), "lilia": dict(bare=True, one=True, obj=G + "Lilia/Lilia.obj", m=1.66, skirt=True),
        "priest": dict(one=True, obj=G + "Priest/Priest.obj", skirt=True), "receptionist": dict(undress=True, band=True, obj=G + "Receptionist/Receptionist.obj", m=1.68),
        "rion": dict(obj=G + "Rion_Early/Rion Unused.obj", m=1.68), "suit_man": dict(undress=True, obj=G + "Suit_Man/Suit Man.obj"),
        "suzan": dict(undress=True, band=True, bare=True, obj=G + "Suzan/Suzan.obj", m=1.68, skirt=True), "terrorist": dict(undress=True, obj=G + "Terrorist/Terrorist.obj"),
        "andy": dict(fixed=True, obj=P + "Andy_Holland/AndyHolland.obj", m=1.62), "ark": dict(undress=True, obj=P + "Ark_Thompson/ArkThompson.obj"),
        "aya": dict(undress=True, band=True, obj=P + "Aya_Brea_Jacket/aya_jacket.obj", m=1.68), "cheryl": dict(bare=True, one=True, obj=P + "Cheryl_Mason/Cheryl.obj", m=1.2, skirt=True),
        "cop": dict(undress=True, obj=P + "Cop/cop.obj"), "eve": dict(fixed=True, one=True, obj=P + "Eve/eve.obj", m=1.4, skirt=True),
        "harry": dict(undress=True, obj=P + "Harry_Mason/Harry Mason/Harry.obj"), "jodie": dict(fixed=True, obj=P + "Jodie_Bouquet/Jodie.obj", m=1.68, skirt=True),
        "lily": dict(obj=P + "Lily_Klein/LilyKlein.obj", m=1.4), "lott": dict(obj=P + "Lott_Klein/LottKlein.obj", m=1.52),
        "kaufmann": dict(obj=P + "Michael_Kaufmann/Kaufmann.obj"),
    }),
}


def load(path):
    d = os.path.dirname(path); mt, m, cur = {}, None, None; V, VT, F = [], [], []
    for l in open(os.path.splitext(path)[0] + ".mtl", errors="ignore"):
        q = l.split()
        if q[:1] == ["newmtl"]: m = " ".join(q[1:])
        elif q[:1] == ["map_Kd"]: mt[m] = os.path.join(d, " ".join(q[1:]))
    for l in open(path, errors="ignore"):
        q = l.split()
        if not q: continue
        if q[0] == "v": V.append([float(x) for x in q[1:4]])
        elif q[0] == "vt": VT.append([float(x) for x in q[1:3]])
        elif q[0] == "usemtl": cur = mt[" ".join(q[1:])]
        elif q[0] == "f":
            c = [tuple(int(i) - 1 for i in s.split("/")[:2]) for s in q[1:]]
            for k in range(1, len(c) - 1): F.append((cur, (c[0], c[k], c[k + 1])))
    return np.array(V), np.array(VT), F


def pieces(V, F):
    """Label of the connected piece each triangle belongs to (vertices at the same spot are one vertex)."""
    key, idx = {}, np.zeros(len(V), int)
    for i, p in enumerate(np.round(V, 3)): idx[i] = key.setdefault(tuple(p), len(key))
    par = list(range(len(key)))

    def find(a):
        while par[a] != a: par[a] = par[par[a]]; a = par[a]
        return a
    for _, t in F:
        a, b, c = (find(idx[i]) for i, _ in t); par[b] = a; par[c] = a
    return [find(idx[t[0][0]]) for _, t in F]


class PartsRig(bh.Rig):
    def __init__(self, root, spec):
        V, VT, F = load(os.path.join(root, spec["obj"]))
        V = V[:, :3].copy(); used = sorted({i for _, t in F for i, _ in t})
        lo, hi = V[used].min(0), V[used].max(0); sc = H / (hi[1] - lo[1])
        feet = [i for i in used if V[i, 1] < lo[1] + 0.15 * (hi[1] - lo[1])]
        V = (V - [V[feet, 0].mean(), lo[1], V[feet, 2].mean()]) * sc
        self.V, self.VT = V, VT
        self.height = H * 1.75 / spec.get("m", 1.75); self.skirt = spec.get("skirt", False)
        hip, knee, shoulder, elbow = 0.53 * H, 0.29 * H, 0.80 * H, 0.63 * H
        arm_lat = spec.get("arm_lat", 0.105) * H
        lab = pieces(V, F); groups = {}
        for n, l in enumerate(lab): groups.setdefault(l, []).append(n)

        def by_place(c, lateral):
            x, y = c[0], c[1]
            if y > 0.86 * H: return "head"
            if lateral and 0.36 * H < y < 0.86 * H: return ("upper" if y > elbow else "fore") + ("_b" if x > 0 else "_a")
            if y < hip: return ("thigh" if y > knee else "shin") + ("_a" if x > 0 else "_b")
            return "torso"

        role = [None] * len(F); whole = {}
        for l, tris in groups.items():
            ii = sorted({i for n in tris for i, _ in F[n][1]}); P = V[ii]; lo, hi = P.min(0), P.max(0); c = (lo + hi) / 2
            central = lo[0] < -0.02 * H and hi[0] > 0.02 * H
            if hi[1] - lo[1] > 0.42 * H or (central and lo[1] < 0.45 * H and hi[1] - lo[1] > 0.2 * H and not self.skirt):
                for n in tris:        # a welded skin (or trousers in one piece): split by triangle
                    tv = V[[i for i, _ in F[n][1]]]; tc = tv.mean(0)
                    role[n] = by_place(tc, abs(tc[0]) > arm_lat and np.abs(tv[:, 0]).min() > arm_lat - 0.03 * H and tc[1] > 0.42 * H)
                continue
            r = ("head" if c[1] > 0.86 * H else "torso") if central else by_place(c, min(abs(lo[0]), abs(hi[0])) > 0.045 * H and lo[1] > 0.3 * H)
            whole[l] = (r, lo, hi)
            for n in tris: role[n] = r
        # joints where the rigid pieces meet, when the model has them
        def top(prefix, lo_f, hi_f, default):
            t = sorted(hi[1] for r, lo, hi in whole.values() if r.startswith(prefix) and lo_f * H < hi[1] < hi_f * H)
            return float(np.mean(t[-2:])) if t else default
        knee = top("shin", 0.2, 0.38, knee); hip = top("thigh", 0.42, 0.58, hip)
        elbow = top("fore", 0.52, 0.72, elbow); shoulder = top("upper", 0.72, 0.9, shoulder + 0.02 * H) - 0.02 * H
        self.joints = dict(hip=hip, knee=knee, shoulder=shoulder, elbow=elbow, z_hip=0.0, z_knee=0.0, z_shoulder=0.0, z_elbow=0.0)
        # Each part's texture key also says what it is for the looks mask: head, arm (forearm and hand), top, bottom, shoe.
        def region(n):
            r = role[n]; y = V[[i for i, _ in F[n][1]]][:, 1].mean()
            if r == "head": return "head"
            if r.startswith("fore"): return "arm"
            if r.startswith("shin") and y < 0.065 * H: return "shoe"
            g = "top" if spec.get("one") or r.startswith("upper") or y >= hip else "bot"
            return g + "-leg" if spec.get("bare") and r.startswith(("thigh", "shin")) else g     # bare legs
        self.parts = {}
        for n, (tx, t) in enumerate(F):
            g = region(n); self.parts.setdefault(f"{role[n]}|{g}|{tx}", dict(tex=f"{tx}#{g}", tris=[], role=role[n]))["tris"].append(t)
        self.role = {k: v["role"] for k, v in self.parts.items()}
        self.side = {}
        for k, v in self.parts.items():
            ii = sorted({i for t in v["tris"] for i, _ in t}); self.side[k] = float(V[ii][:, 0].mean())
        self.tex = {tx: np.asarray(Image.open(tx.split("#")[0]).convert("RGBA"))[::-1] for tx in {v["tex"] for v in self.parts.values()}}
        # The face gives the model's own skin colour: the front of the head below the hairline.
        hv = np.array([V[i] for v in self.parts.values() if v["role"] == "head" for t in v["tris"] for i, _ in t] or [[0, 0, 0]])
        y0, y1, zmid = hv[:, 1].min(), hv[:, 1].max(), np.median(hv[:, 2]); face = []
        for v in self.parts.values():
            if v["role"] != "head": continue
            im = self.tex[v["tex"]]; th, tw = im.shape[:2]
            for t in v["tris"]:
                c = V[[i for i, _ in t]].mean(0)
                if not (y0 + 0.12 * (y1 - y0) < c[1] < y0 + 0.62 * (y1 - y0) and c[2] > zmid): continue
                uv = VT[[j for _, j in t]]
                for w in ((.34, .33, .33), (.6, .2, .2), (.2, .6, .2), (.2, .2, .6), (.45, .45, .1), (.1, .45, .45), (.45, .1, .45)):
                    u, vv = np.array(w) @ uv; face.append(im[int(vv * th) % th, int(u * tw) % tw, :3])
        face = np.array(face or [[0, 0, 0]], float); ok = skinlike(face)
        self.skin = np.median(face[ok], axis=0) if ok.sum() >= 8 else None
        self.cls, self.mask = {}, False
        for tx, im in self.tex.items():
            g = tx.split("#")[1]; c = im[..., :3].astype(float); like = skinlike(c); m = np.zeros(c.shape[:2], bool)
            if self.skin is not None and not spec.get("no_skin"):
                n = c / (c.sum(-1, keepdims=True) + 1e-6); b = self.skin / self.skin.sum(); lum = c.sum(-1) / self.skin.sum()
                near = lambda tol, lo: like & (np.abs(n - b).max(-1) < tol) & (lum > lo) & (lum < 1.6)
                # the face and hands are skin where they look like it; on the body only what is close to the face's colour
                m = near(0.065, 0.3) if g == "head" else (like & (lum > 0.45)) if g == "arm" and not spec.get("sleeves") else (like & (lum > 0.3)) if g.endswith("-leg") else near(0.07, 0.38) if spec.get("bare") else near(0.04, 0.55)
                # skin and cloth come in patches on the texture sheet: a majority vote over each texel's neighbours removes speckle
                m = np.asarray(Image.fromarray((m * 255).astype(np.uint8)).filter(ImageFilter.MedianFilter(5))) > 127
            out = np.zeros(im.shape, np.uint8); out[..., 3] = 255
            if spec.get("fixed"): self.cls[tx] = out; continue        # this figure keeps its one look
            if g in ("top", "arm", "top-leg"): out[..., 1] = 255
            elif g in ("bot", "bot-leg"): out[..., 2] = 255
            out[m] = (255, 0, 0, 255)
            self.cls[tx] = out

    def texture(self, name): return (self.cls if self.mask else self.tex).get(name)


# Undressed bodies. The clothed models have no body under the cloth, so an undressed figure is built: the head is
# kept and the torso and limbs are replaced by plain lofted shapes sized from the model's own joints and limb lines.
# Level 1 is the top off (legs as they were; a woman keeps a chest band), 2 is underwear, 3 is bare. The body has no
# anatomy modelled or painted: it is a smooth figure in the model's skin colour.
UNDERWEAR = (196, 196, 204)


def ring(c, u, v, ru, rv, n=12, bulge=None):
    a = np.arange(n) * 2 * math.pi / n; pts = c + np.outer(np.cos(a) * ru, u) + np.outer(np.sin(a) * rv, v)
    return pts if bulge is None else pts + np.outer(bulge(a), v)


class NudeRig(PartsRig):
    def __init__(self, root, spec, level):
        super().__init__(root, spec); self.level = level; fem = bool(spec.get("band")); J = self.joints; V = self.V
        hip, knee, shoulder, elbow = J["hip"], J["knee"], J["shoulder"], J["elbow"]
        role_pts = {}
        for k, part in self.parts.items(): role_pts.setdefault(part["role"], []).extend(i for t in part["tris"] for i, _ in t)
        role_pts = {r: V[sorted(set(ii))] for r, ii in role_pts.items()}
        drop = ("torso", "upper", "fore") + (("thigh", "shin") if level >= 2 else ())
        # the trousers' own colour, for the waistband the bare torso ends in at level 1
        bot = []
        for v in self.parts.values():
            if not v["tex"].endswith("#bot"): continue
            im = self.tex[v["tex"]]; th, tw = im.shape[:2]
            bot += [im[int(vv * th) % th, int(u * tw) % tw, :3] for t in v["tris"] for u, vv in [self.VT[[j for _, j in t]].mean(0)]]
        trousers = np.median(np.array(bot, float), axis=0) if bot else np.array(UNDERWEAR, float)
        if level >= 2: self.skirt = False
        self.parts = {k: v for k, v in self.parts.items() if not v["role"].startswith(drop)}
        skin = self.skin; newV, newT, tris = [], [], {}
        base = len(V); vt_base = len(self.VT)

        def add(role, tex, rings, cap=True):
            """Loft a closed tube through the rings; each vertex's texture row is its height on the standing body."""
            n = len(rings[0]); start = base + len(newV)
            for r in rings: newV.extend(r)
            ends = []
            for r in (rings[0], rings[-1]): ends.append(base + len(newV)); newV.append(r.mean(0))
            out = tris.setdefault((role, tex), [])
            for k in range(len(rings) - 1):
                for q in range(n):
                    a, b = start + k * n + q, start + k * n + (q + 1) % n; c, d = a + n, b + n
                    out.append((a, b, c)); out.append((b, d, c))
            if cap:
                for q in range(n):
                    out.append((ends[0], start + (q + 1) % n, start + q)); m = start + (len(rings) - 1) * n
                    out.append((ends[1], m + q, m + (q + 1) % n))

        def limb(role, tex, p0, p1, radii, flat=1.0, n=10):
            d = p1 - p0; L = np.linalg.norm(d); d = d / L
            u = np.cross(d, [0, 0, 1.0]); u = u / np.linalg.norm(u); v = np.cross(u, d)
            add(role, tex, [ring(p0 + d * L * t, u, v, r * H, r * H * flat, n) for t, r in radii])

        def ends(role):
            P = role_pts.get(role)
            if P is None or len(P) < 3: return None
            lo, hi = P[:, 1].min(), P[:, 1].max(); band = 0.18 * (hi - lo)
            return P[P[:, 1] > hi - band].mean(0), P[P[:, 1] < lo + band].mean(0)

        k = 0.88 if fem else 1.0; sw = (0.092 if fem else 0.108) * H          # half width of the shoulders
        for sd in ("_a", "_b"):
            up, fo = ends("upper" + sd), ends("fore" + sd)
            if up is None or fo is None: continue
            sh = np.array([up[0][0], shoulder, up[0][2]]); el = np.array([(up[1][0] + fo[0][0]) / 2, elbow, (up[1][2] + fo[0][2]) / 2])
            wr = fo[0] + (fo[1] - fo[0]) * 0.72; tip = fo[1] + (fo[1] - fo[0]) * 0.04
            dx = np.array([math.copysign(sw + 0.016 * k * H, sh[0]) - sh[0], 0, 0])     # the arm hangs from the body's own shoulder
            sh, el, wr, tip = sh + dx, el + dx, wr + dx, tip + dx
            limb("upper" + sd, "skin", sh + [0, 0.006 * H, 0], el, [(-0.07, 0.018 * k), (0.0, 0.031 * k), (0.12, 0.035 * k), (0.45, 0.031 * k), (0.9, 0.026 * k), (1.06, 0.024 * k)])
            limb("fore" + sd, "skin", el, wr, [(-0.1, 0.022 * k), (0.0, 0.025 * k), (0.25, 0.026 * k), (0.7, 0.020 * k), (1.0, 0.017 * k)])
            limb("fore" + sd, "skin", wr, tip, [(-0.1, 0.015 * k), (0.2, 0.022 * k), (0.65, 0.022 * k), (1.0, 0.010 * k)], flat=0.5, n=8)
        tor = role_pts.get("torso"); zc = float(np.median(tor[:, 2])) if tor is not None else 0.0
        head = role_pts.get("head"); neck_top = (head[:, 1].min() if head is not None else 0.86 * H) + 0.025 * H
        X, Y, Z = np.array([1.0, 0, 0]), np.array([0, 1.0, 0]), np.array([0, 0, 1.0])
        w = (lambda m, f: (f if fem else m) * H)
        prof = [(hip - 0.055 * H, w(.040, .040), w(.040, .040)), (hip - 0.02 * H, w(.086, .094), w(.060, .062)), (hip + 0.03 * H, w(.090, .100), w(.062, .064)),
                (hip + 0.09 * H, w(.084, .078), w(.058, .050)), (hip + 0.13 * H, w(.086, .070), w(.058, .047)), (0.70 * H, w(.098, .080), w(.062, .052)),
                (0.745 * H, w(.104, .086), w(.066, .056)), (shoulder - 0.02 * H, sw, w(.060, .050)), (shoulder + 0.018 * H, sw * 0.86, w(.050, .042)), (shoulder + 0.034 * H, sw * 0.5, w(.040, .033)),
                (shoulder + 0.045 * H, w(.034, .028), w(.034, .028)), (neck_top, w(.030, .025), w(.031, .026))]
        if level == 1: prof = [q for q in prof if q[0] > hip + 0.02 * H]; prof.insert(0, (hip - 0.01 * H, prof[0][1] * 1.04, prof[0][2] * 1.06))
        def bust(y):
            if not fem: return None
            g = math.exp(-((y - 0.735 * H) / (0.03 * H)) ** 2) * 0.03 * H
            return lambda a: g * np.clip(np.sin(a), 0, 1) ** 1.5 * (0.55 + 0.45 * np.abs(np.cos(a)) ** 0.7)
        ys = []
        for (y0, a0, b0), (y1, a1, b1) in zip(prof, prof[1:]):      # finer rings between the profile's stations
            m = max(1, int(round((y1 - y0) / (0.014 * H))))
            ys += [(y0 + (y1 - y0) * t / m, a0 + (a1 - a0) * t / m, b0 + (b1 - b0) * t / m) for t in range(m)]
        ys.append(prof[-1])
        add("torso", "torso", [ring(np.array([0.0, y, zc]), X, Z, a, b, 16, bust(y)) for y, a, b in ys])
        if level >= 2:
            for sd in ("_a", "_b"):
                th, sh = ends("thigh" + sd), ends("shin" + sd)
                if th is None or sh is None: continue
                x = float(np.clip((th[0][0] + sh[1][0]) / 2, -0.062 * H, 0.062 * H)); x = math.copysign(max(abs(x), 0.05 * H), x)
                hp = np.array([x, hip + 0.01 * H, zc]); kn = np.array([x, knee, zc]); an = np.array([x, 0.045 * H, zc - 0.005 * H])
                t0 = 0.055 if fem else 0.053
                limb("thigh" + sd, "torso", hp, kn, [(-0.06, 0.03), (0.05, t0), (0.3, t0 * 0.96), (0.75, 0.04), (1.0, 0.036), (1.06, 0.033)], n=12)
                limb("shin" + sd, "skin", kn, an, [(-0.1, 0.03), (0.0, 0.035), (0.28, 0.038 * (0.94 if fem else 1)), (0.7, 0.027), (1.0, 0.021), (1.12, 0.014)])
                f0 = np.array([x, 0.02 * H, zc - 0.03 * H]); f1 = np.array([x, 0.014 * H, zc + 0.095 * H])
                d = f1 - f0; L = np.linalg.norm(d); d /= L; vv = np.cross(X, d)
                add("shin" + sd, "skin", [ring(f0 + d * L * t, X, vv, r * H, h * H, 8) for t, r, h in ((0, .012, .012), (.15, .022, .02), (.5, .024, .017), (.85, .026, .012), (1, .014, .007))])
        V2 = np.array(newV); self.V = np.vstack([V, V2])
        ang = np.arange(len(V2)) % 7 / 7.0
        self.VT = np.vstack([self.VT, np.c_[ang * 0 + 0.5, np.clip(V2[:, 1] / H, 0, 0.999)]])
        # textures: a column per height. Skin all the way on the limbs; the torso sheet carries what is still worn.
        def sheet(zones):
            im = np.zeros((256, 4, 4), np.uint8); im[..., :3] = skin; im[..., 3] = 255; cl = np.zeros_like(im); cl[...] = (255, 0, 0, 255)
            for y0, y1, col, c in zones:
                a, b = max(int(y0 / H * 256), 0), int(y1 / H * 256); im[a:b, :, :3] = col; cl[a:b] = c
            return im, cl
        zones = []
        if level == 1: zones.append((0, hip + 0.045 * H, trousers, (0, 0, 255, 255)))
        if level == 2: zones.append((hip - 0.075 * H, hip + 0.045 * H, UNDERWEAR, (0, 0, 255, 255)))
        if fem and level < 3: zones.append((0.70 * H, 0.772 * H, UNDERWEAR if level == 2 else (60, 60, 70), (0, 255, 0, 255)))
        self.tex["nude#torso"], self.cls["nude#torso"] = sheet(zones)
        self.tex["nude#skin"], self.cls["nude#skin"] = sheet([])
        off = vt_base - base
        for (role, tex), tt in tris.items():
            self.parts[f"{role}|nude|{tex}"] = dict(tex="nude#" + tex, role=role, tris=[tuple((i, i + off) for i in t) for t in tt])
        self.role = {k: v["role"] for k, v in self.parts.items()}
        self.side = {}
        for k, v in self.parts.items():
            ii = sorted({i for t in v["tris"] for i, _ in t}); self.side[k] = float(self.V[ii][:, 0].mean())


POSE = lambda m: bh.POSE_SPECS[m].get("stand")


def skinlike(c):
    """Broad test for skin colours (rows of RGB)."""
    r, g, b = c[..., 0], c[..., 1], c[..., 2]
    return (r > g) & (g >= b) & (r > 45) & (r - b > 12) & (r - b < 150) & (g > 0.5 * r)



def classes(a):
    """Mask classes of a rendered mask frame: 0 the rest, 1 skin, 2 top, 3 bottom."""
    k = np.argmax(a[..., :3], axis=-1) + 1
    return np.where((a[..., 3] == 0) | (a[..., :3].max(-1) < 40), 0, k).astype(np.uint8)


def frames(rig, pitch, cols, mask=False):
    a = np.zeros((8 * bz.FH, len(cols) * bz.FW, 4), np.uint8); rig.mask = mask
    for h in range(8):
        for c, (ph, walking, mode) in enumerate(cols): a[h * bz.FH:(h + 1) * bz.FH, c * bz.FW:(c + 1) * bz.FW] = bh.frame(rig, ph, walking, h, pitch, mode)
    rig.mask = False
    return a


PALETTE = [0, 0, 0, 255, 0, 0, 0, 255, 0, 0, 0, 255]     # mask classes 0..3


def atlas(rig, pitch, cols, mask=False):
    """Colour atlas, or with [mask] the matching map of what each pixel is: red skin, green top, blue bottom."""
    if not mask: return Image.fromarray(frames(rig, pitch, cols)).quantize(colors=128, method=Image.Quantize.FASTOCTREE, dither=Image.Dither.NONE)
    im = Image.fromarray(classes(frames(rig, pitch, cols, True)), "P")
    im.putpalette(PALETTE + [0] * (768 - len(PALETTE))); return im


# Looks. A skin tone or a garment colour replaces the baked colour of its pixels and keeps their shading: each pixel
# becomes the new colour times its own brightness over the average brightness of that part of the figure.
SKINS = dict(white=(232, 192, 164), brown=(170, 114, 78), black=(92, 60, 46))
TOPS = dict(white=(222, 220, 212), black=(44, 44, 48), grey=(124, 126, 130), navy=(46, 60, 100), denim=(78, 108, 156),
            burgundy=(126, 42, 50), olive=(96, 104, 62), forest=(44, 92, 72), tan=(172, 144, 104), mustard=(188, 150, 58), rose=(196, 132, 150))
BOTTOMS = dict(black=(40, 40, 44), charcoal=(78, 80, 86), navy=(44, 54, 88), denim=(88, 116, 160), khaki=(170, 152, 112),
               brown=(96, 68, 48), olive=(84, 90, 58))
LUMA = np.array([0.299, 0.587, 0.114])


def baked(rgb): return np.clip(np.array(rgb, float) * bz.DUSK * 1.08 + 6, 0, 255)     # a colour as the bake tints it


def part_luma(rgba, mask):
    """Average brightness of the skin, top and bottom pixels (0 where a figure has none)."""
    l = rgba[..., :3].astype(float) @ LUMA
    return [round(float(l[mask == c].mean()), 1) if (mask == c).any() else 0.0 for c in (1, 2, 3)]


def recolor(rgba, mask, luma, skin=None, top=None, bottom=None):
    """What ZombieSprites.recolor does in the app; [skin], [top], [bottom] name entries of the tables above, None = as baked."""
    out = rgba.astype(float); l = out[..., :3] @ LUMA
    for c, (table, name) in enumerate(((SKINS, skin), (TOPS, top), (BOTTOMS, bottom)), 1):
        if name is None or luma[c - 1] <= 0: continue
        m = mask == c; out[m, :3] = np.array(baked(table[name]), float)[None, :] * np.clip(l[m] / luma[c - 1], 0.2, 1.9)[:, None]
    return np.clip(out, 0, 255).astype(np.uint8)


def rig_for(root, spec, level=0): return NudeRig(root, spec, level) if level else PartsRig(root, spec)


def looks_row(job):
    kind, root, mid = job; spec = SETS[kind]["models"][mid]; cells = []
    looks = [dict(), dict(skin="white", top="navy", bottom="khaki"), dict(skin="brown", top="burgundy", bottom="black"), dict(skin="black", top="white", bottom="denim")]
    plan = [(0, lk, 1 + 4 * (i % 2)) for i, lk in enumerate(looks)]
    if spec.get("undress"): plan += [(1, {}, 1), (1, dict(skin="brown", bottom="denim"), 5), (2, {}, 1), (2, dict(skin="black", top="navy", bottom="navy"), 3), (3, {}, 1), (3, dict(skin="brown"), 5), (3, {}, 0)]
    rigs = {}
    for level, lk, h in plan:
        rig = rigs.setdefault(level, rig_for(root, spec, level))
        f = bh.frame(rig, 0.25, True, h, 17.0); rig.mask = True; k = classes(bh.frame(rig, 0.25, True, h, 17.0)); rig.mask = False
        cells.append(recolor(f, k, part_luma(f, k), **lk)[30:180, 26:126])
    return np.hstack(cells + [np.zeros_like(cells[0])] * (11 - len(cells)))


def bake(job):
    kind, root, mid = job; S = SETS[kind]; spec = S["models"][mid]; out = os.path.join(ASSETS, S["out"]); lumas = []
    walk = [(f / 8, True, "walk") for f in range(8)] + [(0.0, False, "walk")]
    poses = [(0.0, False, m) for m in S["poses"]]
    for level in range(4 if spec.get("undress") else 1):
        rig = rig_for(root, spec, level); name = mid + (f"_u{level}" if level else "")
        for key, pitch in S["pitch"].items():
            atlas(rig, pitch, walk).save(os.path.join(out, f"{name}_{key}.png"), optimize=True)
            if S["poses"]: atlas(rig, pitch, poses).save(os.path.join(out, f"{name}_pose_{key}.png"), optimize=True)
            if S.get("looks"):
                atlas(rig, pitch, walk, True).save(os.path.join(out, f"{name}_mask_{key}.png"), optimize=True)
                atlas(rig, pitch, poses, True).save(os.path.join(out, f"{name}_pose_mask_{key}.png"), optimize=True)
        if not S.get("looks"): return mid, None
        a = np.array(Image.open(os.path.join(out, f"{name}_lowmid.png")).convert("RGBA")); k = np.array(Image.open(os.path.join(out, f"{name}_mask_lowmid.png")))
        lumas.append(part_luma(a, k))
    return mid, dict(luma=lumas[0], **(dict(undress=lumas[1:]) if len(lumas) > 1 else {}))


def preview(job):
    kind, root, mid = job; rig = PartsRig(root, SETS[kind]["models"][mid])
    cells = [bh.frame(rig, 0, False, 0, 17.0), bh.frame(rig, 0.25, True, 1, 17.0), bh.frame(rig, 0.25, True, 2, 17.0), bh.frame(rig, 0.75, True, 2, 17.0), bh.frame(rig, 0.5, True, 5, 17.0)]
    cells = cells[:3] + [bh.frame(rig, 0, False, h, 17.0, m) for m in SETS[kind]["poses"] if POSE(m) for h in (1, 2, 6)]
    return np.hstack(cells)[30:180, :, :]


if __name__ == "__main__":
    args = sys.argv[1:]; prev = None
    if "--preview" in args: i = args.index("--preview"); prev = args[i + 1]; del args[i:i + 2]
    kind, root, ids = args[0], args[1], args[2:]; S = SETS[kind]; ids = ids or list(S["models"])
    jobs = [(kind, root, m) for m in ids]
    if prev:
        with Pool(4) as pool: rows = pool.map(preview, jobs, chunksize=1)
        half = (len(rows) + 1) // 2 if len(rows) > 8 else len(rows)
        rows += [np.zeros_like(rows[0])] * (2 * half - len(rows) if len(rows) > 8 else 0)
        sheet = np.hstack([np.vstack(rows[:half]), np.vstack(rows[half:])]) if len(rows) > 8 else np.vstack(rows)
        bg = Image.new("RGBA", (sheet.shape[1], sheet.shape[0]), (110, 110, 120, 255)); bg.alpha_composite(Image.fromarray(sheet)); bg.convert("RGB").save(prev)
        sys.exit()
    out = os.path.join(ASSETS, S["out"]); os.makedirs(out, exist_ok=True)
    if "--looks" in sys.argv:       # sheet of looks: a row per model, as baked first
        sheet_path = sys.argv[sys.argv.index("--looks") + 1]; ids = [a for a in ids if a not in ("--looks", sheet_path)] or list(S["models"])
        with Pool(4) as pool: rows = pool.map(looks_row, [(kind, root, m) for m in ids], chunksize=1)
        sheet = np.vstack(rows) if len(rows) <= 12 else np.hstack([np.vstack(rows[:12]), np.vstack(rows[12:] + [np.zeros_like(rows[0])] * (24 - len(rows)))])
        bg = Image.new("RGBA", (sheet.shape[1], sheet.shape[0]), (110, 110, 120, 255)); bg.alpha_composite(Image.fromarray(sheet)); bg.convert("RGB").save(sheet_path); sys.exit()
    with Pool(4) as pool: skin = dict(pool.map(bake, jobs, chunksize=1))
    path = os.path.join(out, S["index"]); meta = json.load(open(path)) if os.path.exists(path) else None
    if meta is None:
        meta = dict(frame=[bz.FW, bz.FH], anchor=[bz.AX, bz.AY], cols=9, rows=8,
                    bodyPx={k: round(bz.BODY_M * bz.PX_PER_M * math.cos(math.radians(p)), 2) for k, p in S["pitch"].items()}, models=[])
    meta["poses"] = S["names"]
    meta["models"] = [m for m in meta["models"] if m["id"] not in ids] + [dict(id=m, walkSeconds=S["models"][m].get("walk", bh.WALK_SECONDS), **(skin[m] if S.get("looks") else {})) for m in ids]
    if S.get("looks"):
        meta.pop("outfits", None)
        for key, table in (("skins", SKINS), ("tops", TOPS), ("bottoms", BOTTOMS)): meta[key] = {n: [int(round(x)) for x in baked(c)] for n, c in table.items()}
    json.dump(meta, open(path, "w"), separators=(",", ":"))
    print("baked", len(ids), "into", S["out"])
