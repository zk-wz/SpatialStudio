# Spatial Runtime

## 入口和边界

用户从 SpatialStudio 进入桌面，首次使用创建账户并准备 Linux 环境，已有环境沿用原账户、应用和 Wine 前缀。应用中心、终端和文件打开共用单个 Spatial Runtime 会话与 Smithay 合成器。独立 Debug 模块 runtime-lab 只执行固定实验，使用单独 UID、临时目录和离屏窗口，不连接用户会话。

## 并发执行

同一客户进程内多个线程可同时创建子进程。每次启动独立传递环境和文件描述符，子进程只保留本次显式重定向的管道，父线程可独立读取结果和文件结束标记、等待对应子进程。

## 运行与退出

实验控制器在私有目录运行固定的内核直调及 SRT 用例。加载器装入 ARM64 静态与动态 Linux 程序，构造初始栈，将受管调用通过进程内 seccomp TRAP 交给 SIGSYS 处理器。按目录描述符与路径映射，普通读写直接走内核。保留 Android 限制和客户过滤策略，启动失败如实返回。

## 验收

通过独立环境的首装、已有系统数据保留、包事务、图形、Wine 与退出记录评估兼容性。产品包需单独验证安装、真实应用交互与长期稳定性。微基准只代表固定工作负载。

## 当前实现

[实验模块](../../SpatialStudio/runtime-lab/)独立构建。Java 控制器选择固定 ELF 和参数，加载器处理固定的 ET_EXEC、PIE、PT_INTERP 与单层脚本解释器。用只读文件映射承载可执行段，私有匿名映射承载可写段，传入参数、测试环境与辅助向量。动态程序和依赖由发行版 ld.so 加载。Linux 程序接管线程本地存储后，处理器只使用原始系统调用和当前信号帧。路径调度覆盖 openat、openat2、newfstatat、statx、readlinkat、faccessat 和 faccessat2。进程内过滤器识别自身转发指令，内核继续执行 Android 继承策略。固定镜像无客户过滤器，宿主对 set_robust_list、rseq、faccessat2 和 io_uring_setup 的零标记 TRAP 返回 ENOSYS。客户注册的 SIGSYS 处理器可接收其他外部事件，无处理器时记录并终止。尚未覆盖任意自设过滤器、并发注册及任意信号嵌套。

绝对路径按会话根解析，初始化后关闭根目录描述符，sys、proc、dev 使用宿主绑定。相对路径按调用方目录句柄解析。父目录回退、绝对链接重定位及嵌套挂载由[路径解析](#文件系统语义)负责，身份由[会话身份](#会话身份)负责。内部描述符的可见性、无效客户指针和异常 ELF 输入仍未满足切换要求。进程内代码没有引用 Tabby、systemd、命令参数或设备名。测试程序在同一发行版库的 chaseat 调用前后只计数，原样转发参数与结果。

## 内存策略查询

当宿主以零标记 SIGSYS 拒绝 [get_mempolicy](https://man7.org/linux/man-pages/man2/get_mempolicy.2.html)，过滤器数量与会话一致且客户未设置处理器时，返回 ENOSYS，交给调用者决定如何回退。保留客户信号处理和内核正常返回，不生成虚构的 NUMA 节点或策略。

## 应用兼容对照

实验模块通过可选构建参数将项目本地运行负载编入独立 APK。调用方只能选择已配置的用例，不接受外部程序、任意路径或参数。使用原版主目录搜索程序、设备查询程序与 Shell 工具执行最小任务。测试树在实验包内创建，包含隐藏目录、文件、目录链接与模拟 Wine 盘符。程序输出只在测试进程内核对，报告仅含计数、退出码及耗时。错误差异保留旧基线，另通过同一 UID 直接调用内核，逐项确认实际拒绝，任何漏项和新增拒绝均需报告。执行文件加载、应用功能、实际窗口与交互分别记录。

## 子进程与加载器

从应用中心或终端经软链接执行程序时，[读出 /proc/self/exe](https://man7.org/linux/man-pages/man5/proc_pid_exe.5.html) 应得到已打开主程序在客体中的实际路径，使[动态加载器的 $ORIGIN](https://man7.org/linux/man-pages/man8/ld.so.8.html) 指向程序所在目录。读取 /proc/self/exe 和以当前进程数字 PID 指定的 /proc/<pid>/exe 时应得到相同结果，fork 后按实际调用者识别。其他进程的链接继续由内核裁决。启动参数和 AT_EXECFN 保留原调用语义。无法反映射到客体或指向内部硬链接存储时沿用原入口，不暴露存储路径。

共享地址空间且等待子进程执行或退出的 [clone](https://man7.org/linux/man-pages/man2/clone.2.html) 调用中，若子进程有独立栈和信号处理表，SRT 为其系统调用分派临时配置[备用信号栈](https://man7.org/linux/man-pages/man2/sigaltstack.2.html)。客户提供的小栈仍承载客户代码，父线程恢复后释放临时映射。保留父线程和普通线程的信号栈、原始子栈布局及身份继承。

辅助向量 AT_PHDR 指向程序头表在进程中的实际地址。即使 ELF 没有独立的 PT_PHDR，也按[Linux 6.12 装载逻辑](https://github.com/torvalds/linux/blob/v6.12/fs/binfmt_elf.c#L1110-L1119)由覆盖程序头表起点的 PT_LOAD 换算段内偏移，加到该段已重定位的虚拟地址。静态程序和 PIE 共用此规则。

对照 [execve](https://man7.org/linux/man-pages/man2/execve.2.html) 与 [seccomp](https://man7.org/linux/man-pages/man2/seccomp.2.html)，exec 后过滤器保留、已捕获的信号处理器复位。采用独立静态加载器，将其自身可执行段与 Guest 区分，同一版本重复执行时加载器段位置稳定。受测 Linux ELF 请求执行时，先按目录解析并打开目标，借内核重新执行 APK 内的加载器，继承环境、参数、标准流、工作目录和未要求关闭的描述符。新进程重新安装信号处理器，沿用进程已有的过滤器。实验支持固定 ARM64 ELF、单层脚本与已测客户信号处理。加载器使用高地址以避开 QEMU 的低位内存映射。额外客户策略、通用信号语义与并发身份变更仍需验证。不改变宿主过滤器或 Android 权限。

## 图形实验

独立包依赖 compositor-host 的现有 JNI 接口和 image-decoder，复用项目的 Smithay、本机编译的 Android 渲染库和 XKB 数据。每次一个合成器、一个主测试窗口，Linux 通过运行目录中的 Wayland 套接字接入。Debug 使用 ImageReader 消费实际 GPU 输出，自动测试只在内存中比较图案或统计画面变化。目视复核可临时保存独立空白账户的实验画面，只提取合成器输出，复核后清除。先确认棋盘格、关闭及子进程退出，再按应用观察第一帧和交互。离屏不构成 Shared 或 Full 容器验收。

实验按 [ELF](https://man7.org/linux/man-pages/man5/elf.5.html)、[辅助向量](https://man7.org/linux/man-pages/man3/getauxval.3.html)、[clone](https://man7.org/linux/man-pages/man2/clone.2.html) 和 [execve](https://man7.org/linux/man-pages/man2/execve.2.html) 处理固定 ARM64 程序。继承平台过滤器，内部信号和客户处理器分别管理，不保留根目录描述符。仅覆盖已测 glibc 调用约定。任意信号并发、多层挂载边界、并发身份、硬链接异常中断和用户数据隔离仍需分别验证。实验目录只放项目固定测试资产。

桌面夹具保留标准动态库目录，供清空环境变量的子进程使用。GTK 解码复用现有 image-decoder、原项目的 JNI 和隔离服务。测量只在空白夹具的 Smithay 目标上发送固定按键或鼠标点击，不访问系统屏幕。记录首个非单色画面与操作后内容变化两个时间点，截图仅供当次人工判读。Tabby 需看到选择列表或可用终端，编辑器需看到新建标签，浏览器需看到实际页面，办公套件需进入文档。Wine 分别验证 QEMU 调用、前缀初始化与 Windows 应用，前一级不代表后一级。

### 本地通信路径

[Unix 域套接字](https://man7.org/linux/man-pages/man7/unix.7.html)的路径容量固定。客户路径可以容纳而宿主私有前缀导致超长时，bind 与 connect 临时打开父目录，以[当前进程的目录描述符路径](https://man7.org/linux/man-pages/man5/proc_pid_fd.5.html)定位同一个目录项。保留原文件名和真实内核错误，调用返回后关闭，不修改工作目录。抽象套接字、相对路径和原本可直接表示的地址保持原路径。文件名本身仍放不下时保留路径过长错误，返回地址的反向映射另验。

Swan 在实验程序直接调用 accept 时触发编号 202 的系统调用限制。按 [accept4 接口](https://man7.org/linux/man-pages/man2/accept.2.html)使用 flags 为零的 accept4，保留内核返回的描述符、对端地址和错误。程序名和连接内容不参与分派。办公套件使用上游启动脚本及 oosplash，实验界面选 GTK3 和 Wayland。编辑器测试资产使用应用中心维护的修订 8，避开历史实验修订的搜索改动。集成终端测试使用独立空白配置，不登录外部账户。

### 信号处理期间的文件访问

客户为 SIGSYS 处理器请求 `SA_ONSTACK` 时，SRT 也在对应线程的备用栈上接收信号，避免在 Go 等运行时的小栈上建立过大的 ARM64 信号帧。取消请求后恢复普通栈。实验包的 `apps-signalcase` 同时检查 2 KiB 栈边界、处理器栈位置和取消后的行为。

在实验进程中为同步路径调度保留 SIGSYS。客户设置全屏蔽信号处理器或显式改写返回现场时，仅为该内部信号保留可达性，其他位按客户设置恢复。对使用默认返回入口的固定 ARM64 程序，按 [Linux 6.12 信号帧](https://github.com/torvalds/linux/blob/v6.12/arch/arm64/kernel/signal.c)与 [sigreturn](https://man7.org/linux/man-pages/man2/sigreturn.2.html)在恢复前处理现场。客户自带返回入口的约定不改，不声称覆盖任意信号 ABI。

## 产品路线

Spatial Runtime（SRT）是唯一产品后端。Debug 和 Release 由同一 spatial-runtime 源码构建 libspatial_runtime.so。普通包从各构建任务收集 SRT、guest-init 与 libxkbcommon，实验包复用同一份 SRT 二进制并独立提供样本、对照和测量。构建及补丁维护工具不进入 APK。数据清除仅限明确要求的设备操作，日常升级沿用原目录。

### 文件系统语义

按 [Linux 路径解析](https://man7.org/linux/man-pages/man7/path_resolution.7.html)逐段处理路径。绝对链接从客户根重新定位，相对链接相对所在目录，目录描述符指向实际对象，根目录的上级保持在根。按调用区分末段跟随、操作链接本身、创建和目录尾斜线，保留 [readlinkat](https://man7.org/linux/man-pages/man2/readlinkat.2.html) 的链接正文与截断语义。客户挂载表由启动者明确传入并随执行链继承。对 [openat2](https://man7.org/linux/man-pages/man2/openat2.2.html) 的解析限制单独验证。名称解析不能代替内核隔离，竞态、描述符及宿主绑定边界另验。

### 已安装的硬链接

旧环境在系统根的 .l2s 保存共享数据，应用目录的多个名字指向一个中间链接，数据文件名末尾四位记录引用数。按现有布局读写，保留原文件的数据和 inode。按 [linkat](https://man7.org/linux/man-pages/man2/linkat.2.html)、[rename](https://man7.org/linux/man-pages/man2/rename.2.html)、[unlink](https://man7.org/linux/man-pages/man2/unlink.2.html) 区分新增名称、覆盖、删除及打开描述符，普通软链接保持原语义。系统根和持久 /home 分别管理本挂载的硬链接，原生宿主绑定和其他挂载不接管。操作失败时回退未提交的变更。多进程并发与中途杀进程的恢复另验。

### 临时文件发布

系统根和持久主目录采用名称事务模拟硬链接，无法发布无名 inode。对请求后续可发布的 [O_TMPFILE](https://man7.org/linux/man-pages/man2/open.2.html) 报告 EOPNOTSUPP，让 [Qt 临时文件](https://codebrowser.dev/qt5/qtbase/src/corelib/io/qtemporaryfile.cpp.html) 等调用者在目标目录创建具名文件并原子改名。O_EXCL 明确禁止发布的匿名文件仍由内核提供。保留目录权限、跨挂载拒绝及原有硬链接事务。

### 持久主目录硬链接

用户在已有环境覆盖升级 APK 并重新启动应用后，SRT 对 /home 内的硬链接沿用系统根的名称事务、锁和中断恢复。用户在应用中创建会话时，临时日志可在同目录以新名称独占发布，已有名称返回 EEXIST，删除临时名称不影响正式日志。重新启动后正式日志仍须可读写，最后一个名称删除后释放存储。路径、目录描述符、打开文件的身份和链接计数遵循同一挂载语义，跨挂载仍返回 EXDEV。

持久主目录的链接数据按需保存在与 home 同级的 home.srt-links，随 home 一起保留和备份，独立于可重建的 rootfs。旧的系统根 .l2s、已有用户文件、安装记录和环境版本不迁移。更新只随 APK 交付，存储操作失败返回真实错误。旧版 SRT 对新增链接的识别没有保证，回退前须保留完整数据；覆盖升级、原会话续写和回退分别验收。

### 会话身份

沿用[账户与凭据](GUEST-IDENTITY.md#身份与凭据)，受管进程初始模拟身份为 root。guest-init 读取客户账户，按附加组、组、用户顺序切换。交互 su 仍经原有认证。Android UID 与权限不变，模拟身份不提供宿主权限。按 [setresuid](https://man7.org/linux/man-pages/man2/setresuid.2.html) 和 [getgroups](https://man7.org/linux/man-pages/man2/getgroups.2.html) 维护进程内身份。fork 复制，exec 后按[既有 guest-init 约定](../../native/crates/guest-init/src/main.rs)保留模拟的身份切换能力，[keepcaps 标志](https://man7.org/linux/man-pages/man2/PR_SET_KEEPCAPS.2const.html)随 exec 清除。客户辅助向量与身份查询一致。私有目录与普通文件按文件身份映射，其余未单独管理的宿主应用文件沿用保存身份映射。只覆盖内核实际返回的字段，Android 继续限制实际访问。

### 启动与会话

产品使用 com.zkwz.spatialstudio。RuntimeSupervisor 独占文件树租约，按账户快照配置根目录、home、运行目录与宿主挂载，启动 guest-init 并经控制套接字等待握手。启动失败沿用失败状态，不切换后端。退出时先处理受保护事务，确认进程退出后再释放共享段、身份表与租约。独立初始化验证包沿用同一运行时和各自私有目录。

### 受管文件身份与原生 sudo

目标体验是普通用户在既有终端运行 `sudo id -u`，由 Arch Linux ARM 的 [sudo](https://archlinuxarm.org/packages/aarch64/sudo)、PAM 与 sudoers 决定授权和认证。成功时只有命令获得 Guest root，返回后终端仍是普通用户。拒绝、取消和认证失败不执行目标命令。保留现有 su、用户密码和自定义策略，不提供宿主 root。

在已保留身份切换能力的会话中，受管文件以同一份文件身份快照供 stat、statx 和 [execve](https://man7.org/linux/man-pages/man2/execve.2.html) 使用。记录对应具体文件及其变更时间，替换后的文件不继承旧快照。仅受管的 setuid ELF 在执行时改变 Guest 有效与保存身份，保留真实调用人，并向动态加载器传递 [AT_SECURE](https://man7.org/linux/man-pages/man3/getauxval.3.html)。脚本不传递自身的 setuid。普通文件的属主记录不参与提权。宿主解包继续剥离特权位，Android UID、seccomp 和 [no_new_privs](https://docs.kernel.org/userspace-api/no_new_privs.html) 不变。Guest 主动设置禁止新增权限后也不再通过执行文件切换身份。

会话启动时从已安装 sudo 包的 pacman mtree 取得文件模式，按当前实际文件建立快照。升级或替换二进制后，重启工作台建立新会话再用。配套[通用补丁](../../environment-patches/261222/README.md)只在默认 sudoers 配置上为 wheel 添加密码授权，用户已定制的规则继续生效。未安装该包时不代为安装。

[伪终端](https://man7.org/linux/man-pages/man7/pty.7.html)由内核创建。仅对当前 Android 应用拥有的 devpts 从端，Guest root 的属主变更由会话共享表承载，按设备编号和节点变更时间区分终端代次。路径、描述符及其他进程读取相同结果，编号复用不继承上一个终端的记录。其他设备和宿主文件操作仍遵循内核结果。该映射不新增 Android 访问权限。

### 终端文件身份和重复认证

在终端执行 `sudo su` 或 `sudo su -c 'id -u'`，由 sudo 先做策略判断和用户认证。进入 su 时真实和有效 Guest UID 均为 0 的调用者已是目标身份，不再要求 root 密码。普通账户直接使用 su 仍走原有管理员密码认证，参数、身份切换和失败语义保持。身份不从环境变量推断。

普通文件与目录的属主独立于查看者。路径、描述符、改名和重新启动会话应看到同一属主。系统配置和管理员目录的旧文件默认归 root，原普通用户 HOME 保留其身份。旧环境未保存原始属主，无可读记录时将 /home、/tmp、/var/tmp、当前账户的 /run/user/<UID> 和 /dev/shm 下的私有文件归普通账户，其余私有文件归 root。按 [文件层次](https://man.archlinux.org/man/file-hierarchy.7.en) 区分系统运行目录与用户运行目录，已有 /run/sudo/ts 及其时间戳沿用系统归属，保留 [sudoers](https://man.archlinux.org/man/sudoers.5.en) 的属主检查。新建普通文件和目录使用 user.srt.owner 记录创建者，显式改属主或组后以变更结果为准。使用 [Linux 扩展属性](https://man7.org/linux/man-pages/man7/xattr.7.html)保留私有树文件身份，不写共享存储或设备节点，不据此授予执行时的 setuid。宿主真实权限、PTY 和受管 ELF 继续按各自规则处理。保留 [sudoedit](https://man.archlinux.org/man/sudo.8.en) 对普通用户可写目录的保护。

普通用户修改系统文件需满足 Guest 写权限。按 [access](https://man7.org/linux/man-pages/man2/access.2.html) 和 [open](https://man7.org/linux/man-pages/man2/open.2.html) 区分真实身份查询与实际文件操作，依据属主、有效组及附加组选择对应的权限位。创建、删除与改名检查相关父目录的写入及搜索权限。普通用户对无写权限的系统目录应收到拒绝，已有打开的描述符沿用打开时授予的权限。用户可以在终端运行 `sudoedit /etc/配置文件`，普通用户编辑临时副本，保存后由 sudo 负责写回；可写目录仍由 sudoedit 拒绝。宿主内核的拒绝不会因 Guest root 身份而放宽。

### 本地通信身份

对照 [unix(7)](https://man7.org/linux/man-pages/man7/unix.7.html) 和 [mmap](https://man7.org/linux/man-pages/man2/mmap.2.html)，Supervisor 维护私有会话身份表，停止后删除，进程 fork 后共享，exec 后重新映射。在实际进程切换身份及连接时发布本进程有效 UID/GID。只在内核 SO_PEERCRED 成功、对端为同一 Android UID 且属于本运行时会话时转换为客户可见的身份，PID 保持内核值。与宿主通信保留宿主凭据及原有对端检查。身份表仅用于 Linux 身份表示，不能作为 Android 权限依据。

SCM_CREDENTIALS 只在发送者指定自己的 PID、当前真实或有效客户身份时转换到进程实际 Android 身份，不替换其他 PID、不改调用方缓冲区，保留套接字其他控制消息。内核继续检查实际发送权限，宿主侧对端身份校验保持。

身份记录按内核 PID 和本会话私有文件的[进程记录锁](https://man7.org/linux/man-pages/man2/F_GETLK.2const.html)共同定位。参与者持有一个 CLOEXEC 描述符，进程退出时内核释放锁，不依赖读取对方的可执行文件或内存。凭据服务的禁止转储与原有认证过程保持，记录不可用时保留内核信息。

[文件权限](https://man7.org/linux/man-pages/man2/fchmodat.2.html)沿用真实内核操作。设备对 fchmodat2 的未实现调用按 ENOSYS 暴露，使用 libc 的旧 ABI 路径，带不跟随标志时不能改到链接目标。[文件归属](https://man7.org/linux/man-pages/man2/fchownat.2.html)把本进程可见的模拟所有者反向映射到实际宿主身份。受管 root 将文件交给会话唯一普通账户时，也使用该账户对应的宿主 UID/GID。两者在宿主共用同一应用身份，保留实际内核结果，不覆盖其他目标或权限错误。

### 审计设备

内核先执行实际请求，只有 Guest 有效 UID 为零且 NETLINK_AUDIT 返回 EPERM 或 EACCES 时，向 Guest 表示该协议不可用。普通用户、其他协议、其他错误及成功结果保持内核语义。[Linux-PAM](https://github.com/linux-pam/linux-pam/blob/master/libpam/pam_audit.c) 仍执行原有认证模块和授权决定，宿主审计权限不变。

当系统以 SIGSYS 拒绝 [keyctl](https://man7.org/linux/man-pages/man2/keyctl.2.html) 且应用未注册自己的处理器时，按接口不可用返回 ENOSYS。保留应用的信号处理器、PAM 模块选择与认证结果，不请求 Android 内核密钥。

[扩展属性](https://man7.org/linux/man-pages/man7/xattr.7.html)与 [truncate](https://man7.org/linux/man-pages/man2/truncate.2.html) 沿用相同的路径解析。带 l 的属性接口操作软链接本身，描述符接口由内核处理，属性命名空间、权限和文件系统支持由内核决定。

### 程序执行结果

[execve](https://man7.org/linux/man-pages/man2/execve.2.html) 在替换进程前检查执行权限、ELF 格式与可执行类型。普通文件和脚本解释器都走客户路径和宿主执行权限。权限不足或无法识别时在原进程返回 EACCES 或 ENOEXEC，调用方可以选择继续查找或按 shell 语法加载。只支持当前设备的 ARM64 原生程序，Wine 的 Windows 文件继续交给原有启动器。

### 会话收尾

SRT 使用 guest-init 既有的 [subreaper](https://man7.org/linux/man-pages/man2/PR_SET_CHILD_SUBREAPER.2const.html) 接管脱离进程组的后代。正常停止沿用直接进程退出宽限期，控制断开沿用受保护供给等待。仅在没有受保护事务时，单线程监管者从 /proc 找出内核已交给自己的直接子进程，逐次终止并通过 [waitpid](https://man7.org/linux/man-pages/man2/waitpid.2.html) 回收至 ECHILD。读取父子关系到发信号之间不回收，避免 PID 被复用。仅在会话退出执行这一步，不按名称、UID 或跨会话发送信号。

### 会话共享内存

依据 [shmget](https://man7.org/linux/man-pages/man2/shmget.2.html)、[shmat 与 shmdt](https://man7.org/linux/man-pages/man2/shmop.2.html) 和 [shmctl](https://man7.org/linux/man-pages/man2/shmctl.2.html)，由会话维护键、标识、所属身份、大小和访问模式。数据由应用私有目录的共享映射承载，删除解除名称，已映射页由内核保留到分离。控制表由会话持有，目录在会话退出后清理。不得使用其他应用或原版系统的共享对象。

沿用[过滤语义](../research/device-validation-phase6.md#proot过滤语义与共享内存验证)，只处理已知宿主不提供的调用。通过内核提供的[当前线程过滤器层数](https://man7.org/linux/man-pages/man5/proc_pid_status.5.html)与启动时继承的宿主和本运行时层数比较，[额外策略](https://docs.kernel.org/userspace-api/seccomp_filter.html)或来源不确定时保留原信号，不能因标记为零而覆盖应用的拒绝。对照现有过滤测试，未覆盖的兼容性单独列出。

共享段删除时立即释放键，已附着的段保留编号和 SHM_DEST，允许用同一键创建另一个段。最后一个映射消失后旧编号失效。每次 shmat 对应独立的[打开文件描述锁](https://man7.org/linux/man-pages/man2/F_GETLK.2const.html)，锁随映射引用存活，显式分离、exec 和进程退出无需回调。会话只在共享内存操作时回收，禁止扫描所有进程。fork 继承映射保活相同的打开文件描述，继承副本数和独立附着数须区分。

### 受限路径打开

调用者指定 [openat2 的 resolve 语义](https://man7.org/linux/man-pages/man2/openat2.2.html)时，保留原有解析限制和标志。BENEATH 与 IN_ROOT 的锚点由调用者的目录描述符决定。禁止链接时应让内核看到链接本身，末段 O_PATH 和 O_NOFOLLOW 可打开链接。客户挂载、旧硬链接表示和原生文件系统分别核对，不能删除限制重新打开。

目标设备对 openat2 的外层 SIGSYS 沿用系统调用不可用的处理。只有确认过滤器层数与会话一致且没有应用处理器时才返回 ENOSYS，调用者可自行处理。其余情况保留原信号语义。见[真机记录](../research/device-validation-phase6.md#spatial-runtime-受限打开)。

### 硬链接并发

多个进程可同时读同一个硬链接并增删其他名称。稳定名称的打开、读取、stat 和 lstat 必须保持相同的文件身份，链接数只能是写操作前或操作后的值。首次转换通过 [RENAME_EXCHANGE](https://man7.org/linux/man-pages/man2/rename.2.html) 原子交换，现有数据文件改名与读取通过[共享和排他锁](https://man7.org/linux/man-pages/man2/flock.2.html)协调，普通文件和原生挂载不增加目录锁。非正常中断的恢复单独验证。

### 硬链接中断恢复

对新文件优先核对目标 UID 能否直接使用 [link](https://man7.org/linux/man-pages/man2/link.2.html)。受限时维持已有格式。写进程中途退出后，读取方应能再打开仍有名称的文件，看到同一数据和正确计数。恢复仅操作本次变更涉及的受管条目，禁止扫描或清空用户目录，不能将进程终止实验外推到断电或介质故障。

当前平台在应用私有目录创建原生硬链接返回 EACCES。SRT 对已写入 .next 的增减计数操作沿用现有数据格式。打开、执行或修改名称时根据同目录的相邻计数继续未完成的改名。读者从共享锁切换到排他锁后重新读取状态。已打开的文件描述符继续指向同一 inode。覆盖范围见[真机记录](../research/device-validation-phase6.md#spatial-runtime-硬链接中断恢复)。

第一次转换以一个可见名称保存原文件。增加名称时先在受管目录准备新别名和新计数，再用 RENAME_NOREPLACE 将别名发布到目标。目标已有名称时原文件和目标均保持原样。发布前中断保留原计数，发布后中断继续计数改名。受管操作只清理对应别名，不能根据未受管路径执行回滚。

当仍有其他名称时，删除或覆盖一个名称前在受管目录暂存该名称和预期计数。保留内核 unlink 和 rename 的文件监控事件。发生中断后只读取原名称的链接目标来决定是取消还是继续计数变更。恢复不得根据暂存路径删除或改名应用文件。删除最后一个名称后，已打开描述符仍可读取内容。

### 持续运行

常驻应用多次打开文件、修改目录、使用共享段、执行子进程后，已关闭的描述符、映射和子进程应能回收。固定工作量分段报告执行耗时和资源使用，区分主动等待、映射首次触页和持续增长。无窗口用例的范围只包括相应的进程与系统调用。

### 会话消息队列

旧运行时提供 System V 消息队列。按 [msgget](https://man7.org/linux/man-pages/man2/msgget.2.html)、[msgsnd 和 msgrcv](https://man7.org/linux/man-pages/man2/msgop.2.html) 及 [msgctl](https://man7.org/linux/man-pages/man2/msgctl.2.html) 维护会话私有的队列键、身份、权限、容量和收发统计。选择消息时保留顺序、类型和截断语义。空队列或容量不足时，非阻塞调用得到对应错误，阻塞调用释放锁，按[共享 futex](https://man7.org/linux/man-pages/man2/futex.2.html)等待状态变化。删除使等待者收到 EIDRM，会话结束释放私有数据。不记录消息内容。沿用共享段的宿主过滤器边界，应用附加策略不由兼容层覆盖。

### 初始信号掩码

独立 Linux 会话从空信号掩码启动。Android 启动线程的内部信号屏蔽不应进入第一个 Linux 程序。按 [Linux 信号继承规则](https://man7.org/linux/man-pages/man7/signal.7.html)，会话内 fork 和 exec 继续继承调用方设置的掩码，保留同步调度信号的已有处理。

### 会话信号量

依据 [semget](https://man7.org/linux/man-pages/man2/semget.2.html)、[semop 与 semtimedop](https://man7.org/linux/man-pages/man2/semop.2.html)、[semctl](https://man7.org/linux/man-pages/man2/semctl.2.html) 实现会话私有信号量集合。复用会话身份、权限、过滤策略边界和原有后端每会话集合数、每集合元素数和批操作容量。批操作按给定顺序评估，所有条件满足才同时提交，非阻塞失败、等待中断和超时不留下部分改动。等待期间不持会话锁。删除唤醒等待者，旧编号不转授新对象。SEM_UNDO 跟随执行进程，exec 保留，fork 后不转给子进程，显式重新设置值后撤销记录失效。只在操作或等待相关集合时处理失效记录，不扫描应用进程列表。

### 跨挂载名称操作

依据 [rename](https://man7.org/linux/man-pages/man2/rename.2.html) 和 [link](https://man7.org/linux/man-pages/man2/link.2.html)，客户挂载点各有独立的挂载身份。不同挂载点之间改名、交换名称或增加硬链接返回 EXDEV，调用者可自行选择复制。即使两个目录在宿主上使用同一文件系统，仍保留这一语义。按解析后的名称所属挂载判断，经过符号链接和目录句柄也一样。同一挂载内沿用原有文件操作。

### 线程身份

Linux [原始身份调用](https://man7.org/linux/man-pages/man2/setresuid.2.html)只修改调用线程，[附加组](https://man7.org/linux/man-pages/man2/getgroups.2.html)也属于线程凭据。glibc 的封装负责同步整个进程。新[线程或进程](https://man7.org/linux/man-pages/man2/clone.2.html)继承创建者当时的身份，随后独立修改。共享虚拟地址空间的 [posix_spawn](https://man7.org/linux/man-pages/man3/posix_spawn.3.html) 子进程在执行前重置身份不应污染父进程。查询、文件所有权映射、IPC 权限和 exec 传递使用调用线程的身份。保持现有宿主权限和会话账户。

### 标准流与会话记录

客户刻意关闭的标准输入、标准输出和标准错误在执行程序后保持关闭。会话记录不占用 0、1、2 号描述符。按 [F_DUPFD_CLOEXEC](https://man7.org/linux/man-pages/man2/F_DUPFD.2const.html) 在建立[进程记录锁](https://man7.org/linux/man-pages/man2/F_GETLK.2const.html)前释放这些位置。客户重新使用这些位置时只访问自己打开的对象。身份服务重开表文件时也遵守该约定。

### 调度栈使用

内核按客户的信号设置建立 ARM64 信号帧，客户处理器继续使用原来的栈。SRT 在内部系统调用处理期间使用固定 128 KiB 工作栈，按并发调用独占和复用，不扩容，不占用客户 TLS。当前信号帧位于客户备用栈时，切换期间避免后到信号从栈顶覆盖该帧，返回时由 [Linux 6.12 rt_sigreturn](https://github.com/torvalds/linux/blob/v6.12/arch/arm64/kernel/signal.c) 恢复原备用栈。共享地址空间的短期派生子进程继续使用已有专用栈。分配失败返回内核错误。

验收覆盖 2 KiB 调用栈和 16 KiB 备用栈下的文件访问、客户处理器位置与取消、并发文件操作、派生进程和 Chromium 普通入口首次出窗。

## 未发布阶段的完整补丁

固定 260815 基线有两份独立的完整配方。首次确认继续后并行下载基础系统和填写账户，提交账户后安装通用环境，Wine 仅在用户确认额外能力后安装。两者各自在自己的 workspace 使用组件输入，制作时不引用历史补丁目录，APK 只选择每类当前成品。开发版不提供跨旧版本升级，不清除已有环境或用户文件。已发布附件保持不可变，替换成品使用新身份。

通用包按离线初始化执行，每个应用安装检查后立即写入并核对升级保护。Wine 先展开并检查运行库，再安装并检查受管启动器。公共执行器按稳定步骤 ID 记录开始、成功、跳过和失败，操作与后置检查通过后才记版，最后刷新应用目录。失败时停止，保留原有版本连续性和未完成事务规则。用户可在安装面板区分下载、准备和当前安装步骤。

## Shared Space 环境传输与恢复

启动时只读核对通用环境记录与 APK 目标。有新版本时弹窗显示当前版本和目标版本，只有选择「立即更新」才下载和安装。选择「稍后」或关闭弹窗会复核现有版本并刷新目录，不重复弹出；未完成初始化的基线不能因此进入可用状态。无需退出应用，可从[设置 → 关于](SPATIAL-DESKTOP.md#22-full-space-入场与独立功能窗口)重新发起，确认前再次核对目标。已满足的目标不再提示。首次引导内的必要准备仍在引导窗口确认。

用户确认首次安装、更新或安装额外能力后，沿用应用级单次请求和已有下载队列。命中缓存不启用系统网络任务。实际联网时在应用可见期间申请 Android 用户发起的数据传输任务，显示系统下载通知。调度不可用时沿用前台下载。窗口失焦本身不暂停。应用转后台且没有可用的系统传输任务、系统限制联网或网络断开时，保留断点并显示等待原因。恢复前台且网络可用后，自动重试中断的同一来源，按原有 Range 和 ETag 规则决定续传或重新下载。普通服务器故障仍切换镜像。用户明确停止系统任务后不自动重新调度。

离线解包和新安装步骤在前台开始，运行中的写入按实际结果结束，不在切换焦点时重放事务。安装检查、pending、记版和目录刷新沿用原顺序。进程消失后不自动重放安装，下一次显式安装使用保留的下载材料。可重试下载失败、空间不足、用户取消和目录刷新失败不触发清除数据建议。损坏或中断的本地安装沿用双确认恢复。
