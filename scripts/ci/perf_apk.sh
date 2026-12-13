#!/usr/bin/env bash
set -uo pipefail
apk="${1:?apk}"
report="${2:?report}"
analyzer="${ANDROID_HOME:-$ANDROID_SDK_ROOT}/cmdline-tools/latest/bin/apkanalyzer"
{
  echo "apk $(basename "$apk")"
  echo "apk_bytes $(stat -c%s "$apk")"
  "$analyzer" apk download-size "$apk" 2>/dev/null | sed 's/^/download_bytes /' || true
  unzip -lv "$apk" | awk 'NR>3 && $1 ~ /^[0-9]+$/ {split($8,p,"/"); top=p[1]; if (top=="lib") top="lib/" p[2]; raw[top]+=$1; comp[top]+=$3} END {for (k in raw) printf "part %s raw=%d stored=%d\n", k, raw[k], comp[k]}' | sort
  unzip -lv "$apk" | awk 'NR>3 && $8 ~ /^classes[0-9]*\.dex$/ {printf "dex %s raw=%d stored=%d\n", $8, $1, $3}'
  unzip -lv "$apk" | awk 'NR>3 && $8 ~ /^lib\// {printf "so %s raw=%d stored=%d\n", $8, $1, $3}' | sort -t= -k2 -n -r | sed -n '1,25p'
  unzip -l "$apk" | awk '$4 ~ /^assets\/dexopt\// {printf "profile %s bytes=%d\n", $4, $1}'
  "$analyzer" dex packages --defined-only "$apk" 2>/dev/null | awk '$1=="M" {m++} $1=="C" {c++} END {printf "defined_methods %d defined_classes %d\n", m, c}'
} > "$report" 2>&1
cat "$report"
