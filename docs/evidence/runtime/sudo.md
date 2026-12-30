# sudo 认证、权限与缓存

[Linux 会话、账户与文件系统](README.md)

## Pacman 完成事务后丢失会话

2026-12-30，B3110，PICO OS 6.4.0，普通 Debug，用户在终端执行 `sudo pacman -Syu`。19:29 的头显截图显示生成启动镜像失败，余下的缓存钩子和第二次 `sudo` 都报 `peers: No such file or directory`。仅在内存核对截图，没有保存用户画面。

按北京时间对齐 ALPM 与 Host 记录：19:28:21 软件包事务已完成，含 linux-aarch64 7.4-4 和 sudo 1.9.17.p2-7。19:28:27 运行模块依赖更新，19:28:28 开始执行 `90-mkinitcpio-install.hook`。19:28:57 控制通道断开，监督器报告 4006、会话失败并停止前台服务。同秒有 83 次找不到模块和首批 `peers`，后者共 617 条。启动镜像文件为零字节，不参与 Android 启动。没有遗留包锁，不能据此认定后置维护全部完成。

该错误来自 SRT 装载器连接会话身份表，不是软件仓库缺包。根退出后监督器清理表，旧终端仍可能收键，却无法再执行新程序。头显当前子进程上限为 32，事件日志已不覆盖原故障时点，不能仅凭上限认定是系统清退。未重做真实滚动升级，也未修改内核包、启动文件、签名策略或沙箱。

同一台设备、正常应用 UID、首次启动空会话后，使用原版 mkinitcpio 42.2-1 和已安装的 7.4.0-4-aarch64-ARCH，指定独立临时工作目录与镜像，停在镜像生成，不执行镜像生成后的外部脚本。硬件自动探测产生 634 次权限拒绝，仍能展开模块、生成依赖和压缩镜像，用时 54.87 秒，返回 0，镜像 184042193 字节。没出现模块缺失、丢表或会话退出。采样到调试包 UID 最多 20 个进程（含采样命令），未见对应系统清退记录。已清除测试文件。该对照排除了“自动探测失败必然导致断连”，不能证明用户原有多进程现场正常。

已装版本的 `add_module` 从 `modinfo` 读不到结果就报模块不存在，同时把该命令的 stderr 丢弃。首个报错的 `pata_rdc` 文件在目录内，模块查询和其他进程一样依赖身份表。日志精度不支持认定“缺模块导致会话退出”。Host 的独立退出观察间隔为 250 毫秒，读到控制连接关闭的协程可抢先把会话标成失败，因此现有日志可能没有退出码。会话输出未查到 guest-init 的 poll 错误或 panic，19:28:09 的 Android 隔离服务退出属于已不再需要的图片解码服务，与 19:28:57 的会话根不是同一进程。

现场后八项依次是 D-Bus 重载、字体缓存、GIO 模块、GLib schema、GTK 输入模块、图标缓存、Texinfo 和桌面数据库。它们有运行记录但没能执行新进程。不能以包管理器退出码或重启后可打开终端代替各项成功记录。

一次离线单窗对照：真实 foot、sudo 和 pacman，独立临时数据库、仅元数据的本地包和与设备相同内核的临时预设。后置钩子调用 `mkinitcpio -P`，随后用独立钩子执行 `modinfo` 查询 `pata_rdc`。模块查询阶段采到 22 个同 UID 进程，最高 27 个，含测试控制进程。事务和镜像均返回 0，镜像 184042104 字节，下一钩子及独立库查询成功，无 `peers`。现场另有 Firefox 和终端的打开记录，未观察到对应的退出记录，故还要区分并发。未修改正式包和镜像，已删除本轮临时目录。

第一次尝试恢复双窗时，浏览器在建窗前即[因 GTK 动态库装载失败而退出](../browsers/firefox.md#滚动升级后图像库接口不匹配)，没有运行事务。后续对照只允许 Firefox 进程使用设备本次更新前保留的库，不能覆盖当前系统文件。

第二次用同一台头显缓存的旧版 GdkPixbuf，仅在临时 Firefox 的库路径生效，独立配置离线空白页正常出窗。加一个真实终端执行同样的独立事务，脚本以 `exec` 进入应用，不常驻 Python。浏览器进程 11 个，同一 UID 采样最高 36 个（含宿主，不能直接当作系统计入的子进程数）。23:50:18.538 ActivityManager 明确以 `Trimming phantom processes` 杀掉 `libspatial_runtime.so` 和 `dbus-daemon`，首个 PID 与采样的会话根相同，父 PID 为本次 Debug；下一毫秒记录根死亡。随后会话 FAILED，镜像日志和 Pacman 日志均有 `peers`，后续模块钩子和独立库查询未完成；镜像和 Pacman 仍都返回 0。实验结束后方才关闭自有残留，恢复待机，正式数据库与启动文件未变。

这证明本机能因 Android 子进程裁减出现同一串错误，并非每次运行镜像脚本必然失败。裁减取决于设备上当时的进程，不能把某个同 UID 数量当作门槛。本次触发在打包期间，原截图那次在模块枚举期间，原时段没有留存系统裁减行，不能将两次等同。参见 [Android 16 的裁减实现](https://github.com/aosp-mirror/platform_frameworks_base/blob/android16-release/services/core/java/com/android/server/am/PhantomProcessList.java#L405-L448)。不修改系统限制，不关闭终端沙箱，不补跑真实更新。

12 月 31 日，同机 Debug 复测。先前被清退的会话保留 FAILED 记录，已无运行进程；从正常入口能重建到 RUNNING。正式恢复配套库后，无临时库覆盖的 Firefox 离线空白页和 foot 确认同时出窗，Firefox 仍为 11 个进程。独立事务装入与上次相同的元数据包，临时钩子目录之后再加载已生效的 `/etc/pacman.d/hooks/`。同名自动镜像钩子没有调用，后续钩子用 `modinfo` 找到了 `pata_rdc`，Pacman 退出 0，独立包库可查询，未出现 `peers` 或对应会话根的裁减，采样最高 25 个同 UID 进程，事务后会话仍为 RUNNING。

主动关闭自有窗口和会话，移除独立目录。正式 Pacman 日志、原启动镜像和配置的尺寸及修改时间、包目录数、锁状态与该次离线事务前一致。未刷新仓库、重做 `-Syu`、手动续跑此前八项或改动系统子进程限制。验证的是正常包安装和后续钩子能继续，不是任意并发下不会清退，也不是对原更新后所有桌面缓存的验收。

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
- sudoedit 和 sudo -e 分别对隔离的 /root、/etc 测试文件拒绝编辑，提示目录可写。真实环境只读检查也显示普通身份下 /etc、/root 可写，未尝试写入。临时普通文件由 sudo 创建，root 读取为 0:0，普通用户读取为 1000:1000，再经 sudo 读取为 0:0。符合 [SRT 保存身份映射](../../../native/crates/spatial-runtime/src/identity.rs)的局限，不能当作标准 Linux 文件权限隔离。未放宽 sudoedit 的保护。

## 原生 sudo 交互认证

2026-12-22，PICO OS 6.4.0（20261221031107），Android 16 API 36 arm64，工作台 Debug 1.1.2，Arch Linux ARM sudo 1.9.17.p2-6。基线见[认证前退出](#原生-sudo-在认证前退出)。本机 SBK Debug 和 checkModuleBoundaries 通过，使用 --no-launch 覆盖安装。通过仓库 ADB 入口在 Debug UID 下运行已装 APK 的会话文件身份生成代码和 libspatial_runtime.so，使用已安装的 Guest Bash、sudo、PAM 与包记录，独立挂载临时 etc、home、run、tmp 和 var。账户工具为临时普通用户设置随机密码，未读取或修改用户凭据。未打开图形窗口。

首版非交互认证可以执行 id，真实 PTY 认证后 sudo 分配从端报 Permission denied。独立 openpty 成功，但对该应用拥有的从端执行 chown，即使目标为当前身份也返回 EACCES。核对[上游 PTY 实现](https://github.com/sudo-project/sudo/blob/main/src/get_pty.c)，将 Guest 从端归属放入会话共享表后，跨进程 stat、fstat 和路径查询显示 1000:5，关闭后同编号新从端恢复默认映射。保留 sudo 自身的 PTY 和 Android 设备权限。

最终使用[261222 本地归档](../../../environment-patches/261222/README.md)在隔离目录执行 apply 和 verify，visudo -c 通过，规则文件为 0:0 和 0440。初次试用 Android cache 目录时继承特殊缓存组造成 visudo 属组错误，改用与实际环境相同的私有 files 下临时目录后通过。APK 从已装包记录生成快照，普通用户读取 sudo 为 0:0 和 4755，sudo -n 无凭据拒绝。通过 PTY 运行 sudo -k /usr/bin/id -u，出现密码提示，认证后退出码 0，输出 0，调用者仍为 1000。移除临时用户的 wheel 成员资格后，使用正确密码返回 1，sudoers 拒绝。主动设置 PR_SET_NO_NEW_PRIVS 后执行 sudo 也被拒绝。重复应用成功，已有独立授权文件和以数字 UID 指定的自定义规则均未叠加新授权。

每次退出清理本轮临时目录，确认无残留。没有对现有账户应用补丁，未覆盖正式版、设置页下载升级、完整首装、图形终端入口、空密码或 sudo 全参数。

2026-12-22 已将 [261222 成品](../../../environment-patches/261222/artifact.json)上传至 GitCode，匿名完整下载 20480 字节，大小与 SHA-256 一致。通用清单切换后，SBK 本机构建与模块边界检查通过，Debug 保留数据覆盖安装且未自动启动。从已装 APK 读回目标 261222 和公开直链，设备通用环境仍为 261215。更新弹窗、实际下载应用和用户终端待手测。

## 原生 sudo 在认证前退出

2026-12-22，PICO OS 6.4.0（20261221031107），Android 16 API 36 arm64，已安装的工作台 Debug 1.1.2。用户反馈 sudo 不可用。通过仓库 ADB 入口和 run-as 读取 Debug 的包数据库，已有 sudo 1.9.17.p2-6，base-devel 声明了 sudo 依赖，项目[初始软件清单](../../../versions/manifest.json)包含 base-devel。基础归档单独缺少 sudo 不能代表安装后的状态。

在 Debug 私有 rootfs 使用 APK 自带 libspatial_runtime.so 的独立命令入口，以模拟普通 UID/GID 1000 启动无配置 Bash，绑定 proc、dev 和 sys。依次运行 `id -u`、`stat -c %u:%g:%a /usr/bin/sudo`、`sudo -n /usr/bin/id -u`。前两项返回 1000 和 1000:1000:755。sudo 报 /etc/sudo.conf 属主为 1000、应为 0，随后报告 no new privileges，未执行目标命令。未进入认证，不能据此判断密码、PAM 或授权规则。未开窗、未提交密码、未改账户或安装软件，无临时文件待清理。未验证正式版或交互 su。

[解包器](../../../native/crates/rootfs-extract/src/lib.rs)去除宿主 setuid/setgid，[身份映射](../../../native/crates/spatial-runtime/src/identity.rs)按当前保存身份呈现属主，[调度器](../../../native/crates/spatial-runtime/src/exec.rs)继承当前身份执行子程序并在启用 seccomp 过滤前设置 no_new_privs。[内核文档](https://docs.kernel.org/userspace-api/no_new_privs.html)说明该标志阻止 execve 通过 setuid 获取宿主权限。[sudo 手册](https://man.archlinux.org/man/sudo.8)说明启动权限要求。此记录仅描述修改前的基线，后续见[交互认证](#原生-sudo-交互认证)。

---

[前篇：硬链接、并发、信号与退出](filesystem.md) · [后篇：用户身份与凭据密钥环](identity.md)
