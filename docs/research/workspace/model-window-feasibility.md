# 全沉浸模型窗口调研总结与迁移初步计划

[空间布局与窗口](README.md)

> 本文保留 2026-11-01 Demo 的调研证据；2026-11-02 已按用户新要求进入正式组件实现，当前方案和交付范围见[Shared 与沉浸工作区组件](immersive-workspace.md)。原无损切换设想已被“确认后销毁全部窗口再切换”替代。

> 更新：2026-11-01；范围：PICO Swan、PICO OS 6.2.0、Android 16/API 36、Spatial SDK BOM 6.1.9 的 Debug Demo。本轮已按用户要求停止实验并收尾；本文是未来迁移依据，不代表产品开关或完整迁移已交付。

## 1. 结论与产品边界

全沉浸模型工作区已经证明可以直接显示和操作真实 Linux 应用，不需要先创建 PICO Linux 窗口再转接画面或映射点击。默认仍保留现有 Shared Space 的 PICO 窗口；未来由设置中的可选开关进入 Full Space，改用应用自己管理的模型平面、操作栏及附属面板。两种呈现共用单 PRoot、单 Smithay、稳定 WindowId 和既有 GPU 主路径。

当前公开能力与真机证据未找到同时满足“Shared Space、普通系统应用共存、裸模型无 PICO 窗口控件”的入口。Volumetric WindowContainer 可以容纳三维模型及多个平面，但外层仍有系统底部按钮；把所有窗口放进一个大 Volumetric 也不能消除这一套外壳，已被用户否决。未来采用 Full Stage，接受其它普通 Android 应用的 Shared Space 窗口进入后台；这不等于卸载或永久失去这些应用，返回 Shared 后如何恢复仍属于正式切换的验证范围。

Full 模式需要自己承担窗口摆放、拖动、朝向、缩放、最小化、关闭、焦点和附属面板管理。Linux 应用及已有业务状态可继续复用，原有 PICO 窗口挂载和生命周期不能直接照搬。原文中的 argument 按 SDK 的 Augment 附属面板理解。

## 2. 本轮已经证明什么

| 项目 | 已有证据 | 边界 |
|---|---|---|
| 无源 PICO 窗口的真实 Linux 显示 | DefaultStage 就绪后直接启动 Guest 应用；PICO 开窗计数与源 SurfaceView 均为 0，Activity 仅 LaunchActivity；真实 GPU 内容进入模型 | 不是旧 LinuxContainerActivity 的点击或 Surface 转接；尚未实现生产双模式切换 |
| 光标映射 | 原生 Linux GTK 画板复现移动、缩放后偏移；两步位置变换修正后，用户确认“一切点击都正常” | 原故障已解决；数学往返检查和实体鼠标验证分别记录，不把后端注入当实体点击 |
| 真实编辑器与弹窗 | Mousepad 正常入口显示；实际画面可见编辑器和 About 对话框，原生拓扑确认 Dialog 为 ParentEmbedded | 不代表所有 GTK/Qt 菜单、文件选择、另存为及未保存提示均已完成回归 |
| 拖动和操作栏 | 实体拖动、键盘输入已有用户确认；蓝色圆柄及图标文字操作栏实际显示；实现只在拖拽时写入面向头显的朝向 | 松手后固定完整位姿是正式要求；没有完成独立的长时间稳定性与所有姿态体验验收 |
| 应用启动面板及独立窗口 | 复用应用目录和启动路径，用户自由打开了 4 个模型；状态确认各自 WindowId、toolbarId、位置与拖动状态 | 不把四窗出现扩写为全部应用兼容或每项最小化、关闭隔离均已通过 |
| 主机检查 | 启动面板 6 项 JVM 测试、模块依赖检查、Debug 构建通过；新增 UI 样式检查零错误零警告 | 不替代真机输入、性能、生命周期及产品 Gate |

详细版本、摘要、设备行为和未证明项见[本轮最终真机记录](../../evidence/environment/prototype.md#全沉浸模型demo结束与最终结论)。Android Release、完整 G0～G6、IME 和业务 Augment 迁移不在已通过范围。

## 3. 建议保留的架构

```mermaid
flowchart LR
    G[单 PRoot / Linux 应用] --> C[单 Smithay / 统一窗口模型]
    C --> R[按工作区选择呈现端点]
    R --> P[Shared：PICO Planar Surface]
    R --> S[Full：Stage 自有 SurfaceRenderTexture]
    S --> V[VideoComponent 内容平面]
    V --> I[模型坐标到 Surface 像素]
    I --> B[既有 input bridge / Wayland]
    B --> C
```

本轮有效路径为 LinuxSurfaceSink / CompositorHost 输出到 Stage 自己持有的 SurfaceRenderTexture，再由 VideoComponent 显示。模型的命中事件按窗口 ID 直接进入 Linux 输入桥；不创建用于显示源内容的 PICO WindowContainer，不把事件转发给旧 Activity。SurfaceRenderTexture 是 GPU 呈现目标，不采用 Host 截图循环或 CPU 上传模拟实时应用。

建议的每窗实体层次如下；这是职责示意，不是新的 SDK API：

```text
Stage
└─ placementOwner：SpatialView 内 identity owner，无碰撞
   ├─ windowRoot[WindowId]：窗口位姿与统一视觉缩放，无碰撞
   │  ├─ contentPlane：GPU 内容、精确命中面
   │  ├─ dragHandle：可见蓝色圆柄、拖拽命中
   │  ├─ toolbar：该窗专属图标文字操作栏
   │  └─ attachedPanels：侧栏、业务面板等，按需挂载
   ├─ windowRoot[另一个独立顶层窗口]
   └─ launcherPanel：应用启动及运行窗口恢复
```

稳定 WindowId 属于窗口模型；PICO container ID、Entity、Surface 和 attachment ID 属于可替换的呈现端点。每个端点应有 generation，拒绝旧 Surface、迟到焦点和关闭回调。退役一个显示端点与关闭 Guest 应用必须是不同操作。

## 4. 光标映射：保留位置原点，再做完整逆变换

### 4.1 本轮偏移的实际原因

旧算法把 View 中的鼠标位置转换到 owner 后，又减去了 View 原点转换后的值，得到的是位移向量；随后却把这个向量当作空间位置交给模型逆变换。位置在齐次变换中包含平移，向量不包含平移，因此丢失原点后，窗口位置、旋转或缩放变化都会改变最终偏差。固定 XY 补偿只能暂时掩盖某一姿态，不能修复问题。

本轮原位三个已知点通过旧路径回算误差均为 0.64079946 米；直接一次 convertPosition 到深层子实体的另一写法在同次检查误差为 2.4413111 米。已验证的两步路径在中心误差为 0、两侧约为 2.98e-8 米，随后实体画板落点获用户确认。后一数字证明当次几何往返一致，不是所有姿态的精度承诺，也不能据此单独认定 SDK 存在通用缺陷。

### 4.2 已验证的两步算法

明确四个量：事件位置是当前 SpatialView 的 Local 像素；placementOwner 是添加在该 SpatialView 内的 identity Entity；平面局部坐标使用米、中心为原点；输出目标是当前 Linux Surface 的真实像素尺寸。不能把 View 像素、Stage 米、模型局部米和 Wayland 逻辑坐标混用。

以下是本轮 SDK 6.1.9 路径的关键代码摘录；变量对应上述实体和当前几何，不是可脱离上下文直接运行的组件：

```kotlin
// 1. View Local 像素位置 -> owner 下的完整米制位置。
val pOwner = content.convertPosition(
    Vector3(info.x, info.y, info.z),
    ViewCoordinateSpace.Local,
    placementOwner
)
// 2. owner 位置 -> 内容平面局部位置，包含整个父链逆变换。
val pPlane = contentPlane.convertPositionFrom(pOwner, placementOwner)
// 3. 平面中心原点、Y 向上 -> Surface 左上原点、Y 向下。
val xPx = (pPlane.x / planeWidthM + 0.5f) * surfaceWidthPx
val yPx = (0.5f - pPlane.y / planeHeightM) * surfaceHeightPx
```

对于宽 w、高 h、实际 Surface 尺寸 W×H，公式是 x=(p.x/w+1/2)W，y=(1/2-p.y/h)H。这里 w、h 是平面自身未叠加父级 scale 的局部米制尺寸；父级移动、旋转、缩放已经由 convertPositionFrom 的完整逆变换处理，不再手动除第二次缩放。上述公式以纹理完整覆盖平面为前提；未来若增加留白、裁剪或 UV 子矩形，命中也必须使用同一有效内容矩形及 UV 变换。

点击位置不能减去转换后的 ZERO；也不能把事件 x/y 直接当成纹理像素，或仅按头显/屏幕分辨率比例换算。Surface 像素到 Wayland 逻辑坐标的现有转换继续由公共输入桥承担一次，不能按 Mousepad、画板等应用分别增加倍率或偏移。

### 4.3 尺寸、捕获与诊断约束

内容 mesh、碰撞形状、纹理尺寸、有效像素矩形和输入换算必须引用同一份几何 revision。真实 resize 涉及 Linux configure、buffer 提交及 Surface 目标重建，不能在显示旧帧时提前用新像素尺寸解释点击；正式实现需定义提交切换时刻与旧 generation 退役。仅改变模型视觉 scale 不等于 Linux 应用收到 resize。

首次命中检查有限数值、平面范围及所属目标；不能从多种错误坐标候选中挑一个“恰好在矩形内”的点，也不能把明显越界事件全部钳制到边缘。按下后由对应窗口捕获该 pointer/button；移动或松开出界时仍应正确投递并释放，避免卡住按键。真实鼠标按钮、滚轮、时间戳和 PointerFrame 需保留，不能把所有设备事件都伪装为左键。

后续实现应分别保留数学往返与实体落点两类验证：用平面中心和边角点执行 plane→View→owner→plane，再在移动、旋转、视觉缩放与真实 resize 后用画板观察单击和连续笔迹。诊断只记录有限几何与事件类型，不记录键入正文、文件正文或头显轨迹。本轮停止后不再执行这些验证。

## 5. 碰撞只属于可见且允许点击的元素

| 元素 | 交互规则 |
|---|---|
| Linux 内容平面 | 一个与可见内容一致的薄碰撞面及 InteractableComponent；移动、旋转、缩放与内容共用父链 |
| 蓝色拖动圆柄、可见操作按钮 | 精确覆盖实际可操作区域，分别处理拖动与点击 |
| SDK AttachmentPanel | 按可见面板收紧布局与命中范围，检查原生面板自身命中区域；不要额外再铺透明正文输入层 |
| owner、窗口根、分组及装饰 | 不放 CollisionComponent，不用大父盒代理所有点击 |
| 已隐藏正文、收起面板、透明占位 | 停用或移除交互/碰撞及对应 attachment；只把 alpha 设为 0 不等于退出命中 |

此处需要的是鼠标命中能力，不意味着必须添加动态刚体、重力或物理阻挡。未来窗口吸附可用显式几何边界判断，不需要制造透明物理墙。面板留白、圆角外部以及重叠区域也要按实际交互边界处理，避免不可见区域抢走后方窗口的鼠标。

本轮用户感受到的“透明物体挡住”不能作为唯一根因：后续已有真实 Mouse 回调，错误映射仍会把点击送到内容外。应同时核对命中实体与坐标链，既不添加透明层掩盖问题，也不因为事件计数增长就宣称点击正确。

## 6. 窗口移动、旋转与操作规则

拖动圆柄时更新所属 windowRoot，内容、操作栏和附属面板作为同根子节点一起移动。拖动位移与点击位置要区别：对于 View 像素增量，把增量端点与原点转换到同一父空间后相减，得到该父空间中的位移，再加到父空间中的窗口位置。这里相减是有意构造向量，与点击时必须保留原点不同。

仅在拖拽开始、进行和结束时读取当前 HMDTrackingProvider 位姿，将 Stage 下的头显位置转换到 windowRoot 的父空间，再计算朝向。对于朝向局部 +Z、父空间 Y 向上的本轮模型，设 d=viewerPosition-windowPosition，yaw=atan2(d.x,d.z)，pitch=-atan2(d.y,sqrt(d.x²+d.z²))，roll=0，写入 EulerAngles 时换成度；其它模型朝前轴或父变换不同需相应处理。不能混用 Stage 的头显位置与其它父空间的窗口位置。

松开或取消拖动后固定最后完整位姿，停止持续写朝向；不得常驻 LookAt 或在每帧重排已放置窗口。跟随头显只服务拖动中的自然摆放，用户转头不应使已放定窗口继续旋转。头显数据只在内存用于交互，不记录姿态序列。

| 操作 | 正式实现要求 |
|---|---|
| 拖动与远近 | 圆柄控制整窗；保留本轮拖动及拖动中滚轮调深度能力，释放后结束捕获 |
| 缩放 | 区分整组视觉缩放与应用真实 resize；统一根缩放覆盖内容和操作范围，resize 则走窗口模型与 buffer 协议 |
| 手动倾斜/旋转 | 显式操作改变位姿，按同一坐标体系保存；不被空闲头显跟随覆盖 |
| 最小化/恢复 | 隐藏内容并移除其命中，保留可发现的恢复入口；不关闭 Guest，恢复原窗口身份与位姿 |
| 关闭 | 走正常应用关闭请求；未保存提示依附父窗，等待应用真实退出后再释放模型和 GPU 资源 |
| 操作栏 | 每个独立顶层窗口拥有自己的图标文字按钮和蓝色拖动柄，不用一组无标签圆球替代整个操作栏 |

Demo 的固定环绕槽位只用于区分多个窗口，不作为正式摆放策略；窗口增多可能落到视野外。未来需在用户当前可见区域附近安排新窗、避免完全重叠，并提供显式“定位/召回窗口”入口。召回属于用户操作，不是让所有窗口永久跟随头显。吸附、排列和自由旋转的完整体验仍属后续工作。

## 7. 独立顶层窗口与父窗内弹窗

用户已经明确选择“顶层独立，弹窗依附父窗”。每个真实独立应用顶层窗口有独立模型根、Surface 目标、几何、位姿、操作栏和最小化状态；同一应用出现多个独立顶层也按窗口身份管理，不按进程或标题合并。

应用菜单、xdg_popup、subsurface 及具有明确父关系的临时对话框继续由 Smithay/统一窗口模型合成在父平面。About 的 ParentEmbedded 证据支持这一方向；不把每个菜单都升级成独立三维窗口。原生拓扑中的 HostContainer 是窗口模型枚举，不能据此反推一定打开了 PICO 容器，本轮实际仍为零源窗口。

父关系晚到、更换或解除时，使用统一 ToplevelModel 迁移规则；模态限制作用于所属父窗，不阻塞其它独立应用。焦点只在真实按下、显式激活或恢复时切换，不因 hover 或后台 resize 抢焦点；按住拖动或绘画期间保留原捕获窗口。每次最多一个键盘/IME 输入所有者，禁止旧 Activity 和 Stage 同时写同一 sink 的焦点。

## 8. Full 模式中的应用中心

应用启动面板应成为 Stage 中可见的管理 UI，继续使用现有 CatalogStore、StoreLibrary、StoreController、图标和标准 GuestAppLauncher。安装状态、来源、授权、包服务和 desktop Exec 的结构化解析沿用产品逻辑；点击时按稳定 desktopId 重新解析当前入口，拒绝过期、已卸载或不可启动项目，不绕过应用目录，也不新建第二个 Linux 会话。

本轮 Demo 已有左侧可收起面板、应用图标、每页 6 项、翻页/刷新、启动状态与运行窗口恢复入口。用户已自由打开多个应用，证明不再需要 Agent 代为逐个启动。页大小与位置只是 Demo 选择；未来正式应用中心仍应提供当前产品的分类、安装管理和准确状态，不把这个小启动器当作完整管理页已迁移。

模块依赖保持 app-shell 组装：app 侧把应用业务封装成接口注入窗口宿主，spatial-window-host 不反向依赖 app。业务操作采用现有应用级作用域，收起面板不取消已经发起的启动或安装；列表状态与反馈可以复用 ViewModel，三维挂载和位姿由呈现端管理。

Host 文件管理器、内置播放器等尚未有模型呈现端的入口需明确显示暂不支持，不能偷偷打开 PICO 窗口破坏 Full 模式契约。最终列表遵守当前产品目录规则：按真实 desktop 身份展示，终端命令不因此新增应用卡片；Demo 使用旧基线的列表不作为最终分类依据，不按应用名称增加特判。

运行窗口列表按 WindowId 展示独立顶层，可激活、恢复、定位，关闭仍走正常应用语义。应用卡片表示启动入口，运行窗口表示已打开实例，二者不能用同一个临时 Entity ID 混代。

## 9. 现有 Augment 与 Host 功能的迁移边界

业务逻辑和 Compose 正文可评估复用，原 WindowContainer 上的 Augment/Toolbar/Subwindow 挂载上下文不应直接套到 Stage。采用 SDK 支持的 AttachmentPanel 挂在对应 windowRoot 下；尺寸、局部位置、模态、输入焦点和销毁由 Full 呈现端明确管理。通用操作栏已显示不等于以下业务面板已经迁移。

| 功能 | 可复用部分 | 必须迁移或单独验证 |
|---|---|---|
| 窗口侧栏 | 控制回调、偏好与按钮正文 | Entity 挂载、每窗归属、收展、命中范围、焦点 |
| 翻译面板 | 翻译服务、ViewModel、会话与请求状态 | 原 Augment/DialogWindowProvider、附属角度、分离/关闭、尺寸与编辑焦点；既有翻译故障不继承为已解决 |
| 管理页/设置 | 导航和目录业务、安装状态 | 左侧导航、返回、模态反馈、窗口管理与 Stage 内根布局 |
| 文件管理/保存面板 | 目录授权、选择和保存控制器 | Subwindow/SpatialPopup、局部锚点、输入框、调用方模态 |
| 截图与贴图 | 既有 buffer 截图、标注、撤销及导出 | 模型与像素换算、选区、工具栏、保存面板及快捷键目标 |
| 系统 IME/剪贴板 | 输入协议与 InputConnection 设计 | 单 Stage 内活动窗口、候选框位置、编辑器焦点、按键释放、切换与恢复 |
| Host 播放器 | 解码、音频及文件控制器 | Codec Surface/纹理、字幕控制层、生命周期与资源重建 |

## 10. 未来迁移顺序与完成条件

以下是初步计划，不在本轮自动执行；恢复实验或正式迁移需要用户后续明确安排。P6-038 保留未完成的模式恢复等验收，本次 Demo 和总结完成不自动关闭原 Gate。

| 顺序 | 工作内容 | 进入下一步前的证据 |
|---|---|---|
| A：呈现端与几何契约 | 抽取 Shared/Full 呈现端接口、WindowId+generation、统一几何快照和输入所有权；默认 Shared 保持 | 现有 Shared 受影响路径不退化；Stage 无源 PICO 窗口、无源 Activity 焦点竞争；关闭端点不关闭 Guest |
| B：Full 窗口管理 | 整理直接 GPU 输出、已验证映射、精确命中、拖动冻结、缩放/真实 resize、捕获、最小化和关闭 | 同一画板在位移/旋转/缩放/resize 后落点正确；独立窗操作互不干扰；菜单、父子对话框、正常保存提示符合窗口模型 |
| C：应用中心与管理 | 复用正式目录与启动用例，补齐应用状态、运行窗口管理、可发现的新窗位置与召回 | 用户独立启动/恢复多窗，不依赖 Agent；不产生隐藏 PICO 源窗口或第二 PRoot；过期和失败入口正确反馈 |
| D：业务附属面板 | 按侧栏、翻译、文件/截图、IME/剪贴板、播放器逐项迁移，复用业务状态 | 每项有真实画面、命中、焦点、生命周期和原故障验证；未迁移入口明确受限，不静默回退 |
| E：正式设置与工作区切换 | 默认 Shared、确认后销毁现有窗口再进入/退出 Full，处理失败和系统实际空间状态 | 确认前不关窗，确认后等待关闭；不能销毁时不继续切换；失败不声称恢复已关闭的草稿，当前模式不由偏好布尔值冒充 |
| F：完整设备 Gate | Back/Home、暂停/恢复、后台节流、Surface 丢失、资源释放、GPU/性能/热与多应用长期使用 | 按目标真机完成受影响 Gate；未测不宣称通过，不把 Debug Demo 扩写为 Release 验收或性能收益 |

2026-11-02 用户已明确选择销毁式切换，当前实现以“确认→关闭原应用窗口→等待注册表清空→打开目标空间→完成主入口交接”为准，不再计划保留同窗口内容热切换；详见[正式组件说明](immersive-workspace.md#3-模式切换的实际流程)。Stage Activity 的端点重建与显式模式切换分别处理，仍需拒绝迟到 Surface/输入回调。

本轮纯 Demo 通过 DefaultStage 冷启动，尚未证明正式 APK 在 Shared 默认入口和可选 Full 偏好之间的完整路由。未来必须单独核对声明与入口的公开约束，不能假定运行时随意修改 manifest、注册两个互相竞争的默认容器，或仅保存布尔开关就完成模式迁移。

成本主要集中在窗口管理和输入/生命周期边界、Host 业务面板与系统 IME，而非重新实现 Linux 应用。没有测量整体性能提升、迁移工时或全部应用兼容率；应按以上分段 Gate 评估，避免把 Demo 成功当作低成本整体替换的依据。

## 11. 本轮结束状态

已停止调试进程并保留数据回装实验前普通 Debug，已安装 APK 摘要与原普通产物一致；没有重新构建、重新打开应用或追加功能实验。rootfs、Linux home 和用户应用数据保留。Demo 专用设备文件、画板临时依赖、截图/诊断及隔离源码和 APK 按范围清理，保留本文算法及真机记录中的必要摘要，不把实验源码作为产品实现留存。

生产默认 Shared 窗口能力保持；没有正式 Full 设置、业务 Augment 全迁移或无损模式切换交付。后续只按用户新的安排恢复工作，本轮无 Git 提交或 push。

## 12. 资料与证据

本轮已核对官方中文 [llms.txt](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)、[空间坐标转换](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间数学_坐标空间转换.md)、[空间容器与空间状态](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_了解空间容器-&-空间状态.md)、[Stage 声明](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-stage_声明-stage.md)、[将 2D 面板挂载至 3D 实体](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_内容布局与呈现_将-2d-面板挂载至-3d-实体.md)及[基础交互](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_交互_3d-物体的基础交互.md)。中文语料为 6.1 线，目标 OS 为 6.2.0；本文行为结论以列出的 SDK 6.1.9 构建和目标真机证据为限。

公开 API 对照：[SurfaceRenderTexture 6.1.9](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs.resource/-surface-render-texture/index.html)、[detectSpatialPointerEvent 6.1.9](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.gesture/detect-spatial-pointer-event.html)。SDK 版本声明位于 [libs.versions.toml](../../../SpatialStudio/gradle/libs.versions.toml)；没有把新版本知识直接当成当前补丁版本可用性证明。

项目证据入口：[最终真机结论](../../evidence/environment/prototype.md#全沉浸模型demo结束与最终结论)、[画板坐标诊断](../../evidence/environment/prototype.md#纯full-stage直接linux输出与画板定位)、[Shared/Volumetric 限制](../../evidence/environment/prototype-2.md#自有模型窗口最小探针)、[P6-037/P6-038](../../work/windows.md#shared-与-full-的内容迁移沉浸环境)、[路线图](../../progress/roadmap.md)。

