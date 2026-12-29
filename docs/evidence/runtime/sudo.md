# sudo 认证、权限与缓存

[Linux 会话、账户与文件系统](README.md)

## Pacman 的受限下载

2026-12-29，PICO OS 6.4.0、Android 16、普通 Debug，通用环境 261222，Arch ARM pacman 7.1.0.r9.g54d9411-3。对照包为原有 Debug 与本地保留数据安装的 Debug（APK 摘要前缀 374f8e8b3e1c0a）。两种身份各用临时数据库、缓存和日志，沿用当前配置的选项，仅将仓库替换为设备回环 HTTP 服务。`-Syu --print` 同步一个空包库，不改真实系统。

原先直接使用 `localhost` 并只关闭 libalpm 附加系统调用过滤可以同步；改用同样解析为回环地址、需要启动解析线程的 `localhost.localdomain`，root 和普通用户经 sudo 都收到 SIGSYS，服务端均未收到请求。此时线程注册（AArch64 99）仍触发宿主过滤。单独降权到 alpm 可建线程；加 Landlock 后，读取 `/proc/thread-self/status` 返回 EACCES，无法确认过滤器层数，SRT 保留原信号。

在临时子进程分别叠加 ALLOW、EPERM、TRAP。getppid 能区分放行与拒绝，但同一线程的 99 在三组都向客户处理器报告 SIGSYS、调用号 99、标记 0。模拟标记层后，同值 TRAP 仍不能区分。按调用号、标记或层数直接放行会误吞客户策略，未采用。[设计边界](../../design/platform/runtime/lifetime.md#线程注册与附加过滤器)。

修订后不传关闭沙箱的命令行选项，配置仅停用 pacman 的附加系统调用过滤。root 与 sudo 都退出 0，各收到一次请求，实际同步文件逐字节等于服务端响应。两组日志均确认 alpm 和 Landlock ABI 6；单独调用下载沙箱后 UID/GID 970，缓存内可写、外侧同属主目录写入返回 13，建线程及解析成功。再叠加任一客户过滤层，仍收到 SIGSYS；原处理器、异值和同值 TRAP、KILL 的对照结果与旧包一致。

已清理测试目录，原包库无遗留锁。未刷新真实镜像或执行整机升级、密钥更新、包脚本和内核安装。这里验证的是下载与线程兼容，不代表滚动升级全部软件包都适用于 Android 共享内核的 Guest。

## sudo 旧时间戳目录与终端缓存

2026-12-22，PICO OS 6.4.0（20261221031107），Android 16 API 36 arm64，Debug 1.1.2，261222，Arch ARM sudo 1.9.17.p2-6。用户在同一终端连续两次 sudo su 均报 /run/sudo/ts 属主 1000 应为 0，均要求密码。上次隔离测试由 sudo 新建目录，漏测升级前已存在且无 SRT 属主记录的目录。通过仓库 ADB 入口在已安装 SRT 只读查询，/run、/run/sudo、/run/sudo/ts 均显示 1000:1000。旧映射将整个 /run 归普通用户。

修正旧文件默认属主后，SBK 本机 Debug 与 checkModuleBoundaries 通过，保留数据覆盖安装。真机原目录依次读到 0:0 和 0755、0711、0700，原时间戳文件为 0:0 0600，未清理真实缓存。另用已安装 SRT、sudo、PAM、sudoers 及 APK guest-init，隔离挂载临时账户、配置和运行目录，预置无属主记录的旧目录和空 UID 文件。依据 [Arch sudoers](https://man.archlinux.org/man/sudoers.5.en) 与 [sudo](https://man.archlinux.org/man/sudo.8.en) 核对行为。

- 同一 PTY 冷启动 sudo -n 拒绝，交互 sudo su、exit、sudo su、exit 两次 root shell 内 UID 均为 0，共一次密码提示，无属主警告。缓存内 -n、-v、-l、-u、-i、-s 及 -e、sudoedit 写回通过。隔离 /run/user/1000 仍归 1000:1000。
- 换 PTY 不能复用前一终端认证。sudo -v 后可免密，-k 后不可免密，重新认证再 -K 删除 UID 时间戳文件且不可免密。
- 空运行目录由 sudo 首次创建 ts 目录为 0:0 0700，时间戳文件为 0:1000 0600，认证缓存有效。显式将目录改属 1000 后仍出现原警告，不能复用认证。恢复属主并移除临时用户 wheel 成员资格后，授权被拒。
- 测试未开图形窗口，临时目录退出时删除并确认无残留。未使用用户账户交互认证，未等待自然超时，未做完整原生 Arch 对照或 Release 测试。

## sudo 文件权限与重复认证复验

2026-12-22，PICO OS 6.4.0（20261221031107），Android 16 API 36 arm64，Debug 1.1.2，通用环境 261222，Arch sudo 1.9.17.p2-6。使用 SBK 本机 Debug 和 checkModuleBoundaries 构建检查，保留数据覆盖安装，未启动界面。通过仓库 ADB 入口使用 APK 的文件身份生成代码、SRT 与 guest-init，在隔离挂载下使用当前 sudoers 和 PAM 配置、临时账户及 PTY。未改真实用户凭据和系统配置。

首次补测发现 chown 指定 wheel 时请求落到宿主组，直接创建 0444 文件时无法记录属主。SRT 将组变更保留在 Guest，并只在新建文件描述符上临时补写权限后恢复原模式。最终安装版本复验如下。

- sudo su 仅提示一次密码，目标 UID 0。普通账户直接 su 仍需管理员密码，认证输入结束时拒绝。
- sudoedit 编辑 /etc/test 与 sudo -e 编辑 /root/test 均成功，另起会话确认写回。用户可写 HOME 目录仍触发 sudo 的拒绝。
- 普通账户在受限目录创建、写入、截断、改名、删除、建目录和创建匿名临时文件均返回 EACCES，修改他人文件模式返回 EPERM。改名和跨会话查看属主一致，改归普通用户后可写。
- 0:998 的 0664 文件允许 wheel 成员写入，非成员查询不可写。0666 可写，两种方式创建的 0444 文件均保留 0:0 且普通用户写入被拒。普通用户新文件在 root 视角为 1000:1000。

临时目录退出时移除，回查残留为零。此次未测试真实用户的图形终端、首次安装或 Release，未覆盖完整 Linux 权限模型。

## 原生 sudo 升级后功能复核

2026-12-22，PICO OS 6.4.0（20261221031107），Android 16 API 36 arm64，已安装 Debug 1.1.2。用户反馈 sudo 已能使用。只读核对通用环境为 261222，sudo 1.9.17.p2-6，普通账户属于 wheel，授权文件存在且配置生效条件与补丁一致。未观察用户更新弹窗或安装过程。

使用仓库 ADB 入口、Debug APK 自身的文件身份生成代码、设备已安装的 SRT 与官方 sudo。临时目录副本沿用当前 PAM、sudoers 和授权规则，分别创建临时 wheel 和非 wheel 账户，用 Python PTY、Bash 及标准输入验证，未读取用户密码或使用其认证缓存。隔离目录最初缺少 pacman 引用的配置和 alpm 账户，补齐后只读查询成功。未执行软件包安装、升级、卸载或联网同步。未启动图形窗口，设备临时目录已清理，未修改真实账户、规则和应用数据。

- 通过的路径包括 visudo 语法检查、版本查询、sudo -v、同一 PTY 的 -n 缓存命中、-l、-k 和 -K 后拒绝、另一 PTY 不复用、-S 正确与错误密码、非 wheel 拒绝。未测自然过期。
- whoami、id、-i 和 -s 带命令、-u、-g、-H、-E 保留测试变量、管道、TTY、子命令退出码 37、未知用户和命令的拒绝、pacman -Q sudo 均符合预期，调用方仍为 UID 1000。当前策略拒绝任意 -D 目录，符合 [sudoers 工作目录规则](https://man.archlinux.org/man/sudoers.5.en)，命令内切换目录成功。
- sudo -n su -c 'id -u' 在有效缓存下仍额外提示一次，输入临时 root 密码后得到 0。默认 su 指向 guest-init，其 su_mode 仍要求 root 密码。直接 sudo -i 带命令无需第二次认证。
- sudoedit 和 sudo -e 分别对隔离的 /root、/etc 测试文件拒绝编辑，提示目录可写。真实环境只读检查也显示普通身份下 /etc、/root 可写，未尝试写入。临时普通文件由 sudo 创建，root 读取为 0:0，普通用户读取为 1000:1000，再经 sudo 读取为 0:0。符合 [SRT 保存身份映射](../../../SpatialStudio/spatial-runtime/src/identity.h)的局限，不能当作标准 Linux 文件权限隔离。未放宽 sudoedit 的保护。

## 原生 sudo 交互认证

2026-12-22，PICO OS 6.4.0（20261221031107），Android 16 API 36 arm64，工作台 Debug 1.1.2，Arch Linux ARM sudo 1.9.17.p2-6。基线见[认证前退出](#原生-sudo-在认证前退出)。本机 SBK Debug 和 checkModuleBoundaries 通过，使用 --no-launch 覆盖安装。通过仓库 ADB 入口在 Debug UID 下运行已装 APK 的会话文件身份生成代码和 libspatial_runtime.so，使用已安装的 Guest Bash、sudo、PAM 与包记录，独立挂载临时 etc、home、run、tmp 和 var。账户工具为临时普通用户设置随机密码，未读取或修改用户凭据。未打开图形窗口。

首版非交互认证可以执行 id，真实 PTY 认证后 sudo 分配从端报 Permission denied。独立 openpty 成功，但对该应用拥有的从端执行 chown，即使目标为当前身份也返回 EACCES。核对[上游 PTY 实现](https://github.com/sudo-project/sudo/blob/main/src/get_pty.c)，将 Guest 从端归属放入会话共享表后，跨进程 stat、fstat 和路径查询显示 1000:5，关闭后同编号新从端恢复默认映射。保留 sudo 自身的 PTY 和 Android 设备权限。

最终使用[261222 本地归档](../../../environment-patches/261222/README.md)在隔离目录执行 apply 和 verify，visudo -c 通过，规则文件为 0:0 和 0440。初次试用 Android cache 目录时继承特殊缓存组造成 visudo 属组错误，改用与实际环境相同的私有 files 下临时目录后通过。APK 从已装包记录生成快照，普通用户读取 sudo 为 0:0 和 4755，sudo -n 无凭据拒绝。通过 PTY 运行 sudo -k /usr/bin/id -u，出现密码提示，认证后退出码 0，输出 0，调用者仍为 1000。移除临时用户的 wheel 成员资格后，使用正确密码返回 1，sudoers 拒绝。主动设置 PR_SET_NO_NEW_PRIVS 后执行 sudo 也被拒绝。重复应用成功，已有独立授权文件和以数字 UID 指定的自定义规则均未叠加新授权。

每次退出清理本轮临时目录，确认无残留。没有对现有账户应用补丁，未覆盖正式版、设置页下载升级、完整首装、图形终端入口、空密码或 sudo 全参数。

2026-12-22 已将 [261222 成品](../../../environment-patches/261222/artifact.json)上传至 GitCode，匿名完整下载 20480 字节，大小与 SHA-256 一致。通用清单切换后，SBK 本机构建与模块边界检查通过，Debug 保留数据覆盖安装且未自动启动。从已装 APK 读回目标 261222 和公开直链，设备通用环境仍为 261215。更新弹窗、实际下载应用和用户终端待手测。

## 原生 sudo 在认证前退出

2026-12-22，PICO OS 6.4.0（20261221031107），Android 16 API 36 arm64，已安装的工作台 Debug 1.1.2。用户反馈 sudo 不可用。通过仓库 ADB 入口和 run-as 读取 Debug 的包数据库，已有 sudo 1.9.17.p2-6，base-devel 声明了 sudo 依赖，项目[初始软件清单](../../../versions/manifest.json)包含 base-devel。基础归档单独缺少 sudo 不能代表安装后的状态。

在 Debug 私有 rootfs 使用 APK 自带 libspatial_runtime.so 的独立命令入口，以模拟普通 UID/GID 1000 启动无配置 Bash，绑定 proc、dev 和 sys。依次运行 `id -u`、`stat -c %u:%g:%a /usr/bin/sudo`、`sudo -n /usr/bin/id -u`。前两项返回 1000 和 1000:1000:755。sudo 报 /etc/sudo.conf 属主为 1000、应为 0，随后报告 no new privileges，未执行目标命令。未进入认证，不能据此判断密码、PAM 或授权规则。未开窗、未提交密码、未改账户或安装软件，无临时文件待清理。未验证正式版或交互 su。

[解包器](../../../native/crates/rootfs-extract/src/lib.rs)去除宿主 setuid/setgid，[身份映射](../../../SpatialStudio/spatial-runtime/src/identity.h)按当前保存身份呈现属主，[调度器](../../../SpatialStudio/spatial-runtime/src/dispatch.c)继承当前身份执行子程序并在启用 seccomp 过滤前设置 no_new_privs。[内核文档](https://docs.kernel.org/userspace-api/no_new_privs.html)说明该标志阻止 execve 通过 setuid 获取宿主权限。[sudo 手册](https://man.archlinux.org/man/sudo.8)说明启动权限要求。此记录仅描述修改前的基线，后续见[交互认证](#原生-sudo-交互认证)。

---

[前篇：硬链接、并发、信号与退出](filesystem.md) · [后篇：用户身份与凭据密钥环](identity.md)
