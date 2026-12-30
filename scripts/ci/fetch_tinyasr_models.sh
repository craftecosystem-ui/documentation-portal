#!/usr/bin/env bash
set -euo pipefail

if [ "$#" -lt 2 ]; then
  echo "usage: $0 OUT MODEL..." >&2
  exit 2
fi
out="$1"; shift
base="https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models"
declare -A PINS=(
  [hi-mr-ur.tzf]="31845582 e3e961db0dfb0fc7508b70015280a1e7aae97d5a458840ca08b7d475e59a94ed"
  [bn.tzf]="35834382 acf676cdf33b97072f83224a5af7af105f1a4d86d7e448b6a4afc5d387cba791"
  [gu-bn-pa-si-or-as.tzf]="38290793 5199fb8981ed019731d7baa1b078043607814b9c10ee76f0ef741a4583d9c83d"
  [ta-te-kn-ml.tzf]="38749394 650a602c38c3472f0edc7aed79419fa059dc1b8887dc2e49e2333503add04853"
  [en-es-it-pt.tzf]="32201841 7f2dcfcf16abd076769291aff538afa48ae08697c1ec69b90c7b9896f28b2e20"
  [silero_vad.onnx]="1936861 4f4fd094f7d05a852d037c5c190c91fd2c0b87047f4f788da63ad7322e7fbc13"
)
mkdir -p "$out"
for name in "$@"; do
  read -r size sha <<< "${PINS[$name]:?$name has no pin}"
  packed="$out/$name.gz"
  curl -fsSL --retry 4 --retry-delay 3 -o "$packed" "$base/$name.gz"
  test "$(stat -c%s "$packed")" = "$size"
  echo "$sha  $packed" | sha256sum -c --quiet -
  gunzip -kf "$packed"
  [ "${KEEP_PACKED:-0}" = 1 ] || rm "$packed"
  echo "$name: download $size bytes, on disk $(stat -c%s "$out/$name") bytes, SHA-256 $(sha256sum "$out/$name" | cut -d' ' -f1)"
done
