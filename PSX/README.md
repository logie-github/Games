# PSX

Android app `com.logie.psx`: a disc shelf in front of the SwanStation PS1 core (libretro), run through
[LibretroDroid](https://github.com/Swordfish90/LibretroDroid). Both are GPL, so this app is too.

## Use

1. Install and open the app.
2. Tap **Add files** (or **+**) and pick your BIOS (`scph5501.bin` or similar; detected by its 512 KiB size) and your game. For `.cue` games pick the `.cue` and its `.bin` files together. `.chd`, `.iso`, `.pbp` and `.m3u` work as single picks.
3. Swipe through the discs and tap the centre one.

Files are copied into the app's own storage, so no permissions are needed. Memory cards and save states are stored there too.

Swipe through the discs, tap the centre one. It lifts out, moves to the console, drops onto the spindle,
the lid closes and the disc spins up while the core boots. The BIOS start-up logo plays.

**Folders:** **Add folder** imports every disc file under a folder at any depth, and skips files already imported, so a large library can be re-added cheaply.

**Foldables:** in a landscape window the picture fills the screen with the pad floating over it. In a portrait or near-square window (unfolded Z Fold inner display, cover screen) the 4:3 picture sits on top and the pad gets the area below. Half-folded with a horizontal hinge, the picture takes the upper half and the pad the lower half. Folding or unfolding mid-game does not restart the game. The window asks for 120 Hz.

**Shared folder:** tap **Use roms/ps1** once to grant file access. The app then uses the phone's own `roms/ps1` folder (created for you) alongside its private library. Drop zips, discs or a BIOS there: every launch (and every return to the app) unpacks new zips next to themselves, so `roms/ps1/FinalFantasy.zip` becomes `roms/ps1/FinalFantasy/`, and a `scph*.bin` BIOS is picked up automatically. Zips in the shared folder are left in place.

**Zips:** a `.zip` picked through **Add files** or found inside a picked folder is extracted into `roms/ps1/<zip name>/` (so `FinalFantasy.zip` becomes `roms/ps1/FinalFantasy/`), and all its discs group into one entry. Zips already in the library are unpacked on the next launch and then removed. Re-adding the same zip is skipped. `.7z` and `.rar` are not supported.

**Multi-disc games:** files named `(Disc 1)`, `(Disc 2)`, `CD1`, `CD2` and so on in the same folder become one shelf entry. Extra discs are hidden, and a playlist is generated for them. Switch discs from the pause menu's **Disc** row.

**Gestures** (anywhere that is not a pad control): tap = Cross, hold = Circle, double tap = Square, tap then hold = Triangle, swipe = D-pad direction. A lone tap fires about 0.2 s after release so a second tap can turn it into a double tap. Each gesture's button can be changed in the pause menu (L1, R1, L2, R2, Start and Select are available too), and gestures can be turned off there.

**BIOS:** optional with the default core, which falls back to a built-in replacement (some games need the real BIOS). The High-res core requires one.

**Emulator test:** `ABIS="arm64-v8a x86_64" tools/fetch-cores.sh` then `./gradlew :app:assembleDebug -Px86` builds an APK that also runs in an x86_64 Android emulator.

**Cores:** the default core is PCSX-ReARMed with the same settings Lemuroid uses (software renderer; Resolution 2x is its enhanced-resolution mode). The pause menu's **Core (next start)** row switches to SwanStation, whose hardware renderer goes to 8x but showed a black picture on a Z Fold in testing. With PCSX-ReARMed the memory card is saved as `saves/<game>.srm`.

In game, the menu button (top centre) or Back opens the pause menu:

- **Resolution** (default 4x) 1x, 2x, 3x, 4x, 6x, 8x (core option `swanstation_GPU_ResolutionScale`), applied live.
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
