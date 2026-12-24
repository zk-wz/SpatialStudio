# 整理菜单、交互反馈与可用性审计

[桌面引擎、窗口管理与导航](README.md)

## Spatial Shell整理菜单与固定边缘点阵修复

### 用户事实与根因

2026-11-08，用户报告点击“整理”后右侧菜单文字极小、无法阅读，窗口边缘点阵像是随视线平移；要求点阵原本固定在边缘，视线只激活附近的点。这两项按用户实测事实记录，没有重新运行旧版来确认，也不以此前视觉成品或整合验证覆盖本次反馈。

菜单根 Column 只声明 fillMaxWidth，却由入口强制设为 0.46m，未给附件内容明确宽度；本次改为 340dp 实际测量，按所属 contentGeometry 的每像素米制呈现，复用已有 Full 面板背景、原 PicoTheme 文字和 SDK 按钮，不放大全局字号。Frame reveal 原先将整块点阵贴片中心连续赋为注视/近手落点；本次让显示贴片仅在窗口固定格距的整数位置切换，首尾限位也保持同一相位，视觉点的窗口坐标不因激活点变化而平移。四条真实边缘命中域、角标、注视光标及输入所有权不变；仍复用原每边 64px 目标，不增加逐点实体或 GPU 目标。

接口沿用 Spatial SDK 6.1.9 的 [SpatialView](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.content/-spatial-view.html) 和 [AttachmentPanel](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.content/-attachment-panel-builder/-attachment-panel.html)，不改 Stage、公开输入 API 或附件生命周期。中文站根 llms.txt 本次返回首页，未把首页作为接口依据，改核对版本匹配的官方 API 页面。

### 构建、安装与有限运行

设备只读属性为 PICO OS 6.3.0、Android 16。本次 Debug APK 为 95053782 字节、SHA-256 `22d52433cc55887dc0586e2b9c19edb6ace87cc81bb5480cb270cdbe1ced388c`；经既有 Windows ADB 入口保留数据覆盖安装，start=false，已装 base APK 摘要相同。覆盖安装按 Android 常规结束旧应用进程；安装前有一张用户 Guest 业务窗，没有通过清窗命令、卸载或数据重置处理它，运行检查只在更新后业务注册表为空时进入 Full，不以用户窗口做测试资源。

执行 `source scripts/lib/linux-common.sh && bash SpatialStudio/gradlew -p SpatialStudio :spatial-window-host:testDebugUnitTest :app:assembleDebug checkModuleBoundaries --console=plain`，513 项窗口测试、0 失败、0 忽略，Debug 和模块边界通过；本轮未重跑 app 的 139 项旧整合测试。新增三项行为回归覆盖同一格内不移动、跨显示邻域仍为同一组窗口坐标格点、极窄/长边和两端限位仍不失相位或侵入角区。UI 样式检查将两个修改组件与实际 PicoTheme 父层 ModelPanels 一同检查，0 错误、0 警告；单独只扫组件曾因缺少祖先而报 R1，未通过添加重复主题绕过。

运行预算为一张自有 Host 对照窗，无 Linux 新开窗、无矩阵重跑。正常启动、稍后入口和空业务状态下 Shared→Full 就绪后，从 Dock 的既有 Host 入口开窗；首次等待使用了不属于 windows 节点的 contentReady 字段而超时，读取真实 prepared=true 后修正检查条件，没有再开窗或重试原动作。以既有桌面命令将该窗纳入无界桌面，取得常驻标题；通过实际 Stage 碰撞几何接触 fixture 点击所属“整理”按钮，菜单稳定后 PixelCopy 真实 GPU 输出为 680×476，标题、作用域说明和按钮均可辨识且未裁切。该接触 fixture 证明所测目标的运输/绘制，不证明实体捏合识别。

从实际菜单“取消”退出，确认所属面板退役，再恢复原自由多窗，仅关闭本轮唯一自有窗并收起 Dock 调试控件；结束业务注册表为空，Stage 保持 Full。PNG 与去除头眼位姿的结果摘要只保留在被忽略的 tmp 证据目录，不进入 Git；未点击环境更新、启动额外 Guest、卸载、清数据或构建 Release。

### 未证明项

GPU 像素不等于头显光学字号验收，固定格点回归不等于实际眼动/近手观感。待用户在最终安装版确认：整理菜单同距离阅读是否舒适；沿边缘移动视线时原格点不平移、只有邻近点被激活；四边拖动及四角缩放是否维持原手感。局部亮度切换、遮挡共存、性能/热稳与 Release、G0～G6 均不因本次有限检查提升状态。

## 空间桌面可用性反馈与重构审计

### 用户事实与本轮边界

2026-11-08，用户实测聚焦桌面选择小面板不能滚动，应用较多时无法选全；文件管理器与 Firefox 设置聚焦后只有一窗可见；加入聚焦后无法正常拖动。用户要求管理面复用正常窗口的容器、底栏与边框，后台任务以缩小动画收到左侧纵列，展示不持续刷新的低分辨率冻结缩略图；管理成员的移动/尺寸入口必须可发现且能操作，不能把旧外壳直接全删。无界桌面也未达到预期，目前没有更具体的用户复验步骤，不据此改掉已确认的无界列带/曲面设计。

用户另要求注视附近有高亮边线和固定点阵；系统确认 pinch 抓握后，不依赖继续注视，亮度、光晕和高亮邻域都增强；近手直接抓取需足够容错。要求评估模拟器是否适合调试，由 Agent 依实际能力选，不强制使用。以上报告作为失败事实，不重新操作用户两窗来确认。

### 只读现场与源码事实

本轮仅通过既有 Windows ADB 读取当前 Debug 结构，不启动、切换、缩放、关闭或重新分组用户窗口。快照为 FOCUS、revision=10、活动任务5；两张业务窗分别属于任务5和14，各含一名成员，后台成员保留业务记录但没有当前呈现实例，转换ID14处于IDLE且无失败。这说明当前实际不是两成员同一任务；不能从末态快照反推出用户当时点击序列，也不能据此把用户报告归为误操作。

正常窗口页 ModelWindowList 的选择按钮统一发 SwitchMode，而 ShellDesktopController 在目标模式等于当前模式时直接 Unchanged；因此“已在聚焦时选择多个窗再点聚焦”不是合并为一个任务，属于入口语义缺口。真正 CreateTask 与加入当前任务是其它入口，当前页面没有把这种差别交代清楚。ShellFocusLayout 对一个活动任务会投影全部非用户最小化成员，本轮未证明它在同一任务内漏投一窗。

ShellDesktopPresentation 只创建预览候选和无界边缘卡，未创建聚焦后台任务的左侧空间架；FocusIndex/FocusRegionBody 仅在控制面内显示文字索引。ShellSceneController 的收纳目标只作小幅左移及淡出，未设置缩小目标或对齐真实任务架槽位；背景正文变为冷条目后没有卡片替代，不能称为已实现台前调度式收纳。

ShellDesktopControls、FocusIndex、ShellRegionControls 把多组动作放在固定高度列表之外，列表仅分剩余 weight，必须重新审计最小视口和完整输入链，不能因为存在 LazyColumn 就认定能滚动。本次读到恢复面 prepared=false、hostFrames=0、uiView=0，以及可见管理成员 titleFrameReady=false、仅一项 Frame hit lease；这只是当前就绪快照，不单独证明用户操作时滚动/拖动失败的唯一根因。

管理成员保留 WINDOW_HANDLE 的策略，但实际新抓取还依赖真实标题帧；FOCUS 标题拖动只构造受区域约束的 MoveFocusMember 预览，TILED 标题拖动只寻找其它成员接收位置，不能等同自由位姿拖动。区域另有专用抓手，但它不是成员抓手，不能把“存在内部命令/区域柄”当作用户能移动成员的证据。

当前 head/hand provider 均为 STOPPED/NOT_IN_FULL_SPACE，无有效回调样本；逻辑 StageMode=IMMERSIVE/attached 不等于系统此刻仍在有效 Full Space。因此没有继续动态复验、造样本或唤醒设备，标题/工作台就绪末态也不能解释为用户在前台操作时的唯一故障原因。本轮只读了现有 native 轮转日志的事件名称统计（846行，含frame_presented/frame_upload/window_visibility），没有记录正文或窗口像素；产品没有完整的桌面命令操作日志，不能由这些事件还原建组点击序列。

ShellHandProximity 明确只采掌心/食指尖做视觉接近，没有独立 pinch 识别或输入派发；生产拖动沿 SDK 实际 targetEntity/SpatialDragValue。当前 Frame 的 TARGETED/GRABBED 主要共用同一画笔，只提高 alpha，边缘 focusGain=1，且 GRABBED 取决于拖动而非完整确认按压状态；因此不能据此声称已有独立近手抓握、扩大高亮范围和更强 Bloom。

### 调试载体与未证明项

Linux CLI doctor 读取 BOM6.1.9、知识选择6.1、CLI0.6.0；其 Linux PICO_HOME 未配置，不能据此认定项目全局 SDK 不存在。项目构建由 linux-common.sh 独立发现 SDK/JDK；本轮未 setup、安装第二份工具或运行依赖该缺项的 CLI 模拟器/MCP。Windows ADB 既有桥单独返回 version1.0.41，现场读取沿该链，不走 Linux 客户端。

Linux doctor 概览原值为 CLI=`0.6.0 (public)`、Plugin=`null`、SDK=`found/6.1.9`、PICO development knowledge=`6.1`、Emulator=`null`、Editor=`null`；Node v24.21.0/npm12.2.0 可用，整体 FAILED 由 PICO_HOME/Primer 环境检查产生，版本最新性未刷新。这不枚举或否定 Windows 已有工具，不自动 repair；未把 Linux CLI 的未配置状态写成真机不可调试。

主代理亲审 Host 的 GraphicsLayer→Main RenderNode/HardwareRenderer→SurfaceRenderTexture 和 native 每窗FBO/最终blit：现有共享VideoMaterial仍是实时源，Debug PixelCopy/Bitmap不能直接变成冻结缩略图。Guest的tree.rs/linear.rs明确含CPU mmap与纹理上传，之后才GPU合成/输出；已修正协作规则里“L1 GPU copy”的误导简称，不据路径名宣称GPU-only或零拷贝，也未把这项调查扩成导入路线重写。新冻结方案必须从已有合成结果一次GPU降采样，源帧认证、fence、取消/退役与预算留在实际生产者边界；尚无低清冻结成品，不能标为已实现。

调试载体选择真机。既有[Windows PICO模拟器记录](../distribution/build.md#pico-emulator-61-管理页窗口化导航)记录x86_64/无KGSL、空间screencap不含合成窗口和Stage默认面板不渲染；旧版 Linux Guest 对照环境不运行Android/PICO宿主，不能代验Full。此处依据已有版本记录，未枚举当前Windows模拟器或假定新版永远不支持；由于真机已有实际GPU取图入口，本轮不下载/启动模拟器碰运气。光学、近手和最终动画仍必须目标真机取证，静图不证明连续运动。

官方[台前调度说明](https://support.apple.com/zh-cn/guide/mac-help/mchl534ba392/mac)确认一个群组的多个App共同展开、其它组在左侧；冻结低清图是本项目用户要求，不假称Apple采用同一实现。已读[PICO中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)（语料OS6.1）、[空间手势](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_交互_空间手势.md)和[HandTrackingProvider API6.1.9](https://developer.picoxr.com/spatial-api/6.1.9/trackingpack/tracking/com.pico.spatial.tracking.hand/-hand-tracking-provider/index.html)：关节姿态不等于确认pinch，直接近手需要核对真实SDK事件及目标，不用接近推断抓握。

本轮未改产品代码、未构建或安装新APK，没有宣称故障已解决。正式规格、当前实现/指南、进展和路线图已同步；执行由[可用性实施Plan](../../plans/desktop/usability/README.md)在新会话组织。后续相关调研合并一个Scout、已定执行合并一个Sonic工作包，主代理亲自审计与验证；本次已启动的两个只读Scout已结束，未再加开、复用或派审计代理。


本轮文档静态检查：TODO校验235项通过，11份修改/新增文档的772条本地路径与锚点全部存在；未运行产品测试、Gradle构建或安装，未生成临时探针/驱动。代码与设备故障状态保持未解决，下一步严格按已保存Plan在新会话实施。

## 空间桌面可用性重构静态交付

### 范围与实现

2026-11-08，按[可用性Plan](../../plans/desktop/usability/README.md)实施上述用户反馈。本轮主代理审计状态、算法、GPU/资源与输入所有权；只派一个Scout合并SDK/平台事实调查、一个Sonic批量迁移UI和中英文资源，没有审计子代理。本轮未执行单元测试、启动应用、进入Full、开业务窗、运行Guest、截图或注入输入；只构建和保留数据不启动安装，不把此前授权或旧版证据移作本版运行通过。

- 工作台复用普通ModelWindow/Host栅格/Frame/toolbar/resize，保留不可关闭和最小化的恢复角色；有界Lazy视口承载列表与编辑项，跨页共用选择。CreateTask与MergeTask明确区别于全局SwitchMode，同模式多选不再被模式无变化吞掉；容量不足提出合法真实尺寸预览，保存原自由尺寸，不暗拆任务或拉伸正文贴图。
- Host从原GraphicsLayer经HardwareBufferRenderer生成GPU源，等待真实fence后，以硬件Bitmap在独立SurfaceRenderTexture绘制一次全尺寸过渡帧和低清图；共享节点仍由Main录制/提交/销毁。Guest在原compositor线程从认证FBO之后GPU复制，保留方向、圆角与alpha，异步轮询fence，不重导入窗口树、不改变原L1路径、不CPU读回。
- 左侧任务架使用稳定任务身份与固定参考，可见最多3卡，滚动/翻页访问其它任务；后台图不订阅源更新。统一调度器将独立全尺寸冻结帧缩小到实际卡槽，再由低清图接替；恢复先认证正文再展开并交还输入。快速反向保留原轨道值/速度；出架起点使用原页槽，入架使用目标页槽，翻页只重定向相关在途轨道。
- 管理成员保留真实可抓标题及就绪前底柄，拖动显示合法预览；整体底柄按曲面实际包络定位。无界整理态共享宽高分隔有自己的真实命中，拖动只预览，松手应用一次，取消不提交。正文滚动、导航带和任务架滚动分开。
- SDK6.1.9实际事件含DirectPinch、pressed和targetedEntity，沿原确认/捕获链使用，不以接近或视线推断捏合；局部Frame/区域/分隔命中厚度8cm，正文仍为薄平面，不跨主体改派。确认按压即增强亮度、halo和激活邻域；窗口格距/相位固定，缓存画笔/Shader，不建逐点实体或全场Bloom。

低清长边384px、保持比例，输出队列上限2；低清缓存预约32MiB、包含全尺寸过渡与Host源scratch的合计预约96MiB，按RGBA和256字节行对齐计算。此为有界预约而非vendor实际buffer分配；Debug标记allocationMeasured=false。失败保留旧拓扑并拒绝交接，不重试或改CPU路径；关闭、替换、取消和Stage退出释放所属代际，退役显示图延后两显示帧，不把缓存图当业务正文。

接口依据为[PICO空间手势](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_交互_空间手势.md)、实际BOM6.1.9公开事件/输出类及[Android HardwareBufferRenderer](https://developer.android.com/reference/android/graphics/HardwareBufferRenderer)、[SyncFence](https://developer.android.com/reference/android/hardware/SyncFence)。frame-commit仅表明输出入队，消费栅栏另由Android处理；不宣称公开SDK已保证停止生产后SRT永久保留最后一帧，该实际显示仍待目标设备证据。

### 实际静态检查与安装

执行以下编译/静态任务成功；compileDebugUnitTestKotlin仅编译回归源码，没有执行测试。新增消费者行为用例覆盖同模式建任务、自由/管理混选合并、合法尺寸保留自由偏好、固定轴无解及冻结交接失败不提交；原固定格点回归按实际绘制贴片几何维护，不据未执行的源码声称通过。

```bash
source scripts/lib/linux-common.sh && configure_java_proxy && bash SpatialStudio/gradlew -p SpatialStudio :app:assembleDebug :spatial-window-host:compileDebugUnitTestKotlin checkModuleBoundaries --console=plain
```

arm64 native与Kotlin编译、42项JNI导出和模块边界检查成功。六个修改UI文件及实际PicoTheme父层的skill样式检查为0错误、0警告；不新增主题或覆盖原生色表。早期编译发现的GLES实参和局部变量重复已修正，最终上述任务成功；未构建Android Release。

最终Debug APK为96009190字节、SHA-256 `fd1648ac37bd18356c958a31ce809b68bddd271006cfc568c15a95346dd394ad`；沿既有Windows ADB桥调用项目安装助手，Debug、allow_data_reset=false、start=false，返回data_reset=false，设备base APK摘要与成品一致。覆盖安装可能结束旧进程，未调用卸载、清数据、清窗、环境重置或应用启动。构建仍用既有发布清单及本地testing供给，不触发rootfs/补丁安装或修改SDK；设备系统/build未在本轮重新取证，最近已知版本范围见前述审计与集成记录。

### 交用户手动检查

1. 正常进入Full，将工作台缩到最小合法尺寸，滚到列表末项；在已有聚焦状态选文件管理器与Firefox，确认预览/应用后为一个任务且两份正文同时可见。
2. 建另一任务后切换一次再切回：观察实际缩小/入左架/展开，无突然消失；后台画面冻结、方向比例正确，翻页及中途反向不跳到其它槽位。
3. 检查成员标题拖动、聚焦位置与尺寸预览/取消、整体底柄，以及无界共享宽高分隔和导航带；正文滚动不搬画布，取消不提交。
4. 检查整理菜单与工作台阅读大小；沿边注视时格点固定，只激活邻域；不注视而近手pinch时可抓，确认后更亮、光晕更宽且移走视线仍保持，释放/取消正常。

上述运行、真实GPU冻结像素/SRT停止生产后的显示、实际buffer占用、实体近手/远手、光学、性能/热稳、Release和G0～G6均未在本轮证明。模拟器不启动，沿用既有无KGSL/Guest与空间截图限制的载体判断，不能用模拟器或编译代替目标真机。

本轮文档静态校验：TODO235项通过；12份相关文档的784条本地路径/锚点均存在，0断链。没有新增临时驱动、探针或测试运行产物；已有工作区修改、用户数据及Windows桥配置保留，未提交或push。

## 边缘渐隐亮度基准与pinch触发修订

### 用户事实与范围

2026-11-08，用户认为当前窗口管理器整体不符预期，要求暂停，待其与其他AI讨论后提供完整调整方案；既有代码保留，不继续按旧Plan扩展桌面。用户确认已看到抓握后增强，但发现态被压暗，原本应有的边线/点阵“两端渐隐、中间亮”缺失；补充纯手势不易触发，单根手指Poke也能抓取，应仅拇指与食指pinch触发。以上作为实测失败事实记录，未重跑旧版确认。

### 源码修订与边界

ModelControlPaint原渐变按扩大后的整张贴片计算，发现态裁出的中段接近全亮，点阵列强度也未按可见范围衰减；现按实际显示起止重建并缓存渐变，边线与点阵共用两端衰减。ShellWindowFrame去掉发现态额外0.68压暗，保留原描边Bloom/点阵halo基准；抓握另提高描边、点芯和halo亮度/范围，不改格距、相位、真实命中或新增Surface/离屏层。

控制按压与SDK拖动入口此前只认pressed，未区别Poke与pinch。现仅DirectPinch/GazePinch/RayBasedPinch及鼠标Pointer可抓，Poke/Unknown不能启动窗口/区域控制；ModelUiInput与Guest正文原触碰语义不变。近手DirectPinch确认即沿原ShellInteraction/ModelWindow接管，消费所属指针的实际position3D位移，不额外等待拖动识别阈值或套远距射线深度重建；消耗所属事件避免SDK重复驱动，Final pass按实际Up/Cancel结束，暂停/移除/输入源切换仍走原清理。不用视觉接近或关节距离猜pinch，不将无目标事件改派给邻窗；原8cm局部厚度容错保留。实际平台未派发DirectPinch或无真实target时，不伪造成功。

依据为项目Spatial BOM6.1.9（SpatialStudio/gradle/libs.versions.toml）、[官方空间手势](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_交互_空间手势.md)、[SpatialPointerInfo API6.1.9](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.gesture/-spatial-pointer-info/index.html)和[拖动API6.1.9](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.gesture/detect-spatial-drag-gesture.html)。沿用已确认的Linux CLI环境缺项边界，未调用MCP/CLI、升级SDK、setup或启动模拟器。

### 实际检查与交付

```bash
source scripts/lib/linux-common.sh && configure_java_proxy && bash SpatialStudio/gradlew -p SpatialStudio :app:assembleDebug :spatial-window-host:compileDebugUnitTestKotlin :app:compileDebugUnitTestKotlin checkModuleBoundaries --console=plain
```

构建与模块边界成功，42项JNI导出核对通过；窗口及app回归源码只编译，未执行测试，新增来源边界用例不当作实机手势证据。改动路径及实际PicoTheme父层的skill样式检查0错误、0警告；不改主题、正文色表、容器或桌面布局。

最终Debug APK96012874字节、SHA-256 `7b1fa32fa6070ad463a926dfd0a001f95c0d6ea3025c13368561fbf5e2de0837`，经既有Windows ADB桥复用项目安装助手，allow_data_reset=false/start=false，设备base摘要相同，未重置数据。未启动应用、重开Full、操作用户窗、截图、注入输入、运行Guest或动态测试；未构建Release或push。用户要求的Commit按本分支相关可构建改动整理，无关libandroid-shmem子模块内部修改不纳入。

### 待用户确认

仅检查本轮边缘：发现态原亮度/Bloom是否恢复，边线和点阵两端渐隐且格点不移动，确认pinch后继续加亮/扩光晕；单指戳边缘不能拖缩，不注视时近手捏合能抓，移动/松开/取消正常，正文和按钮触碰不回退。实际手势成功率、近手命中、光学亮度和GPU画面均未由本轮运行证明，窗口管理器其它体验暂停，不再要求按旧清单补全验收。

文档收口：补齐产品§9、架构§10、实现映射“输入与动画”、指南“操控窗口”的渐隐/亮度基准/pinch-only合同，Plan、进展、路线图与Shell任务注明窗口管理器暂停；修正仍写“未实施”的源码状态，不改历史验证事实。235项TODO、14份相关文档的821条本地路径/锚点及Git差异空白检查通过；完整文档用途清单在本轮对话交接。

---

[前篇：三状态桌面集成与驻留](states.md) · [后篇：真实成员、可见性与拖动（1）](reorder.md)
