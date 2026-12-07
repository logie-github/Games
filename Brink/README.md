# Brink — camera watcher

Android app `com.logie.brink`. Six fixed security-camera feeds of one house; zombies wander
the property and are composited into the pre-rendered plates with depth-correct occlusion.

## How a feed is built

Same approach as the pre-rendered-background games of the late 1990s:

1. **Background** — the plate (`app/src/main/assets/feeds/camNN_*.png`) is drawn untouched.
2. **Walkable area** — polygons (minus holes) where feet may stand. Rasterised to a 6 px
   grid at load; A* plus string-pulling routes actors across it.
3. **Actors** — baked sprites, drawn far-to-near. Height is `r × distance(foot, horizon)`,
   so they shrink toward the horizon. The door camera is pitched steeply, so it also has a
   vertical vanishing point (`nadir`) and actors lean along it.
4. **Foreground** — each occluder is a cut-out of the plate plus a ground-contact line
   (`base`). After an actor is drawn, every occluder whose base lies nearer the lens than
   the actor's feet is repainted over it from the plate itself. Occluders marked `front`
   always cover.

Cameras are separate 2D spaces joined by exits (`LINKS` in `tools/scenes.py`); an actor that
walks into a linked exit reappears at the other end after a short unseen transit.

| Feed | Walkable | Foreground cut-outs |
|---|---|---|
| CAM 01 Front door | porch floor around the mat | planter |
| CAM 02 Side yard | grass strip, area behind the neighbour's corner | camera-side wall, fence/gate, AC + recycling bin, neighbour's house, shrubs |
| CAM 03 Porch | porch floor, walkway, driveway sliver, lawn, street | pillar, garage wall + downspout, right wall + downspout, hedge, utility box |
| CAM 04 Driveway | driveway, lawn, sidewalk, street | house wall, lantern, paper bag, SUV, utility box |
| CAM 05 Front yard | lawn, walkway, driveway, sidewalk, street | near wall, garage bump-out, hedge, bag, utility box, hydrant |
| CAM 06 Backyard | lawn and patio inside the fence | house wall, bins, grill, table, lounger |

## Controls

- Tap the left or right 10% of the screen: previous / next camera. The lamps along the
  bottom show which camera is up and blink red where something is moving.
- Press and hold in the middle: toggle the layer overlay (green walkable, magenta/blue
  cut-outs, yellow base lines, red horizon). While it is on, tapping the ground walks a
  test zombie there.

The feed is 4:3 and fills the screen, letterboxing on other aspect ratios.

## Builds

`.github/workflows/brink-apk.yml` runs the engine tests and builds a debug APK on every
push that touches `Brink/`. The APK is attached to the run as the `brink-apk` artifact and
published to the rolling `brink-latest` pre-release. Builds are signed with
`app/debug.keystore`, so each one installs over the last.

## Layout

```
tools/scenes.py         hand-authored scene data (edit this)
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
pip install opencv-python-headless pillow numpy
python3 tools/build_scenes.py --preview /tmp/overlays   # rebuild world.json, write overlays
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

- Feeds that overlap in the real layout (porch, driveway and front-yard cameras all see the
  lawn and street) are simulated as separate spaces, so an actor is visible in one of them
  at a time.
- Skinned models (f_03–f_06, f_10) deform with plain linear blending from the stored pose;
  their dresses stretch during the stride.
