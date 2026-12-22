# Phase 7：按应用需求增加 rootless XWayland

> 更新：2026-12-22；TODO 格式版本：1
> 阶段状态：进行中



## 目标与边界

Wayland 功能 MVP 不依赖本阶段。仅当某个高价值应用的具体版本确需 X11 时进入实施；不引入完整 Xorg/桌面环境，不用 Xvfb 绕过共享窗口/GPU 主线。

[维护格式](../todo-format.md)；[总路线图](../roadmap.md)。状态只在本文件维护。

## TODO List

- [ ] `P7-001` 确定具体 X11 应用与启动门槛
  - 状态：进行中
  - 优先级：P2
  - 依赖：P6.1-002
  - 验收：列出所需应用版本/功能/价值，验证 Wayland 不足的证据，冻结默认关闭 feature 与资源预算。
  - 进展：2026-12-22｜WPS Office 12.1.2.26885 ARM64 套件的 Qt 平台目录只有 libqxcb.so。按需启动一组卫星进程及 Xwayland，共享给该套件的入口，不在会话启动时常驻。
  - 证据：[随包安装设计](../../design/APP-CENTER-INSTALL-REQUIREMENTS.md#x11-应用随包安装)、[版本锁](../../../AppCenterServer/apps/wps-office/versions/12.1.2.26885-1.json)

- [ ] `P7-002` SRT XWayland 启动与 FD adapter
  - 状态：进行中
  - 优先级：P2
  - 依赖：P7-001
  - 验收：在现有会话继承 displayfd/listenfd/wmfd/Wayland FD，失败及时回收，保持单一 SRT session。
  - 进展：2026-12-22｜使用 xwayland-satellite 0.8.3 和 Xwayland 26.1.0。套件入口预建 Unix 监听 FD，卫星管理 WM 和显示就绪 FD，[真机显示 WPS 首次启动窗口](../../research/device-validation-phase6.md#wps-启动无窗口)，GBM 初始化失败，GPU 路径和退出回收仍待验。
  - 证据：[随包安装设计](../../design/APP-CENTER-INSTALL-REQUIREMENTS.md#x11-应用随包安装)、[版本锁](../../../AppCenterServer/apps/wps-office/versions/12.1.2.26885-1.json)

- [ ] `P7-003` 统一 XWM 与窗口生命周期
  - 状态：进行中
  - 优先级：P2
  - 依赖：P7-002
  - 验收：正常 X11 顶层进入统一 ToplevelModel；parent/menu/focus/close 与乱序关联有测试。
  - 进展：2026-12-22｜按[应用随包安装设计](../../design/APP-CENTER-INSTALL-REQUIREMENTS.md#x11-应用随包安装)核对弹出属性、可见编辑器和分组父链，区分弹出控件和嵌入对话框，字体、字号、右键与图片预览已复验，均只有一个空间窗。
  - 证据：[WPS 右键菜单](../../research/device-validation-phase6.md#wps-弹出控件和分组对话框)

- [ ] `P7-004` 实际 GPU、输入与剪贴板验证
  - 状态：进行中
  - 优先级：P2
  - 依赖：P7-003
  - 验收：目标 Qt/GTK/Electron/Java 或 GL 场景按实际需求验证；不静默软件回退，不暴露 X11 TCP。
  - 进展：2026-12-22｜按[鼠标输入设计](../../design/SPATIAL-DESKTOP.md#mouse-wheel)对照 XI2 来源，补齐 Smithay 同帧相对运动，WPS 重定位后的首格、反转和模拟触控板滚动在 Debug 通过。
  - 证据：[WPS 滚轮与图片预览](../../research/device-validation-phase6.md#wps-滚轮与图片预览)

- [ ] `P7-005` G6 与禁用模式回归
  - 状态：待办
  - 优先级：P2
  - 依赖：P7-004
  - 验收：指定 X11 应用完整功能与故障 Gate 通过，Wayland-only 无额外常驻/功能回归，记录 X11 安全差异。
  - 进展：2026-10-03｜新规划条目，尚未实施。
  - 证据：—

## 退出条件

有目标应用才激活；P7-001～005 完成并取得 G6。若本版不含 XWayland，在发布范围中明确可选排除，不能把 G6 标通过。
