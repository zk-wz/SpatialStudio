# Chromium特供版 Host 硬解与构建

当前供给为Chromium特供版153.0.8010.36-2，默认实现对应已验证r9。0001至0004为默认补丁，源版本153.0.8010.36、上游commit与文件hash见source-lock.json，版本及完整构建输入见../versions/153.0.8010.36-2.json。本轮仅完成视频硬件解码；实际H264/QTI出帧、正常入口、缩放及全屏已验证，用户确认流畅。4K60同版软/硬解送合成次数52.63/52.41每秒，Guest CPU约2.01/0.99核，尚未证明独立显示帧率优势，不宣称稳定60fps或头显最终合成验收。

## 应用供给构建

从项目根目录执行固定源码构建，下载、源码、DEPS/CIPD工具、sysroot与产物均留在本应用workspace。compile.sh调用compile.py，按固定官方源码及四层补丁构建完整ARM64浏览器，GN参数见args.gn；输出完整资源树，随后沿用官方Arch包元数据包装并以项目密钥签名。新构建须按模块执行Debug运行验证，构建成功不能代替真实出帧。

```bash
AppCenterServer/apps/chromium/build.sh 153.0.8010.36-2
```

已验证r9导出包可以跳过重复全量编译，导入流程同时核对固定归档及chrome ELF摘要，并生成相同版本的标准Arch签名包；新源码构建与导入不能覆盖已经生成的同版本包。

```bash
AppCenterServer/apps/chromium/build.sh 153.0.8010.36-2 --import-runtime "$R9_ARCHIVE"
```

单应用独立构建清单为client-versions/chromium-codec-r9.json；当前本地完整客户端批次使用client-versions/1.0.18.json，依赖其它工作区的既有供给配方，按其各自任务维护；新增签名发布时显式授权Chromium启动契约更新。旧repository版本锁仅为官方包装基包及版本追溯，当前客户端只选择source修订。构建脚本已纳入配方；新增depot_tools锁定包的独立全量重建仍需服务器复核，当前发布使用已经完成全量编译及真机验证的r9产物。

0005-optional-media-latency-trace.patch保存r10延迟诊断插桩，需要先应用0001至0004；它只记录有界标量时间与generation，不改变调度，默认版本锁不应用该补丁。

source-lock中的status仅为冻结源码准备标签，不作为制品或运行验收状态；实际构建以固定r9归档、ELF及标准包回执为准，硬解完成按真实出帧与用户确认记录。

## 问题与责任

Linux官方包的平台V4L2后端依赖当前不可用的DRM/GBM及NativePixmap/SharedImage初始化；系统FFmpeg也不能接管浏览器内嵌媒体栈。用户已授权修改浏览器源码；候选新增真实Host-backed VideoDecoder，从DefaultDecoderFactory直接注册，绕开gpu_factories的解码启用条件，保留原平台及软件后端。它不伪造Linux设备、GBM、GPU能力或保护检查，不修改Wayland/窗口架构。下层MediaCodec桥只能交付真实帧，不能替未修改的浏览器增加消费者，因此修改承担消费合同的浏览器媒体层。

执行路径为Chromium解复用/Annex-B转换→有界Host v2 Unix协议→Android硬件MediaCodec→紧密I420→受所有权保护的普通内存VideoFrame→现有浏览器合成。CPU图像复制与软件窗口合成均保留；不是零拷贝，也不宣称4K60、浏览器窗口GPU或头显验收通过。GetDecoderType沿用真实Android硬解类别kMediaCodec，只有实际Host硬件配置成功才初始化成功；类别/名称不能代替真实出帧证据。

## 已落实的源码合同

| 当前阻断或要求 | 候选处理 |
|---|---|
| GPU工厂不可用时不选择外部解码器 | 在独立编译开关下注册CPU帧后端，不依赖GPU工厂 |
| DRM/GBM及NativePixmap/SharedImage前置 | 使用普通内存I420，不走平台帧转换/导入 |
| 系统FFmpeg无法动态接管 | 实现正式VideoDecoder，保留内嵌FFmpeg回退 |
| MP4 avcC/hvcC不是Annex-B | NeedsBitstreamConversion要求既有解复用转换；握手不直接发送avcC |
| 码流与格式支持边界 | AVC Baseline/Main/High、HEVC Main，8bit SDR；拒绝加密/HDR/低延迟配置 |
| 阻塞通信及背压 | 专用MayBlock序列；输入忙时同时取输出；完整事务超时及30秒进度预算 |
| 暂停与闲置 | 每5秒真实v2续期；关闭/失败释放连接，保留Host两连接上限 |
| EOS及尾帧 | 提交空输入后排空到真实EOS，尾帧输出排在Decode完成之前 |
| 跳转及重初始化 | generation取消旧任务/回执；真实flush，重新配置时关闭旧codec |
| 销毁及异步竞态 | 弱引用回调；在途取消；接收内存由VideoFrame销毁观察者持有 |
| 内存及尺寸 | 最多8个未释放VideoFrame；校验真实输出尺寸和I420长度；不复用旧布局 |
| 身份与协议 | 双向同UID检查，要求v2；负错误、未知状态、断连及超限真实失败 |
| 裁切与颜色 | Host已收拢真实crop；帧尺寸匹配配置可见区域，保留自然尺寸、PTS及SDR色彩 |

HEVC仍受固定版本解复用/codec能力编译配置约束，不因新增消费者就宣称任意网页HEVC支持。Main10、HDR、AV1、加密媒体、低延迟WebCodecs/WebRTC及硬编码不在本候选支持范围。格式变化应通过新VideoDecoderConfig重新初始化；不匹配实际尺寸明确失败，不把旧布局当新输出。

## 固定源码检查与服务器准备

所有源码、工具、sysroot与输出留在本应用workspace；SOURCE_DIR指固定完整Chromium checkout。本地source-review只是按上游读取的部分文件，不是完整构建树。完整源码、工具链与产物已在用户授权的专用服务器准备并完成编译；当前检查脚本不隐式启动全量构建。

```bash
python3 AppCenterServer/apps/chromium/patches/check-source.py --source "$SOURCE_DIR"
```

```bash
git -C "$SOURCE_DIR" apply "$PWD/AppCenterServer/apps/chromium/patches/0001-host-backed-cpu-video-decoder.patch"
```

```bash
python3 AppCenterServer/apps/chromium/patches/check-source.py --source "$SOURCE_DIR" --applied
```

服务器配置应在既有Linux ARM64/Arch兼容基线增加use_spatialstudio_codec=true，保留正常Wayland/ANGLE参数；proprietary_codecs及对应H264解复用配置必须真实启用。开发阶段可降低symbols并使用增量构建；该GN开关不等于运行验收，也不修改Android APK Debug/Release类型。供给采用独立source修订、固定工具链和依赖并签名；修改源码或启动契约需要新增修订及重新审核，不覆盖已经发布的制品。

修改payload或生成器后从固定原始树重新生成补丁和hash，再检查正向/反向适用性；source-lock记录可复现源码候选，不冒充已经构建的安装包版本锁。

```bash
python3 AppCenterServer/apps/chromium/patches/generate-patch.py --source "$SOURCE_DIR"
```

```bash
python3 AppCenterServer/apps/chromium/patches/tests/test_transport.py
```

当前9项传输与内存池检查实际编译独立POSIX客户端，使用真实AF_UNIX连接验证分片、输入忙、负PTS、I420帧、续期、flush、EOS、身份拒绝及异常长度；覆盖12,441,600字节4K帧、非阻塞背压、8槽上限、跨线程归还和最后所有者释放。快速/旧传输模式分别通过。它不编译Chromium VideoDecoder、不执行Android硬解，也不证明生命周期调度通过。正式后端及完整浏览器已编译，Debug真机固定4K60实际Host codec/帧、软件对照、seek/暂停及关闭已有证据；完整媒体层测试、重初始化和长期播放仍待验；不能靠媒体统计名称或协议mock通过宣称硬解生效。

官方接口依据：[解码器工厂](https://github.com/chromium/chromium/blob/153.0.8010.36/media/renderers/default_decoder_factory.cc)、[VideoDecoder合同](https://github.com/chromium/chromium/blob/153.0.8010.36/media/base/video_decoder.h)、[VideoFrame所有权及布局](https://github.com/chromium/chromium/blob/153.0.8010.36/media/base/video_frame.h)。

## Linux沙箱编译依赖修复

0002-linux-decoder-sandbox-logging-include.patch为固定153.0.8010.36补充base/logging.h。上游Linux解码沙箱文件使用LOG(ERROR)，在use_vaapi=false的当前ARM64配置下缺少显式日志定义，完整构建因此停止；本补丁仅修复头文件依赖，不改变沙箱策略、权限或硬解逻辑。原文件、补丁及修改后hash锁定于sandbox-build-fix-lock.json；应用0001后再独立应用0002，分别执行两个适用检查，复编原失败对象后继续增量构建。

```bash
python3 AppCenterServer/apps/chromium/patches/check-sandbox-fix.py --source <固定源码目录>
git -C <固定源码目录> apply <补丁目录>/0002-linux-decoder-sandbox-logging-include.patch
python3 AppCenterServer/apps/chromium/patches/check-sandbox-fix.py --source <固定源码目录> --applied
```

## 分段诊断与性能修复

媒体诊断保留优化编译，避免全量Debug浏览器改变性能结论；仅SPATIAL_CODEC_DIAGNOSTICS=1开启每2秒一次的累计计数，另提供media/Viz trace。诊断不记录码流、页面内容或输入。SPATIAL_CODEC_TRANSPORT_LEGACY=1与SPATIAL_CODEC_FRAME_POOL_LEGACY=1仅用于独立对照，正常候选使用批量协议头、先读写后等待和有界8槽帧池；不改变Host v2协议、解码格式、PTS、超时或所有权。

0003-software-video-render-trace.patch仅增加软件纹理尺寸/格式与绘制时间trace，固定输入和补丁见render-trace-lock.json。0004-software-opaque-texture-prescale.patch提供默认关闭的SPATIAL_VIDEO_SOFTWARE_PRESCALE=1诊断优化，固定输入为应用0003后的源码，见prescale-lock.json。它仅对无透明混合、无颜色过滤、同颜色空间或无目标颜色空间、BGRA纹理的精确整数子区域和正向轴对齐缩放执行libyuv双线性采样；其它情况回到原始Skia绘制。解码仍是原始4K，缩放目标是实际显示像素，不改变窗口分辨率、Wayland或浏览器进程架构。缩放图像必须持有独立像素，不能将可复用工作内存冒充不可变SkImage；最终实现使用独立8槽输出池，只有SkData最后引用释放后才归还像素；MakeWithProc持有存储租约、RasterFromData发布不可变图像，避免二次复制与逐帧分配。达到8槽上限时回到原始绘制，不覆盖在用像素。当前r9签名供给包装器显式开启该开关，原始浏览器实现仍默认关闭；新版本须重新验证，完整应用审核独立维护。

```bash
python3 AppCenterServer/apps/chromium/patches/check-render-patches.py --source "$SOURCE_DIR" --patch trace
git -C "$SOURCE_DIR" apply "$PWD/AppCenterServer/apps/chromium/patches/0003-software-video-render-trace.patch"
python3 AppCenterServer/apps/chromium/patches/check-render-patches.py --source "$SOURCE_DIR" --patch trace --applied
python3 AppCenterServer/apps/chromium/patches/check-render-patches.py --source "$SOURCE_DIR" --patch prescale
git -C "$SOURCE_DIR" apply "$PWD/AppCenterServer/apps/chromium/patches/0004-software-opaque-texture-prescale.patch"
python3 AppCenterServer/apps/chromium/patches/check-render-patches.py --source "$SOURCE_DIR" --patch prescale --applied
```

0004生成器以应用0003后的固定源码为输入，拒绝其它输入hash；生成后执行正反适用检查，编译与运行证据独立维护。

```bash
python3 AppCenterServer/apps/chromium/patches/generate-prescale.py --source "$SOURCE_DIR"
```

输出池行为检查编译0004补丁中的实际类，验证8槽上限、图像持有期间禁止复用、底层内存复用、跨线程释放和池生命周期；它不替代Skia或真机画面检查。

```bash
python3 AppCenterServer/apps/chromium/patches/tests/test_render_pool.py
```

2026-10-11 r9将0004的有界不透明BGRA重采样扩展至放大、缩小和等尺寸，保持4096×2160上限、8槽最后图像租约归还及颜色/裁切/变换约束。真机正常用户窗口中B站1100×619 CSS像素、DPR2需要2200×1238绘制，r8仅缩小的条件使网页内与全屏都回退昂贵原绘制；该机制由实际运行进程、开关与同片段trace确认。r9原用户配置、正常入口与全屏已真机复验，画面回调44.65/40.28次每秒，纹理绘制4.57/7.25ms；实际像素内容/比例/颜色已检查，持续60fps与完整质量矩阵仍开放，不调整全局DPI、不减小用户窗口、不将Debug可见性固定作为产品默认。

当前媒体源码增加PTS/generation提交到接收关联、worker/输出回调排队以及5ms Pump额外延迟trace，r10诊断保持r9播放算法与资源上限；完整增量编译和真实B站播放器全屏短采样通过，仅作为诊断制品。正常候选仍为用户确认流畅的r9，诊断制品未晋升默认或已审核供给；不能根据JavaScript回调数单独判定实际显示FPS。
