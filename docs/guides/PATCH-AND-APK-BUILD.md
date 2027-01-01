# 补丁制作与APK构建

按[制品检查规则](ARTIFACT-VALIDATION.md)，通用环境补丁下载后比较 APK 固定摘要，Wine 按本次选定的分版清单或随附清单比较分卷及整包摘要；普通应用的完整归档和分卷按服务随直链提供的摘要比较。旧 GitCode 应用包无需重传。

本指南规定固定rootfs、环境补丁制作与发布、APK下载清单及设备安装。补丁目录为[environment-patches/](../../environment-patches/)，选择入口为[versions/environment-patches.json](../../versions/environment-patches.json)。实现与验收状态见[安装与发布](../work/release.md)。

## 固定基础rootfs

仅在制作新初始补丁时运行 `./scripts/fetch-guest-base-linux.sh`。它使用 SpatialBuildKit 的 x86-64 Docker 镜像，校验固定的原始 rootfs、ARM 签名公钥及 yay 归档，从原镜像本地数据库生成增量。包事务不执行目标安装脚本或钩子；yay 需要的 libalpm 主版本必须与升级后的库或保留的基础库相符。结果在 `downloads/guest-base/guest-base.tar.zst` 和同目录的 `guest-base-manifest.json`。此操作读取动态 ARM 软件源，不替换已发布补丁，也不修改设备。日常 APK 构建只读取正式清单。

普通用户的首次安装永久使用同一份Arch Linux ARM AArch64原始镜像。基础身份由[versions/manifest.json](../../versions/manifest.json)统一记录，APK升级、环境补丁或上游滚动更新均不改变这些值，也不触发重制基础镜像。

| 字段 | 固定值 |
|---|---|
| rootfsVersion | `20260815` |
| baselineVersion | `260815` |
| 原始归档 | `ArchLinuxARM-aarch64-42a4eeaa038994ff.tar.gz` |
| 原始大小 | `829367415`字节 |
| 原始SHA-256 | `42a4eeaa038994ffd31fa173256ef2f0ef511358eeb41b9ea1f8626391b9b319` |

[Arch Linux ARM官方页面](https://archlinuxarm.org/about/downloads)用于说明镜像出处。设备下载清单必须提供多条国内可用的固定镜像直链，每条都返回上述同一份归档；按配置顺序尝试，连接、传输或长度不符时自动换下一条，全部失败则明确报告并保留重试入口。禁止因镜像不可用而接受其他内容、修改预期SHA-256或改用新的基础版本。

普通pacman软件仓库地址不能充当rootfs下载地址。候选镜像在versions/rootfs-download.json登记；南大、北外和哈工大公开归档均按固定来源记录，公共latest文件名可能指向其他字节，传输失败时继续换源；原始摘要只作来源记录，不设rootfs内容摘要门槛。versions/rootfs-artifact.json登记GitCode中长期保留的原始归档，作为列表末尾的最终保底；大陆无VPN的目标设备网络仍需实际验收。

APK仅编入镜像直链、大小、摘要、版本和归档格式，不包含rootfs归档。启动先检查已安装状态：有效环境直接复用；首次点击「开始」先阅读前台提醒，倒计时结束后点击「继续」。[填写账户](../design/platform/GUEST-IDENTITY.md#首次使用)和取得基础系统并行进行，复用完整本地材料或下载到私有临时文件。两者齐备后才解包到暂存区、安装并原子发布。失败或中断状态不能视为未安装而覆盖现有目录，已有环境的版本文件异常也不能触发重新初始化。高级用户可自行在终端执行系统升级命令；该操作不改变产品的基础镜像定义，不自动重置用户环境，也不能据此宣称补丁和应用兼容已通过。

## 补丁版本与目录

环境版本、补丁目录和目标版本统一为YYMMDD或YYMMDD-N。日期必须有效，附号是无前导零的正整数；无附号在同日最前，附号按数值比较，例如`261102 < 261102-1 < 261102-2 < 261102-10 < 261103`。APK版本和环境版本独立管理。

```text
environment-patches/<环境版本>/
  patch.json
  artifact.json
  build.sh
  install-plan.json
  progress.json
  README.md
  validation/
  workspace/
versions/environment-patches.json
versions/environment-patch-releases/
```

制作脚本、实际操作说明、安装范围、版本前提、许可证及后置检查提交Git，供他人阅读和维护。下载、源码、sysroot、编译缓存、完整归档和分卷留在被忽略的workspace/。不要求其他开发者复现构建、不对本机生成字节建立复现门禁、不为此上传中间静态材料或保存其GitCode直链；软件本身的包签名、许可证和上游来源核验保持。

## 制作与发布补丁

通用环境保留 261214 完整包，261215 只包含 `/opt/spatial-gpu`、内置 yay 和宿主 XKB 数据的更新，不进入交叉编译 sysroot。Wine 是独立能力，261215 可从 260815 或 261214-1 安装，不必先下载旧 Wine。旧用户的 Wine 前缀、注册表和未托管 DLL 不能用新版模板覆盖。

制作 [261230 驱动增量](../../environment-patches/261230/README.md)时先在固定镜像内恢复完整 ARM 编译输入，再从官方 26.3.3 和单独的补丁系列构建。历史 261215 的 Mesa 26.3.2、键盘映射及 yay 只按当时的生产提交追溯，不用当前锁重制。Wine 使用[独立制作入口](../../environment-patches/wine-270101/README.md)。

先在隔离安装标识验证。正式发布可用 `AppCenterServer/scripts/publish-artifact.py`，也可在 GitCode 网页为每个补丁单独创建发行版。无论使用哪种方式，均须匿名下载完整附件、比对大小及 SHA-256 后再登记 `artifact.json`。不得填写推测的下载地址，也不要把工作区成品装入 APK。

当前[通用清单](../../versions/environment-patches.json)首装路径为 `260815 → 261214 → 261215 → 261222 → 261230 → 270101`。已有 `261215` 的用户依次安装[终端管理员授权补丁](../../environment-patches/261222/README.md)、[图形驱动增量](../../environment-patches/261230/README.md)和[通用字体增量](../../environment-patches/270101/README.md)。已有 `261230` 的用户只需字体增量。字体不参与 ARM 头文件和链接库的选择。[Wine 随附清单](../../versions/wine-patches.json)选择 `wine-270101`。更换清单后运行 `python3 scripts/initial-software/prepare.py --require-verified-coverage` 并重新制作组件。

以下为执行器模板说明。增量补丁使用[local-script-v1模板](../../environment-patches/templates/local-script-v1/)生成配方，先选择准确的起点、目标、操作步骤及保守空间预算：

```bash
python3 scripts/new-environment-patch.py --version 261106 --source 261105 --step configure-component --title-zh 配置共享组件 --title-en 'Configure shared component' --installation-bytes 1048576
```

生成器拒绝覆盖已有目录，不构建、不发布、不选择该补丁。完成steps.py内的apply和verify，按实际用途准备全部本地依赖；build.sh将实现复制到payload并调用统一制作工具。未填充的实现明确失败，制作工具拒绝携带模板占位的Python负载。增加步骤时同时维护install-plan.json的operations、patch.json的effects、progress.json及脚本的参数分派，操作顺序必须与进度步骤一一对应，catalog固定为末段并由APK刷新完成。

完整环境包使用[offline-initialization模板](../../environment-patches/templates/offline-initialization/)，通过生成器的--executor offline-initialization、可重复的--source及--initial-manifest参数创建。initialTargets必须与最终payload中的初始应用目标一致，生成器据此派生逐目标install/protect双语步骤；sourceModes明确规定固定基线执行initialize、已有完整版本执行protect-installed。当前使用[通用完整包](../../environment-patches/261214/README.md)，只从 260815 初始化，包含当前 Mesa 驱动及预装应用。

两类执行器共用[配方契约校验](../../scripts/initial-software/contract.py)：schema、身份、起点、离线执行、数据保留、作用范围和双语进度都须匹配。offline-initialization从固定基线准备初始环境，每个应用实际安装及版本/desktop检查后立即写入并独立验证标准IgnorePkg，当前目标保护失败则停止后续目标；已有完整环境只补齐实际已安装包的保护，不重铺环境或补装已卸载应用。local-script-v1在已有环境执行各本地操作及后置检查。制作与APK清单装配均调用同一校验，后者不要求本机制作材料。设备执行前按完整校验后的成品重新比对patch.json、install-plan.json和progress.json与APK清单，元数据不一致拒绝执行。

会话、维护互斥及版本提交由APK的公共执行入口负责，补丁脚本只编写本次环境变更及后置检查。公共入口在actor锁内确认现有会话处于RUNNING、SRT存活且控制输出已连接才复用；需要启动时仍遵守单SRT和真实退出约束。不得在每份补丁中重复编写启动/重启Linux、猜测会话PID、解除保护、删除包锁或修改环境版本文件的逻辑。

Host统一发布步骤开始、完成及失败，脚本不得解析日志驱动下一步或自行将失败记为完成。local-script-v1还记录维护准入、会话、事务开始、暂存、apply及verify阶段，记录固定标识与错误类别，不记录命令正文或文件正文；apply与verify都确认成功后才完成该段，整包所有后置检查完成后才提交版本。模板及静态校验只能保证所检查的格式和关联约束，实际变更语义、用户变体及设备行为仍需对应验收证据。

1. 明确支持的起始版本、目标版本、变更范围和用户配置保留规则，在本机显式执行对应制作脚本。
2. 生成包含全部安装脚本或固定执行计划、progress.json、组件、软件包、数据库和依赖的最终补丁归档。设备不现场编译，不靠执行脚本临时联网取包或取钥。
3. 检查归档结构、成员安全、版本和依赖，记录最终成品的实际字节数和SHA-256；运行验证另按当前会话授权执行，未验范围如实保留。
4. 按[GitCode制品管理](GITCODE.md)发布最终成品；超过发布阈值时先按完整归档字节分卷，再上传所有卷。
5. 匿名完整下载核对各卷及整体摘要，将直链和完整下载元数据写入配方内artifact.json并提交Git。其他开发者直接引用该清单构建APK，无须制作该补丁。

已发布成品以版本、直链、大小和完整SHA-256标识，不覆盖同版本内容。内容变化需新补丁版本；下载时使用发布摘要验证所取字节，不要求不同开发机重建相同字节。

## 补丁元数据与下载清单

patch.json至少声明schemaVersion、id、version、supportedSourceVersions、supersedesVersions、artifactFormat、effects及覆盖证据引用。目录名、id、version和安装计划版本必须一致。supportedSourceVersions描述实际可执行起点，不能仅靠版本数值推测跨版兼容；覆盖声明必须有对应验证证据。

artifact.json记录schemaVersion、补丁id和version、完整归档fileName/format/size/sha256，以及有序parts数组。每卷记录index、offset、fileName、size、sha256和urls；urls是相同卷的备用镜像，parts是必须全部取得并按顺序拼接的不同字节段。未分卷也使用一项parts。通用补丁的元数据由 APK 固定，Wine 使用本次选定的 HTTPS 分版清单或随附清单。共享字段、大小阈值和命名统一见[分卷下载契约](GITCODE.md#分卷与下载清单)。

环境补丁还必须记录overlayExpandedBytes和installationBytes；前者为初始覆盖层展开大小，后者为包安装、组件展开和本地复制的保守额外空间预算。预算从本机最终成品计算并随artifact.json固定，下载及写入前用于空间准入，不代表设备实测峰值。

补丁自身的安装计划及进度声明必须包含在最终归档中，并与APK编入的身份、版本和格式匹配。补丁脚本只接受固定结构化参数，不从远端元数据接收任意命令文本。环境兼容使用固定rootfs版本、日期环境版本、runtime、架构和真实包依赖判断；成品SHA-256用于传输完整性，不用作跨开发机环境兼容身份。

## APK选择与构建

开发者通过versions/environment-patches.json明确指定baselineVersion、targetVersion、knownVersions和selectedPatches。baselineVersion固定为260815；selectedPatches按目标版本升序列出本APK支持路径需要的补丁。正式APK对应的选择配置保存在versions/environment-patch-releases/，绑定所引用成品清单。

构建只读取配置、patch.json和artifact.json，校验日期版本、唯一性、顺序、完整直链、大小、SHA-256、分卷连续性及受支持起点到目标的可达路径。已有有效发布清单时直接生成APK下载元数据，不执行补丁制作脚本，不下载rootfs或补丁，不要求制作缓存，也不把这些归档、展开负载和可由补丁取得的guest-base、预装应用或组件重复打入APK。

缺失、过期或无效的发布清单应明确指出文件和字段并停止构建，由维护者显式制作发布。不得在普通APK构建中自动制作、上传、更新远端附件或使用本地大包兜底。项目自身Android/Host/Guest代码的必要编译照常执行；项目编译依赖由工具链与正常依赖配置管理，不强制通过补丁制作材料取得。

[仅安装 Debug](../../README.zh-CN.md#debug-真机)前确认本轮打包成功；启动、初始化和运行验证按[根协作约定中的测试分工](../../AGENTS.md#testing-and-installation)执行。

## ARM 编译输入

[日常 Debug 构建](../../README.zh-CN.md#构建与验证)和 CI 生产组件使用 [spatial-build.toml](../../spatial-build.toml) 的 `[[asset]]` 锁定的 `arm-sysroot.tar.zst`，仅用于编译链接。它是完整环境的子集，不是 CI 自动重建的[预制组件](VIBELAB.md#github-actions)。仅更新运行时驱动、数据或策略且不影响链接输入时，不重制 sysroot。

新增 Guest 原生依赖时，先用 `tar -tf` 检查锁定归档是否有实际引用的头文件、链接名和目标库。缺项时由维护者按以下顺序更新：

1. 在[打包清单](../../scripts/package-arm-sysroot.py)补齐头文件和链接库。用 `python3 scripts/prepare-arm-sysroot.py` 从固定成品准备完整环境，再执行 `scripts/package-arm-sysroot.py tmp/arm-sysroot.tar.zst`。
2. 在独立目录解开新归档，用该目录而非完整环境编译受影响的目标。确认链接名及其指向的库均可用。
3. 将归档作为本项目 GitHub Release 的新版本附件发布，核对附件摘要，同步 `[[asset]]` 的标签和 SHA-256。保留旧附件，不上传 GitCode。推送后按提交号检查 [Actions](VIBELAB.md#推送后怎么看结果)。

原生模式若报告 `Local input differs from the lock`，先核对对应版本。保留旧文件，改用空的 `SPATIAL_INPUTS` 目录让 `./sbk --local debug` 下载新版本，或按[原生脚本构建](CONFIGURATION.md#原生脚本构建)准备对应附件，不修改摘要绕过校验。

## 私有资源缓存

rootfs、通用补丁、Wine 及虚拟场景只下载到应用私有目录。授予“本机文件访问”用于跨系统访问文件，不会打开公共缓存。首装提交后释放已消费的下载归档和分卷，不删除已安装环境、HOME、Wine 前缀、凭据或个人场景。

升级保留原私有路径和场景选择。私有副本缺失且已有文件权限时，按需从旧的 `Documents/SpatialStudio/Resources-v1` 只读导入匹配的完整资源。忽略未完成、截断及链接文件；权限撤销或导入失败仍可用 Debug 预置包或原 HTTPS 下载地址。导入沿用[制品检查规则](ARTIFACT-VALIDATION.md)，完成后在私有目录原子改名。不会创建、写回或自动删除旧公共目录，旧版和其他安装可能仍在使用它。

“设置 → 文件 → 资源缓存”无需文件权限。清理须确认，只删除仍与确认时匹配且未被占用的私有下载材料；使用中或正在准备的场景保留。清理不涉及公共目录；不再需要旧缓存时，可在系统文件管理中自行删除。

## Debug跨验证包共享缓存

可选的“SpatialStudio 调试缓存”是无代码静态资源包，包名为com.zkwz.spatialstudio.debugcache；公开rootfs、最终补丁和空间场景各占一个无压缩asset split。Debug通过PackageManager.getResourcesForApplication在自身进程只读获取，不启动其它应用。

普通Debug安装不依赖预置资源包，不封装或上传大文件。需要预置时显式执行下列命令；工具只使用本机已有且大小/SHA-256正确的最终成品，缺失或无效时停止，不自动下载或制作补丁。

```bash
python3 scripts/seed-debug-environment.py
./scripts/install-linux.sh --configuration Debug --apk downloads/apks/<指定验证包>-debug.apk --no-launch
```

也可在Debug安装时显式增加--prepare-debug-cache，先部署预置资源再安装主APK。主机封装缓存位于downloads/debug-artifact-splits；固定rootfs来源为downloads/archlinuxarm/，补丁为所选配方workspace/final/，空间场景为downloads/pico-firmware-environments/published/<场景版本>/<fileName>。空间场景使用与发布见[沉浸场景](desktop/SPATIAL-ENVIRONMENTS.md)及[GitCode制品管理](GITCODE.md)。

按需使用预置材料时会复制到本应用私有目录。缓存清理不包括静态资源APK，移除预置材料需在系统中卸载“SpatialStudio 调试缓存”。

## 下载调度与进度

下载与Guest写入使用独立调度，默认初始化下载队列同时只传输一个文件。队列只包含本次确实需要的补丁，缓存按成品和分卷SHA-256去重；重复请求合并，不启动多个SRT或并发补丁安装事务。

| 阶段 | 本地操作 | 后台下载 |
|---|---|---|
| 首次取得rootfs | 等待镜像下载与校验 | 只下载rootfs，不下载补丁 |
| rootfs安装 | 解包、复制、基础配置及发布 | 开始按安装顺序下载所需补丁 |
| 安装补丁N | 本地执行及后置检查 | 下载后续所需补丁 |
| 到达未下载完的补丁 | 暂停该包执行 | 显示当前补丁的真实下载进度，完整校验后继续 |
| 已有有效rootfs | 确认版本及更新路径，有更新时从「设置 → 关于」发起 | 同意后先查完整缓存，再取得所需补丁；版本相同或更高不下载也不降级 |

已完成的分卷复用前核验大小和SHA-256；未完成卷按服务端Range/ETag约束续传，服务端不支持或内容变化时重下该卷。大小和摘要错误的数据不能作为有效缓存。下载、组装和安装所需空间预先估算，包含各卷、完整归档、展开负载和staging共存峰值；不足时停止，不删除用户文件腾空间。

progress.json声明稳定操作id和中英文说明，begin/done/skip必须对应真实结果。下载显示已收字节/总字节及当前卷数；下载后的校验、组装及解包统一显示“正在准备安装”，不展示进度条、字节数或百分比，内部仍按实际操作顺序执行。基础镜像提取保留真实字节进度，不以匀速计时伪造百分比。面板保留“安装或升级期间，请勿关闭应用”的普通字重次要文字说明。后台下载状态和当前安装状态分别维护，阶段切换复用同一个下载任务及进度，不重复请求或把下载完成当作安装完成。

下载失败只阻塞依赖该成品的安装，不把前置本地操作写成失败或成功更新。补丁安装失败立即停止后续安装并暂停无必要的预取，保留最后成功版本；取消后不启动新下载或新安装。传输缓存续传不授权自动重放中断的安装事务。

下载失败后保留当前页面和诊断，不用清数据处理连接故障。`artifact_transfer`按`download_id`、成品SHA、卷号及来源序号记录连接、响应、重定向、校验/发布及失败；`source_host`是原候选，`host`是当前请求主机，`phase`、HTTP状态、长度、请求偏移、实收字节、耗时和异常类别用于区分来源拒绝、TLS/DNS/超时与本地写入。初始化失败事件以同一`download_id`关联`run_id`；全来源失败仍保留原始错误链。日志不含完整URL/签名参数、请求头、正文或异常message，不关闭校验获取“成功”；传输失败本身不证明Linux树损坏。

## 本地顺序执行与版本提交

已完成引导后，启动时只读核对通用环境版本和连续性记录。发现可用更新会弹出确认框，选择「立即更新」才开始下载、安装及记版。选择「稍后」或关闭弹窗后仍使用当前环境；无需退出，可在「设置 → 关于 → 运行环境更新」查看版本并重新确认。没有可用更新时，不弹窗也不显示入口。版本异常或安装中断仍按准入规则拒绝，不借确认弹窗补写或重置记录。

每个补丁完整下载、各卷及整体校验并安全解包后才能执行。Host 准备本地 `file` 仓库，定向事务按需执行 `pacman -S --needed`。受管安装不校验内部包或数据库签名，不导入仓库公钥，不执行 `-Sy`、`-Su`、`-Syu`，不回退远程镜像。缺少必需文件、依赖或后置检查失败即停止。下载归宿主下载器，Guest安装脚本不承担网络下载。

每项操作声明稳定组件身份、固定目标版本、受管范围、配置保留规则及后置检查。沿同一SRT会话串行执行，保留用户HOME、已装应用数据、配置、非受管文件及主动卸载的可选应用选择。不创建旧版本备份，不自动回滚、降级、补偿或恢复旧环境。

版本文件固定为Guest的/etc/spatialdesktop/.environment-version，必须是预期路径下最多512字节的普通文件，不跟随符号链接。使用UTF-8、LF、无BOM并保留末尾换行；旧三行格式直接兼容，第三行是通用版本，明确安装Wine后追加独立的wine=日期版本行。查询只解释目标版本位置，修改只替换目标行，其它行逐字节保持，文件以原子替换方式发布：

```text
请不要删除或修改本文件，否则将影响系统升级
Please do not delete or modify this file, otherwise system upgrades will be affected.
261214
```

Host在Guest外分别保存通用和Wine最后成功版本与pending事务。文件缺失、公共声明/编码或路径异常时拒绝更新；某条能力版本值缺失、修改、未知或与自己的Host记录不一致时，只停止对应链及其预取，不补写或重置，其它版本行保持。字体、通用GPU和IME等基础供给受通用版本准入，不借另一能力改写目标版本。全新环境在基础rootfs安装事务成功后建立基线版本，所选补丁完成前不宣称整体准备就绪。基线记录写入后必须立即复读；目录刷新后、整体成功前必须重新检查规范版本文件、Host记录及APK目标版本。进度步骤被跳过不代表目标已满足；版本准入拒绝或目标未达到应明确报告准备未完成，不以跳过数量伪造成功，也不自动补写版本或覆盖现有环境。

每包执行及后置检查成功后才原子提交对应版本，版本文件与Host记录通过事务日志协调。执行中检测到版本文件被改动时不覆盖用户选择。失败或中断保留最后成功版本和可诊断状态，不自动续跑安装；后续处理由用户决定。

## 覆盖包与发布验收

完整覆盖补丁的运行验收必须证明从正式APK配置代表的每个支持起点、全新基线、用户变体及中断状态执行后达到目标语义并保留用户数据，不凭声明推断任意脚本等价。构造中的覆盖记录绑定完整成品摘要并标pending；用户明确要求的单包Debug构造可先切换选择清单，静态编译不依赖伪造运行证据。Android Release装配以--require-verified-coverage核对全部支持起点的passed证据，缺项拒绝；本轮不安排Release。替代关系不改变基础rootfs，发布新版本后才移除旧配方的当前引用，远端旧附件仍按独立清理审核执行。

发布验收覆盖镜像切换及SHA拒绝、分卷缺失/错序/损坏/续传、断网及低空间、预取与本地安装重叠、下载等待进度、逐包记版、失败停止及用户数据保留。静态检查、编译、安装、运行和管理员验收分别记录；未实现或未执行的范围保持待办或待验证。

## Wine独立能力补丁

Wine 使用 `versions/wine-patches.json` 独立选择版本路径，补丁目录及 ID 为 `wine-YYMMDD[-N]`，版本字段仍是 `YYMMDD[-N]`。[完整补丁 270101](../../environment-patches/wine-270101/README.md)供 Debug 和正式版使用，首装、从 [261229-1](../../environment-patches/wine-261229-1/artifact.json) 或 [261215](../../environment-patches/wine-261215/artifact.json) 升级均只下载该包。仅明确指定 `-PlocalWine` 的 Debug 使用本地来源。[Wine 独立清单](../../AppCenterServer/docs/catalog-ota.md#wine-清单)按工作台版本维护。应用缺少能力、首页检测到旧版或关于页检查更新时，均须确认后才下载和执行补丁。补丁安装并复核运行库和启动器，APK 负责[切换版本及清理](../design/platform/APP-CENTER-INSTALL-REQUIREMENTS.md#55-wine初始化失败与重新初始化)，再刷新目录。通用环境更新不触发 Wine 更新。

两条链共用固定GitCode成品、完整分卷/整体校验、私有资源缓存、单Host传输队列和既有SRT本地执行入口。Wine首次确认后才向版本文件追加wine=260815未安装基线并建立自己的Host记录，不能据此视为Wine已安装；每包后置检查成功才提交自己的目标日期。公共声明和其它版本行原样保留，已有Wine记录缺失或异常时不重新初始化。

制作新 Wine 补丁仍从共享 local-script-v1 模板生成。`NEW` 为尚未使用的新版本，`SOURCE` 为实际支持的起点；不要复用已发布的版本或标签。

```bash
python3 scripts/new-environment-patch.py --capability wine --version "$NEW" --source "$SOURCE" --step wine-runtime --title-zh 更新Wine运行能力 --title-en 'Update Wine runtime' --installation-bytes 2147483648
```

完成真实apply/verify和成品制作后，按固定wine前缀发布最终包；普通APK编译不运行这些制作步骤：

```bash
python3 AppCenterServer/scripts/publish-artifact.py --file "environment-patches/wine-$NEW/workspace/final/wine-environment-patch-$NEW.tar" --tag "patches-wine-$NEW" --descriptor "environment-patches/wine-$NEW/artifact.json" --patch-version "wine-$NEW"
```

Wine成品不包含游戏、用户prefix、存档、凭据或诊断观察器。应用通过APK本地prerequisites声明前置能力，成功安装能力后关闭对话框，按应用中心的前置能力流程继续原应用安装。能力及游戏安装的全新环境、升级、中断和实际运行结果独立验收。
