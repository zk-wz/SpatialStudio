# 羽化链路、阻塞与资源边界

[Full Stage羽化全链路审查](README.md)

用户验收：2026-11-05，用户在最新修复版实测后确认“不再卡顿”；确认范围为本次羽化更新导致的拖动停顿和周期性卡顿，不扩展为原生Shared等效或全部性能Gate通过。

更新：2026-11-05；P6-039、P6-045、P6-047、P6-048、P6-049、P6-050。范围为当前源码、SDK6.1.9、固件静态资料和本轮用户授权的Debug真机30秒Perfetto；实际摘要、用例、修复与限制见[运行记录](../../../evidence/scene/feather.md#full-stage羽化动态定位与命中池修复)。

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
| Main显示帧 | 同一tick更新拖动位置，再更新hitPlanes，最后推进occlusion；部分命中区沿原投影裁剪后使用Scene共享凸三棱柱及成员碰撞叶池，变化时只更新叶Transform；原每变一次便上传MeshResource的路径已由真机Trace确认阻塞Main并替换。它与拖动共用Main，但不是视觉羽化算法自身 | [ImmersiveScene](../../../../SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/immersive/ImmersiveScene.kt)、[ModelHitPlanes](../../../../SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/immersive/ModelHitPlanes.kt) |
| 遮挡事务 | 只有一项在途评估；收集所有活跃成员，后台逐组生成caster、Linux接收raster及中断快照，整批返回后才发布。某个慢接收者会推迟本批其它成员状态，不是各窗口独立完成即显示 | [ModelOcclusionRegistry.tick/evaluate](../../../../SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/immersive/ModelOcclusion.kt) |
| GPU生成 | caster未命中缓存时明确提交源轮廓、扩边、V/H；每步等待回调和真实fence后才继续。最终caster、接收者raster、过渡快照使用新不可变HB及临时HardwareBufferRenderer，三张scratch才是复用目标 | [ModelContourRenderer](../../../../SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/immersive/ModelContourMask.kt) |
| Host正文/附件 | drawWithContent只记录正文；效果提供器在Stage帧读取，初次捕获通过withoutReadObservation读取，效果不使正文draw失效。最新请求先合并再录制最终RenderNode，局部羽化仍用整窗离屏DstOut；整体alpha由独立可见叶opacity承担 | [ModelHostedSurface](../../../../SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/immersive/ModelHostedSurface.kt)、[modelOcclusionLayer](../../../../SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/immersive/ModelRasterEffects.kt)、[ModelHostRaster.draw](../../../../SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/immersive/ModelHostRaster.kt) |
| Host线程归属 | 为修正共享Compose节点的跨线程风险，记录、提交和清理统一Main；这是正确性约束。syncAndDraw也位于Main，不能把提交队列有合并理解为Main不会等待；当前待帧合并已前移至最终RenderNode录制之前 | [ModelHostRaster.drain/Target.render](../../../../SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/immersive/ModelHostRaster.kt) |
| Linux接收中转 | v5携带共享caster代际、FP16 HB及行主序投影矩阵；每侧最多三个来源直接消费，超出时完整聚合为一个identity样本。中断快照同样作为identity样本；v4只保留兼容/清空入口 | [ModelOcclusionRegistry.evaluate](../../../../SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/immersive/ModelOcclusion.kt)、[ModelWindow.presentOcclusion](../../../../SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/immersive/ModelWindow.kt) |
| Linux导入/输出 | 按生产代际以弱缓存共享EGLImage纹理，窗口/当前/旧态持强引用；矩阵或blend更新不重新导入。效果帧继续repaint_content=false跳过内容合成，最终blit按透视投影/并集/混合采样共享caster后swap，Stage仍采样输出Surface | [set_feather_mask/render_tree](../../../../native/crates/host-renderer/src/backend_impl.rs)、[MaskTexture.import](../../../../native/crates/host-renderer/src/feather.rs)、[drive_timer](../../../../native/crates/wayland-core/src/state.rs) |
| 帧时钟 | Stage在occlusion.tick后发布本帧效果；Calloop控制消息批次只安排一次idle，取每窗口最新状态输出，取消16ms纯效果timer消费。Guest frame callback、后台/隐藏和内容节流不变；尚无头显时序收益测量 | [run.rs](../../../../native/crates/wayland-core/src/run.rs)、[FRAME_PACING_MS/drive_timer](../../../../native/crates/wayland-core/src/state.rs) |
| 控制叶 | 手柄/可见角标具有自己的HardwareRenderer/Surface；mask或blend改变时重新提交64×64画面，和遮罩评估共用executor。相同Frame会跳过，不能说每个隐藏控件都持续刷新；fence的CPU等待仍会占用它们的公共队列 | [ModelControlVisual](../../../../SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/immersive/ModelControlVisual.kt) |

这里的正文录制不等于业务Compose整树重组或重新布局；子RenderNode可能复用，但录制调用和整窗输出仍发生。目标尺寸不变时也不重建整套Surface/材质，不能把每次最终RenderNode创建混同为每次重建窗口。

## 阻塞与资源边界

Android的[HardwareRenderer.setSurface约束](https://developer.android.com/reference/android/graphics/HardwareRenderer#setSurface(android.view.Surface))明确渲染线程由多个renderer共享，自定义Surface消费者不能及时消费时可能阻塞所有HardwareRenderer。Host面板与控制叶的多个HardwareRenderer虽由不同Java对象发起，仍共享该渲染线程；离屏遮罩还与它们竞争GPU，HardwareBufferRenderer具体线程边界不在本轮推断。当前源码能证明存在多个提交和Surface交接；没有证据证明PICO Surface消费者已经阻塞、阻塞了多少毫秒，不能把该风险直接写成唯一根因。

[RenderNode线程规则](https://developer.android.com/reference/android/graphics/RenderNode)要求View节点归所属UI线程；不能为降低Main开销重新把共享Compose节点交工作线程，也不能删除fence或提前发布图像。正确做法是减少Main需要参与的内容录制/提交次数，并改变GPU依赖表达与最终效果承载。

设一次评估有C个缓存未命中的caster、R个超过直接采样预算需要聚合的Linux接收者、S个中断过渡快照，则当前显式离屏draw数为4C+R+S，每项经过原完成回调/fence路径；最终Host面板、控制叶及Linux输出呈现另计。C可能为0，R仍可能非0；纯渐变进度帧C/R/S都可为0，最终整窗输出仍可能更新。该式是代码操作计数，不是耗时模型或FPS估计。

最终caster、接收者及快照输出各分配不可变HB/临时renderer；Native现按共享caster代际复用导入；一般接收矩阵变化不再分配/导入新图，超过预算的聚合与中断快照仍有新输出。只做shader对象缓存或少数采样，不能消除这些分配、导入和输出交接。

---

[下一节：路径比较、实施与定位](changes.md)
