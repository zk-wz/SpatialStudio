# Wine独立能力与融合版应用供给

2026-11-12，按用户要求冻结当前已应用的Windows x86运行能力，建立与通用环境分离的Wine补丁链；本轮不实施新的CPU转译优化、不使用namespace，不构建或换装Android Release。

## 能力及版本

通用选择继续位于versions/environment-patches.json，Wine选择位于versions/wine-patches.json。两者分别包含baselineVersion、targetVersion、knownVersions和有序selectedPatches；Wine补丁ID为wine-YYMMDD[-N]，version为不带前缀的日期版本，成品名为wine-environment-patch-YYMMDD[-N].tar。APK可编入多个Wine补丁的固定清单，按自己的当前版本选择后续可达路径；相同或更高的受支持版本不重装或降级。

Guest的/etc/spatialdesktop/.environment-version保留原双语声明及第三行通用日期版本，在首次确认安装Wine时新增wine=日期版本行。旧三行文件直接兼容；查询只解释自身版本行，更新只替换自身行，文件以原子替换方式发布，其余行逐字节保留。Host的environment-version.json和wine-version.json分别记录连续性、持有自己的pending事务；一条链中断或版本值异常不改写另一条，文件缺失、公共声明或路径重定向仍拒绝。Wine未安装基线260815只表示待安装，不等于可运行能力。

## 当前成品

Wine261112-3包含无诊断插桩QEMU10.0.13（0001 GPU及0009 INT80 ABI补丁）、Wine11.21、DXVK3.1.1、Turnip/KGSL Mesa26.2.2及私有x86依赖，固定已确认的GPU同步和40ms原缓冲下的Pulse主循环修复。运行时安装和启动不比较文件或DLL摘要，只有补丁下载字节对照APK固定摘要，安装到/opt/spatial-wine/versions/261112-3，由/usr/local/bin/spatial-wine经同一PRoot/Wayland会话启动。无LTO候选、采样、额外音频缓冲、游戏、用户prefix或存档。

最终成品219576320字节，SHA-256为7523edca2c324b606d418072411f6638707afea2187137ebe2ea9c656ff1c8cb；已上传[GitCode固定成品](https://gitcode.com/CookedMelon/SpatialStudioApp/releases/download/patches-wine-261112-3/wine-environment-patch-261112-3.tar)。版本、分卷及摘要唯一来源为environment-patches/wine-261112-3/artifact.json，设备下载后按APK固定摘要完整核对。APK只含downloads.json及progress-plan.json，不含该归档或运行负载；通用首次初始化不选择、下载或执行Wine补丁。

## 应用中心行为

本节描述2026-11-12已实现并验证过的旧两次点击流程。2026-11-15用户已确认[最低要求与自动续装设计](../design/APP-CENTER-INSTALL-REQUIREMENTS.md)，要求按应用本地最低版本判断、补丁完成后重检自动继续、无路径引导商城；新设计已实现并完成静态/Debug编译，实际运行待用户手测，以下历史运行事实不作改写。

prerequisites为APK本地应用属性，目前融合版要求capability=wine、minVersion=261111；目录服务不能下发能力安装命令。首次点击安装时先只读检查能力，缺少时显示“运行该应用需要额外能力，是否安装”。取消无安装、版本或下载副作用；确认后显示真实下载、准备及安装进度和“请勿关闭应用”，不允许误关闭正在执行的任务弹窗。顺序安装及后置检查完成后自动关闭弹窗，不继续原游戏事务；再次点击安装，能力已满足才进入普通包服务，不验证签名或文件哈希。失败保留已提交版本和中断记录，不假报成功；旧确认令牌、重复确认和迟到回调不执行新任务。

融合版4.1-1改为正常下载条目，归游戏及全部，图标从原PE直接提取为256×256 PNG，去掉仅打开条目的“内置应用”提示。原ZIP、PE和资源变体来源记录在应用配方，历史SHA仅作出处信息，不参与制作或运行准入，原PE和逻辑内容保持；游戏不包含Wine，普通卸载不清prefix或存档。包仅在固定原始rootfs/runtime/ARM64宿主合同下复用包输入，不要求签名，依赖求解仍取当前最终通用补丁的真实ALPM基线；应用包和数据库不制作或验证签名，也不作文件哈希比较。

## 检查及剩余项

最终独立Debug及模块边界检查通过，已保留数据安装到“SpatialStudio 初始化修复验证”。用户本轮明确授权清空该实例及Agent自行测试，通用初始化、Wine261112-2能力安装、融合版下载安装和真实菜单画面均已有通过证据；261112-3为配置窗故障修订，完整复验结果见下文。应用中心当前28个入口，既有GitCode应用包未重传。

原启动/新场景卡顿、长期稳定、扩展Windows应用兼容及完整升级中断矩阵仍开放。Release、应用verified与G0～G6状态不提升；目标真机实际证据优先，不用通用CLI doctor未识别项目SDK的结果否定已有项目ADB/Gradle工具链。

## Wine261112入口目标版本错误

2026-11-12，用户在“SpatialStudio 初始化修复验证”完成基础环境后，点击安装Wine，末尾提示“额外能力安装未完成”。只读记录显示通用261105全部初始目标及保护步骤已实际成功，说明此前package-service部署顺序修订已通过本轮用户初始化；Wine下载、prepare及stage成功，wine-runtime/apply的Bash约13毫秒退出1，未进入verify及版本提交。设备暂存apply.sh与已发布261112配方相同，参数条件仍要求260815→261111，而Host实际传260815→261112。set -e在该条件退出，未执行payload/steps.py；设备opt/spatial-wine/versions/261112不存在，wine-version.json.pending存在。此故障在补丁入口，不归因于CPU/GPU、namespace或Wine程序自身。

修订以新不可变wine-261112-1成品发布，不覆盖261112。Shell入口仅检查结构化参数数量并传给Python，Python直接读取该成品patch.json的version和supportedSourceVersions，消除Shell与Python重复版本常量；支持260815、261111及261112。运行时组件、GPU同步及40ms原缓冲下的音频修订保持，安装路径和GPU ICD改用261112-1。只有补丁下载字节比较APK固定摘要，不增加文件哈希或签名检查。公共执行失败日志补充实际exitCode/signal，不记录正文。

旧失败实例的pending没有被自动删除或重放；后续用户明确授权清空指定独立测试实例，采用全新数据流程取得实证，不靠伪造版本或补写中断状态恢复。


该修订以261112-1不可变发布，后续261112-2实机已实际通过版本入口；各成品保留原字节。


## 授权清空独立实例后的实机验证

2026-11-12，用户明确授权Agent清空“SpatialStudio 初始化修复验证”的应用数据，自行完成初始化、从应用中心触发融合版/Wine安装并验证打开。范围仅com.zkwz.spatialstudio.initialization.wine261112r1，不含普通版及旧初始化实例。修订Debug通过--no-launch安装后，对该精确包执行pm clear，确认无Linux与Wine记录，再授予本机文件访问并从正常LaunchActivity启动；rootfs初始化由Debug provider调用原RootfsInstallWorkflow.request/confirm，包请求与能力确认调用StoreController及AdditionalCapabilityWorkflow，不跳过版本、依赖或实际事务。

第一轮全新通用261105初始化实际SUCCEEDED，根文件系统READY、会话RUNNING，应用服务实际HTTP/HTTPS可达。首次请求融合版进入CONFIRMATION，Wine未满足时tx仍Idle；确认后261112-1下载/prepare/stage通过，apply执行约16.8秒失败。实际Python3.14异常为tarfile.LinkOutsideDestinationError：运行时归档的硬链接经PRoot link2symlink转换为rootfs/.l2s目标，tarfile.data_filter按真实路径判断越过目标根，拒绝成员。原版本条件故障已通过，新增问题属于归档构造与已知PRoot平台语义，不是Windows应用CPU/GPU问题。未关闭提取过滤器或修改PRoot权限。

Wine261112-2在制作时使用GNU tar --hard-dereference，将硬链接保存为常规文件副本；最终内部归档静态检查5612个文件、151个符号链接、0个硬链接，路径过滤与后置检查保持。机制依据[GNU tar](https://www.gnu.org/software/tar/manual/html_node/Option-Summary.html)及[Python tarfile](https://docs.python.org/3.14/library/tarfile.html#extraction-filters)。两个旧远端成品保留不可变，后续实测范围因具体新故障增加一次修订验证；沿用户授权仅清空同一独立测试包，不删除中断标记冒充原事务成功，不改通用或Wine版本记版语义。


261112-2实机的apply约43.8秒、verify约13.8秒均退出0，Wine目标目录及verified.json存在，Host Wine版本与active.json已提交，pending已删除；之后能力仍报告IllegalArgumentException。源码确认最终catalog进度段未begin便done，违反InitializationProgress状态约束，是APK进度收尾误报，不是运行时安装失败。WineCapabilityInstaller现对最后catalog段显式begin→刷新→done，不改变补丁、版本提交或真实后置检查。用户授权范围内第三轮仍清空同一独立包，从头验证最终APK；前两轮均没有打开游戏，不为验证重复创建游戏窗口。


第三轮干净实机流程已通过：通用261105初始化SUCCEEDED；首次融合版安装请求只触发Wine确认，261112-2安装/验证/记版及catalog收尾成功，能力回到IDLE，游戏未自动安装。再次请求后融合版4.1-1实际安装Completed、appInstalled=true、reindexFailed=false；随后通过正常应用中心入口打开，真实Surface截图确认Fusion主菜单及4.1公告。以上不是完整应用审核，原启动和场景加载性能仍开放。

## 首次Wine配置窗不结束与INT80 ABI候选

用户报告游戏之外的Wine“正在更新配置，请稍候”窗口长时间存在且无法关闭。实际进程检查确认wineboot仍存活并等待setupapi,InstallHinfSection对应rundll32，后者持续消耗CPU；不是已退出应用的空间窗口残影。少量只读元数据快照映射到alloc_fs_sel、异常展开与信号处理，只用于定位，不能作为CPU百分比或完整调用栈。

QEMU10.0.13原cpu_loop把64位代码执行INT80的i386调用号交给x86-64调用表，Wine WoW64的243/set_thread_area因此未进入TLS实现；user_desc的base_addr也不符合固定16字节UAPI。目标真机最小有效TLS请求原版返回EFAULT，0009修订版真实GDT/LDT FS读值、set/get、错误返回和原生64位调用均通过。该证据确认公共ABI缺陷，但配置窗原故障仍须在最终运行时复验，不能仅凭原语测试标已解决。

wine-261112-3已制作发布，保留原Wine11.21/DXVK3.1.1/Mesa26.2.2及40ms音频修订，仅替换无插桩QEMU为0001+0009构建，并沿用无硬链接归档。成品219576320字节，固定清单为environment-patches/wine-261112-3/artifact.json；APK只选该成品，旧成品保持不可变。Debug构建及模块边界检查通过，保留数据覆盖同一独立测试实例；原测试prefix更名保留为default-before-int80-261112，计划只做一次正常入口全新prefix验证，不隐藏配置窗、不删除pending或伪造版本。最终复验已完成，范围与结果如下。


261112-3实机升级：应用中心正常open先返回Rejected:CAPABILITY并进入CONFIRMATION；确认后下载并按APK摘要校验，apply约56.2秒、verify约13.6秒均退出0，随后能力回到IDLE。Host wine-version.json及Guest wine行均为261112-3，通用行/Host记录仍为261105，Wine pending不存在。没有手动补写版本或删除中断标记。

最终正常应用中心入口只启动一次游戏，新prefix配置中先出现Wine窗口，之后wineboot与setupapi/rundll32自然退出，窗口列表仅余PlantsVsZombiesRH，真实968×575 Surface有效；没有发送结束信号或窗口隐藏操作来消除配置窗。首次抓取处于黑屏加载，随后实际像素已确认进入关卡，含植物、卡槽、僵尸及战场，取证为tmp/wine-clean-test/wine3-game-current.png；本轮Agent没有注入游戏点击，主菜单后的交互不能称纯启动无输入样本。原问题“配置窗一直存在”在本次全新prefix复验通过。

最终只保留用户正在使用的游戏，设备临时QEMU/原语探针已精确清理，旧测试prefix保留，无原SpatialStudio数据改动。通用工具doctor未识别项目SDK不影响已成功的项目构建/ADB路径。全新数据的完整Wine安装已覆盖261112-2，最终261112-3覆盖2→3升级及全新prefix，不外推为所有来源的完整初始化矩阵；启动/场景性能未在等负载下比较，测试后可用内存约1.1GiB，不能据本次墙钟宣称性能提升或消退，长期音频/稳定性及其他Windows应用仍按原任务验收。


## 普通Debug交用户完整测试

2026-11-12，按用户要求只读提取普通SpatialStudio旧prefix和独立初始化修复实例当前prefix内playerData.json、GardenUnifiedData.json，分别保存于项目user-backups/pvz-fusion/的持久本机备份，各自来源及恢复路径记录在被忽略的backup.json/RESTORE.txt。该目录由.gitignore排除，非tmp/下载/构建缓存；不输出存档正文、不修改设备存档、不增加签名或哈希门禁。

随后构建普通com.zkwz.spatialstudio Debug，assembleDebug与checkModuleBoundaries通过；APK明确编入Wine261112-3下载及进度元数据，不含运行负载。通过install-linux.sh --configuration Debug --no-launch保留数据覆盖安装成功，未清数据、未启动应用、未执行Guest或新测试。本轮完整Wine/融合版测试由用户手动进行；独立实例的先前通过证据不替代普通包本轮手测。


## 用户完整验证确认与存档恢复

2026-11-12，用户在普通SpatialStudio Debug对当前Wine及融合版完成手动测试并明确确认“当前验证已通过”。当前组合为Wine261112-3与融合版4.1-1，客户端清单按该确认标verified；此确认不宣称启动/场景加载性能已消除，也不扩展为其他Windows应用、Release或完整故障矩阵通过。

随后按用户要求恢复此前普通SpatialStudio的playerData.json与GardenUnifiedData.json到该实例当前实际使用的default prefix，写入前确认游戏进程已退出，覆盖前当前进度另存user-backups/pvz-fusion/的独立持久快照。恢复为15216与111字节，原始备份保持；没有恢复独立验证版进度、重置环境或启动游戏。备份及恢复记录均被Git忽略，不纳入本轮提交。

## 2026-11-15 应用中心目录与APK环境版本不匹配

用户在普通SpatialStudio点击安装融合版，Wine261112-3的apply、verify及能力安装终态均已成功；随后四次游戏安装在planning阶段失败，未进入游戏包提交。已安装Debug的assets/appcenter/config.json要求rootfsVersion=20260815、environmentVersion=261115，固定releaseId为apps-osu-261112；服务该目录仍声明environmentVersion=261105。ProjectRepository.parseCatalog对目录与APK的环境版本作精确比较，失败由refresh映射为“应用中心下载信息校验失败”。本次是供给元数据与APK不匹配，不是下载包摘要或签名失败，也不是Wine安装失败。此前链接、长度与HTTPS Range检查只证明传输可达，没有证明客户端目录准入或游戏安装。

按用户明确要求，当前修订直接移除应用中心的APK/目录/合集环境及系统版本绑定、兼容环境白名单、runtime/最低APK准入、目录有效期/序列、APK固定应用版本与启动profile匹配、共享入口包精确版本及安装响应快照比较。新来源配置只携带地址和目录路由，目录服务及恢复、发布、构建输入、合集检查工具不再要求当前APK环境与源目录相等。旧签名和摘要字段不参与准入，应用分发仍不验签、不比较文件哈希；保留已有传输长度、分卷布局、归档/路径边界和包管理器真实依赖处理。解析错误文案改为“应用中心下载信息解析失败”，不将真实格式错误误说成签名失败。

本机恢复使用原apps-osu-261112目录及其声明261105的原数据，撤回要求服务同步到261115的处理；原始26份应用合集与全部GitCode来源未重制或重传。目录服务已加载新逻辑，Debug完成assembleDebug、package-manager规格源码编译及checkModuleBoundaries，通过--no-launch保留数据覆盖安装。未自动启动应用或游戏、未执行主机/真机测试，未清数据或重置环境；实际游戏安装、存档恢复及原报错复验仍未完成，不标故障已解决。

项目根协作约定要求修改前自动读取仓库内development-validation-policy skill；该skill仅定义通用开发决策，不包含具体业务示例。新增功能不擅自增加防御性校验，必要时先说明并取得用户确认；已有校验默认保留，无法判断历史原因不能自行删除，只有用户明确指定时按指定范围变更。本轮删除仅依据用户对应用中心的明确授权，不扩展到补丁下载摘要、平台APK签名和其他已有检查。

## 融合版等比缩放及固定渲染分辨率

2026-11-18 用户指定植物大战僵尸融合版使用等比缩放和固定渲染分辨率。项目原真机记录确认 Wine 261112-3 与融合版 4.1-1 能正常显示游戏。当前 APK 从配方生成窗口属性，以精确的 `plantsvszombiesrh.exe` 匹配实际游戏窗口。Wine 11.21 从过程映像取得含扩展名的小写 basename，并将其作为 Wayland app_id。[Wine 进程名实现](https://github.com/wine-mirror/wine/blob/wine-11.21/dlls/winewayland.drv/waylanddrv_main.c#L62)、[Wine Wayland 窗口实现](https://github.com/wine-mirror/wine/blob/wine-11.21/dlls/winewayland.drv/wayland_surface.c#L438)。

Shared 使用 PICO 6.1.9 的原生等比缩放，固定 SurfaceHolder 宽高，Android 显示矩形到缓冲区复用现有输入换算。Full 在保留当前 GPU Surface 的情况下调整空间尺寸，渲染和指针映射共享同一可见矩形。应用自身改变自然尺寸才提交新渲染目标。父子临时容纳保持独立于持久比例，原游戏发布、安装和启动参数保持。[PICO 原生等比缩放](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/platform/com.pico.spatial.ui.platform.resize/-container-resize-restriction/index.html)、[Android 固定大小 Surface](https://developer.android.com/reference/android/view/SurfaceHolder#setFixedSize(int,int))。

最终 Debug 和模块边界、受影响规格源码编译通过。已读取 APK 验证只有融合版入口携带该配置，其现有启动参数逐项一致。保留数据仅安装成功，未启动游戏或执行运行测试。待用户分别复验 Shared 和 Full 的外框比例、渲染像素、缩放后输入和游戏内主动换尺寸。验收沿用[实施 Plan](../progress/APP-WINDOW-RESIZE-PLAN.md)。

### Shared Space 单次外框缩放实测

2026-11-18 20:13–20:14（UTC+8），Swan 固件 build 20261113034845、SpatialStudio Debug 1.0。用户重新打开融合版，并在同一 Shared 窗口内只调整外框。通过 `scripts/adb-linux.sh` 读取 `dumpsys window windows` 和应用已有的 Host/Native 结构化日志。精确匹配同一 `plantsvszombiesrh.exe` 顶层与 Activity，外框由 1049×623 变为 2282×1354，拖动途中采得 1816×1078。

合成器实际采样的 Guest dma-buf 纹理在拖动前后均为 960×540，拖动期间的采样也相同。启动稳定后的 Android Surface 和 Host 渲染目标为 968×575，拖动期间未记录 Surface 尺寸变化、渲染目标重建或新增 Wayland 尺寸 configure。Shared 外框缩放保持游戏输出分辨率通过。上一窗口另有 1920×1081 和 3840×2160 的画面样本，用户确认主动修改过游戏内分辨率，未把它们计入外框拖动结果。本次只读取证，未注入输入或保留原始日志。Full Space、缩放后点击落点及其他环境未纳入本次检查。

### 融合版 1080p 启动默认值

2026-11-18 用户观察到游戏内手动切换分辨率后重开恢复较小画面。源码确认 SpatialStudio 的融合版启动入口每次明确传入 960×540。Unity 的 `-screen-width` 和 `-screen-height` 用于覆盖默认启动尺寸。已按[设计](../design/APP-WINDOW-RESIZE.md#融合版默认启动分辨率)将客户端入口改为窗口模式 1920×1080，保留既有等比缩放及固定渲染分辨率属性，沿用已发布游戏包和用户数据。[Unity Player 启动参数](https://docs.unity.cn/Documentation/Manual/PlayerCommandLineArguments.html)。

Debug 打包和模块边界通过，已静态核对 APK 中的融合版启动参数和窗口属性，并保留数据仅安装。未启动游戏，实际首个稳定游戏帧待用户重新打开后复验。

### Full 切换期间融合版首窗丢失

2026-11-18 20:36（UTC+8），Swan 固件 build 20261113034845、Debug 1.0。用户保留 Full Space 现场并确认弹窗只有 Fatal Error 标题。定向读取系统、Native/Host 日志和正在运行进程的启动尺寸。20:36:15 切换请求后，合成器先后发出同一顶层的占位及 1928×1114 真实缓冲尺寸，两次宿主申请均因 `workspace switch in progress` 失败，原顶层始终没有宿主 Surface。20:36:17 Full 就绪后没有重放。20:36:59 第二次启动只提交 264×114 的错误窗，走 L0，无游戏 dma-buf。

现场有两个同一游戏的存活进程，两者都请求 1920×1080。只有首个进程持有 Player.log，记录 Unity 2022.3.62f1c1、Direct3D 11 已初始化并执行到 GameAPP.Start。第二进程只对应 Fatal Error 小窗，推断为首实例仍活跃时的重复启动，弹窗正文没有可核对证据。此前同一 Debug 的 Shared 启动日志有实际 1920×1080 游戏帧。960×540 参数时期的源码已含同一切换拒绝点，现有证据支持切换时序缺陷，未重跑旧版 Full 对照。[Unity 2022.3 单实例行为](https://docs.unity3d.com/2022.3/Documentation/ScriptReference/PlayerSettings-forceSingleInstance.html)。

修复由合成器宿主在同一主线程队列跨切换合并窗口请求，保留同一窗口及原参数。真实切换结束后呈现一次，已经关闭或改为内嵌的旧端点不重开。另在同一系统 crash 缓冲发现 20:20 的独立 Android 崩溃，发生在自由穹幕缩放读取缺失策略条目时，已令该手势直接保留开始时取到的窗口策略。两条故障的进程、时间与入口独立。

读取原窗口 GPU 画面时 PixelCopy 端点报错，因而现场弹框采用用户目视记录。没有记录路径、正文或游戏存档。正式实施见[Plan](../progress/APP-WINDOW-RESIZE-PLAN.md#切换空间时承接已启动的首窗)。

### Shared 融合版画面缩在左上角

2026-11-18 20:58（UTC+8），用户通过 Shared Space 启动后观察到游戏画面靠左上，右边和下边透明。当前游戏真实纹理 1920×1080，系统外框 2157×1246，宿主 Surface 与渲染目标 2151×1243。合成器日志显示重新协商后保留左上正文，最终提交的 Wayland 内容约 1542×891 逻辑像素，宿主仍持有初始较大固定 Surface。Shared 旧逻辑仅把已提交帧用于显示就绪，并把含透明内衬的整个 Surface 显示到窗口。根因位于宿主的正文投影，1080p 游戏帧已经真实输出。

修复采用已有原生帧回执的正文矩形，将正文等比放入当前 Shared 窗口区域，保持 Surface 分配与 GPU 生产路径。鼠标、输入法与截图沿同一正文和像素换算。覆盖带右下透明内衬与非零起点的规格源码已编译。Debug、模块边界及静态通过，用户游戏退出后保留数据仅安装，同一包包含 Full 首窗交接修复。未主动启动或执行运行测试，首窗填充、拖角及输入待用户复验。[实施 Plan](../progress/APP-WINDOW-RESIZE-PLAN.md#shared-固定-surface-的可见正文)。
