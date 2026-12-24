# Shared 与沉浸工作区组件

[空间布局与窗口](README.md)

> 本文记录 2026-11-05 历史方案。当前跨空间切换以[窗口交接](../../design/desktop/shell/presentation.md#shared-与-full-的窗口交接)为准。历史版本；P6-039、P6-051、P6-100～P6-105；SDK BOM 6.1.9，Android API 36。当前 Shell 设计见[实施映射](../../design/desktop/implementation/README.md)，具体版本与实际覆盖范围见[设备记录](../../evidence/desktop/shell.md#spatial-shell破坏性重构与定向验证)。

## 1. 当前产品约定

默认入口为 Shared Planar 窗口，冷进程默认 Shared。主窗口的“沉浸模式”/“Shared 模式”都先确认销毁窗口，提醒保存未保存内容；取消不改变窗口。切换关闭当前应用实例，不删除 rootfs、Linux home、安装软件或用户文件。普通关闭仍请求应用处理保存提示，不能混用切换专用的实例强退。

Full 使用非默认 Stage、自有模型及无系统窗口壳的附着 UI，保留 Mixed 透视或用户选择的官方 Progressive 场景；不创建隐藏的 PICO Linux 源窗口。系统 Shared 窗口不由 Shell 管理。保持单 PRoot、单 Smithay 与真实 GPU 内容主路径。

## 2. 责任划分

SpatialWindowHost 按稳定 WindowId 路由 Shared/Full 端点，WorkspaceController 持有模式和进程内 ShellWorkspace；逻辑组、布局与附件关系不持有 Entity、Surface 或进程。ImmersiveScene 适配 Stage，ShellSceneController 编排目标/显示位姿，ModelWindow 保留真实内容与 resize 事务，ShellWindowFrame 提供独立操控边框。详细职责以[实施映射](../../design/desktop/implementation/README.md)为准。

逻辑任务组只组织窗口，不替换既有遮挡 family。窗口、所属面板、frame、输入和内容仍各有明确生命周期；组操作不合并纹理或建立覆盖所有成员的大碰撞平面。源码位于 [immersive](../../../SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/immersive)。

## 3. 模式切换的实际流程

确认后设置 switching，暂停新应用启动；应用启动或包事务进行中时禁用确认。Linux 通过受信任实例身份 forceStopApplication，Host 关闭对应呈现端点；注册表 8 秒未清空则显示失败，不进入另一模式。

进入 Full 请求打开 Stage，处理 Allowed/拒绝/错误，等待当前首页定位、挂载可见及真实 GPU 首帧，再提交模式并关闭旧 Shared 主入口。超时关闭本次 Stage，保留 Shared 入口及失败状态。返回 Shared 请求默认 launcher，再关闭 Stage 并提交模式；部分应用已关闭的失败不能宣称恢复草稿。

Stage Activity 重建与显式模式切换不同：先退役旧呈现器、输入和目标，再绑定仍存活的内容端点；进程内逻辑组和目标位姿保留，翻译 ViewModelStore 与草稿也保留，只清打开端点，新场景按需重新取用同一会话。默认入口在已有就绪呈现器时不重复 openStage。恢复失败保留入口和失败状态，不自动销毁仍存活的业务；进程死亡不承诺恢复全部 Host 状态。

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

只有左下、右下两个缩放入口，没有上角缩放。指示由可见圆角 L 形几何和精确命中形状构成，接SDK HoverEffect，初始隐藏，鼠标或授权视线靠近后平滑显示，拖动中保持，离开后淡出；视线遵循系统运行时权限，详见[接近显示](../graphics/full-stage-feather-transitions.md#控件显示与视线权限)。按住拖动改变真实窗口尺寸。这里自定义的是模型角标，不修改全系统鼠标指针。实体注视能否达到预期手感需用户验收，不能以组件存在推定已通过。

缩放在模型局部坐标按下角位移计算宽高，尊重min/max，固定窗不提供有效缩放角标，另一上角固定。连续手势仅逐帧更新单层半透明预览和操作几何，正文渐隐并暂停点击；松手才提交最终内容尺寸，Linux等待对应目标真实内容commit、Host等待匹配尺寸的原生硬件帧后渐显，避免连续分配GPU目标。正文可交互前buffer、真实内容几何及输入必须一致，不以拉伸旧截图冒充最终内容；细节与验证边界见[缩放事务](immersive-window-components.md#缩放事务)。

每个窗口（含主管理窗口）默认仅显示底部半透明细横条，当前输入源的鼠标或已授权视线靠近后展开为浅灰标题操作条：左侧后退、最小化，中央单行标题过长省略，右侧置顶、关闭。同一永久原生拖动实体覆盖细柄及展开标题，左右按钮使用独立不重叠的碰撞，收起后仅保留局部细柄发现热区；Full Stage左侧操作面板按用户要求暂不创建，右侧已打开翻译会话保留。最小化停用整组呈现与命中，但保留Host正文组合和业务状态；正常关闭保留Linux应用保存交互，确认销毁式模式切换才使用实例强退。

常驻窗口列表直接挂在Stage owner下，不能关闭/最小化，不依赖主管理窗口存在。主窗口关闭后可重新打开，列表也能直接打开主窗口中的应用中心；运行应用可显示/恢复原对象。真正关闭的应用从应用中心重新启动，不以旧WindowId冒充存活实例。列表固定在初始空间位置，空闲时不跟随头部；Stage退出时统一清理。

## 5. 坐标与输入契约

位置按完整变换从 View Local 像素进入 identity owner 米制，再逆变换到目标局部平面；不能先减 View 原点或把位移当位置。对局部物理宽高 w/h、实际目标像素 W/H，输入映射为 x=(p.x/w+0.5)W、y=(0.5-p.y/h)H；父变换只处理一次。ModelGeometry、真实内容几何和目标 revision 共同限定可交互状态，拒绝迟到 Surface 回调。

真实鼠标元数据按 pointerId/事件时间关联，保留按钮、侧键、滚轮与双指流。ShellInteraction 统一正文、滚动、窗口/组操控所有权；按下后目标固定，出界仍处理释放，悬停不抢焦点。显式新源选择、SDK Cancel、失焦、暂停、移除与切换清理按钮/键/捕获；30 秒无所属输入租期只作为丢失终态的保险，不冒充实时手部跟踪检测。

Linux 输入直接进入 CompositorHost，IME 复用无 Stage 命中面的 1 像素 LinuxImeView。鼠标后退和前进侧键按 `BTN_SIDE` 和 `BTN_EXTRA` 投递给指针目标。底栏和手柄返回向目标 Linux 窗口发送标准 Browser Back 键，Android 同次输入的重复回调继续进程级去重。Host、Guest 和模态窗口按各自端点分派，详见[返回分派设计](../../design/desktop/shell/focus.md#窗口返回分派)。

眼动必须是当前 Full 会话、权限允许、provider STARTED/SUPPORTED 后的真实回调；默认零姿态不作为采样，250ms 没有新样本便隐藏视觉点，停用时解除监听。视觉注视不注入点击和焦点，拒绝权限不阻塞其他输入；物理近远手、眼手、IME 候选及追踪中断体验只能由对应目标设备证据证明。

## 6. 两类遮挡与组件关系

ModelOcclusionRegistry 以窗口及所属组件 family 为排序单位，明确激活提升持久优先级，移开鼠标不清空。视觉保留整窗面积渐隐和局部 GPU 轮廓羽化，来源轮廓共享，按完整透视关系投射；见[轮廓实现](../graphics/full-stage-contour-feather.md)和[原生命中平面](../input/full-stage-native-hit-plane.md)。

实际 Stage collider 按同一优先级扣除覆盖区域，不依赖已经停用的 Host 代理命中。当前热路径缓存实际平面，原精度和两帧退役不变；共同透视投影明确分离才剔除，退化/眼平面/不确定情况走精确算法。任何写入已注册成员位姿的路径必须 invalidateMasks；不能以跳过碰撞、降低精度或吞错误获得性能。

## 7. 可复用面板及业务接入

WorkspaceAugment/TabBar/Toolbar/Subwindow/AlertDialog/SpatialPopup/Snackbar 在 Shared 委托原 SDK，在 Full 挂到所属模型。文件管理器、播放器、翻译和图片复用原业务正文；应用中心继续使用原目录、安装事务与启动入口，不建立第二套应用业务。popup/dialog/subsurface 依附关系及模态输入保持，见[组件契约](immersive-window-components.md)。

Full 的翻译入口有三类：工作台“窗口”页每行的翻译按钮唤回源窗并打开窗内面板；“打开／关闭翻译”与“划词翻译”经同一 Window.Callback 交给当前聚焦窗口的翻译委托，未命中再回落到正常输入；截图翻译与识别文字仍依赖原窗口截图入口，未按 Full 快捷键纳入本轮结论。分离在首次打开前移交实际会话、测量尺寸和完整位姿；当时版本的 Fixed 回附原面板，Flex 相对源窗，Detached 独立，Anchored 固定当前 Stage 而非持久房间锚（四策略现已移除，独立窗不保留源窗关系）。跟随与组布局不能同时驱动一个窗口；源窗关闭解除归属但不误杀分离工具，只停用跟随与回附；回附在源窗已有可见或非空内容时拒绝，不覆盖另一会话。

## 8. 本轮检查与用户手测

本轮用户授权通过 Windows ADB 自主进行 Debug 定向验证，不清数据、不执行 Release。主机逻辑、真实内容帧、实际碰撞射线、二维按钮、GPU 输出截图和性能采样分别记录；这些不等价于物理手势、双眼光学合成或全部应用通过。性能采样只覆盖固定30秒同一 Host/Linux 连续动画，不作为拖动、头转或多窗并行的手势 Gate，版本与摘要见[设备分册本轮记录](../../evidence/desktop/shell.md#spatial-shell破坏性重构与定向验证)。

最终仅将不能自动证明的头显观感与实际近远手/眼手、输入法及舒适度集中交用户确认，不中途反复请求戴头显。最新完成项与剩余项见[Shell 专项](../../work/desktop.md)及[设备分册](../../evidence/README.md)，渲染性能继续使用[既有专项](../../work/rendering.md)。

## 9. 依据与后续边界

坐标根因与此前实体验证见[模型窗口调研](model-window-feasibility.md)，首版故障及本轮静态修订见[阶段分册](../../evidence/desktop/workspaces-2.md#沉浸工作区交互故障与常驻窗口列表)，任务状态见[P6-039](../../work/windows.md#shared-与-full-的内容迁移沉浸环境)。

已核对 SDK 6.1.9 公共接口及官方中文 [llms.txt](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)、[坐标转换](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间数学_坐标空间转换.md)、[Stage 声明](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-stage_声明-stage.md)和[2D 面板挂载](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_内容布局与呈现_将-2d-面板挂载至-3d-实体.md)。中文语料为 6.1 线，不把接口文档当 OS 6.2 的运行通过证据。

后续在既有组件上补充精确弹窗定位、交叉遮挡与双眼策略、Host 软羽化、键盘候选定位、截图工具完整迁移和中断恢复，分别维护 Gate；不重新引入源 PICO 窗口或第二个 Linux 会话。新增能力仍按当前协作规范交付静态修改、构建与仅安装，只有当前会话明确授权才由 Agent 测试。

## 本轮拖动与缩放修订

用户本轮报告位置拖动僵硬、缩放开始及释放后全透明和鼠标跨平面。当前静态实现及手测范围以[组件契约](immersive-window-components.md#拖动与指针平面)为准；原生轨迹和无限平面求交依据见[固件静态参考](../input/full-stage-native-motion.md)，不把旧Demo或固件静态结论写成当前版本运行通过。

当前已按真实Host像素预算和密度分离逻辑/空间尺寸与栅格，保留业务组合，补齐停止阻尼、局部薄热区和导航动效；停止前定向结果见[本轮设备范围](../../evidence/pointer/resize-2.md#full-stage拖动随动与缩放透明修订)。用户现已禁止动态测试，后续仅静态；停止后不自动恢复设备或主机运行验证。

初始首页等待有效HMD位姿，按Shared普通默认沿完整前向1.75m生成，使用880×600dp及统一物理尺寸基准，有效位姿前不挂载首页附件，见[默认位置与大小](full-stage-initial-placement.md)。窗口拖动及惯性显示上限15m；按住移动柄时滚轮调整远近，其它正文滚动不接管。默认位置与大小已完成静态修改和编译，并随后续鼠标及触控板版Debug保留数据仅安装，尚未运行验收，见[交付状态](../../evidence/pointer/resize.md#full-stage默认位置与尺寸静态修订)。

鼠标真实Move缓存最新绝对点并按显示帧进入原生底柄跟随及独立释放惯性，SDK不重复累加同包delta，见[鼠标依据](../input/full-stage-mouse-native-motion.md)；滚轮仍显式调整距离；缩放继续使用按下延展平面；空间手势以SDK角向、独立原生径向替换、平面抓取锚点和独立释放惯性适配，见[WorldSpace依据](../input/full-stage-native-motion.md)。窗口组采用恢复的仿射距离曲线并按固定生成基准归一，不改应用buffer；运行时配置与绝对物理标定仍待确认，见[距离证据边界](full-stage-orbit-projection.md#距离尺寸补偿与固件证据边界)。灰色缩放预览前移并关闭深度测试，无pendingTarget的内容帧不能提前隐藏仍在进行的预览。

## 8米、随帧更新与Host统一材质

当前Host正文和附属面板使用真实GraphicsLayer→GPU Surface→独立Stage VideoMaterial呈现，SDK附件保留布局与真实二维组件，实际Stage碰撞面按持久主体优先级扣除覆盖区域，输入只交给实际命中实体的所属UI；最高主体关闭材质depthTest，旧internal ignoreFeathering适配已移除。羽化按照显示帧合并最新请求，不再固定5Hz，源轮廓和接收图像缓存复用；具体逆向证据、资源预算及本版手测见[当前记录](../graphics/full-stage-eight-frame-host.md)。

当前优先输入、Host最终Canvas合成及当前root保留、TextureView帧通知、附属面板层序和可移动常驻列表见[公共修订](../input/full-stage-priority-input-host.md)。本版仍只进行静态检查、Debug构建和保留数据安装，运行效果交用户手动确认。

当前鼠标落点与点击所属平面的一致性由[原生命中平面](../input/full-stage-native-hit-plane.md)维护；旧Host代理停用命中，窗口/附属叶复用真实碰撞差集，视觉羽化与业务GPU记录继续保留。本版实际行为及性能待用户手动确认。

## 进入就绪与空白边界

用户曾报告偶发进入后眼前无 UI；没有那一次的日志或固定步骤，不能证明唯一根因。当前就绪协议修复 attach 早于定位/首帧和按绝对 y 高度过滤有效追踪等启动缺陷，不使用固定等待、空 Stage 帧或默认位姿冒充成功。

HMDTrackingProvider 使用公开 DataListener，本次会话只有 STARTED/SUPPORTED、数值与朝向有效的真实回调才能定位；真实零高度合法。非主线程回调只更新会话私有 volatile 引用，Entity 仍由主线程更新。暂停移除监听并丢弃样本，恢复新建持有者，迟到回调不能污染新会话；不记录或导出头眼位姿。

首页 placed、非最小化、根启用、hostFrames>0 且当前 bodyRaster 可见后才发布 presentationReady；首帧来自实际硬件 commit 及正文尺寸/revision/ticket 核对。暂停/解绑撤销 ready，已放定窗口恢复时不重新摆放；显式进入清旧 ready，8 秒失败保留原入口。眼动授权延后到首页就绪与切换结束，不阻塞最初显示。

依据[DataProvider 使用说明](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_追踪_dataprovider-使用说明.md)、[头显追踪](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_追踪_头显追踪.md)及锁定 SDK；系统退出、延迟重定位与完整热恢复仍以实际专项证据为准。当前状态见[进入无界面修订](../../evidence/pointer/hover.md#full-stage进入无界面静态修订)。

## 动画流畅度路线

Full与Shared复用业务UI，但独立纹理提交承担额外工作。通用源与帧末提交改造后用户连续报告正文全透明，当前撤回该链路，恢复原Compose宿主内业务捕获及原Host队列；可见性复验与后续流畅度、线程所有权问题以[帧管线](../graphics/frames/README.md)为准，不继承已撤回实现的性能承诺，P6-039保持开放。


## 底部标题条与置顶

P6-051的原生样式与Shell管理架构共用一套稳定底条：细柄视觉84×4mm、实际抓取104×44mm；自由窗细柄与展开条中心距正文下沿50mm，复用网格外缘线基准，收起时不再出现两条平行线；展开条上沿距正文约22.4mm，所有标题面板与永久DRAG热区使用同一常量。展开条476×48dp、物理宽54.74cm，沿用FileManagerColors浅灰底和深色文字；左侧164dp、右侧88dp包含36dp图标按钮，中央224dp显示真实标题。Shell外侧边线与圆角基准距正文50mm，仅无遮挡视线或连续新鲜近手靠近时显示局部线段与间隙稀疏点阵；角标高亮不叠亮邻边，保留稳定owner和真实输入桥。

鼠标接近边距4mm，眼手保留25mm，鼠标和眼手共用ModelChromeMotion：320ms展开、140ms收起，三次缓出曲线，无注视停留/点击门槛，离开100ms后收起。原生按下时把已开始展开的条收敛到完整展开，尚未展开的细柄保持完整收起；HELD及拖动期间锁住该形态，松手/取消后从端点续播；底条按钮捕获也锁定单一形态，失焦/暂停/关闭清理按下锁。交互模式以目标固件Settings.Global的spatial_interaction_model及变更通知为权威，仅系统眼手模式3允许获权EyeTrackingProvider采样与注视展开；鼠标模式6及其它/未知模式均禁止。切回眼手通过系统通知直接恢复，无需先点击应用；切到鼠标立即清除纯注视展开及保持计时，鼠标仍可通过自身接近展开。底条、普通按钮、导航和角标共用模式门控，系统模式已知时优先于旧事件来源；模式缺失/拒读不开放注视，普通事件可继续路由。UI/Guest/拖动/触控板捕获期间保留原归属，注视不抢焦点或模拟输入。读取眼动仍核对STARTED/SUPPORTED，离开眼手、失权、暂停或退出清理提供者；模式观察者暂停/退出解除，恢复先读当前模式，具体证据见[系统交互模式](../input/controls/hover.md#系统交互模式与注视互斥)。拒绝眼动权限时保留鼠标入口，不新增权限请求、不以头部朝向代替眼睛，也不记录眼动数据。后退复用Full已有返回策略及Guest声明，未声明时按窗口返回语义正常请求关闭；最小化保留窗口对象并由常驻窗口列表恢复，关闭继续允许Guest保存确认。

操作条由左按钮164dp、标题224dp和右按钮88dp三个稳定AttachmentPanel拼接，物理总宽与配色保持连续；panelVisibility停用隐藏条的实际显示/碰撞，不留下整幅透明命中盒。细柄和标题从收起、过渡到展开始终共用同一个原生DRAG owner及原ModelSpatialDrag，标题GPU显示叶挂到该owner之下但不另建碰撞或二维输入入口；细柄GPU叶也属于该owner，只有视觉叶交叉淡入淡出，owner不设透明度或原生hover缩放。细柄实际热区为104×44mm，展开时中央标题热区按原尺寸覆盖，左右按钮范围不重叠；按下锁定完整收起或完整展开，捕获中不换owner或重设热区。标题GPU帧未就绪时保留细柄视觉，不能把整个输入owner设为opacity=0；标题继承family透明度一次，左右按钮继续各自运输到ComposeView。解除绑定先把标题显示叶移回Stage owner并停用，再销毁窗口根，避免组合晚退役重复销毁实体。展开保持只消费底条自身捕获或窗口拖动，首页导航/正文捕获不展开；按下/松开不覆盖最后有效鼠标接近点。正文与四角热区保持分离；展开条覆盖区由标题和按钮优先接管，边角停止发现高亮，窄窗同样遵循，实际捕获保持原归属。中央命中面、显示面与接近投影统一使用前移8mm的标题平面；按钮区只保持悬停，不成为拖动区。

ModelFamilyPriority保持普通创建/聚焦不提升到置顶组，多个置顶窗按最近明确激活排序；置顶family及所有附件继续退出羽化发送/接收，切换清除旧遮罩、整窗透明及过渡依赖。实际显示统一由ModelWindowStack/ModelWindowLayers承接，普通和置顶的全部实际叶共用正投影槽及有界间距，不按层数减半；环境同步参考最大虚拟距离，真实位姿不改。默认置顶在前，仅普通窗同时近至少0.8米且不超过对应置顶距离60%时允许跨层；回到不足0.55米或超过70%时恢复，多个置顶层只连续跨过满足条件者。交换保留原base画面，以共享实时GPU资源的无输入视觉子叶320ms渐显，再提交层序，取消或反向从当前贡献继续；不再整family从15%渐显。原生命中在过渡中点跟随当前前景，捕获不改派。正文、标题、按钮、附件和重建恢复共同覆盖；参数、范围、GPU生命周期及未验项见[统一层序与距离例外](full-stage-window-stacking.md)。置顶标志仍随进程内Placement恢复，不承诺跨进程保存。

本轮联网读取官方中文llms.txt及直接页面，索引注明PICO OS6.1，项目仍为BOM6.1.9/SpatialUI1.2.5；官方说明系统悬停可能不通知客户端，因此复用既有已授权EyeTrackingProvider而不假设PointerEvent包含眼动。透明度沿用公开OpacityControllerComponent及GPU栅格alpha，不依赖新的内部SDK接口。资料：[官方中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)、[空间悬停](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_内容布局与呈现_为-2d-内容添加空间效果_空间悬停.md)、[透明度](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_渲染_透明度.md)；原排序与真实命中依据见[优先输入与Host图层](../input/full-stage-priority-input-host.md)和[原生命中平面](../input/full-stage-native-hit-plane.md)。

当前整合与授权Debug验证见[Shell输入、像素及动态采样](../../evidence/desktop/shell.md#spatial-shell主线整合与输入租期根因复验)，底条既有参数来源见[层序记录](../../evidence/scene/visibility.md#full-stage置顶统一层序与近距离例外静态修订)及[动画记录](../../evidence/pointer/resize.md#full-stage底条统一动画与连续抓取静态修订)。真实UI运输、局部GPU像素和提交后碰撞查询各自限定结论；四边四角手感、鼠标/真实眼手展开收起、近手局部柔光、长标题、四键、置顶及距离交叉观感、长稳与复杂共存仍须集中头显验收，不修改Release或G0～G6状态。

