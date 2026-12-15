# 补丁制作与APK构建

制品策略遵循[制品检查规则](ARTIFACT-VALIDATION.md)：只有补丁下载后比较APK固定摘要；普通应用制作、上传和安装不签名、不验签、不做哈希比较。旧GitCode应用包无需重传。

本指南规定固定rootfs、环境补丁制作与发布、APK下载清单及设备安装。补丁目录为[environment-patches/](../../environment-patches/)，选择入口为[versions/environment-patches.json](../../versions/environment-patches.json)。实现与验收状态见[Phase 8](../progress/phases/phase-8.md)。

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

APK仅编入镜像直链、大小、摘要、版本和归档格式，不包含rootfs归档。启动先检查已安装状态：有效环境直接复用；首次点击“开始”直接创建用户，再查找完整本地材料或下载到私有临时文件，完整下载后进入staging安装及原子发布。失败或中断状态不能视为未安装而覆盖现有目录，已有环境的版本文件异常也不能触发重新初始化。高级用户可自行在终端执行系统升级命令；该操作不改变产品的基础镜像定义，不自动重置用户环境，也不能据此宣称补丁和应用兼容已通过。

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

制作 261215 通用更新：在锁定的构建镜像内执行 `scripts/build-mesa-linux.sh`、`scripts/fetch-xkbdata-linux.sh`，将 `gpu-mesa.tar.zst`、`xkb.tar.zst`、`mesa-26.3.2.tar.xz`、`xkeyboard-config-2.49.tar.gz`、`yay_13.1.0_aarch64.tar.gz`、`yay_13.1.0_LICENSE` 放进同一个缓存目录。来源和摘要见 `versions/manifest.json`。运行 `python3 environment-patches/261215/build.py --cache <目录>`。Wine 单独使用 `bash environment-patches/wine-261215/build.sh`，两个产物分别在各自的 `workspace/final/`。

先在隔离安装标识验证，正式发布仍用 `AppCenterServer/scripts/publish-artifact.py` 及匿名下载复核。两份 `artifact.json` 都落盘并核对后，通用清单 `knownVersions` 追加 `261215`、`selectedPatches` 追加 `261215`；Wine 清单 `knownVersions` 追加 `261215`、`selectedPatches` 改为 `["wine-261215"]`。两者 `targetVersion` 均改为 `261215`，再运行 `python3 scripts/initial-software/prepare.py --require-verified-coverage` 并重新制作组件。未发布前不得填写推测的下载地址，也不要把工作区成品装入 APK。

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
2. 生成包含全部安装脚本或固定执行计划、progress.json、组件、软件包、签名、数据库、公钥和依赖的最终补丁归档。设备不现场编译，不靠执行脚本临时联网取包或取钥。
3. 检查归档结构、成员安全、版本和依赖，记录最终成品的实际字节数和SHA-256；运行验证另按当前会话授权执行，未验范围如实保留。
4. 按[GitCode制品管理](GITCODE.md)发布最终成品；超过发布阈值时先按完整归档字节分卷，再上传所有卷。
5. 匿名完整下载核对各卷及整体摘要，将直链和完整下载元数据写入配方内artifact.json并提交Git。其他开发者直接引用该清单构建APK，无须制作该补丁。

已发布成品以版本、直链、大小和完整SHA-256标识，不覆盖同版本内容。内容变化需新补丁版本；下载时使用发布摘要验证所取字节，不要求不同开发机重建相同字节。

## 补丁元数据与下载清单

patch.json至少声明schemaVersion、id、version、supportedSourceVersions、supersedesVersions、artifactFormat、effects及覆盖证据引用。目录名、id、version和安装计划版本必须一致。supportedSourceVersions描述实际可执行起点，不能仅靠版本数值推测跨版兼容；覆盖声明必须有对应验证证据。

artifact.json记录schemaVersion、补丁id和version、完整归档fileName/format/size/sha256，以及有序parts数组。每卷记录index、offset、fileName、size、sha256和urls；urls是相同卷的备用镜像，parts是必须全部取得并按顺序拼接的不同字节段。未分卷也使用一项parts，完整元数据进入APK并由其发布身份固定。共享字段、大小阈值和命名统一见[分卷下载契约](GITCODE.md#分卷与下载清单)。

环境补丁还必须记录overlayExpandedBytes和installationBytes；前者为初始覆盖层展开大小，后者为包安装、组件展开和本地复制的保守额外空间预算。预算从本机最终成品计算并随artifact.json固定，下载及写入前用于空间准入，不代表设备实测峰值。

补丁自身的安装计划及进度声明必须包含在最终归档中，并与APK编入的身份、版本和格式匹配。补丁脚本只接受固定结构化参数，不从远端元数据接收任意命令文本。环境兼容使用固定rootfs版本、日期环境版本、runtime、架构和真实包依赖判断；成品SHA-256用于传输完整性，不用作跨开发机环境兼容身份。

## APK选择与构建

开发者通过versions/environment-patches.json明确指定baselineVersion、targetVersion、knownVersions和selectedPatches。baselineVersion固定为260815；selectedPatches按目标版本升序列出本APK支持路径需要的补丁。正式APK对应的选择配置保存在versions/environment-patch-releases/，绑定所引用成品清单。

构建只读取配置、patch.json和artifact.json，校验日期版本、唯一性、顺序、完整直链、大小、SHA-256、分卷连续性及受支持起点到目标的可达路径。已有有效发布清单时直接生成APK下载元数据，不执行补丁制作脚本，不下载rootfs或补丁，不要求制作缓存，也不把这些归档、展开负载和可由补丁取得的guest-base、预装应用或组件重复打入APK。

缺失、过期或无效的发布清单应明确指出文件和字段并停止构建，由维护者显式制作发布。不得在普通APK构建中自动制作、上传、更新远端附件或使用本地大包兜底。项目自身Android/Host/Guest代码的必要编译照常执行；项目编译依赖由工具链与正常依赖配置管理，不强制通过补丁制作材料取得。

项目ARM编译头文件和库使用独立sysroot，首次缺少时显式运行`bash scripts/prepare-arm-sysroot-linux.sh`。该工具只读取固定最终rootfs及补丁成品，准备本机编译依赖，不制作补丁、不发布中间材料；普通APK构建只检查并复用已准备的工具链。完成本机配置后，Debug编译与模块边界检查使用：

```bash
source scripts/lib/linux-common.sh
configure_java_proxy
bash SpatialStudio/gradlew -p SpatialStudio :app:assembleDebug checkModuleBoundaries --console=plain
```

构建静态检查APK中的rootfs镜像和补丁清单与所选配置一致，并确认不含这些归档或负载。安装使用`./scripts/install-linux.sh --configuration Debug --no-launch`；启动、初始化和运行验证按[根目录第4节](../../AGENTS.md#4-修改安装与测试分工)执行。

## 可写共享资源缓存

rootfs、最终补丁和虚拟环境使用统一缓存。在“设置→文件→本机文件访问”授予本应用所有文件访问权限后，“下载资源缓存”开关、已用空间和清理按钮才会显示；默认开启的缓存功能会迁移已有下载材料，无需再次选择或授权目录。首次初始化期间未授权时使用应用私有下载空间。初始化完成后点击“开始使用空间工作台”，首页显示权限说明，选择“去授权”可打开同一授权页面。初始环境及补丁成功提交后释放本次首装的下载归档及对应分卷和断点材料。

所有SpatialStudio应用统一使用主共享存储的Documents/SpatialStudio/Resources-v1目录，实际绝对路径显示在设置中。普通版、不同applicationId的调试包和Release各自授予本机文件访问权限一次即可共用；权限以系统实时查询为准，不保存已授权布尔值。应用只管理此目录中符合资源协议的文件，不扫描用户文档或读取其它应用私有数据。

取得资源时先核对本应用完整缓存，再查共享目录，Debug可继续读取已安装的可选预置资源包，未命中才按固定HTTPS来源下载。只有补丁下载字节与APK固定摘要比较；rootfs、空间场景及其他资源不比较摘要，缓存和解包后的成员也不重算摘要。缓存按存在、长度及状态处理，保留正常归档格式和路径边界；共享副本以pending写入，完成长度处理后原子改名为artifact，未完成文件不能参与复用。

授权后以及后续下载使用结束时，自动将已有完整材料复制到共享目录，核验成功后删除可安全移除的本地副本和对应下载中间文件。正在初始化或更新Linux环境时延后清理；虚拟环境的当前候选、加载中和使用中Bundle保留，取消、失败或退出Full进入空闲后再清理。新消费者会等待正在进行的迁移，不因缓存维护而直接安装失败。移动减少的是重复副本占用，仍保留一份可复用的共享材料。

空间不足、权限撤销、复制或校验失败时保留未迁移的本地成品；关闭“下载资源缓存”会停止后续迁移、写回和本地副本清理，已有文件保留。有文件访问权限时，关闭开关后仍可只读复用已校验的共享材料，新取得的私有副本保持本地。重新开启会继续检查尚未迁移的缓存；设置格式未知或不可写时不自动迁移。

Debug可按需读取既有只读预置材料，设置不展示预置包或共享协议的内部信息。只读APK不能通过缓存清理释放，原目录文件保留。普通应用卸载不删除公共缓存目录；重装后重新授予本机文件访问权限即可复用。

授权后显示“资源缓存”标题和一句“保留已下载资源，避免重复下载。”，下方提供“下载资源缓存”开关、已用空间和“清理缓存”；不显示缓存过程进度、目录、文件名或跨应用实现。清理需确认，按快照只删除仍匹配的受管缓存，安装或场景正在使用的文件保留，不触及Linux环境、HOME、凭据或用户文件。

开启缓存且已授权时，每次应用启动会后台核验完整缓存，清理本协议中无人写入的未完成副本和本应用的解包/导入临时文件，再从保留的完整本地材料重建。写入使用跨进程文件锁，其他应用正在写入的文件不清理；旧版无锁标记的临时文件保留供显式清理，不能根据时间猜测其是否仍被使用。尚无完整源文件的资源不自动全量预取，正常使用时按既有路径取得。

## Debug跨验证包共享缓存

可选的“SpatialStudio 调试缓存”是无代码静态资源包，包名为com.zkwz.spatialstudio.debugcache；公开rootfs、最终补丁和空间场景各占一个无压缩asset split。Debug通过PackageManager.getResourcesForApplication在自身进程读取，不启动其它应用。它只能作为只读预置或迁移来源，运行时新下载的材料写入上节的共享目录，不写入已安装APK。

普通Debug安装不依赖预置资源包，不封装或上传大文件。需要预置时显式执行下列命令；工具只使用本机已有且大小/SHA-256正确的最终成品，缺失或无效时停止，不自动下载或制作补丁。

```bash
python3 scripts/seed-debug-environment.py
./scripts/install-linux.sh --configuration Debug --apk downloads/apks/<指定验证包>-debug.apk --no-launch
```

也可在Debug安装时显式增加--prepare-debug-cache，先部署预置资源再安装主APK。主机封装缓存位于downloads/debug-artifact-splits；固定rootfs来源为downloads/archlinuxarm/，补丁为所选配方workspace/final/，空间场景为downloads/pico-firmware-environments/published/<场景版本>/<fileName>。空间场景使用与发布见[沉浸场景](SPATIAL-ENVIRONMENTS.md)及[GitCode制品管理](GITCODE.md)。

按需使用预置材料时会复制到统一缓存目录；资源缓存的占用与释放不包括静态资源APK，移除预置材料需在系统中卸载“SpatialStudio 调试缓存”。卸载主应用或清理其数据不删除独立资源包，也不删除共享目录。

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

已完成引导后，启动时只读核对通用环境版本和连续性记录。只有发现可用更新时，「设置 → 关于」的版本信息下方才显示「运行环境更新」及当前版本和目标版本。点击后选择「立即更新」才开始下载、安装及记版；选择「稍后」保留现状，可在同一位置重新发起。版本异常或安装中断仍按准入规则拒绝，不借确认弹窗补写或重置记录。

每个补丁完整下载、各卷及整体校验并安全解包后才能执行。执行只读本地已验证的包、数据库和公钥，Host准备本地file仓库，定向事务使用pacman -S --needed；不执行-Sy/-Su/-Syu，不回退远程镜像，不自动取钥。缺少文件、依赖、公钥或后置检查失败即停止。下载归宿主下载器，Guest安装脚本不承担网络下载。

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

Wine使用versions/wine-patches.json独立选择版本路径，补丁目录及ID为wine-YYMMDD[-N]，版本字段仍是YYMMDD[-N]。当前只选[Wine 完整包](../../environment-patches/wine-261214-1/README.md)，从未安装基线执行运行库、启动器两组操作与后置检查，再由 Host 记版和刷新目录；只在用户确认额外能力安装或升级时下载和执行。系统初始安装和通用更新不加入Wine队列。

两条链共用固定GitCode成品、完整分卷/整体校验、共享资源缓存、单Host传输队列和既有SRT本地执行入口。Wine首次确认后才向版本文件追加wine=260815未安装基线并建立自己的Host记录，不能据此视为Wine已安装；每包后置检查成功才提交自己的目标日期。公共声明和其它版本行原样保留，已有Wine记录缺失或异常时不重新初始化。

制作新Wine补丁仍从共享local-script-v1模板生成，例如：

```bash
python3 scripts/new-environment-patch.py --capability wine --version 261214-1 --source 260815 --step wine-runtime --title-zh 更新Wine运行能力 --title-en 'Update Wine runtime' --installation-bytes 2147483648
```

完成真实apply/verify和成品制作后，按固定wine前缀发布最终包；普通APK编译不运行这些制作步骤：

```bash
python3 AppCenterServer/scripts/publish-artifact.py --file environment-patches/wine-261214-1/workspace/final/wine-environment-patch-261214-1.tar --tag patches-wine-261214-1 --descriptor environment-patches/wine-261214-1/artifact.json --patch-version wine-261214-1
```

Wine成品不包含游戏、用户prefix、存档、凭据或诊断观察器。应用通过APK本地prerequisites声明前置能力，成功安装能力后关闭对话框，按应用中心的前置能力流程继续原应用安装。能力及游戏安装的全新环境、升级、中断和实际运行结果独立验收。
