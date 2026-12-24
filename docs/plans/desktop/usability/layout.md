# 布局、预览、拖动与验收

[空间桌面二轮可用性修订与](README.md)

## 6. 第二纵向切片：直立姿态与统一首次尺寸

依据产品§4/§5.1/§8.1，架构§5/§7。

### 6.1 姿态数学与接入点

先修参考，再修成员投影，最后修区域拖动，三处缺一不可。Stage坐标向上为(0,1,0)；若owner不为世界identity，先将Stage up转换到owner空间，不把owner局部Y误当地面法线。阅读方向采用当前HMD前向在地面上的投影，去掉pitch/roll；参考位置仍取当前有效用户位置与明确工作距离，不持续追头。首次预览和应用复用同一参考。

`ShellCurvedViewport.project`保留现有开放曲面depth(x,y)与Double原点回基准，但成员normal只水平指向固定阅读参考：在正交水平参考中沿用现有yaw计算，local pitch为0、roll为0；合成的reference也必须直立。验收是`dot(normal,StageUp)≈0`、`dot(panelUp,StageUp)≈1`，不是逐个手调Euler角看着差不多。不同尺寸/包络/行内y只改变中心，不改变上述不变量。零曲率、侧列与新增上下工作区均使用同一阅读合同。

`ShellRegionPresentation.drag`管理区域改用同一水平朝向求解，不再直接套用自由窗完整`spatialFacing`；`shellRegionCarriedPose`继续完整刚体携带区域参考与成员，释放Relocate提交同一参考。抓手姿态由同一阅读规则取得，不能再另取倾斜central member作为up。初次建组、明确重定位、抓拖、取消、Stage重绑均覆盖；自由窗`spatialFacing`和成熟`ModelSpatialDrag`不改。头部正向接近地面法线时使用当前已有效水平参考，不硬造射线或改为追头。

### 6.2 默认值与记忆优先级

现有`ShellDesktopDefaults`为CELL_M=.04、宽12～40格、高8～20格、ROW_HEIGHT=24格，即行总包络.96m。新增默认宽取**28格=1.12m**；为满足铺满行最大可用正文高，明确把正文产品最大高由20格调至**22格=.88m**，行总高24格和最小高8格不变，不扩大世界空间行带。28与22是本轮选定的可调实现默认，不是用户指定或已真机证明舒适的数值；旧已编辑20格不被强制拉高。

默认正文高计算为`min(产品最大22格, 应用合法最大格数, floor((行总高.96m-实际顶部/底栏/附件占用)/.04m))`，同时满足最小高。无额外附件且仅原紧凑标题占用约.0552m时容量为22格；完整底栏、外移角标/命中厚度和必须显示附件按新共享包络实际扣减，不能套22格再把额外控制塞在行外。普通同类外壳的新成员应得到相同正文高；固定轴、真实max或必须显示附件造成例外时在预览说明。默认宽超应用范围取最近合法格，无合法尺寸真实拒绝；固定窗保持自然内容、槽位留白。现有`LinuxWindowSizing`没有通用aspect字段，媒体继续正文内部letterbox，不为本轮编造比例探测或新增按应用名规则。

初始化优先级固定为：当前已提交跨度/显式目标列 → 有效无界布局记忆 → 统一首次默认。现有`widthCells<=0/heightCells<=0`表示尚未解析的跨度，plan会把自动结果写回正值，`widthLocked/heightLocked`主要决定约束变化后的处理；直接沿这个边界实施新默认，不加记忆来源标记、历史数据迁移或额外版本框架。已有有效记忆保留，不能借默认统一重置用户尺寸。

`Join`没有指定column时默认一窗一新列；明确指定某列才尝试同列叠放，并遵循该列共同宽度和剩余高，不自动挤小原成员。用户已改过的列宽/行内比例不得因为下一个成员加入而回默认。TILED↔FOCUS的有效槽位记忆、最小化恢复和自由尺寸偏好仍独立保留。

`ShellDesktopController.insert:691-724`对新工作区/新列会经`seedGroups`按源空间关系自动叠放；`rowFrom/tiledTarget`也会播种与恢复。首次创建与普通Join必须改成一窗一新列的统一默认入口，不能只改layout的preferred值却继续被旧seedGroups叠入半高槽。显式叠放/Move和无界↔聚焦的已有关系恢复仍保留。`allowResize=false`是失败修复/冻结真实尺寸的合同，统一默认不得进入这条路径。

## 7. 第三纵向切片：真实成员让位预览

依据产品§8.3，架构§6/§7。以“文件管理器已无界、自由终端加入当前工作区”为最小纵向样例，后续N个已有成员复用同一集合处理。

1. 预览产生时，从已提交plan/桌面membership和实际展开呈现对affected分类：A为当前已展开且在来源桌面的管理成员，B为新加入或尚未展开的目标。A使用真实ModelWindow移到候选body pose，B保留来源真实窗并只画目标GHOST；不能仅看候选topology判断，因为候选中的新终端此时也已有目标membership。
2. `shellDesktopCandidateSpecs`增加必要的来源/实际呈现输入，GHOST只产B。GRID的包络由全部目标（A+B）计算，不能过滤A后让点阵背景只围住新终端；GRID继续无输入、固定相位、共享shader，圆角与标题预算保持。
3. 将`presentDragPreview`提升为菜单/拖动/尺寸让位可复用的现有预览呈现入口；通过`ShellFrameScheduler.submit`批次移动A。拖动专属DIRECT lease仍只属于正在操作成员，普通A用DESKTOP目标，旧预览不得压过新的DIRECT/RESIZE；同计划不逐帧重发。
4. 真实窗预览只改位姿，不提前调用`prepareDesktopSize`或改业务尺寸/归属/记忆。若A目标尺寸不同，菜单显示目标数值，预览期间正文仍用最后已提交真实大小，不非等比拉伸旧帧、不为A再画一层灰底填满槽。求预览路径包络时同时考虑当前实际尺寸，不能拿尚未生效的小目标尺寸证明运动安全。
5. 预览有且只有现有事务ID/sourceRevision/metadataRevision和有界A呈现租约集合；不要存第二份完整桌面快照。取消/替换/版本失效/关闭均从当前可见位置回到已提交plan的目标，未参与自由窗不动。`restoreTargets`不能无条件覆盖后来取得直接操控写权的窗口，退出只归还本次租约。
6. 预览移动期间可见真实正文按实际呈现命中；存在正文按住或用户抓取时先按现有仲裁撤/暂停冲突预览，不让后台预览在同一capture下搬动窗口。点击原业务正文正常工作，不因预览hover自动提交，也不让确认点击导航与预览互相争写权。
7. 应用时仍走预检→真实尺寸准备→逻辑提交→协调运动，修改`prepareHandoff/publish`：保持可见、角色不变的A不参与全体fade-zero；B在本次真实目标帧就绪后从实际来源位置进入，GHOST随交接退出。不能先restore A到旧位置再执行入组，也不能因为membership对象引用变化就把全部A淡没。
8. 真正进入后台的成员、退出当前工作集和聚焦任务交换仍按原冻结/首帧交接。增加一种“保持可见”的交接关系即可，不添加独立事务管理器。resize部分成功依然沿原repair记录真实事实，取消预览不假反向resize。
9. 在A已运动但拓扑未提交时，`ShellRegionPresentation.sync`的区域底栏/导航应依附候选与实际呈现包络连续更新，不能跳到另一成员中心；候选未建立管理区域的首次自由→管理不偷建永久空region。已有region在预览中不另起参考。

## 8. 第四纵向切片：底栏、下方菜单与右侧导航

依据产品§3/§9，架构§8/§10。

### 8.1 必须明确的三个动作

- **菜单：**窗口底栏下方的模式/加入/移出/工作区/任务/预览作用域与应用/取消；再次点击切回。区域菜单属于区域，成员菜单属于当前业务窗，工作台是同一命令的等价入口。
- **整理：**不打开模式菜单，直接选中所属成员并进入边角编辑，或从区域底栏进入区域整理；再次点击/完成退出。编辑目标与作用域归桌面状态，菜单开关归原呈现生命周期；两者不能共用含糊menuOpen。
- **关闭：**成员只走`scene.closeWindow(id)`原保存/真实关闭流程；不关闭整组。区域提供明确“退出管理/解散”菜单动作，不伪装成业务关闭；常驻工作台无关闭/最小化。

### 8.2 复用组件但不保留旧硬隐藏

`ModelWindowToolbar`继续作为自由与管理成员的唯一底栏组件，删除`!managed`导致成员菜单/关闭完全不可达的分支，改为中央角色能力。`ShellSceneController.chromeExposure`不能再把所有管理左右段强制NONE；`ShellComponents`负责普通发现、展开动作、选中整理和捕获中的曝光。底栏hover可以展开菜单/整理/关闭按钮而不先改变应用输入焦点；展开不是点击、导航或加入。

保留永久TITLE/DRAG owner、按钮与拖动碰撞分离及单层胶囊。现有LEFT164/TITLE224/RIGHT88dp合计476dp没有容纳新增独立菜单按钮的富余，不能把两个文字按钮硬挤进原164dp左段，也不能用改角色时AttachmentPanel动态size造成再次拉伸。沿原三段蓝图统一重新测量：新增菜单用明确图标+无障碍名称，或按真实内容增加整条创建时宽度；同一实例角色切换保持尺寸，实际布局、hit、raster、`titleRect`和包络共用这份度量。不预定像素宽度为API合同，不把224dp等历史常量断言当产品需求。

### 8.3 菜单锚点和区域拆分

窗口菜单从`ModelPanelAnchor.RIGHT`迁到BOTTOM，但**不能只换枚举**：`ImmersiveScene.mount`中当前BOTTOM位置是正文底边外.12m，现有底栏中心间距为GAP_M=.125m且自身还有高度，两者会重叠。使用已测底栏实际下沿+统一间隙定位菜单上沿，按窗口局部坐标跟随同一位姿；窗口尺寸/角色变化重新计算，而不在每个菜单手写offset。继续340dp正常米制测量，列表必要时有界滚动，应用/取消保持固定可达，不压字、不伸成全场透明面。

区域原`controlsKey`的右侧大面拆为：右侧紧凑导航（左右窗、上下工作区/任务，保留导航带滚动入口）＋底部共享胶囊/动作栏＋其下按需管理菜单（模式、成员、尺寸、总览等）。复用原组件Host raster、ModelPanel和帧提交协议，按实际可见面分配资源；右侧不保留第二份管理列表/应用取消。区域与成员底栏沿同一展示/展开能力实现，不要求假造业务WindowRecord，也不要求它们拥有完全相同按钮。

菜单/区域面变化继续显式`ModelPresentationFrame`请求真实HardwareRenderer提交；不能以Compose状态变化假设独立GPU纹理自动刷新。菜单退场先撤实际命中，再退画面和资源；菜单从底栏移入后不得因底栏hover Exit立即消失，开关/取消/明确外部关闭沿原生命周期。新节点的hit、draw、occlusion和shader全部按现有owner精确退役，不保留透明旧右侧面。

## 9. 第五纵向切片：视线高亮稳定与缓动

依据产品§9/§11，架构§7/§8/§10。

现有`ShellGazeMotion`已提供固定64槽、240ms窗口、至少160ms停留、RMS/漂移稳定评估、临界阻尼与0.2°死区；`ShellGazeOverlay`只用于正文光标，遇到frame target会hide，因此**不能直接把光标位置喂给边线**。`ShellWindowFrame`已有55ms左右alpha变化，并不等于位置稳定滤波。

采用同一个纯计算滤波模型的独立视觉实例/状态，不复制算法、不绑定光标开关。Stage集中处理当前实际frame目标及所属局部平面；同一窗口边缘持续移动保留滤波连续性，跨窗口/平面/代际则重置或先退旧亮度再显示新目标，不把两个窗口的局部米坐标直接混合。初始沿用现有240/160ms和阻尼参数，属于可调默认；验收用扫视/停留/沿边移动，不声称已经与用户感受一致。

原始命中仍即时供输入与控制发现，滤波结果只决定视觉光晕中心/激活邻域及亮度；点阵贴片继续按固定格距对齐、格点不跟着平滑坐标滑动。新鲜近手样本优先使用原低延迟反馈，真实pinch确认立即锁定所属控件、增强亮度，不等眼动窗口；抓握期间视线移开不清捕获。样本过期、权限/模式变化、pause/Stage退出清理视觉状态，不写盘、不额外订阅眼动provider、不新建逐窗协程、Surface、逐点Entity或Mesh上传。

## 10. 第六纵向切片：连续边角编辑与释放吸附

依据产品§4.3/§7.3/§9，架构§5～8。

### 10.1 共享外壳和操作分流

保留`ShellFrameLayout`四角/点阵几何与`ModelWindow`自由缩放动画，抽出确实需要复用的“连续预览几何＋灰色替身＋提交”接口，而不是给管理窗再造一圈新Entity。`ShellComponents`增加或明确管理编辑frame语义；不要为了显示角标把整个FREE_FRAME无条件开给管理窗，从而让旧自由驱动绕过拓扑。

现有管理窗在`ImmersiveScene`进入`ShellSceneController.beginManipulation`，该通路主要是成员位置重排，不能把resize control也当标题拖动。入口按control语义分流：成员标题→现有重排，区域抓手→整组pose，四角/分隔→同一尺寸编辑草稿。自由窗仍用成熟原路径；聚焦编辑用连续宽高，不量化到无界格。

`ShellWindowFrame.start`目前非DRAG全部登记为FREE_FRAME，组件策略只在自由角色曝光；改为公共几何上的明确“管理编辑尺寸”能力，不让普通管理成员平时就获得无约束自由边拖。列/行包络要包括新启用的角标外移和真实hit足迹：当前格间距.04m、FRAME_OUTSET=.05m、CORNER_HIT_SIZE=.08m，不能仅按正文留缝或看着角标没碰就假设命中无交叠。复用共享精确命中裁剪与真实优先级，不缩正文、不粗暴扩大热区，不为管理角标另起排序器；是否需要编辑态邻位让位由同一包络求解决定。

### 10.2 连续草稿与联合求解

抓角成功后采样本次实际显示位姿、真实contentGeometry、对角锚点、所属行/列、现有跨度和版本，保持同一pointer/capture/resize lease。连续手部/鼠标位移先换算到该窗口实际局部米制；灰色替身沿现有120ms淡出/180ms恢复动画（系数可沿既有减少动态规则），当前抓角始终跟手，不先floor/round。不得每个Move `request(ResizeColumn)`或把整数`ShellDesktopPlan`当连续草稿。

宽度改变同列共同宽度，因此连续草稿覆盖该列所有受影响成员并协调相邻列让位；高度改变目标成员并受行总容量/叠放相邻成员约束。列内叠放不能为某成员暗中生成独立宽度；不能做既有列无解时自动拆列、改归属的隐式补救，需原关系无解则明确不可放。为了保持拖动连续，直接操作成员由现有RESIZE写权呈现，邻位由统一DESKTOP运动；所有几何写入仍有唯一出口。

松手时以连续内容尺寸为目标，在真实合法格集合求最近跨度：先算同列宽交集及高度容量，再选满足约束的联合(w,h)。目标可用局部米制宽高平方距离确定，相同距离优先原跨度、再固定次序；不无界枚举桌面、不每帧全量复制。可显示离散目标提示，但不能把当前灰窗跳到格上；仅释放后从当前草稿平滑吸到目标。

保持被抓角连续跟手与对角锚定的草稿，不为沿用从左上打包的提交循环而让左/上角“拖了但角不动”。释放后最近合法布局可连带列/槽重排，统一运动从当前灰窗到最终槽位；世界参考保持稳定，不通过重设参考抵消尺寸改变。所有草稿lease在最终计划接管前按本次身份归还，避免调度器跳过仍由RESIZE/DIRECT拥有的目标；取消不释放别人的新租约。

### 10.3 一次真实提交与终态

补一个明确的宽高联合编辑命令/计划，字段由实施者按现有命令风格命名。不要顺序调用`ResizeColumn`和`ResizeMember`：第一条改变修订、生成预览或开始准备会使第二条过期/Busy，导致只改一轴。按钮、分隔条和四角都进入同一求解/提交边界，显式按钮可仍显示预览应用，拖角合法释放直接提交本次目标，不再要求绕到右边点第二次应用。

释放前不向Host/Guest请求真实buffer变化；释放后每个受影响业务窗只请求最终目标一次，沿`ShellTransitionCoordinator`等待真实首帧。`ModelWindow.previewResize/previewLatest`当前要求自由dragging/resizeStart且会更新geometry，需要分离可共享视觉草稿与正式geometry revision，不能假调自由begin/end让其额外保存freeLayout或自行提交。用原`ModelResizeMotion`表达灰色阶段，但只有桌面协调器发真实resize，不让两边各commit一次。

取消或无合法目标时撤草稿，从当前呈现返回已提交几何/位姿，释放本次捕获和lease，不改跨度/偏好；追踪失效、成员关闭和Stage退出沿同一终态清理。真实提交后若部分失败继续原repair处理，不假回滚，不以灰窗或旧帧认证新内容。固定轴只显示合法能力，无有效resize的固定窗不显示虚假角标；额外输入法/模态不会被缩放流程强制关闭。

## 11. 文件修改顺序、依赖与删除清单

建议由一个集成负责人按下列顺序实施，每步纵向完成源码与调用者，不把多个长期半成品分支并存。若后续使用子代理，纯输入诊断与纯布局计算可独立研究；`ImmersiveScene/ShellSceneController/ShellComponents/ModelWindow`只能一个集成owner修改，交叉修改先固定命令/草稿契约；不要机械按每个小按钮拆代理。

|顺序|主要文件/符号|交付与依赖|
|---|---|---|
|A|`ShellRegionPresentation`、`ModelImeEndpoint`、`ImmersiveScene.controlPointer/finishRaw`、`ModelUiInput`、必要的`LinuxImeView`|修纯pose误用IME-enable门和非拖动控制Up遗漏，确认首击链与有界诊断；不扩大IME协议|
|B|`ShellCurvedViewport`、`ShellSceneController.freshReference`、区域drag、`ShellDesktopDefaults`、`ShellDesktopController`、`ShellTilingLayout`|直立参考/投影/抓取一致，首次默认尺寸与记忆优先；为后续预览给正确目标|
|C|`ShellDesktopController`预览边界、`ShellSceneController`预览呈现/prepareHandoff/publish、`ShellDesktopCards`、`ShellDesktopPresentation`|来源分类、A真实让位+B灰窗、GRID总包络、取消/应用连续交接|
|D|`ModelWindowToolbar`、`ShellFrameLayout`、`ShellComponents`、`ModelPanels`、`ShellRegionPresentation/Controls`、`ImmersiveWorkspace`挂载、`ShellDesktopControls`及strings|底栏三动作、下方菜单、区域面拆分、自身就绪，删右侧旧管理面；依赖A/B/C|
|E|`ModelUiInput`、`ImmersiveScene`、`ShellDesktopController.Center/Select/Navigate`、`ShellSceneController`、`ShellTransitionCoordinator`|确认点击终态走已有Center，纯视口不准备正文/撤BODY，运动中再次按住稳定；依赖A/B/C|
|F|`ShellGazeMotion`、`ShellGazeOverlay`、`ImmersiveScene.updateShellOverlays`、`ShellWindowFrame`|共享滤波模型、边线视觉独立状态，近手/输入无延迟；可在契约固定后独立处理|
|G|`ShellLayoutDividers`、`ShellSceneController`管理编辑、`ShellDesktopCommand`、两布局策略、`ModelWindow/ModelResizeMotion`、frame与组件|连续草稿/联合宽高/释放吸附/一次真实提交；依赖B/C/D|

必须同时移除：旧的“管理成员左右按钮永久NONE”硬分支；菜单只允许`!managed`；成员菜单RIGHT锚点与区域右侧完整管理列表；菜单和拖动各自一套预览运动；所有affected一律GHOST；保持可见加入时全体fade-zero；普通首入默认natural/平均preferred；拖动中整数吸附驱动；以inputActive泛称区域忙的判断。保留仍有效的明确尺寸/模态/真实捕获保护，不借删除旧分支撤安全合同。

实施后的两处有意保留：分隔条仍按格预览、松手一次应用，没有改成连续草稿（它是与四角并列的离散入口，仍只提交一次真实尺寸）；聚焦成员的四角复用成熟自由缩放（连续、一次提交，`commitFreeLayoutIfResized`对managed直接返回），不套无界整数格。两者都不复制桌面拓扑或第二套真实尺寸事务。

已读的`DesktopChromeBlueprintTest`中224/164/88dp与历史物理比率是实现常量锁定，不能为新按钮布局重新钉一套常量；删除这类偶然默认断言，保留/迁为真实“按钮与drag不重叠、动作可达、角色切换几何一致”行为。其它有效异步/协议/约束回归不删。

本轮已同步immersive模块AGENTS中的旧目标约定，实施仍须核对其它直接消费的模块规则和Debug解析器。新联合尺寸命令若接现有Debug桌面入口，应更新其显式白名单/参数解析和真实结果观察，不建立第二个Debug状态机；不为了调试额外设计公开产品API。被新默认影响的既有测试用真实应用min/max、fixed轴与已保存跨度构造约束，不把自动尺寸常量重新钉死成金样。

## 12. 验证与交接

### 12.1 授权与构建

本Plan本身不授权任何测试。新会话默认静态检查、Debug打包与保留数据`--no-launch`安装，测试由用户完成；单测源码编译与运行须明确区分。仅在新会话用户明确授权时运行下述窄测试/设备验证，不把“可以看日志”扩成自动重放、开窗或截图授权。Release不在范围。

复用现有Linux工具链，不执行包含测试的完整build-linux.sh。同一Shell中按行运行：

```bash
source scripts/lib/linux-common.sh
configure_java_proxy
bash SpatialStudio/gradlew -p SpatialStudio :app:assembleDebug :spatial-window-host:compileDebugUnitTestKotlin checkModuleBoundaries --console=plain
./scripts/install-linux.sh --configuration Debug --no-launch
python3 scripts/check_todos.py
```

设备按新会话明确指定入口选择；用户再次要求Windows ADB时，复用WSL→Windows skill runner与被忽略本地工具配置、先核实USB目标，不把本轮serial或路径抄到代码/文档；不用Linux `adb connect`、不改防火墙，不在安装后顺手启动。签名/安装失败保留数据，不卸载、不清rootfs/Linux home。

### 12.2 窄回归：只覆盖真实消费者合同

|路径|复用测试文件与行为|
|---|---|
|捕获/首击/确认点击|`ShellInteractionTest`、`ModelHostSpatialActionTest`及现有控制终态回归；非拖动控制Up即释放、无需Final兜底才可点正文；已持target的Up丢target仍配对，Cancel不点击，激活非焦点Host同击投递，drag/scroll不居中、双终态只提交一次、纯导航不撤BODY、运动中按住稳定。只为未覆盖的行为补小回归，不写mock回显或源码字符串断言|
|直立与默认尺寸|`ShellCurvedViewportTest`、`ShellRegionReferenceTest`、`ShellTilingLayoutTest`、`ShellDesktopControllerTest`；不同高/包络/非identity owner下normal/up不变量，首次一致尺寸、有效编辑保留、fixed/max/同列容量无解真实拒绝|
|预览与提交|`ShellDesktopCardsTest`、`ShellTransitionCoordinatorTest`、`ShellFrameSchedulerTest`；已有A无GHOST且目标改变、新B有GHOST、取消源拓扑不变、应用不中断A、旧预览不能覆盖新直接操控，resize仍等真实帧。删旧“affected全部ghost”测试合同，不反向固定实现|
|外壳/菜单|`ShellComponentsTest`、`ShellFrameGeometryTest`、`ModelPanelEnvelopeTest`、`ModelWindowChromeTest`；编辑角标可用、旧自由驱动不可用、菜单在底栏下且不交叠、菜单不显示时region抓手仍独立可用|
|连续尺寸|`ShellTilingLayoutTest`、`ShellFocusLayoutTest`、`ModelResizeMotionTest`、`ShellTransitionCoordinatorTest`；草稿连续、释放最近合法格与确定tie、宽高联合、每窗一次请求、取消零请求、真实失败不假成功；聚焦不量化|
|视觉滤波|`ShellGazeMotionTest`；重复时间戳不加置信、扫视不跳目标、停留连续收敛、丢样本退场、跨平面不混坐标、近手/确认不延迟。测试纯模型，不能声称光学通过|

获授权后仅运行受影响类，最终集成一次，不每个分片中途重复全套。不要增加字符串/截图金样/默认常量测试；UI几何和米制的最终画面仍由真实表面验收。

### 12.3 用户手测顺序与停止线

优先复用文件管理器和终端两个用户现有窗，不自动额外开窗；多成员可用性可在用户后续自然增加第三窗时覆盖，不自动弹出矩阵。以下不是Agent当前可执行命令。

|检查|用户操作|通过标准/失败时只收什么|
|---|---|---|
|首次点击|进入Full→拖工作台→不先点其它窗，直接点首页最近应用|第一次即执行原动作；失败只读该操作的Host target/capture/blocked/onClick边界，不要求反复启动|
|焦点与共享抓手|终端点一下→拖区域；文件管理器点一下→再拖|两次均可抓且Linux输入/组合不被清掉；失败取单次拒绝枚举，不清数据|
|预览|文件管理器已无界→终端菜单加入当前工作区→取消一次，再生成并应用|文件管理器真实窗平滑让位且无灰副本，终端只有目标灰候选；取消回源，应用不闪没/跳回|
|默认尺寸/直立|两不同源尺寸普通窗首次入组，换人位抓拖后释放|默认宽一致、行最大合法正文高、全部垂直地面；转头无追随、释放无回跳；fixed例外明确|
|下方菜单|注视成员/区域底栏→点菜单、整理、菜单内应用取消|菜单只在底栏下且可读，整理显示边角而非模式菜单；右边仅紧凑导航；成员关闭不关整组|
|点击居中|看向邻窗不点，再pinch/Poke点击；拖选/滚动一次；用右侧左右切换|看不动，确认点击结束后同样居中，正文原操作执行，拖选/滚动不误导航；再次按住不滑走|
|边角吸附|整理→抓角跨过几个格中间位置→松手；取消一次|拖动连续、灰色替身与自由窗同节奏、松手最近合法格；同列共享宽不分叉，取消不改应用真实尺寸|
|眼动缓动|快速扫过边缘→停留→沿边移动→近手pinch|扫视不闪跳、停留渐显、局部光晕平滑，固定格点不漂移，pinch立即增强；关闭光标不关闭边缘反馈|
|聚焦共享路径|用已有窗切聚焦、开底栏菜单/整理并缩放|成员仍共同展开，公共输入/菜单/灰色缩放有效，尺寸不吸无界网格，点击不重新排任务|

只有用户明确允许Agent测试时，才先读`scripts/AGENTS.md`次数与窗口预算，声明受影响路径、轮数与停止线；不因公共模块变更扩整套矩阵。实际像素、实体pinch、光学直立、动画观感和性能分别记录，注入accepted、编译和局部GPU图不互相代替。先前有限通过只归先前成品。

## 13. 实施完成时同步的位置

更新`SPATIAL-SHELL-IMPLEMENTATION.md`实际代码职责和本Plan各切片真实状态，`docs/guides/desktop/SPATIAL-SHELL.md`仅在功能确已实施后更换操作说明，`progress.md`保留当前结果和直接下一步。已有任务只在原条目更新，不复制需求清单；设备新事实写真机分册与索引，没有运行就不新增“通过”。本轮只读证据不冒充修复验证。

完成交接应列明实际静态检查、Debug构建和仅安装结果，以及上表待用户手测项；首击若仍缺因果证据，明确保留“待定位”，但不得漏掉其余已能实现的交互。未明确要求不提交、不push，保留用户其它会话改动；删除自建临时脚本/无用导出，机器路径与原始日志只留忽略目录。

---

[上一节：问题定位、所有权与输入](ownership.md)
