# Electron 批量适配与性能边界

[应用与系统工具](README.md)

> 更新：2026-10-12；范围：现有证据、固定版本源码和供给制品静态核对；候选未做真机性能验证。

## 结论与问题边界

当前PRoot路线仍有可评估的共享适配入口，但不能承诺原样安装海量Electron应用就有流畅GPU和硬解。建议先验证原厂Electron的Wayland EGL窗口路径，再评估按ABI提供Host硬解的libffmpeg，最后才考虑按运行时版本维护定制Electron。可复用的单位是显示协议、媒体ABI和运行时版本，不应为每款业务应用复制Chromium补丁。

2026-10-12用户报告当前已安装VS Code加载慢、操作卡顿，打开测试视频也卡顿；这是用户观察，尚无本轮分段计时、实际GPU/解码器或视频编码核验，不能将三个现象统一归因为PRoot或软件解码。既有供给锁为code1.140.0-7、启动profile为vscode-wayland-v3；本轮没有重新核验设备安装状态，不把供给锁当作现场版本证明。问题记录为P6.3-024-I06。

本轮不修改Chromium、VS Code、PRoot、Mesa、启动参数、应用供给或设备状态，不构建安装APK，不开启诊断端口和测试窗口。Chromium有并行工作，其当前配置只作阅读时的证据快照，不接管其优化任务。Android Release不在本轮范围；下列验证均为后续Debug候选，未执行。

## Chromium 已有适配及能否复用

读取时商城供给为153.0.8010.36-4/r12，采用r9 Host v2视频后端；依据为[源码与构建说明](../../../AppCenterServer/apps/chromium/patches/README.md)、[商城交付](../../evidence/browsers/frames.md#chromium特供版商城供给与硬解完成)及[当前页面卡顿](../../evidence/browsers/video.md#chromium小红书视频卡顿待定位)。

| 适配 | 实际解决的机制 | Electron复用范围 |
|---|---|---|
| 独立VideoDecoder接入Host v2 | 绕开GPU解码工厂前置，将真实MediaCodec输出交付普通内存VideoFrame | 需要将消费者移植到对应Electron内嵌Chromium，原厂Electron不会自动调用 |
| 背压、EOS、flush、generation及8槽所有权 | 保持跨Host/Guest解码事务和帧生命周期正确 | 协议与状态机经验可复用，C++接口仍需按版本匹配 |
| 软件不透明纹理重采样 | 降低限定颜色、裁切及变换条件下的软件视频绘制开销 | 属于Viz/Skia源码实现，不能由系统FFmpeg或启动参数提供 |
| 绘制块诊断快照门控及消费者构建配置 | 减少特供构建中的额外诊断与开发断言开销 | 不能推导原厂Electron具有相同开销，须核对厂商构建 |
| 共享分数缩放协议 | 避免部分客户端按更高整数密度绘制后再缩小 | 可惠及支持该协议的客户端；不能假设所有Electron版本支持 |
| 既有窗口全屏、透明输出和Mesa修复 | 维护共享窗口与真实GPU消费者合同 | 属于平台共享修复，不等于Electron已启用GPU |

浏览器硬解与页面GPU合成是两件事。现有Chromium通过QTI硬件解码，但输出仍CPU I420复制，页面仍SoftwareRenderer及L0 wl_shm；4K60同版软/硬解送合成中位数52.63/52.41次每秒，Guest CPU约2.01/0.99核，未证明显示帧率收益。来源见[同版对照](../../evidence/browsers/frames.md#最新r9与host播放器4k60软硬解复测)。这些旧r9计数不能当作当前r12或VS Code成绩。当前软件背景滤镜慢帧另有直接证据，因此只加硬解无法解决所有动画和交互卡顿。

## VS Code 静态核对带来的新入口

读取[锁定版本](../../../AppCenterServer/apps/vscode/versions/1.140.0-7.json)及其项目内stage。微软主ELF为216272184字节，SHA256为3000558521bd2a69d27f7635a2f7ab19496202ebe2c129ba06074fd760b38e3b，符合版本锁；本轮确认它动态依赖libffmpeg.so，RPATH为$ORIGIN，并从该库导入avcodec_find_decoder、avcodec_send_packet、avcodec_receive_frame及av_frame_alloc。随包libffmpeg.so为2163024字节，SHA256为24cba20c9c2b0ed6ef059313a22f22ff912e1dacf19ef845d198d03fe0934888，提供对应动态符号。该核对是主机供给制品证据，不是设备实际库映射证据。

主ELF中包含43.7.3与150.0.7871.250版本字面值；固定VS Code源码的[.npmrc](https://github.com/microsoft/vscode/blob/07f806f999227108933c2e30515b26eecc1fda74/.npmrc)指定Electron43.7.3及微软build15386805，Electron该标签的[DEPS](https://github.com/electron/electron/blob/v43.7.3/DEPS)指定Chromium150.0.7871.250。VS Code[构建入口](https://github.com/microsoft/vscode/blob/07f806f999227108933c2e30515b26eecc1fda74/build/lib/electron.ts)支持微软专用Electron制品来源；相同Electron版本号不保证微软制品与上游官方发行字节及补丁集相同。

当前[VS Code补丁](../../../AppCenterServer/apps/vscode/patches/README.md)只修改WSL信息来源和CLI已知选项表，保持主ELF；GUI/CLI使用已接受的no-sandbox及Wayland、ANGLE/gles、disable-features=Vulkan。最后一项关闭Chromium的Vulkan功能，不关闭Zink底层Turnip Vulkan。参数存在不证明GPU初始化成功，本轮没有取得VS Code GPU状态。

Electron43.7.3的[发行构建配置](https://github.com/electron/electron/blob/v43.7.3/build/args/release.gn)明确使用共享FFmpeg库，并采用官方优化构建；不能将特供Chromium非官方构建的开发断言问题直接套用到VS Code。stage包含21个.node文件条目，其中包括其它平台及重复副本；该数量不代表运行时全部加载，但足以说明替换整套运行时必须核对原生模块，不能只保留JavaScript文件。

## 候选一：原厂 Electron 的 Wayland EGL GPU 路径

已有Chromium多进程GPU失败证据涉及DRM render node拒绝、无可用GBM及GPU侧缺少浏览器WaylandConnection；见[当前GPU边界](../../evidence/browsers/chromium.md#chromium-启动配置与-gpu-实现)。但固定Chromium150源码还保留另一条真实路径：有WaylandConnection时，GLOzoneEGLWayland使用该连接的native display，CreateViewGLSurface可创建wl_egl_window和GLSurfaceWayland；没有连接时才依赖其它显示初始化，而surfaceless presenter及NativePixmap支持仍要求GBM。来源为[WaylandSurfaceFactory](https://github.com/chromium/chromium/blob/150.0.7871.250/ui/ozone/platform/wayland/gpu/wayland_surface_factory.cc)。

同版[GpuInit::InitializeInProcess](https://github.com/chromium/chromium/blob/150.0.7871.250/gpu/ipc/service/gpu_init.cc)使用Ozone single_process初始化；[BrowserMainLoop](https://github.com/chromium/chromium/blob/150.0.7871.250/content/browser/browser_main_loop.cc)识别in-process-gpu；[OzonePlatformWayland](https://github.com/chromium/chromium/blob/150.0.7871.250/ui/ozone/platform/wayland/ozone_platform_wayland.cc)将自身WaylandConnection交给GPU surface factory。另有[Skia GL输出路径](https://github.com/chromium/chromium/blob/150.0.7871.250/components/viz/service/display_embedder/skia_output_surface_impl_on_gpu.cc)，不只存在GBM buffer queue输出。

据此推断，临时对照--in-process-gpu并保留现有ANGLE/gles，可能让原厂Electron使用项目已验证的fd-less Zink/Kopper→Turnip→Wayland路径。这是源码支持的待验证候选，不能报告GPU可用：厂商参数处理、初始化顺序、GL扩展、SharedImage内部纹理、线程轮询、窗口交换和实际性能仍可能失败。Electron命令行文档没有将此开关列为稳定产品契约，必须按二进制实测是否生效，不全局注入。

此开关针对GPU宿主位置，不要求将renderer、Node或全部应用合并成一个进程，也不改变单PRoot/单Smithay。它会失去独立GPU进程的崩溃边界，线程及上下文丢失行为须另验；即使VS Code已经接受no-sandbox，也不能自动将新的进程配置作为全部应用的默认降级。先在独立诊断配置验证，成功后再评估产品适用范围。

即便普通页面GPU成功，SupportsNativePixmaps仍可能为false，标准平台硬解仍有独立GBM/导入前置条件；不能声称这一开关同时解决V4L2/VA-API。也不使用--single-process、忽略GPU黑名单、SwiftShader或软件输出冒充GPU达标。现有L1 GPU copy可作为实际输出路径，G4/L2不可用不意味着必须软件绘制全部页面；[GPU 导入边界](../../evidence/baseline/gpu.md)保持。

## 候选二：按 FFmpeg ABI 提供共享硬解库

这是与原版ALARM Chromium静态媒体栈不同的入口：针对动态加载libffmpeg.so的Electron，将真实Host codec消费者放在匹配的开放媒体库内，保留业务资源和主ELF。闭源业务代码本身不阻止这条技术路线，但并非所有厂商都使用可替换的共享库。目标是维护有限的ABI构建组并由供给工具选择已验证组合，而非对每款应用写一套媒体源码补丁。

不能直接用系统FFmpeg、Android Bionic库或现有h264_v4l2m2m代替随包libffmpeg.so。固定Chromium150的[FFmpegVideoDecoder](https://github.com/chromium/chromium/blob/150.0.7871.250/media/filters/ffmpeg_video_decoder.cc)按codec ID选择解码器，安装自有get_buffer2，接收时从frame->buf[0]取自有opaque并要求三平面CPU数据。因此“编译了V4L2解码器”不等于默认被选择，直接返回AV_PIX_FMT_DRM_PRIME或自建AVFrame内存也不满足此消费者合同。

可行性候选是从匹配的Chromium FFmpeg源码及厂商配置构建兼容库，在H.264选择/实现层接入真实Host v2；必须调用消费者的get_buffer2并按其stride写入真实YUV帧，保留AVBuffer引用、opaque、PTS、crop、颜色及flush/drain语义。实现位置是开放媒体库的解码后端，不按应用名称返回不同结果，不伪造内核V4L2设备，也不把Host CPU传帧称为零拷贝。正式选型前须核对完整符号、AVCodecContext/AVFrame布局、额外Chromium补丁、codec配置和加载路径；只比较avcodec_version或Electron主版本不足以证明兼容。

首轮限定H.264 8bit SDR和已有Host支持范围；原厂音频、解复用及其它解码行为保留。不支持的流明确走已声明软件回退或失败；已经开始的有状态流不能在失去参考帧后随意切换后端，应在正确重置或关键帧边界恢复。必须保留超时、两连接预算、异常长度和真实错误传播，不能将Host阻塞引入UI线程。

该路径可能降低视频解码CPU，不能改善普通HTML/CSS合成、JS主线程或启动文件访问，也不直接覆盖独立VP8/VP9/AV1、WebRTC、DRM/CDM或厂商自有播放器。Chromium上层仍可能报告FFmpegVideoDecoder和非平台解码属性，不能改名字或布尔值冒充成功；需由实际Host硬件身份、唯一PTS、真实画面和CPU/呈现对照证明后端。此处诚实报告实现层和复制成本，不声称完整媒体Gate通过。

由于主ELF使用$ORIGIN RPATH，不能假设全局LD_LIBRARY_PATH就能接管。适配应采用版本化供给中的应用私有匹配库，记录原文件与新文件hash；不覆盖系统库、已有设备包或并行工作。当前未生成或替换任何库。动态依赖只证明入口存在，尚未证明兼容库可构建、解码或流畅。

## 候选三：按精确版本维护 Electron 运行时

如果原厂窗口GPU路径不可达，或需要正式VideoDecoder、页面GPU输出及媒体元数据合同一起调整，可以将必要消费者改动集中到Electron运行时，按精确Electron/Chromium/Node/V8及厂商补丁版本构建。一次运行时修复有机会服务多个相容业务应用，无需获得这些业务应用源码；但它是“少量版本组复用”，不是“全部软件共用一个Electron”。

Electron[打包规范](https://www.electronjs.org/docs/latest/tutorial/application-distribution)允许运行时承载resources/app或app.asar，说明业务资源与运行时存在分离边界。仍须保持配套pak、ICU、V8快照、ANGLE和FFmpeg库，不能只替换一个主ELF或用Chromium chrome承载Electron程序。保留resources路径、argv、execPath、应用身份、更新器和Node子进程语义；厂商自有完整性检查、私有运行时API或原生模块不兼容时，该组不能批量替换。

Electron[原生模块文档](https://www.electronjs.org/docs/latest/tutorial/using-native-node-modules)说明其原生ABI有专门要求；Node-API能缩小部分ABI约束，但不覆盖依赖Node/V8或外部库的模块，见[Node-API稳定性边界](https://nodejs.org/api/n-api.html#implications-of-abi-stability)。没有模块源码时，ABI不匹配不能靠统一运行时强行修复。应先选精确版本、配套厂商补丁和相同编译ABI，不主动升级业务应用的Electron主版本，不删除fuse或完整性检查凑兼容；[Electron fuses](https://www.electronjs.org/docs/latest/tutorial/fuses)说明这些开关属于构建时运行契约。

适配注册应按稳定runtime ID、主ELF/共享库hash和架构确定，不按窗口标题或名称推断能力；保留未改原厂组合及明确失败。只有同一组的两个独立业务应用通过正常入口、真实GPU/媒体和原生模块检查，才将该组纳入可复用适配范围。其它版本、只提供x86原生模块、厂商深度定制及没有可替换边界的应用分别评估，不能统计为已覆盖。

## 启动慢与 PRoot 的分层判断

PRoot在同架构上不是CPU指令模拟器，文件路径、权限语义与系统调用跟踪仍有开销；Electron/Node加载大量资源、模块及项目watcher时可能放大这一成本，但当前没有VS Code因果计时。项目固定PRoot5.1.107.90-sd1，既有[运行时基线证据](../../evidence/baseline/proot.md)确认process_vm与seccomp_filter；[RuntimeSupervisor](../../../SpatialStudio/runtime-supervisor/src/main/kotlin/com/zkwz/spatialstudio/supervisor/RuntimeSupervisor.kt)默认noSeccomp=false，不能未经核验建议“打开seccomp加速”作为新修复。既有保护语义补丁不为性能而撤回。

先把加载、编辑器绘制、扩展/LSP和视频拆开。VS Code官方[性能诊断](https://github.com/microsoft/vscode/wiki/Performance-Issues)提供Startup Performance、进程状态及临时禁用扩展对照；禁用扩展只用于独立诊断，不作为产品删除功能。检查数据所在Guest私有存储或Android共享存储、实际文件调用次数、冷/热启动、字体缓存和重复服务失败，取得耗时占比后再判断公共修复。纯JS计算、软件滤镜或Host调度占主导时，优化PRoot路径翻译不会解决它们。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：保留真实UID与已证DRM、隔离边界 | Host硬解可用，Linux原设备及namespace仍受限 |
| PRoot | 待查：统计当前启动的跟踪与文件访问成本 | 原生ARM执行且已有seccomp加速，无VS Code分段数据 |
| Linux公共环境 | 待查：核对实际GPU库、资源位置和重复服务失败 | 当前只有供给制品及旧项目运行证据 |
| 共享平台 | 待查：验证EGL窗口及匹配媒体ABI的共享入口 | 上游分支与VS Code动态符号存在，运行收益未证 |
| 应用自身 | 不改：先区分扩展、JS和绘制责任 | 本轮仅有用户卡顿报告，未定位业务代码缺陷 |

## 验证顺序、成功证据与停止线

1. 先取得当前VS Code版本、真实库映射、正常入口argv、GPU特性及首次GPU失败原因，核验测试视频codec。复用一个窗口分别记录启动、编辑滚动和视频；仅保存计数、时间、后端与版本，不保存文件、页面和输入正文。GPU状态可参考Electron[app API](https://www.electronjs.org/docs/latest/api/app)，但闭源应用未暴露此API时不能假设renderer DevTools可直接调用主进程app。
2. 先做独立GPU候选而非完整运行时重编：保留原厂业务资源及接受的沙箱配置，只改变in-process-gpu这一因素，使用自有profile且核对实际进程拓扑。基线及候选各一次，顺序开窗、最多同时一个测试窗口；若现有进程仍在运行会复用旧参数，先核对身份，不能以命令已发出认为开关生效。GPU初始化失败、无实际Surface或发生崩溃后停止该候选，不批量追加参数。设备操作预算遵守[scripts规范](../../../scripts/AGENTS.md#真机验证次数与窗口预算)。
3. GPU成功须同时取得真实Turnip/Zink/ANGLE、GPU合成状态、实际输出像素及编辑滚动/动画改善；核对fractional scale、resize/recreate、输入和关闭。保留相同窗口尺寸、内容及PICO共存负载，不用降低分辨率、关闭动画、固定后台可见性或关闭frame callback提高统计数字。60Hz工作流比较16.67ms预算、P95及交互延迟，独立帧反馈与实际画面对应；头显最终体验独立确认。
4. 视频库候选先做匹配ABI和消费者帧池合同检查，再在未改主ELF的单个VS Code窗口消费固定H.264素材。取真实Host硬件身份、唯一PTS、软硬回退、CPU及送合成/呈现分别计数；seek、暂停、EOS和关闭成功后，选择第二个匹配ABI的独立Electron应用确认复用。原厂组合保留，结束精确清理临时profile、库覆盖及诊断端口。
5. 只有前两条小候选无法满足且已取得具体阻断，才决定定制Electron运行时。若两个同组应用无法保持原生模块和真实GPU合同，停止该版本组的批量承诺，不按应用逐个降保护。现有AVF演示只证明受保护Microdroid及自有代码通信，完整Linux/GPU/媒体未证，不能把换VM当作现成性能解法；见[AVF范围](../../evidence/runtime/recovery.md#avf受保护虚拟机最小演示)。

本轮完成资料与静态机制调研，VS Code卡顿仍待定位。最小下一步是验证原厂VS Code的GPU窗口候选，同时测启动阶段；libffmpeg共享适配为视频专项候选。大多数Electron是否可批量流畅运行，须以多个真实运行时组和独立应用的结果决定，当前不能给出覆盖率或收益倍数。

