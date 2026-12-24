# 控件颜色、过渡与排序

[沉浸空间的绘制与层序](README.md)

## Full Stage置顶统一层序与近距离例外静态修订

2026-11-05，P6-051。用户报告置顶仍被普通窗覆盖，要求先保证通常置顶优先，再允许普通窗明显更近时遮挡，并双向渐隐/渐显。旧版默认置顶没有通过该反馈；Agent本轮未自行复现或采集设备数据。当前底条动画及交互模式要求保持，不扩大为已验收。

静态确认旧普通/置顶显示叶分别使用欧氏归一和投影抵消，置顶槽按层数减半；整family从15%渐显还会在过渡中透出普通背景。现由ModelWindowLayers统一全部实际GPU叶的正投影槽和线性安全间距，结合叶中心范围处理异步头部轴误差；环境参考同帧最大虚拟距离，不移动真实窗口。普通层带保留物理远近及原聚焦羽化，置顶继续不发送/接收羽化。

普通窗只有同时近至少0.8米且距离不超过置顶60%才获例外，距离差不足0.55米或超过70%退出；这些是待调校产品初值。多个置顶按聚焦顺序保留，只连续跨过满足距离条件的层，不跨受保护置顶层。输入的跨层差集在过渡中点跟随前景，同带普通差集及已有捕获不改派，避免看见与点击不一致。

ModelWindowStack保留base层序，用引用原网格/材质及实时SurfaceRenderTexture的零输入视觉子叶320ms渐显，完成再提交层序，退出例外时以置顶窗渐显覆盖普通窗；反向从当前贡献继续。正文、标题、附件及控件共同使用，不建立新Surface、截图、Guest呈现或CPU像素路径。尺寸目标替换同步refresh过渡组件、保留旧目标两显示帧退役；隐藏/关闭/暂停释放相应过渡和引用。只影响显示与跨层命中，单PRoot、Smithay及GPU主路径、返回、底条拖动和系统模式门控保持。

资料、投影界限、保守多置顶规则及完整边界见[窗口层序设计](../../research/workspace/full-stage-window-stacking.md)。SDK BOM6.1.9不变；官方中文索引本轮返回HTML、直接中文页面不可用，复用精确版本公开排序/Video/Model API及既有固件静态证据，没有查询未选定的全局知识版本、升级SDK或改系统设置。

Debug assembleDebug、checkModuleBoundaries及spatial-window-host:compileDebugUnitTestKotlin通过，41项JNI导出一致；十三项相关规格仅编译未执行，覆盖默认保护、双阈值、滞回、无效距离、多置顶无环、普通深度、双向/反向/取消置顶过渡、成员退役及投影安全余量。TODO223项与diff静态检查通过，APK含新层序类且旧整family渐显类已移除。最终固定Debug快照94152762字节，SHA-256为6dc12560c92be4be0d949dc5914f5cfa4d069fc44718331a43f86f2116f0cfd2，install-linux.sh --configuration Debug --apk <本轮固定快照> --no-launch保留数据仅安装成功，返回INSTALL OK；沿用当前Debug本地testing供给。未启动应用/Guest/窗口、注入、截图或运行主机/设备测试，未清数据；Android Release及G0～G6不在本轮范围。

用户手动复验先确认默认：普通窗与置顶窗距离相近（如2.8/3米），即使普通窗更近、聚焦/拖动、新建、正文持续滚动或视频更新，都应保持置顶在前，正文、标题、菜单/附件和实际点击一致。再将普通窗移至约1.1米、置顶约2米，观察普通渐显覆盖；退至约1.45米时应由置顶渐显恢复。阈值附近缓慢来回、快速反向及持续拖动不能闪切、重启动画或丢捕获。双置顶互换焦点应平滑且不漏出普通背景；存在受保护置顶层时不得越层。另检查缩放/最小化恢复/关闭/退出、环境层序及半透明边缘的过渡叠加观感。真实排序、最终像素、舒适度和新增过渡绘制成本均未验证，故P6-051继续开放。

## Full统一面板样式增强静态交付

2026-11-05，P6-039。用户确认前版轻透材质方向正确，并要求增强、整体替换同类组件及形成可调用的统一样式。材质实现移至窗口模块公共层WorkspacePanelStyle.kt：公开Modifier.workspacePanelBackground(shape)及rememberWorkspacePanelBrush()，所有既有管理主板、侧栏/确认框、默认弹层、消息、恢复/环境面板和标题条继续经同一入口；自绘导航也改用公共画刷入口，不再直接构造材质。

背景alpha从242改为230/255，约9.8%透色；上/中/下颜色为#E6D9E0E6、#E6CAD2DA、#E6BFC9D2，以45%高度作平滑过渡，并加入峰峰1.5/255的固定局部像素颗粒。每面板remember RuntimeShader/ShaderBrush和尺寸缓存，颜色使用layout(color)/setColorUniform，结果按alpha预乘；Android16官方RuntimeShader源码已联网核对。颗粒没有时间输入，程序无纹理采样、循环或三角函数，没有新增Surface、离屏pass、场景渲染或刷新时钟；只绘制背景，不改文字、点击和原整组羽化/opacity。此为近似，不是实时背景模糊或系统Vibrant等价。

Debug assembleDebug、checkModuleBoundaries、主机Skia144.1的shader静态编译及定向样式检查通过，样式0错误、2条既有Main.collectAsState警告；Skia只编译程序，没有绘制或创建GPU上下文。固定Debug成品93,986,898字节，SHA-256为1b1ca28395eb1155b3b6411e3be89acc7099236d41210c48c8a79e8ca48da433，APK静态核对包含公共样式入口；经install-linux.sh --configuration Debug --apk <本轮固定成品> --no-launch保留数据仅安装，未启动、重启、截图、注入或执行主机/设备测试。供给沿用Debug/testing，未触发下载或环境初始化；Release及G0～G6不在范围。

待用户手测：在同一虚拟环境对照主面板、分类/设置侧栏、确认框、导航和标题条，检查约10%透色、柔和层次及细颗粒是否合适，确认文字可读、圆角干净、移动时颗粒不过分显眼且原羽化正常。前版“方向正确”不证明本增强版的观感、闪烁或运行成本通过。公共调用及以后复现组件的规则见[样式指南](../../guides/SPATIAL-PANEL-STYLE.md)，算法范围见[材质说明](../../research/graphics/full-stage-system-glass.md#当前轻量材质)。

## Full面板轻透材质静态交付

2026-11-05，P6-039。用户明确不再为少数内置面板重建系统玻璃输入，要求简单、略透明的相似观感。Full管理页、导航、分类/设置侧栏、详情返回浮窗、对话框、默认Popup及消息底板、恢复/环境面板和展开标题条统一采用WorkspacePanelMaterial：#F2D2D8DE至#F2C6CDD4纵向浅灰渐变，背景alpha242/255，约5.1%透色。此为静态磨砂观感近似，不是真实背景模糊或动态Vibrant；Shared原生分支及应用正文配色不改。

画刷按面板remember，不在不同尺寸间共享ShaderBrush缓存；复用原背景绘制、Surface、排序及整组羽化/opacity，没有新增背景捕获、场景渲染、Vibrancy图、离屏pass或刷新时钟。固定业务底色、明确关闭材质及显式消息背景继续按调用方配置。静态工作量较小，GPU时间和实际观感没有测量，不承诺毫秒、帧率或与系统逐像素一致；依据见[材质说明](../../research/graphics/full-stage-system-glass.md#当前轻量材质)。

最终Debug assembleDebug和checkModuleBoundaries通过；定向样式检查0错误、2条既有Main.collectAsState警告，新材质没有新增警告。固定成品93,976,858字节，SHA-256为44474a835ccda43dcf1a0f858f0d0511c5eb1d0bfa9e17c63542309cc3ad687e，APK静态确认包含材质类与画刷方法；经install-linux.sh --configuration Debug --apk <本轮固定成品> --no-launch保留数据安装并返回INSTALL OK。供给沿用当前Debug/testing配置，未触发下载、初始化或环境更新；未启动、重启、截图、注入或执行主机/设备测试。Android Release及G0～G6不在本轮验证范围。

待用户手测：进入Full查看管理页及应用中心/设置侧栏是否仍过白，确认约5%透色、文字对比度和圆角；按正常操作打开确认框、默认浮层及标题条，核对色调一致和既有羽化。切回Shared及恢复Full后确认面板正常，实际相似度与流畅度保持待验证，不要求批量开窗。

## Host滚动动效统一静态交付

2026-11-05，P6.1-019。用户反馈首页应用中心滚动缺少动效、手感生硬，并要求同类滚动区域统一改善；未自行复现。静态核对项目Spatial SDK BOM6.1.9，其替换的Compose foundation-android 1.2.5已带基础鼠标平滑，不能把原现象归因于完全没有动画；Full独立栅格需要显式请求动画画面，实际卡顿归因及体验仍待用户确认。

共享workspaceScrollMotion接入首页、应用网格/详情、窗口管理、下载占位、高级、设置，以及内置文件列表/选择弹窗、播放器设置、翻译正文、输入法横向候选和Full恢复/环境列表。按Android滚轮像素系数累计真实距离，用显示帧驱动65ms时间常数的指数收敛；连续输入合并，反向清除旧余量，按下取消缓动，到真实边界停止，系统动画倍率为零时直接投递。使用ScrollableState.scroll的UserInput互斥，触摸拖动、原有惯性、可访问性及位置滑块仍用原状态；横向尊重RTL。Full在真实滚动期间沿既有requestFrame提交，结束或离开组合取消，不改变窗口模型、Guest协议或渲染底座；固定Host/Linux对照场景保持原实现。

一手资料已联网读取[官方中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)和[Spatial UI主题与组件](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_内容布局与呈现_spatial-ui-主题和组件.md)，语料为OS6.1；项目无.pico-env.json，未查询全局图谱。距离/方向参考[Android官方输入支持](https://developer.android.com/codelabs/large-screens/add-keyboard-and-mouse-support-with-compose)及已解析依赖的AndroidConfig/ScrollConfig字节码，不升级SDK或替换主题。

普通Debug assembleDebug与checkModuleBoundaries通过；新增滚动实现连同既有Main主题入口的定向SpatialUI样式检查0错误，2项警告均为Main原有collectAsState建议；git diff与TODO静态检查通过。APK为87772214字节，SHA-256为bd62411eac5cf095dd0f2f4a3a8c2f0484d0d4d9f099dcd925e861c59d43a390，经install-linux.sh --configuration Debug --no-launch保留数据安装成功。未启动应用、运行Guest、开关窗口、注入输入、截图或执行主机/设备测试，Android Release不在本轮范围。

待用户手动检查：在Shared及Full中，用应用中心连续滚轮、快速反向、按下中止和上下边界确认减速自然且无重复滚动；触控板及眼手拖动仍跟手，松手惯性正常，Full减速期间画面持续变化；任选一个设置/详情长页及文件列表确认相同手感，切页/关闭后无迟到滚动。未取得头显证据前不把顺滑度、持续稳定或原故障记为通过。

## Full Stage离屏配色与动画提交静态修订

2026-11-03，用户复验仍见首页菜单、搜索框和常驻面板发黑，导航/菜单可点击但无高亮、停留展开或按压动画，前版未通过本次复验。静态确认设备PicoTheme存在纯Vibrant角色，普通离屏纹理不能按基础RGBA资源理解；子节点动画失效也不保证独立HardwareRenderer重新提交。现通过控件颜色API读取SDK原生二维配色，统一ModelRasterScope及动画帧请求，补齐导航/菜单/搜索/管理按钮的可记录反馈，并修订未裁剪范围和Pointer交互器识别。没有改写全局主题或点击目标，证据与边界见[分析记录](../../research/graphics/full-stage-raster-colors-animation.md)。

Debug构建、模块边界和规格源码编译通过，未执行测试；样式0错误/1项既有生命周期建议，TODO207项及本轮diff检查通过。APK SHA-256为140f0d06bc4fafe24f900393b6952906f041e50cb968563f2a3ab5e0d7b08195，按install-linux.sh --configuration Debug --no-launch保留数据安装并核对安装包摘要；未启动应用或动态测试，Android Release不在范围。

交用户手动复验各菜单/搜索/常驻面板可读，移入高亮、停留展开/放大、按下释放反馈连续，切页后不停止，搜索输入和窗口优先命中保持正确。具体运行根因、真实帧率和GPU预算仍未证明，不关闭P6-039或设备Gate。

## Full Stage羽化过渡与缩放角接近显示

2026-11-03，用户要求暂时移除Full Stage左侧操作按钮、补齐焦点改变时羽化的生成/消失动画，并让左右下角缩放角默认隐藏，仅鼠标或视线接近时显示。静态实现已加入新旧遮罩交叉渐变、反向中断连续处理、第三关系的一次GPU快照及v4标量进度通道；普通动画不重新模糊或导入遮罩。缩放角保留局部发现命中面，靠近渐显、拖动保持、离开渐隐；视线通过系统EYE_TRACKING运行时授权，未授权仍可用鼠标，位姿不保存或记录。局部720ms复用既有整窗曲线，不称为原生局部常数，依据和预算见[实现记录](../../research/graphics/full-stage-feather-transitions.md)。

Debug构建、模块边界、40项JNI导出和规格源码编译通过，未执行测试；Rust格式、样式0错误/0警告及TODO207项通过。APK SHA-256为c3ad99d10373185c535af56ec2b6669114202714cdb9bb50ebe084525d7da014；install-linux.sh --configuration Debug --no-launch已确认保留数据安装成功，未启动应用、Guest、开窗、注入、截图或运行测试。Android Release不在范围。

交用户手动确认左右角标初始隐藏、鼠标/视线靠近与离开动效、缩放保持及左侧面板消失；Host与Linux窗口相互聚焦和快速反向/三主体切换时羽化平滑连续。真实权限交互、遮罩执行、光标所在平面、显示流畅度及性能仍未证明，P6-039保持开放。

## Full Stage八米随帧羽化与Host材质静态修订

2026-11-03，用户要求最远8米与原生同类顺滑刷新，报告首页/系统播放器聚焦后仍透明截断，左侧操作按钮也可能被裁。上述为用户事实；本轮没有重新运行复现，禁止Agent动态测试，Android Release不在范围。

静态确认原生运动/dirty后连续30个视图更新可走扩边模糊，不存在200ms固定门控；现删除5Hz，随显示帧合并最新请求，缓存未变占据轮廓和接收图像，单任务不积压。鼠标、手势、滚轮、显示边界和尺寸补偿共用8米，旧位置首次检查后收敛，静置不跟随头移动。ignoreFeathering实际仅豁免depth-easing receiver，不是深度开关；现Host正文与全部附件由实际GraphicsLayer提交GPU Surface、独立Stage VideoMaterial显示，最高family统一depthTest，SDK保留布局与输入，帧确认关联彩色Surface实际commit，旧目标两帧退役。

Debug构建、模块边界、39项JNI导出、更新后的测试源码编译与样式/TODO/diff静态检查通过，未执行测试。最终Debug APK SHA-256为`52a49cb5f04b93f6d7231aecdf6a34480f43bbc04f41631f711e9811c1116dcf`，install-linux.sh --configuration Debug --no-launch确认保留数据安装成功，详情见[本版记录](../../research/graphics/full-stage-eight-frame-host.md#静态交付与用户手测)；未启动应用、开窗、注入输入、截图或性能采样。整幅Host UI与视频、hover/命中、缩放恢复、羽化实际FPS和资源开销待用户确认，未标截断已解决或完整Gate通过。

## Full Stage轮廓模糊与Host羽化静态修订

2026-11-03，用户要求弃用单圆，改用原生整组轮廓固定扩边再模糊，报告急停明显回弹及Host自制应用聚焦后被截断透明。以上为用户提供事实，Agent未自行复现；当前禁止所有动态测试，Android Release不在范围。

已接入每caster共享256×224 GPU轮廓、十二方向4～28纹素扩边、纵横43tap/21半径与pow(R,2.5)，明确GPU pass和scratch复用，无CPU像素回读；完整透视采样用于正文和附件，Linux v3 HB引用最终blit、控件64×64 GPU视觉叶保持原命中。欠阻尼弹簧已删除，急停按既有55ms响应单调收敛；该值不是固件停止常数。HandleRayPoseStabilizer默认3帧及0.6°/8°每秒/5mm/0.12m每秒已恢复，窗口级停止参数仍未知。Host真实离屏层用限定SDK6.1.9的internal适配器屏蔽系统额外羽化，不冒称公开API。

本轮Debug/模块边界、39项JNI导出、更新规格源码编译、Rust格式/样式及文档静态检查通过，最终APK SHA-256为`0bd791569cc0f812a1885c9466f5a762b39b32c91f151334b5e320de6232ebd5`；install-linux.sh --configuration Debug --no-launch确认保留数据安装成功，见[当前记录](../../research/graphics/full-stage-contour-feather.md#静态交付与手动确认)。没有启动应用、执行测试、截图或性能采样；实际AGSL/硬件纹理导入、方向、Host截断原故障、控件图像与帧率待用户手动确认。真实FOV和应用内容alpha孔洞未恢复，不把同类普通模式实现标为完整原生1:1，也不改变P6-039或GPU Gate状态。

## Full Stage主体优先级与整组羽化静态修订

2026-11-03，用户报告附件不随正文羽化、离开焦点即撤销、多Augment产生密集小圆、首页初始过低/短时间不能操作及手势需要多次推拉。以上为用户事实，本轮未自行复现；禁止动态测试，Android Release不在范围。

已改为创建/明确激活提升主体family持久排序，点击拖动柄即激活，悬停移出不重置关系；一个来源family完整轮廓合成一个带最小半径与宽过渡的圆，映射到正文、关闭/最小化、拖动柄、侧栏和缩放角标。关系按几何/成员/priority失效后至多5Hz后台计算并保留。首页与未保存位置的新窗按头显水平朝向、眼睛高度前方2.2m生成，有效位姿前不挂载首页附件。静态固件恢复手势径向默认距离×速度增益并接入，保留鼠标固定半径与11m上限；原生羽化是整组轮廓固定扩边/模糊，产品单圆仍为近似。

Debug assembleDebug、checkModuleBoundaries、39项JNI导出及compileDebugUnitTestKotlin通过；新增7项规格仅编译未执行，样式0错误/0警告、Rust格式及TODO/diff静态检查通过。最终APK SHA-256为`e1331fca70289f0e051a1ae2ec224b815ce3dacce3ff3e33af32db9f7ae4b16b`，install-linux.sh --configuration Debug --no-launch确认保留数据安装成功，未启动应用、运行测试、截图或性能采样。输入坐标、初始点击原故障、整组图像连续性、手感与帧率待用户手动确认，P6-039及完整Gate保持开放；公式地址、参数及限制见[当前说明](../../research/workspace/full-stage-family-priority.md)。

## Full Stage遮挡卡顿的用户反馈与静态边界

2026-11-03，用户报告窗口遮挡后拖动严重卡顿，要求整窗面积透明与相交局部羽化、窗口/Augment统一关系及父子同组排除；随后明确允许尽可能贴近系统直接实施，并要求11m拖放及首页初始正对用户。用户随后明确要求安装，最终Debug已通过install-linux.sh --configuration Debug --no-launch保留数据仅安装；未启动应用、运行主机/设备测试或性能采样，没有新的运行结论。

现已实施5Hz场景统一注册/后台网格评估、35%/30%整窗渐隐及宽软圆近似；删除动态凸碰撞重建，Linux v2参数按窗口合并并只重放匹配的内容FBO，Host在实际图层隔离局部效果。普通窗口与附属组件同family不互相遮挡，子组件整窗alpha与父窗取较小值。拖放目标及惯性显示位置上限11m，移动柄按住时滚轮调远近；首页等待有效HMD位姿，在前方2.2m生成并朝向观察点。具体参数、固件差异、资源/输入边界见[当前实现](../../research/graphics/full-stage-native-occlusion.md#当前产品实现)。

Debug assembleDebug、checkModuleBoundaries及compileDebugUnitTestKotlin通过；JNI导出检查39个方法匹配，新增3项滞回/反向动画/11m回归规格仅编译未执行。 最终Debug APK SHA-256为`c553fcf267f134bfdb932240a1ac78110ffb5730b12227ff71aead1a9000736c`。样式、TODO与diff为静态检查；最终Debug已保留数据仅安装，安装入口确认成功，未启动或运行测试。原遮挡卡顿、圆形软羽化观感、父子命中、滚轮远近和首页生成位置由用户手测，不标已解决或Gate通过，P6-039仍进行中。

---

[前篇：对照窗口、模型与帧管线](comparison.md) · [后篇：模态窗口和附件焦点](focus.md)
