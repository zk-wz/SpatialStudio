# Phase 3 交接文档（2026-08-15）

> 历史快照：本文的 Windows/PowerShell/Git Bash 环境说明、会话路径和未完成
> Todo 已被后续阶段与 WSL/Linux 管线取代，不得作为当前操作指令；保留用于
> 追溯当时事实。

> 状态：Phase 3 执行中（Step 1–6 完成，Step 7 进行中被 pacman 镜像 404/500 阻塞）。
> 本文件是压缩会话的交接真相源；与本地文件冲突时以代码与日志为准，规划以 plan 文件为准。

## 0. 关键入口

- **已批准计划**：`local://phase3-wayland-surface-plan.md`（新会话必须第一步读取；slug `phase3-wayland-surface-plan`）。
- **Todo 状态**：见本文 §1（28 项，17 完成，11 打开）。
- **当前阻塞**：§3（pacman 下载镜像问题，有 3 个已验证的下一步方案）。
- **真机**：PICO Swan 已连接（adb 序列 `PB331XPGL6150029G`）；设备上 rootfs 已装好（READY, 20260815），xkb 数据已解压，foot 尚未装上。

## 1. Todo 全量清单与进度

```
Step1 Deps —— 全部完成 [X]
  [X] Vendor Smithay 0.7.0 with EGL loader patch
  [X] Cross-compile libxkbcommon via NDK meson
  [X] Package xkeyboard-config data asset
  [X] Create guest-shm-client test crate
  [X] Freeze versions in manifest.json
  [X] Verify build pipeline green
Step2 Protocol —— 全部完成 [X]
  [X] Bump control-schema to v4 with kill message
  [X] Mirror v4 in Kotlin/Rust/guest-init with goldens
  [X] Add stopLaunch and launchCommand timeout param
  [X] Build native tracing-to-JSONL log bridge
Step3 WindowModel —— 全部完成 [X]（19 个单测）
Step4 Renderer —— 全部完成 [X]（egl_init 真机 Gate 已通过：Adreno 840 / GLES 3.2）
Step5 Compositor —— 全部完成 [X]（compositor_socket_bound 真机已验证）
Step6 Host —— 2/3
  [X] Create compositor-host Kotlin module with JNI
  [X] Add LinuxSurfaceSink to spatial-window-host
  [~] Run input probe on device —— 部分：占位窗 + surface_attached 已验证；
       真实输入验证需 guest 客户端窗口（无 window-model 的占位窗不进 input 路径）
Step7 Provision —— 2/4
  [X] Implement GuestProvisioner recipe
  [X] Implement GuestAppLauncher launchTerminal
  [ ] Add terminal UI to AppCenter —— 未做
  [~] Verify e2e on device including 100x loop —— 进行中，被 pacman 镜像阻塞（§3）
Step8 Scripts —— 0/3 未开始
  [ ] Write smoke-phase3.ps1
  [ ] Write bench-phase3.ps1
  [ ] Verify release build smoke
Step9 Docs —— 0/1 未开始
  [ ] Sync all docs and module AGENTS.md files
```

## 2. 已完成工作的关键事实（不要重做）

### 2.1 Step 1 依赖冻结
- `upstream/smithay`（gitignored）= tag `v0.7.0`，commit `a166cf4c94b5aedc332a65aa1dd753e8148829c3`；唯一补丁 `upstream/patches/smithay/0001-egl-load-libegl-so-on-android.patch`（libEGL.so 优先于 libEGL.so.1，sha256 `9a5ec909…`）。workspace 用 `[patch.crates-io]`，features = `wayland_frontend, renderer_gl`，default-features=false。
- libxkbcommon 1.7.0：NDK clang.exe（显式 `--target=aarch64-linux-android35`）+ meson/ninja（`tools/meson-venv`，uv 安装）+ `tools/winflexbison/win_bison.exe`（需要其 data/ 目录）。产物 `tools/xkbcommon-android/lib/libxkbcommon.so`（gitignored）。脚本 `scripts/build-xkbcommon.ps1`（幂等，已验证）。
- xkeyboard-config 2.44：tarball 只含 rules/*.part，必须 meson 构建组装（`fetch-xkbdata.ps1` 已处理：meson setup+ninja+install → staged → `rootfs-transcode --pack-xkb` 打包）。资产 `SpatialStudio/app/xkb-asset/xkb.tar.zst`（gitignored，build 时 preDebug/preRelease gate 强制存在）。
- guest-shm-client：`native/crates/guest-shm-client`，静态 musl（cargo-zigbuild），wayland-client `dlopen` feature + wayland-protocols（宏内联生成绑定，无需 build.rs）。7 个模式（checker/solid/damage/anim/stride/multibuf/resize）。构建 `scripts/build-guestclient.ps1`。
- `versions/manifest.json`：smithay(vendored)/xkbcommon(frozen)/xkeyboardConfig(staged-host) 已登记。

### 2.2 Step 2 协议 v4
- `protocol/control-schema/v1.md` 已升 v4：`kill` 消息、错误码 5001–5004、windowId 生成方（compositor 生成 `win-<uuid>`）、native 事件注册表章节。
- 三处镜像全部同步：Kotlin `SessionCtlCodec`（PROTOCOL_VERSION=4、Kill）、`IpcVersion.CURRENT=4`、`ErrorCodes` 5001–5004；Rust `runtime-ipc`；`guest-init/protocol.rs` + main.rs（kill handler：child 已 `setpgid(0,0)`，kill 按进程组 SIGTERM→2s→SIGKILL）。
- golden fixtures 全部 v=4 + 新增 `protocol/golden/kill.json`；Kotlin/Rust 测试全绿。
- `RuntimeSupervisor.launchCommand` 新增 `timeoutMs` 参数（默认 60_000）；新增 `stopLaunch(launchId)`。
- native 日志桥：`native-bridge/src/logging.rs`（tracing → logcat INFO+ [tag=SpatialNative] + 滚动 JSONL `files/logs/events-native-0.jsonl` 4MiB×5，帧级事件 1Hz 限速）。JNI `nativeInitLogging`，SpatialApplication 启动时调用（debug="debug"/release="info"）。

### 2.3 Step 3–5（Rust 主体）
- `window-model`：`ToplevelModel` 状态机（Requested→ContainerCreating→SurfaceReady→Configured→Mapped→Closing→Closed/Failed，幂等收敛）+ `CommitRateLimiter`（滑窗 600/s 上限）。纯 crate，19 个 host 单测。
- `host-renderer`：
  - `egl.rs`：**必须先调 `ffi::make_sure_egl_is_loaded()` 再做任何 raw ffi::egl 调用**（否则 panic "egl function was not loaded" → panic=abort → 整进程死，已踩坑）。EGLDisplay::from_raw → EGLContext::new_with_config(3.0) → make_current（失败则 1×1 pbuffer 兜底，`AndroidPbuffer` 实现公开的 `EGLNativeSurface` trait）→ **在 GlesRenderer::new 之前查询 GL 字符串**（new 会解绑 context，之后 GetString 返回空）。`AndroidWindow` 也实现 `EGLNativeSurface`（eglCreateWindowSurface）。
  - `backend_impl.rs`：`EglShmBackend` + `RenderBackend` trait 缝。渲染流：bind(surface)→import_shm_buffer（smithay 自带 per-surface 纹理缓存+damage 局部上传）→`Renderer::render(&mut target, size, Transform)` 拿 Frame→`frame.render_texture_at(...)`→`frame.finish()`（拿到 SyncPoint，存 `last_sync`，下帧 `renderer.wait(&sync)` 实现一帧重叠）→ SwapInterval(0)→swap_buffers(None)。
  - `readback.rs`：glReadPixels 全帧 FNV-1a（readbackEnabled 运行时开关，debug=true）。
- `wayland-core`（状态机在 `state.rs`，所有 handler + run 循环）：
  - smithay 0.7 关键 API 差异（已全部适配）：`Gles2Renderer`→**`GlesRenderer`**；渲染调用在 **Frame trait**（bind→render→frame.render_texture_from_to/at→finish）；**没有 OutputState**（直接 `Output::new`+`create_global`+空 `OutputHandler impl`）；`ListeningSocketSource::with_name` 会按 **XDG_RUNTIME_DIR 解析名字**（app 进程未设）→ 必须 `ListeningSocket::bind_absolute` + `Generic` 包装。
  - 事件循环 4 个 source：① Generic(ListeningSocket) accept（SO_PEERCRED 取 pid）② Generic(Display) dispatch+flush ③ calloop Channel<ControlMsg>（注意 Channel 回调返回 `()`，Event::Msg 解包）④ 8ms 周期 Timer（frame callback 节奏 + 按键 repeat）。
  - client 状态（ClientData）：CompositorClientState + pid + CommitRateLimiter(Mutex)；超限 → `surface.post_error(0u32, "commit rate exceeded")` + 记 5004。
  - commit 处理：`with_states` 里 `data.cached_state.get::<SurfaceAttributes>()` 取 `guard.current()` 后 **take** buffer/damage/frame_callbacks（smithay 聚合语义）。
  - 输入：scanCode+8 → xkb keycode；修饰符交给 xkb 状态；repeat 用 8ms timer 驱动（200ms 延迟、40ms 间隔，排除修饰键）；键盘 set_focus 签名是 `set_focus(&self, data: &mut D, focus, serial)`。
  - socket：`files/linux/runtime/wayland-0`，启动前 unlink 残留。
- **host 侧 cargo test 排除**（wayland-sys 不能在 Windows 编译）：`build.ps1` 已改为 `--exclude wayland-core --exclude host-renderer --exclude buffer-bridge --exclude native-bridge --exclude guest-shm-client`。
- **tracing 事件名**：必须用 `tracing::info!(name: "xxx", ...)`（0.1.41+ 的 `name:` kwarg）；`event = "..."` 或首参字符串都不行（首参字符串会被当 fmt 串）。

### 2.4 Step 6（JNI + Kotlin）
- `native-bridge/src/compositor_jni.rs`：类名 `com.zkwz.spatialstudio.compositor.CompositorNative`，符号全导出已验证。nativeStart 返回 JSON（ok:true / errorCode 5001）；upcall 通过 `with_env`（JavaVM 存 `OnceLock<Arc<JavaVM>>`，compositor 线程 attach as daemon）；**jni 0.21 的 call_method_unchecked 收 `&[jvalue]`**（JValue::X(...).as_jni() 组装，Object 用借用）。SurfaceReady 返 SurfaceHandle(u64 自增)。另含 `nativeExtractXkb(fd, dest)`（复用 rootfs_extract::extract_fd）。
- Kotlin 新模块 `compositor-host`（settings.gradle.kts 已 include；边界白名单：compositor-host → spatial-window-host/runtime-supervisor-api/diagnostics；app → +compositor-host）：`CompositorNative`（facade + `CompositorListener` 嵌套接口，Rust find_class 用 `CompositorNative$CompositorListener`）、`CompositorHost`（StateFlow 状态机，start 单飞，upcall 全部 mainHandler.post 回主线程——**PICO 容器调用必须在主线程**）、`XkbManager`（提取+**marker 文件必须写**，之前漏写导致静默失败）。
- spatial-window-host：`LinuxSurfaceSink` 接口 + `LinuxContainerActivity` 转发（surface/触摸/悬停/滚轮/按键/焦点）；**onCreate 必须 super.onCreate()**（曾因编辑事故丢失导致 SuperNotCalledException）。
- app：SpatialApplication 构造 compositorHost+xkbManager+provisioner+launcher；`openXkbAssetFd` 用**资产流拷贝到 cache 文件再开 fd**（APK raw fd 的 offset 语义在设备上不可靠，直接 openFd 读出来是 APK 头 → zstd 报 "Unknown frame descriptor"）。
- 调试广播（debug manifest + RuntimeProbeReceiver）：COMPOSITOR_START/STOP、INPUT_PROBE、CLOSE_WINDOW、READBACK、PROVISION、LAUNCH_TERMINAL。**PICO 上 `am broadcast` 必须带 `-n com.zkwz.spatialstudio/.supervisor.RuntimeProbeReceiver` 显式组件**（隐式 action 不投递，踩坑）。

### 2.5 真机已验证（设备事实，记录于日志可复现）
- `egl_init`：EGL 1.5，**Adreno (TM) 840**，Qualcomm，OpenGL ES 3.2 V@0855.0.6。
- `compositor_socket_bound`：`/data/user/0/com.zkwz.spatialstudio/files/linux/runtime/wayland-0`；xkb keymap "English (US)" 编译成功（数据来自解压的 xkb 资产）。
- 容器占位窗：ON_CREATE→ON_START→ON_RESUME→surface_created→native `surface_attached`（ANativeWindow→EGLSurface 真实 attach 成功，G1+G2 链路已合龙）。**注意：占位窗没有 window-model，输入/渲染不会进合成器；真实验证必须走 guest 客户端 xdg toplevel。**
- `adb shell input tap/keyevent` 未到达容器 Activity（input_event 计数 0）——计划中的输入探针分支仍需在 guest 客户端窗口上完成。

## 3. 当前阻塞与下一步（Step 7 e2e）

### 阻塞：pacman 下载失败（设备端）
配方 `pacman -Syu` 成功（"there is nothing to do"），`pacman -S foot foot-terminfo ttf-dejavu` 失败：
- `fontconfig-2:2.18.2-1-aarch64.pkg.tar.xz` → 全部镜像 404（tw/tw2/mirror/主站）；
- `ttf-dejavu-….pkg.tar.xz.sig` → tw 镜像 500。
- 已成功缓存：freetype2、harfbuzz、xkeyboard-config、ttf-dejavu .pkg（无 .sig）。`/var/cache/pacman/pkg/` 有部分缓存。
- `/etc/mtab` 已由 provision 修正（dangling symlink → 静态文件，pacman 挂载点检查已过）。
- 镜像列表已切换为 `os.mirror.archlinuxarm.org` + `mirror.archlinuxarm.org`（当前 `rootfs/etc/pacman.d/mirrorlist`）。

### 已验证可行的下一步（按优先级）
1. **`SigLevel = Optional`**：在 `rootfs/etc/pacman.conf` 把 `SigLevel = Required DatabaseOptional` 改为 `SigLevel = Optional`，可绕过 ttf-dejavu .sig 500（.pkg 已下载）；fontconfig 404 依旧需要镜像恢复或换版本。
2. **镜像一致性恢复**：等镜像同步后重试（tw 系列 404 是镜像与 DB 不同步）；或从设备端探测可用镜像（guest 有 curl：`/usr/bin/curl`），把能 200 的镜像写进 mirrorlist（注意 `$repo` 字面量，用 base64 写文件最稳）。
3. **pin 旧版或换包**：如果 2.18.2-1 已滚动下线，`pacman -Syu` 会拿到新版 DB，但需要镜像一致；持续 404 时可用 `pacman -U` 从缓存直装已下载的包（freetype2/harfbuzz/xkeyboard-config/ttf-dejavu），fontconfig 用 `pacman -S --needed` 重试。
4. 每次 provision 重试 = 重发广播：`adb shell am broadcast -n com.zkwz.spatialstudio/.supervisor.RuntimeProbeReceiver -a com.zkwz.spatialstudio.action.PROVISION`（幂等，单飞，重入安全）。

### 阻塞解除后的剩余 e2e（按顺序）
1. provision 成功（marker `usr/local/share/spatialdesktop/provision-v1` 出现）→ 广播 `RUN_CMD` 跑 `/usr/local/bin/guest-shm-client checker`。
2. 断言 native JSONL：`toplevel_created`/`toplevel_mapped`（windowId 为 `win-<uuid>`）→ 广播 `READBACK`（extra window_id）→ `frame_readback_hash` 与宿主机计算值比对（checker 模式 1920×1080、32px、A=(0x10,0x20,0x30,0xff)/B=(0xf0,0xe0,0xd0,0xff)、FNV-1a）。
3. `LAUNCH_TERMINAL` → foot 窗口（toplevel_created appId=com.zkwz.spatialstudio.terminal）→ 输入/关闭收敛（三侧各 10 次）→ 100 次开闭循环（fd/进程数稳定）。
4. 然后 Step 8（smoke-phase3.ps1 / bench-phase3.ps1 / release smoke）+ Step 9（文档同步清单见 plan §Step 9）。

## 4. 环境与工具备忘（避免重复踩坑）

- **Shell**：本机 bash 是 WSL 风格（/mnt/c、/mnt/d；`sed 0.1.1` 不支持 `\b`；`sort` 无临时目录权限需 `TMPDIR`）。Windows 程序用全路径或 `powershell.exe -Command`（powershell.exe 是 PS 5.1；pwsh7 在 `C:\Program Files\PowerShell\7\pwsh.exe`）。
- **Gradle**：必须 `$env:JAVA_HOME='D:\WorkTools\Development\AndroidStudio2025\jbr'` 且 PATH 前置 `C:\Program Files\PowerShell\7`（Exec 任务要 pwsh）；否则 JBR 找不到或 buildGuestClient 失败。
- **cargoBuildNative 的 gradle inputs 已加宽**（crates/ 整树 + upstream/smithay + patches）——改 wayland-core 等 crate 会正确触发重编。改 host-renderer/wayland-core 源码后不要只跑 assembleDebug 忽略任务 UP-TO-DATE 判断。
- **cargo ndk 检查/构建**：`ANDROID_NDK_HOME=D:/SDK/Android/ndk/29.0.13599879 cargo ndk -t arm64-v8a -P 35 build --release --manifest-path crates/native-bridge/Cargo.toml`（zstd-sys 需要 cargo-ndk 的 CC 环境）。
- **panic=abort 已冻结**：compositor 崩溃=整进程死亡（已观测 3 种：egl function not loaded / xkb 数据缺失 SIGSEGV / SuperNotCalled）。排查崩溃用 `/data/tombstones/`（`Abort message:` 行）+ 无符号 .so 时 `CARGO_PROFILE_RELEASE_STRIP=false` 重建后用 llvm-addr2line 符号化。
- **编辑工具坑**：本会话多次因 edit 行锚点漂移吃掉代码行（super.onCreate、字段声明、import、`} else {` 等），每次编译失败先 diff 关键文件结构。Kotlin 大文件重写比反复修更稳。
- **设备日志**：Kotlin 事件 `files/logs/events-0.jsonl`（run-as 读取）；native `files/logs/events-native-0.jsonl`；pacman 输出 `files/linux/runtime/session-output/session-output.log`（1MiB×2 轮转）；logcat 标签 `SpatialDesktop`/`SpatialNative`（PICO 只放行 INFO+）。
- **guest-init 变更**：新增 kill（setpgid + 进程组 SIGTERM→SIGKILL）；协议 v4。`scripts/build-guestinit.ps1` 可重编。
- 所有临时探针在 `tmp/`（extract-probe 等），计划完成后删除；`downloads/`、`tools/`、`upstream/`、`SpatialStudio/app/{xkb-asset,guest-bin-asset,rootfs-asset}`、`native/target` 均为 gitignored。

## 5. 本会话结束时未提交但已落盘的关键文件（全部在仓库内）

- Rust：`native/crates/{window-model,host-renderer,wayland-core,guest-shm-client}`（新实现）、`native/crates/{native-bridge,runtime-ipc,guest-init,rootfs-transcode}`（修改）、`native/Cargo.toml`、`upstream/patches/smithay/*`。
- 脚本：`scripts/{build-xkbcommon,build-guestclient,fetch-xkbdata}.ps1`（新）、`scripts/build.ps1`（改）。
- 协议：`protocol/control-schema/v1.md`（v4）、`protocol/golden/*`（v4+kill）。
- Kotlin：`SpatialStudio/compositor-host/*`（新模块）、`spatial-window-host/{LinuxSurfaceSink.kt, LinuxContainerActivity.kt, SpatialWindowHostProvider.kt}`、`app/{SpatialApplication.kt, AppGraph.kt, debug/AndroidManifest.xml, debug/…/RuntimeProbeReceiver.kt}`、`runtime-supervisor/{GuestProvisioner.kt, GuestAppLauncher.kt, RuntimeSupervisor.kt}`、`runtime-supervisor-api/{SessionCtl.kt, ErrorCodes.kt, Ipc.kt}`、`diagnostics/Schema.kt`、`settings.gradle.kts`、根 `build.gradle.kts`（边界）、`app/build.gradle.kts`、`scripts/smoke.ps1`（ipc_version=4）。
- 版本：`versions/manifest.json`；`.gitignore`。

## 6. 立即恢复步骤（新会话）

1. 读 `local://phase3-wayland-surface-plan.md`。
2. 读本交接文档（本文）。
3. `git status` 确认工作树；`adb devices` 确认设备。
4. 从 §3 的镜像问题继续 Step 7 e2e；成功后按 plan 顺序做 Step 8/9。
5. 结束前按根 AGENTS.md §10 完成文档同步（device-validation/roadmap/phase-3/progress/各模块 AGENTS.md）。
