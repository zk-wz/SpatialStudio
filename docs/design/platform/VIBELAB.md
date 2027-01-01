# 中国区 Vibe Lab 源码交付

[运行环境、应用与交付](README.md)

## 两个工程根

开发工程的标准 Debug 包名为 `com.zkwz.spatialstudio.debug`，启动器显示「空间工作台调试版」。正式版使用 `com.zkwz.spatialstudio`。两个版本可同时安装，各自保留应用数据和 Linux 主目录。

日常构建从仓库根目录运行 SBK，标准 Debug 交付包放在 `dist/apk/debug/SpatialStudio-debug-<versionName>.apk`，同版本重新构建时覆盖同名文件。版本号只写入文件名。Gradle 和 SBK 保留各自的 `app-debug.apk`。默认安装使用本次 SBK 导出的文件。直接运行原生构建脚本时，安装命令显式指定本次 Gradle 产物。`dist/` 不进 Git，也不参与发布工程导出。

开发者选定开发提交，按[发布操作](../../guides/VIBELAB.md)导出到不存在的目录。Linux 端在隔离检出中重放固定上游与补丁，从正式环境准备交叉编译输入，生成目录、原生库、Guest 程序和组件，核对发布覆盖。开发树、旧导出和用户配置不作为生成目录，不清空或改写。无法重放的 Smithay 改动先固定为补丁。中断、缺项、冲突或来源不明时不发布半份工程。

开发与发布共用 [模块边界](../../../SpatialStudio/gradle/modules.properties)、Gradle 脚本、依赖目录、Manifest、应用版本和 [R8 规则](../../../SpatialStudio/app/proguard-rules.pro)。仅开发树加载本地生产任务，包含调试缓存应用、运行实验、NDK 和可选本地签名。`prepare` 必须通过环境覆盖、模块边界、JNI 及原生依赖锁检查，生成只含发布生产物、许可和 `prebuilt.json` 的预制目录。`snapshot` 按同一文件映射检查集合、来源、大小、摘要、上游锁定提交和环境选择，再与当前跟踪源码组装。`provenance.json` 用 `sourceCommit` 表示开发源码基线，`prebuiltCommit` 表示预制物生产基线；二者都不是发布提交。

独立发布提交以 Android 工程为根，只有一个应用，包含审查所需源码、原生复现材料、许可、生产输入与各输出来源记录。构建只需标准 Android 环境、公开 Maven 和 Wrapper，不从开发机读取密钥或回退到调试签名。平台签名，唯一 Release 开启代码和资源优化，按真实 JNI、反射及服务发现合同保留入口。运行时仍从已提取的应用库目录启动唯一 SRT，按[制品规则](../../guides/ARTIFACT-VALIDATION.md)下载环境；不借用开发缓存或调试媒体库。宿主项目不切换默认变体。

## 启动与常用路径

启动画像只描述从系统入口到工作台首帧实际执行的代码。首帧后出现的图标、目录和内容更新不应挤占启动布局。常用路径可以单独提示系统提前编译，不能要求变更设备编译策略、联网或重跑采集才能构建。两种画像都不保活进程、不延后功能，也不改变用户的环境；没有安装或编译画像时仍按原流程运行。

用同一组启动入口的代码分布判断 [DEX 布局](https://developer.android.com/topic/performance/startupprofiles/dex-layout-optimizations)，用最终包中 [ART 画像](https://developer.android.com/topic/performance/baselineprofiles/overview)的实际方法覆盖判断编译提示。两者都不等于平台签名包的启动耗时。原生代码保持 [arm64-v8a](https://developer.android.com/ndk/guides/abis#arm64-v8a) 兼容，不把单台设备的可选指令集当作发布前提。

## 验收和送审

从发布提交重新检出，根目录标准构建后核对唯一 APK 的身份、ABI、实际库、资源及优化后的回调，再由维护者在中国区后台手动指定同一个发布提交。开发提交用于定位来源，不作为云构建入口。构建、包检查、平台打包、签名后真机体验和比赛审核分别记录；任何一步失败都不自动送审、换签或清除数据。依据：[云打包要求](https://developer.picoxr.com/zh/document/distribute/pico-vibelab-requirements/)、[发布指南](https://developer.picoxr.com/zh/document/distribute/upload-to-vibelab/)、[Android 资源优化](https://developer.android.com/topic/performance/app-optimization/enable-app-optimization)、[JNI 规则](https://developer.android.com/topic/performance/app-optimization/jni-keep-rules)。

