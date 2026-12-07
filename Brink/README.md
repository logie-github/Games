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
still line up. The corners fall off slightly and a vignette hides the gap.

The plates are the **evening** shots. `tools/grade_plates.py` bakes **morning**, **day** and
**night** copies (`camNN_*_morning|day|night.webp`) by replacing the sky with a gradient that
keeps the plate's clouds, then grading the rest. Night is an infrared camera image:
neutral grey, bright near the camera and fading with distance, a black sky, and lit windows blown out to white with a bloom.
At runtime night adds an IR lamp hot spot, heavier grain and an `IR` tag in the HUD, and
zombies are drawn grey to match (`TimeOfDay`). The app starts on evening. To pick the time
for debugging, hold in the middle of a feed to open the layer overlay, then tap MORNING,
DAY, EVENING or NIGHT at the bottom. The HUD clock follows the chosen time.

## Base menu

The app opens in the base (`BaseView`): the current room's name and one row per room that
can be entered from it, with **Back** in the bottom-left returning to the room the player
came from. Rooms and doorways live in `engine/.../House.kt`:

| Room | Enters |
|---|---|
| Living Room | Office, Spare, Kitchen, Game Room, Bedroom, Bathroom, Laundry |
| Office | Living Room, Spare, Bathroom (+ Security Cameras) |
| Spare | Living Room, Office, Bathroom |
| Kitchen | Living Room |
| Game Room | Living Room |
| Bedroom | Living Room, Master Bath, Laundry, Closet |
| Bathroom | Living Room, Office, Spare |
| Master Bath | Bedroom |
| Laundry | Living Room, Bedroom |
| Closet | Bedroom |

The camera monitor is opened from the Office; **Back** in its bottom-left (or the system
back gesture) returns to the base. The property keeps simulating while the monitor is
closed (up to 3 minutes of catch-up).

## Status screen

**STATUS** (top-right of the base menu) opens `StatusView`: player panel, a live condition
monitor (Fine / Caution / Danger from health, with a heartbeat trace that speeds up when
hurt), the equipped item, an 8-slot inventory, a message box and four tabs.

- **ITEM** — tap a slot to select it; USE, EQUIP / UNEQUIP, COMBINE and CHECK appear beside
  the grid. COMBINE then takes a second slot (flashlight + batteries, bandage + antiseptic).
  Tapping the equip panel puts the equipped item away.
- **MAP** — AREA: the overhead neighbourhood picture (`assets/map/neighborhood.jpg`) with the
  base lot outlined (`AreaMap` in `Game.kt`); HOUSE: schematic of the rooms and doorways
  with the current room highlighted.
- **FILE** — notes that can be read.
- **EXIT** — back to the base.

State (rooms, health, inventory, files) lives in `engine/.../Game.kt`.

## Controls

- Tap the left or right 10% of the screen: previous / next camera. The lamps along the
  bottom show which camera is up and blink red where something is moving.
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

## Layout

```
tools/scenes.py         hand-authored scene data (edit this)
tools/ground.py         shared ground-plane calibration of the front feeds
tools/build_scenes.py   -> app/src/main/assets/feeds/world.json (+ GrabCut edge snapping)
tools/mdl.py            ASCII NWN .mdl reader, animation, software renderer
tools/render_models.py  contact sheet of models
tools/bake_zombies.py   -> app/src/main/assets/zombies/*.png sprite atlases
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
