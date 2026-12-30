#!/usr/bin/env bash
# SBK Arch x86_64 -> Arch Linux ARM guest. Never install host or target packages.
set -euo pipefail
export LC_ALL=C
REPO="${REPO_DIR:?run scripts/build-mesa-linux.sh in SBK}"
source "$REPO/scripts/lib/arch-build-common.sh"
source "$REPO/scripts/lib/build-inputs.sh"
MESA_VERSION="$(build_input upstream.mesa.version)"
MESA_SHA256="$(build_input upstream.mesa.sha256)"

TARBALL="$REPO/downloads/mesa/mesa-$MESA_VERSION.tar.xz"
OUT_DIR="$REPO/downloads/mesa-artifacts"
OUT_TAR="$OUT_DIR/gpu-mesa.tar.zst"
BUILD_ROOT="$BUILD_ROOT/mesa"
MESA_SRC="$BUILD_ROOT/mesa-$MESA_VERSION"
MESA_BUILD="$BUILD_ROOT/mesa-build-$MESA_VERSION"
STAGE="$BUILD_ROOT/stage"

if [[ ! -f "$TARBALL" ]]; then
  echo "FATAL: source tarball missing: $TARBALL" >&2
  echo "Run: scripts/build-mesa-linux.sh" >&2
  exit 2
fi

[[ "$MESA_SHA256" =~ ^[0-9a-f]{64}$ ]] || { echo "FATAL: invalid Mesa source digest" >&2; exit 2; }
printf '%s  %s\n' "$MESA_SHA256" "$TARBALL" | sha256sum -c -
python3 - "$REPO" <<'PY'
import hashlib
import json
from pathlib import Path
import sys

root = Path(sys.argv[1])
locked = json.loads((root / "versions/manifest.json").read_text())["upstream"]["mesa"]["patches"]
patches = sorted((root / "upstream/patches/mesa").glob("*.patch"))
if not patches or [str(p.relative_to(root)) for p in patches] != [p["file"] for p in locked]:
    sys.exit("FATAL: Mesa patch series does not match manifest")
for patch, entry in zip(patches, locked):
    if hashlib.sha256(patch.read_bytes()).hexdigest() != entry["sha256"]:
        sys.exit(f"FATAL: Mesa patch hash mismatch: {patch}")
PY

for tool in meson ninja bison flex glslangValidator pkg-config wayland-scanner tar patch zstd patchelf readelf \
    aarch64-linux-gnu-{gcc,g++,ar,strip}; do
  command -v "$tool" >/dev/null || { echo "FATAL: missing SBK tool: $tool" >&2; exit 2; }
done
python3 -c 'import mako, yaml, packaging'
for probe in usr/include/wayland-client.h usr/lib/libwayland-client.so \
    usr/include/libdrm/drm.h usr/include/zstd.h usr/include/EGL/egl.h; do
  [[ -f "$SYSROOT/$probe" ]] || { echo "FATAL: prepare the fixed ARM sysroot: $probe" >&2; exit 3; }
done

# Restored mtimes cannot tell Ninja about a removed patch or changed sysroot.
mkdir -p "$BUILD_ROOT"
rm -rf "$MESA_SRC" "$MESA_BUILD" "$STAGE"
tar -xf "$TARBALL" -C "$BUILD_ROOT"
for patch in "$REPO"/upstream/patches/mesa/*.patch; do
  patch -p1 --force --fuzz=0 --no-backup-if-mismatch -d "$MESA_SRC" -i "$patch"
done
options="$(build_input upstream.mesa.mesonOptions)"
mapfile -t MESON_OPTS <<< "$options"

# SBK supplies the architecture-independent XML for wayland-scanner. A target
# SYSROOT would rewrite its pkgdatadir. All linked dependencies stay ARM-only.
cat > "$BUILD_ROOT/pkg-config-arm" <<EOF
#!/bin/sh
unset PKG_CONFIG_PATH
for arg do
  if [ "\$arg" = wayland-protocols ]; then
    unset PKG_CONFIG_SYSROOT_DIR
    PKG_CONFIG_LIBDIR=/usr/share/pkgconfig exec '$(command -v pkg-config)' "\$@"
  fi
done
PKG_CONFIG_SYSROOT_DIR='$SYSROOT' \\
PKG_CONFIG_LIBDIR='$SYSROOT/usr/lib/pkgconfig:$SYSROOT/usr/share/pkgconfig' \\
exec '$(command -v pkg-config)' "\$@"
EOF
chmod +x "$BUILD_ROOT/pkg-config-arm"
# Arch's cross GCC supplies glibc. Target dependencies use the ARM .pc files.
cat > "$BUILD_ROOT/mesa-cross.ini" <<EOF
[binaries]
c = 'aarch64-linux-gnu-gcc'
cpp = 'aarch64-linux-gnu-g++'
ar = 'aarch64-linux-gnu-ar'
strip = 'aarch64-linux-gnu-strip'
pkg-config = '$BUILD_ROOT/pkg-config-arm'

[host_machine]
system = 'linux'
cpu_family = 'aarch64'
cpu = 'armv8-a'
endian = 'little'

[properties]
needs_exe_wrapper = true
spatial_image_allocator = '$REPO/native/crates/wayland-core/spatial-image-allocator-v1.xml'

[built-in options]
buildtype = 'release'
strip = true
# \$ORIGIN rpath: libgallium/libEGL_mesa co-located in /opt/spatial-gpu/lib,
# no LD_LIBRARY_PATH in the guest.
c_link_args = ['-Wl,-rpath,\$ORIGIN']
EOF
meson setup "$MESA_BUILD" "$MESA_SRC" --wrap-mode=nofallback \
  --cross-file "$BUILD_ROOT/mesa-cross.ini" "${MESON_OPTS[@]/#/-D}"
# 0001 keeps libdrm for KGSL+wayland WSI. A build that silently dropped it
# produces a driver that crashes every dmabuf swapchain creation on device.
grep -qE "(Run-time )?[Dd]ependency libdrm.*found: YES" "$MESA_BUILD/meson-logs/meson-log.txt" || {
  echo "FATAL: libdrm not found - KGSL Turnip WSI would be broken" >&2
  exit 4
}
ninja -C "$MESA_BUILD" -j "${SPATIAL_BUILD_JOBS:-2}"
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
  [[ -f "$prefix/lib/libgallium-$MESA_VERSION.so" ]] || {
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

DESTDIR="$STAGE" meson install --no-rebuild -C "$MESA_BUILD"
PREFIX="$STAGE/usr/local"
reshape_mesa_prefix "$PREFIX"

mkdir -p "$OUT_DIR"
tar --sort=name --mtime=@0 --owner=0 --group=0 --numeric-owner --zstd -cf "$OUT_TAR.part" -C "$PREFIX" .
mv -f "$OUT_TAR.part" "$OUT_TAR"
echo "BUILD-OK: $OUT_TAR"
sha256sum "$OUT_TAR"
