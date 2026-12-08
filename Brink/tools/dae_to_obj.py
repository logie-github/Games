#!/usr/bin/env python3
"""Flattens a COLLADA character (bind pose, scene transforms applied) into an OBJ + MTL beside it.

  python3 tools/dae_to_obj.py MODEL.dae      (needs `pip install pycollada`)
"""
import sys, os
import numpy as np
import collada


def convert(path):
    c = collada.Collada(path, ignore=[collada.common.DaeUnsupportedError, collada.common.DaeBrokenRefError])
    images = {i.id: os.path.basename(i.path) for i in c.images}
    V, VT, F = [], [], []          # F: (material, [(v, vt) x 3])
    for kind in ("geometry", "controller"):
        for obj in c.scene.objects(kind):
            for prim in obj.primitives():
                tris = prim.shapes() if not hasattr(prim, "vertex") else iter(prim)
                for t in tris:
                    if len(t.vertices) != 3: continue
                    mat = t.material; img = None
                    eff = getattr(mat, "effect", None)
                    if eff is not None and hasattr(eff.diffuse, "sampler"): img = os.path.basename(eff.diffuse.sampler.surface.image.path)
                    uv = t.texcoords[0] if len(t.texcoords) else np.zeros((3, 2))
                    idx = []
                    for k in range(3):
                        V.append(t.vertices[k]); VT.append(uv[k]); idx.append((len(V), len(VT)))
                    F.append((img or (list(images.values()) or ["none.png"])[0], idx))
    V = np.array(V)
    if c.assetInfo.upaxis == "Z_UP": V = np.stack([V[:, 0], V[:, 2], -V[:, 1]], axis=1)
    base = os.path.splitext(path)[0]; name = os.path.basename(base)
    mats = sorted({m for m, _ in F})
    with open(base + ".mtl", "w") as f:
        for m in mats: f.write(f"newmtl {os.path.splitext(m)[0]}\nmap_Kd {m}\n")
    with open(base + ".obj", "w") as f:
        f.write(f"mtllib {name}.mtl\no {name}\n")
        for v in V: f.write("v %.5f %.5f %.5f\n" % tuple(v))
        for t in VT: f.write("vt %.5f %.5f\n" % tuple(t))
        cur = None
        for m, idx in F:
            if m != cur: f.write(f"usemtl {os.path.splitext(m)[0]}\n"); cur = m
            f.write("f " + " ".join(f"{a}/{b}" for a, b in idx) + "\n")
    print(name, len(F), "tris", V.min(0).round(2), V.max(0).round(2), c.assetInfo.upaxis, mats)


if __name__ == "__main__":
    for p in sys.argv[1:]: convert(p)
