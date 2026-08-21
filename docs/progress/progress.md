# SpatialDesktop 进度台账

> 更新时间：2026-08-22

- 当前阶段：**Phase 6 MPV 定向收敛**。raw dmabuf 行/列哈希和完整
  1920×1080 surface 几何已排除单行拉伸、viewport 和 output enter；后者候选
  经用户复测无效后已撤回。按需还原 handoff 时序后，回归点确认为
  MPV 从正常但很卡的 SDL/OpenGL 回退切到 Turnip Wayland WSI/dma-buf L1。
  当前候选仅对 MPV 启用 Mesa software WSI：保留 Turnip/Vulkan 渲染，以
  `wl_shm` 提交最终帧，不影响 Chromium。全量 Debug 438 tasks、全部
  JVM/Rust 单测、JNI/arm64/16K Gate 已通过并覆盖安装 Debug；按用户
  要求未跑 smoke，未自动启动 Linux session/MPV。
- Phase 5 完成（G5 Debug smoke 闭合）。证据见
  `docs/research/device-validation-phase5.md`。
- Phase 4 已完成：G3-A/G3-B 在 L1 通过，G4=L2 闭死。

## 下一步

1. **用户复测同一 MPV 视频**：首先确认竖线是否消失，其次记录卡顿/
   掉帧体感。滚动、Shift+方向和 Chromium 噪音暂不处理。
2. **MediaCodec 最小真机 Gate**：QTI AVC/HEVC decoder→PICO Surface；通过后
   才落 host `media-bridge`，不尝试 guest `/dev/video*` dirty work。
3. **Release 由用户测**（agent 不代跑）：见
   `docs/research/device-validation-phase6.md`。Debug↔Release 换装需卸载重装。
4. **性能基线真机采集**：在 Linux 运行时页部署套件，终端完成一次显式安装后，
   `smoke` 已通过；下一步由用户在目视确认图形窗口后跑 `standard` 三样本。QEMU 只
   证明脚本，正式可比成绩以真机/原生 Arch 为准。

## 近期决策

- **可移植 Arch 性能基线（2026-08-22）**：APK 部署版本化脚本与固定 hash 源码，用户以
  `su` 显式执行完整 `pacman -Syu --needed`；计算/编译、内存、I/O、图形、
  持续负载可单项/分类/全套运行并生成 CSV/Markdown。同 rootfs 的 AArch64
  QEMU/PRoot 环境只用于功能 smoke，不采信性能数字。B3110 Debug 真机已完成按钮幂等
  部署、完整 Syu/依赖安装、uid 1000 非图形 smoke 及 Zink/Turnip 图形 smoke；
  glmark2/vkmark 固定 1920×1080 FIFO 三场景均为 20 分。正式 `standard`/`soak` 与
  头显目视仍未证明。Linux 全量 Debug 445 tasks 和升级后 Phase 6 smoke 均通过。

- **WSL/Linux 主机构建（2026-08-21）**：`bootstrap-linux.sh` 在项目内准备
  Linux SDK/NDK、Rust/Zig/Meson 与 Arch PRoot 构建域；`build-linux.sh` 已在
  Ubuntu 20.04 WSL2 完成 440-task Debug 全量 Gate。Linux Gradle 不再依赖
  PowerShell/Windows NDK；`.ps1` 仅保留给尚未迁移的真机自动化和历史复现。
  该结论只证明主机构建，不新增真机运行证据。
- **离线 guest-base（Phase 6）**：foot/字体/git/base-devel/pulse/yay 打进 APK，
  `RootfsManager` 宿主侧 overlay。`ensureProvisioned()` 只认 `/usr/bin/foot`。
  开终端/商店/GPU pacman 前 root 跑 `pacman-key --init --populate`（不阻塞 Syu）。
  GPU provision 仍独立（可联网）。禁止设备 Syu 当产品镜像。
  终端 uid 1000：`pacman`/`yay` 需要 `su`（默认密码 `root`）。
- **yay 仅终端**：官方 aarch64 发布包 GPL-3.0；发现视图不出现 AUR 卡片。
- **IME = Android InputConnection** + Smithay 补丁 0002 compositor-as-IME；
  不引入 fcitx/PICO 专用输入 API。
- **视频硬解可改架构**：Swan 有 QTI Codec2 AVC/HEVC/VP9/AV1；guest mpv
  不能跨 glibc/Bionic 直接用 MediaCodec。优雅路径是 host libmpv/MediaCodec
  直接输出 PICO Surface，guest 只走结构化控制/媒体 FD。
- **L1 cache 语义修正**：cache 只复用 GLES texture allocation；复用的
  Wayland buffer 每次 present 必须等 fence + 按 damage 更新。旧 6ms P95
  没有持续上传，不能再引用。
- **dma-buf sync UAPI 单一实现**：L1/L2 共用 8 字节
  `dma_buf_export_sync_file` 与 `0xC0086202`，flags 固定 RW(3)；禁止复制 ioctl
  常量，避免结构尺寸再次漂移。
- **MPV 正确性回退限于单进程**：托管包装器设
  `MESA_VK_WSI_DEBUG=sw`，Turnip 仍渲染，Mesa 以 `wl_shm` present；不全局
  改环境，不回退 Chromium。Phase 4 固色 G3 不再作为复杂视频内容正确的证据。
- **每次点击终端新 launchId**（去掉 foot 单飞拒发）。
- **guest hardlink（2026-08-18）**：SELinux `file:{link}` 拒绝；PRoot 必须
  `--link2symlink` + `PROOT_L2S_DIR` + `-b <rootfs>:<rootfs>`。
  证据见 `device-validation-phase2.md` §15。

- **G5 popup 合成（2026-08-17）**：`draw_render_elements` top-first。
- Mesa 26.1.6 + fd-less Kopper 补丁 0002；发布路径 L1。
