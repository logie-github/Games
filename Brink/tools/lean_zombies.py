#!/usr/bin/env python3
"""Attack pose for the zombies whose models are not at hand: a mid-stride walk frame leaned into its heading.

  python3 tools/lean_zombies.py        writes assets/zombies/c_zombi_*_pose_<pitch>.png (8 heading rows x 1 column)

The part-built zombies get a posed attack from bake_parts.py instead; both fill the `attack` column of zombies.json.
"""
import os, glob, math
from PIL import Image
import bake_zombies as bz

OUT = bz.OUT
LEAN = 0.2       # sideways shift per pixel of height at full profile
STRIDE = 2       # walk column used

for path in sorted(glob.glob(os.path.join(OUT, "c_zombi_*.png"))):
    if "_pose_" in path: continue
    src = Image.open(path).convert("RGBA"); out = Image.new("RGBA", (bz.FW, 8 * bz.FH))
    for h in range(8):
        f = src.crop((STRIDE * bz.FW, h * bz.FH, (STRIDE + 1) * bz.FW, (h + 1) * bz.FH))
        k = LEAN * math.sin(math.radians(h * 45))            # row 2 walks frame-right, row 6 frame-left
        # output (x, y) samples input (x - k * (AY / 2 - y), y): the head goes forward and the feet back about the waist, which keeps the figure inside its frame
        f = f.transform(f.size, Image.AFFINE, (1, k, -k * bz.AY * 0.5, 0, 1, 0), Image.NEAREST)
        out.paste(f, (0, h * bz.FH))
    out.quantize(colors=96, method=Image.Quantize.FASTOCTREE, dither=Image.Dither.NONE).save(path[:-4].rsplit("_", 1)[0] + "_pose_" + path[:-4].rsplit("_", 1)[1] + ".png", optimize=True)
print("leaned")
