# Akane – FF7 field-style model viewer

Open `index.html` (multi-file) or `akane-ff7-viewer.html` (single file).

Pipeline (tools/):
1. `convert.py` parses the ripped FF7 field-model Collada files into JSON (rigid segments, baked colour atlas, face planes).
2. `hair_blender.py` runs in headless Blender (`pip install bpy`): builds the bob, bangs, side locks, braid and accessories on a skull proxy (ray-cast / shrinkwrap placement).
3. `build_akane.py` recolours the Aerith rig (cardigan, blouse, skirt), swaps in the new hair, recolours the face textures and writes `data.js` content.
