# 问题定位、所有权与输入

[空间桌面二轮可用性修订与](README.md)

> 后续有效合同：2026-11-15用户要求将聚合模式改为中央固定容器、管理面板唯一模式入口和可零选成员流程，见[窗口管理重设计Plan](../management/README.md)。本Plan中区域整体抓手、局部模式切换、最后成员离开自动退自由等旧行为不再作为继续实施的要求；其交付记录仍仅说明当时版本，外壳/输入/网格等未被替代的合同保持。

> 更新：2026-11-10；状态：代码已按本Plan实施，Debug构建与保留数据不启动安装完成；运行、物理手势、光学与性能未验证，待用户手测。本轮用户手动测试，Agent仅经Windows USB ADB读取既有日志，没有启动、重放、注入、截图；测试由用户执行。本轮实施摘要与剩余差异见[实施映射](../../../design/desktop/implementation/interaction.md#2026-11-10-二轮交互实施输入域直立布局真实让位与连续尺寸)。

## 1. 阅读入口、范围和已确认决定

2026-11-15，用户明确展开标题栏应优先于网格，按产品§9与架构§8修订重叠规则：完整标题及按钮覆盖域先取得发现归属、抑制同窗边角增强，再统一中央命中面与标题显示面、提高标题/按钮层序；保留原永久owner、按钮点击和已有捕获。编译交接规格覆盖网格→标题→按钮→离开，静态/Debug及保留数据仅安装后由用户复验，不运行测试。

2026-11-15，用户继续要求标题栏盖住下边高亮网格、缩短离开后的收起等待，并修复快速抓取时双形态共存；依据产品§9及架构§8，上移共享标题锚点，收窄鼠标发现容错，缩短统一收起时序，并把捕获时的中间相位冻结改为完整端点锁定。保留真实悬停、GPU首帧回退及永久输入owner，不重建窗口或捕获目标；完成静态编译及仅安装后交用户复验，不运行测试。

2026-11-15，按用户新反馈执行有界外壳补丁，依据产品§9：先统一单边发现目标及边/角共享渐变权重，再将自由窗标题栏显示/命中共同上移接到下边框，检查窄窗角标层序，最后细化收起横条且保留抓取热区。沿现有Stage、资源与显示时钟实施，不迁移窗口模型；完成静态/Debug/规格源码编译及保留数据仅安装，四项运行效果交用户手测。

2026-11-15，用户接受鼠标边框低延迟方案并明确要求实施。依据产品§9固定点阵、架构§8鼠标边框反馈合同，按以下有界顺序调整：鼠标绕过注视停留并使用短时间滤波→固定点阵上的连续渐变中心→缓存渐变/矩阵及最新帧合并→静态检查、Debug与回归规格源码编译→保留数据不启动安装。保留注视防抖、角标互斥、底栏及真实命中；不新增时钟/窗口/Surface，不扩大全工作区绘制。性能收益与光学平滑须由用户手测或后续明确授权的定向测量证明，本轮不运行测试。

同日用户进一步要求角标交接时渐隐并缩小留距：将边框瞬时清零改为实时距离权重与短透明度退场，保留角标优先和原输入捕获；边线绘制/命中共用端部预留同步收近，原不交叠和固定点阵规格保留。按相同静态编译与仅安装流程交付，手测交用户，不据前轮规则继续强制突灭。

按顺序读取根协作约定、[当前进展](../../../progress/progress.md)、[产品设计](../../../design/desktop/experience/README.md)§3～6/§8～11、[架构规格](../../../design/desktop/shell/README.md)§3/§5～8/§10及[实施映射](../../../design/desktop/implementation/README.md)。本Plan规定改造路径和验证，不另立产品真源；已有P6任务继续在[原清单](../../../work/desktop.md)追溯，不新增Phase、不扩大退出Gate。用户原操作与本轮只读证据见[真机分册](../../../evidence/desktop/workspaces.md#空间桌面二轮交互反馈与只读取证)。

本轮要求与实施落点逐项对应：

|用户要求|最终合同|执行章节|
|---|---|---|
|首页首次点击无反应，成功一次后正常|查输入/焦点/捕获真实链，不硬编根因，不加首击唤醒或重发点击|§3、§5|
|点击终端后底栏不可拖，点文件管理器后可拖|共享区域位姿抓取不被普通Linux文本输入enable挡住，不依赖当前焦点窗|§3、§5|
|视线边缘发光有类似光标的稳定延迟与缓动|只延迟视觉目标，固定格点不移动，真实按下与近手确认不延迟|§9|
|已有成员用真实窗平滑让位，新加入窗才画灰色候选|来源归属/真实尺寸不变，取消回已提交布局，应用从当前预览续接|§7|
|单排所有窗口垂直地面，不随不同大小俯仰|地面法线为统一up，曲面位置与yaw阅读朝向分离，区域抓取仍直立|§6|
|默认加入宽高一致，之后由用户调整|首次新列默认28格宽即1.12m，正文高采用行最大合法可用高，有效编辑记忆优先|§6|
|模式/管理菜单不要在右边|成员及区域底栏下方展开菜单；右侧只留紧凑导航|§8|
|成员复用普通底栏，菜单、整理、关闭可达|菜单与整理分开，关闭只关当前业务窗，常驻工作台不可关闭|§8|
|点击确认焦点后居中，不能目光看过去就切|无界真实点击终态后发同一居中导航命令；原正文点击不丢，聚焦任务不重排|§5|
|四角缩放、灰色半透明、拖动顺滑、松手网格吸附|复用公共外壳与尺寸事务，连续草稿与整数提交分离，同列宽高联合求解|§10|
|底层不适配时重构，避免特判与过度防御|按职责改公共通路，删被替代驱动，不新增第二桌面/第二时钟/逐应用补丁|§4、§11|

保持单Stage、单SRT、单Smithay、独立业务WindowId、GPU主路径、真实Surface/generation/revision/ticket/首帧协议、后台驻留与聚焦冻结架。Shared WindowContainer、基础rootfs、环境补丁、网络、应用配方、媒体正文、原生自由窗距离/惯性不在改造范围；用户说暂不处理的文件管理器内部问题也不顺带修。

## 2. 版本、资料和可用工具

工程`SpatialStudio/gradle/libs.versions.toml:5`声明Spatial BOM **6.1.9**；本轮没有升级SDK。项目根及工程内未发现`.pico-env.json`，没有使用全局知识配置冒充项目匹配语料；本轮未调用knowledge MCP，也未执行CLI环境修复。Kotlin LSP不可用，已检查的服务器只有Rust/Python；下述Kotlin关系由精确源码检索核对。新会话如有Kotlin LSP，公共符号修改先查references。

本轮联网读取的一手资料及适用边界：

- [官方中文llms索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)标明语料为PICO OS6.1，不把它当目标6.3固件实测结果。
- [空间手势](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_交互_空间手势.md)：空间点击/拖拽由SDK事件和实际target承接，Entity需要交互和碰撞组件；不能让滤波光标另选点击目标。
- [坐标空间转换](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间数学_坐标空间转换.md)：Stage向上为+Y，Entity Transform为父局部，View局部为像素且Y向下；跨父级须完整转换位置/旋转/尺度。
- [视线追踪](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_追踪_视线追踪.md)：Full Space、运行时EYE_TRACKING权限、provider start/stop及坐标转换；无真实新鲜样本时隐藏反馈。

现有工程是纯Stage自建窗口外壳，底栏复用指`ModelWindowToolbar`/外壳能力，不是在Stage里新增系统`Toolbar/Subwindow/WindowContainer`。不启动Editor、模拟器、应用生成工作流或新脚手架。

## 3. 调查结果：确定事实、推断和停止线

源码主目录下文简写为`H = SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/immersive/`；测试目录为`SpatialStudio/spatial-window-host/src/test/kotlin/com/zkwz/spatialstudio/windowhost/`。行号是本轮读到的源码定位辅助，实施以符号为准。

### 3.1 区域底条与焦点：已确认的语义错配

调用链为`ImmersiveScene.beginFrameDrag:914-927`的区域分支→`ShellRegionPresentation.beginDrag`→`visibleManagedMembers`→`shellRegionDragBlocked`。`ShellRegionPresentation.kt:403-414`遍历实际可见管理成员，任一成员`scene.imeActive(id)`为真便返回null、拒绝抓取；`87-88`把它与modal/Guest拖放/resize并列。抓手像素门上一轮虽已删掉，这条IME门仍存在。

`ImmersiveScene.kt:1071`转发`ModelImeEndpoint.active`；`ModelImeEndpoint.kt:43`检查当前Linux编辑端点的`LinuxImeView.inputActive`。`LinuxImeView.kt:32-33,122-145`明确该值由Guest文本输入`onImeEnable/onImeDisable`控制，不是`keyboardVisible`（同文件208-215），也不是Editable正在组合。`ImmersiveScene.activate:668-684`在Linux获得焦点时建立对应端点，切到Host时关闭它。因此，**存在“普通Linux文本输入启用→区域纯位姿移动被拒”的确定代码路径**；它与用户“终端阻塞、Host恢复”高度吻合，但本轮缺故障瞬间的端点状态与拒绝日志，现场唯一根因仍是[INFERENCE]。

同一份已读JSONL还包含该Linux窗在21:01:01～21:10:10的`connection purpose=13`、`cursor-target`与`cursor-anchor windowFocus=true`事件。主代理复核`LinuxImeView.onImeCursor:147-152`先在`!active`时返回，再记录cursor-target，因此后者直接证明这些采样时刻`inputActive=true`；但仍未与抓手拒绝逐操作关联，不能当作正在组合、软键盘可见或该次抓取的唯一因果证据。`editor-ready accepted=false`是既有焦点请求记录，不是正文GPU未就绪的证明。

修的是操作域与保护含义，不按终端、foot或文件管理器名称特判；不改Guest文本输入协议，不用聚焦Host再拖的隐藏补偿。区域纯位姿移动不park、不换Surface、不detach编辑端点，应保留焦点/组合；会真正收纳或重绑端点的桌面转换继续保留真实IME/捕获保护。

另一个耦合是`ImmersiveScene.regionComponentContext:69-77`将区域所有控件的ready绑定`region.controlsKey`的整张Host raster可见。把右侧大面板改成按需底部菜单时，若原样沿用，菜单未打开便可能让抓手也失效。必须把抓手自身GPU提交/几何就绪与菜单/导航raster就绪分开，不能靠强置整个region ready解决。

### 3.2 首页首击：没有足够证据确定新根因

`ModelUiInput.spatialContact:151-179`已允许按实际命中的Host raster建立捕获，再`activate(owner)`并投递本次Down；不是源码明确要求先聚焦再二击。`ModelHostedSurface:29-31,51-58`的blocked已使用可观察状态，不应再次把上一轮“getter未观察”直接写为本轮根因。首页纹理可见便接受正文的上一轮修订也已存在。

应优先核查：激活前后是否仍是同一raster/捕获实例；`clearNativeFocus`及Linux IME detach是否同步取消了新捕获；拖工作台后WINDOW_FRAME/REGION_FRAME的终态是否全部结束；SDK首次held样本是否有target与局部坐标；真实Host画面可见时contentInteractive、blocked、View attached与曝光是否一致。也要区分“按钮onClick未触发”和“StoreController已收到但启动未完成”：`ManagementPage.kt:317-324`最近应用是普通clickable直接调用`graph.storeController.open(item)`，没有自身焦点门。

现有日志首页ready与沉浸切换completed不证明首次点击曾送达；13组LinuxDown/Up配对也不能证明Host首击或区域capture没有问题。采集时SDK无效命中/坐标错误尚未与原操作关联。**停止线：**静态找不到确定错误就保留待定位，交付有限的操作边界诊断与准确手测，不扩大命中面、不重发点击、不加“首击唤醒”或固定延时、不顺手重写全部射线系统。

另有应修的确定结构缺口：`ImmersiveScene.controlPointer:876-882`收到非拖动框/标题Up时只`releaseControlPress()`，该函数在`:346`仅清`chromePressed/controlPress`，没有finish对应WINDOW_FRAME捕获；同一分支REGION_FRAME却有finish。当前依赖`finishRaw:775-778`兜底，而`ImmersiveWorkspace:183`仅在`handled=false`才调用Final兜底。补齐SDK所属指针Up的原路配对，不能只等30秒租期回收；它是首击故障的结构性候选，不等于已经证明现场发生。

实现时在非拖动控制Up分支先取出本次controlPress身份，核对捕获owner/window/pointer，再统一结算并finish；不要无条件给`releaseControlPress`加全局finish，因为这个helper也参与正在拖动的路径。保留Final pass作为同一终态函数的幂等兜底，Cancel不补点击；DirectPinch、Host、Guest和滚动各自释放自己的操作，不让迟到Up结束新的抓握。

### 3.3 预览、角度与尺寸不是随机故障

|现有源码证据|为何不满足本轮要求|
|---|---|
|`ShellDesktopCards.shellDesktopCandidateSpecs:90-116`给preview.affected所有有pose成员创建GHOST|已有文件管理器也画灰窗；并未根据来源归属与实际已展开状态分流|
|`ShellSceneController.execute:101-114`只发布pendingPreview；真实邻位运动只在拖动专用`presentDragPreview:756-765`调用|菜单加入预览未复用真实成员让位，所以来源窗停原地、目标又画副本|
|`ShellSceneController.prepareHandoff:381-402`在membership改变时把affected全体fade到0|仅过滤GHOST仍不够，应用时已有成员还会闪退/淡没再展开|
|`ShellCurvedViewport.project:35-39`按每个rect的y求pitch，再与reference完整旋转相乘|不同高度/包络导致不同y，从而产生不同俯仰；统一尺寸只能掩盖，不能根治|
|`freshReference:138-148`保留头部完整前向，`ShellRegionPresentation.drag:349-360`调用自由窗spatialFacing|只把project的pitch设零仍可能继承reference pitch/roll，抓取后还会再次引入|
|`ShellTilingLayout:148-158,173-181`以源natural尺寸和平均preferred生成默认列宽/高度|首次加入不同自由窗会得到不同大小，是现行规则，不是随机数|
|`ModelWindowToolbar:87`菜单锚定RIGHT，`ShellSceneController.chromeExposure:244-246`硬隐藏管理左右段|只改菜单按钮的文字不能恢复成员菜单、关闭和尺寸入口|
|`ShellRegionPresentation.sync:303-304`把controlsAnchor放在right以外，`ShellRegionControls:48-134`把导航与管理列表放一面|移整个面到底部会同时搬走用户想保留在右侧的导航，必须拆职责|
|`ShellWindowFrame.targeted:424-426`直接接最新proximity，`reveal:437-453`直接移动局部光晕中心|已有alpha缓动但没有眼动稳定评估和位置缓动；光标滤波在另一条链|

## 4. 先固定所有权，不重造框架

|事实/资源|唯一所有者|本次必要变化|
|---|---|---|
|当前归属、列/槽/任务、选择与编辑作用域|ShellDesktop|将bool整理状态补足目标/作用域，或以现有selected+arranging表达；不得UI重复存选择|
|候选计划、来源版本、应用/取消|ShellDesktopController及现有pendingPreview|补来源成员与实际可见呈现的分类，不复制已提交拓扑|
|临时预览位姿、导航、直接拖动的最终写入|ShellFrameScheduler|继续同一时钟与lease/epoch；复用现有DESKTOP批次与直接操控优先级|
|原始Down/Move/Up、确认点击意图|ShellInteraction、ModelUiInput、ImmersiveScene|在现有捕获内识别点击结束；Host/Linux共用语义，不添第二个pinch监听器|
|连续尺寸草稿与合法目标求解|现有桌面编辑路径与布局策略|一份当前手势草稿，宽高联合求解；四角、分隔条和按钮汇合|
|真实内容尺寸、旧帧、configure与首帧认证|ModelWindow、ModelResizeMotion、ShellTransitionCoordinator|沿原成熟协议，不每帧向Guest resize、不降低ready条件|
|边角/底栏/菜单/区域导航的曝光与资源|ShellComponents及原呈现组件|复用视图和几何，角色只改行为；抓手、菜单、导航各自认证像素|
|眼动稳定与高亮位置|轻量视觉状态，沿现有Stage帧推进|复用ShellGazeMotion计算模型，不从光标Entity反向取值，不新建逐窗时钟|

现有拓扑、策略、调度和真实帧底座足以复用；需要重构的是“管理角色直接关掉操作”“输入连接等于忙”“全部候选都画灰窗”“分隔编辑与自由角缩放各走一路”四个边界。不要建立万能插件层、事件总线、新repository、通用回滚框架或无限重试服务。

## 5. 第一纵向切片：输入保护与确认点击导航

依据产品§5.2/§9/§11，架构§3/§10。

1. 从`ShellRegionPresentation.visibleManagedMembers`去掉将普通`imeActive`当作位姿抓取禁令的逻辑；保留真实modal/依附子窗、Guest拖放、进行中resize以及现有捕获互斥。核对`Relocate`提交没有通过另一保护入口再次把纯pose操作判为收纳。整组拖动不清Linux焦点、不关闭IME、不重建编辑端点。
2. 抓取所需自身像素就绪由区域胶囊实际GPU commit和已提交几何认证，导航/菜单分别使用自己的Host raster认证；按kind解析ready，不将区域所有控件共享一个菜单ready。隐藏菜单不能关闭抓手，导航也不依赖当前应用焦点。
3. 保持现有按下即激活和同击正文投递；只修读到的同步取消/错误终态等具体缺陷。为Host首次Down拒绝和区域begin失败记录一次有界元数据：操作序号、source/kind、target业务ID/控件类型、旧/新focus、capture owner/pointer及阶段、raster实例/可见/attached/曝光、blocked或拒绝枚举、resize/IME-enable等布尔。记录终态原因以关联已开始操作，不逐帧刷日志、不记坐标/眼手位姿/正文，不另建遥测体系。没有完整证据不得写“已解决首击”。
4. 在现有Host/Linux捕获中保留起始目标、来源、起点与是否已转drag/scroll等必要点击判定。采用当前输入层已有点击/拖动门槛，不平行造定时器。捕获Up时先给原业务/按钮终态，原点击正常完成；只有非Cancel且没有拖选、滚动或Guest拖放的确认点击才产生一次无界居中意图。Final pass补终态要走同一结算函数，不能补出第二次导航。
5. 居中意图携带稳定WindowId和对应操作身份，只在已展开当前无界成员上生效。普通`activate`、native focus、hover、键盘焦点、程序恢复、工作台和普通自由窗均不产生该意图。点成员标题可居中，抓标题重排不可居中；Poke仅在原正文/按钮允许点击时成立，不因此获得抓窗能力。
6. 复用**已有**`ShellDesktopCommand.Center(id)`（`ShellDesktop.kt:225`）和控制器`:310-316`的`ShellNavigation(center=id)`，不新增第二个居中命令。统一`Select`、上一/下一窗口、列表选择与确认点击的目标计算，最终使用`ShellCurvedViewport.center`；不再沿用“在舒适域就不动”的navigate。只改row.viewportX，不改列序、尺寸、参考或邻窗显示；聚焦成员点击仍不重排。`ShellSceneController.execute`的目标分类要覆盖Center，但确认点击已经有真实输入焦点，不通过程序activate制造第二次居中。
7. 等该次capture、modal/Guest拖放及进行中真实resize结束后才执行；非临时条件不排无限队列，只保留最新一个有效明确目标，关闭、工作区切换、预览进入或Stage退役时撤去。下一次实体点击在运动中接管时，先从当前呈现停止冲突运动，Down/Up期间目标不能继续从手下滑走；操作结束再平滑续到最新目标。不能只依赖已经正在运行的轨道而冻结不了正文平面。
8. 正文激活、捕获、确认点击和导航意图保持可区分。新导航不调用`activate→navigate→activate`递归；拓扑/selection修订与UI预览不能因一次普通焦点回调无故失效。

**纯导航不重走正文准备。** `ShellTransitionCoordinator.submit:112-114`当前把所有affected且interactive的成员加入preparingIds；`ShellSceneController.isInteractive:207-214`再关闭这些成员输入。这会使新增连续点击居中在下一击到来时出现短暂拒绝。协调器应区分“已有相同真实尺寸/端点、仅pose/viewport变化”与“真实resize、冷恢复、不可交互→展开”：前者无内容准备集合、不撤已认证BODY输入，后者继续原首帧协议。保留原来源版本与capture提交检查，不为了导航跳过真正的新像素认证。

确认点击的居中必须保留用户要求的平滑动画，**不采用`instant=true`、snap或等待motion完全停止才认下一目标**。新Down到来时，以同一调度器临时锁住本次捕获所依赖的当前工作区导航轨道/实际命中平面；Up/Cancel后从实际呈现恢复或重定向到最新有效目标，不跳到旧终点。只暂停该导航批次，不暂停眼手采样、所有业务动画或整个Stage时钟。

---

[下一节：布局、预览、拖动与验收](layout.md)
