# Blender 重放、GPU 恢复与下架

[办公、文献与桌面工具](README.md)

## Blender牛油果点击退出与GPU路径诊断（续）

### 自动捕获与无窗口重放

2026-10-18，用户要求先处理GPU提交超时，并获取可脱离Blender重放的工作负载，避免每次人工打开工程与点击。新增[scripts/gpu-replay](../../../scripts/gpu-replay/README.md)，使用固定GFXReconstruct SDK1.4.363.0、commit `4401228c791b11fb7ea15b93795cbd1e938307c0`，依赖commit、工具来源和许可见`inputs.json`；项目glibc ARM64工具链已完成捕获层、重放、结构检查和转换工具构建。没有更新APK、Blender、Mesa制品或默认启动配置，仍为Debug1.0.44及原硬件路径。

该诊断与仅记录元数据的gpu-trace分开：按用户获取重放样本的明确要求，GFXReconstruct保存固定CC0牛油果工程所需的Vulkan调用、着色器和资源状态；只对自建Blender进程启用，不记录其它应用或用户作品。样本保存在权限受限且被Git忽略的目录，不上传。采用page_guard跟踪CPU映射更新，会改变内存映射及执行时序；捕获结果必须实际验证，不能推定与未插桩现场完全等价。默认逐包flush降低故障时丢失尾部的风险，不延长GPU超时或关闭系统恢复。

首轮自动流程启动时直接打开固定工程，确认1920×1080真实Surface后，以一次性控制文件调用三维视图选择操作器，不经过Host输入、不保存原工程。选择完成约48ms并正常退出；实际Surface可见牛油果及明显材质噪点，不能授予材质正确或应用审核通过。捕获为42,260,595字节、65帧，SHA-256 `1e7b53f8f44adc8234badff6b91aca1f765c47281f064d7039c8bda72d43b4ce`；结构检查返回0，包含119个图形管线、43个计算管线及88次设备内存分配。原始证据在忽略目录`tmp/spatial-device-debug/gpu-replay-20261017174343/`。

同设备独立gfxrecon-replay进程以offscreen交换链重放65帧，约3.06秒完成，不启动Blender或创建Linux窗口，宿主未退出；捕获及重放各记录247次KGSL实际提交。重放保留真实fence查询，不跳过失败调用或移除不支持特性；offscreen适配和pipeline cache数据计数调整仍须在判断等价性时考虑，末尾记录1个管线对象未销毁警告。该结果证明可重放链路，不是原超时已修复或故障样本已取得。

原故障是在已打开默认场景的进程中再加载工程，且末两次点击相隔约2.3秒；首轮启动即加载工程的自动样本不完全覆盖该顺序。当前准备reload场景，在同一窗口先加载工程，再按现场间隔自动执行两次选择，单轮上限180秒、每文件3GiB，失败不自动重试。首轮正常退出按Blender默认行为写了Guest临时恢复文件，原工程及首选项未保存；后续诊断将TMPDIR隔离到本轮私有缓存。具体超时指令和产品修复仍待证据，不以正常样本替代故障复现。

### 无窗口重放定位到同一GPU抢占故障

2026-10-18，沿用Debug1.0.44、Blender5.2.2-1及Mesa26.2.2/gpu-rev-17，在`reload`场景完成第二次自动捕获和同设备独立重放；原始证据仅在忽略目录`tmp/spatial-device-debug/gpu-replay-20261017174804/`。捕获为54帧、50,129,090字节，SHA-256 `9b87482c99a82aba9ec21cafad52a0ecfe61a44fcd9af5a0c61478813af0cce8`；GFXReconstruct 1.0.5-unknown(4401228)，Vulkan1.4.363。Blender实际渲染器为Zink Vulkan1.4 Adreno840 MESA_TURNIP，场景为BLENDER_EEVEE牛油果，1920×1080。

|设备UTC|证据|
|---|---|
|17:49:27|捕获开始；17:51:27.477 Spatial报告渲染冻结|
|17:51:28.369|GMU记录`Preemption Fault`，KGSL记录Blender ctx75 ts197、`Fault id:2`，status `00FE5707/00FC1306/00FC1346/00880004`；持久化约7MB快照|
|17:51:28|捕获中最后一条`vkQueueSubmit`（capture index 191391，命令缓冲区454/453）返回`VK_ERROR_DEVICE_LOST`；其后3次present均返回同一错误|
|17:53:25.398|独立`gfxrecon-replay --swapchain offscreen`重放最后一条KGSL提交ts197进入队列|
|17:53:35.416|内核`hwsched stuck watchdog`记录ctx75 ts197、`no_progress=10008ms`、`sop=197/eop=196`、`count=1`、`busy=99%`、`gpu_fault=0x0`；同时GMU抢占故障，status与捕获完全相同|
|17:53:35.415～36.575|stabd按`GPU_NO_RETIRE`结束gfxrecon、OpenXR、Spatial运行时和透视服务；SpatialStudio宿主pid789退出并由Android重建为pid16236|

捕获与重放使用不同进程、不同交换链和826/902MHz两档频率，仍在同一提交序号和同一组GPU状态寄存器上失败；这排除了宿主窗口、Surface、Blender界面路径及随机/热因素。重放日志进一步显示只有Turnip上下文为`sop=197/eop=196`且`gpu_fault=0x0`，OpenXR、Spatial运行时和透视服务均为`sop=eop`、`gpu_fault=0x2`，属于同一GPU被占用后的连带无进展；多进程退出来自PICO的GPU恢复策略，不是内核panic或设备重启，日志中的up时间与boot目录均未重置。

最后一条提交等待信号量为0，不含外部时间线等待；其两个命令缓冲区包含3次1×1×1计算分派和19次小规模绘制（顶点数16/3/6/20/24/26/10/1812等），没有超大draw。捕获时该提交本身返回`VK_ERROR_DEVICE_LOST`，重放时同一ts197进入队列后永不退休，因此触发点在GPU执行或抢占路径，而不在Host侧。3次计算分派与此前点击现场的提交特征一致，选择/读回路径仍需作为重点关联；具体是Turnip命令流的抢占安全点、Zink/Turnip同步，还是A840固件抢占实现，现有证据仍不能唯一确定，逐指令/着色器结论需要GPU快照或驱动侧分析。

设备内核为5.10.162-00573-g41a79e63154（2026-09-29构建），使用厂商KGSL；普通ADB读取`/data/vendor/gpu_snapshot`和sysfs快照均被拒绝，devcoredump临时数据已不存在，因此未取得IB/寄存器内容。公开的A8xx/A840 drm/msm抢占支持在2026年才提交并同样设置10秒抢占watchdog，但本设备为厂商KGSL，不能直接套用该实现；Turnip的KGSL后端仍以默认上下文类别提交，是否需要显式抢占契约尚未证明。下一步是把`commands.gfxr`及本页时间线交给Mesa/Turnip或设备维护方，并可用`TU_DEBUG=sysmem`做一次GMEM/系统内存对照；该对照会再次触发GPU恢复，须用户另行授权。产品、APK、Mesa制品和系统恢复配置均未修改，原故障未修复，Blender审核保持unverified。

### 真机与x86_64模拟器重放对照

2026-10-18，用户要求在同一捕获上分别对真机和Windows启动的PICO模拟器重放。真机沿用`gpu-replay-20261017174804`的捕获与工具，经Debug `RuntimeProbeService`的`LAUNCH_ARGV`诊断路径启动；证据在忽略目录`tmp/spatial-device-debug/replay-confirm-20261018051518/`。远端`emulator-5554`为`swan_x86_64`/`pico_spaceos_emulator_x86_64`，Android16/API36，`ro.hardware.egl=emulation`、`ro.hardware.vulkan=ranchu`，无`/dev/kgsl-3d0`与`/dev/dri`；其`20260815` Guest rootfs无`/opt/spatial-gpu`和GPU供给标记，`/usr/lib`也没有Vulkan loader/ICD。

|目标|结果|
|---|---|
|真机PB3310PGL7140011B|重放进程`gfxrecon-replay`运行约10秒；内核`hwsched stuck watchdog ctx=71 ts=197 no_progress=10004ms busy=99% gpu_fault=0x0 sop=197/eop=196`，GMU `Preemption Fault`，status仍为`00FE5707/00FC1306/00FC1346/00880004`，`Fault id:2`；stabd按`GPU_NO_RETIRE`结束gfxrecon、Spatial运行时、透视服务、QQ与OpenXR，宿主pid10371退出并由Android重建为pid1095。|
|模拟器emulator-5554|同一`commands.gfxr`（SHA-256一致）和`gfxrecon-replay`已暂存并由同一`LAUNCH_ARGV`诊断入口请求；Guest会话在Houdini下启动失败`code=4006 hello timeout after 5000ms`，随后`guest_cmd_launch code=4008 outcome=NotRunning`，未生成`replay.stdout`，没有任何GPU提交。|

真机第二次重放把上下文号从75变为71，但提交timestamp、`sop/eop`、10秒阈值、GMU抢占故障和四个status寄存器与首次完全一致，说明故障指纹与上下文编号无关。模拟器宿主侧的合成器实际渲染器为`Android Emulator OpenGL ES Translator Adreno (TM) 740 (ANGLE (NVIDIA GeForce RTX 5090 D v2)))`，`wayland_core::run`明确报告`kgsl_opened=false kgsl_chip_id=0`；因此模拟器既没有真实Adreno 840，也没有厂商KGSL，且ARM64 Guest在x86_64 Houdini下连会话握手都未完成。该结果只能证明模拟器不能执行同一Turnip/KGSL路径，不能反证捕获命令流安全或故障与GPU无关。模拟器暂存缓存已按精确路径删除；产品、APK、Mesa制品和系统恢复配置未改，原故障未修复，Blender审核仍为unverified。后续同类GPU故障测试只安排真机重放，模拟器不作为验证目标，除非明确只需要宿主UI检查。另：2026-10-18用一个不依赖SpatialStudio/Blender/Turnip的最小Android APK（仅GLES 3.2长计算着色器）在真机复现了同一类`GPU_NO_RETIRE`：约10秒后stabd杀死PoC及OpenXR、Spatial运行时、systemui、QQ等，空间栈重启；该Activity被系统作为top-activity重建后可再次触发，force-stop/卸载后停止。最小制品与源码仅在忽略目录`tmp/gpu-dos-poc/`，不提交、不分发；这证明该DoS类别不限于Turnip路径，安全影响与修复需按平台级本地DoS另行评估。

## Guest KGSL应用级早停实验失败

2026-10-18，曾针对确定性未退休提交实现通用实验候选，不按Blender名称、窗口、画面变化或工作量特征判断。实验Mesa补丁仅在显式设置`TU_KGSL_HANGCHECK_MS`时启用；每个Turnip KGSL队列在成功提交后由CPU线程读取该上下文真实`KGSL_TIMESTAMP_RETIRED`，连续无进展到阈值后记录context、submitted、retired并向当前launch独立进程组发送`SIGKILL`。该机制能观察退休进度和结束进程，但不能撤回已经提交的命令，也没有KGSL按上下文复位能力。

锁定Mesa26.2.2从干净归档应用0001～0009补丁并完成1317个目标的ARM64交叉编译；GPU制品SHA-256为`6b11189241dec876fdcaa8f6ca125e6e7fb00e73e04b45141d344378dbf6c0dc`，补丁SHA-256为`81d9074ef24264188c431e6d69d3c69e244fafe901a2616b78065db7fcd975fd`，GPU修订为`gpu-rev-18-mesa-26.2.2-kgsl-hangcheck`。19项源码等待边界、3项Mesa升级一致性、runtime-supervisor 86项及app 102项Debug JVM测试、模块边界和完整Debug构建当时通过；这些只证明实现和普通窗口没有立即失败，不证明GPU故障已被隔离。

第一次危险复验使用固定reload capture，ctx78的ts197停在retired196后约4.10秒记录`submitted=197 retired=196 no_progress_ms=4000 action=kill_launch`，重放进程退出且短观察窗内宿主进程与DropBox计数未变。当时据此写出的“没有新的GMU抢占故障、该路径已受控”结论是错误的：后续检查持久化内核日志发现UTC07:41:20仍出现GMU `Preemption Fault`并归因到同一gfxrecon ctx78 ts197。进程退出、15秒内DropBox未增加和宿主PID暂时不变不足以证明GPU恢复路径没有启动；offscreen重放也不能替代实际Blender交互入口。原始证据保存在忽略目录`tmp/spatial-device-debug/gpu-replay-20261018074026/`，不提交或上传。

用户随后通过正常应用入口手动打开牛油果工程，给出了决定性反证。UTC07:48:49启动的`launch-cf9fa8f9-b887-45c2-9818-938490d0023f`运行`/usr/lib/blender/blender --gpu-backend opengl`，Blender pid11533加载工程后，保护在ctx78上记录`submitted=58 retired=57 no_progress_ms=4000 action=kill_launch`，证明环境变量确实到达实际Blender且进程组结束逻辑被执行；约到UTC07:49:11，内核仍记录10秒无进展、GMU `Preemption Fault`和`Ack aborted for context unregister seq: 1598 ctx:78 ts:58 fault:0x2`，责任仍归因`blender[11533]`。随后SpatialStudio pid27916退出并由pid27918重建，DropBox新增OpenXR、Spatial Runtime、透视服务和QQ的GPU_NO_RETIRE处置记录；系统没有内核重启，但PICO空间栈和共享GPU上下文被平台恢复波及。只读取证保存在忽略目录`tmp/spatial-device-debug/20261018-165013-505072-collect/`。

该结果证明4秒用户态早停不能把此故障限制在单个应用：命令在早停前已经使GPU/固件进入无法由进程退出恢复的状态，连context unregister确认都失败。PRoot的独立进程组和`SIGKILL`按预期工作，因此这不是“PRoot没杀掉应用”；普通应用UID也没有公开的按上下文GPU复位接口。失败的rev18 Mesa补丁、制品清单、产品配置、运行器环境过滤和后续看门狗设计均已撤销，GPU供给恢复普通rev17路径；SpatialStudio不再观察GPU退休进度、判断应用卡死或据此关闭Guest应用。

撤销后的Debug APK曾使用客户端清单1.0.44与冻结guest-base `9e848155e69abeeff89446c438a788774b3039580c321b309ebce2387483b8db`完成构建，APK SHA-256为`3f4dfd68666f809d5d77d0ca7f46d2cbd057d8ab49efa16fce9fc6b415330503`；工程资产和APK内嵌Mesa均为rev17锁定SHA-256 `ec20e954b95daa8b6011ec268e290216916f8abb589e92755accf7829aa7c80d`。设备原安装与该Debug签名不一致，按授权卸载重装，SpatialStudio应用数据、rootfs、Linux home、已装Linux应用与设置因此被清除；从设备回读的base.apk与本地APK SHA-256一致，随后默认smoke `20261018-172126`在不创建Linux/GPU测试窗口的范围内验证targetSdk36、arm64-only、rootfs READY和guest-base AppStream overlay，报告位于忽略目录`tmp/smoke-device-20261018-172126/report.md`。该smoke只证明当时恢复了rev17基础环境，不证明Blender安全，也没有重新执行已用完预算的危险故障操作。

PICO官方中文资料访问于2026-10-18，[索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)声明PICO OS6.1语料；[性能与调试总览](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_性能与调试_总览.md)、[常见性能瓶颈](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_性能与调试_排查常见性能瓶颈与问题.md)和[空间容器与空间状态](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_了解空间容器-&-空间状态.md)描述多任务资源调度、帧率/负载排查及容器模型，但没有公开普通应用可调用的单GPU上下文复位或隔离接口。目标设备为OS6.2.0，不能用6.1公开语料证明6.2内部没有未公开能力；当前可实现边界仍以普通UID权限和真机系统记录为准。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不实现用户态GPU看门狗或按判断关闭应用 | 普通UID无按上下文复位接口，Host退出不能保证KGSL context注销 |
| PRoot | 独立进程组继续用于生命周期，不承担GPU恢复 | `setpgid`与`SIGKILL`已生效，但context unregister仍失败 |
| Linux公共环境 | 完全撤销修订18及运行器过滤，恢复普通rev17 | 退休监控不能阻止已提交命令卡死GPU |
| 共享平台 | 请求驱动/固件提供可抢占边界、按上下文恢复或故障隔离 | 实际Blender与原生Android PoC都能触发全局恢复 |
| 应用自身 | Blender从应用中心及本地应用列表下架，仅保留命令行操作 | 当前产品无法保证打开该工程不波及设备空间栈 |

不再自动或手动复验该危险故障。实际Blender原故障操作失败，应用级爆炸半径没有受控；Android Release不在本轮范围。后续等待Turnip/KGSL/固件或PICO平台提供并经真机证明的按上下文抢占/复位隔离，SpatialStudio侧不继续设计用户态早停方案。

## Blender应用中心下架与普通运行路径恢复

2026-10-18，按最终处置撤销全部用户态GPU早停实现和产品设计。`GuestAppLauncher`恢复普通环境合并，不再过滤或识别`TU_KGSL_HANGCHECK_MS`；对应测试、Mesa修订18补丁、制品清单及构建期临时防护均不存在，GPU供给保持rev17。静态检索确认SpatialStudio、scripts、upstream及版本清单没有该实验符号；未增加其它GPU进度监控、自动归因或按判断关闭Guest应用的替代实现。

客户端清单1.0.45基于已提交的1.0.42正式基线，官方应用列表、推荐顺序和展示资源均不含Blender；`blender.desktop`仅作为`manualOnly`隐藏入口进入共享策略，使手动安装不回落到“其他应用”。`no-blender-20261018-r1`由不含Blender的冻结基线生成，完整desktop审查46项通过；最终包含376个包、19个合集、21个下载应用，总大小12,323,325,725字节，目录SHA-256为`59400ecf6a0c6f5f94b25b7b62501b18666f509747a5a97e74f43a548914c672`，统一合集核验通过且没有Blender合集。Blender配方和已签完整合集独立保留，只供文档中的显式命令行安装、卸载与启动。

匹配Debug构建生成21个应用入口，app、app-catalog测试及模块边界随362个Gradle任务通过；APK SHA-256为`bc4d56fd065c84044c263b12f04fc98879b47a956bf66c8390b5cfc78b956e65`。同签名覆盖安装到目标真机，没有清除rootfs、Linux home或已装应用；Debug只读状态报告`clientVersion=1.0.45`、“全部”22项、“其他应用”4项、已安装6项，完整JSON中没有`blender`。本轮没有启动任何Guest图形应用、Blender、GPU探针或重放，不构成厂商问题修复或GPU安全验证；Android Release不在范围。

---

[前篇：Blender 安装、故障与采集](blender.md)
