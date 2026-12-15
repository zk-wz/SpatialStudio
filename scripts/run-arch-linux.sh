#!/usr/bin/env bash
# AppCenter and guest maintenance only. Preserve /work for paths in build recipes.
set -euo pipefail
cd "$(dirname "$0")/.."
[[ $# -gt 0 && $EUID != 0 ]] || { echo 'Run as a non-root user: run-arch-linux.sh <recipe> [args...]' >&2; exit 2; }
recipe=$1
shift
[[ -f "$recipe" && $(realpath -- "$recipe") == "$PWD/$recipe" ]] || exit 2
if [[ -f /.dockerenv && $PWD == /work ]]; then
    # Already in the unprivileged SpatialBuildKit worker; never mount a Docker socket.
    export REPO_DIR=/work
    exec bash "$recipe" "$@"
fi

options=(--rm --init --platform linux/amd64 --user "$(id -u):$(id -g)" --cap-drop ALL
         --security-opt no-new-privileges --workdir /work --env HOME=/tmp --env REPO_DIR=/work
         --env PYTHONDONTWRITEBYTECODE=1 --entrypoint /bin/bash)
output() {
    # Do not let symlinked workspace directories redirect a writable bind.
    [[ -n $1 && $(realpath -m -- "$1") == "$PWD/$1" ]] || exit 2
    mkdir -p -- "$1"
    options+=(--mount "type=bind,src=$PWD/$1,dst=/work/$1")
}
input() {
    options+=(--mount "type=bind,src=$PWD/$1,dst=/work/$1,readonly")
}
case "$recipe" in
    scripts/guest-base/build-in-wsl.sh)
        input scripts; input versions
        output downloads/archlinuxarm; output downloads/guest-base ;;
    scripts/guest-base/test-package-pages-in-wsl.sh)
        input scripts; input native/package-service
        options+=(--network none) ;;
    *)
        options+=(--mount "type=bind,src=$PWD,dst=/work,readonly")
        if [[ -d .secrets ]]; then options+=(--tmpfs /work/.secrets:ro); fi
        case "$recipe" in
            AppCenterServer/scripts/desktop-audit-stream.sh) ;;
            AppCenterServer/scripts/snapshot-in-arch.sh)
                output tmp/appcenter-first; output downloads/appcenter/input ;;
            AppCenterServer/apps/tools/solve-bundle.sh|AppCenterServer/apps/tools/update-bundle-db.sh|AppCenterServer/scripts/repository-in-arch.sh)
                output "$1" ;;
            AppCenterServer/apps/*/compile*.sh)
                output "${recipe%/*}/workspace"
                case "$recipe" in
                    AppCenterServer/apps/firefox/*|AppCenterServer/apps/moonlight/*)
                        options+=(-v spatial-android-sdk:/opt/android-sdk:ro) ;;
                esac ;;
            native/v4l2-codec/build-in-arch.sh)
                [[ $3 == tmp/* || $3 == tools/* ]] || exit 2
                output "$3"; options+=(-v spatial-android-sdk:/opt/android-sdk:ro) ;;
            scripts/gpu-trace/build.sh) output tmp/gpu-trace ;;
            scripts/gpu-replay/build.sh) output tools/gpu-replay; output tmp/gpu-replay ;;
            *) echo "Unknown Docker recipe: $recipe" >&2; exit 2 ;;
        esac ;;
esac
image=${SBK_IMAGE:-$(./sbk image --print)}
exec docker run "${options[@]}" "$image" "$recipe" "$@"
