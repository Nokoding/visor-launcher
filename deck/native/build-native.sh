#!/usr/bin/env bash
# Builds libdeckair.so, the AirPlay receiver's native half. See README.md in this folder.
# Usage: build-native.sh <sdk_root> <out_so>          32 bit ARM, for the APK (also runs on 64 bit boxes)
#        build-native.sh host <out_so>                this machine, for tests (needs a JDK and gcc)
set -euo pipefail
N=$(cd "$(dirname "$0")" && pwd)
TARGET=$1
OUT=$2
OBJ=$(mktemp -d)
mkdir -p "$(dirname "$OUT")"
trap 'rm -rf "$OBJ"' EXIT

if [ "$TARGET" = host ]; then
  JAVA_INC=$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")/include
  CC=(gcc)
  CXX=(g++)
  EXTRA=(-I"$JAVA_INC" -I"$JAVA_INC/linux")
  STRIP=strip
  LIBS=(-lm -lpthread)
else
  NDK=${ANDROID_NDK_ROOT:-$(ls -d "$TARGET"/ndk/* 2>/dev/null | sort -V | tail -1)}
  [ -n "$NDK" ] || { echo "No NDK. Run: sdkmanager --sdk_root=$TARGET 'ndk;27.3.13750724'" >&2; exit 1; }
  BIN=$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin
  CC=("$BIN/armv7a-linux-androideabi28-clang")
  CXX=("$BIN/armv7a-linux-androideabi28-clang++")
  EXTRA=(-mthumb -mfpu=neon)
  STRIP=$BIN/llvm-strip
  LIBS=(-lm)   # pthread is part of Android's libc
fi

FLAGS=(-Os -fPIC -ffunction-sections -fdata-sections -fvisibility=hidden
  -DSTANDALONE -DNOHOLD -DTARGET_POSIX -D_LINUX -D_REENTRANT -D_GNU_SOURCE -D_FILE_OFFSET_BITS=64
  -DPLIST_210 -DPLIST_230 -DHAVE_STRNDUP '-DPACKAGE_VERSION="2.7.0"' -DLIBPLIST_STATIC
  '-DMBEDTLS_CONFIG_FILE="deck_mbedtls_config.h"' -DTARGET_RT_LITTLE_ENDIAN=1)
INC=(-I"$N/glue" -I"$N/uxplay/lib" -I"$N/libplist/include" -I"$N/libplist/src" -I"$N/libplist/libcnary/include"
  -I"$N/mbedtls/include" -I"$N/mbedtls/library" -I"$N/monocypher" -I"$N/alac")

obj() { mktemp "$OBJ/XXXXXXXX.o"; }
# vendored code: built as it is, without warnings
for f in "$N"/uxplay/lib/*.c "$N"/uxplay/lib/llhttp/*.c "$N"/uxplay/lib/playfair/*.c \
         "$N"/uxplay/lib/fairplay_v2/*.c "$N"/libplist/src/*.c "$N"/libplist/libcnary/*.c \
         "$N"/monocypher/*.c "$N"/alac/*.c; do
  "${CC[@]}" "${EXTRA[@]}" "${FLAGS[@]}" "${INC[@]}" -w -c "$f" -o "$(obj)"
done
# the ciphers run on every video packet, so they get -O2
for f in "$N"/mbedtls/library/*.c; do
  "${CC[@]}" "${EXTRA[@]}" "${FLAGS[@]}" "${INC[@]}" -O2 -w -c "$f" -o "$(obj)"
done
# Deck's own glue: warnings are errors
for f in "$N"/glue/*.c; do
  "${CC[@]}" "${EXTRA[@]}" "${FLAGS[@]}" "${INC[@]}" -Wall -Wextra -Werror -Wno-unused-parameter -c "$f" -o "$(obj)"
done
for f in "$N"/alac/ALACDecoder.cpp "$N"/glue/air_alac.cpp; do
  "${CXX[@]}" "${EXTRA[@]}" "${FLAGS[@]}" "${INC[@]}" -fno-exceptions -fno-rtti -w -c "$f" -o "$(obj)"
done
"${CC[@]}" -shared -o "$OUT" "$OBJ"/*.o -Wl,--gc-sections -Wl,--version-script="$N/exports.map" \
  -Wl,-z,defs "${LIBS[@]}"
"$STRIP" --strip-unneeded "$OUT"
