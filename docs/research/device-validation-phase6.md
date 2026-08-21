# Phase 6 真机验证分册

> 设备：PICO Swan / B3110。本轮（2026-08-18）以 **代码落地 + 主机单测** 为主。
> Agent 只跑 Debug（根 `AGENTS.md` §1.4）。Release 与头显目视交给用户。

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
  钉 `<repo>/native/target`；新增 `verify-jni-exports.ps1` 从两个 Kotlin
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
  Linux 与 Windows adb 都识别 B3110；Debug 包含 probe receiver 且为 DEBUGGABLE。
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
  模块边界均绿。完整 Arch 升级后再次运行 `smoke-phase6.ps1`，6 项全部 PASS，18 秒；
  报告在 `tmp/smoke-phase6-20260822-035324/report.txt`。

这些是 smoke 单样本，只证明链路和大致数量级，不作为跨机器正式比较成绩。正式比较仍
需普通用户在相同环境下跑 `standard` 至少三个样本，并记录其它 PICO 窗口共存状态。

## 未证明 / 未解决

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

- Debug 真机：rootfs extract 后 `/usr/bin/foot`、`/usr/local/bin/yay` 存在。当前
  APK 从 WSL/Linux 构建；真机 smoke 仍是过渡 `.ps1`，需在 Windows adb 已进入
  `pwsh.exe` PATH 时从 WSL 调用：

  ```bash
  ./scripts/build-linux.sh --skip-bootstrap
  pwsh.exe -NoProfile -File "$(wslpath -w scripts/install.ps1)" -Configuration Debug
  pwsh.exe -NoProfile -File "$(wslpath -w scripts/smoke-phase6.ps1)" -Configuration Debug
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
  tools/android-sdk/platform-tools/adb uninstall com.zkwz.spatialstudio
  tools/android-sdk/platform-tools/adb install \
    SpatialStudio/app/build/outputs/apk/release/app-release.apk
  tools/android-sdk/platform-tools/adb shell am start -n \
    com.zkwz.spatialstudio/.platform.LaunchActivity
  tools/android-sdk/platform-tools/adb shell dumpsys package \
    com.zkwz.spatialstudio > tmp/release-package-dumpsys.txt
  ! rg 'RuntimeProbeReceiver|DevProbeReceiver|DEBUGGABLE' \
    tmp/release-package-dumpsys.txt
  ```

  现有 smoke 的 Release 分支只断言 dumpsys：无 probe receiver、非
  DEBUGGABLE。头显目视：主窗四视图、终端可反复开、IME/剪贴板/音频。

## 清理

- overlay / Mesa / rootfs 资产 gitignored，不提交。
- 不把设备 Syu 后的 rootfs 拷回仓库。
