#!/usr/bin/env bash
set -uo pipefail
attempts="${GRADLE_RESOLVE_ATTEMPTS:-3}"
pause="${GRADLE_RESOLVE_PAUSE_SECONDS:-60}"
log="${GRADLE_LOG:-$(mktemp)}"
for attempt in $(seq 1 "$attempts"); do
  ./gradlew "$@" 2>&1 | tee "$log"
  status="${PIPESTATUS[0]}"
  [ "$status" -eq 0 ] && exit 0
  grep -qiE "could not resolve|was not found in any of the following sources|could not (get|head) |status code 429|too many requests|read timed out|connect timed out" "$log" || exit "$status"
  [ "$attempt" -lt "$attempts" ] || exit "$status"
  echo "::warning::Resolving Gradle dependencies failed on attempt ${attempt} of ${attempts}; retrying in ${pause} seconds."
  sleep "$pause"
done
