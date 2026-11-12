# Wine独立能力与融合版应用供给

2026-11-12，按用户要求冻结当前已应用的Windows x86运行能力，建立与通用环境分离的Wine补丁链；本轮不实施新的CPU转译优化、不使用namespace，不构建或换装Android Release。

## 能力及版本

通用选择继续位于versions/environment-patches.json，Wine选择位于versions/wine-patches.json。两者分别包含baselineVersion、targetVersion、knownVersions和有序selectedPatches；Wine补丁ID为wine-YYMMDD[-N]，version为不带前缀的日期版本，成品名为wine-environment-patch-YYMMDD[-N].tar。APK可编入多个Wine补丁的固定清单，按自己的当前版本选择后续可达路径；相同或更高的受支持版本不重装或降级。

Guest的/etc/spatialdesktop/.environment-version保留原双语声明及第三行通用日期版本，在首次确认安装Wine时新增wine=日期版本行。旧三行文件直接兼容；查询只解释自身版本行，更新只替换自身行，文件以原子替换方式发布，其余行逐字节保留。Host的environment-version.json和wine-version.json分别记录连续性、持有自己的pending事务；一条链中断或版本值异常不改写另一条，文件缺失、公共声明或路径重定向仍拒绝。Wine未安装基线260815只表示待安装，不等于可运行能力。

## 当前成品

Wine261112-3包含无诊断插桩QEMU10.0.13（0001 GPU及0009 INT80 ABI补丁）、Wine11.21、DXVK3.1.1、Turnip/KGSL Mesa26.2.2及私有x86依赖，固定已确认的GPU同步和40ms原缓冲下的Pulse主循环修复。运行时安装和启动不比较文件或DLL摘要，只有补丁下载字节对照APK固定摘要，安装到/opt/spatial-wine/versions/261112-3，由/usr/local/bin/spatial-wine经同一PRoot/Wayland会话启动。无LTO候选、采样、额外音频缓冲、游戏、用户prefix或存档。

最终成品219576320字节，SHA-256为7523edca2c324b606d418072411f6638707afea2187137ebe2ea9c656ff1c8cb；已上传[GitCode固定成品](https://gitcode.com/CookedMelon/SpatialStudioApp/releases/download/patches-wine-261112-3/wine-environment-patch-261112-3.tar)。版本、分卷及摘要唯一来源为environment-patches/wine-261112-3/artifact.json，设备下载后按APK固定摘要完整核对。APK只含downloads.json及progress-plan.json，不含该归档或运行负载；通用首次初始化不选择、下载或执行Wine补丁。

## 应用中心行为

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
