#!/usr/bin/env bash
# Mesa 26.2.2 cross build for the SpatialDesktop guest GPU stack.
# Runs INSIDE a Linux host, never on the device (root AGENTS.md):
#   - x86_64 host (WSL2 archlinux): cross-compile with aarch64-linux-gnu-gcc
#     against an Arch Linux ARM aarch64 package sysroot.
#   - aarch64 host (docker archlinux:latest fallback): native build.
# All repo writes go through REPO_DIR; the Linux wrapper binds the repository
# at /work and sets it explicitly.
set -euo pipefail

REPO="${REPO_DIR:-$(cd "$(dirname "$0")/../.." && pwd)}"
# shellcheck source=../lib/apply-patch.sh
source "$REPO/scripts/lib/apply-patch.sh"
MESA_VERSION="26.2.2"
MESA_SHA256="eeb29ca7e56cfaa8e8a79538dcf834e3b18e501c31bef5145e959ea437cc4216"

TARBALL="$REPO/downloads/mesa/mesa-$MESA_VERSION.tar.xz"
OUT_DIR="$REPO/downloads/mesa-artifacts"
OUT_TAR="$OUT_DIR/gpu-mesa.tar.zst"
BUILD_ROOT="/opt/sd-build"
MESA_SRC="$BUILD_ROOT/mesa-$MESA_VERSION"
MESA_BUILD="$BUILD_ROOT/mesa-build-$MESA_VERSION"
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
# Always start from the locked tarball so the patch directory is the only delta.
rm -rf "$MESA_SRC"
tar -xf "$TARBALL" -C "$BUILD_ROOT"
apply_patches_dir "$MESA_SRC" "$REPO/upstream/patches/mesa"

# Extracting the tarball restores old header mtimes. Ninja cannot detect a
# removed patch by timestamp alone, so do not reuse objects from other inputs.
MESA_INPUT_HASH="$({
  printf 'native=%s\n' "$NATIVE"
  sha256sum "$TARBALL" "$REPO/scripts/mesa/build-in-wsl.sh" \
    "$REPO"/upstream/patches/mesa/*.patch
} | sha256sum | cut -d ' ' -f 1)"
MESA_INPUT_STAMP="$MESA_BUILD/.source-input-sha256"
if [[ ! -f "$MESA_INPUT_STAMP" ]] || [[ "$(cat "$MESA_INPUT_STAMP")" != "$MESA_INPUT_HASH" ]]; then
  rm -rf "$MESA_BUILD"
fi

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
printf '%s\n' "$MESA_INPUT_HASH" > "$MESA_INPUT_STAMP"
# 0001 keeps libdrm for KGSL+wayland WSI. A build that silently dropped it
# produces a driver that crashes every dmabuf swapchain creation on device.
grep -qE "(Run-time )?[Dd]ependency libdrm.*found: YES" "$MESA_BUILD/meson-logs/meson-log.txt" || {
  echo "FATAL: libdrm not found - KGSL Turnip WSI would be broken" >&2
  exit 4
}
# --- stage + reshape ---------------------------------------------------------
# Packaging is not a Mesa source patch: glvnd/Vulkan JSON and RUNPATH are
# rewritten on the installed prefix after meson install.
rewrite_loader_json() {
  local src="$1"
  local dst="$2"
  local lib_path="$3"
  [[ -f "$src" ]] || { echo "FATAL: loader JSON missing: $src" >&2; exit 3; }
  cp "$src" "$dst"
  rm -f "$src"
  python3 - "$dst" "$lib_path" <<'EOF'
import json, sys
path, lib = sys.argv[1], sys.argv[2]
data = json.load(open(path))
data["library_path"] = lib
icd = data.get("ICD")
if isinstance(icd, dict):
    icd["library_path"] = lib
json.dump(data, open(path, "w"), indent=2)
loaded = json.load(open(path))
assert loaded.get("library_path") == lib, "top-level loader path"
assert isinstance(loaded.get("ICD"), dict) and loaded["ICD"].get("library_path") == lib, "nested loader path"
EOF
}

reshape_mesa_prefix() {
  local prefix="$1"
  local f
  # Product set (Mesa 26 + glvnd): libEGL_mesa carries the GLESv2 dispatch too -
  # there is NO libGLESv2_mesa.so in a glvnd build; the guest's glvnd
  # libGLESv2.so.2 dispatcher routes to the EGL vendor.
  for f in \
    "$prefix/lib/libvulkan_freedreno.so" \
    "$prefix/lib/libEGL_mesa.so"; do
    [[ -f "$f" ]] || { echo "FATAL: missing build product: $f" >&2; exit 3; }
  done
  compgen -G "$prefix/lib/libgallium*.so" > /dev/null || {
    echo "FATAL: libgallium missing in $prefix/lib" >&2
    exit 3
  }
  # glvnd EGL dlopens libEGL_mesa by absolute path but does NOT prepend the
  # library's own dir to the search path (unlike the Vulkan loader): without
  # an $ORIGIN RUNPATH the co-located libgallium is unresolvable and the
  # vendor load fails silently (device-verified, Gate 0 round). meson install
  # strips build-tree rpaths, so set RUNPATH after install. The Vulkan ICD is
  # left untouched (its loader resolves co-located deps; G3-A verified).
  patchelf --set-rpath '$ORIGIN' "$prefix/lib/libEGL_mesa.so"
  readelf -d "$prefix/lib/libEGL_mesa.so" | grep -q 'Library runpath: \[\$ORIGIN\]' || {
    echo "FATAL: libEGL_mesa RUNPATH is not \$ORIGIN" >&2
    exit 6
  }

  local icd_src icd_dst egl_src egl_dst
  # meson names the ICD after the cpu: freedreno_icd.armv8-a.json
  icd_src=$(compgen -G "$prefix/share/vulkan/icd.d/freedreno_icd.*.json" | head -1)
  icd_dst="$prefix/share/vulkan/icd.d/spatial_freedreno.json"
  [[ -n "$icd_src" ]] || { echo "FATAL: ICD manifest missing" >&2; exit 3; }
  rewrite_loader_json "$icd_src" "$icd_dst" '../../../lib/libvulkan_freedreno.so'

  # libglvnd LoadVendorFromConfigFile reads ICD.library_path ONLY; a nested
  # meson default of libEGL_mesa.so.0 dlopens the guest system Mesa.
  egl_src="$prefix/share/glvnd/egl_vendor.d/50_mesa.json"
  egl_dst="$prefix/share/glvnd/egl_vendor.d/50_spatial.json"
  rewrite_loader_json "$egl_src" "$egl_dst" '../../../lib/libEGL_mesa.so'
}

rm -rf "$STAGE"
DESTDIR="$STAGE" meson install -C "$MESA_BUILD"
PREFIX="$STAGE/usr/local"
reshape_mesa_prefix "$PREFIX"

mkdir -p "$OUT_DIR"
tar --zstd -cf "$OUT_TAR" -C "$PREFIX" .
echo "BUILD-OK: $OUT_TAR"
sha256sum "$OUT_TAR"
