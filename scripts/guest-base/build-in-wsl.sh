#!/usr/bin/env bash
# Build the offline guest-base overlay (foot, fonts, git, base-devel, pulseaudio,
# yay) for the Arch ARM guest. Runs inside WSL2 archlinux or an aarch64
# container. Never runs on the headset.
#
# Overlay = pacman -S of extra packages into a root that only contains the
# official rootfs local db, so already-installed packages are not re-extracted.
# Result: downloads/guest-base/guest-base.tar.zst
set -euo pipefail

REPO="${REPO_DIR:-$(cd "$(dirname "$0")/../.." && pwd)}"
CACHE="$REPO/downloads/guest-base"
WORK="/opt/sd-build/guest-base"
ROOT="$WORK/root"
CONF="$WORK/pacman.conf"
EMPTY_HOOKS="$WORK/empty-hooks"
LOCAL_DB_BEFORE="$WORK/local-db-before.txt"
ASSET_SRC="$REPO/SpatialStudio/app/rootfs-asset/rootfs"
YAY_VER="13.0.1"
YAY_TGZ="yay_${YAY_VER}_aarch64.tar.gz"
YAY_URL="https://github.com/Jguer/yay/releases/download/v${YAY_VER}/${YAY_TGZ}"

PACKAGES=(
  foot
  foot-terminfo
  ttf-dejavu
  wqy-microhei
  git
  base-devel
  pulseaudio
  # Store AppStream catalog metadata, not a preinstalled GUI app.
  archlinux-appstream-data
)

mkdir -p "$CACHE/pkg" "$WORK" "$EMPTY_HOOKS"
rm -rf "$ROOT"
mkdir -p "$ROOT"

zst=""
for f in "$ASSET_SRC"/rootfs-*.tar.zst; do
  [[ -f "$f" ]] || continue
  zst="$f"
done
if [[ -z "$zst" ]]; then
  echo "FATAL: rootfs asset missing under $ASSET_SRC (run scripts/fetch-rootfs-linux.sh)" >&2
  exit 2
fi
recipe_sha="$(sha256sum "$0" | awk '{print $1}')"
rootfs_asset_sha="$(sha256sum "$zst" | awk '{print $1}')"

echo "seeding pacman local db from $(basename "$zst")"
# Only the ALPM local database: lets -S skip packages already in the tarball.
# Official rootfs tar entries are prefixed with ./
tar --zstd --warning=no-unknown-keyword -xf "$zst" -C "$ROOT" ./var/lib/pacman
find "$ROOT/var/lib/pacman/local" -mindepth 1 -maxdepth 1 -type d -printf '%f\n' \
  | LC_ALL=C sort > "$LOCAL_DB_BEFORE"

cat > "$CONF" <<EOF
[options]
Architecture = aarch64
SigLevel = Required DatabaseOptional
LocalFileSigLevel = Optional
CheckSpace
HoldPkg = pacman glibc
DownloadUser = root
DisableSandbox
DisableDownloadTimeout
HookDir = $EMPTY_HOOKS
[core]
Server = http://mirrors.nju.edu.cn/archlinuxarm/aarch64/\$repo
Server = http://mirrors.bfsu.edu.cn/archlinuxarm/aarch64/\$repo
Server = http://mirrors.hit.edu.cn/archlinuxarm/aarch64/\$repo
Server = http://tw.mirror.archlinuxarm.org/aarch64/\$repo
Server = http://tw2.mirror.archlinuxarm.org/aarch64/\$repo
[extra]
Server = http://mirrors.nju.edu.cn/archlinuxarm/aarch64/\$repo
Server = http://mirrors.bfsu.edu.cn/archlinuxarm/aarch64/\$repo
Server = http://mirrors.hit.edu.cn/archlinuxarm/aarch64/\$repo
Server = http://tw.mirror.archlinuxarm.org/aarch64/\$repo
Server = http://tw2.mirror.archlinuxarm.org/aarch64/\$repo
[alarm]
Server = http://mirrors.nju.edu.cn/archlinuxarm/aarch64/\$repo
Server = http://mirrors.bfsu.edu.cn/archlinuxarm/aarch64/\$repo
Server = http://mirrors.hit.edu.cn/archlinuxarm/aarch64/\$repo
Server = http://tw.mirror.archlinuxarm.org/aarch64/\$repo
Server = http://tw2.mirror.archlinuxarm.org/aarch64/\$repo
EOF

# Host pacman (x86_64) talking to an aarch64 root: need the aarch64-aware
# config. The WSL distro pacman is x86_64; --config + -r is how the Mesa
# sysroot is populated.
for _ in $(seq 1 60); do
  [[ -f /var/lib/pacman/db.lck ]] || break
  sleep 2
done

pacman --config "$CONF" -r "$ROOT" --cachedir "$CACHE/pkg" -Sy

pacman --config "$CONF" -r "$ROOT" --cachedir "$CACHE/pkg" \
  --noconfirm --noscriptlet --needed -S "${PACKAGES[@]}"

# This delta contains no baseline shell and its packages are ARM binaries:
# host pacman cannot execute their chroot hooks. Fontconfig's configuration
# hook is pure Bash/file operations, so run the installed upstream script on
# the host with guest-relative inputs. It emits guest-absolute symlinks for
# the overlay; no guest executable, font alias or application override needed.
(
  cd "$ROOT"
  [[ -f usr/share/libalpm/scripts/40-fontconfig-config ]]
  defaults=(usr/share/fontconfig/conf.default/*.conf)
  [[ -e "${defaults[0]}" ]]
  printf '%s\n' "${defaults[@]}" | \
    bash -e usr/share/libalpm/scripts/40-fontconfig-config "$ROOT/etc/fonts/conf.d"
  for config in "${defaults[@]}"; do
    [[ -L "etc/fonts/conf.d/${config##*/}" ]]
  done
)

# foot default theme: Latin + CJK fallback, no DPI scaling (XR 1920x1080).
mkdir -p "$ROOT/etc/xdg/foot"
cat > "$ROOT/etc/xdg/foot/foot.ini" <<'EOF'
[main]
font=DejaVu Sans Mono:size=14,WenQuanYi Micro Hei:size=14
dpi-aware=no
EOF

mkdir -p "$ROOT/etc/spatialdesktop"
cat > "$ROOT/etc/spatialdesktop/pulse.pa" <<'EOF'
load-module module-native-protocol-unix auth-anonymous=1 socket=/run/spatialdesktop/pulse.sock
load-module module-pipe-sink sink_name=spatial file=/run/spatialdesktop/audio.pcm format=s16le rate=48000 channels=2
set-default-sink spatial
EOF

# yay aarch64 official binary (GPL-3.0). Not an ALPM package: lives next to
# guest-init under /usr/local so pacman upgrades cannot clobber it.
if [[ ! -f "$CACHE/$YAY_TGZ" ]]; then
  curl -fsSL --retry 5 -o "$CACHE/$YAY_TGZ" "$YAY_URL"
fi
mkdir -p "$WORK/yay"
tar -xzf "$CACHE/$YAY_TGZ" -C "$WORK/yay" --strip-components=1
install -Dm755 "$WORK/yay/yay" "$ROOT/usr/local/bin/yay"
if [[ -f "$WORK/yay/LICENSE" ]]; then
  install -Dm644 "$WORK/yay/LICENSE" "$ROOT/usr/local/share/licenses/yay/LICENSE"
fi

mkdir -p "$ROOT/usr/local/share/spatialdesktop"
# ARM sync package names for the store offline filter. Must run before the
# sync databases are deleted from the overlay root.
pacman --config "$CONF" -r "$ROOT" -Sql | LC_ALL=C sort -u \
  > "$ROOT/usr/local/share/spatialdesktop/arm-sync-names-v1.txt"
# Product overlay must not ship pacman sync databases: their filenames go
# stale and later on-device transactions 404. Keep the local database.
rm -f "$ROOT/var/lib/pacman/sync"/*.db \
  "$ROOT/var/lib/pacman/sync"/*.db.sig \
  "$ROOT/var/lib/pacman/sync"/*.db.part \
  "$ROOT/var/lib/pacman/sync"/*.db.sig.part
{
  echo "guest-base-v1"
  echo "foot"
  echo "yay=$YAY_VER"
  printf '%s\n' "${PACKAGES[@]}"
} > "$ROOT/usr/local/share/spatialdesktop/guest-base-v1"

# A tar overlay can replace files and add the new ALPM entry, but it cannot
# express deletion of the old per-version local database directory. Record the
# exact directories removed by pacman while building this delta. RootfsManager
# deletes only these validated basenames after extraction, keeping the local
# database at one entry per installed package.
find "$ROOT/var/lib/pacman/local" -mindepth 1 -maxdepth 1 -type d -printf '%f\n' \
  | LC_ALL=C sort > "$WORK/local-db-after.txt"
comm -23 "$LOCAL_DB_BEFORE" "$WORK/local-db-after.txt" \
  > "$ROOT/usr/local/share/spatialdesktop/guest-base-superseded-local-db-v1"

if [[ ! -x "$ROOT/usr/bin/foot" ]]; then
  echo "FATAL: overlay missing /usr/bin/foot" >&2
  exit 3
fi
if [[ ! -x "$ROOT/usr/local/bin/yay" ]]; then
  echo "FATAL: overlay missing /usr/local/bin/yay" >&2
  exit 3
fi
if [[ ! -f "$ROOT/usr/share/swcatalog/xml/extra.xml.gz" ]]; then
  echo "FATAL: overlay missing /usr/share/swcatalog/xml/extra.xml.gz" >&2
  exit 3
fi

# SONAME gate: yay must link the same libalpm as the overlay/rootfs pacman.
if command -v llvm-readelf >/dev/null 2>&1; then
  READELF=llvm-readelf
elif command -v aarch64-linux-gnu-readelf >/dev/null 2>&1; then
  READELF=aarch64-linux-gnu-readelf
else
  READELF=readelf
fi
yay_alpm="$($READELF -d "$ROOT/usr/local/bin/yay" | sed -n 's/.*NEEDED.*\[\(libalpm\.so\.[0-9]*\)\].*/\1/p' | head -n1)"
root_alpm=""
if [[ -e "$ROOT/usr/lib/libalpm.so" ]]; then
  root_alpm="$(basename "$(readlink -f "$ROOT/usr/lib/libalpm.so")")"
fi
# libalpm may live only in the official rootfs, not the overlay. Record the
# yay NEEDED either way; mismatch against overlay libalpm is fatal when present.
if [[ -n "$root_alpm" && -n "$yay_alpm" && "$root_alpm" != "$yay_alpm" ]]; then
  echo "FATAL: yay NEEDED $yay_alpm but overlay libalpm is $root_alpm" >&2
  exit 4
fi
echo "yay NEEDED ${yay_alpm:-unknown}; overlay libalpm ${root_alpm:-not-in-overlay}"

echo "packing overlay tar.zst"
out="$CACHE/guest-base.tar.zst"
rm -f "$out"
tar -C "$ROOT" -cf - . | zstd -T0 -19 -o "$out"
sha="$(sha256sum "$out" | awk '{print $1}')"
size="$(stat -c%s "$out")"
entries="$(tar --zstd -tf "$out" | wc -l)"

cat > "$CACHE/guest-base-manifest.json" <<EOF
{
  "schemaVersion": 1,
  "revision": "guest-base-v1",
  "recipeSha256": "$recipe_sha",
  "rootfsAssetSha256": "$rootfs_asset_sha",
  "yayVersion": "$YAY_VER",
  "yayAlpmNeeded": "${yay_alpm:-}",
  "asset": "guest-base.tar.zst",
  "assetSha256": "$sha",
  "assetBytes": $size,
  "entryCount": $entries,
  "packages": [$(printf '"%s",' "${PACKAGES[@]}" | sed 's/,$//')]
}
EOF

echo "guest-base OK: $out sha256=$sha bytes=$size entries=$entries"
