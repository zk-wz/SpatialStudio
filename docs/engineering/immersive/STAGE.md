# Stage、环境与恢复

[工程约定](../README.md) · [模块职责](../../../SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/immersive/AGENTS.md)

## Stage 与工作区

管理 Stage 中的窗口几何、GPU 呈现、输入捕获、底部标题/细柄移动与四角缩放、附属面板及局部遮挡策略；窗口身份和 Guest 协议仍由既有窗口模型与 LinuxSurfaceSink 承担。

不启动第二个 SRT 或 Smithay，不创建 PICO 源窗口，不转发输入到 LinuxContainerActivity；View 位置保留原点后转换到 identity owner，再执行完整平面逆变换。

交互目标与实施依据见[可用性Plan](../../plans/desktop/usability/README.md)及其引用的正式设计，当前实现与后续整理修订以[实施映射](../../design/desktop/implementation/README.md)为准；代码、构建与用户反馈分别记录，不据此提升逐项运行 Gate。

管理成员底栏/边角、真实让位预览、所属层轨道姿态和显式导航旋转按新设计执行，不恢复已被替代的“管理成员隐藏全部动作”规则。

WorkspaceController.switchSpace 在 Main.immediate 执行整笔窗口/Stage 事务；环境预约的 take/close 及 Entity.valid/destroy 同属 Main，调用方的 finally 也必须在 Main，不因 reserve 内部曾切 Main 就认为返回后的线程已改变。文件读取和预载保留 IO，取消和失败仍精确释放预约，不吞 SDK 线程错误。

场景注册不是进入就绪：本次 STARTED/SUPPORTED 真实 HMD 回调及导航球定位、导航栅格真实 GPU 首帧完成后才 markReady，暂停/解绑撤销。定位不得用绝对头显高度猜测有效性；追踪回调只写本会话 volatile 样本，主线程 tick 改 Entity，暂停移除监听并隔离迟到样本。Shared 入口在整个事务成功前保留，失败关闭本次 Stage；已就绪时不重复 openStage，首次眼动授权在导航就绪及切换完成后请求。

## 真实背景与场景切换

Full 场景路径固定 Progressive 并保留同一个 Stage，当前透视时原生沉浸度仍可调；用户已停止动态锁定尝试，改要求返回透视自动设 100%，公开 SDK 无当前比例 setter，I09 受限；不能修改本地状态冒充系统值或重建 Stage 充当原地重置。PassthroughBackdrop 持有一对 Portal/PortalWorld，环境挂目标世界，窗口及输入保留在原 owner；场景父节点按显示帧渐变，不渐变 Portal 或工作区。

EnvironmentPreparation 只预检/预约透视背景，选景不得重建或关闭 Stage、打开 launcher；bindLauncherContext 继续只负责原快捷键及重启引用。资源、实验 API 及手测边界见[场景过渡](../../research/environment/full-stage-environment-mode.md)。

Full 入口只预检并预约 PassthroughBackdrop，保存场景在 Stage 内透视下异步校验/加载；EnvironmentPreparation 只持有一份可被 Stage 消费的背景预约。PassthroughBackdrop 以球形双面 Portal 和兄弟 PortalWorld 承接真实背景，Portal 表面与目标世界都保持 Stage 单位变换；环境放入该世界，窗口与输入留在原 owner。

环境候选完成完整加载、计数、交互剥离、眼高及排序后零 alpha 挂载，再按显示帧渐显；不等首页 GPU 帧或以固定延时冒充加载完成。旧景先等待全部透视开口平滑收合并提交空遮罩，再渐隐到透视并保留到新景成功，部分显示候选取消后也先渐隐再释放；准备 Mutex 串行清理中的 IO，Bundle 与未接入对象按 Main 寿命释放，见[加载与透视过渡](../../research/environment/full-stage-environment-loading.md)。

环境页由普通 Host 窗口承载，复用 WorkspaceControls；首项内置透视经 clearSelection 取消候选/清除保存，渐隐环境但不重建 Stage 或设系统沉浸度 0。当前 Full 保持 Progressive100、原生 0～100 可调；锁定尝试已按用户要求停止，现要求虚拟回透视把系统当前比例设 100%，但公开 SDK 缺少写入口，I09 受限且未实现，当前仍保留此前系统比例。

窗口层只消费固定描述和已核验文件，不联网/写偏好，不调用系统内部环境接口；只用环境父节点 OpacityController 渐变，Portal 和应用 UI 不随应用过渡隐藏，原生 0% 仍影响全部 Stage 实体。加载或取消失败恢复保留旧景，保存失败沿来源语义明确提示未记忆；新景渐显完成且 ticket 匹配后才 applied。Portal 继续使用已确认的背景排序策略，Stage 退出释放 Portal、Mesh/Material 及所有环境根；原 Back/Shared 退出事务保持，实验透视与最终层序/IBL 待用户手测。

WorkspaceEnvironmentSource 的 deactivate 只通知应用层解除当前场景缓存占用；窗口层不读写共享缓存或删除材料。场景根及 Bundle 仍按既有生命周期清理，释放资源不改变选择或触发 Guest 操作。

## 环境层序与定位

环境作为工作区背景：窗口可见叶关闭深度写入，Live 正文、附件及预览的深度读取依据物品与窗面关系由 ModelWindowLayers 决定，焦点和尺寸重建继续应用当前决定。窗口全部实际叶通过 ModelWindowLayers 共用正投影槽及子层序，不用跨过观察点的公共偏置；环境 Model/Particle 统一通过公开 DrawOrderGroup 及零透明参考 Entity 建立远于最大真实/虚拟窗口排序距离的参考，保留原组内顺序，原可见模型、材质深度和眼高补偿不动。

参考节点由环境根销毁，注册随取消/换景/退出释放，安全余量足够时不逐帧写参考 Transform；依据和未验边界见[环境层序](../../research/environment/full-stage-environment-layering.md)。

官方环境原始模型内部变换保持，观察原点通过环境专属外层 Entity 转为 Stage 定位基准：SpatialView 接入后用本次首次有效真实 placementPose、公开 owner 坐标转换冻结一次眼高，只平移环境 Y；换景复用、暂停不跟头、下次 Stage 重新取样。

未取得有效定位时等待，不硬编码 1.6m 或用整景包围盒最低点对齐；不改 workspace owner 或应用窗位置，不记录/保存实际眼高与位姿，具体依据见[环境高度](../../research/environment/full-stage-environment-placement.md)。

## 局部透视

仅导航环境页底部提供「添加透视窗口」手势入口及 Stage 内稳定 ID 的管理列表，[局部透视窗](../../design/desktop/FULL-SPACE-PASSTHROUGH-DEBUG.md)每次创建固定独立区域，首次测距确定完整开口后沿环境渐显从内部中心等比放大；无空间窗口控件、输入或碰撞。

点列表条目短暂高亮其真实轮廓，选中后在全部透视窗口条目之后显示删除卡片，可独立删除；入场与删除共用按帧时钟的真实轮廓比例，删除从当前比例收合目标开口并释放资源，其他区域仍正常显示。手绘开口只允许一条完整的凸边界，单窗遮罩沿边界连续成环，多窗共用固定透视球与扣除开口并集的环境遮罩。完成或取消首次测距后停止网格扫描。

环境存档记录已呈现且未删除开口的原点、方向、深度、角宽高与规范化多边形轮廓，背景切换期间临时收合不删除逻辑区域，新背景完全渐显后重新展开；导入期间另持有暂隐至模型及目标区域整体替换，使用原始深度及同一放大动画，同背景导入复用原加载实例播放背景过渡，未完成笔迹不保存，旧存档无开口字段按空列表恢复。

透视窗对小组件和内置桌子、黑板按实测平面逐片元裁剪；只有道具时也要生效。主 Stage 和 Portal 视觉副本使用同一覆盖数据，窗前不裁，边缘渐变。普通窗口和附属面板不参与；不以写全局深度或改碰撞、吸附实现视觉裁剪。

## 导航与物品

导航球的双光弧和柔光只属于表现层，球与便签共用抓取弹簧，不缩放实际命中。导航右侧复用同一快捷区与输入路由：首次显示应用页并保留排序，同一 Stage 内再次展开保留上次选中页签，第二页「空间组件」用矢量图标和下置名称分组呈现小组件及空间物体，已保存便签从便签本左侧历史找回，不向应用目录注册物品。

内置道具贴面只依赖已放置的道具实例与局部坐标；自由窗、纸窗和模型复用同一套候选面。管理布局、窗窗吸附与道具贴面不能同时驱动同一姿态；不为贴面申请房间感知或定位锚点。透视开口自己的网格测距独立保留。

物品本体、锁定、道具承托、声环及已保存状态见[小组件与空间物体](../window/OBJECTS.md)。

## 运行证据

默认完成静态检查、Debug 构建和安装，再交用户手动启动和测试；安装带--no-launch，不自动启动或执行动态测试，见[根协作约定](../../../AGENTS.md)。实体注视、命中、遮挡和生命周期由用户手测，未验不标通过。

此前的固定坐标与尺寸试验记录：首页复用 Shared880×600dp 规格，默认物理宽高由公开像素米制差分及 S(1.75)决定，不统一 1.2m 宽。

首页与控制面板按[产品§2.1](../../design/desktop/experience/first-run.md#21-full-space入场与导航)使用场景固定轴和 environmentEyeHeight，首页及控制面板不随进场创建，展开导航独立入口按需创建或呼回，控制面板可再次收起；首次创建的固定位置与主动呼回分离，普通 Placement 继续恢复，有效场景眼高前不挂载导航，放定后不跟头移动；依据见[默认生成规则](../../research/workspace/full-stage-initial-placement.md)。

 此处描述该试验中的首页、工作台与控制面板，不代表当前 Full 仍有首页或工作台窗口。

既有常驻角色的窗口合同（不是新增工作台入口）：常驻工作台复用普通 ModelWindow/Host 栅格/Frame/toolbar 与真实尺寸提交，只保留 UI 多选，不伪造业务记录；persistent 角色不允许关闭/最小化。全局切模式、显式建任务和合并到任务保持不同命令，同模式 SwitchMode 仍不改变拓扑。
