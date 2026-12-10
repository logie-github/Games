# Brink — camera watcher

Android app `com.logie.brink`. Six fixed security-camera feeds of one house; zombies wander
the property and are composited into the pre-rendered plates with depth-correct occlusion.

## How a feed is built

Same approach as the pre-rendered-background games of the late 1990s:

1. **Background** — the plate (`app/src/main/assets/feeds/camNN_*.png`) is drawn untouched.
2. **Walkable area** — polygons (minus holes) on each plate where feet may stand.
3. **Actors** — baked sprites, drawn far-to-near, projected from their position on the
   ground into the lens (see below).
   Cut-out outlines start as rough hand polygons in `tools/scenes.py`; the build slides
   straight edges onto the nearest colour boundary and re-segments irregular objects
   (hedges, vehicles, furniture, the pillar cap) by colour with GrabCut.
4. **Foreground** — each occluder is a cut-out of the plate plus a ground-contact line
   (`base`). After an actor is drawn, every occluder whose base lies nearer the lens than
   the actor's feet is repainted over it from the plate itself. Occluders marked `front`
   always cover.

## Areas and shared ground

Actors live in **areas**, and a feed is a view of an area:

| Area | Units | Feeds |
|---|---|---|
| `front` | metres on the ground plane (X east, Y toward the street, origin at the front door) | CAM 01, 03, 04, 05 |
| `side` | CAM 02 plate pixels | CAM 02 |
| `back` | CAM 06 plate pixels | CAM 06 |

The four front feeds are calibrated against one ground plane (`tools/ground.py`): landmarks
visible in more than one plate (walkway corners, utility box, driveway edge) are solved
jointly, giving each feed a ground homography and, for CAM 03/04/05, a full pinhole
projection. A zombie on the lawn therefore appears in the porch, driveway and front-yard
feeds at the same moment, at the matching spot, and one at the door shows in both the door
and porch feeds. Its on-screen height comes from projecting a 1.75 m body through that
lens, and the sprite pitch set (low/mid/high) is chosen from the real viewing angle.
The `front` walk mask is the union of what the four plates show as walkable, minus anything
any of them shows as an obstacle, rasterised at 12 cm.

Areas are joined by exits (`LINKS` in `tools/scenes.py`); an actor that walks into a linked
exit reappears at the other end after a short unseen transit. Walking off the left edge of
the driveway feed comes out at the bottom of the side-yard feed; the side-yard gate leads
to the backyard.

| Feed | Walkable | Foreground cut-outs |
|---|---|---|
| CAM 01 Front door | porch floor around the mat | planter |
| CAM 02 Side yard | grass strip, area behind the neighbour's corner | camera-side wall, fence/gate, AC + recycling bin, neighbour's house, shrubs |
| CAM 03 Porch | porch floor, walkway, driveway sliver, lawn, street | pillar, garage wall + downspout, right wall + downspout, hedge, utility box |
| CAM 04 Driveway | driveway, lawn, sidewalk, street | house wall, lantern, paper bag, SUV, utility box |
| CAM 05 Front yard | lawn, walkway, driveway, sidewalk, street | near wall, garage bump-out, hedge, bag, utility box, hydrant |
| CAM 06 Backyard | lawn and patio inside the fence | house wall, bins, grill, table, lounger |

## Lens and time of day

Every feed is composited flat at plate resolution and then drawn through a 24x18 mesh that
bends it into a fisheye (`LENS_K` in `FeedView`); a tap on the ground is mapped back
through the inverse before it reaches the walk logic, so the layer overlay and walk-to
still line up. The mesh is scaled so the picture's corners land on the screen's corners (`lensNorm`), which fills the frame
with no black border; the middle of each edge is cropped by about a sixth. A person whose feet have left
the frame under the lens is still drawn while their body is in shot (`Camera.shows` in `Scene.kt`).

The plates are the **evening** shots. `tools/grade_plates.py` bakes **morning**, **day** and
**night** copies (`camNN_*_morning|day|night.webp`) by replacing the sky with a gradient that
keeps the plate's clouds, then grading the rest. Night is an infrared camera image:
neutral grey, bright near the camera and fading with distance, a black sky, and lit windows blown out to white with a bloom.
At runtime night adds an IR lamp hot spot, heavier grain and an `IR` tag in the HUD, and
zombies are drawn grey to match (`TimeOfDay`). The app starts on evening. To pick the time
for debugging, hold in the middle of a feed to open the layer overlay, then tap MORNING,
DAY, EVENING or NIGHT at the bottom. The HUD clock follows the chosen time.

## Base menu

The app opens in the base (`BaseView`). The current room's shot fills the screen as the
background (a `FeedView` in `background` mode underneath, with Leon wandering it); rooms
without a shot of their own get a dark background. Over it:

- the room's name at the top-left, and the left and right edges of the screen to walk on, as the cameras are
  stepped through: doorways on a room's left and bottom sides go on the left edge, right and top on the right,
  and an edge with more than one asks which (the sides below are the ones the edges are gathered from;
  (`House.kt` lists each doorway with its side: the game
  room's right arrow and the kitchen's down arrow lead to the living room; the living room has
  the kitchen up, the game room down, workshop / bathroom / office on the left and bedroom /
  laundry on the right; the laundry has the living room down and the bedroom left; the bedroom has
  the master bath and closet up and the living room and laundry down; the workshop has the bathroom down; the office has the
  workshop and living room down and the bathroom left); changing room fades to black and back in with footsteps
  (`assets/sfx/walk.mp3`);
- a round dot button on each usable thing in the room (`Fixture` entries in `House.kt`, placed in plate
  pixels): sinks, range, food storage, toilets, shower, tub, bed, sofas, chairs, computer, bookshelf, 3D printer,
  workbench, laundry shelf and clothes. A tap walks whoever leads over to the thing first (to the floor that looks
  nearest it in the picture) and opens a panel with its actions on arrival; the actions only show a line of text for now;
- **< Back** in the bottom-left, returning to the room the player came from;
- **CAMERAS** in the bottom-right, which opens the security-camera monitor from any room;
- **STATUS** in the top-right.

Touches that miss every button go to the room underneath: a tap on the floor walks whoever leads there, exactly as
in a house, and a tap on a doorway in the picture walks them to it and through it into the room it leads to (the
others in the house keep going about the rooms on their own). Holding in the middle still opens the layer overlay
with the debug time-of-day buttons. Rooms and doorways live in
`engine/.../House.kt`:

| Room | Enters |
|---|---|
| Living Room | Office, Workshop, Kitchen, Game Room, Bedroom, Bathroom, Laundry |
| Office | Living Room, Workshop, Bathroom |
| Workshop | Living Room, Office, Bathroom |
| Kitchen | Living Room |
| Game Room | Living Room |
| Bedroom | Living Room, Master Bath, Laundry, Closet |
| Bathroom | Living Room, Office, Workshop |
| Master Bath | Bedroom |
| Laundry | Living Room, Bedroom |
| Closet | Bedroom |

**Back** in the camera monitor's bottom-left (or the system back gesture) returns to the base. The property keeps simulating while the monitor is
closed (up to 3 minutes of catch-up).

## Room views

Ten rooms have a shot of their own (`assets/rooms/<id>.webp`): Kitchen, Living Room, Office
(the computer room), Game Room, Workshop (formerly Spare), Bathroom (the half bath), Laundry, Bedroom
Master Bath and Closet. In the base menu those rooms
are shown by the same `FeedView` pointed at `assets/rooms`: no lens, no monitor effects, no
infrared.

Each room is an area of its own (plate pixels) with walkable floor polygons and holes for
furniture, authored in `tools/rooms.py` and built into `rooms/world.json` by
`tools/build_rooms.py` (`--check OUT.png` draws the floor over the plates). The kitchen shot
is a close-up of the island, so only a strip of floor at its right edge is walkable. Hold in
the middle of a room to show the walkable floor; tapping it walks a test figure there.

Furniture people can walk behind is listed per room as `occluders` in `rooms.py` (the dining set,
the office armchair, the workshop chair, bin and foreground clutter, the kitchen island) and is
repainted over anyone standing beyond it. Someone seated ignores those and is covered only by
the occluders their seat names in `cover` (the workshop chair's backrest).

Only humans are inside, and they roam the whole house: doorways in `tools/rooms.py` (`LINKS`) carry a
person from one room to the next after a short unseen walk, and `SPAWNS` lead to rooms with no view.
In a room with `seats` they now and then walk to a couch or chair, sit (or lie) for a while using the
matching pose atlas, then get up (`tools/preview_seats.py OUT.png` composites them for checking). Each room has a fitted camera: `tools/camera_fit.py` searches focal length, pitch, roll and yaw for
the three orthogonal vanishing points that explain the plate's straight lines (`room_cameras.json`), and
the camera height is solved from furniture of known size (coffee table, desk, ottoman, stove width).
`build_rooms.py` turns that into a ground homography and projection, so the floor grid, exits and seats
are in metres, people are drawn at true size for where they stand, sprite headings are worked out on the
ground, and the sprite pitch (6, 17 or 28 degrees) follows the real viewing angle. Seats are given as
the cushion pixel plus a seat height. The
kitchen's aisle behind the island is walkable; the island is an occluder, so people there show above
the counter only. Each room starts with a different human (Leon, Brad, Jill, Claire, Ben or the
briefcase woman) wandering its floor, drawn from
`assets/humans` (zombies stay outside). `tools/bake_humans.py MODEL_DIR` builds those atlases
from `leon.obj`: the OBJ has no skeleton, so its groups (head, torso, thighs, shins, feet,
upper arms, forearms) are mapped to roles and swung about hip, knee, shoulder and elbow joints
to make an 8-frame walk, then rendered with the same software renderer and atlas layout as the
zombies. The five other characters are baked with
`tools/bake_humans.py EXTRACT_ROOT --model ID` (`MODELS` table): their OBJs have other axis
conventions, so triangles are assigned to limbs by where they sit on the body (head, arms by
lateral offset, thigh/shin by height) before the same joint swing is applied.

Every human also has static poses in `assets/humans/<id>_pose_<pitch>.png` (8 heading rows x
columns listed in `humans.json` `poses`: `sit`, `couch`, `desk`, `lie`). Each is a preset in
`POSE_SPECS` in `bake_humans.py` (joint angles, torso lean, seat drop), so a scene whose furniture
needs a different posture gets its own preset and a re-bake. Sitting is anchored under the pelvis (feet
forward, pelvis at seat height); lying is on the back with the head toward the heading's far side.
Limb vertices just below a joint are blended between the parent part's motion and their own
(`SKIN_BAND`), and hems that hang below the hip follow the thigh, so bent limbs stay attached.

`tools/grade_rooms.py` bakes every time of day from the clean evening renders in
`tools/room_plates/` (lamps on, dusk in the windows): the evening plate itself, `_morning` and
`_day` (lamps off, bright windows), `_night` (lights off, dark windows) and `_nightlight` (night
with the room's light on, warm glow around each source). Windows are re-lit inside the exact
four-corner blind outlines in `rooms.py`, skipping whatever stands in front of them. Every plate
then gets a light gritty grade: slightly drained colour, a faint green-grey cast, faint stains, a mild vignette and film grain. The debug buttons in the layer overlay list all five for rooms; `NIGHT + LIGHT` is
the extra one. Actors are tinted to match.

## Status screen

**STATUS** (top-right of the base menu) opens `StatusView`: player panel, a live condition
monitor (Fine / Caution / Danger from health, with a heartbeat trace that speeds up when
hurt), the equipped item, an 8-slot inventory, a message box and four tabs.

- **ITEM** — tap a slot to select it; USE, EQUIP / UNEQUIP, COMBINE and CHECK appear beside
  the grid. COMBINE then takes a second slot (green herb + antiseptic).
  Tapping the equip panel puts the equipped item away.
- **MAP** — AREA: the overhead neighbourhood picture (`assets/map/neighborhood.jpg`) with the
  base lot tinted green (`AreaMap` in `Game.kt`); drag to pan, pinch to zoom (up to 8x); HOUSE: schematic of the rooms and doorways
  with the current room highlighted.
- **FILE** — notes that can be read.
- **EXIT** — back to the base.

### Houses on the map

Every roof on the neighbourhood map (39 of them, found by `tools/map_houses.py`, which also records which side
of each roof faces the street) is a house. Except for the base, whose rooms are hand-made, each one gets a floor
plan generated from the game's seed (`HousePlanner` in `Plan.kt`): 1 to 3 bedrooms (master, adult, kids' or guest),
one or two bathrooms, an optional ensuite, a foyer, living room, kitchen and hall, sometimes a garage, and
fillers (study, laundry, family room) to use the width. The front band holds the living room, foyer, kitchen and
garage; a hall runs behind it with the bedrooms and baths off it; the front door is in the foyer and the garage
opens into the kitchen. Tests check that rooms tile the footprint, every room can be reached from the front door
and every doorway sits on a wall the two rooms share. The same seed always gives the same houses
(`Neighborhood.reroll` or `Game.newGame` rolls new ones; the app keeps the seed in preferences).

The STATUS > MAP > AREA view draws each plan over its roof like a dungeon auto-map (gold walls, blue windows, a
short leaf on each door, orange front door); zoom in for windows and doors, further for room names. Tapping a
house opens its card: number, bedrooms and baths, the plan, the walking distance and time, and PLAN TRIP, which
draws the route from the base's front door over the map's own roads, paths and lawns (`MapNav` is an A* search over
the cost grid; roofs and trees block). The map is 0.2 m to the pixel and the walk is 1.4 m/s.

### Zombies and fights

The zombies on the exterior cameras come and go: the crowd's size follows the time of day and a slow swell
(`ZombieTide`: busier after dark), each zombie leaves the property after a while and newcomers arrive from the
spawn exits (`Simulation.target`). Which faces appear is the roster of the moment (`ZombieRoster`): of the 36 baked
models 10 are active, and every two minutes three of them leave and three others come in. Encounters draw from the
same roster, so the zombies you see on the cameras are the ones you can meet. A model's kind decides its fight
stats (`Zombies.kindOf`: the quick walkers are Runners, one in six of the rest Brutes, the others Walkers).
Zombies wait inside the other houses room by room (`HouseZombies`): each one is its own roll, so an untouched room has two
chances of 10% (0 to 2), a turned-over room four of 25% (0 to 4), and a bloodstained room always holds three with two more at
50% each (3 to 5). A room's zombies are different models, with at most one double. They shuffle about the room slowly;
walking into one (`Simulation.touching`) is a one-on-one fight with it, and one put down stays down until a new game
(`Neighborhood.zombies`). Running from a fight gives a few seconds to get clear. Health is set so a knife fight with one
zombie takes three or four blows (Walker 40, Runner 34, Brute 38). What is in the rooms follows the place and how far the
house has been gone through (`Loot.roll`; see "Loot and what the base gets from it").

### Exploring a house

Arriving at a house opens its rooms that have art, one at a time (`HouseVisit`): living rooms (family rooms
wear the same looks), bathrooms and ensuites, master bedrooms (adult bedrooms and guest rooms wear the same looks), kitchens, garages, and kids' bedrooms. Which rooms a house has comes from its
plan, which follows from the size of its footprint; a house has kids' rooms exactly when kids lived there
(`Plan.household`), and the header shows the plan and household ("3 bed, 2 bath - 2 adults, 1 kid"). Every
kind of room has tidy, ransacked and bloodstained looks.

**Searching.** Each dot is a piece of furniture that can hold things (`engine/Loot.kt`), and what is in it follows from
what it is and the room it stands in: food and water in fridges and pantries, pills and dressings in bathrooms, tools and
materials in garages, fuel and a road map in cars (the tables are under "Loot and what the base gets from it"). An untouched
thing is seldom empty (15%), a turned-over one about half the time. Opening a dot lists what is inside as Take buttons;
a taken thing goes into the pack (8 slots) and stays gone from that house until a new game. What each dot holds
follows from the neighbourhood's seed.

Each dot in `dots.json` carries `stand`, the floor spot to use it from (the open floor cell that looks nearest
to the dot in the picture, worked out by `build_house_rooms.py`). Tapping a dot walks the player there
(`FeedView.walkTo`) and opens its panel on arrival; tapping the floor meanwhile cancels it.

### Survivors

The living follow the reverse of the zombies' rules (`Survivors`, `Bands`). Each member of a house's household
(`Plan.household`) is its own roll: 50% in an untouched house, 25% in a turned-over one, 10% in a bloodstained one,
blended by the share of rooms in each state; no adult, no family. What they carry grows with their number and with how
untouched the house is (two things each, one, or 0.4), and every adult also carries what they are armed with
(`Survivors.gear`: a bat, a knife, a handgun and a box of bullets, a shotgun and a box of shells), so beating an armed
household pays its guns. They stand in a room without zombies, drawn
from the `npcs` set in rolled looks, children at 0.72 height. Walking into one opens a `PromptView` (the lines there are
placeholders for dialogue):

- **Fight**: a battle with the adults (30 health, damage by weapon: bare hands 3, bat 4, knife 5, pistol 7, shotgun 9);
  winning pays everything they carried. Running leaves them hostile.
- **Give them something**: the least healing item in the bag; they turn friendly.
- **Let them go**: 40% hand something over on the way out. Then 25% turn hostile and prepare (weapons one or two
  steps up, two or three better items, 6 more health per return), 35% turn friendly, the rest stay wary.

A band let go is on the move: on every house entered each has a 30% chance of being in one of its zombie-free rooms.
Hostile ones attack on contact. Friendly ones share an item when greeted. On each return to the base from a house, a
hostile band has a 25% chance of forcing the door (lose or run and they take up to two things from the bag, never keys
or the item in hand); otherwise a friendly band has a 25% chance of having left something. All of it lasts until a new
game, in memory like the stashes.

### Levels and stats

Each playable character has a `Growth` (after Final Fantasy VII: one shape of curve, each character at their own
rate). Experience in all for level L is `rate * (6(L-1)^2 + 10(L-1))`: 16 for level 2 and 2356 for level 20, the top, at
Leon's rate of 1. Only Leon is played for now; the other five of the humans set have their rates and starting stats ready.

There are four stats (`Stat`), 20 points between them to begin with (Leon 5 each). Every level brings 5 points to
spend (`Player.raise`), on the character sheet (`StatsView`: tap the player's panel on the status screen). No stat goes
past 75. Counting from 5:

- **Strength**: +1 damage per 5 points.
- **Stamina**: +2 health per point; 1 off every blow received per 15 points.
- **Agility**: +1 turn-order speed per 5 points (also running); +0.3% dodge per point on the base 12%.
- **Intellect**: +0.4% critical chance per point on the base 10%; healing items +1% per point; experience +0.5% per point.

Experience comes from winning fights (`Battle.xp`): Walker 10, Runner 14, Brute 20, plus a sixth for each opponent
past the first. Survivors pay less (4, plus 2 per weapon step and 3 per return): they are met for what they carry.

### Meeting survivors

A band is a family (`Band.surname`, adults and children; each `Survivor` has a `disposition`, 0 to 100, towards the
player). Meeting one opens a `StanceView`: HOSTILE on the left, FRIENDLY on the right, and
below them the speaker's talking head (their standing frame facing the lens, cut to head and shoulders, bobbing) with
a line from `Dialogue` that fits the family (no talk of children when none are there, no "we" from someone alone).
When they walked up to the player (`Band.approaches`) there is a 3 second countdown in the middle; when it runs out
the choice is theirs (people with a grudge attack, the rest slip out). The choice opens a menu (`Bands`):

With more than one person to pick from, a hostile choice first asks whom it is aimed at: all of them, or one. Enslave
picks among the adults; Attack, Exploit and Degrade can be aimed at a child as well (a child in a fight has 1 health
and hits for about 1, and pays no experience or loot) (Exploit on a child steals
their candy, which is only said, no item changes hands; Degrade is insults and threats).

- **Hostile / Attack**: the fight with those picked; winning pays their share of what the band carried. All beaten,
  the band is not met again; otherwise the rest stay and hold it against the player.
- **Hostile / Exploit**: not shown: the screen fades to black (`FadeView`) and comes back on the result. 25% they fight instead. Otherwise the share of those picked is taken,
  half of full health comes back, stamina is 75% higher until the next morning (more health and armour while it lasts), their disposition -75, and the band takes to the road (35% to come back armed).
- **Hostile / Degrade**: their nerve is broken. 30% they snap and fight. Otherwise those picked are weaker in every
  later fight (-8 health, -1 damage each time), their disposition -40, the band drops one thing and runs.
- **Hostile / Enslave**: the fight first; won, those fought are taken to the base (disposition to 0; the whole family
  when all its adults were fought). Each return to the base, each captive band has a 50% chance of having made an item
  and a 15% chance of revolting.
- **Friendly / Talk**: disposition +25; the unsure come round half the time.
- **Friendly / Share**: at even odds the player's least healing item goes to them or one of their things comes to the
  player; disposition +50 and they are friendly.
- **Friendly / Recruit**: only when disposition is above 75. They move into the base: raids are half as likely and
  they make an item on half the returns. Fighting beside the player comes later.
- **Friendly / Flee**: nothing changes. At even odds they leave (on the road from then on) or the player does.
  People with a grudge cut the player off half the time.

Talk and Share return to the friendly menu, so several can be done in one meeting. A friendly choice (other than
Flee) with people who hold a grudge lands 30% of the time; otherwise they attack.

### Houses fill again

On each later visit a room whose zombies were all put down has a 25% chance of having been found by others
(`Neighborhood.refill`). Each such wave is a quarter tougher, hits one harder and pays half as much experience again
("Feral", up to six waves). A house whose people were beaten or have left has a 15% chance per visit of new people
having moved in (`Bands.resettle`), with a fresh load of things.

### Part-built characters (new zombies, NPCs)

`tools/bake_parts.py` bakes static OBJ characters that are made of rigid body parts and have no skeleton or part
names. The parts are found as connected pieces of the mesh and given a role by where they sit on the body; the
joints are read off where the pieces meet; a mesh that is one welded skin is split triangle by triangle. The walk
and seated poses are those of `bake_humans.py`. COLLADA sources go through `tools/dae_to_obj.py` first
(`pip install pycollada`).

- `python3 tools/bake_parts.py zombies ROOT` adds `zombie_01` to `zombie_06` to `assets/zombies` and
  `zombies.json`, so they join the roster on the cameras and in fights.
- `python3 tools/bake_parts.py npcs ROOT` writes 23 non-playable people to `assets/npcs` (`npcs.json`, same
  layout as `assets/humans`, walk and pose atlases at the three interior pitches; children are baked at their
  own height). Nothing in the app places them yet.

Looks: each NPC atlas has a mask atlas beside it (`<id>_mask_<pitch>.png`, `<id>_pose_mask_<pitch>.png`: red
skin, green top, blue bottom). `npcs.json` lists the skin tones (`white`, `brown`, `black`), top colours and
bottom colours by name, and each model's average brightness of those three parts. `ZombieSprites.atlas(model,
pitch, Look(skin, top, bottom))` recolours on load: a pixel becomes the new colour times its own brightness over
its part's average, so folds and shading stay. Skin is found from the face's colour; the garment split is by
body part (a dress is one garment). Cain, Andy, Eve and Jodie keep their one look (`fixed`), because their textures
do not separate cleanly. The priest (`own_clothes`) keeps its robe as made and takes skin tones only. `python3 tools/bake_parts.py npcs ROOT --looks OUT.png` draws a sheet of looks.

Fight poses: `POSE_SPECS` in `bake_humans.py` has two standing presets, `attack` (a step and a straight arm) and
`defend` (forearms up), baked for every human and NPC as extra columns of their `_pose_` atlases, and `lunge`
(both arms out, leaning in), baked for the part-built zombies as the `attack` column of theirs. The 30 older
zombies have no model files in the repo, so `tools/lean_zombies.py` makes their `attack` column from a mid-stride
walk frame leaned into its heading. `BattleView` shows `attack` while a combatant swings and `defend` while the
player is bracing.

GO on a planned trip (STATUS > MAP > a house) walks it (`ExpeditionView`): the route is cut into stretches of
about 60 m, each with a chance of zombies at its end that rises at night (`Journey.plan`), and at the door the
zombies inside the house wait. A meeting opens the battle screen (`BattleView`), a turn-based fight in the old
console style: zombies on the left, the player on the right, blue windows for the zombie list, the commands (Attack,
Defend, Item, Run) and the player's health, and a scenery painted in code for now. `Battle` in the engine settles
each turn, quickest first, and returns events with everybody's health so the screen can replay them. A weapon
(the knife, `ItemType.power`) hits harder than bare hands, healing items work in the fight, a victory may drop an
item, running can fail, and a fall ends the trip and drags the player back to the base at 25 health.

### Updates

Pill and panel on the base screen (`UpdateOverlay`): when the release holds a newer build the base screen shows an UPDATE
AVAILABLE pill under the STATUS button and opens a panel once per launch with what is new (the latest commit subjects,
`notes.txt` in the release). Download shows its progress; Install hands the APK to the system installer, whose
dialog asks for the final confirmation. Failures and a declined install are reported in the panel. The release is
looked at on launch and again when the base screen returns after 15 minutes.

State (rooms, health, inventory, files) lives in `engine/.../Game.kt`.

## The party, the loadout and the steady hand

Six characters can go out, each with a level, stats and health of their own (`Game.party`). GO on a planned trip first
opens the loadout screen (`LoadoutView`): a tap picks who goes, and a tap on a thing moves it between the eight-slot
bag and the stash kept at the base. Whoever is picked is the one controlled from then on: the figure walked about the
rooms of a house, the fighter in a battle, and the person standing in whichever room of the base is on show.

Every item has a picture from `assets/items`; the earlier drawn ones (batteries, bandage, canned food, candy) are gone.
The flashlight works as found, and the green herb is the common medicine and food.

The day has four sections (`Hour`): morning, afternoon, night and midnight. Each major thing done takes one: a trip
out, building, cooking a meal, mending forced barricades, a workshop recipe at the bench, treating wounds, a nap.
Talking, trading, moving things, equipping and jobs take none. A trip can leave at night: the road is worse then
(`ZombieTide` by `Hour.clock`) and something is already up in the first room of the house. At midnight only sleep is
left, and a night that starts then heals half as much. Sleep can be taken at any time and ends the day (`Game.newDay`:
rest, the household eats, raids and visits). A cooked meal means one thing fewer eaten that night and 10 more health
for everybody. Barricades forced in a raid count a level lower until mended with a part. The base's rooms are shown
in the light of the section it is.

Stats: stamina is health (4 a point over 5); intellect widens the green and gold on every meter (`Nerve.wits`, up to
1.6 times); agility slows the marker on every meter (`Nerve.poise`, up to 1.8 times as long a crossing); spirit, a
fifth stat, makes kindness count for more with people and wrongs for less (`Bands.warmth`, `Bands.grudge`). The bag
has 24 slots: 12 open to anybody, 3 more for every two points of strength, 3 more with somebody along.

The menus share one look (`Ui`): slate cards with rounded corners and a soft shadow, a short amber rule at the top of
a sheet, pill buttons edged teal while pressed, condensed sans lettering; amber for what matters, teal for what is
picked, coral for danger.

Meeting people runs in a box along the bottom of the screen (`TalkView`): the speaker's face, their name and a line
about who they were (`Survivor.name`, `Survivor.trait`; colour only), a bar for how they feel about the player that
slides when it changes, and their words coming out a letter at a time (a tap finishes the line, the next tap goes
on). There is one list of things to do: Talk, Share, Recruit, Threaten (Exploit, Degrade, Enslave), Attack, Leave.
When they came up to the player the list is on an 8 second clock, and theirs to settle when it runs out. People met
before open with a line for how things stand now (`Band.met`, `Dialogue.again*`), and strangers may have heard of the
player when reputation is at or under 30 or at or over 70.

Exploit, Degrade and Enslave are settled by a timing bar (`TimingView`, rules in `Nerve`): a marker sweeps back and
forth and a tap stops it. Inside the green zone they give way (Enslave then takes them with no fight); outside it, or
after three there-and-back bounces, they fight; the zone is 0.72 and then 0.5 of its width on the second and third. The zone widens with agility and intellect, narrows with the best weapon among the
adults aimed at, and is 0.9 of that for Degrade and 0.7 for Enslave. In a house only the room's name is written on the
screen, and every bedroom is just "Bedroom".

A second tap on the loadout screen picks somebody to go along (`Game.companion`). They are not drawn while exploring;
in a fight they stand behind the leader, hit the weakest opponent each round on their own, take about a third of the
blows, and earn half the experience. Down at 0 health, they stop until healed. Everybody left at the base gets 20
health back on each return (`Game.rest`).

The bag holds four things plus one for every two points of the leader's strength, up to its eight slots, and one more
with a companion (`Game.carry`); what no longer fits when the party changes goes to the stash.

The middle third of the timing bar's zone is gold. Stopped there: Exploit turns up one better item, Degrade makes them
drop two things, and people taken by Enslave never revolt at the base (`Band.cowed`).

## Active-time fights, guns and perks

Fights run on a clock (`Battle.tick`): everybody has a gauge that fills at their speed (2.6 s at the plain speed of 8)
and acts when it is full. The player's gauge waits, full, for a command; the clock stops in the item list,
through a swing and while something is being shown (wait mode). A tap anywhere but Defend, Item and Run attacks: the
one tapped, or else the one last struck (the first standing to begin with). Every attack is a swing: a marker crosses
a bar in 0.5 s and bounces there and back up to three times, the zone 0.72 and then 0.5 as wide, and a tap anywhere
grades the blow (outside the zone half damage, green as rolled, gold half as much again; left to run out, half).

A fight in a house is staged on the room's picture. `tools/build_house_rooms.py` writes `house_rooms/stands.json`:
for each picture two spots for the player's side and four for the other (feet and figure height as shares of the
picture), taken from the walkable floor, the sides split across the picture (by depth where the floor is narrow) and
kept apart. `BattleView.Stage` loads them; the picture slides up as the fight opens so the lowest feet clear the
windows. Fights on the road and at the base keep the painted street.

Everything in a room joins the fight when one of them is walked into (up to four): one meeting a room. Those put down
go over and lie there for the rest of the fight, and afterwards lie on the room's floor where they stood
(`Neighborhood.fell`, `Body`), people included (adults; the ones marched off are not among them). They stay
`Body.DAYS` (3) days; while they lie there nothing new moves in, and when they are gone an emptied room is rolled
afresh the next time it is entered (`Neighborhood.dawn`, called from `Game.newDay`).

Transitions: every change of screen goes down to black and comes up out of it (`MainActivity.show`), which is how a
fight is entered and left. Going through a doorway pushes the room in towards that side while it goes dark (base and
houses). Arriving at a house and coming home close the screen in a circle on a card (`Curtain`): the house number and
its job, or the new day. Prompts rise in, and a search panel grows out of its dot and goes back into it. In a fight a
stopped meter flashes what the blow was worth (gold, green, red) and snaps shut before it lands, a critical blow
shakes the field, a perfect one hangs for a moment as it lands, and the victory card counts the experience up and
brings in what was found a line at a time.

Handguns (16), shotguns (26), rifles (30), magnums (34) and submachine guns (20) fire when equipped, one round a shot from a
matching ammunition item in the bag (a box of handgun bullets is 10 shots, shotgun shells 6, rifle rounds 5, magnum rounds 3, a
magazine 15 or 20); with none left the gun is swung as a club (6). A partly used box put in the stash comes back full.
Every gun has a type (`Items.Gun.type`: handgun, shotgun, rifle, magnum, submachine gun); the ones found in houses are the
Handgun, the Pump Shotgun and the Hunting Rifle (`Gear`).

Each character learns four perks, at levels 5, 10, 15 and 20 (`Perk`); they are listed on the character sheet.

## Days, the camp, reputation and permadeath

Every return to the base is a new day (`Game.newDay`): those who stayed rest (20 health, 10 more for each infirmary
level and 5 for each household of medics), the household eats from the stash (one healing item feeds six people a day;
short, everybody loses 10 health and captives are twice as likely to revolt), scavengers bring things in, and on about
one day in four something happens, told as a notice. Nothing grows harder with the day count.

CAMP on the base screen opens the camp sheet: Infirmary, Workshop and Barricades, three levels each, paid for in part
items from the stash (2, 4, 6; one or two fewer with tools kept in the stash, never under one), and the jobs of the households living there (guard: raids 30% less likely each;
scavenger; medic). The workshop adds recipes: green herb + red herb, handgun parts + steel tube, shotgun parts + steel
tube.

`Bands.reputation` (0 to 100, 50 to begin with) moves with how people are treated. High, gifts come more often, raids
less, Share always comes the player's way, and new families start friendly; low, the reverse, and the timing bar's zone
is wider.

Whoever falls is dead (permadeath is always on). An adult from a recruited household
takes the place under their own name, with the fallen one's growth and sprite; with nobody left the game starts again.

## Secrecy, witnesses and starting alone

A run starts with Leon alone, and he is the only one in the house: the base rooms show only the party (`FeedView.household`), so the others appear there as they join. The other five wait in `Game.strangers` and come in through `Game.join(who)`; the
meetings that bring them are in `Recruits.kt`, one written for each: Jill behind a jammed door in a house (day 2 on),
Ben on a kitchen floor (day 2), Claire on the road (day 3), Brad at the base's door in the morning (day 4) and Vera
in a parked car (day 5). Each has three answers; some cost a medicine or food item, some a knock, some tell the street
where the base is, and one answer in each loses that person for the run. `Game.recruit(where, rnd)` picks who turns
up, `Game.answer` applies the choice. `Game(true)` gives the
full party (tests use it). Whoever falls is dead: the title-screen toggle is gone. What the dead were carrying stays
in the house where they fell (`Game.dropped`) and comes back on the next visit (`Game.reclaim`).

Three hidden numbers on `Bands` replace the single visible reputation as the cause of raids:

- **Exposure** (`exposure`): `leak` plus 6 for each point of `Band.knows` (0..3) across households still at large.
  Talking, giving, sharing, releasing a captive and being visited teach a household where the base is.
- **Wealth** (`wealth`): what others think the base holds; it goes up when gifts are handed out and sets the size
  and arms of a raid.
- **Alarm** (`alarm`): the neighbourhood noticing violence. Rooms with bodies, survivors who got away and shots that
  were heard raise it; at 50 some households meet the party hostile.

`raid(rnd, ease, ids)` sends a grudging household that knows the way first; otherwise strangers come at
`0.02 + 0.30 * exposure / 100` a night. Kindness therefore raises the chance of a raid, and a household killed to the
last member takes what it knew with it, changing reputation only when somebody lived to tell it (`felled` partial,
`release`) or a shot carried (`heard`). `dusk` fades leak and alarm a little each night and lets gossip move between
households. Each household has an `Intent` (desperate, honest, opportunist, predator) that is not shown.

Leaving a house with something still on its feet in the room goes through `Game.escape(threats, rnd)`: a clean
break at 60% for one threat, 3 points either way for each point of agility from 5, 8 less for each further threat;
otherwise 10 + 5 per threat off health, which can kill. A fight won with under a third of health left has a 35%
chance (`Game.scarred`) of a `Wound` (sprained ankle, torn arm, cracked rib, knock to the head): 2 off one stat for
5 days, 3 of which one Treat at the base takes off.

The base screen has a row of chips under the room name: medicine, ammunition, parts, people and whether everybody
ate.

## What the cameras say about going out

`Outlook` (engine) is what it is like outside for the current section of the day, and the exterior cameras are where
it is read; the base screen does not state it.

- **The dead** (`Dead`: quiet, few, many, swarm), rolled each section, more at night. The camera crowd is scaled by it
  (0.35x to 2x). It is the day's omen: `luck` runs +1 (quiet) to -2 (swarm) and moves road encounters (same scale as
  the crowd), the escape check (8 points per step) and the chance of a wound (8 points per step).
- **Rain** (`Rain`: clear, drizzle, rain, storm), rolled each morning and inclined to stay. `RainFx` draws a grey-blue
  wash and streaks over the cameras and the road map. Road events fall to 80/50/20%, each member of a household not yet
  visited is 5/15/25 points likelier to be at home, and from rain up a trip takes two sections (`Game.arrive`), as it
  does in heavy snowfall or deep snow.
- **Armed people passing** (12% a section, less in rain): three figures on the cameras who walk at the nearest zombie
  and put it down; the bodies lie 45 seconds. `Game.depart` while they are about sets `Bands.watched`, which makes that
  night's raid by strangers 1.5x as likely.

The cameras also follow the game's section of the day now, and print the reading in the top left of the feed.

## Who is watching the house

- **Scouts and tails** (`Game.lurker`): each section a scout may come to look the house over (3% plus 15 points at
  full exposure); after a trip somebody may have followed (8% plus 20 points, doubled if armed people were about when
  leaving, halved in fog). They stand at the kerb on the front cameras for that section. Tapping them sends the
  player's figure out of the front door to them: warn them off (45%, 4 points per point of spirit), attack (one armed
  stranger; the body counts as a scene others may hear of), or go back in. A scout left alone means a 60% raid on each
  of the next two nights (`Bands.cased`); a tail left alone adds 8 to what is known of the base.
- **Watch** (`Job.WATCH`): a resident at the monitors reports a scout or tail when they appear, and the morning log
  has everything; without one, half of what went unseen is missing from it.
- **Morning log** (`Game.log`): what the cameras caught overnight, written as it happened, shown on the camera screen
  in the morning.
- **Noise** (`Game.loud`): a fight won with a gun out pushes the street one step worse for four sections.
- **Fog** (a dry day's chance by the season, 10% in mild weather): the cameras show nothing and give no reading; being
  seen leaving or followed is half as likely. **Cold snap** (in the cold seasons only): half again as many meals are
  needed that night, and without a fire nothing mends (see "Snow and seasons").
- **Storm**: static fades in and out over the feeds. **Night**: near black until `Upgrade.OPTICS` is built, then
  brighter with a green cast (no colour).
- **Back yard**: `Simulation.closed` keeps the dead out of the fenced yard until the barricades are breached.

Food spoilage is not in the game and is not planned. `art/streets`, `art/streets_ransacked` and `art/streets_bloody` hold street views
supplied for later use (road walks and placed cameras); they are not in the build yet.

## Morality, approval and bites

`Morals.kt`. Each of the six has an alignment (-100..100): Leon 0, Jill 30, Claire 30, Ben 0, and two that never
move, Brad 70 and Vera -70. `Game.deed(Deed)` is called (through `Bands.onDeed`) when a household is killed, robbed,
degraded, captured, released, given to or taken in, and when one of the five is helped or abandoned. Leon's own
`morality` moves by the deed's weight; every companion's `approval` (starts 50) moves by `weight * align / 100 * 0.6`,
so the good hold cruelty against whoever leads and the others hold charity against them; giving while the base is
hungry costs 2 more with everybody. All but Brad and Vera drift 30% of the weight toward what they watch. At 25 a
companion says so; at 10 or under they leave in the night with two things from the stash.

A fight with the dead that cost health can leave a bite (`Game.bite`): 8% bare-handed, 2.5% with a weapon equipped.
The bitten have two days. Camp > Work > "Take off ..." (`Game.amputate`) costs a section and a healing item, takes the
hand (strength -3, agility -1) or foot (agility -3, stamina -1) for good, 30 health, and 8 approval from everybody.
The base readout shows the days left. The bandaged stump is not drawn on the figure yet.

## Herds, the worst of the dead, the fence, lights and passers-by

- **Herd**: 5% a morning; for three sections the street is a swarm whatever else (`Outlook.herd`, crowd 3x, luck -3).
  Trips are allowed and go through it. The morning log says when one has set out.
- **Special**: 10% a section (20% in a herd) one of the dead is an Abomination (a Brute at twice the health), and a
  trip that section meets it on the road. `Upgrade.SCANNER` makes the cameras say so and draws it with a pulsing green
  copy a few percent larger.
- **Fence** (`Camp.pile`, 0..4): rises a step each section the street is at "many" or worse (two in a herd), falls
  when quiet. At 4 the fence goes over (`breached`, which also opens the yard to the dead). Camp > Work > Brace costs
  a part and a section and clears it.
- **Lights** (`Camp.lights`, Camp > Work): on, each night adds 1.5 to what is known of the base; off, a third of night
  jobs cost the one doing them 8 health.
- **Wounded stranger / refugees** (`Game.Lurk`, 7% a section, fewer in rain): shown out front on the cameras like a
  scout. The wounded can be carried in (a healing item; they become a resident), robbed, or left. Refugees can be
  given a place, traded with, sent on, or let in and then robbed, killed or kept to work. Each choice goes through
  `Game.deed`, so the companions judge it.

## Snow and seasons

`Seasons.kt` (engine). None of it happens in `Game(true)`, which stays mild; `Game.extremes` gates it with fog and herds.

- **Seasons** (`Season.of(day)`): a year of 30 days that goes round. Mild (days 1 to 10): rain as before, fog 10% of
  dry days. Turning cold (11 to 16): cold snaps 25% of days, fog 5%, snow 8% a section on dry days. Snow (17 to 25):
  cold snaps 40% of days, snow 18% a section, no rain and no fog. Thaw (26 to 30): rain, fog 20%, no cold and no snow.
  A cold snap is a dry day.
- **Tint**: every season has a colour and a strength (mild warm gold 6%, turning cold amber 9%, snow cold blue 12%,
  thaw grey-green 7%), multiplied by the section of the day: morning 1, afternoon 1.1, night 0.8, midnight 0.6
  (`Season.wash(hour)`, `Seasons.LIGHT`). `RainFx.draw` lays it over the exterior cameras and the road map.
- **Snow falling** (`Snow`: none, light, heavy; `Outlook.snow`), rolled each section (`Seasons.fall`): once falling it
  goes on as it was 40% of the time, and new snow is heavy 30% of the time. `RainFx.snow` draws the flakes, near ones
  larger and faster, heavy snow driven sideways.
- **Snow lying** (`Cover`: none, dusting, covered; `Outlook.cover`, from `Camp.depth` 0..6): a section of light snow
  adds 1 and of heavy 2, and from 4 the ground is covered. It melts by the night (`Seasons.melt`): 1 step in the cold
  seasons, 2 in the thaw, 3 in mild weather, and not at all after a day on which it snowed or on a night of hard cold.
  The cameras show it for now as a white wash over the lower half of the picture (`RainFx.lying`).
- **Travel**: a dusting and light snow change nothing; heavy snowfall or covered ground makes a trip two sections, as
  rain does (`Outlook.sections`). It costs time only.
- **Trails** (`Game.trails`, each a `Trail` with `kind`, `spot`, `age`): marks left on lying snow. `Marks.OWN` from the
  door to the street on every `Game.depart`; `Marks.STRANGER` for a scout (up to the door), a tail, the wounded,
  refugees and armed people passing (along the street); `Marks.DEAD` drag-marks, with the way they went, whenever
  the street is at "many" or worse; `Marks.BLOOD`. A trail is fresh, a few hours old after a section, nearly gone
  after four sections or one section of light snow on it, and gone after eight sections, a second fall of light
  snow, any heavy snow, or the melt. `Spot` gives the area and the cameras a trail at the base lies under, for the
  footprints to be drawn later; for now `Game.tracks()` is printed on the camera screen.
- **Your own tracks**: while one shows, a scout each section and a tail after a trip are 1.5x as likely
  (`Seasons.TRACKED`, `Game.scoutChance`, `Game.tailChance`). Coming home over snow is a choice (`Game.arrive(hide)`):
  walk straight in, which leaves a fresh trail, or take the long way and brush it out, which takes one more section
  (it has to be there to spend: `Game.canHide`) and leaves none.
- **Other people's tracks**: prints nobody at the base saw made (no watch, and the log missed them) are in the next
  morning's log as footprints to the door or along the front, if they are still in the snow by then.
- **At another house**: arriving over snow, a line says what the door shows (`Prints`): untouched snow when nobody is
  in, prints in and none out when somebody is, prints both ways when only part of a household not yet met is at home.
- **The dead**: while snow lies they fight at 85% of their speed in a dusting and 70% in deep snow (`Cover.drag`,
  copies made in `Game.fight`; people are not slowed), and a clean break in `Game.escape` is 10 points likelier.
- **Blood**: a fight won out of doors over snow (on the road, or out front) leaves a red patch: 6 on `Bands.alarm` at
  once and 2 more each night it shows, until it melts or is snowed over like a trail (it does not go with time).
- **Fire** (`Camp.fire`, Camp > Work): matters on nights of cold snap or snow, falling or lying (`Outlook.chill`). On:
  rest and mending as usual, and the smoke adds 2 to what is known of the base. Off: no smoke, rest heals half,
  wounds do not mend, and each companion loses 2 approval. A chip on the base screen says which while it matters.

Snow does not come indoors, and nothing here spoils food or wears weapons.

## Tutorial, help and the People screen

The game explains itself in cards (`Topic` in `engine/.../Tutorial.kt`: a title and two to four sentences each).
`Tutorial` (app) shows a card over the whole window, once, and remembers it in the `brink` preferences under `tut_` and
the card's key; cards asked for together queue up, and wait while a `Curtain` is shut.

- **Opening**: the first time the base is shown, five cards in order: Leon alone, the day's four sections, the cameras,
  being known and witnessed, and that the dead stay dead.
- **First meetings**: a card the first time each of these comes up. The loadout before a trip and the first fight are
  held back until their card is closed (`Tutorial.gate`, called from `MainActivity.show`), and so is the first talk
  box, so its clock does not run behind the card (`Tutorial.hold`). A raid's card comes up with the raid. The rest are
  read off the state of things at the base (`Topic.due`, shown by `Tutorial.state` whenever the base comes up or the
  section turns): company, a wound, a bite, a scout or tail out front, rain, fog, a cold snap, the dead on the fence,
  and the first night.
- **Camp > Help** (`HelpView`) lists every card to read again; the opening ones are amber, the ones not met yet dimmer.
- **Camp > People** (`PeopleView`) has a card for everybody in the party: health, where they stand as a word
  (`Standing.word`: Upright from 50, Decent from 15, Neutral above -15, Self-serving above -50, Ruthless below), approval as a bar
  with marks at 25 and 10 (`Morals.SOUR`, `Morals.LEAVES`), wounds and a bite with the days left, and limbs lost.
  Whoever leads is not judged and has no bar. How the leader has behaved (`Game.morality`) is under the title.

## Supplies, morale, the house clock and raids

`Supplies.kt`, `HouseClock.kt` and `Raids.kt` (engine). The food, hunger and approval rules are on in the game that
starts with Leon alone (`Supplies.rationed`); `Game(true)` keeps the older rule of one thing to eat for every six.
Nothing spoils and nothing wears out. Where this section differs from an earlier one, this one holds.

- **Food and medicine are separate.** Food is `ItemKind.FOOD` (Tinned Food, Dried Food); medicine is `ItemKind.HEAL`
  and is no longer eaten. The base readout has a chip each for food, medicine, rounds, batteries, parts and people,
  FED or HUNGRY, and morale as a word and a number; the row wraps when it runs out of width. Leon starts with two food
  items and a set of batteries in the stash.
- **Eating** (`Supplies.supper`): each person at the base eats one portion a night (half again as many in a hard
  cold). A food item is 2 portions and what is left of an opened one is kept (`Supplies.open`). A cooked meal takes one
  food item and puts 3 portions on the table. Kitchens hold food: fridges, ovens, pantries, freezers, coolers, cupboards
  and grocery bags are seven parts in ten food or more.
- **Hunger**: any shortfall and everybody is hungry. The first night takes 1 off strength and agility; from the second
  it is 2 off each and 10 health a night, never the last point. Each hungry night everybody who is led thinks 3 the
  less of whoever leads. One full supper clears it.
- **Ammunition is scarce, not absent.** Loose boxes turn up in nightstands (2 in 21), closets and dressers (2 in 16),
  cars and odd boxes (1 in 16 to 18), and off the rare list anywhere people hid them; kitchens and bathrooms have none.
  A street holds about 40 boxes against about 10 guns, gun cabinets included, so a careful player can keep one gun fed.
  What households carry and scavengers bring in is 2 in 34, besides the box that comes with every armed adult's gun.
- **Healing without medicine**: a night's rest is never worth less than 8, however late and cold; a nap gives 10
  health and takes a day off every wound for nothing. Treating with medicine takes three days off and heals more.
- **The house clock** (`HouseClock`): a search, a change of room and a lock are 1 tick each, a fight 2, shutting up 2,
  hiding the dead 3. A visit has 18. Past that every tick has a 10% chance of trouble, 3 points more for each tick
  over, up to 50%: another of the dead comes in, or (35% of the time, once a visit) the people of the house come home,
  hostile when more than three things are gone or their dead are on the floor. The bar is under the noise bar.
- **Light and batteries**: a house is dark at night and midnight, and one in five is shuttered and dark at any hour.
  In the dark a flashlight or lantern in the bag burns one tick of battery per tick of the clock; a set of batteries is
  18 ticks, the flashlight starts with 9, and a set in the bag goes in by itself. With no light a search takes 2
  ticks, finds half of what is there (the rest stays), and 15% of the time costs 5 health. A second bar shows the
  battery in a dark house. Batteries are found in drawers, tool chests and wardrobes.
- **Morale** (`Supplies.morale`, 0 to 100, starts 60): each night it drifts 2 toward 50 plus 3 for each level of sound
  barricades and of the infirmary; a full supper +1, a cooked meal +4, a hungry night -8 (-12 from the second), a cold
  night with no fire -6, a death -15, a fight won +1, raiders driven off +6, a raid that got in -10. Under 30 scavengers
  and the people set to work produce 0.6 of the usual and companions leave at approval 20 instead of 10; under 15 they
  lose 2 approval a night. From 75 work is 1.2 of the usual.
- **Light and noise at the base** (added to `Bands.leak` beside the nightly 1.5 for lights): hammering (building,
  mending, bracing) 1.5 at any hour, cooking 1, any work done at night with the lights on 1 more, each level of night
  optics or camera scanner 0.5 a night, and shots fired at the base 4, with the street drawn as by any gunfire.
- **Covering tracks**: a visit leaves signs: things left open 1 (2 from six), each forced lock 1, more than three
  things carried off 2, each fight that left people dead 3. Leave asks first: hide the bodies (also takes them off the
  list of places where the dead may be found), or shut everything and relock; both cost clock. Taking three things or
  fewer leaves no sign. On the way out each sign is 15% (half in fog, 90% at most) toward the visit being put down to
  the player: alarm +3 a sign (20 at most), reputation -2 (-4 from three signs), leak +1 a sign, the house's own
  household hostile and knowing more, and with dead left lying an even chance of `Bands.watched` that night.
- **Raid stakes** (`Raids`): raiders take a share of the stash rounded up, food and ammunition first, then medicine,
  never keys. Fight and win: they are finished. Fight and lose or run: 60%, the barricades forced, one of those at
  home hurt 20 (never killed), each resident household 25% to be marched off, each captive band 50% to go with them,
  and two things from the bag as before. Hide: unfound at 50%, +10 a barricade level, +10 with the lights off, -5 for
  each other person in the house (15% to 85%), they take 25% and force the barricades; found, it is the lost fight
  with 25 off somebody. Surrender: 50%, nobody hurt, nothing forced, captives go free, wealth -10. Pay off: 30% of the
  food, ammunition and medicine (2 at least), they leave, wealth +10.
- **Raids while away** (`Raids.away`, called on the way home): half a night's chance. Nobody home: 60% of the stash
  less 12 points a barricade level (20% at least), barricades forced. Somebody home: held at 50% plus 15 points for
  each point of defence over their force (10% to 90%); defence is 1 for each of the party at home, a half for each
  adult living there by choice, 1 for each household on guard and 1 a barricade level; force is 1 an adult and a half
  for each step of their best weapon. Held, nothing goes and one defender may lose 15. Not held, 40% goes, everybody
  of the party at home loses 20 and a household may be marched off. It is told with the day's notices on arrival.

## More from the cameras

`Cameras` (engine, `Game.cams`) holds what the monitors show beyond the street's reading. The random parts happen only
with `Game.extremes` on. `MainActivity.syncCams` hands the state to `FeedView` each time the section turns.

- **Decoy at the door**: when somebody alone comes to stand out front (a scout, a wounded stranger or a tail, not
  refugees), there is a 15% chance (`DECOY`) they are bait, with 2 or 3 more waiting at the side yard (CAM 02) or the
  back yard (CAM 06). Putting that camera on the monitor while they are there shows them (`FeedView.onLook`,
  `Cameras.look`); it cannot be done through a broken camera, in fog, or at night without the optics. Going out
  after that offers "Stay in" or "Go out and hit them first", which starts the fight with the one at the kerb at half
  health. Going out without having looked is the ambush: whoever leads loses 15 health (`AMBUSH_HIT`, never the last
  of it) and the fight is against all of them.
- **The five, seen first**: from the day before one of the five in `Recruits` can be met, each section has a 25%
  chance (`SIGHTING`) that they go by on the front cameras: a figure crossing the street and a line with no name in
  it (`Cameras.SEEN`). Each is seen once. Not in fog, with a herd in the street, or at night without the optics. If
  nobody is on watch the sighting reaches the morning log half the time; with a watch it always does and is reported
  at once.
- **The fence pile**: with `camp.pile` above 0 the side yard and back yard cameras show the dead at the side fence,
  two for each point of pile (`Cameras.pressed`), and say how many.
- **Bodies in the street**: armed people passing leave 2 bodies (`RAIDER_BODIES`), and a fight out front leaves one
  for each who fell there; at most 6 lie at once and each lasts 4 sections. Tapping a body on a front camera sends
  whoever leads out of the front door to it (`Cameras.search`). It takes no section. 55% of the time there is one
  thing on it, which goes to the stash; 12% of the time it is not dead and costs 8 health; it always adds 2 to how
  much is known of the base, and armed people who are passing see which door was used at the street's usual odds.
- **Lit windows**: the four houses nearest the base (`NEAR`) are in view of the camera that faces them. After dark,
  a house with somebody living in it has a 6% chance a section (`LIT`) of showing a light, as a line on that camera
  and on a placed camera at that house. Never in fog, and nothing is drawn on the map.
- **The flare**: a night section has a 2% chance (`FLARE`) of a red flare from one house: a notice with the bearing
  and distance, and a line on that house's card on the map until the end of the next day. Going there finds 2 things
  from the better loot table (`Loot.bonus`); 60% of the time (`FLARE_ARMED`) two armed people are there first and
  must be fought or run from, and running gives the find up.
- **Placed cameras**: a camera unit (`camera_unit`) is found in 0.8% of the things first looked into in other houses
  (`FIND`), or built under Camp > Cameras for 6 parts and a section once the night optics are built. In a house, ITEMS
  (top right of the house screen) opens the bag; USE on the unit asks for a name (16 letters) and puts it up there
  without spending a section. One to a house, 6 in all. Each is a teal dot on the map, and a tap on the dot opens it;
  on the monitor they follow CAM 06 in the order they were put up. The picture is a street from `assets/streets/`
  chosen by `StreetViews.asset` (the house's state and the time of day), with static that grows with distance: the
  signal is 100% at the base falling to 10% at 160 m (`PlacedCamera.signal`). The readout is that street's own
  reading (`Cameras.local`: the base's weather, the dead a step fewer or more a quarter of the time each, its own
  rolls for armed people and for the worst of the dead) and then who comes and goes at the house. A trip to any house
  within 40 m of a placed camera (`RANGE`) goes out into that camera's reading and not the base's (`Cameras.over`,
  used by `Game.depart`). Arriving at a house with a camera offers to take it down: a section, and it goes back in the
  bag.
- **Camera damage**: a section of storm has a 3% chance (`STORM_BREAK`) of putting one of the six base cameras out,
  and a scout left alone has a 5% chance (`SMASH`) of smashing one of the three front ones as he leaves. A camera that
  is out shows static and NO SIGNAL, and nothing can be seen through it, until it is mended under Camp > Cameras: 2
  parts and a section.
- **The back yard**: nothing wanders into the back yard while the fence holds. `Simulation.closed` puts out anything
  already there when the yard is shut, and armed people on the cameras are not placed in it.
- **One of your own on watch**: Camp > Jobs lists the party's members other than whoever leads; a tap sets one to the
  monitors (`Cameras.post`). While they are at the base, alive and not going along, `Game.watched` is true just as it
  is with a resident on `Job.WATCH`: scouts and tails are reported when they come, and the morning log misses nothing.

## Talk, trade, requests and betrayal

Engine: `Talk.kt`, `Trade.kt`, `Requests.kt`, `Reactions.kt`, `Betrayal.kt`; what a household remembers is in
`Band.ties` (`Ties`) and what is remembered across households in `Bands.dealings` (`Dealings`). None of it is a roll
except the scrape on an escort: who lies, who turns and what a household does on a given day follow from its intent,
what it thinks of the player and how things stand.

- **The list when meeting people** is now Talk, Trade, Share, Recruit, Threaten, Attack, Leave. **Talk** opens the
  topics: ask about the area, ask about them, ask for help, offer help, pass the time (the old Talk: disposition +25).
  Threaten has a plain **Warn them** before Exploit, Degrade and Enslave. Each of the five can be asked who they are
  and about the streets before they are answered.
- **The area** (`Talk.facts`, `Talk.area`): what a household can say about the six houses nearest it, all of it real:
  that the base has been looked over (`Bands.cased`), who is on the road with a grudge, who lives near and how they
  are armed, the nearest bloodstained house (the most dead, and the best of what is left), the nearest untouched
  house nobody has searched, the nearest turned-over one. Asked again, they tell the next thing.
- **Lying by motive** (`Motive`, `Talk.motive`): people who mean harm (a grudge, or a predator's intent, however
  well disposed) call the most dangerous house they know of quiet and full, and say they are fewer and unarmed;
  frightened people who think under 25 of the player (street alarm 50 or more, reputation 30 or under, or their nerve
  broken) say there is nothing anywhere and that armed friends are due back; people with children who think under 50
  leave the children out; opportunists with two things or more who think under 50 have nothing and call the untouched
  house stripped. With the reason gone they tell it straight. A leader whose intellect and spirit come to 11, or with
  Keen Eye, is shown a line under a lie (`Talk.reads`, `Motive.tell`).
- **Ask for help** (`Talk.help`): from 50, or when a favour is owed, one thing a day is handed over (not by the
  desperate); from 25 they tell what they know; under that, nothing. A predator is always glad to give directions.
- **Warn them** (`Talk.threaten`, `Deed.THREATEN`): disposition -15, reputation -1, alarm +2. The player counts a
  blade as 1 and a gun as 2, one more with somebody along and for Intimidate; they count a knife or pistol as 1 and a
  shotgun as 2, one more for a second adult and for a predator, one less with children. Outmatched they are cowed and
  answer straight for the day; even, they stand firm; a predator or a household with a grudge that outmatches the
  player fights.
- **Trade** (`TradeView`, `Trade`): what they carry on the left, the bag on the right (no keys, not what is in the
  hand), each with a value: healing 4 plus a tenth of what it heals, ammunition 5 plus half its shots, a weapon 10
  plus its power, tools 6, parts 5, the rest 3. To them food is worth half as much again when they are desperate or
  have none, and a weapon three tenths more when they have none. The meter shows whose way the offer leans. They take
  it when what they get over what they give reaches what they ask (`Trade.needed`): 0.9 friendly, 1.05 unsure, 1.4
  with a grudge, less a quarter at full disposition, 0.15 more for an opportunist and a tenth more for every insult.
  Under half of that is an insult (disposition -10, remembered in `Ties.slights`); one and a half times it is
  generous (disposition +15, a favour owed). An ordinary deal is disposition +5 and reputation +1.
- **Requests** (`Requests.of`, Talk > Offer help): no food or desperate, food; somebody broken, or children and no
  medicine, medicine; on the road, or children in a house that is not untouched, an escort to the nearest untouched
  empty house; otherwise, with a bloodstained house among the six nearest, that house cleared. Predators and people
  with a grudge ask nothing. Giving is `Deed.GIVE` (disposition +40, friendly, two favours owed); an escort is done
  at once (`Deed.HELP`, +50, three owed, the household lives at the named house from then on, and a 30% chance by the
  day's luck of 10 off health); a threat is promised and settled once the house has been gone into and nothing stands
  in the rooms seen. Refusing is `Deed.ABANDON` and disposition -20; a promise older than three days is -30.
- **Reactions** (`Reactions`, from `Game.deed`): whoever saw it (the one along on a trip; everybody when it happens at
  the base) says a line for or against by which way their approval moved; the rest only approve or disapprove, as
  before. On the way to leaving there are three warnings: keeping apart at 25, the bag packed at 18, said to the
  leader's face at 13; at 10 they go, as before. The People screen shows the step.
- **Betrayal** (`Betrayal`): the six under their own names never betray. Somebody who took a fallen one's place does
  when approval is 20 or under and alignment -15 or under; a household living at the base does when it has a
  predator's intent and there are 8 things in the stash (or wealth 20, or its disposition under 40), or an
  opportunist's and the base went hungry. Each gives a sign on two nights first, shown on the People screen and in
  what the others say they worry about; on the third night they go with four (three, one) things from the stash, and
  the first two leave the house marked for a raid. People > TALK > Warn them stops a self-serving one for four nights
  and sends a ruthless one off at once; a household can be turned out (no deed when signs showed, `Deed.ABANDON` when
  not).
- **Households by day** (`Households.day`, from `Game.newDay`; only those met, each on its own days): anybody
  friendly who owes two favours and knows the way calls off whoever looked the base over; the honest and friendly
  send word of something true; the desperate come to the door in the morning asking (`Dealings.caller`, answered from
  the stash), and turned away twice take one thing to eat in the night; opportunists who think under 40 of the player
  sell what they know once the base looks worth it; predators who know the way, with 8 things in the stash, walk the
  fence one night (the watch sees it) and have the base marked the next; opportunists and predators who were refused
  turn on the player; anybody not friendly who thinks under 25 shuts the door for two days while the street is
  alarmed or after two insults.
- **Talk at the base** (Camp > People > TALK, `Company`): how they are (health, wounds, a bite, hunger), what they
  make of the leader (approval, and the last deed they had a view on), what worries them (food for the night, the
  barricades, the fence, a scout seen by the watch, how well known the door is, the street's alarm, anybody showing
  signs), what they know of the streets, their hurts seen to with the best healing thing in the stash (approval +4),
  and a warning (approval -5). The households living at the base are along the bottom of the People screen.
- **The camp sheet** (`PromptView`): a sheet too tall for the screen puts four or more choices in two columns, and
  squeezes rows and lines if that is still not enough.

## Saving

There is one saved run and no way to choose when it is written or to go back to an earlier one.

- **When** (`MainActivity.keep`): at the base only, with nothing under way: after every piece of work that takes a
  section, just before going out of the door, on getting home, each morning, when the leader falls, and when the app
  is left (`onPause`) other than in a fight. Nothing is written on a trip or in a fight: a run taken up after the app
  was closed there starts at the door it went out of.
- **The morning** (`Game.waking`): written once the night has passed and before what it brings to the door is settled.
  A run taken up at that point goes on with that morning, and the night and morning are rolled from the street's seed
  and the day (`MainActivity.dawn`), so they come out the same however often it is taken up. Each answer to the
  morning ends it.
- **The start screen** (`StartView`): with a save this build can read, CONTINUE (with the day, the section and who is
  left) and NEW RUN, which asks first. Without one, a tap starts a new run.
- **The end**: when nobody is left (`Game.runs` moves) the save is deleted; the run that starts in its place is
  written from its first safe point.
- **The file** (`SaveStore`): `run.json` in the app's private storage, written to `run.json.tmp`, forced to storage
  and renamed over the old one, so a write cut short leaves the last save whole.
- **The format** (`engine/.../Save.kt`): one JSON object with a version (`"v"`) and a section for each part of the
  run: the day and section, the party (every stat, wound, bite, lost limb, alignment and approval), the bag and
  stash, the camp, supplies, cameras, the journal, the street (its seed, then what has been done to the houses and
  rooms), every household with its ties, the deeds and warning signs, trails, the outlook, the morning log, and the
  state of the dice the street is rolled with. Whatever a save lacks reads as in a new game and unknown members are
  passed over; a string that is not a save, or comes from a later version, is reported unusable and never throws.
  To add a field: write it in `Save.write` (or the `save()` of the class that keeps it private) and read it back with
  a default in `Save.read` (or that class's `load()`). The version goes up only when an old field changes meaning.
- **Not kept**: the trip under way (the walk, the house being visited and its clock, a fight), the room of the base
  being looked at (a run taken up opens in the living room), and the cards already read (`Tutorial` keeps those in
  its preferences across runs).

## Walking out, who leads, the stash screen and fixtures

- **Walking out** (`FeedView.walkOut`): before a room changes, the figure on show walks to the way out it takes, a
  little quicker than a stroll, for at most 0.7 s; a tap gets it there at once, and a walk that has hung on for 1.5 s
  stops holding taps. At the base the way out is the exit named for the room it leads to in `rooms/world.json` (Back
  uses `Walkthrough.behind`), and the figure comes into the next room at the exit named for the room it came from and
  takes a few steps in (`STEP_IN`, 1.3 m); a doorway with no exit drawn in the room changes at once. In a house every
  room has one door, so the arrows and Leave walk to it and the next room is entered at its door; walking into
  something on the way drops the walk and the fight or meeting goes ahead as before. GO on the loadout shows the base
  and walks whoever leads to the living room's hall, the way to the front door (from another room, to the doorway on
  the way to the living room), then sets out.
- **Who leads**: on the loadout the first picked leads and a second goes along; with two picked, SWAP LEAD (top right)
  puts the second in front (`Game.lead`). Nobody at 0 health can be picked. The leader is the figure that walks out,
  explores, fights and stands in the base's rooms.
- **Stumps** (`Stumps` in `engine/.../Stump.kt`, `StumpPainter`): a party member with a lost hand or foot
  (`Player.lost`, always the left) is drawn without it in the base's rooms, in houses, out of the front door and in
  fights. The atlases are baked whole, so the engine follows the bake's own joint rule (`tools/bake_humans.py`) to
  where the wrist or ankle is in that frame and pose, for every heading and tilt, and says how the missing part lies:
  clear of the body, it is clipped out of the drawing (`clipOutPath`) and a pale dressing with a red spot is drawn on
  the end of the limb; in front of the body the dressing is drawn over it instead, since clipping would cut a hole in
  the body; behind the body nothing shows. The dressing takes the figure's tint. Head-and-shoulders portraits show
  neither hand nor foot and are left alone.
- **The stash screen** (`StashView`): the bag on the left, the stash on the right, a row a kind with how many. A tap
  moves one across (the thing in the hand last), ALL moves the lot or as much as fits; the bag's heading shows how full
  it is against what the leader can carry.
- **Things at the base that work** (`BaseUse`): their panels offer the real thing in place of the placeholder line.
  Kitchen range: Cook a meal. Kitchen food storage and laundry supply shelf: the stash screen. Bedroom bed: Sleep, Nap.
  Workshop workbench: Build. Office computer (the monitors): the cameras. They do what Camp > Work, Build, Sleep and
  Cameras do. The base's rooms have no medicine cabinet and no front door among their things, so Treat and setting out
  stay on the camp sheet and the map. The rest keep their placeholder actions.

## Factions and the road

Engine: `Factions.kt` (`Game.factions`), `Routes.kt` (`Game.roads`), `Doorstep.kt`. Camp > Journal > Factions shows
each standing, the word for it and what follows, and asks a friendly faction for help. None of the standing rules is a
roll; the random meetings on the road come only with `Game.extremes` on.

- **The four** (`Faction`): the Tally (the armed gang on the cameras, who send the scouts and raid; starts -25), the
  Row (households that keep their own doors; 0), the Carriers (lone traders with packs; 5), the Wardens (a drilled
  armed group that clears streets of the dead and of people; 0). Standing runs -100..100: hostile to -50, cold to
  -15, neutral to 24, friendly from 25, allied from 60.
- **What moves it**: only what somebody lived to tell. Deeds count with the Row (give or shelter +3, help +4, release
  +1, rob -5, degrade or capture -6, threaten or abandon -1); a killing counts once the street takes alarm at it: each
  night the Wardens lose 1 for every 3 points of fresh alarm and gain 1 for every 5 of the dead put down (2 at most). A
  deal with a household is +1 with the Row and the Carriers (+2 generous); with a faction's own it is +2 with them
  (+4). A fight won with a faction's own -10; a scout killed at the door -5; a toll paid +4; raiders paid off +8, let
  in +3; talk at a checkpoint that works +1.
- **Relations** (`Factions.REL`): any change spills over by a share. What pleases the Row costs half as much with the
  Tally and pleases the Carriers by half and the Wardens by a quarter; what pleases the Wardens costs half with the
  Tally and pleases the Row by a quarter; the Carriers' gains cost the Tally a quarter; the Tally's gains cost the Row and Wardens half and the Carriers a quarter.
- **Raids** (`Factions.raid`, in place of `Bands.raid` at the door and while away): a household with a grudge comes as
  before. Strangers come for the Tally, or for the Wardens once they are hostile (by turns, day about, when both are)
  a weapon step better armed. Friendly, the Tally turn back at the corner and say so. While the Wardens stand guard
  nobody gets in. A raid that was warned of finds the house ready: every raider's nerve is broken once more.
- **Warning and help**: with the base looked over and the Row or the Carriers friendly, word comes in the night that a
  raid is due. A friendly faction can be asked once in 4 days for 6 of their standing: the Tally call off whoever is
  casing the house, the Row leave two things to eat, a Carrier leaves something good and a true word about the
  streets, the Wardens put two at the gate for 3 nights.
- **Ground** (`Factions.ground`): beyond 150 map pixels of the base the map is in quarters, dealt by the seed to the
  Tally, the Row, the Wardens and nobody. The Carriers hold none.
- **The way** (asked after the loadout; `Roads.begin`): direct, the road as planned, a meeting half the time (by the
  road's luck). The back streets: half the dead, meetings 0.4 as often, and one more section of the day when wet,
  foggy, snowy or after dark, 25% otherwise. Through somebody's ground (the house's own or the nearest held):
  friendly, 0.4 of the dead, meetings 0.2 as often and nobody stops the party; otherwise a checkpoint and meetings 0.6
  as often.
- **A checkpoint**: pay 1 (hostile 2) of the food, ammunition and medicine in the bag, the least first; talk once
  (35%, 4 points a point of spirit over 5, half a point a point of standing, 10% to 90%; not when hostile); turn back
  (the trip is over and the section spent); or force it, a fight with 2 of theirs (3 when hostile). Won: -10 and alarm
  +4; run from, the trip is over.
- **Meetings** (40% a figure, 30% a stalled car, 30% a call for help). A figure is a carrier (45 in 100, a trade; gone
  if the Carriers are hostile), a lookout for whoever raids (30, who reports the party: `Bands.watched` and 2 more known
  of the base, unless they are friendly, when he gives a tip) or one of the dead. Waiting it out costs a section 40% of
  the time; going round, a 25% fall for 5 health with a sprain one time in five, and a lookout sees 30% of the time. A
  car searched is loud 30% of the time (a third of those the alarm, which draws the street as gunfire does) and brings 1
  or 2 of the dead first; there is something under the coat 65% of the time, a better find in a quarter of those. A
  call answered is bait 40% of the time when whoever raids is not friendly (a 10 health blow and two of theirs; won,
  -10 and alarm +4); otherwise the dead to put down and a man who gives what he has (`Deed.HELP`, reputation +2).
  Walking past is `Deed.ABANDON`. Shots in a fight with people on the road may be heard, and draw the street.
- **Out front** (`Doorstep`; "Talk to them" with a scout, a tail, the wounded or refugees): who are you, who sent you,
  what do you want. Scouts and tails sent by a faction lie; the wounded tell the truth; refugees answer by `Talk.motive`
  and what they would ask for can be handed out from the stash. The party's presence (a blade 1, a gun 2, one each for
  somebody along, Intimidate, a leader who reads people, standing with the sender no worse than neutral, two if
  friendly) against their nerve (a scout 3, a tail 2, one more for the Wardens): a point short and they answer
  straight, naming the faction (the next raid is then warned of); at it they can be told to go and report nothing.
  One tail in four (by the day) is a Carrier, who tells the truth. Each question warms the wounded and honest
  refugees 10, up to 30.
- **Overstaying** (`HouseClock.LATE`): 12 ticks past the house's limit the trip costs one more section of the day.
  That, the back streets' delay and a long wait are each told and spent on coming home (`Roads.settle`).

## Raids at the door and the road in pictures

Both are staging only: what happens is settled by `Raids` and `Roads` exactly as before, and a tap anywhere skips a
scene to its end.

- **Raids at the door** (`RaidScene`, played on a `FeedView` of its own with the figures put down and walked by hand,
  `FeedView.cast`). Before the choice the raiders are seen on the driveway camera (CAM 04, or CAM 05 or 03 when it is
  out) coming up the drive from the street, one figure for each adult of the household, in their own people and looks.
  After it, in the base's rooms: **Fight** has them come in at the front door (the living room's hall) at the party
  standing ready, and then the fight as before. **Hide** sends the party to the room furthest from the front door
  (`World.hops`; of rooms as far, the one with the most floor: the master bath), then the raiders come in and go
  through the rooms on the way; unfound (`Raids.Result.found`) they turn back and leave the way they came, found they
  walk in on the party. **Surrender** and **Pay off** have them come in past the party standing aside, go to the
  kitchen stores and leave with sacks over their shoulders (drawn in code; none when nothing was taken). Each picture
  is held 2 to 5 seconds with a line along the bottom. The outcome is applied when the choice is made; a run left
  during a scene is not written then, so taken up again it comes back to the same raid with the same dice.
- **The road** (`RoadScene`): a meeting on the walk (a figure ahead, a stalled car, a call for help, a checkpoint) puts
  a street view behind its choice, from `StreetViews` (the drafts in `assets/streets`, for the section of the day). A
  checkpoint (bloodied when the faction is hostile), a call for help, or a figure with the dead thick on the street
  gets a turned-over street, the worst a bloodied one; otherwise a clean one. Which street follows from the house and
  the stop. Whoever leads stands small in the foreground with their back to us, whoever goes along a step behind, on
  the plates' ground rule: eye line at 0.457 of the height, a ground point Z m ahead and X m aside at
  x = W/2 + 0.85·W·X/Z, y = eye + 0.85·W·2.0/Z in the 1448x1086 plate, a body 1.75 m tall (they stand at Z 7 and 7.8).
  The season's tint, rain, snow, lying snow, cold and fog go over it as over the cameras (`RainFx`). It goes once the
  meeting is settled and nothing more is asked over it.

## Loot and what the base gets from it

`Loot.kt`, `Gear.kt` and `Holdings.kt` (engine). Nothing spoils and nothing wears out.

**What is where** (`Loot.place`: the furniture's name first, then the room it is in; weights in brackets).

| Place | What it holds |
|---|---|
| Fridges, freezers, pantries, ovens, coolers, shopping | tinned food (6), dried food (5), bottled water (4), batteries (1) |
| Kitchen drawers and cupboards | tinned (6), dried (4), water (4), knife (2), matches (2), painkillers, batteries, duct tape (1 each) |
| Bathrooms (cabinets, vanities, linen) | painkillers (5), bandages (5), antiseptic (4), razor (2), green herb (2), first aid kit (1) |
| Nightstands and bedroom drawers | painkillers, batteries (3), flashlight, books, handgun bullets (2), handgun, cash box, lockpick, bandages (1) |
| Closets, wardrobes, dressers, bags | warm clothes (5), batteries, dried food, green herb (2), bandages, cash box, shotgun shells, handgun bullets, baseball bat (1) |
| Kids' rooms | batteries, warm clothes (3), books, dried food, bandages (2), flashlight, painkillers, bat, radio (1) |
| Living rooms (cabinets, boxes, TV stands, records, books) | batteries, books (4), radio, matches (2), binoculars, flashlight, tin, painkillers, lockpick, warm clothes, road map (1) |
| Garages (shelves, bins, boxes) | spare parts, nails and boards (4), duct tape (3), fuel, rope, batteries (2), crowbar, axe, machete, tool kit, tin, generator part, lantern (1) |
| Tool chests, workbenches, sheds | spare parts (4), duct tape (3), tool kit, nails and boards, crowbar, multitool, batteries (2), drill, lockpick, generator part (1) |
| Cars, vans, trucks, glove boxes | fuel (4), road map, tyre iron (3), water (2), flashlight, batteries, dried food, handgun bullets, first aid kit, handgun (1) |
| Back yards | rope (3), fuel, boards, water, matches (2), axe, machete, tin, tape, lantern, batteries, spare parts (1) |
| Anything else | herb, tin, batteries, painkillers (2), dried food, bandages, matches, tape, books, lockpick, handgun bullets (1) |
| Gun cabinet | a handgun (4), pump shotgun (3) or hunting rifle (3), one or two boxes for it, and 30% a box of handgun bullets besides |

**How much.** Untouched: empty 15%, one thing 55%, two 23%, three 7%. Turned over: empty 45%, otherwise one, or two 15% of
the time. Bloodstained: empty 30%, one 45%, two 20%, three 5%. Each thing found is, instead, a **rare find**
(`Loot.rare`: handgun 3, pump shotgun 1, hunting rifle 1, a full box of shells 3, handgun bullets 3, rifle rounds 2, first aid
kit 3, first aid spray 2, generator part 2, tool kit 2, binoculars 1) 5% of the time untouched, 8% in a turned-over room
(what the looters missed) and 15% in a bloodstained one (what its dead were carrying), only of what fits the place
(`Loot.rareAt`: no guns in a kitchen or bathroom, generator parts and tool kits where tools are kept). A lock picked adds one
rare find; objectives, the flare and a bag on the road pay from the same list (`Loot.bonus`). 15% of houses with a closet or
cupboard in a bedroom, the living room or the garage keep a **gun cabinet** there (`Loot.cabinetIn`): always locked, full
whatever state the house is in (nobody got into it), forced only with a pry tool. On a street of 38 houses that comes to
about 580 things in 560 searches, a quarter of them empty, with about 10 guns and 40 boxes of rounds.

**New things** (`Gear`, plain names): Handgun, Pump Shotgun, Hunting Rifle, Rifle Rounds, Crowbar (12), Machete (14), Axe (15),
Tyre Iron (11), Baseball Bat (8), Bottled Water (food, 2 portions), Bandages (heal 25), Razor, Matches, Fuel Can, Generator
Part, Tool Kit, Duct Tape (part), Rope, Nails and Boards (part), Spare Parts (part), Warm Clothes, Cash Box (worth 8 in trade),
Books, Radio, Binoculars, Road Map. Each has a picture of its own, `assets/items/<id>.png` (the handgun shows `browning_hp`),
drawn by `tools/draw_item_icons.py` in the style of the imported set: 40x30, transparent, lit from the top left, edges
darkened toward the set's navy fringe. `python3 tools/draw_item_icons.py` rewrites them; `--sheet out.png` instead writes a
review sheet of all of them at 1x and 4x beside six of the imported icons.

**The base's numbers** (`BaseStat`, `Holdings`). Every thing kept in the stash adds to one or more of them (`Holdings.adds`);
what is in the bag counts for nothing at the base. What is built adds too (`Holdings.fitted`), and the readout shows the two
together (`Holdings.of`); each rule reads the stash's part, since what is built has rules of its own already.

| Stat | Fed by (each kept) | Built | What it changes |
|---|---|---|---|
| DEF defence | handgun 2, shotgun 3, rifle 3, other guns 2, any other weapon 1, each box of rounds 1, nails and boards 1 | 2 a sound barricade level | every 4 points: +1 defender when raided while out (`Raids.defence`, 3 at most) and raids 5% less likely (`Game.raidEase`, down to 0.7) |
| FOOD | each food item 2 (its portions) | (the opened item's portions) | what the household eats, a portion a person a night (`Supplies.supper`) |
| MED medicine | first aid kit 3, first aid spray 2, bandages, antiseptic, painkillers 1 | 2 an infirmary level | every 3 points: a night's rest heals 2 more (`Game.newDay`, 10 at most) |
| PWR power | generator part 3, fuel can 2, batteries, lantern, matches 1 | | 2 ticks a point back in the flashlight overnight (`Supplies.charge`) |
| TLS tools | tool kit 3, power drill 2, multitool, crowbar, axe, duct tape, rope, manhole opener 1 | 2 a workshop level | a part off every build at 3, two at 6, never under one (`Camp.cost`); scavengers 5% likelier a point (20% at most) |
| CMF comfort | books, radio, warm clothes, razor 1 | | morale settles 1 higher a point (`Supplies.night`, 6 at most) |
| WCH watch | binoculars 2, radio, road map, camera unit 1 | 1 an optics or scanner level | somebody outside nobody was watching for reaches the morning log 50% + 10 points a point (90% at most) |

The base screen's chips show DEF, MED, PWR, TLS, CMF and WCH beside the food and the rest; the stash screen shows what one
of each kind adds beside its name ("DEF+2") and the totals along the bottom; CHECK on the status screen says it too.

## Street views in the game

`StreetPicture` (app) draws the street views of `assets/streets` wherever one is shown (a placed camera's feed, the road
behind a meeting), following `assets/streets/README.txt`. `StreetViews.asset` still picks the street from the house and
its state; everything else is read from the game, never rolled for the picture.

- **Time and weather**: the morning and day pictures in the morning and afternoon, the evening plate at night and the
  midnight plate at midnight; rain, fog or falling snow turn morning and day to the overcast picture. Rain, falling
  snow, cold, fog and the season's tint still go over it at run time (`RainFx`), and in fog after dark each street
  lamp (`lamps` in the plate's json) gets a warm halo over the fog.
- **The place it stands for**: a placed camera stands for its house; a road meeting stands for the house whose door is
  within 40 m (`Cameras.RANGE`) of the point of the route it happens at, and for nowhere otherwise. The plate's house
  boxes are gathered into house fronts (boxes that touch are one house); the front nearest the middle is that house and
  the others are its neighbours, nearest first (`StreetFacts.of`).
- **Lights at midnight**: a front is lit (the light layer, clipped to its boxes) only when `Cameras.window` says so for
  that house: somebody lives there and the 6% lit-window roll (`LIT`) came up this section, never in fog. A lit house
  seen from the street is rare.
- **The open door**: `street_19` and `street_r05` are the same street but for the middle house's front door. The open
  one is shown on days the door stands open (`Cameras.ajar`): never at an empty house, always while people come and go
  (`Cameras.comings`, the placed camera's "people come and go at the door"), and on about half the days (`AJAR` 0.5,
  rolled once a day) at any other lived-in house. A door open one day and shut the next means somebody is inside
  (`StreetPicture.SWAPS`; more pairs can go there).
- **Lying snow**: with `Outlook.cover` a dusting or covered, the plate's snow mask goes over it (the shovelled one when
  somebody lives in the house), in the ramp of the picture shown; at midnight the plate is brightened 1.22x under it
  and each lamp's pool lies on the snow. The base's own cameras keep the old white wash (`RainFx.lying`).
- **Footprints**: pressed into the mask's snow in the slush colour, on the plates' ground rule (0.70 m stride, a sole
  and a heel), fresh, a few hours old or nearly gone. At the door of the house the picture stands for, as
  `Cameras.prints` reads it: untouched snow when nobody lives there, prints going in when somebody went in and stayed,
  in (hours old) and out (fresh) when people come and go. Fresh prints along the sidewalk while armed people are on
  that street, and on the road the party's own prints up to where they stand.
- **Memory**: only the files of the plate on show are held (the picture RGB_565, the light layer and the snow mask
  ARGB_8888, the footprints as one small layer at the mask's size); they are recycled when another plate is shown.

## Portraits

Leon and the five who can join (Jill, Ben, Claire, Brad, Vera) each have a head-and-shoulders portrait in
`assets/portraits/<growth id>.webp` (lossless, 216 px square, three screen pixels to one art pixel). They are made by
`tools/make_portraits.py` from each one's own standing frame facing the lens in `humans/<id>_low.png`: the head and
shoulders cut out, worked at twice the sprite's size, put back onto the sprite's own colours, the face's skin repainted
in four tones lit from frame-right with eyes, brows, nose and mouth placed by hand (the sprite's face is about ten
pixels across), a one-pixel dark outline, a thin amber rim on the lit side and a dithered slate vignette behind. Run it
with `--sheet OUT.png` for a review sheet of all six beside their sprites. Wounds and lost limbs do not show on them.
`Portraits.kt` loads them; they are shown when a recruit is met (at the corner of the meeting's sheet), in a talk with
one of the party, on the People cards, on the loadout and on the status screen. Anybody without a portrait (strangers,
households) still gets a face cut from their sprite.

## Rendering screens without a device

`app/src/test/java/com/logie/brink/ScreensTest.kt` draws the main screens on the JVM with
[Paparazzi](https://github.com/cashapp/paparazzi) (Android's layoutlib, no emulator) and writes them full size
(2400x1080, a landscape phone) as PNGs: the title screen with and without a save, the base alone and with company, the
camp sheet, the cameras in rain, snow and fog, a placed camera in snow and at midnight, the road, a house room at night,
the stash, People, trade, the loadout, a tutorial card and a fight. Each is built from a real `Game` the way
`MainActivity` builds it, and drawn a few frames on a stepped clock.

```
./gradlew :app:testDebugUnitTest --tests '*ScreensTest*'                       # into app/build/screens
BRINK_SCREENS=/some/dir ./gradlew :app:testDebugUnitTest --tests '*ScreensTest*' # or anywhere else
```

It needs the Android SDK (platform 35) in `local.properties` or `ANDROID_HOME`; once Gradle has the dependencies it
runs offline (`--offline`); add `--rerun` to draw them again when nothing has changed. Nothing is compared against
golden images.

## Playing it through without a device

`app/src/test/java/com/logie/brink/PlayThroughTest.kt` launches the real `MainActivity` under
[Robolectric](https://robolectric.org) (SDK 34, so JDK 17 will do) and plays it with touches and the Back key: a new
run, a tap on the floor to walk Leon, STATUS and the character sheet, the camp sheet and its entries (People, Help,
Cameras, Jobs, Journal), the monitors, the stash from its shelf, the loadout, a trip to the nearest house (the road,
whatever is met on it, any fight, something taken from the house, home again), a night's sleep, a rotation, the
activity recreated and the save taken up, and Back from each of those screens. Every frame is drawn and the main
looper's clock stepped, so the views that move on in `onDraw` do; a fight is fought by stopping each swing in the zone.
Buttons are found through the views' own rectangles. An exception, a screen that does not come up or one that never
gives way fails it. The game rolls its dice unseeded, so each run meets a different road.

```
./gradlew :app:testDebugUnitTest --tests '*PlayThroughTest*'
```

CI runs both with the rest of `:app:testDebugUnitTest`. Robolectric fetches its Android jar from Maven Central the
first time.

## Controls

- Tap the left or right 10% of the screen: previous / next camera. The lamps along the
  bottom show which camera is up and blink red where something is moving.
- In the base's rooms and in a house: tap the floor and whoever leads walks there. Tap a thing's dot and they walk to it,
  then its panel opens; a tap on the floor on the way cancels that. In the base, tap a doorway in the picture to walk
  through it into the next room (the edge arrows and Back still work); the others at home keep moving about on their own.
- Press and hold in the middle: toggle the layer overlay (green = visible walkable ground,
  magenta/blue cut-outs, yellow base lines, red horizon). While it is on, tapping the ground walks a
  test zombie there.

The feed is 4:3 and fills the screen, letterboxing on other aspect ratios.
`assets/music/abandoned_streets.mp3` loops while the app is in the foreground.

## Builds

`.github/workflows/brink-apk.yml` runs the engine tests and builds a debug APK on every
push that touches `Brink/`. The APK is attached to the run as the `brink-apk` artifact and
published to the rolling `brink-latest` pre-release. Builds are signed with
`app/debug.keystore`, so each one installs over the last.

The app updates itself from that release (`Updater.kt`). Each CI build takes the workflow run
number as its `versionCode` and publishes it as `version.txt` next to the APK. On launch the app
reads `version.txt`; when it is higher than the installed build it downloads `brink.apk` in the
background and hands it to the system package installer, which shows the standard "Do you want to
update this app?" dialog. The first time, Android also asks to allow installs from Brink. The check
runs once per app start and does nothing when offline.

## Layout

```
tools/scenes.py         hand-authored scene data (edit this)
tools/ground.py         shared ground-plane calibration of the front feeds
tools/build_scenes.py   -> app/src/main/assets/feeds/world.json (+ GrabCut edge snapping)
tools/mdl.py            ASCII NWN .mdl reader, animation, software renderer
tools/render_models.py  contact sheet of models
tools/map_houses.py     finds the roofs on the neighbourhood map -> map/houses.json, and a walking-cost grid -> map/nav.json
tools/rooms.py          hand-authored room data (walk polygons, windows, lamps)
tools/build_rooms.py    -> app/src/main/assets/rooms/world.json
tools/room_plates/      clean evening room renders, the source for grade_rooms.py
tools/grade_rooms.py    -> rooms/<id>.webp and _morning|day|night|nightlight.webp (gritty grade)
tools/bake_humans.py    -> app/src/main/assets/humans/*.png (rigid-part walk for the Leon OBJ)
tools/bake_zombies.py   -> app/src/main/assets/zombies/*.png sprite atlases
tools/draw_item_icons.py -> app/src/main/assets/items/<id>.png for the everyday loot (Gear)
tools/preview_feeds.py  composites zombies into the plates with the app's exact rules
engine/                 pure-Kotlin scene, nav grid, simulation (unit-tested on the JVM)
app/                    Android app: FeedView does the compositing and monitor UI;
                        assets/feeds holds the plates + world.json, assets/zombies the atlases
preview/                rendered checks
```

## Commands

```
pip install opencv-python-headless pillow numpy scipy
python3 tools/build_scenes.py --map /tmp/front.png      # rebuild world.json, write a top-down map
python3 tools/bake_zombies.py <dir with unpacked .mdl/.tga>   # rebuild atlases
python3 tools/preview_feeds.py preview                  # composite check
./gradlew :engine:test                                  # engine tests (no Android SDK needed)
./gradlew :app:assembleDebug                            # APK (needs the Android SDK, API 35)
```

## Sprite atlases

One PNG per model and lens pitch (`low` 6°, `mid` 28°, `high` 55°): 8 rows of headings in
45° steps (row 0 walks toward the lens, row 2 frame-right, row 4 away) × 9 columns (8 walk
frames + 1 standing). `zombies.json` holds frame size, foot anchor, body height in pixels
per pitch and each model's walk-cycle length.

## Known limits

- The front calibration is fitted from a handful of hand-picked landmarks; residuals are
  up to a few tens of pixels, so a zombie can sit slightly off between two feeds,
  most visibly near frame edges.
- An actor counts as visible in a front feed when its feet land on (or within 30 px of)
  that plate's walkable polygons; occlusion by buildings between lens and actor relies on
  those polygons, with no separate line-of-sight test.
- Skinned models (f_03–f_06, f_10) deform with plain linear blending from the stored pose;
  their dresses stretch during the stride.

## House room art

`assets/house_rooms/` holds painted views for rooms in generated houses (for exploring them). `RoomArtCatalog` lists
the looks per room kind and `assign(plan, seed)` gives each room of a house one, with no repeats inside a house until
it runs out. Kids' bedrooms have 42 looks: 18 tidy, 12 ransacked (drawers pulled out, toys and clothes on the floor)
and 12 bloodstained. Living rooms (family rooms share them) have 42: 24 tidy, 12 ransacked and 6 bloodstained. Master bedrooms (adult bedrooms and guest rooms share them) have 42: 24 tidy, 12 ransacked and 6 bloodstained, with dots on dressers, nightstands, closets, hampers, bed drawers and suitcases. Kitchens have 42 looks: 24 tidy, 12 ransacked and 6 bloodstained, with dots on fridges, ovens, cabinets, drawers and pantries. Garages have 42 looks: 24 tidy, 12 ransacked and 6 bloodstained, with dots on shelves, workbenches, tool chests, freezers, bins and the cars parked in them. Backyards have 42 looks: 24 tidy, 12 ransacked and 6 bloodstained. The backyard is not in the floor plan: `HouseVisit.of` adds one to every house as room id `HouseVisit.YARD`, tidy in a tidy house, ransacked in a ransacked one, and bloodstained or ransacked (even odds) in a bloodstained one. Bathrooms (ensuites share them) have 42 too: 24 tidy, 12 ransacked and 6 bloodstained,
with dots on open medicine cabinets, drawers, open closets, open cabinets and linen shelves. `assign(plan, seed, ransacked, bloody)` gives the ransacked and bloody looks to the rooms in those
sets; a room in both counts as bloody.
A house is one state throughout: `HouseVisit.states` rolls once per house (6% bloodstained, 20% ransacked, otherwise tidy). Tidy and ransacked houses are that throughout; in a bloodstained house about half the rooms show blood (one at least), the rest are ransacked, and sometimes one is left tidy.

Every look is walkable and searchable. `tools/house_rooms.py` holds, per plate, the floor polygons, the dots on closets
and drawers, the spot inside the door and one object of known height (a door, or the back wall). `tools/build_house_rooms.py`
fits each plate's camera from its straight lines, sets its height from that object and writes `house_rooms/world.json`
(the same format as the base rooms: cameras, floor grids, a `door` exit each) and `house_rooms/dots.json`
(`--check DIR` writes contact sheets with the floor, dots and 1.75 m figures drawn in).

Arriving at a house on a trip now goes inside: `HouseVisit.of` lists the house's rooms that have art (each room is
bloody 15% of the time and ransacked 30%, fixed by the neighbourhood seed), `HouseView` shows one at a time over a
`FeedView` of the `house_rooms` set, with a dot per closet or drawer (Search is a placeholder), arrows to the other
rooms and Leave. A tap on the floor walks the player there. Houses with no room that has art go straight back to the base.

## Objectives, the journal, noise, locks and the road

- **Objectives** (`Quest`, `Neighborhood.quest`): about six houses in ten have one, shown on the map's house card and
  under the room name: clear the house, find the keepsake (hidden in one of its searchable things), or bring the
  household in. Once inside, a job that cannot be done there (nobody to bring in, nothing to put down) becomes a
  keepsake. Done, it pays reputation, experience and something good left in the stash.
- **Journal** (`Record`, `Feat`, `Curios`; Camp > Journal): the tally (put down, searched, locks, perfect stops,
  households, objectives, days), the feats earned and the next ones, and the curios: six map pieces, three medals and
  two photographs, found at a 5% chance on the first look into a thing. A full set leaves its reward in the stash.
- **Noise** (`HouseVisit.noise`): searching, fighting, a snapped pick and above all a forced lock add to the bar under
  the room name; quiet drains it. Full, it brings one more of the dead into the room.
- **Locks** (`HouseVisit.locked`): about one thing in five is locked. A lockpick (now found in drawers and boxes) and
  a steady hand open it quietly, with one more good thing inside; a miss snaps the pick. Forcing it always works and is loud.
  A gun cabinet is always locked and cannot be kicked in: it takes the pick, or a crowbar, axe, tyre iron, tool kit or
  power drill in the bag to force it (`HouseVisit.forceable`), just as loudly.
- **The road** (`Road.event`): about one walk in four, a line on arrival: something found, a bad step, a wave from a window.
- The Status screen crosses out the bag slots whoever is out cannot fill.
