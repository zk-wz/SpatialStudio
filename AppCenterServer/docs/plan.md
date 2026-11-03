# 应用中心直链服务设计

> 更新：2026-11-03；实现支持schema v5及v6，v6采用签名有序分卷。任务及运行验收以[TODO.md](TODO.md)为准。

## 功能边界

系统由应用中心客户端、应用中心服务端、安装包存储服务器组成。客户端发起安装请求时
携带应用 ID 和精确版本；服务端返回对应预编译安装包的 HTTPS 直链及签名校验信息。
客户端直接从存储服务器下载并安装，安装包不经过应用中心服务端。

安装目标、卸载规则、启动 argv、环境和说明固定在客户端。服务端只维护应用版本与链接
的映射，不下发执行命令。终端由初始环境补丁成品准备，之后离线使用，不进入商店下载或卸载名单。
当前安装包由独立本地Python HTTPS文件服务提供；应用收录采用该服务的已签直链。
远端存储按用户明确安排独立接入。
本项目不实现SpatialStudio管理页或OTA；应用中心客户端为管理页的应用安装管理子模块。
账户、支付或云编译不在本阶段范围。

|组件|责任|数据|
|---|---|---|
|客户端|本地应用规则、版本请求、下载校验、安装/列举/卸载、启动|APK 固定注册表与用户私有缓存|
|应用中心服务端|校验并分发应用版本直链及依赖元信息|签名 JSON 和公开验证密钥|
|存储服务器|响应客户端GET/HEAD/Range|每应用或套件一个逻辑完整依赖tar.gz或其有序分卷|
|开发机|审核来源、按需编译、冻结依赖、签名发布|各款 workspace 和忽略的构建快照|

## 单应用完整依赖安装合集

每个应用或套件提供一个逻辑`<配方名>-<包版本>-<内容修订>-aarch64.tar.gz`，LibreOffice三个入口共用一个合集。超过单附件阈值时按完整归档字节切分并发布有序分卷；分卷不建立独立应用版本。全部卷及整体SHA-256通过后组装并解包，内部包和数据库签名保持。共享发布及分卷字段见[制品管理](../../docs/guides/GITCODE.md#分卷与下载清单)。
内部保留Arch Linux ARM aarch64/any标准pacman包及原始签名，由固定PackageService负责安装和卸载；
外层仅是运输格式，不携带安装脚本、argv或远端执行命令。

应用合集构建使用固定rootfs及所选最终环境补丁代表的实际包DB和已验签快照，求解目标应用、必要升级、附加运行组件、GPU运行包和共享入口包的递归依赖。环境已有且满足要求的包由固定基线提供，合集包含本次必要内容；兼容身份为基础镜像版本、日期环境版本、runtime和架构，不从APK内提取rootfs或补丁制作材料。
依赖保持统一版本，已安装且满足版本的包无需重复安装。
同release所有合集内`spatial.db`和`spatial.db.sig`字节一致；数据库描述完整受支持集合，
各合集只携带该应用及基线升级所需制品，客户端可合并已解包文件。
实际计划缺少合集成员时拒绝提交，不能从镜像或另一个公网文件补缺。
升级共享依赖或应用版本时，应重新冻结兼容输入并生成受影响的全部合集；不同设备自装版本须另行验收。

## 请求和签名协议

```text
GET /v1/releases/<release>/applications/<appId>/<version>/install
GET /v1/releases/<release>/applications/<appId>/<version>/install.sig
```

签名安装响应schemaVersion=6绑定releaseId、catalogSha256、appId、packageName、version和逻辑归档的filename/size/sha256/parts；每卷包含index、offset、fileName、size、sha256及同卷备用urls，单卷使用一项parts。未知应用或版本返回404。服务与客户端兼容schema v5已签单文件来源；两种协议严格按版本检查字段，未支持客户端不能把v6伪装为v5。
`catalog.json`以rootfsVersion和environmentVersion声明兼容环境；只保存序列/有效期、应用身份、合集文件表，以及统一数据库和数据库签名的SHA-256；
不包含依赖包公网URL。一个主包对应一行合集，同套件入口引用同一行。
元数据准确字节以RSA-3072/SHA-256签署，签名384字节；安装响应必须与目录准确匹配。
服务不提供名称、描述、启动或管理命令；这些数据固定在APK。

目录服务同时加载公开目录中最多64个不可变已签发布，各自保留/v1/releases/<releaseId>/catalog、catalog.sig及精确应用版本的install接口。配置release_id只选择/v1/testing/别名的目标，服务重启或切换默认发布不删除其它固定路由。启动逐份核验目录、签名和应用安装响应；没有目录或选定发布尚不存在时仅警告并空仓启动，未知发布404；符号链接、坏签名和超限仍拒绝加载。新增发布在请求时验签后加载，未通过验签的新增发布不提供下载且不影响已加载发布。保留发布的清理须评估仍使用该ID的客户端，不能因新增应用批次自动移除旧发布。客户端继续校验固定ID、有效期和本地契约，不允许用别名混合或自动升级来源。

目录最多1MiB、签名安装响应128KiB、合集表最多32项、单合集4GiB、全部合集64GiB，应用最多32个下载入口；分卷不扩大逻辑合集总量、包成员数或安全解包预算。
只接受客户端已支持的明确协议版本；分卷扩展需定义并检查卷数、清单字节预算、连续offset和各卷总和，不能绕过现有总量及成员边界。拒绝重复/未知字段、错runtime/基础镜像版本/环境版本/架构/应用版本、过期、旧序列和危险路径。
下载链接只允许HTTPS及最多5次HTTPS重定向，不能指向目录origin，不转发认证或cookie、不降级HTTP。
`.part`支持Range续传，完整size/SHA校验成功才解包；上传服务返回的临时上传URL不能用作下载URL。

合集使用平面USTAR+gzip。首成员`bundle.json`最多1MiB，记录目标包版本、基线、统一DB hash、
内部成员size/hash及包身份。最多2048个成员、解包总量4GiB，不允许目录、软/硬链接、特殊文件、
重复成员、越界路径、扩展头、额外文件或缺失成员。先完整解包校验到隔离暂存目录，再合并本地仓库。
内部pacman包和DB继续OpenPGP验签，不以外层hash替代包签名。

## 客户端安装流程

1. 校验签名目录和目标应用版本的安装响应。
2. 按签名清单取得逻辑合集的全部卷，逐卷校验、流式组装并核对整体size/SHA；有效卷可复用，不完整卷按Range/ETag规则续传，不能把备用urls当作不同卷。
3. 安全解包并校验全部成员，修复本地成员可直接从已校验的合集恢复，无需网络取依赖。
4. 绑定固定file仓库；libalpm生成完整升级及安装计划。提交前再次核验计划所需的本地包/签名。
5. 包服务验签并提交，刷新实际包所有权和desktop；启动策略仍来自APK。

一次应用安装消费一个逻辑完整合集，所需分卷、续传和元数据请求不建立额外应用。下载按成品及卷身份去重，进度区分传输、校验、组装和安装；峰值预算包含卷、完整归档及解包目录。GPU和基础运行依赖由已校验环境补丁提供，应用合集仍按声明携带本次必要依赖，不依赖随机首款应用完成系统初始化。
点击安装或卸载直接执行，无第二次确认；取消下载/解包不得提交，部分解包不得作为仓库发布。
卸载和已装列表可离线，不删除home文档。运行中窗口先正常关闭。
切换release前安全停止旧会话/包服务，不能强杀写事务或清数据绕过保护。
低空间、中断恢复、多安装起点、头显和Android Release按独立范围验收。

## 文件系统与本地服务

```text
apps/<应用>/                         # 配方、版本锁、补丁理由/检查、build.sh
apps/<应用>/workspace/<版本>/        # 源码、sysroot、内部标准包和bundles/合集，忽略
apps/client-versions/<版本>.json     # 本版本客户端和服务共用的应用及入口规则
downloads/appcenter/catalog/releases/<release>/
  catalog.json / catalog.sig
  applications/<appId>/<version>/install.json / install.sig
downloads/appcenter/packages/<release>/<文件名> # 本地存储，完整依赖tar.gz或其有序分卷
downloads/appcenter/snapshots/        # 开发机验签构建输入
tmp/appcenter-files/                 # TLS/进程文件，私钥不入 Git
```

目录进程只提供 health、catalog 和应用版本 install 元数据，无法下载或代理安装包。
文件进程独立提供 `/files/<release>/<filename>`，支持 GET/HEAD/Range/ETag；不提供上传或目录枚举。
完整本地部署运行catalog和files两个进程。独立目录部署仅需元数据和公钥，
不需要appcenter_files配置、包目录、TLS或发布私钥。

机器差异统一读取 gitignored `spatialstudio.local.toml`；真实 IP、端口和工具路径不写入 Git。
本地目录与HTTPS文件服务使用独立origin，均可按配置走USB reverse或LAN。
WSL NAT 通过限来源的 Windows 转发与防火墙访问，证书 SAN 必须匹配下载主机。
开发 CA 仅在 Debug 指定精确域受信，保持 TLS 链/主机名验证，Release 不继承。
命令见 [本地使用](local-testing.md)。

## 基础终端工具

Vim、GCC、SSH、Make等终端命令由rootfs/guest-base提供，用户在终端自行管理，不作为应用中心的下载或仅包管理条目；不为其编写专门展示、分类、图标或禁用打开规则。未被官方供给收录的有效本地desktop入口统一归“其他应用”，由实际desktop解析启动，不借用同包其它入口的分类或审核。

## 客户端版本清单与资源生成

`apps/client-versions/<客户端版本>.json` 是每个客户端版本的完整输入，格式如下：

```json
{
  "schemaVersion": 1,
  "clientVersion": "2.0.0",
  "channel": "testing",
  "apps": [
    {"appId": "viewer", "recipe": "viewer", "version": "2.4.0-1", "recipeVersion": "2.4.0"}
  ],
  "entryPolicy": {
    "packageName": "spatialdesktop-app-entries",
    "version": "2.0.1-1",
    "buildDate": 1791072000,
    "entries": [],
    "visibleEntries": []
  }
}
```

- `clientVersion` 必须与文件名一致，不能用一个全局名单表示多个客户端版本。
- `apps` 中每个入口分别保存 `appId`、配方名称和支持的安装包 `version`。
- `recipeVersion` 仅在源码/配方版本与安装包版本不同时填写，用于选择版本锁文件。
- 套件入口各自列出，版本必须一致；构建时按软件包合并，不重复生成套件包。
- `entryPolicy.entries`保存辅助入口隐藏规则，包含desktopId/name/exec/reason/packageName/version；
  `visibleEntries`保存内置入口显示规则，包含desktopId/iconResource/reason/packageName/version。
  每条规则明确版本，发布时核对冻结包或内置配方。规则包自身的version是独立的包修订号。

客户端生成工具校验清单和配方，输出 `package-manager/candidate-apps.json` 与
`app-catalog/curated-catalog.json`，将安装身份、精确版本、名称/描述和本地启动策略交给
客户端构建工程。完整清单是构建输入，运行时资源只输出消费者需要的字段。
生成输出目录由参数指定，生成过程中不下载、编译或上传应用；集成工程将资源纳入对应模块。

客户端版本清单的recommendationOrder定义全部列表desktopId顺序，生成配置保留clientVersion供版本显示。
文件管理器与主浏览器优先，常用办公/内容应用居中，低频社交与远程串流/VNC等进阶工具靠后。
storeOpenPolicies按desktopId及真实包身份保存openFromCenter，作为APK本地动作配置；false
表示中心显示禁用的“打开”，未装时仍保留安装操作，不取消GUI应用的文件关联或窗口身份。
GTK/Electron文件选择对话框不具备独立应用身份，不另建预装文件管理器条目。
“全部”汇总应用中心官方可下载入口及显式注册的内置应用（含SpatialStudio播放器）；具体分类依据精确desktopId和真实包身份。平台内置终端归开发，在首页可打开，并列于“全部”末尾。未被供给收录的本地应用只出现在“其他应用”，不参与全部或官方分类；来源不由名称、安装方式或是否预装推断，目录离线时保持APK收录身份。
每款app.json以display数组逐desktopId保存summary、description和usageInstructions。summary为简短功能
描述，供卡片和详情顶部使用；不加入测试状态、版本或等待验证提醒。
usageInstructions为纯文本，默认必须为空字符串；只有用户明确指定了该应用的说明内容时才按指定内容准备或修改文案及其翻译。接入、构建、测试、审核或部署不构成填写授权，不得自行把测试文件路径、测试步骤、启动方式或适配记录写成使用说明。保留用户已明确指定的文案，删除请求同步清理翻译；空白时详情不渲染章节标题或正文。
description是参考官网或上游资料归纳的功能介绍，建议2～3句、约60～140字；
notice为可选的详情红字提示，最长256字符，默认空字符串；在普通description下方独立展示，与社区客户端提示保持同一样式，支持客户端翻译，不改变安装、审核或启动策略。descriptionSources保存编辑参考URL，只保留在配方中。详情先简介及非空提示、再非空说明，
最后是含版本的详细信息。修改这三个文本字段均只需重新生成客户端。
curated-catalog.json的presentations将文案与清单安装包版本一起编入客户端，
官方应用的身份、分类、名称、网站、许可与展示文案随生成清单编译进客户端；浏览列表及扫描用户本地入口不查询目录服务，未安装应用离线时仍显示安装动作。点击安装后才请求并校验签名目录及应用版本直链，访问失败反馈“尝试访问应用服务失败”，应用/所需版本/安装包不存在反馈“应用缺失”，签名或完整性错误单独反馈校验失败；静态清单不替代下载信任。详情版本优先采用实际本机包版本，未安装项使用编译清单版本。
entryPolicy.visibleEntries只引用平台内置配方及其display，不为外部本地应用填写官方展示文案；本地应用使用实际desktop的名称、说明与图标。
展示数据只描述应用，不授予安装/启动资格。展示编辑独立于二进制构建输入，
只需重新编译客户端，不重编软件包或重新发布直链；版本升级保留管理员文案。

服务发布通过相同的 `--selection` 选择版本清单。客户端与服务端不能各维护一份应用名单，
服务端不能为客户端未声明的应用版本下发新的执行策略。相关运行规则始终固定在客户端。
Debug来源资产生成须先验签已发布目录，并核对所选清单的完整应用身份、版本、启动profile及APK基线，并读取本地合集头部核对共享入口版本和附加安装目标。
目录尚未发布或本地安装包不齐时只记录Debug构建警告；已配置目录的签名、基础镜像/环境版本或客户端契约不匹配必须中断构建。实际安装前继续核验签名、环境版本、所需应用版本和启动契约。客户端可忽略与其不匹配的其它应用，不让无关条目阻断匹配目标的安装。

## 审核与维护

应用收录表示指定版本进入当前本地应用中心供给。validation默认unverified；管理员确认
版本及有效启动配置后填写verified，审核状态不要求通道切换、远端上传或Android Release安装。
自动功能矩阵、平台Gate和APK发布在各自验证范围维护。升级包或实质改变适配、相关运行环境时
重新确认受影响范围；展示编辑和无关增包保持审核。
维护步骤及clientVersion/package version/recipeVersion/profile/release/runtime职责见
[操作表](local-testing.md#按修改类型维护)。必要产品适配保留并声明影响，临时探针/profile清理。

## 当前开发供给恢复

当前开发环境由本地签名目录服务和独立HTTPS文件服务组成。GitCode Release提供开发机下载应用合集的公开来源；bootstrap/gitcode-app.json与搭建脚本随Git分发，固定文件名、直链、大小/hash、应用身份、客户端选择和APK基线。制品管理统一见[GitCode 制品管理](../../docs/guides/GITCODE.md)。大包、缓存、生成目录、开发密钥和证书不入Git。

服务初始化与安装包恢复独立：service.py start自动准备配置、信任及开发TLS，空目录/缺包只逐行警告。bootstrap-local.py --list列出目标，--package按包名或appId选择下载，--all显式下载全部；仅所选合集执行下载、续传和完整校验，再原子公开并生成只含本机origin的签名目录和安装响应。两个服务在运行中自动识别新增的不可变签名目录和安装包，无需补包后重启。内部包和数据库的原签名不改变，客户端沿用项目包签名公开信任。新开发机不需要原发布者私钥、应用源码或编译域；需要匹配的APK基线和版本清单。

目录和文件服务按本机配置独立启动。客户端查询本地目录，安装时取得内网HTTPS链接，下载一个合集并本地安装。下载清单与运行目录分别维护，运行目录使用本机配置的HTTPS文件origin。细节见[本地操作](local-testing.md)。

## 应用构建与发布

`apps/<应用>/` 定义本地身份、说明、启动/事务规则、版本 URL/hash、补丁理由与精确 patch。
官方仓库包优先复用；source 模式才做必要源码重建，builtin 模式核对 APK 离线资产。
一款应用的源代码、构建和产物均在其 workspace。现成包不编译；仅需启动参数/环境适配时
使用原包并在本地启动策略中声明配置；源码模式才进行必要的编译或源码修改。
版本更新沿用目录和带版本参数的脚本，
先按补丁理由检查上游关键代码、特征工具与 `git apply --check`，再锁定必要修改。

同一客户端版本清单由生成工具输出客户端安装与启动注册表，由发布工具生成版本链接映射。
完整依赖输入可以包含未选择的应用，不授予官方供给身份；未知有效desktop记为local-application，客户端归其他应用。官方/内置入口继续核对身份与APK图标，明确辅助入口继续执行隐藏规则。源码编译不进入APK Gradle任务。

开发机验证标准包、依赖、许可证和签名后，每应用封装完整依赖合集后放入本地存储并签署不可变元数据。
管理员确认指定版本和有效适配可用后，更新客户端validation并完成当前本地收录。
用户安排远端存储时核对匿名访问/TLS/Range/size/hash，以逐合集链接签署匹配的新release；
上传凭据仅用于受控发布环境。
改 URL 或包内容须产生新签名发布；源补丁或编译参数变化也提升包修订号。

应用中心服务端仅消耗小元数据流量。外部直链失败不回退代理；已安装应用仍可离线使用。
本地发布工具、密钥轮换及故障恢复在本项目[TODO](TODO.md)维护；
GitCode 制品的发布与生命周期按[制品管理指南](../../docs/guides/GITCODE.md)执行。
应用供给格式见 [供给规范](../apps/README.md)。

## 依据与验证范围

包管理按 [pacman](https://man.archlinux.org/man/pacman.8.en)、
[pacman.conf](https://man.archlinux.org/man/pacman.conf.5.en) 和
[repo-add](https://man.archlinux.org/man/repo-add.8.en) 使用标准包与签名。
Python 实现使用[标准库 TLS](https://docs.python.org/3/library/ssl.html)，
Debug 信任遵循[Android 域级网络信任](https://developer.android.com/privacy-and-security/security-config)。
接口和生成工具的行为检查见本项目 `tests/`，本地操作见 [本地构建](local-testing.md)。
包管理行为依据原生libalpm实现、主机检查和实际设备安装证据。

## APK内置应用元数据

客户端版本选择可声明有界`builtinApps`（最多8项），以builtin配方锁定名称、图标、类别、稳定appId/desktopId、Host后端和审核状态。生成结果进入客户端展示目录，不进入Linux安装注册表、entryPolicy或下载合集；Host媒体入口由客户端类型化分发，不生成虚假Exec。内置应用属于默认已安装，离线可用；审核状态仍按指定版本管理员确认维护，内置不等于verified。

## 未来商店更新

官方条目与描述继续编入APK；未来规划通过OTA更新客户端/商店版本以增加条目，本轮不实现OTA或远端下发启动规则。

## 固定合集与卸载契约

合集内容、版本/内容修订、普通卸载和公共平台分离方向统一以[合集契约](bundle-contract.md)为准。应用中心不再提供数据清理或重置，也不把这些客户端元数据放入包构建输入；当前schema v5仍要求统一数据库，公共平台拆分未实现前不混用旧合集数据库。
