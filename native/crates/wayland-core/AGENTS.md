# wayland-core crate 约定

- 责任：Smithay 0.7 协议与窗口策略（guest Wayland compositor 核心）：globals
  （compositor/shm/xdg/seat/output/data_device 最小全局 + **wp_viewporter** +
  **zxdg_output_manager_v1** + **linux-dmabuf v3，能力驱动创建**）、XdgShellHandler、Seat/OutputHandler、DmabufHandler
  （L2→L1 importer 选择 + notifier 决策）、calloop 事件循环、windowId 路由输入、
  60Hz pacing、GPU capability report 落盘。
- 禁止 PICO/Android 依赖；JNI 只经 native-bridge。
- 状态模型来自 `window-model`；本 crate 持有 `current_buffers`（重呈现）。
  surface/commit 路由键必须用 Wayland `ObjectId`；`protocol_id()` 是 client-local，
  多 client 会碰撞，禁止用裸数字做全局 map key。
  **缓冲释放只走关闭票 drain（4.2 轮，勿回退）**：`finish_closed` 调
  `backend.begin_window_close` + 立即 poll 一次，`release_window_buffers`
  （close.rs）按对象 identity 去重后各 release 一次；dmabuf 延后一帧的
  纪律在 host-renderer 内。
- **关闭状态机（close.rs，phase-5 任务 5 提前）**：`CloseTicket` 存活期独立于
  ToplevelModel（容器先灭/模型先移除都不能漏 escalation 与 drain）；
  阶梯 = client grace（默认 4000ms，`closeClientGraceMs`，0=强制）→
  `dh.backend_handle().kill_client`（整 client 故障域，协议杀不了单 surface）→
  process grace（1500ms）→ `callbacks.on_close_escalated(term_sent)`；
  `rendererDrainTimeoutMs`（5000ms）内 `poll_window_drain` 非阻塞轮询
  （`SyncPoint::is_reached`），超时强制走阶梯 + `forget_window`，**不在
  compositor 线程等 GPU**。client 存活用
  `backend_handle().get_client_data(id).is_ok()` 轮询（Client 无 is_alive）。
  计时逻辑在 `window-model::EscalationTimer`（host 单测）；upcall 实现者
  只信 launchId，未知 launchId 禁止猜 pid。
- closing 窗口的 commit：新 buffer 未消费立即 release（DEBUG
  `closing_commit_released`）、frame cb 立即 done、不进 current_buffers、
  不 render；commit 频率仍受 rate limiter。

- **dmabuf 全局**：v3 legacy 全局（`create_global`，format/modifier 事件），
  格式集 = import_formats（L2）∪ cpu_mappable_formats（L1）。**不得回退到
  default-feedback 构建**：Mesa 26.1.6 guest 侧接收 feedback 表的 shm 路径
  触发 SIGBUS（device-validation-phase4 §I.4）。
- `gpu_capability` 启动事件 + `files/linux/runtime/gpu-capability.json` 是能力
  矩阵的单一证据面；`buffer_path`/`dmabuf_acquire` 为 1Hz 聚合 DEBUG 事件。
- **READBACK 控制**：`ControlMsg::Readback` → `backend.request_readback` +
  `render_current`（读回在 render() 内预 swap 执行，见 host-renderer 约定）；
  控制路径自己不得读像素（读空排队缓冲 = 全零假阴性）。
- `popup_manager.commit(surface)` 必须在 `owning_window` 失败返回之前调用；
  `PopupManager::popups_for_surface` 读的是 commit 发布的状态。
- popup/subsurface 带 buffer 的 commit 必须重绘 owning toplevel（新 buffer 的
  attrs.damage 已被 `on_commit_buffer_handler` 消费，不能只看父窗口 commit 计数）。
- `owning_window` 在 PopupManager miss 时仍走 `XdgPopupSurfaceData.parent`。
- pointer motion/button/axis 由调用方批量后显式 `InputEvent::PointerFrame`；state
  不得为每个子事件重复发 frame。Activity 与 debug INPUT_INJECT 都必须收尾 frame。
  `PointerAxis` 保留 Wheel/Finger source；只有 Wheel 发送 v120，Finger 只发连续像素值。
- 服务端发起事件必须 flush：pacing timer 16ms 兜底 + send_close 后立即 flush；
  display source 保持 READ-only（epoll BOTH 会忙循环）。
- 每帧全窗绘制由 host-renderer 负责（damage 只限制上传）。
- 控制消息经有界 calloop Channel；Stop 幂等；启动超时清理 socket 退出。
- **text-input-v3（Phase 6）**：`TextInputManagerState` + `set_compositor_input_method(true)`
  （Smithay 补丁 0002）。Android IME 经 ControlMsg ImePreedit/Commit/Delete 注入；
  preedit/commit/delete 都必须先验 enable；focus window 变化时先 disable 旧
  target 再 enable 新 target。无 enable 的 client 记 `ime_fallback`，不假装成功。不记正文。
- **剪贴板（Phase 6）**：`SelectionHandler` 文本双向。Android→Wayland 走
  `ClipboardSet` + `set_data_device_selection`；Wayland→Android 对
  `text/plain` 开非阻塞 pipe 读，EOF 后 `on_clipboard_text`（上限 256 KiB）。
- **viewporter / xdg-output（Phase 6 真机）**：`ViewporterState` +
  `OutputManagerState::new_with_xdg_output`。`Output::change_current_state`
  必须带 1920×1080 current mode（scale 1），否则 xdg-output 逻辑尺寸为 0×0。
  mpv 的 gpu-next/gpu/wlshm 在缺 `wp_viewporter` 时会整 VO 放弃，掉进
  SDL 软件 GL。渲染树已走 `render_elements_from_surface_tree`，viewport crop
  由 smithay 应用。真实 MPV 竖线已由全帧 element 几何排除，不得再用每帧
  `output_update` 当作该故障的候选。
