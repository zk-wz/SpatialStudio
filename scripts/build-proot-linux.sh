#!/usr/bin/env bash
# Cross-build the Termux PRoot fork and loader with the Linux NDK toolchain.

set -euo pipefail
source "$(cd "$(dirname "$0")" && pwd)/lib/linux-common.sh"

optimization="${SPATIAL_PROOT_OPTIMIZATION:-O3LTO}"
case "$optimization" in
    O2) opt_flags='-O2' ;;
    O3) opt_flags='-O3' ;;
    O3LTO) opt_flags='-O3 -flto=thin' ;;
    *) die "invalid SPATIAL_PROOT_OPTIMIZATION=$optimization" ;;
esac

llvm="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin"
cc="$llvm/aarch64-linux-android35-clang"
cxx="$llvm/aarch64-linux-android35-clang++"
ar="$llvm/llvm-ar"
objcopy="$llvm/llvm-objcopy"
objdump="$llvm/llvm-objdump"
strip="$llvm/llvm-strip"
readelf_bin="$llvm/llvm-readelf"
for tool in "$cc" "$cxx" "$ar" "$objcopy" "$objdump" "$strip" "$readelf_bin"; do
    [[ -x "$tool" ]] || die "NDK tool missing: $tool"
done
require_command make
require_command python3

proot_src="$REPO_ROOT/upstream/proot"
shmem_src="$REPO_ROOT/upstream/libandroid-shmem"
talloc_src="$REPO_ROOT/upstream/talloc-2.4.3"
build_dir="$REPO_ROOT/upstream/build"
lib_dir="$build_dir/lib"
out_dir="$build_dir/proot-$optimization-linux"
jni_out="$REPO_ROOT/SpatialStudio/app/build/nativeBinaries/arm64-v8a"
mkdir -p "$lib_dir" "$out_dir" "$jni_out"

if [[ ! -f "$proot_src/src/GNUmakefile" || ! -f "$shmem_src/shmem.c" ]]; then
    bash "$REPO_ROOT/scripts/sync-submodules.sh"
fi

apply_patch_once() {
    local repo="$1"
    local patch="$2"
    if git -C "$repo" apply --check --reverse "$patch" >/dev/null 2>&1; then
        return 0
    fi
    git -C "$repo" apply --check "$patch"
    git -C "$repo" apply "$patch"
}
for patch in "$REPO_ROOT"/upstream/patches/proot/*.patch; do
    apply_patch_once "$proot_src" "$patch"
done

talloc_tgz="$DOWNLOADS_DIR/talloc/talloc-2.4.3.tar.gz"
download_file "https://www.samba.org/ftp/talloc/talloc-2.4.3.tar.gz" "$talloc_tgz" \
    "dc46c40b9f46bb34dd97fe41f548b0e8b247b77a918576733c528e83abd854dd"
if [[ ! -f "$talloc_src/buildtools/bin/waf" ]]; then
    tar -xzf "$talloc_tgz" -C "$REPO_ROOT/upstream"
fi

shmem_a="$lib_dir/libandroid-shmem.a"
if [[ ! -f "$shmem_a" || "$shmem_src/shmem.c" -nt "$shmem_a" ]]; then
    "$cc" -O2 -fPIC -I"$shmem_src" '-D_PATH_TMP="/data/local/tmp/"' \
        -c "$shmem_src/shmem.c" -o "$lib_dir/shmem.o"
    "$ar" rcs "$shmem_a" "$lib_dir/shmem.o"
fi

talloc_a="$lib_dir/libtalloc.a"
if [[ ! -f "$talloc_a" || "$talloc_src/talloc.c" -nt "$talloc_a" ]]; then
    answers="$build_dir/talloc-cross-answers.txt"
    cat > "$answers" <<'EOF'
Checking uname sysname type: "Linux"
Checking uname machine type: "dontcare"
Checking uname release type: "dontcare"
Checking uname version type: "dontcare"
Checking simple C program: OK
building library support: OK
Checking for large file support: OK
Checking for -D_FILE_OFFSET_BITS=64: OK
Checking for WORDS_BIGENDIAN: OK
Checking for C99 vsnprintf: OK
Checking for HAVE_SECURE_MKSTEMP: OK
rpath library support: OK
-Wl,--version-script support: FAIL
Checking correct behavior of strtoll: OK
Checking correct behavior of strptime: OK
Checking for HAVE_IFACE_GETIFADDRS: OK
Checking for HAVE_IFACE_IFCONF: OK
Checking for HAVE_IFACE_IFREQ: OK
Checking getconf LFS_CFLAGS: OK
Checking for large file support without additional flags: OK
Checking for working strptime: OK
Checking for HAVE_SHARED_MMAP: OK
Checking for HAVE_MREMAP: OK
Checking for HAVE_INCOHERENT_MMAP: OK
Checking getconf large file support flags work: OK
EOF
    talloc_prefix="$build_dir/talloc-prefix-linux"
    mkdir -p "$talloc_prefix"
    (
        cd "$talloc_src"
        CC="$cc" CXX="$cxx" AR="$ar" PYTHONHASHSEED=1 \
            python3 buildtools/bin/waf configure \
                --check-c-compiler=clang \
                --prefix="$talloc_prefix" \
                --disable-rpath --disable-python \
                --cross-compile --cross-answers="$answers"
        CC="$cc" CXX="$cxx" AR="$ar" PYTHONHASHSEED=1 \
            python3 buildtools/bin/waf build
    )
    mapfile -t talloc_objects < <(find "$talloc_src/bin/default" -maxdepth 1 -type f -name 'talloc*.o' -print)
    (( ${#talloc_objects[@]} > 0 )) || die "talloc build produced no objects"
    "$ar" rcs "$talloc_a" "${talloc_objects[@]}"
fi

proot_bin="$out_dir/libspatial_proot.so"
loader_bin="$out_dir/libspatial_proot_loader.so"
if [[ ! -f "$proot_bin" || "$proot_src/src/GNUmakefile" -nt "$proot_bin" ]]; then
    find "$proot_src" -type f -name '*.o' -delete
    find "$proot_src/src" -maxdepth 1 -type f -name '.check_*' \
        \( -name '*.o' -o -name '*.res' -o ! -name '*.*' \) -delete
    rm -f "$proot_src/src/proot" "$proot_src/src/build.h" "$proot_src/src/loader/loader"

    cflags="$opt_flags -Wall -Wextra -fstack-protector-strong -DWITH_LIBANDROID_SHMEM"
    # GNU make invokes the compiler through /bin/sh. Preserve the escaped
    # quotes through both layers so clang receives string-literal macros.
    cppflags="-D_FILE_OFFSET_BITS=64 -D_FORTIFY_SOURCE=2 -D_GNU_SOURCE -I. -I$proot_src/src -I$talloc_src -I$shmem_src -DARG_MAX=131072 -DVERSION=\\\"5.1.107.90-sd1\\\" -DPROOT_UNBUNDLE_LOADER=\\\"/data/app\\\""
    ldflags="-L$lib_dir -ltalloc -Wl,-z,noexecstack,-z,relro,-z,now,--build-id=sha1 -landroid-shmem -llog -landroid"
    make_args=(
        "CC=$cc"
        "LD=$cc"
        "OBJCOPY=$objcopy"
        "OBJDUMP=$objdump"
        "STRIP=$strip"
        "CFLAGS=$cflags"
        "CPPFLAGS=$cppflags"
        "LDFLAGS=$ldflags"
        "GIT=true"
        "PROOT_WITH_LIBANDROID_SHMEM=true"
        "PROOT_UNBUNDLE_LOADER=/data/app"
    )
    (
        cd "$proot_src/src"
        make "${make_args[@]}" build.h
        make "${make_args[@]}" -j"$(nproc)"
        cp proot "$proot_bin"
        cp loader/loader "$loader_bin"
    )
fi

proot_header="$($readelf_bin -h "$proot_bin")"
loader_header="$($readelf_bin -h "$loader_bin")"
grep -q 'Machine:.*AArch64' <<<"$proot_header" || die "PRoot is not AArch64"
grep -q 'Type:.*DYN' <<<"$proot_header" || die "PRoot is not PIE"
grep -q 'Machine:.*AArch64' <<<"$loader_header" || die "loader is not AArch64"
cp "$proot_bin" "$jni_out/libspatial_proot.so"
cp "$loader_bin" "$jni_out/libspatial_proot_loader.so"
log "build-proot OK: $optimization"
