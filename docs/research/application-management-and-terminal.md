# 应用中心、pacman 图形前端与终端方案调研

> 更新时间：2026-10-03（原调研保留；项目应用服务器方向见 §9）
> 适用范围：PICO Swan / Android 16 宿主 + 独立 PRoot Arch Linux ARM + Smithay/Wayland

## 1. 当前功能结论（2026-10-03 重构）

正式应用中心仅供给项目审核的固定版本；服务端独立项目是 `AppCenterServer/`。
继续使用 guest libalpm 做完整升级、依赖求解和验签安装，启动差异由 APK 本地策略管理，
服务器只传 profile ID。新的唯一执行方案为 [客户端路线图](../progress/roadmap.md) 与
[服务器设计](../../AppCenterServer/docs/plan.md)，旧应用中心界面与全量商店建议不再生效。
本文件保留结构化 desktop、终端、包管理的论证和已记录事实，不作为平行 TODO。

## 2. 应用身份与供给范围

### 2.1 功能边界

安装、更新、卸载、启动、关闭实例与恢复是不同操作，均调用受控正式接口。单一 guest
会话承载多个进程，应用创建真实顶层窗口后进入统一空间窗口模型。内置 foot 随 APK
离线可用；Shell/PTY 与图形终端分开。yay 只属于高级终端，AUR 不进入正式商店。

AppStream 可继续提供说明元数据，已装 `.desktop` 可用于索引；可安装范围以可信项目
发布目录为准。未审核发现项与手动添加项保持未审核，不能因仓库存在就升级为精选。
本轮不保留一级视图、卡片、分类布局或其它 UI 方案。

### 2.2 三类应用来源

|来源|普通用户展示|兼容性处理|
|---|---|---|
|内置条目|默认终端、诊断/恢复入口|版本随 APK/rootfs 固定，必须通过发布矩阵|
|精选目录|本项目维护的 Arch Linux ARM 包名、desktop ID、图标/说明与兼容元数据|只推荐实际验证过的版本/功能；不把“仓库中存在”写成“可用”|
|系统发现/手动添加|扫描安装包提供的 `.desktop`，或专业用户手动选择/配置|标为“未验证”直到静态检查或真实应用矩阵通过；X11-only 在 Phase 7 前不可启动或明确提示|

2026-08-14 原方案及当前实现：包和签名来自配置的 Arch Linux ARM 仓库，精选目录提供可发现性、分类、兼容性和安全启动策略。2026-10-03 用户将正式产品方向改为项目应用服务器，发布已构建、已验证的版本；原“精选目录不另建软件仓库”不再作为未来分发约束。远程目录必须签名、版本化，服务端应保留旧发布版本供恢复；具体协议见 §9 待实现范围。

## 3. 应用发现与 `.desktop` 处理

freedesktop Desktop Entry 1.5 定义了应用菜单所需的 `Name`、`Icon`、`Exec`、`TryExec`、`Terminal`、`NoDisplay`、`Hidden`、`OnlyShowIn`、`NotShowIn`、`Categories` 等字段。产品应按 XDG data directories 合并系统级和用户级条目，并遵守覆盖/隐藏语义。

发现管线：

1. 由 package service 读取已安装包及文件清单，建立 `.desktop` 文件到包的归属；另扫描用户级 XDG application 目录。
2. 解析 `Type=Application`，应用 `Hidden`、`NoDisplay`、`TryExec` 和 desktop environment 过滤；未知类型不展示。
3. 按 Desktop Entry 规则解析本地化名称、图标和 `Exec` field codes，形成 argv template；不把 `Exec` 交给 `sh -c`。
4. `Terminal=true` 的条目不是直接执行，而是按 foot 的命令参数接口用受控 argv 包装：`foot [options] <command> <args...>`，仍不引入 shell 解释。
5. 合并精选目录中的 backend policy、启动参数、已知问题、GPU 要求与多实例策略。
6. 生成稳定 `appId`。优先使用规范化 desktop file ID；包名只是来源属性，不能替代应用 ID，因为一个包可能提供多个应用。

需要显式处理的边界：

- `DBusActivatable=true` 的应用在没有完整 desktop session bus/activation 支持时先使用其兼容 `Exec`，或标记不支持；不能假装 D-Bus activation 已实现。
- `OnlyShowIn`/`NotShowIn` 需要定义本项目 desktop name，例如 `SpatialDesktop`；缺乏明确兼容性时不套用 GNOME/KDE 假身份。
- 删除一个启动器卡片与卸载 pacman 包是两件事。前者只改用户目录偏好，后者必须经过依赖事务确认。
- 包升级、卸载或用户修改 `.desktop` 后，目录按文件/包数据库 generation 增量重建，不在每帧或每次主窗口重组时扫描 rootfs。

资料：[Desktop Entry Specification 1.5](https://specifications.freedesktop.org/desktop-entry/latest/)。

## 4. pacman 图形前端技术路线

### 4.1 为什么使用 libalpm

pacman 官方手册说明 pacman 自 3.0 起就是 libalpm 的前端，并明确 libalpm 可用于编写其它前端（包括 GUI）。libalpm 提供依赖求解、事务 prepare/commit、下载、签名/完整性、脚本和事件/进度/问题回调，适合向 UI 输出结构化状态。

不选择以下主路线：

- **解析 pacman stdout/提示符**：输出会随版本、locale、问题类型变化，交互问题难以可靠映射，且违反正式 IPC 不依赖日志文本的架构原则。
- **PackageKit**：虽有 ALPM backend，但会引入 packagekitd、D-Bus、权限模型和额外常驻开销；本项目只有一个受控 Android UI 和一个 guest，无需通用桌面抽象层。
- **Android 直接链接 guest libalpm**：Android native 使用 Bionic，rootfs libalpm 使用 glibc，直接跨 ABI 会污染边界。服务应作为 PRoot 内 guest 进程运行。

资料：[pacman(8)](https://man.archlinux.org/man/pacman.8.en)、[libalpm callbacks](https://man.archlinux.org/man/libalpm_cb.3.en)。

### 4.2 模块与 IPC

新增 `package-manager` 边界：

- guest `PackageService`：与 rootfs 固定的 libalpm ABI 一起构建/测试，独占 ALPM transaction，执行 search/plan/install/remove/sysupgrade；输出结构化事件。
- host `PackageManagerClient`：连接 app 私有、PRoot bind 可见的 Unix socket；校验 peer UID、协议版本、消息长度和事务 ID；把事件转为 UI state。
- `app-catalog`：不执行事务，只合并精选 manifest、已安装包、desktop entries、用户偏好和兼容性结果。
- `runtime-supervisor`：管理 PackageService 生命周期、互斥与故障恢复，但不理解包的 UI 分类。

建议事务状态：

`Idle → Refreshing/Resolving → AwaitingConfirmation → Downloading → Verifying → Committing → PostProcessing → Completed/Failed/RecoveryRequired`

每次 plan 至少包含：安装/升级/降级/删除包、依赖原因、下载量、安装后空间变化、冲突/替换、签名状态、项目关键运行时影响、是否需重启 Linux 会话。UI 显示 plan hash；确认后若数据库 generation 或 plan hash 已变则必须重新求解，不能提交旧计划。

### 4.3 Arch rolling release 约束

Arch 官方明确不支持 partial upgrade。尤其不能刷新数据库后只安装一个包而跳过完整升级。因此：

- 不在后台静默刷新并升级；用户触发安装/更新后先求解和展示完整事务。
- 一旦刷新 sync database，安装 GUI 应用必须与完整 sysupgrade 在同一受控流程完成，或先完成完整升级再安装。
- 更新失败且数据库已刷新时，PackageService 进入 `RecoveryRequired`，阻止新的安装/删除事务，直到完成升级或恢复已验证 base。
- 项目关键 Mesa/PRoot/Smithay 运行时不要靠长期 `IgnorePkg` 制造部分升级。能与系统包隔离的项目版本应放入版本化私有 runtime 前缀，并由启动环境选择；任何 ALPM 管理的关键包都纳入兼容预检。
- 安装、卸载和升级都要检查存储峰值。普通用户默认不删除 home 配置；清理配置是单独、清楚列出影响的操作。
- AUR、任意 PKGBUILD 和第三方仓库不属于普通用户商店。**终端预装 yay** 供高级用户；UI 检测 pacman lock/generation 变化并刷新未验证状态。

资料：[ArchWiki pacman：仅支持完整系统升级](https://wiki.archlinux.org/title/pacman)、[ArchWiki 系统维护（简体中文）](https://wiki.archlinux.org/title/Arch_Linux_System_Maintenance_%28%E7%AE%80%E4%BD%93%E4%B8%AD%E6%96%87%29)。

## 5. 启动、窗口与关闭语义

“应用”“启动实例”“空间窗口”“进程”不是同一个对象：

```mermaid
flowchart LR
    A["AppEntry / desktop ID"] --> L1["LaunchInstance A"]
    A --> L2["LaunchInstance B"]
    L1 --> P["process group"]
    P --> W1["xdg_toplevel / PICO window 1"]
    P --> W2["xdg_toplevel / PICO window 2"]
```

- 应用卡片的“打开”默认创建新 `launchId`；应用策略可声明 single-instance，但不能靠猜 pid 实现。
- “关闭窗口”只对一个 toplevel 发正常 close。PICO 窗口下方关闭按钮进入同一幂等状态机，给应用机会处理未保存内容/dialog；容器、surface 和 client 事件乱序时仍最终收敛。
- 主窗口“停止实例”先向该 `launchId` 的全部窗口发送正常关闭，等待有界 grace period；仍存活且不允许后台运行时再对受监管 process group 发送 TERM，最后才 KILL。
- 一个窗口关闭但同 launch 仍有其它窗口时不杀进程。最后一个窗口关闭后，默认 GUI policy 是在短暂 grace 后结束无窗口进程；明确声明 `backgroundAllowed` 的应用例外，并在“运行中”可见。
- “关闭应用全部实例”是强影响操作，要显示实例/未保存风险并确认；它不能等同于卸载。
- 卸载运行中的包默认阻止，先让用户正常关闭相关实例；不能边执行其二进制边无提示替换/删除。

PICO 关闭按钮到底提供“可取消的 close request”还是“容器已关闭通知”，仍要在 Phase 5 对目标 SDK 做一次最小生命周期核对；这不影响上述统一状态模型。

## 6. shell 与终端模拟器

### 6.1 shell 为什么不能直接显示

shell 是命令解释器。交互式 shell 的输入/输出连接到 pseudo-terminal，从终端驱动获得字符、行编辑和信号语义；它既不会创建 `wl_surface`，也不会渲染字体、光标和选择。终端模拟器才是 Wayland client：它管理 PTY、运行 shell、绘制文本并提交 buffer。

已有真机 G0 证明 Arch rootfs 中 Bash 可运行，但这只证明命令行程序能执行，不代表存在图形终端。rootfs 必须额外安装终端模拟器。

### 6.2 默认选择 foot

foot 的适配理由：

- 原生 Wayland，不需要 XWayland；
- 上游定位为 fast/lightweight/minimalistic，依赖集中在 fontconfig/fcft、pixman、Wayland、xkbcommon、ncurses 等基础组件；
- Arch Linux ARM aarch64 当前已有 `extra/foot`，页面显示安装体积约 930 KiB（不含依赖）；
- 支持主题、字体、padding、DPI、app-id、初始像素/字符尺寸，适合为 1920×1080 XR 窗口提供项目默认主题；
- 支持 `foot <command> <args...>` 和 server/client 模式，能够安全承载 `Terminal=true` 的 desktop entry。

首版策略：

- 固定 foot 与 `foot-terminfo` 版本，提供项目默认等宽字体、深浅主题、字号/padding 和稳定 app-id；允许用户在设置中选择主题/字号。
- 终端默认启动用户 shell；初始使用 Bash。Zsh/fish 等由用户安装后可在设置中选择，不把“极客感”绑定到重型默认配置。
- 每个终端 launch 独立 foot 进程。server/client 的共享字体/字形缓存可能降低内存和冷启动，但其单故障域和高负载主线程复用必须在 Phase 9 A/B 后决定。
- 不用 Kitty/Ghostty 等更重 GPU 终端作为最早正确性 Gate，避免把终端自身 GPU/扩展复杂度和主 BufferBridge 混在一起；后续可作为精选应用或兼容矩阵候选。

资料：[Arch Linux ARM foot aarch64 包](https://archlinuxarm.org/packages/aarch64/foot)、[foot(1) 手册](https://manpages.debian.org/testing/foot/foot.1.en.html)、[foot.ini(5)](https://manpages.debian.org/testing/foot/foot.ini.5.en.html)。

## 7. 新阶段落点

阶段任务只在 [phases/](../progress/phases/) 维护：Phase 1～5 保留历史基础，Phase 6
功能底座，6.1 固定来源包管理/profile，6.2 实际维护/恢复，6.3 逐款供给，7 可选
XWayland，8 发布/许可证，9 共存性能/长稳。服务独立维护 A0～A5，不复制客户端任务。
历史 S/W 编号的迁移见 [规划重构说明](../progress/plan-migration-20261003.md)。

## 8. 当前未证明

项目签名目录、客户端 profile 握手、实际完整依赖快照、封闭来源、服务部署尚未实现。
ARM 事务故障/维护恢复和输入/头显/Release 仍开放；历史镜像来源的应用测试不能给
新服务版本背书。先验证一款固定来源全旅程和失败边界，再扩展供给；目前没有设备操作。

## 9. 项目应用服务器分发方向（2026-10-03）

### 当前点击安装的实际行为

核对 StoreController.requestInstall/ensurePackageReady、StoreTransactions.plan/confirm 与
PackageService 的 plan_install/apply_plan_targets/op_commit：先启动统一 Linux 会话、
检查离线基础资产和签名 keyring、启动 guest 包服务；刷新 sync 数据库并计算完整系统
升级加目标包及依赖的不可变计划。确认页列出版本、安装/升级/删除项与下载/空间信息；
用户确认后由 libalpm 下载、校验并提交包文件及受包管理的安装后处理，成功后刷新目录。

这些是 Arch Linux ARM 仓库已构建的二进制包，不是从每个应用官网取源码，也不调用
yay/makepkg 编译。当前 PackageService 固定注册 core/extra/alarm/aur 二进制仓库并从
guest mirrorlist 取服务器；这里名为 aur 的 ALARM 仓库不表示执行 AUR PKGBUILD。
GPU 供给还有独立的 mirrorlist 管理和完整 pacman 升级路径，不能只改一个下载 URL。
打开应用与安装是不同动作，首次打开的 GPU/音频准备也不等于编译该应用。

### 用户目标与建议实现边界

- 服务端构建或选取已有 ARM 二进制包，按应用共同契约在目标真机验证后发布。
  没有修改需求的官方二进制可直接纳入验证，不要求把全部上游软件重新编译。
- 项目服务器提供版本化应用目录、二进制包、匹配依赖及基础系统快照/升级集合，
  绑定应用版本、包 hash、runtime/架构和兼容证据。AppStream 仍可作为元数据来源，
  但远程目录中的可安装版本由已发布的项目清单决定。
- 设备只访问受信任的项目分发服务，获取目录、生成并确认计划、下载、校验、安装与
  更新索引；不拉源码编译、不自动回退上游镜像，不因服务器缺包静默混入其它版本。
- 建议第一版提供 pacman/libalpm 兼容的签名仓库和固定发布快照，继续复用依赖求解、
  事务、卸载与故障恢复。单独上传应用可执行文件或只缓存应用本体不足以固定兼容环境。
  保留旧快照支持版本选择/恢复，但不声称现有包事务已经具备原子回滚能力。
- 源策略应统一覆盖 PackageService、基础资产和 keyring/GPU 供给，防止启动或更新时
  重写项目服务器配置。终端高级包管理边界与正式商店明确分开；本轮不改现有终端行为。

### 官方依据、成功证据与停止线

2026-10-03 按需核对官方资料：
[pacman(8)](https://man.archlinux.org/man/pacman.8.en) 说明 libalpm 可供 GUI 前端使用、
远程仓库同步安装含依赖；[repo-add(8)，Pacman 7.1.0 / 2026-05-06](https://man.archlinux.org/man/repo-add.8.en)
支持以已构建包生成仓库数据库及数据库签名；
[Arch Linux ARM 包签名](https://archlinuxarm.org/about/package-signing) 说明其仓库包在
构建系统签名。上述支持“复用包格式与事务”的方案；项目快照、目录协议和发布流程是
待实现设计，不是上游现成产品。ArchWiki 维护页面本轮访问被拒，未把拒绝页面作为证据。

后续最小成功证据：同一发布快照的应用/依赖安装→打开→保存→关闭→卸载在真机闭环；
签名不符、缺依赖、旧计划/断线和不兼容 runtime 的失败可解释；所有产品安装与供给
请求仅到项目服务器。停止线为先完成一款代表应用和故障矩阵，不扩张为完整商业商店。

目前只有用户的产品方向；服务器地址、可用性、认证、公钥、包格式/快照布局尚未提供，
本轮只同步规划并保持当前 APK 不变，不访问设备、不部署服务器、不执行安装或测试。

## 10. 小容量分发服务器估算（2026-10-03）

用户服务器总磁盘 40 GB，计划约 30 多 GB 用于应用中心。先采用“构建/真机验证在
其它机器完成，服务器只保存发布产物”的预算；不是在这台服务器保留源码、构建树
或完整 Arch Linux ARM 镜像。下面 GB 为十进制，MiB 为 1024² bytes。

### 包体与去重依赖

本轮通过 HTTPS 从南京大学 Arch Linux ARM aarch64 镜像读取 core/extra/alarm/aur
仓库数据库，只下载约 10.9 MB 索引，不下载应用包、不操作真机或模拟器。
索引 URL/hash 在 downloads/server-capacity/*.json，计算记录在
tmp/server-capacity-estimate-20261003.json；这些都是项目内忽略的调研缓存。
官方包页面提供的是安装后体积，服务器预算采用索引 CSIZE 压缩包体积。

|应用|当前索引版本|本体 MiB|本体及必需依赖 MiB（每款独立计算）|
|---|---|---:|---:|
|foot|1.28.0-2|0.30|39.5|
|mpv|1:0.41.0-6|1.39|205.8|
|imv|5.0.1-2|0.07|137.0|
|LibreOffice|26.8.0-2|137.59|324.4|
|Chromium|153.0.8010.36-1|119.78|305.5|
|GIMP|3.2.6-2|23.74|249.8|
|Thunar|4.20.10-1|1.46|156.8|
|Mousepad|0.7.0-1|0.40|154.8|

这些是曾测应用名称的**当前仓库版本**，不是已通过项目验证的固定发布版本。
历史真机旅程证据仍以 Phase 6/6.1 分册中的 APK/应用版本为准。上表独立依赖列
包含共同基础库，不能相加作为共享仓库大小。

按名递归收集 depends 并去重、匹配虚拟提供者的明确 ABI 等号依赖，估算如下：

|集合|压缩包总量 GB|发布预算建议 GB（单份版本，未含 Blender/APK）|
|---|---:|---:|
|当前 7 款测试应用及中文/字体/基础供给集合|0.78|1～2|
|约 30 个桌面包目标，含办公/图像/Qt/媒体/工具|1.66|3～5|
|约 50 个桌面包目标|1.97|4～7|
|约 100 个桌面包目标|3.17|6～10|

这是容量估算，不是 libalpm 安装计划：没有求解完整版本不等式/冲突、下载并验签
归档，也没有计入全部可选插件、素材、语言、debug symbols 或编译依赖；虚拟包按
明确偏好或较小压缩体积选择。桌面包目标可能包含插件/多入口，数量不是严格独立
应用数；百项目标存在未解析 libpoppler.so=162-64，不能发布该集合。无关 findnewest
条目缺 NAME，已排除。预算留余量，正式发布必须重新求解一致快照并验证。

### Blender、版本保留与空间分配

当前 ARM 仓库索引没有 blender，其 aarch64 包页面本轮为 404；
[Blender 官方构建列表](https://builder.blender.org/download/daily/) 本轮只看到 Linux x64，
没有 Linux arm64。不能拿 x86/macOS/Windows ARM 包当 Swan 可用产物。
先为未来 ARM 构建**预留本体 0.3～0.6 GB、连匹配依赖的分发集合 1～2 GB**；
这是容量预算，不是已测包大小或兼容承诺，GPU/Wayland/PRoot Gate 尚未执行。

建议按约 33 GB 分发预算：当前版本包池 12 GB、旧版本 8 GB、APK/基础资源 3 GB、
目录/图标/有上限日志 1 GB、发布临时空间及空闲余量 9 GB。只存 aarch64/any，
相同包/hash 在多个快照间共享；首期保留当前及上一套完整发布集合，删除旧版本前
确认不再被目录或支持的已安装版本引用。媒体素材/AI 模型和服务器本地备份另预算。
当前单 APK 约 0.835 GB，包含基础资产；不要为每个应用复制整套 rootfs。

因此从容量看，首期 50～100 款通常桌面应用有空间；没有据此提升任何应用的验证等级。
编译空间须与分发空间分开：[Chromium Linux 官方构建要求](https://chromium.googlesource.com/chromium/src/+/main/docs/linux/build_instructions.md)
当前至少 100 GB 空闲盘，40 GB 服务器不能承担这类完整构建。上述预算不是服务器
磁盘实测，也不包含带宽、并发或可用性验收；部署协议仍待 §9 的服务器信息。

## 11. 独立分发与 TODO 重构（2026-10-03）

用户要求完全拆出服务器功能规划，重建全部客户端阶段 TODO 与逐款应用供给条目，并
形成 TODO 维护 skill。本轮改为设计交付，未继续实现先前准备的服务骨架，没有可运行
HTTP 服务/真实发布。服务器完整设计只在
[AppCenterServer/docs/plan.md](../../AppCenterServer/docs/plan.md)，不在此复制技术清单。

采用用户倾向的 APK 本地版本化启动表：已有 curated overrides、GuestProvisioner wrapper
与 GuestAppLauncher 提供承载基础；新 profile 契约尚未接入。服务器不下发 argv/exec/env，
只提供 app/包版本、runtime 和 launchProfileId。新启动方法需要更新 APK，允许范围内
沿用已知策略的已审版本可以更新服务目录。未知策略/身份不匹配拒绝，不猜测命令。

离线签名发布、内容去重、不可变 release、HTTP 下载续传与33GB预算均为计划，需要
真实包/DB/OpenPGP一致性、libalpm求解、主机HTTP测试和后续真机验证，不能以设计或
测试字节宣称已验证应用。没有操作真机/模拟器、安装 APK、部署或推送远端。
