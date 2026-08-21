# Phase 5：空间多窗口、父子关系与生命周期

## 目标

把单窗口正确性扩展为产品要求的空间窗口系统：每个 Linux toplevel 独立 Planar WindowContainer，多实例、多进程、dialog、popup、focus、resize、关闭和 PICO 生命周期都由统一状态模型管理。

## 前置条件

- Phase 3 单窗口显示/输入/关闭链稳定。
- Phase 4 GPU 主路径或明确可接受回退已确定，BufferBridge 可按 surface 使用。
- G1 已证明同一种 container ID 可多次 `openWindowContainer` 并生成独立 Activity/Task/Surface，且系统记录 caller container；产品仍使用自己的稳定 parent ID。

## 任务

### 1. 统一窗口模型

- `ToplevelModel` 字段至少包含 `windowId`、`sessionId`、`launchId`、client/pid、appId、title、role、parentId、transient/modal、Wayland/XWayland origin、container state、surface generation、buffer state、focus/visibility；与 `LaunchInstance/processGroup` 使用稳定 ID 关联但不混成同一对象。
- ID 由应用生成并跨异步回调稳定；PICO 数字 container ID、Activity 对象地址和 Wayland object ID 只作临时关联。
- 维护 parent DAG，拒绝环、自 parent、已关闭 parent；parent 关闭时 dialog/child 按策略关闭或解除，不悬空。
- title/app_id 更新与 UI 展示解耦，限制长度/频率，防止 client 刷日志/Compose。

### 2. toplevel→空间容器

- 每个已映射 `xdg_toplevel` 创建独立 Linux 内容 Planar WindowContainer；同应用每次 launch、同进程多个 toplevel 都不共享大画布。
- 使用容器 tag 传稳定 window ID，业务 registry 保存 caller/parent；系统 callerContainerId 仅作校验/诊断。
- 默认 1920×1080 buffer、毛玻璃关闭；允许用户缩放空间尺寸而不立即改变 buffer，resize policy 根据清晰度/性能决定何时重配。
- 创建并发有队列/上限；达到资源预算时提示而不是静默失败或拖死 Shared Space。

### 3. dialog、popup、subsurface

- `xdg_toplevel.set_parent` 的 dialog 默认独立空间窗口并保留 parent/focus/关闭语义；modal 行为不得锁死无关应用。
- `xdg_popup`、菜单、tooltip 默认在父 PICO 容器内部由 host renderer 合成，不为短命 popup 创建空间容器。
- popup positioner、constraint adjustment、grab、dismiss 和父窗口 resize 正确；超出父边界时按协议/UX 裁剪或调整。
- subsurface 与父 surface 同容器合成，处理同步/反同步 commit、z-order 和 damage。
- 对不符合常规角色的 client 建立明确 fallback，而不是猜测为新空间窗口。

### 4. 焦点与输入路由

- PICO sighted/focus/interaction、Android Activity focus 和 Wayland seat focus 汇聚到单一 focus controller。
- pointer/keyboard focus 可分离；modal dialog、popup grab、窗口关闭/隐藏时正确转移。
- 空间窗口位置由 PICO 控制，Linux client 不拥有全局坐标；对位置请求只保留语义/诊断。
- resize/move 交互由 PICO 容器能力驱动，Wayland configure 序列有节流和 ack 超时。

### 5. 生命周期与恢复

- 覆盖 PICO foreground/background/visible/sighted/staged、Activity create/start/resume/pause/stop/destroy、Surface generation 和 Wayland client 状态。
- 不可见窗口停止 frame callback 或降帧，恢复时呈现最新有效 buffer；不要求 client 重新启动才能恢复。
- Android 进程整体被杀后，明确选择“恢复目录和会话、应用按用户操作重开”或有限 session restore；首发不伪造透明进程恢复。
- client/compositor/PRoot 中任一崩溃按故障域关闭相关窗口并保留其它可恢复窗口。
- close 请求有超时和强制终止策略；同一 launch 的最后窗口关闭是否终止进程按应用 policy。**已在 Phase 4.2 收尾轮提前实现**（`CloseTicket` 升级阶梯 + renderer 统一 drain + `smoke-phase5-close.ps1` 六段矩阵，事实见 device-validation-phase4 §N）：Phase 5 只做复用与按应用 policy 细化，不重写状态机。
- PICO 窗口按钮、Linux 自行退出和后续应用中心动作共用关闭接口：单窗口先发正常 xdg close；停止 launch 先关全部窗口，grace 后才 TERM/KILL 受监管 process group。**共用接口已落**（`handle_close_window`/`destroyed`/`finish_closed` 三路收敛到同一 CloseTicket drain；升级末端 = supervisor `stopLaunch`，launchId 未知只断 client 不猜 pid）。
- 明确验证 PICO SDK 关闭回调是“可取消请求”还是“容器已关闭通知”；即使容器先消失，也要允许 client 的未保存处理/dialog 并最终无孤儿收敛。**容器先灭路径已覆盖**（ticket 在 `handle_close_window` 无条件建票，模型移除不影响阶梯；矩阵含 close 先后两种顺序）。

### 6. 资源公平

- 每 client/window 限制 surface、buffer、FD、像素、提交速率和 GPU cache；按前台/可见/后台设置 frame budget。
- 2～4 个窗口并发时，活动窗口优先，静止/遮挡窗口不抢占满帧。
- 日志和诊断页显示窗口拓扑、实际 buffer level、帧率/节流原因、关联 pid。

## 验证矩阵

- 一个进程两个 toplevel；两个进程各一个；同应用连续打开三次。
- 主窗口→dialog→子 dialog；parent 先关、child 先关；modal focus。
- 菜单/tooltip/context popup 的 grab、边缘约束和 dismiss。
- subsurface 视频/装饰/测试图层的 z-order 与 damage。
- PICO 侧关闭、Linux 侧关闭、进程崩溃、compositor client protocol error、Surface 重建。
- 最后窗口关闭但进程仍存活、明确 backgroundAllowed、停止整个 launch、同应用多个 launch 只停一个。
- 连续 resize、空间缩放、焦点快速切换、其它 PICO 窗口遮挡/恢复。
- 2/4/达到上限窗口下的内存、FD、帧时间和温度初测。

## 退出条件

- 退出条件：G5 Debug 九段 smoke 已通过（2026-08-17）。Release 与干净 4 窗
  bench 不阻塞进入 Phase 6。
- 默认主窗口仍唯一且毛玻璃开启；所有 Linux 内容窗口毛玻璃关闭、默认 1920×1080。
- 多窗口故障隔离、资源上限和诊断拓扑可用。
- Phase 6 可只通过稳定 launcher/window API 添加产品体验，不接触 Wayland 内部对象。

## 执行结果（2026-08-17）

G5 Debug 矩阵已闭合。证据见 `docs/research/device-validation-phase5.md`。

- `smoke-phase5.ps1 -Configuration Debug -Quick -LoopCount 3` 与 `-LoopCount 10` 全绿。
- 回归：`smoke-phase4.ps1 -Quick`、`smoke-phase5-close.ps1 -LoopCount 3` 全绿。
- popup：client 已 mapped 但 hash 不变 = 全屏 toplevel 盖住 popup；`assemble_elements` 必须 popup 在前。
- **未做 / 交给用户**：Release 静态 smoke + 头显目视（命令见 device-validation-phase5 §H）。
- **未解决**：干净 4 窗 L1 P50/P95（bench 四次尝试：全量 cat 挂死 → 两段 cat 挂死 → 无 sh 的 grep 挂起 → grep 成功但未过滤历史窗）。100/200 轮全量未跑。

## 暂不做

- 不在本阶段实现应用发现/包管理 UI，不加入 XWayland；只冻结 Phase 6 可复用的 app/launch/process/window 生命周期接口。
- 不承诺传统桌面 window placement；空间位置属于 PICO/用户。
- 不在本阶段完成最终长稳/热发布数字，但发现超预算必须回到 Phase 4 修正。

## 风险

- PICO container/Activity 异步回调与 Wayland 顺序竞态：使用 generation token、幂等 reducer 和事件回放测试。
- popup 映射为独立窗口会严重破坏体验：默认同父容器合成，只有经 UX 证明的特殊 role 才例外。
- 多 1080p 窗口内存爆发：按实际 visibility 维护有限 buffer/import cache，资源上限是功能要求。
