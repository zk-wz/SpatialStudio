# 内置播放器、选片与控件（1）

[播放器与视频硬解](README.md)

## 沉浸多窗混音与内置播放

2026-12-29，B3110，PICO OS 6.4.0、Android 16，普通 Debug 1.3.0，同签名保留数据安装。按[播放计划](../../plans/runtime/PRESENTATION-AUDIO.md#保留音源请求的周期)，只用本机低电平合成音、合成测试片和现有游戏菜单，不录音。区分 Linux 客户端缺数据、宿主 Android 音轨欠载和进程退出。

早期八窗试验曾在两分钟内看到混音播放队列跌至 256 帧，欠载事件累计由 1 增至 72。另一次七窗在第 142 秒出现 Android `Trimming phantom`，包括本包的会话进程和 D-Bus，随后混音服务消失、会话失败。只读全机子进程限制为 32，未修改。此轮中断前也已出现欠载；不能把清退和短缺音当成一个问题，也不纳入前后性能对照。

固定两轮 Full Space 负载：融合版 4.1-2 菜单、Luciole、两幅 imv 图片、两个 Vulkan 立方体、一个播放 Pulse 合成音的 foot。七窗均有首帧，未最小化，总计 9802018 像素；未发生进程清退。游戏节点请求 `480/48000`，混音缓冲均为 7688 帧。两版均已包含声环与读取批次改动，对照项仅为周期取整。各轮按同一音轨的首、中、末读数计算增量，不跨启动、换轨或停播累加。

| 普通 Debug 摘要前缀 | 七窗观测 | 稳态每 48 万帧读取批次 | AudioFlinger 累计欠载帧 | 末次就绪帧 | 图数据线程运行 / 调度等待 |
| --- | --- | --- | --- | --- | --- |
| `1370885fc76b7d`，默认取整 | 88.35 秒 | 1874-1875 | 3584 → 5120 → 7168 | 512 | 1766 / 5880 毫秒 |
| `dcd4782735c115`，保留协商周期 | 88.37 秒 | 1000 | 0 → 0 → 0 | 5152 | 1076 / 3286 毫秒 |

两轮 Pulse 播放均持续 104 秒，客户端欠载均为 0，混音端补静音均为 0。原取整把 10 毫秒压为约 5.33 毫秒，前一轮 Android 新增 3584 帧欠载，约 74.7 毫秒；后一轮没有新增。启动阶段和各轮初始余量不同，调度等待是线程累计值，不等于连续缺音时长。单次对照不代表长期零欠载。

新包另做无业务窗口的独立输出，每种 25 秒。ALSA 请求 256、480、512 帧，实际图节点分别保留请求，稳态每 48 万帧读取 1875、1000、937-938 批，应用侧均未遇到欠载。Pulse 单独请求 2880 帧，宿主每 48 万帧读取 469 批，客户端没有欠载。停播后原音轨继续存在，耗尽时欠载累计会上升；下一段以新播放段的首次读数为基线。

再向七窗添加一个内置播放器，播放本机生成的 320×180 测试片。八窗双轨观测约 82 秒，混音和内置轨的缓冲分别为 7688 和 7200 帧，首、中、末三次两轨累计欠载均为 0。内置窗口播放位置从 3.5 秒推进至 99.8 秒，Linux 客户端 104 秒无欠载。所有测试窗口已关闭，临时文件已删除，亮屏设置已恢复。未改小组件布局，未验证用户原有多组件组合、真实听感或双向语音。

## 原生 PipeWire 注册表查询挂起

2026-12-06，Swan、PICO OS 6.3.1（20261204022939）、Debug。18:24 用户启动后，环境、合成器、PRoot 会话、D-Bus、基础供给和凭据均成功；预热开始后 4625 ms 音频单项降级，18:25 终端仍能打开。用户运行 `pw-cli ls node` 后无输出且不退出。读取已发生会话的日志和进程状态：核心、策略进程与命令均存在、同属一个 PRoot；私有 socket 和 FIFO 均为 0600。核心七次记录 `flatpak check failed: No such file or directory`。

[PipeWire 1.6.9 对端检测](https://github.com/PipeWire/pipewire/blob/1.6.9/src/modules/flatpak-utils.h)区分两种情况：没有 `.flatpak-info` 是正常的原生客户端，打不开 `/proc/<pid>/root` 的 `ENOENT` 才是错误。[访问模块](https://github.com/PipeWire/pipewire/blob/1.6.9/src/modules/module-access.c)在当前配置下让该客户端等待授权，连初始注册表往返也不能完成。旧 PRoot 将宿主根路径当作 Guest 路径再次解析；0014 对共用同一个根的受跟踪进程直接返回 Guest `/`，不改变 PipeWire 或宿主的权限策略。旧日志没有逐客户端的 PID 与授权结果，不能断定每次 `ENOENT` 都由这一路径转换产生。修订版仅对核心的 `mod.access` 保留连接时的 INFO 决策日志，便于区分仍在等授权与授权后的节点问题。

用户复验已看到 `Spatial Audio` 与 `Dummy-Driver`，确认节点可枚举。后者是该 Guest 图的定时时钟，不是另一路声音输出。尚未逐后端确认 `~/Music/Tidal Orbit.mp3` 的可听输出，不含 Release。用户同时反馈旧声环呈高环壁、球体不透明、色相单一且泛光不明显；未提供对应帧耗。

用户随后复验细线版：最外圈仍有高度，中心圆柱不动，球心没有可辨的音乐光效，颜色在一截内混杂，起伏也不连贯。对照源码，外侧另有静态环壁，圆柱与环壁并成静态网格，主频谱以 30 Hz 更新且包络可一步跳到峰值。用户提供的光丝图是目标风格参考，不是本应用的运行截图；本轮造型与传播修订仍待佩戴复验。

19:49:46 用户保存的 2560×1440 头显截图晚于 Debug 安装（19:48:07）。球体青紫弧完整，但一截内筒、单根小柱和细线反复出现红、绿、紫和黑。20:01 安装的八扇区双色纹理版仍复现；安装包与本地 APK 的 SHA-256 均以 `3ad6c7ec` 开头，且新放置与从存档恢复的声环同时出现杂色，排除漏装及旧实例缓存。

相同纹理、材质、索引和位置流，仅向动态网格补齐静态归一化白色 `COLOR`，不再让未声明的顶点色调制纹理。修订 Debug 实装 SHA-256 为 `5490fe6e95e52e6c36464f25049f9db5b2baf1dee545b4e0fe83178864f8f8fe`，与构建一致。用 `screencap --spatial --size 2560x1440` 对照 Full 视野；原始图同一矩形 `[538,688)–[1405,857)`（左上至右下，不含右下边界）内，满足 8 位 RGB 最大通道 ≥105、最小通道 ≤25、极差 ≥100 的像素从 11,465 个降至 0。此指标只计原来的深色高饱和杂斑；另看实图确认按方位连续渐变，光晕不跨色，小柱仍可辨。只移除本次新增的测试实例，原摆位不变；通过 Guest 的 `ffplay -nodisp` 播放八秒 `Tidal Orbit.mp3`，两个播放帧均可见波峰且上述杂色像素仍为 0。本次不据此判定佩戴听感、帧耗、Shared 或 Release。

## 媒体自然尺寸的桌面对照环境

2026-10-05：保留现有 Debug APK/rootfs/home 与用户窗口，未安装 APK、重置数据或修改
窗口尺寸配置。现有本地 AArch64 QEMU/PRoot + Weston 桌面已启动，1920×1080，
软件图形；Thunar 测试目录与 imv 的 1280×720 样例经桌面窗口像素确认，mpv
通过同一 Wayland GUI 会话完成160×90样例首帧解码并报告`gpu-next` VO；
未抓取mpv媒体像素，不以VO日志代替最终呈现证据。
用户在该模拟器实测反馈：低分辨率视频使mpv窗口非常小，底部播放控制条难以操作；
高分辨率视频窗口很大，疑似可能超出桌面。此为用户目视证据，未采集逐文件几何值，
不能将“疑似超出”写为测量结论；也不代表所有Linux桌面环境。
与mpv0.41.0默认auto-window-resize及未设置autofit的源码机制一致；该低分辨率
现象不作为SpatialStudio独有窗口缺陷，因此本轮保留尺寸策略。镜像可间接改变mpv
版本/配置、桌面合成器及输出缩放，应用可用autofit-smaller/autofit-larger调整自动
尺寸，Wayland合成器也可通过configure_bounds参与大窗口限制。
依据：[mpv手册](https://mpv.io/manual/stable/#options-autofit-smaller)、
[0.41.0窗口几何](https://github.com/mpv-player/mpv/blob/v0.41.0/video/out/win_state.c#L85)、
[Wayland区域处理](https://github.com/mpv-player/mpv/blob/v0.41.0/video/out/wayland_common.c#L3775)。

两端共同目录为 `/home/spatialdesktop/SpatialStudioTestCases/window-size-comparison`。
含9个6秒/8fps/无音轨的H.264 MP4、同尺寸18张PNG/JPEG及原始160×90 AVI，
横屏尺寸为160×90、320×180、640×360、960×540、1280×720、1920×1080、
2560×1440、3840×2160，另含720×1280竖屏。媒体约30.53MiB；全部28个媒体的
尺寸/编码/首帧解码通过，包含说明与manifest的30个文件在模拟器与真机均通过
SHA-256校验。样例及生成/校验脚本保存在本地测试目录和 `tmp/window-size-analysis/`，
不属于APK发布资产。

本地/真机mpv分别为`1:0.41.0-5`/`1:0.41.0-6`，imv均为`5.0.1-2`，Thunar分别为
`4.20.9-1`/`4.20.10-1`；上游mpv版本相同，包修订和图形环境并非逐字节相同。
未设置geometry/autofit/autofit-smaller或控制条缩放；图片测试必须显式选择相同
查看器，避免默认关联不同。逐个关闭旧播放器后直接打开，再比较空闲窗口拖入；
不先手动缩放。记录默认尺寸、控制条可操作性、大图约束与媒体比例。

复用/传输命令：

```bash
scripts/push-test-case-linux.sh device window-size-comparison
```

真机已有Thunar保持运行；本轮自动新窗命令未观察到新的container事件，不能据此声称
真机目录已打开，用户在现有Thunar中按Ctrl+L输入共同目录。当前Weston默认小窗口
及控制条困难已由用户确认；逐文件两端geometry、imv对照、其它桌面合成器的bounds
效果及Release仍未证明，P6-007整体保持开放。此轮未更换APK，Release构建/换签/静态断言及头显
手测命令仍按[现有验证说明](../../research/delivery/appcenter-direct-links-validation-20261004.md)。

## 媒体与性能

Guest mpv 是 Turnip/Vulkan Wayland L1 路径。Host media-bridge 是独立 Android 能力：
Debug 使用 libmpv，Release 使用 framework MediaPlayer；不透明接管其它 Linux 应用。
Host 视频 fit-center、decoder buffer 与布局 resize 解耦，32 次连续 resize 无额外
surfaceChanged；PixelCopy/reference、暂停/Surface 重建/关闭已有 Debug 验证。

framework AVC 最小 Gate、无窗口 Codec2 1080p60 decode-only、HEVC/AAC/reference/共存
稳态分别通过各自基线，不能当作当前 Debug libmpv 的性能结论。
libmpv 的短时 AVC、软件解码、外置字幕和暂停重建已验证；各种格式、实时同步/长稳及
头显仍开放。Guest 60fps 共存性能未达标，驱动采样及限制见 [GPU 导入](../baseline/gpu.md)。

当前功能任务在 [应用与窗口](../../work/README.md)，逐款审核在
[应用审核](../../work/apps/README.md)，不以出窗或单次截图替代完整应用验收。

## SpatialStudio播放器4K60软硬解对照与默认内置

2026-10-10：目标设备PICO OS 6.2.0、Android 16/API 36，Debug客户端1.0.17同签名覆盖安装，未清除rootfs、home或应用数据；播放器1.0.0作为APK内置Host应用注册到应用中心“影音”，默认已安装，可离线直接打开，不依赖Linux可执行文件，也不伪造desktop Exec。下载项保持14入口/12合集；“全部”仍只汇总官方可下载入口。新播放器保持unverified，管理员确认和完整审核尚未完成。

素材为Big Buck Bunny/Sunflower原生H.264 High 3840×2160、60/1 fps、634.533333秒，CC BY 3.0；相对路径`videos/bbb-resolution-fps/bbb-source-2160p60.mp4`，155471534字节，SHA256 `c2a51c74d405fd9e2dfbdbf1796156b520312b258a40190e1ed37e51a617cad6`，已单文件上传到Debug Linux home测试集。来源、准备与复现见[素材说明](../../../test-cases/videos/bbb-resolution-fps/README.md)。

实验使用现有Host libmpv/OpenGL播放器，硬解设置`hwdec=mediacodec`并禁止静默软件解码回退，软件组设置`hwdec=no`；两组相同`vo=gpu`、`gpu-api=opengl`、`gpu-context=android`和BALANCED呈现配置，从源视频30秒处开始，预热5秒，采样约30秒，各3次，以硬/软、软/硬、硬/软顺序串行执行。保留现有用户窗口，最多一个实验窗口，关闭后间隔5秒；这是Host视频输出探针，不是Guest标准硬解适配器验收。

|样本|硬解GPU输出更新fps|软件解码GPU输出更新fps|
|---|---:|---:|
|1|59.9821|7.9981|
|2|60.0073|7.9998|
|3|59.9914|7.9937|
|中位数|59.9914|7.9981|

两组实际`currentVo=gpu`，硬解`hwdecApi=mediacodec`，软件组为`no`，错误和意外回退均为0；系统codec记录观察到`c2.qti.avc.decoder`。六个样本的热状态均为Severe（3），电池温度45.0°C。此环境中GPU输出更新率中位数提高约7.50倍，证明设备原生硬解链路对本素材有明显收益；差异包含解码和帧交付/拷贝路径，不能解释为GPU计算性能提高7.50倍。

指标使用单调时间内TextureView接收GPU输出的`surfaceUpdates`增量，不能等同独立视频帧、完整解码帧数或头显光学帧率。两组decoder/VO报告丢帧均为0，但软件组仅约8次更新/秒，故这些丢帧计数不能用于宣称完整60帧播放。未证明冷机性能、功耗、长时间稳定性、其它编码格式、全部PICO环境共存或头显最终合成。Chromium源码与启动契约未变，结果不证明Chromium或Guest VA-API/V4L2/DRM接口可获得60 fps，也不证明私有CPU帧桥能保持该性能。

最终应用中心正常入口打开媒体库，实际点击选择该视频后播放，日志确认3840×2160、mediacodec与GPU输出，无错误/回退；正常入口约30秒区间为59.9944次更新/秒。暂停帧从实际TextureView抓取，参考帧相关系数0.999975、RGB MAE 0.318，视频画面有效；布局截图不包含TextureView内容，不能把其黑色占位当作真实黑帧。外框与内容角透明检查通过，未替代最终头显目视验收。选定媒体路径保存到Activity实例状态，最终构建通过、同签名覆盖安装并再次由应用中心选片播放，确认mediacodec/GPU和有效输出；实例状态恢复的完整动态矩阵未验。

复现入口`python3 scripts/video_decode_ab.py --seconds 30 --samples 3`；本次原始证据保存在不入库的`tmp/video-decode-ab/run/`，正常入口与实际帧证据在同级目录。程序拒绝错误后端、静默回退、计数重置和采样期间Surface重建。实验窗口已精确关闭，设备临时抓帧已清理，4K素材保留供用户使用。构建复用与现有签名目录匹配的冻结guest-base资产，未部署另项Fontconfig新资产，构建后恢复该项已生成资产供后续任务使用；模块单测、窗口契约、模块边界和目录生成检查通过。Android Release不在本轮范围。

接口语义参考[mpv官方手册](https://mpv.io/manual/stable/)及[Android MediaCodecInfo](https://developer.android.com/reference/android/media/MediaCodecInfo)，官方接口支持说明与上述目标设备运行事实分别判断。

## 播放器Spatial UI与绝对定位进度条

2026-10-16按用户要求重构内置播放器，目标为真实PICO侧窗、简洁图标控件、小窗口可操作及本地媒体设置，不更换既有GPU视频输出路线。目标仍为Swan、Android16/API36、PICO OS6.2.0；本轮冻结Spatial SDK BOM6.0.0、libmpv0.41.0，仅使用Debug客户端1.0.40及既有本地testing供给，同签名覆盖安装保留rootfs、Linux home和应用资料。APK SHA-256为`f41f2bf89043a6a8087ed1fc30767bdce9dc7ddcfc1557ce7c8ebd58c1427300`，未新增Linux制品或修改既有应用审核。

调研于当日联网读取[官方中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)，其声明语料覆盖OS6.1；Web读取失败后以有界curl取得同一官方页面。直接核对[自定义Activity](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_自定义空间容器的-activity.md)、[Subwindow](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_空间窗口类_subwindow.md)、[Button](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_button.md)、[SegmentControl](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_segmentcontrol.md)及项目解析的同版AAR签名。官方要求自定义Activity以SpatialActivityDelegate设置Spatial内容，Subwindow固定360dp且与主窗等高；本轮用一个右侧Subwindow切换文件/设置内容，不复用Android PopupMenu或独立左侧窗。菜单和悬停使用Spatial UI Menu/tooltip；动态语料没有整套复制入库。文档只证明API声明，实际布局与交互另取真机证据。

播放控制栏为约50%不透明度的深色底、白色图标与细进度轨道；播放/暂停、文件夹、更多、返回上级和关闭均为代码绘制符号，文字文件行与选项使用统一浅色小圆角按钮。解码器只显示“自动/硬件解码/软件解码”，没有实际解码状态或字幕自动加载说明。播放中无操作4秒渐隐，画面点击切换显隐，拖动或侧窗打开时保持可操作；侧窗高度不足时可滚动，底栏文件名可省略。

文件浏览只列当前Linux home目录下的文件夹及对应媒体类型，默认过滤点文件/目录，以显式开关开启；有界后台读取不跟随符号链接。播放后及字幕浏览从当前视频目录开始。目录和Activity保存路径统一canonical后再算相对路径，避免Android私有目录别名产生越界相对路径。异步刷新使用不可变列表快照，修复旧LazyColumn布局在列表清空期间空指针闪退；最终版本需逐项复验I03/I04，不以编译成功标解决。

控制协议升级为v3：类型化倍速、三档渲染质量、解码请求、字幕开关和音频偏移；实际decodePath继续单独记指标，硬解模式不允许软件回退，自动模式保留回退。字幕默认开启并加载同目录同名srt/ass/ssa/vtt，菜单包含内嵌及同目录外部字幕，长名省略并由SDK悬停显示完整名称；其它字幕选择复用侧窗。声音包含音轨、音量和±10秒偏移。Surface恢复保留媒体位置、暂停、音量、倍速、质量、解码、音轨、外部字幕及字幕开关；framework只报告实际支持的能力，不借Debug libmpv结果授予Release通过。属性语义核对[mpv官方手册](https://mpv.io/manual/stable/)，同时读取固定v0.41.0源码选项说明。

用户报告的两项进度条故障属于Host交互定位：SDK Slider的相对拖动在越界后回移过早，空白处起拖仍按原滑块位置累计。产品进度条改用绝对局部坐标，按下即定位，按轨道两端限制显示值但不累计clamped delta；鼠标仍在外侧时保持端点，回到轨道内才改变。提交seek后短暂保持用户选择位置直到引擎快照跟上，避免旧播放位置造成闪回。音量仍使用SDK Slider，不引入任意mpv属性或CPU视频上传。

主机验证：media-bridge13项、spatial-window-host67项、app102项单元检查、模块边界及Debug构建通过，合计182项；新增隐藏文件显式开关、目录与符号链接边界、字幕同名优先及类型化状态恢复覆盖。构建与主机测试不代替实际播放、空间位置或头显体验。

真机最终APK只开一轮自有播放器，复用同窗执行各项；完整媒体/共存/性能矩阵0次。主窗口1968×1128，文件和设置侧窗720×1128；文件切换到更多时侧窗rootId完全相同，内容替换，未额外保留文件窗。默认隐藏样例点文件/目录，显示开关后两者出现并可进入；目录刷新与上级返回无异常，播放后重新浏览及其它字幕选择均从视频目录开始。早期刷新空指针和路径别名故障按I03/I04修复，最终APK相同原操作复验通过。

最终UI交互代码与同轮前版相同：原位拖动实际帧显示右端轨道约x1843，指针1950→2200→2100→1990时滑块均停在1843，回到1800时才到1800；左端约x125，指针30→−200→−100→60时停在125，回到250才到250。空白处按下x600和1500时第一张帧的滑块立即分别到600和1500；松开后也保留选择位置，未闪回旧位置。该证据来自精确存活播放器root上的单次完整指针序列和每步View树图片，不是纯函数或坐标累计模型测试。最终APK还检查640×360内容（含透明frame为688×408）：底栏三个图标、文件名和双端时间均完整，进度条仍有可操作宽度；720×408侧窗内容可实际滚动，恢复1920×1080后布局恢复。SDK固定360dp侧窗可能比缩小后的主窗宽，属于官方窗口约束，不强行压缩侧窗控件。

实际播放使用20秒1920×1080 H.264、双AAC音轨和三份自有字幕样例。默认同名字幕自动加载；下拉可改选长名字幕，省略标题可见；“选择其它字幕”在同一侧窗进入视频目录，再进入子文件夹并选择srt，回到字幕页。最终TextureView真实帧显示所选子文件夹字幕，原同名字幕也取得实际像素证据；未把引用帧当作播放器输出。音轨下拉从Original切换到Alternate，音频偏移按钮后实际快照100ms且界面+0.1s。倍速1.25、质量省电/高质量均通过实际类型化控制，最终重建使用高质量。

I05根因为运行时直接改mpv hwdec后视频链可丢失：音频位置继续但width/height为0、current-vo与hwdec-current为空，不能按设置项值宣称硬解成功。责任在Host媒体会话；现由同一owner线程停止旧producer，在原Surface重新创建相同backend，并携带当前快照和新模式，不切framework、不伪造视频指标。最终AUTO→SOFTWARE→HARDWARE及恢复另一字幕后SOFTWARE→HARDWARE均恢复1920×1080；真实指标分别为FFMPEG_SOFTWARE/hwdec=no和MEDIACODEC/hwdec=mediacodec，currentVo=gpu、错误0。显式软件选择不再被日志误记为自动回退。

最终Surface故障注入一次，保留暂停9秒、1.25倍、高质量、硬解、100ms偏移、备用音轨和三份字幕，恢复后真实纹理帧仍显示所选外部字幕。像素与状态分别核对；具体generation及显隐检查见同节收尾结果。日志不记录视频或字幕正文、完整私有路径；自有媒体只用于本轮tmp及设备私有测试目录。

证据边界：Spatial UI拆分RenderNode/材质，主窗PixelCopy及侧窗View树不包含完整空间合成；TextureView.getBitmap证明实际视频及字幕，不证明最终光学观感。旧媒体整窗alpha/参考帧组合断言在新承载中未通过（原native根View画布不含完整Spatial内容，字幕也使无字幕参考帧相关度变化），不能借本轮contentPass授予完整媒体像素Gate。SDK长名tooltip已接入，普通ADB hover未取得可确认的完整浮窗像素，实体鼠标悬停、侧窗空间位置、半透明最终观感、实听/同步、完整媒体矩阵与佩戴长稳仍需头显验证；Android Release不在本轮范围。P6-020与应用审核保持开放，G0～G6不因本轮专项改写。

收尾：最终Surface generation1→2、destroyedCount0→1，9秒暂停位置及上述设置保持，硬解GPU输出恢复、错误0。播放中静置后底栏隐藏；暂停态连续两次画面点击分别显示/隐藏，底栏采样alpha依次128→0，避免采样耗时跨过4秒自动隐藏造成误判。精确关闭自建播放器后存活root为空，已删除本轮设备私有样例目录及调试回执/PNG，用户视频、字幕、Linux home与应用资料保持；本轮不提交、不push。

---

[后篇：内置播放器、选片与控件（2）](player-2.md)
