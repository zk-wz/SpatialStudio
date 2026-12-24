# 输入延迟、跨窗焦点与候选归属

[文字输入、键盘与手势](README.md)

## Full候选断流的共享根焦点修订

2026-11-18用户复验Full Linux内置输入法物理键盘两次后无法继续输入，再点击源窗恢复；原入口焦点修复仍未验收。已读现场现成input_method_flow聚合及精确SDK6.1.9/既有OTA ViewLink证据，未启动或注入重现。确认旧适配把V2附件的共享Stage根当独占根修改窗口标志；引擎已入队事件能够回复，汇总不足以定位每次具体抢焦点的语义附件，详见[分析§16](../../research/input/system-ime/focus.md#16-full附件键盘能力与v2共享根修订)。

已将全部模型AttachmentPanel声明统一经过默认不接收键盘的能力适配，应用正文及真实编辑面板显式启用；非编辑对象阻断各自ComposeView子树聚焦，保持鼠标/射线点击；V2不写共享Stage的窗口标志，Legacy独立根保留NOT_FOCUSABLE。不再由栅格层逐附件更改根策略，Shared独立键盘语义保持。Debug、既有窗口规格源码编译及模块边界317任务通过，成功APK快照保留数据--no-launch仅安装退出码0。仅完成静态和交付，未启动应用/Guest、运行JVM/设备测试或Release，未提交/push。

待用户手动复验：Full Linux输入框启用入口，以物理键盘连续输入中文拼音、空格选词及退格，候选持续更新且不需重点击；英文持续输入；候选和入口出现/消失、点选候选和打开/关闭虚拟键盘不改变源目标；Host文件管理/翻译原生编辑仍可输入，Shared独立键盘仍可交互。实际运行未验证，不标故障已解决。

## 关闭附属翻译后恢复 Linux 输入法

2026-11-18 用户报告源应用原本能用内置输入法，侧栏打开翻译并聚焦其输入框后再从侧栏关闭，源应用仍收字符，但 Fcitx 与 Shift 中英文切换失效。源码确认翻译结束时输入控制器会同时清空复用同一 WindowId 的 Guest 焦点和编辑状态，Full 的源窗未发生逻辑切焦，Wayland 也无需为原输入框重发编辑启用。

公共控制器现在独立接收 Guest 焦点及编辑状态，Host 释放时只退役当前 Host 组合、按键及在途代际，继续用仍有效的 Guest 状态处理下一个按键。Debug、输入规格源码编译、模块边界及静态检查通过，已保留数据仅安装。新增规格源码覆盖恢复路由、Shift 配对、旧回复、敏感字段和真实失焦，尚未运行测试。用户手测原侧栏操作，关闭后直接输入拼音、按 Shift 切换后继续输入，确认无需重新点选源框。

## 原生窗口与 Linux 窗口之间的输入交接

2026-11-18 用户反馈附属翻译关闭后的输入已恢复，但文件管理器打开且获得焦点后，点击回 Linux 仍无法用内置输入法，关闭文件管理器才恢复。用户另报文件管理路径栏无法输入，新建文件名弹窗能输入。只读已有 Shared 日志：12:08:28 与 12:08:31（UTC）Linux 的空间与 Android 焦点均重新取得，后续引擎汇总回到 active=true，received/applied 仍停在 14。该时间段表明输入链可能在引擎之前中断，日志没有证明 PICO 拦截了每个键，也不能代表 Full 同一操作的运行证据。

Shared 的内置输入和英文直通模式以 Android 窗口焦点及已有独立键盘租约为真实座席来源，PICO 空间回调继续驱动显示层级及系统输入法原路径。LinuxImeView 收到的实体键按下和释放在系统输入法之前走原 Activity 分发，消费后不再重复走正常分发。Full 先切换业务窗口焦点再清理原编辑器，后台编辑回调不能接管会话，当前 Linux 窗口可以接回 Stage 物理键盘。公共引擎按 Guest 路由和精确 Host 编辑会话分别接收按键，旧会话的释放不会改变新目标。此处未重现用户输入，也未采集按键内容。

路径栏和文件名弹窗分别使用 Compose BasicTextField 和 HostPcEditText。核对 [Compose Foundation 1.10.4 源码](https://dl.google.com/dl/android/maven2/androidx/compose/foundation/foundation-android/1.10.4/foundation-android-1.10.4-sources.jar) 中 TextFieldDecoratorModifier.startInputSession，关闭 showKeyboardOnFocus 也会推迟连接创建。路径字段改为在本地编辑模式下聚焦即启动连接，公共平台文本拦截器负责拦住系统键盘请求，保留字段原行为。接口依据见 [Android Compose 平台输入拦截](https://developer.android.com/reference/kotlin/androidx/compose/ui/platform/InterceptPlatformTextInput.composable) 与 [PICO 6.1.9 附件 API](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.content/-attachment-panel-builder/index.html)。

Debug 构建、相关规格源码编译、模块边界和静态检查通过，已保留数据仅安装。应用未启动，未执行规格或设备测试。待用户复验同开两个窗口，路径栏输入及前往，再点击回 Linux 连续拼音和 Shift 切换，来回切换时文件管理器保持打开。Shared 与 Full 分别记录真实结果。

## 文件管理器路径栏候选未显示

2026-11-18 用户确认路径栏已能输入，仍看不到候选。读取既有日志，12:25:12 到 12:25:13 UTC，Host 内置编辑会话活跃、已应用按键从 125 增至 129，候选数量为 7，候选帧请求仍为 61。这里只记录已有汇总，日志未标记具体字段。

源码中路径栏把焦点、布局、选区和滚动全部放在 SideEffect 中读取，字段更新不会因此调度负责发布锚点的组合。现在路径栏在组合中读取这些状态，提交后把实际光标矩形交给原 Host 编辑上下文。已有候选面板继续使用当前编辑会话和所属坐标。Compose 组合副作用与坐标转换依据见 [SideEffect](https://developer.android.com/develop/ui/compose/side-effects#sideeffect) 及 [LayoutCoordinates](https://developer.android.com/reference/kotlin/androidx/compose/ui/layout/LayoutCoordinates)。

Debug、窗口规格源码编译、模块边界和静态检查通过，已保留数据仅安装，应用未启动。路径栏的候选出现、跟随横向滚动和鼠标选词待头显复验。

## 内置输入法响应延迟静态交付

2026-12-09 用户反馈首次候选弹出等待久、连续打字候选跟不上。静态读取确认旧侧车launchCommand等待Exit固定1000ms后才连接，按下和释放各走同步Socket/D-Bus，Socket字节读取同时重复FD查询，Full自然尺寸变化可导致渲染目标重建。未执行真机延迟采样，不能量化各项占比。

依据[设计§2.1](../../design/input/UNIFIED-INPUT-METHOD.md#21-输入延迟优化)和[Plan§13](../../plans/input/ime/keyboard.md#13-内置输入法响应延迟优化)，改用长期服务句柄和已就绪Socket提前返回，现运行会话在真实编辑焦点异步准备，保留原合计4秒启动预算；每个实际Socket读取仍核对附属FD，沿用同UID及64KiB边界。桥接脚本随当前APK携带，保持原已发布组件，不重制归档；Fcitx 5.1.23 CurrentIM通知后才重复State查询，未变化候选简短回复，按下、释放、提交及焦点代际保持；Full候选稳定滚动视口且取消进退场动效。现有input_method_flow记录累计队列和引擎响应时间与最大值，不含按键或文字。未新增防御性校验或摘要。

最终静态差异、Python语法、APK桥接脚本包含、Debug assemble、窗口/运行时规格源码编译及模块边界通过（322项任务），候选Compose样式0错误0警告，最终Debug经项目入口保留数据--no-launch安装成功。未启动应用、Guest、执行JVM或设备测试；未验证真实首键/连续候选延迟及GPU可见性。待用户手测Shared/Full与Host/Guest首次编辑、快速拼音、数字/空格/点击选词、切编辑区与中英文切换；Release不在本轮范围。

## 内置输入法候选窗再次出现优化

2026-12-09 用户确认上一版连续候选响应大幅改善，但候选框消失后再次按键仍有明显等待。静态确认同一编辑代际在空组合时原四类Guest/Host浮层调用条件均移除整个候选层，随后重新创建；Full因此释放栅格目标。按[设计§2.1](../../design/input/UNIFIED-INPUT-METHOD.md#21-输入延迟优化)及[Plan§13.1](../../plans/input/ime/keyboard.md#131-同编辑目标候选窗再次出现优化)保留同一编辑代际已显示的候选层与实际测量尺寸；隐藏只放透明占位，不保留候选文字或点击项。Shared在原SDK Window切换不可触摸属性，Full在原面板保留实际渲染资源、隐藏不参与命中和遮挡及占位，重新显示由该次实际GPU提交生效。失焦/切编辑目标/输入法或关窗退役，不修改上一轮引擎通信或配对语义，无新增防御性校验。

最终Debug组装、窗口规格源码编译、模块边界（320项任务）、静态差异及定向样式0错误0警告通过，保留数据--no-launch安装成功。未启动或执行测试，待用户在同一真实编辑框反复输入、空格上屏再立即输入，确认候选出现速度、无遮挡残影及可穿透点击，切目标后旧候选不复活。实际再次出现延迟未测量，Release不在本轮范围。

## 原生输入响应及翻译光标优化

2026-12-10 用户确认Linux应用输入响应快捷，原生应用尤其翻译仍很慢，选中翻译编辑框后无插入光标。静态确认Host每次预编辑调用getExtractedText和setSelection，提交先清组合再提交正文；翻译TextWatcher逐次发布暂态拼音，驱动整个模型及卡片更新，候选订阅在编辑器同级组合。Full真实Stage焦点不同于原生代理Window焦点。未采集逐键真机时间，无法确认各因素耗时占比。

依据[设计§2.1](../../design/input/UNIFIED-INPUT-METHOD.md#21-输入延迟优化)及[Plan§13.2](../../plans/input/ime/keyboard.md#132-原生编辑响应及翻译光标)，Host按引擎回复一次InputConnection批次，commitText直接替换组合、首尾相对光标不读取全文，中间仍走真实组合选择信息；候选独立订阅，翻译预编辑不发布业务暂态，提交和普通编辑同步、实际外部文本替换退役旧组合。Full原生EditText在当前真实Stage会话及实际折叠选区位置绘制插入光标，选择/退役时请求所属现有帧，不重建系统焦点、不设周期；Shared沿真实Native焦点。原Linux路线及输入顺序、敏感字段、长度规则保持，不新增防御性校验。

最终Debug组装、窗口规格源码编译、模块边界（320项任务）、静态差异及翻译定向样式0错误0警告通过，保留数据--no-launch安装成功，未启动应用或执行动态测试。待用户复验原生翻译首键/连续候选、空格选词、多轮输入、点选不同文字位置光标及离焦消失、粘贴/外部替换及翻译提交；实际延迟及头显光标未测，Release不在范围。

## 热原生输入及Shared长按退格修订

2026-12-10 用户确认Linux输入响应很好、原生大幅改善但仍略慢，Shared内置输入法长按退格无持续删除，Full可用。静态确认Shared物理下键与PC下键聚合仅在状态变化时交sink，真实Android重复DOWN被过滤；Full将下键重复交Fcitx。Host原生未消费重复亦被公共forwarded去重。按[Android KeyEvent](https://developer.android.com/reference/android/view/KeyEvent#getRepeatCount())依据真实重复事件、非猜测或自设定时器转交内置输入法，普通Guest首按/释放及既有Wayland重复保持，Host未消费重复按原Android事件投递。

依据[设计§2.1](../../design/input/UNIFIED-INPUT-METHOD.md#21-输入延迟优化)及[Plan§13.3](../../plans/input/ime/keyboard.md#133-热原生路径及shared长按退格)，热Host工作在IO使用原维护权确认RUNNING、不启动会话，随后一次Main核对所属编辑代际；冷路径原准备及复核保持。非当前原生编辑器不收集候选。未新增防御性校验，不修改Linux已获用户确认的普通键路由及GPU实现。

最终静态差异、Debug组装、窗口规格源码编译、模块边界（320项任务）通过，保留数据--no-launch安装成功；未启动或执行运行测试。待用户复验Shared物理键盘长按Backspace删除未上屏拼音和正文、松开停止、原生快速打字及切目标隔离；Full现有体验与Release不外推新增验收。

2026-12-10 用户复验反馈「现在的相关修改非常的不错，效果很好」，认可当前输入法优化的整体体验；此前Linux响应快速、原生大幅改善的反馈保持。未提供分项计时、长按次数或各字段独立结果，不将整体评价扩展为未报告的逐项或Release验收。

---

[前篇：共享空间独立键盘与修饰键（2）](shared-2.md) · [后篇：轨迹、校准与四向导航（1）](gestures.md)
