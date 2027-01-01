# 初始化、窗口与退出

[工程约定](../README.md) · [模块职责](../../../SpatialStudio/app/AGENTS.md)

## 首次使用与环境更新

首次启动检查 rootfs 状态，确认 ABSENT 后，点击欢迎页的开始按钮直接翻页至“创建用户”，确认用户名及两次密码后提示保持前台且请勿关闭应用，倒计时三秒后点击“继续”才经 RuntimeTools.rootfsInstall 单飞下载校验并初始化。首次初始化完成并点击“开始使用空间工作台”后由首页稍后显示权限说明，用户选择授权才依次申请文件和麦克风权限。有效环境的引导重播跳过创建用户页和提醒页；传输与本地安装在 IO 调度，不因切页丢结果。有效环境直接复用，异常或中断环境不自动覆盖。

真正互斥由 RootfsManager 使用权负责，UI 禁用不替代后端检查。已有环境不提供重装按钮，内部重装仍须显式确认并协调事务及窗口；完整准备成功才刷新应用目录并报告就绪，rootfs 解包成功不能代替补丁链完成。

组合根注入 Host 下载器和本地安装器，使用 APK 固定的 rootfs 国内镜像及所选补丁成品清单；不将网络或 Android API 放入纯 JVM 模块。有效 rootfs 直接复用，未安装时依次尝试镜像并完整下载并按资源类型检查后安装；版本文件异常不触发重装。

首次 rootfs 传输期间不下载补丁，本地解包复制时开始预取，前一包安装可与后续包下载重叠；Guest 安装始终串行。UI 分别观察当前安装与后台下载状态，到达尚未下载完的补丁显示字节及卷数进度，完成各卷/整体校验和组装后才执行，不伪造百分比或重复任务。版本执行及取消规则见[补丁制作与APK构建](../../guides/PATCH-AND-APK-BUILD.md)。

服务只按[制品检查规则](../../guides/ARTIFACT-VALIDATION.md)处理摘要。有效环境启动前发现更新先确认；选择「稍后」可从「设置 → 关于 → 运行环境更新」继续。

## 私有缓存

`RemoteEnvironment` 和 `SpatialEnvironmentController` 共用 AppGraph 注入的 `ResourceCacheController`。下载和暂存只写私有目录；私有缺失且已有本机文件权限时可按需只读导入旧公共缓存，不迁移、不写回、不删除，禁止 ADB 补授权。Debug 可选只读无代码预置资源，Release 不读取此 APK；未命中才走固定 HTTPS 下载。

见[资源缓存约定](../../../SpatialStudio/app/src/main/java/com/zkwz/spatialstudio/resourcecache/AGENTS.md)。

设置文件页提供资源缓存用途、合计占用与确认清理，不以本机文件授权为前提，不恢复共享开关。不展示缓存内部状态、目录、包名、迁移或调试预置信息，失败用短句反馈。传输或安装时拒绝清理，只清理仍匹配确认快照的空闲私有材料；保留当前场景、Linux 树、HOME、凭据与用户文件。

## 运行窗口与身份

运行中列表经 runningWindowItems 展示类型化来源与 OPENING/OPEN/CLOSING，只有 OPEN 可点关闭；Host 媒体不匹配 pacman 应用名称或计入 Linux 卡片运行数。列表按 WindowId 使用 LazyColumn，重复 appId 不取首项冒认名称；不把列表资格当布局迁移能力。

WindowNameController 在 IO 合并当前 Wayland peer、目录及显式启动名称；只读已知 peer 的 /proc stat/exe 并校验 starttime，不扫描进程树、只对受管 SRT loader 读到 argv[0]首个 NUL，不读后续参数/环境。迟到识别以 windowId/app_id/title/pid 校验，关闭后不得复活；运行列表与系统 Task 消费同一显示名。

窗口管理和首页共用窗口注册表中支持共享空间的记录。窗口管理将仍在沉浸后台的打开窗口标为「沉浸后台」，首页生成窗口卡片时才排除这些记录。显示、正常关闭和强制退出操作间保留 12dp 间距。点击「显示窗口」由宿主执行[按窗口交接或召回](../window/CONTAINERS.md#显隐与恢复)。

运行中列表按类型化 contentSource 分流：Linux 的“请求关闭”经 compositorHost 发送正常关闭意图，不能预先销毁容器或标为已关闭；Host 媒体沿用容器关闭。运行列表提供“显示窗口”和有影响确认的“强制退出”，说明整个实例及其它窗口、未保存内容会受影响；不能把正常关闭默认为强退。

窗口管理显示经 StoreController.showWindow 转入 window-host；请求拒绝使用底部自动收起反馈。反馈与启动任务共享最新 request 令牌，但不释放启动占用或事务所有权；迟到启动结果不能覆盖新反馈。 Debug show-window 只调用同一产品入口，返回原窗口/tag/generation/peer 是否保留及 Android 窗口焦点；不证明头显空间位置。

Debug Service 的 COMPOSITOR_START / REQUEST_APPLICATION_CLOSE / FORCE_STOP_APPLICATION / LOSE_WINDOW_CONTAINER 与键注入只用于受控验证，Release 物理不存在；实际 Office/Mousepad 保存、共享实例及头显系统叉号仍需独立证据。

## 停止与重启

会话管理在 FAILED 提供停止清理，在 STOPPING 提供停止重试；只有 supervisor 观察到退出才显示 STOPPED。内部停止操作通过 StoreController.sessionStop 的 Application 确认流程： StoreTransactions 在同一准入锁下互斥 plan/重索引与停止；事务准备/下载中、结果未知及尚未返回的 commit/cancel/query 都拒绝停止，忙时不排队。monitor 不跨挂起或 I/O。

 supervisor 已保护供给操作、供给命令及会话启动/命令登记；此入口确认后复查 registry 的 Linux 窗口；原生窗口现由停止许可保护，仍待真实保存交互证据，不把包事务保护等同于安全重装。

会话管理观察 supervisor.maintenanceState，区分宿主操作、包环境供给、待确认命令和停止资格；只读检查走 RuntimeTools.sessionInspection。反馈明确标为上次检查，进程退出只解除已证远端保护，后续清理与供给仍由用户显式发起，不宣称安装成功。

会话停止先展示影响确认；有 Linux 窗口只允许批量请求正常 close，窗口消失不自动停止。再次确认仍由 supervisor 在停止准入与 gate 内复查 registry；Host 媒体不计入 Linux 会话窗口。registry 不能证明尚未发布的原生窗口或未保存内容，完整协调 Gate 仍独立。

停止维护准入内先取得 compositor 原生空窗口许可，再检查 Host registry。有角色保留确认，未知拒绝并要求重新确认；不能仅由 Host 无窗口授权停止。Debug provider observe-windows 仅输出观察与登记计数，不控制生命周期、不导出正文。

产品停止入口在 supervisor 准入内同步保存 compositor stop token，再通过同一窗口 Handler 复查 Host；finally 由 supervisor 调 finish，并保持商店/运行时维护互斥到恢复或清理结束。Debug provider 的 begin/finish-session-stop 只实验许可；confirm-session-stop 走生产确认流程，不代表真实 ARM 退出 Gate。

文字大小页面的重启操作由 ApplicationRestartWorkflow 持有单飞/确认令牌；取消或旧确认无副作用。SettingsRepository 同步占用保存资格，重启等待保存成功。确认“已全部保存”后，在包/运行时维护互斥中暂停原生派发并允许结束有窗口的旧会话，观察实际退出后清理 compositor 及全部 Linux/Host 媒体容器，再重新建立主窗口；忙/未知/失败不得自动重放。普通停止及正常窗口关闭仍遵守原有空窗口/保存交互契约。

Debug request-session-stop 仅进入生产确认态，不执行 stop；用于在无法运行 ARM 会话的模拟器核验实际确认/取消 UI。该入口的空会话证据不得替代运行中应用保存或 SRT 退出 Gate。

Debug session_recovery_probe 仅供 shell 验证启动恢复幂等性：调用现有恢复入口并返回状态与 Guest 数量，不接受任意命令，不记录参数或正文；不得清理当前会话 socket 或重建进程，Release 不含该入口。

## 探针权限和证据

模块测试入口为 `:app:testDebugUnitTest` 与 `scripts/` 真机链路（smoke/recovery/bench）。`smoke` 只读，不能代替实际开窗或出图；执行范围按[测试授权与预算](../../../scripts/AGENTS.md#device-test-and-window-budget)。

全工程唯一 `System.loadLibrary("spatial_native")` 位点（`NativeBridge`）； `RuntimeProbeReceiver` / `RuntimeProbeService` 均位于 **debug 源集**。异步 runtime/进程 probe 用显式 Service，不依赖 PICO OS 可能延迟的 manifest broadcast。

 Debug 媒体 open/control/capture/recreate/resize/close 同样只走该 Service； `DevProbeReceiver` 不再承载媒体控制。

需要动态专项时， READBACK/CLOSE_WINDOW/SET_MAX_WINDOWS/INPUT_INJECT/GPU_PROVISION 也走显式 RuntimeProbeService；window 调用在主线程，广播返回不证明交付。OS6.2 dumpsys 已见 mBroadcastConsumerDeferApply 延迟这些广播，不能靠延长固定等待补偿。

Debug `DeviceDebugProvider` 只允许 root/ADB shell 调用，用于列出当前进程内仍持有有效 Surface 的 Linux 窗口、触发一次 PixelCopy，以及在截图已确认坐标后按精确 `windowId` 注入单次点击；release 物理不存在，不得扩展为产品 IPC。

首次初始化 Gate 通过 Debug 专用 `initializationGate`构建属性增加独立安装后缀和明确标签，Linux 资产及生产初始化流程相同；Release 变体禁止该模式。Debug 的 environment_initialization_start 只允许 ABSENT 且工作流 IDLE 的空环境，拒绝替换已有树；不得为通过测试在 Gate 分支预置软件、默认关联或启动脚本。

## 输入调试与隐私

Debug `ime_connection_test` 在未挂载的统一 LinuxImeView 上验证真实 Android Editable/ 组合区、选区、旧连接隔离和密码标志；只输出检查名称/布尔值，不驱动用户窗口或记录正文。该结果不证明 PicoIME 候选 UI 的头显可见性。

Debug clipboard_contract 只验证统一文字剪贴板的真实 ClipData 入口，输出固定断言及当前类型/inline 长度；禁止读取 URI 内容、导出正文或修改用户系统剪贴板。Release 物理不存在。

Debug 的 media_ui_path_input 仅对精确播放器 WindowId/rootId 中已聚焦、IME_ACTION_GO 的路径编辑器操作真实 InputConnection；输入有界且不输出正文，可选择提交编辑动作或保留给可见前往按钮点击，不修改目录状态、不承担产品路径解析或绕过来源校验。

文件管理调试仅放 debug 源集，按稳定 WindowId 及当前原生根选择指针、输入和几何取证；file_browser_quick_access 仅按精确路径调用正式设置事务，用于自有夹具清理或已授权恢复，不按共享快捷列表的位置删除或回滚整份偏好，不读取文件正文，不纳入只读 smoke 默认调用。
