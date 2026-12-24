# 侧栏、拖动滚动与防误触（1）

[首页、窗口与系统协作](README.md)

## 侧栏箭头点击展开与手眼入口

2026-11-02，用户接受手眼额外捏合一次展开，并报告能看见箭头却点不到。源码确认收起箭头只有Image和原生悬停效果，没有clickable；展开只监听指针Enter/Move/Exit。WindowHandGuard只拦源Activity，Augment本来独立，故本轮在公共侧栏补完整箭头点击层，不关闭防误触或更改全局输入设置。

沿用Spatial BOM6.1.9、单透明Adaptive Augment及实际24×40dp收起尺寸。箭头原生Highlight和clickable仅在小尺寸实际到位、箭头完全显示且没有缩放/移位时挂载；手眼捏合经过正常点击后再真实扩窗。正向手眼事件不进入鼠标悬停门控，避免按下期间尺寸变化；点击展开保持打开，扩窗/鼠标Exit不关闭，底部向左箭头明确收回，移位清除保持。鼠标仍移入展开、移出收回。底部收起入口复用原箭头旋转180°，48dp热区、24dp可见图标，与功能按钮同样8dp间隔；自然高度包含该48dp入口及8dp间隔，宽64dp保持。扩/缩窗两侧透明硬件帧提交和早按晚放拒绝继续保留，未采用大画布裁切、注视回调或定时猜测。

最终Debug构建、模块边界及窗口198项JVM通过；新增状态回归覆盖点击展开跨Exit保持、明确关闭、小帧后无需移动可再点开、移位解除保持及鼠标原关闭行为。相关三文件样式检查0错误/0警告，继续由外层PicoTheme提供原生主题；白#FFFFFF/蓝#409CFF为既有应用控件色，Augment关闭材质且无新增底板。最终APK SHA-256=09f7fd1d4d2c6e8f89d6b3abc9f6c0d14a221dd4cdb597a68e80c1d31b8d103a，保留数据安装，设备安装摘要一致，未使用Android Release。

最终包正常应用中心入口打开自有空播放器，不载入图片/媒体/用户文件；当前只显示滚动、键盘和翻译，缺少锁入口时没有擅自启用保护偏好。真实Android触摸分发证明：小根48×80px且箭头可点；点箭头实际扩为128px宽并等到controlsReady；点击展开跨悬停Exit保持；滚动按钮能改变状态并精确恢复；点底部收起入口恢复48×80px，保持标记解除。展开View截图为128×464px并确认原图标和向左收起箭头；View截图未执行系统原生hover，圆环可见性不能据此判断。另在一个自有源窗验证鼠标Enter加真实位置移动能展开、Exit能恢复小根，当前进程crash buffer未见FATAL EXCEPTION/Fatal signal。

首轮夹具假定锁入口存在，已在未操作功能前停止并关闭自有窗口；第二轮手眼等价触摸链通过，但鼠标夹具只生成初次Enter，未满足收起后新移动的规则，未记鼠标通过。按已有门控证据改为明确Enter加位置变化，单独复验鼠标项通过，不重跑已通过的触摸链。所有本轮自有窗口均按各自稳定WindowId关闭，设备捕获和本地临时源码/图像/日志精确清理，用户窗口、数据和全局设置保留。

以上证明最终Debug的Android触摸/鼠标点击链、应用像素和真实根尺寸；实际眼手注视命中、捏合操作、独立按钮圆环及最终空间碰撞仍待用户头显确认，未标完整眼手验收通过。P6-031继续进行中，不扩大G0～G6、应用审核或Android Release范围。复现使用Debug hand_protection_state确定唯一自有sidePanels.rootId，hand_protection_click的button=handle/collapse默认投递触摸；button=scroll改变当前滚动状态，必须恢复原值；side_panel_hover的enter/move/exit仅生成鼠标事件，不能冒充目光。

## 侧栏原生剪裁独立实验

2026-11-02，用户要求验证主窗右侧Augment经原生剪裁实现注视展开时，收起区域是否仍参与相邻窗口碰撞。本轮最终独立Debug包com.zkwz.spatialstudio.clipprobe版本3：普通不透明主窗880×600dp；Augment锚定右侧中点、CenterLeft、向右偏移8dp，真实画布640×600dp，收起原生clipShape显示24×40dp箭头，注视展开完整可见观察区域，移开收回。只有Augment参与裁切，主窗不裁切；四个诊断按钮沿用产品图标、48dp热区、24dp图标、白/蓝状态和原生细圆环，仅改变实验状态。

Spatial BOM6.1.9及6.1知识线，依据[官方中文空间悬停说明](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_内容布局与呈现_为-2d-内容添加空间效果_空间悬停.md)与[同版Augment API](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.window/-augment.html)。原生空间悬停是提交给系统的效果描述，不能作为客户端注视回调驱动真实窗口尺寸。实验关闭Augment材质背景，不读取目光或以隐藏View推导系统状态。

最终Debug构建、样式检查0错误/0警告；APK SHA-256=81b98f2d8c570259f5eea8d95b4d706388ffa4740cb273839705f63090568f2a。目标固件6.2.0，独立包覆盖安装Success、冷启动Status=ok；最终640×600dp版不继承前版64×232dp附属根的WindowManager测量记录。用户头显反馈：裁剪时碰撞体积始终存在，未展开时没有减小，不符合要求；这是用户实际观察，本轮未采集最终空间像素或完整输入矩阵。

结论：否决固定大画布加原生裁切的产品方案，不能用视觉收起冒充真实碰撞缩小。用户已明确结束实验，不再构建、开窗或补测。独立实验包已卸载，所属主窗与Augment随之关闭，本轮tmp/gaze-clip-probe源码/APK/报告及侧栏编译临时日志已清理；不重装或修改普通SpatialStudio和用户数据。产品保留真实24×40dp收起、展开才增大Augment的约束；已完成的原生注视反馈加捏合展开实现见[后续产品证据](#侧栏箭头点击展开与手眼入口)，仅注视即真实扩窗在当前公开接口下仍无已验证实现。P6-031继续进行中，不扩大G0～G6，Android Release不在本轮范围。

## 应用窗口防误触与侧边控件

2026-10-29，P6-031；目标PICO OS6.2.0、Android16/API36、arm64，BOM6.1.9及Spatial UI1.2.5。当前实现仅在Linux应用和Host播放器显示右侧控件，SpatialStudio管理面板不显示锁。设置→输入提供“防误触”分组、“防误触模式”开关；开启后显示“默认上锁”选择按钮，只决定随后创建的应用窗口，不改变既有窗口。两项偏好均默认false，单飞、串行AtomicFile提交成功才发布，失败保持原值和文件；关闭总开关解除所有既有锁定。

锁在键盘上方、间距12dp，按钮组居中，仅一项时独立居中。两个按钮分别使用独立圆形Augment，避免一个长容器让悬停区覆盖两个按钮；增加/移除采用淡入淡出及缩放，偏移220ms过渡。未锁为48dp圆按钮，锁定且无悬停时显示白色10dp圆点；眼动或鼠标悬停后平滑放大为48dp闭锁图标，移开缩回，点击解锁。锁使用稳定48dp圆形交互位，组布局预留展开尺寸，避免悬停时移位、目标变动或覆盖相邻键盘；全功能键盘实际展开后入口仍缩为10dp，关闭恢复。不能以显示请求成功冒充真实展开。

一手资料为[交互方式的切换](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-design_输入与交互_交互方式的切换.md)、[自定义空间交互事件](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_交互_自定义空间交互事件.md)、[Augment](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_空间窗口类_augment.md)及[空间悬停](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_内容布局与呈现_为-2d-内容添加空间效果_空间悬停.md)，结合锁定SDK制品和目标framework核对；中文索引声明OS6.1，不代替OS6.2实测。本机没有可用PICO skill，网页访问失败后从同一官方HTTPS站点有界直读。系统播放器com.picoxr.videoplayer3.1.0、versionCode1035239818、APK SHA-256为8f930fb3758806fe98e006d8a6e6827648e7d1776d43bdb2624c050b3d9a3932；只读确认PlaybackLockButton/LockButtonAugment用应用自有isLocked状态决定播放区手势行为，没有据此宣称存在公开通用窗口锁定SDK。

用户指出此前白点可点击但注视和鼠标均不展开，原因是只改了布局尺寸，没有提交展开效果。当前采用官方SpatialHoverEffectGroup为白点及闭锁图标共享独立悬停状态，spatialHoverEffect同时控制缩放和透明度；稳定圆形点击层保留交互，图标层不单独接管点击，键盘不加入锁的悬停组。官方空间悬停文档明确由系统在客户端外评估且支持所有交互器，因此不使用眼动回调或采样来驱动界面。最新Debug已保留数据安装，侧边真实触摸分发验证点击解锁及再次上锁通过；眼动/鼠标实际展开和移开收回仍待用户头显确认，客户端截图不能证明系统执行的悬停效果。

内容点击在Activity的Window.Callback中过滤，先于LinuxSurfaceSink、截图与宿主UI分派。通过SDK的getSpacePointerInfo读取原始interactionKindExtra枚举名，包含OS6.2新增而Spatial UI1.2.5转换会丢失的HAND_RAY_SELECT/HOVER；HAND_/HMD_/HEAD_/GAZE_按眼手处理，GAZE_HANDLE_、HANDLE_、POINTER_继续放行。无空间标记时仅触屏finger归手，SOURCE_MOUSE触控板finger保留；不能将SOURCE_MOUSE或POKE一概归手。反射仅读取原始枚举，不记录输入正文、视线或空间样本。

空间悬停由系统在应用外处理，单纯拦截点击不能消除高亮；当前对主内容及其弹层应用官方disableSpatialHoverEffect(locked)，锁定时同时关闭内容区空间悬停效果。弹层在指针Initial阶段额外消费眼手事件；侧边锁点和键盘入口不加此修饰，保留交互。这是关闭内容区空间悬停效果，不是全局关闭设备眼动追踪；头显最终高亮是否完全消失仍待目视确认。

锁定仅取消已送达手势并配对释放手势按钮，残留UP消费至结束，不释放鼠标拖拽或键盘修饰键。状态按稳定WindowId和SavedState保存，首次等待两个偏好加载后采用默认状态，不能由初始false覆盖重建值；默认开关改变不重新锁定现有窗口。销毁恢复原Window.Callback并清理事件，侧边Augment保留自己的回调以便解锁。

既有Debug设备验证：217项JVM、模块边界及构建通过，APK SHA-256为c7348cb916440faa3f225f838ff03c33f4275ed0726afbb32a6ad2bdd604d9d5，同签覆盖且dataReset=false。11项真实Android MotionEvent/Window.Callback检查通过，包含原字段可读、禁用直通、锁定取消、迟到抬起、手势中途解锁、鼠标/触控板/手柄来源放行及鼠标拖拽保持。正常GuestAppLauncher启动的自有foot固定计数夹具证明未锁三类来源累计3/3；侧边真实触摸锁定后，手指保持3/3、鼠标4/4、手柄来源5/5；重建保留锁定，关闭功能恢复手指。夹具只保存计数，不记录文字或坐标，已精确关闭并删除Guest夹具和结果。手柄来源注入不等于实体XR手柄验收，旧布局结果不冒充新独立Augment的完整回归。

后续Debug已在目标设备观察到播放器持有真实HostPcInputView输入连接，full=true、connection=true、原生View及Window均实际聚焦，固定F1私有协议按下/释放被接收；两个控件具有独立root，density2下锁为96×96px、键盘真实展开后为20×20px。初次尝试只创建Compose平台会话，出现键盘已显示但工厂未产生输入连接，已改用真实AndroidView编辑端点。当前路径栏使用HostPcEditText保留原生编辑、选区及Go动作；非编辑区域由独立原生端点接收控制键，Space暂停/继续、方向键前后5秒，Windows VK先转换Android命名空间；失焦、连接替换、模式关闭配对释放并拒绝旧连接，不复用Linux evdev值。

最终Debug SHA-256为858ac174aa2390a09dface33fd4e3a441bc147b80ae1ef75e445726376839163，219项JVM（app122、window-host97）、模块边界及assembleDebug通过。2026-10-29部署曾因Windows ADB冷启动被项目包装器旧2秒上限截断而失败；延长首次启动等待后设备正常枚举。脚本已改为首次最多8秒、全部恢复共用12秒截止时间，低于发现调用15秒预算，22项配置/路由测试通过，包含真实3秒延迟启动回归；未修改防火墙或本机连接配置。

该制品经项目设备入口同签覆盖安装，dataReset=false，设备APK摘要与本地完全一致，rootfs/home及应用数据未清除。正常应用中心入口只创建一个自有Host播放器，临时将“默认上锁”设为true，创建后实际locked=true，随即恢复用户原false且既有窗口仍锁定；通过真实Augment DecorView→Compose点击分发解除锁定，再次点击恢复锁定。两个侧边root独立，density2下锁的稳定交互位96×96px，键盘入口96×96px；锁点可见尺寸由系统空间效果控制，不能以Native View尺寸冒充最终可见尺寸。管理面板没有锁的回调或入口，11项真实Android输入过滤检查通过，主播放器PixelCopy画面正常，截图私有缓存已精确删除。测试播放器保留为锁定供用户观察，键盘full、防误触开启及默认上锁false保持。

眼动/鼠标悬停展开闭锁图标、移开缩回、内容高亮消失和按钮动画仍待用户头显确认；此前修复的路径栏Ctrl+A/字符/删除及旧连接、原生播放快捷键尚未完成本版专项动态验证，不因本次锁控件检查而标通过。新版未运行完整应用/GPU/媒体矩阵，历史P6-028的62/62及用户键位结果保持原版本范围，G0～G6整体和Android Release不在本轮范围。后续仅在同一自有窗口检查受影响行为，不关闭用户窗口，不记录路径正文、视线、候选或按键正文。真机复现使用Debug的hand_protection_test/state/settings/click/pointer、host_pc_focus_path/editor_test/key/close及既有键盘/媒体入口；只读系统APK、DEX、framework和反汇编均已清理。

## 眼手与手柄滑动滚动

2026-10-29，用户报告Linux应用中眼手捏合移动或手柄长按扳机移动变成鼠标拖选文字。代码事实为LinuxContainerActivity将DOWN/MOVE/UP转为BTN_LEFT及pointer motion，足以解释该语义；原实体来源和最终手感仍须独立验证。用户比较方案后明确选择“滑动滚动”，优先解决拖选，不要求本轮提供真实触屏事件。

问题与停止线：确定空间拖动的输入类型、增加独立按窗按钮，并以真实应用滚动及不误选文字取证；不改应用、不升级SDK、不增加多点触控或平板桌面。固定Spatial BOM6.1.9，项目知识选择6.1，官方知识包6.1.2；使用PICO Spatial skill及匹配知识包，当前会话未提供PICO知识MCP工具。在线中文llms和直接页面未取得有效正文，按有界回退停止，不将新固件输入行为标为已证明。

一手依据：[Wayland核心输入协议](https://wayland.freedesktop.org/docs/html/apa.html#protocol-spec-wl_touch)区分pointer button/motion、axis和touch，finger滚动结束发送axis_stop。[GTK3.24 ScrolledWindow](https://docs.gtk.org/gtk3/class.ScrolledWindow.html)支持触屏拖动与惯性滚动；[Qt触屏事件](https://doc.qt.io/qt-6/qtouchevent.html)要求控件接受触屏且默认可能转为鼠标事件，[QScroller](https://doc.qt.io/qt-6/qscroller.html)须应用接入。因此不能假定所有桌面应用都有可外部切换的平板模式。本轮采用Host连续滚动兼容路径，名称为“滑动滚动”。[Android手势移动规范](https://developer.android.com/develop/ui/views/touch-and-input/gestures/movement)的touch slop用于区分轻点抖动与拖动；匹配PICO知识包的体感交互说明捏合移动为拖动，不代表Linux会自动收到滚动。

当前产品使用“拖动滚动”名称，提供功能缺省开启、启动滚动缺省关闭、应用记忆缺省关闭，入口与鼠标扩展见[统一窗口工具](side-2.md#鼠标拖动与统一窗口工具)。轻点松手发一次点击，超过系统移动阈值后只发起点锚定的finger连续双轴距离，保留历史时间与双通道去重。失焦、尺寸变化、切换、取消及销毁停止滚动且不补点击，保留尾事件令牌。Finger双零经既有JNI转为axis_stop，不声明wl_touch；滚轮与触控板保留原路径，使用文本拖选、滑块和拖放时关闭本模式。以下650项与653项均为各自首版APK的证据，不证明新收纳组件或最新空间交互通过。

加入总开关前的Debug1.0.51保留数据安装至Swan PICO OS6.2.0/Android16/API36，设备与本地APK SHA-256均为02c4c7b34df0779874610c1e64e71a789f5b87a0f1047110249081449bc7b620。完整Debug构建、650项JVM（窗口122项，含11项新增专项）、模块边界、Rust及后置Gate通过；基础smoke13.9秒通过，rootfs/overlay20260815保持READY，无数据重置，未运行图片/视频或完整GPU窗口矩阵。

定向真机使用原Mousepad程序、正常Guest启动链及独立XDG测试配置。默认关闭和原拖选、实际按钮切换通过；恢复显示后，眼手来源合成拖动使文本滚动且无选区。另8项全部通过：手柄来源合成拖动改变114620个内容像素且无选区；鼠标拖选保留109599个选区像素；取消手势不变更选区；轻点清为0个选区像素；关闭模式恢复眼手拖选；真实Surface/Activity重建；重建保持开启；三个独立圆控件均96×96px（density2下48dp）。11项真实Android MotionEvent/Window.Callback保护回归通过，未改保护偏好。合成输入证明Android→Host→Wayland→实际GTK应用链，不代替实体眼手/扳机手感、其它工具包或头显光学合成验收。

取证与清理：普通配置首窗出现既有会话恢复询问，未选择恢复或丢弃，精确结束本轮独立进程后改用隔离配置；顺序共启动两次，最多一个自有窗口。初轮截图停留在未聚焦/不可见时的旧Surface画面，已通过正常“显示窗口”入口恢复并读取实际像素，未调整产品可见性策略。最后仅丢弃本轮临时文档改动，关闭自有窗口，删除测试文件、独立配置及设备抓图缓存；保留用户原恢复数据、rootfs、home与应用配置。另一个会话同时维护截图任务，保留其代码和证据范围；本任务功能未提交，迁移指南清理按独立要求提交。

待验：用户实体眼手/手柄的滚动方向、速度及空间按钮观感，真实物理鼠标/触控板并用、其它工具包及长期使用。应用自行解释滚动距离与惯性，不宣称固定一比一拖动或原生多点触屏；不扩张G0～G6、应用审核或Release成绩。

### 设置功能总开关

window.dragScroll控制功能可用性与入口，沿现有单飞、Mutex与AtomicFile保存，写入失败不发布，未知字段保留；Application只在偏好就绪后发布，LinuxActivity未加载前不可用。关闭取消现有手势、退出滚动并隐藏按钮，重新启用只恢复入口。设置就绪前或隐藏入口时，旧SavedState也不能提前开启输入转换。用户随后明确拆分三项设置，当前缺省值为true/false/false，记忆仅记录主动选择，以稳定appId恢复且优先于启动默认，详见[最新验证](side-2.md#鼠标拖动与统一窗口工具)。下列653项和默认关闭操作为11ebd994版证据，不能视为当前缺省配置。

完整Debug构建、653项JVM（app126、窗口123）、模块边界及后置Gate通过；新增设置测试覆盖默认/非法值、持久化、未知字段、单飞和保存失败。最终Debug保留数据安装，设备与本地APK SHA-256一致，为11ebd99456f650c1e4b0f94009df3852c801c8f1598a7e7bfa48b6b6cde2033e。真机仅正常启动一个自有终端窗口，沿真实功能页Switch和窗口侧边按钮完成11项检查：缺省关闭且无按钮、功能页开启即时显示、磁盘重载保持开启、窗口切换可用、开启状态与窗口模式重建恢复、关闭隐藏按钮并退出已开启模式、重载保持关闭、重新开启不恢复旧模式、关闭状态重建不出现入口、交付状态保持关闭；另校验安装摘要一致。

实际设置页PixelCopy确认中文标题“滑动滚动”、开关“启用滑动滚动”和简短按钮说明，开启与关闭状态均取证；不以宿主Window图替代PICO毛玻璃或光学合成。测试只关闭本轮终端，临时截图及设备缓存已清理；总开关最终关闭，截图、键盘和防误触偏好保留。前节650项JVM及原手势/基础smoke成绩仍归其明确APK，本轮不重复图片/视频或完整GPU矩阵；实体手感、头显观感及Release范围保持前节边界。

---

[前篇：文档保存与关闭请求](close.md) · [后篇：侧栏、拖动滚动与防误触（2）](side-2.md)
