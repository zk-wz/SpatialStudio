# 2D 图片转全景：BinoXR 与生成式扩景路线

[环境、透视与资源](README.md)

## 2026-11-25 源码核对

用户指定 [BinoXR](https://github.com/pengfei2028-arch/BinoXR)，只读稀疏克隆到 Git 忽略的 tmp/binoxr-reference，固定 commit `bbda6601ac86fd8ac27c3aa7f8c0312936830881`。本轮仅源码及公开模型元数据分析，未执行头显转换、未引入新依赖、未修改现有环境功能。

- [OnnxDepthEstimator.kt](https://github.com/pengfei2028-arch/BinoXR/blob/bbda6601ac86fd8ac27c3aa7f8c0312936830881/app/src/main/java/com/picoxr/stereoviewer/conversion/OnnxDepthEstimator.kt)：APK 内置 Depth Anything V2 Small FP16 ONNX，49,642,442 字节，复制到应用私有目录后通过 ORT Android 1.20.0 创建 session。显式配置4个intra-op线程、1个inter-op线程和全部图优化，无NNAPI/QNN/GPU provider 注册；按[ORT Java API](https://onnxruntime.ai/docs/api/java/ai/onnxruntime/OrtSession.SessionOptions.html)为默认本地CPU执行，实际性能尚未测量。输入为RGB归一化，长边518、尺寸取14的倍数；模型深度做1%～99%归一化、5×5边缘加权平滑，再双线性放大到源图。
- 对同一 commit 的 ONNX 文件使用 HTTP Range 读取末尾1000000字节并解析 GraphProto ValueInfo 字段，输入 `pixel_values` 为 FLOAT32 `[batch_size,3,height,width]`，输出 `predicted_depth` 为 FLOAT32 `[floor(1.0*batch_size),14*floor(height/14),14*floor(width/14)]`；宽高确为动态，并非固定518，未验证更高尺寸的推理耗时。FP16文件名不代表整个推理链FP16。
- [FisheyeConversionService.kt](https://github.com/pengfei2028-arch/BinoXR/blob/bbda6601ac86fd8ac27c3aa7f8c0312936830881/app/src/main/java/com/picoxr/stereoviewer/conversion/FisheyeConversionService.kt)：源图最长边2048，默认单眼2048，输出4096×2048左右拼接PNG。用户媒体经ContentResolver本地解码、深度推理、立体渲染、MediaStore保存，无图片网络上传。文件名缓存用算法版本PCV2和eyeSize；更改其他算法参数需区分新输出身份。
- [StereoFisheyeRenderer.kt](https://github.com/pengfei2028-arch/BinoXR/blob/bbda6601ac86fd8ac27c3aa7f8c0312936830881/app/src/main/java/com/picoxr/stereoviewer/conversion/StereoFisheyeRenderer.kt)：PCV2是当前源码的输出算法标识，未发现被引用的同名独立AI或上游项目。自行以深度中位数为收敛面、0.9°视差、横向2倍子采样进行左右眼深度重投影；遮挡空洞用邻域延拓及5×5高斯羽化0.5；源图按固定75°水平透视角投影进180°等距鱼眼。原图视域以外低至512×512代理图，边缘镜像/延展及逐级盒模糊（半径为代理鱼眼半径的0.02/0.06/0.18），随后双线性插值回单眼输出，并最多压暗25%。该部分没有扩景生成模型。
- [SelectedPanoramaTextureLoader.kt](https://github.com/pengfei2028-arch/BinoXR/blob/bbda6601ac86fd8ac27c3aa7f8c0312936830881/app/src/main/java/com/picoxr/stereoviewer/media/SelectedPanoramaTextureLoader.kt)：双目拼图显示最长边6144；输出8192×4096时若不调整显示路径，还会缩回6144×3072。默认4096不触发该限制。

## 清晰度与待验证建议

中心水平原图像素预算约为单眼鱼眼直径×75/180。16:9源图垂直视角约46.69°，2048单眼中央约853×531，3072约1280×797，4096约1707×1063；为投影计算推论，不是头显实测。外部模糊是主动生成的低频填充，而非PNG压缩或深度模型单独导致。高质量双目方案可优先比较单眼3072/4096及实际纹理上限、保留高分辨率RGB；深度长边518与672/756/896比较轮廓及耗时；谨慎降低空洞羽化，评估高质量重采样或合并两次色彩重采样，使用真实或可配置的相机FOV而非拉伸图像。超过2048源图高度必须处理16倍定点投影图Y方向0x7FFF饱和（X上限0xFFFF），提高子采样数需修正当前固定0.5混合的平均权重；单纯提高512代理分辨率不能恢复未知区域内容。提高输出与源图尺寸对现有多份IntArray/FloatArray/Bitmap显著增加峰值内存，尚未确定 PICO Space Pro 的可用档位。

## 技术路线区分

[Depth Anything V2](https://github.com/DepthAnything/Depth-Anything-V2) 是 NeurIPS 2024 单目深度模型，Small 24.8M、Apache-2.0，Base/Large/Giant权重CC-BY-NC-4.0；[Depth Anything 3](https://github.com/ByteDance-Seed/Depth-Anything-3) 是更新的几何预测系列，Small约80M且Apache-2.0，需独立办端侧部署测量。二者均不能从原图预测未知RGB景物。[iw3/nunif](https://github.com/nagadomi/nunif/blob/master/iw3/README.md) 是桌面深度驱动双目图像/视频转换参考，并非BinoXR中已证明的实现依赖。

如产品目标为真正的可环顾全景，参考[HY-Pano 2.0](https://github.com/Tencent-Hunyuan/HY-World-2.0/blob/main/DOCUMENTATION.md#panorama-generation-hy-pano-20)（透视输入生成360°ERP，可选HunyuanImage-3或Qwen-Image-Edit+LoRA）、[HunyuanWorld-1.0](https://github.com/Tencent-Hunyuan/HunyuanWorld-1.0)的图到全景、[PanoDiffusion](https://github.com/PanoDiffusion/PanoDiffusion)与[CamFreeDiff](https://openaccess.thecvf.com/content/CVPR2025/html/Yuan_CamFreeDiff_Camera-free_Image_to_Panorama_Generation_with_Diffusion_Model_CVPR_2025_paper.html)的全景扩景路线。需要重新核对模型许可、生成质量、GPU 和内存要求，以及在 PICO Space Pro 上的部署条件，不能将PC端扩散推理直接等同头显本地可用。软件可在独立GPU机器本地执行，并由SpatialStudio导入生成的全景；若采用网络服务须另行明确计算与上传方式。单张照片未观察区域只能推断/生成，无法恢复真实但不可见的场景。

建议区分轻量纯头显本地立体化与高质量生成式全景扩展；只有后者产生原视域之外的新内容。本轮不擅自接入远程服务或占用用户设备资源。

## 2026-11-25 局部立体环境与 DA3 端侧可行性

用户明确希望原始照片以清晰的立体环境呈现，仅在原图四周模糊扩展一小部分并羽化到实时透视，不把未知区域铺满180°。因此优先研究局部2.5D环境（非生成式全景），不需要扩散模型或远程计算。原图颜色与推理深度分别保留；深度模型负责视差和几何，不负责提高RGB分辨率。DA3论文[表4及单目深度章节](https://arxiv.org/html/2511.10647)总体评价显示几何预测改善，但各数据集并非全部领先，且不能据此宣称裁剪后的DA3 Small必定超过DA2 Small的所有细节。需要用同一批原图比较轮廓、遮挡空洞和双眼舒适性。

| 端侧候选 | 模型配置 | 公开性能证据 |
|---|---|---|
| [Qualcomm DA3](https://huggingface.co/qualcomm/Depth-Anything-V3) | DA3-Small单目裁剪版24.7M参数、94.3MB float、518×518 | 骁龙8 Elite Gen5手机NPU的ONNX推理27.378ms，模型卡内存范围2–446MB |
| [LiteRT DA3 Small](https://huggingface.co/litert-community/Depth-Anything-3-Small) | 55MB FP16，长边896、短边504，现成张量为竖向NCHW 1×3×896×504；横向或其他比例应重新按比例导出 | Galaxy S26 LiteRT CompiledModel 2.2.0：预编译NPU 137.7ms、GPU 242.7ms，加载分别283ms和1733ms；Pixel 8a XNNPACK四线程CPU约3.95s；树莓派5 CPU约4.20s、峰值445MB |
| [Arm DA3 Small](https://huggingface.co/Arm/depth-anything-v3-small-mix-precision) | 504×378单目核心，FP16计算，模型包100.4MB，LiteRT/ExecuTorch动态缩放 | Vivo X300单CPU线程中位157.8ms（不含模型初始化、文件解码），峰值进程RSS 772.1MiB |

以上是模型发布方在其他机器上的公开数据，不是Swan性能或接口可用证据。当前Swan只读资源查询确认Android 16/arm64、8核、约15GiB系统总内存（16GB级）、查询时可用约2.4GiB、Dalvik heapgrowthlimit/heapsize均512m，历史真机证据为Adreno 840。本机SoC型号属性被固件遮蔽，不直接等同上述手机型号。单次局部深度推理和GPU纹理呈现具备较高可行性；首选长边896的LiteRT FP16，调查CompiledModel整图GPU执行及NPU可用性，518级裁剪模型或CPU是独立候选。NPU所需厂商运行库、普通应用UID访问及算子支持未经验证；标准TFLite部分GPU委托甚至可能比CPU慢，不能由Adreno型号直接断言加速成功。规划整次转换GPU路径约2–6秒、CPU约3–10秒，只用于设计反馈与资源预算，冷启动编译或文件处理可能更久。一次性后台推理后释放会话和中间张量，场景展示不常驻模型；避免大尺寸Java数组、多份Bitmap及完整180°双眼输出的峰值开销。任何具体Swan耗时、内存峰值、图像质量和加速覆盖均待设备验证，本轮未执行推理、启动应用或动态测试。

局部环境建议：原图保留原比例、高分辨率RGB（高质量目标长边4096，不以模型输入大小缩放颜色）；深度长边896按原比例对齐至14倍数，边缘引导升采样并处理遮挡空洞，按实际导出模型确认深度/逆深度方向和尺度，避免沿用DA2视差公式造成前后反转。首版在固定世界方向的局部视域内以左右眼重投影呈现深度，或用有深度边界的局部网格进一步支持有限头部位移；单图不承诺可走动的完整3D重建。以16:9原图水平75°、垂直46.7°为示例，水平每侧扩展10°、垂直每侧8°，其中最外4–6°逐渐从扩展图像Alpha 1过渡到0，覆盖约95°×63°，其外完全实时透视。中心原图不加模糊，边缘扩展不挤占中心分辨率；角度是建议的试调值而非固定产品约束。若采用等距角度纹理，局部3072/4096像素覆盖95°约32/43像素每度，而BinoXR默认2048覆盖180°约11.4像素每度；该计算仅表示素材采样预算，不是头显显示PPD或清晰度测量。优先保留原图和深度GPU纹理实时采样，必要时将双眼局部视域预烘焙到独立纹理，避免全景图中透明区域的无用内存。原始4096×2304 RGBA约36MiB，局部双眼3072×2048 RGBA约48MiB，不含运行时和其他渲染资源。

集成方向：复用当前Full Space的Stage及PassthroughBackdrop透视底层，世界固定的局部环境使用带连续Alpha的纹理/材质作为场景内容，而非在不透明全景背景上绘制黑色边界。现有代码具备PASSTHROUGH背景、环境层序及透视框羽化机制；新环境应服从相同世界/窗口层序、可保存的场景身份和透视框语义，不另起Stage、不读取摄像头像素。工程当前BOM 6.1.9，项目未找到.pico-env.json；已读取[官方中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)（当前6.2分组）与[材质指南](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_资源管理_材质.md)，连续纹理Alpha与真实透视合成仍需针对6.1.9的API和真机验证，不能凭文档直接判定成功。当前仅调研，不修改现有程序、引入模型依赖或更改SDK版本。

## 2026-11-25 实施所采用的动态 ONNX 基线

本轮用户明确要求实施并使用设备原有案例。已只读列出 DCIM 下 sample_01.png 至 sample_11.png，未将文件复制进项目。此前推荐的 LiteRT FP16 896 为固定竖图张量，为不改变横图及其他比例的几何，首版改用 [ONNX Community DA3 Small](https://huggingface.co/onnx-community/depth-anything-v3-small/tree/0b6a7f3bf5595f9950b91389e0da3a0de130324c)（Apache-2.0），固定版本 `0b6a7f3bf5595f9950b91389e0da3a0de130324c`，配套 ONNX Runtime Android 1.22.0（MIT）。模型图640691字节/SHA256 `396008798244a074297fd88e450433b1357fc687f534939375c804ded86e7b2a`，外部权重104702464字节/SHA256 `802bb24741e67f5bb2b369fc64d40afe11439cc895d676d658d65cfb75c9860f`，作为上游来源记录；脚本按固定版本获取，不加运行时摘要门槛。静态解析GraphProto：输入pixel_values FLOAT32 `[batch_size,num_images,3,height,width]`，输出predicted_depth FLOAT32 `[batch_size,num_images,height,width]`，并有confidence、extrinsics、intrinsics输出；opset 18。实际单图输入 `[1,1,3,H,W]`，请求深度输出，尺寸保留长宽比取14倍数。图及外部数据一起编入APK，首次转换提取到私有文件，模型会话按单图使用后释放。

初版CPU四线程、长边518/672/896可选，默认896；实际推理时间、内存峰值和深度网格观感未测量，不沿用上轮其他模型加速耗时作为本版实测结果。GPU负责原图和独立透明外围纹理的深度网格渲染，中心不烘焙进低分辨率鱼眼。角度以原图长边75°为初始值，外部保留实时透视，适配横图和竖图。下一步如用户认为深度速度或观感不足，再比较固定横/竖模型的LiteRT GPU导出及QNN加速。

## 2026-11-27 用户指定内置照片库

六张样片由用户指定，从当前头显DCIM只读提取，保持原始PNG字节，不改动设备源文件。内置图按指定顺序重新编号；原始SHA-256仅用于转换结果匹配及来源记录，不设校验门槛。

| 内置样片 | 原系统样片 | SHA-256 |
|---|---|---|
| 1 | sample_11.png | `99692ae32dd9b59699bf1baf7e51747d9a642dc0bff24b7e8e1bc5396a72886d` |
| 2 | sample_06.png | `b0f57321649d13c4756188cdf1c5829b9b8755116e2a312c4745d99fe62099ea` |
| 3 | sample_07.png | `2ec69e237caeef05733691d07c86481a8e0d84b5c563124eca20083e75a84f7a` |
| 4 | sample_05.png | `9f5a4d73e9378c467e1001b8606101d0655e6d95d85746bb4ac54cd98ccaf037` |
| 5 | sample_04.png | `deb392cc500eb0d92d200626a3859fabc2fd4c34731ecd9d9246fd291cc65312` |
| 6 | sample_03.png | `6a3a5c39d9b202dd2780e7ea1ba5131f8d74e5eab836a6604d2fef93a95be2f0` |

六张源图片共约79MiB，作为用户指定的应用资源打包，原始图像解码上限仍为4K级。本轮新增持久化源文件哈希与推理档位/模型/预处理版本作为转换身份，彩图版本独立记录；旧场景无法倒推出原文件字节哈希，只在用户重新选择图像、保存颜色像素及深度档位可确认相同时补齐该次匹配的源文件身份。

## 高清档位的进一步提升空间

2026-11-27 现有快速/均衡/高清分别为深度推理长边518/672/896，保留4K级原色输入及6144×4096全景色图。当前使用动态尺寸的FP32 ONNX（14倍数、native aspect），896是应用预设而非模型上限。[DA3官方API](https://github.com/ByteDance-Seed/Depth-Anything-3/blob/main/src/depth_anything_3/api.py)默认process_res为504，允许传入处理分辨率。以16:9图为例，896×504共2304个14×14 patch，1120×630共3600个、1344×756共5184个，分别1.56与2.25倍；全局注意力矩阵元素数约2.44和5.06倍（数学规模估算，不等于实测时间或峰值内存）。更高分辨率可以作为候选，但动态导出在高档的实际算子执行、模型内存、性能及质量未验证。当前曲面网格约256×192分段覆盖200°×180°，深度插值、边缘衰减及网格采样也限制最终立体细节；提高推理尺寸不会直接提高原图色彩纹理分辨率。建议先尝试1120作为候选高清上限，结合模型/网格观察，不将1344默认部署至当前头显。本轮用户仅询问上限，未改档位或执行设备推理。

## 自定义与内置环境的原生沉浸合成差异

2026-11-27 用户反馈照片场景仅轻调原生旋钮即出现全幅半透明，内置正常。两类均挂入同一常驻Progressive Stage的PortalWorld；内置通过AssetBundle.load/Entity.loadSuspend获得原始网格/材质和StageEnvironmentLightingComponent，照片通过运行时MeshModel+UnlitMaterial(TRANSPARENT)绘制，带真实纹理Alpha羽化，有开口时增加双眼VideoMaterial(TRANSPARENT)。原生沉浸度最终由系统合成器决定；此前拆分不透明主面和透明边带的实现曾出现椭圆阶梯，合并后仍有反馈。仅把现有网格和同一透明材质封装为.bundle/GLB不会改变其渲染通道，因此不能保证解决。可隔离比较同一曲面/原图在同一Stage下不透明材质与透明材质，验证是否由透明通道/系统合成差异导致；若不透明对照表现接近内置，再研究不透明主体与原生边界的组合，保留羽化和手绘透视，不直接取消用户已验功能。该对照未实施或运行，尚不确认底层确切混合方程；无需重跑DA3。

进一步只读检查本地已提取黑独山、艺术馆、极简黑和阳朔Bundle中的shader_origin_mtlx.data：前三者分别8/9/2个MaterialX图均声明opacity=1，opacityThreshold=0；阳朔28图中12个固定opacity=1、16个由节点连接输入，9个阈值0.1。照片当前显式选用TRANSPARENT，即使中心像素alpha=1也走透明材质。该图输入检查不是引擎编译后的实际混合状态读取，但增强了优先对照材质/合成而非文件封装的依据。

2026-11-27 用户明确补充：旋钮略动时照片整个画面与全部窗口均半透明，拒绝再拆分中心/外围材质（此前已确认拆分后呈椭圆阶梯）。照片仍须保持同一连续透明材质及羽化，不改变原图。窗口在主Stage、照片在PortalWorld；若真实不透明窗口正文同步衰减，不能仅用照片局部Alpha解释，优先调查Stage/Portal最终系统合成而非调整中心透明度或封装。已记录通知SDK监听回调只有100/100，尚不能以这些读值代表用户实际旋钮位置。正常目标应为照片Alpha与方向性系统遮罩相乘，原生边界未经过的中心和窗口不减淡；如果系统在Stage输出后施加全局小于1的权重，材质Alpha已为1的像素无法通过提高Alpha补偿，需控制原生合成策略才能等效。当前6.1.9未找到公开逐实体Stage合成豁免或原生空间遮罩控制，不能据此断言底层永久不可能。单透明材质更换为Editor图材质可作为同一通道的假设对照，但仅换Bundle未证明有效，不实施拆分、重建Stage或本地假比例。

### 普通窗口随自定义场景变透明：原生材质混合证据

2026-11-27 继续核对应用层和用户指定Swan6.3.0分析包渲染器（非目标6.2.0实机等价证据）。ModelWindow.createTarget和ModelHostRaster的真实呈现均为VideoMaterial TRANSPARENT、深度写入/测试关闭；Host可见叶明确脱离SDK附件RenderGroup，归主Stage owner。ImmersiveEnvironment的OpacityController仅施加在环境根，旋钮监听只用于提醒，未找到将原生比例写入普通窗口Alpha的应用链。两个环境无手绘开口时均由同一球形PASSTHROUGH Portal显示；照片特有photoMask通过环境世界材质Alpha提供透视，非窗口属性。

固定libspatial.engine.so的嵌入公共着色源码中，mixImmersiveAlpha函数（字符串偏移0x22e017c及镜像）采样逐眼/屏幕坐标的沉浸纹理并解码：不透明和masked材质乘Alpha，transparent/premultiply仅当所属native RenderGroup的blendImmersiveAlphaAndPadding首项开启时乘Alpha，颜色RGB始终乘该遮罩；USE_IMMERSIVE_TEX激活时公共片元着色阶段调用此函数。由此确认底层存在非局部照片Alpha的原生浸入混合机制，窗口像素即使原Alpha为1也可受遮罩衰减。此不是应用DrawOrderGroup排序参数。源内另有mrContentImmersiveAlpha及RenderGroupManager的Stage/透明/合成层属性，但尚未确认目标固件实际开启标志、遮罩从100略降时的权重或自定义背景切换是否更改原生组分类；不能将符号视为可调用公开API。

解释内置对比的另一项可检验因素：背景有不透明虚拟颜色时，窗口变淡可能只露出虚拟背景；背景具有透视Alpha时，真实背景透过背景和窗口两层的权重为(1-windowAlpha)*(1-backgroundAlpha)，因此同一窗口原生衰减下真实透视显著得多。若在对应同一视线位置，内置背景和真实不透明窗口本身完全不衰减、自定义时两者同时下降，仍须定位原生遮罩/渲染组状态差异，不能仅靠这个叠加解释断言根因。拒绝拆分照片材质，未实施新渲染路径或设备测试。

### 深入定位：沉浸遮罩中独立的 Stage 整组透明度

本轮沿用用户指定的20261001 OTA及Swan 6.3.0固件，仅做静态分析。旧OTA `libspatial.engine.so`（SHA-256 `88727ce2028ff5df9ec892bc3a90c8ddc18b41445cc6cfd1bfed7615a0fe881f`）与6.3.0对应库的公共`mixImmersiveAlpha`着色逻辑一致；前者嵌入的`IMMERSIVEPROCESSERENGINE`也使用同样的方向遮罩与独立`AnimationAlpha`乘积。将遮罩解码到线性空间后，可概括为 `M(pixel,eye) = DirectionMask(ImmersionRatio,pixel,eye) × AnimationAlpha`；禁用方向性沉浸遮罩时仍保留AnimationAlpha。静态代入居中方向、不同边缘宽度和接近满格的ImmersionRatio，方向遮罩仍为1，不会单凭比例轻微下降立即令中心变半透明。这不是实际设备测量。对于开启原生沉浸Alpha混合的transparent/premultiply像素，Alpha继续乘M；RGB也受到遮罩作用，故材质中心Alpha=1并不能阻止组级衰减。

旧OTA中已定位独立系数的CPU来源，而不只是着色器参数名称：`DepthAnalysisManager::getGroupRenderOpacity`（0x2fcce58）读取组级深度分析状态+0x17c；渲染组更新分支（0x2fcbe54起）以1为初值，检查组的半透明配置，读取`RenderGroupManager::getForceTranslucent`对应状态，并在适用分支与深度分析opacity取较小值；随后0x2fcbbcc写入该组的最终opacity。主渲染链0x30776b8读取同一组状态，0x3077750传入SeeThroughPass，随后0x30ceb90分别设置ImmersionRatio、AnimationAlpha和ImmersiveEnabled。结合[整窗遮挡静态依据](../graphics/full-stage-native-occlusion.md#整窗遮挡透明)中按组渐变到0.5的机制，已经证明原生深度/遮挡透明度可以进入沉浸遮罩，而不是单纯依据旋钮位置生成方向渐变。未证明用户实机上该字段实际变为0.5、哪项判定首先触发，或6.3.0的CPU调用链逐指令相同。

旧OTA原生EAL中StageManager建立Stage RenderGroup，StageProxy::followRenderGroup转到StageManager的公共组跟随机制；SystemEnvironmentProxy另有原生分支。这说明SDK DrawOrderGroup的排序与渲染组所有权不能等同。对现有九个内置环境的解码场景记录检查，每个包含StageEnvironmentLightingComponent，但均未找到SystemEnvironmentComponent或StageAlphaBypassComponent；不能把原始Bundle直接加载等同于系统环境管理服务为其创建的运行时分类。照片是连续透明材质并参与深度写入，普通窗口为透明VideoMaterial，存在共用Stage原生系数下同步衰减的条件。需要区分自定义曲面是否触发了组深度判定、系统合成配置是否变化，以及内置背景不透明是否仅掩盖视觉上的窗口衰减；静态材料不足以选定唯一触发条件。

原生EAL（旧OTA `libspatial.eal.fully.so`，SHA-256 `18da55817dbdc482b1adcc2d3165ced4eaf61c8491abafdd164fe08226d06173`）存在`StageAlphaBypassComponent`、`StageAlphaBypassSystem::OnUpdateScene`，后者设置RenderableManager的StageAlphaBypassEnabled，移除组件时清除。旧OTA与6.3.0 engine均有对应getter/setter。该按renderable保存的标志证明底层设计了Stage Alpha例外机制，不是只能把材质改为不透明；具体对方向性遮罩与组强制透明分别生效的范围尚未恢复。当前锁定6.1.9的core AAR和[6.1.9公开ECS API](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/index.html)、[6.2.8公开ECS API](https://developer.picoxr.com/spatial-api/6.2.8/spatialpack/core/com.pico.spatial.core.ecs/index.html)未发现对应公开组件或独立Stage渲染组配置，不将原生符号当作可用应用接口。

下一最小验证应保持照片同一连续TRANSPARENT材质、原始羽化和现有Stage，优先隔离该照片曲面的整个深度写入属性（不是把照片分成多部分），在同一视线与相同沉浸位置比较普通窗口和中心图像是否仍被整组衰减。如不随该变量变化，再调查Portal输出是否改变原生组/系统环境判定及向PICO核实公开组级透明控制。只验证单变量，不能把图像Alpha补偿、材质封装或禁用窗口透明当成已证实解决方案。本轮仅研究，未更改产品代码或执行真机测试。

### 深度写入对照结果与明确的 Stage 强制透明调用链

用户实机复验仅关闭照片深度写入的独立Debug：沉浸度略低于最大时，全部窗口和整个环境仍立即半透明。故关闭照片材质深度写入不足以消除故障，不代表底层深度分析所有路径均已排除。本轮恢复原深度写入。

继续核对同一20261001 OTA的EAL，`StageComponent::getAlpha`和`setAlpha`读写偏移+0x40；Stage属性更新分支0x3e8be00将该值夹取至[0,1]并传给`StageProxy::applyTranslucency`（0x2a47f18）。后者在值为1时关闭Stage组半透明；在值不为1时打开组半透明，关闭DepthOccluded及DepthEasing判定，然后调用RenderGroupManager的强制透明接口传入该值。这是独立于照片材质的整Stage透明路径，与上一节AnimationAlpha来源相接；尚未确认目标设备旋钮是否改变此字段，或自定义背景与内置背景之间的组运行状态差异，不能把其数值宣称为旋钮读值。

应用层自定义与内置正常均进入同一个PASSTHROUGH PortalWorld，照片局部透视来自连续材质Alpha。第二次诊断将完整照片实体挂到普通Stage owner，同时在照片可见期间隐藏球形Portal表面，原深度写入、Alpha、纹理、曲面、原生Stage、窗口与内置环境原路径保持。此对照刻意不保证最大沉浸下透明边与真实透视仍可见；止于观察同一窗口和照片中心在轻降旋钮时是否同步减淡。若异常仍存在，在此构造下Portal路径并非必要条件；若消失，则该Portal合成路线是值得继续隔离的变量。诊断配置为单独Debug构建，非正式显示策略。

用户在第二独立Debug实机确认直接主Stage后异常消失，观感明显改善，接受最大沉浸度时照片以外为纯黑并通过系统旋钮控制透视。这与第一次深度写入无效形成实机因果对照：原照片Portal合成路径是该现象在现有场景构造中的必要条件。仍未读取实际原生RenderGroup Alpha或标志，不能把这一对照进一步解释成某个具体原生属性的运行时测量。正式设计采用已获用户接受的直接路径、撤销限制性提醒，内置环境使用原Portal；照片绘制开口时仅在照片完全隐藏后恢复透视球。照片曲面及原深度写入不变；普通窗口和照片运行、框选及切场景正式版本仍交用户手测。

