# Shared 与沉浸工作区组件

> 更新：2026-11-02；任务：P6-039；SDK BOM 6.1.9，目标PICO Swan/PICO OS 6.2.0/API36。用户确认初版效果有效；组件接口、动画及缩放显隐进入后续实现，当前范围见[组件与缩放契约](immersive-window-components.md)，不继承旧Demo为新版全部通过。

## 1. 当前产品约定

默认入口仍为 Shared Space 的 PICO 窗口。主窗口标题栏提供“沉浸模式”按钮，进入后按钮变为“Shared 模式”；两边都先显示确认框，明确切换会销毁 SpatialStudio 中所有已打开应用窗口，未保存内容可能丢失。用户确认已经保存后，才关闭窗口并切换。模式选择目前为进程内状态，冷进程启动默认 Shared。

这是用户本轮确定的销毁式切换，不继续此前调研计划中的同窗口无损热迁移。窗口显示端可以重建，但显式切换不保留旧应用窗口实例，也不重新打开旧应用；rootfs、Linux home、软件安装及用户文件不被删除。确认后的 Linux 实例强退与普通窗口关闭是不同接口，普通关闭继续请求应用处理保存提示。

沉浸工作区是非默认 Mixed Stage，处于 Full Space；保留现实透视背景，不使用 Volumetric 外壳，也不创建 PICO Linux 源窗口。其它系统 Shared Space 应用窗口在后台；离开 Stage 后回到共享空间。Stage 内仅使用自有模型和无系统窗口壳的附着 UI。

## 2. 责任划分

| 层级 | 当前责任 | 不能承担的工作 |
|---|---|---|
| app-shell / Main / ManagementPage | 主窗口模式入口、确认文案、Stage 声明、现有应用中心及导航业务 | 不直接操作 Linux Surface 或重建第二个会话 |
| WorkspaceController | 模式状态、切换事务、Stage 就绪信号、重建期间模型摆放快照 | 不把等待超时当成功，不混淆模式切换和正常应用关闭 |
| SpatialWindowHost / ImmersiveWindowPresenter | 在稳定 WindowId 上路由 Shared 或模型端点，Linux 与 Host 界面统一入口 | 不在 Full 中回退打开 PICO 源窗口 |
| ImmersiveScene / ModelWindow | 实体层次、GPU/Host 呈现目标、独立位姿、输入所有权、拖拽、下角缩放与最小化 | 不启动 Guest，不按标题识别应用 |
| ModelGeometry / ModelOcclusionRegistry / ModelFeatherPainter | 同一几何版本、空间/像素换算、统一遮挡关系、整窗透明与GPU轮廓扩边/模糊、稳定碰撞 | 不使用固定 XY 补偿、扩大 AABB 或整窗透明度代替局部遮挡 |
| ModelPanels / HostedModelContent | 可复用附属面板、弹窗、确认与提示，以及现有文件/播放器/翻译正文挂载 | 不建立另一个包目录或安装管线 |
| LinuxSurfaceSink → CompositorHost → JNI → renderer | 真实 GPU Surface 和输入、版本化遮罩传递、最终 GPU alpha | 不记录输入正文，不以 CPU 截图串流替代应用显示 |

源码集中在 [immersive](../../SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/immersive/)，SDK 容器边界仍由 SpatialWindowHost 管理。主管理面板也使用 ModelWindow，具有相同的拖动柄和下角缩放能力；不另外保留一个静止的系统管理窗口。

## 3. 模式切换的实际流程

确认前不改变任何窗口。确认后设置 switching，暂停新的应用启动；应用启动或包事务进行中时确认按钮禁用。对 Linux 窗口使用已有、基于受信任实例身份的 forceStopApplication，对 Host 窗口关闭对应呈现端点；等待实际窗口注册表清空，8 秒仍未清空则显示失败，不进入另一模式。

进入沉浸时请求打开Stage，处理Allowed/拒绝/错误结果，等待当前模型呈现器的首页已定位、挂载可见且真实GPU首帧提交，再提交模式状态并关闭原Shared主窗口。超时则关闭本次已打开的Stage，保留Shared入口和失败状态；呈现器注册不再等同于就绪。返回 Shared 时先请求默认 launcher，关闭 Stage 并提交共享模式。切换失败保留失败状态；部分窗口可能已经关闭，界面明确提示这一点，不声称可以恢复已丢弃的草稿。

同进程重新打开应用时可以回到已选择的工作区；Stage Activity 重建时先同步退役旧呈现器，释放旧目标与输入后才注册替代端点，再重新绑定原生仍存活的 Linux 窗口；就绪信号在有效当前追踪采样及管理正文可见首帧后提交，暂停/解绑会撤销；已就绪时默认入口不重复openStage，恢复失败保留原入口与失败状态且不自动销毁保留的应用窗口，使用进程内位置/朝向/像素密度快照，不新建源 PICO 窗口。它与显式切换销毁窗口是不同路径。系统退出、进程死亡和重建的完整体验尚待手测，不承诺跨进程恢复全部 Host 界面状态。

## 4. 每窗组件与交互

```text
SpatialView
└─ identity owner（无碰撞）
   ├─ 常驻窗口列表（独立owner子节点，不可关闭/最小化）
   ├─ ModelWindow[主管理面板]
   └─ ModelWindow[独立应用 WindowId]
      ├─ root：位姿归属，无大父盒碰撞
      ├─ plane：Linux GPU VideoComponent 或 Host AttachmentPanel
      ├─ 半透明细底柄／接近展开的标题操作条（标题拖动，左右各两键）
      ├─ 左下/右下圆角 L 形缩放指示
      └─ 按需挂载的侧栏、业务面板、弹窗和提示
```

底部不再保留 Demo 的复位、倾斜、测试缩放等按钮。半透明细底柄及展开后的标题区域拖动整个窗口；只在拖动开始、过程和结束时根据当前头显位置计算朝向，松开固定最后位姿，空闲转头不继续转动窗口。未保存位置的新应用按系统普通默认放在当前HMD完整前向1.75m，大小依据自身像素尺寸及统一物理基准，见[生成规则](full-stage-initial-placement.md)。

只有左下、右下两个缩放入口，没有上角缩放。指示由可见圆角 L 形几何和精确命中形状构成，接SDK HoverEffect，初始隐藏，鼠标或授权视线靠近后平滑显示，拖动中保持，离开后淡出；视线遵循系统运行时权限，详见[接近显示](full-stage-feather-transitions.md#控件显示与视线权限)。按住拖动改变真实窗口尺寸。这里自定义的是模型角标，不修改全系统鼠标指针。实体注视能否达到预期手感需用户验收，不能以组件存在推定已通过。

缩放在模型局部坐标按下角位移计算宽高，尊重min/max，固定窗不提供有效缩放角标，另一上角固定。连续手势仅逐帧更新单层半透明预览和操作几何，正文渐隐并暂停点击；松手才提交最终内容尺寸，Linux等待对应目标真实内容commit、Host等待匹配尺寸的原生硬件帧后渐显，避免连续分配GPU目标。正文可交互前buffer、真实内容几何及输入必须一致，不以拉伸旧截图冒充最终内容；细节与验证边界见[缩放事务](immersive-window-components.md#缩放事务)。

每个窗口（含主管理窗口）默认仅显示底部半透明细横条，当前输入源的鼠标或已授权视线靠近后展开为浅灰标题操作条：左侧后退、最小化，中央单行标题过长省略，右侧置顶、关闭。同一永久原生拖动实体覆盖细柄及展开标题，左右按钮使用独立不重叠的碰撞，收起后仅保留局部细柄发现热区；Full Stage左侧操作面板按用户要求暂不创建，右侧已打开翻译会话保留。最小化停用整组呈现与命中，但保留Host正文组合和业务状态；正常关闭保留Linux应用保存交互，确认销毁式模式切换才使用实例强退。

常驻窗口列表直接挂在Stage owner下，不能关闭/最小化，不依赖主管理窗口存在。主窗口关闭后可重新打开，列表也能直接打开主窗口中的应用中心；运行应用可显示/恢复原对象。真正关闭的应用从应用中心重新启动，不以旧WindowId冒充存活实例。列表固定在初始空间位置，空闲时不跟随头部；Stage退出时统一清理。

## 5. 坐标与输入契约

沿用 Demo 已验证的两步位置变换：事件 View Local 像素位置通过 content.convertPosition 转为 identity owner 下的完整米制位置，再由 plane.convertPositionFrom 转为平面局部位置；点击位置不减去转换后的 View 原点。当前几何宽高为 w、h 米，目标像素为 W、H，x=(p.x/w+0.5)W，y=(0.5-p.y/h)H；父级变换只由完整逆变换处理一次。

拖动增量则刻意把两个端点转换到同一父空间后相减，形成位移，再更新该父空间下的窗口位置。位置与位移不能混用。ModelGeometry 将像素尺寸、局部物理宽高和 revision 放在一起，内容 mesh、碰撞和输入共用；旧 Surface 的呈现回调由既有 handle/revision 检查拒绝。

真实鼠标元数据按 pointerId 和事件时间关联，保留左右中键、侧键及滚轮；键盘只有一个当前所有者。按下后的 pointer 捕获继续处理出界释放，暂停/销毁时释放已按按钮和按键；悬停不抢键盘焦点。Linux 内容输入直接进入 CompositorHost，不转发给旧 Activity。实体 Back 和平台 Back 复用进程级去重；先处理所属弹窗，Linux 应用按冻结的 backPolicy 发送一次历史返回或正常关闭请求。鼠标 Back 未声明历史能力时请求正常关闭，Forward 保持 BTN_EXTRA，未知按钮不伪装左键。

IME 复用 LinuxImeView 的 InputConnection，以无 Stage 命中面的 1 像素原生编辑器承接焦点；没有透明全窗输入层。系统候选位置、全功能键盘、内置拼音、Host 编辑器与应用切换仍需手测，不能从物理键盘代码或旧版本证据推定本版已通过。

## 6. 两类遮挡与组件关系

当前实现以ModelOcclusionRegistry管理窗口及全部所属组件，以family作为唯一排序单位。创建与明确激活提升持久排序，移开鼠标不清空；点击拖动柄在进入拖动前也激活。低优先级前方对象遮住高优先级主体时整组接收羽化，另一方向按面积阈值整组渐隐，组内排除保持。

几何、成员生命周期、优先级或观察点变化后随显示帧合并最新请求，保持30帧更新窗口并复用未变结果。一个来源family共享GPU轮廓贴图，按固定十二方向扩边及纵横模糊后，以完整透视矩阵映射到正文、按钮、侧栏和角标；单圆已弃用。资源、原生参数及未证明项见[当前轮廓实现](full-stage-contour-feather.md)。

## 7. 可复用面板及业务接入

| 组件/业务 | 本轮提供 |
|---|---|
| WorkspaceAugment | Shared 使用现有 Augment；Full 使用对应模型的左/右/上/下附着面板 |
| WorkspaceAlertDialog | Shared 使用 BasicAlertDialog；Full 在所属模型前显示确认面板，以输入门控限制父窗，不添加透明阻挡实体 |
| ModelPopup / WorkspaceSpatialPopup | 模型附属非模态弹层；播放器设置已使用适配入口 |
| ModelToast / SnackbarHost | 短暂反馈与应用中心既有事务/启动消息；计时不取消业务任务 |
| FileManagerPopup/Subwindow | Shared 保持原路径；Full 使用模型附着菜单、模态文件/保存面板及选择操作条 |
| Guest 菜单/弹窗 | 继续由现有原生父窗合成处理；独立顶层独立模型，明确 parent 的 dialog/popup/subsurface 不额外开模型 |
| 文件管理器 | 提取原 FileManagerBody，两模式共用浏览、多选、文件事务及确认正文，不另造简化文件管理业务 |
| Host 播放器 | 复用 MediaPlayerContent、MediaSourceAccess 与 HostMediaControllerFactory；TextureView 放入模型附着正文，解码目标保持真实媒体尺寸，呈现 fit-center |
| 翻译与贴图 | 翻译复用原会话/ViewModel/正文；贴图使用自有图片模型；不是创建 PICO 窗口后隐藏 |

面板有自己的 key、所属窗口、尺寸、锚点和模态语义；离开组合时移除对应 attachment。模型关闭前先解除 SDK 管理的附着实体，避免父根销毁后再写入它们；隐藏通过停用/卸载完成，不依赖 alpha=0。菜单的精确光标锚点、点外关闭和各种复杂调用组合仍需逐项完善，现有基础挂载接口可以继续扩展。

应用中心直接复用现有ManagementPage、StoreController、安装目录、图标与标准启动路径；六项导航统一调用WorkspaceTabBar，Shared代理SDK，Full恢复独立浮动图标文字布局及公开SDK度量，不使用正文普通按钮排；缩放下限沿用管理窗口最小可用尺寸。Host附着面板声明准确像素尺寸和CENTER对齐，正文填满这份缓冲；几何、可见状态及附属面板测量尺寸在Compose中读取并形成挂载快照，变化后驱动SDK更新，未测量面板先停用。应用卡片与运行窗口身份分开；切换期间拒绝新的启动，常规安装与应用审核规则保持。文件管理器、播放器、翻译和图片的开窗统一走模型呈现分支，不静默回退 Shared。

## 8. 本轮检查与用户手测

首版仅静态构建与安装；本次用户已授权最小动态检查，新增10项状态机/面板定向JVM与Debug/模块/样式检查已通过，受限设备检查单独记录。默认部署仍用`./scripts/install-linux.sh --configuration Debug --no-launch`，不运行完整矩阵或修改用户数据，最终头显交互仍需按分册限定证据范围。

1. 在 Shared 打开两份可丢弃应用窗口，点击“沉浸模式”；先取消确认，核对窗口不变，再保存并确认，核对原窗口关闭、出现模型管理面板。
2. 先单击管理正文顶部的首页/应用中心/设置，核对六项导航存在且可切换；拖动管理窗蓝柄及两个下角。再从同一应用中心打开Mousepad和另一应用，单击正文/菜单及输入，移动和缩放后再核对落点；松手转头，窗口朝向应固定。
3. 分别指向/注视左下、右下角标并拖动，核对没有上角入口、另一侧上角固定；改变窗口尺寸后再次点击正文和菜单，核对光标无偏移。
4. 让两个窗口局部重叠并切换焦点，核对聚焦窗口完整、只有实际遮挡附近改变透明度，远处内容不整体变淡；点击遮挡区域不能被隐藏碰撞面挡住。
5. 检查每窗蓝柄旁的最小化/关闭；最小化后从常驻列表恢复。关闭主管理窗口后列表仍在，能重新打开主窗口及进入应用中心；已正常关闭应用从应用中心重新启动。文件/保存/About等弹窗仍依附父窗，普通关闭时保存/取消由应用决定。
6. 保存后点击“Shared 模式”并确认，核对模型窗口销毁、系统主窗口恢复；取消时保持当前空间。系统 Home/暂停/恢复、输入法与复杂弹窗作为后续手测项，不自动判定通过。

首版的仅安装证据保留在阶段分册；后续已获授权的组件/缩放检查见[当前专项](immersive-window-components.md#原生参考与验证范围)。不将旧Demo或初版的实体确认扩写成新增功能已经全部通过；Android Release、全部应用兼容、完整生命周期/性能Gate均未验收。

## 9. 依据与后续边界

坐标根因与此前实体验证见[模型窗口调研](model-window-feasibility.md)，首版故障及本轮静态修订见[阶段分册](device-validation-phase6.md#沉浸工作区交互故障与常驻窗口列表)，任务状态见[P6-039](../progress/phases/phase-6.md)。

已核对 SDK 6.1.9 公共接口及官方中文 [llms.txt](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)、[坐标转换](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间数学_坐标空间转换.md)、[Stage 声明](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-stage_声明-stage.md)和[2D 面板挂载](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_内容布局与呈现_将-2d-面板挂载至-3d-实体.md)。中文语料为 6.1 线，不把接口文档当 OS 6.2 的运行通过证据。

后续在既有组件上补充精确弹窗定位、交叉遮挡与双眼策略、Host 软羽化、键盘候选定位、截图工具完整迁移和中断恢复，分别维护 Gate；不重新引入源 PICO 窗口或第二个 Linux 会话。新增能力仍按当前协作规范交付静态修改、构建与仅安装，只有当前会话明确授权才由 Agent 测试。

## 本轮拖动与缩放修订

用户本轮报告位置拖动僵硬、缩放开始及释放后全透明和鼠标跨平面。当前静态实现及手测范围以[组件契约](immersive-window-components.md#拖动与指针平面)为准；原生轨迹和无限平面求交依据见[固件静态参考](full-stage-native-motion.md)，不把旧Demo或固件静态结论写成当前版本运行通过。

当前已按真实Host像素预算和密度分离逻辑/空间尺寸与栅格，保留业务组合，补齐停止阻尼、局部薄热区和导航动效；停止前定向结果见[本轮设备范围](device-validation-phase6.md#full-stage拖动随动与缩放透明修订)。用户现已禁止动态测试，后续仅静态；停止后不自动恢复设备或主机运行验证。

初始首页等待有效HMD位姿，按Shared普通默认沿完整前向1.75m生成，使用880×600dp及统一物理尺寸基准，有效位姿前不挂载首页附件，见[默认位置与大小](full-stage-initial-placement.md)。窗口拖动及惯性显示上限15m；按住移动柄时滚轮调整远近，其它正文滚动不接管。默认位置与大小已完成静态修改和编译，并随后续鼠标及触控板版Debug保留数据仅安装，尚未运行验收，见[交付状态](device-validation-phase6.md#full-stage默认位置与尺寸静态修订)。

鼠标真实Move缓存最新绝对点并按显示帧进入原生底柄跟随及独立释放惯性，SDK不重复累加同包delta，见[鼠标依据](full-stage-mouse-native-motion.md)；滚轮仍显式调整距离；缩放继续使用按下延展平面；空间手势以SDK角向、独立原生径向替换、平面抓取锚点和独立释放惯性适配，见[WorldSpace依据](full-stage-native-motion.md)。窗口组采用恢复的仿射距离曲线并按固定生成基准归一，不改应用buffer；运行时配置与绝对物理标定仍待确认，见[距离证据边界](full-stage-orbit-projection.md#距离尺寸补偿与固件证据边界)。灰色缩放预览前移并关闭深度测试，无pendingTarget的内容帧不能提前隐藏仍在进行的预览。

## 8米、随帧更新与Host统一材质

当前Host正文和附属面板使用真实GraphicsLayer→GPU Surface→独立Stage VideoMaterial呈现，SDK附件保留布局与真实二维组件，实际Stage碰撞面按持久主体优先级扣除覆盖区域，输入只交给实际命中实体的所属UI；最高主体关闭材质depthTest，旧internal ignoreFeathering适配已移除。羽化按照显示帧合并最新请求，不再固定5Hz，源轮廓和接收图像缓存复用；具体逆向证据、资源预算及本版手测见[当前记录](full-stage-eight-frame-host.md)。

当前优先输入、Host最终Canvas合成及当前root保留、TextureView帧通知、附属面板层序和可移动常驻列表见[公共修订](full-stage-priority-input-host.md)。本版仍只进行静态检查、Debug构建和保留数据安装，运行效果交用户手动确认。

当前鼠标落点与点击所属平面的一致性由[原生命中平面](full-stage-native-hit-plane.md)维护；旧Host代理停用命中，窗口/附属叶复用真实碰撞差集，视觉羽化与业务GPU记录继续保留。本版实际行为及性能待用户手动确认。


## 进入就绪与空白边界

2026-11-04，用户报告偶发进入沉浸后眼前没有任何UI，刚触发一次；无本次日志、画面或固定步骤，Agent只静态分析，没有自行复现。静态发现attach在构建模型后立即markReady，早于位姿定位、附件挂载及硬件首帧；初始定位又用eye.y小于0.25m过滤，导致坐标原点在头部附近时即使真实数据有效也可能一直不placed。默认入口在模式提交期间还可能再次openStage，眼动授权原先也可能在首页就绪前打断启动。这些是启动链路缺陷，不等于已证明此次故障的唯一根因。

当前用HMDTrackingProvider公开DataListener接收本次启动后的采样，仅在STARTED/SUPPORTED且数值/朝向有效时定位，不通过y绝对值判定有效。SDK初始latestData为零位置、单位旋转的占位值；真实回调中的零高度则可合法使用。回调不在主线程，只写入本次会话的volatile数据引用，Entity变换仍由原主线程tick处理；暂停移除监听并丢弃本次样本，恢复新建采样会话，迟到回调只更新已退役的持有者，不能污染新会话。不保存、记录或导出位姿。

首页按[Shared普通默认](full-stage-initial-placement.md)在有效HMD完整前向1.75m生成，放定后不随转头移动。只有首页placed、未最小化、根启用、真实hostFrames大于零且当前bodyRaster可见时，才发布本次presentationReady；可见首帧来自既有HardwareRenderer真实commit及正文尺寸/revision/ticket核对，不以时间经过、空Stage帧或默认位姿冒充成功。暂停与解绑撤销控制器就绪，恢复时等待新采样；已有放定窗口不重新摆放。

显式进入开始先清旧ready，Shared主窗口保留到整个切换事务确认成功之后才关闭；8秒内未就绪则沿原失败路径关闭本次Stage并保留原入口。默认入口仅在没有已就绪呈现器时打开Stage；恢复拒绝/超时会记录失败并保留默认入口，不自动销毁保留的应用或伪造模式恢复成功。眼动授权请求延后到首页就绪且模式切换完成，授权/提供者生命周期和隐私边界保持原契约。

依据项目BOM 6.1.9、SpatialUI 1.2.5及6.1官方知识文档：DataProvider文档说明数据在当前Stage坐标系、支持更新回调和状态检查，DataListener API明确回调不在主线程。中文在线页面本轮无法打开，使用已安装6.1官方文档与锁定SDK制品交叉核对，未依赖内部timestamp读取或私有反射。来源为[DataProvider使用说明](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_追踪_dataprovider-使用说明.md)和[头显追踪](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_追踪_头显追踪.md)。知识库中的热恢复参考系延迟条目为草稿经验，不据此引入800ms/1400ms固定等待；延迟recenter及完整系统恢复实际行为仍待用户确认。

构建与保留数据安装见[本轮交付](device-validation-phase6.md#full-stage进入无界面静态修订)。用户手动检查正常进入、退出后再次进入、坐姿/重新定位后的首页位置；如启动失败，原入口应保留可操作且显示失败状态。首次眼动授权前应已有首页，允许/拒绝后都应能继续操作；既有滚轮、连续点击稳定性与拖缩问题继续按原记录待验。没有新增全场轮询、固定等待摆放或动态测试，P6-039及设备Gate保持开放。

## 动画流畅度路线

Full与Shared复用业务UI，但独立纹理提交承担额外工作。通用源与帧末提交改造后用户连续报告正文全透明，当前撤回该链路，恢复原Compose宿主内业务捕获及原Host队列；可见性复验与后续流畅度、线程所有权问题以[帧管线](full-stage-frame-pipeline.md)为准，不继承已撤回实现的性能承诺，P6-039保持开放。


## 底部标题条与置顶

2026-11-05，P6-051，按用户提供的展开/未聚焦参考图调整。细柄使用现有工作区中性浅灰的半透明色，宽10.4cm、高7.2mm，中心距正文底缘5.5cm；展开条400×48dp、物理宽46cm，沿用FileManagerColors浅灰底和深色文字，不复制PicoTheme配色。两侧各80dp区域包含36dp图标按钮，最小化使用单条下划线，中央224dp显示真实窗口标题，空标题回退应用名；主管理窗口显示主窗口标题。

接近热区含2.5cm边距，鼠标和眼手共用ModelChromeMotion：320ms展开、200ms收起，三次缓出曲线，无注视停留/点击门槛，离开550ms后收起。原生按下即锁定当前展开程度，HELD及拖动期间暂停外观变化，松手/取消后从当前值续播；底条按钮捕获也保持进度，失焦/暂停/关闭清理按下锁。交互模式以目标固件Settings.Global的spatial_interaction_model及变更通知为权威，仅系统眼手模式3允许获权EyeTrackingProvider采样与注视展开；鼠标模式6及其它/未知模式均禁止。切回眼手通过系统通知直接恢复，无需先点击应用；切到鼠标立即清除纯注视展开及保持计时，鼠标仍可通过自身接近展开。底条、普通按钮、导航和角标共用模式门控，系统模式已知时优先于旧事件来源；模式缺失/拒读不开放注视，普通事件可继续路由。UI/Guest/拖动/触控板捕获期间保留原归属，注视不抢焦点或模拟输入。读取眼动仍核对STARTED/SUPPORTED，离开眼手、失权、暂停或退出清理提供者；模式观察者暂停/退出解除，恢复先读当前模式，具体证据见[系统交互模式](full-stage-control-input-coverage.md#系统交互模式与注视互斥)。拒绝眼动权限时保留鼠标入口，不新增权限请求、不以头部朝向代替眼睛，也不记录眼动数据。后退复用Full已有返回策略及Guest声明，未声明时按窗口返回语义正常请求关闭；最小化保留窗口对象并由常驻窗口列表恢复，关闭继续允许Guest保存确认。

操作条由左按钮88dp、标题224dp和右按钮88dp三个稳定AttachmentPanel拼接，物理总宽与配色保持连续；panelVisibility停用隐藏条的实际显示/碰撞，不留下整幅透明命中盒。细柄和标题从收起、过渡到展开始终共用同一个原生DRAG owner及原ModelSpatialDrag，标题GPU显示叶挂到该owner之下但不另建碰撞或二维输入入口；细柄GPU叶也属于该owner，只有视觉叶交叉淡入淡出，owner不设透明度或原生hover缩放。细柄发现热区为13×3.2cm，展开时中央标题热区按原尺寸覆盖，左右按钮范围不重叠；按下冻结进度，捕获中不换owner或重设热区。标题GPU帧未就绪时保留细柄视觉，不能把整个输入owner设为opacity=0；Native标题继承family透明度一次，左右按钮继续各自运输到ComposeView。解除绑定先把标题显示叶移回Stage owner并停用，再销毁窗口根，避免组合晚退役重复销毁实体。展开保持只消费底条自身捕获或窗口拖动，首页导航/正文捕获不展开；按下/松开不覆盖最后有效鼠标接近点。横条与原左右下角缩放热区保持分离。

ModelFamilyPriority保持普通创建/聚焦不提升到置顶组，多个置顶窗按最近明确激活排序；置顶family及所有附件继续退出羽化发送/接收，切换清除旧遮罩、整窗透明及过渡依赖。实际显示统一由ModelWindowStack/ModelWindowLayers承接，普通和置顶的全部实际叶共用正投影槽及有界间距，不按层数减半；环境同步参考最大虚拟距离，真实位姿不改。默认置顶在前，仅普通窗同时近至少0.8米且不超过对应置顶距离60%时允许跨层；回到不足0.55米或超过70%时恢复，多个置顶层只连续跨过满足条件者。交换保留原base画面，以共享实时GPU资源的无输入视觉子叶320ms渐显，再提交层序，取消或反向从当前贡献继续；不再整family从15%渐显。原生命中在过渡中点跟随当前前景，捕获不改派。正文、标题、按钮、附件和重建恢复共同覆盖；参数、范围、GPU生命周期及未验项见[统一层序与距离例外](full-stage-window-stacking.md)。置顶标志仍随进程内Placement恢复，不承诺跨进程保存。

本轮联网读取官方中文llms.txt及直接页面，索引注明PICO OS6.1，项目仍为BOM6.1.9/SpatialUI1.2.5；官方说明系统悬停可能不通知客户端，因此复用既有已授权EyeTrackingProvider而不假设PointerEvent包含眼动。透明度沿用公开OpacityControllerComponent及GPU栅格alpha，不依赖新的内部SDK接口。资料：[官方中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)、[空间悬停](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_内容布局与呈现_为-2d-内容添加空间效果_空间悬停.md)、[透明度](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_渲染_透明度.md)；原排序与真实命中依据见[优先输入与Host图层](full-stage-priority-input-host.md)和[原生命中平面](full-stage-native-hit-plane.md)。

交付检查与未验范围见[本轮层序记录](device-validation-phase6.md#full-stage置顶统一层序与近距离例外静态修订)及[底条动画记录](device-validation-phase6.md#full-stage底条统一动画与连续抓取静态修订)。成功证据须由用户手动确认细柄默认显示、鼠标/授权视线展开与收起、长标题省略、标题拖动、四键行为、置顶完全不发送或接收羽化、多个置顶窗最近聚焦者直接遮挡以及取消后的正常层序；本轮停止线为静态检查、Debug构建与保留数据仅安装，不运行主机/设备测试，不修改Release或G0～G6状态。
