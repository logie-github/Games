#!/usr/bin/env bash
# Builds DuckStation's native library (GPLv3, last open-source Android revision) and copies it,
# together with DuckStation's data files, into the duck module.
# Needs the Android SDK with "ndk;21.4.7075529" and "cmake;3.10.2.4988404".
set -euo pipefail
cd "$(dirname "$0")/.."
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:?set ANDROID_HOME}}"
NDK="$SDK/ndk/21.4.7075529"
CM="$SDK/cmake/3.10.2.4988404/bin"
REV=81da9be2d1040665ebfaf2db6d7fdb710a48a383
SRC="${DUCKSTATION_SRC:-build/duckstation}"
if [ ! -d "$SRC/.git" ]; then
  git clone --filter=blob:none --no-checkout https://github.com/stenzek/duckstation.git "$SRC"
fi
git -C "$SRC" checkout -q "$REV"
SRC="$(cd "$SRC" && pwd)"
STRIP="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip"
for abi in ${ABIS:-arm64-v8a}; do
  out="$PWD/build/duckstation-$abi"
  mkdir -p "$out"
  (cd "$out" && "$CM/cmake" -GNinja -DCMAKE_MAKE_PROGRAM="$CM/ninja" \
      -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
      -DANDROID_ABI="$abi" -DANDROID_PLATFORM=android-23 -DCMAKE_BUILD_TYPE=Release \
      -DCMAKE_SHARED_LINKER_FLAGS="-Wl,-z,max-page-size=16384" "$SRC" >/dev/null \
    && "$CM/ninja" duckstation-native)
  mkdir -p "duck/src/main/jniLibs/$abi"
  "$STRIP" --strip-unneeded -o "duck/src/main/jniLibs/$abi/libduckstation-native.so" "$out/bin/libduckstation-native.so"
done
rm -rf duck/src/main/assets && mkdir -p duck/src/main/assets
cp -r "$SRC/data/." duck/src/main/assets/
ls -la duck/src/main/jniLibs/*/
