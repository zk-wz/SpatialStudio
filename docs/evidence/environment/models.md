# 固件资源与环境实验

[场景、透视与小组件](README.md)

## 固件系统环境定位与独立StageDemo

2026-11-04，用户确认前版自制环境加官方样例IBL有效，但素材粗糙，要求检查SDK默认环境并从指定20261001固件提取Shared Space成品。公开6.1.9 API未发现直接继承/选择当前系统环境的入口；REA定位system.img内/system/priv-app/SpatialSystemEnv/SpatialSystemEnv.apk，包名com.picoxr.systemenv，APK SHA-256为24ab81b7ea0affa7157f74cd19c5c38892d3febc47686eef7cbfb5634dcb11fd。REA归档清单与普通DEX静态分析已将八套包内环境、系统注册列表、WorldSpace回调及原生加载链关联，证据范围与完整路径见[系统环境研究](../../research/environment/system-scenes/README.md)。

完整提取HeiduMountain、CoastalRetreat及MinimalistBlack的原Bundle和预览，逐成员CRC及源APK字节一致。独立Debug使用未改字节的黑独山87247084字节Bundle，真实模型名heidushan_0411，包含45实体、14模型及自带环境光；不调用内部系统环境服务，不改系统环境选择。通过公开AssetBundle/Entity加载，保留材质、纹理、shader、IBL和变换，初始100%且支持系统0～100调节。

Debug构建及模块边界通过；APK静态核对独立包名、targetSdk36、Bundle不压缩及原始摘要，170980218字节APK SHA-256为300613eed8f6cf6153ea6048eb56d2c8d789f1a59f1050aea6fb80909b2bcd3b。首次安装因30秒内未发现ADB设备失败；用户恢复连接并要求安装新版后，已保留数据仅安装正确独立Demo，设备APK摘要与上述成品一致。未自动启动、开窗、取图或运行测试，未取得当前设备build；源固件版本不替代当前固件识别。用户随后明确反馈“已验证可用”，据此记录黑独山独立Demo的用户验证；未提供加载计数、性能或其它场景证据，不更新整体Gate或Release结论。

## Full Stage虚拟环境Demo静态交付

2026-11-04，用户要求先以简单Demo确认Full Stage虚拟环境与部分透视效果。新增独立Debug包`com.zkwz.spatialstudio.environmentdemo`，最小Application使用DefaultStage，Manifest声明Progressive、默认50和0～100范围；静态天空/远山、地面网格及参照柱由GLB加载，同景色立方体KTX提供Stage环境IBL。未改变产品工作区Mixed入口，不创建AppGraph或Guest，详细依据、源码、构建与手测步骤见[环境Demo](../../research/environment/full-stage-environment-demo.md)。

首版Debug构建、模块边界、GLB/KTX结构与APK素材一致性检查通过；合并Manifest确认独立Application、唯一Launcher及沉浸参数。84363426字节APK，SHA-256=`c5de7f3140492d5a93184fca200ccb15b4ceea623ecc1e778cd18973ca57f52d`，经仅安装入口交付。用户随后确认官方沉浸度可调，但环境全黑；只读已有Logcat取得`scene_load_failed`及`ResourceLoadingException`。这确认首版资源加载失败，不能据编译或系统调节宣布环境显示可用。

静态确认首版GLB/KTX以Deflate打包，未满足不压缩资产契约；现已按Demo构建配置补齐noCompress及分步骤的私有rolling日志。并行普通构建曾覆盖共享输出，检查失败后Shell未停止，发生一次普通Debug保留数据仅安装，未启动或清数据；已隔离Demo构建目录，并在后续安装前核对独立包名、ZIP_STORED及素材字节。最终Demo为84163590字节，SHA-256=`d69582bfc715782c9857b23df2b851190cd75ecdc742f42df100323f8c0e7889`，Debug及模块检查通过，正确独立包已保留数据仅安装成功。未主动启动Demo、开Guest窗口、运行测试或取图，显示修复、部分透视边界及退出恢复待用户复验；未重新读取固件build，不改变G0～G6、阶段状态或既有工作区问题结论，Android Release不在本轮范围。

用户复验不压缩修订后仍无画面。只读现有私有JSONL与同进程SDK日志确认geometry_loaded，随后lighting阶段对自制environment.ktx报ResourceLoadingException、INVALID_CONTENT及Unable to decode texture（资源码7），未到attach；GLB成功不等于已显示。已移除自制KTX生成，改用同版PICO Welcome Space固定提交的原始IBL，8386912字节及SHA-256与Git LFS一致，来源及CC BY 4.0归属随APK保存；场景日志修订official-ibl-1并保留公开资源错误枚举。Debug/模块及APK包名、不压缩/素材字节检查通过，最终APK92550776字节，SHA-256=26e9e12c0ec52c98c196efddcdd7a5d8c0dacdb8d3cba0f3605de015486d92ae，已保留数据仅安装；未主动启动或执行运行测试。实际解码、显示、沉浸边界和退出待用户复验，不标故障已解决，官方成品不代表目标设备Gate通过。

## Full工作区模型应用与沙盘交互

2026-11-09的历史版本在同一个Full Stage中承载独立Entity沙盘、原生卡通面板和整根拖动，用户确认位置、面板及拖动效果；双实例/普通窗口输入隔离、后台/断连与退出矩阵没有逐项证据，原游戏资源及完整战斗未移植。该记录只属于当时版本，不能作为当前成品验收。

2026-11-15，用户要求完全移除该实验模块及相关代码，工作台、欢迎页和场景中的全部接入已删除，不再保留其操作入口或待验矩阵。本轮静态检查、Debug构建和保留数据仅安装结果见[移除交付](../desktop/workspaces.md#沉浸工作区实验模块移除交付)，运行未验证。

## 2026-11-15 固件九景目录静态交付

用户指定6.3.0-202611131156固件的系统环境提取与更新：七景完整Bundle摘要未变，保留旧目录；新增海滩剧院并替换夏塔古道为261113-1，仅两份完整Bundle发布scenes-2026-11-15。提取器支持新二进制场景元数据，归档/声明依赖检查及上传/匿名可访问性通过，详见[来源与逐景差异](../../research/environment/system-scenes/sources.md#2026-11-15-更新630固件场景)。

提取/发布脚本语法及差异静态检查、244项TODO、Debug assemble及模块边界通过；94310556字节APK内九景目录与固定清单一致、无Bundle负载，已通过统一安装入口保留数据--no-launch安装。未主动启动应用、进入Full、截图或运行动态测试；实际设备固件及加载器版本未在本轮另行枚举，静态提取来源不等同于当前设备版本。Android Release不在本轮范围，既有Gate不提升。

待用户手测：九景入口、新海滩剧院完整画面和二进制格式兼容性、新夏塔古道模型/材质/光照、既有选择恢复、换景/失败恢复及与应用窗口共存；未将旧七景或独立Demo确认扩展为新版验收。

---

[前篇：环境层序、观察位置与透视（2）](scenes-2.md) · [后篇：模型窗口实验与 Linux 内容（1）](prototype.md)
