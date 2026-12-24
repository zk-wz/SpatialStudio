# Moonlight 闪屏与解码能力

[微信、通信与远程连接](README.md)

## Moonlight 启动闪屏与硬解诊断

### 当前设备启动与缩放日志

升级前2026-10-08的moonlight-qt6.1.0-7日志记录刚打开约2～3秒及拖动缩放闪屏，固件build为20260929123621。以下UTC区间保留公共同步缺陷的直接证据；当前版本与原故障复验结果见[弹窗根因及验证](streaming.md#moonlight-手动添加计算机弹窗闪屏)。

| 范围 | 直接证据 | 判断边界 |
|---|---|---|
| 04:24:16.820～04:24:21.208的前次窗口 | Surface始终1608×791；258次L1 fence检查，46次未就绪并保留上一帧 | 启动时确有同步超时；没有反复重建Surface的证据 |
| 当前窗口04:27:08.353起的前三秒 | 137次呈现，42次fence未就绪均保留上一帧 | 没有逐帧闪白像素与fence的对应关系 |
| 04:27:28.843～04:27:31.600缩放段 | 127次呈现、116个新dma-buf；13次fence未就绪，7次保留上一帧、6次仍上传新纹理 | 同步缺口已落实到代码和执行路径；白帧因果尚未实验证明 |
| 当前窗口稳定截图 | Surface1768×1064，硬解警告、灰色背景与控件完整可见 | 单张截图不覆盖启动或缩放瞬态 |

升级前共享实现的具体缺口位于`native/crates/host-renderer/src/tree.rs`的L1导入：上一张完整纹理必须与新buffer尺寸一致，否则被过滤；fence等待5ms未就绪且没有匹配纹理时仍继续上传。缩放段在04:27:29.101、29.180、30.525、30.906、31.183、31.413出现这条路径，紧随其后的呈现均为`l1_allocations=1`，单帧耗时约24～38ms。`linear.rs`的`sync_start/sync_end`还忽略同步调用结果，现有日志不能判断这些调用是否成功。不能因为随后调用CPU缓存同步就认定GPU已完成；[Linux 6.6官方dma-buf契约](https://kernel.org/doc/html/v6.6/driver-api/dma-buf.html)明确区分缓存一致性与设备完成同步，调用者仍须等待buffer可读。本轮联网核对日期为2026-10-08。

当前共享L1已修正首帧/新尺寸同步、缓存同步错误和纹理历史合同，具体实施与动态证据见[弹窗诊断](streaming.md#moonlight-手动添加计算机弹窗闪屏)。升级前六次未就绪上传证明该合同缺口存在；这些公共修复单独不能消除源附件残留，当前A840清屏分支修复后的原弹窗已复验通过。

升级前应用启动输出包含VAAPI初始化失败、VDPAU不支持Wayland、缺少Vulkan视频解码扩展及H.264最终选择yuv420p；这是硬解能力自检失败。[Moonlight 6.1.0自检实现](https://github.com/moonlight-stream/moonlight-qt/blob/v6.1.0/app/backend/systemproperties.cpp)在隐藏SDL测试窗口检查解码器后销毁它，[主界面实现](https://github.com/moonlight-stream/moonlight-qt/blob/v6.1.0/app/gui/main.qml)依据结果打开警告。日志中的多次渲染器初始化不能等同实际串流或Qt主窗反复换renderer；缩放时也会闪屏，不能将缺硬解认定为闪白根因。`guest_cmd_launch`的pending/TimedOut仅表示停止等待命令退出，窗口已正常映射；前次退出码0，未见该次Moonlight崩溃证据。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：不以硬解缺失解释主界面闪白 | 缩放也触发；Surface未反复销毁 |
| PRoot | 待查：仅有真实同步调用差异时再修 | 本轮未取得PRoot误传证据 |
| Linux公共环境 | 不改：保持当前签名依赖和GPU配置 | 自检错误不能证明公共包缺失 |
| 共享平台 | 修复：新尺寸就绪与纹理保留合同 | 公共同步缺陷及最终模块回归分别有证据 |
| 应用自身 | 不改：保持正常材质 | 当前源帧根因在芯片清屏分支，原弹窗已复验 |

本轮证据在本机`tmp/spatial-device-debug/`，不入库。复核入口为`scripts/device_debug.py windows`、按实时windowId执行`capture`及`collect`；用上述UTC区间筛选events.jsonl与events-native.jsonl，并对照session-output.log。本节保留升级前日志证据，当前同步返回值与弹窗像素证据见下述诊断；启动/缩放与头显逐帧对应、Release仍未证明。

### 当前设备硬解能力与接入条件

2026-10-08按管理员要求分析硬解可行性。本轮只读取设备`dumpsys media.player`、复用前述启动输出与既有宿主媒体证据，并核对官方源码；不启动播放、不开关窗口、不重启会话、不安装APK，完整矩阵零次。设备仍为Swan/Android16、固件build `20260929123621`，Moonlight Linux包 `6.1.0-7`。结论为：宿主具备硬解能力与已有实际使用基线，当前Linux入口缺少调用宿主硬解的后端；不能将Linux警告解释为整台设备没有硬件解码器。

| 格式 | 当前固件实际登记的非secure解码器 | 声明范围 | 实际验证边界 |
|---|---|---|---|
| H.264/AVC | `c2.qti.avc.decoder`及`.low_latency`变体 | vendor=1、software-only=0、hw-accelerated=1；Baseline/Main/High | 既有宿主AVC与1080p60解码基线保持；本轮未新解码 |
| H.265/HEVC | `c2.qti.hevc.decoder`及`.low_latency`变体 | 同上；Main/Main10及HDR profile | 既有宿主HEVC播放基线保持；Moonlight/HDR串流未验 |
| AV1 | `c2.qti.av1.decoder`及`.low_latency`变体 | 同上；Main8/Main10及HDR profile | 本轮仅枚举；实际解码及串流未验 |

三类解码器均声明Surface输出，能力点包含1920×1080且高于60fps；因此1080p60的AVC/HEVC宿主接入具有依据。但能力点、厂商hardware属性及max-concurrent-instances均不等同实际帧率、并发保障或头显时延，不能直接承诺4K/高刷/HDR。已有实际宿主范围见[媒体与性能](../media/player.md#媒体与性能)，当前Debug libmpv与旧framework成绩仍分别维护。[Android MediaCodecInfo](https://developer.android.com/reference/android/media/MediaCodecInfo)也说明hardware属性由厂商提供；具体可用性仍须真实码流、实际codec与输出帧证明。

低延迟变体的能力记录含`feature-low-latency=0`，此处不是运行时开关或“不支持”：[Android16能力解析](https://github.com/aosp-mirror/platform_frameworks_base/blob/android-16.0.0_r1/media/java/android/media/MediaCodecInfo.java)将存在的feature登记为supported，值大于0才登记required。[KEY_LOW_LATENCY](https://developer.android.com/reference/android/media/MediaFormat#KEY_LOW_LATENCY)是独立的解码配置请求；该请求能否生效及实际时延须配置返回值和码流验证，不能只按变体名称或能力字段验收。

关于“警告前尝试硬解是否造成闪屏”：[Moonlight6.1.0的getDecoderInfo](https://github.com/moonlight-stream/moonlight-qt/blob/v6.1.0/app/streaming/session.cpp)会依次测试HEVC Main10、AV1 Main10、普通HEVC及H.264，并可能尝试软件HDR渲染；[自检入口](https://github.com/moonlight-stream/moonlight-qt/blob/v6.1.0/app/backend/systemproperties.cpp)在Wayland专用线程里创建隐藏SDL窗口并等待测试完成，[主界面](https://github.com/moonlight-stream/moonlight-qt/blob/v6.1.0/app/gui/main.qml)随后根据结果显示警告。[FFmpegVideoDecoder](https://github.com/moonlight-stream/moonlight-qt/blob/v6.1.0/app/streaming/video/ffmpeg.cpp)的test-only使用测试帧初始化并验证解码，不是远端串流。自检确实可能通过图形资源建立/销毁或GPU负载间接诱发呈现异常，但本轮没有取得自检区间与白帧的严格时序对应；警告尚未可见不表示自检仍在执行。升级前日志未成功调用Android解码器，缩放在自检完成后仍闪屏；当前桥自检已真实出帧并释放，持续频闪另由清屏分支修复及原弹窗复验证明，不能以获得硬解代替显示根因修复。

升级前Linux入口的VAAPI初始化失败，VDPAU不支持当前Wayland路径，Turnip未提供所需Vulkan视频解码扩展，最终选择yuv420p。Android的QTI codec通过MediaCodec/Codec2体系访问，并非安装普通Linux驱动或强制硬解选项就能获得；PRoot的路径映射/fake UID不创建该接口。Android NDK的[libmediandk](https://developer.android.com/ndk/guides/stable_apis#media)及[FFmpeg MediaCodec后端](https://github.com/FFmpeg/FFmpeg/blob/n8.0/libavcodec/mediacodecdec.c)证明Android原生路径存在，不证明Arch glibc程序可以直接加载Android Bionic库或已经打通本项目跨域接口。

| 路线 | 可行性判断 | 尚缺工作 |
|---|---|---|
| 保持现有Linux包，仅切选项/装依赖 | 当前证据不支持获得硬解 | 没有可用的宿主解码调用与帧输出契约 |
| 为Linux入口接入宿主硬解桥 | 有依据，属于新增平台能力 | 压缩码流IPC、codec适配、输出Surface/窗口身份、音画与关闭恢复 |

当前Linux应用通过独立`codec-bridge`接入通用MediaCodec后端，首版回传紧密YUV420而非RGBA，保留Guest GPU颜色转换与L1窗口呈现；此路线有CPU复制，是否满足帧率须实际连续输出验证。宿主Surface直接输出属于后续优化，`media-bridge`宿主播放器不冒充此协议。推荐最小目标为单路1080p60 SDR AVC/HEVC，验明实际QTI实例、连续输出、低延迟效果及空间缩放/重建后再扩张。串流协议、音频、输入、网络抖动和PICO最终呈现会影响端到端体验，不能以解码吞吐独自完成串流验收；不重启已闭死的Guest-owned L2路线。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：利用公开MediaCodec接口 | 当前固件登记三类QTI硬解，已有宿主基线 |
| PRoot | 不改：不以虚拟身份或路径模拟解码接口 | Guest缺后端，不是已证调用转译错误 |
| Linux公共环境 | 不改：不以安装通用驱动冒充宿主接入 | 现有VAAPI/Vulkan检测失败 |
| 共享平台 | 修复：共享MediaCodec协议与有界原生帧复制 | 正式APK输出真实AVC/HEVC帧 |
| 应用自身 | 修复：私有FFmpeg添加真实硬解后端 | 原程序不具备宿主跨域调用 |

本轮官方资料读取日期2026-10-08。PICO中文索引工具访问失败，采用中国大陆英文索引，语料声明OS6.1；[视频概览](https://developer-cn.picoxr.com/llmstxt/document/spatial/en/spatial-sdk_video_video-overview.md)区分内置播放器与第三方Surface接入，不能证明当前OS6.2的码流性能，也不是现有Planar路径转ECS的决定。证据本地保存在`tmp/spatial-device-debug/`，不入库。当前共享桥与私有FFmpeg已通过正式Debug本机硬解及正常入口自检，硬解弹窗消失，保持unverified；AV1、Main10/HDR未开放，低延迟实际生效、Moonlight串流、高刷/共存、头显与Release仍未证明。管理员本轮已授权实施及必要验证，不重复无关完整矩阵。

### Guest 硬解实测与实施边界

2026-10-08，升级前Guest为FFmpeg n9.0.2/libavcodec63.1.102；固定H.264码流实测VAAPI无法创建设备、VDPAU无法打开X11 display、V4L2 M2M报Permission denied，Guest未见video或DRI节点。Vulkan缺少VK_KHR_video_decode_queue，命令exit0来自软件回退；系统FFmpeg未含可用MediaCodec后端。当前固件及运行架构不能向这些后端提供真实接口，停止该范围的兼容尝试，不以安装库、fake UID或放宽保护代替能力。

宿主公开MediaCodec在同一APK真实UID下已输出AVC/HEVC实际测试帧，证明受控跨域接入可行。AV1的Moonlight测试帧在已检查配置下未出帧，不能据枚举宣称可用，也不能据此否定所有AV1码流；AV1和Main10/HDR不纳入当前产品支持范围。不另建Android版应用、直接Surface呈现或替代运行架构，本轮只完成已授权的8bit AVC/HEVC共享协议与正常入口复验。

---

[前篇：QQ、Discord、Postman 与共享字体（2）](clients-2.md) · [后篇：Moonlight 硬解桥与弹窗](streaming.md)
