# Phase 6 桌面集成调研与实现记录

> 更新时间：2026-08-18
> 范围：离线 guest-base overlay、应用中心、PackageService、Android IME、剪贴板、音频
> 真机分册：`device-validation-phase6.md`

## 1. 结论（已实现 vs 未证明）

| 项 | 状态 | 说明 |
|---|---|---|
| 离线 guest-base overlay | **已实现（构建机）** | `scripts/fetch-guest-base-linux.sh`；设备侧禁止为开终端跑 `pacman -Syu` |
| `/usr/bin/foot` extract 后即存在 | **主机单测有**；真机见 phase6 分册 | overlay 缺失则 install fail-fast |
| `/usr/local/bin/yay` | **已实现（构建脚本）** | 官方 aarch64 发布包 v13.0.1 → `/usr/local/bin/yay`；NEEDED `libalpm.so.*` 与 overlay 校验 |
| 商店 AUR | **禁止** | 发现视图文案明确；yay 只出现在终端 |
| `:app-catalog` Desktop Entry 子集 | **已实现 + 主机单测** | 恶意 Exec/`sh -c`/管道/路径穿越硬拒绝（7102） |
| PackageService + `:package-manager` | **已实现** | `protocol/package-schema/v1.md`，不升会话 `IpcVersion=6` |
| 应用中心四视图 + 多实例 foot | **已实现** | 每次点击新 `launchId` |
| Android IME + smithay 0002 | **已实现（代码）** | Shared Space 能否弹出系统键盘以真机为准 |
| 文本剪贴板双向 | **已实现（代码）** | origin extra 防循环；无焦点不读 Android 剪贴板 |
| Pulse pipe-sink → AudioTrack | **已实现（代码）** | s16le/48kHz/stereo；不用 PICO ChannelAudioComponent |
| Overlay 压缩/展开字节 | **已锁定** | 压缩 176 MiB（184868514 B），展开约 765 MiB，23949 条目；sha256 见 `versions/manifest.json` `guestBase` |
| IME 中文/密码框真机 | **未证明** | 见分册未证明项 |
| 音频延迟 / XR 共存 | **未证明** | 见分册 |

## 2. 离线 overlay 配方

构建在 WSL2 `archlinux`（与 Mesa/gpu-probes 相同），**禁止**把设备 Syu 后的 rootfs 当产品镜像。

包集合（`scripts/guest-base/build-in-wsl.sh`）：

- 终端：`foot`、`foot-terminfo`、`ttf-dejavu` 及依赖闭包
- 中文显示：`wqy-microhei`（不用 noto-cjk）
- AUR 工具链：`git`、`base-devel`（gcc/make/fakeroot/binutils 等）
- 音频：`pulseaudio` + `/etc/spatialdesktop/pulse.pa`（`module-pipe-sink` → `/run/spatialdesktop/audio.pcm`）
- yay：GitHub `yay_13.0.1_aarch64.tar.gz`，GPL-3.0；源码 offer 留 Phase 8

产物：`downloads/guest-base/guest-base.tar.zst` → APK asset `guest-base.tar.zst`。
`RootfsManager` 在 rootfs verify 之后宿主侧解开，并写入 ALPM local db（pacman `-S --noscriptlet` 装进 overlay 树）。已 READY 但缺 `/usr/bin/foot` 的旧 rootfs 在 `onStartupRecovery` 补 overlay（不删 live 树）。

`GuestProvisioner.ensureProvisioned()`：`/usr/bin/foot` 存在即 Ready；只 stage 文件。
开终端/商店/GPU 包事务前 `ensureKeyringReady()`（root、`pacman-key --init --populate archlinuxarm`）。
GPU provision 仍独立、仍可联网装 loader 包。终端 uid 1000，`pacman`/`yay` 需 `su`。

## 3. IME

- 宿主：`LinuxImeView` 标准 `InputConnection`（commit/preedit/delete）。
- Smithay 0.7.0 无 input-method-v2 时会丢 text-input 请求 → 补丁
  `upstream/patches/smithay/0002-compositor-as-text-input-ime.patch`（`set_compositor_input_method`）。
- 物理键盘继续走 xkb；无 text-input 的 client 记 `ime_fallback=key`。
- 日志只记 purpose/hint/字节，不记正文。
- PICO Spatial SDK 无 IME API。Shared Space 系统键盘弹不出则同一 InputConnection 上换应用内键盘（协议不变）——**真机未证**。

## 4. 剪贴板 / 音频

- 文本 MIME：`text/plain;charset=utf-8` / `text/plain` / `UTF8_STRING`；上限 256 KiB。
- Smithay 0.7 的 `SelectionSource::provider` 是 crate-private → 补丁
  `upstream/patches/smithay/0003-selection-source-send.patch` 公开 `send`。
- origin extra：`com.zkwz.spatialstudio.clip.origin`。Android 16 无焦点不读。
- 音频：guest Pulse `module-pipe-sink` → host FIFO → `AudioTrack` low-latency。单会话混音。麦克风不做。

## 5. 错误码（不升会话 IPC）

见 `protocol/package-schema/v1.md` 与 `protocol/control-schema/v1.md` 7000+ 表：7001–7007 / 7101–7102 / 7201–7202 / 7301。
