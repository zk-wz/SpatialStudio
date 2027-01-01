# 应用启动与公共服务

[工程约定](../README.md) · [模块职责](../../../SpatialStudio/runtime-supervisor/AGENTS.md)

## 用户启动链

`GuestAppLauncher` 每次点击分配新 launchId，禁止因 foot 单飞拒发。普通用户终端/应用统一在 `GuestAppLauncher` 内先单飞准备同 UID 的原生 PipeWire 音频；失败只记录可观测降级，绝不能阻止应用启动，调用方不得自行编排或绕过；launch 带 Turnip ICD + `XDG_SESSION_TYPE=wayland` + `MESA_LOADER_DRIVER_OVERRIDE=zink` （子进程继承；不设 `DISPLAY`）。

Zink override 是 fd-less Kopper 真机通过的产品入口，不能回退系统 Mesa/DRM。Chromium GUI 的显示后端配置由 `:app-catalog` `ChromiumLaunch`维护；共享显示适配不隐式关闭沙箱，用户明确接受的降级由限定作用域的结构化启动配置声明，不改变 SRT 真实权限或系统调用结果。

普通应用在运行时使用权内等待持久偏好，按三档传递 SPATIAL_UI_SCALE_PERCENT 启动快照，子进程继承；不注入 GDK 字体 DPI 或分档 foot 字号，防止与整体呈现重复放大，不修改 rootfs/home 或文档。该元数据只由同 UID Wayland peer 消费，诊断/root/包服务不注入；窗口、渲染及坐标变换仍由 compositor 负责。

公共界面倍率档位为 100/125/150%；SettingsRepository 负责旧档位迁移。确认保存后的整应用重启仍通过 stopSession 维护准入与真实 SRT 退出观察，不给保护中的供给/包事务添加强杀旁路。

普通 GUI 与终端在每次启动时读取 Android 系统 Locale，与管理页 app.language 隔离；glibc localedef 在受保护供给命令中按需生成 UTF-8 目录，成功后原子发布并复用，运行中进程保留启动快照。诊断/包服务保持 C.UTF-8。无法生成时记录 guest_locale_unavailable 并使用 UTF-8 与 LANGUAGE 回退，不宣称应用缺失的翻译已补齐。

## 受管入口与应用兼容

[跨应用桌面启动](../../design/platform/DESKTOP-LAUNCH.md)共用 GuestAppLauncher 的 Wayland 和 GPU 设置及 GuestAudioComponent 的客户端路径。图形会话将受管 bin 放在本地命令之后、系统命令之前。按名称调用 xdg-open 时先恢复公共环境，随后执行 /usr/bin/xdg-open，用户默认项仍由系统解析。普通 MIME 处理器和显式环境入口都按已安装包版本生成。桌面启动器先移除调用方私有库、插件路径与 X11 设置，再将公共环境和目标声明按键合并交给 env。目录刷新和会话准备使用同一个生成入口。只变更 APK 受管的 XDG 目录。

应用包装命令从配方的 `guestSetup.wrappers` 生成。真实入口按 Guest 根目录解析绝对/相对软链接，支持指向本 rootfs 的 .l2s 目标；拒绝越界、循环、缺失及不可执行目标，不用脚本体积判断是否安装。LibreOffice 固定 GTK3/Wayland 并执行原启动器，初始化与重启由原启动链承担；卸载后清自身 wrapper，不假装应用仍存在。

stageHostFiles 通过注入的 prepareApplicationDefaults 调用 RootfsManager，覆盖会话已启动后才安装应用的首次配置准备；配置内容不放在应用 wrapper，执行时沿用本树供给使用权。

GuestProvisioner 不再替换 bubblewrap；精确识别遗留 shim，只恢复当前 pacman mtree 摘要匹配的 ELF 备份，缺少/旧版备份明确需要修复包。GTK wrapper 保留 Wayland 并继承公共会话 D-Bus；LibreOffice 交由原始启动器初始化，不直启 soffice.bin 掩盖/proc 权限错误。

## 总线与凭据

普通 GUI 与终端共用受监管的 UID1000 会话 D-Bus，地址固定于本次 runtime；独立应用启动及其子进程继承同一地址，GTK wrapper 不另建私有总线。启动准入同时核对真实 Started 登记和有界认证 Ping，未知或取消的创建不重发第二个 daemon；失败明确返回 session_bus_unavailable，不靠删用户 profile 锁、另建 profile 或关闭保护恢复单实例调用。

只有确认旧 SRT 退出后才清理平台自己的 session-bus.sock；非预期目录拒绝删除，进程退出后的恢复由新会话承担。daemon 激活日志可能包含登录 argv，不能写入 Guest 输出，状态和失败通过监督结果与 Ping 记录。

凭据服务在初始化、会话 RUNNING 和普通 GUI 启动前通过同一共享总线入口准备，Keystore 封存本机独立随机密钥，只经同 UID 的 SKR1 有界连接与 libsecret 加密会话交付；禁止把密钥写进 argv、环境、日志或 Guest 明文文件。私有离线 GNOME 组件不改变系统库/包数据库，已有服务不替换。旧默认锁定返回 LEGACY_LOCKED 并保留原数据，正常解锁后复制核验再切换默认，源保险箱不删；UNAVAILABLE 拒绝 GUI 启动，终端不被此项阻断。

源接口版本与证据见[凭据设计](../../research/runtime/credential-keyring.md)。

D-Bus、音频及密钥助手使用常驻服务提交句柄：有效 Started 登记解锁服务就绪流程，Exit 终态仍由同一 pending 登记完成。D-Bus 等待原预算内的认证 Ping；音频等待相同实例的原生注册表发布名为 `spatial` 的 `Audio/Sink`。核心或策略退出时另一端退出，音频失败仍是非阻断降级。密钥助手保留同 UID 握手与登记检查。

每个已登记的总线实例共用一个观察进程，控制连接只接收通道类型和抽象端点名。托盘、媒体和探测各自回连并双向核对 UID，不复用事件流。媒体退订只释放对应通道，最后一条通道断开后收回辅助进程。探测始终新建总线连接；没有可用观察进程时仍由 `dbus-send` 独立完成，不为探测创建观察进程。操作凭据的服务不并入观察进程。

普通命令、保护供给与退出等待接口不变，见[静默准备](../../plans/runtime/LINUX-STARTUP-WARMUP-PLAN.md#公共服务真实就绪优化)。

## 音频与 Wine

音频属于单次 SRT 会话。APK 分发[版本锁定的客户端、核心及图策略](../../../scripts/guest-audio/packages.json)，无需更新固定 rootfs。原生应用通过 `pipewire-0`，ALSA 应用经 PipeWire PCM 插件接入 `spatial`；同一核心为 libpulse 提供本地协议模块，不运行独立 Pulse 守护进程或系统硬件探测。普通应用只在 Guest 没有自身原生模块时补充独立的客户端库目录，不向整个 Guest 注入服务端依赖。

旧会话结束后只清理自有端点和锁，保留 Host 的 `audio.pcm`。

会话启动时如已有 Wine，或本次安装已完成受管入口步骤，提前提供[网络观察库](../../design/platform/GUEST-IDENTITY.md#普通应用网络接口发现)。ARM64 入口清除外部预加载配置后只接入这一份库。通过 `SPATIAL_WINE_NETWORK` 启用地址列表和仅地址的变化通知，适用于 wineboot、winedevice 和直接打开的程序。普通 Linux 客户端继续按原请求加载。

ARM64 Wine 在首次准备、切换运行库和重新初始化时，使用独立注册表值登记运行库字体的实际路径，避免 DirectWrite 只在前缀字体目录查找文件。保留用户字体和已有注册表值。见[网易邮箱大师复验](../../../AppCenterServer/docs/validation/netease-mailmaster.md#添加邮箱窗口闪退)。

Wine 全版本共用 APK 的 `guest-bin/spatial-wine`；普通供给与 Wine 归档完成自身安装和检查后都刷新同一受管入口，不通过音频归档打第二份启动器。新、旧前缀只在没有显式选择时提供 ALSA 默认值。ARM64 Wine 继承会话的 PipeWire 和 ALSA 配置，不再启动 x86 Linux 音频客户端。只有未升级的已发布运行库继续使用其原有的 amd64 客户端。

Guest 的 `PULSE_SERVER` 与 PipeWire 的本地监听地址均为 `unix:/run/spatialdesktop/pulse/native`，保留 [libpulse 禁用自动拉起旧服务的契约](https://github.com/pulseaudio/pulseaudio/blob/v17.0/src/pulse/client-conf.c)，仅设置变量不能证明协议可用。旧会话退出后清理该套接字并保留同目录下的客户端状态。

## 媒体与文件关联

GuestAppLauncher 为普通 GUI/终端及明确诊断入口注入平台 codec 环境，子进程继承 SPATIAL_CODEC_SOCKET；宿主服务实现归 codec-bridge，由 app 组合根延迟启动。本模块不加载 Bionic 媒体库，不解析 stdout 充当 codec 协议，不为视频创建第二 SRT 会话。

HostOpenBroker 拥有独立 v1 应用启动套接字，验证真实 Android UID、8KiB 帧、读取总预算及无 FD，向组合层交付类型化请求；不自行解释文件绑定或操作 PICO 窗口。统一 Guest 环境将客户端 Host 应用数据目录加入 XDG_DATA_DIRS，保留系统目录及用户覆盖；协议见[Host启动v1](../../../protocol/host-open/v1.md)，不得将 accepted 当作实际播放成功。

GuestFileAssociations 在已有 UID1000 会话复用单一 GIO/GAppInfo 原生元数据进程及 GAppInfoMonitor，Host 以抽象 Unix 连接与真实 Android UID 互验；v1 帧有容量、UTF-8、MIME 及 desktopId 校验。查询和设置默认均使用公开 GIO API 且读回确认，断连时原生进程退出，禁止逐次启动 shell 或解析 session 日志作为协议；临时 ELF 在连接建立后清理。

只有测试私有构造允许 cache 中的隔离 XDG_CONFIG_HOME，测试关闭连接并删除隔离配置。构建复用项目 ARM sysroot 及全局 Zig，不修改冻结 rootfs 基线或另打包 GLib。

## 输入法进程

GuestImeSession 持有单个同 UID 有界 v1 输入连接，在现有 SRT 以普通 Guest UID 启动固定 Fcitx 侧车。APK 固定组件只放独立 runtime 前缀，按冻结清单交付，制品检查不增加内置组件摘要门槛，不覆盖系统 lib/配置或伪造 ALPM 安装；插件、词库及局部 LD 环境只作用于该输入引擎。候选、按键和提交只通过长度受限 IPC 传输，不使用 stdout 或日志作为协议。

输入助手直接托管前台的私有 `dbus-daemon` 和 Fcitx，用实际发布的地址连接并取得引擎所有者后才监听。任一退出即结束该实例，另一端随同回收；助手意外退出时内核通知私有总线停止。Qt 模式只使用桌面总线，不启动第二个引擎。停引擎不关闭 Qt，断开 Qt 时先结束套接字双向通信，唤醒阻塞的读写并让对端退出。

输入法侧车关闭使用监督器的稳定 LaunchId 及精确受管 argv，等待正式退出并确认 socket 不可连接后清理，不按进程名宽泛终止。reset/stop 不启动引擎；冻结组件助手随其修订维护，Host 生命周期修复不得静默改写 a1 负载。

## 图形诊断

launchGpuProbe 按 launch 存活单飞 + VK_DRIVER_FILES/__EGL_VENDOR_LIBRARY_FILENAMES 显式分派 + egl 探针与 real-app 附 `MESA_LOADER_DRIVER_OVERRIDE=zink`（fd-less Kopper 入口；**禁用 LIBGL_ALWAYS_SOFTWARE**——zink 会强制 CPU pdev 并失败），不设 LD_LIBRARY_PATH）。

诊断用 Wayland/GPU/SHM 探针走命名明确的 probe 入口，不触发普通应用的音频前置条件。

Host/Linux 渲染对照已退役；GuestProvisioner 不再部署该对照程序，原两个 GPU 探针及其它正常工具沿既有 stageHostFiles 路径处理。普通安装不启动或清理用户 Guest 环境。
