"""Hand-authored data for the room views (plates in app/src/main/assets/rooms/<id>.webp).

Each room's camera comes from tools/camera_fit.py (room_cameras.json): focal length, pitch, yaw and height,
so the floor is a metric plane and people are projected with true perspective. Coordinates here are pixels
in the 1448x1086 plate unless a key ends in _m (ground metres: origin under the lens, axes along the room).
  walk, holes   floor an actor's feet may stand on, and furniture cut out of it.
  walk_m        the same in ground metres, for floor the plate hides.
  occluders     scenery repainted over people behind it: poly, and base (people whose feet are above this
                polyline on the plate are behind it).
  windows       the four corners of each window's blinds (inside the frame); the baker re-lights exactly this
                shape for each time of day, minus whatever stands in front of it.
  lamps         (cx, cy, rx, ry) shades that are lit in the evening plate and are switched
                off in the morning, day and night plates.
  lights        (cx, cy, radius) light sources for the "night with a light on" plate.
  exits         named doorways (floor pixels); LINKS joins them between rooms, SPAWNS lead to rooms with no view.
  seats         places to sit or lie: at = pixel of the cushion where the pelvis rests, height = seat height in
                metres, facing = plate direction the sitter looks along, pose = a preset of
                bake_humans.POSE_SPECS, excl = seats that cannot be used together, cover = occluders drawn
                over the sitter (sitters ignore all others).
"""

ROOMS = [
 dict(id="kitchen", name="KITCHEN",
  # floor between the island (bottom left), the range and the open dishwasher
  walk=[[(490, 830), (620, 765), (725, 712), (1040, 780), (975, 905), (1230, 1010), (1300, 1086), (560, 1086), (582, 915)]],
  holes=[],
  # the island and what is on it hide anyone in the gap between it and the range
  occluders=[dict(id="island", poly=[(0, 550), (100, 560), (210, 650), (300, 700), (410, 800), (420, 870), (580, 905), (555, 1086), (0, 1086)],
                  front=False, base=[(380, 780), (575, 1000), (576, -1)])],
  windows=[[(962, 0), (1205, 0), (1205, 330), (962, 330)]], lamps=[], lights=[(724, 0, 1100)],
  exits=dict(living=(800, 1040)), seats=[]),
 dict(id="living", name="LIVING ROOM",
  walk=[
   # dining floor and the gap between the sofa and the coffee table, down to the rug
   [(620, 655), (700, 640), (1100, 640), (1130, 700), (1100, 760), (1060, 745), (880, 745), (865, 760), (850, 1086), (790, 1086), (790, 700), (700, 690)],
   # in front of the fireplace
   [(1180, 950), (1448, 970), (1448, 1086), (1180, 1086)],
  ],
  holes=[[(735, 545), (1000, 545), (1000, 695), (735, 695)]],
  occluders=[dict(id="dining", poly=[(740, 562), (770, 548), (830, 540), (890, 548), (940, 542), (965, 560), (1000, 552), (1002, 640), (992, 692), (940, 697), (860, 697), (760, 692), (743, 640)], front=False, base=[(735, 696), (1005, 696)])],
  windows=[[(791, 425), (971, 425), (971, 571), (791, 571)], [(1015, 412), (1108, 412), (1108, 575), (1015, 575)]],
  lamps=[(275, 420, 60, 35), (433, 372, 30, 30), (875, 385, 48, 36)], lights=[(275, 420, 420), (433, 372, 300), (875, 385, 400)],
  exits=dict(hall=(820, 1040), kitchen=(900, 715), office=(700, 690), workshop=(1050, 650), game=(1300, 1010),
             bathroom=(650, 675), bedroom=(815, 900), laundry=(815, 980)),
  seats=[dict(id="sofa_left", at=(400, 865), height=0.45, facing=(1, 0.6), pose="couch", excl=["sofa_lie"]),
         dict(id="sofa_right", at=(560, 800), height=0.45, facing=(1, 0.6), pose="couch", excl=["sofa_lie"]),
         dict(id="sofa_lie", at=(480, 835), height=0.45, facing=(-1, 0.45), pose="lie", excl=["sofa_left", "sofa_right"])]),
 dict(id="office", name="OFFICE",
  walk=[
   # floor beside the desk, past the computer tower
   [(400, 790), (650, 700), (790, 740), (700, 880), (690, 1086), (110, 1086), (235, 965), (395, 960)],
   # right of the armchair
   [(1230, 900), (1320, 860), (1448, 900), (1448, 1086), (1180, 1086)],
  ],
  holes=[],
  occluders=[# the armchair hides whoever stands beyond it on the right of the room
             dict(id="armchair", poly=[(1130, 515), (1260, 520), (1352, 640), (1300, 900), (1180, 1086), (700, 1086), (700, 880), (790, 740), (800, 650), (830, 630), (1040, 650), (1090, 600)], front=False, base=[(1150, 0), (1151, 3000)])],
  windows=[[(733, 84), (1335, 82), (1273, 552), (733, 505)]], lamps=[(1068, 455, 85, 85)], lights=[(1068, 460, 520)],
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
  windows=[[(258, 80), (473, 96), (484, 424), (272, 436)]], lamps=[], lights=[(724, 0, 1200)],
  exits=dict(bath=(900, 1050), living=(300, 940)),
  seats=[dict(id="sofa_a", at=(300, 625), height=0.62, facing=(1, 0.25), pose="couch", excl=[]),
         dict(id="sofa_b", at=(540, 622), height=0.62, facing=(-1, 0.25), pose="couch", excl=[])]),
 dict(id="workshop", name="WORKSHOP",
  walk=[[(240, 830), (360, 740), (440, 700), (560, 660), (720, 700), (800, 740), (830, 690), (1010, 690), (1040, 760), (980, 800), (960, 980), (930, 1086), (260, 1086)]],
  holes=[[(400, 500), (670, 520), (670, 830), (560, 880), (480, 860), (400, 700)], [(200, 670), (310, 670), (310, 800), (200, 800)]],
  occluders=[dict(id="chair", poly=[(402, 520), (500, 503), (548, 640), (640, 620), (652, 662), (600, 692), (642, 822), (560, 880), (480, 860), (470, 800), (520, 780), (440, 700)], front=False, base=[(400, 850), (670, 850)]),
             # the backrest alone: only over whoever sits in the chair
             dict(id="chair_back", poly=[(402, 520), (500, 503), (548, 640), (505, 692), (440, 695)], front=False, base=[(400, -1), (670, -1)]),
             dict(id="bin", poly=[(200, 670), (310, 670), (310, 800), (200, 800)], front=False, base=[(200, 800), (310, 800)]),
             dict(id="bags", poly=[(0, 800), (120, 800), (250, 880), (260, 1086), (0, 1086)], front=True, base=[(0, 1086), (260, 1086)]),
             dict(id="clutter", poly=[(1040, 740), (1060, 600), (1130, 585), (1170, 620), (1175, 780), (1250, 800), (1250, 650), (1330, 590), (1448, 580), (1448, 1086), (1040, 1086), (1040, 840)], front=True, base=[(1040, 1086), (1448, 1086)])],
  windows=[[(116, 202), (343, 225), (366, 572), (161, 629)]], lamps=[(605, 45, 70, 50), (127, 312, 42, 28)], lights=[(605, 50, 900)],
  exits=dict(living=(800, 1020), office=(900, 720)),
  seats=[dict(id="desk_chair", at=(520, 742), height=0.48, facing=(0.8, -0.6), pose="desk", excl=[], cover=["chair_back"])]),
 dict(id="bathroom", name="BATHROOM",
  walk=[[(790, 1000), (850, 945), (930, 880), (1050, 915), (1130, 940), (1195, 1086), (730, 1086)]],
  holes=[],
  # the door frame the camera looks through
  occluders=[dict(id="frame_r", poly=[(1448, 0), (1335, 0), (1195, 1086), (1448, 1086)], front=True, base=[(1195, 1086), (1448, 1086)]),
             dict(id="frame_l", poly=[(0, 0), (75, 0), (215, 1086), (0, 1086)], front=True, base=[(0, 1086), (215, 1086)])],
  windows=[], lamps=[(262, 45, 50, 45), (375, 72, 45, 42), (477, 100, 42, 40)], lights=[(262, 45, 500), (375, 72, 500), (477, 100, 500)],
  exits=dict(living=(950, 1060)), seats=[]),
 dict(id="laundry", name="LAUNDRY",
  walk=[[(290, 850), (550, 812), (770, 792), (800, 860), (870, 905), (960, 992), (1040, 1002), (1040, 1086), (290, 1086)]],
  holes=[],
  # the door on the left and the clothes rail on the right stand between the camera and the room
  occluders=[dict(id="door", poly=[(0, 0), (155, 0), (235, 560), (290, 880), (290, 1086), (0, 1086)], front=True, base=[(0, 1086), (290, 1086)]),
             dict(id="rail", poly=[(1005, 800), (1060, 430), (1180, 380), (1250, 295), (1448, 300), (1448, 1086), (1040, 1086), (1050, 1000)], front=True, base=[(1005, 1086), (1448, 1086)])],
  windows=[], lamps=[(1242, 62, 90, 45)], lights=[(1242, 70, 900)],
  exits=dict(living=(600, 1060), bedroom=(450, 1000)), seats=[]),
 dict(id="bedroom", name="BEDROOM",
  walk=[[(40, 810), (235, 745), (265, 700), (480, 668), (470, 770), (740, 1086), (0, 1086), (0, 830)]],
  holes=[],
  # the bedroom window, and the master bath's seen through its doorway
  windows=[[(810, 262), (908, 250), (908, 525), (810, 525)], [(88, 262), (190, 255), (190, 380), (88, 385)]],
  lamps=[(828, 480, 40, 30), (1395, 555, 75, 55)], lights=[(828, 480, 350), (1395, 555, 450)],
  exits=dict(living=(300, 1060), laundry=(60, 1040), master_bath=(120, 790), closet=(465, 700)),
  seats=[dict(id="bed", at=(1030, 880), height=0.3, facing=(-0.83, 0.55), pose="lie", excl=[], scale=0.8)]),
 dict(id="master_bath", name="MASTER BATH",
  walk=[[(600, 800), (960, 805), (1000, 885), (1085, 905), (1085, 1086), (290, 1086), (360, 990)]],
  holes=[],
  # the shower door in the left foreground
  occluders=[dict(id="shower", poly=[(0, 0), (235, 0), (275, 980), (290, 1086), (0, 1086)], front=True, base=[(0, 1086), (290, 1086)])],
  windows=[[(695, 215), (930, 215), (930, 465), (695, 465)]], lamps=[(400, 35, 40, 15), (1235, 30, 40, 15)], lights=[(400, 35, 500), (1235, 30, 500)],
  exits=dict(bedroom=(700, 1060)), seats=[]),
 dict(id="closet", name="CLOSET",
  # the aisle between the two storage bins, out to the door on the right
  walk=[[(560, 915), (790, 915), (870, 1000), (910, 1086), (495, 1086), (495, 1000)]],
  holes=[],
  # the open door in the right foreground
  occluders=[dict(id="door", poly=[(1075, 0), (1448, 0), (1448, 1086), (1055, 1086), (1060, 700), (1068, 200)], front=True, base=[(1055, 1086), (1448, 1086)])],
  windows=[], lamps=[(668, 45, 45, 15)], lights=[(668, 45, 500)],
  exits=dict(bedroom=(700, 1060)), seats=[]),
]

# Doorways between rooms ("room.exit", "room.exit", seconds of unseen walking) and ways out of the view.
LINKS = [
    ("living.kitchen", "kitchen.living", 3), ("living.office", "office.living", 3),
    ("living.workshop", "workshop.living", 3), ("living.game", "game.living", 3),
    ("office.workshop", "workshop.office", 3),
    ("living.bathroom", "bathroom.living", 3), ("living.bedroom", "bedroom.living", 3),
    ("living.laundry", "laundry.living", 3), ("bedroom.laundry", "laundry.bedroom", 3),
    ("bedroom.master_bath", "master_bath.bedroom", 2), ("bedroom.closet", "closet.bedroom", 2),
]
SPAWNS = ["living.hall", "game.bath"]
