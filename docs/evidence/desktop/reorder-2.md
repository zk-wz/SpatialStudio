# 真实成员、可见性与拖动（2）

[桌面引擎、窗口管理与导航](README.md)

## 整理菜单遮挡、手柄拖动与光标入口修复（静态交付）

2026-11-09，用户报告 Full Stage 三项体验问题：进入后能看到注视光标但找不到关闭入口；初次进入首页应用点不动，打开一个应用后才恢复；从 Firefox 底部“整理”→“无界桌面”→“应用”后，整理菜单继续浮在工作台上，管理条被半黑渐变遮罩压暗、左右各多出一块半透明空白玻璃，pinch 有高亮但不能拖动；取消菜单后遮挡消失但拖动条问题仍在。

### 只读证据

读取设备最新 `files/logs/events-0.jsonl`（上一安装版本，非本轮新 APK）。Firefox 的 `desktop_content_preparation` 记录：`target_width=2125`、`target_height=1119`、`content_width=2151`、`content_height=1210`、`first_content_frame=true`、`surface_attached=true`、`resize_phase=FADING_OUT`。目标与实际内容不一致，`ModelWindow.contentPrepared` 的精确相等门控不会就绪；8 秒超时后 repair 只重解计划，未把 `ModelWindow.geometry` 改成真实 committed 尺寸，导致 handle 永久停在 `VISUAL_ONLY`。这解释了“pinch 有高亮但拖不动”和过渡期正文淡出造成的发暗观感。

整理菜单停留在工作台之上，是因为“应用”只调用 `applyPreview()`，没有关闭菜单；菜单作为 `WINDOW_ACTIONS` 面板仍以默认 `caster=true` 注册到 occlusion，后面的工作台 family 被压到 0.5 alpha 并生成羽化遮罩。管理条左右两块空白来自固定 476dp 三段 chrome：LEFT 164dp、RIGHT 88dp，管理成员/常驻工作台没有对应按钮但空白玻璃仍绘制。`WINDOW_HANDLE` 对管理成员使用正文 `ready` 作为门控，正文 resize 未完成时视觉高亮但 hit lease 已关闭。

### 修订

- 整理菜单在“应用”被接受后关闭；窗口从自由变为管理成员时也关闭。菜单底部“取消”改为主操作，“关闭窗口”降为次要操作。
- `WINDOW_ACTIONS` 面板注册 occlusion 时 `caster=false`，保留 receiver，不再压暗工作台。
- 新增角色度量：自由窗口保持 164/224/88dp；管理成员收缩为 68/224/68dp；常驻工作台隐藏左右空段，只保留全宽标题/拖动条。`ShellFrameLayout.titleRect`、chrome 附件尺寸/位置与拖动命中共用同一度量。
- `WINDOW_HANDLE` 就绪改为 `frameReady && dragHandlePrepared`；`ShellComponents` 对 handle 直接使用 `handleReady`，正文仍按自己的像素就绪。
- 尺寸事务允许 2px 合法 configure 取整；真实 committed 尺寸与目标差异更大时立即以 `INVALID_CONSTRAINTS/content_size_mismatch` 失败并 repair。repair 在重解前调用 `adoptCommittedGeometry`，把逻辑几何、sizing 与真实内容对齐。
- 初次 Stage 切换在首页纹理真实可见后允许内容输入，不再仅因 `switching` 丢弃首页点击。
- 工作台底部新增“注视光标”开关，与设置→功能→空间交互共享同一持久化值。

### 静态检查与安装

```bash
bash SpatialStudio/gradlew -p SpatialStudio :spatial-window-host:testDebugUnitTest --console=plain
bash SpatialStudio/gradlew -p SpatialStudio :app:assembleDebug checkModuleBoundaries --console=plain
./scripts/install-linux.sh --configuration Debug --no-launch
```

窗口 host 全量 JVM 测试、Debug assemble、模块边界通过；APK 96069038 字节，SHA-256 `6032d6bdc2e19247e83353e18e346ff9db0aeacc6934942a6932a217545a407f`，通过既有 Windows ADB 桥保留数据不启动安装。未启动应用、切模式、开窗、输入、截图或运行 Guest/测试；没有 Release、模拟器或新 G0～G6 验收。

### 待用户手动复验

1. 工作台底部“注视光标”关闭/打开，确认黑点即时消失/恢复，重启后保持；设置页同一开关仍可用。
2. 初次进入后立即点击首页应用，确认不再需要先打开一个应用；若仍失败，读取首次按下的 target/raster/exposure/`switching` 诊断。
3. 打开 Firefox 与文件管理器，从窗口“整理”→“无界桌面”→“应用”，确认菜单自动关闭、工作台不再被半黑遮罩压暗、管理条紧凑且可见条可拖动；取消后不再出现左右两块空白玻璃。
4. 回归无界初次朝向、换位抓拖、当前工作区全展开及最小化/恢复；失败时读取 `desktop_content_preparation`/`desktop_transition_repair`，不清数据重试。

原故障在最终成品上的操作结果、菜单遮挡是否消失、管理条光学与实体 pinch 成功率仍待用户确认。本轮代码修订、单测、构建和安装不是端到端故障已解决的证据。

## 工作台输入、外壳几何与桌面尺寸准备修复

2026-11-10，目标 Swan 真机、Debug APK、PICO OS 6.2.0。用户报告 Full Stage 工作台页签/底栏和首页最近应用无响应、常驻工作台拖动条变方且左右有半透明凸起、管理成员标题不均匀、整理菜单与工作台形成两套管理面、注视点与高亮偏移、终端加入无界准备超时。本轮先按共享路径定位，再同时覆盖无界与聚焦。

根因与修订：

1. `ModelHostedSurface.blocked` 从普通 getter 读取 `contentInteractive`；Host 正文栅格首帧可见性不是 Compose 状态，首次组合时 `blocked=true` 后不会失效，`pointerInput` 永久消费全部触点。现以 `ModelWindow.hostBodyVisible` 和 `ImmersiveScene.managementBodyVisible` 作为可观察状态，在窗口 tick/首帧提交后刷新；`acceptsContentInput` 在首页纹理真实可见后即允许内容输入。
2. SDK 附件尺寸只在创建时生效。自由→管理把 chrome 从 164/224/88dp 改成 68/224/68dp 后，标题附件仍保持旧 224dp 栅格并被拉伸，左右按钮按新宽度布局，形成不均匀竖条和错位。现自由/管理统一 164/224/88dp 稳定几何；管理角色只换透明动作层和单一实底标题胶囊；常驻工作台标题 Host 绘制全宽胶囊，`WINDOW_HANDLE` 只在 hover/grab 高亮，不再随 `chromeProgress` 淡出。
3. 窗口整理菜单原含 `DesktopStatus`、预览计数和另一组应用/取消，与工作台重复；`dismissOnOutside` 与只开不关的按钮使再次点击收不回。现菜单只保留局部动作，产生预览即关闭，由工作台唯一预览/提交；按钮改为开关，菜单不再被同一次外部按下 dismiss 后重开。
4. `prepareDesktopSize` 原用 `resizeMotion.begin` 淡出到 alpha 0 并关闭正文平面，终端在 prepare 阶段失去 frame callback，8 秒超时后才由 repair 恢复。现 `beginDesktop` 在 `PREVIEW/WAITING_FRAME` 保持 alpha 1，真实目标帧到达后直接 IDLE；超时仍保留最后真实呈现并进入 FAILED。
5. 注视光标原追窗口均值，固定注视时落后于真实 gaze 高亮；现稳定后以最新样本为目标，保留临界阻尼平滑，不改变真实点击目标。

设备操作与结果：

- 通过 Debug `model_workspace_state` 确认工作台/管理窗口 `hostBodyVisible=true`、`contentInteractive=true`、`blocked=false`、`bodyInputEnabled=true`、`bodyInputAttached=true`。
- `model_workspace_spatial_input` 在工作台 `(560,202)` 注入一次 Debug 空间接触，页签从“窗口”切到“空间桌面”；截图确认选中态变化。该结果证明生产空间命中与 Host 输入路径，不是实体 pinch。
- `model_workspace_host_input` 在首页最近应用 `(180,300)` 打开文件管理器，`(620,300)` 打开 Firefox；证明首页 Host 正文输入恢复。未使用实体 pinch。
- `chrome-left-foot` 注入“整理”，菜单面板出现且只含局部动作；再次注入同一按钮后面板消失，证明开关生效。菜单截图无重复 `DesktopStatus`/应用/取消。
- `chrome-title-foot` 捕获为 448×96 的均匀 224dp 胶囊（当前密度约 2），无左右色段；`chrome-title-workspace-recovery` 捕获为 952×96 的全宽胶囊，无方形面板或左右凸起；两者都是 Host 栅格 PixelCopy，不是头显最终合成。
- foot Linux 窗口 `win-5012662a-e55c-4dda-b134-576ce84ef5f1` 经 Debug 命令加入无界：预览目标 1566×951，应用后真实内容 1566×951，转换 IDLE、无 repair；应用日志 `desktop_content_preparation` 的 `resize_phase=PREVIEW`，不再 FADING_OUT。随后切到聚焦同样完成 1566×951 提交，转换 IDLE。
- 未使用实体 pinch、已取得工作台全宽胶囊的 Host 栅格但未取得头显最终光学合成、未验证注视光标实际观感、未走完自由窗菜单的完整预览/应用路径；这些仍待用户手测。

构建与安装：窗口 host 全量 JVM 测试、Debug assemble、模块边界通过；APK 96071826 字节，SHA-256 `67672d364e14d2416910904421f60fc0af95379a3fab7b5d1a14e72d678500c9`，通过既有 Windows ADB 桥保留数据不启动安装。设备证据只保留在忽略的 `tmp/device/`；未清除用户数据、rootfs 或其它应用窗口。Release、模拟器和完整 G0～G6 不在本轮。

## 整理态拖动 AGSL 色值 uniform 崩溃与修复

2026-11-12，目标 Swan（PB331XPGL6150029G）、Debug APK、PICO OS 6.3.0。用户报告两端合并后的无界桌面进入整理时拖动成员闪退，且吸附网格未出现。当时设备未连接，无法取栈；设备重新连接后读取 `logcat -b crash -d`，确认崩溃发生在旧包的吸附网格 AGSL：

```text
java.lang.IllegalArgumentException: attempting to set a color uniform using the non-color specific APIs: dotColor 10
  at android.graphics.RuntimeShader.setColorUniform(RuntimeShader.java:332)
  at com.zkwz.spatialstudio.windowhost.ShellDesktopPreviewKt.ShellSnapGridContent$... (ShellDesktopPreview.kt:157)
```

这是旧包 `RuntimeShader` 的 `dotColor` uniform 类型与 `setColorUniform` 不匹配，发生在第一张 `SNAP_GRID` 卡绘制时，因此用户先看不到网格即闪退；不是 PRoot、Guest 或窗口内容故障。随后代码已移除该 `RuntimeShader`，改为 `drawWithCache` 内缓存 `FloatArray` 点批，一次 `drawPoints` 画基准点、一次画高亮带；同时补齐拖动 GHOST 的不可投影槽位/geometry 空值保护。当前 APK 96357261 字节、SHA-256 `a1389325de5533de12d726b3cdbd3c83371fad8c6544db60b79da23bc93566e1`，已保留数据不启动安装，安装时间 2026-11-12 22:45:19。

未启动应用、未注入输入、未截图，当前修复后的焦点边框、焦点切换、拖动换位与网格光学仍待用户手测；旧栈只证明旧包崩溃根因，不证明新包已验收。Device 的相机服务同期 tombstone 与本应用无关，不纳入本结论。

2026-11-12 23:18，继续用同一 Debug/设备复测整理拖动。应用侧 `desktop_gesture` 记录 `span`/`move` 在约 80–125ms 后以 `cancelled` 结束；同一时间窗系统日志出现 `notifyWindowInfoChanged: state: added/removed` 的 `1024×896` 空间窗口和窗口焦点切换，而手指的 `ViewRootImpl` 指针仍按下到之后约 0.5s。该窗口尺寸对应拖动时首次创建的 `SNAP_GRID`/GHOST `AttachmentPanel`：卡片创建本身改变了系统焦点，输入被取消，因此表现为“捏合仍未松开但拖动断开”，网格也来不及稳定呈现。该轮尚未安装带取消栈的版本，窗口新增/移除与卡片创建的因果由尺寸、时序和代码路径共同确认，不是 PRoot/Guest 或手势未捏住。现已改为进入整理时预建可见列的受限网格/落点卡，手势期只切换 alpha/active 可见性，不在拖动路径创建 AttachmentPanel；新包待用户复测。

---

[前篇：真实成员、可见性与拖动（1）](reorder.md) · [后篇：管理模式往返、翻页与长帧](handoff.md)
