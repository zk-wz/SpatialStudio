# 当前实现与窗口管理改动

[沉浸空间（Spatial Shell）：源码映射与演进](README.md)

2026-11-19，多轨一列一窗与穹幕拖入网格按[多轨设计](../MULTI-TRACK-WORKSPACE.md)和[穹幕网格规则](../FREE-CANOPY-WORKSPACE.md#18-网格在窗口拖动期间显示)实施。多轨标题候选使用起拖几何，按可见列中心决定列间和两端的插入位置，现有轨道共用Move与落点参考框，同行移动保留列身份。普通插入按稳定窗口身份保留旧阅读锚点，显式中央落点通过既有居中导航处理。穹幕自由窗的有效曲面参考框与原网格使用同一场景时钟同步渐变。下文保留先前各轮实施记录。

2026-11-18按[穹幕内外遮挡设计](../FREE-CANOPY-WORKSPACE.md#21-自由窗口遮挡与收起菜单的局部优先级)修订家族排序及羽化。外部窗口分隔穹幕局部排序，收起条排除在对内轮廓之外，展开表面保留对内羽化。对内外轮廓分别缓存，现有家族和输入身份共用。

2026-11-18穹幕[参考反馈§19](../FREE-CANOPY-WORKSPACE.md#19-参考边框及时撤除与网格渐变)/[独立焦点§20](../FREE-CANOPY-WORKSPACE.md#20-成员点击不联动其他成员的外部层级)：canopyOutline只消费当前手势，ShellCanopyOutlineMotion空目标直接清除，不等待dragFeedback/尺寸交接或运动退休；ShellCanopyGridFade在原帧观察者驱动140/160ms透明度，ShellGridMeshPresentation复用材质。ModelContainerPolicy.focusGroup保留CANOPY独立家族，局部排序只重排连续成员段，ImmersiveScene统一消费，现由CANOPY与TILED共用局部窗口层级。

2026-11-17[穹幕局部置顶与连锁推让](../FREE-CANOPY-WORKSPACE.md#14-容器内互不羽化无重叠推让与连续动画)：ModelContainerPolicy/FamilyPriority/WindowStack统一局部顺序与有效pin，旧pin记忆保留，进出作用域清理旧遮罩并使异步优先级版本失效；CanopyLayout规范化真实大小后通过ShellCanopyPacking按当前两参考框几何关系选择轴/侧，并用只读实际呈现采样选择最近接触链，连锁推让并在原位腾出后回位，边界失败保留最后合法预览并在正常松手时提交。活动直接租约可复用ShellMotion连续追踪，参考框以ShellCanopyOutlineMotion在原帧钟插值、仅替换正在运动的小Mesh几何；大网格几何缓存保留、仅CANOPY拖动/缩放期间显示，真实内容及其他模式保持。静态/Debug/用户手测边界见专项Plan。

2026-11-17首页与常驻控制窗的初始放置改为场景固定坐标：ModelWindow.placeInitially使用environmentEyeHeight及固定前向，当前试用深度2.25m、首页右侧0.35m、控制窗左侧1.2m（用户复验后调远并向两侧分开）；忽略两者旧位置/旋转/呈现scale，保留原像素密度与普通窗口恢复。ImmersiveScene初建与tick补放及ModelWindow普通新建共用该入口，主动呼回仍用placeInFrontOfViewer，首次有效眼高与真实GPU首帧条件保持。见[产品§2.1](../experience/first-run.md#21-full-space入场与导航)与[Plan§38](../../../plans/desktop/management/stacking.md#38-full-space首页与控制面板固定初始位置)；运行和光学效果待用户手测。

2026-11-17[自由穹幕调试版](../FREE-CANOPY-WORKSPACE.md)接入第二入口：CANOPY拓扑保存二维整格参考坐标及跨度，默认正前方9米、竖向总弯折角可调1°～200°的正交参考网格由同一函数生成，窗口通过区域中心与对边平均方向确定平面姿态；移动保留真实像素和显示比例，只改位置与旋转，曲面与原平面网格共用材质及GPU呈现。完整/零选、增量添加、标题移动、共用SpanEdit缩放、移出及关闭接入原桌面事务；移动/缩放显示曲面占位边框，管理栏与无限多轨共用锚点，Debug菜单可直接添加默认14×10格Host调试窗；聚焦仍仅占位。静态交付与运行边界见[专项Plan](../../../plans/desktop/canopy/README.md)。

模式首页按 FREEFORM、CANOPY、TILED 的顺序提供三个等宽按钮，共用中英文模式名和现有切换事务。FOCUS 仍可用于内部逻辑。见[产品§3.1](../experience/navigation.md#31-全局空间桌面入口)与[Plan§41](../../../plans/desktop/management/stacking.md#41-三个布局入口与模式命名)。

2026-11-17无布局差异拖动的回位修订：Scene.execute在fromDrag调用中将当前spanEdit/grabbed窗口作为瞬时frameGestureOwner传给DesktopController。控制器在最终候选affected中合入该窗口，并记录此次外壳手势归属，不改变几何失效、真实尺寸或目标计算。StepTiledRow保持原阅读列时即使affectedPlanWindows没有布局差异，被直接抓取的成员也会参与原coordinator检查及publish；释放DIRECT后由原scheduler接收原目标，从实际放手位姿归位。Apply仍复用已展示候选，未变邻窗不加入运动，非拖动调用保留原差异路径，见[设计§20](../MULTI-TRACK-WORKSPACE.md#20-布局不变的拖动松手仍归还窗口位置)与[Plan§36](../../../plans/desktop/management/stacking.md#36-原阅读列侧边拖动松手返回目标位置)。

2026-11-16拆列原列阅读锚点修订：共同ShellTilingLayout.remapFocus以geometrySource对应的原拓扑和目标membership比较稳定workspace/column归属。同排成员拆向新列时，先由保留原列的可读成员换算focus，再走一般同序/插入规则；不再把同列重复弧距交给末成员或因成员顺序变化留在新列旧坐标。原行实际移出仍优先原最近存活成员策略，交换等归属未变场景不进入拆列锚点分支；没有松手后导航或独立动画修正。中央合并向左/右拆出，余窗保持中心，新列在对应侧；侧列拆分保持其它原阅读列，见[设计§19](../../../plans/desktop/management/stacking.md#35-拆列时原列保留中央阅读位置)及[Plan§35](../../../plans/desktop/management/stacking.md#35-拆列时原列保留中央阅读位置)。

2026-11-16合并列外侧拆分修订：ShellTiledDragTarget.splitGap把最左/最右可见列外沿以外改为持续接收区域，沿原SPLIT_HOLD_M与SPLIT_BAND_M差额保留回入迟滞；内部列间缝继续原有限窄带。删除旧外侧有限seam中心±band限制，快速跳过窄带和继续拖远均返回同侧Split，不改行接收/有限坐标/纵向范围/单成员限制。仍经SplitTiledMember共同布局、原GHOST与Apply，独立宽度、拆后恢复高度及真实首帧条件保持，见[设计§18](../../../plans/desktop/management/drag.md#34-合并成员拖过左右外沿后保持拆分候选)及[Plan§34](../../../plans/desktop/management/drag.md#34-合并成员拖过左右外沿后保持拆分候选)。

2026-11-16十一格正文行高与独立成员宽度：ROW_HEIGHT为22基础格/11可见格，ShellTrackLayout另保留一格外置控制带；heightCapacity只扣内部一格竖缝，verticalGaps按正文边缘固定间距换算包络间距。FREE_BOTTOM_M修正为标题中心偏移＋半高，与真实titleRect一致，不改标题位置/样式。ShellSlot唯一持有widthCells/widthLocked，ShellColumn只持有结构；所有完整/连续布局、ResizeMemberSpan、抓角范围/目标、Stack/Split/Move/恢复和逐窗记忆改用成员宽度。列的最大包络只避让邻列，不再强制每窗内容同宽；删除widthRange整列交集及sourceColumns宽度副本，原逐窗尺寸范围/锁定拒绝仍保持。Debug desktopSchemaVersion升为2，将widthCells从列移入各成员。见[轨道设计§17](../MULTI-TRACK-WORKSPACE.md#17-十一格正文行高与窗口独立尺寸)及[Plan§33](../../../plans/desktop/management/drag.md#33-十一格正文高度严格一格竖缝与成员宽度独立)。

2026-11-16侧边拖动单列上限：A中央/B右一/C右二，C拖到B右侧后B居中而非C居中；几何复用及重新求解共同应用stepToward，以原阅读位置选择相邻列，不按被拖窗直接跨列。预览/Apply仍接续当前呈现，当时的实现见[Plan§32](../../../plans/desktop/management/drag.md#32-侧边拖动从原阅读列最多前进一列)。

2026-11-16合并/拆分与预览提交修订：StackTiledMember显式center合并列；ShellTilingLayout共享verticalGaps计算容量/完整布局/连续预览，底栏及附件占用与名义一格间隙合并；stackHeights自动用基础整数格均分并尊重真实固定轴，手动ShellSpanSnap步长不变。separatedColumn从geometrySource或原拓扑识别堆叠成员离开，共同填满原列余窗及新独立列，覆盖Split/Move/新行/Remove及关闭重排，独立列普通跨行仍保留自有高度；源码删除Split单入口的重复分高。源余窗真实尺寸会变化时，Transfer/NewRow/Stack反馈也使用预挂载GHOST，原短body按同一临时视觉合同交接。publish按已Apply且transitionId匹配的DragFeedback标记continuingPreview，shellRowFocusChange不再为已展示预览新建旧focus行标量；既有逐窗目标/速度接续，真正导航仍使用submitRow。交付见[Plan§30](../../../plans/desktop/management/drag.md#30-合并列居中竖向留白与拆分恢复高度)及[§31](../../../plans/desktop/management/drag.md#31-松手发布已呈现候选时不重播整行导航)。

2026-11-16Linux自由缩放修复：只读现场确认外壳/正文几何代际已脱节却结束事务。ModelWindow将本次手动最终草稿明确交给请求，成功Linux目标消费所属请求，同Surface复用同步真实边界；modelContentViewport统一回执原点+宽高到右下角的转换。维持[架构§7真实尺寸交接](../shell/transitions.md#motion)及现有首帧/尺寸约束，四角/底栏保持。构建、规格源码编译及固定APK仅安装完成，未启动/运行测试，事实与未验项见[排查与交付](../../../evidence/pointer/resize-2.md#full自由缩放异常只读排查)。


2026-11-16预览偶发停动修订：原pauseNavigationForPress仅在发现运动后才标记navigationFrozen，静止初按未消费，随后HELD把本次拖动新启动的让位动画冻结，同候选又不重发。现由ShellPressMotion按真实ShellInteraction.Capture实例消费一次初按，空运动同样记录；新捕获即使设备/指针字段相同也重新处理，无需等待空闲帧。已有原导航用scheduler原租约/直接呈现精确停位再沿alpha通道收敛，不依赖会被全局动效偏好覆盖的reduced批次。来源窗口以外的关闭不重置正在进行的按下，候选、迟滞及原写权保持，见[Plan§29](../../../plans/desktop/management/drag.md#29-持续按住错误冻结让位预览)。

2026-11-16侧边居中与控制内部层序：ShellTiledDragTarget将中央叠放收窄为目标宽约20%（半宽最多10cm），近来源侧走Step→StepTiledRow纯阅读预览，ShellNavigation.stepToward在共同reproject中按原focus最近列朝被拖列最多前进一列，不使用selected作为阅读位置，也不按预览累积旋转；原CenterTiledMember命令及调用者已替换，显式center导航保持。远侧沿原Swap；列顺序/尺寸/活动行不因Step变化。ModelContainerPolicy由实际成员/计划与共享alpha派生，ModelFamilyPriority/ModelWindowStack复用同一组内顺序，只将管理成员移到控制后，不改变自由窗相对控制的位置；绘制基态/过渡目标和原命中共同遵守。ModelOcclusionRegistry按family过滤隐藏目标/未完全入场的发送者、禁止成员对区域控制发送效果，立即清除失效来源旧mask/渐隐并以priority revision拒绝旧异步结果。没有全局pin或额外Surface，见[Plan§27](../../../plans/desktop/management/drag.md#27-目标窄区叠放侧边居中与管理控制内部层序)。

2026-11-17外框特效与透明热区删除：按[产品§9](../experience/continuity.md#chrome)，Full窗口网格圈、点阵、最外层边线与高亮，以及原四边透明拖动环均删除。ShellWindowFrame只创建底部DRAG和四个resize角，MOVE四边控制项、edges矩形、FREE_FRAME组件及四边近手距离计算退役；固定窗不再为已删边带预留侧向布局包络。原手动/管理缩放、四角几何和标题/细柄owner保持；Debug命中查询、规格、文档与[外框Plan](../../../plans/desktop/frame/README.md)同步，运行待用户复验。


2026-11-16来源行居中：ShellTilingLayout的共同成员映射检测到原成员离开来源行时，不再向旧阅读空位外推/插值；选择距离旧阅读位置最近的未最小化剩余成员，等距优先右侧，并使用其新列弧距作为focus。原中央列仍存活则保持该列，仅余一列时必定正对中央。Move到已有行/相邻新行、Remove和关闭重排共用该计算，预览与提交同源，取消回原计划；纯插入/尺寸调整及显式导航合同保持，见[Plan§26](../../../plans/desktop/management/drag.md#26-移出来源行后的剩余窗口居中)。

2026-11-16单行跨行补齐：§24用户复验仍失败，原接收集合仅含已提交工作区，单行不可能拖出第二行。ShellTiledRowTarget区分Existing和NewRow，ShellTrackHit复用同一有限轨道距离算法，抓取时按原ShellTrackLayout计算最上/最下边界之外的相邻轨道；NewRow没有伪造workspace身份。落点经WorkspaceEdge→Move生成真实workspace并按稳定边界行插入，keepViewport保留原活动行和唯一允许的活动空行，取消不落拓扑；已有行直接Transfer。沿原预挂载GHOST显示实际新行位置并在原0/+1策略下提交，见[Plan§25](../../../plans/desktop/management/drag.md#25-单行拖出相邻新行的缺失路径)。原问题保持运行待复验。

2026-11-16新增成员/跨行修订：菜单Join明确center首个新窗；ShellTilingLayout按共同存活成员身份换算插列/删除后的阅读弧距，连续预览和提交不保留过期数值。ModelUiInput复用同一MotionEventAdapter与Window全局元数据，把已抓取的无界鼠标标题位置送到原managedPointer累计器；同包Stage移动去重，原SDK捕获/松手/取消保持。跨行/非展开行继续用Transfer→Move/keepViewport，预挂载虚线框立即到实际目标且仅在活跃反馈期间置于正文前方；不永久提升管理面板、不唤醒后台整行。见[Plan§24](../../../plans/desktop/management/drag.md#24-新增成员居中与跨行落点修复)，真实操作待用户复验。

2026-11-16管理控制修订：ShellRegionPresentation删除成员/轨道包络输入，以无界0.96m/聚焦1.05m固定名义高度定位共享条与菜单/操作；空态、缩放、偏角和切层不改变其局部位置。区域仅启用时登记优先级，明确聚焦区域才提升；ImmersiveScene移除区域永久末位，聚焦目标切换先同步临时前景组再提升实际目标，绘制/命中/羽化保持公共路径。下文旧记录中的按内容下沿让位、最低可见行定位及区域永久置顶均已被本修订替代，交付见[Plan§23](../../../plans/desktop/management/drag.md#23-管理面板固定锚点与解除永久置顶)。

> 更新：2026-11-16。本文记录当前代码职责、真实边界与已知未闭合项，不是功能完成或设备通过声明。目标分别见[空间桌面产品与交互](../experience/README.md)和[Spatial Shell架构](../shell/README.md)；历史任务追溯见[Shell专项](../../../work/desktop.md)，运行事实见[真机分册](../../../evidence/README.md)。当前版本 SDK BOM 为 6.1.9、Android API 36。

## 当前实施状态

2026-11-16换层交接修订：prepareHandoff只对同一Tiled成员集合的活动行切换取消先淡出等待，真实内容、尺寸、版本、模态和捕获仍由原coordinator检查。ShellTrackMember新增起始alpha，FrameScheduler以轨道共同progress同时求位姿和alpha，不再逐帧强制终态1；Scene收集入场/保持/离场成员并在minimize(false)前设置初始位姿/透明度。ShellTrackTransition按稳定行ID对齐实际运动剖面和边缘空行；冷端点构造和scheduler绑定都继承初始透明度。完全透明后才按空闲帧逐项minimize或park，ShellResidency更新保护原因但遵守传入的收尾预算；geometryDirty保留到运动结束再求解。见[Plan§22](../../../plans/desktop/management/rows.md#22-换层同步淡入淡出与延后后台隐藏)，性能尚待用户手测，不据源码量化收益。

当前纵向参数由 DesktopPreferences.verticalBendDegrees 提供，默认30°，容器设置以5°步进调节10°～30°。ShellTrackLayout按相对行号乘偏角并从共享边界递推，横向ShellCurvedViewport公式不变；原有限/前向边界及75°呈现判据保持，冷层在未来活动位置验证。ShellRowLanes只投影0/+1真实正文，旧竖向半层渐隐退役；ShellRowHintPresentation沿-1/+2最近边界呈现固定低矮GPU条，无业务身份、Surface、附件或输入，root由公共scheduler写位姿并注册背景family，单Mesh/共享材质随Stage关闭。菜单临时偏好复用Configure/Preview，松手Apply并保存，关闭取消自己持有的草稿；Configure不再为选中侧窗隐式Reveal。见[Plan§20](../../../plans/desktop/management/rows.md#20-纵向小偏角调试与两层展开)。

2026-11-16缩放居中修复：完整尺寸求解与previewSpan均按重算前后的列弧距换算原阅读位置，同序成员尺寸/包络变化后原中央列仍正对参考。ShellLayoutInput保留已提交geometrySource作为阅读依据，reuseGeometry只控制旧槽位是否可复用，缓存失效不再丢失阅读坐标；不因拖角自动选择侧窗。标题移动从原始Stage起点累计dragPoint后反变换，按实际轨道求接收和局部落点，不再从已投影显示位置叠加增量；Transfer/Move/keepViewport沿原真实尺寸链提交。交付和运行边界见[Plan§19](../../../plans/desktop/management/rows.md#19-缩放后的阅读列居中与跨行拖动修复)。

2026-11-16当前起拖/跨行路径：ShellSceneController的dragOrigin仅持有本次视觉快照，抓取即显示源平面框，无候选不创建事务；ShellCurvedViewport.closestTrack按实际轨道剖面的距离选择接收行，ShellTiledDragTarget在该行局部坐标及自身横向焦点中判断Transfer，复用Move/keepViewport和原真实尺寸链。GHOST只预挂载实际展开成员，冷成员不唤醒。整片曲面网格及ShellContainerGrid/ShellSnapSurface/ShellSnapGrid已删除；ShellResizeGridPresentation仅在缩放时显示固定对角平面网格，结束及关闭精确释放。见[Plan§18](../../../plans/desktop/management/rows.md#18-撤销球面并恢复多层轨道)。

2026-11-16当前按[多层轨道设计](../MULTI-TRACK-WORKSPACE.md)执行，用户已撤销球面方案。ShellTrackLayout递推各层连接边界、深度和统一行俯仰，ShellCurvedViewport按所属层轨迹提供位置/朝向及逆变换；ShellTilingLayout恢复实际包络占用和按层连续弧距求解，冷行仍在未来活动位置验证。ShellTrackState从最上层上边界向下重建，FrameScheduler插值边界及各层俯仰，保持上下连接边界连续。删除球面投影/专用比例/共同球面原点及相关规格；窗口平面Mesh/Surface/像素输入未改，9米及普通距离补偿保留。下文按日期保留的旧实现和验证记录属于历史，当前职责以本节及文末轨道算法为准，不以历史球面/曲面网格记录作为现行验收条件。

<a id="窗口管理重设计待实施"></a>
### 窗口管理重设计

2026-11-15已按[产品§3](../experience/navigation.md#entry-points)及[专项Plan](../../../plans/desktop/management/README.md)实施中央固定容器与模式选择流程。Debug构建、模块边界、受影响规格源码编译和定向UI样式静态检查已通过，最终安装及手测边界见Plan§7；未执行运行测试，不据代码提升DESK/ARCH或聚焦完整体验结论。

|实现位置|当前责任与行为|
|---|---|
|ShellModeControls / ShellWorkbenchSelection|模式首页三个选项；完整集合与增量添加共用有作用域的选择设施；独立列表、数量、预览、应用/取消，完成后清理草稿|
|ShellDesktopController.SwitchMode|显式消费完整集合，同模式处理增删；零选可提交；未选旧成员按原规则转自由，原自由未选不参与；恢复记忆只针对所选成员|
|ShellDesktopSnapshot.without / ShellFocusLayout|零成员无界保留一个活动空工作区，聚焦保留无任务的空区域；不自动改为FREEFORM；保留非空列/任务、唯一归属及尺寸等其它结构合同|
|ShellSceneController.centralReference|复用Stage中央原点、environmentEyeHeight和工作距离，所有模式/预览/参数同源，不采模式点击时的即时头位；移除RELOCATE及快捷键/Debug旁路|
|ShellRegionPresentation / ImmersiveScene / ShellComponents|固定中央root，控制栏及子面板按模式名义高度固定局部位置；独立空提示与控件呈现，空态无业务/抓取碰撞；整组handle、GPU叶及远距/近手/鼠标拖动链删除|
|ShellRegionControls / ShellDesktopControls / ModelWindowList|区域玻璃胶囊为添加/设置/操作三入口，添加复用导航选窗页，真实控制面尺寸同步呈现和命中；多轨四向，穹幕只有预留左右键；窗口标题栏管理菜单已删除，列表不直接启用其它模式，成员拖缩和自由窗原路径保留|

下文保留旧版本建设/交付事实，涉及整体抓手、局部窗口菜单/切模式、管理成员顶部常显标题、点击旋转、即时头位参考或最后成员退自由的段落只适用于其当时版本。当前操作以[指南](../../../guides/desktop/SPATIAL-SHELL.md)和本节为准，历史设备证据不改写。

用户首测零选应用即闪退，既有crash日志确认区域容器与ModelHostRaster重复登记region-bar-1，菜单同类。现移除区域容器无消费者的曝光副本与重复组件租约，实际栅格独占bar/menu/empty的注册及退役，原重复key检查保持；构建/仅安装与原故障待复验分别见[修订记录](../../../plans/desktop/management/entry.md#8-零选应用闪退修订)，不能沿用此前“未运行”忽略已出现的失败。

用户随后指出9m变成纯透视缩小，已按普通窗口既有ModelDistanceScale补齐：DesktopPreferences派生唯一呈现比例和局部眼距，centralReference用于初始/参数更新；Tiled曲率/折叠、网格及候选统一使用局部眼距，成员和区域从同一参考继承scale，聚焦候选不丢scale，成员拖动换算除以参考scale。距离更新使用公共位姿运动，跨参考变化不走固定参考的折叠动画；移出按各窗自由记忆曲线恢复比例，不把区域scale叠进独立窗口。内容像素/整数格及普通窗口曲线系数不变，详见[距离补偿交付](../../../plans/desktop/management/entry.md#10-普通窗口距离补偿关系接入)。

---

[下一节：布局、真实内容与交互实现](engine.md)
