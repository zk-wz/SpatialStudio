# 设备枚举与串口探测

[路径查询与运行时对照](README.md)

## 设备枚举调用数量来源

2026-10-27，用户要求先解释为何新建标签涉及约54万次追踪，继续保持官方Tabby1.0.238-1及最终正常Debug不变。需区分三个量：此前542283次恢复/停点来自独立原命令的一轮目标进程，不是直接测得一次按钮的总量；应用静态调用链、独立命令调用来源与真实单击创建的扫描次数分别取证，不将前两者替代第三者。

核对原官方payload摘要后，只读确认顶部加号的ButtonProvider.click调用TerminalService.openTab()，未传profile时getDefaultProfile()先等待ProfilesService.getProfiles()；其默认includeBuiltin=true，通过Promise.all等待所有启用的provider。串口provider等待SerialService.listPorts()，bindings-cpp11.0.3的linuxList执行原命令udevadm info -e，随后在输出解析中筛选串口；getProfiles本身没有请求合并或结果缓存。该流程解释新建默认终端为何带入全设备查询，但静态代码不能证明当前实体点击仅执行一次处理器，也不能推断每次设置操作都会触发扫描。应用包、配置、依赖和交互保持原样。

官方[systemd v262枚举实现](https://github.com/systemd/systemd/blob/v262/src/libsystemd/sd-device/device-enumerator.c)扫描/sys/bus与/sys/class，创建设备并补充父设备；[sd-device实现](https://github.com/systemd/systemd/blob/v262/src/libsystemd/sd-device/sd-device.c)为设备路径、父对象及uevent属性进行路径核实；[chase实现](https://github.com/systemd/systemd/blob/v262/src/basic/chase.c)在需要返回规范路径时逐段打开O_PATH FD、调用statx并处理链接/父目录，多个设备会重复走共同祖先。[xstatx_full实现](https://github.com/systemd/systemd/blob/v262/src/basic/stat-util.c)一次调用statx，失败即返回负错误，没有在此处进行超时重试。上述资料通过官方固定tag下载到项目tmp核对；浏览工具缓存失败未作内容证据。

在现有单会话、普通Guest下进行两次独立只读诊断，无新GUI、APK覆盖或产品代码修改。第一轮仅给独立udevadm子命令设置自有计数库，statx透传原参数/结果/errno；FD目标只在内存分类与哈希计数，不保存路径、枚举正文或输入。125155次statx全部为空路径FD查询，mask均20745，约11211个不同目标、4207个目标被重复访问，最大单目标20020次；其中/sys为20020次、/为16315次、/sys/devices为16310次。全部调用来自已安装libsystemd-shared-262-1.so的xstatx_full。与前样本125125次的微小差异不据此判断回归，设备树可能动态变化；5065次EACCES及原343条错误分类保留。为获取分类额外逐次读取FD链接，35.668秒含显著探针成本，不能作为产品耗时或提速对照。

第二轮只采样每128次statx的调用栈，不读取FD链接；共125155次调用、978个样本。设备初始路径解析383个、父设备查找281个、uevent/子系统读取313个、配置路径1个，均经过chaseat→xstatx_full。此轮22.573秒、退出1、相同343条错误；抽样不是精确分项总数。结合前轮PRoot停点，openat入口125656、statx入口/出口250250、close入口125561共501467次，占542283次约92.47%，其余主要为faccessat与readlinkat。数量主要由设备枚举的逐段路径解析及共同祖先重复访问产生，目前没有证据将它归因于PRoot异常重放循环或固定超时重试。

真实单击关联的初版进程观察无效：目标Android的ps把不可读命令行回退为带方括号的进程名，旧逻辑仅匹配udevadm而漏掉[udevadm]；不得将旧结果当作没有查询。用户在旧窗口结束后回复已新建，未取得这次单击对应的扫描次数。现已归一化名称并与6个Tabby进程的/proc/comm校准，再启动一个已知独立udevadm诊断子进程、3秒后只结束该自有子进程，采样成功捕获相同PID、info/-e参数和无Tabby的父链。修正观察仅记录数字PID、祖先角色、已知参数及调度计数，等待实体单击；已知诊断PID必须从按钮计数排除。独立诊断结束后清理专有缓存，不向正常Tabby注入库。后续仍须确认一次实体操作创建几轮查询，保留应用原字节，再决定公共运行时修复；本轮只定位调用数量来源，不将当前约20秒卡顿或P6-026/I05标为解决。Android Release、串口权限及完整图形审核不在范围内，详细计数与工具仅留在忽略目录tmp/tabby-enumeration-origin。

## 串口发现功能取舍与适配可行性

2026-10-27，用户进一步要求评估重查询的用途、修改应用包或SpatialStudio按应用跳过是否可行。本轮范围是方案分析，没有更改应用包、用户配置、系统库或运行时过滤，既有卡顿仍开放；此前禁止擅改应用的约束不据此扩展为已批准任一功能损失。

固定官方[串口provider](https://github.com/Eugeny/tabby/blob/v1.0.238/tabby-serial/src/profiles.ts)的getBuiltinProfiles把listPorts结果转换为自动发现的串口连接卡片；串口配置页和未指定端口的串口连接亦可调用listPorts。本地终端和SSH不消费这些硬件枚举结果，默认配置获取却通过所有启用provider间接等待它。禁用这项发现不会消除PRoot固有成本，而是让普通终端/SSH路径不再发起不相关扫描；即时响应仍须实际按钮测量，不从微基准推算承诺。

原版[插件管理组件](https://github.com/Eugeny/tabby/blob/v1.0.238/tabby-plugin-manager/src/components/pluginsSettingsTab.component.ts)提供disablePlugin，将plugin.name加入pluginBlacklist、保存并要求重启；FORCE_ENABLE只含核心、设置、Electron/Web及插件管理器，不含tabby-serial。插件解析将tabby-前缀剥离，serial是对应标识；core.enabledServices依同一黑名单排除provider。因而无需串口时可通过原版设置→插件禁用serial，保留本地终端与SSH模块，代价是Tabby串口连接功能不可用；此结论来自已校验官方payload与固定tag代码，尚未在用户配置中应用或完成此项按钮复验。

需要保留串口时，应用侧可评估两类补丁：一是把扫描移到明确进入串口选择/刷新时，普通新建终端及通用配置列表不等待硬件枚举，明确调整自动发现卡片出现的时机；二是让串口发现只查询tty子系统，保留真实udev和原解析器，并验证其接受的端口类别、属性、热插拔和权限结果。[udevadm官方语义](https://www.freedesktop.org/software/systemd/man/latest/udevadm.html)支持export-db的subsystem-match；此前目标设备独立tty限定命令约0.619秒属于可行性证据，不代表当前原包已修复或实体串口可用。只优化本地getDefaultProfile仍不能解决通用配置选择器等待，不能作为两处原故障的完整方案。

SpatialStudio层面可以设计显式、可撤销且按稳定应用/版本身份匹配的兼容配置，通过应用已有开关禁用不需要的串口功能；当前尚无该项产品配置。直接按进程名截断statx或全设备查询无法识别应用的功能意图，会影响同进程其它文件操作或其终端中用户手动发起的同名命令；拒绝执行仍需明确功能状态和真实错误，不能伪造成功或设备列表。应用层配置能表达串口功能取舍，比系统调用层猜测更精确；本轮未增加特判、默认禁用或应用修订，后续取舍须对应本地/SSH与串口的独立实际验证。

## Tabby 设备枚举与公共路径解析

2026-12-13，Swan Android 16 增量 20261204022939，SpatialStudio Debug，Tabby 1.0.238-7，systemd 262.1-1。用户反馈新建终端及配置和连接慢，关闭标签和打开设置快。两个慢入口均等待 getProfiles 的全部提供器，串口插件通过 @serialport/bindings-cpp 执行 udevadm info -e。现有窗口的渲染进程下最多同时观察到四个 udevadm，单个存活超过 73 秒，不代表一次点击启动四个。安装默认策略标记存在，当前未匹配到普通缩进列表形式的 serial 项，不能据此推断用户操作或配置历史。未重写配置。

单会话普通 Guest UID 1000，Debug 结构化命令启动无窗口诊断，串行各一次，输出仅统计字节及错误类别。udevadm info -e 耗时 23.373 秒，子进程 CPU 6.563 秒，退出 1，标准输出 0 字节，标准错误一次权限拒绝。追加 --subsystem-match=tty 后 0.762 秒，退出 0，输出 12386 字节。限定子系统改变查询范围，不能替换公共全量查询。按 [systemd 262.1 枚举代码](https://github.com/systemd/systemd/blob/v262.1/src/libsystemd/sd-device/device-enumerator.c) 和 [导出入口](https://github.com/systemd/systemd/blob/v262.1/src/udev/udevadm-info.c)，扫描设备及父节点时部分错误会保留并继续枚举，扫描失败后不进入导出。权限拒绝本身不能区分 DAC 和 SELinux。

同一静态 ARM64 程序分别经 Android run-as 及当前 PRoot，在 /sys 目录 FD 上逐项执行一万次。打开 class 再关闭分别 18.541 / 1186.011 毫秒，仅对 /sys FD 调用 statx 空路径分别 3.592 / 2279.591 毫秒，打开 class、statx、关闭分别 19.476 / 2534.116 毫秒，均零失败。不同阶段使用不同 FD，频率与负载未锁定，不能按差值相加或外推单按钮耗时。结合此前约 54 万停点记录，公共路径逐段访问代价值得优化。

[sd-device](https://github.com/systemd/systemd/blob/v262.1/src/libsystemd/sd-device/sd-device.c) 要求同时返回规范路径与 FD，[chase](https://github.com/systemd/systemd/blob/v262.1/src/basic/chase.c) 的无路径输出快捷分支不适用。在 Guest 直接调用已装 libsystemd-shared 的 chase，与整路径 O_PATH 打开再读 /proc/self/fd 对照。分别从可列举的 /sys/class、/sys/bus 下按排序等间距各取 256 项，前者 527.5 / 39.6 毫秒，后者 667.5 / 50.6 毫秒。合计 16 项不同，原有 17 个 EACCES 变成 1 个 EACCES、7 个 ENOENT 和 9 个新增路径解析成功。仅表示路径解析差异，未读取设备数据。放弃直接替换，不能宣称完整查询有同等提速。后续优先研究单次枚举内复用公共父目录 FD，保留逐段访问、绑定边界、热拔插与错误语义，先对照全量结果再考虑集成。

设备私有临时目录、脚本、二进制与结果已清理。未改系统配置、运行库、APK 或 Tabby，未执行按钮修复复验、硬件串口或 Release 验收。

## PRoot 目录属性查询与 Tabby 复验

2026-12-13，Swan Android 16 增量 20261204022939，Debug，单 PRoot，Guest UID 1000，Tabby 1.0.238-7、systemd 262.1-1。针对[设备枚举与公共路径解析](#tabby-设备枚举与公共路径解析)的两次进出追踪，先在独立 run-as 最小追踪进程中对每次 statx 出口最多轮询 4 次或 12 次。各 9000 次只命中 319 和 278 次，同轮前后阻塞基线的耗时也有波动，不引入轮询。此对照不代表前台应用的实际调度。

按 [Linux statx 语义](https://man7.org/linux/man-pages/man2/statx.2.html) 保留真实内核返回及实际字段掩码。0016 把追踪器的真实 UID 读取移到 fake_id0 配置初始化，延续既有两个字段的宿主比较规则，子进程仍独立更新虚拟保存身份；原生成功直接读取完整结果，仅兼容模拟清零合成结构，无链接计数字段时无需为 link2symlink 读取路径。未取消入口或出口追踪。主机 test-proot-seccomp-linux.sh 的 statx 专项原生 16、加速 18、纯 ptrace 16、外部 SIGSYS 兼容 15 项均通过，包括加速和纯 ptrace 下 fork 子进程切换保存 UID/GID 后父进程身份不变。Debug 组装、模块边界和同签保留数据安装通过。

在旧版已有会话和新版新启动会话各以相同静态 ARM64 程序串行运行一轮，每项 4500 次，目录打开、空路径 statx 和关闭组合 0.7704 → 0.5888 秒，同目录 FD 查询 0.4122 → 0.2495 秒；受限路径打开 0.4246 → 0.3160 秒，两版均为 4500 次 EACCES。独立全量 udevadm info -e 为 28.1115 → 24.3913 秒，均退出 1、零字节输出、一次权限拒绝。限定 tty 为 0.6444 → 0.7440 秒，均退出 0、12386 字节。前后会话并发负载及 CPU 频率未锁定，旧版另一次为 23.373 秒，不能据此认定补丁稳定提速。

新版本额外实验只在独立普通用户进程调用 [systemd 262.1 chase 和 chaseat](https://github.com/systemd/systemd/blob/v262.1/src/basic/chase.c)。分别从可枚举的 class 与 bus 排序等距取 512 项，同一父目录连续项目复用一次父 FD，从父目录逐段解析剩余部分，再拼合规范路径。class 1.1373 → 1.0278 秒，483 项路径相同，29 项均拒绝；bus 1.4196 → 1.1037 秒，508 项路径相同，4 项均拒绝。仅为路径与错误码对照，未覆盖设备热插拔、并发改名、绑定变化和全量属性导出，未部署至系统库。

应用中心正常打开一个 Tabby，命令返回 TimedOut 后实际 1172×888 画面及工具栏可见于抓帧。启动同时出现三个 udevadm，全部结束后通过 Debug 对该窗口的配置和连接按钮单击一次，新增一个 Tabby 子进程 udevadm，末次观察存活 24 秒。点击时 visibility=0，后续 visibility=1 时抓帧见遮罩和面板，不能作为精确前台延迟。原故障仍在，新建终端未再另点。未改 Tabby、串口设置、系统库或权限，未进行 Release 验收。独立诊断文件、结果、截图与设备临时目录清理，保留已安装的 Debug 和 Tabby 窗口。

## 全量设备导出的首次失败与剩余扫描

2026-12-13，Swan Android 16 增量 20261204022939，Debug 单会话，systemd 262.1-1。确认现有 Tabby 的 pluginBlacklist 为空，历史一次性标记存在，保持用户当前串口插件状态。普通 Guest 单次执行 udevadm --debug info -e，60 秒上限，丢弃标准输出，仅按错误类别统计，不保留设备属性或路径。首个目录打开权限错误出现在 0.031 秒，0.095 秒出现目标解析拒绝，2.018 秒出现 uevent 拒绝，8.103 秒出现扫描失败，最终 22.241 秒退出 1。合计 16 条目录拒绝、76 条目标解析拒绝、248 条 uevent 拒绝、3 条汇总，条数不等于独立设备数。

[systemd v262.1 的 enumerator_scan_dir_and_add_devices 与 enumerator_scan_dir](https://github.com/systemd/systemd/blob/v262.1/src/libsystemd/sd-device/device-enumerator.c#L701-L809) 忽略打开时已消失的目录，保留其余打开错误并继续处理同级项。无过滤全量扫描随后继续另一棵树，后续成功不清除已有失败。[export_devices](https://github.com/systemd/systemd/blob/v262.1/src/udev/udevadm-info.c#L586-L617) 仅当扫描成功才开始打印记录。当前设备上首个不可忽略的目录打开错误已决定全量导出不能成功，后续耗时不能解释为串口连接超时。此判断不适用于带过滤条件、单设备或其它输出模式。

## Tabby 全量导出命令入口对照

2026-12-13，Swan Android 16 增量 20261204022939，Debug 同签覆盖安装，Guest UID 1000，systemd 262.1-1，Tabby 1.0.238-7。经用户允许只提前返回原权限失败，保留插件设置，曾在默认路径做命令入口对照（现已撤回）。默认 PATH 的 /usr/local/bin/udevadm 由 guest-init 分派，仅匹配 info -e 和 info --export-db，先打开原版必经的子系统目录，遇到 EACCES 由入口直接报告权限失败。该改动属于命令级适配，不改变 systemd 设备库、PRoot 调度或直接访问 sysfs 的应用。

guest-init 21 项、HostApplicationsTest 4 项、Debug 组装及模块边界通过。相同会话 LC_ALL=C 先运行默认入口再运行 /usr/bin/udevadm，info -e 耗时 0.0052 / 22.4168 秒，均退出 1、标准输出为空、标准错误相同；追加 --subsystem-match=tty 为 0.6715 / 0.7219 秒，均退出 0、输出 12386 字节、标准输出和错误分别一致。未逐一核对其它语言、发行版升级、权限动态变化或所有参数形式。缺少必经目录拒绝时仍调用原版。

应用中心正常打开一个 Tabby，命令返回 TimedOut，实际窗口 1172×888 已出图。初始不可见画面工具栏尚未更新，首次坐标落到已展开标签，不计作按钮验证。恢复同一窗口后按更新坐标点击配置和连接，4.57 秒内含调试请求、重新聚焦和抓帧见面板及遮罩；点空白收起后单击新建，4.60 秒内同样流程见第二个标签和第二个 bash，未观察到持续枚举。visibility 在 0 和 2 间变化，不能将上述上界视作前台精确交互延时。未验证硬件串口实物、完整 SSH 连接和 Release。设备临时脚本、结果及截图已移除，保留 Debug 窗口。用户对命令特定适配提出异议，独立的公共层性能问题仍开放。

## 设备枚举最小复现

2026-12-13，Swan Android 16 增量 20261204022939，Debug，PRoot 0016，Guest UID 1000，systemd 262.1-1。撤回临时命令分派、供给链接及对应测试，删除真机上本轮创建且仍指向 /sbin/guest-init 的 /usr/local/bin/udevadm，保留原有 /usr/bin/udevadm 及串口设置。Debug 组装、模块边界和保留数据覆盖安装通过。重启后确认未重建入口，未启动 Tabby 或开新 Linux 窗口。此前的 5.2 毫秒是提前返回权限失败的时间，不作为设备扫描成绩。

在已运行的 Debug Linux 会话内，通过 adb 包装器和结构化普通用户启动入口串行运行 Tabby 串口依赖的发行版命令和两组对照，每项 90 秒。两组对照分别为 library 和 sysfs。前者通过 ldd 选择发行版命令实际依赖的私有库，再调用与 export_devices 相同的创建、允许未初始化设备和扫描函数，版本变化可能影响私有符号。后者对 bus 和 class 目录项独立打开 O_PATH 并 fstat，别名分别计数，不展开父设备或读取完整属性。该对照工作量不同，不可替换原始查询。脚本不打印设备属性或设备列表。

| 单轮项目 | 墙钟秒 | 进程 CPU 秒 | 主动上下文切换 | 实际结果 |
|---|---:|---:|---:|---|
| 原始 udevadm info -e | 23.604 | 7.104 | 543056 | 实际 /usr/bin/udevadm，退出 1，标准输出为空，权限拒绝 |
| systemd 直接调用 | 23.072 | 7.268 | 542803 | 返回 -13 EACCES，无可用设备总数 |
| sysfs 独立访问 | 0.806 | 0.237 | 15352 | 尝试 3714 项，成功 3638 项，61 项消失、15 项拒绝，另 16 个目录拒绝 |

首次调试时 Python 的 ctypes 不接受字节串库名，改用文本路径后独立调用成功复现。表中为最终 APK 完整一轮。CPU 和主动上下文切换来自 getrusage，命令取子进程，另两项取探针自身，不含 PRoot 追踪器，不能把切换数等同于追踪停点数。没有 Tabby、图形界面和串口筛选也有同量级耗时。下一次优化按相近前台负载和设备拓扑同时对照原命令、实际设备库和目录查询，核对输出、拒绝和访问数量，排除提前失败、少扫或缓存旧结果，再由原按钮确认实际体验。当前仅完成基线，设备枚举性能问题仍在。设备临时文件已清理。未验证实物串口或 Release。

---

[后篇：PRoot 路径、属性与追踪停点（1）](stat.md)
