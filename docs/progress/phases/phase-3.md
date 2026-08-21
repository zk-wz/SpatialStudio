# Phase 3：Wayland CPU 正确性与 PICO Surface 集成

## 目标

> **状态：完成（2026-08-15）**。真机事实与踩坑结论见
> `docs/research/device-validation.md` §14。所有任务均已落地并通过退出条件中的真机项
> （首帧出图/readback hash 逐字节一致/局部 damage/输入回执/三侧关闭/100x 循环/foot 出图）。
> 延期去向：viewporter/presentation-time→Phase 4；data-device 剪贴板、text-input→Phase 6；
> popup 合成与多 toplevel 产品 UX→Phase 5；isSighted 节流→Phase 9；foot server/client A/B→Phase 9；
> 输入延迟/多光标打磨→Phase 5。release 全链路 UI 待用户头显点击闭合 G0。

## 前置条件

- Phase 2 的单 PRoot session、rootfs、控制 IPC 和日志稳定。
- G2 已证明 Smithay 可在 Android ARM64 release 应用域运行 xdg-shell/`wl_shm`，但未连接 Android Surface；本阶段不可把 probe 结果冒充集成完成。
- 此阶段建立正确性基线，不用软件路径的性能代表最终发布能力。

## 任务

### 1. Smithay 基线与 Android 构建

- 评估并固定 Smithay 0.7.x 具体版本/commit、Cargo features 和 Android 补丁；从早期 Smithay 0.5 probe 迁移，禁止长期锁旧版只为减少改动。
- 只启用需要的 Wayland frontend、renderer/EGL 和 xwayland future feature 边界；禁用 DRM/KMS/udev/libinput/X11 backend 等 Android 不适用部分。
- 把 Android EGL/ANativeWindow backend 作为本项目独立模块，尽量向上游 API 适配，不散落 `cfg(target_os="android")` 补丁。
- 建立 native build ID、panic/crash 符号化和 Rust tracing→统一日志桥。

### 2. Wayland 最小协议集

- 实现 `wl_compositor`、`wl_shm`、`xdg_wm_base`、`wl_seat`、`wl_output` 基线。
- 逐步加入 `wl_subcompositor`、viewporter、presentation/time、data-device、text-input 所需协议；每项有版本上限与资源限制。
- `XDG_RUNTIME_DIR` 位于 app 私有 runtime，socket 权限/peer UID 可控；PRoot bind 到 guest 对应路径。
- 设置 surface 尺寸、shm pool、buffer 数、单 client FD、commit 速率上限；协议错误只断开违规 client。
- 建立 `WindowModel`：Wayland object 与稳定 `windowId/launchId/appId/parentId` 解耦，处理 client 先 commit/后映射等异步顺序。

### 3. Android/PICO Surface renderer

- `spatial-window-host` 按 toplevel 请求创建 Linux 内容 Planar WindowContainer；Phase 3 先限制一个活动 toplevel，接口仍按多窗口设计。
- 监听 Android Surface create/change/destroy；把 `ANativeWindow` 生命周期通过安全句柄交给 host-renderer，不跨销毁继续使用。
- 为 `wl_shm` ARGB/XRGB buffer 实现 damage-aware 上传。正确处理 stride、像素格式、alpha、Y 方向、buffer scale/transform 和 release。
- 默认 buffer 1920×1080；空间 dp 根据运行时 density 设置。resize 先实现有界 configure/ack，不允许 configure storm。
- 主窗口毛玻璃开启，Linux 内容窗口关闭；内容 alpha/清屏不依赖 PICO 毛玻璃填充。
- `frame_callback` 仅在提交/呈现策略允许时完成；Surface 不可用、窗口不可见或失焦时节流。

### 4. 基础窗口生命周期

- 实现 `Requested → ContainerCreating → SurfaceReady → Configured → Mapped → Hidden/Closing → Closed/Failed` 状态机。
- Linux client 主动销毁、Android Activity 关闭、PICO 容器关闭、session 停止均进入同一幂等 close 流程。
- 创建失败向 client/launcher 返回可解释错误并回收资源；不留下等待永远不会出现 Surface 的 toplevel。
- Surface 重建暂停 buffer 消费并释放旧 host 资源，恢复后请求/呈现最新有效内容。

### 5. 基础输入

- 把 PICO pointer/Android MotionEvent 转为 Wayland pointer enter/motion/button/axis；坐标经 viewport/buffer transform 反算。
- 建立 xkb keymap、keyboard enter/leave、key/modifier/repeat；物理按键保留扫描码/语义，不能只发送字符。
- Phase 3 只做英文/基础快捷键和焦点；完整 Android IME/text-input 在 Phase 6。
- 输入日志只记录类型、窗口和耗时，不记录实际按键/文本。

### 6. 基线客户端

- rootfs 预装已确定的默认候选 foot/foot-terminfo（Arch Linux ARM aarch64 正式包）和自有最小测试客户端；固定版本、依赖、默认等宽字体与项目配置。
- Phase 3 每个终端使用独立 foot 进程；不先启用 server/client，避免正确性 Gate 混入共享故障域。server/client 仅在 Phase 9 A/B 后决定。
- 测试客户端支持纯色/棋盘、局部 damage、动画、resize、多个 shm buffer、异常 stride/尺寸，用于精确验证 compositor。
- 终端通过 launcher control API 启动，环境显式 `WAYLAND_DISPLAY`/`XDG_RUNTIME_DIR`，不设置 `DISPLAY` 以避免误走 X11。

## 验证

- release APK 中 Arch client 的 `wl_shm` 像素真实显示在 PICO Linux 窗口；截图/肉眼与服务端 hash 双重确认颜色、方向和 stride。
- 1920×1080 全帧和多个局部 damage 正确，静止后停止提交/回调。
- pointer、鼠标、滚轮、英文键盘、修饰键和焦点可在终端使用；输入坐标无固定方向偏差。
- 从 Linux、PICO、Android 三侧分别关闭，状态最终一致；反复 100 次无 orphan window/process/FD 明显增长。
- Surface destroy/recreate、睡眠/唤醒、Activity 重建可恢复或给出明确关闭，不崩溃。
- 协议 fuzz/资源上限基础测试：超大 shm、过多 FD、错误 ack、client 崩溃不带走 compositor。
- 记录 `wl_shm` 上传带宽/CPU frame time 作为 Phase 4 对照，不把它当最终性能验收。

## 退出条件

- G1 + G2 在同一产品 APK/进程架构内完成真实集成，而非两个 probe 的逻辑拼接。
- 一个原生 Wayland 终端窗口达到基础可交互状态。
- 证据明确区分 Bash/PTY 与 foot/Wayland：shell 可运行不能替代终端真实出图。
- WindowModel、Surface renderer、输入与日志边界可以扩展到多窗口/GPU。
- `wl_shm` 正确性和回退路径有自动回归。

## 暂不做

- 不优化成零拷贝，不用 `wl_shm` 数据宣称最终性能。
- 不支持 XWayland。
- 不完成多 toplevel/dialog/popup 产品 UX；只保证接口和状态机不阻碍 Phase 5。
- 不做完整中文 IME、剪贴板、音频（**Phase 6 落地**）。
- 终端预装曾改为设备在线 `pacman -Syu` + `pacman -S foot`（Phase 3 实现）；**Phase 6 改回 APK overlay，禁止为开终端联网 Syu**。

## 风险

- Smithay Android EGL 上游 API 变化：隔离 backend、固定 commit、维护最小 patch 并写上游差异文档。
- PICO Surface/Activity 生命周期与 Wayland 异步顺序复杂：所有转换幂等且以稳定 ID 关联，禁止裸指针跨层持有。
- 1080p CPU 上传开销大：本阶段只做正确性和基准，Phase 4 必须尽早完成 GPU Gate。
