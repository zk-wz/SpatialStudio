# Full Space环境与自定义模型分离Demo

[空间布局与窗口](README.md)

更新：2026-11-04；归属[P6-040](../../work/windows.md#shared-与-full-的内容迁移沉浸环境)。用户明确拒绝WindowContainer承载，即使正文和拖动柄改为自制模型也不满足要求。当前目标是与SpatialStudio现有工作区一致的纯Stage Entity层级，容器、窗口、拖动/缩放控制都由应用模型实现，不显示或依赖系统WindowContainer底柄。两版Volume Demo不能作为此目标的验证，既有编译和安装事实保留，不安排继续手测或部署这一方案。

## 现行目标与技术缺口

环境与应用模型必须保留在同一Stage，应用窗口及控制柄不挂到WindowContainer；系统原生沉浸度只能影响环境，全部应用实体及其交互必须保留。分别建立环境根与窗口根只隔离应用自己的变换、显隐和生命周期，不会自动隔离系统的Stage沉浸度裁切。

按项目BOM6.1.9及匹配6.1官方文档，Progressive零值停止渲染虚拟实体，公开API没有找到按实体或根节点排除系统沉浸度的设置；StageImmersionManager提供当前值和监听，没有实体豁免。SortAsUIElementComponent只控制排序；PortalComponent的实验性PASSTHROUGH背景也没有公开的Stage裁切豁免保证。SDK允许同应用声明多个Stage，但同时只能有一个活跃，不能用两个并行Stage代替前述分离。以上是当前公开检查范围内未找到方案，不能推导所有固件或未来SDK都绝对不可能。

Mixed内自行控制环境几何/显隐可能保留自建窗口，但不等同系统原生沉浸度，更不能以简单透明度替代官方空间边界效果；本轮不擅自更换用户要求、构造已知不满足目标的Demo或部署新APK。仅修正范围和证据，未修改主程序、操作设备或动态测试。原目标仍未完成。

## 已拒绝方案的对照记录

下文描述已安装Volume Demo的实现和既有交付，不能作为纯Stage方案的推荐或待执行测试计划。

## 用户事实与验证边界

上一版同时包含SDK原生Button/Text和自建纯色ModelComponent平面，用户反馈“确实是可以做到的”，没有提供两类内容在每档沉浸度的独立结果；不能因此认定SpatialStudio的GPU纹理模型、交互和完整工作区已经通过。本版去除原生UI验证对象，分别观察A/B两个自定义模型族的正文、按钮、拖动柄、GPU纹理更新和实体命中。

本版底层仍为一个透明Volumetric WindowContainer与一个Progressive Stage。WindowContainer不等于可见系统窗口皮肤：可见内容全部由Entity和GPU模型实现，容器只提供场景与生命周期。这个实验不能证明原Stage内的实体已经豁免沉浸度，也不能证明不使用WindowContainer的方案可行；产品是否采用这一容器变化需另行评估。

SDK6.1.9的[Stage声明](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.dsl/-stage.html)提供Progressive的Immersion参数，[WindowContainer声明](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.dsl/-window-container.html)没有独立系统沉浸度参数且内容有边界。匹配6.1官方容器指南允许Full Space内同一应用Stage和多个WindowContainer共存；不把两个普通WindowContainer当成可分别调节沉浸度的两个Stage。

## Volume对照实现

独立包仍为com.zkwz.spatialstudio.environmentdemo，桌面名“Full Stage 环境 Demo”，修订custom-model-textures-2；源集为SpatialStudio/app/src/environmentDemo，只在-PfullStageEnvironmentDemo=true的Debug构建接入。默认Volumetric容器1600×1000×800dp，关闭系统背景与交互底板，标题栏设为公开的自动隐藏模式，没有声称关闭系统所有交互装饰。启动先显示自定义模型，由模型上的“开启环境”按钮打开同应用非默认Stage environment-demo，Progressive初始100、范围0～100；模型按钮也可关闭诊断Stage。

Stage沿用20261001固件完整黑独山Bundle和真实模型名heidushan_0411，14个模型及1个环境光的完整性检查保持；资源87247084字节，SHA-256为53574e2cb6709be24787cabf48be7da21f58e44fdfef63c2ff6eefe8eda3d95e，不重新制作或替换素材。只用LocalStageImmersionManager读取当前Stage实际值，环境加载和失败状态写入自定义模型纹理，不调用内部设值或系统环境服务。

DemoModelWorkspace在同一透明容器内创建A/B两个模型族；各自正文、环境开关、计数和拖动柄都是独立自建Entity及MeshResource，未调用原生Button、Text、AttachmentPanel、AndroidView或业务子窗。正文与控制叶使用[SurfaceRenderTexture](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs.resource/-surface-render-texture/index.html)提供Surface，HardwareRenderer/RenderNode绘制后通过VideoMaterial和[VideoComponent](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-video-component/index.html)显示；这与产品ModelHostRaster/ModelControlVisual使用相同公开承载原语。等待GPU frame commit后启用可见实体，拒绝迟到旧状态覆盖，退出先销毁实体再串行释放GPU输出。没有CPU读回、截图上传或以普通Android窗口作为显示内容。

模型有独立计数，点击改变对应正文、按钮数值和色调；真正的CollisionComponent与InteractableComponent接收SDK目标点击及拖动。拖动只修改对应模型族的Entity根节点，不调用系统WindowContainer移动/缩放接口，也不移动另一族。模型初始尺寸和范围通过SpatialView实际坐标转换得到，在容器内限定XY移动以避免对象丢失；这不是产品的无界推拉、旋转、惯性或距离尺寸补偿。

本版没有直接复用依赖ImmersiveScene的完整ModelWindow/ModelHostRaster实例，没有启动Linux、Smithay或Guest，也没有验证真实Linux纹理导入、Host Compose捕获、羽化、焦点与输入转发。相同GPU原语和自定义实体是本轮验证范围，不能描述为完整SpatialStudio模型窗口等效。

## 资料与静态交付

项目BOM6.1.9来自SpatialStudio/gradle/libs.versions.toml，未配置项目.pico-env.json，未把全局图谱当成项目查询结果。沿用同版公开API和匹配6.1文档核对VideoComponent、SurfaceRenderTexture、实体目标手势与坐标转换。中文llms联网不可达；已记录的托管场景入口不支持输入契约、CLI doctor的PICO_HOME/SDK探测问题保持，未改工具或业务SDK。构建使用项目脚本发现的全局工具链，不宣称托管流程或知识图谱验证通过。

从项目根执行，仅编译和静态检查：

```bash
source scripts/lib/linux-common.sh
configure_java_proxy
bash SpatialStudio/gradlew -p SpatialStudio -PfullStageEnvironmentDemo=true :app:assembleDebug checkModuleBoundaries --console=plain
```

成品、安装及原始Bundle摘要以[本轮交付记录](../../evidence/environment/prototype.md#full-space自定义gpu模型demo静态交付)为准；固定快照与普通Debug构建目录隔离，安装前核对独立包名、唯一Launcher、透明Volumetric元数据、custom-model-textures-2及DemoModelWorkspace/DemoModelTexture存在，旧纯色EnvironmentDemoPlane不在最终DEX。产品Main、工作区切换/退出、ImmersiveScene、ModelWindow及ModelHostRaster不在本轮源码修改范围。

Debug与模块边界构建通过，样式检查0错误0警告，TODO220项与本轮范围diff检查通过。固定APK171441495字节，SHA-256为dd08bf22127d1deacea2bc3a45e5d328b19aa7da7e9a299313d3efac0636e8e8，已保留数据仅安装且设备base.apk摘要一致；没有启动或动态测试。构建期间其他会话修改的产品文件和静态检查提示保留，不能用全工作区哈希未变描述本轮范围。

仅安装，不自动启动：

```bash
./scripts/install-linux.sh --configuration Debug --apk tmp/full-stage-environment/custom-model-demo/spatialstudio-custom-model-demo-debug.apk --no-launch
```

## Volume对照原检查步骤（已停止）

1. 打开“Full Stage 环境 Demo”，确认显示自定义模型A/B及各自正文、按钮、下方拖动柄，不再有上一版原生说明列表。分别点击两边“点击+1”，检查对应模型数值和颜色独立变化。
2. 拖动模型A的下方柄，确认仅A及其按钮整体移动，B保持位置；B同样检查。当前只支持容器内XY移动，靠近容器边界会停止，不能据此评价产品无界推拉。
3. 点击任一模型的“开启环境”，等官方环境加载；用系统原有操作依次调100%、约50%、0%，检查两边自定义正文、按钮和柄是否保留，计数及独立拖动是否继续有效。分别记录显示与输入结果，若0%消失即报告失败，不自动重试。
4. 调回100确认环境恢复，再点击模型上的“关闭环境”，确认恢复Shared透视且两个模型计数保留。

停止线为一轮足以区分GPU模型显示、纹理更新与实体交互的手动结果；不改系统服务、不迁移产品窗口，不补做批量开窗或动态Agent测试。通过后仍保留有界裁剪、底层WindowContainer和完整产品链路未验证的限制。

