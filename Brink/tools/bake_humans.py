#!/usr/bin/env python3
"""Bakes a static OBJ human into walking sprite atlases, in the same format as the zombies.

  python3 tools/bake_humans.py MODEL_DIR [--preview OUT.png]

MODEL_DIR holds leon.obj, leon.mtl and its textures (one low-poly mesh split into rigid body
parts, one OBJ group per part, in an A-pose, Y up, facing +Z). There is no skeleton, so the
walk is built by hand: each limb part swings about a joint (hip, knee, shoulder, elbow), the
body bobs, and the standing frame is the bind pose. Output: assets/humans/<name>_<pitch>.png
(8 heading rows x 8 walk frames + 1 standing frame) and humans.json.
"""
import sys, os, json, math
import numpy as np
from PIL import Image
from mdl import render
import bake_zombies as bz

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "app", "src", "main", "assets", "humans")
HEIGHT = 60.3        # model units, soles to crown
WALK_SECONDS = 1.1

# Part of each OBJ group: (group name suffix) -> role. Groups are named Nemu_<texture>_0_<n>.
ROLES = {
    "441E1E11_0_008": "thigh_a", "13756AC7_0_013": "shin_a", "7910EED8_0_014": "foot_a",
    "13756AC7_0_012": "thigh_b", "13756AC7_0_011": "shin_b", "7910EED8_0_013": "foot_b",
    "4A0B94DF_0_007": "torso", "33951769_0_004": "torso", "33951769_0_005": "torso",
    "8CDD04F_0_006": "torso", "5D8DB8EB_0_005": "torso",
    "39249838_0_015": "head", "2D2732BE_0_014": "head",
    "7ED96440_0_018": "upper_a", "2ED0C748_0_022": "fore_a", "2ED14F50_0_022": "fore_a", "64E0A651_0_021": "fore_a",
    "7ED96440_0_017": "upper_b", "2ED0C748_0_021": "fore_b", "2ED0C748_0_020": "fore_b",
}
# Joints (model units): hip y, knee y, shoulder y, elbow y; limb x offsets are read from the part bounds.
HIP_Y, KNEE_Y, SHOULDER_Y, ELBOW_Y = 33.0, 19.8, 49.0, 39.8
JOINT_Z = {"hip": 0.0, "knee": 0.4, "shoulder": -1.6, "elbow": -1.4}


def load_obj(folder):
    V, VT, parts = [], [], {}
    mtl_tex, mtl, cur = {}, None, None
    for line in open(os.path.join(folder, "leon.mtl")):
        p = line.split()
        if p[:1] == ["newmtl"]: mtl = p[1]
        elif p[:1] == ["map_Kd"]: mtl_tex[mtl] = os.path.splitext(p[1])[0]
    for line in open(os.path.join(folder, "leon.obj")):
        p = line.split()
        if not p: continue
        if p[0] == "v": V.append([float(x) for x in p[1:4]])
        elif p[0] == "vt": VT.append([float(x) for x in p[1:3]])
        elif p[0] == "g": cur = p[1].replace("Nemu_", ""); parts[cur] = dict(tex=None, tris=[])
        elif p[0] == "usemtl": parts[cur]["tex"] = mtl_tex[p[1]]
        elif p[0] == "f":
            idx = [tuple(int(i) - 1 if i else 0 for i in t.split("/")[:2]) for t in p[1:]]
            for k in range(1, len(idx) - 1): parts[cur]["tris"].append((idx[0], idx[k], idx[k + 1]))
    return np.array(V), np.array(VT), parts


def rot_x(a):
    c, s = math.cos(a), math.sin(a)
    return np.array([[1, 0, 0], [0, c, -s], [0, s, c]])


def rot_y(a):
    c, s = math.cos(a), math.sin(a)
    return np.array([[c, 0, s], [0, 1, 0], [-s, 0, c]])


class Rig:
    def __init__(self, folder):
        self.V, self.VT, parts = load_obj(folder)
        self.parts = {k: v for k, v in parts.items() if k in ROLES}
        missing = set(parts) - set(ROLES)
        if missing: raise SystemExit(f"unmapped groups: {missing}")
        self.role = {k: ROLES[k] for k in self.parts}
        # each limb hangs from a side x taken from the part's own vertices
        self.side = {}
        for k, v in self.parts.items():
            idx = sorted({i for t in v["tris"] for (i, _) in t}); self.side[k] = float(self.V[idx][:, 0].mean())
        self.tex = {}
        for k, v in self.parts.items():
            if v["tex"] not in self.tex:
                self.tex[v["tex"]] = np.asarray(Image.open(os.path.join(folder, v["tex"] + ".png")).convert("RGBA"))[::-1]

    def texture(self, name): return self.tex.get(name)

    def transform(self, role, side_x, ph, walking):
        """Rotation (3x3) and pivot for a part at walk phase ph (0..1)."""
        a = 2 * math.pi * ph; amp = 0.36 if walking else 0.0
        sgn = 1.0 if role.endswith("_a") else -1.0
        swing = amp * math.sin(a) * sgn                       # + = forward (toward +Z) for this side
        knee = max(0.0, math.sin(a * sgn + (math.pi * 0.35 if sgn > 0 else math.pi * 0.35 + math.pi))) * (0.6 if walking else 0.0)
        # a leg lifts its heel behind as it swings forward past the support leg
        if role.startswith("thigh"): return [(rot_x(-swing), (side_x, HIP_Y, JOINT_Z["hip"]))]
        if role.startswith("shin") or role.startswith("foot"):
            return [(rot_x(knee), (side_x, KNEE_Y, JOINT_Z["knee"])), (rot_x(-swing), (side_x, HIP_Y, JOINT_Z["hip"]))]
        if role.startswith("upper"): return [(rot_x(swing * 0.75), (side_x, SHOULDER_Y, JOINT_Z["shoulder"]))]
        if role.startswith("fore"):
            bend = (0.30 + 0.15 * max(0.0, math.sin(a * -sgn))) if walking else 0.12
            return [(rot_x(-bend), (side_x, ELBOW_Y, JOINT_Z["elbow"])), (rot_x(swing * 0.75), (side_x, SHOULDER_Y, JOINT_Z["shoulder"]))]
        return []

    def pose(self, ph, walking):
        tris, uvs, texs = [], [], []
        bob = (0.55 * math.cos(4 * math.pi * ph)) if walking else 0.0
        twist = (0.07 * math.sin(2 * math.pi * ph)) if walking else 0.0
        for k, part in self.parts.items():
            role = self.role[k]; chain = self.transform(role, self.side[k], ph, walking)
            for tri in part["tris"]:
                P = np.array([self.V[i] for i, _ in tri])
                for R, c in chain:
                    c = np.array(c); P = (P - c) @ R.T + c
                if role in ("torso", "head") or role.startswith(("upper", "fore")):
                    P = (P - [0, HIP_Y, 0]) @ rot_y(twist).T + [0, HIP_Y, 0]
                P = P + [0, bob, 0]
                tris.append(P); uvs.append(np.array([self.VT[j] for _, j in tri])); texs.append(part["tex"])
        T = np.array(tris) * (1.75 / HEIGHT)
        # Y-up facing +Z  ->  Z-up facing +Y, the way the zombie models face (heading 0 shows the front)
        T = np.stack([-T[..., 0], T[..., 2], T[..., 1]], axis=-1)
        return T, np.array(uvs), texs


def frame(rig, ph, walking, heading, pitch):
    tris, uvs, texs = rig.pose(ph, walking)
    img, _, _ = render(rig, tris, uvs, texs, (bz.FW, bz.FH), yaw=180 + heading * 45, pitch=pitch, scale=bz.PX_PER_M,
                       center=(0.0, (bz.AY - bz.FH / 2) / bz.PX_PER_M))
    img = img.astype(float); img[..., :3] = np.clip(img[..., :3] * bz.DUSK * 1.08 + 6, 0, 255)
    return img.astype(np.uint8)


def main(folder, preview=None):
    rig = Rig(folder); os.makedirs(OUT, exist_ok=True)
    if preview:
        sheet = np.zeros((2 * bz.FH, 9 * bz.FW, 4), np.uint8)
        for f in range(8): sheet[:bz.FH, f * bz.FW:(f + 1) * bz.FW] = frame(rig, f / 8, True, 2, 28.0)
        sheet[:bz.FH, 8 * bz.FW:] = frame(rig, 0, False, 2, 28.0)
        for h in range(8): sheet[bz.FH:, h * bz.FW:(h + 1) * bz.FW] = frame(rig, 0.25, True, h, 28.0)
        bg = Image.new("RGBA", (sheet.shape[1], sheet.shape[0]), (110, 110, 120, 255)); bg.alpha_composite(Image.fromarray(sheet)); bg.save(preview); return
    for key, pitch in bz.PITCH.items():
        atlas = np.zeros((8 * bz.FH, 9 * bz.FW, 4), np.uint8)
        for h in range(8):
            for f in range(8): atlas[h * bz.FH:(h + 1) * bz.FH, f * bz.FW:(f + 1) * bz.FW] = frame(rig, f / 8, True, h, pitch)
            atlas[h * bz.FH:(h + 1) * bz.FH, 8 * bz.FW:9 * bz.FW] = frame(rig, 0.0, False, h, pitch)
        Image.fromarray(atlas).quantize(colors=128, method=Image.Quantize.FASTOCTREE, dither=Image.Dither.NONE).save(os.path.join(OUT, f"leon_{key}.png"), optimize=True)
    meta = dict(frame=[bz.FW, bz.FH], anchor=[bz.AX, bz.AY], cols=9, rows=8,
                bodyPx={k: round(bz.BODY_M * bz.PX_PER_M * math.cos(math.radians(p)), 2) for k, p in bz.PITCH.items()},
                models=[dict(id="leon", walkSeconds=WALK_SECONDS)])
    with open(os.path.join(OUT, "humans.json"), "w") as f: json.dump(meta, f, separators=(",", ":"))
    print("baked leon")


if __name__ == "__main__":
    args = sys.argv[1:]
    main(args[0], args[args.index("--preview") + 1] if "--preview" in args else None)
