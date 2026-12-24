# 独立运行时与桌面应用对照

[Linux 会话、账户与文件系统](README.md)

## 独立运行时首轮对照

2026-12-13，Swan Android 16 API 36 增量 20261204022939，Debug runtime-lab v1，独立包名和 UID 已通过包管理器确认。按[实验入口](../../plans/runtime/LINUX-RUNTIME-PLAN.md#实验入口)执行，无窗口，未进入原应用或使用其文件树。PRoot v5.1.107.90 加本地补丁至 0018，使用 -0、link2symlink、sysvipc 和最小绑定。进程内候选直接使用宿主真实身份。两者同一 Android 应用域，同一批程序，未模拟产品普通用户完整会话。构建和模块边界检查通过。

### 静态 Linux 用例

每行每端 2000 次，均满足测试程序中的预期结果。表中为最终构建单次批量耗时，单位毫秒。先运行 PRoot 再运行候选，未固定频率或清除缓存。getdents64 含目录回卷，openat 含关闭，root-dirfd 通过根目录句柄查询 sys/class。

| 用例 | PRoot | 进程内 |
|---|---:|---:|
| pread64 | 0.839 | 0.898 |
| statx | 162.410 | 7.658 |
| statx-empty | 136.084 | 4.043 |
| fstatat | 181.638 | 5.190 |
| nofollow | 169.064 | 4.582 |
| readlinkat | 159.025 | 4.987 |
| missing | 157.962 | 4.437 |
| notdir | 142.682 | 4.839 |
| openat-close | 190.349 | 7.244 |
| getdents64 | 5.603 | 3.611 |
| root-dirfd | 184.508 | 6.193 |

独立 sysfs 扫描共 3720 个入口，3644 次成功，16 个目录无法枚举，其他错误 0。PRoot 784.27 ms，15 EACCES、61 ENOENT。进程内 43.83 ms，76 EACCES、0 ENOENT。直接内核组共享同一静态 ELF 且不安装分派，81.24 ms，错误分布与候选一致。上游 src/path/canon.c 的 substitute_binding_stat 在中间分量查询失败时返回 ENOENT，与上述差异吻合，未逐条记录设备路径。保持真实拒绝，完整比较器报告 different workload results sysfs，不将此项计入等价提速。单次冷暖差异不能说明比内核更快。

### 动态 Linux 用例

发行版 libsystemd-shared 261.2-1，经 ld-linux-aarch64.so.1 加载，调用 sd_device_enumerator_new、allow_uninitialized、device_enumerator_scan_devices。只计枚举阶段，不含进程启动。第一版通过根目录句柄打开绑定时误入私有空目录，71 ms 结果作废。修正绑定并统计 chaseat 后，候选先行时为 1.074 秒，PRoot 为 24.438 秒。最终构建统一由控制器传入相同参数，PRoot 先行 26.084 秒、543590 次自愿上下文切换，候选 1.303 秒、0 次自愿上下文切换。计数来自调用进程 getrusage，不含追踪器。两组两端均返回 -13，16352 次解析中 11197 次成功，5155 次 EACCES，无其他错误，动态对照通过。最终约 20 倍仅适用于上述负载，不证明设备权限或串口功能恢复。

加载时确认 Android 继承 SIGSYS 零标记调用 99、293、439，固定实验程序对应 set_robust_list、rseq、faccessat2 以 ENOSYS 报告不支持。未验证任意客户过滤器、完整系统调用语义、设备上原版 systemd 262.1-1、Tabby、桌面、Wine 或保留用户数据的升级。无 Release 操作。实验子进程已结束，保留独立 Debug 安装，清理方式见实施计划。

### 独立运行时应用对照

2026-12-13，同一 Swan Android 16 API 36 增量 20261204022939，独立 Debug runtime-lab v1，按[应用验证](../../plans/runtime/LINUX-RUNTIME-PLAN.md#应用验证)使用空白账户与本地固定程序，未使用产品账户、配置或桌面。单次样本，单位毫秒，含启动开销。系统调用每组 2000 次，11 组结果一致。另取内核、进程内和 PRoot 三组逐路径比较，3720 条中内核成功 3644 条、拒绝 76 条，进程内全部相同，PRoot 把其中 61 条拒绝返回为不存在。比较器仍报告该差异。

| 工作量 | PRoot | 进程内 | 结果 |
|---|---:|---:|---|
| guest-base 261125 的 systemd 262.1-1 库枚举 | 27337 | 1233 | 各 16358 次 chaseat，11203 成功，5155 拒绝，最终 -13，自愿切换 543706 和 0 |
| 同版 udevadm info -e | 26531 | 1527 | 都退出 1，权限拒绝，标准输出为空 |
| VS Code 1.140.0-9 随附 rg 跟随链接发现 package.json | 268 | 16 | 两侧相同 258 项 |
| GNU find 跟随链接 | 313 | 23 | 两侧相同 258 项 |
| Bash 通配符 | 260 | 23 | 两侧相同 256 项 |

线程信号掩码、关闭描述符后 fork 加 exec、posix_spawn 管道通过。初版在清空信号处理器后发生 SIGSYS，实测 clone3 可用，保留内核清空语义并恢复内部调度。终端原先读取扩展属性遭拒，通过传统接口对照标准速率及标志后，伪终端标志往返和单字节传输通过。Smithay 棋盘格读到两种预期颜色。独立空白桌面下 VS Code 实际欢迎页可见，Tabby 两侧均停在启动页，旧组关闭超时后仅停止实验包。Firefox 遇到 GTK 图标加载断言，Impress 缺少动态库。以上均不能认定桌面可用。未做 Release 或原环境迁移。

补齐标准库路径、libsecret、hosts、图标、MIME 与隔离图片服务后，Firefox 已显示地址栏和空白标签，实验包无网络权限。内置终端能执行固定工作目录查询，一次 Ctrl+N 在 VS Code 欢迎页旁生成一个 Untitled-1，仍报告安装异常和 GPU 初始化问题。Tabby 1.0.238 已到达欢迎页。两侧使用同一应用二进制和启动参数，各自空白目录，旧组模拟 UID 1000，新组仍为应用 UID。Smithay 离屏图像 1920×1080，识别欢迎页后等待一秒，按下配置按钮到画面主体采样变化，PRoot 26.464991 秒，进程内 1.245222 秒。人工复核两侧同样列出默认 Shell、Bash、sh 与管理入口，均正常退出。新建终端进程内 1.856171 秒出现新标签并看到提示符，关闭超时后收到终止信号。测试未禁用串口或拦截命令。

旧组配置列表实测同一渲染进程下同时出现五个 udevadm。另用 apps-burst 在同一个 Bash 会话并行启动五次原命令，逐个等到结束。进程内 2.411962 秒，PRoot 74.186376 秒，均得到五次权限拒绝、退出 1、无设备记录。该项统计全部子进程结束，界面无需等待全部结束，不可将这两种耗时混用。Wine 261213-1 的 QEMU 加 Wine 11.21 版本查询通过，进程内 87 毫秒，PRoot 331 毫秒。空前缀首次注册表写入进程内退出 139，未生成系统注册表。以上均为单次样本。

后续在同一独立 Debug 包定位 Wine 11.21 启动。最初崩溃落在 QEMU 10.0.13 的 have_mmap_lock 访问线程本地存储处，加载器放在低 4 GiB 内的两个位置均失败。将固定映射移至 0x4000000000 后不再出现该段错误。随后两个运行时均退出 53。跟踪发现内置 DLL 访问经过 /opt/../desktop，精简实验树缺 /opt。补齐真实目录，按[项目引导流程](../../research/runtime/wine/README.md)对实验前缀执行显式更新，再撤下引导变量调用 reg.exe。进程内引导 51.133 秒，正常模式注册表写入 1.505 秒，均退出 0。两种位宽的 kernel32.dll 已生成，c: 为目录链接，z: 为 23 字节普通文件。离屏记事本窗口可见菜单与空白编辑区，首帧 8.185 秒，退出 0。仍有 c0000135、图形与服务诊断，未验游戏、DXVK、声音和用户前缀。此处没有同条件旧组 Wine 图形性能数据。

地址布局调整后同机复核，结果随设备条目数变化。3708 条逐项核对，内核与进程内 3638 成功、70 拒绝，旧组 56 项拒绝改成不存在，static 比较器仍标有差异。下表为单次经过时间，毫秒。进程内 statx 等路径操作明显减时，pread64 未见改善。systemd 两侧均 16319 次 chaseat，11179 成功、5140 拒绝，返回 -13，自愿切换 542478 → 0。

| 用例 | PRoot | 进程内 |
|---|---:|---:|
| statx × 2000 | 175.54 | 6.93 |
| fstatat × 2000 | 189.81 | 5.25 |
| openat 与 close × 2000 | 215.15 | 9.17 |
| pread64 × 2000 | 0.93 | 1.09 |
| getdents64 × 2000 | 5.40 | 3.88 |
| systemd 262.1-1 枚举 | 25991.39 | 1255.85 |
| udevadm info -e | 25763.30 | 1245.30 |
| VS Code rg | 261.86 | 10.29 |
| VS Code Electron 43.7.3 递归读目录 | 625.90 | 148.15 |
| GNU find | 261.77 | 9.79 |
| Bash 通配符 | 215.77 | 7.20 |

Firefox 157.0.1、Tabby 1.0.238、LibreOffice 26.8.0.3 与 Wine 11.21 版本查询均完成，子进程与终端用例通过。Impress 从上游 soffice 脚本进入 oosplash 和办公主程序，两组在出窗前退出 1。补齐 GTK、图标、语言数据、字体和动态依赖，独立会话总线及空白配置对照仍未解决。受测精简环境与正式安装不同，尚不能归因于新运行时。未触碰产品应用。

最终实验 Debug 复核。旧组和新组在相同 Tabby 欢迎页点加号，主体变化分别为 27.680316 秒与 1.784046 秒，复核两侧出现 Shell 提示符，固定 pwd 返回各自实验目录，发送 exit 后关窗均退出 0。直接关闭仍在运行的 Shell 时两侧都曾超时，单独保留该限制。配置列表新组再测 1.517255 秒，配置列表可见且退出 0。VS Code 恢复上次的 Untitled-1 后单次 Ctrl+N 只新增 Untitled-2，仍有安装异常提示和模块、GPU 诊断。应用输入来自合成器接口，不覆盖实体键盘、Android 输入法或 PICO 空间窗口。实验进程均已退出，目视复核文件和临时诊断源码已删除，保留独立安装和固定夹具。

### 独立运行时桌面兼容复验

2026-12-13，Swan Android 16 API 36 增量 20261204022939，runtime-lab Debug v1，同一独立 UID、私有测试树和离屏 Smithay，按[实验计划](../../plans/runtime/LINUX-RUNTIME-PLAN.md#应用验证)顺序运行。首次诊断的 LibreOffice GTK 初始化成功，osl_createPipe 在长度 46 的标识上报告 errno 36，再连接报告 2。修复宿主路径过长后出现编号 202 的 SIGSYS。加入 accept4 零标志转发后，确认管道创建成功。apps-socketcase 在同一对进程间检查短路径和长路径、同名绑定失败、真实接收、关闭和删除后找不到，两组通过。随后捕获 CannotActivateFactoryException，确定 libdeployment.so 经过 libhelplinkerlo.so 依赖 CLucene。补入 CLucene 2.3.3.4-17，移除临时诊断。按[上游启动逻辑](https://github.com/LibreOffice/core/blob/master/desktop/source/app/app.cxx)区分初始化和显示，实际使用 26.8.0.3 的 soffice 脚本与 oosplash，GTK3 Wayland，--nologo。Impress、Writer、Calc 分别显示含侧栏的幻灯片、文字编辑区、单元格网格，首个有内容的帧分别 2.145、2.848、2.168 秒，均正常关闭。未验证存盘和播放。

早先 1.140.0-9 工作目录含临时搜索改动。独立实验现使用 1.140.0-8，按 ARM64 原生模块所需补齐 libxkbfile 和 libutil，未修改应用。rg 测试 258 条一致，PRoot 277.62 毫秒，进程内 11.32 毫秒。Electron 递归目录读取分别 636.10 和 190.73 毫秒。空白账户关掉可选登录提示，Ctrl 加反引号后输入 pwd，看到一次回显和实验工作目录。按应用中心 ChromiumLaunch.adjust 的优先级补齐默认启动参数后，原配置再次 Ctrl+N 只新增 Untitled-4，未再见安装异常提示、keymapping 加载失败和 GPU 进程错误，仍有系统总线及文件监控诊断。不同于正式账户，不代表远程连接或完整应用审核通过。

在真实合成器上分别运行项目 guest-vk-probe 与 guest-egl-probe 的 solid 0 255 0 模式。前者报告 Adreno 840、Turnip Mesa 26.3.0、Vulkan 1.4.363，成功创建 1920×1080 交换链。后者报告 EGL 1.5、OpenGL ES 3.2、Zink 和 MESA_TURNIP。两次分别在 78.70、102.51 毫秒收到绿色像素并正常退出。该结果证明客户图形路径可用，不证明各应用全部走硬件、空间输出或零拷贝。

### 独立运行时 Wine 与应用操作复验

同一台 Swan B3110，Android 16 API 36，增量 20261204022939，独立 runtime-lab Debug v1，按[实验计划](../../plans/runtime/LINUX-RUNTIME-PLAN.md#应用验证)串行执行，空白实验目录。使用本机已有 Wine 261213-1 资产，原 apply.sh 和 verify.sh 耗时分别 6.271、1.507 秒，均退出 0。原受管入口显式初始化实验前缀，耗时 57.357 秒，系统注册表及两种位宽的 kernel32.dll 就绪。只测试脚本及受管入口，未运行产品下载、账户迁移或旧前缀升级。

原融合版 4.1-2 经受管入口启动最初退出 159。apps-signalcase 单独覆盖处理器内和返回后文件访问，初版两个子进程均死于信号 31。按[信号处理期间的文件访问](../../design/platform/runtime/execution.md#信号处理期间的文件访问)修正后两侧均通过并保留 SIGUSR2 状态。首次复测见游戏进程加载 Turnip、持有 KGSL 描述符，Unity 初始化 Direct3D，约 57 秒采样仍黑屏，测试结束时收到终止信号。调整观察时间并排除黑屏边框后，72.099 秒首次超过 500 个彩色采样点，再观察十秒，实际画面为主菜单和中文版本公告，累计 571 帧，正常退出 0。没有旧组同条件耗时，未测试关卡和帧率。实验包没有产品音频会话，FMOD 明确报告没有音频设备。没有采集麦克风或验证播放。

Firefox 离线页面实际呈现脚本计算结果 42，首个非单色帧 2.088 秒，退出 0，诊断仍有 Exception 与 No such file。VS Code 修订 8 使用应用中心参数，第一次仅见登录对话框，未算成功。实验控制器识别免登录引导后再打开集成终端，复核看到一次 pwd 和工作目录 /home/local，退出 0。apps-watchcase 使用临时文件写入关闭、改名、删除，两侧收到五项事件和对应改名标识。不能据此推断 Chromium 能监控全部系统路径。Tabby 配置按钮最终复测 1.242 秒，复核菜单四项，退出 0。仍有系统总线、文件监控与图形诊断。以上均为实验包内离屏窗口，临时图像已删除。

信号改动后最终 Debug 构建，apps 和 dynamic 各一次，顺序均为 PRoot → 进程内。systemd 枚举器 28.147 → 1.342 秒，自愿上下文切换 543656 → 32。两侧 chaseat 都为 16355 次，其中 11200 成功、5155 拒绝、无缺失或其他错误，均返回 -13。原 udevadm info -e 为 27.902 → 1.332 秒，两侧均退出 1 且无标准输出。修订 8 的 rg 为 235.25 → 10.68 毫秒、find 为 270.52 → 7.84 毫秒，两者均逐项匹配 258 条。Bash 通配符 236.78 → 6.62 毫秒，匹配 256 条。进程、伪终端、套接字、信号与文件事件用例均通过。工具测试包含拉起运行时和进程的开销，枚举器单独计时，以上均为单次样本。

### Spatial Runtime 路径与硬链接

2026-12-13，同一 Swan B3110、Android 16 API 36、增量 20261204022939，独立 runtime-lab Debug，按[产品实施顺序](../../plans/runtime/LINUX-RUNTIME-PLAN.md#产品主线切换)使用实验包固定资产。核心移至 spatial-runtime，产物 libspatial_runtime.so。apps-pathcase 初版九处 ENOENT，逐段解析后两组通过，覆盖根的父目录、绝对及相对链接、重命名、循环、非目录、末段不跟随及截断。当前构建进一步用外置空白目录映射 /account，进入目录后 getcwd、父级、绝对链接、/proc/self/fd 和按进程目录描述符读取 cwd 两组一致。未接触产品目录。

首轮逐段解析后 apps 的子进程、伪终端、套接字、信号和监控通过，rg 258 条一致，PRoot 261.81 毫秒，SRT 11.42 毫秒。动态枚举器两组 16366 次 chaseat，11210 成功、5156 拒绝，返回 -13，自愿切换 543886 和 0，耗时 32.750 和 1.985 秒。该数据早于后续硬链接和挂载改动。

apps-linkcase 先由真实 PRoot 开启 link2symlink 创建两个名字。SRT 初版 lstat 错认普通软链接。设备中工作目录和 Java 提供的私有根分别采用 /data/data 和 /data/user/0 表示，故启动时显式给出 PROOT_L2S_DIR 对应目录。复测 PRoot 写入、SRT 增删和改名通过。SRT 新建、PRoot 读取、SRT 继续增删也通过。核对 inode、fstat、statx 空路径、O_NOFOLLOW、EEXIST、删除最后一个名字后仍可通过打开描述符读取，结束时实验存储目录为空。未验证中断恢复、并发写入及完整包事务。

加入外置挂载后 gui-local-tabby-profiles 显示四个选项，按下至主体变化 2.204 秒，退出 0。gui-local-code-shell 首次有旧终端工作目录为宿主路径的恢复错误，新 Shell 可用。补齐相对进程目录描述符的反向路径，沿用同一实验配置，复测看到恢复提示及新一次 pwd 返回 /home/local，退出 0，无工作目录提示。不能区分旧存档刷新与反向路径处理各自的影响。仅离屏窗口，复核后删除临时画面，未验 Release。

### Spatial Runtime 完整系统启动

2026-12-13，Swan B3110、Android 16 API 36 增量 20261204022939。按[实施计划](../../plans/runtime/LINUX-RUNTIME-PLAN.md#产品主线切换)切分实验包、Next 和临时初始化包，全部 Debug，分别由包管理器确认独立 UID。Next 已有 Launcher 入口，未用临时账户覆盖其首次引导。apps-idcase 两组通过 root、普通 UID 1000、fork、exec、辅助向量、stat 和 statx 归属，SRT 另验附加组。未用明文凭据，未测试实际用户交互认证。

通过 -PspatialNext=true 与独立初始化包使用 APK 所列本地原始镜像和 261125 补丁，放在各自私有下载缓存，仍经产品安装器。仅使用现有 Debug 广播为测试环境创建随机凭据。第一次后台安装 20260815 成功，Android 前台服务限制导致准备失败。环境保留 pending，产品按原规则拒绝重放。打开主窗口后普通启动与控制握手成功，Bash 对 UID 1000、工作目录和系统版本文件的断言退出 0，停止后会话为 STOPPED。

第二个空环境从前台首次初始化到第 9/24 步后 install-firefox 失败。pacman 创建带尾斜线的目录时返回 ENOENT。最小 mkdir 用例复现，保留最后一级供内核创建后与 PRoot 通过。另见 dbus-daemon 已运行而 Ping 未就绪。apps-peercase 复现跨 exec 的对端身份不匹配。经父进程 fd 重开 memfd 遭拒，使用会话私有共享文件。SO_PEERCRED 转换后 dbus-send 通过。GLib 的 gdbus 报 Error sending credentials，SCM_CREDENTIALS 仅转换本进程自身的发送身份后普通连接成功。凭据服务禁止转储，proc exe 及进程启动时间查询不能可靠确认活跃客户端。增加客户端等待服务端确认，稳定复现原失败。改用记录锁关联 PID 后父子进程对照通过，两个 g_bus_get_sync 测试均成功，真实 credential_keyring_ready。保留转储保护、Android 权限和宿主对端检查。已停止临时会话并清理单独诊断程序。未修改中断环境版本记录。

---

[后篇：首装、身份与共享内存](session.md)
