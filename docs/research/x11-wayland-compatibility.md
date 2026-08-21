# Wayland、X11 与 XWayland 兼容性论证

> 更新时间：2026-08-14  
> 结论适用范围：Android 16 PICO XR 宿主 + PRoot Arch Linux ARM + Smithay + 每个 Linux toplevel 对应一个空间窗口

## 1. 结论

1. **存在仍然只支持 X11、默认走 X11，或在 Wayland 下功能不完整的 Linux 应用。** 典型来源包括停止维护的老工具包、自绘 Xlib/XCB 应用、部分 Java AWT/Swing 版本、旧 Electron/Chromium、依赖 X11 全局窗口/输入能力的软件和部分专有程序。
2. **现代 GTK、Qt、SDL、Electron 等主流工具链已经具有 Wayland backend，但“工具包支持”不等于每个应用都已正确启用和测试。** 应用打包方式、运行参数、插件和版本都会影响结果。
3. **成熟 Wayland compositor 通常不是自己重新实现 X11，而是集成 XWayland。** XWayland 是 Xorg 源码中的完整 X server，同时作为 Wayland client 运行；rootless 模式可把每个 X11 窗口融入 Wayland 窗口管理。
4. 本项目采用 **Wayland-first + 后续可选 rootless XWayland**。纯 X11/Xvfb 不进入产品主链；XWayland 不阻塞 Wayland MVP，但若产品要宣称广泛 Linux GUI 应用兼容，就应在真实应用矩阵证明后纳入相应发布层级。

## 2. 为什么老应用仍可能依赖 X11

Wayland 已是主流 Linux 桌面的现代方向，但它并不是在客户端侧透明替换 X11。应用必须通过工具包的 Wayland backend，或直接实现 Wayland 协议。以下情况会使应用仍依赖 X11：

- 应用直接调用 Xlib/XCB、GLX、XInput、XTest、XShape、XEmbed 等接口；
- 应用使用没有 Wayland backend 的旧工具包或旧运行时；
- 应用依赖读取/操控其它窗口、全局坐标、全局热键、输入注入等 X11 模型，而 Wayland 出于隔离和 compositor policy 不提供等价的任意全局能力；
- Wayland backend 存在但未随发行包安装，例如 Qt 的 Wayland platform plugin；
- 应用为了窗口定位、程序化聚焦/移动或某些插件行为主动选择 X11。Electron 官方就说明，一些在 Wayland 受限的窗口控制需求可通过 `--ozone-platform=x11` 转到 XWayland；
- 专有应用的 Linux 版本长期不更新，或仅在 Xorg/XWayland 环境完成厂商测试。

因此“只支持 Wayland”可以做出可用 MVP，却不能等同于“兼容常见 Linux 桌面应用的完整产品”。兼容范围必须由目标应用清单定义，而不是凭桌面生态总体趋势推断。

## 3. 主流工具包现状

|生态|官方能力|本项目含义|
|---|---|---|
|GTK 4|Linux 上 Wayland backend 默认可用，可用 `GDK_BACKEND=wayland` 选择；也可构建 X11 backend|现代 GTK 应用优先作为 Wayland 原生验收对象|
|Qt 5/6|QPA 分别有 `qwayland` 与 `qxcb` plugin，可通过 `QT_QPA_PLATFORM` 选择/回退|rootfs 必须安装 Wayland plugin；不能只装 Qt 基础包就判定支持|
|Electron/Chromium|现代 Ozone 支持 Wayland，但版本和特性差异较大，部分窗口能力仍建议 XWayland|应用目录记录 backend 参数，按具体版本验证|
|SDL/GLFW/winit|现代版本普遍有 Wayland backend，同时通常保留 X11 backend|图形 demo/游戏必须记录实际 backend，避免把 XWayland 误当原生 Wayland|
|Java AWT/Swing|Wayland 原生支持随 JDK/发行版推进，旧版本常依赖 X11|Java 是 XWayland 高价值测试类别，但不在最早 GPU Gate 中扩张范围|

GTK 官方资料：[Using GTK with Wayland](https://docs.gtk.org/gtk4/wayland)、[GTK backends](https://docs.gtk.org/gtk4/running.html)。Qt 官方资料：[QPA plugins](https://doc.qt.io/qt-6/qpa.html)、[Wayland and Qt](https://doc.qt.io/qt-6.8/wayland-and-qt.html)。Electron 的窗口差异见 [BrowserWindow platform notices](https://www.electronjs.org/docs/latest/api/browser-window)。

## 4. 成熟 Wayland compositor 如何兼容 X11

Wayland 官方明确建议 compositor 使用 XWayland，而不是直接在 compositor 中实现 X11。原因是 X11 与 Wayland 差异很大，直接兼容等价于编写真实 X server，工作量不可控。[Wayland X11 Application Support](https://wayland.freedesktop.org/docs/book/Xwayland.html)

rootless XWayland 的关系为：

```mermaid
flowchart LR
    XA["X11 application"] -->|"X11 protocol"| XW["XWayland X server"]
    XW -->|"Wayland client / wl_surface"| C["Smithay compositor"]
    C -->|"X11 XWM connection"| XW
    C --> M["Unified ToplevelModel"]
    M --> P["PICO Planar WindowContainer"]
```

关键点：

- XWayland 处理 X11 请求，但不直接驱动显示器和输入设备；输出和输入经过 Wayland compositor。
- rootless 模式下每个 X11 window 可成为一等窗口，而不是被困在一个“Linux 桌面大窗口”里。
- compositor 内的 XWM 负责 X11 window state，并把它与 Wayland window management 关联。
- X11 window 与 `wl_surface` 位于两条异步协议流，关联事件可能乱序，状态机必须处理先后两种情况。
- 通常使用一个共享 XWayland 实例，因为 X11 应用常假定能通过 X server 相互通信；代价是 X11 client 间没有 Wayland 式隔离。
- XWayland 并不承诺 100% Xorg 兼容，传统 desktop pager、panel、另一个 X11 WM 等桌面组件不适合作为本项目支持目标。

Smithay 0.7 提供 `XWayland` 启动、X11Wm 和 surface 关联辅助，但仍需要产品自己的窗口 policy。[Smithay XWayland API](https://smithay.github.io/smithay/smithay/xwayland/struct.XWayland.html)

## 5. 本架构下 Wayland 相对纯 X11 的优势

### 5.1 空间窗口语义

本项目最核心的需求是“一个 Linux 顶层窗口对应一个 PICO 空间窗口”。Wayland 的 `xdg_toplevel`、`xdg_popup`、parent、app_id 和 surface commit 已经是合成器直接观察的对象。纯 X11 则需要完整 X server 和 WM，通过 ICCCM/EWMH、override-redirect、reparenting 和 Composite 等机制重建同样的业务模型。

### 5.2 XR 输入与变换

PICO 空间系统掌握窗口姿态、焦点和输入射线。Wayland compositor 本来就负责从自己的 scene/window model 选择接收输入的 surface，并做坐标变换。X11 server 与外部 compositor 分离时，更容易出现“X server 不知道最终变换”的中间层问题。Wayland 官方架构也把减少这类中间角色作为设计出发点。[Wayland Architecture](https://wayland.freedesktop.org/docs/book/Architecture.html)

### 5.3 帧调度和资源公平

Wayland client 通过 damage、frame callback、buffer release 与 compositor 协作。对 XR 设备而言，宿主可针对可见、遮挡、失焦和后台窗口独立节流。纯 X11 也能通过扩展实现高效路径，但要组合更多 server/WM/compositor/capture 机制，本项目没有必要承担这套主架构。

### 5.4 GPU 缓冲

Wayland 的 linux-dmabuf、EGL Wayland WSI 和 Vulkan WSI 更贴近“client 产出 buffer，宿主导入/合成”的方向。它不保证自动零拷贝：如果 guest 和 Android vendor driver 没有共同 format/modifier/fence 路径，仍会回退到 GPU 或 CPU copy。优势是缓冲生命周期与 surface 语义更直接，而不是省略 G4 工程工作。

### 5.5 安全边界

Wayland client 默认不能任意读取或注入其它 client 的内容/输入。共享 XWayland 实例内部仍遵循 X11 信任模型，因此 X11 client 间隔离较弱。对本项目来说，这也是把 XWayland 做成可选模块、明确标识兼容模式的理由。

## 6. 性能结论

不能简单声称“Wayland 一定比 X11 快”。在本设备上真正决定性能的是：

- Turnip KGSL 的 Wayland WSI 与 Zink 是否真实工作；
- client buffer 能否通过 dma-buf 被 host renderer 导入；
- format/modifier 与显式/隐式同步是否匹配；
- damage 是否避免全帧复制；
- PICO Surface 提交、系统合成和其它空间窗口的 GPU 预算；
- XWayland 若启用，GLAMOR/Present/DRI3 路径是否真正使用 GPU。

需要在同一固件、1920×1080、同一应用和同一测量点比较：

- A：原生 Wayland + `wl_shm`；
- B：原生 Wayland + Turnip/Zink + linux-dmabuf；
- C：rootless XWayland + 相同 Turnip/GLAMOR 路径；
- D：纯 X11/Xvfb 只作诊断基准，不作产品候选。

即使 B 暂时失败，Wayland 仍因窗口语义和架构边界而胜出；但产品不得声称更低拷贝或更高帧率，必须由 Phase 4/9 真机数据证明。

## 7. 本项目的最小 dirty-work 方案

### 7.1 不做的工作

- 不编写 X server；
- 不把 Xorg/Xvfb/X11 capture 做成过渡主线；
- 不支持完整 X11 desktop environment；
- 不为 X11 另建窗口模型、渲染器或输入栈；
- 不在 Wayland MVP 前提前解决所有 X11 扩展。

### 7.2 要做的有限工作

1. 先完成统一 Wayland `ToplevelModel`、BufferBridge、输入和空间窗口生命周期。
2. 在真实应用矩阵显示兼容价值后，引入 Arch `xorg-xwayland` 包和 Smithay XWayland feature。
3. 实现很薄的 Android/PRoot process adapter。Smithay 默认要求直接执行 PATH 中的 Xwayland，但 guest 的 glibc `/usr/bin/Xwayland` 必须经 APK `nativeLibraryDir` 中 PRoot/loader 启动；adapter 还要继承 Smithay 准备的 socket FD。
4. 使用 Smithay XWM 把 X11 surface 接到同一 `ToplevelModel`，复用空间窗口、parent、focus、close 和 BufferBridge。
5. 只实现应用矩阵实际需要的 X11/XWayland 扩展；每增加一项都记录原因和回归应用。
6. Wayland-only 和 XWayland-enabled 构建/运行模式并存，便于测量资源增量和隔离问题。

## 8. 兼容性分级与测试矩阵

应用目录建议记录：`native-wayland`、`xwayland-required`、`auto`、`unsupported` 四种 backend policy。首批矩阵：

|类别|Wayland MVP|XWayland 阶段|
|---|---|---|
|终端|foot 或其它原生 Wayland 终端|xterm 作为基础 X11 对照|
|GTK|GTK4 demo/轻量编辑器|一个旧 GTK/X11 应用|
|Qt|Qt6 Wayland demo/代表应用|`qxcb` 模式代表应用|
|GPU|vkcube-wayland、EGL/Zink demo|glxgears 只作路径检查，不作性能结论|
|Electron/Chromium|现代 Ozone Wayland 页面|一个明确要求 XWayland 的版本/功能|
|Java|若可用则记录具体 JDK Wayland 状态|一个 AWT/Swing 代表程序|

每项记录启动参数、实际 backend、窗口/parent/popup、输入/IME/剪贴板、GPU renderer、resize、关闭、睡眠恢复和已知差异。不能只用“窗口出现”判定兼容。

## 9. 最终决策

- **现在：只实现 Wayland 主线。** 这覆盖架构正确性、现代应用与性能主路径。
- **规划中保留 Phase 7 XWayland。** 它是成熟上游兼容层的集成，不是自写 X11 dirty work。
- **是否进入默认产品由应用矩阵决定。** 如果目标用户主要运行现代终端、GTK/Qt/Electron Wayland 应用，可保持可选；如果要宣传通用 Linux GUI，XWayland 应在该发布层级完成。
- **纯 X11 永不成为主架构。** 它最多用于对照实验和问题定位。

