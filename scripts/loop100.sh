#!/bin/bash
# Phase 3 e2e: checker open/close loop with leak sampling (git bash).
# Run via: "D:\WorkTools\Development\Git\bin\bash.exe" tmp/loop100.sh
PKG=com.zkwz.spatialstudio
RCV=.supervisor.RuntimeProbeReceiver
APP_PID=$(adb shell pidof $PKG | tr -d '\r')
START=$(adb shell "run-as $PKG sh -c 'ls /proc/$APP_PID/fd | wc -l'" | tr -d '\r')
echo "baseline: app=$APP_PID fds=$START"
N=${1:-100}
for i in $(seq 1 $N); do
  adb shell am broadcast -n $PKG/$RCV -a com.zkwz.spatialstudio.action.RUN_CMD --es cmd '"WAYLAND_DISPLAY=wayland-0 XDG_RUNTIME_DIR=/run/spatialdesktop /usr/local/bin/guest-shm-client checker"' >/dev/null 2>&1
  sleep 6
  WID=$(adb shell "run-as $PKG sh -c 'grep toplevel_created files/logs/events-native-0.jsonl | tail -1'" | grep -oE "win-[a-f0-9-]+" | tail -1)
  if [ -z "$WID" ]; then echo "iter $i: NO WINDOW ID"; continue; fi
  adb shell am broadcast -n $PKG/$RCV -a com.zkwz.spatialstudio.action.CLOSE_WINDOW --es window_id "$WID" >/dev/null 2>&1
  # wait for the close to fully converge (PICO container destroy is async)
  CLOSED=0
  for w in $(seq 1 15); do
    sleep 2
    if adb shell "run-as $PKG sh -c 'grep toplevel_closed files/logs/events-native-0.jsonl | tail -1'" | grep -q "$WID"; then CLOSED=1; break; fi
  done
  if [ $CLOSED -eq 1 ]; then echo "iter $i ok"; else echo "iter $i: CLOSE NOT CONVERGED"; fi
  if [ $((i % 10)) -eq 0 ]; then
    CLIENTS=$(adb shell "ps -A | grep -c guest-shm" | tr -d '\r')
    PROOTS=$(adb shell "ps -A | grep -c libspatial_proot" | tr -d '\r')
    FDS=$(adb shell "run-as $PKG sh -c 'ls /proc/$APP_PID/fd | wc -l'" | tr -d '\r')
    echo "iter $i: clients=$CLIENTS proots=$PROOTS app_fds=$FDS (baseline=$START)"
  fi
done
CLIENTS=$(adb shell "ps -A | grep -c guest-shm" | tr -d '\r')
PROOTS=$(adb shell "ps -A | grep -c libspatial_proot" | tr -d '\r')
FDS=$(adb shell "run-as $PKG sh -c 'ls /proc/$APP_PID/fd | wc -l'" | tr -d '\r')
echo "final: clients=$CLIENTS proots=$PROOTS app_fds=$FDS (baseline=$START)"
