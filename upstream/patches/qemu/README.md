# Wine运行时的QEMU接口适配

当前Wine能力使用QEMU10.0.13的x86_64-linux-user，只采用0001 GPU接口及0009 INT80 TLS/LDT补丁，不修改PRoot。原版ioctl表未覆盖KGSL，真机ARM64设备信息读取成功，而相同x86请求返回ENOTTY；补丁仅转发Mesa26.2.2 KGSL实际使用的明确请求及DMA-heap分配、dma-buf CPU同步和sync_file导入/导出。

适用条件为x86-64客体、AArch64小端宿主、LP64与guest_base=0；其它ABI与未知请求沿用原处理。此时顶层和嵌套用户指针地址一致，使用QEMU lock_user校验顶层缓冲，再调用真实内核ioctl，保留权限、返回值和errno，不授权设备访问、不伪造成功、不改namespace、映射或执行保护。非零guest_base不得直接转发，须另做完整结构和指针转换。

命令编号及大小来自锁定Mesa26.2.2的msm_kgsl.h和Linux DMA UAPI。原始QEMU来源为https://download.qemu.org/qemu-10.0.13.tar.xz，141718608字节，SHA-256 4a59b74dac7ead8b162a7c4595dcbbeebe989b90c89cfe6bb4dec5447342f6fa，许可证GPL-2.0；保留上游COPYING与COPYING.LIB。补丁不包含未知ioctl通用透传。

必须以目标真机实际设备信息、无效FD/参数错误保留、Vulkan设备及GPU绘制逐级验证；编译与单个ioctl成功不能代表游戏可运行。当前结果由验证记录维护，不能将软件渲染当作GPU通过。

sync_file请求均为固定8字节flags/fd，无嵌套指针。Vulkan导出的真实GPU缓冲原先导出返回ENOTTY，补齐后导出/导入成功且EBADF/EFAULT保留；CPU同步仅保证缓存一致性，不代替GPU完成栅栏，语义见[Linux官方文档](https://docs.kernel.org/driver-api/dma-buf.html)。游戏回闪及性能收益须另做原操作对照。

## x86-64代码中的i386 INT80 TLS与LDT ABI

0009适用于QEMU10.0.13 x86_64-linux-user，不依赖0002～0008诊断补丁。Wine WoW64的64位ntdll通过INT 0x80调用i386的243/set_thread_area，原cpu_loop却经x86-64调用号表分派；同时user_desc.base_addr被声明为64位abi_ulong，与Linux固定16字节结构不符。修订对123/243/244使用已有仿真GDT/LDT实现，其他兼容调用返回ENOSYS，原生64位syscall路径保持，不提供完整32位Linux ELF兼容。

依据为[QEMU10.0.13源代码](https://download.qemu.org/qemu-10.0.13.tar.xz)的linux-user/i386/cpu_loop.c、linux-user/syscall.c，以及[Linux x86用户描述符](https://git.kernel.org/pub/scm/linux/kernel/git/torvalds/linux.git/tree/arch/x86/include/uapi/asm/ldt.h)和[32位系统调用表](https://git.kernel.org/pub/scm/linux/kernel/git/torvalds/linux.git/tree/arch/x86/entry/syscalls/syscall_32.tbl)。不调用宿主TLS/LDT，不要求namespace或额外权限，不按Wine或游戏名称特判，不吞异常或跳过Wine配置。

2026-11-12目标真机无窗口对照：原运行时对有效低4GiB描述符返回EFAULT；最终候选通过真实GDT/LDT FS读值、TLS set/get、EFAULT/EINVAL/ENOSYS及原生64位getpid。测试源为[scripts/tests/qemu-int80-compat.c](../../../scripts/tests/qemu-int80-compat.c)，制作入口为[build-qemu.py](../../../environment-patches/wine-261112-3/build-qemu.py)。二进制仅含0001与0009，-O2、保留断言、无LTO和诊断插桩。该原语结果不能独自证明Wine配置窗消失，完整应用证据另见[Wine能力记录](../../../docs/research/wine-capability-delivery.md)。
