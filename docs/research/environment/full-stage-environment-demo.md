# Full Stage 虚拟环境与渐进沉浸 Demo

[环境、透视与资源](README.md)

更新：2026-11-04；归属[P6-039](../../work/windows.md#shared-与-full-的内容迁移沉浸环境)。本页记录早期自制场景与IBL诊断：用户已确认替换官方样例IBL后有效，但素材粗糙，不满足使用要求。当前Demo改为固件的完整黑独山环境，资源、现行准备/构建命令和验证状态见[系统环境提取与Stage验证](system-scenes/README.md)；不再以本页自制素材作为当前Demo内容。Android Release不在本轮范围。

## 全黑反馈与静态定位

用户复验不压缩修订后仍为全黑。已有私有JSONL依次记录geometry开始、geometry_loaded及lighting失败，未到attach；同一进程SDK日志明确`TextureResource::loadFromAssets`在`environment.ktx`报`INVALID_CONTENT / Unable to decode texture`，资源错误码7。由此确认当前GLB加载成功，失败点是自制KTX环境光解码；之前的不压缩修订没有解决显示故障。现有初始化把环境光失败后的整棵模型销毁，因此没有任何场景挂载；该事实不证明GLB材质已经成功出图，显示仍保持失败/待修。

用户确认官方沉浸度调节可操作，看到的环境全黑；只读已有Logcat取得首版`scene_load_failed`及`ResourceLoadingException`，确认发生资源加载异常，但首版未记录步骤，尚未区分GLB与IBL。首版的可见场景与环境光均为仓库脚本自行制作，不是系统默认环境；当前保留自制可见模型，环境光改用下述官方样例成品。

首版APK静态确认GLB和KTX均为ZIP Deflate压缩成员，未配置对应noCompress；[6.1.9资源加载API](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-entity/-companion/load-suspend.html)明确AssetFileDescriptor来源要求APK内不压缩。首版只记录异常类型，且只有Logcat输出，不能区分几何/光照/挂载失败；本轮先补齐资源打包契约和持久分步诊断，再交用户复验。打包遗漏是已确认的静态问题，是否解释本次全黑仍待实际日志和原操作证据，不将其标为已解决。

修订仅在环境Demo构建中为GLB/KTX加入noCompress，并静态核对最终APK的ZIP_STORED方式和素材字节；最小Application补上有容量上限的私有rolling JSONL，场景记录geometry、lighting及attach步骤，不保存素材正文或异常中的私有路径。场景失败仍报告真实失败，不用空实体、替代成功或跳过环境光隐藏异常。

本轮构建期间普通Debug并行覆盖共享输出，静态检查已报缺少Demo素材，但当时Shell没有遇错即停，仍将普通Debug保留数据仅安装；未启动或清数据。已将Demo输出隔离到`SpatialStudio/app/build/environment-demo/`，后续Shell遇错即停，并在安装前明确核对包名、ZIP存储方式及素材字节，再安装正确Demo。隔离后Debug及模块边界通过；修订APK为84163590字节，SHA-256=`d69582bfc715782c9857b23df2b851190cd75ecdc742f42df100323f8c0e7889`，已正确保留数据仅安装，未启动或测试，显示问题保持待验证。

### 当前环境光修订

移除被目标设备拒绝的自制RGBA16F通用KTX及其生成代码，使用[PICO Welcome Space](https://github.com/Pico-Developer/PICO-Spatial-SDK-Sample-WelcomeSpace/tree/28e389f5b3a1a5022f5bfda873728f37899327a5)的原始`app/src/main/assets/ibl.ktx`。该固定提交的BOM同为6.1.9，[RoomLighting.kt](https://github.com/Pico-Developer/PICO-Spatial-SDK-Sample-WelcomeSpace/blob/28e389f5b3a1a5022f5bfda873728f37899327a5/app/src/main/java/com/pico/spatial/sample/welcomespace/ui/room/RoomLighting.kt)直接以TextureResource加载该成品并设置Stage环境光、强度指数8；本Demo沿用这一公开加载方式，不把扩展名相同视为任意KTX都能解码。

资源成品8386912字节，SHA-256=`1eda10a9fa2221758cf10798d359ce6190cf137f1141b2a0d72f683bb60b9559`，与固定提交的Git LFS指针一致；下载URL、提交、大小及摘要保存在素材目录`resources.json`。仅重命名为`pico-welcome-ibl.ktx`，保留原始字节；按官方仓库声明以CC BY 4.0提供归属和许可证链接，`THIRD-PARTY-NOTICES.txt`随APK交付。天空/远山和地面参照仍使用原GLB/PNG，此IBL不对应自制全景，不能据此验收光照与反射的艺术一致性。

日志修订为`official-ibl-1`，保留几何/环境光/挂载步骤并追加SDK公开资源错误枚举；初始化仍在环境光成功后才挂载，不跳过错误或标注空场景就绪。Debug构建及模块边界通过，APK内GLB/官方KTX均为ZIP_STORED，官方IBL字节及归属声明匹配；最终APK为92550776字节，SHA-256=`26e9e12c0ec52c98c196efddcdd7a5d8c0dacdb8d3cba0f3605de015486d92ae`，已保留数据仅安装，未主动启动或运行测试。当前修订的实际解码、显示及沉浸边界待用户复验，官方样例来源不等于目标头显验收。

## 问题与支持依据

用户希望先确认Full Stage可放置虚拟环境，再观察与Shared Space相似的部分虚拟、部分透视效果。现有产品工作区调用`openStage(..., StageStyle.Mixed)`；该样式不能据此推断渐进沉浸行为，Demo独立使用Progressive，不改变现有工作区。

项目BOM为6.1.9，声明位于`SpatialStudio/gradle/libs.versions.toml`。[同版StageStyle](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/platform/com.pico.spatial.ui.platform.containers/-stage-style/index.html)明确Progressive允许用户调节0～100%；[Stage声明](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.dsl/-stage.html)的Immersion仅对Progressive生效；[DefaultStage](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.dsl/-default-stage.html)支持由Manifest配置默认Stage、样式和沉浸度范围。[StageImmersionManager](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/platform/com.pico.spatial.ui.platform/-stage-immersion-manager/index.html)公开接口提供当前值与监听，没有在此接口中发现运行时设值方法；本Demo使用系统原有调节入口，不添加伪造系统沉浸度的透明度滑块。

同版官方Stage教程说明50%可呈现虚拟环境和VST并存，0%时虚拟实体不渲染，100%等同Full；这并不保证实际显示面积恰好各占一半，边界、朝向及实体显隐以目标固件为准。[Stage环境光](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-stage-environment-lighting-component/index.html)随沉浸度混合环境IBL和系统IBL；ImageBasedLightSource.Single的同版公开API说明要求KTX，目标设备已拒绝原自制文件，现使用同版官方样例的固定成品，不直接以PNG作为IBL。

官方中文llms入口本轮读取失败；有界回退到在线6.1.9公开API及已安装6.1官方知识语料，不复制语料入库。项目未配置本地`.pico-env.json`，全局知识线为6.1，匹配BOM主次版本但不充当补丁级证明；具体调用同时按6.1.9公开页面核对并实际编译。CLI检查报告PICO_HOME及其默认Android SDK探测缺失，未修复或改变工具链；构建使用项目脚本发现的全局工具。托管场景工作流入口返回`Unsupported Editor Workflow input contract`，没有可用Run或其构建证据；本轮按仓库授权完成静态构建与仅安装，不宣称托管流程或动态Gate通过。

## 自制版本实现与边界

包名`com.zkwz.spatialstudio.environmentdemo`，桌面名称“Full Stage 环境 Demo”，targetSdk 36、arm64，沿用项目Debug签名。`-PfullStageEnvironmentDemo=true`仅将独立源集加入Debug并禁用该配置下的Release，与初始化验证配置互斥；普通Debug和产品工作区不接入本场景。

最小Application只初始化统一结构化日志并注册DefaultStage，不创建AppGraph，不准备rootfs、启动Guest或执行环境更新。Manifest替换普通启动Activity，声明Progressive、初始50、最小0及最大100；场景由SpatialView.initial一次加载，组合退出或晚到取消时销毁Entity，不做逐帧重建。

可见场景由`scripts/demo/generate-stage-environment.py`原创生成：2048×1024天空/山脊全景、半径64m且中心高1.6m的天空球、地面网格及前方4m处三根1.2m高参照柱。GLB单位为米、Y向上，脚底原点；天空和参照使用自发光材质以独立观察可见性，不能据此验收PBR照明或反射质量。环境IBL另使用固定官方成品，生成脚本只更新GLB/PNG，不生成或覆盖IBL；旧Demo生成素材与固定官方IBL保留在被忽略的downloads/full-stage-procedural-demo，不入Git；来源摘要及许可证元数据保留在environmentDemo/assets/full-stage-environment。当前固件Demo加载独立下载目录中的原始Bundle，普通APK不打入这些旧素材，也不下载或重新转换。它是基础环境演示，不包含完整三维房间或正式产品环境美术。

## 自制版本交付记录

自制版本使用源集内GLB/PNG及官方样例IBL；当前构建输入已经切换为系统环境完整Bundle，现行命令统一见[固件环境准备](system-scenes/sources.md#demo接入与复用)，不再运行自制生成脚本准备当前APK。

首版Debug编译和模块边界通过；静态检查GLB头、buffer范围、三角索引及31个mesh，KTX格式、六面七级长度，以及APK内素材与源码素材字节一致；合并Manifest确认独立Application、唯一Launcher及50/0/100参数。首版APK为84363426字节，SHA-256为`c5de7f3140492d5a93184fca200ccb15b4ceea623ecc1e778cd18973ca57f52d`；上述检查遗漏压缩方式，用户随后确认全黑，不能作为环境显示通过证据。修订成品、压缩校验及安装结果见本页“全黑反馈与静态定位”。

Demo现使用独立构建输出目录，普通Debug仍用原目录，避免并行构建争用成品；复制后安装前须静态核对包名为`com.zkwz.spatialstudio.environmentdemo`，GLB/KTX为ZIP_STORED且字节匹配。独立Demo APK保留于上述项目临时目录，普通安装不得使用该路径。

## 自制版本用户结果

用户先确认系统沉浸度调节可用，两版自制KTX输入全黑；替换官方样例IBL后明确反馈有效，因此独立Full Stage可显示应用自带环境的基础能力已有用户确认。用户同时明确素材粗糙，要求检查默认系统环境并从固件提取成品；这一结果不等于固件模型已通过、与Shared Space相同质量或完整0%/100%边界与退出验收。G0～G6与P6-039其它未闭合项保持。

