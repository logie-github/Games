"""Hand-authored scene data for the Brink camera feeds.

All coordinates are pixels in the plate (app/src/main/assets/feeds/<image>).
  horizon   two points on the horizon line. Actor height = r * distance(foot, horizon).
  r         actor height / camera height.
  nadir     optional vertical vanishing point for cameras pitched steeply down;
            actors lean along the line nadir -> foot.
  walk      polygons an actor's feet may occupy.  holes are subtracted.
  occluders foreground cut-outs redrawn over an actor whose foot is on the far
            side of `base` (polyline, y compared at the foot's x; ends extend
            flat).  base "front" = always in front of every actor.
            snap=N slides straight edges onto the nearest colour boundary within N px
            (default 14, 0 = off). refine=True re-segments the whole outline by colour
            (GrabCut); refine=[(x0,y0,x1,y1),...] only inside those boxes; band = its
            search width. minus=[ids] removes earlier occluders' pixels from this one.
  area      the space this camera looks at (see the areas note at the bottom).
  exits     named points for single-camera areas; LINKS join areas.
  lean      for cameras with a full 3D projection (3, 4, 5): how far actors tilt toward
            true perspective (0 = always upright in frame, 1 = full lens tilt).
  sprites   which baked lens pitch to draw actors with (low / mid / high).
  depth_stretch  how much a step into the frame is squashed vertically; used to turn
            an on-screen direction into one of the 8 sprite headings.
"""

CAMERAS = [
 dict(id="cam01", area="front", name="FRONT DOOR", image="cam01_front_door.png", sprites="high", depth_stretch=1.3,
  horizon=[(0, -150), (1444, -150)], r=0.657, nadir=(540, 2000),
  walk=[[(0,884),(150,838),(310,802),(405,772),(648,694),(690,754),(772,728),(792,745),(1005,1089),(0,1089)]],
  holes=[[(0,940),(40,932),(105,946),(138,978),(132,1052),(70,1089),(0,1089)]],
  occluders=[
   dict(id="planter", poly=[(0,940),(40,930),(105,944),(138,976),(133,1052),(72,1089),(0,1089)], base=[(0,1010),(140,1010)], refine=True),
  ],
  exits=dict(),
 ),
 dict(id="cam02", area="side", name="SIDE YARD", image="cam02_side_yard.png", sprites="mid", depth_stretch=2.2,
  horizon=[(0,225),(1448,225)], r=0.65,
  walk=[[(500,1086),(500,900),(440,880),(440,424),(600,424),(600,292),(670,288),(900,284),(940,252),(1016,256),(1016,440),(900,455),(880,532),(940,572),(1035,557),(1058,618),(1128,618),(1165,608),(1448,768),(1448,1086)],
        [(1016,256),(1230,256),(1230,470),(1016,440)]],
  holes=[],
  occluders=[
   dict(id="left_wall", poly=[(0,0),(471,0),(471,226),(445,228),(450,440),(458,587),(475,587),(477,606),(512,607),(512,632),(477,636),(475,665),(462,668),(466,785),(476,787),(476,822),(467,824),(467,880),(500,883),(520,883),(521,918),(548,925),(552,968),(540,975),(540,1025),(528,1030),(528,1086),(0,1086)], base="front", snap=5, refine=[(440,560,600,1086)], band=5),
   dict(id="fence", poly=[(445,251),(527,250),(575,285),(588,292),(598,294),(598,426),(450,431)], base=[(450,431),(597,426)], snap=4, refine=True, band=5),
   dict(id="ac_bin", poly=[(905,445),(1020,438),(1030,468),(1040,460),(1142,466),(1148,492),(1132,614),(1060,620),(1035,550),(940,570),(884,530),(905,520)], base=[(883,530),(940,567),(1037,557),(1060,617),(1130,612)], refine=True),
   dict(id="right_house", poly=[(1016,0),(1448,0),(1448,765),(1165,608),(1015,525)], base=[(1015,525),(1448,765)], snap=0),
   dict(id="shrubs", poly=[(668,215),(700,180),(760,150),(800,140),(830,170),(850,230),(900,212),(912,270),(880,287),(680,287)], base=[(660,286),(915,286)], refine=True),
  ],
  exits=dict(near=(900,1070), gate=(528,452), back=(1210,360), far=(980,262)),
 ),
 dict(id="cam03", area="front", lean=0.0, name="PORCH", image="cam03_porch.png", sprites="low", depth_stretch=5.0,
  horizon=[(0,564),(1448,564)], r=1.3,
  walk=[
   # porch floor
   [(212,950),(1288,950),(1395,1086),(65,1086)],
   # walkway + step
   [(207,948),(690,948),(700,800),(690,770),(650,750),(600,733),(497,730),(478,790)],
   # driveway (mostly hidden behind the garage wall)
   [(260,733),(600,733),(545,700),(578,642),(260,642)],
   # lawn
   [(578,646),(1262,646),(1262,790),(1215,815),(1130,825),(1070,850),(1010,850),(935,870),(913,890),(913,948),(690,948),(700,800),(690,770),(650,750),(600,733),(545,700)],
   # street, extends out of sight both ways
   [(250,600),(1448,600),(1448,646),(250,646)],
  ],
  holes=[[(738,945),(922,945),(922,1052),(738,1052)], [(1096,628),(1172,628),(1172,652),(1096,652)]],
  occluders=[
   dict(id="pillar", poly=[(780,38),(905,38),(905,135),(889,135),(889,656),(915,658),(915,668),(958,686),(958,720),(913,724),(913,1048),(745,1048),(745,724),(715,720),(715,686),(758,668),(758,656),(785,654),(785,135),(780,135)], base=[(700,1000),(960,1000)], refine=[(700,640,975,735)]),
   dict(id="garage_wall", poly=[(0,0),(210,0),(210,195),(512,195),(556,240),(540,264),(497,266),(497,760),(508,760),(508,781),(490,783),(478,790),(207,947),(62,1086),(0,1086)], base=[(207,947),(478,790),(1448,790)], refine=[(470,190,575,290)]),
   dict(id="right_wall", poly=[(1205,195),(1448,195),(1448,1086),(1397,1086),(1290,950),(1245,950),(1245,915),(1258,915),(1258,238),(1205,238)], base=[(0,949),(1448,949)]),
   dict(id="hedge", poly=[(913,948),(913,850),(935,815),(960,835),(990,800),(1010,790),(1030,810),(1050,815),(1070,790),(1090,810),(1100,790),(1130,765),(1160,790),(1200,790),(1215,760),(1235,730),(1258,750),(1258,948)], base=[(0,949),(1448,949)], refine=True),
   dict(id="utility_box", poly=[(1100,610),(1168,610),(1168,648),(1100,648)], base=[(1100,640),(1168,640)], refine=True),
  ],
  exits=dict(),
 ),
 dict(id="cam04", area="front", lean=0.5, name="DRIVEWAY", image="cam04_driveway.png", sprites="mid", depth_stretch=2.0,
  horizon=[(0,118),(1448,193)], r=0.66,
  walk=[[(0,305),(200,262),(400,228),(600,208),(800,198),(1000,197),(1310,210),(1300,290),(1255,520),(1215,640),(1150,800),(1050,1086),(0,1086)]],
  holes=[[(1060,272),(1100,255),(1300,262),(1290,300),(1235,330),(1180,325)], [(845,280),(920,280),(920,306),(845,306)], [(1145,640),(1210,640),(1205,692),(1150,692)]],
  occluders=[
   dict(id="house_wall", poly=[(1448,0),(1330,0),(1312,180),(1300,290),(1255,520),(1215,640),(1150,800),(1050,1086),(1448,1086)], base="front"),
   dict(id="lantern", poly=[(1229,430),(1255,416),(1272,420),(1272,450),(1264,486),(1232,486)], base="front", snap=0, refine=True, band=5),
   dict(id="bag", poly=[(1150,640),(1168,605),(1190,596),(1210,625),(1205,690),(1155,688)], base=[(1140,688),(1215,688)], refine=True),
   dict(id="suv", poly=[(1062,255),(1080,222),(1160,218),(1215,240),(1255,290),(1250,322),(1200,328),(1150,300),(1100,298),(1070,285)], base=[(1060,285),(1250,326)], refine=True),
   dict(id="utility_box", poly=[(852,258),(916,256),(918,300),(855,303)], base=[(850,302),(920,302)], refine=True),
  ],
  exits=dict(),
 ),
 dict(id="cam05", area="front", lean=0.5, name="FRONT YARD", image="cam05_front_yard.png", sprites="mid", depth_stretch=2.0,
  horizon=[(0,183),(1448,183)], r=0.57,
  walk=[[(612,1086),(592,970),(512,812),(432,702),(346,632),(200,606),(150,577),(362,524),(354,300),(352,264),(560,252),(700,270),(1000,314),(1448,382),(1448,1086)],
        [(150,577),(362,524),(354,300),(240,300),(240,480),(120,560)]],
  holes=[[(452,322),(492,322),(492,346),(452,346)], [(528,326),(560,326),(560,346),(528,346)], [(362,500),(402,500),(402,528),(362,528)]],
  occluders=[
   dict(id="house_near", poly=[(0,0),(120,0),(200,120),(100,292),(135,578),(160,600),(206,794),(190,830),(222,1086),(0,1086)], base="front", refine=[(60,0,360,330)], band=10),
   dict(id="garage_bumpout", poly=[(60,0),(312,0),(362,116),(370,134),(369,147),(346,150),(361,506),(361,516),(128,572),(60,300)], base=[(128,572),(361,516),(1448,516)], snap=0, refine=[(300,0,400,530)], band=6, minus=["house_near"]),
   dict(id="hedge", poly=[(195,650),(215,615),(260,598),(310,605),(345,632),(360,668),(400,680),(430,705),(470,760),(490,800),(480,830),(540,860),(580,930),(592,1000),(600,1086),(215,1086),(190,830),(206,794)], base="front", refine=True),
   dict(id="bag", poly=[(366,470),(385,462),(402,490),(402,526),(366,526)], base=[(360,526),(405,526)], refine=True),
   dict(id="utility_box", poly=[(455,300),(490,300),(490,345),(455,345)], base=[(450,344),(495,344)], refine=True),
   dict(id="hydrant", poly=[(532,308),(558,308),(560,345),(530,345)], base=[(525,344),(565,344)], refine=True),
  ],
  exits=dict(),
 ),
 dict(id="cam06", area="back", name="BACKYARD", image="cam06_backyard.png", sprites="mid", depth_stretch=2.0,
  horizon=[(0,103),(1444,103)], r=0.56,
  walk=[[(0,380),(230,327),(370,297),(480,272),(580,252),(660,240),(800,257),(905,277),(1020,294),(1140,314),(1258,334),(1240,520),(1205,700),(1178,870),(1150,930),(1060,985),(960,1045),(940,1089),(0,1089)]],
  holes=[[(683,625),(735,575),(888,600),(882,642),(825,674)], [(893,465),(945,440),(1052,480),(1002,542)], [(1028,545),(1085,440),(1172,455),(1152,522),(1115,574)], [(1195,500),(1235,500),(1235,555),(1195,555)]],
  occluders=[
   dict(id="house_wall", poly=[(1444,0),(1160,0),(1270,200),(1290,270),(1240,520),(1205,700),(1175,880),(1165,1089),(1444,1089)], base="front"),
   dict(id="bins", poly=[(890,1089),(905,1000),(930,950),(990,960),(1070,910),(1100,850),(1140,830),(1178,870),(1168,1089)], base="front", refine=True),
   dict(id="grill", poly=[(645,455),(705,445),(715,410),(760,398),(860,415),(885,450),(880,475),(940,490),(935,505),(880,535),(885,625),(870,635),(835,672),(815,668),(815,640),(715,610),(712,640),(690,645),(678,620),(695,590),(690,540),(700,495),(645,470)], base=[(683,628),(825,672),(885,632)], snap=0, refine=[(630,385,950,612)]),
   dict(id="table", poly=[(885,425),(960,395),(1058,420),(1055,440),(1045,500),(1005,540),(990,500),(915,470),(900,470),(890,440)], base=[(893,468),(1002,540),(1052,488)], refine=True),
   dict(id="can", poly=[(1196,502),(1234,502),(1234,553),(1196,553)], base=[(1190,553),(1240,553)], refine=True, band=5),
   dict(id="lounger", poly=[(1075,445),(1100,358),(1172,368),(1160,450),(1165,460),(1150,520),(1120,575),(1030,555),(1040,500)], base=[(1028,548),(1115,574),(1165,500)], refine=True),
  ],
  exits=dict(gate=(1205,350), lawn=(300,700)),
 ),
]

# Areas are the spaces actors actually move in. Cameras 1, 3, 4 and 5 all look at the
# front of the house, so they share one area measured in metres on the ground plane
# (tools/ground.py); an actor there shows up in every one of those feeds. The side yard and
# backyard are each seen by a single camera and simply use that plate's pixels.

# Front-area exits, given as a pixel in whichever plate shows the spot best.
FRONT_EXITS = dict(
 street_w=("cam04", (10, 400)), street_e=("cam05", (1430, 560)), street_far=("cam03", (1400, 622)),
 west=("cam04", (15, 900)), apron=("cam04", (250, 420)), drive=("cam04", (600, 700)),
 walk=("cam03", (560, 742)), porch=("cam03", (640, 1070)), door=("cam01", (560, 810)),
 lawn=("cam05", (900, 800)), lawn_e=("cam05", (1300, 900)), kerb=("cam03", (1000, 660)),
)
# Ground the plates' polygons must not claim, in metres (building footprints and the bed).
FRONT_BLOCKED = [
 [(-7.6, -2.0), (-1.3, -2.0), (-1.3, 3.55), (-7.6, 3.55)],      # garage
 [(1.85, -2.0), (16.0, -2.0), (16.0, 1.95), (1.85, 1.95)],      # house, east of the porch
 [(0.95, 1.95), (16.0, 1.95), (16.0, 3.0), (0.95, 3.0)],        # planting bed
]
# Extra walkable ground in metres, for joins no plate shows.
FRONT_EXTRA = [
 [(-1.5, 1.2), (1.7, 1.2), (1.7, 2.0), (-1.5, 2.0)],            # porch between the door and doorbell views
]

# Exits joined between areas: (areaA.exit, areaB.exit, unseen travel seconds).
LINKS = [
 ("front.west", "side.near", 4.0),
 ("side.gate",  "back.gate", 3.0),
]
# Exits that lead off the property: actors appear and leave here.
SPAWNS = ["front.street_w", "front.street_e", "front.street_far", "side.back", "side.far"]
