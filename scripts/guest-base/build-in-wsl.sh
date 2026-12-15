#!/usr/bin/env bash
# Maintenance only: build a delta against the pinned ARM image, not the APK sysroot.
set -euo pipefail
[[ -f /.dockerenv && $EUID != 0 ]] || { echo 'Use scripts/fetch-guest-base-linux.sh' >&2; exit 2; }
cd "$(dirname "$0")/../.."
source scripts/lib/build-inputs.sh
export LC_ALL=C
CACHE=$PWD/downloads/guest-base
mkdir -p "$CACHE"
exec 9<"$CACHE"
flock 9
WORK=$(mktemp -d /tmp/guest-base.XXXXXXXX)
STAGE=$(mktemp -d "$CACHE/.stage.XXXXXXXX")
trap 'rm -rf -- "$WORK" "$STAGE"' EXIT
ROOT=$WORK/root
CONF=$WORK/pacman.conf
export GNUPGHOME=$WORK/keys
mkdir -m 700 "$GNUPGHOME" "$WORK/hooks" "$WORK/packages"
# This directory becomes the guest's / when the delta is unpacked.
mkdir -m 755 "$ROOT"
REVISION=$(build_input upstream.guestBase.revision)
YAY_VER=$(build_input upstream.guestBase.yay.version)
YAY_TGZ="yay_${YAY_VER}_aarch64.tar.gz"
YAY_LICENSE="yay_${YAY_VER}_LICENSE"
yay_alpm=$(build_input upstream.guestBase.yay.libalpm)
package_config=$(build_input upstream.guestBase.packages)
mapfile -t PACKAGES <<< "$package_config"

# yay 13 uses dyalpm/dlopen rather than an ELF DT_NEEDED for libalpm. Check
# the actual official ARM binary, including when reusing a cached archive.
fetch_yay() {
    local name=$1 url=$2 sha=$3 path=$CACHE/$1
    if [[ ! -f $path ]]; then
        path=$STAGE/$name
        curl -fsSL --proto '=https' --proto-redir '=https' --retry 3 -o "$path" "$url"
    fi
    printf '%s  %s\n' "$sha" "$path" | sha256sum -c -
    if [[ $path == "$STAGE/$name" ]]; then mv -T "$path" "$CACHE/$name"; fi
}
fetch_yay "$YAY_TGZ" "$(build_input upstream.guestBase.yay.url)" "$(build_input upstream.guestBase.yay.sha256)"
fetch_yay "$YAY_LICENSE" "$(build_input upstream.guestBase.yay.licenseUrl)" "$(build_input upstream.guestBase.yay.licenseSha256)"
tar -xzOf "$CACHE/$YAY_TGZ" "${YAY_TGZ%.tar.gz}/yay" > "$WORK/yay"
printf '%s  %s\n' "$(build_input upstream.guestBase.yay.binarySha256)" "$WORK/yay" | sha256sum -c -
readelf -h "$WORK/yay" | grep 'Machine:.*AArch64'
[[ $(grep -aoE 'libalpm\.so\.[0-9]+' "$WORK/yay" | sort -u) == "$yay_alpm" ]] || {
    echo "Unexpected yay libalpm ABI; expected $yay_alpm" >&2; exit 4;
}

# Verify the original (not a potentially stale transcode). Extract only the
# local package database; retain the baseline library separately for the ABI check.
rootfs_sha=$(build_input upstream.rootfs.sha256)
PYTHONPATH=scripts python3 - "$ROOT" "$rootfs_sha" <<'PY'
import json, re, shutil, sys, tarfile
from pathlib import Path
from lib.artifact import download
root = Path(sys.argv[1])
row = json.loads(Path('versions/rootfs-download.json').read_text())['artifact']
if row['sha256'] != sys.argv[2]:
    raise ValueError('Rootfs download and guest-base pins disagree')
archive = download(row, Path('downloads/archlinuxarm') / row['fileName'], verify_patch=True)
with tarfile.open(archive, 'r|gz') as source:
    for member in source:
        if not member.isfile():
            continue
        name = member.name.removeprefix('./')
        if name.startswith('var/lib/pacman/local/'):
            source.extract(member, root, filter='data')
        elif re.fullmatch(r'usr/lib/libalpm\.so\.[0-9.]+', name):
            with (root.parent / 'baseline-alpm').open('xb') as target:
                shutil.copyfileobj(source.extractfile(member), target)
PY
local_db=$ROOT/var/lib/pacman/local
[[ -s $local_db/ALPM_DB_VERSION ]]
list_db() { find "$local_db" -mindepth 1 -maxdepth 1 -type d -printf '%f\n' | sort; }
list_db > "$WORK/before"

# Only the pinned Arch Linux ARM signer is trusted; the host keyring is never used.
key=$(build_input tools.linux.archArmKeyring.file)
printf '%s  %s\n' "$(build_input tools.linux.archArmKeyring.sha256)" "$key" | sha256sum -c -
gpg --batch --no-default-keyring --keyring "$GNUPGHOME/pubring.gpg" --import "$key"
printf '68B3537F39A313B3E574D06777193F152BDBE6A6:6:\n' | gpg --batch --import-ownertrust
gpg --batch --check-trustdb
cat > "$CONF" <<EOF
[options]
Architecture = aarch64
SigLevel = Required DatabaseOptional
DisableSandbox
HookDir = $WORK/hooks
EOF
repositories=$(build_input upstream.guestBase.repositories)
mirrors=$(build_input upstream.guestBase.mirrors)
while IFS= read -r repo; do
    printf '[%s]\n' "$repo" >> "$CONF"
    while IFS= read -r mirror; do printf 'Server = %s\n' "$mirror" >> "$CONF"; done <<< "$mirrors"
done <<< "$repositories"

# fakeroot supplies filesystem metadata, not privileges. Mask every packaged
# hook before extraction: --noscriptlet alone does not disable ALPM hooks.
pac=(pacman --config "$CONF" --root "$ROOT" --cachedir "$WORK/packages"
     --logfile "$WORK/pacman.log" --gpgdir "$GNUPGHOME" --noconfirm --needed --noscriptlet)
fakeroot "${pac[@]}" -Syuw "${PACKAGES[@]}"
for package in "$WORK"/packages/*.pkg.tar.*; do
    [[ $package != *.sig ]] || continue
    bsdtar -tf "$package" | sed -nE 's@^(\./)?usr/share/libalpm/hooks/([^/]+\.hook)$@\2@p' >> "$WORK/hooks.txt"
done
while IFS= read -r hook; do ln -sfT /dev/null "$WORK/hooks/$hook"; done < "$WORK/hooks.txt"
fakeroot -s "$WORK/owners" "${pac[@]}" -Su "${PACKAGES[@]}"

# If pacman was not upgraded the baseline supplies libalpm. Compare SONAME,
# not the fully versioned filename (e.g. libalpm.so.16.0.1).
lib=$ROOT/usr/lib/$yay_alpm
if [[ ! -f $lib ]]; then
    [[ ! -e $ROOT/usr/lib/libalpm.so && ! -e $ROOT/usr/bin/pacman ]] || {
        echo "Overlay pacman does not provide $yay_alpm" >&2; exit 4;
    }
    lib=$WORK/baseline-alpm
fi
readelf -h "$lib" | grep 'Machine:.*AArch64'
soname=$(readelf -d "$lib" | sed -n 's/.*(SONAME).*\[\([^]]*\)\].*/\1/p')
[[ $soname == "$yay_alpm" ]] || { echo "yay requires $yay_alpm, got $soname" >&2; exit 4; }

# Recreate the default links as data; never execute package shell code.
mkdir -p "$ROOT/etc/fonts/conf.d" "$ROOT/etc/xdg/foot"
for config in "$ROOT"/usr/share/fontconfig/conf.default/*.conf; do
    [[ -f $config ]]
    ln -sfT "${config#"$ROOT"}" "$ROOT/etc/fonts/conf.d/${config##*/}"
done
cat > "$ROOT/etc/xdg/foot/foot.ini" <<'EOF'
[main]
font=DejaVu Sans Mono:size=14,WenQuanYi Micro Hei:size=14
dpi-aware=no
EOF
install -Dm755 "$WORK/yay" "$ROOT$(build_input upstream.guestBase.yay.installPath)"
install -Dm644 "$CACHE/$YAY_LICENSE" "$ROOT/usr/local/share/licenses/yay/LICENSE"
metadata=$ROOT/usr/local/share/spatialdesktop
mkdir -p "$metadata"
"${pac[@]}" -Sql | sort -u > "$metadata/arm-sync-names-v1.txt"
rm -rf -- "$ROOT/var/lib/pacman/sync"
printf '%s\n' "$REVISION" "yay=$YAY_VER" "${PACKAGES[@]}" > "$metadata/guest-base-v1"
# Tar overlays cannot remove superseded per-version local database directories.
list_db > "$WORK/after"
comm -23 "$WORK/before" "$WORK/after" > "$metadata/guest-base-superseded-local-db-v1"
[[ -x $ROOT/usr/bin/foot && -s $ROOT/usr/share/swcatalog/xml/extra.xml.gz ]]

out=$STAGE/guest-base.tar.zst
fakeroot -i "$WORK/owners" tar --numeric-owner -C "$ROOT" -cf - . | zstd -T2 -19 -o "$out"
sha=$(sha256sum "$out" | cut -d' ' -f1)
size=$(stat -c%s "$out")
entries=$(tar --zstd -tf "$out" | wc -l)
jq -n --arg revision "$REVISION" --arg recipe "$(sha256sum "$0" | cut -d' ' -f1)" \
    --arg rootfs "$rootfs_sha" --arg yay "$YAY_VER" --arg alpm "$yay_alpm" --arg sha "$sha" \
    --argjson size "$size" --argjson entries "$entries" --args \
    '{schemaVersion:1, revision:$revision, recipeSha256:$recipe, rootfsAssetSha256:$rootfs,
      yayVersion:$yay, yayAlpmNeeded:$alpm, asset:"guest-base.tar.zst", assetSha256:$sha,
      assetBytes:$size, entryCount:$entries, packages:$ARGS.positional}' "${PACKAGES[@]}" \
    > "$STAGE/guest-base-manifest.json"
mv -T "$out" "$CACHE/guest-base.tar.zst"
mv -T "$STAGE/guest-base-manifest.json" "$CACHE/guest-base-manifest.json"
echo "guest-base OK: $CACHE/guest-base.tar.zst sha256=$sha bytes=$size entries=$entries"
