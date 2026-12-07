"""Hand-authored data for the room views (plates in app/src/main/assets/rooms/<id>.webp).

Each room's camera comes from tools/camera_fit.py (room_cameras.json): focal length, pitch, yaw and height,
so the floor is a metric plane and people are projected with true perspective. Coordinates here are pixels
in the 1448x1086 plate unless a key ends in _m (ground metres: origin under the lens, axes along the room).
  walk, holes   floor an actor's feet may stand on, and furniture cut out of it.
  walk_m        the same in ground metres, for floor the plate hides (behind the kitchen island).
  occluders     scenery repainted over people behind it: poly, and base (people whose feet are above this
                polyline on the plate are behind it).
  windows       panes of daylight; the baker re-lights them for each time of day.
  lamps         (cx, cy, rx, ry) shades that are lit in the evening plate and are switched
                off in the morning, day and night plates.
  lights        (cx, cy, radius) light sources for the "night with a light on" plate.
  exits         named doorways (floor pixels); LINKS joins them between rooms, SPAWNS lead to rooms with no view.
  seats         places to sit or lie: at = pixel of the cushion where the pelvis rests, height = seat height in
                metres, facing = plate direction the sitter looks along, pose = a preset of
                bake_humans.POSE_SPECS, excl = seats that cannot be used together.
"""

ROOMS = [
 dict(id="kitchen", name="KITCHEN",
  # The plate is a close-up of the island. The floor people use is the aisle between the island and the
  # sink cabinets, which the island hides, so it is given on the ground (up to the right edge of the plate).
  walk=[], walk_m=[[(2.25, 0.35), (3.05, 0.35), (3.05, 1.6), (2.25, 1.6)]], holes=[],
  # the island: repainted over anyone whose line of sight crosses it (left of the line through its near corner)
  occluders=[dict(id="island", poly=[(620, 505), (1000, 586), (1407, 675), (1200, 1086), (0, 1086), (0, 520)], front=False,
                  base=[(1200, 2287), (1500, -47)])],
  windows=[[(1265, 0), (1448, 0), (1448, 235), (1265, 240)]], lamps=[], lights=[(724, 0, 1100)],
  exits=dict(), exits_m=dict(living=(2.65, 0.4)), seats=[]),
 dict(id="living", name="LIVING ROOM",
  walk=[
   # dining floor and the gap between the sofa and the coffee table, down to the rug
   [(620, 655), (700, 640), (1100, 640), (1130, 700), (1100, 760), (1060, 745), (880, 745), (865, 760), (850, 1086), (790, 1086), (790, 700), (700, 690)],
   # in front of the fireplace
   [(1180, 950), (1448, 970), (1448, 1086), (1180, 1086)],
  ],
  holes=[[(735, 545), (1000, 545), (1000, 695), (735, 695)]],
  windows=[[(795, 420), (985, 420), (985, 575), (795, 580)], [(1015, 410), (1120, 410), (1120, 575), (1015, 580)]],
  lamps=[(275, 420, 60, 35), (433, 372, 30, 30), (875, 385, 48, 36)], lights=[(275, 420, 420), (433, 372, 300), (875, 385, 400)],
  exits=dict(hall=(820, 1040), kitchen=(900, 715), office=(700, 690), workshop=(1050, 650), game=(1300, 1010)),
  seats=[dict(id="sofa_left", at=(400, 865), height=0.45, facing=(1, 0.6), pose="couch", excl=["sofa_lie"]),
         dict(id="sofa_right", at=(560, 800), height=0.45, facing=(1, 0.6), pose="couch", excl=["sofa_lie"]),
         dict(id="sofa_lie", at=(480, 835), height=0.45, facing=(-1, 0.42), pose="lie", excl=["sofa_left", "sofa_right"])]),
 dict(id="office", name="OFFICE",
  walk=[
   # floor beside the desk, past the computer tower
   [(400, 790), (650, 700), (790, 740), (700, 880), (690, 1086), (110, 1086), (235, 965), (395, 960)],
   # right of the armchair
   [(1230, 900), (1320, 860), (1448, 900), (1448, 1086), (1180, 1086)],
  ],
  holes=[],
  windows=[[(738, 92), (1352, 78), (1300, 520), (738, 510)]], lamps=[(1068, 455, 85, 85)], lights=[(1068, 460, 520)],
  exits=dict(workshop=(520, 900), living=(1300, 960)),
  seats=[dict(id="armchair", at=(945, 835), height=0.45, facing=(-1, 0.6), pose="sit", excl=[])]),
 dict(id="game", name="GAME ROOM",
  walk=[
   # left of the ottoman, in front of the sofa
   [(0, 790), (130, 760), (190, 790), (640, 800), (645, 900), (640, 1086), (0, 1086)],
   # the strip of carpet along the bottom
   [(640, 1000), (1060, 1000), (1180, 985), (1420, 990), (1448, 1000), (1448, 1086), (640, 1086)],
  ],
  holes=[[(48, 790), (350, 790), (350, 1086), (60, 1086)]],
  windows=[[(265, 95), (480, 95), (485, 430), (265, 435)]], lamps=[], lights=[(724, 0, 1200)],
  exits=dict(bath=(900, 1050), living=(300, 940)),
  seats=[dict(id="sofa_a", at=(300, 640), height=0.45, facing=(1, 1), pose="couch", excl=[]),
         dict(id="sofa_b", at=(500, 640), height=0.45, facing=(-1, 1), pose="couch", excl=[])]),
 dict(id="workshop", name="WORKSHOP",
  walk=[[(240, 830), (360, 740), (440, 700), (560, 660), (720, 700), (800, 740), (830, 690), (1010, 690), (1040, 760), (980, 800), (960, 980), (930, 1086), (260, 1086)]],
  holes=[[(400, 500), (670, 520), (670, 830), (560, 880), (480, 860), (400, 700)], [(200, 670), (310, 670), (310, 800), (200, 800)]],
  windows=[[(125, 205), (355, 222), (380, 578), (172, 622)]], lamps=[(605, 45, 70, 50)], lights=[(605, 50, 900)],
  exits=dict(living=(800, 1020), office=(900, 720)),
  seats=[dict(id="desk_chair", at=(540, 765), height=0.48, facing=(0.8, -0.6), pose="desk", excl=[])]),
]

# Doorways between rooms ("room.exit", "room.exit", seconds of unseen walking) and ways out of the view.
LINKS = [
    ("living.kitchen", "kitchen.living", 3), ("living.office", "office.living", 3),
    ("living.workshop", "workshop.living", 3), ("living.game", "game.living", 3),
    ("office.workshop", "workshop.office", 3),
]
SPAWNS = ["living.hall", "game.bath"]
