# compositor-host 模块约定

- Compositor启动JSON传递Host计算的initialWindowMaxWidth/Height小档内容预算及initialWindowTransparentEdgePx单侧边缘；Native按窗口倍率放大外沿后扣除固定frame。Host使用launcher默认dp及实际Spatial density；不得在该模块复制尺寸或Android全局密度。此预算只用于普通root首窗，不作为永久max。

## 责任
- `CompositorNative`：JNI facade（类名 `com.zkwz.spatialstudio.compositor.CompositorNative`），
  nativeStart/nativeStop/nativeSurfaceReady/Gone/nativePointer*/nativeKey/nativeFocus/
  nativeReadback/nativeRequestApplicationClose/nativeForceStopApplication/nativeCloseWindow/nativeSetLaunchId/nativeExtractXkb/
  nativeImePreedit/Commit/Delete/nativeClipboardSet。
- `CompositorHost`：CompositorState 状态机（Stopped/Starting/Running/Failed）、
  LinuxSurfaceSink 实现、upcall 全部 marshaling 回主线程（PICO 容器调用必须在主线程）。
  IME enable/disable/cursor 转给 `LinuxImeTarget`；保留当前稳定 WindowId 的配置与光标快照，
  late attach/Activity recreate 补发，disable/stop/fatal 清理；detach 校验 target 身份。
  Guest 剪贴板 upcall 在已有焦点约束下将复制内容交付公共系统剪贴板桥，独立于原历史消费者。
- `AudioSink` 是 `runtime/audio.pcm`（s16le/48kHz/stereo）唯一读者，向低时延 AudioTrack 播放。只有可见声环订阅时才把混音交给共享后台频谱分析；不再开 FIFO，不记录 PCM，不开麦克风。播放器元数据和控制不进音频线程。
- `XkbManager`：xkeyboard-config 资产解压 + marker 文件（`xkb-extracted-v1`）。

## 不得承担
- 不得依赖 `:app`；不得直接 import `com.pico.spatial.*`（只经 spatial-window-host facade）。
- 不处理 PICO 容器生命周期（那是 spatial-window-host 的职责）。

## 依赖方向
spatial-window-host、runtime-supervisor-api、diagnostics。

## 约定
- `nativeStop` 会 join 合成器线程：必须在 IO 线程调用（main 线程会 ANR）。
- `GuestDragState` 管理单 seat 拖放 token 与源按钮租约；native started 到达即同步取得租约，
  主线程经 window-host 开始 Android 拖放。有效租约期间屏蔽原始 pointer 与失焦释放，
  终止仅通过 v1 拖放通道；DROP 后的 ENDED/CANCEL、旧 token 回调不能覆盖结果。
  源/当前目标关闭、Surface 销毁、会话停止或 native 故障必须收敛租约并释放系统拖放。
  成功由 Smithay MIME/action 验证报告，文件传输与应用消费另作真机验收。
- launchId 关联：upcall `onWindowRequest(windowId, appId, pid)` → launchLookup(pid) →
  `nativeSetLaunchId`（peer pid 查询 supervisor 的 guests 注册表）。
- **关闭监管回退**：`onCloseEscalated(windowId, launchId?,
  stage)` 在 compositor 线程到达，marshaling 回主线程后只做两件事：
  记 `CLOSE_ESCALATED` 事件 + `stage=="term_sent" && launchId != null` 时
  调构造注入的 `stopLaunch(launchId)`（supervisor 侧幂等/liveness 检查，
  不猜 pid）。构造参数 `stopLaunch` 由 AppGraph 注入
  （`appScope.launch { supervisor.stopLaunch(...) }`）。
- 每帧指标留在 native JSONL，Kotlin 侧无 onFramePresented upcall。
- 占位请求通过 onWindowRequest.preparing 传递；首 buffer 的同版本请求只更新既有容器自然尺寸与约束，不关闭重开。独立 onWindowFrameSubmitted 只在该 SurfaceHandle/revision 的真实内容首次成功交换时到达，主线程再次核对端点身份后更新 window-host 的 contentReady；不按计时或日志决定隐藏动画。
- Shared/Full 切换期间由同一回调队列保留最新窗口请求及元数据，工作区切换结束才交 window-host。关闭、内嵌版本替换及会话停止清理等待请求；迟到事件不另外启动 Guest。
- 客户端自主 `window_geometry` 尺寸变化经 `onWindowResizeRequest` 合并到最新值并调用
  spatial-window-host；Activity/Surface 尚未 ready 时保留请求，`onSurfaceReady` 后补发。
  该路径只按 windowId/尺寸工作，禁止按 app-id、可执行文件或 toolkit 特判。
- onWindowMinimizeRequest携带原生已提交显示根的WindowId和presentationRevision，回到同一主线程队列后由window-host执行系统最小化；不自行改变Surface、输入或模型状态，不复用关闭接口。
- LinuxSurfaceSink 的 SurfaceReady/SizeChanged 独立传递实际输出像素和 Guest 渲染预算；Full 默认两者相同，Shared 放大镜保持 Guest 预算、增大或缩小实际输出。JNI 不按输出像素自动修改客体分辨率。
- Linux 返回按标准键鼠输入进入合成器，由窗口所属客户端自行处理。compositor-host 只按单 seat 和实际 WindowId 派送输入。
- Android/PICO 每个空间窗口各有 Activity，但 Wayland 只有一个 seat；pointer button
  所有权必须在本模块全局去重。跨 Activity 的 release 路由回原 press 窗口；新窗口
  press 若发现旧 owner，先给旧 owner release+frame，禁止遗留 Smithay click grab。
- `LinuxSurfaceSink.onSurfaceReady` 的内容圆角半径必须原样经 JNI 传给 native；它描述
  Surface 内可见 xdg geometry 的小圆角，不是 PICO WindowContainer 外框半径。

- `requestApplicationClose` 只发送 Wayland 应用关闭请求，不关闭 PICO 容器，不建立超时升级票据；应用可保留窗口处理保存/取消。容器丢失由 window-host 重新承载，终态确认走独立回调。
- `forceStopApplication` 是明确的实例强退，独立 JNI/控制消息，不发送 xdg close。native
  使用 Wayland socket 的受信任进程身份，未知身份仅可回退 supervisor 已登记 launchId；
  不按应用名或显示 PID 猜测进程。运行列表必须确认共享实例及未保存内容的影响。

- observeWindowsForStop 只允许非主线程调用，将原生角色数映射为 EMPTY/PRESENT/UNKNOWN；负值绝不等同于空。它是快照，不是阻止下一刻 Guest 新建窗口的租约。

- beginSessionStop 与 start 共享生命周期准入；Starting/重复许可拒绝。正 token 必须 finally 配对 finish，重复/过期 finish 不得清掉当前许可。最终 Host 检查与成功停止后的清理都排到监听器同一个 mainHandler，不能用可能绕过同步屏障的另一个 Main dispatcher 代替。失败恢复协议分派；成功 join/音频清理/Host 状态清理完成后才开放启动。

- onWindowMetadataChanged 原子传输原生 app_id/标题快照，主线程更新稳定 WindowId；初始 peerPid 写入注册表。目录/进程名称解析属于 app 组合层，标题日志只记长度，不记录文档标题。

- beginSessionStop的discardWindows默认false，普通停止继续要求无原生角色；只有ApplicationRestartWorkflow的一次性“已全部保存”确认可传true。在相同停止令牌下暂停派发/禁止启动，失败恢复原display source，真实会话退出后join并清理。不得把此授权传播给正常close、Back或休眠恢复。

- onWindowPresentationChanged 只在 native 目标帧成功后到达；主线程按 revision 退役旧端点，释放其输入租约、Surface 与 IME，再调用 window-host 的显示退役接口。onWindowRequest 和 nativeSurfaceReady 透传 presentationRevision；旧端点退出不等于 nativeCloseWindow。

- 宿主截图经clipboardSetImage/nativeClipboardSetImage传递至单一合成器，PNG上限16MiB；不转为文字或按应用名称路由。实际图片消费与Android URI授权各自验证，不把剪贴板入队当作应用粘贴成功。

- onFeatherContours透传v5共享不可变caster、进程内资源代际及行主序透视矩阵，每侧最多三个直接样本；onFeatherTransition保留v4清空/兼容入口。稳定WindowId、当前Surface handle与实际目标尺寸随消息传递，校验有限参数、来源数量、256×224及存活，JNI再校验FP16并取得引用；onFeatherBlend仍只传标量。无CPU像素或应用名特判，整体opacity由显示侧控制；几何/family与超过预算的完整GPU聚合属于spatial-window-host。
