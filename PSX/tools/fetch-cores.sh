#!/usr/bin/env bash
# Downloads the libretro PS1 cores (arm64) into app/src/main/jniLibs so Gradle packages them.
# Android only loads native libraries named lib*.so, hence the rename.
set -euo pipefail
cd "$(dirname "$0")/.."
OUT=app/src/main/jniLibs/arm64-v8a
BASE=https://buildbot.libretro.com/nightly/android/latest/arm64-v8a
mkdir -p "$OUT"
tmp=$(mktemp -d)
for core in pcsx_rearmed swanstation; do
  curl -fsSL -o "$tmp/$core.zip" "$BASE/${core}_libretro_android.so.zip"
  unzip -qo "$tmp/$core.zip" -d "$tmp"
  mv "$tmp/${core}_libretro_android.so" "$OUT/lib${core}_libretro_android.so"
done
rm -rf "$tmp"
ls -la "$OUT"
