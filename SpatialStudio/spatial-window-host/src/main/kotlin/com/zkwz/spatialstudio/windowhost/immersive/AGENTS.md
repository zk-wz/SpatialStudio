# 沉浸工作区

交互目标与实施依据见[可用性Plan](../../../../../../../../../../docs/progress/SPATIAL-DESKTOP-USABILITY-PLAN.md)及其引用的正式设计，当前实现与后续整理修订以[实施映射](../../../../../../../../../../docs/design/SPATIAL-SHELL-IMPLEMENTATION.md)为准；代码、构建与用户反馈分别记录，不据此提升逐项运行Gate。管理成员底栏/边角、真实让位预览、直立姿态和确认点击居中按新设计执行，不恢复已被替代的“管理成员隐藏全部动作”规则。

- 控制叶Mesh由Scene的ModelResources共享并统一close，尺寸共用ModelControlDimensions；每叶只借用Mesh，私有材质/Surface独立退役。画笔使用64虚拟单位，横边512×128、纵边128×512、胶囊256×64、角标128×128，注视点保留64×64；遮罩按实际纹理大小采样，不能把扩大光晕直接塞回64px纹理。ModelControlVisual私有RenderNode不含Compose/View子树，绘制器与节点在原串行控制队列创建、绘制和销毁，关闭前未绘制不初始化绘制器；真实commit后才prepared，失效Surface不假报成功或自建重试时钟；不得据此把Host共享Compose节点迁出Main。

- SpatialView根声明只观察附件成员/显隐结构，尺寸、resizePhase、Popup及面板动画依赖在SDK update的Scene.mount读取；不得为了复用闭包冻结这些实时布局输入。附件按当前ModelWindow/ModelPanelEntry对象复用内容函数并随成员退役清理，同ID新实例必须替换旧闭包；标题文本只投影所属记录并去重，modal/焦点/owner geometry按所属窗口派生。挂载只写实际改变的变换/显隐与父绑定，尺寸和SDK实体更替仍完整计算；Stage逐帧姿态、Main捕获/提交及真实commit保持。首开卡顿收益尚待用户手测，不据静态收窄认定性能通过，见[实施依据](../../../../../../../../../../docs/research/full-stage-frame-pipeline.md#单窗更新范围收窄的静态实施)。

- Full管理主面板、导航、侧栏、对话框及默认浮层共用窗口模块WorkspacePanelStyle.kt：普通组件调用workspacePanelBackground，自绘Canvas调用rememberWorkspacePanelBrush，不单独创建画刷或复制参数。背景alpha为230/255，三段冷灰渐变与固定细颗粒，仅背景透色；画刷按面板remember，不共享尺寸缓存。此为用户接受的低开销近似，不是实时背景模糊或系统Vibrant复刻；不增加背景采集、场景渲染、纹理/Surface、时钟或离屏pass，不改整组羽化/opacity。Shared继续走原生材质，普通应用正文保持原色。

- WorkspaceController.switchConfirmed在Main.immediate执行整笔窗口/Stage事务；环境预约的take/close及Entity.valid/destroy同属Main，调用方的finally也必须在Main，不因reserve内部曾切Main就认为返回后的线程已改变。文件读取和预载保留IO，取消和失败仍精确释放预约，不吞SDK线程错误。

- Full入口只预检并预约PassthroughBackdrop，保存场景在Stage内透视下异步校验/加载；EnvironmentPreparation只持有一份可被Stage消费的背景预约。PassthroughBackdrop以球形双面Portal和兄弟PortalWorld承接真实背景，Portal表面与目标世界都保持Stage单位变换；环境放入该世界，窗口与输入留在原owner。环境候选完成完整加载、计数、交互剥离、眼高及排序后零alpha挂载，再按显示帧渐显；不等首页GPU帧或以固定延时冒充加载完成。旧景先渐隐到透视并保留到新景成功，部分显示候选取消后也先渐隐再释放；准备Mutex串行清理中的IO，Bundle与未接入对象按Main寿命释放，见[加载与透视过渡](../../../../../../../../../../docs/research/full-stage-environment-loading.md)。

- 环境作为工作区背景：全部窗口可见叶关闭depthTest/depthWrite，焦点和尺寸重建不能重新开启。窗口全部实际叶通过ModelWindowLayers共用正投影槽及子层序，不用跨过观察点的公共偏置；环境Model/Particle统一通过公开DrawOrderGroup及零透明参考Entity建立远于最大真实/虚拟窗口排序距离的参考，保留原组内顺序，原可见模型、材质深度和眼高补偿不动。参考节点由环境根销毁，注册随取消/换景/退出释放，安全余量足够时不逐帧写参考Transform；依据和未验边界见[环境层序](../../../../../../../../../../docs/research/full-stage-environment-layering.md)。

- 官方环境原始模型内部变换保持，观察原点通过环境专属外层Entity转为Stage定位基准：SpatialView接入后用本次首次有效真实placementPose、公开owner坐标转换冻结一次眼高，只平移环境Y；换景复用、暂停不跟头、下次Stage重新取样。未取得有效定位时等待，不硬编码1.6m或用整景包围盒最低点对齐；不改workspace owner或应用窗位置，不记录/保存实际眼高与位姿，具体依据见[环境高度](../../../../../../../../../../docs/research/full-stage-environment-placement.md)。

- 环境页继续复用不可关闭/最小化的常驻恢复面板及WorkspaceControls；首项内置透视经clearSelection取消候选/清除保存，渐隐环境但不重建Stage或设系统沉浸度0。当前Full保持Progressive100、原生0～100可调；锁定尝试已按用户要求停止，现要求虚拟回透视把系统当前比例设100%，但公开SDK缺少写入口，I09受限且未实现，当前仍保留此前系统比例。窗口层只消费固定描述和已核验文件，不联网/写偏好，不调用系统内部环境接口；只用环境父节点OpacityController渐变，Portal和应用UI不随应用过渡隐藏，原生0%仍影响全部Stage实体。加载或取消失败恢复保留旧景，保存失败沿来源语义明确提示未记忆；新景渐显完成且ticket匹配后才applied。Portal继续使用已确认的背景排序策略，Stage退出释放Portal、Mesh/Material及所有环境根；原Back/Shared退出事务保持，实验透视与最终层序/IBL待用户手测。

- 管理Stage中的窗口几何、GPU呈现、输入捕获、四边移动/四角缩放、附属面板及局部遮挡策略；窗口身份和Guest协议仍由既有窗口模型与LinuxSurfaceSink承担。
- ShellDesktop与类型化WindowMetadataStore属于host级纯数据；ShellSceneController拥有Stage编排，ShellFrameScheduler是Window/Region最终位姿唯一写者。FREEFORM/TILED/FOCUS只有一个活动拓扑，一窗唯一归属；普通activate/hover不导航或重排，无界真实确认点击在输入终态后通过明确导航居中，聚焦成员点击不重排任务。三态互转不调用销毁式Shared/Full切换；ACCESSORY与DESKTOP不同时驱动一窗。当前实现与目标差异见[实施映射](../../../../../../../../../../docs/design/SPATIAL-SHELL-IMPLEMENTATION.md)。
- 不启动第二个PRoot或Smithay，不创建PICO源窗口，不转发输入到LinuxContainerActivity；View位置保留原点后转换到identity owner，再执行完整平面逆变换。
- ModelHitPlanes统一管理实际Stage命中几何：按主体持久优先级及同组附属层序，从低优先级平面扣除投影覆盖区域；系统鼠标悬停平面与点击主体必须一致，不得点击后从B改派A或拦截B聚焦冒充原生命中。Host原Attachment代理enabled=false，业务/测量/记录保留且panelVisibility独立；实际命中实体只向自己的ComposeView运输事件，Linux走原sink，不调用performClick或创建全场输入盒。
- 部分命中区域沿原精确投影/凸差集裁剪，扇形三角化后以最长边高拆为两个直角三角形，复用Scene唯一凸三棱柱和成员私有碰撞叶池；拖动期间只更新正缩放/旋转/平移，不逐帧上传MeshResource或替换StaticMesh。实际射线先命中自己的碰撞叶，输入层只将该叶归一到同一注册主体，不能跨窗口改派；主体失活/注销/Scene关闭精确释放叶及共享资源。标题条已固定挂载，其显隐随Stage tick更新ECS可见性/opacity和真实命中，不进入ModelWindowLayout触发整组Attachment重组/布局。
- 可见交互叶节点及其局部薄平面热区具有碰撞；窗口放定后不持续朝向头显。遮挡目标分为面积阈值触发整窗渐变透明与低优先级前方对象遮住高优先级主体时的整组局部羽化，窗口/附属组件复用稳定family关系并排除组内遮挡；原生依据及未闭合输入见[固件静态分析](../../../../../../../../../../docs/research/full-stage-native-occlusion.md)。遮挡更新不得重建凸体、重复合成未变内容或通过清零计时绕过预算，未实现/未验不能标作原生1:1。
- 缩放逐显示帧只更新连续呈现草稿，正文渐隐为灰色半透明替身，松手提交一次最终尺寸，真实内容帧后恢复；无界整理按本次固定对角提供局部网格，连续草稿保留对角，拖动期间选择合法粗格目标并显示真实标题与像素，松手只Apply已显示的同一preview，随后由既有scheduler平滑归位曲面；未编辑轴与应用固定轴保持，聚焦不量化。管理尺寸由布局策略联合求宽高，角标/分隔条/按钮共用路径，不绕自由begin/end保存偏好或重复resize；不以时间、旧buffer或ACK代替commit。附属层保留退出生命周期、源坐标及稳定key，隐藏不留透明大盒。
- ShellInteraction只允许正文、滚动、窗口Frame或区域Frame的单一捕获，固定owner/window/pointer；refresh必须显式传入并严格匹配三者，时钟单独采样，禁止将pointerId传作nowNanos。触控板换指保留租期pointer。显式新源选择先取消旧操作，Hover不抢占。终态、失焦、暂停、移除、模式切换及30秒无所属输入租期统一清理；租期不是手部跟踪丢失检测时延。桌面临界阻尼从当前显示值与速度重定向，直接租期使旧epoch失效；暂停冻结时钟，减少动效不绕过真实内容首帧。
- HostContentSessions拥有业务状态，ModelWindow只拥有本次呈现；park释放实际Entity、Surface、组合、命中、遮挡与绘制租约，不关闭Guest、不清元数据或会话。恢复创建同WindowId的新实例，真实关窗才删除业务。驻留帧循环只遍历实际端点，普通隐藏warm至多两个；捕获、模态/IME、Guest拖放、内容准备、运动、截图与播放媒体按真实保护原因保留。
- 组件kind/role统一解析绘制、输入和资源曝光；管理成员复用公共底栏/点阵/边角，但退出旧自由操控驱动及重复热点，编辑态尺寸交管理布局。菜单与整理分开，菜单在所属底栏下方，右侧仅紧凑导航；菜单/导航/区域抓手独立认证自身像素，不借当前应用焦点或普通Linux文本输入enable门控纯位姿移动。永久DRAG身份、按钮非重叠命中和单层胶囊保留，创建时固定附件几何不因角色切换拉伸；必要面板按真实最终包络占位。
- 常驻工作台复用普通ModelWindow/Host栅格/Frame/toolbar与真实尺寸提交，只保留UI多选，不伪造业务记录；persistent角色不允许关闭/最小化。全局切模式、显式建任务和合并到任务保持不同命令，同模式SwitchMode仍不改变拓扑。
- ShellFrozenFrames拥有冻结事务与独立GPU图像租约；Host共享记录仍属Main，Guest复制只在既有渲染线程从认证FBO之后进行，不改原L1导入。GPU完成与frame-commit/消费栅栏分开；不以CPU读回或实时材质冒充冻结。低清缓存与全尺寸过渡分别有界，预约值不当作实际vendor内存；缓存不订阅源更新，迟到代际、关闭/取消/Stage退出精确退役，失败不发布新拓扑。运动复用统一调度器，缩略图不是正文就绪或业务输入端点。
- 窗口控制仅接受真实DirectPinch/GazePinch/RayBasedPinch及鼠标Pointer；Poke/Unknown不抓取，正文触碰保持。近手确认即通过原捕获启动，所属position3D增量推进，Final pass配对Up/Cancel；SDK远距拖动回调不重复驱动/终止近手操作，不用HandProximity/gaze/关节距离猜确认，不新增时钟或第二捕获。Frame/区域/分隔仅有局部厚度容错，命中不跨主体改派。边线/点阵按实际显示范围两端渐隐，保留原发现态亮度/Bloom，抓握在其上增亮、扩halo和邻域；固定格距/相位不变，Shader/画笔缓存，实体效果待真机，不据源码或编译标通过。
- 默认完成静态检查、Debug构建和安装，再交用户手动启动和测试；安装带--no-launch，不自动启动或执行动态测试，具体按根目录第4.1节。实体注视、命中、遮挡和生命周期由用户手测，未验不标通过。

- 鼠标真实Move只保存最新绝对点，已有显示循环逐帧推进ModelSpatialDrag跟随；同帧显示只消费最新点，输入间隙沿最后目标收敛，不外推指针或伪造系统事件。真实包按uptimeMillis采样下一步速度，复用当前显示的纠正目标/锚点，不另维持滞后位置；同时间同位置去重、同毫秒不同末点替换快照、旧包拒绝，补间不覆盖快照，UP不重算移动速度且End不按包年龄衰减，仅补尚未显示的真实Move，随后按原生门槛及显示帧积分；实际显示root步长进入原生float epsilon、取消/暂停及滚轮清理旧速度。释放速度/年龄、取消、停止原因只在系统Trace开启时记有界计数，不记录位置或正文。SDK鼠标回调在转换与遮挡失效前返回，只维护生命周期/消费，不叠同包delta；空间手势保留独立径向适配。原生跟随系数保持0.3，鼠标按显示帧适配、眼手按原事件推进、PLANAR抓取锚点及角度权重朝向，释放速度2～20m/s触发逐显示帧0.9衰减，低于0.01m/s停止，不拉回旧目标；取消/暂停/最小化停止惯性。不加55ms显示滤波、不锁窗口中心半径；只有缩放用按下延展平面。临时指针无碰撞，退出恢复系统指针，不创建全场命中盒；鼠标事件来源与节奏边界见[鼠标依据](../../../../../../../../../../docs/research/full-stage-mouse-native-motion.md)。
- Host正文AttachmentPanel保持稳定key并用自适应尺寸，Compose声明最终内容尺寸；构造size只在SDK首次创建生效，最大2048dp。Host在原Compose宿主内以GraphicsLayer记录实际正文，在最终硬件Canvas离屏层施加DstOut后提交到SurfaceRenderTexture，整体alpha只由独立可见叶OpacityController承担，以独立Stage VideoMaterial显示，SDK原附件负责尺寸/布局及真实组件内容，输入由实际Stage命中实体交给所属UI；不依赖代理opacity或系统ignoreFeathering旗标修深度。帧确认关联彩色GPU Surface的真实frame-commit和正文draw尺寸/revision/ticket，不能用空Stage ViewRoot帧代替。正文不按尺寸更换Attachment key或重建业务组合。

- Host逻辑geometry与栅格contentGeometry分开；按实际Stage像素预算等比收敛栅格，保留精确物理宽高，正文/附属面板同步LocalDensity，输入、Popup与SDK挂载消费对应像素变换。缩放不重建业务正文或播放器解码buffer；GPU读回仅供显式Debug截图，不作为呈现路径。

- 遮挡统一由ModelOcclusionRegistry注册稳定key/family/parent及caster/receiver能力；同family不生成关系，退役句柄不得删除同key新实例。按显示帧合并几何/成员/主体优先级/观察点变更后的最新请求，变更后保留30显示帧更新窗口，后台用等价二维截面判定前后投影重叠，只有多来源整窗面积并集用32×18有界栅格，结果核对身份、版本和持久priority；整窗35%/30%滞回、0.5目标及720ms曲线，同一来源family共享256×224 GPU轮廓遮罩，按普通固件十二方向4～28纹素扩边、纵横原43点权重/21半径模糊，弃用单圆及圆预算合并。羽化图像不作为命中遮罩，真实命中另按统一优先级做几何差集；Host局部DstOut必须隔离在离屏层。
- 拖动目标及惯性位置保持.45～15m；惯性触界仅消除指向禁区的法向速度、保留切向继续逐帧衰减，完全阻塞或低于.01m/s才停止，不能因位置裁剪全速清零或重新套2m/s释放门槛。这是产品硬界适配，不宣称等同固件软边界回归；移动柄按住时滚轮可调整距离，正文滚动不接管。首页与未保存位置的新窗按WorldSpace普通默认沿有效HMD完整前向1.75m生成，朝向复用原生pitch/roll角度权重；首页复用Shared880×600dp规格，默认物理宽高由公开像素米制差分及S(1.75)决定，不统一1.2m宽。首页不混用旧几何基准，普通Placement继续恢复，有效位姿前不挂载首页附件，放定后不跟头移动；依据见[默认生成规则](../../../../../../../../../../docs/research/full-stage-initial-placement.md)。

- 关系记录区分真正的occluder/occluded和效果affected；高优先级后方窗被遮住时羽化整个低优先级前方主体，不以物理接触为门槛。每个接收成员按完整透视变换采样同一caster轮廓。柄/角标使用对应物理足迹的有界GPU栅格，碰撞owner稳定，hover只改独立视觉；VISUAL_ONLY退役碰撞但保留TITLE显示父实体。自由frame的已提交几何、控件自身commit及BODY新帧分别认证，失败目标只由新明确请求取代；迟到handle不点亮新端点。灰色缩放预览前移且不深度测试，frameReady不得提前隐藏busy预览。
- 距离尺寸补偿使用恢复的WorldSpace窗口曲线(.8×max(d,.5)+.1)，除以同一生成基准曲线值，以独立root统一scale应用；正配置系数在比例中相消，产品保留15m上限，不重设抓取基准或累乘倍率。缩放事务冻结补偿，buffer/Host测量尺寸不随距离重建；Placement保存基准与已应用scale。

- 空间手势从dragAmount还原SDK角向轨迹，ModelSpatialDepth单独以公开InputDevicePose及HMD参考点恢复固件径向推拉并替换原事件半径，不在SDK已有径向增益上再次乘倍率；跟踪缺失冻结深度，恢复重建手部基准，起始样本迟到时以当前抓点初始化；普通PLANAR以平滑抓取点加缩放后的初始偏移定位root，不用窗口中心代替抓取点。位置最后样本在输入回调中写入Entity；方向权重不增加时间slerp。默认参数、系统底柄归属与产品硬边界差异见[真实消费者](../../../../../../../../../../docs/research/full-stage-native-motion.md)。

- ModelContourRenderer只有串行离屏GPU队列，源轮廓、扩边、V/H模糊明确分pass，三张scratch复用，已发布HardwareBuffer不可变且等待真实SyncFence；不回读/CPU上传像素、不重复模糊同caster、不重合成Guest。Linux经v5 onFeatherContours传共享caster代际、完整投影矩阵、新旧GPU引用、初始进度和精确目标身份，每侧超过三个来源才完整GPU聚合，onFeatherBlend只更新进度，Host离屏层DstOut后用独立Stage材质显示，移除internal ignoreFeathering适配器，不反射隐藏Android接口/直调固件ABI。系统真实FOV、alpha孔洞、AGSL/硬件导入和性能未验不得标1:1，见[当前边界](../../../../../../../../../../docs/research/full-stage-contour-feather.md)。 接收者与过渡快照仅复用ModelMaskShader程序owner，仍逐次全量绑定纹理/矩阵/uniform；缓存按实际接收者prune和关闭释放，不跳过评估或恢复旧独立fence线程。 相邻模糊权重仅在两纹素都有效时线性合并，边缘逐点补零，中心/±21尾项和横向pow保持；扩边仍NEAREST，仅模糊LINEAR。中间模糊G因所有当前接收者只读R才省略，不能删除扩边深度搜索或移用于原生深度接口；FP16舍入及设备收益未验不得标逐位一致。

- ModelHostRaster正文/按钮/业务附件的显示叶直接归Stage owner；底条标题显示叶归永久拖动owner，使用该父空间同步SDK附件完整位姿，仍位于SDK代理RenderGroup之外。标题解绑定先移回Stage owner再销毁窗口根，继承family透明度只乘一次；其它显示叶照旧逐帧同步完整位姿，全部family材质关闭depthTest；SDK附件保留测量/业务且不重复绘制彩色UI，代理命中停用，实际Stage碰撞决定目标；Video显示叶及无输入的实时视觉过渡叶用公开SortAsUIElementComponent统一排序，尺寸目标替换同步refresh过渡组件，源销毁前注销子叶；环境另由背景绘制组参考处理。保留业务drawWithContent捕获和原Compose宿主，效果状态在Stage帧单独消费、初始捕获withoutReadObservation隔离效果依赖，源内容只由真实draw及显式GPU生产者失效；复制Density/方向而不持有DrawScope，最新内容/效果请求先合并再录制最终节点。GraphicsLayer及其共享子树的记录、提交、节点退役和renderer销毁同属Main，不再创建host-raster工作线程；每面板一项执行/一项最新待帧，真实commit和当前根保留不变，不能把单独队列的串行当作跨线程共享安全。动画覆盖、主线程syncAndDraw成本及原生崩溃恢复待用户确认，未验不得标性能通过；尺寸旧目标延后两显示帧释放，GPU帧确认必须关联目标实例/revision/ticket；开销、输入与像素未验不能标通过，见[当前修订](../../../../../../../../../../docs/research/full-stage-eight-frame-host.md)。

- HardwareRenderer的当前root不能在其自身commit后清空，后继root提交后只清理旧root，异常不得discard仍被持有的节点；销毁renderer后释放保留根。TextureView等GPU内容生产者用LocalModelHostFrameRequest使所属业务捕获失效，不按固定频率轮询、不CPU读回；最新公共路径及固定SDK输入适配器边界见[当前修订](../../../../../../../../../../docs/research/full-stage-priority-input-host.md)。

- Host空间输入统一使用公开detectSpatialPointerEvent(null)的SpatialPointerInfo，按真实targetedEntity/pressed/view-local坐标路由；首次已按住样本亦可Down，捕获后Up不依赖目标、HMD或坐标，Cancel不得转为点击，Final pass补齐终态。鼠标hover/滚动独立使用实际Scene射线；不得再以getRuntimeDragData、视觉注视点或跨modifier遗留布尔决定pinch。所有权统一由ShellInteraction仲裁，暂停/退役/源切换保留取消。

- 命中平面直接采用ModelHitPlanes的完整成员/优先级/观察点/几何快照，不保留旧family显式失效、geometryRevision或第二套碰撞缓存。部分区域以Scene共享凸三棱柱和成员私有实例池承接，动态仅更新实例变换；真实射线命中的叶只归一到自己的注册主体，所有输入入口都须经过canonical。GPU遮挡失效与碰撞快照独立，不以降低精度/频率或动态上传Mesh冒充优化。
- 注视光标设置仅控制无碰撞视觉叶，滑窗只接受新鲜授权样本，不让显示帧重复读值增加稳定置信；240ms窗口、160ms停留、角度噪声/漂移门限及临界阻尼可调，不进入点击链。黑点/白边/小光晕及局部边框柔光只在平面纹理内绘制。边线/圆角/底栏共用外壳基准，近手候选范围跟随真实外移热区，角标独占时清掉邻边淡出残影；两排稀疏点阵与边线共享目标及遮罩，不为每个点创建Entity。连续HandTrackingProvider仅取真实掌心/食指尖，150ms内样本按物理9.5cm换算局部尺度，缺失不伪造Hover；暂停/关闭解除监听，重新订阅隔离旧回调，不记录手眼位姿。独立边框GPU目标按需创建，画笔/Shader缓存，不叠加原生hover变换。

- Full导航按SDK原生TopFront/TopCenter/-88dp定位，固定最大画布内裁剪和alpha展开；选中项采用fillPrimary/labelPrimaryLight，不能由父正文固定深色覆盖前景。原空间RenderNode的hover不会自动进入独立栅格，实际命中叶只向自己的UI发布局部鼠标位置，区域派生状态驱动可录制高亮，退出和隐藏清理。

- 独立栅格不能直接消费纯Vibrant角色。Full控件通过workspaceComponentColors读取SDK defaultColorScheme的二维色值并传组件colors/Canvas，保留全局PicoTheme/LocalColorScheme及VibrantConfiguration。ModelRasterScope统一指针和帧请求，不能覆盖业务前景或字体；ModelPresentationFrame按客户端动效值请求所属纹理捕获，视频生产者显式通知；通用内部图层更新覆盖仍开放。输入、原点与清焦保留原Compose宿主，不全场轮询或重建Surface。路线评估及未验同步开销见[帧管线](../../../../../../../../../../docs/research/full-stage-frame-pipeline.md)。hover范围用未裁剪位置与实际size，并接受SOURCE_MOUSE/HOVER及Pointer交互元数据，不能因此改派窗口。

- 被动鼠标hover从现有Stage Window回调在Compose命中路径过滤前接收，只运输实际entityUUID到自身UI；锁定SDK适配器读取元数据，window坐标走Global、Compose modifier走Local。不存在事件包时不能假造成功，不读取未通知客户端的眼手hover。模式按钮仅首页可见，返回退出监听仍保持组合。Shared系统玻璃与Full固定底板/纹理不是同一种材质，正文外观一致性未验不能标完成。

- 使用锁定SDK的Kotlin内部符号时，必须静态核对实际APK中的类和成员为JVM可访问；INVISIBLE_MEMBER/INVISIBLE_REFERENCE不能改变package-private/private访问权限。不得跨包构造PointerInputChangeEventProducer或通过lazy/捕获LinkageError延后、掩盖非法访问，hover运输只建立元数据封装，不另起手势识别器。

- Full现用Button/IconButton/Switch/Checkbox/Slider统一经过WorkspaceControls委托SDK，按字段解析纯Vibrant、保留明确RGBA并终止无效Vibrant标记；Shared保留原颜色。不得在新业务调用绕开此入口而重复遗漏未选中、禁用或高亮字段；自有可交互表面也使用可录制反馈，不重复添加内置控件的native hover。

- 被动鼠标同时接受明确Pointer的HOVER及无按键MOVE，touch/generic共用原生实体或公共Scene.rayCast的同一真实碰撞；Linux纯移动走原sink，不发按钮或提升焦点。授权眼动只接受本次STARTED/SUPPORTED真实回调，250ms无新样本清除视觉点；可驱动Host局部反馈与无碰撞内容注视点，不模拟点击或聚焦。暂停/无权限/隐藏/退役解除监听并清理，不保存或记录头眼位姿，不因注视目标退役取消另一窗鼠标捕获。

- SDK的interaction/error/alert/passable可为Display P3，Vibrant编码只接受sRGB。颜色适配仅对已编码的sRGB去Vibrant，纯Vibrant按字段回退，普通及广色域保留原值；不对所有RGBA无条件withVibrant(None)，不以异常捕获或强制缩色域修参数契约。

- Full输入模式以目标固件Settings.Global的spatial_interaction_model及ContentObserver为权威：3为gaze_pinch眼手，6为mouse；仅眼手模式允许获权注视。系统模式已知时优先于事件来源锁存，切回眼手由通知开启提供者，无需点击；鼠标/其它/未知模式禁止底条、正文和导航注视，鼠标模式停止眼动采样并立即清除纯注视展开及其保持计时。未知/缺失/拒读不开放注视，普通事件仍可路由；只读模式，不写系统设置、不按鼠标静止或眼睛位置猜模式。暂停/退出移除观察者及眼动监听，恢复先读当前模式；位姿不记录或持久化，捕获不能被另一路悬停抢占。Button/IconButton的Full反馈沿原native clickable、Shape及LocalIndication绘制。

- 鼠标hover保存最后有效局部位置及所属设备/指针，静止不超时清除；非所属退出、非鼠标被动流及Window已处理的重复/旧Stage包不能终止它。来源须为Compose可观察状态；Stage被动命中与Window共用真实碰撞查询，真正移出、切换来源、隐藏/销毁/暂停仍清理，不能周期伪造MOVE或轮询重绘维持高亮。

- Window.Callback与Compose路径的HOVER_EXIT均不是Stage语义鼠标离开的充分证据；所属指针按有效真实射线确认，仍命中原可交互叶或同窗已展开标题覆盖域时只保留/更新接近，不生成新UI Enter。展开标题替换原网格碰撞及标题/按钮间交接不撤销接近；真正离开、阻挡、退役、暂停与失焦仍清理。Window已观察的被动包无论是否由二维UI消费都登记设备/指针/source/time，同时间戳局部Exit不得覆盖，更新包仍接受。有效换目标先结束旧UI悬停，新目标像素运输失败不阻断真实位置更新；退化空间包不伪造离开，全局取消仍清接近缓存。

- Window/Stage鼠标运输包含ACTION_SCROLL并保留真实轴；Host走自身generic事件，Linux用SDK横轴原值/纵轴已取反的契约接公共androidScrollToWayland，普通滚轮发WHEEL及frame，键盘触控板按专用距离路径发FINGER，不注入按钮或聚焦。模型拖动/Guest捕获时Window旁路，避免双送；缺少新空间目标时只重求同指针最后有效位置的真实碰撞。

- 输入取消、hover退出先解除所属状态再调用View；事件由取出它的清理操作独占回收，嵌套发送恢复外层dispatching。Up在onClick前释放捕获，不能在回调退役后恢复旧hover；绘制节点脱离后不invalidateDraw，不通过吞异常掩盖生命周期错误。

- 场景注册不是进入就绪：本次STARTED/SUPPORTED真实HMD回调及首页定位、可见正文真实GPU首帧完成后才markReady，暂停/解绑撤销。定位不得用绝对头显高度猜测有效性；追踪回调只写本会话volatile样本，主线程tick改Entity，暂停移除监听并隔离迟到样本。Shared入口在整个事务成功前保留，失败关闭本次Stage；已就绪时不重复openStage，首次眼动授权在首页就绪及切换完成后请求。

- PICO键盘触控板优先识别TWO_FINGER_SWIPE或gesture距离/比例轴，按device/pointer/downTime固定初始真实命中目标，零轴DOWN/UP/CANCEL不转点击；处理全部历史采样，退役/暂停清理。Linux复用decodePointerAxis及触控板速度设置，以FINGER和独立axis帧发送；Host按自身栅格比例和ViewConfiguration系数换算为本地滚动事件。普通滚轮刻度路径保留，不把距离像素乘8当刻度，也不以整张Stage视口尺寸缩小窗口滚动。

- 底部细柄默认可见，细柄中心与展开条中心共用网格外缘50mm基准，显示/热区/附件一同移动，当前来源鼠标/授权视线接近展开单一标题条，沿WorkspaceControls使用后退/最小化/置顶/关闭；标题及左右按钮用三个互不重叠的稳定面板；展开条完整覆盖域统一优先于同窗网格及角标的发现、命中与显示，窄窗不例外；中央DRAG与标题显示/接近投影共用前移8mm平面，按钮区只保持展开不转成拖动；细柄、过渡态及标题共用同一个永久原生DRAG owner，标题GPU叶和细柄叶归该owner且不另建标题碰撞/二维运输；只交叉淡化视觉叶，owner保持可见后代及固定输入身份，不给owner施加原生hover缩放，眼手/鼠标共用ModelSpatialDrag。展开保持只认底条捕获或窗口拖动，不把首页导航/正文点击当作底条操作；鼠标和眼手统一320ms展开/140ms收起，离开100ms后收起；鼠标发现边距4mm，眼手25mm。原生DOWN时已开始展开的条收敛到完整展开、未展开细柄保持完整收起，HELD/拖动及底条按钮捕获只锁定端点，不冻结半展开混合相位；UP/取消后从端点续播，失焦/隐藏/销毁释放按下锁。标题实际GPU帧未就绪保留细柄视觉，解绑先移走显示叶再销毁根。隐藏条停用实际显示与碰撞，展开不反复创建GPU资源。仅系统眼手模式使用授权EyeTrackingProvider真实样本逐帧驱动注视，统一展开曲线且无点击/停留门槛；底条、普通控件与角标共用模式门控，禁止鼠标模式例外。离开眼手立即清除纯注视展开/保持并停止采样，失权/暂停/退出清理样本。置顶family与全部附件退出羽化/整窗半透明评估，既不发送也不接收；切换时清除相关旧遮罩和过渡，普通family效果保持。ModelWindowStack/ModelWindowLayers使普通与置顶全部实际叶共用正投影槽，起点2R+2、family间距8R+4，过渡叶占半槽，子层偏置小于0.4；R为当前叶最大中心距离，不用欧氏抵消或指数递减槽，真实位姿不变，环境同帧参考最大槽。默认置顶在前；普通窗必须同时近至少0.8米且距离不超过置顶60%才获例外，差不足0.55米或超过70%退出，只连续跨过符合条件的置顶层，不跨受保护层。多个置顶仍按最近聚焦，普通层带保留真实远近/原羽化。交换保留base层，以共享原GPU网格/材质的无输入视觉子叶320ms渐显，完成才提交，反向连续；不再降低整个新置顶family透明度而漏出普通背景，不额外创建Surface/Guest。命中在50%贡献切换层带，普通同带保留原优先级差集，捕获不改派。隐藏/退出清理过渡，源销毁前释放视觉子叶，重建刷新其资源引用，标志仍随Placement恢复；规则和待验范围见[窗口层序](../../../../../../../../../../docs/research/full-stage-window-stacking.md)。

- ModelFeatherMask持有去重来源图像租约，当前/旧态、在途快照及聚合raster分别配对retain/close；等价新描述释放新租约而复用旧态，不让Compose结构相等策略保留已释放的旧对象。Native只使用进程内单调资源代际，不以指针或日志作身份；生命周期/新旧过渡仍须用户手测。当前四pass/fence与整窗效果输出仍存在，不能称最终Stage材质已接入。

- 首次羽化准备复用既有Stage tick，Scene共享最多16个禁用碰撞备用叶，空闲帧每帧补1个；共享遮罩每次只做1个GPU pass，与真实评估共用在途Job，不能仅凭串行executor允许协程交错scratch。Host每原目标最多3次中性实际合成及3种常用程序，不创建新Surface、不发业务首帧回调、不覆盖真实效果，GraphicsLayer仍属Main。暂停/捕获/拖动/惯性/缩放及羽化或标题条动画期间不追加准备，超容量继续真实按需处理，准备失败不得阻止显示/输入；未手测不能标首用性能通过。

- 标题条三个分区按实际ModelWindow及稳定key直接声明，创建时固定owner；只复用所属窗口内容函数，不借用未分配标题宿主或等待其它分区提交后才建立UI。不得清空已有Source/framed后依赖隐藏UI自行补绘；实际首帧未就绪仍保留细柄，但不能以预热帧伪造就绪。Scene仅准备最多三套未分配控制目标，借出后独占，正文/控制Mesh仍共享。
- 当前无界工作区全部非用户最小化成员保持真实正文，后台工作区和聚焦任务架另按驻留规则管理，不恢复无界带回卡。区域共享条与成员采用直立阅读参考；整理拖动使用曲面线网格，缩放使用固定对角局部平面网格，两者均无输入。落点复用预挂载GHOST卡，以线框、真实标题及目标像素显示；是否暂隐邻窗只看本次候选是否改变真实内容尺寸，不最小化、不停放或退役Surface。取消/替换从当前呈现返回已提交计划，应用从当前预览接续，不提前修改归属/真实尺寸；尺寸首帧仍走原ModelWindow事务，不以线框显示冒充正文就绪，灰面标签预算独立于低清冻结。

- 正文/Host共享单位显示Mesh，只在独立无输入显示子叶施加目标宽高；命中、遮挡、resize偏移保持原米制父坐标。显示排序/交叠在该子叶使用单位几何，不能再乘原宽高；Target不得关闭Scene借用Mesh。资源复用必须保留真实像素及两代Surface验证，不能只凭绑定与编译认定通过。
- Full翻译从工作台每窗入口及原TranslationWindow快捷键委托打开，复用同一会话和按压所有权；原生编辑器获得焦点后仍须向原Guest交付已按键的Up。附属面板声明实际高度和宽度、按真实测量分离，四策略不复制正文；源关闭不误杀分离工具。Stage退役只forgetEndpoint，不release仍存活窗口的ViewModelStore，窗口真正关闭才释放会话；重新附着不得覆盖另一会话。完整截图/OCR路径不因翻译入口可用而自动算通过。

- Host编辑会话已提升至窗口模块公共HostTextInput/HostEditorContext，Full通过ModelEditorContent传入真实来源附件坐标与请求帧回调；Shared使用同一端点，不再维护Stage专属输入实现。Stage保持自己的实际焦点与平台会话拦截所有权，Shared不得接管其拦截；原GPU/附件命中、单会话及键盘模式语义保持，公共提取不构成Full设备验收通过。
