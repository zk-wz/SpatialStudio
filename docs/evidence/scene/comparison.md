# 对照窗口、模型与帧管线

[沉浸空间的绘制与层序](README.md)

## Full Stage对照窗口改为手动打开与会话提交

2026-11-04，P6-041。按用户要求删除Main的RenderComparisonAutoOpen调用及Debug自动启动协程，Release同名空实现一并移除。启动应用、进入或重新进入Full都不自动开对照窗；常驻控制面板的Host/Linux手动入口、现有窗口恢复及首页同级48卡片场景保留，不在应用中心注册。

普通Debug assembleDebug、checkModuleBoundaries及spatial-window-host规格源码编译通过，未执行测试；APK环境清单与负载排除检查通过。APK为87749350字节，SHA-256为c11bad956562e2a71039364ae9eeb5c5d5841b6a6e97eea0d5e0c6542a575b52，通过install-linux.sh --configuration Debug --apk指定项目内快照并带--no-launch保留数据安装成功；未启动应用、Guest或窗口，未注入输入、截图或执行动态测试，Release不在范围。用户手动确认进入Full无两个自动弹窗，控制面板仍可分别打开。

本会话提交归纳为对照窗放大及密集卡片、自动打开移除、切换与Host绘制线程修正、羽化组合优化回归撤回及未验边界记录。羽化四个文件保持优化前实现，实际稳定性与原交叠卡顿继续开放；并行环境加载与层序的独立改动不纳入本次提交。

## Full Stage持续使用后原生绘制崩溃静态修订

2026-11-04，P6-039/P6-049。用户报告沉浸模式使用一段时间后再次闪退。本轮只读导出其已经触发的crash缓冲及该进程既有WARN/ERROR记录，不清日志、不启动或重启应用、不复现。新记录为主线程SIGSEGV/SEGV_MAPERR，地址0x4，顶帧RecordingCanvas.onDrawRect，经BaseRecordingCanvas、Compose BackgroundNode及GraphicsLayerOwnerLayer.updateDisplayList进入，process uptime字段962秒；该字段不等于实测Full持续使用时长。设备记录build为20261030112520、Android16/arm64，libhwui BuildId为ad3073c96795874c1f964db45e05748d；与上次Dispatchers.IO清理Entity的Java异常是不同故障。

静态核对Android16 RenderNode线程合同及锁定Compose1.10.4的ui/ui-graphics官方sources.jar：UI共享图层在录制时持有可变Canvas/DrawScope，RenderNode必须在所属UI线程使用。原ModelHostRaster在Main录制含Compose子节点的RenderNode，却交独立host-raster线程setContentRoot/syncAndDraw及destroy/discard，提交与下一次UI录制可能重叠；单工作队列不覆盖UI生产者。这是明确的线程契约风险，但既有崩溃栈尚不能证明该竞态为唯一根因，未将其记作已解决。

当前只修改Host提交与退役的线程归属：保留ModelHostedSurface/modelOcclusionLayer的原业务捕获、逐UI失效、原SurfaceRenderTexture/VideoMaterial及全部输入；每面板一项执行/一项最新待帧通过所属Main Handler提交，renderer创建/销毁、节点退役、Surface及SDK资源清理在同一UI线程。GPU继续由Android内部RenderThread执行，未改为CPU绘制/读回，没有嵌套Compose宿主或帧末捕获改造。当前root仍到后继真实commit/销毁后才释放，尺寸旧目标仍延后两个显示帧，不清空在用根。

ModelContourMask、ModelOcclusion、ModelHitPlanes、ModelControlVisual四个羽化文件继续与优化前快照逐字一致；原投影、触发、主体优先级、羽化范围、渐变、刷新预算和Linux呈现均未改。入口Main修正继续保留。syncAndDraw迁回UI可能增加主线程等待，持续动画、复杂交叠和实际收益待用户确认，不宣称性能优化或原生等效；资料与当前有效链路见[帧管线](../../research/graphics/frames/README.md)。

普通Debug assembleDebug、checkModuleBoundaries及spatial-window-host规格源码编译通过，未运行测试；编译字节码确认Host提交与清理使用Handler.post、源码无hostRasterExecutor，APK环境清单和负载排除校验通过。固定APK为87748550字节，SHA-256为86de6f533f1b85aadd6fb51dd0964557d0e95dc6cb092e8b415e396cc11e381d，通过install-linux.sh --configuration Debug --apk指定项目内快照并带--no-launch保留数据安装成功。

未自行启动应用或Guest、开窗、注入输入、截图、日志轮询或执行动态/主机测试，Android Release不在范围。用户手动按原使用习惯持续操作Full，覆盖两类对照动画、应用中心滚动、窗口交叠/聚焦、关闭及退出；先确认不再出现原生绘制崩溃，再评价流畅度及羽化保持。长期稳定、唯一崩溃根因与性能Gate继续待验证。

## Full Stage切换清理线程导致闪退静态修订

2026-11-04，P6-039。用户报告羽化撤回版打开时直接闪退。本轮未自行复现，只通过项目adb-linux.sh只读导出设备已有crash缓冲，未清日志或启动应用；既有异常为IllegalStateException，提示DefaultDispatcher-worker-2不得访问要求Android Main Thread的SDK方法。首个业务栈为PreparedEnvironment.close→Reservation.close→WorkspaceStageEntry.close→WorkspaceModeButton的finally；该记录证明切换清理存在后台线程违规，不证明所有启动或渲染问题都具有相同根因。

Application appScope默认Dispatchers.IO，入口直接launch继承IO；EnvironmentPreparation.reserve内部withContext(Main)结束后，调用方恢复IO，finally在IO执行Entity.valid/destroy及预约释放。PICO BOM固定6.1.9，锁定SDK字节码确认Entity.isValid首先调用checkIsMainThread。修正为Application作用域launch(Main.immediate)，同时WorkspaceController.switchConfirmed在Main.immediate执行事务；保留Application生命周期、原文件校验/预载IO路径及正常/失败/取消清理，不吞异常或清数据。原四个羽化文件继续与优化前快照逐字一致；根因及官方资料边界见[切换清理线程](../../research/graphics/frames/timing.md#切换与清理线程)。

普通Debug assembleDebug、checkModuleBoundaries及spatial-window-host规格源码编译通过，未执行测试；编译字节码核对入口getMain/getImmediate及事务withContext，APK环境清单和负载排除校验通过。固定APK为87749802字节，SHA-256为c30e7726b3c29166f6f6376adc257800da1e3f4f317ab9b3c90d5c0b61620d8d，通过install-linux.sh --configuration Debug --apk指定项目内快照并带--no-launch保留数据安装成功。

未主动启动或重启应用、Guest或窗口，未注入输入、截图、轮询日志或执行动态/主机测试；只分析用户已触发的既有崩溃，不将安装成功写成不再闪退。Android Release不在范围。用户手动检查普通启动、已有场景进入Full、返回Shared；同时确认原整窗透明和局部羽化恢复。该入口问题待验证，羽化更新卡顿继续开放。

## Full Stage对照窗口放大与密集卡片静态交付

2026-11-04，P6-041。用户确认此前Host/Linux两个动画窗口显示非常流畅，要求扩大至首页同级并增加大量可交互应用窗格。该反馈只描述原轻量场景的主观表现，不据此关闭密集UI、滚动、输入或性能Gate；本轮未自行启动或复现。

Host初始规格复用首页880×600dp并按当前空间密度传像素尺寸；Linux初始请求1760×1200，继续接受普通窗口框架及尺寸上限约束。两版共用880×600逻辑坐标，四列48张固定应用卡片，ALL显示全部，WORK/MEDIA/TOOLS各16张；卡片支持连续预览、整卡悬停、图标变化、按压及选中反馈，滚轮浏览后续卡片，切分类回到顶部。原扫描、光点、Pulse/Pause/Speed保留，OPEN只演示选中和脉冲，不启动真实应用。控制面板入口及进入Full自动打开保持，应用中心不列条目。

Host使用现有Compose懒网格与WorkspaceButton，沿原ModelHostedSurface及帧请求显示，滚动偏移显式请求所属纹理；卡片/绘制结构不引入新业务宿主。Linux仅批绘可见行卡片及文字，静态字体VBO只在标签/分类改变时更新，卡片状态以有界几何属性传GPU；不逐像素遍历48卡片，不上传像素状态图，不CPU读回，不增加Guest会话或合成器。两者工具包、字体、滚动物理及GPU工作量不同，不能以主观比较当成等负载benchmark。

实现核对[Android懒列表与网格](https://developer.android.com/develop/ui/compose/lists)和锁定SDK6.1.9的[Button合同](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/design/com.pico.spatial.ui.design/-button.html)，中文llms入口本轮不可访问，按有界回退使用官方同版API及实际依赖编译。复用项目Full离屏反馈适配，Shared仍由SDK控件提供原生hover。

普通Debug assembleDebug、checkModuleBoundaries、spatial-window-host规格源码编译通过，规格未执行；本轮两个UI文件的SpatialUI样式0错误/0警告，TODO220项及改动空白检查通过。全模块样式扫描另有既有文件22项错误和5条警告，不作为本轮已修复范围；当前新增UI的定向扫描通过，不声称全模块样式全绿。C交叉编译只有common.h已有未使用函数警告；目标GPU的GLSL编译、最终像素和手感未运行验证。构建助手改为工具缺失时才安装隔离构建依赖，避免已齐备工具链仍依赖远程仓库数据库；未更改固定版本或签名准入。

APK为87723270字节，SHA-256为21ad33d6448143f0318df43e7ab05bd5225c6498fd6d582651ecdb468fc25fd6；内含AArch64 guest-render-demo为77744字节、SHA-256为19c8c2bd39e487e0b9603076e940951d9e466b10760d6265caca6b77eb65be46，与本轮交叉编译产物一致，DEX含新卡片实现，环境清单与负载排除检查通过。已通过install-linux.sh --configuration Debug --apk指定项目内固定快照并带--no-launch保留数据安装，未启动、开窗、注入输入或执行主机/设备测试，Android Release不在范围。

用户手动重新打开主应用后进入Full或使用控制面板打开两窗，确认默认大小接近首页；分别连续划过多张卡片、停留、按压/释放、切分类并滚动到底，再暂停主动画比较静态卡片反馈。旧进程/旧窗口若仍在，请通过正常退出后重新进入或关闭旧对照窗再由控制面板打开，避免继续观察旧程序状态；Agent不操作现有窗口或Guest。

## Full Stage两类动画对照应用静态交付

2026-11-04，用户确认可见路径恢复版“相对而言确实比较好了、流畅度很接近原生”，要求按分析继续优化，但先制作可持续追踪的专门TODO，并提供Host同类窗口与Linux调试应用，用持续动画和悬停/点击反馈主观比较；入口由控制面板提供，不列应用中心，进入沉浸自动打开沿原要求保留。该反馈作为用户体验基线，不扩展为实测FPS/GPU预算或全部设备Gate通过。

先建立[专项TODO](../../work/rendering.md)，P6-041负责两类对照、P6-042～P6-050保留回调/缓存/几何/采样/录制/GPU依赖/所有权/替代出口等计划；根AGENTS、README及阶段入口已索引“优化full stage的渲染策略”。本次只交付对照，后续优化没有开始，本轮未改动既有正文捕获和GPU提交过程，工作区其它输入修订保持。

Host RenderComparisonBody使用相同原Compose宿主、ModelHostedSurface和SDK按钮；Shared可用普通Planar容器打开。Linux为本轮从native/gpu-probes/render_demo.c交叉编译的真实AArch64 glibc Wayland EGL/GLES客户端，普通GUI启动沿原GPU环境、Zink→Turnip、单PRoot/Smithay，不走CPU像素绘制或用Host画面冒充Linux。固定逻辑场景960×640、扫描周期4秒、正弦光点/起伏条及PULSE/PAUSE/SPEED反馈相似；不同字体、圆角和工具包不构成等负载benchmark。Linux明确拒绝软件renderer，实际驱动及shader执行仍未运行验证。

两类入口由Debug组合根通过RenderComparisonControls提供给Full常驻控制面板，按钮为“Host 对照”和“Linux 对照”，显示打开中状态、同类窗口已存在时恢复；不注入应用目录或desktop入口，应用中心不给出两个条目。Host使用类型化HOST_RENDER_DEMO，Linux固定argv复用普通受监督GUI/GPU准备，不下载软件包、不改变驱动/rootfs版本。Release控制器和自动打开为空，Linux二进制只归Debug资产；没有构建Android Release。正常用户启动后的离线供给按原GuestProvisioner核验/stage可选文件，APK安装不运行Guest。

Stage启动钩子等待真实首页ready与切换完成，每次间隔2.5秒顺序打开，按实际WindowId映射后尝试在真实HMD两侧定位；不持续跟头移动，不修改普通默认摆放。窗口可暂停、移动、最小化和关闭，关闭后当前Stage不循环拉起，重新进入再安排；退出取消未完成启动。Linux暂停且无反馈变化时进入事件等待，读事件/关闭/release用200ms有界poll，frame callback在swap前注册；不增加全场输入盒或输入注入。操作详见[对照指南](../../work/rendering.md)。

Debug assembleDebug、checkModuleBoundaries、spatial-window-host:compileDebugUnitTestKotlin及app-catalog:compileTestKotlin通过，测试源码只编译未执行。新增Host/主题入口样式0错误/2条Main既有生命周期提示，TODO220项和本轮diff/Bash语法静态检查通过，APK无Demo desktop ID或目录注入方法；238个外部成员/90个类型及最终APK依赖DEX访问核对通过。APK内assets/guest-bin/guest-render-demo为77080字节，ELF machine=AArch64，字节与交叉编译成品一致、动态依赖检查通过；没有执行该ELF或shader。

固定Debug快照87681222字节，SHA-256为7149c944a194420898c5c0f288b89b6a8ba7b120baee2af2d498446d6dbdbd73；install-linux.sh --configuration Debug --apk <项目内Debug快照> --no-launch保留数据安装成功，设备base摘要与快照一致。未启动/重启应用、运行Guest、开窗、注入输入、取图、采集运行日志或执行主机/设备测试；没有新读取设备build，G0～G6保持原证据。

待用户手测：应用中心是否没有两个条目，控制面板按钮能否单独打开/恢复，进入Full后两类窗口是否顺序显示并摆放两侧，主运动是否连续，鼠标停留是否持续高亮及按下/释放是否反馈，PULSE/PAUSE/SPEED是否有效；关闭后不立即重开、退出再进是否正常。实际像素、GPU驱动、输入/摆放与体验保持待验证，P6-041不勾完成。

## Full Stage持续透明与呈现路径恢复

2026-11-04，用户再次确认上一版仍失败：进入沉浸只有拖动条可见，其它元素全透明，正文区域似有碰撞且鼠标可落在平面。记录为前两次修订均未通过用户复验；命中存在不证明正文已绘制，之前关于PICO View根标记的静态判断不能作为已确认唯一根因。本轮停止叠加捕获假设，优先恢复本次流畅度改造前的显示路径。

ModelHostRaster、ModelHostedSurface、ModelUiRendering和ModelFeatherPainter逐字恢复至改造前源码快照，静态逐文件比对一致；移除本轮新建ModelUiSourceView和ModelHostFrames，Scene恢复原Host单队列并适配恢复显现请求，清焦和输入返回原Compose宿主。原业务drawWithContent/GraphicsLayer捕获、最终Canvas效果、每面板最新待帧及当前root保留边界恢复；没有回退窗口摆放、优先命中、手势、场景选择、缓存或其它模块，也不卸载/清数据。当前架构和保留的性能/线程风险见[呈现边界](../../research/graphics/frames/README.md)。

Debug assembleDebug、checkModuleBoundaries及spatial-window-host:compileDebugUnitTestKotlin通过，测试源码只编译未执行；样式检查0错误/3条既有生命周期提示。JVM访问核对234个外部成员/87个类型，最终APK对应依赖DEX公开标记通过，并直接确认两项被撤回的项目类不在APK中，源码无残留引用。TODO与本轮diff静态检查通过。固定项目内Debug快照84494806字节，SHA-256为5cb4653078a923e1b14a84fd69bf3ed68ad3bf1a3f5129a2887e3a81c32e18b4；install-linux.sh --configuration Debug --apk <项目内Debug快照> --no-launch保留数据安装成功，设备base摘要与快照一致。

未启动/重启应用、运行Guest、开窗、注入输入、取图、采集运行日志或执行主机/设备动态测试；未新读取设备build，G0～G6和Android Release保持原证据。请用户先确认首页与常驻控制面板的正文是否恢复，再检查退出重新进入；原滚动卡顿和原生流畅度优化独立保持开放，不能把恢复旧路径写成性能改善，也不能在实际复验前标透明已解决。

## Full Stage动画帧管线静态实施

2026-11-04，用户报告Full应用中心滚动及窗口动画明显比Shared卡顿，要求评估现有路线并实施。没有自行复现、启动应用或采集trace；静态事实是业务列表共用，但外层drawWithContent不能保证覆盖子RenderNode属性动画，输入入口单次请求不足以持续提交，且逐帧root录制在工作队列合并之前发生。路线保留GPU纹理承载以维持既有深度/羽化/命中语义，替换帧驱动和节点所有权，依据及未验上限见[帧管线评估](../../research/graphics/frames/README.md)。

现用原Attachment内自有ModelUiSourceView接收所属子View/Compose绘制与图层失效，现有Stage时钟在UI遍历后合并脏源。持久source/output RenderNode复用，内容变化同步既有树，羽化/alpha只录末端合成；源节点及renderer同步同在UI线程，传Stage帧时间、不等待present，取消Host工作队列跨线程访问活跃UI节点。源内AndroidComposeView持有输入和清焦，业务组合/主题/稳定ID保留；真实正文宽高、revision、ticket、目标实例及GPU首帧确认继续有效。没有降低刷新率、轮询全窗、改变滚动物理、复制业务页面或改变Guest主路径。

Debug assembleDebug、checkModuleBoundaries及spatial-window-host:compileDebugUnitTestKotlin通过，测试源码只编译未执行。JVM访问核对222个外部成员/83个类型，AbstractComposeView受保护onAttachedToWindow仅由自身子类合法调用，其余检查成员公开；最终APK的83个依赖类型DEX访问标记通过，不引用包内PointerInputChangeEventProducer。当前范围样式0错误/3条既有生命周期提示，TODO静态校验通过。安装成品87231010字节，SHA-256为f748aaec228db3cc501752e627de2a461b3d355ea886d1fd49a4763733e25414；install-linux.sh --configuration Debug --no-launch保留数据安装成功，pm path与设备base摘要一致。

未自动启动/重启应用、运行Guest、开窗、注入输入、截图、采集运行日志或执行主机/设备测试；没有重读设备build，G0～G6和Android Release保持原证据。嵌套UI宿主与UI线程渲染同步的实际生命周期、GPU回压和额外纹理开销仍需用户确认，不能由构建安装宣称原生等效或故障已解决。

交用户手测：应用中心连续滚轮及停止后的滚动动画与Shared对照；导航持续hover/停留展开；弹窗和文本焦点/输入；正文静止时切换优先级的羽化生成/消退；视频更新、缩放后画面恢复及退出再进入首页。若仍卡顿，应据实际帧链证据区分UI、RenderThread、GPU与Stage消费，再决定下一步，P6-039保持开放。

---

[前篇：羽化遮罩、投影与碰撞](feather.md) · [后篇：控件颜色、过渡与排序](visibility.md)
