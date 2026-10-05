#!/usr/bin/env bash
# Installs the host-only Weston X11 adapter in the project-local Arch toolchain.

set -euo pipefail
source "$(cd "$(dirname "$0")" && pwd)/lib/linux-common.sh"

readonly ARCH_ROOT="$TOOLS_DIR/arch-host"
readonly PROOT_BIN="$TOOLS_DIR/host-proot/usr/bin/proot"
readonly GUI_STATE="$REPO_ROOT/tmp/benchmark-emulator/gui-host.json"

require_file "$PROOT_BIN"
require_file "$ARCH_ROOT/usr/bin/pacman"
require_command bwrap

binds=(-b /proc -b /dev -b /sys)
[[ -f /etc/resolv.conf ]] && binds+=(-b /etc/resolv.conf:/etc/resolv.conf)
[[ -d /etc/ssl/certs ]] && binds+=(-b /etc/ssl/certs:/etc/ssl/certs)

log "installing Weston in the project-local Arch host (full signed Syu)"
"$PROOT_BIN" -0 -r "$ARCH_ROOT" "${binds[@]}" -w /root \
    /usr/bin/env -i HOME=/root USER=root LANG=C.UTF-8 \
    PATH=/usr/local/sbin:/usr/local/bin:/usr/bin \
    /usr/bin/pacman -Syu --needed --noconfirm weston

weston="$ARCH_ROOT/usr/bin/weston"
require_file "$weston"
mkdir -p "$(dirname "$GUI_STATE")"
version=$("$PROOT_BIN" -0 -r "$ARCH_ROOT" -w /root \
    /usr/bin/pacman -Q weston | awk '{print $2}')
binary_sha=$(sha256sum "$weston" | awk '{print $1}')
readarray -t expected < <(python3 - "$REPO_ROOT/versions/manifest.json" <<'PY'
import json
import sys
with open(sys.argv[1], encoding="utf-8") as stream:
    item = json.load(stream)["tools"]["linux"]["localGuiWeston"]
print(item["version"])
print(item["binarySha256"])
PY
)
[[ "$version" == "${expected[0]}" ]] || \
    die "Weston version mismatch: expected=${expected[0]} actual=$version"
[[ "$binary_sha" == "${expected[1]}" ]] || \
    die "Weston binary SHA-256 mismatch: expected=${expected[1]} actual=$binary_sha"
bwrap_version=$(bwrap --version | awk '{print $2}')
python3 - "$GUI_STATE" "$version" "$binary_sha" "$bwrap_version" <<'PY'
import json
import sys

output, version, binary_sha, bwrap_version = sys.argv[1:]
with open(output, "w", encoding="utf-8") as stream:
    json.dump({
        "schemaVersion": 1,
        "role": "host-only nested Wayland/X11 GUI adapter",
        "package": "weston",
        "version": version,
        "binarySha256": binary_sha,
        "bubblewrapVersion": bwrap_version,
        "guestImageModified": False,
        "performanceComparable": False,
    }, stream, ensure_ascii=False, indent=2)
    stream.write("\n")
PY

log "local emulator GUI host ready: weston $version"
