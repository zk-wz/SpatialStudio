# Phase 1 真机验证记录（2026-08-14）

> 设备：PICO Swan / B3110。母文档索引见 `device-validation.md`。

## 11. Phase 1 真机 smoke（2026-08-14）

应用：`com.zkwz.spatialstudio`（Phase 1 产品骨架，标签 Spatial Studio）。构建入口为
`scripts/build-linux.sh`；安装与 smoke 使用 `scripts/install.ps1`、`scripts/smoke.ps1`
（serial 自动取唯一设备 `PB331XPGL6150029G`）。

### 11.1 事实（release 包，dumpsys + logcat 断言全过）

- `dumpsys package`：`versionCode=1 minSdk=35 targetSdk=36`、`primaryCpuAbi=arm64-v8a`、`extractNativeLibs=true`、flags 无 DEBUGGABLE。
- 启动后 `dumpsys activity activities` 仅 LaunchActivity，无 LinuxContainerActivity（release 只建默认容器，符合 FR-001）。
- 运行时 Spatial density 复验 = **2.0**（`SpatialAppScope.density`，即 `SpatialApp.initialize()` 后 `resources.displayMetrics.density`）；`window_spec_validated` 实测 `density=2.0`、`linux-window expectedPx=1920x1080`、`launcher expectedPx=1760x1200`（880×600dp）。与 G1 一致；全局 `wm density`=2.5 不参与换算。
- 冷启动日志链完整：`app_cold_start`(begin/end 共享 spanId, durationMs≥0) → `native_library_loaded`(fields `spatial_native=0.1.0 runtime_ipc=0.1.0 ipc_version=1 rustc=rustc 1.88.0`) → `window_spec_validated`×2 → `spatial_app_ready`。

### 11.2 事实（debug 包，占位容器生命周期，broadcast 驱动）

- OPEN broadcast → 事件序列（logcat）：`container_open_request`(begin) → `activity_lifecycle ON_CREATE/ON_START/ON_RESUME` → `surface_created` → `surface_changed(width=1920,height=1080)` → `container_opened` → `container_open_request`(end, result=ok)。
- CLOSE broadcast → **framework 事实：`closeWindowContainer` 同步返回，Activity 异步销毁**。实测顺序为 `container_close_request`(begin) → `container_closed` → `container_close_request`(end) → `activity_lifecycle ON_PAUSE/ON_STOP` → `surface_destroyed` → `ON_DESTROY`。即 `container_closed` 先于 `surface_destroyed`（此前的计划性描述顺序不成立，以本事实为准）。
- 打开期间 `dumpsys activity activities` 出现 LinuxContainerActivity 独立 task；关闭后消失（无孤儿）。
- 1920×1080 固定 buffer（`holder.setFixedSize(1920, 1080)`）Surface 生命周期与 G1 模式一致；`enableMaterialBackground=false` 路径不回归（主容器 manifest `materialbackground=1` 未改）。
- 诊断导出（「导出诊断包至下载目录」一键按钮 + debug-only `DiagExportReceiver` 广播，同一 `DiagnosticExport.saveToDownloads`：MediaStore.Downloads 直写，无选择器、无权限需求，API 29+ 规则）：zip 含 `manifest.json`（device B3110/sdkInt 36、app 1.0、picoBom 6.0.0、abi arm64-v8a、windows 数组）+ `logs/events-0.jsonl`；`surface_created→surface_changed→surface_destroyed` 同一 `windowId` 可关联。smoke 广播驱动落盘并 adb pull 核对（Debug 39 项 exit 0）。SAF 系统选择器路径已按简洁原则移除（用户确认无需两个按钮）。
- 两个 smoke 变体（Debug 36 项 / Release 18 项）exit 0；报告落 `tmp/smoke-<ts>/report.txt`。

### 11.3 与 G1 的一致性

density=2.0、960×540dp→1920×1080px、SurfaceView 固定 buffer 模式、材质配置路径均与 G1 结论一致；无需要推翻 roadmap 的新事实。

### 11.4 补充事实（2026-08-14 二次补测）

- **设备 logcat 过滤器**：`persist.log.tag=I`（PICO OS 设置），DEBUG 级 logcat 行被系统丢弃；结构化日志的 DEBUG 事件只在 JSONL 里可见，smoke 断言一律用 INFO 及以上。
- **SAF 移除记录**：SAF 系统选择器路径曾实测可用（用户手动导出至下载目录成功，zip 内容机器核对一致）；其后按简洁原则移除 SAF 按钮，统一为 MediaStore.Downloads 直写。曾用 `ui_context_check` 探针证实容器组合树内 `LocalContext.current` 是 ComponentActivity（LaunchActivity）——该探针已随 SAF 路径一并移除。
- **release 上 debug receiver 为 no-op（直接广播实测）**：release 下发 OPEN/EXPORT 两个广播后，无 `container_open_request`、无 `diag_export`、无新 task。
- **CI 无 keystore 落回路径（实测）**：移除 `keystore.properties` 后 `assembleRelease` 成功并打印警告，产物证书为 Android Debug；恢复后重签回正式证书。
- **文件管理器事实**：PICO OS 6 自带 `com.picoxr.files` 只注册 `GET_CONTENT`（选文件），不处理 `CREATE_DOCUMENT`（保存），无第三方可调保存入口；因此诊断导出直写 Downloads 而不是调用 PICO 文件管理器。

