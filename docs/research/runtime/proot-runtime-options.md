# SpatialStudio Linux 运行时性能路线评估

[运行时与平台兼容](README.md)

本文保留设备 PRoot 方案的选型依据与对照数据。当前产品、构建和验收范围见[Spatial Runtime](../../design/platform/runtime/identity.md#产品路线)。

2026-12-13，静态调研。对象为 PICO Swan、Android 16、arm64、targetSdk 36、普通应用 UID、单 PRoot 会话与 Smithay。本文区分既有真机证据、公开项目自测和移植推断。本轮没有运行第三方程序、更新子模块、改 APK 或复测应用。

## 切换前的候选方案

优先在已锁定的 Termux PRoot v5.1.107.90 和项目 0001～0018 基础上，分别验证上游按需追踪和减少事件查询的改动。首个与设备枚举直接有关的候选是把管道兼容处理移到创建时，并处理描述符复用，让普通 close 不再要求一次额外停顿。保留当前兼容行为是上线前提。现有证据不足以支持整版切换、重写运行时或替换 systemd。

### 收益如何估算

[真机停点分类](../../evidence/tracing/enumeration.md#tabby-设备枚举与公共路径解析)的一轮记录中，542283 个停点包括 125561 次 close 入口，占 23.2%。这是可能触及的停点占比。另一次[分段计时](../../evidence/tracing/batch.md#systemd-全量设备枚举分段计时)记录到 125697 次 close 累计 4.573 秒，包含调用本身和调度时间。两轮不能拼成一个性能预测。真实 close 仍要执行，管道创建会新增处理，其他原因也可能要求停顿。即使该部分明显改善，仍剩逐级打开及 statx 的主体成本。

[本地进程内对照](../../evidence/tracing/syscall.md#进程内路径转换与-proot-追踪对照)曾转换 100403 次打开，主动切换仅从 543702 变到 543701。[通知实验](../../evidence/tracing/syscall.md#系统调用通知与追踪往返)显示 Guest 内的通知处理又引入 ioctl 追踪；同一过滤器链再申请监听器得到 EBUSY。一个组件能接到函数调用，不意味着追踪器能省掉事件。进程内信号处理、动态库包装、用户通知是三种不同机制，不能用其中一种的结果代替另外两种。

## Termux 上游与本地差异

[上游版本比较](https://github.com/termux/proot/compare/v5.1.107.90...v5.1.107.105)显示新版领先 126 次提交。对 .105 原始源码分别用 patch --dry-run --forward --fuzz=0 -p1 试套每个补丁，不累计前序补丁，也未改工作树。0001～0004、0013、0014、0017、0018 能单独套用。0005～0012、0015、0016 要人工核对。后者可能有前序依赖或已有等价上游实现，不能称为十项功能损坏。前者通过仅说明文本匹配。另将以下上游提交分别试套当前已打补丁源码也都有上下文差异，需要按责任移植。

| 优先级 | 上游变化 | 对 SpatialStudio 的实际意义 |
|---|---|---|
| 1 | [管道创建时持有读端](https://github.com/termux/proot/commit/7dd8a4ac0ccb70519000e3f743ce5c30cde4467d) 与 [减少 close 停顿](https://github.com/termux/proot/commit/48c903d54f1842eca0d3c00267b6de92cecdd740) | 两项成组评估。上游报告 Android 15 的 find 停点 9613 → 3706、耗时 804 → 514 毫秒。该设备和负载均不同于本项目。 |
| 2 | [复用过滤表与寄存器信息](https://github.com/termux/proot/commit/4006c630fb98f3255c8908b730233848654b27e5) | 少一次追踪器查询，停点本身仍在。必须保留本地 0005、0008 的应用过滤器处理、信号投递、延迟入口与扩展出口要求。可独立与第一项对照。 |
| 3 | [按参数请求出口处理](https://github.com/termux/proot/commit/9d3649aa71ea2436010b81eb84f5e1b9fee7f52d) | ioctl、资源限制和 uname 可受益。没有覆盖最频繁的目录 statx，不宜据此宣称扫描会大幅改善。 |
| 已有重叠 | [减少 statx 出口重复翻译](https://github.com/termux/proot/commit/0ab53f205e0dfb9356cd5483e03dc86b5113ecab) | 与项目 0009、0016 重叠。保留真实内核错误、字段掩码、目录身份和硬链接行为，不重复计入收益。 |

### close 的行为边界

当前 syscall/enter.c（`upstream/proot/src/syscall/enter.c`） 在 close 时识别管道并清理进程辅助向量文件的描述符记录。上游还要维护路径别名和模拟 Netlink，当前树没有新版的同一套路径记录，0012 已移除模拟 Netlink。不要为复用补丁把它们引回。仅删除 close 追踪会遗漏既有职责。上游在读取辅助向量文件时重新确认描述符归属，避免旧编号复用后改写无关文件。

管道临时引用（`upstream/proot/src/syscall/pipe_shadow.c`）的最长保留时间为一秒，最多 32 个。将起点从关闭挪到创建，长时间持有后才关闭的管道可能失去原来的一段保护时间。需对照创建后立即关闭、超过一秒再关闭、持续并发管道、早退读端、大流量写入及跨线程复用。若现有可用行为改变，第一项不得直接上线。上游现成的 [延迟写入](https://github.com/termux/proot/blob/v5.1.107.105/tests/test-3ac8ef15.sh) 和 [编号复用](https://github.com/termux/proot/blob/v5.1.107.105/tests/test-7ade6778.sh) 测试可以借鉴，仍需覆盖本地身份、信号和权限回归。

## 其他公开路线

| 候选 | 可复用的经验 | 主要差距与决定 |
|---|---|---|
| [neoproot 6.0.5.0](https://github.com/Raymer8639/neoproot/tree/535a07ebde499df8308a063b09568887ea1e6460) | 保留 PRoot，配合进程内文件属性组件和追踪器。作者报告 Termux 上 du 从 33.3 秒降到 14.4 秒。其 [statx 实现](https://github.com/Raymer8639/neoproot/blob/535a07ebde499df8308a063b09568887ea1e6460/stat-shim/shim.c#L733-L802) 在真实目录 FD 与空路径时可进入本地处理。 | 依赖通知回退，原生失败及模拟硬链接可能再交给追踪器。身份来自组件配置，需证明能跟随每个任务的保存身份变化。上游 [close 处理](https://github.com/Raymer8639/neoproot/blob/535a07ebde499df8308a063b09568887ea1e6460/src/syscall/enter.c#L2302-L2323) 仍有描述符记账。仅作设计参照。 |
| [Burrow](https://github.com/RickyTr99/burrow/tree/a41d53cb6e45ae5050e0a3b3e2753b5a413a5cce) | 通过自有 ELF 加载和进程内 SIGSYS 处理覆盖非 libc 调用。[空路径 statx](https://github.com/RickyTr99/burrow/blob/a41d53cb6e45ae5050e0a3b3e2753b5a413a5cce/src/trap.c#L508-L523) 直接使用 FD 后再映射身份。[DroidNux](https://github.com/RickyTr99/droidnux) 已集成该类运行时，有 Android 桌面使用背景。 | 最值得做隔离对照的替代架构。上游在其他设备上的单次陷阱耗时不能外推。模拟 proc、网络、挂载和命名空间行为与本地合同有差异，需复验已有 .l2s、QEMU/Wine、应用过滤器和嵌套信号。上游 [绑定链接](https://github.com/RickyTr99/burrow/issues/1) 与 [嵌套信号](https://github.com/RickyTr99/burrow/issues/5) 仅为风险样本，不据此判定当前版本仍有故障。 |
| [chroot-ng 1.6.0](https://github.com/sylirre/fake-chroot-ng/tree/869c42b705e889a487a9503e219fedfab71f4d88) 与 [Crest-Chroot](https://github.com/Crest-IDE/Crest-Chroot/tree/f73e912a178941e593379f5b1958b45f4547f156) | 独立加载器与进程内处理，面向 ARM64。chroot-ng 有 [Android 15 工具链实测](https://github.com/sylirre/fake-chroot-ng/blob/869c42b705e889a487a9503e219fedfab71f4d88/docs/STATUS.md)，支持指定普通用户和已有模拟硬链接。 | chroot-ng 明确依赖 execmem，且[拒绝应用安装自己的过滤器](https://github.com/sylirre/fake-chroot-ng/blob/869c42b705e889a487a9503e219fedfab71f4d88/src/monitor/dispatch.c#L6773-L6789)，部分网络错误变为空结果。与本地要求冲突。Crest 派生实现需独立核对，不能继承上游验证结论。 |
| [proroot](https://github.com/coderredlab/proroot/tree/c01039ab017448263a4ddbd9221ecb88e737553c) | 提供 Android ARM64 成品。 | 调研版本没有公开实现源码，[分发条款](https://github.com/coderredlab/proroot/blob/c01039ab017448263a4ddbd9221ecb88e737553c/LICENSE)限制修改后再分发，无法作为项目自主维护底座。 |
| [gVisor systrap](https://gvisor.dev/docs/architecture_guide/platforms/) | 展示了用户态内核对系统调用和任务状态的整体管理。 | 涉及独立用户态内核、设备接口及图形共享，不能作为当前路径模块直接移植。 |
| Linux Syscall User Dispatch、UML、AVF | [Linux 6.12 接口](https://github.com/torvalds/linux/blob/v6.12/include/linux/syscall_user_dispatch.h)依赖 GENERIC_ENTRY，[上游 ARM64 配置](https://github.com/torvalds/linux/blob/v6.12/arch/arm64/Kconfig)未选用。UML 需要自己的内核和文件系统安排。 | 未验证 PICO 私有内核是否回移了该接口，不假定可用。UML 超出单 PRoot 范围。[AVF 真机记录](../../evidence/runtime/recovery.md#avf可行性结论)已显示自定义 Arch 镜像启动受限。 |

## 下一次验证的决策顺序

1. 使用相同基础版本、相同设备拓扑与前台负载，独立对照管道及 close 迁移、事件查询优化、原版。分别记录停点、调用方和追踪器 CPU、耗时与错误。先确认管道行为，再判定是否值得组合。没有额外安装监听器或弱化应用保护的前提。
2. 对照[最小复现](../../evidence/tracing/enumeration.md#设备枚举最小复现)的原命令、发行版设备库和独立 sysfs。完整导出原有 EACCES 与零输出不足以证明等价，还要比较成功查询、拒绝分布和实际工作量，并用原始 Tabby 操作复验。普通目录遍历作为第二种负载，排除命令特判。
3. 如上述改动不足，再评估隔离的进程内运行时实验。使用临时可丢弃文件树和普通应用域，先验证加载、动态与静态程序、普通用户、错误和应用过滤器，再考虑现有 Guest 会话与图形集成。保持正式 rootfs、用户 home 和现有应用不受影响。完整替换涉及架构变更，应另行做正式设计与计划。

