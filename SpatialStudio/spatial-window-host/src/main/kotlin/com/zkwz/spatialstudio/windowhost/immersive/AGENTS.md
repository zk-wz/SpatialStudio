# 沉浸工作区

- 窗口的尺寸交接阶段由 ModelResizeMotion 唯一可观察状态持有，正文及附件直接读取；实际首帧在 tick 外完成或最小化期间的真实提交在恢复时完成均立即发布，直接完成的桌面尺寸交接同步退役预览。禁止重新建立轮询阶段副本或放宽原帧票据、就绪及模态输入门。

- 自由穹幕与无限多轨采用同一管理窗口遮挡策略。模式在ShellDesktopMode声明是否采用局部窗口层级，ModelContainerPolicy、Scene及管理菜单共享该选择。切行是否具备遮挡资格仍由原计划和呈现透明度决定。见[共用设计](../../../../../../../../../../docs/design/SPATIAL-SHELL.md#共用的管理窗口遮挡策略)。

- Full业务附件按同组真实绘制叶顺序叠在正文、尺寸预览及底栏上方。附件挂载变换更新后同步当前帧的排序和命中，移动整个窗口组沿原外部层级。

- 自由窗、吸附组、环境容器与附属翻译的缩放角共用ModelControlHover。鼠标从某个外框的正文移入该框角标近邻区后，角标即使没有重叠也保留原外框的进入归属。指针经过另一窗口正文时，局部退出读取原来的角标归属。近邻区只保留归属，原发现范围和真实碰撞决定何时显示及可拖。已选中或已捕获的鼠标角标高亮在正文之前绘制和命中，正文碰撞沿实际角标热区投影让位。附属翻译的角标身份独立于源窗。

- 小容器与无限多轨的落位共用Stage的ShellLandingPreview及实时缩放网格和材质，弧形穹幕的落位边框连续沿候选m×n曲面四边显示。布局各自提供合法目标。已有附窗的主窗及附窗不参与环境加入，零附窗的主窗可加入并在环境提交后关闭吸附、移除侧栏按钮。附窗拖动持续预约原槽，原槽只对该窗自身充当候选。首次吸附或换位按眼位到目标中心复用普通窗口的距离补偿，玻璃预览面与提交共用同一目标比例，原槽保留已提交比例。三种容器共用渐入、连续换位与渐出，暂停立即隐藏。 玻璃辅助视觉由ShellPreviewAppearance集中维护；几何、输入、合法候选和提交合同不因样式改变。

- 右手 v2 以[控制设计§24](../../../../../../../../../../docs/design/HAND-GESTURE-CONTROL.md#24-合并个人录制校正右手模型)和合并重训 Plan 为当前模型合同。使用同一生产提取器合并个人和调试轨迹，40/60ms 窗口与旧长窗并行。默认 .94/4cm/60ms，拖窗与实际断档规则保持。下文 v1 参数与样本数为历史记录。

- 穹幕[设计§23](../../../../../../../../../../docs/design/FREE-CANOPY-WORKSPACE.md#23-展开菜单前景与穹幕距离)。展开菜单用独立呈现家族，打开或实际点击使其获得临时前景，切换外部窗口焦点后按原物理深度和焦点顺序参与羽化与碰撞，关闭时绘制与命中立即退出，接收窗口的现有遮罩交给普通窗口渐变路径，仅渐退菜单贡献并保留其他遮挡源。收起条与操作页沿用原规则。穹幕距离独立保存为5～12米且默认9米，控制器用目标布局模式的参考距离，其他模式保留各自原值。

- Full正文4毫米鼠标余量与标题间隙使用同窗的薄平面。间隙通道与正文余量及真实抓取区重叠，鼠标在同窗的支撑面之间经过时保持窗口归属。真实控件有优先权，几何只接收遮挡裁剪。窗口存在有效正文输入时才在鼠标模式提供支撑，间隙另外复用标题就绪。间隙命中保持底栏接近，点击与拖动留给原控件。

- 普通窗口和空间工作台统一挂载ShellWindowFrame的收起细柄，绘制尺寸、轮廓、颜色、反馈和命中生命周期集中维护。 Full普通窗口玻璃外壳由ShellWindowControlAppearance统一样式，底栏三叶裁片来自同一个连续玻璃胶囊，侧栏实际呈现随原展开尺寸裁切；保留Shared/模型编辑和真实热区。全局导航栏始终通过原有球形碰撞拖动，展开牌扇时球体留在原位。

- 导航球的双光弧和柔光只属于表现层，球与便签共用抓取弹簧，不缩放实际命中。导航右侧复用同一快捷区与输入路由：首次显示应用页并保留排序，同一 Stage 内再次展开保留上次选中页签，第二页「空间组件」用矢量图标和下置名称分组呈现小组件、已保存便签及空间物体，不向应用目录注册物品。
- 内置道具贴面只依赖已放置的道具实例与局部坐标；自由窗、纸窗和模型复用同一套候选面。管理布局、窗窗吸附与道具贴面不能同时驱动同一姿态；不为贴面申请房间感知或定位锚点。透视开口自己的网格测距独立保留。

- Full窗口大面积遮挡后的occlusion.alpha仅为视觉效果，不能乘入ModelWindow.hitMask清空全窗命中。露出区域保持正文/标题/附件/角标可点，重叠区沿原投影差集与优先级；desktopAlpha、边缘渐隐、模态/就绪/捕获及键盘独立策略保持，见[设计§8](../../../../../../../../../../docs/design/SPATIAL-SHELL.md#components)。

- 穹幕管理控件的命中优先级以[设计§22](../../../../../../../../../../docs/design/FREE-CANOPY-WORKSPACE.md#22-管理菜单与成员重叠时的命中)为准。ModelHitPlanes 在投影裁剪前应用管理控件与成员的局部优先级，自由窗口仍按实际层序和原碰撞裁剪处理。

- Full截图框选/编辑主面以replacesBodyInput接续原正文命中，主面不另注册竞争碰撞，操作栏继续自己的局部命中；按owner选择仍存活且已提交的编辑栅格，深层模态仅选中，取消/退役恢复原内容。运行待手测，见[截图设计](../../../../../../../../../../docs/design/SPATIAL-SHELL.md#full-screenshot)。

- 穹幕内外遮挡按[设计§21](../../../../../../../../../../docs/design/FREE-CANOPY-WORKSPACE.md#21-自由窗口遮挡与收起菜单的局部优先级)。管理栏和成员都在外部窗口分隔的连续段内排序。对内羽化排除原 barKey 表面，展开面板仍采用原羽化。轮廓按过滤作用域缓存，输入仍归管理区域，展开菜单的呈现家族遵循§23。

- Full模态附件按[设计§8](../../../../../../../../../../docs/design/SPATIAL-SHELL.md#components)保留已就绪本体FOCUS_ONLY命中，被更深模态阻挡的父附件同样只选中所属family；ModelUiInput/Guest沿原单一捕获消费完整Down/Move/Up，正文手势只选中，不投递正文、滚动或编辑。模态期间恢复主窗标题、细柄和四角的已有拖缩路径，使用原就绪、遮挡和捕获约束。取消/返回及Shared保持原行为，实施与未验范围见[Plan](../../../../../../../../../../docs/progress/FULL-MODAL-OWNER-FOCUS-PLAN.md)。

- 穹幕焦点按[设计§20](../../../../../../../../../../docs/design/FREE-CANOPY-WORKSPACE.md#20-成员点击不联动其他成员的外部层级)保持成员独立：ModelContainerPolicy.focusGroup不把CANOPY聚成前景带，点击B仅原promote(B)，不能抬高未点击A；局部绘制排序仅重排连续成员段，不跨外部C交换槽位。CANOPY与TILED共用局部优先级，FOCUS的旧路径保持。

- 穹幕整片网格按[设计§18](../../../../../../../../../../docs/design/FREE-CANOPY-WORKSPACE.md#18-网格仅在窗口拖动期间显示)常态隐藏，CANOPY标题移动、拖角缩放及有效自由窗拖入预览期间显示，约140ms渐显，松手、取消或拖离有效落点时约160ms渐隐，结束精确隐藏；显示状态纳入呈现同步缓存，几何/材质复用，容器内的灰色落位边框随手势结束渐退，不等正文交接或位置阻尼尾部、不新增捕获或偏好。

- 右手模型right-fist-open-v1/schema18按[控制设计§21](../../../../../../../../../../docs/design/HAND-GESTURE-CONTROL.md#21-右手握拳松开时序模型)/[Plan](../../../../../../../../../../docs/progress/RIGHT-HAND-GESTURE-MODEL-PLAN.md)恢复实际识别，§20旧模型清理与右手采集保留。仅RIGHT、一份追踪/因果特征/序列/事件owner；110特征与96棵数值树由新27正例+2完整无意图训练，两个明显标签冲突经用户确认排除，原31文件保持。模型不收cue/标签/ID，不补点或恢复LEFT/旧模型；运动中张开、先停顿再张开都走真实历史，无先静止条件或旧FOV前置。默认.9/6cm/60ms、2.2秒/240点历史、主运动80～1200ms；提交后400ms忽略形态瞬时误差，再由真实收拢30ms重新准备，旧回程窗口不能复活，真实missing/150ms断档/实际窗口操纵清状态。仅无界菜单原启用为真时执行导航，主动录制仍运行识别并提供指示灯和日志反馈，旧日志评分依原字段解释；开关/个人/新trace保持，schema17无模型事实不改写。采集五入口与根灰色2+3秒提示保持，不加分步动作教程；ID/参数/真实事件进主动日志，普通追踪不写轨迹。APK只数值权重/小清单，不带私有完整记录；主机完整回放27/27与56.14秒无意图0，整条/整会话留出25/27及负例0均非新人群保证，详见[维护指南](../../../../../../../../../../docs/guides/RIGHT-HAND-GESTURE-MODEL.md)。

- 穹幕边界交互以[设计§17](../../../../../../../../../../docs/design/FREE-CANOPY-WORKSPACE.md#17-边界阻塞不结束按住中的拖动)为准：NO_FEASIBLE_LAYOUT不cancelPreview、不回源、不动捕获/直接租约/原始累计，保留最后合法预览；正常松手直接提交该预览，无合法预览才保持来源。删除canopyDropBlocked及受阻松手取消分支，不保留失效阻塞状态。其他原失败/模态/生命周期与真实取消保护保持，不放宽无重叠或边界，不增加第二布局状态。

- 穹幕推让轴/侧以[设计§16](../../../../../../../../../../docs/design/FREE-CANOPY-WORKSPACE.md#16-按两参考框的相对方位选择推让轴)为准：比较当前候选框与被推成员预览框的归一化中心分离，左右关系选X、上下选Y，不看鼠标位移；同幅/重合只按前一几何和来源几何打平。ShellCanopyDragSample.previews负责方位、presented仅选最近链，正文动画滞后不能换轴；保留原位腾出回位、整格/边界和原阻尼，不加锁定时钟或抖动门槛。

- 穹幕推让按[设计§15](../../../../../../../../../../docs/design/FREE-CANOPY-WORKSPACE.md#15-当前接触推让与越过后回位)优先：取消历史顺序扫过和累计起点方向，ShellCanopyDragSample只随命令携带上一预览区域映射与实际呈现投影采样，碰撞轴/侧按§16取两框相对几何，实际位置只选最近链；原位腾出就回位，不能继续推走已不接触的邻窗。保留整格无重叠、边界整笔取消和原阻尼，不持久化样本或增加位姿owner。

- 自由穹幕按[设计§14](../../../../../../../../../../docs/design/FREE-CANOPY-WORKSPACE.md#14-容器内互不羽化无重叠推让与连续动画)做容器内互不羽化/暗化、外部正常遮挡；ModelContainerPolicy按成员成对控制，原自由pin只挂起有效性不改记忆，绘制/命中/羽化共用。整格参考不相交，ShellCanopyPacking按当前接触/两参考框相对几何方位连锁推让，越过后原位无冲突即回位，失败保持最后合法预览，正常松手提交保留预览；实际像素不改。正文/参考框用原阻尼和帧钟，直接租约可动画、松手接续，落位边框复用曲面采样和格线渲染管线，按需显示的大网格缓存复用；退出/暂停释放或冻结同一资源，不加并行驱动。

- 自由穹幕上下视觉边距按[设计§13](../../../../../../../../../../docs/design/FREE-CANOPY-WORKSPACE.md#13-按固定观察视角均衡上下边距)：参数中点只定义初始平面，按中央固定观察点将上/下边各五点投影到窗口平面，用对称余弦平方权重求竖向均衡位移；消元避免逐点掠射相除，不新增拒绝。只在实际窗口平面内平移，参考框仍整格，朝向/尺度/像素不改，不随实时头位另起驱动。

- 自由穹幕参考框按[设计§12](../../../../../../../../../../docs/design/FREE-CANOPY-WORKSPACE.md#12-参考框始终吸附网格)始终整格吸附：位置取最近格点、跨度由真实大小向上取整，边缘也不能半格。ShellCanopyBounds统一归整，拖动候选与最终提交共用；真实像素通过EditCanopyMember.size/瞬态canopyEdit传到原布局/尺寸事务，不从参考跨度反推大小。保留曲面/五点姿态和应用/首帧/捕获检查，不恢复连续漂移参考框。

- 自由穹幕吸附按[设计§11](../../../../../../../../../../docs/design/FREE-CANOPY-WORKSPACE.md#11-参考区域中心与边缘方向吸附)：ShellCanopySurface.regionPose以参数中心定义初始平面、四角对边平均方向求yaw/pitch，最终中心按§13观察投影均衡，删除25点PCA和包络中心；参考长度不进入真实大小，旋转只沿网格边缘、不强制朝人或竖直。TILED/CANOPY鼠标标题流共用原Window元数据与去重/捕获/释放路径，原聚焦/自由路径保持；预览/松手共用候选，无额外pose驱动。

- 自由穹幕以[设计§10](../../../../../../../../../../docs/design/FREE-CANOPY-WORKSPACE.md#10-正交参考网格与尺寸独立)为当前合同：76×32只是初始参考范围，保留现有边缘和有限寻位；正交等温旋转网格按总角平滑分配弯曲，格长允许变化，不再等边平移或强制整数适配。ShellCanopySurface由偏好实例缓存不可变母线表，网格/参考框/位姿/反解共用；整格参考坐标与跨度、加入自然像素、移动按格点且保大小、拖角像素精度，所有原应用/首帧/捕获检查保持。独立计算见重布线研究，不把数学或构建当设备Gate。

- 公共鼠标射线的距离由ModelHitPlanes按实际交互面四角与厚度在owner坐标缓存覆盖，再按当前眼位查询，不再固定16米；远距离管理菜单下缘和穹幕上方成员必须同样可达。保留原SDK最近命中、层序/遮挡差集和捕获，不能通过永久置顶、扩大透明碰撞体或跨目标改派点击修复。

- 自由穹幕容器设置通过DesktopPreferences.canopyVerticalBendDegrees调节整片竖向总角，默认100°、100°～200°，仅加减号10°档位；总角按平滑母线分配，不再用等弦圆反算纵向半径。点按保存并沿Configure提交、缓存角度身份和真实尺寸保持；200°顶部回勾反解同时利用母线半径和高度，不按高度单独查找，不影响无限多轨。

- 管理模式首页一行三个等宽按钮，依次为自由多窗、弧形穹幕、无限多轨。FREEFORM/CANOPY/TILED 使用既有布局标识与事务，FOCUS 供内部逻辑使用。CANOPY由同一拓扑持有整格二维参考坐标与跨度，窗口保持平面，默认正前方9米、竖向总弯折角可调100°～200°的正交参考格线与无限多轨缩放网格共用渲染/材质，移动只改位置和旋转，保持真实宽高及参考尺度，管理栏与无限多轨共用场景锚点；不得把CANOPY归属混入任务或轨道。 CANOPY固定三个工作区，格位、推让及拖入只在所属页计算；左右键及右手左右滑动共用桌面命令，非活动页成员保留且不接收输入，找回时切至所属页。切换前复用目标正文准备，真实窗组使用原Stage调度器的共享角度，绕穹幕旋转轴（环境中心）保持径向距离及高度同步旋转位置和朝向，快速重定向保持角度连续，空工作区的无输入空态附件消费同一页角度及可见性、无窗口目标时仍推进页时钟，不显示切换网格，菜单栏上方独立无输入文字在桌面切换提交时立即短显、淡出，复用Stage时钟，不依赖悬停、不常驻；首键桌面总览复用最小化图标卡片、三个横向可滚动桌面行及显式目标页移动事务，标题只读无悬停、行透明无装饰底板；直接按住卡片保持实际抓点，无需长按等待，圆角卡片浅底及悬停共享同一裁剪，目标行仅编号强调，菜单同一栅格绘制跟手浮层，松手目标行提交，不抓取正文、不唤醒冷窗、不改变当前页，完成、暂停、退出按原生命周期退役，不另建Stage或Linux会话。

交互目标与实施依据见[可用性Plan](../../../../../../../../../../docs/progress/SPATIAL-DESKTOP-USABILITY-PLAN.md)及其引用的正式设计，当前实现与后续整理修订以[实施映射](../../../../../../../../../../docs/design/SPATIAL-SHELL-IMPLEMENTATION.md)为准；代码、构建与用户反馈分别记录，不据此提升逐项运行Gate。管理成员底栏/边角、真实让位预览、所属层轨道姿态和显式导航旋转按新设计执行，不恢复已被替代的“管理成员隐藏全部动作”规则。

- 控制叶Mesh由Scene的ModelResources共享并统一close，尺寸共用ModelControlDimensions；每叶只借用Mesh，私有材质/Surface独立退役。画笔使用64虚拟单位，胶囊256×64、角标128×128，注视点保留64×64；遮罩按实际纹理大小采样，不能把扩大光晕直接塞回64px纹理。ModelControlVisual私有RenderNode不含Compose/View子树，绘制器与节点在原串行控制队列创建、绘制和销毁，关闭前未绘制不初始化绘制器；真实commit后才prepared，失效Surface不假报成功或自建重试时钟；不得据此把Host共享Compose节点迁出Main。

- SpatialView根声明只观察附件成员/显隐结构，尺寸、resizePhase、Popup及面板动画依赖在SDK update的Scene.mount读取；不得为了复用闭包冻结这些实时布局输入。附件按当前ModelWindow/ModelPanelEntry对象复用内容函数并随成员退役清理，同ID新实例必须替换旧闭包；标题文本只投影所属记录并去重，modal/焦点/owner geometry按所属窗口派生。挂载只写实际改变的变换/显隐与父绑定，尺寸和SDK实体更替仍完整计算；Stage逐帧姿态、Main捕获/提交及真实commit保持。首开卡顿收益尚待用户手测，不据静态收窄认定性能通过，见[实施依据](../../../../../../../../../../docs/research/full-stage-frame-pipeline.md#单窗更新范围收窄的静态实施)。

- Full管理主面板、导航、侧栏、对话框及默认浮层共用窗口模块WorkspacePanelStyle.kt：普通组件调用workspacePanelBackground，自绘Canvas调用rememberWorkspacePanelBrush，不单独创建画刷或复制参数。背景alpha为230/255，三段冷灰渐变与固定细颗粒，仅背景透色；画刷按面板remember，不共享尺寸缓存。此为用户接受的低开销近似，不是实时背景模糊或系统Vibrant复刻；不增加背景采集、场景渲染、纹理/Surface、时钟或离屏pass，不改整组羽化/opacity。Shared继续走原生材质，普通应用正文保持原色。

- WorkspaceController.switchConfirmed在Main.immediate执行整笔窗口/Stage事务；环境预约的take/close及Entity.valid/destroy同属Main，调用方的finally也必须在Main，不因reserve内部曾切Main就认为返回后的线程已改变。文件读取和预载保留IO，取消和失败仍精确释放预约，不吞SDK线程错误。

- Full入口只预检并预约PassthroughBackdrop，保存场景在Stage内透视下异步校验/加载；EnvironmentPreparation只持有一份可被Stage消费的背景预约。PassthroughBackdrop以球形双面Portal和兄弟PortalWorld承接真实背景，Portal表面与目标世界都保持Stage单位变换；环境放入该世界，窗口与输入留在原owner。环境候选完成完整加载、计数、交互剥离、眼高及排序后零alpha挂载，再按显示帧渐显；不等首页GPU帧或以固定延时冒充加载完成。旧景先等待全部透视开口平滑收合并提交空遮罩，再渐隐到透视并保留到新景成功，部分显示候选取消后也先渐隐再释放；准备Mutex串行清理中的IO，Bundle与未接入对象按Main寿命释放，见[加载与透视过渡](../../../../../../../../../../docs/research/full-stage-environment-loading.md)。

- 环境作为工作区背景：窗口可见叶关闭深度写入，Live正文、附件及预览的深度读取依据物品与窗面关系由ModelWindowLayers决定，焦点和尺寸重建继续应用当前决定。窗口全部实际叶通过ModelWindowLayers共用正投影槽及子层序，不用跨过观察点的公共偏置；环境Model/Particle统一通过公开DrawOrderGroup及零透明参考Entity建立远于最大真实/虚拟窗口排序距离的参考，保留原组内顺序，原可见模型、材质深度和眼高补偿不动。参考节点由环境根销毁，注册随取消/换景/退出释放，安全余量足够时不逐帧写参考Transform；依据和未验边界见[环境层序](../../../../../../../../../../docs/research/full-stage-environment-layering.md)。

- 官方环境原始模型内部变换保持，观察原点通过环境专属外层Entity转为Stage定位基准：SpatialView接入后用本次首次有效真实placementPose、公开owner坐标转换冻结一次眼高，只平移环境Y；换景复用、暂停不跟头、下次Stage重新取样。未取得有效定位时等待，不硬编码1.6m或用整景包围盒最低点对齐；不改workspace owner或应用窗位置，不记录/保存实际眼高与位姿，具体依据见[环境高度](../../../../../../../../../../docs/research/full-stage-environment-placement.md)。

- 环境页继续复用不可关闭/最小化的常驻恢复面板及WorkspaceControls；首项内置透视经clearSelection取消候选/清除保存，渐隐环境但不重建Stage或设系统沉浸度0。当前Full保持Progressive100、原生0～100可调；锁定尝试已按用户要求停止，现要求虚拟回透视把系统当前比例设100%，但公开SDK缺少写入口，I09受限且未实现，当前仍保留此前系统比例。窗口层只消费固定描述和已核验文件，不联网/写偏好，不调用系统内部环境接口；只用环境父节点OpacityController渐变，Portal和应用UI不随应用过渡隐藏，原生0%仍影响全部Stage实体。加载或取消失败恢复保留旧景，保存失败沿来源语义明确提示未记忆；新景渐显完成且ticket匹配后才applied。Portal继续使用已确认的背景排序策略，Stage退出释放Portal、Mesh/Material及所有环境根；原Back/Shared退出事务保持，实验透视与最终层序/IBL待用户手测。

- 仅导航环境页底部提供「添加透视窗口」手势入口及 Stage 内稳定 ID 的管理列表，[局部透视窗](../../../../../../../../../../docs/design/FULL-SPACE-PASSTHROUGH-DEBUG.md)每次创建固定独立区域，首次测距确定完整开口后沿环境渐显从内部中心等比放大；无空间窗口控件、输入或碰撞。点列表条目短暂高亮其真实轮廓，选中后在全部透视窗口条目之后显示删除卡片，可独立删除；入场与删除共用按帧时钟的真实轮廓比例，删除从当前比例收合目标开口并释放资源，其他区域仍正常显示。手绘开口只允许一条完整的凸边界，单窗遮罩沿边界连续成环，多窗共用固定透视球与扣除开口并集的环境遮罩。完成或取消首次测距后停止网格扫描。环境存档记录已呈现且未删除开口的原点、方向、深度、角宽高与规范化多边形轮廓，背景切换期间临时收合不删除逻辑区域，新背景完全渐显后重新展开；导入期间另持有暂隐至模型及目标区域整体替换，使用原始深度及同一放大动画，同背景导入复用原加载实例播放背景过渡，未完成笔迹不保存，旧存档无开口字段按空列表恢复。

- 透视窗对小组件和内置桌子、黑板按实测平面逐片元裁剪；只有道具时也要生效。主 Stage 和 Portal 视觉副本使用同一覆盖数据，窗前不裁，边缘渐变。普通窗口和附属面板不参与；不以写全局深度或改碰撞、吸附实现视觉裁剪。

- 管理Stage中的窗口几何、GPU呈现、输入捕获、底部标题/细柄移动与四角缩放、附属面板及局部遮挡策略；窗口身份和Guest协议仍由既有窗口模型与LinuxSurfaceSink承担。
- ShellDesktop与类型化WindowMetadataStore属于host级纯数据；ShellSceneController拥有Stage编排，ShellFrameScheduler是Window/Region最终位姿唯一写者。FREEFORM/TILED/FOCUS只有一个活动拓扑，一窗唯一归属；普通activate/hover不导航或重排，无界确认点击仅更新选择，左右旋转/上下移动只能由明确导航命令发起，聚焦成员点击不重排任务。三态互转不调用销毁式Shared/Full切换；ACCESSORY与DESKTOP不同时驱动一窗。当前实现与目标差异见[实施映射](../../../../../../../../../../docs/design/SPATIAL-SHELL-IMPLEMENTATION.md)。
- 不启动第二个PRoot或Smithay，不创建PICO源窗口，不转发输入到LinuxContainerActivity；View位置保留原点后转换到identity owner，再执行完整平面逆变换。
- ModelHitPlanes统一管理实际Stage命中几何：按主体持久优先级及同组附属层序，从低优先级平面扣除投影覆盖区域；系统鼠标悬停平面与点击主体必须一致，不得点击后从B改派A或拦截B聚焦冒充原生命中。Host原Attachment代理enabled=false，业务/测量/记录保留且panelVisibility独立；实际命中实体只向自己的ComposeView运输事件，Linux走原sink，不调用performClick或创建全场输入盒。
- 部分命中区域沿原精确投影/凸差集裁剪，扇形三角化后以最长边高拆为两个直角三角形，复用Scene唯一凸三棱柱和成员私有碰撞叶池；拖动期间只更新正缩放/旋转/平移，不逐帧上传MeshResource或替换StaticMesh。实际射线先命中自己的碰撞叶，输入层只将该叶归一到同一注册主体，不能跨窗口改派；主体失活/注销/Scene关闭精确释放叶及共享资源。标题条已固定挂载，其显隐随Stage tick更新ECS可见性/opacity和真实命中，不进入ModelWindowLayout触发整组Attachment重组/布局。
- 可见交互叶节点及其局部薄平面热区具有碰撞；窗口放定后不持续朝向头显。遮挡目标分为面积阈值触发整窗渐变透明与低优先级前方对象遮住高优先级主体时的整组局部羽化，窗口/附属组件复用稳定family关系并排除组内遮挡；原生依据及未闭合输入见[固件静态分析](../../../../../../../../../../docs/research/full-stage-native-occlusion.md)。遮挡更新不得重建凸体、重复合成未变内容或通过清零计时绕过预算，未实现/未验不能标作原生1:1。
- 缩放逐显示帧只更新连续呈现草稿，正文渐隐为灰色半透明替身，松手提交一次最终尺寸，真实内容帧后恢复；无界整理按本次固定对角提供局部网格，连续草稿保留对角，拖动期间选择合法粗格目标并显示真实标题与像素，松手只Apply已显示的同一preview，随后由既有scheduler平滑归位曲面；未编辑轴与应用固定轴保持，聚焦不量化。管理尺寸由布局策略联合求宽高，角标/分隔条/按钮共用路径，不绕自由begin/end保存偏好或重复resize；不以时间、旧buffer或ACK代替commit。附属层保留退出生命周期、源坐标及稳定key，隐藏不留透明大盒。
- ShellInteraction只允许正文、滚动、窗口Frame或区域Frame的单一捕获，固定owner/window/pointer；refresh必须显式传入并严格匹配三者，时钟单独采样，禁止将pointerId传作nowNanos。触控板换指保留租期pointer。显式新源选择先取消旧操作，Hover不抢占。终态、失焦、暂停、移除、模式切换及30秒无所属输入租期统一清理；租期不是手部跟踪丢失检测时延。桌面临界阻尼从当前显示值与速度重定向，直接租期使旧epoch失效；暂停冻结时钟，减少动效不绕过真实内容首帧。
- HostContentSessions拥有业务状态，ModelWindow只拥有本次呈现；park释放实际Entity、Surface、组合、命中、遮挡与绘制租约，不关闭Guest、不清元数据或会话。恢复创建同WindowId的新实例，真实关窗才删除业务。驻留帧循环只遍历实际端点，普通隐藏warm至多两个；捕获、模态/IME、Guest拖放、内容准备、运动、截图与播放媒体按真实保护原因保留。
- 成员默认可拖动改布局和角落缩放，无arranging开关或selected曝光前置；选中不常显边框/四角，鼠标接近只显示实际一个角，抓取后沿既有灰色替身/吸附/真实首帧路径。操作面板只有四方向，上移NEXT_CONTEXT/下移PREVIOUS_CONTEXT，不能恢复旧成员树、手动步进、总览/居中与编辑开关。
- 组件kind/role统一解析绘制、输入和资源曝光；管理成员复用公共底栏/四角，但退出旧自由操控驱动及重复热点，编辑态尺寸交管理布局。菜单与操作分开，菜单在所属底栏下方，右侧仅紧凑导航；菜单/导航/区域抓手独立认证自身像素，不借当前应用焦点或普通Linux文本输入enable门控纯位姿移动。永久DRAG身份、按钮非重叠命中和单层胶囊保留，创建时固定附件几何不因角色切换拉伸；必要面板按真实最终包络占位。
- 常驻工作台复用普通ModelWindow/Host栅格/Frame/toolbar与真实尺寸提交，只保留UI多选，不伪造业务记录；persistent角色不允许关闭/最小化。全局切模式、显式建任务和合并到任务保持不同命令，同模式SwitchMode仍不改变拓扑。
- ShellFrozenFrames拥有冻结事务与独立GPU图像租约；Host共享记录仍属Main，Guest复制只在既有渲染线程从认证FBO之后进行，不改原L1导入。GPU完成与frame-commit/消费栅栏分开；不以CPU读回或实时材质冒充冻结。低清缓存与全尺寸过渡分别有界，预约值不当作实际vendor内存；缓存不订阅源更新，迟到代际、关闭/取消/Stage退出精确退役，失败不发布新拓扑。运动复用统一调度器，缩略图不是正文就绪或业务输入端点。
- 窗口控制仅接受真实DirectPinch/GazePinch/RayBasedPinch及鼠标Pointer；Poke/Unknown不抓取，正文触碰保持。近手确认即通过原捕获启动，所属position3D增量推进，Final pass配对Up/Cancel；SDK远距拖动回调不重复驱动/终止近手操作，不用HandProximity/gaze/关节距离猜确认，不新增时钟或第二捕获。Frame/区域/分隔仅有局部厚度容错，命中不跨主体改派。原四边MOVE控制和命中矩形/实体、FREE_FRAME曝光与近手发现全部删除；空白外围无交互，只有标题/细柄和四角沿原几何、反馈及捕获工作。
- 默认完成静态检查、Debug构建和安装，再交用户手动启动和测试；安装带--no-launch，不自动启动或执行动态测试，具体按根目录第4.1节。实体注视、命中、遮挡和生命周期由用户手测，未验不标通过。

- 鼠标真实Move只保存最新绝对点，已有显示循环逐帧推进ModelSpatialDrag跟随；同帧显示只消费最新点，输入间隙沿最后目标收敛，不外推指针或伪造系统事件。真实包按uptimeMillis采样下一步速度，复用当前显示的纠正目标/锚点，不另维持滞后位置；同时间同位置去重、同毫秒不同末点替换快照、旧包拒绝，补间不覆盖快照，UP不重算移动速度且End不按包年龄衰减，仅补尚未显示的真实Move，随后按原生门槛及显示帧积分；实际显示root步长进入原生float epsilon、取消/暂停及滚轮清理旧速度。释放速度/年龄、取消、停止原因只在系统Trace开启时记有界计数，不记录位置或正文。SDK鼠标回调在转换与遮挡失效前返回，只维护生命周期/消费，不叠同包delta；空间手势保留独立径向适配。原生跟随系数保持0.3，鼠标按显示帧适配、眼手按原事件推进、PLANAR抓取锚点及角度权重朝向，释放速度2～20m/s触发逐显示帧0.9衰减，低于0.01m/s停止，不拉回旧目标；取消/暂停/最小化停止惯性。不加55ms显示滤波、不锁窗口中心半径；只有缩放用按下延展平面。临时指针无碰撞，退出恢复系统指针，不创建全场命中盒；鼠标事件来源与节奏边界见[鼠标依据](../../../../../../../../../../docs/research/full-stage-mouse-native-motion.md)。
- Host正文AttachmentPanel保持稳定key并用自适应尺寸，Compose声明最终内容尺寸；构造size只在SDK首次创建生效，最大2048dp。Host在原Compose宿主内以GraphicsLayer记录实际正文，在最终硬件Canvas离屏层施加DstOut后提交到SurfaceRenderTexture，整体alpha只由独立可见叶OpacityController承担，以独立Stage VideoMaterial显示，SDK原附件负责尺寸/布局及真实组件内容，输入由实际Stage命中实体交给所属UI；不依赖代理opacity或系统ignoreFeathering旗标修深度。帧确认关联彩色GPU Surface的真实frame-commit和正文draw尺寸/revision/ticket，不能用空Stage ViewRoot帧代替。正文不按尺寸更换Attachment key或重建业务组合。

- Host逻辑geometry与栅格contentGeometry分开；按实际Stage像素预算等比收敛栅格，保留精确物理宽高，正文/附属面板同步LocalDensity，输入、Popup与SDK挂载消费对应像素变换。缩放不重建业务正文或播放器解码buffer；GPU读回仅供用户显式窗口截图及Debug取证，不作为常规呈现路径。

- 遮挡统一由ModelOcclusionRegistry注册稳定key/family/parent及caster/receiver能力；同family不生成关系，退役句柄不得删除同key新实例。按显示帧合并几何/成员/主体优先级/观察点变更后的最新请求，变更后保留30显示帧更新窗口，后台用等价二维截面判定前后投影重叠，只有多来源整窗面积并集用32×18有界栅格，结果核对身份、版本和持久priority；整窗35%/30%滞回、0.5目标及720ms曲线，同一来源family共享256×224 GPU轮廓遮罩，按普通固件十二方向4～28纹素扩边、纵横原43点权重/21半径模糊，弃用单圆及圆预算合并。羽化图像不作为命中遮罩，真实命中另按统一优先级做几何差集；Host局部DstOut必须隔离在离屏层。
- 拖动目标及惯性位置保持.45～15m；惯性触界仅消除指向禁区的法向速度、保留切向继续逐帧衰减，完全阻塞或低于.01m/s才停止，不能因位置裁剪全速清零或重新套2m/s释放门槛。这是产品硬界适配，不宣称等同固件软边界回归；移动柄按住时滚轮可调整距离，正文滚动不接管。未保存位置的普通新窗按WorldSpace普通默认沿有效HMD完整前向1.75m生成，朝向复用原生pitch/roll角度权重；首页复用Shared880×600dp规格，默认物理宽高由公开像素米制差分及S(1.75)决定，不统一1.2m宽。首页与控制面板按[产品§2.1](../../../../../../../../../../docs/design/SPATIAL-DESKTOP.md#21-full-space首页与控制面板的初始位置)使用场景固定轴和environmentEyeHeight，首页及控制面板不随进场创建，展开导航独立入口按需创建或呼回，控制面板可再次收起；首次创建的固定位置与主动呼回分离，普通Placement继续恢复，有效场景眼高前不挂载导航，放定后不跟头移动；依据见[默认生成规则](../../../../../../../../../../docs/research/full-stage-initial-placement.md)。

- 关系记录区分真正的occluder/occluded和效果affected；高优先级后方窗被遮住时羽化整个低优先级前方主体，不以物理接触为门槛。每个接收成员按完整透视变换采样同一caster轮廓。柄/角标使用对应物理足迹的有界GPU栅格，碰撞owner稳定，hover只改独立视觉；VISUAL_ONLY退役碰撞但保留TITLE显示父实体。自由frame的已提交几何、控件自身commit及BODY新帧分别认证，失败目标只由新明确请求取代；迟到handle不点亮新端点。灰色缩放预览前移且不深度测试，frameReady不得提前隐藏busy预览。
- 距离尺寸补偿使用恢复的WorldSpace窗口曲线(.8×max(d,.5)+.1)，除以同一生成基准曲线值，以独立root统一scale应用；正配置系数在比例中相消，产品保留15m上限，不重设抓取基准或累乘倍率。缩放事务冻结补偿，buffer/Host测量尺寸不随距离重建；Placement保存基准与已应用scale。

- 空间拖柄由 SDK 抓点提供方向、同源拖动手位提供远捏深度；物品按下时的指针位姿不进入手距增益，首个拖动手位及跟踪恢复时只建立径向基准。已按起拖包的绝对坐标定位时不再叠加同包的角向位移。直接捏取只消费一次接触点位移。鼠标普通横移只取真实光线的方向，不用新命中表面的深度；滚轮负责显式远近。普通 PLANAR 以平滑抓点加缩放后的初始偏移定位根；转向不另算位移。默认参数、系统底柄归属与产品硬边界差异见[真实消费者](../../../../../../../../../../docs/research/full-stage-native-motion.md)。

- ModelContourRenderer只有串行离屏GPU队列，源轮廓、扩边、V/H模糊明确分pass，三张scratch复用，已发布HardwareBuffer不可变且等待真实SyncFence；不回读/CPU上传像素、不重复模糊同caster、不重合成Guest。Linux经v5 onFeatherContours传共享caster代际、完整投影矩阵、新旧GPU引用、初始进度和精确目标身份，每侧超过三个来源才完整GPU聚合，onFeatherBlend只更新进度，Host离屏层DstOut后用独立Stage材质显示，移除internal ignoreFeathering适配器，不反射隐藏Android接口/直调固件ABI。系统真实FOV、alpha孔洞、AGSL/硬件导入和性能未验不得标1:1，见[当前边界](../../../../../../../../../../docs/research/full-stage-contour-feather.md)。 接收者与过渡快照仅复用ModelMaskShader程序owner，仍逐次全量绑定纹理/矩阵/uniform；缓存按实际接收者prune和关闭释放，不跳过评估或恢复旧独立fence线程。 相邻模糊权重仅在两纹素都有效时线性合并，边缘逐点补零，中心/±21尾项和横向pow保持；扩边仍NEAREST，仅模糊LINEAR。中间模糊G因所有当前接收者只读R才省略，不能删除扩边深度搜索或移用于原生深度接口；FP16舍入及设备收益未验不得标逐位一致。

- ModelHostRaster正文/按钮/业务附件的显示叶直接归Stage owner；底条标题显示叶归永久拖动owner，使用该父空间同步SDK附件完整位姿，仍位于SDK代理RenderGroup之外。标题解绑定先移回Stage owner再销毁窗口根，继承family透明度只乘一次；其它显示叶照旧逐帧同步完整位姿；窗口家族的Live Surface及控制叶由ModelWindowLayers同步深度读取资格。SDK附件保留测量/业务且不重复绘制彩色UI，代理命中停用，实际Stage碰撞决定目标；Video显示叶及无输入的实时视觉过渡叶用公开SortAsUIElementComponent统一排序，尺寸目标替换同步refresh过渡组件，源销毁前注销子叶；环境另由背景绘制组参考处理。保留业务drawWithContent捕获和原Compose宿主，效果状态在Stage帧单独消费、初始捕获withoutReadObservation隔离效果依赖，源内容只由真实draw及显式GPU生产者失效；复制Density/方向而不持有DrawScope，最新内容/效果请求先合并再录制最终节点。GraphicsLayer及其共享子树的记录、提交、节点退役和renderer销毁同属Main，不再创建host-raster工作线程；每面板一项执行/一项最新待帧，真实commit和当前根保留不变，不能把单独队列的串行当作跨线程共享安全。动画覆盖、主线程syncAndDraw成本及原生崩溃恢复待用户确认，未验不得标性能通过；尺寸旧目标延后两显示帧释放，GPU帧确认必须关联目标实例/revision/ticket；开销、输入与像素未验不能标通过，见[当前修订](../../../../../../../../../../docs/research/full-stage-eight-frame-host.md)。

- HardwareRenderer的当前root不能在其自身commit后清空，后继root提交后只清理旧root，异常不得discard仍被持有的节点；销毁renderer后释放保留根。TextureView等GPU内容生产者用LocalModelHostFrameRequest使所属业务捕获失效，不按固定频率轮询、不CPU读回；最新公共路径及固定SDK输入适配器边界见[当前修订](../../../../../../../../../../docs/research/full-stage-priority-input-host.md)。

- Host空间输入统一使用公开detectSpatialPointerEvent(null)的SpatialPointerInfo，按真实targetedEntity/pressed/view-local坐标路由；首次已按住样本亦可Down，捕获后Up不依赖目标、HMD或坐标，Cancel不得转为点击，Final pass补齐终态。鼠标hover/滚动独立使用实际Scene射线；不得再以getRuntimeDragData、视觉注视点或跨modifier遗留布尔决定pinch。所有权统一由ShellInteraction仲裁，暂停/退役/源切换保留取消。

- 命中平面直接采用ModelHitPlanes的完整成员/优先级/观察点/几何快照，不保留旧family显式失效、geometryRevision或第二套碰撞缓存。部分区域以Scene共享凸三棱柱和成员私有实例池承接，动态仅更新实例变换；真实射线命中的叶只归一到自己的注册主体，所有输入入口都须经过canonical。GPU遮挡失效与碰撞快照独立，不以降低精度/频率或动态上传Mesh冒充优化。
- 注视光标设置仅控制无碰撞视觉叶，滑窗只接受新鲜授权样本，不让显示帧重复读值增加稳定置信；240ms窗口、160ms停留、角度噪声/漂移门限及临界阻尼可调，不进入点击链。黑点/白边/小光晕保留在原注视光标平面纹理内绘制。Full窗口网格圈、点阵及最外层边线/高亮已删除，不恢复专用画笔、轮廓、视觉跟随、纹理预备或Debug外观入口。四角与底栏共用原50mm定位基准；连续HandTrackingProvider仍仅取真实掌心/食指尖，150ms内样本按物理9.5cm换算局部尺度，暂停/关闭解除监听，重新订阅隔离旧回调，不记录手眼位姿。无界缩放辅助网格与落点参考框保留。

- Full导航按SDK原生TopFront/TopCenter/-88dp定位，固定最大画布内裁剪和alpha展开；选中项采用fillPrimary/labelPrimaryLight，不能由父正文固定深色覆盖前景。原空间RenderNode的hover不会自动进入独立栅格，实际命中叶只向自己的UI发布局部鼠标位置，区域派生状态驱动可录制高亮，退出和隐藏清理。

- 独立栅格不能直接消费纯Vibrant角色。Full控件通过workspaceComponentColors读取SDK defaultColorScheme的二维色值并传组件colors/Canvas，保留全局PicoTheme/LocalColorScheme及VibrantConfiguration。ModelRasterScope统一指针和帧请求，不能覆盖业务前景或字体；ModelPresentationFrame按客户端动效值请求所属纹理捕获，视频生产者显式通知；通用内部图层更新覆盖仍开放。输入、原点与清焦保留原Compose宿主，不全场轮询或重建Surface。路线评估及未验同步开销见[帧管线](../../../../../../../../../../docs/research/full-stage-frame-pipeline.md)。hover范围用未裁剪位置与实际size，并接受SOURCE_MOUSE/HOVER及Pointer交互元数据，不能因此改派窗口。

- 被动鼠标hover从现有Stage Window回调在Compose命中路径过滤前接收，只运输实际entityUUID到自身UI；锁定SDK适配器读取元数据，window坐标走Global、Compose modifier走Local。不存在事件包时不能假造成功，不读取未通知客户端的眼手hover。模式按钮仅首页可见，返回退出监听仍保持组合。Shared系统玻璃与Full固定底板/纹理不是同一种材质，正文外观一致性未验不能标完成。

- 使用锁定SDK的Kotlin内部符号时，必须静态核对实际APK中的类和成员为JVM可访问；INVISIBLE_MEMBER/INVISIBLE_REFERENCE不能改变package-private/private访问权限。不得跨包构造PointerInputChangeEventProducer或通过lazy/捕获LinkageError延后、掩盖非法访问，hover运输只建立元数据封装，不另起手势识别器。

- Full现用Button/IconButton/Switch/Checkbox/Slider统一经过WorkspaceControls委托SDK，按字段解析纯Vibrant、保留明确RGBA并终止无效Vibrant标记；Shared保留原颜色。不得在新业务调用绕开此入口而重复遗漏未选中、禁用或高亮字段；自有可交互表面也使用可录制反馈，不重复添加内置控件的native hover。

- 被动鼠标同时接受明确Pointer的HOVER及无按键MOVE，touch/generic共用原生实体或公共Scene.rayCast的同一真实碰撞；Linux纯移动走原sink，不发按钮或提升焦点。授权眼动只接受本次STARTED/SUPPORTED真实回调，250ms无新样本清除视觉点；可驱动Host局部反馈与无碰撞内容注视点，不模拟点击或聚焦。暂停/无权限/隐藏/退役解除监听并清理，不保存或记录头眼位姿，不因注视目标退役取消另一窗鼠标捕获。

- SDK的interaction/error/alert/passable可为Display P3，Vibrant编码只接受sRGB。颜色适配仅对已编码的sRGB去Vibrant，纯Vibrant按字段回退，普通及广色域保留原值；不对所有RGBA无条件withVibrant(None)，不以异常捕获或强制缩色域修参数契约。

- Full输入模式以目标固件Settings.Global的spatial_interaction_model及ContentObserver为权威：3为gaze_pinch眼手，6为mouse；仅眼手模式允许获权注视。系统模式已知时优先于事件来源锁存，切回眼手由通知开启提供者，无需点击；鼠标/其它/未知模式禁止底条、正文和导航注视，鼠标模式停止眼动采样并立即清除纯注视展开及其保持计时。未知/缺失/拒读不开放注视，普通事件仍可路由；只读模式，不写系统设置、不按鼠标静止或眼睛位置猜模式。暂停/退出移除观察者及眼动监听，恢复先读当前模式；位姿不记录或持久化，捕获不能被另一路悬停抢占。Button/IconButton的Full反馈沿原native clickable、Shape及LocalIndication绘制。

- 鼠标hover保存最后有效局部位置及所属设备/指针，静止不超时清除；非所属退出、非鼠标被动流及Window已处理的重复/旧Stage包不能终止它。来源须为Compose可观察状态；Stage被动命中与Window共用真实碰撞查询，真正移出、切换来源、隐藏/销毁/暂停仍清理，不能周期伪造MOVE或轮询重绘维持高亮。

- Window.Callback与Compose路径的HOVER_EXIT均不是Stage语义鼠标离开的充分证据；所属指针按有效真实射线确认，仍命中原可交互叶或同窗已展开标题覆盖域时只保留/更新接近，不生成新UI Enter。展开标题替换原边缘碰撞及标题/按钮间交接不撤销接近；真正离开、阻挡、退役、暂停与失焦仍清理。Window已观察的被动包无论是否由二维UI消费都登记设备/指针/source/time，同时间戳局部Exit不得覆盖，更新包仍接受。有效换目标先结束旧UI悬停，新目标像素运输失败不阻断真实位置更新；退化空间包不伪造离开，全局取消仍清接近缓存。

- Window/Stage共用普通自由窗标题/细柄的已确认左键与原局部抓点。滚轮按Swan 6.3鼠标射线深度输入，角变化和滚轮合成一个三维抓点目标，每帧复用普通拖动的0.3权重跟随，再由局部抓点反算窗位姿。使用0.45～15米公共自由窗中心限值和原距离尺寸曲线；纯滚轮固定抓点方向。Window屏幕坐标和Stage局部样本统一到Stage。普通滚轮包的命中坐标不驱动横移；已取消原生接触后的同设备滚轮可携带光标方向，呈现前只消费最新样本，独立运动优先，首次只建立方向基准。接触已提供相对移动后，零轴位置不再改写方向；真实相对量为主位移，即时光标射线在本包相对角步长内修正；取消后的无轴位置样本从首样本建立基准，比较同一显示深度下的光学方向。详见[固件依据](../../../../../../../../../../docs/research/full-stage-mouse-native-motion.md#swan-630鼠标拖拽与滚轮合成)。

- 输入取消、hover退出先解除所属状态再调用View；事件由取出它的清理操作独占回收，嵌套发送恢复外层dispatching。Up在onClick前释放捕获，不能在回调退役后恢复旧hover；绘制节点脱离后不invalidateDraw，不通过吞异常掩盖生命周期错误。

- 场景注册不是进入就绪：本次STARTED/SUPPORTED真实HMD回调及导航球定位、导航栅格真实GPU首帧完成后才markReady，暂停/解绑撤销。定位不得用绝对头显高度猜测有效性；追踪回调只写本会话volatile样本，主线程tick改Entity，暂停移除监听并隔离迟到样本。Shared入口在整个事务成功前保留，失败关闭本次Stage；已就绪时不重复openStage，首次眼动授权在导航就绪及切换完成后请求。

- PICO键盘触控板优先识别TWO_FINGER_SWIPE或gesture距离/比例轴，按device/pointer/downTime固定初始真实命中目标，零轴DOWN/UP/CANCEL不转点击；处理全部历史采样，退役/暂停清理。Linux复用decodePointerAxis及触控板速度设置，以FINGER和独立axis帧发送；Host按自身栅格比例和ViewConfiguration系数换算为本地滚动事件。普通滚轮刻度路径保留，不把距离像素乘8当刻度，也不以整张Stage视口尺寸缩小窗口滚动。

- 底部细柄默认可见，细柄中心与展开条中心共用原50mm基准，显示/热区/附件一同移动，当前来源鼠标/授权视线接近展开单一标题条，沿WorkspaceControls使用后退/最小化/置顶/关闭；标题及左右按钮用三个互不重叠的稳定面板；展开条完整覆盖域统一优先于同窗角标的发现、命中与显示，窄窗不例外；中央DRAG与标题显示/接近投影共用前移8mm平面，按钮区只保持展开不转成拖动；细柄、过渡态及标题共用同一个永久原生DRAG owner，标题GPU叶和细柄叶归该owner且不另建标题碰撞/二维运输；只交叉淡化视觉叶，owner保持可见后代及固定输入身份，不给owner施加原生hover缩放，眼手/鼠标共用ModelSpatialDrag。展开保持只认底条捕获或窗口拖动，不把首页导航/正文点击当作底条操作；鼠标和眼手统一320ms展开/140ms收起，离开100ms后收起；鼠标发现边距4mm，眼手25mm。原生DOWN时已开始展开的条收敛到完整展开、未展开细柄保持完整收起，HELD/拖动及底条按钮捕获只锁定端点，不冻结半展开混合相位；UP/取消后从端点续播，失焦/隐藏/销毁释放按下锁。标题实际GPU帧未就绪保留细柄视觉，解绑先移走显示叶再销毁根。隐藏条停用实际显示与碰撞，展开不反复创建GPU资源。仅系统眼手模式使用授权EyeTrackingProvider真实样本逐帧驱动注视，统一展开曲线且无点击/停留门槛；底条、普通控件与角标共用模式门控，禁止鼠标模式例外。离开眼手立即清除纯注视展开/保持并停止采样，失权/暂停/退出清理样本。置顶family与全部附件退出羽化/整窗半透明评估，既不发送也不接收；切换时清除相关旧遮罩和过渡，普通family效果保持。ModelWindowStack/ModelWindowLayers使普通与置顶全部实际叶共用正投影槽，起点2R+2+S、family间距8R+4+2S，过渡叶占半槽；相邻子层的偏置间隔包含其中心距离的两倍。R为当前叶最大中心距离，S为各组最大子层跨度，不用欧氏抵消或指数递减槽，真实位姿不变，环境同帧参考最大槽。聚焦管理成员或区域时，全部管理成员/区域控制作为临时前景组，绘制/命中/遮挡共同置于其它自由窗前；离开该交互焦点恢复原层序，不写持久pin。其余情境默认置顶在前；普通窗必须同时近至少0.8米且距离不超过置顶60%才获例外，差不足0.55米或超过70%退出，只连续跨过符合条件的置顶层，不跨受保护层。多个置顶仍按最近聚焦，普通层带保留真实远近/原羽化。交换保留base层，以共享原GPU网格/材质的无输入视觉子叶320ms渐显，完成才提交，反向连续；不再降低整个新置顶family透明度而漏出普通背景，不额外创建Surface/Guest。命中在50%贡献切换层带，普通同带保留原优先级差集，捕获不改派。隐藏/退出清理过渡，源销毁前释放视觉子叶，重建刷新其资源引用，标志仍随Placement恢复；规则和待验范围见[窗口层序](../../../../../../../../../../docs/research/full-stage-window-stacking.md)。

- ModelFeatherMask持有去重来源图像租约，当前/旧态、在途快照及聚合raster分别配对retain/close；等价新描述释放新租约而复用旧态，不让Compose结构相等策略保留已释放的旧对象。Native只使用进程内单调资源代际，不以指针或日志作身份；生命周期/新旧过渡仍须用户手测。当前四pass/fence与整窗效果输出仍存在，不能称最终Stage材质已接入。

- 首次羽化准备复用既有Stage tick，Scene共享最多16个禁用碰撞备用叶，空闲帧每帧补1个；共享遮罩每次只做1个GPU pass，与真实评估共用在途Job，不能仅凭串行executor允许协程交错scratch。Host每原目标最多3次中性实际合成及3种常用程序，不创建新Surface、不发业务首帧回调、不覆盖真实效果，GraphicsLayer仍属Main。暂停/捕获/拖动/惯性/缩放及羽化或标题条动画期间不追加准备，超容量继续真实按需处理，准备失败不得阻止显示/输入；未手测不能标首用性能通过。

- 标题条三个分区按实际ModelWindow及稳定key直接声明，创建时固定owner；只复用所属窗口内容函数，不借用未分配标题宿主或等待其它分区提交后才建立UI。不得清空已有Source/framed后依赖隐藏UI自行补绘；实际首帧未就绪仍保留细柄，但不能以预热帧伪造就绪。Scene仅准备最多三套未分配控制目标，借出后独占，正文/控制Mesh仍共享。
- 当前无界工作区全部非用户最小化成员保持真实正文，后台工作区和聚焦任务架另按驻留规则管理，不恢复无界带回卡。区域共享条保持中央阅读参考；无界成员按各层独立轨迹和统一行俯仰放置；完整球面投影及整片/逐行曲面网格已撤销。标题移动显示灰色落位面，缩放只显示固定对角局部平面网格，辅助视觉均无输入。落点复用公共半透明灰色平面，按真实候选正文位姿与尺寸显示；是否暂隐邻窗只看本次候选是否改变真实内容尺寸，不最小化、不停放或退役Surface。取消/替换从当前呈现返回已提交计划，应用从当前预览接续，不提前修改归属/真实尺寸；尺寸首帧仍走原ModelWindow事务，不以线框显示冒充正文就绪，灰面标签预算独立于低清冻结。

- 正文/Host共享单位显示Mesh，只在独立无输入显示子叶施加目标宽高；命中、遮挡、resize偏移保持原米制父坐标。显示排序/交叠在该子叶使用单位几何，不能再乘原宽高；Target不得关闭Scene借用Mesh。资源复用必须保留真实像素及两代Surface验证，不能只凭绑定与编译认定通过。
- Full翻译从业务窗侧边工具栏及原TranslationWindow快捷键委托打开，复用同一会话和按压所有权；原生编辑器获得焦点后仍须向原Guest交付已按键的Up。附属面板声明实际高度和宽度、按真实测量一次性分离，独立窗不保留源窗关系；源窗移动、隐藏和关闭均不影响独立窗。Stage退役只forgetEndpoint，不release仍存活窗口的ViewModelStore，窗口真正关闭才释放会话；独立正文不显示额外顶部框或策略控件。完整截图/OCR路径不因翻译入口可用而自动算通过。

- Host编辑会话已提升至窗口模块公共HostTextInput/HostEditorContext，Full通过ModelEditorContent传入真实来源附件坐标与请求帧回调；Shared使用同一端点，不再维护Stage专属输入实现。Stage保持自己的实际焦点与平台会话拦截所有权，Shared不得接管其拦截；原GPU/附件命中、单会话及键盘模式语义保持，公共提取不构成Full设备验收通过。

- 无界标题移动抓取即以纯视觉来源快照显示灰色落位面，无候选也保留；合法候选交给同一Stage落位面，来源快照不创建提交事务。跨行从起点累计原始Stage位移后按各轨道真实剖面选接收行，不从已投影显示位置反推下一包输入；再用接收行局部高度和横向焦点插入独立列，复用Move/keepViewport及原尺寸交接。用户已撤销球面，使用ShellTrackLayout/State和所属层投影，不恢复共同球面函数、球面专用比例或曲面参考Mesh；ShellPlanarGrid及ShellResizeGridPresentation仅承担固定对角平面缩放网格。同序成员的尺寸/包络变化在完整求解和连续预览中共同换算阅读位置，原中央阅读列保持正向；geometrySource保留已提交阅读依据，reuseGeometry只禁止旧槽位复用，不能因缓存失效丢掉阅读坐标。只为实际展开成员预挂载无输入框，不唤醒后台窗口；捕获/终态/退出/退役精确清理来源反馈、Mesh及租约。

- 无界纵向使用DesktopPreferences.verticalBendDegrees（默认10°，菜单加减号10°～30°、每次5°），水平投影保持。ShellTrackLayout以相对行号乘偏角并从连接边界递推，原前向/有限/75°规则保留。真实正文和控件只在0/+1层；-1/+2存在时ShellRowHints仅在最近边界显示低矮无输入GPU条，更远层无呈现。提示没有窗口身份、Surface、附件或碰撞，不唤醒隐藏应用，公共scheduler与背景排序管理位姿/层序，资源固定且Stage关闭精确释放。偏角加减号复用Configure/Apply及持久偏好，点按保存；调参不隐式Reveal选中侧窗。

- Tiled活动行换层不等离场先淡出才publish；coordinator仍保留原真实内容/尺寸/版本/捕获/模态检查。轨道动画成员包括实际离场者，ShellTrackMember的起始/目标alpha与位姿共享progress，不能逐帧强制alpha=1。新恢复端点在ModelWindow构造、FrameScheduler绑定及启用root之前都保持透明并设置起点；按稳定行ID对齐正在呈现的剖面和边缘空行，快速反向从实际姿态/alpha接续。完全透明且运动结束后，每个空闲显示帧最多一次minimize或park；保护原因仍更新，geometryDirty保留至运动结束再重排，禁止用真隐藏或整批资源退役阻塞滑动。

- 区域共享条及menu/operations按模式固定名义高度（无界轨道0.96m、聚焦1.05m）锚在中央参考下方，不从活动成员、轨道剖面或空态计算位置；只随明确距离参考更新。区域启用时登记一次优先级，不逐帧promote或无条件追加绘制栈顶。activateTarget先更新临时管理前景组，再提升实际窗口/区域目标，避免自由焦点留在旧组之下；普通深度、pin及距离例外、共同绘制/羽化/命中规则保持。

- 创建多轨或首次填充空轨道采用实际列序中间的可见窗，显式居中对准正文中心；已有轨道普通加入保留中央窗。结构插列及重排通过旧阅读窗口的稳定身份换算focusU。鼠标抓取无界标题后Window全局元数据继续送原managedPointer累计器，使用同一MotionEventAdapter及既有Global→owner变换，同包Stage移动不重复累加；不另起识别器、不消费或伪造原SDK捕获/Up/Cancel。跨轨仍经Move/keepViewport提交，非展开接收行也可显示共用的无输入灰色落位面，落点立即呈现；只有活跃反馈临时排在正文前，不恢复区域永久置顶、不唤醒整行或改变0/+1正文策略。

- 无界拖动接收不能只查现有workspace。shellTiledDragTracks在抓取时以原ShellTrackLayout生成最上/最下边界之外的相邻轨道，ShellTiledRowTarget区分真实行与待创建新行，不用临时workspace ID。ShellTrackHit共用泛型有限轨道选取，NewRow经WorkspaceEdge→Move预览/提交创建真实行，keepViewport按稳定边界身份保留上/下插入顺序和原活动行，只允许保留活动空行；已有行仍Insert，不新增重叠行。取消不创建已提交行，共用灰色落位面显示真实候选位置，最终0/+1正文策略与其它原校验保持。

- 原成员离开无界来源行（跨已有/新行、Remove、关闭重排）时，ShellTilingLayout按旧阅读位置选择最近未最小化的剩余成员并对齐新列弧距，等距优先右侧；原中央列存活则保持，仅余一列必定居中。不再对被移走列的空阅读位置外推/插值。预览/Apply/取消共用原计划链，空行、接收行、活动行及其它校验/显示策略保持。

- 同行拖动以起拖时可见列中心决定插入缝，覆盖列间和两侧。Workspace.index使用移除被拖列后的索引，经Move及keepViewport预览和提交，同行复用原ShellColumn。普通插列保留原阅读窗口。中央、左、右的分界来自起拖时原中央窗的实际正文边缘。中央覆盖占优才设置Workspace.centerOnDrop并请求ShellNavigation.center，中央候选在覆盖接近时保留迟滞。成员用同一轨道上的正文横向投影，自由窗用已有眼位等面积射线采样，预览位姿与selected不参与基线。ModelContainerPolicy从实际状态派生控制、自由窗和成员的层序。隐藏目标立即停用family发送遮挡，入场alpha到1才恢复，同一priority revision隔离异步旧评估。

- 按下冻结原导航由ShellPressMotion按实际ShellInteraction.Capture对象消费一次，静止初按也必须记住；同捕获HELD/MOVE不能冻结随后启动的预览。相同设备/指针的下一次真实捕获仍是新按下，不靠空闲帧/超时重置；无关窗口关闭不得重置当前接触。冻结原导航用既有scheduler acquire/presentDirect精确停在当前呈现点，再沿原alpha通道收敛，不能用会被Stage动效偏好覆盖的reduced=true批次冒充冻结。保留同候选不重复提交，不按帧重下发计划或伪造MOVE修补预览。

- 每列持有一个ShellSlot，窗口独立拥有整数宽高与锁定。ROW_HEIGHT为11可见格/22基础格，ShellTrackLayout另留外置控件空间。完整布局和连续预览按真实尺寸与附件计算包络、层内居中及邻列间距。跨行、移出、关闭保留其它成员跨度。
- publish接收匹配transitionId的已Apply DragFeedback时，将continuingPreview传给shellRowFocusChange，不从旧focus重建submitRow；保持原逐窗轨迹/目标/速度，完成的让位不重播，被拖窗只从当前实位落到目标。非预览导航仍共享行标量；原真实内容/尺寸/首帧、版本和捕获检查不能跳过。

- Resize、Move、记忆恢复和Debug消费同一ShellSlot。Debug desktopSchemaVersion=3在每个列对象直接给出windowId、widthCells及heightCells。

- Full自有键盘按用户最新要求作为置顶family：主体/横柄共享pin，ModelWindowStack与ModelOcclusionRegistry同时登记，退出双向羽化及整窗半透明，命中复用公共置顶层序/距离例外，不另做永久最前排序。键盘拖动/滚轮/惯性最大中心距离为ModelWindowPlacement.DISTANCE_M减0.5米（当前1.25米），0.3米近端、0.9米首次打开及原距离补偿/等距召回保持；普通窗边界不改。

- 直接拖动的临时呈现位姿不等于计划目标。Scene.execute(fromDrag)将当前spanEdit/grabbed窗口作为frameGestureOwner传入控制器并合入候选affected，不作geometry invalidated或真实resize依据。只有仍可交互且有目标位姿的手势主窗可以在附加模态窗口打开时提交，受影响的其它窗口和独立从属窗口保持原限制；即使拖放目标仍是原列，也必须在释放DIRECT后经原coordinator/publish/scheduler回位。Apply复用同一候选，不在松手重新求落点或另建归位动画，未变化邻窗不扩大呈现集合，非拖动调用保持原布局差异优化；原捕获/模态/版本/内容首帧条件保持。

- 自由穹幕移动/缩放的模拟窗口只有曲面四边，无填充/Surface/输入，使用同一候选m×n区域，最终正文仍是拟合平面。CANOPY拖角复用SpanEdit租约、灰色草稿、对角固定和真实首帧交接，不再并行走连续原生resize；容器仅使用普通窗口添加流程。

- Full附属翻译按[修订Plan](../../../../../../../../../../docs/progress/FULL-TRANSLATION-PANEL-PLAN.md)统一320×600dp初始尺寸、左边20°折角、展开不随焦点/选中隐藏，沿ShellWindowFrame仅右上/右下两个外角缩放，左边固定、上下对称且CenterLeft中线不漂移，Full面板内无缩放角；分离保留源root scale与正文pixelsPerMeter两者，标准chrome不可遗漏源尺度，Shared原Augment行为保持。

- Full截图与贴图复用[设计](../../../../../../../../../../docs/design/SPATIAL-SHELL.md#full-screenshot)及[Plan](../../../../../../../../../../docs/progress/FULL-SCREENSHOT-PLAN.md)：FullWindowScreenshot仅拥有本次呈现，WindowScreenshot共享选区/编辑/导出，截图期间持有原驻留保护；Linux按committedViewport从原Surface直接PixelCopy，Host从原GPU输出复制进截图自有位图。物理键与Full键盘共用原快捷键所有权；截图附件局部坐标、modal/Back去重、保存按WindowId分隔，退役释放不销毁仍存活翻译业务。HOST_IMAGE沿原Host路由与缓存所有权，25%～100%缩放、Ctrl+C/S及Esc保持；常规帧不读回，运行待用户手测。

- 截图编辑PIN导出通过稳定source WindowId请求原呈现端点的一次screenshotPlacement，按源实际geometry/内容栅格比、目标归一化宽及32dp求局部右侧不重叠位置，沿原ShellPose组合中心与scale，旋转复用普通新窗scene.spatialFacing，首帧前写原PresentationMemory；非编辑剪贴板F3无源、Shared系统放置保持，不创建跟随绑定或新位姿owner。默认置顶保持，真实首帧位置及旋转/缩放源窗待用户手测，见[Plan](../../../../../../../../../../docs/progress/FULL-SCREENSHOT-PLAN.md#截图导出贴图初始放到源窗右侧)。

- Full工作区非编辑键盘接收端不依赖focused业务窗口；原Window.Callback/附件/内置键盘统一dispatchKeyboardEvent，F3/关闭全部先由原ScreenshotShortcutKeys接收。当前截图稿或最近实际编辑/点击稿优先，失效稿不导出才回落显式剪贴板；只记录稳定WindowId，不复制截图状态。指针Up/Cancel及前台/窗口焦点恢复同步一次，真实Host编辑、实际原生文字焦点和录入保留；不加轮询、第二窗口或系统全局hook。按下/抬起去重、配置和源要求保持，原故障待用户复验，见[Plan](../../../../../../../../../../docs/progress/FULL-SCREENSHOT-PLAN.md#full无选中窗口的全局贴图快捷键)。

- Full所有AttachmentPanel声明经ModelAttachmentContents.attach，receivesKeyboardInput默认false，应用正文/真实编辑面板显式启用；键盘能力独立于栅格。V2 ViewLink与Stage共用根，只隔离该附件ComposeView的焦点与子孙焦点，严禁向共享DecorView回写NOT_FOCUSABLE；Legacy独立根才写窗口标志。不恢复ModelRasterScope逐附件改根标志或全局布局抢焦点，Shared独立键盘仍沿自身真实窗口策略。见[键盘设计§3.1](../../../../../../../../../../docs/design/SPATIAL-KEYBOARD.md#31-物理键盘接管)。
- 已成立的标题滚轮接触在SDK取消后保留所属设备及原标题抓点，紧邻滚轮的左键释放先暂存。确定仍按住左键的移动恢复按压，短序列内改标的悬停可携带当前位置，首个仅位置样本只建立基准。接触取消后，滚轮无相对量且存在光标时可补齐同次按压的角向样本。同一原生时间戳归并，鼠标射线上的碰撞深度变化不影响角向。释放序列终止后完成已有位移，退役、暂停和新按压清理接触。

- 两大容器总览按[多轨总览设计](../../../../../../../../../../docs/design/MULTI-TRACK-WORKSPACE.md#轨道总览与轨道切换)复用 ShellRegionOverview 卡片、抓取和真实 Move 提交。多轨真实行及边缘虚拟空落点仅为总览投影，边缘松手由原 WorkspaceEdge 分配真实行，保持活动行；中心0与拖动目标编号强调。原多轨增量选窗入口位于总览标题行，切换面板按模式提供文字，不恢复旧成员树或单独布局状态。

- 穹幕实操课程按[桌面产品设计](../../../../../../../../../../docs/design/SPATIAL-DESKTOP.md#弧形穹幕实操课程)复用同一Shell控制器实现和Stage调度器，课堂独立拓扑与练习几何不提交用户模式及偏好。异步端点事件按窗口所有权路由原桌面或课堂；课堂不重新绑定业务附件控制器、不驱动业务冻结层。指定加入/推让目标来自真实整数网格及同一打包算法，曲面目标高亮与候选预览使用相同mesh；离开合法目标不能提交练习，只有实际成员归属/格位/提交像素改变确认完成。归零后退役课堂和演示窗，不改正常桌面数据。
