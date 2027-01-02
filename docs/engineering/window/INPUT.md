# 按键、滚动与输入法

[工程约定](../README.md) · [模块职责](../../../SpatialStudio/spatial-window-host/AGENTS.md)

## 焦点、返回与按键

Android/PICO Back 和 Full 底栏返回统一向目标 Linux 窗口发送标准 Browser Back 键，同次 KEYCODE_BACK 与平台回调按 Android uptime 关联。实体鼠标 Back/Forward 向指针目标透传 evdev `BTN_SIDE/BTN_EXTRA`，同时消费鼠标产生的 Android Back 别名。Wayland 由客户端解释收到的事件，显式关闭走原关闭入口。未知鼠标按钮不得回退成左键。

除已启用的工作台快捷键外，物理键组合原样交给客户端；Android/PICO 任一失焦都释放所有已转发按键，避免 Shift/Ctrl 与 pointer grab 粘连。pointer button 的最终所有权/去重属于 compositor-host 的单一 Wayland seat；本模块不得因当前 Activity 未见 press 而丢弃 release（press/release 可能跨 PICO WindowContainer 到达）。

硬件键消费掉，避免 IME 与 Wayland 双写。scanCode=0 时用 `LinuxKeycodes` 映射（KEYCODE_A≠KEY_LEFTCTRL）。

[快捷键功能](../../design/desktop/experience/navigation.md#shortcut-features)使用同一份已提交偏好。共享和沉浸空间在应用按键分发前识别滚动和快捷输入，消费已接管按键的重复事件和释放。快捷输入按当前窗口或自有编辑会话保存前缀状态，失焦、录入或换窗时取消。自有编辑器提交到当前输入连接。Linux 粘贴先把文本提供给当前会话，再发送 Ctrl + V，仍按住的其他修饰键临时释放后恢复。不会把快捷输入文本写入 Android 系统剪贴板。

快捷输入与输入引擎使用同一份当前空间的有效输入法。PICO 输入法生效时关闭快捷输入入口并取消已开始的序列与列表，保留已保存的偏好和已接管按键的释放。

列表快捷码在同一按键入口分流，只把展示请求交给当前窗口或自有编辑器。沿用候选窗的非聚焦空间弹窗与 Stage 附件，复用同一定位函数和光标下方 8 dp 间距。文字光标缺失时，Linux 复用合成器的窗口指针坐标，按正文尺寸映射，Shared 加上 View 在窗口内的偏移。Shared 标准键盘沿用系统输入连接和自动弹出行为，同时复用自有编辑会话处理物理快捷键并定位光标。主线程统一管理 3 秒收起与失焦取消，列表内容不进入输入连接、剪贴板或日志。

## 触控板和滚轮

快捷键滚动按目标窗口最近的正文位置发送滚轮一格。合成器宿主随内容尺寸维护位置，初始取中心，在真实指针移动时更新，随表面一起释放。定位和滚动分帧发送，按键指定的逻辑方向不受鼠标反向设置影响。

`LinuxContainerActivity` 转发 `ACTION_SCROLL` 时必须用事件携带的当前坐标先提交 motion + frame，再单独提交 axis + frame；禁止把 motion 与 axis 合进同一 Wayland frame，否则 GTK 3/LibreOffice/GIMP 只分发 motion 而丢失滚动。历史事件坐标必须与对应的 historical eventTime 成对使用。

Android 14+ 的 `AXIS_GESTURE_SCROLL_*_DISTANCE` 保留像素和内容滚动方向，包括历史样本。设备只有手指位移比例轴 `AXIS_GESTURE_*_OFFSET` 时（如 PICO Space Pro 的 `station_touchpad`），按 Guest buffer 尺寸缩放并反向。仅传统 `AXIS_V/HSCROLL` 转为 wheel 与 v120。

touch/generic 两条路径共用按键去重状态，避免滚动变拖选和重复 press。已转发的 touch/generic event 必须消费，额外触点不得伪造鼠标点击。

两指触控板滚动可能以 SOURCE_MOUSE、TOOL_TYPE_FINGER、pointerCount=1 且 CLASSIFICATION_TWO_FINGER_SWIPE 经 dispatchTouchEvent 投递，DOWN/UP 没有轴也属于同一手势。按分类/明确滚动轴优先路由并固定起始目标，不合成 BTN_LEFT；像素滚动距离与 Wayland 内容方向同号，比例手指位移轴才反向，历史时间/轴逐项保留。

触控板速度由 Application 注入 linuxTouchpadScrollPercent 流，默认 100%，范围 10%～200%、步长 10%；Activity 在主线程消费，按样本在坐标换算后缩放 finger 双轴连续距离，覆盖像素与旧比例轴，保留方向/历史/锚点且 wheel 不变。销毁时取消设置订阅，无输入观察器。

传统 wheel 通道保留分数格，不设最小步长下限；finger 与 wheel 分别转换。当前试用 8 连续单位/格，native 按 8 单位换算一格 120 的 v120 计数；两侧必须同步，不按 GIMP/imv 或窗口名乘补偿倍率。连续距离减小不保证使用格数的应用同步减速，实体手感仍需确认。

拖动滚动由 Application 提供唯一 windowDragScroll 实际模式布尔流，每次 Application 启动为 false，运行中状态保留且不跨进程恢复；所有窗口直接消费且无每窗记忆，Shared 仅设置页管理，Full 快捷入口写入同一设置；窗口侧栏不提供滚动按钮，关闭时取消现有滚动接触。鼠标主键、眼手和手柄接触共用延迟轻点/拖动转 finger 轴及双通道去重，实际滚动距离统一为原始拖动位移的 0.5 倍，触控板滚动证据优先、滚轮保留，次键镜像不伪造主键。

motion/axis 独立 frame，历史坐标/时间成对，结束/取消发双零 finger 停止；失焦/resize/切换/销毁取消并吞尾事件，旧端点不触碰新端点。

## 跨窗拖放与粘贴

`LinuxGuestDrag` 将标准 Wayland 拖放承接为 Android 全局拖放；只携带私有 MIME 的会话 token，不把 guest URI/文件正文交给系统。源/目标均按稳定 WindowId 路由，坐标减透明 frame 后复用 Surface→buffer 变换。失焦或系统捕获产生的 ACTION_CANCEL 不结束有效拖放，只有 DROP、 ENDED、端点销毁/Surface 销毁交给中央状态机收敛；Android result 不等于数据已被接收。

可读客户端图标有界传输并等比显示，否则使用清晰的通用图标；不得按应用名适配。

Android→Linux 的显式粘贴只消费有界 inline text（UTF-8 最多 64 KiB）；不将 URI 或 Intent 转成路径。便签历史和系统粘贴互相独立：仅在 Android 允许读取时自动收录当前文字或取得授权的剪贴图片，Guest 从现有 selection 提供者取数，不自动向两端写回。保留原来的文本长度、敏感项与图片解码策略，日志不得包含正文或内容 URI。

## 编辑器与候选

`LinuxImeView` 使用全窗透明像素、正常 View alpha 的 `InputConnection`（不要 1×1）；维护有界的当前组合区 Editable、UTF-16 选区与 batch/extracted 状态，不伪造 guest 文档上下文。

光标矩形取 Wayland 已提交状态，经 root/embedded/popup/subsurface 原点及内容 buffer→View 变换生成 CursorAnchorInfo；透明 frame 只由 View 全局矩阵计入一次，layout/resize 重新发布。重复点击按已加载的 linux.softKeyboardOnClick 偏好请求显示，不重建有效连接；旧连接关闭/写入及旧 Activity detach 不得操作新连接。

未同步的 guest 周边文本重组合、代码点删除/自动纠正不假装支持；选择系统输入法时候选 UI 由系统 IME 承担，选择内置输入法时由下述 Host 候选层承担。Qt 与 Wayland 使用相同的 Android 编辑类型。Qt 的预编辑、提交和删除均携带焦点代次，经同一队列交给 Fcitx 前端。单步退格或向前删除转为一对 Qt 键事件，范围删除按当前上下文的 UTF-16 边界换算为码点。

点击窗口 `offerIme()` + text-input enable；系统输入路径关闭软键盘入口仍建立编辑焦点和 InputConnection，保留物理键盘 IME 及组合/选区/光标反馈，不按点击重复 hide 或 restartInput。Activity 消费 Application 偏好流并在销毁时取消，未加载前使用隐藏策略，现有/新建/重建窗口统一恢复。

Shared Linux 窗口在 hidden/builtin 及 hidden/english 下只保留实体键盘焦点，不声明 Android 文字编辑器、不提供系统文字 InputConnection；重新协商时隐藏旧系统输入，按键由 Activity→CompositorHost 分流，builtin 进入同一内置引擎，english 直接交 Guest，不让 PICO 预先做中文组合。全功能键盘仍保留原 TYPE=26 协议，system 路径保持。

中文候选由 ChineseInputController 按内置输入法偏好、实际编辑焦点及 epoch 串行处理，系统输入法及英文选项直通；隐藏入口与全功能模式可选择内置输入法，显示普通入口仅允许 PICO 系统输入法；内置模式接收的 ASCII 提交经同一引擎处理，真实引擎提交不回送过滤器。Ctrl＋空格的中英文状态跨编辑区保留，候选文字/面板按 50%～200% 偏好缩放；Shared 候选窗浮起层距使用 SDK 默认的 1/2（平台整数精度取最近值），仅限候选所属窗口，SDK 后续属性提交也须维持，不改变其他弹窗或 Full。

候选 SpatialPopup 不获得编辑焦点，锚点使用 LinuxImeView 的真实 CursorAnchor 同源变换，候选位于光标下沿再向下 8dp 并允许超出父窗，不向上翻转。旧编辑区/窗口/模式响应必须丢弃，已转发原始修饰键在焦点变化前配对释放；日志不得输出拼音、候选或提交文字。

输入法偏好只由设置层归一化，键盘模式不得改写持久选择；沉浸模式 SYSTEM 临时生效为 BUILTIN 且不调用 PICO 系统输入法，离开恢复原偏好，显式 ENGLISH 仍直通。Shared 的 system 及两模式 english 立即清空候选并关闭侧车，过期工作在执行前及响应后均拒绝。引擎发现与输入共用同一串行队列，非 builtin 发现结束后回收临时侧车，不能让旧关闭请求中断新的 builtin 选择。

## 全功能键盘

全功能键盘使用私有 PC 协议：inputType 精确 26、keyCodeCommand 中的 Windows VK 独立映射到 Linux evdev，不将 PC 键码交给 Android 映射。PicoPcKeyboardSupport.canRequestInput 只静默检查当前存在选中且启用的 IME，不限制包名、版本、APK 大小/摘要、拆包或精确系统 API 版本，不缓存实现白名单，也不把前提检查当作功能通过。

实际功能按真实连接、IME 可见、严格回调字段/动作/键码及成功投递的按下释放配对核验；每个新连接的 pcKeyPairVerified 缺省 false，未输入、未配对、投递失败或旧连接不能产生通过结果。私有协议没有静默能力查询，禁止伪造握手、自发按键回调或超时无输入判不支持；显式诊断注入只证明接收端，不能证明 IME 发送链路。切换协议先提交当前组合并退役旧连接；当前连接且窗口有焦点才接收按下，失焦/键盘关闭/端点销毁/模式切换释放 PC 键，旧连接回调拒绝。

物理键和 PC 键分别持有、按并集合投递，释放一种来源不能释放另一来源仍按住的键；日志不写私有回调正文或键码。

Shared Linux 全功能键盘以真实光标下方 8dp 的候选辅助 Popup 为主入口，36dp 按钮/20dp 键盘图形与候选同层同行、默认 1/2 浮起层距，不抢编辑焦点。全功能模式下 WindowSideControls 始终保留原 48dp 工具栏键盘按钮，不受真实光标存在与光标按钮显隐影响；工具栏自身沿用原收纳规则。防误触及 Host 未迁移入口继续使用原紧凑附属窗口。键盘未展开且英文无候选时光标键盘图标仍应独立显示，按钮不挂侧栏收起计时；切编辑区、模式、失焦或销毁时退役旧代际按压/回调。

光标键盘按钮只负责打开，真实 IME 连接/可见后从组合移除按钮及点击区，无选中/蓝色状态；键盘收起后有真实光标且本轮未转入物理输入才恢复按钮，打开失败不隐藏。

Shared Linux 真实物理键盘开始输入后，按当前编辑代际抑制光标按钮，只保留候选；普通光标移动/布局及候选更新不能恢复，新的主键点击放置光标或编辑代际变更才恢复。不因仅连接设备隐藏，不把虚拟 PC 回调当物理输入；工具栏显隐及激活不受这份抑制影响。候选独立保留。工具栏及 Host 未迁移入口保持原蓝色开关语义：实际展开激活，再点关闭，收起后未激活；不能把光标按钮隐藏扩展为工具栏隐藏。两处界面引用分别退役，但只消费同一窗口实际键盘状态，不竞争诊断根引用。

关闭由窗口所有者隐藏 IME、取消待执行的打开请求并释放修饰键，不清空编辑焦点或伪造未展开状态。附属窗口不夺取编辑焦点，点击非焦点窗仍显式 restore 既有 tag 并等待真实焦点，超时不误投。SpatialActivityDelegate 只承载原 SurfaceView 与编辑器，不将 GPU 内容改为 Compose 或另建 Guest 会话。Guest text-input disable 保留 FULL 原始按键连接，Activity 销毁独立退役连接。

## 宿主文字输入

Shared 原生文件管理器/播放器共用文件框、截图保存和翻译输入通过 SharedHostEditorContent 使用已保存的输入法选择。HostTextInput/HostEditorContext 属于公共编辑层，Stage 只在 ModelEditorContent 适配来源附件坐标；Shared 不得依赖 ImmersiveScene 或为每字段复制引擎。

正文/选区及原有过滤器仍归真实 BasicTextField/EditText；HIDDEN 的内置/英文不向系统提供文字连接，内部连接仅操作原编辑器，FULL 保持 PC 原始协议与既有身份/配对规则。候选挂在实际输入子窗，真实布局、选区和滚动提供窗口像素坐标，Shared 沿原 8dp 及 1/2 层距；旧代际与失焦输入必须退役。应用组合根提供 Host 内置输入的按需 Linux 准备，窗口模块不启动 SRT；唯一引擎串行队列等待后重核代际，运行时停止使排队工作失效，不由旧焦点重启。

英文不准备引擎；切方法不通过重建正文内容丢失未确认文字。

Host 播放器的全功能键盘使用真实 AndroidView 编辑端点，路径框以 HostPcEditText 保留原生选区及编辑动作，非编辑区域使用无文字端点；窗口内当前编辑焦点优先，侧边按钮不抢焦点。Windows VK 转换 Android KeyEvent，不能直接复用 Linux evdev 值；连接替换/失焦/退出/关闭释放修饰键并隔离旧连接。仅实际持有连接且 IME 可见才显示蓝色图标，showSoftInput 成功或 Compose 平台会话启动不构成已建立连接的证据。

新增端点不得改变媒体 Surface/GPU 路径或另建 Guest 会话。

## 附属工具栏

WindowSideControls 仅绑定业务及一个官方 Augment，使用 WindowSizeBehaviors.Adaptive。收起真实附属根 24×40dp，箭头同时具备原生注视高亮和完整点击层；鼠标移入自动扩窗，眼手/触摸/手柄可点击一次真实展开为 64dp 宽及自然高度。左边和纵向中心固定，收起矩形包含于展开矩形，禁止固定最大画布或用原生裁切冒充碰撞缩小。

眼手输入不能驱动鼠标悬停门控；点击展开不由鼠标或布局产生的 Exit 收回，改为从展开点击计时最长 5 秒，任何功能按钮触发后将截止时间缩短至不晚于该次点击后 1 秒；重复点击不得延后既有截止时间或突破 5 秒上限。到期沿用原退场及真实缩窗流程，不增加收起按钮或额外高度；移位清除保持及计时，组合销毁取消任务，旧计时不能关闭新一轮展开。普通鼠标悬停展开仍移出收回，不挂自动收起计时。

箭头独立显隐：展开先 80ms 淡出、实际透明小帧提交后扩窗、透明大帧提交后 220ms 展开；收回功能区 220ms 隐藏及透明大帧提交后缩窗，透明小帧提交后 120ms 淡入箭头。不逐帧改系统窗口，取消/退役按精确根清理 frame-commit 监听；收回期间禁反向展开，鼠标须新移动才可重开，明确点击可在收起帧完成后重新打开。按钮点击层和独立原生细圆环仅在布局及动画到位后挂载，早按晚放不触发；无填充、提示或被动目光回调。

原生 spatialHoverEffect 只提供系统视觉反馈，不可从客户端读取注视；隐藏 AndroidView 只记录所属根、布局/点击状态和真实 IME 端点。Debug 触摸/鼠标注入只证明 Android 命中及真实尺寸，不证明实体眼手、圆环或最终空间效果。
