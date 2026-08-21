# Phase 6 交接文档（由 Cursor 聊天记录压缩，2026-08-18～2026-08-20）

> 历史快照：本文压缩的是 WSL/Linux 完整构建落地前的会话。Windows 路径、
> PowerShell 命令和“不要用 WSL”的说法均已废止；当前入口以根 `AGENTS.md`、
> `docs/research/development-environment.md` 和 `scripts/build-linux.sh` 为准。

> 来源：`docs/handoff/cursor_chat_phase_6_development.json`（约 50 MiB Cursor 导出，已删除）。
> 性质：会话真相压缩。与代码/日志冲突时以代码与真机分册为准；规划以已批准 plan 为准。
> 真机事实权威：`docs/research/device-validation-phase6.md`。
> 实现记录：`docs/research/phase6-desktop-integration.md`。
> 进度：`docs/progress/progress.md`、`docs/progress/phases/phase-6.md`。

## 0. 关键入口

- **用户（物质）开场**：前五个 phase 已完成；读 Phase 6 文档 → 深入调研论证 → 计划 → 开发。
  架构要模块抽象与解耦，选高性能方案。真机已接 adb。
- **工程位置**：`SpatialStudio/` 是唯一 PICO SDK 根工程。
  当前工具由 `scripts/bootstrap-linux.sh` 准备在项目 `tools/`，不得沿用当时的
  Windows Android Studio/SDK 绝对路径。
- **必须重视**：`docs/` 外部链接与 PICO LLM 文档
  `https://developer-cn.picoxr.com/llmstxt/...`。
- **已批准计划**（会话内多次强调 **禁止改 plan 文件**）：
  `c:\Users\zk-wz\.cursor\plans\phase_6_应用中心_e72142ce.plan.md`。
  新会话若读不到该路径，以本文件 + `docs/progress/phases/phase-6.md` 为准。
- **当时协作约定（已废止的环境部分）**：思考英文、对用户简体中文；agent
  默认只跑 Debug；未明确要求不要 commit。当时的 pwsh/禁用 WSL 规则不得继续沿用。
  用户后来说「请为我安装 Release」，该轮允许装 Release。
  2026-08-20 用户长期授权 debug↔release 换装可清数据（根 `AGENTS.md` §1.4）。

## 1. 用户在会话中追加的硬约束（已写入计划与文档，勿回退）

1. **IME 按 Android 做**：`InputConnection` / 系统 IME；不要 fcitx、不要 PICO 专用输入 API。
2. **foot 打进 APK**：禁止设备侧为开终端跑 `pacman -Syu`（极慢，浪费时间）。
3. **打包 yay**：ARM 生态不全，终端专业用户需要；**应用商店仍不收录 AUR**。
4. 若这些原计划在后续 phase，**前移到 Phase 6** 并改文档。
5. 品牌对外文案改为 **Spatial Studio**（内部 ID/`spatialdesktop` 用户名不改）。
6. 应用中心灰字过淡要加深；标签被列表挤出屏幕 → 导航必须固定顶部、内容可滚动。
7. Chromium 类应用要能默认当 Wayland 启动；`--no-sandbox` 若 PRoot 解不开则自动加。
8. 不要接受未经重新取证的「架构上限」；硬解/Chromium GPU/输入闪退要分开取证。
9. 优雅方案优先，不要堆启动参数掩盖根因。

## 2. 实现前现状（Phase 5 刚结束时）

- Phase 5 Debug smoke 已绿（G5）。
- 应用中心是骨架：`AppCenter.kt` 已安装写「终端尚未安装」；发现未开放；
  运行中只列容器；更新页其实是诊断。
- 真正开终端在「Linux 运行时」：`compositorHost.start()` → `ensureProvisioned()` →
  `launchTerminal()`。
- `GuestProvisioner` 在 marker 缺失时 **`pacman -Syu` + `pacman -S foot ...`**（可达十几分钟）。
  GPU provision 独立（Mesa 已是 APK 资产）。
- `GuestAppLauncher.launchTerminal()` **单飞拒绝第二次 foot**，与「每次点击新 launchId」冲突。
  终端已是 uid/gid=1000。
- `wl_data_device` 全局已广告，无 selection 后端。无 text-input。
  无 `:app-catalog` / `:package-manager`。
- Smithay 0.7.0（commit `a166cf4c`）**无 input-method-v2 客户端时丢弃全部 text-input 请求**。
  需补丁 `set_compositor_input_method()`。
- 会话协议 **IpcVersion=6 不要为包协议升版本**。新错误码：7000 包、7100 目录、
  7200 输入/剪贴板、7300 音频。

## 3. 调研结论（开发前已定，实现未推翻）

- **PackageService**：guest C + 动态链 rootfs libalpm；Unix socket JSON；
  不解析 pacman stdout；不链 Bionic。刷新 sync db 后必须带完整 sysupgrade。
  日常开终端不刷新、不联网。
- **目录**：host 扫 `.desktop`；`AppEntry` ≠ `PackageRecord` ≠ `LaunchInstance`。
- **IME**：`LinuxContainerActivity` 叠可聚焦 overlay 实现 `InputConnection`；
  JNI → compositor `preedit/commit/delete`。PICO Spatial SDK **无 IME API**。
- **剪贴板**：文本 MIME；Smithay 0.7 `SelectionSource::provider` 是 crate-private，
  需补丁公开 `send`。origin extra 防循环；Android 16 无焦点不读剪贴板。
- **音频**：guest Pulse `module-pipe-sink` → host `AudioTrack`；
  **不要** PICO `ChannelAudioComponent`（那是空间音频资源，不是 PCM sink）。
- **yay**：官方 aarch64 发布包 GPL-3.0；source offer 留给 Phase 8。

分期原计划：6A overlay → 6B catalog → 6C PackageService → 6D 应用中心 UI →
6E IME/剪贴板 → 6F 音频 → 文档。会话中途并行铺骨架，最终 6A–6F 代码都落地。

## 4. 代码落地（6A–6F，主机单测已绿）

### 6A 离线 guest-base overlay

- 当前入口为 `scripts/fetch-guest-base-linux.sh`；内部继续复用
  `scripts/guest-base/build-in-wsl.sh`。
- 构建在项目本地 Arch PRoot 域，禁止把设备 Syu 后的 rootfs 当产品镜像。
- 包：foot、foot-terminfo、ttf-dejavu、wqy-microhei、git、base-devel、pulseaudio；
  yay v13.0.1 → `/usr/local/bin/yay`。
- 产物：`downloads/guest-base/guest-base.tar.zst` →
  `SpatialStudio/app/guest-base-asset/guest-base.tar.zst`（gitignored）。
  sha256 `02d45dc49217eb7a8f2fd6e0d11c0c0af95b767960121388a542aff84defdd07`；
  压缩 **184868514 B ≈ 176 MiB**，展开约 **765 MiB**，23949 条目。
- Pulse：`/etc/spatialdesktop/pulse.pa` → FIFO `/run/spatialdesktop/audio.pcm`。
- `RootfsManager` 在 verify 后宿主侧 `extractOverlay()`；已 READY 但缺 `/usr/bin/foot`
  时 `onStartupRecovery` 补 overlay（失败不删 live 树）。
- `GuestProvisioner.ensureProvisioned()`：**删掉 Syu/`pacman -S foot`**；
  `/usr/bin/foot` 存在即 Ready。
- 构建坑：rootfs tar 条目带 `./` 前缀，必须 `tar ... ./var/lib/pacman`；
  先 `mkdir CACHE/pkg`；host 侧 aarch64 ELF 的 pacman hook 会失败 → `--hookdir /dev/null`
  + `--noscriptlet`。
- Gradle：`fetchGuestBase`、`buildPackageService` 进 `preBuild`；缺 overlay fail-fast。

### 6B `:app-catalog`

- `ExecParser` / `DesktopEntryParser` / `CatalogStore`；
  `curated-catalog.json`（gnome-text-editor / mpv / imv）。
- 恶意 Exec / `sh -c` / 管道 / 路径穿越硬拒绝（错误码 7102）。
- 用户级 `.desktop` 覆盖系统级。

### 6C PackageService + `:package-manager`

- `native/package-service/` C，链 guest libalpm。
- `protocol/package-schema/v1.md`；**不升** `IpcVersion=6`。
- Android LocalSocket 客户端；不解析 pacman stdout。
- 错误码 7001–7007；generation + plan hash。

### 6D 应用中心 UI

- 四/五视图：已安装、发现、运行中、Linux 运行时、更新与管理。
- 每次点终端新 `launchId`（去掉 foot 单飞）。
- 发现页写明 AUR 请用终端 yay。
- 后修：导航从底部改为**顶部两行固定**（列表一长曾裁掉其它 tab）；
  说明文字加深到 `#3A3A3A`；标题 **Spatial Studio 应用中心**。

### 6E IME + 剪贴板

- `LinuxImeView` + `InputConnection`。
- Smithay 补丁 `0002-compositor-as-text-input-ime.patch`。
- 剪贴板补丁 `0003-selection-source-send.patch`。
- Smithay 0.7 API 踩坑：`preedit`/`commit` 要 `Option<String>`，否则编不过。
- 后修：preedit/commit/delete 先验 text-input enable；焦点切换先 disable 旧窗。

### 6F 音频

- Pulse pipe-sink → host `AudioTrack` low-latency；s16le / 48 kHz / stereo。
- 麦克风不做。单会话混音。

### 启动副作用（用户问过，是正常的）

第一次点「打开终端」会顺带拉起：

1. `package-service`（root，给商店装包）
2. `pulseaudio`
3. `foot`（用户看到的窗口）

前两个留在本次 PRoot 会话；再开终端不会各再弹一个空窗口。Linux 运行时页能看到它们。

## 5. Release 安装与钥匙圈

- 用户明确要求装 Release 后，agent 打了含 Phase 6 的 `app-release.apk` 装到
  `PB331XPGL6150029G`。机上原是 Debug → `INSTALL_FAILED_*` → 卸载重装 **清数据**。
- 残留失败通知：更早一次 `assembleRelease` 因 Smithay IME API 对不上退出码 1，可忽略。
- **pacman Public keyring not found / Keyring is not writable**：
  终端 uid 1000 写不了 `/etc/pacman.d/gnupg`；官方 rootfs 无已初始化钥匙圈；
  Phase 6 又从开终端路径拿掉了 `pacman-key`。应急：`su`（密码 `root`）后
  `pacman-key --init && pacman-key --populate archlinuxarm`。
  产品侧后来改为开终端/商店/GPU pacman 前 root 自动 `ensureKeyringReady()`。
- **`libelf` 全镜像 404**：Arch Linux ARM **老问题**（Phase 3 记过 `fontconfig` 同类）。
  大陆源通，但 `core.db` 文件名与镜子滚动不同步；mtime 比镜像新时 `-Sy` 不刷新。
  不要关签名。应急：`rm -f /var/lib/pacman/sync/*.db && pacman -Syyu --disable-download-timeout`。

## 6. MPV / 合成器协议 / GPU 环境（长失败链）

### 6.1 第一轮：1080p 极卡，掉进 SDL

用户日志是 **一条失败链**，不是五个独立故障：

| 日志 | 含义 |
|---|---|
| 缺 `wp_viewporter` | `gpu-next` / `gpu` / `wlshm` 直接放弃 |
| 缺 `zxdg_output_manager_v1` | 缩放，非致命 |
| DRM/VT/`drmGetDevices permission denied` | 无 DRM 主节点，G4=L2 闭死，**噪音** |
| Zink `VK_ERROR_INCOMPATIBLE_DRIVER` | 终端子进程没带 Turnip ICD |
| PipeWire `pw.loop` | 我们走 Pulse，预期 |
| 关视频后 Ctrl+C 无效 | DRM VO `signal already used` + SDL/Mesa 卡住 |

当时画面「正常但很卡」是因为最终回退 **`VO: SDL using OpenGL`**。

已补：合成器广告 `wp_viewporter` + `zxdg_output_manager_v1`；
`waylandEnv` 带 `VK_DRIVER_FILES`、`MESA_LOADER_DRIVER_OVERRIDE=zink`、`PULSE_SERVER`。

**回归点（handoff 还原，2026-08-20）**：加入 viewporter/xdg-output 并强制 `gpu-next`
走 Turnip Wayland WSI/dma-buf 后，**首次出现动态竖线**。Phase 4 G3 固色不能证明
复杂 2D 在 Turnip WSI dmabuf 上的 CPU 线性解释正确。

### 6.2 第二轮：竖色彩条

叠加：

1. 补了 xdg-output 但 **output 没有 current mode** → 客户端看到 0×0 再拉到 1920×1080。
   已 `change_current_state(1920×1080, scale=1)`。
2. 强制 zink 时 Vulkan 失败，SDL OpenGL 也走 Zink → 未初始化纹理竖条。
   一度从默认 env 去掉强制 zink；后来为 Chromium/G3 路径又必须保留
   `MESA_LOADER_DRIVER_OVERRIDE=zink`（去掉会回到系统 Mesa/DRM 失败）。
3. uid 1000 被 `setgroups(0)` 清掉 video 组 → Turnip 打不开 kgsl。
   guest-init 改为 `PR_SET_KEEPCAPS` + 从 `/etc/group` 加 video/render 再 `setresuid`。

DRM/VT 噪音继续忽略。

### 6.3 L1 cache / fence / 几何排查（勿回退）

- **L1 纹理缓存只在每个 `wl_buffer` 第一次上传**：swapchain 复用 3～4 个 buffer
  → 先动几下然后冻住/旧帧/色条。cache 只复用 GLES allocation，每次 present
  必须等 fence + 按 damage 更新。key 用全局 Wayland `ObjectId`（含 client），
  不得用 client-local `protocol_id()`。旧 P95 6 ms 因此失真，不能再引用。
- **`DMA_BUF_IOCTL_EXPORT_SYNC_FILE` 结构编成 24 字节 `0xC0186202`**：内核拒绝；
  未等 guest 写 fence 就 mmap。正确是 8 字节、`0xC0086202`、`DMA_BUF_SYNC_RW(3)`。
  L1/L2 共用 `dmabuf_sync.rs`。用户复测后 ioctl 已成功、多数帧 `signaled=true`，
  **acquire-fence 不是竖线主因**。
- raw dmabuf 行/列哈希 `unique_rows=5`/`unique_columns=5` 且各不相同 →
  **不是单行拉伸**。`surface_element_geometry` 证明仅一个完整 1920×1080 element。
- `wl_surface.enter`/`leave` 候选用户复测无效且更卡，**已撤回**。
- 当前产品候选：**仅 MPV** 设 `MESA_VK_WSI_DEBUG=sw`（Wayland WSI 改 `wl_shm`），
  Turnip 仍渲染；Chromium 和其他客户仍走 dma-buf。托管包装器 `/usr/local/bin/mpv`。
  竖线是否消失仍待用户目视（progress 2026-08-20）。

### 6.4 硬解架构（只读审计结论）

Swan 有 QTI Codec2 AVC/HEVC/VP9/AV1。guest mpv **不能**跨 glibc/Bionic 用 MediaCodec；
`/dev/video*` 是 `system:camera`。软解是 ABI/进程边界不是 SoC 缺失。
优雅路径：host libmpv/MediaCodec → 同一 PICO Surface（`media-bridge`）；
不要伪造 VAAPI、不要放宽 camera 节点。尚未实现。G4/L2 闭死只阻断 guest dma-buf
零拷贝，不阻断 host 硬解。

## 7. Chromium / Electron

- 缺的不是 `WAYLAND_DISPLAY`/`XDG_RUNTIME_DIR`；**故意不设 `DISPLAY`**（Phase 7 才有 XWayland）。
- Ozone 在 `XDG_SESSION_TYPE` 为空时常当 X11。已补会话 env：
  `XDG_SESSION_TYPE=wayland`、`GDK_BACKEND`/`QT_QPA_PLATFORM`/`SDL_VIDEODRIVER`、
  `ELECTRON_OZONE_PLATFORM_HINT=wayland`、`MOZ_ENABLE_WAYLAND=1`。
- **`--no-sandbox` 在 PRoot 解不开**（假 uid 0、无 user ns/setuid zygote）。
  自动加参数，不要试图改 PRoot 做真 sandbox。
- flags 权威：rootfs `/etc/chromium-flags.conf`（及 chrome 同名）。
  Arch launcher 会同时读 `/etc` 与 HOME；App Center 再注入第三份 → 重复 GL selector
  行为未定义。现只删带 SpatialStudio-managed 标记的旧 HOME 副本；catalog 检出
  managed distro config 后不再重复注入。
- `--use-gl=egl` 对当前 Chromium **无效**（只接受 ANGLE OpenGL/GLES/SwiftShader/Vulkan）。
  改为 `--use-gl=angle --use-angle=opengles`，走项目 Mesa EGL vendor → fd-less Zink/Kopper→Turnip。
  删除不稳定的 `--in-process-gpu` 和会绕开 `/dev/shm` 的 `--disable-dev-shm-usage`。
- GUI launch 必须等 `ensureGpuProvisioned()` marker（Mutex 单飞）；过早启动会
  `EGL_NOT_INITIALIZED`。
- 用户 2026-08-20 确认参数去重后 **不再卡死**。`chrome://gpu` 详情仍未证明。
- PCI/sysfs/DRM 探测噪音会一直有。`Chrome New Tab for incorrect profile type` 可忽略。

## 8. 输入：滚动、修饰键、IME、闪退

### 8.1 滚动 / Ctrl / IME 视图

- 滚轮曾只认 `SOURCE_MOUSE` 且 ±1 槽当 1px。改为任意指针源、约三行像素；
  foot.ini scrollback=10000。
- Android 常只在 `metaState` 带 Ctrl、`scanCode=0` 被丢掉；
  **KEYCODE_A=29 绝不能当 evdev Ctrl**。合成修饰键；Ctrl+V 粘贴，Ctrl+C 仍是 SIGINT。
- IME：1×1 视图 + SHOW_IMPLICIT 时 PICO 不当编辑器。改为全窗 `LinuxImeView` +
  `WindowInsetsController.show(ime)`；硬件键消费避免双写。
- 用户 2026-08-20 已验证文本输入、Ctrl+V、Ctrl+Shift+C（后者曾因外部剪贴板同步软件误判）。

### 8.2 触摸板（未闭合）

- Android 14+ 触摸板有 `AXIS_GESTURE_SCROLL_*_DISTANCE`；后又发现 PICO
  `station_touchpad` 只广告 `GESTURE_X/Y_OFFSET` (-1..1)，没有 pixel-distance 轴。
- 曾把所有 ACTION_DOWN 伪造成 BTN_LEFT，两指变拖选。现忽略 SOURCE_TOUCHPAD contact。
- **未证明**：offset 轴回退版的触摸板滚动/点击。Shift+方向在 foot 普通模式出 A/B/C/D
  （ANSI 尾字节，foot 无全局选区模型），用户同意降优先级。

### 8.3 输入闪退（已定位，主机已修）

Release 真机两次：`UnsatisfiedLinkError: nativeImePreedit`。
Rust 已有导出，但 Cursor 把 `CARGO_TARGET_DIR` 指到项目外，Gradle 打包旧 `.so`。
修复：Gradle/脚本钉 `<repo>/native/target`；`verify-jni-exports.ps1` 打包前校验
Kotlin `external fun` 对应 27 个动态符号。装机后 composing 仍标未证明。

## 9. 构建 / 测试纪律（本会话新加）

- 所有 Cargo 强制 `CARGO_TARGET_DIR=<repo>/native/target`。
- 当前 `build-linux.sh` 含 rust fmt/test、JNI 符号门、llvm-readelf AArch64/16K
  与 APK 资产门。
- Agent 跑 Debug；Release 由用户测，除非当轮明确要求安装。
- 2026-08-20 多轮 Debug 全量 438 tasks、JVM/Rust 单测、27/27 JNI、arm64/16K 绿，
  覆盖安装保留 app data；**按用户要求未跑 smoke、未自动起 Linux session/MPV**。

## 10. 当前状态与下一步（压缩时点：2026-08-20 末）

**已完成（代码 + 主机）**：Phase 6 桌面集成 6A–6F；钥匙圈自动 init；Wayland 会话 env；
Chromium flags 去重与 ANGLE GLES；L1 cache/ObjectId/damage；dma-buf sync UAPI；
JNI 符号门；MPV 单进程 `MESA_VK_WSI_DEBUG=sw` 候选。

**用户已目视**：Chromium 去重后不再卡死；文本输入 / Ctrl+V / Ctrl+Shift+C。

**仍待用户**：同一 MPV 视频竖线是否消失、卡顿体感。滚动/Shift+方向/Chromium 噪音暂不处理。

**下一步（progress.md）**：

1. 用户复测同一 MPV 视频。
2. MediaCodec 最小真机 Gate 通过后才落 host `media-bridge`。
3. Release 由用户测。

## 11. 交接代码锚点

- `scripts/fetch-guest-base-linux.sh`、`scripts/guest-base/build-in-wsl.sh`
- `SpatialStudio/rootfs-manager` overlay / recovery
- `SpatialStudio/runtime-supervisor/GuestProvisioner.kt`、`GuestAppLauncher.kt`
- `SpatialStudio/app-catalog/`、`SpatialStudio/package-manager/`
- `native/package-service/`、`protocol/package-schema/v1.md`
- `SpatialStudio/app/.../content/AppCenter.kt`（导航/品牌/配色）
- `SpatialStudio/spatial-window-host/.../LinuxImeView` / `LinuxContainerActivity`
- `upstream/patches/smithay/0002-*.patch`、`0003-*.patch`
- `native/crates/wayland-core` viewporter / output current mode / text-input / selection
- `native/crates/host-renderer/src/{linear.rs,dmabuf_sync.rs,tree.rs}`
- `native/crates/guest-init` setgroups / KEEPCAPS
- `scripts/verify-jni-exports.sh`、`scripts/build-linux.sh`、`CARGO_TARGET_DIR`

## 12. 风险

- guest-base / mesa / rootfs / xkb 资产 gitignored，换机运行
  `scripts/bootstrap-linux.sh` 和 `scripts/build-linux.sh`；smithay/proot/shmem
  仍为 submodule。
- 换 Debug/Release 会清 rootfs。
- 不要把 Phase 4 固色 G3 当成复杂视频内容已通过。
- 不要全局改 `MESA_VK_WSI_DEBUG=sw`（会伤 Chromium）。
- 不要再给 Chromium 堆互相打架的 GL selector。
