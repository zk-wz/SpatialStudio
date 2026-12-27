#!/usr/bin/bash
# Keep the core and policy in this SRT process tree. Their DSOs have private RUNPATHs.
set -e
prefix=${BASH_SOURCE[0]%/*}
export PIPEWIRE_MODULE_DIR="$prefix/modules" SPA_PLUGIN_DIR="$prefix/spa"
export PIPEWIRE_CONFIG_DIR="$prefix" MEDIA_SESSION_CONFIG_DIR="$prefix"
# Keep the libpulse socket in the session bind, matching guest-init's PULSE_SERVER.
export PULSE_RUNTIME_PATH=/run/spatialdesktop/pulse
core= policy= mic=
finish() {
    trap - EXIT HUP INT TERM
    if [[ -n $mic ]]; then kill "$mic" 2>/dev/null || :; fi
    if [[ -n $policy ]]; then kill "$policy" 2>/dev/null || :; fi
    if [[ -n $core ]]; then kill "$core" 2>/dev/null || :; fi
    wait || :
}
trap finish EXIT
trap 'exit 1' HUP INT TERM
# Upstream writes the bound native socket path to this FD. No stale-path polling or startup sleep.
coproc CORE { export PIPEWIRE_NOTIFICATION_FD=3 PIPEWIRE_DEBUG="${PIPEWIRE_DEBUG:-W,mod.access:I}"; exec /usr/bin/nice -n -10 "$prefix/bin/pipewire" -c pipewire.conf 3>&1 >&2; }
core=$!
IFS= read -r _ <&"${CORE[0]}"
"$prefix/bin/pipewire-media-session" &
policy=$!
/usr/bin/nice -n -10 "$prefix/bin/spatial-audio-microphone" &
mic=$!
# Retire the core on policy failure instead of leaving a graph that cannot link streams.
wait -n "$core" "$policy"
