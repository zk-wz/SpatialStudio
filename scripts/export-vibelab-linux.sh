#!/usr/bin/env bash
# 只从提交生成，不写开发树的子模块、交叉编译目录和 Gradle 输出。
set -euo pipefail
source "$(cd "$(dirname "$0")" && pwd)/lib/linux-common.sh"
[[ $# == 2 && $1 == --out ]] || die 'usage: scripts/export-vibelab-linux.sh --out <new-directory>'
out=$(realpath -m -- "$2")
[[ ! -e "$2" && ! -L "$2" ]] || die '输出目录已存在，请选择新目录'
cd "$REPO_ROOT"
[[ -z $(git status --porcelain --ignore-submodules=dirty) ]] || die '请先提交开发树的改动'
source_root=$REPO_ROOT
sha=$(git rev-parse HEAD)
mkdir -p tmp
stage=$(mktemp -d "$REPO_ROOT/tmp/vibelab-producer.XXXXXXXX")
trap 'rm -rf -- "$stage"' EXIT
git clone -q --local --no-checkout --no-recurse-submodules . "$stage"
cd "$stage"
git switch -q --detach "$sha"
for name in smithay proot; do
    local_repo="$source_root/upstream/$name"
    if [[ -e "$local_repo/.git" ]]; then
        git config "submodule.upstream/$name.url" "$local_repo"
    fi
done
mkdir -p tmp tools downloads/{guest-audio,usvg,xkbcommon,build-sysroot}
unset CARGO_TARGET_DIR ZIG_GLOBAL_CACHE_DIR
source scripts/lib/linux-common.sh
configure_java_proxy
GIT_ALLOW_PROTOCOL=file:https bash scripts/sync-submodules.sh
old="$source_root/upstream/smithay"
if [[ -e "$old/.git" ]]; then
    git -C "$old" diff --binary HEAD >tmp/local.diff
    git -C upstream/smithay diff --binary HEAD >tmp/replay.diff
    if [[ -s tmp/local.diff ]]; then
        cmp -s tmp/local.diff tmp/replay.diff || die 'Smithay 工作树与锁定补丁重放不符，请先固化差异'
    fi
    [[ -z $(git -C "$old" ls-files --others --exclude-standard) ]] || die 'Smithay 存在未固化的新文件'
fi
if [[ -e "$source_root/upstream/proot/.git" ]] && ! git -C "$source_root/upstream/proot" diff --quiet HEAD; then
    log '主机 PRoot 有本地修改，不作为发布输入，保留原工作树'
fi
if ! command -v pacman >/dev/null; then
    ln -s "$source_root/tools/host-proot" "$source_root/tools/arch-host" tools/
fi
# 仅复用下载文件；软链接、构建树和 sysroot 不作为缓存复制。
shopt -s nullglob
for file in "$source_root"/downloads/{guest-audio/*.deb,usvg/*.crate,xkbcommon/*.tar.xz,archlinuxarm/ArchLinuxARM-*.tar.gz,build-sysroot/ArchLinuxARM-*.tar.gz,build-sysroot/environment-patch-*.tar}; do
    [[ ! -L "$file" ]] || continue
    folder=$(basename "$(dirname "$file")")
    cp --reflink=auto "$file" "downloads/${folder/archlinuxarm/build-sysroot}/"
done
bash scripts/prepare-arm-sysroot-linux.sh
# 在解包前核对固定上游源码，开发侧现有的 xkbcommon 校验仍由原脚本执行。
mapfile -t usvg < <(python3 -c 'import json; u=json.load(open("versions/manifest.json"))["upstream"]["usvg"]; print(u["version"],u["url"],u["sha256"],sep="\n")')
crate="downloads/usvg/usvg-${usvg[0]}.crate"
download_file "${usvg[1]}" "$crate"
printf '%s  %s\n' "${usvg[2]}" "$crate" | sha256sum -c -
export RUSTFLAGS="--remap-path-prefix=$stage=/src --remap-path-prefix=$CARGO_HOME=/cargo --remap-path-prefix=$RUSTUP_HOME=/rustup"
bash SpatialStudio/gradlew -p SpatialStudio prepareVibeLabRelease --no-build-cache --console=plain
git diff --exit-code --quiet HEAD -- native/Cargo.lock || die '生产过程中 Cargo.lock 变化，请先锁定依赖'
python3 scripts/vibelab/export.py "$out"
