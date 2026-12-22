#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."

usage() {
    echo 'usage: scripts/spatial-build.sh debug [gradle-args...] | prepare /new/overlay | snapshot /overlay /new/project | verify /built/project' >&2
    exit 2
}

case ${1:-} in
    snapshot)
        [[ $# == 3 && $2 == /* && -d $2 && $3 == /* ]] || usage
        exec python3 scripts/vibelab/export.py snapshot "$2" "$3"
        ;;
    verify)
        [[ $# == 2 && $2 == /* && -d $2 ]] || usage
        exec python3 scripts/vibelab/verify.py "$2"
        ;;
    prepare)
        [[ $# == 2 && $2 == /* && ! -e $2 && ! -L $2 ]] || usage
        ;;
    debug) ;;
    *) usage ;;
esac

# No native toolchain, sysroot or local settings are needed on the snapshot path.
bash scripts/prepare-native.sh
source scripts/lib/linux-common.sh
configure_java_proxy
if [[ $1 == debug ]]; then
    shift
    selection="$(python3 scripts/lib/project_config.py debug-selection)"
    if [[ -n $selection ]]; then
        set -- "-PappCenterSelection=$selection" "$@"
    fi
    exec SpatialStudio/gradlew -p SpatialStudio :app:assembleDebug "$@"
fi

SpatialStudio/gradlew -p SpatialStudio prepareVibeLabRelease --no-build-cache --console=plain
git diff --exit-code --quiet HEAD -- native/Cargo.lock || die '生产过程中 Cargo.lock 变化，请先锁定依赖'
exec python3 scripts/vibelab/export.py prepare "$2"
