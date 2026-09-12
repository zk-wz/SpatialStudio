# downloads/ 大文件下载缓存区约定

## 责任

存放构建期的大体积下载物（Arch Linux ARM rootfs、Mesa 源码 tarball、guest-base overlay 中间产物、xkb/xkbcommon tarball、AppStream 元数据缓存、工具 zip 缓存），
供 Linux fetch/build 脚本断点续传与幂等复用。

## 约定

- **手动下载完全可以**：把官方包放到下表对应子目录并核对 hash 即可，不必先跑 fetch 脚本。AI/本机构建会优先用已有本地文件。

- **本目录内容不提交 Git**（根 .gitignore + 本目录 .gitignore 双重排除；AGENTS.md 与 .gitignore 本身除外）。
- 所有大文件必须经脚本下载到 `downloads/<name>/` 固定子目录，不允许散落根目录或系统盘其它位置。
- 每个下载物必须有 SHA-256 记录：最终锁定值写入 `versions/manifest.json`。
- 转码/派生产物（.tar.zst、manifest 中间 json）也放这里；最终资产由脚本复制到 `SpatialStudio/app/*-asset/`。
- 清理：删除本目录任意内容后重跑对应 fetch/build 脚本即可自愈。

## 脚本

| 子目录 | 脚本 |
|---|---|
| `archlinuxarm/` | `scripts/fetch-rootfs-linux.sh` |
| `guest-base/` | `scripts/fetch-guest-base-linux.sh` |
| `mesa/` | `scripts/build-mesa-linux.sh`（缺失时自动获取源码） |
| `mesa-artifacts/` | `scripts/build-mesa-linux.sh` 产物 |
| `xkeyboard-config/` | `scripts/fetch-xkbdata-linux.sh` |
| `xkbcommon/` | `scripts/build-xkbcommon-linux.sh` |
| `tools/` | `scripts/bootstrap-linux.sh` 使用的项目内下载缓存 |
| `appstream/` | 商店 AppStream 元数据下载缓存（不提交 Git）。guest-base overlay 经 pacman 安装 `archlinux-appstream-data`，不预装 GUI 应用。 |

## 不得承担

- 不放任何凭据、私钥、APK 签名材料；
- 不放可提交源码（git 上游走 submodule + `upstream/patches/`）。
