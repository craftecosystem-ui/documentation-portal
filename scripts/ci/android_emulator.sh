#!/usr/bin/env bash
set -uo pipefail
sdk="${ANDROID_HOME:-$ANDROID_SDK_ROOT}"
adb_bin="$sdk/platform-tools/adb"
tools="$sdk/cmdline-tools/latest/bin"
api="${EMULATOR_API:-37.2}"
image="system-images;android-$api;${EMULATOR_TARGET:-google_apis_ps16k};${EMULATOR_ARCH:-x86_64}"
out="${EMULATOR_OUT:-${RUNNER_TEMP:?}/emulator}"
script="${EMULATOR_SCRIPT:?EMULATOR_SCRIPT holds the commands to run once the emulator has settled}"
export ANDROID_AVD_HOME="${ANDROID_AVD_HOME:-$HOME/.android/avd}"
export ANDROID_SERIAL=emulator-5554
export PATH="$sdk/platform-tools:$sdk/emulator:$PATH"
mkdir -p "$out" "$ANDROID_AVD_HOME"

yes | "$tools/sdkmanager" --licenses > /dev/null 2>&1 || true
current="$(sed -n 's/^Pkg.Revision=//p' "$sdk/cmdline-tools/latest/source.properties" 2> /dev/null || true)"
if [ -z "$current" ] || [ "${current%%.*}" -lt 23 ]; then
  "$tools/sdkmanager" "cmdline-tools;24.0" > /dev/null || exit 1
  rm -rf "${sdk:?}/cmdline-tools/latest"
  mv "${sdk:?}/cmdline-tools/24.0" "${sdk:?}/cmdline-tools/latest"
  echo "Replaced cmdline-tools ${current:-unknown} with $(sed -n 's/^Pkg.Revision=//p' "$sdk/cmdline-tools/latest/source.properties")"
fi
"$tools/sdkmanager" --install platform-tools emulator "platforms;android-$api" "$image" --channel=0 > /dev/null || exit 1
echo no | "$tools/avdmanager" create avd --force -n test --package "$image" --device "${EMULATOR_PROFILE:-pixel_7}" > /dev/null || exit 1
printf 'hw.cpu.ncore=%s\nhw.ramSize=%s\ndisk.dataPartition.size=%s\n' \
  "${EMULATOR_CORES:-4}" "${EMULATOR_RAM:-6144M}" "${EMULATOR_DISK:-8G}" >> "$ANDROID_AVD_HOME/test.avd/config.ini"
if ! grep -qFx "target=android-$api" "$ANDROID_AVD_HOME/test.ini"; then
  echo "::error::The AVD was created for $(grep '^target=' "$ANDROID_AVD_HOME/test.ini"), not android-$api"
  exit 1
fi

read -r -a options <<< "${EMULATOR_OPTIONS:--no-window -gpu swiftshader_indirect -noaudio -no-boot-anim -no-snapshot-save -no-snapshot-load}"
"$sdk/emulator/emulator" -port 5554 -avd test "${options[@]}" > "$out/emulator.log" 2>&1 &
emulator_pid=$!
stop_emulator() {
  "$adb_bin" emu kill > /dev/null 2>&1 || true
  for _ in $(seq 1 20); do
    kill -0 "$emulator_pid" 2> /dev/null || return 0
    sleep 1
  done
  kill -9 "$emulator_pid" 2> /dev/null || true
}
trap stop_emulator EXIT

if ! timeout 300 "$adb_bin" wait-for-device; then
  echo "::error::The emulator never came up on adb."
  tail -n 80 "$out/emulator.log"
  exit 1
fi
for _ in $(seq 1 60); do
  "$adb_bin" logcat -G 16M > /dev/null 2>&1 && break
  sleep 2
done
ANDROID_SETTLE_OUT="$out" bash "$(dirname "${BASH_SOURCE[0]}")/android_settle.sh" || exit 1
for key in window_animation_scale transition_animation_scale animator_duration_scale; do
  "$adb_bin" shell settings put global "$key" 0.0 || exit 1
done
"$adb_bin" shell input keyevent 82 > /dev/null 2>&1 || true

bash -eo pipefail -c "$script" < /dev/null
status=$?
if [ "$status" -ne 0 ]; then
  "$adb_bin" logcat -d -b all -v threadtime > "$out/logcat-all.txt" 2>&1 || true
  echo "The whole logcat is in $out/logcat-all.txt"
fi
exit "$status"
