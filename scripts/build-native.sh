#!/bin/bash
# sherpa-onnxを固定したコミットからビルドする
# 使い方 scripts/build-native.sh [host] [ios] [android]（省略時はすべて）
set -euo pipefail
cd "$(dirname "$0")/.."
ROOT=$PWD
source scripts/lib.sh

SHERPA_COMMIT=372085d359e260744843084ba9f5849a62ff96cb
ORT=1.32.0
ORT_URL=https://github.com/csukuangfj/onnxruntime-libs/releases/download/v$ORT
DEPS=$ROOT/native/deps
OUT=$ROOT/native/out
SRC=$DEPS/sherpa-onnx
JOBS=${JOBS:-8}
FLAGS=(
  -DCMAKE_BUILD_TYPE=Release
  -DSHERPA_ONNX_ENABLE_C_API=ON
  -DSHERPA_ONNX_ENABLE_SPEAKER_DIARIZATION=ON
  -DSHERPA_ONNX_ENABLE_BINARY=OFF
  -DSHERPA_ONNX_ENABLE_CHECK=OFF
  -DSHERPA_ONNX_ENABLE_JNI=OFF
  -DSHERPA_ONNX_ENABLE_PORTAUDIO=OFF
  -DSHERPA_ONNX_ENABLE_PYTHON=OFF
  -DSHERPA_ONNX_ENABLE_TESTS=OFF
  -DSHERPA_ONNX_ENABLE_TTS=OFF
  -DSHERPA_ONNX_ENABLE_WEBSOCKET=OFF
)

fetch_source() {
  if [ "$(git -C "$SRC" rev-parse HEAD 2>/dev/null)" != "$SHERPA_COMMIT" ]; then
    mkdir -p "$SRC"
    git -C "$SRC" init -q
    git -C "$SRC" fetch -q --depth 1 https://github.com/k2-fsa/sherpa-onnx.git "$SHERPA_COMMIT"
    git -C "$SRC" checkout -q FETCH_HEAD
  fi
  mkdir -p "$OUT/include"
  cp "$SRC/sherpa-onnx/c-api/c-api.h" "$OUT/include/sherpa-onnx-c-api.h"
}

# 句読点のモデルはonnxruntimeを直接呼ぶ
copy_headers() {
  mkdir -p "$OUT/include/onnxruntime"
  cp "$1"/*.h "$OUT/include/onnxruntime/"
}

# fetch_zip <sha256> <展開先> <ファイル名>
fetch_zip() {
  fetch "$1" "$DEPS/$3" "$ORT_URL/$3"
  # 途中で止まった展開を完成品と取り違えないよう、別名で展開してから置く
  if [ ! -d "$2" ]; then
    rm -rf "$2.part"
    unzip -q "$DEPS/$3" -d "$2.part"
    mv "$2.part" "$2"
  fi
}

build_host() {
  cmake -S "$SRC" -B "$DEPS/build/host" -DBUILD_SHARED_LIBS=ON "${FLAGS[@]}"
  cmake --build "$DEPS/build/host" -j "$JOBS" --target sherpa-onnx-c-api
  mkdir -p "$OUT/host"
  cp "$DEPS/build/host/lib/libsherpa-onnx-c-api.dylib" "$OUT/host/"
  find "$DEPS/build/host/_deps" -name 'libonnxruntime*.dylib' -exec cp {} "$OUT/host/" \;
  copy_headers "$DEPS/build/host/_deps/onnxruntime-src/include"
}

build_ios() {
  fetch_zip 2fd99488c8033955795fd5b8785cd7308486fdbff7ec304685e8fe2b83137172 "$DEPS/ort-ios-$ORT" "onnxruntime-ios-static-xcframework-$ORT.xcframework.zip"
  local spec platform slice name
  for spec in OS64:ios-arm64:ios-arm64 SIMULATORARM64:ios-arm64_x86_64-simulator:ios-sim; do
    IFS=: read -r platform slice name <<< "$spec"
    export SHERPA_ONNXRUNTIME_LIB_DIR=$DEPS/ort-ios-$ORT/onnxruntime.xcframework/$slice
    export SHERPA_ONNXRUNTIME_INCLUDE_DIR=$SHERPA_ONNXRUNTIME_LIB_DIR/onnxruntime.framework/Headers
    cmake -S "$SRC" -B "$DEPS/build/$name" -DCMAKE_TOOLCHAIN_FILE="$SRC/toolchains/ios.toolchain.cmake" \
      -DPLATFORM="$platform" -DENABLE_BITCODE=0 -DENABLE_ARC=1 -DENABLE_VISIBILITY=0 \
      -DDEPLOYMENT_TARGET=17.0 -DBUILD_SHARED_LIBS=OFF "${FLAGS[@]}"
    cmake --build "$DEPS/build/$name" -j "$JOBS"
    mkdir -p "$OUT/$name"
    libtool -static -o "$OUT/$name/libsherpa-onnx.a" "$DEPS/build/$name"/lib/*.a
    cp "$SHERPA_ONNXRUNTIME_LIB_DIR/onnxruntime.framework/onnxruntime" "$OUT/$name/libonnxruntime.a"
  done
  copy_headers "$SHERPA_ONNXRUNTIME_INCLUDE_DIR"
  unset SHERPA_ONNXRUNTIME_LIB_DIR SHERPA_ONNXRUNTIME_INCLUDE_DIR
}

build_android() {
  fetch_zip e251f0ef368717ddf1f12da0bd8b9e175edb07ec96eea7a6cbc21c3d29547989 "$DEPS/ort-android-$ORT" "onnxruntime-android-$ORT.zip"
  local ndk=${ANDROID_NDK:-$HOME/Library/Android/sdk/ndk/28.2.13676358} ort
  ort=$(dirname "$(find "$DEPS/ort-android-$ORT" -type d -name jni | head -1)")
  export SHERPA_ONNXRUNTIME_LIB_DIR=$ort/jni/arm64-v8a
  export SHERPA_ONNXRUNTIME_INCLUDE_DIR=$ort/headers
  cmake -S "$SRC" -B "$DEPS/build/android" -DCMAKE_TOOLCHAIN_FILE="$ndk/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-29 -DBUILD_SHARED_LIBS=ON "${FLAGS[@]}"
  cmake --build "$DEPS/build/android" -j "$JOBS" --target sherpa-onnx-c-api
  mkdir -p "$OUT/android/arm64-v8a"
  "$ndk/toolchains/llvm/prebuilt/darwin-x86_64/bin/llvm-strip" --strip-unneeded \
    -o "$OUT/android/arm64-v8a/libsherpa-onnx-c-api.so" "$DEPS/build/android/lib/libsherpa-onnx-c-api.so"
  cp "$SHERPA_ONNXRUNTIME_LIB_DIR/libonnxruntime.so" "$OUT/android/arm64-v8a/"
  copy_headers "$SHERPA_ONNXRUNTIME_INCLUDE_DIR"
  unset SHERPA_ONNXRUNTIME_LIB_DIR SHERPA_ONNXRUNTIME_INCLUDE_DIR
}

fetch_source
[ $# -gt 0 ] || set -- host ios android
for target in "$@"; do "build_$target"; done
