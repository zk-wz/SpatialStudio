# 管理布局与换位

[工程约定](../README.md) · [模块职责](../../../SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/immersive/AGENTS.md)

## 拓扑与控制

ShellDesktop 与类型化 WindowMetadataStore 属于 host 级纯数据；ShellSceneController 拥有 Stage 编排，ShellFrameScheduler 是 Window/Region 最终位姿唯一写者。FREEFORM/CANOPY/TILED 与内部 FOCUS 只有一个活动拓扑，一窗唯一归属；普通 activate/hover 不导航或重排，无界确认点击仅更新选择，左右旋转/上下移动只能由明确导航命令发起，聚焦成员点击不重排任务。

模式互转不调用销毁式 Shared/Full 切换；ACCESSORY 与 DESKTOP 不同时驱动一窗。当前实现与目标差异见[实施映射](../../design/desktop/implementation/README.md)。

管理模式首页一行三个等宽按钮，依次为自由多窗、弧形穹幕、无限多轨。FREEFORM/CANOPY/TILED 使用既有布局标识与事务，FOCUS 供内部逻辑使用。

成员默认可拖动改布局和角落缩放，无 arranging 开关或 selected 曝光前置；选中不常显边框/四角，鼠标接近只显示实际一个角，抓取后沿既有灰色替身/吸附/真实首帧路径。操作面板只有四方向，上移 NEXT_CONTEXT/下移 PREVIOUS_CONTEXT，不能恢复旧成员树、手动步进、总览/居中与编辑开关。

组件 kind/role 统一解析绘制、输入和资源曝光；管理成员复用公共底栏/四角，但退出旧自由操控驱动及重复热点，编辑态尺寸交管理布局。菜单与操作分开，菜单在所属底栏下方，右侧仅紧凑导航；菜单/导航/区域抓手独立认证自身像素，不借当前应用焦点或普通 Linux 文本输入 enable 门控纯位姿移动。永久 DRAG 身份、按钮非重叠命中和单层胶囊保留，创建时固定附件几何不因角色切换拉伸；必要面板按真实最终包络占位。

区域共享条及 menu/operations 按模式固定名义高度（无界轨道 0.96m、聚焦 1.05m）锚在中央参考下方，不从活动成员、轨道剖面或空态计算位置；只随明确距离参考更新。区域启用时登记一次优先级，不逐帧 promote 或无条件追加绘制栈顶。activateTarget 先更新临时管理前景组，再提升实际窗口/区域目标，避免自由焦点留在旧组之下；普通深度、pin 及距离例外、共同绘制/羽化/命中规则保持。

自由穹幕与无限多轨采用同一管理窗口遮挡策略。模式在 ShellDesktopMode 声明是否采用局部窗口层级，ModelContainerPolicy、Scene 及管理菜单共享该选择。切行是否具备遮挡资格仍由原计划和呈现透明度决定。见[共用设计](../../design/desktop/shell/focus.md#共用的管理窗口遮挡策略)。

两大容器总览按[多轨总览设计](../../design/desktop/MULTI-TRACK-WORKSPACE.md#轨道总览与轨道切换)复用 ShellRegionOverview 卡片、抓取和真实 Move 提交。多轨总览只投影三条真实轨道，空轨保留落点，边界外不再以 WorkspaceEdge 分配新行。保持活动行，突出活动轨和拖动目标编号。原多轨增量选窗入口位于总览标题行，切换面板按模式提供文字，不恢复旧成员树或单独布局状态。

## 落位与捕获

小容器与无限多轨的落位共用 Stage 的 ShellLandingPreview 及实时缩放网格和材质，弧形穹幕的落位边框连续沿候选 m×n 曲面四边显示。布局各自提供合法目标。已有附窗的主窗及附窗不参与环境加入，零附窗的主窗可加入并在环境提交后关闭吸附、移除侧栏按钮。附窗拖动持续预约原槽，原槽只对该窗自身充当候选。首次吸附或换位按眼位到目标中心复用普通窗口的距离补偿，玻璃预览面与提交共用同一目标比例，原槽保留已提交比例。三种容器共用渐入、连续换位与渐出，暂停立即隐藏。

玻璃辅助视觉由 ShellPreviewAppearance 集中维护；几何、输入、合法候选和提交合同不因样式改变。

按下冻结原导航由 ShellPressMotion 按实际 ShellInteraction.Capture 对象消费一次，静止初按也必须记住；同捕获 HELD/MOVE 不能冻结随后启动的预览。相同设备/指针的下一次真实捕获仍是新按下，不靠空闲帧/超时重置；无关窗口关闭不得重置当前接触。冻结原导航用既有 scheduler acquire/presentDirect 精确停在当前呈现点，再沿原 alpha 通道收敛，不能用会被 Stage 动效偏好覆盖的 reduced=true 批次冒充冻结。

保留同候选不重复提交，不按帧重下发计划或伪造 MOVE 修补预览。

直接拖动的临时呈现位姿不等于计划目标。Scene.execute(fromDrag)将当前 spanEdit/grabbed 窗口作为 frameGestureOwner 传入控制器并合入候选 affected，不作 geometry invalidated 或真实 resize 依据。只有仍可交互且有目标位姿的手势主窗可以在附加模态窗口打开时提交，受影响的其它窗口和独立从属窗口保持原限制；即使拖放目标仍是原列，也必须在释放 DIRECT 后经原 coordinator/publish/scheduler 回位。

Apply 复用同一候选，不在松手重新求落点或另建归位动画，未变化邻窗不扩大呈现集合，非拖动调用保持原布局差异优化；原捕获/模态/版本/内容首帧条件保持。

publish 接收匹配 transitionId 的已 Apply DragFeedback 时，将 continuingPreview 传给 shellRowFocusChange，不从旧 focus 重建 submitRow；保持原逐窗轨迹/目标/速度，完成的让位不重播，被拖窗只从当前实位落到目标。非预览导航仍共享行标量；原真实内容/尺寸/首帧、版本和捕获检查不能跳过。

## 无限多轨

无限多轨始终保留由上到下 1、2、3 号轨道及空轨，初始活动轨为 2 号。导航边界由实际拓扑决定。标题抓取只用已提交的三条轨道几何选择接收轨，经过 Move 或 Join 事务提交，预览和取消沿原路径。总览的空行也是同一真实轨道，轨道边界之外没有落点。

每列持有一个 ShellSlot，窗口独立拥有整数宽高与锁定。ROW_HEIGHT 为 11 可见格/22 基础格，ShellTrackLayout 另留外置控件空间。完整布局和连续预览按真实尺寸与附件计算包络、层内居中及邻列间距。跨行、移出、关闭保留其它成员跨度。

Resize、Move、记忆恢复和 Debug 消费同一 ShellSlot。Debug desktopSchemaVersion=3 在每个列对象直接给出 windowId、widthCells 及 heightCells。

无界纵向使用 DesktopPreferences.verticalBendDegrees（默认 30°，菜单加减号 10°～30°、每次 5°），水平投影保持。ShellTrackLayout 以相对行号乘偏角并从连接边界递推，原前向/有限/75°规则保留。真实正文和控件只在 0/+1 层；-1/+2 有已提交窗口成员时 ShellRowHints 仅在最近边界显示低矮无输入 GPU 条，更远层无呈现。

提示没有窗口身份、Surface、附件或碰撞，不唤醒隐藏应用，公共 scheduler 与背景排序管理位姿/层序，资源固定且 Stage 关闭精确释放。偏角加减号复用 Configure/Apply 及持久偏好，点按保存；调参不隐式 Reveal 选中侧窗。

当前无界工作区全部非用户最小化成员保持真实正文，后台工作区和聚焦任务架另按驻留规则管理，不恢复无界带回卡。区域共享条保持中央阅读参考；无界成员按各层独立轨迹和统一行俯仰放置；完整球面投影及整片/逐行曲面网格已撤销。标题移动显示灰色落位面，缩放只显示固定对角局部平面网格，辅助视觉均无输入。落点复用公共半透明灰色平面，按真实候选正文位姿与尺寸显示；是否暂隐邻窗只看本次候选是否改变真实内容尺寸，不最小化、不停放或退役 Surface。

取消/替换从当前呈现返回已提交计划，应用从当前预览接续，不提前修改归属/真实尺寸；尺寸首帧仍走原 ModelWindow 事务，不以线框显示冒充正文就绪，灰面标签预算独立于低清冻结。

## 换层与阅读位置

Tiled 活动行换层不等离场先淡出才 publish；coordinator 仍保留原真实内容/尺寸/版本/捕获/模态检查。轨道动画成员包括实际离场者，ShellTrackMember 的起始/目标 alpha 与位姿共享 progress，不能逐帧强制 alpha=1。新恢复端点在 ModelWindow 构造、FrameScheduler 绑定及启用 root 之前都保持透明并设置起点；按固定轨道编号对齐正在呈现的剖面，快速反向从实际姿态/alpha 接续。

完全透明且运动结束后，每个空闲显示帧最多一次 minimize 或 park；保护原因仍更新，geometryDirty 保留至运动结束再重排，禁止用真隐藏或整批资源退役阻塞滑动。

无界标题移动抓取即以纯视觉来源快照显示灰色落位面，无候选也保留；合法候选交给同一 Stage 落位面，来源快照不创建提交事务。跨行从起点累计原始 Stage 位移后按各轨道真实剖面选接收行，不从已投影显示位置反推下一包输入；再用接收行局部高度和横向焦点插入独立列，复用 Move/keepViewport 及原尺寸交接。

用户已撤销球面，使用 ShellTrackLayout/State 和所属层投影，不恢复共同球面函数、球面专用比例或曲面参考 Mesh；ShellPlanarGrid 及 ShellResizeGridPresentation 仅承担固定对角平面缩放网格。同序成员的尺寸/包络变化在完整求解和连续预览中共同换算阅读位置，原中央阅读列保持正向；geometrySource 保留已提交阅读依据，reuseGeometry 只禁止旧槽位复用，不能因缓存失效丢掉阅读坐标。

只为实际展开成员预挂载无输入框，不唤醒后台窗口；捕获/终态/退出/退役精确清理来源反馈、Mesh 及租约。

创建多轨或首次填充空轨道采用实际列序中间的可见窗，显式居中对准正文中心；已有轨道普通加入保留中央窗。结构插列及重排通过旧阅读窗口的稳定身份换算 focusU。鼠标抓取无界标题后 Window 全局元数据继续送原 managedPointer 累计器，使用同一 MotionEventAdapter 及既有 Global→owner 变换，同包 Stage 移动不重复累加；不另起识别器、不消费或伪造原 SDK 捕获/Up/Cancel。

跨轨仍经 Move/keepViewport 提交，非展开接收行也可显示共用的无输入灰色落位面，落点立即呈现；只有活跃反馈临时排在正文前，不恢复区域永久置顶、不唤醒整行或改变 0/+1 正文策略。

原成员离开无限多轨来源行（跨轨、Remove、关闭重排）时，ShellTilingLayout 按原列序优先选择中央窗左边最近的未最小化剩余成员，左侧无可用成员再选右侧；原中央列存活则保持，仅余一列必定居中。不再对被移走列的空阅读位置外推/插值。预览/Apply/取消共用原计划链，空行、接收行、活动行及其它校验/显示策略保持。

同行拖动以起拖时可见列中心决定插入缝，覆盖列间和两侧。Workspace.index 使用移除被拖列后的索引，经 Move 及 keepViewport 预览和提交，同行复用原 ShellColumn。普通插列保留原阅读窗口。中央、左、右的分界来自起拖时原中央窗的实际正文边缘。中央覆盖占优才设置 Workspace.centerOnDrop 并请求 ShellNavigation.center，中央候选在覆盖接近时保留迟滞。

成员用同一轨道上的正文横向投影，自由窗用已有眼位等面积射线采样，预览位姿与 selected 不参与基线。

ModelContainerPolicy 从实际状态派生控制、自由窗和成员的层序。隐藏目标立即停用 family 发送遮挡，入场 alpha 到 1 才恢复，同一 priority revision 隔离异步旧评估。

独立的弧面几何、网格和推让规则见[弧形穹幕](CANOPY.md)。
