# SpatialDesktop 进度台账

> 更新时间：2026-08-24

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
5. **LibreOffice 长稳态复测**：Calc 填充柄最终根因已确认并由用户真机复测通过；同一窗口
   多 surface 在一个 pacing 周期内提交时，旧代码用 `HashMap::insert` 覆盖前一批 frame
   callback，使 GTK 永久等待。现改为保留最早期限并追加全部 callback，真实现场命中多次
   `1→2` 合并且 release 后持续出帧。下一步只保留较长办公操作 soak，不再继续修改输入、
   popup、焦点或 LibreOffice 环境变量。

## 近期决策

- **Calc 填充柄最终根因闭环（2026-08-24）**：最后一次失败现场再次证明实体 release、
  grab、focus 全部闭合，但 release 后 Calc 不再 commit；严格静止坐标对照也纠正了此前
  “readback hash 改变即 client 恢复”的错误推断，因为周期 UI/强制 readback 本身会改变
  hash。代码审计发现 `pending_callbacks: HashMap<WindowId, PendingCallbacks>` 的两个写入点
  都以新批次覆盖旧批次。填充柄的主 surface/helper surface 会在 16ms 内密集提交，被丢弃
  的 `wl_callback.done` 令 GTK 永久等待；普通单 surface 拖动不易命中。修复集中为一个
  callback 入队方法，两处调用从 replace 改为 append。诊断版真机实际记录多次
  `frame_callbacks_merged(added=1,total=2)`，release 后连续出帧，用户确认问题“完美解决”。
  临时合并日志与测试 helper 已从最终代码删除，只保留必要行为和模块不变量。

- **Calc 外层焦点中断 + guest-init 单核修复（2026-08-24）**：真实物理鼠标长拖拽在
  Activity、单 seat、Smithay 三层完整到达，grab `false→true→false`；直接 Wayland
  点击仍使同一 Calc readback 改变并立即出帧。LibreOffice/GTK 和项目输入链没有卡死，
  后续实体点击是在 PICO Connect 保持系统焦点时未再命中 SpatialStudio WindowContainer。
  同现场另发现 guest-init 对成功 exec pipe 的 HUP-only 事件处理缺失，造成长驻程序期间
  单核约 90% 忙循环；已修复、全量 Linux Debug 451 tasks 通过并覆盖安装。真机 `sleep 30`
  Gate 中 guest-init 连续采样 0 tick/0.0% CPU，rootfs/home/LibreOffice 文件均保留。该
  性能缺陷会放大发热和系统压力，但不是当前焦点故障的充分根因。详见
  `docs/research/device-validation-phase6.md`。

- **点击/拖动焦点对照（2026-08-24）**：新 Calc 在 `Focused` 时，Android 全局 tap 与
  实体普通点击都能完整进入 Activity/seat/Smithay 并驱动 readback 更新；真实拖动的
  motion/release/grab 仍完整闭合，但拖动后容器只回到 `Visible`，系统焦点转至 PICO
  Connect。SDK tagged-container restore 在 focused 与 visible-but-unfocused 两种现场均
  返回 false，Android task 前置也不能恢复 Shared Space 命中；两条路径已停止。用户关闭
  PICO Connect 后，旧 Calc 虽重新取得 Android 焦点，点击/方向键仍不再出新内容；重启
  session 并使用全新 LO profile 后，Android mouse 的普通拖动和 `1、2→两格→填充柄`
  对照均能继续重绘、保持焦点。随后用户在 PICO Connect 关闭时用真实手柄再次复现，
  证明 Connect 不是必要条件；该次 release/grab 仍闭合，Calc 内部状态却不再响应直接
  点击。安装 DnD 诊断后的 Connect-on 新现场没有 `dnd_started/dnd_dropped`，末次拖动
  越过窗口左边界后 PICO 将容器降为 Hidden；直接 Wayland 点击使 hash 改变，说明这次
  是外层命中丢失。当前至少存在两种可见症状相同、恢复边界不同的状态，尚不能归并根因。

- **Smithay popup grab 缺口（2026-08-24）**：对照 Smithay 0.7 上游 anvil 后确认，旧
  `XdgShellHandler::grab` 只保存 `PopupGrab`，没有把 keyboard/pointer grab 安装到 seat，
  `PopupManager::cleanup()` 也从未周期调用；client 自销毁 popup 后 active stack 可残留。
  已补齐上游 grab 安装、冲突拒绝和 timer/destroy cleanup。Linux 全量 Debug 451 tasks
  通过并覆盖安装；真机 popup probe 已得到 `popup_grab_started`、outside dismiss 和最终
  pointer release。新 Calc 已启动，真实填充柄复测尚未完成，暂写“候选修复”而非已解决。

- **Calc click-to-focus 顺序缺口（2026-08-24）**：popup 修复版的真实填充柄现场没有
  `popup_grab_started`，禁用 GTK mouse grab 也仍复现，故 popup/GTK grab 候选已达到
  停止线。实体普通 press serial 408 先投递，PICO focus 回调约 10 ms 后才设置 Wayland
  keyboard focus；同一实例接受直接 Wayland 点击后 readback 改变，证明该现场不是 client
  内锁。现对无 pointer/keyboard 协议 grab 的 press 同步执行 click-to-focus，再投递
  `wl_pointer.button`；有 popup 等协议 grab 时不抢焦点。全量 Linux Debug 451 tasks 通过
  并覆盖安装，rootfs/home 保留；真机降焦后的定向 press 日志已证明 `seat_focus=true`
  位于 `pointer_button_detail` 之前且随后连续出帧。真实填充柄目视结果仍待用户确认，不能
  把这一定向 Gate 写成最终解决。

- **LibreOffice 预检（2026-08-23）**：Arch ARM `libreoffice-fresh 26.2.5-2` 的
  Writer/Impress/Calc 官方 QA 文件已在 Debug 真机完成中文编辑、ODF/OOXML
  保存重开、三独立 1920×1080 窗口、不同 readback 与滚动验证。三窗约 529 MiB RSS，
  2 分钟驻留无错误，只能判定“可进入体验测试”，不能判定长期稳定。Android SELinux
  阻止 `oosplash` 读 `/proc/version`，Glycin 2.1.5 的 bwrap namespace 也不兼容
  PRoot；设备私有包装器/shim 尚未产品化，禁止把降级图片隔离的测试方案直接固化。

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
