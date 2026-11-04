# 固定镜像与网络补丁交付

> 日期：2026-11-03；范围：主机静态检查、Debug构建、公开成品发布及保留数据仅安装。运行验收见[Phase 8](../progress/phases/phase-8.md)，服务任务见[服务TODO](../../AppCenterServer/docs/TODO.md)。

## 普通版环境补丁交付

升级排除补丁261103已发布，所选链和本地testing供给已同步；脚本语法、成品逐成员摘要、版本顺序、30项包身份与当前清单一致性，以及24个新旧合集的原始包/签名/数据库成员一致性检查通过。assembleDebug和checkModuleBoundaries通过；本轮未修改工作区并行UI文件，未运行主机回归、Guest脚本或补丁。

交付APK见[SpatialStudio-upgrade-exclusions-261103-7d4ea1e22d37b30f-debug.apk](../../downloads/apks/SpatialStudio-upgrade-exclusions-261103-7d4ea1e22d37b30f-debug.apk)。最终Debug为84058301字节，SHA-256为`7d4ea1e22d37b30f521b4bd3d500311694bc492c17269348f6fa2318bf25501c`。APK静态检查确认下载元数据与选中配置一致，补丁顺序为261102-1、261103，目标版本为261103，本地应用供给为environment-261103-20261103；不含rootfs、guest-base、Mesa、共享字体、输入法、凭据组件、预装应用及新增排除脚本负载。

通过项目安装入口以--configuration Debug --no-launch完成保留数据覆盖安装，安装返回成功。Agent未发出应用启动命令，未执行rootfs初始化、Guest命令、截图、动态测试或主机回归；设备上的排除配置尚未由本轮执行，用户需手动完成补丁安装并检查有效IgnorePkg。Android Release不在本轮范围，应用审核及G0～G6不继承编译和安装结果。

## 发布身份与来源

| 成品 | 大小 | 完整SHA-256 | 清单 |
|---|---|---|---|
| 基础rootfs 20260815 | 829367415字节 | 42a4eeaa038994ffd31fa173256ef2f0ef511358eeb41b9ea1f8626391b9b319 | [rootfs-artifact.json](../../versions/rootfs-artifact.json) |
| 环境补丁261102-1 | 1422909440字节 | f830c21020f1ed185b2e7d13c0caf894ed66d40ace05f11de88ff573351adb13 | [artifact.json](../../environment-patches/261102-1/artifact.json) |
| 升级排除补丁261103 | 20480字节 | 44e7ef3ade45056e1cfdf8fb466cf80a2e63e9fc741406034345f9dcb5ad80cb | [artifact.json](../../environment-patches/261103/artifact.json) |

261103通过[独立Release](https://gitcode.com/CookedMelon/SpatialStudioApp/releases/patches-261103)发布，单卷匿名完整读取的大小和SHA-256与本机成品一致；261102-1保持原字节及原链接。新链为260815→261102-1→261103，已有261102-1只下载并执行20KiB的增量配置，不重装基础rootfs、应用或GPU组件。成品含apply/verify入口、Python实现和固定包名单，脚本只读本地pacman查询并写标准配置，不执行软件安装、升级、联网或回滚。

固定名单含客户端1.0.56的24个应用主包、3个显式附加包、共享入口包、glycin及pacman，共30个包身份；仅为实际已装项补IgnorePkg，保留用户配置及主动卸载选择。glycin保护Android隔离图片后端，pacman保护当前包服务依赖的libalpm.so.16；这不冻结其余全部传递系统库。默认与项目pacman配置均核对Include及有效排除项，成功才由公共执行器提交261103环境版本。脚本语法、成品逐成员摘要及下载清单顺序已检查；未执行Guest脚本或系统升级，实际行为待用户手动确认。

rootfs的南大、北外和哈工大候选归档均完整下载并核对原始大小和SHA-256；公共文件名为latest，下载方只接受固定字节，其他内容必须换源。GitCode的[rootfs-20260815](https://gitcode.com/CookedMelon/SpatialStudioApp/releases/rootfs-20260815)保存相同原始归档并作为最终保底，[patches-261102-1](https://gitcode.com/CookedMelon/SpatialStudioApp/releases/patches-261102-1)保存最终补丁。两份GitCode附件均匿名完整下载核验，未以HEAD或少量Range读取冒充完整摘要证据。源文件与成品来自项目公开材料及本机制作目录，未包含用户rootfs、HOME或凭据。

项目默认每卷1900000000字节，平台单附件上限仍未从官方公开正文确认；本轮两个成品均为单卷，不能据此宣称实际多卷链路已验证。构造材料直链及对应上传入口已从有效配方移除，远端既有附件保留。

## 实现责任

- artifact-download负责HTTPS换源、Range/ETag续传、有序分卷、逐卷及整体SHA-256、流式组装和私有缓存原子发布；不依赖Android/PICO或Guest协议。
- 普通APK构建只读取固定rootfs及选中补丁成品清单，不下载或制作成品；编译依赖准备使用独立显式入口，不要求复现补丁。
- Host先下载校验原始rootfs，再在本地解包阶段启动补丁预取；到达补丁时等待对应任务，解包、成员核验及本地安装进度单独显示。Guest写入串行，保持单PRoot。
- 原始rootfs先独立安装并建立基线记录，初始组件覆盖在补丁写入准入后执行；补丁执行前登记，成功后逐包原子记版。缺失、修改或不一致的版本文件跳过更新，已有中断记录拒绝自动重放；受管字体、GPU及启动默认值遵守相同退出规则。
- 应用中心实现签名目录v6的parts，并兼容v5已签单文件来源。恢复及本地文件供给先校验全部卷、组装完整合集，再安全解包与包签名核验；当前本机选择environment-261103-20261103的新签名目录，运行服务可按不可变release路径加载，旧目录保留。新24合集复用已验签537包及原数据库，应用版本保持；公开恢复仍为261102-1，本轮未上传新环境的应用合集。
- 应用构建和可选本地模拟器导入读取最终成品；模拟器未启动，导入与冷构建未实际执行。回归用例已维护，本轮仅静态编译检查，未运行测试。

最终补丁元数据记录overlayExpandedBytes=2628317857及installationBytes=6528740860，依据成品成员、包安装大小和组件展开大小保守计算。下载后、预取前以及补丁写入前分别核对所需空间；该预算不等同于真机实测峰值。调试初始化入口复用产品工作流，APK静态检查及本地构建导入用例按下载清单维护。

## 技术依据与待验范围

原始gzip及组件zstd共用native/crates/rootfs-extract的路径、链接及文件类型检查；压缩格式识别不改变提取安全约束。gzip依赖锁定为Cargo.lock中的flate2 1.1.9，使用默认纯Rust后端，许可证为MIT或Apache-2.0，依据[上游资料](https://docs.rs/crate/flate2/1.1.9)。HTTPS和Range控制采用[HttpURLConnection](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/net/HttpURLConnection.html)，GitCode发布采用[官方附件上传API](https://docs.gitcode.com/docs/apis/get-api-v-5-repos-owner-repo-releases-tag-upload-url/)。

待用户手动确认：有效环境启动时复用数据且不重复初始化；空环境的镜像下载、校验、解包及补丁安装；本地复制与预取重叠和真实等待进度；断网、换源、低空间及中断状态；多卷合集或补丁的实际下载与组装。大陆无VPN设备可达性、冷构建、完整失败矩阵及空间峰值均保持待验证，不要求为本轮验收清除已有用户数据。

## 独立测试安装

已按用户要求安装独立Debug应用「SpatialStudio 初始化验证」，applicationId为`com.zkwz.spatialstudio.initialization.networktest`，使用`-PinitializationGate=true -PinitializationGateId=initialization.networktest`构建。测试版与常用版具有不同Android UID及私有数据目录，rootfs、Linux HOME、设置、凭据和下载缓存分别保存；常用版安装身份及APK摘要保持，未复制或清除其数据。

测试APK为83986977字节，SHA-256为`a1a1e13a2f358fae276107af22d52ca0e217b1faf8b60470f0c7b5e01576661b`，文件见[独立测试APK](../../downloads/apks/SpatialStudio-network-init-isolated-a1a1e13a2f358fae-debug.apk)。Debug构建、模块边界及下载清单/负载排除检查通过，已安装摘要一致；安装后包状态为未启动，Agent未运行初始化、Guest或动态测试。

由用户从应用列表打开「SpatialStudio 初始化验证」，确认固定rootfs下载、校验和解包，再观察补丁预取、下载等待及安装进度。此独立安装从空白私有目录开始，不要求重置常用版。大陆网络、首次运行和多卷验收状态保持待用户确认。

## 用户首次初始化反馈与补丁跳过问题

用户在独立测试应用完成一次首次使用，反馈基础系统阶段结束后组件阶段几乎瞬间完成。只读检查该测试包既有JSONL及版本元数据，未启动、重启或重跑初始化。安装APK摘要与独立测试交付一致，常用版不在本次检查范围。

首次初始化run_id=1的基础镜像完成时间为累计108805毫秒；其后overlay、configuration、session、inspect、repository、keyring-init、keyring-populate、trust、applications、gpu-inspect、gpu-runtime、gpu-files、tools和credentials全部标为SKIPPED，目录刷新耗时290毫秒，累计109127毫秒记录全部15项完成。Guest规范版本文件与Host记录均为260815，APK目标为261102-1；版本文件的字节格式与固定声明一致。不能把该流程成功状态视为补丁已执行或环境就绪。

代码在版本准入返回空值时生成空补丁集合，对应步骤记为跳过；工作流以DONE与SKIPPED合计数判断完成，缺少首次初始化达到目标环境版本的断言。证据明确补丁未执行，具体版本准入拒绝原因尚待定位；不是第二阶段提前安装完成。补丁后台预下载属于独立传输调度，不代表安装成功。

问题归P8-002：首次初始化须区分未完成补丁与已有环境主动退出更新，保留用户数据及版本保护，目标版本未满足不得显示整体就绪；修复与复验保持待办，不对当前数据重置、补写版本或自动重放。

## 初始化完成判定修复交付

生产版本准入包含固定拒绝原因；版本不可读、格式异常、来源未知、Host不一致或中断时立即停止准备，不对整包标记跳过后宣布就绪。Guest路径校验以可信应用根canonical路径为锚，拒绝Guest内部符号链接并有界读取；目录祖先的系统别名不按Guest重定向处理。基线记录立即复读，补丁提交要求已准入事务，补丁链结束及目录刷新后均核验目标版本，缺少目标进入PREPARE_FAILED。该实现覆盖静默跳过及完成断言缺口；原测试包具体准入拒绝原因缺少日志，不能把路径别名推断写成已证实根因。

修复独立Debug为84018233字节，SHA-256为`c284139990cbc1f9869d246c4cd5e64378c36b9e8f449a93be28a24cd501befc`，文件见[修复测试APK](../../downloads/apks/SpatialStudio-network-init-fixed-c284139990cbc1f9-debug.apk)。assembleDebug、checkModuleBoundaries、rootfs-manager与app的回归用例编译及APK清单/负载排除检查通过；用例未执行。已覆盖安装到同一独立测试包，安装摘要一致，测试包UID、数据目录和初始安装身份保持，版本记录与rootfs状态文件摘要保持；常用版APK及安装身份保持。安装后未启动、重跑初始化或执行动态测试；实际第二阶段恢复及拒绝路径仍待用户手动复验，问题不标已解决。

回归规格覆盖有效基线无法冒充目标、合法祖先别名、Guest父目录重定向、版本缺失/改动、Host不一致、中断拒绝及全部补丁跳过的工作流完成判定。测试源码已编译，不将此结果写成回归通过。用户可手动重新打开「SpatialStudio 初始化验证」，在已有基础系统上确认后续补丁准备；需要查看完整进度时，使用设置中的引导重播入口，不清除数据或重新下载基础镜像。

文件类型与NOFOLLOW_LINKS语义核对[Android Files官方文档](https://developer.android.com/reference/java/nio/file/Files)，平台祖先别名与Guest可控重定向分别处理，完整安装结果仍以目标设备为准。

## 下载后准备状态与安装提醒

下载后的校验、分卷组装与解包统一显示“正在准备安装”，使用既有CircularProgressIndicator表示忙碌，不显示该阶段的线性进度条、字节数或百分比。真实下载及基础镜像提取使用既有LinearProgressIndicator；APK固定的完整性核验及执行顺序保持。安装提醒为“安装或升级期间，请勿关闭应用”，使用16sp普通字重及PicoTheme的labelSecondary。

本次沿用OnboardingPage的PicoTheme包装与面板fillSecondary/labelPrimary角色，无新增自定义颜色、背景材质、窗口或交互组件。SpatialUI静态检查为0错误0警告；Debug构建、模块边界及APK下载清单/负载排除检查通过，独立测试包保留数据仅安装。未启动、截图或运行测试，头显观感待用户确认。

交付APK为84788533字节，SHA-256为`90c00b2c1b7b0656a540d5e14901991285683007f95b6b8e59f3c63c5a8d4dad`，文件见[界面修订测试APK](../../downloads/apks/SpatialStudio-network-init-ui-90c00b2c1b7b0656-debug.apk)。已安装摘要一致，常用版及独立测试环境记录保持。

## 更新确认与十秒清理倒计时

本次目标为「SpatialStudio 初始化验证」，applicationId固定为com.zkwz.spatialstudio.initialization.networktest。APK使用-PinitializationGate=true及-PinitializationGateId=initialization.networktest构建，AAPT核对真实包名及显示名后才覆盖安装；不使用普通版默认安装目标。交付见[初始化验证确认修订APK](../../downloads/apks/SpatialStudio-initialization-confirmation-f0d38f2315a19724-debug.apk)，大小84275665字节，SHA-256为`f0d38f2315a1972407f6c0dd80d5d535cbbc494db18853e8bfb5c8d5ba8906d1`。

已有READY环境启动时只读检查版本与连续性，未完成引导也进行检查；发现新目标后显示来源、目标及“立即更新／稍后”。确认与本次请求绑定，同意后才进入已有准备流程并下载、执行补丁；稍后单独记为暂缓，不落失败/清理分支，再次打开或手动准备重新询问。管理页显示更新进度，引导沿用原进度面板；已有基础镜像不重新提取。版本异常或中断仍拒绝更新，不因同意而补写、重置或重放中断事务。

完整清理保留影响说明和最终确认，移除确认文字及输入框；最终按钮显示10秒倒计时，结束前禁用。工作流以单调时钟复核截止时间，不只依靠UI状态；取消重开重计时，迟到或其他请求的确认无效。此修改不授权Agent执行清理，本轮没有调用数据删除接口。

assembleDebug、compileDebugUnitTestKotlin及checkModuleBoundaries通过；新增规格覆盖更新确认前不准备、普通确认不能替代更新确认、稍后/旧请求/重复确认，以及清理倒计时提前与取消重开边界，用例仅编译未运行。APK下载元数据及负载排除检查通过；通过项目ADB入口保留数据覆盖安装，无启动命令。安装前后初始化验证包与普通包的UID/首次安装身份及环境版本、rootfs状态文件摘要保持；验证包Host/Guest版本为261102-1且没有待提交事务，新APK目标为261103，实际弹窗、补丁执行和十秒按钮效果待用户手动确认。

界面复用BOM6.1.9的BasicAlertDialog/WorkspaceAlertDialog、Button、Text及既有进度组件，继续由OnboardingPage和管理窗口的PicoTheme提供原生主题；没有新增窗口、材质、内容背景、边框、悬停机制或自定义配色。按钮文字继承组件前景，倒计时使用enabled合同。样式检查连同实际主题调用方执行，0错误、0警告；保留引导原有具名颜色，未改写ColorScheme。已核对[官方中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)与[Button](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_button.md)的enabled参数；在线语料声明OS6.1，精确API兼容以固定6.1.9制品及编译为据。项目未提供.pico-env.json选择器，本轮未使用MCP全局知识替代项目SDK；OS6.2的实际交互效果仍待用户验证。

## Debug跨验证包共享成品缓存

2026-11-04只读检查发现设备已无独立initialization.networktest包，前台为普通SpatialStudio，未将普通包记录当作独立验证证据。按用户要求重新以initializationGate=true、initializationGateId=initialization.networktest构建并安装，实际APK包名、显示名“SpatialStudio 初始化验证”及MAIN/LAUNCHER入口均已核对；普通包和调试缓存组件保留，没有启动、初始化或清理数据。恢复APK见[独立初始化验证恢复版](../../downloads/apks/SpatialStudio-initialization-restored-697df5a1dd518aeb-debug.apk)，84126801字节，SHA-256为`697df5a1dd518aebf3a668fb95fe2fc1f24e1ba551e60bcee966ce7eb6b5963e`。Debug与模块边界构建、APK下载清单静态检查通过；本次仅恢复入口，不宣称共享缓存运行路径或初始化通过。

Android16的普通共享目录不能作为任意应用读取归档的免授权接口：[共享文档](https://developer.android.com/training/data-storage/shared/documents-files)需用户选择授予访问，[所有文件访问](https://developer.android.com/training/data-storage/manage-all-files)也需独立授权。采用[官方ContentProvider文件共享机制](https://developer.android.com/guide/topics/providers/content-provider-creating)，固定缓存包com.zkwz.spatialstudio.debugcache及authority com.zkwz.spatialstudio.debugcache.artifacts。该Debug组件没有Activity、网络和Guest操作，exported只读接口不要求调用者权限，Debug客户端显式声明缓存包和提供者可见性，无运行时存储授权或ADB授权操作。

公开归档保存在该组件私有files/archives，以SHA-256加.artifact命名，经content://com.zkwz.spatialstudio.debugcache.artifacts/读取。接口拒绝未知路径、链接和所有写入，仅提供普通文件的只读FD；不公开其他SpatialStudio的私有数据。客户端先查自身完整缓存，再从组件流式导入自身缓存，核对完整大小和SHA-256后原子发布，Debug初始化未命中、不可读或损坏时明确失败，不回退网络，也不建议清空应用数据；Release保持HTTPS来源与分卷流程。整体校验不替代后续安全解包、成员核对和软件包签名；Importing只显示准备状态，更新确认仍先于补丁导入。

项目Debug安装入口先准备组件并播种本机已有成品，再部署主APK；组件APK摘要相同则不重装，设备已有完整文件则复用。缺失材料且无法从本机补齐时停止部署，不自动下载。指定验证包通过--apk及--no-launch固定目标，禁止与清数据选项组合；显式seed-debug-environment.py要求全部归档完整。复制使用统一ADB的无TTY二进制流，设备端核对大小及完整SHA-256后同目录原子发布，缓存组件及验证包均不启动。各验证包卸载或清数据不清除独立缓存；Release不编入authority查询或读取实现，不生成缓存组件的Release变体。

2026-11-03已完成rootfs20260815（829367415字节）、261102-1（1422909440字节）和261103（20480字节）复制，共2252297335字节；三份设备文件大小和完整SHA-256均与上表公开清单一致，缓存目录权限0700、归档只读。没有复制用户rootfs树、HOME、凭据或文件正文；这些是公开构建输入。缓存组件已保留数据安装，初始化验证包为com.zkwz.spatialstudio.initialization.networktest，已核对APK真实包名及显示名后仅安装。

交付APK见[共享缓存初始化验证版](../../downloads/apks/SpatialStudio-initialization-shared-cache-f09c16136265fe79-debug.apk)，大小84439445字节，SHA-256为`f09c16136265fe79f9754febc5ab01f2f984853b41383e6a80bac3e0cd38e0d0`。Debug、模块边界、app及artifact-download测试源码编译与APK清单/负载排除检查通过；规格覆盖缓存命中不进入网络、私有缓存复用、损坏回退和取消清理，未运行用例。未启动客户端、ContentProvider运行检查或Guest初始化；实际跨UID导入、缺失/损坏回退及重复初始化的无下载效果待用户手动确认，不以ADB复制/摘要结果替代这些运行证据。

## 调试缓存提供者解析失败与本地模式修订

用户手动打开独立初始化验证包后确认正在下载约790MiB的rootfs。只读日志记录2026-11-03设备时间23:39:15的`Failed to find provider info for com.zkwz.spatialstudio.debugcache.artifacts`；客户端存在170622698字节的rootfs下载partial及etag，证明本次确实进入网络下载，并非本地复制的进度。三份组件缓存仍完整，问题是客户端解析提供者失败后静默进入HTTPS路径；补充读取系统ProcessIntercept日志后确认，PICO关联启动策略拒绝第三方调用缓存组件，详见下节；包可见性并非实际阻断点。

按[Android指定包可见性](https://developer.android.com/training/package-visibility/declaring)补充固定缓存包名查询；Debug环境下载器显式禁止网络，私有缓存或共享归档核验成功才继续，不可用抛出独立错误。错误保留原始原因类别、取消清数据恢复建议，进度记录真实Importing阶段。Release及应用中心下载安装仍按各自原有网络策略工作。部署改为先核对全部缓存再安装主APK，摘要相同的缓存组件不重装，缺材料即停止且不自动补网。

修订APK见[本地材料初始化验证版](../../downloads/apks/SpatialStudio-initialization-local-only-ab3bcfe457ab7552-debug.apk)，84133189字节，SHA-256为`ab3bcfe457ab7552b73e6ff661ff0e2c3da217268bd0c6879974b349e0fa060d`。实际包名com.zkwz.spatialstudio.initialization.networktest、显示名“SpatialStudio 初始化验证”及显式缓存包查询已核对；Debug构建、相关测试源码编译、模块边界、APK环境检查、Python语法及界面样式静态检查通过，测试未执行。通过正式入口保留数据仅安装，设备PackageManager的queriesPackages已包含缓存包；三个归档再次核对大小与完整SHA-256，通过Shell只读content接口读取261103返回20480字节且SHA匹配。

本轮没有启动客户端、运行初始化或Guest、清除数据，也未以Shell读取替代验证包UID的完整导入证据。修订版实际跨UID完整导入及初始化效果仍待用户手动复验，故障保持待验证；Debug网络回退已从执行路径禁止。

## PICO关联启动拦截与静态资源缓存

2026-11-04用户手动复验反馈打开即“运行环境准备失败”。独立验证包最新JSONL在设备00:07:00记录ABSENT、archive_unavailable及IMAGE/FAILED，尚未解包或执行补丁。系统ProcessIntercept在00:06:43及00:07:00明确记录调用方为initialization.networktest、目标为debugcache，原因`It is forbidden to start a process when the 3rd party switch is off.`，随后才是ActivityThread的“找不到提供者”。因此故障来自PICO关联启动策略，显式包查询未解除实际阻断；之前Shell读取成功不能证明应用调用能启动组件。

当前实现删除缓存Provider及Java代码，base声明hasCode=false，三份公开归档各自封装为同包无压缩asset split。调用方只声明固定包名查询，通过[PackageManager.getResourcesForApplication](https://developer.android.com/reference/android/content/pm/PackageManager#getResourcesForApplication(java.lang.String))取得资源并在自身进程打开assets/archives/<SHA-256>.artifact；不调用ContentResolver，不启动其他进程，不修改系统开关或请求文件授权。安装器校验固定归档、签名及完整APK摘要后以install-multiple统一部署base和splits，归档各自低于ZIP32范围；完整一致则复用，不重复上传。独立资源包的静态归档不属于验证包数据，即使清理资源包自身数据也不删除已安装APK中的材料。

修订Debug为[静态资源初始化验证版](../../downloads/apks/SpatialStudio-initialization-static-cache-2ceb68dd426287a7-debug.apk)，84133353字节，SHA-256为`2ceb68dd426287a7f6fef49fbafb464b2f49088b492acb916a633c029025ce6e`。Debug编译、模块边界和APK环境清单/负载排除检查通过；Python语法及TODO、差异格式检查通过。资源包和正确的独立验证包均经正式入口保留数据仅安装；安装后的base/split整体摘要与本机一致，缓存包无Provider及HAS_CODE。

只读完整性检查使用run-as切换至验证包UID，以unzip读取安装资源APK中的三个公开归档并逐字节计算SHA-256，与固定清单全部匹配；这证明该UID能够读取全部原始材料，范围不等同Android资源API导入或完整初始化。没有启动Activity、运行Guest或初始化、修改系统设置、授权或清数据；Debug初始化仍禁止网络回退。实际产品资源API导入及后续安装保持待用户手动复验，Android Release不在本轮范围。
