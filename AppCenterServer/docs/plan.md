# 应用中心直链服务设计

应用分发不签名、不验签，完整下载归档及分卷按服务提供的SHA-256比较，旧GitCode应用不重传；规则见[分发检查规则](distribution-policy.md)。

> 更新：2026-11-12；实现支持schema v5/v6普通分发及有序分卷，不签名、不验签，完整应用下载文件比较服务摘要。任务及运行验收以[TODO.md](TODO.md)为准。

## 功能边界

系统由应用中心客户端、应用中心服务端、安装包存储服务器组成。客户端发起安装请求时
携带应用 ID 和精确版本；服务端返回对应预编译安装包的 HTTPS 直链，不附带强制签名信息。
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
|应用中心服务端|校验并分发应用版本直链及依赖元信息|普通JSON，不需要签名密钥|
|存储服务器|响应客户端GET/HEAD/Range|每应用或套件一个逻辑完整依赖tar.gz或其有序分卷|
|开发机|审核来源、按需编译、冻结依赖、生成普通目录|各款 workspace 和忽略的构建快照|

## 单应用完整依赖安装合集

每个应用或套件提供一个逻辑`<配方名>-<包版本>-<内容修订>-aarch64.tar.gz`，LibreOffice三个入口共用一个合集。超过单附件阈值时按完整归档字节切分并发布有序分卷；分卷不建立独立应用版本。全部卷下载完成后组装并解包，不比较文件摘要或签名。共享发布及分卷字段见[制品管理](../../docs/guides/GITCODE.md#分卷与下载清单)。
内部保留Arch Linux ARM aarch64/any标准pacman包；旧签名文件仅为兼容数据，由固定PackageService负责安装和卸载；
外层仅是运输格式，不携带安装脚本、argv或远端执行命令。

应用合集构建使用固定rootfs及所选最终环境补丁代表的实际包DB和普通输入快照，求解目标应用、必要升级、附加运行组件、GPU运行包和共享入口包的递归依赖。环境已有且满足要求的包由固定基线提供，合集包含本次必要内容；兼容身份为基础镜像版本、日期环境版本、runtime和架构，不从APK内提取rootfs或补丁制作材料。
依赖保持统一版本，已安装且满足版本的包无需重复安装。
同release所有合集内`spatial.db`和`spatial.db.sig`字节一致；数据库描述完整受支持集合，
各合集只携带该应用及基线升级所需制品，客户端可合并已解包文件。
实际计划缺少合集成员时拒绝提交，不能从镜像或另一个公网文件补缺。
升级共享依赖或应用版本时，应重新冻结兼容输入并生成受影响的全部合集；不同设备自装版本须另行验收。

## 请求和分发协议

```text
GET /v1/releases/<release>/applications/<appId>/<version>/install
GET /v1/releases/<release>/applications/<appId>/<version>/install.sig
```

安装响应schemaVersion=6包含releaseId、appId、packageName、version及归档filename/size/parts；每卷包含index、offset、fileName、size及备用urls，单卷使用一项parts。旧签名和hash字段可以缺省，不参与校验。
`catalog.json`提供应用身份、实际版本与下载文件表；rootfsVersion、environmentVersion、runtime和序列/有效期等旧字段仅作记录，不参与客户端准入；
不包含依赖包公网URL。一个主包对应一行合集，同套件入口引用同一行。
元数据为普通JSON，安装响应按应用身份、版本和下载布局处理，不生成或请求签名。完整归档sha256及各parts的sha256作为下载完成后的比较依据，目录和内部成员旧摘要不参与比较。
服务不提供名称、描述、启动或管理命令；这些数据固定在APK。

目录服务加载已有普通JSON发布，不设发布数量准入，各自保留固定releaseId目录与精确应用版本install接口；配置只选择testing别名。启动和新增发布只处理JSON结构、实际身份、路径和容量，不验签或比较文件摘要，不要求公钥文件；旧发布和旧应用归档保持。

目录最多1MiB、安装响应128KiB、单合集4GiB、全部合集64GiB；分卷不扩大逻辑合集总量、包成员数或安全解包预算。
按实际JSON字段消费目录和下载布局，忽略未消费的扩展字段；不作APK/目录/合集的系统、环境、应用、启动profile、共享入口包版本及目录时效/序列准入。现有分卷连续offset、长度、解析和路径边界处理保持。
下载链接只允许HTTPS及最多5次HTTPS重定向，不能指向目录origin，不转发认证或cookie、不降级HTTP。
`.part`支持Range续传，完整长度及服务返回的SHA-256通过后才解包；上传服务返回的临时上传URL不能用作下载URL。

合集使用平面USTAR+gzip。首成员`bundle.json`最多1MiB，记录目标包版本、基线、实际数据库文件、
内部成员名称及长度及包身份。最多2048个成员、解包总量4GiB，不允许目录、软/硬链接、特殊文件、
重复成员、越界路径、扩展头、额外文件或缺失成员。先完整解包校验到隔离暂存目录，再合并本地仓库。
内部pacman包和DB不验签、不比较内容哈希；私有仓库副本删除旧摘要/PGP字段，使底层包服务同样按新规则安装。

## 客户端安装流程

1. 读取普通目录及目标应用版本的安装信息，不请求签名。
2. 按安装响应下载全部卷、处理长度和续传、比较逐卷及整体SHA-256，缓存同样先比较；缺失或不匹配停止，不解包或提交。
3. 安全解包并校验全部成员，修复本地成员可直接从已校验的合集恢复，无需网络取依赖。
4. 绑定固定file仓库；libalpm生成完整升级及安装计划。提交前准备真实依赖计划所需的本地包文件，不要求签名。
5. 包服务正常提交，不验签或比较文件哈希；刷新包所有权和desktop，启动策略来自APK。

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
downloads/appcenter/snapshots/        # 开发机构建输入，不验签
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
官方身份、分类、网站、许可、文案、版本和前置能力随客户端清单编译；浏览不请求目录，点击安装才读取下载信息。网络不可达与应用缺失分别提示；安装不验证签名或文件摘要，依赖、版本和真实事务结果继续处理。
entryPolicy.visibleEntries只引用平台内置配方及其display，不为外部本地应用填写官方展示文案；本地应用使用实际desktop的名称、说明与图标。
展示数据只描述应用，不授予安装/启动资格。展示编辑独立于二进制构建输入，
只需重新编译客户端，不重编软件包或重新发布直链；版本升级保留管理员文案。

服务发布通过相同的 `--selection` 选择版本清单。客户端与服务端不能各维护一份应用名单，
服务端不能为客户端未声明的应用版本下发新的执行策略。相关运行规则始终固定在客户端。
Debug来源资产生成只准备来源配置和下载域CA，不生成或打包应用验签公钥，不读取发布包作为APK编译门槛。
网络下载与实际安装不验证签名、文件哈希、APK固定应用版本或环境/启动契约。客户端使用服务给出的实际应用版本请求链接，真实依赖及计划版本由包管理器处理；更新APK不要求重制或同步服务目录。来源配置只包含地址与路由，不生成环境兼容白名单。

## 审核与维护

应用收录表示指定版本进入当前本地应用中心供给。validation默认unverified；管理员确认
版本及有效启动配置后填写verified，审核状态不要求通道切换、远端上传或Android Release安装。
自动功能矩阵、平台Gate和APK发布在各自验证范围维护。升级包或实质改变适配、相关运行环境时
重新确认受影响范围；展示编辑和无关增包保持审核。
维护步骤及clientVersion/package version/recipeVersion/profile/release/runtime职责见
[操作表](local-testing.md#按修改类型维护)。必要产品适配保留并声明影响，临时探针/profile清理。

## 当前开发供给恢复

当前开发环境由本地目录服务和独立HTTPS文件服务组成。GitCode Release提供开发机下载应用合集的公开来源；bootstrap/gitcode-app.json与搭建脚本随Git分发，固定文件名、直链、大小/hash、应用身份、客户端选择和APK基线。制品管理统一见[GitCode 制品管理](../../docs/guides/GITCODE.md)。大包、缓存、生成目录、开发密钥和证书不入Git。

服务初始化与安装包恢复独立：启动准备本机配置和开发TLS，不准备应用签名密钥；空目录及缺包可启动。按package下载与续传并处理实际归档后，以普通JSON发布本机来源；补包不要求重启。既有GitCode应用归档不重做或重传，新应用也不生成签名。

目录和文件服务按本机配置独立启动。客户端查询本地目录，安装时取得内网HTTPS链接，下载一个合集并本地安装。下载清单与运行目录分别维护，运行目录使用本机配置的HTTPS文件origin。细节见[本地操作](local-testing.md)。

## 应用构建与发布

`apps/<应用>/` 定义本地身份、说明、启动/事务规则、版本和URL、补丁理由与精确 patch。
官方仓库包优先复用；source 模式才做必要源码重建，builtin 模式核对 APK 离线资产。
一款应用的源代码、构建和产物均在其 workspace。现成包不编译；仅需启动参数/环境适配时
使用原包并在本地启动策略中声明配置；源码模式才进行必要的编译或源码修改。
版本更新沿用目录和带版本参数的脚本，
先按补丁理由检查上游关键代码、特征工具与 `git apply --check`，再锁定必要修改。

同一客户端版本清单由生成工具输出客户端安装与启动注册表，由发布工具生成版本链接映射。
完整依赖输入可以包含未选择的应用，不授予官方供给身份；未知有效desktop记为local-application，客户端归其他应用。官方/内置入口继续核对身份与APK图标，明确辅助入口继续执行隐藏规则。源码编译不进入APK Gradle任务。

开发机处理标准包、依赖和许可证，不验签后，每应用封装完整依赖合集后放入本地存储并生成普通分发元数据。
管理员确认指定版本和有效适配可用后，更新客户端validation并完成当前本地收录。
用户安排远端存储时处理匿名访问/TLS/Range/size，不比较hash，以逐合集链接生成新release；
上传凭据仅用于受控发布环境。
改 URL 或包内容须产生新目录发布；源补丁或编译参数变化也提升包修订号。

应用中心服务端仅消耗小元数据流量。外部直链失败不回退代理；已安装应用仍可离线使用。
本地发布工具、密钥轮换及故障恢复在本项目[TODO](TODO.md)维护；
GitCode 制品的发布与生命周期按[制品管理指南](../../docs/guides/GITCODE.md)执行。
应用供给格式见 [供给规范](../apps/README.md)。

## 依据与验证范围

包管理按 [pacman](https://man.archlinux.org/man/pacman.8.en)、
[pacman.conf](https://man.archlinux.org/man/pacman.conf.5.en) 和
[repo-add](https://man.archlinux.org/man/repo-add.8.en) 使用普通标准包，不签名。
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

APK可通过localLaunchers显式注册仅打开的本地入口，包含精确desktopId、本地化名称/简介、版本和分类，不包含argv、安装源或包事务。只有实际有效且无包所有权的本地desktop才授予OPEN，仍按标准Guest入口启动；文件缺失时保留不可用卡片，不提供安装或卸载，也不转授verified。注册项进入全部及指定分类，未注册本地入口仍归其他应用。游戏使用标准Game类别，界面显示“游戏”。

应用安装要求由客户端配方声明并硬编码进APK，支持可缺省的最低通用环境及组件版本；缺省表示该项不限，声明后只比较当前版本是否大于或等于最低要求。服务不下发最低要求，也不要求目录及合集声明与APK相等。用户已确认客户端在要求不满足时引导系统补丁或扩展安装，成功后重检并自动继续原应用安装；当前APK没有满足要求的升级路径时提示前往PICO商城安装最新版SpatialStudio。融合版最低Wine目标为261112-3，不随补丁最新目标自动提高。客户端已按此流程实现，新增可缺省minimumSystemVersion并沿用prerequisites组件声明，静态及Debug编译通过，运行待用户手测；服务协议及原合集无需重制或更新。游戏下载、真实依赖求解及普通卸载保持；Windows PE由共享Wine工具启动，不把它标成原生ARM64 PE。
