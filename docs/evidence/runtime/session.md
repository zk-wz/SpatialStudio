# 首装、身份与共享内存

[Linux 会话、账户与文件系统](README.md)

## Spatial Runtime 首装与账户切换

2026-12-13，Swan B3110 Android 16 API 36，增量版本 20261204022939。独立 Debug 验证包使用 Next 启动链，使用应用私有下载缓存中的原始 20260815 系统和 261125 通用补丁，保留产品解包、补丁检查及包事务。首次后台启动服务被拒绝，此后先将独立验证入口置于前台。未操作原应用，也未使用个人账户。

首次安装 Firefox 时遇到 SIGSYS 452。apps-modecase 验证了 fchmodat 对普通文件与不跟随软链接的差别及同身份 chown，修复后独立包 24 项完成，末段累计约 68 秒，不含下载。此时仍有默认关联缺失和部分包文件所有权告警。首次终端进程已启动，但引导界面占用入口，未取得 Linux Surface，不计画面通过。

受管 runuser 返回 1。apps-idcase 中 PRoot 的审计套接字在 UID 0 和 1000 分别返回 93、13，SRT 最初为 13、13。对齐后两个后端均为 93、13，apps-socketcase 通过。继续切换用户时返回 159，记录 SIGSYS 219，系统会话含可选 pam_keyinit。补充不受支持的 keyctl 返回路径后，最小程序用无效操作号获得 ENOSYS，两个后端通过。未更改 PAM 配置或授予宿主权限。

空白复测时，提前配置已看过引导的测试状态会让 Shared 主窗口在准备途中退至后台，本次在启动前台服务时失败，已有版本事务禁止重放。清理该临时包后，在引导位于前台时走真实准备流程，24/24 完成，runuser 后 UID 为 1000 且用户 HTTPS 默认关联指向 Firefox 的组合检查退出 0。日志仍有 16 项提取时的归属警告，不能视为完整文件权限兼容。

仅在独立验证包完成安装并停止会话后设置测试用的已看过引导偏好，再覆盖安装含扩展属性与 truncate 的 Debug 版。apps-modecase 两组通过，含路径截断、链接和 fd 读取属性、删除。通过产品启动器串行打开终端和 Firefox，分别从实际 Linux Surface 取得 1588×976 的普通账户提示符和 1600×1215 的本地测试页，JavaScript 计算结果正确。关闭后窗口列表为空，两个应用主进程均退出。帧已移除。未以出窗推断 GPU 零拷贝或实际输入通过。

### Spatial Runtime 系统回退和 Wine

同一设备与独立验证包，从应用中心申请融合版，在能力确认时仅缺 Wine。经安装器网络下载 Wine 261213-1，apply 和 verify 均返回 0，能力事务完成后自动继续游戏安装，目录显示 pvz-fusion 4.1-2 已安装。独立 runtimecheck 测试前缀完成初始化，dosdevices/z: 为 23 字节普通文件。受管入口启动 Wine 自带的 x86_64 cmd.exe，只有经 Z 盘找到该账户的测试页才返回 42，实际获得 42。

停止该会话后先覆盖安装同一应用 ID 的普通 PRoot Debug，再停会话覆盖安装 SRT Debug。两次均从已有树启动，分别核对 runtime 字段、RUNNING、UID 1000、用户测试文件、原 Firefox 默认关联、同一 Wine 前缀的 system.reg、Z 盘无根链接和 pacman 包记录，组合命令均返回 0。目录仍识别融合版，Windows 文件检查在两次切换后都返回 42。只证明本轮测试快照，未操作用户旧系统，未证明任意历史版本或异常中断恢复。

apps-pathcase 补测 /dev 描述符相对打开共享内存与重复斜线，首次用只读方式打开 /dev 被拒绝，改用 O_PATH。修正原生挂载路径提前返回后两组通过。apps-processcase 补测执行权限不足、普通文本执行失败后继续创建线程与子进程，两组通过。apps-linkcase 双向互读、apps-peercase、apps-idcase、apps-modecase、apps-signalcase 和 apps-bash 对照通过。

从应用中心首次打开融合版，先见 Wine 初始化窗口，启动器返回 Command:TimedOut（产品按请求已发出处理）。实际进入游戏后约一分钟仍为黑屏，继续观察可见中文更新说明。使用窗口 ID 定向发送一次左键后进入主菜单，确认真实画面。Android AudioTrack 为 started，AudioFlinger 48 kHz 轨道未静音且帧位置前进。没有录音或主观听感结论。关闭后窗口列表为空，随后 QEMU 进程全部退出。未测实体输入、长时间帧率或用户存档。

### Spatial Runtime 会话退出与性能复核

同台独立包运行 setsid sleep 180 并让父命令退出，原先收到 STOPPED 后 sleep 被 PID 1 接管，已单独清理。改由 guest-init 在无保护事务的停止和断连阶段用 waitid 确认子进程并回收。相同设备操作复测，停止前可见该进程由会话根接管，停止后仅 Android 进程存在。宿主 scripts/test-guest-init-linux.sh 原 18 项和新增两种脱离进程组的退出用例全部通过。未验证强制终止会话根进程后的恢复。

最终运行时实验包单次对照，Swan B3110 Android 16 增量 20261204022939。systemd 设备枚举 PRoot 26.492 秒、SRT 2.057 秒，自愿上下文切换 542906 和 0。两侧同为 16330 次 chaseat、11183 成功、5147 拒绝，返回 -13。原 udevadm info -e 分别 26.254 和 2.090 秒，均退出 1、无记录。rg 同样返回 258 条，282.52 和 34.29 毫秒，find 300.86 和 22.27 毫秒。11 组静态操作各 2000 次完成，statx 169.08 和 15.94 毫秒，openat 加关闭 221.04 和 27.62 毫秒，getdents64 4.37 和 4.85 毫秒。静态组仍报 sysfs 差异，3715 条 SRT 与直接内核逐项匹配，PRoot 将其中 61 项 EACCES 返回 ENOENT。不同批次频率、热状态与设备数未固定。

### Spatial Runtime 完整桌面与认证

2026-12-13，沿用同一验证包，Debug 应用中心正常安装 Tabby 1.0.238-7、VS Code 1.140.0-9、Impress 26.8.0-3。VS Code 使用本地 testing 合集，其他两项使用 APK 目录。安装阶段 Completed。只在临时账户启用串口插件，单次启动 Tabby 时观测到四个并发 udevadm。待稳定后点击配置按钮，从发送点击到最后一个枚举进程消失约 2.56 秒，含 adb 采样，不是精确帧延迟。实际列表可见，点击 Bash 后出现普通用户提示符。关闭窗口后 Tabby 和 Bash 进程均退出。

VS Code 跳过登录后从菜单打开集成终端，实际窗口有普通账户 Bash 提示符。仍见安装异常提醒，未修改完整性策略。Impress 从模板页、每日提示进入空白编辑区。三者启动命令均先报告 TimedOut，不能当作启动验收，以上结论来自各自窗口的真实 Surface，窗口串行关闭。未向用户环境写入配置。关窗后未遗留截图。

仅临时包采用一次性测试密码和管道，使用原有系统账户格式。普通进程 UID 1000 经 su 认证后子进程 UID 0，原进程仍为 1000，状态检查成功。未记录凭据，未在原应用或 Next 账户中测试。未覆盖真实键盘输入密码。

### Spatial Runtime 共享内存

同台 Debug 首次运行 scripts/tests/proot-seccomp-policy.c，第一条 shmget 触发 194 号 SIGSYS，退出 159。加入会话私有映射后 apps-shmcase 在 SRT 下完成键冲突、大小、IPC_STAT、跨进程读写、只读映射、删除后读与按旧键查询、IPC_PRIVATE。PRoot 对仍有附着的删除段再次按键查找返回 EINVAL，未通过 ENOENT 断言。保留对照差异。

在同一安装上来回覆盖两个后端，以普通账户执行同一 ARM64 过滤程序。两者普通 Linux 预期均为 10/18，全部 18 项 noObject=1。最初 SRT 的 exec 继承用例为退出 159，恢复系统默认信号处置后两组全部 waitStatus 一致。SRT 此项在子程序启动时第 99 号调用已收到外层信号，不代表后续第 194 号调用已执行；额外过滤器下不能直接采用普通环境回退。不能据此声称任意应用过滤器或全部 System V IPC 已兼容。

补测无执行位、会话身份和共享内存。WSL 普通 Linux 通过初版跨进程映射与删除后按键查找测试。增加切换到 UID 1000 后不得读取 root 的 0600 段和不得删除的步骤，SRT 通过，PRoot 首先在非所有者附着处未满足 EACCES 断言。apps-shmcase 将如实报告该差异。未验证进程非正常退出后的附着数和所有控制命令，未实现 System V 消息队列或信号量。

### Spatial Runtime 独立构建

普通 Debug 的 ARM64 运行时包含 guest-init、PRoot 和 PRoot loader。Next 与独立验证包只含 guest-init 和 Spatial Runtime，Gradle 不执行 buildProotNative。已有环境中 Firefox 测试页重开，计算结果正确，VS Code 再次从菜单打开集成终端，仍有安装异常提醒，未新增 SIGSYS 诊断。模板页、Tabby 和融合版证据来自此前同一独立包使用 SRT 的构建，未重复打开。

卸载本次临时环境，在无 PRoot 二进制的独立包从空白状态重新安装 20260815 和 261125，24/24 成功，catalog 末段累计 76102 ms，不含网络。受管切换普通账户及 HTTPS 关联检查成功。16 项归属告警来自 imv，普通账户可读配置和执行文件，stat 返回 1000:1000。旧后端会对 root 的 chown 权限错误强制返回成功。SRT 只将会话普通账户对应的身份转换成真实宿主身份，由内核决定结果。apps-modecase、apps-idcase、apps-processcase、apps-peercase 在两个后端通过。

修正归属映射后再从空白安装，环境步骤 24/24，catalog 累计 78453 ms，不含下载。状态为 SUCCEEDED、READY、RUNNING。会话输出未见原 16 条 Can't set user，也未见 runuser 错误或外部 SIGSYS。通过 runuser 验证普通 UID 1000 和 Firefox 的 HTTPS 关联，普通用户检查 imv 配置可读、两个程序具有执行权限和程序归属 1000:1000，两组退出码均为 0。停止后状态 STOPPED，临时 UID 无残留进程，卸载本次临时初始化包。独立 Next 已覆盖安装，未替用户初始化；原版和 Runtime Lab 保留，各有独立 UID。

同机 Runtime Lab 再测 apps-processcase，四线程屏障后分别通过 posix_spawn 向各自子进程传递不同环境标记，回读对应的单字节、EOF 与退出状态，两个后端均通过，含串行测试合计 SRT 8.27 ms、PRoot 187.12 ms。只测单轮并发，不代表长时间稳定性。

同一构建 dynamic 对照，systemd 解析 16324 次，成功 11183、拒绝 5141、缺失和其他错误均为 0，均返回 -13。PRoot 26.939 秒、报告的主动切换 542610 次，SRT 2.245 秒、主动切换 0 次。apps-udevadm 的 info -e 分别为 26.821 秒与 2.282 秒，均退出 1、权限拒绝、标准输出 0 行。设备条目总数随状态变动，时间只在同轮内比较。未改命令、未跳过无权访问的设备，也未改变应用配置。

独立构建仍处于开发验证阶段。ELF 加载器的段长度、地址溢出和解释器路径边界尚未完成处理。所有测试均使用已知程序，不用于证明任意输入安全。普通版重新构建后核对仍只带原 PRoot 后端，未安装到原版。

### Spatial Runtime 共享段回收

2026-12-13 同一 Android 16 B3110 真机，独立 Debug Runtime Lab 的 apps-shmcase 通过。标记 IPC_RMID 后原键查找得到 ENOENT，原编号仍能查询 SHM_DEST 和再次附着，同一键可创建不同编号。子进程先分离继承映射，再独立附着，计数从 1 到 2，写入对父进程可见。子进程退出或 exec 后计数回到 1。父进程先分离，子进程仍能读取继承页。子进程退出后原编号查询得到 EINVAL。apps-peercase 在两侧通过。PRoot 在禁止非所有者读取 0600 段的断言已失败，未跑到后续步骤，整组对照未通过。

同一打开文件描述在 fork 后持有同一把锁。两个进程同时持有继承映射时计数仍为 1，无法准确表示同时持有的进程数。异常退出后的标记段文件由下一次编号查询、槽位复用或会话清理回收。没有验证任意 munmap、信号中断或所有 IPC 控制操作。完成 Next Debug 构建、模块边界检查和独立覆盖安装。未启动 Next 用户环境，未覆盖原版，未执行 Release。

### Spatial Runtime 受限打开

2026-12-13，同一 B3110 Android 16 普通 Debug UID，Runtime Lab 的 apps-resolvecase 使用受控目录文件和相对、绝对链接。最初第一次 openat2 即退出 159，external SIGSYS nr=0437 data=00000。相同 C 用例在 WSL 普通 Linux 的原生分支通过 12 项，包括 BENEATH、IN_ROOT、NO_SYMLINKS、NO_MAGICLINKS 和末段 O_PATH。两端结果分列。

在沿用宿主策略、没有额外过滤器或应用信号处理器时，SRT 对此宿主陷阱返回 ENOSYS。修复后 Android 分支逐项要求 12 个 ENOSYS，注册处理器后另一次调用收到 SIGSYS，退出 0。apps-pathcase 与 apps-signalcase 在两个后端通过。未撤销任何 resolve 限制或改用 openat。额外过滤器仍走原有信号链，本轮未单独验证额外策略的组合。目录描述符锚定和保留中间链接的实现没有原生支持该调用的 Android 设备证据，跨客户挂载和竞态仍待验。原版 PRoot 的不同结果见[早期设备枚举](../tracing/batch.md#设备枚举的-openat2-调用条件与目录改名)。

### Rust SRT 真机复核

2026-12-30，Swan B3110，PICO OS 6.4.0、Android 16 API 36，增量 20261221031107。按[运行时实施计划](../../plans/runtime/LINUX-RUNTIME-PLAN.md)构建 Debug 1.3.0（versionCode 6）和独立 Runtime Lab 1。两包内的 SRT 均为静态 AArch64 可执行文件，四个 `PT_LOAD` 段逐字节相同，段对齐 64 KiB；加载段外有差异。主包安装后从设备读取的 SRT 与主 APK 内文件完全一致。

使用 `pico-cli` 在独立 UID 下逐项运行 `Compare` 的 `apps-` 用例，核对每项输出和最终完成码。进程与信号组的 `processcase`、`signalcase`、`terminal`、`socketcase`、`watchcase` 通过。文件与身份组的 `pathcase`、`resolvecase`、`idcase`、`threadid`、`modecase`、`linkcase`、`linkrecovery` 最终通过。`openat2` 验证的是宿主受限时的 ENOSYS 和信号传递，不是原生支持。硬链接创建、旧表示读回及后续操作通过；12 处中断均观察到写入进程退出 137、恢复进程退出 0。会话通信组的 `peercase`、`msgcase`、`semcase`、`shmcase` 通过。

首次 `idcase` 在子进程 `fstat` 处失败。实验文件为没有属主属性的普通文件，测试仍按查看者断言属主，与[私有文件的固定归属](../../design/platform/runtime/identity.md)不符。改用明确赋给 1000:1000 的样本交叉核对父子进程、路径、描述符和 `statx`，同时检查旧系统文件保持 0:0。线程用例分别检查普通文件固定归属、符号链接随保存身份映射。只重建了这两个用例的输入，前后实验包的 SRT 字节一致。

主包先确认合成器为空、登记 Linux 窗口为 0，经应用停止流程收到 STOPPED 后保留数据升级，Android UID 不变。后台直接启动调试服务被系统拒绝；从应用正常入口进入后，原有 20260815 环境达到 READY、会话 RUNNING，观察到一个 SRT 会话入口。通过 Debug `RUN_CMD` 以普通账户执行 Bash，检查 UID/GID 1000、HOME 归属、系统文件归 root、子进程及管道结果。收到成功回执后删除本次临时文件，复核零 Linux 窗口、STOPPED 和进程退出。

实验包已卸载，含保留数据的包清单中该产品只剩 Debug 和原 Release。未写入系统设置，唤醒后设备自动息屏，前后读取的 PICO 息屏策略均为 10 秒。未验证图形应用、交互认证、长时间运行或 Release，不据此推断性能变化。

### Rust SRT 历史故障复查

2026-12-30，同一 Swan B3110，PICO OS 6.4.0（20261221031107）、Android 16 API 36、arm64。普通 Debug 1.3.0（6）和独立 Runtime Lab Debug（1）。按[派生与加载规则](../../design/platform/runtime/execution.md#子进程与加载器)和[线程身份](../../design/platform/runtime/lifetime.md#线程身份)复查。下表列的是触发旧故障的操作，不是对整款应用的验收。

使用 `pico-cli shell --device "$DEVICE" -- am instrument -w -r -e suite "$SUITE" com.zkwz.spatialstudio.runtimelab/.Compare`，一次一个用例。`SUITE` 取上节 16 个 `apps-` 名称或下节的 `static`、`dynamic`。核对用例输出、`completed` 与 `INSTRUMENTATION_CODE: -1`，不仅看命令退出码。实验包只使用自己的空白文件树，不需要用户账户或窗口。

| 历史问题与复发条件 | 本轮检查和实测结果 |
| --- | --- |
| [Chromium 小栈](../browsers/chromium-2.md#chromium-启动时路径解析栈溢出)、共享地址空间的派生子进程重置信号 | `signalcase` 的小栈文件访问、处理器位置与返回信号掩码通过。`processcase` 在子进程同时重置信号和身份，父进程保留原 SIGSYS 处理器与 `SA_ONSTACK`，实际发送的信号到达父处理器。 |
| 迁移时发现 `clone3` 在内核拒绝短记录前可能越过记录读取子栈；原派生栈也装不下任意大小的参数表 | 8 字节记录紧邻不可访问页，零标志和 `CLONE_VM \| CLONE_VFORK` 都得到 `EINVAL`。`fork` 加 `execve`、`posix_spawn` 各重执行 33,000 个参数，全部逐项核对。单项超长返回 `E2BIG`。成功和拒绝两条路径结束后，父进程 `/proc/self/statm` 的总页数均回到调用前值。 |
| [Codex 静态程序头](../development/chatgpt.md#codex-静态-elf-程序头地址对照)、[Bun 内嵌资源](../development/arm-native.md#oh-my-pi) | 私有副本去掉 `PT_PHDR` 后启动固定地址 ELF，按首段核对 `AT_PHDR` 和表长。另一动态程序检查 BSS 初值，修改 64 KiB 已初始化数据后执行 `MADV_DONTNEED`，首尾字节均从映像恢复。 |
| [微信软链接入口](../communication/wechat.md#微信启动时找不到同目录动态库)、[WPS 数字 PID 链接](../office/wps.md#wps-启动无窗口)、AppImage 路径被替换 | `argv[0]` 和 `AT_EXECFN` 保留别名，两个 `/proc` 入口在本进程和 fork 后均返回实际文件，短缓冲区不多写。用带 Type 2 标志的测试 ELF 关闭标准输入、替换同名文件，打开 `/proc/self/exe` 仍读到原 inode，下一次执行不再保留固定描述符。这不是完整 AppImage 解包测试。 |
| [嵌套挂载及跨挂载改名](filesystem.md#spatial-runtime-跨挂载名称操作)、[首次转换与阻塞管道](filesystem.md#spatial-runtime-硬链接并发)、Qt 无名文件提交 | `/dev/shm` 经目录句柄和绝对路径一致，跨挂载返回 `EXDEV` 并保留源。旧链接表示、管道打开期间改名及传输、12 处写端 137 后的恢复和清理均通过。可发布的 `O_TMPFILE` 得到 `EOPNOTSUPP`，显式禁止发布时得到无名文件。未重跑并发压力循环。 |
| [sudo 旧目录](sudo.md#sudo-旧时间戳目录与终端缓存)、只读文件归属、终端属主和[线程身份](filesystem.md#spatial-runtime-线程身份) | 无属性的 `/run/sudo/ts` 为 0:0，`/run/user/1000` 为 1000:1000，近似前缀不误命中。`/tmp` 新建 0444 文件保留模式和 0:0；普通账户写入及更改系统文件模式被拒。伪终端路径、描述符与子进程所见一致，分线程改组、继承、`POSIX_SPAWN_RESETIDS` 和父身份保持通过。 |
| [扩展校验器](../development/extensions.md#next-扩展校验器启动失败)、[Wine 探测](../games/wine.md)、额外过滤器 | 该固件的 `get_mempolicy`、`futex_waitv` 与 ARM64 空号 374 得到 `ENOSYS`。受限打开仍保留应用处理器的信号；消息队列用例叠加过滤后仍收到 SIGSYS，未创建对象。没有放开 Android 权限。 |
| [会话通信及标准流](filesystem.md#spatial-runtime-标准流与会话回收) | 关闭标准流再执行及重开身份表不占标准流；队列满时连续复制不消费消息，正常接收后写者继续。两个信号量的退出撤销、共享段多次附着及空槽复用、删除后再次附着和最终失效均通过。 |

优化后的双表中间构建通过全部 16 项。发现派生现场索引额外预留 32 MiB 虚拟地址，合并到已有线程表后，最后一个加载段的内存长度由 67,479,841 字节降为 33,925,409 字节，文件部分均为 428 字节。减少的是地址预留，不是实测 RSS。单表最终构建复测受影响的 `processcase`、`threadid`、`signalcase`、`idcase`、`peercase`、`terminal`、`msgcase`、`semcase`、`shmcase`、`socketcase`、`linkcase`，11 项均通过。未改动的 5 项沿用上一构建的记录。

`8d56ec476e88` 对应交付源码。SBK Debug、模块边界、SRT 格式、Linux AppImage 两项通过。Gradle 曾在 Rust 路径源码改变后沿用文件管理测试的旧结果；登记宿主夹具的实际输入后，`FileRepositoryTest` 重新运行 14 项，通过且无跳过。SRT 静态 AArch64，主包与实验包的四个加载段一致，均按 64 KiB 对齐。设备上主包的 SRT 与主 APK 一致（SHA-256 前缀 `3fadcb1238724b78`）。

卸载独立实验包后，保留数据更新普通 Debug，UID 不变。从正常入口进入既有环境，得到 `SUCCEEDED`、`READY`、`RUNNING`，一个 SRT 会话入口。普通账户检查 UID/GID、HOME 与系统文件归属、实际执行路径和 Bash 子进程管道，收到 `OK`。前后均无 Linux 窗口。正常关停得到 `STOPPED` 后退出宿主；自建回执、实验入口和相关安装临时包均无遗留。含已卸载但保留数据的包清单中该产品只剩 Debug（6）与原 Release（5）。未修改系统设置，PICO 策略前后均为 10 秒，设备自动息屏。

仍未验证真实应用画面与登录、sudo 交互认证、[Pacman 受限下载](sudo.md#pacman-的受限下载)、Wine 图形、旧版回退、所有无效地址或 ELF、线程号快速复用、任意异步嵌套、掉电和磁盘写满。指定中断不等于随机故障；一次映射页数对照也不能证明长期无泄漏。未执行长稳或 Release。

### Rust SRT 路径性能对照

同机同一实验包 UID，初版 Rust `1a61a4bdba32` 与上述单表交付版，非 C 与 Rust 对比。每版按 [static 负载](../../../SpatialStudio/runtime-lab/src/main/c/workload.c)采样 5 次，每次先直接内核扫描，再执行 SRT 固定操作与扫描。下表为各版 5 次的批量中位耗时（毫秒）；前 11 项每次各 2,000 次，全部满足预期，末两项为一次扫描。中间双表版另测 5 次，不与交付版混算。未锁频或清缓存。

| 操作 | 初版 Rust | 交付版 Rust | 耗时变化 |
| --- | ---: | ---: | ---: |
| `pread64` | 1.072 | 1.027 | -4.24% |
| `statx` | 16.302 | 14.462 | -11.29% |
| `statx-empty` | 10.659 | 10.748 | +0.84% |
| `fstatat` | 19.804 | 17.958 | -9.32% |
| `nofollow` | 14.106 | 14.421 | +2.24% |
| `readlinkat` | 13.901 | 14.190 | +2.08% |
| `missing` | 15.383 | 13.489 | -12.31% |
| `notdir` | 9.873 | 9.919 | +0.46% |
| `openat-close` | 21.836 | 19.743 | -9.58% |
| `getdents64` | 3.748 | 3.610 | -3.68% |
| `root-dirfd` | 10.739 | 10.725 | -0.13% |
| SRT 扫描 sysfs | 59.967 | 51.172 | -14.67% |
| 内核直调扫描 sysfs | 33.718 | 34.117 | +1.18% |

每次在内存按路径比对结果，3,703 项均一致：成功 3,638，拒绝 65，缺失和其他错误均为 0，另有 16 个目录无法枚举。初版直调首样为 146.767 毫秒，保留在中位数计算中。SRT 扫描范围由 59.587 至 60.247 毫秒变为 50.078 至 54.362 毫秒；`nofollow` 和 `readlinkat` 中位耗时略升，前后样本范围有重叠。结果只反映这些操作，不代表整机、帧率或应用启动加速。

交付版另跑一次 [dynamic 设备枚举](../../../SpatialStudio/runtime-lab/src/main/c/enumerate.c)，发行版 `libsystemd-shared` 261.2-1 的 `chaseat` 共 16,317 次，成功 11,180、`EACCES` 5,137、缺失和其他错误各 0。枚举返回 -13，用时 1.944 秒，不含启动；实验进程退出 0 只表示执行和计数完成，设备访问仍受限。未用旧固件的[历史数据](comparison.md#动态-linux-用例)推算提速。

---

[前篇：独立运行时与桌面应用对照](comparison.md) · [后篇：硬链接、并发、信号与退出](filesystem.md)
