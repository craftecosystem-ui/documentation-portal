#!/usr/bin/env bash
set -euo pipefail

apks="$1"; out="$2"
root="$(cd "$(dirname "$0")/../.." && pwd)"
serve="$(mktemp -d)"
mkdir -p "$out"
KEEP_PACKED=1 bash "$root/scripts/ci/fetch_tinyasr_models.sh" "$serve/models" hi-mr-ur.tzf bn.tzf gu-bn-pa-si-or-as.tzf ta-te-kn-ml.tzf en-es-it-pt.tzf silero_vad.onnx
python3 "$root/android/speech-engine/measure/fetch_clips.py" "$serve/clips" hi_in:3 bn_in:1 or_in:1
for group in hi-mr-ur bn gu-bn-pa-si-or-as ta-te-kn-ml en-es-it-pt; do
  files="$serve/api/model-artifacts/tinyasr-$group-0b8ad96c/files"
  mkdir -p "$files"
  cp "$serve/models/$group.tzf.gz" "$serve/models/silero_vad.onnx.gz" "$files/"
done
python3 -m http.server 8000 --directory "$serve" > "$out/server.txt" 2>&1 &
trap 'kill %1' EXIT

app="$(find "$apks" -name '*-try-out.apk')"
test="$(find "$apks" -name '*-try-out-test.apk')"
package="$("$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)/aapt2" dump packagename "$app")"
adb install -r -g "$app"
adb install -r -g "$test"
for _ in $(seq 1 20); do
  adb logcat -b all -c
  sleep 6
  adb logcat -d -b all | grep -q 'lowmemorykiller: Kill' || break
done
adb logcat -c
adb shell am instrument -w -e class "$package.speech.SpeechOnDeviceTest,$package.speech.SpeechDeleteUiTest,$package.ui.LateNoteUiTest,$package.questionnaire.AddressMismatchUiTest" "$package.test/androidx.test.runner.AndroidJUnitRunner" | tee "$out/instrument.txt"
adb logcat -d -v raw -s SPEECHAPP | tee "$out/speech.txt"
adb logcat -d -b all | grep -E 'lowmemorykiller: Kill|AndroidRuntime|FATAL' | tail -40 > "$out/faults.txt" || true
grep -Eq '^OK \([0-9]+ tests?\)' "$out/instrument.txt"
adb shell pm revoke "$package" android.permission.POST_NOTIFICATIONS
adb shell am instrument -w -r -e class "$package.questionnaire.RecordingBarUiTest" "$package.test/androidx.test.runner.AndroidJUnitRunner" | tee "$out/recording-bar.txt"
grep -Eq '^OK \(1 test\)' "$out/recording-bar.txt"
if grep 'STATUS_CODE: -[1-4]' "$out/recording-bar.txt"; then exit 1; fi
{ echo '```'; cat "$out/speech.txt"; echo '```'; } >> "${GITHUB_STEP_SUMMARY:-/dev/null}"
