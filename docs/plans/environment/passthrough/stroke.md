# 轨迹材质、消散与切景

[Full Space 局部透视调试](README.md)

## 36. 浅冰蓝笔迹与材质候选

用户反馈当前蓝色偏深，要求淡而明亮，并了解其他空间材质。按[手绘透视窗设计](../../../design/desktop/FULL-SPACE-PASSTHROUGH-DEBUG.md#手绘透视窗)将底色改为 #B5E9FF，保留上一版金属度、粗糙度和笔径，补 10% 线性基色自发光以减轻暗部浓重，不引入光晕网格。PICO [6.1.9 PBR API](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs.resource/-physically-based-material/index.html) 支持 BaseColor、Metallic、Roughness、EmissiveColor，基本候选包括低金属度釉面陶瓷、亮面树脂、弱自发光 PBR；[RealityKit PBR Surface](https://developer.apple.com/documentation/shadergraph/realitykit/pbr-surface-(realitykit)) 与 [visionOS 可调玻璃示例](https://developer.apple.com/documentation/visionos/implementing-adjustable-material-in-visionos) 还展示独立清漆高光和 Shader Graph 玻璃，PICO 高阶材质需通过 [ShaderGraphMaterial](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_渲染_shadergraphmaterial.md) 制作并验证节点支持。真实透视像素折射与视角效果未证实，不等同于透明 PBR；其他候选仅调研，不在本轮替换既有材质。编译并仅安装后交用户手测浅蓝和高光。

静态、TODO、模块边界及 Debug 构建通过，已保留数据仅安装，实际浅蓝和高光待头显手测。

## 37. 等离子空间切割笔迹

用户要求笔迹再细一点并选择能够体现科技感与时空分割的材质。按[手绘透视窗设计](../../../design/desktop/FULL-SPACE-PASSTHROUGH-DEBUG.md#手绘透视窗)选择浅冰蓝实体能量丝而非反光金属、普通透明玻璃或粗大霓虹光带。将常规直径定为 6mm，缩短圆头，保留 8% 停顿增粗及原轨迹拟合。在同一 PBR 圆管上使用低金属度、高光和蓝白发光纹理，发光纹理坐标按已绘制实际弧长分布，新增长度不改变已有区域的坐标映射；Stage 共享纹理，不新增光晕几何或每帧材质重建。核对 [PICO 6.1.9 PBR](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs.resource/-physically-based-material/index.html) 和 [动态网格](https://developer-cn.picoxr.com/document/spatial-sdk/mesh-model/)，编译几何规格和 Debug，仅安装交用户手测笔迹与实际空间分割感。

静态、TODO、几何规格源码编译、模块边界与 Debug 构建通过，已保留数据仅安装，未执行动态测试。当前能量亮纹沿线静态分布，实际颜色、质感及清晰度待用户手测。

## 38. 细蓝色线芯与环绕火焰

用户反馈能量笔迹泛白，要求继续减细并在线条外围生成火焰状效果。按[手绘透视窗设计](../../../design/desktop/FULL-SPACE-PASSTHROUGH-DEBUG.md#手绘透视窗)将实体圆管直径改为 4mm，基础颜色 #2EA9FF，降低红通道和自发光强度，保持 8% 停顿增粗。沿原圆管平行运输截面生成共有路径的四条扭转火舌薄片，以半透明蓝色纹理呈现尖尾、疏密和流动；纹理阶段由 Stage 共享，正常帧只更新材质纹理，不重建火焰网格。原深度与 draw stack 路径、手势及轮廓拟合不变，减少动态效果时冻结火焰纹理；取消、提交和退役时线芯与火焰共同隐藏或释放。编译几何规格与 Debug 后仅安装，用户复验蓝色、火焰形态及交互。

静态、TODO、几何规格源码编译、模块边界与 Debug 构建通过，已保留数据仅安装；实际蓝色色相、火焰视觉和性能待头显手测。

## 39. 透视遮罩截断独立虚拟模型

用户保留现场并报告虚拟长方体被透视窗延伸平面截成两半。静态确认单窗遮罩从真实轮廓直接连到同一深度的几十米圆环，多窗也将整个扩展矩形置于近处；普通面板绕过深度测试而独立模型拥有真实深度，符合该故障机制。按[渲染与验收](../../../design/desktop/FULL-SPACE-PASSTHROUGH-DEBUG.md#渲染与验收)保留物理开口原始位置，通过窄的凸轮廓外扩带连接远处壳体；多窗仅真实并集边界靠近其对应的窗面，其他顶点在远壳上。不修改独立模型深度测试。PICO [PortalMaterial 6.1.9](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs.resource/-portal-material/index.html) 无公开深度写入控制，[PortalComponent](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-portal-component/index.html) 的 allowClipping 已为 false，不能据此声称遮罩不写深度。使用原眼位更新阈值维护远壳退距，增加单窗、多窗的窗外射线深度及双眼开口规格；Debug 编译仅安装后用户复验长方体、重叠开口和边缘。紧贴开口边界的实际深度合成仍需头显验证。

静态、TODO、几何规格源码编译、模块边界与 Debug 构建通过，已保留数据仅安装，未操作现场复现、未执行动态测试。原长方体截断故障及实际双眼开口边缘待用户复验。笔迹静态火焰与深浅过渡另行处理。

## 40. 环境遮罩与普通模型的深度隔离

用户复验确认大平面截断已解决，但紧贴或穿过透视平面时独立模型仍被开口形状裁切。依据[渲染与验收](../../../design/desktop/FULL-SPACE-PASSTHROUGH-DEBUG.md#渲染与验收)，保留 §39 几何和近处实际边缘，不再直接将近处遮罩挂在 Stage 外层。打开至少一个透视窗时，将环境原有 scenery 根挂入内层目标世界；近处遮罩及内层目标世界同属于环境合成 PortalWorld，外层固定透视球指向该合成世界。独立模型、桌面窗口和输入仍留在 Stage owner；无开口时恢复原场景根与原背景球直接绑定，取消/绘制淡出和关闭交接保持。SDK 6.1.9 的 [PortalWorldComponent](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-portal-world-component/index.html) 与 [PortalComponent](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-portal-component/index.html) 允许多个 Portal/World 配对并规定兄弟或父子关系，尚未发现公开资料保证嵌套 Portal 最终深度隔离或真实透视合成；本轮使用两个配对、保留原无窗路径，通过 Debug 仅安装交用户复验，未改变模型材质深度测试、不改笔迹。

静态、TODO、模块边界及 Debug 构建通过，已保留数据仅安装；未执行动态测试，嵌套合成能否保持虚拟环境、开口内真实透视和贴边模型完整性待用户复验。

## 41. 开口内独立模型被真实透视覆盖

用户手测确认 §40 嵌套 Portal 未解决截断，进一步明确是在眼睛经开口看其后方模型时，模型缺失与开口形状一致的区域，而非仅窗外近处遮罩深度。撤回无效的嵌套结构，保留用户确认有效的 §39 退距几何与原背景排序组。依据 [SortAsUIElementComponent 6.1.9](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-sort-as-u-i-element-component/index.html)，独立模型的实际渲染叶加入混合三维/UI 排序，使用零距离偏置保留物理距离，保留已有 authored DrawOrderGroup；环境远处排序参考也覆盖模型实际范围。所有放置和恢复模型共用原创建路径，保持模型自己的深度写入、测试、材质、输入和实体位置。当前推断原本未加入工作区排序的模型可能在 Portal 背景合成之前被擦除，未取得内部逐像素合成证据，效果待用户复验；不将编译当作深度隔离成功。

静态、TODO、模块边界与 Debug 构建通过，已保留数据仅安装。未执行头显动态测试，从开口看后方模型的完整性及模型彼此遮挡待用户复验。

## 42. 普通窗口和实体模型的透视合成差异

用户手测确认 §41 排序调整没有变化，普通应用窗口可正常跨越透视开口，独立长方体仍缺失开口形状的区域。静态核对普通 Linux 正文与 Host 栅格的 VideoMaterial 明确关闭 depthTest/depthWrite，独立长方体为默认不透明 GLB PBR 材质，实体保留真实深度。这是两类内容的关键差别，模型正常深度语义不属于缺陷。进一步核对锁定的 6.1.9 Java ABI 及既存 20261001 固件材料证据（EAL SHA-256 18da55817dbdc482b1adcc2d3165ced4eaf61c8491abafdd164fe08226d06173），PortalMaterial 的基础 Java 类没有 depthTest/depthWrite 控制方法，PBR/Unlit 具有该方法；已有 EAL PortalMaterial::create 在 0x2ea14fc 进入 0x2ea1678 固定内置材质创建路径，未见使用传入的混合枚举配置深度写入。DrawOrderGroup 有底层 DepthPassMode，但锁定公开类只支持 create，未暴露该模式。不能将透明混合、排序或嵌套直接当作深度隔离保证。现有观测支持透视合成与正常三维深度路径冲突，尚未直接证明最终逐像素深度或模板操作；用户本轮询问机制，不追加未有证据的代码试验，不通过全局关闭模型深度掩盖问题。原故障待定位进一步可用的独立背景深度合成路径。

## 43. 真实透视世界直接呈现模型

用户要求解决 §42 记录的冲突。锁定 SDK 未暴露 Portal 局部深度写入或自定义渲染深度组模式；既有环境场景数据中的 DrawOrderGroupContainerComponent 仅观察到 Default，不擅自改内部资源或反射私有接口。依据 [PortalWorldComponent](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-portal-world-component/index.html) 和 [ModelComponent](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-model-component/index.html)，在已有真实透视背景球的目标世界加入模型纯视觉实例，只复制静态视觉层级和共享网格、材质的 ModelComponent，由现有环境遮罩限制可见区域；Stage 保持原模型、输入和物理，画面由真实模型几何和原材料生成，不以关闭深度、截图或倍率补偿冒充。撤回 §41 无效排序试验。共享视觉资源，只在透视目标切换/模型创建/关闭时生成或销毁，使用唯一 Pose 提交位置旋转与缩放，导入世界和删除复用同一所有权。当前放置入口为静态不透明长方体 GLB，透明材质及动画模型未在本轮验证范围。编译、仅安装，交用户检查开口内外连续显示、多个模型深度关系、关闭开口与绘制淡出恢复。

静态、TODO、模块边界、Debug 构建与仅安装完成。未执行动态测试，模型在真实透视世界内的实际合成、窗边交接与多模型深度关系待用户复验；该路径仅在透视开口和虚拟环境同时可见时存在额外绘制实例，头显性能未测。

## 44. 开口外侧双眼缺环

用户复验明确两眼开口内部均正常显示模型，证实 §43 的真实透视世界视觉实例有效；窗外紧邻边缘存在透明缺环，左眼明显宽于右眼。当前近边缘退距肩面仍可能在外部深度路径遮挡模型，双眼视线的不同使缺环宽度不一致。按[渲染与验收](../../../design/desktop/FULL-SPACE-PASSTHROUGH-DEBUG.md#渲染与验收)将原单个目标世界视觉实例扩为同一生命周期的真实透视与虚拟环境两个目标世界实例，后者与 scenery 同级而不随环境透明度渐隐。两者共享原网格/材质及唯一 Pose，保留 Stage 正常实体呈现和深度，不增加每帧网格复制、不使用单眼补偿或改窗口距离。目标列表变化或模型新建时更新视觉实例，旋转/移位/缩放复用原提交；最后一个开口关闭及模型删除均释放。编译并仅安装，交用户逐眼复验外圈、内外交接及移动。

静态、TODO、模块边界、Debug 构建和保留数据仅安装完成；未启动或执行动态测试，双眼缺环及额外绘制开销待头显复验。

用户随后确认显示终于正确，原双眼缺环按该反馈闭合；额外绘制开销仍未量化。

## 45. 笔迹年龄渐变与消散光粒

用户确认 §44 双眼模型显示正确，要求继续优化手绘线条，关闭持续火焰动画，改为深蓝新笔迹带少量粒子，随后随真实时间逐渐变淡并消散，稳定轨迹比原常态更淡。按[手绘透视窗设计](../../../design/desktop/FULL-SPACE-PASSTHROUGH-DEBUG.md#手绘透视窗)按采样时间分段使用共享静态发光纹理和独立 PBR 颜色，连续截面共用原圆管路径，时间只驱动活跃段材质颜色；再次采样时合并已稳定段，重用网格和实体，不更新未变化的几何。粒子使用少量固定复用的 Stage 视觉叶，按采样释放和寿命漂散，仅更新位置大小透明度，不重建纹理/网格。保留笔径、8% 停顿增粗、原输入和拟合，以及已确认的透视双世界呈现。补充年龄分段/渐变规格，静态检查、Debug 构建及仅安装交用户手测观感和流畅度。

已移除火焰网格和 12 帧切换纹理，新笔迹在约 1.2 秒内由深蓝变为弱发光浅蓝，最多复用 16 枚短寿命光粒，固定纹理及平面网格，动画更新约 30Hz。静态、TODO、年龄几何规格源码编译、模块边界、Debug 构建及仅安装通过；实际观感及帧率待用户手测。

## 46. 加强深蓝至亮青的变化和粒子

用户反馈 §45 的两态颜色接近、粒子不明显，明确要求深蓝随时间变为较亮青色。按[手绘透视窗设计](../../../design/desktop/FULL-SPACE-PASSTHROUGH-DEBUG.md#手绘透视窗)将起始色设为深钴蓝 #102AAE，稳定色为亮青 #2CF2E9，同步增大青色自发光并延长渐变至 1.6 秒。保持现有分段材料和共用网格，不恢复火焰。粒子用更宽、更亮的蓝青亮芯、每次成对释放、较长寿命和更远的三维飘散，复用 24 枚粒子上限；装饰粒子复用笔尖发光层的无深度遮挡材质，实体笔迹与独立模型深度不改。构建、仅安装交用户手测色相跨度、粒子可见性和流畅度。

静态、TODO、年龄几何规格源码编译、模块边界、Debug 构建和保留数据仅安装通过；头显色差、粒子可见度和流畅度待用户手测。

## 47. 短斜面弧形网格围栏

用户要求形成的透视窗边缘采用沿实际轮廓、有夹角及弧线的短网格围栏，配色参考画笔。按[手绘透视窗设计](../../../design/desktop/FULL-SPACE-PASSTHROUGH-DEBUG.md#手绘透视窗)替换旧发光带，生成向外及向观察方向弯曲的格面，围栏横向轨迹保持真实多边形底边，顶部外拱，竖向边采用弧形退展，角点共用连接位置。使用静态透明网格纹理，深蓝到亮青、两排开敞格子，边缘纤细，不填充开口内部，不保留旧裂边脉动。仅轮廓宽高改变时更新网格，移动、自动测距复用原位姿；不改变真实遮罩、开口深度、已确认双眼模型、拖动、缩放或当前笔迹。补充闭合、外部几何与弧度规格，编译、仅安装交用户手测。

静态、TODO、曲面网格规格源码编译、模块边界、Debug 构建与保留数据仅安装通过，实际网格形态、配色及双眼观感待用户手测。


## 48. 连续笔迹年龄渐变

用户反馈按段变淡时发生明显割裂。按[手绘透视窗设计](../../../design/desktop/FULL-SPACE-PASSTHROUGH-DEBUG.md#手绘透视窗)移除时间分桶和材质色阶，使用圆管每个截面的采样时间计算连续颜色坐标，沿管面插值，同一 Stage 复用静态底色与发光渐变纹理。使用 [SDK 6.1.9 PBR 公开材质接口](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs.resource/-physically-based-material/index.html)，保留深钴蓝到亮青的过渡和 1.6 秒时长。稳定前缀和近期尾部共用稳定截面和相同 UV，只有尾部年龄坐标按约 30Hz 刷新，不时钟驱动重算路径或替换纹理。保持粒子、笔径、输入、开口和边框不变。补充共享截面、连续年龄坐标、静止变色及最终稳定的规格，静态检查、Debug 构建和仅安装后由用户检查头显渐变及流畅度。

静态、TODO、连续渐变规格源码编译、模块边界、Debug 构建及保留数据仅安装通过；未启动应用或运行测试，头显渐变连续性及流畅度待用户手测。


## 49. 等径笔迹与起点柔和渐显

用户反馈起笔区域过细，要求通过渐变显现而非几何粗细来表现起点。按[手绘透视窗设计](../../../design/desktop/FULL-SPACE-PASSTHROUGH-DEBUG.md#手绘透视窗)移除原圆管首尾路径的收细曲线，全部真实采样位置保持正常笔径，保留短圆头及停顿局部增粗。起点约 18 毫米沿弧长以平滑透明度曲线淡入，共用原年龄渐变色谱。使用 [SDK 6.1.9 FADE 混合](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs.resource/-blending-mode/index.html)让起点颜色与高光同时淡入，仅短起点区域使用透明材质，保持其余笔迹不透明及现有深度表现。起点与主体共用截面、颜色一致；短笔迹保留完整几何。复用固定纹理和现有约 30Hz 的年龄坐标刷新，起点稳定后不再时钟上传。保持粒子、透视开口、边框和输入。补充等径、透明度曲线、共享边界和短线规格，编译和仅安装交用户手测。

静态、TODO、等径与淡入规格源码编译、模块边界、Debug 构建和保留数据仅安装通过；未启动应用或运行测试，头显起笔透明渐显及接缝观感待用户手测。


## 50. 透视开口羽化试验

用户要求撤下立体网格并尝试羽化。按[手绘透视窗设计](../../../design/desktop/FULL-SPACE-PASSTHROUGH-DEBUG.md#手绘透视窗)删除独立网格实体、网格纹理和生成路径，核对 [SDK 6.1.9 PortalMaterial](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs.resource/-portal-material/index.html) 与 [PortalComponent](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-portal-component/index.html) 及既有环境父节点 alpha 结论：公开 Portal 无连续透明度遮罩，OpacityController 不影响 PortalMaterial。采用实际开口轮廓内侧约 1.2° 的固定微细覆盖率采样近似羽化，窄框按自身尺寸减小宽度，中央保留全透视；空间透视和虚拟世界仍由原两 Portal 渲染，不使用摄像头纹理、黑色渐变覆盖或新世界复制。羽化采样按局部角尺寸缓存，同一单窗观察位变化复用羽化几何，多窗重叠取更低虚拟覆盖率，限制采样预算以免随窗尺寸无界增长。保持原外侧壳体、双世界视觉模型实例、底栏及交互。补充覆盖率曲线、实际平面、核心无遮挡、重叠和图案稳定规格；静态编译和仅安装后由用户检查实际羽化、颗粒、双眼效果与流畅度。

静态、TODO、覆盖率及几何规格源码编译、模块边界、Debug 构建及保留数据仅安装通过；未启动应用或运行测试。头显羽化是否细腻、双眼模型共存和流畅度待用户手测。


## 51. 退役微几何并核对真实 GPU 羽化路径

用户明确拒绝 §50 的卡顿微几何试验，并要求实施[固件原生透视调研](../../../research/environment/full-stage-native-passthrough-feather.md)所得的 GPU 连续透明度路线。按[有效设计](../../../design/desktop/FULL-SPACE-PASSTHROUGH-DEBUG.md#手绘透视窗)移除 EnvironmentFeatherMask、缓存以及合并高密度微网格的所有运行路径，直接复用已存在的 EnvironmentCutoutUnion；不恢复网格围栏，保留双世界视觉模型、照片环境部分透视背景、测距、拖动、缩放和存档。原硬开口的几何规格保留，移除已退役的微几何规格。

真实 GPU 羽化路径拟由原生遮罩或应用自有环境着色器实现。6.1.9 的 ShaderGraphMaterial 只提供加载已打包材质与参数修改，无法从 Kotlin 运行时编译新图。已执行 pico-cli 0.6.1 环境检查和 editor doctor；后者明确返回 EDITOR_PLATFORM（当前 Linux 不受支持，仅 Windows/macOS）、EDITOR_INSTALLATION（未安装）。没有可供加载的已编译 SDF 图，未使用私人 ABI 或未验证的单眼纹理方案，不升级 SDK，不声称已交付连续羽化。待支持环境创作材质后，先为自有照片/全景环境验证实际逐眼投影，采用射线与真实开口平面交点、凸轮廓距离和平滑 alpha；通过后才研究完整 3D Bundle 的通用材质/合成能力。当前先静态构建、仅安装恢复原开口，由用户手测先前卡顿是否解除。

静态、TODO、原几何规格源码编译、模块边界、Debug 构建及保留数据仅安装通过；未启动应用或运行测试。卡顿是否解除和双眼显示待头显手测，真正连续羽化因公开原生接口和材质工具链未闭合仍未实施。


## 52. 固定透视窗口与环境列表管理

用户要求去掉空间窗口形式，用户可见名称为「透视窗口」，在环境页列表选择并短暂高亮、单独删除，创建和删除平滑呈现。按[最新设计](../../../design/desktop/FULL-SPACE-PASSTHROUGH-DEBUG.md#入口与操作)移除透视窗口专属的底栏、缩放角、鼠标及空间抓取路径、碰撞、附属栅格和输入租约；保留手绘、首次自动测距、凸轮廓、原双世界模型合成与完整存档。Stage 按稳定 ID 投影已呈现且未删除的区域供应用环境页与 Debug 共用，选中只生成短时无输入轮廓高亮，不把区域实体加入输入路径。绘制结束提交完整开口再沿既有环境渐入，删除按平滑曲线收合到轮廓内部并在完成后回收；不新增微几何、世界复制或连续 Alpha 能力声明。减少动态效果缩短动画。退役旧缩放规格，补充收合位置、动画曲线与高亮几何规格，静态、Debug 构建及仅安装后交用户体验。

静态检查、TODO、收合与高亮规格源码编译、模块边界、Debug 构建及保留数据仅安装通过。初次构建与其它会话并行写入 Gradle 中间 Jar 导致编译器读类异常，待其结束后顺序重建成功。未启动应用或运行测试，头显列表对应、关闭动画、正常窗口输入及独立物体共存待用户手测。

## 53. 正式导航环境面板刷新与照片 Alpha 羽化

用户实机反馈原列表无新增、开口仍为硬多边形。按[入口与操作](../../../design/desktop/FULL-SPACE-PASSTHROUGH-DEBUG.md#入口与操作)及[渲染与验收](../../../design/desktop/FULL-SPACE-PASSTHROUGH-DEBUG.md#渲染与验收)，导航环境窗口直接收集 Stage 自有列表 StateFlow，遮罩提交后发布稳定 ID 与轮廓，创建卡片之后显示各窗缩略图，选中高亮并删除；移除旧 Debug 入口。照片背景复用已存在的显示 Alpha 纹理，利用固定框选视点、实际曲面位置和凸轮廓的角距离生成连续过渡，原照片外缘与多窗覆盖同时保留，绘制后等纹理就绪再渐显；删除差值图层只对移除区域渐显，结束即合并。与照片曲面当前投影版本共享同一映射，不新增连续重建密集微几何。内置 3D Bundle 保留现有硬开口合成，公开 Portal 无连续 Alpha 参数，不能将照片实现宣称为通用羽化。静态检查、Debug 构建、仅安装后交用户手测真实边界、列表刷新、独立模型双眼及删除平滑性。

静态检查、TODO、羽化连续性与偏心凸三角形规格源码编译、模块边界、Debug 构建和保留数据仅安装通过。未主动启动或运行测试；照片真实透视 Alpha、双眼观感、编辑时的耗时、正式环境面板实时刷新及关闭效果待用户手测。内置 3D Bundle 连续羽化仍未实现。

---

[上一节：手绘入口、控制与捏合](gesture.md) · [下一节：照片环境、深度与空间校准](depth.md)
