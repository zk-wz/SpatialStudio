# Full Space 原生透视边界与键盘透视静态调研

[环境、透视与资源](README.md)

2026-11-25：用户反馈此前微细几何覆盖率羽化试验严重卡顿，明确要求调研 PICO 系统沉浸度边界和键盘透视。本轮只读分析用户指定的 Swan 6.3.0-202611131156-RELEASE-user-swan-b18279-b4caf40c9e 分析包及当前项目 SDK 6.1.9、已公开 6.2.8 API；未运行固件、未改产品代码、未构建/安装或执行头显测试。6.3.0 制品不是当前产品目标固件的运行验证。

## 原生渲染证据

核心文件为分析包 `07-apex/com.pico.spatial.runtime_service/lib64/libspatial.engine.so`，SHA-256 为 `9d65e06069b77f66b2c48cf97bf0d785668227b6a98828f1a902e392b884c4e3`。静态读取 ELF 动态符号、材质包的导出偏移与长度、嵌入的材质参数元数据及渲染标签，不调用内部函数。下列偏移是该固定文件中的材质包文件偏移，用于定位证据而非调用地址。

| 渲染子系统 | 观察证据 | 结论边界 |
|---|---|---|
| 沉浸度边界 | `ImmersiveSeeThroughRenderer`，`SeeThroughRenderManager`，`SpatialView::setImmersiveProgress/Center/Direction`，`ImmersiveScissorLeftEye/RightEye`；`IMMERSIVEPROCESSERENGINE` 材质（0x9ef1c4，35670 字节）具有 `ImmersionRatio`、`AnimationAlpha`、`ImmersiveEnabled`、`BoxScale`；`IMMERSIVESCISSORCOMPUTE`（0xa25f06）与 `IMMERSIVECOMPUTELPAC`（0xa20d1f） | 引擎自身持有沉浸度内容与逐眼裁剪/计算路径。不是应用创建密集的开孔网格。共享 IBL 着色源码中有按归一化方向和沉浸度执行 smoothstep 的逻辑，只证明照明过渡也受该参数控制，不能将该源码直接当成边界像素公式。 |
| 普通键盘透视 | `KeyboardSeeThroughRenderer`、`KeyboardData`、`SpatialRenderPipeline::setKeyboardSeeThroughData` 的双目视图重载以及独立 `KEYBOARDSEETHROUGH` 材质（0x9f7d1a，30924 字节） | 由引擎专用透视渲染器处理键盘区域；普通键盘具体边缘权重算法尚未恢复。 |
| PICO 键盘透视 | `PicoKeyboardSeeThroughRenderer`、`PicoKeyboardData`、对应双目数据设置；`PICOKEYBOARDSEETHROUGH` 材质（0x9ff5e6，54172 字节），专用参数 `customAlpha`、`enableAnalyticSdf`、`shapeCenter`、`shapeHalfExtent`、`cornerRadius`、`connectorNotch`，以及日志模板中 mesh/analyticSdf 两种模式 | 有解析型距离场轮廓和透明度控制，明确存在专用 GPU 材质路径，不能从元数据推断所有键盘都采用完全相同的 SDF 公式。 |
| 空间 Mask | `SPACEMASK` 材质（0xa2b4d4，93635 字节），具备透明混合、SDF sphere/ray trace/line segment distance 及 texture mask 变体；`fadeThickness`、`fadeSmoothness`、`fadeBoost`、`radius` 等参数；`SpatialRenderPipeline` 对应空间遮罩状态、形状和羽化参数方法 | 底层确有与需求接近的连续羽化遮罩机制；它是引擎能力，不等于第三方 Spatial SDK 已公开对应入口。 |

同一分析包中的 `01-apk/pico/WorldSpace/WorldSpace.apk` 含 `libworldspace.so`，其 JNI/DEX 元数据指向系统 Home 的 ParallelSpaceMask 调节、Immersion 进度管理，以及原生 `SeeThroughControllerComponent` 的键盘/人体透视效果选择。Runtime APEX 的 `libspatial.eal.client.so` 也存在该内部 ECS 组件的类型与反射符号。该证据说明这些能力存在于系统软件栈，不证明普通应用能够自行提供任意键盘数据或遮罩，也不作为私人 ABI 调用依据。系统 `XRRuntime.apk` 的原生库包含 OpenXR passthrough 和 PICO keyboard/environment passthrough 扩展标识；引擎包含键盘透视状态查询及变化事件。扩展字符串存在不等于当前设备的普通应用会话实际枚举支持或有控制权限，不能将状态查询视作自定义蒙版 API。

## 公开 SDK 核对

2026-11-25 调研时项目 BOM 为 6.1.9。当时逐项查看七个对应版本 AAR 的 classes.jar，未发现公开 SpaceMask、SeeThroughControllerComponent 或上述渲染控制入口；当时对照的 6.2.8 公开 ECS 与 Portal API 也未提供任意局部透视连续 alpha 的入口。当前 [BOM](../../../SpatialStudio/gradle/libs.versions.toml) 为 6.2.8，本轮复核见下。

| 入口 | 支持与不足 |
|---|---|
| [StageImmersionManager 6.1.9](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/platform/com.pico.spatial.ui.platform/-stage-immersion-manager/index.html)、[6.2.8](https://developer.picoxr.com/spatial-api/6.2.8/spatialui/platform/com.pico.spatial.ui.platform/-stage-immersion-manager/index.html) | 提供整个 Progressive Stage 沉浸度读值、范围与监听；不能传入三维多边形或羽化宽度。 |
| [PortalMaterial 6.1.9](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs.resource/-portal-material/index.html)、[6.2.8](https://developer.picoxr.com/spatial-api/6.2.8/spatialpack/core/com.pico.spatial.core.ecs.resource/-portal-material/index.html) | 都只有公开构造方法，没有 alpha 纹理或边缘平滑参数。6.2.8 新增的 [PortalPlane](https://developer.picoxr.com/spatial-api/6.2.8/spatialpack/core/com.pico.spatial.core.ecs.portal/index.html) 调整裁剪/穿越平面而非羽化。 |
| [PICOKeyboardTrackingManager 6.1.9](https://developer.picoxr.com/spatial-api/6.1.9/sensepack/sense/com.pico.spatial.sense.keyboard/-p-i-c-o-keyboard-tracking-manager/index.html)、[6.2.8](https://developer.picoxr.com/spatial-api/6.2.8/sensepack/sense/com.pico.spatial.sense.keyboard/-p-i-c-o-keyboard-tracking-manager/index.html) | 可跟踪键盘 anchor、接收更新；不提供创建任意区域的键盘透视渲染器。 |
| [PICO Unity OpenXR projected passthrough](https://developer.picoxr.com/document/unity-openxr/passthrough/) | 可指定投影透视网格和透视层整体不透明度；属于 Unity/OpenXR 会话，不能直接移植到当前 Kotlin Spatial SDK Stage，文档也没说明提供任意轮廓连续 feather。 |
| [ShaderGraphMaterial 6.1.9](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs.resource/-shader-graph-material/index.html) | 公开普通材质混合与纹理/矩阵/向量等参数，可研究由着色器计算连续遮罩，再由底层原生 VST 合成；不等同于为 PortalMaterial 添加 alpha。对单一全景图材质较合适，需另行验证复杂 3D 场景原材质、深度与两个眼睛是否正确。 |
| [SceneCaptureComponent 6.2.8](https://developer.picoxr.com/spatial-api/6.2.8/spatialpack/core/com.pico.spatial.core.ecs/-scene-capture-component/index.html) 及 [CameraPoseMode](https://developer.picoxr.com/spatial-api/6.2.8/spatialpack/core/com.pico.spatial.core.ecs/-scene-capture-camera-pose-mode/index.html) | 新版可将指定实体渲染到 GPU 颜色/深度纹理，支持左右眼跟随模式，可能用于环境层独立合成；当前 6.1.9 未提供，不是原生遮罩直接调用，也没验证双眼同步、深度合成及额外渲染成本。考虑已发生性能问题，不默认采用。 |

### 6.2.8：编译材质图能否替代原生遮罩

2026-12-06，按项目锁定的 6.2.8 核对官方 [PortalMaterial](https://developer.picoxr.com/spatial-api/6.2.8/spatialpack/core/com.pico.spatial.core.ecs.resource/-portal-material/index.html)、[PortalComponent](https://developer.picoxr.com/spatial-api/6.2.8/spatialpack/core/com.pico.spatial.core.ecs/-portal-component/index.html) 和 [ShaderGraphMaterial](https://developer.picoxr.com/spatial-api/6.2.8/spatialpack/core/com.pico.spatial.core.ecs.resource/-shader-graph-material/index.html)。Portal 要求同实体上的网格使用专用材质，组件选择目标世界及 PASSTHROUGH 背景；公开 API 不接收局部透视的连续 Alpha 纹理或边缘宽度。Editor 可以编译普通材质图，运行时可调整图的参数与混合；它并未因此获得原生透视合成器的局部遮罩输入。普通材质的透明度、照片外缘羽化、开口的放大/收合，都不是任意世界轮廓的原生羽化。

此前真机反馈分别是微几何导致卡顿、Portal 顶点 Alpha 未见羽化、主 Stage 照片的旧逐眼视频遮罩出现黑孔并遮挡普通窗口。没有这些路径的 GPU 帧耗对照，也没有证据表明缺一个编译好的 Shader。维持现有硬边 Portal，不为修复收笔后未建窗而运行 Editor 或引入替代材质；先分清那次笔迹是否进入测距、创建及呈现。[收笔反馈](../../evidence/environment/portals.md#手绘透视窗收笔后没有新窗口)

## 失败原因及建议

当前试验代码 `EnvironmentFeatherMask` 以约 18000 个候选单元的预算生成微几何，`PassthroughBackdrop.updateOpenings` 将其位置和索引合并进原 Portal 壳体；拖动、缩放或符合原眼位更新条件时会重建/重新提交遮罩。因此 CPU 几何计算、对象分配、网格传输和 GPU 微三角形开销都可能显著增长；用户已确认实际卡顿，但未做性能跟踪，不能声称测得各部分占比。该近似不属于 PICO 的原生羽化路线，应停止继续增加几何密度。

建议优先退役此次几何覆盖率实验，保留已确认正确的双世界模型和普通硬开口，不恢复用户不需要的网格围栏。首选向公开 SDK 确认能否开放 SpaceMask 或任意形状的原生逐像素遮罩；在没有公开入口的情况下，先用应用自有单张全景材质验证 GPU 连续 SDF alpha 及原生 VST 混合，再讨论全部可导入 3D 环境的通用实现。理想方案只更新少量轮廓数据/参数，不重新生成密集微三角形、不读取原始 VST 图像、不伪造黑色边缘，不影响独立虚拟物体。若无法保持原双眼/模型语义和帧率，不将原型用于产品。

本轮尝试 REA Android 类检查，但本机未配置其 JADX provider（capability_unavailable），已改用只读 DEX 方法元数据、ELF 符号和嵌入材质参数检查；没有将未完成的反编译当作证据。官方中文 llms 文档此前不可达；本轮使用可访问的同版官方 API 页面。本轮仅分析、无产品代码修改。


## 2026-11-25 实施边界

用户要求实施后，移除了微几何实验，不恢复装饰网格。已核对 6.1.9 [MeshResource](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs.resource/-mesh-resource/index.html)、[ShaderGraphMaterial](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs.resource/-shader-graph-material/index.html) 和[官方 AssetBundle 说明](https://developer-cn.picoxr.com/document/spatial-sdk/asset-bundle/)：公开 SDK 可加载 Editor 打包的图、修改已声明参数，缺少运行时自定义图编译入口。pico-cli 0.6.1 的 editor doctor 返回 EDITOR_PLATFORM（Linux 不支持，只支持 Windows/macOS）和 EDITOR_INSTALLATION（未安装），本轮没有既有可加载的 SDF 材质。普通键盘追踪公开接口不替代任意轮廓原生遮罩，也未获取 SpaceMask 的公开入口；不以 SDK 内部符号或单眼 HMD 位姿冒充公开逐眼遮罩。

真实 GPU 方案的待验合同：源环境专属材质保留真实位置与原色，片元按当前渲染眼位向真实平面求交，凸多边形内距离经 smoothstep 转换为 alpha，多个开口取最低的虚拟覆盖率；避免纹理分辨率随窗口改变以及逐帧重建高密度网格。在现有部分照片环境中优先验证其透明边缘保留、原生 VST 合成、两眼视差、深度和实际帧率；不改变独立模型及窗口材质。对于官方 3D Bundle，要证明原有 PBR/ShaderGraph/粒子及光照能完整保持，不能未经验证替换为统一 Unlit。支持工具环境或 SDK 原生接口未闭合前，产品仅保留无装饰硬边开口。

## 半沉浸度材质解码与照片环境

2026-11-25 用户反馈照片上下颠倒且视野太小，要求参考系统沉浸度50%的形状和软边。本轮继续只读分析同一 `libspatial.engine.so`，不调用任何系统内部渲染接口。`ImmersiveProcesserEngine` 材质包 `0x9ef1c4` 内存在四个有明确长度的 SMOL-V 压缩着色模块（相对偏移 `0x55f2`、`0x6190`、`0x6d2e`、`0x7ac0`），其 payload 标记为 `SMOLV`；使用公开 [smol-v](https://github.com/aras-p/smol-v/tree/6303e979b59153ee7007fd14e06d3fed8687b64c) 解码得到 SPIR-V，再使用 SPIRV-Cross Vulkan 语义反编译检查。两种 fragment variant 均含等价逐像素掩码公式，另两个 variant 为顶点着色器；`ImmersiveScissorCompute` 同样成功解码两种 compute variant，可见对左右眼 mask 非零像素求最小/最大坐标。所有临时二进制、反编译文本和工具仅留 Git 忽略的 tmp，未把固件代码作为产品输入或提交。

| 观察项 | 从解码材质确认的机制 |
|---|---|
| 几何输入 | 使用局部空间方向及变换后的世界位置，逐眼取视图矩阵中的眼位；不是固定二维矩形遮罩。 |
| 渐变宽度 | 使用眼到表面距离、BoxScale 与系数0.3计算过渡参数；具体真机有效宽度还依赖运行时形状和缩放。 |
| 50% 沉浸度 | 沉浸参数0.5时，上部限制表达式已过渡至全开；向下的角度阈值达到π/4附近，水平/前向角度阈值由较收拢的0.35π（63°）向上部0.5π（90°）逐渐扩展，并另外叠加边界过渡宽度。实际覆盖不是简单半径或四边等宽扩展，角度阈值也不等于最终像素的边界。 |
| 透明度 | 多个方向掩码通过三次平滑曲线组合，乘入 AnimationAlpha，最后执行夹取及约1/2.2次幂的输出变换并把极低值归零。左右眼各自计算；由后续 GPU scissor compute 根据非零遮罩得到覆盖矩形，说明真正变化的是逐像素遮罩而非增加微三角形。 |

现有公开 SDK 6.1.9 没有将内建沉浸度遮罩局部应用到任意用户照片的入口（之前已核对同版StageImmersionManager与PortalMaterial），本轮不调用私有ABI，也不将整个Stage沉浸度改为50%。照片采用独立公开实体/材质实现：中心长边100°（此前75°），保持颜色/深度行对齐；外围曲面在中央矩形边界同位连接，上部与两侧较开阔、下部收拢，初始外边界角度选择左右84°、上87°、下63°，按扩展进度渐增模糊并平滑将Alpha由1减至0。角度为根据原生方向性特征选择的产品初始值，不是固件50%最终轮廓的精确测量；实际原生BoxScale、几何范围、用户姿态与照片本身不同。中心清晰区不应用Alpha衰减；不重跑DA3、不生成180°鱼眼，不增加动态网格开销。这是参考原生视觉机制的独立近似，真机观感和与系统半沉浸边界的接近程度待用户手测。

2026-11-26：照片背景接入正式透视区域 Alpha 遮罩。当前实现沿既有照片纹理的连续透明通道，使用框选视点与凸轮廓实际方向锥体计算曲面上的覆盖率，清晰内核与完整外部照片之间为连续五次平滑过渡；多个区域取最小虚拟覆盖率。只在创建、删除及恢复时后台生成显示纹理，删除期间以局部差值纹理的透明度插值恢复照片，结束释放旧资源；不随头部移动重建，不复制复杂环境，不读取 VST 帧。该路线适用于本项目控制材质的照片背景，内置 3D Bundle 的任意形状连续透视仍缺公开 Portal Alpha 接口；不能将照片方案或原 Portal 收合动画宣称为全场景羽化。实际双眼与帧率待用户头显验证。

2026-11-27：现有照片遮罩的空间测距虽已执行，原共享纹理的方向锥由开口中心眼位生成，平面随距离等比缩放时角度不变，导致测距不改变开口视差。核对 SDK 6.1.9 [VideoMaterial](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs.resource/-video-material/index.html)、[VideoDimensionMode](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs.video/-video-dimension-mode/index.html) 与 [VideoComponent](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-video-component/index.html)，项目本机同版 AAR 确有 MULTIPLE_VIEW 下独立左右 TextureResource 的实验性公开 setTexture 接口、透明混合与 Stereo 显示模式。原空间网格采样测距及失败回退保持，创建完成时冻结头部中心和基线，使用约64mm瞳距（公开 HMD API 不给独立渲染眼位；不调用视线权限代替瞳距），按每眼到同一三维轮廓的锥体计算覆盖率；两眼颜色纹理的采样位置相同，只有 Alpha 不同。普通无开口照片保持原 Unlit，有开口才切换到 VideoComponent，删除保留双眼差值过渡。没有使用私有接口、重投影真实相机画面或逐帧重建遮罩。静态贴图跨眼选择、Alpha 混合、实际瞳距误差、双纹理 GPU 开销和真实观感均待真机确认。

2026-11-26：用户反馈固定创建视点的双眼纹理随头移动出现漂移，要求实时 GPU 投影。原世界轮廓和自动距离不变；改用 SDK 6.1.9 [SurfaceRenderTexture](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs.resource/-surface-render-texture/index.html) 和 [VideoDimensionMode SIDE_BY_SIDE](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs.video/-video-dimension-mode/index.html)，结合既有 Android HardwareRenderer 与 RuntimeShader 的公开 GPU Surface 生产路径。将照片原网格固定分块，GPU 采样预加载原始显示像素和半浮点曲面位置图；按照实时 HMD 近似64mm双眼位置更新各凸边方向锥，受影响分块在GPU直接计算羽化Alpha并输出并排双眼。未受影响分块保留原纹理，各块每眼原色分辨率不降，撤销原6K双纹理CPU烘焙路径。此为应用侧GPU重投影而非引擎原生逐眼相机着色器，头部采样、GPU合成和PICO呈现之间可能有延迟，实际双眼选取、AGSL运行、透明合成、帧率与使用者体验待目标头显手测。

2026-11-26 用户实机反馈：内置 3D 环境开口可见但无羽化，头动连续调整，生成照片实时 GPU Surface 路径显示异常。内置环境实际上仍沿二值 Portal 壳体，非照片 GPU 材质路径；该现象不构成内置连续羽化证据。按用户新选择撤回照片动态分块实验，恢复先前用户确认观感良好的 MULTIPLE_VIEW 静态独立双眼纹理、CPU 曲面采样缓存及局部删除渐变。两环境的投影视点采用25cm平移门槛与300ms停稳条件（3cm稳定范围），只离散重投影；世界轮廓与测距不变，照片旧纹理保留到新纹理提交。这是有意接受小位移内的剩余误差以换取视觉稳定，不是原生逐眼实时固定遮罩。头显复验待用户完成。

2026-11-26：用户明确取消进一步头动校准，且实机反馈内置环境在固定后仍近大远小。代码中的单窗近处边沿与多窗边沿顶点原来仍位于实测深度；头动自然改变其视角，不需要应用重新计算即可发生。改用固定远壳体（Stage原点轴向约18.36m，位于32m VST 球内）上的各开口创建视点投影，并保持原生 Portal 二值接口。已联网核对[官方中文传送门说明](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_渲染_传送门.md)及[6.1.9 PortalMaterial](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs.resource/-portal-material/index.html)；不调用新增或私有 SDK。30cm轴向头动对正向开口的投影比例理论变化约1.7%，不是头显测量；此方式无法保证原近处测距对应的双眼边缘视差，照片独立逐眼投影不改。真机观感待用户确认。

2026-11-26：用户授权尝试公开 MeshModel.colors 顶点 RGBA。在已固定的远壳体上保留完整几何缺口，在外侧约2°（小开口按比例收窄）的边带分配从0到1的虚拟覆盖率，多个开口取最低 Alpha；收合时边带一同收窄。原生 PortalMaterial 没有公开 Alpha 参数，不能据网格支持顶点颜色推断其实际接受透明度；本轮仅静态、编译及安装，头显渲染表现待用户手测。没有引入高密度几何、其他 Portal 渲染通道或头动刷新。

2026-11-26：用户实机明确反馈顶点 Alpha 试验未产生任何羽化效果且开口位置不协调，要求撤回该试验并停止默认环境羽化。恢复原固定远壳体的几何裁剪及无颜色属性网格；照片双眼羽化不变。此反馈证明本次应用路径未取得期望效果，不泛化为所有 Portal 实现的内部机制结论。

2026-11-26：用户实机反馈固定远壳体下内置环境开口双眼距离明显不协调，而自定义全景双眼协调。静态核对，PhotoRegionMask 使用创建时左右眼分别对实测平面轮廓投影；EnvironmentCutoutUnion 仅以创建中心眼将轮廓投到轴向约18.36m的固定壳体，真实边缘深度不再是原测距平面，中心眼射线方向不变但测距不产生对应双眼视差。再次核对 SDK 6.1.9 [ModelComponent](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-model-component/index.html)、[PortalComponent](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-portal-component/index.html) 与 [VideoMaterial](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs.resource/-video-material/index.html)：公开 Portal 网格未提供逐眼遮罩，照片的双纹理接口不适用于 Portal。若恢复近处实测边沿，普通头部平移会再次造成真实近大远小；与用户此前明确要求的固定远壳体体验冲突。保留现状，待确认取舍，不恢复头动重算、不将上述静态推断写成真机深度测量。

2026-11-26：用户已明确要求按正确实测几何实施。当前内置 Portal 保留固定远壳及每个开口自己的创建中心眼，裁剪轮廓边界点回投其测距平面，外围肩部按创建基线和轮廓角度留距，原模型双世界合成不变。采用原生双眼几何渲染而非应用另设左右眼遮罩；真实轮廓位置、尺寸不随头动更新，但自然近大远小仍存在。不变更照片逐眼路径，不恢复内置羽化。Debug仅安装，实际舒适性待用户确认。

2026-11-26：用户实测确认恢复后的内置开口位置正确，但移动头部仍观察到额外遮挡。静态分析窄肩退距及远处扇形连接面可能阻挡经过真实边缘的离轴射线，改为通过每条实测边界的外张侧平面，按冻结双眼和静态20cm横纵、至多10cm轴向平移包络计算斜率，裁剪真实侧面与远壳的开口体积并集，并合并共享顶点。无实时头动输入或额外渲染通道；自然透视及包络外仍可能遮挡，扩大几何近处影响范围须复验独立模型。静态、编译、仅安装通过，实际表现待手测。

2026-11-26：用户新主Stage直接照片路径实测报告，原逐眼视频遮罩黑孔且普通窗口消失。静态确认常态全幅VST球禁用导致透明开口在最大沉浸度露黑；开口启用时由原Model切换VideoComponent，窗口遮挡与此切换相关，未证明具体引擎排序缺陷。旧Portal内部逐眼羽化经验不外推至新直接Stage。按用户允许采用固定硬边，移除该专用RGBA双纹理/删除差值路线，保留直接照片Model、外缘连续Alpha及原生系统沉浸度，新增仅实测轮廓局部PASSTHROUGH Portal及对应真实世界模型视觉副本，与照片同背景排序组；固定几何无头动重算。已核对SDK6.1.9 [VideoComponent](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-video-component/index.html)、[PortalComponent](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-portal-component/index.html)。静态和编译交付不证明实际局部合成，待用户测试。

## 6.2.8 在虚拟颜色层做连续擦除

Editor 6.2 的 `matc` 已将项目自有材质编译为 Android Vulkan 的 SMOL-V/SPIR-V 程序，颜色和 Alpha 的混合因子均为 `ZERO, ONE_MINUS_SRC_ALPHA`，不是普通透明材质的源覆盖。用同一输入分别指定 Vulkan、OpenGL 和两者时，产出的程序与变体区逐字节一致，不能据此宣称另有已验证的 GLES 后端。输入来自开口同一世界平面上两圈顶点的 UV，`smoothstep` 得到擦除权重；源颜色不会画到虚拟环境上。通过公开的 [AssetBundle.loadMaterial](https://developer.picoxr.com/spatial-api/6.2.8/spatialpack/core/com.pico.spatial.core.ecs.resource/-asset-bundle/load-material.html) 装入。该途径不要求原生 Portal 提供逐像素可写 Alpha，也不要求能读相机或主视图颜色。

擦除后由系统透视合成真实画面。公开的 [PortalComponent](https://developer.picoxr.com/spatial-api/6.2.8/spatialpack/core/com.pico.spatial.core.ecs/-portal-component/index.html) 并未承诺每个中间目标如何保留透明度；二进制混合状态能证明虚拟像素的计算方式，不能证明最终头显插值正确，更不能证明帧耗。需要在最高沉浸度、两类环境和独立前景下分别验收带内、带外和静止/移头的画面。

## 小组件在窗前和窗后的区别

6.2.8 的 [ModelComponent](https://developer.picoxr.com/spatial-api/6.2.8/spatialpack/core/com.pico.spatial.core.ecs/-model-component/index.html) 可分别绑定模型材质槽，但没有只裁某个实体子树的片元开关。给开口写主 Stage 深度会连带影响其他深度测试对象，不适合限定对象的裁剪。[ShaderGraphMaterial 的官方用法](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_渲染_shadergraphmaterial.md)支持从同一模板加载独立实例和设置已声明的纹理、向量参数；不是给任意内置材质动态追加代码。

四类小组件及内置空间物体的材质测试观察眼到当前表面的线段。首窗用三个向量描述平面和局部 UV；只有交点位于眼与表面之间且落进边界框时才读取覆盖图。多个窗取最大覆盖，不相乘。主 Stage 和两个既有目标世界共享数据，实测轮廓与环境羽化带同源；不采集相机、不读回画面。边带对不透明和发光部件使用一致的空间覆盖，而非仅调低可能被不透明材质忽略的 Alpha。实际双眼边缘、发光残留、额外 GPU 时间及固件是否提前写深度均须头显取证。

