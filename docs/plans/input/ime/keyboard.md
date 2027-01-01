# 自有键盘与候选响应

[统一输入法](README.md)

### 12. 用户改用自有平面键盘

2026-11-16用户明确停止强求PICO键盘，要求可拖动、可点击、键面及边缘按下增亮的平面模型，并要求逆向指定固件拖拽。此决定取代§11的系统IME基线继续推进路线；新功能规范与实施状态分别在[设计](../../../design/input/SPATIAL-KEYBOARD.md)和[专门Plan](../SPATIAL-KEYBOARD-PLAN.md)。Full入口统一转自有普通/全功能键面，Guest端点改为真实文本状态适配器，原生使用真实Host编辑连接；Shared系统键盘与支持检查保持。既有输入校验保持，Full移除PICO支持依赖属于用户明确替换输入设备范围，不新增其它准入。


### 13. 内置输入法响应延迟优化

2026-12-09 用户要求实施首次候选显示和连续输入优化。依据[设计§2.1](../../../design/input/UNIFIED-INPUT-METHOD.md#21-输入延迟优化)，先迁移侧车启动至现有长期服务句柄，并在运行中真实编辑焦点时异步准备；再减少读取和重复状态往返，保留配对释放及代际，最后收敛Full浮层的实时呈现资源。固定Fcitx 5.1.23的[原生D-Bus前端](https://github.com/fcitx/fcitx5/blob/5.1.23/src/frontend/dbusfrontend/dbusfrontend.cpp)在InputMethodActivated发CurrentIM信号，[控制器](https://github.com/fcitx/fcitx5/blob/5.1.23/src/modules/dbus/dbusmodule.cpp)提供State；不更换或升级引擎。桥接脚本随当前APK供给，原已发布通用补丁及Fcitx词库不重制，不新增摘要或校验。编译相关规格源码、Debug及模块边界后保留数据仅安装；首键、连续输入、选词、切目标和Shared/Full显示交用户手测。

实施完成：服务就绪不再等待Exit，保留原合计4秒预算；焦点准备与按键共享队列/代际，未运行环境仍由实际Host输入触发。Socket缓冲保留原FD、长度及身份检查；Fcitx CurrentIM变化触发State查询，无变化回应复用已验证候选状态；提交及每一按下/释放仍完整处理。Full候选固定滚动视口，无进退场动画，Shared保持紧凑外观。新增累计队列及引擎响应时间，不记录正文；Debug构建、两个模块规格源码编译、模块边界、样式0错误及最终保留数据仅安装通过，未运行测试。见[静态交付](../../../evidence/input/focus.md#内置输入法响应延迟静态交付)。


### 13.1 同编辑目标候选窗再次出现优化

2026-12-09 用户确认连续候选响应明显改善，组合提交后再次按键仍有明显浮层出现延迟。依据[设计§2.1](../../../design/input/UNIFIED-INPUT-METHOD.md#21-输入延迟优化)，保留同一编辑代际首次已呈现的候选浮层，空组合只隐藏且保留真实测量尺寸。Shared沿原SDK Popup切换不可触摸标志；Full沿原Panel/HardwareRenderer保留资源，隐态不参加命中、遮挡及布局占位，结合现有真实提交回调显示本次内容。失焦、切换编辑目标/输入法和关窗释放，不改Fcitx通信、输入路径、字号或候选选择。仅静态检查、Debug构建及保留数据安装，重复出现及隐藏后穿透交用户手测。

实施：四类Shared/Full Guest/Host消费者复用同一候选持有条件，空组合以透明等尺寸占位保持原分配；Shared复用原SDK Popup及Window属性，Full保留原面板和栅格，隐态从实际命中、遮挡、管理占位移除，当前显隐代际真实帧提交后才显示。新增规格覆盖隐藏保留、再次出现及旧帧回调不显示。Debug构建、窗口规格源码编译、模块边界、样式0错误0警告和保留数据仅安装通过，无运行测试。见[交付](../../../evidence/input/focus.md#内置输入法候选窗再次出现优化)。


### 13.2 原生编辑响应及翻译光标

2026-12-09 用户确认Linux输入非常快，原生翻译仍慢且选中后无光标。依据[设计§2.1](../../../design/input/UNIFIED-INPUT-METHOD.md#21-输入延迟优化)与[Android InputConnection](https://developer.android.com/reference/android/view/inputmethod/InputConnection)的组合/提交及相对光标合同，优化Host回复一次事务、末端光标不读全正文，翻译预编辑只在真实字段内变化、提交再同步业务模型；实际外部文本替换退役旧组合，原选区、粘贴及提交保留。Full按实际Stage会话和EditText布局显示插入光标，Shared保持原生光标，不增加定时刷新。Linux路径保持已获用户确认的响应。完成静态检查、Debug构建和保留数据仅安装，原生响应及光标交用户手测。

2026-12-10实施：每份Host引擎结果统一提交事务，commitText替换当前组合，开头/末尾光标使用标准相对位置，中间光标用真实原生组合或原连接选择信息；候选订阅读取从编辑器业务组合拆分，翻译仅提交时同步模型并保留实际外部替换。Full真实Stage编辑租约内的原生EditText绘制实际选择位置光标，变化时请求所属帧，无定时刷新。Linux引擎路由不变。Debug、窗口规格源码编译、模块边界、定向样式0错误及保留数据仅安装通过，未运行测试。见[交付记录](../../../evidence/input/focus.md#原生输入响应及翻译光标优化)。


### 13.3 热原生路径及Shared长按退格

2026-12-10 用户确认Linux响应很好，原生略慢且Shared内置输入法长按退格不连续、Full可用。依据[设计§2.1](../../../design/input/UNIFIED-INPUT-METHOD.md#21-输入延迟优化)，核对[Android KeyEvent](https://developer.android.com/reference/android/view/KeyEvent#getRepeatCount())明确区分首按与重复DOWN；Shared压合物理与PC按键后的重复仅交内置IME，普通Guest配对和Native重复机制保持，原生未消费重复按键仍按Android原事件回输。热Host准备在队列IO先使用原维护使用权确认RUNNING，不启动会话，再到Main完成原身份/代际核对；冷路径不变。非当前Host编辑器不订阅候选。Debug静态交付，长按及原生响应待用户手测。

实施：热Host工作携带来源，在IO以原runtime使用权确认RUNNING后一次Main核对，冷路径仍先核对、准备、复核；非当前原生编辑器不收集候选。Shared物理重复由LinuxSurfaceSink单独交Fcitx，原按下/释放所有权及Wayland重复保持；Host用真实repeatCount透传未消费重复按下。覆盖Guest重复不重复Native Down与Host热准备及原生重复的规格源码已编译，Debug、窗口规格源码及模块边界320任务、保留数据仅安装通过，无运行测试。见[交付](../../../evidence/input/focus.md#热原生输入及shared长按退格修订)。

2026-12-10 用户确认当前相关输入法修改效果很好，要求整理提交；记录本轮体验获得用户整体认可，不补造逐项测量数据或Release验收。

2026-12-12 依据[按键配对与长按](../../../design/input/UNIFIED-INPUT-METHOD.md#linux-按键配对与长按)和[Wayland 键盘协议](https://wayland.freedesktop.org/docs/html/apa.html#protocol-spec-wl_keyboard)，先保留首按的输入法归属，再移除与 Smithay 0.7.0 repeat_info 并行的定时按下。核对跨编辑区松键、单次新建和长按退格，终端英文与拼音另行复验。

本次现场反馈单次 Ctrl+N 打开 251 个新文件。最初事件计数增加 4，其中 2 个未启用输入法，随后编辑器反复重置。日志不含键值，无法逐键还原。已修正直通按下后启用输入法会截走松键的问题。拼音提交按 text-input-v3 的 done 语义由提交替换预编辑，保留有后续组合时的新预编辑。Debug 模块边界、构建、保留数据仅安装通过。整理时复跑 ChineseInputControllerTest，24 项通过。

按[X11 下的 Qt 编辑器](../../../design/input/UNIFIED-INPUT-METHOD.md#x11-下的-qt-编辑器)先确认套件插件与总线，再将焦点和返回事件接入现有编辑端点。按需从 APK 部署前端，共用私有 Python 绑定与原有同 UID、帧长和描述符约束。用 WPS 空白编辑器复验，云文档登录状态与配置提交单独跟踪。

## Qt 编辑器的实体键盘输入反馈

按[X11 下的 Qt 编辑器](../../../design/input/UNIFIED-INPUT-METHOD.md#x11-下的-qt-编辑器)，撤销邮箱类型和预览。在自用版对照空白编辑器与 WPS 演示的预编辑、提交及删除。Qt 删除复用上下文代次与事件队列，单步走 ForwardKey，范围走 DeleteSurroundingText，仅保留码点宽度和位置。按[实机对照](../../../evidence/office/wps.md#演示中的实体键盘英文输入)，Qt 已派发事件但演示正文不显示组合。将 Qt 上下文随启用和重新挂接传给 Shared 编辑端，复用现有 Android 组合区与 Qt 光标几何，验证组合增长、缩短、清除和确认，确保没有额外候选框。

## 系统组合退格

按[系统输入法的组合退格](../../../design/input/UNIFIED-INPUT-METHOD.md#系统输入法的组合退格)，在共享 LinuxInputConnection 区分 IME 返回的普通退格与正文删除。用空白文档先提交一段文字，切换到无候选的组合模式，输入三个字符。检查前三次退格只缩短或清空组合，第四次才删除已提交文字，再检查重新输入。

## 两种空间的初始输入设置

依据[共享空间键盘设置](../../../design/input/SPATIAL-KEYBOARD.md#33-shared设置分类与固定侧边入口)和[沉浸空间输入设置](../../../design/input/UNIFIED-INPUT-METHOD.md#12-full-space输入与自有键盘)，统一新建偏好和缺失字段的默认值。共享空间选用内置键盘和内置拼音，沉浸空间默认显示键盘入口，沿用工作区已有的内置拼音。核对设置页和导航快捷项使用同一入口偏好。静态检查后构建 Debug 并保留数据安装。手动验收时分别核对首次使用时的选中项、改选后重新打开的结果和切换空间时的选择。

---

[上一节：沉浸空间系统输入与焦点](full.md)
