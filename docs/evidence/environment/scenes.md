# 环境层序、观察位置与透视（1）

[场景、透视与小组件](README.md)

## Full Stage环境解除首页纹理等待静态修订

2026-11-04，P6-040-I04。用户复验入口预载版后明确反馈“没有任何反应变化”，打开仍长时间黑屏、之后才可能显示环境；前版未解决，I04保持开放，不把安装/资源加载成功标为画面修复。未主动复现或读取运行日志，本轮只按静态分析、Debug构建与仅安装执行。

静态确认前版仍把环境眼高采样、入口预约领取和实际挂载放在scene.presentationReady后；该条件除了定位还要求首页home_frame及home_texture。因此模型即使在Shared预载完，进入Progressive100后仍会被首页纹理阻塞；系统直接恢复Stage、没有入口预约时，还会连模型加载也延迟到首页就绪。它是可确定的多余依赖，与用户现象一致，但未证明全部等待来自此处，不能据此排除资源首次GPU提交或其它初始化。

现由ImmersiveScene在SpatialView接入后按本次STARTED/SUPPORTED真实HMD样本冻结一次眼高，首次附着和原有tick维护，不增加Provider、权限或持久化。ImmersiveEnvironment只以候选ticket触发准备：立即领取预载实例或开始异步加载，然后只等有效环境原点，再设置原高度外层及背景绘制组并启用。候选不再以presentationReady为前提或因其变化重启；首页真实GPU帧门控和workspace入口确认继续独立保留，环境自身高度/排序、旧景资源寿命及Main清理语义保持。

本轮只改环境依赖及原点采样，不改Back/Shared返回分支、不增加容器、不重开Stage或伪造沉浸度设值。SDK6.1.9的Resource.valid和ModelComponent公开属性没有最终GPU可见回执，StageImmersionManager仍只读；没有把挂载当成头显像素，也没有声称系统直接恢复已能自动透视过渡。官方页面及边界见[加载策略](../../research/environment/full-stage-environment-loading.md)。attached摘要增加预约复用、加载至挂载耗时和当时首页就绪布尔值，不记录位姿/眼高/正文/路径，不运行采样。

Debug assembleDebug及checkModuleBoundaries通过，定向样式0错误/1条既有collectAsState建议；TODO220项、差异空白、相关文档引用和源码依赖静态检查通过。APK固定快照为tmp/full-stage-environment/early-attachment/spatialstudio-early-environment-debug.apk，87749350字节，SHA-256为7fbe158774107eb7b653e81a5bfc8a8a75d2a09e50cca0e38c36ebbffdc74099，DEX含environment-before-home-frame-v2及既有background-draw-order-anchor-v2，APK不含环境Bundle或rootfs/补丁归档。保留并行Host线程归属修订，没有还原其他工作区修改。

install-linux.sh --configuration Debug --apk该项目内固定快照 --no-launch保留数据安装成功，pm path与已装base.apk摘要核对一致。未启动、重启、运行Guest、开关窗口、注入、截图、采集运行日志或执行主机/设备测试；Android Release、G0～G6及性能Gate保持。用户手动检查已保存阳朔首进/再次进入的黑屏时长、环境是否可先于首页出现、Full内换景旧景保留、环境高度与遮挡；结果仍待复验，不写已解决。

## Full Stage加载前保留原画面静态修订

用户随后复验仍长时间黑屏，前版未解决；当前解除首页等待的修订及边界见[后续修订](#full-stage环境解除首页纹理等待静态修订)。以下只保留当时实现与交付事实。

2026-11-04，P6-040。用户确认当前环境遮挡已解决，I03按用户反馈闭合；随后反馈进入Full时背景黑屏数秒后才出现环境，记录I04待验证。静态发现Progressive100已打开后才开始校验/解析及模型创建；精确SDK6.1.9不支持存活Stage改style，沉浸度接口也没有主动设值，不能用Mixed→Progressive原地切换或Progressive0冒充常显透视，依据与范围见[加载与画面保留](../../research/environment/full-stage-environment-loading.md)。

两个入口改为先在原Shared画面下完成文件校验、Bundle资源预载、完整Entity实例化、禁用候选及模型/灯光数量核对，再打开原Progressive Stage；显式切换的准备回调在销毁旧应用窗口之前执行，失败不先关掉原画面。Stage消费同一预约模型，不再加载第二遍；无保存选择仍Mixed。首页定位/真实GPU帧与所选环境挂载分别确认，候选完成眼高及背景排序后才确认入口，避免首页先就绪导致来源窗口及预约提前释放；没有添加固定等待时长冒充渲染完成。

Full内换景保留旧根及其Bundle，候选准备期间禁用，完整接入并确认ticket仍有效后再启用、释放旧景及保存选择；取消、失败和迟到请求只释放候选，同ticket暂停恢复不重复创建。预载资源有明确预约及模型所有者，先销毁实例再releaseModel/close。保留既有层序修订、窗口材质/羽化、系统沉浸比例和缓存来源，不重制、上传或强制重新下载场景，也不自动重建Stage。

Debug assembleDebug及checkModuleBoundaries通过，定向SpatialUI样式0错误/3条既有collectAsState生命周期建议，TODO220项及本轮空白/引用检查通过。最终交付保留并行的入口Main.immediate及事务线程修订，避免Entity清理回到Application的IO线程。静态比对确认Scene的Back与close方法、模式按钮的Shared返回分支保持，准备回调只作用于IMMERSIVE入口；没有执行主机/设备测试、规格用例、smoke或性能采样。

最终快照为tmp/full-stage-environment/loading/spatialstudio-prepared-environment-final-debug.apk，87749802字节，SHA-256为c30e7726b3c29166f6f6376adc257800da1e3f4f317ab9b3c90d5c0b61620d8d；DEX含prepared-before-stage-entry及既有background-draw-order-anchor-v2，APK未含环境Bundle、rootfs或补丁归档。install-linux.sh --configuration Debug --apk该项目内快照 --no-launch已保留数据安装主应用，pm path及已装base.apk的sha256sum与快照一致。

未启动、重启、运行Guest、开关窗口、注入、截图、调整沉浸度或读取运行日志，未重读设备build；G0～G6及Android Release状态保持。入口模型确认是加载及挂载确认，不是GPU fence或最终头显像素回执；驱动首次提交、系统直接恢复Stage Activity、加载中断及真实延迟未证明。用户手动检查已保存阳朔首进/再次进入时的原画面保留、Full内换景及取消后旧景保持、系统沉浸调节、遮挡修订及退出；I04和原高度I02继续待用户复验，不以静态构建或安装标已解决。

## 阳朔环境遮挡的排序参考静态修订

2026-11-04，P6-040-I03。用户明确复验前版在阳朔仍遮挡全部窗口，因此ec98d399718d88b1f180fd51c66df39a715c74c8821ac4393117886a2241985a版本的深度/公共偏置修订无效；用户反馈是失败证据，本轮未自行复现。静态继续核对精确SDK6.1.9及同一20261001固件，发现原偏置跨观察点后仍被投影距离平方处理，且环境DrawOrderGroup使用独立参考；不能把负数距离假设当作层级保证。原始位置、编码公式、工具回退和限制见[层序依据](../../research/environment/full-stage-environment-layering.md)。

第二版撤掉窗口的跨观察点公共偏置，保持全部显示材质关闭场景深度测试及原family/子层排序。新增EnvironmentDrawOrder，为原环境模型和粒子的每个绘制组设置零透明、无输入的Model参考节点；原成员组内顺序保留，无有效原组的实体独立分组。参考节点以order0提供大于最大窗口根距离加20米的排序参考，可见环境不移动、材质及眼高补偿保持；参考距离余量按反三角不等式检查，至少5米余量内不逐实体写Transform。原始数量核对先完成，再添加辅助节点；失败/取消不替换旧根，换景和退出按环境生命周期释放注册及辅助节点。

八套原始Bundle的静态清点通过，阳朔含50个模型、21个绘制组组件及1个容器，组件的原始group字段有2种资源ID，其中含零ID，不能把序列化ID当成运行时有效组；代码以公开isValid判断无效组并独立处理。湖边别墅6个和黑独山1个粒子实体也纳入，不只改远山或按阳朔名称特判。原资源及GitCode直链不重制，已有下载缓存继续复用。

最终Debug assembleDebug及checkModuleBoundaries通过；样式检查0错误/1条既有collectAsState生命周期建议，TODO220项及本轮空白/引用静态检查通过。未执行规格、主机/设备测试或性能采样。最终固定快照为tmp/full-stage-environment/yangshuo-layering/spatialstudio-background-anchor-debug.apk，87735874字节，SHA-256为61472009af066265d70e79e63485241edb0f1088975548d2ab22858a69429383；DEX包含background-draw-order-anchor-v2，移除workspaceSortOffset，APK无环境Bundle。

通过install-linux.sh --configuration Debug --apk该项目内固定快照 --no-launch保留数据安装主应用，pm path及已装base.apk的sha256sum与快照一致。没有启动、重启、打开/关闭窗口、运行Guest、调整沉浸度、注入、截图、采集运行日志或执行动态测试；未重读设备build，G0～G6及Android Release状态保持。其它并行修改沿工作区保留，本轮不暂存或提交。

交用户正常重开主应用进入阳朔，确认Host主面板、Linux窗、常驻恢复面板、菜单及拖动/缩放控件，在失焦、重叠、缩放重建和换景后是否不再被遮挡；同时观察环境云、植被、水面及含粒子场景的层次。零透明参考节点的目标固件行为、最终合成和新增绘制组的实际开销仍未证明，P6-040-I03保持待验证，不宣告故障已解决，也不恢复沉浸度豁免实验。

## Full Stage环境始终位于窗口之后静态修订

用户后续明确复验该版在阳朔仍遮挡全部窗口，此版修订无效；以下构建与安装事实保留，当前实现及待验范围以[排序参考第二版](#阳朔环境遮挡的排序参考静态修订)为准。

2026-11-04，用户反馈环境山体覆盖窗口，要求全部环境内容处于窗口之后，记P6-040-I03待验证。静态确认Linux/Host的非最高family内容仍开启场景深度测试，可能被环境几何裁切；只改聚焦窗或环境位置不能覆盖所有窗口。SDK6.1.9公开VideoMaterial深度接口及SortAsUIElementComponent支持本轮使用的控制，源资源内部排序与依据见[层序分析](../../research/environment/full-stage-environment-layering.md)。

全部Linux/Host正文、附属面板的新Surface目标统一关闭depthTest及depthWrite，删除激活/失焦和最高family重新开启深度测试的入口；拖动柄、缩放角标、预览和指针保持相同的既有材质策略。实际可见叶追加相同的公共前景排序偏置，保留family根距离差和子层偏置，用于尝试防止透明环境后绘制覆盖窗口；场景原模型、内部材质/DrawOrderGroup、粒子、光照和眼高补偿保持，窗口间羽化、输入命中、Back/关闭/退出未改。

Debug assembleDebug及checkModuleBoundaries通过，编译提示既有INVISIBLE_REFERENCE文件抑制警告，没有新增私有SDK接口；TODO220项及本轮差异检查通过。三份底层显示文件单独运行样式检查会因不含PicoTheme入口而报R1；补入未修改的ImmersiveWorkspace主题入口作为检查上下文后，0错误/0警告。未运行主机或设备测试、规格用例或性能采样。

固定快照为tmp/full-stage-environment/layering/spatialstudio-environment-layering-debug.apk，87683514字节，SHA-256为ec98d399718d88b1f180fd51c66df39a715c74c8821ac4393117886a2241985a；DEX包含公共前景排序及原眼高标记，APK未包含环境Bundle。install-linux.sh --configuration Debug --apk该项目内快照 --no-launch保留数据安装主应用成功，pm path及已装base.apk的sha256sum与快照一致。使用已有下载清单与缓存，不重制或上传资源。

未启动或重启应用、运行Guest、开窗、调整沉浸度、注入、截图或采集运行日志；未重读设备build，G0～G6和Android Release状态保持。用户手动检查山体前的Host/Linux窗口在激活、失焦后都可见，常驻面板/菜单/控件不被遮住，尺寸重建及换景继续保持；窗口间层序/羽化和环境自身遮挡应保持。最终合成、透明特效排序和原故障是否消除仍未证明，不以编译/安装成功标已解决。

## Full Stage环境观察点高度静态修订

2026-11-04，用户要求停止沉浸度豁免的更多尝试，改处理进入Full后人在场景很高处，并确认所有场景相同，记P6-040-I02待验证。原挂载直接把官方模型放到identity Stage owner，未见重复负向偏移；源资源组合变换后的极简黑水平面Y=-1.6000m、黑独山近地范围约-1.7910～-1.6386m、别墅原点地毯约-1.3382～-1.3359m。与Stage脚下原点不匹配、额外叠加素材负高度的推断符合现象，但没有恢复全部WorldSpace父坐标链或完成真机复验，不认定唯一根因。

ImmersiveEnvironment在首页呈现ready后用已有真实placementPose取得位置，通过公开owner转换冻结一次眼高；完整加载的环境模型加入独立父Entity，父节点Y为该值，不改原资源内部变换、比例、水平位置和朝向。换景复用当前Stage的高度，正常抬头/蹲下及暂停不跟随，下次Stage重新取样；无有效定位时等待，没有固定1.6m或全场最低包围盒补偿。实际眼高不写日志/偏好，附加日志只记录固定stage-entry-eye-height标记。原模型计数、缓存、选择、取消/失败、销毁及Stage样式保持，详见[源证据、推断与限制](../../research/environment/full-stage-environment-placement.md)。

本轮只修改环境挂载与对应文档。Main、WorkspaceModeButton、WorkspaceController、ImmersiveScene和ImmersiveWorkspace与本轮前置快照摘要一致，没有修改窗口位置、尺寸、输入或Back/关闭/退出通路，没有继续Volume或选择性沉浸度实验。REA Android适配器缺失后用已有SDK静态工具核对Java，原生加载回调用REA/Ghidra与NDK反汇编交叉核对，Evidence和边界见专项记录；这些均未执行目标程序。

Debug app:assembleDebug与checkModuleBoundaries通过；相关样式静态检查0错误、1条原有collectAsState生命周期建议，未新增UI。TODO及本轮diff检查通过。固定快照tmp/full-stage-environment/placement/spatialstudio-environment-placement-debug.apk为87684614字节，SHA-256为76efa0b4698aa1c71666c1d569151e2935e7b88dc3310f4a39d6272a01d6f435；静态核对为主应用com.zkwz.spatialstudio、targetSdk36及arm64-only，DEX包含高度对齐标记，APK无环境Bundle。当前rootfs/补丁/场景供给不变，使用已有下载缓存，不上传或重制素材。

install-linux.sh --configuration Debug --apk该项目内快照 --no-launch已保留数据安装主Debug成功，pm path及已装base.apk的sha256sum确认摘要一致。没有启动或重启应用、运行Guest、开窗、调整系统沉浸度、注入、截图、采集运行日志或执行主机/设备测试；未重新读取设备build，G0～G6与Android Release状态保持。

交用户手动进入Full检查之前偏高的场景，再切换一套比较观看高度；低头/蹲下和移动时环境应固定，重进Stage时重新取基准，普通窗口及退出行为应保持。坐姿/站姿进入的实际感受、近地几何与真实地面关系和原故障是否消除均未证明；素材本身观看高度不同，不承诺每套地面都在同一数值。P6-040-I02仍待用户复验，不以静态构建或安装成功标已解决。

## Full Space环境与窗口分离Demo静态交付

2026-11-04，用户报告系统沉浸度降低时环境与全部应用模型窗口一起消失，要求先用最小Demo验证分离容器。沿用禁止Agent动态测试的边界：本轮只静态修改、Debug构建和仅安装，未启动应用、开窗、调沉浸度、注入、截图、读运行日志或执行主机/设备测试；没有重读设备build，G0～G6与Android Release状态保持。

独立包com.zkwz.spatialstudio.environmentdemo仍名“Full Stage 环境 Demo”，targetSdk36、minSdk35、arm64-only。默认根改为800×720×400dp的Volumetric WindowContainer，包含SDK原生计数UI和真实ModelComponent平面；用户点击“开启官方环境”才打开同应用非默认Progressive Stage，初始100、范围0～100，沿用原始黑独山Bundle。窗口显示真实Stage沉浸度及环境加载状态，点击计数更新模型材质；关闭环境按钮只关闭该诊断Stage。结构、资源与用户步骤见[专项记录](../../research/workspace/full-space-container-immersion-demo.md)，没有迁移产品窗口或修改主应用退出通路。

以-PfullStageEnvironmentDemo=true执行app:assembleDebug和checkModuleBoundaries通过；SpatialUI样式静态检查0错误0警告，TODO220项和diff检查通过。APK静态确认唯一Launcher与Application为Demo、默认根为WindowContainer、非默认Stage Activity非导出、模型平面及控制器类和separate-containers-1修订存在；Bundle为ZIP_STORED，87247084字节、SHA-256为53574e2cb6709be24787cabf48be7da21f58e44fdfef63c2ff6eefe8eda3d95e，与既有固件资源一致。Main、WorkspaceModeButton、WorkspaceController、ImmersiveScene及ImmersiveWorkspace在本轮前后源码摘要一致。

固定快照tmp/full-stage-environment/container-demo/spatialstudio-environment-demo-debug.apk为171581215字节，SHA-256为4e477ec9340c830f947d8014ebc214cf8c78d540fd184548d6ed0b1affa8dec6；install-linux.sh --configuration Debug --apk该项目内快照 --no-launch保留数据安装成功，pm path和已装base.apk的sha256sum确认摘要一致，不执行启动。未修改主应用已装APK、rootfs、补丁、缓存权限或正式供给。

运行未验证。交用户先在无Stage时确认原生UI、计数及模型颜色，再开启环境并用系统调100%、50%、0%，分别确认原生UI、模型平面和点击更新；调回100后关闭环境，确认透视恢复及计数保留。0%时若两者消失即记录失败，不自动重试；原生UI保留而模型消失也不能算模型窗口方案通过。此Demo即使通过仍不替代真实Linux纹理、多窗口、拖缩、遮挡、附件及性能验收；CLI/托管工具限制见专项记录。

## Full未选场景恢复Mixed入口静态修订

2026-11-04，用户要求只做静态分析和修改，禁止动态测试，明确不改退出通路。前版Progressive0并未通过用户复验，不能把此值当作Mixed透视工作区。匹配官方指南说明Mixed始终渲染虚拟实体，Progressive0不渲染虚拟实体；公开Stage6.1.9说明Immersion声明只对Progressive生效。修订范围为进入Full时的样式选择，不为未证明的100%黑屏根因做保证。

两个入口共用workspaceStageStyle：等待后台目录ready，无有效保存场景时返回Mixed，有成功保存且在目录内的场景时返回Progressive。Stage声明100/0/100仅作用于后者，Mixed保持透视及实体UI；目录读取不启动场景传输。首次在Mixed内选景先加载模型预览，重新进入Full才启用场景IBL及系统渐进，活跃Stage不原地修改样式；已有Progressive内换景不改变比例。中英文提示和使用指南已同步此限制，来源与状态见[研究](../../research/environment/system-scenes/runtime.md#按场景选择状态修正full入口)。

静态哈希对照确认WorkspaceModeButton退出请求处理与Shared退出分支、WorkspaceController、ImmersiveScene和ImmersiveWorkspace源码与本轮开始一致；Back、关闭、确认、定位及原窗口销毁事务未修改。Debug assembleDebug和checkModuleBoundaries通过，相关UI入口样式0错误/2个既有警告；APK八景目录存在且不含.bundle。固定快照84524746字节，SHA-256为0cab1f29cfc2b2351eee67e33c3fa6da0d8e2f83bff932beaf4869b41fe1308d，已通过install-linux.sh --configuration Debug --apk <项目内Debug快照> --no-launch保留数据仅安装，设备主APK摘要一致。

本轮未启动、重启、取图、注入、运行Guest、读取运行日志或执行主机/设备动态测试；只做静态检查、构建及安装确认，没有重读设备build。原黑屏、透视与模型面板是否实际恢复待用户手测，有保存场景时的Progressive和首次预览同样未验；旧现场和GPU提交不替代本版实图。G0～G6、Android Release及P6-040-I01保持原范围，未标已解决。

## Full未选择场景时默认透视修订

2026-11-04，用户复验仍全黑，并明确澄清“进入了沉浸模式，没有选择沉浸场景，默认来讲应该是透视模式”。触发范围是进入Full后的空环境，不是普通Shared启动自动进入Stage。只读已有日志显示本次普通启动后才记录Full切换请求，首页和常驻面板均出现source_recorded/gpu_committed，首页ready且切换完成，无场景准备/挂载；这些事件不证明最终头显看见面板，前轮首帧修订未通过用户复验，不标原故障已解决。

已确认Stage无条件声明Immersion(default=100,min=0,max=100)，两个Full入口都用Progressive；尚未选择任何场景也关闭透视，留下空黑背景。修订为初始0%、系统可调0～100，默认保留透视，界面明确加载后通过系统调节沉浸度查看；换景不重开Stage或重置当次比例，场景选择记忆和下载校验保持。默认Shared启动与显式Full确认入口保持，未修改未证明有错的启动容器，也未调用内部沉浸度setter或伪造系统能力。SDK6.1.9公开StageImmersionManager在核对范围内只提供读取和监听，依据见[研究记录](../../research/environment/system-scenes/runtime.md#未选择场景时默认透视)。

Debug assembleDebug及checkModuleBoundaries通过；编译MainKt字节码确认公开Immersion工厂实参为0/0/100，入口样式静态检查0错误/2个既有collectAsState警告。APK八景目录存在且没有.bundle负载；固定快照84488106字节，SHA-256为6a31fc5956d46220a650d5436786c40b409f790144366c7551b7de40e68780fe。已通过项目install-linux.sh --configuration Debug --apk <项目内Debug快照> --no-launch保留数据安装，设备主APK摘要一致，无卸载或清数据。

未自动启动/重启、运行Guest、截图、注入或执行主机/设备运行测试，未重读设备build；G0～G6及Android Release状态保持。交用户复验仅本次入口：进入Full且不选场景时是否透视、首页/常驻面板是否实际可见；随后选择场景、用系统调节虚实比例及退出再进记忆。修订已构建安装，原黑屏及面板可见性仍待用户确认，不由静态字节码或安装推断运行通过。

---

[前篇：常驻场景与沉浸度](immersion.md) · [后篇：环境层序、观察位置与透视（2）](scenes-2.md)
