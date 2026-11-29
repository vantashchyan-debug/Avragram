#!/bin/bash
# Builds Stockfish 11 for Android (armeabi-v7a, arm64-v8a) as a PIE executable named libstockfish.so,
# so Android extracts it into nativeLibraryDir where the app may execute it.
set -e
NDK=${NDK:-$ANDROID_HOME/ndk/27.2.12479018}
TC=$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin
SRC=$(realpath "${1:?path to Stockfish sf_11 src}")
OUT=$(realpath -m "${2:-$(dirname "$0")/../../TMessagesProj/jniLibs}")
FILES="benchmark.cpp bitbase.cpp bitboard.cpp endgame.cpp evaluate.cpp main.cpp material.cpp misc.cpp movegen.cpp movepick.cpp pawns.cpp position.cpp psqt.cpp search.cpp thread.cpp timeman.cpp tt.cpp uci.cpp ucioption.cpp syzygy/tbprobe.cpp"
build() {
  abi=$1; cxx=$2; flags=$3
  mkdir -p "$OUT/$abi"
  (cd "$SRC" && "$TC/$cxx" -std=c++11 -O3 -DNDEBUG -fPIE -pie -flto $flags $FILES \
     -static-libstdc++ -lm -o "$OUT/$abi/libstockfish.so")
  "$TC/llvm-strip" "$OUT/$abi/libstockfish.so"
  ls -l "$OUT/$abi/libstockfish.so"
}
build armeabi-v7a armv7a-linux-androideabi21-clang++ "-mfpu=neon -mfloat-abi=softfp -mthumb"
build arm64-v8a aarch64-linux-android21-clang++ "-DIS_64BIT -DUSE_POPCNT"
