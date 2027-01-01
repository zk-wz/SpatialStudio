# 空间容器与窗口身份

[工程约定](../README.md) · [模块职责](../../../SpatialStudio/spatial-window-host/AGENTS.md)

## 入口和身份

PICO SDK 窗口层唯一适配器：容器模板注册、open/restore/close（`SpatialWindowHost`）、 `WindowContainerRegistry`、density 解析、`LinuxContainerActivity`（SurfaceView + 近透明 `LinuxImeView`：标准 `InputConnection` / 系统 IME；`LinuxSurfaceSink` 转发 surface/pointer/key/focus/IME/clipboard）。

**无静态单例**：`SpatialWindowHost.instance` 已移除；Activity/receiver 经 `SpatialWindowHostProvider`（由 :app 的 SpatialApplication 实现）取实例。

`LinuxSurfaceSink` 是 compositor-host 实现的接口；本模块不实现它。

包 `com.zkwz.spatialstudio.windowhost`；错误码段 1001-1005。

internal API 调用需文件级 `@Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")`。

PICO 数字 containerId 不得持久化；业务 ID 只用 `WindowId`。

WindowRecord 的 contentSource 由 Linux/Host 媒体注册入口显式写入，不按 appId、标题或 containerName 推断；媒体标题在注册时保存，仅作 UI 展示。来源随状态/标题/parent 更新保留。OPEN 仅表示既有容器状态，不承诺 Surface 就绪或未来工作区可迁移。

窗口显示名由注册表的 applicationName/title 生成有界单行文字，LinuxContainerActivity 与 MediaPlayerActivity 共用 Activity title/TaskDescription label 绑定；在 PICO Space Pro（PICO OS 6.2）上，每个容器对应独立的 Task，不改模板名/业务 WindowId。生命周期观察覆盖暂停态及重建；Linux Activity 配置重建不能当作容器关闭。名称仅用于展示。

## 尺寸与内容边界

管理主面板的默认尺寸为 880×600dp，边界为 780×480～1920×1080dp，使用 ContentSize 配合主容器内容的 windowConstraints；这些边界不改变普通 Linux 应用的首窗预算。

普通 Linux 首窗以小档 880×600dp 为基准，中 125%/大 150% 的外沿上限分别为 1100×750dp/1320×900dp；Host 使用当前 Spatial density，把小档内容预算及 childWindowFrameConfig 单侧透明边缘经 compositor 启动 JSON 传入 Wayland。Native 先等比放大外沿再扣除固定 frame。基准不是用户手动改大的 launcher 当前尺寸；不更改后续 resize 或 client 固定/最小约束。

Activity 重建读取稳定 WindowId 与 generation 对应的最新内容尺寸，实际 Surface 变化同步保存；不得重新消费旧 Intent 中的首窗尺寸。

Linux 容器初始尺寸取首个真实 `xdg_toplevel` 的 `window_geometry`，不回退为统一 1920×1080；Surface 尺寸变化必须回送 xdg configure。PICO Space Pro 的 Planar 物理边界为 640×360～5400×3600。客户端 buffer 外围的透明 CSD 阴影由 compositor 按 geometry 负偏移裁掉，Activity 输入坐标由 native 补回 geometry 正偏移。

`min=max` 的固定窗口仍拒绝用户 resize；低于 PICO 下限的轴只扩容透明画布，不得非等比拉伸内容。明确 parent 的 transient 大于 root 时，可临时扩展同一 PICO 容器边界以容纳 child；这不能改变普通 xdg min/max，最后一个溢出 child 关闭后必须恢复 root 原尺寸和边界。

PICO OS 6 的 WindowContainer 外层 32dp 系统圆角不可调。非 launcher 容器默认在应用 content/Surface 外增加可选透明 frame；PICO resize/min/max 使用加 frame 后的尺寸， Wayland/媒体布局和输入仍使用内部内容尺寸。构建属性 `spatialChildWindowTransparentEdgeDp` 默认 12，设为 0 必须完整恢复旧 edge-to-edge 风格； launcher 不受该配置影响。

透明 frame 内的 Linux 可见 geometry 使用独立的 8dp 小圆角，不得按 `32dp - frame` 推导成接近系统外框的大圆角；不得重新引入 GTK CSD 阴影充当 frame。

根面全透明而唯一图像子面带内边距时，给子面在窗口内可见的矩形做圆角。几何仍由协议决定，不按标题或应用名特判。透明性只对当前底板提交有效；底板绘入像素或窗口层级改变时恢复普通内容边界。冻结帧与纯效果沿用最近一次成功提交的可见矩形。

LinuxLoadingView 在内容区域绘制无文字旋转动画；WindowRecord.contentReady 默认 false，Surface 丢失/重建时复位，只有匹配 generation/revision 的真实帧回执才能置 true 并隐藏动画。同窗自然尺寸更新同步 PicoWindowSizing 和最新内容尺寸；不以 OPEN、固定延时或假 buffer 冒充内容就绪。

Debug 默认 PixelCopy 仍抓 Linux Surface，capture-window-ui 显式抓 Android Window UI，两者分别标记来源，均不代表头显最终合成。

## 显隐与恢复

Linux 原生最小化由 SpatialWindowHost.minimizeLinuxWindow 按稳定 WindowId/显示版本转接到独占任务根 Activity 的 moveTaskToBack(false)；Shared Space 不能调用要求 Stage 的 SDK minimizeWindowContainer。仅系统实际生命周期/容器回调更新焦点与可见性，不缩小 Guest 尺寸、不关闭 Guest；恢复复用原 tag 并允许 Surface 重建，失败保留文档。

首次显示留在沉浸后台的窗口时，宿主按[窗口交接](../../design/desktop/shell/presentation.md#shared-与-full-的窗口交接)的父子关系找到所属主窗和附属对话框。注册表一次更新其中仍留在后台的记录，保留 WindowId、guest peer 和 presentationRevision，推进 generation 并换用对应的 tag。随后按主窗、子窗顺序复用退出时的尺寸切换、媒体播放交接和原生容器恢复，其他窗口保持原状。

召回已在共享空间的窗口保留 WindowId/tag/generation/guest peer。Linux 重发当前尺寸、父关系和代次，媒体保留原始打开参数。打开参数仅在 Host 私有内存中复制，窗口关闭同步释放，不输出媒体路径。Boolean 返回仅表示请求已发送，不证明焦点、位置或头显可见。关闭中或不存在的窗口拒绝显示，失败恢复仍遵守显式 generation 重试。

Linux 容器 Bundle 同时携带 presentationRevision 与 generation；Activity 的 Surface、输入、销毁及恢复回调均核对二者。显示迁移退役先移除旧端点所有权再按精确 tag 关闭 PICO 容器，不调用 registry.onClosed、不请求 Guest close、不启动容器恢复；新的显示版本使用不同 tag，拒绝旧 Activity 的迟到回调。SDK 退役失败保留精确 tag 并报告错误，真实 Guest close 再清理。

空间状态变化的 DEBUG `window_visibility` 记录原始 focused/onstage/sighted、派生 tier、 Android focus 与 uptime；Android window focus 另记 `activity_lifecycle`。只在状态变化时记录，不采集眼动数据；`isSighted` 是视野内可见，不是眼睛注视。这些诊断不改可见性策略。

## 销毁与关闭

Linux 非配置重建的 onDestroy 先通知旧 SurfaceGone，再按 generation 处理容器丢失；旧 Activity 的迟到 Surface/输入/IME 回调不得触碰新端点。guest 已结束的 CLOSING 只确认终态；其它销毁保留 Linux 模型、父子关系与稳定 WindowId，发正常 close，700ms 后至多新建一次容器。普通应用若已退出则不重建；保存提示继续承载在新容器中。

新容器未产生 Surface 不设强退期限（头显休眠/后台可以延迟显示）。创建失败或恢复端点再次销毁保留文档与记录，不自动循环；用户“显示窗口”才允许新 generation 重试。 SDK closeWindow 是终态拆除入口，不能拿来表达正常应用关闭意图。

同步 SDK 关闭异常必须恢复仍存活记录的原打开状态，便于用户重试；不得重建已移除的 WindowId，也不把关闭失败恢复解释为端点迁移。

MediaPlayerActivity 取得有效 WindowId 后立即保存关闭所有权，先于路径/来源校验；来源拒绝或缺路径导致的提前 finish 也必须经 onDestroy 清理注册表，避免幽灵窗口。

默认主窗口只从 DefaultWindowContainer 绑定弱 Activity 引用；restartLauncher 只在旧会话已观察退出、compositor 已清理后关闭全部已登记内容窗口，并等待真实销毁，再用 Android makeRestartActivityTask 重建主窗口。新的 DefaultWindowContainer 绑定后才确认重开成功；不使用 killProcess、延迟 Alarm 或系统默认窗口数字 ID。

## 宿主面板与可见性

通用面板样式由 WorkspacePanelStyle.kt 统一维护，公开入口为 Modifier.workspacePanelBackground(shape)及 rememberWorkspacePanelBrush()；标准侧栏/确认框/弹层优先用 WorkspaceAugment、WorkspaceAlertDialog、WorkspaceSpatialPopup，Full 自动应用同一材质。

以后复现 Shared 组件不复制颜色、alpha、渐变或颗粒 shader，接入方法见[空间面板样式](../../guides/SPATIAL-PANEL-STYLE.md)；此样式只绘制背景，不代替输入、布局、排序和生命周期。

workspaceScrollMotion 为 Host 列表、网格及长页提供统一滚轮缓动，使用真实 ScrollableState 互斥和边界，不平移截图或改 Guest 滚动协议；触摸拖动及惯性由 Compose 持有，Full 栅格在真实滚动期间经原帧请求持续提交，离开组合取消局部动画。

Host 正文就绪必须进入 Compose 可观察状态（`hostBodyVisible`/`managementBodyVisible`），不能让 `ModelHostedSurface.blocked`从普通 getter 读取后永久消费输入。SDK 附件尺寸只在创建时生效，chrome 部件宽度跨自由/管理/常驻角色保持稳定；桌面尺寸准备保持最后已提交内容 alpha=1，不得先淡出关闭 frame callback。整理菜单只保留局部动作，预览与提交由所属管理控制面统一持有。

Full 顶部导航按 SDK TabBar 的 TopFront/TopCenter/-88dp 与选中前景角色呈现，固定最大画布内裁剪/alpha，不按 hover 逐帧改变 Surface 尺寸。独立 GPU raster 不会自动继承原空间 RenderNode 的 hover；局部 hover 仅由实际原生命中叶发布给自己的 UI，移出/隐藏/退役清理，用区域派生状态过滤鼠标频率，不能借此挑选其它窗口或改派点击。

Full 浅色附件底板与深色选中项分别使用可读前景，不修改 PicoTheme ColorScheme 或把纯色近似写成原生玻璃。

Full 离屏控件颜色通过 SDK 原生二维值的组件适配层消费，禁止把纯 Vibrant 角色视为 RGBA 后直接记录或全局关闭 Shared 效果；正文/附件/管理面板共用 ModelRasterScope，子节点 hover、按压和展开动画须主动请求对应纹理提交，不能仅凭动画状态改变认为显示已更新。

## 验证范围

默认完成静态分析、修改、Debug 构建和安装，再交用户手动启动和测试；安装带--no-launch，不自动启动应用，按[根协作约定](../../../AGENTS.md)执行。只有当前会话明确授权 Agent 测试时才运行本节测试及受影响动作检查。JVM 单测覆盖纯逻辑（spec/px、registry/generation、显式恢复、竞态、tag、bundle 键、约束和按钮/指针定位）；smoke 全部模式仅只读，不能替代容器或 Activity 实际行为。

已授权的动态验证遵守本轮最小窗口预算，不默认运行开窗矩阵；未测试项保持待验证。

Debug Linux 窗口截图只枚举当前 `linuxSurfaces` 中仍存活且 Surface 有效的目标，结果使用 `window_capture_result` 与唯一 request ID；PNG 只进入 app cache 和本轮 `tmp/`，不能把 PixelCopy 扩大为 PICO Shared Space 最终目视证据。

Debug `DevProbeReceiver` 的 `RESTORE_WINDOW` 与产品显示共用同名称/非空 tag 的 openWindowContainer 复用路径； Shared Space 不得使用仅 Stage 适用的 restoreWindowContainer。只响应显式操作，不自动循环抢焦点。

 `INPUT_INJECT`：kind 0 motion / 1 press / 2 release；press 不带坐标，dismiss 用 last_pointer，授权注入须 motion 先行；每次注入后 receiver 显式发 `onPointerFrame`，native state 不再重复补 frame。

媒体 open/control/capture/recreate/resize/close 已迁到 :app 的显式 `RuntimeProbeService`，不得重新注册为 manifest broadcast。

Host/Linux 渲染对照已按用户要求退役，相关控制器、Activity、容器/内容身份和专属定位路径不保留。手势调试只从手势控制标题行的“调试”进入，复用同一悬浮窗；录制覆层属于常驻控制窗现有正文根，不增加容器、Surface 或渲染时钟。
