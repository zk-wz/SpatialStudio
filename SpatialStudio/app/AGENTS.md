# :app（app-shell）模块约定

制品策略：应用分发不签名、不验签；应用完整下载归档及其分卷使用服务随直链提供的SHA-256，下载完成或缓存复用后、解包前比较，不匹配则停止，不验证内部成员或已安装文件。通用/Wine补丁仍对照APK固定摘要；rootfs、字体、空间场景和内置组件不设摘要门槛。旧GitCode应用不重制、不重传，保留旧签名文件但不验证。Android APK签名及格式、路径、大小、依赖和版本检查保持。

## 责任

- WorkspaceStageStyle在目录就绪后统一打开Progressive100、范围0～100；入口只预约透视Portal，保存场景在Full内透视下异步准备。返回透视时自动恢复系统当前沉浸度100%仍是未实现的I09；default=100只定义打开时的初值，不能以本地状态或重建Stage冒充原地写入。[6.1.9调查记录](../../docs/research/full-stage-environment-mode.md)不等于当前SDK版本。两个入口共用同一路径，原返回/关闭确认与窗口销毁事务保持。

- SpatialEnvironmentController 在 Application 作用域持有 APK 固定场景目录、下载大小、共享缓存及选择记忆；通过 SpatialWindowHostProvider 交付文件。空间场景摘要可标识缓存，不设下载摘要门槛；资源写回及释放统一由 resourcecache 管理，不改写已安装资源 APK。Stage 退出通知来源解除当前场景缓存保护。
主窗口 Compose UI（Shared 管理页：首页、应用中心、窗口管理、设置。Full 独立应用中心与环境、设置同级；小组件及空间物体可从 Full 导航球右侧第二页或环境窗目录放置，已存便签从便签本左侧历史召回，不在 Shared 注册对应入口、模型窗、附属面或纸窗。移除 Shared 专属状态不重置 Full 使用的业务数据或偏好；设置包含语言、界面大小、首次引导、输入、本机文件访问和版本信息），
既有 Linux 运行时服务仍由内部服务调用；商店事务与启动走 `StoreController` + `appScope`，
目录快照来自 `CatalogStore.store`；图标优先消费 APK 固定 512px drawable，本地未知应用的 desktop Icon 由 catalog 有界查找、`StoreIconDecoder` 异步解码 JXL/PNG）、
`DefaultWindowContainer`入口由`mainApp`呈现ManagementPage；组合根AppGraph由
SpatialApplication创建。运行环境与GUI启动继续经过既有compositor、provisioner、launcher；
不因页面导航重复PRoot或取消后台任务。媒体和基准后端只供内部验证入口使用。

- Shared 首页的立体造型由首页生命周期持有，不另注册窗口。原生 `SpatialView` 只用管理主窗原有的 Activity 上下文；管理 UI 的本地化上下文仅服务二维内容，不能传给场景构造。首页业务操作沿用目录、窗口登记与 `StoreController`。

## 不得承担
- 不得直接调 `SpatialContainerManager`/容器 DSL（只经 `SpatialWindowHost`）；不得解析 .desktop、执行 shell（目录解析在 `:app-catalog`）；主线程零磁盘/网络 I/O。
- `src/environmentDemo/`是独立Debug环境诊断源集，允许以最小Application直接注册默认Volumetric WindowContainer及环境Stage、加载场景和GPU模型；按其[约定](src/environmentDemo/AGENTS.md)隔离，不作为产品容器或Guest实现。
- **禁止静态单例**（`RootfsManager.current` 等已移除）：一切经 AppGraph 注入，Activity/receiver 经 `SpatialApplication` 取图。

## 约定

- 场景选择、清除与换景保持同一个Stage，不再调用重建协调器或管理Activity交接。窗口层以实验性Portal PASSTHROUGH提供真实背景，并只渐变环境父节点；主Manifest声明所需实验开关，Android Release与商店上架不因Debug交付获得验证。来源负责文件、校验、缓存及成功选择记忆，不管理Entity或替窗口层发沉浸度设值，详见[场景过渡](../../docs/research/full-stage-environment-mode.md)。

- 管理页所有滚动内容区共用窗口层workspaceScrollMotion；连续滚轮合并缓动、反向丢弃旧余量、按下中断，位置滑块继续跟随真实ScrollState。触摸拖动及惯性沿用Compose，长任务仍归Application。

- WorkspaceModeButton的切换任务继续由Application appScope持有，但必须显式使用Dispatchers.Main.immediate，确保导航、窗口销毁及finally中的环境预约清理均在Main；不能继承appScope默认IO执行SDK Entity检查或销毁。文件校验、下载和Bundle预载仍由各自IO实现负责，不改成页面作用域。
- 全工程唯一 `System.loadLibrary("spatial_native")` 位点（`NativeBridge`）；
  `RuntimeProbeReceiver` / `RuntimeProbeService` 均位于 **debug 源集**。异步 runtime/进程
  probe 用显式 Service，不依赖 PICO OS 可能延迟的 manifest broadcast。
  Debug 媒体 open/control/capture/recreate/resize/close 同样只走该 Service；
  `DevProbeReceiver` 不再承载媒体控制。
- 完整 smoke 的 READBACK/CLOSE_WINDOW/SET_MAX_WINDOWS/INPUT_INJECT/GPU_PROVISION 也走显式 RuntimeProbeService；window 调用在主线程，广播返回不证明交付。OS6.2 dumpsys 已见 mBroadcastConsumerDeferApply 延迟这些广播，不能靠延长固定等待补偿。
- Debug `DeviceDebugProvider` 只允许 root/ADB shell 调用，用于列出当前进程内仍持有有效
  Surface 的 Linux 窗口、触发一次 PixelCopy，以及在截图已确认坐标后按精确
  `windowId` 注入单次点击；release 物理不存在，不得扩展为产品 IPC。
- Debug `ime_connection_test` 在未挂载的统一 LinuxImeView 上验证真实 Android Editable/
  组合区、选区、旧连接隔离和密码标志；只输出检查名称/布尔值，不驱动用户窗口或记录正文。
  该结果不证明 PicoIME 候选 UI 的头显可见性。
- UI 状态源：`rootfsManager.snapshot` 单快照 + registry/supervisor StateFlow。
- **UI 长任务必须走 `graph.appScope`，禁止 `rememberCoroutineScope()`**（页面
  离开组合即取消——release 验收实测中断 GPU provision："rememberCoroutineScope
  left the composition"）。诊断导出同样由 Application 级工具任务持有。
- Vim、GCC、SSH、Make 等终端命令由 rootfs/guest-base 提供，用户在终端自行管理，不作为应用中心的下载或仅包管理条目；不为其编写专门展示、分类、图标或禁用打开规则。未被官方供给收录的有效本地 desktop 入口统一归「其他应用」，由实际 desktop 解析启动，不借用同包其它入口的分类或审核。「全部」汇总应用中心官方可下载入口及平台内置应用；具体分类依据精确 desktopId 和真实包身份。平台内置终端归开发，并列于「全部」末尾；Shared 首页无固定终端入口。未被供给收录的本地应用只出现在「其他应用」，不参与全部或官方分类；来源不由名称、安装方式或是否预装推断，目录离线时保持 APK 收录身份。
- imv与普通图形应用一致，已安装且入口有效时允许中心“打开”，未安装时提供安装操作；卡片和详情一致，文件关联启动独立，不把文件选择对话框列为独立文件管理器。
- 管理页的标签、应用分类、查询与详情导航使用 `rememberSaveable`；Activity 重建不得把用户
  上下文静默重置，事务状态仍以 Application 级 `StoreController.tx` 为唯一来源。
- 管理主面板默认880×600dp，最小780×480dp、最大1920×1080dp，默认容器使用ContentSize并在其内容根节点声明windowConstraints；Full 独立应用中心在相同逻辑布局上用缩小后的物理尺寸与正文密度（默认2/3）；应用中心两列至五列，标题右侧“已安装”、固定240dp搜索框及刷新整体靠右，剩余空白放在标题后，不拉伸搜索框。
- 应用中心搜索框左侧“已安装”使用标准Switch，与当前分类/搜索叠加并按真实installed字段过滤；状态由Application级StoreController仅在内存保存，切页与Activity重建保留，新Application默认关闭，不写偏好或SavedState。功能→眼手控制的防误触、拖动滚动均为实际模式Switch，默认关闭，与Full专属注视光标均以浅灰细线圆圈i打开简短说明；防误触持久保存，拖动滚动由SettingsRepository保持进程内状态，每次冷启动关闭。
- `StoreTransactions` 持有异步事务状态并按本次 requestToken 忽略迟到回调；安装与卸载成功
  准备后直接提交，不提供二次确认；包/窗口保护与服务事务所有权不得绕过。提交前取消必须
  通知服务，解析期取消保留所有权到计划返回。计划准备完成后先下载实际所需的标准包，下载取消
  由下载任务退出后释放计划；释放失败保留计划供重试。只有通过下载/校验后才标记提交，
  标记与取消请求原子竞争。commit 取消回执不替代最终终态；成功后
  列表更新失败单列 Completed+reindexFailed，只重试恢复/索引，不得重发 commit。
- 包事务7002进入StoreTransactions持有的锁修复确认，只有用户确认才调用固定repair_lock；进行中阻止重复操作，成功仅报告释放并交用户重新执行原操作，不自动重发commit。取消不改锁，失败保留重试，后端仍保护实际占用及7006恢复态。
- 未知提交保留原 tx，RecoveryRequired 的检查只读 get_tx，不启动/重启 service；只有
  匹配原 tx 的非 busy 明确终态可收敛。无原 tx、异 tx、仍 busy 或修复态继续阻止新 plan。
- manifest 必须含 `android.permission.INTERNET`（无它 guest socket 被 paranoid networking 拒绝——device-validation-early.md）。
- 本机文件管理声明 MANAGE_EXTERNAL_STORAGE，设置“本机文件访问”复用 Application 级 FileAccessController；系统授权及每次 Activity 恢复重新查询，不持久化授权布尔值，不自动重启/停止会话。PRoot 固定入口由 runtime-supervisor 提供，具体约定见 storage/AGENTS.md。
- 普通用户终端/GUI 应用只能走 `GuestAppLauncher.launchTerminal/launchApp`；共享音频前置条件
  由 launcher 统一保证，app/debug 调用方不得自行启动音频服务。root 命令与命名明确的
  diagnostic probe 入口不属于用户应用。

## 测试
`:app:testDebugUnitTest` + `scripts/` 真机链路（smoke/recovery/bench）。

- Debug `app_center_update`只更新精确匹配的已安装官方入口，经过StoreController原有单应用签名供给、计划、提交及恢复流程，不执行全系统升级；`app_center_install`对已安装入口明确报错，不能无事务等待终态。两者不证明应用功能通过，也不作为Release IPC。

- StoreController 打开卡片时在 IO dispatcher 经 CatalogStore 重新解析已安装入口，
  失效/不可用显示错误；不得用 appId OR desktopId 首项匹配或执行未安装发现项。
- 首页最近文件统一经 StoreController.openGuestPath 调用 GIO 默认应用解析，遵循现有 MIME 与标准 desktop 配置；不按扩展名写死应用，不以浏览器回退替代类型识别或打开失败。文件和应用卡片共用按内容测量的单行布局，遵循[Shared 首页设计](../../docs/design/SPATIAL-DESKTOP.md#20-shared-space-入口与首页)。

- 运行中列表经 runningWindowItems 展示类型化来源与 OPENING/OPEN/CLOSING，只有
  OPEN 可点关闭；Host 媒体不匹配 pacman 应用名称或计入 Linux 卡片运行数。列表按
  WindowId 使用 LazyColumn，重复 appId 不取首项冒认名称；不把列表资格当布局迁移能力。

- 管理页由组合持有 ManagementNavigator；首页为新建默认页，四个标签明确分开。
  AppCenter只呈现搜索、分类与应用卡片，详情由管理页承载；切页清详情，返回详情只回应用列表；安装状态变化按desktopId更新详情，不退出页面。
  离线卸载后保留APK固定条目、文案与安装动作，不保留已失效的启动/卸载资格。
  Saver v3仅保存标签与详情desktopId，不存目录/事务，不使用全局单例。

- StoreController.open 返回每次独立的 Deferred<StoreLaunchResult>，准备失败与命令结果
  分开；最新点击独占启动提示，不覆盖包事务状态。TimedOut 不证明 Started/存活，
  正常退出不证明窗口或单实例复用；调用方取消等待不能声称已取消 guest 进程。
  L0 终端不依赖 keyring 成功或 GPU 供给，GUI 在 keyring/GPU 失败时明确停止。
  同一 desktopId 在提交时同步占用启动资格；发现、已安装与详情共享 startingApps，
  完成、失败或取消后恢复按钮，收起提示或切页不解除占用。不同入口可以独立启动。

- SettingsRepository 为 Application 级注入服务；SettingsPage 呈现语言、界面大小、首次引导、输入、本机文件访问
  和版本信息。文字大小默认为“中”，文件访问状态来自 `FileAccessController`，不能以本地
  保存的授权布尔值代替系统状态。Linux 环境、诊断、基准和恢复仍由内部服务维护，不作为
  管理页设置入口。
- 设置与应用中心共用 ManagementNavigationPanel 和窗外左侧 Augment，导航宽 130dp、按内容取高度。Full 设置及应用中心是普通 Host 窗口，使用环境窗共用材质，左侧附件沿同一锚点定位并绑定其生命周期。应用中心复用 Shared 的列表、详情和事务反馈；Full 详情与环境子页共用横向翻页，所属窗口返回先回列表，首页不保留应用中心标签。左附件测量使用有限视口，滚动由 SideNavigation 持有。设置复用通用、引导、功能、输入、文件、关于六类和同一 SettingsRepository。Full 首页标签栏提供尚未迁移的栏目。通用合并语言和文字大小，正文保留分组和短距淡入、滑动。文字大小三档各占一行；实际字号修改成功后才显示下方的重启按钮和说明，成功重启后隐藏。Android 原生设置置于「系统设置」分组下。固定中文页面、分组、导航及弹窗标题最多四字，应用名称保留完整身份。

- Linux界面大小在既有设置提供大150%/中125%/小100%，linux.fontSize存储键和旧值兼容保留；公共launcher消费快照及子进程继承。Debug font_settings操作同一Repository，非Release IPC。统一Wayland呈现整体缩放并按应用管理中心默认主窗口参考首窗限幅；头显/工具包验收以实际证据为准，不用设置值冒称像素已通过。

- 管理页不提供独立下载更新标签；目录 OTA 由 Shared 和 Full 的应用中心列表顶部「检查更新」进入，按[目录更新设计](../../docs/design/APP-CENTER-OTA.md)处理检查、冷却和确认，不启动系统升级事务。
  应用中心左侧提供搜索、全部、办公、图像、影音、工具、社交、开发分类；全部按清单顺序展示所有
  软件，首次默认全部。每个入口必须至少归属一个具体分类，全部不计入归属；未知入口归工具，社交位于开发上方。分类条目为带主题矢量图标的透明圆角行；仅选中项显示浅色底和
  深色文字/图标，以选中语义表达状态，不使用前缀箭头。窗口管理仍直接消费窗口注册表并提供显示、正常关闭和强制退出；操作间保留12dp间距。
- 会话管理在 FAILED 提供停止清理，在 STOPPING 提供停止重试；只有 supervisor 观察到
  退出才显示 STOPPED。内部停止操作通过 StoreController.sessionStop 的 Application 确认流程：
  StoreTransactions 在同一准入锁下互斥 plan/重索引与停止；事务准备/下载中、结果未知及尚未
  返回的 commit/cancel/query 都拒绝停止，忙时不排队。monitor 不跨挂起或 I/O。
  supervisor 已保护供给操作、供给命令及会话启动/命令登记；此入口确认后复查 registry 的 Linux 窗口；
  原生窗口现由停止许可保护，仍待真实保存交互证据，不把包事务保护等同于安全重装。

- 首次启动检查rootfs状态，确认ABSENT后，未授权时点击欢迎页的开始按钮打开系统本机文件访问授权页，返回后横向翻页至“创建用户”，已授权时直接进入，确认用户名及两次密码后经RuntimeTools.rootfsInstall单飞下载校验并初始化；有效环境的引导重播跳过创建用户页；传输与本地安装在IO调度，不因切页丢结果。有效环境直接复用，异常或中断环境不自动覆盖。真正互斥由RootfsManager使用权负责，UI禁用不替代后端检查。已有环境不提供重装按钮，内部重装仍须显式确认并协调事务及窗口；完整准备成功才刷新应用目录并报告就绪，rootfs解包成功不能代替补丁链完成。

- 会话管理观察 supervisor.maintenanceState，区分宿主操作、包环境供给、待确认命令
  和停止资格；只读检查走 RuntimeTools.sessionInspection。反馈明确标为上次检查，
  进程退出只解除已证远端保护，后续清理与供给仍由用户显式发起，不宣称安装成功。

- 商店点击提交时同步取得 supervisor 运行时使用权，覆盖排队→目录重解析→会话/供给
  →最终 launch；StoreLaunches 的完成回调释放，执行前取消也不得泄漏。
  内置终端作为应用中心开发分类的一项，走同一准备链与Application启动反馈。
  维护拒绝独立反馈，不排队重放。终端后的后台 GPU 供给也在使用权内检查 RUNNING，
  不为延迟任务重新启动已停止会话；现有窗口生命周期/正常关闭 Gate 仍独立。

- 运行中列表按类型化 contentSource 分流：Linux 的“请求关闭”经 compositorHost 发送正常关闭意图，不能预先销毁容器或标为已关闭；Host 媒体沿用容器关闭。运行列表提供“显示窗口”和有影响确认的“强制退出”，说明整个实例及其它窗口、未保存内容会受影响；不能把正常关闭默认为强退。Debug Service 的 COMPOSITOR_START / REQUEST_APPLICATION_CLOSE / FORCE_STOP_APPLICATION / LOSE_WINDOW_CONTAINER 与键注入只用于受控验证，Release 物理不存在；实际 Office/Mousepad 保存、共享实例及头显系统叉号仍需独立证据。

- 会话停止先展示影响确认；有 Linux 窗口只允许批量请求正常 close，窗口消失不自动停止。再次确认仍由 supervisor 在停止准入与 gate 内复查 registry；Host 媒体不计入 Linux 会话窗口。registry 不能证明尚未发布的原生窗口或未保存内容，完整协调 Gate 仍独立。

- 停止维护准入内先取得 compositor 原生空窗口许可，再检查 Host registry。有角色保留确认，未知拒绝并要求重新确认；不能仅由 Host 无窗口授权停止。Debug provider observe-windows 仅输出观察与登记计数，不控制生命周期、不导出正文。

- 产品停止入口在 supervisor 准入内同步保存 compositor stop token，再通过同一窗口 Handler 复查 Host；finally 由 supervisor 调 finish，并保持商店/运行时维护互斥到恢复或清理结束。Debug provider 的 begin/finish-session-stop 只实验许可；confirm-session-stop 走生产确认流程，不代表真实 ARM 退出 Gate。

- Debug request-session-stop 仅进入生产确认态，不执行 stop；用于在无法运行 ARM 会话的模拟器核验实际确认/取消 UI。该入口的空会话证据不得替代运行中应用保存或 PRoot 退出 Gate。

- Debug 本地来源由 validated TOML 生成 assets，仅放行回环 HTTP；Release 不含测试来源/候选安装。StoreController 把签名目录转换为纯目录模型，下载与事务由 Application scope 持有；卸载不依赖服务在线，运行中应用先关闭窗口。Debug Provider 的 app_center_* 仅驱动这些实际入口，不另写测试包事务。

- Debug直链测试的CA/XML资源由公开本地证书生成，只信任配置的精确HTTPS下载域；Release不合并该资源或testing配置。安装包从签名artifact HTTPS链接直接下载，目录服务不代理。
- Debug app_center_* 可显式选择 APK candidate-apps.json 中的应用入口，仍调用实际 StoreController；分类/许可证来自本地策略，summary、description、version和usageInstructions与实际目录快照一起输出供设备核对。
- 管理页统一消费ManagementStyle的半透明中性卡片、浅色操作按钮和一致字体；
  顶部为透明文字标签，全部黑色加粗、选中细下划线；侧栏仍为透明行及浅色选中背景。所有管理页的可滚动内容、侧栏、网格/运行列表和顶部横向导航统一使用ManagementScrollbar：4dp圆角滑块，随位置变化，停止后淡出，不溢出时隐藏，不捕获输入。
  应用列表顶部不展示目录服务状态文案；安装资格继续由目录快照决定。
  侧栏选中项用浅底深色，无箭头前缀。详情左侧独立圆形返回栏，右侧顶行图标与等高的
  名称/summary/分类标签、右端主操作；正文顺序为简介、非空说明、含版本的详细信息、卸载。
  卡片仅显示简短功能简介与操作状态，不拼验证提醒；usageInstructions空白时标题和正文均隐藏。文本由AppCenterServer各款app.json的display生成，管理员手工文案随APK更新。

- 应用中心按配方生成的 desktopId 和 drawable 绑定加载 APK 图标；网格按视口懒组合，图标按显示像素分档后台解码并共用缓存，Full卡片只用真实点击及自绘反馈；SVG 来源、校验与许可随 assets/store-icons 分发，Fit 保持比例，未知应用用通用图形。Debug open_twice 仅核验实际启动占用/重复拒绝/终态释放，不代表窗口出图。

- 下载应用安装目标由 APK 固定注册表给出主包与共享入口包；共享入口包受卸载保护，应用删除不删除全局 NoDisplay 规则。

- Debug icon_audit 核验完整 installedItems、实际资源解码/绘制与本地图标消费；不得仅用资源文件存在或少数隐藏 ID 当完整列表已验证。未知本地入口不套用APK供给图标，使用实际desktop图标。

- WindowNameController 在 IO 合并当前 Wayland peer、目录及显式启动名称；只读已知 peer 的 /proc stat/exe 并校验 starttime，不扫描进程树、只对受管PRoot loader读到argv[0]首个NUL，不读后续参数/环境。迟到识别以 windowId/app_id/title/pid 校验，关闭后不得复活；运行列表与系统 Task 消费同一显示名。

- 文字大小页面的重启操作由ApplicationRestartWorkflow持有单飞/确认令牌；取消或旧确认无副作用。SettingsRepository同步占用保存资格，重启等待保存成功。确认“已全部保存”后，在包/运行时维护互斥中暂停原生派发并允许结束有窗口的旧会话，观察实际退出后清理compositor及全部Linux/Host媒体容器，再重新建立主窗口；忙/未知/失败不得自动重放。普通停止及正常窗口关闭仍遵守原有空窗口/保存交互契约。

- Debug clipboard_contract只验证统一文字剪贴板的真实ClipData入口，输出固定断言及当前类型/inline长度；禁止读取URI内容、导出正文或修改用户系统剪贴板。Release物理不存在。

- 事件反馈位于窗口底部单行覆盖层。普通启动结果显示3.5秒，应用专属启动提示显示5秒，首页和应用中心从点击计时，文件打开从解析出处理器计时，包事务终态显示4.5秒。安装和卸载单击执行，取消及恢复操作保留可达。展示计时与后台任务独立，旧请求的计时只清理自己的提示。

- 窗口管理显示经StoreController.showWindow转入window-host；请求拒绝使用底部自动收起反馈。
  反馈与启动任务共享最新request令牌，但不释放启动占用或事务所有权；迟到启动结果不能覆盖新反馈。
  Debug show-window只调用同一产品入口，返回原窗口/tag/generation/peer是否保留及Android窗口焦点；不证明头显空间位置。

- 管理页显示语言通过Android资源与设置快照选择：所有zh地区/脚本默认中文，其余默认英文；显式选择持久保留，可恢复跟随系统。只在管理页提供本地化Context，不改变Application/系统Locale及Linux进程语言。固定状态消息在显示时解析资源，外部错误详情与用户窗口标题原样保留。
- 高级页作为 Shared/Full「设置 → 关于 → 高级」的同窗子页，仅提供架构、编号能力/限制、Guest root操作与联系说明，中英文资源统一维护；邮箱和仓库地址未确定时显示占位文字，不生成虚假链接。页面可滚动，不启动会话、不执行命令或改变用户身份。

- Shared键盘保存linux.keyboardMode，缺省隐藏；隐藏模式保留应用内部输入连接与光标锚点。Application经SpatialWindowHostProvider发布已加载偏好，现有窗口即时消费，新建/重建窗口先等加载；不修改系统输入法或全局键盘设置。Debug keyboard_settings输出偏好和窗口模式/编辑焦点，不输出输入正文或候选内容。

- isolatedProcess图像服务在Application初始化入口提前返回，只加载原生库，不访问私有日志或初始化AppGraph、PRoot和PICO。app只注入解析与封印验证；传输及生命周期归image-decoder。DebugImageDecodeService及无窗口Gate只在debug源集；共享供给和实际保护通过前保持原Glycin启动。

- app组合根延迟持有HostCodecBroker，GuestAppLauncher注入实际codec环境；STOPPING/STOPPED/FAILED时关闭所有codec连接，隔离图像进程不初始化服务。协议、硬件codec、YUV plane和线程预算归codec-bridge，app不以日志回执冒充解码或视频出图。

应用中心浏览和搜索离线使用本地生效目录及本地入口，首次可用 APK 自带目录；显式检查 OTA 时核对响应正文摘要，有变化且用户确认才替换。目录检查与安装供给、包事务分别处理。下载应用沿既有来源、归档摘要和事务合同执行；网络不可达、目标不存在及 JSON/归档解析失败分别报告，不因安装失败移除卡片。目录显示版本不作安装准入，新增校验必须先取得用户明确确认。

- 设置的“输入”沿用KEYBOARD导航身份，包含软键盘及触控板滚动速度；减慢/加快每次10%、范围10%～200%，默认/恢复100%。状态来自SettingsRepository，写入成功立即用于所有Linux窗口，不要求重启；保存中、只读及边界禁用相应按钮。中英文资源一起维护。

- Debug syscall_cost/syscall_cost_ptrace只执行固定、有界的只读微基准，用于相同UID/SELinux/调度上下文下比较原生、PRoot与最小追踪机制；无任意命令/路径参数。探针自身限制CPU范围，禁止修改宿主/产品会话，固定30秒结束，无默认监听；结果不代表应用响应已修复。

首次初始化Gate通过Debug专用`initializationGate`构建属性增加独立安装后缀和明确标签，Linux资产及生产初始化流程相同；Release变体禁止该模式。Debug的environment_initialization_start只允许ABSENT且工作流IDLE的空环境，拒绝替换已有树；不得为通过测试在Gate分支预置软件、默认关联或启动脚本。

- Debug session_recovery_probe仅供shell验证启动恢复幂等性：调用现有恢复入口并返回状态与Guest数量，不接受任意命令，不记录参数或正文；不得清理当前会话socket或重建进程，Release不含该入口。

Debug的media_ui_path_input仅对精确播放器WindowId/rootId中已聚焦、IME_ACTION_GO的路径编辑器操作真实InputConnection；输入有界且不输出正文，可选择提交编辑动作或保留给可见前往按钮点击，不修改目录状态、不承担产品路径解析或绕过来源校验。

- Application组合GuestImeSession与ChineseInputController，按已加载输入法/键盘/候选大小偏好统一配置；侧车真实提交直接送Native，避免重新进入ASCII过滤。输入法设置默认PICO系统、具名内置引擎或英文直通，full与system互斥在SettingsRepository原子执行，UI不修改系统IME。Debug固定拼音/切换/选词用例只操作明确的自有目标窗，状态输出限数量/几何/布尔值，不采集输入正文。

- 主管理窗口的正文统一使用ManagementTypography.Body与ManagementBody（16sp/24sp行高、ManagementCaption灰色）；页面最高级标题为32sp/40sp行高、纯黑加粗，四个主模块共用同一固定56dp高度的标题栏与24dp左边距，首页也显示页面标题，高级子页复用同一标题和返回按钮，不重复标题；分组标题24sp/32sp，小标题18sp/26sp，由公共组件承担；高级页的运行架构、主要能力、主要限制、Guest root与联系分组均使用与设置子页相同的分组标题组件。按钮/导航标签保留组件自身选中和禁用颜色，不从正文继承固定色。输入页分为键盘、输入法、触控板；候选大小和Ctrl＋空格Tips仅内置输入法显示，候选与滚动速度共用减小/数值/增大/恢复默认的点击控件，不附重复说明。保存成功无常驻消息，实际文字大小变更通过无重放事件显示一次短暂重启提示，失败保留错误反馈。

- Debug管理页导航仅在自身Compose View上绑定可保存导航器的弱引用与设置选页回调，按绑定所有权清理；shell入口选择正式页面后继续以真实触摸/按键测试设置。Release同名绑定为空实现，不含Debug资源ID或入口；不得用静态单例保存UI导航。

文件管理调试仅放debug源集，按稳定WindowId及当前原生根选择指针、输入和几何取证；file_browser_quick_access仅按精确路径调用正式设置事务，用于自有夹具清理或已授权恢复，不按共享快捷列表的位置删除或回滚整份偏好，不读取文件正文，不纳入只读smoke默认调用。

应用中心只提供固定包服务的普通卸载，不实现清除应用数据、重置或卸载后额外删除HOME目录；已取消的数据清理策略不得重新进入配方、生成配置、产品UI或Debug操作入口。

## 下载型初始化与补丁编排

组合根注入Host下载器和本地安装器，使用APK固定的rootfs国内镜像及所选补丁成品清单；不将网络或Android API放入纯JVM模块。有效rootfs直接复用，未安装时依次尝试镜像并完整校验后安装；版本文件异常不触发重装。

RemoteEnvironment及SpatialEnvironmentController共用AppGraph注入的ResourceCacheController，Debug与Release均可读写本机文件访问授权覆盖的统一公共目录；查私有及共享缓存，Debug可选读取无代码预置资源包，未命中才走正常固定HTTPS下载。所有输入完整核验后使用及写回；写回失败保留已下载成品。设置文件页仅在授权后显示下载资源缓存开关、合计占用和确认清理，维护拒绝本机传输/安装并保护当前场景；不删除Linux树、HOME或凭据。目录复用本机文件访问授权，cache.sharedEnabled控制自动迁移与副本清理，禁止ADB补授权；Release不读取Debug预置APK，仍保持安装前的环境更新确认。边界见[资源缓存约定](src/main/java/com/zkwz/spatialstudio/resourcecache/AGENTS.md)。

首次rootfs传输期间不下载补丁，本地解包复制时开始预取，前一包安装可与后续包下载重叠；Guest安装始终串行。UI分别观察当前安装与后台下载状态，到达尚未下载完的补丁显示字节及卷数进度，完成各卷/整体校验和组装后才执行，不伪造百分比或重复任务。版本执行及取消规则见[补丁制作与APK构建](../../docs/guides/PATCH-AND-APK-BUILD.md)。

- ManagementTabBar在Full Stage通过WorkspaceTabBar使用固定画布的原生参数替代，选中图标/文字遵循组件前景，不能继承管理正文的固定深色字覆盖选中浅色字。应用中心/设置侧栏共享managementNavigationHover，Shared保留原SDK声明，Full采用实际命中区域驱动的可录制反馈；页面切换不得主动销毁导航面板。

- Full管理页分类/设置菜单、搜索框及管理按钮通过workspaceComponentColors和内置控件colors接口取得可用于离屏的SDK二维值，不修改全局PicoTheme；workspaceControlFeedback仅在模型栅格中增加可录制动效，Shared保持原控件路径。

- 下载资源缓存整块仅在本机文件访问已授权后出现；保留“资源缓存”分组标题和一句“保留已下载资源，避免重复下载。”，下方为“下载资源缓存”开关、合计占用与“清理缓存”。不展示缓存过程进度/状态、目录、包名、共享/迁移或调试预置信息；失败反馈使用短句，不把简洁解释为删除功能标题和用途。

- Host/Linux渲染对照及其Debug/Release组合根、固定Guest启动命令和资产已退役，不重新注册目录/桌面入口。手势调试入口由窗口模块手势控制页承载，部署仍为--no-launch，运行由用户手测。

应用中心失败按阶段提供重试、重连、重新计划、重下载、重试收尾与刷新列表，不统一弹修复。提交前7001可重新准备，未知提交只查原tx；7007已安装收尾失败只调用原tx收尾RPC，7009显示冲突而非空间。重下载前明确确认只清本次失败下载及其私有分卷；失败及收尾/刷新警告持久到处理或关闭，普通成功/取消沿原计时。Completed+reindexFailed的刷新按钮不能放在inFlight条件内；退出/重试继续按request所有权处理，不删除用户数据或重建数据库。
