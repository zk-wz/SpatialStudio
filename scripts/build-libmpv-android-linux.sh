#!/usr/bin/env bash
# Reproducible arm64 Android libmpv build for the host media bridge.

set -euo pipefail
source "$(cd "$(dirname "$0")" && pwd)/lib/linux-common.sh"

readonly MANIFEST="$REPO_ROOT/versions/manifest.json"
readonly CACHE_DIR="$DOWNLOADS_DIR/libmpv"
readonly BUILD_ROOT="$REPO_ROOT/tmp/libmpv-android-build"
readonly HOST_TOOLS_DIR="$TOOLS_DIR/libmpv-android/host"
readonly PREFIX_DIR="$TOOLS_DIR/libmpv-android/prefix/arm64"
readonly OUTPUT_DIR="$TOOLS_DIR/libmpv-android/arm64-v8a"
readonly JNI_SOURCE="$REPO_ROOT/SpatialStudio/media-bridge/src/main/cpp/spatial_media_jni.cpp"
readonly NDK_BIN="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin"
readonly TARGET_TRIPLE="aarch64-linux-android"
readonly API_LEVEL=35
readonly CC="$NDK_BIN/${TARGET_TRIPLE}${API_LEVEL}-clang"
readonly CXX="$NDK_BIN/${TARGET_TRIPLE}${API_LEVEL}-clang++"
readonly CROSS_FILE="$BUILD_ROOT/android-arm64.ini"
readonly JOBS="${SPATIAL_BUILD_JOBS:-$(nproc)}"

require_file "$MANIFEST"
require_file "$JNI_SOURCE"
require_file "$ANDROID_NDK_HOME/source.properties"
# The project Arch domain is disposable and may initially contain only the
# Mesa toolchain. Install missing host prerequisites as one full transaction.
required_commands=(curl ninja pkg-config make autoconf automake libtoolize python3 tar flock git)
if [[ "${REPO_DIR:-}" == /work ]]; then
    missing_prerequisite=0
    for command in "${required_commands[@]}"; do
        command -v "$command" >/dev/null 2>&1 || missing_prerequisite=1
    done
    if (( missing_prerequisite )); then
        pacman -Syu --needed --noconfirm base-devel git ninja pkgconf python curl util-linux
    fi
fi
for command in "${required_commands[@]}"; do
    require_command "$command"
done

# Gradle and a manual build must not mutate the same prefix concurrently.
mkdir -p "$BUILD_ROOT"
exec 9> "$BUILD_ROOT/.lock"
flock 9
for tool in "$CC" "$CXX" "$NDK_BIN/llvm-ar" "$NDK_BIN/llvm-nm" \
    "$NDK_BIN/llvm-ranlib" "$NDK_BIN/llvm-strip" "$NDK_BIN/llvm-readelf"; do
    require_file "$tool"
done

component_field() {
    local component="$1"
    local field="$2"
    python3 - "$MANIFEST" "$component" "$field" <<'PY'
import json
import sys

manifest, component, field = sys.argv[1:]
with open(manifest, encoding="utf-8") as handle:
    value = json.load(handle)["upstream"]["libmpvAndroid"]["sources"][component][field]
if not isinstance(value, (str, int, float)):
    raise SystemExit(f"non-scalar manifest field: {component}.{field}")
print(value)
PY
}

fetch_source() {
    local component="$1"
    local archive="$2"
    local url sha actual
    url="$(component_field "$component" url)"
    sha="$(component_field "$component" sha256)"
    mkdir -p "$CACHE_DIR"
    if [[ ! -f "$CACHE_DIR/$archive" ]]; then
        log "Downloading $component"
        curl -fL --retry 2 --connect-timeout 15 -o "$CACHE_DIR/$archive.tmp" "$url"
        mv "$CACHE_DIR/$archive.tmp" "$CACHE_DIR/$archive"
    fi
    actual="$(sha256sum "$CACHE_DIR/$archive" | awk '{print $1}')"
    [[ "$actual" == "$sha" ]] || die "$component SHA-256 mismatch: $actual"
}

extract_source() {
    local component="$1"
    local archive="$2"
    local destination="$BUILD_ROOT/src/$component"
    local expected_sha
    expected_sha="$(component_field "$component" sha256)"
    if [[ ! -f "$destination/.spatial-extracted" ]] || \
        [[ "$(<"$destination/.spatial-extracted")" != "$expected_sha" ]]; then
        rm -rf "$destination"
        mkdir -p "$destination"
        tar -xf "$CACHE_DIR/$archive" -C "$destination" --strip-components=1
        printf '%s\n' "$expected_sha" > "$destination/.spatial-extracted"
    fi
}

build_meson() {
    local component="$1"
    shift
    local source="$BUILD_ROOT/src/$component"
    local build="$BUILD_ROOT/build/$component"
    if [[ ! -f "$build/.spatial-installed" ]]; then
        rm -rf "$build"
        "${MESON[@]}" setup "$build" "$source" --cross-file "$CROSS_FILE" "$@"
        ninja -C "$build" -j"$JOBS"
        DESTDIR="$PREFIX_DIR" ninja -C "$build" install
        touch "$build/.spatial-installed"
    fi
}

build_autotools() {
    local component="$1"
    shift
    local source="$BUILD_ROOT/src/$component"
    local build="$BUILD_ROOT/build/$component"
    if [[ ! -f "$build/.spatial-installed" ]]; then
        rm -rf "$build"
        mkdir -p "$build"
        if [[ ! -x "$source/configure" ]]; then
            (cd "$source" && autoreconf -fiv)
        fi
        (cd "$build" && "$source/configure" \
            --host="$TARGET_TRIPLE" --prefix=/usr/local --with-pic "$@")
        make -C "$build" -j"$JOBS"
        make -C "$build" DESTDIR="$PREFIX_DIR" install
        touch "$build/.spatial-installed"
    fi
}

readonly -a SOURCES=(
    "meson:meson-1.11.0.tar.gz"
    "gperf:gperf-3.3.tar.gz"
    "libplacebo:libplacebo-7.360.1.tar.gz"
    "glad:glad-73db193f.tar.gz"
    "jinja:jinja-15206881.tar.gz"
    "markupsafe:markupsafe-297fc8e3.tar.gz"
    "fast_float:fast_float-97b54ca9.tar.gz"
    "mpv:mpv-0.41.0.tar.gz"
    "ffmpeg:ffmpeg-9.0.1.tar.xz"
    "libass:libass-0.17.5.tar.gz"
    "freetype:freetype-2.14.3.tar.gz"
    "fribidi:fribidi-1.0.16.tar.xz"
    "harfbuzz:harfbuzz-14.3.1.tar.xz"
    "libunibreak:libunibreak-7.0.tar.gz"
    "libxml2:libxml2-2.15.3.tar.gz"
    "fontconfig:fontconfig-2.18.2.tar.gz"
)

for entry in "${SOURCES[@]}"; do
    component="${entry%%:*}"
    archive="${entry#*:}"
    fetch_source "$component" "$archive"
    extract_source "$component" "$archive"
done

readonly -a MESON=(python3 "$BUILD_ROOT/src/meson/meson.py")
"${MESON[@]}" --version | grep -qx '1\.11\.0' || die "project Meson 1.11.0 unavailable"

# Content hashes only: invocation via an absolute vs relative script path is identical.
build_id="$(sha256sum "$0" "$MANIFEST" "$ANDROID_NDK_HOME/source.properties" | awk '{print $1}' | sha256sum | awk '{print $1}')"
if [[ ! -f "$BUILD_ROOT/.spatial-build-id" ]] || \
    [[ "$(<"$BUILD_ROOT/.spatial-build-id")" != "$build_id" ]]; then
    rm -rf "$BUILD_ROOT/build" "$PREFIX_DIR" "$OUTPUT_DIR" "$HOST_TOOLS_DIR"
    mkdir -p "$BUILD_ROOT/build"
    printf '%s\n' "$build_id" > "$BUILD_ROOT/.spatial-build-id"
fi

if [[ ! -x "$HOST_TOOLS_DIR/bin/gperf" ]]; then
    rm -rf "$BUILD_ROOT/build/gperf-host"
    mkdir -p "$BUILD_ROOT/build/gperf-host" "$HOST_TOOLS_DIR"
    (
        cd "$BUILD_ROOT/build/gperf-host"
        "$BUILD_ROOT/src/gperf/configure" --prefix="$HOST_TOOLS_DIR"
    )
    make -C "$BUILD_ROOT/build/gperf-host" -j"$JOBS"
    make -C "$BUILD_ROOT/build/gperf-host" install
fi
export PATH="$HOST_TOOLS_DIR/bin:$PATH"

mkdir -p "$BUILD_ROOT/build" "$PREFIX_DIR" "$OUTPUT_DIR"
[[ -e "$PREFIX_DIR/usr" ]] || ln -s . "$PREFIX_DIR/usr"
[[ -e "$PREFIX_DIR/local" ]] || ln -s . "$PREFIX_DIR/local"

cat > "$CROSS_FILE.tmp" <<EOF
[built-in options]
buildtype = 'release'
default_library = 'static'
wrap_mode = 'nodownload'
prefix = '/usr/local'
c_args = ['-fPIC']
cpp_args = ['-fPIC']
c_link_args = ['-Wl,-O1,--icf=safe', '-Wl,-z,max-page-size=16384']
cpp_link_args = ['-Wl,-O1,--icf=safe', '-Wl,-z,max-page-size=16384']

[binaries]
c = '$CC'
cpp = '$CXX'
ar = '$NDK_BIN/llvm-ar'
nm = '$NDK_BIN/llvm-nm'
ranlib = '$NDK_BIN/llvm-ranlib'
strip = '$NDK_BIN/llvm-strip'
pkgconfig = 'pkg-config'
pkg-config = 'pkg-config'

[host_machine]
system = 'android'
cpu_family = 'aarch64'
cpu = 'armv8-a'
endian = 'little'
EOF
if ! cmp -s "$CROSS_FILE.tmp" "$CROSS_FILE"; then
    mv "$CROSS_FILE.tmp" "$CROSS_FILE"
else
    rm "$CROSS_FILE.tmp"
fi

export CC CXX
export AR="$NDK_BIN/llvm-ar"
export NM="$NDK_BIN/llvm-nm"
export RANLIB="$NDK_BIN/llvm-ranlib"
export STRIP="$NDK_BIN/llvm-strip"
export PKG_CONFIG_SYSROOT_DIR="$PREFIX_DIR"
export PKG_CONFIG_LIBDIR="$PREFIX_DIR/lib/pkgconfig"
export CFLAGS="-fPIC"
export CXXFLAGS="-fPIC"
export LDFLAGS="-Wl,-O1,--icf=safe -Wl,-z,max-page-size=16384"

build_meson freetype \
    -Dbrotli=disabled -Dbzip2=disabled -Dpng=disabled -Dharfbuzz=disabled \
    -Dtests=disabled
build_meson fribidi -Ddocs=false -Dbin=false -Dtests=false
build_meson harfbuzz \
    -Dtests=disabled -Ddocs=disabled \
    -Dfreetype=disabled -Dglib=disabled -Dgobject=disabled -Dcairo=disabled \
    -Dicu=disabled -Draster=disabled -Dvector=disabled -Dsubset=disabled
build_autotools libunibreak --enable-static --disable-shared
build_meson libxml2 \
    -Dminimum=true -Dpush=enabled -Dreader=enabled -Dsax1=enabled \
    -Diso8859x=enabled -Dpattern=enabled -Dpython=disabled
build_meson fontconfig \
    -Dtests=disabled -Ddoc=disabled -Dtools=disabled -Dnls=disabled \
    -Dxml-backend=libxml2
build_autotools libass \
    --enable-static --disable-shared --enable-libunibreak --enable-fontconfig

for submodule in glad jinja markupsafe fast_float; do
    rm -rf "$BUILD_ROOT/src/libplacebo/3rdparty/$submodule"
    cp -a "$BUILD_ROOT/src/$submodule" "$BUILD_ROOT/src/libplacebo/3rdparty/$submodule"
done
build_meson libplacebo \
    -Dvulkan=disabled -Dopengl=enabled -Dgl-proc-addr=enabled \
    -Dd3d11=disabled -Dglslang=disabled -Dshaderc=disabled \
    -Dlcms=disabled -Ddovi=disabled -Dlibdovi=disabled \
    -Dunwind=disabled -Dxxhash=disabled \
    -Ddemos=false -Dtests=false -Dbench=false -Dfuzz=false
# Meson does not propagate Android's C++ runtime for this static dependency.
if ! grep -q '^Libs:.*-lc++_shared' "$PREFIX_DIR/lib/pkgconfig/libplacebo.pc"; then
    sed -i '/^Libs:/ s/$/ -lc++_shared/' "$PREFIX_DIR/lib/pkgconfig/libplacebo.pc"
fi

ffmpeg_source="$BUILD_ROOT/src/ffmpeg"
ffmpeg_build="$BUILD_ROOT/build/ffmpeg"
if [[ ! -f "$ffmpeg_build/.spatial-installed" ]]; then
    rm -rf "$ffmpeg_build"
    mkdir -p "$ffmpeg_build"
    (
        cd "$ffmpeg_build"
        "$ffmpeg_source/configure" \
            --target-os=android --enable-cross-compile \
            --cross-prefix="$TARGET_TRIPLE-" --cc="$CC" --cxx="$CXX" \
            --ar="$AR" --nm="$NM" --ranlib="$RANLIB" --strip="$STRIP" \
            --pkg-config=pkg-config --arch=aarch64 --cpu=armv8-a \
            --prefix=/usr/local \
            --extra-cflags="-I$PREFIX_DIR/include -fPIC" \
            --extra-ldflags="-L$PREFIX_DIR/lib $LDFLAGS" \
            --enable-jni --enable-mediacodec --disable-vulkan \
            --disable-static --enable-shared --enable-pic \
            --disable-gpl --disable-version3 --disable-nonfree \
            --disable-stripping --disable-doc --disable-programs \
            --disable-avdevice --disable-network --disable-autodetect \
            --disable-protocols --enable-protocol=file,fd \
            --disable-muxers --disable-encoders --disable-devices
    )
    make -C "$ffmpeg_build" -j"$JOBS"
    make -C "$ffmpeg_build" DESTDIR="$PREFIX_DIR" install
    touch "$ffmpeg_build/.spatial-installed"
fi

mpv_build="$BUILD_ROOT/build/mpv"
if [[ ! -f "$mpv_build/.spatial-installed" ]]; then
    rm -rf "$mpv_build"
    "${MESON[@]}" setup "$mpv_build" "$BUILD_ROOT/src/mpv" --cross-file "$CROSS_FILE" \
        --default-library=shared \
        -Dlibmpv=true -Dcplayer=false -Dgpl=false -Dbuild-date=false \
        -Dmanpage-build=disabled -Dtests=false \
        -Dlua=disabled -Djavascript=disabled -Dcplugins=disabled \
        -Dlibarchive=disabled -Dlibbluray=disabled \
        -Dcdda=disabled -Ddvdnav=disabled -Ddvbin=disabled \
        -Dvulkan=disabled -Dshaderc=disabled \
        -Dspirv-cross=disabled -Dwayland=disabled -Dx11=disabled \
        -Ddrm=disabled -Dgbm=disabled -Degl=disabled -Degl-android=enabled \
        -Dgl=enabled -Dplain-gl=disabled \
        -Daudiotrack=enabled -Daaudio=disabled -Dopensles=enabled \
        -Dalsa=disabled -Dpulse=disabled -Dpipewire=disabled \
        -Dandroid-media-ndk=enabled -Diconv=disabled
    ninja -C "$mpv_build" -j"$JOBS"
    DESTDIR="$PREFIX_DIR" ninja -C "$mpv_build" install
    touch "$mpv_build/.spatial-installed"
fi

for feature in GPL JAVASCRIPT LUA CPLUGINS; do
    grep -qx "#define HAVE_$feature 0" "$mpv_build/config.h" || die "unexpected mpv feature: $feature"
done
for feature in GPL VERSION3 NONFREE NETWORK; do
    grep -qx "#define CONFIG_$feature 0" "$ffmpeg_build/config.h" || die "unexpected FFmpeg feature: $feature"
done

rm -rf "$OUTPUT_DIR.tmp"
mkdir -p "$OUTPUT_DIR.tmp"
for library in libmpv libavcodec libavformat libavfilter libavutil libswresample libswscale; do
    candidate="$(find -L "$PREFIX_DIR/lib" -maxdepth 1 -type f -name "$library.so*" | sort | tail -n 1)"
    [[ -n "$candidate" ]] || die "built library missing: $library"
    cp "$candidate" "$OUTPUT_DIR.tmp/$library.so"
done
cp "$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/sysroot/usr/lib/aarch64-linux-android/libc++_shared.so" \
    "$OUTPUT_DIR.tmp/libc++_shared.so"

"$CXX" -shared -fPIC -std=c++20 \
    -I"$PREFIX_DIR/include" -L"$PREFIX_DIR/lib" \
    -Wl,--no-undefined -Wl,-O1,--icf=safe -Wl,-z,max-page-size=16384 \
    -Wl,-soname,libspatial_media.so \
    "$JNI_SOURCE" -lmpv -lavcodec -llog -landroid -lc++_shared \
    -o "$OUTPUT_DIR.tmp/libspatial_media.so"

for library in "$OUTPUT_DIR.tmp"/*.so; do
    "$NDK_BIN/llvm-strip" --strip-unneeded "$library"
done

for library in "$OUTPUT_DIR.tmp"/*.so; do
    "$NDK_BIN/llvm-readelf" -h "$library" | grep -q 'Machine:.*AArch64' || \
        die "not AArch64: $library"
    while IFS= read -r load; do
        [[ "$load" =~ 0x4000[[:space:]]*$ ]] || die "LOAD alignment != 0x4000: $library: $load"
    done < <("$NDK_BIN/llvm-readelf" -l "$library" | grep -E '^[[:space:]]*LOAD')
done

rm -rf "$OUTPUT_DIR"
mv "$OUTPUT_DIR.tmp" "$OUTPUT_DIR"
(cd "$OUTPUT_DIR" && sha256sum ./*.so > SHA256SUMS)

notices_dir="$TOOLS_DIR/libmpv-android/notices/third-party/libmpv"
mkdir -p "$notices_dir"
for entry in \
    mpv:Copyright mpv:LICENSE.LGPL ffmpeg:LICENSE.md ffmpeg:COPYING.LGPLv2.1 \
    libplacebo:LICENSE libass:COPYING freetype:LICENSE.TXT freetype:docs/FTL.TXT \
    fribidi:COPYING harfbuzz:COPYING libunibreak:LICENCE libxml2:Copyright \
    fontconfig:COPYING glad:LICENSE fast_float:LICENSE-MIT; do
    component="${entry%%:*}"
    license_file="${entry#*:}"
    cp "$BUILD_ROOT/src/$component/$license_file" "$notices_dir/$component-${license_file##*/}"
done
cp "$MANIFEST" "$notices_dir/versions-manifest.json"
log "libmpv Android build OK: $OUTPUT_DIR"
