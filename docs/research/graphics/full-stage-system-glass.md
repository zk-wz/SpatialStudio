# Full首页系统玻璃与Vibrant着色调查

[图形、羽化与性能](README.md)

> 更新：2026-11-05；关联P6-039。用户确认轻透材质方向正确，要求增强并统一为可复用组件样式；当前Full面板采用约10%透色、三段冷灰渐变及固定细颗粒，不继续实施完整系统玻璃/Vibrant生产链。Debug构建、模块、着色器静态编译及定向样式检查通过，保留数据仅安装；未启动或动态测试，增强版观感待用户确认，见[统一样式交付](../../evidence/scene/visibility.md#full统一面板样式增强静态交付)。

## 当前轻量材质

窗口模块的WorkspacePanelStyle.kt统一提供上部#E6D9E0E6、中部#E6CAD2DA、下部#E6BFC9D2，背景不透明度230/255，约9.8%透色。以45%高度为中间节点作平滑插值，增强上部柔和光泽及下部冷灰层次；固定局部像素颗粒的峰峰幅度为1.5/255，不输入时间，不单独刷新。此为磨砂观感近似，不采样或模糊背后场景，也不复刻动态Vibrant。用户已接受简单路线，下面系统算法和成本调查不作为继续实现整套机制的任务。

覆盖Full管理主面板及全部栏目、分类/设置侧栏、详情返回浮窗、导航底板、确认对话框、默认空间Popup、Toast/默认材质Snackbar、常驻恢复/环境面板及展开标题条。明确关闭材质或指定业务底色的浮层仍尊重原配置，文件管理/翻译/播放器等正文配色不改；Shared分支保留原生材质作为对照，Linux应用正文不接入此配色。

公开入口为Modifier.workspacePanelBackground(shape)及rememberWorkspacePanelBrush()；前者供普通组件，后者供导航等自绘Canvas，两者使用同一程序。每个调用点独立remember程序和尺寸缓存，创建后仅在尺寸变化时更新resolution；颜色通过layout(color)和setColorUniform传入，最终输出预乘alpha，依据为Android16官方RuntimeShader源码。只替换原背景绘制，不新增Surface、背景图、Vibrancy图、离屏pass、计时器或环境渲染；原文字、控件及整组alpha/局部羽化不额外乘透明度。程序只有渐变和固定算术颗粒，没有纹理采样、循环或三角函数；没有真机计时，不报告具体耗时或帧率收益。用法及组件映射统一在[空间面板样式](../../guides/SPATIAL-PANEL-STYLE.md)。

## 问题、成功证据与停止线

用户报告Shared首页与Full首页颜色明显不同，Full更亮、更白。当前目标是在保留纯Stage、自管排序、既有局部羽化、单PRoot/Smithay及GPU主路径的前提下，以简单轻透材质改善内置面板观感；头显对照可读性、透色和圆角才是本次视觉验收，不要求系统玻璃逐像素等价。静态数学、编译和安装不能代替该验收；以下机制调查仅说明等价实现的输入与成本边界。

调查分为制品身份、背景生产、玻璃混色、Vibrant标记、颜色空间和可达接口。若已核查公开接口不能提供必要输入，且替代路线会撤销已确认的排序/羽化约定，则保持实现开放，记录具体缺口；不以固定调色、背景假图或原样恢复故障路径交付为一致效果。

## 输入身份与工具

从用户指定OTA目录的system_ext.img只读提取/apex/com.pico.spatial.runtime_service.apex并流式计算摘要，与项目已有缓存逐字节身份核对；再核对APEX中的apex_payload.img及其中/lib64/libspatial.engine.so。没有把项目外镜像、APK、库、原始shader或反编译全文复制进Git。

| 制品 | 字节数或SHA-256 |
|---|---|
| SpatialRuntime APEX | 531959808字节；aded7bbd2bf1d80bc64be2911b884dd5da9d0e0ef2e8e543490cf2e472a36a18 |
| apex_payload.img | 974e9bfab100d489ff4be5c5279f8f5f660a9c7f7e25e78a0529373d48275e01 |
| libspatial.engine.so | 58633816字节；88727ce2028ff5df9ec892bc3a90c8ddc18b41445cc6cfd1bfed7615a0fe881f |

使用reverse-engineer-anything及REA 6.8.0；native导出表证据为ev_5b48ddcbfd8e125af1d21432605549493c0d3623d20207f69066a059d7d4eaa2，9049项定义导出。该证据只证明符号表，不证明应用可调用这些引擎内部对象。嵌入材质以已有SMOL-V静态解码工具转换为SPIR-V，并检查声明、控制流、常数及专门化变体；没有执行固件或shader。临时输入、反汇编及证据保存在被忽略的tmp/fullstage-glass，后续结论使用下列地址、摘要与独立数学说明。

REA Ghidra12.1.3对整个引擎的默认自动分析在330000ms启动期限内未完成，错误引用ev_091f47584e2c840729dbda6e05e38530ed21275841e39258a834b4b54bf4134e；未把失败搜索解释为不存在函数。按恢复指引提高后续启动预算后，改用原始文件偏移0x30e591c、VA0x30e991c、9048字节的GroundGlassSystem.prepare函数切片，SHA-256为ce5d6056e6681b39898e71e01224426663b6b5a683052df0c45ca99a68aef7d8。切片反编译证据ev_169cbcb85979bf05764698eb6ea7a4255b7d8a47c2addbddc2926d99d8d3ee8a包含外部代码缺失、坏指令和控制流警告，不能用于宣称完整背景生产链或重投影调度已经恢复；其可用范围仅为保留身份的局部参考。原始ELF的导出、Capstone指令与SPIR-V静态结果分别保留证据范围，已关闭native会话。

## 已确认的着色输入与数学

UIDefault材质位于引擎VA0xa57281、415550字节；GroundGlassBlur位于0x941ce4、23935字节，GlassDownsample位于0x93cbc1，GroundGlassReprojection位于0x947a63。材质声明与SPIR-V的关键字对应为COLORSPACE_LINEAR=63、VIBRANT_EFFECT=64、GLASS_EFFECT=65和SILK_SCREEN_GLASS_EFFECT=66；变体默认常量不代表实际系统运行选择。

玻璃采样输入为groundGlassMap的二维数组纹理：fragment世界坐标经过groundGlassClipFromWorldMatrix投影，除以w、映射到纹理坐标、翻转Y，以groundGlassIndex选择数组层。它是背景颜色输入，不能由当前UI的RGBA纹理替代；双眼层选择及重投影实际调度仍需native生产链闭合。

Downsample为1～4范围内受uniform控制的N×N平均；Blur是半径8的17点可分离核，中心权重0.103153，单侧由近到远为0.099979、0.091032、0.077864、0.062565、0.047227、0.033489、0.022308、0.013960。Axis字段的bit24为0时沿Y采样并在加权前执行标准linear→sRGB，另一分支沿X直接加权；NaN采样排除并按有效权重归一，输出RGBA16F。native调用次序尚不能仅由shader分支命名替代。

UIDefault分别绑定surfaceLowQ、surfaceLowVibrancy、surfaceHighQ、surfaceHighVibrancy，绑定编号为32～35。Vibrant需要独立标记纹理；标记中性值为0.5，不能从已经按普通二维色值回退的RGBA内容恢复。以下为启用VIBRANT_EFFECT和GLASS_EFFECT变体的静态表达，不是设备运行捕获：

1. 背景G先按AlphaBlend的RGB及alpha插值，再按ColorDodge的RGB及alpha混合；ColorDodge为clamp(G/max(1-C,0.00001),0,1)。
2. 从Vibrancy纹理取m，默认取R，vibrantUseAlpha为真时取A；d=2×(m−0.5)。
3. 对预乘前景F及其alpha=a，结果RGB为clamp(F.rgb+min(d,0)×(1−a)×a+(G+d)×(1−a),0,1)，alpha置1，随后按glassDisableRegion作局部覆盖处理。
4. enableSRGBToLinear为真时执行标准sRGB→linear。此字段的材质默认值为真，实际运行覆盖仍需核实。

UIDefault材质schema的AlphaBlend初值为(0.651,0.651,0.651,0.6)，ColorDodge初值全零，glassAlpha初值1。这些初值不能直接写成WindowContainer的Material.Regular运行参数。

进一步对APEX的libspatial-runtime.so作RTTI、重定位和Capstone有界核查，定位GlassEffectControllerSystem的OnUpdate于VA0xfc3518，其两个回调分别处理SRWindowContainerProxy与SystemUIProxy；GlassEffectComponent的默认构造路径0xd33858→0xd498e4产生36字节，前32字节零、末尾float1，字段语义尚未闭合。WindowContainer回调读取proxy+0x125布尔及+0x10c状态位，赋值来源未闭合，不能将其命名为Full/Shared开关。SystemUI的Regular枚举调用ISpaceWindowAttributes.getMaterialBackgroundRegular()，没有提供实际颜色参数。以上没有闭合Regular→两组玻璃RGBA的运行赋值。

引擎另有VA0x22fac0c附近的通用applyGlassEffect明文片段，包含抖动与三次多项式近似gamma；它与真正UIDefault上述变体不同，不能直接套用到首页，也不能在Android已经为sRGB的输入上重复编码。

## 当前项目的实际差异

SDK BOM在SpatialStudio/gradle/libs.versions.toml固定6.1.9，SpatialUI图形层为1.2.5。Shared的Main.kt通过DefaultWindowContainer显示ManagementPage，依赖系统窗口玻璃；Full的ImmersiveWorkspace.kt为同一业务页铺WorkspacePanelMaterial轻透渐变。ModelUiRendering在Full使用defaultColorScheme，WorkspaceControls把纯Vibrant回退为二维颜色或去除已编码的sRGB标记。

Full的可见链路是ModelHostedSurface记录GraphicsLayer，ModelHostRaster在硬件Canvas合成局部DstOut与整体alpha，经过独立HardwareRenderer、SurfaceRenderTexture、VideoMaterial显示。原Attachment代理停用以保留当前深度排序和羽化行为。此链路只有普通颜色内容，没有上述背景图和独立Vibrancy图；这解释了明确的实现差异，但尚未证明它涵盖设备上所有亮度差异，也不能据此排除额外色域或gamma问题。

## 已核查接口与实施缺口

项目根及Android工程未发现.pico-env.json，本轮未调用全局知识图谱替代项目版本。检查6.1.9的core、foundation、tracking、sense及UI platform/design/foundation类库存，并对具体API、SpatialBackgroundMaterialModifierNode和RenderNodeExtKt核对字节码。后两者的制品类字节SHA-256分别为b658322c1840da2951e2687bfb7c46af9b7dabbffe1bf388ae2366f8e8153198和220c57b8eb77c56554b0907e1971ff065a42dc99beccec38b19a3fe90dc47a54。

backgroundMaterial的普通二维measure只摆放内容；三维measure设置SpatialGraphicsLayerScope的背景材质，随后委托系统SpaceRenderNode.setBackgroundMaterialType。这是空间节点元数据，不能认定普通HardwareRenderer会将后续系统玻璃效果记录进RGBA。

已核查公开Scene、AppScene及SpatialViewContent没有场景渲染到纹理或合成背景捕获入口；SurfaceRenderTexture只接收Android生产的Surface内容。VideoMaterial允许绑定Surface纹理、控制深度及附加ShaderGraphMaterial，但未给出获取groundGlassMap、Vibrancy输入或其投影矩阵的公开入口。已查类库存没有公开GlassEffectComponent/GroundGlass/CameraComponent/RenderTarget。以上是特定版本与范围内的接口缺口，不是整个固件永久不可实现的证明。

恢复原生Attachment直接显示可能重新进入系统材质路径，但会触及已经记录的RenderGroup深度覆盖和羽化故障，尚非满足当前约定的可交付方案。给现有离屏内容加backgroundMaterial、将底色改暗、模糊UI自身或对整幅UI套滤镜，都不提供必要背景与标记输入。

## 官方资料与证据边界

2026-11-05已通过HTTPS实际读取[中文llms索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)、[毛玻璃](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_内容布局与呈现_为-2d-内容添加空间效果_毛玻璃.md)、[Vibrant Style](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_内容布局与呈现_vibrant-style.md)和[ShaderGraphMaterial](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_渲染_shadergraphmaterial.md)。网页工具无法读取时使用Python urllib有界回退，原始正文仅留tmp。在线语料声明OS6.1，不能代替目标OS6.2.0真机行为；ShaderGraph公开参数也不能证明可取得系统背景图。

## 自行生产输入的可行性边界

用户进一步询问能否不读取SDK纹理，而根据Full实际内容自行计算。需要明确：没有SDK读取接口不等于算法只能由SDK实现；上一节的接口缺口只否定直接读取或自动继承，不否定自建GPU生产链。以下为实施分析，未取得运行证据。

Vibrancy是UI绘制语义的栅格结果，源UI知道控件的Vibrant等级、继承、纯Vibrant/普通颜色、透明度、几何与裁剪。SDK颜色编码及VibrantNode的继承路径已显示这些信息在绘制前存在；可以在回退和RGBA合并前保留语义，同步生成颜色图与标记图，不需要从系统读取既有标记。当前workspaceComponentColors/WorkspaceControls仅生成二维可读颜色，尚无第二输出；还需恢复等级编码到mask值、覆盖率、文字抗锯齿、重叠混合与裁剪规则。把最终UI转灰度或直接拿alpha当标记不能代替这些规则。

背景图可以由掌握场景的自有渲染器生产：以目标观察视图渲染面板后方的环境与应参与的窗口，排除当前面板及不应进入该背景的前方物体，再做对应降采样、模糊和颜色转换。当前已有自有窗口的内容、变换和排序信息，虚拟环境Bundle文件也在本地；但环境目前经AssetBundle/Entity交由系统引擎渲染，没有自有离屏场景颜色输出。拥有资源文件不等于拥有同一视图下的实际着色像素，自行渲染还需材质、纹理、光照、透明层、投影及资源格式支持；双眼、分层和动态时序仍需匹配。

透视背景及系统独占内容不由自有UI或虚拟场景数据决定。同一套虚拟内容可以对应不同真实房间的背景，因此不能只从“准备展示的内容”推导实际透视像素。当前没有取得与系统最终视图一致的合法透视输入；普通相机原始图也不能直接认定等于经过标定、双眼校正及重投影的显示图。自建GPU算法不自动解决这个输入缺口。

继续静态检查引擎render函数VA0x30f4168，实际调用点0x30f4474进入renderColorPass，0x30f4490进入降采样，0x30f4510/0x30f44b8等分支调用纵横模糊，0x30f472c进入重投影；这些为Capstone指令与原ELF导出交叉核对。renderColorPass在0x30ec2f8创建颜色、深度及辅助图，并构造不同Stage不透明/透明片段的framegraph pass，不能简化为对最终包含自身的整幅画面模糊。具体片段筛选、视图层语义与VST输入绑定尚未完全闭合，不能据pass名称宣称最终内容集合已恢复。

因此，自有UI标记和完全受控虚拟场景背景在原理上可以自行生产；当前项目尚未具备这套完整生产链，Mixed/渐进透视还存在独立的外部图像输入缺口。后续应把自建生产链作为实施路线核实，而非仅以SDK没有getter判断不可行。完整效果仍需必要输入及排序/羽化共存成立，不能把局部可行性写成已具备系统等价成像条件。

## 仅虚拟环境的实现成本评估

完整系统等价方案的评估结论：即使排除透视，场景背景生产、UI标记及GPU输入接入仍属于较大改造，最后的混色公式不是主要难点。用户已据此接受本文开头的轻量近似，不继续实现这套等价生产链；以下成本仅用于说明该技术判断。

versions/spatial-environments.json定义的八个场景，按模型组件数和发布Bundle大小统计如下。组件数不是draw call或三角形数，压缩文件大小也不是实际GPU常驻量，不能据此计算运行帧率。

| 场景 | 模型组件 | Bundle大小MiB |
|---|---:|---:|
| 艺术馆 | 15 | 263.4 |
| 海滨别院 | 69 | 173.7 |
| 黑独山 | 14 | 83.2 |
| 马达加斯加岛 | 89 | 161.6 |
| 极简黑 | 3 | 35.8 |
| 塞舌尔 | 347 | 318.7 |
| 夏塔古道 | 170 | 342.4 |
| 阳朔 | 50 | 113.0 |

现有EnvironmentPreparation只通过AssetBundle/Entity加载环境，并管理层级、材质和光照的生命周期；没有可复用的自有离屏环境渲染器。既有黑独山Bundle清单含14个mesh、10个texture及8个shader/materialinstance资源，海滨别院含69个mesh及37个shader/materialinstance资源；这些来自已有解包清单，仅用来界定资源种类与规模，不等于本轮新取得真机运行证据。场景包含引擎材质和光照，不能统一当作单张天空全景。若另建渲染器，需要支持真实网格、纹理、材质参数/着色、环境光、透明层和观察投影；固定位置预烘焙全景无法普遍保持移动时的视差和遮挡一致性。

Vibrancy侧需要在当前二维回退之前保留绘制语义，产出与颜色图同版本的第二张图。现有GraphicsLayer没有覆盖全部内部Paint操作的公开改写入口，尚缺内置控件文字、图标滤镜、clip、透明组、重叠混合及抗锯齿的等价规则。只给自有几个Box加灰度输出不足以覆盖首页真实控件。

最终GPU接入与P6-050共用准入：公开VideoMaterial.attachShaderGraphMaterial存在，但背景/mask纹理以纯GPU方式绑定到Graph、与视频输入共存及资源代际恢复尚未闭合。官方ShaderGraphMaterial页在本次经HTTPS有界回退读取，说明材质需由Editor Bundle提供及参数类型匹配；它没有承诺这些外部输入自动可用。若在应用侧先烘焙完整玻璃结果，再送现有Surface，可以保留排序与羽化结构，但背景随视角变化时仍增加整窗GPU合成和Surface交接，不能据此宣称低开销。

当前源码已含ModelHostRaster.Source缓存、presentEffects及可见叶OpacityController，不能用较早分离前的文档假定效果更新仍必然重新录制正文。可复用现有内容版本、真实commit、Surface生命周期和GPU遮罩资源管理；这些基础不等于已有场景颜色或Vibrancy生产链。

运行资源只作配置算术：若双眼各使用256×256或512×512的RGBA16F背景图，三张颜色目标加一张D32深度分别约3.5MiB或14MiB；每次完整17点纵横模糊分别约446万或1783万次逻辑采样。此处假定每眼一层，不含多深度层、环境资源、Vibrancy、最终合成及在途buffer；缓存会影响实际访存，采样次数不是实测GPU时间。1920×1080标记图若采用R8约1.98MiB，若采用RGBA8约7.91MiB，实际可用格式及生产方式仍需确认。低分辨率有助控制片元和模糊成本，却不自动消除资源适配、几何提交、材质与双眼一致性的工作。

因此可判断工程改造较大；尚无目标设备测量，不能断言运行成本一定高、低或给出毫秒/FPS承诺。较小成本路线的前提是能复用同一引擎已渲染的虚拟场景颜色及UI标记；该前提当前未成立。若必须另写Bundle兼容渲染和双输出UI记录器，应按较大渲染子系统变更评估，不作为首页配色小修直接实施。

## 实际交付与剩余工作

轻量材质已按本文开头接入产品，Debug assembleDebug、checkModuleBoundaries和定向样式检查通过，固定成品已保留数据--no-launch安装；未启动或动态测试，Android Release不在本轮范围。系统等价算法恢复不作为当前交付完成项，原有Gate及真机结论保持。

待用户手动对照管理页、侧栏/对话框和标题条的浅灰色、轻微透色、文字可读性及圆角；正常使用时核对现有遮挡羽化和切换恢复。没有新增背景采集或场景渲染验收，不把近似材质称为系统毛玻璃或动态混色的等价实现。

