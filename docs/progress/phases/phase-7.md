# Phase 7：可选 rootless XWayland 兼容层

## 目标

在不污染 Wayland 主架构的前提下，为确有价值的 X11-only 或 Wayland 功能不完整应用提供 rootless XWayland。该阶段不阻塞 Wayland MVP；只有“广泛 Linux 应用兼容版”或目标应用矩阵需要时才进入默认发布范围。

## 前置条件

- Phase 4 GPU/BufferBridge、Phase 5 统一 ToplevelModel、Phase 6 launcher backend policy 已稳定。
- 已用 `docs/research/x11-wayland-compatibility.md` 的矩阵列出需要 XWayland 的具体应用、版本和功能，不能仅以“可能有老应用”启动无限兼容工作。
- rootfs 构建可选择性包含 `xorg-xwayland` 和依赖，Wayland-only 模式不受影响。

## 任务

### 1. feature 与打包边界

- Rust/Gradle/runtime 分别提供 XWayland feature flag；disabled 时不启动进程、不注册 XWM、不设置 `DISPLAY`。
- 评估 Xwayland、X11 libraries、字体和 GLAMOR 增量体积/许可证；rootfs manifest 明确组件来源。
- launcher 只对 `xwayland-required`/选定 `auto` 条目设置 `DISPLAY`；Wayland 原生应用仍优先 `WAYLAND_DISPLAY`。

### 2. PRoot process adapter

- Smithay 默认 `XWayland::spawn` 要求 PATH 中可直接执行 Xwayland；本项目 guest 二进制是 glibc ELF，必须经 APK `nativeLibraryDir` 中 PRoot/loader 启动。
- 实现单一职责 adapter：接收 executable/argv/env/cwd/inherited FD，调用 PRoot 在现有 Arch session 中执行 `/usr/bin/Xwayland`。
- 保证 Wayland socket、displayfd、listenfd、wmfd 等继承且不被 close-on-exec/PRoot 重映射破坏；建立独立 FD 继承集成测试。
- 清洁 PATH/LD/ICD 环境，不让 Xwayland 误用 Android/Termux library；stdout/stderr 进入限速统一日志。
- 启动失败、display 冲突、ready 超时和退出均回收 socket/lock，不阻塞 Wayland compositor。

### 3. rootless XWM 集成

- 使用 Smithay `X11Wm`/XWayland surface helpers，不实现自有 X server。
- 异步关联 X11 window 与 `wl_surface`，处理任一先到、销毁先后、override-redirect、transient-for、title/class/pid/property 更新。
- 所有正常 X11 top-level 进入现有 ToplevelModel；dialog/parent/focus/close、PICO container 和 BufferBridge 复用 Phase 5 逻辑。
- override-redirect 菜单/tooltip 默认在父容器合成，按真实应用需要支持，不盲目空间化。
- XWM 所有 X11 通信使用异步模式，避免与 XWayland/Wayland 双协议循环死锁。

### 4. 输入、剪贴板和窗口语义

- XWayland 从 Wayland seat 接受输入；必要的 Xwayland keyboard grab/shortcuts inhibit 只按应用矩阵开放。
- X11 selection/clipboard 与 Wayland data-device/Android ClipboardManager 桥接，防止循环和正文日志。
- 处理 X11 focus、WM_DELETE_WINDOW、modal/transient、fullscreen/maximize 到空间语义的有限映射。
- 明确不支持传统 X11 WM、desktop panel/pager/system tray 的完整桌面环境角色。

### 5. GPU 路线

- 优先 XWayland GLAMOR/DRI3/Present 使用与 guest Turnip 兼容的 GPU buffer，诊断记录 renderer/extension；不把 software fallback 隐藏。
- 验证 X11 OpenGL 路径实际落到 Turnip/Zink/GLAMOR 的哪一层，并通过统一 BufferBridge 到 PICO Surface。
- 对纯 2D X11 应用和 GPU 应用分别测额外进程、内存、frame/copy 开销；与原生 Wayland同应用/同场景对照。

### 6. 安全与隔离

- 文档和诊断明确：共享 XWayland 内的 X11 clients 可按传统 X11 模型相互观察/通信，隔离弱于 Wayland。
- 默认单共享实例以兼容 clipboard/应用协作；研究每应用实例只作为高隔离可选项，不能破坏真实应用需求。
- 限制 XWayland/X11 client 资源、socket 可见范围和启动来源；不对网络暴露 X server。

## 应用验证矩阵

- xterm 或最小 Xlib/XCB client：基础窗口、输入、selection、close。
- 一个 Qt `qxcb` 应用：多窗口、dialog、菜单、IME/clipboard。
- 一个旧 GTK/X11 应用。
- 一个 Electron/Chromium 明确 XWayland 场景。
- 一个 Java AWT/Swing 代表程序（固定 JDK 版本）。
- 一个 X11 OpenGL 应用，只作路径/稳定性检查；性能使用代表 workload，不以 glxgears 分数代替。

每项记录 backend、窗口拓扑、GPU renderer、popup/dialog、输入/IME/clipboard、resize、睡眠恢复、退出和已知差异。

## 退出条件

- G6：至少目标矩阵中的高优先级 X11 应用以 rootless 窗口融入 PICO，每个 top-level 复用统一空间窗口模型。
- XWayland disabled 的 Wayland-only build/运行模式无回归、无额外常驻资源。
- PRoot adapter FD 继承、XWayland crash/restart、XWM 乱序关联有自动测试。
- 性能/内存增量在 roadmap 预算内；安全差异和不支持列表已文档化。

## 暂不做

- 不支持完整 X11 desktop environment、另一个 WM、panel/pager。
- 不追求 100% Xorg extension 兼容。
- 不为了一个低价值应用加入全局危险能力；按应用价值排序。

## 风险与止损

- FD 继承跨 PRoot 失败：制作最小 adapter probe；如果需要修改 Smithay，保持小 patch 并评估上游化。
- GLAMOR/dmabuf 与 KGSL 不兼容：允许个别 X11 2D 应用使用受控 fallback，但广泛兼容版仍必须满足性能矩阵。
- 兼容需求无边界：每项新增工作必须关联具体应用、用户价值和回归用例。

