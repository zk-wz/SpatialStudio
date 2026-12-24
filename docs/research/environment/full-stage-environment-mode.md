# Full Stage常驻透视与场景渐变

[环境、透视与资源](README.md)

更新：2026-11-05；P6-040-I05/I06/I07。用户报告透视与虚拟场景往返时短暂出现夏塔古道且切换生硬，随后接受常驻Progressive Stage；现已停止锁定尝试，改为要求返回透视时将系统当前沉浸度重置为100%，公开接口缺口见下方边界说明。当前实现移除按选择重建Stage的协调器及管理Activity交接，场景选择、清除、取消与换景均在同一个Stage内处理；本轮Debug静态交付不将运行效果标为通过。系统0%仍影响全部Stage实体，不以本方案宣称窗口豁免或重启已停止的选择性沉浸度实验。

## SDK与范围

沿用BOM6.1.9及SpatialUI1.2.5，不升级依赖。[StageStyle](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/platform/com.pico.spatial.ui.platform.containers/-stage-style/index.html)中的Progressive提供原生0～100调节，现版不支持在活跃Stage原地改变样式；StageImmersionManager只读取及监听比例，StageParamsUpdater没有公开更新方法。产品Full入口统一打开Progressive100，无场景时由[PortalComponent的PASSTHROUGH背景](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-portal-component/index.html)显示真实环境，不能用Progressive0隐藏整个工作区来代替。

Portal背景属性在6.1.9属于实验API，按已核对的官方实验接口指南notes-for-using-experimental-apis在Application声明pico.spatial.use_experimental_api=1。该标记不符合官方PICO Store上架要求；本轮只交付Debug及用户手测，不构建或验证Android Release。知识图谱匹配6.1资料后已读取官方Portal、Opacity及实验开关指南，并核对锁定SDK公开签名；中文llms仍不可达。托管代码生成入口未接受当前输入合同，不作为验证证据，构建按本仓库Linux Gradle入口执行。

## 透视背景与层级

PassthroughBackdrop持有唯一一对Portal/PortalWorld。主Scene内的Portal表面使用32米半径球体、双面显示、关闭实体穿越与交叠裁剪；Portal表面与其兄弟PortalWorld均保持Stage坐标的单位变换，不跟随头部移动目标世界。完整环境根挂入PortalWorld，原始资源层级、规模、内部变换及既有眼高补偿保持；应用窗口、工具栏、碰撞与输入留在原Scene owner，不移入PortalWorld，不增加WindowContainer或系统拖柄。

Portal表面继续使用已获用户确认的EnvironmentDrawOrder远处参考策略，将背景放在全部窗口及控件之后；环境内部也保留既有排序适配。窗口的深度/羽化与置顶策略保持。只对环境专属父节点使用[OpacityControllerComponent](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-opacity-controller-component/index.html)；官方说明它影响模型及粒子后代，但不影响PortalMaterial。因此Portal持续显示真实背景，窗口和Portal本身不参与场景alpha动画。球体内全视野透视、PortalWorld坐标、IBL及最终层序仍待头显确认，不能由编译或签名推导。

## 准备、过渡与资源寿命

两个Full入口等待场景目录就绪，只预检和预约透视背景，不再等待整个保存场景加载完成才进入。Portal的实验接口或资源创建失败会在关闭Shared之前失败；正常入口由新Stage消费同一预约，入口finally只回收未消费对象。系统直接恢复Stage没有预约时按相同工厂创建背景。新工作区ready依赖原首页真实帧及定位，不再等待保存场景，用户可在透视下查看进度或取消。

开始下载/导入/校验时，旧场景沿现有Compose显示帧时钟用650ms平滑曲线渐隐至透视，旧模型继续保留供失败/取消恢复。候选具备已校验本地文件后，串行完成AssetBundle预载、Entity完整加载、模型/环境光计数核验和交互剥离；挂载只等SpatialView接入及本次有效眼高，不等首页纹理。新环境以零alpha接入PortalWorld，交还显示帧后再用650ms曲线渐显；这是应用层提交顺序，不冒充独立GPU完成fence。渐显完成且ticket仍匹配才提交active状态和选择记忆，再释放旧根及Bundle。

快速改选时，上一候选即使已部分渐显，也由Scene寿命持有并先渐隐到透视再释放，不能在取消协程的finally突然销毁可见像素。每个Scene的资源准备由Mutex串行，旧的不可立即取消IO清理完成后才放行下一次准备。下载/加载取消或失败恢复保留旧景，清除偏好失败也恢复旧景；选择保存失败沿原语义报告未记忆，不能宣称下次一定恢复。清除成功只渐隐并释放场景，Portal持续存在；下次打开仍为透视。

Stage退出时分别关闭已显示/在途环境、排序租约、Portal根、Mesh及Material，未接入的候选在Main的finally释放；磁盘/网络继续在IO，Entity操作及关闭留在Main。原rootfs/补丁/环境统一缓存与固定GitCode目录不变。原Back/Shared确认、switchConfirmed和restartLauncher不承担选景，也未因本轮改动改变。

## 已有失败证据与诊断

2026-11-05先前的I06记录确认关闭唯一可见Stage后新Stage及恢复入口被Android BAL_BLOCK/102拒绝。随后交接v1仍在管理窗口可见时误报bridge_lost；v2采用真实Activity租约后，用户实际操作的已有摘要出现完成的recreated，但用户继续报告中间闪景。这些记录分别证明失败或已进入的事务阶段，不能合并为视觉验收通过。现选择路径不再调用recreateEnvironmentStage，不再使用launcher交接或关闭Stage。

用户已触发记录在12:08:43.747Z、12:08:51.939Z及12:08:55.438Z有recreated；后两次是ArtGallery与透视往返，没有再次attached XiataAncientPath。关闭Stage后露出Shared Space背景是闪景来源推断，具体背景身份没有独立画面证据。固件静态路径确认SceneManager.switchScene经NativeLoaderRuntime.loadScene准备资源，SceneBinderManager.sceneLoaded2WS通过SystemEnvSDK.envLoaded向WorldSpace发送scene_id/scene_state/scene_info及0x7d2回执；没有证明普通UID可调用其内部协议或完整原生渐变实现。REA Android提供器缺少调用方JADX，回退到既有Android SDK apkanalyzer及已校验固件，不将回退文本称为REA反编译Evidence。

## 双向切换闪景与平滑过渡评估

用户已明确接受新语义：同一个Progressive Stage内透视/场景切换，透视时系统调节不再禁用。实现删除WorkspaceEnvironmentMode及EnvironmentStageLaunchers，把新旧景与部分显示候选的过渡集中于ImmersiveEnvironment，透视底层始终存在。固定策略摘要为persistent-stage-passthrough-fade-v1，记录fade_out/passthrough/loading/fade_in，不记录位姿或输入。具体效果仍待用户手测，I07保持待验证，不能将移除重建等同于已证明无闪景。

## 切回透视恢复100%的接口边界

2026-11-05用户明确停止继续尝试动态锁定，新的唯一调整目标是从虚拟场景切回透视时，把系统当前沉浸度设为100%，不保留此前比例。动态锁定从当前待办移除，不继续原生逆向或性能试验；既有静态证据保留在[当时记录](../../evidence/environment/immersion.md#full场景渐变放慢与沉浸度锁定静态评估)。

这个目标需要运行时写入系统当前比例，区别于锁定开关，但公开SDK6.1.9同样没有提供写入口。[StageImmersionManager](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/platform/com.pico.spatial.ui.platform/-stage-immersion-manager/index.html)只提供currentImmersionLevel、上下限读取及监听；[Immersion声明](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.dsl/-immersion/index.html)的defaultValue不是运行时setter。产品Main的default本来就是100，只在打开Stage时初始化，不能在存活Stage清除场景时再次生效。

因此P6-040-I09在当前公开SDK范围列受限，切回透视自动100%未实现；实际行为仍保留系统当前比例。不能只修改应用内IntState、偏好或已是100的默认参数就宣称完成，也不为这次重置恢复曾引起退出Full/闪景的Stage重建。当前只能由用户通过系统控件手动回到100%；本轮没有修改运行代码、构建、安装或动态测试，650ms渐变保持。

## 验收边界

本轮交付见[常驻Stage静态交付](../../evidence/environment/immersion.md#full常驻stage透视与场景渐变静态交付)。静态核对单Stage选择路径、公开接口、实验声明、资源所有权及原退出事务；Debug构建、模块和仅安装分别记录。Agent不启动、复现、截图、注入、操作Guest或运行主机/设备测试。手动确认初始与保存场景加载时透视可见、两个方向及换景无Shared背景闪现、渐隐渐显、快速改选/取消/失败恢复、窗口与输入保留、跨退出记忆，以及系统部分沉浸与既有全部实体受影响的边界；I04黑屏、I02高度和性能Gate保持各自待验。

## 自定义照片场景的一次性100%要求

用户要求切至180°全景或2D照片场景一次性将系统沉浸度设为100%，随后仍可自由调节。复核固定6.1.9 `StageImmersionManager` 的公开类签名，仍仅有IntState读取、min/max及监听，无当前比例setter；已有默认声明100仅初始有效。原自动写值能力受限结论不变。通过公开`LocalStageImmersionManager`读取实际比例，切至照片场景完成时若低于100%则显示一次系统通知，不阻止加载、不锁定、不改应用内状态冒充系统设置。

## 自定义照片锁定100%的运行时边界

用户进一步要求照片场景锁定100%、其它场景允许调节，并明确移除提醒。复核6.1.9及6.2.8官方StageImmersionManager/StageParamsUpdater/SpatialNavigator公开文档及固定6.1.9类签名：Full/Progressive为openStage时的style，Full定义为关闭系统视频透视；Progressive的上下限/默认值为Stage声明参数。StageParamsUpdater无公开样式/范围更新方法，StageImmersionManager仍只读，因此不能在同一已打开Stage按场景实时锁定/解锁。不能恢复曾被停止的Stage重建作为无缝切换，不能伪造系统状态或隐藏调节按钮冒充锁定。删除自定义照片的额外提醒，保留现行Progressive。

2026-11-27 用户最终改为切到自定义场景时仅检测并提示。沿公开StageImmersionManager实际current/max读值，场景成功切换后一次比较，低于最大显示指定系统通知，不循环提醒、锁定或设置比例。

2026-11-27 用户反馈没有看到一次性提醒，明确要求每分钟再次提示。有效自定义场景由已实际生效的activeId且场景事务Idle确定；订阅公开SDK当前值，初次不满或从满值下降立即显示，持续不满每60秒再显示，满值或离场取消，不使用自定义比例、禁止锁定。记录SDK真实读值和通知发起事件用于下次定位，不宣称发起即光学可见。

2026-11-27 用户再次未观察到提示。只读取得其既有日志，两次自定义场景生效均为observed current=100/max=100，无requested；固定6.1.9 platform AAR的公开StageImmersionManager实现字节码显示onStageImmersionChanged在listeners为空时直接返回，之后才更新MutableIntState与派发回调，因此仅订阅IntState不能启动其读值更新。通过公开add/removeImmersionListener在Stage组合生命周期内注册监听（含其它场景，以便切换前保留真实值），记录回调数值，保持原通知条件和每60秒节奏。此为静态根因证据，未证明新APK实际收到旋钮回调。

