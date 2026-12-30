# 系统输入、中文与候选窗（2）

[文字输入、键盘与手势](README.md)

## 全功能键盘中文候选浮层

2026-10-28，用户要求真实中文候选附属于聚焦应用、跟随真实光标，点击选词不夺取编辑焦点；已确认紧凑版相对位置和内容正确；用户反馈32px下移偏低，要求适当上移并保留光标下方间距。当前采用光标下沿再向下8dp（目标density2时16px），保持水平跟随，不在底边翻至光标上方，允许外延。空间z浮起由SDK固定SpatialPopup层承担，不把二维下移宣称为自定义z距离。目标为OS6.2.0、Android16/API36、BOM6.1.9及Debug，保持单PRoot/Smithay。

当时采用固定官方 Arch Linux ARM Fcitx5 5.1.23-1、fcitx5-chinese-addons 5.1.15-2、libime 1.1.17-1 与 python-gobject 3.58.1-1。精确源、哈希、签名和许可保留在该版组件的 `packages.json` 中；原始 ARM 签名逐项经项目可信 ALARM keyring 验证。当时 APK 只携带实际核心、D-Bus 前端、拼音和标点插件、词库模型和私有 Gio 绑定，在独立组件前缀通过子进程局部环境指定路径，不覆盖 Guest 系统库或修改 pacman 数据库。一个受监管的普通 Guest UID 侧车复用当时的 PRoot，不启动额外桌面或合成器。

输入框架使用Fcitx公开D-Bus输入上下文与ClientSideInputPanel，候选由真实引擎生成；Host串行处理组合、候选及提交。按稳定WindowId和编辑epoch隔离，切窗/换编辑区先释放已转发的原始修饰键并使旧回调失效；正文不输出日志。候选SpatialPopup不抢焦点，锚点与CursorAnchorInfo共享Wayland cursor rectangle→View变换。拼音提示为空时回退客户端preedit，显式行高及按光标像素确定的字号避免Spatial主题把面板撑大，完整候选行可横向滚动。

一手依据为[官方SpatialPopup](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_空间窗口类_spatialpopup.md)、[Fcitx D-Bus输入上下文](https://github.com/fcitx/fcitx5-qt/blob/master/qt5/dbusaddons/interfaces/org.fcitx.Fcitx.InputContext1.xml)、[ClientSideInputPanel](https://github.com/fcitx/fcitx5/blob/master/src/lib/fcitx-utils/capabilityflags.h)、[固定5.1.23控制接口](https://github.com/fcitx/fcitx5/blob/5.1.23/src/modules/dbus/dbusmodule.cpp)与[中英文切换语义](https://github.com/fcitx/fcitx5/blob/5.1.23/src/lib/fcitx/instance.cpp)。在线Spatial语料声明OS6.1，实际编译核对锁定6.1.9制品，显示效果以目标真机为准。

正常应用中心入口的Mousepad已通过实际PICO全功能键盘连接生成7个候选，真实触摸首项后实际Surface出现已提交中文、候选关闭且焦点保持。用户反馈首版848×208px位置/内容/大小错误后，紧凑版521×62px完整候选行经头显确认相对位置和内容正确。上一版拼音提示版测得587×89px，光标左28、上113、下138px，弹层偏移(28,170)px，证明下移间距32px；这些为Android popup几何与View截图，不扩大为最终光学观感结论。

PRoot虚拟化同会话peer UID，Guest root探针被严格UID检查拒绝，最终Host原生LocalSocket与Guest服务均核对真实Android UID后可正常通信。原始Gio缺失通过固定验签私有绑定解决；keyboard静态插件声明、拼音拆字/扩展词典与公开/org/freedesktop/portal/inputmethod入口已补齐。

本轮新增输入法选择：默认系统输入法（PICO）、内置输入法（Fcitx5 拼音）、英文输入法。内置项由已安装Fcitx引擎的稳定ID和实际名称发现，不固定为单个条目；其它框架接入不在当前实现中。选择全功能键盘时禁止系统输入法，原为系统时同事务默认内置；保留用户显式英文选择。失败事务不发布新偏好。候选大小通过缩小/放大/恢复默认调整50%～200%、步长10%，默认100%，即时缩放内置候选文字和面板。

内置输入法由真实引擎处理Ctrl＋空格切换中英文，Host保存返回状态跨焦点恢复，英文选项直接投递原始输入。普通软键盘的ASCII提交也可交给内置引擎；引擎生成的中文直接送Wayland，不再进入过滤器。诊断发现早期配置只剩拼音、缺keyboard-us回退项，因此State报告英文而仍产生拼音候选；现已在新建上下文前确保keyboard-us位于组首并保留选定引擎，修复既有配置而非强制每次Activate。

上一轮Debug构建、模块边界及299项相关JVM检查（app116、window-host93、runtime90）通过；同签覆盖安装未清数据，设备base.apk与本地产物SHA-256一致：ce38de92a87f3e162d961bf9833522311e7048e7da73381413c316e27f15e81a。最终版本在独立Mousepad测试文档验证：真实候选点击提交中文；Ctrl＋空格转英文后固定字母直接上屏、无候选；Activity重建及重新聚焦后继续保持英文，再切回可重新产生7候选；独立英文选项直通，普通键盘commitText经内置引擎生成候选并可选词。候选100%实测587×89px，140%为831×125px，二者下沿间距均为32px，恢复100%后即时回到原尺寸。普通键盘可选系统输入法，切全功能后原子转内置且拒绝系统选项；非法0%拒绝并保留100%。最终32项真实Android InputConnection检查全部通过，保留全功能/内置/100%及真实候选供头显观察。

此前候选共享窗口路径的完整smoke为62/62通过，本轮仅执行受影响输入专项，不将旧矩阵冒充新版全量结果。测试窗口通过正常GuestAppLauncher的Mousepad独立实例打开固定空白测试文档，未修改用户文档；启动短暂空窗会被最终文档窗替换，验证必须等目标文档窗稳定后再操作。其它已安装引擎的实际扩展安装、设置页按钮的头显交互及最新16px间距的遮挡改善尚待验证；Android Release不在本轮范围。

## 中文输入法与候选框

2026-10-05：已在统一 Host 输入桥实施候选显示修复尝试，沿用设备系统
`com.bytedance.pico.inputmethod/.PicoIME` 1.2.8，不按 Linux 应用名适配。用户原始对照为：
Shift 可切中文，提交内容来自 Android 输入法；同一输入法在其它一体机应用中候选可见，
在 SpatialStudio 内不可见。本轮用户按已准备的 Writer 空白页流程切中文、输入 `nihao`，
目视确认候选框已显示；这证明该 Writer 场景恢复，不扩大为候选选择、其它应用或完整输入矩阵通过。
修复同时补齐数个桥接缺口，尚不能唯一归因到某个单一改动。

Debug APK SHA-256 `d3100f5ab317f8094e0cb3a1a76b3e5a3746fcd456a6467bde4b637692c3c767`；
目标 Android 16/API36、PICO OS6.2、arm64。设备安装包 hash 已与本地 APK 核对一致，
同签名覆盖安装及 smoke 均无数据重置，rootfs/overlay READY，既有 home 和应用供给保留。
默认 IME 与 `show_ime_with_hard_keyboard=0` 未变，没有新增 Fcitx/IBus/Rime。
系统预装输入法与 APK 自带 Linux 引擎是不同边界；该设置不能单独解释其它应用正常的对照。

统一修复维护有界当前组合区 Editable、Android UTF-16 选区、batch 与 extracted-text
反馈，Wayland preedit 使用 UTF-8 偏移。finish 保留已输入组合文字；旧连接 close/write/key
及旧 Activity detach 不得操作新连接。重复点击仅请求显示，有效连接不反复 restartInput；
透明编辑器保留正常 View alpha，透明度由像素提供。候选列表和候选 View 仍由系统 IME 管理。

|属性|定义者|传输|消费者|更新/恢复|证据|
|---|---|---|---|---|---|
|编辑区启停/类型|text-input-v3 已提交 enable/content type/generation|Smithay→JNI→Host 主线程，稳定 owning WindowId|LinuxImeTarget/InputConnection|同窗重 enable 也识别为新编辑区；disable/leave/destroy/stop/fatal 清理|Android 16 项连接检查；Writer/Mousepad 实际 enable|
|光标锚点|text-input-v3 cursor rectangle|renderer 同源 root/embedded/popup/subsurface 原点→buffer 矩形及尺寸→JNI|LinuxImeView→CursorAnchorInfo，frame 由 View 全局矩阵计入一次|layout/resize 重发；Host 快照补发 late attach/recreate|5 项几何/UTF-8 JVM测试；Writer connection/cursor-target/cursor-anchor 日志；缩放/重建候选目视待验|

验证：assembleDebug、337 项 JVM、主机 Rust suite、模块边界与窗口契约通过；
Smithay 补丁在锁定 vanilla 文件上应用及重复应用通过。Debug `ime_connection_test`
在真实 Android Editable 上 **16 项通过**，覆盖组合区/UTF-8光标、选区/extracted、
newCursorPosition、batch、finish/单次提交、旧连接关闭/写入/按键隔离、密码禁学习及
大段提交不缓存文档；测试 View 未挂载，不控制用户输入，也不输出正文。

完整 Debug `--full --quick --loop-count 2` 为 **54/56**，157.4 秒；方向全帧 hash 与
popup configure/commit 失败，不能写成完整 G3/G5 全绿。方向探针等待映射稳定后定向
复验 hash/中心像素通过；popup 两次有 configure 和 outside dismiss，但复验未观察到
commit/present。前次同窗日志显示 focused/sighted 均 false、tier=Hidden，正常呈现节流
与失败同时存在；仅此不能断言唯一根因，也不通过强制可见或修改参考 hash 消除失败。
P6-004按管理员决定已完成当前阶段任务，完整设备回归仍归P6-011；下述实际验证与未证明范围保持独立。

已打开 Writer 空白文档和 Mousepad，Writer 真实 Surface 抓图确认空白页/工具栏完整。
Writer 曾在 Android windowFocus=true 时产生 connection/show-request/cursor-anchor；
用户随后确认 Writer 候选可见，尚未逐项验收选择/位置与其它编辑器。闲置 IME 隐藏状态
不代表故障组合态。用户反馈后脱敏快照为 inputShown/inputViewStarted=true、IME vis=3，
实际 Writer 光标矩形宽1、高31～35；candidatesViewStarted 仍 false，与目视候选可见并存，
不能用该标准标志判定系统自定义候选 UI。PixelCopy 只看
Linux Surface，不能证明系统候选 UI 或头显最终合成。用户测试步骤：

1. 在头显中点击 Writer 空白页，用实体键盘按 Shift 切中文，输入 `nihao`，暂不提交，
   确认候选可见、位置合理；选第二个候选，确认只提交一次。
2. 组合输入中点击原编辑区，确认候选/拼音不中断；切 Mousepad 重复，切回 Writer，
   确认没有串窗、重复字符或 Shift/Ctrl 粘连。缩放窗口后再次输入，检查候选跟随。
3. 若仍隐藏，保持组合态回复；再用应用中心现有搜索框作为原生 PICO SearchField 对照。
   它属于同 APK 的 launcher Planar，不是同一个 Linux 容器；不能把它的结果扩大为同模板 EditText 验证。

未知项：Writer 已确认流程以外的候选可见/选择/空间位置、物理与软键盘差异、切窗/resize/recreate/密码框
完整矩阵及实际故障时序。Android/PICO 失焦仍正常释放按键、清 Wayland 焦点并隐藏 IME；
候选 UI 是否导致误失焦未证明，未以持续保留 guest 焦点规避。Host 当前只镜像组合区，
未导入 guest 周边文档；跨已提交文本自动纠正/重组合、代码点删除不假装支持，原有
surrounding-delete 的 Unicode 语义仍需验证。showSoftInput=true 仅表示请求已发送。

复现与清理（仓库根目录、Debug）：

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew assembleDebug testDebugUnitTest checkModuleBoundaries --console=plain)
scripts/install-linux.sh --configuration Debug
scripts/smoke-device-linux.sh --configuration Debug --full --quick --loop-count 2
ime_request_id="ime-check-$(date +%s)"
scripts/adb-linux.sh shell content call --uri content://com.zkwz.spatialstudio.device-debug --method ime_connection_test --extra "request_id:s:$ime_request_id"
sleep 1
scripts/adb-linux.sh shell run-as com.zkwz.spatialstudio cat "cache/device-debug/$ime_request_id.json"
scripts/adb-linux.sh shell run-as com.zkwz.spatialstudio rm -f "cache/device-debug/$ime_request_id.json"
scripts/launch-guest-app-linux.sh lowriter --norestore --nofirststartwizard
scripts/launch-guest-app-linux.sh mousepad
```

证据位于项目忽略目录 `tmp/ime-analysis/` 与本轮 `tmp/spatial-device-debug/`，只导出
连接检查名称/布尔值、几何/焦点/长度；IME/键盘正文不入日志。输入检查 JSON、截图的
设备副本已清理，测试编辑窗口留给用户；结束后正常关闭并选择不保存测试文字。
Release未构建、安装或测试，当前实验使用Debug；中文候选、键鼠、切窗、窗口缩放和头显目视需要独立动态证据。

资料访问2026-10-05：[Android 候选 UI](https://developer.android.com/reference/android/inputmethodservice/InputMethodService)、
[BaseInputConnection Android16](https://github.com/aosp-mirror/platform_frameworks_base/blob/android-16.0.0_r1/core/java/android/view/inputmethod/BaseInputConnection.java)、
[CursorAnchorInfo](https://developer.android.com/reference/android/view/inputmethod/CursorAnchorInfo)、
[InputConnection](https://developer.android.com/reference/android/view/inputmethod/InputConnection#requestCursorUpdates(int))、
[显示请求语义](https://developer.android.com/reference/android/view/inputmethod/InputMethodManager#showSoftInput(android.view.View,%20int))。
PICO 中文官方索引当前声明 OS6.1，TextField 页未提供导出候选列表或嵌入候选 View 接口；
其声明不证明目标 OS6.2 头显的物理键盘候选可见性。

## Linux软键盘入口设置

2026-10-07：设置“常规 → 键盘”提供“显示虚拟键盘入口”和“隐藏虚拟键盘入口”，缺省隐藏。说明为“点击应用窗口时是否显示虚拟键盘图标，使用物理键盘时建议选择隐藏。”已有保存选择保留；缺省和非法类型均回退隐藏。布尔偏好linux.softKeyboardOnClick通过Application级SettingsRepository原子保存，成功后即时发布给各LinuxContainerActivity；已有、新建及重建窗口消费同一偏好，加载前不主动显示。关闭时仍建立编辑焦点、InputConnection和text-input桥，仅停止点击/enable后的showSoftInput与WindowInsets显示请求，并使用SOFT_INPUT_STATE_ALWAYS_HIDDEN；不在每次点击时hide或restartInput，不修改默认IME及全局硬键盘设置。管理页搜索框等Host原生输入区不属于此Linux窗口开关的范围。

资料访问2026-10-07：[PICO官方中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)当前声明6.1语料，项目BOM保持6.0.0，目标设备为Android16/API36、PICO OS6.2、arm64；[TextField页](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_textfield.md)提供keyboardOptions/keyboardActions，没有给出本项目可直接使用的键盘入口图标控制项。[Android焦点时软键盘显示](https://developer.android.com/reference/android/widget/TextView#setShowSoftInputOnFocus(boolean))与[显示请求](https://developer.android.com/reference/android/view/inputmethod/InputMethodManager#showSoftInput(android.view.View,%20int))支持将编辑连接与显示请求分开处理，不能据此直接证明PicoIME自定义图标或候选UI的头显效果。

入口功能验证Debug APK SHA-256为37f35f6f2c51213641dc5e0e46127d6c584ef1dad120c06c85f24d4181a1a9ca，设备安装hash核对一致。同签名覆盖安装DATA_RESET=false，rootfs/overlay20260815 READY，home与应用数据保留；默认IME仍为com.bytedance.pico.inputmethod/.PicoIME，show_ime_with_hard_keyboard仍为0。当前设备已安装本轮Debug并选择隐藏入口；Release未构建/安装/验证。

验证：370项Debug JVM及模块边界通过；新增持久化/非法类型回退/单飞/保存失败保持旧值检查通过。真机真实Android Editable/InputConnection检查19项通过，包括关闭入口后编辑器及组合/选区保留、切换后原连接继续使用、UTF-8光标、单次提交、旧连接隔离与密码禁学习；该测试使用未挂载View，不能证明实际系统候选UI。实际诊断foot窗口取得Android焦点，开关即时将softInputMode从48变为51，两种状态下editorActive/editorFocused/windowFocused均为true；Activity重建后Surface恢复且隐藏偏好、编辑器和焦点保持。重启进程后偏好false也保留，最终基础smoke17.4秒通过。

完整Debug窗口/GPU矩阵为39/46通过、174.3秒；方向hash/像素、自主resize、双toplevel、parent、popup真实提交/像素/外点关闭、subsurface及两轮开闭通过，GPU供给修订/资产与vk/egl映射等7项失败。设备缺少完整GPU供给，不能把本轮写成完整G3/G5通过，也不能据此判定输入法改动导致GPU故障。固定最终APK新增的仅Debug窗口模式快照入口已单独核验，完整矩阵运行于相同产品实现的前一个Debug构建。验证期间另一次设备安装覆盖了APK，已重新安装固定本轮APK并核对hash，未用覆盖后的版本继承本轮结果。

文案和默认策略更新Debug APK SHA-256为a8e67cad6b65bcea223387eef8f19f48fea73f516e86ccc9aa802cb4c0602815，设备安装hash核对一致；370项JVM、模块边界、19项真机输入连接及17.5秒基础smoke通过，无清数据。缺省/非法字段隐藏与已保存true保留由主机检查覆盖；本轮未重跑GPU完整矩阵；用户已测试当前设置并确认有效，采纳简短文案及默认隐藏策略。

用户头显已确认“键盘图标不出现，中文候选框正常”，并在文案及默认策略更新后确认有效、采纳修改，证明当前设置及点击Linux应用与物理键盘中文输入场景达到需求。未证明：手柄/眼手专项、实际候选选择及物理键盘最终提交的单次性、点击组合态/切窗/resize恢复矩阵、没有物理键盘时的体验、头显设置排版和Release。头显验收时选择隐藏入口，点击Writer或终端编辑区，使用实体键盘切中文并输入未提交拼音，确认无键盘图标且候选可见；选择候选并确认只提交一次，重复点击和切窗后再次检查。恢复显示入口后核对能再次从图标唤起软键盘。P6-016按本轮实现、主机/Debug及用户头显确认完成；扩展矩阵和Release保持独立未证明项。

Debug复现（设备选择通过本机配置，临时请求文件用后删除，不导出输入正文）：

```bash
scripts/smoke-device-linux.sh --configuration Debug --quick
keyboard_request_id="keyboard-check-$(date +%s)"
scripts/adb-linux.sh -s "$(python3 scripts/lib/project_config.py get device.serial)" shell content call --uri content://com.zkwz.spatialstudio.device-debug --method keyboard_settings --extra "request_id:s:$keyboard_request_id" --extra show_on_click:s:false
sleep 1
scripts/adb-linux.sh -s "$(python3 scripts/lib/project_config.py get device.serial)" shell run-as com.zkwz.spatialstudio cat "cache/device-debug/$keyboard_request_id.json"
scripts/adb-linux.sh -s "$(python3 scripts/lib/project_config.py get device.serial)" shell run-as com.zkwz.spatialstudio rm -f "cache/device-debug/$keyboard_request_id.json"
```

Android Release未在该范围验证，当前实验使用Debug。

---

[前篇：系统输入、中文与候选窗（1）](ime.md) · [后篇：系统输入、中文与候选窗（3）](ime-3.md)
