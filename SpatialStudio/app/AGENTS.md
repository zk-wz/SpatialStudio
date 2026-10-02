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
  left the composition"）；DiagnosticsPage 的快速导出除外。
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
