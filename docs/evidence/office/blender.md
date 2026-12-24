# Blender 安装、故障与采集

[办公、文献与桌面工具](README.md)

## Blender参考模型素材部署

2026-10-17，按用户要求下载Khronos官方样例库固定提交`edc7c9e67c639d230715049ee31f9a96a6babbbe`中的BoxVertexColors、Avocado和BarramundiFish，均为CC0-1.0，分别含12、682及3864个三角形。来源、作者、许可、原始大小及SHA-256见[素材说明](../../../test-cases/models/blender-reference/README.md)和[锁定来源](../../../test-cases/models/blender-reference/sources.json)。原始GLB全部自包含，Box小文件纳入Git，其余大文件登记.remote-files，完整数据仅留生成目录。

使用已构建的Blender5.2.2 LTS在开发机QEMU后台导入，保留原始GLB，额外生成同名.blend；派生文件使用父对象居中缩放，添加相机和区域光并设置材质预览。3个工程保存重开成功，各1个网格；牛油果与鱼均检查3张贴图内嵌，方块使用顶点颜色。生成脚本拒绝覆盖已有工程，不执行下载模型中的脚本。

按测试集指南运行`./scripts/push-test-case-linux.sh device diff`补充缺失路径，保留同名文件和目标独有内容，不重新初始化或整体替换测试集。真机的`/home/spatialdesktop/SpatialStudioTestCases/models/blender-reference/`共12个素材和说明文件、43,150,697字节，逐文件SHA-256与本地一致；设备副本位于现有Debug应用私有Linux home。QQ及其它用户窗口未关闭，没有重装APK。该结果只证明模型准备和复制，不代表真机Blender运行或GPU材质显示已通过。

## Blender供给与客户端更新准备

2026-10-17，PICO Swan、PICO OS6.2.0、Android16/API36。Blender5.2.2-1 ARM64签名包已发布至本地testing批次`blender-20261017-r1`，匹配Debug客户端清单1.0.44及冻结guest-base `9e848155e69abeeff89446c438a788774b3039580c321b309ebce2387483b8db`。APK固定入口为`/usr/lib/blender/blender --gpu-backend opengl`，应用审核保持unverified；来源、构建和合集身份见[供给核验](../../../AppCenterServer/docs/validation/blender-validation.md)。

用户授权更新后，通过既有重启确认流程安全结束原会话，正式观测确认窗口归零；同签名覆盖安装Debug并保留数据，刷新USB转发。准备APK的SHA-256为`fe11ec4a45436b520e348f6b7d75db800fc07c7cd282e1c971e136871e59c611`，102项app Debug单测与模块边界通过。随后并行更新的设备APK与项目内产物SHA-256均为`24ca0759b29ef57b59cdf951a347b0f0e455cfbeaa26a5db530b7bd96e8f85eb`；上述主机检查不能代替其他会话变更的回归。

首次安装下载完整合集并进入Committing，期间被另一轮APK覆盖更新终止，Android记录为PACKAGE UPDATED。包服务日志只有入口包1.0.43-1升级至1.0.44-1，没有事务完成记录；随后安装计划返回7002，不能按成功处理或原样反复重试。现场残留空db.lck；确认原宿主进程已退出，唯一PRoot和包服务均晚于锁创建，且无其他包管理写进程后，按[Arch官方说明](https://wiki.archlinux.org/title/Pacman#%22Failed_to_init_transaction_(unable_to_lock_database)%22_error)核对文件身份并改名隔离，不删除活动事务锁，不结束后来打开的QQ。

隔离旧锁后，完整性检查返回7007：本地blender-5.2.2-1目录缺少desc及files。已保存本地元数据备份，在开发机只读副本上复用产品完整性检查及真实libalpm，确认其余543个包有效，且没有其他包拥有候选的5个专属路径。恢复时持有独占的临时维护锁，将未完成条目及本次已解包文件精确移到隔离目录；随后释放自身维护锁，通过正常PackageService完整签名事务重装成功。没有重建伪造元数据、覆盖文件冲突、关闭检查或修改用户home。安装确认后删除本轮隔离的旧文件及陈旧锁，元数据备份仅留项目忽略目录。

实际应用中心返回Completed、reindexFailed=false、appInstalled=true，版本5.2.2-1、软件版本5.2.2，全部及图像分类均显示打开，未归其他应用；使用说明为空，不提供未经核实的数据清除功能。宿主后续重启后仍识别已安装，原7002与中断残留问题已解决。

经正常应用中心入口启动一次，命令等待返回TimedOut，但真实窗口继续运行并显示Blender5.2.2 LTS界面，Surface为2151×1210；没有因等待超时重启或重开应用。现有窗口随后读入测试集Avocado.blend，PixelCopy可见牛油果选中轮廓及Compiling EEVEE engine shaders，部分界面文字和侧栏缺绘，不能据此认定最终材质画面正确。未注入编辑、另开测试窗口或覆盖当前工程。下一次采样时宿主已退出并重启，Android记录EXIT_SELF、状态0，当前无有效Surface；退出链已由后续系统GPU超时记录补足，见下节；具体缺绘及卡住的GPU命令仍待定位，不原样重跑。

后续真机查询已确认实际OpenGL/Zink/Turnip硬件后端，见下节；完整材质显示、建模、保存重开及渲染仍未通过，主机生成工程的成功不能替代这些结果。构建范围为原生Wayland/OpenGL与CPU Cycles，未提供CUDA、OptiX、HIP、oneAPI、OSL或OIDN。管理员审核和头显体验开放，G0～G6保持既有状态；Android Release不在本轮范围。

## Blender牛油果点击退出与GPU路径诊断

2026-10-18，PICO Swan、Android16/API36、PICO OS6.2.0，Spatial SDK BOM6.0.0，沿用Debug客户端清单1.0.44、APK SHA-256 `24ca0759b29ef57b59cdf951a347b0f0e455cfbeaa26a5db530b7bd96e8f85eb`及Blender5.2.2-1。牛油果工程SHA-256仍为`2c7bccf65a1980a2d93027789d7694717c0ac57d60ce0bd4a8c281802dba8f91`，与上传时一致，包含1个网格、682个三角形和3张内嵌贴图。本轮没有重新构建APK、改应用配方或更换GPU制品。

用户补充的触发条件为静置加载不退出，鼠标点击窗口后多个应用进程一起被结束。前一轮静置诊断未再次触发，系统历史证据已独立确认两批GPU超时和多进程退出；后续经用户授权完成一次同步采集，结果见本节末。之前只查看SpatialStudio的EXIT_SELF记录不能解释完整原因，不能再把它单独理解为用户正常关闭或Blender仅自身退出。

系统DropBox的GPU_NO_RETIRE记录归属于KGSL，以下均明确记录kill_attempted=1、kill_success=1及exit_confirmed=1。表中时间是设备本地UTC+8的归档时间，可能晚于退出通知，不用归档先后推导精确GPU命令顺序。

|时间（2026-10-17）|进程|记录|
|---|---|---|
|16:48:34|Blender，PID28301，与首轮窗口peer一致|GPU_NO_RETIRE|
|16:48:47|PICO Spatial Runtime|GPU_NO_RETIRE|
|16:49:00|PICO OpenXR Runtime|GPU_NO_RETIRE|
|16:53:09|Blender，PID31858，与第二轮窗口peer一致|GPU_NO_RETIRE|
|16:53:21|PICO OpenXR Runtime|GPU_NO_RETIRE|
|16:53:34|PICO Spatial Runtime|GPU_NO_RETIRE|

Android退出记录还显示空间环境、桌面及其它系统服务在同一时段退出，包含系统请求结束与信号9；与用户所述多应用退出相符。直接故障类别已定位为GPU命令未完成及系统恢复波及其它GPU客户端，不是仅凭窗口消失推断应用崩溃。具体哪条命令、着色器或同步导致卡住仍未确定，不能仅从NO_RETIRE归因于Blender、Zink、Turnip或固件中的某一方，也不能据此宣称宿主没有硬件能力。

在无现存Linux窗口时，经正常应用中心入口创建一次自有Blender窗口。启动前先等客户端安装索引就绪；首次索引未就绪的请求未创建窗口，不计为图形重跑。通过同窗Python控制台的独立诊断脚本读取GPU信息，再以load_ui=True、use_scripts=False加载固定牛油果工程，不修改工程或用户首选项。实际查询结果如下，映射中同时存在libgallium-26.2.2及libvulkan_freedreno；不是llvmpipe或softpipe。

|项目|真机结果|
|---|---|
|Blender|5.2.2 LTS|
|GPU backend|OPENGL|
|Renderer|zink Vulkan 1.4(Adreno (TM) 840 (MESA_TURNIP))|
|OpenGL version|4.6 (Core Profile) Mesa 26.2.2|
|Vendor|Mesa|
|当前场景引擎|BLENDER_EEVEE|
|工程读取|约0.036秒返回，后续GPU工作异步进行|

静置诊断的18个应用内采样覆盖加载后5～175秒，报告始终为同一硬件后端，宿主和Blender存活；外部48个采样覆盖启动及加载约289秒。Blender常驻内存峰值约618MiB，系统可用内存最低约1413MiB，没有本轮低内存退出记录；内核压力接口和dmesg被权限拒绝，未取得GPU专用内存或历史故障瞬时压力。该数据不支持本轮单纯CPU/RAM过载，但不能替代历史点击瞬间的负载证据，也不能排除某GPU任务过长。

实际2151×1210 Surface可见牛油果选中轮廓和Compiling EEVEE engine shaders；后续静置截图逐字节相同，最终材质画面未取得。定时采样仍响应，不能把这段静置状态写为进程崩溃；编译提示本身也不证明CPU持续繁忙。对应窗口记录448个L1呈现及1个初始L0事件，桥接中包含cpu_mmap；L1含CPU同步与上传开销，不是零拷贝，也不能把该桥接CPU工作等同为Guest软件光栅化。短fence轮询有ready及timeout，timeout本身不足以作为GPU挂起根因。

代码与一手资料区分：当前[Blender固定源码的EEVEE入口](https://github.com/blender/blender/blob/v5.2.2/source/blender/draw/engines/eevee/eevee_instance.cc)在必要着色器未就绪时显示编译提示；[着色器实现](https://github.com/blender/blender/blob/v5.2.2/source/blender/gpu/intern/gpu_shader.cc)有异步编译与完成同步。[Mesa Zink说明](https://docs.mesa3d.org/drivers/zink.html)证明其以Vulkan实现OpenGL，不证明某条工作负载在当前A840上正确。CPU Cycles与EEVEE、视口是不同路径，本工程使用EEVEE，不能以未构建CUDA等Cycles后端判断整个程序在软件渲染；切换原生Vulkan或增加Cycles后端都尚无修复依据。

PICO官方资料访问日期2026-10-18，[中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)声明覆盖PICO OS6.1；[容器生命周期与状态](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_管理-windowcontainer-的生命周期和状态.md)及[性能与调试总览](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_性能与调试_总览.md)不提供当前6.2固件GPU恢复策略的保证。多应用退出的依据来自上述本机系统记录，不从普通焦点回调文档推导。

|层级|建议|依据|
|---|---|---|
|宿主限制|待查：有权限的设备维护方导出GPU快照|两轮均生成快照，普通ADB读取被权限拒绝|
|PRoot|不改：不伪造调用或信号结果|当前没有PRoot调用错误与GPU卡住的因果证据|
|Linux公共环境|不改：保留现有硬件驱动及包完整性保护|实际renderer为Adreno840，工程读取成功|
|共享平台|待查：定位未完成批次内部指令及同步|实时记录无外部等待，GPU完成序号停在上一批|
|应用自身|待查：关联视口选择阶段与批次内操作|点击后批次含绘制与计算，尚不能指定故障指令|

前一轮历史取证达到故障类别的证据阈值后撤销了危险单击计划，通过精确windowId停止唯一自有诊断进程，确认窗口数归零、宿主PID未变；该轮前后DropBox均为9条GPU_NO_RETIRE，没有静置诊断PID。设备临时脚本、定时采样输出及本地临时探针源码已清理，忽略目录保留日志和Surface证据，原工程及用户配置未改。Blender问题保持未解决，管理员审核、完整GPU Gate和Android Release均未授予通过。

随后用户明确授权一次新的同步诊断，并约定由用户操作触发。沿用上述Debug和Guest版本，经正常应用中心入口只创建一个Blender进程；空间端初始未产生Surface，通过同一窗口的显示操作恢复，确认windowId、generation、peer与tag均未变化，没有再次启动Guest。实际2151×1210 Surface显示默认场景和启动页，原有Avocado.blend在最近文件中。本轮不注入点击或按键，不改工程、首选项、GPU保护及产品配置。

持续采集在通知用户操作前就绪：外部ADB流记录系统图形与输入分发状态、进程退出事件，轮询应用Kotlin/native JSONL、相关session输出、Blender进程状态与系统可用内存，保留GPU_NO_RETIRE与宿主退出历史基线。用户随后确认已触发，并补充最后点击在三维视图的模型或空白处；本轮仅发生一次系统故障，没有Agent注入输入、重新启动Guest或修改图形配置。原始证据与SHA-256清单仅在忽略目录`tmp/spatial-device-debug/blender-click-20261018/`。

下表统一使用设备logcat的UTC时间（2026-10-17；设备本地时间加8小时），不混用开发机采样时钟或DropBox归档时间。事后校时显示设备比开发机快约9.8秒，无法把开发机采样时间直接当作同一秒的设备事件。

|设备UTC时间|直接证据|
|---|---|
|15:50:58.525～58.622|最后一次左键按下、松开，Host去重后Guest各收到一次|
|15:50:58.573|采集到的最后一次L1呈现；不代表新GPU工作已经完成|
|15:51:07.232|Spatial报告渲染冻结，最后渲染时间不再前进|
|15:51:08.648～08.652|stabd因GPU_NO_RETIRE向Blender、OpenXR和Spatial发送SIGKILL|
|15:51:08.650|KGSL记录Blender上下文连续10000ms无进展，同时GMU报告Preemption Fault|
|15:51:08.914～09.431|SpatialStudio先记录IPC断开，随后宿主进程退出|

内核记录明确指向Blender上下文：提交timestamp=2235、sop=2235、eop=2234，说明该提交已经开始而未记录完成；同时GPU busy=99%、频率902MHz、inflight=29。紧邻日志为Adreno gen8 GMU的抢占故障，随后其它空间GPU上下文也无进展；两者是同一故障窗口的事实，尚不能确定哪个先造成另一个，也不能把busy=99%单独解释为正常高负载。系统恢复服务明确发出信号9，解释了多个应用同时退出；不是依据单个EXIT_SELF记录作判断。

故障前91个宿主/Blender同存活采样中，系统可用内存最低约1.11GiB；末6个采样仍约2.84～2.91GiB，Blender常驻内存峰值约658MiB，后段有约256MiB换出。没有把缓存或VmSize当作实际常驻内存；这些数据不支持本次因内存耗尽而批量退出，明确退出原因来自GPU恢复信号，仍不能排除过长或错误的GPU任务。最后一次点击按下和松开均只向Guest投递一次，不支持该次被重复投递，但不据此授予完整输入矩阵通过。

DropBox从9条增至13条，新增Blender及相关系统GPU进程记录；进程事件独立确认同秒多进程退出。系统持久化了约7MB的KGSL快照，普通ADB读取持久文件及sysfs快照均被权限拒绝，devcoredump临时data已不存在；未取得快照内容或具体着色器、GPU指令，不能宣称指令级根因已定位。Android自动恢复宿主Activity的进程重建来自系统日志，Agent没有重开Blender。外部采集在旧宿主退出后继续约75秒，结束后确认Blender进程已不存在。

静态核对固定Mesa26.2.2官方源码与[Turnip调试说明](https://docs.mesa3d.org/drivers/freedreno.html#gpu-hang-debugging)：KGSL队列创建使用默认上下文类别及抢占样式，故日志ctx_type=unknown不表示软件渲染；是否需要不同提交或抢占契约仍待验证。官方文档列出preempt_optimize，但该版本的tu_autotune仅在可直接选择性能计数器时支持此项，KGSL设置is_perf_cntr_selectable=false，因此不能把该环境变量当作当前可用修复。官方RD采集入口也不能直接套用DRM/MSM前提；KGSL路径的具体捕获能力须单独核实。优先方向是视口选择/重绘提交、Zink/Turnip同步及KGSL抢占兼容，尚无依据修改Blender为“开启硬件渲染”、关闭系统恢复或加入软件回退；产品补丁及原故障复验均未完成。

### 独立实时采集链准备

2026-10-18，继续实施GPU故障定位，沿用Debug1.0.44、Blender5.2.2-1及Mesa26.2.2/gpu-rev-17。新增[scripts/gpu-trace](../../../scripts/gpu-trace/README.md)作为独立诊断工具，使用固定Mesa归档头文件、项目ARM sysroot及glibc工具链构建，不修改Blender二进制、Mesa源码或制品、APK、应用中心清单和正常启动配置；依赖的[Khronos Loader接口](https://github.com/KhronosGroup/Vulkan-Loader/blob/main/docs/LoaderLayerInterface.md)已核对，实际采用接口版本2。没有安装隐式层，诊断环境只随本次Guest进程生效。

采集库串联Vulkan命令缓冲区编号、部分绘制/查询/屏障计数、提交与等待开始/结束，以及KGSL上下文、提交timestamp、同步依赖和现有查询的完成进度；同线程嵌套编号把Vulkan提交关联到KGSL。Blender脚本仅添加视口CPU阶段与硬件后端心跳，不执行操作器、注入输入、改首选项或读取工程正文。每类JSONL最多3个约4MiB轮转文件；同步写入及CPU回调会扰动时序，未覆盖的API不能当作零工作量，没有命令、着色器或纹理正文，仍不能仅凭这些元数据确定具体GPU指令。

主机检查通过参数及返回值透传、错误码保持、不可读ioctl参数、未支持入口返回NULL、命令关联、私有输出拒绝和三文件轮转；ARM Guest无GPU自检确认PRoot中可读取同进程参数。首次正常启动因诊断层接口协商错误而只取得KGSL数据，已修正接口版本与全局函数查询，先用无GPU命令的实例/枚举探针核实实际加载，再精确停止唯一自建默认场景窗口并启动最终采集版本。该次补验针对诊断工具自身，不是再次复现牛油果；原始快照及系统GPU保护保持。

最终真机Blender进程同时记录vulkan_instance及vulkan_device；正常启动的32次Vulkan提交全部关联到KGSL，全部argReadable=1且提交返回成功，原有进度查询与等待可见。定时心跳持续报告OPENGL、Zink/Turnip/Adreno840及BLENDER_EEVEE，实际1920×1080 Surface显示默认立方体、相机与灯，非黑帧；只验证Android Surface像素，不代替头显最终合成。诊断入口沿用单PRoot、单Smithay与用户身份，但绕过普通应用音频启动约束；原故障Surface为2151×1210，不能以当前默认场景和几何下未失败推定问题已修复。

用户明确授权新增一次手动触发后，重新确认相同Blender进程、有效Surface及外部采集在线；该次触发及后续取证现已完成，结果见下节。原始证据仅在忽略目录`tmp/spatial-device-debug/gpu-trace-20261017163952/`，诊断库不进入应用供给。

### 实时采集定位到未完成提交

2026-10-18本地时间，沿用上述Debug、Blender及GPU版本；用户在原窗口加载牛油果并手动触发，Agent未注入点击或按键。下表统一使用设备UTC日期2026-10-17，不与开发机接收时间混排；开发机时钟约慢9.8秒，资源记录同时保留设备时间。诊断窗口初始Surface为1920×1080，原先无进程内采集的故障为2151×1210；本轮复现说明故障也能在当前诊断配置出现，不代表所有尺寸或正常商店入口已验证。

|设备UTC|证据|
|---|---|
|17:01:27.046|Blender加载完成标记，场景为BLENDER_EEVEE|
|17:02:50.645|KGSL序号1961提交；之后的完成查询证明该批已完成|
|17:02:52.857／52.954|故障前最后一次左键按下／松开，Guest各接收一次|
|17:02:52.962|Vulkan提交29370与KGSL上下文72、序号1962关联，两个接口均返回成功|
|17:02:52.963～17:03:02.968|已有完成查询持续返回1961，未到1962|
|17:03:02.968|内核报告该上下文10000ms无进展，同时GMU抢占故障；系统恢复结束Blender及空间运行时|

外部采集完整保留1962组Vulkan和KGSL提交开始／结束，全部成功、全部可读参数且逐组关联，无无效JSON行。最后提交的Vulkan调用耗时约0.211ms；这只证明提交接口返回，不证明GPU完成。其后上下文72的98,667次已有完成查询均成功返回retired=1961，覆盖约10秒；内核同时给出submitted=1962、sop=1962、eop=1961，支持新批次已经开始而没有完成。GPU busy=99%、频率902MHz、inflight=27，仍不能单靠忙碌率区分过长任务与死锁。上一批完成排除了“所有提交都未执行”的解释。

最后提交的元数据如下；命令缓冲区编号由诊断层生成，计数只覆盖已拦截入口，不代表完整GPU工作量。

|批次内对象|绘制|计算分派|屏障|图像读回／查询|
|---|---|---|---|---|
|命令缓冲区29295，先提交|0|0|6|0／0|
|命令缓冲区29294，后提交|1|3|41|0／0|

提交的两个Vulkan批次等待信号量均为0，第二批只发出1个信号；KGSL同步依赖数也为0，因此降低了本次提交等待外部信号未到的可能性。内部屏障、命令处理器等待、着色器行为、资源依赖及抢占问题仍未排除。上一条已完成的1961也记录1次绘制和3次计算，不能凭相同数量指定哪个调用有错，或宣称任务负载很轻；当前没有每条命令的顺序、分派规模、管线编号或GPU执行位置。

固定Blender源码的[选择结果读取](https://github.com/blender/blender/blob/v5.2.2/source/blender/draw/engines/select/select_instance.hh)包含存储屏障、异步读回与读取；选择片元通过32位原子操作写选择结果。结合三维视图点击，选择路径是后续关联重点，但现有元数据尚未直接映射到该函数或某个着色器。下一步诊断目标是为最后批次补充有序API元数据和受限的静态阶段标记，区分绘制、3次计算及屏障，再按实际责任修复Blender或Zink/Turnip；在取得该证据前不增加全局flush、修改抢占策略或关闭保护。若需要GPU指令级快照，应由具备权限的设备维护方导出，本轮普通ADB读取约7MB的新快照仍被拒绝，不继续重复尝试同一权限边界。

故障前最后资源采样为17:02:59.337，宿主和Blender均在，系统MemAvailable为2,818,064KiB，约2.69GiB。该轮没有独立采集Blender常驻内存峰值，不能套用前轮658MiB；明确退出链仍为GPU恢复而非内存耗尽。DropBox从13条增至17条GPU_NO_RETIRE；宿主进程由Android自动重建，Agent未重开Blender。外部采集在旧宿主退出后继续约75秒完成，之后确认无Blender进程，逐字节核对设备残留GPU及视口日志与开发机副本一致，再精确删除两次自建诊断缓存目录；原工程、用户配置和共享环境保留。

忽略目录内保留`capture-verification.json`、`key-gpu-evidence.jsonl`、`last-submit.json`、`cleanup-verification.json`及原始系统／进程／资源／轮转日志，SHA-256清单用于后续复核。新增的一次故障授权已使用，不自动扩展触发次数。当前定位到未完成提交及其命令缓冲区，尚未定位具体指令或确认责任层；产品修复、原故障修复复验、完整GPU Gate及Android Release均未完成，应用保持unverified。

---

[前篇：Zotero 总线、窗口与退出](browser.md) · [后篇：Blender 重放、GPU 恢复与下架](replay.md)
