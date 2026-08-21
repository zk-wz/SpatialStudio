# tools/ 本地工具链目录约定

## 责任

存放构建期需要的 Linux 宿主工具和项目私有缓存，包括 Android SDK/NDK、Gradle
home、Rust/Cargo、Zig、Arch Linux 构建环境、host PRoot 以及 Meson/Ninja
环境。由 `scripts/bootstrap-linux.sh` 按 `versions/manifest.json` 初始化和校验；
构建脚本缺文件时才会触发对应准备步骤。

## 约定

- **本目录内容不提交 Git**（根 .gitignore + 本目录 .gitignore 双重排除；AGENTS.md 与 .gitignore 本身除外）。
- 下载在项目目录内完成（`tools/`、缓存 zip 可在 `downloads/tools/`），不往系统盘或用户目录散落文件。
- 脚本引用工具时用相对本仓库的路径；`CARGO_HOME` 用 `tools/cargo-home`。
- 升级工具 = 更新版本号/hash 和 bootstrap 逻辑，重跑
  `scripts/bootstrap-linux.sh` 与依赖它的构建。

## 不得承担

- 不放凭据、私钥、签名材料；
- 不放源码（git 上游走 submodule；tarball 源码在 `downloads/` 或 `upstream/`）。
