# Chromium 启动、沙箱与图形（1）

[浏览器与网页视频](README.md)

## Chromium 网页视频全屏立即退出

2026-10-07，PICO Swan、Android 16/API 36、PICO OS 6.2.0；Debug客户端1.0.6，Chromium 153.0.8010.36-1，Smithay 0.7（仓库锁定a166cf4c及已有补丁）。用户报告哔哩哔哩视频点击全屏立即回到普通网页。停止线为确认协议原因、修复同一空间平面的全屏状态、验证实际网页及共享窗口回归，不扩张GPU、硬解或PICO Full Space能力。

官方依据为[Smithay XdgShellHandler](https://smithay.github.io/smithay/smithay/wayland/shell/xdg/trait.XdgShellHandler.html)及[上游实现](https://smithay.github.io/smithay/src/smithay/wayland/shell/xdg/mod.rs.html)。本地锁定版本的`XdgShellState::new`默认声明Fullscreen能力，而`fullscreen_request`默认仅调用`send_configure`、不设置Fullscreen，`unfullscreen_request`为空。本项目此前没有覆盖这两个回调，普通窗口状态回执与客户端全屏请求冲突；这是共享合成器的功能缺口，不能按网站或浏览器特判修复。

通用处理现明确设置/清除Fullscreen并立即发送、flush configure；尺寸使用窗口现有逻辑内容区域，保留用户空间平面大小。resize、可见性及Surface重建沿用同一Smithay状态；进入/退出不创建新PRoot、合成器或PICO容器。`window_fullscreen_configure`只证明服务端回复，网页DOM与实际Surface像素另验。

|检查|当前证据|
|---|---|
|构建与主机|Debug构建、370项现有JVM测试结果及模块边界通过；100项Rust主机workspace测试与fmt通过，含63项window-model。没有把Android compositor的主机排除项写为单测通过|
|真实网页按钮|独立临时Chromium profile打开哔哩哔哩视频，按实际Surface截图确认全屏按钮位置，再经精确windowId注入点击；网页`document.fullscreenElement`进入全屏，后续独立复验连续16秒为真且播放时间推进|
|进入/退出|同一真实网页两轮进入/退出及第三次进入，DOM状态均匹配；不只观察服务端日志|
|缩放与重建|全屏中将内容Surface调至1400×900，重建Activity/Surface后仍为全屏；后续三次间隔采样共约36秒，视频时间18.8→30.8→42.8秒且未暂停|
|真实像素|重建后PixelCopy为1400×900，视频占当前窗口内容区域、地址栏/标签栏/网页侧栏隐藏；Chromium既有不支持启动标记提示条仍可见。PixelCopy不证明最终头显合成或空间位置|
|协议回归|`guest-window-probe fullscreen`每次重复两次相同请求；最终Debug完整矩阵64/64通过，184.5秒；含客户端实际接收/ack、重复请求、两轮进入/退出、Surface前后像素及尺寸严格一致、Turnip/Zink L1、parent/popup/subsurface和关闭两轮循环|

全屏回归另发现透明边缘的重复呈现问题：1920×1080静态四象限探针重复两轮配置时，前后Surface尺寸和全部RGB通道一致，只有圆角16px范围内7个像素的alpha变化1～3；原生全帧hash和PNG签名因此变化。最终FBO→EGL Surface的blit此前没有透明clear，alpha混合沿用旧swapchain内容；修复为每次最终blit也全窗透明clear。依据[EGL 1.5 §3.10.1](https://registry.khronos.org/EGL/specs/eglspec.1.5.pdf)，未声明保留的swap后缓冲不能依赖旧内容；前后实际像素检查保留严格签名，不增加容差，也不修改原有方向/GPU断言。该边缘问题与缺失Fullscreen回执是两处独立缺陷，补齐最终blit透明clear后，PixelCopy前后差异为0像素，完整64项回归通过；最终回归结果见上表。

本轮Debug同签名覆盖安装，无卸载、数据清除或rootfs重装。临时profile仅用于诊断，已关闭独立浏览器进程并删除profile；临时ADB forward已移除，调试端口随该进程关闭。截图、DOM状态样本及日志只留在忽略的`tmp/chromium-fullscreen/`和`tmp/spatial-device-debug/`，不提交页面正文或设备枚举。

未证明：头显实体鼠标/手柄多次点击、持续长时间播放与最终PICO合成、其他网站/应用的全屏、Chromium GPU/硬解及Release。本轮不改Chromium已记录的L0/GPU/沙箱限制。



Release smoke仅检查targetSdk、arm64、非DEBUGGABLE与无probe receiver等静态边界；用户仍须佩戴头显点击视频全屏，观察保持播放、退出、缩放及窗口重建。该Release流程本轮未运行。

## Chromium 启动配置与 GPU 实现

当前有效供给为Chromium特供版`153.0.8010.36-2`，默认r9，应用中心入口`chromium-spatial-codec-r9-v1`使用标准`/usr/bin/chromium --no-sandbox`包装器，保持原`chromium-host-codec-r2`登录profile；Debug1.0.18已通过签名事务更新。原官方`153.0.8010.36-1`仅作为软件解码基线，不再是当前商城版本。设备缺少普通UID可用的user/PID namespace，浏览器内部沙箱关闭；Android UID/SELinux隔离仍有效。硬解完成范围及标准包摘要见[商城交付](frames.md#chromium特供版商城供给与硬解完成)。

受管启动参数为原生 Wayland、`--use-gl=angle`、`--use-angle=gles` 和 `--disable-features=Vulkan`。这些参数只选择浏览器的显示后端，不伪造 GPU 能力。Guest 的 Turnip/Zink L1 共享窗口路径已经可用，但浏览器多进程 Wayland 窗口 GPU 仍需要真实 GBM/DRM 设备和 GPU 侧 Wayland 连接；目标设备的 DRM render node 打开被拒，Mesa 设备枚举也没有可用 GBM 设备。因此浏览器 GPU 进程初始化失败，窗口使用软件呈现。共享窗口 GPU、浏览器窗口 GPU 和视频解码是三个独立能力，不能由其中一个能力推导另外两个。

Chromium 153 的上游实现可参见 [Wayland 平台初始化](https://raw.githubusercontent.com/chromium/chromium/153.0.8010.36/ui/ozone/platform/wayland/ozone_platform_wayland.cc)、[Wayland SurfaceFactory](https://raw.githubusercontent.com/chromium/chromium/153.0.8010.36/ui/ozone/platform/wayland/gpu/wayland_surface_factory.cc) 与 [VA-API 封装](https://raw.githubusercontent.com/chromium/chromium/153.0.8010.36/media/gpu/vaapi/vaapi_wrapper.cc)。这条证据说明缺少的是标准设备和权限契约，单独修改 EGL 参数或 Chromium 启动开关不能补齐它。

### Chromium 视频硬解接入条件

目标设备 Host 侧的 Android MediaCodec 可以输出硬件 H.264，但原版 Chromium 在 Linux 上寻找的是 VA-API、V4L2 或 DRM/GBM 媒体路径。Guest 没有可用的 `/dev/video*`、DRM render node 和 VA display；PRoot 的 Guest UID 也不能把 Android MediaCodec API 直接变成 glibc 进程可见的 Linux 驱动。当前共享 Host MediaCodec 桥是私有 Unix socket、CPU I420 复制协议，只被已明确接入的消费者使用，不能通过 `--enable-accelerated-video-decode`、libva 配置或普通环境变量让官方 Chromium 使用。

一次性 Debug 真机验证使用设备本地公开 H.264 High 1920×1080、60 fps 文件 `bbb-1080p60-60s.mp4`，通过应用中心正常入口在官方 Chromium 内打开；没有使用哔哩哔哩作为这次编解码测试。Surface 为 1141×1273，视频无错误，Chromium Media 事件报告 `FFmpegVideoDecoder`，`kIsPlatformVideoDecoder=false`。30 秒墙钟区间内解码计数为 874 帧，约 29.1 fps，丢帧 102；`requestVideoFrameCallback` 回调计数为 151，视频时间推进约 14.62 秒。源文件预期为 60 fps，因此软件路径未达到源帧率；回调数与解码计数属于不同统计边界，不能相加作为总帧数。该结果同时显示软件呈现/排队存在额外压力，但不能把所有丢帧单独归因于驱动。

本地证据保存在忽略目录 `tmp/stock-chromium-local-test.json`；测试窗口、临时 profile、flags 和媒体副本均已清理。没有为了这次判断重复开设视频窗口，也没有再用网站码流推断设备硬解能力；网站编码会随内容协商变化，不能作为固定性能基准。

|层级|当前结论|处理范围|
|---|---|---|
|宿主与权限|受限|Android MediaCodec 可用，但普通 Guest UID 没有 Linux VA-API/V4L2/DRM 设备合同；不伪造权限或设备节点|
|PRoot|保持现状|不把 fake UID 或系统调用翻译当成硬解驱动，不吞掉真实拒绝|
|Linux 公共环境|保持现状|Turnip/Zink 只负责图形，不承担视频解码队列；Mesa/ANGLE 参数不能替代媒体接口|
|共享平台|可评估的平台任务|若要跨应用复用，应建设 Host-backed 的标准 VA-API/V4L2/DRM 适配器，定义缓冲、同步、重置、错误和权限语义后再验证真实出帧|
|应用自身|原版可用但硬解受限|官方 Chromium 保持原包和 FFmpeg 软件回退；不在应用配方中加入专用解码源码|

标准Host-backed适配器只有与消费者已编译的后端、设备发现和帧内存合同一致时才能复用；2026-10-10核对固定ALARM Chromium 153.0.8010.36-1配方，其关闭VA-API并启用V4L2，因此通用libva后端不能直接服务该官方包。此为官方构建资料结论，运行时后端可达性尚未新增真机验证，来源与分步决策见[标准硬解规划](../../research/apps/linux-standard-video-decode-plan.md)。较轻量的 GStreamer/FFmpeg 插件只能覆盖明确支持插件选择的应用，Chromium 的媒体实现是嵌入式的，仍需标准接口被其探测并正确消费。已立项P6-019并完成接口规划，下一步先核对固定包设备/输出合同，再做单一Host-backed出帧探针；取得标准语义、合法GPU内存与真实60fps证据后再决定接入，不修改Mesa或编译Chromium来绕过前置条件。

Android MediaCodec 的稳定接口范围见 [Android NDK stable APIs](https://developer.android.com/ndk/guides/stable_apis)；Linux VA-API 后端契约见 [libva `va_backend.h`](https://github.com/intel/libva/blob/master/va/va_backend.h)，GStreamer 插件能力声明见 [GStreamer element checklist](https://gstreamer.freedesktop.org/documentation/application-development/appendix/checklist-element.html)。这些资料支持“标准共享适配器可复用”的方向，但不证明当前设备已经具备该适配器。

Android Release 不在本轮范围。

## 无root条件下的Chromium最小接入关口

2026-10-10按用户明确边界执行：单一SpatialStudio及其Guest、普通应用UID、无root、不改固件/内核/SELinux/设备权限、不改固定官方Chromium153.0.8010.36-1源码、包和启动契约。本轮先核对上游固定版本，再构建自编译无窗口消费者检查必要初始化接口；不安装APK、不运行Chromium或重复既有GPU/DRM拒绝检查，不把接口元数据检查当硬解性能或画面验收。当前Debug环境及上一节已验证FFmpeg硬解/GPU结果保持，Android Release不在范围内。

固定官方配方use_v4l2_codec=true、use_vaapi=false；对应media/base/decoder.cc在仅编译V4L2时选择该后端。media_switches.cc的Linux硬解总开关实际名称为AcceleratedVideoDecoder，在没有USE_VAAPI时默认关闭；GPU媒体客户端在该开关关闭时返回Unknown，不因适配器存在就自动启用。此为固定源码与配方判断，未在本轮执行原版二进制验证feature有效值，也未改变当前配置。编译存在、运行开关和可初始化/可呈现是不同条件。

V4L2Device与v4l2_utils枚举/dev/video0..255，按输入fourcc判断stateful：H264而非H264_SLICE可选择V4L2StatefulVideoDecoder。后者先S_FMT OUTPUT H264、width=height=0、sizeimage=4MiB（超过1080p），申请16个H.264输入槽并开启OUTPUT，再订阅SOURCE_CHANGE；驱动需从码流确定输出尺寸后通知。当前候选固定已知尺寸、四槽和EOS订阅只满足已验证FFmpeg用法，不满足这些初始化条件；不能把TRY_FMT零尺寸占位当作真正stateful初始化已实现。

新增tests/consumer_preflight.c只调用普通open/ioctl/close，使用候选自己的逻辑路径，不冒充Chromium数字设备发现。经build-in-arch.sh编译、tests/run_device.py --mode preflight在现有Debug实际运行；六项中两项支持、四项不支持，程序正常完成并输出initContract=UNSUPPORTED、chromiumExecuted=0、gpuVerified=0、hardwareDecoded=0。原始日志位于不入库tmp/v4l2-posix/device-preflight/preflight.log，Host codec事件为空，未创建解码会话或视频窗口；临时消费者与库已精确清理。

|必要初始化检查|实际结果|责任|
|---|---|---|
|M2M多平面/streaming及H264输入格式|支持|已有用户态队列合同|
|SOURCE_CHANGE订阅|EINVAL|候选未实现，属于可在应用内补的软件语义|
|零尺寸S_FMT OUTPUT|EINVAL|候选未实现码流驱动尺寸初始化，不能硬填素材尺寸|
|H264输入16槽|申请16返回4，未满足客户端最低数量|候选资源模型需重新核定预算；不是设备要求root|
|可见区域G_SELECTION/CROP|ENOTTY|候选未实现crop/selection及相应布局|
|CAPTURE DMABUF导入（可选路径）|EINVAL|候选仅MMAP；不据此断言所有Chromium路径必需该模式|

关键更正：Linux VideoDecoderPipeline::PickDecoderOutputFormat在V4L2未提供自定义allocator且有可直接呈现的输出格式时，可释放main_frame_pool并由解码器分配MMAP缓冲。故“Chromium总是必须先由GBM分配CAPTURE帧池”不成立；是否需要DMABUF导入取决于真实分支，不作为本轮强制扩展项。

当前NV12仍有独立呈现阻断：GPU媒体客户端在GL路径仅当supports_nv12_gl_native_pixmap为真才把NV12纳入直接可呈现格式，否则仅列AR24/BGR4；当前适配器只输出NV12。Wayland的SupportsNativePixmaps/IsFormatSupportedForTexturing依赖GBM设备，MaybeCreateGbmDevice要求可用drm_render_node_fd；既有目标设备证据为该节点访问被拒、Chromium窗口GPU初始化失败并使用软件呈现。CreateNativePixmapFromHandle的无GBM分支可以包裹已有dma-buf，但不能由此推导NV12 GL能力或实际SharedImage呈现成立。自行播放器直接EGL导入绕开了Chromium的格式选择合同，因此其真实GPU画面不能代替此条件。

本轮结论为当前NV12候选与固定官方包/现有启动契约尚不兼容，不宣称任何用户态方案绝对不可能。四项初始化缺口可以在SpatialStudio内实现，但仅补这些仍不能满足浏览器GPU格式条件；按第一关停止线，当前不扩展数字设备/syscall/跨进程FD中介、不以创建假设备、开启测试fake GBM或绕过保护取得成功。先有浏览器可呈现格式与真实GPU上下文的合法机制证据再推进Chromium专属必要合同；已经验证的FFmpeg标准诊断消费继续保留，不要求root或设备控制修改。GStreamer、VA-API、编码及更多格式不是此最小接入关口的必需任务。

固定一手来源为[Linux后端选择](https://github.com/chromium/chromium/blob/153.0.8010.36/media/base/decoder.cc)、[运行开关](https://github.com/chromium/chromium/blob/153.0.8010.36/media/base/media_switches.cc)、[GPU媒体客户端](https://github.com/chromium/chromium/blob/153.0.8010.36/media/mojo/services/gpu_mojo_media_client_linux.cc)、[stateful初始化](https://github.com/chromium/chromium/blob/153.0.8010.36/media/gpu/v4l2/v4l2_stateful_video_decoder.cc)、[输出格式与MMAP分支](https://github.com/chromium/chromium/blob/153.0.8010.36/media/gpu/chromeos/video_decoder_pipeline.cc)、[Wayland格式支持](https://github.com/chromium/chromium/blob/153.0.8010.36/ui/ozone/platform/wayland/gpu/wayland_surface_factory.cc)及[GBM初始化](https://github.com/chromium/chromium/blob/153.0.8010.36/ui/ozone/platform/wayland/gpu/wayland_buffer_manager_gpu.cc)。下载至项目tmp/linux-codec-plan，contract-sources.json记录URL/SHA256；不复制上游源码入Git。stateful源码SHA256为b18de68f5f1fae37da5db74612fea17f6182db22046fa2e1fa9bdab1aefd0ac3，pipeline为0e43d78b9491354857f4beccddbbc30cfcd43544158d19ec62d3c3bc9914eae5，Wayland工厂为bfbfe57c74314fe66037860aa9618b35feb066aaf38c3d47e2964011d75ef4e8；源码合同与真机元数据、此前GPU事实及本轮未验证项分开记录。P6-019继续维护共享候选，Chromium硬解保持受限，应用审核不因本轮检查完成。

## Chromium与VS Code并发启动失效

2026-10-13，Debug客户端1.0.21、Chromium153.0.8010.36-5与code1.140.0-7。用户报告浏览器尚未打开完成时启动编辑器，出现不可交互、不可关闭的残留窗口；用户保留现场，本轮先只读取证。目标仍为Android16/API36、PICO OS6.2.0，内核6.12.58-android16；Release不在本轮范围。

产品日志确认首次两请求间隔约1.7秒。系统日志10:48:00.109、10:51:19.837及10:54:55.695均明确记录ActivityManager因Trimming phantom processes杀掉libspatial_proot.so，前台宿主仍存活；现场guest-init成为孤儿，TracerPid=0，浏览器主进程为僵尸，编辑器部分进程残留。其后出现Wayland通信ENOSYS及控制连接关闭。原RUNNING状态与有效Surface只是残留，不能证明应用仍运行或可交互。

固定[AOSP Android16 PhantomProcessList](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android16-release/services/core/java/com/android/server/am/PhantomProcessList.java)核对：子进程超过全设备上限时按宿主优先级排序，同优先级较老进程优先清退；前台服务不豁免数量限制。[ActivityManagerConstants](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android16-release/services/core/java/com/android/server/am/ActivityManagerConstants.java)默认32，读取activity_manager命名空间max_phantom_processes。现场dumpsys确认32，故不是应用中心并发按钮或GPU初始化报错独自导致此次失效；不以按应用名串行启动绕过根因。

用户明确接受将上限调至256并重启验证，设备配置写入与dumpsys实效256已核对，未关闭子进程监控，不改浏览器或编辑器保护配置，不清rootfs/home。此为设备级资源预算调整，普通APK UID不能自行提供该权限；它不证明默认32条件下双应用可用，也不证明无限进程、后台长稳或重启后配置持续有效。恢复默认使用`scripts/adb-linux.sh shell 'device_config delete activity_manager max_phantom_processes'`；缩回上限前应先正常关闭应用，避免再次清退运行中子进程。

共享运行层已增加独立PRoot存活观察，不等待Guest控制socket或输出EOF；确认退出才进入FAILED并结束待处理启动，未知观察保留状态，旧进程观察不得影响新会话。该变化不恢复被系统杀掉的程序或未保存内容，不伪造子树退出；异常恢复与孤儿回收仍按维护与恢复独立维护。79项运行层单测通过，包括独立退出观察、未知状态保留和取消。最终Debug同签覆盖，无卸载或清数据；APK SHA256为41705fc951fb1818fb75e39fb36b00780c897062d18395bd5de3ca2d7698edbf。无Linux窗口的独立退出实验确认：强制结束当前已核实身份的PRoot后，不到一秒观察到FAILED，日志明确exitCode=137；随后强停并重开APK清理该自有实验会话。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 修复：按用户接受范围将资源上限调至256 | 系统明确因数量清退PRoot，默认上限32 |
| PRoot | 不改：不伪造调用或隐藏子进程 | tracer已被系统杀掉，非已证PRoot调用缺陷 |
| Linux公共环境 | 不改：保留软件包与用户配置 | 当前证据没有依赖缺失或包事务故障 |
| 共享平台 | 修复：独立观察PRoot退出并报告会话失败 | 控制连接存活时原状态仍为RUNNING |
| 应用自身 | 不改：保留已接受启动配置 | 两应用子进程共同触发全设备资源限制 |

最终Debug从正常app_center_open产品入口相隔约1.7秒打开两应用，启动回执均为Command:TimedOut，只代表请求仍在运行；随后实际出窗、PRoot及两应用的TracerPid关联和进程存活确认通过。Chromium实际新标签页与菜单展开/收起正常；编辑器恢复既有项目及终端，File菜单点击响应正常，PixelCopy实际像素已检查。两窗口共存约三分钟后分别发送正常关闭，均收敛为空窗口清单，会话保持RUNNING，未强退图形应用、编辑文档或清理个人资料。本轮仅一轮双窗口产品复验、一次无窗口退出实验，不跑完整GPU/窗口矩阵；长稳、设备重启后的配置持续性、实体头显体验及Release未在本轮证明。两个问题按此限定配置标已解决，不改变应用审核或GPU状态。

复现类别：从应用中心打开Chromium，在其尚未就绪时打开VS Code；系统取证使用scripts/adb-linux.sh读取logcat、dumpsys activity settings及当前Guest进程状态。原始有界证据保存于忽略目录tmp/spatial-device-debug/20261013-115148-893733-collect，仅保留相关PRoot清退行，删除系统日志洪泛产生的大文件；本轮未创建额外探针或测试profile。

---

[前篇：Firefox 视频、共享内存与隔离边界（2）](sandbox-2.md) · [后篇：Chromium 启动、沙箱与图形（2）](chromium-2.md)
