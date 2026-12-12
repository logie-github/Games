#!/usr/bin/env bash
# Downloads the libretro PS1 cores (arm64) into app/src/main/jniLibs so Gradle packages them.
# Android only loads native libraries named lib*.so, hence the rename.
set -euo pipefail
cd "$(dirname "$0")/.."
tmp=$(mktemp -d)
# ABIS="arm64-v8a x86_64" also fetches emulator builds for testing.
for abi in ${ABIS:-arm64-v8a}; do
OUT=app/src/main/jniLibs/$abi
BASE=https://buildbot.libretro.com/nightly/android/latest/$abi
mkdir -p "$OUT"
for core in pcsx_rearmed swanstation; do
  curl -fsSL -o "$tmp/$core.zip" "$BASE/${core}_libretro_android.so.zip"
  unzip -qo "$tmp/$core.zip" -d "$tmp"
  mv "$tmp/${core}_libretro_android.so" "$OUT/lib${core}_libretro_android.so"
done
ls -la "$OUT"
done
rm -rf "$tmp"
