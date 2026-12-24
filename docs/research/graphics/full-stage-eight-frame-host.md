# Full Stage八米上限、随帧羽化与Host统一GPU呈现

[图形、羽化与性能](README.md)

> 更新：2026-11-03；P6-039；SDK BOM6.1.9。当前禁止Agent动态测试，按静态分析、Debug构建和保留数据安装后交用户手动测试；不启动应用，Android Release不在范围。

## 用户反馈与实施范围

用户要求最远拖放由11米改为8米，羽化按照系统节奏顺滑更新；报告首页、系统播放器等Host应用即使聚焦仍在相交处被截成透明，左侧操作按钮也可能消失。上述为用户提供事实，本轮没有自行复现。修改按公共呈现机制实施，没有按应用名称特判。

## 八米统一约束

ModelWindowLimits统一定义0.45～15米，鼠标拖动位置、按住柄的滚轮距离、手势径向增益、显示运动边界和距离尺寸补偿共用该值。旧Placement在首次取得有效观察点时若超过15米则收敛到边界；之后放定的窗口不会因为用户走动而自动跟随。新窗口按[Shared普通默认](../workspace/full-stage-initial-placement.md)沿有效HMD完整前向1.75m生成，初始大小基于自身像素尺寸及S(1.75)，距离尺寸使用[已恢复的WorldSpace窗口曲线](../workspace/full-stage-orbit-projection.md#距离尺寸补偿与固件证据边界)并按生成尺寸归一。

## 系统真正的更新节奏

静态制品libspatial.engine.so SHA-256为88727ce2028ff5df9ec892bc3a90c8ddc18b41445cc6cfd1bfed7615a0fe881f。主视图render在0x3077c74进入DepthAnalysisManager::render(0x2fd8e84)，0x2fd9074调用DepthEasingRenderer入口0x2fda9bc；有效mode3与caster列表下，进入0x2fe2b08的扩边、V/H模糊图，链路没有200ms门控。

GetDepthEasingRenderMode(0x2fd146c)在dirty、初始或状态变化时由0x2fd15bc将0x1e写入计数，之后每次视图prepare递减；因此变化后连续约30次视图更新走mode3，不是30ms，也不是固定5Hz。静止mode1复用遮罩；默认间隔标量0.5、特殊运动状态乘0.02有构造及指令依据，但其特定时间向量producer未完全闭合，不能据此冒称系统恒定2/60/72/90Hz。此前runtime约100ms的状态同步不是GPU羽化刷新率。

产品删除固定5Hz门限，以Stage的withFrameNanos请求最新结果，变更后保留30个显示帧的更新窗口；观察点位移超过1mm也触发失效。窗口位姿先更新，再采集遮挡快照。后台始终只有一项在途工作，帧间变化只合并为最新版本，不积压几十项任务。这里恢复的是调度结构，实际生成FPS取决于CPU/GPU及Android HardwareBufferRenderer提交耗时，未作真机帧率承诺。

caster模糊结果按占据轮廓复用：最终R只依赖正深度的有效轮廓，深度数值变化本身不会改变扩边或R模糊；对1/16纹素的轮廓key去除浮点噪声，轮廓真正变化才执行四次GPU pass。投影矩阵变化可只重做接收组合，接收图像和矩阵均未变化则复用组合缓冲，不重复JNI/EGL导入。接收缓冲有引用计数，缓存和已发布视觉状态分别持有所有权；最高主体清罩不能提前关闭另一方正在使用的HB。

二维裁剪增加精确的全外/全内快速判断，无交集时不分配裁剪数组，完整覆盖复用常量矩形；多来源面积中已有完整覆盖时不再扫并集网格。没有增加碰撞网格、CPU逐像素遮罩、CPU读回或未变Guest内容合成。

## 截断链路的核实结果

SDK ignoreFeathering的实际系统消费者为eal.fully IgnoreFeatheringSystem::OnUpdateScene(0x3bb24e8)，它调用RenderableManager::setDisableAsDepthEasingReceiver(0x45e5990)。这只是豁免系统羽化接收，不能等同MaterialInstance::setDepthCulling(0x2ea6788)或RenderGroupManager::setIsIgnoreDepthOverride(0x332bc78)。此前只设置ignoreFeathering并没有闭合深度覆盖路径，不能继续宣称该旗标已解决截断。

ViewLink还在业务Compose外创建FrameLayout，并在其RenderNode上绑定SPATIAL_ATTACHMENT/UUID；此前设置的后代GraphicsLayer不保证覆盖这层。AttachmentPanelComponent及foundation版本只传宽高、对齐及UUID，没有Host深度开关；通过标准View API取得并修改该外根RenderNode的路径也未闭合。blurredCulling对应独立BlurCullFace，不能当深度开关试改。没有新增隐藏Android字段反射、JNI私有成员访问、全Activity裁剪关闭或固件ABI调用。

左侧操作面板与Host正文同属AttachmentPanel显示链，因此纳入同一修订。SDK GestureHelper先验证实体并执行TargetEntity过滤；普通Host DOWN不会直接穿过Linux detector变成未知目标，不把“点击Host被误清焦点”写成已证明根因。WindowModelActions目前仍随真实场景focus挂载，未借本轮修改无证据改变聚焦规则。

本轮静态复核另读取libspatial.eal.fully.so、SDK6.1.9 core/ui声明及固件pico-ext-framework字节码，并新提取libhwui.so核对导出/属性。原始制品、字节码和反汇编只留tmp，不入Git；结论是独立摘要，不将字符串未命中当作所有内部路径都不存在的证明。

## Host正文与附件的统一GPU显示

ModelHostRaster把业务GraphicsLayer绘制记录到硬件RenderNode，由[HardwareRenderer](https://developer.android.com/reference/android/graphics/HardwareRenderer)向SurfaceRenderTexture的Surface提交，Stage独立VideoMaterial显示。记录和回放保持GPU指令路径，没有CPU读回；原业务组合和SDK布局/输入保留，不重复解码或创建PICO源窗口。当前可见路径恢复及未验边界见[帧管线](frames/README.md)。

原AttachmentPanel保留尺寸、布局及真实二维组件命中，原代理命中停用，实际Stage碰撞几何决定目标；真实业务内容在原Compose宿主的drawWithContent中记录到GraphicsLayer，原显示出口不重复绘制彩色画面。可见VideoMaterial实体独立挂在Stage owner下，按SDK面板的完整位置、旋转与轴尺度同步，不作为AttachmentPanel的子渲染组，避免再次继承其显示裁剪。只写变化的位姿字段；隐藏、最小化、退出、重挂载和关闭同步显隐/解绑，未设置SDK碰撞组件或调用performClick。

全部family的正文、左右面板、关闭/最小化等所有可见Host叶与Linux内容均关闭深度测试及写入，环境通过背景绘制组参考排序；创建和Surface重建不按焦点恢复深度测试，背景顺序的最新修订及未验边界见[环境层序](../environment/full-stage-environment-layering.md)。窗口间保留原层序、同组不互遮挡以及自管投影羽化。旧的SDK6.1.9 internal ignoreFeathering适配器已移除，不再把内部旗标当作深度开关。

Host原生尺寸帧确认改为对应Surface实际frame-commit回调，并继续校验目标实例、内容revision、ticket及宽高；不能以空的Stage ViewRoot硬件帧冒充彩色正文完成。UI编辑、焦点、AndroidView和播放器TextureView仍来自同一个业务组合，缩放只按最终像素预算重配显示目标，不重启播放器解码或改变Guest buffer。

Host沿原业务绘制捕获，主线程记录最终RenderNode，提交及清理也归同一Main Handler；每面板一项执行/一项最新待帧，尺寸旧目标至少保留两个Stage显示帧。关闭停止提交，Main依次销毁renderer、释放当前根、Surface及SDK资源，不再将共享Compose节点树交给Host工作线程。线程修正及原生绘制崩溃边界见[当前修订](../../evidence/scene/comparison.md#full-stage持续使用后原生绘制崩溃静态修订)；动画覆盖、重复录制和实际等待成本仍开放，不宣称性能改善。

## 开销与待验证边界

新增每个可见Host面板一个GPU呈现目标，只在实际UI绘制失效时提交；尺寸不变不重新分配。RGBA8每缓冲约4×宽×高字节，1920×1080约7.91MiB，实际缓冲数由SDK/BufferQueue决定；真实栅格仍受现有Stage像素预算约束，不能拿物理尺寸无限扩大缓冲。尺寸过渡有两个显示帧的旧目标暂存。此路线增加一次离屏GPU绘制和材质采样，没有声称零开销，未测GPU耗时、内存高水位或热预算。

标准HardwareRenderer/Compose图层能力、统一材质和现有控件GPU路径提供静态依据，但整幅Host UI、TextureView视频、3D hover、透明输入区域、像素方向与最终缩放帧交接仍需本版用户验证。真实PICO FOV/系统投影未知的边界保持，不把随显示帧请求等同于实测达到了系统帧率，也不把迁移完成写成截断已解决。

## 静态交付与用户手测

Debug assembleDebug、checkModuleBoundaries、39项JNI导出及compileDebugUnitTestKotlin均通过；SpatialUI样式0错误/0警告、TODO203项与diff静态检查通过。最终APK SHA-256为`52a49cb5f04b93f6d7231aecdf6a34480f43bbc04f41631f711e9811c1116dcf`，`./scripts/install-linux.sh --configuration Debug --no-launch`已确认保留数据安装成功，未启动应用。本轮只做静态检查、Debug assembleDebug、checkModuleBoundaries及测试源码编译；更新8米边界和新增30帧调度规格，测试不执行。Shared Space、单PRoot/Smithay、GPU主路径及Guest协议保持，未授权Android Release。

用户手动确认：旧位置和鼠标/手势/滚轮最远均止于8米；快速移动形成遮挡时羽化连续，静止后稳定；首页、播放器（含实际视频）、文件管理及翻译聚焦后相交区域完整；左侧操作面板和关闭/最小化按钮显示、点击及hover正确；Host缩放释放恢复画面、文字编辑和视频播放不中断。没有自动启动应用、开窗、输入注入、截图、日志采样或任何动态测试，实际结果待用户提供。

当前输入目标选择、最终Canvas统一效果、保留当前RenderNode、视频帧通知、同组排序及可移动常驻面板以[公共修订](../input/full-stage-priority-input-host.md)为准；当前距离上限为15米，30帧更新窗口的静态依据继续有效，最新交付见设备记录。

当前鼠标落点与点击所属平面的一致性由[原生命中平面](../input/full-stage-native-hit-plane.md)维护；旧Host代理停用命中，窗口/附属叶复用真实碰撞差集，视觉羽化与业务GPU记录继续保留。本版实际行为及性能待用户手动确认。

当前透明回归后的呈现方式以[帧管线](frames/README.md)为准；当前15米约束及本文遮挡算法保持，原生流畅度仍待用户复验。

