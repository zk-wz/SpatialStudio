# 会话、进程与维护互斥

[工程约定](../README.md) · [模块职责](../../../SpatialStudio/runtime-supervisor/AGENTS.md)

## 进程与协议

单一 SRT 会话：状态机、spawn（argv 数组，绝不 sh -c）、控制 socket 客户端连接、guest 注册表、命令启停（LaunchOutcome，`launchCommand(argv, env, timeoutMs=60_000)`，**超时不杀进程也不删 pending 条目**——TimedOut 仅表示等待 Exit 超时，不证明已 Started/exec 成功或仍存活，pending 保留到 Exit 消息，`stopLaunch` 对长驻 launch 才有效）、 `stopLaunch(launchId)`（kill 消息，幂等，返回是否已发出）、停止（shutdown→10s 退出观察→强杀→2s 退出观察）、输出有界轮转、强停恢复。

单 actor 线程（`IO.limitedParallelism(1)`）+ `Mutex` 门；socket 阻塞读在独立 IO 协程，消息经 Channel 交 actor。严格握手：连接后 5s 内 hello 且 **v==7** 才 ack/RUNNING；v 不匹配 → err 4011 + FAILED；握手前非 hello → err 4009；断线 → FAILED + pending 全 SessionClosed。

错误码段 4006-4011；`runtime/supervisor-state.json` 原子写。

协议变更同步 protocol 文档 + api + runtime-ipc + guest-init 四处并升 IpcVersion。

## 启动与恢复

启动恢复在 actor 内于首次启动前执行且每进程只处理一次；已有当前进程持有的 SRT 句柄时不清理会话或控制 socket，迟到回调不得将新 RUNNING/STARTING 状态当成旧持久化残留。

单一 Linux 会话在 spawn 前申请 specialUse 前台服务，通知展示运行状态；仅真实进程确认不存在或退出后释放，FAILED 和未知退出不提前释放。启动被 Android 拒绝则返回启动失败，不修改系统 CPU 策略、不自动重建 SRT；长期后台存活仍需真机验证。

在 rootfs 下以 libspatial_runtime.so session 启动 sbin/guest-init，传入账户身份、会话对端表和 `--links=<rootfs>/.l2s`。挂载 /run/spatialdesktop、/home、/mnt/android、/dev、/proc、/sys，以运行目录提供 /dev/shm 和 /sys/fs/selinux。

工作目录为账户 HOME，控制套接字为 /run/spatialdesktop/control.sock，由 guest-init 统一回收退出时的会话后代。

**会话启动责任**：`prepareStartLocked` 调用 `RootfsManager.ensureIdentityDefaults(rootfsDir)` （幂等；已装 rootfs 无需重装）。

**guest-init 版本一致性**：session 启动前（prepareStartLocked）host 侧幂等重 stage `libspatial_guestinit.so` → `rootfs/sbin/guest-init`；App 更新后旧 rootfs 不得滞留旧协议 （4011 缺陷已修）。

会话启动在已有 rootfs 使用权内调用 `rootfs.ensureFontEnvironment`，离线补齐共享字体及旧底座遗漏的 Fontconfig 默认规则；共享字体及 Host 入口供给失败返回 `guest_environment_provision_failed`，不得启动 SRT 后再冒称环境完整。规则与一次性升级策略归 rootfs-manager，启动器不按应用设置字体或字距。

## 身份与宿主文件

**launch 级双身份**：`launchCommand(..., uid: Int? = null, gid: Int? = null)`，uid/gid 必须成对； launch 默认 root（provision/pacman/GPU 探针）；终端 launch 带 uid/gid=1000（GuestIdentity，终端不自动 root）；降权保留 caps_active（PR_SET_KEEPCAPS）供 su 提权；SRT 模拟身份非 Android 级安全边界（guest 全进程共享同一真实 app uid），root 密码是 su 交互 UX 门，首次由用户设置且仅以 shadow 哈希保存。

显式重建环境，root 使用 HOME=/root、USER=root，普通进程按 UID 1000 账户快照提供 HOME/USER/LOGNAME/SHELL，不继承宿主 LD_* 或 Termux 变量。启动前准备 .l2s，保留模拟硬链接和原有数据布局。

用户要求的本机视图独立映射到 `/mnt/android`，实际读写由 Android UID/DAC/SELinux 决定，不改 guest `/data` 或 Linux 根目录。`/mnt/shared` 是指向 `/mnt/android/sdcard` 的客体软链接；只使用一个宿主根绑定，避免多重非对称 storage bind 破坏绝对软链接解析。授权在 app-shell，guest 全进程共享真实 UID；不宣称其它应用私有文件、系统写权限或 SAF-only provider 可用。

已占用的 `/mnt/shared` 保留并明确拒绝准备，不覆盖用户文件。

系统根下的 `.l2s` 与持久用户树的 `home.srt-links` 分开管理。后者按需建立，位于 `home` 旁边，随用户树保留和备份，不随 rootfs 重建。见[持久主目录硬链接](../../design/platform/runtime/identity.md#持久主目录硬链接)及[设备记录](../../evidence/runtime/README.md)。

## 登记与回执

普通应用提供 launchTerminalResult/launchAppResult 保留 LaunchOutcome；零退出码不证明窗口或单实例复用，TimedOut 不证明 Started。旧 LaunchId? 适配入口仅兼容现有调用，不得拿非空值通过窗口 Gate；协程取消必须继续传播。

guest 注册表只接收本 session 已登记请求的 Started；相同 id/pid 重复幂等，未知请求、非正 PID、同 id 改 PID、活跃 PID 争用不得污染 guests。Exit 已登记 PID 必须一致，未 Started 的 pid=0 前置失败可收敛，重复/未知 Exit 不生成成功事件。普通命令写失败与 session 关闭清登记；供给命令写失败保留登记，以便迟到有效 Exit 收敛保护；等待超时不清登记。该表不是子进程或 Wayland 连接生命周期证明。

GuestAppLauncher.applicationNames 只保存实际 launchId 对应的 Host 展示名，启动结果/guest 注册身份分别判断；不新增 guest IPC 字段，不把命名关联提升为关闭所有权。新启动清理已退出的名称记录。

## 使用权与停止资格

会话在准备启动、读取/重 stage rootfs 之前取得 RootfsManager 使用权，保持到确认进程退出；超时/未知存活继续保留，FAILED 后确认退出可在 stop 或下次 start 释放。不得只在 startSession 调用期间持有，否则运行中仍可被重装。准备失败未产生活进程时释放。

GuestProvisioner 的离线供给、测试客户端/GPU probe staging、GPU 与 keyring 前置路径都按整个操作持有 rootfs 使用权（包括等锁），维护独占期间返回 false，不修改文件。

SessionMaintenanceAccess 统一供给、会话启动/命令登记与停止的准入；忙时拒绝，不排队成迟到停止。五类供给入口同时持有 rootfs 与会话操作使用权；停止资格在 actor 切回调用方之前存入 finally 可见变量，避免 prompt cancellation 丢失凭证。

withRuntimeUse 为跨步骤准备持有会话准入与 rootfs 使用权；拒绝时不执行 action，挂起期间不释放，异常/取消在 finally 释放。GuestAppLauncher 普通应用路径覆盖音频前置到用户 launch 的整个区间；它不是窗口存活或成功出图凭证。

stopSession 的 canStop 在独占停止准入与 actor gate 内准备；false/异常不发送 Shutdown。finish 接收实际退出结果，并在 NonCancellable 中完成后才释放准入/gate，取消也不能跳过；prepare/finish 不得重入 supervisor。窗口许可由组合层注入，本模块不依赖窗口实现。

## 供给命令与断线

供给的六处 guest 命令只走 launchProvisionCommand，登记时按 LaunchId 保护到有效 Exit 或观察到整个会话进程退出；等待超时、调用者取消、SessionClosed 和部分写入失败都不能当作远端 writer 已退出。未知 writer 仍在时禁止普通停止强杀；失联保护按 v7 两端排空处理，ARM 回归待补。普通应用命令仅登记阶段持有准入权，不把所有常驻应用当作供给事务。

GPU/keyring 供给通过 tryPackageProvision 互斥；前一个宿主操作未结束或有受保护命令尚未观察到退出时，新的请求立即拒绝。取消/超时不允许第二个 writer 抢入；已观察到会话退出仅清远端保护，不释放仍在运行的宿主操作。离线供给和 staging 继续走普通使用权，不因 GPU/keyring 忙碌阻塞 L0；这不替代商店/终端包事务的全局写协调。

供给写失败仍向原调用者报告 Failed，不保留无人等待的 deferred；仅保留原 LaunchId/PID 回执校验登记。有效 Exit（含非零退出）只证明该命令退出并解除保护，不补写 marker、不重发供给、不把原调用改为成功。断线后不能据旧回执解除仍存活会话的保护。

供给 Launch 显式传 protect_on_disconnect=true；Exit 只有 tree_exited=true 才释放对应保护，false 返回未知失败，不允许 marker。Host failure 有保护时跳过强杀，保留句柄/rootfs 使用权；guest EOF 排空实现见 guest-init。非当前版本回执不消费登记。

## 退出观察与清理

SRT 退出观察独立于控制 socket 及输出 EOF；只确认退出才将活跃会话标 FAILED 并结算待处理启动，未知观察不释放使用权，旧进程观察不影响替换会话。Android phantom-process 数量限制不能由前台服务或启动串行化豁免，设备级资源上限不由产品自动更改。

活动会话断连记录控制链路阶段和强停请求之前的根进程观察。异步进程观察到实际退出时另记退出值；宿主已请求停止后的退出值不证明是系统先清退。断开、供给保护、确认退出和清理共用原有串行状态机，不因诊断再启动后台任务。

停止的两段退出观察使用 isAlive + 可取消 delay，不把阻塞 Process.waitFor 包在协程 timeout 中。强杀未证退出/观察失败保留 STOPPING、Process 句柄与 pending，不返回成功；重试停止继续观察，FAILED 也进入清理。只有观察到退出才发布 STOPPED；旧进程仍活着或存活状态未知时拒绝重新 start。取消向上传播，不伪造退出。

这不是整个停止链的硬时限证明：控制 socket 写入/关闭、文件持久化以及 OS 调用仍需单独验证。尚不能以这些等待测试替代包事务/未保存窗口检查或跨服务维护互斥。

maintenanceState 是准入状态的类型化实时快照，只含计数和标志，不暴露命令正文/ID。 inspectMaintenance 只观察 Process.isAlive；确认退出或没有进程才释放远端命令和会话 rootfs 使用权，存活/未知则保留。它不发命令、不停进程、不重启、不写状态文件，不声称供给成功或把会话状态直接改为 STOPPED；仍活跃的宿主操作保持自己的使用权。

## 验证边界

JVM 单测覆盖 `SessionStateMachine`。`scripts/smoke-device-linux.sh` 默认不创建窗口；`--full` 仅增加 GPU 标记与资产检查，不能证明 runtime、compositor 或 GPU 的运行行为。实际验证按[设备专项](../../../scripts/AGENTS.md)选择，不把主机测试当作 ARM SRT 证据。
