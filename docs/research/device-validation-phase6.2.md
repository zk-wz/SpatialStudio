# Phase 6.2：统一设置与环绕工作区验证

本分册区分设置的主机/模拟器证据与空间端点的目标设备证据。W0、环绕六槽、端点
迁移、头显与 Release 尚未证明；Phase 6.1 的 ARM 事务和窗口关联 Gate 不因此关闭。

## §A 应用中心偏好持久化（2026-10-03）

### 范围、资料与停止线

按 phase-6.2 §1.1/1.2 先做不依赖 W0 的 W1/W6 子集：home.startPage 与
store.defaultCategory。成功线是版本化存储、按字段恢复、串行保存、失败反馈和实际
冷启动消费；不开放没有真实消费者的工作区/外缘/终端配置。既有 Linux 环境、终端、
媒体、基准和诊断仍由原页面实现，设置增加“Linux 环境与工具”入口，不复制后端。

按 pico-spatial-sdk/spatial-app-deployment skill 审核既有 Host 产品能力边界和共同
契约。本轮不新增 PICO 窗口/Surface/输入端点，不修改 SDK/BOM，不作 Augment 声明；
也不提升应用兼容等级。沿用 Phase 6.1 §AG 的 PICO 资料边界，无新的 PICO 行为推断。

2026-10-03 查阅 [Android AtomicFile API](https://developer.android.com/reference/android/util/AtomicFile)
及 [Android 16 分支实现](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android16-release/core/java/android/util/AtomicFile.java)
（后者浏览工具失败，WSL HTTPS 的 format=TEXT 成功读取）。AtomicFile 不自带锁，部分
同步/重命名失败只记录平台日志。因此仓库用单一 Mutex 串行访问，写入显式 fd.sync，
finishWrite 后读回比较，再发布新偏好；该方案未声称证明突然断电下的完整持久性。
[Compose 状态保存文档](https://developer.android.com/develop/ui/compose/state-saving)
用于区分临时导航 SavedState 与长期偏好文件；官方 API 说明不替代 PICO Activity 恢复实验。

### 实现与消费追踪

SettingsRepository 由 AppGraph 注入，Application scope 管理，IO dispatcher 执行
读写。schema v1 使用独立私有 settings-v1.json，16 KiB/8 层解析边界；无文件时使用
默认值但不自动落盘。已知字段的损坏/未知值按项默认并记录固定错误类别；未知 schema 保留
原文件且只读。相同 schema 的未知字段随保存保留，加载错误不默默覆盖原数据。
保存失败保持已发布偏好，UI 有明确重试反馈；按类别恢复默认不改另一项。

|设置|定义者→传输→消费者|恢复与生效边界|
|---|---|---|
|home.startPage|AppPreferences/SettingsRepository → StateFlow → AppCenter 的 navigator 初值|等待 IO 加载后初始化；新建应用中心状态默认已安装，可选发现；已有 SavedState 导航优先|
|store.defaultCategory|AppPreferences/SettingsRepository → StateFlow → AppCenter 的 category 初值 → DiscoverPage|新建页面状态使用保存值；当前筛选不被设置保存打断；已验证筛选仍默认开启|

UI 使用原应用中心设置路由，新增应用中心偏好与旧工具入口。设置文件不涉及
rootfs/home/foot，不写空壳窗口模式值；requested/effective 的空间迁移模型、其它
必需设置与统一分类/搜索仍待实施，W1/W6 不标为完成。

### 主机验证

app 45 项、模块边界和 assembleDebug 通过。新增 8 项覆盖无文件、单字段回退与
未知字段保留、保存失败/重试/重新读入、80 次交错字段保存、未知 schema 只读、
读取失败保护/重试、损坏/超限输入、按类别恢复默认。日志 tmp/app-preferences-build.log。
沿用工程已有 orgjson 版本增加 app 测试依赖，没有新增产品库或升级 Kotlin/协程/PICO。

### 安装失败与恢复

最终 Debug APK SHA-256：
`cbd75c1f8efe275c963e9edd554acca48591c05e2cbad4d9d501512536631eaa`。
用户指定的 PICO OS 6.1 / Android 16 x86_64 模拟器上，同签名保留数据卸载后 install -r
仍报 INSTALL_FAILED_INSUFFICIENT_STORAGE。不能将卸载返回成功当作安装成功。

按 Phase 6.1 已验证的局部备份流程，仅备份本应用 rootfs usr/lib、usr/bin 下 180 个
普通单链接文件，共 944541813 bytes；本地内容 hash/尺寸和原文件元数据全部核对后
才临时移出。普通 adbd 安装成功，启动前逐个恢复并验证 hash/尺寸/mode/UID/GID/mtime/
SELinux 标签/链接数。ctime 和读取造成的 atime 变化未还原。随后恢复非 root adbd，
核实 pm path 后才开始测试。没有清除 app 数据、rootfs 或 Linux home，没有移动其它
应用/系统文件。文件数不是正式安装策略或空间阈值，后续需按现场容量重新判断。

最终已装 APK smoke（未重复安装）15.6 秒通过：安装 SHA、targetSdk/ABI/Debug
receiver、生产 rootfs/AppStream probe、原 rootfs 安装时间及 home 32 KiB 保留。
报告 tmp/app-preferences-smoke-report.md。安装失败与恢复分别见
tmp/app-preferences-install.log、tmp/app-preferences-recover-install.log；逐文件记录仅留
在忽略的 tmp/app-preferences-recovery-record.json。本地 901 MiB 备份已在恢复核对后
删除。默认含安装 smoke 与完整 ARM --full 没有在本轮执行。

### 模拟器交互与恢复验证

使用 Tab/Enter 驱动真实产品 UI，先从 accessibility 树确认焦点控件再激活；没有
使用猜测坐标。首轮 10 项断言通过：无旧文件默认已安装、发现/办公实际写入、保存
不跳转当前页、冷启动消费两个偏好、默认已验证筛选不放开、真实写入失败有反馈、
旧文件和已选值保留、恢复默认实际保存、旧 Linux 运行时入口可达、默认值再次冷启动
生效。写失败通过本应用设置文件的 .new 临时目标冲突制造，只影响该文件；故障项
随后移除，不改系统目录权限。日志 tmp/app-preferences-ui.log，报告
tmp/app-preferences-ui-report.txt。

第二轮 6 项断言通过：坏启动页回退已安装、有效办公分类保留、加载不改坏字段原文件；
未知 schema 有说明、控件禁用、原文件保持。测试在 app 停止后替换本轮新建的设置
文件，结束恢复原始默认偏好并冷启动；没有改用户 Linux 配置。日志/报告
tmp/app-preferences-recovery-ui.log、tmp/app-preferences-recovery-ui-report.txt。

最终设置为已安装/全部分类，rootfs READY、原安装时间、home 32 KiB 和非 root adbd
再次核对通过。临时设备 XML、.new 故障目录、本地一次性脚本与 XML 均已清理，保留
报告和必要恢复记录。没有新增测试应用、Linux 软件或模型下载。

### 未证明与下一步

本轮证明的是两个 Host 偏好的模拟器范围，不代表 Phase 6.2、W1/W6 或 Release 完成。
真实 Activity 重建后的整个页面恢复、坐标/手柄点击、头显布局可读性、突然断电、
存储设备失效后的持久性仍未证明。设置分类/搜索、主题/字号、终端托管配置、外缘及
工作区 requested/effective 尚待实施；不得用本轮数据模型冒充这些配置已有消费者。
S6 ARM 事务/launch→WindowId 关联和 W0 继续开放。

Debug 构建与常规安装/smoke（需足够安装空间；本轮实际是独立恢复安装后 smoke）：

```bash
source tools/activate-host.sh
(cd SpatialStudio && GRADLE_USER_HOME=../tools/gradle-home ./gradlew :app:testDebugUnitTest checkModuleBoundaries :app:assembleDebug --console=plain)
bash scripts/install-linux.sh --configuration Debug --serial '<指定模拟器>'
bash scripts/smoke-device-linux.sh --configuration Debug --serial '<指定模拟器>'
```

Release 未由 agent 安装或测试，由用户使用正式 keystore：

```bash
source tools/activate-host.sh
(cd SpatialStudio && GRADLE_USER_HOME=../tools/gradle-home ./gradlew assembleRelease)
bash scripts/install-linux.sh --configuration Release --allow-data-reset --serial '<指定模拟器>'
bash scripts/smoke-device-linux.sh --configuration Release --serial '<指定模拟器>'
```

签名冲突换装会清 app 数据（含设置）、rootfs 和 Linux home，需备份并重新供给，不能
把换装当作原地设置迁移验证。Release smoke 主要检查 targetSdk/ABI、无调试 probe、
非 DEBUGGABLE，不覆盖设置迁移、头显显示/输入、空间布局与长期共存。


## §B 设置分类、工具入口与任务状态（2026-10-03）

### 范围与停止线

继续 §1.2 的独立设置切片：将既有管理动作按真实目标分类，并提供静态搜索；媒体也从
已安装页可进入，更新跳转共享事务页。媒体扫描、基准部署、诊断导出由 Application
持有单飞状态，切页不取消任务、不丢终态；进程重启不重放操作。不新增应用、SDK、
Surface 或空间模式，也不改变 rootfs 安装、会话停止和终端启动的底层行为。
危险操作确认与事务/会话前置协调仍需下一切片处理，不能视为 §4.3/W6 已闭合。

查阅 [Kotlin CoroutineScope 官方说明](https://kotlinlang.org/api/kotlinx.coroutines/kotlinx-coroutines-core/kotlinx.coroutines/-coroutine-scope/)
确认 scope 生命周期与取消传播边界；在线页面版本为 1.11.0，工程仍固定 1.8.1，
本轮没有升级依赖。所用 scope/launch/StateFlow 行为由工程固定版本测试验证。
PICO 资料边界沿用 §A；没有据模拟器 UI 推导新的 PICO 窗口或生命周期事实。

### 实现与主机验证

设置目标包括启动页、发现默认分类、共享更新页、环境安装、会话管理、终端、媒体、
诊断、性能基线及窗口调试。搜索只索引这些目标的静态名称/说明，输入限制 80 字符，
多词按 AND 匹配；不搜索用户文件或日志。设置选择/查询由应用中心 SavedState 保存。
媒体扫描与诊断结果通过 AppGraph 的 RuntimeTools 快照传给界面，操作仍调用既有服务。
每类工具独立单飞，token 防迟到完成污染，异常正文不进入 UI 任务状态。

app 53 项测试、模块边界和 assembleDebug 通过；新增 8 项覆盖搜索/路由和工具重复
点击、视图取消、失败保留结果及重试、执行前取消、任务互不影响。日志
`tmp/settings-navigation-build.log`。不把这些主机测试写成真实 Activity 重建证据。

最终 Debug APK SHA-256：
`033821292a04a9b181785bd3477511278b4433522fcbe17f47e0cb48ea21c78a`。

### 安装失败、恢复与 smoke

指定 PICO OS 6.1 / Android 16 x86_64 模拟器首轮 install -r 仍报空间不足。
同签名 `pm uninstall -k` 保留数据后，等待存储释放，普通非 root 安装重试成功；
本轮没有移走 rootfs 文件、使用 root 或清 app 数据。安装与恢复日志分别为
`tmp/settings-navigation-install.log`、`tmp/settings-navigation-keep-data.log`、
`tmp/settings-navigation-reinstall.log`。
已装 APK smoke 15.0 秒通过，安装 hash、targetSdk 36/ABI/Debug probes、生产
rootfs/AppStream probe、原 rootfs 安装时间与 home 32 KiB 保留均通过；报告
`tmp/settings-navigation-smoke-report.md`。未跑默认重复安装 smoke 或 ARM --full。

### 交互失败与排查

首轮从媒体切到设置时，uiautomator 返回 null root，流程中断。应用仍存活，进程日志
未见 FATAL/ANR，实际截图可见设置页；稍后重试恢复读取。增加最多三次有界重试，
不把短暂 accessibility 不可用写成产品崩溃或已定位的 PICO 根因。
后续测试先因期望文案“全部”与真实“全部分类”不一致中止，核对产品标签后修正测试。
搜索输入 rootfs 时中文输入法实际交付 root'f's，界面树可复核；这轮无匹配不能作为
查询 ROOTFS 的结果。清除组合文本并输入大写 ROOTFS 后已命中真实环境入口，但
结果按钮激活受重复 null root/输入焦点影响，未完成这一条端到端断言。一次 Back
尝试返回了模拟器桌面，随后重新启动应用继续通过分类路径测试，没有清数据。
分类侧栏下半部分需显式 Page Down 才能读取目标文本；单纯 Tab 经过屏外条目时不能
据空标签定位，循环经过顶部条目还会再次改变滚动位置。加入屏外焦点滚动以及按树中
顺序反向 Tab 后继续，不能将 Tab 遍历成功与头显滚动体验等同。原始失败日志均保留，没有以新一轮
成功覆盖失败事实。

### 已验证交互

已安装页“本地视频”可达，实际空库扫描返回“未找到视频”，离开媒体进入设置再返回
保留扫描结果。启动页和默认分类的现有已选值可读；环境安装显示 READY，会话状态与
终端启动入口保留。性能基线部署入口可达但未执行。诊断导出实际完成，高级窗口明细
可达，返回诊断分类仍保留导出结果；未触发打开/关闭窗口探针。
最终工具分轮还通过共享更新页跳转、关闭设置后重新进入保留导出结果、设置媒体快捷
入口、返回已安装；真实导出 ZIP 的 CRC、manifest.json 与 logs/ 结构校验通过。
测试 ZIP 及对应 MediaStore 行已删除，设备临时 XML、本地一次性脚本/截图/XML/ZIP
也已清理。最终 rootfs READY、原安装时间、home 32 KiB、INSTALLED/ALL 偏好和
非 root adbd 均核对保留；没有新增基准文件、测试应用或视频夹具。
报告 `tmp/settings-navigation-ui-report.txt` 与 `tmp/settings-navigation-cleanup-report.txt`。
原始记录位于 `tmp/settings-navigation-ui.log`、`-resume.log`、`-final.log`、
`-search.log`、`-export.log`、`-tools.log`、`-tools-final.log` 与 `-diagnostics.log`。
这些分轮结果不能拼成一次无中断全旅程，搜索结果激活仍按上节保留未证明。

### 未证明与用户 Release 验证

模拟器不能执行 ARM ptrace PRoot，本轮不执行包更新、终端/会话实际启动、基准运行或
rootfs 重装；这些操作迁移入口不等于底层 Gate 新增通过。真实长任务 Activity 重建、
头显/手柄布局输入、非空视频播放、GPU 和办公共存性能仍未证明。S6、W0、W1/W6
整体保持开放。Release 未安装/未测试，用户构建、安装、smoke 命令见本分册 §A；
同样需要正式 keystore，签名换装清设置/rootfs/home，需备份与重新供给。
Release 静态断言不覆盖本轮分类交互、头显目视或长任务恢复。


## §C 维护操作前置：停止退出观察与失败态清理（2026-10-03）

### 失败现象、排查与停止线

审计 §4.3 的重装/会话操作发现三处直接阻碍可靠前置检查的问题：原停止逻辑在
withTimeoutOrNull 内调用阻塞 Process.waitFor，不能靠协程取消打断；强杀后再次
无界 waitFor；FAILED 的 onStopRequest 被拒绝后直接返回 true，并未清理/收敛。
这是源码审计发现，未宣称在本轮 ARM PRoot 上复现过无限等待。
成功线是退出观察可取消、有两段等待上限，未证退出不发布 STOPPED、不丢进程句柄，
FAILED/STOPPING 可重试且旧进程未退出不能被新 session 覆盖。

2026-10-03 核对 [Android Process API](https://developer.android.com/reference/java/lang/Process)
与 [Java 17 Process 说明](https://docs.oracle.com/en/java/javase/17/docs/api/java.base/java/lang/Process.html)：
无参数 waitFor 等待线程直至退出，强杀调用返回不等于已退出，isAlive 可以观察是否仍
运行。工程 minSdk 35/targetSdk 36 支持所用方法。选择 isAlive + delay 的协作等待，
而非在单 actor 上调用带 timeout 的阻塞等待，以便让 actor 其它任务仍有机会执行。
Kotlin 取消文档与 Android 16 libcore 页面尝试浏览未取得正文，未用这两页作新的
平台实现结论；实际协程取消行为由工程固定版本测试。未新增 PICO API 或窗口协议。

确认窗口/事务和重装互斥还不能只靠读取快照：RootfsManager.installMutex 与
RuntimeSupervisor.gate 分属两层，检查后仍可能开始新的启动/供给/包事务。此轮先修
停止观察这个基础模块；后续须定义跨入口的维护所有权，不能把确认弹层当作互斥锁。

### 修复与消费者

SessionProcessStop 使用正常退出 10 秒、强杀后退出观察 2 秒；取消继续传播。
超时或异常返回未证退出，supervisor 保留 STOPPING、句柄与尚未完成的请求，不
发布成功；再次停止继续尝试。FAILED 进入 STOPPING 并实际清理，只有退出可观察
才收敛。新启动在旧进程仍活着或查询失败时被拒绝；普通 FAILED 且已退出仍可重启。
会话页面为 FAILED 增加“停止并清理会话”，为 STOPPING 显示“重试停止会话”。
未新增自动停止/自动重装，也没有默默清用户 Linux 文件。

### 主机与模拟器证据

supervisor 28 项、app 53 项、模块边界和 Debug 构建通过。新增 7 项进程测试及
1 项状态机测试覆盖正常退出/同调度器其它协程可继续执行、强杀后真实观察、拒绝强杀后超时、
取消传播、迟到退出后重试、异常、宿主真实 sleep 进程、FAILED 所有权与重启门。
首轮新 JUnit 方法因推断出非 Unit 返回类型而被拒绝，明确 Unit 后通过；这属于
测试定义错误，不是产品退出实验。日志 `tmp/session-stop-build.log`。

新版 APK SHA-256：
`1dfd24ebdd5d0b4b531ca65929791c3a01954f09e50820aa6e04da1c4c94f9ba`。
指定模拟器仍为 PICO OS 6.1 / Android 16 x86_64。覆盖安装先报空间不足；同签名
pm uninstall -k 保留数据后等待回收，再普通安装成功，没有移走 rootfs、root adbd
或清 app 数据。日志 `tmp/session-stop-install.log`、`-keep-data.log`、`-reinstall.log`。
最终已装 smoke 17.0 秒通过，安装 hash、targetSdk/ABI/Debug receivers、生产
rootfs/AppStream probe 和原 rootfs 安装时间/home 32 KiB 均通过；报告
`tmp/session-stop-smoke-report.md`。未跑默认再次安装或 ARM --full。

临时 Java/Dex harness 通过 app_process 加载已装 APK 中的实际 SessionProcessStop
与 SessionStateMachine，创建自己的 /system/bin/sleep 子进程，9 项断言通过：正常
退出、强杀、强杀等待小于 3 秒、进程确实不再存活，以及未证退出/STOPPING 拒绝
重启、失败清理后允许启动。它以 shell UID 执行 Android Process API，不能冒充 app
UID 的 ARM PRoot 清理、ptrace 或后代进程回收 Gate。报告
`tmp/session-stop-android-process-report.txt`。

产品整合测试最初预期原状态为 STOPPED，但读到真实 FAILED/PID 0，因此前置断言
失败且未改文件。随后直接复用原 FAILED 现场：重开应用保持 FAILED，现有 Debug
STOP_SESSION receiver 实际进入生产 supervisor 并收敛 STOPPED，再次停止保持幂等，
4 项通过。没有构造 PRoot 会话或注入状态文件；最终日志里残留的“注入”是旧测试
标签，报告已澄清。原始失败/通过日志分别为 `tmp/session-stop-recovery.log`、
`tmp/session-stop-recovery-final.log`，报告 `tmp/session-stop-recovery-report.txt`。

### 未证明、下一步与清理

两段等待上限不等于整个 stop 链硬时限：控制 socket 写入/flush/close、文件持久化、
OS 强杀调用本身仍需单独覆盖。真实 PRoot/其后代清理、GPU/窗口共存、失败停止按钮
的 UI 点击、头显及 Release 未证明；不得把这轮结果当安全重装、W6 或 S6 完成。
下一步继续确认影响范围、包事务/启动/供给的跨入口维护协调及真实消费者验证。
本轮未重装 rootfs、未执行包更新。最终 rootfs READY/原安装时间、home 32 KiB、
INSTALLED/ALL 偏好和非 root adbd 保留，会话为 STOPPED/PID 0。
临时 Dex、Java/class 目录、设备文件及一次性脚本已删除，保留测试报告；清理结果
`tmp/session-stop-cleanup-report.json`。

Debug 复验：

```bash
source tools/activate-host.sh
(cd SpatialStudio && GRADLE_USER_HOME=../tools/gradle-home ./gradlew :runtime-supervisor:testDebugUnitTest :app:testDebugUnitTest checkModuleBoundaries :app:assembleDebug)
bash scripts/install-linux.sh --configuration Debug --serial '<指定模拟器>'
bash scripts/smoke-device-linux.sh --configuration Debug --serial '<指定模拟器>'
```

Release 本轮未安装/测试，由用户配正式 keystore 后执行：

```bash
source tools/activate-host.sh
(cd SpatialStudio && GRADLE_USER_HOME=../tools/gradle-home ./gradlew assembleRelease)
bash scripts/install-linux.sh --configuration Release --allow-data-reset --serial '<指定模拟器>'
bash scripts/smoke-device-linux.sh --configuration Release --serial '<指定模拟器>'
```

签名冲突换装会清设置、rootfs/home，需先备份、随后重新供给。Release smoke 主要断言
目标 SDK/ABI、无 Debug receiver、非 DEBUGGABLE，不覆盖本轮退出观察故障矩阵、头显
目视/输入、保存对话框、长期共存或整个 PRoot 后代生命周期。


## §D rootfs 使用权与独占维护（2026-10-03）

### 问题、资料与范围

沿 §C 继续检查维护竞争：原 installMutex 只覆盖安装本身，supervisor 的 gate 不与
它共享；离线 provision/staging 甚至不要求运行会话。因此“读取 STOPPED/没有事务”
再重装，不能排除随后开始的会话与 Host 写入。重复强制安装还会在 Mutex 后排队，
产生用户未预期的迟到重装。本轮目标是在真实文件操作之前决定共享使用/独占维护，
并把使用权覆盖到整个会话寿命及所有 GuestProvisioner 写入入口。

查阅 [Java 8 AutoCloseable](https://docs.oracle.com/javase/8/docs/api/java/lang/AutoCloseable.html)
和 [Kotlin use](https://kotlinlang.org/api/core/kotlin-stdlib/kotlin/use.html)。AutoCloseable
本身不强制幂等，工程凭证主动保证重复 close 无副作用；use 覆盖正常/异常释放。
Kotlin 在线页显示 2.4，工程没有据此升级依赖，固定依赖上的取消释放由测试验证。
本轮没有新增 PICO/窗口协议，也不变更 SDK/BOM 或应用兼容等级。

### 定义者、消费者与生命周期

RootfsManager 独有 RootfsAccess：共享使用凭证可并存，安装/启动恢复需要独占。
凭证持有期间不持 JVM monitor；只在取得/关闭时同步计数，因此可以跨 suspend 或
线程释放。忙时返回现有 4012，既不读资产、不修改安装状态，也不排队。重复关闭
幂等，不允许误释放另一个消费者的占用。启动恢复遇占用直接拒绝，不能边使用边清理。

- supervisor 在 rootfs 校验、guest-init 重 stage 和 spawn 之前取使用权，运行期间
  保留。没有产生活进程的准备失败释放；进程活着或存活未知继续持有。正常停止/重试
  确认退出后释放；FAILED 后下次启动也先确认旧进程退出，再释放旧使用权并重新取得。
- GuestProvisioner 的离线供给、测试客户端 staging、GPU probe staging、GPU 供给
  和 keyring 准备五个公共入口，均在进入原逻辑前取使用权，覆盖等锁与整个操作，
  最终用 use 释放。独占维护期间返回 false，不先访问目录/读写资产。
- rootfs 安装移到 Application 级 RuntimeTools 单飞任务；真实后端仍调用原
  RootfsManager.install。UI 显示进行中、忙碌拒绝/失败/取消/完成，终态跨切页保留。
  这不等于已加重装确认，不能把按钮禁用当作后端锁。

这些是进程内的 rootfs 使用权，不是跨进程文件锁、pacman 写锁或只读锁；多个正常
使用者之间仍按各模块原有锁协调。它不证明 PRoot 后代均随父进程退出，也不替代
停止前的包事务/窗口确认。catalog 读取/安装后刷新与高级恢复 UI 仍须下一步闭合。

### 主机与模拟器验证

rootfs-manager 36 项、supervisor 28 项、app 53 项测试，模块边界与 Debug 构建
通过。新增 rootfs 7 项覆盖多个使用者/重复关闭、取消和异常释放、跨线程排斥、
强制安装在资产/状态写入前拒绝、安装内新使用和重复请求被拒绝、启动恢复互斥。
测试日志 `tmp/rootfs-access-build.log`；本轮 JVM 临时目录显式设在项目 tmp 内。

Debug APK SHA-256：
`f0cc9cce5406a60d6fd3e7347ca51ac24b9adc9dfdb14e46b6c13d2f9a6e2e1b`。
仍只用指定 PICO OS 6.1 / Android 16 x86_64 模拟器。首次覆盖安装因空间不足失败，
同签名 pm uninstall -k 保留数据后普通安装成功，没有 root、移动 rootfs 或清数据。
日志 `tmp/rootfs-access-install.log`、`-keep-data.log`、`-reinstall.log`。

临时 Java/Dex harness 从已装 APK 加载生产 RootfsManager、RuntimeSupervisor 和
GuestProvisioner，用单独空目录作夹具；反射仅把测试进程与凭证接到 fixture supervisor，
不访问实际 app rootfs。首轮 12 项通过，补上消费者拒绝后最终 19 项通过：正常准备
失败释放、真实 Android sleep 进程阻止重装/强杀后释放、模拟拒绝强杀继续占用、
迟到退出重试释放，以及五种供给和 start 在独占期间于目录访问前拒绝。全部安装尝试
被测试要求拒绝，extractor/openAsset/move 回调一旦执行就失败；没有实际提取 rootfs。
报告 `tmp/rootfs-access-android-report.txt`、`tmp/rootfs-access-android-final-report.txt`。

harness 最初编译因模块 jar 路径和 Kotlin value-class Java 访问方式错误失败；后续
Java 泛型推断也需显式 Boolean，修正后才运行。它验证的是 shell UID 的独立夹具及
生产代码分支，不冒充实际应用中 ARM PRoot/活跃 pacman 的并发重装 Gate。

最终已装 APK smoke 16.4 秒通过，hash、targetSdk/ABI/Debug receivers、生产
rootfs/AppStream probe、原安装时间和 home 32 KiB 均通过；报告
`tmp/rootfs-access-smoke-report.md`。不是默认再次安装 smoke，也未运行 ARM --full。
最终 rootfs READY、原安装时间、home、INSTALLED/ALL 偏好和非 root adbd 均核对
保留。临时 Java/Dex/class、设备夹具目录和一次性 smoke 脚本已删除，保留报告；
清理结果 `tmp/rootfs-access-cleanup-report.json`。

### 未证明与下一步

本轮不重装现有 rootfs，不执行 ARM 会话/GPU/包升级。真实 PRoot 与后代的使用寿命、
供给长事务与重装竞争、UI 拒绝信息的端到端点击、重装成功后 catalog 刷新与头显/Release
均未证明。下一步继续重装影响确认、停止前的事务/窗口协调，以及安装结果的目录刷新；
不能据使用权模块通过就标记 §4.3、W6、S6 或 W0 完成。

Debug 构建/安装/smoke：

```bash
source tools/activate-host.sh
(cd SpatialStudio && GRADLE_USER_HOME=../tools/gradle-home ./gradlew :rootfs-manager:testDebugUnitTest :runtime-supervisor:testDebugUnitTest :app:testDebugUnitTest checkModuleBoundaries :app:assembleDebug)
bash scripts/install-linux.sh --configuration Debug --serial '<指定模拟器>'
bash scripts/smoke-device-linux.sh --configuration Debug --serial '<指定模拟器>'
```

Release 未由 agent 安装/验证，用户命令：

```bash
source tools/activate-host.sh
(cd SpatialStudio && GRADLE_USER_HOME=../tools/gradle-home ./gradlew assembleRelease)
bash scripts/install-linux.sh --configuration Release --allow-data-reset --serial '<指定模拟器>'
bash scripts/smoke-device-linux.sh --configuration Release --serial '<指定模拟器>'
```

需正式 keystore；签名冲突清设置/rootfs/home，须备份后换装并重新供给。Release smoke
主要断言 targetSdk/ABI、无 probe receiver、非 DEBUGGABLE，不验证维护竞争、头显
目视/手柄输入、未保存文档处理或长期共存。


## §E 安装确认、高级恢复与目录刷新（2026-10-03）

### 问题、依据与停止线

§D 拒绝并发重装后，入口仍一键执行，且成功后未主动重建应用目录；刷新出错若复用
安装按钮重试，会再次替换 Linux 系统树。本轮要求显式确认、取消无安装副作用、
迟到/重复确认拒绝，并把已安装成功和目录刷新失败分开，重试只读目录。

核对 RootfsManager.switchTo/provision/ensureIdentityDefaults 与 RootfsPaths：安装
替换系统树并删除成功切换后的 backup；home 独立保留，但托管 mpv 配置会更新、旧
托管 Chromium flags 会清理。因此确认不能笼统承诺 home 所有配置不变。确认文案明确
软件/系统配置重置、home 文档保留与托管配置更新，并提醒备份及先停止会话。
这些是实现边界，不是本轮执行完整重装后的新设备事实。

查阅 [MutableStateFlow.compareAndSet](https://kotlinlang.org/api/kotlinx.coroutines/kotlinx-coroutines-core/kotlinx.coroutines.flow/-mutable-state-flow/compare-and-set.html)：
原子比较基于 equals，方法可跨协程并发调用。在线文档 1.11.0，工程仍固定协程 1.8.1，
用请求令牌加状态 CAS 防重复/迟到动作并在固定版本验证，没有升级依赖。
UI 复用原页面内的 Text/Button，无新 PICO 弹窗、Surface 或焦点 API；不新增 SDK 事实。

### 实现与消费者

RootfsInstallWorkflow 由 RuntimeTools/Application 持有。request 只进入 CONFIRMATION，
不读资产、不安装；confirm 必须匹配当前 request token 和确认状态。取消确认、旧确认、
重复确认不会执行安装。进程重启不重放确认/安装，切页保留流程状态。

环境安装页 READY 时引导到“Linux 环境 → 高级恢复”，那里显示重装及影响确认。
安装正在实际提取时仍调用原 cancelInstall，取消提取不是“回滚已完成的安装”的承诺。
安装成功进入 REFRESHING；失败保留 REFRESH_FAILED，设置页和应用中心均显示
“安装已完成、目录刷新失败”，只提供 retryRefresh，不再调用安装回调。安装结果异常
不能假定毫无副作用，显示结果未确认，再次安装必须走新的确认。

CatalogStore 的全部 refresh（包括启动卡片前刷新）通过注入 RootfsManager 使用权
覆盖读取期间，维护独占时拒绝扫描。refreshAfterRootfsChange 在同一目录锁内先清
旧 installed/discover 快照、递增 generation，再读取新树；若刷新失败，旧卡片不继续
冒充已安装。重试重新刷新目录，不安装、不提交包事务。app 注入真实使用权，catalog
模块只依赖回调接口，没有反向依赖 rootfs-manager。

### 主机与模拟器验证

app 60 项、app-catalog 50 项、模块边界和 Debug 构建通过。新增 7 项流程测试覆盖
确认/取消/过期令牌、重复确认、刷新失败只重试读取、安装拒绝/取消不刷新、执行前取消
不会永久运行、刷新取消保留已安装事实、异常后不能未经确认重试；新增 2 项目录测试
覆盖失效清除、维护拒绝、重试后不残留已删软件与异常释放使用权。
首轮异常释放测试把故障注入到允许降级的可选精选 JSON，未抛异常导致断言失败；
改为不可用配置路径供应器后验证了真正异常路径。未为测试更改产品原有可选资料降级。
日志 `tmp/rootfs-confirm-build.log`，JVM 临时文件使用项目 tmp 目录。

Debug APK SHA-256：
`8b57b23db24604f288848103d57957e43800c6be87d577cd7e134c6ab1b2ce1d`。
只用指定 PICO OS 6.1 / Android 16 x86_64 模拟器。覆盖安装仍先因空间不足失败；
同签名 pm uninstall -k 保留数据后普通安装成功，没有清 app 数据或移走 rootfs。
日志 `tmp/rootfs-confirm-install.log`、`-keep-data.log`、`-reinstall.log`。
已装 Debug smoke 16.4 秒通过，hash/targetSdk/ABI/Debug receivers、生产
rootfs/AppStream probe、原安装时间和 home 32 KiB 保留；报告
`tmp/rootfs-confirm-smoke-report.md`。未跑默认再次安装或完整 ARM --full。

独立 Java/Dex harness 通过 app_process 加载已装 APK 的实际 RootfsInstallWorkflow，
注入计数安装回调及一次失败的刷新回调，10 项通过：请求/取消不安装、过期确认无效、
单次确认只安装一次、刷新失败单列、重试只刷新一次且不重装。报告
`tmp/rootfs-confirm-android-report.txt`。这验证 APK 中的流程状态机，不是实际提取器、
rootfs 成功替换或真实目录故障的设备 Gate。

真实 UI 用 accessibility 确认焦点后 Tab/Enter 操作，点击白名单明确排除最终“确认安装”。
8 项通过：确认可达、系统重置/home 托管配置说明可见、请求不改变 rootfs 状态、离开
返回保留待确认、取消反馈明确且状态文件内容不变、普通环境页引导至高级恢复。最后
返回应用中心。模拟器间歇 null root 沿 §B 用最多三次有界重试恢复，未绕过确认或用
猜测坐标触发动作；日志 `tmp/rootfs-confirm-ui.log`、报告 `tmp/rootfs-confirm-ui-report.txt`。
最终 rootfs READY/原安装时间、home 32 KiB、INSTALLED/ALL 偏好及非 root adbd 均
保留。临时 Java/Dex/class、设备 XML 与一次性脚本已清理，报告保留；结果
`tmp/rootfs-confirm-cleanup-report.json`。

### 未证明与下一步

本轮不点击最终“确认安装”，不重装现有 rootfs。完整设备重装后的 home 文档/托管配置
影响、真实刷新失败、ARM 事务和头显布局/手柄输入仍未证明。停止前事务/窗口协调继续
推进；不能因这一确认流程就标记 §4.3/W6、S6 或 W0 全部完成。

Debug 复验：

```bash
source tools/activate-host.sh
(cd SpatialStudio && GRADLE_USER_HOME=../tools/gradle-home ./gradlew :app-catalog:test :app:testDebugUnitTest checkModuleBoundaries :app:assembleDebug)
bash scripts/install-linux.sh --configuration Debug --serial '<指定模拟器>'
bash scripts/smoke-device-linux.sh --configuration Debug --serial '<指定模拟器>'
```

Release 未由 agent 安装或测试，用户使用正式 keystore：

```bash
source tools/activate-host.sh
(cd SpatialStudio && GRADLE_USER_HOME=../tools/gradle-home ./gradlew assembleRelease)
bash scripts/install-linux.sh --configuration Release --allow-data-reset --serial '<指定模拟器>'
bash scripts/smoke-device-linux.sh --configuration Release --serial '<指定模拟器>'
```

签名冲突换装会清设置、rootfs/home，须先备份，再重新供给；不能把换装当成本轮保留
home 的重装验证。Release smoke 主要检查 SDK/ABI、无 probe、非 DEBUGGABLE，
不覆盖确认/取消交互、实际重装文档保留、头显目视/输入或长期共存。


## F. 设置停止入口与商店事务互斥（2026-10-03）

### 问题、依据与停止线

设置页原先直接调用 supervisor.stopSession，可能打断商店的依赖解析、待确认计划、
提交或未知结果核实。只读取一次 tx.inFlight 不能阻止检查之后新 plan 进入；另外
Completed 事件可能早于 commit 返回，迟到取消调用也可能仍在使用服务。
目标是让设置停止与商店事务准入互斥，忙时立即拒绝，不能等事务结束后突然停止。
本轮不改变 PICO 窗口协议，不将此子集声称为完整维护协调。

查阅 Kotlin 官方 [共享状态与并发](https://kotlinlang.org/docs/shared-mutable-state-and-concurrency.html)
及 [synchronized JVM API](https://kotlinlang.org/api/core/kotlin-stdlib/kotlin/synchronized.html)：
单个原子字段不能使跨字段的检查与准入成为原子操作。项目 Kotlin 2.2，在线 API 当前
默认版本 2.4；采用 JVM 自 1.0 支持的 monitor 基础语义，不引入新依赖。
短临界区只保护状态准入与调用计数，挂起和 I/O 均在 monitor 外。

### 修复与验证

StoreTransactions.withMaintenance 与 plan/retryReindex 共用准入锁；计划、待确认、
恢复未知结果、重索引及尚未返回的异步调用均阻止停止。停止取得资格后拒绝新计划和
重索引，finally 在成功、失败、取消时释放；不生成假包事务、不自动取消远端计划。
异步调用计数保留到 Job 完成，避免终态事件或迟到 cancel 造成提前放行。
设置入口使用 ApplicationToolTask 保存停止状态和忙碌/未确认退出/异常反馈，切页
不取消停止。Debug 原始 supervisor 探针不经该 UI 协调层。

主机 app **66 项**、模块边界及 Debug 构建通过。新增 6 项覆盖 Planning/待确认/
RecoveryRequired 拒绝、停止期间 plan/reindex 拒绝、commit 终态事件先到、取消调用
晚返、异常/取消释放及 **100 轮**真实线程竞争。完整事务类 **22 项**通过临时 Dex
JUnit harness 在指定模拟器 app_process 中加载本轮 APK 再执行，零失败。该 harness
注入包服务回调，证明 Android 下实际 APK 协调逻辑，不证明真实 libalpm/PRoot 事务。
临时 harness 的首次上传误用了不存在的 Adb.run 方法，在设备操作前失败；改用既有
adb-linux.sh push 后成功，未修改正式 ADB 入口。日志/报告：
`tmp/session-stop-build.log`、`tmp/session-stop-android-report.txt`。

Debug APK SHA-256：
`c73ffbd03fde8b9ff87ed3575fed8afb3b3fbcd0f3c5c2345d9b51e6d71661ce`。
仅指定 PICO OS 6.1 / Android 16 x86_64 模拟器。普通覆盖安装因空间不足失败，
同签名 pm uninstall -k 后普通安装成功，保留应用数据；未重装或移动 rootfs。
独立安装后已装 smoke **16.3 秒**通过：APK hash、targetSdk/ABI/Debug receiver、
生产 rootfs/AppStream probe、原 installedAt 与 home 32 KiB 均保留。
日志 `tmp/session-stop-install.log`、`-keep-data.log`、`-reinstall.log`，报告
`tmp/session-stop-smoke-report.md`。未重复默认安装 smoke，未跑 ARM --full。
临时 Java/class/Dex、设备 harness 及一次性 smoke 脚本删除，保留日志与报告。

### 未证明与后续

停止前显式危险操作确认、窗口正常关闭/保存对话框、供给和启动操作的统一准入仍未完成；
终端手动 pacman、Debug 直接 stop 和其它后台调用不受本 UI 商店协调器保护。
本轮未在真实页面触发忙碌事务反馈；真实包事务中停止拒绝、长事务切页/Activity 重建、
ARM 进程退出及头显输入均未证明。下一步扩展供给/启动协调，再接窗口正常关闭和确认，
不能据本模块标记 §4.3/W6、S6 或 W0 完成。

Debug 复验：

```bash
source tools/activate-host.sh
(cd SpatialStudio && GRADLE_USER_HOME=../tools/gradle-home ./gradlew :app:testDebugUnitTest checkModuleBoundaries :app:assembleDebug)
bash scripts/install-linux.sh --configuration Debug --serial '<指定模拟器>'
bash scripts/smoke-device-linux.sh --configuration Debug --serial '<指定模拟器>'
```

Release 未由 agent 安装或测试，用户配置正式 keystore 后运行：

```bash
source tools/activate-host.sh
(cd SpatialStudio && GRADLE_USER_HOME=../tools/gradle-home ./gradlew assembleRelease)
bash scripts/install-linux.sh --configuration Release --allow-data-reset --serial '<指定模拟器>'
bash scripts/smoke-device-linux.sh --configuration Release --serial '<指定模拟器>'
```

签名冲突换装会清设置、rootfs/home，须备份后重新供给。Release smoke 主要断言
SDK/ABI、无 probe receiver、非 DEBUGGABLE，不覆盖本轮事务忙碌反馈、正常关闭/
保存确认、头显目视/手柄输入或长期共存。


## G. 供给、命令登记与停止准入（2026-10-03）

### 问题与依据

§F 仅保护商店事务；GuestProvisioner 原有 rootfs 使用权防止重装，却不阻止会话停止。
此外 launchCommand 的 TimedOut 只是等待截止，pending 仍保留；若只按供给函数返回
释放停止保护，pacman 或解包仍可能在 guest 中写入时被停掉。
本轮问题是：宿主操作和远端 writer 分别何时完成、停止如何避免穿过这些寿命边界。
停止线为现有五类供给、会话启动和命令登记的准入及远端退出证据，不扩展 PICO 协议。

项目 Kotlin 2.2 / coroutines 1.8.1；查阅官方
[Deferred.await](https://kotlinlang.org/api/kotlinx.coroutines/kotlinx-coroutines-core/kotlinx.coroutines/-deferred/await.html)
与 [withContext](https://kotlinlang.org/api/kotlinx.coroutines/kotlinx-coroutines-core/kotlinx.coroutines/with-context.html)
（在线文档当前标记 1.11.0），并对照项目已有 pending/Exit 处理：取消等待与被等待对象
完成不是同一事件；切回原 dispatcher 时 prompt cancellation 可丢弃返回结果。
不升级依赖，使用既有 API，并在项目实际版本下验证。

### 实现与已验证

SessionMaintenanceAccess 以短 monitor 临界区管理共享操作、停止独占资格和受保护
LaunchId。GuestProvisioner 的五类操作同时持有会话与 rootfs 使用权，会话启动和
命令登记也持有共享资格。停止检查在取得 supervisor gate 前完成，忙时拒绝；一旦
得到停止资格，新操作即拒绝。无 monitor 跨 I/O 或挂起；finally 释放停止资格，
资格先存入外层变量，再切回调用方，避免返回值因取消丢失造成永久锁定。

六处供给 guest 命令改走内部 launchProvisionCommand，在写出 Launch 前记录 ID。
只有校验过的 Exit 或已观察到会话 Process 退出才清保护；超时、等待者取消、
SessionClosed、部分 socket 写入失败都不清保护。普通应用命令只保护登记阶段，
不把常驻终端/应用算成供给 writer。未改 GPU 配方、资产或协议版本。
设置停止失败提示改为会话忙碌或退出未确认，提醒等待供给/启动后重试。

主机 runtime-supervisor **34 项**、app **66 项**、模块边界及 Debug 构建通过。
新增 6 项验证嵌套操作、双重释放、远端 writer 寿命、多 writer、会话退出不覆盖
宿主操作、失败释放和 **100 轮**线程准入竞争。日志 `tmp/provision-stop-build.log`。

仅使用指定 PICO OS 6.1 / Android 16 x86_64 模拟器。Debug APK SHA-256：
`95f9fc0534163da1bfaf3ca6f3fca05e444187c8e8cbec4c39d2958902d0229a`。
覆盖安装因空间不足失败，同签名 pm uninstall -k 保留数据后普通安装成功；未清数据、
未重装或移动 rootfs。已装 smoke **16.4 秒**通过，APK hash、SDK/ABI/Debug receivers、
生产 rootfs/AppStream probe、原 installedAt 与 home 32 KiB 保留。
日志 `tmp/provision-stop-install.log`、`-keep-data.log`、`-reinstall.log`，报告
`tmp/provision-stop-smoke-report.md`；未重复默认安装 smoke 或运行 ARM --full。

Android app_process 加载本轮 APK：新增 6 项测试全部通过；生产 supervisor/
GuestProvisioner 的独立夹具 **15 个断言**通过，包含前述单测总结果断言。夹具使用
独立临时目录、注入控制流与 Android sleep 进程，未运行 PRoot/pacman：验证供给
使用权拒绝 stop、释放后恢复；停止独占时供给不接触 rootfs 且 start 拒绝；供给命令
超时后 stop 不杀夹具进程，有效 Exit 释放；部分写失败保留保护，到观察进程退出
才允许清理。报告 `tmp/provision-stop-android-report4.txt`。

### 失败排查与清理

最初 harness 输出 Killed，不能据此宣称产品崩溃或通过。逐步输出及 crash buffer
定位到反射前缀匹配误选 Kotlin 静态 lambda 方法；过滤静态方法后，另一断言暴露夹具
仅设置 RUNNING、未设置完成握手，生产处理器正确拒绝 Exit。补全夹具握手前提后
15 项通过；未为通过测试绕过或修改生产握手规则。失败输出保留在
`tmp/provision-stop-android-report.txt`、`-report2.txt`、`-report3.txt`。
夹具 sleep 进程在 finally 销毁并等待退出；临时 Java/class/Dex、设备夹具目录和
一次性 smoke 脚本删除，只保留报告与构建日志。

### 未证明与后续

这是正常停止准入保护，不是所有失败下的恢复策略。部分写入结果未知且会话仍活着时，
普通停止保持拒绝，尚无产品化的独立危险恢复入口。供给等待超时后再次供给如何阻止
重复写入、GPU mkdir/extract 失败后如何避免继续 cleanup，仍需审计和修复；本轮未改
这些配方控制流。跨步骤应用启动链仍有步骤间空隙；本轮只保护实际 start/登记阶段。
下一步收敛供给超时重试/恢复及启动链，再接窗口正常关闭、保存对话框和停止确认。
真实 ARM 供给/包事务、取消 dispatcher 交接的设备压力测试、所有 PRoot 子孙进程的
退出证明、头显 UI 和 Release 均未证；不据此关闭 §4.3/W6、S6、W0 或 GPU Gate。

Debug 复验：

```bash
source tools/activate-host.sh
(cd SpatialStudio && GRADLE_USER_HOME=../tools/gradle-home ./gradlew :runtime-supervisor:testDebugUnitTest :app:testDebugUnitTest checkModuleBoundaries :app:assembleDebug)
bash scripts/install-linux.sh --configuration Debug --serial '<指定模拟器>'
bash scripts/smoke-device-linux.sh --configuration Debug --serial '<指定模拟器>'
```

Release 未由 agent 运行；用户配置正式 keystore 后：

```bash
source tools/activate-host.sh
(cd SpatialStudio && GRADLE_USER_HOME=../tools/gradle-home ./gradlew assembleRelease)
bash scripts/install-linux.sh --configuration Release --allow-data-reset --serial '<指定模拟器>'
bash scripts/smoke-device-linux.sh --configuration Release --serial '<指定模拟器>'
```

签名冲突换装会清设置、rootfs/home，须备份并重新供给。Release smoke 主要检查
SDK/ABI、无 probe receiver、非 DEBUGGABLE，不覆盖供给超时恢复、未保存窗口、
头显目视/手柄输入或长期共存。


## H. 供给超时后的重复请求准入（2026-10-03）

### 失败风险、排查与修复

§G 已让未知供给命令阻止停止，但 tryUse 仍可接纳新的 GPU/keyring 请求；GPU 的
旧 Mutex 在宿主等待超时后释放，不能证明 guest pacman/tar 已结束。下一次供给
可能在原 writer 尚未退出时开始。这是源码审计发现的风险，未在 ARM 环境实际复现。
本轮沿用 §G 的等待者/命令寿命依据，验证目标是拒绝第二个包环境供给，同时保留
离线 L0 的可用性；不改成功供给配方、资产、GPU_PROVISION_REV 或 PICO API。

SessionMaintenanceAccess 新增 tryPackageProvision：GPU/keyring 共用非排队准入，
宿主供给未结束或受保护命令集合非空时立即拒绝。宿主异常/取消后的 lease 释放不
清远端命令；只有有效 Exit 或已观察到会话退出才清远端保护。会话退出也不释放
仍在运行的宿主供给。移除旧 GPU 等待 Mutex，避免排队请求成为迟到重复供给。
离线供给、测试客户端和 GPU probe staging 仍走普通使用权；GPU/keyring 内部可
调用会话启动/命令登记，不因自己的供给资格死锁。

### 已验证

主机 supervisor **38 项**、app **66 项**、模块边界与 Debug 构建通过。新增 4 项覆盖
远端超时后拒绝重试/无关 Exit 不解锁/离线使用仍可进入、会话退出不释放宿主操作、
准备异常后显式重试、16 个并发请求仅一个取得资格。日志 `tmp/provision-retry-build.log`。

仅指定 PICO OS 6.1 / Android 16 x86_64 模拟器，Debug APK SHA-256：
`2d979aa0507f9bef62e0871e3dc58f2180f41f34f87cd8ee8617f83b7925521c`。
普通覆盖安装因空间不足失败；同签名 pm uninstall -k 后普通安装成功，数据保留。
已装 smoke **16.9 秒**通过，APK hash、SDK/ABI/Debug receiver、生产 rootfs/AppStream
probe、原 installedAt 与 home 32 KiB 保留。未运行实际 pacman、重装 rootfs 或 ARM --full。
报告 `tmp/provision-retry-smoke-report.md`；安装日志 `tmp/provision-retry-install.log`、
`-keep-data.log`、`-reinstall.log`。

Android app_process 加载本轮 APK 的 SessionMaintenanceAccess，完整准入类 **10 项**
测试全部通过，包含已有 100 轮 operation/stop 竞争和新增 package 准入验证。报告
`tmp/provision-retry-android-report.txt`。这是实际 APK 的准入逻辑测试，不是实际
GuestProvisioner 全链路、远端命令执行或 L0 终端启动 Gate。无新增产品失败；
临时 Java/class/Dex、设备 harness 和一次性 smoke 脚本已删除，保留报告/日志。

### 未证明与下一步

GPU mkdir/extract 失败后仍执行后续步骤的控制流尚待修复；本轮只阻止新的顶层供给
请求，没有把一个已进入的供给流程改为逐步失败即停。部分写入结果未知时的产品化
恢复入口、跨步骤应用启动链、窗口正常关闭/保存提示、停止确认仍开放。商店 commit
与终端手动 pacman 不受本供给准入保护，不能称全局包写互斥。真实 ARM 重试/故障、
GPU 与 L0 共存、Activity 重建交互、头显和 Release 未验证；不关闭 §4.3/W6/S6/W0。

Debug 复验：

```bash
source tools/activate-host.sh
(cd SpatialStudio && GRADLE_USER_HOME=../tools/gradle-home ./gradlew :runtime-supervisor:testDebugUnitTest :app:testDebugUnitTest checkModuleBoundaries :app:assembleDebug)
bash scripts/install-linux.sh --configuration Debug --serial '<指定模拟器>'
bash scripts/smoke-device-linux.sh --configuration Debug --serial '<指定模拟器>'
```

Release 仍由用户配置正式 keystore 后运行：

```bash
source tools/activate-host.sh
(cd SpatialStudio && GRADLE_USER_HOME=../tools/gradle-home ./gradlew assembleRelease)
bash scripts/install-linux.sh --configuration Release --allow-data-reset --serial '<指定模拟器>'
bash scripts/smoke-device-linux.sh --configuration Release --serial '<指定模拟器>'
```

签名冲突换装会清设置、rootfs/home，须先备份并重新供给。Release smoke 主要检查
SDK/ABI、无 probe、非 DEBUGGABLE，不覆盖供给恢复、窗口保存交互、头显目视/输入
与长期共存。agent 本轮未安装或测试 Release。


## I. Mesa 归档步骤失败即停（2026-10-03）

### 问题、修复与版本

§H 的源码审计发现：旧流程先顺序调用 mkdir/tar/rm，最后才统一检查三个结果。
因此 mkdir 失败仍会解包，tar 等待超时也会发送 rm，且远端 tar 可能尚未退出。
这属于已确认的控制流缺陷；没有在 ARM 设备上故意执行破坏性故障复现。
本轮以现有 LaunchOutcome/超时寿命约定为依据，停止线是逐步成功才推进，失败不
提交后续命令、不发布就绪，不涉及新 GPU 协议或驱动实现。

抽出生产 MesaArchiveInstaller：mkdir → extract → cleanup，每一步必须收到
Completed、exitCode=0 且无 signal 才进入下一步；三步均成功才调用 marker 发布。
超时、会话关闭、未运行、启动失败、非零退出或 signal 都返回失败步骤；日志记录
固定 step 名，不采集命令输出。异常/取消继续传播，GPU 外层显式重抛取消。
mkdir/extract 未确认成功就不发清理请求；不声称失败命令无副作用，cleanup 结果
未知时不能推断归档仍在。marker 写入异常不会重跑命令或记录供给成功。

按模块配方约定将 GPU_PROVISION_REV 升为 **gpu-rev-7-mesa-26.2.2-fail-fast**。
Mesa 制品和成功路径的命令/等待预算不变；旧 rev-6 marker 不再命中，下一次真实 GPU
供给会重新执行完整签名升级和 Mesa 部署。不能沿用 rev-6 的 ARM GPU Gate 证明 rev-7。

### 已验证、失败排查与清理

主机 supervisor **42 项**、app **66 项**、模块边界和 Debug 构建通过。新增 4 项
覆盖成功命令顺序/预算/marker、**21 种**步骤与失败结果组合、命令异常/取消不提交
后续清理、marker 失败不重发命令。日志 `tmp/mesa-fail-fast-build.log`。

只用指定 PICO OS 6.1 / Android 16 x86_64 模拟器。Debug APK SHA-256：
`aefa2b139de331886b8c25b6a585e75fa6ae4022c0ba53ee36bba15a68c0ab45`。
覆盖安装仍因空间不足失败；同签名 pm uninstall -k 后普通安装成功，数据保留。
已装 smoke **16.7 秒**通过，hash/SDK/ABI/Debug receivers、生产 rootfs/AppStream
probe、原 installedAt 与 home 32 KiB 均保留；未实际重装 rootfs 或运行 GPU 供给。
日志 `tmp/mesa-fail-fast-install.log`、`-keep-data.log`、`-reinstall.log`；报告
`tmp/mesa-fail-fast-smoke-report.md`。

临时 Android app_process/JUnit harness 加载本轮 APK 的生产归档流程，**4 项**
测试通过，报告 `tmp/mesa-fail-fast-android-report.txt`。测试注入命令结果与 marker
回调，不执行实际 tar/pacman，不证明驱动部署或像素。测试没有新的失败；临时
Java/class/Dex、设备 harness 与一次性 smoke 脚本已清理，日志/报告保留。

### 未证明与下一步

rev-7 完整 ARM 供给、实际升级/解包失败后的恢复、真实取消时序和 GPU/L0 共存尚未
验证。未知远端命令的产品恢复入口、跨步骤启动链、窗口正常关闭/保存提示、停止确认
仍开放；本轮不关闭 §4.3/W6、S6、W0 或 GPU Gate。下一步收敛未知供给的可观察恢复
及启动链协调，不能用新的纯逻辑绿灯替代真实维护验收。

Debug 复验：

```bash
source tools/activate-host.sh
(cd SpatialStudio && GRADLE_USER_HOME=../tools/gradle-home ./gradlew :runtime-supervisor:testDebugUnitTest :app:testDebugUnitTest checkModuleBoundaries :app:assembleDebug)
bash scripts/install-linux.sh --configuration Debug --serial '<指定模拟器>'
bash scripts/smoke-device-linux.sh --configuration Debug --serial '<指定模拟器>'
```

Release 未由 agent 安装/测试。用户配置正式 keystore 后：

```bash
source tools/activate-host.sh
(cd SpatialStudio && GRADLE_USER_HOME=../tools/gradle-home ./gradlew assembleRelease)
bash scripts/install-linux.sh --configuration Release --allow-data-reset --serial '<指定模拟器>'
bash scripts/smoke-device-linux.sh --configuration Release --serial '<指定模拟器>'
```

签名冲突换装会清设置、rootfs/home，须先备份并重新供给。Release smoke 主要检查
SDK/ABI、无 probe、非 DEBUGGABLE，不覆盖供给恢复、保存交互、头显目视/输入或
长期共存；指定模拟器不能完成 rev-7 的 ARM/GPU 验收。


## J. 维护状态与只读退出检查（2026-10-03）

### 问题、排查与实现

此前设置停止只有通用“忙碌或尚未退出”反馈，无法区分宿主操作、包环境供给、远端
命令待确认和停止独占资格；会话进程已经退出后，也没有独立的只读观察入口来释放
已失效的远端保护。依据 §G/H 的寿命规则，本轮只回答“当前受什么保护、现在是否
能观察到进程退出”，不把观察设计成重发供给、自动停止或强制恢复。

SessionMaintenanceSnapshot 从同一准入锁发布 StateFlow，包含操作计数、包环境
供给标志、待确认命令数和停止标志，无命令正文/ID。会话管理直接观察该快照。
inspectMaintenance 在 supervisor actor 上只读取 Process.isAlive；没有进程或明确
退出时释放远端命令保护与会话 rootfs 使用权，存活/观察异常则保留。宿主操作自己的
使用权不受此检查影响。检查不写状态文件、不发控制消息、不重启或杀进程，也不把
会话状态直接改为 STOPPED 或声称安装成功；取消继续传播。

RuntimeTools.sessionInspection 用 Application 任务保存检查结果，切页不取消。
界面将历史结果标作“上次检查”，和实时计数分开；观察到退出后提示先停止清理会话，
再显式重试供给。不存在把单次检查结果缓存成长期维护许可的路径。

### 已验证与失败处理

主机 supervisor **48 项**、app **66 项**、模块边界和 Debug 构建通过。新增 2 项
快照测试覆盖宿主/远端独立寿命、无关退出、会话退出仍有宿主操作、停止状态和双重
释放；新增 4 项观察测试区分无进程/已退出/存活/异常，验证只观察且取消传播。
日志 `tmp/maintenance-inspect-build.log`。

仅指定 PICO OS 6.1 / Android 16 x86_64 模拟器，Debug APK SHA-256：
`37450ef77d17aa81ce0bfea9db5dded748ba48d029f577552b1a26c43ebe007b`。
覆盖安装因空间不足失败，同签名 pm uninstall -k 后普通安装成功，数据保留。
已装 smoke **16.9 秒**通过：APK hash/SDK/ABI/Debug receivers、生产 rootfs/AppStream
probe、原 installedAt 和 home 32 KiB 保留。未实际重装或执行 ARM GPU 供给。
日志 `tmp/maintenance-inspect-install.log`、`-keep-data.log`、`-reinstall.log`；报告
`tmp/maintenance-inspect-smoke-report.md`。

Android app_process/JUnit 加载本轮 APK 的准入与观察逻辑，**16 项**测试通过，报告
`tmp/maintenance-inspect-android-report.txt`。进程状态由测试夹具注入，不是实际
远端 writer 失联/退出后的恢复 Gate。

真实 UI 用 accessibility 确认焦点后 Tab/Enter 操作，仅允许设置、会话管理与只读
检查等白名单按钮。**4 个断言**通过：会话页可达、零操作/零命令实时计数可见、实际
检查返回无进程、点击前后 rootfs 状态文件相同。首轮在设置切换完成前读取旧页面，
目标控件断言失败；检查确认页面稍后正常出现。脚本改为有界等待目标可见，并在每次
dump 前删除旧 XML，未修改产品 UI 或猜测坐标。日志
`tmp/maintenance-inspect-ui.log`、`-ui-retry.log`，报告
`tmp/maintenance-inspect-ui-report.txt`。结束停留在会话管理页；临时 Java/class/Dex、
设备 XML/harness 和一次性脚本已清理，保留报告/日志。

### 未证明与下一步

未在实际 ARM 供给中验证正在运行/观察异常/已退出三种 UI 恢复场景；只读检查不会
解决仍存活但协议结果未知的 writer，不能代替故障隔离或危险恢复策略。跨步骤应用
启动链、窗口正常关闭/保存提示和停止确认仍待完成。rev-7 ARM GPU、头显输入、
Activity 重建后的本次检查反馈以及 Release 未验证，不关闭 §4.3/W6/S6/W0。

Debug 复验：

```bash
source tools/activate-host.sh
(cd SpatialStudio && GRADLE_USER_HOME=../tools/gradle-home ./gradlew :runtime-supervisor:testDebugUnitTest :app:testDebugUnitTest checkModuleBoundaries :app:assembleDebug)
bash scripts/install-linux.sh --configuration Debug --serial '<指定模拟器>'
bash scripts/smoke-device-linux.sh --configuration Debug --serial '<指定模拟器>'
```

Release 未由 agent 安装或测试；用户配置正式 keystore 后运行：

```bash
source tools/activate-host.sh
(cd SpatialStudio && GRADLE_USER_HOME=../tools/gradle-home ./gradlew assembleRelease)
bash scripts/install-linux.sh --configuration Release --allow-data-reset --serial '<指定模拟器>'
bash scripts/smoke-device-linux.sh --configuration Release --serial '<指定模拟器>'
```

签名冲突换装会清设置、rootfs/home，须先备份并重新供给。Release smoke 主要检查
SDK/ABI、无 probe、非 DEBUGGABLE，不覆盖供给恢复/保存交互、头显目视/输入和
长期共存，不能据模拟器静态 smoke 证明 ARM GPU Gate。


## K. 点击排队与跨步骤启动使用权（2026-10-03）

### 问题、契约与修复

审计发现，已有保护只覆盖独立 start/供给/命令登记，目录重解析、准备步骤之间、
音频前置到用户 launch 之间仍可被停止穿过；设置终端还保留第二套准备逻辑。
进一步审查发现，仅在异步任务执行时取使用权也不够：点击后排队期间若发生停止，
任务稍后执行可能再次启动会话。以上是源码时序风险，本轮未故意在真实 ARM 环境复现。

使用 [spatial-app-deployment](../../.agents/skills/spatial-app-deployment/SKILL.md)
及其完整共同契约审核，状态保持**未验证**：不新增软件包、依赖、wrapper/argv 特判，
不提升应用兼容等级；原生 Wayland、结构化 argv、统一音频与既有空间窗口消费者不变。
停止线是应用提交与准备的连续所有权，不扩展到窗口关闭/未保存内容或出图 Gate。

StoreController 在点击提交时同步取得会话准入和 rootfs 使用权，才调 StoreLaunches。
保护覆盖异步排队、目录重解析、会话/供给准备到最终命令结果；维护拒绝返回独立反馈，
不排队重放。StoreLaunches 的完成回调统一释放，执行前取消、执行中取消和异常也释放。
设置终端改用 StoreController.openTerminal，共用准备链和 Application 启动反馈。

底层 GuestAppLauncher 普通应用路径还用 withRuntimeUse 覆盖音频前置→用户 launch，
保护直接调用者。后台 GPU 任务在使用权内检查 RUNNING；会话停止后不会为迟到任务
重新启动它。仍保留 L0 与 GPU 的独立性，不因等待后台 GPU 而推迟终端命令结果。

|行为|定义与传输|消费者与恢复|证据|
|---|---|---|---|
|点击即保留运行时使用权|supervisor → AutoCloseable → StoreLaunches|商店卡片/设置终端；完成回调含执行前取消|主机取消测试、Android 使用权夹具|
|音频到 launch 连续保护|withRuntimeUse 挂起作用域|GuestAppLauncher 普通应用路径；finally 释放|构建/调用链审计；真实音频与出窗未证|
|后台供给不重启停止会话|使用权内读取当前 SessionState|终端后 GPU 任务；未 RUNNING 则跳过|源码检查；真实跨会话时序未证|

未新增窗口字段、Container 或 Surface 路径，因此不运行窗口字段漏接线检查，也不据
本次调用链审计重申任何未完成的呈现/输入/头显 Gate。

### 已验证、失败排查与清理

最终主机 supervisor **48 项**、app **69 项**、模块边界和 Debug 构建通过。新增 3 项
启动任务测试覆盖排队取消不执行操作、挂起期间保留/结果后释放、异常和执行中取消
释放；日志 `tmp/launch-chain-final-build.log`。

只使用指定 PICO OS 6.1 / Android 16 x86_64 模拟器。初始候选覆盖安装空间不足，
采用同签名 pm uninstall -k 保留数据重装；审查补齐点击排队边界后重新构建并再次
按保留数据方式安装最终 APK。SHA-256：
`b9805af1e74c2aa1662e2f32e1c6bf3825dc4745cd0e1a232e2237c3990e4968`。
最终已装 smoke **16.8 秒**通过：APK hash/SDK/ABI/Debug receivers、生产 rootfs/
AppStream probe、原 installedAt 与 home 32 KiB 保留；未实际重装 rootfs/运行 GPU。
日志 `tmp/launch-chain-install.log`、`-keep-data.log`、`-reinstall.log`、
`-final-keep-data.log`、`-final-install.log`；报告 `tmp/launch-chain-smoke-report.md`。

Android app_process 加载最终 APK 的 RuntimeSupervisor/RootfsManager，使用独立
临时目录和挂起回调，**16 个断言**通过：挂起准备拒绝 stop/独占 rootfs，正常完成
释放；rootfs 维护和停止期间不执行启动回调，失败不泄漏准入；异常/挂起取消均释放；
嵌套运行时使用权可正常返回。报告 `tmp/launch-chain-android-report.txt`。没有实际
PRoot/音频/应用进程或窗口，因此不是整个启动产品 Gate；本轮没有新增测试失败。
临时 Java/class/Dex、设备夹具目录与一次性 smoke 脚本已清理，日志/报告保留。

### 未证明与下一步

设置终端新入口的实际点击反馈、真实 ARM 启动/音频/GPU 共存、后台任务跨会话时序、
WindowId 关联与正常关窗仍未证。启动等待超时结束后，普通应用进程可继续运行；
使用权不是窗口寿命证明。下一步接停止确认与窗口正常关闭协调，存活未知供给 writer
的恢复策略继续开放。未执行 rev-7 ARM GPU 或 Release，不关闭 §4.3/W6/S6/W0。

Debug 复验：

```bash
source tools/activate-host.sh
(cd SpatialStudio && GRADLE_USER_HOME=../tools/gradle-home ./gradlew :runtime-supervisor:testDebugUnitTest :app:testDebugUnitTest checkModuleBoundaries :app:assembleDebug)
bash scripts/install-linux.sh --configuration Debug --serial '<指定模拟器>'
bash scripts/smoke-device-linux.sh --configuration Debug --serial '<指定模拟器>'
```

Release 由用户配置正式 keystore 后运行，agent 本轮未安装/测试：

```bash
source tools/activate-host.sh
(cd SpatialStudio && GRADLE_USER_HOME=../tools/gradle-home ./gradlew assembleRelease)
bash scripts/install-linux.sh --configuration Release --allow-data-reset --serial '<指定模拟器>'
bash scripts/smoke-device-linux.sh --configuration Release --serial '<指定模拟器>'
```

签名冲突换装清设置、rootfs/home，须先备份并重新供给。Release smoke 主要检查
SDK/ABI、无 probe、非 DEBUGGABLE，不覆盖实际启动/保存交互、头显目视/输入或
长期共存。模拟器不能替代真实 ARM/GPU Gate。


## §L 正常关闭意图与容器销毁分离（2026-10-03）

### 问题、资料与停止线

推进 §4.3 停止协调时，源码审计发现运行中列表直接关闭 PICO 容器，随后
CloseTicket 的 4 秒期限会断开 Wayland client，再由 supervisor 升级终止。
这条路径不能用于等待应用保存/取消。先实现独立正常关闭意图；成功线是客户端收到
close 后保留同一窗口，跨越旧期限继续响应，再自主退出清理。本轮不实现完整停止
确认，不把短时协议夹具当作真实保存对话框或头显 Gate。

使用 [pico-spatial-sdk](../../.agents/skills/pico-spatial-sdk/SKILL.md) 和
[spatial-app-deployment](../../.agents/skills/spatial-app-deployment/SKILL.md)
及共同契约审核；应用仍为未验证等级，不新增应用、依赖或独立 Surface 路径。
2026-10-03 读取 PICO 中文 [llms.txt](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)
确认语料为 OS 6.1；浏览工具失败后 WSL HTTPS 读取成功。按需阅读
[打开或关闭 WindowContainer](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_打开或关闭-windowcontainer.md)
与 [生命周期和状态](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_管理-windowcontainer-的生命周期和状态.md)。
这些资料说明容器关闭及其生命周期，不证明 Linux 保存处理。本项目 BOM 6.0.0 未变。
另核对锁定 wayland-protocols 0.32.13 自带 stable/xdg-shell.xml：close 是用户意图，
客户端可以忽略或询问保存。[上游源文件](https://gitlab.freedesktop.org/wayland/wayland-protocols/-/blob/main/stable/xdg-shell/xdg-shell.xml)
在线访问被防爬拒绝；协议依据为已固定依赖中的原始 XML，不声称核验了在线 main。

### 修复与消费追踪

运行中列表保留类型化 contentSource：Linux 显示“请求关闭”，走
CompositorHost → 独立 JNI → RequestApplicationClose → xdg_toplevel.close。
不建立升级票据、不改 model/Surface/input，不预先标记关闭；应用取消后可再次请求。
无窗口或已有销毁票据时忽略。Host 媒体仍使用其既有关闭路径。客户端实际退出后
沿用现有窗口清理，PICO 已销毁容器的回调仍独立处理。

Debug Service 新增 COMPOSITOR_START 与 REQUEST_APPLICATION_CLOSE，前者不启动
PRoot，后者校验稳定 WindowId。两者仅在 Debug，供协议复验；Release 不提供。
没有新增窗口呈现字段，本轮不改变 frame、圆角、自然尺寸或输入消费者。

### 已验证与失败排查

- app **69 项**、compositor-host **5 项**、模块边界、原生 JNI 导出校验与 Debug APK
  构建通过。Rust fmt 及正式主机子集 **91 项通过、1 项忽略**；按原构建入口排除
  wayland-core、host-renderer、native-bridge、guest-shm-client、guest-window-probe，
  不把该主机子集称作改动核心的运行验证。日志 tmp/normal-close-final-build.log、
  tmp/normal-close-rust-tests.log。
- 初次原生构建缺 cargo-ndk，加载项目 Linux 工具环境后修复。该环境改变 Android
  Debug 签名查找目录；保留数据卸载后的安装曾遇签名冲突/空间不足。通过保留包的
  公钥签名身份匹配原 Debug keystore，使用原身份重新签名后安装成功。没有清数据，
  没有更改仓库签名配置。最终安装日志 tmp/normal-close-restored-install.log。
- 仅在指定 PICO OS 6.1 / Android 16 x86_64 模拟器实验。夹具为同 UID 的 Android
  LocalSocket 客户端，按 Wayland wire 格式创建 64×64 shm 顶层窗口，不依赖 ARM
  PRoot。初次因 APK 尚未恢复未启动；恢复后被 Android 的可写 Dex 限制中止，改为
  只读后成功。未绕过 SELinux 或改变平台安全策略。
- 实际协议结果：首个 close 被客户端保留；等 6 秒后列表仍为相同 WindowId、OPEN、
  Surface 有效；第二个 close 与首个相距 **7975 ms**，随后 display.sync roundtrip
  成功，客户端自主退出后列表清理。报告 tmp/normal-close-wire-report.txt，原始
  输出 tmp/normal-close-wire-client.log。这证明协议与窗口对象存活，未做 PixelCopy
  或输入/保存对话框验证。追加的一次诊断客户端由最后 smoke 的 force-stop 清理。
- 最终已装 APK smoke **19.2 秒**通过：本地与 installed base.apk hash 一致、SDK/ABI/
  Debug receivers、生产 rootfs/AppStream probe、原 installedAt 与 home 32 KiB 保留。
  未重新安装 rootfs 或运行 GPU。报告 tmp/normal-close-smoke-report.md。APK SHA-256：
  6ff50e960d6011cb1ce86f36d71e21ab8f813d50997a0fc93d7e38019cdecf34。

设备 Dex/shm/本轮 provider JSON、临时 Java/class/Dex 与一次性脚本已清理；日志报告
保留在忽略的 tmp。没有操作其它模拟器或真机。

### 复验与未证明项

协议复验顺序：安装 Debug → 启动主 Activity → Debug Service COMPOSITOR_START →
同 UID 创建标准 shm/xdg_toplevel → list-windows 取得 WindowId → Service
REQUEST_APPLICATION_CLOSE 携带 window_id → 保留窗口超过 6 秒并查询 OPEN/Surface →
重复请求与 display.sync → 客户端退出并查询清理。实验用临时原始协议夹具，已按
清理规则删除；Debug 服务入口保留，不把该夹具新增为产品应用。

停止确认、批量窗口协调和取消停止仍待实现；真实 ARM 应用保存/拒绝关闭、共享 client
多窗口、输入/Surface 重建、头显、rev-7 GPU、Release 均未证明。不关闭 W0/W6/S6。
Debug 构建/安装/正式默认 smoke 命令如下（本次为独立安装后使用生产 rootfs probe 的
已装 smoke，未重复安装或执行完整 GPU 矩阵；换构建环境前应核对 Debug 签名身份）：

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
(cd SpatialStudio && GRADLE_USER_HOME=../tools/gradle-home ./gradlew :app:testDebugUnitTest :compositor-host:testDebugUnitTest checkModuleBoundaries :app:assembleDebug)
bash scripts/install-linux.sh --configuration Debug --serial '<指定模拟器>'
bash scripts/smoke-device-linux.sh --configuration Debug --serial '<指定模拟器>'
```

Release 由用户配置正式 keystore 后执行，本轮 agent 未安装或运行：

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
(cd SpatialStudio && GRADLE_USER_HOME=../tools/gradle-home ./gradlew assembleRelease)
bash scripts/install-linux.sh --configuration Release --allow-data-reset --serial '<指定模拟器>'
bash scripts/smoke-device-linux.sh --configuration Release --serial '<指定模拟器>'
```

Debug↔Release 签名冲突需要卸载换装，清设置/rootfs/home，先备份再重新供给。
Release smoke 主要断言 SDK/ABI、无 Debug probe、非 DEBUGGABLE，不覆盖保存/取消
交互、头显目视/输入、长期多应用共存；模拟器不能证明真实 ARM/GPU Gate。


## §M 停止确认与已登记窗口协调（2026-10-03）

### 失败风险、设计与修复

沿 §L 推进 §4.3：设置停止原来直接提交 ApplicationToolTask，没有危险操作确认；
不能把正常 close 请求后等待固定时间改写为用户已保存。采用既有 StateFlow CAS、
Application scope、稳定 WindowId 与停止维护准入，不引入依赖或新的 PICO 行为。
PICO/xdg 关闭语义沿用 §L 的实际读取依据。本轮成功线为确认无副作用、迟到令牌无效、
有窗口拒绝停止、批量 close 不自动升级、最终准入内复查、异常/取消释放与结果反馈。

新增 SessionStopWorkflow：

- request 仅进入确认态，展示终端/后台任务会结束的影响；取消不执行 stop。
- 有已登记 Linux 窗口时禁用最终确认，仅允许发送正常关闭意图。每次只取一个快照，
  不把新出现的窗口或保存对话框纳入自动关闭循环；Host 媒体不计入该快照。
- close 完成回到确认态。即使窗口随后全部消失，也必须再次显式确认；没有倒计时或
  自动强杀。取消不能撤回已发 close 或重开已关闭的窗口，UI 明示这一边界。
- 最终确认先查当前窗口，再通过 StoreTransactions.withMaintenance 与 supervisor
  独占停止准入；RuntimeSupervisor.stopSession 的 canStop 在 actor gate 内再次同步
  检查。false/异常发生在会话状态修改与 Shutdown 前，并在 finally 释放准入。
- 包事务忙、供给/启动忙或退出未确认保持独立结果；重新执行需要新的确认令牌。
  任务由 Application 持有，切页不取消，进程重建不自动重放。callback 不得阻塞/重入。

此检查依据 Host registry，**不是原生窗口创建冻结协议**。尚未发布的 native 窗口、
迟到生命周期回调和已有 guest 自主新建窗口的最后竞态仍需补齐；不能据此把完整停止
协调 Gate 标为完成，也不能由“窗口为空”推断后台任务或未保存内容不存在。

### 已验证、排查与清理

主机 app **74 项**、runtime-supervisor **48 项**、模块边界与最终 Debug 构建通过。
新增 5 项测试覆盖取消/旧令牌、重复单飞、关闭后不自动停止、迟到新窗口、包忙/未知
结果重新确认、挂起 close 失败及 Application scope 取消。日志
`tmp/session-stop-confirm-build.log`。首次构建遗漏 cargo-ndk 环境失败；加载项目
Linux 工具环境后构建成功，没有修改依赖或用跳过原生构建掩盖失败。

仅使用指定 PICO OS 6.1 / Android 16 x86_64 模拟器。保持原 Debug 公钥身份签名，
同签名 pm uninstall -k 后安装成功，原 rootfs/home 保留；没有清数据或操作其它设备。
日志 `tmp/session-stop-confirm-keep-data.log`、`tmp/session-stop-confirm-install.log`。
APK SHA-256：`c65d5610ecceefb418c21bcef37c60ef1d9592e4ae0f0bfb9a8517968868cdae`。

Android app_process 加载已安装 APK 的实际类，在独立临时目录构造 RootfsManager/
RuntimeSupervisor 与 SessionStopWorkflow，**18 断言通过**：最终前置检查内 stopping
为 true，并拒绝新的运行时使用权；检查 false/抛异常均释放准入；已有使用权拒绝停止
且不调用前置检查；空的 STOPPED 会话可正常返回。Workflow 验证确认无副作用、窗口
存在拒绝 stop、close 只发意图、最后窗口退出不自动 stop、取消/旧令牌无效与新确认
只调用一次。报告 `tmp/session-stop-confirm-android-report.txt`。窗口输入为夹具提供，
未运行 PRoot、真实 save dialog 或新的实际关窗协议实验；§L 协议证据不扩大继承。

最终已装 smoke **18.8 秒**通过：base.apk hash、SDK/ABI/Debug receivers、生产
rootfs/AppStream probe、原 installedAt 与 home 32 KiB 保留；未重装 rootfs 或执行
GPU 矩阵。报告 `tmp/session-stop-confirm-smoke-report.md`。Dex、夹具目录、临时
Java/class/Dex 与一次性脚本已清理，仅保留忽略的日志/报告。

### 下一步与未证明项

下一步补原生窗口发布/关闭竞态的权威检查，再验证实际保存/拒绝关闭、迟到新窗口与
停止前取消。新确认 UI 的真实点击/Activity 重建、ARM 会话停止、未知 writer 恢复、
rev-7 GPU、头显与 Release 未证。W0/W6/S6 与完整 §4.3 不关闭。

Debug 构建、安装、正式默认 smoke：

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
(cd SpatialStudio && GRADLE_USER_HOME=../tools/gradle-home ./gradlew :app:testDebugUnitTest :runtime-supervisor:testDebugUnitTest checkModuleBoundaries :app:assembleDebug)
bash scripts/install-linux.sh --configuration Debug --serial '<指定模拟器>'
bash scripts/smoke-device-linux.sh --configuration Debug --serial '<指定模拟器>'
```

本次是独立安装后的已装 smoke，没有重复安装或完整 GPU 矩阵。切换构建环境需核对
Debug 签名身份。Release 本轮 agent 未运行；由用户配置正式 keystore 后执行：

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
(cd SpatialStudio && GRADLE_USER_HOME=../tools/gradle-home ./gradlew assembleRelease)
bash scripts/install-linux.sh --configuration Release --allow-data-reset --serial '<指定模拟器>'
bash scripts/smoke-device-linux.sh --configuration Release --serial '<指定模拟器>'
```

Debug↔Release 签名冲突换装会清设置/rootfs/home，须先备份后重新供给。Release smoke
主要检查 SDK/ABI、无 probe、非 DEBUGGABLE，不覆盖停止/保存/取消交互、头显目视/
输入与长期共存；模拟器不能替代 ARM/GPU Gate。


## §N 原生顶层角色观察补齐 Host 漏检（2026-10-03）

### 问题、上游依据与停止线

§M 只检查 Host registry。源码确认 new_toplevel 已登记协议角色，但第一次 buffer
commit 才请求 Host 容器；因此没有 Host 窗口不能证明没有 Linux 顶层窗口。停止线是
查询合成器线程的实际 xdg_toplevel 集合，未知结果拒绝停止，并用未提交画面的真实
协议对象证明该差异；不把一次查询当成阻止后续新窗口的租约。

核对项目锁定 Smithay `a166cf4c94b5aedc332a65aa1dd753e8148829c3` 的
`wayland/shell/xdg/mod.rs`、`handlers/surface.rs` 与 `handlers/surface/toplevel.rs`：
角色创建先加入 known_toplevels，再通知 handler；销毁时移除。读取该集合不依赖
model 的 CLOSED 状态、Host Activity 或 Surface 是否已发布，不复制上游实现。
2026-10-03 查阅 [Rust Receiver::recv_timeout](https://doc.rust-lang.org/std/sync/mpsc/struct.Receiver.html#method.recv_timeout)：
超时/断线都是失败结果，不能解释为空。在线页为 Rust 1.99，接口标注自 1.12 稳定；
本项目仍使用 Rust 1.88 编译。本轮不改变 PICO SDK/BOM 或 §L 的关闭语义依据。

### 实现、消费者与恢复

CountToplevels 控制消息在合成器线程读取 Smithay 全部顶层角色数，以单次非阻塞
回复返回。JNI nativeCountToplevels 只供 IO 调用：等待参数 500 ms，等待期间不持有
全局 compositor 锁，避免阻塞 Surface/input downcall；生命周期锁忙、超时、断线或
generation 改变返回 -1。迟到回复没有生命周期副作用，接收端丢弃即可。

CompositorHost 将其映射为 EMPTY/PRESENT/UNKNOWN。StoreController 在 supervisor
停止维护准入内先观察原生，再复查 Host registry：PRESENT 保留确认，UNKNOWN
拒绝本次停止并要求重新确认，只有明确 EMPTY 才继续。UI 解释尚未显示或正在清理的
协议窗口也会阻止停止。Debug provider observe-windows 在后台读相同生产入口，
仅返回观察结果与 Host Linux 登记数；无像素、正文或生命周期控制。

该查询覆盖已建立但未映射/未发布的角色；**不冻结查询之后 Guest 创建新角色**。
快照到 Shutdown 的间隔、未分派的 socket 请求、跨生命周期迟到回调仍需停止协调
屏障解决。本轮不称完整维护 Gate 闭合。

### 已验证、失败排查与清理

- app **74 项**、compositor-host **6 项**、runtime-supervisor **48 项**、模块边界、
  JNI 导出与 Debug APK 构建通过；UNKNOWN 映射及重新确认行为纳入测试。Rust fmt
  与正式主机子集 **91 项通过、1 项忽略**，同 §L 排除 Android 依赖 crates，不将该
  子集冒认为 wayland-core 运行测试。日志 tmp/native-window-query-final-build.log、
  tmp/native-window-query-rust-test.log。
- 仅使用指定 PICO OS 6.1 / Android 16 x86_64 模拟器，原 Debug 身份签名、保留数据
  卸载后安装成功。未改变 keystore 或清 rootfs/home，未操作其它设备。
- Android LocalSocket 原始 Wayland 客户端创建 xdg_toplevel、不提交 buffer：
  **Host 登记数为 0，原生返回 PRESENT**。销毁角色后，同一客户端连接仍保持，
  **Host 为 0、原生 EMPTY**；无 compositor 与空 compositor 两种状态也返回 EMPTY。
  这是真实协议角色实验，不运行 ARM PRoot。报告 tmp/native-window-query-report.txt，
  日志 tmp/native-window-query-probe-retry.log 与 tmp/native-window-query-client.log。
- 一次性脚本初次误用 Adb.run，在启动客户端前失败，改用现有 command API；第一版
  wire 夹具随后收到 display error，补齐 wl_shm 绑定与对象编号后通过。异常只发生于
  临时客户端；未改变产品协议处理。原始失败日志与 logcat 保留，未掩盖为成功。
- 最终已装 smoke **18.8 秒**通过：installed base.apk hash/SDK/ABI/Debug receivers、
  生产 rootfs/AppStream probe、原 installedAt 与 home 32 KiB 保留；不重复安装、不
  重装 rootfs、不跑 GPU。报告 tmp/native-window-query-smoke-report.md。APK SHA-256：
  `7377e0bba5b2bcc30172a99810a06f47c7a6b3301eebba186c678de7b13fe777`。

客户端正常退出，设备 Dex/本轮 provider JSON、临时 Java/class/Dex 与一次性脚本均
清理；忽略的 tmp 保留日志报告。未强制注入 native 查询超时或并发重启；这些失败
路径当前只有源码/映射单测证据，不冒称 Android 竞态矩阵已完成。

### 下一步与未证明项

下一步实现覆盖“原生观察→Shutdown”的停止协调屏障，明确失败/取消后恢复，防止
之后新建窗口与停止交错，再补真实保存/拒绝关闭和迟到生命周期回调。新查询已真实
运行，整条 UI 点击→原生拒绝→保存→停止的产品旅程尚未证。ARM、未知 writer
恢复、rev-7 GPU、头显、Release、W0/W6/S6 保持开放。

Debug 构建、安装和正式默认 smoke 命令如下；本次为独立安装后的已装 smoke，非完整
GPU 矩阵，切换构建环境须核对 Debug 签名身份：

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
(cd SpatialStudio && GRADLE_USER_HOME=../tools/gradle-home ./gradlew :app:testDebugUnitTest :compositor-host:testDebugUnitTest :runtime-supervisor:testDebugUnitTest checkModuleBoundaries :app:assembleDebug)
bash scripts/install-linux.sh --configuration Debug --serial '<指定模拟器>'
bash scripts/smoke-device-linux.sh --configuration Debug --serial '<指定模拟器>'
```

本轮 agent 未安装/测试 Release；用户配置正式 keystore 后执行：

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
(cd SpatialStudio && GRADLE_USER_HOME=../tools/gradle-home ./gradlew assembleRelease)
bash scripts/install-linux.sh --configuration Release --allow-data-reset --serial '<指定模拟器>'
bash scripts/smoke-device-linux.sh --configuration Release --serial '<指定模拟器>'
```

Debug↔Release 签名换装会清设置/rootfs/home，先备份再供给。Release smoke 主要断言
SDK/ABI、无 probe、非 DEBUGGABLE，不覆盖保存/关闭/停止交互、头显目视/输入或
长时间共存；模拟器不能替代 ARM/GPU Gate。


## §O 停止许可覆盖原生观察到会话清理（2026-10-03）

### 问题、资料与停止线

§N 的查询只是快照，返回 EMPTY 后仍可处理新的 Wayland 请求。本轮把 §4.3 的检查
升级为短期停止许可；成功线为原子检查角色/暂停分派、失败恢复、确认退出丢弃排队
请求、维护互斥覆盖完整清理，以及旧令牌不能解除新许可。许可不延长应用保存期限，
只有全部 shell 角色为空才可能取得，不关闭现存窗口来换取停止资格。

2026-10-03 查阅 [calloop 0.14.4 LoopHandle](https://docs.rs/calloop/0.14.4/calloop/struct.LoopHandle.html)
及锁定依赖的 loop_logic.rs/channel.rs。disable 保留事件源但停掉就绪通知，enable
重新注册；恢复不能从该源自身的回调发起。因此本轮从独立 control 源操作 display
源，并持 WeakLoopHandle，避免事件源与事件循环形成引用环。首次误用 0.14.3 URL
无法打开，随后按 Cargo.lock 的 0.14.4 核对；未升级依赖。Smithay 角色集合仍用 §N
固定源码。本轮没有新增 PICO API/BOM 或呈现/输入路径，不扩大 §L 的官方资料结论。

### 修复与所有权

1. BeginSessionStop 在合成器线程同一控制回调检查 xdg_toplevel/popup 角色全部为空，
   再禁用 display 分派。已有就绪事件也检查许可，防止同一轮已排队事件越过暂停。
   控制/计时源继续运行，没有忙轮询或正常关闭升级。新连接可以进入等待，不能创建
   角色；已有连接的请求也暂停，成功退出时不会重放。
2. JNI 返回单调正 token；-1 表示有角色，0 表示未知/忙。许可期间拒绝 nativeStart，
   包括原本没有 compositor 的情形。500 ms 等待超时会向原实例排队匹配 token 的
   取消；迟到回复不能泄漏许可，旧实例清理不作用于新实例。恢复回复未确认则报失败，
   不把超时称作已恢复。
3. compositor-host 与启动共享生命周期准入，Starting/重复申请拒绝；正 token 在
   任何挂起前保存，过期/重复 finish 不能清掉当前所有权。失败或未确认退出恢复
   display；确认退出 join 旧 compositor、结束其音频并清 Host 状态，再开放新启动。
4. RuntimeSupervisor 在停止准入与 actor gate 内执行准备/停止/finish；finish 用
   NonCancellable，完成后才释放维护准入。准备拒绝/异常/取消也执行清理，真实退出
   成功才传 true。finish 失败不能返回停止成功；商店维护互斥也保持到整个调用返回。
5. 复核发现 Dispatchers.Main 可能使用异步 Handler，不能代替窗口监听器自己的
   Handler 顺序。最终 Host 检查及停止后的清理均显式排入同一 mainHandler；这是
   源码时序修正，未故意在模拟器注入 Android 同步屏障复现旧实现。

Debug provider 增加 begin/finish-session-stop 验证许可、confirm-session-stop 走
实际 StoreController 确认流程；均限 Debug/ADB shell。它们不把空会话的清理实验
升级为真实 ARM 进程停止证明。原 nativeCountToplevels 保留为只读诊断，产品停止
已改用许可。

### 已验证、失败排查与清理

主机 app **74 项**、compositor-host **6 项**、supervisor **54 项**、模块边界、JNI
导出及最终 Debug 构建通过。新增 6 项 coordinator 测试：拒绝仍清理、真实结果传递、
准备/停止异常回滚、取消后等待清理、成功清理中取消不改写退出结论、清理失败不报
成功。Rust fmt 与正式主机子集 **91 项通过、1 项忽略**，排除项同 §L，不冒认为
Android core 运行测试。日志 tmp/session-stop-barrier-verified-build.log 与
 tmp/session-stop-barrier-rust-tests.log。

只在指定 PICO OS 6.1 / Android 16 x86_64 模拟器安装/实验。保持原 Debug 签名，
保留数据卸载重装；同 Handler 顺序修正后重新构建、安装并重跑最终协议矩阵。安装
日志 tmp/session-stop-barrier-final-keep-data.log、tmp/session-stop-barrier-final-install.log。
最终 APK SHA-256：`154f5b6eca5a3696d6e8d9985daf3510561c53f4135bd0fe9b634aac8830daf8`。

实际 Android LocalSocket/Wayland 客户端矩阵通过：

|条件|实际结果|
|---|---|
|空 compositor 取得许可后新连接请求 registry/创建角色|连接存在但协议等待；原生仍 EMPTY|
|重复申请、错误 token、旧 token 结束较新许可|拒绝；等待的客户端未提前恢复|
|取消许可|同一连接继续往返并创建未映射角色|
|角色存在且 Host registry 为空|原生申请返回有角色；生产确认入口返回 WINDOWS_OPEN|
|销毁角色后对已有连接再次取得许可|display.sync 等待；取消后同一 roundtrip 完成|
|确认退出结束许可|等待中的 sync 没有完成，旧连接断开；后续可重新启动|
|没有 compositor 时取得许可|启动入口未创建 socket；取消后可启动|
|空 STOPPED 会话走生产确认入口|返回 STOPPED，旧 socket 清理，再次启动后查询 EMPTY|

报告 tmp/session-stop-barrier-report.txt，完整日志 tmp/session-stop-barrier-final-matrix.log，
客户端日志 tmp/session-stop-barrier-client.log。初版夹具只接受 EOF，实际成功销毁
带未读请求的连接返回 Connection reset by peer，因而误报失败；仅放宽最后特定
sync 阶段的断开断言，保留“该 sync 未完成”断言后矩阵通过，没有改变产品行为。

最终已装 APK smoke **18.9 秒**通过：hash/SDK/ABI/Debug receivers、生产 rootfs/
AppStream probe、原 installedAt 与 home 32 KiB 保留；没有重装 rootfs、启动 PRoot
或运行 GPU 矩阵。报告 tmp/session-stop-barrier-smoke-report.md。客户端已退出，
设备 Dex/本轮 provider JSON、临时 Java/class/Dex/一次性脚本已清理，日志报告保留。
没有使用其它模拟器或真机，没有清用户数据。

### 未证明与下一步

许可正常路径与恢复已获协议证据；未强制注入回复超时、calloop 恢复失败、native
生命周期竞态或 Android 同步屏障。取消的强度目前为主机 coordinator 证据，非
真实 ARM 进程中途取消。尚未验证真实应用保存/拒绝关闭、UI 点击与 Activity 重建、
GPU 资源长期退出、头显、Release、未知 writer 恢复。§4.3/W0/W6/S6 未完成。
下一步补许可异常与取消故障注入、确认 UI 实操，再收敛存活未知 writer 的恢复流程。

Debug 构建、安装与正式默认 smoke（本次是独立安装后的已装 smoke，非重复安装/
完整 GPU 矩阵；换环境先核对 Debug 签名）：

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
(cd SpatialStudio && GRADLE_USER_HOME=../tools/gradle-home ./gradlew :app:testDebugUnitTest :compositor-host:testDebugUnitTest :runtime-supervisor:testDebugUnitTest checkModuleBoundaries :app:assembleDebug)
bash scripts/install-linux.sh --configuration Debug --serial '<指定模拟器>'
bash scripts/smoke-device-linux.sh --configuration Debug --serial '<指定模拟器>'
```

Release agent 本轮未安装/测试；用户配置正式 keystore 后运行：

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
(cd SpatialStudio && GRADLE_USER_HOME=../tools/gradle-home ./gradlew assembleRelease)
bash scripts/install-linux.sh --configuration Release --allow-data-reset --serial '<指定模拟器>'
bash scripts/smoke-device-linux.sh --configuration Release --serial '<指定模拟器>'
```

Debug↔Release 签名冲突换装会清设置/rootfs/home，先备份再供给。Release smoke 主要
断言 SDK/ABI、无 probe、非 DEBUGGABLE，不覆盖保存/停止/取消交互、头显目视/
输入或长期共存；模拟器不能替代 ARM/GPU Gate。


## §P 恢复失败不遗失取消与实际确认界面验证（2026-10-03）

### 问题、修复与停止线

§O 的普通取消/恢复矩阵通过后，异常审计发现：calloop enable 返回失败时，原生
session_stop_token 仍存在，但 JNI/Kotlin 已结束该次 finish，旧取消失去后续执行者；
新的 Begin 又因旧 token 拒绝。此为源码可达的恢复缺口，本轮未使真实 epoll 人为失败。
沿用 §O 已核对的 calloop 0.14.4 enable/disable 语义，不引入依赖或改变 PICO/BOM。
成功线是取消不会因恢复失败丢失、失败期间保留阻断、后续恢复成功可收敛，同时仍
被持有的许可绝不因超时自行释放；附实际确认 UI 的取消/切页/确认验证。

提取不依赖 Android/calloop 的生产 StopBarrier 状态机，仍由唯一合成器线程持有。
匹配 token 的取消或回复丢失先保留恢复意图；enable 失败时保留原 token 与下一次
重试时间。现有计时源按不早于 **250 ms** 的间隔继续尝试恢复，成功才清 token；
记录 session_stop_dispatch_restored。只重试事件源 enable，不重发 Shutdown、
应用 close、供给或安装；旧 token 不能解除新许可，也不能取消原许可的待恢复状态。
未取消的有效许可没有自动过期机制。永久平台错误仍保持阻断，不谎报已恢复。

该状态机的原始源码直接用固定 Rust 1.88 的 rustc --test 编译；正式 build-linux.sh
和 Arch 转发入口均纳入此故障回归，输出只在项目 tmp。Android 依赖 crate 的主机
排除不再跳过此生产策略测试；不复制一套测试模型。Debug request-session-stop 只
调用生产 workflow.request()，无停止副作用，用于在空会话中进入真实确认 UI。

### 已验证与失败排查

- 生产状态机 **7 项**在主机及指定模拟器的 Android 原生程序中均通过：有角色/
  disable 失败拒绝；有效许可不自动过期；恢复失败保持旧所有权；连续失败与重试
  截止点；旧取消不影响新许可；旧请求不撤销待恢复；丢回复与重复取消幂等。
  Android 程序使用项目 Rust 1.88 的 x86_64-linux-android 标准库及 NDK 29/API 35
  linker，运行于 Android 16。这是同源码的回调故障注入，**不是实际 epoll/JNI
  回复超时注入**。报告 tmp/stop-barrier-fault-host-report.txt、
  tmp/stop-barrier-fault-android-report.txt。
- 初次 Android 单测指定了本地 NDK 不存在的 API 36 linker，编译未产出，推送/执行
  随之失败；改用该 NDK 实际提供的 API 35 linker 后通过，没有改变 APK targetSdk 36。
  首次 APK 编译还发现无字段的 tracing 命名事件宏写法错误，补 result 字段后通过。
- app **74 项**、compositor-host **6 项**、supervisor **54 项**、模块边界、JNI 导出和
  最终 Debug 构建通过；Rust fmt 与原主机子集 **91 项通过、1 项忽略**（排除项同
  §L），加上述直接源码 7 项。构建入口相关 Python **8 项**及 Bash 语法检查通过。
  未整轮运行会重做资产的 build-linux.sh；实际执行了它新增的测试命令。日志
  tmp/stop-barrier-recovery-ui-build.log、tmp/stop-barrier-recovery-rust-tests.log、
  tmp/stop-recovery-host-bootstrap-test.log。

只操作指定 PICO OS 6.1 / Android 16 x86_64 模拟器。最终 Debug APK 保持原签名、
保留数据卸载后安装成功，日志 tmp/stop-barrier-recovery-keep-data.log、
 tmp/stop-barrier-recovery-install.log。APK SHA-256：
`7322978c581eb028b76a0f2248e8f9982ee11e8e2b2505b249518da40d2445cc`。

实际 UI 通过 uiautomator 读取本应用树，Tab/Enter 定位按钮，不猜空间坐标：

1. 设置→会话管理可达，Debug 入口仅发起确认，界面显示后台/终端影响。
2. 实际点击“取消停止”显示已取消，原 compositor socket 保留。
3. 再次发起确认，返回应用中心后重进设置，确认态仍保留，没有自动停止。
4. 实际点击“确认停止会话”，生产流程显示已确认退出，旧 socket 被清理。

首次一次性脚本没有兼容选中项的 `>` 前缀，主动停止该脚本并归一化标签；保留应用
状态继续后通过，没有改产品文案或跳过 UI 点击。报告 tmp/stop-recovery-ui-report.txt，
过程日志 tmp/stop-recovery-ui.log、tmp/stop-recovery-ui-resume.log。此时 supervisor
本来为 STOPPED；没有运行 ARM PRoot，故不证明从运行中会话打开停止入口、真实保存
或进程退出，也未执行 Activity 重建。

最终 APK 的真实 Wayland display.sync 回归也通过：许可持有期间请求不完成，匹配
取消恢复同一连接后完成 roundtrip。报告 tmp/stop-recovery-wire-report.txt。最终
已装 smoke **19.0 秒**通过：APK hash/SDK/ABI/Debug receivers、生产 rootfs/AppStream
probe、原 installedAt 与 home 32 KiB 保留；未重装 rootfs/运行 GPU。报告
 tmp/stop-recovery-smoke-report.md。设备测试程序/Dex/XML/provider JSON、临时 Java/
class/Dex、一次性脚本与测试二进制已清理，仅保留日志报告及项目内工具链缓存。

### 未证明与下一步

仍未对真实 JNI 500 ms 回复、calloop 注册系统调用或 Android 同步屏障注入故障。
这些不能因同源码状态机测试通过而称作完整设备异常矩阵。真实 ARM 保存/退出、
运行中停止入口、Activity 重建、未知 writer 恢复、rev-7 GPU、头显与 Release 未证。
下一步继续收敛存活未知 writer 的可解释恢复，并补剩余停止取消/异常的集成证据；
§4.3/W0/W6/S6 不关闭。

Debug 构建、安装、正式默认 smoke（本次为独立安装后的已装 smoke，非完整 GPU 矩阵）：

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
(cd SpatialStudio && GRADLE_USER_HOME=../tools/gradle-home ./gradlew :app:testDebugUnitTest :compositor-host:testDebugUnitTest :runtime-supervisor:testDebugUnitTest checkModuleBoundaries :app:assembleDebug)
bash scripts/install-linux.sh --configuration Debug --serial '<指定模拟器>'
bash scripts/smoke-device-linux.sh --configuration Debug --serial '<指定模拟器>'
```

Release 本轮 agent 未安装/测试；用户配置正式 keystore 后运行：

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
(cd SpatialStudio && GRADLE_USER_HOME=../tools/gradle-home ./gradlew assembleRelease)
bash scripts/install-linux.sh --configuration Release --allow-data-reset --serial '<指定模拟器>'
bash scripts/smoke-device-linux.sh --configuration Release --serial '<指定模拟器>'
```

切换构建环境应核对 Debug 签名。Debug↔Release 签名冲突换装清设置/rootfs/home，
先备份再供给。Release smoke 主要断言 SDK/ABI、无 probe、非 DEBUGGABLE，不覆盖
保存/关闭/停止交互、头显目视/输入或长期共存；模拟器不能替代 ARM/GPU Gate。


## Q. 供给写失败后的迟到退出回执恢复（2026-10-03）

### 问题、资料与停止线

本轮只回答：供给 Launch 写入失败，但连接仍能收到合法回执时，是否还能核实原命令
退出？原实现保留远端 writer 保护，却在 IOException 后删除 processRegistry 登记；
随后有效 Exit 被视为 UNKNOWN_LAUNCH，保护只能等整个会话退出，无法按命令恢复。

查阅 Java SE 17 [OutputStream 官方契约](https://docs.oracle.com/en/java/javase/17/docs/api/java.base/java/io/OutputStream.html)：
write/flush 可抛 IOException，没有事务回滚或“零字节送达”保证。由此不能推断
命令未执行。项目仍使用既有控制协议 v6，不新增重发、重连或 PID 探测机制。
成功证据是生产登记/回执处理器在注入传输异常后仍拒绝停止及第二次供给，匹配 Exit
才解除保护；错误 PID/无关回执必须保持保护。达到此范围即停止，不借机强杀未知 writer。

### 修复

GuestProcessRegistry 在登记时保留供给命令的写失败策略；写失败只移除普通命令登记，
受保护命令继续接受同一会话原 LaunchId/PID 的 Started/Exit。RuntimeSupervisor 仍向
原调用返回 Failed，移除无人等待的 deferred。有效非零 Exit 同样证明命令已退出，
可以解除保护，但不改变原调用结果、不写成功 marker、不自动重发供给。

### 验证与失败排查

主机 supervisor **56 项**、app **74 项**、模块边界及 Debug 构建通过；新增测试覆盖
写失败后迟到 Started/Exit、错误 PID、无关/重复终态、前置失败及会话清登记。
构建日志 tmp/writer-receipt-build.log。

仅在指定 PICO OS 6.1 / Android 16 x86_64 模拟器操作。保留数据卸载后，正式安装
入口及单独 streamed 安装均报 INSTALL_FAILED_INSUFFICIENT_STORAGE。沿用 Phase
6.1 §AI 的局部备份流程：本应用 rootfs 的 74 个普通文件共 631263190 bytes 临时
备份到项目 tmp，核对后暂时截断释放空间；同签名 streamed 安装成功后，在启动前
全部恢复并核对 SHA/尺寸/mode/UID/GID/mtime/SELinux，ctime 不保留。不修改其它
应用、系统空间阈值或 home。root adbd 恢复期间两次 pm path 返回 binder 事务错误；
恢复完毕 unroot 后查询正常。日志 tmp/writer-receipt-install.log、
 tmp/writer-receipt-streamed-install.log、tmp/writer-receipt-space-recovery.log，
逐项记录 tmp/writer-receipt-space-record.json。

最终 APK SHA-256：
`15eb53487be729430b717f9174f6eb56fb5f9ec084a17ad7bb8ac8b947e9bc84`。
普通 shell 下 app_process 加载已安装 APK，用反射构造隔离 supervisor 状态并调用
实际 registerLaunchLocked/handleMessageLocked，**26 断言通过**：完整帧送出后
write 抛异常、flush 抛异常、未 Started 的前置失败终态；原调用保持 Failed、无
遗留 deferred、保护拒绝停止/再次供给、错误 PID/无关回执不释放、匹配的非零 Exit
释放且重复幂等。使用注入 OutputStream 与回执，没有真实 PRoot/socket 故障，
不证明整体会话存活恢复。报告 tmp/writer-receipt-android-report.txt。

最终已装 smoke **16.1 秒**通过：APK hash、SDK/ABI/Debug receivers、生产 rootfs/
AppStream probe、原 installedAt 与 home 32 KiB 保留；未实际重装 rootfs 或运行 GPU。
报告 tmp/writer-receipt-smoke-report.md。
临时本地备份、Java/class/Dex、一次性脚本及设备 Dex 已清理，日志/记录保留。

### 未证明与后续

连接彻底断开或没有合法终态时，存活未知 writer 保护仍保留；本修复不提供重新连接/
终态查询，也不证明子孙进程全部退出。后续先审计失联清理与保护契约，再决定必要的
最小协议恢复设计。真实 ARM PRoot/供给、rev-7 GPU、停止 JNI/epoll 故障、Activity
重建、头显及 Release 未证明；S6/W0/W6/完整维护 Gate 保持开放。

Debug 构建、安装、smoke 与用户 Release 复验命令沿用 §P 末尾代码块。本轮 agent
不运行 Release；用户需正式 keystore，签名冲突换装会清设置/rootfs/home，应先备份。
Release smoke 只证明 SDK/ABI、无 Debug receiver、非 DEBUGGABLE 等静态项，不覆盖
真实保存/停止、头显目视与长稳共存。


## R. 控制连接 EOF 会中断供给进程（2026-10-03）

### 问题、依据与停止线

§Q 只解决连接尚能投递合法回执的情况。本轮审计完全失联后是否存在绕过保护的
强杀路径：RuntimeSupervisor.failSessionLocked 无条件 destroyForcibly；guest-init
退出 socket poll 循环后对 children 的直接 PID 发 SIGKILL。这两处都不知道供给
保护意图，现有维护计数不能提供“失联不中断写入”的保证。

参考 [Linux man-pages wait(2)](https://man7.org/linux/man-pages/man2/waitpid.2.html)
（页面版本 6.19，2026-06-05）关于 WIFEXITED/WIFSIGNALED/WTERMSIG 与被回收子进程
的语义；Rust 1.88 UnixStream 文档请求失败，未用旧资料补充接口结论。实验直接使用
项目锁定 Rust 1.88/guest-init 0.1.0、协议 v6 和现有源码，不更改产品行为。成功
证据为实际 socket EOF 后独立记录 guest-init、直接子进程与后代的终态；不以父进程
exit=0 推断写入成功。确认故障后停止扩张恢复 UI，先规划两端协议修复。

### 实验、失败排查与结果

项目工具链增加 x86_64-unknown-linux-musl target，cargo-zigbuild 构建未修改的
生产 guest-init，临时静态 C 程序通过 subreaper 回收自己的隔离子树，使用结构化
Launch argv。所有普通文件/Unix socket 均在项目 tmp 或指定模拟器的专用临时目录。
程序有有界等待和自身进程清理，不运行 pacman、PRoot 或用户应用。

主机三组实际协议实验：

1. 保持连接，命令写完临时完成标志后返回 Exit(0)。
2. 确认命令已经 exec 并写出 ready 标志后关闭连接：guest-init exit=0，直接命令
   signal=9，约 10 ms 内退出，完成标志不存在。
3. 命令先 fork 后代，再关闭连接：guest-init 和直接命令的终态同上；后代仍在约
   1 秒后正常写出完成标志并 exit=0。说明独立 guest-init 的 EOF 清理只杀直接 PID。
   **没有 PRoot --kill-on-exit，不能据此推断产品会话的后代存活或退出。**

第一次临时程序误把 waitpid(-1) 的返回值也要求等于 -1，导致回收后误报失败；修正
为接受实际返回的正 PID 后三组通过，没有修改产品源码。最终报告
 tmp/disconnect-audit-host-report.txt，构建日志 tmp/disconnect-audit-build.log。

仅使用指定 PICO OS 6.1 / Android 16 x86_64 Emulator。普通 shell 执行被拒绝 bind
FILESYSTEM socket，未放宽 SELinux/文件权限来绕过。改用该可 root 模拟器的 root
adbd 运行同一静态产物，三组实际协议序列通过：两组 EOF 分别约 10/11 ms，直接
命令均 SIGKILL，后代正常完成。报告 tmp/disconnect-audit-android-report.txt（失败）
与 tmp/disconnect-audit-android-root-report.txt（root 复现）。结束后 adbd 恢复普通
shell。root 独立程序证据不代表 app UID/ARM/PRoot，也没有重新安装或更改当前 APK。

guest-init **14 项**、runtime-ipc **4 项**主机测试通过，日志
 tmp/disconnect-audit-host-tests.log。临时探针源码、二进制、socket 与完成标志已清理；
保留日志报告与项目工具链缓存。

### 修复方案与未证明项

本轮只确认问题并调整实施顺序，**产品失联中断尚未修复**。下一步在同一模块内：

- 升级会话协议，供给 Launch 显式携带失联保护策略，Kotlin/API、runtime-ipc、
  guest-init、golden 和文档一致；普通命令保留原策略。
- Host 失联进入可见失败状态并结束等待，但保护中的 writer 不自动强杀；保留实际
  进程句柄/rootfs 使用权，不能由 socket EOF 或旧回执释放。
- guest-init EOF 后进入拒绝新命令的排空状态，继续回收受保护写入；不能先杀其根
  进程再声称保护。未知结果不补成功 marker，不自动重发原命令或启动新会话。
- 先验证前台供给进程及其子树的退出边界，再定义何时可结束会话；如果根进程退出
  不足以证明写入结束，就保留未知保护，不凭 PID 消失或 exec 成功放行。
- 覆盖写失败前后 EOF、等待取消、重复终态、保护/普通命令共存和后代进程。主机/
  模拟器原生协议证据只用于收敛实现；ARM PRoot、Android 应用死亡/强停、真实
  pacman 和 rev-7 GPU 仍需后续环境，不扩大承诺到操作系统强制终止。

这属于 §4.3/W6 的供给维护恢复前置，不关闭 S6/W0/W6 或 Phase 6。Release 未跑；
Debug/Release 构建、安装、smoke 命令仍见 §P，正式签名换装会清设置/rootfs/home。
Release smoke 静态项不覆盖供给失联、真实保存/停止、头显和长期共存。



## S. v7 供给失联保护与子树退出回执（2026-10-03）

### 失败现象、调研与停止线

§R 已证明 EOF 清理会杀供给根进程，独立后代又可能继续写入；§Q 的登记保留不足以
解决这两处问题。本轮同时修改协议、Host 和 guest-init，停止线为实际 v7 消息、
写入子树与失联路径获得证据；不将模拟器原生样本升级为 ARM PRoot Gate。

查阅 [Linux man-pages 6.19 / PR_SET_CHILD_SUBREAPER](https://man7.org/linux/man-pages/man2/PR_SET_CHILD_SUBREAPER.2const.html)：
孤儿后代被最近的仍存活 subreaper 收养，fork 不继承设置，exec 保留；每个供给
launch 需要私有监管者，主 guest-init 也须核实该能力。实现使用锁定 Rust 1.88，
未增加依赖或修改 PRoot/Mesa 上游。

审查供给配方又发现 GPG 自动启动的 agent 会成为常驻后代，使严格子树退出等待
不能结束。[GnuPG 命令模式](https://www.gnupg.org/documentation/manuals/gnupg/Agent-Commands.html)
支持随所带命令结束 agent；[2.4.8 上游源码](https://github.com/gpg/gnupg/blob/gnupg-2.4.8/agent/gpg-agent.c)
显示原 PID exec 所带 argv，agent 子进程检测父命令退出。只验证这个生命周期边界，
不改签名规则、不读取用户 keyring，不把宿主实验称为 ARM pacman 成功。

### 实现

- 会话协议 **v7**：Launch.protect_on_disconnect、Exit.tree_exited，缺省 false，
  非布尔拒绝；API、runtime-ipc、guest-init、golden、协议与模块约定同步。Host
  所有回执校验当前版本，错误版本不消费登记；会话启动仍 re-stage 当前 guest-init。
- 六处供给命令显式保护。Started.pid 是私有监管者；建立并核实 subreaper 后 fork
  命令，回收根命令及孤儿后代至 ECHILD，再返回根命令状态。根命令信号退出折算
  128+signal；监管者被杀时 tree_exited=false。能力/准备失败在写入前拒绝，
  未 fork 的空子树失败可回 pid=0/127/tree_exited=true。
- 主 guest-init 建立并核实 subreaper，接管异常监管者后代。保护存在时拒绝其 kill
  与整个 shutdown；EOF 后不接新命令，只终止普通直接 launch 的进程组，排空
  保护中的监管者/被收养后代至 ECHILD。未知 wait 错误保持阻断，没有超时强杀。
  SIGCHLD 自管道非阻塞/CLOEXEC，监管者不持有协议 writer。死亡监管者 PID 移出
  活跃集合，未知保护独立保留，避免普通命令复用该 PID 后错误解除保护。
- Host 失败进入 FAILED 并结束 pending 等待；有保护则跳过 destroyForcibly，保留
  实际进程句柄/rootfs 使用权。受保护 Exit 必须 tree_exited=true 才解除保护；
  未确认树返回 Failed，不补 marker、不自动重发。完全失联的检查只核实整个会话
  进程退出，不能推断原供给成功。
- keyring 初始化/填充及 GPU pacman 经 gpg-agent --homedir /etc/pacman.d/gnupg
  --daemon 携带原结构化 argv；首次初始化先确保 home 目录存在。私有监管者保留
  命令状态并等待 agent 自然结束，不以 agent 的零退出覆盖命令失败。GPU 配方
  升为 **gpu-rev-8-mesa-26.2.2-owned-agent**；未改 Mesa artifact。

### 主机与模拟器验证

API **20 项**、supervisor **57 项**、app **74 项**、模块边界、Debug assemble 通过；
日志 tmp/writer-protection-owned-agent-build.log 与 -boundaries.log。Rust fmt 和
既有主机子集 **93 项通过、1 项忽略**，排除 Android 依赖 crate 同 §P，日志
 tmp/writer-protection-owned-agent-rust.log。bootstrap **8 项**与 Bash 语法检查通过。
没有重跑会重做资产的整轮 clean/build-linux.sh，不扩大为全 workspace/full smoke。

新增 scripts/test-guest-init-linux.sh 并纳入 build-linux.sh，以项目 Zig/Rust 静态
构建生产 guest-init，通过真实 Unix socket/fork/exec/subreaper 验证。最终 **15 组**
在主机和指定 PICO OS 6.1 / Android 16 x86_64 Emulator 的 root 原生环境均通过：
普通命令；受保护 EOF；根进程先退/setsid 后代完成才回 Exit；监管者 SIGKILL
不确认树而 EOF 排空后代；kill/shutdown 拒绝；exec 失败；普通/保护共存；非法
布尔/旧版本；部分帧；seccomp 拒绝 subreaper 时不执行写入；非零/信号根命令
与成功后代共存仍保留失败；未消费 Started 及部分下一帧时失联仍完成写入。
保护序列约 1 秒，完成标志在树退出前存在，不以睡眠替代终态。实际 seccomp 只
作用于测试子进程，未改系统 SELinux。日志 tmp/writer-protection-lifecycle-final-host.log、
 tmp/writer-protection-lifecycle-final-android.log。普通 shell bind 的限制见 §R；
root 证据不代表 app UID 或 ARM PRoot，结束后恢复普通 adbd。

GnuPG **2.4.8** 的三组宿主实验把生产 guest-init 放在项目宿主 PRoot 内，bind
/run 与 /var/run 至项目临时目录，并使用临时专属 keyring：普通 GPG 命令结束后
仍需显式结束其 agent；命令模式 **4.02 秒**自然结束且 exit_code=0；/bin/false
同样 **4.02 秒**排空而保留 exit_code=1。三组均收到 tree_exited=true。报告
 tmp/writer-protection-gpg-final-report.json，日志 -final-probe.log。

最终 Debug APK SHA-256：
`8a1f7246f64a8c89e8f2fa16d94a77ce1d684b7e96f1b29dd0480e544e634504`。
保留原签名；用户重新指定测试实例后先核对 Emulator/READY/STOPPED/home，再直接
streamed 增量安装成功，没有卸载、清数据或跨实例恢复文件，日志
 tmp/writer-protection-final-install.log。最终普通 shell 的 app_process 加载实际安装
APK，在隔离目录注入 Process 与准入状态，实际 registerLaunchLocked、handleMessageLocked、
onGuestDisconnectedLocked、releaseRootfsIfExited、prepareStartLocked 及供给 argv
生产路径 **25 断言通过**：当前 v7/保护 wire、旧版不消费、未知树拒绝停止/重复
供给、受保护失联不强杀/保留 rootfs 使用权/拒绝重启、整体退出收敛、已回收非零
退出收敛、普通失败清理、GPG argv 保持结构化。报告
 tmp/writer-protection-final-host-android-report.txt。注入 Process 不是实际 PRoot
终止证明，与上面的原生进程实验分别记录。

最终已装 smoke **13.7 秒**通过：已装 APK SHA、SDK/ABI/Debug receivers、生产
rootfs/AppStream probe、原 installedAt 与 home 32 KiB 保留；报告
 tmp/writer-protection-final-smoke-report.md。未重装 rootfs/跑 GPU；--full 未跑，因为
指定 x86_64 Emulator 的 Houdini 不能运行 ARM ptrace PRoot，停止线见 Phase 6.1 §L。

### 失败排查与清理

第一次 Rust 构建漏加 golden Exit 新字段，补全后通过；C 指针断言改为显式布尔。
Gradle 首次把 JVM API 测试误写成 testDebugUnitTest，改为 :runtime-supervisor-api:test。
首轮候选 SHA 046e…dc51 曾因空间不足使用本应用 74 文件/631263190 bytes 校验
备份释放空间，全部恢复 SHA/尺寸/mode/UID/GID/mtime/SELinux 后才启动，ctime 不保留；
该候选 21 Host 断言和 16.3 秒 smoke 不继承为最终 APK，最终已独立重测。
后续死亡 PID 复用边界已修复并加主机回归。初期指定实例连接中断，未转用真机；
用户重新指定可用实例后重新核对状态并完成上述最终验证。

GPG 初次默认 socket 曾落到宿主运行目录，已停止该测试 agent 并清理其专属目录；
后续以项目内 PRoot bind 路由。过长 bind 前缀导致 socket 路径超限，缩短项目临时
前缀；超时后的 Python file reader 需重新建立，修正后读到终态。旧实验把 PRoot
放在所测命令里面，得到 /bin/false 的零状态；检查上游后发现 PRoot 使用最后退出
tracee 的状态，这是实验结构偏差。改为 guest-init 在 PRoot 内，再核实 0/1 退出码，
没有以原偏差认定 GPG 丢失状态。旧失败日志 tmp/writer-protection-gpg-probe.log 保留。

临时 GPG keyring/socket、下载的上游审查源码、Java/class/Dex、隔离状态、一次性
脚本与设备原生程序已清理，测试专属 agent 无驻留。此前 74 备份均有完整恢复记录，
再次核对本地备份 SHA/尺寸后删除；最终安装未使用这些备份。正式 C 回归源码/脚本
保留入库，报告、日志和项目构建缓存保留。

### 未证明、下一步与 Release

ARM PRoot 对 subreaper、孤儿收养、等待及 GPG/keyring/GPU rev-8 的实际行为未证，
不能从 root 原生或宿主 PRoot 推出 ARM 供给 Gate。监管者异常死亡时的连接存续
恢复及进一步 Host 等待取消/写失败集成矩阵仍待补；当前未知保护没有自动强杀期限。
Android 强停/外部 kill 可终止保护，程序不能承诺阻止操作系统终止。真实 pacman、
窗口保存/停止、Activity 重建、头显与 Release 未跑。§4.3/W6/S6/W0 保持开放。

Debug 构建/安装/smoke 命令沿用 §P；bash scripts/test-guest-init-linux.sh 可复验
宿主矩阵。Release agent 未安装测试；用户需正式 keystore 并按 §P 命令构建、安装
和 smoke。签名换装需卸载重装并清设置/rootfs/home，应先备份；Release smoke
静态项只覆盖 SDK/ABI、非 DEBUGGABLE 与无 Debug receivers，不覆盖失联、保存
关闭、头显目视、长期共存及本模拟器不能运行的 ARM/GPU 路径。

## T. 异常供给的全部后代退出后自然结束会话（2026-10-03）

### 失败、问题与停止线

§S 的私有监管者被杀后，未知保护会阻止 shutdown。即使孤儿写入已完成并被回收，
连接仍存续时主 guest-init 也一直等待新请求，Host 的只读检查只能看见活会话，
无法收敛维护准入。生产原生回归新增该序列，旧实现在写入完成后仍触发 6 秒
bounded wait 失败；日志 tmp/connected-drain-before-host.log，失败后仅清理测试子树。

问题限定为：未知结果能否在**整个会话所有后代已退出**时自然收敛，而不冒充命令
成功或杀死普通应用。停止线为真实 socket 保持连接、监管者被杀、孤儿完成、自然
EOF/会话退出，并证明普通应用仍活着时不结束；不承诺单独恢复仍有常驻应用的会话。

查阅 [Linux man-pages 6.19 / wait(2)，2026-06-05](https://man7.org/linux/man-pages/man2/waitpid.2.html)：
WNOHANG 返回 0 只表示尚无终态，不能当作没有子进程；ECHILD 才表示等待范围没有
未回收子进程。默认范围可能排除非 SIGCHLD clone，__WALL 覆盖全部类型。延续
§S 的双层 subreaper 前提，并用实际非 SIGCHLD clone 验证，未修改 PRoot 上游。

### 修复与验证

reap_children 返回是否明确 ECHILD；EINTR 重试，0/未知错误不放行。只有未知保护
存在、活保护监管者及登记子进程均为空且明确 ECHILD 才自然结束会话。没有补发
原 launch 的 tree_exited=true，没有重发供给或强杀普通应用；Host 仍按 EOF/FAILED
与实际 Process 退出观察收敛使用权。普通进程或未知后代仍活着时继续等待，没有
恢复期限。私有监管者、主 reaper 和 EOF 排空统一使用 __WALL。

新增生产策略单测，Rust 子集 **94 项通过、1 忽略**，fmt 通过，日志
 tmp/connected-drain-rust.log。API **20**/supervisor **57**/app **74**、模块边界与
Debug assemble 通过；Kotlin 未变，日志 tmp/connected-drain-build.log。

最终真实进程矩阵扩至 **18 组**：主机原生和 --with-host-proot 的项目宿主 PRoot
各 18 组通过，正式入口 bash scripts/test-guest-init-linux.sh --with-host-proot；
日志 tmp/connected-drain-formal-host-proot.log。指定 PICO OS 6.1 / Android 16
x86_64 Emulator root 原生同一 18 组通过，日志 tmp/connected-drain-after-android.log。
新增序列证明：连接未关闭时异常树排空后约 1 秒自然结束；普通进程持续 2 秒时
等待其正常完成，不强杀；非 SIGCHLD clone 后代完成后才发确认回执；正常空会话
仍接受后续命令，不因本策略误退。原 15 组失联/拒绝/版本/失败语义继续通过。

最终 APK SHA-256：
`264577387796b7d8cbd455b017e7c51d1531fd1f83c4d8600982b6b12a0bcaef`。
增量安装成功，未卸载/清数据，日志 tmp/connected-drain-final-install.log。已装 smoke
**13.8 秒**通过，原 rootfs installedAt/home 32 KiB 保留，报告
 tmp/connected-drain-final-smoke-report.md；没有重装 rootfs、供给 GPU 或跑 --full。

没有重复 §S 的注入 Host 25 断言：将实际已装 §S APK 的 **20 个 Dex**逐项 SHA 与
本轮 APK 比较，全部字节相同，报告 tmp/connected-drain-host-dex-identity.json。
故只继承不变 Host 字节的断言证据，新 guest 行为由上述真实进程矩阵验证，不把
它们混称 ARM PRoot 或完整 app 会话恢复。

### 产物核对与清理

核对 guest-init 时全文件 SHA 初次不符；沿构建链检查发现 Cargo 与 nativeBinaries
相同，APK 与 AGP stripped 输出相同。strip 修改非加载区域，program headers 和
**4 个 PT_LOAD 的全部文件字节**均与当前 ARM Cargo 产物相同，未打入旧 guest-init。
报告 tmp/connected-drain-arm-asset-identity.json；没有为使 SHA 相等去修改产品 ELF。

设备程序/标志、临时 PRoot launcher、产物比较副本与一次性 smoke 脚本已清理，adbd
恢复普通 shell；无测试子进程驻留。正式 C 测试与 --with-host-proot 入口保留入库，
报告/日志与项目构建缓存保留。

### 未证明与下一步

这仅解决**全会话已排空**时的未知保护收敛。普通应用或后台服务长期存活时仍保留
保护，未提供单命令子树恢复；不将父 PID 消失视为可重写。Host 的实际 socket 写
失败与等待取消集成矩阵待补。宿主 PRoot 与模拟器 root 不替代 ARM PRoot/实际
keyring、pacman、GPU rev-8、应用保存、Activity、头显或 Release。§4.3/W6/S6/W0
和本阶段退出清单保持开放。

Release agent 未安装测试；Debug/Release 构建、安装、smoke 命令见 §P。Release
需正式 keystore，签名换装卸载会清设置/rootfs/home；静态 smoke 的 SDK/ABI、
非 DEBUGGABLE、无 Debug receivers 不覆盖上述失联恢复、真实保存和头显/长稳项目。

## U. 最新 Debug 真机安装交接（2026-10-03）

用户将后续测试目标切换为真机，明确禁止对模拟器执行操作；本轮只安装并准备环境，
等待用户手动测试反馈，不继续自动验证。目标为 PICO Swan B3110，Android 16/API 36、
arm64-only、PICO OS 6.2.0，build incremental 为 20260929123621。

### 失败、处理与已验证

旧应用虽然也是 DEBUGGABLE，但新旧 Debug 签名不一致，正式安装入口检测到签名冲突。
按根 AGENTS.md 的长期授权，install-linux.sh --configuration Debug --serial
'<指定真机>' --allow-data-reset 卸载后重装；**原应用设置、rootfs、已安装的 guest
软件及 Linux home 已清除**。没有使用模拟器备份，没有恢复原 home 文件或原 guest 软件。

安装入口已启动 LaunchActivity。实际已安装 base.apk SHA-256 与 §T 最新产物一致：
`264577387796b7d8cbd455b017e7c51d1531fd1f83c4d8600982b6b12a0bcaef`。
随后只调用既有 ensure_rootfs 恢复 APK 自带的离线 rootfs/guest-base；rootfs 20260815
进入 READY，foot/yay 可执行与 AppStream 元数据存在性检查通过。安装和恢复记录见
tmp/latest-swan-install-only-20261003.json；未留设备测试程序或临时 guest 进程。

### 未证明与下一步

本轮没有运行自动 smoke、PRoot session、供给、包事务、GPU、窗口或性能测试；
恢复 READY 不代表上述 Gate 通过。§S/§T 的模拟器/宿主证据仍保留其原环境边界，
不能改写为当前真机验证。S6/W0/W6、ARM subreaper/GPG/rev-8 及头显 Gate 仍开放。
后续只在用户指定真机测试，当前等待手动反馈和下一步要求。

Release 未安装、未测试；正式 keystore 与构建/安装/smoke 命令见 §P。签名换装仍会
清数据，Release 静态断言也不覆盖保存退出、头显目视与长时间共存。
