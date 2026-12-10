# wayland-core crate 约定

- 责任：Smithay 0.7 协议与窗口策略（guest Wayland compositor 核心）：globals
  （compositor/shm/xdg/seat/output/data_device 最小全局 + **wp_viewporter** + **wp_fractional_scale_manager_v1** +
  **zxdg_output_manager_v1** + **linux-dmabuf v3，能力驱动创建**）、XdgShellHandler、Seat/OutputHandler、DmabufHandler
  （L2→L1 importer 选择 + notifier 决策）、calloop 事件循环、windowId 路由输入、
  60Hz pacing（Visible 与 Focused 默认均为 16 ms，Hidden hold）、GPU capability report 落盘。
- 禁止 PICO/Android 依赖；JNI 只经 native-bridge。
- xdg_toplevel.set_minimized经minimize_request解析当前已提交显示根，以WindowId/presentationRevision回调Host；不缩小geometry、不解除映射、不发送close。终态请求忽略，嵌入对话框最小化其实际所属根，其它独立窗口不受影响。
- 状态模型来自 `window-model`；本 crate 持有 `current_buffers`（重呈现）。
  surface/commit 路由键必须用 Wayland `ObjectId`；`protocol_id()` 是 client-local，
  多 client 会碰撞，禁止用裸数字做全局 map key。
  **缓冲释放只走关闭票 drain（4.2 轮，勿回退）**：`finish_closed` 调
  `backend.begin_window_close` + 立即 poll 一次，`release_window_buffers`
  （close.rs）按对象 identity 去重后各 release 一次；dmabuf 延后一帧的
  纪律在 host-renderer 内。
- **关闭收敛**：正常 RequestApplicationClose 只发 xdg close，不改模型/Surface/input，
  不创建 CloseTicket、不设保存超时。容器丢失在 Host 恢复，native 只暂时 detach Surface。
  CloseTicket 独立于 ToplevelModel，负责 guest 已销毁或终态拆除后的 renderer drain 与
  client 收敛；5000ms renderer 超时不得阻塞 compositor 线程或谎报 fence 已到达。
- **显式 ForceStopApplication**：从同 UID Wayland socket 的 SO_PEERPIDFD 取得内核身份，
  不按数值 PID/应用名杀进程。TERM 与 client disconnect 不发 xdg close；进程仍存活两秒
  后 KILL，pidfd poll 确认真实退出。待退出身份独立于窗口模型/关闭票，不能因 client 已断
  就遗失清理。影响同一实例的全部窗口；正常关闭一份共享文档不能终止其余窗口。
  无 pidfd 时只允许 supervisor 已登记 launchId 回退；无受信任身份记录失败，不猜 PID。
  peer_process.rs 的真实子进程身份/退出测试由 scripts/test-window-close-linux.sh 运行。
- Guest 已销毁 toplevel 后，Kotlin 关闭 PICO container 产生的迟到 Host close 是终态确认：
  model 与 ticket 都不存在时必须忽略并清理 `window_to_client`，不得重新创建会断开共享
  Wayland client 的关闭票据（LibreOffice 等多 toplevel 客户端会被一并杀死）。
- closing 窗口的 commit：新 buffer 未消费立即 release（DEBUG
  `closing_commit_released`）、frame cb 立即 done、不进 current_buffers、
  不 render；提交过快不产生协议错误或断开客户端。
- 每客户端一秒600次提交仅触发呈现合并：完整处理协议状态与缓冲生命周期，超额重绘按root目标去重并由pacing timer呈现最新状态，隐藏时保留最新状态、Surface恢复后重呈现；不得丢帧回调、丢最后一次提交、堆积逐提交缓冲或按应用名称放行。原有协议校验与显式强制退出保持独立。

- root存在pending_renders时，同组frame callback保留排队，先由既有维护timer重试未就绪内容，成功消费或既有重试期限结束后再恢复正常节奏；不因重复呈现旧画面催客户端不断替换仍在等待的缓冲。独立窗口及关闭收敛不受其它root的pending状态影响。

- **dmabuf 全局**：v3 legacy 全局（`create_global`，format/modifier 事件），
  格式集 = import_formats（L2）∪ cpu_mappable_formats（L1）。当前使用已验证的
  v3 format/modifier 路径；default-feedback 必须有匹配 Mesa 版本的真机验证后才能采用。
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
- `xdg_popup.grab` 成功后必须按 Smithay 上游安装 `PopupKeyboardGrab` 与
  `PopupPointerGrab`，并处理已有不匹配 grab；只保存 `PopupGrab` handle 不构成协议实现。
  `PopupManager::cleanup()` 必须周期运行，popup destroy 后也立即运行，使 client 自销毁的
  popup 从 active stack 移出；下一次输入才能解除 seat grab 并继续转发。
- pointer motion 必须按 renderer 的同一 popup origin 公式对 popup/toplevel/subsurface
  树做 hit-test，并把命中的真实 surface 和 surface origin 交给 seat；popup grab 只限制
  client 所有权，不会替 compositor 把始终指向 toplevel 的 focus 改成菜单 surface。
  outside-press 判断也必须复用同一 origin，禁止把 popup 错当作位于 `(0,0)`。
- pointer motion/button/axis 由调用方显式 `InputEvent::PointerFrame`；state 不得为每个
  子事件重复发 frame。Activity 与 debug INPUT_INJECT 都必须收尾 frame。滚轮目标同步的
  motion 必须先独立提交一帧，再以 axis + frame 提交滚动；GTK 3 在同一 `wl_pointer`
  frame 同时收到 motion 与 axis 时只分发 motion。`PointerAxis` 保留 Wheel/Finger source；
  只有 Wheel 发送 v120，Finger 只发连续像素值。
- 无现存 pointer/keyboard grab 的 button press 必须先向目标 toplevel 发送 keyboard
  focus，再发送 `wl_pointer.button`。PICO container focus 回调是异步状态信号，不能
  代替 compositor 的同步 click-to-focus。
- 服务端发起事件必须 flush：pacing timer 16ms 兜底 + send_close 后立即 flush；
  display source 保持 READ-only（epoll BOTH 会忙循环）。
- frame callback 按上次发送的 pacing tick 节流，不得从新 commit 重新等 16ms；
  timer 按绝对相位推进，迟到跳过错失周期、不补发风暴。done 后立即 flush，
  Hidden 仍 hold；窗口销毁同时清除 callback tick 状态。纯调度测试在 window-model。
  tick 时暂无 callback 的窗口，稍后 commit 可消费同一尚未使用的 tick，避免错过检查就
  白等下个周期；timer 与 commit 共用一次性额度，不得改为每次 commit 无条件 done。
- 同一窗口的不同 surface/commit 在一个 pacing 周期内产生的 frame callback 必须追加，
  不得用后一次 `HashMap::insert` 覆盖前一次；每个 `wl_callback` 最终都要 done 或随
  client 销毁，避免 GTK 等 frame-driven client 永久等待。
- PICO 容器尺寸对应 `xdg_surface.window_geometry`，不是包含透明 CSD 阴影的完整
  client buffer；渲染统一使用 geometry 负偏移裁边。`min=max>0` 的固定窗口小于
  PICO 平面最小时，在目标内居中；输入必须使用同一 content origin 的精确逆变换。
  传给 renderer 的 `content_rect` 必须是平移并裁到目标后的真实 geometry，使小圆角
  跟随居中对话框而不是 PICO 最小 Surface 边界。
- 已映射 toplevel 自主改变 `window_geometry` 尺寸时，经通用 compositor upcall 调整
  Host/PICO 容器；位置变化不触发 resize。若 geometry 等于当前 Surface target，或
  Host resize settle 尚未结束，或当前提交的configure序号早于最后一次resize configure，则视为回流并抑制，禁止形成双向反馈环。序号读取Smithay实际commit后的current_serial，不能只看ack或固定毫秒超时；序号按32位回绕比较，关闭清理每窗跟踪。
- 每帧全窗绘制由host-renderer负责；L1在具备每个缓冲的损伤历史前完整刷新，不把surface级damage用于旧buffer-slot纹理。
- 控制消息经有界 calloop Channel；Stop 幂等；启动超时清理 socket 退出。
- **text-input-v3（Phase 6）**：`TextInputManagerState` + `set_compositor_input_method(true)`
  （Smithay 补丁 0002）。Android IME 经 ControlMsg ImePreedit/Commit/Delete 注入；
  preedit/commit/delete 都必须先验 enable；focus window 变化时先 disable 旧
  target 再 enable 新 target。无 enable 的 client 记 `ime_fallback`，不假装成功。不记正文。
  已提交光标矩形取实际 text-input focus，沿用 renderer 的 root/embedded/popup/subsurface
  原点映射至 owning container；连同当前 buffer 尺寸仅在变化时 upcall。重 enable 的编辑区
  generation、content type 与窗口焦点分别跟踪，不能因 owning WindowId 相同而漏切换。
- **剪贴板**：`SelectionHandler` 将普通 Clipboard 复制事件经有界管道交给 Host 系统剪贴板桥，优先实际纯文本、其次受支持位图；同一事件的原有历史采集保持图片优先。敏感源不采集，Primary selection 仍由原路径管理；同步不替换 Guest selection。用户显式粘贴 Host 文字、复制截图时仍可走既有的 selection 提供者，不向 Guest 暴露整份历史。
- **客户端 DnD 桥接**：`ClientDndGrabHandler::started` 在 Smithay 安装 grab 前取得已验证
  的源窗口/按钮，产生 token；`dropped` 在 pointer 锁内只清理会话与发结果 upcall，
  不得调用 pointer 查询/结束 grab。Host v1 motion 复用正常 surface-tree hit-test，
  drop/cancel 按当前目标释放全部 seat 按钮，不能重新定向回原 press owner。
  MIME/action、data offer、FD 传输及 finish 保持 Smithay 标准协议；不记录 URI/文件内容。
  未获 Host ACK 两秒、源/目标关闭或资源消失必须取消。拖放图标只支持有界 wl_shm
  ARGB/XRGB 快照并持续发送 frame callback；其它格式用 Host 通用图标，不影响协议。
- **viewporter / xdg-output（Phase 6 真机）**：`ViewporterState` +
  `OutputManagerState::new_with_xdg_output`。`Output::change_current_state`
  必须带非零current mode；默认1920×1080/scale1，高清buffer时mode与整数scale同步增加，维持1920×1080逻辑桌面，不能让xdg-output变成0×0。
  mpv 的 gpu-next/gpu/wlshm 在缺 `wp_viewporter` 时会整 VO 放弃，掉进
  SDL 软件 GL。渲染树已走 `render_elements_from_surface_tree`，viewport crop
  由 smithay 应用。真实 MPV 竖线已由全帧 element 几何排除，不得再用每帧
  `output_update` 当作该故障的候选。
- **transient/dialog 父容器内合成**：只认通过验证的 `xdg_toplevel.set_parent`；不得用
  PID、进程树、appId、标题、尺寸或创建时序推断。root 独占 PICO target，embedded child
  不发 `on_window_request/on_window_close`；render 与 input 均按同一 root 坐标 top-first。
  child 初始按 immediate parent 居中，`xdg_toplevel.move` 必须验证 seat serial/focus client
  后才更新位置；`xdg-dialog-v1` modal 命中不到 child 时不得穿透父树。未设置 parent 的
  toplevel 必须继续创建独立容器。child geometry 超过 root target 时只临时扩展该
  root；异步 resize 回流不得形成循环，已被用户拖动的其它 child 不得被重新居中，
  最后一个溢出 child 关闭后必须恢复 root 原 target。

- `RequestApplicationClose` 只向仍存在的 xdg_toplevel 发 close，不建立 CloseTicket、不改变 model/Surface/input；允许应用取消后再次请求。已有升级票据或无窗口则忽略，终态容器确认独立处理。设备协议存活证据不替代真实保存对话框 Gate。

- CountToplevels 在合成器线程查询 Smithay 的全部 xdg_toplevel 角色，包含未提交 buffer/未发布 Host 窗口的角色；不能以 models 状态或 Surface 数量代替。回复仅一次且非阻塞，查询无生命周期副作用，也不冻结后续新窗口。

- BeginSessionStop 在同一控制回调检查全部 xdg toplevel/popup 角色为空并禁用 display 分派源；已有就绪事件也必须检查许可，不能继续分派。控制/计时源继续运行，取消只恢复匹配 token 的源，旧 token 不得解除新许可。回调持有 WeakLoopHandle，避免事件源引用环；无窗口关闭升级或超时强杀副作用。

- StopBarrier 保留待恢复的取消许可；enable 失败后由既有 timer 至多每 250 ms 重试，恢复成功前不清 token/不接纳新许可。只重试事件源恢复，绝不重发 Shutdown、应用 close 或自动过期仍被持有的许可。旧 token 不能发起/取消新许可的恢复。该生产状态机不依赖 Android/calloop，可直接用固定 rustc --test 做故障注入。

- app_id/标题通过同一 metadata upcall 发布，首次请求容器时补发完整快照。250ms 合并必须保留尾更新，timer 刷新最终值并在关闭时清理；Smithay app_id_changed 不依赖后续 buffer commit。命名不改变 parent、presentation 或 close 所有权。

- 真实 root toplevel 首个空 commit 以 on_window_request(preparing=true) 请求旋转占位；已声明 parent 的 child 仍嵌入，不开独立占位。初次 configure 保留客户自然尺寸，首 buffer 用同一 WindowId/revision 更新容器尺寸与约束；临时 Surface 不反向强加尺寸。物理目标变化必须独立 resize renderer，不能被逻辑尺寸相等短路。只有真实内容成功交换后才按 SurfaceHandle/revision 发 on_window_frame_submitted，清屏、读回及定时器不能替代首帧回执；Surface 重建重新确认。

- 普通启动携带SPATIAL_UI_SCALE_PERCENT三档快照。只从已验证同UID peer的有界environ读取该字段，不记录环境正文；按窗口保存倍率并随root parent继承，重建保留、真正关闭清理。缺元数据的既有诊断保持比例1且不套普通首窗限幅。会话曾请求的最高倍率向上取整为wl_output buffer密度，已开窗口保留各自呈现比例；geometry/min/max/树布局仍为逻辑单位，Host尺寸、renderer目标及IME锚点为物理像素。render、pointer、finger轴和DnD共用逆变换，wheel v120不随像素比例改变。
- 输出密度必须在同UID连接接入后、该client绑定wl_output之前准备，不能等get_toplevel再提高初始密度；Qt的EGL Surface可能已经按旧buffer_scale初始化。映射/解除映射更新整棵surface树的output enter/leave，含同步subsurface及popup；销毁清理membership。探针在创建顶层角色之前读取initial_scale，可用PROBE_EXPECT_OUTPUT_SCALE断言，不能用后来的output.scale事件冒充初始值正确。
- 普通root首个buffer按Host经启动JSON传入的小档内容像素预算及单侧frame限幅，先按窗口倍率放大外沿再扣除固定frame并发送client configure，不设置永久max，不用于parent嵌入窗口；客户端固定/最小尺寸优先。用户resize和client后续geometry不重复限幅。拒绝按app名特判或拉伸低密度旧图冒充清晰缩放；实际GTK/Thunar/Chromium像素及点击、popup、resize必须另验。

- popup新建/reposition以实际root逻辑target约束，转换root/嵌入窗口和多级popup的parent geometry原点；交由Smithay按client声明的flip→slide→resize规则处理，不用1920×1080固定桌面范围或无条件裁切客户端菜单。

- xdg_toplevel全屏请求必须明确设置/清除Fullscreen并发送configure；全屏填满该窗口当前逻辑内容尺寸，不把共享虚拟输出尺寸强加给独立空间平面。重复请求、resize/Surface重建及可见性configure保留状态；不按浏览器或网站特判，不切换PICO Full Space。

- BeginSessionStop.discard_windows仅用于用户明确“所有工作已保存”的重启授权；默认false继续拒绝活跃角色。true只略过空角色前提，仍需取得同一StopBarrier令牌并成功暂停display source，迟到/失败回复恢复规则不变；不能用于正常close/Back或未知状态的自动强退。

- renderer返回FrameDeferred时保留当前目标帧，经既有可见性与pacing定时器重试，最长1秒；成功、终态和超限均清除重试状态，延期不能标作已呈现。不得增加独立线程或强制唤醒隐藏窗口。

- 已映射的精确 xdg parent 变化由 presentation 模块事务性迁移：先在目标根 Surface 出图，再提交实际父关系并通知 Host 退役旧端点；失败保留原路径，deferred 帧只在既有计时器内有限重试。旧 EGL target 的 fence 独立 drain，绝不关闭或释放仍存活的 Guest 窗口；SurfaceReady 核对显示版本，SurfaceGone 核对实际 handle。渲染、输入与 IME 使用已提交的 presentation_parent_id，而非待完成的协议请求。

- 宿主剪贴板offer保存不可变数据快照；支持有界文本与image/png。发送管道不阻塞合成器，所有offer共享4个传输名额、每次最多5秒，PNG上限16MiB；错误关闭本次FD，不伪造发送成功，不记录正文。主机回归入口为scripts/test-clipboard-linux.sh。

PointerAxis的Finger双轴零值表示显式结束/取消，转换为两轴axis_stop并由调用方单独frame；Wheel零值不发送axis_stop，非零Finger仍只发送连续距离，不合成v120或触屏能力。

- xdg_toplevel Activated只随真实seat focus同步，popup/subsurface解析到所属toplevel；创建时不预设激活，失焦须清除，visibility/resize不得重发陈旧激活状态。SeatHandler.focus_changed持有keyboard锁，只使用回调传入的surface，不回读keyboard.current_focus。

- FeatherContours为v5共享caster代际/投影矩阵与新旧混合，FeatherMask保留v4清空/兼容，FeatherBlend只更新标量。先校验当前SurfaceHandle，每窗口保留最新状态，控制消息本批只注册一次Calloop idle合并呈现，纯效果不等16ms维护timer；Guest frame callback、关闭/延期及后台节流仍由原timer推进。缓存效果呈现不走render_current/mark_group_presented，不移除真实内容的deferred状态，也不发送首帧/configure确认；正常内容成功呈现后消耗同窗待处理效果，关闭清理。

- 实际 Surface 输出像素与 Guest 渲染预算分开：xdg configure、客户端几何和 preferred scale 只消费 Guest 预算及原 UI scale；GPU 树合成与输入/IME逆变换消费实际输出相对 Guest 预算的呈现倍率。仅输出变化重绘，不发 resize configure，Full 两组尺寸相同保持原路径。
