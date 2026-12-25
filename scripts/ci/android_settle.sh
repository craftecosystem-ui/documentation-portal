#!/usr/bin/env bash
set -uo pipefail
adb_bin="${ANDROID_HOME:-$ANDROID_SDK_ROOT}/platform-tools/adb"
steady="${ANDROID_SETTLE_SECONDS:-60}"
deadline=$((SECONDS + ${ANDROID_SETTLE_TIMEOUT:-900}))
ask() { timeout 30 "$adb_bin" shell "$@" 2> /dev/null | tr -d '\r'; }

timeout 300 "$adb_bin" wait-for-device
until [ "$(ask getprop sys.boot_completed)" = "1" ]; do
  if [ "$SECONDS" -ge "$deadline" ]; then
    echo "::error::The emulator never reported sys.boot_completed."
    exit 1
  fi
  sleep 2
done

pid=""
since=$SECONDS
restarts=0
while :; do
  now="$(ask pidof system_server)"
  pm="$(ask pm path android)"
  if [ -z "$now" ] || [[ "$pm" != package:* ]]; then
    since=$SECONDS
  elif [ "$now" != "$pid" ]; then
    if [ -n "$pid" ]; then
      restarts=$((restarts + 1))
      echo "system_server restarted: pid $pid is now $now"
    fi
    pid="$now"
    since=$SECONDS
  elif [ $((SECONDS - since)) -ge "$steady" ]; then
    echo "system_server (pid $pid) stayed up and the package service answered for ${steady}s; $restarts restart(s) seen while waiting"
    exit 0
  fi
  if [ "$SECONDS" -ge "$deadline" ]; then
    echo "::error::system_server did not stay up with the package service answering for ${steady}s; $restarts restart(s) seen"
    exit 1
  fi
  sleep 2
done
