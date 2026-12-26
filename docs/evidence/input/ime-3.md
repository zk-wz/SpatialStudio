# 系统输入、中文与候选窗（3）

[文字输入、键盘与手势](README.md)

## 沉浸模式文件编辑与中文候选缺失

2026-11-15，用户报告进入沉浸模式后文件管理器输入没有光标和成功输入，切换任何输入法都看不到候选；要求Full默认使用内置输入法，候选等浮层保持Shared中相对真实光标的位置。此为用户操作事实，尚未由Agent复现，本轮不启动或运行测试。静态定位：Full未挂载ChineseCandidatePopup；Linux一像素编辑端点的View坐标不能代表实际窗口；Host编辑器只有系统/PC协议，没有绑定内置引擎，Activity默认按键路径也未显式投递到附件编辑端点。焦点缺失的唯一现场原因仍未证明。

本轮修复范围为已有输入链路：Full的SYSTEM偏好临时映射BUILTIN，保留英文直通与Shared持久偏好；单引擎按编辑会话路由Host或Guest，旧连接退役；实际正文/弹层的编辑坐标进入同源候选定位，候选不抢焦点且下沿间距8dp。SDK保持BOM6.1.9，无项目.pico-env.json，不使用未对齐知识图；联网读取[中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)及[2D面板挂载](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_内容布局与呈现_将-2d-面板挂载至-3d-实体.md)，当前语料标6.2，仅复用工程已有6.1.9挂载与变换接口，不据资料声称固件输入通过。Debug打包、模块边界及既有窗口模块规格源码编译通过，未运行规格/JVM或设备测试；保留数据`--no-launch`安装成功。未启动应用，不涉及Release或数据清除。

实现使用Stage所属ModelTextInput连接真实Compose/Android编辑器，应用内处理按键与组合，不向系统IME启动输入会话；源附件与编辑代际约束返回结果，关闭/切窗/暂停释放旧连接和修饰键。文件路径改用同一Foundation编辑器的TextFieldState及公开ScrollState，候选锚点从真实文字布局扣除横向滚动，再转到源附件；保留4096长度、空字符/换行拒绝和原剪贴板菜单限制，仅迁移既有输入约束，不新增或放宽检查。Native名称/翻译编辑器以Android Layout、选区、padding和scroll提供光标坐标；Guest按实际buffer到正文geometry换算，不使用1×1View的坐标；两者均走已有面板、层序和命中。公开[BasicTextField接口](https://developer.android.com/reference/kotlin/androidx/compose/foundation/text/BasicTextField.composable)用于核对状态与滚动接口，工程锁定依赖实际编译通过，不升级Compose/SDK。

样式复核：复用`com.pico.spatial.ui.design.Text`及现有PicoTheme，原生ColorScheme与hover路径保持。Shared候选关闭其Popup系统材质后使用原暗色正文；Full只复用Stage附件及同一正文，不创建WindowContainer或Augment。原候选四个颜色提为ChineseCandidateColors命名值：Surface=#F0202228、Preedit=#FF9DC8FF、Selected=#FF3E6092、Label=#FFADB4C2，文字/翻页继续白色；本轮没有新设计配色。定向样式扫描0错误、1条既有collectAsState警告，244项TODO及差异空白检查通过。

待用户手测：手动启动Debug进入Full，路径框和新建/重命名框的光标、实体键盘中英文与选词（数字键及点击）；长路径左右滚动/移动插入点后的候选相对位置；移动、转向和缩放原窗口后的候选跟随；切窗/关闭编辑子窗后旧词不投往新窗口；Guest编辑器候选；退出回Shared保留原输入法偏好及原候选。原故障仍为待验证，不把构建安装当作已解决，唯一现场焦点原因及最终空间光学未证明。

## Shared内置输入法仍出现PICO候选

2026-11-15，用户明确要求先解决Shared，确认问题出现在Linux应用，选择Linux内置输入法后仍显示PICO候选。本轮仅只读提取设备设置的三个输入字段，当前为hidden/builtin/fcitx5:pinyin，证明选择已保存；未启动应用、注入输入或自行复现。此前Full和Host文件管理器修订不作为本轮故障的修复证据，Full暂停推进。

静态定位：LinuxImeView在隐藏入口且选内置时仍声明Android文字编辑器，并建立普通InputConnection；IME_FLAG_FORCE_ASCII仅请求ASCII能力，不承诺禁止系统组合，PICO仍可先消费实体键盘，再把已组合文字提交。LinuxContainerActivity的实体按键已有完整的焦点、修饰键、释放及CompositorHost→ChineseInputController路由，不缺第二条按键转发。依据为Android官方[EditorInfo标志](https://developer.android.com/reference/android/view/inputmethod/EditorInfo#IME_FLAG_FORCE_ASCII)及[View输入连接](https://developer.android.com/reference/android/view/View#onCreateInputConnection(android.view.inputmethod.EditorInfo))；工程BOM6.1.9和既有SpatialPopup不变，不引入新PICO接口。

修订限定为Linux窗口的hidden/builtin组合：不向Android提供文字输入连接，切换/重新取得编辑焦点时隐藏旧系统输入并重新协商连接；保留View真实键盘焦点及Guest文本输入/光标回调，候选沿原内置引擎和光标浮层呈现。全功能键盘继续TYPE=26原始按键协议，system和english保持原行为；不修改偏好归一化、引擎、窗口布局或沉浸模式，不新增防御性校验。Debug打包、模块边界、既有窗口规格源码编译、244项TODO及差异空白检查通过；已保留数据`--no-launch`安装。未启动应用或执行主机/设备测试，原故障保持待验证。手动复验只需在原Shared Linux应用编辑区，保持hidden/builtin输入拼音并选词，确认仅内置候选出现；切system确认PICO恢复，再切builtin确认旧系统组合和候选退出。Full及Host Android编辑器不据此补记通过。

## Shared中文候选浮起距离缩至三分之一

2026-11-15，用户报告Shared候选框离主窗口浮起过高，在主窗口位于高处时遮住文字栏，明确要求缩至原浮起距离的1/3；本轮限定Shared候选窗的空间层距，不调整光标下沿8dp二维间距、候选尺寸或Full。该反馈只证明候选已被用户看到，不代替上一项输入法切换、选词和完整恢复验收。

查阅[固定6.1.9 SpatialPopup API](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/design/com.pico.spatial.ui.design.windows/-spatial-popup.html)及[中文说明](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_空间窗口类_spatialpopup.md)，确认公共组件固定浮起高度；项目BOM6.1.9且无.pico-env.json，未使用未对齐知识图。锁定SDK制品确认Level23调用目标系统getLayerDepthBaseX2，DialogLayout实现AndroidX DialogWindowProvider，SDK每次更新窗口属性都会重写层距。既有真机[提示浮层记录](../tools/screenshot-2.md#截图提示气泡层级越界与画面内文字输入)曾读到系统源窗0、默认popup32，这些是原生层级数值，不作为dp或米解释。

实施使用原SpatialPopup、同一窗口及DialogWindowProvider，在候选所属窗口的属性提交回调中只将SDK默认层距除3并按平台整数精度四舍五入；原生默认32时为11，约为1/3。每次均从系统默认值求目标，不把已缩短的值再次除3；SDK重组或布局更新后仍保持目标。按精确窗口安装/撤销回调，其余属性、定位、动画、背景、焦点及触摸继续由SDK处理；不使用二维位移、缩放正文或另开窗口替代空间层距。此处调用PICO平台层接口，与锁定SDK使用的接口相同，升级SDK/固件时须复核；不声称属于可配置的公开SpatialPopup参数。不新增防御性校验或权限。定向样式扫描0错误、1条既有collectAsState警告，244项TODO及差异空白检查通过。构建遇到并发桌面接口/资源修改和Kotlin增量缓存损坏，按用户要求等待后重试，未改动另一会话源码；最终使用非增量Kotlin编译完成`:app:assembleDebug checkModuleBoundaries`并保留数据`--no-launch`安装。额外规格源码编译曾因旧桌面测试未同步失败，未记为通过；未运行主机/设备测试、未启动应用，最终头显高处窗口遮挡及候选点击仍待用户手测。

## Shared英文选项直通与候选层距改为二分之一

2026-11-15，用户实测候选层距1/3过近，明确改为原始默认层距1/2；同时报告选英文后仍弹PICO输入框并产生中文，要求英文选项直接输入英文。本轮只读设置确认为hidden/english/fcitx5:pinyin，未改写设置、启动应用或复现输入。当前Shared Linux原始按键在英文模式已绕过ChineseInputController，但LinuxImeView仅为hidden/builtin停止Android文字连接，hidden/english仍交PICO先做组合，故设置保存不等于阻断系统中文组合。

修订将hidden/builtin与hidden/english统一为实体按键直通的连接策略：前者仍进Fcitx，后者沿CompositorHost直接交Guest；不建立普通PICO文字InputConnection，切换时退役旧连接并隐藏系统输入。英文保留Shift/Caps、标点与Ctrl等快捷键，不按字符删改已有文本、剪贴板或文件内容，也不改Guest用户自己的应用配置；system和全功能PC协议保持。候选层距直接从原始SDK默认除2（默认32时为16），不是把已缩到1/3的值再减半；光标下沿8dp和Full保持。本轮不新增校验，未扩大到尚待实施的Host Android统一输入桥接。Debug打包及模块边界通过；定向样式0错误、1条既有collectAsState警告，244项TODO及差异空白检查通过。已保留数据`--no-launch`安装，没有启动应用或运行主机/设备测试；英文原故障和新层距仍待用户手测。手动复验在原Shared Linux应用输入字母、Shift/Caps及标点应直接上屏，无PICO/Fcitx中文候选；内置→英文应关闭旧候选，再切回内置恢复Fcitx；候选距离按新的原始1/2观察高处文字栏遮挡及选词点击。

### 修复按钮未释放的权限误判

用户在新Debug点击修复仍失败。2026-11-15北京时间19:10:09、19:10:13留存RPC日志均为repair_lock返回7002；同一Guest输出为database lock is in use or owner unavailable，errno=13 Permission denied。这证明修复中遇到权限问题，不能据该统一提示认定确有锁持有者。只读检查现有宿主进程发现/proc描述符链接可读，而若干无关socket/anon_inode及普通目标的stat失败；没有读取用户正文、执行包事务或删除锁。

上一版package_lock_users对全部同UID进程的每个FD直接fstatat，任意非消失错误就返回7002，是误把无关FD权限扩大为数据库锁占用的实现缺陷。修订为用O_PATH定位锁并取得内核路径，按readlinkat读取FD链接比较，只匹配目标；定位引用从扫描中排除，不改变锁的0000权限。持有者未知时仍报告真实读取错误，文件变更/实际占用保护保留。删除权限失败、占用读取失败、实际占用、锁替换、服务不可达和7006恢复分别交前端显示原因，原通用失败文案不再隐藏这几类情况。

原生规格增加socket、匿名FD、设备同时存在的场景，并沿用本进程/子进程持锁与遗留释放；前端规格覆盖全部错误类别及重试时清理旧原因。仅做规格源码编译，不运行测试。目标设备实际释放、保持活动事务锁及Shared/Full提示待用户复验；本轮没有调用修复RPC、停止应用或清理锁，Release不在范围。

该权限误判修订已完成原生/Debug与规格源码编译、模块边界、资源XML、样式零错误及244项TODO检查，并保留数据仅安装；原生规格只编译对象、未执行。静态核对本项目PRoot的readlink/readlinkat统一出口及proc描述符路径规则，没有改动上游。安装后原锁大小与时间未变，未启动、未调用修复或运行测试。用户原失败保持待复验，不把构建和安装当作锁已释放。

---

[前篇：系统输入、中文与候选窗（2）](ime-2.md) · [后篇：共享空间的光标入口与键盘](caret.md)

## Ctrl+空格后的组合退格

2026-12-27，用户反馈多个应用中，Ctrl+空格切换后退格会留下最后一个带下划线的字母，并误删前面的正文。静态核对 PicoIME 1.2.9 的普通文本分支，组合缩短时调用 setComposingText，清空时改用 InputConnection.sendKeyEvent 发送退格按下和释放。旧连接将按键直接交给窗口，留下本地组合区。

同日，固件 20261221031107，自用版 1.3.0 Debug，在共享输入连接中让 IME 发回的普通退格优先编辑光标前的组合，按字素边界缩短，并由原连接处理对应释放。模块边界检查、编译、保留数据覆盖安装通过。空白 WPS 演示使用系统注入键盘事件经 PicoIME，首次测试正文包含换行，第四次删除对象不明确。同一窗口改用无换行前缀核对，Ctrl+空格后输入三个字母，退格两次后原位文字宽度从 142 缩至 49 像素，第三次编辑层清空。正文区域深色像素在 9249 和 9349 之间随 100 像素高的光标闪烁，第四次降到 8163。已切回原模式。此验证不等同于实体键盘输入。

Mousepad 默认会话提示恢复，未用该会话输入。另用独立临时配置在同一安装包验证原生 Wayland 空白文档。两字符正文宽度 22 像素，Ctrl+空格后输入三个字符，文字区域宽度依次为 56 → 45 → 32 → 22 → 11 像素，第三次退格后与原正文深色像素数和范围一致，第四次才删正文。已切回原模式并关闭临时编辑器。
