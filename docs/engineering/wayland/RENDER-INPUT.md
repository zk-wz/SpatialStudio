# Wayland 呈现与输入

[工程约定](../README.md) · [模块职责](../../../native/crates/wayland-core/AGENTS.md)

## 缓冲能力和读回

**dmabuf 全局**：v3 legacy 全局（`create_global`，format/modifier 事件），格式集 = import_formats（L2）∪ cpu_mappable_formats（L1）。当前使用已验证的 v3 format/modifier 路径；default-feedback 必须有匹配 Mesa 版本的真机验证后才能采用。

`gpu_capability` 启动事件 + `files/linux/runtime/gpu-capability.json` 是能力矩阵的单一证据面；`buffer_path`/`dmabuf_acquire` 为 1Hz 聚合 DEBUG 事件。

支持原生栅栏的宿主可另行公布[线性图像分配接口](../../../native/crates/wayland-core/spatial-image-allocator-v1.xml)，这不改变普通 dma-buf 的导入能力。宿主创建 `wl_buffer`，按 Wayland 资源身份管理硬件纹理。只在新图像交付前锁定单平面，写入首尾像素并与候选描述符交叉核对、擦除标记，不把元数据描述符交给 Guest。按实际行距和占用复用既有容量预算，不能驱逐仍在使用的图像来满足新分配。

Mesa 在普通 Wayland 交换链内导入像素 fd。首张图像决定显式线性布局，后续图像和 Vulkan 别名共用。协商、导入或布局不适用时回到原生分配，设备丢失和表面丢失仍按原错误返回。每次发布的写完成栅栏随同一 dma-buf 交接；宿主通过 EGL 等待，不能确认完成时不得采样。`L2/shared_image` 指直接采样该分配，不是 Android 可任意导入客户提供的图像。

L0 的 wl_shm 纹理按表面和上下文保存，复用时同时匹配尺寸、GLES 内部格式和透明通道属性。XRGB 与 ARGB 的内部格式可以相同，但切换时必须重新上传完整纹理并选择正确的着色器。对未倒置、从原点开始的整数源矩形，默认和圆角着色器把线性采样限制在可见末列、末行中心以内。采样上限取本次绘制范围与已有可见行限制的交集，不改变可见区、输入坐标和纹理分配大小。

每帧由 host-renderer 透明清除并绘制整个目标。L1 的局部上传依赖该分配自上次成功写入以来的完整损伤历史，不能用本帧的 surface 伤区更新更旧的槽。GPU 整帧复制仍是 L1；`frame_presented` 中 `uploaded_bytes` 与 `gpu_copy_bytes` 分别记录主机提交和 GPU 复制，不能直接相加算原图大小。

`direct_content` 表示没有中间绘制，与是否搬运像素是两个指标。唯一元素正向、未额外降低透明度时，共享图像沿用元素的源矩形和实际目标位置，翻转采样方向时同时翻转目标位置；复制图像仍要求本帧完整更新且完全覆盖目标。透明、圆角和遮挡按最终目标计算。弹窗及子面构成多层时各自选择交接方式，仍按原顺序合成。

交换成功才发布内容。复制图像由独立纹理引用和读栅栏保护。共享图像另持有 Smithay 缓冲租约，直到最后一次采样完成才允许归还；提交异常由同一队列的后续栅栏覆盖。单层直绘不预先分配内容 FBO，首次合成、纯效果或冻结时按物理尺寸创建。纯效果和冻结使用已认证的图像和相同采样几何，不重新导入客户帧。重新附着、改尺寸和关闭都撤销旧内容资格。

**READBACK 控制**：`ControlMsg::Readback` → `backend.request_readback` + `render_current`（读回在 render() 内预 swap 执行，见 host-renderer 约定）；控制路径自己不得读像素（读空排队缓冲 = 全零假阴性）。

## 提交与节流

每客户端一秒 600 次提交仅触发呈现合并：完整处理协议状态与缓冲生命周期，超额重绘按 root 目标去重并由 pacing timer 呈现最新状态，隐藏时保留最新状态、Surface 恢复后重呈现；不得丢帧回调、丢最后一次提交、堆积逐提交缓冲或按应用名称放行。原有协议校验与显式强制退出保持独立。

root 存在 pending_renders 时，同组 frame callback 保留排队，先由既有维护 timer 重试未就绪内容，成功消费或既有重试期限结束后再恢复正常节奏；不因重复呈现旧画面催客户端不断替换仍在等待的缓冲。独立窗口及关闭收敛不受其它 root 的 pending 状态影响。

renderer 返回 FrameDeferred 时保留当前目标帧，经既有可见性与 pacing 定时器重试，最长 1 秒；成功、终态和超限均清除重试状态，延期不能标作已呈现。不得增加独立线程或强制唤醒隐藏窗口。

服务端发起事件必须 flush：pacing timer 16ms 兜底 + send_close 后立即 flush； display source 保持 READ-only（epoll BOTH 会忙循环）。

frame callback 按上次发送的 pacing tick 节流，不得从新 commit 重新等 16ms； timer 按绝对相位推进，迟到跳过错失周期、不补发风暴。done 后立即 flush， Hidden 仍 hold；窗口销毁同时清除 callback tick 状态。纯调度测试在 window-model。

 tick 时暂无 callback 的窗口，稍后 commit 可消费同一尚未使用的 tick，避免错过检查就白等下个周期；timer 与 commit 共用一次性额度，不得改为每次 commit 无条件 done。

同一窗口的不同 surface/commit 在一个 pacing 周期内产生的 frame callback 必须追加，不得用后一次 `HashMap::insert` 覆盖前一次；每个 `wl_callback` 最终都要 done 或随 client 销毁，避免 GTK 等 frame-driven client 永久等待。

FeatherContours 为 v5 共享 caster 代际/投影矩阵与新旧混合，FeatherMask 保留 v4 清空/兼容，FeatherBlend 只更新标量。先校验当前 SurfaceHandle，每窗口保留最新状态，控制消息本批只注册一次 Calloop idle 合并呈现，纯效果不等 16ms 维护 timer；Guest frame callback、关闭/延期及后台节流仍由原 timer 推进。

缓存效果呈现不走 render_current/mark_group_presented，不移除真实内容的 deferred 状态，也不发送首帧/configure 确认；正常内容成功呈现后消耗同窗待处理效果，关闭清理。

## 弹窗与子表面

`popup_manager.commit(surface)` 必须在 `owning_window` 失败返回之前调用； `PopupManager::popups_for_surface` 读的是 commit 发布的状态。

popup/subsurface 带 buffer 的 commit 必须重绘 owning toplevel（新 buffer 的 attrs.damage 已被 `on_commit_buffer_handler` 消费，不能只看父窗口 commit 计数）。

`owning_window` 在 PopupManager miss 时仍走 `XdgPopupSurfaceData.parent`。

popup 新建/reposition 以实际 root 逻辑 target 约束，转换 root/嵌入窗口和多级 popup 的 parent geometry 原点；交由 Smithay 按 client 声明的 flip→slide→resize 规则处理，不用 1920×1080 固定桌面范围或无条件裁切客户端菜单。

`xdg_popup.grab` 成功后必须按 Smithay 上游安装 `PopupKeyboardGrab` 与 `PopupPointerGrab`，并处理已有不匹配 grab；只保存 `PopupGrab` handle 不构成协议实现。 `PopupManager::cleanup()` 必须周期运行，popup destroy 后也立即运行，使 client 自销毁的 popup 从 active stack 移出；下一次输入才能解除 seat grab 并继续转发。

pointer motion 必须按 renderer 的同一 popup origin 公式对 popup/toplevel/subsurface 树做 hit-test，并把命中的真实 surface 和 surface origin 交给 seat；popup grab 只限制 client 所有权，不会替 compositor 把始终指向 toplevel 的 focus 改成菜单 surface。

 outside-press 判断也必须复用同一 origin，禁止把 popup 错当作位于 `(0,0)`。

## 焦点与指针

无现存 pointer/keyboard grab 的 button press 必须先向目标 toplevel 发送 keyboard focus，再发送 `wl_pointer.button`。PICO container focus 回调是异步状态信号，不能代替 compositor 的同步 click-to-focus。

xdg_toplevel Activated 只随真实 seat focus 同步，popup/subsurface 解析到所属 toplevel；创建时不预设激活，失焦须清除，visibility/resize 不得重发陈旧激活状态。SeatHandler.focus_changed 持有 keyboard 锁，只使用回调传入的 surface，不回读 keyboard.current_focus。

pointer motion/button/axis 由调用方显式 `InputEvent::PointerFrame`；state 不得为每个子事件重复发 frame。Activity 与 debug INPUT_INJECT 都必须收尾 frame。滚轮目标同步的 motion 必须先独立提交一帧，再以 axis + frame 提交滚动；GTK 3 在同一 `wl_pointer` frame 同时收到 motion 与 axis 时只分发 motion。

`PointerAxis` 保留 Wheel/Finger source；只有 Wheel 发送 v120，Finger 只发连续像素值。

PointerAxis 的 Finger 双轴零值表示显式结束/取消，转换为两轴 axis_stop 并由调用方单独 frame；Wheel 零值不发送 axis_stop，非零 Finger 仍只发送连续距离，不合成 v120 或触屏能力。

## 输入法与剪贴板

**text-input-v3**：`TextInputManagerState` + `set_compositor_input_method(true)` （Smithay 补丁 0002）。Android IME 经 ControlMsg ImePreedit/Commit/Delete 注入； preedit/commit/delete 都必须先验 enable；focus window 变化时先 disable 旧 target 再 enable 新 target。

无 enable 的 client 记 `ime_fallback`，不假装成功。不记正文。已提交光标矩形取实际 text-input focus，沿用 renderer 的 root/embedded/popup/subsurface 原点映射至 owning container；连同当前 buffer 尺寸仅在变化时 upcall。重 enable 的编辑区 generation、content type 与窗口焦点分别跟踪，不能因 owning WindowId 相同而漏切换。

**剪贴板**：`SelectionHandler` 将普通 Clipboard 复制事件经有界管道交给 Host 系统剪贴板桥，优先实际纯文本、其次受支持位图；同一事件的原有历史采集保持图片优先。敏感源不采集，Primary selection 仍由原路径管理；同步不替换 Guest selection。用户显式粘贴 Host 文字、复制截图时仍可走既有的 selection 提供者，不向 Guest 暴露整份历史。

宿主剪贴板 offer 保存不可变数据快照；支持有界文本与 image/png。发送管道不阻塞合成器，所有 offer 共享 4 个传输名额、每次最多 5 秒，PNG 上限 16MiB；错误关闭本次 FD，不伪造发送成功，不记录正文。实现见 [Wayland 剪贴板](../../../native/crates/wayland-core/src/clipboard.rs)。实际互通需分别观察双向文本、图片传输和取消后的资源释放。

## 跨窗拖放

**客户端 DnD 桥接**：`ClientDndGrabHandler::started` 在 Smithay 安装 grab 前取得已验证的源窗口/按钮，产生 token；`dropped` 在 pointer 锁内只清理会话与发结果 upcall，不得调用 pointer 查询/结束 grab。Host v1 motion 复用正常 surface-tree hit-test， drop/cancel 按当前目标释放全部 seat 按钮，不能重新定向回原 press owner。

 MIME/action、data offer、FD 传输及 finish 保持 Smithay 标准协议；不记录 URI/文件内容。未获 Host ACK 两秒、源/目标关闭或资源消失必须取消。拖放图标只支持有界 wl_shm ARGB/XRGB 快照并持续发送 frame callback；其它格式用 Host 通用图标，不影响协议。
