# Moonlight 硬解桥与弹窗

[微信、通信与远程连接](README.md)

## Moonlight 启动闪屏与硬解诊断（续）

### Moonlight 硬解桥实施与验证

2026-10-08按更新故障流程复核范围：宿主公开接口有真实硬解输出，Guest缺少跨域调用是具体机制，共享桥属于管理员明确授权且实机可行的本轮目标；不改固件、权限、PRoot隔离或窗口架构。闪白只保留证据和待定位状态，本轮执行一次无窗口协议/性能检查及一次正常入口开闭，最大一个测试窗口，完整矩阵零次；达到本机硬解与弹窗证据后停止。

最终Debug客户端清单1.0.12，Moonlight标准包6.1.0-9，私有FFmpeg9.0.2/libavcodec63。APK SHA-256为575b169837eefc00420522f54ef4463a1cc34dcd5fa149cbfea5b0de10329067；同Debug签名覆盖安装，dataReset=false，未清应用数据、rootfs或Linux home。正常PackageService签名update为Completed、reindexFailed=false，实际安装版本6.1.0-9，既有已装入口及内置终端保留。目录签名、客户端身份及12合集/14入口统一数据库契约通过；本地开发USB转发仅改变配置端口，不改变TLS、签名或权限。

[codec-bridge模块](../../../SpatialStudio/codec-bridge/AGENTS.md)及[协议v1](../../../SpatialStudio/codec-bridge/PROTOCOL.md)由启动器注入端点与真实UID；Host只选非secure硬件AVC/HEVC，双方校验peer UID，尺寸、长度、等待与双连接预算有界，断开、异常或会话停止释放codec。宿主Image由NDK函数按真实crop、rowStride、pixelStride和buffer边界收拢为I420，Guest复制进AVFrame，明确为cpu_yuv_copy；保留单PRoot、既有Guest GPU颜色转换与L1呈现，不宣称零拷贝。

[FFmpeg源码补丁与构建](../../../AppCenterServer/apps/moonlight/patches/README.md)固定来源/hash及工具链，附加库仅安装到usr/lib/spatialstudio-codec，本包ELF通过RUNPATH使用，不替换系统FFmpeg。Moonlight原程序、测试帧、自检和警告条件保留；原FFmpeg缺少Android公开接口的跨域消费者，PRoot不应虚构此接口。诊断工具匹配该私有库的源码、头文件和ABI，不将私有LD_LIBRARY_PATH注入其它系统应用。

| 正式Debug检查 | 实际结果 | 证明边界 |
|---|---|---|
| AVC/HEVC测试帧 | 各输出1280×720 I420共1382400字节，与软件参考逐字节一致 | 真实解码与plane收拢正确，不等同网络串流 |
| 1080p60素材，各120帧 | AVC 838.97ms、143.03fps；HEVC 826.57ms、145.18fps | 单次无窗口吞吐，不能承诺端到端60fps或头显延迟 |
| flush、EOS、close | AVC/HEVC均在flush后出帧，PTS12345/23456正确，正常释放 | 当前协议基本生命周期通过 |
| 不支持codec、10bit、越界尺寸、超长packet | 四项返回负状态并关闭 | 已检查的拒绝条件通过，非完整安全矩阵 |
| 正常应用中心入口 | Moonlight选择hevc_spatial，实际c2.qti.hevc.decoder.low_latency输出1帧后释放 | 原应用自检通过，非单纯枚举 |
| 实际Surface | 1608×791，计算机列表完整，无硬解缺失弹窗 | 自检完成后的PixelCopy，不覆盖全部启动瞬态 |
| 管理员目视 | 本次启动没有闪屏 | 一次启动改善；拖动缩放、重复启动及闪白因果未证 |

日志关键证据为07:18:33.045Z的guest_codec_open（hardware=true、HEVC、1280×720），07:18:33.165Z的guest_codec_close（frames=1、peer_closed）；session output记录Spatial MediaCodec hardware decoder及Chose SdlRenderer for codec hevc_spatial。原AV1/Main10尝试和VAAPI失败日志仍可能出现，随后8bit HEVC自检成功；不能将前面的不支持格式日志解释为全部硬解失败。[Moonlight6.1.0上游实现](https://github.com/moonlight-stream/moonlight-qt/blob/v6.1.0/app/streaming/video/ffmpeg.cpp)允许注册实际硬件FFmpeg decoder并以测试帧验证。本机证据保存在tmp/moonlight-codec-work及tmp/spatial-device-debug，不入Git。

AVC/HEVC本机硬解与缺失弹窗问题已解决；应用仍为unverified，管理员尚未配对，网络串流、音画同步、实际低延迟效果、高刷/共存、AV1、Main10/HDR未验证或未开放。当前Debug版本的清屏根因、窗口回归及原弹窗头显复验见[弹窗根因及验证](#moonlight-手动添加计算机弹窗闪屏)，不能将本机硬解通过继承为网络串流验收。

本轮自建Moonlight窗口、Guest临时协议/解码工具、码流与原始YUV、ART探针和候选临时库已精确清理；保留产品模块、签名包、最终Debug与脱敏结果。



### Moonlight 手动添加计算机弹窗闪屏

2026-10-09最终Debug客户端1.0.15、Moonlight6.1.0-9、Qt6.11.2、Guest Mesa26.2.2/GPU rev16，Host为Android16/PICO OS6.2、Spatial BOM6.0.0。APK SHA-256为1fcd9ef28f61e96785ab4c09f4dc4cc258b7c9d0f6c4f302b5f6b7b208e3f78d；同Debug签名覆盖安装，dataReset=false，未清应用数据、rootfs或Linux home。APK、GPU供给标记及实际加载库摘要一致；最终正常应用中心入口的添加计算机弹窗已打开并获得焦点，管理员确认“不再频闪”。该故障在当前版本及配置下复验通过，应用保持unverified，串流尚未配对。

根因的可观察机制位于Guest Turnip A840清屏分支：应用请求完整清屏后，实际附件仍保留旧底色，半透明模态遮罩继续混合形成反复变亮。[Moonlight6.1.0对话框](https://github.com/moonlight-stream/moonlight-qt/blob/v6.1.0/app/gui/NavigableDialog.qml)复用ApplicationWindow内容树；[Qt6.11.2 Material Dialog](https://github.com/qt/qtdeclarative/blob/v6.11.2/src/quickcontrols/material/Dialog.qml)使用模态遮罩，[暗主题遮罩](https://github.com/qt/qtdeclarative/blob/v6.11.2/src/quickcontrols/material/qquickmaterialstyle.cpp)为0x99fafafa。RGB48底色正常混合一次约为169，再次混合得到218、237；源FBO在提交Host前已出现清屏残留，完整写掩码、scissor关闭、GL错误为零。焦点保持且硬解自检已释放，持续频闪期间未重建解码器。GPU内部失效究竟涉及固件执行、缓存还是其它状态尚未唯一证明。

直接根因修复为[0007](../../../upstream/patches/mesa/0007-a840-use-gpu-blit-clears.patch)：仅在已识别Adreno840芯片的GPUProps设置has_generic_clear=False，使用Turnip既有GMEM/sysmem GPU blit清屏。保持真实GPU、图形API及正常材质，不按应用名称配置。发布时重建Mesa制品、更新manifest摘要并提升GPU_PROVISION_REV；当前标记为gpu-rev-16-mesa-26.2.2-a840-gpu-blit-clears。补丁选择的机制与独立对照一致，但有限采样及一次头显复验不证明全部工作负载或长期稳定性。

| 检查 | 实际结果 | 证明边界 |
|---|---|---|
| 修复前原弹窗Surface | 1608×791内容完整，背景169、218、237交替 | 源像素异常，PixelCopy不代表头显最终合成 |
| generic clear默认路径 | rev14缩放前后94个源样本中32个异常，验证层错误0 | 零报错不等于颜色正确 |
| GPU blit独立对照 | 同版实际Turnip，缩放前后94/94正常，清屏后均48，正常关闭 | 已有GPU路径的因果干预，不代替产品默认验收 |
| rev16产品默认路径 | 缩放前后94/94源帧均169，清屏后均48，实际验证层错误0，正常关闭 | 映射验证层且安装回调；没有进程芯片覆盖或替代ICD |
| 最终完整quick回归 | 178.5秒、单轮开闭，全部脚本断言通过 | Vulkan/Turnip及OpenGL/Zink真实L1像素、方向、全屏、自然缩放、双顶层/parent/popup/subsurface、正常及强制关闭 |
| 正常Moonlight原弹窗 | 正常入口实际出窗，添加弹窗Surface完整，底色169，管理员确认不再频闪 | 当前版本原触发操作通过；未扩大为全部头显场景 |
| 当前本机硬解 | 03:01:09.617Z hardware=true，QTI HEVC解码；03:01:09.746Z输出1帧后正常释放，应用选择hevc_spatial | 真实本机自检，不是网络串流验收；AVC独立通过证据见下述链接 |

既有共享同步、完整纹理刷新及透明输出修复保留。[内核dma-buf合同](https://docs.kernel.org/driver-api/dma-buf.html)要求先等待GPU完成，再以START/END包围CPU访问；错误和超时不能当成就绪。同步失败时保留同尺寸last_good，没有有效旧图的新尺寸整帧延期，最长1秒，不呈现缺失元素的树。[Smithay0.7.0损伤](https://github.com/Smithay/smithay/blob/v0.7.0/src/backend/renderer/utils/wayland.rs)相对于renderer上次看到的surface commit，而纹理缓存属于不同wl_buffer槽位；没有逐缓存图像的损伤历史时采用完整刷新，上传量可观测。这些公共合同修复单独不足以消除原频闪。

另有两项实际日志错误已独立修复，不能全部归为上述清屏根因。0005修复Kopper提前复用呈现信号量：绘制timeline不保证呈现等待完成，交换链图像重新获取后的等待才允许复用；异步回调完成后退休资源，保持已有未扩展WSI的QueueWaitIdle约定，依据[Khronos复用规则](https://docs.vulkan.org/guide/latest/swapchain_semaphore_reuse.html)。0006在最终附件准备处覆盖延迟及最终深度/模板CLEAR，并用完整读写访问掩码生成一次屏障，避免GENERAL路径分拆屏障后省略清屏写同步。最终Debug缩放前后94个源帧的实际验证层错误0，完整窗口回归通过；呈现VUID-vkQueueSubmit-pSignalSemaphores-00067及SYNC-HAZARD-WRITE-AFTER-WRITE未再出现。

交付构建还修复了公共缓存失效规则：重新解包锁定tarball恢复旧头文件mtime，移除结构字段后Ninja复用旧布局对象，曾导致GPU堆错读为1字节。源码布局检查得到新dev_info大小792、heap偏移8272；旧大小796、heap偏移8280，新heap.flags也位于8280，值为1，解释了错位读取。脚本现比较源码包、补丁、脚本及编译模式摘要，输入变化时清理对象缓存；rev16完整重建后真实堆分配、实际GL/Vulkan出图及完整回归通过。该构建问题与原弹窗清屏问题分别归因，不解释为宿主硬件能力缺失。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：维持当前权限与窗口架构 | 已有实际GPU输出及公开硬解接口 |
| PRoot | 不改：没有新增调用转译错误证据 | 异常在GPU清屏与混合路径 |
| Linux公共环境 | 修复：芯片清屏分支选择与附件同步 | 同版generic clear异常，GPU blit对照及产品正常 |
| 共享平台 | 修复：保留同步与纹理历史合同修正 | 公共缺陷独立成立，最终模块回归通过 |
| 应用自身 | 不改：维持正常材质与输入行为 | 源附件在正确清屏请求之后仍残留旧色 |

当前正常入口回执为Command:TimedOut，表示前台程序未在命令等待预算内退出；实际成功运行依据真实窗口、Surface、peer及交互证据，而非回执。目标进程只加载默认/opt/spatial-gpu库和ICD，没有LD_PRELOAD、验证层、芯片覆盖或替代驱动。焦点使用管理页同一“显示窗口”产品路径核对。[PICO官方窗口状态文档](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_管理-windowcontainer-的生命周期和状态.md)区分focused、onstage与sighted；2026-10-08官方索引声明OS6.1语料，设备OS6.2状态及最终体验以实测为准。

本机硬解缺失弹窗已解决，AVC/HEVC输出、拒绝条件和协议生命周期证据见[硬解桥验证](#moonlight-硬解桥实施与验证)。最终Debug原弹窗频闪已解决；实际网络串流、端到端60fps及共存、AV1、Main10/HDR和清屏实现的性能差异未验证。Release不在本轮范围。自有诊断窗口、Guest读回库、验证层副本、缓存/等待开关及RD副本已精确清理，正常Moonlight保留供用户使用；原始证据仅保存在本机忽略目录，不入Git。

### 既有像素对照与硬解边界

通用输出密度修复保持：在Wayland client身份校验后、insert/registry dispatch前初始化output密度，提交/销毁同步surface树的output enter/leave，不按应用名特判。修复前Qt首绑scale1、随后才更新scale2，buffer_scale未同步，实际主界面被裁切；修复后首绑scale2、buffer_scale2、逻辑geometry1286×633与完整Surface布局已真机证明。完整布局通过不等于闪屏解决，当前状态见[弹窗诊断](#moonlight-手动添加计算机弹窗闪屏)。

升级前Moonlight6.1.0-7、Qt6.11.2与Mesa26.2.2的启动段密集PixelCopy取得以下证据：默认GPU180/180张、单项完整上传178/180张、单项Host blit透明clear179/180张均仍有背景169↔218或近白跳变；软件Qt177/180张在弹窗出现后保持169，未获头显确认。每轮180请求、缩略输出256×125、原Surface1608×791且没有resize。这排除了“末段稳定截图就证明启动无闪白”的说法，但没有证明具体责任层。软件路径未进入产品，也不计GPU Gate通过；当前完整刷新依据缓冲纹理历史合同、Host clear依据透明输出合同保留，各自修复范围与原频闪分开判断。

VAAPI/VDPAU及Turnip Vulkan视频扩展的宿主限制保持；图形GPU出图不等于硬件视频解码。升级前入口未接入Host解码，当前AVC/HEVC实际硬件输出及缺失弹窗已解决，见[硬解桥验证](#moonlight-硬解桥实施与验证)。网络串流、音画同步与实际时延不由本机解码或弹窗消失推导。

官方依据为[Wayland输出与surface合同](https://wayland.freedesktop.org/docs/html/apa.html#protocol-spec-wl_surface)、[Qt6.11.2 Wayland窗口实现](https://github.com/qt/qtbase/blob/v6.11.2/src/plugins/platforms/wayland/qwaylandwindow.cpp)、[Moonlight6.1.0主程序](https://github.com/moonlight-stream/moonlight-qt/blob/v6.1.0/app/main.cpp)及[EGL交换语义](https://github.com/KhronosGroup/EGL-Registry/blob/main/sdk/docs/man/eglSwapBuffers.xml)；这些合同不能独自证明当前频闪根因。当前Debug构建与未证明范围统一见上述弹窗诊断。

---

[前篇：Moonlight 闪屏与解码能力](moonlight.md) · [后篇：Remmina 远程连接](remote.md)
