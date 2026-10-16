# :spatial-window-host 模块约定

- 普通Linux首窗以小档880×600dp为基准，中125%/大150%的外沿上限分别为1100×750dp/1320×900dp；Host使用当前Spatial density，把小档内容预算及childWindowFrameConfig单侧透明边缘经compositor启动JSON传入Wayland。Native先等比放大外沿再扣除固定frame。基准不是用户手动改大的launcher当前尺寸；不更改后续resize或client固定/最小约束。Activity重建读取稳定WindowId与generation对应的最新内容尺寸，实际Surface变化同步保存；不得重新消费旧Intent中的首窗尺寸。

## 责任
PICO SDK 窗口层唯一适配器：容器模板注册、open/restore/close（`SpatialWindowHost`）、
`WindowContainerRegistry`、density 解析、`LinuxContainerActivity`（SurfaceView + 近透明 `LinuxImeView`：标准 `InputConnection` /
系统 IME；`LinuxSurfaceSink` 转发 surface/pointer/key/focus/IME/clipboard）。

## 约定
- **无静态单例**：`SpatialWindowHost.instance` 已移除；Activity/receiver 经
  `SpatialWindowHostProvider`（由 :app 的 SpatialApplication 实现）取实例。
- `DevProbeReceiver` 位于 **debug 源集**（release 物理不存在）。正式
  `MediaPlayerActivity` 注册独立 `media-player`
  容器，持有 TextureView decoder Surface/控制 UI/容器生命周期；解码、音频焦点、状态机与指标属于
  `:media-bridge`，不得退回 Wayland RGBA。Debug 产品 Gate 可在暂停态用 PixelCopy
  读取 Linux Surface；媒体实际 decoder 画面用 `TextureView.getBitmap`、窗口透明外缘/四角用
  View tree snapshot 验证，并与同时间点 reference frame 比较。这两类抓图都不能扩大为
  PICO Shared Space 最终光学合成证据。Gate 应故障注入一次
  destroy/create；像素只准暂存 app cache 和本轮 `tmp/` 报告，不得进入 JSONL，脚本
  结束必须清理设备缓存。首个 Surface 可能晚于 Activity ticker 启动，ticker 在
  controller 尚未创建时仍须继续调度。视频容器允许用户自由改变窗口比例，但视频
  TextureView 的显示边界必须按媒体元数据 fit-center，剩余区域用黑边填充；解码 Surface
  buffer 固定为媒体源的实际尺寸，只在媒体元数据变化时更新，禁止硬编码 1920x1080 或
  用 `MATCH_PARENT` 把画面非等比拉伸。窗口连续缩放只改变显示边界，不得逐尺寸重配
  decoder BufferQueue。诊断抓帧可为控制内存等比缩小，但必须记录实际抓帧尺寸。
  内容小圆角必须消费共同 bundle 字段，同时作用于内容容器与 TextureView；由于
  `clipToOutline` 对复合子 View 的设备行为不足以独立作为证据，内容容器还必须在
  `dispatchDraw` 中按同一 round-rect path 裁切，保证底部控制条与顶部画面四角对称。
- Debug `BackgroundVideoBenchmarkService` 只用 Android `MediaPlayer` + PRIVATE
  `ImageReader` 验证无窗口 Codec2/BufferQueue 基线，不得注册或打开 PICO
  WindowContainer，也不得把结果写成空间出图证据；重复 start、配置失败和 Service
  销毁都必须释放 player、ImageReader、wake lock 与前台通知。
- Debug Linux 窗口截图只枚举当前 `linuxSurfaces` 中仍存活且 Surface 有效的目标，结果使用
  `window_capture_result` 与唯一 request ID；PNG 只进入 app cache 和本轮 `tmp/`，不能把
  PixelCopy 扩大为 PICO Shared Space 最终目视证据。
- Debug `DevProbeReceiver` 的
  `RESTORE_WINDOW` 与产品显示共用同名称/非空tag的openWindowContainer复用路径；
  Shared Space不得使用仅Stage适用的restoreWindowContainer。只响应显式操作，不自动循环抢焦点。
  `INPUT_INJECT`：kind 0 motion / 1 press / 2 release；press 不带坐标，dismiss
  用 last_pointer，smoke 必须 motion 先行；每次注入后 receiver 显式发
  `onPointerFrame`，native state 不再重复补 frame。
  媒体 open/control/capture/recreate/resize/close 已迁到 :app 的显式
  `RuntimeProbeService`，不得重新注册为 manifest broadcast。
- `LinuxContainerActivity` 转发 `ACTION_SCROLL` 时必须用事件携带的当前坐标先提交
  motion + frame，再单独提交 axis + frame；禁止把 motion 与 axis 合进同一 Wayland
  frame，否则 GTK 3/LibreOffice/GIMP 只分发 motion 而丢失滚动。历史事件坐标必须与
  对应的 historical eventTime 成对使用。
- Android/PICO Back 在 Linux 内容窗口按打开时冻结的能力策略路由：`history-alt-left`
  注入 guest Alt+Left，`history-browser-back` 注入标准 Linux Browser Back 键，并同时
  消费 Swan 对同一实体输入随后触发的平台 Back 回调；`pico-system` 请求正常 guest 关闭，不直接 finish。
  只覆盖 `dispatchKeyEvent` 不足以阻止平台回调销毁
  WindowContainer；两段投递只能按 Android uptime 的同次输入窗口关联，不能重复注入。
  Wayland 没有 handled 回执，禁止用超时或画面变化判断，也禁止按 appId 在 Host 特判。
  声明 guest 能力时，鼠标
  Back/Forward 分别转为 evdev `BTN_SIDE/BTN_EXTRA`；未声明的 Back 请求正常关闭，
  Forward 仍直通。未知按钮不得回退成左键。
- PICO 数字 containerId 不得持久化；业务 ID 只用 `WindowId`。
- 空间状态变化的 DEBUG `window_visibility` 记录原始 focused/onstage/sighted、派生 tier、
  Android focus 与 uptime；Android window focus 另记 `activity_lifecycle`。只在状态变化时
  记录，不采集眼动数据；`isSighted` 是视野内可见，不是眼睛注视。这些诊断不改可见性策略。
- Linux 容器初始尺寸取首个真实 `xdg_toplevel` 的 `window_geometry`，不回退为统一 1920×1080；
  Surface 尺寸变化必须回送 xdg configure。PICO Swan Planar 物理边界为
  640×360～5400×3600。客户端 buffer 外围的透明 CSD 阴影由 compositor 按 geometry
  负偏移裁掉，Activity 输入坐标由 native 补回 geometry 正偏移。`min=max` 的固定窗口
  仍拒绝用户 resize；低于 PICO 下限的轴只扩容透明画布，不得非等比拉伸内容。
  明确 parent 的 transient 大于 root 时，可临时扩展同一 PICO 容器边界以容纳 child；
  这不能改变普通 xdg min/max，最后一个溢出 child 关闭后必须恢复 root 原尺寸和边界。
- PICO OS 6 的 WindowContainer 外层 32dp 系统圆角不可调。非 launcher 容器默认在应用
  content/Surface 外增加可选透明 frame；PICO resize/min/max 使用加 frame 后的尺寸，
  Wayland/媒体布局和输入仍使用内部内容尺寸。构建属性
  `spatialChildWindowTransparentEdgeDp` 默认 12，设为 0 必须完整恢复旧 edge-to-edge 风格；
  launcher 不受该配置影响。透明 frame 内的 Linux 可见 geometry 使用独立的 8dp 小圆角，
  不得按 `32dp - frame` 推导成接近系统外框的大圆角；不得重新引入 GTK CSD 阴影充当 frame。
- internal API 调用需文件级 `@Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")`。
- 包 `com.zkwz.spatialstudio.windowhost`；错误码段 1001-1005。
- Linux 非配置重建的 onDestroy 先通知旧 SurfaceGone，再按 generation 处理容器丢失；
  旧 Activity 的迟到 Surface/输入/IME 回调不得触碰新端点。guest 已结束的 CLOSING 只确认
  终态；其它销毁保留 Linux 模型、父子关系与稳定 WindowId，发正常 close，700ms 后至多
  新建一次容器。普通应用若已退出则不重建；保存提示继续承载在新容器中。
- 新容器未产生 Surface 不设强退期限（头显休眠/后台可以延迟显示）。创建失败或恢复端点
  再次销毁保留文档与记录，不自动循环；用户“显示窗口”才允许新 generation 重试。
  SDK closeWindow 是终态拆除入口，不能拿来表达正常应用关闭意图。
- `LinuxSurfaceSink` 是 compositor-host 实现的接口；本模块不实现它。
- `LinuxGuestDrag` 将标准 Wayland 拖放承接为 Android 全局拖放；只携带私有 MIME 的会话 token，
  不把 guest URI/文件正文交给系统。源/目标均按稳定 WindowId 路由，坐标减透明 frame 后复用
  Surface→buffer 变换。失焦或系统捕获产生的 ACTION_CANCEL 不结束有效拖放，只有 DROP、
  ENDED、端点销毁/Surface 销毁交给中央状态机收敛；Android result 不等于数据已被接收。
  可读客户端图标有界传输并等比显示，否则使用清晰的通用图标；不得按应用名适配。
- `LinuxImeView` 使用全窗透明像素、正常 View alpha 的 `InputConnection`（不要 1×1）；
  维护有界的当前组合区 Editable、UTF-16 选区与 batch/extracted 状态，不伪造 guest 文档上下文。
  光标矩形取 Wayland 已提交状态，经 root/embedded/popup/subsurface 原点及内容 buffer→View
  变换生成 CursorAnchorInfo；透明 frame 只由 View 全局矩阵计入一次，layout/resize 重新发布。
  重复点击按已加载的linux.softKeyboardOnClick偏好请求显示，不重建有效连接；旧连接关闭/写入及旧 Activity detach 不得操作新连接。
  未同步的 guest 周边文本重组合、代码点删除/自动纠正不假装支持；候选 UI 仍属于系统 IME。
  点击窗口 `offerIme()` + text-input enable；关闭软键盘入口仍建立编辑焦点和InputConnection，保留物理键盘IME及组合/选区/光标反馈，不按点击重复hide或restartInput。Activity消费Application偏好流并在销毁时取消，未加载前使用隐藏策略，现有/新建/重建窗口统一恢复。
  硬件键消费掉，避免 IME 与 Wayland 双写。scanCode=0 时用 `LinuxKeycodes` 映射（KEYCODE_A≠KEY_LEFTCTRL）。
  滚动：Android 14+ 触摸板 `AXIS_GESTURE_SCROLL_*_DISTANCE` 保留像素、反转
  finger travel 为 Wayland 内容滚动方向（含 historical samples）；设备若只有
  `AXIS_GESTURE_*_OFFSET` 比例轴（Swan `station_touchpad`），按 guest buffer 尺寸缩放；传统
  `AXIS_V/HSCROLL` 才换算为 wheel + v120。触摸板 contact 不得伪造 BTN_LEFT，
  touch/generic 两条路径共用按键去重状态，避免滚动变拖选和重复 press。
  已转发的 touch/generic event 必须消费，额外触点不得伪造鼠标点击。
  物理键组合原样交给客户端；Android/PICO 任一失焦都释放所有已转发按键，避免
  Shift/Ctrl 与 pointer grab 粘连。pointer button 的最终所有权/去重属于
  compositor-host 的单一 Wayland seat；本模块不得因当前 Activity 未见 press 而
  丢弃 release（press/release 可能跨 PICO WindowContainer 到达）。

## 测试
JVM 单测覆盖纯逻辑（spec→px、registry/generation/显式恢复/终态竞态、tag、bundle 键、窗口约束归一化）；需要验证容器/Activity
改动时显式运行 `scripts/smoke-device-linux.sh --full`（density=2.0、
960×540dp→1920×1080px 事实基线）。
媒体画面纯逻辑单测覆盖黑帧、二维内容、条纹误判、动态 hash 与外缘/四角 alpha；
实际 TextureView 像素、reference 一致性、四角、destroy/create 后续播仍由
`scripts/test-media-player-linux.sh` 真机断言。

- WindowRecord 的 contentSource 由 Linux/Host 媒体注册入口显式写入，不按 appId、标题
  或 containerName 推断；媒体标题在注册时保存，仅作 UI 展示。来源随状态/标题/parent
  更新保留。OPEN 仅表示既有容器状态，不承诺 Surface 就绪或未来工作区可迁移。
- 同步 SDK 关闭异常必须恢复仍存活记录的原打开状态，便于用户重试；不得重建已移除
  的 WindowId，也不把关闭失败恢复解释为端点迁移。
- MediaPlayerActivity 取得有效 WindowId 后立即保存关闭所有权，先于路径/来源校验；
  来源拒绝或缺路径导致的提前 finish 也必须经 onDestroy 清理注册表，避免幽灵窗口。

- 窗口显示名由注册表的 applicationName/title 生成有界单行文字，LinuxContainerActivity 与 MediaPlayerActivity 共用 Activity title/TaskDescription label 绑定；Swan OS6.2 每个容器独立 Task，不改模板名/业务 WindowId。生命周期观察覆盖暂停态及重建；Linux Activity 配置重建不能当作容器关闭。名称仅用于展示。

- 默认主窗口只从DefaultWindowContainer绑定弱Activity引用；restartLauncher只在旧会话已观察退出、compositor已清理后关闭全部已登记内容窗口，并等待真实销毁，再用Android makeRestartActivityTask重建主窗口。新的DefaultWindowContainer绑定后才确认重开成功；不使用killProcess、延迟Alarm或系统默认窗口数字ID。

- Android→Linux剪贴板只消费有界inline text（UTF-8最多64KiB）；禁止焦点/点击回调调用coerceToText、自动读取URI/文件/Intent或转换成路径。检查长度先于复制，超限整体拒绝，保留系统剪贴板与独立文件拖放契约；日志仅长度/结果。

- 显示既有窗口保留WindowId/tag/generation/guest peer；Linux重发当前尺寸、父关系和代次，媒体保留原始打开参数。
  打开参数仅在Host私有内存中复制，窗口关闭同步释放，不输出媒体路径。Boolean返回仅表示请求已发送，
  不证明焦点、位置或头显可见；关闭中/不存在窗口拒绝，失败恢复仍遵守显式generation重试。

- 传统wheel通道保留分数格，不设最小步长下限；finger与wheel分别转换。当前试用8连续单位/格，native按8单位换算一格120的v120计数；两侧必须同步，不按GIMP/imv或窗口名乘补偿倍率。连续距离减小不保证使用格数的应用同步减速，实体手感仍需确认。

- Linux 容器 Bundle 同时携带 presentationRevision 与 generation；Activity 的 Surface、输入、销毁及恢复回调均核对二者。显示迁移退役先移除旧端点所有权再按精确 tag 关闭 PICO 容器，不调用 registry.onClosed、不请求 Guest close、不启动容器恢复；新的显示版本使用不同 tag，拒绝旧 Activity 的迟到回调。SDK 退役失败保留精确 tag 并报告错误，真实 Guest close 再清理。

- LinuxLoadingView 在内容区域绘制无文字旋转动画；WindowRecord.contentReady 默认 false，Surface 丢失/重建时复位，只有匹配 generation/revision 的真实帧回执才能置 true 并隐藏动画。同窗自然尺寸更新同步 PicoWindowSizing 和最新内容尺寸；不以 OPEN、固定延时或假 buffer 冒充内容就绪。Debug 默认 PixelCopy 仍抓 Linux Surface，capture-window-ui 显式抓 Android Window UI，两者分别标记来源，均不代表头显最终合成。

Host播放器通过SpatialActivityDelegate与容器DSL承载Spatial UI，文件选择和播放设置复用同一个官方SpatialPopup，固定360×400dp、物理右侧外凸24dp，下沿位于实测底栏高度加12dp间距上方；初始选片与播放使用同一定位器，主窗口缩放不改变面板尺寸及右侧距离。禁止恢复强制等高的Subwindow或另建重复侧窗。文件浏览逐目录有界读取Linux home，默认隐藏点文件/目录、显式开关显示，禁止符号链接越界；路径统一canonical后计算相对路径。无源状态不创建decoder Surface，常驻底栏且画面点击不隐藏；视频仍走原TextureView/GPU输出及中央透明frame/小圆角。进度条按绝对指针坐标定位，空白按下直接定位、越界保持端点，不能用累计delta替代。固定面板内容可滚动，主窗口缩小时允许面板向上延伸以保持底栏可用；底栏自身仅定义上方圆角，但整个底栏必须按共同edgePx/cornerPx裁在主窗口内容小圆角内，不得以直角填满透明frame或覆盖窗口下角；浮窗仍在独立弹层，不受该裁切限制。浮窗与控件共用深色配色及显式内容色。Debug测试选择只触发当前目录已显示的精确按钮；抓图注明PixelCopy、View树或Texture来源，均不代表头显最终合成。
