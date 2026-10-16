---
name: spatial-app-builder
description: 为 SpatialStudio 维护应用供给配方、版本与源码补丁，生成完整依赖压缩包和匹配客户端清单，发布本地直链或按需上传 GitCode Release。适用于应用构建维护和指定制品批次上传，普通安装启动或排查使用对应流程。
---

# 应用供给与构建

当前开发阶段，涉及APK的构建、安装、实验、诊断和回归统一使用Debug；本地testing目录、开发CA及调试入口只用于Debug。除用户当轮明确要求Android Release专项外，不构建、安装、运行Release smoke或在交付中附带Release换装命令。目录releaseId、软件包发布和Guest优化构建不等于Android Release。

读取[供给规范](../../../AppCenterServer/apps/README.md)、目标app.json、版本锁和客户端版本清单。
接入及管理员确认使用 `$spatial-app-deployment`；进展使用 `$spatial-todo-maintenance`。
对外每个应用或套件只提供一个带应用名、包版本和内容修订的`.tar.gz`，包含主包、完整递归依赖、GPU运行包、APK基线升级包、共享入口包、DB及签名；内部标准pacman包仅作构建输入，不提供逐文件下载。
客户端先校验合集，再按清单安全解包到私有本地仓库，由固定PackageService求解与安装；合集不含安装命令或可执行安装脚本。
完整部署顺序与维护操作表见[本地操作](../../../AppCenterServer/docs/local-testing.md)。

## 应用输入与构建

先读AppCenterServer/AGENTS.md。在apps/<应用或套件>/维护app.json、versions/<配方版本>.json、
build.sh和忽略workspace的.gitignore。一个包可提供多个入口，APK内置能力使用builtin模式。
优先采用固定版本的Arch Linux ARM官方签名包；repository模式验签复用二进制，source模式
下载源码和编译；binary模式重封装锁定厂商ARM64 Deb并固定官方运行依赖，保留厂商payload。源码封装需标准pacman基准及冻结依赖；缺少基准时先设计该应用的封装方式。
每款下载、源码、sysroot、编译和产物进入自身workspace，Gradle只生成客户端资源。

身份、许可、AArch64/any架构、包事务目标和图标须明确；可启动应用另声明backend、
结构化argv和desktop规则。Vim、GCC、SSH、Make等终端命令由rootfs/guest-base提供，用户在终端自行管理，不作为应用中心的下载或仅包管理条目；不为其编写专门展示、分类、图标或禁用打开规则。未被官方供给收录的有效本地desktop入口统一归“其他应用”，由实际desktop解析启动，不借用同包其它入口的分类或审核。
下载清单最多32入口；套件逐入口计数，包按包名合并。容量扩展使用独立任务。
新应用初始unverified；指定版本与有效适配经管理员确认后才由客户端清单赋予verified。
升级安装包或实质改变启动适配、相关runtime/依赖时重新确认受影响范围，展示文案不影响审核。

新版本沿用应用目录和版本化脚本。源码补丁先核对patches/README.md、相关上游代码与特征检查，
再运行check-source.py和git apply --check。固定源码、补丁、工具及包hash；补丁或编译参数变化
提升安装包修订号，已经发布的同版本字节与签名不可覆盖。共享入口包包含审查数据，审查成员变化也必须提升entryPolicy.version，不能让同名缓存与新签名冲突。

兼容补丁或启动配置先按[故障处理流程](../spatial-app-deployment/references/application-troubleshooting.md)核对真机支持范围并定位具体机制，确认可行后修复责任层；宿主缺少能力时记录受限，不因需要制品就强行兼容或扩大架构。补丁理由写明因果证据及下层责任，不按应用名称逐款绕过，不把诊断干预固化进制品；明确接受的降级限于对应配置。安装或使用故障及时更新对应应用问题记录，复验通过才标“已解决”；摘要使用[唯一格式与长度限制](../../../docs/progress/todo-format.md#应用问题记录)。服务器内配方按[供给协作规范](../../../AppCenterServer/AGENTS.md#共享启动与包事务)维护相同边界。

用户已授权现有及未来应用采用以下默认规则：应用提供沙箱开关参数，且开启沙箱导致无法正常使用时，该应用的启动参数应使用关闭沙箱选项，无需逐款再次询问。将参数固定到该应用的结构化启动配置，覆盖应用中心与包内desktop等实际入口；按故障处理流程记录原因、关闭范围及实际复验结果，保留其它独立保护，不全局关闭沙箱，也不将降级写成隔离能力已修复。用户后续明确要求保留沙箱时，以新要求为准。

## 制品与输入快照

repository/source新包缺于冻结输入时，基于实际pacman安装基线运行build-release.py --prepare-inputs，
将生成的<release>-inputs设为appcenter_build.source_release，再运行各款build.sh <配方版本>。
binary新包先在受支持输入上运行build.sh，生成签名标准包及锁定依赖，在签名构建仓库中封装单应用完整依赖合集，再扩充验签快照；
不得改变现有包和签名字节。混合清单的prepare-inputs须先具备所选binary制品。
核对内部artifact.json与对外bundle-artifact.json、合集清单、递归依赖、包身份/版本/架构、签名/hash和实际二进制；源码模式附补丁及构建回执。

工具可复用已签制品：历史输入快照须验签且来源hash匹配，APK base/overlay、runtime、架构一致，
全部原有应用/依赖的版本、文件与包/签名字节一致；允许增包及数据型共享入口规则包变化。
复用保留原sourceSnapshotSha256。依赖变化需评估受影响应用并重新构建，不能覆盖已发布包。
展示字段不进入二进制构建输入，修改后只需更新客户端。

## 客户端与服务发布

维护应用个人数据管理时，逐款核对固定版本的上游存储机制、实际启动环境和设备目录，区分配置、缓存、个人资料与用户文档；只有确认清理范围和方法后才在配方声明数据策略并生成APK固定配置，未确认的应用不提供清除或重置按钮。不按应用名称猜路径，不删除共享HOME、共享设置数据库或用户作品；共包套件声明共同影响，路径覆盖和后台设置服务必须处理或明确不支持。清理规则是有界数据声明，不能来自远端命令，变更不强制重编未变的Linux包。具体配置及核实结果见[供给规范](../../../AppCenterServer/apps/README.md)和[服务器应用数据记录](../../../AppCenterServer/docs/application-data.md)。

提供“卸载并清除应用数据”和“重置应用”时，两者都必须先显示配置、缓存、个人资料会被删除的确认提示；普通卸载保持保留数据。重置保留安装包并清除已核实的应用数据，下一次正常启动使用初始配置；不自动打开窗口。开发验证用自有临时数据核对删除、取消、错误、共享数据保护和原故障对应启动，不清用户资料来证明功能。

apps/client-versions/<客户端版本>.json是客户端和服务端的共同应用版本输入；文件名与clientVersion一致。
维护appId、recipe、包version、必要recipeVersion、入口规则及其包版本，保留管理员配置的全部列表顺序和文案。
storeOpenPolicies以desktopId、packageName、openFromCenter表达应用中心直接打开能力，
独立于文件关联与GUI启动profile；false仍显示禁用的“打开”，未装时保留安装操作。
recommendationOrder优先文件管理器/主浏览器，低频社交与Moonlight/VNC等进阶工具后置。
生成安装注册表与本地启动目录；应用中心属于SpatialStudio管理页的安装管理子模块。
应用描述、安装/卸载目标和启动命令固定在APK，服务端仅提供签名元数据与HTTPS直链。

当前收录发布使用本地catalog与files两个服务进程。build-release.py先生成统一冻结DB，再按同一选择列表重新封装各合集并发布；单款build.sh可生成匹配自身签名构建仓库的完整候选合集，不能混用不同DB的候选合集发布同一release。合集/URL/成员表变化产生新release并签署，
匹配客户端来源配置后构建APK；运行中的包服务安全停止后才切换release来源，同release合集数据库字节必须一致。
已签发布的固定ID目录路由和HTTPS合集共同保留；配置release_id只决定testing别名，新批次不删除旧客户端固定路由。当前目录服务最多保留64个发布，坏签名或超限须修正发布目录，不跳过校验或让客户端自动追随最新来源。
审核状态或展示文案更新只生成并部署客户端，合集和签名目录保持有效。
artifact及目录中的candidate字段属于当前供给协议；应用审核由客户端validation独立维护。
远端存储由用户明确安排，私钥与本机配置仅保留项目忽略目录；不自动上传或push。

## GitCode 批次上传

用户要求发布或上传指定应用批次时使用本skill，先读[本地上传操作](../../../AppCenterServer/docs/local-testing.md#按需上传-gitcode-日期批次)。目标仓库与PAT路径读取本机 `[gitcode]`；真实令牌保持项目忽略目录中的0600文件，用 `upload-gitcode.py --check-auth` 做只读成员权限检查，不把角色返回当作附件写入验证。

核对本批客户端selection、已签release和指定包名，先运行相同参数的 `--dry-run`，再在用户已授权的批次范围调用上传；同日第二批指定新Tag，失败后核对已有附件再按原参数 `--resume`，不覆盖已发布同名制品。保存生成的公开批次附件记录；完整恢复清单只在同一签名发布的直链齐备时生成，不能混用数据库或基线。上传不更改应用审核、运行目录或APK类型，构建完成也不自行触发上传；PAT不足或写接口失败时记录实际结果并停止该次发布。

## 开发供给恢复

当前GitCode链接只供开发机按AppCenterServer/bootstrap/gitcode-app.json下载固定合集。运行AppCenterServer/scripts/bootstrap-local.py生成本机目录信任、开发TLS和只含配置文件origin的本地签名目录；不将GitCode下载URL回填当前客户端，不部署远端目录。服务就绪后使用清单selection构建Debug，不能混用后来客户端或制品；完整流程见根目录[应用中心指南](../../../APP-CENTER.md)。

配方版本锁的installExtraPackages固定该版本附加安装目标，生成客户端与构建合集共同消费；新配方维护不能改变已上传旧批次的安装目标。下载清单和脚本入Git，大包、缓存、生成的信任与私钥进入项目忽略目录。

## 展示与应用专属说明

供给应用的display按desktopId提供summary、description、descriptionSources和usageInstructions，平台内置应用同样维护；未知本地入口保持实际desktop文案。
summary为简短功能；description根据上游资料归纳用途和主要能力，约60～140字，来源不进入客户端。
应用中心名称、summary及description按正式产品文案编写，不写“测试供给”“待确认”“待审核”等开发状态，也不把社区身份堆进标题或功能简介。社区客户端在display声明communityClient=true，详情页于简介下方独立显示柔和红色来源提示；配方的client/launch名称和包内desktop名称保持正常应用名。上游来源、许可与适配边界仍如实写入配方和验证记录，已签包内名称变化须提升包修订。
详情顺序为简介、非空说明、含版本的信息和卸载；说明留空时不显示章节，保留管理员手写文案。
usageInstructions默认必须为空字符串；只有用户明确指定了该应用的使用说明内容时，才可按指定内容准备或修改文案及其翻译。接入、构建、测试、审核或部署应用不构成填写授权；不得自行把测试文件路径、测试步骤、启动方式或适配记录写成使用说明。升级时保留用户已明确指定的文案，删除请求同步清理翻译。
entryPolicy.visibleEntries只引用平台内置配方的展示入口，不能为本地外部应用提供官方展示规则。
分类顺序为全部/办公/图像/影音/工具/社交/开发/其他应用。“全部”汇总应用中心官方可下载入口及显式注册的内置应用（含SpatialStudio播放器）；具体分类依据精确desktopId和真实包身份。平台内置终端归开发，在首页可打开，不计入“全部”。未被供给收录的本地应用只出现在“其他应用”，不参与全部或官方分类；来源不由名称、安装方式或是否预装推断，目录离线时保持APK收录身份。
核对发现和已安装列表的分类一致性，不允许应用只出现在全部。

有源码补丁、专属启动/环境、特殊事务或套件约束才创建应用AGENTS.md，简写当前适配目的与边界，
链接app.json、复杂launch.md或patches/README.md。通用流程只在上级约定维护。
文档直接写当前要求、配置和证据。服务器README只作宏观说明，详细设计/操作在自身docs；
服务器文档保持独立，应用进展与任务分别写入相应TODO及验证记录。
