# 标准硬解、队列与缓冲传输（1）

[播放器与视频硬解](README.md)

## Linux标准硬解首轮实施与Guest出帧

2026-10-10按照P6-019实施最小探针，使用当前已安装Debug客户端1.0.17、单PRoot与原有codec-bridge v1，不换装APK、不修改Chromium或其它应用、不创建空间窗口，也不关闭用户窗口。采用临时AArch64 glibc C程序，经RuntimeProbeService结构化argv由真实Guest进程运行；工具链接现有Moonlight私有FFmpeg9.0.2及真实h264_spatial后端，属于私有协议功能验证，不是标准消费者验收或新通用驱动交付。

程序在Android `untrusted_app` 域内运行，Guest逻辑UID1000不等于新增宿主权限。真实open结果为`/dev/cuse` ENOENT（2），`/dev/fuse`、`/dev/video0`及`/dev/dri/renderD128` EACCES（13）。run-as预查与真实Guest结果分别判断，最终结论以实际进程为准；不从单次errno推断内核未编译V4L2/FUSE，也不推断所有潜在虚拟设备方案不可能。

相同探针使用FFmpeg9.0.2已有标准`h264_v4l2m2m`后端初始化固定H.264素材，返回`decoder_open=-13`、Permission denied，未成功配置解码器。它证明当前真实设备合同不能被该标准客户端直接消费，不证明整个Host-backed接口永远不可实现；对应官方Chromium还需要其已记录的GPU帧池/DRM导入合同。仅加入VA-API驱动不能服务关闭该后端的固定官方包。

私有链路输入为[原生4K60素材](../../../test-cases/videos/bbb-resolution-fps/README.md)，SHA256 `c2a51c74d405fd9e2dfbdbf1796156b520312b258a40190e1ed37e51a617cad6`。从30秒处向前seek到关键帧，丢弃30秒前输出，再预热300个视频帧，采集1800帧。真实Host事件为`c2.qti.avc.decoder.low_latency`、hardware=true、3840×2160、cpu_yuv_copy；最终连接释放事件2254帧包含关键帧预滚与预热，不能把其与采样1800帧相加。

|指标|首轮功能样本|范围|
|---|---:|---|
|Guest采样交付帧|1800|真实I420 AVFrame，3840×2160|
|采样墙钟|26.631066秒|预滚及300帧预热不计入|
|解码与CPU交付吞吐|67.590235帧/秒|无播放限速、无GPU上传或显示|
|PTS跨度|29.983333秒|1800帧，零相邻重复、零倒退|
|GPU/头显呈现|未测试|不能继承原生播放器或共享GPU成绩|

此为一个约30秒视频片段的功能/吞吐探针，非三样本standard基准，也未满足规划中60秒端到端GPU呈现验收。初筛曾包含关键帧预滚，结果300个采样帧/6.806713秒不能用于稳态比较；预热后样本按正确边界单独记录。热状态Severe（3）、电池温度45.0°C，不推断冷机或长稳性能。硬件帧已跨Bionic/glibc进入Linux，CPU复制并非必然无法达到60帧交付，但剩余GPU上传/格式转换和标准接口开销尚未计入。

独立内容检查取得源码时间35秒、PTS2100000、timebase1/60000的一张3840×2160实际硬解亮度图；用固定FFmpeg7.0.2对相同源时刻`extractplanes=y`生成参考图。8294400个像素逐像素一致，亮度MAE=0、最大差=0、相关系数1.0；只证明该帧亮度平面，未核验色度、GPU画面或头显合成。单帧抓取输出的速率不属于性能样本，首次主机取回参数错误的无效抓帧记录保留，修正后仅补一个有效帧。

本轮结论：第一关的当前真实V4L2设备及Chromium GPU合同受限；第二关证明私有CPU路径真实出帧及短片段交付吞吐，GPU呈现部分仍未通过；第三至第五关未实施，不将现有h264_spatial补丁称作通用Linux标准硬解。当前不安装未经验证的libva/V4L2/DRM替身，不创建设备节点、不改宿主保护、不降低素材规格，也不以复制共享内存冒充dma-buf。真正的平台设备兼容层与合法图像导入需要独立机制证据，不能由上述设备访问失败直接判定已实现或绝对不可行。

原始结果、输出图像、构建日志和探针输入摘要位于不入库的`tmp/linux-codec-plan/`；复现类别为固定FFmpeg标准后端初始化、私有Host协议出帧和指定源时刻亮度对照，临时probe不是产品命令。自建Guest程序与抓帧已精确清理，Host连接均peer_closed正常释放，本地临时源码/程序及构建入口按停止线删除；4K源素材及既有应用不变。没有交付新标准驱动或改变应用审核状态，Android Release不在本轮范围。下一步边界见[标准硬解规划](../../research/apps/linux-standard-video-decode-plan.md)。

## 用户态V4L2队列与真实dma-buf消费

2026-10-10在当前已安装Debug客户端1.0.17、Android 16/API36、PICO OS6.2.0上实施[用户态队列候选](../../../native/v4l2-codec/README.md)，未换装APK、修改Chromium源码或安装包。单PRoot、单Smithay保持；测试使用自行编译的glibc Linux视频消费者，FFmpeg9.0.2只负责MP4解复用和h264_mp4toannexb，不使用h264_spatial或FFmpeg解码器。适配库直接连接真实codec-bridge v2，核验Host UID；主机mock合同检查通过，不能代替真机硬件证据。

消费者以V4L2结构执行OUTPUT/CAPTURE多平面协商、MMAP、QBUF/DQBUF和STREAMON/OFF；目前经显式sv4l2调用调度，没有/dev/video设备或普通系统调用接入。真实解码器为c2.qti.avc.decoder.low_latency，输入为固定SHA256 c2a51c74d405fd9e2dfbdbf1796156b520312b258a40190e1ed37e51a617cad6的3840×2160 H.264 60fps素材，源30秒起点。Host CPU I420经socket交付后复制并转换到NV12，不能称为零拷贝。

当前真实Guest UID用O_RDWR打开/dev/dma_heap/system返回EACCES；O_RDONLY打开后DMA_HEAP_IOCTL_ALLOC请求O_RDWR缓冲成功，四个真实dma-buf可CPU映射。生产者使用DMA_BUF_IOCTL_SYNC写同步，VIDIOC_EXPBUF返回实际dma-buf FD；消费者按Chromium153队列导出的O_CLOEXEC方式取得FD，将NV12两色彩平面同FD/不同offset及pitch交给EGL_LINUX_DMA_BUF_EXT，再用external texture绘制。GPU fence等待完成后才重新QBUF，失败不回退CPU纹理上传。没有创建伪设备、memfd冒充dma-buf或改变宿主保护。该成功是Guest EGL图像导入，不改变既有Guest→Host L2/G4受限结论。

|样本|交付帧|GPU交换|首交换后墙钟|GPU交换速率|源PTS跨度|
|---|---:|---:|---:|---:|---:|
|CPU纹理上传诊断30秒|1807|1804|29.890364秒|60.320444次/秒|30.050000秒|
|真实dma-buf/EGL功能30秒，含抓帧|1688|1686|29.918098秒|56.320426次/秒|28.083333秒|
|真实dma-buf/EGL最终60秒，无抓帧|3268|3265|59.995797秒|54.403811次/秒|54.400000秒|

各组均零相邻重复及倒退PTS；输入提交包含关键帧预滚，不能与交付或交换数混用。交换计数在Wayland frame callback及GPU fence完成后增加，速率采用交换数减一除首交换后墙钟，既非完整解码吞吐也非头显光学帧率。最后样本提交3450个包，60秒墙钟仅推进54.4秒内容，功能可行但未达到实时4K60及规划至少59fps目标；不能当作源帧丢失率已通过。三组是不同边界的单功能样本，没有三样本交错统计，差值不能独自定位性能瓶颈。最终热状态Severe（3）、电池44.0°C，不证明冷机、长稳或其它PICO环境共存性能。

图形路径为Zink→Turnip，真实GL_RENDERER为zink Vulkan1.4 Adreno840；EGL导入扩展存在且四张真实图像创建成功。30秒功能检查取得1920×1080 GPU首帧读回及2151×1210 Android Surface PixelCopy，均目视核对为正确视频内容、颜色正常；后者来自实际窗口而非仅Bundle/JNI传参。60秒最终检查省略GPU readback/PixelCopy，保留同一真实消费路径；不是头显目视验收。原始构建、帧、窗口及结果保存在不入库tmp/v4l2-codec与本轮tmp/spatial-device-debug抓帧目录。

固定版本合同核对来源为[Chromium153 V4L2队列](https://github.com/chromium/chromium/blob/153.0.8010.36/media/gpu/v4l2/v4l2_queue.cc)、[Linux EXPBUF](https://docs.kernel.org/userspace-api/media/v4l/vidioc-expbuf.html)及[Linux6.12 dma-heap自测](https://github.com/torvalds/linux/blob/v6.12/tools/testing/selftests/dmabuf-heaps/dmabuf-heap.c)；官方结构及接口与上述UID上的实际结果分开判断。自行编译消费者使用相同队列与dma-buf/EGL消费形式，但未覆盖Chromium完整stateful状态机、GPU初始化或帧池路径，不能称为未修改的标准应用已经可用。

此显式库样本尚未覆盖普通设备发现及open/ioctl/mmap/poll、跨进程FD、source-change、完整drain/flush/seek和分辨率变化；最新分队列释放、普通libc调用与标准FFmpeg证据见[后续标准消费检查](#普通libc调用与ffmpeg标准后端硬解)。导出FD访问模式合同仍未补齐。最终加入非有限范围颜色拒绝及资源清理后，补一个5秒受影响路径smoke：四个真实dma-buf/EGL图像创建，297次交换、零PTS重复/倒退且无错误；短smoke不用于替换60秒性能结果。候选源码及构建入口保留供下一步实现；所有测试连接正常关闭，测试窗口自然退出，设备临时消费者、库及抓帧精确清理，4K素材与既有应用保留。P6-019继续进行，Chromium审核与硬解状态不变，Android Release不在本轮范围。

## 普通libc调用与FFmpeg标准后端硬解

2026-10-10在现有Debug 1.0.17、Android 16/API36、PICO OS6.2.0上验证native/v4l2-codec的可选libc诊断入口。使用原有单PRoot/Smithay、官方Chromium153.0.8010.36-1与设备已安装的Arch FFmpeg 2:9.0.2-1；未改Chromium包、源码或启动配置，未换装APK。固定素材为既有BBB 3840×2160、60fps H.264，SHA256为c2a51c74d405fd9e2dfbdbf1796156b520312b258a40190e1ed37e51a617cad6；本轮不新增素材或上架诊断程序，Android Release不在范围内。

可选libspatial-v4l2-posix.so仅在SPATIAL_V4L2_DIAGNOSTIC=1与LD_PRELOAD同时设置时为/dev/video-spatialstudio-decoder提供open/ioctl/mmap/poll调用；未创建内核设备节点或更改Guest默认环境。真实/dev在当前UID下opendir返回EACCES，诊断目录视图仅枚举自身逻辑入口，不改变宿主权限。逻辑FD内核载体为eventfd，raw ioctl仍返回ENOTTY；该机制是有界兼容实验，不是完整V4L2驱动，也不能自动被Chromium的数字/dev/videoN扫描发现。

本轮补齐独立OUTPUT/CAPTURE分配、REQBUFS(count=0)释放与新存储重分配、未知尺寸TRY_FMT的占位协商、带溢出检查的负PTS、STOP/drain及LAST/EPIPE、EOS订阅、五秒连接续期、同进程FD别名和混合poll。每open一个worker独占媒体IPC，socket收发与NV12转换期间释放队列锁，格式/释放/停止操作等待事务结束后再修改存储。fork前等待事务结束，子进程关闭继承的底层连接，对旧逻辑FD明确返回EOPNOTSUPP，须重新打开；本机mock另覆盖子进程重新打开后再次fork。未实现完整SOURCE_CHANGE、seek/分辨率变化、跨进程FD、raw系统调用或编码合同。

|检查|实际结果|证明范围|
|---|---|---|
|自编译标准libavcodec消费者|使用未修改h264_v4l2m2m，源30..35秒取得300帧NV12；PTS30000000..34983333微秒，重复/倒退均0，drain到EOF|标准FFmpeg后端经普通libc调用消费真实硬解|
|设备原版/usr/bin/ffmpeg|标准h264_v4l2m2m输出300帧，progress=end，单样本墙钟6.14秒|原版CLI可用；无GPU呈现，不作为4K60性能验收|
|缓冲与连接持有|第一帧持有16秒哈希不变；子进程退出后父进程继续，最终300帧及EOF通过|超过Host十五秒空闲租期仍正常续期，未提前复用持有帧|
|软件参考|源30秒首帧Y平面8294400像素与固定FFmpeg7.0.2软件参考逐字节相同，MAE=0、max=0|该素材亮度正确，不代表其它profile/色彩或所有帧|
|普通FD→GPU→实际Surface|四张真实dma-buf经EXPBUF/EGL导入，Zink/Turnip显示；1920×1080 GPU首帧及2151×1210 Android PixelCopy画面均正常|实际窗口内容成立，不替代头显光学验收或Guest→Host L2/G4|
|无抓帧60秒GPU检查|提交3121、交付2940、GPU交换2939；首交换后59.995159秒，48.970618fps，源时间推进48.966667秒；PTS重复/倒退均0|功能可行但低于实时4K60及至少59fps目标，未通过源丢失率Gate|

Host记录真实c2.qti.avc.decoder.low_latency且hardware=true。路径仍含Host I420交付与CPU I420→NV12复制，再写入实际system dma-heap缓冲；不是零拷贝。锁等待优化后原版CLI累计callerWaitMs为0.384，60秒GPU为7.712，worker累计57041.768毫秒；这些是不同执行区间累计量，不能直接相加或当作GPU耗时。热状态Severe（3），未做冷机三样本、其它PICO窗口/高质量环境共存、长稳或编码测试。

20秒画面检查包含PixelCopy及首帧读回，780次交换、39.19fps并出现约六秒停顿，仅作为功能取证；随后独立60秒禁用抓帧取得上表48.97fps。此前显式sv4l2消费者的54.40fps属于另一调用边界，不能把不同运行样本当作严格性能对照。GPU交换在Wayland回调及fence完成后计数，既不是码流包数，也不是头显光学帧率。成功的帧间PTS顺序不能独自证明源帧丢失率通过。

初始诊断已定位并修正：目录枚举受限、FFmpeg零尺寸TRY_FMT初始化、seek预滚的负PTS及媒体IPC持锁等待。修正后的标准消费者、原版CLI、持帧/fork及GPU路径实际复验通过；对未支持的格式、控制和真实权限继续返回错误，不隐藏软件回退。完整标准设备/stateful/GPU前置条件缺口见[候选模块合同](../../../native/v4l2-codec/README.md)与[标准硬解规划](../../research/apps/linux-standard-video-decode-plan.md)。

可复现入口为native/v4l2-codec/build-in-arch.sh与tests/run_device.py，命令见[构建与检查](../../../native/v4l2-codec/README.md#构建与检查)。本机mock只证明队列/错误/生命周期合同，不证明硬件；真机standard --hold、stock、posix-gpu --surface和独立posix-gpu --seconds 60 --no-capture串行执行。原始日志与参考位于不入库tmp/v4l2-posix/device-final-source、device-stock-final、device-gpu-final、device-gpu-steady及对应帧比较文件；实际Surface位于本轮tmp/spatial-device-debug目录。测试连接和窗口已退出，设备临时库/消费者精确清理，既有素材、播放器和应用保留。

固定接口来源为[Linux stateful解码器规范](https://docs.kernel.org/userspace-api/media/v4l/dev-decoder.html)、[Chromium153 V4L2设备发现](https://github.com/chromium/chromium/blob/153.0.8010.36/media/gpu/v4l2/v4l2_device.cc)及[FFmpeg上游V4L2后端](https://github.com/FFmpeg/FFmpeg/blob/n7.0.2/libavcodec/v4l2_m2m.c)，源码核对与目标设备结果分开。此阶段完成一个原版标准消费者的诊断接入，不代表GStreamer、原版Chromium、Linux编码或完整设备兼容已可用。P6-019与P6.3-010继续进行。

## 初始stateful硬解与SharedImage边界

2026-10-10～11在既有Debug 1.0.17、Android16/API36、PICO OS6.2.0及普通应用UID下继续实现公共V4L2候选；Chromium153.0.8010.36-1包、源码与启动配置未改，无root、不改系统权限/固件/内核、不换装APK，Android Release不在范围内。本轮数据流仍为Host真实MediaCodec→CPU I420→Guest NV12复制→实际dma-heap，GPU消费为既有Zink/Turnip→Wayland→Host Surface；没有新增零拷贝或Guest→Host L2/G4能力。

首先核对固定版本SharedImage工厂：shared_image_factory.cc仅在Ozone运行属性supports_native_pixmaps为真时注册OzoneImageBackingFactory；ozone_platform_wayland.cc在GPU侧由WaylandSurfaceFactory::SupportsNativePixmaps设置此属性，后者仍要求可用GBM且不是软件GL。CreateNativePixmapFromHandle能够包装已存在dma-buf不等于对应工厂已注册；GLTextureImageBackingFactory只接受EMPTY_BUFFER等自身合同，不能自动消费NATIVE_PIXMAP。故在当前浏览器软件窗口/无可用GBM情况下，单把NV12改成AR24/BGR4不能证明解决原版Chromium消费，不再做无依据的格式试错。来源为[SharedImage工厂注册](https://github.com/chromium/chromium/blob/153.0.8010.36/gpu/command_buffer/service/shared_image/shared_image_factory.cc)、[Wayland运行属性](https://github.com/chromium/chromium/blob/153.0.8010.36/ui/ozone/platform/wayland/ozone_platform_wayland.cc)、[GL纹理工厂](https://github.com/chromium/chromium/blob/153.0.8010.36/gpu/command_buffer/service/shared_image/gl_texture_image_backing_factory.cc)与[Ozone图像导入](https://github.com/chromium/chromium/blob/153.0.8010.36/gpu/command_buffer/service/shared_image/ozone_image_backing_factory.cc)。这是固定源码合同与既有GPU证据的组合判断，未在本轮运行Chromium验证新路径。

公共候选补齐上一关四项初始化缺口：OUTPUT允许H264 width=height=0，输入最多16槽、捕获最多8槽；有界解析单包内完整Annex-B SPS的8bit 4:2:0逐行可见尺寸以配置Host。真实首帧到达、长度/尺寸/色彩验证完成后，才设置CAPTURE格式并发布初始SOURCE_CHANGE；解析到SPS或创建codec不算事件成功。首帧独立存储，在消费者订阅事件、G_FMT/G_SELECTION及分配CAPTURE后交付，不因新映射覆盖而丢失。Host已经按真实Image crop收拢输出，Guest选择区域为实际紧密图像全幅；输入停止时丢弃内部待交付首帧。输出dma-heap只按请求的实际capture数量分配，输入虚拟映射上限64MiB、capture映射上限128MiB并保持资源有界。

新增h264_dimensions.c不执行软件解码，按[固定Chromium H264解析语义](https://github.com/chromium/chromium/blob/153.0.8010.36/media/parsers/h264_parser.cc)与[Linux stateful初始化](https://docs.kernel.org/userspace-api/media/v4l/dev-decoder.html)核对宏块尺寸、4:2:0 crop、位深与逐行条件；未知/不支持的语法明确失败。跨包SPS、运行时分辨率变化、完整seek/flush恢复、其它色彩/profile、标准能力枚举及真实跨进程设备合同仍未完成。中途发现不同尺寸SPS返回ENOTSUP，不把旧帧布局冒充新配置。

新增tests/stateful_consumer.c仅用FFmpeg解复用与Annex-B过滤；设备配置、队列、poll和事件全部为普通libc/V4L2调用。它不从MP4填写设备宽高，也不调用sv4l2或私有解码器。以16个零尺寸OUTPUT槽启动，等待真实SOURCE_CHANGE，读取3840×2160 NV12与可见区域，再配置6个CAPTURE槽、检查源30..35秒300帧及LAST。最终真机为300帧、PTS30000000..34983333微秒、重复/倒退0、初始事件1次、drain=1，最终交付复验墙钟3.841860秒；这是含预滚的无GPU功能样本，不作为显示帧率。Host实际c2.qti.avc.decoder.low_latency、hardware=true，交付456帧包含预滚，最终peer_closed。

最终首帧Y平面8294400像素与固定FFmpeg7.0.2软件参考逐字节相同，MAE/max均0。原版设备/usr/bin/ffmpeg 2:9.0.2-1标准h264_v4l2m2m回归输出300帧、progress=end、无解码错误，CLI单样本墙钟3.92秒；不把CLI打印76fps当作GPU或光学帧率。既有普通POSIX混合poll、负PTS、FD别名、持有/续期、fork及释放重分配mock回归通过。独立构造SPS覆盖64×64、1920×1080裁切、3840×2160、4096×2160、拒绝高位深/隔行/非法尺寸/短输入及5000个有界随机输入，UBSan检查通过；这些主机结果不证明所有码流或真机1080p格式矩阵。

受影响GPU路径只开一个15秒功能窗口，四张真实dma-buf/EGL图像正常，922次交换、PTS重复/倒退0，首交换后14.881785秒、61.887736次/秒。该样本包含GPU首帧读回及Android Surface PixelCopy，仅作为功能证据；2151×1210实际Surface画面为正常BBB树木/草地、颜色正常，SHA256为6b681672b83242b3e1e37c9d58c4d0b14cff0db2bb7c03a203ee5ae2e3d6200f。GPU首帧1920×1080，实际GL_RENDERER为zink Vulkan1.4 Adreno840。源内容推进15.35秒，播放器按消费能力尽快提交，不代表影音时钟/音画同步已验；不是头显目视验收。

独立60秒无GPU读回/Surface抓帧样本完成3748次GPU交换，首交换后59.991631秒、62.458712次/秒，源内容推进62.45秒、相邻重复/倒退PTS均0；Host正常关闭，热状态Severe（3）。该单样本超过至少59次/秒阈值，但没有三样本、受控软硬解对照或影音时钟限速，不标记完整4K60性能验收通过，也不据此前48.97fps样本推断队列改动的独立收益。原始结果保存在不入库tmp/v4l2-posix/device-stateful-delivery、device-stateful-final、device-stock-stateful、device-gpu-stateful、device-gpu-stateful-steady，实际Surface位于本轮tmp/spatial-device-debug目录。无窗口硬解检查及两个GPU窗口串行完成，窗口自然关闭、最终窗口清单为空，临时消费者/库精确清理。构建与Debug入口见[候选模块](../../../native/v4l2-codec/README.md)，新增stateful模式不进入应用供给或默认环境。原版Chromium硬解、设备/syscall/跨进程FD中介、SharedImage前置条件、长稳、头显与Release仍未通过，P6-019继续进行。

---

[前篇：内置播放器、选片与控件（2）](player-2.md) · [后篇：标准硬解、队列与缓冲传输（2）](video-2.md)
