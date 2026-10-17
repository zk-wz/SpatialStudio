# tools/ 本地工具链目录约定

## 责任

存放项目专用的 Linux 构建依赖与交叉编译产物，包括带补丁的 host PRoot、ARM keyring/sysroot 与目标库；固定 Arch 构建域仅在无全局 pacman 的宿主或本地模拟器需要时使用。Android SDK/NDK、Java、Gradle/PICO 制品缓存、Rust/Cargo、Meson/Ninja/Zig 使用全局安装，Arch 的宿主交叉编译器和 pacman 也不在此复制第二份。

## 约定

- **本目录内容不提交 Git**（根 .gitignore + 本目录 .gitignore 双重排除；AGENTS.md 与 .gitignore 本身除外）。
- 项目专用依赖的下载放 `downloads/`，源码与产物按所属目录维护；全局工具由宿主环境管理。
- 工具解析统一经过 `scripts/lib/linux-common.sh`；本机路径覆盖只写被忽略的 `spatialstudio.local.toml`，不提交机器路径。
- 修改锁定工具或隔离构建域时更新版本/hash 与 bootstrap 逻辑，运行 `scripts/bootstrap-linux.sh` 及受影响构建。

## 不得承担

- 不放凭据、私钥、签名材料；
- 不放源码（git 上游走 submodule；tarball 源码在 `downloads/` 或 `upstream/`）。
