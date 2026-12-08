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
from PIL import Image
import bake_zombies as bz
import bake_humans as bh

H = bh.HEIGHT
ASSETS = os.path.join(bh.ROOT, "app", "src", "main", "assets")
Z = lambda i: (f"zombie_{i:02d}", dict(obj=f"Zombie{i}.obj", walk=1.667))
G = "npc/"; P = "npc2/"
SETS = {
    "zombies": dict(out="zombies", index="zombies.json", pitch=bz.PITCH, poses=["lunge"], names=["attack"], models=dict(Z(i) for i in range(1, 7))),
    "npcs": dict(out="npcs", index="npcs.json", pitch=bh.PITCH, poses=bh.POSES, names=bh.POSES, models={
        "birdman": dict(obj=G + "Birdman/Birdman.obj"), "cain": dict(obj=G + "Cain/Cain.obj"),
        "crovic": dict(obj=G + "Crovic/Crovic.obj"), "drunk_man": dict(obj=G + "Drunk_Man/Drunk Man.obj"),
        "joule": dict(obj=G + "Joule/Joule.obj"), "lilia": dict(obj=G + "Lilia/Lilia.obj", m=1.66, skirt=True),
        "priest": dict(obj=G + "Priest/Priest.obj", skirt=True), "receptionist": dict(obj=G + "Receptionist/Receptionist.obj", m=1.68),
        "rion": dict(obj=G + "Rion_Early/Rion Unused.obj", m=1.68), "suit_man": dict(obj=G + "Suit_Man/Suit Man.obj"),
        "suzan": dict(obj=G + "Suzan/Suzan.obj", m=1.68, skirt=True), "terrorist": dict(obj=G + "Terrorist/Terrorist.obj"),
        "andy": dict(obj=P + "Andy_Holland/AndyHolland.obj", m=1.62), "ark": dict(obj=P + "Ark_Thompson/ArkThompson.obj"),
        "aya": dict(obj=P + "Aya_Brea_Jacket/aya_jacket.obj", m=1.68), "cheryl": dict(obj=P + "Cheryl_Mason/Cheryl.obj", m=1.2, skirt=True),
        "cop": dict(obj=P + "Cop/cop.obj"), "eve": dict(obj=P + "Eve/eve.obj", m=1.4, skirt=True),
        "harry": dict(obj=P + "Harry_Mason/Harry Mason/Harry.obj"), "jodie": dict(obj=P + "Jodie_Bouquet/Jodie.obj", m=1.68, skirt=True),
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
        self.parts = {}
        for n, (tx, t) in enumerate(F):
            self.parts.setdefault(f"{role[n]}|{tx}", dict(tex=tx, tris=[], role=role[n]))["tris"].append(t)
        self.role = {k: v["role"] for k, v in self.parts.items()}
        self.side = {}
        for k, v in self.parts.items():
            ii = sorted({i for t in v["tris"] for i, _ in t}); self.side[k] = float(V[ii][:, 0].mean())
        self.tex = {tx: np.asarray(Image.open(tx).convert("RGBA"))[::-1] for tx in {v["tex"] for v in self.parts.values()}}


POSE = lambda m: bh.POSE_SPECS[m].get("stand")


def atlas(rig, pitch, cols):
    a = np.zeros((8 * bz.FH, len(cols) * bz.FW, 4), np.uint8)
    for h in range(8):
        for c, (ph, walking, mode) in enumerate(cols): a[h * bz.FH:(h + 1) * bz.FH, c * bz.FW:(c + 1) * bz.FW] = bh.frame(rig, ph, walking, h, pitch, mode)
    return Image.fromarray(a).quantize(colors=128, method=Image.Quantize.FASTOCTREE, dither=Image.Dither.NONE)


def bake(job):
    kind, root, mid = job; S = SETS[kind]; rig = PartsRig(root, S["models"][mid]); out = os.path.join(ASSETS, S["out"])
    walk = [(f / 8, True, "walk") for f in range(8)] + [(0.0, False, "walk")]
    for key, pitch in S["pitch"].items():
        atlas(rig, pitch, walk).save(os.path.join(out, f"{mid}_{key}.png"), optimize=True)
        if S["poses"]: atlas(rig, pitch, [(0.0, False, m) for m in S["poses"]]).save(os.path.join(out, f"{mid}_pose_{key}.png"), optimize=True)
    return mid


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
    with Pool(4) as pool: pool.map(bake, jobs, chunksize=1)
    path = os.path.join(out, S["index"]); meta = json.load(open(path)) if os.path.exists(path) else None
    if meta is None:
        meta = dict(frame=[bz.FW, bz.FH], anchor=[bz.AX, bz.AY], cols=9, rows=8,
                    bodyPx={k: round(bz.BODY_M * bz.PX_PER_M * math.cos(math.radians(p)), 2) for k, p in S["pitch"].items()}, models=[])
    meta["poses"] = S["names"]
    meta["models"] = [m for m in meta["models"] if m["id"] not in ids] + [dict(id=m, walkSeconds=S["models"][m].get("walk", bh.WALK_SECONDS)) for m in ids]
    json.dump(meta, open(path, "w"), separators=(",", ":"))
    print("baked", len(ids), "into", S["out"])
