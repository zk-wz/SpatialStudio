# 翻译面板与独立窗口（1）

[窗口翻译与输入焦点](README.md)

## 翻译面板缩放始终垂直居中

2026-10-31，PICO Swan、Android16/API36、PICO OS6.2.0、Spatial SDK BOM6.1.9，Debug及本地testing。最终已装APK SHA-256为83a9538047eac907ce7d08cb68b737b0678dffeeaaf47d4c2d03e0d5ec3fd8eb，与本轮冻结安装副本一致；覆盖安装保留应用数据、rootfs和Linux home。Android Release不在本轮范围，G0～G6和应用审核不扩展。

用户指出放大时顶边不动，要求翻译面板竖直方向始终居中主窗口。原因是此前为规避坐标反馈，首次DOWN保存topDp并固定左上角，把“初始居中”错误地替代了“所有尺寸始终居中”。现删除topDp及pinTop状态与消费者，使用同版公开Augment的CenterLeft、源窗锚点(1,0.5,0)及零offsetY；上、下边缘随高度对称变化，工具栏Y恒为0，X/Z继续跟随折入20°的主体右缘外8dp。关闭/分离、输入和右下缩放仍在同一个附属主窗口，未新增输入子窗或透明扩展。

居中缩放时，右下角向下移动d使高度增加2d；宽度仍按水平位移一比一。DOWN读取实际已显示尺寸，MOVE按对应已显示高度换算相对固定中点的坐标。每次尺寸更新等待真实目标宽高及硬件frame-commit，期间不再计算下一尺寸，之后拒绝早于该提交时刻的排队旧事件；超时停止当前手势的尺寸计算，继续消费到UP，不将超时当成帧已就绪。该门控保留同窗完整触摸流，避免简单恢复旧高度反馈公式；对应原故障机制与边界见[缩放分析](../../research/apps/translation.md#缩放抽搐的原因与修复)。

主机验证：窗口181项JVM均无失败、错误或跳过；Debug、androidTest和模块边界构建通过，TranslationPanel样式0错误/0警告。更新中心坐标/静止指针回归与侧栏中点断言，内容替换仍保留手动宽高和语言；没有为居中改变独立翻译窗口的系统摆放或缩放。

真机目标用例为TranslationResizeDeviceTest.resizingCommitsEachSizeAndHoldingPointerCannotOscillate，参数translationChecks=center，只使用一个自有文件源窗及其附属翻译面板，不分离、不创建Guest窗口或开窗矩阵。首轮7.352秒在测试选窗前置条件超时，未进入缩放阶段：SDK附属根的LifecycleOwner不是Activity，新增的精确所有者筛选没有解析ContextWrapper。修正测试按生命周期/Context共同确定自有根，产品代码未因该测试问题增加全局选窗或跳过断言；最终4.422秒、OK(1 test)。

| 实际面板像素尺寸 | 验证结果 |
| --- | --- |
| 初始640×896 | 实际SpaceWindowAttributes为anchor=[1,0.5,0]、alignment=[0,0.5]、offset=[0,0,0] |
| 微移642×900 | 等待真实硬件帧；注入旧时间戳、旧局部高度的MOVE没有回退尺寸，三次固定父坐标停住均保持相同尺寸 |
| 放大720×996 | 原面板/按钮/缩放根保持，源窗高度不变，原生锚点/对齐/零偏移保持 |
| 缩小630×880 | 松手后仍保持中点对齐，工具栏Y=0；随后Alt+2清空输入且同一窗口、尺寸和居中配置保持 |

检查最终630×880的自有View图，正文、顶部两键及主体内缩放线标布局保持。该图不是PICO最终光学合成；原生实际参数、尺寸和硬件提交证明SDK居中路径，合成触摸与旧事件用例不扩大为实体鼠标/射线全部时序或最终头显手感。测试结束只请求关闭自有源窗、恢复临时语言默认，清理自有测试文件及冻结APK，保留tmp/translation-centered-*脱敏结果和几何日志。

## 独立翻译窗口四项快捷键与输入焦点

2026-10-31，PICO Swan、Android16/API36、PICO OS6.2.0、Spatial SDK BOM6.1.9，Debug及本地testing。专项实际运行APK SHA-256为2547e255e1b51ab3262e35a4c515e076f132c8b9255c0d4640bd2b857a9a397a，设备base.apk与当前构建一致；覆盖安装保留应用数据、rootfs和Linux home。Android Release不在本轮范围，G0～G6和应用审核不扩展。

用户反馈分离后四项快捷键不能正常工作。代码确认独立Activity只创建无capture回调的TranslationWindow，Alt+3/4被明确拒绝；输入编辑器也没有显式快捷键焦点请求，仅唤回容器不能证明光标进入编辑器。独立窗现复用WindowScreenshot的PixelCopy、框选、触摸和生命周期，直接在现有独立窗显示截图控件，不挂载第二个翻译面板。Alt+2、读取完实际选区及确认裁图后生成一次输入焦点请求，原生编辑器等真实窗口获焦点且可见后requestFocus并放置末尾光标；输入、服务结果和布局变化不会重复抢焦点，退役清理监听。独立窗截自身内容时先保留原画面，确认裁图后才替换正文；截图中的Escape/Back优先取消截图。

主机验证为窗口181项、app134项、translation11项JVM，均无失败或跳过；Debug、androidTest及模块边界构建通过，TranslationPanel样式0错误/0警告。新增状态回归覆盖显式操作焦点序号、读取/框选期间不抢焦点、编辑/缩放不重复请求和关闭重开。

真机只使用一个自有文件源窗及其分离窗，不创建Guest应用或图形矩阵。TranslationDetachedShortcutsDeviceTest目标方法4.816秒、OK(1 test)：实际原生选区的非空文字由源窗Alt+1填入原独立窗，编辑器hasFocus/hasWindowFocus均为true，直接派发普通字母成功进入编辑器；源窗和独立窗Alt+2均清空原输入并保留光标。源窗Alt+3/4、独立窗Alt+1/3/4都执行实际动作；四次截图均经过PixelCopy、真实拖选及本地OCR，识别出固定夹具文字，Alt+3保持ocrOnly=true，Alt+4为false。同一独立DecorView、稳定ID及单个新增独立窗保持，源窗没有新附属面板。

初次测试把普通字母的两个按键边沿也断言为必须handled，而Android正常编辑不要求两个边沿都返回true，导致测试失败；修正测试为断言真实输入结果，产品代码未因该测试失败增加吞键。测试临时关闭在线服务并在finally恢复原提供商、快捷键和总开关，因此本轮不证明在线译文、全部服务或账户鉴权；Linux PRIMARY生产路径未修改，已有Linux证据保持其版本范围，本轮实际非空选区来自Host原生夹具。源窗再次获得系统焦点的旧前置超时场景、真实实体键盘和头显空间遮挡/最小化仍不由本专项替代。测试结束只关闭自有窗口，清理固定夹具和本轮冻结APK，保留tmp/translation-shortcuts-*脱敏日志。

## 翻译分离后再次呼出与恢复默认摆放

2026-10-31，沿用PICO Swan、Android16/API36、PICO OS6.2.0、Spatial SDK BOM6.1.9、客户端目录1.0.56及本地testing。最终Debug APK SHA-256为831b765def9343b137202300110c0173758fc79994c6fa038b19a795f3ef6fbc，覆盖安装保留应用数据、rootfs和Linux home，专项前后设备base.apk与冻结包一致。Android Release不在范围内，G0～G6及应用审核状态不变。

用户报告源应用Alt+2→分离后，再按Alt+2无法呼出；并明确反馈相对右侧摆放仍不准确，要求评估鼠标定位，可靠性不足则恢复原行为。代码发现独立窗复用后的显现受Activity.hasWindowFocus门控，Android焦点为true时完全跳过SDK调前请求，这不能作为空间可见/遮挡的可靠判断；另补强源模型缓存的归属不变量，已经迁移到独立WindowId或已关闭的ViewModel不能被误判为源窗的可见附属面板。当前每次明确快捷键选中独立翻译窗，都按原名称/非空tag发一次restoreWindow，不循环重试、不重建或重新设置尺寸；源窗仍按既有附属→独立→新附属优先级响应。多个独立窗选择最近激活/显式唤回者，不再按可能滞后的Activity焦点标志排序。

对照同版[Placement工厂](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.dsl/-placement/-companion/index.html)、[Orientation](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.dsl/-placement/-orientation/index.html)与中文窗口声明，当前公开入口仅提供相对窗口四向/间距且系统决定朝向，没有可验证的鼠标世界点任意位置创建参数。Host局部XY没有世界深度；Stage/Entity变换不能代替Shared Space Planar窗创建。结论限定本项目当前版本和公开API，不以未测的量化精度声称系统全局不具备该能力。按用户明确选择删除Placement.right、动态放置尺寸回调、单飞交接与锚点缓存/诊断类，translation容器不配置placement，恢复系统默认初始摆放；继续保留原有尺寸传递和首次创建resize。

通过`:app:assembleDebug :app:assembleDebugAndroidTest :spatial-window-host:testDebugUnitTest checkModuleBoundaries`，窗口174项JVM无失败/跳过（删除旧放置两项，新增源缓存迁移/关闭归属回归）；Registrar与Panel样式0错误/0警告。首轮编译发现旧Debug诊断字段仍引用已删除函数，已清理引用后重建通过，没有跳过来源或模块检查。

真机只运行现有目标方法的`-e translationChecks reuse`分支一次，3.313秒、OK(1 test)，仅一个自有文件源窗及分离产生的一个独立窗；不重复缩放和原source Activity获焦点前置用例。

| 操作 | 最终Debug证据 |
|---|---|
| 源应用Alt+2→分离 | 真实左上按钮坐标触摸分离，独立窗保留原草稿 |
| 分离后再次Alt+2（两次） | 每次先写入有区别的固定草稿，再从同一个源Activity投递Alt+2；独立输入清空，Activity/DecorView/WindowId及实际宽高不变；源窗没有创建重复附属面板 |
| 显式显现请求 | 目标稳定WindowId对应的container_restore_request精确两条，均result=requested、mode=reuse-tag，证明每次快捷键均实际走SDK调前路径，未被Android焦点条件吞掉 |
| 独立窗关闭后再次Alt+2 | Escape关闭独立窗并等到Activity销毁；原源Activity再次Alt+2，重新出现自身附属翻译、关闭/分离标记同主根，Host已无旧独立记录 |
| 默认摆放 | Registrar无自定义placement，放置交接/锚点类及Debug字段已删除；未增加鼠标坐标推算或Stage调用 |

结束仅关闭自有窗口、恢复临时语言默认值、清理测试APK、远端图片、冻结安装副本和临时官方文档；保留脱敏结果及这两条显现事件。上述证据证明本次按键处理、显式SDK请求和重新附属呼出，不将其扩大为系统UI占焦点时保证强制抢焦点、物理键盘全部输入场景或世界坐标精确摆放；上轮source Activity重新获焦点前置超时没有直接重跑，仍按其原证据范围记录。

## 翻译分离窗口相对源窗右侧摆放

2026-10-31，沿用PICO Swan、Android16/API36、PICO OS6.2.0、Spatial SDK BOM6.1.9、客户端目录1.0.56及本地testing。最终Debug APK SHA-256为793ea04b7bf391ce035f230b285cbaf9b0f8b9482e8213bb0262b90743295c71，覆盖安装保留应用数据、rootfs和Linux home，设备base.apk在专项前后与冻结包一致。Android Release不在范围内，G0～G6及应用审核状态不变。

用户要求独立窗尽量出现在原附属翻译面板所在区域。已核对同版[WindowContainer.placement](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.dsl/-window-container.html)、[Placement.right](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.dsl/-placement/-companion/index.html)、[ContainerProperties.defaultSize](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.dsl/-container-properties/index.html)及[中文声明文档](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_声明-windowcontainer.md)。公开接口支持相对源WindowContainer在四个方向及dp间距摆放；独立窗朝向仍由系统决定，没有该接口下的任意XYZ/旋转继承，故不承诺与20°子窗逐像素或全姿态重合。

分离现采用源窗稳定WindowId→登记containerName/实例tag→PlacementContext.containers精确匹配，返回Placement.right(anchor,0.dp)，不选可能已变化的临时focused容器。只在首次创建消费一次单飞交接，失败/绑定/关闭按目标ID清理；复用已有tag不重放位置。动态ContainerProperties先提供实际含frame尺寸再摆放，避免按固定默认宽高初始化后又调整；源窗缺失会记录not_applied并退回系统默认，不把未应用记成功。产品SDK调用仍只在SpatialWindowHost适配器，未使用Stage或私有坐标接口。

首次完整构建被并行Tabby启动契约v1/v2与签名供给不一致阻止，保持来源校验且未修改对方工作；模块先独立编译/测试。对方恢复当前1.0.56一致契约后，正常入口重新构建通过：`:app:assembleDebug :app:assembleDebugAndroidTest :spatial-window-host:testDebugUnitTest checkModuleBoundaries`。窗口175项JVM无失败/跳过，新增两项覆盖创建单飞/一次性消费、读取初始请求不消费、迟到旧目标不能清除新目标；Registrar与实际渲染Body合并样式检查0错误/0警告。未重复其它模块全套测试。

真机只运行现有方法的`-e translationChecks placement`分支一次，3.293秒、OK(1 test)，一个自有file-manager源窗及其分离翻译窗，不重跑缩放或上轮未闭合的焦点回归。结果如下：

| 检查 | 最终Debug证据 |
|---|---|
| 实际SDK放置回调 | translation_detach_placement为INFO/requested，sourceWindowId与本次确切源窗相同，side=right、offsetDp=0；未出现not_applied |
| 源实例归属 | 分离Activity按稳定目标ID读取Host诊断状态，其placementAnchorWindowId等于源窗ID，不依赖日志解析驱动产品行为 |
| 内容和生命周期 | 左上真实按钮坐标触摸分离成功，草稿原样保留；显式关闭源窗后独立窗未销毁、原生编辑器仍显示原草稿；Escape关闭独立窗正常 |
| 保留UI约定 | 顶部左分离/右关闭、32dp正文避让、两键/输入/缩放同主窗及无右侧扩展的初始化断言继续通过，分离窗没有自定义顶部按钮 |

该证据证明目标固件实际执行SDK回调并收到正确源实例及右侧零间距配置，独立窗真实显示和源窗关闭隔离通过；没有捕获两个窗口的世界坐标或最终头显光学图，不能据此认定绝对世界位置误差、20°折角或手动改高后的垂直位置完全保持。最终摆放仍受系统朝向/布局与透明frame影响，原源窗口再聚焦回归仍按上一分册记录未闭合，没有用本次成功覆盖它。

结束关闭仅本轮自有窗口、恢复临时默认语言、卸载测试APK并清理远端图片、冻结安装副本及本轮临时SDK符号检查产物；保留脱敏构建/测试与放置事件。没有卸载主应用或修改用户窗口、AppCenter签名供给及全局PICO配置。

## 翻译主面板顶部左右按钮

2026-10-31，PICO Swan、Android16/API36、PICO OS6.2.0、Spatial SDK BOM6.1.9，Android Debug versionName=1.0/versionCode=1、客户端目录1.0.56及本地testing不变。最终Debug APK SHA-256为bd4273425f771807ab32909513cd619ae826c6b042d5e42729a0524855e6a009，覆盖安装保留应用数据、rootfs和Linux home，两项专项前后设备base.apk与冻结包摘要一致。Android Release不在范围内，G0～G6及应用审核状态不变。

按用户新要求移除右上按钮专用Augment，在主面板内部增加32dp固定顶部留白，分离位于左上、关闭位于右上；每个按钮24dp，左右距边8dp、上下4dp，无额外底板。正文和滚动区域下移32dp，按钮不滚动；关闭、分离、输入框及右下缩放均在同一个主SDK窗口内完成布局和硬件画面提交，消除按钮窗口独立更新导致的错位。主体默认仍320dp宽、高为源窗80%，完整圆角且没有右侧透明扩展，侧栏位置不变；独立翻译窗口仍无自定义顶部两键。

通过`:app:assembleDebug :app:assembleDebugAndroidTest checkModuleBoundaries`，TranslationPanel样式0错误/0警告。本轮仅布局与窗口结构变动，未重复上轮315项JVM；更新现有设备用例，直接断言同窗身份、顶部坐标、正文避让和缩放时右侧按钮随宽度更新。

首轮目标方法11.342秒，在source Activity重新取得焦点的既有回归前置条件处超时（restoreWindow已发出同tag请求），整项结果为失败，不能记全部通过。超时之前以下改动范围已逐项通过：

| 检查 | 首轮结果 |
|---|---|
| 同窗与布局 | 关闭、分离、输入和缩放标记均为同一个640×896px SDK根；源Activity没有56×112按键窗或45×45缩放窗 |
| 顶部位置 | 分离中心(40,32)px、关闭中心(600,32)px，符合左右8dp边距/24dp按钮/上下4dp；输入原生View位于64px顶部区域以下 |
| 缩放同步 | 微移2/2px为642×898，停住三次保持；放大80/50为720×946，缩小−10/−8为630×888。每次同时断言关闭中心X=主窗宽−40px及两键仍同主窗，等待真实硬件frame-commit；主窗offset固定(0,−448,0)px，UP不重居中，正文/草稿保持 |
| 分离 | 左上按钮实际坐标触摸成功，独立窗保留草稿且没有额外顶部按键或缩放附属根 |
| 聚焦回归 | 调前源窗后未在6秒内获得预期Activity焦点；本轮未闭合，未修改聚焦产品逻辑或自动反复抢焦点 |

随后只补验本次布局涉及的两个按钮：同一个既有方法增加`-e translationChecks controls`分支，跳过已通过的缩放和已记录失败的后续聚焦回归；实际点击右上关闭后断言面板退役，再呼出一次以验证左上分离，最后Escape关闭独立窗。3.516秒、OK(1 test)。这是必要的两键功能验证，不把此结果用于覆盖首轮失败或声称聚焦已恢复；没有开窗矩阵、压力循环或额外Guest应用。首轮各用一个自有源窗及其分离窗，补验也仅使用同样必要窗口。

已检查最终630×888px主窗View图：顶部左分离/右关闭、正文留白协调，右下缩放直接在主体；无按钮浮窗或右侧透明列。焦点诊断期间观察到其它Tabby窗口创建及焦点变化，当前系统UI也曾持有焦点，但不足以证明超时原因，故保留聚焦回归待定位，不归因于本次布局或外部操作。原聚焦历史证据仍只对应其旧APK范围。

结束关闭本轮自有窗口、恢复临时语言默认值，清理测试APK、远端/本地图片与冻结APK，保留脱敏测试日志和结果。已验证本次布局、两键点击和同窗缩放；源窗口再聚焦、头显最终光学/射线及完整语言服务仍未闭合。

## 翻译右上按钮条独立抬高与移除透明扩展

2026-10-31，PICO Swan、Android16/API36、PICO OS6.2.0、Spatial SDK BOM6.1.9，Android Debug versionName=1.0/versionCode=1、客户端目录1.0.56及本地testing不变。最终Debug APK SHA-256为db7fff799d919fa80e432769b329ed364dbde7c64b29640ad0f3ea61fec0caee，覆盖安装保留应用数据、rootfs与Linux home，专项前后设备base.apk摘要一致。Android Release不在范围内，G0～G6及应用审核状态不变。

按用户调整后的要求，把右上关闭/分离从主窗提取为一个独立28×56dp Augment，四角8dp，内部两按钮仍各24dp且上下排列、白底深色；不创建两枚分开的圆片。按钮条沿主体旋转平面的朝观察者法线抬高4dp、左缘向主体内叠6dp，顶边上移4dp，保持20°朝向；采用同版公开Augment.offset/rotation3D，关闭玻璃且focusable=false，设置见[当前实现](../../research/apps/translation.md#紧凑布局外部按钮与分离)。主面板恢复完整10dp圆角，实际宽度等于主体宽度，彻底移除右侧27dp透明扩展；缩放绘制/热区/输入仍全部留在主面板，左上固定及一比一缩放逻辑保持。独立翻译窗口仍不额外挂载两键。

通过`:app:assembleDebug :app:assembleDebugAndroidTest checkModuleBoundaries`，TranslationPanel样式0错误/0警告。本轮为布局和SDK窗口结构调整，未重复上轮315项JVM；使用现有目标Android用例核对窗口身份、真实像素/尺寸与系统3D偏移、按钮点击和受影响的缩放/分离路径。

只运行一次TranslationResizeDeviceTest目标方法，8.005秒、OK(1 test)，一个自有文件源窗及其分离窗，无图形矩阵或开关循环。

| 检查 | 最终Debug结果 |
|---|---|
| 主窗无透明扩展 | 初始SDK根640×896px，等于320dp主体宽；中部最右像素为白色，右上角恢复圆角透明裁切，实际主窗View图确认完整圆角矩形 |
| 独立按钮窗口 | 关闭/分离标记同属另一个56×112px根，与输入根不同；实际按钮条View图已检查 |
| 空间偏移 | 主窗offset=(0,−448,0)px，按钮条=(587,−456,222)px；符合X=2[(320−6)cos20°−4sin20°]、Y=−448−8、Z=2[(320−6)sin20°+4cos20°]的像素量化，朝观察者法线分量为4dp且上移4dp |
| 箭头位置 | 仍为offset=(616,0,224)px，按主体右缘外8dp定位，未受按钮窗或移除扩展影响 |
| 主体内缩放 | 输入框/缩放同一个主根，源Activity无45×45px独立缩放根；微移2/2px为642×898，停住三次保持，放大80/50为720×946，缩小−10/−8为630×888，真实硬件frame-commit及固定主窗offset通过，松手不重居中 |
| 按键与会话 | 缩放后按按钮根内实际图标坐标触摸分离成功，独立翻译窗无动作附属根；附属优先、尺寸复用、遮挡后聚焦和空选区静默继续通过 |

测试结束关闭仅自有窗口、恢复临时语言默认值、清理测试APK、远端/本地图片与冻结安装副本，保留脱敏日志。窗口尺寸、身份和系统偏移已证明，最终头显层次感/遮挡及空间射线手感仍需实际体验；本轮未扩大网络服务、性能或完整设置验收范围。

---

[后篇：翻译面板与独立窗口（2）](translation-2.md)
