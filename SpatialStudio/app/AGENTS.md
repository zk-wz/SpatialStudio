# :app（app-shell）模块约定

## 责任
主窗口 Compose UI（应用中心：左侧发现/已安装/运行中/下载与更新，设置打开
既有 Linux 运行时+诊断；商店事务与启动走 `StoreController` + `appScope`，
目录快照来自 `CatalogStore.store`；图标由 `StoreIconDecoder` 异步解码 JXL/PNG）、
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
- Debug `DeviceDebugProvider` 只允许 root/ADB shell 调用，用于列出当前进程内仍持有有效
  Surface 的 Linux 窗口、触发一次 PixelCopy，以及在截图已确认坐标后按精确
  `windowId` 注入单次点击；release 物理不存在，不得扩展为产品 IPC。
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
- manifest 必须含 `android.permission.INTERNET`（无它 guest socket 被 paranoid networking 拒绝——device-validation §13）。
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

- SettingsRepository 为 Application 级注入服务，schema v1 偏好只影响下次新建应用中心
  的启动页/发现默认分类；已恢复导航和筛选优先。首次加载在 IO 完成后再创建页面初值，
  不以 rememberSaveable 替代持久化。SettingsPage 保留 Linux 环境与工具入口，未开放
  无真实消费者的工作区设置。详细存储约定见 settings/AGENTS.md。

- 设置按 SettingsTarget 导航/搜索，只索引实际消费者；更新跳转到同一 StoreController
  事务页，媒体跳转到同一视频页（已安装页也可达）。搜索只查静态名称/说明，不查日志或用户文件。
- RuntimeTools 持有扫描、基准部署、诊断导出的单飞状态与结果；分类切换/关闭设置不清任务，
  应用进程重建不自动重跑。实际扫描/部署/导出仍使用原服务，不新增渲染或包事务后端。
