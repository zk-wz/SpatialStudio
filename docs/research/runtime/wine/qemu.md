# 已发布 Wine 的 QEMU 接口适配记录

公开版 [Wine 261215](../../../../environment-patches/wine-261215/inputs/runtime-sources.json) 使用 QEMU 11.1.4 的 `x86_64-linux-user`，应用 0001、0009、0010、0011 和 0012。旧源码补丁和制作脚本保存在 Git 历史 `fbfab35`。仅显式指定本地来源的 Debug 使用 [Wine 261229-1](../../../../environment-patches/wine-261229-1/README.md)，该配方使用 FEX，不构建或分发 QEMU。下列结论只适用于记录所列版本。

## GPU 接口与最初验证范围

下列调用号及早期对照基于 QEMU 10.0.13 和 Mesa 26.2.2。原版ioctl表未覆盖KGSL，真机ARM64设备信息读取成功，而相同x86请求返回ENOTTY；补丁仅转发Mesa26.2.2 KGSL实际使用的明确请求及DMA-heap分配、dma-buf CPU同步和sync_file导入/导出。

适用条件为x86-64客体、AArch64小端宿主、LP64与guest_base=0；其它ABI与未知请求沿用原处理。此时顶层和嵌套用户指针地址一致，使用QEMU lock_user校验顶层缓冲，再调用真实内核ioctl，保留权限、返回值和errno，不授权设备访问、不伪造成功、不改namespace、映射或执行保护。非零guest_base不得直接转发，须另做完整结构和指针转换。

命令编号及大小来自锁定Mesa26.2.2的msm_kgsl.h和Linux DMA UAPI。原始QEMU来源为https://download.qemu.org/qemu-10.0.13.tar.xz，141718608字节，SHA-256 4a59b74dac7ead8b162a7c4595dcbbeebe989b90c89cfe6bb4dec5447342f6fa，许可证GPL-2.0；保留上游COPYING与COPYING.LIB。补丁不包含未知ioctl通用透传。

当时要求在目标真机上逐级验证实际设备信息、无效 FD 和参数的错误保留、Vulkan 设备及 GPU 绘制；编译与单个 ioctl 成功不能代表游戏可运行，软件渲染不能算作 GPU 通过。结果见[实际入口与图形](../wine-windows-compatibility.md#实际入口与图形)。

sync_file请求均为固定8字节flags/fd，无嵌套指针。Vulkan导出的真实GPU缓冲原先导出返回ENOTTY，补齐后导出/导入成功且EBADF/EFAULT保留；CPU同步仅保证缓存一致性，不代替GPU完成栅栏，语义见[Linux官方文档](https://docs.kernel.org/driver-api/dma-buf.html)。游戏回闪及性能收益须另做原操作对照。

## x86-64代码中的i386 INT80 TLS与LDT ABI

0009适用于QEMU10.0.13 x86_64-linux-user，不依赖0002～0008诊断补丁。Wine WoW64的64位ntdll通过INT 0x80调用i386的243/set_thread_area，原cpu_loop却经x86-64调用号表分派；同时user_desc.base_addr被声明为64位abi_ulong，与Linux固定16字节结构不符。修订对123/243/244使用已有仿真GDT/LDT实现，其他兼容调用返回ENOSYS，原生64位syscall路径保持，不提供完整32位Linux ELF兼容。

依据为[QEMU10.0.13源代码](https://download.qemu.org/qemu-10.0.13.tar.xz)的linux-user/i386/cpu_loop.c、linux-user/syscall.c，以及[Linux x86用户描述符](https://git.kernel.org/pub/scm/linux/kernel/git/torvalds/linux.git/tree/arch/x86/include/uapi/asm/ldt.h)和[32位系统调用表](https://git.kernel.org/pub/scm/linux/kernel/git/torvalds/linux.git/tree/arch/x86/entry/syscalls/syscall_32.tbl)。不调用宿主TLS/LDT，不要求namespace或额外权限，不按Wine或游戏名称特判，不吞异常或跳过Wine配置。

2026-11-12 目标真机无窗口对照：原运行时对有效低 4 GiB 描述符返回 EFAULT；最终候选通过真实 GDT/LDT FS 读值、TLS set/get、EFAULT/EINVAL/ENOSYS 及原生 64 位 getpid。测试源为 `qemu-int80-compat.c`，制作入口为 `build-qemu.py`（Git `fbfab35`）。二进制仅含 0001 与 0009，-O2、保留断言、无 LTO 和诊断插桩。该原语结果不能独自证明 Wine 配置窗消失，完整应用证据另见[Wine 能力记录](README.md)。

## 同步 x86 信号帧保留真实 trap 编号

0010适用于QEMU10.0.13 linux-user，继续使用0001及0009。TCG cpu_handle_exception将真实异常通过返回值交给linux-user CPU loop并清除exception_index，原signal frame却读取已清除的execution字段；实际CPU异常在对应同步信号的TaskState中保存，创建信号帧时消费，仅在真实CPU异常分支赋值，普通异步/非CPU来源信号不继承。原异步处理、实际信号类型、si_code、error_code及故障地址、guest读写权限、GPU和INT80逻辑保持，不推断未知trap，不吞异常。

依据为锁定源包的accel/tcg/cpu-exec.c、linux-user/i386/cpu_loop.c、linux-user/signal.c和linux-user/i386/signal.c。用户现场诊断重复trap=-1并栈溢出，与[Wine上游讨论](https://list.winehq.org/hyperkitty/list/wine-gitlab%40list.winehq.org/message/CM7KZDEKOIGZBMHKVNWCRMT4DABG3T2W/)机制一致。当时的候选配方见 [Wine 261214-1](../../../../environment-patches/wine-261214-1/README.md)，该诊断未改变当时的正式选择及真机验证状态。

## Linux x86-64兼容模式代码段

0011在x86-64 linux-user GDT中初始化Linux ABI的DPL3平坦32位代码描述符0x23，供WoW64的IRETQ返回使用。段权限、原生64位入口和32位linux-user入口沿用原实现。依据为[Linux段定义](https://github.com/torvalds/linux/blob/master/arch/x86/include/asm/segment.h#L172)和[Wine 11.21段选择](https://github.com/wine-mirror/wine/blob/wine-11.21/dlls/ntdll/unix/signal_x86_64.c#L2609)，当时的本地配方见 [Wine 261214-1](../../../../environment-patches/wine-261214-1/README.md)。

0012使用当前翻译块的CS、SS和段寻址标志，允许Linux x86-64用户态进入兼容模式后采用QEMU既有32位译码。段切换后仍由原断言核对译码状态。此前的发布与验证范围见 [Wine 261214-1](../../../../environment-patches/wine-261214-1/README.md)，不能外推为新版的实测结论。
