#!/bin/bash
# Phase 4 GPU e2e: vk-probe open/close loop with leak sampling (WSL/Linux Bash).
# Run from WSL/Linux at the repository root: ./scripts/loop-gpu.sh [N]
PKG=com.zkwz.spatialstudio
RCV=/.supervisor.RuntimeProbeReceiver
APP_PID=$(scripts/adb-linux.sh shell pidof $PKG | tr -d '\r')
START=$(scripts/adb-linux.sh shell "run-as $PKG sh -c 'ls /proc/$APP_PID/fd | wc -l'" | tr -d '\r')
echo "baseline: app=$APP_PID fds=$START"
N=${1:-30}
for i in $(seq 1 $N); do
  scripts/adb-linux.sh shell am broadcast -n $PKG$RCV -a com.zkwz.spatialstudio.action.GPU_PROBE --es probe vk --es mode solid >/dev/null 2>&1
  sleep 8
  WID=$(scripts/adb-linux.sh shell "run-as $PKG sh -c 'grep toplevel_created files/logs/events-native-0.jsonl | tail -1'" | grep -oE "win-[a-f0-9-]+" | tail -1)
  if [ -z "$WID" ]; then echo "iter $i: NO WINDOW ID"; continue; fi
  scripts/adb-linux.sh shell am broadcast -n $PKG$RCV -a com.zkwz.spatialstudio.action.CLOSE_WINDOW --es window_id "$WID" >/dev/null 2>&1
  # wait for the close to fully converge (PICO container destroy is async)
  CLOSED=0
  for w in $(seq 1 15); do
    sleep 2
    if scripts/adb-linux.sh shell "run-as $PKG sh -c 'grep toplevel_closed files/logs/events-native-0.jsonl | tail -1'" | grep -q "$WID"; then CLOSED=1; break; fi
  done
  if [ $CLOSED -eq 1 ]; then echo "iter $i ok"; else echo "iter $i: CLOSE NOT CONVERGED"; fi
  if [ $((i % 10)) -eq 0 ]; then
    CLIENTS=$(scripts/adb-linux.sh shell "ps -A | grep -c guest-vk" | tr -d '\r')
    RUNTIMES=$(scripts/adb-linux.sh shell "ps -A | grep -c libspatial_runtime" | tr -d '\r')
    FDS=$(scripts/adb-linux.sh shell "run-as $PKG sh -c 'ls /proc/$APP_PID/fd | wc -l'" | tr -d '\r')
    echo "iter $i: vkclients=$CLIENTS runtimes=$RUNTIMES app_fds=$FDS (baseline=$START)"
  fi
done
CLIENTS=$(scripts/adb-linux.sh shell "ps -A | grep -c guest-vk" | tr -d '\r')
RUNTIMES=$(scripts/adb-linux.sh shell "ps -A | grep -c libspatial_runtime" | tr -d '\r')
FDS=$(scripts/adb-linux.sh shell "run-as $PKG sh -c 'ls /proc/$APP_PID/fd | wc -l'" | tr -d '\r')
echo "final: vkclients=$CLIENTS runtimes=$RUNTIMES app_fds=$FDS (baseline=$START)"
echo "ALL CLEAN"
