# :runtime-supervisor 模块约定

制品策略：应用分发不签名、不验签；应用完整下载归档及其分卷使用服务随直链提供的SHA-256，下载完成或缓存复用后、解包前比较，不匹配则停止，不验证内部成员或已安装文件。通用/Wine补丁仍对照APK固定摘要；rootfs、字体、空间场景和内置组件不设摘要门槛。旧GitCode应用不重制、不重传，保留旧签名文件但不验证。Android APK签名及格式、路径、大小、依赖和版本检查保持。

凭据服务在初始化、会话RUNNING和普通GUI启动前通过同一共享总线入口准备，Keystore封存本机独立随机密钥，只经同UID的SKR1有界连接与libsecret加密会话交付；禁止把密钥写进argv、环境、日志或Guest明文文件。私有离线GNOME组件不改变系统库/包数据库，已有服务不替换。旧默认锁定返回LEGACY_LOCKED并保留原数据，正常解锁后复制核验再切换默认，源保险箱不删；UNAVAILABLE拒绝GUI启动，终端不被此项阻断。源接口版本与证据见[凭据设计](../../docs/research/credential-keyring.md)。

- 普通GUI与终端在每次启动时读取Android系统Locale，与管理页app.language隔离；glibc localedef在受保护供给命令中按需生成UTF-8目录，成功后原子发布并复用，运行中进程保留启动快照。诊断/包服务保持C.UTF-8。无法生成时记录guest_locale_unavailable并使用UTF-8与LANGUAGE回退，不宣称应用缺失的翻译已补齐。
- 会话启动在已有rootfs使用权内调用`rootfs.ensureFontEnvironment`，离线补齐共享字体及旧底座遗漏的Fontconfig默认规则；共享字体及Host入口供给失败返回`guest_environment_provision_failed`，不得启动PRoot后再冒称环境完整。规则与一次性升级策略归rootfs-manager，启动器不按应用设置字体或字距。
## 责任
单一 PRoot 会话：状态机、spawn（argv 数组，绝不 sh -c）、控制 socket 客户端连接、guest 注册表、
命令启停（LaunchOutcome，`launchCommand(argv, env, timeoutMs=60_000)`，**超时不杀进程
也不删 pending 条目**——TimedOut 仅表示等待 Exit 超时，不证明已 Started/exec 成功或仍存活，pending 保留到 Exit 消息，`stopLaunch`
对长驻 launch 才有效）、
`stopLaunch(launchId)`（kill 消息，幂等，返回是否已发出）、停止（shutdown→10s 退出观察→强杀→2s 退出观察）、输出有界
轮转、强停恢复；`GuestProvisioner`（**离线** `/usr/bin/foot` 即 Ready，禁止设备侧 `pacman -Syu`/`pacman -S foot`；
只 stage guest-bin / package-service；foot/mpv/Chromium 配置单一来源在
`:rootfs-manager.ensureIdentityDefaults`。**GPU 配方
ensureGpuProvisioned：使用已下载并完整校验的补丁提供的本地签名数据库、固定file仓库和appcenter-pacman.conf，仅安装缺失依赖，不刷新数据库或执行系统升级，不回退镜像，再解包 /opt/spatial-gpu Mesa 并写 gpu-provision-v1
marker，GPU/keyring 共享非排队准入，失败不阻塞 L0 线**；**GPU provision 与 foot 链解耦**：只在
app-lifetime scope 上幂等重试（marker 门控），终端可用性不依赖 GPU provision
完成；catalog GUI 必须等 GPU marker 成功后才 launch）、`GuestAppLauncher`（**每次点击新 launchId**，禁止 foot 单飞拒发；
`ensurePackageService` 只启 package-service（root）；已准入的安装事务切换仓库时由 `GuestAppLauncher` 在同一服务互斥与包写入租约中等待旧包服务真实退出，设置新仓库并重新启动；保留活服务拒绝切源检查，同源复用，不影响其他Guest进程。普通用户终端/应用统一在
`GuestAppLauncher` 内先单飞准备同 UID 的原生 PipeWire 音频；失败只记录可观测降级，绝不能阻止应用启动，
调用方不得自行编排或绕过；launch 带
Turnip ICD + `XDG_SESSION_TYPE=wayland` + `MESA_LOADER_DRIVER_OVERRIDE=zink`
（子进程继承；不设 `DISPLAY`）。Zink override 是 fd-less Kopper
真机通过的产品入口，不能回退系统 Mesa/DRM。Chromium GUI 的显示后端配置由
`:app-catalog` `ChromiumLaunch`维护；共享显示适配不隐式关闭沙箱，用户明确接受的降级由限定作用域的结构化启动配置声明，不改变PRoot真实权限或系统调用结果。launchGpuProbe 按
launch 存活单飞 + VK_DRIVER_FILES/__EGL_VENDOR_LIBRARY_FILENAMES 显式分派 + egl 探针与
real-app 附 `MESA_LOADER_DRIVER_OVERRIDE=zink`（fd-less Kopper 入口；**禁用
LIBGL_ALWAYS_SOFTWARE**——zink 会强制 CPU pdev 并失败），不设
LD_LIBRARY_PATH）。
诊断用 Wayland/GPU/SHM 探针走命名明确的 probe 入口，不触发普通应用的音频前置条件。
音频属于单次 PRoot 会话。APK 分发[版本锁定的客户端、核心及图策略](../../scripts/guest-audio/packages.json)，无需更新固定 rootfs。原生应用通过 `pipewire-0`，ALSA 应用经 PipeWire PCM 插件接入 `spatial`；不运行 Pulse 守护进程、协议模块或系统硬件探测。普通应用只在 Guest 没有自身原生模块时补充独立的客户端库目录，不向整个 Guest 注入服务端依赖。旧会话结束后只清理自有端点和锁，保留 Host 的 `audio.pcm`。

Wine 全版本共用 APK 的 `guest-bin/spatial-wine`；普通供给与 Wine 归档完成自身安装和检查后都刷新同一受管入口，不通过音频归档打第二份启动器。新、旧前缀只在没有显式选择时提供 ALSA 默认值。QEMU 只向被仿真的 amd64 loader 传入独立音频库。Guest 的 `PULSE_SERVER` 显式指定未监听的标准本地地址，是 [libpulse 禁用自动拉起旧服务的契约](https://github.com/pulseaudio/pulseaudio/blob/v17.0/src/pulse/client-conf.c)，不是服务地址声明或就绪证据。

普通GUI与终端共用受监管的UID1000会话D-Bus，地址固定于本次runtime；独立应用启动及其子进程继承同一地址，GTK wrapper不另建私有总线。启动准入同时核对真实Started登记和有界认证Ping，未知或取消的创建不重发第二个daemon；失败明确返回session_bus_unavailable，不靠删用户profile锁、另建profile或关闭保护恢复单实例调用。只有确认旧PRoot退出后才清理平台自己的session-bus.sock；非预期目录拒绝删除，进程退出后的恢复由新会话承担。daemon激活日志可能包含登录argv，不能写入Guest输出，状态和失败通过监督结果与Ping记录。

D-Bus、音频及密钥助手使用常驻服务提交句柄：有效 Started 登记解锁服务就绪流程，Exit 终态仍由同一 pending 登记完成。D-Bus 等待原预算内的认证 Ping；音频等待相同实例的原生注册表发布名为 `spatial` 的 `Audio/Sink`。核心或策略退出时另一端退出，音频失败仍是非阻断降级。密钥助手保留同 UID 握手与登记检查。普通命令、保护供给与退出等待接口不变，见[静默准备](../../docs/progress/LINUX-STARTUP-WARMUP-PLAN.md#公共服务真实就绪优化)。
## 并发模型（不可回退）
单 actor 线程（`IO.limitedParallelism(1)`）+ `Mutex` 门；socket 阻塞读在独立 IO 协程，消息经
Channel 交 actor。严格握手：连接后 5s 内 hello 且 **v==7** 才 ack/RUNNING；v 不匹配 → err 4011 +
FAILED；握手前非 hello → err 4009；断线 → FAILED + pending 全 SessionClosed。
## 不得承担
不做 rootfs 安装/校验（归 :rootfs-manager）；不接渲染/窗口/Wayland；不解析 guest stdout 当协议。
## 约定
- 错误码段 4006-4011；`runtime/supervisor-state.json` 原子写。
- PRoot argv：`-0 -r <rootfs> -b <runtime>:/run/spatialdesktop -b <home>:/home
  -b /dev -b /proc -b /sys -b <runtime>/devshm:/dev/shm -b <runtime>/sysfs-selinux:/sys/fs/selinux
  -b /:/mnt/android -b <rootfs>:<rootfs> -w <passwd HOME> --link2symlink --kill-on-exit --sysvipc
  /sbin/guest-init /run/spatialdesktop/control.sock`（整 /dev 覆盖 pts/ptmx/kgsl-3d0/dma_heap/system
  与 null/zero/urandom/random、/dev/fd→/proc/self/fd；/dev/dri 可见但打开被 SELinux 拒绝；
  /dev/shm 与 /sys/fs/selinux 由 runtime 目录提供——设备事实：host 无 /dev/shm、app uid 读 /sys EACCES）；
  env 显式重建（root 进程使用 HOME=/root、USER=root，普通进程使用 UID1000 账户快照的 HOME/USER/LOGNAME/SHELL，`PROOT_L2S_DIR=<rootfs>/.l2s` 宿主路径，会话启动前 mkdir），
  LD_*/Termux 变量不得继承。`--link2symlink` 不可省略：Android SELinux 拒绝 `file:{link}`，
  GCC/binutils 等包的 hard link 名会 `Permission denied`。扩展把 hard link 写成指向
  **宿主绝对路径** 的 symlink，因此 guest `/data` 仍只映射该 rootfs 的同路径入口。
  用户要求的本机视图独立映射到 `/mnt/android`，实际读写由 Android UID/DAC/SELinux 决定，
  不改 guest `/data` 或 Linux 根目录。`/mnt/shared` 是指向 `/mnt/android/sdcard` 的客体
  软链接；只使用一个宿主根绑定，避免多重非对称 storage bind 破坏绝对软链接解析。
  授权在 app-shell，guest 全进程共享真实 UID；不宣称其它应用私有文件、系统写权限或
  SAF-only provider 可用。已占用的 `/mnt/shared` 保留并明确拒绝准备，不覆盖用户文件。
  原 link2symlink 约束见 device-validation-phase2.md；本机文件验证见 device-validation-phase6.md。
- **launch 级双身份**：`launchCommand(..., uid: Int? = null, gid: Int? = null)`，uid/gid 必须成对；
  launch 默认 root（provision/pacman/GPU 探针）；终端 launch 带 uid/gid=1000（GuestIdentity，Phase 6
  「终端不自动 root」提前落地）；降权保留 caps_active（PR_SET_KEEPCAPS）供 su 提权；PRoot 假身份
  非 Android 级安全边界（guest 全进程共享同一真实 app uid），root 密码是 su 交互 UX 门，首次由用户设置且仅以 shadow 哈希保存。
- **会话启动责任**：`prepareStartLocked` 调用 `RootfsManager.ensureIdentityDefaults(rootfsDir)`
  （幂等；已装 rootfs 无需重装）。
- **guest-init 版本一致性**：session 启动前（prepareStartLocked）host 侧幂等重 stage
  `libspatial_guestinit.so` → `rootfs/sbin/guest-init`；App 更新后旧 rootfs 不得滞留旧协议
  （4011 缺陷已修）。
- 协议变更同步 protocol 文档 + api + runtime-ipc + guest-init 四处并升 IpcVersion。
- provision 配方：**禁止**为开终端跑 `pacman -Syu`。foot/yay/字体/base-devel 来自 APK
  guest-base overlay（产品 overlay 不得携带 pacman sync db）。`ensureKeyringReady()` 在开终端/商店事务/GPU pacman 前以 root
  跑 `pacman-key --init/--populate`（认 pubring 文件，不只认 gnupg 目录；秒级、无
  `-Syu`；失败不把 foot provision 标 Failed）。GPU loader只执行本地`pacman -S --needed`；禁止-Sy/-Su/-Syu、远程镜像及下载参数。缺包或缺公钥直接失败，GnuPG禁止自动取钥和Dirmngr访问。
- 前置：`/etc/mtab` 静态文件。SigLevel 保持 Required DatabaseOptional。
- **GPU_PROVISION_REV**：Mesa artifact 或 GPU provision 配方变化必须上调
  `GuestProvisioner.GPU_PROVISION_REV`，否则 marker 命中后 guest 仍用旧
  `/opt/spatial-gpu`。Mesa 源码补丁流程见 `upstream/AGENTS.md`。
- **离线包来源**：初始化不写远程镜像；包管理配置严格匹配唯一file仓库，读取APK准备的本地同步数据库，不发刷新或系统升级请求。
## 测试
JVM 单测：SessionStateMachine；需要验证 runtime/compositor/GPU 改动时显式运行
`scripts/smoke-device-linux.sh --full`，默认 smoke 不创建窗口。

- 普通应用提供 launchTerminalResult/launchAppResult 保留 LaunchOutcome；零退出码不证明窗口或单实例复用，TimedOut 不证明 Started。旧 LaunchId? 适配入口仅兼容现有调用，不得拿非空值通过窗口 Gate；协程取消必须继续传播。

- guest 注册表只接收本 session 已登记请求的 Started；相同 id/pid 重复幂等，未知请求、
  非正 PID、同 id 改 PID、活跃 PID 争用不得污染 guests。Exit 已登记 PID 必须一致，
  未 Started 的 pid=0 前置失败可收敛，重复/未知 Exit 不生成成功事件。普通命令写失败与 session
  关闭清登记；供给命令写失败保留登记，以便迟到有效 Exit 收敛保护；等待超时不清登记。该表不是子进程或 Wayland 连接生命周期证明。

- 停止的两段退出观察使用 isAlive + 可取消 delay，不把阻塞 Process.waitFor 包在协程
  timeout 中。强杀未证退出/观察失败保留 STOPPING、Process 句柄与 pending，不返回成功；
  重试停止继续观察，FAILED 也进入清理。只有观察到退出才发布 STOPPED；旧进程仍活着
  或存活状态未知时拒绝重新 start。取消向上传播，不伪造退出。
- 这不是整个停止链的硬时限证明：控制 socket 写入/关闭、文件持久化以及 OS 调用仍需
  单独验证。尚不能以这些等待测试替代包事务/未保存窗口检查或跨服务维护互斥。

- 会话在准备启动、读取/重 stage rootfs 之前取得 RootfsManager 使用权，保持到确认进程
  退出；超时/未知存活继续保留，FAILED 后确认退出可在 stop 或下次 start 释放。不得只
  在 startSession 调用期间持有，否则运行中仍可被重装。准备失败未产生活进程时释放。
- GuestProvisioner 的离线供给、测试客户端/GPU probe staging、GPU 与 keyring 前置路径
  都按整个操作持有 rootfs 使用权（包括等锁），维护独占期间返回 false，不修改文件。

- SessionMaintenanceAccess 统一供给、会话启动/命令登记与停止的准入；忙时拒绝，不排队
  成迟到停止。五类供给入口同时持有 rootfs 与会话操作使用权；停止资格在 actor 切回
  调用方之前存入 finally 可见变量，避免 prompt cancellation 丢失凭证。
- 供给的六处 guest 命令只走 launchProvisionCommand，登记时按 LaunchId 保护到有效
  Exit 或观察到整个会话进程退出；等待超时、调用者取消、SessionClosed 和部分写入失败
  都不能当作远端 writer 已退出。未知 writer 仍在时禁止普通停止强杀；失联保护按 v7 两端排空处理，ARM 回归待补。
  普通应用命令仅登记阶段持有准入权，不把所有常驻应用当作供给事务。

- GPU/keyring 供给通过 tryPackageProvision 互斥；前一个宿主操作未结束或有受保护命令
  尚未观察到退出时，新的请求立即拒绝。取消/超时不允许第二个 writer 抢入；已观察
  到会话退出仅清远端保护，不释放仍在运行的宿主操作。离线供给和 staging 继续走
  普通使用权，不因 GPU/keyring 忙碌阻塞 L0；这不替代商店/终端包事务的全局写协调。

- MesaArchiveInstaller 按 mkdir → extract → cleanup 顺序，仅明确零退出且无 signal 才
  进入下一步；mkdir/extract 未确认成功就不发清理请求，任一步失败都不写 GPU marker，
  不推断失败命令无副作用。异常和取消不得转为成功。
  marker 只在三步都成功后发布，GPU 外层保留 CancellationException 传播。历史通用261105使用26.2.2/rev18，261115独立增量升级到26.3.0/rev19；当前完整初始化261125直接携带261115的26.3.0/rev19负载。GPU身份由已激活的负载声明选择，旧初始化阶段不能写新标记，暂缓更新不能提前升级。增量脚本替换实际驱动及独立后置检查后才写新供给标记，通用版本仍由公共ledger提交；运行范围见environment-patches/261115/validation/upgrade.md，旧版证据不转授。

- maintenanceState 是准入状态的类型化实时快照，只含计数和标志，不暴露命令正文/ID。
  inspectMaintenance 只观察 Process.isAlive；确认退出或没有进程才释放远端命令和
  会话 rootfs 使用权，存活/未知则保留。它不发命令、不停进程、不重启、不写状态文件，
  不声称供给成功或把会话状态直接改为 STOPPED；仍活跃的宿主操作保持自己的使用权。

- withRuntimeUse 为跨步骤准备持有会话准入与 rootfs 使用权；拒绝时不执行 action，挂起
  期间不释放，异常/取消在 finally 释放。GuestAppLauncher 普通应用路径覆盖音频前置
  到用户 launch 的整个区间；它不是窗口存活或成功出图凭证。

- stopSession 的 canStop 在独占停止准入与 actor gate 内准备；false/异常不发送 Shutdown。finish 接收实际退出结果，并在 NonCancellable 中完成后才释放准入/gate，取消也不能跳过；prepare/finish 不得重入 supervisor。窗口许可由组合层注入，本模块不依赖窗口实现。

- 供给写失败仍向原调用者报告 Failed，不保留无人等待的 deferred；仅保留原 LaunchId/PID
  回执校验登记。有效 Exit（含非零退出）只证明该命令退出并解除保护，不补写 marker、
  不重发供给、不把原调用改为成功。断线后不能据旧回执解除仍存活会话的保护。

- 供给 Launch 显式传 protect_on_disconnect=true；Exit 只有 tree_exited=true 才释放
  对应保护，false 返回未知失败，不允许 marker。Host failure 有保护时跳过强杀，
  保留句柄/rootfs 使用权；guest EOF 排空实现见 guest-init。非当前版本回执不消费登记。
- keyring 初始化/填充与 GPU pacman 通过 gpg-agent --homedir /etc/pacman.d/gnupg
  --daemon 携带结构化 argv；agent 原 PID exec 命令，保护监管者保留该命令的失败状态
  并等待 agent 收敛，不以后台 agent 的零退出覆盖命令结果。不嵌套额外 PRoot。
  GPU 配方为 rev-9；正常 ARM GPG/GPU 准备已验证，原始 keyring 再升级和异常矩阵待验。

- 项目仓库公钥只从 APK 提供，在受保护 provision 写租约下导入/本地信任。GPU 受管 pacman 总是使用 appcenter-pacman.conf，配置缺失应失败，不回退镜像；应用中心和 GPU 使用同一个固定文件仓库。

- 所有 guest ELF 资产以同目录临时文件+fsync+原子rename交付，字节不变时不写；禁止截断运行中程序的inode。兼容shim只替换有实际包所有权的系统路径；首次安装前只清理APK自身确切的旧shim，不覆盖任意用户文件。

- PackageService 必须在受控 `gpg-agent --daemon` 命令下启动，活跃实例按完整固定argv匹配。避免keyring包hook隐式daemon继承libalpm输出管道而阻止EOF/提交完成；不能用等待超时当完成，也不因argv0都是gpg-agent就冒认其它provision命令。

- 换到新签名release的file仓库需没有旧受管PackageService驻留；运行中换源拒绝，不能让native旧内存仓库与新配置混用。切版前重启应用/会话，不清rootfs/home；旧包服务停止后删除appcenter/repos和bundles下非当前release的受管下载缓存，拒绝链接/危险目录。

- 应用包装命令从配方的 `guestSetup.wrappers` 生成。真实入口按 Guest 根目录解析绝对/相对软链接，支持PRoot指向本rootfs的link2symlink目标；拒绝越界、循环、缺失及不可执行目标，不用脚本体积判断是否安装。LibreOffice固定GTK3/Wayland并执行原启动器，初始化与重启由原启动链承担；卸载后清自身wrapper，不假装应用仍存在。

- GuestAppLauncher.applicationNames 只保存实际 launchId 对应的 Host 展示名，启动结果/guest 注册身份分别判断；不新增 guest IPC 字段，不把命名关联提升为关闭所有权。新启动清理已退出的名称记录。

- 普通应用在运行时使用权内等待持久偏好，按三档传递SPATIAL_UI_SCALE_PERCENT启动快照，子进程继承；不注入GDK字体DPI或分档foot字号，防止与整体呈现重复放大，不修改rootfs/home或文档。该元数据只由同UID Wayland peer消费，诊断/root/包服务不注入；窗口、渲染及坐标变换仍由compositor负责。

- 公共界面倍率档位为100/125/150%；SettingsRepository负责旧档位迁移。确认保存后的整应用重启仍通过stopSession维护准入与真实PRoot退出观察，不给保护中的供给/包事务添加强杀旁路。

- GuestProvisioner不再替换bubblewrap；精确识别遗留shim，只恢复当前pacman mtree摘要匹配的ELF备份，缺少/旧版备份明确需要修复包。GTK wrapper保留Wayland并继承公共会话D-Bus；LibreOffice交由原始启动器初始化，不直启soffice.bin掩盖/proc权限错误。

GPU rev-9 包含 Mesa surfaceless 的显式 Zink 无 fd Kopper 修复；原始 namespace、seccomp、共享内存及浏览器保护检查保持真实语义。真机范围见 [Chromium 根因验证](../../docs/research/device-validation-phase6.md#chromium-原始沙箱与-gpu-根因处理)。

- GuestAppLauncher为普通GUI/终端及明确诊断入口注入平台codec环境，子进程继承SPATIAL_CODEC_SOCKET；宿主服务实现归codec-bridge，由app组合根延迟启动。本模块不加载Bionic媒体库，不解析stdout充当codec协议，不为视频创建第二PRoot会话。

- stageHostFiles通过注入的prepareApplicationDefaults调用RootfsManager，覆盖会话已启动后才安装应用的首次配置准备；配置内容不放在应用wrapper，执行时沿用本树供给使用权。

- 单一Linux会话在spawn前申请specialUse前台服务，通知展示运行状态；仅真实进程确认不存在或退出后释放，FAILED和未知退出不提前释放。启动被Android拒绝则返回启动失败，不修改系统CPU策略、不自动重建PRoot；长期后台存活仍需真机验证。

- PRoot退出观察独立于控制socket及输出EOF；只确认退出才将活跃会话标FAILED并结算待处理启动，未知观察不释放使用权，旧进程观察不影响替换会话。Android phantom-process数量限制不能由前台服务或启动串行化豁免，设备级资源上限不由产品自动更改。

HostOpenBroker拥有独立v1应用启动套接字，验证真实Android UID、8KiB帧、读取总预算及无FD，向组合层交付类型化请求；不自行解释文件绑定或操作PICO窗口。统一Guest环境将客户端Host应用数据目录加入XDG_DATA_DIRS，保留系统目录及用户覆盖；协议见[Host启动v1](../../protocol/host-open/v1.md)，不得将accepted当作实际播放成功。

初始应用准备由GuestProvisioner持包写入租约复用固定file仓库、keyring及完整签名pacman事务；先用pacman -T核对最低版本，仅显式安装缺失目标以保留较新版本，GPU离线供给成功后才完成。活跃PackageService拒绝初始数据库写入；超时命令沿用现有维护准入，不抢删锁、不回退公网源。

初始应用事务及GPU供给之后，必须完成ensureProvisioned公共启动准备再写初始完成标记；真实desktop和已安装记录不能替代受控启动器。已完成的环境再次准备也执行该幂等公共步骤，以补齐旧版遗漏，同时保持用户主动卸载选择。

启动恢复在actor内于首次启动前执行且每进程只处理一次；已有当前进程持有的PRoot句柄时不清理会话或控制socket，迟到回调不得将新RUNNING/STARTING状态当成旧持久化残留。

GuestImeSession持有单个同UID有界v1输入连接，在现有PRoot以普通Guest UID启动固定Fcitx侧车。APK固定组件只放独立runtime前缀并按清单逐文件验hash，不覆盖系统lib/配置或伪造ALPM安装；插件、词库及局部LD环境只作用于该输入引擎。候选、按键和提交只通过长度受限IPC传输，不使用stdout或日志作为协议。

GuestFileAssociations在已有UID1000会话复用单一GIO/GAppInfo原生元数据进程及GAppInfoMonitor，Host以抽象Unix连接与真实Android UID互验；v1帧有容量、UTF-8、MIME及desktopId校验。查询和设置默认均使用公开GIO API且读回确认，断连时原生进程退出，禁止逐次启动shell或解析session日志作为协议；临时ELF在连接建立后清理。只有测试私有构造允许cache中的隔离XDG_CONFIG_HOME，测试关闭连接并删除隔离配置。构建复用项目ARM sysroot及全局Zig，不修改冻结rootfs基线或另打包GLib。

首次系统初始化用pacman -T查询实际缺少的GPU运行依赖，仅将缺失项交本地签名-S安装，不刷新仓库或执行系统升级；依赖齐全时跳过包命令。Mesa资产保持，供给marker为rev-18；保留依赖及签名检查，查询未知或失败时停止。

输入法侧车关闭使用监督器的稳定LaunchId及精确受管argv，等待正式退出并确认socket不可连接后清理，不按进程名宽泛终止。reset/stop不启动引擎；冻结组件助手随其修订维护，Host生命周期修复不得静默改写a1负载。

## 补丁执行边界

完整初始化包在同一包写入租约内按目标顺序执行安装、版本及desktop检查，然后立即执行对应标准IgnorePkg写入与独立验证；当前目标保护未成功不进入下一个目标。已有完整来源的迁移不调用初始安装或重铺覆盖层，只保护实际已安装包。保护脚本仅暂存其小型运行目录，不复制完整环境归档或组件负载到runtime；失败保留真实已安装结果，不回滚或提前提交环境版本。

初始准备、GPU供给与本地脚本补丁共用ensureProvisionSession，在actor gate内核对RUNNING、真实PRoot存活及控制输出后复用唯一会话；新启动沿用原退出/维护约束，不将重复startSession的拒绝误判为准备失败。补丁的维护准入、会话、事务开始、暂存、apply和verify以固定阶段及原因类别记录，失败不提交版本或重放事务。

网络下载与分卷组装归Host下载层，本模块只接受与APK清单匹配且完整校验的本地成品。版本、依赖和受管范围检查后，在唯一PRoot中按序执行；每包后置检查成功才原子提交日期环境版本，失败停止后续安装，不自动回滚。可与后续补丁下载并行，禁止并发Guest写入或由安装脚本联网补齐。

基础rootfs永久固定，高级用户终端自行升级不授权产品重装或自动降级。已有版本文件缺失、修改或与Host记录不一致时跳过更新，字体、GPU、IME及其他启动供给不得绕过；下载缓存恢复不授权重放中断的安装事务。契约见[补丁制作与APK构建](../../docs/guides/PATCH-AND-APK-BUILD.md)。

项目file仓库配置在options中Include标准/etc/pacman.d/spatialstudio-ignore.conf，创建空文件时不覆盖已有内容。供给源切换只更新默认pacman.conf中项目spatial仓库的旧Server行，不整体覆盖用户配置；用户IgnorePkg/IgnoreGroup/Include保留。应用中心成功事务追加名单与libalpm忽略规则由PackageService负责，常规升级不越过受管应用，终端显式强制更新归用户管理。

- Host/Linux渲染对照已退役；GuestProvisioner不再部署该对照程序，原两个GPU探针及其它正常工具沿既有stageHostFiles路径处理。普通安装不启动或清理用户Guest环境。

applyCapabilityPatch复用既有维护准入、单PRoot和真实apply/verify入口，补丁身份与日期目标版本分别传递；wine-前缀用于日志及暂存目录隔离，版本提交归调用方的独立ledger。该入口不自行写版本、初始化用户prefix、选择应用或联网安装。


离线pacman事务调用--prepare-repository前，必须从APK先原子部署package-service，不得依赖初始化末尾的GUI/tools供给；全新环境此时尚未具备共享工具。缺少APK程序明确失败，不跳过仓库处理或依赖旧环境文件。
