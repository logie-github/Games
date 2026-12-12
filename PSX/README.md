# PSX

Android app `com.logie.psx`: a disc shelf in front of DuckStation.

Emulation is DuckStation's Android frontend and native core from its last open-source revision
(`81da9be2`, June 2021, GPLv3), kept in the `duck` module. This app is GPLv3 as well (`duck/LICENSE`).

## Use

1. Install and open the app.
2. Tap **+ Files** and pick a PS1 BIOS (any 512 KiB image such as `scph5501.bin`) and games, or tap **Use roms/ps1** and put them in the phone's `roms/ps1` folder.
3. Swipe through the discs and tap the centre one.

A BIOS is required; DuckStation has no built-in replacement.

**Library:** `roms/ps1` is scanned at any depth. `.cue`, `.chd`, `.pbp`, `.ecm`, `.m3u`, `.img`, `.iso` and loose `.bin` files are listed. Track files named by a cue sheet are not listed separately.

**Shared folder:** tap **Use roms/ps1** once to grant file access. Every launch unpacks new zips next to themselves (`roms/ps1/FinalFantasy.zip` becomes `roms/ps1/FinalFantasy/`) and copies a `scph*.bin`/`*bios*` image found there into the app.

**Zips:** a `.zip` picked through **+ Files** or found in a picked folder is extracted into `roms/ps1/<zip name>/`. `.7z` and `.rar` are not supported.

**Multi-disc games:** files named `(Disc 1)`, `(Disc 2)`, `CD1`, `CD2` and so on become one shelf entry backed by a generated playlist. Switch discs with **Change Disc** in the pause menu.

**Pause menu** (Back, or the pause button): DuckStation's menu. Load State, Save State, Toggle Fast Forward, Change Disc, Touchscreen Controller Settings, Gestures, Reset, Exit Game. The gear opens DuckStation's settings: resolution scale (default here 4x, up to 16x), renderer (OpenGL, Vulkan, Software), emulation speed, and the rest.

**Gestures** (anywhere that is not a pad control): tap = Cross, hold = Circle, double tap = Square, tap then hold = Triangle, swipe = D-pad direction. **Gestures** in the pause menu changes each gesture's button or turns them off.

**Saves:** memory cards are in `memcards/`, save states in `savestates/` under the app's storage folder. Leaving a game writes a resume state, and the game continues from it on the next start.

## Build

```
tools/build-duckstation.sh   # clones DuckStation at the pinned revision, builds libduckstation-native.so, copies its data files
./gradlew :app:assembleDebug
```

The script needs the Android SDK with `ndk;21.4.7075529` and `cmake;3.10.2.4988404`.
`ABIS="arm64-v8a x86_64" tools/build-duckstation.sh` and `./gradlew :app:assembleDebug -Px86` add x86_64 for an Android emulator.

CI (`.github/workflows/psx-apk.yml`) does both and uploads `psx.apk` as a workflow artifact.

## Test status

Checked in an x86_64 Android 11 emulator with a hand-written test BIOS image: shelf, launch from the shelf, DuckStation start-up, CPU and GPU emulation, picture, pause menu, resume state.
The emulator's GLES translator does not draw DuckStation's attribute-less display pass, so the picture was checked with a test build that forces the GLES2 draw path.

Not checked: the arm64 build on a phone, booting a disc with a Sony BIOS, the Vulkan renderer (it crashed in the software-rendered emulator).
