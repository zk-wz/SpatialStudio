# Full Stage 复用固件系统环境

## 2026-11-25 环境页固件预览资源

用户要求导航环境页使用官方场景缩略图。指定的6.3.0分析目录包含系统UI、Launcher等独立APK，但未包含完整SpatialSystemEnv.apk。复用项目此前从同一6.3.0-202611131156固件的system分区提取的SpatialSystemEnv.apk，其来源摘要与versions/spatial-environments.json记录一致（1cdd0d9e5143544b0b4d7983cb028e735457786d9b1306dbd2b321a86f3e738a）。本次仅从下列原始PNG成员读取并保持构图，缩小至最大640×360、WebP质量91，作为APK小型drawable-nodpi资源；不更改环境Bundle、直链、缓存或运行准入规则。来源及版权归PICO和原权利人。

| 场景ID | 原始APK成员 |
|---|---|
| ArtGallery | assets/scene/ArtGallery/ArtGallery.png |
| BeachfrontCinema | assets/scene/BeachfrontCinema/image.png |
| CoastalRetreat | assets/scene/CoastalRetreat/CoastalRetreat.png |
| HeiduMountain | assets/scene/HeiduMountain/HeiduMountain.png |
| MadagascarIsland | assets/scene/MadagascarIsland/madajiasijia.png |
| MinimalistBlack | assets/scene/MinimalistBlack/MinimalistBlack.png |
| Seychelles | assets/scene/Seychelles/saisheer.png |
| XiataAncientPath | assets/scene/XiataAncientPath/xiata.png |
| YangShuo | assets/scene/YangShuo/img.png |

透视是实时真实背景，未在上述场景APK或指定目录的相关系统APK中找到固定对应场景PNG，使用项目自绘现实空间示意矢量，不将其冒称为固件预览。长方体缩略图从现有GLB的顶点、三角索引、节点变换和材质色计算正交视图，不使用其他物体的图片。静态核对全部九个目录ID与预览资源映射及APK内11份预览资源，实际头显呈现待用户手测。

## 2026-11-15 更新6.3.0固件场景

本次用户指定6.3.0-202611131156-RELEASE-user-swan-b18279-b4caf40c9e固件，按此前记录复用ZIP→CrAU v2 payload→EROFS system分区→SpatialSystemEnv.apk→完整Bundle流程；未修改原固件、未运行固件程序。仅还原system分区10082988032字节、4808个REPLACE/REPLACE_BZ/REPLACE_XZ操作，检查操作边界、输出长度及目标范围完整覆盖，不以分区或制品摘要作为提取准入。操作字段核对[AOSP update_metadata.proto](https://android.googlesource.com/platform/system/update_engine/+/refs/heads/main/update_metadata.proto)，EROFS复用此前固定e625150a387e8a5eb2faae649d6454fbe597d404工具。镜像、新APK、九套原始Bundle、缩略图和inventory保存在Git忽略的downloads/pico-firmware-environments/261113/，旧提取目录保留。

新APK仍位于/system/priv-app/SpatialSystemEnv/SpatialSystemEnv.apk，1855910423字节，versionName 1.0.0、versionCode 1037140146，实际SHA-256为1cdd0d9e5143544b0b4d7983cb028e735457786d9b1306dbd2b321a86f3e738a。REA完整容器清单包含564个成员、无摘要矛盾，Evidence为ev_f88c57dc5442f8c17f3624605536cdc1c36dcb9bd724e4528de1271f5e8620eb，摘要视图为ev_6750e1bb4b70e7ec85ca8195671fad1e8991f27500a2ef2b9766d45bd816dc7f；ZIP清单不证明运行行为，大小写逻辑路径冲突也不代表Linux提取目标实际发生覆盖。本次只按受控成员路径读取，不整体展开APK到大小写不敏感的文件系统。

按用户本轮明确要求，对完整Bundle计算SHA-256并与旧APK目录记录比较；比较只回答版本是否变化，不恢复下载、缓存、解包或安装的摘要门槛。七景原始字节完全相同，目录项（版本、模型名、直链及元数据）原样保留，不重传。没有旧场景被移除。

| 场景 | 对比结果 | 字节数 | 完整Bundle SHA-256 |
|---|---|---:|---|
| 艺术馆 ArtGallery | 未变化，保留261001-1 | 276172461 | d2e20d331cc93ecf92e5bfc07204327e9f44e9e2248ca295315ed852878a4a6f |
| 海滩剧院 BeachfrontCinema | 新增，261113-1 | 168393176 | 0cefb3a44a9c7c9589bafc349bc94655db91a89b4917f537f1c5260af2bd0d9d |
| 海滨别院 CoastalRetreat | 未变化，保留261001-1 | 182111959 | a78e923c4c67c05c71c3abb61d1ff5a7a0f5dbfd0ad9cc9c2a94f7fde06e898a |
| 黑独山 HeiduMountain | 未变化，保留261001-1 | 87247084 | 53574e2cb6709be24787cabf48be7da21f58e44fdfef63c2ff6eefe8eda3d95e |
| 马达加斯加岛 MadagascarIsland | 未变化，保留261001-1 | 169475315 | b4b5e504f7c60726cbda7b2bb4ca4d325012e167994aa332eb56398307b54773 |
| 极简黑 MinimalistBlack | 未变化，保留261001-1 | 37493796 | ece99b46b1410a42a2dbe4d54a9bd198ec78a07d62b35b4b3cef99f507a409a1 |
| 塞舌尔 Seychelles | 未变化，保留261001-1 | 334147496 | 2000b1b44b6d2957257709d683c986c8c009adb4fb1f5a2e1f6a0514c76bdd88 |
| 夏塔古道 XiataAncientPath | 变化，更新261113-1 | 358877538 | 331048b84be10d24ed1ca985ce3e7e62daf27b15cfb1871dd014060c90f75d81 |
| 阳朔 YangShuo | 未变化，保留261001-1 | 118508080 | 1e0a97243b22a6b7a91e77e1176ac20e2bb4aa11128f7071a82264e653a79246 |

夏塔古道旧Bundle为359068496字节，新版减少190958字节；真实模型名由xiata_0728变为xiata_0728_yuguangchuli，新场景503个实体、170个ModelComponent、1个StageEnvironmentLightingComponent。新旧ZIP按同名成员比较为274个相同、279个变化、各27个新增/移除，包含AssetInfo及场景描述变化；编号成员变化不能直接等同于视觉资源数量变化，也不能仅凭模型名推断最终观感。稳定场景ID保持XiataAncientPath，因此已有选择仍引用同一场景，新成品使用独立版本和缓存身份。

海滩剧院中文名取自新APK的zh字符串SceneName_BeachfrontCinema，英文为Beachfront Cinema。完整Bundle内模型名为guanying_new1020_effectLTCBF，257个实体、33个ModelComponent、1个StageEnvironmentLightingComponent，另含原有动画、音频及材质保留组件。其AssetInfo.json及scene.data为二进制，扩展提取器只读解析带类型标识的AssetInfo映射、SceneSummaryInfo及实体/组件记录；核对二进制头分段、257条完整实体记录和最终字节边界，九景逐成员CRC及声明依赖闭包均通过，不转换、删改或重封装Bundle。

当前项目BOM仍为SpatialStudio/gradle/libs.versions.toml中的6.1.9，本轮不升级SDK或改Entity加载代码。官方[中文llms索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)本轮已可读取，当前分组为6.2，所链接[AssetBundle指南](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_资源管理_assetbundle.md)说明公开Bundle加载流程；不能将其当作6.1.9与新二进制场景已运行兼容的证据。项目根未发现.pico-env.json，本轮未调用知识图谱或设备实验；新场景能否在实际系统资源加载器中完整渲染仍待用户手测。

仅两份新增/变化Bundle发布至scenes-2026-11-15、版本261113-1，全部上传结果及匿名公开URL可访问性通过后原子更新versions/spatial-environments.json；目录现在有九景，主APK仍只带目录。源APK及制作材料未上传，旧附件未删除。提取/发布脚本语法及差异静态检查、Debug assemble和模块边界通过；静态核对最终APK内目录等于当前九景清单且无.bundle负载，94310556字节APK已保留数据--no-launch安装。本次未启动应用、未执行动态测试，Android Release不在范围。

待用户手动测试：进入Full→沉浸场景，确认九景列表含海滩剧院；分别加载海滩剧院及新版夏塔古道，确认几何/材质/环境光、观看高度、与窗口共存及切换失败恢复；已有夏塔古道选择应在重新进入Full后使用新版模型，退出再进保持选择。新增二进制场景的实际兼容性、画面和性能均未据此标记通过，原P6-040未验项和沉浸度限制保留。

以下为2026-11-04初始提取与后续交互修订的历史记录；归属[P6-040](../progress/phases/phase-6.md)。用户已确认固件黑独山独立Demo可用，随后要求接入SpatialStudio。当时已提取八套完整环境并发布GitCode固定目录，产品场景选择、缓存和恢复接入中；用户确认仅覆盖Demo，不替代产品切换、其它场景及性能验收，Android Release不在范围。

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

预载归档与场景实例的生命期不同：`Entity.loadSuspend` 成功交付实例后即按 [SDK 6.2.8 `AssetBundle.close`](https://developer.picoxr.com/spatial-api/6.2.8/spatialpack/core/com.pico.spatial.core.ecs.resource/-asset-bundle/close.html) 释放归档；已使用的模型、材质和灯光继续随实例存活。不要为避免重复读取本地归档而让同一预载句柄跟随整个 Stage。艺术馆真机的映射、组件、FOV 和宿主 PSS 证据见[同机对照](device-validation-phase6.md#同固件-shared-与-full-三窗艺术馆常驻内存)。

场景与rootfs/补丁共用[可写共享缓存](writable-resource-cache.md)，Debug与Release代码路径均先查校验后的私有及统一共享材料，缺失时按固定HTTPS取得并尝试写回；设置复用本机文件访问权限，按开关自动迁移完整材料并清理空闲副本，当前场景保留。原无代码base及静态splits作为Debug可选只读来源保留，普通安装不再强制部署；当前客户端的写回、授权及释放仍待用户手动验收，Release未构建或运行。

当前SDK公开检查范围未发现读取Shared Space全局沉浸度的接口；StageImmersionManager只管理当前Stage，不能据此继承Shared状态。用户已接受常驻Progressive Stage、初始100及0～100范围，透视时原生调节也可用；真实背景由实验性Portal PASSTHROUGH提供，环境在其目标世界中独立渐隐/渐显，窗口与输入保持原Scene owner。选景/清除不再切Mixed或重建Stage，已有系统比例保持；0%仍影响所有Stage实体，不宣称选择性豁免。API、资源寿命及未验范围见[常驻Stage与渐变](full-stage-environment-mode.md)，中文llms仍不可达，已用知识图谱匹配资料、在线同版API和锁定制品核对。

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
    | `P6-040-I01` | 待验证 | 2026-11-05 | 问题：Full未选场景全黑且面板不可见；处理：现统一Progressive及实验透视Portal，入口预检背景、首页ready不等环境，移除选景重建；验证：Debug静态交付仅安装，运行待用户确认 | [常驻Stage交付](device-validation-phase6.md#full常驻stage透视与场景渐变静态交付) |
    | `P6-040-I03` | 已解决 | 2026-11-04 | 问题：阳朔环境覆盖全部窗口；处理：环境绘制组使用远处参考；验证：用户确认当前遮挡已解决，未扩展为全部场景或性能Gate | [排序参考与用户反馈](full-stage-environment-layering.md) |
    | `P6-040-I04` | 待验证 | 2026-11-05 | 问题：进入Full后加载前黑屏数秒，旧预载版用户复验仍失败；处理：透视Portal预检后进入Full，保存环境在透视下异步加载并渐显，环境不等首页GPU帧；验证：当前Debug仅安装，透视覆盖和原黑屏待用户手测 | [加载与透视过渡](full-stage-environment-loading.md) |
    | `P6-040-I05` | 待验证 | 2026-11-05 | 问题：首次选景后原生沉浸度仍禁用；处理：用户接受始终Progressive及透视时也可调，统一入口并移除样式重建；验证：Debug静态交付后待用户复验 | [常驻Stage与渐变](full-stage-environment-mode.md) |
    | `P6-040-I06` | 待验证 | 2026-11-05 | 问题：透视/虚拟往返曾退出Full；处理：移除选景的Stage重建与管理Activity交接，改同一Stage内透视/模型过渡，原退出事务保持；验证：先前只读记录有recreated，本轮静态交付不替代往返验收 | [常驻Stage与渐变](full-stage-environment-mode.md) |
    | `P6-040-I07` | 待验证 | 2026-11-05 | 问题：往返闪现夏塔古道且缺少渐变；处理：用户接受常驻Progressive与透视时调节可用，新增透视Portal及环境专属650ms渐变，完整加载后显示，改选/取消保留可恢复资源；验证：Debug构建与仅安装后待用户手测，闪景身份及Portal最终画面未由静态证明 | [平滑过渡](full-stage-environment-mode.md#双向切换闪景与平滑过渡评估) |
    | `P6-040-I09` | 受限 | 2026-11-05 | 问题：虚拟切回透视时系统当前沉浸度应重置100%，不保留此前比例；处理：已停止锁定尝试，确认公开6.1.9没有当前比例写入口，声明default=100仅打开时生效，不恢复Stage重建；验证：官方接口及锁定制品静态确认，未改运行代码/构建安装，自动重置未实现 | [当前比例写入边界](full-stage-environment-mode.md#切回透视恢复100的接口边界) |

静态定位到UI源首次录制依赖被禁用SDK代理的dispatchDraw，而独立纹理提交又以sourceNode已有绘制列表为前提；子层失效也只请求提交旧树，不能保证发生新的录制。这是可遗漏首帧/内容更新的路径，不是已证明本次黑屏的唯一根因。修订让独立纹理在源已挂载、具有效尺寸且首次/失效时主动调用同一recordContent；挂载、尺寸及恢复显示请求一次内容帧，纯效果帧复用源，不增加时钟、全窗轮询、CPU读回或新窗口。

新增workspace_presentation的attached、hmd_sample/home_placement/home_frame/home_texture/ready状态转换，以及各源首次source_recorded和gpu_committed事件；不记录姿态、输入或正文，不以日志替代真实画面；环境现已解除对首页真实GPU帧的加载依赖。公开[ViewGroup绘制与失效接口](https://developer.android.com/reference/android/view/ViewGroup#dispatchDraw(android.graphics.Canvas))与锁定SpatialUI1.2.5的AndroidComposeView字节码支持此线程/绘制调用路径；官方中文llms仍不可达，使用在线6.1.9 SpatialView API及本地制品核对，未改SDK或依赖。

本轮没有保存的场景选择且日志未见场景准备/挂载，按首次进入路径修订；首次未选择时应保持透视；前版空背景是无条件100%关闭透视的错误，不能当作正常默认行为。源固件资源和GitCode供给不因此改写为故障，产品黑屏是否消除、其它场景和性能仍待用户复验。交付及摘要见[面板首帧修订](device-validation-phase6.md#full-stage全黑与面板首帧修订)。

## 未选择场景时默认透视

用户已确认未选择虚拟场景时应显示真实环境并保留模型窗口。此前将Progressive设成0不能满足此要求：官方合同下0%会隐藏整个Stage实体，相关失败及Mixed入口证据见[当时交付](device-validation-phase6.md#full未选场景恢复mixed入口静态修订)，不能改写为通过。当前按用户新接受的取舍，统一Progressive100并以透视Portal显示真实环境，透视时系统调节仍可用；资源准备、渐变及当前运行待验范围见[加载与透视过渡](full-stage-environment-loading.md)。

## 按场景选择状态修正Full入口

无选择、保存选择及显式/恢复两个入口现在都采用同一种Stage样式；场景状态只决定透视或准备/渐显哪个完整模型，不再触发Mixed/Progressive重建。目录仍在后台初始化，入口只预约透视背景，下载及完整加载放在Full透视下进行；用户窗口、控件和输入不进入场景过渡子树。原Back/Shared确认和销毁事务保持，本轮静态交付与实际视觉验收分别记录，见[常驻Stage交付](device-validation-phase6.md#full常驻stage透视与场景渐变静态交付)。

## 系统沉浸度与模型窗口分离验证

2026-11-04，用户报告调节沉浸度后环境与全部应用窗口同时消失，要求先用最小Demo验证环境与应用分开承载。现有产品窗口为Stage内模型实体，公开6.1.9接口未找到实体级沉浸度豁免；不把ModelComponent.isVisible或UI排序当成此能力。用户确认初版分离容器Demo可行，但指出原生UI不能代表产品；新版在关闭背景/底板的透明Volumetric WindowContainer内，用自建Entity、Mesh及VideoComponent承载A/B正文、按钮与拖动柄，沿用产品SurfaceRenderTexture/VideoMaterial/GPU输出原语，Stage仍只加载官方环境。操作与判断标准见[专项记录](full-space-container-immersion-demo.md)。底层仍是WindowContainer，没有证明原Stage内实体豁免或完整ModelWindow/Guest等效，不迁移产品或改退出通路；新版0%模型显示、纹理更新及实体输入分别待用户手测，静态交付不证明成功。

## 全部环境观看位置偏高

2026-11-04，用户明确停止沉浸度豁免方向的进一步尝试，转而报告进入Full后人在环境很高处，并确认所有场景相同。静态发现官方资源的原点附近地面低于模型零点约一个观看高度，而产品直接挂到Stage脚下零点；已在环境专属外层节点按当前Stage首次有效定位冻结一次眼高补偿，保留原Bundle、内部变换、比例和窗口/退出通路。源包围盒、原生加载回调Evidence、推断边界及手测项目见[高度修订](full-stage-environment-placement.md)，不能将静态修订写成实际观感已通过。P6-040-I02保持待验证，选择性沉浸度和Volume替代不继续尝试。

2026-11-04，用户确认仅改窗口深度/公共偏置的版本在阳朔完全无效，所有窗口仍被环境覆盖。静态进一步追到投影距离平方及独立环境绘制组，第二版撤掉跨观察点偏置，并给全部环境模型/粒子的绘制组设置不可见远处参考，保留原模型和组内相对顺序；依据与限制见[环境与窗口层序](full-stage-environment-layering.md)。用户随后确认该背景排序版遮挡已解决，P6-040-I03按原范围记录已解决；这份确认不自动覆盖本轮新Portal世界的最终层序，仍须手测。
