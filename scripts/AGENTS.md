# scripts/ 命令行管线约定

制品策略：应用分发不签名、不验签；应用完整下载归档及其分卷使用服务随直链提供的SHA-256，下载完成或缓存复用后、解包前比较，不匹配则停止，不验证内部成员或已安装文件。通用/Wine补丁仍对照APK固定摘要；rootfs、字体、空间场景和内置组件不设摘要门槛。旧GitCode应用不重制、不重传，保留旧签名文件但不验证。Android APK签名及格式、路径、大小、依赖和版本检查保持。

## 执行授权

- 遵循[根目录第 4.1 节](../AGENTS.md#41-默认静态修改构建和安装测试由用户进行)：默认完成静态分析、修改、Debug 构建和安装，再交用户手动启动和测试；安装使用 `./scripts/install-linux.sh --configuration Debug --no-launch`，不自动启动应用。只有当前会话明确授权 Agent 测试，才运行主机或设备测试、smoke、探针、benchmark、应用启动和取证；下文流程与预算仅在已授权范围内适用。
- `build-linux.sh` 是包含主机测试的完整 Debug Gate，不作为未授权测试时的默认构建入口；默认加载 `scripts/lib/linux-common.sh`、配置 Java 代理后执行 `bash SpatialStudio/gradlew -p SpatialStudio :app:assembleDebug checkModuleBoundaries --console=plain`，保留构建必需的来源、签名、摘要与资产完整性校验。

## 默认环境

- 所有构建、安装、smoke、bench 和设备操作均从 WSL2/Linux Bash 发起；Arch 与 Ubuntu 共用 `bootstrap-linux.sh` 和 `build-linux.sh`，不保留发行版包装入口，也不向产物泄漏宿主发行版差异。
- 正式入口不得调用 `powershell.exe`、`pwsh.exe`、`cmd.exe` 或使用 Windows 路径转换。
- 所有本机差异只写入被 Git 忽略的根目录 `spatialstudio.local.toml`；首次使用从
  `spatialstudio.local.example.toml` 复制。脚本只通过 `lib/project_config.py` 读取并校验
  TOML，禁止 `source` 配置、重新引入散落的 `SPATIAL_*` 路径/端口环境变量或在正式入口
  硬编码 `/mnt/*`、Windows 工具位置和设备序列号。
- `adb.mode=local` 时由配置指定的全局 Linux adb 直接持有传输；`adb.mode=windows` 时设备 USB
  归 Windows，`scripts/adb-linux.sh` 自动启动 Windows adb 无界面 daemon，Linux
  client 再通过配置的 host/port 访问。`server_host=auto` 才解析 WSL 默认路由。Windows
  防火墙只允许 WSL NAT 子网访问配置端口，不得向任意远端开放。
  Windows冷启动首次最多等待8秒，启动/停止及连通轮询共用12秒恢复截止时间，须小于设备发现调用方15秒预算；慢启动不能被旧2秒超时截断，Windows服务仍使用配置端口。已有服务不可达时按剩余预算恢复，耗尽后明确失败。
- Windows X Server 是本地模拟器唯一另一项可执行 Windows 工具。只有
  `windows.xserver.auto_start=true` 时 `xserver-linux.sh` 才能直接执行配置中的程序和参数；
  其它 Windows 工具必须先扩展配置 schema、校验与文档，禁止绕过配置直接调用。
- 编译脚本统一加载 `lib/linux-common.sh`，按本机可选 `[toolchain]`、标准全局环境变量和工具自身发现机制解析 Android SDK/NDK、Java 与 Gradle 用户目录；不依赖 `tools/activate-host.sh`。Python 设备公共层仍优先解析 `scripts/adb-linux.sh`。
- 复用全局 Gradle/PICO、Rust/Cargo、Android、Java 与 XDG 缓存，不重定向 user.home、ANDROID_USER_HOME 或全局 skill。`TMPDIR` 与临时验证产物固定在项目 `tmp/`；缺失 Zig 时将锁定版本安装到用户数据目录并通过 `~/.local/bin/zig` 共享。

## 构建入口

- 空间场景的完整原始Bundle通过publish-spatial-environments.py调用通用最终制品发布器，全部匿名完整摘要核验后原子生成versions/spatial-environments.json；正常APK只复制该目录，不提取固件、不上传/下载场景负载。设备端与rootfs/补丁共用可写共享缓存；主机只有显式预置时才封装无代码asset splits，材料缺失不自动补下载，不在安装过程中授权目录或启动应用；操作见[沉浸场景](../docs/guides/SPATIAL-ENVIRONMENTS.md)。

- `prepare-usvg-linux.sh`：校验manifest固定的公开crate和补丁hash，生成共享SVG库构建源；Gradle的原生/Guest Rust任务和完整构建先执行，直接Cargo操作也需先准备。源码修改只放上游补丁，不改注册表缓存。

- `fetch-shared-fonts-linux.sh`：字体制作归显式补丁维护入口，结果随最终补丁成品提供；普通APK构建不通过该入口下载补丁制作材料或重复打包字体负载。

- `bootstrap-linux.sh`：Arch/Ubuntu 共用初始化入口，校验已有全局 SDK/NDK/JDK，复用全局 Rust、Cargo 工具、Meson/Ninja/Zig；缺失 Cargo 工具进入全局 Cargo home，缺失 Zig 进入用户数据目录。带补丁的 host PRoot/talloc 从锁定源码构建到 `tools/host-proot/`，保留 loader 地址约束；Arch 仅准备项目签名 keyring，不下载第二套宿主环境，Ubuntu 才准备固定 `tools/arch-host`。
- 项目Zig编译缓存默认放tools/zig-cache-global，标准ZIG_GLOBAL_CACHE_DIR可显式覆盖；清空项目工具目录即可排除旧Zig对象，已安装的全局编译器保留。

- `fetch-mesa-source-linux.sh`：从统一版本配置取得固定Mesa源码并核对原始摘要，用于源码维护或已授权的源码检查；Guest驱动和依赖由已发布最终补丁成品提供，普通APK构建不重新制作其负载。

- `build-linux.sh [--skip-bootstrap]`：Linux Debug 总 Gate；默认先执行统一 bootstrap，使用全局 Gradle/PICO 缓存增量构建，保留 Rust fmt/test、Gradle assemble/test/模块边界、arm64-only、16K LOAD、JNI 和资产检查。另以固定 rustc --test 编译 wayland-core/stop_barrier.rs 的生产状态机，输出只放项目 tmp；Android 依赖 crate 的主机排除不能跳过该故障回归。
  `test-window-close-linux.sh` 链接生产 peer_process.rs，实测 Unix socket 子进程 pidfd 身份、
  信号与退出；SO_PEERPIDFD 不可用必须报失败，不能把未运行的身份检查算通过。
- `run-arch-linux.sh`：有全局 pacman 时直接复用 Arch 宿主工具，否则进入固定 Arch 构建域；由 launcher 内部设置构建模式，不作为本机配置入口。ARM 目标依赖统一经 `lib/arch-build-common.sh`，使用项目 keyring、数据库、缓存与 sysroot，不写宿主包状态。
- `run-arch-native-linux.sh`：在支持用户/挂载命名空间的Linux开发机原生执行同一项目Arch工具链，保持真实UID和固定`/work`，启动构建代码前清除全部命名空间能力。挂载随进程树退出回收，宿主不支持时明确失败；该入口只用于开发机构建，目标设备仍使用单PRoot会话。
- Host libmpv 由 Gradle 直接调用 `build-libmpv-android-linux.sh`，复用宿主全局 autotools/Ninja 和 Android NDK，不为这条 Android 交叉编译路径初始化另一份宿主软件包。
- Gradle资产任务只调用Bash/Linux脚本；读取固定rootfs国内镜像清单和versions/environment-patches.json选中配方的artifact.json，仅编入链接、版本、大小、摘要及有序分卷元数据。已有发布清单直接复用，不下载rootfs/补丁、不执行补丁制作或打包运行负载，缺少有效清单明确中断；补丁制作和上传使用独立显式入口。
- 项目自身Guest代码从源码编译，编译依赖归项目工具链与正常依赖配置，不绑定补丁制作机的sysroot快照，不要求从GitCode取得中间静态材料。来源、签名与许可证校验保持；基础rootfs固定字节不随编译或补丁维护变化。
- PackageService 缓存绑定 C/头文件与构建脚本的文件状态；无 stamp 或输入变化必须重编，
  不能仅因二进制存在而复用。`test-package-identity-linux.sh` 使用项目 Zig 验证 tx 身份
  的短读、EINTR、随机源失败和连续生成，纳入 `build-linux.sh` 主机 Gate。
- `test-package-pages-linux.sh` 在选定的 Arch 全局宿主或隔离域链接真实 libalpm、运行生产 C 输出；同时校验宿主 libalpm 实际生成的 files 元数据，并覆盖损坏 framing、合法空文件、backup-only、缓存 count 漂移及行长度/合法控制字节，不替代 ARM PRoot 元数据 Gate。
  database-state-test 通过真实文件变动及 libalpm 验证缓存重载、旧分页/计划/提交拒绝、
  配置保留、并发 reader lock、外部锁保留及非读取 peer 超时后的锁释放；真实 libalpm
  空计划按 no-op 完成，验证丢响应/重载后的终态保留，不下载、安装或删除实际包。
  2000 包合成数据库仅位于项目 tmp，验证 list/search 分页、中文与快照漂移，以及
  2000 项升级、各 1000 项安装/卸载计划的真实 libalpm 准备与快照输出（不 commit），
  以及 1000 条转义路径的详情分页、reply 字节边界和整数类型范围。
  request-service-test 还验证生产 socket 分发与共享输入预算；编译与执行使用同一宿主 libalpm，Arch 直接运行，Ubuntu 用非 fake-root PRoot，以保留真实 SO_PEERCRED。verify 必须检查测试完成标记，不能只凭 PRoot wrapper 返回 0（fork 子进程可能掩盖父进程断言失败）。
  请求 schema 状态回归另有 16 项完成标记，坏输入不得改变确认 tx/计划/phase/event fd。
  desc 23 项 framing 与 local integrity 34 条 RPC 完成标记同样必需；prepare 先删除本轮
  reports，不能从上次结果假绿。覆盖 startup 损坏/重载/恢复、特殊文件、目录-cache
  对应、终态/stale plan、最小 desc/空库与宿主实际 writer，仍不替代 ARM PRoot。
  纳入 assembleDebug 后的主机 Gate；测试夹具免签名不改变产品 Required 签名策略。
- `test-package-requests-linux.sh` 用项目 Zig 运行 22 项真实 socket framing/输入预算测试，
  纳入 `build-linux.sh`；同源码可用项目 NDK 编译给指定模拟器，不替代 ARM guest Gate。
  另跑 package-request-test 的 65 项请求 schema 边界；test_package_requests.py 用固定
  seed 与 Python JSON parser 独立生成 4000 项语料，C 和 Android 原生都可消费同一文件。

- `build-proot-linux.sh` 的缓存绑定 PRoot 源码、补丁、构建脚本、版本清单及静态依赖的文件状态；缺少主程序或 loader、输入变化时重新编译，并清理旧 `.o/.d` 依赖，不能仅因二进制存在或 GNUmakefile 时间未变化跳过修复。
- `test-proot-seccomp-linux.sh` 在项目 tmp 构建锁定源码及全部补丁，实测原生内核、PRoot 加速与普通 ptrace 三种路径下的 SIGSYS；检查原始参数、返回值/errno、重复调用、fork/线程、无 handler 与被屏蔽客户端陷阱的 SIGSYS 终止、无编号兼容、fake-root avoider，以及被吞掉的已屏蔽宿主陷阱后处理器与屏蔽状态恢复。客户端零标记陷阱必须保留，宿主陷阱夹具在PRoot启动前安装；内核拒绝不得提前创建SysV对象，覆盖过滤叠加、参数、exec及TSYNC。普通ptrace缺少安全中介时明确拒绝过滤器安装。同时核对setns无效FD不能成功、unshare/clone/clone3原始namespace标志与调用内存保持、宿主拒绝必须报失败；另核对普通、Qt JIT、PHP及apk名称的memfd均使用真实内核结果，封印后pwrite确实被拒绝。新增statx回归核对非法参数/保留mask错误、目录FD及AT_FDCWD空路径、硬/软链接、删除后FD、虚拟UID及seccomp拒绝；宿主陷阱兼容不伪造出生时间。必须匹配父进程完成标记；不创建GUI，不替代ARM Debug真机验证。

PRoot netlink回归在外层安装真实seccomp ERRNO策略，分别拒绝AF_NETLINK创建及只读RTM_GETADDR发送；原生、加速与普通ptrace均须保持EACCES、实际AF_NETLINK描述符、空接收队列及普通Unix socket，禁止替换协议、生成成功ACK或打印接口/地址正文。该检查纳入test-proot-seccomp-linux.sh，不创建GUI，不替代目标设备的应用关闭复验。

补丁系列幂等检查由lib/check-patch-series.py在项目tmp的独立副本逆序验证，处理后续补丁覆盖早期补丁的情况；不在实际工作区反向应用补丁。Android共享内存key检查使用scripts/tests/android-shmem-key.c，核对失败及时返回及真实创建/查找/删除，不创建窗口。

## 当前设备入口

GitCode 固定输入的发布命名、上传、引用和清理统一按[GitCode 制品管理](../docs/guides/GITCODE.md)执行。


- Debug management_resize只选择已绑定管理主面板，经:spatial-window-host的PICO适配器请求物理像素尺寸；回执只证明调用完成，必须读取management_windows并查看management_capture核对实际边界、列数及布局，不操作Linux或媒体窗口。

- `smoke-device-linux.sh --configuration Debug`：只读已安装APK摘要、ABI、持久化rootfs状态及foot/yay/AppStream文件；不安装、不启动应用或会话、不创建/关闭窗口、不注入输入、不运行供给事务。缺少环境或版本不匹配时报告失败，保留当前状态。`--full`只增加GPU marker/资产检查，不能证明实际渲染；兼容旧`--skip-install`、`--quick`和`--loop-count`参数，均不能恢复批量开窗。

- `install-linux.sh --configuration Debug|Release [--allow-data-reset] [--no-launch]`：主APK安装成功后显式停止当前Android用户的旧应用进程；脚本不带 `--no-launch` 会随后启动新版，Agent 默认传 `--no-launch` 停止后不启动，安装后不追加启动或测试；只有当前会话明确授权运行时才省略该参数。普通Debug仅安装主APK，不依赖或自动部署预置资源包；显式--prepare-debug-cache时先用本机完整已校验成品准备无代码base及静态splits，缺材料停止，不自动补下载。设备缓存复用用户在欢迎页或设置授予的本机文件访问权限，Debug与Release均按开关自动写回并在核验后清理空闲副本；安装不授予权限、不主动触发迁移、不启动Guest或改写版本。
  指定独立验证包使用`--apk <项目内Debug.apk> --no-launch`，该入口不允许清数据或自动启动，安装身份来自明确指定的APK；`seed-debug-environment.py`显式严格补齐缓存，文件缺失/损坏或封装/签名/摘要失败非零退出。资源APK经统一ADB安装，客户端通过公开资源API在自身进程读取，不启动其他组件或修改系统开关，不写其他应用私有目录或用户HOME；只封装固定公开归档，缓存组件不随验证包卸载或清理数据而删除。
  用户交接默认不附带`--allow-data-reset`，签名冲突时保留数据并停止；明确允许清除且有可用备份与恢复方案时才使用。Release不包含Debug本地应用中心配置，重装rootfs不恢复此前下载的应用；正式来源未接通时不能把Release静态smoke交接为应用功能验收。
  只有明确的签名冲突且显式允许时才卸载重装；其它失败必须保留数据。Release 强制
  `keystore/keystore.properties`。
- `test-media-player-linux.sh [--skip-build] [--validate-only] [--source-profile hevc|avc]`：正式
  播放器产品 Gate，覆盖控制、音频、实际 TextureView 帧/reference、透明外缘/四角、
  动态画面、Surface 重建、Linux checker 共存、稳态帧率/丢帧与清理。Gate 不得为测试媒体
  主动启动 launcher/资源库；Linux 共存准备、抓帧与收尾均走显式 Debug Service。
- `test-background-video-linux.sh [--skip-build] [--validate-only]`：后台无窗口 Codec2
  基线，覆盖单路、多路、seek 和 1080p/2K/4K 场景；该 Gate 不证明 PICO 窗口出图。
- 本地模拟器按所选APK的下载清单取得固定rootfs与所选最终补丁，执行各卷及整体校验后再准备环境；不要求APK含rootfs或guest-base，不依赖制作机缓存。所选版本、清单及成品绑定保持，QEMU工具输入校验独立保留；模拟器入口对新清单的适配须完成后再声明支持。
- `benchmark-emulator-linux.sh`：同 rootfs AArch64 QEMU/PRoot 功能 smoke；其性能数字
  不得与真机比较；`gui` 在继承显示配置且宿主 Wayland socket 有效时使用 Wayland
  backend，显式 Windows X Server 配置或无 Wayland 时使用 X11。socket 软链接须解析后
  绑定进 Weston namespace；默认入口不得在 WSLg 环境强制走 XWayland。
  `gui-smoke` 验证 headless，`gui-wayland-smoke`/`gui-x11-smoke` 分别验证宿主后端；
  smoke 不代替人工点击、跨窗与拖拽验收。测试集须先上传到模拟器持久 home，
  guest 路径为 当前 UID 1000 账户的 `$HOME/SpatialStudioTestCases`。
- `bootstrap-local-emulator-gui-linux.sh`：在项目内Arch host经完整签名Syu安装Weston，不修改Guest镜像；local-emulator-linux.sh与import-apk按所选APK的固定下载清单准备基础镜像及补丁成品，项目程序使用对应构建产物，不从APK抽取rootfs或guest-base负载。
  `import-apk` 是唯一替换 rootfs/home 的入口；
  `gui`/`shell`/`exec`/`root` 只使用已有文件系统，不读取 APK，且必须保留客体修改；
  `gui-shell`/`gui-exec` 从其它 WSL 终端绑定正在运行的 Wayland socket，不创建新 compositor。
  本地额外软件只通过显式 `install-packages` 完整签名 `Syu` 安装；不得留下只有包装器、
  没有真实可执行文件却在 Note 中声称可用的命令。
- `config-linux.sh validate|get|path|show`：本机 TOML 的公开校验/只读接口；相对路径始终
  以仓库根目录解析。`test_project_config.py` 覆盖参考配置、非法配置、缺失配置提示及
  local ADB 路由和 GUI 后端选择，必须保持在宿主构建 Gate 内。
- `xserver-linux.sh ensure`：只为本地 GUI 模拟器复用或按配置启动 Windows X Server，
  成功时 stdout 只能输出最终 `DISPLAY`，诊断写 stderr。
- `provision-test-apps-linux.sh local|device`：device 分支启动本地应用中心、配置选定真机的
  USB reverse，通过实际 Debug StoreController 安装 Mousepad 候选并核对实际来源/版本。
  只用签名目录和 HTTPS 直链，不调用 guest 镜像安装器。local 分支仅修改显式本地 GUI
  对照环境；本地 guest 安装器拒绝 device 参数，不作为正式供给入口。
- `test-file-access-linux.sh`：只验证已安装 Debug APK 的产品 UID 本机文件能力，不安装 APK/rootfs。通过统一 GuestAppLauncher 在 Documents/Download/Pictures 的唯一合成目录核验双向读写、编辑、复制/移动/删除、绝对存储别名、受限目录和会话重启。临时改变所有文件 app-op 后重新进入前台，finally 恢复原授权并删除自身夹具；撤销验证针对其它来源的既有文件，不把 Android 允许创建自身文件视为越权。运行前保存并关闭用户应用；只输出操作结果，不输出文件正文。
- `test-package-transactions-linux.sh`：Debug PackageService 故障 Gate；以固定 `git` remove
  plan 验证 stale 7003、AwaitingConfirmation 安全取消、取消终态按 tx 重连，以及外部
  pacman lock 7002。脚本只创建自己确认不存在的 `db.lck` 并在 `finally` 删除，不提交事务、
  不删除既有锁；报告不记录设备序列号。runtime/guest/package-service 任一前置失败时按
  `readyStage` 单列并停止，禁止把未运行的事务断言逐项写成业务失败。
- `test-provision-test-apps-linux.sh`：验证 device 到 service/install Gate 的路由、
  前置失败立即停止、参数拒绝；测试使用进程桩，不访问 ADB、模拟器或网络。
- `init-test-cases.sh`：删除旧 `SpatialStudioTestCases/`，复制 Git 追踪的 `test-cases/`，
  并逐条下载 `.remote-files` 中固定 URL/大小/SHA-256 的大文件。
- `push-test-case-linux.sh device|local [all|diff|相对路径]`：上传到 Debug 应用或本地模拟器
  的 当前 UID 1000 账户的 `$HOME/SpatialStudioTestCases/`。`all` 删除旧目标再复制；默认 `diff`
  只补充缺少的相对路径名称，保留同名和目标独有文件；指定路径只替换该文件或目录。
  设备使用统一 ADB 公共层，模拟器操作已有持久 home；禁止跟随源或目标父目录符号链接。
- `launch-guest-app-linux.sh`：Debug 真机应用启动只走显式 `RuntimeProbeService` 的
  结构化 argv，并以新 `container_opened` 作为成功后置条件；不得把 `am broadcast`
  的返回值或 `startservice` 文本当成应用出窗成功。
- `open-media-player-linux.sh`：Debug 真机媒体打开只走显式 `RuntimeProbeService`，先验证
  app-private 文件存在，再以匹配 `mediaId` 的新 `PLAYING` 事件作为成功后置条件；不得恢复
  `DevProbeReceiver` 广播入口。

这些入口的 Python 实现共享 `lib/device_common.py`，禁止再复制设备发现、ADB server
端口选择、签名冲突、rootfs 恢复、日志轮转和下载校验代码。

## Device Gate 约定

- appcenter_device_gate.py的audit按当前客户端清单核对全部=官方可下载入口、其他=未收录本地入口，要求来源与分类一致且两者互斥；内置终端保留开发。未知本地入口无需APK图标，使用实际desktop图标或通用图形，不能因缺图标删除用户入口。


- 当前APK构建、安装、应用供给接入、smoke、benchmark和其他设备实验统一使用Debug及本地testing来源。只有用户当轮明确要求Android Release专项才进入对应分支；任务完成不自动附Release换装命令。目录releaseId和Guest优化构建不是Android Release，脚本Release分支只验证静态项。
- PICO OS logcat 只可靠保留 INFO+；DEBUG 事件必须读取 app-private JSONL。
- JSONL 是轮转文件；段内断言使用唯一 run/request ID 或末行 sentinel，禁止用固定字节
  offset 匹配旧事件。
- 常规回归只读运行，报告写入项目内`tmp/`；禁止批量创建图片、色块、方向、父子、多窗口、popup/subsurface或关闭循环探针。不得换脚本名称或参数绕过；动态验证只针对当前改动和具体故障，使用所需最少窗口，优先复用已有自有窗口。
- 签名冲突卸载会删除 app data、rootfs 和 Linux home，须有当前会话明确的数据清除授权；恢复后的 rootfs READY 及 foot/yay overlay 检查交用户手动执行，或在当前会话明确授权 Agent 测试后执行。
- 自动媒体 Gate 的输入固定 URL 和 SHA-256，下载只进入 `downloads/video/`；设备临时
  媒体和 probe cache 必须在 `finally` 中清理。
- 手工应用测试数据的小文件直接在 Git 追踪的 `test-cases/` 维护，大文件只在同目录
  `.remote-files` 记录文件名、HTTPS URL、大小和 SHA-256。本地生成目录为 gitignored
  `SpatialStudioTestCases/`；初始化会删除旧目录，日常新增或修改后按需上传。
- 模拟器测试集使用持久 home 内副本；缺少目录或命令引用的测试文件时，
  必须在启动 guest 前失败并提示上传命令与对应路径。

`test-renderer-sync-linux.sh`链接生产同步实现，检查真实FD的超时、就绪、挂断及无效描述符，以及缓存同步瞬态重试和永久错误；Debug构建入口执行，不能替代GPU真机同步检查。


### 真机验证次数与窗口预算


- 本节仅约束当前会话已明确授权的 Agent 测试；未获授权时不复现、不启动应用、不运行测试，完成静态检查、构建及仅安装后交用户手动测试。应用降级、最终交付版本和 Gate 的证据要求不构成自动测试授权。
- 应用故障先按根规范确定目标设备与运行架构的支持范围；只采集能区分具体底层错误和宿主能力限制的证据。已有证据明确缺少能力时标受限并结束该范围的实验，不把启动成功作为继续修改或开窗的强制目标；用户接受降级并改变配置后，仍须实际验证该配置的运行行为。
- 当前会话已授权测试时，在最终交付的 Debug 版本上动态验证授权范围内的受影响行为。图形应用通过正常产品入口启动，确认进程未异常退出、实际 Surface 画面正确，并执行原故障对应操作；底层修复在目标设备检查真实调用、输出及相关保护合同。安装、签名、摘要、主机测试或孤立原语通过仅证明各自范围，不能据此报告应用可用、原故障已修复或设备 Gate 通过。
- 开始前说明本次问题、受影响检查、必要开窗数量及停止线；常规回归没有开窗步骤。复用版本及配置匹配的已有证据；普通诊断默认一次最小复现、修复后一次针对性验证，不默认启动完整矩阵。日志已经定位的确定性失败无需为凑复现轮数再开窗；最终修复仍须实际复验。
- 独立开窗用例串行执行：启动一个目标，等待就绪或明确失败，完成操作、状态/画面/日志判断及必要清理，再进入下一项。不得在两三秒内连续启动一系列独立测试窗口，不用固定短间隔批量弹窗；多窗口或父子窗口验证可创建用例必需的窗口，但须提前说明数量和用途。没有现有目标窗口时，按本轮预算创建必要测试窗口，不因减少开窗而省略动态验证。
- 同一构建和配置下，确定性检查通过一次即可；达到成功证据后停止。失败先读本次日志、状态和像素定位原因，不靠重复运行碰运气。同一确定性失败不原样重跑；已确认的瞬态环境故障修正后最多补一次重试，仍失败则停止该项并报告。
- 修改或修正前置条件后，只重测受影响项；出现新故障或新证据时，说明新增检查回答的问题并调整预算，继续最小诊断，不把默认轮数当作未验证即停止的硬上限。共享窗口、GPU、输入或生命周期变更也只执行受影响的最小专项，不附加批量图形矩阵；通过后停止该场景。
- 常规回归不运行开闭循环或图形矩阵。特定问题确需重复状态切换时，仅覆盖该问题，使用最小次数并说明停止线；长稳、泄漏或压力测试只在用户明确要求对应专项时执行。
- 优先在同一个自有测试窗口内完成状态切换、采样和不同内容检查；顺序执行独立用例，及时关闭本轮自建窗口。只有多窗口、父子关系或共存验证才同时创建多个测试窗口，并限定为该用例必需的数量；不关闭或重建用户窗口来腾出测试环境。
- 现有入口不能选择失败项时，使用最小独立Debug用例或先拆出该项，不能因入口粗粒度启动整套开窗矩阵。局部通过只记录局部证据。
- 性能统计样本与功能开闭轮数分别安排。benchmark 的既有最低样本数保留，尽量在同一窗口/会话采样；只有测冷启动或重建时才按样本创建窗口。不把功能诊断当作性能测试扩大样本，也不重复跑无关分类或全套套件。
- 用户指出频繁开窗或要求减少测试时，立即缩减用例并放慢节奏；要求手动测试、停止、暂停或禁止测试时，立即结束指定测试范围，只收尾必要的自有资源清理及已授权部署、文档，不换名称继续实验。后续要求继续修改或安装不自动恢复测试授权。
- “由用户手动测试”表示 Agent 仅完成静态检查、构建和安装，不保留基础启动、画面检查或受影响功能验证。默认交接“已构建/已安装，运行未验证，待用户手动测试”；设备不可用或安装失败时如实报告具体阻塞，不把静态成功写为可用，也不为补齐动态证据反复申请测试。

## 不可回退的真机事实

- G3-A Vulkan/Turnip 与 G3-B EGL/Zink 走 L1；L2 dma-buf 在当前固件关闭。
- 默认 Linux buffer 为 1920×1080。内容圆角会把 framebuffer 四角打成透明，
  G3 固色断言中心像素 RGB(16,32,48)，不再使用旧全帧 hash
  `3300064823994729253`。2026-10-15共享GPU圆角改为连续覆盖率后，1920×1080、16px半径方向探针参考为`15729397130852663693`；实际四象限、四角11档alpha、预乘颜色及重复呈现均已核验。不得把旧整像素裁切的hash用于新圆角，也不得仅因hash变化更新参考；须先验证实际像素。旧失败及本次专项范围见device-validation-phase6.md，不推导完整smoke通过。
- popup 合成保持 top-first；多顶层共享同一 client 故障域，关闭状态机必须覆盖正常关闭
  和 stubborn client 的 `client_disconnect → term_sent`。
- 正式 HEVC 播放器使用 QTI Codec2 + Android audio；guest mpv L0 只作兼容/诊断路径，
  已删除的一次性 MPV/MediaCodec 路线选择脚本不得恢复为产品 Gate。

## 工具坑

- 所有 Cargo 构建固定 `CARGO_TARGET_DIR=<repo>/native/target`。
- Android 模块单测走 `testDebugUnitTest`，纯 JVM 模块走 `test`。
- `set -o pipefail` 下不要以 `producer | grep -q` 做 ELF Gate，避免 SIGPIPE 假失败。
- cargo-ndk 4.x 平台参数是大写 `-P`。
- Mesa GPU 源码补丁只在 `upstream/patches/mesa/`，新增流程见 `upstream/AGENTS.md`。
  `build-mesa-linux.sh` 对锁定 tarball 做 apply 门（含幂等再打）；
  `scripts/mesa/build-in-wsl.sh` 每次从 tarball 解开后用同一
  `lib/apply-patch.sh` 按文件名排序应用。禁止在构建脚本里 sed Mesa 源码，
  禁止用 grep 补丁正文当“已应用”门。ICD/EGL JSON 与 `$ORIGIN` RUNPATH 属于
  安装后 `reshape_mesa_prefix`，不是补丁。
- 新 Mesa 补丁落地后必须删掉已有 `downloads/mesa-artifacts/gpu-mesa.tar.zst`
  再跑 `scripts/build-mesa-linux.sh`（artifact 已存在时脚本跳过重编），更新
  manifest 的 patch/artifact sha256，并上调 `GPU_PROVISION_REV`。未重编、未上机
  不得把新补丁写成已验证。
- `test_mesa_kgsl_poll.py` 从锁定 tarball 应用 0003 后编译实际等待函数，使用
  模拟时钟/ioctl 检查零超时、回绕、重试和无限等待；总构建在资产准备后执行。
  这些宿主边界检查不证明设备内核支持或真实 Vulkan 同步/性能。

- test-guest-init-linux.sh 用项目 Zig/Rust 静态构建当前宿主架构的生产 guest-init，
  真实 socket 测试供给失联、子树排空、普通命令共存、无效帧与 subreaper 拒绝；
  仅在项目 tmp 操作，不执行包事务。纳入 build-linux.sh；不替代 ARM PRoot Gate。
  --with-host-proot 额外通过项目已有宿主 PRoot 复验，同样不代表 ARM ptrace 环境。

- `appcenter_device_gate.py` 仅 Debug 真机（拒绝 emulator-*），通过 DUMP 保护的 Provider 驱动实际 StoreController；覆盖签名目录、列表、离线卸载、缓存重装、另一候选保留和内置终端，保留选定候选给用户手测。`--mode open` 只请求现有统一启动；Command/TimedOut不等同实际窗口或像素通过。service.py启动时调用AppCenterServer/scripts/device.py恢复来源反向端口并从头显验证实际可达性，USB守护在断连后自动修复；这不启动应用或执行安装事务，也不能替代产品安装Gate。不复制设备序列号到源码。



- appcenter_device_gate.py 的 --app 来自与 APK 相同的版本选择列表（--selection）；宿主文件锁在ADB/服务操作前拒绝并发Gate；cycle 对实际 StoreController 执行安装→离线卸载→缓存重装，安装和卸载均单次请求直接执行并等待终态；并保持其它候选索引；检查固定共享入口包真实版本，离线/卸载/重装各步不出现当前策略声明的辅助入口。LibreOffice 三入口共包，删除/恢复按整套索引判断；open-twice 核验重复 BUSY 与占用释放，命令 TimedOut 不代表出图。

- appcenter_device_gate.py 的 audit/cycle 核验完整已安装列表、供给审查清单、每张实际图标绘制和512px源；用户未知入口仍可被发现，不以 NOTE 白名单过滤运行时列表。

- window_names_gate.py仅用于明确的窗口命名专项，不纳入常规回归；检查当前Provider的稳定身份，不解析标题正文日志，只清理本轮明确选择的窗口/文件，不停止用户会话。Task label证据不代替PICO导航栏头显目视。

- 普通应用动态验证必须消费实际持久偏好/启动快照；明确的独立诊断用例才可通过Debug Service的diagnostic=true使用诊断launcher，不能按应用名识别或改变产品窗口约束。常规smoke不调用此入口。

- window_names_gate.py --display-only只创建两个自有foot窗口，调用产品显示入口检查Android焦点、
  原tag/generation/peer复用、无新增窗口与失效/已关闭窗口拒绝；仅清理本轮窗口。
  不执行名称夹具/目录刷新，不把Android焦点写为头显系统最小化或空间位置验收。

管理窗口Debug截图及滚动检查使用DeviceDebugProvider的management_capture、management_tap和management_swipe，通过scripts/adb-linux.sh调用；只取当前绑定的管理Activity，不选择Linux窗口。先以PixelCopy截图确认坐标，再注入一次对应点击或滑动，结果位于app cache/device-debug；拉回本轮证据后精确清理JSON/PNG，不作为头显最终合成或实体手感证据。

PRoot目录FD回归使用bash scripts/test-proot-seccomp-linux.sh --suite dirfd，覆盖普通用户FD错误恢复、虚拟root旧路径、ptrace、文件/目录绑定及真实拒绝；root撤销祖先权限后的隐藏硬链接类型差异仍属已知旧缺陷，不纳入新增非root断言。

### PRoot系统调用耗时对照

使用当前Debug的python3 scripts/proot_syscall_cost_gate.py执行一次原生、既有单PRoot和最小ptrace对照；需要已准备的Arch ARM sysroot，保持原应用，不新建Linux窗口。入口核对真实UID、SELinux、CPU范围、nice、cpu/cpuset组及结果，任一不同即拒绝耗时判断，不自动重跑。微基准成功不代替原故障操作；设备权限错误保留，不能据单次差值发布性能修复。探针与子进程结束后清理夹具，不改会话亲和性或系统保护。

默认应用仓库由`AppCenterServer/scripts/initial-apps.py`自动从本机已有或公开下载合集生成；不要求历史快照、发布者私钥、既有应用服务或相同底座哈希。保留包原签名，并按本轮文件生成安装清单；Debug使用testing，Android Release仍拒绝testing。流程见[默认软件供给](../AppCenterServer/docs/initial-apps-validation.md)。

PRoot生命周期回归使用 `bash scripts/test-proot-seccomp-linux.sh --suite lifecycle`，在原生、加速及纯ptrace三种模式分别检查50项线程、fork、信号退出、exec及Guest ptrace通知；完整保护回归入口保持不变，真机须运行最终Debug内的相同ARM用例，不能由主机结果代替。

`initialization_gate.py`只接受`-PinitializationGate=true`生成的独立Debug APK，从ABSENT经正式RootfsInstallWorkflow完成冷初始化；拒绝正常包、Release和已存在的验证安装。cleanup仅卸载有本轮创建记录的`.initialization`包，不能清正常应用数据。验证沿用单会话/单合成器的每个运行时实例和既有IPC，不另造Guest安装命令；素材通过标准上传入口的受限`--package`传入。

截图专项Debug入口位于DeviceDebugProvider与DebugScreenshot：screenshot-snap-fixture验证固定嵌套矩形，window-screenshot-input的select-fixture把同一原窗截图和连续拖拽作为一次手势，screenshot-action按实际按钮坐标分发，screenshot-state只返回尺寸/阶段/控件位置，screenshot-pin-capture用PixelCopy取自有贴图窗口；screenshot-tooltip-capture取当前Editor的原生提示根，screenshot-action的hover-/leave-注入鼠标悬停、hint-调用实际按钮长按以集中核对定位与层级，不能把长按结果写为实体鼠标验证；text-point-fixture要求已选择文字工具后注入图像落点，text-reopen-fixture点当前文字中心，finish-text-fixture发送Enter，rotate-text-fixture按实际手柄坐标执行原子旋转。文字夹具固定为SpatialStudio，不接受任意正文；screenshot-state的save只含保存阶段/原生根尺寸/层级与控件坐标，save-dialog-*按保存窗真实坐标操作，save-path-fixture与save-name-fixture只创建本轮唯一目录和固定PNG名，不接受用户路径正文；PNG仅进入本轮私有cache和tmp，完成后精确清理，不代表实体键鼠或头显最终合成。

侧栏保留单个Adaptive Augment及真实小/大窗口尺寸，原生悬停只做箭头/按钮视觉反馈。Debug hand_protection_click的button=handle按当前24×40dp根中心投递真实Android触摸；mouse=true选择鼠标源，否则使用触摸源，direct仅验证功能业务回调，不得视为真实命中。hand_protection_state记录arrowClickable、clickExpanded及autoCollapseAt单调时钟截止值；side_panel_transition仍用于鼠标展开/收回及帧门控，夹具要求启用锁按钮，缺少该入口时使用现有功能按钮的最小专项，不改用户全局设置。点击展开须跨Exit保持，实际取证5秒到期及功能按钮触发后1秒截止、重复点击不延长及真实恢复24×40dp，不能通过隐藏View或单测冒记计时通过；鼠标悬停路径独立取证且无自动收起计时；原生注视/圆环和最终空间碰撞交头显确认，不由注入或View截图冒记通过。仅复用一个自有空播放器，不加载媒体或记录目光/输入正文，完成后按稳定WindowId关闭并精确清理捕获缓存。

`build-file-associations-linux.sh`复用全局Zig和项目ARM sysroot的GLib/GIO头与动态库生成轻量Guest元数据进程，由runtime-supervisor的preBuild打包；不下载第二套运行库。`test-file-associations.py`在项目tmp链接宿主GLib执行生产C源码，核对隔离默认设置读回、GAppInfoMonitor刷新、连续缓存查询、真实peer UID拒绝及断连退出；ARM/PRoot另以最终Debug验证，主机耗时不代替设备延迟。

凭据专项使用`keyring_device_gate.py --id initialization.<名称>`，只接受本轮初始化Gate创建记录对应的独立Debug安装；在真实共享总线通过标准libsecret存取固定非真实凭据，验证锁定旧保险箱不切默认、正常解锁后迁移及会话重启，保留源保险箱，不读取或清理用户凭据。`initialization_gate.py --id`与Gradle的`-PinitializationGateId`必须匹配，默认标识保持原值；已有验证安装不覆盖或删除。验证只创建自有数据，不新增图形窗口；最终原应用入口另做一次必要复验。

环境补丁制作与APK清单装配遵循[补丁制作与APK构建](../docs/guides/PATCH-AND-APK-BUILD.md)。普通APK构建仅做元数据和支持路径静态校验，不下载成品、不运行配方；最终补丁和应用合集的发布、分卷、缓存续传及各卷/整体SHA-256按[制品管理](../docs/guides/GITCODE.md)执行。不得用未实现的工具或清单字段宣称能力完成，实施状态记录在阶段TODO。

rootfs及补丁下载由Host下载器负责，首次rootfs下载独占初始化传输队列，本地解包复制时开始预取补丁，前一包安装与后续下载可并行；Guest安装保持单PRoot及串行写入。完整下载、分卷组装和摘要校验后才使用本地签名file仓库，不执行-Sy/-Su/-Syu、远程镜像回退或自动取钥。缺包/依赖/公钥或后置检查失败即停，不自动回滚或恢复旧环境。

- build-gpuclients-linux.sh仅编译并核对原Vulkan/EGL两个GPU探针，复用Linux构建域及AArch64/动态依赖检查；已退役的渲染对照不再生成或打包。编译不启动Guest或执行GPU验证。


独立初始化Debug可用-PinitializationGate=true、-PinitializationGateId=initialization.<用途>及可选-PinitializationGateLabel指定并存身份与名称；仍使用--apk和--no-launch仅安装。已有失败实例保留，不为再次手测删除pending、改写版本或清数据；新增实例在安装前确认包名不存在。
