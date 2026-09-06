# Phase 6 真机验证分册

> 设备：PICO Swan / B3110。本分册起于 2026-08-18 的 **代码落地 + 主机单测**，
> 后续追加性能基线与真实应用预检。Agent 只跑 Debug（根 `AGENTS.md` §1.4）。
> Release 与头显目视交给用户。

## 已验证（主机）

- `:app-catalog` Desktop Entry / 恶意 Exec 单测。
- `:rootfs-manager` overlay skip（fd=-1）与 overlay 第二次 extract。
- `:runtime-supervisor-api` 7000+ 错误码表。
- `protocol/package-schema/v1.md` 与会话 `IpcVersion=6` 分离。

## 失败现象 / 排查 / 修复

- **mpv 真实视频呈动态竖线**（2026-08-19 至 2026-08-20）。
  已修正 L1 cache 对复用 `wl_buffer` 只上传首帧的缺陷，并以全局
  `ObjectId` 避免不同 client 的 buffer/surface 数字 ID 碰撞。用户复测后
  连续帧已流畅且没有 GL 回退提示，但真实视频仍呈动态竖线。
  受管 mpv 从 direct Vulkan 改为 Wayland OpenGL ES 后仍无改善，故问题不属于
  mpv 选择的上层 GPU API，而在两者共用的 Turnip Wayland dma-buf/L1 路径。
  继续回查 L1 acquire 路径时发现
  `DMA_BUF_IOCTL_EXPORT_SYNC_FILE` 将实际 8 字节的 UAPI 结构错误编码成 24 字节
  (`0xC0186202`)，内核因此拒绝 ioctl；L1 随后在未等待 guest GPU 隐式写 fence
  时 mmap/upload，和“画面持续变化但呈竖线”一致。现将 L1/L2 合并到单一
  `dmabuf_sync.rs`，固定正确的 `0xC0086202`、`DMA_BUF_SYNC_RW(3)` 和 8 字节
  compile-time assert；失败日志补 errno。该修复仍走 Mesa EGL/Zink→Turnip→L1，
  不是软件 renderer。2026-08-20 用户在新 Debug 复测后竖线完全未改善；
  app-private native 日志显示新 ioctl 已成功，多数帧
  `dmabuf_l1_fence signaled=true`，所以 acquire-fence 错误被排除为竖线主因。
  L1 首次导入仅记录 5 行/5 列的 FNV 哈希和唯一计数（不持久化帧内容）。用户导出的
  `20260820-225052` 诊断中，MPV dmabuf 的 `unique_rows=5`、`unique_columns=5`，5 个
  行/列哈希均不同，且首/中像素也不同；因此 raw buffer 不是“只有一行像素再拉满”。
  新增的 `surface_element_geometry` 又证明 MPV 仅有一个完整 1920×1080 element，
  source/destination 均为全帧。用户复测 `wl_surface.enter`/leave 候选后竖线完全
  无改善且更卡，该候选已撤回；viewport/output 几何不是主因。

  2026-08-20 按需解析 `docs/handoff/cursor_chat_phase_6_development.json` 后还原出
  精确回归点：早期 MPV 在 DRM、Wayland Vulkan、wlshm 都因协议/驱动不满足而
  最终回退 `VO: SDL using OpenGL`，当时画面正常但非常卡；加入 viewporter/
  xdg-output 并强制 `gpu-next` 走 Turnip Wayland WSI/dma-buf 后，首次出现动态
  竖线。Phase 4 的 G3 固色 probe 只能证明传输可用，不能证明复杂 2D 图像在
  Turnip WSI dmabuf 中的 CPU 线性解释正确。锁定的 Mesa 26.1.6 源码确认
  `MESA_VK_WSI_DEBUG=sw` 会让 Wayland WSI 改用 `wl_shm`（必要时 present 前
  memcpy）。现以项目托管 `/usr/local/bin/mpv` 包装器仅为 MPV 设置该变量，
  `mpv.conf` 使用 `gpu-next` + Turnip Vulkan/waylandvk；Chromium 和其它客户仍走
  dma-buf。这是优先恢复正确画面的 L0 提交候选，预期有额外拷贝，1080p60
  最终性能仍交由 host MediaCodec 路线。`can't handle VT release` / `VT switcher` /
  `drmGetDevices permission denied` 仍是 DRM/KMS 探测噪音。

- **Chromium EGL_NOT_INITIALIZED / 点几下无响应**（2026-08-19，2026-08-20 续查）。
  PCI/sysfs 与 DRM 枚举失败是 PRoot 预期。项目已有真机通过的
  fd-less Zink/Kopper→Turnip→L1 路径，因此 GUI/终端 env 必须保留
  `MESA_LOADER_DRIVER_OVERRIDE=zink`；去掉它会回到系统 Mesa/DRM 失败。
  2026-08-20 真机 Chromium 151.0.7922.137 明确报
  `requested GL implementation not found in allowed implementations`：Chromium 当前
  Wayland factory 只接受 ANGLE OpenGL/OpenGLES/SwiftShader/Vulkan，旧
  `--use-gl=egl` 本身就是无效请求。现改为
  `--use-gl=angle --use-angle=opengles`，由 ANGLE 加载项目 Mesa EGL vendor，
  再走 fd-less Zink/Kopper→Turnip；继续禁用 Chromium 自己的 Vulkan/DRM 路径。
  删除不稳定的 `--in-process-gpu`，也删除会绕开已有
  `/dev/shm` 的 `--disable-dev-shm-usage`。点几下冻结与上述 L1 cache 首轮后
  不刷新高度吻合。另修应用中心时序：catalog GUI 必须等
  `ensureGpuProvisioned()` marker 成功后再 launch；GPU provision 用 Mutex 单飞。
  `Chrome New Tab for incorrect profile type` 可忽略。
  设备受管 flags 已在 2026-08-20 Debug session 启动后核对完成迁移，但用户再次
  复现 `(gl=none,angle=none)`、GPU process 初始化退出和冻结。设备文件核对发现
  Arch launcher 会同时读取 `/etc/chromium-flags.conf` 与 HOME 同名文件，而
  App Center 还会向 argv 注入第三份；重复 GL selector 的 Chromium 行为未定义。
  现改成 rootfs `/etc` 单一权威：启动时只删除带 SpatialStudio-managed 标记的
  旧 HOME 副本（用户文件保留），catalog 检出 managed distro config 后不再重复
  注入；Electron/direct binary 仍由 catalog 注入。
  2026-08-20 用户确认参数去重后 Chromium 已不再卡死。同次新 PID 日志中已无
  `(gl=none,angle=none)` 和 GPU process 初始化退出；仍有 DRM/PCI sysfs、inotify
  sysctl、udev 和 system/session DBus 缺失的探测噪音，但当前不对应功能性失败。
  **已验证（用户目视）**：连续交互不再卡死。
  **未证明**：`chrome://gpu` renderer 详情；噪音清理不阻塞 MPV/滚动主线。

- **终端不能滚动、不能 Ctrl+C/V、不能呼出 Android IME**（2026-08-19）。
  滚轮只转发 SOURCE_MOUSE 且把 ±1 槽当 Wayland 像素（1px）。Ctrl 常只在
  metaState 里、scanCode=0 被丢掉；KEYCODE_A=29 绝不能当 evdev。IME 用 1×1
  视图 + SHOW_IMPLICIT，PICO 当它不是编辑器。已：轴换算、修饰键合成、全窗
  `LinuxImeView` + `WindowInsetsController.show(ime)`，硬件键消费避免双写。
  preedit/commit/delete 统一先验 text-input enable；focus target 变化会
  disable 旧窗口再 enable 新窗口。pointer frame 改为调用方每批显式一次，
  input receipt 降 DEBUG，避免 Release 高频 logcat。
  foot.ini scrollback=10000，Ctrl+V 粘贴（Ctrl+C 仍是 SIGINT）。2026-08-20 用户
  已验证文本输入、Ctrl+V 与 Ctrl+Shift+C；后者曾因外部电脑—设备剪贴板同步
  软件未同步而误判，直接在设备 Android 应用粘贴可用。
  同轮确认外接触摸板两指滚动仍无效。排查发现 Android 14+ 触摸板使用独立的
  `AXIS_GESTURE_SCROLL_*_DISTANCE` 像素轴，旧代码只读滚轮轴；同时已转发事件仍
  交给 Android 默认分发，并把额外触点伪造成重复左键，Foot 日志确有 repeated
  press/stray release。已改为输入所有权状态机：消费已转发事件、处理完整 historical
  samples、区分 Wayland Finger/Wheel（仅 Wheel 带 v120）、失焦释放按键；
  Shift/Ctrl+方向键保持原生组合交给客户端做字符/单词级扩选。用户随后复测发现
  两指动作实际变成按住左键拖选并反向滚动；根因是 Android 还把触摸板 contact
  镜像到 touch path，而 Activity 无条件将所有 ACTION_DOWN 伪造成 BTN_LEFT。
  现忽略 SOURCE_TOUCHPAD contact、用 touch/generic 共用集合去重实体按钮，并在
  gesture axis 到达时释放可能漏入的 synthetic BTN_LEFT；gesture distance 是
  手指行程，转成 Wayland 内容方向时两轴取反。但用户复测后滚动仍变成拖选。
  `dumpsys input` 随后给出确定根因：PICO `station_touchpad` 只广告
  `GESTURE_X_OFFSET/GESTURE_Y_OFFSET` (-1..1)，没有现有代码读取的
  `GESTURE_SCROLL_*_DISTANCE`；因而解码结果始终为零。现保留标准 pixel-distance
  轴优先，并将 proportional offset 按 1920×1080 guest buffer 缩放为 Finger 轴回退。
  终端里 Shift+方向出现 A/B/C/D 是方向键 ANSI 转义序列的尾字节；foot 普通模式
  没有键盘选区模型（其 Shift+方向扩选只存在于 scrollback-search 模式），不应
  冒充成全局文本选区。GUI 文本客户端仍原样收到 Shift/Ctrl+方向组合。
  **未证明**：offset 轴回退版 Debug 的触摸板滚动/点击。Shift+方向的
  A/B/C/D 仍在，用户同意先按工程机/系统兼容问题降优先级。

- **输入正文立即闪退**（2026-08-19，Release 真机两次复现）。
  crash buffer 明确为 `UnsatisfiedLinkError: nativeImePreedit`，调用链
  `LinuxInputConnection.setComposingText → CompositorHost.imePreedit`。Rust
  源码已有导出，但 Cursor 注入的临时 `CARGO_TARGET_DIR` 让 cargo-ndk 重建到
  项目外，Gradle 随后从 `native/target` 打包旧 `.so`。修复：Gradle/脚本统一
  钉 `<repo>/native/target`；新增 `verify-jni-exports.sh` 从两个 Kotlin
  `external fun` 类派生清单，打包前校验 27 个动态符号。**已验证（主机）**：
  新 `.so` 27/27；**未证明**：装机后 composing/commit/delete。

- **硬解能力不是硬件缺失**（2026-08-19，ADB 只读枚举）。
  `media.player` 列出 QTI 硬件 Codec2：`c2.qti.avc/hevc/vp9/av1.decoder`；
  Android MediaCodec 可以向 `ANativeWindow` 直接输出。guest Linux mpv 不能
  链 Bionic MediaCodec，`/dev/video*` 也是 `system:camera`，所以当前软解是
  ABI/进程边界而非 SoC 限制。优雅硬解路线是 host libmpv/MediaCodec
  `media-bridge`（同一 PICO Surface），不是放宽 `/dev/video*` 或伪造 VAAPI。
  上游依据：[Android NDK MediaCodec](https://developer.android.com/ndk/reference/group/media)
  （decoder configure 直接接 `ANativeWindow`）；
  [mpv manual](https://mpv.io/manual/stable/)（`hwdec=mediacodec` 只在 Android
  `gpu-context=android`/`mediacodec_embed` 可用，后者无字幕/OSC）。

- **固定视频自动化矩阵与 MediaCodec Gate**（2026-08-24）。本轮先定义问题和停止线：
  同一条 1920×1080@60 AVC 流必须区分解码、guest→host 传输和 PICO Surface 呈现；
  只有真实渲染帧达到 60 fps 且零丢帧才算性能 Gate，通过硬解最小 Gate 后停止继续
  微调 guest 全帧软件提交链。测试输入固定为 Git commit URL、大小和 SHA-256：
  `big-buck-bunny-1080p60-h264.mp4` 为 14,423,025 bytes、
  `badb5340b91a89f7b9910dc42f507bb2afdf857e054012c100d56ea3bde775a6`；另以
  1280×720@30 HEVC、SHA-256
  `f110da4f156dde1c5fcf38895109568660b6464aa9c33d3c042d2470e2a9c364`
  作 guest 控制组。自动化会校验 hash/元数据、唤醒头显、运行 playback 与
  decode-only、采集 mpv/host/PRoot 指标并生成 Markdown；ADB 自动探测 PICO
  Connect 使用的 5038 端口。

  **失败现象与排查路径**：首个下载样本文件名写 1080p、实际只有 720p，已弃用并
  删除；一次头显睡眠导致无 PICO Surface，该轮数据作废。固定输入的最终 mpv 证据
  位于 `tmp/video-playback-20260824-050742/report.md`：`gpu-next` + Turnip、
  `hwdec=no`、Mesa software WSI→L0 路径创建 1456 个 host frame，但 VO drop
  346/1793（19.30%），host present 45.59 fps、frame interval P95 31 ms；host
  render P50/P95 仅 2/4 ms，mpv 最大 CPU 73.3%，估算全帧 RGBA 上传
  360.7 MiB/s。相同 AVC 的 decode-only 为 509 fps（目标的 8.48 倍）、decoder
  drop=0，排除 CPU 解码为主瓶颈。720p30 HEVC 控制组零 drop 但 host 仅
  25.08 fps，同样指向 frame callback/present pacing。两种 host frame deadline
  候选使 AVC drop 反而落在 23.7%～29.0%，均已完整撤回；未留下产品代码改动。

  **修复与已验证**：新增 Debug-only `MediaCodecProbeActivity`，用
  `MediaExtractor`/`MediaCodec` 把同一 app-private AVC 文件直接输出到独立 PICO
  WindowContainer 的 Surface，并以 `OnFrameRenderedListener` 记录真实 render
  callback；不是只枚举 codec。`tmp/mediacodec-gate-20260824-045520/report.md` 与
  `tmp/mediacodec-gate-20260824-045624/report.md` 两轮均使用
  `c2.qti.avc.decoder`，input/output/rendered 均为 1800/1800/1800、drop=0、
  60.000 fps、interval P95 16.667 ms，首帧分别为 290 ms 和 239 ms；每轮关闭后
  都收到 `container_closed`，没有遗留 Activity。最终 APK 又以严格的
  “全部 input=output=rendered、零 drop、≥59.5 fps、interval P95≤18 ms”判据运行，
  `tmp/mediacodec-gate-20260824-051228/report.md` 为 1800/1800/1800、
  60.000 fps、P95 16.667 ms、首帧 241 ms；加入私有路径校验和失败清理后，
  `tmp/mediacodec-gate-20260824-051510/report.md` 第四轮仍为 1800/1800/1800、
  60.000 fps、P95 16.667 ms、首帧 250 ms。由此证明绕开未压缩
  Wayland/RGBA 传输后，同设备、同输入可达到 1080p60。

  Debug 全量 Linux 构建通过 451 个 tasks、全部 JVM/Rust 单测、27/27 JNI、
  Android arm64/16K/APK/模块边界 Gate；补充的 spatial-window-host/diagnostics
  定向单测也通过。Phase 3 smoke 的旧脚本依赖隐式 readback，首次因此误报；现改为
  每次 hash/orientation 前显式 `READBACK`，并在启动和 guest 命令前唤醒设备，最终
  `tmp/smoke-phase3-20260824-050438` 全绿。Debug 为同签名覆盖安装，未清 app data、
  rootfs 或 Linux home；测试媒体已从 app-private 和 `/data/local/tmp` 清除。

  **当时未证明 / 后续处理**：这个 AVC 最小 Gate 本身没有音频、播放控制、字幕、正式
  媒体入口，也没有验证 HEVC 1080p，不能单独写成产品 `media-bridge` 已完成；HEVC、
  音频、控制、正式产品容器、Surface 重建和 Linux checker 共存已由下一项补证；
  Release、佩戴长稳与头显目视仍未证明。PICO Shared Space 下 ADB screencap 返回
  `Capturing failed`，自动数值
  证据无法证明头显中无竖线、清晰度或主观声画同步。上游依据：
  [MediaCodec Surface 输出](https://developer.android.com/reference/android/media/MediaCodec)、
  [MediaExtractor](https://developer.android.com/reference/android/media/MediaExtractor)、
  [Android codec 性能点](https://developer.android.com/media/optimize/performance/codec)、
  [mpv stable manual](https://mpv.io/manual/stable/)。

- **正式 `media-bridge` 与 HEVC/AAC 产品 Gate**（2026-08-24）。用户提供的历史终端
  记录先固定了回归事实与停止线：旧 `wizdomiot.mp4` 是 HEVC 1920×1080@60 + AAC，
  播放到 47 秒已有 812 dropped、A-V 0.073 秒和 audio underrun；当时链路为
  HEVC CPU decode→Turnip→Mesa GPU→`wl_shm`→host GLES upload→PICO Surface。
  软件路线只要 drop 超过 2% 就停止微调，产品目标改为压缩媒体直接进入 Android
  QTI decoder/Surface，并补 play/pause/seek/volume/close。该历史文件已不在设备，
  所以本轮使用公开固定输入
  [Blender Big Buck Bunny HEVC 1080p60](https://lafibre.info/videos/test/201411_blender_big_buck_bunny_60fps_1080p_hevc.mp4)：
  146,712,947 bytes、SHA-256
  `5085020de4cb74f9955cc6ba38f1eaea98511f4bd650c8f7f97abd92c47a5b58`，实际元数据为
  HEVC 1920×1080@60、AAC 48 kHz stereo。来源页面把它描述为 60 秒，但容器实际
  duration 是 600.05 秒；首轮 85 秒 deadline 因而失败，证据在
  `tmp/mediacodec-gate-20260824-052032/report.md`。自动 Gate 随后增加显式
  `max_duration_us`，不再根据网页描述猜时长；
  `tmp/mediacodec-gate-20260824-052330/report.md` 的 QTI HEVC 直通结果为
  input/output/rendered 3600/3600/3600、drop 0、60.000 fps、P95 16.667 ms、首帧
  255 ms，decoder 为 `c2.qti.hevc.decoder`。

  产品修复不是继续修改 guest compositor。新增独立 Gradle `:media-bridge`：
  `MediaLibrary` 只扫描调用者给出的 Linux home、拒绝越界和 symlink，稳定 media ID
  由相对路径生成；`FrameworkMediaController` 在单 Looper 上用 Android framework
  `MediaPlayer` 从 app-private 只读 FD 解复用/解码，直接绑定 PICO 容器的
  `Surface`，并管理 audio focus、Surface attach/detach 与幂等 release。版本 1 控制
  接口覆盖 play/pause/seek/volume/close。产品 `MediaPlayerActivity`、`media-player`
  WindowContainer 与应用中心“视频播放器/硬解播放”入口均在 main/release 源集；只有
  自动打开和控制广播在 debug 源集。日志只记录 media ID、文件名、codec/mime、位置和
  指标，不记录完整私有路径或媒体内容。选用 framework API 的依据为 Android 官方
  [MediaPlayer](https://developer.android.com/reference/android/media/MediaPlayer)、
  [metrics constants](https://developer.android.com/reference/android/media/MediaPlayer.MetricsConstants.html)
  与[状态/资源管理](https://developer.android.com/media/platform/mediaplayer/state-resources)。

  **失败现象、排查与修复**：第一轮产品报告
  `tmp/media-player-20260824-053200/report.md` 把 prepare 阶段的旧 `PAUSED@0` 当成
  pause 响应，实际结构化日志已有稳定 `PAUSED@10771`；脚本改为只接受位置 ≥1 秒的
  新事件。活动中的 `MediaPlayer.getMetrics()` 在该 vendor 只给 codec/mime/playingMs，
  frames/drop 为 -1，因此 2% 判据改用播放器释放后 `dumpsys media.metrics` 的同 UID
  最新 NuPlayer 终态，音频用 `AUDIO_CONTENT_TYPE_MOVIE` AudioTrack 终态。首次修正
  `tmp/media-player-20260824-053835/report.md` 又因包信息实际字段是 `appId` 而非
  `userId` 漏匹配；已兼容两者。控制会话 seek 会固定 flush 约 140～148 个排队帧，若把
  它与 60 秒稳态混算可出现 3.38% 假失败，故控制会话和全新无 seek 性能会话严格隔离，
  不抬高 2% 阈值。Android app sandbox/SELinux 还拒绝测试文件 hardlink，脚本改为两份
  临时 copy 并在 finally 全删。重复 Gate
  `tmp/media-player-20260824-054419/report.md` 发现 release 前主动 `stop()` 会让 vendor
  NuPlayer 终态偶发只剩 duration/playingMs、缺 codec/frame/drop；产品改为先取 live
  codec metrics 后直接 release，系统终态解析也始终选择最新会话而非回退旧记录。

  扩展画面/生命周期 Gate 又留下四条失败链。第一轮集成在约 60 秒后由普通
  `screen_off_timeout` 关闭显示，脚本因此把 timeout 临时设为 30 分钟、充电 stay-on
  设为 7，并在 `finally` 原样恢复；不把改动留给用户。第二轮发现 Activity ticker
  可能早于首个 Surface/controller 启动，旧实现遇到 null 就永久退出；现改为 release
  前始终重调度。第三轮发现 API 36/PICO vendor 的 `PersistableBundle` 把 frames/drop
  作为 `Long`，旧 `getInt` 产生 type warning 和 -1；现统一按 `Number` 读取。第四轮
  `tmp/media-player-20260824-062705/report.md` 尝试 300 秒无人佩戴播放：终点
  PixelCopy 仍是正确画面、Linux checker hash 未变，但只取得 75 个 Surface FPS 样本、
  一次 destroy 和 5140 audio underrun，Gate 正确失败。logcat 在 06:33:13 明确记录
  `fallback_sleep action=fire_sleep source=no_eye_and_psensor_far` 与
  `sleep reason=psensor`；当时 `sys.pxr.hmd.wear_status=far`，并非 thermal 或播放器
  自行停止。`pvr.factorytest.never.sleep` 是受保护属性，shell `setprop` 被拒绝，通用
  `cmd power` 也不能覆盖 PICO wear policy。因此无人佩戴 5 分钟样本不构成长稳证据，
  后续必须由用户佩戴头显或物理遮挡接近传感器复跑，禁止放松断言。

  **最终已验证**：`tmp/media-player-20260824-054657/report.md` 与
  `tmp/media-player-20260824-054905/report.md` 是修复后的两次独立最终重复。两轮 pause
  位置稳定、seek 到 30 秒、0.35 音量、resume、close 均通过；视频均为
  `c2.qti.hevc.decoder` / `video/hevc`，音频均为 `c2.android.aac.decoder` /
  `audio/mp4a-latm`。无 seek 的 60 秒稳态分别得到 3552/3551 frames、drop 0
  （0.000%）、playingMs 66049/65790；PICO Surface FPS 样本 62/61，P05 均 59.67、
  median 均 60.00；AudioTrack underrunFrames 均 0，结构化状态没有 ERROR。每轮关闭后
  两份 app-private 测试媒体和 `/data/local/tmp` staging 均清除。没有发生签名冲突或
  数据重置，原 rootfs/Linux home 保留。定向 Gradle 209 tasks 通过；完整 Linux Debug
  Gate 508 tasks 通过；最终 `tmp/smoke-phase3-20260824-055122/report.txt` 的 rootfs、
  compositor、Adreno EGL、输入、toplevel、关闭与 readback 全绿。

  画面与生命周期扩展 Gate 以 Android 官方
  [PixelCopy](https://developer.android.com/reference/android/view/PixelCopy) 读取暂停态
  `SurfaceView` 的实际 1920×1080 帧，再用
  `MediaMetadataRetriever` 解出同位置 reference；只记录 96×54 采样的 hash、色数、
  行列变化、luma correlation 与 RGB MAE，PNG 仅暂存在 app cache 和本轮项目内
  `tmp/`，不进入 JSONL。强制重建遵循官方
  [SurfaceHolder.Callback](https://developer.android.com/reference/android/view/SurfaceHolder.Callback)
  生命周期，要求 generation、destroy 计数和播放位置同时前进。三个通过报告分别为：
  `tmp/media-player-20260824-061350/report.md`（画面/reference、动态 hash、重建和
  60 秒稳态）、`tmp/media-player-20260824-062326/report.md`（首次加入 Linux checker
  共存）以及修完 ticker/指标类型后的两次最终重复
  `tmp/media-player-20260824-063632/report.md`、
  `tmp/media-player-20260824-064333/report.md`。前一轮首帧/第二帧 correlation 为
  0.998465/0.990801，hash 不同；Surface generation 1→2、destroy 0→1，位置
  36260→40250 ms；重建后 correlation 0.973845，继续播放。全新稳态末帧位置
  65071 ms、correlation 0.956703、RGB MAE 15.946；`c2.qti.hevc.decoder` 终态
  4279 frames/drop 0/playing 72519 ms，61 个 Surface 样本 P05 59.67、median 60.00，
  AudioTrack underrun 0，稳态意外 destroy 0。Linux checker 初末 readback hash 均为
  `4044490721491733215`，期间有 3 次 frame_presented，证明同一 Smithay session 的
  Linux 空间窗口未被 host 视频播放破坏。测试前后 `screen_off_timeout` 为
  60000→1800000→60000，stay-on 为 0→7→0；无签名冲突、无 app 数据/rootfs/home
  重置，设备 cache/staging 已清理，持久演示视频保留。后一轮再次得到画面/reference、
  dynamic hash、generation 1→2/destroy 0→1、Linux checker 同 hash、61 个 FPS 样本
  P05 59.67/median 60.00、3810 frames/drop 0/playing 70649 ms 和 underrun 0，证明修复
  结果可重复。代码定稿后完整 `./scripts/build-linux.sh --skip-bootstrap` 再次通过 508 个
  Gradle tasks、全部 JVM/Rust 单测、27/27 JNI、arm64/16K/APK 与模块边界 Gate；新 APK
  同签名覆盖安装，没有数据重置。最终
  `tmp/smoke-phase3-20260824-064849/report.txt` 的 rootfs、compositor、Adreno EGL、
  输入、checker 映射/方向、host close 与固色 readback 全绿。

  **未证明 / 未解决**：当前产品第一版没有字幕、滤镜、自动 unsupported-format fallback
  或 guest 主动发起的受控 FD IPC。Surface destroy/recreate 和一个 Linux checker
  共存窗口已经真机证明，但其它高质量 PICO 窗口、多 Linux 动态窗口以及佩戴条件下
  5 分钟以上热稳态尚未运行；若复用当时的 PICO Connect 5038 server，应先把本机 config
  的 `adb.server_port` 设为 `5038`，再运行
  `./scripts/test-media-player-linux.sh --skip-build --steady-seconds 300`，
  运行期间必须佩戴头显或遮挡接近传感器。PixelCopy 证明 decoder 交给该 Android
  Surface 的源像素正确，不能越过 PICO compositor 证明头显最终 transform 后的色彩、
  清晰度、无竖线及主观声画同步；这些项目以及 Release 均留给用户目视，不能写成已验证。

- **Chromium/Electron 默认走 X11 且必须 `--no-sandbox`**（2026-08-19）。
  缺 `XDG_SESSION_TYPE=wayland` 时 Ozone 不当成 Wayland session；PRoot 假
  uid + 无可用 user namespace/setuid，sandbox 无法在内核里落地（不能靠改
  PRoot 解开）。已：会话 env 补 `XDG_SESSION_TYPE`/`ELECTRON_OZONE_PLATFORM_HINT`；
  rootfs `/etc/chromium-flags.conf` 为 distro launcher 单一权威；GUI direct
  Chromium/Electron binary 由 `ChromiumLaunch` 注入 ozone + `--no-sandbox`。
  **未证明**：真机 Chromium/Electron 无手工参数稳定出窗。

- **Release 终端 `pacman`：Public keyring not found / Keyring is not writable**
  （2026-08-18，用户头显）。终端是 uid 1000；官方 rootfs 无 `/etc/pacman.d/gnupg`；
  Phase 6 把 `pacman-key` 从开终端路径拿掉后，用户侧 `pacman`/`yay` 既没有钥匙圈
  也没有写权限。当前 Release 应急：`su`（密码 `root`）后
  `pacman-key --init && pacman-key --populate archlinuxarm`。下一版在开终端/
  商店/GPU pacman 前由 root 自动 init（认 pubring 文件）。

历史相关：

- 设备侧为开终端跑 `pacman -Syu` 可达数分钟到十几分钟（Phase 3 在线 provision）→ **已删**，改为 APK overlay。
- foot 单飞 `AtomicBoolean` 导致第二次启动静默失败 → Phase 6 改为每次新 `launchId`。

- **性能基线首次真机安装的三段失败链**（2026-08-22，Debug，
  `PB331XPGL6150039G`）。第一段，按钮部署的 Android 临时文件继承 0600，脚本仅增加
  执行位后成为 0711，uid 1000 无法读取；部署器现显式生成脚本 0755、普通资产 0644，
  重复部署仍保留 `results/work/.cache`。第二段，官方 rootfs 带
  `libelf-0.195-1`，guest-base 构建时升级到 `0.196-1`，tar overlay 无法表达删除，
  导致 pacman 报 duplicated database entry 和文件冲突。生成器现记录 pacman 构建前后
  被替代的精确本地数据库目录；`RootfsManager` 只接受安全 basename 并在 overlay 后
  删除，恶意路径会使安装失败。真机启动恢复已验证旧条目移除且只保留 `0.196-1`。
  第三段，Arch 包完整提交后 GitHub 临时不可达，Zstd/STREAM 下载失败；两份固定 hash
  源码现随套件部署，安装器优先离线校验/复制。

  后续 STREAM 编译又证明 guest-base 内 GCC/ld/g++ 的 tar hardlink 在 Swan SELinux
  拒绝 `link(2)` 后，被旧提取器复制成 0600。`pacman -Qkk gcc binutils` 精确列出 9 个
  permissions mismatch；本轮只把这 9 个已证明的可执行副本恢复到 0755，安装随即成功。
  产品提取器现以保留 tar mode 的 `copy` 降级并检查 copy 错误，Rust 回归测试通过。
  为保留已经完成升级和安装的 rootfs，本轮没有再做一次强制 rootfs 重装，所以“新版
  提取器从全新镜像生成所有 hardlink 副本权限正确”仍是未证明项。

- **性能基线图形真机收敛**（2026-08-22）。Arch `vkmark` 默认同时加载 display 与
  Wayland winsys，KGSL Turnip 因不支持 `VK_KHR_display` 在枚举阶段失败；即使传
  `--winsys wayland`，未隔离插件时仍失败。套件现把 `wayland.so` 复制到私有目录并
  只从该目录加载。glmark2/vkmark 的默认 mailbox 又可超过 compositor 的每客户端
  600 commits/s 保护，产生 `commit rate exceeded`；两者现固定 1920×1080、FIFO、
  三场景及 profile 时长。真机 smoke 三场景均完成，renderer 为
  `zink Vulkan 1.4 (Adreno 840 / MESA_TURNIP)`，glmark2=20、vkmark=20。
  `vulkaninfo --summary` 仍会单独触发 `VK_KHR_display` 失败，原始日志保留；Wayland
  `eglinfo` 已给出 Zink/Turnip renderer，因此 `gpu-info` 汇总为 OK，不把该工具限制
  写成 GPU 不可用。

## 2026-08-22 性能基线真机结果

- Debug APK 覆盖安装成功，无签名冲突，未卸载应用、未清 app data/rootfs/home。
  ADB 识别 B3110；Debug 包含 probe receiver 且为 DEBUGGABLE。
- 应用内按钮最终部署套件 1.0.3（31 个受管资产）；脚本 0755、普通文件 0644，重复
  部署后 `results/deploy-marker.txt` 的 `preserve-me` 仍存在。普通用户执行
  `./run.sh list` 返回 13 个目标、rc=0。
- root 安装器使用临时 `DownloadUser=root + DisableSandbox` 配置且不改变签名策略；
  完整 `pacman -Syu --needed` 最终 rc=0。已安装 fio 3.42-1、sysbench 1.0.20-2、
  stress-ng 0.21.04-2、glmark2 2023.01-2、vkmark 2025.01-2、time 1.10-1，
  STREAM 真机编译成功。
- uid 1000 的非图形 `smoke all` rc=0，结果目录：
  `/home/spatialdesktop/spatial-benchmarks/results/20260821T194526Z-aarch64-smoke-31477/`。
  单样本摘要：sysbench prime 单核 2113.94 events/s、多核 9013.46 events/s；Zstd 冷编译
  `-j1` 78.33s、`-j8` 53.45s；STREAM Triad 45704.1 MB/s；fio direct 顺序读
  516.2 MB/s、写 532.6 MB/s，4K 随机读 11472 IOPS、写 4905 IOPS，fsync 写
  4816 IOPS/P95 0.247ms；stress-ng 8 worker 355.49 bogo-ops/s。
- 图形 smoke 结果目录：
  `/home/spatialdesktop/spatial-benchmarks/results/20260821T195434Z-aarch64-smoke-5374/`。
  glmark2 与 vkmark 都为 20 分，三场景约 20–22 FPS；1.0.3 的独立 `gpu-info` 结果目录
  `/home/spatialdesktop/spatial-benchmarks/results/20260821T195612Z-aarch64-smoke-7104/`，
  summary 状态 OK。
- Linux 全量 Debug Gate 445 tasks 通过；全部 Rust/JVM 单测、27/27 JNI、AArch64/16K、
  模块边界均绿。完整 Arch 升级后再次运行当时的 Phase 6 smoke，6 项全部 PASS，18 秒；
  报告在 `tmp/smoke-phase6-20260822-035324/report.txt`。

这些是 smoke 单样本，只证明链路和大致数量级，不作为跨机器正式比较成绩。正式比较仍
需普通用户在相同环境下跑 `standard` 至少三个样本，并记录其它 PICO 窗口共存状态。

## 2026-08-23 LibreOffice 真机可用性预检

### 环境与演示文件

- Debug APK、B3110 `PB331XPGL6150039G`、官方 Arch Linux ARM AArch64 rootfs
  `20260815`。本轮没有换装 APK、没有清 app data/rootfs/home，也没有运行 Release。
- 保持 pacman 包与数据库签名校验；临时配置只设 `DownloadUser=root` 和
  `DisableSandbox` 以适配 PRoot。完整事务升级/安装 102 个包（下载 216.16 MiB、
  rootfs 净增约 862.41 MiB），核心版本为 `libreoffice-fresh 26.2.5-2`、
  `libreoffice-fresh-zh-cn 26.2.5-1`、`gtk3 1:3.24.52-1`、`glycin 2.1.5-2`，并安装
  Carlito/Caladea/Liberation；现有 `wqy-microhei` 提供中文字体。生成并实际采用
  `zh_CN.UTF-8`，最终 GUI 进程环境确认 `LANG=zh_CN.UTF-8`、
  `SAL_USE_VCLPLUGIN=gtk3`、`GDK_BACKEND=wayland`。
- 演示文件取自 LibreOffice 官方 QA 仓库固定 commit
  `818a469f17f1faec819a18b6d3be759b533e0de1`，设备目录为
  `/home/spatialdesktop/LibreOffice-Demos/`：
  - Writer `090716_Studentische_Arbeit_VWS.docx`，设备名
    `writer-student-paper.docx`，SHA-256
    `085e8dbbb0674ac78906710dcd1a431d162fe3432d86adaa18f578a514a83125`；
  - Impress `multiplelayoutfooter.pptx`，设备名
    `impress-multiple-layouts.pptx`，SHA-256
    `68ef133fa15fd995f4b649209c78a3173cc29e8567c18ad210f7a6f181045661`；
  - Calc `functions-excel-2010.xlsx`，设备名
    `calc-excel-functions.xlsx`，SHA-256
    `16a2f714110e538e505d566ff4fdf8267c49ac80b11f87b2b671bac894537b25`。
  三个 ZIP/OOXML 容器下载后 `unzip -t` 通过，host/device hash 一致。来源：
  [LibreOffice core](https://github.com/LibreOffice/core/tree/818a469f17f1faec819a18b6d3be759b533e0de1)。

### 失败现象、排查与当前测试修复

1. Arch 的 `/usr/bin/libreoffice`（`oosplash`）读取 `/proc/version`；PICO Android
   SELinux 对 app uid 返回 `Permission denied`，导致包已成功安装但启动器返回 1。
   直接运行 `soffice.bin --version` 成功，版本为 `LibreOffice 26.2.5.2
   620(Build:2)`。设备临时 `/usr/local/bin/libreoffice` 绕过 `oosplash`，并正确
   处理 `soffice.bin` 首次建立 profile 后返回 81、要求重启自身的语义；
   `lowriter`/`loimpress`/`localc` 指向该包装器。
2. GTK3 首次加载 Adwaita SVG 图标时，Glycin 2.1.5 通过 Bubblewrap 建嵌套
   namespace；Android/PRoot 中 loader 以状态 1 提前退出，随后 GTK
   `ensure_surface_for_gicon` 断言并使 LibreOffice 以 134 退出。Glycin 上游说明
   Linux 默认用 bwrap 隔离 loader；2.2 alpha 才新增显式
   `GLYCIN_DISABLE_SANDBOX=i-know-the-risks`。本轮只在 LibreOffice 私有 PATH 中放置
   测试 shim，且只允许执行 `/usr/lib/glycin-loaders/*` 和 `/usr/bin/true`，由此
   绕过不兼容的 namespace。它降低恶意图片的隔离强度，**只属于真机预检方案，
   不是可直接产品化的安全修复**。上游依据：
   [Glycin README](https://github.com/GNOME/glycin/blob/main/README.md)、
   [Glycin NEWS](https://github.com/GNOME/glycin/blob/main/NEWS)。
3. 为反复重建中文三窗而直接 `SIGTERM` LibreOffice 时，休眠期创建且未拿到 PICO
   Surface 的旧 toplevel 会残留在 native topology，并最终触发
   `window_cap_reached`。停止/重启 compositor 后拓扑清空，三窗恢复。该路径是测试
   强杀造成的异常退出，不代表正常“文件→退出”必现，但暴露了 client 断连后未完整
   回收无 Surface toplevel 的生命周期风险，后续应增加定向回归。
4. **Calc 拖拽填充后全实例似乎卡死，重开时报 GDK 断管**（2026-08-23，用户目视）。
   用户输入相邻两格 `1`、`2`，选中后拖拽填充柄生成后续序列时 Calc 不再响应；关闭
   卡死窗口后执行 `libreoffice --calc`，终端显示
   `Error reading events from display: 断开的管道`。Android crash/ANR buffer、native
   protocol error、compositor restart 与本轮 `commit rate exceeded` 均为空；原 Calc
   client PID 11193 是在宿主窗口关闭流程发送 `xdg_close`、销毁 popup 后才以
   `ConnectionClosed` 断开，因此 GDK 断管是关闭已卡窗口的结果，不是最初故障。

   第一轮拖拽时序与代码检查先定位到单 seat 输入所有权缺陷：每个 PICO
   `LinuxContainerActivity` 各自维护 `pressedPointerButtons`，若 press 在窗口 A、
   release 在窗口 B 到达，B 因本地未见 press 会丢弃 release；Activity 保持 resumed
   时，PICO spatial focus 变化也没有释放。Smithay 的 `ClickGrab` 只有在 seat 的
   `pressed_buttons` 清空后才解除，因此旧 Calc 可继续吞掉后续窗口输入。修复将 pointer
   button owner/去重收敛到 `CompositorHost` 的单一 Wayland seat：跨 Activity release
   路由回原 owner；新窗口 press 若撞到旧 owner，先发送旧 release+frame；Android
   window focus 与 PICO spatial focus 任一路径失焦都主动释放。Activity 不再因为本地
   没见 press 而抑制 release。

   JVM 新增 4 个回归：跨窗口 release、用新 press 修复旧 grab、按窗口失焦释放、重复
   press 去重。Debug 真机用两个独立 foot toplevel 注入 A motion/press→B release→B
   motion，native 记录 release 仍以 A 的 `window_id` 入队，随后 B pointer 正常入队；
   两 client 无 protocol error/异常断连。该最小 Gate 证明跨窗口 seat 状态收敛，但
   用户在该 Debug 上用鼠标重做原始填充柄步骤后再次复现，因此 pointer owner 只是
   必要的输入健壮性修复，**不是本次 Calc 故障的充分根因**。

   第二次现场保留了 PID 30058：进程仍为 `S (sleeping)`，约 259 MiB RSS，主线程停在
   正常事件循环 `do_sys_poll`，其余 8 个线程均在 poll/futex/epoll 等待；CPU tick 在
   1 秒采样间不变，Android 无 crash/ANR，native 无 protocol error/disconnect。物理
   输入设备确认为 `Logitech Pebble Mouse`，系统 button state 为 0。这排除了 Calc
   计算忙循环、Android ANR 和鼠标仍物理按下。

   PICO/Android 原始事件给出了更直接的时序：16:43:16.425 在 `(151,262)` 收到
   `ACTION_DOWN` + `ACTION_BUTTON_PRESS`；6 秒拖拽中只在 `(151,264)` 收到一次
   `ACTION_MOVE`；16:43:22.549 松开已到 `(151,307)`，且 Android 先派发
   `ACTION_BUTTON_RELEASE`，再派发同时间戳的 `ACTION_UP`。旧 generic-motion 路径
   在 `ACTION_BUTTON_RELEASE` 只发 Wayland button，不先发该事件坐标；Wayland button
   本身不携带坐标，于是 Smithay 在旧坐标 `(151,264)` 结束 grab，真正的终点
   `(151,307)` 直到随后的 touch-path `ACTION_UP` 才到达，已经晚于 grab 结束。随后
   16:43:23.938 的普通点击仍完整到达 SpatialStudio，说明不是 release 被其它窗口
   吞掉。

   第二轮修复让 generic `ACTION_BUTTON_PRESS/RELEASE` 都严格按
   `motion(final coordinate) → button → frame` 转发；即使重复按钮被 seat owner 去重，
   仍保留坐标同步。新增两条 JVM 回归分别锁定正常 release 顺序和重复按钮只更新坐标。
   全量 Linux Debug Gate 再次 451 tasks 通过并覆盖安装；同签名安装保留 rootfs、Linux
   home、LibreOffice 配置与演示文件。新 Calc PID 4500、窗口
   `win-7471d8b9-896a-4c57-83a3-7258d27957bd` 已映射为 1920×1080，等待用户重做同一
   鼠标填充柄手势。该目视复测通过前仍不把候选写成最终关闭。

   **第二轮候选也被真机复测否定。** 用户在该版本的新空白 Calc 中再次用鼠标拖拽
   填充柄后失去响应。保留现场时 `soffice.bin` PID 9189 仍为 `S (sleeping)`、约
   250 MiB RSS、9 个线程；主线程停在正常 `ppoll`，Wayland client 没有断开，Android
   仍无 crash/ANR。冻结后的持久 native 日志在 17:19:15--17:19:18 继续收到该窗口的
   `input_event`，并出现 IME commit/connection 事件，但没有与交互相对应的新内容帧；
   后续 `frame_presented` 只伴随 PICO visibility 变化，属于重新显示已有缓存内容的证据，
   不能证明 Calc 恢复绘制。由此，`motion(final coordinate) → button → frame` 是必要的
   协议顺序修正，但不是填充柄故障的充分根因。

5. **client 断连后的幽灵窗口与恢复流程**（2026-08-23）。第二轮候选安装后首次启动的
   Calc PID 4500 在窗口映射约 3 秒后出现 `client_disconnected(ConnectionClosed)`；此后
   对应 PICO 窗口仍保留最后一帧，继续收到多次 pointer `input_event`，但没有新的 guest
   内容帧，用户目视为“窗口能看见但完全不能点击”。关闭该窗口后进程退出；再次启动进入
   LibreOffice `Document Recovery`，按钮点击可用，恢复流程创建/替换多个 toplevel 后
   正常退出。使用 `--norestore` 再启动才得到上述 PID 9189 空白 Calc。该事实暴露了
   Wayland client 断连后已呈现 toplevel 未及时从 PICO topology 回收的问题；它与后来
   PID 9189 连接仍在却停止内容更新的填充柄故障是两个不同问题。

6. **冻结后整机重启的边界**（2026-08-23）。用户报告 Calc 已无法点击，随后系统卡住并
   重启，所有窗口关闭。重启后读取到：`ro.boot.bootreason` / `sys.boot.reason` 均为
   `shutdown,quicksettings`，DropBox 有 17:20:54 的正常 `SYSTEM_RESTART`，没有新增
   `system_server_crash`、watchdog 或 native tombstone；因此现有证据只支持通过快捷设置
   触发的有序重启，**不支持 LibreOffice/SpatialStudio 导致内核 panic 或系统 watchdog
   自动重启**。重启后 app data、rootfs `20260815`、Linux home 和两份 JSONL 日志仍在，
   运行中的 SpatialStudio/PRoot/LibreOffice session 按预期消失。重启后一次热状态采样
   显示 skin 约 49.4°C、status 3，RAM 仍有约 5.5 GiB free；该采样发生在重启后，不能
   倒推冻结前由过热或 OOM 导致，也不能据此排除热降频对整体卡顿的贡献。

7. **精确 pointer 诊断与最小 Gate**（2026-08-23）。为避免继续凭合并后的 PICO 原始
   事件猜测，在 Debug 日志中补齐三层证据：`LinuxContainerActivity` 记录 touch/generic
   路径、action/button state、event/down time、view/surface/buffer 坐标与 history；
   `CompositorHost` 记录单 seat 的 button owner 转移；Smithay 注入点记录 motion、button
   前后 `is_grabbed`、serial/time/坐标及每批 `frame`。日志不记录按键、IME、剪贴板正文，
   hover-only motion 不落盘，Release 的 INFO 门控也不会写入这些 DEBUG 事件。
   重启后覆盖安装 Debug 未清 app data，rootfs/home/历史日志均保留；显式恢复 app、PRoot
   和 compositor 后，使用 `guest-window-probe popup` 创建窗口
   `win-494392a2-bb64-4993-847b-b2875003126c`，定向注入 `(100,100)` motion/press、
   `(100,300)` motion/release。日志精确显示：press 时 grab `false→true`，拖动时仍为
   `true`，release 时 `true→false`，release 坐标为 `(100,300)`，三批均有
   `pointer_frame_detail`；seat owner 同时记录 272 press/release 对称转移，无 protocol
   error 或 client disconnect。Gate 后已关闭探针并停止 compositor/PRoot，supervisor
   回到 `STOPPED`。该 Gate 证明新诊断和合成注入链闭合；ADB 注入绕过 Activity，因此
   **尚未证明物理鼠标在真实 Calc 故障中每层都收到相同序列**，这正是下一次复现要回答
   的问题。

8. **真实物理鼠标复现已排除 Wayland 卡键与 LibreOffice 卡死**（2026-08-24）。用户在
   精确诊断版的新 Calc 中再次拖拽填充柄：Logitech 鼠标从 `(151,262)` 按下，约
   1.27 秒内连续产生完整 `ACTION_MOVE`，在 `(144,368)` 释放；Activity→单 seat→
   Smithay 三层时序均闭合，button owner 只释放一次，Smithay grab 明确
   `false→true→false`，release 后也发出了 `pointer frame`。这同时否定“PICO 合并掉
   中间 motion”“release 仍卡住”和“最终坐标晚于 release”三个候选。

   现场 `soffice.bin` PID 28227 为睡眠态、9 线程、主线程在正常 `ppoll`，约
   276 MiB RSS、0% CPU，仍无 crash/ANR/protocol disconnect。通过 Debug 接口向同一
   Wayland 窗口直接注入一次点击后，readback hash 从 `16191604470143707000` 变为
   `5104364431161606000`，并立即产生新帧；因此 LibreOffice/GTK 与 compositor 输入、
   绘制链仍然存活。物理拖拽后最后一个应用事件是 0.5 秒后的 `HOVER_EXIT`，此后用户
   的实体点击没有进入任一 SpatialStudio Activity。同期 Android/PICO 状态把系统焦点
   保持在 PICO Connect 的 `RemoteDisplayActivity`，Calc 与终端只为 `Visible`，不是
   `Focused`。当前最窄结论是 **PICO Shared Space 的焦点/命中投递在窗口外层中断**，
   不是 Calc 进程卡死，也不是项目 Wayland seat 没有释放。PICO Connect 同时承担外部
   显示/控制，本轮未擅自关闭该系统应用；官方资料也未给出可由普通应用强制夺取其它
   应用空间焦点的受支持接口，因此不加入每次拖拽后抢焦点的猜测性行为。

9. **guest-init 长驻子进程导致单核忙循环**（2026-08-24）。同一现场还发现
   `guest-init` PID 28116 长期约 90% CPU。根因是子进程成功 `execve` 后，带
   `CLOEXEC` 的 exec-status pipe 写端关闭；Linux `poll(2)` 可只返回 `POLLHUP`，旧循环
   却只处理 `POLLIN`，于是永远保留 level-ready fd 并占满一个核心。修复把
   `POLLHUP/POLLERR/POLLNVAL` 均视为终态，读取 EOF/失败字节后关闭并移除 fd；新增纯
   Rust 回归锁定 HUP-only 路径。该问题会放大发热、换页和多应用压力，但没有证据把它
   写成 PICO 焦点丢失的充分根因。

10. **普通点击失效与 PICO 容器恢复边界**（2026-08-24）。用户在不再拖拽填充柄、只做
    普通点击时再次复现无响应；现场 Calc 仍为睡眠态且 guest-init 0.0% CPU，但 Android
    `mCurrentFocus/mFocusedApp` 均为 PICO Connect `RemoteDisplayActivity`。重启
    SpatialStudio/session/Calc 后，新窗口
    `win-1273486f-0c09-433c-bff2-e896303ea582` 立即成为 PICO `Focused` 与 Android
    `mCurrentFocus`。此时调用 SDK 6.0.0 公开的 tagged-container
    `restoreWindowContainer(name, tag)` 返回 `false`，说明已经可见/聚焦的窗口不属于
    restore 目标；不得把该 API 循环调用成抢焦点策略。随后使用 Android 全局输入分发
    `input tap 500 500`，Activity 收到 deviceId -1/source 0x1002 的完整
    `ACTION_DOWN→ACTION_UP`，seat 与 Smithay grab 对称释放，readback hash 从
    `13213130436009646980` 变为 `16099259610457892649`。这证明窗口处于系统焦点时，
    Android dispatch→Wayland→Calc 重绘全链可用；用户随后也确认实体鼠标普通点击生效。

    用户再次真实拖动后故障复现。Logitech 鼠标的连续 `ACTION_MOVE`、最终
    `ACTION_BUTTON_RELEASE→ACTION_UP`、seat owner release、Smithay grab
    `true→false` 和 frame 边界仍全部闭合；Calc/PRoot/guest-init 继续存活且无忙循环。
    PICO visibility 在拖动后短暂隐藏再恢复，但容器只回到 `Visible`，Android 系统焦点
    转至 PICO Connect。只在这个 visible-but-unfocused 现场调用一次
    `restoreWindowContainer(name, tag)`，仍返回 `false`；随后用 Android 调试命令将 Calc
    task 319 前置到既有 root task 318，也没有改变 `mCurrentFocus/mFocusedApp`。因此 SDK
    restore 只覆盖已最小化容器，普通任务前置也不能恢复 Shared Space 命中；两种动作均
    已达到停止线，不再重复。下一项最小 A/B 是临时停止承担当前系统焦点的 PICO Connect，
    但这会中断用户的远程显示/控制，执行前必须获得明确授权。

11. **关闭 PICO Connect 后的拖动 A/B**（2026-08-24）。用户明确关闭 PICO Connect 并
    授权继续操作；其两个 `RemoteDisplayActivity` task 随即从 Android task 列表消失，
    系统焦点先落到 PICO Dock。对旧 Calc task 319 注入点击后，Android 焦点可以重新回到
    `LinuxContainerActivity`，Activity→seat→Smithay 的按下/松开仍闭合，但两个不同位置
    的点击与一次方向键均没有改变旧窗口 readback hash。由此修正上一项的边界：外层焦点
    丢失会阻断后续输入，但把焦点还给已经经历故障的 Calc **不足以恢复该 client 的内部
    交互状态**。

    随后停止并重启 PRoot/compositor，旧未保存测试表格按授权丢弃；rootfs/home 未重装。
    使用全新 LibreOffice profile `lo-no-picoconnect-20260824`、普通 uid 1000、既有私有
    Glycin 兼容 PATH 和完整 Wayland/GPU 环境启动 Calc。关闭首次启动的欢迎对话框后，新
    Calc `win-2ebd20fb-8c70-49ca-9eb4-2adcbef691f7` 成为 Android/PICO `Focused`。两次不同
    单元格点击使 readback 依次从 `13607031228157416288` 变为
    `14824206968967370940`、`17877573143029707917`。Android `input mouse swipe` 长拖动
    后仍保持焦点，拖后 hash 为 `8595484310108029206`，再点击变为
    `11383300640780307692`。

    最后自动复现原步骤：输入 `1`、`2`，选中两格，并从此前真实鼠标起点 `(152,261)`
    向下拖至 `(152,350)`；release 后 grab `true→false`，hash 为
    `14670730441381617471`，再点击其它单元格变为 `7004347416768605257`，Calc PID 21609
    与 guest-init PID 21341 均继续存活。该 A/B 证明 **关闭 PICO Connect + 全新
    session/profile 时，Android 模拟 mouse 源的同路径不会冻结**；ADB mouse 的 device
    与真实 Logitech 不同，仍需用户在当前保留窗口上做一次实体鼠标复测，不能提前写成
    物理鼠标问题已解决，也不能仅凭组合 A/B 区分 PICO Connect、旧 session 或旧 profile
    哪一项是必要条件。

12. **真实手柄复现与 DnD/越界释放分流**（2026-08-24）。用户在 PICO Connect 已关闭
    的状态下，改用 PICO 手柄仍复现相同“窗口不再响应”，因此 Connect 已被排除为必要
    条件。该手柄在 Android 中为 `pvr-virtual-input-0`、deviceId 9、source `0x1002`；
    代表性长拖动包含 1 个 `ACTION_DOWN`、219 个 `ACTION_MOVE` 和 1 个
    `ACTION_UP`，每个 MOVE 的 `historySize=1`，项目触摸路径没有重放 history。native
    侧对应 220 个 motion、一次 press/release，Smithay grab 最终 `true→false`；
    Calc PID 的 user/system tick 在 3 秒内不变，进程为 sleeping。故再次排除丢 release、
    Android history 双重回放和 CPU 忙循环。随后对同一旧 Calc 直接注入 Wayland 点击，
    readback hash 仍为 `15155175405968685479`，说明这次旧 client 的内部交互状态确实已
    停止响应；外层重新获焦不足以恢复。用户之后才重新开启 PICO Connect，不能用后续
    task/focus 快照倒推它造成了这次故障。

    为判断填充柄是否误入 Wayland data-device drag，给
    `ClientDndGrabHandler::started/dropped` 增加无内容的 INFO 诊断。Linux 全量 Debug
    构建 451 tasks、全部 Rust/JVM 单测、27/27 JNI、AArch64/16K/APK Gate 通过；Debug
    APK 覆盖安装成功，rootfs `20260815` 与 Linux home 保留。重启 PRoot/Smithay 后以
    新 profile 启动 Calc PID 28722、窗口
    `win-df135aed-cb8e-4478-a855-65c048d01ba7`。用户在已重新开启 PICO Connect 的状态下
    再次报告卡住：末次实体轨迹由 `(417,690)` 越过窗口左边界到原始 `(-92,784)`，guest
    坐标按既有边界规则钳制为 `(0,784)`；`ACTION_BUTTON_RELEASE→ACTION_UP` 与 native
    grab `true→false` 仍闭合。整个现场没有 `dnd_started` 或 `dnd_dropped`，因此填充柄
    并未调用 Wayland data-device DnD，空 DnD handler 不是本次原因。

    本次 Calc 仍为 sleeping，3 秒 CPU tick 固定为 user 154/system 57。释放后容器先从
    `Focused` 降为 `Visible`，约 5 秒后为 `Hidden`，Android 全局焦点在 PICO Connect
    `RemoteDisplayActivity`。不经过 Android/PICO 命中层，向同一 Wayland 窗口直接注入
    普通点击，readback hash 从 `5840040442186939704` 变为
    `5217610053010053678` 并立即出帧，证明 **这一次** Calc 内部仍存活，故障位于 PICO
    容器 visibility/实体命中层。对已 Hidden 的 tagged container 单次调用公开 restore
    API 仍返回 `false`，应用无法借此恢复焦点。综上，“卡死”至少包含两种不同状态：
    Connect-off 旧 client 内部不响应，以及 Connect-on 越界释放后外层 Hidden/命中丢失；
    目前证据禁止把二者合并为 PICO Connect、LibreOffice DnD 或 Wayland release 单一根因。

    现场固化后按既有测试授权结束旧 Calc PID 28722（exit 137，丢弃本轮未保存测试表格），
    rootfs/home 保留；同 profile 以 `--norestore` 启动新 Calc PID 30744。主窗口
    `win-35c4f353-24bf-4967-9470-af4f49c77015` 与“每日贴士”dialog 均已映射，但 PICO
    Connect 持有全局焦点时两者仍被报告为 Hidden。对 dialog 的两个猜测性关闭坐标无效后
    停止继续盲点；该状态交给用户在 Shared Space 目视选择窗口并关闭贴士，不写成恢复成功。

13. **Smithay popup-grab 协议缺口与候选修复**（2026-08-24）。问题限定为：为什么在
    PICO Connect 关闭、release/grab 已闭合后，旧 Calc 仍会进入不处理直接点击的内部
    状态；成功证据是相同填充柄步骤结束后 popup grab 收敛且普通点击继续改变 readback，
    停止线是 popup 诊断证明 Calc 从未请求 grab，或修复版真实复测仍失败。PICO SDK 6.0.0
    本地 API 的公开 WindowContainer 操作只有 open/close/minimize/restore/resize，没有
    request-focus；官方 [WindowContainer API](https://developer.picoxr.com/spatial-api/0.11.7/spatialui/foundation/com.pico.spatial.ui.foundation.dsl/-window-container.html)
    也没有焦点控制。Android 官方 pointer capture 只保证 focused view 的 mouse 事件，改为
    relative 坐标，且失焦即被系统收回；其它 source 不受影响，不能覆盖 PICO 手柄曾报告的
    touchscreen source `0x1002`。见
    [Android pointer capture](https://developer.android.com/develop/ui/views/touch-and-input/gestures/movement)。

    对照锁定的 Smithay 0.7 `upstream/smithay/anvil/src/shell/xdg.rs` 后发现确定实现缺口：
    项目的 `XdgShellHandler::grab` 调用 `PopupManager::grab_popup` 后只把返回的
    `PopupGrab` 保存到字段，没有像上游一样向 seat 安装 `PopupKeyboardGrab` 和
    `PopupPointerGrab`；项目也从未调用 Smithay 明确要求周期执行的
    `PopupManager::cleanup()`。因此 client 自行销毁 popup 时，dead popup 仍可留在 active
    grab stack，seat grab 无法在下一次输入正确收敛。LibreOffice 填充柄失败现场恰好在
    release 后立即出现两个 `popup_surface_destroyed`，该缺口与现象直接相关，但历史日志
    没有 grab-start 事件，仍不能倒推为已证明唯一根因。

    修复按上游实现安装 keyboard/pointer popup grab，拒绝不匹配的既有 grab；16ms timer
    与 popup destroy 都调用 cleanup，并记录 `popup_grab_started/ended`。Linux 全量 Debug
    构建 451 tasks、全部 Rust/JVM 单测、27/27 JNI、AArch64/16K/APK Gate 通过；覆盖安装
    到 `PB331XPGL6150039G`，rootfs `20260815` 与 Linux home 保留。真机
    `guest-window-probe popup` 得到 `popup_grab_started(serial=14)`，外点产生
    `popup_dismissed(reason=outside_press)`，最终 button grab 回到 false，无协议错误。
    随后启动 Calc PID 2395、窗口
    `win-9c13c886-3cc8-43eb-b233-9657b551ed22`；真实填充柄→普通点击复测仍待用户执行，
    在该结果前只称候选修复。外层 Hidden/跨应用焦点因 SDK 无公开恢复能力，仍是独立未解项。

14. **真实填充复测否定 popup/GTK grab，并定位 click-to-focus 顺序缺口**
    （2026-08-24）。用户在上述 popup 修复版中再次复现。该次真实填充柄从 press 到 release
    的 Smithay button grab 仍为 `false→true→false`，release 后两个 helper surface 在
    16 ms 内销毁，但整个生命周期没有 `popup_grab_started/ended`；因此这些 surface 不是
    `XdgShellHandler::grab` 管理的 popup。随后用独立 profile 和
    `SAL_NO_MOUSEGRABS=1` 启动 Calc PID 21293、窗口
    `win-2192e2d8-a078-414c-94f8-b1186a4277e7`，用户仍报告相同失去响应，故禁用 GTK
    mouse grab 也不是充分修复。popup-grab 补全仍是协议正确性所需，但不得再称本故障的
    候选根因。

    在该 `SAL_NO_MOUSEGRABS` 现场，填充 release serial 384 完整到达；用户之后的实体普通
    press serial 408 已进入 native，但 `seat_focus(focused=true)` 由 PICO container focus
    回调在约 10 ms 后才到。旧实现先调用 `pointer.button`，再异步等待 Android/PICO 回调
    恢复 keyboard focus，GTK 可将首击只消费为窗口激活。对同一实例直接注入第二次
    Wayland 点击后，readback hash 从 `11260728454988825000` 变为
    `17579877828001196000` 并立即出帧，证明这一次 Calc client 没有内部锁死；其恢复边界
    与第 12 项中 Connect-off、直接点击也不响应的旧 client 不同，两者继续分开记录。

    对照 Smithay 0.7 `anvil/src/input_handler.rs` 与 `smallvil/src/input.rs`，上游都在无
    pointer/keyboard 协议 grab 的 press 上先设置 keyboard focus，再投递 pointer button。
    项目据此增加同步 click-to-focus：仅无 grab 的 press 调用 `ensure_keyboard_focus`，
    release 以及 popup 等协议 grab 均不抢焦点。Linux 全量 Debug 构建 451 tasks、全部
    构建管线 JVM/Rust 测试、27/27 JNI、AArch64/16K/APK Gate 通过；单独的 host
    `cargo test -p wayland-core` 因现有 `ndk-sys` 只支持 Android target 而不能在 x86_64
    host 执行，未冒充该定向单测已运行。Debug APK 覆盖安装到
    `PB331XPGL6150039G`，未卸载应用，rootfs `20260815`、Linux home、LibreOffice 与
    演示文件保留。

    新 Calc PID 24150、窗口 `win-cf810563-6fa0-4a0e-ad9b-966d8b002979` 已以
    1920×1080 映射。定向 Gate 先把它设为 Visible/unfocused，再在 `(500,500)` 注入普通
    press：同一 native tick 中先记录 `seat_focus=true`，之后才记录
    `pointer_button_detail(pressed=true, serial=15)`，随后 Calc 连续提交新帧；测试 pin 已
    解除。该 Gate 已证明修复后的协议顺序，**尚未证明真实填充柄后的用户体验已恢复**；
    新窗口保留给用户目视复测，结果返回前不关闭本项。

15. **frame callback 覆盖是 Calc 填充柄卡死的最终根因**（2026-08-24）。用户在第 14 项
    click-to-focus 修复版上仍复现，证明该修复也不是充分条件。最新现场窗口
    `win-456c28d2-ab81-47e6-a9ee-dc477cbff2a6` 的填充 drag 为 press serial 386、release
    serial 423，grab `false→true→false`；两个 helper surface 在 release 后 10 ms 销毁。
    随后窗口重新获得 Focused，实体普通 click serial 529/532 仍完整到达，但 client 没有
    新 commit/frame。进一步保持坐标不变的多次 readback 发现空操作 hash 也会变化，因此
    纠正此前把单次 hash 变化直接解释为 client 恢复的推断；是否有新 surface commit/frame
    才是本项的主判据。

    代码审计发现 `pending_callbacks` 以 `WindowId` 为键，每个窗口只有一个 pacing batch，
    但 hidden 与普通 commit 两条路径都直接调用 `HashMap::insert`。主 surface、popup、
    subsurface/helper surface 在同一 16/32 ms pacing 周期内各自提交 frame callback 时，
    后一批会 drop 前一批而不发送 `wl_callback.done`。GTK/VCL 的 frame-driven 更新随后永久
    等待，恰好解释“普通单元格拖动正常、填充柄的多 surface 生命周期稳定复现”。修复保留
    第一批的到期时间，并把后续 callback 追加到同一 batch，由既有 timer 全部发送 done；
    不改 input、grab、popup、visibility、渲染或 LibreOffice 配置。

    诊断版完成 Linux 全量 Debug 451-task Gate 并覆盖安装，rootfs `20260815`、Linux home
    和 LibreOffice 保留；popup 最小探针无回归。全新 Calc PID 2991、窗口
    `win-26f04a02-41df-4094-8489-946c596204fc` 的真实填充柄操作实际记录多次
    `frame_callbacks_merged(added=1,total=2)`，release 后继续连续 `frame_presented`，后续
    普通点击也持续响应。用户目视确认“这次终于完美解决”。该结果同时满足触发条件、内部
    机制和最终体验三层证据，Calc 填充柄故障在 Debug 上关闭。

    为保持产品代码最简，固化证据后删除了仅用于本轮定位的 merge 计数日志、通用测试
    helper 和计数字段；最终产品差异只有一个集中 callback 入队方法、两个原写入点改为调用
    该方法，以及模块不变量说明。瘦身后的同一行为再次通过完整 Linux 构建；长期办公 soak
    和 Release 目视仍按原分工未证明，不把一次操作成功扩大为 LibreOffice 全功能长期稳定。

### 已验证

- 使用 LibreOffice 官方 UNO/Python 接口做真实“载入→编辑→另存→重新载入”往返：
  Writer 在官方 DOCX 末尾追加中文段落，保存 ODT/DOCX 后标记仍在、页数 7；Calc
  写入中文标题、数值和 `SUM(B2:B3)`，保存 ODS/XLSX 后公式结果为 42、工作表 2；
  Impress 新增含中文标题/项目符号的第 2 页，保存 ODP/PPTX 后页数和文本均保留。
  生成文件与 `roundtrip-result.json` 留在
  `/home/spatialdesktop/LibreOffice-Demos/generated/`，可供用户继续修改。
- Writer、Impress、Calc 在同一 LibreOffice 进程中各映射为独立 1920×1080
  `xdg_toplevel` / PICO Planar Window。三窗均有 `toplevel_mapped`、持续
  `frame_presented` 和不同的最终 readback hash：Writer
  `1452595128209316726`、Impress `10121976921168856411`、Calc
  `3783231262068969399`；最新 500 行 native 日志无 ERROR/FATAL。
- GTK 界面以 `wl_shm` 进入 compositor 的 L0 路径；宿主仍由 Android vendor GPU
  合成到 PICO Surface。首帧约 32--41 ms，稳定帧多数 0--3 ms。三窗连续驻留 2 分钟
  时 LibreOffice RSS 约 524 MiB（中文重启后约 529 MiB），Glycin 两个 loader 合计
  约 22 MiB，进程/窗口/错误数没有变化；静态画面按 damage 停止无意义提交。
- 向 Calc 窗口定向注入滚动后收到 `input_event`，readback hash 从
  `8442075290022503137` 变为 `15687200706929387239`，证明 Wayland 输入到界面更新
  的链路生效。测试用 stay-awake 从原值 0 临时开启，结束后已恢复为 0。
- pointer owner 修复版 Debug 已覆盖安装且保留 app data/rootfs/home；全量 Linux
  Debug Gate 451 tasks、全部 Rust/JVM 单测、27/27 JNI、AArch64/16K 与 APK 资产门
  通过。测试用 Calc 重新映射为 1920×1080，readback hash
  `17925021976497318165`；当前留给用户复测。该轮未执行完整 Phase 5 smoke，
  已用上段定向 Debug Gate 替代，
  不能写成完整 Phase 5 smoke 通过。
- 用户复现后采集到的 Android/PICO 事件证明鼠标 release 已到本应用，但 PICO 将长拖拽
  中间 motion 合并到几乎只剩一次；release 所带终点必须在 Wayland button 前显式同步。
  第二轮坐标顺序修复版 Debug 已按上文重新完成 451-task Gate、覆盖安装并启动 Calc，
  随后的用户复测仍失败，因此本项只证明修复部署和协议顺序，不证明 Calc 可用。
- 精确 pointer 诊断版完成定向 JVM 单测和全量 Linux Debug 构建：451 tasks、全部
  Rust/JVM 单测、27/27 JNI、AArch64/16K/APK Gate 均通过；Debug APK 覆盖安装保留
  rootfs/home。popup 最小 Gate 的 owner、grab、终点坐标和 frame 边界全部闭合，测试
  session 已停止。本轮没有重新启动 LibreOffice。
- 2026-08-24 的真实鼠标复现补齐 Activity、seat 和 Smithay 三层证据；向同一 Calc
  直接注入点击能立刻改变 readback 并出新帧，证明所谓“窗口卡死”发生在 PICO/Android
  物理命中投递层，而不是 LibreOffice、Wayland grab 或 renderer。
- 真实 PICO 手柄在 PICO Connect 关闭时也能复现，且 219 个 MOVE 后的 release/grab
  完整闭合，证明 Connect 不是必要条件。DnD 诊断版在 Connect-on 新现场确认填充柄没有
  发起 Wayland data-device drag；该次直接 Wayland 点击仍能改变 readback，定位为 PICO
  visibility/命中丢失。两次现场恢复边界不同，已分别记录，不冒充单一根因。
- guest-init HUP 修复完成 `cargo +1.88.0 fmt --all -- --check`、14/14 定向 Rust 单测及
  Linux 全量 Debug 构建（451 tasks、全部 JVM/Rust/JNI/arm64/16K/APK Gate）。Debug
  APK 已覆盖安装到 `PB331XPGL6150039G` 并启动，保留 rootfs `20260815`、Linux home、
  LibreOffice 配置和演示文件。真机启动 `sleep 30` 长驻 guest 后，guest-init 两次相隔
  3 秒的 `/proc/<pid>/stat` 用户/内核 CPU tick 均为 0，两个 `top` 快照均为 0.0%；
  测试后 session 已停止并回到 `STOPPED`。
- 随后重新启动 session/compositor，并通过既有 LibreOffice 专用 Glycin 兼容 PATH 启动
  新 Calc PID 3473；`win-5440ad7e-997b-4f8b-9106-eadcc9d40722` 以 1920×1080 映射，
  标题为 `Untitled 1 — LibreOffice Calc`。定向点击使 readback hash 从
  `10773309180610759409` 变为 `6557544557659971477`，证明交给用户前窗口仍能处理输入
  并重绘。LibreOffice 驻留时 guest-init 再次相隔 3 秒采样，CPU tick 不变且两次
  `ps` 均为 0.0%；当前 session 和该 Calc 窗口按用户测试需要保留运行。
- 点击-only 再现后的 Debug 诊断版完成 `:diagnostics:test`、
  `:spatial-window-host:testDebugUnitTest` 与 `:app:assembleDebug`（204 tasks），覆盖安装
  保留 rootfs/home；Android 全局 tap 的真实 Activity dispatch 与 readback 变化 Gate
  通过。当前 Calc 保留运行并处于系统焦点，实体鼠标结果仍由用户确认。

### 未证明 / 产品判断

- 以上证明 LibreOffice 26.2.5 的核心 Writer/Impress/Calc 格式引擎、中文文本、
  基础公式、三空间窗口渲染和滚动可用，足以进入用户体验测试；**尚不足以宣称长期
  稳定或 Office OOXML 像素级兼容**。2 分钟驻留不是 soak，官方 QA 小文件也不覆盖
  大型 PPT 动画、嵌入音视频、复杂字体/宏、打印、协作或崩溃恢复。
- 头显目视清晰度、控制器精确点选、Android IME 中文候选/退格、硬件键盘快捷键、
  菜单/对话框、文件选择器、Writer 样式/表格、Impress 放映与对象拖拽仍交给用户
  本轮手测。自动 UNO 编辑不能替代这些交互证据。
- Calc 填充柄已经补齐真实鼠标与真实 PICO 手柄的 Activity→seat→Smithay 完整序列；
  release、DnD、popup、GTK mouse grab、PICO Connect 必要性和 click-to-focus 均已逐项
  分流。最终由 frame callback batch 覆盖解释 client 等待，并在真实触发中观察到合并、
  release 后继续出帧和用户目视通过，故该特定故障已关闭。PICO Connect 持有系统焦点时
  造成的独立 Hidden/外层命中问题仍受 SDK 无 request-focus API 限制，不与本项混写。
- client 断连后已呈现的 PICO 幽灵窗口仍未修；正常 client disconnect 必须定向验证所有
  toplevel、Surface 与容器最终回收。
- 17:20 的重启已证明是 `shutdown,quicksettings` 有序路径，但“用户为何需要重启”的整机
  无响应体感仍未解释；没有证据把它升级为 kernel/system_server crash。
- 设备上的 LibreOffice 包、启动包装器、Glycin shim 与演示文件尚未进入 APK
  guest-base/应用中心；重装 rootfs 会丢失。正式集成前必须决定受支持的 Glycin
  方案（升级到带显式 opt-out 的版本、构建可信内置 loader，或其它受审隔离方式），
  不能把通用无沙箱 bwrap 替代物打进产品。

## 未证明 / 未解决

- 性能基线套件 1.0.4 的 routing-only 容器入口与 `system-info` 无可读 sysfs 修复仅完成
  本地 AArch64 QEMU/PRoot smoke；本轮 `adb devices` 为空，**尚未部署到 Debug 真机**，
  既有真机数值仍只属于套件 1.0.3。设备恢复后从 WSL 执行：

  ```bash
  ./scripts/build-linux.sh --skip-bootstrap
  ./scripts/install-linux.sh --configuration Debug --allow-data-reset
  ./scripts/smoke-device-linux.sh --allow-data-reset
  ```

  然后在应用 Linux 运行时页点“部署性能基线”，在头显终端执行
  `cd /home/spatialdesktop/spatial-benchmarks && su -c './install.sh'`，返回普通用户后跑
  `BENCH_PROFILE=smoke ./run.sh all`。该轮还要确认 VERSION=1.0.4、13 个目标、
  `system-info` 在无可读 thermal/cpufreq sysfs 时仍为 OK，以及图形窗口真实出图。

- 性能基线 `standard` 三样本、`soak` 热稳态、与其它 PICO 高质量窗口共存及跨机器对比
  尚未运行；图形窗口的头显目视正确性仍交给用户。新版 hardlink copy mode 修复的全新
  rootfs 强制重装未跑，见上文失败链。

- 2026-08-20 Debug 已完成全量构建并覆盖安装（保留 app data）；438 个 Gradle
  tasks、全部 JVM/Rust 单测、27/27 JNI、AArch64/16K 门通过。按用户当轮要求
  **未跑 smoke**。设备受管 Chromium/mpv 配置已通过一次 Debug session 启动迁移。

- 2026-08-20 本轮候选修复主机验证：`:spatial-window-host`、`:rootfs-manager`、
  `:app-catalog` 定向单测通过；完整 Debug 构建 438 tasks 通过，全部 JVM/Rust
  单测、27/27 JNI、AArch64/16K Gate 均绿。`app-debug.apk` 已覆盖安装并启动主
  Activity，保留 app data。按用户要求**未跑 smoke、未自动启动 Linux session**；
  managed Chromium HOME flags 会在用户下一次启动终端/应用 session 时迁移。

- 2026-08-20 第三轮（PICO offset 轴 + MPV 行/列哈希）：
  `:spatial-window-host:testDebugUnitTest` 定向通过；完整 Debug 构建再次 438 tasks
  通过，所有可运行 JVM/Rust 单测、27/27 JNI、AArch64/16K Gate 均绿，
  host-renderer 新诊断代码已交叉编译到 Android arm64。Debug APK 已覆盖安装到
  `PB331XPGL6150029G` 并启动主 Activity；保留 app data，**未跑 smoke**。

- 2026-08-20 第四轮（MPV output enter/leave）：完整 Debug 构建 438 tasks 通过，
  所有可运行 JVM/Rust 单测、27/27 JNI、AArch64/16K Gate 均绿。Debug APK 已覆盖
  安装到 `PB331XPGL6150029G` 并启动主 Activity，保留 app data；按用户要求
  **未跑 smoke、未自动启动 Linux session/MPV**。用户随后复测证明竖线完全
  无改善且更卡，该候选已撤回。

- 2026-08-20 第五轮（MPV 单进程 Mesa software WSI）：`:rootfs-manager`
  定向单测先行通过；完整 Debug 构建 438 tasks 通过，所有可运行
  JVM/Rust 单测、27/27 JNI、AArch64/16K Gate 均绿。Debug APK 已覆盖
  安装到 `PB331XPGL6150029G` 并启动主 Activity，保留 app data。按用户要求
  **未跑 smoke、未自动启动 Linux session/MPV**；竖线是否消失及额外拷贝后的
  帧率仍待用户目视。

- Debug 真机：rootfs extract 后 `/usr/bin/foot`、`/usr/local/bin/yay` 存在。
  APK 使用 Linux 构建；真机自动化从 WSL 调用设备脚本：

  ```bash
  ./scripts/build-linux.sh --skip-bootstrap
  ./scripts/install-linux.sh --configuration Debug --allow-data-reset
  ./scripts/smoke-device-linux.sh --allow-data-reset
  ```

- Shared Space 已把系统 IME composing text 送入 `LinuxInputConnection`
  （闪退堆栈证明）；JNI 修复后的 preedit/commit/delete、中文候选/英文/退格/
  密码框仍待验证（无正文日志）。
- 文本剪贴板双向、origin 防循环、Android 16 无焦点不读。
- Pulse → AudioTrack 与其它 PICO 窗口/系统音共存、延迟。
- 精选 catalog 真实 GTK/Qt 安装闭环（需设备网络 + PackageService commit）。
- 连续多个 foot 独立空间窗口（头显目视）。
- **Release**：未跑。Linux Release 总 Gate 尚未闭合；正式 keystore、换装和头显
  目视仍由用户执行。换装会 `INSTALL_FAILED_*`，需卸载重装（清 app 数据，
  rootfs 要再装）。Release Linux 入口完成前不得把 Debug 构建当 Release 证据。

  用户从 WSL 构建、换装并执行静态断言：

  ```bash
  test -f SpatialStudio/keystore/keystore.properties
  ./scripts/bootstrap-linux.sh
  source scripts/lib/linux-common.sh
  write_local_properties
  (cd SpatialStudio && GRADLE_USER_HOME=../tools/gradle-home \
    ./gradlew clean assembleRelease test testDebugUnitTest checkModuleBoundaries)
  ./scripts/install-linux.sh --configuration Release --allow-data-reset
  ./scripts/smoke-device-linux.sh --configuration Release --allow-data-reset
  ```

  现有 smoke 的 Release 分支只断言 dumpsys：无 Runtime/Dev probe receiver、无
  Debug-only `BackgroundVideoBenchmarkService`、非 DEBUGGABLE。头显目视：主窗四视图、
  终端可反复开、IME/剪贴板/通用 Linux 音频；
  在 Linux home 放入受支持的 HEVC/AVC MP4，应用中心“视频播放器”刷新后点“硬解播放”，
  核对无竖线/花屏、清晰度、声音、声画同步、暂停、30 秒跳转、音量、恢复与关闭。
  现有 Release 静态 smoke 不会自动播放视频，也不会覆盖这些目视断言。

## WSL/Linux 设备脚本迁移验证（2026-08-28）

### 失败现象与排查

- 首轮综合 smoke 在 JSONL 轮询中触发 Python 局部变量赋值顺序错误，尚未进入产品
  断言；已改为显式 poll 函数。
- 修复后首轮设备报告耗时 359.3 秒。rootfs/overlay、Vulkan 启动、方向、multi、
  popup configure、subsurface 和 stubborn close 均可执行，但脚本以“最新窗口”取 ID，
  测试期间同时出现的 foot 窗口被误当成 GPU probe，产生 L0/hash 假失败；同时无条件
  `GPU_PROVISION` 导致已有 marker 的设备再次运行 pacman。
- 改为按 `window_title=guest-vk-probe/guest-egl-probe` 精确关联、marker 存在即跳过
  provision、单 client 双窗口只发一次 close、popup 明确发送 release。第二轮 87.6 秒，
  除 EGL 没有传入历史 Gate 的固定颜色 `16,32,48` 外全部通过；EGL 实际正确渲染默认
  `64,80,96`，并非产品黑帧。固定颜色参数已经补回。
- 最后一轮按用户要求在完成前中止，不再反复弹出探针窗口；中止时精确关闭了遗留
  `guest-egl-probe`，随后 `pidof guest-vk-probe guest-egl-probe` 为空。

### 已验证

- WSL Linux adb 经 5037 传输识别 `PB331XPGL6150039G`，无需 PowerShell；Debug APK
  覆盖安装并启动，未发生签名数据重置。
- APK guest-base、targetSdk 36、arm64 ABI、Debug receiver、rootfs `20260815` READY、
  foot/yay overlay、无设备侧 `pacman -Syu` 均通过。
- 精确关联后的 Vulkan/Turnip L1 hash、EGL/Zink L1 路径、方向 hash/pixel、multi
  双窗口、popup configure/commit/外点关闭、subsurface z-order、正常关闭和 stubborn
  `client_disconnect→term_sent` 均通过；EGL 固定颜色修复后的最终完整矩阵未重跑。
- 后台视频 Linux 脚本的 `--validate-only` 输入 SHA/大小通过；`adb-linux.sh devices -l`
  返回目标设备。

### 未证明

- 按用户要求停止不必要的窗口测试后，没有再为单一 EGL 参数跑完整矩阵；不得把本轮
  写成新综合 smoke 全绿证据。综合 smoke 默认已改为只验证 APK/rootfs，不弹测试窗口；
  只有 compositor/window/GPU 变更才显式传 `--full`。
- 新 Python 产品播放器 Gate 只完成语法/参数入口检查，未重复下载大 HEVC 测试流、未
  重跑已经闭合的 60 秒产品 Gate。

## NOTE 测试用例初始化与真机传输（2026-08-28）

### 失败现象、排查与修复

- 旧 `NOTE.md` 直接引用 `linux/home/wizdomiot.mp4`，既没有说明该路径来自历史设备，
  也没有下载、复制或存在性检查；文件缺失时 Debug receiver 仍能收到广播，但播放器
  Activity 会因源文件无效而结束，用户侧表现为“没有反应”。
- 新管线把本地数据集固定为 gitignored 的 `test-cases/`，小文件由 Git 内确定性压缩包
  解出，大视频由清单固定 URL、大小和 SHA-256 后联网下载。`push-test-case-linux.sh`
  只接受该目录下的文件或子目录，通过临时 tar 保持相对层级写入 app-private Linux home，
  并同时给出 guest 绝对路径和播放器 `media_path`；NOTE 在广播前再用 `run-as test -f`
  拒绝不存在的文件。

### 已验证

- 设备仍为 Swan/B3110、PICO OS 6.1.0，fingerprint
  `Pico/swan/swan:16/BQ2A.260122.002-BP2A.250705.008/13:user/release-keys`；目标 Debug APK
  为 versionCode 1、targetSdk 36，`DevProbeReceiver` 和 `DEBUGGABLE` 均存在。
- 项目 Linux adb 与 Windows USB bridge 均通过 5037 识别
  `PB331XPGL6150039G device product:swan model:B3110`。固定 Git commit 下载的
  `big-buck-bunny-1080p60-30s.mp4` 为 14,423,025 bytes、SHA-256
  `badb5340b91a89f7b9910dc42f507bb2afdf857e054012c100d56ea3bde775a6`；单文件传输后设备
  `files/linux/home/SpatialStudioTestCases/videos/open-movie/` 中字节数一致。
- NOTE 的硬解广播实际创建 1920×1080 `MediaPlayerActivity` 并进入 `PLAYING`；30.022 秒
  播放完成。结构化指标依次为 538/1138/1739 帧、drop 0，最终 1801 帧、drop 0、
  playing 30219 ms；视频为 `video/avc` / `c2.qti.avc.decoder`，音频为
  `audio/mp4a-latm` / `c2.android.aac.decoder`。SurfaceFlinger 运行期采样约 59.68～
  60.35 fps。该结果证明初始化→路径推导→真机复制→播放器打开链路可执行，不替代既有
  HEVC 长稳/画面 reference Gate。

### 未证明

- 本轮没有新增 PixelCopy/reference 比对，也没有由用户确认头显中的主观清晰度、花屏、
  声音和声画同步；这些仍由既有产品播放器 Gate 与 Release 目视边界管理。
- `run-as` 传输入口只服务 Debug APK；Release 非 DEBUGGABLE，不能把 NOTE 的 Debug
  staging 命令当作 Release 文件导入方案。

### 清理与保留

- 设备 `/data/local/tmp` 临时 tar 已由传输脚本清理；14.4 MB 演示视频保留在 Linux home，
  便于继续按 NOTE 复测。播放器窗口在测试后保留，未卸载应用、未清 app data/rootfs/home。

## NOTE guest 应用启动入口修正（2026-08-28，本轮未操作真机）

### 失败现象、排查与修复

- 用户按旧 `NOTE.md` 两次执行 `am broadcast ... RuntimeProbeReceiver ... RUN_CMD`，shell
  均只打印 `Broadcast completed: result=0`，Calc 没有出现。代码复查确认 receiver 在
  `onReceive()` 返回后才异步执行 `bash -c`，广播结果既不携带 guest exit，也不证明
  `xdg_toplevel`/PICO 容器创建；项目的 `RuntimeProbeService` 注释和既有真机记录又已
  明确 manifest broadcast 可被 PICO OS 长期延迟。旧 Note 把“广播被接收”写成可执行
  的应用启动结果，判据错误。
- `NOTE.md` 的 mpv、LibreOffice 与 Chromium 全部改为项目已有的显式
  `RuntimeProbeService` `LAUNCH_ARGV`，不再拼接 `bash -c` 或重复声明 GUI env；
  `GuestAppLauncher` 负责 uid 1000、Wayland、PulseAudio 和 Zink/Turnip 环境。新增
  `launch-guest-app-linux.sh` 先建立 INFO logcat 监听，再以 `--esa argv` 发送结构化参数，
  只有监听建立后的新 `window_host container_opened` 才 exit 0；guest launch 4008 或
  30 秒无新容器均非零退出并把日志留在项目 `tmp/`。
- 真机 LibreOffice 包、Glycin shim 与 `/usr/local/bin/localc` 等兼容包装器从未进入 APK，
  这一事实已补回 Note。新启动脚本不伪装成安装器；设备 rootfs 被重装/清数据后，缺包或
  缺包装器必须明确失败，不能再次显示无效果的“成功”。

### 已验证 / 未证明

- **已验证（本地主机）**：两个脚本 `bash -n` 通过；无 SERIAL、歧义 argv 的拒绝路径
  通过；fake-adb 端到端测试确认含空格的文件参数被编码为同一 argv 元素、历史
  `container_opened` 不会误判、startservice 后的新事件才返回成功。测试临时文件已删除。
- **当时未证明（真机，现已由下节闭合）**：该轮遵照“不上真机测试”的用户边界，没有
  发送 ADB 命令；随后用户实际命中 exit 127，并在明确要求设备验证后完成了下节 v2
  部署与六应用出窗验证。

## 可选测试软件一次性供给（2026-08-28）

### 失败现象、排查与修复

- APK 初始 guest-base 只包含 foot/开发工具/基础运行时；rootfs manager 写入的 mpv wrapper
  和 Chromium flags 不会提供 `/usr/bin/mpv`、`/usr/bin/chromium`。Phase 6 预检安装的
  LibreOffice 包、`localc`/`loimpress`/`lowriter` wrapper 与 Glycin shim 也只存在于当时
  的持久 rootfs，清 app data/rootfs 后消失。因此“启动命令正确但完全没窗口”的当前直接
  原因是测试目标没有部署，不能归咎于 XLaunch 或把 Service 接收当作软件已安装。
- 新增 `scripts/provision-test-apps-linux.sh local|device`。它只在用户显式调用时执行完整
  签名 `pacman -Syu --needed`，固定安装 mpv、Chromium、LibreOffice/中文包、GTK/Glycin
  与办公字体，并部署测试专用兼容包装器；marker 只有在包查询、真实 ELF 与全部 wrapper
  后置条件通过后写入，重复调用完整时跳过网络事务。device 分支不启动 Activity、不发送
  broadcast，只用 Debug `RuntimeProbeService` 的结构化 root argv；Release 不包含该 Service。
- LibreOffice 仍绕过会读取 `/proc/version` 的 oosplash，并处理 `soffice.bin` 首次返回 81；
  Glycin bwrap shim 只接受 `/usr/lib/glycin-loaders/*` 与 `/usr/bin/true`。这会降低 loader
  namespace 隔离，因此明确属于测试环境，不进入 APK 默认产品资产。

### 已验证 / 未证明

- **已验证（本地 AArch64 QEMU/PRoot）**：v1 完整事务安装/升级 80 包，下载 301.95 MiB、
  安装体积 1228.21 MiB；mpv、Chromium、LibreOffice 真实二进制/version 和包装器核验
  通过，第二次入口返回 `already-ready`。v2 又安装 imv 5.0.1 及依赖（3.91 MiB 下载、
  13.74 MiB 安装）；headless Weston 下四者均实际请求
  `xdg_toplevel`；Chromium 所需 ProcessSingleton socket 通过本地 `TMPDIR=/dev/shm`
  PRoot 适配闭合。

### 设备 v2 失败、修复与实际出窗（2026-08-28）

- 用户直接执行 Note 的 `localc` 空白/文件命令均得到 guest exit 127。读取当前 Debug app
  私有目录确认 `.spatialstudio-test-apps` 不存在；上一轮只在项目
  `tmp/benchmark-emulator/rootfs` 安装，却错误地用“已安装”作笼统汇报，设备 rootfs 从未
  运行 provisioning。设备包数据库随后表明 LibreOffice/imv/GTK/Glycin 包仍在，但
  `/usr/local/bin/localc` 等测试包装器已丢失，mpv/Chromium 未安装。
- v2 固定包集加入 imv。B3110 `PB331XPGL6150039G` 的完整签名事务新增/升级 65 包，下载
  152.68 MiB、安装 583.51 MiB、净增 569.89 MiB；最终 marker 记录 mpv 0.41.0、imv
  5.0.1、Chromium 151.0.7922.137、LibreOffice 26.2.5.2、GTK3/Glycin 与三套办公字体。
  对应 `/usr/bin` ELF、`soffice.bin` 和 `localc`/`lowriter`/`loimpress` symlink 均实际存在。
- 首次 host 轮询又发现该设备的 `adb exec-out run-as cat <不存在文件>` 可能返回 0；旧判据
  把空输出误当结果并提前报 `status=missing`，但 guest pacman 仍在正常运行。修复要求结果
  非空且同时含 `status=`、`exit_code=` 才完成，并新增“首轮空结果、次轮 ready”fake-adb
  回归。真实设备第二次部署约 3 秒返回 `already-ready`，未重入 pacman。
- 使用 Note 固定样例逐一执行后，Calc（样例和用户原始空白命令）、Chromium、imv、mpv、
  Writer、Impress 均得到新的
  `window_host container_opened`；主窗口尺寸分别记录为约 1857×1069、945×1060、
  1280×720、1920×1080、1857×1069、1857×1069。测试文件的 device 路径和 host 文件
  一致，六个窗口保留给用户查看。本轮没有启动 `LaunchActivity`、没有 manifest broadcast，
  也没有反复打开资源库。

- **未证明**：自动证据证明 guest 进程与 PICO WindowContainer 创建，不代替用户头显内对
  页面内容、视频流畅度、图片颜色、文档排版的最终目视；本轮未运行 Release，也没有把测试
  专用 Glycin 降隔离 shim 产品化。

## 自由窗口尺寸与保持比例渲染（2026-08-28）

### 失败现象、排查路径与修复

- 旧链路在 Android/PICO 侧以 1920×1080 模板创建所有 Linux 容器，Surface 变化也没有
  形成完整的 `Surface → native render target → xdg_toplevel configure` 闭环。真实图片窗
  被拉到任意长宽比时，宿主只是缩放旧贴图，行为不同于桌面 compositor。
- 首轮改为首 buffer 自然尺寸后，真实 `imv` 默认 Turnip/L1 的 3840×2563 横图在
  1280×720 截图中只剩纵向色带；同一程序强制 Mesa software WSI/wl_shm 后画面正常。
  两条路径唯一关键差异收敛到 L1 `ImportMem` 的 y-inverted 标记：wl_shm importer 记
  false，旧 L1 记 true，Smithay GLES element matrix 因此把整面采样夹到第 0 行。
  改为 false 后默认 L1 截图与 wl_shm 基线逐字节相同。
- 横图从 1280×720 首次拉到 900×1500 时，Mesa 新 swapchain 使用 padded stride，旧
  `stride == width*4` Gate 拒绝 buffer 并使 client 断连。现在接受
  `stride >= width*4`，tight row 直接借用；padded row 在上传前逐行压紧，并以 512 MiB
  约束映射跨度。新增纯逻辑单测覆盖 padding 不进入像素上传。
- LibreOffice 固定对话框的 xdg min/max 描述 window geometry，首 buffer 还包含客户端
  阴影/边框。2026-08-28 的首轮实现曾用完整 buffer 视觉包络作为容器尺寸；后续黑边现场
  证明这会把 GTK 透明 CSD 阴影也变成 PICO 窗口内容。最终实现改为容器严格对应
  `xdg_surface.window_geometry`：渲染以 geometry 负偏移裁掉外扩阴影，输入坐标补回正偏移；
  某一轴低于 Swan Planar 640×360 下限时只扩容透明 Surface，client configure 仍保持其
  固定 geometry，不做非等比缩放。

### 已验证

- Debug APK 覆盖安装到 `PB331XPGL6150039G`，未卸载、未清 app data，rootfs/home 保留。
  本轮通过显式 debug Service 启动精确 Linux argv，**没有启动主 Activity，也没有打开或
  反复唤起设备资源库**。
- 三张真实图片分别为横图 3840×2563（SHA-256 `f5ea873c…2904`）、竖图
  3272×4628（`6bd19078…0a61`）和全景图 3840×368（`9ddcab80…f39`）。`imv` 对三者
  都自行选择 1280×720 初始 toplevel，不再由 host 固定为 1920×1080；截图中横图、竖图、
  全景图均保持来源比例并以黑边补足。修复后的横图 L1 1280×720 PNG SHA-256
  `cee330476847e9ae51f9cf514ac32de7fda4b098202dacbdb18b4753128108f8`，与 wl_shm
  基线 byte-for-byte 相同。
- 同一横图依次改为 900×1500 与 2200×700，Surface 与截图尺寸精确等于请求；前者增加
  上下黑边，后者增加左右黑边，山体/经幡没有非等比形变，client 没有再因 padded stride
  断连。最终 APK 又复跑 1280×720→900×1500，初始截图仍与上述 hash 完全一致。
- `guest-shm-client fixed` 声明 `min=max=1920×1080`；请求 900×1500 后没有 Surface/
  configure 变化，截图仍为 1920×1080。
- 真机安装 LibreOffice Fresh 26.2.5-3、GTK3 和中文包，打开 LibreOffice 官方 core
  commit `818a469f…` 的 `sc/qa/unit/data/xlsx/universal-content.xlsx`（SHA-256
  `2ea90a5a…a18`）。Calc 首个主窗由应用实际提交 1857×1069；改为 1000×1500 和
  2200×800 后，列宽、行高、字体和工具栏保持像素比例，只改变可见行列与布局，没有整张
  贴图拉伸。
- 同一 Calc 实际创建三类子窗：首次欢迎窗固定 757×519、Format Cells 初始
  1058×693（min 1006×641）和 Save As 初始 1283×1093（min 726×432）。欢迎窗在修复前
  会裁掉底部按钮，修复后完整显示；请求 1200×400 后仍为 757×519，前后 PNG SHA-256
  同为 `ab16e635…84dc`。Format Cells 的 600×400 越界请求被约束拒绝，1400×900 合法
  请求会真实重排控件；Save As 改到 800×1400 后文件列表与底部选项按可视区域重排，文字
  和控件没有缩放变形。新建 Calc 又得到独立 1857×1069 主窗与固定 640×360 每日贴士窗。
- 定向 JVM 测试和 Debug APK 构建通过（203 tasks、27/27 JNI export）。native Android
  cross compile 在前述 L1 两次修复后均通过；host 直接 `cargo test -p host-renderer`
  仍受既有 `ndk-sys` Android-only 限制，未伪装为 host 单测已执行。

### Calc CSD 黑边与启动后死窗口（2026-08-29）

#### 失败现象与排查路径

- 用户以 `./scripts/launch-guest-app-linux.sh /usr/local/bin/localc` 启动空白 Calc。头显截图中
  外部白色区域不属于窗口，从 PICO 窗口的黑色圆角区域开始仍包着一圈黑边；随后表格完全
  无法点击。受影响主窗 `win-8fac66ac…` 的首 buffer 为 1858×1070，直接 readback 左上像素
  为透明 `[0,0,0,0]`，而 `xdg_surface.window_geometry` 为 `(26,23) 1806×1018`。这证明黑圈
  是 GTK 在 geometry 外为 CSD 阴影保留的透明 buffer 区，被宿主当作窗口内容显示，不是
  Calc 表格自身的正常边框，也不是 Surface 未填满。
- 同一实例的 Android `pointer_dispatch`、native `input_event` 和 Wayland seat focus 均可
  观测，进程也仍存在，但 resize 到 1000×1500 后没有任何新 client buffer，PixelCopy 只在
  上方保留旧 1018 px 内容。继续按 PID/窗口回溯发现真正的终止点发生在主窗出现之前：
  启动画面 `win-14c10730…` 已先以 `toplevel_closed(by=Guest)` 完成关闭票据，随后迟到的
  PICO container close 又为这个已无 model/ticket 的窗口创建 Host 票据；4 秒后日志明确为
  `client_disconnected(pid=26630, ConnectionClosed)`。LibreOffice 多个 toplevel 共用一个
  Wayland client，故错误断开启动小窗的 client 会把刚创建的主 Calc 一并变成只剩最后一帧
  的“死窗口”。这不是正常 LibreOffice 行为，也不是鼠标命中问题。
- `adb shell input tap` 在本轮 PICO Shared Space 现场没有进入目标 Activity 的
  `pointer_dispatch`；画面 hash 又会被光标闪烁/强制 readback 改变，因此没有把 hash 变化
  误写为点击成功。物理光标 hover 确实进入窗口，但最终实体 click 仍需用户目视确认。

#### 修复

- compositor 以 `xdg_surface.window_geometry` 的实际宽高请求 WindowContainer，整棵
  toplevel/popup/subsurface render tree 使用 `(-geometry.x,-geometry.y)` 原点；容器输入则
  统一转换为 `(x+geometry.x,y+geometry.y)` 后送给 Wayland client。Android SurfaceView
  显式使用 translucent format，使低于 PICO 最小尺寸时的宿主补边保持透明。
- PICO Surface 实际尺寸与 xdg configure 尺寸分离：自由窗 configure 跟随真实 Surface；
  固定窗先按 min/max 约束 client configure，PICO 640×360 floor 只扩大透明 render target。
- 关闭状态机在 Host close 到达时先检查终态：model 和 ticket 都不存在说明这是 Guest
  关闭后迟到的 container acknowledgement，只清理陈旧 `window_to_client` 并记录
  `close_request_ignored(reason=terminal_window)`，禁止再开 client-wide 断连票据。纯逻辑
  回归覆盖 terminal/model-live/ticket-live 三种组合。

#### 已验证

- 不触碰脏 submodule 的等价完整 Debug Gate 通过：Rust host tests 75 passed、1 ignored
  （其中 `window-model` 41/41，含迟到 container close 回归），Gradle clean/assemble/test/
  模块边界 502 tasks 通过，Android AArch64 cross compile、JNI export 27/27、ELF
  `AArch64`/LOAD `0x4000` 通过。Debug APK SHA-256 为
  `0dbe2239562f3e81c8b840b144740e449e4abdf657568563f00c2bb297bf7bc1`。
- APK 以 `adb install -r -d` 覆盖安装到 B3110 `PB331XPGL6150039G`，未卸载、未清 app
  data；`lastUpdateTime=2026-08-29 00:59:46`、包为 `DEBUGGABLE`，rootfs 仍为
  `READY/20260815`，Linux home 与已安装 LibreOffice 保留。
- 全新 LibreOffice profile 启动 PID 32304。固定启动画面 `win-d28a4dd5…` 由 Guest 自行
  关闭并完成票据；等待超过旧 4 秒断连期限后 PID 仍以约 270 MiB RSS 存活，没有针对该
  client 的 `client_disconnected`。主 Calc `win-03ec5832…` 的 buffer 为 1857×1069、
  geometry/容器/Surface 为 1805×1017；对应 PixelCopy 中表格内容直接贴合窗口边缘，原
  26/23 px 透明 CSD 黑圈已消失。

#### 未证明 / 现场边界

- 主 Calc 的 1000×1500 请求已使 WindowContainer/task 精确变为 1000×1500，并发送同尺寸
  xdg configure；约 538 ms 后用户当前前台切到 Bilibili/PICO Connect，Calc Activity
  `ON_PAUSE→surface_destroyed→ON_STOP`，因此最终 1000×1500 client reflow 和 PixelCopy
  没有在这一最终 APK 上取得。旧的“下半黑区”截图属于 client 已被错误断开后的最后一帧，
  不能作为缩放成功证据；本节前述 2026-08-28 Calc 多尺寸重排证据仍有效，但本修复版的
  这项复核须等窗口重新取得 PICO 可见/焦点后完成。
- 最终实体点击、头显 Shared Space 合成后的圆角/透明边缘、长时间办公 soak 和 Release
  未证明。本轮为两次 Debug 覆盖安装各冷启动一次 `LaunchActivity`，合计打开资源库两次；
  没有运行 full smoke、monkey 或循环启动资源库，其余 Calc/capture/resize 均走 Debug
  Service。

### 子窗口可选透明外缘（2026-08-29）

#### 失败现象、官方边界与实现

- 用户指出 PICO WindowContainer 的大圆角会遮住贴边的桌面应用控件，并要求 launcher
  维持当前风格、其它子窗口呈现更小的内容圆角。2026-08-29 读取 PICO OS 6 / Spatial
  SDK 6.0 中文语料的
  [窗口圆角 FAQ](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_%E8%A7%86%E9%A2%91_%E8%A7%86%E9%A2%91%E5%B8%B8%E8%A7%81%E9%97%AE%E9%A2%98_%E8%83%BD%E5%90%A6%E4%BF%AE%E6%94%B9%E7%AA%97%E5%8F%A3%E5%9C%86%E8%A7%92%E6%88%96%E5%88%9B%E5%BB%BA%E6%96%B9%E8%A7%92%E7%AA%97%E5%8F%A3%EF%BC%9F.md)
  与 WindowContainer 属性页，并反查项目缓存的 SDK 6.0.0 AAR：系统外层圆角固定，公开
  DSL、动态属性和 manifest 都没有 `cornerRadius`；`enableMaterialBackground=false`
  只关闭毛玻璃，不关闭圆角裁剪。官方资料不能证明具体 Swan 合成时序与最终透明观感。
- 采用内容层替代方案：launcher 不变；Linux 与媒体子窗口在真正内容外增加透明 frame，
  PICO 初始尺寸、resize 与 min/max 使用“内容 + 两侧 frame”，Surface/Wayland configure
  仍使用内部内容尺寸。默认 `spatialChildWindowTransparentEdgeDp=12`，Swan Spatial
  density 2.0 时为每侧 24px；例如 1805×1017 内容对应 1853×1065 PICO container。
  配置为 0 时 margin、尺寸增量均为 0，恢复本改动前的 edge-to-edge 风格。frame 是宿主
  明确定义的透明区域，不复用或恢复 GTK geometry 外不受控的 CSD 阴影。

#### 已验证

- 本地主机 `:spatial-window-host:testDebugUnitTest :app:compileDebugKotlin` 通过；纯逻辑覆盖
  12dp→24px、0 禁用、内容尺寸不变而 container 加边、PICO 最大尺寸预留。另以
  `-PspatialChildWindowTransparentEdgeDp=0` 生成 BuildConfig 并编译成功，字段实际为 0。
- 等价本地完整 Gradle Gate 为 502 tasks 全绿；Rust host tests 75 passed、1 ignored，JNI
  export 27/27、AArch64 ELF 与 LOAD 0x4000 通过。全仓 Rust fmt 被本轮范围外同时出现的
  `native/crates/wayland-core/src/state.rs` 未格式化改动挡住，没有借本任务修改或把该项写绿。
- Debug APK SHA-256 `98c2a2884a4eca19ff7e7fe48737c5d5e6881ccb11894bba1210d854b4e219c7`
  以 `adb install -r -d` 覆盖安装到 B3110 `PB331XPGL6150039G`，未卸载、未清数据；rootfs
  保持 `READY/20260815`，Linux home 保留。运行时日志明确记录 launcher `0dp`、Linux/
  media `12dp`，Spatial density 2.0 对应每侧 24px。
- Calc 主窗内容/最终 Surface 为 1806×1018，PICO/Android task 为 1854×1066；边界把
  content 640×360～5352×3552 映射为 container 688×408～5400×3600。请求内容
  1000×1500 后 task 精确为 1048×1548、Surface 精确为 1000×1500；恢复请求后分别回到
  1854×1066 与 1806×1018。启动固定小窗 644×360 对应 692×408，Guest 自行关闭后没有
  影响主 Calc。

#### 失败现象与未证明

- 覆盖安装后的冷进程首次直接 `am startservice` 被系统以 `app is in background uid null`
  拒绝，没有创建窗口。临时加入 device-idle 白名单后 Service 成功，但 SpatialApp 初始化
  **同时自动创建了一次默认 LaunchActivity/资源库**；这纠正了“冷进程 Debug Service 绝不
  打开资源库”的错误预期。没有发送广播或循环启动；默认 launcher root task 随后用
  `am stack remove` 单独关闭，Calc 子窗口保留，白名单立即移除。今后若用户要求零资源库
  干扰，必须让其先手动建立应用进程/空间会话，不能再把冷 Service 当作无主窗入口。
- dumpsys 证明 Activity/task 为 translucent，尺寸日志证明透明 frame 不进入 Surface；但
  Android screencap 无法取得 PICO Shared Space 最终合成。因此环境是否透过外缘、主观圆角
  是否符合预期仍需用户头显目视。边缘 hover/release、实体点击、媒体窗口的真机透明外缘、
  Release 与长时间拖拽也未证明。

### 固定小窗居中、约束与内容四角一致性（2026-08-29）

#### 失败现象与排查路径

- LibreOffice Calc 关闭文档时的 `Save Document?` 是 `min=max` 的固定 xdg_toplevel；其
  buffer/geometry 小于 PICO Planar 640×360 下限。旧实现把小 geometry 留在目标左上角，
  同时允许 PICO resize 手势改变 container，输入仍按旧 geometry 偏移，导致视觉位置、
  resize 能力和命中位置不一致。
- Android `SurfaceView` 与透明 IME view 的四边 margin 均为 24px，dumpsys 的内容
  1807×1019 / container 1855×1067 也证明透明 frame 没有消失。表格上角看似较小而下角
  为直角，根因是 GTK 标题栏自己带上圆角、内容底边仍是方形；只添加透明 margin 不会自动
  把 xdg geometry 的四角变成同一形状。
- 第一轮 renderer 修复确实对四角做了 alpha cutout，但错误地把半径按
  `PICO 32dp - frame 12dp = 20dp` 推导，Swan 上成为 40px。四角虽一致，却重新呈现成大
  圆角，掩盖了透明 frame 用于减小弧度的设计；用户头显目视及时否定了该结果。另一次先按
  整个 640×360 Surface 裁角，也无法正确跟随其中居中的小对话框，随后改为 xdg geometry。

#### 修复

- wayland-core 根据当前 target、`window_geometry` 和 `min=max` 约束生成统一
  `content_origin`：小于 PICO floor 的固定内容按可见 geometry 居中，render 与 pointer
  input 使用互为精确逆变换。PICO `ContentSize` 边界在 Surface 建立与首次聚焦时重申，
  resize 请求先按 guest min/max clamp，固定对话框不再接受任意比例拉伸。
- renderer 只在平移并裁到目标后的真实 `content_rect` 上生成上下左右镜像的逐行 alpha
  cutout；Android 每边 12dp/24px 的透明 frame 保持不变。内容小圆角独立固定为上限 8dp
  （Swan 16px），不再用系统外框半径减 margin 推导；frame 配置为 0 时半径也为 0，完整
  恢复旧 edge-to-edge 行为。

#### 已验证

- Kotlin `:spatial-window-host:testDebugUnitTest` 34 项通过，覆盖默认 12dp frame→24px、
  8dp 内容圆角→16px、0 禁用和 32dp 边界；`:compositor-host:compileDebugKotlin` 与
  `:app:assembleDebug` 通过，JNI exports 27/27。`window-model` 41 项通过，Rust fmt 与
  `git diff --check` 通过。`host-renderer` 的 host 单测仍受既有 `ndk-sys` 仅 Android 编译
  限制，不能写成已在 host 执行；完整 arm64 APK 构建已覆盖该 native 链路。
- 40px 中间版本真机 PixelCopy 已证明主 Calc 与居中保存对话框四角 alpha 对称；保存对话框
  为 640×360 Surface、688×408 PICO container，可见 alpha bbox 为
  `(47,102)..(592,260)`。请求 900×600 后 task/Surface 仍保持 688×408/640×360，前后 alpha
  plane SHA-256 均为 `c288b58e2436bf6c4fa18cf9ba24469232afa78a1e6036055eae05113fea7e55`；
  点击 Cancel 后对话框销毁而主 Calc 保持。
- 最终 8dp 修正版 Debug APK SHA-256
  `baaec4fef642fc02684c4315b60741c2bb21983fee237e96502330cac6ec79f7` 已用 `adb install -r -d`
  覆盖安装，未卸载、未清 app 数据，`files/linux/20260815/rootfs`、`files/linux/home` 与
  rootfs 状态均保留。覆盖安装关闭了当时唯一可见的资源库 `LaunchActivity`；为遵守用户
  “不要再弹资源库”的要求，安装后没有冷启动 Activity。

#### 未证明

- 最终 16px 内容小圆角尚未在 Shared Space 再次目视：自动证据证明计算值、四向算法和
  透明 frame 尺寸，40px 中间版仅证明四角对称，不能替代最终弧度观感。下一次由用户主动
  启动 Linux 窗口后确认；不得为自动截图再次冷启动默认资源库。
- 本轮未跑 Release、完整 `--full` smoke、长时间拖拽和佩戴稳态。资源库 launcher 按既定
  设计不使用子窗口透明 frame；若产品需求改为 launcher 也使用该视觉，需要单独修改，而
  不能把 launcher 的 PICO 大圆角误判成 Linux frame 丢失。

### 视频窗口任意比例缩放补证（2026-08-28）

#### 失败现象、排查路径与修复

- 用户保留的旧播放器现场为 3400×829 WindowContainer，源视频为 1920×1080；旧
  `MediaPlayerActivity` 同时使用全窗 `MATCH_PARENT` 和
  `SurfaceHolder.setFixedSize(1920, 1080)`。因此 PICO 把固定 16:9 buffer 填入约 4.10:1
  的 Surface，横向与纵向缩放系数分别约 1.771 和 0.768，非等比形变不是视频源的正常
  行为。
- 第一轮比例修复移除硬编码的固定 1920×1080 buffer，改为 `setSizeFromLayout()`；新增按
  媒体元数据计算的 fit-center SurfaceView 容器，在每次 WindowContainer relayout 后重新
  测量并居中显示区域。这解决了非等比拉伸，但也把 decoder BufferQueue 尺寸重新绑定到
  每个窗口中间尺寸。
- 用户随后报告长按缩放按钮时内容抖动。设备保留的修复前 JSONL 直接记录同一个窗口在
  约 18 秒内触发 123 次 `surfaceChanged`，Surface 从 1920×1080 连续变为多个中间尺寸；
  这与松手后画面正确、拖动中抖动的现象一致。最终修复把 decoder Surface buffer 固定为
  媒体元数据的实际尺寸，只在媒体源尺寸变化时更新；WindowContainer 连续缩放仍实时改变
  fit-center 的 SurfaceView 显示边界，不等待松手，也不重配 decoder BufferQueue。
- 2026-08-28 联网核对的 PICO OS 6 / Spatial SDK 6.0 中文语料把 Planar
  `NonUniformResizable` 定义为自由缩放，没有声明可依赖的“缩放结束”回调；
  [WindowContainer 声明](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_%E7%A9%BA%E9%97%B4%E5%AE%B9%E5%99%A8_%E7%AE%A1%E7%90%86-windowcontainer_%E5%A3%B0%E6%98%8E-windowcontainer.md)
  只能证明接口语义，不能证明真机拖拽时序。Android
  [SurfaceHolder](https://developer.android.com/reference/android/view/SurfaceHolder.html)
  则明确区分随 layout 改变 Surface 尺寸的 `setSizeFromLayout()` 与保持指定 buffer 尺寸的
  `setFixedSize()`；本轮以同机 JSONL 和 PixelCopy 补足运行时证据。
- Debug receiver 增加定向播放器 resize，并允许 capture/control/recreate/close 显式携带
  稳定 `window_id`；抓帧尺寸跟随实际 fit 后 Surface，超过 1920×1080 诊断上限时只做
  等比缩小。纯逻辑测试固定覆盖 3400×829 横窗、900×1500 竖窗、9:16 源和元数据尚未
  到达的安全默认值。

#### 已验证

- Debug APK 以 `adb install -r` 覆盖安装成功，未卸载、未清 app data；rootfs 版本
  `20260815` 和 Linux home 均保留。安装后设备意外重启一次，user 0 恢复为
  `RUNNING_UNLOCKED` 后私有存储与测试视频仍在。为重新建立 PICO 空间会话只显式启动
  一次 `LaunchActivity`，没有 monkey 或反复启动资源库；全部测试结束后已关闭视频并
  force-stop 应用，资源库不再驻留。
- 1920×1080 AVC 源在初始 1920×1080 窗口中 Surface 为 1920×1080；请求重现现场尺寸
  3400×829 后，Android task bounds 精确变为 3400×829，Surface 精确变为 1474×829，
  即保持 16:9 并在两侧留黑。暂停态 PixelCopy 为 1474×829，实际帧/reference 的亮度
  相关度 0.999743、RGB MAE 8.562，`contentPass=true`、`referencePass=true`；目检测试帧
  中树木、石块与地平线没有横向拉宽。
- 新增固定 SHA-256
  `d68b79a2e54f6308b3f9dc7656b71f6daa8cdc2b43ab7bdc9ea2a4d5ba36070d` 的 720×1280 AVC
  竖屏样本。它在 1920×1080 横窗中得到 608×1080 Surface；窗口改为 900×1500 后 task
  bounds 精确为 900×1500、Surface 为 844×1500。两种比例均为 9:16；暂停态诊断按上限
  等比抓取 608×1080，实际帧/reference 相关度 0.999682、RGB MAE 11.455，目检地球轮廓
  没有压扁或拉长。
- `:spatial-window-host:testDebugUnitTest` 全模块通过；覆盖安装前的 Debug assemble 通过
  195 tasks，JNI export 27/27。最终源码又通过不触碰现有脏 submodule 的等价完整 Gate：
  Rust format/host tests 通过（73 passed、1 ignored），Gradle clean/assemble/test/模块边界
  502 tasks 通过，AArch64 JNI export 27/27；最终 APK 再次 `adb install -r` 成功，
  `lastUpdateTime=2026-08-28 17:34:32`，系统未重启、应用未启动。
- 连续缩放抖动修复后的完整 Linux Debug Gate 再次通过：Rust host tests 全绿（仍有一个
  既有 ignored），Gradle clean/assemble/test/模块边界 502 tasks 通过，JNI export 27/27。
  Debug APK 以 `adb install -r` 覆盖安装成功，`lastUpdateTime=2026-08-28 19:04:40`；没有
  卸载或清数据，rootfs 仍为 `READY/20260815`，Linux home 与两段测试视频均保留。
- 同一 1920×1080 AVC 播放窗口执行 32 个连续尺寸请求，从横向宽窗跨到竖向窄窗再回到
  3400×829；PICO `SpaceWindowAttributes` 与 Android task bounds 最终均为 3400×829。
  修复前后对照为 `surfaceChanged 123→1`；本轮 32 次 resize 前后计数均为 1（增量 0），
  generation 保持 1、destroyedCount 保持 0，配置的 decoder buffer 始终为 1920×1080。
  最终 fit-center 显示/抓帧区域为 1474×829；12.134 秒 PixelCopy 得到
  `contentPass=true`、`referencePass=true`、亮度相关度 0.971617、RGB MAE 11.051。
  第一次抓帧因视频已经自然播完而拒绝，第二次位于近白场，虽 reference 相关度 0.999942
  但被内容丰富度阈值拒绝；随后选取有内容帧复测通过，没有把两次前置/阈值失败隐藏掉。

#### 未证明 / 产品边界

- PICO Shared Space 不进入 Android `screencap`，应用也没有 SurfaceFlinger dump 权限；
  因此自动证据组合为 Android task bounds、真实 Surface 尺寸和 Surface PixelCopy，不能
  宣称已取得包含 PICO 最终空间合成与黑边的整窗截图。最终物理观感、拖拽手感和黑边宽度
  仍需用户在头显中目视确认。
- 本轮没有安装或运行 Release，也没有重跑会创建多组窗口的完整 `--full` smoke，以免再次
  干扰用户；默认 smoke 也会重新覆盖安装并启动资源库，故本次没有在已保留给用户目视的
  视频窗口上重复执行。固定 Linux 子窗拒绝 resize、图片和 Calc 任意比例重排仍沿用本节
  前述真机证据。自动 resize 与 PixelCopy 不能替代头显内长按缩放时的最终主观手感。

#### 清理与保留

- 横屏与竖屏播放器窗口均已关闭，应用已 force-stop；设备 PixelCopy cache 已删除，宿主
  检查副本位于 gitignored 的 `tmp/media-aspect-20260828/`。竖屏样本保留于 gitignored 的
  `downloads/video/`、`test-cases/videos/` 和设备 Linux home，便于复测；未清 rootfs、
  Linux home 或应用数据，最终确认 `rootfs-state.json` 仍为 `READY/20260815`。
- 抖动修复复测只启动一次 `LaunchActivity` 以满足 Android 16 后台 Activity 启动限制；
  此前尝试用广播冷启动被 PICO 进程策略拒绝，用无窗口 debug service 建立进程后又被
  Android `BAL_BLOCK` 拒绝打开 Activity，二者均没有创建窗口。最终只打开一个视频窗口，
  未使用 monkey、未反复启动资源库。按用户目视复测需要，3400×829 视频窗口保持暂停且
  未关闭；本轮 PixelCopy cache 也暂时保留，待目视确认后再清理。

### 普通用户应用启动缺少共享 Linux 音频（2026-08-29）

#### 失败现象与排查路径

- 用户在 Chromium 打开的 Bilibili 页面播放视频时听不到扬声器声音，而同一
  SpatialStudio 的宿主媒体播放器有声。后者直接走 Android `MediaPlayer`/Android audio，
  不能证明 guest Linux 的 PulseAudio→FIFO→`AudioTrack` 链路可用。
- 静态追踪确认 `GuestAppLauncher` 已向所有普通用户应用注入
  `PULSE_SERVER=unix:/run/spatialdesktop/pulse.sock`，但旧 App Center 与 Debug 入口各自
  负责是否启动 sidecar；NOTE 使用的 Debug `RuntimeProbeService.LAUNCH_ARGV` 只启动
  compositor 和 PRoot session，随后立即 launch Chromium，完全没有启动 PulseAudio
  sidecar；`ACTION_LAUNCH_TERMINAL` 同样遗漏了 sidecar。这是 Debug 启动编排缺口，但
  设备恢复连接后的当前现场又证明它不是唯一缺口。
- 当前旧 Debug 现场中 Chromium PID 13125 正在运行、`pulseaudio` 进程为空；Chromium
  明确回退 ALSA 并报 `Unknown PCM default` / `PcmOpen: default, No such file or directory`。
  `runtime/pulse.sock` 和 `runtime/pulse/pid` 却从 2026-08-28 残留，pid 文件内容为 6114；
  本次 Pulse 启动日志为 `Could not check ... pid 6114`、随后
  `pa_pid_file_create() failed`。PRoot session 退出会杀 daemon，却没有清理 bind 目录中的
  PID/socket；新 daemon 因不可核验的旧 PID 误判已有实例并退出，才是当前可直接取证的
  服务端根因。
- 上游 [Chromium Linux 音频管理器](https://chromium.googlesource.com/chromium/src/+/HEAD/media/audio/linux/audio_manager_linux.cc)
  优先初始化 PulseAudio，失败后回退 ALSA；当前 PRoot 没有可用 ALSA 声卡。
  [PulseAudio 官方模块说明](https://wiki.freedesktop.org/www/Software/PulseAudio/Documentation/User/Modules/)
  也确认 `module-pipe-sink` 由正在运行的 daemon 把 PCM 写入指定 FIFO。本地同 APK
  AArch64 rootfs 已实际启动 PulseAudio 17，
  `pactl` 看到默认 `spatial` sink 为 s16le/48 kHz/stereo，说明包和 `pulse.pa` 配方本身
  可执行；结合真机旧 PID 证据，缺口位于 session/Debug 启动编排而非 Chromium 网页。

#### 修复与已验证

- 音频前置条件已从 Chromium/App Center/Debug 调用方下沉到
  `GuestAppLauncher.launchTerminal/launchApp` 的共同用户应用入口。入口以 Mutex 单飞启动
  PulseAudio，并在尝试后启动应用；Pulse 启动失败只记录
  `audio_sidecar_unavailable` 降级，绝不阻止窗口/应用启动。PackageService 拆为独立
  `ensurePackageService()`，调用方
  不再编排 Pulse。SHM/GPU 探针与 root 包事务走命名明确的诊断入口，不被错误扩大为音频
  消费者。纯 Kotlin 回归覆盖“先尝试音频再启动应用”与“音频失败仍启动应用并记录降级”。
- 每次新 PRoot session 在启动 guest-init 前只清理进程态的 `runtime/pulse.sock` 与
  `runtime/pulse/pid`，不碰其它 Pulse/client 配置；daemon 同时使用
  `--use-pid-file=no`，避免 PRoot 无法核验旧 Android PID 时再次锁死。纯 JVM 回归覆盖
  endpoint/PID 被删除而同目录其它状态保留。
- **已验证（本地主机）**：同 APK AArch64 rootfs 的 Pulse native socket/default pipe sink
  可创建；`:runtime-supervisor:testDebugUnitTest`、`:app:testDebugUnitTest`、Debug assemble
  与模块边界 Gate 全绿，分别覆盖运行态清理和通用启动策略。Chromium 上游当前源码仍在 Linux
  优先使用 Pulse，Pulse 初始化失败才回退 ALSA。
- **已验证（Debug 真机）**：修复版 APK 于 2026-08-29 02:55 覆盖安装到 B3110
  `PB331XPGL6150039G`，同签名安装未清数据；rootfs 保持 `READY/20260815`，Linux home、
  Chromium profile 与测试视频均保留。新 session 的旧 socket/PID 在 guest-init 前被清理，
  PulseAudio PID 18783/复跑后 20457 使用 `--use-pid-file=no` 长驻；`pulse.sock` 为新 socket，
  `pulse/pid` 不再存在，Pulse fd 14 明确写向 app-private `runtime/audio.pcm`。
- 10/15 秒 guest MPV 控制组明确选择 `AO: [pulse] 48000Hz`。随后 Chromium 151 以本地
  H.264/AAC 样本自动播放，创建 `audio.mojom.AudioService`；`pactl list short sink-inputs`
  两轮分别看到 `protocol-native.c float32le 6ch 44100Hz` 的活动输入。Android
  AudioFlinger 同时记录 SpatialStudio uid 10151 的 48 kHz stereo `AudioTrack` active，
  server frame 从 `0x12A380` 增长至 `0x245980`，音量不是 `-inf`。这证明
  Chromium PCM 已穿过 Pulse→FIFO→Android AudioTrack，不再回退 ALSA。
- 默认 `smoke-device-linux.sh` 18.6 秒全绿：Debug receiver、targetSdk 36、arm64-only、
  rootfs/overlay READY 均通过，未运行 pacman，也未触发签名冲突/数据重置；本轮未跑
  `--full` GPU/窗口矩阵，因为改动不涉及相应路径。smoke 后又重建 Pulse/Chromium 音频
  session，并把本地视频窗口留给用户实听。
- **已验证（Debug 真机，通用入口补证）**：下沉后的 Debug APK 于 03:20 同签名覆盖安装，
  未清 app 数据/rootfs/Linux home。新 session 中以任意 argv 用户应用入口首先启动 MPV，
  PulseAudio PID 28652 先于 MPV PID 28667 长驻，MPV 明确选择
  `AO: [pulse] 48000Hz 5.1 6ch float`；第二个 MPV PID 28906 复用同一 Pulse PID，没有重复
  daemon。Android AudioFlinger 中 uid 10151 的 48 kHz stereo AudioTrack 为 active，server
  frame 从 `0x000E4E80` 增长到 `0x00149080`。这条证据不依赖 Chromium，证明任意受支持的
  普通用户应用共享同一启动不变量。随后默认 smoke 17.0 秒全绿，报告为
  `tmp/smoke-device-20260829-032226/report.md`。
- **策略纠正（03:30）**：通用入口的中间实现曾把 Pulse 启动失败错误处理为拒绝应用启动；
  这会把可选音频能力变成整个应用的硬依赖，属于不合理的产品降级策略。该分支在真机
  Pulse 正常时没有实际触发，随后已改为记录 `audio_sidecar_unavailable` 并继续 launch；
  JVM 回归明确锁定失败分支仍调用应用启动。纠正版 Debug APK 同签名覆盖安装，未清 app
  数据、rootfs 或 Linux home；默认 smoke 17.1 秒全绿，报告为
  `tmp/smoke-device-20260829-033004/report.md`。

#### 未证明 / 未解决

- 自动证据已证明 Chromium PCM 到 Android AudioTrack，但 ADB 不能替代人耳；当前保留的
  本地视频是否在头显扬声器真实可闻，仍待用户当场确认。Bilibili 页面的站点/标签静音、
  页面音量、暂停/恢复、长时间声画同步、其它 PICO 系统音共存和延迟也未逐项验证。
- AudioTrack 在 compositor 启动后、首个 PCM 到达前就进入 play，AudioFlinger 的累计
  underrun 因此包含长静音期，不能作为本轮 Chromium 播放质量结论；后续性能/延迟 Gate
  应把有效音频区间单独计数。本轮未运行 Release。

## 后台无窗口 Codec2 基线源码收口与真机补证（2026-08-29）

### 失败现象与排查路径

- Linux Gate、Debug manifest 和诊断事件已引用后台视频基线，但 Service、时序分析器与
  JVM 回归仍是未跟踪源文件；现有 dirty worktree 可以构建，干净 clone 却会缺实现。
- 审查发现，重复 start 会产生更新的 `startId`，旧 run 使用原 `startId` 停服务时可能留下
  前台 Service；无效的后续请求又不应停掉已在运行的有效 run。元数据、`ImageReader`
  或 `MediaPlayer` 初始化异常也可在进入旧的统一 finish 路径前泄漏资源。
- 非交互环境直接运行 `build-linux.sh --skip-bootstrap` 在 Rust 测试后因 `JAVA_HOME`
  未设置失败；说明构建入口仍隐式依赖前台 shell 的已激活环境。
- 两个 dirty 上游 submodule 逐个通过已版本化 patch 的 reverse-check，属于项目必需的
  PRoot/Smithay 补丁工作树，不是本轮源码或编译产物。

### 修复

- Debug Service 改为所有终态无条件 `stopSelf()`，重复有效 start 只记录错误；无效请求
  只在当前没有 run 时回收前台服务。setup 统一进入 finish，会话构造中途失败时当场释放
  `MediaPlayer` 与 `ImageReader`；所有路径同时释放 wake lock 和通知。
- `bootstrap-linux.sh` 与 `build-linux.sh` 在项目 host 工具存在时主动激活，不再依赖
  交互 shell 的 `PATH/JAVA_HOME`。Release smoke 新增“无
  `BackgroundVideoBenchmarkService`”静态断言。

### 已验证

- 本地强制重跑 `:spatial-window-host:testDebugUnitTest :diagnostics:test --rerun-tasks`：63 个 task
  全部执行成功。随后从无 `JAVA_HOME` 的非交互入口运行完整
  `build-linux.sh --skip-bootstrap`：Rust host 测试、Gradle 502 tasks、JNI 27/27、AArch64/16K
  与 APK 资产检查全绿。
- Debug 真机 B3110 `PB331XPGL6150039G` 以同签名最新 APK 运行单路 1920×1080@60 AVC、10 秒
  连续播放：`c2.qti.avc.decoder`，`ImageReader/MediaPlayer/drop=596/607/0`，实际
  59.599 fps，P50/P95/P99 为 16.653/17.503/18.256 ms，deadline miss rate 0，
  首帧 115 ms，Gate 通过。
- 有界生命周期补测在有效 run 运行中依次发送缺配置 start 和重复有效 start；
  原 run 仍正常产生 `ok` result，两个后续请求均产生 `error`，结束后 Service 不存在，
  `valid_survives_invalid_and_duplicate=PASS` 与 `service_cleanup=PASS`。

### 未证明 / 清理

- 这条 Gate 只证明 Android Codec2 向 PRIVATE `ImageReader`/BufferQueue 的无窗口离屏基线；
  未创建 PICO `WindowContainer`，未证明 Shared Space 出图、Turnip、音频或头显可见画面。
- 本轮只重跑单路 1080p60 连续播放，多路、seek、2K/4K 与 Release 未跑。
  同签名 Debug 安装未清 app 数据、rootfs 或 Linux home；设备临时媒体和服务已清理，
  报告保留在 gitignored 的 `tmp/background-video-20260829-035332/`。

### 未证明 / 产品边界

- 上述截图来自 Linux Surface 的 PixelCopy，证明源 buffer→PICO Surface 前的实际像素；
  尚未替代用户佩戴头显后的主观物理尺寸、清晰度、控制器拖拽手感和长期多窗办公 soak。
- 本轮未跑 Release，也未跑会弹多组探针窗的完整 `--full` 综合 smoke；Release 静态断言与
  头显目视仍按项目分工交给用户。MPV 当前默认 L1 视频也没有重跑，因此不能把真实图片 L1
  通过扩大为视频路径已切回 L1。
- LibreOffice 在 PRoot 中仍需测试专用 Glycin bwrap allowlist shim；它只允许
  `/usr/lib/glycin-loaders/*` 与 `/usr/bin/true`，降低图片 loader 隔离，未进入 APK，不能
  作为产品化安装方案。

### 清理与保留

- 2026-08-28 尺寸轮已结束其 `imv-wayland` 与 `soffice.bin` 测试进程，所有对应 PICO 容器均收到
  `container_closed` 和 `surface_destroyed`；测试专用 Glycin shim、fresh profile、设备
  PixelCopy cache、三张图片、QA xlsx、宿主 `tmp/` 截图和 `downloads/` 输入均已删除。
- 测试用后台启动 app-op 已恢复 `default`，device-idle 临时白名单已移除。Debug APK、
  rootfs/home、已安装的 imv/LibreOffice/GTK 软件包和默认 LibreOffice profile 保留，便于
  后续正常应用测试；未卸载、未清用户数据。
- 2026-08-29 终态 close 修复轮的 Calc PID 32304、全新 profile 与窗口暂时保留给用户目视；
  主 Activity 因 Bilibili/PICO Connect 取得前台而处于 stopped，设备/宿主 PixelCopy 副本
  也暂留在 gitignored cache/`tmp/window-validation/`，未清 rootfs 或 Linux home。

## Thunar 文件管理器安装与基础功能验证（2026-08-29）

### 失败现象与排查路径

- B3110 Debug `PB331XPGL6150039G` 首次通过可选软件配方执行完整签名
  `pacman -Syu --needed thunar`；事务新增 11 包，下载 3.16 MiB、安装 22.44 MiB，
  `thunar 4.20.9-1`、`/usr/bin/thunar` 和三份 desktop entry 均存在。直接启动却在
  302 ms 后以 SIGABRT 退出，证明“包已安装”不等于应用可用。
- session output 首先报告零字节 `/etc/machine-id` 令 Xfconf 无法启动；随后 GTK3
  加载 Adwaita SVG 图标时，Glycin 2.1.5 再次尝试 Android/PRoot 不支持的 bwrap
  嵌套 namespace，命中 `ensure_surface_for_gicon` 断言。该失败与 LibreOffice 预检
  的 Glycin 根因相同，但不能靠全局关闭任意程序隔离绕过。

### 修复

- 可选软件配方 v3 只在 machine-id 无效时生成 32 位十六进制 ID；Thunar 通过
  `/usr/local/bin/thunar` 启动独立 `dbus-run-session`，Xfconf 与 a11y service 均在
  该 session 内成功激活，不把完整 desktop bus 变成 PRoot 常驻依赖。
- LibreOffice 私有 Glycin wrapper 收敛为可选 GUI 软件共用目录；bwrap allowlist 仍只
  接受 `/usr/lib/glycin-loaders/*` 与 `/usr/bin/true`，未知 argv 返回 126。该降隔离
  兼容层仍只由显式测试软件部署产生，不进入 APK guest-base。

### 已验证

- 修复后 `/usr/local/bin/thunar /home/spatialdesktop/SpatialStudioTestCases` 创建新的
  `xdg_toplevel` 与 PICO `WindowContainer`：窗口
  `win-f1ed2851-b4e3-449b-af0c-954587f9d215`，首内容 640×517，app-id `thunar`。
  Debug PixelCopy 得到实际 640×517 RGBA PNG，SHA-256
  `99fd8433b776049988aed8ab3e287f88bca6f2f68a1e5e28917205c80b6edb50`；画面清楚显示
  `documents/images/presentations/spreadsheets/videos` 五个真实目录，不是空白占位窗。
- 通过目标窗口 Wayland 键盘输入执行“新建文件夹”，Thunar 产生父子窗口并在持久 Linux
  home 中真实创建目录；第二次 PixelCopy SHA-256 为
  `80edbf9827b7f2cce4083be2d21870307d5a175a7fb8fe48c5ef903ea6eb59ba`，画面与文件系统
  同时出现新目录。ADB 往返慢于键盘 repeat delay，测试名被重复为
  `ppprrrooobbeee`，这是注入器时序而非 Thunar 数据错误；该精确临时目录随后已删除。
- 同 rootfs AArch64 QEMU/PRoot v3 配方同样安装 11 包；headless Weston 下 Thunar 与
  既有 mpv/imv/LibreOffice/Chromium 五项均实际请求 `xdg_toplevel`。host fake-adb
  部署回归、脚本语法和 marker/binary 后置条件通过。

### 未证明 / 产品边界

- 未安装 `gvfs`、`tumbler`、udisks 或完整 Xfce session，因此本轮只承诺 Linux
  home/rootfs 内的浏览和基础文件操作；回收站、远程文件系统、可移动设备挂载与缩略图
  服务仍明确不支持。自动 PixelCopy 不替代头显内字体大小、手柄点选与长时使用目视。
- 本轮没有运行 Release；Debug 同签名、rootfs/home 均未重置。安装后的 Thunar 包、
  wrapper 与 machine-id 保留，测试目录已经清理。

## Mousepad 文本编辑器安装与编辑保存验证（2026-08-29）

### 失败现象与排查路径

- B3110 Debug `PB331XPGL6150039G` 通过可选软件配方 v4 执行完整签名 Syu；新增
  `gtksourceview4 4.8.4-2` 与 `mousepad 0.7.0-1`，下载 1.29 MiB、安装 9.90 MiB。
  首次直接执行 `/usr/bin/mousepad` 在 388 ms 后以 SIGABRT 退出，未产生可用窗口。
- session output 同时给出 dconf 无法在无 X11 `DISPLAY` 时自动启动 D-Bus，以及 GTK
  加载 Adwaita SVG 时 Glycin 2.1.5 的 bwrap loader 退出、命中
  `ensure_surface_for_gicon` 断言。另有缺少可选 `gspell` 的提示，但它不是本次崩溃根因。

### 修复

- `/usr/local/bin/mousepad` 只为该进程启动 `dbus-run-session`，强制原生 Wayland，并在
  PATH 前端复用可选 GUI 软件的 Glycin allowlist shim；shim 仍只执行
  `/usr/lib/glycin-loaders/*` 或 `/usr/bin/true`，未知命令拒绝。配方 ready 条件同时核验
  正式二进制与 wrapper，不允许只有启动脚本没有真实包。

### 已验证

- 修复后 `/usr/local/bin/mousepad .../text/mousepad-ui-probe.txt` 创建 app-id
  `org.xfce.mousepad` 的 `xdg_toplevel` 与新 PICO `WindowContainer`：窗口
  `win-9f32b255-44b7-4951-9d0b-acb5b58c5ee4`，内容 640×517。首张 Debug Surface
  PixelCopy SHA-256 为 `53512e4403d24b738bf71066014703390ee60fb3d2f0b18221ab4296da671fd2`，
  清楚显示三行 UTF-8 中英文与数字，证明不是空壳窗口。
- 通过目标窗口 Wayland 指针/键盘输入定位文末、换行、输入 `x` 并执行保存；受 ADB
  往返慢于 repeat delay 影响实际写入 `xxx`。持久 Linux home 文件 SHA-256 从
  `77cf45e4a4eda65208f37a85251b865fbec3ed7867509863094211eea4644b2f` 变为
  `9b932ee25e89921eff863f02360d0110c76274bc78c400fa4969d76cbe39e831`，文件尾与第二张
  PixelCopy 均显示 `xxx`；第二张 PNG SHA-256 为
  `f476dbf48214e79891a3c96d4ec0890d06fdbcda6c842db69ccfe36c25c94661`。这同时证明
  窗口输入、GtkSourceView 编辑和真实文件保存，不只是应用进程存活。
- 同 rootfs AArch64 QEMU/PRoot v4 配方安装同版本两包；headless Weston 下 Mousepad 与
  mpv/imv/Thunar/LibreOffice/Chromium 六项均实际请求 `xdg_toplevel`。设备重复部署返回
  `already-ready`，随后默认 Debug smoke 17.7 秒全绿，rootfs 保持 `20260815` 且 smoke
  期间没有运行 pacman Syu；host fake-adb、脚本语法与 `:app-catalog:test` 也通过。

### 未证明 / 产品边界

- 未安装可选 `gspell`，因此拼写检查插件不在承诺范围；本轮也未做超大文本、编码转换、
  多标签长时使用或头显内字体/手柄目视。测试副本随后删除，原始 UTF-8 样例未修改。
- 本轮没有运行 Release；Debug 同签名安装未清 app 数据、rootfs 或 Linux home。Release
  仍需用户构建安装并运行静态 smoke，自动化只断言无 probe receiver、非
  `DEBUGGABLE`，不会覆盖 Mousepad 的头显目视和实体输入体验。

## LibreOffice Impress 菜单 popup 坐标与输入修复（2026-08-29）

### 失败现象与排查路径

- Impress 顶部 `File/Edit/View/Insert` 能创建 `xdg_popup` 和 popup grab，但二级菜单显示
  位置偏移，光标移动和点击仍始终投递给根 `xdg_toplevel`，因此菜单项看得到却不能点击。
  现场 `File` popup 的客户端配置为 `(0,64) 318×628`，buffer/grab 均正常，排除了
  LibreOffice 未创建菜单和 PICO 未提供 pointer 输入两类假设。
- renderer 直接把 `PopupManager` offset 当成 popup `wl_surface` origin，遗漏 Smithay
  `Window::render_elements` 使用的
  `toplevel_geometry.loc + popup_offset - popup.geometry.loc`；pointer motion 又固定以根
  toplevel 为 focus。outside-press 还把 popup 当作位于 `(0,0)`，三条路径使用了互不一致的
  坐标系。
- PICO Spatial SDK 6.0 官方资料只定义 Planar `WindowContainer` 和 pointer/mouse 交互来源；
  Shared Space 容器内部的 Wayland popup 合成与命中仍由本项目 Smithay compositor 负责，
  不能靠新增 PICO 子容器规避。

### 修复

- `host-renderer` 抽出并使用 Smithay 的规范 popup surface origin，先换算 popup
  `wl_surface` 原点，再与 Linux 内容的 `content_origin` 叠加；toplevel、popup 和透明
  CSD 裁边因此处于同一坐标空间。
- `wayland-core` 对 popup、其 subsurface 和根 toplevel 做真实 surface-tree hit-test，向
  Smithay seat 传递命中的 surface 与 origin。popup grab 继续负责同 client 所有权约束，
  不再被误当作 focus retarget 实现。
- outside-press 复用完全相同的 popup origin/hit-test；点在菜单内不会误 dismiss，点在
  菜单外才执行 `PopupUngrabStrategy::All`。

### 已验证

- 主机 `cargo +1.88.0 fmt --all --check`、`cargo test -p window-model`（41 tests）、
  `git diff --check` 和 `:app:assembleDebug` 通过；APK 的 arm64 native/JNI 构建成功。
- 修复版 Debug APK 覆盖安装到 B3110 `PB331XPGL6150039G`；验证时设备 APK 与本轮受测
  `app-debug.apk` 的 SHA-256 均为
  `77a0e4ef16ef7a5c98bc4497013d99c2a3a15094ef0dd975f0e8b1982e9edb`。同签名安装未清数据，
  rootfs 保持 `READY/20260815`，测试文档仍在
  `/home/spatialdesktop/SpatialStudioTestCases/presentations/impress-sample.odp`。随后共享工作区因
  并发的非本任务改动又生成 SHA-256 为
  `48aeb918dcfe0e0fb67335c88dd7be6a87f931fa55e31cbd1ed219a4296ce908` 的本地 APK；该后生成
  文件不是这里报告的受测制品，本任务没有为追平它而再次覆盖安装。
- Impress 主窗口 `win-cf906148-a76d-4620-8d23-e57646827da6` 的 PixelCopy 显示 File 菜单
  紧贴菜单栏下沿从 `(0,64)` 展开；PNG SHA-256 为
  `eb03b67806289cd9f6b2224c35d9b975b36bdd81a0d8e0a56d3bb6be5e6df633`。光标移到
  `(80,110)` 后 `Open…` 行实际高亮，释放后 LibreOffice 创建标题为 `Open` 的父对话框，
  证明点击进入 popup surface 并执行了菜单命令，而不是仅有视觉变化。
- 另以菜单外 `(1200,800)` 点击验证 `popup_dismissed reason=outside_press`；两级 popup
  surface 随后销毁，pointer grab 在 release 后恢复为 false。测试产生的 `Open`、`Labels`
  对话框均以 Esc 关闭；验证结束时未操作现场同时存在的 Mousepad 窗口。原本保留的 Impress
  主窗口随后被下述第二次外部覆盖安装终止，不能再作为当前仍存活的复核现场。

### 未证明 / 现场边界

- 自动注入与 Surface PixelCopy 已证明位置和协议命中，仍不替代用户使用头显实体光标对
  所有菜单、长时间菜单切换和空间深度观感的最终体验确认。本轮未运行 Release。
- 测试期间设备在 04:21:14 和 04:31:11 两次出现本任务命令之外的 Debug APK 覆盖安装，
  系统均以 `installPackageLI` 终止当时进程并自动恢复 launcher。第一次之前的现场证据作废，
  上述 PixelCopy、菜单项点击与 outside-press 结论均来自其后的完整新 PID/session；第二次
  发生在有效证据采集完毕之后，并终止了保留中的 Impress。两次安装附近均无对应
  Java/native popup 崩溃。为避免反复弹出资源库，第二次自动恢复的 launcher 已关闭，且本
  任务不再启动应用或补做覆盖安装；额外安装来源不属于本轮 compositor 结论。

## GIMP 3 安装、绘画与 XCF 往返验证（2026-08-29）

### 失败现象与排查路径

- B3110 Debug `PB331XPGL6150039G` 通过可选软件配方 v5 执行完整签名 Syu，安装
  `gimp 3.2.4-2` 与 39 个新增依赖，共 40 包；下载 56.17 MiB、安装 340.71 MiB。
  首次直接执行 `/usr/bin/gimp --no-splash .../checker-gradient.png` 能进入插件/资源扫描，
  但没有形成可用主窗，最终 exit 1。
- session output 显示 GIMP GUI D-Bus name 无法建立；MyPaint brush 数据和 GTK 图标均因
  Glycin 2.1.5 尝试 Android/PRoot 不支持的 bwrap namespace 而失败，最后 GTK 图标断言
  abort。Ghostscript、CFITSIO、GJS、rav1e 等报错属于未安装可选格式/脚本插件，不是 PNG
  主路径崩溃根因，本轮没有用无关依赖掩盖它们。

### 修复

- `/usr/local/bin/gimp` 为 GIMP 单次启动建立 `dbus-run-session`、强制原生 Wayland，并只
  在该进程 PATH 中复用 GUI 应用 Glycin allowlist shim。shim 仍只允许官方 loader 和
  `/usr/bin/true`，未知命令返回 126；配方 ready 同时核验 `/usr/bin/gimp` 与 wrapper。

### 已验证

- 修复后 GIMP app-id `gimp` 创建 800×637 主 `xdg_toplevel`/PICO WindowContainer
  `win-aea22e9c-c511-4d1b-b0d0-47ee81c04df2`；640×754 子窗只是可关闭的首次 Welcome。
  主窗 PixelCopy SHA-256
  `8a89c56aacf653703eb2f44745844d265e40227e231c42cae85abc28e65d930f`，清楚显示
  320×180 checker/gradient 画布、工具箱、画笔与单图层，证明 PNG importer 和主 UI 可用。
- 关闭 Welcome 后向画布注入真实 pointer drag，Paintbrush 在图像上产生黑色笔画，标题
  出现未保存 `*`；第二张 PixelCopy SHA-256 为
  `3ccbf58ad14886c6a19cc42f7726bbb5538ad6c66e6a7e65695fd9dd285dd060`。设备原始 PNG
  SHA-256 仍为 `87d8b3adc59161186509ac061065b6f99f022ea35783944a6c056b7feae5903d`，
  与 Git 测试输入一致，说明修改只在 GIMP image model 中发生。
- Save As 真实创建 76,239 字节 `checker-gradient.xcf`，SHA-256
  `1e86be9959efdef94201e7fd13fa7567699546efdcfe0bec7ba3042fe2ea67e1`，文件头为
  `gimp xcf v011`；保存后主窗标题去掉 `*`，PixelCopy SHA-256 为
  `d54d4de7a5b9d2296c8c0fe9f6e7da6efe8846ef3781f3c68ecbcaeda5a9acae`。关闭进程后再以
  GIMP 打开该 XCF，852×726 新窗口重新显示同一笔画；往返截图 SHA-256 为
  `1633e52a5e49ca1c8644969294dcab03db7cd7faf70237581a0661efdcf4fdca`。
- 同 rootfs AArch64 QEMU/PRoot v5 配方安装同版本 40 包；GIMP 首次资源扫描较慢，但在
  180 秒有界上限内与 mpv/imv/Thunar/Mousepad/LibreOffice/Chromium 七项一起实际请求
  `xdg_toplevel`，没有把 QEMU 性能当作真机结论。
- 最终 `build-linux.sh --skip-bootstrap` 完成 Rust host tests、JNI/ABI/资产检查与 Gradle
  502 tasks；包含最终 catalog 的 Debug APK 同签名覆盖安装。安装未清 app data、rootfs 或
  Linux home，设备 v5 重复部署返回 `already-ready`；最终默认 Debug smoke 16.6 秒全绿，
  rootfs 保持 `20260815` 且 smoke 期间没有运行 pacman Syu。host fake-adb、脚本语法与
  catalog 单元测试均通过。

### 未证明 / 产品边界

- 未安装 Ghostscript、CFITSIO、GJS、Gutenprint、GVfs 等可选依赖，因此 PostScript/FITS、
  JavaScript 脚本、增强打印、远程 URI 及其它提示缺依赖的格式不在当前承诺范围；大图、
  多图层滤镜、数位笔压感、内存峰值、长时稳定性和头显内工具密度/手柄操作仍未证明。
- XCF 往返成功后已关闭 GIMP 并删除精确测试 XCF，原始 PNG 保留且未修改。Debug 同签名、
  app data/rootfs/Linux home 未重置。本轮没有运行 Release；用户仍按本分册前述命令构建、
  换装并运行 Release 静态 smoke。静态 smoke 不会启动 GIMP，也不覆盖上述头显目视项。

## transient/dialog 父容器内合成实现（2026-08-29）

### 问题、识别边界与上游依据

- 现状把每个 `xdg_toplevel` 都提升为独立 PICO WindowContainer，导致 LibreOffice 保存确认
  等 transient 与文档主窗在空间中分离；用户难以理解 modal 顺序，小于 PICO Planar 下限
  的固定对话框还会得到不符合桌面习惯的大容器。
- Wayland `xdg_toplevel.set_parent` 是客户端提供的精确 transient 关系，
  `xdg-dialog-v1.set_modal` 则是独立 modal hint；两者不能由 PID、父进程、appId、标题、尺寸
  或创建时间替代。终端启动 GUI 程序即使有进程祖先关系，只要没有 xdg parent 就仍是独立
  toplevel/PICO 容器。依据：wayland-protocols `stable/xdg-shell/xdg-shell.xml` 与
  `staging/xdg-dialog/xdg-dialog-v1.xml`（读取 2026-08-29 上游 main）。
- PICO Spatial SDK 6.0 的 Planar WindowContainer 文档提供容器声明、打开位置和生命周期，
  没有可证明等价于桌面 persistent transient/modal ownership 的 API。因此不猜测 PICO
  私有层级：root toplevel 保持唯一 PICO target，Wayland compositor 在该 Surface 内管理
  child 层级。官方语料：`https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt`
  与 WindowContainer 声明/生命周期页面（语料标注 PICO OS 6 / Spatial SDK 6.0）。

### 修复

- `window-model` 新增 `PresentationMode`。只有创建时或首次 presentation 前已经验证的 xdg
  parent 选择 `ParentEmbedded`；embedded child 不请求/关闭 Android/PICO container，晚到
  parent 不迁移已经打开的独立 target，避免异步双容器竞态。
- `host-renderer` 的一次 request 可接收多棵 top-first surface tree；child、child popup 与
  root 共用一个 FBO/一次 swap。`wayland-core` 以 root target 为统一坐标，child visible
  geometry 初次相对 immediate parent 居中并 clamp 到 root，render、popup、pointer hit-test
  使用同一 origin。
- child geometry 大于 root Surface 时，compositor 记住 root 原 target，只临时扩展同一
  PICO container 到能容纳全部 embedded child 的最小尺寸。JNI 显式标记
  `transientOverflow`；Host 仅对这条路径临时放宽 PICO boundary，普通客户端/用户
  resize 仍服从 xdg min/max。异步 Surface 到达后只对新 child 重新居中，不改动已拖拽
  sibling；最后一个溢出 child 关闭后恢复 root 原 target 与原 boundary。
- 新增 `xdg-dialog-v1` global；modal child 之外的命中不向低层 sibling/root 穿透。PICO root
  获焦时优先激活 topmost child，child 关闭后焦点回到下一 child 或 root。
- 实现 client-authorized `xdg_toplevel.move`：只接受当前 seat pointer grab 的有效 serial，
  且 grab focus 必须与请求 surface 同 client；拖动期间只改变 embedded geometry 的 root
  坐标，不触发 PICO resize/configure，release 结束移动。对话框没有独立 PICO caption，因而
  不会暴露不应有的 PICO 自由缩放柄。

### 已验证

- 主机 `window-model` 51 tests 通过，新增覆盖：明确 parent 不产生 host open/close upcall、
  presentation 开始后的 parent 变化不迁移、居中/clamp 边界。Rust fmt 与 Android API 36
  arm64 `cargo ndk check -p native-bridge` 通过。
- `./scripts/build-linux.sh --skip-bootstrap` 完整通过：Rust host tests、arm64 native/JNI
  27/27、Gradle/模块边界共 502 tasks，Debug APK 生成于
  `SpatialStudio/app/build/outputs/apk/debug/app-debug.apk`。
- B3110 `PB331XPGL6150039G` 最终相同签名 Debug 安装中，LibreOffice Document Recovery
  root `win-d422…` 起始内容 Surface 为 644×360，明确 parent child `win-a024…`
  geometry 为 738×434。实际日志依次记录 `embedded_root_resize_requested`、
  `transient_overflow` boundary 738×434（含透明 frame 的 container 为 786×482）与
  Surface 644×360→738×434；Provider 窗口列表仍只有 root，child 没有产生第二个
  PICO container。
- 738×434 Surface PixelCopy
  `tmp/spatial-device-debug/20260829-154424-914175-capture/frame.png`（SHA-256
  `ddf01436656c9ced1f25465e672f220e9b7e294cd7ca867886aeb7fb2fa49fb6`）直接显示完整
  Recovery 列表、`Recover Selected` 与 `Discard All`，底部按钮未裁剪，也没有把
  738×434 child 非等比压缩进 644×360。
- 按截图坐标对 `Discard All` 注入一次精确 Debug 点击后，LibreOffice 创建了二级
  child `win-278b…`，日志给出 immediate parent=`win-a024…`、591×114、位置
  `(73,160)`；PixelCopy
  `tmp/spatial-device-debug/20260829-154503-479131-capture/frame.png`（SHA-256
  `91e3d58f7b70517dfece704c761148a4849575e6aaf69e8d2a02111602572074`）直接显示
  它居中叠在 Recovery child 之上，`No/Yes` 完整可见。再点 `Yes` 后二级 child、
  Recovery child 均由 Guest 关闭，焦点按层级回退；日志随后记录
  `embedded_root_resize_restored` 与 `transient_restore`，Surface 恢复 644×360，然后 root
  正常关闭。证据包为
  `tmp/spatial-device-debug/20260829-154540-957328-collect/`。
- 为避免 ADB 全局 tap 被 PICO 空间射线误投到其它窗口，Debug-only
  `DeviceDebugProvider` 新增强制精确 `windowId` 和 Surface 像素坐标的单次点击；
  Release 不包含该 Provider。Python 工具 9 tests、skill 结构校验和针对性
  `:app:assembleDebug :app:testDebugUnitTest` 均通过。预检也改为按 Provider authority
  判定：`android:permission` 是访问门禁，不会作为 app requested permission 出现在
  `dumpsys package` 权限列表中。
- 本轮修复过程中共做了四次必要的相同签名 Debug 覆盖安装，每次 APK 冷启都可能
  让资源库出现；最终验证后已停止覆盖安装。未卸载、未清 app data/rootfs/Linux
  home；rootfs 仍为 `READY` / `20260815`，`installedAt=1787862513146`。

### 失败现象与排查路径

- 第一版只在 native 请求 root 644×360→738×434，Android Host 仍按固定 root 的
  xdg min=max 把 `requestedContentSize` 压回 644×360；结果是 parent 关系和单容器正确，
  738×434 child 仍被裁剪。这证明问题不在居中坐标，而在 native→JNI→PICO 边界路径
  无法区分普通 resize 和 transient containment，因此才引入显式
  `transientOverflow` 与可恢复的临时 boundary。
- ADB 全局 `input tap` 的 Android task 前台不等于 PICO Shared Space 射线命中；两次
  尝试都落到用户已打开的 GIMP 画布区，未触发窗口、文件或关闭操作。随后停止全局
  tap，改用上述精确 Debug 入口；本轮未再操作现场其它窗口。

### 未证明 / 后续命令

- 本轮通过实际 child 控件点击、嵌套创建/关闭和 `seat_focus` 证明了层级与可交互性，
  但没有故意向 modal 背后父控件注入点击，也没有在这一最终 APK 上用实体光标重做
  dialog titlebar 拖动。两条协议路径已有 host tests/状态机实现，头显实体手感仍由用户
  复核。本轮也没有再启动“终端→无 xdg parent GUI”对照，识别仍只取决于协议 parent，
  不使用进程关系。
- 本轮未安装/运行 Release。Release 仍由用户先执行
  `test -f SpatialStudio/keystore/keystore.properties`，再运行
  `source scripts/lib/linux-common.sh; write_local_properties` 和
  `(cd SpatialStudio && GRADLE_USER_HOME=../tools/gradle-home ./gradlew clean assembleRelease test testDebugUnitTest checkModuleBoundaries)`，最后以
  `./scripts/install-linux.sh --configuration Release --allow-data-reset`、
  `./scripts/smoke-device-linux.sh --configuration Release --allow-data-reset` 验证静态项；debug↔release
  签名冲突需卸载重装且会清 rootfs/home。Release 静态 smoke 不覆盖 child 层级、实体拖动、
  modal 点击或头显空间观感。

## 客户端自主 window geometry 自动同步 PICO 容器（2026-08-29）

### 失败现象与排查路径

- GIMP 以 `/usr/local/bin/gimp --no-splash .../checker-gradient.png` 启动时，首帧
  `xdg_surface` geometry 为 1684×1566，PICO 容器据此创建；资源加载后客户端自行扩大
  window geometry，但 Host 没有再次调整 `WindowContainer`，因此右侧和底部被容器边界
  裁掉。手动调整 PICO 窗口会触发现有 Surface→xdg configure 反向链，所以画面随后恢复。
- 代码审计和失败现场共同证明：commit handler 会持续更新 `window_geometries`，但
  compositor→Host 只在首次 `onWindowRequest` 创建容器，没有“已映射客户端自主改尺寸”的
  upcall。这是通用 xdg/Host 状态同步缺口，不是 GIMP 渲染或 GIMP wrapper 问题。
- 2026-08-29 按 `pico-spatial-sdk` 读取当前中文
  [`llms.txt`](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)，索引声明
  PICO OS 6 / Spatial SDK 6.0；官方[“了解空间容器 & 空间状态”](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_了解空间容器-&-空间状态.md)
  说明 WindowContainer 边界外内容会被裁剪，[“声明 WindowContainer”](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_声明-windowcontainer.md)
  又区分实际尺寸与尺寸约束。官方资料只证明接口语义，不能代替下述 B3110 真机 Surface
  时序和像素证据。

### 修复

- `window-model` 增加纯状态判定：首帧、尺寸未变、正在处理 Host resize、或客户端提交尺寸
  已等于 Host target 时不回调；只有已映射窗口的自主可见 geometry 尺寸变化才产生请求。
  geometry 位置变化仍只用于透明 CSD 裁边，不触发容器 resize。
- `wayland-core → native-bridge JNI → CompositorHost → SpatialWindowHost` 新增通用尺寸
  upcall；Kotlin 在主线程调用既有 PICO resize，窗口尚未 ready 时保留最新请求，连续请求
  按 windowId 合并，关闭/停止时清理。实现不读取 app-id、title、toolkit、可执行路径或参数。
- `guest-window-probe geometry` 使用固定 1920×1080 shm buffer，先声明 1600×900 geometry，
  映射后自主切到 1920×1080；`smoke-device-linux.sh --full` 增加该通用回归。异步 runtime/
  guest 启动同时迁到仓库既有 `RuntimeProbeService`，规避 PICO OS 6.1 已知会延迟的 manifest
  broadcast；窗口 ID 只从本轮 `toplevel_created` 提取，避免日志轮转回退混入旧窗口。

### 已验证

- 主机两轮 `build-linux.sh --skip-bootstrap` 均通过 Rust host tests、arm64 native、
  27/27 JNI 和 Gradle 502 tasks；`window-model` 46 tests 覆盖自主变化、configure 回包、
  拖拽 settle、首帧和未变化五类边界。受测 Debug APK SHA-256 为
  `98d53384c308f53a6d42a42346f02e643077df11dc7a0f1c2f6d5246da493da4`。
- B3110 `PB331XPGL6150039G` 同签名覆盖安装，未卸载、未清 app data/rootfs/Linux home；
  rootfs 仍为 `READY/20260815`。通用探针窗口
  `win-51b151ec-2804-4da7-b74d-f43a0b4930bc` 首次请求 1600×900（buffer 1920×1080），
  随后恰好一次 `client_geometry_resize_requested` 到 1920×1080；PICO 请求内容
  1920×1080、含 24 px 四边透明 frame 的 container 1968×1128，实际 Surface 变为
  1920×1080，并只产生一对 1920×1080 `resizing=true/false` configure。PixelCopy PNG
  SHA-256 为 `a288ccde01315fa12f0a50f78d9eb9e958eebde4e9fa79fbc9108cd01065ca26`，
  1920×1080 四色象限四边完整，无黑帧、旧帧或裁边。
- 清洁重启后的自动定向 Gate 再以窗口
  `win-0153c943-89e4-47b1-ac96-fd9a794c6880` 通过：只识别一个本轮创建窗口，自主请求
  计数严格为 1，最终 Surface=1920×1080。
- GIMP 原命令创建主窗 `win-8793e8fe-f9ff-49fd-b693-4b6bd2f21c22`：初始 geometry
  1684×1566，约 4 秒后客户端自主变为 1736×1655；PICO 自动请求内容 1736×1655、
  container 1784×1703，35 ms 后 Surface 实际变为 1736×1655。日志仍只有一次自主
  resize 和一对 settle configure，10 秒稳定复核未回退或循环。无需手动调整 PICO；
  1736×1655 PixelCopy SHA-256
  `0640518bed3262280c916d9735e0a28dd68f30578b73a3bfa7a6fea8133c6f62`，标题栏、右侧
  画笔/图层、底部状态栏与滚动条均完整可见。

### 未证明 / 验证边界

- 首轮完整 smoke 因所有异步 manifest broadcast 被固件延迟而没有启动 probe；迁移异步
  启动到显式 Service 后，第二轮 Vulkan/EGL 启动和 L1 均通过，新增的“通用宿主 resize”与
  “无反馈循环”也通过。但 native readback、close、input 等旧同步控制仍使用 manifest
  broadcast，导致确定性 hash、关闭和后续窗口矩阵超时，因此本轮不能把完整 `--full`
  报告写成全绿；报告分别位于 `tmp/smoke-device-20260829-152157/` 与
  `tmp/smoke-device-20260829-154239/`（gitignored）。该控制面余项不推翻独立 Service +
  实时 Surface + JSONL 的通用/GIMP 闭环，后续应另题迁移，不在产品 resize 中绕过。
- PixelCopy 证明 Android Surface 像素和尺寸，不包含 PICO 系统边框、空间位置与光学清晰度；
  Shared Space 最终头显观感仍由用户目视。测试后仅 force-stop 本轮遗留探针并重启 Debug，
  未卸载或清数据；当前没有遗留 Linux 测试窗口。
- 本轮未安装或运行 Release。用户仍按本分册既有 Release 命令构建、换装并运行静态 smoke；
  静态 smoke 不启动 GIMP，也不证明客户端自主 resize 的头显画面。

## 媒体 Debug 控制面迁移到显式 Service（2026-08-29）

### 失败现象与排查路径

- 用户按旧 `NOTE.md` 推送
  `big-buck-bunny-1080p60-30s.mp4` 后执行显式
  `am broadcast ... OPEN_MEDIA_PLAYER`，头显没有出现播放器。只读检查证明文件实际位于
  app-private Linux home，大小为 14,423,025 bytes，Debug `DevProbeReceiver` 也已注册；
  不是文件缺失、路径校验失败或 Release 无 receiver。
- `dumpsys activity broadcasts` 给出两条决定性记录：请求分别于 16:05:16 和 16:06:26
  入队，均为 `DEFERRED (manifest)`、`receiverTime=--`、`terminalCount=0`，且
  `dispatchClockTime=1970-01-01 08:00:00.000`。当时没有 `MediaPlayerActivity`，JSONL
  也没有对应 `container_opened` 或播放状态。因此 `Broadcast completed: result=0` 只代表
  ActivityManager 接收/排队，不代表 `onReceive()` 或 `openMediaPlayer()` 已执行。
- 项目早已用显式 `RuntimeProbeService` 规避 PICO OS 6.1 对异步 guest 启动广播的长期
  延迟，但 NOTE 与 `media_player_gate.py` 的媒体 open/control/capture/recreate/close 仍
  保留旧 receiver，形成同一 Debug 控制面内的不一致。

### 修复

- Debug `RuntimeProbeService` 新增 service-prefixed 的媒体
  open/control/capture/recreate/resize/close 动作；沿用原有结构化命令和路径/window/request
  ID allowlist，所有 PICO/媒体 endpoint 调用在主线程执行。最近打开的播放器 ID 只保存在
  Debug 进程内，不进入产品协议或持久状态。
- `DevProbeReceiver` 删除全部媒体 action、处理分支和 manifest 注册；它仍只承担现有同步
  窗口/输入故障注入。旧广播即使以后从固件队列释放，新 APK 也没有媒体分支可执行。
- 新增 `open-media-player-linux.sh`/`open_media_player.py`：先以 package manager 精确解析
  Debug Service、确认 app-private 文件存在，再发送显式 Service；只有本次日志游标之后、
  匹配路径稳定 `mediaId` 的 `PLAYING` 事件才返回 0。`NOTE.md` 改为调用该入口，媒体产品
  Gate 的全部媒体命令也改为 Service，不再把 `startservice` 文本本身当成功。
- PICO `WindowContainer` 声明、`SpatialWindowHost.openMediaPlayer()`、产品应用中心入口、
  decoder/Surface 和控制协议版本均未改变；这是通用 Debug 投递修复，不是针对某个视频的
  PICO 或 codec 特判。

### 已验证

- 新增 4 条 Debug JVM 回归，覆盖路径穿越/命令字符拒绝、title 上限、显式/回退 window ID、
  request ID 与结构化媒体命令。串行 `build-linux.sh --skip-bootstrap` 通过 505 tasks、全部
  Rust/JVM、JNI 27/27、arm64/16K、APK 资产与模块边界；受测 APK SHA-256 为
  `c360bd2c6812ab42e5797fdf337d684296bbbbab7000a633d1dad0aa542646ab`。
- B3110 `PB331XPGL6150039G` 同签名覆盖安装 Debug，没有卸载或数据重置；rootfs 仍为
  `READY/20260815`，Linux home 与 14.4 MB AVC 保留。默认 smoke 17.8 秒全绿，报告为
  `tmp/smoke-device-20260829-162112/report.md`。
- 按更新后的 NOTE 对同一 AVC 执行新入口，创建
  `win-54af42e5-8b84-4109-8c71-cd6aab2569f4`：`container_opened` 为 1920×1080，约
  214 ms 后匹配 `mediaId=46026c954f801b3e2bb6c723` 进入 `PLAYING`。`dumpsys activity`
  同时确认 `MediaPlayerActivity` 为 resumed/focused；旧 `OPEN_MEDIA_PLAYER` 广播记录的
  文本匹配计数在 Service 操作前后保持 4（对应原两条 pending 记录），没有新增广播。
- 同一窗口的 Service 定向矩阵通过 pause、volume=0.35、seek=10,000 ms、play、close；
  暂停态实际 Surface 帧 `contentPass=true`、同位置 reference `referencePass=true`。
  播放中 Surface 重建得到 generation `1→2`、destroyed `0→1`。第二窗口又用显式 window ID
  验证 resize 内容 1600×900、含 24 px 四边透明 frame 的 container 1648×948，随后关闭；
  结束时没有 `MediaPlayerActivity`，本轮抓帧 cache 已删除。

### 未证明 / 验证边界

- 本轮尝试以迁移后的正式媒体 Gate 复跑 10 秒 HEVC 控制矩阵，但固定 146.7 MB 输入不在
  本地缓存，`lafibre.info` 在 TLS handshake 返回 `UNEXPECTED_EOF_WHILE_READING`；失败发生
  在连接设备之前，没有安装或发送媒体动作。上面的真机矩阵证明 Service 投递、控制、实际
  帧、Surface 重建、resize 与关闭，不重新证明既有 60 秒 HEVC/QTI 性能数字；此前
  3810～4279 帧、零丢帧结果仍是该性能结论的依据。
- 覆盖安装不会自动删除 ActivityManager 已经持有的旧 pending broadcast；当前两条旧记录
  仍可在 dumpsys 中看到，但新接收器没有相应 action 分支。没有为清队列重启设备，也没有
  再发送旧广播做负向测试，以免人为增加延迟请求。
- 本轮未安装或运行 Release。用户仍按本分册既有命令构建/换装 Release 并跑静态 smoke；
  Release 不包含 `RuntimeProbeService`/`DevProbeReceiver`，媒体产品入口仍由应用中心目视
  验证，Debug NOTE 脚本不能作为 Release 导入或播放方式。

## GTK/LibreOffice/GIMP 滚轮事件独立帧修复（2026-08-29）

### 失败现象与排查路径

- 同一 B3110 Debug 现场中，Chromium 可以滚动，而 LibreOffice 26.2.5-3（GTK3 VCL）与
  GIMP 3.2.4-2 不响应实体鼠标滚轮。Android/PICO 输入日志已证明三者都收到
  `ACTION_SCROLL`，设备为 `pico-virtual-input-1-6072`、source `0x2002`，并带标准
  `AXIS_VSCROLL/AXIS_HSCROLL`；因此故障不在 PICO WindowContainer 是否收到物理滚轮。
  Android 官方 [`MotionEvent.ACTION_SCROLL`](https://developer.android.com/reference/android/view/MotionEvent#ACTION_SCROLL)
  也规定滚动量从上述 axis 读取。
- LibreOffice 的 `WAYLAND_DEBUG` 证明旧实现向 client 发出了
  `wl_pointer.motion → axis_source → axis_discrete/axis → frame`，协议数值与方向均存在；
  将 source 从 Wheel 改为 Finger 仍无回调，排除了 v120/discrete 或 source 分类是主因。
- 在设备 rootfs 的 GTK 3.24.52 上编译最小 `scroll-event` 探针。旧组合帧连续注入 3 次
  axis 后计数仍为 0。对照 GTK 3.24.52 上游
  [`gdkdevice-wayland.c`](https://raw.githubusercontent.com/GNOME/gtk/3.24.52/gdk/wayland/gdkdevice-wayland.c)
  的 `gdk_wayland_seat_flush_frame_event()`：当同一个 Wayland frame 已有 motion event 时，
  GTK 只分发该 motion；scroll 只在没有普通 event 的 `else` 分支 flush。Chromium Ozone
  容忍组合帧，GTK3 不容忍，准确解释了应用差异。
- 另发现 native 为按键前补焦点 motion 时使用 compositor 相对时钟，而 Android motion/
  button/axis 使用 `MotionEvent.eventTime`，会在协议事件间造成时间倒退。单独修正时钟后 GTK
  仍不滚动，所以它是伴随的输入正确性缺口，不写成滚轮故障主因。

### 修复

- `LinuxContainerActivity` 对 `ACTION_SCROLL` 使用该事件自身（含 historical sample）的
  坐标与时间，先提交 `motion + frame` 确定真实 surface/hit target，再单独提交
  `axis + frame`。同时接受 `ACTION_HOVER_ENTER`；Swan 出现
  `HOVER_EXIT → HOVER_ENTER → SCROLL` 且没有 `HOVER_MOVE` 时也不会沿用旧焦点。
- `wayland-core` 的 `PointerAxis` 不再隐式补 motion；焦点补偿 helper 改为沿用调用方的
  Android uptime。Wheel 仍发送连续像素值与 v120，Finger 仍只发送连续值，没有增加
  LibreOffice/GIMP/app-id 特判。
- 增加纯单测固定顺序为 `motion, frame, axis, frame`，并把该 GTK3 协议约束写入
  `spatial-window-host` 与 `wayland-core` 模块约定。

### 已验证

- 最终代码先通过定向 arm64 native、Debug APK、`:app:testDebugUnitTest`、
  `:spatial-window-host:testDebugUnitTest` 和 `checkModuleBoundaries`（214 tasks），随后清洁
  `build-linux.sh --skip-bootstrap` 又通过全部 Rust/JVM、Debug/Release 编译、JNI 27/27 与
  模块边界（505 tasks）；最终 Debug APK SHA-256 为
  `64732574c077e7563b1e7feb3af46855e58db25613624066d51711dfe790de5f`。
- 用仅为本轮诊断临时加入的 Debug axis 注入接口对相同产品输入链验证：修复后 GTK 最小
  探针从 0 增至 6 次回调（同时收到 discrete 与 smooth scroll）；Calc 窗口
  `win-2cc1c599-6069-424a-99ae-6c04e18c69fa` 从可见行 1～25 滚到 44～68，前后 Surface
  PNG SHA-256 分别为
  `393cdc0a59637026d72fa331dc0376126102775b1f0a1d4bff0e4f76e5b4961e` 与
  `f3cef0e33b3c39c1adfe5e5ec00ca968262b80c6043d9f3e37fa43c6a645cc16`；GIMP 窗口
  `win-701beb90-0576-4d9e-82b8-c5bf033c71b2` 的中央图像随 5 次滚轮从可见画布移出，前后
  SHA-256 分别为
  `0ad0e14ea6aff721e94d81267afa13e2b03d7e5a78eda68881026dfb0efcac6c` 与
  `04b14a72b741f1fade7cff9e3814d37dee4100bdc1f1fc71aab76e658f1b5a01`。证据包为
  `tmp/spatial-device-debug/20260829-165950-757679-collect/`（gitignored）。
- 临时 provider 方法、GTK 源码/二进制均已从产品源码和设备 rootfs `/tmp` 删除。清理后的
  最终 Debug APK 同签名覆盖安装，未卸载、未清 app data/rootfs/Linux home；最终默认 smoke
  `tmp/smoke-device-20260829-170554/report.md` 16.4 秒全绿，rootfs/overlay 仍为
  `READY/20260815`。首次 smoke 在业务断言前遇到一次 `run-as test` 60 秒超时；同一检查
  随后 0.3 秒返回 READY，完整重试通过，不将首次尝试记为全绿。

### 未证明 / 验证边界

- axis 定向 Gate 证明最终产品的 Android sink 之后完整 Wayland/GTK 路径；清理后的最终
  APK 没有保留调试滚轮接口，也没有在安装后再次自动伪造物理鼠标事件。实体 PICO 光标的
  `ACTION_SCROLL` 已在修复前日志证明到达 Activity，最终头显手感和不同滚轮硬件仍需用户
  对当前最终包目视复核。PixelCopy 只证明 Android Surface 内容，不包含 PICO 最终光学画面。
- 本轮未安装或运行 Release。用户准备正式 keystore 后执行：
  `source scripts/lib/linux-common.sh && write_local_properties`，再执行
  `(cd SpatialStudio && GRADLE_USER_HOME=../tools/gradle-home ./gradlew clean assembleRelease test testDebugUnitTest checkModuleBoundaries)`、
  `./scripts/install-linux.sh --configuration Release --allow-data-reset` 与
  `./scripts/smoke-device-linux.sh --configuration Release --allow-data-reset`。Debug↔Release
  签名冲突需要卸载，会清 app data、rootfs 与 Linux home；Release smoke 只断言非
  DEBUGGABLE、无 probe receiver/provider 等静态项，不覆盖 GTK 实体滚轮或头显画面。

## 主机本机配置与 ADB 入口统一（2026-08-29）

### 失败现象与排查路径

- 原 `adb-linux.sh` 把 Windows adb 固定为 `/mnt/c/Tools/platform-tools/adb.exe`，host/port
  又可被多个 `SPATIAL_*` 环境变量和 Python CLI 参数分别覆盖；NOTE 还要求手工导出设备
  序列号并提示直接改脚本。因此用户前台 `adb devices` 能看到 B3110，不同后台环境仍可能
  走另一条 client/server/port 并误报无设备，无法从仓库配置复现。
- 本地 GUI 同样只隐式依赖当前 `DISPLAY` 和人工 XLaunch，没有统一声明 Windows 程序路径、
  是否允许自动启动及等待边界。全仓扫描确认正式代码没有其它 Windows executable 调用；
  PowerShell/`cmd.exe` 仍不属于正式运行入口。

### 修复

- 新增 Git 跟踪的 `spatialstudio.local.example.toml` 与精确忽略的
  `spatialstudio.local.toml`。受校验 schema 集中保存默认设备、ADB local/Windows 模式、
  Linux/Windows client 路径、host/port、Windows server 启停策略、X Server、模拟器 APK
  和等待时间；TOML 由 Python `tomllib` 解析，不作为 Shell 执行。
- 所有 Bash/Python 设备入口统一经过配置和 `adb-linux.sh`，删除散落端口/Windows 路径环境
  变量及 `--adb-server-port`；本地模拟器 GUI 通过 `xserver-linux.sh ensure` 复用或在显式
  授权后启动配置的 X Server。参考配置、README、三个 NOTE 和环境/脚本约定同步更新。

### 已验证

- 宿主配置测试 5/5 通过，覆盖参考 TOML、非法 mode、缺失配置复制提示、相对路径和隔离
  fake client 的 `local -P 5041` 路由；既有 fake-adb 测试软件部署回归通过。Shell 语法、
  Python 编译、实际 `DISPLAY=:0` 可达性与 Git ignore/tracked 状态检查均通过。
- 当前本机 config 使用 `adb.mode=windows`。`./scripts/adb-linux.sh devices -l` 与 Python
  `Adb.connect()` 均通过同一入口识别 `PB331XPGL6150039G / B3110`，不再依赖调用 shell
  预先导出的 ADB 环境变量。
- 完整 `build-linux.sh --skip-bootstrap` 通过 Rust/JVM、505 Gradle tasks、JNI 27/27、
  arm64/16K、APK 资产与模块边界。随后 Debug 同签名覆盖安装的默认 smoke 19.0 秒全绿，
  报告为 `tmp/smoke-device-20260829-174754/report.md`；没有卸载或数据重置，rootfs/overlay
  保持 `READY/20260815`，本轮未打开 Linux/PICO 测试窗口。

### 未证明 / 验证边界

- `adb.mode=local` 已由隔离 fake client 证明参数路由，未在本轮把 USB 从 Windows 转交 WSL
  后做第二次真机连接；X Server 已证明当前实例可复用，没有关闭用户正在使用的 VcXsrv 去
  触发 `auto_start=true`。这两项不影响本轮 Windows ADB 真机路径结论。
- 本轮没有运行 Release，也没有 PICO 画面或输入改动。Release 仍由用户按本分册既有命令
  构建/换装并跑静态 smoke；该 smoke 不验证本机 X Server，也不需要它。

## 媒体窗口四角与公开图形裁切闭环（2026-08-29）

### 失败现象与排查路径

- 用户在头显确认 SpatialStudio 媒体播放器四角仍为直角，与 Linux 应用已形成的
  12dp 透明外缘 + 8dp 内容小圆角不一致。共同 window bundle 已携带
  `contentCornerRadiusPx`，但 `MediaPlayerActivity` 只消费 `transparentEdgePx`，因此它是共同
  部署契约的缺失消费者，不是 PICO 对单个应用的特判。
- 2026-08-29 重新阅读 PICO OS 6 / Spatial SDK 6.0 官方
  [空间容器与状态](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_%E7%A9%BA%E9%97%B4%E5%AE%B9%E5%99%A8_%E4%BA%86%E8%A7%A3%E7%A9%BA%E9%97%B4%E5%AE%B9%E5%99%A8-%26-%E7%A9%BA%E9%97%B4%E7%8A%B6%E6%80%81.md)、
  [声明 WindowContainer](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_%E7%A9%BA%E9%97%B4%E5%AE%B9%E5%99%A8_%E7%AE%A1%E7%90%86-windowcontainer_%E5%A3%B0%E6%98%8E-windowcontainer.md)
  与[WindowContainer 生命周期](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_%E7%A9%BA%E9%97%B4%E5%AE%B9%E5%99%A8_%E7%AE%A1%E7%90%86-windowcontainer_%E7%AE%A1%E7%90%86-windowcontainer-%E7%9A%84%E7%94%9F%E5%91%BD%E5%91%A8%E6%9C%9F%E5%92%8C%E7%8A%B6%E6%80%81.md)：
  Planar WindowContainer 会按边界裁切内容，公开属性提供尺寸、resize 限制与材质，没有
  内容小圆角半径 API。PICO 资料因此支持保留透明 frame 的内容层方案，但不能
  代替 Android 子层裁切验证或头显最终光学观感。
- Android 官方 [`SurfaceView`](https://developer.android.com/reference/android/view/SurfaceView.html)
  与 Android 16 AOSP
  [`SurfaceView.java`](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android16-release/core/java/android/view/SurfaceView.java)
  显示：SurfaceView 是独立 Surface，真正的 SurfaceControl 圆角入口是隐藏
  `setCornerRadius()`；公开 View `clipToOutline` 不是对该底层 Surface 的可靠产品契约。
  不应通过 hidden API/反射绕过 Android 16 边界。

### 修复

- 媒体展示改为 `TextureView`，使 decoder 画面进入 HWUI View tree，同时保留
  Android `MediaPlayer` 与 QTI Codec2 硬解直接输出 Surface；没有改成软解，也没有
  引入 guest RGBA IPC。`SurfaceTexture.setDefaultBufferSize()` 仍只在媒体元数据变化时
  更新，窗口 resize 仍只改 fit-center 显示边界。
- `MediaPlayerActivity` 现消费 `contentCornerRadiusPx`，将同一圆角应用于内容容器和
  TextureView。首轮真机 View snapshot 显示仅靠 parent `clipToOutline` 时顶角已缩小、底部
  控制条仍为直角；最终在内容容器 `dispatchDraw()` 中使用同一 round-rect Path
  显式裁切所有子 View，保证上下左右对称。
- Debug 帧验证分成两类证据：`TextureView.getBitmap()` 提取 decoder 实际画面并与
  同时间点 reference 比较；View tree snapshot 反向检查透明外缘和内容四角 alpha。
  Android `PixelCopy(Window)` 在该 PICO 设备上不包含 TextureView 视频像素，因此不再把它
  误用为媒体实际帧证据。
- 正式媒体 Gate 不再调用 launcher/资源库；Linux checker 的 session 启停、出窗、抓图
  和收尾均改为显式 Debug `RuntimeProbeService`，只关闭本 Gate 创建的窗口/session。

### 已验证

- `check-window-contract.py` 通过：所有已注册的非 launcher Activity 都消费共同窗口契约。
  `:spatial-window-host:testDebugUnitTest` 与 `:app:testDebugUnitTest :app:assembleDebug` 通过；
  四角 alpha 分析含正/反单测。安装 APK SHA-256 为
  `04f70259fbba39d15e9ff4ea314e8fa5d6511619f5a6c71f21354dd677573171`。
- Debug APK 已同签名覆盖安装到 `PB331XPGL6150039G / B3110 / PICO OS 6.1.0`，未卸载、
  未清 app data/rootfs/Linux home。最终产品 Gate 报告为
  `tmp/media-player-20260829-185223/report.md`：固定 SHA-256 AVC 源经 `c2.qti.avc.decoder`
  硬解，播放/暂停/音量/seek/恢复、实际 TextureView 帧/reference、动态画面、
  destroy/create 后续播和新帧、HWUI TextureView 活跃、Linux checker 前后像素一致、
  Android 音频均通过。最终 1135 帧 / 18.779 秒，drop 0，audio underrun 0。
- 窗口 alpha 断言在 Surface 重建前后及稳态末均通过：外层四角和内容四角均为
  `0,0,0,0`。Gate 完成后设备窗口枚举为空，常亮设置已恢复，设备临时媒体、
  probe cache 和 checker 窗口已清理。

### 未证明 / 验证边界

- 上述像素证据证明 Android decoder 内容、View 裁切和透明 alpha，不包含 PICO Shared
  Space 最终光学合成。当前已安装 Debug 包的四角弧度、透明外缘与边缘黑色观感仍需
  用户在头显目视确认。
- 原 HEVC 固定源本轮在任何 ADB 动作前遇到上游 TLS `UNEXPECTED_EOF`，因此
  TextureView 新路径本轮用另一个固定 URL/SHA-256 的 AVC 1080p60 源验证；不改写既有
  SurfaceView 时期的 HEVC 60 秒数据，也不声称新路径已重跑 HEVC 长稳。
- 本轮未构建、安装或运行 Release；当前仓库没有正式
  `SpatialStudio/keystore/keystore.properties`。Release 静态 smoke 不包含 Debug Service，也不覆盖
  TextureView 实际帧、四角 alpha 或头显目视。

## Linux Back 显式能力路由（2026-08-29）

### 失败现象与排查路径

- Thunar 位于多级目录时，手柄 B/鼠标返回原本没有进入 guest；`KEYCODE_BACK` 被
  `LinuxKeycodes.isSystemKey` 拦为 Android 系统键，根 `LinuxContainerActivity` 随后进入
  `ON_PAUSE → ON_STOP → ON_DESTROY`，Host 再发送 `xdg_toplevel.close`。历史现场明确记录
  `initiator=host` / `toplevel_closed by=Host` / guest exit 0，因此不是 Thunar 崩溃或自行退出。
- 2026-08-29 读取的 PICO 中文官方索引仍声明 PICO OS 6 / Spatial SDK 6.0。官方
  [迁移 Android 应用](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_%E8%BF%81%E7%A7%BB-android-%E5%BA%94%E7%94%A8.md)
  要求空间应用显式实现 Back；
  [WindowContainer 生命周期](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_%E7%A9%BA%E9%97%B4%E5%AE%B9%E5%99%A8_%E7%AE%A1%E7%90%86-windowcontainer_%E7%AE%A1%E7%90%86-windowcontainer-%E7%9A%84%E7%94%9F%E5%91%A8%E6%9C%9F%E5%92%8C%E7%8A%B6%E6%80%81.md)
  证明关闭容器会进入上述销毁序列，但不定义 Linux guest 的返回协议。
- Wayland 键盘/指针事件是单向输入，没有客户端 handled/unhandled 回执。因而无法可靠实现
  “先投递，再根据未处理自动关闭”；超时、标题不变或像素不变都会误伤保存、对话框和内部
  状态操作。Thunar 4.20.9 上游则明确支持 Alt+Left 历史返回和鼠标按钮 8/9。
- 首轮修复的定向 Activity 探针只调用了 `dispatchKeyEvent`，因此虽然证明 guest
  Alt+Left 有效，却没有覆盖实体手柄的完整 PICO 输入链。用户随后在最终 Debug 包上实体
  复测仍看到窗口关闭。证据包
  `tmp/spatial-device-debug/20260829-214843-208747-collect/` 显示目标
  `win-56bdbabd-cbdd-4a5f-a945-5f9dd8ba4d0a` 以 `appId=thunar`、
  `backPolicy=history-alt-left` 打开；实体 B 在 `13:45:12.033556Z` 记录
  `back_navigation(source=key, route=history-alt-left)`，32 ms 后标题已从
  `LibreOffice-Demos - Thunar` 回到 `spatialdesktop - Thunar`，证明应用回退实际发生；
  但再过约 103 ms Activity 仍进入 `ON_PAUSE → ON_STOP → ON_DESTROY`。这排除了旧 APK、
  app-id 未匹配和 Thunar 未响应，根因是 Swan 对同一实体输入在 KeyEvent 后还执行了
  Android 平台 Back，而首轮实现没有注册该回调。
- 随后换用 Chromium 暴露了能力数据仍被错误绑在精选目录的问题：机制本身虽按能力值
  通用实现，但只有 Thunar 的精选条目声明 `history-alt-left`；脚本直接启动的 Chromium
  以 `appId=chromium, backPolicy=pico-system` 打开，Back 因而关闭了整个窗口。Chromium
  Linux 上游当前 accelerator table 明确把 `VKEY_BROWSER_BACK` 映射为 `IDC_BACK`：
  [accelerator_table.cc](https://chromium.googlesource.com/chromium/src.git/+/refs/heads/main/chrome/browser/ui/accelerator_table.cc)。
  这证明浏览器所需的是标准 Browser Back 语义，不是继续把 Alt+Left 或应用名条件硬塞进 Host。
- 第一版补齐 Chromium 后又发现一个跨窗口缺陷：默认 Mousepad 回退销毁当前 Activity 后，
  同一个 Swan/ADB Back 的迟到 KeyEvent/平台回调继续落到后方 Thunar，再继续到 Chromium，
  多个空间窗口在约 9 秒内依次消失。证据包
  `tmp/spatial-device-debug/20260829-231329-251193-collect/` 与
  `tmp/spatial-device-debug/20260829-231516-234297-collect/` 证明旧关联状态属于单 Activity，
  `onDestroy` 后已不存在；这不是三个应用分别崩溃，而是一次输入穿透 Activity 栈。

### 修复

- app catalog schema 2 的输入契约进一步与精选产品清单解耦：新增独立
  `input-capabilities.json`，目前以数据声明 Thunar=`history-alt-left`、
  Chromium=`history-browser-back`。desktop/user 显式声明优先于精选条目与共享注册表，
  全部缺失才回退 `pico-system`；能力注册本身不会把测试软件升级为精选应用。
- Host 新增 `history-browser-back` 通用语义并注入 Linux evdev `KEY_BROWSER_BACK=158`；
  `history-alt-left` 仍注入 Alt+Left。策略继续按 Wayland `app_id` 在窗口创建前查询并随
  bundle 冻结，但 `LinuxContainerActivity` 只按枚举分派，不含 Thunar、Chromium、GTK
  或浏览器名称条件。
- Back 关联器改为进程级 `BackInputCoordinator`。`KeyEvent.eventTime` 作为一次实体输入的
  稳定 token；同 token 即使在原 Activity 销毁数秒后落到另一 Activity 也只能认领一次，
  后续平台回调在 1 秒有界窗口内消费。新实体 Back 具有新的 eventTime，即使紧邻上次输入
  也可立即认领。`pico-system` 在自己持有的 release/平台回调上只 `finish()` 当前
  `LinuxContainerActivity`，不再重入会沿 Activity 栈继续分发的 dispatcher。
- `back_navigation` 结构化事件仅记录来源、策略和路由，不记录输入正文。
- 声明 guest 返回能力时，Android Mouse Back 映射 Linux evdev `BTN_SIDE`，未声明时走
  PICO 回退；Forward 映射 `BTN_EXTRA`。未知按钮返回 Android 分发，不再因
  `else -> BTN_LEFT` 伪造左键。

### 已验证

- `build-linux.sh --skip-bootstrap` 全绿：Rust/JVM、Debug/Release 编译、505 Gradle tasks、
  JNI 27/27、arm64/16K、APK 资产与模块边界均通过。catalog/窗口纯单测覆盖显式解析、未知
  默认回退、窗口 bundle 和 BTN_SIDE/BTN_EXTRA 映射。
- B3110 Debug 使用仅在验证期间存在的精确 windowId Back 探针调用真实
  `LinuxContainerActivity.dispatchKeyEvent`，不经过串流助手占用的全局 Android 焦点：
  Thunar `win-e82c5fae-40f2-49a3-bfc4-3965d66b45b0` 先从 `images` 点击 Up 到
  `SpatialStudioTestCases`，Back 后日志为 `route=history-alt-left`，标题恢复
  `images - Thunar`，同一 windowId 保持 `OPEN/surfaceValid=true`。前后 Surface SHA-256
  为 `8ef3a3f2…b6b78f26` 与 `81e2ff89…7db500f`，后者可见地址栏确为 `.../images/`。
- 未声明能力的 Mousepad `win-6b570d46-0fd0-4eb0-a29a-4d2d7d50f93a` 记录
  `route=pico-system`，随后窗口枚举为空；native 同时记录 `xdg_close_sent`、
  `initiator=host` 和 `toplevel_closed by=Host`，证明回退仍保留原 PICO 窗口行为。
- 定向探针已从源码删除。首轮 APK SHA-256
  `4c497eec8054b8200e87d6c8bb4bcefb98e3e5f586a3ca91005f1291162fd22f` 同签名覆盖安装，
  未卸载、未清 app data/rootfs/Linux home；默认 smoke
  `tmp/smoke-device-20260829-192008/report.md` 17.4 秒全绿，rootfs/overlay 保持
  `READY/20260815`。最终包不含临时 Back provider 方法。
- 用户实体复测提供首轮反证后，新增的平台回调关联器通过 Debug/Release JVM 单测；
  `build-linux.sh --skip-bootstrap` 全量 505 tasks 再次通过。最终 Debug APK SHA-256
  `d5de6208cab488119a4b19d1240f3910fa9fd39e14ad7d585511cbfe99a5832d` 已同签名覆盖
  安装，没有卸载或清除 app data/rootfs/Linux home；默认 smoke
  `tmp/smoke-device-20260829-223310/report.md` 29.0 秒全绿，rootfs/overlay 保持
  `READY/20260815`。
- 最终实体 Gate 的 Thunar `win-41151ff3-5a28-4511-a017-8fc29988770a` 先从
  `/home/spatialdesktop/` 点击 Up 到 `/home/`。用户用手柄连续复测时，每次实体 B 均记录
  一对 `source=key, route=history-alt-left` 与
  `source=platform-duplicate, route=history-alt-left`，两段间隔约 110～147 ms；同一
  windowId 持续 `OPEN/surfaceValid=true`，没有该窗口的 `ON_PAUSE/ON_STOP/ON_DESTROY`。
  最终 PixelCopy SHA-256 `b95cf5c4…363dd0ee` 可见地址栏回到
  `/home/spatialdesktop/`，证明 guest 回退、平台重复消费和容器保活同时成立。证据包为
  `tmp/spatial-device-debug/20260829-224809-057440-collect/`。
- 未声明能力的 Mousepad `win-a69fc1ae-51d6-43b2-8f04-ccc52698103b` 又以当前最终包
  复测默认分支：Android Back 依次记录 `source=key, route=pico-system` 与
  `source=platform, route=pico-system`，约 101 ms 后进入
  `ON_PAUSE → ON_STOP → ON_DESTROY`，窗口枚举为空，证明 callback 没有吞掉默认 PICO 回退。
- full smoke 跑了两轮。首轮
  `tmp/smoke-device-20260829-223822/report.md` 在无人保持前台时被 Android 16 以
  `app is in background` 拒绝后续 Service；失败残留的两个精确 GPU probe task 已移除。
  佩戴/前台条件下第二轮
  `tmp/smoke-device-20260829-224303/report.md` 通过 L1 路径、正常 close、自主 resize、
  双顶层、parent、popup、subsurface 和 stubborn close，结束后当前 Surface 为 0；报告仍因
  既有固定像素/方向 hash 与当前透明边缘画面不一致，以及末尾一次开闭循环未收敛而非全绿。
  这些失败不经过 Back，本轮没有借它们改写实体 Back Gate 的已验证结论，也没有扩大范围修复。
- Chromium 的实际同标签页历史已用三轮 Debug 真机闭环。第一轮
  `win-7348fbc3-eb26-42f5-9b44-57526d47d24f` 从新闻文章同标签页导航到 Example Domain，
  `history-browser-back` 后约 220 ms 回到原文章且保持同一 windowId；证据包为
  `tmp/spatial-device-debug/20260829-231127-534359-collect/`。最终安装包复测使用
  `win-759845e1-f5e0-4c9b-8e87-8d16aeabf4eb`：点击 Example Domain 的 Learn more 后标题为
  `Example Domains - Chromium`、Surface SHA-256 `4421095b…6ec02`；一次 Android Back
  在 `15:43:47.207572Z` 记录 `source=key, route=history-browser-back`，1.3 ms 后平台段记为
  `platform-duplicate`，再过约 32 ms 标题恢复 `Example Domain - Chromium`。窗口保持
  `OPEN/visibility=2/surfaceValid=true`，最终 SHA-256 `0e7dc2cf…9c1d`。证据包为
  `tmp/spatial-device-debug/20260829-234357-330752-collect/`。修正多来源显式 override 的
  合并优先级后，最终提交候选 APK 又以
  `win-716a9602-f1a7-4bd5-b3ce-a0a989cc7049` 重复同一路径：`15:53:11.235823Z`
  注入 Browser Back、1.2 ms 后平台段被消费、约 43 ms 后标题恢复，窗口仍为
  `OPEN/visibility=2/surfaceValid=true`；前后 SHA-256 为 `55a67cbb…b26077` 与
  `9baa7d8d…d1d6c`，证据包为
  `tmp/spatial-device-debug/20260829-235321-489242-collect/`。
- 跨 Activity 防穿透使用默认 GIMP + 后方 Chromium 验证：GIMP
  `win-93d99e3e-463f-426f-ad32-a5b331a1b379` 以 `pico-system` 打开，一次 Back 后进入
  `ON_PAUSE → ON_STOP → ON_DESTROY`；等待 12 秒后 GIMP 已消失，而 Chromium
  `win-86b722fb-2116-4b5f-a12b-970ffe31beb6` 仍为同一 `OPEN` 窗口。窗口快照和上下文分别为
  `tmp/spatial-device-debug/20260829-232508-131238-windows/` 与
  `tmp/spatial-device-debug/20260829-232508-494844-collect/`。这覆盖默认策略关闭当前窗口后
  不再把同一输入传给后方 guest 策略窗口。
- 最终代码的全量 `build-linux.sh --skip-bootstrap` 通过 505 Gradle tasks、全部 Rust/JVM
  测试、JNI 27/27、arm64/16K 与资产/模块边界。最终 Debug APK SHA-256 为
  `6f7e30ffa77b1e4415082b381db9e303f4f74981bcedc61f3baf00e9e1137f29`，同签名覆盖安装，
  未清 app data、rootfs 或 Linux home；默认 smoke
  `tmp/smoke-device-20260829-235154/report.md` 17.9 秒全绿，rootfs/overlay 保持
  `READY/20260815`。
- `--full` 的旧 `monkey` 启动在 Swan 上只接收 LAUNCHER 事件却未恢复应用，Android 16
  随后以 `app is in background uid null` 拒绝 Debug Service；设备入口改为显式
  `LaunchActivity` 后，`tmp/smoke-device-20260829-233654/report.md` 实际跑完 321.3 秒矩阵。
  Smithay session、Turnip/Zink L1、客户端自主 resize、双顶层、parent、popup、subsurface、
  stubborn close 均通过；整体仍因既有固定像素/方向 hash 与三次开闭循环中三窗未收敛失败，
  因而本轮不把 full smoke 写成全绿，也不把这些不经过 Back 的失败归因到返回修复。

### 未证明 / 验证边界

- 手柄 B 的最终实体输入、guest 历史回退、平台第二段消费和窗口保活均已闭环；默认
  `pico-system` 分支使用 Android `input keyevent` 验证，没有冒充第二种实体硬件样本。
- 上述实体手柄闭环发生在进程级跨 Activity 关联器落地前；关联器最终包已用 Android Back
  完成 Chromium 同窗回退与 GIMP→Chromium 防穿透，但尚未由用户在最终包上再次按实体 B。
- PICO Shared Space 的 ADB 全局 Back 命中并不稳定：最终 Chromium 之后启动的 Mousepad
  `win-73149f86-8412-4d06-98fb-e2bb8644a330` 虽显示 `visibility=2`，该次
  `input keyevent 4` 没有产生任何 `back_navigation`，等待 12 秒窗口仍在；证据包为
  `tmp/spatial-device-debug/20260829-234438-648461-collect/`。这次样本只证明“没有投递”，
  不能算默认回退通过或失败；默认策略结论使用上文确实记录了 Back 的 GIMP 样本。
- 按钮 8/9 映射已过 JVM 单测，但本轮没有实体鼠标 Back/Forward 真机事件样本。应用声明
  guest 历史策略却在当前页面没有历史时可以无可见变化；设计上仍视为应用已拥有该语义，
  不以无变化自动关闭。
- 本轮未安装或运行 Release。用户需用正式 keystore 构建/换装并跑静态 Release smoke；
  该 smoke 不覆盖实体 B/鼠标侧键或头显画面。

## 2026-09-03 看见即 16 ms / 删除 managed mpv sw-WSI

设备 PB331XPGL6150029G / B3110。同签名覆盖安装 Debug APK
`081cd4127bef694faa4b2d00056a75f2d65949e2cf7fd9706d7631813d43f9d6`，未
`--allow-data-reset`。会话 `s-f4ce5902-ea17-4083-9603-1cf5cd291f53`。
Visible=Focused：`default_visible_pace_ms` 与 JNI `visiblePaceMs` 默认 16；
`recomputeVisibility` 仍是 Focused=2 / Sighted=1 / Hidden=0，没有把 Sighted
报成 Focused。安装后 `files/linux/20260815/rootfs/usr/local/bin/mpv` 不存在；
`~/.config/mpv/mpv.conf` 七键不变，注释改为 guest 无 VAAPI/v4l2/MediaCodec。
复测 argv0 一律 `/usr/bin/mpv`，夹具
`/home/spatialdesktop/mpv-opt/2100x1000-{30,60}.mp4`（testsrc2，12 s）。

### 2100×1000@30

| 试验 | 窗口 | drop | max_abs_avsync | desync OSD | `frame_presented.path` | L1 Gate |
|---|---|---|---|---|---|---|
| Sighted（mpv + foot 抢焦点） | `win-2dfcffeb-…` vis 2→1，foot vis 2 | eof `frame_drop_count=0`，max/OSD=1 / (30×11.633 s) ≈ **0.29%** | 0.004282 | 无 | mpv **L1 360**；foot L0 11 | `unique_rows=5 unique_columns=5` ×4 |
| Focused（仅 mpv） | `win-ee8c8246-…` vis 2→1→0（与改前 L0/L1 基线相同） | 0 / (30×11.6 s) = **0%** | 0.002233 | 无 | **L1 361** | 同上 5×5 |
| decode-only `--vo=null --ao=null --untimed` | 无窗 | — | 0 | — | — | `realtime_s=1.4090` / 12 s ≈ **8.52×** ≥ 4× |

30 fps 达标：Sighted 10 s 内无 desync OSD，drop < 5%，`max_abs_avsync < 0.1`，
路径 L1 且二维。证据：`tmp/mpv-opt/retest/`（session-output、native JSONL delta、
`summary.json`）。

### 2100×1000@60 Focused

- 窗口 `win-70af1ad3-…`；`frame_presented.path=L1` 564 帧；L1 Gate 与 PixelCopy
  PNG `tmp/mpv-opt/retest/focused60/focused60-l1-20260903T131057Z.png` 均为
  2100×1000、`unique_rows=5 unique_columns=5`（非竖线）。
- lua `max_frame_drop_count=156`，OSD `Dropped: 158`，`time_pos=11.766667` →
  **22.1% / 22.4%**（≥ 20% 停改阈值）。eof `frame_drop_count=0` 是 mpv 收尾清零，
  不以它判通过。
- `max_abs_avsync=0.010203`，**无** `Audio/Video desynchronisation detected!`。
  靠丢帧保住 A-V，不是 compositor 跟得上 2100×1000@60。

### 结论 / 停改

guest Wayland（Turnip dma-buf → L1 upload）达不到 2100×1000@60 的像素速率。
本地文件继续走应用中心 host `:media-bridge` 硬解。本轮不再改 AHB、L2、PRoot、
autofit、`waylandEnv`、全局 `MESA_VK_WSI_DEBUG=sw`，也不按 `app_id=="mpv"` 分支。
1080p60 零丢帧仍只承诺 host 媒体窗。

## 2026-09-06 初始主机环境与可选测试软件部署 v6

### 目标、环境与停止线

- 目标等级是**候选/测试供给**：按 README 完成不依赖模拟器的 WSL/Linux 工具链、ADB、
  Debug APK、rootfs/overlay 和显式可选 Linux 软件安装；包安装成功不升级应用兼容状态。
- 宿主为 Ubuntu 26.04 x86_64 / WSL2。根目录本机配置校验通过，使用
  `adb.mode=windows` 与项目内 Linux adb client；同一入口识别 B3110
  `PB331XPGL6150039G`。项目内 Android SDK Platform 36、NDK 29、JDK 21、Rust/Zig/Meson
  入口均由 `bootstrap-ubuntu-linux.sh` 成功校验/准备。没有安装或启动 PICO Emulator、
  Spatial Editor、本地 QEMU/Weston 或 Windows X Server。
- 成功证据是完整签名 `pacman -Syu --needed` 返回 0，全部包、真实二进制、测试 wrapper
  和 v6 marker 后置条件通过，重复入口幂等跳过网络事务，最后默认 Debug smoke 仍全绿。
  三次有界重试后仍失败即停止；不以关闭签名、单独 `-Sy`、降级包或 partial upgrade 绕过。

### 失败现象与排查路径

- 首次 Debug 安装遇到既有不同签名 APK，按长期授权卸载重装，明确清除了应用 data、旧
  rootfs 和 Linux home；随后默认 smoke 已把 rootfs/overlay 恢复为 `READY/20260815`。
- 可选软件配方 v5 首次事务初始化 Arch Linux ARM keyring 后，数据库列出
  `chromium 151.0.7922.137-1`、`libreoffice-fresh 26.2.5-3`、`linux-aarch64 7.2-2`，
  但南京大学、北外、哈工大及两个官方台湾回退源对这些文件均返回 404。pacman 在下载阶段
  中止，未提交半升级。
- 主机只读探测确认 GeoIP 官方源和台湾目录已经提供更新的 LibreOffice 26.8 包；Phase 3
  分册又已记录同一 pacman mtime 陷阱：滚动期间取得的旧 sync db 本地时间可新于镜像
  `Last-Modified`，后续条件下载会永久复用已经指向被清理包的数据库。当前测试软件部署器
  只初始化 keyring，没有执行既定的“重写 mirrorlist + 删除 sync db + 有界重试”恢复链。

### 修复与已验证

- 显式测试软件配方升级为 v6。每次需要联网事务时先原子重写项目受管五源 mirrorlist；
  每轮只删除 `/var/lib/pacman/sync` 下的 `.db`/签名/part 文件，不删除
  `/var/lib/pacman/local` 或包缓存；随后执行带 `--disable-download-timeout` 的完整签名
  `-Syu --needed`，最多三次、间隔 30 秒。测试专用包与 Glycin wrapper 仍不进入 APK
  默认 rootfs，device 分支仍只走结构化 Debug Service，不启动 Activity/窗口或广播。
- 主机 `bash -n`、fake-adb 部署回归与 `git diff --check` 通过。首次真实 v6 事务完成包
  integrity/file-conflict/disk-space 检查和全部 23 个 post-transaction hooks；PRoot 下
  systemd 与 `/sys` 探测警告没有改变最终返回码，initramfs、locale 与桌面缓存均生成成功。
- B3110 最终 marker 为 `status=ready, exit_code=0, provision_version=6`。后置条件记录：
  mpv `0.41.0-6`、imv `5.0.1-2`、Chromium `152.0.7977.75-1`、Thunar `4.20.9-1`、
  Mousepad `0.7.0-1`、GIMP `3.2.4-2`、LibreOffice Fresh `26.8.0-2`、中文包
  `26.8.0-1`、GTK3 `3.24.52-1`、Glycin `2.1.5-2` 与三套字体；真实二进制和全部受管
  wrapper 均由 `ready()` 复核。第二次 device 入口约 3 秒返回 `already-ready`，没有重入
  pacman。
- 本地主机完整 Debug Gate 在安装前已通过：Gradle 505 tasks、Rust/JVM tests、JNI
  27/27、AArch64/16 KiB、arm64-only、APK 资产与模块边界均绿。换装恢复后的两次默认
  smoke 均通过；最终报告为 `tmp/smoke-device-20260906-162421/report.md`，targetSdk 36、
  arm64-only、Debug receiver、离线 guest-base、rootfs/overlay `READY/20260815` 全部 PASS，
  smoke 本身未运行 pacman，且未执行 `--full` GPU/窗口矩阵。

### 未证明与清理

- 本轮没有启动这些滚动后版本的 GUI。既有 Thunar/Mousepad/GIMP/Chromium/LibreOffice
  真机功能证据属于分册中记录的旧精确版本，不能自动外推到 Chromium 152、LibreOffice
  26.8 或 mpv 新包 revision；新版窗口、输入、音频、文件往返、PixelCopy 和头显目视均
  未重新验证。候选测试供给保持显式安装状态，没有提升为新的“已验证/精选/Release 候选”。
- 未安装或运行 Release。正式 keystore 存在后仍由用户构建
  `assembleRelease test testDebugUnitTest checkModuleBoundaries`，再执行
  `./scripts/install-linux.sh --configuration Release --allow-data-reset` 与
  `./scripts/smoke-device-linux.sh --configuration Release --allow-data-reset`；静态 smoke 只
  断言非 DEBUGGABLE、无 probe receiver/service，不覆盖上述 GUI 或头显体验。
- host/device 两次 provision 报告保存在 gitignored `tmp/`；ADB staging 脚本由 trap 删除。
  可选软件、wrapper 和 marker 按任务目标保留在新的持久 rootfs。签名换装前被清除的旧
  app data/rootfs/Linux home 不可恢复；当前 rootfs 和测试软件已经重建，本地
  `test-cases/`/`test-cases-source/` 六类固定样例原样保留。

## 清理

- overlay / Mesa / rootfs 资产 gitignored，不提交。
- 不把设备 Syu 后的 rootfs 拷回仓库。

## 2026-09-05 Host libmpv 与通用 Guest 性能分开复核

### 范围、环境与失败现象

PICO Swan B3110、Android 16/API 36、PICO OS 6.1.0，Debug arm64；rootfs
20260815、Mesa 26.1.6（0001/0002）、Smithay 0.7.0、Guest mpv 0.41.0。
Host renderer 为 vendor Adreno 840/OpenGL ES 3.2。安装均保留数据，没有卸载/reset。

用户报告 Linux home 的洛天依视频播放卡顿，放大更明显；只读 ffprobe 确认
H.264/yuv420p、2100×1000、60/1 fps、105.316667 秒。历史窗口记录的 appId=mpv、
initialSize=2100x1000，属于 Guest Linux 窗口，不是 Host 媒体窗口。
当前窗口始终重新枚举，未用历史 windowId 作为操作目标。用户目标是 2560×1440@60，
并再次要求优先共享架构改进；Host libmpv 不会自动拦截其它播放器。

### Host 引擎：已实现与已验证

- Debug 使用 Host libmpv 0.41.0 + FFmpeg 9.0.1；MediaCodec 与 FFmpeg 软件解码
  共用 Android GL/TextureView，不跨 Wayland 搬未压缩像素。framework 仅作可观测的
  初始化回退，重建锁定引擎；Release 暂留 framework，不打包 libmpv 库。
- 版本 2 类型命令增加速度、画质、音轨和受控字幕。单所有者线程处理 I/O/原生事件/
  销毁；producer 停止后才释放 SurfaceTexture，重建保留播放意图和设置。
- 固定 AVC 1080p60（SHA-256 `badb5340b91a89f7b9910dc42f507bb2afdf857e054012c100d56ea3bde775a6`）
  20 秒请求的两轮 Debug Gate 均通过：分别 23.169 秒/1398 Texture 更新、23.094 秒/
  1392 更新，mpv drop=0、音频 underrun=0；后者有 Linux checker 共存。
  控制、实际帧/reference、圆角、动态画面、Surface 重建通过。
  QTI AVC 实例记录与 MediaCodec API 分开核验，不以 API 名冒充硬件名称。
- 640×360@30 MPEG-4/AAC 合成流证明 FFMPEG_SOFTWARE、hwdecApi=no、错误 0；
  外置中英文 SRT、1.5 倍速度、QUALITY、暂停 5000 ms 后 generation 1→2 重建恢复通过。
  非 16:9 的 2100×1000@30 也完成同类状态/geometry 验证。
- 主机相关 Gradle 单测、窗口共同契约检查与 4 项 Python 自动化回归通过；
  原生 arm64/16 KiB LOAD、禁用脚本/GPL/network 的构建配置已核验。
  公开分发所需对应源码/重链接材料和许可审计仍须完成。

失败记录不删除：`media-player-20260905-151305` 在控制/画面之后因 logcat 非 UTF-8
字节解码失败；改为保留 raw 二进制、只在解析 ASCII 指标时替换非法字符，随后共存轮通过。
早期暂停重建探针返回空结果却被临时脚本误算成功，已废弃该结论；修正为空即失败，并以
新 nonce/进程身份取得真实 generation 变化后才计通过。滚转日志跨启动 monotonic 排序
曾让新窗口被误判超时，open 脚本改按新 windowId/mediaId 关联。HEVC 固定长流下载
多次中断，部分文件不能作为合法样本；新 libmpv 的 HEVC 60 秒 Gate 未跑。

原始 Host 证据在 `tmp/media-player-20260905-151009/`、`-151305/`、`-151724/`，
兼容状态证据在 `tmp/media-libmpv-compat-evidence-1788593520/`、`-1788593679/`。
这些是 Debug/短时或功能证据，不继承旧 MediaPlayer 的 HEVC 60 秒/长稳成绩。

### Guest 排查：共享调度与 L1 搬运

使用既有 12 秒 2100×1000@60 testsrc2/H.264/AAC 夹具，结构化 LAUNCH_ARGV，
只改窗口尺寸或候选代码。播放器仍为 `/usr/bin/mpv`、gpu-next/Vulkan、hwdec=no、L1。
首轮因项目不在前台被 Android 拒绝启动 Service；显式启动项目入口后重试，失败轮不计成绩。

|改动/尺寸|Host 提交次/秒|mpv 最大 VO drop|upload P50/P95 ms|
|---|---:|---:|---:|
|修前 2100×1000|45.90|158|2 / 5|
|修前放大 2940×1400|44.60|178|4 / 7|
|仅 callback 修正 2100×1000|54.24|61|2 / 5|
|仅 callback 修正 2940×1400|52.08|87|4 / 7|
|callback + stride 2100×1000|53.71|66|1 / 3|
|callback + stride 2940×1400|53.58|68|3 / 5|
|额外诊断 `wayland-internal-vsync=no`，2100×1000|59.82|2|2 / 3|
|额外诊断 Vulkan FIFO，2100×1000|55.20|55|1 / 3|

这些是单轮探索性 A/B，不是三样本 standard 或最终显示 fps。Host 数字来自同一新
windowId 的 `frame_presented` 事件间隔，表示完成 swap 提交，不保证每帧被 PICO 显示。
毫秒字段有截断，draw=0 不等于 GPU 无成本。所有这些样本 decoder drop=0，
但不能仅靠这一项断言解码无瓶颈。原始数据在 `tmp/guest-video-review/`，包括运行前后
日志、session output、power；不公开用户带查询串的源文件名。
这些早期 A/B 的第 7 秒读取了一次大段日志，可能扰动测试；后续探索改为 EOF 后
统一取证、不在稳态中读日志。不能把带观察开销和不带观察开销的数字当严格性能排名。

修复内容：

1. callback 原先从每次 commit 重新等至少 16 ms，且定时器每 16 ms 检查，done
   后还可能等下一轮才 flush。改为连续 pacing tick、绝对定时器相位、迟到跳周期、
   done 后立即 flush；隐藏仍 hold，多 surface callback 不覆盖。纯模型新增 4 项测试，
   window-model 共 55 项通过，其余可在主机运行的 Rust workspace 测试通过。
2. 2100 宽 buffer 实际每行 8448 字节，旧路径每帧分配 Vec 并逐行压紧，再纹理上传。
   Smithay 补丁 0004 增加显式 pixel stride 的更新入口，沿用原同步/格式转换和状态恢复；
   L1 复用纹理直接读取 padded rows，首次分配及非整像素 stride 保留兼容路径。
   这是少一次 CPU 分配/复制，不是 L2/零拷贝。约 1 ms 上传收益不能夸大为稳定帧率收益。
3. 标准 xdg suspended 通知已覆盖 root/embedded child、隐藏/恢复及 parent 改变的
   同步。旧 mpv auto 额外等待与协议缺口有关；诊断参数不写入产品配置。

新生成的 2560×1440@60 H.264/AAC 65 秒夹具，先做前 12 秒默认路径对照：
仅 callback 修正版 54.45 次/秒、VO drop=58、decoder drop=0。实际用户视频前 12 秒
仅 callback 修正版 52.69 次/秒、VO drop=88。两者均未达到用户目标。

### 通用呈现时间戳最小实验

问题：能否用真实 Host 呈现时刻实现标准 presentation feedback，而不是给 mpv 特判？
停止线：有界查询真实 PICO Window Surface 的少量 frame ID，区分 queue/render/latch/
display；没有有效 display 时间，不宣称已打通真实 presentation-time。

能力报告包含 `EGL_ANDROID_get_frame_timestamps`，实际 Surface 也声明支持四种查询。
启用成功后两个 frame ID 的查询成功：queue/render/latch 都为正值，display-present
均为 `EGL_TIMESTAMP_INVALID_ANDROID (-1)`；第三次查询本身失败，不能算有效时间戳。
因此“扩展存在”不能推导该空间 Surface 能提供最终显示完成时刻。没有发布虚假的
`wp_presentation`/`wp_fifo` 能力来诱导 mpv 换分支。原始记录：
`tmp/guest-video-review/timing-probe/`。64 帧有界临时源码已移除，已装回无探针包。

依据：[Wayland frame](https://wayland.freedesktop.org/docs/html/apa.html#protocol-spec-wl_surface-request-frame)、
[mpv 0.41 Wayland Vulkan](https://github.com/mpv-player/mpv/blob/v0.41.0/video/out/vulkan/context_wayland.c)、
[EGL 时间戳规范](https://raw.githubusercontent.com/KhronosGroup/EGL-Registry/main/extensions/ANDROID/EGL_ANDROID_get_frame_timestamps.txt)、
[presentation-time v2](https://raw.githubusercontent.com/wayland-mirror/wayland-protocols/main/stable/presentation-time/presentation-time.xml)。
访问日期 2026-09-05；协议描述与真机时间戳证据分开，未把 latch 冒充出光时间。

### 尚未证明、复测与清理

最终无时间戳探针 Debug 的共享改动（本地提交 `f279f96`）已通过
`smoke-device-linux.sh --configuration Debug --full --quick --loop-count 1`：
G3/G5、L1 像素、客户端 resize、parent/popup/subsurface、正常关闭和关闭升级全绿，
102.9 秒；报告 `tmp/smoke-device-20260905-165827/report.md`。
60 秒 1440p60 的额外 no-wait 诊断取得 3597 个 Host 提交、59.81 次/秒、VO drop=3、
decoder drop=0，不能升级为默认路径或零丢帧 Gate。实际 2560×1440 Surface 截图已检查：
二维 testsrc2 内容、方向、比例和小圆角正常，无黑帧/竖条；截图只证明 Android Surface。
证据 `tmp/guest-video-review/final-1440-nowait/`、
`tmp/spatial-device-debug/20260905-165503-289589-capture/`。本轮未删除用户文件。

随后尝试按周期合并普通 root-window 重绘：commit 只更新状态/标记 dirty，tick
每 root 最多渲染一次，首帧/resize/readback 仍即时。纯模型新增 3 项测试通过，
但真机默认 2100×1000@60 只有 50.13 次/秒、VO drop=116，比上一版倒退。
因此完整撤回此未提交实验（包括 3 项只属于实验的测试），保留原始
`tmp/guest-video-review/coalesced-2100/`。设备恢复至 `f279f96` 的产品代码；
不能把“合成次数减少”直接当成低延迟/流畅的证据。

### 第二轮：错过 tick 的等待与热状态干扰

恢复包的合成视频 `WAYLAND_DEBUG=client` 有界诊断中，同步往返 477 个样本
P50/P95 为 0.196/0.619 ms；frame done 间隔 473 个样本 P50/P95 为
16.045/32.018 ms，75 个间隔超过 24 ms。日志是截取到的协议片段，不称完整播放跟踪，
开启 trace 的播放不能作为无观察开销的性能基线。

代码复核发现：timer 遇到空 callback 队列后，稍晚抵达的 commit 只能等下一个 tick，
即使此窗口根本没有使用当前 tick 的发送额度。修正为 timer/commit 共用每窗口额度：
迟到 commit 可消费当前尚未使用的 tick，但同一 tick 不可重复发送；Hidden 仍 hold，
慢可见性档位仍节流，不修改 mpv 配置、不改变 buffer release/fence，也不发布虚假
presentation-time。新增两项纯调度测试，window-model 共 57 项通过。

|同一 12 秒 2100×1000@60、默认配置|Host 提交次/秒（三轮）|最大 VO drop（三轮）|
|---|---|---|
|修前 `unused-tick-before-a/b/c`|54.76 / 54.23 / 54.93|54 / 60 / 59|
|修后 `unused-tick-after-a/b/c`|58.51 / 57.48 / 56.80|19 / 20 / 38|
|另试上传前发回调 `pipelined-tick-a/b/c`|55.86 / 55.43 / 55.21|51 / 53 / 57|

前两组三轮没有 Hidden 插入；后一组 c 有 113 ms Hidden，不能把其全部丢帧归因于代码。
上传前回调未证明优于上传后的版本，已经撤回，最终仅保留可消费未用 tick 的修正。
这些仍是探索性三轮而非冻结 standard Gate：未逐轮匹配初始热状态/高质量环境，
不据此承诺固定提升百分比。

后续同一保留版的复测暴露显著波动，全部保留：2100×1000 短测仅 32.13 次/秒/
drop=314（并出现音频 underrun），放大 2940×1400 为 45.61/drop=174，用户原视频
前 12 秒为 52.43/drop=96；默认 2560×1440@60 的 60 秒为 3047 次提交、
50.63 次/秒、drop=549。最后一轮普通 2100 短测又为 56.66/drop=31。
这些波动轮的播放区间没有 Hidden；decoder drop 均为 0，但这不能证明所有软解负载无影响。

此后只读现场检查：本项目当前窗口列表为空，系统 `Thermal Status: 3`，
HAL 实时 skin 约 49.1～49.3°C，`cpu-cluster0` cooling state=8；PICO spatial runtime、
透视/跟踪等系统进程仍有较多 CPU 活动。Android 定义状态 3 为严重温控降载、可明显影响
体验（[PowerManager](https://developer.android.com/reference/android/os/PowerManager#THERMAL_STATUS_SEVERE)）。
不能用 cached temperature 当实时值，也不能把事后快照推回每一轮并宣称所有异常都由温控导致。
记录：`tmp/guest-video-review/thermal-after-final.txt`、`load-after-final.txt`。

末次 trace 有 1.82 秒及 0.629 秒 Hidden，与暂停 callback 的长间隔相符；它不适合
与修前 trace 比整体帧率。只证明可见性状态确实改变过，隐藏后的 CPU 降载仍需专项计量。
原始记录在 `tmp/guest-video-review/unused-tick-*`、`pipelined-tick-*`，汇总
`callback-matrix-summary.txt`。不改系统温控、不关闭用户其它应用。

用户随后明确：后半段开始实际办公并串流电脑，不再是头显仅亮屏。这个场景是必须达到
1440p60 的产品目标，不能作为应当排除的“测试干扰”。失败数字保留为办公共存场景未达标；
早期单窗口与后期办公场景不能直接算代码提升百分比。用户报告原生 Android 播放在同场景
流畅，属于用户体验证据，尚非同源同长度自动对照。后续测试保持用户办公应用，不以清空
其它 PICO 窗口、降低场景质量或禁用温控换取 Gate。

下一步补齐可追溯的办公串流共存基线，再细分 L1 的 fence、mmap/munmap、
纹理上传和 Surface swap 时间；优先验证有内存预算和销毁回收的映射复用，之后才决定
是否拆分协议线程与渲染线程。Host-owned buffer PoC 继续独立，不把当前 L1 标为零拷贝。

保留版已通过完整 Debug `--full --quick --loop-count 1` 功能回归，107.4 秒：
Vulkan/Turnip 与 OpenGL/Zink L1、方向像素、客户端 resize、同 client 多窗口、
parent/popup/subsurface、正常关闭与升级关闭全绿。报告
`tmp/smoke-device-20260905-222332/report.md`；主机可运行 Rust workspace、57 项
window-model、Gradle Debug 单测/模块边界及共享窗口契约检查通过。另从锁定 Smithay
commit 导出干净树，0001～0004 连续应用两次通过（不改现存 submodule 工作区）。
这些是功能/可重放验证，不是温控下性能达标证明；所有 Debug 安装均保留数据。

### 本轮未证明与用户复测

2026-09-06 追加定位（不升级 Gate）：L1 微秒级分段计时已加入现有 DEBUG
`frame_presented`，不改变上传、fence 或 buffer release。较慢的 30 秒 1440p60 样本
`office-stage-1440` 只有 1050 次提交，其中 829 帧更新纹理、4 帧首次分配，
217 帧没有上传（215 帧 fence wait 超过 5 ms，走 hold）。成功更新帧的平均
纹理 API 墙钟耗时 3042.4 µs、mmap 56.6 µs、munmap 73.5 µs、CPU sync 8.3 µs；
这些不是 GPU 执行时长，也不能把成功更新帧统计套到被 hold 的帧上。

恢复额度后的 `office-cpu-1440-retry` 为 30 秒、1795 次提交/59.57 次每秒、VO drop=5，
但仍有 68 帧 fence wait 超过 5 ms 且没有新上传；因此提交接近 60 不等于实际 60 张新画面。
用户确认此时**只是亮屏**，目录名 office 不构成办公共存证据。该轮同时采样本项目 UID
线程约 6.26 秒：PRoot 约占一个 CPU 的 4.95%，七个 H.264 解码线程合计约 35.9%；
不能仅凭此样本说 PRoot/软件解码在所有负载下都不是瓶颈。CPU 采样只记录线程名称与
计数，不读取 argv；首版 `/proc/uptime` 读取/解析失败未出结果，改用两次 ADB 读取的
宿主 monotonic 中点估算区间。第一次启动因应用在后台被 Android 拒绝，打开项目入口后
重试，不 force-stop 其它应用。原始 CPU 记录在同名前缀 `-cpu/`。

下一项有界实验：参考锁定 Smithay 0.7.0 的 Anvil pre-commit hook 与
`Dmabuf::generate_blocker(Interest::READ)`，让 acquire fence 通过 calloop 异步唤醒
提交，而不是进入共享协议/输入线程后等满 5 ms 再 hold。必须限制待处理数量、销毁后
回收事件源，保留原 L1 fence 兜底及像素正确性，不能用无条件释放 blocker 冒充 GPU 就绪。
依据：[Smithay v0.7.0 Anvil](https://github.com/Smithay/smithay/blob/v0.7.0/anvil/src/shell/mod.rs)、
[内核 dma-buf 同步](https://docs.kernel.org/driver-api/dma-buf.html)。如果未减少 hold 或出现
窗口/关闭回归则撤回；办公串流场景尚需用户实际使用时重新验证。

- 2560×1440@60 零丢帧、放大后的同等体验、三轮可重复长稳、其它 PICO 窗口与高质量
  环境共存、热/功耗和头显最终目视仍未通过。当前不把“关闭某次等待接近 60”提升为发布承诺。
- G3/G5 和像素回归已通过；真实播放器消费 suspended 后的隐藏降载/恢复仍待专项验证。Host 新引擎完整
  HEVC/损坏流/多音轨/旋转矩阵仍未完成。不能把本节短样本升级为 Phase 6 完成。
- Release 由用户执行，须正式 keystore：在仓库根先执行
  `source scripts/lib/linux-common.sh`、`configure_java_proxy`，再进入 `SpatialStudio` 执行
  `GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew assembleRelease --console=plain`，
  回仓库根执行 `bash scripts/install-linux.sh --configuration Release --allow-data-reset` 和
  `bash scripts/smoke-device-linux.sh --configuration Release`。切换签名会卸载并清应用数据/
  rootfs/home，先备份；重装后须恢复 rootfs/overlay。该 Release smoke 只检查无 probe receiver、
  非 DEBUGGABLE 等静态项，不覆盖实际视频像素、性能、声画同步、字幕、空间缩放与光学体验。
- 测试创建的窗口随 12 秒 EOF 退出；未关闭用户其它应用。临时生成的媒体/字幕/脚本在
  私有 `linux/home/mpv-opt/`，最终证据整理后精确删除本轮 review 文件，不能删除用户视频
  或既有 2100×1000 夹具。下载失败的 HEVC `.part` 不是有效资产；原始证据留项目 gitignored
  `tmp/`，不提交像素、私人路径或下载文件。

## 2026-09-06：办公共存、焦点、控制栏与预热线索

### 问题与环境

区分通用 L1 同步停顿、PICO 焦点策略、Guest 控制栏渲染与冷启动；不因用户离开办公
就把后续亮屏成绩升级为办公 Gate。设备仍为本分册 B3110 / Android 16 / PICO OS 6.1.0，
APK 的 Spatial BOM 为 6.0.0；Guest mpv 0.41.0、gpu-next/Vulkan/Turnip、软件解码、
2560×1440@60 固定本地合成素材，保留默认同步、用户缓存与其它应用。仅 Debug。

2026-09-06 读取 PICO 官方 OS 6.1 语料：网页读取部分 Markdown 失败后，经有界 curl
读取全球英文原文，不把动态语料入库。官方说明高负载时会主动限制非焦点 WindowContainer
帧率，并将 isSighted 定义为视野内存在可见像素，不是眼动注视；这不能证明本固件的精确
限速值、五六秒恢复延迟或任意 Surface 都遵循同一条路径。

- [PICO 性能瓶颈排查](https://developer.picoxr.com/llmstxt/document/spatial/en/spatial-sdk_performance-%26-debugging_troubleshoot-common-bottlenecks-and-issues.md)
- [容器生命周期与状态](https://developer.picoxr.com/llmstxt/document/spatial/en/spatial-sdk_spatial-container_manage-windowcontainers_manage-the-lifecycle-and-state-of-a-windowcontainer.md)

### 失败实验：pre-commit acquire blocker

用户确认办公后的 30 秒修前样本为 1579 次提交/52.49 次每秒、VO drop=220、decoder
drop=0；143 帧无上传，其中 141 帧 fence wait ≥5 ms。成功刷新帧平均 texture API
2456.8 µs、mmap 73.6 µs、munmap 56.1 µs，直接 mmap/munmap 不是主要墙钟成本。

候选参考 Smithay 0.7 Anvil：pre-commit hook 安装 READ DmabufBlocker + calloop source，
限制总数/每客户端数并在 surface 销毁后取消。两轮 30 秒办公样本分别为
1045 次提交/34.89 次每秒/drop=752、777/25.82/drop=1016；5 ms hold 均降到 0，
但整体播放没有改善，异步等待捕捉到数十毫秒完成延迟。两轮均没有 Hidden，第一轮有
Visible/Focused 变化。系统负载未冻结，不能给这些数字计算纯代码回归百分比，但它们
已不足以保留该候选。全量阻塞 commit 还会把 frame permission 排在 GPU 完成之后，
存在串行化风险；下一代方案须分开提交状态、绘制许可与实际 buffer 就绪，不能只搬走
5 ms poll 就认定成功。候选源码已删除，未进入提交；另一种仅监听最新 buffer 后重绘的
草稿也未部署，不能记为已验证优化。

原始记录：`tmp/guest-video-review/office-confirmed-before-acquire/`、
`office-acquire-read-1440/`、`office-acquire-read-repeat/`。

### 已实现：原始空间状态诊断，不改策略

LinuxContainerActivity 在状态变化时记录 DEBUG focused/onstage/sighted、派生 tier、
Android focus、lifecycle 与 uptime；Android window focus 回调独立记录。没有读取眼动、
改变焦点、修改 pacing 或引入应用特判。Visible 与 Focused 均仍为 16 ms。

首轮 45 秒 `gaze-single-opportunity` 的 2218 次提交/49.31 次每秒、VO drop=485、
275 次 ≥5 ms 无上传 hold，不构成干净注视实验：用户随后说明准备时间不够，且开始怀疑
控制栏影响。日志显示约 15.39 秒重新获得焦点，15～30 秒提交反而下降，31 秒后恢复；
不能删掉这轮，也不能把它解释成“看向窗口五秒必定恢复”。全过程没有 Hidden，
ON_PAUSE/STOP 只发生在播放结束之后，排除了本轮由我们的 Hidden hold 直接造成中段卡顿。

第二轮按用户要求**不重启主软件**，仅新开 mpv，计划 10 秒看向视频、再 10 秒移入鼠标。
实际事件优先于口述近似时刻：首次 HOVER_ENTER 在 25.639 秒，26.408 秒有按下事件，
PICO focus 于 26.413 秒变化，后续另有按键/hover 进出。整个 45 秒为 2614 次提交/
57.96 次每秒、VO drop=85、decoder drop=0、186 次 ≥5 ms 无上传 hold。

|区间（相对首次 Host 提交）|提交/秒|含新上传的提交/秒|含义|
|---|---:|---:|---|
|3～10 秒|59.86|57.71|排除最初启动瞬态|
|10～20 秒|59.60|56.40|按用户计划只改变视线；没有对应 focus 切换|
|27～40 秒|57.31|52.38|鼠标已进入且 focus 已改变；不能单独归因 OSC|

用户报告这一轮整体较流畅，随后离开，提出冷启动可能性。这是正向体验证据，但不等于
零丢帧或稳态 Gate。一次只读调度快照约在 41.4 秒，记录本项目主进程、PRoot、guest-init、
mpv 均处于 top-app；之前无视频快照均处于 foreground。没有发现主进程升组而 Guest
仍滞留旧组的脱节；仅两个快照不能证明所有线程/整个切换时序。允许 CPU 集合也不同，
未修改 cpuset、调度优先级或温控。快照读取约半秒，需视为测量扰动而非完全无扰动样本。

原始记录：`tmp/guest-video-review/gaze-single-opportunity/`、`gaze-then-osc-repeat/`，
各自 `gaze-timeline.json` 按实际窗口归属生成逐秒 bins；时间原点是 Host 首次提交，
不是用户实际注视时刻。调度快照为 `tmp/gaze-scheduling-after.json`、
`tmp/gaze-osc-scheduling-during.json`，不提交 PID/UID、机器枚举或原始日志。

### 自动 OSC 对照：同进程内显隐

用户离开后新增有界产品链路探针，不加入 portable suite：同一 mpv 进程播放 60 秒，
每 10 秒交替向内置 osc 发送 `osc-visibility never/always`，禁用这条命令自身的提示文字。
记录 requested 与 `user-data/osc/visibility` 回报、VO drop、vo-passes；不读取
perf-info（上游明确说明它会触发额外采集并重置内部状态）。命令是异步消息，切换瞬间
仍会读到旧值，因此只按后续采样确认实际 mode，不把 request 当完成回执。

`osc-auto-within-process`：60 秒 3562 次提交/59.60 次每秒、VO drop=39、decoder
drop=0；127 次 ≥5 ms 无上传 hold。排除各 10 秒段前两秒及末一秒，六段提交依次
59.86/59.43/59.57/59.43/59.57/59.57 次每秒；相应新上传约
58.14/56.86/57.57/56.71/57.43/57.71。三次显隐没有复现严重卡顿。
可见段 vo-passes 从一道变为两道，新增一道阶段末回报平均约 0.13～0.17 ms，
但单次峰值仍可约 8 ms；这是 mpv/驱动回报，不是 Host copy 或光学呈现时间。
该轮 focus 几乎全程稳定，用户已不办公，不能外推为高负载下 OSC 无影响。
它也没有覆盖连续鼠标 hover、tooltip、拖动进度或彻底冷缓存。

本次临时 Lua SHA-256 `4865b1fabfecf6217c2198483d2f54c68f475a7e120e7c73d94e28329c3af85b`。
依据：mpv 0.41.0 `player/lua/osc.lua`、`video/out/vo_gpu_next.c::update_overlays`，及
[mpv 手册](https://mpv.io/manual/stable/#options-gpu-shader-cache)。上游默认启用 shader
cache，Vulkan 可受益于预热；本轮没有清缓存或做冷/热控制，不能把默认启用当设备命中
证据，也不能将暖态顺畅反推所有旧卡顿都是冷启动。后续应分别验证 APK/Host context
重建、Guest 新进程、隔离目录的空/热 shader cache、首次 OSC 与重复 OSC，而不是删除
用户缓存或向所有软件强加 mpv 参数。

### 验证、边界与下一步

状态诊断版 Gradle Debug 单测/模块边界、共享窗口契约检查通过；完整 Debug smoke
108.0 秒全绿，报告 `tmp/smoke-device-20260906-160859/report.md`。GPU Turnip/Zink L1、
方向/层级像素、resize、popup/subsurface、正常/升级关闭已验证。Rust 可运行 workspace
测试通过；直接 host 编译 wayland-core 被既有 ndk-sys Android-only 约束拒绝，不写为
该 crate 主机测试通过。实验首版另有 DisplayHandle 可变借用编译错误，修正后构建通过。
本轮没有清除应用/rootfs/home，也没有安装 Release。

下一步优先做可复现冷/热与 OSC/鼠标负载分离，再选择异步“最新 buffer 就绪重绘”或
减少通用 L1 全帧拷贝/合成遍数。新上传次数仍不等于不同源视频帧/最终显示次数。
办公共存 1440p60 零丢帧仍未证明；不得通过常驻抢焦点、禁用控制栏或禁用温控达标。
Release 用户命令、签名冲突清数据和不覆盖的头显目视项仍见上一节。
OSC 对照结束后，按 SHA 核对并删除本轮临时控制脚本，恢复原测试 helper；两个传输
暂存文件已清理。用户视频、配置、shader cache 与原始测试结果均未删除。
