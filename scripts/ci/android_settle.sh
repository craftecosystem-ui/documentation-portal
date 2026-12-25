#!/usr/bin/env bash
set -uo pipefail
adb_bin="${ANDROID_HOME:-$ANDROID_SDK_ROOT}/platform-tools/adb"
steady="${ANDROID_SETTLE_SECONDS:-60}"
deadline=$((SECONDS + ${ANDROID_SETTLE_TIMEOUT:-900}))
out="${ANDROID_SETTLE_OUT:-}"
ask() { timeout 30 "$adb_bin" shell "$@" 2> /dev/null | tr -d '\r'; }
keep() {
  [ -n "$out" ] || return 0
  mkdir -p "$out"
  {
    echo "uptime: $(ask cat /proc/uptime)"
    echo "sys.boot.reason: $(ask getprop sys.boot.reason)"
    echo "sys.system_server.start_count: $(ask getprop sys.system_server.start_count)"
    echo "sys.system_server.start_uptime: $(ask getprop sys.system_server.start_uptime)"
    ask dumpsys dropbox --print system_server_crash system_server_watchdog system_server_wtf system_server_native_crash
  } > "$out/$1-state.txt" 2>&1
  timeout 120 "$adb_bin" logcat -d -b all -v threadtime > "$out/$1-logcat.txt" 2>&1 || true
  echo "Saved what the device logged around this in $out/$1-logcat.txt"
}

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
      if [ "$restarts" -le 2 ]; then keep "system-server-restart-$restarts"; fi
      if [ "$restarts" -ge 5 ]; then
        echo "::error::system_server is restarting in a loop: $restarts restarts since boot completed"
        keep "system-server-restart-loop"
        exit 1
      fi
    fi
    pid="$now"
    since=$SECONDS
  elif [ $((SECONDS - since)) -ge "$steady" ]; then
    starts="$(ask getprop sys.system_server.start_count)"
    echo "system_server (pid $pid) stayed up and the package service answered for ${steady}s; $restarts restart(s) seen while waiting, start count ${starts:-unknown}"
    if [ "$restarts" -eq 0 ] && [ -n "$starts" ] && [ "$starts" != "1" ]; then
      keep "system-server-restart-before-settle"
    fi
    exit 0
  fi
  if [ "$SECONDS" -ge "$deadline" ]; then
    echo "::error::system_server did not stay up with the package service answering for ${steady}s; $restarts restart(s) seen"
    keep "system-server-never-settled"
    exit 1
  fi
  sleep 2
done
