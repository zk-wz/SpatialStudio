# Linux标准视频硬解适配规划

[应用与系统工具](README.md)

更新：2026-10-11。目标为Android16/PICO OS6.2.0普通应用UID下的Host-backed Linux媒体接口；不依赖root、固件或设备权限修改。共享Host桥、V4L2队列、可选libc标准消费和真实dma-buf/EGL已有Debug证据，通用设备与跨进程合同仍未完成。Chromium特供版r9已完整编译并通过真实硬解及正常入口/全屏验证，属于独立浏览器源码消费后端；视频编码、持续60fps和Android Release不在完成范围。

## 结论与成功条件

本任务硬边界为单一SpatialStudio APK及其管理的Guest环境、设备当前普通应用UID已有能力；用户不提供root，不修改固件、内核、SELinux、系统权限或真实设备访问控制。允许修改项目自己的Host broker、Guest用户态适配与PRoot共享实现，但它们不能授予新内核权限。内核驱动和系统级虚拟设备不作为后续依赖；无法由当前能力满足的Chromium前置条件记录受限并停止对应路线。

后续实现只补固定目标消费者确实需要的合同，不以完整Linux媒体生态为首版要求。GStreamer独立覆盖、VA-API、其它格式和硬编码不是当前Chromium硬解最小接入的必需任务；先判定官方包后端与GPU前置条件是否在上述边界内可满足，再决定是否扩展设备中介。

把Android MediaCodec真实硬解封装成Linux应用可消费的标准接口在工程上有可能，但不是把设备节点或驱动名称伪装出来。接口必须实际执行解码，并实现应用依赖的队列、帧内存、同步、错误和生命周期语义。可复用的用户态库接口较容易实现；当前官方Chromium要求的设备接口和GPU帧导入更难，尚无足够证据承诺在当前固件和官方包约束下可完成。

目标分成三项独立验收：标准消费者不加应用源码补丁即可取得真实硬件解码帧；Host到Guest的输出链路保留可量化的性能收益；固定官方Chromium实际使用该接口并呈现视频。前两项通过不能代替第三项，某应用不能消费也不否定已经真实完成的公共接口。

现有[播放器4K60对照](../../evidence/media/player.md#spatialstudio播放器4k60软硬解对照与默认内置)证明Host原生MediaCodec/OpenGL输出中位数59.99次更新/秒，软件组8.00次/秒；该指标不是完整解码帧数或光学帧率。现有[codec协议](../../../SpatialStudio/codec-bridge/PROTOCOL.md)为私有压缩包输入、CPU I420输出，不能继承原生Surface路径性能。原版[Chromium标准消费证据](../../evidence/browsers/chromium.md#chromium-视频硬解接入条件)为FFmpegVideoDecoder软件解码，浏览器窗口GPU及DRM/GBM受限；特供版的私有协议后端不改变该标准接口结论。

## 固定版本官方接口核对

|核对项|官方资料结论|对当前路线的影响|
|---|---|---|
|Arch Linux ARM Chromium 153.0.8010.36-1|对应配方commit `3d45100a45e945ac14f0fbb0c6e67c5540f9e6c9`明确`use_vaapi=false`、`use_v4l2_codec=true`|单独安装VA-API驱动不能为这份官方包增加未编译的后端；编译开关不是运行时功能开关|
|Chromium 153 Linux解码选择|Linux媒体客户端有V4L2/VA-API路径及GL功能限制，平台路径使用PlatformVideoFramePool和MailboxVideoFrameConverter|后端编译存在不等于实际能被选择；GPU上下文、帧池和导入必须分别核对|
|Chromium V4L2设备访问|V4L2Device直接调用open、ioctl、poll和mmap；解码路径使用MMAP/DMABUF队列|通用插件或环境变量不能自动接管全部设备调用；只返回一个可打开FD不足以兼容|
|libva用户态后端|va_backend.h定义真实profile、context、surface、picture提交、同步和surface导出接口|可开发共享用户态后端；需要解码参数到MediaCodec码流的转换，不能仅转发私有packet接口|
|libva DRM display|vaGetDisplayDRM检查FD的DRM节点类型；Chromium VA封装另外枚举并打开DRM设备|LIBVA_DRIVER_NAME只选择驱动，不能补齐缺失的display/DRM前置条件|
|Linux V4L2规范|stateful decoder与stateless decoder有不同码流/控制、队列、事件和重置合同|MediaCodec较接近stateful M2M decoder；先核对实际客户端路径，不能假定支持stateful即可覆盖所有应用|

配方是固定版本构建说明，尚未独立重建该官方包。实际安装二进制已与官方制品逐字节摘要匹配；请求硬解的4K60运行检查仍为FFmpegVideoDecoder，videoDecoding为空且DRM/EGL初始化失败，平台后端尚未实际运行。当前Arch配方master已更新到153.0.8010.52，不用其内容替代153.0.8010.36证据。

官方来源：[固定ALARM配方](https://github.com/archlinuxarm/PKGBUILDs/blob/3d45100a45e945ac14f0fbb0c6e67c5540f9e6c9/extra/chromium/PKGBUILD)、[Chromium 153编译开关](https://github.com/chromium/chromium/blob/153.0.8010.36/media/gpu/args.gni)、[Linux媒体客户端](https://github.com/chromium/chromium/blob/153.0.8010.36/media/mojo/services/gpu_mojo_media_client_linux.cc)、[V4L2设备](https://github.com/chromium/chromium/blob/153.0.8010.36/media/gpu/v4l2/v4l2_device.cc)、[V4L2解码实现](https://github.com/chromium/chromium/blob/153.0.8010.36/media/gpu/v4l2/legacy/v4l2_video_decode_accelerator.cc)。

公共接口来源：[libva后端](https://github.com/intel/libva/blob/master/va/va_backend.h)、[libva DRM display](https://github.com/intel/libva/blob/master/va/drm/va_drm.c)、[Chromium VA封装](https://github.com/chromium/chromium/blob/153.0.8010.36/media/gpu/vaapi/vaapi_wrapper.cc)、[V4L2 stateful规范](https://docs.kernel.org/userspace-api/media/v4l/dev-decoder.html)、[V4L2 stateless规范](https://docs.kernel.org/userspace-api/media/v4l/dev-stateless-decoder.html)、[Android NDK媒体API](https://developer.android.com/ndk/reference/group/media)。libva/Linux规范与Android动态文档以本日在线内容核对，实施时须锁定Guest实际libva及适配器版本；官方接口不证明目标设备支持其所有输出方式。

## 原版浏览器实测后的实施关口

[原版Chromium实测](../../evidence/browsers/decoding.md#原版chromium硬解实测与链接边界)确认固定官方包请求硬解后仍软件解码，GPU初始化失败。实际ELF没有系统FFmpeg动态依赖或公开avcodec入口，替换系统FFmpeg不能把已有标准硬解引入浏览器。KGSL FD也不能直接满足浏览器drmGetVersion与NativePixmap/SharedImage合同；当前没有在现有UID权限内完成该路径的证据。先寻找真实可用的共享GPU消费机制；未找到前不扩展无关V4L2控制、帧格式或应用专属媒体替换来声称Chromium接入。现有标准消费者成果保留，浏览器硬解验收保持开放。补充核对确认OpenH264动态导入只有编码器入口，没有解码器入口；SwiftShader会使SupportsNativePixmaps=false，无GBM导入函数的局部fallback不能越过SharedImage工厂注册条件。这两项不作为下一步替代路线。

原版Chromium接入路线受阻：连续三轮核对中，实际软件解码、DRM/EGL初始化失败及NativePixmap注册限制保持一致；系统FFmpeg、OpenH264依赖与软件GL替代均不能补齐接口。在不改官方浏览器、设备权限与既定呈现架构的范围内，当前没有已证明可实施的下一步。停止原版路线的重复播放及无关接口扩展；若坚持原版，须取得现有UID下真实GPU消费机制新证据，不要求用户提供root。该结论不取消已完成的Host硬解或标准消费者成果，也不宣称所有未来用户态方案都不可能。

## 已授权浏览器源码适配

用户已授权修改并重编Chromium，本轮只做视频解码，专用服务器已完成完整ARM64编译及Debug实际出帧验证。新增[Host-backed CPU帧后端](../../../AppCenterServer/apps/chromium/patches/README.md)固定153.0.8010.36，直接注册到默认解码工厂，不依赖gpu_factories/DRM/GBM/NativePixmap；v2真实Host硬解结果以普通内存I420 VideoFrame交付，软件窗口呈现和CPU复制保留。这不是V4L2/VA-API通用接口完成，也不使其它原版应用自动获益。当前r9源码接入已验证，应用中心按用户授权替换为Chromium特供版；固定原版只作为标准消费能力的参照，不再作为当前商城默认供给。

源码已处理Annex-B转换要求、同UID握手、两队列背压、暂停续期、EOS排空、generation、flush/reinitialize、销毁及8帧预算。独立POSIX传输7项和固定源码正反向补丁检查通过；Chromium后端完整编译、实际硬解、4K60性能、长稳、头显与Release均未验证。低延迟、加密、Main10/HDR、AV1及编码不在该候选支持范围；不得删除真实能力检查来声称完成。

## 候选路线与选择规则

|路线|可复用范围|主要缺口|建议|
|---|---|---|---|
|用户态VA-API后端及必要display接入|使用标准libva的FFmpeg、GStreamer、mpv等消费者；各工具仍须实际启用其标准硬解后端|VA解码参数/参考帧到码流转换、display发现、surface与图像读回、DRM_PRIME导出|作为公共用户态路线候选，先验证最小ABI和真实出帧；当前官方Chromium不属于直接受益范围|
|V4L2 stateful设备兼容层|具备对应V4L2后端的固定官方Chromium和其它M2M消费者|完整设备调用、跨进程FD、MMAP/DMABUF、poll事件、GPU导入；当前UID没有现成驱动|作为保持官方Chromium的候选，先完成设备与输出内存可行性关口，通过后才实施完整适配|
|真实内核虚拟V4L2/DRM驱动|可提供最接近常规Linux设备合同的接口|宿主内核/固件及权限支持，不能由普通APK自行安装|当前范围不选；缺少合法机制时记录受限，不自动转为root或固件改造|
|单独FFmpeg/GStreamer私有插件|只覆盖显式支持并选择该插件的消费者|不能给Chromium嵌入媒体栈增加后端|可作为协议诊断工具，不作为通用标准接口交付|
|只改启动参数、LD_PRELOAD或创建/dev/video节点|无法保证通用性|二进制未编译的后端、直接系统调用、FD共享、真实驱动和GPU内存均未解决|不作为主路线；局部调用拦截至多用于有界诊断，不能宣称标准设备完成|

若尝试在共享PRoot/平台层承载设备兼容，需要明确实现完整设备语义、独立FD类型及真实失败传播；不得吞掉其它ioctl、替换无关宿主权限或根据应用名返回成功。兼容层只有确实执行硬解并满足合同才算适配，不把PRoot fake UID当作硬解权限。

若后续允许重新构建未修改源码的Chromium，只调整受支持编译配置可重新评估VA-API路径，但它已不是当前固定官方二进制，仍会遇到DRM/GPU前置条件。通用适配继续以未修改的标准消费者为判断对象，不把浏览器专用源码后端或编译开关当作消除设备限制的证明。

## 共享平台边界与数据流

数据流为Linux标准消费者→Guest标准适配器→版本化本地IPC→Host Codec Broker→实际MediaCodec→输出缓冲/同步→Guest标准surface或capture buffer→应用原有GPU呈现→共享Wayland/Host合成。CPU解码fallback留在消费者，适配器只声明实际硬解能力；Host直接另开视频窗口不符合浏览器内嵌视频及应用自有合成语义。

Host Codec Broker可复用已有真实硬件选择、预算、peer UID校验和会话释放；新接口必须独立协商能力与传输版本，不强行改变Moonlight已有v1消费者。Guest适配器承担标准ABI、profile映射及状态机；共享buffer路径承担内存、格式、modifier、fence及generation；窗口/应用中心不承担码流转换，保持单PRoot与单Smithay，不按Chromium名称特判。

第一阶段只考虑非加密8bit H.264及实际支持的420输出；HEVC作为后续独立能力，AV1、Main10、HDR、DRM受保护播放、编码和VA视频后处理不纳入首版。能力枚举必须源于Host真实codec及已实现合同，未支持返回明确标准错误，不宣称所有profile或分辨率可用。

## 输出内存是首要性能风险

4K60的8bit YUV420有效负载约0.75GB/s，每增加一次整帧复制就增加该量级的读写流量，未计stride、缓存、GPU上传和RGBA转换；因此现有CPU I420 socket路径不能直接承诺60fps。压缩码流吞吐通常较小，优先测解码输出及帧交付，而不是仅优化输入socket。

按三种路径分别记录：CPU image下载/共享内存加GPU上传；Host GPU处理后合法共享缓冲；Android原生Surface输出。第一种可证明标准语义但可能达不到性能目标；第二种必须证明当前UID跨Bionic/glibc及vendor/Turnip的真实分配、格式和同步可用；第三种只在应用能够正常消费该surface时算标准路径，不以绕过应用合成取得高帧率。

AHardwareBuffer不等于Guest可导入的Linuxdma-buf，普通memfd也不是DRM_PRIME图像。不得将CPU共享内存伪报为DMABUF或给出虚假format/modifier/fence。既有G4/L2阻断结论保留；缺少会改变路线的新增接口证据时不重复原有GPU矩阵。若标准消费者仅要求CPU map，可以提供诚实的复制后端；若Chromium必须导入实际GPU图像且该合同不可满足，就在该包范围停止。

## 分步验证、产物与停止线

### 第一关：官方包调用和内存合同

离线核对固定包及对应源码，形成后端入口、所需运行配置、设备发现、必需ioctl/缓冲类型和GPU导入清单；只在缺少决定性证据时做一次Debug真实解码选择取证，复用已记录GPU失败。判定官方V4L2路径在软件窗口/无可用DRM上下文时是否能够初始化与输出，核对它真正要求stateful还是stateless后端。

通过条件是找到无需应用源码补丁、当前UID合法可实现的设备及输出合同，而不是仅发现USE_V4L2_CODEC。若只允许固定官方包却需要不可获得的内核设备或DRM导入，记录当前Chromium不可满足，保留公共用户态适配研究，不继续制造假设备。第一关产物为兼容性决策表及需要解除的具体前提。

### 第二关：单一Host到Guest出帧探针

复用固定4K60素材、30秒起点及现有Host对照基线，先验证实际codec输出唯一PTS帧进入Guest可消费缓冲，再走既有GPU呈现。最多一个探针窗口，以Host原生、CPU复制候选和可合法实现的共享GPU候选分别记录真实codec名称、完整输入/解码/交付/呈现计数、拷贝字节与阶段耗时、队列深度、热状态和错误；不同计数不可合并。

不把TextureView更新次数当作独立帧。性能目标为60秒固定片段有效唯一视频帧交付及GPU实际呈现平均至少59fps、源帧丢失不超过1%，同时取得真实画面；帧率需按PTS/序号和呈现反馈交叉核实，头显光学帧率另验。初筛先用一个30秒样本；候选达标再各3样本交错对照，失败且瓶颈明确即停止重复。

若仅CPU复制可用且不能达到目标，允许记录功能可行但性能受限，不进入Chromium接入承诺；选择下一条路线必须有能够改善瓶颈的接口证据，不无限调整复制算法或降低素材分辨率冒充4K60达标。

### 第三关：单个标准接口最小实现

只选择第一、二关支持的一条接口，不同时开发VA-API、V4L2和DRM三套。VA候选先实现真实display初始化、能力、decode context/surface、picture提交、同步和可用图像读回；SPS/PPS、slice、参考图像及B帧重排要映射到真实MediaCodec码流，不能假定应用提供原始完整access unit。暂不实现的图像导出/后处理返回不支持。

V4L2候选先覆盖实际消费者的M2M多平面协商、REQBUFS/QBUF/DQBUF、STREAMON/OFF、EOS/drain、source-change事件、poll唤醒及所需MMAP/DMABUF。stateless request/media-controller不自动随stateful支持而声明；若当前官方包必需另一种合同，先调整可行性结论再扩展。

通过条件是标准客户端在无应用源码补丁条件下取得真实帧，并通过背压/EAGAIN、EOS、flush/seek、分辨率变更、断连、超时、错误、FD关闭及旧generation拒绝。非法输入须有界失败，不能挂住Host主线程或破坏其它会话。临时诊断源码与构建物按项目探针规则清理，正式适配器需在范围确认后另行实现。

### 第四关：两个独立标准消费者

使用与所选接口匹配且确实编译该标准后端的FFmpeg与GStreamer消费相同码流，不增加私有spatial decoder补丁，允许常规标准接口选择配置。分别检查解码器真实来源、唯一PTS、图像正确性及GPU输出，避免两个工具实际调用同一私有插件却被当成标准覆盖；一个成功客户端不等于通用兼容完成。

### 第五关：官方Chromium与稳定性

仅在其所需接口、内存和GPU前提通过后，应用中心正常入口以固定官方包播放本地视频；记录Media日志中的平台解码器身份、真实解码/展示/丢帧与fallback原因，不以某个feature flag存在宣称启用。至少覆盖1080p60和4K60、暂停/恢复、seek、网页进入/退出全屏及相关Surface重建；新增共享内存或窗口路径才按受影响模块回归，不重复全部应用矩阵。

短时通过后安排10分钟单路、两个并发消费者及其它PICO窗口/环境共存，记录资源预算、热与错误；更长稳定性和用户头显体验另验。本轮及上述开发验证均为Debug，Android Release需用户另行明确安排。Chromium审核仍归P6.3-010，不随平台探针或播放器成绩勾选完成。

## 当前决策

[平台任务P6-019](../../work/README.md)继续进行。物理V4L2初始化拒绝及Guest→Host L2/G4限制保持；system dma-heap真实分配及Guest NV12 EGL导入已通过。选择V4L2 stateful队列候选继续实现，不同时开发三套接口，不修改Chromium源码、官方包及现有启动契约。

[普通libc与FFmpeg标准消费](../../evidence/media/video.md#普通libc调用与ffmpeg标准后端硬解)已通过：可选诊断入口接管普通open/ioctl/mmap/poll，设备原版FFmpeg及自编译未改h264_v4l2m2m消费者取得300帧并drain；真实硬件名称、缓冲持有16秒、续期及fork父进程继续消费均有证据。诊断逻辑路径不是内核字符设备，raw ioctl仍为ENOTTY，不进入Guest默认环境或应用供给。它证明标准消费机制可行，不证明通用设备兼容已完成。

普通FD→实际dma-buf→EGL→Wayland最新无抓帧60秒单样本为3748次GPU交换、62.46次/秒，零相邻重复或倒退PTS，源内容推进62.45秒；消费器按最大能力提交，尚未验收影音时钟、三样本与共存场景。此前48.97fps与本轮不是受控对照，不将差异全部归因于队列改动。保留Host I420交付及CPU NV12转换，不称零拷贝；当前公共初始化链路通过，同FD保留映射关键帧恢复已验证，完整生命周期和标准设备/跨进程合同仍需补齐，Chromium接入先要求真实SharedImage/GPU消费机制证据。

[无root最小接入关口](../../evidence/browsers/chromium.md#无root条件下的chromium最小接入关口)已执行：自编译无窗口消费者六项检查四项缺失；确认Linux V4L2可在输出可直接呈现时使用解码器分配的MMAP，不能统一要求浏览器先分配GBM帧池。当前NV12候选仍不满足浏览器GL格式能力，固定包Linux硬解运行开关也不会因适配器存在自动开启；未修改启动契约、执行Chromium或复跑已知DRM拒绝。

当前停止扩展Chromium设备中介及未经证明的格式替代；[公共初始stateful链路](../../evidence/media/video.md#初始stateful硬解与sharedimage边界)已实现零尺寸/SPS→真实首帧→SOURCE_CHANGE、16输入槽与crop，独立标准消费者300帧及原版FFmpeg复验通过。SharedImage工厂注册仍受原生pixmap/GBM条件限制，单改RGB不能绕开；Chromium接入继续要求真实GPU消费的合法机制证据。以下是条件满足后的合同顺序，不是全部必须完成的当前任务，具体覆盖和停止线见[模块合同](../../../native/v4l2-codec/README.md)：

1. 平台设备与FD中介：核对PRoot共享路径/getdents/stat、直接系统调用、poll/epoll、SCM_RIGHTS及进程生命周期可合法承载的机制，保持真实宿主权限和UID校验；仅在边界明确后实现统一入口。不能把libc目录视图或eventfd伪报完整内核设备，不能截获真实宿主video/DRM设备。Chromium数字/dev/videoN扫描必须有真实一致的发现合同，不靠应用名称特判。
2. 完整stateful与能力：从真实Host MediaCodec查询profile/level/尺寸能力，补ENUM_FRAMESIZES/控制、初始SPS尺寸/SOURCE_CHANGE/crop已实现，继续补跨包SPS、运行时分辨率变化、seek/flush/旧generation拒绝和FD导出访问模式；逐项用自编译标准消费者验证。不用已知4K素材参数填充通用能力，不把暂未支持的接口伪报成功。
3. Chromium GPU与独立消费者：核对固定官方包后端实际选择、可直接呈现的格式、SharedImage及必要GPU上下文；不把所有分支都当作必须GBM分配CAPTURE。GStreamer真实插件发现与标准消费属于后续独立覆盖，不是本次Chromium最小接入的前置任务。Guest播放器EGL成功不能修复浏览器多进程窗口GPU受限，VA-API也不自动随V4L2获得支持；前置条件失败时记录具体边界，不修改Chrome或伪造设备节点。
4. 编码能力单独设计：当前broker只有解码。若推进编码，需增加Host编码会话、NV12输入/码流输出、码率/GOP/profile、背压、EOS及码流质量验证，不能根据硬解通过就声明硬编可用。

完整标准设备、两个独立未改标准消费者、Chromium实际硬解与GPU、性能目标、长稳及头显最终合成均未通过。当前只交付有界可复现诊断候选，P6.3-010审核不变，Android Release不在本轮范围。

[同FD恢复与控制](../../evidence/media/video-2.md#同fd播放恢复与标准控制查询)已通过在途停止两队列、保留映射、另一关键帧恢复及420帧/软件参考检查；最少捕获缓冲数提供只读QUERYCTRL/G_EXT_CTRLS。该值来自适配器，不代替Host能力查询，完整seek与跨进程设备仍开放。

[活动FD替换](../../evidence/media/video-2.md#媒体fd替换与活动会话保留)补齐同进程dup2/dup3；真实首帧到达后替换描述符、关闭源仍可硬解及恢复420帧。内核执行原子替换、注册表同步别名与引用释放；raw syscall、SCM_RIGHTS/exec及Chromium SharedImage条件保持未解决，不将该进展等同通用设备完成。

