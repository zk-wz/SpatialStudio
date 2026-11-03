# 固定镜像与网络补丁交付

> 日期：2026-11-03；范围：主机静态检查、Debug构建、公开成品发布及保留数据仅安装。运行验收见[Phase 8](../progress/phases/phase-8.md)，服务任务见[服务TODO](../../AppCenterServer/docs/TODO.md)。

## 构建与部署结果

交付APK见[SpatialStudio-network-init-20261103-35fb31563e6aa4c6-debug.apk](../../downloads/apks/SpatialStudio-network-init-20261103-35fb31563e6aa4c6-debug.apk)。最终Debug为83985845字节，SHA-256为`35fb31563e6aa4c63663bb2b24e4097fedc3d90dc68a9a20634a31647d50bcc0`。assembleDebug及checkModuleBoundaries通过；APK静态检查确认下载元数据与选中配置一致，不含rootfs、guest-base、Mesa、共享字体、输入法、凭据组件或预装应用负载。进度面板及其实际PicoTheme调用方的SpatialUI检查为0错误、0警告，继续使用既有LinearProgressIndicator、PicoTheme角色及容器结构，无自定义设计颜色。

通过项目安装入口以--configuration Debug --no-launch完成保留数据覆盖安装，已安装base.apk的SHA-256与上述成品一致。Agent未发出应用启动命令，未执行rootfs初始化、Guest命令、截图、动态测试或主机回归；Android Release不在本轮范围，应用审核及G0～G6不继承编译和安装结果。

## 发布身份与来源

| 成品 | 大小 | 完整SHA-256 | 清单 |
|---|---|---|---|
| 基础rootfs 20260815 | 829367415字节 | 42a4eeaa038994ffd31fa173256ef2f0ef511358eeb41b9ea1f8626391b9b319 | [rootfs-artifact.json](../../versions/rootfs-artifact.json) |
| 环境补丁261102-1 | 1422909440字节 | f830c21020f1ed185b2e7d13c0caf894ed66d40ace05f11de88ff573351adb13 | [artifact.json](../../environment-patches/261102-1/artifact.json) |

rootfs的南大、北外和哈工大候选归档均完整下载并核对原始大小和SHA-256；公共文件名为latest，下载方只接受固定字节，其他内容必须换源。GitCode的[rootfs-20260815](https://gitcode.com/CookedMelon/SpatialStudioApp/releases/rootfs-20260815)保存相同原始归档并作为最终保底，[patches-261102-1](https://gitcode.com/CookedMelon/SpatialStudioApp/releases/patches-261102-1)保存最终补丁。两份GitCode附件均匿名完整下载核验，未以HEAD或少量Range读取冒充完整摘要证据。源文件与成品来自项目公开材料及本机制作目录，未包含用户rootfs、HOME或凭据。

项目默认每卷1900000000字节，平台单附件上限仍未从官方公开正文确认；本轮两个成品均为单卷，不能据此宣称实际多卷链路已验证。构造材料直链及对应上传入口已从有效配方移除，远端既有附件保留。

## 实现责任

- artifact-download负责HTTPS换源、Range/ETag续传、有序分卷、逐卷及整体SHA-256、流式组装和私有缓存原子发布；不依赖Android/PICO或Guest协议。
- 普通APK构建只读取固定rootfs及选中补丁成品清单，不下载或制作成品；编译依赖准备使用独立显式入口，不要求复现补丁。
- Host先下载校验原始rootfs，再在本地解包阶段启动补丁预取；到达补丁时等待对应任务，解包、成员核验及本地安装进度单独显示。Guest写入串行，保持单PRoot。
- 原始rootfs先独立安装并建立基线记录，初始组件覆盖在补丁写入准入后执行；补丁执行前登记，成功后逐包原子记版。缺失、修改或不一致的版本文件跳过更新，已有中断记录拒绝自动重放；受管字体、GPU及启动默认值遵守相同退出规则。
- 应用中心实现签名目录v6的parts，并兼容v5已签单文件来源。恢复及本地文件供给先校验全部卷、组装完整合集，再安全解包与包签名核验；当前运行服务及已签目录未切换。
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

## 提交范围静态检查

APK构建与网络供给重设计单独整理到本地分支apk-network-rework，提交范围包含固定镜像与最终补丁清单、共享分卷下载、版本事务与完成判定、构建及发布工具、进度界面和维护文档。键盘、窗口及其他本地构建策略修改不纳入该提交；共享暂存区保持独立。

独立提交树完成app Kotlin源码、rootfs-manager及app回归规格编译和模块边界检查，未执行测试；该源码检查未运行本地/原生资源生产任务，不等同于冷构建或完整APK验证。主工作区的集成Debug已完成assembleDebug、模块边界、样式、APK元数据/负载排除及保留数据仅安装，实际制品摘要见界面修订记录。Python/Bash语法、提交diff空白、文档链接及TODO静态检查通过。运行复验和初始化问题继续按P8-002/009维护，不以本次提交改变验收状态。

## 提交范围静态检查

APK构建与网络供给重设计单独整理到本地分支apk-network-rework，提交范围包含固定镜像与最终补丁清单、共享分卷下载、版本事务与完成判定、构建及发布工具、进度界面和维护文档。键盘、窗口及其他本地构建策略修改不纳入该提交，共享暂存区保持独立。

独立提交树完成app Kotlin源码、rootfs-manager及app回归规格编译和模块边界检查，未执行测试；该源码检查未运行本地/原生资源生产任务，不等同于冷构建或完整APK验证。主工作区的集成Debug已完成assembleDebug、模块边界、样式、APK元数据/负载排除及保留数据仅安装，实际制品摘要见界面修订记录。Python/Bash语法、提交diff空白、文档链接及TODO静态检查通过。运行复验和初始化问题继续按P8-002/009维护，不以本次提交改变验收状态。
