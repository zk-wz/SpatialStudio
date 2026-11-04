# Full Stage 复用固件系统环境

更新：2026-11-04；归属[P6-040](../progress/phases/phase-6.md)。用户已确认固件黑独山独立Demo可用，随后要求接入SpatialStudio。已提取八套完整环境并发布GitCode固定目录，产品场景选择、缓存和恢复接入中；用户确认仅覆盖Demo，不替代产品切换、其它场景及性能验收，Android Release不在范围。

## SDK公开能力

在项目BOM 6.1.9的公开API及匹配6.1官方语料检查范围内，没有发现第三方Stage直接继承、列举或选择Shared Space系统环境的入口。[StageStyle.Automatic](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/platform/com.pico.spatial.ui.platform.containers/-stage-style/index.html)仅表示样式由系统决定；[Stage声明](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.dsl/-stage.html)和[SpatialNavigator](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/platform/com.pico.spatial.ui.platform.containers/-spatial-navigator/index.html)没有系统环境ID参数。系统IBL是环境照明来源，不能等同于已加载可见山体、房间或天空模型。

这一结论是有界否定：检查公开API的58份Markdown及Stage、资源和IBL指南，未发现系统环境选择器；不是宣称系统内部没有接口。官方中文llms联网读取失败，回退到在线6.1.9公开API及本地匹配语料。SDK公开提供AssetBundle和Entity加载能力，本轮通过这条路径验证提取资源，不调用内部SystemEnvSDK。

## 固件位置与系统使用链

用户指定固件的`system.img`为EROFS，资源位于`/system/priv-app/SpatialSystemEnv/SpatialSystemEnv.apk`，包名`com.picoxr.systemenv`、versionName 1.0.0、versionCode 1032638448、原包targetSdk 35。APK为1635756447字节，SHA-256=`24ab81b7ea0affa7157f74cd19c5c38892d3febc47686eef7cbfb5634dcb11fd`；只读提取到项目downloads，未修改固件。

REA对APK执行完整ZIP成员清单，558个成员；对选定黑独山Bundle执行完整清单，62个成员，无已发现的完整性矛盾。WorldSpace.apk及其libworldspace.so同时核对既有固定摘要，原生导出包含SystemEnvironment初始化、场景链接和显隐方法。REA的JADX provider缺少调用方提供的JAR，因此未将后续Android代码检查冒充REA反编译结果；使用既有Android SDK apkanalyzer读取实际classes3.dex指令，完成下述静态关联。

SceneLocalResource的类初始化注册八个LocalScene；LocalSceneImpl.load将其变成assets/资源路径，SceneRepository.loadLocal加入场景列表。SceneBinderManager把列表转换后交给WorldSpace，并接收其切换请求；SceneManager.switchScene将assets/改为asset://，经NativeLoaderRuntime、SceneEnvNative的asset分支调用JNI loadSceneFromAsset。成功加载的实体UUID经SystemEnvSDK.envLink交给WorldSpace。由此将包内资源、系统列表、WorldSpace切换和加载链连起来；静态指令不代表已观察当前设备执行全部分支，也不证明内部接口可供普通UID调用。

| ID | APK内Bundle | 字节 | 本轮提取 |
|---|---|---:|---|
| ArtGallery | assets/scene/ArtGallery/ArtGallery.bundle | 276172461 | 是 |
| CoastalRetreat | assets/scene/CoastalRetreat/CoastalRetreat.bundle | 182111959 | 是 |
| HeiduMountain | assets/scene/HeiduMountain/HeiduMountain.bundle | 87247084 | 是，选定验证 |
| MadagascarIsland | assets/scene/MadagascarIsland/MadagascarIsland.bundle | 169475315 | 是 |
| MinimalistBlack | assets/scene/MinimalistBlack/MinimalistBlack.bundle | 37493796 | 是 |
| Seychelles | assets/scene/Seychelles/saisheer.bundle | 334147496 | 是 |
| XiataAncientPath | assets/scene/XiataAncientPath/XiaTaBundle.bundle | 359068496 | 是 |
| YangShuo | assets/scene/YangShuo/YangShuo.bundle | 118508080 | 是 |

## 已提取的完整资源

八套Bundle及原缩略图保存在`downloads/pico-firmware-environments/extracted/<ID>/`，逐成员CRC及最终APK成员字节核对一致。系统ID和模型名不同，不能把ID直接传给Entity加载。

| ID | Bundle内模型名 | 实体数 | Bundle SHA-256 |
|---|---|---:|---|
| HeiduMountain | heidushan_0411 | 45 | 53574e2cb6709be24787cabf48be7da21f58e44fdfef63c2ff6eefe8eda3d95e |
| CoastalRetreat | hubianbieshu_0630_all_VRS | 235 | a78e923c4c67c05c71c3abb61d1ff5a7a0f5dbfd0ad9cc9c2a94f7fde06e898a |
| MinimalistBlack | JiHei_0709 | 13 | ece99b46b1410a42a2dbe4d54a9bd198ec78a07d62b35b4b3cef99f507a409a1 |

选定黑独山Bundle的AssetInfo映射覆盖全部声明依赖，scene数据包含14个ModelComponent、1个StageEnvironmentLightingComponent，以及原有环境音、粒子和材质引用；不是把预览PNG铺成背景。导出版本6.0.0，材质SDK版本2.11.9。保留原始Bundle字节、层级、变换、shader、纹理和IBL，不重制素材或加入替代模型；用户已确认黑独山Demo在当前6.1.9应用可用；其它场景及产品集成待逐项手动验证。

用户已明确要求将全部场景作为文件上传GitCode。八套原始Bundle已发布至scenes-2026-11-04、版本261001-1，每份经过匿名完整下载大小及SHA-256核验；固定公开直链、模型名与组件数保存在versions/spatial-environments.json。源固件APK及本机制品保持Git忽略，不上传固件APK，不保存Windows本机路径或设备身份；资源权利归PICO及原权利人。

## Demo接入与复用

沿用独立包`com.zkwz.spatialstudio.environmentdemo`，不创建AppGraph或Guest。SpatialView.initial从本地准备清单取得真实模型名，通过公开AssetBundle.load和Entity.loadSuspend加载完整场景；Bundle释放后Entity继续持有正在使用的资源，组合退出销毁根。加载后枚举实际模型/环境光组件并核对清单，再挂载一次；保持失败语义，不以空场景成功或额外样例IBL冒充完整加载。

当前日志修订`firmware-heidu-1`，区分selection、bundle、model、components及attach阶段，记录实际实体/模型/环境光数量。Manifest使用Progressive、初始100、允许0～100，初始全虚拟便于取图；用户可继续用系统原操作调节部分透视。APK只携带选中的一个Bundle，不带全部八套环境。

已有项目内SpatialSystemEnv.apk后，按以下步骤准备和构建；源APK缺失或摘要不符时停止，不另寻镜像或自动更换固件。EROFS读取复用项目内erofs-utils v1.8.6、commit e625150a387e8a5eb2faae649d6454fbe597d404的工具；源分区路径由操作者在本机指定，不进入Git。

```bash
set -euo pipefail
python3 scripts/demo/extract-firmware-environments.py
source scripts/lib/linux-common.sh
configure_java_proxy
bash SpatialStudio/gradlew -p SpatialStudio :app:assembleDebug checkModuleBoundaries -PfullStageEnvironmentDemo=true --console=plain
cp SpatialStudio/app/build/environment-demo/outputs/apk/debug/app-debug.apk tmp/full-stage-environment/firmware/firmware-environment-demo-debug.apk
./scripts/install-linux.sh --configuration Debug --apk tmp/full-stage-environment/firmware/firmware-environment-demo-debug.apk --no-launch
```

Debug构建和模块边界通过；静态核对独立包名、目标36、选中Bundle为ZIP_STORED且摘要等于原始固件成员，APK不含前版自制场景。APK为170980218字节，SHA-256=`300613eed8f6cf6153ea6048eb56d2c8d789f1a59f1050aea6fb80909b2bcd3b`。用户恢复设备连接后，已通过仅安装入口保留数据安装独立Demo，设备APK摘要与上述成品一致；未自动启动或运行测试；用户随后明确反馈“已验证可用”，据此记录黑独山独立Demo的用户验证结果，不扩展为全部场景或产品版验收。

## SpatialStudio产品接入

Full常驻恢复面板增加“沉浸场景”页，复用原面板、窗口身份及输入路径，不引入独立关闭/最小化入口。app层持有固定目录、成品校验、缓存、最新请求和成功选择持久化；spatial-window-host只消费稳定场景描述和已核验文件，通过公开AssetBundle.load(FROM_STORAGE)与Entity.loadSuspend加载原模型。核对实际模型/环境光组件数、移除环境碰撞后，完整候选替换旧根；取消、失败及迟到请求不提交选择或覆盖当前环境，Stage退出销毁环境根。

场景与rootfs/补丁共用[可写共享缓存](writable-resource-cache.md)，Debug与Release代码路径均先查校验后的私有及统一共享材料，缺失时按固定HTTPS取得并尝试写回；设置复用本机文件访问权限，按开关自动迁移完整材料并清理空闲副本，当前场景保留。原无代码base及静态splits作为Debug可选只读来源保留，普通安装不再强制部署；当前客户端的写回、授权及释放仍待用户手动验收，Release未构建或运行。

当前SDK公开检查范围未发现读取Shared Space全局沉浸度的接口；StageImmersionManager只管理当前Stage，不能据此继承Shared状态。按用户澄清的未选场景保持透视且保留模型界面要求，Full无保存选择时采用Mixed，有成功保存选择时再次进入采用Progressive、初始100、范围0～100；切换场景只替换Entity，不重新打开Stage，保留当次系统沉浸度。官方[Immersion 6.1.9](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.dsl/-immersion/index.html)与本地锁定SDK构造参数一致；中文llms本轮联网仍不可达，保留此语料限制。

产品Debug及模块边界构建通过，新增面板样式0错误/0警告，八景原始文件与主APK无场景负载静态校验通过；资源包base+11归档split与主应用已保留数据仅安装，主APK设备摘要一致。未自动启动或测试，具体交付摘要见[真机分册](device-validation-phase6.md#full-stage官方场景选择静态交付)。

产品版运行尚待用户手动确认：首次选择后的真实准备进度和自动切换、重复选择缓存复用、准备中改选/取消、加载失败保留旧场景、退出再进恢复、系统部分透视及与Linux/Host窗口共存。独立Demo用户确认、供给匿名校验和产品静态构建分别记录，不相互代替。


## REA证据索引

| Evidence ID | 结论范围 |
|---|---|
| ev_096bfad3d5cd3bd7eebe4562eab21271067287af43131c31cfe7169aa6438e65 | SpatialSystemEnv.apk静态ZIP图及完整成员范围 |
| ev_7e7368493a997d93ffe55b0314870a6b336a8ce637ffeb8494d278fd94f529c3 | 上述APK成员原始清单 |
| ev_49d3bb56c12db5a7b524d23a1d57c66f832fcede36e4b631e54f630a14616c20 | HeiduMountain.bundle静态ZIP图 |
| ev_95e430fd568a3ccc1aa5e8ad568383e62809f2f06ac0cae9d9636add8e8b3b6d | 黑独山Bundle成员清单 |
| ev_2b6d86af6462b78d87aa4a4aee632c2b19499cc144ebae105b7797b5eaf78a84 | WorldSpace原生导出，不能据此宣称普通UID可调用内部环境接口 |

场景名、组件数、依赖闭包和DEX调用链来自对对应已校验成员的普通格式解析及apkanalyzer，明确区别于REA的归档Evidence。所有静态结论均不替代运行、最终头显观感、内存/性能、原Shared/Full工作区共存和Android Release验收。

## 产品版全黑与面板缺失反馈

2026-11-04，用户报告“打开后场景是纯黑的，所有面板也都没有出现”，标P6-040-I01待验证；发生在首次进入、选择后还是重开时尚待澄清。现有选择记录文件不存在，既有结构化日志只看到上次Full切换完成，未见场景准备/挂载事件；当前进程已因安装更新退出，logcat及crash缓冲为空，不能据此判定无崩溃或已有场景正常加载。未启动应用、复现、截图或执行运行测试。

环境挂载只等待SpatialView接入及本次有效定位，不再等待首页真实GPU帧；有保存选择时资源预载与模型实例化提前到进入Full之前完成，具体按[加载与画面保留](full-stage-environment-loading.md)。未选场景时黑背景和全部面板消失仍分别定位，不能直接归咎于固件模型。并行Host帧管线及缓存改动保持，修订与最终运行结果分别记录。

- 问题记录：

    | 编号 | 状态 | 更新 | 问题与处理 | 证据 |
    |---|---|---|---|---|
    | `P6-040-I01` | 待验证 | 2026-11-04 | 问题：Full未选场景时全黑且面板不可见；处理：两个入口无选择用Mixed，有选择用Progressive；验证：静态构建仅安装，禁止动态测试 | [入口修订](device-validation-phase6.md#full未选场景恢复mixed入口静态修订) |
    | `P6-040-I03` | 已解决 | 2026-11-04 | 问题：阳朔环境覆盖全部窗口；处理：环境绘制组使用远处参考；验证：用户确认当前遮挡已解决，未扩展为全部场景或性能Gate | [排序参考与用户反馈](full-stage-environment-layering.md) |
    | `P6-040-I04` | 待验证 | 2026-11-04 | 问题：进入Full后加载前黑屏数秒；处理：原画面下预载并实例化，再打开Stage；换景候选禁用直到接入完成；验证：用户复验预载版仍长时间黑屏；现解除环境对首页GPU帧的等待，构建仅安装后待复验 | [加载切换](full-stage-environment-loading.md) |

静态定位到UI源首次录制依赖被禁用SDK代理的dispatchDraw，而独立纹理提交又以sourceNode已有绘制列表为前提；子层失效也只请求提交旧树，不能保证发生新的录制。这是可遗漏首帧/内容更新的路径，不是已证明本次黑屏的唯一根因。修订让独立纹理在源已挂载、具有效尺寸且首次/失效时主动调用同一recordContent；挂载、尺寸及恢复显示请求一次内容帧，纯效果帧复用源，不增加时钟、全窗轮询、CPU读回或新窗口。

新增workspace_presentation的attached、hmd_sample/home_placement/home_frame/home_texture/ready状态转换，以及各源首次source_recorded和gpu_committed事件；不记录姿态、输入或正文，不以日志替代真实画面；环境现已解除对首页真实GPU帧的加载依赖。公开[ViewGroup绘制与失效接口](https://developer.android.com/reference/android/view/ViewGroup#dispatchDraw(android.graphics.Canvas))与锁定SpatialUI1.2.5的AndroidComposeView字节码支持此线程/绘制调用路径；官方中文llms仍不可达，使用在线6.1.9 SpatialView API及本地制品核对，未改SDK或依赖。

本轮没有保存的场景选择且日志未见场景准备/挂载，按首次进入路径修订；首次未选择时应保持透视；前版空背景是无条件100%关闭透视的错误，不能当作正常默认行为。源固件资源和GitCode供给不因此改写为故障，产品黑屏是否消除、其它场景和性能仍待用户复验。交付及摘要见[面板首帧修订](device-validation-phase6.md#full-stage全黑与面板首帧修订)。

## 未选择场景时默认透视

2026-11-04，用户进一步澄清已进入Full但未选择沉浸场景，期望仍为透视；不是普通Shared启动即黑屏。本轮只读日志显示普通应用启动后才记录Full切换请求，随后首页与常驻面板已有source_recorded、gpu_committed和ready，但没有场景加载；这些事件只能证明提交链到达GPU，不能证明头显实际看到面板。前轮首帧修订没有消除用户报告的黑屏，不将其列为该故障已解决。

静态确认Full两个入口都用Progressive，而Stage声明无条件Immersion(default=100,min=0,max=100)，没有绑定任何场景选择或加载状态；因此尚未选择时也关闭透视，空环境背景为黑。按用户本轮澄清，将Full初始沉浸度改为0并保留0～100系统调节，保持场景下载、完整加载、成功选择记忆和当次换景比例；默认Shared启动和显式Full确认入口保持。SDK6.1.9公开StageImmersionManager提供读取/监听，没有公开运行时设值方法，本轮不使用内部实现伪造系统设值，不重开Stage破坏窗口。

本轮默认透视修订的Debug/模块、入口实参字节码和APK静态检查通过，固定快照保留数据仅安装且设备摘要一致；未自动启动或运行测试，原透视与面板可见性仍待用户复验，摘要与边界见[交付记录](device-validation-phase6.md#full未选择场景时默认透视修订)。

## 按场景选择状态修正Full入口

2026-11-04，用户限定只做静态分析和修改，禁止动态测试，明确不改退出通路。前轮将Progressive初始100改0没有通过用户复验；匹配6.1官方指南明确Progressive零值不渲染虚拟实体，不能等同始终渲染实体的Mixed。公开[Stage声明6.1.9](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.dsl/-stage.html)说明Immersion只在Progressive入口生效，因此恢复Mixed入口不受声明100影响；不再用数字0代替工作区原样式。

app新增workspaceStageStyle纯入口判定：等待后台目录ready后，无有效保存选择返回Mixed，有成功保存且仍在目录中的选择返回Progressive；正常确认进入和同进程恢复两个入口共用。Stage声明100/0/100只服务于有选择的Progressive；未选择、目录失效或选择不在目录时仍为Mixed。目录准备只读APK元数据和偏好，不下载环境，不在主线程读文件；场景下载、完整校验、选择保存与既有加载门控保持。

本轮不新增Stage重建或退出通路。首次在Mixed中选景可加载模型预览，使用现实环境照明；重新进入Full后才启用场景IBL和系统渐进调节。已有Progressive内换景保留当前样式和比例，不能把SDK不支持的活跃样式修改写成已实现；此限制已写入中英文提示及使用指南。首次选景的无缝渐进切换不是本轮交付能力。

静态哈希对照确认退出请求处理、Shared退出分支、WorkspaceController、ImmersiveScene与ImmersiveWorkspace源码未变，没有修改Back、关闭、确认或定位逻辑。Debug构建、模块边界及相关样式检查通过；仅安装和APK摘要见[交付记录](device-validation-phase6.md#full未选场景恢复mixed入口静态修订)。本轮未启动、取图、注入、读运行日志或执行主机/设备动态测试，旧现场不能当作本版复验，P6-040-I01保持待验证。

## 系统沉浸度与模型窗口分离验证

2026-11-04，用户报告调节沉浸度后环境与全部应用窗口同时消失，要求先用最小Demo验证环境与应用分开承载。现有产品窗口为Stage内模型实体，公开6.1.9接口未找到实体级沉浸度豁免；不把ModelComponent.isVisible或UI排序当成此能力。用户确认初版分离容器Demo可行，但指出原生UI不能代表产品；新版在关闭背景/底板的透明Volumetric WindowContainer内，用自建Entity、Mesh及VideoComponent承载A/B正文、按钮与拖动柄，沿用产品SurfaceRenderTexture/VideoMaterial/GPU输出原语，Stage仍只加载官方环境。操作与判断标准见[专项记录](full-space-container-immersion-demo.md)。底层仍是WindowContainer，没有证明原Stage内实体豁免或完整ModelWindow/Guest等效，不迁移产品或改退出通路；新版0%模型显示、纹理更新及实体输入分别待用户手测，静态交付不证明成功。

## 全部环境观看位置偏高

2026-11-04，用户明确停止沉浸度豁免方向的进一步尝试，转而报告进入Full后人在环境很高处，并确认所有场景相同。静态发现官方资源的原点附近地面低于模型零点约一个观看高度，而产品直接挂到Stage脚下零点；已在环境专属外层节点按当前Stage首次有效定位冻结一次眼高补偿，保留原Bundle、内部变换、比例和窗口/退出通路。源包围盒、原生加载回调Evidence、推断边界及手测项目见[高度修订](full-stage-environment-placement.md)，不能将静态修订写成实际观感已通过。P6-040-I02保持待验证，选择性沉浸度和Volume替代不继续尝试。

2026-11-04，用户确认仅改窗口深度/公共偏置的版本在阳朔完全无效，所有窗口仍被环境覆盖。静态进一步追到投影距离平方及独立环境绘制组，第二版撤掉跨观察点偏置，并给全部环境模型/粒子的绘制组设置不可见远处参考，保留原模型和组内相对顺序；依据与限制见[环境与窗口层序](full-stage-environment-layering.md)。P6-040-I03保持待验证，不把首版交付写成通过，本轮不启动或测试。
