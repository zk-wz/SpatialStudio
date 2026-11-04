# Full Stage环境加载与画面保留

更新：2026-11-04；P6-040-I04。用户确认环境遮挡已解决，但明确复验入口预载版后仍先长时间黑屏、之后才可能出现环境，前版未解决加载黑屏。本次继续静态修改、Debug构建及仅安装，不启动应用或测试；I03按用户反馈解决，I04继续开放，Android Release不在范围。

## 原因与SDK约束

原先两个入口读取已保存选择后立即openStage(Progressive)，Stage默认100%关闭透视；随后才在ImmersiveEnvironment.activate开始文件校验/准备，并等待首页定位及真实Host GPU帧，再打开Bundle和实例化模型。即使场景已经下载，校验、资源解析和模型创建仍全部发生在关闭透视之后，形成可见空背景。该静态顺序与用户现象一致，不把秒级耗时全部归因于同一个GPU阶段。

项目BOM仍为6.1.9。[SpatialNavigator.openStage](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/platform/com.pico.spatial.ui.platform.containers/-spatial-navigator/open-stage.html)规定存活Stage不能改style；[StageImmersionManager](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/platform/com.pico.spatial.ui.platform/-stage-immersion-manager/index.html)只提供读值及监听。Progressive零值会隐藏纯Stage工作区实体，不能作为Mixed替身，也没有公开的主动0→100控制入口。本轮不更改系统沉浸度、不自动重建Stage、不接入内部系统接口或恢复实体豁免实验。

采用加载完成后再进入Full：继续显示当前Shared画面，包括其原有透视或系统背景；不是冻结一张头显截图。资源准备结束后才打开原有Progressive Stage，保留100%默认及用户的系统调节能力；没有选择时仍直接使用Mixed。进入前的原画面由既有容器继续正常呈现，不新增承载窗口或系统底柄。

SDK公开AssetBundle.preloadModel用于提前准备大模型资源；[Entity.loadSuspend(modelName,bundle)](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-entity/-companion/load-suspend.html)返回模型根，后续通过SpatialView实体层级挂载。官方中文llms与AssetBundle在线页面未取得，使用匹配6.1本地资源指南、精确6.1.9 Entity文档及已安装SDK的公开方法字节码核对；没有引入只存在于私有反编译结果的API。预载与Bundle读取在IO，实例化及组件访问在Main，不把主机线程等待当成设备首帧证明。

## 进入与恢复

显式切换在WorkspaceController设置switching后先执行仅IMMERSIVE目标适用的准备回调，此时原窗口尚未销毁；入口恢复在原默认容器中执行同样准备。app的SpatialEnvironmentController按已保存选择复用或准备带ticket的已校验候选，只负责文件、缓存和状态；窗口层负责SDK资源，提前preloadModel并loadSuspend实例化完整模型，禁用候选根，再核对模型/环境光计数并移除碰撞及交互。准备失败或取消在打开Stage及销毁原窗口之前收敛，保留已有数据和已保存选择。

EnvironmentPreparation只保留一份短期入口预约，绑定最新候选ticket和摘要；来源保持租约避免Stage激活前被清理。Stage就绪后取得同一个已创建的Entity及Bundle，不重新下载、打开Bundle或实例化第二遍。未消费预约在拒绝、取消、异常或入口结束时销毁模型并释放缓存；已消费模型的所有权交给当前环境，来源租约在激活后释放。资源使用期保留Bundle，先销毁实例再releaseModel及close，避免预载缓存永久留在宿主。

入口预载版仍把环境眼高和挂载放在scene.presentationReady之后；该条件还需要home_frame及home_texture。因此打开Progressive100后，即便预约模型已准备完毕，也会因首页独立纹理尚未就绪而保持空背景。用户复验已证明前版没有消除黑屏；静态只能证明这条多余的依赖存在，不能证明它占据用户全部等待时间或排除驱动首次提交。

现将环境定位原点交由ImmersiveScene在SpatialView接入后，从本次STARTED/SUPPORTED真实HMD样本采集并冻结；与首页绘制、Host纹理和GUI是否就绪无关。环境候选出现即领取入口预约或开始异步加载，不再以presentationReady作为启动或重启条件；仅挂载等待上述有效原点，完成眼高外层、背景排序及启用后确认environmentAttached。首页仍按自己的真实GPU帧条件确认工作区就绪，不使用计时器、固定高度或Entity.valid冒充已显示。

此路径也覆盖系统直接恢复Stage且没有入口预约的情况：收到已校验候选后立即加载，不再先等首页再加载。它没有把系统恢复改成Shared，也没有实现SDK不提供的活跃Progressive临时透视开关；不能对该路径宣称加载期间一定可透视或完全没有黑帧。进入前的预约、失败保留原画面及Full内旧景保留策略继续使用，最终头显像素仍待用户确认。

attached摘要增加固定load_policy=environment-before-home-frame-v2、是否复用入口预约、候选处理至挂载耗时及挂载时首页就绪布尔值，只为后续区分等待阶段，不输出位姿或文件路径，不采集运行日志。此耗时包含加载及等待定位，不是GPU耗时或头显可见时间。

## 切换与清理线程

用户随后反馈打开时闪退；只读设备既有崩溃缓冲发现IllegalStateException：DefaultDispatcher-worker在PreparedEnvironment.close访问Entity.valid，违反SDK主线程要求。调用链为WorkspaceModeButton的finally→WorkspaceStageEntry.close→Reservation.close→PreparedEnvironment.close；Application appScope默认Dispatchers.IO，reserve内部切换Main只影响该挂起调用，不会改变调用方恢复后的线程。异常清理又在finally抛出，导致进程直接退出；仅撤回羽化优化无法修复这条入口路径。

WorkspaceModeButton仍由Application作用域持有，显式launch(Main.immediate)执行整个切换与finally清理；WorkspaceController.switchConfirmed本身也将事务切入Main.immediate，覆盖窗口/Stage调用及未来不同线程调用者。两个层次分别约束入口清理和事务内部，文件校验、下载及AssetBundle预载仍由原IO实现承担。正常、失败及取消沿同一Main清理，不捕获并忽略线程异常、不清用户数据。

锁定6.1.9 SDK字节码确认Entity.isValid入口调用checkIsMainThread；[Android协程指南](https://developer.android.com/kotlin/coroutines/coroutines-best-practices)说明withContext只切换所包围的工作及外部作用域可保留Application生命周期。官方中文llms本轮仍无法读取，不把其它版本语料当本项目合同。记录与恢复版摘要见[切换清理线程修订](device-validation-phase6.md#full-stage切换清理线程导致闪退静态修订)；只分析用户已触发的记录，未重新启动或测试，入口和羽化恢复仍待用户确认。

## Full内换景

下载、校验和同样的SDK资源预载期间，保留当前可见环境及其Bundle；候选实例在准备和设置背景层序期间始终禁用。核对请求仍有效后一次启用候选，再销毁旧环境及其资源，之后才applied并记住新选择。失败、取消及迟到请求只释放候选，不清空旧景；同ticket的暂停/恢复不重复创建已在使用的环境。当前系统沉浸度、原模型变换、窗口层级、已验证的遮挡修订和Back/Shared退出分支保持。

## 交付与待验

构建、静态检查、安装及APK摘要以[解除首页纹理等待修订](device-validation-phase6.md#full-stage环境解除首页纹理等待静态修订)为准；[入口预载版](device-validation-phase6.md#full-stage加载前保留原画面静态修订)已由用户复验黑屏仍在，不作为修复成功证据。没有运行测试、截图、注入或采集运行日志；不以预载或挂载返回代替GPU最终像素，驱动首次提交、系统直接恢复Stage Activity及真实延迟仍待设备确认。

用户手动检查已保存阳朔的首次/再次进入：准备期间应保留原画面，准备好后进入场景；无选择仍是透视。Full内换另一套场景时旧景应一直保留到新景接入，取消或失败不应清空旧景；系统沉浸调节、原遮挡修订及正常退出应保持。资源无需重新发布，已有下载缓存仍复用。
