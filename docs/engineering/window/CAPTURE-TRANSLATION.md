# 窗口截图与翻译

[工程约定](../README.md) · [模块职责](../../../SpatialStudio/spatial-window-host/AGENTS.md)

## 截图快捷键与编辑

截图快捷键从 Provider 读取已提交的 ScreenshotPreferences，默认 F1/F3/Shift+F3，精确匹配四种语义修饰键；按下与释放共同消费，录入快捷键时暂停产品快捷键。默认主窗仅在 bindLauncherContext 安装按键委托以支持贴图/关闭贴图，不创建 WindowScreenshot；默认和自定义捕获键均拒绝，退出仅恢复仍属于自己的委托，不覆盖后装回调。

编辑控制用与播放器文件选择同类的 SpatialPopup 独立承载，工具栏固定 492dp 宽，按钮 36dp、图标 20dp，单排 48dp 高、展开属性后 88dp 高；左端固定在选区左沿向左 48dp 处（36dp 按钮宽再加 12dp），由此向右展开，不随选区宽度居中，不限制左右边界，也不按父窗宽度压缩；窄窗须在 SpatialPopup 自身设置 requiredSize，内部 AndroidView 填满浮层，以覆盖 SDK 外层的父窗 sizeIn 限制；不能只放大内部子 View 而留下窄 DecorView。

纵向取选区下沿加 8dp，clippingEnabled=false 允许越过父窗左右和底边，不折回图片内；沿用 SDK 默认前景层级，不额外拉大景深。按钮悬停提示禁用 Android tooltipText，使用与控制栏同级的独立 SpatialPopup，不嵌套增加深度；单个 Editor 仅保留一个延迟提示，按按钮真实 Window 坐标居中上移 4dp，允许越过父窗左右且 requiredSize 设置在 Popup 自身。

提示必须 NOT_FOCUSABLE/NOT_TOUCHABLE，移开、切换按钮、点击、失焦、导出及取消/销毁时精确退役，不截获图片操作。控制浮层不抢键盘焦点；文字工具在选区点击处创建原 Activity 内的 EditText，Enter 或点击画面空白确认，不向控制栏插入输入行或改变其位置/尺寸。已有文字原位输入保留缩放/旋转，输入控件只属于 Editor 而不进入 PhotoEditor 导出树；提交后由 PhotoEditor 承载文字与撤销历史。

浮层键盘事件经精确 Editor 所有者转发，退役面板不能操作后续编辑稿，取消/resize/源窗销毁必须同时销毁浮层。

当前窗截图由 WindowScreenshot 承担：默认 F1 捕获当前 Surface 或宿主 Window，在原 Activity 内冻结框选和编辑；OpenCV 只对显式捕获帧做有界矩形识别，PhotoEditor 负责画笔/形状/文字/撤销重做，固定版本及许可证在版本清单和 APK 资源中。完整冻结帧与标注共用原始像素坐标，裁切只作为可调整视口；四角和四边中点八个手柄及细边线在标注后仍生效，手柄方块命中半宽 4dp、细边线 1dp，不能使用大范围隐形热区；选区工具下内部空白继续移动整个选区，文字拖动和双击复制保留。

Activity 事件先减去 root 在 Window 内的真实偏移，再减内容边界，显示与命中必须共用原始像素坐标；调整不能重建 PhotoEditor 或删除标注。工具使用浅色圆角图标按钮和有界粗细档位，无常驻说明行；文字使用四角缩放和上方圆形手柄连续旋转，不使用固定角度/倍率按钮，文本拖动、变换与编辑纳入同一撤销/重做历史。导出只裁最终选区，不能改变原始选区像素；没有滤镜入口，复用 PhotoEditor 的公开 View 绘制树直接绘入选区尺寸 Bitmap，不先生成整窗中间位图。

PNG 在 worker 直接写入有界文件，不能在 UI 线程压缩或虚报完成。

## 尺寸提示与输入

尺寸提示由同一 ScreenshotSizeBadge 覆盖吸附预览、拖拽和编辑，不能只在 SelectionView 画文字；以截图原始像素宽×高显示，左端对齐选区左沿、尺寸框下沿与选区上沿保持 16dp 间隔，留出蓝色选框和角点手柄，允许越过父窗，黑色 70% 不透明度/白字/0dp 圆角并关闭 SDK 材质底。尺寸浮层使用 NOT_FOCUSABLE/NOT_TOUCHABLE/继承安全策略，不抢焦点或截获拖拽；按精确 overlay 所有者绑定弱根引用，取消/尺寸变化/销毁与控制栏一同退役，不写入导出 PNG。

截图模式整窗吸附候选不得清除灰色遮罩；选区图像空白处双击直接复制，首击从框选进入编辑时仍须识别第二击，导出等待实际布局完成，不能吞掉手柄/文字拖动或将遮罩写入 PNG。框选时失焦取消；进入编辑后视为未保存稿，焦点切换保留，resize/销毁及 Esc/右键仍取消。主键触摸与 generic 鼠标事件合并为一次手势，失焦清除按下状态。

键鼠和平台 Back 均不得泄漏给 Guest；截图、Linux 与宿主窗口共用 SpatialWindowHost 持有的 BackInputCoordinator，关闭贴图后的迟到平台回调也必须去重。

## 保存、复制与贴图

复制使用私有 cache 与窄 FileProvider URI，显式保存复用共用 FileManagerSubwindow 及 FileManagerPanel，仅在原 Activity 内以公开 SDK SpatialPopup 显示，使用 SDK 默认空间层级，不手动指定 Level3；固定 360×480dp、按编辑工具栏保存按钮右上角定位，允许越过小父窗边界，不能改回受父窗裁切的普通 Dialog。

控制器可能在 Activity 构造阶段建立，读取 filesDir、存储或创建浏览器必须延后到 Context 附着后；禁止通过 CreateDocument/startActivity 启动系统文件管理器或创建额外 WindowContainer。用户可浏览 Linux home 和已挂载共享存储，设置 PNG 文件名，取消保留编辑稿，同名文件必须先确认替换；目录及文件名分别校验，canonical 根约束拒绝符号链接越界/文件名改目录，写入前复核权限，不申请额外系统权限。

编码与面板交互并行，ViewModel 只持有应用 Context 和独立缓存；写入在目标目录暂存后替换，未接受请求清理、已接受写入不依赖源 Activity 对象，路径/文件名不进入诊断。保存、取消和 Back/Esc 均须保留原窗口及 Surface，按整个进程的 BackInputCoordinator 去重。

复制/保存完成通过独立、不可触摸且不抢焦点的短暂 SDK 提示显示，同一窗口新消息替换旧消息，不进入系统 Toast 队列；不得在焦点/监听回调中读取外部剪贴板 URI 或记录图像/标注正文。显式 F3 贴图才可有界读取 PNG URI 或 inline 文字，PNG 经 Application 注入的共享隔离解码器，禁止以主进程解析替代保护。

截图贴图使用独立 screenshot-pin 容器及 HOST_IMAGE 来源，文件和 WindowId 由 SpatialWindowHost 持有；不创建 Guest 进程或重复 Linux 会话，不以媒体来源冒充。单次 PNG 最多 16MiB/2000 万像素，最多 16 张且合计 6400 万像素；源窗关闭不删除贴图，Activity 配置重建保留同一身份及源文件，关闭精确清理本图。

图片按比例显示，不提供底部工具栏/透明度滑块，Ctrl+C 直接复制并提示、Ctrl+S 保存、Esc 关闭，滚轮/双指缩放限制在初始显示的 25%～100%，缩小后可恢复但不得继续放大，零垂直轴不改变缩放，状态恢复也遵守上限；缩放不改原始 PNG，复制后的 Android URI 须独立于贴图文件寿命。

## 附属翻译与布局

内置翻译默认属于内容源窗的 Augment，Shared 首页和管理页不挂载翻译或拦截其快捷键；Full Space 独立设置、环境、应用中心是普通业务窗，使用共用侧边栏和现有翻译会话。以下尺寸适用于 Shared 附属翻译，Full 见[沉浸附件](../immersive/ATTACHMENTS.md)。

初始 320dp 宽、最大 450dp 宽，高为源窗 80%，内容尺寸/字体缩至原 80%，CenterLeft 与零纵向偏移始终居中并向使用者折入 20°；侧栏在旋转后右缘外 8dp 跟随，翻译按钮按当前 visible 开/关并同步高亮，关闭翻译总开关时隐藏入口。三服务首次均折叠，实际提交翻译再展开；滚动条仅占既有右侧 10 个内容 dp 留白，左/上/右内容边距相同，滑块长度至少 72 个内容 dp 且随视口加长。输入整卡共享圆角高亮，左右语言按钮各自高亮。

附属关闭/分离直接放在主面板内部 32dp 固定顶部留白：分离左上、关闭右上，按钮各 24dp，左右边距 8dp、上下 4dp；禁止再创建按钮专用 subwindow 或额外底板。按钮、正文和缩放必须同一个实际窗口、同帧布局，正文/滚动区域整体下移但按钮不滚动；独立翻译窗口不创建此自定义顶部区域。主窗保持完整 10dp 圆角及实际 320dp 默认宽，不保留右侧透明扩展。缩放线标和 22.4dp 热区都属于主翻译 Augment，不得创建另一个缩放 subwindow 或透明输入窗。

翻译主窗原生尺寸与 gravity 均交 SDK 管理，应用不得手动 Window.setLayout、写 LayoutParams.width/height 或 setGravity，不得在 onWindowAttributesChanged 拦截 SDK 宽高，也不得用 OnPreDraw 取消正文绘制。

空间主窗使用 CenterLeft 对齐源窗右侧竖直中点，offsetY 始终为 0，不保存或固定 topDp，放大、缩小及 UP 后都保持居中；右下拖动以按下时的实际宽高和事件局部坐标记录固定右/底抓取间距；MOVE 按 width=eventLocalX+rightInset、height=eventLocalY+bottomInset 直接约束边缘，不对局部 Y 差显式乘二、不使用 rawY 或变化中的 root.height。

SDK 保持竖直居中，顶边移动自然进入后续局部样本；不得再把这份原点变化乘二产生正反馈，并按实际像素取整、每个显示帧最多发布一次最新内容尺寸；官方 Augment 必须使用 WindowSizeBehaviors.Adaptive，根内容用 Modifier.size(width.dp,height.dp)从状态声明宽高，遵守 SDK 测量约束。

整个提交链只能是目标状态→Compose 内容测量→SDK 原生窗口布局，禁止添加第二个原生尺寸 owner、宽高回写拦截或绘制阻断；不使用固定最大透明画布、requiredSize 强制溢出或缩放整幅 UI。串行队列只更新内容尺寸，观察实际目标宽高的内容帧后再处理下一个，等待期间仅保留最新目标与最终 UP，观察不能阻断 SDK 布局/绘制。

按 eventTimeNanos 拒绝比已接受样本更早的旧 MOVE，等时刻样本仍允许；帧超时丢弃旧手势待提交目标，并消费至 UP 防止落到正文点击，不以固定延时或仅回调成功冒充帧提交；UP 同步读取最终目标并清理待执行预览，不能丢最终坐标。

## 缩放与首帧

缩放期间以真实条件分支卸载整个 TranslationPanelBody 及其原生编辑器、图片、卡片、顶部按键、滚动条、缩放线标/命中 AndroidView 和 hover；只保留同一 Augment 中一个按当前目标 Modifier.size 改变真实尺寸的 Spacer 叶节点与一次白色圆角绘制。不能仅遮盖、alpha=0 或 drawWithContent 跳过正文冒充卸载。首次改尺寸前确认空内容组合已应用并等待初始纯色硬件帧；完整触摸流由子窗 Window.Callback 继续消费，不依赖已移除的角标 View。

侧边工具栏整个 Augment 也从组合移除，缩放/恢复期间冻结对外宽度发布，内部仍记录实际宽度；最终尺寸纯色帧提交后才重建正文，保持白色主体底并等待重建内容首帧，240ms 渐显结束后恢复工具栏并一次发布最终实际宽度。文字/图片/结果留在 ViewModel，滚动和选区留在被卸载子树之外，不重复自动聚焦；取消回原始尺寸后同样恢复，关闭/销毁清除缩放与恢复状态。停止增加限速，不改有效坐标公式，不回退原生 setLayout 接管或固定大透明画布。

通过 DialogWindowProvider/主窗 Window.Callback 仅接管原角落开始的完整触摸流，不改 DecorView 层级，不增设输入窗或大透明画布。手动尺寸在内容替换/配置重建时保留，关闭才重置；源窗尺寸变化时面板仍锚定竖直中点，侧栏 Y 恒为 0，X/Z 仍为主体右缘外 8dp。

用户已确认 0°平面同样跳动，平面对照已结束；不再安排此类对照或动态测试。临时 Debug 角度配置已删除，翻译主 Augment 与工具栏恢复绕左边折入 20°及对应右缘 X/Z 偏移。拖动期真实卸载 UI、纯色单叶随真实尺寸变化，最终尺寸帧后重建渐显及官方 Adaptive 路径继续保留。

## 会话转移与快捷键

分离才创建 HOST_TRANSLATION Planar 窗口；Host 的 TranslationSessions 按稳定 WindowId 转移整个 ViewModelStore，保留正文、图像与进行中请求，成功后去除旧 Activity 引用，源窗关闭不取消独立翻译；失败恢复原归属，关闭精确清理，旧 Activity 不能释放新端点。正文和 Key 不进入 Bundle、持久状态或日志，不创建 Guest 会话。

翻译分离不配置自定义 placement，恢复系统默认初始位置；当前 BOM 公开四向相对放置不能证明按鼠标世界点精确开窗，不得用局部 XY 或 Stage/Entity 变换伪装 Shared Space 任意位置。源会话缓存每次核对 WindowId 归属，迁移/关闭后旧引用不能拦截新呼出；是否存在独立窗不影响源应用重新创建自身附属面板。

翻译快捷键只操作当前源窗自己的附属面板，Alt+1/3/4 已有则复用并保留几何和语言，否则创建；Alt+2 未开则开、已开则关；不得搜索/唤回或修改其它独立翻译窗。独立 Activity 仅操作自己。新内容清空正文/图片/结果并取消旧请求，不切换 visible 重挂载；迁移后仍核对会话归属，迟到图片安全回收。语言提供自动及 20 种选项，新会话读设置默认（缺省中英互译）。

翻译 Alt+2 与工具栏共用 togglePanel，已开即关闭，Alt+1/3/4 仍复用当前会话。退场清理由 LaunchedEffect/snapshotFlow 观察动画完成，原生退场窗口禁触摸；侧栏按实际原生 attach/layout/detach 占位回位，不能按 visible=false 提前回位或仅依赖 SideEffect 被动清理。箭头位移清掉旧悬停/展开，复用硬件帧提交门控后显示，旧原生回调不能覆盖新占位。

## 输入、截图与识别

四项快捷键与截图共同录入隔离、按下/释放去重；Alt+3 只识字并按需请求单服务，Enter 提交/Ctrl+Enter 换行；朗读在换文本、后台、退役时释放。PRIMARY 只在明确操作时按 WindowId 读取，不用旧剪贴板或模拟 Ctrl+C 冒充划词；空选区只保留空输入，不设置错误或显示提示。

独立翻译 Activity 必须复用 WindowScreenshot 的按键、截图、框选及触摸，ControlsPanel 只显示截图控件、不再挂载附属翻译；不得退回缺少 capture 回调的独立 TranslationWindow。独立窗截图先冻结原内容，确认后才替换；截图 Escape/Back 优先取消截图。显式打开/选区读取完成/裁图确认后通过 inputFocusRequest 请求一次原生输入焦点，等待真实窗口焦点和可见性，输入及结果/布局刷新不重复抢焦点，退役清理监听；容器显现请求不能代替实际光标和键入验证。

翻译 UI 等待完整透明硬件首帧后左滑入场，离场/卡片收展/结果高度/预览显隐均保留过渡；预览快照未退役前不 recycle。主窗明确点击与原生 Window 失焦均清除编辑焦点/光标及待请求，布局不能抢回；控制器仅弱引用 UI 端点。显式图片粘贴复用有界 PNG 隔离解码，粘贴后立即本地 OCR 且不翻译，Enter 才翻译已识别文字，识别期间 Enter 忽略；不显示回车识别提示，空结果显示“未识别到文字”，回车不发请求也不替换该错误。

预览右上提供 24dp 圆形清除图片按钮，底色使用 Header 区别于输入卡片 Card，识别中清除须取消请求并拒绝迟到结果，已识别/编辑文字保留；纯文本仍原生粘贴，无剪贴板监听。
