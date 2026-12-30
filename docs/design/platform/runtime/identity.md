# 产品路线、文件系统与用户身份

[Linux 运行底座（Spatial Runtime）](README.md)

## 产品路线

Spatial Runtime（SRT）是唯一产品后端。Debug 和 Release 由同一 spatial-runtime 源码构建 libspatial_runtime.so。普通包从各构建任务收集 SRT、guest-init 与 libxkbcommon，实验包复用同一份 SRT 二进制并独立提供样本、对照和测量。构建及补丁维护工具不进入 APK。数据清除仅限明确要求的设备操作，日常升级沿用原目录。

### 文件系统语义

按 [Linux 路径解析](https://man7.org/linux/man-pages/man7/path_resolution.7.html)逐段处理路径。绝对链接从客户根重新定位，相对链接相对所在目录，目录描述符指向实际对象，根目录的上级保持在根。按调用区分末段跟随、操作链接本身、创建和目录尾斜线，保留 [readlinkat](https://man7.org/linux/man-pages/man2/readlinkat.2.html) 的链接正文与截断语义。客户挂载表由启动者明确传入并随执行链继承。对 [openat2](https://man7.org/linux/man-pages/man2/openat2.2.html) 的解析限制单独验证。名称解析不能代替内核隔离，竞态、描述符及宿主绑定边界另验。

同一次名称查询可以复用末分量的观察，不在两次调用间缓存路径、文件身份或不存在的结果。遇到受管链接仍须持锁重读，普通文件首次转换时仍按[并发规则](lifetime.md#硬链接并发)处理。直接查询宿主设备的描述符时，不依赖客户路径的身份和计数沿用内核返回值。

### 已安装的硬链接

旧环境在系统根的 .l2s 保存共享数据，应用目录的多个名字指向一个中间链接，数据文件名末尾四位记录引用数。按现有布局读写，保留原文件的数据和 inode。按 [linkat](https://man7.org/linux/man-pages/man2/linkat.2.html)、[rename](https://man7.org/linux/man-pages/man2/rename.2.html)、[unlink](https://man7.org/linux/man-pages/man2/unlink.2.html) 区分新增名称、覆盖、删除及打开描述符，普通软链接保持原语义。系统根和持久 /home 分别管理本挂载的硬链接，原生宿主绑定和其他挂载不接管。操作失败时回退未提交的变更。多进程并发与中途杀进程的恢复另验。

### 临时文件发布

系统根和持久主目录采用名称事务模拟硬链接，无法发布无名 inode。对请求后续可发布的 [O_TMPFILE](https://man7.org/linux/man-pages/man2/open.2.html) 报告 EOPNOTSUPP，让 [Qt 临时文件](https://codebrowser.dev/qt5/qtbase/src/corelib/io/qtemporaryfile.cpp.html) 等调用者在目标目录创建具名文件并原子改名。O_EXCL 明确禁止发布的匿名文件仍由内核提供。保留目录权限、跨挂载拒绝及原有硬链接事务。

### 持久主目录硬链接

用户在已有环境覆盖升级 APK 并重新启动应用后，SRT 对 /home 内的硬链接沿用系统根的名称事务、锁和中断恢复。用户在应用中创建会话时，临时日志可在同目录以新名称独占发布，已有名称返回 EEXIST，删除临时名称不影响正式日志。重新启动后正式日志仍须可读写，最后一个名称删除后释放存储。路径、目录描述符、打开文件的身份和链接计数遵循同一挂载语义，跨挂载仍返回 EXDEV。

持久主目录的链接数据按需保存在与 home 同级的 home.srt-links，随 home 一起保留和备份，独立于可重建的 rootfs。旧的系统根 .l2s、已有用户文件、安装记录和环境版本不迁移。更新只随 APK 交付，存储操作失败返回真实错误。旧版 SRT 对新增链接的识别没有保证，回退前须保留完整数据；覆盖升级、原会话续写和回退分别验收。

### 会话身份

沿用[账户与凭据](../GUEST-IDENTITY.md#身份与凭据)，受管进程初始模拟身份为 root。guest-init 读取客户账户，按附加组、组、用户顺序切换。交互 su 仍经原有认证。Android UID 与权限不变，模拟身份不提供宿主权限。按 [setresuid](https://man7.org/linux/man-pages/man2/setresuid.2.html) 和 [getgroups](https://man7.org/linux/man-pages/man2/getgroups.2.html) 维护进程内身份。fork 复制，exec 后按[既有 guest-init 约定](../../../../native/crates/guest-init/src/main.rs)保留模拟的身份切换能力，[keepcaps 标志](https://man7.org/linux/man-pages/man2/PR_SET_KEEPCAPS.2const.html)随 exec 清除。客户辅助向量与身份查询一致。私有目录与普通文件按文件身份映射，其余未单独管理的宿主应用文件沿用保存身份映射。只覆盖内核实际返回的字段，Android 继续限制实际访问。

### 启动与会话

产品使用 com.zkwz.spatialstudio。RuntimeSupervisor 独占文件树租约，按账户快照配置根目录、home、运行目录与宿主挂载，启动 guest-init 并经控制套接字等待握手。启动失败沿用失败状态，不切换后端。退出时先处理受保护事务，确认进程退出后再释放共享段、身份表与租约。独立初始化验证包沿用同一运行时和各自私有目录。

### 受管文件身份与原生 sudo

目标体验是普通用户在既有终端运行 `sudo id -u`，由 Arch Linux ARM 的 [sudo](https://archlinuxarm.org/packages/aarch64/sudo)、PAM 与 sudoers 决定授权和认证。成功时只有命令获得 Guest root，返回后终端仍是普通用户。拒绝、取消和认证失败不执行目标命令。保留现有 su、用户密码和自定义策略，不提供宿主 root。

在已保留身份切换能力的会话中，受管文件以同一份文件身份快照供 stat、statx 和 [execve](https://man7.org/linux/man-pages/man2/execve.2.html) 使用。记录对应具体文件及其变更时间，替换后的文件不继承旧快照。仅受管的 setuid ELF 在执行时改变 Guest 有效与保存身份，保留真实调用人，并向动态加载器传递 [AT_SECURE](https://man7.org/linux/man-pages/man3/getauxval.3.html)。脚本不传递自身的 setuid。普通文件的属主记录不参与提权。宿主解包继续剥离特权位，Android UID、seccomp 和 [no_new_privs](https://docs.kernel.org/userspace-api/no_new_privs.html) 不变。Guest 主动设置禁止新增权限后也不再通过执行文件切换身份。

会话启动时从已安装 sudo 包的 pacman mtree 取得文件模式，按当前实际文件建立快照。升级或替换二进制后，重启工作台建立新会话再用。配套[通用补丁](../../../../environment-patches/261222/README.md)只在默认 sudoers 配置上为 wheel 添加密码授权，用户已定制的规则继续生效。未安装该包时不代为安装。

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

---

[上一节：运行边界、进程与兼容实验](execution.md) · [下一节：会话回收、进程间通信与环境更新](lifetime.md)
