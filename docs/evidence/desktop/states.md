# 三状态桌面集成与驻留

[桌面引擎、窗口管理与导航](README.md)

## Spatial Shell三状态桌面集成与首轮调试

2026-11-07｜用户授权常亮设备 ADB 调试，目标是把三状态空间桌面的统一集成推进到可运行的 Debug 闭环。设备实测 `ro.build.display.id=6.3.0`、Android 16/API 36、fingerprint `Pico/swan/swan:16/BQ2A.260122.002-BP2A.250705.008/20261029154357:user/release-keys`，Spatial BOM 6.1.9；根 `AGENTS.md` 与路线图记载的 PICO OS 6.2.0 是历史平台基线，本节不改写历史，6.3.0 结论不外推。只使用 Windows 端既有 ADB 桥，保留数据，不清数据、不卸载、不构建或安装 Release；本轮调试授权内的业务窗口预算为最多三个自有窗（H=Host 对照、L=Linux 对照、F=Host 文件管理器），未改变用户自有窗口，未执行 rootfs 更新。

### 主机测试、构建与安装

最终干净源码执行 `:spatial-window-host:testDebugUnitTest`、`:app:testDebugUnitTest`、`:app:assembleDebug` 与 `checkModuleBoundaries`，实际 XML 为窗口 510 项 + app 139 项 = 649 项，0 失败/错误/跳过，JNI 导出 41 项；显式 Adb 注入相关 13 项既有脚本测试另计。最终 APK 为 95053118 字节，SHA-256 `b0f4ab67158f8408fb8f2f0fb46b4119c18862b1f2748487ce42a7564693828d`，Windows ADB 保留数据安装、未清数据/自动启动，拉回的 base.apk 摘要一致。随后按本会话授权从正常入口启动，真实 resize 到 1286×615，取得并检查 `host-gpu-output-pixelcopy`，content/instance ready 均成立；临时键盘探针和未经证实的输入/捕获修改全部撤回。构建/安装不代替下述有限运行证据，也不构成完整 DESK/ARCH 或 Release Gate。

### 真实运行与首轮证据

正常 Shared 首页启动后，经现有销毁式确认进入 Full，首次进入成功。Shared 快照 `desktopSchemaVersion=1`、`mode=FREEFORM`、`revision=0`、`transition.phase=IDLE`，`desktop.windows=[]`、`rows/tasks/residency=[]`，各类计数全 0。Full 快照 `stageMode=IMMERSIVE`、`attached=true`，`desktop.windows` 仍为空（没有业务成员），顶层计数 `windows=2`/`panels=2`/`componentLeases=29` 对应 `workspace-management` 与 `workspace-recovery` 常驻控制面：`region:1` 的 `REGION_NAVIGATION`/`REGION_HANDLE` 为 `NONE`，管理面 `BODY`/`WINDOW_HANDLE` 为 `VISUAL_ONLY`，恢复面板 `BODY`/`REQUIRED_PANEL` 为 `INTERACTIVE`。HMD 跟踪为 `STARTED`/`SUPPORTED`，回调样本有效（frames=90）。

Dock 用 Debug `model_workspace_host_capture` 从 Host GPU 输出复制到 680×720 像素，`captureSource=host-gpu-output-pixelcopy`；Shared 主窗另有 `window-pixelcopy` 1760×1200。Shared 确认弹层旧辅助路径返回的 `augment-view` 1160×351 只是 CPU 坐标检查，不能当 GPU 通过；另外两个 augment 仅枚举到尺寸，没有取图。

真实射线经 `model_workspace_spatial_input` 先点击 Dock“调试”开关 `(587, 658)`，实际 GPU 图出现 Host/Linux 按钮；再点击 Host 入口 `(178, 593)`。两份输入回执均 `accepted=true`、`visible/attached/inputEnabled=true`、`capturedAfterDown/capturedBeforeUp=true`、`arbiterAfterDown=CONTENT_HOST`、`upAccepted=true`、`capturedAfterUp=false`。这只证明落点、捕获与配对释放；第二次点击随即触发了下述崩溃，崩溃修复后 Host 已从正常入口重新打开成功，见下节。

### Host 首开崩溃的修复与有限复验

Host 对照窗口首次启动曾使应用进程崩溃：11-07 16:34:17.350 AndroidRuntime 抛出 `IllegalArgumentException: MutableState containing false cannot be saved using current SaveableStateRegistry`，栈位于 `SaveableHolder.register/onRemembered`。源码定位为 `HostContentSessions.safeUiValue` 的自写纯值白名单拒绝了 Compose 包装状态；对照公开[SaveableStateRegistry](https://developer.android.com/reference/kotlin/androidx/compose/runtime/saveable/SaveableStateRegistry)的默认 Bundle 规则后，改为复用平台父 registry 的 `canBeSaved` 合同，未吞异常或全量放行。崩溃后新进程回到 Shared、注册表为空的事实保留为当时结果。

修复后经原正常 Dock 入口重新打开 Host 对照成功：真实 `host-gpu-output-pixelcopy` 为 1760×1200，HMD 跟踪为 `STARTED`/`SUPPORTED` 且 `callbackSample=true`。Host 内真实空间射线操作 `WORK` 分类切换、暂停、选中 `APP07` 与 `SPEED2X` 均成功，输出图像确认 WORK 绿色 16 panes、PLAY、APP07 绿色选中与 SPEED2X；没有使用 `performClick` 或二维 tap 绕过 XR。该复验只覆盖 Host 对照窗口的启动及上述控件，不覆盖三状态桌面、整理/导航、驻留、会话或性能。

### Linux 内容就绪修订与真实像素

上一版 Linux 对照已存在真实像素，但 `contentReady=false`；根因是同尺寸 resize 通知仍增加逻辑 geometry revision，而复用真实 Surface 后 native 就绪被错误绑定到逻辑修订号。修复为同尺寸不再增加 geometry，native 准备条件改用真实当前帧、无 pendingTarget 及实际像素尺寸；上游 Surface handle、实例、presentation revision/generation 检查保持。

最新安装版 Linux 对照的 `contentReady`/`instanceReady`/`instanceFrame`/`prepared` 均为 true，`geometryRevision=contentRevision=3`、`targetsCreated=2`，真实 `guest-gpu-output-pixelcopy` 为 2570×1752。该证据证明 Linux 对照的首帧出图与就绪判定，不证明模式转换、停放/恢复或性能。

### Debug 辅助修正与当前限制

Debug 顶层 `minimized` 的 Elvis/`==` 优先级错误已修正，实际最小化后快照与事实一致；快照补充逻辑/内容修订、真实 prepared、正文与标题生产者就绪、呈现实例及实际租约。统一 GPU 捕获支持 Host、Guest 和指定附件，管理面可通过原 Scene 最小化以排除其对焦点正文的实际遮挡，不把遮挡后的透明 PixelCopy 误报为渲染失败。`model_workspace_spatial_input` 只支持 Host raster，Linux 请求的 `no_raster` 是测试适配器限制，不是业务原生输入故障，也不据此声称 Linux 输入通过。

临时驱动曾误传 `window_id` 而接口要求 `windowId`，由此出现的 Host/F 取图 `IllegalStateException` 不属于 GPU 或生命周期故障；纠正字段后同尺寸真实 GPU 取图成功，试探性的捕获生命周期改动已撤回。键盘检查的绑定 `22:7` 与候选 NEXT_WINDOW、捕获/IME/模态/录制门控均正常，但当前 ADB 组合键未取得生产分派回调证据，不能写成真实快捷键通过，也不能据此认定系统或应用已定位故障；相关 attachment 试探与临时探针全部移除，物理键盘分发待验。

### 三状态、实际尺寸与角色

通过正常 Dock 桌面入口完成取消预览与应用无界：取消保持自由态与修订号，应用只加入显式选择的 H，L/F 不被顺带移动；随后通过同一公共控制器加入 L、显式上下文/窗口导航和列宽调整。H 的真实目标为 1734×1119，L 从真实 2237×1119 改为 2181×1119，内容与逻辑修订同步推进、prepared 与输入门控成立，均有实际 GPU 输出。普通 Host 正文控件点击没有移动画布。

无界→聚焦把宽列带拆为两个可读任务，切换任务并分别保持原 ID；H 的连续位置与 1670×1055 真实内容目标经预览/提交与 GPU 输出闭环。聚焦→无界恢复原 31/39 格列带，无界→自由恢复 H 1760×1200、L 2570×1752。自由→聚焦同时选择 H/L 因 L 当前可读高度超出焦点包络被明确拒绝为 `NO_FEASIBLE_LAYOUT`，源自由状态、修订和尺寸未变；仅选择 H 可成功，L 保持自由，之后可返回自由。该拒绝遵守自由→聚焦不拆任务、不偷缩当前尺寸的设计，不作为故障修补。六个有向转换已有对应操作证据，但不覆盖全部布局/约束组合。

管理成员曾出现真实正文已就绪、标题已有 448×96 GPU 输出而控制仍为 `VISUAL_ONLY` 的循环依赖：公共组件把正文 ready 绑定到标题可见，标题 drawable 又依赖尚未启用的永久 drag owner。现分开正文与 handle readiness；标题以自身已提交帧、绑定和 panel 可见判定生产者就绪，不拿父命中开关反向认证像素，持有中的 handle 租约仍保持到释放，模态阻塞优先。定点复验正文真实射线、标题帧与两个 handle 的 `INTERACTIVE` 成立，完成后不再显示永久“等待界面就绪”。物理抓柄、旧热点命中矩阵与连续拖缩手感未被该快照替代。

最终干净 APK 另用 H/F 完成同列叠放、公共列宽 23 格及共享高度边界：真实内容分别为 1286×615（11 格）和 1286×447（8 格），prepared/输入及业务 ID 保留；F 跨至新工作区再回原列，行数确实从 1→2→1。转聚焦形成一个包含 H/F 的双窗口任务，解散后恢复自由态与 H 1760×1200、F 1200×800 原尺寸，身份均不变。H 的对应 1286×615 实际 GPU 图在最终 APK 已检查；F 该叠放尺寸的独立 GPU 图及物理共列位置/间隙仍未单独取证，不扩大为整套拖放验收。

### 真正 park、业务状态与 Stage 所有权

三业务 ID 保留、暖预算为 2 时，实际淘汰 H 的 ModelWindow/呈现实例，再恢复同一个 ID。最初复验暴露对照状态回到 ALL/播放/1X：Compose 反向销毁顺序使保存 effect 晚于子 provider 注销。现将业务 UiMemory 的保存 effect 放在内容之后，活动 registry 只保留弱引用，并继续使用父平台的保存策略；新增三个真实 Compose runtime/默认 `rememberSaveable` 生命周期回归覆盖替换、重叠旧实例迟到销毁与会话隔离，不复制保存算法。设备恢复 GPU 图保留 WORK、暂停的 PLAY、APP07 选择和 SPEED2X。F 也发生真实 park/恢复并保留 Downloads 蓝色选择；目录导航操作没有取得成功证据，不能写成已进入测试目录。

真实 `Activity.recreate` 首次曾失败为 `PRESENTATION_UNAVAILABLE`：旧/未 attach 的 Stage 已有帧回调，冷恢复在有效 presenter 接管前执行。统一 tick 入口现要求 active、实际 content 已 attach 且自身仍是唯一当前 presenter，不加延时或重试。定点复验返回 `surfaceRecreated=true`，新 scene/新实例、原 H/L 身份、FOCUS 状态和真实首帧成立；隐藏本应用管理面后，H 1760×1200 GPU 图仍为 WORK/PLAY/APP07/SPEED2X。旧回调隔离另由主机回归覆盖，未在真机随机注入追踪丢失或崩溃。

### 媒体业务会话与显式 ADB 传输

关闭本轮 F 后才打开 M，业务窗始终最多三个。设备缺少指定样例时，仅按既有清单下载和校验 14423025 字节的 30 秒 Big Buck Bunny，SHA-256 `badb5340b91a89f7b9910dc42f507bb2afdf857e054012c100d56ea3bde775a6`；给现有 `push_test_cases.sync` 增加可选显式 Adb 注入，复用原差量同步与 finally 清理，CLI 默认不变。13 项既有保留/路径测试通过，实际单文件 diff 上传并核对设备摘要，没有初始化或覆盖用户测试树。

Full 媒体曾收到控制 Service 回执却不暂停/Seek，根因是 `controlMediaPlayer` 只查 Shared Activity 端点。现按实际工作区模式路由：Shared 保留原端点，Full 使用已有 HostContentSessions 的业务控制器，Close 关闭原业务记录，不为操作重建 UI/播放器。最终媒体修订版实际播放，播放保护原因为 `MEDIA_PLAYBACK`，最小化时保持暖驻留；服务 Pause/Seek 到 10000ms 后，使 M 成为被预算实际淘汰的实例，业务快照仍为 PAUSED/10000ms。恢复同 ID 后真实 1920×1080 GPU 图为暂停的 0:10/0:30，随后 Routed Close 确实删除 M 业务记录。声音、光学和 Surface 持续播放体验未证明；文件夹按钮射线被接收但未出现文件 modal，不按该回执宣称弹窗流程通过。

### 有界 CPU/驻留采样与缺失的帧证据

采样 APK 为 `0c5920a87e2fe27488b5217deff3dcf59cbe88ee6f7689456b2d34fe576232ef`（95052246 字节），H/L/F 初始真实内容统一为 1734×1119、2181×1119、1175×783，清晰度/密度及既有 GPU 路径不降级；同一应用内容与设备设置，稳定 5 秒后各采 30 秒自由态与无界态。无界态保留三业务身份，但按真实视口策略减少活跃呈现，不能把该工作负载差当成同功能渲染器提速。改前版本没有获授权前的同条件数据，因此不存在“改前提升百分比”。

首轮 8 MiB 非流式 ring buffer 覆盖超过 62 MB、只剩不足一秒且缺失 App 身份，保留为采集失败证据，不用于统计。按 [Perfetto 缓冲说明](https://perfetto.dev/docs/concepts/buffers)保留同一内存容量并每秒落盘，只做一组定点修正：有效 trace 边界分别为 29.960s、29.985s，通过 pico-cli 离线 daemon/query 分析；App 身份由真实设备 PID、主线程和 trace 的 upid 对照，不依赖 Tiled 缺失的 process.name。自由样本仍报告 7 个 sequence packet loss；无界没有同类丢失，两份均有 `config_write_into_file_no_flush` 提示，不宣称零丢包完整帧证据。

|CPU section|自由 p50/p95/max（ms）|无界 p50/p95/max（ms）|
|---|---|---|
|`ss.stage.tick`|7.213 / 9.985 / 18.355|4.745 / 6.074 / 14.536|
|`ss.desktop.prepare`|0.051 / 0.117 / 0.586|0.052 / 0.229 / 3.604|
|`ss.hit.tick`|1.755 / 4.620 / 9.976|0.620 / 0.980 / 3.426|
|`ss.host.record`|0.105 / 0.169 / 0.392|0.101 / 0.243 / 0.895|
|`ss.host.sync`|0.368 / 0.564 / 1.061|0.377 / 1.266 / 7.078|

两份 `ss.stage.tick` 有效 section 数为 1923/2476，超过 10ms 的 CPU section 为 94/5，不是头显长帧或丢帧计数。无界中规定的一次 NEXT/PREVIOUS_WINDOW 往返和一次 H 列宽 31→32 在主机开始后的 1.00s/8.64s/16.13s 发出，均等到真实 IDLE；没有设备端运动区间精确锚点，因此只交付全段分位与最大值，不把静止稀释后的数值当作纯运动峰值验收。

采样结束真实驻留数从自由的 3 到无界的 1，scheduler targets 为 6/4，component leases 为 65/39，frame hit/occlusion/draw 各为 36/10，residencyFailures 均为 0；但进程总 PSS 从自由采样前 499831 KiB 到无界采样后 519167 KiB，不能宣称内存下降或长期无泄漏。两份 FrameTimeline 均为 0，PICO Spatial diagnose 缺少 `OpenXRClientSpatialDetailFrameTime`，只使用普通离线模式：未证明 GPU/合成器帧时、真实 FPS、热稳、长期泄漏、复杂环境共存或 ARCH-09；后续仅键盘诊断修订也未重复采样。

### 主机纯模型规模证明

临时入口用真实生产类装入 10,000 个冷窗口：`coldWindows=10000`、`initialProjected=1`、`revealedProjected=2`；选中远端 `targetRectX=12399.359999998193` 减 `viewportX=12398.97417962828` 后 Double 重基为 `0.3858203699128353`；`neighborhoodSize=4`、`factsReads=4`、`baseReads=3`、`factsScans=0`、`baseScans=0`，目标 `interactive=true/preview=false/comfortable=true`，10,000 个身份全部保留。临时单例 JUnit 0 失败，0.201s 仅是本机纯模型执行时长，不是设备帧成本；该证明限制在局部选取/投影算法，不扩展为 10,000 真窗或驻留 Gate。

### 证据、清理与未验边界

本轮设备截图、快照、按请求 ID 的回执、原始 trace、可复现 SQL、主题/汇总/HTML 报告与未定根因分类只保留在被忽略的 `tmp` 证据目录，不进入 Git；设备序列号、本机绝对路径、机器配置与截图负载不写入仓库，未记录用户正文。结束时仅关闭本轮自有业务窗并确认注册表为空，恢复本应用管理面；只删除摘要仍匹配的本轮上传样例，保留其父目录和用户测试树。未卸载、未清数据、未覆盖或重置 Linux home、未改用户窗口，未安装环境更新或构建 Release。

HTML 已由性能 skill 的正式生成器产出，元数据/主题、未知帧值与 JavaScript 语法已静态检查；只修正本轮报告中模板把“证据不足”标为 Medium、缺失帧数默认 0 的显示，不改宿主 skill。无头 Chromium 启动失败（进程记录为 failed(127)、无 PID），没有标签页或本轮浏览器进程遗留；未安装宿主图形库、未切有界面回退，HTML 浏览器视觉核验未完成，不影响上述 Android 真机 GPU 证据。

已覆盖上述三状态转换/拒绝、有限整理/导航、实际 park/恢复、一次 Stage 重建、Host 会话与媒体控制和短样本 CPU/驻留观察；不是完整合同全通过。物理捏合、拖缩/重排连续手感、曲面舒适/遮挡与文字可读性、区域入口完整无键鼠流程、真实键盘分发、文件目录导航/媒体文件 modal、Linux 输入适配器、完整 GPU/合成器帧时及热/长稳仍待相应证据；不提升 Release、G0～G6 或未覆盖 DESK/ARCH 合同。

---

[前篇：外壳重构、主线与输入租期（2）](shell-2.md) · [后篇：整理菜单、交互反馈与可用性审计](usability.md)
