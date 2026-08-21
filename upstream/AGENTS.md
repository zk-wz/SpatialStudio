# upstream/ 开源上游源码区约定

## 责任与边界
- git 上游用 **submodule**（`smithay/`、`proot/`、`libandroid-shmem/`）；项目补丁只放 `patches/<project>/`。
- tarball（talloc）与构建缓存不提交。只提交本文件、补丁、`.gitmodules` 与 `versions/manifest.json` 登记。
- 不把参考实现当复用源码；复用必须固定来源、版本/hash、许可证并保留补丁。

## 换机

```
./scripts/sync-submodules.sh
```

`sync-submodules.sh` 会初始化 submodule、checkout 锁定 commit，并对 Smithay 应用
`patches/smithay/0001-0003`。补丁留在工作区，**不要**提交进 submodule。PRoot
补丁由 `scripts/build-proot-linux.sh` 幂等应用。

- **编译必需**
  - `smithay/`：`native/Cargo.toml` `[patch.crates-io]` 路径依赖。没有 checkout 编不出 compositor。
  - `proot/`、`libandroid-shmem/`：`scripts/build-proot-linux.sh` 交叉编译。日常只装已有 APK 时不必重编。
  - `talloc-2.4.3/`：脚本下载 tarball（不是 submodule）。
- **构建缓存**：`build/`（PRoot 中间产物，gitignored）。
- **不是产品编译输入**：`foot-1.27.0/`；产品 foot 来自 guest-base overlay。
- Mesa 源码在 `downloads/mesa/`（由 `scripts/build-mesa-linux.sh` 获取）；补丁在 `patches/mesa/`。

## 约定
- 上游改动先在 submodule 工作区验证，再生成可独立应用的 `.patch`；禁止只改克隆而不更新 `patches/`。
- 升级上游：在 submodule 里 checkout 新 commit，父仓库记录 gitlink，重跑构建与真机回归。
- PRoot 补丁顺序：0001 process_vm、0002 外部优化参数、0003 Android string 声明、0004 shmem API 声明。
- talloc 补丁 0001 是早期 Windows 构建兼容补丁；当前 Linux 主线不以它作为宿主环境要求。

## 当前上游
- `proot/`：termux/proot v5.1.107.90，commit `894e5789`，GPL-2.0。
- `libandroid-shmem/`：termux/libandroid-shmem v0.7，commit `7f0bd7e2`，BSD-3-Clause。
- `talloc-2.4.3/`：Samba talloc 2.4.3，GPL-3.0。
- `smithay/`：Smithay v0.7.0，commit `a166cf4c`，MIT；补丁 0001–0003。
- 完整 URL、SHA-256 以 `versions/manifest.json` 为准。
