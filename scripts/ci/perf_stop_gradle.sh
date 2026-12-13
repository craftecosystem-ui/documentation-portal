#!/usr/bin/env bash
set -uo pipefail
./gradlew --stop
for pid in $(pgrep -f KotlinCompileDaemon || true); do
  if tr '\0' '\n' < "/proc/$pid/environ" 2> /dev/null | grep -xF "RUNNER_TEMP=${RUNNER_TEMP:?}" > /dev/null; then
    kill "$pid" 2> /dev/null && echo "Stopped this job's Kotlin daemon ($pid)."
  fi
done
exit 0
