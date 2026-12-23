# SpatialStudio 项目协作约定

对本项目进行任何修改前，必须自动读取并应用[开发校验决策 skill](.agents/skills/development-validation-policy/SKILL.md)，无需用户专门指定。新增功能不得擅自加入防御性校验；认为必要时先说明检查内容、拒绝条件及影响并取得用户明确确认。已有校验默认保留，不能因无法确认历史原因而自行删除、放宽或绕过，它可能是用户在其他会话或过去修改中明确要求的。只有用户明确指定时才变更相应范围，不把新增校验限制解释为清理历史校验的授权。

## 构建与交付速查

- **先看[当前版本与兼容性](README.md#当前版本与兼容性)。** 1.0 已发布。1.1 保留用户数据与旧版附件；[资源缓存](docs/guides/PATCH-AND-APK-BUILD.md#私有资源缓存)只写私有目录，旧公共缓存只读。[环境补丁](docs/guides/PATCH-AND-APK-BUILD.md#apk选择与构建)与[应用中心 OTA](docs/design/APP-CENTER-OTA.md)独立更新。
- **改 APK：** 在仓库根按[首次配置](README.md#首次配置)选择 Docker 或原生 Linux。仓库自带 `./sbk` 引导器，自动获取锁定的 [SpatialBuildKit](https://github.com/zk-wz/SpatialBuildKit)，不必另装。Docker 用 `./sbk debug checkModuleBoundaries`，原生用 `./sbk --local debug checkModuleBoundaries`，已自行准备工具链和编译输入也可[直接构建](docs/guides/CONFIGURATION.md#原生脚本构建)。安装见第 4 节。
- **改构建或排查 CI：** 先读 [GitHub Actions](docs/guides/VIBELAB.md#github-actions)。新增生成输入或资产时核对 [producer_inputs](spatial-build.toml)、快照映射和最终 APK 验包清单。**新增 Guest 头文件或链接库必须检查[锁定的 ARM sysroot](docs/guides/PATCH-AND-APK-BUILD.md#arm-编译输入)**，本机完整环境可能掩盖缺项。CI 自动重建组件，不会重制 sysroot。
- **获准推送后：** 按本次提交 SHA 查看 Android Actions 的构建和验包结果。失败报告首个错误，未完成明确说明；本机 Debug 成功不代替 CI 验包。推送代码不等于发布 GitCode、更新目录或送审。

## 核心规范

1. 在项目根目录使用 WSL2/Linux Bash，支持 Docker 和原生 Linux 构建，两者遵守相同的工具链版本、编译输入与验收要求。项目源码、下载与交付物留在项目内。
2. 本机参数只写入不提交的 `spatialstudio.local.toml`，设备操作统一经过 `scripts/adb-linux.sh`。
3. 改代码前先读当前进展、对应有效设计和已有任务；新增产品能力与重构维护正式设计及引用设计的Plan。用户要求修改或实施时，在同一轮完成必要调查、设计/Plan更新和实现，不以等待新会话为由停在方案；只有用户要求分析或规划时才只做对应工作。关键技术改动先核对官方资料与已有真机证据。
4. 保持单 SRT 会话、单 Smithay 合成器和 GPU 主路径。
5. 默认按静态分析、代码修改、Debug 构建、安装及交用户手动测试的流程进行；安装使用 `--no-launch`，不自动启动应用或执行动态测试。只有用户在当前会话明确授权 Agent 测试时才执行测试，具体边界按第 4 节执行。Release 仅在用户当轮明确要求时安排。
6. 不记录凭据、输入正文和文件正文；机器信息、缓存与本地状态不进入 Git。
7. 按模块完成静态检查并交接待用户测试项；用户明确要求整理工作时才提交，范围按第 8.1 节执行，未明确要求不 push。
8. 公共规则先于分项操作；每条 Bash 命令和每个正文段落写在一行，由阅读器自动折行。
9. 应用中心完整下载归档及分卷必须携带服务随直链返回的SHA-256；客户端下载及完整缓存复用后、解包前比较，不匹配或预期摘要缺失则停止，不提交包事务。预期摘要不固化到APK，不恢复目录签名、环境版本绑定、内部包或已安装文件的摘要检查。通用/Wine补丁继续对照APK固定摘要；rootfs、字体、空间场景和内置组件不设摘要门槛。旧GitCode应用不重制、不重传，只补下载元数据。Android平台APK签名及其他已有检查保持。详见[制品检查规则](docs/guides/ARTIFACT-VALIDATION.md)。
10. 改持久格式前先区分[已发布版本](docs/guides/GITCODE.md#保护旧客户端)和仅开发版。已发布用户的环境、HOME、存档、设置及原始文件须可继续使用；仅开发版格式不额外做兼容层。不以卸载或清数据代替升级。

## 1. 项目定位

SpatialStudio 在 PICO Swan（Android 16/API 36、arm64-only）上运行 Linux 空间应用。早期真机基线为 PICO OS 6.2.0，后续已有 6.3.0 记录；按[验证索引](docs/research/device-validation.md)区分各项证据的固件，不把 SDK 版本当作固件版本。Android/PICO 承担宿主显示、输入和生命周期；独立 SRT 中的 Arch Linux ARM 通过 Smithay/Wayland 将 Linux 顶层窗口映射为 Shared Space 的 Planar WindowContainer。

默认技术基线：

- `SpatialStudio/` 是唯一 Android/PICO Gradle 根工程。APK 版本以[项目清单](versions/manifest.json)为准，Spatial SDK BOM 与[版本目录](SpatialStudio/gradle/libs.versions.toml)保持一致。
- 单APK，使用 [Spatial Runtime](docs/design/LINUX-RUNTIME.md) 作为唯一 Linux 运行时；基础rootfs永久固定为versions/manifest.json中的Arch Linux ARM AArch64 20260815及其原始摘要。APK仅携带国内镜像和补丁成品下载清单；设备只对补丁下载字节比较APK固定摘要，其他资源按传输与归档格式处理。
- Smithay/Wayland 为显示主线，X11 仅通过后续可选的 rootless XWayland 兼容。
- Guest Vulkan 使用 Turnip/KGSL，OpenGL 使用 Zink→Turnip；Host 使用 Android vendor GPU 输出 PICO Surface。
- 默认 Linux buffer 为 1920×1080；主窗口开启毛玻璃，Linux 内容窗口关闭。
- Android Studio、PICO Spatial Editor/Emulator 均为可选工具，不作为命令行构建、CI 或真机 Gate 的硬依赖。

| 术语 | 含义 |
|---|---|
| Host / 宿主 | Android/PICO 一侧 |
| Guest / 客体 | SRT 中的 Arch Linux ARM 及应用 |
| Gate | 阶段必须满足的验证条件 |
| Smoke | 发现基础故障的快速检查 |
| Probe / 探针 | 回答特定技术问题的诊断工具 |

## 2. 协作与执行环境

### 2.1 语言与工具

- 内部思考用英文；与用户交流、提交说明和项目文档用简体中文。
- 以本仓库约定为准，不绑定特定 coding agent，不要求每轮通读全库或执行工具专属开场流程。
- 用户明确因上班时段或模型计价要求暂停子代理后，不启动或复用任何子代理，直到用户明确恢复；不自行按钟点、时区或任务复杂度解除限制。
- 使用 Scout/Sonic 时，代码与算法终审由主代理亲自完成，不另开审计代理；同轮相关调研或执行优先合并成一个完整工作包交给同一个代理，提高上下文与缓存命中，不为小任务单独开代理。只有独立大工作量确有收益时再拆分；构建、设备验证和最终集成默认由主代理完成。

### 2.2 命令行环境

- [默认构建](README.md#首次配置)由 SBK 管理容器工具链、SDK/NDK 和缓存，不要求宿主安装 Android SDK 或 pacman。仅已配齐工具链的 Linux 主机使用[自部署](docs/guides/CONFIGURATION.md#全局编译工具链)。不要直接改容器内的源码副本或快照。
- ARM 编译输入按 `spatial-build.toml` 获取；日常构建不制作 rootfs、环境补丁或应用合集，不修改宿主包数据库或密钥环。
- 本机覆盖项从 `spatialstudio.local.toml` 读取，标准工具链环境变量与 PATH 用于全局自动发现，Git 只分发参考配置。不得硬编码机器路径、设备序列号或 ADB 地址/端口；业务配置不得使用散落环境变量绕过 schema。
- [设备连接](docs/guides/CONFIGURATION.md#adb-连接)由宿主提供。WSL2 使用 Windows USB 时走 SBK 的 `wsl-adb`，不改防火墙。正式入口禁止调用 Windows PowerShell 或 `cmd.exe`。
- 后台脚本使用绝对工具路径或自行探测，不依赖交互终端的 PATH。
- 浏览器自动验证显式使用无头模式（如 `headed: false`），不以有界面浏览器或图形包装器作为失败回退，不为浏览器验证安装宿主图形库。关闭标签页后须核对本轮启动的浏览器进程已退出；遗留进程只按核实的实例/PID关闭，不批量终止用户浏览器。

### 2.3 文件、依赖与缓存

| 内容 | 项目内位置与要求 |
|---|---|
| 临时验证文件 | `tmp/`；及时清理不再使用的日志、探针和脚本 |
| 用户存档备份 | `user-backups/`；Git忽略的持久用户数据，不属于临时/下载/构建缓存，不得随清理删除；按各备份的本地说明确认来源与目标，仅在用户要求恢复时写回 |
| 持久凭据与密钥 | `.secrets/`；Git忽略，文件0600、目录0700，令牌/签名私钥/开发证书及密钥环不得放在tmp或构建清理目录，独立备份 |
| 大文件下载 | `downloads/`；不提交下载内容 |
| 项目专用工具与构建域 | `tools/`；全局工具不复制进项目，不提交工具产物 |
| 平台上游源码 | `upstream/`；Smithay 使用 submodule，补丁放 `upstream/patches/`，tarball 缓存不提交 |
| 应用构建文件 | `AppCenterServer/apps/<应用或套件>/workspace/`；下载、源码、sysroot、编译与产物均留在该目录，不提交 |
| Android/PICO 工程 | `SpatialStudio/` |
| 项目文档 | 根目录只保留 `README.md` 和 `AGENTS.md`；中文操作指南放在 `docs/guides/`，目标设计与重构规格放在 `docs/design/`，本机插件生成的 Agent 指令放在 `docs/agent-context/`，研究与进展保留各自目录；项目文档全量提交，本机插件指令沿用安装器管理的本地排除规则 |

- 共享工具及其标准用户缓存可以位于项目外；项目专用下载、源码、产物和临时脚本留在仓库内，脚本中的项目路径使用相对路径。
- Git 跟踪文件不得包含项目外文件副本、本机绝对路径、设备序列号、IDE/SDK 安装位置或机器枚举结果。本机状态只放在项目内被忽略的配置或上述缓存目录。
- 入库的上游内容必须使用固定 URL/hash、submodule 或补丁流程；调研记录公开链接和独立结论，不复制项目外本机文件作为输入或证据。
- Mesa、Smithay 和第三方依赖锁定版本、commit/hash，记录许可证；补丁制作方法和源码修改进入 Git，不要求其他开发者复现补丁构建或取得制作机中间材料。
- 原始rootfs固定为20260815、829367415字节及SHA-256 42a4eeaa038994ffd31fa173256ef2f0ef511358eeb41b9ea1f8626391b9b319，统一由versions/manifest.json定义；APK或补丁升级均不修改、重制或滚动替换。APK编入多条返回相同字节的国内固定镜像直链，未安装时依次尝试，完整下载后才解包；已有环境不重装。软件仓库镜像不能冒充rootfs镜像，实际直链须在大陆无VPN网络验收；原始摘要作为来源记录，不作rootfs安装门槛。高级用户可在终端自行升级，不能据此改变产品初始基线或覆盖其环境。
- SRT guest 保持干净的 PATH、pkg-config 和 LD 配置，避免 Termux Bionic 头文件或库污染 Arch glibc。

## 3. 开发流程

### 3.1 按任务阅读

- 新产品能力或重构：先读[当前进展](docs/progress/progress.md)和 `docs/design/` 对应的有效产品/架构规格，再核对相关实现及遗留任务；空间桌面从[产品与交互设计](docs/design/SPATIAL-DESKTOP.md)和[Spatial Shell架构](docs/design/SPATIAL-SHELL.md)进入。
- 修 bug 或维护已有阶段任务：再读所属 `docs/progress/phases/phase-x.md`；不因文件名含Phase 6就认定当前开发仍停在第六阶段。
- 改架构、Gate 或范围：再读[路线图](docs/progress/roadmap.md)和相关调研，同步有效设计、实际任务及验收边界。
- 查真机事实：从[验证索引](docs/research/device-validation.md)进入对应分册；查技术结论按问题阅读 `docs/research/`，核实版本和证据，不凭标题修改验证状态。

权威优先级：目标设备 Release 真机证据 > PICO/Android/相关上游官方资料 > 可复现社区实现。冲突时按此核实并修正文档，不能因计划调整改写验证事实。文档维护位置见第 8.2 节。

### 3.2 开始编码前的调研

新增模块、依赖、GPU/窗口协议、Android/PICO 生命周期行为、rootfs/镜像/SRT 机制或性能优化前：

1. 定义具体问题、成功证据和停止线。
2. 查阅当前版本的一手资料，记录版本与链接，并复用已有真机结论。
3. 对照 Android 16/PICO XR 约束判断可行性，不套用普通 Linux DRM/KMS/systemd/桌面前提。
4. 结论影响产品语义、架构或范围时，同步有效设计、roadmap及相关任务；不要为了新需求自动延长旧阶段。

只研究会改变路线或阻塞下一阶段的关键问题；需要运行测试或真机实验的部分按第 4 节由用户手动执行，或在当前会话明确授权后由 Agent 执行，达到证据阈值即停止。

#### 应用兼容问题的修复顺序

- 出现故障后先记录用户提供或已有的操作、结果和证据，区分事实与推断，按[应用问题格式](docs/progress/todo-format.md#应用问题记录)更新 TODO，再决定修改；自行复现、重试或测试须在当前会话已授权范围内。
- 核对当前固件、普通应用 UID 和已选架构的实际支持范围，定位具体系统调用、权限、共享对象或协议。编译支持不代表 UID 可用，单个错误码不能独自证明缺少内核功能；缺少关键证据时才做最小检查。
- 按宿主限制、SRT、Linux 公共环境、共享平台、应用自身的顺序给出建议和依据，修复承担错误语义的层级。公共问题统一修复，不按应用名称、标题或现象特判；应用补丁须说明实际机制及下层为何不承担责任。
- 宿主缺少真实权限、隔离或硬件接口时标“受限”，证据足够后停止该范围的兼容尝试，不自动扩展为固件、虚拟机或替代架构任务。禁止以跳过保护、吞错误、伪造成功、应用倍率补偿或软件路径冒充能力修复；根因明确且用户已接受具体影响的降级仅限已接受版本、配置和能力，不全局关闭其它保护。
- 临时因果干预使用独立诊断配置，声明影响、预算和停止线，结束后精确清理，不进入产品默认值。复验原故障通过才标“已解决”，原位保留修复摘要和证据；未验标“待验证”，能力缺失仍标“受限”。单项解决不自动完成应用审核。

分层记录和操作流程按本节要求执行。

### 3.3 规划与实验不一致时

需要实验回答的关键问题，先列为待用户测试；只有当前会话明确授权 Agent 测试时，才执行最小 Debug 真机实验，使用 targetSdk 36、arm64 环境，不为维持旧规划绕过或隐藏问题。有实际实验结果后，记录设备 build、应用/依赖版本、步骤、命令类别、关键日志、结果、未证明项和清理方法到对应真机分册，并更新索引、roadmap、阶段任务和 progress。

探针达到停止线后，删除临时源码、APK、下载、构建物、测试应用和凭据；转为产品实现需单独评审。

### 3.4 阶段推进

- Phase 1～9（含6.1/6.2/6.3）保存既有建设范围和验收记录，不作为所有后续开发必须排队推进的永久流程；新能力不默认追加Phase编号，也不持续塞入Phase 6。
- 已有阶段只有必需任务、验证与文档齐全并逐项核对退出条件后才能标完成；“底座可用”“功能实现”“阶段验收”和“发布验收”分别记录，不能用文档收口补造通过。
- 当前工作按设计主题与本轮目标描述，历史阶段状态单独列示；新增产品或重构按下节流程推进，只有用户明确要求阶段化管理时才新增或重排阶段。
- 发现会推翻设计的高风险问题，暂停扩张并整理最小验证；执行仍受第4节授权边界约束。XWayland是可选兼容层，不以纯X11/Xvfb方案替换Wayland主线。

### 3.5 设计驱动与持续架构重构

1. 先完善正式设计：写清目标体验、用户入口与逐步操作、对象及作用域、状态转换、尺寸/位置/会话记忆、系统责任与所有权、失败边界及可观察验收。不能只列能力名或架构口号，也不能用“操作步骤在指南里”省略尚未实现功能的使用设计。
2. 再制定Plan：引用有效设计的具体章节，写实施顺序、依赖、调查点、分工和验证，不用一份简略Plan替代产品与架构规格。用户已要求修改或实施时，必要设计和Plan在同轮补齐后直接实施，不另设新会话或重复确认门槛；跨会话继续时重新读取设计及实际代码。方法、变量、具体类/API和算法参数由执行中调研决定，不在产品设计中预定义。
3. 实现功能同时整理底层：先明确数据、输入、运动与资源的唯一所有者；底座不适配时先重构责任边界和公共路径，再增加能力。禁止在架构缺陷上持续叠模式特判、重复状态、平行驱动或临时绕路，也不为重构而无依据重写有效优化。
4. 按纵向能力迁移全部调用者，删除被替代的实现、别名和失效约定；不把旧新两套长期并存当成扩展性。具体文件拆分和抽象程度服从真实依赖、性能及六个月可维护性，不机械按设计图新建同名系统。
5. 以真实行为守住既有合同。普通实现调整由执行主代理负责并同步设计/分片契约；改变用户已确认的产品语义、数据保留或权限范围时先讨论。已确认决定、设计默认和待调参数明确区分，不把已确认事项反复写回“待确认”。

## 4. 修改、安装与测试分工

日常开发使用 Debug APK，默认用公开供给，只有显式指定的测试合集走本地服务。只有用户当轮明确要求 Android Release 专项，才在本地构建、安装、运行或交接 Release；应用收录、软件包发布和目录 `releaseId` 均不构成该授权。获准推送后，按[工作流](docs/guides/VIBELAB.md#github-actions)区分自动验包与发布。

### 4.1 默认静态修改、构建和安装，测试由用户进行

- 代码修复或修改后，完成静态检查、Debug 编译打包和安装，再交用户手动启动和测试。默认使用 `./scripts/install-linux.sh --configuration Debug --no-launch` 安装，不自动启动应用。
- 用户另有要求时，以用户要求为准；纯文档修改不触发构建或设备操作。
- 仅编译打包与静态检查用[日常构建入口](README.md#构建与验证)。SBK 两种模式均确认本次成功导出 `tmp/sbk/app-debug.apk` 再安装；[直接运行原生脚本](docs/guides/CONFIGURATION.md#原生脚本构建)时用 `--apk` 指定本次 Gradle 产物。不要把 `./sbk exec` 内单独编译的结果当成宿主已导出的 APK。不得默认运行包含测试的完整 `build-linux.sh`、单元测试、smoke、回归、benchmark 或探针。
- 安装授权只涵盖部署和确认安装结果，不包含启动或重启应用、运行 Guest、打开或关闭窗口、注入输入、截图取证、运行设备测试或自动初始化 rootfs。安装后不得为了“确认可用”追加运行操作。
- 只有用户在当前会话明确要求或允许 Agent 自行测试验证时，才在授权范围内运行测试；修改、修 bug、安装、完成任务、阶段 Gate、模块规则及 skill 的验证要求均不构成测试授权，历史会话授权不自动沿用。“我来手动测试”表示 Agent 交付安装后停止测试；不得解释为仍需 Agent 完成基础启动或动态验证，也不得反复索取测试授权。
- 未自行测试时交接“已静态检查/已构建/已安装，运行未验证，待用户手动测试”，只报告实际完成项并列出与本轮改动直接相关的手动检查；不因缺少 Agent 动态验证阻止安装交付，也不把修改完成、编译或安装成功写成故障已解决、应用可用或设备 Gate 通过。
- 签名冲突或安装失败时保留应用数据，报告具体原因；仅安装授权不包括卸载、清数据或重置 rootfs/Linux home，须有当前会话明确的数据清除授权才执行。

### 4.2 当前会话授权 Agent 测试时

- 先读[真机验证次数与窗口预算](scripts/AGENTS.md#真机验证次数与窗口预算)，说明受影响检查、轮数、必要开窗数量与停止线；只执行已授权范围，不因公共模块修改附加整套开窗矩阵，不换脚本或参数绕过限制。
- 在最终交付的 Debug 版本检查已授权的受影响路径；图形应用检查正常入口、实际画面和原故障操作，底层改动检查真实设备行为。优先复用自有窗口，独立用例串行执行，不在两三秒内连续弹窗，达到证据后立即停止。
- 用户要求减少次数或开窗频率时缩减用例并放慢节奏；要求手动测试、停止或禁止时立即结束对应测试范围，只收尾已授权的安装、文档及必要的自有测试资源清理。
- GPU、PICO 窗口/Surface、SELinux/执行边界、SRT、生命周期、性能与热等设备结论必须来自目标真机。编译、安装、签名、枚举、出窗、孤立原语、模拟器或社区案例均不能替代实际运行和产品 Gate；未覆盖项保持待验证。
- RuntimeProbeReceiver 和 DevProbeReceiver 只放 debug 源集；本轮相关检查实际通过后，才算完成相应设备验证。
- 仅获测试授权仍不得因签名冲突自行卸载或清数据；获明确数据清除授权后，报告清除范围和恢复结果，rootfs/overlay 运行验证仍按当前会话测试授权执行。

### 4.3 Release 由用户验收

- Release 使用正式 keystore，`install-linux.sh` 拒绝 Debug 签名冒充 Release。换签卸载会清除应用数据，需备份并恢复 rootfs 和 Linux home。
- Debug 安装完成后交接本轮静态检查、构建和安装结果、有效供给来源及待用户手动测试项；只有实际测试过才附对应结果。未获 Release 专项授权时，真机分册注明其不在本轮范围，不附换装命令。
- 获得 Release 专项授权后，交代正式来源、签名、备份/恢复条件、命令断言和目视项目；本地 testing 服务及开发 CA 不进入 Android Release。
- Release smoke 的 dumpsys 静态断言（如无 probe receiver、非 DEBUGGABLE）不能替代头显目视验收。

## 5. 架构与产品约定

### 5.1 模块与窗口模型

- 保持 `app-shell`、`spatial-window-host`、`runtime-supervisor/rootfs-manager`、`app-catalog/package-manager`、`wayland-core/window-model`、`buffer-bridge/host-renderer`、`input-bridge`、`xwayland-bridge`、`diagnostics` 的责任分离。
- 模块间使用版本化接口和稳定 ID，不用全局单例、裸地址、PICO 临时 container ID 或日志解析代替正式状态/IPC。
- 单 SRT session、单 Smithay 承载多个 guest process/toplevel，不为每个空间窗口重复 Linux 会话。
- 首次安装前创建自定义普通用户（唯一 UID 1000），Guest passwd/group/shadow 为唯一权威源，Host 会话共享身份快照，持久 home 树绑定 `/home`；不保存明文密码或固定默认密码，受管包安装与普通用户交互提权分离。见[Guest 用户身份](docs/design/GUEST-IDENTITY.md)。
- `xdg_toplevel` 映射空间窗口；popup/subsurface 留在父容器合成，parent/dialog 使用统一 `ToplevelModel`。
- 跨 Activity、PICO container、Surface generation、Wayland object 和 GPU buffer 的操作处理异步、乱序、重复回调与幂等关闭。
- 非 launcher 窗口使用中央透明 frame 和内容小圆角，尊重自然尺寸、固定窗口、自由 resize 和媒体比例。
- Full 小组件贴面只以用户摆放的内置道具为目标；桌子和黑板自身可在彩透下接触识别到的真实地面和墙面，在 PICO 三维场景中接触可查询网格，在环境贴图中悬浮。只记最终摆位，不把扫描或环境几何写入世界存档。窗口间吸附及管理布局仍由原路径负责，详见[物品摆位](docs/design/SPATIAL-SHELL-OBJECTS.md#6-位姿吸附与再次找回)。
- 新增共享窗口字段或独立 Surface 路径时，覆盖定义者、传输、每个消费者、resize/recreate 恢复及实际像素/头显证据，不能只验证 Bundle/JNI 传参。
- 正确性、清晰度、输入和稳定体验优先于性能优化。不默认引入完整 desktop/systemd/Xorg；依赖须说明用户价值、体积、常驻开销、许可证和回退。

### 5.2 GPU 与性能

- Guest/Host渲染与空间输出保持GPU主路径；DRM/MSM render node已被目标真机SELinux拒绝，不作为主路线，目标固件L2 dma-buf导入不可用的事实见[Phase 4真机证据](docs/research/device-validation-phase4.md)。当前源码的L1导入含CPU mmap/纹理上传，之后GPU合成与输出；L1名称不能作为GPU-only或零拷贝证据，机制核对见[桌面审计](docs/research/device-validation-phase6.md#空间桌面可用性反馈与重构审计)。
- BufferBridge按实际报告L2 dma-buf、L1导入/上传或L0 `wl_shm`，记录format/modifier/fence/fallback reason；GPU readback/CPU上传不能标成零拷贝，软件renderer仅用于诊断/安全模式，不能通过GPU Gate。新冻结缩略图从现有合成结果一次GPU降采样，不再读回全分辨率像素或重走Guest上传。
- Mesa 源码只通过 `upstream/patches/mesa/` 修改，禁止在构建脚本中 sed 源码。ICD/EGL JSON 与 `$ORIGIN` RUNPATH 调整属于 reshape；产物变化上调 `GPU_PROVISION_REV`，构建并仅安装后将受影响真机回归交用户手动执行，当前会话明确授权 Agent 测试时才自行回归，流程见 [upstream/AGENTS.md](upstream/AGENTS.md)。
- 性能测试包含其它 PICO 窗口和高质量虚拟环境共存。动态降分辨率/帧率须可观测、平滑并有真机体验依据；静止、遮挡和后台窗口按 damage、frame callback 与 PICO 生命周期节流。

### 5.3 Linux 应用返回约定

Wayland 没有输入是否被处理的回执。Host 不根据超时、窗口标题、工具包或画面变化猜测应用处理结果；历史为空时没有可见变化，也不能据此关闭窗口。

- Shared Space 与 Full Space 对 Linux 窗口使用相同输入。鼠标后退和前进按标准 evdev `BTN_SIDE` 与 `BTN_EXTRA` 原样投递给指针目标，手柄 B、Android 平台返回和 Full Space 的窗口底栏返回发送一次标准 Linux Browser Back 键。应用自行决定事件含义，独立关闭按钮执行窗口关闭。
- Swan 同一次输入产生的 KEYCODE_BACK 和 Android 平台 Back 在整个进程去重。实体鼠标以指针按键事件为准，Android 从鼠标侧键合成的系统返回副本由 Host 消费。未知鼠标按钮不能伪装成左键。

### 5.4 应用中心

- 每个上架入口的名称、图标、翻译和行为属性集中在应用配方，专属 Guest 适配写在同一配方。上架与更新按[应用属性协作说明](AppCenterServer/apps/APP-ATTRIBUTES.md)填写。有效设计、指南和 Agent 指令直接写适用范围、配置位置、操作及验收，不用迁移回顾解释当前规则。

- 文件浏览由APK内置共享组件提供，截图保存、播放器选片/字幕及独立文件管理器共用浅色工具栏风格和授权路径；系统应用通过依附调用方的SDK空间子窗调用，不另开Guest文件管理器。内置文件管理器为默认目录入口，Thunar仅保留可选下载，不再预装；已有安装与用户明确关联保留。
- Shared 主窗口包含首页、应用中心、窗口管理和设置；高级说明由「设置 → 关于 → 高级」进入。仅两种空间的应用中心列表顶部提供「检查更新」按钮，Debug 和正式版均冷却 5 分钟，期间按钮置灰且不可点击、不显示倒计时，到期自动恢复。目录变化时，同一次条件请求取得完整目录，客户端核对正文摘要，用户确认后应用。 默认安装直接消费 APK 或已应用 OTA 目录的 GitCode 直链；仅 Debug 编译配置 appcenter.debug_packages 标记的合集可走 USB，检查及恢复 OTA 时保留标记合集的本地入口和版本，其余使用公开目录。详见[应用中心目录 OTA](docs/design/APP-CENTER-OTA.md)。
- 小组件、空间物体和「空间组件」页只属 Full。导航球右侧默认第一页为应用快捷启动，第二页用带名称的矢量图标放置小组件；已保存的便签从便签本展开后的左侧历史面板找回，下方一行放置空间物体。空间物体可拖动和支撑物品，不弹业务面板。左栏及应用中心不重复提供入口；桌面物品和便签不注册为 Guest 应用。Shared 不注册物品窗口或维护其专属状态，不得清除 Full 仍用的便签、剪贴板历史、时钟状态、声环偏好或世界存档。环绕编辑器不在当前范围。
- Full 普通「环境」页管理环境存档、场景选择、环境物体、小组件和透视窗口；环境物体及小组件以独立三维资产渲染预览图呈现内置项并共用导航放置行为，仅环境物体支持 GLB、USDZ、STL 单文件导入及目录删除，保留历史引用。导航球右侧「空间组件」的道具行只负责放置；已放置物体在本体正上方的玻璃工具里旋转、锁定及移除，不设实例列表。旧存档、引用模型及空间内实例操作保留。环境课程的长方体练习只在教学面板放置步骤提供。
- Vim、GCC、SSH、Make 等终端命令由 rootfs/guest-base 提供，用户在终端管理，不建立应用中心下载、展示、分类、图标或禁用打开规则。
- “全部”汇总所有官方可下载入口及显式注册的内置应用（含SpatialStudio播放器）；分类依据精确 desktopId 和真实包身份。内置终端归开发，在首页可打开，并列于“全部”末尾。
- 未收录的有效本地 desktop entry 只归“其他应用”，按实际入口启动，不借用同包其它入口的分类或审核；来源不按名称、安装方式或是否预装推断，目录离线时保持 APK 收录身份。
- APK可通过localLaunchers显式注册仅打开的本地入口，包含精确desktopId、本地化名称/简介、版本和分类，不包含argv、安装源或包事务。只有实际有效且无包所有权的本地desktop才授予OPEN，仍按标准Guest入口启动；文件缺失时保留不可用卡片，不提供安装或卸载，也不转授verified。注册项进入全部及指定分类，未注册本地入口仍归其他应用。游戏使用标准Game类别，界面显示“游戏”。
- 可下载应用的最低通用环境/组件版本由APK按应用硬编码，可缺省；缺省不设该项限制，已声明项只比较当前版本是否大于或等于最低要求。低于要求时引导现有补丁/扩展包安装，成功后重新检测并自动继续原应用安装；没有满足要求的升级路径时提示前往PICO商城安装最新版SpatialStudio，不要求更新服务目录。融合版当前最低Wine设计值为261112-3，不随APK补丁目标自动抬升。此规则已实施，Debug交付与运行验证分别记录，见[正式设计](docs/design/APP-CENTER-INSTALL-REQUIREMENTS.md)与[实施Plan](docs/progress/APP-CENTER-INSTALL-REQUIREMENTS-PLAN.md)；前置属性不授予审核或下载信任。
- imv 允许中心直接打开并保留文件关联；中心打开策略与文件/窗口身份独立配置。列表优先文件管理器和主浏览器，低频社交与远程工具靠后；文件选择对话框不单独建立应用卡片。
- 应用中心只提供普通卸载，使用固定包服务的标准删除事务；不提供清除应用数据、卸载并清除数据或重置入口，不增加用户数据删除脚本，不对卸载后数据是否残留作产品承诺。

## 6. 日志、安全与隐私

- Kotlin、Rust、SRT supervisor、guest launcher 和 Mesa/GPU 从第一阶段使用 roadmap 定义的统一 schema、session/window/launch/process ID 与错误码。
- Release 提供 Logcat 摘要、私有 rolling JSONL 和脱敏导出，设置容量与速率上限。`StructuredLog` 统一门控：Debug 放行 DEBUG，Release 放行 INFO 及以上，业务代码不散落 `BuildConfig.DEBUG` 守卫。
- 真机 `persist.log.tag=I`，DEBUG 事件只在 JSONL 可见；logcat 断言只用 INFO+。
- 禁止记录密码、私钥/token、按键正文、IME 正文、剪贴板正文、文件正文和不必要的完整私有路径。
- SSH 调研优先临时 key，不保存密码；结束后停止 sshd，移除 ADB forward 与本地 known-host/askpass 临时文件。
- `.desktop Exec` 结构化解析为 argv，不将未知字符串交给 `sh -c`。
- Release 不默认暴露 SSH/VNC/X11 TCP/调试 Activity；IPC 校验 peer UID、长度、FD 和协议版本。

## 7. 专项工作与 skill

按任务加载宿主提供的对应 skill 和必要引用，不因普通打开应用或无关操作扩张专项流程。所有子目录 AGENTS、阶段任务、操作指南及插件/skill 中的测试、启动、真机回归与取证要求，均受第 4 节的当前会话授权边界约束；它们定义验收证据，不授权 Agent 自动执行。未获测试授权时完成静态修改、构建与仅安装，把运行项交用户手动测试，不因 skill 要求验证而自动测试或阻止交付。新建或实质修改 skill 时使用宿主提供的 `skill-creator`，同步引用、UI 元数据和触发规范，不纳入初始化占位内容。

启动、恢复或检查本地应用中心，以及处理头显“尝试访问应用服务失败”时，自动读取并应用[应用中心服务 skill](.agents/skills/spatialstudio-appcenter/SKILL.md)。

生成、上传或核对远程应用中心 OTA 目录时，自动读取并应用[OTA 目录发布 skill](.agents/skills/spatialstudio-ota-publish/SKILL.md)；目录准备不自动授权远程发布。

处理 PICO 中国区 Space Program / Vibe Lab 源码导出、云构建排障、独立验包、更新 `vibelab` 分支或查询送审提交时，自动读取并应用[Vibe Lab 交付 skill](.agents/skills/spatialstudio-vibelab/SKILL.md)。默认由用户手动送审；源码准备不授权 Git 推送，Git 推送不授权上传草稿或提交审核。

### 7.1 PICO 官方资料

涉及 PICO OS 6、Spatial SDK、WindowContainer/Stage、空间模式、Spatial UI、生命周期、焦点、Plugin/Editor/Emulator 或 SDK 兼容时，使用宿主提供的 PICO Spatial skill（如 `spatial-sdk-guideline`、`pico-cli`）。联网读取官方中文 llms.txt 与直接相关页面，核对语料版本和真机证据；网络失败按 skill 有界回退并注明未证明项，不整套复制动态语料。

### 7.2 应用接入与部署

安装尝试、功能验证、故障处理、新增配方或目录、启动适配和审核收录按本节与[应用中心指南](docs/guides/APP-CENTER.md)执行。普通打开、纯截图和素材准备不触发完整接入流程。

分别记录审核状态、Guest/Host 实现、分发配置和 APK 类型。管理员确认指定版本及适配、完成客户端与服务供给后，才标 `verified` 并勾选应用 TODO；自动矩阵、GPU、安全、性能与 APK 发布独立维护。当前供给使用本地目录和独立 HTTPS 服务，动态验证按第 4 节执行。

GitCode制品仅包含最终基础rootfs、应用中心完整安装合集、最终环境补丁、完整空间环境Bundle及它们的分卷；补丁制作材料不上传、不保留对应GitCode直链。空间场景由versions/spatial-environments.json固定直链、版本、大小和摘要，主APK不带负载；Debug使用与rootfs/补丁相同的无代码缓存资源split，运行时只导入，不向安装APK追加资源。基础rootfs的GitCode附件保存固定原始字节，位于国内公共镜像候选之后作为最终保底。发布、分卷及直链按[GitCode制品管理](docs/guides/GITCODE.md)执行。单附件上限须核实，不把2GB示例当作平台事实；远端附件清理仍须明确仓库与范围、完整列单及审核确认。

### 7.3 阶段 TODO 维护

- 用户提到优化 Full Stage 渲染策略时，先读[渲染优化专项 TODO](docs/progress/phases/phase-6-rendering.md)，复用已确认基线和对照窗口，按专项顺序继续；不得重复建立平行优化清单。

实施、验证、回归、阻塞或规划调整按 [TODO规范](docs/progress/todo-format.md)维护。既有客户端任务继续以 `docs/progress/phases/phase-*.md` 为唯一状态记录，逐款应用供给只在Phase 6.3定义；后续产品设计以 `docs/design/` 为规范来源，执行任务由引用该设计的Plan组织，不为此另开阶段或复制一套阶段TODO。服务任务位于 `AppCenterServer/docs/TODO.md`，设计位于同目录 `plan.md`。

客户端通过稳定ID引用服务任务，服务项目不指定客户端阶段。已有任务ID保留追溯，已解决应用问题原位保留摘要和证据；新需求不因沿用旧入口就扩大旧阶段退出范围。进展只保留当前工作、最新结果、下一步及历史验收边界，取消任务直接删除并修正依赖；涉及既有清单时运行 `python3 scripts/check_todos.py`。

### 7.4 应用构建

新增配方、维护版本/补丁、生成安装包与客户端清单按 [AppCenterServer 协作约定](AppCenterServer/AGENTS.md)执行。配方位于 `AppCenterServer/apps/<应用或套件>/`，`client-versions/<客户端版本>.json` 同时供客户端注册表和分发工具使用。

每个应用或套件对外提供一个带名称、版本与内容修订的逻辑tar.gz，包含相对固定环境基线的完整依赖、必要升级/GPU/入口包、普通软件包数据库；新应用包不制作签名。超过单附件阈值时发布多条有序分卷直链，记录各卷和整体大小/SHA-256；全部下载、组装并安全解包后由固定PackageService本地安装。内部pkg不单独提供直链。

源码补丁记录理由、适用检查和来源；已有hash仅作来源记录；补丁和构建助手由Git版本维护，不对本地脚本或生成结果设置固定哈希门禁。构建核验不代替应用审核。AppCenterServer 文档独立描述供给、客户端生成与分发，不引用仓库外部阶段、项目 skill 或验证文档；README 只讲功能与结构，版本测试和进展写入 TODO 或验证记录。

### 7.5 测试集维护与使用

素材维护、重建和上传按 [TEST-CASES.md](docs/guides/TEST-CASES.md)执行，不新增归档流程；只启动已准备好的应用不触发。

### 7.6 文档目录与引用维护

根目录仅保留 `README.md` 和 `AGENTS.md` 两份说明文档。`docs/guides/` 只存放面向项目使用者的中文操作指南，插件生成的 Agent 指令单独放在 `docs/agent-context/`，不混入操作指南，也不在根目录保留副本或跳转文件。移动文档时同步修正所有引用及文档内部相对链接；插件安装或更新后生成的指令也按此归位，并同步本文件的 Plugin Context 路径。只要求审阅时不改文件；授权修改后完成正文、引用与静态检查。纯文档维护不触发设备操作或改变验收状态。

`docs/design/` 存放按主题维护的正式产品设计与架构规格，采用大写英文文件名、多词用连字符。产品设计必须回答“最终是什么、用户怎样使用、转换和失败时发生什么”；架构规格必须明确责任、状态真源、系统协作和扩展契约，但不预定义代码方法/变量。与 `docs/research/` 的平台依据和验证事实、`docs/progress/` 的执行状态、`docs/guides/` 的已实现操作指南分工明确；设计中的目标操作流程不能冒充当前版本已可用。仅当责任可独立维护时拆分，文件间保留阅读导航，不复制需求、TODO或真机证据。

### 7.7 APK环境补丁包

环境补丁按[补丁制作与APK构建](docs/guides/PATCH-AND-APK-BUILD.md)维护，配方位于environment-patches/，由versions/environment-patches.json明确选择。通用补丁编号及各能力版本使用YYMMDD或YYMMDD-N，按日期及附号比较；Wine补丁ID及成品名加wine前缀，选择清单独立位于versions/wine-patches.json，首次初始化只安装通用链。制作脚本、说明、安装范围、进度及验证证据进入Git；最终成品在本机制作后上传GitCode，其固定直链、分卷、大小与SHA-256写入同目录artifact.json并提交Git。不为复建上传中间静态材料或保留这些材料的GitCode直链，不要求其他开发者重做或复现补丁。

APK构建只校验并编入rootfs镜像和所选补丁成品的下载清单，不包含rootfs、补丁归档或补丁运行负载。已有完整发布清单时直接使用，不执行补丁制作、不下载或重新打包成品、不要求本机制作材料；缺项时明确停止并由维护者显式制作发布。项目自身代码照常编译。环境兼容按固定基础镜像版本、日期环境版本、runtime、架构及真实依赖判断，仅在补丁下载后对比APK内预置的各卷及整体SHA-256，不比较解包成员或已安装文件摘要。

启动发现通用环境更新时先询问，选「稍后」可在本次使用中从「设置 → 关于 → 运行环境更新」继续；已达目标不下载、不降级。按[安装顺序](docs/guides/PATCH-AND-APK-BUILD.md#本地顺序执行与版本提交)和[私有缓存规则](docs/guides/PATCH-AND-APK-BUILD.md#私有资源缓存)处理。下载队列与 Guest 安装互不阻塞，Guest 写入保持单事务和单 SRT。

每个成品包含完整执行内容和依赖，安装阶段仅用本地file仓库，禁用包/数据库签名和内容哈希验证，不生成或导入应用仓库密钥，不执行-Sy/-Su/-Syu或联网取钥。逐包后置检查成功才原子记版，失败即停，保留用户数据，不自动回滚、降级、补偿或恢复旧环境。版本文件缺失、公共声明或路径异常时拒绝更新；通用版本及wine版本分别校验自身行与独立Host记录，某行修改/不匹配只停止对应链及其预取，不补写、不重置，也不通过另一能力改写它。各链只修改自己的行，其余字节保持，文件仍原子发布。覆盖包须验证正式配置代表的来源、用户变体与中断状态；正式配置固定引用成品清单。

## 8. 提交与文档同步

### 8.1 本地 Git 提交

用户在会话内明确要求整理工作时，按本节规则核对范围、分组、检查并提交；开发、验证或文档修改不自动触发提交。

改文件前确认工作区与暂存区状态，记录本会话改动归属。默认仅提交当前会话尚未提交的改动；用户明确要求整理全部修改时才纳入其它会话。未明确要求不 push。

### 8.2 同步有效要求与证据

文档保存当前有效要求、实现和验证范围；取消内容直接删除，失效结论覆盖更新，版本追溯交给 Git。日常完成代码与文档同步后保持未提交状态；已解决应用问题按第 7.3 节保留。

| 变化 | 同步位置 |
|---|---|
| 真机事实 | 对应 `docs/research/device-validation-phaseN.md` 与 `device-validation.md` 索引 |
| 产品体验、操作语义与系统架构 | `docs/design/` 对应有效规格；全局范围/Gate同步 `docs/progress/roadmap.md` |
| 既有任务、顺序与退出条件 | 对应 `docs/progress/phases/phase-x.md`；新设计实施由引用规格的Plan组织 |
| 当前工作与下一步、历史阶段验收概况 | `docs/progress/progress.md` |
| 环境、JDK、IDE 与缓存规则 | `docs/research/development-environment.md` |
| 命令行管线与 smoke 断言 | `scripts/AGENTS.md` |
| X11/Wayland/XWayland 结论 | `docs/research/x11-wayland-compatibility.md` |
| 上游补丁 | 按 `upstream/AGENTS.md` 执行 |
| 长期协作规则 | 根 `AGENTS.md` |

真机分册保留当前版本、验证范围、失败/限制与复现命令，细节不堆入 progress。结束前核对版本、路径、状态、G0～G6 和阶段编号；报告区分已验证、推断、计划与未证明项，Release 范围按第 4 节处理。

产品模块目录须有简短 AGENTS.md，说明责任、依赖方向、不得承担的工作和不可回退的真机约定。应用配方遵守 `AppCenterServer/AGENTS.md`，只有应用专属例外才新增配方 AGENTS.md；不复制上级规则或创建通用模板。

## 9. 文档写法

- 根目录说明文档只保留 `README.md` 和 `AGENTS.md`；中文主题指南放在 `docs/guides/`，设计规格放在 `docs/design/`，均采用大写英文文件名，多词用连字符连接；中文标题直接说明用途，不用含义不明的 NOTE。插件生成的 Agent 指令放在 `docs/agent-context/`，保持本机接入属性。
- 指南只描述当前有效流程和规则；取消或失效的做法直接删除，不添加过去做法、变更回顾或迁移旁白。
- 操作指南优先回答如何准备、执行和更新。同一操作只在负责它的指南中详细说明，其它文档链接过去；Agent 流程留在 AGENTS 或 skill，版本、审核和详细验证结果留在权威记录。
- 先写公共准备，再展开分项；同类操作保持一致顺序。标题与命令已说明用途时，不重复添加“用途／命令／注意事项”模板；参数选择优先用紧凑用法或表格。
- 仅保留会影响选择、执行或结果的说明。覆盖、删除和重置后果紧邻命令，用一句话说清；不在各处重复验收声明和无关实现细节。
- 每条 Bash 命令完整写在一行，禁止行尾反斜杠续行；独立命令各占一行，不用分号拼接。
- 每个正文段落或列表项写在一行，不手工折行；不同主题分段，标题、表格和代码块保留语法换行。标题层级体现父子关系，标题与正文、正文与列表间留空行，链接使用相对路径。
- 设计规格详细描述目标体验、逐步交互、状态变化、系统责任与验收语义；不预定义具体方法、变量或代码组织，不复制研究证据、阶段状态或TODO。产品设计的未来操作流程与操作指南的当前可用功能须明确区分；拆分文件用相对链接互相导航，同一规则只有一个权威位置。

<!-- pico-cli:plugin-context:pico-spatial-agentic-tools:start -->
## Plugin Context

Also read `docs/agent-context/PICO-SPATIAL-AGENTIC-TOOLS.AGENTS.md` for PICO Spatial plugin guidance.
<!-- pico-cli:plugin-context:pico-spatial-agentic-tools:end -->

<!-- pico-cli:plugin-context:pico-general-agentic-tools:start -->
## Plugin Context

Also read `docs/agent-context/PICO-GENERAL-AGENTIC-TOOLS.AGENTS.md` for PICO Spatial plugin guidance.
<!-- pico-cli:plugin-context:pico-general-agentic-tools:end -->
