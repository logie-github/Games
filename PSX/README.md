# PSX

Android app `com.logie.psx`: a disc shelf in front of the SwanStation PS1 core (libretro), run through
[LibretroDroid](https://github.com/Swordfish90/LibretroDroid). Both are GPL, so this app is too.

## Use

Copy files to `/sdcard/PSX/` (the app creates the folders after you allow file access):

| Folder | Contents |
|---|---|
| `games/` | `.cue` + `.bin`, `.chd`, `.iso`, `.pbp`, or `.m3u` playlists for multi-disc games |
| `bios/` | A PS1 BIOS image such as `scph5501.bin` (not included) |
| `covers/` | Optional label art named like the disc file (`Game.png`) |
| `saves/` | Memory cards, written by the core |
| `states/` | Save states, `<game>.<slot>.state` |

Swipe through the discs, tap the centre one. It lifts out, moves to the console, drops onto the spindle,
the lid closes and the disc spins up while the core boots. The BIOS start-up logo plays.

In game, the menu button (top centre) or Back opens the pause menu:

- **Resolution** 1x, 2x, 3x, 4x, 6x, 8x (core option `swanstation_GPU_ResolutionScale`), applied live.
- **Speed** 1x, 2x, 3x, 4x, 8x (LibretroDroid `frameSpeed`, fast-forward only).
- **Save / load state** in slots 1 to 4. An `Auto` state is written when you eject or leave the app.
- **Touch pad** on or off. It starts off when a gamepad is connected.
- **Eject disc** returns to the shelf and ends the core process.

## Build

```
tools/fetch-cores.sh        # downloads the arm64 core into app/src/main/jniLibs
./gradlew :app:assembleDebug
```

CI (`.github/workflows/psx-apk.yml`) does both and uploads `psx.apk` as a workflow artifact.

## Not verified on a device

Written without a device or emulator at hand; it compiles, but check these first:

- Face button mapping (`PadView`: Cross = B, Circle = A, Square = Y, Triangle = X).
- That `swanstation_GPU_ResolutionScale` accepts plain digits as values.
- Pause via `GLRetroView.onPause()` with the hardware renderer.
