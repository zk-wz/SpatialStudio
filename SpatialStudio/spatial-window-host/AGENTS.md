# :spatial-window-host 模块约定

- 通用面板样式由WorkspacePanelStyle.kt统一维护，公开入口为Modifier.workspacePanelBackground(shape)及rememberWorkspacePanelBrush()；标准侧栏/确认框/弹层优先用WorkspaceAugment、WorkspaceAlertDialog、WorkspaceSpatialPopup，Full自动应用同一材质。以后复现Shared组件不复制颜色、alpha、渐变或颗粒shader，接入方法见[空间面板样式](../../docs/guides/SPATIAL-PANEL-STYLE.md)；此样式只绘制背景，不代替输入、布局、排序和生命周期。

用户已确认0°平面同样跳动，平面对照已结束；不再安排此类对照或动态测试。临时Debug角度配置已删除，翻译主Augment与工具栏恢复绕左边折入20°及对应右缘X/Z偏移。拖动期真实卸载UI、纯色单叶随真实尺寸变化，最终尺寸帧后重建渐显及官方Adaptive路径继续保留。

内置翻译默认属于内容源窗的Augment，Shared首页和管理页不挂载翻译或拦截其快捷键；Full Space独立设置、环境、应用中心是普通业务窗，使用共用侧边栏和现有翻译会话。初始320dp宽、最大450dp宽，高为源窗80%，内容尺寸/字体缩至原80%，CenterLeft与零纵向偏移始终居中并向使用者折入20°；侧栏在旋转后右缘外8dp跟随，翻译按钮按当前visible开/关并同步高亮，关闭翻译总开关时隐藏入口。三服务首次均折叠，实际提交翻译再展开；滚动条仅占既有右侧10个内容dp留白，左/上/右内容边距相同，滑块长度至少72个内容dp且随视口加长。输入整卡共享圆角高亮，左右语言按钮各自高亮。附属关闭/分离直接放在主面板内部32dp固定顶部留白：分离左上、关闭右上，按钮各24dp，左右边距8dp、上下4dp；禁止再创建按钮专用subwindow或额外底板。按钮、正文和缩放必须同一个实际窗口、同帧布局，正文/滚动区域整体下移但按钮不滚动；独立翻译窗口不创建此自定义顶部区域。主窗保持完整10dp圆角及实际320dp默认宽，不保留右侧透明扩展。缩放线标和22.4dp热区都属于主翻译Augment，不得创建另一个缩放subwindow或透明输入窗。翻译主窗原生尺寸与gravity均交SDK管理，应用不得手动Window.setLayout、写LayoutParams.width/height或setGravity，不得在onWindowAttributesChanged拦截SDK宽高，也不得用OnPreDraw取消正文绘制。空间主窗使用CenterLeft对齐源窗右侧竖直中点，offsetY始终为0，不保存或固定topDp，放大、缩小及UP后都保持居中；右下拖动以按下时的实际宽高和事件局部坐标记录固定右/底抓取间距；MOVE按width=eventLocalX+rightInset、height=eventLocalY+bottomInset直接约束边缘，不对局部Y差显式乘二、不使用rawY或变化中的root.height。SDK保持竖直居中，顶边移动自然进入后续局部样本；不得再把这份原点变化乘二产生正反馈，并按实际像素取整、每个显示帧最多发布一次最新内容尺寸；官方Augment必须使用WindowSizeBehaviors.Adaptive，根内容用Modifier.size(width.dp,height.dp)从状态声明宽高，遵守SDK测量约束。整个提交链只能是目标状态→Compose内容测量→SDK原生窗口布局，禁止添加第二个原生尺寸owner、宽高回写拦截或绘制阻断；不使用固定最大透明画布、requiredSize强制溢出或缩放整幅UI。串行队列只更新内容尺寸，观察实际目标宽高的内容帧后再处理下一个，等待期间仅保留最新目标与最终UP，观察不能阻断SDK布局/绘制。按eventTimeNanos拒绝比已接受样本更早的旧MOVE，等时刻样本仍允许；帧超时丢弃旧手势待提交目标，并消费至UP防止落到正文点击，不以固定延时或仅回调成功冒充帧提交；UP同步读取最终目标并清理待执行预览，不能丢最终坐标。按用户最新要求，缩放期间以真实条件分支卸载整个TranslationPanelBody及其原生编辑器、图片、卡片、顶部按键、滚动条、缩放线标/命中AndroidView和hover；只保留同一Augment中一个按当前目标Modifier.size改变真实尺寸的Spacer叶节点与一次白色圆角绘制。不能仅遮盖、alpha=0或drawWithContent跳过正文冒充卸载。首次改尺寸前确认空内容组合已应用并等待初始纯色硬件帧；完整触摸流由子窗Window.Callback继续消费，不依赖已移除的角标View。侧边工具栏整个Augment也从组合移除，缩放/恢复期间冻结对外宽度发布，内部仍记录实际宽度；最终尺寸纯色帧提交后才重建正文，保持白色主体底并等待重建内容首帧，240ms渐显结束后恢复工具栏并一次发布最终实际宽度。文字/图片/结果留在ViewModel，滚动和选区留在被卸载子树之外，不重复自动聚焦；取消回原始尺寸后同样恢复，关闭/销毁清除缩放与恢复状态。停止增加限速，不改有效坐标公式，不回退原生setLayout接管或固定大透明画布。通过DialogWindowProvider/主窗Window.Callback仅接管原角落开始的完整触摸流，不改DecorView层级，不增设输入窗或大透明画布。手动尺寸在内容替换/配置重建时保留，关闭才重置；源窗尺寸变化时面板仍锚定竖直中点，侧栏Y恒为0，X/Z仍为主体右缘外8dp。分离才创建HOST_TRANSLATION Planar窗口；Host的TranslationSessions按稳定WindowId转移整个ViewModelStore，保留正文、图像与进行中请求，成功后去除旧Activity引用，源窗关闭不取消独立翻译；失败恢复原归属，关闭精确清理，旧Activity不能释放新端点。正文和Key不进入Bundle、持久状态或日志，不创建Guest会话。四项快捷键与截图共同录入隔离、按下/释放去重；Alt+3只识字并按需请求单服务，Enter提交/Ctrl+Enter换行；朗读在换文本、后台、退役时释放。PRIMARY只在明确操作时按WindowId读取，不用旧剪贴板或模拟Ctrl+C冒充划词；空选区只保留空输入，不设置错误或显示提示。

- 普通Linux首窗以小档880×600dp为基准，中125%/大150%的外沿上限分别为1100×750dp/1320×900dp；Host使用当前Spatial density，把小档内容预算及childWindowFrameConfig单侧透明边缘经compositor启动JSON传入Wayland。Native先等比放大外沿再扣除固定frame。基准不是用户手动改大的launcher当前尺寸；不更改后续resize或client固定/最小约束。Activity重建读取稳定WindowId与generation对应的最新内容尺寸，实际Surface变化同步保存；不得重新消费旧Intent中的首窗尺寸。

管理主面板的默认尺寸为880×600dp，边界为780×480～1920×1080dp，使用ContentSize配合主容器内容的windowConstraints；这些边界不改变普通Linux应用的首窗预算。

## 责任

- Linux原生最小化由SpatialWindowHost.minimizeLinuxWindow按稳定WindowId/显示版本转接到独占任务根Activity的moveTaskToBack(false)；Shared Space不能调用要求Stage的SDK minimizeWindowContainer。仅系统实际生命周期/容器回调更新焦点与可见性，不缩小Guest尺寸、不关闭Guest；恢复复用原tag并允许Surface重建，失败保留文档。
PICO SDK 窗口层唯一适配器：容器模板注册、open/restore/close（`SpatialWindowHost`）、
`WindowContainerRegistry`、density 解析、`LinuxContainerActivity`（SurfaceView + 近透明 `LinuxImeView`：标准 `InputConnection` /
系统 IME；`LinuxSurfaceSink` 转发 surface/pointer/key/focus/IME/clipboard）。

## 约定

- Full 已撕出的便签按普通 Host 窗分配正文像素及外框；右侧书写与左侧已保存便签历史为同一本体的两块独立附属面，导航不再打开独立历史窗，无剪贴板面板，逻辑分辨率固定、物理尺寸随本体等比变化，无独立拖柄，不进入窗口排列。正文、附件、剪贴板与空间摆位分别归业务和 Shell 管理。
- 小组件、独立纸窗和空间物体仅在 Full 呈现；撤除 Shared 承载及其专属状态不改变普通 Shared 应用窗口，也不删除 Full 仍使用的内容、附件、业务状态、外观或摆位。
- Full 便签本、日历与时钟由物品放置层拥有根位姿、按压反馈及菜单跟随。本体是附属面的窗口拖柄；自由拖动与转向用模型和实际打开的附属面的整体中心复用自由窗运动，不从旧姿态恢复侧倾。按压缩放、已撕出的纸或其它实例不参与中心计算；便签的展示偏角是美术零位，日历和时钟无偏角。模型保留等比三维缩放，不向 Guest 申请像素尺寸。没有底栏，不重排存档。小组件共用空间物体正上方玻璃工具，上排左转、右转，下排从左至右移除、锁定、展开／收起。附属业务面以统一面向基准的模型投影前缘和两侧边界确定内边，右／左外缘分别向观察者内折20°，音响内边沿中央实体及盘面基准。上方工具（含锁定按钮）、附属业务面统一消费本体呈现尺度除以默认尺度的比例，各自名义尺寸保持；不从面板到眼睛的距离另求ADSR。显式旋转只改变本体和持久手动偏航，业务窗抵消该偏航，打开时保持位置、朝向与尺寸；正常移动和支撑位姿仍随动，贴面按实际本体处理。删除只由当前工具实例执行，业务菜单不重复提供删除；锁定冻结本体操作和当前业务窗开合，已打开的业务仍可交互。锁状态及业务面板开合布尔值随摆位和世界快照保存；正式环境本体及支撑关系恢复后重建已展开面板（含锁定实例），Stage退役不改开合值，不保存具体业务页面或临时工具，锁定便签确认后保留两面、在左侧历史面外出纸并换空草稿。日历的浏览月份归实例，已存便签、计时与提醒不随摆件移除。
- 便签盖板在主视图使用作者印刷与较厚的半透材质，不抓取或重投影背景；开合只随本体的填写面板，视线不触发动作。日历底座保留原蓝色渐变竖条与实体表面；时钟表壳独立使用清透非金属高光，时分字形局部光晕不影响日期、分隔线和背景。
- 声环仅有声时出环，保留出生频谱，盘缘用真实透明度和光晕衰减退出。静音仅见棱彩水晶光团与缓转方柱，柱高不造假，现有 HSV 采样上产生环向光变；有声升降跟随混音，不叠加静音浮动。减弱动态冻结中心且不发环。共享时钟与静态特效网格，根位姿、命中、菜单及 Guest 路径不因视觉动画变动。
- 点选桌子或黑板只在本体正上方显示统一玻璃工具，收起不改变真实摆位。锁定只禁用该物体的直接操控和移除，不断开贴面。桌板与小组件只有当前选定或抓取时持有十二边虚线框和八角，角点可拖，框不接输入；共用线宽、中心线和选择时样式比例，最薄轴不压缩命中热区；取消选定或锁定退役。锁定实体让位同射线其它真实交互命中，无其它命中才回落本体以解锁。导航只负责放置，课堂路径独立。小组件和道具首次真实可见时共用280ms一次性视觉入场，不改变真实摆位、碰撞、承托、正常缩放或存档，选择/抓取完成入场，透视副本同步，减弱动态直接显示。桌板与小组件共用抓取弹簧、普通窗的标题深度运动与 ADSR 距离缩放，移动保留相对用户偏航；逻辑命中与贴面不缩放。虚拟自然地形使用固定观察原点附近的地面样本中位数一次拟合水平接触面，原三角网只提供有限投影足迹，保留建筑地墙和彩透真实平面。桌面和黑板书写面只在其有限足迹上阻挡从正面拖入的物品，能阻挡不等于能绑定；桌面使用真实平坦承托半径，时钟以实测底面足迹、小组件中心进入桌面后必要时径向收进至完整承托，仍用原包含检验提交；仅阻挡接触不显示吸附点阵。不以总包围盒、桌腿或板框代替支撑。便签本本体贴板与板面平行，业务面以板面为参考向内折20°，离板恢复自由展示角；独立纸张仍以自身背面贴板。黑板的挂件不参与贴面，下方无支架。
- Full 物品实际模型叶参与普通窗混合呈现，以真实深度及独立物体排序槽确定遮挡；存在可见物品时普通 WindowId 的正文、附属业务及 GPU 控件 VideoMaterial 读深度、不写入，置顶仍关闭深度测试。混合绘制不重排窗口原有组、命中差集和焦点；环境及其 Portal 副本不进入物品排序。置顶实际窗口碰撞面在物品射线命中时优先，锁定物品既有输入让行保留，近手接触不按远距排序改派。
- 场景接触只作用于正在拖动的桌子和黑板。鼠标／远距单手本体移动贴地用真实输入抓取射线、实际局部抓点、有限面及底座高度联合求解支撑位姿，距离补偿读实际支撑位置；接触结果同步拖动驱动的显示、目标和深度基准，贴地无新角向输入时不继续追赶自由目标，已有物理相对轴时绝对重新命中不重复积分；近手、角点/双手缩放及贴墙角落保留原接触约束。彩透用已授权的房间地墙，三维环境用当前显示网格，贴图及未识别区域不设替代平面。点阵只消费同一次求解出的候选；小组件贴道具复用相同点阵表现，裁于实际有限承托面，随切景、离面和结束操作撤下，不修改位姿存档或道具之间的父子关系。空间音响以光环消散的基准盘面作为接触面，立柱底部共面，落桌对齐盘面、悬浮保留展示倾角。新放置时钟、日历、空间音响相对资产原生尺寸分别为 70%、75%、180%，便签本和道具保持原默认值；已有摆位与已存尺寸不重置。三维物品缩放为各自默认尺寸的 50%～200%，拖角、双手与距离补偿共用同一区间；音响操作包络只含中央稳定主体，保存位姿、渲染边界和承托圆面保持独立，恢复和首次召唤及个人实例可见性共同等待本次环境源激活、目标场景渐入和 SDK 场景更新；临时引导彩透仅满足引导帧，不放行个人物品，恢复失败或取消使用已提交背景。空间音响八角及虚线框与盘面局部轴一致，拖角固定对角同轴。

- Host正文就绪必须进入Compose可观察状态（`hostBodyVisible`/`managementBodyVisible`），不能让`ModelHostedSurface.blocked`从普通getter读取后永久消费输入。SDK附件尺寸只在创建时生效，chrome部件宽度跨自由/管理/常驻角色保持稳定；桌面尺寸准备保持最后已提交内容alpha=1，不得先淡出关闭frame callback。整理菜单只保留局部动作，常驻工作台是唯一预览/提交面。

- Full场景路径固定Progressive并保留同一个Stage，当前透视时原生沉浸度仍可调；用户已停止动态锁定尝试，改要求返回透视自动设100%，公开SDK无当前比例setter，I09受限；不能修改本地状态冒充系统值或重建Stage充当原地重置。PassthroughBackdrop持有一对Portal/PortalWorld，环境挂目标世界，窗口及输入保留在原owner；场景父节点按显示帧渐变，不渐变Portal或工作区。EnvironmentPreparation只预检/预约透视背景，选景不得重建或关闭Stage、打开launcher；bindLauncherContext继续只负责原快捷键及重启引用。资源、实验API及手测边界见[场景过渡](../../docs/research/full-stage-environment-mode.md)。

- workspaceScrollMotion为Host列表、网格及长页提供统一滚轮缓动，使用真实ScrollableState互斥和边界，不平移截图或改Guest滚动协议；触摸拖动及惯性由Compose持有，Full栅格在真实滚动期间经原帧请求持续提交，离开组合取消局部动画。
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
- Android/PICO Back 和 Full 底栏返回统一向目标 Linux 窗口发送标准 Browser Back 键，同次 KEYCODE_BACK 与平台回调按 Android uptime 关联。实体鼠标 Back/Forward 向指针目标透传 evdev `BTN_SIDE/BTN_EXTRA`，同时消费鼠标产生的 Android Back 别名。Wayland 由客户端解释收到的事件，显式关闭走原关闭入口。未知鼠标按钮不得回退成左键。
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
  未同步的 guest 周边文本重组合、代码点删除/自动纠正不假装支持；选择系统输入法时候选 UI 由系统 IME承担，选择内置输入法时由下述Host候选层承担。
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

全功能键盘使用私有PC协议：inputType精确26、keyCodeCommand中的Windows VK独立映射到Linux evdev，不将PC键码交给Android映射。PicoPcKeyboardSupport.canRequestInput只静默检查当前存在选中且启用的IME，不限制包名、版本、APK大小/摘要、拆包或精确系统API版本，不缓存实现白名单，也不把前提检查当作功能通过。实际功能按真实连接、IME可见、严格回调字段/动作/键码及成功投递的按下释放配对核验；每个新连接的pcKeyPairVerified缺省false，未输入、未配对、投递失败或旧连接不能产生通过结果。私有协议没有静默能力查询，禁止伪造握手、自发按键回调或超时无输入判不支持；显式诊断注入只证明接收端，不能证明IME发送链路。切换协议先提交当前组合并退役旧连接；当前连接且窗口有焦点才接收按下，失焦/键盘关闭/端点销毁/模式切换释放PC键，旧连接回调拒绝。物理键和PC键分别持有、按并集合投递，释放一种来源不能释放另一来源仍按住的键；日志不写私有回调正文或键码。

默认完成静态分析、修改、Debug构建和安装，再交用户手动启动和测试；安装带--no-launch，不自动启动应用，具体按根目录第4.1节。只有当前会话明确授权 Agent 测试时才运行本节测试及受影响动作检查。JVM单测覆盖纯逻辑（spec/px、registry/generation、显式恢复、竞态、tag、bundle键、约束和按钮/指针定位）；smoke全部模式仅只读，不能替代容器或Activity实际行为。已授权的动态验证遵守本轮最小窗口预算，不默认运行开窗矩阵；未测试项保持待验证。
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

- Android→Linux 的显式粘贴只消费有界 inline text（UTF-8 最多 64 KiB）；不将 URI 或 Intent 转成路径。便签历史和系统粘贴互相独立：仅在 Android 允许读取时自动收录当前文字或取得授权的剪贴图片，Guest 从现有 selection 提供者取数，不自动向两端写回。保留原来的文本长度、敏感项与图片解码策略，日志不得包含正文或内容 URI。

- 显示既有窗口保留WindowId/tag/generation/guest peer；Linux重发当前尺寸、父关系和代次，媒体保留原始打开参数。
  打开参数仅在Host私有内存中复制，窗口关闭同步释放，不输出媒体路径。Boolean返回仅表示请求已发送，
  不证明焦点、位置或头显可见；关闭中/不存在窗口拒绝，失败恢复仍遵守显式generation重试。

- 传统wheel通道保留分数格，不设最小步长下限；finger与wheel分别转换。当前试用8连续单位/格，native按8单位换算一格120的v120计数；两侧必须同步，不按GIMP/imv或窗口名乘补偿倍率。连续距离减小不保证使用格数的应用同步减速，实体手感仍需确认。

- Linux 容器 Bundle 同时携带 presentationRevision 与 generation；Activity 的 Surface、输入、销毁及恢复回调均核对二者。显示迁移退役先移除旧端点所有权再按精确 tag 关闭 PICO 容器，不调用 registry.onClosed、不请求 Guest close、不启动容器恢复；新的显示版本使用不同 tag，拒绝旧 Activity 的迟到回调。SDK 退役失败保留精确 tag 并报告错误，真实 Guest close 再清理。

- LinuxLoadingView 在内容区域绘制无文字旋转动画；WindowRecord.contentReady 默认 false，Surface 丢失/重建时复位，只有匹配 generation/revision 的真实帧回执才能置 true 并隐藏动画。同窗自然尺寸更新同步 PicoWindowSizing 和最新内容尺寸；不以 OPEN、固定延时或假 buffer 冒充内容就绪。Debug 默认 PixelCopy 仍抓 Linux Surface，capture-window-ui 显式抓 Android Window UI，两者分别标记来源，均不代表头显最终合成。

Host播放器通过SpatialActivityDelegate与容器DSL承载Spatial UI，播放设置沿用固定360×400dp的官方SpatialPopup和原底栏定位器。文件选择、字幕选择与截图保存统一调用FileManagerPanel及FileManagerSubwindow，使用公开SpatialPopup固定360×480dp、SDK默认空间层级、无系统材质、不裁到小父窗；独立FileManagerActivity在file-manager Planar容器复用同一Panel，身份为HOST_FILES。目录及操作由:file-manager承担，不再维护独立媒体/截图目录扫描；截图只保留PNG目标策略，播放器只保留媒体选择适配。独立文件窗口默认600×560dp，尺寸只从统一Spec传给注册器；单击选中、显式双击激活、未消费空白点击清选。右键/长按使用原生Menu，条件不符保留灰色禁用动作；打开方式用居中420×360dp持久对话框，失焦不取消，单击选择再打开或双击直接打开，默认复选项在确认打开时生效，图标由组合根复用应用中心解析，所有打开按精确安装desktopId由组合根校验。路径、目录、常驻BasicScrollIndicator及导航行共用；路径栏使用标准Foundation BasicTextField和完整TextFieldValue，文字、光标及选区由同一Compose组件实时绘制，不叠加AndroidView展示层或手写鼠标选区；固定文件夹图标/前往按钮，目录切换才定位末尾。全功能键盘只在公开平台输入拦截器适配原InputConnection，不替换文本和选择模型。目录读取保留上次列表及视口，旧条目不可操作，超过两秒才显示读取提示；完成后一次替换列表。显示隐藏文件和快捷访问由Provider注入统一SettingsRepository并在成功持久化后发布，写入在IO执行。无源状态不创建decoder Surface，常驻底栏且画面点击不隐藏；视频仍走原TextureView/GPU输出及中央透明frame/小圆角。进度条按绝对指针坐标定位，空白按下直接定位、越界保持端点，不能用累计delta替代。固定面板内容可滚动，主窗口缩小时允许面板向上延伸以保持底栏可用；底栏自身仅定义上方圆角，但整个底栏必须按共同edgePx/cornerPx裁在主窗口内容小圆角内，不得以直角填满透明frame或覆盖窗口下角；浮窗仍在独立弹层，不受该裁切限制。播放设置与控制条保留既有深色配色；文件浏览共用截图工具栏的浅色风格。Debug测试选择只触发当前目录已显示的精确按钮；抓图注明PixelCopy、View树或Texture来源，均不代表头显最终合成。

- 当前窗截图由WindowScreenshot承担：默认F1捕获当前Surface或宿主Window，在原Activity内冻结框选和编辑；OpenCV只对显式捕获帧做有界矩形识别，PhotoEditor负责画笔/形状/文字/撤销重做，固定版本及许可证在版本清单和APK资源中。完整冻结帧与标注共用原始像素坐标，裁切只作为可调整视口；四角和四边中点八个手柄及细边线在标注后仍生效，手柄方块命中半宽4dp、细边线1dp，不能使用大范围隐形热区；选区工具下内部空白继续移动整个选区，文字拖动和双击复制保留。Activity事件先减去root在Window内的真实偏移，再减内容边界，显示与命中必须共用原始像素坐标；调整不能重建PhotoEditor或删除标注。工具使用浅色圆角图标按钮和有界粗细档位，无常驻说明行；文字使用四角缩放和上方圆形手柄连续旋转，不使用固定角度/倍率按钮，文本拖动、变换与编辑纳入同一撤销/重做历史。导出只裁最终选区，不能改变原始选区像素；没有滤镜入口，复用PhotoEditor的公开View绘制树直接绘入选区尺寸Bitmap，不先生成整窗中间位图。PNG在worker直接写入有界文件，不能在UI线程压缩或虚报完成。尺寸提示由同一ScreenshotSizeBadge覆盖吸附预览、拖拽和编辑，不能只在SelectionView画文字；以截图原始像素宽×高显示，左端对齐选区左沿、尺寸框下沿与选区上沿保持16dp间隔，留出蓝色选框和角点手柄，允许越过父窗，黑色70%不透明度/白字/0dp圆角并关闭SDK材质底。尺寸浮层使用NOT_FOCUSABLE/NOT_TOUCHABLE/继承安全策略，不抢焦点或截获拖拽；按精确overlay所有者绑定弱根引用，取消/尺寸变化/销毁与控制栏一同退役，不写入导出PNG。截图模式整窗吸附候选不得清除灰色遮罩；选区图像空白处双击直接复制，首击从框选进入编辑时仍须识别第二击，导出等待实际布局完成，不能吞掉手柄/文字拖动或将遮罩写入PNG。框选时失焦取消；进入编辑后视为未保存稿，焦点切换保留，resize/销毁及Esc/右键仍取消。主键触摸与generic鼠标事件合并为一次手势，失焦清除按下状态。键鼠和平台Back均不得泄漏给Guest；截图、Linux与宿主窗口共用SpatialWindowHost持有的BackInputCoordinator，关闭贴图后的迟到平台回调也必须去重。复制使用私有cache与窄FileProvider URI，显式保存复用共用FileManagerSubwindow及FileManagerPanel，仅在原Activity内以公开SDK SpatialPopup显示，使用SDK默认空间层级，不手动指定Level3；固定360×480dp、按编辑工具栏保存按钮右上角定位，允许越过小父窗边界，不能改回受父窗裁切的普通Dialog。控制器可能在Activity构造阶段建立，读取filesDir、存储或创建浏览器必须延后到Context附着后；禁止通过CreateDocument/startActivity启动系统文件管理器或创建额外WindowContainer。用户可浏览Linux home和已挂载共享存储，设置PNG文件名，取消保留编辑稿，同名文件必须先确认替换；目录及文件名分别校验，canonical根约束拒绝符号链接越界/文件名改目录，写入前复核权限，不申请额外系统权限。编码与面板交互并行，ViewModel只持有应用Context和独立缓存；写入在目标目录暂存后替换，未接受请求清理、已接受写入不依赖源Activity对象，路径/文件名不进入诊断。保存、取消和Back/Esc均须保留原窗口及Surface，按整个进程的BackInputCoordinator去重。复制/保存完成通过独立、不可触摸且不抢焦点的短暂SDK提示显示，同一窗口新消息替换旧消息，不进入系统Toast队列；不得在焦点/监听回调中读取外部剪贴板URI或记录图像/标注正文。显式F3贴图才可有界读取PNG URI或inline文字，PNG经Application注入的共享隔离解码器，禁止以主进程解析替代保护。

- 截图贴图使用独立screenshot-pin容器及HOST_IMAGE来源，文件和WindowId由SpatialWindowHost持有；不创建Guest进程或重复Linux会话，不以媒体来源冒充。单次PNG最多16MiB/2000万像素，最多16张且合计6400万像素；源窗关闭不删除贴图，Activity配置重建保留同一身份及源文件，关闭精确清理本图。图片按比例显示，不提供底部工具栏/透明度滑块，Ctrl+C直接复制并提示、Ctrl+S保存、Esc关闭，滚轮/双指缩放限制在初始显示的25%～100%，缩小后可恢复但不得继续放大，零垂直轴不改变缩放，状态恢复也遵守上限；缩放不改原始PNG，复制后的Android URI须独立于贴图文件寿命。


- 两指触控板滚动可能以SOURCE_MOUSE、TOOL_TYPE_FINGER、pointerCount=1且CLASSIFICATION_TWO_FINGER_SWIPE经dispatchTouchEvent投递，DOWN/UP没有轴也属于同一手势。按分类/明确滚动轴优先路由并固定起始目标，不合成BTN_LEFT；像素滚动距离与Wayland内容方向同号，比例手指位移轴才反向，历史时间/轴逐项保留。

- 触控板速度由Application注入linuxTouchpadScrollPercent流，默认100%，范围10%～200%、步长10%；Activity在主线程消费，按样本在坐标换算后缩放finger双轴连续距离，覆盖像素与旧比例轴，保留方向/历史/锚点且wheel不变。销毁时取消设置订阅，无输入观察器。

Host播放器的来源校验、选片/字幕目录和Activity恢复共用media-bridge的MediaSourceAccess，接受Linux home及实际可读的已挂载共享存储。源仍以相对filesDir的类型字段传递，不能因为出现`..`就跳过授权根核验；PICO层不解析Guest路径或desktop，Guest映射由app组合层负责。

Shared Linux全功能键盘以真实光标下方8dp的候选辅助Popup为主入口，36dp按钮/20dp键盘图形与候选同层同行、默认1/2浮起层距，不抢编辑焦点。全功能模式下WindowSideControls始终保留原48dp工具栏键盘按钮，不受真实光标存在与光标按钮显隐影响；工具栏自身沿用原收纳规则。防误触及Host未迁移入口继续使用原紧凑附属窗口。键盘未展开且英文无候选时光标键盘图标仍应独立显示，按钮不挂侧栏收起计时；切编辑区、模式、失焦或销毁时退役旧代际按压/回调。光标键盘按钮只负责打开，真实IME连接/可见后从组合移除按钮及点击区，无选中/蓝色状态；键盘收起后有真实光标且本轮未转入物理输入才恢复按钮，打开失败不隐藏。Shared Linux真实物理键盘开始输入后，按当前编辑代际抑制光标按钮，只保留候选；普通光标移动/布局及候选更新不能恢复，新的主键点击放置光标或编辑代际变更才恢复。不因仅连接设备隐藏，不把虚拟PC回调当物理输入；工具栏显隐及激活不受这份抑制影响。候选独立保留。工具栏及Host未迁移入口保持原蓝色开关语义：实际展开激活，再点关闭，收起后未激活；不能把光标按钮隐藏扩展为工具栏隐藏。两处界面引用分别退役，但只消费同一窗口实际键盘状态，不竞争诊断根引用。关闭由窗口所有者隐藏IME、取消待执行的打开请求并释放修饰键，不清空编辑焦点或伪造未展开状态。附属窗口不夺取编辑焦点，点击非焦点窗仍显式restore既有tag并等待真实焦点，超时不误投。SpatialActivityDelegate只承载原SurfaceView与编辑器，不将GPU内容改为Compose或另建Guest会话。Guest text-input disable保留FULL原始按键连接，Activity销毁独立退役连接。

Shared Linux窗口在hidden/builtin及hidden/english下只保留实体键盘焦点，不声明Android文字编辑器、不提供系统文字InputConnection；重新协商时隐藏旧系统输入，按键由Activity→CompositorHost分流，builtin进入同一内置引擎，english直接交Guest，不让PICO预先做中文组合。全功能键盘仍保留原TYPE=26协议，system路径保持。

中文候选由ChineseInputController按内置输入法偏好、实际编辑焦点及epoch串行处理，系统输入法及英文选项直通；隐藏入口与全功能模式可选择内置输入法，显示普通入口仅允许PICO系统输入法；内置模式接收的ASCII提交经同一引擎处理，真实引擎提交不回送过滤器。Ctrl＋空格的中英文状态跨编辑区保留，候选文字/面板按50%～200%偏好缩放；Shared候选窗浮起层距使用SDK默认的1/2（平台整数精度取最近值），仅限候选所属窗口，SDK后续属性提交也须维持，不改变其他弹窗或Full。候选SpatialPopup不获得编辑焦点，锚点使用LinuxImeView的真实CursorAnchor同源变换，候选位于光标下沿再向下8dp并允许超出父窗，不向上翻转。旧编辑区/窗口/模式响应必须丢弃，已转发原始修饰键在焦点变化前配对释放；日志不得输出拼音、候选或提交文字。

WindowSideControls仅绑定业务及一个官方Augment，使用WindowSizeBehaviors.Adaptive。收起真实附属根24×40dp，箭头同时具备原生注视高亮和完整点击层；鼠标移入自动扩窗，眼手/触摸/手柄可点击一次真实展开为64dp宽及自然高度。左边和纵向中心固定，收起矩形包含于展开矩形，禁止固定最大画布或用原生裁切冒充碰撞缩小。眼手输入不能驱动鼠标悬停门控；点击展开不由鼠标或布局产生的Exit收回，改为从展开点击计时最长5秒，任何功能按钮触发后将截止时间缩短至不晚于该次点击后1秒；重复点击不得延后既有截止时间或突破5秒上限。到期沿用原退场及真实缩窗流程，不增加收起按钮或额外高度；移位清除保持及计时，组合销毁取消任务，旧计时不能关闭新一轮展开。普通鼠标悬停展开仍移出收回，不挂自动收起计时。箭头独立显隐：展开先80ms淡出、实际透明小帧提交后扩窗、透明大帧提交后220ms展开；收回功能区220ms隐藏及透明大帧提交后缩窗，透明小帧提交后120ms淡入箭头。不逐帧改系统窗口，取消/退役按精确根清理frame-commit监听；收回期间禁反向展开，鼠标须新移动才可重开，明确点击可在收起帧完成后重新打开。按钮点击层和独立原生细圆环仅在布局及动画到位后挂载，早按晚放不触发；无填充、提示或被动目光回调。原生spatialHoverEffect只提供系统视觉反馈，不可从客户端读取注视；隐藏AndroidView只记录所属根、布局/点击状态和真实IME端点。Debug触摸/鼠标注入只证明Android命中及真实尺寸，不证明实体眼手、圆环或最终空间效果。

Host播放器的全功能键盘使用真实AndroidView编辑端点，路径框以HostPcEditText保留原生选区及编辑动作，非编辑区域使用无文字端点；窗口内当前编辑焦点优先，侧边按钮不抢焦点。Windows VK转换Android KeyEvent，不能直接复用Linux evdev值；连接替换/失焦/退出/关闭释放修饰键并隔离旧连接。仅实际持有连接且IME可见才显示蓝色图标，showSoftInput成功或Compose平台会话启动不构成已建立连接的证据。新增端点不得改变媒体Surface/GPU路径或另建Guest会话。

截图快捷键从Provider读取已提交的ScreenshotPreferences，默认F1/F3/Shift+F3，精确匹配四种语义修饰键；按下与释放共同消费，录入快捷键时暂停产品快捷键。默认主窗仅在bindLauncherContext安装按键委托以支持贴图/关闭贴图，不创建WindowScreenshot；默认和自定义捕获键均拒绝，退出仅恢复仍属于自己的委托，不覆盖后装回调。编辑控制用与播放器文件选择同类的SpatialPopup独立承载，工具栏固定492dp宽，按钮36dp、图标20dp，单排48dp高、展开属性后88dp高；左端固定在选区左沿向左48dp处（36dp按钮宽再加12dp），由此向右展开，不随选区宽度居中，不限制左右边界，也不按父窗宽度压缩；窄窗须在SpatialPopup自身设置requiredSize，内部AndroidView填满浮层，以覆盖SDK外层的父窗sizeIn限制；不能只放大内部子View而留下窄DecorView。纵向取选区下沿加8dp，clippingEnabled=false允许越过父窗左右和底边，不折回图片内；沿用SDK默认前景层级，不额外拉大景深。按钮悬停提示禁用Android tooltipText，使用与控制栏同级的独立SpatialPopup，不嵌套增加深度；单个Editor仅保留一个延迟提示，按按钮真实Window坐标居中上移4dp，允许越过父窗左右且requiredSize设置在Popup自身。提示必须NOT_FOCUSABLE/NOT_TOUCHABLE，移开、切换按钮、点击、失焦、导出及取消/销毁时精确退役，不截获图片操作。控制浮层不抢键盘焦点；文字工具在选区点击处创建原Activity内的EditText，Enter或点击画面空白确认，不向控制栏插入输入行或改变其位置/尺寸。已有文字原位输入保留缩放/旋转，输入控件只属于Editor而不进入PhotoEditor导出树；提交后由PhotoEditor承载文字与撤销历史。浮层键盘事件经精确Editor所有者转发，退役面板不能操作后续编辑稿，取消/resize/源窗销毁必须同时销毁浮层。

拖动滚动由Application提供唯一windowDragScroll实际模式布尔流，每次Application启动为false，运行中状态保留且不跨进程恢复；所有窗口直接消费且无每窗记忆，Shared仅设置页管理，Full快捷入口写入同一设置；窗口侧栏不提供滚动按钮，关闭时取消现有滚动接触。鼠标主键、眼手和手柄接触共用延迟轻点/拖动转finger轴及双通道去重，实际滚动距离统一为原始拖动位移的0.5倍，触控板滚动证据优先、滚轮保留，次键镜像不伪造主键。motion/axis独立frame，历史坐标/时间成对，结束/取消发双零finger停止；失焦/resize/切换/销毁取消并吞尾事件，旧端点不触碰新端点。

文件选择子窗的尺寸和定位由调用方显式传入FileManagerSubwindow，播放器使用固定360×400dp及右下角文件按钮锚点，截图保存使用固定360×480dp及保存按钮右上角锚点；不能恢复统一居中或按父窗缩小弹窗。ScreenshotEditor的工具栏属于SDK子窗，按钮位置须转换为父窗坐标。FileManagerActivity复用WindowScreenshot完整输入/销毁流程；HostDragScroll与Linux窗口读取同一偏好，文件管理器、播放器的右侧入口及实际列表拖动不可省略。

文件菜单以真实按下点的父窗像素坐标定位；空白区必须是可长按/右击的列表项，按测量行高补足自然剩余空间且至少96dp，不让scrollable吞掉长按。新建文件夹、新建空文件、刷新和多选使用直接工具栏入口；多选行显示圆形标记，底部仅一个SDK SpatialPopup前景浮窗承载图标操作及红色删除，高度60%叠入内容底边以内，不抢焦点；所有共用文件弹窗由WorkspaceAnimatedPopup保留到退场动画完成，动画只变换内容。常见文件后缀显示完整大写文字，无后缀或未知统一显示FILE；新建/副本图标使用同族居中矢量资源。批量删除冻结确认范围，部分失败如实报计数，不把部分移动报成全部成功。

翻译快捷键只操作当前源窗自己的附属面板，Alt+1/3/4已有则复用并保留几何和语言，否则创建；Alt+2未开则开、已开则关；不得搜索/唤回或修改其它独立翻译窗。独立Activity仅操作自己。新内容清空正文/图片/结果并取消旧请求，不切换visible重挂载；迁移后仍核对会话归属，迟到图片安全回收。语言提供自动及20种选项，新会话读设置默认（缺省中英互译）。

翻译分离不配置自定义placement，恢复系统默认初始位置；当前BOM公开四向相对放置不能证明按鼠标世界点精确开窗，不得用局部XY或Stage/Entity变换伪装Shared Space任意位置。源会话缓存每次核对WindowId归属，迁移/关闭后旧引用不能拦截新呼出；是否存在独立窗不影响源应用重新创建自身附属面板。

独立翻译Activity必须复用WindowScreenshot的按键、截图、框选及触摸，ControlsPanel只显示截图控件、不再挂载附属翻译；不得退回缺少capture回调的独立TranslationWindow。独立窗截图先冻结原内容，确认后才替换；截图Escape/Back优先取消截图。显式打开/选区读取完成/裁图确认后通过inputFocusRequest请求一次原生输入焦点，等待真实窗口焦点和可见性，输入及结果/布局刷新不重复抢焦点，退役清理监听；容器显现请求不能代替实际光标和键入验证。

翻译UI等待完整透明硬件首帧后左滑入场，离场/卡片收展/结果高度/预览显隐均保留过渡；预览快照未退役前不recycle。主窗明确点击与原生Window失焦均清除编辑焦点/光标及待请求，布局不能抢回；控制器仅弱引用UI端点。显式图片粘贴复用有界PNG隔离解码，粘贴后立即本地OCR且不翻译，Enter才翻译已识别文字，识别期间Enter忽略；不显示回车识别提示，空结果显示“未识别到文字”，回车不发请求也不替换该错误。预览右上提供24dp圆形清除图片按钮，底色使用Header区别于输入卡片Card，识别中清除须取消请求并拒绝迟到结果，已识别/编辑文字保留；纯文本仍原生粘贴，无剪贴板监听。

打开方式按当前文件实际MIME查询默认desktopId并置顶标注，设置默认入口只修改该类型的用户级XDG关联并读回确认；单次打开不改默认。候选来自实际desktop文件，NoDisplay文件处理器不得仅因菜单不可见被排除，Hidden、桌面环境排除、TryExec和后端边界仍须检查。文件/目录启动复用目录层的公共启动计划，不能在UI按应用名称补启动参数。

翻译Alt+2与工具栏共用togglePanel，已开即关闭，Alt+1/3/4仍复用当前会话。退场清理由LaunchedEffect/snapshotFlow观察动画完成，原生退场窗口禁触摸；侧栏按实际原生attach/layout/detach占位回位，不能按visible=false提前回位或仅依赖SideEffect被动清理。箭头位移清掉旧悬停/展开，复用硬件帧提交门控后显示，旧原生回调不能覆盖新占位。

FilePathField以完整圆角地址栏为hover Responder，内部文本/图标为透明Trigger；文字编辑仍保留原有HostPcComposeInput协议。地址栏、原生文件名编辑框的右键文字操作及选区菜单共用FileTextMenus/FileManagerMenu，不另用系统原生复制粘贴皮肤；菜单不夺走编辑焦点，仅显式粘贴动作读取剪贴板文字，不在悬停或焦点回调读取。

文件操作对话框统一16dp边距、12dp间距，取消和确认在右下；新建、重命名及删除宽360dp，高度随内容确定，不用填充剩余空间的Spacer。文件行按path维持同一Lazy列表，180ms插入/移除及spring位置动画；剪切45%不透明度，Ctrl剪贴快捷键不得抢文字编辑器，多选完全成功后退出，失败项保留。复制/剪切无常驻或成功提示。

输入法偏好只由设置层归一化，键盘模式不得改写持久选择；沉浸模式SYSTEM临时生效为BUILTIN且不调用PICO系统输入法，离开恢复原偏好，显式ENGLISH仍直通。Shared的system及两模式english立即清空候选并关闭侧车，过期工作在执行前及响应后均拒绝。引擎发现与输入共用同一串行队列，非builtin发现结束后回收临时侧车，不能让旧关闭请求中断新的builtin选择。

- Full Stage左侧操作面板暂不创建；左右下角视觉默认隐藏，保留局部发现命中面，鼠标或已授权EyeTrackingProvider的当帧射线接近后渐显，缩放中保持。眼睛位姿不记录/保存/导出，Provider随后台和销毁停止，拒绝权限仍支持鼠标。局部羽化关系变化使用新旧遮罩连续渐变；几何变化不重启时间轴，第三关系中断仅一次GPU快照，旧纹理到动画完成才释放；Host与Linux正文/附件/控制叶共用进度，普通动画不重跑轮廓模糊。

- Full顶部导航按SDK TabBar的TopFront/TopCenter/-88dp与选中前景角色呈现，固定最大画布内裁剪/alpha，不按hover逐帧改变Surface尺寸。独立GPU raster不会自动继承原空间RenderNode的hover；局部hover仅由实际原生命中叶发布给自己的UI，移出/隐藏/退役清理，用区域派生状态过滤鼠标频率，不能借此挑选其它窗口或改派点击。Full浅色附件底板与深色选中项分别使用可读前景，不修改PicoTheme ColorScheme或把纯色近似写成原生玻璃。

- Full离屏控件颜色通过SDK原生二维值的组件适配层消费，禁止把纯Vibrant角色视为RGBA后直接记录或全局关闭Shared效果；正文/附件/管理面板共用ModelRasterScope，子节点hover、按压和展开动画须主动请求对应纹理提交，不能仅凭动画状态改变认为显示已更新。

- WorkspaceEnvironmentSource的deactivate只通知应用层解除当前场景缓存占用；窗口层不读写共享缓存或删除材料。场景根及Bundle仍按既有生命周期清理，释放资源不改变选择或触发Guest操作。

- Host/Linux渲染对照已按用户要求退役，相关控制器、Activity、容器/内容身份和专属定位路径不保留。手势调试只从手势控制标题行的“调试”进入，复用同一悬浮窗；录制覆层属于常驻控制窗现有正文根，不增加容器、Surface或渲染时钟。

Shared原生文件管理器/播放器共用文件框、截图保存和翻译输入通过SharedHostEditorContent使用已保存的输入法选择。HostTextInput/HostEditorContext属于公共编辑层，Stage只在ModelEditorContent适配来源附件坐标；Shared不得依赖ImmersiveScene或为每字段复制引擎。正文/选区及原有过滤器仍归真实BasicTextField/EditText；HIDDEN的内置/英文不向系统提供文字连接，内部连接仅操作原编辑器，FULL保持PC原始协议与既有身份/配对规则。候选挂在实际输入子窗，真实布局、选区和滚动提供窗口像素坐标，Shared沿原8dp及1/2层距；旧代际与失焦输入必须退役。应用组合根提供Host内置输入的按需Linux准备，窗口模块不启动PRoot；唯一引擎串行队列等待后重核代际，运行时停止使排队工作失效，不由旧焦点重启。英文不准备引擎；切方法不通过重建正文内容丢失未确认文字。
