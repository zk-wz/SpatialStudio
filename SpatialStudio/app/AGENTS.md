# :app（app-shell）模块约定

## 责任
主窗口 Compose UI（应用中心：左侧发现/已安装/运行中/下载与更新，设置打开
既有 Linux 运行时+诊断；商店事务与启动走 `StoreController` + `appScope`，
目录快照来自 `CatalogStore.store`；图标优先消费 APK 固定 512px drawable，本地未知应用的 desktop Icon 由 catalog 有界查找、`StoreIconDecoder` 异步解码 JXL/PNG）、
**Linux 运行时页**：rootfs/会话/可反复开终端——每次新 launchId；首次点击懒启动
compositorHost.start() → ensureProvisioned()（离线 foot）→ launchTerminal()，
随后幂等重试 ensureGpuProvisioned()；catalog GUI 应用必须先
ensureGpuProvisioned() 成功再 launch，禁止与 `/opt/spatial-gpu` 供给竞态）、
`DefaultWindowContainer` 入口（`mainApp`）、组合根 `AppGraph`（`SpatialApplication.onCreate` 构建，
实现 `SpatialWindowHostProvider`；注入 compositorHost 的 `launchLookup` = supervisor.guests 按 pid 查询、
`appScope` = app 生命周期 scope 供 UI 长任务；`catalog` / `packageClient`）。
Linux 运行时页还提供性能基线部署按钮；仅调用 `:benchmark-kit` 复制资产并显示
guest 命令，不从 UI 执行 pacman 或测试。视频区只通过 `:media-bridge` 在后台扫描
Linux home，再经 `SpatialWindowHost.openMediaPlayer` 打开宿主硬解 PICO 窗口；app
不解析媒体、不搬运未压缩帧。

## 不得承担
- 不得直接调 `SpatialContainerManager`/容器 DSL（只经 `SpatialWindowHost`）；不得解析 .desktop、执行 shell（目录解析在 `:app-catalog`）；主线程零磁盘/网络 I/O。
- **禁止静态单例**（`RootfsManager.current` 等已移除）：一切经 AppGraph 注入，Activity/receiver 经 `SpatialApplication` 取图。

## 约定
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
- 应用中心的页签、筛选、查询与详情导航使用 `rememberSaveable`；Activity 重建不得把用户
  上下文静默重置，事务状态仍以 Application 级 `StoreController.tx` 为唯一来源。
- `StoreTransactions` 持有异步事务状态并按本次 requestToken 忽略迟到回调；确认前取消必须
  通知服务，解析期取消保留所有权到计划返回。commit 取消回执不替代最终终态；成功后
  列表更新失败单列 Completed+reindexFailed，只重试恢复/索引，不得重发 commit。
- 未知提交保留原 tx，RecoveryRequired 的检查只读 get_tx，不启动/重启 service；只有
  匹配原 tx 的非 busy 明确终态可收敛。无原 tx、异 tx、仍 busy 或修复态继续阻止新 plan。
- 事务确认页只能接收完整 PkgPlan；提供全部新增/升级/删除包名与版本的可滚动清单，
  使用 LazyColumn 按需渲染，不以截断清单代替大计划确认。
- manifest 必须含 `android.permission.INTERNET`（无它 guest socket 被 paranoid networking 拒绝——device-validation-early.md）。
- 普通用户终端/GUI 应用只能走 `GuestAppLauncher.launchTerminal/launchApp`；共享音频前置条件
  由 launcher 统一保证，app/debug 调用方不得自行启动 PulseAudio。root 命令与命名明确的
  diagnostic probe 入口不属于用户应用。

## 测试
`:app:testDebugUnitTest` + `scripts/` 真机链路（smoke/recovery/bench）。

- StoreController 打开卡片时在 IO dispatcher 经 CatalogStore 重新解析已安装入口，
  失效/不可用显示错误；不得用 appId OR desktopId 首项匹配或执行未安装发现项。

- 运行中列表经 runningWindowItems 展示类型化来源与 OPENING/OPEN/CLOSING，只有
  OPEN 可点关闭；Host 媒体不匹配 pacman 应用名称或计入 Linux 卡片运行数。列表按
  WindowId 使用 LazyColumn，重复 appId 不取首项冒认名称；不把列表资格当布局迁移能力。

- 应用中心导航由组合拥有的 AppCenterNavigator 统一处理，AppCenter 接受同一实例供
  外层 UI 复用；不得放进全局单例或代替 StoreController。设置保留原页签/详情，显式
  返回恢复原路由；切页清详情并退出设置。Saver v1 只存页签/ID/设置标志，不存目录或事务。

- StoreController.open 返回每次独立的 Deferred<StoreLaunchResult>，准备失败与命令结果
  分开；最新点击独占可收起的启动提示，不覆盖包事务状态。TimedOut 不证明 Started/存活，
  正常退出不证明窗口或单实例复用；调用方取消等待不能声称已取消 guest 进程。
  L0 终端不依赖 keyring 成功或 GPU 供给，GUI 在 keyring/GPU 失败时明确停止。
  同一 desktopId 在提交时同步占用启动资格；发现、已安装与详情共享 startingApps，
  完成、失败或取消后恢复按钮，收起提示或切页不解除占用。不同入口可以独立启动。

- SettingsRepository 为 Application 级注入服务，schema v1 偏好只影响下次新建应用中心
  的启动页/发现默认分类；已恢复导航和筛选优先。首次加载在 IO 完成后再创建页面初值，
  不以 rememberSaveable 替代持久化。SettingsPage 保留 Linux 环境与工具入口，未开放
  无真实消费者的工作区设置。详细存储约定见 settings/AGENTS.md。

- 设置按 SettingsTarget 导航/搜索，只索引实际消费者；更新跳转到同一 StoreController
  事务页，媒体跳转到同一视频页（已安装页也可达）。搜索只查静态名称/说明，不查日志或用户文件。
- RuntimeTools 持有扫描、基准部署、诊断导出的单飞状态与结果；分类切换/关闭设置不清任务，
  应用进程重建不自动重跑。实际扫描/部署/导出仍使用原服务，不新增渲染或包事务后端。

- 会话管理在 FAILED 提供停止清理，在 STOPPING 提供停止重试；只有 supervisor 观察到
  退出才显示 STOPPED。设置页停止通过 StoreController.sessionStop 的 Application 确认流程：
  StoreTransactions 在同一准入锁下互斥 plan/重索引与停止；事务待确认、结果未知及尚未
  返回的 commit/cancel/query 都拒绝停止，忙时不排队。monitor 不跨挂起或 I/O。
  supervisor 已保护供给操作、供给命令及会话启动/命令登记；此入口确认后复查 registry 的 Linux 窗口；
  原生窗口现由停止许可保护，仍待真实保存交互证据，不把包事务保护等同于安全重装。

- rootfs 安装由 RuntimeTools.rootfsInstall 持有单飞任务和终态，资产读取/安装在 IO，
  界面显示忙碌拒绝或失败反馈，不因切页丢结果。真正互斥由 RootfsManager 使用权负责，
  UI 按钮禁用不替代后端检查。RootfsInstallWorkflow 要求显式令牌确认，取消确认无安装
  副作用；重装位于高级恢复，说明系统树重置与 home 托管配置影响。安装成功调用
  catalog.refreshAfterRootfsChange；失败只重试目录，应用中心持续显示待刷新反馈。
  停止前事务/窗口协调仍需独立闭合。

- 会话管理观察 supervisor.maintenanceState，区分宿主操作、包环境供给、待确认命令
  和停止资格；只读检查走 RuntimeTools.sessionInspection。反馈明确标为上次检查，
  进程退出只解除已证远端保护，后续清理与供给仍由用户显式发起，不宣称安装成功。

- 商店点击提交时同步取得 supervisor 运行时使用权，覆盖排队→目录重解析→会话/供给
  →最终 launch；StoreLaunches 的完成回调释放，执行前取消也不得泄漏。
  设置终端调用 StoreController.openTerminal，复用同一准备链与 Application 启动反馈。
  维护拒绝独立反馈，不排队重放。终端后的后台 GPU 供给也在使用权内检查 RUNNING，
  不为延迟任务重新启动已停止会话；现有窗口生命周期/正常关闭 Gate 仍独立。

- 运行中列表按类型化 contentSource 分流：Linux 的“请求关闭”经 compositorHost 发送正常关闭意图，不能预先销毁容器或标为已关闭；Host 媒体沿用容器关闭。运行列表提供“显示窗口”和有影响确认的“强制退出”，说明整个实例及其它窗口、未保存内容会受影响；不能把正常关闭默认为强退。Debug Service 的 COMPOSITOR_START / REQUEST_APPLICATION_CLOSE / FORCE_STOP_APPLICATION / LOSE_WINDOW_CONTAINER 与键注入只用于受控验证，Release 物理不存在；实际 Office/Mousepad 保存、共享实例及头显系统叉号仍需独立证据。

- 会话停止先展示影响确认；有 Linux 窗口只允许批量请求正常 close，窗口消失不自动停止。再次确认仍由 supervisor 在停止准入与 gate 内复查 registry；Host 媒体不计入 Linux 会话窗口。registry 不能证明尚未发布的原生窗口或未保存内容，完整协调 Gate 仍独立。

- 停止维护准入内先取得 compositor 原生空窗口许可，再检查 Host registry。有角色保留确认，未知拒绝并要求重新确认；不能仅由 Host 无窗口授权停止。Debug provider observe-windows 仅输出观察与登记计数，不控制生命周期、不导出正文。

- 产品停止入口在 supervisor 准入内同步保存 compositor stop token，再通过同一窗口 Handler 复查 Host；finally 由 supervisor 调 finish，并保持商店/运行时维护互斥到恢复或清理结束。Debug provider 的 begin/finish-session-stop 只实验许可；confirm-session-stop 走生产确认流程，不代表真实 ARM 退出 Gate。

- Debug request-session-stop 仅进入生产确认态，不执行 stop；用于在无法运行 ARM 会话的模拟器核验实际确认/取消 UI。该入口的空会话证据不得替代运行中应用保存或 PRoot 退出 Gate。

- Debug 本地来源由 validated TOML 生成 assets，仅放行回环 HTTP；Release 不含测试来源/候选安装。StoreController 把签名目录转换为纯目录模型，下载与事务由 Application scope 持有；卸载不依赖服务在线，运行中应用先关闭窗口。Debug Provider 的 app_center_* 仅驱动这些实际入口，不另写测试包事务。

- Debug直链测试的CA/XML资源由公开本地证书生成，只信任回环域；Release不合并该资源或testing配置。安装包从签名artifact HTTPS链接直接下载，目录服务不代理。
- Debug app_center_* 可显式选择 APK candidate-apps.json 中的九入口，仍调用实际 StoreController；候选的分类/许可证来自本地策略，Chromium 必须显示 PRoot 沙箱禁用限制。

- NOTE 应用图标以固定 desktopId 选择本地 drawable，无网络/rootfs 前置；SVG 来源、校验与许可随 assets/store-icons 分发，Fit 保持比例，未知应用用通用图形。Debug open_twice 仅核验实际启动占用/重复拒绝/终态释放，不代表窗口出图。

- NOTE 候选安装目标由 APK 固定注册表给出主包与共享入口包；共享入口包受卸载保护，应用删除不删除全局 NoDisplay 规则。

- Debug icon_audit 核验完整 installedItems、实际资源解码/绘制与本地图标消费；不得仅用资源文件存在或少数隐藏 ID 当完整列表已验证。Vim 使用官网固定 hash 的512px图标，仍为未验证发现项。
