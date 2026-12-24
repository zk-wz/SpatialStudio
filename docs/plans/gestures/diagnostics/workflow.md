# 范围、录制流程与首轮交付

[Full Space 手势调试](README.md)

> 更新：2026-11-15；状态：用户已要求实施，代码、静态检查、Debug构建及保留数据仅安装已完成，实际交付见§7；未启动或运行测试，四种真手挥动及反馈待用户手测，未创建新Phase。

## 1. 有效设计与已确定范围

产品及生命周期真源为[手势调试设计](../../../design/input/diagnostics/README.md)：§1范围、§2入口与动作、§3按钮与窗口、§4识别状态、§5所有权、§6失败边界及HG-01～08。公共窗口/输入合同继承[空间桌面§3.1](../../../design/desktop/experience/navigation.md#31-全局空间桌面入口)及[Spatial Shell](../../../design/desktop/shell/README.md)§3状态真源、§8组件、§10输入和§12生命周期。

本轮需求是给现有 Full Space 控制窗口增加入口，并显示四种挥手结果。默认实现为当前 APK 内的简单 Host 调试工具，沿用现有 Stage/ModelWindow 窗口设施，不另建 APK、Guest 应用或新 Stage。入口位于现有调试区，窗口含指定的四个文字按钮；识别事件仅点亮按钮，未来通过定义列表扩展。未获 Agent 测试授权，交付以静态检查、Debug 构建和保留数据仅安装为界。

## 2. SDK 依据与证据限度

项目`SpatialStudio/gradle/libs.versions.toml`的`spatialBom`为6.1.9，`tracking`来自`com.pico.spatial.tracking:tracking`；`spatial-window-host/build.gradle.kts`已使用该依赖。根及Android工程缺少项目`.pico-env.json`，不能用全局知识版本推定项目接口。此前本会话工具doctor未在有界等待内返回结果，已停止该自有进程，没有修复环境或采用图谱结论；本实现不依赖CLI工作流才能判断接口可行性。

已联网核对的[HandTrackingProvider 6.1.9](https://developer.picoxr.com/spatial-api/6.1.9/trackingpack/tracking/com.pico.spatial.tracking.hand/-hand-tracking-provider/index.html)标注RequiredFullSpace，提供双手各26关节位姿；[HandPose](https://developer.picoxr.com/spatial-api/6.1.9/trackingpack/tracking/com.pico.spatial.tracking.hand/-hand-pose/index.html)允许按关节索引读取；[HandJoint](https://developer.picoxr.com/spatial-api/6.1.9/trackingpack/tracking/com.pico.spatial.tracking.hand/-hand-joint/index.html)的position为米制，rotation为四元数。[DataProvider](https://developer.picoxr.com/spatial-api/6.1.9/trackingpack/tracking/com.pico.spatial.tracking/-data-provider/index.html)提供start/stop、监听、数据流和supportState，可沿现有监听模式消费新样本。

6.1.9公开[空间手势包](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.gesture/index.html)列有tap/drag/rotate/scale/transform和pointer事件，本轮未查到现成的左右挥手识别器；根据关节轨迹自行判断四种事件属于实现推导，不是SDK预置事件保证。无需为首版引入SpatialML、相机图像或Unity/OpenXR依赖。

官方[中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)本会话可通过同源HTTPS有界直读，声明语料分组6.2，包含6.2.8更新及6.1.9→6.2.8迁移。其[手部追踪指南](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_追踪_手部追踪.md)说明Full Space、关节/捏合/指向及HAND_TRACKING运行时授权；[升级指南](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_升级-sdk.md)也列出相应权限。当前工程Manifest和本地6.1.9 tracking AAR的Manifest均未声明该权限，不直接将6.2指南当作6.1.9当前固件权限结论。实施前静态核对锁定SDK与现有平台授权路径；若需新增系统权限，先说明权限含义与用户授权范围，不能绕过权限或静默升级SDK。

已有[2026-11-06真机记录](../../../evidence/desktop/shell.md#spatial-shell主线整合与输入租期根因复验)仅证明当时HandTrackingProvider为STARTED/SUPPORTED，当时没有新鲜实体手样本；不能证明挥手识别率或近手反馈通过。最近已知目标固件为OS6.3.0，不抹平其与文档语料版本差异。本轮不新增真机结果或提升DESK/ARCH/Gate。

## 3. 新会话先读与源码调查

先读根、`SpatialStudio/`、`spatial-window-host/`及`immersive/`的AGENTS；涉及app/manifest/内容身份时再读对应模块约定。工作区已有大量其它会话修改，重新核对Git状态，保留原修改，不回滚、覆盖、提交或整理无关文件。加载开发校验policy；可见UI按`spatial-design-to-app`的`incremental_patch`路径核对现有窗口模型，并在写Compose前加载`spatial-ui-design-style`及实际所需UI引用。若发现需要改变根容器或窗口模型，先回到设计，不为四按钮工具重建工程。

下表目录缩写H为`SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/`。

|位置|已读到的事实|实施调查点|
|---|---|---|
|H/immersive/ModelWindowList.kt|常驻控制窗已有debugExpanded及RenderComparisonPanelButtons|沿原调试区增加独立“手势调试”入口；不要把手势类型塞进RenderComparisonKind|
|H/immersive/ImmersiveWorkspace.kt、ImmersiveScene.kt|单Stage内创建控制窗/管理窗，Host由openHost接入；已有真实栅格呈现和可见性生命周期|定位新调试Host窗口的稳定身份、创建/恢复/关闭及后台/最小化通知，不另开Activity转接|
|H/SpatialWindowHost.kt、WindowContentSource及窗口注册/内容会话|已有HOST_RENDER_DEMO等标准Host内容路由|复用Host内容窗口机制，补齐所选身份的全部消费者，不按标题识别窗口或沿用渲染对照身份|
|H/immersive/ShellHandProximity.kt|内部持有HandTrackingProvider、监听和新鲜度，消费PALM/INDEX_TIP，不识别捏合|先明确共享追踪所有者，再将近手视觉和新识别器接到同一来源；保留已有有效性与坐标转换|
|H/immersive/ImmersiveScene.kt|attach、setVisible和close启动/停止/释放handProximity，已有头显追踪与显示帧|共用头显水平参考，精确处理旧回调及Stage代际，识别逻辑不读已放大空间拖拽位移|
|H/RenderComparison.kt、ModelPresentationFrame|已有Host Compose正文和显式真实呈现帧通知|借鉴事件驱动帧刷新及生命周期；点亮、恢复、状态改变都需显示帧，不新增永久动画循环|

## 4. 实施顺序与可审查结果

|顺序|设计依据|工作与结果|依赖/状态|
|---|---|---|---|
|A 统一手部数据来源|设计§4～6；HG-06/07|核对SDK与权限；抽出当前Stage的唯一追踪所有者，现有近手视觉改为消费同一来源，控制订阅与代际；诊断识别只在工具可见时消费|已实施；共存待手测|
|B 四种挥手识别|设计§2/4；HG-03～06|按SDK左右手身份、掌心米制轨迹和动作起始水平参考做独立状态机；一次运动只发一次事件，跟踪中断后重建；识别器不依赖UI、Entity或业务导航|已实施；真手识别待手测|
|C 事件与反馈模型|设计§3/5；HG-02/08|稳定手势身份、有序文案定义、按事件身份维护反馈；重触同一项延长本次反馈，未来扩展列表不复制四套布尔变量|已实施；实际反馈待手测|
|D Host调试窗口与控制入口|设计§2/3/5；HG-01/02/06|在现有控制窗调试区加入入口，正常Host路径打开/恢复同一个工具窗，标准关闭/最小化；四按钮及简短追踪状态、两列/溢出滚动；真实事件驱动画面|已实施；入口与生命周期待手测|
|E 静态交付与手测交接|设计§7；HG-01～08|审查身份/路由/消费者、样式和资源；Debug构建、模块边界、相关规格源码编译，保留数据仅安装；更新本Plan和progress，交用户手动启动与验证|已静态检查、构建及仅安装；未运行测试|

主代理完成调查、实现、算法审查与集成，本Plan不要求子代理。识别阈值在实施中记录为可追溯初值，未经真手调试不能标为已验证默认；不在正式设计预先固定算法参数。首版只需要可解释的水平轨迹规则，不增加强制张掌、握拳、捏合或注视目标条件。

## 5. 校验、隐私与范围控制

不改动既有安装、依赖、窗口、输入捕获、resize/首帧及版本校验，也不新增应用准入、设备白名单或窗口数量限制。挥手的位移/时序判定属于本次功能识别逻辑，不用于阻断其它用户操作；新增权限或其它操作拒绝条件按开发校验policy与根§3.5先明确用户影响，不用工具默认建议扩大范围。

本工具只观察真实手部输入，不注入事件、不消费正常pointer、不实现系统手势拦截。样本仅保留所需的有界内存历史；日志最多沿原schema记录必要的状态/错误，不记录手眼位姿、原始轨迹、输入正文或文件内容。不得为调试自动导出或持久保存动作历史。

## 6. 静态交付与用户手测

静态审查应覆盖左右手身份、水平参考坐标、动作分段与反向回位、单次发布、丢失恢复、后台/最小化/关闭、旧回调隔离、事件到按钮身份映射、点亮恢复真实帧及共享追踪清理。可为独立识别逻辑增加有意义的规格源码，覆盖四方向、同一手单次发布、回位和中断；当前会话未授权运行测试，默认只编译受影响规格，不执行JVM测试或设备探针。

按仓库Linux工具链约定加载`scripts/lib/linux-common.sh`并配置Java代理后，执行`bash SpatialStudio/gradlew -p SpatialStudio :app:assembleDebug :spatial-window-host:compileDebugUnitTestKotlin checkModuleBoundaries --console=plain`，完成适用的静态样式与TODO检查，再执行`./scripts/install-linux.sh --configuration Debug --no-launch`。构建入口以新会话所读脚本约定为准，不运行包含测试的完整build管线，不构建Release、不自动启动、不卸载或清数据。

用户手动测试以一个调试窗口完成：依次右手左挥、右手右挥、左手左挥、左手右挥并观察对应亮起/恢复；同一手重复两次，确认单次不连续闪烁和回位不误亮；短暂移出追踪范围再伸回；最小化/恢复和关闭/重开后确认没有旧事件；复用已有窗口检查普通捏合点击与拖动不受影响。按钮点击不应冒充识别成功。没有实际运行结果的项目保持待验证，不通过增加注入用例或额外开窗替代实体手操作。

## 7. 本轮结果与下一步

2026-11-15，用户明确要求实施后完成A～E的代码与静态交付。`ShellHandTracking`成为本Stage唯一HandTrackingProvider所有者，监听回调只写入各订阅代际的不可变样本；`ShellHandProximity`继续使用原150ms新鲜度、掌心/食指尖及9.5cm近手规则。`HandGestureDebugSession`在既有Stage tick消费新样本，暂停、最小化、停放、关闭和Stage退役清理识别/反馈，恢复只接受暂停之后的新回调；UI不传输连续关节数据，不记录位姿或轨迹。没有新增Manifest权限、修改SDK版本或绕过既有权限检查；无权限/不支持/缺少新鲜样本均在面板如实显示，目标固件实际数据仍待用户手测。

`HandSwipeRecognizer`按两只手独立处理掌心轨迹，以起始样本的用户水平右轴确定方向。首版初值为650ms内至少16cm的水平位移、最短80ms，水平分量至少为竖直/纵深分量的2倍，净水平位移至少占实际路程75%；发布事件后须在2.5cm范围内稳定250ms才重新准备。150ms数据断档或手消失清掉轨迹，单手最多96个样本。按钮反馈保持500ms，重复事件更新该项截止时间。以上是待真手调整的实现初值，不是已验证的识别率、延迟或操作门槛。

控制窗口调试区已增加“手势调试”。新来源`HOST_GESTURE_DEBUG`沿标准Host窗口注册、内容会话、openHost、恢复/关闭及运行中列表路径接入；首次560×360dp、最小440×300dp，保持普通自由窗放置与外壳。两列按钮由有序`HandGesture`定义生成，中英文资源独立；使用既有WorkspaceButton、主题角色和Stage面板背景，事件及恢复经ModelPresentationFrame请求真实GPU呈现，没有新渲染循环或全局主题替换。按钮点击不生成识别事件。

`:app:assembleDebug`、`:spatial-window-host:compileDebugUnitTestKotlin`、`:app:compileDebugUnitTestKotlin`及`checkModuleBoundaries`通过；新增8项识别规格仅编译、未执行。定向UI样式检查0错误/0警告，差异与244项TODO静态检查通过。首次构建被工作区已有的desktop_move_up/down重复资源阻断，只删除新增的重复定义，保留原有文案；并发构建引起的Kotlin缓存映射缺失由编译器回退恢复，最终构建成功，没有停止其它会话的构建。

Debug APK为94310476字节，静态DEX核对包含面板、会话、识别器和共享追踪类；使用`./scripts/install-linux.sh --configuration Debug --no-launch`保留数据安装成功，沿用当前本地testing与既有补丁/场景清单，没有制作或下载新应用包。未启动应用或Guest、注入输入、截图、执行JVM测试或真机动态测试；没有卸载、清数据、Git提交或Release操作。HG-01～08的运行、最终空间反馈与输入共存保持待用户手测，见[静态交付记录](../../../evidence/input/gestures-2.md#full-space-四向手势调试静态交付)。

## 8. 右手抬起直接横挥修订

2026-11-15用户手测反馈：当前识别不符合预期，抬手后静止约一秒多再挥更容易准确识别，要求先调整右手供观察。此为用户报告，Agent未复现、读取设备运行轨迹或量测系统追踪延迟；原版本不能标为手势体验通过。

静态确认原识别器以650ms历史中最早样本为唯一基点，方向主导和净水平位移/整段路程判断都会混入抬手的竖直轨迹，横挥可能直到旧样本离开历史才合格；首次识别并无固定一秒等待，事件之后明确有2.5cm内稳定250ms的重新准备。这是已确认的代码机制与可解释原因，不足以排除系统从桌面遮挡/视野外重新获得手样本的附加延迟。

按设计§4和HG-03～06修改共享识别器的轨迹起点策略：右手检查以当前真实样本结尾的连续近期子段，左手继续检查原完整历史；两者共用同一识别与生命周期设施。右手在事件后检测实际高度回收/再抬起作为另一种动作结束信号，保留短时稳定的原路径及立即横向回位的抑制。保持16cm、80ms、2倍方向、75%路程与500ms点亮等其余初值，不新增UI、权限、日志位姿或系统设置。新增有意义的抬手衔接、完整历史对照、回收后再挥和重复发布规格，只编译不执行；完成Debug构建与保留数据仅安装后交用户原步骤复验。

修订已实施：右手使用MOTION_SEGMENTS策略，搜索以当前样本结尾的连续近期子段；事件后实际高度相对触发点变化至少8cm可重新准备，不必等静止250ms。左手继续FULL_PATH策略，距离、方向、路程、时间门限与500ms反馈均未变。两种策略共用同一识别器及真实样本，没有新增跟踪订阅、等待定时器、UI或系统操作。用户要求调整的只是右手动作定义，既有采样有效性、断档、生命周期及其它业务校验保持。

`:app:assembleDebug`、`:spatial-window-host:compileDebugUnitTestKotlin`及`checkModuleBoundaries`通过，12项识别规格仅编译、未执行，其中新增4项覆盖抬手直接左右挥、左手原路径对照、回收直接再挥以及长挥/即时回位不重复；差异与244项TODO静态检查通过。94310476字节Debug APK的DEX静态确认含两种策略及识别器，已保留数据`--no-launch`安装；未启动应用、执行测试、采集设备数据、修改权限或构建Release。

待用户仅用右手复验：从桌面连续抬起并向左/右挥动，中途不刻意停稳；随后回收再挥，并观察回位是否误亮。左手保留作对照，不要求重跑全部窗口/应用矩阵。实际手感与系统追踪恢复耗时仍待用户手测，不由本次调参推定系统能力限制，原体验问题保持待验证。

## 9. 多次主动轨迹记录

用户确认右手较前版明显改善，但仍有漏识别，要求本轮直接实施“开始记录→挥一次→本次左挥/右挥标注结束”，多次保存后按编号分析失败样本。依据设计§8/HG-09～12，主动右手轨迹落盘是本轮明确授权的数据范围；覆盖原只在内存使用的局部限制，不扩大普通日志或其它手眼数据范围，不构成Agent执行设备测试的授权。

本轮按局部面板增量实施：先增加应用持有的Debug轨迹存储与批次/编号/异步保存状态，再在原SDK回调和实际消费处附加仅录制期间启用的观察；识别器以可选观察器给出真实候选/重新准备原因，判定与阈值不变。随后接入三按钮、记录历史和显式帧通知，补充只读提取及离线分析脚本、必要规格源码；完成静态检查、Debug/模块边界/规格源码编译与保留数据仅安装。未授权运行测试，实际录制、关闭后提取及真实漏识别分析待用户产生记录。

写盘不在SDK回调、Stage tick或Compose内执行，旧回调不能混入新一轮；用户标注与实际识别分离，后台保存完成按记录身份更新，不能串号。跨窗口/Stage复用批次计数，正常结束与生命周期中断分别保存；Release工厂不创建轨迹存储。不新增时长/数量准入，不采集无关左手/眼部/正文，不改识别规则，不上传、清理用户既有文件或提交原始记录。

已实施：Host持有HandGestureTraceStore，Debug工厂创建、Release工厂返回空；手势窗口共用批次，按开始顺序分配编号。每轮独立Channel和IO写入器，以.partial文件流式写入，结束后flush/fsync并重命名为.jsonl，完成后才显示已保存；失败显示保存失败，保留可读部分，后台完成按编号更新，不清掉下一轮状态。文件位于Context.noBackupFilesDir下hand-gesture-traces目录；已核对[Android官方API](https://developer.android.com/reference/android/content/Context#getNoBackupFilesDir())说明该目录不参与自动远程备份且无需额外权限，未修改原应用备份规则。

共享追踪来源在主动期间旁路复制右手掌心原始回调及有效性，以回调到达纳秒时间关联Stage实际消费帧、水平参考、掌心和判定；旧订阅代际、旧录制所有者和录制前的原始回调不能混入下一轮。识别器的可选观察器汇总实际候选的距离/方向/直线性/时长与重新准备原因，未改变事件条件；开始记录不重置识别器，仅保存当前阶段/历史数量等初态，不额外保存录制前原始轨迹。标注结束、隐藏/关窗/停放/退出分别落结束原因；标注点击过程的手部移动仍在记录中，分析不能把这段移动误当作用户目标挥动。

UI已增加开始记录、本次左挥、本次右挥及批次/编号/保存状态历史，四个结果按钮继续独立点亮。只读提取脚本为scripts/pull-hand-gesture-traces.sh，通过adb-linux.sh的run-as复制该目录到项目tmp归档，设备文件保持；scripts/analyze-hand-gesture-traces.py直接读取tar/JSONL，无解包、无依赖安装，按批次前缀和编号筛选，输出回调/消费断档、首次有效掌心、事件及规则原因汇总，区分未完成文件。初次交付仅做静态语法检查，之后用户实录文件的提取与分析见§10。

Debug assemble、窗口模块规格源码编译及checkModuleBoundaries通过；14项识别规格仅编译未运行，新增2项覆盖可选观察不改变两策略事件和实际重新准备/缺手原因。定向UI样式0错误/0警告，脚本语法、资源XML/双语键、差异及244项TODO静态检查通过；APK静态DEX含存储/工厂及记录字段，已保留数据--no-launch安装。该次交付没有启动应用、执行测试、录制/提取设备数据、修改权限、上传、清数据或构建Release；真实多次文件与读取证据随后由用户提供，见§10，异常写盘和完整HG-09～12不据此自动通过。

---

[下一节：实录分析与识别修订](tuning.md)
