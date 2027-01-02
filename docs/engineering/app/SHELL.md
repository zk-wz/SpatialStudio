# 应用装配与管理界面

[工程约定](../README.md) · [模块职责](../../../SpatialStudio/app/AGENTS.md)

## 组合根与页面寿命

`SpatialApplication` 创建组合根 `AppGraph`。`mainApp` 在 `DefaultWindowContainer` 中呈现 `ManagementPage`。运行环境和 GUI 启动经过现有 compositor、provisioner 与 launcher，不因页面导航重复启动 SRT 或取消后台任务。媒体和基准后端只供内部验证入口使用。

**禁止静态单例**（`RootfsManager.current` 等已移除）：一切经 AppGraph 注入，Activity/receiver 经 `SpatialApplication` 取图。

既有 Linux 运行时服务仍由内部服务调用；商店事务与启动走 `StoreController` + `appScope`，目录快照来自 `CatalogStore.store`。

UI 状态源：`rootfsManager.snapshot` 单快照 + registry/supervisor StateFlow。

**UI 长任务必须走 `graph.appScope`，禁止 `rememberCoroutineScope()`**（页面离开组合即取消——release 验收实测中断 GPU provision："rememberCoroutineScope left the composition"）。诊断导出同样由 Application 级工具任务持有。

manifest 必须含 `android.permission.INTERNET`（无它 guest socket 被 paranoid networking 拒绝——[早期真机记录](../../evidence/baseline/permissions.md)）。

isolatedProcess 图像服务在 Application 初始化入口提前返回，只加载原生库，不访问私有日志或初始化 AppGraph、SRT 和 PICO。app 只注入解析与封印验证；传输及生命周期归 image-decoder。DebugImageDecodeService 及无窗口 Gate 只在 debug 源集；共享供给和实际保护通过前保持原 Glycin 启动。

app 组合根延迟持有 HostCodecBroker，GuestAppLauncher 注入实际 codec 环境；STOPPING/STOPPED/FAILED 时关闭所有 codec 连接，隔离图像进程不初始化服务。协议、硬件 codec、YUV plane 和线程预算归 codec-bridge，app 不以日志回执冒充解码或视频出图。

## 首页与导航

Shared 管理页：首页、应用中心、窗口管理、设置。Full 独立应用中心与环境、设置同级；小组件及空间物体可从 Full 导航球右侧第二页或环境窗目录放置，已存便签从便签本左侧历史召回，不在 Shared 注册对应入口、模型窗、附属面或纸窗。移除 Shared 专属状态不重置 Full 使用的业务数据或偏好；设置包含语言、界面大小、首次引导、输入、本机文件访问和版本信息。

Shared 首页的立体造型由首页生命周期持有，不另注册窗口。原生 `SpatialView` 只用管理主窗原有的 Activity 上下文；管理 UI 的本地化上下文仅服务二维内容，不能传给场景构造。首页业务操作沿用目录、窗口登记与 `StoreController`。

管理页的标签、应用分类、查询与详情导航使用 `rememberSaveable`；Activity 重建不得把用户上下文静默重置，事务状态仍以 Application 级 `StoreController.tx` 为唯一来源。

管理页由组合持有 ManagementNavigator；首页为新建默认页，四个标签明确分开。 AppCenter 只呈现搜索、分类与应用卡片，详情由管理页承载；切页清详情，返回详情只回应用列表；安装状态变化按 desktopId 更新详情，不退出页面。离线卸载后保留 APK 固定条目、文案与安装动作，不保留已失效的启动/卸载资格。 Saver v3 仅保存标签与详情 desktopId，不存目录/事务，不使用全局单例。

设置与应用中心共用 ManagementNavigationPanel 和窗外左侧 Augment，导航宽 130dp、按内容取高度。Full 设置及应用中心是普通 Host 窗口，使用环境窗共用材质，左侧附件沿同一锚点定位并绑定其生命周期。应用中心复用 Shared 的列表、详情和事务反馈；Full 详情与环境子页共用横向翻页，所属窗口返回先回列表，不在 Full 另建首页标签。左附件测量使用有限视口，滚动由 SideNavigation 持有。

管理主面板默认 880×600dp，最小 780×480dp、最大 1920×1080dp，默认容器使用 ContentSize 并在其内容根节点声明 windowConstraints；Full 独立应用中心在相同逻辑布局上用缩小后的物理尺寸与正文密度（默认 2/3）。

## 管理页样式与滚动

管理页统一消费 ManagementStyle 的半透明中性卡片、浅色操作按钮和一致字体；顶部为透明文字标签，全部黑色加粗、选中细下划线；侧栏仍为透明行及浅色选中背景。所有管理页的可滚动内容、侧栏、网格/运行列表和顶部横向导航统一使用 ManagementScrollbar：4dp 圆角滑块，随位置变化，停止后淡出，不溢出时隐藏，不捕获输入。侧栏选中项用浅底深色，无箭头前缀。

主管理窗口的正文统一使用 ManagementTypography.Body 与 ManagementBody（16sp/24sp 行高、ManagementCaption 灰色）；页面最高级标题为 32sp/40sp 行高、纯黑加粗，四个主模块共用同一固定 56dp 高度的标题栏与 24dp 左边距，首页也显示页面标题，高级子页复用同一标题和返回按钮，不重复标题；分组标题 24sp/32sp，小标题 18sp/26sp，由公共组件承担；高级页与设置子页使用相同的分组标题组件。

按钮/导航标签保留组件自身选中和禁用颜色，不从正文继承固定色。

管理页所有滚动内容区共用窗口层 workspaceScrollMotion；连续滚轮合并缓动、反向丢弃旧余量、按下中断，位置滑块继续跟随真实 ScrollState。触摸拖动及惯性沿用 Compose，长任务仍归 Application。

ManagementTabBar 在 Full Stage 通过 WorkspaceTabBar 使用固定画布的原生参数替代，选中图标/文字遵循组件前景，不能继承管理正文的固定深色字覆盖选中浅色字。应用中心/设置侧栏共享 managementNavigationHover，Shared 保留原 SDK 声明，Full 采用实际命中区域驱动的可录制反馈；页面切换不得主动销毁导航面板。

Full 管理页分类/设置菜单、搜索框及管理按钮通过 workspaceComponentColors 和内置控件 colors 接口取得可用于离屏的 SDK 二维值，不修改全局 PicoTheme；workspaceControlFeedback 仅在模型栅格中增加可录制动效，Shared 保持原控件路径。

## 语言与界面大小

SettingsRepository 为 Application 级注入服务；SettingsPage 呈现语言、界面大小、首次引导、输入、本机文件访问和版本信息。文字大小默认为“中”，文件访问状态来自 `FileAccessController`，不能以本地保存的授权布尔值代替系统状态。Linux 环境、诊断、基准和恢复仍由内部服务维护；设置内的运行环境更新入口不提供任意运维命令。关于页的应用中心和已安装的 Wine 分别调用应用级更新流程。未安装 Wine 时，加号通过 WineUpdate 请求独立安装确认，沿用 AdditionalCapabilityWorkflow。设置内的添加、刷新、复制、提示和清除共用 ManagementActionIconButton，采用正文配色和圆形高亮。清除按键和删除条目直接引用 Spatial UI 的 ic_sui_close_circle_fill，叉号镂空。快捷键分组的「恢复默认」使用 ManagementButton 的透明底文字样式。首页和应用中心工具栏沿用 WorkspaceToolbarIconButton。管理页对话框使用 ManagementPrompt，遵循[管理弹窗](../../design/desktop/experience/spaces.md#管理弹窗)。

设置复用通用、引导、功能、输入、文件、关于六类和同一 SettingsRepository。通用合并语言和文字大小，正文保留分组和短距淡入、滑动。应用界面大小、触控板滚动速度、候选大小和麦克风音量共用 PercentageSlider，按各自档位预览并在松手时保存；实际字号修改成功后才显示下方的重启按钮和说明，成功重启后隐藏。Android 原生设置置于「系统设置」分组下。固定中文页面、分组、导航及弹窗标题最多四字，应用名称保留完整身份。

管理页显示语言通过 Android 资源与设置快照选择：所有 zh 地区/脚本默认中文，其余默认英文；显式选择持久保留，可恢复跟随系统。只在管理页提供本地化 Context，不改变 Application/系统 Locale 及 Linux 进程语言。固定状态消息在显示时解析资源，外部错误详情与用户窗口标题原样保留。

Linux 界面大小在既有设置提供大 150%/中 125%/小 100%，linux.fontSize 存储键和旧值兼容保留；公共 launcher 消费快照及子进程继承。Debug font_settings 操作同一 Repository，非 Release IPC。统一 Wayland 呈现整体缩放并按应用管理中心默认主窗口参考首窗限幅；头显/工具包验收以实际证据为准，不用设置值冒称像素已通过。

高级页作为 Shared/Full「设置 → 关于 → 高级」的同窗子页，提供架构、编号能力/限制、子进程设置说明和 Guest root 操作，中英文资源统一维护。页面可滚动，不启动会话、不执行命令或改变用户身份。联系方式只在关于页展示。

持久化、旧值兼容和原子保存见[设置约定](../../../SpatialStudio/app/src/main/java/com/zkwz/spatialstudio/settings/AGENTS.md)。

## 输入与文件授权

功能→眼手控制的防误触、拖动滚动均为实际模式 Switch，默认关闭，与 Full 专属注视光标均以浅灰细线圆圈 i 打开简短说明；防误触持久保存，拖动滚动由 SettingsRepository 保持进程内状态，每次冷启动关闭。

输入页分为键盘、输入法、触控板；候选大小和 Ctrl＋空格 Tips 仅内置输入法显示，候选与滚动速度共用减小/数值/增大/恢复默认的点击控件，不附重复说明。保存成功无常驻消息，实际文字大小变更通过无重放事件显示一次短暂重启提示，失败保留错误反馈。

设置的“输入”沿用 KEYBOARD 导航身份，包含软键盘及触控板滚动速度；减慢/加快每次 10%、范围 10%～200%，默认/恢复 100%。状态来自 SettingsRepository，写入成功立即用于所有 Linux 窗口，不要求重启；保存中、只读及边界禁用相应按钮。中英文资源一起维护。

Shared 的 `linux.keyboardMode` 和 `linux.inputMethod` 初始均为 `builtin`。Full 的 `shell.keyboardEntryVisible` 默认开启，导航快捷项与设置页共用该偏好。两种空间沿用用户已保存的选择。隐藏入口时保留应用内部输入连接与光标锚点。Application 经 SpatialWindowHostProvider 发布已加载偏好，现有窗口即时消费，新建/重建窗口先等加载；不修改系统输入法或全局键盘设置。Debug keyboard_settings 输出偏好和窗口模式/编辑焦点，不输出输入正文或候选内容。

Application 组合 GuestImeSession 与 ChineseInputController，按已加载输入法/键盘/候选大小偏好统一配置；侧车真实提交直接送 Native，避免重新进入 ASCII 过滤。内置引擎默认使用 Fcitx5 拼音。Shared 的键盘与输入法组合由 SettingsRepository 按 InputMethodSettings 原子更新，Full 的输入法由工作区独立管理。UI 不修改系统 IME。Debug 固定拼音/切换/选词用例只操作明确的自有目标窗，状态输出限数量/几何/布尔值，不采集输入正文。

本机文件管理声明 MANAGE_EXTERNAL_STORAGE，设置“本机文件访问”复用 Application 级 FileAccessController；系统授权及每次 Activity 恢复重新查询，不持久化授权布尔值，不自动重启/停止会话。SRT 固定入口由 runtime-supervisor 提供，具体约定见 [存储约定](../../../SpatialStudio/app/src/main/java/com/zkwz/spatialstudio/storage/AGENTS.md)。

## 空间切换与场景来源

WorkspaceStageStyle 在目录就绪后统一打开 Progressive100、范围 0～100；入口只预约透视 Portal，保存场景在 Full 内透视下异步准备。返回透视时自动恢复系统当前沉浸度 100% 仍是未实现的 I09；default=100 只定义打开时的初值，不能以本地状态或重建 Stage 冒充原地写入。[6.1.9调查记录](../../research/environment/full-stage-environment-mode.md)不等于当前 SDK 版本。

两个入口共用同一路径，原返回/关闭确认与窗口销毁事务保持。

WorkspaceModeButton 的切换任务继续由 Application appScope 持有，但必须显式使用 Dispatchers.Main.immediate，确保导航、窗口销毁及 finally 中的环境预约清理均在 Main；不能继承 appScope 默认 IO 执行 SDK Entity 检查或销毁。文件校验、下载和 Bundle 预载仍由各自 IO 实现负责，不改成页面作用域。

场景选择、清除与换景保持同一个 Stage，不再调用重建协调器或管理 Activity 交接。窗口层以实验性 Portal PASSTHROUGH 提供真实背景，并只渐变环境父节点；主 Manifest 声明所需实验开关，Android Release 与商店上架不因 Debug 交付获得验证。来源负责文件、校验、缓存及成功选择记忆，不管理 Entity 或替窗口层发沉浸度设值，详见[场景过渡](../../research/environment/full-stage-environment-mode.md)。

SpatialEnvironmentController 在 Application 作用域持有 APK 固定场景目录、下载大小、资源缓存及选择记忆；通过 SpatialWindowHostProvider 交付文件。空间场景摘要可标识缓存，不设下载摘要门槛；资源写回及释放统一由 resourcecache 管理，不改写已安装资源 APK。Stage 退出通知来源解除当前场景缓存保护。

`src/environmentDemo/`是独立 Debug 环境诊断源集，允许以最小 Application 直接注册默认 Volumetric WindowContainer 及环境 Stage、加载场景和 GPU 模型；按其[约定](../../../SpatialStudio/app/src/environmentDemo/AGENTS.md)隔离，不作为产品容器或 Guest 实现。

## 调试入口

Debug 管理页导航仅在自身 Compose View 上绑定可保存导航器的弱引用与设置选页回调，按绑定所有权清理；shell 入口选择正式页面后继续以真实触摸/按键测试设置。Release 同名绑定为空实现，不含 Debug 资源 ID 或入口；不得用静态单例保存 UI 导航。

Host/Linux 渲染对照及其 Debug/Release 组合根、固定 Guest 启动命令和资产已退役，不重新注册目录/桌面入口。手势调试入口由窗口模块手势控制页承载，部署仍为--no-launch，运行由用户手测。
