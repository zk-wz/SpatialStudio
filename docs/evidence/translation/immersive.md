# 沉浸翻译、焦点与分离

[窗口翻译与输入焦点](README.md)

## Full翻译面板折角缩放与分离标题栏静态交付

2026-11-17用户报告Full打开翻译缺少20°折角、右下角不能缩放、初始高度偏小且不一致、分离后标题栏极小。静态确认Full原ModelPanel没有placement旋转或缩放输入，高度依源窗且物理宽始终固定；分离把源root缩放烘入正文pixelsPerMeter后强制根缩放1，固定米制chrome未继承源尺度。这是源码机制分析，未执行本轮设备因果复验。

按[正式附件设计](../../design/desktop/shell/notifications.md#accessories)及[修订Plan](../../plans/navigation/FULL-TRANSLATION-PANEL-PLAN.md)统一320×600dp首次尺寸、沿左侧20°折角和仅右下角缩放，中线以CenterLeft锚定。缩放期间正文卸载为灰色预览，草稿/结果/滚动/选区保留，UP提交最终尺寸、取消恢复；分离种子保留源root scale并相应还原正文pixelsPerMeter，实际正文位姿连续，标准标题/四角继承同一尺度。现有会话所有权、模态/首帧及尺寸边界保持。

BOM6.1.9；[官方Augment API](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.window/-augment.html)可读，中文llms索引不可达且项目未配置.pico-env.json，未用全局语料替代。Debug、窗口模块规格源码编译及模块边界317任务通过，样式0错误/0警告、244项TODO与本轮差异静态通过，保留数据--no-launch仅安装成功。未运行单测、启动应用、截图或执行设备测试，无本轮固件/运行结果声明；Release不在范围。待用户检查不同源窗初始高度/折角、右下角缩放及中线、取消/关闭重开、草稿与滚动保持，以及分离正文连续性/标准标题大小和独立四角交互，未标故障已解决或Gate通过。

## Full翻译持续显示与普通外角缩放修订

2026-11-17用户复验上一版：翻译在焦点离开时消失；面板内右下缩放严重卡顿、左边框抖动；空白展开也卡一下。用户明确Full附着翻译应持续显示，采用普通窗口外侧右上/右下两角，左边固定、上下对称增减。以上为用户现场事实，上一版静态交付不能当作原故障已解决。

静态根因范围：WindowModelActions原focused提前返回会卸载附件，OPTIONAL_TOOL曝光又随管理成员selected变化；旧缩放逐MOVE更新Compose尺寸及灰色Spacer，运动的面板局部坐标继续参与尺寸计算。空白面板也要创建Android编辑器及GPU栅格，其进入动画原先在实际内容帧之前计时；初始LaunchedEffect调用TranslationSpeech.stop，即使未朗读仍初始化音频对象并调用系统abandonAudioFocusRequest。没有当前Trace/设备复现，不能断言空白卡顿唯一根因或性能改善幅度。

按[正式附件设计§9](../../design/desktop/shell/notifications.md#accessories)及[修订Plan](../../plans/navigation/FULL-TRANSLATION-PANEL-PLAN.md)移除焦点及选中隐藏，保留源窗最小化/收纳/关闭的真实附件生命周期。Full正文内缩放线标、独立pointerInput和灰色Spacer删除，ModelPanelResize直接复用ShellWindowFrame的两个右侧角标/热区/hover/GPU绘制/遮挡及原Stage捕获；ModelHit区分源窗与附件的同方向角标，源窗四角不误接附件捕获。ModelGesturePlane固定按下平面，实际左侧铰链为唯一位置参考，高度中心不移；ModelResizeMotion拖动期只改原灰色预览的GPU几何，正文和编辑器保持挂载，UP一次尺寸提交，等待本目标真实像素帧恢复。分离尺度、320×600dp初始尺寸及20°折角保持。

空白展开使用真实内容首帧后开始进入，首次显示仍真实创建编辑器和GPU资源，不以空帧冒充正文或预建所有源窗会话；音频对象改首次朗读时初始化，只释放实际申请成功的音频焦点。官方[AudioManager焦点合同](https://developer.android.com/reference/android/media/AudioManager#abandonAudioFocusRequest(android.media.AudioFocusRequest))支持申请/释放配对；BOM仍6.1.9，中文llms本轮不可达，未引入新SDK接口或依赖。源码检查、Debug及窗口规格源码编译/模块边界317任务通过，样式0错误/0警告、244项TODO及本轮差异静态通过，最终保留数据--no-launch仅安装成功。未启动、截图、跑单测或设备测试；Release不在范围，故障与性能保持待用户复验。

## Full翻译松手恢复角标与输入焦点修订

2026-11-18用户报告外角缩放松手后长等待、正文恢复后角标消失，并报告点击翻译输入框后物理键仍进入源应用。Agent只读当前现存日志和一次状态快照，没有启动/重启、开关窗口、注入输入或执行测试；当前crash缓冲为空且进程/Full场景仍存活，固件6.3.0，快照中翻译已关闭。此证据不能排除历史崩溃，也不能作为原操作的动态复现。

源码确认角标永久失效由ModelResizeMotion.released在事务结束后仍为true，而ModelPanelResize.canResize无条件要求!released造成，正常恢复和失败恢复都可能锁住下一次缩放。修订只在仍忙的已松手事务阻止再次开始，IDLE/FAILED沿原canBegin恢复；保留源窗就绪/模态等已有条件。WAITING_FRAME此前以framePrepared确认目标，而该属性包含panelVisible，现改为既有contentFrameCommitted与完全相同的精确目标宽高检查；最终model.resize后显式requestFrame，保留8秒失败期限，超时只打印一次目标/实际宽高与内容帧布尔，不以超时冒充通过。此为源码修订，没有Trace证明长等待唯一根因或最终耗时。

输入沿HostTextInput与真实本地InputConnection修订：Full编辑上下文在活动Stage且源焦点匹配时保留编辑租约，不因SDK代理原生Window的焦点交接取消；实际翻译输入框指针点击可重新绑定已丢失的编辑会话，显式打开的焦点请求使用同一租约。切换源、暂停/停止、退役仍沿原释放，不自动把字符发送Guest或记录输入正文。依据[正式附件设计](../../design/desktop/shell/notifications.md#accessories)、[实现映射](../../design/desktop/implementation/README.md)及[修订Plan](../../plans/navigation/FULL-TRANSLATION-PANEL-PLAN.md#松手恢复角标与输入焦点修订)，BOM仍6.1.9，无新增依赖。

Debug及窗口模块规格源码编译/模块边界317任务通过，样式0错误/0警告、244项TODO及本轮差异静态通过，已保留数据--no-launch仅安装成功。未启动或运行单测/设备测试，Release不在范围。待用户原位手测：连续两次缩放松手后的及时恢复与右侧两角继续可用；缩放前/后点击翻译输入，字符只进入翻译；点击回源窗后恢复源应用输入。原故障保持待验证，不将只读检查、编译或安装当作问题已解决。

## Full翻译与同源Linux候选互斥静态修订

2026-11-18用户报告聚焦翻译输入时翻译和主Linux窗口同时出现候选，怀疑Host/Guest独立导致不能互斥。源码确认附属翻译保留源WindowId，Host侧ModelEditorContent按实际HostTextInput.Session呈现候选，Guest侧ModelGuestCandidates却只匹配全局候选的WindowId并读取仍有效的Guest cursor，因此同一份Host候选可被挂到两个位置。ChineseInputController.bindHost已有单路key/preedit/commit接收端切换；没有本轮字符双投递证据，应用自行绘制的旧光标可见不等于同时输入。

按[统一输入设计§3](../../design/input/UNIFIED-INPUT-METHOD.md#3-编辑候选与坐标合同)与[修订Plan](../../plans/navigation/FULL-TRANSLATION-PANEL-PLAN.md#同一源窗口的候选互斥)，ModelImeEndpoint的有效编辑/cursor/keyboardControl及旧图标回调统一排除当前Host会话，Guest真实编辑/光标元数据保留；实际点击回Linux正文沿原Host blur与Guest focus恢复。既有Guest候选0ms退出保持，互斥交接不保留淡出残影，不清数据、不改变Guest光标或新增第二套输入引擎。

Debug及窗口模块规格源码编译/模块边界317任务、244项TODO及本轮差异静态通过；补现有ShellDesktopControllerTest缺失的assertNotEquals导入，未执行单测。已保留数据--no-launch仅安装成功，未启动、开窗或执行运行验证，Release不在范围。用户手测：在Linux编辑框与附属翻译之间往返输入，只在当前编辑框下显示一份候选；选词只上屏一次；切回源正文后候选和键盘图标正常恢复。不能把静态/编译或安装结果当作原故障已解决。

---

[前篇：折角与原生窗口尺寸](geometry.md)
