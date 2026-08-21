# tools/ 本地工具链目录约定

## 责任

存放构建期需要的宿主工具（zig、cargo-zigbuild、meson/ninja venv、winflexbison）。
可由 `scripts/fetch-tools.ps1` 拉取，**也可以手动**把官方 zip/venv 放到本目录（hash 见 `versions/manifest.json`）。构建脚本缺文件时才会尝试 fetch。

## 约定

- **本目录内容不提交 Git**（根 .gitignore + 本目录 .gitignore 双重排除；AGENTS.md 与 .gitignore 本身除外）。
- 下载在项目目录内完成（`tools/`、缓存 zip 可在 `downloads/tools/`），不往系统盘或用户目录散落文件。
- 脚本引用工具时用相对本仓库的路径；`CARGO_HOME` 用 `tools/cargo-home`。
- 升级工具 = 更新版本号/hash + 重跑 `fetch-tools.ps1 -Force` 与依赖它的构建。

## 不得承担

- 不放凭据、私钥、签名材料；
- 不放源码（git 上游走 submodule；tarball 源码在 `downloads/` 或 `upstream/`）。
