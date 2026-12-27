#!/bin/bash
# 同梱するモデルと、テスト用の音声を取得する
set -euo pipefail
cd "$(dirname "$0")/.."
source scripts/lib.sh

while read -r sha dest url member; do
  case "$sha" in ''|'#'*) continue ;; esac
  fetch "$sha" "$dest" "$url" "$member"
done < scripts/models.txt

# JVNVは48kHzなので、アプリと同じ16kHzモノラルにする
if [ ! -f native/deps/audio/speech.wav ]; then
  afconvert -f WAVE -d LEI16@16000 -c 1 native/deps/audio/speech48k.wav native/deps/audio/speech.wav
fi
