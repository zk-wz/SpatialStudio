# Chromium 放大、帧率与交付

[浏览器与网页视频](README.md)

## Chromium正常入口放大修复与r9交付

2026-10-11用户要求应用中心候选与诊断窗口实际能力一致，重新打开原窗口后，本轮在当前Debug1.0.17只读核实真实进程argv为r8、原r2用户配置，SPATIAL_VIDEO_SOFTWARE_PRESCALE=1与Host codec环境均存在，设备ELF摘要与r8交付一致。问题不是入口指向旧程序：原窗口Surface1971×1378、网页video区域1100×619 CSS像素、DPR2，约2200×1238纹理绘制已超过1080P源尺寸；原诊断窗口的862×485 CSS像素仍是缩小。实际原配置同片段trace证明r8网页内和全屏都没有命中缩放池，因而普通播放也卡。此结论替代“正常入口差异尚未定位”，不能将所有历史卡顿统一归因同一机制。

修复在Chromium共享Viz的0004补丁移除仅缩小条件，让相同受控不透明BGRA整数子区域、颜色约束和正向轴对齐变换使用libyuv双线性重采样完成放大、缩小或等尺寸输出。固定Chromium153.0.8010.36源码、Host解码后端、内存租约、原始不支持情形回退、4096×2160目标上限及8槽所有权池保持；没有降低视频源分辨率、强制修改用户窗口、全局DPI、后台可见性或保护配置。已核对固定源码中的libyuv ScaleARGBBilinearUp实现；补丁hash、正反适用及实际渲染池上限/租约/跨线程检查通过，服务器16项增量编译122.13秒完成ARM64链接与运行资源导出。

r9完整运行归档SHA256为8c6290f9329da87b0c76a9dcd4c7fca7031a332ed12a0e0f81ebb1e3cfef428e，ELF为8bf47bfce23785bfac632669f0263e2d2bd2692a29e89e8dd038789f06ff6f2d，设备安装后摘要匹配。现有chromium-host-codec.desktop从r8切至r9，原/home/spatialdesktop/.config/chromium-host-codec-r2用户配置、登录资料与安装的官方Chromium保留；r8运行目录留作回退，不创建新的应用卡片。

必要重启当前候选浏览器后，通过精确应用中心候选入口使用原用户配置、原1971×1378窗口、原声音设置，对指定B站H.264/1080P60同约25～40秒片段分别采样网页内和全屏各15秒；只临时附加本地CDP诊断端口，没有配置副本、强制静音、SET_VISIBILITY固定或窗口尺寸调整。采样前seek并预热，网络等待仅在seek初始化阶段，测量区间缓存充足、媒体时间随墙钟正常前进，没有媒体错误。r8/r9串行样本没有控制真实PICO注视和系统共存负载；r8记录普通/全屏末状态分别为可见性1/0，r9为2/2，保留帧与回调的前后差值不是严格受控统计增幅，绘制分支与每次成本有直接因果证据。

| 版本与状态 | 保留帧（fps） | 视频回调（次/秒） | 15秒丢帧 | 纹理绘制中位（ms） | Viz提交中位（ms） |
|---|---|---|---|---|---|
| r8原配置网页内 | 17.53 | 10.69 | 649 | 66.38 | 72.86 |
| r8原配置全屏 | 12.98 | 5.86 | 709 | 134.38 | 137.24 |
| r9原配置网页内 | 52.83 | 44.65 | 106 | 4.57 | 8.00 |
| r9原配置全屏 | 46.87 | 40.28 | 200 | 7.25 | 9.42 |

r9网页内与全屏均持续命中PrescaleOpaqueTexture，目标分别2200×1238及保持视频比例的全屏物理尺寸，证实实际消费者使用了新路径。Media域为MediaCodecVideoDecoder、平台解码=true、H.264 high/BT709/1920×1080；运行窗口与全屏实际PixelCopy已打开检查，视频内容、比例与颜色正常。目视检查不替代精确像素误差矩阵，也不宣称全部缩放/编码质量或头显最终显示通过。尚有丢帧，实际回调未达到稳定60fps；硬解、CPU纹理绘制、Viz提交与头显最终GPU显示不能混为一个指标。

原正常入口性能故障的昂贵放大回退已在最终Debug使用路径复验消除，P6.3-010-I06保留“已解决”摘要；完整应用审核、正式签名供给、持续60fps、GPU/零拷贝、其它格式、长稳与头显验收保持开放。结束恢复候选desktop为仅r9与既有优化开关/启动参数、原配置，不保留CDP端口、测试URL、强制静音或可见性固定；刷新应用目录并再次从正常入口打开，检查实际进程和环境，不清用户数据。临时HTML、ADB forward按本次归属删除，本轮没有Android Release或设备权限修改。

原配置前后证据分别为项目tmp的diagnostic-20261011-192208与diagnostic-20261011-192439，完整归档在应用workspace/diagnosis-r9/export，最终正常启动证据final-deployment-r9.json；机器信息与配置副本不入Git。

## Chromium r9剩余帧率与延迟分析

2026-10-11用户确认r9在小屏和全屏均很流畅，询问未稳定60fps的原因与继续优化价值。本轮复用最终原配置trace与样本，不开窗、不重启、不改源码或产品配置；仅分析已有数据，管理员反馈不自动完成供给、长稳或应用全部审核。证据为diagnostic-20261011-192439中的媒体/Viz trace、采样与新增latency-analysis.json。

| 分段指标 | 网页内 | 全屏 |
|---|---|---|
| 解码输出OnFrame频率（次/秒） | 60.08 | 60.31 |
| 解码输出相邻间隔P95（ms） | 56.33 | 55.91 |
| 视频软件资源创建中位/P95（ms） | 1.14 / 3.54 | 1.58 / 4.11 |
| 纹理绘制中位/P95（ms） | 4.57 / 5.70 | 7.25 / 8.54 |
| Viz绘制提交中位/P95（ms） | 8.00 / 10.37 | 9.42 / 11.16 |
| Viz提交频率，含网页UI（次/秒） | 56.49 | 47.80 |
| Viz相邻提交间隔中位/P95（ms） | 17.06 / 27.01 | 20.19 / 27.90 |
| 已采集的视频脚本回调频率（次/秒） | 44.65 | 40.28 |

硬解输出平均吞吐已约60fps，不能将剩余帧率直接归因为QTI解码器算力不足。60fps理想间隔16.67ms，现有软件合成的全屏相邻提交间隔约20.19ms、P95约27.90ms；平均单次绘制低于16.67ms并不保证整条流水线按时就绪。输出帧本身呈突发节奏，OnFrame相邻间隔中位8.53ms/P95约55.91ms，平均60fps不等于均匀60fps。这既可能来自码流重排、Host消费、IPC或线程调度，也可能与下游背压有关；trace没有贯通每个PTS的Host内部阶段，尚不能把这些候选归为某个已证明根因。

已证明的剩余成本主要在CPU帧消费与调度：Host出帧仍打包I420、socket传递、Guest建立软件视频资源并转换RGB，之后对全屏约3154×1774 BGRA纹理双线性放大、合成，再进入共享Host呈现。仅1080P60 I420帧有效数据约178MiB/s；全屏若达到60fps，仅目标BGRA写入约1.25GiB/s，不含源读取、转换和其它复制，这是尺寸推导的目标成本而不是实测带宽。Core当前5ms延迟Pump、非阻塞接收查询，约186次Receive/秒但真实出帧约60次/秒，存在空查询；可以作为优化候选，不能断言删除5ms等待即可解决55ms尾间隔，忙轮询还会增加CPU争用。帧包装OnFrame本身中位约0.012ms，当前没有证据支持优先优化它。

必须修正统计口径：此前44.65/40.28是JavaScript收到的requestVideoFrameCallback次数，不是已测头显显示FPS。官方[video-rvfc定义](https://wicg.github.io/video-rvfc/)说明主线程忙时可能漏收回调，应结合metadata.presentedFrames判断；本轮旧采样仅累加回调数，没有保存该字段，因此不能精确还原遗漏多少合成帧。全屏保留帧46.87、Viz提交47.80与脚本回调40.28本就不同；Viz还含网页UI，所有指标均不能独立证明最终显示47.8或40.3fps。已有丢200帧/15秒证明仍有真实丢帧，但回调漏收也会低估更新频率，不能把两者混成一个损失。

回调processingDuration中位网页内79.6ms/全屏78.1ms，根据官方定义包括同PTS编码包提交至解码帧准备就绪及相关处理，不是QTI硬件本身的执行时间，也不是每帧占用一个线程80ms。异步重排/排队存在时平均延迟可大于帧间隔；各trace有嵌套和并行，不能将Decode、Receive、Drain、纹理绘制、Viz以及Host时长直接相加。当前热状态3、真实注视和系统负载未严格控制，也未采集频率对照，不能独立归因热降频。

可以进一步优化，建议先补齐每帧PTS贯通的Host排队/出帧/打包、Guest读取/回调与呈现时间，以及回调metadata.presentedFrames和呈现回执；只做一次相同正常入口短采样定位延迟贡献，避免继续凭中位FPS改代码。随后优先验证空查询与提交/接收串行等待、重复转换/复制、出帧与合成调度，保持帧池上限、seek/EOS与真实背压；以P95间隔和丢帧改善为停止线，不牺牲清晰度或功能。当前目视已流畅，可以安排一轮有界低风险优化，但没有证据要求立即扩大为新的GPU/零拷贝架构；若目标升级为长稳持续60fps、4K网页或降低整机功耗，才评估更深层GPU消费与Host成本。该分析不是进一步优化已完成或持续60fps承诺。


### Chromium剩余出帧延迟诊断与r10采样

2026-10-11用户确认r9小屏和全屏均流畅并授权继续定位剩余60fps差距。本轮媒体诊断r10保持r9播放/渲染算法，仅增加generation/PTS关联的提交与收帧、worker排队、输出回调排队和5ms Pump实际延迟trace；增加视频回调presentedFrames、presentationTime、expectedDisplayTime与clock标记。完整优化编译15步143.9秒通过，POSIX传输9项通过；不是全量is_debug浏览器，不改变Android Debug1.0.17，不修改Host协议、权限、DPI、窗口尺寸、帧池上限或轮询周期。r10未替换正常入口，临时测试后恢复r9并刷新应用中心缓存、移除r10设备运行目录、临时desktop参数、CDP forward及测试HTML，原登录资料保留；服务器和应用workspace保留可复现诊断制品。

首轮diagnostic-20261011-201028通过video.requestFullscreen进入Chromium原生VIDEO全屏；PixelCopy中原生控件可见，约107个quad/次绘制、主要为TiledContent，视频纹理7.15ms之外总Viz绘制24.45ms。该轮普通/原生全屏解码帧通常比估计截止提前106/94ms，约905个接收帧中估计晚就绪7/0个；说明该样本的解码突发可被缓冲覆盖。原生控件全屏不是用户点击B站全屏的同一路径，该数据仅说明不同控件/图层能显著改变软件绘制负担，不当成B站实际全屏性能。此前r9也用VIDEO全屏取样，因此其40.28次脚本回调不能当成B站播放器按钮全屏的精确FPS。

受影响路径复测在同一个正常应用中心入口窗口进行，使用原登录profile、原尺寸、B站1080P60 H264/BT709流，未静音、未固定可见性、未隐藏网页控件。点击真实bpx-player-ctrl-full按钮，确认fullscreenElement为DIV/bpx-player-container而非VIDEO；PixelCopy可见B站1080P60与全屏控制栏，画面内容/比例/颜色正常。每段预热5秒并采15秒，证据为diagnostic-20261011-201628的windowed/fullscreen JSON、media/viz/wayland trace、latency-analysis、wayland-analysis及PixelCopy。

| 指标 | 网页内 | B站播放器全屏 |
|---|---|---|
| 解码输出OnFrame（次/秒） | 60.33 | 61.78 |
| 视频非丢弃计数增量（帧/秒） | 38.80 | 36.11 |
| 视频脚本回调（次/秒） | 32.76 | 33.38 |
| metadata.presentedFrames增量（次/秒） | 48.90 | 50.01 |
| Viz绘制提交（次/秒） | 35.75 | 35.84 |
| 视频纹理绘制中位/P95（ms） | 5.60 / 9.96 | 8.72 / 14.24 |
| Viz绘制提交中位/P95（ms） | 11.74 / 22.25 | 12.74 / 26.08 |
| Viz提交间隔中位/P95（ms） | 25.57 / 46.80 | 26.33 / 44.61 |
| wl_frame创建到回调中位/P95（ms） | 10.20 / 24.39 | 10.95 / 21.71 |
| 解码worker排队中位/P95（ms） | 0.14 / 11.03 | 0.12 / 7.98 |
| 解码输出回调排队中位/P95（ms） | 0.14 / 1.87 | 0.14 / 1.82 |
| 5ms Pump额外延迟中位/P95（ms） | 1.00 / 31.86 | 0.82 / 25.55 |

真实B站全屏约14个TiledContent/次提交，显著少于原生video全屏的约107个；视频有硬解但网页及纹理仍走SoftwareRenderer/CPU，最终共享Host路径仍L0 wl_shm。60fps预算16.67ms，软件绘制P95已超过预算；Wayland回调往返以及媒体Pump/worker的尾延迟也实测存在。这些是wall time，包含计算、系统调用和被抢占时间，不等同纯CPU执行时间，不能把嵌套并行段直接相加或将frame回调11ms单独归为合成器固定11ms等待。固定上游wayland_frame_manager.cc确认wl_frame_callback参与连续帧提交，正常回调驱动及背压不能为提高数字而关闭。当前共享层Focused及Visible默认都16ms，样本末可见性1不构成主动33ms节流证据；此前诊断中的未聚焦猜测已撤回。

复测中解码输出平均约60fps、提交至接收中位76.68/77.19ms，多数帧仍比估计呈现截止提前85.63/88.16ms；但worker排队最大140.20/68.39ms、Pump额外延迟最大130.30/90.53ms，约908/929个接收帧中估计晚就绪192/110个，负载下确有媒体线程调度尾延迟。该截止以回调expectedDisplayTime与PTS中位校准估计，遇到播放时钟调整不等同真实逐帧drop归因；不宣称所有晚帧或丢帧已精确定位。两轮热状态均3、网络缓冲充足，采样内无错误或网络waiting；未采系统频率/各线程CPU调度，不能归因解码器算力、热降频或某个进程争用。第二轮多段耗时同步增大，短采样差异不用于宣布r10退化或r9持续60通过。

统计以各层原始计数并列，metadata.presentedFrames按[回调规范](https://wicg.github.io/video-rvfc/)是交给合成的帧数，其增量约50而脚本仅33，证明脚本回调遗漏明显；它还可能包括尚未完成Viz/Host显示的帧，不等同头显真实新帧。下一阶段要精确显示FPS需贯通PTS与Wayland/Host实际新帧呈现回执，不能用该50或Viz36互相替代。

本轮完成有界延迟定位，正常入口保留用户确认流畅的r9，r10仅为可复现诊断。明确可优化范围是减少CPU帧转换/复制和缩放成本、压低媒体/呈现调度尾延迟；当前证据不支持先缩短5ms Pump、扩大帧池、关闭Wayland背压或强制隐藏播放器控件。持续60fps/长期功耗要求才值得继续做按PTS关联的线程CPU调度与Host出帧/呈现跟踪，再对单个有证据的成本作对照；本轮没有上线未经验证的调度优化，持续60fps、签名供给、长稳、头显最终合成及应用完整审核仍开放，Android Release不在范围。


### 最新r9与Host播放器4K60软硬解复测

2026-10-11用户要求停止当前优化源码修改，核对最新Chromium软硬解和自行编译SpatialStudio播放器的高清播放差异。本轮保持默认r9及Debug1.0.17/Host播放器1.0.0，不编译、不安装、不改产品源码或配置。复用原生BBB H264 High 3840×2160/60fps素材，155471534字节、SHA256 c2a51c74d405fd9e2dfbdbf1796156b520312b258a40190e1ed37e51a617cad6；不下载8K、插帧或转码。当前热状态3，测试保留系统与用户其它窗口，不严格控制CPU频率/系统负载，短时结果不替代长稳、共存矩阵或头显光学FPS。

Chromium软硬解都使用r9同一ELF、Wayland/ANGLE配置及SPATIAL_VIDEO_SOFTWARE_PRESCALE=1；软解仅在独立测试进程撤去Host codec环境变量，实际FFmpegVideoDecoder；硬解实际MediaCodecVideoDecoder、平台标志true，Host记录c2.qti.avc.decoder.low_latency/hardware=true、3840×2160、v2/cpu_yuv_copy，同一连接累计7,521帧含预滚、seek和预热。每种模式一个临时profile/自有窗口，先软件后三个片段再硬件三个片段；每段从源30/55/100秒开始，预热5秒、采30秒。独立Debug对照Surface固定1920×1080、合成器level2回执固定，均在结束精确撤销；实际网页DPR2，不能把Surface1920×1080当作软件纹理也只有该大小。无media/Viz trace和累计媒体诊断扰动；固定回执/尺寸与静音仅为测试条件，不改用户入口。

| Chromium r9指标 | 软解，3样本中位 | 硬解，3样本中位 |
|---|---|---|
| 视频非丢弃计数增量（帧/秒） | 31.98 | 40.46 |
| metadata.presentedFrames增量（次/秒） | 52.63 | 52.41 |
| JavaScript视频回调（次/秒） | 44.21 | 47.58 |
| 30秒区间droppedVideoFrames增量 | 799 | 588 |
| 约30秒墙钟内视频时钟推进（秒） | 29.35 | 29.89 |
| 浏览器Guest进程CPU平均占用（核） | 2.01 | 0.99 |

三个软件非丢弃计数分别31.98/30.66/34.66fps，硬件41.45/40.46/38.52fps。采样前后浏览器PID集合一致，CPU为SystemInfo累计CPUTime差，不含Android Host桥或系统codec；本轮Guest CPU中位约降低50.6%，不能宣称全系统CPU/功耗减半。droppedVideoFrames增量在本轮硬解更少，但非丢弃计数与presentedFrames明显不一致；前者按totalVideoFrames减droppedVideoFrames计算，后者按视频提交合成元数据增量计算，不是头显最终显示新帧。不能挑选40.46/31.98比值将其包装成已经证明显示帧率提高26.5%；送合成次数约52.4/52.6基本持平，独立实际显示FPS与具体计数差异未贯通归因。软件/硬件20.000秒暂停时刻PixelCopy整张PNG字节一致，播放采样无错误、无后端回退；不据一张静态帧宣布完整色彩/媒体矩阵完成。

这组为当前r9同版复测，不能沿用旧r8的49.15/50.46fps作为最新数值，也不能凭与旧数值不同宣称r9回归或硬解芯片变慢；版本、热/负载、采样片段及计数口径应分别核对，当前实验固定顺序非交错随机对照，未隔离独立因果收益。原始证据为diagnostic-20261011-203308的两组样本、latest-summary.json、媒体属性、实际像素、Host codec日志及final-cleanup.json。

自编译播放器指当前APK内置SpatialStudio Host libmpv/OpenGL播放器，不是Guest标准V4L2消费探针。复用既有video_decode_ab入口，在同素材源30秒开始、预热5秒、硬解及软解各一个自有窗口，各采约30秒；均vo=gpu/gpu-api=opengl/gpu-context=android、BALANCED配置，硬解hwdec=mediacodec并禁止静默软解回退，软解hwdec=no。实际模式、后端、错误、回退和Surface generation均通过脚本断言。

| SpatialStudio Host播放器指标 | 软解，复测1样本 | 硬解，复测1样本 |
|---|---|---|
| TextureView GPU输出更新（次/秒） | 7.39 | 59.63 |
| 采样墙钟（秒） | 30.05 | 31.08 |
| GPU输出更新数 | 222 | 1853 |
| 输出丢帧计数增量 | 155 | 0 |
| 视频时钟推进（秒） | 29.98 | 30.97 |

本次输出更新率约8.07倍，方向与前次各3样本中位59.99/8.00、约7.50倍一致。TextureView更新不是完整解码总数、独立视频新帧或头显光学帧数；不能把约8倍播放路径差异说成纯解码芯片吞吐提升8倍，也不能与Chromium送合成次数作同口径性能排名。原始证据为tmp/video-decode-ab/latest-r9-comparison的样本、模式断言、热/codec摘要及summary；两种模式均无错误或意外回退，热状态3、电池39.0°C。

结论：设备Android硬解在原生Host GPU消费路径上有明显播放收益，当前Chromium Host硬解＋CPU传帧＋软件合成没有证明同等的显示帧率收益，不能把“选择了硬解”“解码输出约60”或“视频源60fps”混成最终播放60fps。60fps视频在正常时钟播放下即便软硬解都足够快也不会凭空显示120fps；若要比较纯解码上限，需要同码流、同输出合同、取消播放限速的独立吞吐对照，本轮未进行该项。已有4K60已足以揭示两个应用消费链差异，8K/更高码率还会加大CPU原始帧搬运/合成负担或触及codec支持边界，不作为本轮必要追加验证。Android[MediaCodec输出合同](https://developer.android.com/reference/android/media/MediaCodec)区分Surface与ByteBuffer输出，mpv[硬解手册](https://mpv.io/manual/stable/)说明mediacodec的Android GPU消费要求；资料语义与本设备实际样本分别记录。按用户要求停止性能源码修改，默认保持r9及原登录profile，临时desktop、HTML/profile、forward和visibility pin精确清理，应用中心缓存刷新；签名供给已完成，长稳、持续60fps与完整审核仍开放，Android Release不在范围。

## Chromium特供版商城供给与硬解完成

2026-10-11：Chromium硬解已完成，限定当前r9视频解码后端、已验证H.264 SDR及正常商城入口。Debug客户端1.0.18使用匹配的项目内Debug签名覆盖安装，未卸载或清除数据。商城只提供“Chromium特供版”，描述为“Chromium特供版提升了视频解码能力，支持使用PICO Space Pro的硬件解码能力。”；当前固定版本153.0.8010.36-2、启动配置chromium-spatial-codec-r9-v1，位于官方应用目录，不在“其他应用”。标准包装器使用原生Wayland、ANGLE/GLES、Vulkan禁用、已接受的no-sandbox与SPATIAL_VIDEO_SOFTWARE_PRESCALE=1，沿用原r2登录profile。

当前本地供给chromium-spatial-r9-20261011-r2包含标准Arch签名包、完整依赖合集及入口修订2.0.5-12。签名事务Completed，pacman版本与目录一致；标准包SHA-256为c11a6f46db457509cb65f877e217de3057e28c69c8aab529c99caf1fa8bc5161，实际/usr/lib/chromium/chrome的SHA-256为8bf47bfce23785bfac632669f0263e2d2bd2692a29e89e8dd038789f06ff6f2d，与服务器r9导出一致。旧入口修订2.0.5-11缓存的包及签名与新摘要不同，libalpm正确拒绝；以新修订生成不可变供给后解决，未关闭签名或覆盖旧同名缓存。

最终Debug正常app_center_open入口测试使用已有4K60 H.264素材，不设诊断visibility pin或固定Surface尺寸；普通窗口、进入视频全屏、Esc退出后持续播放均无媒体错误，PixelCopy核对实际画面，最终窗口清单为空。Host协议v2日志报告c2.qti.avc.decoder.low_latency、hardware=true、3840×2160、cpu_yuv_copy，匹配本轮会话关闭时frames=2545。PRoot下/proc/PID/exe可能显示libspatial_proot_loader.so，不能仅凭该路径否定实际浏览器；安装版本、锁定ELF摘要、正常入口与真实出帧证据共同核对。证据在忽略目录tmp/chromium-server/store-review-20261011-221758，属于运行复验，不另行宣称显示60fps。

源码适配及构建方法已同步[商城配方](../../../AppCenterServer/apps/chromium/patches/README.md)：固定上游153.0.8010.36与四个默认补丁、payload/hash、GN参数、完整运行资源树、源码检查、compile入口及锁定产物导入；第五补丁仅为可选延迟采样，不进入默认r9。既有服务器完整编译与本轮导入包一致，新固定depot_tools的整套源码编译流程尚未独立重跑。独立chromium-codec-r9清单可核验单浏览器配方；完整1.0.18清单同时引用其他已存在应用配方，不据此将这些应用的并行修改纳入本次提交。

清理了独立chromium-host-codec.desktop及旧r2/r8/r9私有运行树，保留.config/chromium-host-codec-r2登录资料与标准包；测试HTML和自有窗口已删除。先前未控制可见性的4K对照记录已判无效并删除，不提交临时探针、原始测试产物、APK或本机参数。

完成的是修改后Chromium的Host硬解消费及商城交付；共享桥不是通用Linux驱动，用户态V4L2局部能力独立维护，VA-API/跨进程设备/编码未完成。浏览器仍软件Viz与L0 wl_shm，CPU YUV复制不是零拷贝；持续60fps、完整媒体矩阵、GPU、长稳及头显最终合成仍开放，Android Release不在本轮范围。

---

[前篇：Chromium 硬解接入与播放（2）](decoding-2.md) · [后篇：Chromium 视频卡顿与独立复现](video.md)
