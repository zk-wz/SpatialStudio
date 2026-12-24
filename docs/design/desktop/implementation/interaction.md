# 整理、底栏与曲面几何

[沉浸空间（Spatial Shell）：源码映射与演进](README.md)

### 2026-11-10 常驻胶囊单层、整理确认帧提交与候选圆角修订

常驻工作台底条此前由两层组成：TITLE Host 栅格已绘制 476×48dp 胶囊，`WINDOW_HANDLE` 的 DRAG 叶又在 hover/grab 把为 84×22mm 细柄设计的 256×64 HANDLE 画笔拉伸到同一 547×55mm 矩形，并叠加两道描边、0.96 内缩芯与 1.08 聚焦缩放，形成中央亮椭圆、灰圈与贴图边界裁断。现常驻 DRAG 只保留永久 hit、`dragRect`、真实 hit lease 与 TITLE 父关系，不再登记独立视觉 draw/occlusion lease、不创建 `ModelControlVisual`；`ShellWindowFrame.persistentHandleHighlight` 投影既有 tick 的 hover/grab 强度，由 TITLE 胶囊把底色 alpha 从 0.62 提到 1。自由窗细柄、管理成员与区域把手不变；`dragHandlePrepared` 仍要求 TITLE 栅格真实 commit。

整理预览的确认面此前只在常驻工作台：工作台自动切到空间桌面页，应用/取消固定在预览列表外，但独立 HardwareRenderer 不会因子节点 display list 变化而自行提交，且工作台位于视线左侧、预览期间不会被带入视野。现窗口整理菜单不再因产生预览而关闭，同一菜单在模式按钮下显示预览明细与唯一“应用/取消”，应用被接受后关闭；工作台仍显示同一预览与提交入口，两者共用同一命令与状态，不各存一份预览。`ModelWindowList`、`ShellDesktopControls`、`ShellRegionControls` 按预览事务、桌面修订、命令结果、转换阶段与页签调用既有 `ModelPresentationFrame`，使预览状态无需再点击或移动指针就能刷新。未新增确认窗、第二份预览状态、轮询或超时调整。

灰色候选面与边界改为同一 16dp 圆角：半径经该候选自己的降采样密度换算，边界内缩后使用 `max(0, radius - border/2)`；灰色、点阵、格距、吸附与无输入身份不变。

无界成员标题与整组底部抓手此前仍复用细柄画笔：管理成员的 DRAG 叶把 256×64 HANDLE 画笔拉伸到 476dp 标题宽度，整组抓手用同一画笔在 2:1 贴图上画两道描边与 0.96 内芯，贴图边界把外半侧描边切平，形成“正常胶囊 + 半透明胶囊溢出”。现管理成员与常驻工作台一样只由 Host 标题胶囊承载，`persistentHandleHighlight` 驱动同一胶囊增亮；整组抓手改用新增的 `CAPSULE` 外观：512×64 贴图匹配 18×2.2cm、单一填充、无描边与内芯，抓握只提高填充不透明度。

整组抓取不再以成员像素就绪为前提：`shellRegionDragBlocked` 只保留模态、IME、Guest 拖放与进行中的尺寸事务；移动区域是位姿操作，成员内容帧未落定不应让共享抓手静默失效。成员像素认证本身不变。

成员加入无界后顶部仍出现第二层胶囊：自由窗时期已提交的 DRAG GPU 叶在角色切换后没有退役，`layout()` 又把它重新放到成员标题的宽矩形上，旧细柄因此被拉伸成半透明叠层。现 `ShellWindowFrame` 在角色不再拥有该视觉时立即退役其 draw/occlusion 租约与 GPU 叶；同时管理成员不再暴露左右动作段，标题栏只保留 224dp Host 胶囊，不再显示局部“整理”“关闭”，成员操作统一由工作台与区域控制面承担。

验证：`:spatial-window-host:compileDebugKotlin`、`:spatial-window-host:compileDebugUnitTestKotlin`、Debug assemble 与 `checkModuleBoundaries` 通过；APK 96075714 字节，SHA-256 `fc3f22ba6645c56988c159b045eb019535fd755f63a0daf77cedcde488f07b42`，已保留数据不启动安装。未运行 JVM 测试、未启动应用或 Guest、未注入输入、未截图；hover 光学、实体 pinch、菜单内确认闭环、成员标题、抓手外观与整组抓拖均待用户手测。

同时清理本轮产生的死重量：删除无引用的 `ModelControlDimensions.HANDLE_WIDTH_M/HANDLE_HEIGHT_M` 与 `ModelContours.handle`；自由窗折叠把手复用已有并有测试覆盖的 `ShellFrameLayout.metrics().handleVisual`，不再手工重算同一矩形；整组抓手的栅格元数据与 512×64 贴图对齐；整理菜单挂载条件补上非管理成员判断，避免角色切换后残留旧菜单。

## 2026-11-10 二轮交互实施：输入域、直立布局、真实让位与连续尺寸

按[二轮可用性Plan](../../../plans/desktop/usability/README.md)实施，运行代码已修改并完成Debug构建与保留数据不启动安装；未启动应用、未注入输入、未运行JVM测试，运行与光学仍待用户手测。

输入与焦点：`shellRegionDragBlocked`只保留modal、Guest拖放和进行中尺寸事务，普通Linux文本输入enable不再阻止整组位姿移动；分隔条仍走自己的结构编辑门。区域抓手就绪改由胶囊自身`handlePrepared`认证，导航、底栏和菜单各自认证自己的Host raster；`ShellComponents`新增`MEMBER_RESIZE`、`REGION_MENU`，`REGION_HANDLE`改读`handleReady`。非拖动窗口控制Up现在按原指针/窗口结束`WINDOW_FRAME`捕获，Final pass只作幂等兜底。新增`MemberClickTracker`区分确认点击与拖动/滚动/取消，Host、Guest与标题共用；`memberConfirmed`只排latest-wins居中意图，`memberPressed`在按下时冻结该成员正在进行的导航，`ShellTransitionCoordinator`对同尺寸纯视口变化不再生成正文准备集合。

布局与尺寸：平铺行现在按工作区最大高度和行级 pitch 折叠，同一行内窗口共享 pitch，窗口高度/缩放/行内上下位置不重算 pitch；`freshReference`与区域抓取仍只取水平阅读方向，整组携带各行已有 pitch。`ShellDesktopDefaults`新增`DEFAULT_COLUMN_CELLS=28`，正文最大高由20格调至22格；新列取统一宽，新槽优先取该行剩余容量，`ShellDesktopController`的fresh join改为一窗一新列，已提交跨度/有效记忆优先，`allowResize=false`仍保持真实像素。

预览与提交：`shellDesktopCandidateSpecs`接收当前已展开成员集合，已有成员不再生成GHOST而由`presentPreview`通过统一调度器移动真实窗口，新加入/未展开目标仍画灰候选，GRID包络覆盖全部目标。`prepareHandoff`只淡出真正离开可见集的成员，`publish`只对本次淡出的成员做分阶段揭示；取消/替换从当前呈现回到已提交计划，应用从预览位置续接，不提前改归属或真实尺寸。

底栏与区域：自由窗底栏为返回/最小化/菜单/置顶/关闭，管理成员为菜单/整理/关闭；`WINDOW_ACTIONS`对管理成员恢复曝光，`chromeExposure`不再整体隐藏管理左右段。窗口菜单改为`ModelPanelAnchor.BOTTOM`并按底栏下沿`bottomGapM`定位。区域面拆为右侧紧凑导航（上一/下一窗口、上一/下一区域）、底部共享条（菜单/整理）和其下管理菜单（总览/居中/回到面前、成员索引、应用/取消）；三者各有raster、anchor与occlusion。

眼动与缩放：`ShellWindowFrame`的阻尼点（4cm容差、90ms停留、ω=9）只驱动边线点阵；角与拖拽抓手的选中和高亮一律取原始命中并当帧切换（`frameHighlightPoint`、`p.alpha` 直接赋值），原始命中与近手确认不延迟，固定点阵不随滤波位置平移。管理成员四角在无界模式进入连续尺寸草稿：只改外几何与灰色替身，正文alpha置0且不写sizing/revision/偏好；松手吸附最近合法格并提交一次`ResizeMemberSpan`（宽高联合），随后走原真实首帧事务。聚焦成员复用成熟自由缩放（连续、一次提交，且`commitFreeLayoutIfResized`对managed直接返回）。分隔条保留逐格预览、松手一次应用，未改为连续草稿。

诊断：新增去重的`input_rejected`事件（reason/focus/capture owner），用于首次Host拒绝与区域抓取拒绝；不记录坐标、正文或眼手位姿。

验证：`:app:assembleDebug`、`checkModuleBoundaries`、窗口host主源码与单测源码编译通过；APK 96126701字节，SHA-256 `0b8990dc…`，已保留数据不启动安装。未运行JVM测试、未启动应用、未注入输入、未截图；首次点击唯一根因仍未证明，实体pinch、光学直立、菜单可读性、拖角手感与眼动缓动均待用户手测。

同日用户复测报告两处故障，已按crash缓冲与既有事件修复：

- 加入无界并应用时闪退。crash缓冲为`java.lang.IllegalStateException: duplicate component instance: region-bar-1`，栈顶`ShellComponents.register`←`ModelHostRaster.<init>`←`ShellRegionBar`。新区域底栏/菜单的组件键与`ModelHostRaster`以raster key自注册的组件键同名；现改为`region-bar-component-*`/`region-menu-component-*`，raster key仍只归Host raster。
- 文件管理器在前时点击后面的首页无反应，拖动首页后可点。现有JSONL没有`input_rejected`，说明未走到raster/捕获拒绝；`ModelHostedSurface`的`pointerInput`以`blocked`为key，正文就绪/模态/resize阶段抖动会重启手势并取消刚按下的点击。现key只保留`(scene, window.id)`，`blocked`以`rememberUpdatedState`逐事件读取；被该门消费时记录`host_body_blocked`及modal/phase/ready/visible，另补`content_capture_busy`与`content_surface_unattached`。根因尚需用户复现一次后由该日志确认，不宣称已解决。

## 2026-11-10 三轮修复：点击终态、真实绘制边界、整理角标与连续尺寸

按本轮用户反馈实施，运行代码已修改并完成Debug构建与保留数据不启动安装；未启动应用、未注入输入、未运行JVM测试，运行与手感仍待用户手测。

输入终态：`MemberClickTracker`改为带`ShellInputOwner`与pointer的接触，只有产生该按下的传输可以更新或终结；Host在`ModelHostRaster.inputPointMeters`把raster像素按各轴像素/米比换成窗口局部米制，Guest按正文局部米制分类，`.012m`物理门槛不再被像素值放大。Guest正常抬手不再先`releaseButtons`取消分类，统一走`finishGuestContact`；Host空间、鼠标与Final fallback共用`finishHostContact`，先投递View的Up/Cancel再结算一次确认，Cancel与按住滚动不产生点击。`ShellInteraction`新增pointer精确`finish`；`ModelHostedSurface`用已接受Down的pointer保护后续Move/Up，blocked只拒绝新按下；`ModelHostRaster`降为VISUAL_ONLY只撤新命中，`ShellWindowFrame`失曝光只结束该控件自己的操作，不再按窗口取消正文输入。新增`input_contact`与`desktop_center`两条DEBUG因果事件，用contact_id贯通Down/终态，记录target/门控/投递/取消原因与Center结果，不记坐标、正文或位姿；首页唯一现场根因仍未证明。

呈现尺寸：native `on_window_frame_submitted`新增真实绘制矩形`[left,top,width,height]`（Surface物理像素），取自`window_content_layout`与render_tree实际提交值；有嵌入子窗的root仍按完整target发送。JNI描述符改为`(Ljava/lang/String;JIIIII)V`，Kotlin listener、`CompositorHost`、`SpatialWindowHost`、presenter与`ModelWindow.frameReady`逐层透传；同handle相同矩形去重，矩形变化通知一次，旧handle/revision不认证。`ModelWindow`把目标请求、已交换target、实际可见正文三者分开：`resize`/`prepareDesktopSize`只写请求与`requestedGeometry`，`geometry`改为已提交可见正文，新增`committedViewport`；真实帧到达后同一主线程更新target、viewport、geometry/contentGeometry与命中遮挡，纹理平面按viewport偏移居中，不拉伸旧帧。Guest坐标映射统一走`surfacePixels`/`visiblePixels`，光标与悬停不再用完整纹理冒充正文。`committedContentSize`全量更名为`committedPresentationSize`（布局事实），`LinuxWindowSizingState`新增`onPresentationCommitted`与`restorable`，冷恢复只取真实提交尺寸，宿主Surface尺寸不再写恢复基线。`ShellTransitionCoordinator`对每个preparing项先记baseline，目标未认证时即使fact已等于目标也请求一次真实帧，除非同目标已在途；repair先恢复所有受影响现存窗的已提交边界再重发/重解旧计划。

整理与角标：`MEMBER_RESIZE`在管理成员只于`arranging`或该角自身captured时曝光，ready改为自身已提交外框（不再依赖标题raster与正文busy），按part缓存context；`ShellWindowFrame`整理态四角常驻alpha `.62`，不再用onlyCorner压掉其它角，鼠标来源不再被手部样本覆盖。成员“整理”在已整理时只选中目标，区域底栏在整理时显示“完成”。

连续尺寸：新增纯模型`ShellSpanDraft`，按窗口局部米制累计增量，单帧与多帧同总位移结果一致，越过最小尺寸后反向立即响应；`SpanEdit`只组合该模型。删除`spanPointer`与`raw()`中的绝对点分支，鼠标与手都只走SDK `dragAmount`，不再双倍。`draftManagedSpan`只写`spanGeometry`（`presentedGeometry`供外框/灰替身/角hit读取），不再覆写正式geometry；`ModelResizeMotion`新增`commitOnRelease`与`endPreview(now)`，草稿只做视觉预览、不产生Guest请求，取消时从当前alpha渐显。释放从已提交facts重算合法跨度，按米制距离取最近格，等距优先原跨度，完整布局拒绝时在同一次有限候选内继续（上限32），一次`ResizeMemberSpan`联合提交并检查Preview/Apply真实结果；无变化不写locked，Rejected撤本次草稿并平滑返回。span持有期间拒绝外来结构命令，pause/移除/退役/关闭统一结算并释放RESIZE租约；分隔条按同一合法范围clamp并检查Apply结果。

居中：`memberConfirmed`记录ignored/enqueued原因，`beforeFrame`记录blocked原因与Center结果；按下时冻结整个受影响导航批次（区域与活动成员），终态后从实际呈现续到原目标或最新确认目标，不瞬移、不全局暂停时钟。

底部菜单：删除`ShellRegionNavigation`、右侧AttachmentPanel、`navKey`/`controlsAnchor`/导航专属raster与occlusion；底部菜单改为“空间桌面标题 + 复用`DesktopModeChooser`的模式选择 + 动态工作区/任务序号 + 窗口左右 + 区域左右 + 总览/居中/回到面前 + 成员索引 + 应用/取消”，高度`.58m`，导航带与滚动阈值迁到菜单与两组切换按钮，关闭菜单清带并结束滚动。区域抓手继续认证自身GPU。

验证：`:app:assembleDebug`、`:spatial-window-host:compileDebugUnitTestKotlin`、`checkModuleBoundaries`通过，`cargo check -p wayland-core -p native-bridge --target aarch64-linux-android`通过；APK 96240033字节，SHA-256 `8b574952…`，已保留数据不启动安装。未运行JVM测试、未启动应用、未注入输入或截图；首页首击、拖角手感、菜单可读性、居中动画与尺寸一致性均待用户手测，不提升Release/G0～G6。

### 区域根位姿稳定：底栏不再跟随视口或选择

用户手测三个成员同排时，点击不同成员会连带移动底部条。根因是`ShellRegionPresentation.sync`每次从**投影后**的成员姿态求包络，并用`shellRegionReadingReference`取最近成员的朝向作为区域根：`Center(id)`改变`viewportX`后，可见跨度和最近成员都变，底栏因此平移并转向。

现改为稳定容器根：新增`shellRegionPlacement`，只用活动行/任务的槽位包络`ShellPlannedWindow.rect`（参考系局部、与视口无关）求底栏/抓手/菜单的局部位置，区域根姿态直接取计划的工作参考`reference`；`sync`仅在参考、模式、拓扑结构对象、活动行/任务变化时重算，成员选择、确认点击居中与视口滚动不再触发布局重算。删除`shellRegionReadingReference`及其旧测试，新增“同一包络不同投影姿态得到同一放置”和“根位于行包络下方”两条回归。区域拖动/重定位仍改变参考并带动整组，工作区切换与真实布局变化仍会移动底栏。

验证：`:app:assembleDebug`、`:spatial-window-host:compileDebugUnitTestKotlin`、`checkModuleBoundaries`通过；APK 96240033字节，SHA-256 `8b574952…`，已保留数据不启动安装。未运行JVM测试、未启动应用、未注入输入或截图；点击不同成员时底栏位置稳定性待用户手测，不提升Release/G0～G6。
### 自由窗底栏显隐与区域根水平位置

自由窗和管理成员底栏使用共同的接近展开/离开收起时间线及真实命中；已删除底栏常驻显示偏好、设置入口和展开分支，原收起细柄、抓取及吸附位置的外壳规则保持。

区域根改为固定阅读参考的水平中心：行坐标从0向右增长，之前用槽位包络中心会让单窗居中时底栏偏右、加窗后继续右移；现`shellRegionPlacement`只从活动行包络取纵向下沿，水平中心恒为参考原点，因此单窗正对时底栏在其正下方，切换成员/居中/滚动都不移动。新增“行起点偏移时根仍在面对窗口下方”的回归。

验证：`:app:assembleDebug`、`:spatial-window-host:compileDebugUnitTestKotlin`、`checkModuleBoundaries`通过；APK 96245325字节，SHA-256 `b6a0c12d…`，已保留数据不启动安装。未运行JVM测试、未启动应用、未注入输入或截图；底栏靠近展开与区域根位置待用户手测，不提升Release/G0～G6。
### 曲面参数调试面板

三个成员同排时最左成员明显偏远：`ShellCurvedViewport`的sag随`|x|`增长而`depth=distance-sag`趋近0，成员到观察者的距离趋近`|x|`，因此行越宽、视口越偏向一侧，远端成员越远；这是曲线公式与行宽共同作用，不是预览或焦点状态错误。为便于实测取值，区域菜单的可滚动区顶部新增“曲面参数”：工作距离`distanceM`（0.90–3.50m）、水平曲率`horizontalCurvature`、垂直曲率`verticalCurvature`（0–1），各以0.05步进加减并可“恢复默认”。参数经`SpatialWindowHostProvider.setDesktopPreferences`持久化到既有`DesktopPreferences`；`ShellSceneController.immediatePreferenceApply`让调试面板的改动直接`Configure`并`applyPreview`，设置页仍保留预览/应用合同。菜单的`ModelPresentationFrame`纳入偏好值，保证Host纹理在参数变化时请求真实帧。默认值暂不改动，待用户实测后确定。

验证：`:app:assembleDebug`、`:spatial-window-host:compileDebugUnitTestKotlin`、`checkModuleBoundaries`通过；APK 96265285字节，SHA-256 `0cee621f…`，已保留数据不启动安装。未运行JVM测试、未启动应用、未注入输入或截图；参数面板可读性、即时重排与最终默认值待用户手测。
### 统一曲面、真实间距与行内刚体焦点

用户实测三窗同排时，中间窗平面延伸会从两侧窗靠内位置穿过，侧窗明显偏远；点击某窗居中后整排相对关系又变化。根因有三：旧剖面是有界抛物线，矢高小于同半径圆弧，`|x|` 越大成员到观察点越远；平面网格的`GAP_M`直接映射到圆弧后真实边缘间隙被放大；焦点通过改`viewportX`重新投影每个窗，不是刚体变换。

现`ShellCurvedViewport`只保留一个统一旋转曲面：`a=d/h`，`f_v(y)=d·s/(d+s)`（`s=v·y²/(2d)`），`ρ(y)=a-f_v(y)`，`θ=u/a`，`S(u,y)=(ρ sinθ, y, f_v+ρ(1-cosθ))`；`h=0`取平面极限。窗口竖直，水平朝向取切向；`h=1`时切向即指向阅读点。`ShellTilingLayout`在现有rect生成后按列计算连续弧坐标`u`：相邻列以`GAP_M`为目标二分最小弧步长，矩形距离分解为XZ线段距离与Y区间间隙；`rect.x`只保留逻辑槽位顺序，`u`写入`ShellTiledRowGeometry.arcs`，`ShellTiledGeometry`记录所用`DesktopPreferences`，偏好变化时`reproject`重算arcs。`ShellDesktopRow.viewportX`改名`focusU`；`Center`令`focusU=u_target`，`Reveal`二分最近的舒适焦点。

行内焦点改为刚体：`ShellFrameScheduler.submitRow`用一条`ShellScalarMotion`驱动整行焦点角，每帧由`W(focusU)∘W(newFocus)⁻¹`变换各成员的静态局部位姿；目标列到正前方且yaw=0，其他成员保持相对距离/朝向。`ShellSceneController.publish`仅在“同一活动行、同一槽位/偏好/参考、仅`focusU`变化”时走该路径，其余计划仍用原逐目标批次；`moving`/`MOTION`保护覆盖行运动。可见性按列距：焦点列与左右第一邻列完全不透明；第二邻列只在外侧半幅由外向内渐隐（`ModelEdgeFade`，外侧alpha 0→内侧1）；第三邻列及更远`pose=null`、`interactive=false`。渐隐由`ModelMaskShader`在Host raster的`DST_OUT`遮罩里叠加水平`smoothstep`，不逐帧读回或复制纹理；`ModelWindow.desktopEdgeFade`由`ShellSceneController.publish`从计划写入，body与左右chrome part读取，`ShellResidency`的VISIBLE/WARM/PARKED负责回收，不新增状态枚举。

回归：`ShellCurvedViewportTest`覆盖曲面/等距/刚体；`ShellTilingLayoutTest`覆盖等宽/不同宽/resize/混合高度的真实边缘间隙与五列可见范围；`ShellTiledProjectionTest`覆盖焦点弧坐标与远端隐藏；`ShellDesktopControllerTest`覆盖Workspace隔离与锚点；`ShellFrameSchedulerTest`覆盖行运动中间帧刚体；`ShellRowReuseTest`覆盖arcs复用。

验证：`:app:assembleDebug`、`:spatial-window-host:compileDebugUnitTestKotlin`、`checkModuleBoundaries`通过；`:spatial-window-host:testDebugUnitTest`全模块通过（含`ShellCurvedViewportTest`、`ShellTilingLayoutTest`、`ShellTiledProjectionTest`、`ShellDesktopControllerTest`、`ShellFrameSchedulerTest`、`ShellRowReuseTest`、`ShellDesktopCardsTest`、`ShellSpanDraftTest`、`ModelResizeMotionTest`）。APK 96289757字节，SHA-256 `3d98ff07…`，已保留数据不启动安装。未启动应用、未注入输入或截图；三窗等距、中间平面擦边、焦点刚体、五列可见/边缘渐隐、顶栏按钮移除与调参手感待用户手测。

### 彻底隐藏冻结、掩码评估节流与高亮延迟边界

彻底隐藏的窗口沿用既有单一路径：计划把成员置为`pose=null, interactive=false`后先渐隐到alpha 0，`ShellSceneController.afterFrame`在运动结束调用`ModelWindow.minimize(true)`，经`onVisibility(0)`落到native `VisibilityLevel::Hidden`——停止渲染、扣住frame callback并向客户端发`Suspended`；恢复时`minimize(false)`发回可见档位，native `render_current`重放最后缓冲，正文在渐隐/完整呈现前即可见。渐隐列只受`edgeFade`影响，保持30 Hz活跃；`ShellResidency`继续负责WARM/PARKED回收。本轮把档位发送收敛为`ImmersiveScene.guestTier/syncGuestTier`：焦点切换、整Stage可见性与`minimize`共用同一规则（0隐藏/1可见/2聚焦），恢复的聚焦窗口不再停在30 Hz。

卡顿主因是遮挡羽化掩码每帧重算：旧门限为眼位移动1 mm即`invalidate`，`ModelFeatherCadence`在任何版本变化后再强制评估30帧，4个窗口家族各跑4个256×224 GPU pass并串行等待fence，还驱动每个raster与每个控制叶重录。现改为`viewerDrifted`6 mm眼位门限（羽化本身模糊并有720 ms交叉渐变）与`ModelFeatherSchedule`66 ms最少间隔，只有版本或优先级真变化才评估，失败仍由`retryAfter`限制；静止时不再评估。命中平面重建的眼位量化由0.5 mm改为4 mm（`HIT_VIEWER_QUANTUM_M`），命中带厚度8 cm，不改变命中对象。

高亮延迟只保留给视线圆点与窗口边线点阵：`frameHighlightPoint`规定角与拖拽抓手一律取原始`proximity`，边线才读阻尼点；角/抓手的`p.alpha`直接取目标值，当帧切换，边线保留原缓动。点击、hover、命中与鼠标光标仍全部来自原始gaze或平台`SpatialPointerInfo`，`ShellGazeMotion`只有圆点一个消费者。

验证：`:spatial-window-host:testDebugUnitTest`（`ModelFamilyFeatherTest`、`ShellFrameHighlightTest`）、`:app:assembleDebug`、`:spatial-window-host:compileDebugUnitTestKotlin`、`checkModuleBoundaries`通过；APK 96348057字节，SHA-256 `00a281ad…`，已保留数据不启动安装。未启动应用、未注入输入或截图；四窗流畅度、冻结档位与高亮手感待用户手测。

---

[上一节：热路径、首帧与可用性检查](render.md) · [下一节：工作区、换位与主线整合](workspace.md)
