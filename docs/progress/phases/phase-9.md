# Phase 9：性能、稳定性、XR 共存与发布验收

## 目标

在真实 PICO XR 使用场景中冻结性能和体验预算，完成长稳、热、功耗、其它空间窗口共存和最终发布验收。此阶段优化以体验正确为前提，不用降低清晰度、破坏输入或隐藏回退换分数。

## 前置条件

- 发布功能和组件版本冻结，Phase 8 有候选 release APK、符号和诊断。
- Phase 4 已能报告实际 GPU/BufferBridge 路径，Phase 5 能按可见性/焦点节流。
- 代表应用矩阵及是否包含 XWayland 已冻结。

## 任务

### 1. 测量设计

- 固定设备、PICO OS/Android build、室温/电量、性能模式、窗口分辨率、其它 PICO 窗口、网络和应用数据。
- 使用统一 scenario ID 和自动/半自动步骤，至少重复 5 次；报告 P50/P95/P99 和异常，不只给最好一次。
- 关键时间线：Android/PICO input → input-bridge → client damage/commit → buffer ready/fence → host render/Surface queue → PICO frame 可观察点。
- 采集 Perfetto/Android frame stats、进程 CPU/PSS/RSS/FD、GPU/renderer 指标、copy bytes、温度/频率/功耗代理和日志事件。
- 测量工具本身开销做 A/B；release 默认日志级别下也要测。

### 2. 场景矩阵

- 冷启动：APK→应用中心、首次/已安装 rootfs、已安装目录可用、首个 foot 窗口、第二实例。
- 包管理：仓库搜索、事务求解、大/小包下载、验签/提交、目录增量重建；测 UI 响应、CPU/PSS、网络与存储 I/O，不让包事务阻塞渲染/输入线程。
- 静止：单窗口/四窗口无内容变化，验证近零重绘和后台唤醒。
- 交互：终端文本滚动、编辑器输入/中文 IME、列表滚动、窗口焦点切换。
- 图形：GTK/Qt 局部动画、Vulkan、Zink OpenGL、视频/音频代表 workload。
- 窗口：2/4 个 1920×1080、dialog/popup、频繁 resize、遮挡/恢复。
- XR 共存：同时打开 PICO 系统窗口和其它高质量虚拟环境/应用，观察 Shared Space 而非只看本进程。
- 可选 XWayland：同应用原生 Wayland与 XWayland 对照，记录兼容收益与成本。

### 3. 优化顺序

1. 修正确认的全帧复制、错误 damage、buffer 等待和 frame callback 风暴。
2. 调整 BufferBridge format/cache/fence，减少重复 import、GPU stall 和 copy。
3. 按 PICO 可见/焦点/遮挡信号做 active/idle/background 帧率与资源公平。
4. 降低 PRoot 路径翻译和进程启动开销：单 session、干净 bind、selective seccomp、缓存 fontconfig/shader/ld config。
5. 控制 Compose 主窗口重组、JNI/IPC 批次和日志分配。
6. 优化目录 generation 缓存、图标缩略和 libalpm 事件合并；不轮询扫描整个 rootfs。
7. 对 foot 独立进程与 server/client 做启动、PSS、重负载和单点崩溃 A/B；只有综合收益明确才改变默认。
8. 最后才评估动态分辨率/帧率；任何降低必须可观测、平滑并经清晰度体验验收。

### 4. 稳定性与故障恢复

- 单/多窗口 30 分钟和 4 小时 soak；静止与持续交互各覆盖。
- 睡眠/唤醒、摘戴/焦点变化、Activity/Surface 重建、PICO 窗口全部关闭再打开。
- guest 应用 crash、Wayland protocol error、XWayland crash（若包含）、PRoot exit、compositor panic、GPU device lost、低存储。
- 连续启动/关闭 500 次代表窗口；监控 PSS、FD、线程、Surface/BufferQueue、import cache 是否回到稳定区间。
- 温度升高/降频后仍能交互，恢复策略不产生重启风暴。

### 5. 体验验收

- 1920×1080 字体和 UI 清晰，空间缩放/resize 无模糊和坐标漂移。
- 输入无明显黏滞、丢键、重复键；中文 composition、剪贴板、物理快捷键可靠。
- popup/dialog 与父窗口关系符合空间直觉，关闭/焦点无意外跳转。
- 主窗口和其它 PICO 应用在 Linux 高负载下仍可操作；用户能理解 GPU fallback/故障提示。
- 普通用户不使用终端也能完成精选应用的发现、安装、启动、正常关闭和卸载；包事务风险与恢复状态可理解。
- 音频无持续爆音/失焦播放，睡眠恢复正确。

### 6. 发布门槛冻结

根据真机数据在本阶段早期填入数值预算，而不是现在凭想象承诺。至少冻结：

- 主窗口/首个 Linux 窗口冷启动 P50/P95；
- 已安装目录首屏、搜索结果、事务 plan、目录重建 P50/P95；包下载吞吐不占满渲染/输入关键线程；
- 活动 60Hz 目标下 CPU/GPU frame P95/P99 与掉帧；
- input-to-submit/可观察 latency；
- 单/2/4 窗口 PSS、GPU buffer、FD；
- 静止/遮挡窗口唤醒和帧率；
- 30 分钟温升/降频后帧表现；
- L2/L1/L0 各自允许的场景和最大窗口数；
- XWayland 增量（若发布包含）。

预算未达时先修主路径；若硬件/系统约束无法满足，明确缩减并发、帧率或兼容范围，并同步 roadmap，不用平均值掩盖尾延迟。

### 7. 最终回归与交付

- 全新安装和升级两条路径在正式签名 release 上运行完整功能/GPU/稳定/诊断矩阵。
- 验证无 Termux、无 Spatial Editor/Emulator、无 Android Studio 运行时依赖。
- 清理所有 probe package、测试入口、临时凭据、测试 rootfs 和调试网络端口。
- 归档 APK、mapping、native symbols、SBOM、Notices、source manifest、测试报告、已知问题和设备固件信息。
- 更新 roadmap、所有受影响 phase、progress 和 device-validation；未完成项进入明确 backlog，不写成“基本没问题”。

## 退出条件

- 发布验收矩阵全部通过，或每个例外都有产品接受、用户可见限制和后续计划。
- 2～4 窗口与其它 PICO 空间内容共存体验达到冻结预算。
- 长稳、睡眠、故障注入无不可恢复 hang/数据损坏/持续资源泄漏。
- release 诊断足以定位版本、GPU 路径、窗口拓扑和最近错误，且不泄露用户内容。
- 发布 artifact、源码/许可证和回归证据完整可追溯。

## 风险与止损

- XR 系统总 GPU 预算低于单应用测试推断：以共存场景为最终依据，优先节流后台/静止窗口。
- 尾延迟来自跨层等待：统一 trace ID 串联输入、Wayland、fence、Surface；不在单一模块盲目微优化。
- 性能目标与清晰度冲突：体验优先；若需动态分辨率，定义最小清晰度和切换条件并用户测试。
- 版本临近发布仍频繁升级 Mesa/PICO SDK：冻结后只接受阻断修复，每次变更重跑相关 Gate。
