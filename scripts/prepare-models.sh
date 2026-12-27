#!/bin/bash
# アプリに同梱するモデルとライセンスを build/bundle/models にそろえる
# 使い方 scripts/prepare-models.sh [models の中のフォルダー名]（省略時は kanaria）
set -euo pipefail
cd "$(dirname "$0")/.."
MODEL=${1:-kanaria}
OUT=build/bundle/models
[ -f "models/$MODEL/model.json" ] || { echo "models/$MODEL/model.json がありません" >&2; exit 1; }

rm -rf build/bundle
mkdir -p "$OUT"
# ハードリンクにして、数百MBの複製を避ける
cp -Rl "models/$MODEL" "$OUT/asr"
cp -Rl models/diarization models/punctuation models/vad "$OUT/"
cp -Rl licenses "$OUT/licenses"
# Androidの初回起動で複製を照合するための一覧
(cd "$OUT" && find . -type f ! -name manifest.txt | LC_ALL=C sort | sed 's|^\./||' | tr '\n' '\0' | xargs -0 shasum -a 256) > build/bundle/manifest.txt
mv build/bundle/manifest.txt "$OUT/manifest.txt"
