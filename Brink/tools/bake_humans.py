#!/usr/bin/env python3
"""Bakes a static OBJ human into walking sprite atlases, in the same format as the zombies.

  python3 tools/bake_humans.py MODEL_DIR [--preview OUT.png]            (Leon)\n  python3 tools/bake_humans.py EXTRACT_ROOT --model ID [--preview OUT.png]  (see MODELS)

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
SKIRT_BLEND = 4.0    # model units either side of the centre line over which a skirt blends between the two legs
SKIN_BAND = 5.0      # model units below a joint over which a limb blends from its parent's motion to its own
# Static poses: joint angles in radians (thigh/knee/upper-arm/forearm), torso lean about the hip, and extra
# seat drop in model units. Each scene picks the preset that fits its furniture; add a preset per new seat type.
# Lens pitches the humans are baked at (rooms are seen from eye height or a little above; see build_rooms.PITCHES).
PITCH = dict(low=6.0, lowmid=17.0, mid=28.0)
POSE_SPECS = {
    "sit":   dict(thigh=1.5, knee=1.5, upper=-0.3, fore=-1.15),                      # upright chair, hands on lap
    "couch": dict(thigh=1.4, knee=1.25, upper=-0.15, fore=-0.8, lean=-0.3, drop=2.0), # low seat, leaning back
    "desk":  dict(thigh=1.5, knee=1.5, upper=-0.55, fore=-1.35, lean=0.12),          # office chair, forearms forward
    "lie":   dict(thigh=0.0, knee=0.12, upper=-0.12, fore=-0.1, lie=True, lift=14.0),   # lying on a couch cushion
    # Standing fight poses (feet stay on the ground). A key with `_b` overrides that joint on the second side.
    "attack": dict(thigh=0.45, knee=0.3, thigh_b=-0.35, knee_b=0.15, upper=-1.45, fore=-0.2, upper_b=-0.35, fore_b=-1.5, lean=0.22, stand=True),
    "defend": dict(thigh=0.3, knee=0.5, thigh_b=-0.15, knee_b=0.35, upper=-0.95, fore=-1.75, lean=-0.08, stand=True),
    "lunge":  dict(thigh=0.4, knee=0.25, thigh_b=-0.4, knee_b=0.2, upper=-1.5, fore=-0.15, upper_b=-1.25, fore_b=-0.35, lean=0.38, stand=True),  # zombie grab
}
POSES = ["sit", "couch", "desk", "lie", "attack", "defend"]   # columns of <id>_pose_<pitch>.png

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
        self.joints = dict(hip=HIP_Y, knee=KNEE_Y, shoulder=SHOULDER_Y, elbow=ELBOW_Y, **{"z_" + k: v for k, v in JOINT_Z.items()})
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
        J = self.joints; HIP_Y, KNEE_Y, SHOULDER_Y, ELBOW_Y = J["hip"], J["knee"], J["shoulder"], J["elbow"]
        JOINT_Z = {k: J["z_" + k] for k in ("hip", "knee", "shoulder", "elbow")}
        mode = getattr(self, "mode", "walk")
        if mode in POSE_SPECS:
            sp = POSE_SPECS[mode]; lean = sp.get("lean", 0.0)
            th, kn, up, fo = (sp.get(k + "_b", sp[k]) if role.endswith("_b") else sp[k] for k in ("thigh", "knee", "upper", "fore"))
            hip = (side_x, HIP_Y, JOINT_Z["hip"]); torso = [(rot_x(lean), hip)] if lean else []   # + leans forward, - reclines
            if role.startswith("thigh"): return [(rot_x(-th), hip)]
            if role.startswith(("shin", "foot")): return [(rot_x(kn), (side_x, KNEE_Y, JOINT_Z["knee"])), (rot_x(-th), hip)]
            if role.startswith("upper"): return [(rot_x(up), (side_x, SHOULDER_Y, JOINT_Z["shoulder"]))] + torso
            if role.startswith("fore"): return [(rot_x(fo), (side_x, ELBOW_Y, JOINT_Z["elbow"])), (rot_x(up), (side_x, SHOULDER_Y, JOINT_Z["shoulder"]))] + torso
            return torso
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
        HIP_Y = self.joints["hip"]; HEIGHT = getattr(self, "height", globals()["HEIGHT"])
        tris, uvs, texs = [], [], []
        bob = (0.55 * math.cos(4 * math.pi * ph)) if walking else 0.0
        twist = (0.07 * math.sin(2 * math.pi * ph)) if walking else 0.0
        for k, part in self.parts.items():
            role = self.role[k]; chain = self.transform(role, self.side[k], ph, walking)
            limb = role.startswith(("thigh", "shin", "foot", "upper", "fore")) and bool(chain)
            a_side = next((self.side[q] for q, r in self.role.items() if r == "thigh_a"), 1.0)
            skirt = getattr(self, "skirt", False)

            def run(p, ch):
                for R, c in ch:
                    c = np.array(c); p = (p - c) @ R.T + c
                return p

            def on_leg(p, leg):
                """Where a vertex goes with a thigh: skinned to the pelvis at the hip, the thigh's own motion below."""
                w = min(max((HIP_Y + SKIN_BAND * 0.25 - p[1]) / SKIN_BAND, 0.0), 1.0); w = w * w * (3 - 2 * w)
                return p * (1 - w) + run(p, self.transform(leg, p[0], ph, walking)) * w

            def hem(p):
                """Cloth below the hip: follows the thigh on its side; a skirt spans both, blending across the middle."""
                mine = "thigh_a" if (p[0] > 0) == (a_side > 0) else "thigh_b"
                if not skirt: return on_leg(p, mine)
                other = "thigh_b" if mine == "thigh_a" else "thigh_a"
                t = min(0.5 + abs(p[0]) / (2 * SKIRT_BLEND), 1.0)
                return on_leg(p, mine) * t + on_leg(p, other) * (1 - t)

            for tri in part["tris"]:
                P0 = np.array([self.V[i] for i, _ in tri]); P = run(P0, chain)
                if role == "torso" and (P0[:, 1] < HIP_Y).any():
                    P = P.copy()
                    for v in range(3):
                        if P0[v, 1] < HIP_Y: P[v] = hem(P0[v])
                elif skirt and role.startswith("thigh"):
                    P = np.array([hem(P0[v]) for v in range(3)])
                elif limb:
                    # Skin the joint: vertices at and just below it follow the parent part, easing into this
                    # part's own rotation over a short band, so bent limbs stay attached instead of opening up.
                    Q = run(P0, chain[1:])
                    w = np.clip((chain[0][1][1] + SKIN_BAND * 0.25 - P0[:, 1]) / SKIN_BAND, 0.0, 1.0)
                    w = (w * w * (3 - 2 * w))[:, None]
                    P = Q * (1 - w) + P * w
                if role in ("torso", "head") or role.startswith(("upper", "fore")):
                    P = (P - [0, HIP_Y, 0]) @ rot_y(twist).T + [0, HIP_Y, 0]
                P = P + [0, bob, 0]
                tris.append(P); uvs.append(np.array([self.VT[j] for _, j in tri])); texs.append(part["tex"])
        T = np.array(tris)
        mode = getattr(self, "mode", "walk")
        if mode in POSE_SPECS and POSE_SPECS[mode].get("stand"):
            T = T - [0, T[..., 1].min(), 0]                                # both feet stay on the floor
        elif mode in POSE_SPECS and not POSE_SPECS[mode].get("lie"):
            T = T - [0, self.joints["hip"] - self.joints["knee"] + POSE_SPECS[mode].get("drop", 0.0), 0]   # pelvis drops to seat height; origin stays under the pelvis
        elif mode in POSE_SPECS:
            T = T @ rot_x(-math.pi / 2).T                                  # on the back, head toward -Z (screen-up at heading 0)
            T = T - [0, T[..., 1].min() - POSE_SPECS[mode].get("lift", 3.0), 0] - [0, 0, T[..., 2].mean()]
        T = T * (1.75 / HEIGHT)
        # Y-up facing +Z  ->  Z-up facing +Y, the way the zombie models face (heading 0 shows the front)
        T = np.stack([-T[..., 0], T[..., 2], T[..., 1]], axis=-1)
        return T, np.array(uvs), texs



H = os.path.expanduser
# Extra models: folder (relative to the extraction root), OBJ/MTL names, axis conversion to Y-up facing +Z,
# parts forced to a role, parts to drop, lateral threshold for arms (fraction of height), joint heights (fractions).
MODELS = {
    "brad": dict(path="GameCube_-_Resident_Evil_3__Nemesis_-_Non-Playable_Characters_-_Brad_Vickers/Brad/em53", obj="em53_emdui", kind="re3",
                 force={"part_00": "torso", "part_01": "head"}, drop={"part_15"}),
    "jill": dict(path="GameCube_-_Resident_Evil_3__Nemesis_-_Playable_Characters_-_Jill_Valentine_S.T.A.R.S._Uniform/Jill (STARS)/pl03", obj="pl03_emdui", kind="re3",
                 force={"part_00": "torso", "part_01": "head"}, drop={f"part_{i}" for i in range(15, 21)}),
    "briefcase_woman": dict(path="GameCube_-_Resident_Evil_3__Nemesis_-_Non-Playable_Characters_-_Briefcase_Woman/Woman", obj="em61_emdui", kind="re3",
                            force={"part_00": "torso", "part_01": "head"}, drop=set()),
    "ben": dict(path="PlayStation_-_Resident_Evil_2_-_Non-Playable_Characters_-_Ben_Bertolucci/PS1-ResidentEvil2-BenBertolucci", obj="PS1-ResidentEvil2-BenBertolucci", kind="yup",
                force={}, drop=set(), arm_lat=0.12),
    "claire": dict(path="PlayStation_-_Resident_Evil_2_-_Playable_Characters_-_Claire", obj="claire", kind="yup",
                   force={f"Object_{i}": "head" for i in (8, 15, 16, 17, 18)} | {"Object_0": "torso", "Object_1": "torso"}, drop=set(), arm_lat=0.10),
}


class GenericRig(Rig):
    """Rigs an OBJ of any layout: triangles are assigned to limbs by where they sit on the body."""

    def __init__(self, root, spec):
        self.height = HEIGHT
        self.joints = dict(hip=0.55 * HEIGHT, knee=0.32 * HEIGHT, shoulder=0.80 * HEIGHT, elbow=0.645 * HEIGHT, z_hip=0.0, z_knee=0.0, z_shoulder=0.0, z_elbow=0.0)
        folder = os.path.join(root, spec["path"]); name = spec["obj"]
        V, VT, mats, tex, cur, tris = [], [], {}, {}, None, []
        mtl = None
        for line in open(os.path.join(folder, name + ".mtl"), errors="ignore"):
            p = line.split()
            if p[:1] == ["newmtl"]: mtl = p[1]
            elif p[:1] == ["map_Kd"]: mats[mtl] = " ".join(p[1:])
        part = None
        for line in open(os.path.join(folder, name + ".obj"), errors="ignore"):
            p = line.split()
            if not p: continue
            if p[0] == "v": V.append([float(x) for x in p[1:4]])
            elif p[0] == "vt": VT.append([float(x) for x in p[1:3]])
            elif p[0] in ("g", "o"): part = p[1]
            elif p[0] == "usemtl": cur = mats[p[1]]
            elif p[0] == "f":
                idx = [tuple(int(i) - 1 if i else 0 for i in t.split("/")[:2]) for t in p[1:]]
                for k in range(1, len(idx) - 1): tris.append((part, cur, (idx[0], idx[k], idx[k + 1])))
        V = np.array(V, float)
        if spec["kind"] == "re3": V = np.stack([V[:, 2], -V[:, 1], V[:, 0]], axis=1)   # x forward, y down, z side
        used = {i for pn, _, t in tris if pn not in spec["drop"] for (i, _) in t}
        idx = sorted(used); lo = V[idx].min(0); hi = V[idx].max(0)
        sc = HEIGHT / (hi[1] - lo[1])
        V = (V - [(lo[0] + hi[0]) / 2, lo[1], 0.0]) * sc
        self.V, self.VT = V, np.array(VT)
        arm_lat = spec.get("arm_lat", 0.10) * HEIGHT; hip, knee, elbow = self.joints["hip"], self.joints["knee"], self.joints["elbow"]
        parts = {}; VTa = np.array(VT); texcache = {}

        def cloth(tx, t):
            """True when the triangle is skirt fabric (bluish in its texture) rather than skin."""
            if tx not in texcache: texcache[tx] = np.asarray(Image.open(os.path.join(folder, tx)).convert("RGB"))[::-1]
            im = texcache[tx]; uv = VTa[[j for _, j in t]].mean(0) % 1.0
            r, g, b = im[min(int(uv[1] * im.shape[0]), im.shape[0] - 1), min(int(uv[0] * im.shape[1]), im.shape[1] - 1)].astype(int)
            return b > r + 15

        for pn, tx, t in tris:
            if pn in spec["drop"]: continue
            c = np.mean([V[i] for i, _ in t], axis=0); x, y = c[0], c[1]
            role = spec["force"].get(pn)
            # a skirt's hem hangs from the thighs even where it reaches below the knee
            # (and its flare at the hips is not an arm, however far out it reaches)
            if role is None and spec.get("skirt") and y < 0.66 * HEIGHT and cloth(tx, t):
                role = "thigh" + ("_a" if x > 0 else "_b") if y < hip else "torso"
            if role is None:
                if y > 0.86 * HEIGHT: role = "head"
                elif 0.36 * HEIGHT < y < 0.86 * HEIGHT and abs(x) > arm_lat: role = ("upper" if y > elbow else "fore") + ("_b" if x > 0 else "_a")
                elif y < hip: role = ("thigh" if y > knee else "shin") + ("_a" if x > 0 else "_b")
                else: role = "torso"
            key = f"{role}|{tx}"
            parts.setdefault(key, dict(tex=os.path.splitext(tx)[0], tris=[], role=role, file=tx))["tris"].append(t)
        self.parts = parts
        self.role = {k: v["role"] for k, v in parts.items()}
        self.side = {}
        for k, v in parts.items():
            ii = sorted({i for t in v["tris"] for (i, _) in t}); self.side[k] = float(V[ii][:, 0].mean())
        self.tex = {}
        for v in parts.values():
            if v["tex"] not in self.tex:
                self.tex[v["tex"]] = np.asarray(Image.open(os.path.join(folder, v["file"])).convert("RGBA"))[::-1]
        if spec.get("flip_z"): self.V = self.V * [1, 1, -1]
        self.skirt = spec.get("skirt", False)


def frame(rig, ph, walking, heading, pitch, mode="walk"):
    rig.mode = mode
    tris, uvs, texs = rig.pose(ph, walking)
    img, _, _ = render(rig, tris, uvs, texs, (bz.FW, bz.FH), yaw=180 + heading * 45, pitch=pitch, scale=bz.PX_PER_M,
                       center=(0.0, (bz.AY - bz.FH / 2) / bz.PX_PER_M))
    img = img.astype(float); img[..., :3] = np.clip(img[..., :3] * bz.DUSK * 1.08 + 6, 0, 255)
    return img.astype(np.uint8)


def main(rig, name, preview=None):
    os.makedirs(OUT, exist_ok=True)
    if preview == "poses" or (preview and preview.endswith("_poses.png")):
        sheet = np.zeros((len(POSES) * bz.FH, 8 * bz.FW, 4), np.uint8)
        for r, mode in enumerate(POSES):
            for h in range(8): sheet[r * bz.FH:(r + 1) * bz.FH, h * bz.FW:(h + 1) * bz.FW] = frame(rig, 0, False, h, 28.0, mode)
        bg = Image.new("RGBA", (sheet.shape[1], sheet.shape[0]), (110, 110, 120, 255)); bg.alpha_composite(Image.fromarray(sheet)); bg.save(preview); return
    if preview:
        sheet = np.zeros((2 * bz.FH, 9 * bz.FW, 4), np.uint8)
        for f in range(8): sheet[:bz.FH, f * bz.FW:(f + 1) * bz.FW] = frame(rig, f / 8, True, 2, 28.0)
        sheet[:bz.FH, 8 * bz.FW:] = frame(rig, 0, False, 2, 28.0)
        for h in range(8): sheet[bz.FH:, h * bz.FW:(h + 1) * bz.FW] = frame(rig, 0.25, True, h, 28.0)
        bg = Image.new("RGBA", (sheet.shape[1], sheet.shape[0]), (110, 110, 120, 255)); bg.alpha_composite(Image.fromarray(sheet)); bg.save(preview); return
    for key, pitch in PITCH.items():
        atlas = np.zeros((8 * bz.FH, 9 * bz.FW, 4), np.uint8)
        for h in range(8):
            for f in range(8): atlas[h * bz.FH:(h + 1) * bz.FH, f * bz.FW:(f + 1) * bz.FW] = frame(rig, f / 8, True, h, pitch)
            atlas[h * bz.FH:(h + 1) * bz.FH, 8 * bz.FW:9 * bz.FW] = frame(rig, 0.0, False, h, pitch)
        Image.fromarray(atlas).quantize(colors=128, method=Image.Quantize.FASTOCTREE, dither=Image.Dither.NONE).save(os.path.join(OUT, f"{name}_{key}.png"), optimize=True)
    for key, pitch in PITCH.items():     # static poses: 8 headings x (sit, lie), anchored under the pelvis / at the body centre
        atlas = np.zeros((8 * bz.FH, len(POSES) * bz.FW, 4), np.uint8)
        for h in range(8):
            for c, mode in enumerate(POSES): atlas[h * bz.FH:(h + 1) * bz.FH, c * bz.FW:(c + 1) * bz.FW] = frame(rig, 0.0, False, h, pitch, mode)
        Image.fromarray(atlas).quantize(colors=128, method=Image.Quantize.FASTOCTREE, dither=Image.Dither.NONE).save(os.path.join(OUT, f"{name}_pose_{key}.png"), optimize=True)
    meta_path = os.path.join(OUT, "humans.json")
    models = []
    if os.path.exists(meta_path): models = [m for m in json.load(open(meta_path))["models"] if m["id"] != name]
    models.append(dict(id=name, walkSeconds=WALK_SECONDS))
    meta = dict(frame=[bz.FW, bz.FH], anchor=[bz.AX, bz.AY], cols=9, rows=8, poses=POSES,
                bodyPx={k: round(bz.BODY_M * bz.PX_PER_M * math.cos(math.radians(p)), 2) for k, p in PITCH.items()},
                models=models)
    with open(meta_path, "w") as f: json.dump(meta, f, separators=(",", ":"))
    print("baked", name)


if __name__ == "__main__":
    args = sys.argv[1:]
    prev = args[args.index("--preview") + 1] if "--preview" in args else None
    if "--model" in args:   # python3 bake_humans.py ROOT --model brad
        mid = args[args.index("--model") + 1]; main(GenericRig(args[0], MODELS[mid]), mid, prev)
    else:
        main(Rig(args[0]), "leon", prev)
