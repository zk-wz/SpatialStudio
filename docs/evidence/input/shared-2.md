# 共享空间独立键盘与修饰键（2）

[文字输入、键盘与手势](README.md)

## Shared Firefox Ctrl+A复验失败后的应用按键目标修订

2026-11-17用户复验上一版明确仍失败：Shared全功能Ctrl亮起后无法解除，Firefox中一次Ctrl+A也不成功，而Full同操作可用。上一版仅修饰预选与整组投递修订未解决原故障；本条替代其“来源补充尚未取得”的调查状态，不将旧Debug/安装当通过。原失败操作未由Agent重新执行。有效目标与顺序见[键盘设计§3.2](../../design/input/SPATIAL-KEYBOARD.md#32-shared-space自有键盘试用)及[Plan](../../plans/input/SHARED-SPATIAL-KEYBOARD-PLAN.md#firefox-ctrla复验失败后的应用键盘目标修订)。

静态对比Full ModelKeyboard→ImmersiveScene.key与Shared SpatialKeyboardInput→SharedKeyboardTargets→LinuxContainerActivity.dispatchKeyEvent，二者最终都走同一CompositorHost.onKey→内置过滤或nativeKey。Full按实际业务焦点窗口投递，不要求存在IME文本编辑；Shared却在窗口有效/直接输入传输之外继续要求LinuxImeView.inputActive，而且在记录当前应用目标时也先检查完整可投递性。应用没有启用该文本编辑协议时，即便它是合法的键盘焦点窗口，组合仍被Shared前置条件挡住；上一版canSend=false又保留Ctrl已选状态，造成再次点击不能取消。该静态差异与用户报告相符；未收集当前操作的运行状态，不将其外推为所有Firefox输入故障唯一原因。

现在Guest按键端点在真实应用原生激活及真实Guest左键点击时记录，允许先记录后等待传输就绪；实际投递继续要求当前有效来源、窗口/呈现代际仍有效、Activity未退役及directHardwareInput传输。只将文本输入启用条件从通用按键资格移至literalAvailable，表情/文本直接提交继续受原inputActive限制；Host编辑器原可用性约束保持，实际光标、候选和光标入口仍依真实文本元数据。没有按Firefox名称/标题特判，不创建Guest会话、不绕过Android/PICO权限或原PC协议/源身份检查。Shared应用命令通过原Activity按键转换及同一sink进入Guest，物理接管也覆盖当前独立键盘服务的合法应用端点，不再等文本编辑启用才收起。

已选Ctrl/Shift等再次点击始终移除本地预选；有效目标时附带一组单次按下/释放，无目标时只取消意图、不发送。第一点击仍只预选，普通键仍按有效目标生成组合并清空预选。Full默认canSend=true且预选仍受原enabled控制，原已工作语义与场景路由保持；没有改变键盘外观、音量、大小、布局/位置记忆或系统前景。

新增两项来源模型规格覆盖无文本编辑的合法应用可取得按键目标、literal仍不提交、来源失效后拒绝，以及命令回调捕获原目标、不随中途当前目标变化改送；同步修订无目标重复点击为取消预选的规格，原组合顺序和修饰释放规格保留。Debug打包、窗口规格源码及模块边界317任务成功，244项TODO及差异静态通过；规格只编译未执行，无Agent启动应用/Guest、注入输入、打开窗口或运行测试，无Release、提交或push。

待用户原位复验：Shared在Firefox页面及实际文本框分别点击Ctrl→A，应完成对应全选并清除预选；Ctrl第二次点击应熄灭且不残留按下，Ctrl→Shift→A和Shift→A保持组合顺序，重复命令后普通字母不带上次修饰。再确认页面未编辑时命令可用、切换应用后不投给旧来源、真实物理输入接管收起及Full原Ctrl+A保持。未复验前本故障继续待验证，不能将仅安装写成已解决。

本轮成功APK固定快照经项目入口保留数据--no-launch安装完成，未启动或执行动态验证；Firefox原位Ctrl+A仍待用户验收。

---

[前篇：共享空间独立键盘与修饰键（1）](shared.md) · [后篇：输入延迟、跨窗焦点与候选归属](focus.md)
