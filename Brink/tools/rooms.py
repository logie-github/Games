"""Hand-authored data for the room views (plates in app/src/main/assets/rooms/<id>.webp).

Coordinates are pixels in the 1448x1086 plate.
  walk, holes   floor an actor's feet may stand on, and furniture cut out of it.
  horizon, r    actor height = r * distance(foot, horizon line), as in tools/scenes.py.
  windows       panes of daylight; the baker re-lights them for each time of day.
  lamps         (cx, cy, rx, ry) shades that are lit in the evening plate and are switched
                off in the morning, day and night plates.
  lights        (cx, cy, radius) light sources for the "night with a light on" plate.
  exits         named points for the area (the room views have no links).
"""

ROOMS = [
 dict(id="kitchen", name="KITCHEN", sprites="mid", depth_stretch=2.0, horizon=[(0, 420), (1448, 420)], r=0.8,
  # The shot is a close-up of the island: only a strip of floor shows at the right edge.
  walk=[[(1415, 700), (1448, 690), (1448, 1086), (1345, 1086), (1372, 800)]], holes=[],
  windows=[[(1265, 0), (1448, 0), (1448, 235), (1265, 240)]], lamps=[], lights=[(724, 0, 1100)],
  exits=dict(floor=(1430, 900))),
 dict(id="living", name="LIVING ROOM", sprites="mid", depth_stretch=2.0, horizon=[(0, 430), (1448, 430)], r=0.66,
  walk=[
   # dining floor and the gap between the sofa and the coffee table, down to the rug
   [(620, 655), (700, 640), (1100, 640), (1130, 700), (1100, 760), (1060, 745), (880, 745), (865, 760), (850, 1086), (790, 1086), (790, 700), (700, 690)],
   # in front of the fireplace
   [(1180, 950), (1448, 970), (1448, 1086), (1180, 1086)],
  ],
  holes=[[(735, 545), (1000, 545), (1000, 695), (735, 695)]],
  windows=[[(795, 420), (985, 420), (985, 575), (795, 580)], [(1015, 410), (1120, 410), (1120, 575), (1015, 580)]],
  lamps=[(275, 420, 60, 35), (433, 372, 30, 30), (875, 385, 48, 36)], lights=[(275, 420, 420), (433, 372, 300), (875, 385, 400)],
  exits=dict(hall=(820, 1040), dining=(900, 715))),
 dict(id="office", name="OFFICE", sprites="mid", depth_stretch=2.0, horizon=[(0, 330), (1448, 330)], r=0.6,
  walk=[
   # floor beside the desk, past the computer tower
   [(400, 790), (650, 700), (790, 740), (700, 880), (690, 1086), (110, 1086), (235, 965), (395, 960)],
   # right of the armchair
   [(1230, 900), (1320, 860), (1448, 900), (1448, 1086), (1180, 1086)],
  ],
  holes=[],
  windows=[[(738, 92), (1352, 78), (1300, 520), (738, 510)]], lamps=[(1068, 455, 85, 85)], lights=[(1068, 460, 520)],
  exits=dict(desk=(520, 900), window=(1300, 960))),
 dict(id="game", name="GAME ROOM", sprites="mid", depth_stretch=2.0, horizon=[(0, 330), (1448, 330)], r=0.55,
  walk=[
   # left of the ottoman, in front of the sofa
   [(0, 790), (130, 760), (190, 790), (640, 800), (645, 900), (640, 1086), (0, 1086)],
   # the strip of carpet along the bottom
   [(640, 1000), (1060, 1000), (1180, 985), (1420, 990), (1448, 1000), (1448, 1086), (640, 1086)],
  ],
  holes=[[(48, 790), (350, 790), (350, 1086), (60, 1086)]],
  windows=[[(265, 95), (480, 95), (485, 430), (265, 435)]], lamps=[], lights=[(724, 0, 1200)],
  exits=dict(carpet=(900, 1050), left=(300, 940))),
 dict(id="workshop", name="WORKSHOP", sprites="mid", depth_stretch=2.0, horizon=[(0, 420), (1448, 420)], r=0.65,
  walk=[[(240, 830), (360, 740), (440, 700), (560, 660), (720, 700), (800, 740), (830, 690), (1010, 690), (1040, 760), (980, 800), (960, 980), (930, 1086), (260, 1086)]],
  holes=[[(400, 500), (670, 520), (670, 830), (560, 880), (480, 860), (400, 700)], [(200, 670), (310, 670), (310, 800), (200, 800)]],
  windows=[[(125, 205), (355, 222), (380, 578), (172, 622)]], lamps=[(605, 45, 70, 50)], lights=[(605, 50, 900)],
  exits=dict(door=(800, 1020), desk=(900, 720))),
]
