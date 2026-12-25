#!/usr/bin/env bash
set -uo pipefail
device="${1:?phone or tablet}"
part="${2:-1}"
shards="${E2E_SHARDS:-1}"
app="${APP_ID:?}"
tests="$app.e2e"
apks="${E2E_APKS:?}"
account="${E2E_ACCOUNT:?}"
out="${E2E_OUT:?}/$device"
adb_bin="${ANDROID_HOME:-$ANDROID_SDK_ROOT}/platform-tools/adb"
adb() { timeout 120 "$adb_bin" "$@"; }
mkdir -p "$out"

stop() {
  echo "::error::$device: $1"
  echo "$1" > "$out/infrastructure.txt"
  exit 1
}

wait_for_boot() {
  local deadline=$((SECONDS + 600)) pm settings
  until [ "$(adb shell getprop sys.boot_completed 2> /dev/null | tr -d '\r')" = "1" ]; do
    [ "$SECONDS" -lt "$deadline" ] || return 1
    sleep 2
  done
  while :; do
    pm="$(adb shell pm path android 2>&1 | tr -d '\r')"
    settings="$(adb shell settings get global device_provisioned 2>&1 | tr -d '\r')"
    [[ "$pm" == package:* && "$settings" != *xception* && "$settings" != *rror* ]] && return 0
    [ "$SECONDS" -lt "$deadline" ] || return 1
    sleep 2
  done
}

install_apk() {
  local reply attempt
  for attempt in 1 2; do
    reply="$(timeout 600 "$adb_bin" install -r -t "$1" 2>&1 | tr -d '\r')"
    [[ "$reply" == *Success* ]] && return 0
    echo "Installing $(basename "$1") failed (attempt $attempt): $(tail -n 2 <<< "$reply")"
    wait_for_boot || return 1
  done
  return 1
}

wait_for_boot || stop "the emulator did not finish booting"
bash "$(dirname "${BASH_SOURCE[0]}")/android_settle.sh" || stop "system_server did not stay up after boot"
adb shell settings put global hide_error_dialogs 1 || true
adb shell settings put secure autofill_service null || true
adb shell settings put secure show_ime_with_hard_keyboard 0 || true
if [ "$device" = tablet ]; then
  adb shell wm size 2560x1600
  adb shell wm density 320
  sleep 5
fi
adb shell wm size > "$out/display.txt" 2>&1 || true
adb shell wm density >> "$out/display.txt" 2>&1 || true
adb logcat -G 16M || true
adb logcat -c || true
adb logcat -b all -c || true

install_apk "$apks/app.apk" || stop "the app did not install"
install_apk "$apks/e2e.apk" || stop "the journey did not install"
for permission in POST_NOTIFICATIONS RECORD_AUDIO CAMERA ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION ACCESS_LOCAL_NETWORK; do
  adb shell pm grant "$app" "android.permission.$permission" > /dev/null 2>&1 || true
done
adb push "$account" /data/local/tmp/e2e-account > /dev/null || stop "the account could not be handed to the device"

"$adb_bin" logcat -v threadtime > "$out/logcat-raw.txt" 2>&1 &
streaming=$!

timeout 3600 "$adb_bin" shell am instrument -w -r \
  -e class "$tests.ProductionJourney" \
  -e pass "$device" \
  -e shard "$((part - 1))" \
  -e shards "$shards" \
  -e featureGaps "${FEATURE_GAPS:-false}" \
  "$tests/androidx.test.runner.AndroidJUnitRunner" > "$out/instrument.txt" 2>&1
echo "am instrument exited with $?" >> "$out/instrument.txt"

adb shell rm -f /data/local/tmp/e2e-account || true
mkdir -p "$out/screens"
timeout 600 "$adb_bin" pull "/sdcard/Android/media/$tests/e2e/$device/." "$out/screens/" > /dev/null 2>&1 \
  || echo "Nothing could be pulled from the device." >> "$out/instrument.txt"
adb logcat -d -b crash -v threadtime > "$out/logcat-crash.txt" 2>&1 || true
adb logcat -d -b events -v threadtime > "$out/logcat-events.txt" 2>&1 || true
kill "$streaming" 2> /dev/null || true
wait "$streaming" 2> /dev/null || true
exit 0
