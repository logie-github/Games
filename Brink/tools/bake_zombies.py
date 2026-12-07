#!/usr/bin/env python3
"""Bakes NWN zombie models into sprite atlases for the feeds.

  python3 tools/bake_zombies.py MODEL_DIR [name ...]

Per model and lens pitch: one PNG, 8 rows (headings, 45 degree steps, row 0 walking toward
the lens, row 2 walking frame-right) x 9 columns (8 walk frames + 1 standing frame).
"""
import sys, os, glob, json, math
from multiprocessing import Pool
import numpy as np
from PIL import Image
from mdl import Library, pose, render

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "app", "src", "main", "assets", "zombies")
PITCH = dict(low=6.0, mid=28.0, high=55.0)   # lens tilt below horizontal per sprite set
FW, FH, AX, AY = 152, 192, 76, 170          # frame size and the pixel the feet stand on
PX_PER_M = 80.0
BODY_M = 1.75                                # the height the scene data's `r` is calibrated to
DUSK = np.array([0.80, 0.78, 0.92])          # overcast evening tint to sit in the plates


def frame(lib, model, anim, phase, heading, pitch):
    tris, uvs, texs = pose(lib, model, anim, phase)
    c, s = math.cos(math.radians(pitch)), math.sin(math.radians(pitch))
    # centre chosen so the model origin (ground between the feet) lands on (AX, AY)
    img, _, _ = render(lib, tris, uvs, texs, (FW, FH), yaw=180 + heading * 45, pitch=pitch, scale=PX_PER_M,
                       center=(0.0, (AY - FH / 2) / PX_PER_M))
    img = img.astype(float); img[..., :3] = np.clip(img[..., :3] * DUSK * 1.08 + 6, 0, 255)
    return img.astype(np.uint8)


def bake(args):
    folder, name = args
    lib = Library(folder); model = lib.model(name)
    walk = lib.anim(model, "walk")
    for key, pitch in PITCH.items():
        atlas = np.zeros((8 * FH, 9 * FW, 4), np.uint8)
        for h in range(8):
            for f in range(8): atlas[h * FH:(h + 1) * FH, f * FW:(f + 1) * FW] = frame(lib, model, "walk", f / 8, h, pitch)
            atlas[h * FH:(h + 1) * FH, 8 * FW:9 * FW] = frame(lib, model, "pause1", 0.0, h, pitch)
        im = Image.fromarray(atlas).quantize(colors=96, method=Image.Quantize.FASTOCTREE, dither=Image.Dither.NONE)
        im.save(os.path.join(OUT, f"{name}_{key}.png"), optimize=True)
    return dict(id=name, walkSeconds=round(walk["length"], 3) if walk else 1.0)


if __name__ == "__main__":
    folder = sys.argv[1]
    names = sys.argv[2:] or sorted(os.path.basename(p)[:-4] for p in glob.glob(os.path.join(folder, "c_zombi_*.mdl")))
    os.makedirs(OUT, exist_ok=True)
    with Pool(4) as pool: models = pool.map(bake, [(folder, n) for n in names], chunksize=1)
    meta = dict(frame=[FW, FH], anchor=[AX, AY], cols=9, rows=8,
                bodyPx={k: round(BODY_M * PX_PER_M * math.cos(math.radians(p)), 2) for k, p in PITCH.items()}, models=models)
    if not sys.argv[2:]:
        with open(os.path.join(OUT, "zombies.json"), "w") as f: json.dump(meta, f, separators=(",", ":"))
    print("baked", len(models), "models")
