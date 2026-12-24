# 硬链接、并发、信号与退出

[Linux 会话、账户与文件系统](README.md)

## Spatial Runtime 首装与账户切换（续）

### Spatial Runtime 硬链接并发

2026-12-13，B3110 Android 16，独立 Runtime Lab Debug。apps-linkrace 从普通文件开始，父进程对同一文件的额外名称执行 128 轮创建硬链接、改名和删除，两个读进程各 512 次以 O_NOFOLLOW 打开稳定文件、读取和 lstat。初版两个读进程均打开失败，errno 2。首次转换改为 RENAME_EXCHANGE，已有链接计数修改期间通过 .l2s 目录共享与排他锁协调，读进程在确认文件已转换为硬链接时重新解析。修复后稳定名称始终可读，内容、类型、inode 和计数均通过，最后为一个名称。

补测命名管道的两个名称，读端等待期间写端改名、连接并传送一个字节，两个进程正常退出。非普通文件在可能阻塞的打开操作前释放目录锁和信号掩码。最终构建 apps-linkrace、apps-linkcase 的 PRoot/SRT 双向互读、apps-pathcase、apps-signalcase、apps-watchcase 通过。apps-rg 两侧结果相同，均 258 项，此轮 SRT 16.94 ms、PRoot 265.09 ms。未覆盖修改过程中被杀、目录锁所在描述符被其他线程关闭或存储空间不足等异常。未使用原版环境和真实用户文件，未执行 Release。

### Spatial Runtime 硬链接中断恢复

2026-12-13，Swan B3110 Android 16，Runtime Lab Debug。apps-native-link 在应用自己的私有目录调用 Os.link，返回 EACCES 13。新文件仍需使用受管表示。apps-linkrecovery 的独立原始写入程序构造同格式的固定测试条目，持有目录排他锁，在已写入 .next 的指定步骤向自己发送 SIGKILL。控制器确认写进程状态 137，另起 SRT 进程检查，测试完成逐项检查并清理固定名称。模拟的是准确的磁盘中间状态，未在产品代码插入终止点。

初版数据已从 0003 改为 0002 而中间链接未切换时，读进程的 lstat 返回 ENOENT。恢复使用同一存储目录描述符、相邻计数和已有 .next，在排他锁下继续改名。最终四组均通过，覆盖减计数的数据改名前和改名后、先执行无权限文件得到 EACCES、增计数后先删除新名称。均能继续执行名称、内容、类型、计数及已打开描述符测试，无测试条目遗留。apps-linkrace、apps-linkcase 和 apps-processcase 通过。没有证明 .next 创建前、首次转换中途、最后删除、写满或突然断电可恢复。未触及原版与用户数据。

### Spatial Runtime 首次转换

2026-12-13，同一 Swan B3110 Android 16，Runtime Lab Debug。单名称进入 .0001 后再暂存 .add 和 .next。RENAME_NOREPLACE 发布成功前仍有 .add，恢复时先撤回 .next 再清理 .add。若只有 .add，普通读取维持一个名称，下一次改动时清理。发布后按已提交计数完成改名。与此前恢复测试相同，写进程构造指定现场后自发 SIGKILL，并非对运行中产品进程随机注入故障。

apps-linkrecovery 八项均得到写端 137、读端 0。四个新增断点为首次交换完成、仅 .add、.add 和 .next 均已就绪、第二个名称已出现但数据尚未改名。前三处读者见一个名称，可再次创建第二个名称且 inode 不变。最后一处见两个名称。均通过内容、计数、已打开描述符及删除后无遗留检查。apps-linkrace 新增缺失父目录时 ENOENT 且原 inode 和计数不变，覆盖解析阶段失败，不证明发布时磁盘写满的处理。并发、管道、已存在名称与 apps-linkcase 旧格式互读通过。交换前隐藏条目清理、删除名称后尚未写入 .next 的中断、掉电和写满仍未验证。

### Spatial Runtime 删除与覆盖

2026-12-13，Swan B3110 Android 16，独立 Runtime Lab Debug。受管硬链接操作统一使用 .op 暂存名称操作，.next 暂存计数。删除或覆盖前将原名称记录在受管目录，恢复只读原名称是否仍指向同一中间链接，不通过记录的路径删除文件。真实名称仍由 unlink 或 rename 改动。

apps-linkrecovery 的 12 个指定中断现场均为写端 137、读端 0。四个新增断点覆盖仅写入意图、计数已暂存且原名存在、原名已删和同名目标已被普通文件替换。前两者保持三个名称并能继续删除，监控收到 IN_DELETE。后两者保留两个名称并检查新文件或缺失状态，未留下测试用的中间条目。apps-linkrace 在运行时真实执行缺失源文件改名，返回 ENOENT，目标 inode 和链接数不变。成功覆盖后新名称读取新内容，原描述符读取旧内容，最后一次删除后 fstat 链接数为零且仍能读取。并发、命名管道、跨后端硬链接读写和普通文件监控通过。未模拟最后一个名称删除后的隐藏条目清理中断、介质故障或系统断电。

同版独立初始化 APK 使用普通应用 UID，从 ABSENT、IDLE、STOPPED 开始，前台引导窗口一个，安装缓存为原始 20260815 和 261125，既有补丁检查不变。最终 SUCCEEDED、READY、RUNNING，24/24，catalog 末段累计 75638 ms，不含网络。受管账户切换到 UID 1000、HTTPS 默认关联 Firefox、普通用户读取 imv 配置、程序权限及归属两组退出 0。会话输出未见外层 SIGSYS、runuser 错误或归属警告，受管目录无 .op 和 .next。停止后 STOPPED，无临时 UID 进程，已卸载本轮验证包，Next 独立覆盖安装成功，普通版构建输出恢复为原后端，未覆盖设备原版。

### Spatial Runtime 持续运行

2026-12-13，Swan B3110，Android 16，独立 Runtime Lab Debug，运行 apps-soak。一个 SRT 会话用同一父进程完成 5000 轮，每轮分配、附着、标记删除和分离一个 4096 字节的共享段，创建普通文件、写入序号、创建硬链接、删除两个名称、通过已打开描述符读回序号，检查已分离的段编号失效。每五轮 posix_spawn 一个子进程打开剩余名称，检查链接数及序号并回收，合计 1000 个子进程。60 ms 固定节拍，耗时分位数只统计各轮工作时间。无窗口，无用户数据。

| 累计轮次 | 秒 | 描述符 | 映射 | RSS KiB | P50 微秒 | P95 微秒 |
|---:|---:|---:|---:|---:|---:|---:|
| 500 | 30 | 4 | 27 | 1792 | 995 | 2376 |
| 1000 | 60 | 4 | 27 | 1924 | 996 | 2339 |
| 1500 | 90 | 4 | 27 | 1996 | 991 | 2415 |
| 2000 | 120 | 4 | 27 | 2060 | 979 | 2367 |
| 2500 | 150 | 4 | 27 | 2124 | 989 | 2430 |
| 3000 | 180 | 4 | 27 | 2188 | 996 | 2375 |
| 3500 | 210 | 4 | 27 | 2252 | 991 | 2353 |
| 4000 | 240 | 4 | 27 | 2268 | 961 | 2436 |
| 4500 | 270 | 4 | 27 | 2268 | 972 | 2614 |
| 5000 | 300 | 4 | 27 | 2268 | 969 | 2588 |

第 1500 轮附近开始按 smaps 分组采样，soak-peers 会话表映射由 260 KiB 增至 532 KiB，其余映射各次合计 1736 KiB。符合固定表按需触页的表现，跨过 4096 个槽位后两批 RSS 未再增长。末两批 P95 高于之前各批，单轮不足以归因。最后 waitpid 得到 ECHILD，实验 UID 无进程，未留下共享段目录、会话文件或文件操作的暂存条目。只证明本轮五分钟固定工作量下的行为，不能外推到整日桌面、GPU、温控、图形应用常驻或证明完全无泄漏。

### Spatial Runtime 消息队列与初始信号

2026-12-13，同一 Swan B3110 Android 16，Runtime Lab Debug，固定用例 apps-msgcase 在 WSL Linux 普通用户下通过通用分支，初版 SRT 第一次 msgget 收到宿主 SIGSYS，编号 186，退出 159。按[会话消息队列](../../design/platform/runtime/lifetime.md#会话消息队列)实现会话共享控制表与按需映射的数据文件。读写等待使用共享 futex 版本字，等候期间不持目录锁。没有替换应用命令或修改宿主策略。

增加信号中断步骤后第一次等待以闹钟退出 142，未清理的队列使夹具清理报目录非空。仅移除实验目录的本次 q1 后补充分段定位，明确停在中断用例。显式解开 SIGUSR1 后退出 0 且检测到进程原先屏蔽了该信号。SRT 首次进入 Linux 时清空宿主线程掩码，客户 exec 仍继承自身掩码。最终用例证实新会话未屏蔽 SIGUSR1、主动屏蔽后 exec 子进程保留该位、恢复后等待返回 EINTR。

真机 SRT 通过按键创建与冲突、非阻塞空读、最小合格类型及同类型顺序、截断与 E2BIG 后消息仍在、控制统计、跨 exec 收发、切换普通用户后拒绝 0600 队列写入和控制、容量限制及阻塞唤醒、删除唤醒 EIDRM 和 IPC_PRIVATE。附加过滤器的子进程保留 SIGSYS，随后同键查询无新对象。PRoot 在类型 5、3、5 中按 -5 选择时未返回预期的类型 3，故对照整体有差异。apps-shmcase 的 SRT 分支仍通过，PRoot 仍在权限断言失败。apps-signalcase、apps-processcase 和 apps-peercase 双方通过。未覆盖所有 msgctl 扩展、无效客户地址、磁盘满、写入中途退出或所有竞态。信号设置失败的错误报告随后补充 errno，未制造该异常。未运行 Tabby 长稳或 Release。

### Spatial Runtime 会话信号量

2026-12-13，同一 Swan B3110 Android 16，Runtime Lab Debug。按[会话信号量](../../design/platform/runtime/lifetime.md#会话信号量)使用 apps-semcase。WSL 普通用户分支通过。改动前 SRT 在 semget 收到宿主 SIGSYS 190，退出 159。接入会话映射后，SRT 通过按键查找与冲突、原子批操作和重复索引、等待零与资源、计时等待、控制及权限、删除唤醒、exec 后退出恢复、未回收子进程退出唤醒父进程、撤销量抵消和 SETVAL 清除。PRoot 在已有键以零数量查询时返回 EINVAL，整体对照未通过。apps-peercase 双方通过，apps-msgcase 和 apps-shmcase 的 SRT 通过，PRoot 分别仍在类型选择和权限处失败。

有退出撤销记录的集合在操作时处理死亡进程，等待期间最长每 50 ms 重查。当前按 PID 归属，未处理 PID 快速复用、独立进程共享 CLONE_SYSVSEM、等待者被强制终止后计数残留以及所有扩展控制命令。Debug Next 独立覆盖安装，未启动。普通 Debug 构建恢复为 PRoot，未安装。未做长稳和 Release。

### Spatial Runtime 跨挂载名称操作

2026-12-13，同一 Swan B3110 Android 16，Runtime Lab Debug 的 apps-pathcase 复现根目录向独立账户挂载改名成功且源文件消失，跟随链接后创建跨挂载硬链接也未返回 EXDEV。按[跨挂载名称操作](../../design/platform/runtime/lifetime.md#跨挂载名称操作)在解析时返回最终挂载身份，只有双路径操作需要这一结果。改动后 SRT 通过目录句柄改名时的 EXDEV、源文件保留、跟随符号链接、嵌套 /dev/shm 和挂载内改名。PRoot 对照仍失败。apps-linkcase 新旧后端双向互读通过。硬链接测试改用单独临时源，避免旧后端转换共用样本，最终 apps-pathcase 的 SRT 仍通过，PRoot 在四项断言失败。未覆盖 AT_EMPTY_PATH、重叠宿主别名和任意并发改名。

同源码独立初始化 Debug 从 ABSENT 起步，复用 20260815 归档与 261125 补丁缓存，完成 24/24，状态 SUCCEEDED。runuser 进入 UID 1000、Firefox 默认 HTTPS 关联、imv 配置与可执行文件及普通用户归属检查均退出 0。普通账户执行 mv 将一个字节的临时文件从 /tmp 移入 /home/lab，目标长度及源名称消失检查通过，临时文件与目录已清理。停止会话确认 STOPPED 后卸载本次临时包。Next 独立安装保留，普通 Debug 只构建未安装，未做 Release。

### Spatial Runtime 线程身份

2026-12-13，Swan B3110 Android 16，Runtime Lab Debug。依据[线程身份](../../design/platform/runtime/lifetime.md#线程身份)，apps-threadid 首次让工作线程单独切换身份后，SRT 主线程在第 71 行未能保留 UID 0 和附加组 7。原实现按进程共享可写变量。改为按内核 TID 索引只读身份快照，在 clone 和 clone3 调用前取得创建者的记录，子任务返回客户代码前绑定自己的槽。相同身份复用，exec 的大小计算和序列化使用同一份记录。会话 IPC 权限及归属按调用者身份计算，宿主 UID 不变。

最终 SRT 通过主线程身份保持、工作线程 UID/GID 1000 与附加组 44、文件归属、嵌套线程及 fork 和 exec 继承、POSIX_SPAWN_RESETIDS 保留父进程有效身份、glibc 跨线程切换到 UID/GID 1000 与组 55。PRoot 在工作线程组合断言第 34 行失败，初次失败后等待到闹钟，改为工作线程失败即退出后仍在相同断言失败。未进一步归因旧后端。

apps-idcase 的 PRoot 分支首次在 fstat 归属断言失败。确认上轮首次跨挂载对照把 Runtime Lab 的单字节 fixture/file 转为两层模拟硬链接。将实验包内这一字节移回原名，删除该链的中间别名后，两边 apps-idcase、apps-processcase、apps-signalcase 均通过。再跑已隔离源文件的 apps-pathcase 后样本仍为普通文件，SRT 通过，PRoot 仍有四处跨挂载差异。apps-peercase 双方通过，apps-semcase、apps-msgcase、apps-shmcase 的 SRT 均通过，PRoot 各自仍在原有断言失败。

一次 gui-local-tabby-profiles 使用独立空白账户和单个离屏合成窗口，按下至主体变化 2.421 秒，复核看到四个列表选项，65 帧，退出 0。仍有设备、总线与权限诊断，画面已删除。Debug Next 已保留数据安装，普通 Debug 保留 PRoot 只构建未安装。无 Release、桌面长稳或完整首装复测。

TID 索引表占用 32 MiB 虚拟地址，实际按页使用。不同身份组合的记录保留至地址空间释放或执行新程序，未评估大量不同身份组合的开销。当前只在既有 ARM64 程序上验证 IP0 和 IP1 传递，不保证任意手写调用约定。对端凭据表仍按进程发布，未验证同一进程的不同身份线程同时连接、嵌套信号在创建期间切换身份等情形。

### Spatial Runtime 标准流与会话回收

2026-12-13，同一 Swan B3110 Android 16。线程身份改动后的独立初始化 Debug 复用 20260815 和 261125 本地归档，从 ABSENT、IDLE、STOPPED 完成 24/24，状态 SUCCEEDED、READY、RUNNING。runuser 切换与 HTTPS 关联检查、普通用户 UID/GID 及 imv 文件归属检查退出 0。普通用户用 setsid 启动一个 90 秒的 sleep，父 shell 正常退出后确认 sleep 已独立成组并由会话监管者接管。随即发送 STOP_SESSION，两秒后状态 STOPPED，本包进程仅剩 Android 应用，sleep、会话总线与密钥环均已退出。观察前未使用 force-stop。

Runtime Lab Debug 的 apps-peercase 增加关闭三个标准流并 exec 的子用例。SRT 初版子进程等待状态 768，对应退出 3，说明标准错误仍然打开。客户程序和根目录占用较小编号后，会话身份表取得了编号 2。按[标准流与会话记录](../../design/platform/runtime/lifetime.md#标准流与会话记录)在首次打开或重开表文件时先把低编号移至普通描述符区，再对会话记录加锁。两后端 apps-peercase 和 apps-processcase 通过，覆盖执行后标准流关闭、再关闭普通描述符并改组后标准流仍关闭、下一次打开返回 0、禁止转储的双向身份和并发启动。

在同一个已停止的临时包保留数据安装修复版。后台广播在冷启动准备期间未得到运行中会话，准备完成后后台请求被 Android 拒绝，4006 ForegroundServiceStartNotAllowedException。打开一个前台引导窗口后启动成功，密钥环服务就绪。普通账户 UID/GID 和 Firefox 关联保留，Bash 关闭标准流后执行新 Bash 检查 /proc/self/fd/0 至 2 均不可用，退出 0。停止两秒后仅剩 Android 应用，卸载临时包和空白测试数据。Next 保留数据安装，普通 Debug 只构建未安装。未测 Release。身份表仍使用一个普通 CLOEXEC 描述符，未实现任意描述符隔离，未改变后台启动限制。

---

[前篇：首装、身份与共享内存](session.md) · [后篇：sudo 认证、权限与缓存](sudo.md)
