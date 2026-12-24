# 栅格、首帧与驻留

[工程约定](../README.md) · [模块职责](../../../SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/immersive/AGENTS.md)

## 正文与尺寸交接

窗口的尺寸交接阶段由 ModelResizeMotion 唯一可观察状态持有，正文及附件直接读取；实际首帧在 tick 外完成或最小化期间的真实提交在恢复时完成均立即发布，直接完成的桌面尺寸交接同步退役预览。禁止重新建立轮询阶段副本或放宽原帧票据、就绪及模态输入门。

缩放逐显示帧只更新连续呈现草稿，正文渐隐为灰色半透明替身，松手提交一次最终尺寸，真实内容帧后恢复；无界整理按本次固定对角提供局部网格，连续草稿保留对角，拖动期间选择合法粗格目标并显示真实标题与像素，松手只 Apply 已显示的同一 preview，随后由既有 scheduler 平滑归位曲面；未编辑轴与应用固定轴保持，聚焦不量化。管理尺寸由布局策略联合求宽高，角标/分隔条/按钮共用路径，不绕自由 begin/end 保存偏好或重复 resize；不以时间、旧 buffer 或 ACK 代替 commit。

附属层保留退出生命周期、源坐标及稳定 key，隐藏不留透明大盒。

Host 正文 AttachmentPanel 保持稳定 key 并用自适应尺寸，Compose 声明最终内容尺寸；构造 size 只在 SDK 首次创建生效，最大 2048dp。

Host 在原 Compose 宿主内以 GraphicsLayer 记录实际正文，在最终硬件 Canvas 离屏层施加 DstOut 后提交到 SurfaceRenderTexture，整体 alpha 只由独立可见叶 OpacityController 承担，以独立 Stage VideoMaterial 显示，SDK 原附件负责尺寸/布局及真实组件内容，输入由实际 Stage 命中实体交给所属 UI；不依赖代理 opacity 或系统 ignoreFeathering 旗标修深度。

帧确认关联彩色 GPU Surface 的真实 frame-commit 和正文 draw 尺寸/revision/ticket，不能用空 Stage ViewRoot 帧代替。正文不按尺寸更换 Attachment key 或重建业务组合。

Host 逻辑 geometry 与栅格 contentGeometry 分开；按实际 Stage 像素预算等比收敛栅格，保留精确物理宽高，正文/附属面板同步 LocalDensity，输入、Popup 与 SDK 挂载消费对应像素变换。缩放不重建业务正文或播放器解码 buffer；GPU 读回仅供用户显式窗口截图及 Debug 取证，不作为常规呈现路径。

## 栅格与提交

SpatialView 根声明只观察附件成员/显隐结构，尺寸、resizePhase、Popup 及面板动画依赖在 SDK update 的 Scene.mount 读取；不得为了复用闭包冻结这些实时布局输入。附件按当前 ModelWindow/ModelPanelEntry 对象复用内容函数并随成员退役清理，同 ID 新实例必须替换旧闭包；标题文本只投影所属记录并去重，modal/焦点/owner geometry 按所属窗口派生。

挂载只写实际改变的变换/显隐与父绑定，尺寸和 SDK 实体更替仍完整计算；Stage 逐帧姿态、Main 捕获/提交及真实 commit 保持。首开卡顿收益尚待用户手测，不据静态收窄认定性能通过，见[实施依据](../../research/graphics/frames/windows.md#单窗更新范围收窄的静态实施)。

ModelHostRaster 正文/按钮/业务附件的显示叶直接归 Stage owner；底条标题显示叶归永久拖动 owner，使用该父空间同步

SDK 附件完整位姿，仍位于 SDK 代理 RenderGroup 之外。标题解绑定先移回 Stage owner 再销毁窗口根，继承 family 透明度只乘一次；其它显示叶照旧逐帧同步完整位姿；窗口家族的 Live Surface 及控制叶由 ModelWindowLayers 同步深度读取资格。

SDK 附件保留测量/业务且不重复绘制彩色 UI，代理命中停用，实际 Stage 碰撞决定目标；Video 显示叶及无输入的实时视觉过渡叶用公开 SortAsUIElementComponent 统一排序，尺寸目标替换同步 refresh 过渡组件，源销毁前注销子叶；环境另由背景绘制组参考处理。

保留业务 drawWithContent 捕获和原 Compose 宿主，效果状态在 Stage 帧单独消费、初始捕获 withoutReadObservation 隔离效果依赖，源内容只由真实 draw 及显式 GPU 生产者失效；复制 Density/方向而不持有 DrawScope，最新内容/效果请求先合并再录制最终节点。

GraphicsLayer 及其共享子树的记录、提交、节点退役和 renderer 销毁同属 Main，不再创建 host-raster 工作线程；每面板一项执行/一项最新待帧，真实 commit 和当前根保留不变，不能把单独队列的串行当作跨线程共享安全。

动画覆盖、主线程 syncAndDraw 成本及原生崩溃恢复待用户确认，未验不得标性能通过；尺寸旧目标延后两显示帧释放，GPU 帧确认必须关联目标实例/revision/ticket；开销、输入与像素未验不能标通过，见[当前修订](../../research/graphics/full-stage-eight-frame-host.md)。

HardwareRenderer 的当前 root 不能在其自身 commit 后清空，后继 root 提交后只清理旧 root，异常不得 discard 仍被持有的节点；销毁 renderer 后释放保留根。

TextureView 等 GPU 内容生产者用 LocalModelHostFrameRequest 使所属业务捕获失效，不按固定频率轮询、不 CPU 读回；最新公共路径及固定 SDK 输入适配器边界见[当前修订](../../research/input/full-stage-priority-input-host.md)。

## 材质与动画

Full 管理主面板、导航、侧栏、对话框及默认浮层共用窗口模块 WorkspacePanelStyle.kt：普通组件调用 workspacePanelBackground，自绘 Canvas 调用 rememberWorkspacePanelBrush，不单独创建画刷或复制参数。背景 alpha 为 230/255，三段冷灰渐变与固定细颗粒，仅背景透色；画刷按面板 remember，不共享尺寸缓存。

此为用户接受的低开销近似，不是实时背景模糊或系统 Vibrant 复刻；不增加背景采集、场景渲染、纹理/Surface、时钟或离屏 pass，不改整组羽化/opacity。Shared 继续走原生材质，普通应用正文保持原色。

Full 导航按 SDK 原生 TopFront/TopCenter/-88dp 定位，固定最大画布内裁剪和 alpha 展开；选中项采用 fillPrimary/labelPrimaryLight，不能由父正文固定深色覆盖前景。原空间 RenderNode 的 hover 不会自动进入独立栅格，实际命中叶只向自己的 UI 发布局部鼠标位置，区域派生状态驱动可录制高亮，退出和隐藏清理。

独立栅格不能直接消费纯 Vibrant 角色。Full 控件通过 workspaceComponentColors 读取 SDK defaultColorScheme 的二维色值并传组件 colors/Canvas，保留全局 PicoTheme/LocalColorScheme 及 VibrantConfiguration。ModelRasterScope 统一指针和帧请求，不能覆盖业务前景或字体；ModelPresentationFrame 按客户端动效值请求所属纹理捕获，视频生产者显式通知；通用内部图层更新覆盖仍开放。

输入、原点与清焦保留原 Compose 宿主，不全场轮询或重建 Surface。路线评估及未验同步开销见[帧管线](../../research/graphics/frames/README.md)。hover 范围用未裁剪位置与实际 size，并接受 SOURCE_MOUSE/HOVER 及 Pointer 交互元数据，不能因此改派窗口。

Full 现用 Button/IconButton/Switch/Checkbox/Slider 统一经过 WorkspaceControls 委托 SDK，按字段解析纯 Vibrant、保留明确 RGBA 并终止无效 Vibrant 标记；Shared 保留原颜色。不得在新业务调用绕开此入口而重复遗漏未选中、禁用或高亮字段；自有可交互表面也使用可录制反馈，不重复添加内置控件的 native hover。

SDK 的 interaction/error/alert/passable 可为 Display P3，Vibrant 编码只接受 sRGB。颜色适配仅对已编码的 sRGB 去 Vibrant，纯 Vibrant 按字段回退，普通及广色域保留原值；不对所有 RGBA 无条件 withVibrant(None)，不以异常捕获或强制缩色域修参数契约。

## 资源与冻结

控制叶 Mesh 由 Scene 的 ModelResources 共享并统一 close，尺寸共用 ModelControlDimensions；每叶只借用 Mesh，私有材质/Surface 独立退役。画笔使用 64 虚拟单位，胶囊 256×64、角标 128×128，注视点保留 64×64；遮罩按实际纹理大小采样，不能把扩大光晕直接塞回 64px 纹理。

ModelControlVisual 私有 RenderNode 不含 Compose/View 子树，绘制器与节点在原串行控制队列创建、绘制和销毁，关闭前未绘制不初始化绘制器；真实 commit 后才 prepared，失效 Surface 不假报成功或自建重试时钟；不得据此把 Host 共享 Compose 节点迁出 Main。

正文/Host 共享单位显示 Mesh，只在独立无输入显示子叶施加目标宽高；命中、遮挡、resize 偏移保持原米制父坐标。显示排序/交叠在该子叶使用单位几何，不能再乘原宽高；Target 不得关闭 Scene 借用 Mesh。资源复用必须保留真实像素及两代 Surface 验证，不能只凭绑定与编译认定通过。

HostContentSessions 拥有业务状态，ModelWindow 只拥有本次呈现；park 释放实际 Entity、Surface、组合、命中、遮挡与绘制租约，不关闭 Guest、不清元数据或会话。恢复创建同 WindowId 的新实例，真实关窗才删除业务。驻留帧循环只遍历实际端点，普通隐藏 warm 至多两个；捕获、模态/IME、Guest 拖放、内容准备、运动、截图与播放媒体按真实保护原因保留。

ShellFrozenFrames 拥有冻结事务与独立 GPU 图像租约；Host 共享记录仍属 Main，Guest 复制只在既有渲染线程从认证 FBO 之后进行，不改原 L1 导入。GPU 完成与 frame-commit/消费栅栏分开；不以 CPU 读回或实时材质冒充冻结。低清缓存与全尺寸过渡分别有界，预约值不当作实际 vendor 内存；缓存不订阅源更新，迟到代际、关闭/取消/Stage 退出精确退役，失败不发布新拓扑。运动复用统一调度器，缩略图不是正文就绪或业务输入端点。

## 正文和附件的绘制顺序

Full 业务附件按同组真实绘制叶顺序叠在正文、尺寸预览及底栏上方。附件挂载变换更新后同步当前帧的排序和命中，移动整个窗口组沿原外部层级。

置顶 family 与全部附件退出羽化/整窗半透明评估，既不发送也不接收；切换时清除相关旧遮罩和过渡，普通 family 效果保持。ModelWindowStack/ModelWindowLayers 使普通与置顶全部实际叶共用正投影槽，起点 2R+2+S、family 间距 8R+4+2S，过渡叶占半槽；相邻子层的偏置间隔包含其中心距离的两倍。R 为当前叶最大中心距离，S 为各组最大子层跨度，不用欧氏抵消或指数递减槽，真实位姿不变，环境同帧参考最大槽。

聚焦管理成员或区域时，全部管理成员/区域控制作为临时前景组，绘制/命中/遮挡共同置于其它自由窗前；离开该交互焦点恢复原层序，不写持久 pin。其余情境默认置顶在前；普通窗必须同时近至少 0.8 米且距离不超过置顶 60% 才获例外，差不足 0.55 米或超过 70% 退出，只连续跨过符合条件的置顶层，不跨受保护层。多个置顶仍按最近聚焦，普通层带保留真实远近/原羽化。

交换保留 base 层，以共享原 GPU 网格/材质的无输入视觉子叶 320ms 渐显，完成才提交，反向连续；不再降低整个新置顶 family 透明度而漏出普通背景，不额外创建 Surface/Guest。命中在 50% 贡献切换层带，普通同带保留原优先级差集，捕获不改派。

隐藏/退出清理过渡，源销毁前释放视觉子叶，重建刷新其资源引用，标志仍随 Placement 恢复；规则和待验范围见[窗口层序](../../research/workspace/full-stage-window-stacking.md)。
