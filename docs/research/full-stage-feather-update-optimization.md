# Full Stage遮挡羽化更新优化

用户验收：2026-11-05，用户在最新修复版实测后确认“不再卡顿”；确认范围为本次羽化更新导致的拖动停顿和周期性卡顿，不扩展为原生Shared等效或全部性能Gate通过。

更新：2026-11-05；所属P6-039及P6-043/044/045/048。用户确认放大后的Host/Linux内容动画和普通移动流畅，交叠羽化变化时卡顿。此前组合优化导致全部效果消失，已撤回；用户最新要求完成会话推送后继续优化，反馈羽化刷新与交叠拖动仍远低于Shared流畅度。程序对象复用版获用户反馈仍卡顿；当前保留该项及已交付的纵横采样合并；用户进一步要求复核完整渲染链，当前已按[全链路审查](full-stage-feather-pipeline-review.md)实施Host正文/效果分离、Linux共享caster直接采样及消息批次呈现，用户复验原卡顿仍未解决；不恢复旧组合改动。

最新排查顺序见[用户复验后的瓶颈排序](full-stage-feather-pipeline-review.md#用户复验后的瓶颈排序)：Main命中网格/投影、最终整窗局部合成同步、后台遮罩生产分别处理，不把四pass等待直接算作Main阻塞。

## 渲染链路实施

Host效果帧复用原正文GraphicsLayer，Main最新待请求在最终RenderNode录制之前合并，整体alpha转为独立可见叶opacity；原Compose/输入/真实内容捕获不重建。Linux一般路径使用v5共享FP16 caster与投影矩阵，Native按代际复用EGLImage，省去每接收者烘焙；新/旧态每侧超过三个来源时完整GPU聚合，不卡掉来源。效果在Stage遮挡推进后发送，Calloop本批idle只呈现每窗最新状态，不再等待独立16ms效果timer；Guest节流保持。

来源图像由视觉新旧态和在途评估分别持有，JNI先取HB原生引用，弱纹理缓存不延长组寿命。局部羽化仍有整窗输出，四pass/fence及整批关系发布未改；最终Stage材质公开GPU遮罩接入未闭合。详见[全链路审查](full-stage-feather-pipeline-review.md#已实施边界)及[交付](device-validation-phase6.md#full-stage羽化链路分离与共享轮廓静态交付)。

## 当前有效实现

ModelContourRenderer按实际接收者key持有一个ModelMaskShader，过渡快照单独持有一个；沿用ModelMaskShader既有最多8种来源数量组合的程序缓存。GPU接收者每次重绘不再新建整个程序owner及相同AGSL源码，prune与关闭时清理对应缓存，未额外延长无交叠成员寿命。Host正文和控制叶原有shader持有方式不变。

ModelMaskShader类、AGSL文本、尺寸/erase/blend、所有纹理与九项矩阵的全量绑定源码逐字保持。没有新增按图像或矩阵跳过uniform的缓存，没有改变BitmapShader过滤方式或用HardwareBuffer身份判断像素相同；每次shader调用仍完整写入当次输入。原单串行队列、每pass真实fence等待、图像引用计数、immutable输出和inFlight关闭顺序保持，不增加线程或重用在用输出缓冲。

本采样优化未修改ModelOcclusion、ModelHitPlanes、ModelControlVisual及ModelOcclusionProjection，不包含布局跳过、投影缓存或矩形碰撞快路。原主体优先级、组内排除、35%/30%滞回、0.5目标、720ms过渡、256×224 FP16轮廓、十二方向扩边、43tap模糊及显示帧/30帧活跃窗口保持。

## 等价模糊采样

ModelFeatherBlurKernel保留原22个对称系数，覆盖中心及±1～±21共43个位置，纵横两pass和横向pow(R,2.5)保持。对同侧相邻位置a、b，以W=wa+wb、t=(a×wa+b×wb)/W做一次线性采样，得到原两项的加权和；中心和±21尾项单独保留。仅两个位置都在纹理内时合并，边缘沿原逐点零填充，不用CLAMP复制边缘像素替代原规则。模糊输入显式LINEAR，源轮廓和十二方向扩边仍使用NEAREST。

非边界像素每方向有20个配对采样加中心/尾项3个调用，由43次变为23次；减少的是采样调用和重复算术，硬件仍读取相邻纹素，不能等同于带宽或整帧耗时下降同样比例。系数和半径不变，理想实数计算下R核相同，FP16和插值舍入允许微小数值差异，不能宣称逐位一致。

源轮廓及扩边仍保留G深度搜索；模糊后的图像只经ModelMaskShader的.r进入Host/控制叶和Linux接收raster，后续不读取G，故仅本项目两个模糊pass移除无用G加权及有效样本计数。不是断言原生系统深度通道无用，也不改变扩边占据/深度判定、接收投影或Linux协议。

ModelMaskShader全类、扩边生成及fence/图像所有权路径与本批前逐字一致；投影、触发、命中及控制叶代码保持。系数重建及边缘信号的回归规格仅编译，未执行；实际导出shader经主机Skia144.1 RuntimeEffect静态编译，无GPU绘制，目标设备驱动、像素及收益待用户确认，见[模糊采样交付](device-validation-phase6.md#full-stage羽化模糊合并采样静态交付)。

## 静态分析与未证明项

交叠变化同时触发主线程真实命中差集和碰撞资源替换、来源轮廓扩边/模糊、Linux接收遮罩投影、Host/控制叶最终合成。原receiver每次创建ModelMaskShader使其跨更新程序缓存无效，这是上一批消除的重复工作，用户反馈尚不足以解决卡顿；GPU pass同队列fence等待、复杂命中网格及Host重复录制仍存在，没有设备耗时证据能量化各项占比或判定唯一瓶颈。

此前失败版同时修改缓存、评估跳过、GPU完成调度和命中表示，尚不能判定具体失效环节；不以触发/模糊数学未变或编译成功推断运行行为等价。当前保留程序owner复用和全量绑定，本批只进一步改变模糊采样。修正入口清理线程及Host共享节点UI线程归属的已交付基线保持，持续稳定仍待用户复验。

## 后续实施顺序

最新[全链路审查](full-stage-feather-pipeline-review.md)确认需要优先改变效果承载：P6-050最终Stage材质准入、P6-047 Host正文/效果分离、P6-052 Linux共享caster消费、P6-048 GPU依赖及P6-053显示时钟。正文静止也更新整窗Surface的结构成本不会因采样减少而消失；本节采样合并仅为已交付局部优化，不作为后续主线。

每批只实施一类可独立撤回的机制，并完成静态检查、Debug构建及保留数据--no-launch安装，实际效果由用户手动确认。本批先确认原半透明、局部羽化范围及生成/消失动画保持，尤其纹理四边与角落，再比较持续拖动的响应变化；不能仅凭采样调用减少声称达到Shared流畅度。

主线程部分命中网格创建/退役及成对投影仍需优化；[PICO6.1.9 static mesh](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs.resource/-shape-resource/-companion/create-static-mesh.html)不宜动态物体，但[convex mesh](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs.resource/-shape-resource/-companion/create-convex-mesh.html)创建本身也昂贵，不能无证据把逐帧一个mesh改为多个凸体。本批没有更换命中表示；后续分别评估GPU pass完成往返、接收输出资源及正文/效果分离。任何几何快路必须与原截面等价，不能近似扩大/缩小鼠标可点击区域；GPU方案必须保留真实完成依赖，不覆盖仍被渲染器使用的像素。触发、透明度、范围和刷新节奏保持，不降频或删fence等待冒充优化。

## 资料与交付

锁定Android API36及PICO Spatial SDK BOM6.1.9；官方[BitmapShader线性过滤](https://developer.android.com/reference/android/graphics/BitmapShader#FILTER_MODE_LINEAR)及[RuntimeShader](https://developer.android.com/reference/android/graphics/RuntimeShader)用于核对程序对象和uniform更新，[HardwareRenderer](https://developer.android.com/reference/android/graphics/HardwareRenderer)用于核对提交及RenderThread同步。公开接口不证明实际性能收益，原生内部pass数量与固定FPS不作为已知。

旧组合失败与撤回见[既有记录](device-validation-phase6.md#full-stage遮挡羽化更新优化静态交付)，本批摘要及安装见[独立程序复用交付](device-validation-phase6.md#full-stage羽化接收程序独立复用静态交付)。未自行启动、开窗、注入、截图、采样或执行测试，Release不在范围；羽化卡顿、持续稳定和效果保持仍待用户手测。


## 动态定位后的当前实现

2026-11-05获权真机Trace已将主要应用侧长停顿定位至同步命中网格上传及标题条显隐的整组Attachment布局；改为共享精确碰撞实例和Stage帧显隐，未降低羽化触发/刷新频率、核半径或过渡曲线。最终30秒Main平均6.420ms、峰24.237ms，7/2154帧超预算，522次主体射线零差错，原显隐周期70～90ms帧未再现；后台遮罩迟滞、实体体验及长稳仍开放，详见[证据与限制](device-validation-phase6.md#full-stage羽化动态定位与命中池修复)，不再仅凭静态排名或采样数推断主瓶颈。
