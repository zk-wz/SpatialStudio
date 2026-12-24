# 环境层序、观察位置与透视（2）

[场景、透视与小组件](README.md)

## Full Stage全黑与面板首帧修订

2026-11-04，用户反馈“打开后场景是纯黑的，所有面板也都没有出现”，P6-040-I01待验证。只读读取已有结构化日志、空的logcat/crash缓冲、历史进程退出信息及场景选择文件状态；没有保存的场景选择或场景准备/挂载事件。既有最后会话记录Full切换完成，随后进程因另一次安装更新退出，当前安装摘要已不同于上次交付；这些证据不足以确认本次黑屏唯一根因，不把旧会话完成事件算作当前版本运行通过。未启动应用或自动复现。

静态发现Host纹理提交要求已有source绘制列表，但首次录制依赖已禁用SDK代理的dispatchDraw；子层失效也可能只提交旧树。修订让纹理消费端在源已挂载、具有效尺寸且首次/失效时主动调用同一recordContent，挂载/尺寸/恢复明确请求内容帧，录制中再失效保留到下次；纯效果沿用持久源，仍为UI线程和原Stage时钟，无全窗轮询、CPU读回、新窗口或Guest。没有解除真实GPU首帧门控；新增workspace_presentation状态转换、首次源录制及GPU提交日志，不记录姿态或正文。依据与未证明项见[场景研究](../../research/environment/system-scenes/runtime.md#产品版全黑与面板缺失反馈)和[帧管线](../../research/graphics/frames/README.md)。

Debug assembleDebug、checkModuleBoundaries通过，相关UI源及主题根静态样式0错误/0警告，TODO210项与diff静态检查通过；主APK仍为八景目录且没有.bundle负载。最终快照87527310字节、SHA-256为6f75ed2911f39cee0aa56dddadd68f71102a978c5a7b9063ce001f4adc68e005，已用install-linux.sh --configuration Debug --apk <项目内Debug快照> --no-launch保留数据安装，设备主APK摘要一致。使用项目内快照避免并行构建替换待部署成品，没有卸载、清数据或重新初始化。

未自动启动/重启应用、运行Guest、截图、注入或执行主机/设备运行测试，未重读当前build；G0～G6与Android Release结论保持，原故障未复验，不能标已解决。交用户手测：进入Full能否看到首页和常驻面板，首次从“沉浸场景”选择黑独山后的导入/真实画面、系统半透视及退出再进；已有记录缺失时背景为空，不自动选择/下载任意环境。若仍黑屏，新日志可区分HMD样本、摆放、源录制和GPU首帧停点，但日志不替代头显实图。

## Full Stage官方场景选择静态交付

2026-11-04，用户明确反馈固件黑独山独立Demo“已验证可用”，要求将官方环境集成到SpatialStudio的Full常驻操作面板，并指定与当前rootfs/补丁完全相同的缓存机制。本轮已完整提取八套原始Bundle，检查全部成员CRC、模型名/组件数及依赖闭包；发布GitCode scenes-2026-11-04，全部附件匿名完整下载大小/SHA-256通过，目录固定在versions/spatial-environments.json，来源与权利边界见[环境研究](../../research/environment/system-scenes/README.md)。

app持有目录、校验、私有缓存及成功选择持久化，窗口层使用公开AssetBundle FROM_STORAGE/Entity接口，在完整组件检查后替换当前环境；失败/取消保留原场景，最新请求胜出。常驻原面板新增场景页，保留管理及应用入口，无新增窗口容器。Debug复用“SpatialStudio 调试缓存”无代码base和静态asset splits，选择时导入后加载；不运行时追加资源，不新增Provider或存储授权。初始100%、Progressive允许0～100，换场景不重开Stage；未找到公开Shared全局沉浸度读取接口。

Debug assembleDebug及checkModuleBoundaries通过；新增场景页、面板及主题根的样式检查0错误/0警告；Python编译与209项TODO静态校验通过。主APK仅包含与源目录字节一致的清单，不含.bundle或Demo场景负载，大小87227318字节，SHA-256为8d9af339287243bcaa55f9cef8f56156a2a1745060a537f3b5e3c01be8e7847b。11份本机成品的大小与完整SHA-256全部通过；保留数据安装资源包base及11个归档split，再仅安装正确主应用，设备主APK摘要与成品一致，缓存完整APK摘要由部署器逐一核对。

未自动启动/重启应用、运行Guest、注入输入、取图或执行主机/设备运行测试，未重读设备build；当前固件识别和G0～G6保持原证据，Android Release不在范围。待用户手测：Full常驻面板选择黑独山后自动加载、系统半透视、重复使用缓存、准备中改选/取消、失败保留原场景、退出再进恢复，以及其余七景与实际窗口共存/内存性能；安装和静态检查不代表产品运行通过。

---

[前篇：环境层序、观察位置与透视（1）](scenes.md) · [后篇：固件资源与环境实验](models.md)
