# Full Stage羽化全链路审查

用户验收：2026-11-05，用户在最新修复版实测后确认“不再卡顿”；确认范围为本次羽化更新导致的拖动停顿和周期性卡顿，不扩展为原生Shared等效或全部性能Gate通过。

更新：2026-11-05；P6-039、P6-045、P6-047、P6-048、P6-049、P6-050。范围为当前源码、SDK6.1.9、固件静态资料和本轮用户授权的Debug真机30秒Perfetto；实际摘要、用例、修复与限制见[运行记录](device-validation-phase6.md#full-stage羽化动态定位与命中池修复)。

## 结论

效果更新与整窗输出仍有耦合：局部羽化最终被烘焙进整张窗口输出纹理，再送Stage采样。当前已分离Host正文录制与效果失效，整窗alpha改为可见叶opacity；Linux常见路径直接采样共享caster，不再烘焙接收遮罩。局部mask/blend变化仍有Host整窗HWUI输出或Linux最终整窗blit/swap；降低模糊采样不能消除这些成本，静态分析也不能量化各阶段耗时占比。

已有优化应准确区分：caster遮罩已按来源组共享；尺寸不变的Host目标和Linux内容FBO已复用；Native效果帧已跳过Guest内容树重合成；普通过渡只发blend标量。这些不是新的优化机会。本批进一步分离Host内容录制与效果失效、合并前移到最终节点录制之前，并用带资源代际和投影矩阵的v5接口消除常见Linux接收者烘焙/重复导入。最终整窗输出与Stage材质效果仍未分离。

如果目标是在内容静止时仅因羽化变化就保持接近原生的开销，最终方向应是缓存内容，在Stage现有窗口绘制的最终材质中消费共享caster及投影参数。Host内容/效果分离和Linux共享caster协议是可分步减少冗余的路线，但只要效果仍烘焙进内容Surface，就仍有整窗GPU呈现和BufferQueue交接，不能宣称已经达到原生合成结构。

## 用户复验后的瓶颈排序

本轮Trace把原静态嫌疑拆成两项可直接干预的Main关键路径：部分命中网格的同步上传等待，以及标题条显隐触发整个SpatialView附件树的重组/测量/绘制。第一项改为共享原型实例，第二项改为Stage帧更新固定挂载叶的可见性。不能只比较后台模糊调用次数，也不能把更少的总体慢帧等同所有羽化问题都已解决。

| 路径 | 真机证据 | 当前处理及边界 |
|---|---|---|
| 命中资源 | 30秒616次上传累计4084.068ms，其中约92%Sleeping；单帧29.958ms中上传14.955ms，初始Binder很快返回，后续空间帧回调才唤醒Main | 沿原精确差集复用凸三棱柱叶池，拖动期无MeshResource上传；不是碰撞近似、暂停命中或B到A点击改派 |
| 组合/布局 | 池化版仍有约16ms重组和28～33ms布局/绘制；只对chromeVisible做派生状态仍在9次显隐切换触发74～91ms帧 | 显隐从ModelWindowLayout移出，固定附件的可见性由Stage帧更新，opacity动画仍逐帧 |
| Host输出 | 池化版ss.host.sync平均0.665ms、最大4.655ms；收窄状态版平均0.323ms、最大2.085ms，两个样本窗口数不同 | 仍保留Main线程所有权及整窗DstOut；未证明GPU实际执行或Surface反压是当前首要瓶颈，不能将多个累计耗时直接相加 |
| 后台遮罩 | ss.occlusion.evaluate为跨线程异步总延迟，既有样本最长135.358ms；实际fence与四pass仍存在 | 限制遮罩新鲜度但不直接join进Main；P6-048继续开放，不能当作已经优化或与显示停顿等价 |

ModelHitPlanes仍有活跃平面O(P²)优先级配对，P为窗口及独立空间附件，不是Compose内部所有按钮；视角量化和四分之一内容像素签名保持。后续缓存应在维持真实指针平面和组优先级的前提下做，不恢复逐帧网格上传。

官方[FrameRenderRequest](https://developer.android.com/reference/android/graphics/HardwareRenderer.FrameRenderRequest#syncAndDraw())的syncAndDraw同步树并请求绘制，当前没有setWaitForPresent(true)；不能说每次等GPU或头显显示。[HardwareRenderer](https://developer.android.com/reference/android/graphics/HardwareRenderer#setSurface(android.view.Surface))仍存在共享渲染线程和慢消费者反压约束。Linux gles.wait可能插入eglWaitSync，失败才退CPU等待；本轮只有首页/控制面板，没有新Linux效果路径量测。

本轮P6-045/P6-049修复的运行证据不完成P6-047/048/050/052/053，也不证明Shared与Full内部缓冲/pass数相同。后续按实际残余慢帧和遮罩迟滞分别选路径，禁止按最后一个改动或单一资源计数认定唯一根因。

## 当前完整路径

```mermaid
flowchart TD
    A["拖动 / 观察点 / 主体优先级变化"] --> B["Main：窗口位姿、真实命中几何、遮挡快照"]
    B --> C["遮罩队列：关系与投影；caster缓存未命中时4个GPU pass"]
    C --> D["超过直接采样预算时烘焙；需要时做中断过渡快照"]
    D --> E["整批完成后回Main发布视觉状态"]
    E --> H["Host：复用正文记录 + 效果离屏层 + 整窗HWUI提交"]
    E --> L["Linux：v5共享caster导入复用 / 投影；缓存FBO最终blit / swap"]
    E --> K["控制叶：独立64×64 Surface；与遮罩共用工作队列"]
    H --> S["Stage VideoMaterial采样输出纹理"]
    L --> S
    K --> S
```

caster缓存命中时不重跑四pass，但接收者矩阵变化在当前/旧态每侧最多三个来源时只更新描述，超过预算才保留原完整GPU聚合。过渡进度帧不必重新生成遮罩，Host/控制叶和Linux最终输出仍会随进度更新。图表示调用依赖，不表示CPU/GPU已测时间，也不表示各Surface具有独立GPU执行线程。

## 逐段源码事实

| 环节 | 当前实现及影响 | 源码 |
|---|---|---|
| Main显示帧 | 同一tick更新拖动位置，再更新hitPlanes，最后推进occlusion；部分命中区沿原投影裁剪后使用Scene共享凸三棱柱及成员碰撞叶池，变化时只更新叶Transform；原每变一次便上传MeshResource的路径已由真机Trace确认阻塞Main并替换。它与拖动共用Main，但不是视觉羽化算法自身 | [ImmersiveScene](../../SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/immersive/ImmersiveScene.kt)、[ModelHitPlanes](../../SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/immersive/ModelHitPlanes.kt) |
| 遮挡事务 | 只有一项在途评估；收集所有活跃成员，后台逐组生成caster、Linux接收raster及中断快照，整批返回后才发布。某个慢接收者会推迟本批其它成员状态，不是各窗口独立完成即显示 | [ModelOcclusionRegistry.tick/evaluate](../../SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/immersive/ModelOcclusion.kt) |
| GPU生成 | caster未命中缓存时明确提交源轮廓、扩边、V/H；每步等待回调和真实fence后才继续。最终caster、接收者raster、过渡快照使用新不可变HB及临时HardwareBufferRenderer，三张scratch才是复用目标 | [ModelContourRenderer](../../SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/immersive/ModelContourMask.kt) |
| Host正文/附件 | drawWithContent只记录正文；效果提供器在Stage帧读取，初次捕获通过withoutReadObservation读取，效果不使正文draw失效。最新请求先合并再录制最终RenderNode，局部羽化仍用整窗离屏DstOut；整体alpha由独立可见叶opacity承担 | [ModelHostedSurface](../../SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/immersive/ModelHostedSurface.kt)、[modelOcclusionLayer](../../SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/immersive/ModelFeatherPainter.kt)、[ModelHostRaster.draw](../../SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/immersive/ModelHostRaster.kt) |
| Host线程归属 | 为修正共享Compose节点的跨线程风险，记录、提交和清理统一Main；这是正确性约束。syncAndDraw也位于Main，不能把提交队列有合并理解为Main不会等待；当前待帧合并已前移至最终RenderNode录制之前 | [ModelHostRaster.drain/Target.render](../../SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/immersive/ModelHostRaster.kt) |
| Linux接收中转 | v5携带共享caster代际、FP16 HB及行主序投影矩阵；每侧最多三个来源直接消费，超出时完整聚合为一个identity样本。中断快照同样作为identity样本；v4只保留兼容/清空入口 | [ModelOcclusionRegistry.evaluate](../../SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/immersive/ModelOcclusion.kt)、[ModelWindow.presentOcclusion](../../SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/immersive/ModelWindow.kt) |
| Linux导入/输出 | 按生产代际以弱缓存共享EGLImage纹理，窗口/当前/旧态持强引用；矩阵或blend更新不重新导入。效果帧继续repaint_content=false跳过内容合成，最终blit按透视投影/并集/混合采样共享caster后swap，Stage仍采样输出Surface | [set_feather_mask/render_tree](../../native/crates/host-renderer/src/backend_impl.rs)、[MaskTexture.import](../../native/crates/host-renderer/src/feather.rs)、[drive_timer](../../native/crates/wayland-core/src/state.rs) |
| 帧时钟 | Stage在occlusion.tick后发布本帧效果；Calloop控制消息批次只安排一次idle，取每窗口最新状态输出，取消16ms纯效果timer消费。Guest frame callback、后台/隐藏和内容节流不变；尚无头显时序收益测量 | [run.rs](../../native/crates/wayland-core/src/run.rs)、[FRAME_PACING_MS/drive_timer](../../native/crates/wayland-core/src/state.rs) |
| 控制叶 | 手柄/可见角标具有自己的HardwareRenderer/Surface；mask或blend改变时重新提交64×64画面，和遮罩评估共用executor。相同Frame会跳过，不能说每个隐藏控件都持续刷新；fence的CPU等待仍会占用它们的公共队列 | [ModelControlVisual](../../SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/immersive/ModelControlVisual.kt) |

这里的正文录制不等于业务Compose整树重组或重新布局；子RenderNode可能复用，但录制调用和整窗输出仍发生。目标尺寸不变时也不重建整套Surface/材质，不能把每次最终RenderNode创建混同为每次重建窗口。

## 阻塞与资源边界

Android的[HardwareRenderer.setSurface约束](https://developer.android.com/reference/android/graphics/HardwareRenderer#setSurface(android.view.Surface))明确渲染线程由多个renderer共享，自定义Surface消费者不能及时消费时可能阻塞所有HardwareRenderer。Host面板与控制叶的多个HardwareRenderer虽由不同Java对象发起，仍共享该渲染线程；离屏遮罩还与它们竞争GPU，HardwareBufferRenderer具体线程边界不在本轮推断。当前源码能证明存在多个提交和Surface交接；没有证据证明PICO Surface消费者已经阻塞、阻塞了多少毫秒，不能把该风险直接写成唯一根因。

[RenderNode线程规则](https://developer.android.com/reference/android/graphics/RenderNode)要求View节点归所属UI线程；不能为降低Main开销重新把共享Compose节点交工作线程，也不能删除fence或提前发布图像。正确做法是减少Main需要参与的内容录制/提交次数，并改变GPU依赖表达与最终效果承载。

设一次评估有C个缓存未命中的caster、R个超过直接采样预算需要聚合的Linux接收者、S个中断过渡快照，则当前显式离屏draw数为4C+R+S，每项经过原完成回调/fence路径；最终Host面板、控制叶及Linux输出呈现另计。C可能为0，R仍可能非0；纯渐变进度帧C/R/S都可为0，最终整窗输出仍可能更新。该式是代码操作计数，不是耗时模型或FPS估计。

最终caster、接收者及快照输出各分配不可变HB/临时renderer；Native现按共享caster代际复用导入；一般接收矩阵变化不再分配/导入新图，超过预算的聚合与中断快照仍有新输出。只做shader对象缓存或少数采样，不能消除这些分配、导入和输出交接。

## 与已分析Shared实现的差别

[20261001固件静态结果](full-stage-native-occlusion.md#局部羽化的实际渲染链)是：来源组生成共享低分辨率羽化层，GPU framegraph组织扩边/模糊，receiver最终材质按世界投影采样。当前应用虽然复用了轮廓和权重，但用多个独立HardwareBufferRenderer加CPU完成往返组织pass，并在窗口内容输出前烘焙效果；这是渲染组织层面的差别。旧固件结果不能冒充当前20261030设备上的实时调度或FPS，也没有证明原生内部完全没有离屏pass、同步或额外拷贝。

| 仅发生的变化 | 目标承载方式 | 当前额外工作 |
|---|---|---|
| 整窗透明度 | Stage可见叶的opacity状态，内容纹理不更新 | Linux正文及Host可见叶均已使用Stage opacity |
| 新旧遮罩混合进度 | 最终材质uniform，保留新旧纹理 | Host/控制叶继续输出Surface；Linux从内容FBO再blit/swap |
| 接收者位置/朝向 | 更新投影矩阵，复用共享caster | 一般路径Linux只更新矩阵，Host复用内容记录；二者仍重新输出Surface |
| 来源轮廓变化 | GPU图更新该caster，最终消费者共享结果 | 多个独立pass完成回调/fence，之后仍有接收烘焙及整批发布 |

## 修改主线与准入

第一步先闭合P6-050的最终材质可行性。锁定6.1.9公开制品确有VideoMaterial.attachShaderGraphMaterial及ShaderGraphMaterial纹理/矩阵参数；不能继续说完全没有自定义视频材质入口。但SurfaceRenderTexture不是TextureResource，尚未闭合共享FP16遮罩以纯GPU方式成为Graph采样输入、视频外部纹理和mask同时使用、排序/alpha/跨Surface generation恢复的支持链。TextureResource.create(Bitmap)的存在不证明零读回或零CPU上传；不能用这条未验路径承诺原生直出。对应在线方法页本轮未取得，公开签名来自精确6.1.9制品；这项不调用私有ABI，也不直接创建Editor资产或宣称已实现。

能在最终Stage材质消费效果时，内容静止后的羽化变化只更新共享纹理/矩阵/blend/opacity，避免为了改alpha再生产整张内容Surface。正文与已有Surface保持，Linux内容FBO及Host捕获只随真实内容更新；这才有条件消除当前额外整窗效果输出。若公开GPU纹理接入尚不能闭合，则先做下面可独立实施的过渡优化，并明确整窗输出成本仍在，不能把过渡方案称为原生合成等效。

P6-047已实施Host内容与效果失效分离：保留原Compose宿主及原drawWithContent真实内容捕获，不增加嵌套View或从任意回调重画业务树；持久内容记录只在真实内容/尺寸改变时更新，单独效果状态由已有Main显示循环消费。效果帧不得再次layer.record(drawContent)。GPU合成仍由正确线程执行，先不声称能同时去掉整窗HWUI输出。纯整窗alpha优先归最终可见叶opacity，避免重复相乘；旧透明回归和原生崩溃要求严格管理持有的GraphicsLayer/子节点生命周期，不能退回跨线程共享。

P6-052已让Linux最终blit直接消费共享caster及投影参数，去掉一般路径的接收者raster烘焙。版本化接口携带来源资源代际、目标SurfaceHandle/尺寸、当前/旧来源集合、完整矩阵及blend；同一存活来源纹理跨接收者/新旧态复用导入，单独矩阵/进度更新不新建HB/EGLImage。保留当前内容FBO，当前固定使用六个遮罩采样器加正文一个，低于GLES最低八单元预算；每侧超过三个来源时走原完整GPU聚合，不丢caster或像素读回。此项减少中转，若最终效果仍进输出Surface则整窗blit仍存在。

P6-048将caster的GPU依赖纳入一次有序图/同一命令流，完成后发布最终结果，减少逐pass的CPU回传和临时renderer；不能把当前四次await粗暴改成只等最后一次，因为当前API/跨缓冲采样没有提供已证明的前序GPU依赖。选择RenderEffect图或Native GLES生产者前，分别核实实际中间落地、采样坐标/精度、AHB渲染与最终fence合同；不把多tap shader递归嵌套导致采样量相乘。

P6-053已将纯效果提交改为Stage消息驱动、Calloop本批idle合并，去掉独立16ms效果timer等待；Guest frame callback节流、隐藏/后台策略保持。整批关系决策可作为一致快照，GPU资源只更新改变的caster；不能让无关接收者的GPU烘焙拖住全部效果发布。始终只保留最新有效请求，保持主体优先级、目标代际和旧图像寿命，不增加历史帧积压。

真实命中几何P6-045仍是Main热路径，应独立优化，但不能用停止更新碰撞、近似填补孔洞、点击后改派目标或把透明mask当碰撞体来换速度。当前不把它写成已量化的主因，也不再无依据逐帧生成多个凸体。

## 结构验收

- 内容静止、只改羽化/混合/alpha时，Host内容录制计数不增加；最终材质路线下内容Surface生产计数也不应随效果增加。真实动画、滚动、TextureView及最终resize首帧仍逐源更新，不能以漏帧换取计数下降。
- caster未变、只移动接收者时，共享caster版本保持；Linux无需新增接收者HB/EGLImage，只推进投影及最终效果。新旧关系过渡和多个来源仍完整，资源释放晚于所有真实消费者。
- GPU图正确表达前序依赖，最终发布有真实完成依据；同步和线程修复不得撤回。请求/发布/呈现帧号可用于后续区分遮罩陈旧和姿态停顿，不能用固定30帧活跃窗口当成已达到显示刷新率。
- 同一窗口及其全部附属组件复用同一组关系；鼠标仍落到实际高优先级平面。回归检查由用户按原操作手动进行，本轮不采集设备运行证据。

实施任务以[专项TODO](../progress/phases/phase-6-rendering.md)为唯一清单。采样合并保留为局部优化，不作为本次全链路修改的主线或已证明收益；本批代码改变后的构建/仅安装与手测范围见[实施交付](device-validation-phase6.md#full-stage羽化链路分离与共享轮廓静态交付)，没有设备性能或像素验收结论。

## 已实施边界

Host保留原Compose宿主、真实drawWithContent与GraphicsLayer，源记录只走真实内容绘制及原显式GPU生产者请求；效果状态读取从源绘制观察中隔离，持久Source仅持有layer、复制的Density/方向和实际尺寸/ticket回调，不持有DrawScope或重入drawContent。Main队列在最终节点录制之前合并最新内容/效果请求，renderer当前root及真实commit规则保持，清理取消未提交请求。整窗opacity独立于局部DstOut，不重复乘入像素。

ModelFeatherMask持有去重来源图像引用，当前/旧态及在途评估分别配对retain/close，聚合raster另有所有权；相同描述释放新租约并复用旧态，状态使用引用相等策略避免结构相等导致旧对象未替换。JNI在发送前取得原生HB引用；Native缓存只持弱索引，实际消费者保留强引用，消失后资源可退役。缓存标识为进程内单调代际，不使用指针/日志/临时PICO ID。

Linux直接采样使用与AGSL一致的z>0.00001、单位方形边界、行向量透视变换及1-product(1-r)并集，再按原blend混合新旧态并共同衰减预乘RGB/alpha；不改关系判断、扩边核、模糊曲线或720ms过渡。去掉256×224接收栅格后的额外重采样，细微边缘数值差异须用户目视确认，不能称逐像素相同。GL单元1～6绑定及active状态完整恢复；只对真实内容帧确认首帧/尺寸，不让效果重放触发Guest frame callback或configure确认。

本批尚未实现最终Stage ShaderGraph遮罩接入、四pass GPU图串联或整批关系发布拆分，因此整窗输出和逐pass真实fence仍存在。静态构建通过不证明卡顿已解决或达到Shared；后续对照由用户手动打开控制面板的两个动画窗口，启动仍不自动弹窗。


## 2026-11-05运行定位与修复

用户明确授权Debug真机动态诊断和自主修复，复现为首页惯性移动在无遮挡时顺滑、控制面板产生羽化时卡顿。原30秒Trace记录616次ss.hit.mesh_upload，累计4084.068ms，最长14.955ms；其中Sleeping约3753.448ms、Running约304.789ms。759278686376ns的上传处在29.958ms主帧内，初始Binder事务仅0.049ms，服务端0.018ms即回；Main随后Sleeping13.981ms，Spatial_Main在下一空间帧异步回调App Binder线程，再唤醒Main。证据支持应用同步等待跨帧资源完成，不支持把全部等待归咎于Binder服务拥堵或GPU模糊。

修复保留原投影和差集，将剩余凸片扇形三角化，每个三角形以最长边高拆成两个直角三角形；共享一个六顶点凸三棱柱，成员私有叶池使用正缩放、旋转和平移精确覆盖。只在Scene初始化上传和构造一次原型，不再拖动时上传网格。叶UUID归一到同一注册主体后沿原事件运输，射线物理落点不改，也不从B回调改派A；失活、注销和关闭释放叶池及共享资源。2项主机几何测试覆盖2000组随机三角形的面积/边界和退化输入；初轮回放294次、后续522次窗口主体射线检查均零差错，范围不等于所有附件/实体手势验收。

初轮修复已消除运行期上传，但用户报告周期性卡顿。后续Trace将慢帧定位至Recomposer与Attachment measure/layout/draw：先将chromeVisible改为派生布尔状态，整工作区重组降至9次，但9次显隐切换仍产生74～91ms慢帧。进一步移除ModelWindowLayout的chromeVisible读依赖，将已固定挂载标题条的可见性移至Stage tick，在同步可见叶/碰撞前更新；逐帧opacity、显隐曲线、命中优先级及羽化刷新规则保持。最终量测与限制见[真机记录](device-validation-phase6.md#full-stage羽化动态定位与命中池修复)。

官方依据为SDK6.1.9的[低顶点凸网格](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs.resource/-shape-resource/-companion/create-convex-mesh.html)、[Transform正缩放与旋转](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-transform-component/index.html)及Android[收窄状态读取](https://developer.android.com/develop/ui/compose/performance/bestpractices)。官方API证明方案边界，耗时与异步回调判断来自本轮真机，不据此断言SDK内部上传线程或GPU执行唯一原因。
