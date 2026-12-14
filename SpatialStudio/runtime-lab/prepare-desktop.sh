#!/usr/bin/env bash
# Run on the build machine. Stage only project fixtures, never a user's home.
set -euo pipefail
cd "$(dirname "$0")/../.."
work=SpatialStudio/runtime-lab/build
p=environment-patches/$(python3 -c 'import json; print(json.load(open("versions/environment-patches.json"))["selectedPatches"][0])')/workspace/output/payload
mkdir -p "$work"/{base,linux}
tar --no-same-owner -xf downloads/archlinuxarm/ArchLinuxARM-aarch64-*.tar.gz -C "$work/base" ./usr/lib ./usr/bin
tar --no-same-owner -xf "$p/guest-base.tar.zst" -C "$work/linux" ./usr/lib ./usr/bin
for archive in "$p"/initial-apps/repo/*.pkg.tar.xz; do
    case "${archive##*/}" in systemd-*|firefox-*) continue;; esac
    tar --no-same-owner -xf "$archive" -C "$work/linux" --exclude='.BUILDINFO' --exclude='.PKGINFO' --exclude='.MTREE' --exclude='.INSTALL' --exclude='etc/*' --exclude='usr/share/*'
done
tar --no-same-owner -xf AppCenterServer/apps/libreoffice/workspace/26.8.0-3/output/*.xz -C "$work/linux" usr/lib/libreoffice etc/libreoffice
for archive in downloads/appcenter/snapshots/releases/moonlight-codec-r9-final-20261008/repo/{liblangtag-0.6.8-1,harfbuzz-icu-14.5.0-1,gpgmepp-2.2.0-1,liborcus-0.21.0-8,md4c-0.5.3-1,xmlsec-1.3.12-1,libixion-0.20.0-9,libxslt-1.1.45-2,argon2-20190702-7,zxing-cpp-3.1.1-1,libnumbertext-1.0.11-3,zint-2.16.0-2,clucene-2.3.3.4-17,libxkbfile-1.2.0-1}-aarch64.pkg.tar.xz; do
    tar --no-same-owner -xf "$archive" -C "$work/linux" usr/lib
done
python3 SpatialStudio/runtime-lab/desktop.py
mkdir -p "$work/desktop/wine"
tar --no-same-owner -xf "environment-patches/$(python3 -c 'import json; print(json.load(open("versions/wine-patches.json"))["selectedPatches"][0])')/workspace/output/payload/wine-runtime.tar.zst" -C "$work/desktop/wine"
tar xf downloads/appcenter/snapshots/releases/moonlight-codec-r9-final-20261008/repo/liblangtag-*.xz -C "$work/desktop/share" --strip-components=2 usr/share/liblangtag
cp --remove-destination "$work/linux/etc/libreoffice/psprint.conf" "$work/desktop/lo/share/psprint/psprint.conf"
tar xf "$p/guest-base.tar.zst" -C "$work/desktop" ./etc/fonts ./usr/share/fontconfig ./usr/share/fonts
cp -a "$work/desktop/usr/share/fonts/." "$work/desktop/fonts/"
cp -a "$work/desktop/usr/share/fontconfig" "$work/desktop/share/"
python3 - "$work/desktop" <<'PY'
from pathlib import Path
import sys
root = Path(sys.argv[1])
for path in (root/'etc/fonts/conf.d').iterdir():
    if path.is_symlink() and path.readlink().is_absolute():
        target = path.readlink()
        path.unlink()
        path.symlink_to('../../../share/' + str(target.relative_to('/usr/share')))
PY
cp SpatialStudio/app/guest-bin-asset/guest-bin/guest-{vk,egl}-probe "$work/desktop/bin/"
