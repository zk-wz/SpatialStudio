# 系统输入、中文与候选窗（1）

[文字输入、键盘与手势](README.md)

## PICO输入法与Fcitx侧车互斥

2026-11-02，用户报告选择PICO系统输入法后仍偶发Fcitx候选框；本轮现场读回hidden/system/100%，尚无Linux窗口和输入法侧车，未直接复现该偶发现象。修改范围是ChineseInputController与GuestImeSession，不更改PICO系统输入法、窗口模型、单PRoot/Smithay及冻结a1；Android Release不在本轮范围。

代码审查确认：旧控制器可以因全功能键盘标志自行覆盖system选择，模式切换只清空候选及重置上下文，已排队的按键仍会送往Fcitx；设置页发现引擎另走并发IO且不回收侧车。这些是可确认的隔离缺口，不能据此宣称每次偶发弹框都已定位到同一触发条件。运行时现在只消费设置层已经归一化的输入法选择，在执行及应用响应前核对模式、编辑焦点和epoch，切换立即清空候选并配对释放原始键；发现引擎与输入共用串行队列，system/english在完成发现后关闭临时侧车。

关闭由监督器按正式启动记录中的精确argv及稳定LaunchId执行stopLaunch，等待退出确认，再检查旧socket不可连接并删除残留socket；reset和stop不启动新引擎。重新选择builtin后按需启动原冻结组件。首轮诊断发现本地helper源码修改不会进入已冻结a1，原APK携带旧助手，向其发送新增stop操作被拒绝；本轮最终不改助手或旧补丁摘要，使用现有监督器的进程组终止合同。首轮自有诊断进程组已精确清理，该中间版失败不记为通过。

主机验证：窗口模块194项、运行时108项、app130项JVM及Debug构建、模块边界通过；新增回归覆盖切system后迟到响应/排队按键不再提交或生成候选、键盘标志不覆盖system、引擎发现后关闭临时进程及快速切回builtin不被旧关闭请求打断。真机验证仅使用一个自有Mousepad空白窗口；PICO没有持续交付该窗口的编辑焦点，实际候选及输入连接切换尚未证明。修订后的Debug同签保留数据安装成功，随后工作区出现另一组全功能键盘适配改动，设备偏好变为full/builtin且窗口列表为空；原测试窗口已随换装消失，未清用户数据。第二次侧车检查没有建立Guest运行前置条件，未启动侧车，因此不能证明退出成功。为避免同时改动同一设备，已停止设备写入并请求确认另一项验证结束；最终进程组退出、恢复内置输入及原故障头显复验仍待设备空闲后执行，不标已解决。

资料依据：[Fcitx5 5.1.23 D-Bus输入上下文](https://github.com/fcitx/fcitx5/blob/5.1.23/src/frontend/dbusfrontend/dbusfrontend.cpp)确认Reset/FocusOut/DestroyIC仅管理上下文，按键可重新获得焦点；项目现有stopLaunch合同负责关闭侧车进程组。PICO官方中文llms索引本轮联网读取失败，未使用新PICO API，也未将OS6.1资料推定为OS6.2真机事实；工具预检识别CLI/插件0.6.1、知识6.1、SDK no-project，PICO_HOME/SDK工具配置未通过，沿项目已有Linux工具链和scripts/adb-linux.sh执行，未更改工具环境。

## 系统更新后全功能键盘不可用定位

2026-11-02，用户要求区分全功能键盘的私有通信入口被关闭、协议变更与客户端问题。目标固件PICO OS6.2.0、build incremental为20261030112520，Android16/API36；当前选中且启用的系统输入法仍为com.bytedance.pico.inputmethod/.PicoIME，SpatialStudio实际安装为Debug、targetSdk36，项目BOM6.1.9。此轮只读检查产品、提取当前系统APK并运行一个独立普通UID的Debug诊断窗口；没有修改、重建或换装SpatialStudio，没有修改产品键盘偏好、输入法选择或用户数据，没有启动Guest或完整开窗矩阵，Android Release不在范围。

结论：当前故障由客户端旧实现白名单拒绝新版PicoIME直接触发；本次所用PC布局及私有按键通信入口仍对普通应用可用。PicoIME对外版本名未变，内部versionCode、大小与SHA-256均已变化，不能只按版本名判断。定位时产品尚未适配此版本，独立诊断通过不代表产品修复已复验。

| 项目 | 旧版已验证身份 | 当前真机身份 |
|---|---|---|
| PicoIME版本名 | 1.2.8 | 1.2.8 |
| PicoIME versionCode | 1035146364 | 1035919215 |
| PicoIME APK字节数 | 594642673 | 594669807 |
| PicoIME APK SHA-256 | 5ad0bb3781361bf11ec7252185721235e281210ba6d8f9c7c140548c1f800a91 | 7c7801b5f7bc08bd539e4ba0f4c5f3f1da4d587ebbcfa8db0c492bdc2c32cc28 |
| 互联版本 | 20.6.0（2006000000） | 20.6.2（2006002000） |
| 互联APK SHA-256 | 780306a42a07413ccd9999ee5d030d4e2dec8e0afb75cc746ddb1311a97e543e | c8d91b698293ff4649be72f76fe680aff54558171d534b0d68ed68ca353bed25 |

客户端原因：PicoPcKeyboardSupport.isAvailable只接受旧版准确versionCode、APK大小及完整摘要，当前设备在版本号条件即返回false；SettingsRepository.saveLinuxKeyboardMode(FULL)因此报告full_keyboard_unsupported且拒绝保存，SpatialApplication.linuxKeyboardMode对已持久化full同样先核验并在运行时回退hidden。当前API、选中/启用IME及系统应用标记均符合旧合同，无需推测系统权限变化即可确定该拒绝路径。此轮不调用带mode参数的设置诊断接口，不为复现确定性拒绝而改变偏好。

新版静态核对：互联RemoteDisplayPageKt.v0仍为Mac写inputType25、其它平台写26，InteractiveView沿Android输入连接承接；RemoteDisplayPageKt$e.performPrivateCommand仍读取整数keyCode、keyEvent，并以keyEvent=0代表按下。新版PicoIME的com.android.inputmethod.latin.utils.h.e/y仍识别精确25/26及PcKeyboardForMac/PcKeyboardForWin；com.bytedance.pico.utils.n仍通过InputConnection.performPrivateCommand发送keyCodeCommand及keyCode/keyName/keyEvent。上述选择与回调字段和旧证据一致，没有看到该路径删除、改名或改为系统签名专用的证据；不由此推断整个输入法实现完全未变。

动态证据：独立诊断包com.zkwz.keyboarddiagnostic使用普通Activity与原生View、targetSdk36，不声明权限或sharedUserId，EditorInfo精确inputType26并禁用个性化学习；仅一次showSoftInput请求，不注入按键，不读取或保存输入文字、keyName、私有Bundle正文或周边文本。首次采样connected/requested/showAccepted/visible/everVisible/privateCommand/fieldsValid/f1Down/f1Up均为true；Android同时报告mInputShown=true、mImeWindowVis=3。诊断没有生成F1事件，收到的真实IME回调确认F1按下与释放通过原字段返回到普通UID。后续采样visible=false而everVisible与F1两个布尔仍为true；卸载独立诊断包后pm path为空、mInputShown=false、mImeWindowVis=0，系统输入法选择保持。取得一次成功证据后停止，未继续测试其它键位或重复开窗。

产品静态状态（2026-11-03整理核对）：PicoPcKeyboardSupport现只检查当前选中且启用的IME，不再按包名、版本或APK指纹拒绝；前提满足仅允许请求输入。Linux/Host连接严格解析私有回调并在按下及释放均成功投递后标记pcKeyPairVerified，新连接和未配对输入保持未验证。新增Debug规格覆盖旧连接、失败投递及配对状态；本轮整理只做静态检查，未新增构建、安装或运行验证。独立诊断证据不代替最终Debug的原设置选择、Linux/Host入口、完整键位、重建及头显复验，P6-028保持进行中。

官方资料核对：[中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)仍声明OS6.1语料，[TextField](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_textfield.md)仅描述常规keyboardOptions/keyboardActions，不能替代当前OS6.2真机的私有协议证据。PICO工具预检为CLI0.6.1/public、插件0.6.1、知识6.1、SDK识别no-project、Emulator/Editor未安装；项目实际嵌套Gradle声明为BOM6.1.9。预检因工具自身PICO_HOME及SDK未配置未通过，未修复或更改工具环境，未使用全局知识选择器替代项目版本；通过项目已有Linux Android工具链与scripts/adb-linux.sh完成诊断，联网原文经有界HTTPS读取。

只读身份复核命令如下；独立诊断包、临时Java源码、APK、DEX、反汇编、工具预检与在线资料临时副本在记录结论后清理，未提交或push。

```bash
./scripts/adb-linux.sh shell settings get secure default_input_method
./scripts/adb-linux.sh shell dumpsys package com.bytedance.pico.inputmethod | rg 'versionCode=|versionName=|pkgFlags='
./scripts/adb-linux.sh shell stat -c %s /system/priv-app/PicoIME/PicoIME.apk
./scripts/adb-linux.sh shell sha256sum /system/priv-app/PicoIME/PicoIME.apk
```

## PICO互联的系统全功能键盘调研

2026-10-28，目标设备PICO OS6.2.0、Android16/API36、arm64；项目BOM为6.1.9。本轮仅调研及一次独立Debug探针，不修改、构建或换装SpatialStudio，不改变现有键盘偏好，不运行完整矩阵或Android Release。普通UID探针targetSdk36，无系统签名、特权权限或共享UID；共一个测试窗口、一次显示请求，用户随后点击系统键盘图标及按键，取得回调后停止并卸载探针，产品数据未清除。

结论：互联20.6.0（com.picovr.picostreamassistant，versionCode2006000000）的远程桌面全功能键盘由系统PicoIME1.2.8提供，并非互联自行绘制。公开Spatial SDK6.1.9文档及core/platform/foundation/design源码制品未找到PC布局选择接口；当前固件实际使用Android输入连接承载的PICO私有约定，不能将本轮结果扩大为跨固件稳定SDK合同。[官方TextField](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_textfield.md)提供常规keyboardOptions/keyboardActions；[官方键盘追踪](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_环境感知（混合现实）_pico-键盘追踪.md)针对实体键盘和触摸板，不提供此虚拟键盘。官方中文索引声明OS6.1语料；本机无匹配项目选择器和可调用的PICO知识库MCP，本轮结合官方在线文档、准确版本制品和OS6.2真机核验。

从目标设备只读提取APK，PICOConnect SHA-256为780306a42a07413ccd9999ee5d030d4e2dec8e0afb75cc746ddb1311a97e543e，PicoIME为5ad0bb3781361bf11ec7252185721235e281210ba6d8f9c7c140548c1f800a91。用Android apkanalyzer/dexdump定位调用，不保存输入文字、组合文字、周边正文或完整系统日志；本轮临时APK、DEX和反汇编文件在结论落档后清理。

| 环节 | 当前版本代码证据 |
|---|---|
| 显示键盘 | 互联RemoteDisplayPageKt调用z3.d.a，获取InputMethodManager并调用showSoftInput(view,0)，隐藏也调用同一Android管理器 |
| 选择PC布局 | RemoteDisplayPageKt.v0为Mac设置inputType=25（0x19），其它平台设置26（0x1a）；InteractiveView.onCreateInputConnection原样写入EditorInfo |
| 系统选择布局 | PicoIME的com.android.inputmethod.latin.utils.h.e/y识别精确值25/26；KeyboardStyle切为PC_MAC/PC_WIN，标签分别为PcKeyboardForMac/PcKeyboardForWin |
| 返回按键 | PicoIME的PcKeyboardEventHandler经InputConnection.performPrivateCommand发送action=keyCodeCommand，Bundle带keyCode、keyName、keyEvent；keyEvent=0为按下、1为释放 |
| 互联接收 | RemoteDisplayPageKt的BaseInputConnection重写performPrivateCommand，将PC键码及按下/释放状态转成远端InputDeviceEvent |

Android公开的[performPrivateCommand](https://developer.android.com/reference/android/view/inputmethod/InputConnection#performPrivateCommand(java.lang.String,%20android.os.Bundle))提供应用与输入法的私有通信载体，并不定义上述PICO协议或PC键码含义。Windows布局的键码是PC命名空间，例如F1=112；Android的112是Forward Delete、F1是131，不能直接交给当前LinuxKeycodes的Android键码转换。接入需独立映射Windows PC键码到Linux evdev，并维护修饰键、按下/释放配对、失焦和旧连接隔离。

独立Debug探针使用inputType=26，真实Android输入连接建立，showSoftInput返回true。初次采样mInputShown=false，单凭显示请求成功不足以证明键盘已展开；用户随后点击后，探针实际收到keyCodeCommand、keyCode/keyEvent字段，以及至少一组控制键的完整按下/释放。回调只记录字段存在性、控制键布尔分类和down状态，不记录具体输入正文。后置采样时输入法已隐藏，无键盘Surface；没有取得展开时像素或与互联并列的头显画面对照，不把后置隐藏状态写成呼出失败，也不补记像素验证通过。真实回调证明普通APK可进入当前系统PC键盘路径，不是仅设置字段或静态反汇编推断。

调研时的SpatialStudio仅设置标准文本/数字/密码类型，尚未承接PC私有回调；接入不能只把输入类型改为26，还需补PC键码桥接及连接生命周期处理。原调研不扩大P6-004/P6-016的既有完成范围，后续产品实施与证据见下一节。

## 系统全功能键盘接入与静默检查

2026-10-29补充故障：用户报告所有滚轮变为Ctrl＋滚轮缩放，发生范围尚待区分头显Linux、头显其它应用与Windows。当前Debug APK SHA-256为f251fcdd8b889344d13227badda60e38d470db5ed58e892dcc65b9cf119f224a；只读Android输入状态采样的20个设备、全局或近期修饰字段均未报告左右Ctrl按下。该结果不能代表Guest的Smithay键盘状态，也不能代表Windows状态。当前键盘模式为full，尚未取得Guest修饰状态；未注入释放事件、重启应用或修改输入实现。静态检查显示物理按键路径会同步修饰状态，滚轮路径不进行同类同步；这是可能保留既有状态的路径，不能单独证明松开事件丢失。下一步先确认故障范围，再核对左右Ctrl按下/松开后的原滚轮行为；本问题待定位，历史配对释放检查不替代本次原故障验证。

2026-10-28，按用户要求实施P6-028，沿用PICO OS6.2.0、Android16/API36、BOM6.1.9与系统PicoIME1.2.8。设置在“隐藏虚拟键盘入口”下增加“使用全功能键盘”，普通显示和隐藏选择保留；新linux.keyboardMode保存hidden/standard/full，旧布尔偏好无损迁移，未知模式回退隐藏。保存单飞，检查与磁盘操作在Application级IO任务执行；先检查、再写入、写入成功才发布。失败显示“当前功能不支持”，原偏好及持久文件保持。运行窗口消费同一模式流，进入/退出PC协议先完成当前组合、释放PC键并退役旧连接；显示/隐藏标准入口不重复重建组合连接。

静默检查采用已验证实现的保守识别：当前选中且启用的PicoIME、Android API、系统应用标记、准确版本与完整APK SHA-256须匹配上一节真机实现，不打开键盘、不注入按键、不更换输入法。未知实现即使版本号相同也拒绝，不能用包存在性冒充兼容；已验证系统APK的不可变文件身份可缓存，当前选择和启用状态每次重查，首次哈希最多8秒。持久full在新进程重新检查，无法确认时运行窗口先隐藏软键盘入口，保留已存选择和标准物理IME连接，不向未知输入法发送私有类型。

全功能模式使用应用窗口右侧外部圆按钮发起系统键盘显示请求，EditorInfo使用精确26并关闭个性化学习；LinuxInputConnection只接受当前连接的keyCodeCommand和整数keyCode/keyEvent，拒绝未知动作、键码、事件及旧连接。Windows VK单独映射Linux evdev，包括字母、数字、标点、导航、F1～F12、数字区、Ctrl/Shift/Alt/Meta等；按下/释放不经过Android键码解释。Activity按稳定窗口和代次投递当前焦点应用，物理键与PC键分别持有、合并投递；失焦、连接替换、模式切换和关闭释放PC键，重复按下幂等。不记录具体按键、私有Bundle正文或输入文字。

相关JVM194项（app112、spatial-window-host82）、模块边界、Debug构建通过；负向单测覆盖静默检查等待期间不写入、不支持与异常不切换并置弹窗状态、保存失败保留原值、旧布尔迁移、无效新值隐藏。初版Debug的真实Android输入连接29项通过，包括PC合同、Ctrl/F1、无效协议、重复按下、连接替换释放、旧连接隔离、失焦及模式切换；这类未挂载View检查不代替头显键盘和真实Linux输入。

Debug同签覆盖安装未清数据；真实静默核验与full保存成功，首次包含ADB请求的耗时约1.97秒。完整Debug smoke使用--full --quick --loop-count 1，62/62通过、195.8秒，无数据重置。终端端到端用例只保存F1、Ctrl+A、上方向键是否到达的布尔结果；首次验证窗被后续APK覆盖安装打断，未取得输入结果，不能归因为键盘失败。核对当前设备与最新工作区Debug SHA-256一致后，仅补一次独立终端，真实1588×976 Surface像素已查看，最终输入及设置入口头显结果待补。Android Release未构建、安装或验证，原rootfs/home与应用数据保留。

用户随后操作设置与测试终端，确认弹出全功能布局；Guest结果F1、Ctrl+A、上方向键三项均为true，证明实际系统键盘经Host私有协议到当前焦点Linux程序的链路通过。同时用户报告点击窗口即直接展开，没有先点击键盘图标，入口行为不符合需求；本问题独立开放，不能因按键链路通过而标记P6-028完成。设置按钮按用户修正改为“使用全功能键盘”，位于“隐藏虚拟键盘入口”下方；该自动展开问题由下面的常驻外部按钮方案替换原入口，并独立复验。

用户进一步调整为所有Linux应用均可主动打开全功能键盘，不再要求文本编辑焦点。当前实现通过SpatialActivityDelegate承载原SurfaceView和透明编辑器，用公开Augment作为右侧外部附属控件：右侧中心锚点、16dp间距、不获取编辑焦点，48dp圆形键盘按钮与展开后10dp圆点参考系统播放器3.1.0的锁控件尺寸；没有复制系统播放器实现。原Surface、GPU输出、WindowId和PRoot会话不变；实际IME可见回调控制缩点，不能以showSoftInput返回值冒充展开。FULL维持原始按键连接，Guest text-input disable不再关闭该连接，退出全功能模式或Activity销毁仍释放并退役。

依据为[官方Augment接口](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_空间窗口类_augment.md)、[官方附属控件设计](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-design_基础_组件_action-&-menu_augment.md)及锁定6.1.9的foundation/platform官方源码制品。系统PicoIME当前对精确PC输入类型强制完整布局，不能依赖showSoftInput标志获得普通小入口；外部按钮由应用维护，键盘及按键生成仍由系统负责。新Augment动态验证与旧版62/62、旧版用户按键结果分别记录，不能互相替代。

新方案的Debug构建、模块边界及194项JVM通过，实际Android输入连接32项通过，新增无Guest文本焦点、text-input disable保留原始按键连接、端点销毁释放并拒绝旧连接检查。目标设备density2.0：非文本四色窗口Guest text-input未启用时外部按钮仍可见，默认96×96px且系统键盘隐藏；经Augment实际DecorView→Compose→Android View触摸分发打开系统PC键盘后缩为20×20px，WindowInsets.Type.ime()真实可见回调驱动状态，调用公开隐藏接口后恢复96×96px。HIDDEN移除按钮并撤销无文本时的编辑端点，重新选择FULL通过静默检查后重建入口，未自动展开。

独立“Keyboard verification”终端经正常GuestAppLauncher/foot/Python入口运行，真实窗口触摸入口成功；对当前产品InputConnection发送固定F1、Ctrl+A、↑控制序列，Guest三项结果均为true，仅保存布尔标记，随后关闭键盘并观察入口恢复。该用例证明新外部入口与当前焦点Linux收键链路；真实PicoIME产生控制键已由前述用户操作独立证明。没有把固定控制注入写成用户再次手动输入。另一次补测在显示后约1.6秒发生空间/Android失焦，固定按键被拒绝，日志证明失焦发生在拒绝之前；这是焦点隔离的有效行为，没有修改焦点保护以绕过。随后只补缺失的Activity重建用例：WindowId保留、Surface实际换代、新按钮仍96px，真实触摸可展开至20px且关闭恢复；不依赖Guest文本焦点。最终同一Debug的共享窗口/GPU回归62/62通过、188.3秒（--full --quick --loop-count 1），包含真实GPU路径、实际像素、全屏、尺寸、父子、多顶层、popup/subsurface及正常/强制关闭；本轮没有数据重置。

最终设备APK SHA-256与本轮独立Debug制品一致：327d5434db450e12f03df20270534efeafec5488d0ab4438585a6ee357b21c87，当前偏好仍为full且协议可用。正常rootfs/home及已安装应用保留；自有测试窗口、Guest固定控制脚本与布尔结果、提取的系统APK/DEX/反汇编及临时Debug副本已清理。按钮空间位置、圆形观感与用户手动关闭动作的头显体验待确认，自动状态/触摸/像素不能替代这一范围；Android Release不在本轮范围。

复验使用最终Debug的设置→输入→“使用全功能键盘”，在任意Linux应用的非编辑区域查看右侧入口，点击打开后关闭键盘观察恢复；另以真实Android连接检查和窗口回归核对共享行为：

```bash
bash SpatialStudio/gradlew -p SpatialStudio assembleDebug :spatial-window-host:testDebugUnitTest :app:testDebugUnitTest checkModuleBoundaries --console=plain
./scripts/smoke-device-linux.sh --configuration Debug --full --quick --loop-count 1
```

当前限制：PICO私有协议不具备官方跨版本承诺，未知APK默认拒绝；PC模式的密码无学习和空周边文本已覆盖连接合同，完整中文候选/实体键盘组合、所有PC布局键位和长时切窗仍未验。真实不兼容固件的系统交互未执行，负向设置事务由自动测试覆盖，不把测试桩失败路径写成该固件实测。

---

[后篇：系统输入、中文与候选窗（2）](ime-2.md)
