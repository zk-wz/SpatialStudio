# Firefox 视频、共享内存与隔离边界（1）

[浏览器与网页视频](README.md)

## Firefox 哔哩哔哩 HTML5 提示诊断

2026-10-07，PICO Swan、Android 16/API 36、PICO OS 6.2.0，Debug客户端1.0.6、Firefox 157.0-1、rootfs 20260815。HTML5提示的直接触发是AAC/Opus能力缺失，视频H.264声明仍可用；根因已定位并修复于SpatialStudio的PRoot信号兼容层，不修改Firefox、FFmpeg或网站检测。内容沙箱禁用提示是另一项仍保留的启动适配，不能将音频修复写为该限制已解除。

Firefox默认Linux音频在Utility进程解码，禁止Utility外音频。[默认偏好](https://raw.githubusercontent.com/mozilla-firefox/firefox/FIREFOX_157_0_RELEASE/modules/libpref/init/StaticPrefList.yaml)、[音频路由](https://raw.githubusercontent.com/mozilla-firefox/firefox/FIREFOX_157_0_RELEASE/dom/media/ipc/RemoteMediaManagerChild.cpp)及[内容进程PDM](https://raw.githubusercontent.com/mozilla-firefox/firefox/FIREFOX_157_0_RELEASE/dom/media/platforms/PDMFactory.cpp)表明media.allow-audio-non-utility=true可开放内容进程本地解码，不能描述为仅RDD回退。平台不再注入此偏好，当前用户默认profile中此前添加的确切true行已移除，其余偏好、标签页与数据保留。

### 两处PRoot根因与修复边界

1. PRoot将所有SYS_SECCOMP SIGSYS作为宿主拒绝处理，openat被返回ENOSYS。Firefox的[seccomp dispatcher](https://raw.githubusercontent.com/mozilla-firefox/firefox/FIREFOX_157_0_RELEASE/security/sandbox/chromium/sandbox/linux/seccomp-bpf/trap.cc)却依靠带正数RET_DATA编号的SIGSYS调用文件broker；处理器未执行导致Utility的libmozavutil.so、libmozavcodec.so和libavcodec.so.63动态加载报Function not implemented。最小C程序在旧PRoot下同样handler次数0、errno=38，排除网站/包缺失判断。
2. 仅投递带编号信号仍不够。glibc fork/线程准备阶段会屏蔽信号；被屏蔽的宿主SIGSYS由Linux强制产生时，会清除已安装处理器并解除屏蔽，即使ptrace最后吞掉该信号也保留副作用。C fork子进程查询证实处理器变为SIG_DFL，第一次客户端陷阱杀死子进程；[Linux 6.12 force_sig_info_to_task](https://raw.githubusercontent.com/torvalds/linux/v6.12/kernel/signal.c)说明此行为。

PRoot补丁0005按[seccomp TRAP语义](https://man7.org/linux/man-pages/man2/seccomp.2.html)保留客户端siginfo、原始参数和内核的调用后PC，交由客户端处理器给出结果；跟踪成功rt_sigaction、fork/CLONE_SIGHAND、exec及SA_RESETHAND。仅对PRoot已吞掉且处理器丢失的陷阱，用原始内核ABI恢复处理器及原屏蔽位；无编号兼容和fake-root avoider保持，不移除过滤器或重执行被拒绝调用。恢复路径目前覆盖原生AArch64/x86_64及支持PTRACE_GET_SYSCALL_INFO的内核，不声称支持全部架构或所有过滤器。客户端自身的被屏蔽陷阱仍按内核规则终止。

此修复按信号来源和内核状态工作，无Firefox名称、网站、codec或窗口判断；使用同类带编号SIGSYS协议的其它应用可受益，但未证明所有应用、无编号客户端过滤器、多线程全部竞态或全部沙箱安全。内容沙箱、共享内存sealing、GPU及性能限制不能由本次信号回归消除。

### 验证与当前有效配置

|检查|证据与范围|
|---|---|
|主机回归|锁定PRoot源码及全部五个补丁，原生、PRoot加速与普通ptrace路径均通过父进程完成标记；覆盖原始参数、指定结果/errno、重复、fork/线程、无handler终止、被屏蔽客户端陷阱终止、无编号ENOSYS、fake-root结果、被屏蔽宿主陷阱后的处理器与屏蔽状态恢复|
|ARM64真机|相同七组检查全部PASS，PROOT_SECCOMP_SIGNAL_COMPLETE failed=0；无GUI探针|
|默认音频隔离|新临时profile显式allow-audio-non-utility=false、Utility enabled，内容沙箱未禁用；2秒H.264/AAC样本loadedmetadata/loadeddata/playing/ended，时间2秒、24帧、error=null；AAC/Opus与组合MP4声明probably、MSE=true|
|解码进程|Utility与RDD分别实际加载FFmpeg/FFVPX；该受控样本的内容进程未加载这两组解码库。默认路由禁止RDD音频和内容音频，结合实际AAC样本及Utility支持证据，证明Utility路径工作；不将RDD加载库误写为RDD音频|
|内容沙箱边界|前次用户默认profile在撤除内容沙箱参数后真实网页崩溃，最终恢复原有MOZ_DISABLE_CONTENT_SANDBOX=1；独立profile等级6成功的反例、共享内存崩溃根因及剩余SIGSYS见下节，不能将前次失败扩大为全部网页或PRoot必然不支持沙箱|
|最终网页|最终用户默认profile、原视频BV1fYay6gEVt：关闭网站登录弹层并单次点击播放后，同一Surface的两次间隔约54秒截图显示不同实际视频内容及进度推进，未出现HTML5不支持；沙箱禁用提示仍显示。当前profile无临时音频偏好，播放期间RDD与Utility均加载FFmpeg/FFVPX，进程环境只保留原content/shmem两项，不新增RDD/Utility禁用项；实际网页另有内容进程加载libmozavcodec，不凭库映射断言其承担AAC或所有内容解码均不存在；头显声音未验|
|构建/安装|全Gradle单测、assembleDebug及模块边界通过；PRoot改动后基础Debug smoke通过，最后两次仅启动元数据改动不重复完整矩阵。四次同签名Debug覆盖安装，rootfs/home/应用包保持，无卸载或清数据；最终APK SHA-256 4fb2950a209ddbe24f48a728434d4b42dd4ed146bafb0295ac198b16554c69b9|

媒体信号修复验证的Debug客户端1.0.6启动为/usr/bin/env MOZ_SHM_NO_SEALS=1 MOZ_DISABLE_CONTENT_SANDBOX=1 /usr/bin/firefox，RDD和Utility不新增禁用项，默认禁止Utility外音频。RootfsManager不生成spatialstudio.js，不写用户媒体偏好。PRoot产物BuildID为d75df8903e5d3ec024f34ac7eea1626a02ad87c5，补丁及未strip产物hash锁定于[版本清单](../../../versions/manifest.json)；APK中的同BuildID产物经AGP strip后hash不同。构建缓存现按真实源码、补丁与依赖hash决定重建，避免修改C文件却打包旧PRoot。

本轮图片测试应用和完整窗口矩阵均0次；实际Firefox窗口验证两次，第一次检查撤除内容沙箱参数的边界失败，第二次使用最终配置。不同阶段的无GUI根因实验仅回答信号分发、fork/线程状态和默认音频解码问题，达到相应证据阈值后停止。临时脚本、profile、loopback服务与自建样本已清理；脱敏结果与实际网页PixelCopy留在忽略的tmp/firefox-root-cause/和tmp/spatial-device-debug/，不提交用户profile内容或机器枚举。

### 复现与Release未证明项

主机无GUI回归命令：

```bash
bash scripts/test-proot-seccomp-linux.sh
```

当前版本应用审核范围保持；新的PRoot修复没有补写应用完整矩阵、安全或GPU Gate通过。头显声音、硬解/GPU、长期播放、全部网站/codec、内容沙箱真实网页崩溃、sealing及正式Release仍未证明。本轮未构建或安装Release，后续实验仍使用Debug。

Android Release未在该范围验证，当前实验使用Debug。

## Firefox 共享内存崩溃根因与沙箱边界

2026-10-08，用户已授权按根因分析实施共享内存源码修复。范围为Firefox真实memfd只读交付，不扩展为完整namespace兼容；保持默认内容沙箱、真实系统调用结果和接收端安全检查。前次诊断的因果证据如下，源码整包构建与实际网页验证单独记录。

### 版本与已定位范围

Firefox 157.0-1、Arch ARM rootfs 20260815、Android 16/API 36、PICO OS 6.2.0。前次内容沙箱采样使用Debug客户端1.0.6与PRoot BuildID d75df8903e5d3ec024f34ac7eea1626a02ad87c5；本轮设备已被并行兼容复核更新为包含0006的Debug产物，实读PRoot BuildID a0259a06685b9919dc014bafbb6eb6e79c4a01bc。两种基线的退出信号不能合并归因；当前启动契约与审核状态按[兼容复核](../../research/apps/application-compatibility-audit.md)及应用审核维护。

本轮确认的是撤除MOZ_SHM_NO_SEALS后出现的共享内存IPC校验失败及SIGSEGV（signal 11）。前次保留该参数时出现的SIGSYS（signal 31）、前次用户默认profile的失败现场仍未取得触发syscall和实际崩溃栈，不能声称已由本次根因全部解释。

### 可复现的致命调用链

|证据层|实际结果|判断|
|---|---|---|
|原始配置Firefox|独立无界面profile，不设内容沙箱禁用或共享内存封印禁用；父进程记录read-only dup failed (权限不够); not using memfd|父进程的HaveMemfd检测退回POSIX共享内存|
|子进程校验|紧接着记录shm is shrinkable??和IPDL protocol error: Shared memory PlatformHandle is not safe to map；已观察的退出进程为Web Content，signal 11|子进程仍按memfd封印标准校验父进程提供的普通共享内存，触发IPC致命错误|
|过滤器时序|多个已观察崩溃内容进程Seccomp_filters=2；成功启用Firefox沙箱的进程为3|这些内容进程在第三层Firefox过滤器安装前已失败，不能解释为内容seccomp策略拒绝后正常杀进程|
|Guest最小系统调用|memfd_create flags=3或11成功；ftruncate 4096成功；/proc/self/fd/N只读重开返回EACCES（13）；F_ADD_SEALS大小封印成功，F_GET_SEALS分别为6或38；fstat大小4096|实际memfd和封印能力存在；失败的是只读重开权限，不能称内核不支持memfd或封印|
|普通共享内存对照|shm_open对应fd通过/proc/self/fd/N只读重开成功；F_GET_SEALS返回EINVAL（22）|普通后端能够工作，但不提供memfd封印；父、子进程使用不一致的能力判据|
|因果干预|仅在临时无界面Firefox及其子进程加载诊断库，让memfd_create一致返回ENOSYS，均选择既有POSIX后端；未设置MOZ_SHM_NO_SEALS或MOZ_DISABLE_CONTENT_SANDBOX；有效等级6、seccomp/TSYNC=true、user namespace=false|原来的共享内存校验错误及signal退出均未出现；同一B站视频time=21.73、652帧、paused=false、readyState=4、error=null。仍有SWGL默认帧缓冲映射错误，不作为真实图形/GPU通过|

[Firefox 157.0 SharedMemoryPlatform_posix.cpp](https://raw.githubusercontent.com/mozilla-firefox/firefox/FIREFOX_157_0_RELEASE/ipc/glue/SharedMemoryPlatform_posix.cpp)的HaveMemfd只在父/GPU进程验证DupReadOnly；该函数通过/proc/self/fd重新打开只读fd，源码明确指出Android SELinux可能拒绝。父进程检测失败后使用shm_open，子进程未执行相同重开检测而仍认为MemfdCanSeal成立；IsSafeToMap因接收到的普通fd缺少F_SEAL_SHRINK返回false。[SharedMemoryHandle.cpp](https://raw.githubusercontent.com/mozilla-firefox/firefox/FIREFOX_157_0_RELEASE/ipc/glue/SharedMemoryHandle.cpp)的FromMessageReader据此调用FatalError；[ProtocolUtils.cpp](https://raw.githubusercontent.com/mozilla-firefox/firefox/FIREFOX_157_0_RELEASE/ipc/glue/ProtocolUtils.cpp)在子进程执行MOZ_CRASH_UNSAFE。此处是由实际日志与锁定源码还原的触发链，不是取得了core/minidump的现场栈。

归因是Firefox共享内存能力判据与Android宿主权限边界的兼容缺陷；PRoot没有把这里的真实memfd替换为成功支持封印的假对象。锁定PRoot的proc路径处理保留/proc/PID/fd魔术链接，最小调用也实际获得可查询封印的memfd。只读重开EACCES与Firefox上游描述的Android SELinux限制吻合；本轮可访问的Android日志未提供对应AVC，因此具体拒绝的SELinux规则仍属于推断，不以它作为已经实测的策略结论。namespace可用性与这条失败链分别评估。

### 可解决性与保护要求

|目标|证据与可行路线|尚未证明|
|---|---|---|
|消除这条IPC崩溃|一致备用后端干预证明后端判据是原因；实施选择保留memfd，以强制写入封印替代被拒绝的只读重开，父子仍遵循相同大小封印判据|完整Firefox整包及真实网页待验证；临时ENOSYS库不能作为产品修复|
|保留真实封印保护|内核封印原语及下述主机/ARM64跨进程安全合同已通过；交付前检查实际FD模式并验证全部必需封印，不依赖forkserver继承的全局模式|可信生产者原有可写映射属于上游合同；不能声称任意进程的旧映射均被撤销或整体沙箱攻击面已经审计|
|原生namespace完整隔离|旧PRoot模拟unshare/setns成功及剥离CLONE_NEW*不能证明隔离；当前0006撤回假成功，Firefox仍报告user namespace=false|宿主内核配置、真实应用UID权限及SELinux边界未在本轮完整核验；不能通过伪造成功或降低安全校验完成此目标|
|剩余SIGSYS|旧无界面日志至少能确认一次Utility进程在解码器初始化后因signal 31退出；旧独立GUI样本也有两条signal 31，新GUI样本未复现|缺少实际syscall、si_errno、信号屏蔽状态及栈，未定位为同一根因，也不能再归为仅图形路径；当前一次不复现不等于修复|

[F_ADD_SEALS/F_GET_SEALS文档](https://man7.org/linux/man-pages/man2/F_ADD_SEALS.2const.html)说明封印由内核对同一inode的所有fd执行；F_SEAL_FUTURE_WRITE禁止后续write与新共享可写映射，允许已有映射继续写。备用POSIX后端没有同样的大小封印保证；关闭封印、返回假成功、宽松接收缺少封印的fd或全局禁用memfd均不作为保持保护的最终方案。用户已授权实施下述写入封印路径；namespace隔离和整体沙箱安全仍分别评估，不以提示消失或视频成功替代安全证明。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：不伪造重开权限，以真实内核封印保护句柄 | 只读重开被拒，内核封印及其写入约束实测可用 |
| PRoot | 不改：沿用真实系统调用结果与信号修复 | 当前构建返回真实memfd及封印结果，未制造本次后端差异 |
| Linux公共环境 | 不改：不注入全局共享内存替代库 | 普通fd与库加载可用，后端差异来自浏览器角色判据 |
| 共享平台 | 不改：保留窗口、GPU与包事务职责 | 崩溃发生在IPC句柄校验，尚未进入实际窗口验证 |
| 应用自身 | 修复：以强制写入封印交付只读memfd | 父子能力判据不一致触发拒绝，接收检查应保留 |

### 源码修复实施状态

[Firefox 157.0-2补丁](../../../AppCenterServer/apps/firefox/patches/README.md)在只读重开失败时先验证内核强制写入封印，再保留memfd能力；复制句柄留在FreezableHandle内，Freeze按句柄实际访问模式选择保护，避免forkserver继承全局模式的初始化次序依赖；必须成功添加并读回F_SEAL_FUTURE_WRITE、F_SEAL_SHRINK、F_SEAL_GROW、F_SEAL_SEAL才允许交付。普通Linux原只读重开路径保持，IsSafeToMap没有放宽。完整源码、补丁及构建脚本锁定，完整程序与签名整包已构建，发布目录及客户端1.0.8生成完成；Debug客户端1.0.8及Firefox整包已部署，未修改用户profile；实际网页由用户手动确认。

主机和ARM64 Debug Guest的同一[安全合同测试](../../../AppCenterServer/apps/firefox/tests/memfd-readonly.cpp)均PASS：flags=3/11、接收进程在生产者创建映射前启动、SCM_RIGHTS传递及接收端再次复制；pwrite、扩缩容、打洞、新建共享可写mmap均EPERM，只读映射mprotect提升写权限EACCES，私有映射不能改变共享数据，已有可信生产者映射仍可写。不能添加封印的memfd、注入F_ADD_SEALS失败与F_GET_SEALS失败均拒绝。该测试检查共享内存交付契约，不证明任意进程不能继承旧可写映射或全部Firefox沙箱攻击面已经审计。

本轮真机实读PRoot BuildID ed461a5462b78de74d04a7a151d8f54e741ede14，包含并行兼容复核的0007真实memfd结果修复；没有把前次a025基线与本轮产物混为同一构建。当前实际网页、旧SIGSYS、头显声音/GPU和Release仍待确认；本轮安装核验新增GUI窗口0个，完整矩阵0次，安全测试一次即停止，用户接手播放测试。

### 交付制品与部署状态

当前Firefox157.0-2完整源码构建签名包大小79411068字节，SHA-256为4e512914b0b4b07fd9b9bb3a41b935d21351e2a0e2f74b7a3487166f3db15e2a；原包Arch验签、新包项目验签，完整资源树及厂商入口保留。封印适配及跨进程保护检查已通过，libxul摘要508a1b6ed393310da65cc291b23e4c52253c85d0998a775a0113cecaab5fb86c；这些结果不代表网页或媒体通过。

当前客户端1.0.13、供给glycin-owner-r8-20261008、Glycin2.1.5-8与入口包2.0.5-8正常PackageService签名事务Completed，reindexFailed=false，rootfs/home保留。最终Debug APK摘要及共享库实际文件核验见[公共运行边界](../office/libreoffice.md#公共隔离解码与运行边界)。Windows回环至WSL通过既有标准device.py建立USB反向，透传原HTTP/TLS；临时Guest FIFO连接已撤回并清理，不作为产品依赖。一次下载在243728384/563085927字节后ProtocolException，标准Range续传后完整摘要、签名及安装通过；断线根因尚未确证，不宣称转发长期稳定。转发仅记录目标端口、关闭原因、错误码和双向字节数，不记录URL或正文。

最终正常入口Firefox已越过GTK公共图标断言并显示浏览器工具栏，但新标签内容为空、多个子进程SIGSYS、调用99及VideoBridge IPC异常关闭，详见[多应用现场](../distribution/supply.md#多应用启动失败的现场区分)。启动图标故障已解决；SIGSYS、网页、媒体、完整保护等价仍开放，Firefox不标可用。已结束本次失败验证并关闭自有窗口，不自动停用内容保护或强行进入播放测试。

正常开发连接使用以下入口；安装Debug须按本轮改动执行，不因文档读取而重跑。

```bash
python3 AppCenterServer/scripts/service.py status
python3 AppCenterServer/scripts/device.py
```

Android Release未在该范围验证，当前实验使用Debug。



### 复现、验证预算与清理

在已运行的Debug Guest终端中，下面命令使用独立临时profile且保持产品与用户配置；原始配置错误可以在about:blank启动阶段出现，无需联网或反复打开B站。12秒timeout及5秒强制退出边界用于限制Firefox自动重建崩溃子进程。结束后仅删除本命令建立的profile。

```bash
mkdir -p /tmp/spatial-firefox-shm-diag
timeout --signal=TERM --kill-after=5s 12s /usr/bin/env -u MOZ_SHM_NO_SEALS -u MOZ_DISABLE_CONTENT_SANDBOX MOZ_LOG=SharedMemory:5 MOZ_SANDBOX_LOGGING=1 /usr/bin/firefox --headless --no-remote --profile /tmp/spatial-firefox-shm-diag about:blank
rm -rf /tmp/spatial-firefox-shm-diag
```

本轮完整矩阵0次、图片测试应用0次、自有图形Firefox窗口1轮（播放21.55秒、647帧，等级6，保留MOZ_SHM_NO_SEALS，仅证明该诊断配置）、无界面Firefox3个不同采样条件；最小C探针先确认调用返回值，再补封印约束和普通fd对照，各1次。原始配置自动化在崩溃后未返回结果文件，已保存其致命日志，并用无自动化、只开about:blank的SharedMemory日志定位；不将自动化超时算作另一个已定位产品缺陷。子进程多次自动重建属于同一Firefox采样中的失败行为，不是Agent重复创建测试窗口。因果干预与原语证据达到停止线后停止补测。

只终止本轮自有进程，临时profile、诊断库/源码、编译物和设备脚本精确清理；脱敏结果留在忽略的tmp/firefox-crash-deep/。本轮没有修改用户profile、清数据、重启PRoot或安装APK。头显音频、实际GPU/空间合成、长稳、旧SIGSYS、原配置完整隔离及源码修复均未证明；本轮未产生新的Release制品，后续实验使用Debug，头显验收仍由用户完成。

---

[前篇：Firefox 启动、供给与标签崩溃（2）](firefox-2.md) · [后篇：Firefox 视频、共享内存与隔离边界（2）](sandbox-2.md)
