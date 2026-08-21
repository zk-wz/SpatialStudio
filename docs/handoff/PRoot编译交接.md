# SpatialDesktop PRoot 编译交接

> 历史快照：本文记录 2026-08-15 的 Windows 交叉编译过程与当时产物，保留作
> 故障追溯，不再定义当前构建环境。当前入口是 `scripts/build-proot-linux.sh`，
> 完整 Gate 由 `scripts/build-linux.sh` 执行。

> 完成时间：2026-08-15  
> 范围：仅完成独立 PRoot 主程序与 guest loader 的 Android arm64 交叉编译、主机侧验证和构建记录；未实现 Gradle 打包、rootfs、RuntimeSupervisor 或其他产品功能。

## 1. 当前结果

PRoot 已从固定上游源码完成强制全量构建。当前 staging 产物：

| 产物 | ELF | 大小 | SHA-256 |
| --- | --- | ---: | --- |
| `SpatialStudio/app/build/nativeBinaries/arm64-v8a/libspatial_proot.so` | AArch64 DYN/PIE | 377888 B | `2d36867c5f02d7ba35e3b4e39bc7a3c4da10256126b36eb09484995f81cbdb3f` |
| `SpatialStudio/app/build/nativeBinaries/arm64-v8a/libspatial_proot_loader.so` | AArch64 EXEC（静态、nostdlib loader） | 18392 B | `899f6d91e2819bd6412b427c21a316fd500ebc8d7437c90e612f57a93b7748b0` |

完整构建命令已成功返回 exit 0：

```powershell
pwsh -NoProfile -File scripts/build-proot.ps1 -Optimization O3LTO -Force
```

脚本默认优化档已设为 `O3LTO`，因此日常可直接运行：

```powershell
pwsh -NoProfile -File scripts/build-proot.ps1
```

## 2. 固定来源与补丁

- termux/proot：tag `v5.1.107.90`，commit `894e5789cd982e53d644bb3a13332f1d35e907ac`，GPL-2.0。
- termux/libandroid-shmem：tag `v0.7`，commit `7f0bd7e25dbdd146265aff7c6a890029e374622d`，BSD-3-Clause，静态链接。
- Samba talloc：2.4.3，源码包 SHA-256 `dc46c40b9f46bb34dd97fe41f548b0e8b247b77a918576733c528e83abd854dd`，静态链接。
- `0001-bionic-process-vm.patch`：为 bionic 增加 raw syscall 包装，使 `HAVE_PROCESS_VM` 成立。
- `0002-makefile-respect-cflags.patch`：移除上游末尾固定 `-O2`，允许 O3/ThinLTO 生效。
- `0003-android-ashmem-string-header.patch`：补齐 `strcmp`/`memset` 声明。
- `0004-libandroid-shmem-declarations.patch`：补齐 `libandroid_shmat_fd`/`libandroid_shmdt_fd` 声明。
- `upstream/patches/talloc/0001-windows-cross-answer-shell.patch`：把 waf cross-answer shim 的 `/bin/sh` 改为 PATH 解析的 `sh`；脚本会幂等执行同一替换，该改动仅服务 Windows 构建机。

各补丁 SHA-256 已锁入 `versions/manifest.json`。4 个 PRoot 补丁在当前上游工作区逐个通过 `git apply --check --reverse`；talloc 构建机适配由脚本内容探测并幂等应用。

## 3. 性能配置

当前候选使用 `-O3 -flto=thin`，并显式固定 `FORTIFY_SOURCE=2`、strong stack protector、RELRO、NOW、不可执行栈和 SHA-1 GNU Build ID。运行时更关键的两项优化也已进入编译结果：

- `HAVE_PROCESS_VM`：通过 bionic syscall shim 启用跨进程内存读写快路径；
- `HAVE_SECCOMP_FILTER`：启用 Termux PRoot selective syscall tracing 的编译路径。

目标设备此前已经真机证明 `PTRACE_O_TRACESECCOMP + SECCOMP_RET_TRACE` 内核前置可用；旧 G0 PRoot 探针则只显示 `process_vm = no, seccomp_filter = yes`。本次主机生成的 `build.h` 同时含两个宏，但新二进制尚未随 APK 在 release 应用域执行，所以不能把编译证据写成真机性能结论。

项目研究要求 O2/O3/LTO 最终以真机 workload 裁决。当前按用户“优化拉满”的要求交付 O3+ThinLTO 候选；仍需比较启动时间、热路径、包体、回溯和稳定性，达到既定收益且无回归后才可冻结发布档。

## 4. 已解决的构建问题

- make 的 `egrep` 依赖发现无法在 Git-for-Windows 子 shell 找到 shim：脚本先串行构建 `build.h`，再执行 `-j4`。
- 清理通配符误删 `.check_process_vm.c`/`.check_seccomp_filter.c`：只清理无扩展名、`.o`、`.res` 探测产物。
- VERSION 与 `PROOT_UNBUNDLE_LOADER` 的引号被 make/sh 吃掉：以 `\"...\"` 穿透两层解析。
- Android ashmem 扩展缺 C 声明：由 0003/0004 补丁修复。
- 静态 `libandroid-shmem.a` 的系统依赖未链接：按静态库顺序追加 `-llog -landroid`。
- PowerShell 对多行 `readelf` 输出逐行匹配导致误判：先 join 为单个文本再检查 AArch64/DYN。
- 强制重建已完整重跑 talloc、libandroid-shmem、PRoot 与 loader，exit 0。

## 5. 主机侧已验证

- `build.h` 包含 `HAVE_PROCESS_VM` 与 `HAVE_SECCOMP_FILTER`；
- 主程序：ELF64、AArch64、DYN/PIE；4 个 LOAD segment 对齐均为 `0x4000`；GNU Build ID 为 `95d999dcc46689c2d85d02c7ad7a1df29355e609`；
- loader：ELF64、AArch64、EXEC；
- 主程序动态依赖仅为 Android 系统库 `liblog.so`、`libandroid.so`、`libdl.so`、`libc.so`；talloc 与 libandroid-shmem 已静态链接；
- 主程序包含版本 `5.1.107.90-sd1` 和 `built-in accelerators: process_vm = %s, seccomp_filter = %s` banner；
- 两个 staging 文件与 `upstream/build/proot-O3LTO/` 构建输出一致。

编译仍有 termux/proot 上游 warning（deprecated API、部分未使用变量、loader inline asm 保留寄存器提示等），未被包装成错误或静默删除。ThinLTO loader 的实际运行正确性必须由下面的真机 Gate 裁决。

## 6. 未完成与后续 Gate

以下不属于本次“仅编译 PRoot”范围，仍明确未证明：

1. Gradle 将两个 `.so` 打入 APK，并确认从 `applicationInfo.nativeLibraryDir` 定位；
2. targetSdk 36、release、非 debug、无 Termux App 条件下执行 `libspatial_proot.so --version`；
3. banner 必须显示 `process_vm = yes, seccomp_filter = yes`；
4. 使用配套 loader 启动官方 Arch Linux ARM rootfs 的 `true`/Bash；
5. O2、O3、O3LTO 真机 A/B 与长稳回归。

完成上述真机验证时，把设备 build、APK/PRoot hash、命令类别、banner、耗时和回退结果写入 `docs/research/device-validation.md`，再更新 Phase 2 状态；不要仅凭本次编译标记 G0 产品 Gate 通过。
