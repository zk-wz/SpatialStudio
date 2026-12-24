# 外壳重构、主线与输入租期（1）

[桌面引擎、窗口管理与导航](README.md)

## Spatial Shell破坏性重构与定向验证

2026-11-05｜用户授权在当前 Debug 与 Windows adb USB 连接上对 PICO Swan B3110（Android 16/API 36，PICO 固件 6.3.0，incremental 20261029154357；SDK BOM 6.1.9、SpatialUI 1.2.5，应用 versionName 1.0/code 1）执行定向验证，检查应用级窗口管理破坏性重构后的实际运行、附件绑定、Stage 重建与主线程开销。安装未清数据，未执行 Release、卸载、资料重置或 rootfs 重置，未使用模拟器或为模拟器改代码。

### 实现范围

逻辑窗口由 ShellWorkspace/Controller 持有，SceneController 只承担实例与呈现，逻辑层不持有 ViewModel/Surface 的逻辑职责；窗口与组 ID 稳定，支持 FREE/SPLIT/FOCUS/STACK/ARC。四边移动、四角固定对角缩放，使用独立小碰撞面而非整窗大透明遮罩；内容、窗口与组抓取共用同一捕获所有权并幂等取消；30 秒无拥有输入租约用于失联安全清理，不是追踪丢失延迟。组锚点取首成员并以单位 scale 呈现；Focus 辅窗 0.82 缩放、后移 0.16m；ARC 向内 yaw 上限 120°。捕获中间呈现姿态才转 FREE，完整预设整组移动保留策略；活动成员与主窗分离；最小化/收起只改呈现。目标布局切换为 280ms smoothstep 加四元数 slerp，重定向从当前呈现姿态继续，减弱动效立即生效。眼动仅使用已授权的真实 EyeSamples，250ms 过期隐藏，无伪造零姿态或眼动日志。附件绑定 VM 独立：FLEX 相对源实际呈现，DETACHED 独立，ANCHORED 仅 Stage 坐标锚定、不冒充房间持久锚，FIXED 回附；源关闭不删工具，回附禁止覆盖源现有非空或可见会话。

### 运行验证

真实管理停靠栏按钮选择 2 个窗口、建组、Split 与收起成功；五种布局目标与呈现收敛，Linux targets 保持 2。普通 activate 不改变 Focus 主次与 targets，promote 才切换主次。组收起后两窗 minimized 且隐藏 Host 输入拒绝；恢复后 target 不变、HostBody init1、Linux targets 2；detach/dissolve 合法并保持锚点。Host resize 960×640→1056×704：preview 不分配，结束 IDLE、alpha1、content1056×704、init1；Linux 1440×960→1536×1024：preview targets2，结束仅增到 3，并有真实内容帧。

真实 GPU 面板截图已观察管理栏、分组选中、组 detail、收起架、附着翻译与最终单行脱离工具；它们只代表应用输出的面板本身，不是整幅头显光学空间画面。原生碰撞查询 Host/Linux 各 10 项（内容、拖动、4 边、4 角）共 20/20 命中；最终 Stage 重建后 STACK 重叠并分别 activate，再次 20/20；未注入手柄或手势，不据此宣称真实眼手/手柄操控通过。

翻译：实际列表翻译按钮可打开源 640×509 面板；Window.Callback 共享 INPUT 快捷键 off→on→off 且 Down/Up 均 consumed。固定非联网测试草稿 19 字（Debug 固定 fixture，不记用户正文/机密/本机序列号）。真实测量的脱离按钮转移同一 VM identity/draft，工具 640×509 并显示实际 host 帧；Follow 按钮为 FLEX，源组 SPLIT 移动后工具相对 offset 前后在 1e-7 内一致；组收起/恢复同步隐藏与恢复 FLEX 工具，Host/Tool 各 init1；ANCHORED 后源 FOCUS 重排，工具实际 pose 不变；源新开非空/可见会话时旧工具回附被拒绝且旧 draft 保留；关闭源附着面板后回附按钮回到原 VM/draft 且工具消失。最终追加验证：新单行工具实际 GPU 图、真实 Follow 按钮 FLEX；ARC 组真实 Activity.recreate 后应用 PID 未变、全部窗口 ID 未变、组 ID/ARC/members 保持，绑定 FLEX、同一 VM identity 与 19 字保持，新 scene attached、各窗 IDLE 且 contentFrame 为 true，Host/tool 有真实提交帧；STACK 重叠碰撞 20/20。单独 minimize 源时源与 FLEX 工具均隐藏；关闭该自有源后工具恢复显示、owner 绑定清除、草稿/VM 保持，无主回附被拒绝。

### 主线程对照与采样边界

两次对照均使用同一 Host 加 Linux 连续内容动画、静止几何与头显，各 30 秒；指标是应用主线程 Choreographer.doFrame 回调，不是头显 FPS、最终 GPU 完成或运动中全矩阵。交付 trace 边界 277832246117926..277862244277393，29.998159467 秒；本地报告为 `tmp/session-output-20261104-215034/report.html`，原 trace 为同目录 `performance-data/delivery.perfetto-trace`。报告包含 App、Spatial Engine、Binder、CPU 调度、内存五份六节分析与独立根因分类；实际浏览器渲染通过，五项内容完整、2692 个完整回调/21 个超预算样本与原始查询一致，页面无 JavaScript 错误。

|指标|旧已插桩未缓存版|交付采样|
|---|---|---|
|完整帧|1948|2692|
|Choreographer.doFrame avg|13.683717805 ms|8.288908917 ms|
|p95|42.4535836 ms|10.7806143 ms|
|max|—|15.002448 ms|
|>11.111111 ms 帧|973|21|
|ss.hit.geometry avg / p95|4.6793069 / 32.635273 ms|.324814641 / .4536641 ms|
|ss.host.depth avg / p95|1.9342266 / 2.48265 ms|.833882185 / 1.07336725 ms|
|ss.host.pose avg / p95|1.6741509 / 2.14301 ms|.582527265 / .77657285 ms|
|ss.host.submit avg / p95|.6414684 / 2.0847896 ms|.437055577 / 1.0051772 ms|

交付采样 21 帧超过 11.111111ms；最坏 8 帧合计 101.338803ms，其中 Running 66.750935ms、S 27.660468ms、R 5.837504ms、R+ 1.089896ms。每个锚点约 1 次 requestNextVsync、约 .03ms，没有运行时服务同步阻塞主因的证据。6 次后台并发 GC 平均 60.276ms，不是 STW；ScopedPause 平均 .753ms、最大 1.125ms，21 个慢帧仅 1 帧与其相交 .724ms；FullSuspendCheck 触及 1 帧 3.507ms，范围重叠不能相加。没有 GC 风暴、OOM、GPU 饱和或服务竞争结论；GPU 末端 fence 归属与实际光学帧节奏不可观测。

静态场景缓存已在 capture 前建好，30 秒内 ss.hit.clip/ss.hit.apply 为 0；不能据此推断拖动或头转同样无裁剪，也不覆盖更长运动与共存矩阵。采样 APK SHA-256 为 cdb84613664ca272d8caf961a0260540ad64f5d797248d8ad8cd670e2c0d6848；后续 UI/调试入口小修与列表顺序收敛不在该采样 hash 内。最终 Debug 构建成功，最终 APK 与设备 base.apk 的 SHA-256 同为 1c02215f56c0e9102bfce4cfcaf5ebf84579d0277b57290a3aa922da09f346a9，已保留数据安装。最终包经正常 Shared 入口和真实确认进入 Full，Host/Linux 串行自动打开、均 IDLE 且具有真实内容帧；GPU 输出列表按 Host→Linux 注册顺序稳定排列，逐窗“翻译”按钮实际打开源面板。关闭自有工具和对照窗后，通过 Full 主窗口的真实退出确认恢复 Shared，场景已分离且无残留应用窗口；性能证据仍只对应采样版本。

### 自动检查与证据边界

337 项单测/49 套件 0 失败/错误/跳过；多次 Debug assemble 与 checkModuleBoundaries 成功。theme verifier 0 error、1 项旧警告（ImmersiveEnvironment.kt collectAsState）；placement 5 files 0 violation、2 advisory（containment）。这些检查不构成手势、光学、跨复杂窗口性能或 Release 验收。20/20 为原生 entityOnRay 碰撞查询，真实 GPU 截图为应用面板输出，二者均不替代真实眼手/手柄或整幅光学观感；条件性眼动能力边界与降级未被本轮覆盖。

### 清理与剩余判据

本轮保留数据安装，未卸载、未清应用数据、未重置 rootfs；自有对照窗与工具卡已关闭，设备恢复 Shared 空工作区。已精确删除并分批核验本轮 195 个私有诊断 JSON/PNG，清除自有 simpleperf 数据，设备无 profiler 录制残留；perf daemon/分析会话已关闭。报告标签页释放后浏览器进程仍遗留，直到后续用户反馈时才按核实的实例关闭，不能把释放标签页记为进程退出。本地 trace、报告、功能证据和 GPU 输出截图保留于被忽略的 `tmp/`。四边/四角/组框/眼手切换、布局与动画、PICO 窗口共存光学观感仍待集中验收；Release 与 G0～G6 不在本轮。

## Spatial Shell点击路由与拖动失效修订

2026-11-05｜用户反馈应用商店顶栏无法切换、应用卡片无法操作，注视点可见但点击无响应；底柄与四边均可拖动，但过程卡顿。同时用户确认 Guest 应用与 Linux GPU 的流畅度接近，该改善作为保留基线，不扩张为整套渲染回退。用户上班前关闭常亮，允许有限调试和修复后安装；本轮 Windows adb USB 只读确认在线、`mWakefulness=Asleep`，SpatialStudio 进程不存在，不唤醒、不改常亮、不模拟佩戴或创建窗口。

### 公共输入与动态几何修补

应用商店仍是管理窗口的原业务内容，顶栏为同 owner 的独立附属栅格，二者共用 ModelUiInput。静态检查发现按下缺少 drag target 元数据时不走射线命中，且重建 MotionEvent 不携带 PICO SpacePointerInfo：已让真实选择包使用现有最近 Stage collider 回退，将空间 pressed 转换或按钮选择编码为标准 touchscreen/finger Down/Move/Up，捕获保留空间来源；原生 Up/Cancel 优先于迟到的 pressed 元数据，多指 action index 与真实鼠标事件保持。继续执行原 modal、隐藏、就绪和统一所有权门控，不借用视觉注视点、不按应用名称或层序猜目标。以上修补已静态与主机验证，但没有设备原生捏合样本，不能声称用户现场唯一根因已完全闭环。

手拖路径原先同一 sample 重复 invalidate、重复转换 viewer，且单窗移动递增全局几何 revision，导致无关窗口和平面也重采样。已去掉重复失效，复用同一 viewer，避免同值 Transform 写入；窗口、缩放与附属面板只标脏自身 family，纯视觉轮廓和边框透明度只使遮挡失效。成员/结构变化与 owner 重定位保留完整路径，当前 viewer、精确成对裁剪、原精度和两帧退役不变。没有调整拖动增益、0.3 跟随系数或惯性，没有降低分辨率/频率，没有修改 GPU 生产和提交链；设备息屏，未取得真实拖动 trace，不复用上轮静态 30 秒数据宣称本轮动态收益。

### 无图形验证与息屏交付

最终 Debug assemble、checkModuleBoundaries 与窗口模块 344 项单测/50 套件通过，0 失败/错误/跳过。无图形 JVM 烟测实际调用编译后的输入解码器，检查空间接触 Down/Move/Up、原生 Up/Cancel 终态优先及真实鼠标保留，通过；它不构成 Android View 点击、真实捏合或光学性能验收。SDK 仍为 BOM 6.1.9、SpatialUI 1.2.5；CLI doctor 的 PICO_HOME/Android SDK error 与项目已记录的 Linux Primer 预检缺口一致，未自动 setup、更新插件或安装第二份 SDK，编译和部署复用项目现有全局工具链及 Windows adb。

最终 APK 与设备 base.apk 的 SHA-256 同为 `f8a51d9ea81596adc362c136fb52977b4ebd0b7098fac67c1932b5cb7f4b2c20`。通过 Windows adb 保留数据仅安装，未启动应用；安装后仍为 Asleep，应用进程仍不存在。未卸载、清数据、重置 rootfs/Linux home 或执行 Release。应用商店顶栏与应用卡片的真实注视点击，以及底柄/四边的拖动手感，均保留待用户下班后复验，不标已解决或 Gate 通过。

### 浏览器环境纠正

上轮报告浏览器使用已有图形包装器启动，实际命令没有无头参数；工具释放标签页后该进程仍在。本轮按已核实的独立浏览器实例发送终止并确认 PID 消失，未批量终止用户浏览器。宿主 pacman 日志最后事务为 2026-10-28，项目内浏览器库与包装器亦早于本轮；未发现上轮新增系统图形库，本轮未安装或删除图形库。后续自动浏览器验证显式 `headed: false`，禁止有界面回退，关闭后核对本轮进程退出；规则已写入根 AGENTS。

## Spatial Shell主线整合与输入租期根因复验

2026-11-06｜用户再次反馈pinch极低概率触发、首次进入Full闪退及拖动卡顿，要求按Shell规格整合持续更新的主线，并授权常亮USB真机调试；中途不请求人眼配合，光学项目集中交接。工作分支为`refactor/spatial-shell`，master整合至`5bcb0fe`，保持ShellWorkspace/Controller与Stage呈现分离、单PRoot/Smithay及GPU主路径。设备Swan B3110、Android16/API36、OS6.3.0、增量build20261029154357；BOM6.1.9/SpatialUI1.2.5，官方中文索引语料仍标OS6.1，不把版本差异抹平。

### 整合范围与输入因果链

迁入主线共享凸三棱柱/碰撞实例池、窗口预备、48卡片对照、滚轮缓动、永久DRAG owner三段标题条、置顶/近距例外、常驻透视与650ms场景渐变。碰撞直接采用主线完整成员/优先级/观察点/几何快照，删除旧family显式失效、geometryRevision、独立宽相缓存及hostSortBias；视觉层使用统一ModelWindowLayers，纯轮廓/光标不改变真实命中几何。共享Compose节点记录、提交及退役保持Main Handler，隐藏边框目标惰性创建，Paint/Shader缓存。

修复前真实空间碰撞Down已经被业务View消费，但约2ms后Scene.tickFrame的expired→cancelInput→releasePointerOperations发送Cancel，按钮没有有效Up。根因为ShellInteraction.refresh第三参数原为nowNanos，Host/Guest等调用却传pointerId，立即被30秒租期判过期；不是仅凭点击没变化猜测手势识别。现签名显式要求owner/window/pointer并严格匹配，单调时钟独立采样，触控板换指保留原租期pointer，移除旧重载并迁移全部消费者。临时调用栈探针已从源码移除；局部MotionEvent不重复携带屏幕偏移或PICO空间坐标。

修复后Debug夹具从真实Scene collider进入生产spatialContact，Down保持到35ms后，Up在pressed仍为true且目标/坐标缺失时仍被接受并释放：capturedAfterDown/capturedBeforeUp=true、upAccepted=true、capturedAfterUp=false。正常Dock按钮展开、应用中心入口、原生顶栏设置、设置侧栏“功能”、实际Switch及“稍后”均触发真实业务变化；这证明碰撞/运输/捕获/View点击链，不证明实体手势识别器的到达率或物理pinch成功率。

### 最终Debug运行与GPU像素

最终APK与设备base.apk摘要均为`99ca83cdcfa9af63734f3020dfa40334692c8ab6e3edcdbf693bb86edda5b810`，versionName1.0/versionCode1、targetSdk36。Windows adb保留数据安装时关闭自动启动，随后在本轮授权范围通过正常LaunchActivity→Shared入口→实际销毁式切换确认进入Full，首次进入成功。Debug assemble/checkModuleBoundaries成功；窗口模块378项/57套件与app139项/15套件全部通过，0失败/错误/跳过。不是Release构建或验收。

最终包通过Dock正常启动Linux GPU对照，实际内容首帧就绪、targetsCreated=2；Debug对自己管理的Surface执行PixelCopy得到2570×1752真实GPU输出，画面含正常动画、按钮、分类与48卡片。Host设置/应用中心也从已提交GPU Surface取得1760×1200输出；应用中心“文件管理器→打开”真实新建一个Host窗口，1200×800、body初始化1次、已提交4帧，再关闭该自有窗口。前一版Host对照真实连续提交与最新48卡片画面亦有独立截图。旧capture-window只支持原窗口路径，在Full ECS目标报错，未冒充截图通过；已增加仅Debug的实际Guest目标复制路径并在最终包验证，生产呈现没有回读/CPU上传。

注视开关通过真实设置UI写入schemaVersion1的`shell.gazeCursorEnabled=false`；同一进程Stage.recreate后PID和Main/Dock稳定ID保持、配置仍为false，再由实际UI恢复原true。Stage重建后分类页重置到通用设置，重新选择“功能”才能操作注视开关，未按旧页面坐标盲点。滑窗为64槽/160ms、至少80ms真实新样本，稳定后临界阻尼移动；不让显示帧重复读旧样本增加置信，不影响点击目标。实际64×64光标GPU纹理中心RGBA为12/14/18/255，白边/小光晕、透明四角；边线端部透明渐变及平面柔光有像素证据。HandTrackingProvider实测STARTED/SUPPORTED，但当前无新鲜实体手样本，不能把订阅成功写成近手hover通过。

### 动态性能与诊断时序

授权40秒Trace包含30秒现有Main/Dock重叠、分离和跟随/惯性回放，不额外弹出矩阵窗口；采样APK摘要为`e8159636914ce79a6b93e9aec6b0d183cbbc09f75174dc108b14a2a5e907e8a9`，后续仅Debug取证改动不伪称同一采样hash。3553个完整正dur doFrame平均7.570821ms、p9510.742385ms、最大17.451614ms，72个超过11.111111ms；末尾dur=-1帧剔除。Trace有8192字节被覆盖，记录6095 buffer chunks、585 chunks及1131 patches丢弃，局部完整帧不等于所有子事件完整，不宣称无损。

可见self预算以Stage未细分工作约3.222ms/帧、hit约1.473ms/帧为主，Shell求解约36.3微秒/帧，Host record平均约283.7微秒/次（995次）；父子不重复相加，self含等待/未插桩工作，不全部等同纯CPU。无动态ss.hit.mesh_upload。两条尾帧有4.058/4.963ms FullSuspendCheck及3.728/4.580ms App睡眠，同窗HeapTaskDaemon工作；约65ms并发GC不是65ms STW，也没有泄漏/OOM/GC风暴结论。

Binder已沿flow配对Runtime binder:5428_B，reply仅23～45微秒且全程Running，无服务队列/锁主因证据；Top3帧Runnable最长149微秒，总等待不足0.6ms，没有调度饥饿证据。XR表3595帧归属com.pico.spatial.runtime，观测16 Miss/75 Early；Top3 App慢帧与Runtime Miss零重叠，全部72个慢帧中8个与6个Miss相交，仅相关、不推出APK GPU饱和或头显FPS。Stage未细分函数、分配调用栈、最终显示归属与真实头动仍缺证据，后续沿既有渲染专项，不新增平行优化清单或猜测性降画质。

回放最初出现3/663射线差异，均在同一帧移动后沿：Debug诊断在ECS位姿更新后、碰撞实例完成提交前比较了不同帧状态。只将诊断投递到完整帧提交后，点位/频次/精度不变，生产碰撞不加特判；最终回放2678帧、1070重叠帧、663次原生射线零差错。这不是实体pinch、移动头显或其它PICO窗口共存光学验收。

### 崩溃、证据与清理

用户原首次进入崩溃的既有记录为2026-11-05 20:38:24、PID18892、RenderThread SIGSEGV/SEGV_MAPERR，栈含SkiaDisplayList::updateChildren、RenderNode::deleteDisplayList和DrawFrameTask；与另一条主线RecordingCanvas主线程崩溃不混为同一事件。已迁入共享Compose Main所有权及入口/清理Main.immediate契约，后续正常进入、重建及限定回放未观察新应用崩溃；旧原生SIGSEGV唯一根因和长期稳定仍未证明。PID10763的后续退出为SystemUI USER REQUESTED/FORCE STOP，不当作另一条原生崩溃。

本地功能证据位于`tmp/shell-integration-20261105-204729/`：`lease-failure-before.log`、`ray-committed-replay.json`、`final-apk-normal-entry.json`、`final-apk-linux-state.json`、`final-linux-gpu-output.png`、`final-gaze-setting-off.png`、`final-app-center.png`、`final-apk-settings-stage-recreate.json`及`final-apk-app-center-launch.json`。性能完整Trace、报告数据、五主题输出/路由、独立根因分类和HTML位于`tmp/session-output-20261106-011933/`；SQL原始JSON在其`performance-data/performance-data/`，非历史输出的复用。PerformanceKB专用后端未暴露，按不可用回退使用当前Trace证据，不伪造KB检索或完整门控。

使用已有WSL→Windows工具runner及项目内忽略的配置调用Windows adb，未改Linux USB授权。261105更新提示只点“稍后”，既有261103环境、rootfs/Linux home和用户数据未更新、卸载、清除或重置。自有Host/Linux对照与文件管理器均关闭，最终仅保留Full主窗/停靠栏，输入捕获已释放，注视开关恢复原true；328个自有诊断请求对应656个精确JSON/PNG候选路径全部核验不存在，设备自有Trace删除，分析会话及自有perf daemon关闭，本地证据保留于tmp。浏览器未重新打开，未安装宿主图形库。

集中手测只保留实体pinch的页签/应用启动成功率、开关/延迟光标与近手局部柔光观感、四边四角/组布局/工具卡的真实操作与非线性动画、首次进入及持续使用稳定和复杂PICO窗口共存。自动运输、射线、局部像素及限定回放分别限定结论；Release、G0～G6和Shell最终头显验收不因此关闭。

---

[前篇：系统返回与浏览器后退](return.md) · [后篇：外壳重构、主线与输入租期（2）](shell-2.md)
