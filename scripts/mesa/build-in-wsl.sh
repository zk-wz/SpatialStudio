#!/usr/bin/env bash
# Mesa 26.1.6 cross build for the SpatialDesktop guest GPU stack.
# Runs INSIDE a Linux host, never on the device (root AGENTS.md):
#   - x86_64 host (WSL2 archlinux): cross-compile with aarch64-linux-gnu-gcc
#     against an Arch Linux ARM aarch64 package sysroot.
#   - aarch64 host (docker archlinux:latest fallback): native build.
# All repo writes go through REPO_DIR; the Linux wrapper binds the repository
# at /work and sets it explicitly.
set -euo pipefail

REPO="${REPO_DIR:-$(cd "$(dirname "$0")/../.." && pwd)}"
MESA_VERSION="26.1.6"
MESA_SHA256="5296b88a0f1e012e2cb9ada150a2bbadf728ca81e5a4fb2ab43c83a4d2158606"

TARBALL="$REPO/downloads/mesa/mesa-$MESA_VERSION.tar.xz"
OUT_DIR="$REPO/downloads/mesa-artifacts"
OUT_TAR="$OUT_DIR/gpu-mesa.tar.zst"
BUILD_ROOT="/opt/sd-build"
MESA_SRC="$BUILD_ROOT/mesa-$MESA_VERSION"
MESA_BUILD="$BUILD_ROOT/mesa-build"
STAGE="/tmp/mesa-stage"
SYSROOT="/opt/sd-arm-sysroot"
ARM_DB="/opt/sd-arm-db"

if [[ ! -f "$TARBALL" ]]; then
  echo "FATAL: source tarball missing: $TARBALL" >&2
  echo "Run: scripts/build-mesa-linux.sh" >&2
  exit 2
fi
echo "$MESA_SHA256  $TARBALL" | sha256sum -c - || exit 2

NATIVE=0
[[ "$(uname -m)" == "aarch64" ]] && NATIVE=1

# --- host toolchain (full -Syu first: a partial upgrade broke python's glibc) ---
pacman -Syu --noconfirm || {
  pacman-key --init
  pacman-key --populate archlinux
  pacman -Syu --noconfirm
}
if [[ $NATIVE == 1 ]]; then
  pacman -S --needed --noconfirm \
    base-devel meson ninja python python-packaging python-mako python-pyyaml \
    glslang libarchive zstd wayland wayland-protocols libdrm expat zlib libffi \
    vulkan-headers libxml2 libglvnd patchelf
else
  pacman -S --needed --noconfirm \
    base-devel meson ninja bison flex python python-packaging python-mako \
    python-pyyaml glslang pkg-config aarch64-linux-gnu-gcc libarchive zstd wayland patchelf
fi

# --- Arch Linux ARM sysroot (cross mode only) --------------------------------
if [[ $NATIVE == 0 ]]; then
  mkdir -p "$SYSROOT" "$ARM_DB"
  # Arch Linux ARM mirrors: CN mirrors mirror archlinuxarm.org; official last.
  # pacman.conf needs a literal $repo for pacman to expand -> \$repo below.
  cat > /tmp/archarm-pacman.conf <<EOF
[options]
Architecture = aarch64
DBPath = $ARM_DB/
CacheDir = /var/cache/pacman/pkg
SigLevel = Required DatabaseOptional
CheckSpace

[core]
Server = http://mirrors.nju.edu.cn/archlinuxarm/aarch64/\$repo
Server = http://mirrors.bfsu.edu.cn/archlinuxarm/aarch64/\$repo
Server = http://mirrors.hit.edu.cn/archlinuxarm/aarch64/\$repo
Server = http://tw.mirror.archlinuxarm.org/aarch64/\$repo
Server = http://tw2.mirror.archlinuxarm.org/aarch64/\$repo
Server = http://mirror.archlinuxarm.org/aarch64/\$repo

[extra]
Server = http://mirrors.nju.edu.cn/archlinuxarm/aarch64/\$repo
Server = http://mirrors.bfsu.edu.cn/archlinuxarm/aarch64/\$repo
Server = http://mirrors.hit.edu.cn/archlinuxarm/aarch64/\$repo
Server = http://tw.mirror.archlinuxarm.org/aarch64/\$repo
Server = http://tw2.mirror.archlinuxarm.org/aarch64/\$repo
Server = http://mirror.archlinuxarm.org/aarch64/\$repo

[alarm]
Server = http://mirrors.nju.edu.cn/archlinuxarm/aarch64/\$repo
Server = http://mirrors.bfsu.edu.cn/archlinuxarm/aarch64/\$repo
Server = http://mirrors.hit.edu.cn/archlinuxarm/aarch64/\$repo
Server = http://tw.mirror.archlinuxarm.org/aarch64/\$repo
Server = http://tw2.mirror.archlinuxarm.org/aarch64/\$repo
Server = http://mirror.archlinuxarm.org/aarch64/\$repo
EOF
  # Order matters (device-proven recipe): db sync first, then keyring, then deps.
  pacman --config /tmp/archarm-pacman.conf -Sy
  # ARM key bootstrap: the host keyring does not trust the Arch Linux ARM
  # builder keys yet, and the keyring package is signed by exactly those keys
  # (chicken-and-egg). Import the official ARM keyring file first and locally
  # sign it; SigLevel stays Required for every package from here on.
  curl -fsSL https://raw.githubusercontent.com/archlinuxarm/PKGBUILDs/master/core/archlinuxarm-keyring/archlinuxarm.gpg \
    -o /tmp/archlinuxarm.gpg
  # The project-local PRoot bootstrap imports and locally signs this key with
  # the WSL host GnuPG. AF_UNIX agent sockets cannot be created reliably from
  # inside an unprivileged host PRoot, so only use pacman-key as a fallback on
  # native Arch/WSL installations where the key is not already available.
  if ! pacman-key --list-keys "Arch Linux ARM Build System" >/dev/null 2>&1; then
    pacman-key --add /tmp/archlinuxarm.gpg
    pacman-key --lsign-key "Arch Linux ARM Build System"
  fi
  # Scriptlets of ARM packages exec aarch64 binaries (Exec format error on an
  # x86_64 host); file extraction has already happened by then, so tolerate
  # the nonzero exit and verify the files below instead.
  pacman --config /tmp/archarm-pacman.conf -r "$SYSROOT" -S --noconfirm archlinuxarm-keyring || true
  pacman --config /tmp/archarm-pacman.conf -r "$SYSROOT" -S --needed --noconfirm \
    wayland wayland-protocols libdrm expat zstd libffi zlib vulkan-headers glslang \
    libxml2 libglvnd || true
  # Real verification (execv hook noise is not a build failure, missing
  # headers/libs are).
  for probe in \
    "$SYSROOT/usr/include/wayland-client.h" \
    "$SYSROOT/usr/lib/libwayland-client.so" \
    "$SYSROOT/usr/include/vulkan/vulkan.h" \
    "$SYSROOT/usr/include/libdrm/drm.h" \
    "$SYSROOT/usr/include/zstd.h" \
    "$SYSROOT/usr/include/EGL/egl.h"; do
    [[ -f "$probe" ]] || { echo "FATAL: sysroot probe missing: $probe" >&2; exit 3; }
  done
fi

# --- build configuration -----------------------------------------------------
mkdir -p "$BUILD_ROOT"
if [[ ! -d "$MESA_SRC" ]]; then
  tar -xf "$TARBALL" -C "$BUILD_ROOT"
fi
# Phase 4.1 patch (idempotent; re-applied on reused trees too): a pure-KGSL
# Turnip build forces system_has_kms_drm=false ("libdrm compatibility
# hazard" for Android), which compiles the wsi_common DRM image path OUT -
# but wsi_common_wayland still assigns WSI_IMAGE_TYPE_DRM, so every native
# dmabuf swapchain dies in get_blit_type() UNREACHABLE (device-verified:
# SIGBUS PC=0x1 / debug-build assert). Our guest ships libdrm.so.2
# (GPU provision recipe), so keep libdrm linked. Upstream assumption is
# "Android has no wayland WSI"; this build has both KGSL and wayland.
sed -i 's/^    system_has_kms_drm = false$/    system_has_kms_drm = true # SpatialDesktop: KGSL Turnip + wayland WSI needs libdrm (wsi_common DRM image path)/' \
  "$MESA_SRC/meson.build"
# Phase 4.2 patch (idempotent, same reused-tree rule): fd-less Zink Kopper
# entry. Options.Zink (MESA_LOADER_DRIVER_OVERRIDE=zink) must enter the
# swrast/Kopper init instead of demanding a DRM fd; the EGLDevice bookkeeping
# takes the software path when kopper runs fd-less. Verified against locked
# Mesa 26.1.6 source; two hunks in platform_wayland.c.
if patch -p1 -d "$MESA_SRC" --dry-run -N -s -r /dev/null < "$REPO/upstream/patches/mesa/0002-wayland-fdless-zink-kopper.patch" 2>/dev/null; then
  patch -p1 -d "$MESA_SRC" -N -s -r /dev/null < "$REPO/upstream/patches/mesa/0002-wayland-fdless-zink-kopper.patch"
fi
grep -q 'disp->Options.Zink || disp->Options.ForceSoftware' "$MESA_SRC/src/egl/drivers/dri2/platform_wayland.c" || {
  echo "FATAL: fd-less kopper entry patch not applied" >&2
  exit 5
}
grep -q 'const bool fdless_kopper = dri2_dpy->kopper && dri2_dpy->fd_render_gpu < 0;' "$MESA_SRC/src/egl/drivers/dri2/platform_wayland.c" || {
  echo "FATAL: fd-less kopper EGLDevice patch not applied" >&2
  exit 5
}

MESON_OPTS=(
  -Dplatforms=wayland
  -Dvulkan-drivers=freedreno
  -Dfreedreno-kmds=kgsl
  -Dgallium-drivers=zink
  -Degl=enabled
  -Dgles2=enabled
  -Dglx=disabled
  -Dglvnd=enabled
  -Dgbm=disabled
  -Dllvm=disabled
  -Dlibunwind=disabled
  -Dspirv-tools=disabled
  -Dgallium-va=disabled
  -Dvideo-codecs=
  -Dbuild-tests=false
)

if [[ $NATIVE == 0 ]]; then
  # Wrapper pkg-config: hard-pins sysroot so meson's own env cannot leak
  # x86_64 host .pc paths into a cross build (Termux-pollution lesson).
  cat > "$BUILD_ROOT/pkg-config-arm" <<EOF
#!/bin/sh
PKG_CONFIG_SYSROOT_DIR=$SYSROOT \\
PKG_CONFIG_LIBDIR=$SYSROOT/usr/lib/pkgconfig:$SYSROOT/usr/share/pkgconfig \\
exec /usr/bin/pkg-config "\$@"
EOF
  chmod +x "$BUILD_ROOT/pkg-config-arm"
  # No --sysroot flag: Arch's aarch64-linux-gnu-gcc already targets
  # /usr/aarch64-linux-gnu for glibc; extra deps come via pkg-config
  # cflags/libs (sysroot-prefixed by the wrapper above).
  cat > /tmp/mesa-cross.ini <<'EOF'
[binaries]
c = 'aarch64-linux-gnu-gcc'
cpp = 'aarch64-linux-gnu-g++'
ar = 'aarch64-linux-gnu-ar'
strip = 'aarch64-linux-gnu-strip'
pkgconfig = '/opt/sd-build/pkg-config-arm'

[host_machine]
system = 'linux'
cpu_family = 'aarch64'
cpu = 'armv8-a'
endian = 'little'

[properties]
needs_exe_wrapper = true

[built-in options]
buildtype = 'release'
strip = true
# $ORIGIN rpath: libgallium/libEGL_mesa co-located in /opt/spatial-gpu/lib,
# no LD_LIBRARY_PATH in the guest.
c_link_args = ['-Wl,-rpath,$ORIGIN']
EOF
  MESON_SETUP_EXTRA=(--cross-file /tmp/mesa-cross.ini)
else
  cat > /tmp/mesa-native.ini <<'EOF'
[built-in options]
c_link_args = ['-Wl,-rpath,$ORIGIN']
EOF
  MESON_SETUP_EXTRA=(--native-file /tmp/mesa-native.ini)
fi

RECONF=()
if [[ -f "$MESA_BUILD/build.ninja" ]]; then
  RECONF=(--reconfigure)
fi
meson setup "$MESA_BUILD" "$MESA_SRC" "${MESON_SETUP_EXTRA[@]}" "${RECONF[@]}" "${MESON_OPTS[@]}"
ninja -C "$MESA_BUILD"
# Phase 4.1 gate: the KGSL+wayland WSI path REQUIRES libdrm (see the sed
# patch above). A build that silently dropped it produces a driver that
# crashes every dmabuf swapchain creation on device.
grep -qE "(Run-time )?[Dd]ependency libdrm.*found: YES" "$MESA_BUILD/meson-logs/meson-log.txt" || {
  echo "FATAL: libdrm not found - KGSL Turnip WSI would be broken" >&2
  exit 4
}
# --- stage + reshape ---------------------------------------------------------
rm -rf "$STAGE"
DESTDIR="$STAGE" meson install -C "$MESA_BUILD"
PREFIX="$STAGE/usr/local"

# Product set (Mesa 26 + glvnd): libEGL_mesa carries the GLESv2 dispatch too -
# there is NO libGLESv2_mesa.so in a glvnd build; the guest's glvnd
# libGLESv2.so.2 dispatcher routes to the EGL vendor.
for f in \
  "$PREFIX/lib/libvulkan_freedreno.so" \
  "$PREFIX/lib/libEGL_mesa.so"; do
  [[ -f "$f" ]] || { echo "FATAL: missing build product: $f" >&2; exit 3; }
done
compgen -G "$PREFIX/lib/libgallium*.so" > /dev/null || {
  echo "FATAL: libgallium missing in $PREFIX/lib" >&2; exit 3
}
# glvnd EGL dlopens libEGL_mesa by absolute path but does NOT prepend the
# library's own dir to the search path (unlike the Vulkan loader): without
# an $ORIGIN RUNPATH the co-located libgallium is unresolvable and the
# vendor load fails silently (device-verified, Gate 0 round). meson install
# strips build-tree rpaths, so patch the RUNPATH after install. The Vulkan
# ICD is left untouched (its loader resolves co-located deps; G3-A verified).
patchelf --set-rpath '$ORIGIN' "$PREFIX/lib/libEGL_mesa.so"
readelf -d "$PREFIX/lib/libEGL_mesa.so" | grep -q 'Library runpath: \[\$ORIGIN\]' || {
  echo "FATAL: libEGL_mesa RUNPATH is not \$ORIGIN" >&2
  exit 6
}

# ICD json: single manifest, loader-dispatched; relative library_path.
# (meson names it after the cpu: freedreno_icd.armv8-a.json)
ICD_SRC=$(compgen -G "$PREFIX/share/vulkan/icd.d/freedreno_icd.*.json" | head -1)
ICD_DST="$PREFIX/share/vulkan/icd.d/spatial_freedreno.json"
[[ -n "$ICD_SRC" ]] || { echo "FATAL: ICD manifest missing" >&2; exit 3; }
cp "$ICD_SRC" "$ICD_DST"
rm "$ICD_SRC"
python3 - "$ICD_DST" <<'EOF'
import json, sys
p = sys.argv[1]
d = json.load(open(p))
d['library_path'] = '../../../lib/libvulkan_freedreno.so'
# the loader prefers the top-level key, but keep the nested entry consistent
if 'ICD' in d and isinstance(d['ICD'], dict):
    d['ICD']['library_path'] = '../../../lib/libvulkan_freedreno.so'
json.dump(d, open(p, 'w'), indent=2)
EOF

# EGL vendor json: same relative-path dispatch through glvnd. libglvnd's
# LoadVendorFromConfigFile reads ICD.library_path ONLY (libeglvendor.c, the
# top-level key is a Vulkan-ICD convention): the nested entry must also be
# the prefix-relative path, or dlopen falls back to the guest's system
# /usr/lib/libEGL_mesa.so.0 (device-verified dispatch bug, Gate 0 round).
EGL_SRC="$PREFIX/share/glvnd/egl_vendor.d/50_mesa.json"
EGL_DST="$PREFIX/share/glvnd/egl_vendor.d/50_spatial.json"
[[ -f "$EGL_SRC" ]] || { echo "FATAL: EGL vendor manifest missing: $EGL_SRC" >&2; exit 3; }
cp "$EGL_SRC" "$EGL_DST"
rm "$EGL_SRC"
python3 - "$EGL_DST" <<'EOF'
import json, sys
p = sys.argv[1]
d = json.load(open(p))
d['library_path'] = '../../../lib/libEGL_mesa.so'
if 'ICD' in d and isinstance(d['ICD'], dict):
    d['ICD']['library_path'] = '../../../lib/libEGL_mesa.so'
json.dump(d, open(p, 'w'), indent=2)
EOF
python3 - "$EGL_DST" <<'EOF'
import json, sys
d = json.load(open(sys.argv[1]))
assert d.get('ICD', {}).get('library_path') == '../../../lib/libEGL_mesa.so', 'nested EGL vendor path'
EOF

mkdir -p "$OUT_DIR"
tar --zstd -cf "$OUT_TAR" -C "$PREFIX" .
echo "BUILD-OK: $OUT_TAR"
sha256sum "$OUT_TAR"
