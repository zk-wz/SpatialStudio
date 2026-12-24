# Wayland 窗口与关闭

[工程约定](../README.md) · [模块职责](../../../native/crates/wayland-core/AGENTS.md)

## 协议和对象

责任：Smithay 0.7 协议与窗口策略（guest Wayland compositor 核心）：globals （compositor/shm/xdg/seat/output/data_device 最小全局 + **wp_viewporter** + **wp_fractional_scale_manager_v1** + **zxdg_output_manager_v1** + **linux-dmabuf v3，能力驱动创建**）、XdgShellHandler、Seat/OutputHandler、DmabufHandler （L2→L1 importer 选择 + notifier 决策）、calloop 事件循环、windowId 路由输入、 60Hz pacing（Visible 与 Focused 默认均为 16 ms，Hidden hold）、GPU capability report 落盘。

禁止 PICO/Android 依赖；JNI 只经 native-bridge。

状态模型来自 `window-model`；本 crate 持有 `current_buffers`（重呈现）。 surface/commit 路由键必须用 Wayland `ObjectId`；`protocol_id()` 是 client-local，多 client 会碰撞，禁止用裸数字做全局 map key。

控制消息经有界 calloop Channel；Stop 幂等；启动超时清理 socket 退出。

app_id/标题通过同一 metadata upcall 发布，首次请求容器时补发完整快照。250ms 合并必须保留尾更新，timer 刷新最终值并在关闭时清理；Smithay app_id_changed 不依赖后续 buffer commit。命名不改变 parent、presentation 或 close 所有权。

## 首帧与窗口尺寸

真实 root toplevel 首个空 commit 以 on_window_request(preparing=true) 请求旋转占位；已声明 parent 的 child 仍嵌入，不开独立占位。初次 configure 保留客户自然尺寸，首 buffer 用同一 WindowId/revision 更新容器尺寸与约束；临时 Surface 不反向强加尺寸。物理目标变化必须独立 resize renderer，不能被逻辑尺寸相等短路。

只有真实内容成功交换后才按 SurfaceHandle/revision 发 on_window_frame_submitted，清屏、读回及定时器不能替代首帧回执；Surface 重建重新确认。

PICO 容器尺寸对应 `xdg_surface.window_geometry`，不是包含透明 CSD 阴影的完整 client buffer；渲染统一使用 geometry 负偏移裁边。`min=max>0` 的固定窗口小于 PICO 平面最小时，在目标内居中；输入必须使用同一 content origin 的精确逆变换。传给 renderer 的 `content_rect` 必须是平移并裁到目标后的真实 geometry，使小圆角跟随居中对话框而不是 PICO 最小 Surface 边界。

已映射 toplevel 自主改变 `window_geometry` 尺寸时，经通用 compositor upcall 调整 Host/PICO 容器；位置变化不触发 resize。若 geometry 等于当前 Surface target，或 Host resize settle 尚未结束，或当前提交的 configure 序号早于最后一次 resize configure，则视为回流并抑制，禁止形成双向反馈环。

序号读取 Smithay 实际 commit 后的 current_serial，不能只看 ack 或固定毫秒超时；序号按 32 位回绕比较，关闭清理每窗跟踪。

普通 root 首个 buffer 按 Host 经启动 JSON 传入的小档内容像素预算及单侧 frame 限幅，先按窗口倍率放大外沿再扣除固定 frame 并发送 client configure，不设置永久 max，不用于 parent 嵌入窗口；客户端固定/最小尺寸优先。用户 resize 和 client 后续 geometry 不重复限幅。拒绝按 app 名特判或拉伸低密度旧图冒充清晰缩放；实际 GTK/Thunar/Chromium 像素及点击、popup、resize 必须另验。

xdg_toplevel 全屏请求必须明确设置/清除 Fullscreen 并发送 configure；全屏填满该窗口当前逻辑内容尺寸，不把共享虚拟输出尺寸强加给独立空间平面。重复请求、resize/Surface 重建及可见性 configure 保留状态；不按浏览器或网站特判，不切换 PICO Full Space。

## 输出与缩放

**viewporter / xdg-output（真机证据）**：`ViewporterState` + `OutputManagerState::new_with_xdg_output`。`Output::change_current_state` 必须带非零 current mode；默认 1920×1080/scale1，高清 buffer 时 mode 与整数 scale 同步增加，维持 1920×1080 逻辑桌面，不能让 xdg-output 变成 0×0。

 mpv 的 gpu-next/gpu/wlshm 在缺 `wp_viewporter` 时会整 VO 放弃，掉进 SDL 软件 GL。渲染树已走 `render_elements_from_surface_tree`，viewport crop 由 smithay 应用。真实 MPV 竖线已由全帧 element 几何排除，不得再用每帧 `output_update` 当作该故障的候选。

普通启动携带 SPATIAL_UI_SCALE_PERCENT 三档快照。只从已验证同 UID peer 的有界 environ 读取该字段，不记录环境正文；按窗口保存倍率并随 root parent 继承，重建保留、真正关闭清理。缺元数据的既有诊断保持比例 1 且不套普通首窗限幅。会话曾请求的最高倍率向上取整为 wl_output buffer 密度，已开窗口保留各自呈现比例；geometry/min/max/树布局仍为逻辑单位，Host 尺寸、renderer 目标及 IME 锚点为物理像素。

render、pointer、finger 轴和 DnD 共用逆变换，wheel v120 不随像素比例改变。

输出密度必须在同 UID 连接接入后、该 client 绑定 wl_output 之前准备，不能等 get_toplevel 再提高初始密度；Qt 的 EGL Surface 可能已经按旧 buffer_scale 初始化。映射/解除映射更新整棵 surface 树的 output enter/leave，含同步 subsurface 及 popup；销毁清理 membership。

探针在创建顶层角色之前读取 initial_scale，可用 PROBE_EXPECT_OUTPUT_SCALE 断言，不能用后来的 output.scale 事件冒充初始值正确。

实际 Surface 输出像素与 Guest 渲染预算分开：xdg configure、客户端几何和 preferred scale 只消费 Guest 预算及原 UI scale；GPU 树合成与输入/IME 逆变换消费实际输出相对 Guest 预算的呈现倍率。仅输出变化重绘，不发 resize configure，Full 两组尺寸相同保持原路径。

## 父子关系与显示迁移

**transient/dialog 父容器内合成**：只认通过验证的 `xdg_toplevel.set_parent`；不得用 PID、进程树、appId、标题、尺寸或创建时序推断。root 独占 PICO target，embedded child 不发 `on_window_request/on_window_close`；render 与 input 均按同一 root 坐标 top-first。

 child 初始按 immediate parent 居中，`xdg_toplevel.move` 必须验证 seat serial/focus client 后才更新位置；`xdg-dialog-v1` modal 命中不到 child 时不得穿透父树。未设置 parent 的 toplevel 必须继续创建独立容器。

child geometry 超过 root target 时只临时扩展该 root；异步 resize 回流不得形成循环，已被用户拖动的其它 child 不得被重新居中，最后一个溢出 child 关闭后必须恢复 root 原 target。

已映射的精确 xdg parent 变化由 presentation 模块事务性迁移：先在目标根 Surface 出图，再提交实际父关系并通知 Host 退役旧端点；失败保留原路径，deferred 帧只在既有计时器内有限重试。旧 EGL target 的 fence 独立 drain，绝不关闭或释放仍存活的 Guest 窗口；SurfaceReady 核对显示版本，SurfaceGone 核对实际 handle。

渲染、输入与 IME 使用已提交的 presentation_parent_id，而非待完成的协议请求。

xdg_toplevel.set_minimized 经 minimize_request 解析当前已提交显示根，以 WindowId/presentationRevision 回调 Host；不缩小 geometry、不解除映射、不发送 close。终态请求忽略，嵌入对话框最小化其实际所属根，其它独立窗口不受影响。

## 正常关闭与最终拆除

`RequestApplicationClose` 只向仍存在的 xdg_toplevel 发 close，不建立 CloseTicket、不改变 model/Surface/input；允许应用取消后再次请求。已有升级票据或无窗口则忽略，终态容器确认独立处理。设备协议存活证据不替代真实保存对话框 Gate。

容器丢失在 Host 恢复，native 只暂时 detach Surface。 CloseTicket 独立于 ToplevelModel，负责 guest 已销毁或终态拆除后的 renderer drain 与 client 收敛；5000ms renderer 超时不得阻塞 compositor 线程或谎报 fence 已到达。

**缓冲释放只走关闭票 drain**：`finish_closed` 调 `backend.begin_window_close` + 立即 poll 一次，`release_window_buffers` （close.rs）按对象 identity 去重后各 release 一次；dmabuf 延后一帧的纪律在 host-renderer 内。

Guest 已销毁 toplevel 后，Kotlin 关闭 PICO container 产生的迟到 Host close 是终态确认： model 与 ticket 都不存在时必须忽略并清理 `window_to_client`，不得重新创建会断开共享 Wayland client 的关闭票据（LibreOffice 等多 toplevel 客户端会被一并杀死）。

closing 窗口的 commit：新 buffer 未消费立即 release（DEBUG `closing_commit_released`）、frame cb 立即 done、不进 current_buffers、不 render；提交过快不产生协议错误或断开客户端。

## 显式强制退出

**显式 ForceStopApplication**：从同 UID Wayland socket 的 SO_PEERPIDFD 取得内核身份，不按数值 PID/应用名杀进程。TERM 与 client disconnect 不发 xdg close；进程仍存活两秒后 KILL，pidfd poll 确认真实退出。待退出身份独立于窗口模型/关闭票，不能因 client 已断就遗失清理。影响同一实例的全部窗口；正常关闭一份共享文档不能终止其余窗口。

无 pidfd 时只允许 supervisor 已登记 launchId 回退；无受信任身份记录失败，不猜 PID。 [peer_process.rs](../../../native/crates/wayland-core/src/peer_process.rs) 负责对端进程识别。验证关闭时区分身份获取、信号送达和真实退出；不能仅以窗口消失代替进程退出证据。

## 角色查询与停止屏障

CountToplevels 在合成器线程查询 Smithay 的全部 xdg_toplevel 角色，包含未提交 buffer/未发布 Host 窗口的角色；不能以 models 状态或 Surface 数量代替。回复仅一次且非阻塞，查询无生命周期副作用，也不冻结后续新窗口。

BeginSessionStop 在同一控制回调检查全部 xdg toplevel/popup 角色为空并禁用 display 分派源；已有就绪事件也必须检查许可，不能继续分派。控制/计时源继续运行，取消只恢复匹配 token 的源，旧 token 不得解除新许可。回调持有 WeakLoopHandle，避免事件源引用环；无窗口关闭升级或超时强杀副作用。

StopBarrier 保留待恢复的取消许可；enable 失败后由既有 timer 至多每 250 ms 重试，恢复成功前不清 token/不接纳新许可。只重试事件源恢复，绝不重发 Shutdown、应用 close 或自动过期仍被持有的许可。旧 token 不能发起/取消新许可的恢复。该生产状态机不依赖 Android/calloop，可直接用固定 rustc --test 做故障注入。

BeginSessionStop.discard_windows 仅用于用户明确“所有工作已保存”的重启授权；默认 false 继续拒绝活跃角色。true 只略过空角色前提，仍需取得同一 StopBarrier 令牌并成功暂停 display source，迟到/失败回复恢复规则不变；不能用于正常 close/Back 或未知状态的自动强退。
