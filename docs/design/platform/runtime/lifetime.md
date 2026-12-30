# 会话回收、进程间通信与环境更新

[Linux 运行底座（Spatial Runtime）](README.md)

### 程序执行结果

[execve](https://man7.org/linux/man-pages/man2/execve.2.html) 在替换进程前检查执行权限、ELF 格式与可执行类型。普通文件和脚本解释器都走客户路径和宿主执行权限。权限不足或无法识别时在原进程返回 EACCES 或 ENOEXEC，调用方可以选择继续查找或按 shell 语法加载。只支持当前设备的 ARM64 原生程序，Wine 的 Windows 文件继续交给原有启动器。

### 会话收尾

SRT 使用 guest-init 既有的 [subreaper](https://man7.org/linux/man-pages/man2/PR_SET_CHILD_SUBREAPER.2const.html) 接管脱离进程组的后代。正常停止沿用直接进程退出宽限期，控制断开沿用受保护供给等待。仅在没有受保护事务时，单线程监管者从 /proc 找出内核已交给自己的直接子进程，逐次终止并通过 [waitpid](https://man7.org/linux/man-pages/man2/waitpid.2.html) 回收至 ECHILD。读取父子关系到发信号之间不回收，避免 PID 被复用。仅在会话退出执行这一步，不按名称、UID 或跨会话发送信号。

### 会话共享内存

依据 [shmget](https://man7.org/linux/man-pages/man2/shmget.2.html)、[shmat 与 shmdt](https://man7.org/linux/man-pages/man2/shmop.2.html) 和 [shmctl](https://man7.org/linux/man-pages/man2/shmctl.2.html)，由会话维护键、标识、所属身份、大小和访问模式。数据由应用私有目录的共享映射承载，删除解除名称，已映射页由内核保留到分离。控制表由会话持有，目录在会话退出后清理。不得使用其他应用或原版系统的共享对象。

SRT 只处理已知宿主不提供的调用，实测范围见[共享内存记录](../../../evidence/runtime/session.md#spatial-runtime-共享内存)。通过内核提供的[当前线程过滤器层数](https://man7.org/linux/man-pages/man5/proc_pid_status.5.html)与启动时继承的宿主和本运行时层数比较，[额外策略](https://docs.kernel.org/userspace-api/seccomp_filter.html)或来源不确定时保留原信号，不能因标记为零而覆盖应用的拒绝。对照现有过滤测试，未覆盖的兼容性单独列出。

共享段删除时立即释放键，已附着的段保留编号和 SHM_DEST，允许用同一键创建另一个段。最后一个映射消失后旧编号失效。每次 shmat 对应独立的[打开文件描述锁](https://man7.org/linux/man-pages/man2/F_GETLK.2const.html)，锁随映射引用存活，显式分离、exec 和进程退出无需回调。会话只在共享内存操作时回收，禁止扫描所有进程。fork 继承映射保活相同的打开文件描述，继承副本数和独立附着数须区分。

### 线程注册与附加过滤器

ARM64 的 [set_robust_list](https://man7.org/linux/man-pages/man2/set_robust_list.2.html)（99）由内核登记线程退出时要处理的锁。宿主允许时保留真实调用和返回值；仅在会话原有过滤链上，沿用已知宿主零标记拒绝返回 ENOSYS 的约定，不伪造登记成功。客户追加过滤器后，不能仅因新线程需要初始化就把拒绝改成 ENOSYS。保留内核裁决及客户 SIGSYS 处理器，无处理器时保留信号终止。

按 [Linux 过滤器叠加规则](https://docs.kernel.org/6.12/userspace-api/seccomp_filter.html)，KILL 优先于 TRAP，TRAP 优先于 ERRNO；同级只交付最新命中该动作的 16 位数据，不交付过滤器身份。若给 99 追加标记为 T 的 TRAP，客户允许、拒绝并指定错误码、明确触发 TRAP(T) 都可能得到相同层数和同一标记。零值和非零值均有此歧义，且无条件拦截还会阻断支持该调用的宿主。

放宽回退范围必须证明**全部**附加策略对原始调用都允许，且内核实际装入的规则与判定依据一致。证明须适用于调用线程，包括同步到其他线程、派生和执行新程序后的继承。不能证明时维持原有边界；不把某个应用版本的规则当作会话保证。

下载子进程保留降权和 Landlock 的写入边界。终端 Pacman 使用其独立的 `DisableSandboxSyscalls` 选项，不改变应用中心的 libalpm 句柄或其他应用的过滤器。Landlock 允许读取 Guest 根目录，但映射在外部的 `/proc` 可能不可读。线程注册时，只有当前线程读状态被拒绝且没有客户信号处理器，才由原会话进程核对这个线程的过滤层数。查询不得授予文件访问、交出描述符或读取其他应用的内容。仍要求实时层数与会话基线完全相同；无法确认、额外过滤或通信失败均保留原信号。

### 受限路径打开

调用者指定 [openat2 的 resolve 语义](https://man7.org/linux/man-pages/man2/openat2.2.html)时，保留原有解析限制和标志。BENEATH 与 IN_ROOT 的锚点由调用者的目录描述符决定。禁止链接时应让内核看到链接本身，末段 O_PATH 和 O_NOFOLLOW 可打开链接。客户挂载、旧硬链接表示和原生文件系统分别核对，不能删除限制重新打开。

目标设备对 openat2 的外层 SIGSYS 沿用系统调用不可用的处理。只有确认过滤器层数与会话一致且没有应用处理器时才返回 ENOSYS，调用者可自行处理。其余情况保留原信号语义。见[真机记录](../../../evidence/runtime/session.md#spatial-runtime-受限打开)。

### 硬链接并发

多个进程可同时读同一个硬链接并增删其他名称。稳定名称的打开、读取、stat 和 lstat 必须保持相同的文件身份，链接数只能是写操作前或操作后的值。首次转换通过 [RENAME_EXCHANGE](https://man7.org/linux/man-pages/man2/rename.2.html) 原子交换，现有数据文件改名与读取通过[共享和排他锁](https://man7.org/linux/man-pages/man2/flock.2.html)协调，普通文件和原生挂载不增加目录锁。非正常中断的恢复单独验证。

### 硬链接中断恢复

对新文件优先核对目标 UID 能否直接使用 [link](https://man7.org/linux/man-pages/man2/link.2.html)。受限时维持已有格式。写进程中途退出后，读取方应能再打开仍有名称的文件，看到同一数据和正确计数。恢复仅操作本次变更涉及的受管条目，禁止扫描或清空用户目录，不能将进程终止实验外推到断电或介质故障。

当前平台在应用私有目录创建原生硬链接返回 EACCES。SRT 对已写入 .next 的增减计数操作沿用现有数据格式。打开、执行或修改名称时根据同目录的相邻计数继续未完成的改名。读者从共享锁切换到排他锁后重新读取状态。已打开的文件描述符继续指向同一 inode。覆盖范围见[真机记录](../../../evidence/runtime/filesystem.md#spatial-runtime-硬链接中断恢复)。

第一次转换以一个可见名称保存原文件。增加名称时先在受管目录准备新别名和新计数，再用 RENAME_NOREPLACE 将别名发布到目标。目标已有名称时原文件和目标均保持原样。发布前中断保留原计数，发布后中断继续计数改名。受管操作只清理对应别名，不能根据未受管路径执行回滚。

当仍有其他名称时，删除或覆盖一个名称前在受管目录暂存该名称和预期计数。保留内核 unlink 和 rename 的文件监控事件。发生中断后只读取原名称的链接目标来决定是取消还是继续计数变更。恢复不得根据暂存路径删除或改名应用文件。删除最后一个名称后，已打开描述符仍可读取内容。

### 持续运行

常驻应用多次打开文件、修改目录、使用共享段、执行子进程后，已关闭的描述符、映射和子进程应能回收。固定工作量分段报告执行耗时和资源使用，区分主动等待、映射首次触页和持续增长。无窗口用例的范围只包括相应的进程与系统调用。

### 会话消息队列

SRT 在会话内提供 [System V 消息队列](../../../../native/crates/spatial-runtime/src/messages.rs)。按 [msgget](https://man7.org/linux/man-pages/man2/msgget.2.html)、[msgsnd 和 msgrcv](https://man7.org/linux/man-pages/man2/msgop.2.html) 及 [msgctl](https://man7.org/linux/man-pages/man2/msgctl.2.html) 维护会话私有的队列键、身份、权限、容量和收发统计。选择消息时保留顺序、类型和截断语义。空队列或容量不足时，非阻塞调用得到对应错误，阻塞调用释放锁，按[共享 futex](https://man7.org/linux/man-pages/man2/futex.2.html)等待状态变化。删除使等待者收到 EIDRM，会话结束释放私有数据。不记录消息内容。沿用共享段的宿主过滤器边界，应用附加策略不由兼容层覆盖。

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

<a name="未发布阶段的完整补丁"></a>

## 通用环境升级与可选 Wine

首次使用时，用户确认继续后并行下载固定的 260815 基础系统和填写账户；下载与账户提交都完成后才开始解包安装。[通用链](../../../../versions/environment-patches.json)从 261214 完整初始化开始，随后按顺序应用 261215 和 261222。已有环境从已提交版本继续，不重装、不降级、不覆盖个人目录。已发布附件保持不变，新成品使用新身份。

[Wine](../../../../versions/wine-patches.json) 仅在用户确认后安装或更新。已发布 `261215` 支持未安装基线及 `261214-1`，显式本地 Debug 目标 `261229-1` 还支持从 `261215` 和开发版 `261228`、`261229` 更新。已安装应用可单独检查目标，不提高历史应用的最低版本，升级保留原前缀。通用环境和 Wine 分别核对自己的版本行及 Host 记录，只提交自己的变更；某一行不一致时停止该链及其预取，不通过另一条链重建记录。公共版本文件或路径异常时停止更新。见[安装顺序与版本提交](../../../guides/PATCH-AND-APK-BUILD.md#本地顺序执行与版本提交)。

通用包按离线初始化执行，每个应用安装检查后立即写入并核对升级保护。Wine 先展开并检查运行库，再安装并检查受管启动器。公共执行器按稳定步骤 ID 记录开始、成功、跳过和失败，操作与后置检查通过后才记版，最后刷新应用目录。失败时停止，保留原有版本连续性和未完成事务规则。用户可在安装面板区分下载、准备和当前安装步骤。

## Shared Space 环境传输与恢复

启动时只读核对通用环境记录与 APK 目标。有新版本时弹窗显示当前版本和目标版本，只有选择「立即更新」才下载和安装。选择「稍后」或关闭弹窗会复核现有版本并刷新目录，不重复弹出；未完成初始化的基线不能因此进入可用状态。无需退出应用，可从[设置 → 关于](../../desktop/experience/spaces.md#22-full-space-入场与独立功能窗口)重新发起，确认前再次核对目标。已满足的目标不再提示。首次引导内的必要准备仍在引导窗口确认。

用户确认首次安装、更新或安装额外能力后，沿用应用级单次请求和已有下载队列。命中缓存不启用系统网络任务。实际联网时在应用可见期间申请 Android 用户发起的数据传输任务，显示系统下载通知。调度不可用时沿用前台下载。窗口失焦本身不暂停。应用转后台且没有可用的系统传输任务、系统限制联网或网络断开时，保留断点并显示等待原因。恢复前台且网络可用后，自动重试中断的同一来源，按原有 Range 和 ETag 规则决定续传或重新下载。普通服务器故障仍切换镜像。用户明确停止系统任务后不自动重新调度。

离线解包和新安装步骤在前台开始，运行中的写入按实际结果结束，不在切换焦点时重放事务。安装检查、pending、记版和目录刷新沿用原顺序。进程消失后不自动重放安装，下一次显式安装使用保留的下载材料。可重试下载失败、空间不足、用户取消和目录刷新失败不触发清除数据建议。损坏或中断的本地安装沿用双确认恢复。

---

[上一节：产品路线、文件系统与用户身份](identity.md)
