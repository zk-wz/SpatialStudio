# 运行边界、进程与兼容实验

[Linux 运行底座（Spatial Runtime）](README.md)

## 入口和边界

用户从 SpatialStudio 进入桌面，首次使用创建账户并准备 Linux 环境，已有环境沿用原账户、应用和 Wine 前缀。应用中心、终端和文件打开共用单个 Spatial Runtime 会话与 Smithay 合成器。独立 Debug 模块 runtime-lab 只执行固定实验，使用单独 UID、临时目录和离屏窗口，不连接用户会话。

### Windows 应用与 Proton

用户在应用中心确认安装或更新可选的 Wine 扩展，随后从原入口打开 Windows 应用。扩展不会在首次准备 Linux、覆盖 APK 或启动应用时自行升级。准备、取消、恢复、已有前缀及盘符遵循[应用启动和初始化](../APP-CENTER-INSTALL-REQUIREMENTS.md#55-wine初始化失败与重新初始化)。共享和沉浸空间使用同一会话、窗口身份和关闭规则。普通 Linux 应用仍只执行 ARM64 ELF，不引入 x86 Linux 用户环境、第二个根目录或 Steam 容器。

新扩展使用同一版 Proton 的 ARM64 Wine、FEX、DXVK 和 VKD3D-Proton。Windows x64 指令经 ARM64EC 转译，x86 指令经 WoW64 转译；服务器、Unix 驱动及图形和音频客户端在 ARM64 上运行。Direct3D 通过对应架构的图形库进入当前 Guest 的 Vulkan 驱动，窗口经 Wayland 交给 Smithay，音频接入现有会话。渲染、应用退出和初始化分别报告，不能把没有出图的进程存活当成功，也不能在新扩展失败后另启旧运行时。

显卡直接绘制客户区时，Wine 可以停止给客户区分配 GDI 画布，但仍需保留可见顶层窗口及其 Wayland 父面。客户区随此父面配置、呈现和关闭。不可把缺少 GDI 画布当作窗口已关闭，也不由合成器替脱离窗口的图层持续发帧。子窗口、隐藏和真实销毁仍由 Wine 的窗口关系与可见性决定。

Windows 客户区从左上角到右下角应完整落在窗口内。外框、标题栏、客户区和子面的原点不是同一位置，不能拿装饰尺寸裁掉游戏画面。客户要求的分辨率、逻辑窗口和空间平面的实际像素可以不同，显示与指针换算必须互逆。使用已有前缀时不改写游戏存档、注册表显示偏好或全局缩放来掩盖几何问题。

Wine 按构建目标的 Linux 头文件选择内核写跟踪接口。PE 映像中的私有可执行节使用 Wine 原有的读取路径，在进程私有内存完成补零、混合架构修补和重定位后按节设置最终保护。这样不要求系统允许把写过的文件映射改成可执行页，代价是代码页不能按原文件在进程间共享。数据节、显式共享映射和普通文件映射保持原语义，不修改设备权限。

升级以已提交的 Wine 版本为准。未升级的用户仍能打开原有应用；更新后首次准备在原前缀更新系统文件，保留用户目录、存档、自定义模块和设置，不移动到 Steam 的用户目录。分开验收全新安装、旧前缀迁移、两种位宽的启动与子进程、D3D9/11/12 实际呈现、音频、输入和会话清理。性能结论需要相同内容、分辨率和运行状态的真机对照。

### 用户应用的 XZ 默认值

普通应用、终端和会话总线激活的子进程通过 [XZ_DEFAULTS](https://tukaani.org/xz/man/xz.1.html) 默认使用单线程，避免多线程 XZ 创建工作线程时受到系统调用限制。显式环境参数和命令行可覆盖默认值。多块压缩和解压可能变慢。保留 SRT 的过滤器判断及真实错误，不修改用户配置、包服务、系统工具或应用归档。

## 并发执行

同一客户进程内多个线程可同时创建子进程。每次启动独立传递环境和文件描述符，子进程只保留本次显式重定向的管道，父线程可独立读取结果和文件结束标记、等待对应子进程。

## 运行与退出

实验控制器在私有目录运行固定的内核直调及 SRT 用例。加载器装入 ARM64 静态与动态 Linux 程序，构造初始栈，将受管调用通过进程内 seccomp TRAP 交给 SIGSYS 处理器。按目录描述符与路径映射，普通读写直接走内核。保留 Android 限制和客户过滤策略，启动失败如实返回。

## 验收

通过独立环境的首装、已有系统数据保留、包事务、图形、Wine 与退出记录评估兼容性。产品包需单独验证安装、真实应用交互与长期稳定性。微基准只代表固定工作负载。

## 当前实现

正式 APK 使用 [Spatial Runtime](../../../../SpatialStudio/spatial-runtime) 提供的 `libspatial_runtime.so`，由[会话监督器](../../../../SpatialStudio/runtime-supervisor)启动 `guest-init`。产品启动、身份与文件系统约定见[产品路线](identity.md#产品路线)。

以下说明独立构建的[实验模块](../../../../SpatialStudio/runtime-lab)如何复现特定输入。Java 控制器选择固定 ELF 和参数，加载器处理固定的 ET_EXEC、PIE、PT_INTERP 与单层脚本解释器。用只读文件映射承载可执行段，私有匿名映射承载可写段，传入参数、测试环境与辅助向量。动态程序和依赖由发行版 ld.so 加载。Linux 程序接管线程本地存储后，处理器只使用原始系统调用和当前信号帧。路径调度覆盖 openat、openat2、newfstatat、statx、readlinkat、faccessat 和 faccessat2。进程内过滤器识别自身转发指令，内核继续执行 Android 继承策略。固定镜像无客户过滤器，宿主对 set_robust_list、rseq、faccessat2 和 io_uring_setup 的零标记 TRAP 返回 ENOSYS。客户注册的 SIGSYS 处理器可接收其他外部事件，无处理器时记录并终止。尚未覆盖任意自设过滤器、并发注册及任意信号嵌套。

绝对路径按会话根解析，初始化后关闭根目录描述符，sys、proc、dev 使用宿主绑定。相对路径按调用方目录句柄解析。父目录回退、绝对链接重定位及嵌套挂载由[路径解析](identity.md#文件系统语义)负责，身份由[会话身份](identity.md#会话身份)负责。早期切换评估中尚未覆盖完整的内部描述符可见性、无效客户指针和异常 ELF 输入。固定实验结果不能外推为这些输入已获产品支持。进程内代码没有引用 Tabby、systemd、命令参数或设备名。测试程序在同一发行版库的 chaseat 调用前后只计数，原样转发参数与结果。

## 内存策略查询

当宿主以零标记 SIGSYS 拒绝 [get_mempolicy](https://man7.org/linux/man-pages/man2/get_mempolicy.2.html)，过滤器数量与会话一致且客户未设置处理器时，返回 ENOSYS，交给调用者决定如何回退。保留客户信号处理和内核正常返回，不生成虚构的 NUMA 节点或策略。

同一条件下，宿主过滤器拒绝 `futex_waitv` 时也返回 `ENOSYS`。Valve Wine 在启动时探测该调用，按真实能力决定是否启用 fsync。SRT 不伪造等待结果，不拦截内核支持的路径，不覆盖客户自己的 SIGSYS 处理。

同样的宿主零标记、会话过滤器层数和客户处理器条件下，[Linux 6.12 明确保留的空号 295 至 402](https://github.com/torvalds/linux/blob/v6.12/scripts/syscall.tbl#L344-L347)按 [ARM64 未实现入口](https://github.com/torvalds/linux/blob/v6.12/arch/arm64/kernel/sys.c#L60-L63)返回 [ENOSYS](https://github.com/torvalds/linux/blob/v6.12/kernel/sys_ni.c#L18-L22)。不猜测调用者原意，不分派到其他架构的同名接口，不改变已分配调用或额外过滤器的处理。

## 应用兼容对照

实验模块通过可选构建参数将项目本地运行负载编入独立 APK。调用方只能选择已配置的用例，不接受外部程序、任意路径或参数。使用原版主目录搜索程序、设备查询程序与 Shell 工具执行最小任务。测试树在实验包内创建，包含隐藏目录、文件、目录链接与模拟 Wine 盘符。程序输出只在测试进程内核对，报告仅含计数、退出码及耗时。错误差异保留旧基线，另通过同一 UID 直接调用内核，逐项确认实际拒绝，任何漏项和新增拒绝均需报告。执行文件加载、应用功能、实际窗口与交互分别记录。

## 子进程与加载器

从应用中心或终端经软链接执行程序时，[读出 /proc/self/exe](https://man7.org/linux/man-pages/man5/proc_pid_exe.5.html) 应得到已打开主程序在客体中的实际路径，使[动态加载器的 $ORIGIN](https://man7.org/linux/man-pages/man8/ld.so.8.html) 指向程序所在目录。读取 /proc/self/exe 和以当前进程数字 PID 指定的 /proc/<pid>/exe 时应得到相同结果，fork 后按实际调用者识别。其他进程的链接继续由内核裁决。启动参数和 AT_EXECFN 保留原调用语义。无法反映射到客体或指向内部硬链接存储时沿用原入口，不暴露存储路径。

共享地址空间且等待子进程执行或退出的 [clone](https://man7.org/linux/man-pages/man2/clone.2.html) 调用中，若子进程有独立栈和信号处理表，SRT 为其系统调用分派临时配置[备用信号栈](https://man7.org/linux/man-pages/man2/sigaltstack.2.html)。客户提供的小栈仍承载客户代码，父线程恢复后释放临时映射。保留父线程和普通线程的信号栈、原始子栈布局及身份继承。

辅助向量 AT_PHDR 指向程序头表在进程中的实际地址。即使 ELF 没有独立的 PT_PHDR，也按[Linux 6.12 装载逻辑](https://github.com/torvalds/linux/blob/v6.12/fs/binfmt_elf.c#L1110-L1119)由覆盖程序头表起点的 PT_LOAD 换算段内偏移，加到该段已重定位的虚拟地址。静态程序和 PIE 共用此规则。

可写 PT_LOAD 中完全由文件提供的整页保留私有文件映射。这样程序修改只触发本进程写时复制，[MADV_DONTNEED](https://man7.org/linux/man-pages/man2/madvise.2.html) 后再次访问时能从原文件恢复，而不是丢失嵌入式资源。段首尾不完整页保留逐字节初始化；超出文件数据的 BSS 继续清零。不改变执行权限、原来的短读处理或客户进程的内存回收策略。

对照 [execve](https://man7.org/linux/man-pages/man2/execve.2.html) 与 [seccomp](https://man7.org/linux/man-pages/man2/seccomp.2.html)，exec 后过滤器保留、已捕获的信号处理器复位。采用独立静态加载器，将其自身可执行段与 Guest 区分，同一版本重复执行时加载器段位置稳定。受测 Linux ELF 请求执行时，先按目录解析并打开目标，借内核重新执行 APK 内的加载器，继承环境、参数、标准流、工作目录和未要求关闭的描述符。新进程重新安装信号处理器，沿用进程已有的过滤器。实验支持固定 ARM64 ELF、单层脚本与已测客户信号处理。加载器使用高地址以避开 QEMU 的低位内存映射。额外客户策略、通用信号语义与并发身份变更仍需验证。不改变宿主过滤器或 Android 权限。

## 图形实验

独立包依赖 compositor-host 的现有 JNI 接口和 image-decoder，复用项目的 Smithay、本机编译的 Android 渲染库和 XKB 数据。每次一个合成器、一个主测试窗口，Linux 通过运行目录中的 Wayland 套接字接入。Debug 使用 ImageReader 消费实际 GPU 输出，自动测试只在内存中比较图案或统计画面变化。目视复核可临时保存独立空白账户的实验画面，只提取合成器输出，复核后清除。先确认棋盘格、关闭及子进程退出，再按应用观察第一帧和交互。离屏不构成 Shared 或 Full 容器验收。

实验按 [ELF](https://man7.org/linux/man-pages/man5/elf.5.html)、[辅助向量](https://man7.org/linux/man-pages/man3/getauxval.3.html)、[clone](https://man7.org/linux/man-pages/man2/clone.2.html) 和 [execve](https://man7.org/linux/man-pages/man2/execve.2.html) 处理固定 ARM64 程序。继承平台过滤器，内部信号和客户处理器分别管理，不保留根目录描述符。仅覆盖已测 glibc 调用约定。任意信号并发、多层挂载边界、并发身份、硬链接异常中断和用户数据隔离仍需分别验证。实验目录只放项目固定测试资产。

桌面夹具保留标准动态库目录，供清空环境变量的子进程使用。GTK 解码复用现有 image-decoder、原项目的 JNI 和隔离服务。测量只在空白夹具的 Smithay 目标上发送固定按键或鼠标点击，不访问系统屏幕。记录首个非单色画面与操作后内容变化两个时间点，截图仅供当次人工判读。Tabby 需看到选择列表或可用终端，编辑器需看到新建标签，浏览器需看到实际页面，办公套件需进入文档。Wine 分别验证原生加载、前缀初始化与 Windows 应用的 FEX 转译，前一级不代表后一级。

### 本地通信路径

[Unix 域套接字](https://man7.org/linux/man-pages/man7/unix.7.html)的路径容量固定。客户路径可以容纳而宿主私有前缀导致超长时，bind 与 connect 临时打开父目录，以[当前进程的目录描述符路径](https://man7.org/linux/man-pages/man5/proc_pid_fd.5.html)定位同一个目录项。保留原文件名和真实内核错误，调用返回后关闭，不修改工作目录。抽象套接字、相对路径和原本可直接表示的地址保持原路径。文件名本身仍放不下时保留路径过长错误，返回地址的反向映射另验。

Swan 在实验程序直接调用 accept 时触发编号 202 的系统调用限制。按 [accept4 接口](https://man7.org/linux/man-pages/man2/accept.2.html)使用 flags 为零的 accept4，保留内核返回的描述符、对端地址和错误。程序名和连接内容不参与分派。办公套件使用上游启动脚本及 oosplash，实验界面选 GTK3 和 Wayland。编辑器测试资产使用应用中心维护的修订 8，避开历史实验修订的搜索改动。集成终端测试使用独立空白配置，不登录外部账户。

### 信号处理期间的文件访问

客户为 SIGSYS 处理器请求 `SA_ONSTACK` 时，SRT 也在对应线程的备用栈上接收信号，避免在 Go 等运行时的小栈上建立过大的 ARM64 信号帧。取消请求后恢复普通栈。实验包的 `apps-signalcase` 同时检查 2 KiB 栈边界、处理器栈位置和取消后的行为。

在实验进程中为同步路径调度保留 SIGSYS。客户设置全屏蔽信号处理器或显式改写返回现场时，仅为该内部信号保留可达性，其他位按客户设置恢复。对使用默认返回入口的固定 ARM64 程序，按 [Linux 6.12 信号帧](https://github.com/torvalds/linux/blob/v6.12/arch/arm64/kernel/signal.c)与 [sigreturn](https://man7.org/linux/man-pages/man2/sigreturn.2.html)在恢复前处理现场。客户自带返回入口的约定不改，不声称覆盖任意信号 ABI。

---

[下一节：产品路线、文件系统与用户身份](identity.md)
