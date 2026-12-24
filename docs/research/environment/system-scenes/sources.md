# 固件来源、场景与接入

[Full Stage 复用固件系统环境](README.md)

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

以下为2026-11-04初始提取与后续交互修订的历史记录；归属[P6-040](../../../work/windows.md#shared-与-full-的内容迁移沉浸环境)。用户已确认固件黑独山独立Demo可用，随后要求接入SpatialStudio。当时已提取八套完整环境并发布GitCode固定目录，产品场景选择、缓存和恢复接入中；用户确认仅覆盖Demo，不替代产品切换、其它场景及性能验收，Android Release不在范围。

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

---

[下一节：运行反馈、呈现与观察位置](runtime.md)
