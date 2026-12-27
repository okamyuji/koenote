#!/bin/bash
# ネイティブ層をMacでビルドしてテストする
set -euo pipefail
cd "$(dirname "$0")/.."
OUT=native/out
mkdir -p "$OUT/test"
clang++ -std=c++17 -O1 -g -Wall -Wextra -Werror -fsanitize=address,undefined \
  native/test/engine_test.cpp native/kn_engine.cpp -I"$OUT/include" -isystem "$OUT/include/onnxruntime" \
  -L"$OUT/host" -lsherpa-onnx-c-api -lonnxruntime -Wl,-rpath,"$PWD/$OUT/host" -o "$OUT/test/engine_test"
"$OUT/test/engine_test" "$PWD"
