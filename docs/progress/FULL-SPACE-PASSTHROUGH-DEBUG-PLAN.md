# Full Space 局部透视调试实施 Plan

## 1. SDK 与现有场景

落实[入口与操作](../design/FULL-SPACE-PASSTHROUGH-DEBUG.md#入口与操作)和[渲染与验收](../design/FULL-SPACE-PASSTHROUGH-DEBUG.md#渲染与验收)。官方中文索引标注 6.2，项目固定 Spatial SDK BOM 6.1.9、目标为 PICO OS 6.2.0，项目无对应知识选择器。以锁定版本 API 与现有球形 Portal 实现核对。官方明确网格控制 Portal 轮廓，PASSTHROUGH 显示真实环境，支持多对 Portal/World；两对重叠时的合成顺序和真实摄像画面需要头显验证。已有 Stage 使用相同的实验性背景接口和声明。[中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt) · [网格传送门](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_渲染_传送门.md) · [Portal API 6.1.9](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-portal-component/index.html) · [现有环境路径](../research/full-stage-environment-mode.md)

## 2. 首版实施与交接

1. 复用 Full Space 环境页和既有窗口的位姿、拖拽与独立宽高缩放，把调试窗的状态和释放限定为当前 Stage。
2. 在窗口实体下挂两种形状可换的 Portal 表面及空目标世界，复用背景排序组。拖动沿窗口根变换，缩放沿实时窗口草稿几何。关闭时销毁窗口实体，释放拥有的专用网格和材质。
3. 完成样式与静态检查、Debug 打包和保留数据仅安装。用户按正式设计中的步骤在头显确认透视与层序。

2026-11-21 已完成定向 SpatialUI 样式检查、TODO 校验、模块边界检查、Debug 打包及保留数据仅安装。待用户在头显验证矩形和椭圆内部的透视、缩放与移动时的边界、关闭后虚拟环境恢复。

## 3. 远距离双眼错位

2026-11-21 用户手动把局部透视调试窗移到远处，报告左右眼画面明显偏离、无法合成。已确认旧代码把实验性透视 Portal 随窗口平移和缩放。报告证明了远距离故障，SDK 内部每眼合成原因尚无直接证据。

依据[渲染与验收](../design/FULL-SPACE-PASSTHROUGH-DEBUG.md#渲染与验收)，去掉随窗口移动的透视 Portal。固定的原半径球体承载空目标世界的系统透视。虚拟环境继续绑定其原有世界，改用带真实缺口的外壳网格覆盖固定球体。开口和窗口在同一个 Stage 空间，位姿及尺寸变化才更新网格，关闭后恢复默认球形 Portal。当前锁定 Spatial SDK 6.1.9 的公开接口支持修改 Portal 网格。外壳几何可静态核对，双眼相容性、渲染层序和换景仍由目标头显复验。[网格更新 API](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs.resource/-mesh-resource/index.html)

修订已通过静态检查、定向 SpatialUI 样式、模块边界和 Debug 构建，已保留数据仅安装。待用户按原操作复验远处窗口的左右眼画面、近远切换、窗外环境和关闭恢复。

## 4. 固定最远环境层

2026-11-21 用户复验报告双眼错位仍存在，并要求停止追查可移动窗口的错位，改为只验收固定在最远背景层的开口。落实[有效设计](../design/FULL-SPACE-PASSTHROUGH-DEBUG.md#渲染与验收)，撤掉普通窗口实体、抓手和距离路径。环境页控制形状、独立宽高及关闭。首次取得 Stage 眼高后固定开口方向，调试时拆分 32 米背景球为共边的环境网格和透视网格。交付只验证编译及部署，实际固定深度左右眼合成由用户在头显确认。

2026-11-21 已完成空间样式静态检查、TODO 校验、模块边界检查、Debug 打包及保留数据仅安装。运行待用户手测固定深度的双眼合成、窗外环境与关闭恢复。

## 5. 背景球拖动与原出场位置

用户澄清距离锁定时仍要允许移动，并要求恢复原出场位置。复用原普通窗初始位置解算并沿观察射线求背景球交点，取消固定抬高角。通过 Stage 公共命中平面和空间手势抓住开口下方细柄，拖动期间以新的射线交点更新球面方向，球面半径沿用原背景。形状和宽高沿现有环境页设置，调试窗仍由当前 Stage 管理。头显按[入口与操作](../design/FULL-SPACE-PASSTHROUGH-DEBUG.md#入口与操作)验收。

环境页提供四个方向按钮，开口被前景面板挡住时可逐步移开。定向 SpatialUI 样式、静态文档校验、模块边界和 Debug 打包通过，已保留数据仅安装。原出场方向、头显拖动和最终透视效果待手测。[空间拖拽 API](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.gesture/detect-spatial-drag-gesture.html)

## 6. 同款细柄与系统透视底层

用户复验报告最远处双眼画面仍明显不一致，并指出底部细柄被替换成另一种外观。移除调试窗专用的灰色预览材质，抽取并复用普通窗口使用的现有细柄绘制与尺寸。固定最远半径、沿球面拖动和原出场方向沿用[有效设计](../design/FULL-SPACE-PASSTHROUGH-DEBUG.md#入口与操作)。

公开 SDK 6.1.9 的 Mixed Stage 保持系统视频透视。现有 Progressive Stage 的实验性 Portal 透视仍复验失败，公开 Stage 样式只能在开启时选择。复用既有切换确认和入口预约，新增显式 Debug 调试入口，普通入口继续 Progressive。调试入口的虚拟环境只使用一个不提交透视的 Portal，窗口开口没有网格，露出系统合成底层。静态验证单 Portal 与共用细柄，头显以同一真实物体的全局透视和窗口透视对照为准。[StageStyle 6.1.9](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/platform/com.pico.spatial.ui.platform.containers/-stage-style/index.html)

静态差异检查、模块边界和 Debug 打包通过，已保留数据仅安装。定向样式检查 0 错误，保留 Main 两条既有状态订阅建议。待用户从新入口复验同一真实物体的双眼画面和细柄样式。

## 7. 恢复原环境页入口

用户报告原环境页按钮消失。普通 Full 和透视调试空间共用原按钮。普通 Full 点按后显示既有工作区切换的保存确认；确认后按已使用的 Shared 退出路径离开，再由已恢复的共享启动器进入 Mixed Stage，避免从已退出的 Stage Activity 发起启动。该路径一次性携带打开调试窗的请求。透视调试空间内直接按原按钮打开；取消确认时停留在原工作区。验收见[入口与操作](../design/FULL-SPACE-PASSTHROUGH-DEBUG.md#入口与操作)。

静态检查、模块边界与 Debug 打包通过，已保留数据仅安装。定向样式检查 0 错误，保留 Main 的两条既有状态订阅建议。头显上的确认、取消与自动打开待用户手测。

## 8. 当前 Stage 一键打开

用户复验 Mixed 调试空间的开口只有黑色，并要求恢复点击即在当前 Full Space 生成窗口。撤销为此引入的 Mixed 入口和切换交接。按[有效设计](../design/FULL-SPACE-PASSTHROUGH-DEBUG.md#渲染与验收)保留原先完整、固定的 PASSTHROUGH 背景球，另用略靠内的缺口球面承载虚拟环境。虚拟环境 Portal 在调试期间使用纯色背景模式，确保只有原背景球请求透视，避免再次让开口网格单独生成透视。已有黑框和双眼错位均为用户真机观察，当前实现的实际双眼合成仍待确认。[Portal API 6.1.9](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-portal-component/index.html)

对已留存 Swan 运行库的动态导入做静态核对，存在运行时提供的 passthrough view alignment、VST view matrices 和去畸变入口。项目 6.1.9 的公开 SDK 未提供这些状态的逐眼写入接口，符号仅证明存在内部渲染路径。静态差异、模块边界、定向样式和 Debug 打包通过，已保留数据仅安装。当前 Stage 一键打开、窗内真实画面和双眼合成待用户手测。

## 9. 固定 1 米开口

用户复验看到真实透视画面，认为不协调来自近处真实物体与远处开口边缘的深度冲突，并要求把开口固定在 1 米。按[入口与操作](../design/FULL-SPACE-PASSTHROUGH-DEBUG.md#入口与操作)，以首次放置时的 Stage 眼位作为固定圆心，沿原出场射线取距眼位 1 米的开口中心。拖动和方向按钮只改变开口方向，形状和宽高仍以原可视角度控制。

按[渲染与验收](../design/FULL-SPACE-PASSTHROUGH-DEBUG.md#渲染与验收)，复用原有 PASSTHROUGH 背景和排序组，将虚拟环境遮罩的近处开口平面接回外侧球壳。细柄、命中热区与开口一起按原角度比例换算到 1 米处。以现有网格更新接口完成静态检查、Debug 构建和保留数据仅安装，头显中用两三米外的墙或物体复核开口边缘的双眼合成，并确认拖动和应用窗口重叠处的显示。[网格更新 API](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs.resource/-mesh-resource/index.html) · [立体窗口边缘冲突研究](https://studios.disneyresearch.com/wp-content/uploads/2019/03/A-Computational-Model-for-Perception-of-Stereoscopic-Window-Violations-1-1.pdf)

2026-11-21 静态检查、模块边界及 Debug 构建通过，已保留数据仅安装。头显运行待用户手测。

## 10. 半米出场与近远调整

用户反馈 1 米偏远，要求开口改为 0.5 米出场并可自行调远。按[入口与操作](../design/FULL-SPACE-PASSTHROUGH-DEBUG.md#入口与操作)给现有开口位姿增加距离，空间拖动沿用 SDK 每个事件的三维位移，鼠标沿现有公共命中路径在细柄上消费竖向滚轮。距离先按普通窗口范围处理，继续使用当前 Stage 的手势捕获和关闭释放逻辑。[SpatialDragValue 6.1.9](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.gesture/-spatial-drag-value/index.html)

按[渲染与验收](../design/FULL-SPACE-PASSTHROUGH-DEBUG.md#渲染与验收)，同一距离驱动开口网格、细柄及其命中变换，保持原角宽高和普通细柄的比例。固定全景透视仍由原 Portal 提供。完成静态检查、Debug 构建和保留数据仅安装后，由用户在头显检查近远拖动、滚轮、透视与重开。

2026-11-21 静态差异、模块边界及 Debug 构建通过，已保留数据仅安装。头显运行待用户手测。

## 11. 自动测距和窗下调整面板

落实[入口与操作](../design/FULL-SPACE-PASSTHROUGH-DEBUG.md#入口与操作)。在现有 Stage 和原细柄下挂载可展开的普通空间附件，迁移现有宽高和形状控件，并增加显式重新计算。环境页保留开关和方向按钮，附件只随当前调试窗存在。

按[渲染与验收](../design/FULL-SPACE-PASSTHROUGH-DEBUG.md#渲染与验收)，在 Debug 按需取得空间数据权限，使用 6.1.9 空间网格锚点，以当前眼位经过开口中心和边缘的射线估算最近的可信轴向深度。首次和重新计算共用开口位置更新路径，手动位姿或形状修改取消旧结果，扫描与计算随关闭或 Stage 隐藏释放。完成定向静态检查、Debug 构建与保留数据仅安装，距离结果和附件输入由用户头显确认。[SDK 6.1.9 空间网格 API](https://developer-cn.picoxr.com/spatial-api/6.1.9/sensepack/sense/com.pico.spatial.sense.mesh/-mesh-tracking-manager/index.html)

2026-11-21 静态差异、模块边界、定向 SpatialUI 校验及 Debug 构建通过，已保留数据仅安装。真实网格的权限和可用范围、开窗测距、重算结果及附件输入待用户手测。

## 12. 连续拖动、拉角缩放与自动测距

用户观察到拖细柄经常断开，要求撤掉操作面板及手动调距。按[有效设计](../design/FULL-SPACE-PASSTHROUGH-DEBUG.md#入口与操作)，在实际按下时用公共捕获记录真实鼠标或空间指针，沿固定起拖平面继续接收移动。按开口样式配置四个长方形缩放角或两个椭圆轮廓折角，复用普通窗口角标绘制及公共命中。

环境页分别开关两种形状，移除附件、滚轮调距和显式重算。按[渲染与验收](../design/FULL-SPACE-PASSTHROUGH-DEBUG.md#渲染与验收)由首次放置、移动或缩放完成触发测距，拖动期间固定距离。完成静态检查、Debug 构建及保留数据仅安装，实际连续性由用户手测。

2026-11-21 静态差异、模块边界、定向 SpatialUI 检查及 Debug 构建通过，已保留数据仅安装。鼠标与空间抓取连续性、两种形状的角标与松手后的自动调距待用户手测。

## 13. 椭圆弧形标记与按需显示

用户反馈椭圆标记实际为旋转的长方形角标，两种形状的缩放标记均常驻。按[入口与操作](../design/FULL-SPACE-PASSTHROUGH-DEBUG.md#入口与操作)，用开口实际半轴和轮廓法线生成椭圆弧形标记，宽高变化后更新弧线。缩放标记沿用普通窗口的实际命中、邻近发现和抓取显现，视觉显隐独立于已捕获的输入。完成静态检查、Debug 构建和保留数据仅安装后，由用户复验曲率贴合与显隐行为。

2026-11-21 静态差异、TODO 校验、模块边界及 Debug 构建通过，已保留数据仅安装。头显中的弧度跟随、单角显现和离开收起待用户复验。

## 14. 椭圆四个鼠标缩放位

用户复验指出鼠标只触发左上和右下，报告类似普通窗口的低处缩放角鼠标命中问题。源码确认前版只为椭圆注册两个象限，透视窗控件未参与窗口鼠标退出到缩放角的交接。按[有效设计](../design/FULL-SPACE-PASSTHROUGH-DEBUG.md#入口与操作)为四个象限分别注册随轮廓变化的弧形标记和真实碰撞，接入鼠标悬停交接，点击由原 Stage 射线确认。实际鼠标命中和拖动效果在 Debug 仅安装后由用户复验。

2026-11-21 静态差异、TODO 校验、模块边界及 Debug 构建通过，已保留数据仅安装。低处四个弧形标记的实际鼠标显现、按下和拉伸待头显手测。

## 15. 首帧定距、多个开口和距离过渡

按[入口与操作](../design/FULL-SPACE-PASSTHROUGH-DEBUG.md#入口与操作)为每次点按创建独立实例，给环境页提供选择、方向和单窗关闭。先完成首次测距，再提交遮罩和控件。后续测距使用 Stage 帧时钟驱动可中断的距离过渡。多个开口共用 Stage 级空间网格扫描和既有输入仲裁。

按[渲染与验收](../design/FULL-SPACE-PASSTHROUGH-DEBUG.md#渲染与验收)把每个开口投影到同一外壳并从遮罩移除合并后的开口，暴露边缘按相应开口平面放置。继续使用一个真实透视球和一个虚拟环境遮罩。静态检查、Debug 构建、保留数据仅安装后在头显检查分离和重叠开口、独立关闭、首帧和后续距离过渡。[Portal API 6.1.9](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-portal-component/index.html)

## 16. 普通底栏与独立关闭

按[透视窗入口与操作](../design/FULL-SPACE-PASSTHROUGH-DEBUG.md#入口与操作)和[普通窗口底栏](../design/SPATIAL-DESKTOP.md#32-窗口底栏与容器菜单操作入口)，先提取项目普通底栏的背景、标题及关闭按钮，再把透视窗的标题和右侧关闭区挂在现有拖动锚点上。复用底栏展开动画和呈现路径，标题继续由原抓取所有者处理，关闭区沿真实命中派发给本窗。关闭同帧移除相关输入与附件，开口遮罩由现有场景循环更新。[AttachmentPanel API 6.1.9](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.content/-attachment-panel-builder/index.html)

2026-11-21 定向样式检查、静态检查、模块边界和 Debug 构建通过，已保留数据仅安装。底栏展开、拖动、鼠标和手势单独关闭，以及最后一个关闭后的环境恢复待头显手测。

2026-11-21 静态差异、TODO 校验、定向 SpatialUI 检查、模块边界及 Debug 构建通过，已保留数据仅安装。头显上的多个开口合成、重叠处双眼效果、首帧距离和调距动画待用户手测。

## 17. 手绘透视窗

按[手绘透视窗设计](../design/FULL-SPACE-PASSTHROUGH-DEBUG.md#手绘透视窗)在现有环境页加入入口和状态。复用现有 Stage 手部追踪读取原生捏合值和位置，以一个可更新的网格显示笔迹。沿起笔眼位投影并拟合窗口，使用原有开口创建、测距及合并遮罩。临时显隐由透视背景持有，遮罩更新后再恢复场景。交付静态检查、Debug 构建和仅安装，跟手、手势收尾、形状和恢复由用户在头显手测。[PICO 手部追踪](https://developer-cn.picoxr.com/document/spatial-sdk/hand-tracking/)、[网格更新 API 6.1.9](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs.resource/-mesh-resource/index.html)

2026-11-21 定向样式、静态差异、TODO、模块边界和 Debug 构建通过，已保留数据仅安装。左右手捏合、笔迹跟随、形状拟合及环境恢复待头显手测。

## 18. 手绘捏合未起笔

用户手测确认手边有圆球，反复捏合没有笔迹和反馈。旧起笔只接受 SDK 可选捏合强度至少 0.9，圆球却能单靠关节位置显示。当前证据尚无法区分现场的捏合字段缺失、未就绪和强度不足。按[手绘透视窗设计](../design/FULL-SPACE-PASSTHROUGH-DEBUG.md#手绘透视窗)，复用项目已有的掌宽与指尖分离度计算，在手绘模式优先由指尖实测闭合和分开驱动笔迹，捏合确认时立即放大圆球。普通窗口输入沿用原路径。验收以任一手捏合的即时反馈、持续线迹及松开提交为准。[HandTrackingData 6.1.9](https://developer-cn.picoxr.com/spatial-api/6.1.9/trackingpack/tracking/com.pico.spatial.tracking.hand/-hand-tracking-data/index.html)、[项目捏合证据](../research/HAND-GESTURE-TRACE-ANALYSIS.md)

2026-11-21 静态差异、TODO、模块边界和 Debug 构建通过，已保留数据仅安装。捏合起笔、球体反馈、跟手笔迹和松开提交待头显手测。

## 19. 长方形手绘分类

用户手测已能提交笔迹，但报告画成长方形仍被识别成椭圆。旧分类使用横平竖直的极值包围盒，再比较单点到两类边界的距离，倾斜、圆角和少量边缘抖动会改写结果。按[手绘透视窗设计](../design/FULL-SPACE-PASSTHROUGH-DEBUG.md#手绘透视窗)以轮廓凸包上最大内接四边形的面积占比识别四角。分割候选对角线两侧，各取最大三角形，组合为四边形；按轮廓顺序给候选顶点数设计算预算。分类独立于放置姿态和尺寸。增加倾斜、圆角长方形与细椭圆的回归规格，静态编译，真实手绘待头显复验。[内接四边形研究](https://arxiv.org/abs/1708.00681)

2026-11-21 静态差异、TODO、回归规格源码编译、模块边界和 Debug 构建通过，已保留数据仅安装。实际长方形和椭圆分类待头显手测。

## 20. 手绘进入和恢复的环境渐变

用户报告手绘前后环境瞬切。按[手绘透视窗设计](../design/FULL-SPACE-PASSTHROUGH-DEBUG.md#手绘透视窗)复用[普通换景](../research/full-stage-environment-mode.md#准备过渡与资源寿命)的 650 毫秒平滑曲线与逐帧限步，用环境专属父节点叠加手绘透明度，原有换景仍控制各环境实例。已有开口时继续使用固定透视球和缺口网格，渐变中的缺口表面使用透视背景，完全恢复后回到稳态设置。先淡出再开始画，测距和遮罩更新完成后渐显，取消时从当前透明度反向。交付静态检查、Debug 构建和仅安装，头显检查首个窗口、已有开口、取消和快速进出时的画面。[透明度 API 6.1.9](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-opacity-controller-component/index.html) · [Portal API 6.1.9](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-portal-component/index.html)

2026-11-22 静态差异、TODO、模块边界和 Debug 构建通过，已保留数据仅安装。实际渐变、既有开口处的双眼合成和快速取消待头显手测。

## 21. 手背说明与笔尖反馈

按[手绘透视窗设计](../design/FULL-SPACE-PASSTHROUGH-DEBUG.md#手绘透视窗)在绘制会话内接入一个只读说明附件，采用项目公共半透明面板样式及固定演示占位。用原有手部样本跟随手背位置，按头显位置逐帧朝向观看者，提交和取消时退役。笔尖沿用原反馈实体和绘制位置，使用双色锥形并在起笔时提亮。Debug 构建和仅安装后，头显手测左右手切换、说明位置及朝向、笔尖与笔迹对齐以及退场。[AttachmentPanel API 6.1.9](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.content/-attachment-panel-builder/index.html) · [手部关节 API 6.1.9](https://developer-cn.picoxr.com/spatial-api/6.1.9/trackingpack/tracking/com.pico.spatial.tracking.hand/-hand-joint/-index/index.html)

2026-11-22 样式、TODO、静态差异、模块边界和 Debug 构建通过，已保留数据仅安装。说明跟手、朝向、可读性及笔尖反馈待头显手测。

## 22. 手绘多边形与贴边缩放

按[手绘透视窗设计](../design/FULL-SPACE-PASSTHROUGH-DEBUG.md#手绘透视窗)将轨迹简化并用实填面积与旋转外包矩形比较，接近长方形时沿用标准长方形路径。其余轨迹按奇偶规则拆为凸片，由现有场景遮罩扣除片的并集。同一归一化轮廓驱动命中、测距与斜向贴边手柄；区分轮廓内部和外包参考区，保留凹口以及重叠开口。去掉预设椭圆入口。编译几何回归用例及 Debug 后仅安装，头显验证凹口、缩放及双眼实际合成。[PICO 网格 API 6.1.9](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs.resource/-mesh-resource/index.html) · [奇偶填充规则](https://www.w3.org/TR/SVG11/painting.html#FillRuleProperty)

2026-11-22 样式、TODO、静态差异、模块边界、几何回归源码编译和 Debug 构建通过，已保留数据仅安装。自动吸附、实际凹形遮罩及斜向缩放待头显手测。

## 23. 拐角回环与凸轮廓

用户报告拐角常出现外凸小圈和孤立小三角，明确要求底层只生成完整凸多边形。按[手绘透视窗设计](../design/FULL-SPACE-PASSTHROUGH-DEBUG.md#手绘透视窗)先在投影中收掉短回环和近闭合折返，再提取凸包和简化边缘。从清理结果计算方向和宽高，最终形状只能通过统一的凸包入口创建，矩形吸附、测距与缩放手柄共用该形状。单窗遮罩从完整边界连续成环，多窗使用每个窗口一个凸裁剪区域的并集。补充回环、凹口、自交与连续遮罩回归用例，编译及仅安装后由用户在头显复验。[Andrew 凸包算法](https://doi.org/10.1016/0020-0190(79)90072-3)

静态差异检查、任务索引检查、回归源码编译、模块边界检查和 Debug 打包通过，已保留数据仅安装。待用户在头显画带回环、凹口和自交的框，并在单窗及多窗条件下移动视线，复验角外是否仍有孤立小三角。

## 24. 透视窗初始朝向

用户报告生成的透视窗总有向左偏转。根据[手绘透视窗设计](../design/FULL-SPACE-PASSTHROUGH-DEBUG.md#手绘透视窗)，将头显朝向与轮廓中心偏移独立表示，用起笔位姿固定手绘投影平面，直接创建时复用当前头显位姿。让遮罩、命中、控件、测距及自动调距共用这份平面几何。编译左右偏置、不同朝向和调距的回归用例，安装后由用户分别在视野两侧手绘及连续直接创建，观察正对效果、框选位置及遮罩边缘。项目 BOM 为 6.1.9，沿用已有公共坐标转换。[HMDPose 6.1.9](https://developer-cn.picoxr.com/spatial-api/6.1.9/trackingpack/tracking/com.pico.spatial.tracking.hmd/-h-m-d-pose/index.html) · [PICO 坐标空间转换](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间数学_坐标空间转换.md)

2026-11-22 静态差异、TODO、回归源码编译、模块边界和 Debug 打包通过，已保留数据仅安装，左右框选时的实际窗面朝向及多窗遮罩待头显手测。

## 25. 透视窗标题与外侧缩放折线

按[局部透视窗设计](../design/FULL-SPACE-PASSTHROUGH-DEBUG.md#入口与操作)将底栏标题固定为「透视窗」。多边形先以当前长宽计算窗面边线，各边向外等距偏移，再取四个斜向的局部折线，截短极尖的交点。绘制和命中注册复用同一锚点。保留现有矩形缩放标志、显示与捕获路径。编译外移距离、斜边平行与斜角连接的几何回归，静态样式检查及 Debug 仅安装后由用户手测。[W3C 折线连接](https://www.w3.org/TR/SVG2/painting.html#StrokeLinejoinProperty)

2026-11-22 样式、静态差异、TODO、回归源码编译、模块边界及 Debug 打包通过，已保留数据仅安装。待头显检查标题、折线间距、转折与鼠标和手势抓取位置。

## 26. 透视窗弧面拖动与朝向

用户报告 §24 的固定窗面让透视窗沿平面平移，拖到侧面时从观察位置看过去明显倾斜。按[局部透视窗设计](../design/FULL-SPACE-PASSTHROUGH-DEBUG.md#入口与操作)恢复以创建眼位为中心的角向位移，开口中心和窗面法线由同一径向方向生成。保留起拖平面作为输入参考，拖动时固定距离，松手沿原流程自动测距。直接创建仍由当前头显决定中心位置，已有开口错开时一起重算窗面朝向。手绘保留按头显清理笔迹的步骤，再把清理后的视线投影到朝向眼位的平面。回归规格覆盖左右和上下拖动、角向移动后多窗遮罩以及手绘视线保留，编译安装后由用户在头显复验。[PICO 坐标空间转换](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间数学_坐标空间转换.md)

2026-11-22 静态差异、TODO、回归源码编译、模块边界与 Debug 打包通过，已保留数据仅安装。实际拖动弧度、窗面朝向和松手测距待头显手测。

## 27. 透视窗四角显示时限

用户要求点击底栏后四个缩放角约 3 秒自动收起。按[局部透视窗设计](../design/FULL-SPACE-PASSTHROUGH-DEBUG.md#入口与操作)为透视窗的指针点击归属设置 3 秒到期时间，现有逐帧更新同时收起四角并解除四角优先命中。沿用离开即收起、单角悬停及正在抓取时的反馈。编译点击到期、重复点击和普通窗口原有归属的回归规格，安装后由用户在头显复验。

2026-11-22 静态差异、TODO、回归源码编译、模块边界与 Debug 打包通过，已保留数据仅安装。静止鼠标下的三秒收起及跨时限持续缩放待头显手测。

## 28. 发光笔迹与透视裂边

按[手绘特效与裂边设计](../design/FULL-SPACE-PASSTHROUGH-DEBUG.md#手绘透视窗)提取用户参考图的青绿亮边、蓝色外辉和不规则外轮廓。将程序生成的透明发光纹理用于沿手部轨迹的笔迹与沿实际凸开口外侧的边带。复用 Stage 网格、无光照材质、渲染层序和帧时钟；边框仅在开口遮罩提交后显示，位姿和调距由同一开口驱动。补充外边带不占用开口内部的几何回归编译，安装后由用户复验颜色、清晰度、视觉交接和拖动。[PICO MeshModel 6.1.9](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs.resource/-mesh-model/index.html) · [PICO UnlitMaterial 6.1.9](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs.resource/-unlit-material/index.html)

2026-11-24 静态差异检查、TODO、回归源码编译、模块边界与 Debug 打包通过，已保留数据仅安装。实际笔尖光晕、亮景和暗景中的边缘、双眼合成和松手过渡待头显手测。

## 29. 裂纹笔尖与手绘松手灵敏度

用户认为实体笔尖与裂边风格不匹配，并反馈结束笔画需要将手指张得很开。按[手绘设计](../design/FULL-SPACE-PASSTHROUGH-DEBUG.md#手绘透视窗)用单个透明青绿裂纹替换原笔尖和领圈，保持亮芯在原描点。SDK 提供关节与 `pinchValue`，实际手绘优先按应用测得的指尖间距和掌宽判定。仅将手绘自判松手比例从 0.55 调为 0.43，保留 0.30 起笔阈值及原 SDK 回退的分界和条件。Debug 仅安装后由用户复验笔尖、轻微分指是否收笔及握持过程是否误触发。[PICO HandPinch 6.1.9](https://developer-cn.picoxr.com/spatial-api/6.1.9/trackingpack/tracking/com.pico.spatial.tracking.hand/-hand-pinch/index.html)

2026-11-24 静态差异、TODO、回归源码编译、模块边界和 Debug 打包通过，已保留数据仅安装。笔尖实际观感和松手手感待头显手测。

## 30. 复用导航球动效的笔尖

用户反馈裂纹笔尖太小，亮度变化不易察觉，要求使用导航球动效。按[手绘设计](../design/FULL-SPACE-PASSTHROUGH-DEBUG.md#手绘透视窗)让两处共用球体、光弧、外晕的绘制实现和 Stage 资源。笔尖放大并跟随原描点，等待和捏合时都更新光弧和呼吸，捏合时使用加速与提亮反馈。视觉实例不注册输入几何，原笔迹、导航球交互和手势识别沿用既有路径。编译、静态检查和 Debug 仅安装后，头显复验两种笔尖状态和原导航球。

2026-11-24 笔尖采用 6.5 厘米标称直径。静态差异、TODO、回归源码编译、模块边界和 Debug 打包通过，已保留数据仅安装。实际能见度、静止手指时的流动、捏合反馈及导航球待头显手测。

## 31. 独立的指尖球与捏合动效

用户澄清只参考导航球中元素的生成方式，要求指尖小球在捏住和松开时有不同效果。按[手绘设计](../design/FULL-SPACE-PASSTHROUGH-DEBUG.md#手绘透视窗)共用球面网格、分层绘制与资源生命周期，分别定义导航和笔尖的材质形态及动画。笔尖缩小，松开时以青绿细光丝和柔和外晕持续流动，捏住时收紧、提亮亮芯并加快光丝。保留减少动态效果设置、指尖原描点和手势输入。Debug 仅安装后头显复验松手、按住不动和重新捏合时的视觉差异。

2026-11-24 指尖球采用 3.8 厘米标称直径，捏住时目标缩放比例为 77%。静态差异、TODO、回归源码编译、模块边界和 Debug 打包通过，已保留数据仅安装。实际颜色、清晰度和两态过渡待头显手测。

## 32. 两厘米笔尖与球内光粒

用户要求笔尖缩小到约两厘米，并换掉与导航球相像的光带。按[手绘设计](../design/FULL-SPACE-PASSTHROUGH-DEBUG.md#手绘透视窗)改为半透明球体、中心亮点和一组实际在球内漂浮的光粒。松开时粒子分散并闪烁，捏住时聚向原描点并增强亮度。只复用网格、材质资源和可见实体的底层绘制，笔尖关闭时退役所属实体。静态检查与 Debug 仅安装后，复验球体大小及两种状态的识别性。

2026-11-24 静态差异、TODO、回归源码编译、模块边界与 Debug 打包通过，已保留数据仅安装。两厘米球体观感和两态粒子效果待头显手测。
