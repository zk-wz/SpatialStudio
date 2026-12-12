# upstream/ 开源上游源码区约定

默认执行静态分析、补丁维护、必要编译打包及 Debug 仅安装，测试交用户手动完成；只有当前会话明确授权 Agent 测试，才执行主机测试、smoke 或真机回归。下文验证步骤只定义验收所需证据，未获授权时保留为待用户测试，不阻止修改与仅安装交付；执行边界见[根目录第 4 节](../AGENTS.md#4-修改安装与测试分工)。

## 责任与边界
- git 上游用 **submodule**（`smithay/`、`proot/`、`libandroid-shmem/`）；项目补丁只放 `patches/<project>/`。
- tarball（talloc）与构建缓存不提交。只提交本文件、补丁、`.gitmodules` 与 `versions/manifest.json` 登记。
- 不把参考实现当复用源码；复用必须固定来源、版本/hash、许可证并保留补丁。

## 换机

```
./scripts/sync-submodules.sh
```

`sync-submodules.sh` 会初始化 submodule、checkout 锁定 commit，并对 Smithay 应用
`patches/smithay/0001-0005`。补丁留在工作区，**不要**提交进 submodule。PRoot
补丁由 `scripts/build-proot-linux.sh` 幂等应用。Smithay / PRoot / Mesa 都走
`scripts/lib/apply-patch.sh`。

- **编译必需**
  - `smithay/`：`native/Cargo.toml` `[patch.crates-io]` 路径依赖。没有 checkout 编不出 compositor。
  - `proot/`、`libandroid-shmem/`：`scripts/build-proot-linux.sh` 交叉编译。日常只装已有 APK 时不必重编。
  - `talloc-2.4.3/`：脚本下载 tarball（不是 submodule）。
- **构建缓存**：`build/`（PRoot 中间产物，gitignored）。
- SVG库usvg固定Crates.io归档和补丁hash，由`scripts/prepare-usvg-linux.sh`解包到`build/usvg-0.48.1`；Gradle原生构建与完整构建均先准备，直接Cargo检查也须先执行该脚本。补丁只在`patches/usvg/`维护，不修改Cargo注册表缓存；来源、许可证和hash见manifest。
- **不是产品编译输入**：`foot-1.27.0/`；产品 foot 来自 guest-base overlay。
- Mesa 源码在 `downloads/mesa/`（由 `scripts/build-mesa-linux.sh` 获取）；补丁在
  `patches/mesa/`。构建每次从锁定 tarball 解开再统一应用，细节见下方「Mesa GPU 补丁」。

## 约定
- 上游改动先在 submodule 工作区验证，再生成可独立应用的 `.patch`；禁止只改克隆而不更新 `patches/`。
- Mesa 是锁定 tarball，不是 submodule。新 GPU 源码改动必须先落 `patches/mesa/000N-*.patch`，再改构建脚本。
- 升级 submodule：checkout 新 commit，父仓库记录 gitlink，重跑构建并仅安装，真机回归交用户手动执行，当前会话明确授权 Agent 测试时才自行回归。升级 Mesa：先改 `versions/manifest.json` 的 URL/版本/tarball sha256，再对**新** vanilla tarball 重放或重做 `patches/mesa/`。
- PRoot 补丁顺序：0001 process_vm、0002 外部优化参数、0003 Android string 声明、0004 shmem API 声明、0005 保留带 RET_DATA 编号的客户端 seccomp SIGSYS 分发，并恢复被 PRoot 吞掉的宿主陷阱改变的处理器与屏蔽状态。0005 按 Linux 原始 rt_sigaction ABI 跟踪成功设置信号处理器、fork/线程继承与 exec/reset；只修复已被吞掉且丢失处理器的陷阱，不取消过滤器或重执行被拒绝调用，保留无编号兼容与 PRoot avoider 分支。状态恢复仅覆盖原生 AArch64/x86_64，不能据此宣称全部沙箱兼容。0006撤回unshare/setns假成功和clone/clone3的namespace标志删改，保留真实内核结果；不授予宿主缺失的能力，mount/chroot路径虚拟化仍非安全隔离。0007撤回按JITCode:/opcache_lock/lib/apk/exec/名称强制memfd失败的特判，保留真实创建与封印结果；不伪造可执行映射或绕过宿主执行权限。
- PRoot0008将原始调用交给内核过滤后才模拟，保留零标记客户端陷阱；无法安全中介时拒绝安装过滤器。宿主与客户端同为TRAP时不能判定来源，保守分发，不承诺所有允许调用仍可模拟。libandroid-shmem0001修复key路径、创建/查找和权限错误无限重试，使用现有PROOT_TMP_DIR/TMPDIR；补丁由同一PRoot构建入口应用。
- PRoot0009保留已完成statx的内核错误与字段，目录成功结果不再反查FD路径；普通文件沿用进入阶段已翻译路径，保留link2symlink及虚拟身份处理。仅显式SIGSYS兼容路径使用stat降级，不用ctime伪造出生时间，真实拒绝不改成成功；来源/hash见版本清单，回归覆盖原生、加速、ptrace与宿主陷阱。
- PRoot0010仅在完整翻译因祖先路径失败时，对扩展逐项允许、非虚拟root、同绑定目标的O_PATH/NOFOLLOW单叶项恢复原目录FD调用；正常路径不进入，无默认通用快路径、缓存或结果替换。硬链接/挂载信息重定向仍保留，必要时才用当前FD锚定检查，不能泄漏隐藏硬链接。未知扩展和root保持原算法；原应用延迟独立复验。
- PRoot0011在terminate_tracee标记退出后才遍历回收表，无退出事件直接返回；遍历前复位标志，析构回调产生的新退出仍能重新触发。安全回收位置、Guest ptrace僵尸通知和内核结果不变，不按应用特判；收益限于回收热路径，不等于原设备扫描卡顿解决。
- PRoot0012撤除NETLINK_ROUTE替换Unix套接字、合成接口/地址与成功ACK，以及对应FD/克隆记账；socket、消息与权限错误交给真实内核，不把读取失败替换成空接口或虚假成功。Firefox退出曾在WebRTC地址枚举的假Unix接收永久阻塞，不能按应用特判、删锁或延长关闭超时掩盖；网络接口枚举能力仍按普通应用UID真机结果记录。
- PRoot0014对同一受跟踪 Guest 根用 `/` 表示 `/proc/<pid>/root`；不同根及未跟踪进程的解析不变。不要以放开 PipeWire 客户端权限或扩大 Guest `/data` 挂载来修复进程根路径。
- PRoot0015 在 0012 删除接收改写后移除基础列表中的普通 recvmsg 跟踪请求。扩展仍独立声明所需事件，SysV 共享内存链式调用保持，sendmsg 仍处理身份。
- Mesa 26.3.0保留0001 KGSL Wayland WSI、0002 Wayland无fd Kopper、0003有限毫秒截止上限、0004 surfaceless无fd Kopper、0006延迟深度/模板清屏同步、0007 A840 GPU blit清屏及0008 A8xx GMEM存回模式初始化。26.3.0上游已有KGSL零超时轮询与绝对截止处理，以及按交换链图像回收呈现信号量，旧0005已移除；不要在新实现上重复叠加旧算法。当前驱动随通用261115增量包交付，其真实起点是已完成261105的环境；原始rootfs和261105成品不变。源码迁移与本轮证据见[261115验证](../environment-patches/261115/validation/upgrade.md)，旧26.2.2真机结论不自动转授新版或Release。

## Mesa GPU 补丁

Guest Mesa 版本、tarball URL/SHA-256、meson 选项、artifact sha256 和补丁清单以
`versions/manifest.json` 的 `upstream.mesa` 为准。应用入口是 `scripts/lib/apply-patch.sh`
（`apply_patches_dir` 按 `LC_ALL=C sort` 顺序、`-p1`、可幂等再打）。

### 是源码补丁 / 不是源码补丁

**是**：对 Mesa 源码（`meson.build`、`src/**`）的行为改动，必须落成
`upstream/patches/mesa/000N-short-name.patch`。

**不是**（不要做成 `.patch`）：

- 安装后 ICD/EGL JSON 改写、`libEGL_mesa` 的 `$ORIGIN` RUNPATH
  （`scripts/mesa/build-in-wsl.sh` 的 `reshape_mesa_prefix`）；
- meson 选项（记在 manifest `mesonOptions` 与 `build-in-wsl.sh`）；
- guest 环境变量（`GuestAppLauncher`：`MESA_LOADER_DRIVER_OVERRIDE=zink`、
  `VK_DRIVER_FILES` 等）；
- host compositor / BufferBridge / renderer。

### 新增一块补丁

1. 从锁定 tarball 解开**干净**树再改。不要在已打过补丁的
   `/opt/sd-build/mesa-*` 上继续叠改。
2. 生成标准 `-p1` unified diff，路径相对 Mesa 源码根（`a/meson.build`，不是
   `a/mesa-26.1.6/meson.build`，也不是项目内绝对路径）。
3. 文件名 `000N-short-kebab.patch`，N 为目录内下一个序号。一个补丁只做一件事。
4. 补丁里的注释只写技术原因；禁止项目路径、工单号、`SpatialDesktop` 字样。
5. 对干净树调用 `apply_patches_dir` 两次，确认可打且可再打。`build-mesa-linux.sh`
   在重编前会做同样的 apply 门。
6. 登记 `versions/manifest.json` `mesa.patches[]`：`file`、sha256、`note`。
7. 删除已有 `downloads/mesa-artifacts/gpu-mesa.tar.zst` 后再跑
   `scripts/build-mesa-linux.sh`。脚本在 artifact 已存在时**跳过重编**。
8. 更新 `mesa.artifactSha256`；上调 `GuestProvisioner.GPU_PROVISION_REV`
   （marker 不含新 rev 时 guest 仍用旧 `/opt/spatial-gpu`）。
9. 构建并仅安装后交用户完成 Debug 真机回归；当前会话明确授权 Agent 测试时才自行执行 `scripts/smoke-device-linux.sh --full --quick` 及受影响运行检查。有实际结果后写回 `docs/research/device-validation-phase4.md`，未重编、未上机不得把新补丁写成已验证。

构建缓存以锁定源码包、补丁、构建脚本与编译模式摘要匹配；输入变化清理旧对象，成功编译后记录摘要。tarball重新解包会恢复旧头文件mtime，不能依靠Ninja时间戳判断撤回字段后的对象布局一致。

### 禁止

- 在 `build-in-wsl.sh` 或其它脚本里 `sed` Mesa 源码；
- 用 grep 补丁正文当“是否已应用”的门；
- 只改构建树 / 脏源码树而不更新 `patches/mesa/`；
- 把 JSON/RUNPATH 写进 `.patch`。

## 当前上游
- `proot/`：termux/proot v5.1.107.90，commit `894e5789`，GPL-2.0。
- `libandroid-shmem/`：termux/libandroid-shmem v0.7，commit `7f0bd7e2`，BSD-3-Clause。
- `talloc-2.4.3/`：Samba talloc 2.4.3，GPL-3.0。
- `smithay/`：Smithay v0.7.0，commit `a166cf4c`，MIT；补丁 0001–0004。
  0002 同时保留已提交光标矩形与编辑区 generation，用于 Android 系统 IME 锚点；
  enable/disable/leave/destroy 重置相关状态，不传递或记录文档正文。
  0004 为 GLES memory texture 增加显式 pixel stride，复用原有格式转换、纹理 fence
  与 GL 状态恢复，避免 L1 padded rows 每帧压紧复制；不是 Mesa 补丁，不上调 GPU_PROVISION_REV。
- Mesa 26.3.0：补丁0001–0004、0006–0008；来源、构建配置及补丁以manifest为准，实际增量升级与Debug验证见[261115验证](../environment-patches/261115/validation/upgrade.md)。旧26.2.2的A840清屏与A8xx存回证据分别保留在Phase4/6分册，不作为新版完整矩阵或Release通过。
