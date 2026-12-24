# Full Stage羽化过渡与缩放角接近显示

[图形、羽化与性能](README.md)

2026-11-03，P6-039，SDK BOM 6.1.9 / SpatialUI 1.2.5。用户报告焦点提升后旧羽化突然消失、另一窗口羽化突然出现，要求暂时隐藏窗口左侧操作按钮，并让左右下角缩放入口默认隐藏、鼠标或视线靠近才显示。这些是用户提供的事实及要求；本轮仅静态分析、Debug构建和保留数据安装，不启动应用或执行任何测试，Android Release不在范围。

## 羽化的生成、消失与中断

静态根因是优先级提升直接调用visual.reset清除旧遮罩，而后续assignMask直接替换纹理，局部效果没有时间轴。现在优先级仍即时更新真实命中平面，显示侧保留旧遮罩，由同一状态管理新、旧遮罩的插值。出现从空遮罩渐入，消失向空遮罩渐出；连续反向切换交换两端并保留当前透明值。按来源family集合识别关系变化，移动产生的纹理和矩阵更新不重启动画，附件数量不单独构成优先级。

局部过渡暂用720ms与cubic-bezier(.3,.2,0,1)，复用此前恢复的整窗透明动画参数；这不是已恢复的原生局部羽化时间常数。整窗35%进入、30%退出及0.5透明度保持。遇到尚未完成的过渡又切到第三种关系时，工作队列只做一次256×224 GPU合成快照作为新起点；通常过渡逐显示帧只更新插值，不重新扩边或模糊。异步结果核对成员、尺寸及遮罩代次，过时结果释放并重新失效；关闭及动画结束释放持有的旧遮罩。

Host正文、附件与控制叶使用相同的新旧遮罩插值。Linux经v4 nativeFeatherMask传递两个不可变HardwareBuffer及初始进度，后续nativeFeatherBlend只传标量；合成器沿既有timer合并最终blit，复用真实内容FBO，不重导入Guest、不发送伪首帧回执。Shader使用纹理单元1和2，完成后恢复绑定及active单元。目标SurfaceHandle、目标尺寸、HB尺寸/FP16/存活和有限进度均有校验。

静态预算为每个过渡中的Linux接收面多保留最多一张旧448KiB遮罩，复杂中断另生成一张临时448KiB快照；持续移动的既有caster/receiver缓存另计，不能由这些数值推断峰值内存或真实耗时。Host最终绘制增加第二份遮罩采样，64×64控制叶在遮罩或动画进度变化时合并提交，普通动画不新增轮廓模糊。实际GPU耗时、驱动Shader执行和显示流畅度未测量。

## 控件显示与视线权限

Full Stage左侧操作ModelPanel已从组合中移除，同时撤去该面板输入和遮挡注册；现有右侧翻译内容的会话保留。Shared Space入口不改。

左右下角L形缩放视觉初始opacity为0，原6.4cm局部薄命中面保留，周围3cm用于接近判断；鼠标射线投到窗口局部延展平面，视线用实际眼睛射线，避免取另一平面的Z直接比较。接近以85ms指数响应显现，离开以140ms响应淡出，进行中的缩放保持当前角标可见；悬停放大沿用原参数，固定尺寸窗口无有效缩放入口。完全隐藏的角标不贡献caster轮廓，仍保留发现热区。

PICO的[空间悬停说明](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_内容布局与呈现_为-2d-内容添加空间效果_空间悬停.md)明确被动视线悬停可由系统执行而不向客户端回传，不能把PointerEvent当作持续眼睛射线。因此采用官方[视线追踪接口](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_追踪_视线追踪.md)与[DataProvider状态规则](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_追踪_dataprovider-使用说明.md)：Full Space首次进入通过系统请求com.picovr.permission.EYE_TRACKING，已授权才启动EyeTrackingProvider，仅STARTED时使用当帧位姿；后台或退出停止。不保存或记录眼睛位姿、方向、注视目标与历史。拒绝后不反复请求，鼠标缩放仍可用，用户可在系统权限设置中重新授权。真实设备权限交互和追踪可用性未验证。

## 交付与手动确认

Debug assembleDebug、checkModuleBoundaries、40项JNI导出及compileDebugUnitTestKotlin通过，规格源码只编译未执行；Rust格式、SpatialUI样式0错误/0警告及TODO207项通过。最终APK SHA-256为c3ad99d10373185c535af56ec2b6669114202714cdb9bb50ebe084525d7da014，install-linux.sh --configuration Debug --no-launch已确认保留数据安装成功。Agent未启动应用、运行Guest、开窗、注入输入、截图、采样性能或运行主机/设备测试。

交用户手动确认：初始左右下角均不可见，分别用鼠标和已授权视线靠近时应平滑显现，缩放中保持，松开并离开后淡出；左侧操作面板应消失。重叠的Host首页/播放器与Linux窗口轮流聚焦，应连续生成/移除羽化；快速来回及三个主体间切换不应闪白或硬跳，移动中动画不能不断重新开始。实际方向、透明值、权限、命中平面和开销均待用户确认，P6-039及原有Gate保持开放。

