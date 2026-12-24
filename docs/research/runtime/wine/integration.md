# 恢复、版本与实际应用

[Wine独立能力与融合版应用供给](README.md)

## 2026-12-02 首次Wine配置中断后重开失败

用户报告：打开植物大战僵尸融合版，在初始化结束前退出一次，此后再次点击打开提示启动命令失败。本轮仅静态分析，未读取现场进程退出码、prefix状态或日志，未重试、初始化或修改用户数据；当前设备的具体版本及实际失败分支待确认。

Wine261112-3公共启动器以`system.reg`是否存在判断新建prefix，目录已存在但注册表文件缺失时主动抛出`Existing incomplete prefix preserved`，未捕获异常通常退出1。若注册表已经生成但Wayland注册表配置或DXVK部署中断，可能出现自定义DLL保留保护或DXVK临时文件冲突；这些均为源码可见候选而非本次真机根因。Supervisor保留进程exitCode/signal，应用启动仅等待3秒，超时代表已提交而非初始化成功；StoreLaunches将非零退出统一映射为启动命令异常，无Wine专属错误语义或恢复动作。

建议从公共Wine启动器区分prefix初始化中断、用户自定义模块保护及其他失败，以明确阶段与结构化错误结果接入共用启动反馈；不能将通用退出1或游戏进程退出直接当作Wine初始化故障。确认恢复前保留原prefix及用户存档，不删除或绕过既有保护，优先评估同一prefix的原位初始化/更新及受管配置续做。Wine11.21的[`wineboot`手册](https://github.com/wine-mirror/wine/blob/wine-11.21/programs/wineboot/wineboot.man.in)和[实现](https://github.com/wine-mirror/wine/blob/wine-11.21/programs/wineboot/wineboot.c)提供初始化与强制更新路径，后者可重做配置，但不保证任意残缺prefix可修复；须保留失败出口，不自动重装Wine补丁或清空目录。本轮只提出方案，待现场证据和用户决定后实施。

用户在首次4013版本上手动打开并确认恢复，仍然失败。只读已有日志记录正常打开退出78并映射4013，恢复准备命令退出1且无终止信号，Guest日志明确为`Custom DXVK module preserved`。当前default Prefix中`system.reg`和DXVK标记均缺失，`dxgi.dll`不存在，`d3d11.dll`是1103837字节的普通文件，与Wine11.21原生同名模块逐字节一致，并非DXVK或用户自定义DLL。故障是首次初始化中断残留Wine自己的普通文件，被启动器原有仅识别符号链接的所有权规则误判；与游戏载荷、存档及GPU无关。仅检查现存日志与必要文件元数据/字节等同性，未执行任何Guest程序或用户数据写入。

修订识别与当前Wine原生模块或受管DXVK载荷等字节的普通文件，内容有异的未知DLL及自定义链接仍保持原保护；此项只确立所有权，不设置下载/安装完整性校验。初始化异常诊断增加阶段及错误类型/退出值，不记录命令参数、文件或存档正文。确认按钮复用通用「确认」，原位恢复流程及版本保持。

用户复验第二次仍失败，已越过DLL归属保护；两次恢复日志均为`wine: could not load kernel32.dll, status c0000135`及`initialization failed stage=wineboot exit=53`。现场Prefix已有后续失败尝试生成的system.reg、user.reg、userdef.reg，但system32的kernel32.dll、ntdll.dll、wineboot.exe及syswow64的kernel32.dll未生成；当前运行库中64位kernel32.dll、ntdll.dll、wineboot.exe和32位kernel32.dll均存在。故根因进一步定位为Wine11.21普通加载器不能启动残缺Prefix中的显式更新程序，不应反复执行相同命令。

核对Wine11.21的[NT加载器](https://github.com/wine-mirror/wine/blob/wine-11.21/dlls/ntdll/loader.c#L2889)：`WINEBOOTSTRAPMODE`使缺失Prefix文件的原生DLL可由运行库直接加载，Unix侧[初始化环境](https://github.com/wine-mirror/wine/blob/wine-11.21/dlls/ntdll/unix/env.c#L1750)也用该模式执行自身首次wineboot；[主程序加载](https://github.com/wine-mirror/wine/blob/wine-11.21/dlls/ntdll/unix/loader.c#L1324)在同一模式可从运行库查找尚未复制的system32可执行文件。仅确认触发的wineboot明确传入该初始化模式及系统路径并强制`--update`，完成后原reg配置与游戏都不继承该模式；不删注册表、不清Prefix、不制造系统文件或输出假成功。本轮已读取用户操作的现存日志和文件存在性，未启动或执行恢复。

2026-12-02，用户手动确认融合版成功启动并关闭相关进程，原首次初始化中断后无法重开的故障获得用户复验。按用户明确要求，在确认当前实际使用的default Prefix及相关进程退出后，将项目持久备份中的普通SpatialStudio原始进度恢复到当前用户；仅覆盖playerData.json和GardenUnifiedData.json，覆盖前主存档另存独立持久快照，原花园存档不存在，写回两文件逐字节读回一致。备份与来源/目标记录均在Git忽略的user-backups/pvz-fusion目录。未启动游戏，恢复后的游戏内进度待用户自行查看，不外推其他Wine应用或初始化中断矩阵通过。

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

最终 Debug 和模块边界、受影响规格源码编译通过。已读取 APK 验证只有融合版入口携带该配置，其现有启动参数逐项一致。保留数据仅安装成功，未启动游戏或执行运行测试。待用户分别复验 Shared 和 Full 的外框比例、渲染像素、缩放后输入和游戏内主动换尺寸。验收沿用[实施 Plan](../../../plans/desktop/APP-WINDOW-RESIZE-PLAN.md)。

### Shared Space 单次外框缩放实测

2026-11-18 20:13–20:14（UTC+8），Swan 固件 build 20261113034845、SpatialStudio Debug 1.0。用户重新打开融合版，并在同一 Shared 窗口内只调整外框。通过 `scripts/adb-linux.sh` 读取 `dumpsys window windows` 和应用已有的 Host/Native 结构化日志。精确匹配同一 `plantsvszombiesrh.exe` 顶层与 Activity，外框由 1049×623 变为 2282×1354，拖动途中采得 1816×1078。

合成器实际采样的 Guest dma-buf 纹理在拖动前后均为 960×540，拖动期间的采样也相同。启动稳定后的 Android Surface 和 Host 渲染目标为 968×575，拖动期间未记录 Surface 尺寸变化、渲染目标重建或新增 Wayland 尺寸 configure。Shared 外框缩放保持游戏输出分辨率通过。上一窗口另有 1920×1081 和 3840×2160 的画面样本，用户确认主动修改过游戏内分辨率，未把它们计入外框拖动结果。本次只读取证，未注入输入或保留原始日志。Full Space、缩放后点击落点及其他环境未纳入本次检查。

### 融合版 1080p 启动默认值

2026-11-18 用户观察到游戏内手动切换分辨率后重开恢复较小画面。源码确认 SpatialStudio 的融合版启动入口每次明确传入 960×540。Unity 的 `-screen-width` 和 `-screen-height` 用于覆盖默认启动尺寸。已按[设计](../../../design/desktop/APP-WINDOW-RESIZE.md#融合版默认启动分辨率)将客户端入口改为窗口模式 1920×1080，保留既有等比缩放及固定渲染分辨率属性，沿用已发布游戏包和用户数据。[Unity Player 启动参数](https://docs.unity.cn/Documentation/Manual/PlayerCommandLineArguments.html)。

Debug 打包和模块边界通过，已静态核对 APK 中的融合版启动参数和窗口属性，并保留数据仅安装。未启动游戏，实际首个稳定游戏帧待用户重新打开后复验。

### Full 切换期间融合版首窗丢失

2026-11-18 20:36（UTC+8），Swan 固件 build 20261113034845、Debug 1.0。用户保留 Full Space 现场并确认弹窗只有 Fatal Error 标题。定向读取系统、Native/Host 日志和正在运行进程的启动尺寸。20:36:15 切换请求后，合成器先后发出同一顶层的占位及 1928×1114 真实缓冲尺寸，两次宿主申请均因 `workspace switch in progress` 失败，原顶层始终没有宿主 Surface。20:36:17 Full 就绪后没有重放。20:36:59 第二次启动只提交 264×114 的错误窗，走 L0，无游戏 dma-buf。

现场有两个同一游戏的存活进程，两者都请求 1920×1080。只有首个进程持有 Player.log，记录 Unity 2022.3.62f1c1、Direct3D 11 已初始化并执行到 GameAPP.Start。第二进程只对应 Fatal Error 小窗，推断为首实例仍活跃时的重复启动，弹窗正文没有可核对证据。此前同一 Debug 的 Shared 启动日志有实际 1920×1080 游戏帧。960×540 参数时期的源码已含同一切换拒绝点，现有证据支持切换时序缺陷，未重跑旧版 Full 对照。[Unity 2022.3 单实例行为](https://docs.unity3d.com/2022.3/Documentation/ScriptReference/PlayerSettings-forceSingleInstance.html)。

修复由合成器宿主在同一主线程队列跨切换合并窗口请求，保留同一窗口及原参数。真实切换结束后呈现一次，已经关闭或改为内嵌的旧端点不重开。另在同一系统 crash 缓冲发现 20:20 的独立 Android 崩溃，发生在自由穹幕缩放读取缺失策略条目时，已令该手势直接保留开始时取到的窗口策略。两条故障的进程、时间与入口独立。

读取原窗口 GPU 画面时 PixelCopy 端点报错，因而现场弹框采用用户目视记录。没有记录路径、正文或游戏存档。正式实施见[Plan](../../../plans/desktop/APP-WINDOW-RESIZE-PLAN.md#切换空间时承接已启动的首窗)。

### Shared 融合版画面缩在左上角

2026-11-18 20:58（UTC+8），用户通过 Shared Space 启动后观察到游戏画面靠左上，右边和下边透明。当前游戏真实纹理 1920×1080，系统外框 2157×1246，宿主 Surface 与渲染目标 2151×1243。合成器日志显示重新协商后保留左上正文，最终提交的 Wayland 内容约 1542×891 逻辑像素，宿主仍持有初始较大固定 Surface。Shared 旧逻辑仅把已提交帧用于显示就绪，并把含透明内衬的整个 Surface 显示到窗口。根因位于宿主的正文投影，1080p 游戏帧已经真实输出。

修复采用已有原生帧回执的正文矩形，将正文等比放入当前 Shared 窗口区域，保持 Surface 分配与 GPU 生产路径。鼠标、输入法与截图沿同一正文和像素换算。覆盖带右下透明内衬与非零起点的规格源码已编译。Debug、模块边界及静态通过，用户游戏退出后保留数据仅安装，同一包包含 Full 首窗交接修复。未主动启动或执行运行测试，首窗填充、拖角及输入待用户复验。[实施 Plan](../../../plans/desktop/APP-WINDOW-RESIZE-PLAN.md#shared-固定-surface-的可见正文)。


## 2026-12-02 32位应用启动的异常信号

魔女的夜宴2023.07.21-1在用户手动安装成功后，正常入口与随后获准的一次诊断均未出窗并退出1。诊断记录905次trap=-1及异常栈溢出，操作和清理见[设备记录](../../../evidence/games/compatibility.md#魔女的夜宴打开无响应)。[Wine上游MR11737讨论](https://list.winehq.org/hyperkitty/list/wine-gitlab%40list.winehq.org/message/CM7KZDEKOIGZBMHKVNWCRMT4DABG3T2W/)报告QEMU用户态合成信号上下文缺失trap number导致32位模块加载异常；[QEMU10.0.13信号帧源码](https://github.com/qemu/qemu/blob/v10.0.13/linux-user/i386/signal.c)读取当前exception_index，[CPU循环](https://github.com/qemu/qemu/blob/v10.0.13/linux-user/i386/cpu_loop.c)另行投递异常。与当前日志机制一致，仍需确认具体异常来源及上下文生命周期；不能用固定trap值或把读写异常一律伪造为读来宣称修复。优先公共QEMU信号ABI修正，保持真实异常、错误码、权限及现有GPU/INT80路径；针对性验证需区分真实同步故障与普通异步信号、实际32位初始化和原64位运行。当前授权仅一次启动已用完，未制作或发布新Wine补丁，未修改prefix；下一轮公共运行时改动及专项验证须明确安排。


用户后续要求实施支持并明确只制作本地候选。锁定源码确认accel/tcg/cpu-exec.c在返回trap后将exception_index置-1，而linux-user/i386/signal.c构造帧仍读取该字段；linux-user/i386/cpu_loop.c具有实际trap返回值，故0010在真实同步异常入队时记录该值，在建立对应帧时读取，不为普通异步或通用强制信号推断trap。错误码、真实地址及信号类别保持。QEMU新候选静态构建成功，完整成品Wine261202本地219443200字节；运行时5763个文件/链接仅QEMU与ICD版本路径变化。当前未发布，正式选择仍261112-3，未构建或安装APK、未执行设备测试。[实施Plan](../../../plans/runtime/WINE-X86-SIGNAL-PLAN.md)


用户明确要求本地安装后，专用Debug APK和缓存中的本地传输包沿正常摘要、合约及维护事务完成安装。13:23:41能力终态ok，Host和Guest均为261202、无pending，通用261125及旧Wine目录保留；未代用户启动游戏或重新初始化Prefix。正式GitCode清单不变，未上传。具体本地部署及回执见[Plan](../../../plans/runtime/WINE-X86-SIGNAL-PLAN.md#用户授权本地安装)。

## Wine261202-2冷安装来源版本错误

2026-12-04 Swan 6.3.0、Android 16/API 36。用户授权清空普通SpatialStudio，备份Guest HOME 315701609字节并核对归档。清空后确认rootfs及Wine记录和私有缓存为空。使用临时Debug账户入口初始化固定rootfs和通用261125，然后覆盖回公开清单的标准Debug APK。应用中心安装魔女的夜宴前读取Wine未安装的能力状态，经正常确认，从GitCode匿名下载219627520字节的261202-2。读取HTTP 200且完成传输。13:17:48.970进入Wine apply，约22毫秒退出1，verify未执行且未提交Wine目标版本。

对照已发布包的apply.sh和verify.sh，两者均遗留生成模板的261202-1单一来源判断，实际首次安装来源为260815。Python步骤本来按patch.json列出的全部来源和目标、步骤核对。此前本地实测确实从261202-1升级到261202-2，覆盖未涉及未安装基线。本轮保持实际失败和pending，修正版本使用同一份配方声明核对完整包来源。旧发行附件按不可变版本保留。

用户随后要求清空普通SpatialStudio当前数据并亲自重新安装。261204在主机隔离目录通过空环境及全部九个声明来源的apply与verify，并通过GitCode匿名完整下载复核。Debug组装、模块边界、APK唯一Wine直链和摘要核对均通过。Debug APK SHA-256 b17d366898242f9331890eb2111675df6cbf2637e098357c8864f342d7929077，覆盖安装后14:20执行pm clear成功。只读确认APK保留、基础Linux、Wine版本及pending和私有下载均为空、进程未启动。首次安装与游戏运行由用户复验。

---

[上一节：能力、供给与初始化](setup.md)
