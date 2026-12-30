# 补丁制作、安装与 Wine 隔离

[环境安装、补丁与升级恢复](README.md)

## 261230 驱动增量发布与 Debug 安装

2026-12-30，B3110，PICO OS 6.4.0，普通 Debug 1.3.0（6）。[GitCode 正式附件](https://gitcode.com/CookedMelon/SpatialStudioApp/releases/download/patches-261230/environment-patch-261230.tar)由 `938e8120194` 对应的配方制作。按公开直链匿名分段读取完整 8,878,080 字节，SHA-256 `41086f6c6eee67561e86be181ae2fe4a9b73cbe22f141d648a9661791c3bd2a7` 与本地成品和远端记录一致，登记为[单卷增量](../../../../environment-patches/261230/artifact.json)。

SBK `debug checkModuleBoundaries`、`prepare.py --require-verified-coverage` 和 `verify-apk-environment.py` 通过。实际导出的 APK 摘要前缀 `28d8873c418e`，通用与 Wine 下载及进度清单和源码一致，不含补丁负载。与前一版 APK 比较，rootfs、前三包元数据及 Wine 清单不变。从 260815、261214、261215、261222、261230 到新目标依次需要 4、3、2、1、0 个补丁。仅核对路径和下载量，未在设备逐个安装。

`scripts/test_initial_software.py` 通过 7 项，`test_pending_device_coverage_does_not_block_debug_or_claim_release_acceptance` 预期严格模式拒绝待验覆盖包，实际未抛出异常。用上一版 APK 的 261222 选择清单独立复现相同断言；两版都没有声明替代旧版本的覆盖包。

保留数据覆盖安装后，设备 Debug 摘要与导出物一致，Release 不变。安装前后 Host 和 Guest 均为 261222，无未完成事务，受管驱动为 26.3.2（rev-20），原有 Wine 261229-1 保持。未启动工作台，未确认更新。15 项设备设置无差异，休眠仍为 10 秒。[共享图像实测](../gpu.md#mesa-2633-共享窗口实测)使用同一驱动的临时加载，不代表此 APK 的提示、下载、实际安装、记版和更新后出图已验收。

## 公共执行入口、补丁模板及稍后继续使用静态交付

2026-11-05，P8-002。针对下述两个用户问题完成代码修订：初始应用、GPU及本地脚本补丁共用ensureProvisionSession，在actor gate内核对RUNNING、真实PRoot存活及控制输出连接后复用唯一会话；保留维护租约、真实退出与逐包提交，不以重启或改版本号绕过。脚本补丁对维护准入、会话、事务开始、暂存、apply和verify分别记录固定阶段及结果，异常诊断不写命令或文件正文，工作流不再将普通准备异常一律归因为默认应用未装完。

“稍后”改为CONTINUING_EXISTING，只读复核更新询问时的已提交旧版本、刷新目录并再次核对，然后进入UPDATE_DEFERRED允许继续使用；引导直接打开管理页，窗口恢复及前后台切换不重新询问。本次进程内保留暂缓决定，主动检查或新进程才再次询问。原始未完成初始化基线、异常版本或中断事务不因此获得继续使用资格，暂缓分支不下载或执行补丁、不调用新目标完成断言、不将更新标为SUCCEEDED。新增规格覆盖旧版本继续使用、未初始化基线拒绝、版本变化拒绝及迟到/重复确认。

配方构造增加scripts/new-environment-patch.py和environment-patches/templates/local-script-v1，固定身份、起点、apply/verify参数及双语进度；未填写实现显式失败且制作工具拒绝打包。scripts/initial-software/contract.py由制作与APK装配共用，核对版本、离线/保留规则、effects与operations、双语步骤及顺序。offline-initialization保留固定完整Host阶段，local-script-v1保留增量操作体；生命周期与记版由公共APK代码承担，不复制进各补丁。设备执行前将已校验成品内三份元数据与APK清单进行结构比较，忽略对象键顺序但保留操作/步骤数组顺序。两份已发布成品的元数据均与当前配方一致，未改成品、发布清单或基础rootfs；无需重制261103。

静态检查包括共用配方校验、两份现有最终归档内元数据核对、模板JSON解析/Python编译/Bash语法、Python源码编译、TODO和差异格式检查；全部通过。Debug assemble、checkModuleBoundaries及app/runtime-supervisor的测试源码编译通过，未运行JVM、Python或设备测试。构建曾遇到工作区并行修改未完成的WorkspaceEnvironmentMode引用及Kotlin增量缓存异常，最终使用-Pkotlin.incremental=false编译通过，没有修改其他任务的源码。引导样式检查为0错误0警告，继续使用现有PicoTheme、BasicAlertDialog、Button、Text及窗口背景，既有OnboardingSuccess固定颜色保留，没有增加组件、颜色、材质或悬停行为。

项目BOM为6.1.9，联网读取[官方中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)及[WindowContainer生命周期](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_管理-windowcontainer-的生命周期和状态.md)，核对ON_RESUME会随前台恢复触发，因此不能作为重新询问暂缓更新的依据；本轮移除该业务监听，沿用已有导航API。在线知识不能替代OS6.2目标固件交互证据。

最终交付Debug APK（`downloads/apks/SpatialStudio-environment-patch-and-defer-fb8ad5b648a92d19-debug.apk`）为94203230字节，SHA-256为fb8ad5b648a92d1971847c56e1b77b82d2207e486bd05401a1015c68e273c3d2。APK环境清单/负载排除检查通过，经scripts/install-linux.sh --configuration Debug --apk指定固定快照并以--no-launch保留数据安装，设备安装APK摘要一致。有效供给为既有Debug本地testing及固定rootfs/补丁成品清单；未启动或重启应用、运行Guest、发起更新、注入输入、截图或清数据，没有Release构建/部署。

安装收尾只读发现，既有JSONL在UTC08:03:01接受261102-1，08:03:02.766468记录261103/upgrade-exclusions完成、耗时1404毫秒，08:03:03.507301记录catalog完成、17/17项。此时Host和Guest均为261103。Agent没有发起该更新，日志未绑定最终交付APK身份，因此只记录已有事务完成，不把它提升为最终交付版的复验。已有环境无需清数据或重跑；“稍后”原交互、窗口/前后台恢复不重复提示，以及全新初始化链仍待用户在适当环境手动确认。两项原问题保持待验证，G0～G6及Release验收状态不变。

## 稍后更新返回欢迎页并重复询问

2026-11-05，P8-002。用户报告发现更新后点击“稍后”返回使用前的起始页，随后仍出现更新弹窗。静态确认OnboardingPage在UPDATE_DEFERRED时将started清为false并将step重设WELCOME；EnvironmentUpdatePrompt的ON_RESUME观察器又对UPDATE_DEFERRED调用prepareExisting，重新生成同一更新询问。暂缓更新被错误绑定到重跑引导及前台恢复，而非继续使用已安装环境。本轮尚未主动复现，既有用户反馈与源码足以开始修正。

已按上节静态交付修正暂缓分支；用户反馈与旧代码明确对应，原交互尚未取得修订版复验。未授权Agent运行测试，不能将构建、安装或其它既有更新日志当作“稍后”交互通过。

## 清数据后初始化在261103补丁前失败

2026-11-05，P8-002。用户报告清空应用数据后重新安装，两次尝试均显示“环境安装或升级失败”。定位阶段仅经scripts/adb-linux.sh读取用户操作留下的JSONL、安装包身份、版本元数据及存储余量，没有启动或重启应用、执行Guest命令、重跑初始化或清数据；后续静态修订及仅安装见上节。定位时现存日志只覆盖清数据后的最近一次初始化，不能据此声称已取得两次独立失败记录。

目标为PICO Swan、Android16/API36、PICO OS6.2.0，build为20261030112520。普通应用com.zkwz.spatialstudio为Debug，versionName=1.0、versionCode=1、targetSdk36，已安装base.apk的SHA-256为8b697d871762728802359e0aad3d4e43965dc54fba81ad03b368d14236954520；独立initialization.networktest包的旧日志不用于本次结论。固定基础rootfs为20260815，目标环境链为260815→261102-1→261103。

设备JSONL的UTC时间07:28:34记录基础rootfs安装成功并进入READY；261102-1的overlay、configuration、默认应用、GPU及credentials步骤随后完成。07:30:34.851930开始261103/upgrade-exclusions，.852195～.852539出现一次session_start，.852869立即记录该步骤FAILED，累计约138.8秒、完成15/17项；没有该补丁的bash启动事件。261103成品已经过导入和安全解包，故障位于执行前。Host与Guest环境版本均为261102-1，没有pending事务或runtime/environment-patches目录，已激活负载仍为261102-1；存储余量超过800GiB，不支持将本次失败归为下载或空间不足。

源码与日志相符：GuestProvisioner.applyEnvironmentPatch无条件调用RuntimeSupervisor.startSession，返回false即终止；前一补丁的ensureInitialApplications已经启动唯一PRoot并保持RUNNING。SessionStateMachine.onStartRequest只接受STOPPED/FAILED，已有活进程或RUNNING状态会拒绝重复启动，prepareStartLocked因此返回空，startSession返回false。执行器将“已有会话，不能重复启动”误当成“无法准备会话”，尚未进入beforeWrite及补丁脚本就报告失败。重复从空数据走同一安装链仍会命中该逻辑。底层拒绝第二个会话符合单PRoot约定，责任在补丁执行器的复用判断。

工作流还将普通异常折叠为“基础环境已安装，但默认应用尚未准备完成”，并建议关闭包管理任务重试；本次默认应用已完成，该提示无法解释真实失败。修复应在补丁入口复用现有RUNNING会话，仅在需要时申请启动，并保留维护互斥、受保护命令退出检查和逐包版本提交；不得通过重启会话、吞掉失败或直接改版本号绕过。失败诊断应区分会话准入与补丁执行阶段，不记录命令或文件正文。

公共入口已完成静态修订并仅安装，见本页交付记录；安装收尾的既有事务日志及版本已为261103，不能继续将261102-1写作当前状态。完整初始化与最终交付版的原操作仍待用户复验，不清数据、不自动重放。Android Release不在本轮范围，G0～G6状态不变。

## Wine独立能力清单与Debug仅安装

2026-11-12，P8-012、P6.1-036。wine-261111成品已发布并匿名完整核对；最终Debug构建、285项相关JVM和35项配方检查通过，APK静态检查确认Wine下载清单、原版游戏图标及wine前置属性存在，未包含Wine归档。通过scripts/install-linux.sh --configuration Debug --no-launch保留数据安装成功，未启动应用、执行补丁或初始化prefix，未注入点击；不将安装成功视为Wine运行或商店完整流程通过。游戏包及仓库索引的PGP签名待密钥方案确定，详情见[独立能力供给](../../../research/runtime/wine/README.md)。Release与G0～G6状态不变。

## 制品检查策略清理与Debug仅安装

2026-11-12，P8-013、P8-012。最终Debug、模块边界、app/rootfs/package-manager规格源码编译通过；Python208份、15份受影响Bash语法及样式静态检查通过，未执行本轮单元测试。APK静态检查确认Wine目标261112、融合版前置能力及原图存在，未包含Wine/游戏归档或应用验签公钥。无签名目录包含27个应用，融合版合集含87个包和数据库、0个签名文件，原26个公开入口保持；主机目录与HTTPS服务就绪，不代表设备下载或安装已验。

通过scripts/install-linux.sh --configuration Debug --no-launch保留数据安装成功。安装未启动应用、执行Guest或修改用户版本文件，不清理rootfs/Linux home，不启动游戏或注入点击，不重新上传旧应用。新Wine按需安装、两次点击游戏安装及旧应用安装兼容仍待用户手动验收；CLI通用doctor未识别当前项目SDK/PICO_HOME，沿用已通过的项目Gradle与ADB入口，未修复工具环境。当前清理范围及55组路径见[审计记录](../../../research/delivery/artifact-validation-removal.md)，Android Release及G0～G6不变。


## Wine干净环境独立Debug交付

2026-11-12，按用户要求使用既有initializationGate构建完整应用，独立包名com.zkwz.spatialstudio.initialization.wine261112，桌面名称“SpatialStudio 初始化验证”。本次APK使用当前工作区的公共清理、独立Wine补丁及融合版供给实现；仅公共清理形成独立提交，Wine功能改动未并入该提交。Debug构建和模块边界通过，静态确认target/compile SDK36及可调试属性，按项目脚本--apk与--no-launch安装成功。安装前该包不存在；安装后与普通SpatialStudio属于不同UID，且私有files下无linux、wine-downloads或wine-payloads，普通应用保持安装，未复制其rootfs、home或Wine状态。未主动启动新应用、初始化Linux、安装Wine或运行游戏，完整干净安装及游戏运行由用户手动验收。共享目录仅可能复用公开下载归档，不代表继承已安装环境；Android Release不在本轮范围。


## 干净初始化缺少仓库预处理程序

2026-11-12，用户报告“SpatialStudio 初始化验证”两次出现环境安装或升级失败。本轮仅按普通UID只读取得该独立应用已有结构化日志、会话日志及相关程序文件状态，没有主动启动应用、执行Guest、重放事务或清理数据。保留日志覆盖一轮完整初始化，不能据此声称已取到两轮同因证据。

该轮rootfs下载/解包成功，基线260815被接受，通用261105覆盖完成；inspect中pacman -T返回127并输出缺失目标，属于缺依赖的正常返回。protection-bootstrap的apply和verify都退出0。随后install-firefox调用/usr/local/bin/package-service --prepare-repository时在约2毫秒内退出127，尚未执行实际pacman安装；只读确认Guest的usr/local/bin下没有package-service，而APK包含assets/guest-bin/package-service。因此该轮明确根因为公共供给部署顺序：校验清理新增离线DB预处理调用，初始化仅在末尾tools阶段stageHostFiles，首次调用时辅助程序尚不存在。错误不来自Wine、namespace或签名验证，Wine安装流程尚未到达。

GuestProvisioner.runManagedPackageCommand已在调用预处理程序前，使用APK自身成品经既有stageGuestExecutable原子部署package-service；缺少资产明确失败，不用旧文件或跳过DB处理。该入口统一覆盖初始应用与GPU离线事务，保留单PRoot、维护使用权、真实退出状态和无签名策略。现有后续工具供给保留，未修改Proton/Wine源码或补丁归档。Debug及模块边界、runtime-supervisor规格源码编译通过；未执行本轮单元测试或设备运行验证，状态为待用户复验。

失败实例保留了environment-version.json.pending。覆盖APK并不能变成干净环境，本轮不删除该标记、不改写版本或重放已中断安装。为履行用户原定干净安装验收，另行构建独立Debug包com.zkwz.spatialstudio.initialization.wine261112r1，名称“SpatialStudio 初始化修复验证”；新增initializationGateLabel构建属性仅改变独立验证实例标签，普通应用默认值保持。通过项目--apk与--no-launch入口仅安装，普通应用和失败实例均保留，未复制旧Linux/Wine状态。完整261105初始化、随后Wine261112按需安装及融合版运行仍待用户在新实例手动验证；不标记问题已解决，Android Release不在本轮范围。


## Wine补丁入口版本不一致

2026-11-12，用户手动完成修订实例通用261105初始化，初始目标、保护及后续步骤均成功；Wine261112的apply脚本约13毫秒退出1。只读取得的实际入口仍只允许旧261111目标，实际调用目标261112；Python安装体未执行、运行时目录未创建。通用初始化顺序回归已获本次实际记录支持，Wine另立补丁入口问题，失败事务不自动清理。修订与授权范围见[Wine入口故障](../../../research/runtime/wine/setup.md#wine261112入口目标版本错误)，Wine及游戏尚未通过验收。


## Wine独立实例干净安装及配置窗ABI修订复验

2026-11-12，用户明确授权清空“SpatialStudio 初始化修复验证”并由Agent完成初始化、Wine与融合版安装和运行。仅操作独立包com.zkwz.spatialstudio.initialization.wine261112r1，Debug/targetSdk36/arm64，PICO B3110、Android16、固件20261106071857；普通SpatialStudio和旧初始化实例保留。命令类别为项目ADB的精确pm clear、正常LaunchActivity、Debug provider调用正式初始化/StoreController/能力工作流、同UID诊断原语及Linux Surface截图，保持单PRoot/Smithay及GPU，不使用namespace。

干净通用261105初始化SUCCEEDED；Wine261112-2经确认后实际apply/verify/提交和catalog收尾通过，未自动安装游戏，第二次安装请求后融合版4.1-1安装Completed，随后真实主菜单画面通过。已修复先前package-service部署顺序、补丁入口目标版本、运行时硬链接触发tar data_filter与catalog进度段未开始的具体故障；没有关闭提取保护、伪造版本或删除pending冒充成功。

用户报告配置小窗持续存在后，确认wineboot等待setupapi的rundll32忙循环。QEMU10.0.13错误把64位代码INT80的i386 TLS调用243按64位表解释，且user_desc不符合16字节UAPI；原版有效请求实机EFAULT，0009候选通过GDT/LDT FS实读、set/get及EFAULT/EINVAL/ENOSYS、原生64位调用。公共修订不改Wine/Proton/游戏，不操作宿主TLS或权限，无LTO/采样插桩。

最终wine-261112-3成品219576320字节，已发布并由APK固定下载清单校验；Debug与模块检查通过，同一独立包保留数据更新。由正常应用中心open触发确认、升级2→3，apply约56.2秒/verify约13.6秒通过，能力IDLE；Guest/Host Wine均3且pending不存在，通用仍261105。旧测试prefix更名保留后仅一次正常打开创建新prefix，Wine配置窗及wineboot/rundll32自然退出，无强关/隐藏；最终窗口仅游戏、968×575有效Surface，实际截图已确认进入关卡。Agent无游戏点击，菜单后数据可能含用户交互，不作为纯启动性能基准。

证据为tmp/wine-clean-test/final-flow.log、int80-final-probe-session.log、wine3-flow.log、wine3-final-windows.json及wine3-game-current.png；详细机制、固定清单与保留项见[Wine能力记录](../../../research/runtime/wine/README.md)。设备临时原语和候选二进制已精确清理，用户正在使用的游戏保留。最终3未重复全量pm clear链，覆盖范围为已证实的干净2安装、2→3升级和新prefix；所有来源/中断矩阵、加载性能、长期稳定和其他Windows应用仍开放，不提升Release、verified或全项目Gate。


2026-11-12用户随后确认普通SpatialStudio Debug的当前Wine/融合版完整验证通过，确认范围为Wine261112-3与融合版4.1-1，客户端据此标verified；加载性能、Release和其他Windows应用不据此提升。按用户要求已将此前普通版主进度/花园备份恢复到当前default prefix，覆盖前文件另存持久本机目录，恢复时游戏未运行且未重新启动；个人存档与恢复记录均被Git忽略，见[确认及恢复范围](../../../research/runtime/wine/integration.md#用户完整验证确认与存档恢复)。

## Mesa通用增量补丁与累积起点验收

2026-11-15，独立通用261115已制作、GitCode发布及匿名完整下载核对，8878080字节；唯一支持起点为过去所有通用补丁完成后的261105，不是干净260815。正式选择保留旧261105成品并后接261115，首次链为260815→261105→261115、已有261105只取得新包。旧初始化仍按其负载使用26.2.2/rev18，新包替换实际驱动及检查后才写26.3.0/rev19，APK仅在成功提交后激活新负载身份；不以新APK全局标记把旧驱动提前记新，也不修改Wine链。

用户授权的现有环境中，操作体apply/verify成功且版本文件所有字节未变；最终Debug的正式入口显示UPDATE_CONFIRMATION、来源261105/目标261115，匹配request确认后真实下载、解包和公共单PRoot执行成功，流程SUCCEEDED/READY/RUNNING；Guest/Host通用版本261115一致、wine=261112-3保持、无pending。最终两个串行GPU窗口及Zink一次同窗缩放通过，范围见[驱动验证](../gpu.md#mesa-2630-通用增量升级)与[完整记录](../../../research/graphics/mesa-261115-upgrade.md)。

Debug94310556字节已安装；用户明确要求清空普通SpatialStudio应用数据，pm clear成功且只读确认rootfs/账本/HOME均移除、APK保留、进程未运行，共享资源缓存（含新补丁）和项目持久备份保留。之后未启动或初始化，完整新装由用户亲自尝试；覆盖包的全部来源、用户变体、中断、低空间与Release仍不外推。

## 261115全新初始化后的运行结果

2026-11-15，用户自行完成新rootfs初始化后授权驱动复验。读取到rootfs20260815/READY、初始化SUCCEEDED、Guest/Host通用261115且无pending，激活链包含261105和261115，新环境没有Wine行。没有重新安装、执行补丁或清数据；实际Vulkan/Turnip26.3.0、Zink/GLES26.3.0、两种1920×1080实际像素和Zink同窗1600×900缩放通过，测试窗口/进程已清理，用户环境保持RUNNING。正常新装的最终目标及基础图形输出已核对；全部历史来源、用户变体、中断/低空间/下载来源切换和Release不据此补验。详见[新装后驱动记录](../../../research/graphics/mesa-261115-upgrade.md#用户重新初始化后的驱动复验)。

---

[上一节：升级、缓存与初始化故障](download.md)
