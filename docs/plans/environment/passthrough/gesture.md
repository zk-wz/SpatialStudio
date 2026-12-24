# 手绘入口、控制与捏合

[Full Space 局部透视调试](README.md)

## 17. 手绘透视窗

按[手绘透视窗设计](../../../design/desktop/FULL-SPACE-PASSTHROUGH-DEBUG.md#手绘透视窗)在现有环境页加入入口和状态。复用现有 Stage 手部追踪读取原生捏合值和位置，以一个可更新的网格显示笔迹。沿起笔眼位投影并拟合窗口，使用原有开口创建、测距及合并遮罩。临时显隐由透视背景持有，遮罩更新后再恢复场景。交付静态检查、Debug 构建和仅安装，跟手、手势收尾、形状和恢复由用户在头显手测。[PICO 手部追踪](https://developer-cn.picoxr.com/document/spatial-sdk/hand-tracking/)、[网格更新 API 6.1.9](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs.resource/-mesh-resource/index.html)

2026-11-21 定向样式、静态差异、TODO、模块边界和 Debug 构建通过，已保留数据仅安装。左右手捏合、笔迹跟随、形状拟合及环境恢复待头显手测。

## 18. 手绘捏合未起笔

用户手测确认手边有圆球，反复捏合没有笔迹和反馈。旧起笔只接受 SDK 可选捏合强度至少 0.9，圆球却能单靠关节位置显示。当前证据尚无法区分现场的捏合字段缺失、未就绪和强度不足。按[手绘透视窗设计](../../../design/desktop/FULL-SPACE-PASSTHROUGH-DEBUG.md#手绘透视窗)，复用项目已有的掌宽与指尖分离度计算，在手绘模式优先由指尖实测闭合和分开驱动笔迹，捏合确认时立即放大圆球。普通窗口输入沿用原路径。验收以任一手捏合的即时反馈、持续线迹及松开提交为准。[HandTrackingData 6.1.9](https://developer-cn.picoxr.com/spatial-api/6.1.9/trackingpack/tracking/com.pico.spatial.tracking.hand/-hand-tracking-data/index.html)、[项目捏合证据](../../../research/input/gestures/README.md)

2026-11-21 静态差异、TODO、模块边界和 Debug 构建通过，已保留数据仅安装。捏合起笔、球体反馈、跟手笔迹和松开提交待头显手测。

## 19. 长方形手绘分类

用户手测已能提交笔迹，但报告画成长方形仍被识别成椭圆。旧分类使用横平竖直的极值包围盒，再比较单点到两类边界的距离，倾斜、圆角和少量边缘抖动会改写结果。按[手绘透视窗设计](../../../design/desktop/FULL-SPACE-PASSTHROUGH-DEBUG.md#手绘透视窗)以轮廓凸包上最大内接四边形的面积占比识别四角。分割候选对角线两侧，各取最大三角形，组合为四边形；按轮廓顺序给候选顶点数设计算预算。分类独立于放置姿态和尺寸。增加倾斜、圆角长方形与细椭圆的回归规格，静态编译，真实手绘待头显复验。[内接四边形研究](https://arxiv.org/abs/1708.00681)

2026-11-21 静态差异、TODO、回归规格源码编译、模块边界和 Debug 构建通过，已保留数据仅安装。实际长方形和椭圆分类待头显手测。

## 20. 手绘进入和恢复的环境渐变

用户报告手绘前后环境瞬切。按[手绘透视窗设计](../../../design/desktop/FULL-SPACE-PASSTHROUGH-DEBUG.md#手绘透视窗)复用[普通换景](../../../research/environment/full-stage-environment-mode.md#准备过渡与资源寿命)的 650 毫秒平滑曲线与逐帧限步，用环境专属父节点叠加手绘透明度，原有换景仍控制各环境实例。已有开口时继续使用固定透视球和缺口网格，渐变中的缺口表面使用透视背景，完全恢复后回到稳态设置。先淡出再开始画，测距和遮罩更新完成后渐显，取消时从当前透明度反向。交付静态检查、Debug 构建和仅安装，头显检查首个窗口、已有开口、取消和快速进出时的画面。[透明度 API 6.1.9](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-opacity-controller-component/index.html) · [Portal API 6.1.9](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-portal-component/index.html)

2026-11-22 静态差异、TODO、模块边界和 Debug 构建通过，已保留数据仅安装。实际渐变、既有开口处的双眼合成和快速取消待头显手测。

## 21. 手背说明与笔尖反馈

按[手绘透视窗设计](../../../design/desktop/FULL-SPACE-PASSTHROUGH-DEBUG.md#手绘透视窗)在绘制会话内接入一个只读说明附件，采用项目公共半透明面板样式及固定演示占位。用原有手部样本跟随手背位置，按头显位置逐帧朝向观看者，提交和取消时退役。笔尖沿用原反馈实体和绘制位置，使用双色锥形并在起笔时提亮。Debug 构建和仅安装后，头显手测左右手切换、说明位置及朝向、笔尖与笔迹对齐以及退场。[AttachmentPanel API 6.1.9](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.content/-attachment-panel-builder/index.html) · [手部关节 API 6.1.9](https://developer-cn.picoxr.com/spatial-api/6.1.9/trackingpack/tracking/com.pico.spatial.tracking.hand/-hand-joint/-index/index.html)

2026-11-22 样式、TODO、静态差异、模块边界和 Debug 构建通过，已保留数据仅安装。说明跟手、朝向、可读性及笔尖反馈待头显手测。

## 22. 手绘多边形与贴边缩放

按[手绘透视窗设计](../../../design/desktop/FULL-SPACE-PASSTHROUGH-DEBUG.md#手绘透视窗)将轨迹简化并用实填面积与旋转外包矩形比较，接近长方形时沿用标准长方形路径。其余轨迹按奇偶规则拆为凸片，由现有场景遮罩扣除片的并集。同一归一化轮廓驱动命中、测距与斜向贴边手柄；区分轮廓内部和外包参考区，保留凹口以及重叠开口。去掉预设椭圆入口。编译几何回归用例及 Debug 后仅安装，头显验证凹口、缩放及双眼实际合成。[PICO 网格 API 6.1.9](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs.resource/-mesh-resource/index.html) · [奇偶填充规则](https://www.w3.org/TR/SVG11/painting.html#FillRuleProperty)

2026-11-22 样式、TODO、静态差异、模块边界、几何回归源码编译和 Debug 构建通过，已保留数据仅安装。自动吸附、实际凹形遮罩及斜向缩放待头显手测。

## 23. 拐角回环与凸轮廓

用户报告拐角常出现外凸小圈和孤立小三角，明确要求底层只生成完整凸多边形。按[手绘透视窗设计](../../../design/desktop/FULL-SPACE-PASSTHROUGH-DEBUG.md#手绘透视窗)先在投影中收掉短回环和近闭合折返，再提取凸包和简化边缘。从清理结果计算方向和宽高，最终形状只能通过统一的凸包入口创建，矩形吸附、测距与缩放手柄共用该形状。单窗遮罩从完整边界连续成环，多窗使用每个窗口一个凸裁剪区域的并集。补充回环、凹口、自交与连续遮罩回归用例，编译及仅安装后由用户在头显复验。[Andrew 凸包算法](https://doi.org/10.1016/0020-0190(79)90072-3)

静态差异检查、任务索引检查、回归源码编译、模块边界检查和 Debug 打包通过，已保留数据仅安装。待用户在头显画带回环、凹口和自交的框，并在单窗及多窗条件下移动视线，复验角外是否仍有孤立小三角。

## 24. 透视窗初始朝向

用户报告生成的透视窗总有向左偏转。根据[手绘透视窗设计](../../../design/desktop/FULL-SPACE-PASSTHROUGH-DEBUG.md#手绘透视窗)，将头显朝向与轮廓中心偏移独立表示，用起笔位姿固定手绘投影平面，直接创建时复用当前头显位姿。让遮罩、命中、控件、测距及自动调距共用这份平面几何。编译左右偏置、不同朝向和调距的回归用例，安装后由用户分别在视野两侧手绘及连续直接创建，观察正对效果、框选位置及遮罩边缘。项目 BOM 为 6.1.9，沿用已有公共坐标转换。[HMDPose 6.1.9](https://developer-cn.picoxr.com/spatial-api/6.1.9/trackingpack/tracking/com.pico.spatial.tracking.hmd/-h-m-d-pose/index.html) · [PICO 坐标空间转换](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间数学_坐标空间转换.md)

2026-11-22 静态差异、TODO、回归源码编译、模块边界和 Debug 打包通过，已保留数据仅安装，左右框选时的实际窗面朝向及多窗遮罩待头显手测。

## 25. 透视窗标题与外侧缩放折线

按[局部透视窗设计](../../../design/desktop/FULL-SPACE-PASSTHROUGH-DEBUG.md#入口与操作)将底栏标题固定为「透视窗」。多边形先以当前长宽计算窗面边线，各边向外等距偏移，再取四个斜向的局部折线，截短极尖的交点。绘制和命中注册复用同一锚点。保留现有矩形缩放标志、显示与捕获路径。编译外移距离、斜边平行与斜角连接的几何回归，静态样式检查及 Debug 仅安装后由用户手测。[W3C 折线连接](https://www.w3.org/TR/SVG2/painting.html#StrokeLinejoinProperty)

2026-11-22 样式、静态差异、TODO、回归源码编译、模块边界及 Debug 打包通过，已保留数据仅安装。待头显检查标题、折线间距、转折与鼠标和手势抓取位置。

## 26. 透视窗弧面拖动与朝向

用户报告 §24 的固定窗面让透视窗沿平面平移，拖到侧面时从观察位置看过去明显倾斜。按[局部透视窗设计](../../../design/desktop/FULL-SPACE-PASSTHROUGH-DEBUG.md#入口与操作)恢复以创建眼位为中心的角向位移，开口中心和窗面法线由同一径向方向生成。保留起拖平面作为输入参考，拖动时固定距离，松手沿原流程自动测距。直接创建仍由当前头显决定中心位置，已有开口错开时一起重算窗面朝向。手绘保留按头显清理笔迹的步骤，再把清理后的视线投影到朝向眼位的平面。回归规格覆盖左右和上下拖动、角向移动后多窗遮罩以及手绘视线保留，编译安装后由用户在头显复验。[PICO 坐标空间转换](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间数学_坐标空间转换.md)

2026-11-22 静态差异、TODO、回归源码编译、模块边界与 Debug 打包通过，已保留数据仅安装。实际拖动弧度、窗面朝向和松手测距待头显手测。

## 27. 透视窗四角显示时限

用户要求点击底栏后四个缩放角约 3 秒自动收起。按[局部透视窗设计](../../../design/desktop/FULL-SPACE-PASSTHROUGH-DEBUG.md#入口与操作)为透视窗的指针点击归属设置 3 秒到期时间，现有逐帧更新同时收起四角并解除四角优先命中。沿用离开即收起、单角悬停及正在抓取时的反馈。编译点击到期、重复点击和普通窗口原有归属的回归规格，安装后由用户在头显复验。

2026-11-22 静态差异、TODO、回归源码编译、模块边界与 Debug 打包通过，已保留数据仅安装。静止鼠标下的三秒收起及跨时限持续缩放待头显手测。

## 28. 发光笔迹与透视裂边

按[手绘特效与裂边设计](../../../design/desktop/FULL-SPACE-PASSTHROUGH-DEBUG.md#手绘透视窗)提取用户参考图的青绿亮边、蓝色外辉和不规则外轮廓。将程序生成的透明发光纹理用于沿手部轨迹的笔迹与沿实际凸开口外侧的边带。复用 Stage 网格、无光照材质、渲染层序和帧时钟；边框仅在开口遮罩提交后显示，位姿和调距由同一开口驱动。补充外边带不占用开口内部的几何回归编译，安装后由用户复验颜色、清晰度、视觉交接和拖动。[PICO MeshModel 6.1.9](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs.resource/-mesh-model/index.html) · [PICO UnlitMaterial 6.1.9](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs.resource/-unlit-material/index.html)

2026-11-24 静态差异检查、TODO、回归源码编译、模块边界与 Debug 打包通过，已保留数据仅安装。实际笔尖光晕、亮景和暗景中的边缘、双眼合成和松手过渡待头显手测。

## 29. 裂纹笔尖与手绘松手灵敏度

用户认为实体笔尖与裂边风格不匹配，并反馈结束笔画需要将手指张得很开。按[手绘设计](../../../design/desktop/FULL-SPACE-PASSTHROUGH-DEBUG.md#手绘透视窗)用单个透明青绿裂纹替换原笔尖和领圈，保持亮芯在原描点。SDK 提供关节与 `pinchValue`，实际手绘优先按应用测得的指尖间距和掌宽判定。仅将手绘自判松手比例从 0.55 调为 0.43，保留 0.30 起笔阈值及原 SDK 回退的分界和条件。Debug 仅安装后由用户复验笔尖、轻微分指是否收笔及握持过程是否误触发。[PICO HandPinch 6.1.9](https://developer-cn.picoxr.com/spatial-api/6.1.9/trackingpack/tracking/com.pico.spatial.tracking.hand/-hand-pinch/index.html)

2026-11-24 静态差异、TODO、回归源码编译、模块边界和 Debug 打包通过，已保留数据仅安装。笔尖实际观感和松手手感待头显手测。

## 30. 复用导航球动效的笔尖

用户反馈裂纹笔尖太小，亮度变化不易察觉，要求使用导航球动效。按[手绘设计](../../../design/desktop/FULL-SPACE-PASSTHROUGH-DEBUG.md#手绘透视窗)让两处共用球体、光弧、外晕的绘制实现和 Stage 资源。笔尖放大并跟随原描点，等待和捏合时都更新光弧和呼吸，捏合时使用加速与提亮反馈。视觉实例不注册输入几何，原笔迹、导航球交互和手势识别沿用既有路径。编译、静态检查和 Debug 仅安装后，头显复验两种笔尖状态和原导航球。

2026-11-24 笔尖采用 6.5 厘米标称直径。静态差异、TODO、回归源码编译、模块边界和 Debug 打包通过，已保留数据仅安装。实际能见度、静止手指时的流动、捏合反馈及导航球待头显手测。

## 31. 独立的指尖球与捏合动效

用户澄清只参考导航球中元素的生成方式，要求指尖小球在捏住和松开时有不同效果。按[手绘设计](../../../design/desktop/FULL-SPACE-PASSTHROUGH-DEBUG.md#手绘透视窗)共用球面网格、分层绘制与资源生命周期，分别定义导航和笔尖的材质形态及动画。笔尖缩小，松开时以青绿细光丝和柔和外晕持续流动，捏住时收紧、提亮亮芯并加快光丝。保留减少动态效果设置、指尖原描点和手势输入。Debug 仅安装后头显复验松手、按住不动和重新捏合时的视觉差异。

2026-11-24 指尖球采用 3.8 厘米标称直径，捏住时目标缩放比例为 77%。静态差异、TODO、回归源码编译、模块边界和 Debug 打包通过，已保留数据仅安装。实际颜色、清晰度和两态过渡待头显手测。

## 32. 两厘米笔尖与球内光粒

用户要求笔尖缩小到约两厘米，并换掉与导航球相像的光带。按[手绘设计](../../../design/desktop/FULL-SPACE-PASSTHROUGH-DEBUG.md#手绘透视窗)改为半透明球体、中心亮点和一组实际在球内漂浮的光粒。松开时粒子分散并闪烁，捏住时聚向原描点并增强亮度。只复用网格、材质资源和可见实体的底层绘制，笔尖关闭时退役所属实体。静态检查与 Debug 仅安装后，复验球体大小及两种状态的识别性。

2026-11-24 静态差异、TODO、回归源码编译、模块边界与 Debug 打包通过，已保留数据仅安装。两厘米球体观感和两态粒子效果待头显手测。

## 33. SpatialDraw 金属红色空间笔迹

将 [SpatialDraw](https://github.com/Khlros/SpatialDraw) 克隆到 Git 忽略的 `tools/SpatialDraw`，学习版本为 `6a225f77a0cfe678e089303bee8d3aab81d0803d`。上游默认右手颜色为 #FF7A59，笔刷模式为 Tube，采用纯色不透明 Metal 材质，半径 8 毫米。根据其材质参数、平滑、截面、法线及渐细圆头独立实现[手绘笔迹](../../../design/desktop/FULL-SPACE-PASSTHROUGH-DEBUG.md#手绘透视窗)，保留原始手部轨迹供开口拟合，并复用现有网格资源寿命。对照 PICO BOM 6.1.9 的 [PhysicallyBasedMaterial](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs.resource/-physically-based-material/index.html) 与 MeshModel；编译、检查并仅安装 Debug，交用户复验红色、金属高光、转折与圆头。两应用场景照明可能造成实际观感差异，最终以头显为准。

2026-11-25 已替换视线朝向的发光薄片为带法线的十二边圆管网格，移除笔迹透明度脉动，采用金属度 0.92、粗糙度 0.18、不透明材质及与参考一致的颜色混合和线性颜色转换。笔尖动效、捏合判定、开口拟合与最终裂边保持原样。Git 忽略规则、diff、TODO、模块边界、回归规格源码编译及 Debug 构建通过，已保留数据仅安装，未启动或执行运行测试，实际笔迹效果待用户手测。

## 34. 手绘模式提前收笔

2026-11-25 用户反馈进入手绘后立即恢复虚拟环境、无法画框。读取现有头显日志，两次点击分别在本地时间 17:21:46、17:21:52，说明框附件成功创建，约 2～3 秒后移除并产生对应透视窗底栏附件；未发现 debug_passthrough_window 异常记录。推断为原先单样本捏合与松手判定导致意外短笔画被提交，尚未直接取得手势状态证据。按照[手绘透视窗设计](../../../design/desktop/FULL-SPACE-PASSTHROUGH-DEBUG.md#手绘透视窗)，手势进入先确认连续 120ms 松开，再确认 80ms 新捏合，收笔需连续 80ms 松开，追踪中断不累计松手；保留原掌宽比例和 SDK 回退阈值、拟合尺寸条件与金属笔迹。记录仅包含起笔和拟合结果的诊断事件，不记录手部坐标。编译手势时序规格，构建 Debug 并仅安装，待用户复验入口停留及一次正常完整画框。

静态检查、TODO、手势时序规格源码编译、模块边界与 Debug 构建通过，已保留数据仅安装，未启动或执行动态测试。

## 35. 细蓝色金属笔迹

用户已确认参考笔迹观感，要求直径减半、仅轻微停顿增粗，并调整为科技蓝。按[手绘透视窗设计](../../../design/desktop/FULL-SPACE-PASSTHROUGH-DEBUG.md#手绘透视窗)将管径从 16mm 改为 8mm，圆头长度和渐细范围同比缩短，使用偏青的亮蓝 #36B9FF，保留原 PBR 金属度及粗糙度。原网格无独立停顿增粗参数，此次通过采样停留时间为视觉管径提供最多 8% 的局部增量，不累积笔画、不影响开口拟合或原手势判定。复用原采样及网格替换路径，更新几何规格，构建并仅安装后交用户手测。

静态、TODO、几何规格源码编译、模块边界与 Debug 构建通过，已保留数据仅安装，实际笔径与颜色待头显手测。

---

[上一节：开口、双眼对齐与测距](opening.md) · [下一节：轨迹材质、消散与切景](stroke.md)
