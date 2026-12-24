# Chromium 硬解接入与播放（1）

[浏览器与网页视频](README.md)

## 原版Chromium硬解实测与链接边界

2026-10-11在既有Debug1.0.17、Android16/API36、PICO OS6.2.0普通应用UID下直接核对官方Chromium153.0.8010.36-1；不使用root、不改权限/固件/内核、不换装APK或浏览器包，Android Release不在范围内。一次独立浏览器窗口，私有临时profile、本地固定4K60 H.264素材和CDP元数据采样；不重复此前标准消费者或GPU性能矩阵。

设备实际/usr/lib/chromium/chromium为325782488字节，SHA256为8dee915b6acdd643cdb4198666c29c96e5ffec0ba39bd3338be3d49884eddf13，与版本锁官方安装包中同一文件完全一致；安装包SHA256为9ce0132a90ab76641e79a8fc07207fde472daab51a1a2702e982f96a35dcf228。ELF中可见V4L2StatefulVideoDecoder/V4L2VideoDecoder标识，仅证明包含标识，不能独自证明后端已运行；固定ALARM配方use_vaapi=false、use_v4l2_codec=true保持有效。

独立诊断沿用原生Wayland、ANGLE/gles、disable-features=Vulkan和已接受no-sandbox，仅追加--enable-features=AcceleratedVideoDecoder,AcceleratedVideoDecodeLinuxGL请求硬解。不修改默认启动契约，不注入候选V4L2库；此检查定位GPU及平台解码选择前置条件，不是完整适配器接入测试。视频为既有bbb-source-2160p60.mp4，3840×2160、60fps、H.264 High；本地HTML静音自动播放并跳转30秒，素材SHA256为c2a51c74d405fd9e2dfbdbf1796156b520312b258a40190e1ed37e51a617cad6。

CDP Media报告kVideoDecoderName=FFmpegVideoDecoder、kIsPlatformVideoDecoder=false；SystemInfo报告video_decode=disabled_software、gpu_compositing=disabled_software、opengl=disabled_off，videoDecoding能力列表为空，GL实现(gl=none,angle=none)。浏览器日志实际出现Failed to initialize drm render node handle、EGL_NOT_INITIALIZED及Exiting GPU process due to errors during initialization。auxAttributes中的inProcessGpu=true是浏览器实际回退状态，本轮未设置in-process-gpu或single-process。请求硬解功能并未让原版浏览器使用硬件解码。

12.009718秒采样期间视频时间31.832630→43.743481秒，totalVideoFrames增加715、droppedVideoFrames增加401，差值314约26.15次/秒；两次paused=false、error=null。该差值是浏览器视频质量计数中的未丢弃帧，不能当作实际GPU交换、光学显示或完整解码帧率。未取得本轮Android Surface PixelCopy或头显画面，不声明像素/GPU Gate；单样本也不是受控软硬解对照。

实际ELF DT_NEEDED没有libavcodec/libavformat/libavutil/libffmpeg，目录未发现独立FFmpeg库，动态符号中没有avcodec/avformat/avutil公开入口。由此，替换Guest系统FFmpeg或预加载其公开avcodec接口不能改变该浏览器嵌入媒体栈。设备补充只读查询因Android拒绝后台启动RuntimeProbeService而未完成，已精确清理临时文件；随后在本地从同一官方包提取二进制，重新确认其SHA256与设备一致，用readelf核对全部动态符号。OpenH264仅有WelsCreateSVCEncoder/WelsDestroySVCEncoder两个未定义导入，没有WelsCreateDecoder；不能通过替换该编码器依赖为浏览器视频解码增加入口。提取文件检查后删除，不重复开窗。

固定版本源码中FFmpegVideoDecoder按codec ID调用avcodec_find_decoder，并通过自身帧池及get_buffer2管理三平面输出；没有通用V4L2设备选择入口。Wayland DRM render-node初始化还调用drmGetVersion验证真实FD，不能仅把KGSL FD传给GBM作为等价DRM节点。MailboxVideoFrameConverter为DMABUF帧创建NativePixmap SharedImage；当前SharedImage注册前置条件与此前结论一致，没有通过换RGB或软件帧宣称原版V4L2硬解完成。

进一步核对固定版本WaylandSurfaceFactory：CreateNativePixmapFromHandle确实有无GBM时包装真实dma-buf的局部分支，但SupportsNativePixmaps仍要求GetGbmDevice非空，并对软件GL明确返回false；SharedImageFactory据此决定是否注册OzoneImageBackingFactory。因此，单看dma-buf导入函数存在或让SwiftShader能显示窗口，都不足以证明平台硬解帧可以实际进入浏览器SharedImage路径。该源码核对没有新增真机GPU通过证据。

官方核对：[WaylandSurfaceFactory](https://github.com/chromium/chromium/blob/153.0.8010.36/ui/ozone/platform/wayland/gpu/wayland_surface_factory.cc)、[SharedImageFactory](https://github.com/chromium/chromium/blob/153.0.8010.36/gpu/command_buffer/service/shared_image/shared_image_factory.cc)、[固定ALARM配方](https://github.com/archlinuxarm/PKGBUILDs/blob/3d45100a45e945ac14f0fbb0c6e67c5540f9e6c9/extra/chromium/PKGBUILD)、[FFmpegVideoDecoder](https://github.com/chromium/chromium/blob/153.0.8010.36/media/filters/ffmpeg_video_decoder.cc)、[DRM render-node初始化](https://github.com/chromium/chromium/blob/153.0.8010.36/ui/ozone/platform/wayland/common/drm_render_node_handle.cc)、[Mailbox帧转换](https://github.com/chromium/chromium/blob/153.0.8010.36/media/gpu/chromeos/mailbox_video_frame_converter.cc)。

| 层级 | 当前建议及依据 |
|---|---|
| Host | 保留现有UID权限；GPU初始化失败，禁止改设备控制。 |
| PRoot | 不伪造设备或成功；libc候选尚不能提供跨进程设备合同。 |
| Linux公共环境 | 系统FFmpeg已有硬解证据；替换它不能接管浏览器媒体栈。 |
| 共享平台 | 先寻找现有权限内真实NativePixmap/GPU路径，尚无完成证据。 |
| 应用 | 保持官方包及默认启动，平台硬解本次未生效。 |

原始installed.json、package-comparison.json、runtime-result.json、linkage.json及openh264-linkage.json保存在不入库tmp/chromium-standard-goal；浏览器正常退出、临时profile/HTML/设备脚本精确清理，最终Linux窗口清单为空。没有新产品代码或默认环境变更。P6-019与P6.3-010仍未完成；下一步须先解决合法GPU帧消费前置条件，继续补V4L2控制项或更换系统FFmpeg不能代替该证据。

## Chromium Host硬解源码候选

2026-10-11用户授权修改Chromium源码并使用专用服务器编译，本轮只做视频硬件解码。固定上游153.0.8010.36、commit507c6ee3e2f3b2ca0e660547e5b9ea4820c67f4c，0001新增Host v2/CPU帧后端，0002补Linux解码沙箱显式日志头；补丁及输入/结果hash检查通过。完整Wayland ARM64浏览器已编译成功（24路、关闭LTO/PGO/符号），ELF SHA256为69ce9e6894e9cbf04b24cc0b99dae0e82b98ab46734bb54bbf296994106480ac。独立POSIX客户端7项真实socket主机mock、正反补丁检查与ARM64后端编译证据保持；主机检查不能替代设备运行。

在当前Debug1.0.17、Android16/API36及普通应用UID下，将导出的独立运行目录部署到Linux用户home，并建立chromium-host-codec.desktop本地入口（“Chromium 硬解候选”，归其他应用），使用独立配置目录。归档与设备ELF摘要核验通过，应用中心正常打开该本地入口；官方pacman包153.0.8010.36-1、原入口及用户资料不变，未发布新签名供给、换装APK或进入Android Release。本轮属于源码候选的本地运行验证，不把用户目录部署记录成PackageService签名安装事务。

固定既有BBB H.264素材3840×2160/60fps（SHA256 c2a51c74d405fd9e2dfbdbf1796156b520312b258a40190e1ed37e51a617cad6）。浏览器Media域报告MediaCodecVideoDecoder、kIsPlatformVideoDecoder=true与3840×2160，Host guest_codec_open对应真实c2.qti.avc.decoder.low_latency、hardware=true、protocol_version=2及cpu_yuv_copy；同一会话关闭摘要记录1,704帧。暂停、seek到20秒及恢复播放均运行，未记录Media域错误；这证明Chromium源码候选实际消费了Host硬件解码，不能推导原版浏览器或通用Linux接口已支持。

自动测试时呈现检查未通过：启动结果Command:TimedOut不是成功回执；只读observe-windows报告PRESENT/registeredLinuxWindows=1，实际Surface列表为空，系统Activity快照没有本应用的Linux内容Activity，因此没有实际PixelCopy或头显画面证据。恢复应用前台后仍无Surface，具体原因待定位，不按应用名绕过PICO窗口合同，也不以视频元素可播放冒充空间窗口可用。自有测试窗口内30秒样本totalVideoFrames增加1,058、droppedVideoFrames增加777、requestVideoFrameCallback增加242（约8.07次/秒），视频时钟只前进18.02秒；这不是正常可见窗口的性能验收，既不能宣称60fps，也不能据此比较最终显示软硬解收益。CPU复制与软件合成限制继续存在，后续同条件软硬解对照与实际像素见下节；长稳及头显最终合成未验。

测试结束通过CDP关闭自有浏览器，删除临时ADB forward、调试端口参数、测试页面和本轮独立测试profile，保留运行目录及正常本地入口供用户使用；未关闭用户窗口或清除原Chromium资料。导出归档、摘要与原始证据仅保存在该应用workspace和项目tmp，补丁及复现入口见[源码候选](../../../AppCenterServer/apps/chromium/patches/README.md)。P6.3-010-I05的当前供给与完成范围见[商城供给](frames.md#chromium特供版商城供给与硬解完成)，有效诊断见[分段诊断](#chromium硬解分段诊断与性能修复)；P6-019标准适配不因应用补丁完成。低延迟WebCodecs/WebRTC、加密、Main10/HDR、AV1、视频编码及浏览器窗口GPU未在本轮证明。

2026-10-11用户从头显打开本地候选后，只读当前窗口快照取得有效1971×1378 Android Surface，窗口身份为候选入口；最新同一浏览器渲染进程的Host日志再次记录真实c2.qti.avc.decoder.low_latency、1920×1080、hardware=true和protocol_version=2。此前自动测试时无Surface的状态已恢复，不改写当时样本；本次未干预用户网页、未抓取页面像素或完成同条件软硬解帧率对照，故不能宣称Chromium显示帧数提高或达到60fps。

## Chromium硬解分段诊断与性能修复

2026-10-11针对硬解消费路径性能低于软件解码的现象，用户授权编译媒体诊断版Chromium并在当前设备复验。本轮继续使用Debug1.0.17、普通应用UID、单PRoot/Smithay与既有BBB 3840×2160/60fps H.264；没有root、固件、权限或Android APK变更，Android Release不在本轮范围。固定Chromium153.0.8010.36源码与原GN配置不变，媒体/Viz trace及每2秒的有界累计诊断不记录页面内容或码流；不是将整浏览器改成低优化Debug构建。源码候选新增批量IPC、真实背压等待、8槽帧池及受控软件纹理缩放，未完成正式签名供给或管理员审核。

实际调用分段证明存在两处不同成本。r3旧传输有效出帧区间中，每帧接收约21.07ms、分配约7.16ms，约79.92次poll；批量头与先非阻塞读写、遇EAGAIN再等待将poll降至约14.49次，但仍需分配，因此仅改传输没有稳定播放收益。r4在最后VideoFrame所有者释放后才复用8槽I420内存，活跃2秒区间的接收中位11.20ms、分配约0.000285ms，旧路径分别约17.84ms及6.10ms；这些区间吞吐不等于整段实际60fps。回调排队约0.26ms、帧包装约0.035ms，没有证据支持将其列为主要瓶颈。所有权、generation、格式校验、Host两连接限制、超时、EOS与真实flush保持。

另一处独立瓶颈是Viz的SoftwareRenderer::DrawTextureQuad：原始4K纹理缩放到当前窗口，每次绘制约80～86ms；这发生在真实硬解之后，不能靠MediaCodec名称或额外解码速度消除。0003仅加trace；0004在显式SPATIAL_VIDEO_SOFTWARE_PRESCALE=1下，对边界精确的整数子区域、不透明、无颜色过滤且轴对齐缩小的BGRA纹理，先用libyuv双线性缩放至物理目标像素，再由Skia按像素对齐绘制。其它格式、非整数裁切、透明、颜色变换和旋转沿原路径。解码自然尺寸仍3840×2160，Android Surface仍1920×1080，不是降低源视频分辨率，也不是GPU/零拷贝。软件解码纹理实际高2178、可见高2160；最终实现对精确整数裁切提供同样缩放，避免仅优化完整硬解纹理造成不公平对照。官方依据：[软件绘制](https://github.com/chromium/chromium/blob/153.0.8010.36/components/viz/service/display/software_renderer.cc)、[媒体资源更新](https://github.com/chromium/chromium/blob/153.0.8010.36/media/renderers/video_resource_updater.cc)。

缩放像素改为受图像最后引用保护的有界所有权池。早期暂停黑帧与停更同时受空间可见性影响，不能仅以单点截图归因内存复用；最终采用SkData租约释放后才归还缓冲，避免依赖借用可变像素的生命周期。独立快照质量复验中，同一媒体时间戳20.000秒的暂停/seek画面取得真实1920×1080 PixelCopy，优化与原绘制的固定视频区域（x205..1715、y230..950）平均绝对差0.556/255、95%差≤1、99%差≤2、最大差4、PSNR50.37dB；目视内容、颜色与比例正常。最终r8直接写入8槽所有权池，由SkData::MakeWithProc的释放回调持有租约，RasterFromData发布不可变图像；最后引用释放后才复用，既省去二次复制又避免逐帧分配。质量结果覆盖本素材、时间戳和窗口尺寸，不能替代所有网页、格式、缩放或头显验收。

最终r8 ARM64 ELF SHA256为a193c517dc6e8eca3327c7ababf40bdf95e376bc901963e640c2ef094eeddfad，完整运行归档SHA256为42688406bbb2f181ae081445b07011923b4d60211ee1333650a56d12205f3837；完整增量编译、固定源码/补丁正反适用检查、设备ELF摘要通过。独立POSIX传输与内存池9项检查在快速及旧传输模式分别通过，覆盖完整12,441,600字节4K帧、分片与背压、8槽上限、指针复用、跨线程归还及最后所有者释放；主机测试不替代真机播放。

采样必须区分Android Surface存在、网页可见和PICO空间可见。实际日志记录focused=false、onstage=true、sighted=false、tier=0时，平台按既有Hidden合同停止帧回执；浏览器仍可解码及增加totalVideoFrames，但Viz的DrawAndSwap和视频回调可为0，PixelCopy重复最后画面。该行为未证明解码或缩放代码故障。未连续约束空间状态的早期对照只能作为分段定位线索，不能把计数中位数作为持续可见视频帧率。2026-10-11已核对官方全球英文索引（语料PICO OS6.1）及[WindowContainer状态](https://developer.picoxr.com/llmstxt/document/spatial/en/spatial-sdk_spatial-container_manage-windowcontainers_manage-the-lifecycle-and-state-of-a-windowcontainer.md)；官方定义焦点、完整入视野和部分入视野，不证明当前PICO OS6.2设备的具体时序，实际隐藏与回执以本轮日志为准。

最终性能实验仅在每个自有临时窗口使用当前Debug已有SET_VISIBILITY探针固定native合成回执为Focused，排除头显视线变化；官方、r8软件及r8硬解各3个30秒样本，r8关闭缩放优化另取1个控制样本，实际Surface1920×1080、viewport1536×721、同素材、同启动参数与预热。不改变产品可见性策略或后台节流，不伪造GPU/硬解；计数、media/viz trace及实际PixelCopy同时检查。每个条件finally执行UNPIN_VISIBILITY，正常运行恢复真实PICO状态。该对照属于固定回执节奏的Debug渲染实验，不是用户正常注视、其它空间窗口共存或头显最终显示验收。

| 条件 | 样本数 | 保留帧中位（fps） | 视频回调中位（次/秒） | 首样本Viz提交（次/秒） | 30秒视频时钟中位（秒） | Guest CPU中位（核） |
|---|---|---|---|---|---|---|
| 官方软解 | 3 | 25.70 | 34.36 | 26.13 | 29.99 | 2.30 |
| r8软解＋缩放池 | 3 | 50.46 | 48.16 | 47.52 | 29.99 | 2.41 |
| r8硬解＋原绘制 | 1 | 19.79 | 20.56 | 11.50 | 30.06 | 1.29 |
| r8硬解＋缩放池 | 3 | 49.15 | 53.72 | 48.16 | 30.02 | 1.24 |

硬解的真实后端为c2.qti.avc.decoder.low_latency、hardware=true、3840×2160、Host v2/cpu_yuv_copy，同一测试解码会话累计7,522帧；Media域保持MediaCodecVideoDecoder与平台解码=true，没有回退或播放错误。官方及r8软件组为FFmpegVideoDecoder。单样本原绘制控制中，纹理绘制中位74.50ms、DrawAndSwap77.27ms；启用缩放池后，硬解纹理7.75ms/合成9.95ms，软件纹理7.62ms/合成9.72ms。单样本控制说明当前绘制成本，不能作为三样本中位或独立统计显著性。

对照证明修复绘制后，源码硬解候选的保留帧较官方约提高91.3%，但改版软解也明显改善；同r8硬解49.15与软解50.46fps接近，不证明硬解有显著独立显示帧率优势。硬解Guest CPU中位1.24核，软解2.41核，下降约48.5%；统计只包含PID集合稳定的Chromium进程，不含Android Host桥，不能据此宣称总系统功耗或CPU减半。全部热状态3；固定回执、顺序及未控制系统共存负载的限制保持。浏览器媒体保留帧/回调、Viz提交、Host GPU输出及头显最终显示是不同指标；尚未达到持续60fps、浏览器GPU或零拷贝Gate。

固定回执条件下，软硬解优化与原绘制同一20.000秒画面均取得实际PixelCopy，视频区域差异MAE0.556/255、PSNR50.37dB，95%≤1、99%≤2、最大4；截图检查色彩、比例和内容正常。官方、软件/硬件对照、原绘制控制均使用不同临时profile；结束精确撤销每个窗口的visibility pin并关闭自有浏览器，删除ADB forward、HTML及测试profile。

交付将现有chromium-host-codec.desktop（Chromium 硬解候选）指向r8，并显式设置SPATIAL_VIDEO_SOFTWARE_PRESCALE=1；用户既有r2配置目录和官方包/入口保留。通过该精确本地入口、独立测试profile再次取得真实4K画面与30秒播放，保留帧48.29fps、回调53.16次/秒；1280×720→1920×1080缩放、暂停/seek/恢复、实际视频进出全屏及PixelCopy通过。撤销诊断pin后重新显示同窗口，保留相同window/generation/peer/tag，正常5秒播放增加230次视频回调，证明正常可见路径仍更新；该短样本不充当长期性能或头显验收。交付入口没有诊断计数开关、CDP端口、测试URL或visibility pin。官方签名供给未替换，管理员确认、完整网页格式矩阵、长稳及头显验收开放。

本轮临时r3～r7运行目录与r3～r8诊断desktop入口已清理；应用中心只保留官方Chromium及既有Chromium硬解候选。r2运行目录保留作回退，用户配置未清除。最终自有测试窗口为空，全部visibility pin按对应windowId撤销；原始trace、采样、像素及构建归档保存在本应用workspace和项目tmp，不进入Git；公共源码锁与补丁按配方维护。

---

[前篇：Chromium 启动、沙箱与图形（2）](chromium-2.md) · [后篇：Chromium 硬解接入与播放（2）](decoding-2.md)
