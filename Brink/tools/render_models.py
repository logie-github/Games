#!/usr/bin/env python3
"""Contact sheet of every model in a folder: python3 tools/render_models.py HAK_DIR OUT.png [prefix]"""
import sys, glob, os
import numpy as np
from PIL import Image, ImageDraw
from mdl import Library, pose, render

folder, out = sys.argv[1], sys.argv[2]; prefix = sys.argv[3] if len(sys.argv) > 3 else "c_zombi"
lib = Library(folder)
names = sorted(os.path.basename(p)[:-4] for p in glob.glob(os.path.join(folder, prefix + "*.mdl")))
cw, ch, cols = 150, 300, 10
views = [180, 0]   # front, back
rows = (len(names) + cols - 1) // cols
sheet = Image.new("RGB", (cols * cw, rows * len(views) * (ch + 16)), (58, 60, 70)); d = ImageDraw.Draw(sheet)
for i, name in enumerate(names):
    m = lib.model(name); tris, uvs, texs = pose(lib, m, "pause1", 0.0)
    sc = ce = None
    for vi, yaw in enumerate(views):
        img, sc, ce = render(lib, tris, uvs, texs, (cw, ch), yaw=yaw, pitch=8, scale=sc, center=None)
        x, y = (i % cols) * cw, ((i // cols) * len(views) + vi) * (ch + 16)
        sheet.paste(Image.fromarray(img), (x, y), Image.fromarray(img))
        if vi == 0: d.text((x + 4, y + ch + 2), name.replace("c_zombi_", ""), fill=(235, 235, 235))
    print(name, len(tris), "tris", "anims via", m.supermodel)
sheet.save(out)
