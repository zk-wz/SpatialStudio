# 补丁制作与APK构建

本指南规定固定rootfs、环境补丁制作与发布、APK下载清单及设备安装。补丁目录为[environment-patches/](../../environment-patches/)，选择入口为[versions/environment-patches.json](../../versions/environment-patches.json)。实现与验收状态见[Phase 8](../progress/phases/phase-8.md)。

## 固定基础rootfs

普通用户的首次安装永久使用同一份Arch Linux ARM AArch64原始镜像。基础身份由[versions/manifest.json](../../versions/manifest.json)统一记录，APK升级、环境补丁或上游滚动更新均不改变这些值，也不触发重制基础镜像。

| 字段 | 固定值 |
|---|---|
| rootfsVersion | `20260815` |
| baselineVersion | `260815` |
| 原始归档 | `ArchLinuxARM-aarch64-42a4eeaa038994ff.tar.gz` |
| 原始大小 | `829367415`字节 |
| 原始SHA-256 | `42a4eeaa038994ffd31fa173256ef2f0ef511358eeb41b9ea1f8626391b9b319` |

[Arch Linux ARM官方页面](https://archlinuxarm.org/about/downloads)用于说明镜像出处。设备下载清单必须提供多条国内可用的固定镜像直链，每条都返回上述同一份归档；按配置顺序尝试，连接、传输或大小/摘要校验失败时自动换下一条，全部失败则明确报告并保留重试入口。禁止因镜像不可用而接受其他内容、修改预期SHA-256或改用新的基础版本。

普通pacman软件仓库地址不能充当rootfs下载地址。候选镜像在versions/rootfs-download.json登记；南大、北外和哈工大公开归档均按固定大小及SHA-256核验，公共latest文件名可能指向其他字节，内容不匹配时必须继续换源，不能更新预期摘要。versions/rootfs-artifact.json登记GitCode中长期保留的原始归档，作为列表末尾的最终保底；大陆无VPN的目标设备网络仍需实际验收。

APK仅编入镜像直链、大小、摘要、版本和归档格式，不包含rootfs归档。启动先检查已安装状态：有效环境直接复用；未安装时下载到私有临时文件，完整校验成功后进入staging安装及原子发布。失败或中断状态不能视为未安装而覆盖现有目录，已有环境的版本文件异常也不能触发重新初始化。高级用户可自行在终端执行系统升级命令；该操作不改变产品的基础镜像定义，不自动重置用户环境，也不能据此宣称补丁和应用兼容已通过。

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

## 下载调度与进度

下载与Guest写入使用独立调度，默认初始化下载队列同时只传输一个文件。队列只包含本次确实需要的补丁，缓存按成品和分卷SHA-256去重；重复请求合并，不启动多个PRoot或并发补丁安装事务。

| 阶段 | 本地操作 | 后台下载 |
|---|---|---|
| 首次取得rootfs | 等待镜像下载与校验 | 只下载rootfs，不下载补丁 |
| rootfs安装 | 解包、复制、基础配置及发布 | 开始按安装顺序下载所需补丁 |
| 安装补丁N | 本地执行及后置检查 | 下载后续所需补丁 |
| 到达未下载完的补丁 | 暂停该包执行 | 显示当前补丁的真实下载进度，完整校验后继续 |
| 已有有效rootfs | 确认版本及更新路径 | 立即下载所需补丁，版本相同或更高不下载也不降级 |

已完成的分卷复用前核验大小和SHA-256；未完成卷按服务端Range/ETag约束续传，服务端不支持或内容变化时重下该卷。大小和摘要错误的数据不能作为有效缓存。下载、组装和安装所需空间预先估算，包含各卷、完整归档、展开负载和staging共存峰值；不足时停止，不删除用户文件腾空间。

progress.json声明稳定操作id和中英文说明，begin/done/skip必须对应真实结果。下载显示已收字节/总字节及当前卷数；下载后的校验、组装及解包统一显示“正在准备安装”，不展示进度条、字节数或百分比，内部仍按实际操作顺序执行。基础镜像提取保留真实字节进度，不以匀速计时伪造百分比。面板保留“安装或升级期间，请勿关闭应用”的普通字重次要文字说明。后台下载状态和当前安装状态分别维护，阶段切换复用同一个下载任务及进度，不重复请求或把下载完成当作安装完成。

下载失败只阻塞依赖该成品的安装，不把前置本地操作写成失败或成功更新。补丁安装失败立即停止后续安装并暂停无必要的预取，保留最后成功版本；取消后不启动新下载或新安装。传输缓存续传不授权自动重放中断的安装事务。

## 本地顺序执行与版本提交

每个补丁完整下载、各卷及整体校验并安全解包后才能执行。执行只读本地已验证的包、数据库和公钥，Host准备本地file仓库，定向事务使用pacman -S --needed；不执行-Sy/-Su/-Syu，不回退远程镜像，不自动取钥。缺少文件、依赖、公钥或后置检查失败即停止。下载归宿主下载器，Guest安装脚本不承担网络下载。

每项操作声明稳定组件身份、固定目标版本、受管范围、配置保留规则及后置检查。沿同一PRoot会话串行执行，保留用户HOME、已装应用数据、配置、非受管文件及主动卸载的可选应用选择。不创建旧版本备份，不自动回滚、降级、补偿或恢复旧环境。

版本文件固定为Guest的/etc/spatialdesktop/.environment-version，必须是预期路径下最多512字节的普通文件，不跟随符号链接。使用UTF-8、LF、无BOM，严格三行并保留末尾换行：

```text
请不要删除或修改本文件，否则将影响系统升级
Please do not delete or modify this file, otherwise system upgrades will be affected.
261102-1
```

Host在Guest外保存最后成功版本与规范文件内容。已有文件缺失、被修改、格式错误、版本未知或与Host记录不一致时，跳过全部更新和相应补丁预取，不补写、不重置；字体、GPU、IME等启动供给也不能绕过该选择。全新环境在基础rootfs安装事务成功后建立基线版本，所选补丁完成前不宣称整体准备就绪。基线记录写入后必须立即复读；目录刷新后、整体成功前必须重新检查规范版本文件、Host记录及APK目标版本。进度步骤被跳过不代表目标已满足；版本准入拒绝或目标未达到应明确报告准备未完成，不以跳过数量伪造成功，也不自动补写版本或覆盖现有环境。

每包执行及后置检查成功后才原子提交对应版本，版本文件与Host记录通过事务日志协调。执行中检测到版本文件被改动时不覆盖用户选择。失败或中断保留最后成功版本和可诊断状态，不自动续跑安装；后续处理由用户决定。

## 覆盖包与发布验收

完整覆盖补丁必须证明从正式APK配置代表的每个支持起点、全新基线、用户变体及中断状态执行后，与参考补丁链具有相同目标语义且保留用户数据。缺少证据时保留必要补丁路径；不凭声明推断任意脚本等价。替代关系影响选择清单，不改变基础rootfs，不覆盖已发布成品。

发布验收覆盖镜像切换及SHA拒绝、分卷缺失/错序/损坏/续传、断网及低空间、预取与本地安装重叠、下载等待进度、逐包记版、失败停止及用户数据保留。静态检查、编译、安装、运行和管理员验收分别记录；未实现或未执行的范围保持待办或待验证。
