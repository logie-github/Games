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

        # A second mask pass tells where on the standing body each pixel is: every vertex carries its bind-pose
        # height as a texture coordinate into a strip that marks the chest band and the hips, which stay covered
        # as underwear in the undressed looks.
        hf = hip / H; strip = np.zeros((256, 4, 4), np.uint8); strip[..., 3] = 255
        strip[int((hf - 0.075) * 256):int((hf + 0.035) * 256)] = (0, 0, 255, 255)
        strip[int(0.70 * 256):int(0.79 * 256)] = (255, 0, 0, 255)
        self.strip = strip
        self.VT_h = np.c_[np.full(len(V), 0.5), np.clip(V[:, 1] / H, 0, 0.999)]
        self.parts_h = {k: dict(v, tris=[tuple((i, i) for i, _ in t) for t in v["tris"]]) for k, v in self.parts.items()}

    def texture(self, name): return self.strip if self.mask == "bands" else (self.cls if self.mask else self.tex).get(name)

    def pose(self, ph, walking):
        if self.mask != "bands": return super().pose(ph, walking)
        keep = self.VT, self.parts; self.VT, self.parts = self.VT_h, self.parts_h
        try: return super().pose(ph, walking)
        finally: self.VT, self.parts = keep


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


def mask_of(part, band):
    """Final mask from the part classes and the band pass: 4 top on the chest band, 5 top over the hips, 6 bottom over the hips."""
    b = classes(band); m = classes(part)
    m[(m == 2) & (b == 1)] = 4; m[(m == 2) & (b == 3)] = 5; m[(m == 3) & (b == 3)] = 6
    return m


PALETTE = [0, 0, 0, 255, 0, 0, 0, 255, 0, 0, 0, 255, 255, 255, 0, 0, 255, 255, 255, 0, 255]     # mask classes 0..6


def atlas(rig, pitch, cols, mask=False):
    """Colour atlas, or with [mask] the matching map of what each pixel is (see PALETTE and mask_of)."""
    if not mask: return Image.fromarray(frames(rig, pitch, cols)).quantize(colors=128, method=Image.Quantize.FASTOCTREE, dither=Image.Dither.NONE)
    im = Image.fromarray(mask_of(frames(rig, pitch, cols, True), frames(rig, pitch, cols, "bands")), "P")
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


GROUPS = ((1,), (2, 4, 5), (3, 6))       # mask classes of skin, top, bottom


def part_luma(rgba, mask):
    """Average brightness of the skin, top and bottom pixels (0 where a figure has none)."""
    l = rgba[..., :3].astype(float) @ LUMA
    return [round(float(l[np.isin(mask, g)].mean()), 1) if np.isin(mask, g).any() else 0.0 for g in GROUPS]


# Undressed looks: 1 top off (a woman keeps the chest band), 2 down to underwear, 3 bare. The bared pixels take the
# skin colour and keep the garment's shading; the models have no anatomy, so a bare figure is a plain one.
BARE_SHADE = 0.4


def bare_classes(undress, band):
    out = set()
    if undress >= 1: out |= {2} | (set() if band and undress < 3 else {4}) | ({5} if undress == 3 else set())
    if undress >= 2: out |= {3} | ({6} if undress == 3 else set())
    return out


def recolor(rgba, mask, luma, skin=None, top=None, bottom=None, undress=0, band=False, own=None):
    """What ZombieSprites.recolor does in the app; [skin], [top], [bottom] name entries of the tables above, None = as
    baked; [own] is the figure's own skin colour as baked, used for bared pixels when no tone is chosen."""
    out = rgba.astype(float); l = out[..., :3] @ LUMA; bare = bare_classes(undress, band)
    tone = baked(SKINS[skin]) if skin else None
    for k, (table, name) in enumerate(((SKINS, skin), (TOPS, top), (BOTTOMS, bottom))):
        if luma[k] <= 0: continue
        for c in GROUPS[k]:
            to = (tone if tone is not None else own) if c in bare else baked(table[name]) if name else None
            if to is None: continue
            m = mask == c; r = l[m] / luma[k]
            if c in bare: r = 1 + (r - 1) * BARE_SHADE          # skin shows less of the cloth's folds
            out[m, :3] = np.array(to, float)[None, :] * np.clip(r, 0.2, 1.9)[:, None]
    return np.clip(out, 0, 255).astype(np.uint8)


def looks_row(job):
    kind, root, mid = job; spec = SETS[kind]["models"][mid]; rig = PartsRig(root, spec)
    full = [bh.frame(rig, 0.25, True, h, 17.0) for h in (1, 5)]; mk = []
    for h in (1, 5):
        rig.mask = True; a = bh.frame(rig, 0.25, True, h, 17.0); rig.mask = "bands"; b = bh.frame(rig, 0.25, True, h, 17.0); rig.mask = False
        mk.append(mask_of(a, b))
    luma = part_luma(np.hstack(full), np.hstack(mk)); own = None if rig.skin is None else baked(rig.skin)
    looks = [dict(), dict(skin="white", top="navy", bottom="khaki"), dict(skin="brown", top="burgundy", bottom="black"), dict(skin="black", top="white", bottom="denim")]
    if spec.get("undress"): looks += [dict(undress=1), dict(undress=1, skin="brown", bottom="denim"), dict(undress=2), dict(undress=2, skin="black"), dict(undress=3)]
    row = [recolor(full[i % 2], mk[i % 2], luma, band=spec.get("band", False), own=own, **lk)[30:180, 26:126] for i, lk in enumerate(looks)]
    return np.hstack(row + [np.zeros_like(row[0])] * (9 - len(row)))


def bake(job):
    kind, root, mid = job; S = SETS[kind]; rig = PartsRig(root, S["models"][mid]); out = os.path.join(ASSETS, S["out"])
    walk = [(f / 8, True, "walk") for f in range(8)] + [(0.0, False, "walk")]
    for key, pitch in S["pitch"].items():
        atlas(rig, pitch, walk).save(os.path.join(out, f"{mid}_{key}.png"), optimize=True)
        poses = [(0.0, False, m) for m in S["poses"]]
        if S["poses"]: atlas(rig, pitch, poses).save(os.path.join(out, f"{mid}_pose_{key}.png"), optimize=True)
        if S.get("looks"):
            atlas(rig, pitch, walk, True).save(os.path.join(out, f"{mid}_mask_{key}.png"), optimize=True)
            atlas(rig, pitch, poses, True).save(os.path.join(out, f"{mid}_pose_mask_{key}.png"), optimize=True)
    if not S.get("looks"): return mid, None
    a = np.array(Image.open(os.path.join(out, f"{mid}_lowmid.png")).convert("RGBA")); k = np.array(Image.open(os.path.join(out, f"{mid}_mask_lowmid.png")))
    spec = S["models"][mid]
    return mid, dict(luma=part_luma(a, k), **(dict(undress=True, band=bool(spec.get("band")), skinRgb=[int(round(x)) for x in baked(rig.skin)]) if spec.get("undress") and rig.skin is not None else {}))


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
