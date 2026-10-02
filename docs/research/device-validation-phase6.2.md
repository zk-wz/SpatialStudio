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
