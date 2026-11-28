# Spatial Shell 实施映射

2026-11-19，多轨一列一窗与穹幕拖入网格按[多轨设计](MULTI-TRACK-WORKSPACE.md)和[穹幕网格规则](FREE-CANOPY-WORKSPACE.md#18-网格仅在窗口拖动期间显示)实施。多轨标题候选使用起拖几何，按可见列中心决定列间和两端的插入位置，现有轨道共用Move与落点参考框，同行移动保留列身份。普通插入按稳定窗口身份保留旧阅读锚点，显式中央落点通过既有居中导航处理。穹幕自由窗的有效曲面参考框与原网格使用同一场景时钟同步渐变。下文保留先前各轮实施记录。

2026-11-18按[穹幕内外遮挡设计](FREE-CANOPY-WORKSPACE.md#21-自由窗口遮挡与收起菜单的局部优先级)修订家族排序及羽化。外部窗口分隔穹幕局部排序，收起条排除在对内轮廓之外，展开表面保留对内羽化。对内外轮廓分别缓存，现有家族和输入身份共用。

2026-11-18穹幕[参考反馈§19](FREE-CANOPY-WORKSPACE.md#19-参考边框及时撤除与网格渐变)/[独立焦点§20](FREE-CANOPY-WORKSPACE.md#20-成员点击不联动其他成员的外部层级)：canopyOutline只消费当前手势，ShellCanopyOutlineMotion空目标直接清除，不等待dragFeedback/尺寸交接或运动退休；ShellCanopyGridFade在原帧观察者驱动140/160ms透明度，ShellGridMeshPresentation复用材质。ModelContainerPolicy.focusGroup保留CANOPY独立家族，局部排序只重排连续成员段，ImmersiveScene统一消费，现由CANOPY与TILED共用局部窗口层级。

2026-11-17[穹幕局部置顶与连锁推让](FREE-CANOPY-WORKSPACE.md#14-容器内互不羽化无重叠推让与连续动画)：ModelContainerPolicy/FamilyPriority/WindowStack统一局部顺序与有效pin，旧pin记忆保留，进出作用域清理旧遮罩并使异步优先级版本失效；CanopyLayout规范化真实大小后通过ShellCanopyPacking按当前两参考框几何关系选择轴/侧，并用只读实际呈现采样选择最近接触链，连锁推让并在原位腾出后回位，边界失败保留最后合法预览并在正常松手时提交。活动直接租约可复用ShellMotion连续追踪，参考框以ShellCanopyOutlineMotion在原帧钟插值、仅替换正在运动的小Mesh几何；大网格几何缓存保留、仅CANOPY拖动/缩放期间显示，真实内容及其他模式保持。静态/Debug/用户手测边界见专项Plan。

2026-11-17首页与常驻控制窗的初始放置改为场景固定坐标：ModelWindow.placeInitially使用environmentEyeHeight及固定前向，当前试用深度2.25m、首页右侧0.35m、控制窗左侧1.2m（用户复验后调远并向两侧分开）；忽略两者旧位置/旋转/呈现scale，保留原像素密度与普通窗口恢复。ImmersiveScene初建与tick补放及ModelWindow普通新建共用该入口，主动呼回仍用placeInFrontOfViewer，首次有效眼高与真实GPU首帧条件保持。见[产品§2.1](SPATIAL-DESKTOP.md#21-full-space首页与控制面板的初始位置)与[Plan§38](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#38-full-space首页与控制面板固定初始位置)；运行和光学效果待用户手测。

2026-11-17[自由穹幕调试版](FREE-CANOPY-WORKSPACE.md)接入第二入口：CANOPY拓扑保存二维整格参考坐标及跨度，默认正前方9米、竖向总弯折角可调1°～200°的正交参考网格由同一函数生成，窗口通过区域中心与对边平均方向确定平面姿态；移动保留真实像素和显示比例，只改位置与旋转，曲面与原平面网格共用材质及GPU呈现。完整/零选、增量添加、标题移动、共用SpanEdit缩放、移出及关闭接入原桌面事务；移动/缩放显示曲面占位边框，管理栏与无限多轨共用锚点，Debug菜单可直接添加默认14×10格Host调试窗；聚焦仍仅占位。静态交付与运行边界见[专项Plan](../progress/FREE-CANOPY-WORKSPACE-PLAN.md)。

模式首页按 FREEFORM、CANOPY、TILED 的顺序提供三个等宽按钮，共用中英文模式名和现有切换事务。FOCUS 仍可用于内部逻辑。见[产品§3.1](SPATIAL-DESKTOP.md#31-全局空间桌面入口)与[Plan§41](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#41-三个布局入口与模式命名)。

2026-11-17无布局差异拖动的回位修订：Scene.execute在fromDrag调用中将当前spanEdit/grabbed窗口作为瞬时frameGestureOwner传给DesktopController。控制器在最终候选affected中合入该窗口，并记录此次外壳手势归属，不改变几何失效、真实尺寸或目标计算。StepTiledRow保持原阅读列时即使affectedPlanWindows没有布局差异，被直接抓取的成员也会参与原coordinator检查及publish；释放DIRECT后由原scheduler接收原目标，从实际放手位姿归位。Apply仍复用已展示候选，未变邻窗不加入运动，非拖动调用保留原差异路径，见[设计§20](MULTI-TRACK-WORKSPACE.md#20-布局不变的拖动松手仍归还窗口位置)与[Plan§36](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#36-原阅读列侧边拖动松手返回目标位置)。

2026-11-16拆列原列阅读锚点修订：共同ShellTilingLayout.remapFocus以geometrySource对应的原拓扑和目标membership比较稳定workspace/column归属。同排成员拆向新列时，先由保留原列的可读成员换算focus，再走一般同序/插入规则；不再把同列重复弧距交给末成员或因成员顺序变化留在新列旧坐标。原行实际移出仍优先原最近存活成员策略，交换等归属未变场景不进入拆列锚点分支；没有松手后导航或独立动画修正。中央合并向左/右拆出，余窗保持中心，新列在对应侧；侧列拆分保持其它原阅读列，见[设计§19](MULTI-TRACK-WORKSPACE.md#19-拆出侧窗时阅读位置跟随原列)及[Plan§35](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#35-拆列时原列保留中央阅读位置)。

2026-11-16合并列外侧拆分修订：ShellTiledDragTarget.splitGap把最左/最右可见列外沿以外改为持续接收区域，沿原SPLIT_HOLD_M与SPLIT_BAND_M差额保留回入迟滞；内部列间缝继续原有限窄带。删除旧外侧有限seam中心±band限制，快速跳过窄带和继续拖远均返回同侧Split，不改行接收/有限坐标/纵向范围/单成员限制。仍经SplitTiledMember共同布局、原GHOST与Apply，独立宽度、拆后恢复高度及真实首帧条件保持，见[设计§18](MULTI-TRACK-WORKSPACE.md#18-合并成员向行外侧拖出时持续接收拆列)及[Plan§34](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#34-合并成员拖过左右外沿后保持拆分候选)。

2026-11-16十一格正文行高与独立成员宽度：ROW_HEIGHT为22基础格/11可见格，ShellTrackLayout另保留一格外置控制带；heightCapacity只扣内部一格竖缝，verticalGaps按正文边缘固定间距换算包络间距。FREE_BOTTOM_M修正为标题中心偏移＋半高，与真实titleRect一致，不改标题位置/样式。ShellSlot唯一持有widthCells/widthLocked，ShellColumn只持有结构；所有完整/连续布局、ResizeMemberSpan、抓角范围/目标、Stack/Split/Move/恢复和逐窗记忆改用成员宽度。列的最大包络只避让邻列，不再强制每窗内容同宽；删除widthRange整列交集及sourceColumns宽度副本，原逐窗尺寸范围/锁定拒绝仍保持。Debug desktopSchemaVersion升为2，将widthCells从列移入各成员。见[轨道设计§17](MULTI-TRACK-WORKSPACE.md#17-十一格正文行高严格一格竖缝与成员独立宽度)及[Plan§33](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#33-十一格正文高度严格一格竖缝与成员宽度独立)。

2026-11-16侧边拖动单列上限：A中央/B右一/C右二，C拖到B右侧后B居中而非C居中；几何复用及重新求解共同应用stepToward，以原阅读位置选择相邻列，不按被拖窗直接跨列。预览/Apply仍接续当前呈现，当时的实现见[Plan§32](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#32-侧边拖动从原阅读列最多前进一列)。

2026-11-16合并/拆分与预览提交修订：StackTiledMember显式center合并列；ShellTilingLayout共享verticalGaps计算容量/完整布局/连续预览，底栏及附件占用与名义一格间隙合并；stackHeights自动用基础整数格均分并尊重真实固定轴，手动ShellSpanSnap步长不变。separatedColumn从geometrySource或原拓扑识别堆叠成员离开，共同填满原列余窗及新独立列，覆盖Split/Move/新行/Remove及关闭重排，独立列普通跨行仍保留自有高度；源码删除Split单入口的重复分高。源余窗真实尺寸会变化时，Transfer/NewRow/Stack反馈也使用预挂载GHOST，原短body按同一临时视觉合同交接。publish按已Apply且transitionId匹配的DragFeedback标记continuingPreview，shellRowFocusChange不再为已展示预览新建旧focus行标量；既有逐窗目标/速度接续，真正导航仍使用submitRow。交付见[Plan§30](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#30-合并列居中竖向留白与拆分恢复高度)及[§31](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#31-松手发布已呈现候选时不重播整行导航)。

2026-11-16Linux自由缩放修复：只读现场确认外壳/正文几何代际已脱节却结束事务。ModelWindow将本次手动最终草稿明确交给请求，成功Linux目标消费所属请求，同Surface复用同步真实边界；modelContentViewport统一回执原点+宽高到右下角的转换。维持[架构§7真实尺寸交接](SPATIAL-SHELL.md#motion)及现有首帧/尺寸约束，四角/底栏保持。构建、规格源码编译及固定APK仅安装完成，未启动/运行测试，事实与未验项见[排查与交付](../research/device-validation-phase6.md#full自由缩放异常只读排查)。


2026-11-16预览偶发停动修订：原pauseNavigationForPress仅在发现运动后才标记navigationFrozen，静止初按未消费，随后HELD把本次拖动新启动的让位动画冻结，同候选又不重发。现由ShellPressMotion按真实ShellInteraction.Capture实例消费一次初按，空运动同样记录；新捕获即使设备/指针字段相同也重新处理，无需等待空闲帧。已有原导航用scheduler原租约/直接呈现精确停位再沿alpha通道收敛，不依赖会被全局动效偏好覆盖的reduced批次。来源窗口以外的关闭不重置正在进行的按下，候选、迟滞及原写权保持，见[Plan§29](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#29-持续按住错误冻结让位预览)。

2026-11-16侧边居中与控制内部层序：ShellTiledDragTarget将中央叠放收窄为目标宽约20%（半宽最多10cm），近来源侧走Step→StepTiledRow纯阅读预览，ShellNavigation.stepToward在共同reproject中按原focus最近列朝被拖列最多前进一列，不使用selected作为阅读位置，也不按预览累积旋转；原CenterTiledMember命令及调用者已替换，显式center导航保持。远侧沿原Swap；列顺序/尺寸/活动行不因Step变化。ModelContainerPolicy由实际成员/计划与共享alpha派生，ModelFamilyPriority/ModelWindowStack复用同一组内顺序，只将管理成员移到控制后，不改变自由窗相对控制的位置；绘制基态/过渡目标和原命中共同遵守。ModelOcclusionRegistry按family过滤隐藏目标/未完全入场的发送者、禁止成员对区域控制发送效果，立即清除失效来源旧mask/渐隐并以priority revision拒绝旧异步结果。没有全局pin或额外Surface，见[Plan§27](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#27-目标窄区叠放侧边居中与管理控制内部层序)。

2026-11-17外框特效与透明热区删除：按[产品§9](SPATIAL-DESKTOP.md#chrome)，Full窗口网格圈、点阵、最外层边线与高亮，以及原四边透明拖动环均删除。ShellWindowFrame只创建底部DRAG和四个resize角，MOVE四边控制项、edges矩形、FREE_FRAME组件及四边近手距离计算退役；固定窗不再为已删边带预留侧向布局包络。原手动/管理缩放、四角几何和标题/细柄owner保持；Debug命中查询、规格、文档与[外框Plan](../progress/FULL-SPACE-WINDOW-FRAME-PLAN.md)同步，运行待用户复验。


2026-11-16来源行居中：ShellTilingLayout的共同成员映射检测到原成员离开来源行时，不再向旧阅读空位外推/插值；选择距离旧阅读位置最近的未最小化剩余成员，等距优先右侧，并使用其新列弧距作为focus。原中央列仍存活则保持该列，仅余一列时必定正对中央。Move到已有行/相邻新行、Remove和关闭重排共用该计算，预览与提交同源，取消回原计划；纯插入/尺寸调整及显式导航合同保持，见[Plan§26](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#26-移出来源行后的剩余窗口居中)。

2026-11-16单行跨行补齐：§24用户复验仍失败，原接收集合仅含已提交工作区，单行不可能拖出第二行。ShellTiledRowTarget区分Existing和NewRow，ShellTrackHit复用同一有限轨道距离算法，抓取时按原ShellTrackLayout计算最上/最下边界之外的相邻轨道；NewRow没有伪造workspace身份。落点经WorkspaceEdge→Move生成真实workspace并按稳定边界行插入，keepViewport保留原活动行和唯一允许的活动空行，取消不落拓扑；已有行直接Transfer。沿原预挂载GHOST显示实际新行位置并在原0/+1策略下提交，见[Plan§25](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#25-单行拖出相邻新行的缺失路径)。原问题保持运行待复验。

2026-11-16新增成员/跨行修订：菜单Join明确center首个新窗；ShellTilingLayout按共同存活成员身份换算插列/删除后的阅读弧距，连续预览和提交不保留过期数值。ModelUiInput复用同一MotionEventAdapter与Window全局元数据，把已抓取的无界鼠标标题位置送到原managedPointer累计器；同包Stage移动去重，原SDK捕获/松手/取消保持。跨行/非展开行继续用Transfer→Move/keepViewport，预挂载虚线框立即到实际目标且仅在活跃反馈期间置于正文前方；不永久提升管理面板、不唤醒后台整行。见[Plan§24](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#24-新增成员居中与跨行落点修复)，真实操作待用户复验。

2026-11-16管理控制修订：ShellRegionPresentation删除成员/轨道包络输入，以无界0.96m/聚焦1.05m固定名义高度定位共享条与菜单/操作；空态、缩放、偏角和切层不改变其局部位置。区域仅启用时登记优先级，明确聚焦区域才提升；ImmersiveScene移除区域永久末位，聚焦目标切换先同步临时前景组再提升实际目标，绘制/命中/羽化保持公共路径。下文旧记录中的按内容下沿让位、最低可见行定位及区域永久置顶均已被本修订替代，交付见[Plan§23](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#23-管理面板固定锚点与解除永久置顶)。

> 更新：2026-11-16。本文记录当前代码职责、真实边界与已知未闭合项，不是功能完成或设备通过声明。目标分别见[空间桌面产品与交互](SPATIAL-DESKTOP.md)和[Spatial Shell架构](SPATIAL-SHELL.md)；历史任务追溯见[Shell专项](../progress/phases/phase-6-shell.md)，运行事实见[真机分册](../research/device-validation-phase6.md)。当前版本 SDK BOM 为 6.1.9、Android API 36。

## 当前实施状态

2026-11-16换层交接修订：prepareHandoff只对同一Tiled成员集合的活动行切换取消先淡出等待，真实内容、尺寸、版本、模态和捕获仍由原coordinator检查。ShellTrackMember新增起始alpha，FrameScheduler以轨道共同progress同时求位姿和alpha，不再逐帧强制终态1；Scene收集入场/保持/离场成员并在minimize(false)前设置初始位姿/透明度。ShellTrackTransition按稳定行ID对齐实际运动剖面和边缘空行；冷端点构造和scheduler绑定都继承初始透明度。完全透明后才按空闲帧逐项minimize或park，ShellResidency更新保护原因但遵守传入的收尾预算；geometryDirty保留到运动结束再求解。见[Plan§22](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#22-换层同步淡入淡出与延后后台隐藏)，性能尚待用户手测，不据源码量化收益。

2026-11-16当前纵向使用每轨道小偏角：DesktopPreferences.verticalBendDegrees默认10°，菜单WorkspaceSlider提供0°～20°，0°为竖直圆柱。ShellTrackLayout按相对行号乘偏角并从共享边界递推，横向ShellCurvedViewport公式不变；原有限/前向边界及75°呈现判据保持，冷层在未来活动位置验证。ShellRowLanes只投影0/+1真实正文，旧竖向半层渐隐退役；ShellRowHintPresentation沿-1/+2最近边界呈现固定低矮GPU条，无业务身份、Surface、附件或输入，root由公共scheduler写位姿并注册背景family，单Mesh/共享材质随Stage关闭。菜单临时偏好复用Configure/Preview，松手Apply并保存，关闭取消自己持有的草稿；Configure不再为选中侧窗隐式Reveal。见[Plan§20](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#20-纵向小偏角调试与两层展开)。

2026-11-16缩放居中修复：完整尺寸求解与previewSpan均按重算前后的列弧距换算原阅读位置，同序成员尺寸/包络变化后原中央列仍正对参考。ShellLayoutInput保留已提交geometrySource作为阅读依据，reuseGeometry只控制旧槽位是否可复用，缓存失效不再丢失阅读坐标；不因拖角自动选择侧窗。标题移动从原始Stage起点累计dragPoint后反变换，按实际轨道求接收和局部落点，不再从已投影显示位置叠加增量；Transfer/Move/keepViewport沿原真实尺寸链提交。交付和运行边界见[Plan§19](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#19-缩放后的阅读列居中与跨行拖动修复)。

2026-11-16当前起拖/跨行路径：ShellSceneController的dragOrigin仅持有本次视觉快照，抓取即显示源平面框，无候选不创建事务；ShellCurvedViewport.closestTrack按实际轨道剖面的距离选择接收行，ShellTiledDragTarget在该行局部坐标及自身横向焦点中判断Transfer，复用Move/keepViewport和原真实尺寸链。GHOST只预挂载实际展开成员，冷成员不唤醒。整片曲面网格及ShellContainerGrid/ShellSnapSurface/ShellSnapGrid已删除；ShellResizeGridPresentation仅在缩放时显示固定对角平面网格，结束及关闭精确释放。见[Plan§18](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#18-撤销球面并恢复多层轨道)。

2026-11-16当前按[多层轨道设计](MULTI-TRACK-WORKSPACE.md)执行，用户已撤销球面方案。ShellTrackLayout递推各层连接边界、深度和统一行俯仰，ShellCurvedViewport按所属层轨迹提供位置/朝向及逆变换；ShellTilingLayout恢复实际包络占用和按层连续弧距求解，冷行仍在未来活动位置验证。ShellTrackState从最上层上边界向下重建，FrameScheduler插值边界及各层俯仰，保持上下连接边界连续。删除球面投影/专用比例/共同球面原点及相关规格；窗口平面Mesh/Surface/像素输入未改，9米及普通距离补偿保留。下文按日期保留的旧实现和验证记录属于历史，当前职责以本节及文末轨道算法为准，不以历史球面/曲面网格记录作为现行验收条件。

<a id="窗口管理重设计待实施"></a>
### 窗口管理重设计

2026-11-15已按[产品§3](SPATIAL-DESKTOP.md#entry-points)及[专项Plan](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md)实施中央固定容器与模式选择流程。Debug构建、模块边界、受影响规格源码编译和定向UI样式静态检查已通过，最终安装及手测边界见Plan§7；未执行运行测试，不据代码提升DESK/ARCH或聚焦完整体验结论。

|实现位置|当前责任与行为|
|---|---|
|ShellModeControls / ShellWorkbenchSelection|模式首页三个选项；完整集合与增量添加共用有作用域的选择设施；独立列表、数量、预览、应用/取消，完成后清理草稿|
|ShellDesktopController.SwitchMode|显式消费完整集合，同模式处理增删；零选可提交；未选旧成员按原规则转自由，原自由未选不参与；恢复记忆只针对所选成员|
|ShellDesktopSnapshot.without / ShellFocusLayout|零成员无界保留一个活动空工作区，聚焦保留无任务的空区域；不自动改为FREEFORM；保留非空列/任务、唯一归属及尺寸等其它结构合同|
|ShellSceneController.centralReference|复用Stage中央原点、environmentEyeHeight和工作距离，所有模式/预览/参数同源，不采模式点击时的即时头位；移除RELOCATE及快捷键/Debug旁路|
|ShellRegionPresentation / ImmersiveScene / ShellComponents|固定中央root，控制栏及子面板按模式名义高度固定局部位置；独立空提示与控件呈现，空态无业务/抓取碰撞；整组handle、GPU叶及远距/近手/鼠标拖动链删除|
|ShellRegionControls / ShellDesktopControls / ModelWindowList|区域玻璃胶囊为添加/设置/操作三入口，添加复用导航选窗页，真实控制面尺寸同步呈现和命中；多轨四向，穹幕只有预留左右键；窗口标题栏管理菜单已删除，列表不直接启用其它模式，成员拖缩和自由窗原路径保留|

下文保留旧版本建设/交付事实，涉及整体抓手、局部窗口菜单/切模式、管理成员顶部常显标题、点击旋转、即时头位参考或最后成员退自由的段落只适用于其当时版本。当前操作以[指南](../guides/SPATIAL-SHELL.md)和本节为准，历史设备证据不改写。

用户首测零选应用即闪退，既有crash日志确认区域容器与ModelHostRaster重复登记region-bar-1，菜单同类。现移除区域容器无消费者的曝光副本与重复组件租约，实际栅格独占bar/menu/empty的注册及退役，原重复key检查保持；构建/仅安装与原故障待复验分别见[修订记录](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#8-零选应用闪退修订)，不能沿用此前“未运行”忽略已出现的失败。

用户随后指出9m变成纯透视缩小，已按普通窗口既有ModelDistanceScale补齐：DesktopPreferences派生唯一呈现比例和局部眼距，centralReference用于初始/参数更新；Tiled曲率/折叠、网格及候选统一使用局部眼距，成员和区域从同一参考继承scale，聚焦候选不丢scale，成员拖动换算除以参考scale。距离更新使用公共位姿运动，跨参考变化不走固定参考的折叠动画；移出按各窗自由记忆曲线恢复比例，不把区域scale叠进独立窗口。内容像素/整数格及普通窗口曲线系数不变，详见[距离补偿交付](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#10-普通窗口距离补偿关系接入)。

### 既有实现与交付

2026-11-15，Host输出移除FRAME_DROPPED额外刷新，无遮罩且源/密度/方向和目标保持时复用最终绘制根，子树仍真实同步；所有羽化和边缘渐隐继续完整重绑，Main及真实commit所有权不变。新增Trace只用于用户手动操作的分段观察，构建/安装与性能证据分别记录于[渲染分析](../research/full-stage-frame-pipeline.md#2026-11-15-原生界面提交与无遮罩根复用)，不据静态复用认定卡顿解决。

2026-11-10 21点反馈已形成[二轮可用性Plan](../progress/SPATIAL-DESKTOP-USABILITY-PLAN.md)，本轮只读调研与文档修订，未实施运行代码。下文“普通输入焦点不导航、管理成员只保留紧凑标题、所有候选灰色、右侧管理面”等是当前源码事实，不是继续实施的目标；目标现改为确认点击终态后的无界居中、成员菜单/整理/关闭底栏、下方菜单、已有成员真实让位、新成员灰候选、直立姿态和连续缩放释放吸附。不要将下面历史交付段落作为新语义验收依据。

新调查确认`ShellRegionPresentation.visibleManagedMembers`仍把`ModelImeEndpoint.active→LinuxImeView.inputActive`当作整组位姿移动阻塞，后者实际是Guest文本输入enable；该静态语义错配与用户Host/Linux焦点差异吻合，但缺现场拒绝状态，唯一运行根因未证明。首页首击仍待定位；本轮Windows ADB只读证据与未证明项见[分册](../research/device-validation-phase6.md#空间桌面二轮交互反馈与只读取证)。新实现必须同步本映射、调用者及指南，不能只改UI文案或删像素/捕获认证。

三状态桌面及配套的元数据、策略、转换、调度、组件、驻留、Host 会话、区域界面、设置与 Debug 桌面入口已按新职责写入代码；同一 `WindowId` 在自由、无界、聚焦与停放之间保持业务身份，桌面只拥有拓扑，不复制注册表事实。

统一集成、核心架构/算法主审、主机回归、Debug 构建与保留数据安装已完成；按当轮授权取得下表有限真机证据。具体成品、失败/修复、运行步骤与清理边界只在[本轮真机记录](../research/device-validation-phase6.md#spatial-shell三状态桌面集成与首轮调试)维护，不把实现、主机测试或局部运行合并成完整合同通过。

旧五预设、`ShellWorkspace`、`ShellLayout`、`ShellSnap`、`ShellWorkspaceOverlay`及其专属测试已删除，不保留兼容别名。历史阶段文档保留当时版本事实，不作为当前入口说明。

2026-11-15无界交互修订：删除点击居中队列/恢复及其日志，Select对无界只发布编辑选择，不旋转或切换活动工作区；明确Navigate/Center仍复用原行级投影。管理导航文案为左旋转/右旋转/上移/下移。自由/成员共享底部400dp三段标题栏、GPU细柄及原展开时间线，左侧返回/最小化，右侧成员将置顶替换为移出容器；常驻工作台476dp独立胶囊保持。移出按钮沿Remove→原预检计划→Apply与真实首帧事务执行，不改变已有校验。删除ShellDesktopWindowMenu、局部菜单状态/挂载/组件分类、专用模式图标和失效资源。布局的底部/横向包络覆盖完整底栏，列高容量与聚焦包络使用同一事实；成员点击分类仅保留整理选择，捕获及静态规格继续保留。见[专项Plan§11](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#11-无界点击与底部标题栏统一)。

2026-11-15移出落点修订：保留管理模式的局部退出不再走ShellFreeLayout的左上扫描，ShellDetachedLayout用提交后可见成员的真实目标内容/底栏/附件包络求左右角边界；保持源高度及观察者到源窗的阅读半径，恢复各窗自由尺寸/距离曲线，落点一次朝向本次用户位置。原自由窗仅作为占用，零成员复用唯一空容器尺寸；全体退出到FREEFORM仍沿原批量布局。Remove取消自动reveal，并把预览/应用后的目标设为ShellTargetId.Region；Scene将交互焦点目标与键盘输入窗口分开，真实就绪后归还可用成员输入，空态无伪造业务身份。容器前景组同时进入ModelFamilyPriority与ModelWindowStack，使实际显示/命中/遮挡一致；显式自由窗激活撤回，不写持久pin。见[Plan§12](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#12-移出落点与容器焦点修订)，运行仍待手测。

2026-11-15操作面板与常态拖缩修订：删除arranging/overview字段、Arrange/Overview/Center及面板专用步进/解散/重排列命令和Debug入口，DesktopAction仅保留四方向。ShellRegionPage仅拥有Menu/Operations互斥显隐，独立operationsKey/anchor/0.46×0.18m面板只显示四按钮，上移NEXT_CONTEXT、下移PREVIOUS_CONTEXT；旧成员树、状态/预览行及增减助手删除。成员FREE_FRAME/MEMBER_RESIZE在常态共享原几何/捕获/模态/首帧认证，不依赖selected；WindowFrame移除持续边角基线，管理窗与自由窗共用四角发现与抓取反馈，不绘制已撤销边线，鼠标、授权注视或近手接近单角即可显现，拖动缩放草稿/网格/松手事务保持。Tiled候选从模式启用时稳定预挂载，不在抓取中创建宿主。见[Plan§13](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#13-操作面板与常态直接操控)，运行待用户手测。

2026-11-15左右旋转/层内居中/一格间距修订：ShellOperation左右改为NEXT/PREVIOUS_WINDOW，基础索引不改；ShellTilingLayout正式与连续预览共用centeredColumnTop，按真实像素高+footer/附件打包在本层居中，整数跨度只负责容量/记忆。无界独立TILED_GAP_M=SNAP_STEP_M=0.08m，不改变自由/聚焦默认间隔；可见横向包络排除隐藏frame/corner，固定窄窗不再被纯槽宽撑开；中切平面求一格清距，三个观察方向保留不交叠，不各附一份名义留白。SpanTarget读取同一成功计划的实际尺寸/跨度/位姿，GHOST显示真实落点，手中灰替身及固定对角保持；松手沿原事务连续到新布局。见[Plan§14](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#14-左右内容运动层内居中与一格间距)，运行待用户手测。

## 架构决策

Shared Planar WindowContainer 仍是默认，Full Stage 是非默认沉浸工作区；不更换容器声明、SDK 或 Linux 架构。Shell 管理稳定窗口身份、桌面拓扑与呈现，不创建第二个 PRoot/Smithay，不合并 Linux 内容纹理。

已经发出的 Linux 启动可能在 Shared/Full 切换过程中才提交首窗。合成器宿主保留该窗口的最新有效呈现请求，切换结束后在实际生效的空间创建窗口。占位与真实首尺寸、元数据和客体尺寸调整按同一 WindowId 交接。客体关闭、退回父窗内嵌或会话停止时清理尚未呈现的请求。切换前已存在窗口的确认关闭仍沿原生命周期。

|实现|责任与约束|
|---|---|
|SpatialWindowHost / WindowContainerRegistry|业务窗口、内容生命周期、generation、presentationRevision、contentReady 与端点版本；WindowId 不随模式或停放变化，映射迭代保留首次注册顺序|
|WorkspaceController|Shared/Full 模式切换与进程内桌面所有权；显式 Shared/Full 切换仍需销毁确认，三种桌面互转不经过该销毁路径|
|ShellSceneController|Stage 编排：把桌面计划与预览落到窗口目标/尺寸/输入开放，暴露命令结果、预览、转换阶段与驻留；普通输入焦点不导航也不换布局|
|WindowMetadataStore / WindowMetadataKey|按 WindowId 的类型化纯记忆：呈现基准、自由布局、平铺槽位、聚焦任务位置、最小化/置顶意图；revision 整批提交，非法项不部分写入，真实关窗才清除；常驻 Dock/控制锚使用独立 Stage 控制状态|
|ShellDesktop / ShellDesktopSnapshot|唯一拓扑真源：工作区/列/槽位与任务，成员唯一归属，selected/arranging/overview；不持有 Entity、Surface、会话或帧状态，状态未变不发布|
|ShellDesktopController|唯一命令入口 `request(ShellDesktopCommand)`；生成预览、应用/取消、拒绝原因；正常 UI、键鼠与 Debug 均调用它，不直接改状态表|
|ShellTilingLayout / ShellFocusLayout / ShellCurvedViewport / ShellDesktopPlan|纯策略与投影：独立整数跨度、窗口实际包络、按列拆任务、曲面局部映射与舒适域。结构求解后由 `ShellTiledGeometry` 和 `ShellFocusGeometry` 缓存，`ShellProjectedWindows` 覆盖本次投影。|
|ShellTransitionCoordinator|预检→内容准备→单一提交→协调运动→输入开放；等待本次真实尺寸与首帧，提交前再等来源呈现的真实退出（非计时），失败可诊断并只修复真实发生的尺寸变化，迟到帧不能提交旧拓扑|
|ShellFrameScheduler / ShellMotion|Stage 唯一最终位姿写者与帧时钟；Window/Region 目标、DIRECT/RESIZE/ACCESSORY/DESKTOP 租期与 epoch；解析临界阻尼轨道保存当前值与速度，暂停/恢复不跳时|
|ShellComponents|按角色与 kind 解析 NONE/DISCOVERY/VISUAL_ONLY/INTERACTIVE，驱动既有绘制、命中、遮挡与资源绑定；登记即应用初始结果（含 NONE），租约按登记实例身份退役，重复 key 明确拒绝|
|ShellResidency|VISIBLE/WARM/PARKED 与保护原因（捕获、模态/IME、Guest 拖放、内容准备、运动、截图、播放媒体）；普通 warm 至多 2 个，冷窗不参与帧扫描|
|HostContentSessions|文件管理 ViewModelStore、媒体控制器/快照/Surface 交接、可保存 UI 状态；不持有 Activity/View/Compose 树，真实关窗才释放会话|
|ShellAccessories / ShellAccessoryMotion|工具归属、完整相对位姿与跟随/分离/固定策略；管理成员使用跟随/Flex 前必须先分离，不与桌面布局同时驱动一窗|
|TranslationSessions|翻译 ViewModelStore 与端点所有权；会话转移只更换 Owner，forgetEndpoint 只清端点|
|ImmersiveScene / ShellRegionPresentation|区域拥有独立语义 id、目标、root/控制锚/把手与面，先于窗口接收区域事件；停放只退役本次呈现，业务注册与会话保留|
|ShellInteraction|正文、滚动、Window Frame 与 Region Frame 的单一输入捕获及配对释放；真实空间接触、鼠标与触控板保持各自协议|
|ModelWindow / ModelResizeMotion|既有 GPU target/ticket/revision、真实首帧、预览与最终尺寸事务；唯一最终位姿出口为 `applyPresentedPose`，成熟提交与栅栏协议不重做|
|ModelHitPlanes / ModelOcclusionRegistry / ModelWindowStack / ModelWindowLayers|真实碰撞精确裁剪、GPU 羽化、置顶与近距离例外；所有实际显示叶共享层序|
|ModelHostRaster / ModelWindowToolbar|Host 主线程硬件录制与真实 commit；自由窗口保留三段底部操作条与永久拖动 owner，管理成员只有紧凑标题、不显示局部整理/关闭动作（成员操作由工作台与区域控制面承担）；按钮叶与拖动叶分离|
|ModelWindowList / ShellDesktopControls|常驻窗口索引、桌面入口、模式选择与预览、工作区/列/成员或任务/成员索引、窗口整理菜单；列表来自注册表并复用原业务入口，不另造应用中心|

窗口整理菜单以 340dp 明确测量内容宽度，使用所属窗口实际 contentGeometry 的每像素米制和原 LocalDensity，不把默认宽画布强制压成固定米宽；背景复用 workspacePanelBackground，保留 PicoTheme 文字角色及原按钮。关闭/外部取消仍沿同一 ModelPanelEntry 生命周期。

## 三状态桌面：当前实现

自由多窗不持有管理拓扑；新开业务窗口默认自由。无界桌面使用 `ShellDesktopRow → ShellColumn → ShellSlot` 的稳定 id，工作区与显示序号分离；每个窗口最多属于一处，`membership` 由当前拓扑一次重建，不从帧循环或冷窗扫描推导。聚焦桌面使用 `ShellTask → ShellTaskMember`；任务关闭与成员关闭分开，空任务收敛，最后一个成员离开后回自由。

无界策略以应用真实 min/max、固定能力与每窗 pixelsPerMeter 求整数跨度：列内共同宽度、成员整数高度、显式编辑的高度保持、余数按原顺序分配，放不下时给出新列/其它工作区或明确拒绝。自由策略在参考面安全域内按阅读顺序做有界、无交叠展开；空间不足返回可观察的拒绝/受限结果并保留窗口，不把所有窗堆到同一点。

聚焦策略使用连续尺寸与稳定分区，不继承整数格；多轨每列一个窗口，超宽横带按列边界形成多个任务；显式 `CreateTask` 容量不足时拒绝并给可调整预览。TILED↔FOCUS 优先恢复仍有效的记忆，否则按确定顺序生成对方拓扑；单列本身无法放入时明确报告具体成员，不静默缩小或遗漏。

普通输入焦点只改焦点与层序，不触发导航或重排。导航仅在明确命令、区域控制或导航带滚动时执行；已完整处于舒适域时不移动，超大正文无法完整纳入舒适域时仍可明确居中，不因此隐藏或拒绝真实正文。首次从自由窗转换时采样当前追踪参考并居中主要窗口，预览和确认共用该采样；已有桌面加入成员不重置参考。区域抓拖复用原生朝向规则并同时携带成员与参考的完整刚体变换，不缩放网格尺寸，释放保留同一参考。

### 冷几何与当前工作区完整投影

无界结构求解一次就落地为`ShellTiledGeometry`：每行保存成员顺序、槽位矩形和窗口→位置表；聚焦的`ShellFocusGeometry`保存真实尺寸与包络冷条目。计划通过`ShellProjectedWindows`覆盖层叠加活动行及纵向邻域的全部非用户最小化正文，远处工作区继续保持不持有呈现资源的冷条目；总览、驻留和受影响集合读取同一覆盖层，不复制全量后台窗口表。

导航、居中、重定位、设置重投影与无尺寸失效的恢复在源拓扑、已应用拓扑和几何有效时复用`reproject`。槽位减去所在行的Double原点后再转换Stage浮点；不再按32°/55°域过滤正文，也不创建无界EDGE或带回卡。参考重定位只变换现有布局，不附带最小导航偏移，避免抓拖释放后窗口重新滚动。

曲面使用保留逻辑x/y间隔、前向深度渐近有界的开放曲面；零曲率退化为平面，远列不绕回或静默丢失。阅读朝向仍对固定阅读参考，舒适角只影响明确导航。完整标题、附件与厚度包络仍执行OBB相交判定，先按保守横向包围范围排序扫描并剔除远邻，避免所有活动窗口无条件两两做精确碰撞。真实相交返回包含成员ID的明确拒绝，不能以去掉成员冒充成功。后台聚焦任务保持冷条目，不读其事实。

成员约束或实际面板包络变化经`geometryChanged`置脏，仅在无进行中转换、预览、抓取与捕获且成员不忙时重新求解；普通选择与焦点只发布状态。当前工作区全部展开会保留其全部正文资源，后台回收与用户最小化不变；几何和资源改变尚无本轮设备性能证据。

当前入口只使用三状态桌面与显式整理；普通自由拖动掠过区域不会加入，成员移出必须经过明确命令与预览。

## 输入与动画

空间事件使用SDK detectSpatialPointerEvent及实际Stage collider；窗口控制只接受DirectPinch/GazePinch/RayBasedPinch或鼠标Pointer，不以Poke/Unknown的pressed作为抓握。近手DirectPinch从确认按压即启动原操作，消费所属指针的实际view-local position3D增量，沿原ModelWindow/区域操控和唯一调度器呈现，不额外套远距射线深度重建；Final pass负责Up/Cancel。SDK拖动识别器仅驱动远距pinch/鼠标，其回调不重复驱动或结束近手操作。四边/四角仍从当前显示值接管，缩放松手只提交一次；鼠标原显示帧采样、增益、惯性和15m边界保持。

Host 正文、顶栏和工具面板共用 ModelUiInput。空间输入统一由无目标谓词的公开 detectSpatialPointerEvent 返回 SpatialPointerInfo，按 targetedEntity、view-local position3D 和 pressed 建立捕获；不使用 getRuntimeDragData、视觉光标或二次射线猜首次 pinch。首个已按住样本建立 Down，同一 pointer 后续为 Move；Up 即使目标/坐标缺失或 pressed 迟到也释放，Final pass 补齐丢失终态，Cancel 不转换为点击。鼠标 hover、滚轮及触控板保留独立原生元数据桥和精确碰撞查询，所有权由 ShellInteraction 决定。

Hover、视觉注视点与选中轮廓不激活窗口，不注入正文点击，不改变布局。捕获固定 owner/window/pointer，刷新必须完全匹配；同一物理操作只有一个 owner。显式新输入源选择先终止旧操作，悬停不抢占；SDK Cancel、暂停、失焦、移除和模式切换统一清理。30 秒无所属输入的租期是丢失终态的安全回收，不是手部跟踪失效检测时延。真实空间接触转换成所属 ComposeView 的局部 2D MotionEvent，不将屏幕偏移或 PICO 空间元数据再次套用到本地坐标。

眼动仅在 Full 前台、系统眼手模式、运行时权限允许且 provider 可用时订阅真实样本；250ms 未收到新样本便移除视觉点。设置→功能→空间交互提供“注视光标”持久化开关，只控制视觉，不改变点击目标。ShellGazeMotion 以固定 64 槽、240ms 滑窗和至少 160ms 停留评估角度 RMS/前后半窗中心漂移，稳定后以临界阻尼和 0.2° 死区跟随；黑点、白描边、小光晕使用 20mm 无碰撞平面。外壳线基准在正文外 50mm，四角以同一基准绘制连续圆角；局部最长 18cm 线段与两排稀疏点阵共用一个 64px 平面和羽化，不使用 3D 光源。点阵格距与相位固定在窗口局部坐标；有界显示贴片只按整数格距切换被激活的格点，首尾限位仍保持相位，同格内不更新位置，不增加逐点实体、GPU 目标或逐帧网格上传。参数与物理眼手观感仍待集中头显验收。

边线渐变与点阵列强度按实际显示的起止范围计算，不能在扩大贴片上渐变后裁出接近全亮的中段；发现态不再乘额外0.68，原描边Bloom与点阵halo基准保留。确认态使用更宽、更亮的描边和缓存halo，并提高点芯亮度、扩大激活邻域；不改变格距、相位或实际命中。渐变Shader仅在显示范围改变时重建，不新增Surface、离屏层或逐点Entity。物理可读性与亮度尚待用户确认。

桌面运动由 ShellFrameScheduler 按 Stage 帧时钟采样：同一目标不重启，重定向先采样当前值与速度再改目标，暂停冻结呈现时刻，恢复不吞入停顿时长；平移、尺度与 alpha 共用解析采样，旋转用最短弧并保持切向速度连续。减少动态效果直接到目标但保留内容准备与真实首帧。业务动画、原生手势滤波、环境渐变和 GPU commit 各自协议不变，只由桌面出口合成一次 alpha。

需要角色交接的转换在目标真实内容准备完成后，先以同一帧时钟收起来源呈现，再联合提交拓扑与元数据、完成隐藏位姿运动、展开目标并开放输入；不以定时器假定首帧，也不让旧角色和新角色在不同位置同时接收输入。减少动态效果省略中间运动，不省略内容与版本校验。

交接闸门读取调度后的实际呈现alpha而不是计时：`prepareHandoff` 用 DESKTOP 轨道把受影响机身淡到 0，只有全部 `desktopAlpha` 降到 0.001 以下才继续提交；减少动态效果或本次没有拓扑与参考变化时直接通过，等待期间保持 COMMITTING 且不设超时或重试。取消预览只清预览并用 `restoreTargets` 把已提交计划的位姿与 alpha 交回调度器，源拓扑从未改变，因为提交只发生在闸门通过之后；modal、依赖面板或 Guest 拖放在转换中出现时同一帧取消预览并中断本次计划。该门控不是GPU像素或光学验收证据。

失败与迟到帧按来源恢复：失败保留源拓扑和源 `freeLayout`（成员首次进入时观测的内存尺寸），只对真实提交尺寸发生变化的成员 repair。放弃的本次交接把它自己渐隐的窗口集合作为唯一来源事实：无尺寸变化时按真实状态交还 alpha 1，自由来源从当前位姿续接，仍属管理桌面的成员回到已提交目标，已最小化、先前隐藏、正在关闭或准备期新建的窗口不弹出；有变化时以 `allowResize=false` 按真实提交尺寸重解，并把本次渐隐且仍存活、确实可见的窗口并入受影响集合，避免几何未变却停在 alpha 0；平铺拆开不兼容列、聚焦拆开任务，仍无解才把受影响成员移出为自由并写入最小化意图，无关自由窗不动、不做补偿或假回滚。失败后到达的旧 Surface 首帧只更新真实尺寸事实，不复活已失效计划。

## 工具附件

FullTranslationPanel只声明业务正文、尺寸和分离动作，不再拥有面板内缩放线标或pointerInput。ModelPanelResize连接现有ShellWindowFrame：附件只创建右上/右下两个实际外角，沿同一绘制、碰撞、hover及Stage捕获路径；ModelHit以所属面板区分同一源窗的角标，不能让附件捕获点亮/结束源窗相同方向的角标。缩放用ModelGesturePlane固定按下平面、ModelResizeMotion复用灰色GPU预览和真实帧恢复；从实际挂载变换求左侧铰链，宽度右移半差、高度中心不移并按拖动竖向位移的两倍对称变化。拖动不更新Compose尺寸、不卸载正文、编辑器或滚动状态，UP只提交一次model.resize，按目标实际像素帧恢复；关闭/退役/Stage销毁精确释放外角、预览及捕获。翻译展开挂载不依赖focused，曝光走REQUIRED_PANEL而非OPTIONAL_TOOL的selected分支；未使用的源窗只观察existingModel，不因保持全窗挂载而预建全部会话。320×600dp/20°折角及accessorySeed的root scale/pixelsPerMeter分离保持。

附属翻译松手后按精确目标像素和所属raster的contentFrameCommitted确认真实GPU帧，不把panelVisible/交互曝光当作帧提交条件；最终尺寸提交显式请求绘制，8秒失败期限保持，失败只记录一次尺寸/帧状态摘要。released只阻挡仍忙的已松手事务，恢复IDLE/FAILED后沿canBegin允许重新缩放，不能永久丢失外角。Full Host编辑上下文保留当前活动Stage/所属焦点内的编辑租约，真实指针点击可重新绑定已经丢失的本地会话；虚拟键盘/物理键仍进入同一HostTextInput，切换源/暂停及销毁沿原释放路径，不依赖代理Window取得原生焦点才承接实际点击。

空白展开同样需要Android编辑器及GPU栅格实际首帧；附属翻译的空间进入动画从所属真实内容帧就绪开始计时，不能让冷布局/首次输出耗掉动画时间。TranslationSpeech只在用户首次朗读时初始化AudioManager/AudioAttributes/AudioFocusRequest，仅释放实际申请成功的焦点，空白面板初始stop不再触发音频系统调用；没有Trace证明唯一卡顿根因或已完全消除。

翻译沿用既有会话和 ViewModelStore，通过实际测量尺寸及完整位姿种子在首次显示前完成移交；不复制正文，不以默认尺寸伪装连续分离。Full 为每个源窗复用一个 TranslationWindow 委托，窗内面板与原翻译窗共用这套按键、返回、划词读取和分离命令，不另写第二套面板逻辑；分离工具接管同一 TranslationSessions 会话，只把 Owner 换到工具 WindowId，不复制正文。侧边工具栏的翻译按钮走 toggleTranslation，沿原窗口显示与焦点交接打开面板。ImmersiveWorkspace 的 Window.Callback 在 dispatchKeyEvent 先把“打开／关闭翻译”“划词翻译”等按键交给 scene.translationKey，命中后由同一 translationShortcutPresses 归属按下与抬起，未命中才回落到原分派和编辑器。Full截图端点同时提供该TranslationWindow的capture回调，截图翻译/识字使用同一窗口抓帧与框选，详见[Full截图Plan](../progress/FULL-SCREENSHOT-PLAN.md)。

|策略|实际行为|
|---|---|
|Fixed|重新附着到存活源窗，使用原 ModelPanel|
|Flex|独立 Host 窗口，保持相对源窗的位姿；直接拖动重设相对位姿，源窗收纳或不可交互时派生隐藏|
|Detached|保持世界位姿、独立操作，保留可回附归属|
|Anchored|固定在当前 Stage 坐标；不是持久房间锚点|

会话记录在 TranslationSessions 的 WindowId→Owner 表中，打开端点只是其中当前窗口。Stage Activity 重建、窗口退役和 scene.close 只调用 forgetEndpoint：端点置空，ViewModelStore、草稿、图片和结果保留；真正关闭容器（用户关闭或 host 关闭回调）才按 WindowId 结束会话并清 store。源窗关闭时 host 的容器关闭回调结束源会话并 remove 附件绑定，已分离工具的会话按自身 WindowId 继续；绑定被移除后工具保留当前呈现位姿成为无主窗口，FLEX 与 FIXED（回附）因无存活 owner 被拒绝，DETACHED/ANCHORED 仍可设置。回附在转移前检查源 WindowId 的现有会话：可见、正文非空、有图片或结果即拒绝，只有空会话才清理后转移。模态对话框及 popup 仍遵守原父窗约束。

跟随位姿由附件协调器独占，不同时交给桌面布局与自身轨道；正在跟随的管理成员必须先切换为 Detached 才能改变桌面关系。源窗关闭不杀死已分离工具；解除归属并保留显示/业务状态，禁用不可执行的回附与跟随。源窗派生隐藏与工具独立最小化分别记录。

## 热路径与正确性边界

ModelHitPlanes 使用主线完整快照：成员实例、可见几何、优先级、0.5mm量化观察点及1e-5米平面基底共同决定精确差集更新；不再保留旧 family 显式失效或 geometryRevision 兼容接口。部分可命中区域以共享凸三棱柱的独立碰撞实例承接，仅调整实例正缩放/旋转/平移，不逐帧上传 Mesh。实际碰撞叶只归一到同一个注册主体；注册、隐藏、退役与重建仍准确释放，视觉边线移动不更改命中热区。

主线5bcb0fe的窗口预备、密集卡片夹具、公共滚轮缓动、三段标题条、置顶/近距例外、常驻透视与场景渐变已迁入。ModelWindowLayers 统一正文、工具栏、附件及 Shell 视觉叶，旧 hostSortBias 与独立排序器已移除；真实位姿和输入仍由原窗口负责。Host 内容/效果分离，单位共享 Mesh 承接实际显示；共享 Compose 节点的记录、提交及退役均在 Main Handler，缓存 main executor，保留真实 commit 与 target/revision/ticket。独立控制叶不共享 Compose 节点，仍使用串行离屏 GPU 队列，DstOut 始终隔离；隐藏边框按需创建 GPU 目标，画笔与光晕着色器不在逐帧绘制时重建。

宿主业务会话与呈现分离：文件管理器 ViewModelStore、媒体源/控制器/快照、翻译输入及对照窗口的类别/选择/滚动/播放状态归 HostContentSessions，控制器使用 Application context。UiMemory 使用平台父保存策略，保存 effect 在子内容之后声明以遵守反向销毁顺序，活动 registry 只持弱引用，不保留 Activity/View/Compose 树。媒体复用公开 `attachSurface(surface,onDetached)` 交接；Shared 命令走原 Activity 端点，Full 命令直接路由已有业务会话，Close 才关闭业务身份；暂停媒体允许呈现退役，播放媒体保持暖驻留且不静默暂停。Stage 只恢复目标驻留集，以新实例/epoch 等待真实首帧，旧回调不点亮新端点。

### 内容就绪与 Stage 端点

转换与组件门控只认本次呈现的真实像素：Host 内容继续要求 `hostConfirmedRevision` 等于当前 `geometry.revision` 且逻辑尺寸一致；Linux 内容要求本实例已收到真实当前帧、`attachedTarget===activeTarget`、没有 pendingTarget，且该帧的实际像素尺寸与当前内容尺寸一致，同尺寸 resize 不推进逻辑 geometry revision、native 就绪不绑定逻辑修订号；上游 Surface handle、实例及 presentation revision/generation 检查仍保留。注册表 `contentReady` 与该实例判定必须同时成立，Provider accepted、计时和上一实例的帧都不算。`prepareDesktopSize` 只推进逻辑 geometry 与既有 resize 票据，`contentGeometry` 和 Host 光栅保持已提交帧，转换按真实边界比较。

Wayland的configure尺寸是建议值，客户端首个应用该serial的提交可合法取整。`ResizeFeedback`将这个首个响应与后续自主尺寸变化分开：真实客体geometry照常更新，首个响应不反向重建宿主Surface或覆盖桌面目标；旧serial仍被隔离，后续同serial自主变更仍走普通尺寸路径。正文就绪继续要求目标Surface的真实提交，不把GPU已经画过旧内容、收到ACK或合法取整本身当作新目标帧认证。

正文就绪与 handle 就绪分开：正文只要求自己的真实内容与转换交接条件，不依赖标题输入开关；标题生产者以已提交 GPU 帧、绑定和 panel 可见认证，不把其父永久 drag owner 的 effective enabled 反向作为像素就绪前提。标题和缩放角复用原配对捕获。ShellComponents只让主窗自身的标题和四角在附加模态窗口打开时继续响应。管理成员的候选只允许可见且可交互的手势主窗带着附加模态窗口提交，独立从属窗口及其它受影响模态窗口继续按原事务保护。Full模态BODY由ShellComponents给FOCUS_ONLY，原正文命中租约继续按真实geometry/遮挡裁剪；ModelUiInput只选中所属family并沿原捕获吃完整手势，被更深模态阻挡的父附件也走同一选中路径。Guest截图源窗复用CONTENT_LINUX捕获但不发送Guest事件，不增加第二个输入面或正文驱动，见[Plan](../progress/FULL-MODAL-OWNER-FOCUS-PLAN.md)。

永久DRAG父实体在VISUAL_ONLY时保留显示，输入由真实hit lease退役，不因碰撞关停使TITLE子图黑缺。`frameReady`只认证最后已提交外部几何且没有进行中的交接/resize，允许失败正文替换后的自由移动/窗口动作；BODY仍要求自己的真实像素，modal保持最高优先级。ModelControlVisual只在HardwareRenderer真实commit回调后置prepared，丢帧交给原Stage下一次绘制，失效Surface明确记录失败，不伪造就绪或启动后台重试循环。

ModelResizeMotion超时保留FAILED并恢复已提交画面的透明度，不用frame回执假装完成；ModelWindow分别保存实际附着目标与已提交显示目标。新明确resize/prepare可退役旧失败候选，重新取得真实端点；同尺寸但失败的端点也必须重新准备，立即发布本次准备阶段。旧候选的迟到回调继续由既有handle/实例/代际校验隔离，不自动反向配置Guest尺寸。

鼠标出边余量与标题通道使用两个同窗薄平面，在真实命中面之后1毫米。原遮挡差集可以裁剪它们，它们不会从其它表面扣除命中。命中通道由现有鼠标样本保持所属标题接近。两处复用正文就绪及可见性，旁路应用事件、布局占用和渲染。

ModelWindowLayers按同窗真实叶中心间距分配子层偏置，父正文、灰色尺寸预览及底栏绘制在业务附件下方。窗口组间隔包含最大子层跨度，并供既有置顶过渡及环境排序参考消费。附件挂载变换若在Stage tick后更新，则在挂载路径同步同一批几何的绘制排序与命中。

整窗遮挡半透明与命中独立：ModelWindow.hitMask只对管理呈现desktopAlpha和边缘渐隐做原矩形裁剪，occlusion.alpha不再导致整窗EMPTY。原命中平面按优先级和实际投影扣除前窗覆盖，露出区域保留正文/标题/附件/角标输入，不经点击后改派或新增输入层恢复聚焦；遮挡视觉覆盖率、50%alpha及羽化保持。

截图主面以replacesBodyInput声明当前本体编辑职责；源窗原正文命中在同owner内解析到已提交且可见的编辑栅格，主编辑面不另注册碰撞租约。操作栏仍为局部附件，保存等更深模态仍由原blocked策略转为仅选中。取消/退役立即撤去输入替代，源正文栅格及Surface所有权不变，不把编辑帧当作原应用首帧，见[修订Plan](../progress/FULL-MODAL-OWNER-FOCUS-PLAN.md#截图画框后操作栏出现时的本体选中)。

正文曝光从NONE恢复为可见时，ModelWindow按既有contentAlpha与真实帧事实同步恢复plane并更新预览，不等待Guest新damage或resize去偶然点亮。内容就绪认证与实际实体显隐是两个条件；重新登记绘制租约不能替代恢复显示父实体，也不能因恢复显隐伪造新内容帧。暂隐继续复用原Surface，真正停放仍负责资源退役；本轮仅静态交付，见[显隐修订](../research/device-validation-phase6.md#无界与聚焦正文显隐恢复缺陷)。

Stage 端点按 ID 重建而不重启业务：冷窗经 `recreateImmersiveEndpoint` 调用 presenter 的 `open`/`openTaggedContainer`，尺寸取 `linuxSizing` 或 bundle 记录；Host 附件按当前密度把最大尺寸截到 2048dp，真实最小值超过上限时报告不可呈现而不伪造缩放，失败以 `PRESENTATION_UNAVAILABLE` 拒绝且不自动重试。统一 tick 必须 active、真实 content 已 attach 且自身仍是当前 presenter，避免未接管的 Stage 执行冷恢复。除真实播放媒体保护外，冷启动不预实例化管理成员、用户最小化窗和冷 FLEX 跟随者；目标按新 Stage 实际参考准备，FLEX 等源窗真实可见后恢复。

停放退役本次呈现（输入、附着、Surface、hit/occlusion/draw/GPU 与呈现 map），不触发 registry.onClosed、nativeCloseWindow 或关闭 Guest；注册表业务记录、桌面归属、元数据与会话保留。Scene 的窗口列表、任务与总览读取注册表与桌面，因此 parked 窗不会消失。`CompositorHost.onWindowFrameSubmitted` 仍先在 Main 队列校验 surfaceHandle，再由 Host 核对 presentationRevision；附着目标与首帧回调使用业务记录当前 generation，`LinuxSurfaceSink.hasActiveGuestDrag` 供驻留保护查询真实 Guest 拖放。

桌面与呈现不逐帧复制全量快照：只在逻辑发布时改变桌面状态，调度器复用轨道与observer快照，驻留增量维护，后台冷索引不进入帧、命中或挂载遍历。分配失败报告`PRESENTATION_UNAVAILABLE`，不无限重试或改CPU路径。旧10,000冷槽位证明只属于当时的局部投影合同，不能用于当前工作区全展开的性能结论；本轮无新设备性能样本。

`ss.*` Trace 标签只有阶段名，不含输入正文、头眼位姿或文件内容。常规呈现不使用 PixelCopy；用户显式窗口截图及Debug截图只复制已经提交的 GPU 输出，用于界面取证，不代表头显完整光学合成。

## Debug 合同

`model_workspace_desktop` 只接受类型化、白名单动作与显式解析的稳定 ID；`state.desktop.desktopSchemaVersion` 为 3，每个多轨列直接记录单窗身份和跨度，子对象列出 mode/revision、工作区/列/任务、成员唯一归属、整数跨度与实际尺寸、组件 role/exposure、转换阶段与失败、驻留保护原因、呈现实例就绪与真实租约计数。`accepted` 只表示命令已排队，临时驱动必须按 request_id 等待真实结果并等转换结束。

`model_workspace_host_capture`、`model_workspace_spatial_input`、`model_workspace_frame_hits` 保留实际 GPU 取证与射线分派，只随新 role/parked 状态适配。不记录逐帧 JSONL、输入正文、文件内容或本机路径。

## 可用性重构实现与未验边界

常驻工作台现复用普通ModelWindow、Host栅格、外壳和尺寸提交，不再单独固定画布；三个页面各有有界Lazy视口，跨页多选由ShellWorkbenchSelection持有，真实关闭才移除。全局SwitchMode、CreateTask和MergeTask分离；FOCUS内多选可明确创建一个任务或合入指定任务。容量不足时由ShellFocusLayout提出受应用约束与阅读下限限制的真实像素方案，不拆散所选成员，不缩正文贴图；预览保留原自由尺寸记忆。

ShellFrozenFrames独占冻结事务、低清LRU及短期全尺寸过渡租约；Host从原GraphicsLayer经HardwareBufferRenderer/fence和硬件Bitmap复制到独立SurfaceRenderTexture，Guest从已认证FBO在原渲染线程GPU降采样并等待非阻塞fence。没有CPU读回、磁盘图片或实时正文材质重绑；原L1导入不变。384px低清、2个输出buffer、32MiB冷缓存/96MiB合计预约有界，预约不冒充实际vendor分配。frame-commit与GPU完成/消费栅栏分开；失败拒绝交接，旧拓扑不提交。

ShellFocusRack提供固定参考左侧纵架，最多挂载3张任务卡，可翻页或滚动；卡片按组显示冻结成员。全尺寸独立冻结帧沿ShellFrameScheduler缩小到实际成员槽，再由低清图接替；恢复先准备真实目标正文，沿槽展开后启用输入。中途重定向复用原轨道保留值/速度，关闭、替换和Stage退役释放所属资源。管理成员保留紧凑可抓标题和整理尺寸操作，整体抓手按实际曲面包络放在底部；无界整理态有真实共享宽高分隔，松手只提交一次，取消不写尺寸。

区域共享抓手以中央成员阅读方向计算包络，单成员法向一致；真实抓取时通过统一调度租约携带整组位置与旋转，使用当前追踪采样，释放提交同一刚体变换后的工作参考。共享胶囊视觉为18cm×2.2cm，原30cm×6cm碰撞容错保留，视觉与命中分离。候选保留固定参考、无输入的GRID与灰色目标面GHOST，点阵使用缓存AGSL；GHOST最长边1536、GRID1024、聚焦RACK512，不再有无界EDGE卡，灰色面不是背景采集模糊。

控制叶不统一拉大：横边512×128、纵边128×512、胶囊256×64、角标128×128，注视点仍64×64，沿同一64单位画笔坐标采样并按实际纹理尺寸应用遮罩。边线用开放中心线和单峰包络，清晰芯最后绘制；点阵相位/格距固定，发现态保留既有亮度/halo，抓握再增亮扩域。胶囊使用独立清晰填充，不套角标宽描边。资源队列、Scene共享Mesh、有限备用目标与关闭顺序保持；更高采样不冒充实测性能收益。

窗口抓取要求真实pinch，Poke/Unknown不进入控制捕获，正文触碰不变；近手确认后立即启动并由同一指针推进，不依赖继续注视或移动阈值。Frame/区域/分隔保留局部8cm命中厚度，正文仍为原薄平面，不跨主体改派。边线/点阵按实际显示范围两端渐隐，恢复原发现态亮度，抓握在其上增强；格距/相位固定，画笔和Shader缓存。最新代码只静态交付，触发成功率、亮度、光学及性能未运行验证，见[本轮修订](../research/device-validation-phase6.md#边缘渐隐亮度基准与pinch触发修订)。

### 2026-11-09 整理菜单、成员手柄与光标入口修订

窗口整理菜单在预览应用被接受后立即关闭；窗口从自由变为管理成员时也关闭，避免旧菜单继续锚定并遮挡工作台。`WINDOW_ACTIONS` 面板不再作为 occlusion caster，只保留 receiver，因此菜单不会把后面的工作台压到 0.5 alpha 或生成羽化遮罩；菜单底部“取消”为主操作，“关闭窗口”为次要操作。

外壳按角色取稳定附件几何：自由与管理成员保持 164/224/88dp，管理成员左右段只保留透明动作层，可见标题仍为 224dp 胶囊；常驻工作台标题 Host 绘制全宽胶囊，外壳 handle 只在 hover/grab 叠加高亮，圆角与主窗口复用。`ShellFrameLayout.titleRect`、chrome 附件尺寸和位置共用同一组稳定度量，可见条与拖动命中范围一致；不再在自由/管理角色间改变附件宽度。

`WINDOW_HANDLE` 就绪改为 `frameReady && dragHandlePrepared`，不再要求正文像素 `ready`；`ShellComponents` 对 `WINDOW_HANDLE` 直接使用 `handleReady`。正文 resize 未完成时 handle 仍可抓取，正文自身仍保持独立像素认证。

尺寸事务允许 2px 的合法 configure 取整；应用真实提交的尺寸与目标差异更大时，协调器立即以 `INVALID_CONSTRAINTS/content_size_mismatch` 失败并进入 repair，不再空等 8 秒淡出。repair 在重解前调用 `adoptCommittedGeometry`，把窗口逻辑几何、sizing 与真实 committed 内容对齐，避免“目标 2125×1119、内容 2151×1210”导致 handle 永久不可用。

初次 Stage 切换在首页纹理真实可见后允许内容输入，不再仅因 `switching` 丢弃首页点击；工作台底部新增“注视光标”开关，与设置→功能→空间交互共享同一持久化值。

验证：窗口 host 全量 JVM 测试、Debug assemble、模块边界通过；APK 96069038 字节，SHA-256 `6032d6bdc2e19247e83353e18e346ff9db0aeacc6934942a6932a217545a407f`，已保留数据不启动安装。运行、光学和实体 pinch 仍待用户手测，不把本轮构建或旧日志当作故障已解决。

### 2026-11-10 工作台输入、稳定外壳与桌面尺寸准备修订

工作台页签和底栏、首页最近应用此前整体无响应，根因不是命中丢失，而是 `ModelHostedSurface.blocked` 从普通 getter 读取 `contentInteractive`；Host 正文栅格的首帧可见性不是 Compose 状态，首次组合时 `blocked=true` 后不会失效，`pointerInput` 永久消费全部触点。现由 `ModelWindow.hostBodyVisible` 和 `ImmersiveScene.managementBodyVisible` 作为可观察状态，在窗口 tick/首帧提交后刷新；`acceptsContentInput` 在首页纹理真实可见后即允许内容输入，不再等整个 Stage 切换结束。工作台页签/底栏和首页最近应用共用该修复，聚焦桌面同样生效。

SDK 附件尺寸只在创建时生效。此前自由→管理把 chrome 从 164/224/88dp 改为 68/224/68dp，标题附件仍保持旧 224dp 栅格并被拉伸，左右按钮也按新宽度布局，形成不均匀竖条和错位。现自由与管理成员统一使用 164/224/88dp 稳定几何；管理角色只改变背景与动作，左右段透明，中间 224dp 标题使用单一实底加共享玻璃，避免应用内容透出形成色段。常驻工作台标题 Host 绘制全宽胶囊；`WINDOW_HANDLE` 在常驻角色只在 hover/grab 显示高亮，不再随 `chromeProgress` 淡出或叠加静止小胶囊，方条和左右两块半透明凸起由同一胶囊替代。

窗口整理菜单改为纯局部动作面：不再显示 `DesktopStatus`、预览计数或第二组应用/取消；动作产生预览后菜单关闭，由常驻工作台显示唯一预览与提交面。整理按钮改为开关，菜单不再因同一次外部按下被 dismiss 后又重开；自由与管理成员共用该菜单，聚焦任务编辑也走同一入口。

桌面尺寸准备改用 `ModelResizeMotion.beginDesktop`：`PREVIEW/WAITING_FRAME` 期间保持 alpha 1，不再先淡出到 0 并关闭正文平面。此前终端在 prepare 阶段失去 frame callback，8 秒超时后才因 repair 恢复；现在旧 committed 内容持续可见，真实目标帧到达后直接切到 IDLE。超时仍保留最后真实呈现并进入 FAILED，新调整是新事务。

注视光标不再追窗口均值，稳定后以最新样本为目标，保留临界阻尼平滑；视觉高亮仍按真实 gaze 命中，不改变点击目标。该调整只缩小固定注视时的光标滞后，实体眼动观感仍待真机确认。

验证：窗口 host 全量 JVM 测试、Debug assemble、模块边界通过；APK 96071826 字节，SHA-256 `67672d364e14d2416910904421f60fc0af95379a3fab7b5d1a14e72d678500c9`，已保留数据不启动安装。设备侧通过 Debug spatial/host 注入验证工作台页签切换、首页最近应用打开、整理菜单打开/再次点击关闭、管理标题为均匀 224dp 胶囊、工作台标题为 952×96 全宽胶囊；foot Linux 窗口加入无界和切到聚焦均完成真实尺寸 1566×951 提交，转换 IDLE 且无 repair，日志为 `resize_phase=PREVIEW` 而非 FADING_OUT。未使用实体 pinch，未取得头显最终光学合成，未验证注视光标实际观感；这些仍待用户手测，不把 Debug 注入或局部主机测试写成完整设备通过。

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

按[二轮可用性Plan](../progress/SPATIAL-DESKTOP-USABILITY-PLAN.md)实施，运行代码已修改并完成Debug构建与保留数据不启动安装；未启动应用、未注入输入、未运行JVM测试，运行与光学仍待用户手测。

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

自由窗底栏原本已有“靠近才展开”的`chromeProgress`时间线，但Host底栏纹理始终绘制，视觉上等于常显。现`ModelWindowToolbar`在自由窗角色用`graphicsLayer`按`chromeProgress`在绘制阶段设置alpha（不逐帧重组），管理成员与常驻工作台保持不透明；输入仍由`hostInputEnabled`的`chromeVisible`门控，隐藏时不接受按钮点击。新增偏好`immersiveFreeChromeAlwaysVisible`（默认false），持久化为`shell.freeChromeAlwaysVisible`，经`SpatialWindowHostProvider`暴露；工作台底栏在“注视光标”和“Debug”之间新增“底栏常显”开关，开启时`ModelWindow.animateControls`直接展开。

区域根改为固定阅读参考的水平中心：行坐标从0向右增长，之前用槽位包络中心会让单窗居中时底栏偏右、加窗后继续右移；现`shellRegionPlacement`只从活动行包络取纵向下沿，水平中心恒为参考原点，因此单窗正对时底栏在其正下方，切换成员/居中/滚动都不移动。新增“行起点偏移时根仍在面对窗口下方”的回归。

验证：`:app:assembleDebug`、`:spatial-window-host:compileDebugUnitTestKotlin`、`checkModuleBoundaries`通过；APK 96245325字节，SHA-256 `b6a0c12d…`，已保留数据不启动安装。未运行JVM测试、未启动应用、未注入输入或截图；底栏靠近展开/常显开关与区域根位置待用户手测，不提升Release/G0～G6。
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

## 2026-11-11 整理交互重构：焦点边框、拖拽换位与吸附网格

按用户要求移除整理态矩形分隔条，改为焦点成员独占点阵边线与四角，并加入跟手换位、目标 GHOST、连续缩放让位和手势期吸附网格。实现与边界：

- `ShellLayoutDividers` 删除，`SHARED_SEPARATOR` 与 `legalWidthCells/legalHeightCells` 一并移除；列宽/高度只由焦点成员四角联合编辑与菜单按钮完成。
- `ShellComponents` 的 `FREE_FRAME`/`MEMBER_RESIZE` 仅对 `selected` 管理成员在整理/捕获中曝光；`ShellWindowFrame` 只改基线 alpha，保留 `26818c8` 的角/DRAG 原始命中当帧切换和边线点阵阻尼。`Arrange` 进入整理时选中当前活动成员或第一个活动成员，整理态确认点击成员切焦点，不再触发居中。
- `Move` 携带来源列宽；新列沿用来源列宽，既有列沿用共同宽度，成员高度保持来源槽位。
- 网格改由场景网格 `ShellSnapSurface` 承担：整条可见行按 `ShellCurvedViewport.rowTransform/surface` 在真实曲面上生成一个由小切向四点面片组成的 `.04m` 网格；基础网格和当前目标高亮各一个 GPU `MeshResource`/`ModelComponent`，不创建 AttachmentPanel、不参与输入，也不使用一张切线平面。基础网格只在 committed plan 变化时重建；手势期只重建目标格高亮，点径不变。它通过 `ModelWindowLayers` 的专用 background family 排在真实窗口之前。
- `ShellDesktopCardContent` 只在 `active` 时组合内容和创建 raster；未活动的 AttachmentPanel 保留挂载但无 preview 内容。设备日志显示手势启动约 80ms 时系统新增/移除一个 1024×896 的 `SpaceWindowInfo`，焦点变化取消 `RAY_BASED_PINCH`；`onWindowFocusChanged` 不再把焦点变化当作 pointer terminal，正在进行的拖动/缩放由 ACTION_CANCEL、生命周期和租约结束，避免预览卡改变焦点时把拖动截断。
- 新增纯 `ShellTiledDragTarget`：输入改为真实曲面弧坐标，不再使用平面屏幕 X/Y。接近另一个列时，若 `heightCapacity` 与共同宽度允许，先返回 `Move(column,index=members.size)` 的上下组合预览；沿弧越过目标列中心后，单成员列对返回 `Swap`，由 `SwapTiledMember` 交换两列位置。拖出行外没有目标，release 取消回原槽，不隐式追加列。`end`/preview 仍共用 `restoreTargets` 与同一 scheduler。
- `ShellSceneController` 的 TILED 直拖姿态改为 `ShellCurvedViewport.rowTransform(focusU).compose(surface(arc,y))`：窗口位置沿曲面、rotation 取切向，不再沿起始切线平面平移；目标判定也使用同一弧坐标。堆叠预览的可用性由真实 facts 的高度容量、共同宽度和当前槽高共同决定。
- `ShellTilingLayout.previewSpan` 用 committed geometry 生成连续宽高 rect，夹到释放合法范围并复用 `reproject`；`SpanEdit` 捕获 facts，`ShellScalarMotion` 阻尼邻位让位，`previewSpan` 仅在平滑值变化超过 `3mm` 时重算；`gridHighlight` 使用 `snapSpanCells` 的整数目标，松手一次提交。
- PICO Spatial SDK 6.1 性能语料核对：90Hz/11ms 帧预算、2D UI 过多 View Attachments/透明效果、Compose 高频状态写入与帧工作争用；因此网格卡仅手势期存在、卡位姿只走 `ShellFrameScheduler`、不新增第二个 drag recognizer。6.1 语料不是目标 6.3 真机通过证据。

验证：`:app:assembleDebug`、`:spatial-window-host:compileDebugUnitTestKotlin`、`checkModuleBoundaries` 通过；Debug APK 96356613 字节，SHA-256 `5ba0e6a3a8686b2f577fa9d209450b1c672347690df7694c2c12921a2dff2530`，已保留数据 `--no-launch` 安装到 PB331XPGL6150029G。未运行 JVM 测试、未启动应用、未注入输入或截图；焦点切换、跟手换位、GHOST 落点、缩放让位、网格高亮与手感均待用户手测，不提升 Release/G0～G6。

## 2026-11-12 用户实测修复：焦点切换与拖动闪退

用户在两端合并后的无界桌面实测发现：整理态点击另一成员只改选中、不触发行焦点刚体旋转；拖动另一成员时应用闪退，且吸附网格未出现。本轮静态原因与修复：

- `ShellDesktopController.Select` 对 TILED 成员不再走 `stateOnly`。同行选择也提交 `ShellNavigation(center=id)` 的 viewport-only 计划，由 `ShellTilingLayout.reproject` 更新 `focusU` 并经 `submitRow` 动画；列宽/高度不重解。跨工作区选择同时切换 `activeRow`，仍立即提交而非留预览。聚焦任务内选择保持 state-only，不因成员点击重排。
- `Arrange` 命令携带 `selected`；`ShellSceneController` 在进入整理时把真实输入焦点 `scene.focused` 传给控制器，控制器仅在其属于活动行时采用，否则回退到既有选中/首个活动成员。边框与当前输入焦点不再依赖可能过期的 desktop `selected`。
- 拖动预览路径补齐可空投影：`shellDesktopEnvelopePose` 在槽位、geometry、position/arc 或曲面投影不可得时返回 null，候选/目标 GHOST 跳过而不是 `checkNotNull` 崩溃；无有效目标卡几何的 spec 不再创建或更新卡片。拖动解析缺失行索引时取消预览而非 `getValue` 抛错。
- 设备崩溃栈已确认：旧包在首张网格卡调用 `RuntimeShader.setColorUniform("dotColor")` 时抛 `IllegalArgumentException: attempting to set a color uniform using the non-color specific APIs: dotColor 10`（`ShellDesktopPreview.kt:157`），所以先看不到网格即闪退。`SNAP_GRID` 已改为 `drawWithCache` 内缓存 `FloatArray` 点批，一次 `drawPoints` 画基准点、一次画高亮带；仍按真实 `.04m` 格距和曲面投影，不建逐点 Entity，也不依赖运行期 AGSL。
- 输入租期与组件曝光分离：`ShellSceneController.ownsFrameGesture` 标记当前物理手势控制的成员/边角；`ImmersiveScene.releaseFramePart` 对该租期直接返回，不因 `frameReady` 在 span 草稿期间下降而取消捏合。预览取消 `restoreTargets(skip=dragged)` 跳过仍在直接租约上的被拖成员，避免其被提交布局回拉；`Move` 不再设置 `navigation`，结构移动不触发整行旋转或重新居中。
- `beginManipulation` 的 TILED 起点改为 `reference.relative(pose)` 的局部 rotation/scale，而不是世界旋转/尺度。直接呈现在每帧都执行 `reference.compose(local)`；旧实现把世界旋转再次作为 local 传入，焦点切换后每次拖动都会叠加一次参考旋转，连续拖动可累计 360°/720°。现在拖动只改变参考系内的平移，不改变窗口自身朝向。新增 `desktop_gesture` DEBUG 生命周期事件（begin/end、span/move、原因），仅手势起止各一条。
- 目标测试新增：同行 TILED `Select` 提交焦点旋转且列宽不变；Move 预览必须能投影目标 GHOST。既有无界测试夹具中无效的零列宽/超容量高度已修正。

- 管理成员矩形现在始终包含固定 `FREE_SIDE_M` 的 frame/corner 预留，不再只按正文宽度决定列宽；窄窗和宽窗的相邻列真实边缘间距保持 `.04m`，避免焦点框在窄窗前互相叠压。该预留只加在水平方向，行高/高度分配合同不变。
- 验证：`:app:assembleDebug`、`checkModuleBoundaries`、`:spatial-window-host:testDebugUnitTest` 全量 **586** 项通过；新增水平交换与窄窗包络间距用例。Debug APK 96371065 字节，SHA-256 `833e21b5fb912f0b09ece19ca8f503e542df9dd5f4578120984ff7e1e5c81145`，已保留数据 `--no-launch` 安装到 PB331XPGL6150029G（lastUpdateTime 2026-11-13 00:13:24）。安装后未启动应用、未注入输入或截图；真实曲面网格、曲面跟手、上下组合预览、越过中心后的水平交换与拖出行外回弹均待用户手测，不提升 Release/G0～G6。

## 2026-11-14 多工作区行带

- `ShellRowLanes` 只负责纵向可见行（活动行、上面两行、下面一行）和半影标记；`ShellFoldLayout` 用工作区最大高度 `H_j` 生成分段折叠：当前行下边界 `-H/2`、pitch 0，上方行从下边界向上递推，下方行从上边界向下递推，行 pitch 按固定眼点求解。相邻行共享整条水平边界；超出合理 pitch 的行标记不舒适并继续由既有隐藏策略处理。`ShellCurvedViewport.foldPoint` 用 `S(θ,t)=(ρ sinθ, y, a-ρ cosθ)` 生成窗口位姿，姿态为 `R_y(-θ)R_x(p)`；同一行内窗口共享 pitch，窗口高度不参与 pitch。
- `ShellTilingLayout.reproject` 投影活动行邻域，按行 fold 计算窗口位姿和横向弧长；每行保留自己的 focusU，点击只旋转目标行。fold 变化时重算所有缓存行 arcs，避免冷行保留旧间距。相邻行共享边界，OBB 只检查非相邻行，避免把有意接缝误判为穿插。`plan` 跳过空行、冷条目写 `visibility=0`，并写 `ShellTiledLayoutMemory.rowOrder`。
- `ShellDesktopController` 的上一/下一工作区走 `rowSwitch`：边缘按需创建一个空工作区，空行至多一个且必须活动；离开时收敛。新工作区插入活动行下方。行切换复用已提交的行几何，只改变 `activeRow`，不重新求解尺寸或等待内容准备。`Center` 允许任意可见行，只旋转该行，不改 `activeRow`。整理模式点击相邻行成员使用 `Select(keepActiveRow=true)`，同样只旋转该行，不改变纵向活动行；复用行在插入/删除后补写 `rowOrder`，FOCUS→TILED 按记忆行序恢复。
- `ShellSceneController.publish` 用 `shellRowFocusChange` 识别唯一行焦点变化，并只对该行调用 `submitRow`；其它行保持自己的焦点。`ShellFrameScheduler.cancelRowMotion(rows)` 按行身份释放 lease。跨工作区切换构造 `ShellFoldBandState`，由 `ShellFrameScheduler.submitFold` 用同一 `ShellScalarMotion` 进度驱动所有行；每帧从同一 anchor/pitches 重算边界，快速切换从当前 `foldState()` 接续。按压冻结集合扩大到所有可见交互成员，并取消行/折叠运动。
- 区域底栏的纵向基准改为最低可见行的 fold 下边界；下面第一行有交互成员时使用该行 fold，否则回退活动行。`ShellRegionPresentation.sync` 只提交区域根目标，`handle/bar/menu` 保持固定局部偏移；以完整 `ShellRegionPlacement` 去重，后台恢复/停放改变下面行交互性时也会更新。区域 family 在绘制栈中固定排到窗口之后，并提升遮挡优先级，后方应用不能覆盖或压暗底栏。
- `ModelHitPlanes` 在平台 raycast 前应用 `ModelHitMask`：`ModelEdgeFade` 的渐隐带被矩形裁掉，管理呈现 `desktopAlpha` 低于阈值时整窗不建碰撞；遮挡视觉 `occlusion.alpha` 不撤销露出区域命中；渐隐窗口也不再作为高优先级遮挡源裁切后方窗口。裁剪只在归一化平面坐标做四次半平面切割，不逐像素查询，也不新增第二套命中状态。
- 菜单复用原有 `PREVIOUS_CONTEXT/NEXT_CONTEXT` 按钮：TILED 显示“工作区”，FOCUS 显示“任务”，删除无实际作用的“区域”文案。
- 回归：`ShellFoldLayoutTest` 三行接缝/pitch/眼点/插值、`ShellRowLanesTest`、`ShellTilingLayoutTest` 五行/空活动行/最大高度、`ShellTiledProjectionTest` 非活动行 Center、`ShellDesktopControllerTest` 空行/插入/行序/整理选择/两行切换、`ShellDesktopTest` 空行 commit、`ShellRowReuseTest` 多行可见、`ShellFrameSchedulerTest` 行取消/折叠动画、`ShellRegionReferenceTest` 最低可见行、`ShellCurvedViewportTest` foldPoint、`ModelHitMaskTest` 渐隐带矩形掩码。`:spatial-window-host:testDebugUnitTest` 全量通过；`:app:assembleDebug checkModuleBoundaries` 通过。Debug APK 96490141 字节，SHA-256 `4eb8eb06560e8ac59de4e23528b507db6a129e95075cb76233de98829599944e`，已保留数据 `--no-launch` 安装到 PB331XPGL6150029G。未启动应用、未注入输入或截图；真实折叠观感、接缝、快速切换、渐隐亮度、底栏遮挡与实体点击待用户手测。

## 2026-11-14 单工作区整理修复

> 更新：2026-11-14。本节记录当前代码职责与真实边界，不是设备通过声明。

可见间距与布局包络：`ShellFrameLayout.visibleHorizontalBounds` 由实际绘制的边线/角标轮廓求可见水平范围，两端加 `.002m` 光晕余量；`ShellTilingLayout.visibleEnvelope` 再并入正文、管理标题与该侧附件，列宽取“可见包络与声明跨度（`widthCells * CELL_M`）的较大者”。TILED 的 `ShellRect` 因此是可见布局包络，四角 `.08m` 命中预留不再计入可见留白；自由窗命中、近手容错与绘制不变，FOCUS 仍用 `ShellWindowFacts.envelopeOffsetX/Y`。`ShellTiledRowGeometry.bodyOffsets` 保存“包络中心减正文中心”，`reproject` 与 `foldMembers` 只读该缓存。

列间距求解：`ShellTilingLayout.arcs` 对每对相邻列求最小正向弧步长，判据为“沿中间切向的有序不互穿”加“固定阅读眼点下的观察间距（左右列居中与中点三种参考，水平角差×最近眼距 ≥ `GAP_M`）”；`.02m` 前向扫描取首个可行区间后二分到 `.0001m`，无解返回 `NO_FEASIBLE_LAYOUT` 与参与成员。折叠行不再假设距离单调，旧 `minEdgeDistance`/`segmentDistance` 路径已删除。名义 `4cm` 是可见外缘目标；不同曲率、附件与眼位的像素间隙只承诺尽量一致。

拖动目标：`ShellTiledDrop.Stack(column,index)` 与 `ShellTiledDrop.Swap(column)` 取代旧 `Move`。`ShellTiledDragTarget.destination` 接收 `arc/y`，按整行最近列中心选目标（不限制相邻列），外侧四分之一交换、中央与近侧组合，纵向 `.04m` 死区与 `.02m` 双向迟滞；判定基线是已提交计划，预览让位不反过来改变目标。`shellDropFeedback` 是灰占位与暂隐的唯一纯函数来源。

组合与呈现：`ShellDesktopCommand.StackTiledMember` 由 `ShellTilingLayout.stackHeights` 在两格步长上等高 water-fill，尽量用满容量；显式组合重新分配此前锁定的高度，容量不足明确拒绝，普通 `Move` 仍保留跨度。`ShellSceneController` 的 `DragFeedback`（previewId/被拖成员/灰占位/暂隐）取代 `dragGhost` 与 `previewMembers`；交换只给被拖落点灰面、其余真实窗让位；组合用既有 `RACK_PREVIEW` 角色暂隐目标列正文与外壳（退役绘制/命中/遮挡租约，不最小化、不停放、不退役 Surface），双方目标槽显示灰面，应用后灰面保留到事务 IDLE 才退役。`ShellTransitionCoordinator.pendingPlan` 让 Apply 后到发布前仍有唯一预览计划。

吸附与背景：`ShellDesktopDefaults.SNAP_CELLS=2`、`SNAP_STEP_M=.08` 只作用于用户编辑；`ShellSpanSnap` 是拖角释放与八个菜单按钮共用的合法候选集合，`CELL_M`、产品界限、默认列宽与行带高度不变。`ShellSnapGrid` 生成曲面横竖连续线（相位锚定工作参考、线宽 `.0015m`、采样 ≤`.04m`、16384 quad 预算），`ShellSnapSurface` 按几何键缓存基础/高亮两份 Mesh，`ShellGridHighlight.topM` 为正文顶边。

未验边界：本轮只做静态检查、Debug 构建与保留数据不启动安装；首次拖动让位、极窄/极宽间隙、首尾直接互换、满高组合、8cm 吸附与线网格光学均待用户手测，不以主机回归或安装提升 Gate。

## 2026-11-14 整理换位、拆列与单角吸附

> 更新：2026-11-14。本节记录当前代码职责与真实边界，不是设备通过声明。

拓扑命令：`ShellDesktopCommand.ReorderTiledMember(id, index)` 的 `index` 是移除本人后成员数组的插入缝，只移动 `ShellSlot`，不改高度、锁、共同宽或行焦点，原位置返回 `Unchanged`；`SplitTiledMember(id, before)` 保留原列稳定 ID 与宽度，把被拆成员放进新列（`before` 为右侧稳定列 ID，null 表示行末），并用 `ShellTilingLayout.stackHeights(facts, capacityLimit)` 让两侧重新填满容量，结果写 `heightLocked=true`。`heightCapacity` 仍按完整成员列表计算（含最小化成员的标题占用），分配只覆盖非最小化成员。整理菜单的“上移/下移/新列”改走这两个命令，通用 `Move` 的保尺寸语义不变。

拖放解析：`ShellTiledDrop` 增加 `Reorder(index)` 与 `Split(before)`。来源列可见包络内按“移除被拖成员后的正文中心”决定上下缝（`.02m` 死区 + 旧缝保持）；包络外先判左右外沿与相邻列之间的插缝（带宽 `.08m`，已选缝保持到 `.10m`），再按整行最近列中心判其它列。交换阈值为 `min(.10m, 目标可见宽×.10)`，`Swap` 保持到阈值−`.02m`、`Stack` 切 `Swap` 要阈值+`.02m`。纵向可操作范围取所属行 `fold.height/2+.10`。`shellDropFeedback(source, candidate, dragged, drop)` 按候选是否真的改变 `content size` 生成暂隐集合，尺寸未变的成员仍以真实正文让位。

尺寸手势：`ShellSpanAnchor` 是草稿位姿与局部网格原点的唯一来源（`anchorShift × startPose.scale`，旋转与缩放取手势起点），`ShellSpanDraft` 接收真实合法物理范围并夹在范围内。`ShellSpanSnap.candidates/nearest` 增加必填 `keepOriginal`：未编辑轴保留原跨度，编辑后只取偶数格，范围无偶数时保留唯一合法值。`SpanEdit` 记录 anchor、修订、edited 轴、搜索键与目标 preview；`updateSpanTarget` 在量化步长变化时选型并缓存，`endSpanEdit` 只提交已显示的那个 preview，取消/无变化/约束变化都清 preview 与草稿。

呈现：`ShellDesktopCardSpec.outlineOnly` 让整理落点只画圆角轮廓与左上角标签（标题订阅 `registry.windows`，第二行为真实目标像素），`shellDesktopDragGhostSpec(preview, id, pixelsPerMeter)` 用正文尺寸而非包络。`ShellSnapSurface.update(..., resizeGrid)` 在缩放手势中把 root 换成固定对角的平面网格（`ShellSnapGrid.lines` + 平面 `ShellRowFold`），范围在开始时冻结，缩放卡以 `reducedMotion` 立即到离散位置。

未验边界：本轮只做静态编译、Debug 构建与保留数据不启动安装；新增的换位/拆列/单角吸附/线框标题回归未执行，全部手感项待用户手测。

## 2026-11-14 主线供给整合

主线`6297701`的Wine独立能力、osu!/融合版供给、非补丁制品策略和L1/Wayland背压修订并入Shell底座。`RemoteEnvironment`保留主线的`assetPath`、`storageKey`、共享传输队列和Wine版本解释，同时保留下载诊断；补丁下载显式启用`verifyDigest`，其它制品沿用主线默认合同。

工作台保留窗口、桌面和环境三个页面，窗口标题读取原有窗口注册表。

本轮本地验证覆盖窗口652、下载29、包管理78、环境98、目录88及额外能力2项；包管理/环境旧摘要合同、组合夹具和拆列边界的失败项修订后仅定向复跑。拆分接收带在来源列外沿的部分优先于同列重排，中央区仍保持纵向重排；Debug构建、JNI与模块边界通过，最终APK保留数据不启动安装，设备运行未验证。具体版本及证据边界见[主线整合交付](../research/device-validation-phase6.md#shell整理用户反馈与主线整合交付)。

## 验收映射与当前证据分级

下表对照当前实现；“主机/运行”栏的既有证据只属于所链接的历史成品，不是本轮测试通过数。当前[朝向、抓拖、尺寸反馈与全展开修订](../research/device-validation-phase6.md#无界初始朝向抓拖与全窗展开修复)仅完成Rust/Kotlin回归源码编译、Debug/模块边界及保留数据不启动安装，运行和光学未验证；历史局部投影不能证明新全展开合同。尤其不把命令accepted、几何就绪或合成输入当作物理验收。

二轮完整交互方向已由用户给出，目标和新会话实施顺序见[可用性Plan](../progress/SPATIAL-DESKTOP-USABILITY-PLAN.md)，本轮尚未改运行代码。已有初次面向、整组抓拖、当前工作区全部展开及内容准备修订继续保留，但不能代替新方向的实施与验收。既有`desktop_transition_repair`仍只在失败/真实晚帧修复边界记录事务、目标、失败分支、真实尺寸和端点就绪元数据，不记录正文或位姿、不逐帧刷日志；网络问题按用户DNS已解决结论保持，不扩大排查。画面、手势、动画与性能仍按对应成品和实际范围验收。

|编号|实现路径|当前证据与缺口|
|---|---|---|
|DESK-01|显式加入经公共控制器、计划与转换协调器|正常 Dock 预览/应用只加入选中 H，随后 L/F 显式加入；外部自由窗不被自动纳入，完整入口组合未穷举|
|DESK-02|共同列宽、整数高受限分配与余数/行高边界|H/F 同列宽 23 格、真实内容 1286×615/1286×447，prepared 成立；H 同尺寸最终 GPU 已验，F 对应 GPU 与物理间隙未单独取证|
|DESK-03|真实固定轴、最小/最大约束与无解拒绝|主机固定窗/留白；真机自由 H/L→聚焦无解拒绝保留源状态，未穷举固定窗设备矩阵|
|DESK-04|明确命令才加入，预览/取消不提交|正常 UI 取消保持自由态/修订不变；物理掠过/拖放取消未验|
|DESK-05|稳定 ID、重排/跨区/移出与分隔独立目标|H/F 跨行 1→2→1 后归回原列，身份保留；实际抓取重排与跨列完整组合未验|
|DESK-06|首次当前参考、抓取刚体转向、普通焦点不导航|历史普通导航有有限证据；本轮主要窗居中/换位抓拖/释放保持及全部邻窗展开仅静态交付，待用户手测|
|DESK-07|普通窗口式工作台、有界列表、跨页选择与独立建组/合并命令|本轮已实施；最小窗口滚动至末项、正常入口创建/应用闭环待用户运行验证，不沿用旧Dock证据|
|DESK-08|左侧有界空间架、独立GPU冻结及全尺寸到低清的缩小/恢复交接|本轮已实施；同任务两份正文、冻结像素/比例/方向、连续运动、实际内存与停止刷新待真机，不标用户一窗消失故障已解决|
|DESK-09|宽横带按列拆任务与拓扑记忆|H/L 宽列带拆两个任务、切任务后返回无界恢复原 31/39 格列；未穷举全部约束|
|DESK-10|退出只散当前集，后台普通自由最小化|H/F 任务解散后自由尺寸/身份正确；后台多任务退出组合主要为主机回归，设备未完整覆盖|
|DESK-11|统一调度器连续重定向/暂停与 epoch|主机连续性/接管回归；设备未在运动中再次提交或物理接管，不标合同通过|
|DESK-12|中央角色/exposure 驱动实际资源和命中|管理正文/两个 handle 实际 INTERACTIVE、标题 GPU 就绪及退役计数已有证据；旧热点与物理命中全矩阵未验|
|DESK-13|真实停放退役呈现、同 ID 重建|H/F/M 实际 park/恢复，H 状态和 M 暂停位置保留，Stage 重建通过；F 目录导航未证明|
|DESK-14|协调器统一拒绝、真实尺寸修复|无解拒绝源状态不变，Stage 首次失败定位后修复复验；尺寸失败/迟到帧注入为主机证据，不在真机随机破坏|
|DESK-15|当前工作集正文资源、后台有界驻留及目标计数|当前全展开成本未采样；旧10,000冷近邻和两份短样本不能外推，不标流畅度或内存改善通过|

|编号|实现路径|当前证据与缺口|
|---|---|---|
|ARCH-01|注册表拥有业务身份/generation，桌面只持拓扑|跨模式、真实 park 与 Stage 重建保持对应业务 ID；未外推所有故障组合|
|ARCH-02|唯一三状态拓扑，旧五预设/兼容入口删除|源码/主机回归及六个有向转换的有限设备操作；不等于完整手势矩阵|
|ARCH-03|类型化整批元数据与独立 Host 业务会话|H 保存策略/销毁顺序修复后 park/Stage 保留 WORK/暂停/选择/速度；M PAUSED/10000ms 同 ID 恢复有 GPU 图|
|ARCH-04|唯一帧时钟与最终位姿写者|Stage tick 的真实 attach/当前 presenter 所有权修复后重建通过；设备运动接管连续性仍未验|
|ARCH-05|中央组件角色与独立正文/handle 就绪|循环门控已修复并验证实际正文/标题/handle；完整遮挡命中矩阵未验|
|ARCH-06|布局、导航和焦点分离，真实尺寸同源|Host/Linux 真实 GPU、L 2237×1119→2181×1119 及最终 H 1286×615 已取证；Linux `no_raster` 只限制测试适配器，不证明业务输入|
|ARCH-07|停放只退役呈现，保留会话并等真实首帧|预算淘汰实际实例，业务身份及 H/M 状态保留后恢复；不当成长期压力通过|
|ARCH-08|失败/迟到帧不伪造成功、不污染新呈现|Host 保存、native 就绪、标题循环、Stage 所有权与媒体路由已分别修复复验；旧帧/旧实例隔离另有主机回归|
|ARCH-09|GPU/输入/层序不回退，性能以真实证据交付|有近 30 秒 section/驻留数据但无完整 Spatial/GPU/FrameTimeline、改前基线与热稳；不标通过|

未列出的组合一律保持“未证明”，不因主机测试、模块边界、Debug 打包/安装或旧版本五预设证据提升结论。

## 资料与验证

操作见[使用指南](../guides/SPATIAL-SHELL.md)，性能继续由[原专项](../progress/phases/phase-6-rendering.md)维护。既有649项主机回归与有限设备结果见[历史集成记录](../research/device-validation-phase6.md#spatial-shell三状态桌面集成与首轮调试)；本轮源码、协议响应证据、交付摘要和未验项见[最新修订](../research/device-validation-phase6.md#无界初始朝向抓拖与全窗展开修复)，不将历史通过数重新计入当前代码。

设备运行、物理手势、GPU 截图、曲面舒适度和性能采样分别限定结论，不以接口注入冒充手部识别，不以编译或旧版本证据升级新桌面 Gate。

- [PICO 中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)：公开语料为 OS 6.1；本轮实际固件版本单独记入真机分册。
- [空间手势](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_交互_空间手势.md)：公开 SDK 事件及输入设备位姿。
- [视线追踪](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_追踪_视线追踪.md)：Full Space、动态权限及 DataProvider 生命周期。
- [手部追踪 API 6.1.9](https://developer.picoxr.com/spatial-api/6.1.9/trackingpack/tracking/com.pico.spatial.tracking.hand/-hand-tracking-provider/index.html)：Full Space 连续手部数据，使用 PALM / INDEX_TIP，缺失或过期样本不参与视觉靠近反馈。
- [坐标空间转换](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间数学_坐标空间转换.md)：父局部 Transform 与跨空间转换。
- [显示基线](../research/full-stage-frame-pipeline.md)、[工作区边界](../research/immersive-workspace.md)、[组件协议](../research/immersive-window-components.md)：保留有证据的成熟内容路径，设备结论以对应版本记录为准。

### 当前多层轨道投影的实际实现

令d为普通距离补偿后的局部眼距，轨道下边界为(y₀,z₀)、行高H、俯仰p；窗口局部高度y对应v=y+H/2、Y=y₀+v·cos(p)、Z=z₀+v·sin(p)。横向角θ=(u−focusU)/d，位置为((d−Z)·sinθ,Y,d−(d−Z)·cosθ)，朝向Ry(−θ)Rx(p)，轨道投影不附加局部缩放。活动层p=0、下边界(−H/2,0)，邻层p取相对行号乘已保存的每层偏角，从相邻上/下边界递推；各层共有边界相接，但不是同一球面函数。状态插值保留最上层上边界和各层p，从上向下重建，避免动画中连接边界分离。逆变换先取θ=atan2(x,d−z)及剖面深度d−hypot(x,d−z)，再向接收层的俯仰轴投影；跨层先按实际有限轨道段选最近接收层，原边缘接收范围保持。原应用/容量、有限几何、呈现角度与实际分离检查保留；没有恢复已退役的独立横纵曲率控件。

## Full工作区独立快捷键接收

Full物理按键先经既有Stage Window.Callback或ModelRasterScope进入ImmersiveScene.dispatchKeyboardEvent。ModelHardwareKeyboardView作为工作区非编辑接收端，在无选中业务窗口时继续可聚焦；真实Host会话、实际持有原生窗口焦点的文字输入及快捷键录入保留原接收者，指针Up/Cancel、源焦点或前台可见状态变化时同步一次，不增加定时器/轮询/输入窗口。截图贴图/关闭全部的ScreenshotShortcutKeys先于具体窗口处理；Scene仅记录最近实际编辑/点击的截图WindowId，当前选中截图稿优先，否则用该最近稿，均不存在则显式读取剪贴板。稿取消后不能再导出，源退役/关闭清除目标；截图正文与导出仍只由WindowScreenshot拥有，原按压去重和自定义绑定保持。
