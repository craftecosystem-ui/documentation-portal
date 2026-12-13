#!/usr/bin/env bash
set -euo pipefail
variant="${1:?nonMinifiedRelease or benchmarkRelease}"
analyzer="${ANDROID_HOME:-$ANDROID_SDK_ROOT}/cmdline-tools/latest/bin/apkanalyzer"
apk="$(find "app/build/outputs/apk/$variant" -name '*.apk' -print -quit)"
[ -n "$apk" ] || { echo "::error::No $variant APK was built."; exit 1; }
manifest="$RUNNER_TEMP/manifest-$variant.xml"
"$analyzer" manifest print "$apk" > "$manifest"
if ! grep -q 'PerfSignInReceiver' "$manifest"; then
  echo "::error::$apk does not declare the benchmark sign-in receiver, so the journeys cannot sign in."
  exit 1
fi
echo "$apk declares the benchmark sign-in receiver."
