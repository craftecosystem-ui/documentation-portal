#!/usr/bin/env bash
set -uo pipefail
phase="${1:?generate or benchmark}"
cd "${GITHUB_WORKSPACE:?}/android" || exit 1
adb_bin="${ANDROID_HOME:-$ANDROID_SDK_ROOT}/platform-tools/adb"
adb() { timeout 60 "$adb_bin" "$@"; }
adb_for() {
  local seconds="$1"
  shift
  timeout "$seconds" "$adb_bin" "$@"
}
out="${PERF_OUT:?}"
token="${PERF_TOKEN:?}"
app="${APP_ID:?}"
tests="$app.baselineprofile"
device_out="/sdcard/Android/media/$tests/additional_test_output"
pulled="$out/device-$phase"
mkdir -p "$out" "$pulled"

case "$phase" in
  generate)
    variant=nonMinifiedRelease
    class="$tests.BaselineProfileGenerator"
    extra=()
    ;;
  benchmark)
    variant=benchmarkRelease
    class="$tests.AppBenchmarks"
    extra=(-e androidx.benchmark.suppressErrors "EMULATOR,LOW-BATTERY,UNLOCKED")
    ;;
  *)
    echo "::error::perf_profile.sh takes generate or benchmark, not $phase"
    exit 2
    ;;
esac

fail() {
  echo "::error::$phase: $1"
  echo "$phase: $1" >> "$out/failed.txt"
  adb logcat -d -v time > "$out/logcat-$phase.txt" 2>&1 || true
  exit 1
}

wait_for_boot() {
  local deadline=$((SECONDS + 300))
  local pm settings server now steady
  while :; do
    until [ "$(adb shell getprop sys.boot_completed 2> /dev/null | tr -d '\r')" = "1" ]; do
      [ "$SECONDS" -lt "$deadline" ] || { echo "::error::sys.boot_completed did not reach 1 within 5 minutes"; return 1; }
      sleep 2
    done
    while :; do
      pm="$(adb shell pm path android 2>&1 | tr -d '\r')" && settings="$(adb shell settings get global device_provisioned 2>&1 | tr -d '\r')" \
        && [[ "$pm" == package:* ]] && [[ "$settings" != *xception* ]] && [[ "$settings" != *rror* ]] && break
      [ "$SECONDS" -lt "$deadline" ] || { echo "::error::the package manager and the settings provider did not answer within 5 minutes of boot"; return 1; }
      sleep 2
    done
    server="$(adb shell pidof system_server 2> /dev/null | tr -d '\r')"
    steady=1
    for _ in 1 2 3 4 5 6 7 8 9 10; do
      sleep 2
      now="$(adb shell pidof system_server 2> /dev/null | tr -d '\r')"
      if [ -z "$server" ] || [ "$now" != "$server" ]; then
        steady=0
        break
      fi
    done
    if [ "$steady" = 1 ]; then
      echo "The emulator is booted: the package manager and the settings provider answer, and system_server ($server) stayed up for 20 seconds."
      return 0
    fi
    echo "system_server restarted after boot (${server:-none} then ${now:-none}); waiting for the device again."
    [ "$SECONDS" -lt "$deadline" ] || { echo "::error::system_server kept restarting for 5 minutes after boot"; return 1; }
  done
}

install_apk() {
  local apk="$1" attempt reply
  for attempt in 1 2; do
    reply="$(adb_for 600 install -r -t "$apk" 2>&1 | tr -d '\r')"
    if [[ "$reply" == *Success* ]]; then
      echo "Installed $(basename "$apk")."
      return 0
    fi
    echo "Installing $(basename "$apk") failed (attempt $attempt): $(tail -n 3 <<< "$reply")"
    wait_for_boot || return 1
  done
  return 1
}

app_apk="$(find "app/build/outputs/apk/$variant" -name '*.apk' -print -quit 2> /dev/null)"
test_apk="$(find "baselineprofile/build/outputs/apk/$variant" -name '*.apk' -print -quit 2> /dev/null)"
[ -n "$app_apk" ] && [ -n "$test_apk" ] || fail "the $variant app and test APKs were not built"

wait_for_boot || fail "the emulator did not finish booting"
adb shell settings put global hide_error_dialogs 1 || true
adb logcat -G 16M || true
adb reverse tcp:8000 tcp:8000 || fail "adb reverse for the API failed"
adb reverse tcp:9000 tcp:9000 || fail "adb reverse for the bucket failed"
{
  adb shell getprop ro.build.version.sdk
  adb shell getprop ro.product.cpu.abilist
} > "$out/device-$phase.txt" 2>&1
adb logcat -c || true

install_apk "$app_apk" || fail "could not install $(basename "$app_apk")"
install_apk "$test_apk" || fail "could not install $(basename "$test_apk")"
adb shell rm -rf "$device_out" > /dev/null 2>&1 || true

report="$out/instrument-$phase.txt"
adb_for 5400 shell am instrument -w -r \
  -e class "$class" \
  -e perfToken "$token" \
  -e additionalTestOutputDir "$device_out" \
  "${extra[@]}" \
  "$tests/androidx.test.runner.AndroidJUnitRunner" > "$report" 2>&1
code=$?
adb_for 300 pull "$device_out/." "$pulled/" > /dev/null 2>&1 || echo "Nothing could be pulled from $device_out."
adb logcat -d -v time > "$out/logcat-$phase.txt" 2>&1 || true
[ "$code" -ne 124 ] || fail "the instrumentation did not finish within 90 minutes"

verdict="$(python3 - "$report" <<'PY'
import re
import sys

text = open(sys.argv[1], encoding="utf-8", errors="replace").read()
codes = re.findall(r"^INSTRUMENTATION_STATUS_CODE: (-?\d+)", text, re.M)
started = codes.count("1")
passed = codes.count("0")
failed = codes.count("-1") + codes.count("-2")
skipped = codes.count("-3") + codes.count("-4")
finished = "INSTRUMENTATION_CODE: -1" in text and "INSTRUMENTATION_FAILED" not in text and "Process crashed" not in text
ok = finished and started > 0 and passed == started and failed == 0 and skipped == 0
print(f"{'ok' if ok else 'bad'} started={started} passed={passed} failed={failed} skipped={skipped} finished={str(finished).lower()}")
PY
)"
echo "Instrumentation: $verdict"
if [[ "$verdict" != ok* ]]; then
  grep -E '^INSTRUMENTATION_STATUS: (test|stack)=|^INSTRUMENTATION_RESULT|^INSTRUMENTATION_CODE|^(OK|FAILURES|Tests run)' "$report" | sed -n '1,80p'
  fail "the instrumentation did not pass every test ($verdict)"
fi

if [ "$phase" = generate ]; then
  baseline=()
  startup=()
  while IFS= read -r -d '' file; do baseline+=("$file"); done < <(find "$pulled" -name '*-baseline-prof*.txt' -size +0 -print0)
  while IFS= read -r -d '' file; do startup+=("$file"); done < <(find "$pulled" -name '*-startup-prof*.txt' -size +0 -print0)
  [ "${#baseline[@]}" -gt 0 ] || fail "the generator wrote no baseline profile to $device_out"
  dest="app/src/release/generated/baselineProfiles"
  mkdir -p "$dest"
  LC_ALL=C sort -u "${baseline[@]}" "${startup[@]}" > "$dest/baseline-prof.txt"
  if [ "${#startup[@]}" -gt 0 ]; then
    LC_ALL=C sort -u "${startup[@]}" > "$dest/startup-prof.txt"
  fi
  mkdir -p "$out/profile/$dest"
  cp "$dest"/*.txt "$out/profile/$dest/"
  rules="$(wc -l < "$dest/baseline-prof.txt")"
  own="$(grep -c "L${app//.//}/" "$dest/baseline-prof.txt" || true)"
  [ "$own" -gt 0 ] || fail "the Baseline Profile has no rule for the app's own classes"
  echo "Baseline Profile: $rules rules, $own of them for the app's own classes, from ${#baseline[@]} file(s); startup profile from ${#startup[@]} file(s)."
else
  [ -n "$(find "$pulled" -name '*benchmarkData.json' -size +0 -print -quit)" ] || fail "the macrobenchmarks wrote no results to $device_out"
  echo "Macrobenchmark results: $(find "$pulled" -name '*benchmarkData.json' | tr '\n' ' ')"
fi
