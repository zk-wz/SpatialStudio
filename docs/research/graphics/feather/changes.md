# 路径比较、实施与定位

[Full Stage羽化全链路审查](README.md)

## 与已分析Shared实现的差别

[20261001固件静态结果](../full-stage-native-occlusion.md#局部羽化的实际渲染链)是：来源组生成共享低分辨率羽化层，GPU framegraph组织扩边/模糊，receiver最终材质按世界投影采样。当前应用虽然复用了轮廓和权重，但用多个独立HardwareBufferRenderer加CPU完成往返组织pass，并在窗口内容输出前烘焙效果；这是渲染组织层面的差别。旧固件结果不能冒充当前20261030设备上的实时调度或FPS，也没有证明原生内部完全没有离屏pass、同步或额外拷贝。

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

实施任务以[专项TODO](../../../work/rendering.md)为唯一清单。采样合并保留为局部优化，不作为本次全链路修改的主线或已证明收益；本批代码改变后的构建/仅安装与手测范围见[实施交付](../../../evidence/scene/feather.md#full-stage羽化链路分离与共享轮廓静态交付)，没有设备性能或像素验收结论。

## 已实施边界

Host保留原Compose宿主、真实drawWithContent与GraphicsLayer，源记录只走真实内容绘制及原显式GPU生产者请求；效果状态读取从源绘制观察中隔离，持久Source仅持有layer、复制的Density/方向和实际尺寸/ticket回调，不持有DrawScope或重入drawContent。Main队列在最终节点录制之前合并最新内容/效果请求，renderer当前root及真实commit规则保持，清理取消未提交请求。整窗opacity独立于局部DstOut，不重复乘入像素。

ModelFeatherMask持有去重来源图像引用，当前/旧态及在途评估分别配对retain/close，聚合raster另有所有权；相同描述释放新租约并复用旧态，状态使用引用相等策略避免结构相等导致旧对象未替换。JNI在发送前取得原生HB引用；Native缓存只持弱索引，实际消费者保留强引用，消失后资源可退役。缓存标识为进程内单调代际，不使用指针/日志/临时PICO ID。

Linux直接采样使用与AGSL一致的z>0.00001、单位方形边界、行向量透视变换及1-product(1-r)并集，再按原blend混合新旧态并共同衰减预乘RGB/alpha；不改关系判断、扩边核、模糊曲线或720ms过渡。去掉256×224接收栅格后的额外重采样，细微边缘数值差异须用户目视确认，不能称逐像素相同。GL单元1～6绑定及active状态完整恢复；只对真实内容帧确认首帧/尺寸，不让效果重放触发Guest frame callback或configure确认。

本批尚未实现最终Stage ShaderGraph遮罩接入、四pass GPU图串联或整批关系发布拆分，因此整窗输出和逐pass真实fence仍存在。静态构建通过不证明卡顿已解决或达到Shared；后续对照由用户手动打开控制面板的两个动画窗口，启动仍不自动弹窗。


## 2026-11-05运行定位与修复

用户明确授权Debug真机动态诊断和自主修复，复现为首页惯性移动在无遮挡时顺滑、控制面板产生羽化时卡顿。原30秒Trace记录616次ss.hit.mesh_upload，累计4084.068ms，最长14.955ms；其中Sleeping约3753.448ms、Running约304.789ms。759278686376ns的上传处在29.958ms主帧内，初始Binder事务仅0.049ms，服务端0.018ms即回；Main随后Sleeping13.981ms，Spatial_Main在下一空间帧异步回调App Binder线程，再唤醒Main。证据支持应用同步等待跨帧资源完成，不支持把全部等待归咎于Binder服务拥堵或GPU模糊。

修复保留原投影和差集，将剩余凸片扇形三角化，每个三角形以最长边高拆成两个直角三角形；共享一个六顶点凸三棱柱，成员私有叶池使用正缩放、旋转和平移精确覆盖。只在Scene初始化上传和构造一次原型，不再拖动时上传网格。叶UUID归一到同一注册主体后沿原事件运输，射线物理落点不改，也不从B回调改派A；失活、注销和关闭释放叶池及共享资源。2项主机几何测试覆盖2000组随机三角形的面积/边界和退化输入；初轮回放294次、后续522次窗口主体射线检查均零差错，范围不等于所有附件/实体手势验收。

初轮修复已消除运行期上传，但用户报告周期性卡顿。后续Trace将慢帧定位至Recomposer与Attachment measure/layout/draw：先将chromeVisible改为派生布尔状态，整工作区重组降至9次，但9次显隐切换仍产生74～91ms慢帧。进一步移除ModelWindowLayout的chromeVisible读依赖，将已固定挂载标题条的可见性移至Stage tick，在同步可见叶/碰撞前更新；逐帧opacity、显隐曲线、命中优先级及羽化刷新规则保持。最终量测与限制见[真机记录](../../../evidence/scene/feather.md#full-stage羽化动态定位与命中池修复)。

官方依据为SDK6.1.9的[低顶点凸网格](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs.resource/-shape-resource/-companion/create-convex-mesh.html)、[Transform正缩放与旋转](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-transform-component/index.html)及Android[收窄状态读取](https://developer.android.com/develop/ui/compose/performance/bestpractices)。官方API证明方案边界，耗时与异步回调判断来自本轮真机，不据此断言SDK内部上传线程或GPU执行唯一原因。


## 新窗口首次羽化的初始化成本

2026-11-05，用户补充：少数应用窗口第一次产生羽化时仍有轻微停顿，随后持续羽化和拖动顺滑。该事实缩小了当前已验收范围：连续更新的卡顿已修复，首次使用的帧预算尚未闭合。现阶段仅静态核对当前SDK6.1.9及已提交方案，未采集新窗口首用Trace，不能把下列候选直接写成已确认根因。

现有路线可以继续承载精确遮挡、整组羽化及快速响应；共享原型和稳态复用已经移除了反复上传网格与整组布局的两条长停顿路径。但复用从首个实例建立后才成立，当前代码没有保证每个新窗口第一次羽化也不创建资源。

| 范围 | 源码可确认的首次工作 | 尚不能据此断定 |
|---|---|---|
| Scene共享碰撞原型 | ModelHitPlanes构造时已创建一次三棱柱Mesh/Shape | 新应用窗口首次羽化不应再按原逐帧网格上传解释；不能把同一原型重复预建当作修复 |
| 每个成员的命中叶池 | 成员leaves仍按需增长，现增加Scene共享16叶备用池；空闲显示帧每帧补1个，首次部分区域优先取池内已建Entity/组件，分配后的叶保持成员身份，失活/注销销毁 | 共享备用未补齐或精确差集超过容量时仍会按需扩容；不删减几何或限制实际使用量 |
| 每个接收者的遮罩程序 | ModelMaskShader按来源数量保留最多8种组合，空闲预建单来源进入、退出及交叉过渡3种常用程序，各owner独立持有 | 程序实例创建不等于已完成真实GPU绘制预热，也不能断定每个新窗口都发生驱动编译未命中 |
| 遮罩与最终合成 | Scene共享四pass分空闲请求准备；Host按已有真实尺寸在原目标准备saveLayer/DstOut；Linux新代际HB仍真实导入EGLImage，已持有本context时保留当前Surface | Scene首用、每窗口首用、新来源组合和新图像代际不同，不能全部算作只发生一次的冷启动；不能把后台总延迟直接加到Main |

本轮用户撤回一次动态采集许可，改为直接按静态候选实施，不新增Trace采集或主动运行。实现归于原P6-045/P6-048/P6-049：碰撞叶共享备用上限16，精确差集超出备用仍正常扩容，已分配叶终生绑定所属成员并在退役时销毁，避免迟到原生输入在跨主体回收后误投；深度占用RuntimeShader移到串行renderer内复用，不再逐轮廓重新构造；共享遮罩准备每请求只提交source、expand、V或H中的一个真实GPU pass，并保留原fence。若已有真实caster结果，直接持有其不可变图像而不重跑准备。真实caster改写scratch时重置未完成准备链，防止跨帧继续读取已被覆盖的输入；每步沿用新Bitmap身份，避免图像缓存复用旧像素。

准备使用原遮挡evaluation的同一个在途Job；真实结果先发布，之后才在仍空闲时执行一个准备pass。仅使用单线程executor不足以防止等待fence的协程交错，本轮不另起共享scratch任务。Host各目标最多提交3次中性绘制，覆盖单来源当前/旧态及二者混合；源是原业务捕获的真实GraphicsLayer，目标是原已显示且真实首帧提交完成的Surface，所有录制、提交和节点退役仍在Main。中性样本投影第三行为0，沿现有z>0.00001分支恒得擦除量0，不向遮挡注册表或Linux发送，不触发业务onCommit/首帧就绪，不清除appliedEffect。目标有待绘制、隐藏、尚未提交或正显示实际羽化时跳过；每目标最多一项准备提交等待真实commit，不建立重试循环。Shader预建最多3种、GPU准备最多3次，罕见多来源变体仍正常按需处理。

调度复用既有Stage tick，每显示帧最多取一个碰撞补池、共享遮罩准备请求或Host准备单元；进入尚未就绪、切换/暂停、按下捕获、拖动、释放惯性、缩放、标题条动画以及羽化/整窗淡化未结束时停止追加。已提交的单个GPU pass不强行中止，结束后再调度真实更新；不在Main等待fence。可选准备异常只记录一次并停止相应准备，实际羽化评估仍保留原错误处理；准备完成不作为显示/交互的前置条件。共享额外成品最多一张256×224 FP16约448KiB，已有caster可共享其租约；三张scratch仍为原三张，Scene关闭后释放。没有额外窗口、Surface、渲染context、像素回读或启动Debug对照窗。

Linux遮罩导入先用Smithay0.7的EGLContext.is_current核对当前线程是否已持有同一个context，已有窗口/pbuffer Surface时不再次eglMakeCurrent到pbuffer，未持有才回原锚点；代际缓存、GL绑定恢复和真实EGLImage导入保持。原生rounded_blit程序已在EglBackend构造时编译，未添加第二套预导入或伪遮罩状态。这里减少可确认的冗余Surface切换，不能据静态代码断定导入耗时占比。

准备必须有资源上限并可取消：不为所有窗口/附件一次性预建大量碰撞叶或所有shader组合，不把GPU工作集中到新窗出现的同一帧；超出常用容量继续保持精确命中，不能丢弃形状或冻结命中换速度。Entity/Transform操作仍遵守SDK6.1.9的[MainThread约束](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-transform-component/index.html)，共享Compose节点仍保留Main所有权。Android [HardwareRenderer](https://developer.android.com/reference/android/graphics/HardwareRenderer)明确共享渲染线程，增加renderer实例不能提供独立GPU提交线程；[RuntimeShader构造](https://developer.android.com/reference/android/graphics/RuntimeShader#RuntimeShader(java.lang.String))也没有承诺构造完成后首绘无开销。中文llms索引本次访问失败，按锁定6.1.9 API及本仓库源码判断，未使用其它版本接口替代。

本轮按静态修改、Debug构建及保留数据仅安装交付，不运行设备或主机测试。运行收益待用户比较新窗口第一次羽化、同窗后续羽化及下一个新窗口首用，并检查遮挡响应与旧版一致；已有30秒稳态回放不替代首用证据。窗口一创建就立即重叠、备用池尚未完成、罕见多来源组合及真实HB导入仍可能出现未提前完成的工作，不能承诺所有应用首次触发均零停顿。

---

[上一节：羽化链路、阻塞与资源边界](pipeline.md)
