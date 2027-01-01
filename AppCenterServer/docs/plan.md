# 应用中心直链服务设计

完整下载归档及分卷按服务提供的 SHA-256 校验。应用分发使用普通 JSON 和标准 pacman 包。[分发检查规则](distribution-policy.md)

应用下载响应使用 schema v5 或 v6，支持单文件与有序分卷。任务与运行验收见[TODO](TODO.md)。

## 功能边界

系统由应用中心客户端、目录 OTA 服务、安装包存储服务器及可选本地调试服务组成。客户端正常安装直接消费 APK 内置或已应用 OTA 目录中的 HTTPS 直链；仅编译标记的 Debug 合集请求本地目录服务取得安装直链。安装包不经过 OTA 服务。

安装目标、卸载规则、启动 argv、环境和说明固定在客户端。服务端只维护应用版本与链接
的映射，不下发执行命令。终端由初始环境补丁成品准备，之后离线使用，不进入商店下载或卸载名单。
安装包由独立 HTTPS 文件服务提供，应用服务返回精确版本的直链和校验元数据。
远端存储按用户明确安排独立接入。
目录 OTA 由本项目提供目录快照，更新页面和本地生效状态由 SpatialStudio 管理。
账户、支付或云编译不在本阶段范围。

|组件|责任|数据|
|---|---|---|
|客户端|本地应用规则、版本请求、下载校验、安装/列举/卸载、启动|APK 固定注册表与用户私有缓存|
|应用中心服务端|校验并分发应用版本直链及依赖元信息|普通JSON，不需要签名密钥|
|存储服务器|响应客户端GET/HEAD/Range|每应用或套件一个逻辑完整依赖tar.gz或其有序分卷|
|开发机|审核来源、按需编译、冻结依赖、生成普通目录|各款 workspace 和忽略的构建快照|

## 单应用完整依赖安装合集

飞书使用官方 Linux ARM64 稳定版 Deb。保留原厂环境设置与协议，应用中心、桌面和链接共用包内启动命令，使用原生 Wayland 和 ANGLE GLES。普通用户会话没有 Chromium 所需的特权辅助程序或用户命名空间，按项目授权仅为飞书使用 `--no-sandbox`。不执行厂商安装脚本，不改用户默认处理器。应用合集独立发布，工作台 2.0.0 的正式目录使用修订 4，调试目录独立维护。

飞书 8.4.23 的 CPU 采样线程在宿主禁止读取 /proc/stat 时仍对空文件指针执行读和关闭操作。仅由飞书包内命令加载私有库，让该次采样按原有读取失败路径结束。保留打开失败、原错误和正常文件访问，不合成系统统计，也不调整 SRT 的 /proc 绑定或宿主权限。

飞书主窗口和独立媒体进程分别选择显示后端。包内私有库在启动飞书媒体进程时补齐缺省的 Wayland 选择，保留显式后端、通信参数和文件描述符。仅在厂商启动参数缺失时应用，其他进程、SRT 和窗口管理保持原样。

每个应用或套件提供一个逻辑 `<配方名>-<包版本>-<内容修订>-aarch64.tar.gz`。LibreOffice 多入口共用合集。超出单附件上限时按归档字节切分为有序分卷，各卷及组装文件在解包前比较服务提供的摘要。[分卷与下载清单](../../docs/guides/GITCODE.md#分卷与下载清单)
合集内包含 Arch Linux ARM aarch64 或 any 标准 pacman 包，安装和卸载由固定 PackageService 执行。
外层仅是运输格式，不携带安装脚本、argv或远端执行命令。

应用合集构建使用固定rootfs及所选最终环境补丁代表的实际包DB和普通输入快照，求解目标应用、必要升级、附加运行组件、GPU运行包和共享入口包的递归依赖。环境已有且满足要求的包由固定基线提供，合集包含本次必要内容；兼容身份为基础镜像版本、日期环境版本、runtime和架构，不从APK内提取rootfs或补丁制作材料。

Windows应用配方以ARM64宿主标准包提供x86-64或x86原始PE；x86通过共享Wine WoW64运行时启动，APK声明最低Wine能力，不随应用重复安装运行时。仅明确声明的UnityFS布局转换适用；其他Windows归档保留原始程序和资源，个人存档及运行日志不作应用供给。

千恋万花使用用户提供的官中版 7z，供给范围为原始程序、插件及游戏资源。原包中的 SteamEmu 存档和使用记录留在开发机。主程序 SenrenBanka.exe 为 x86，应用中心和桌面均使用共享 Wine WoW64 及 32 位 DXVK D3D9。只在自用 Debug 的本地应用中心提供该合集，其他下载沿用原目录。普通卸载保留 Wine 前缀和用户存档。

网易邮箱大师使用[厂商 Windows 增强版](https://dashi.163.com/download.html)。合集保留原始 EXE，制包时读取主程序架构和原始图标。头显安装时由应用包在本地展开程序、同版运行库和许可文件，用户打开时由共享 Wine 启动邮箱主程序。安装过程不执行厂商安装向导，不替用户登录或更改默认邮件客户端。邮件链接和邮件文件由桌面关联交给同一程序。普通卸载保留 Wine 前缀、账户、邮件和附件。
依赖保持统一版本，已安装且满足版本的包无需重复安装。
同一 release 内合集使用同一份 `spatial.db`。各合集包含对应应用和基线升级所需的包。
实际计划缺少合集成员时拒绝提交，不能从镜像或另一个公网文件补缺。
升级共享依赖或应用版本时，应重新冻结兼容输入并生成受影响的全部合集；不同设备自装版本须另行验收。

## 请求和分发协议

```text
GET /v1/releases/<release>/applications/<appId>/<version>/install
```

安装响应包含 releaseId、appId、packageName、version 与归档大小、文件名及 SHA-256。分卷还提供索引、偏移、大小、SHA-256 和可用 URL。
`catalog.json` 提供应用身份、版本和归档文件表。
不包含依赖包公网URL。一个主包对应一行合集，同套件入口引用同一行。
下载元数据为普通 JSON。客户端按应用身份、真实版本和下载布局解析下载列表，完整下载或复用完整缓存后、解包前比较 SHA-256。
服务不提供名称、描述、启动或管理命令；这些数据固定在APK。

各发布通过固定 releaseId 提供精确应用版本的 install 接口。testing 别名使用服务配置选定的 release。启动和新增发布核对 JSON 结构、包身份、归档路径和容量。

目录最多1MiB、安装响应128KiB、单合集16GiB、全部合集64GiB；分卷不扩大逻辑合集总量、包成员数或安全解包预算。
按实际JSON字段消费目录和下载布局，忽略未消费的扩展字段；不作APK/目录/合集的系统、环境、应用、启动profile、共享入口包版本及目录时效/序列准入。现有分卷连续offset、长度、解析和路径边界处理保持。
下载链接只允许HTTPS及最多5次HTTPS重定向，不能指向目录origin，不转发认证或cookie、不降级HTTP。
`.part`支持Range续传，完整长度及服务返回的SHA-256通过后才解包；上传服务返回的临时上传URL不能用作下载URL。

合集使用平面USTAR+gzip。首成员`bundle.json`最多1MiB，记录目标包版本、基线、实际数据库文件、
内部成员名称及长度及包身份。最多2048个成员、解包总量16GiB，不允许目录、软/硬链接、特殊文件、
重复成员、越界路径、扩展头、额外文件或缺失成员。先完整解包校验到隔离暂存目录，再合并本地仓库。
Guest 私有仓库将标准 pacman 包交给 libalpm。外层下载摘要在进入解包和包事务前验证。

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
本地启动入口统一管理双服务、USB 映射、需要时的 Windows 到 WSL 回环和断线守护。USB 部署成功须由头显请求健康接口、实际目录和版本下载元数据确认，有本地合集时读取一个字节核对 HTTPS Range。主机服务在头显离线时继续供给，守护负责重连恢复。供给诊断按目录内真实文件直链定位各卷，允许目录复用历史发布目录下的文件；缺包和与默认客户端清单的版本差异仅报告。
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
- 配方版本决定[版本锁路径](../apps/tools/recipe_path.py)。[Arch 的 epoch](https://man.archlinux.org/man/PKGBUILD.5.en) 参与版本比较，其中的冒号是 [Windows 文件名禁用字符](https://learn.microsoft.com/zh-cn/windows/win32/fileio/naming-a-file)。仅在文件名中将数字前的冒号写成 `_`，例如 `1:0.41.0-6` 对应 [1_0.41.0-6.json](../apps/mpv/versions/1_0.41.0-6.json)。为避免重名，原有下划线写成 `__`，加号写成 `_plus_`，其他冒号写成 `_colon_`。版本锁内的原始版本仍须与清单完全一致，包身份、下载地址和发布记录沿用原值。
- 套件入口各自列出，版本必须一致；构建时按软件包合并，不重复生成套件包。
- `entryPolicy.entries`保存辅助入口隐藏规则，包含desktopId/name/exec/reason/packageName/version；
  `visibleEntries` 保存内置入口显示规则，包含 desktopId、reason、packageName 与 version。图标取应用配方。
  每条规则明确版本，发布时核对冻结包或内置配方。规则包自身的version是独立的包修订号。

客户端生成工具校验清单和配方，输出 `package-manager/candidate-apps.json` 与
`app-catalog/curated-catalog.json`，将安装身份、精确版本、名称/描述和本地启动策略交给
客户端构建工程。完整清单是构建输入，运行时资源只输出消费者需要的字段。
生成输出目录由参数指定，生成过程中不下载、编译或上传应用；集成工程将资源纳入对应模块。

客户端版本清单的recommendationOrder定义全部列表desktopId顺序，生成配置保留clientVersion供版本显示。
文件管理器与主浏览器优先，常用办公/内容应用居中，低频社交与远程串流/VNC等进阶工具靠后。
应用中心按入口配方的 `display[].attributes.openFromCenter` 决定打开按钮是否可用。文件关联由文件处理器规则决定。图标、语言和启动适配从同一应用配方生成到 APK。字段见[应用属性](../apps/APP-ATTRIBUTES.md)。
GTK/Electron文件选择对话框不具备独立应用身份，不另建预装文件管理器条目。
“全部”汇总应用中心官方可下载入口及显式注册的内置应用（含SpatialStudio播放器）；具体分类依据精确desktopId和真实包身份。平台内置终端归开发，在首页可打开，并列于“全部”末尾。未被供给收录的本地应用只出现在“其他应用”，不参与全部或官方分类；来源不由名称、安装方式或是否预装推断，目录离线时保持APK收录身份。
每款app.json以display数组逐desktopId保存summary、description和usageInstructions。summary为简短功能
描述，供卡片和详情顶部使用；不加入测试状态、版本或等待验证提醒。
usageInstructions为纯文本，默认必须为空字符串；只有用户明确指定了该应用的说明内容时才按指定内容准备或修改文案及其翻译。接入、构建、测试、审核或部署不构成填写授权，不得自行把测试文件路径、测试步骤、启动方式或适配记录写成使用说明。保留用户已明确指定的文案，删除请求同步清理翻译；空白时详情不渲染章节标题或正文。
description是参考官网或上游资料归纳的功能介绍，建议2～3句、约60～140字；
notice为可选的详情红字提示，最长256字符，默认空字符串；在普通description下方独立展示，与社区客户端提示保持同一样式，支持客户端翻译，不改变安装、审核或启动策略。descriptionSources保存编辑参考URL，只保留在配方中。详情先简介及非空提示、再非空说明，
最后是含版本的详细信息。修改这三个文本字段均只需重新生成客户端。
curated-catalog.json的presentations将文案与清单安装包版本一起编入客户端，
应用身份、分类、网站、许可、文案、图标、版本和前置能力随 APK 编译。浏览读取本地目录，安装请求读取服务下载信息，按实际网络、来源或包事务失败给出反馈。
entryPolicy.visibleEntries只引用平台内置配方及其display，不为外部本地应用填写官方展示文案；本地应用使用实际desktop的名称、说明与图标。
展示数据只描述应用，不授予安装/启动资格。展示编辑独立于二进制构建输入，
只需重新编译客户端，不重编软件包或重新发布直链；版本升级保留管理员文案。

服务发布通过相同的 `--selection` 选择版本清单。客户端与服务端不能各维护一份应用名单，
服务端不能为客户端未声明的应用版本下发新的执行策略。相关运行规则始终固定在客户端。
Debug来源资产生成只准备来源配置和下载域CA，不生成或打包应用验签公钥，不读取发布包作为APK编译门槛。
客户端使用服务提供的应用版本和链接下载归档，解包前比较服务提供的摘要。包管理器核对实际依赖和事务身份。来源配置记录服务地址和路由。

## 审核与维护

应用收录表示指定版本进入当前本地应用中心供给。validation默认unverified；管理员确认
版本及有效启动配置后填写verified，审核状态不要求通道切换、远端上传或Android Release安装。
自动功能矩阵、平台Gate和APK发布在各自验证范围维护。升级包或实质改变适配、相关运行环境时
重新确认受影响范围；展示编辑和无关增包保持审核。
维护步骤及clientVersion/package version/recipeVersion/profile/release/runtime职责见
[操作表](local-testing.md#按修改类型维护)。必要产品适配保留并声明影响，临时探针/profile清理。

## 当前开发供给恢复

当前开发环境由本地目录服务和独立HTTPS文件服务组成。GitCode Release提供开发机下载应用合集的公开来源；bootstrap/gitcode-app.json与搭建脚本随Git分发，固定文件名、直链、大小/hash、应用身份、客户端选择和APK基线。制品管理统一见[GitCode 制品管理](../../docs/guides/GITCODE.md)。大包、缓存、生成目录、开发密钥和证书不入Git。

服务初始化准备本机配置和开发 TLS。目录和文件服务支持空仓启动，按应用准备 HTTPS 归档。GitCode 文件通过固定发布标识与文件名复用。

目录和文件服务按本机配置独立启动。客户端查询本地目录，安装时取得内网HTTPS链接，下载一个合集并本地安装。下载清单与运行目录分别维护，运行目录使用本机配置的HTTPS文件origin。细节见[本地操作](local-testing.md)。

## 应用构建与发布

`apps/<应用>/` 定义本地身份、说明、启动/事务规则、版本和URL、补丁理由与精确 patch。
官方仓库包优先复用；source 模式才做必要源码重建，builtin 模式核对 APK 离线资产。
一款应用的源代码、构建和产物均在其 workspace。现成包不编译；仅需启动参数/环境适配时
使用原包并在本地启动策略中声明配置；源码模式才进行必要的编译或源码修改。
每个应用按包版本选择版本锁和构建脚本。
先按补丁理由检查上游关键代码、特征工具与 `git apply --check`，再锁定必要修改。

同一客户端版本清单由生成工具输出客户端安装与启动注册表，由发布工具生成版本链接映射。
完整依赖输入可以包含未选择的应用，不授予官方供给身份；未知有效desktop记为local-application，客户端归其他应用。官方/内置入口继续核对身份与APK图标，明确辅助入口继续执行隐藏规则。源码编译不进入APK Gradle任务。

按应用版本和实际依赖准备标准包，封装完整依赖合集，存入 HTTPS 文件目录并生成 JSON 发布元数据。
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

客户端版本清单用 `builtinApps` 选择宿主入口及版本审核，内置配方提供名称、图标、分类和后端。已注册的宿主应用默认已安装，可离线打开。客户端根据注册后端打开对应宿主窗口。

## 应用中心目录 OTA

服务端对公开目录路径的每次访问异步追加一行 CSV，包括完整目录、304 和错误响应。记录 UTC 时间、请求方 IP、请求的工作台版本、所选目录显示版本和 HTTP 状态码。仅在私有状态目录保存，写入失败不改变响应。上传接口不计入。

客户端体验、字段责任及安装引用见[应用中心目录 OTA](../../docs/design/platform/APP-CENTER-OTA.md)。发布方发送一条带 `X-OTA-Password` 的 HTTPS PUT，请求体是完整目录 JSON，密码从部署侧私密目录注入。合集记录复用现有文件名、大小、公开 HTTPS 文件地址、整体及分卷 SHA-256。同套件条目共用归档记录。

OTA 实例按工作台版本各保存一份当前目录，并独立保留默认目录。GET 先按工作台版本精确匹配、数字版本向下就近匹配或返回默认目录，PUT 仅替换指定目标。`catalogVersion` 由发布者指定，仅作为客户端应用后的显示属性；版本大小或顺序不参与更新判断。上传成功时原子替换目录正文。公开 GET 使用正文 SHA-256 作为 ETag 并支持 `If-None-Match`。相同返回 `304`，变化返回完整目录和 `Content-Digest`。客户端比较下载字节的摘要后保存。安装归档由独立文件源提供。原目录和逐应用 `install` 路径留给旧客户端及显式标记的本地调试合集；新客户端首次同步前使用内置公开直链。

部署为匿名分发和密码上传各设一个域名，公网共用默认 HTTPS 443。Nginx 依据 SNI 转发到独立的 HTTPS 回环端口并保留现有媒体入口，服务从 systemd 凭据读取并比较上传密码。发布验收覆盖条件读取、正文完整性、双域名路由、密码保护和最新目录替换。部署和使用见[目录 OTA 服务](catalog-ota.md)。

## 固定合集与卸载契约

包事务采用完整依赖合集和固定包服务。包版本及普通卸载要求见[合集契约](bundle-contract.md)。

APK可通过localLaunchers显式注册仅打开的本地入口，包含精确desktopId、本地化名称/简介、版本和分类，不包含argv、安装源或包事务。只有实际有效且无包所有权的本地desktop才授予OPEN，仍按标准Guest入口启动；文件缺失时保留不可用卡片，不提供安装或卸载，也不转授verified。注册项进入全部及指定分类，未注册本地入口仍归其他应用。游戏使用标准Game类别，界面显示“游戏”。

应用配方声明可选的最低环境和组件版本，客户端在用户确认补丁安装后重检版本，再继续应用安装。无法满足版本要求时提示从 PICO 商城获取新版 SpatialStudio。融合版声明 Wine 261112-3，Windows PE 由共享 Wine 工具启动。[安装前置设计](../../docs/design/platform/APP-CENTER-INSTALL-REQUIREMENTS.md)
