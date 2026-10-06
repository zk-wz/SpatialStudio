# Phase 6：离线终端、窗口集成、输入与媒体验证

> 实现基线：单 APK、离线 rootfs/overlay、单 PRoot/Smithay。真机证据须按软件版本和固件使用。

## 离线与应用供给

foot由APK离线资产提供，额外应用由本地签名目录及独立HTTPS文件服务提供固定版本。
当前服务与应用版本见下方对应供给记录；共享入口规则包随客户端版本锁定。
管理员确认十一个下载入口及内置foot可用，Firefox 157.0-1与QQ 3.2.34-53644完成可用性确认；自动矩阵、GPU/安全/性能
和Android Release按实际范围分别维护。当前版本、安装与图标证据见
[应用中心验收](appcenter-direct-links-validation-20261004.md)。

## 预装 foot 默认启动尺寸

2026-10-05：本轮交付Debug APK SHA-256
`d3100f5ab317f8094e0cb3a1a76b3e5a3746fcd456a6467bde4b637692c3c767`；
同一PICO Swan / Android16 API36 / OS6.2.0 / incremental `20260929123621`，
rootfs `20260815`。已装foot为Arch Linux ARM aarch64 `1.28.0-2`、MIT，
本轮不增加包或依赖，不要求用户下载终端。

`RootfsManager.FOOT_INI_BODY`随APK编译，主配置加入
`initial-window-size-pixels=1280x800`，字体保持14pt。安装provision及会话启动的
`ensureIdentityDefaults`写入受管`/etc/xdg/foot/foot.ini`；既有托管/确切旧出厂配置
可更新，用户自有系统配置和HOME配置保留。只指定初始尺寸，foot仍按字符网格重排，
Wayland/Host承接实际geometry及原min/max，不在compositor中按应用名称强制尺寸。

|属性|定义者|传输|消费者|更新/恢复|证据|
|---|---|---|---|---|---|
|终端初始尺寸|APK内RootfsManager常量|受管foot.ini→foot窗口geometry|统一Wayland/WindowHost/Surface|新安装及新会话刷新；foot保持普通resize|主机旧配置升级/覆盖保留、真机窗口快照及PixelCopy|

主机assembleDebug、所有Gradle单测和模块边界通过；rootfs-manager的Debug/Release
JVM各37项通过，覆盖新安装、旧托管/出厂配置更新、重复准备及HOME覆盖保留。
覆盖安装无换签、无数据重置；已核对设备APK与交付副本hash一致。Debug基础smoke
16.3秒通过，rootfs/overlay READY、AppStream、arm64/targetSdk及未运行pacman升级通过。

显式Debug `LAUNCH_TERMINAL`调用统一产品launcher：实际Surface为1270×778，
与请求1280×800的差异来自foot字符网格取整；PixelCopy与窗口快照尺寸一致。
截图中标题栏、四边、圆角及终端文本完整清晰，无拉伸、裁切或黑帧。受管配置已含
新尺寸，主共享存储授权仍allow。仅关闭本轮新建的空终端，截图设备副本已清理。

同一APK的并行完整smoke报告157.4秒，54项通过、方向hash及popup configure/commit
两项失败；不能把基础/终端尺寸成功提升为完整G3/G5全绿。失败范围继续归P6-011，
本轮不修改renderer或参考hash消除失败。

构建/安装/基础smoke及终端复验：

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew assembleDebug test testDebugUnitTest checkModuleBoundaries --console=plain)
scripts/install-linux.sh --configuration Debug
scripts/smoke-device-linux.sh --configuration Debug
scripts/adb-linux.sh shell am startservice -n com.zkwz.spatialstudio/.supervisor.RuntimeProbeService -a com.zkwz.spatialstudio.action.service.LAUNCH_TERMINAL
python3 .agents/skills/spatial-device-debug/scripts/device_debug.py windows
# 基于刚列出的目标windowId执行capture；不要使用历史ID。
```

参数依据为[foot官方配置](https://codeberg.org/dnkl/foot/raw/branch/master/doc/foot.ini.5.scd)，
2026-10-05经Linux HTTPS核对；像素请求受output scaling和字符网格约束。
未证明：头显物理大小/舒适度、所有用户字体/缩放组合、实际手动resize体验及当前Release。
Release由用户按本文末尾正式keystore命令构建/换签安装，在程序中打开预装终端目视复核；
静态Release smoke不会验证实际窗口尺寸、文字清晰度或授权/文件操作。

## 窗口与输入

Linux 容器严格承载 xdg window geometry，透明 CSD 不进入内容边缘。
自主 geometry 变化通过 Rust/JNI/Host 更新尺寸；自然尺寸、自由 resize、固定对话框
约束和媒体比例分别处理。明确 parent transient 在父 Surface 合成，临时扩展 root 后
恢复；popup 渲染、hit-test 和外点关闭使用一致坐标。

低于 PICO 下限的固定窗口保持 geometry 居中与输入逆变换；内容四角小圆角 alpha 裁切
独立于 Android 透明 frame。所有非 launcher 路径须实际消费中央契约。
实际图片、Calc 对话框、Impress 菜单和 GIMP resize 有 PixelCopy/操作验证。
实体拖动、完整目视、佩戴长稳与当前候选版本复验仍开放。

IME/text-input、双向文本剪贴板与 Pulse → FIFO → Android AudioTrack 已实现。
Chromium/mpv 通用音频自动链通过，头显实听未验收；中文/密码框 IME 全矩阵待验。
Back 由能力注册表/desktop 显式声明；Swan 重复投递按同一输入去重，不穿透其它窗口。
Thunar Alt+Left、Chromium BrowserBack 与默认 GIMP 窗口回退有真机验证，实体鼠标侧键及
最新 Release 尚未验收。键盘/剪贴板正文不入日志。

## 容器关闭与未保存文档

2026-10-05，PICO Swan / Android16 API36 / OS6.2.0，固件构建20260929123621，
冻结Spatial BOM 6.0.0。供给`note-apps-catalog-20261004`：Mousepad 0.7.0-1、
LibreOffice fresh 26.8.0-2。通用关闭方案已接入Debug，P6-003按管理员决定完成当前阶段任务；本节实际交互证据与Release未证明项分别保留。

### 当前关闭契约

- 正常关闭及默认Back只发`xdg_toplevel.close`，保留父模型、Surface、输入与client；
  保存、文件选择或取消交互没有强退倒计时。正常退出由guest销毁窗口后收敛资源。
- PICO系统叉号在本固件绕过finish/Back，不能由onDestroy否决原容器销毁。Host先detach
  旧Surface并保留同一Linux窗口，发正常close；700ms后若guest仍在，新建一次容器。
  稳定WindowId、进程、父子关系和中央透明frame/小圆角保留，generation隔离旧端点回调。
  普通客户端已退出时取消重建，不因每次正常关闭闪回窗口。
- 新端点等待Surface没有退出期限。休眠/后台期间显示未就绪不能授权丢弃未保存文档。
  SDK创建失败或尚未就绪的端点再次销毁只记录失败、保留文档，不自动循环；运行列表
  “显示窗口”允许显式重试。恢复不承诺原容器或空间位置保持。
- 运行列表独立“强制退出”要求确认整个实例、其它窗口及未保存内容的影响；不发正常
  close。native从已校验同UID的Wayland socket取得`SO_PEERPIDFD`，TERM并断开client，
  两秒后仍活才KILL，以pidfd poll确认真实退出；待退出身份独立于模型和关闭票。
  无pidfd时只可回退supervisor已登记launchId，不按应用名或数值PID猜进程。
- 全部Linux应用共用此流程；正常关闭一份Office文档不能终止同实例其它文档。

### Debug真机证据

同签名覆盖安装保留app数据、rootfs/home。只编辑本轮临时文档，用户已有文档不用于
自动强退实验；Thunar/imv等其它窗口保留至覆盖安装重启会话。Release未安装。

|场景|已验证范围|未证明范围|
|---|---|---|
|Mousepad容器丢失后重新承载|两次同WindowId、同peer恢复，旧容器销毁至新Surface约767/802ms；实际PixelCopy显示保存提示|最终空间位置与连续高频关闭|
|Mousepad保存交互|实际点击取消可回编辑器；再次关闭可重现提示；Save进入真实GTK文件选择，等待超50秒仍在；取消选择可回编辑器；Don't Save正常退出|文件落盘复验待完成|
|Writer容器丢失|同WindowId、同peer恢复约761ms，正文及Save Document提示实际出图，Debug点击Cancel返回|ODT保存、共享文档与首次重启复验待完成|
|用户实际PICO系统叉号|用户确认Writer和Mousepad均先消失约一秒、随后重新出现保存提示|回复未明确确认实体鼠标保存/取消按钮，不能将出图写为完整交互验收|
|受信任进程身份|真机Linux6.12内核日志`client_process_identity.pidfd=true`；主机真实Unix socket子进程身份、SIGKILL与退出测试通过|其它设备不在本次验证范围|
|暂时没有Surface|主机generation/显式重试/终态竞态单测通过；没有Surface的等待不会在产品中转为强退|最新APK未补测休眠→唤醒交互|

JVM两构建类型单测、模块边界及窗口契约检查通过，非Android依赖Rust workspace测试
通过。按用户要求暂停设备补测、不扩展异常场景；最新Debug完整smoke及文件保存尚未
完成。基础smoke已通过rootfs/overlay、
API36/arm64与Debug入口。测试程序临时文件/隔离Office profile在验证结束后清理，
私有日志和PixelCopy仅留项目tmp，不提交正文或机器身份。

### 复验入口与边界

```bash
scripts/build-linux.sh --skip-bootstrap
scripts/install-linux.sh --configuration Debug
scripts/smoke-device-linux.sh --configuration Debug --full --quick --loop-count 2
python3 .agents/skills/spatial-device-debug/scripts/device_debug.py windows
python3 .agents/skills/spatial-device-debug/scripts/device_debug.py capture --window-id <本轮临时文档窗口ID>
```

正常交互从运行列表“请求关闭”或应用内关闭进入；系统X需在头显实际点击。仅用临时
文档验证保存/不保存/取消、两级文件选择与等待、共享实例的一窗正常退出、明确强退及
同会话首次重启。静态smoke不覆盖这些交互，也不证明空间位置或最终实体鼠标体验。
Release由用户用正式keystore执行，命令与换签数据清除见[复验与Release](#复验与-release)。
P6-003按管理员决定已完成当前阶段任务；逐款应用审核独立维护，本节不证明完整Office发布验收。

资料于2026-10-05通过Linux HTTPS核对：PICO中文llms索引声明OS6.1语料；
[容器生命周期](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_管理-windowcontainer-的生命周期和状态.md)、
[打开/关闭容器](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_打开或关闭-windowcontainer.md)
及本地6.0.0 AAR没有确认可取消系统关闭的前置接口；真机OS6.2实际叉号走销毁通知。
[Android onDestroy](https://developer.android.com/reference/android/app/Activity#onDestroy())是清理通知；
[xdg-shell](https://raw.githubusercontent.com/wayland-mirror/wayland-protocols/main/stable/xdg-shell/xdg-shell.xml)
允许close后询问保存或忽略，没有独立保存/取消回执。
[Linux6.6 socket UAPI](https://raw.githubusercontent.com/torvalds/linux/v6.6/include/uapi/asm-generic/socket.h)
定义SO_PEERPIDFD，目标内核实际支持与权限以真机日志/信号和退出证据判断。

## 整体界面缩放与首窗尺寸上限

2026-10-06：设置“常规 → 文字大小”提供大150%/中125%/小100%，统一放大
文字、图标、按钮、侧栏和自然窗口。普通root首次呈现以应用管理中心默认主窗口
880×600dp外沿为参考上限；Host读取LAUNCHER定义、运行时Spatial density及中央
child frame，计算内容预算经启动JSON传递到Wayland，再由UiScale转为逻辑configure。
当前density2、每侧12dp frame，外沿参考1760×1200px、内容预算1712×1152px。
之后可以手动扩大；client min/max和固定窗口要求优先，不用限幅裁切固定对话框。
基准是声明的默认尺寸，不跟随用户手动改大的主窗口。文档格式、系统IME和PICO外框
独立；无倍率修订字段的旧MEDIUM150%迁为LARGE150%，旧EXTRA_LARGE也读取为大，
新设置写入linux.uiScaleRevision=2，偏好保留未知字段。退出应用进程重开后消费设置。

当前Debug APK SHA-256
`449d9d2799e7557e69da2d64bd221e62980938a4a53dac27b4ba797eb02130f0`。
`assembleDebug testDebugUnitTest checkModuleBoundaries`通过：351项JVM无失败/错误/跳过；
window-model 61项、StopBarrier 7项通过；窗口共同frame契约静态检查通过。APK包含并行
会话的关闭/恢复实现，本轮验证不作为那些功能的独立验收。基础Debug smoke全部8项、18.2秒通过，
rootfs/overlay READY，同签名覆盖安装，未清app/rootfs/home。完整矩阵本轮未重跑，
上次EGL映射/进程退出失败保持开放。
Android16/API36、PICO OS6.2.0、arm64-only、rootfs20260815、GPU_PROVISION_REV8；
GTK3 `1:3.24.52-1`、LibreOffice `26.8.0-2`、foot `1.28.0-2`、Chromium `153.0.8010.36-1`。

当前固件的预装应用对照只检查安装清单及实际Window尺寸，未检查私人浏览内容或改系统设置：

|应用|版本|声明的默认尺寸|有效Android窗口frame(px)|
|---|---|---|---|
|系统浏览器|5.0.0|1440×896dp|主面板2880×1792，另有2880×148顶栏|
|文件管理器|1.0.0|960×600dp|1920×1200|
|系统设置|6.0.0|旧size/minsize/maxsize 1800×1200|两个面板1320×1200与480×1200|
|SpatialStudio应用管理中心|当前Debug|880×600dp|1760×1200|

系统应用没有统一的默认尺寸。产品按用户指定的本项目主窗口参考，预装浏览器不再作为
预算定义。dp是官方尺寸声明机制；官方索引声明OS6.1，冻结BOM6.0.0。面板设计dp由
系统映射为距离无关的角度单位dmm，Automatic当前等同Dynamic，推远时增大实际尺寸以
维持近似固定FOV；Fixed才固定世界物理大小。项目launcher和Linux容器均未覆写
Automatic，本轮未引入SDK接口或改变空间摆放。实际推拉角视场、清晰度及舒适度仍需
头显在相同距离/朝向比较，Surface像素不能证明最终空间合成。资料见
[PICO面板单位](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-design_基础_单位.md)。

主窗口预算的foot证据来自前序Debug
`82d53f7abe45379a0a82b4f03106985c70d034efff9696fd040cd8958eb91d5b`的200%倍率，
公共launcher首窗Surface1712×1048，
实际容器1760×1096，宽度符合主窗口外沿预算、保留自然长宽比例；PixelCopy确认标题、
终端文字及四角正常。随后经同一Host resize入口扩大至2200×1400，Surface实际跟随，
没有重新套用首窗上限。测试只操作本轮空白终端，不输入私人内容。

|属性|定义者|传输|每个消费者|恢复/清理|实际证据|
|---|---|---|---|---|---|
|界面倍率|GuestFontSize及持久偏好|公共launcher环境快照→同UID Wayland peer，有界读取单字段|UiScale；Host请求尺寸/min/max；renderer树及popup/subsurface；pointer/finger轴逆变换；IME锚点正变换|root parent共用倍率，Surface重建保留，真正关闭清理|前序GTK/Thunar/Chromium像素及点击；当前foot125%|
|高清buffer密度|当前会话最高需求向上取整1或2|wl_output整数scale与物理mode同步|GTK/Chromium原生buffer及Smithay采样|会话内只升不降，逻辑桌面1920×1080，分窗呈现比例独立|前序GTK bufferScale2；当前1.25尺寸正确；前序1.5和小档尺寸正确|
|首窗上限|Host launcher默认dp、实际density和中央frame|启动JSON initialWindowMaxWidth/Height→第一次OpenContainerRequested→逻辑configure及物理Host请求|UiScale按自然比例限幅；应用布局；中央frame/圆角、Host实际Surface|预算不设永久max、不用于嵌入child；Surface恢复使用已存尺寸；后续resize不重套首窗策略|前序200% foot内容1712×1048/外沿1760×1096→resize2200×1400；frame开/关及density变更的主机预算测试|

以下三档及应用对照像素来自2026-10-05先行Debug
`f5dadd5f5d8cd3af25598ceb1e9964341117ddcda3e456fb978d768f07b9297b`，当时首窗内容
预算1805×1026；只能证明倍率链，不能作为当前首窗尺寸。通用缩放机制保留，当前档位改为100/125/150%，预算如上。
Writer1742×1026空白profile画面来自Debug
`6ed80f2d2be130659c54cf73991e1944fc2ba0d60ce72d4c5d5c9e3f0a8114cf`；
菜单来自Debug `21c100f1182cdba9d4ab6b44ba1f775c80a7f9b1517fecb883754918ea99aa46`：
popup按实际root可见区域及多级parent坐标由Smithay执行flip→slide→resize，实测configure
逻辑320×513、位置0×0并出现GTK滚动控件；尾项滚动操作仍需头显复验。

实际PixelCopy逐个定位当前进程持有的精确windowId，检查画面后才注入控件点击。
受控GTK3布局中的侧栏逻辑宽度均为200，三档实际像素如下；未修改应用字体或CSS字号：

|档位|Surface(px)|侧栏宽度(px)|
|---|---|---|
|小100%|900×657|200|
|前序中150%（当前大档倍率）|1350×986|300|
|前序大200%（当前无此档）|1404×1026|400|

小档在同会话输出密度2下仍保留原布局比例。大档初始configure触发自然内容重排，四角和
控件未出现非等比拉伸。Thunar独立配置中侧栏小档约170px、大档约340px，设备标签完整，
标题、菜单、按钮及图标同步放大。按大档截图点击“File System”后，路径变为`/`并正确选中。
经同一Host resize入口放大至2200×1300后，图标重新排列，侧栏仍340px，无初始上限钳制。
这些PixelCopy证明Surface像素与一次输入命中，不能替代头显最终合成和物理拖动体验。

Chromium使用独立临时profile和本地测试页，不添加force-device-scale-factor。大档实际
Surface1000×1026，标签/地址栏和页面按钮同步放大；160×40 CSS像素按钮呈现320×80，
点击后文字由“Input test”变为“Clicked”。已有GPU初始化失败/L0限制仍存在，不能据缩放
截图提高浏览器的产品审核级别。Writer独立空白profile启动尺寸1742×1026，实际截图确认标题/菜单/工具栏/状态文字和图标同倍率；文档仍12pt、100%缩放，格式未被设置改写。

### 保存确认后立即重启

文字大小页面单独提供“重启应用”。弹窗提示保存文档并结束后台任务，确认按钮为
“确认重启”；取消不会执行任何退出。设置保存锁同步取得，重启等待写入完成，
写入失败不退出；重启期间禁用设置/启动，包维护事务或rootfs/provision受保护写入忙时拒绝。
确认令牌一次性消费，旧令牌、重复确认不会触发额外重启，不持久化或自动重试。

使用现有RuntimeSupervisor独占停止入口，确认已保存时传递discardWindows=true，允许
尚有窗口角色的会话进入StopBarrier；普通停止仍要求空角色，不改变应用正常关闭的保存等待。
必须观察PRoot真实退出并完成compositor清理，再关闭全部Linux/终端及Host媒体容器。
最后使用Android makeRestartActivityTask重新创建默认launcher，等待新的Activity绑定成功。
Android Application进程可保留，Linux会话和主界面重新创建；不自动重开旧应用，不清rootfs/home。

当前APK真机通过Debug-only provider触发同一生产工作流：

- 中125%已保存；空白foot、独立sleep后台任务和可接受的MP4媒体窗口同时存在。
- 取消后foot和sleep仍存活，旧确认令牌不能启动；再次请求确认及重复确认仅执行一次重启。
- 结果FINISHED/RESTARTED；两个旧guest PID消失，nativeObservation=EMPTY，Linux注册窗口0，
  dumpsys仅保留新launcher实例，旧Linux与媒体Activity均退出；INFO app_restart仅一组started/ok。
- 重启后仍为MEDIUM125%，重新启动foot得到新peer，Surface有效1588×973，实际PixelCopy确认
  标题、正文及四角正常（1588×973截图SHA-256
  `0a9e7ed0b9a014fc0320b51612d2d2c6e638757a7576ce0ac6ddfa93cdaa7beb`）。
  旧应用未自动恢复；此后正常关闭本轮空白终端。

此验证覆盖真正的生产停止/容器关闭/launcher重建链，未通过头显实点弹窗，不能证明弹窗
位置、清晰度和按钮物理命中。失败/忙、保存等待及重复请求有JVM测试；未人为中断rootfs
安装来做破坏性真机实验。资料为[Android重建任务入口](https://developer.android.com/reference/android/content/Intent#makeRestartActivityTask(android.content.ComponentName))及
[PICO打开/关闭容器](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_打开或关闭-windowcontainer.md)；
官方索引OS6.1、项目冻结BOM6.0.0与真机OS6.2的验证范围分别记录，不引入SDK升级。

上述2026-10-05版本完整矩阵在Vulkan L1/中心像素/Mesa26.2.2/正常关闭通过后，EGL窗口虽然创建但未取得
有效Surface，最终Android进程退出、后续service被背景限制拒绝；原版重复同类失败。
系统exit-info记录UNKNOWN/status0、缓存态，无唯一崩溃/外部操作根因，不能归因字体、
不能宣称本轮完整G3/G5通过。明确diagnostic=true后native记录managed=false/scale1、
首窗1920×1080，仍出现该失败，普通首窗政策不是完整解释。当前版本完整矩阵尚未
跑通；P6-011保留开放，与另一会话关闭/恢复验证分别核实。
缩放后popup/parent、重建、连续输入、IME锚点与物理拖放
完整矩阵仍须单列，既有scale1底座通过不能替代三档的所有工具包。P6-013保持进行中，
设置页及舒适度仍待用户头显操作；Release未构建、安装或运行。

前序guest临时源码/ELF及独立profile已从`/tmp/ui-scale-validation`和
`/tmp/font-three-browser`删除。本轮空白foot及自建MP4媒体窗口均已关闭，
自建媒体测试目录和临时调用/测试可执行文件已清理；未改用户文档或浏览器配置。系统应用对照只启动原有Activity、读取
尺寸；本地APK副本已删除。当前APK、重启/进程/Activity证据在`tmp/ui-restart/`，系统对照在
`tmp/system-window-reference/`，像素证据在
`tmp/ui-layout-scale/`及`tmp/spatial-device-debug/`，不提交私有图片/log。没有清app数据。

复验（仓库根，先保存文档）：

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew assembleDebug testDebugUnitTest checkModuleBoundaries --console=plain)
scripts/install-linux.sh --configuration Debug
scripts/smoke-device-linux.sh --configuration Debug --full --quick --loop-count 2
```

在设置选大150%/中125%/小100%后，点击旁边“重启应用”：先取消确认核对窗口保留，
再保存全部工作并点“已全部保存，重启”，检查全部旧窗口退出、应用中心重开和设置保留。
随后重新开Thunar、Writer、Chromium和终端：检查侧栏/图标/菜单
同步变化、首次窗口不超过参考范围（client固定/最小尺寸除外），再手动扩大并检查点击。
Release正式签名构建/安装/smoke命令、换签清数据及静态断言范围见
[复验与Release](#复验与-release)；脚本不覆盖头显大小、清晰度、物理点击/拖动和IME观感。

资料核对（2026-10-05）：[GTK3.24.52 Wayland窗口](https://github.com/GNOME/gtk/blob/3.24.52/gdk/wayland/gdkwindow-wayland.c)
确认整数buffer scale与逻辑坐标分离；Chromium来源及机制见
[界面设计](application-management-and-terminal.md#整体界面大小与首窗尺寸)。
[PICO官方窗口声明](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_声明-windowcontainer.md)
区分初始尺寸与永久resize边界；索引声明OS6.1、冻结BOM6.0.0，设备实际OS6.2，接口语义
不能冒称当前固件全范围验证。本轮未引入新SDK API。popup约束同时核对固定Smithay源码
`PositionerState::get_unconstrained_geometry`和`get_popup_toplevel_coords`；
[上游xdg-shell规范](https://gitlab.freedesktop.org/wayland/wayland-protocols/-/blob/main/stable/xdg-shell/xdg-shell.xml)
网页访问受防护拒绝，当前实现以项目锁定的上游代码/API和真机菜单验证为依据。

## 文件剪贴板触发的 ANR

2026-10-06：用户报告打开任意Linux窗口即无法点击，随后SpatialStudio无响应；确认此前
在设备上复制过文件。实际安装APK为上一轮Debug SHA-256
`449d9d2799e7557e69da2d64bd221e62980938a4a53dac27b4ba797eb02130f0`，两次系统
ANR分别发生于设备时间00:44:41与00:45:19，LaunchActivity及LinuxContainerActivity均
输入派发超时。DropBox保存的两份应用主线程栈均为
`onWindowFocusChanged → offerAndroidClipboard → ClipData.Item.coerceToText → StringBuilder.append → AllocateInternalWithGc`，
出现134250504/268501000字节分配失败、256MiB堆上限及数秒阻塞GC；不是只依据窗口看似
无响应推断。native compositor线程当时在epoll等待，没有出现在主线程阻塞链。

直接触发路径为Android→Linux剪贴板同步在UI焦点回调中转换文件URI。
[Android官方ClipData.Item](https://developer.android.com/reference/android/content/ClipData.Item#coerceToText(android.content.Context))
说明coerceToText会尝试打开URI提供者的文本流并读入String，不是仅返回已经携带的文字。
该调用自提交`204ef94`（2026-08-21）存在；本轮字体/重启提交没有引入此调用，前一轮
交付版本仍包含此缺陷。没有读取或记录用户剪贴板/文件正文、具体URI或私有文件大小；
具体文件的提供者转换实现未单独分析。两次ANR直接栈证据不能排除其它独立稳定性问题。

修复统一ClipboardBridge：只接受首项inline text，跳过Linux origin、空值、URI-only与
Intent-only，不调用coerceToText、不解引用文件、不把URI路径当文字。最多64KiB UTF-8，
先检查CharSequence长度再toString，随后检查有界UTF-8字节数，超限整体拒绝；系统
剪贴板不清空、不替换。文件传输继续使用既有文件授权/标准拖放，与文字剪贴板分别处理。

修复APK SHA-256 `42a450cb6a690ef94950bb6a269a4471356d4c91d3644692b2c8d27330f0b26d`，
`assembleDebug testDebugUnitTest checkModuleBoundaries`通过，354项JVM无失败/错误/跳过，
共同窗口frame检查通过。同签名覆盖安装，未清app/rootfs/home；已核对设备实际包hash。
Debug-only clipboard_contract通过6项真实ClipData测试：普通中文、URI-only、声明text/plain
但只有URI、Intent-only、Linux origin和超限文字。方法不修改系统剪贴板，只输出类型/数量/
inline长度/是否接受；主机另外验证超限CharSequence未发生正文访问/复制，以及中文/emoji
UTF-8边界。实际终端Surface1588×973与Mousepad空白页783×641有效，逐一查看PixelCopy，
确认标题/正文/四角正常；新终端与Mousepad窗口保留供用户原文件复制后实体操作复验。
基础Debug smoke 8项、17.8秒通过；完整smoke尝试在已绑定socket、RUNNING与GPU资产
校验后，首个Vulkan探针启动被系统以background UID拒绝，27.3秒退出。系统记录相应
Android进程UNKNOWN/status0、importance400，无ANR trace，完整矩阵保持失败；不能
将这项既有生命周期问题归因剪贴板或宣称G3/G5全绿。

当前设备clipboard查询没有取得原文件URI，不能把上述固定ClipData测试或PixelCopy
冒称用户原文件复制后的实体输入回归；需要用户再次复制同一文件并在多应用窗口点击操作。
Release未构建、安装或运行，正式签名命令与换签清数据/静态断言范围见
[复验与Release](#复验与-release)。脚本不覆盖头显鼠标点击、跨窗焦点及系统剪贴板交互。
诊断证据保存在项目`tmp/anr-investigation/`及`tmp/spatial-device-debug/`，不提交原始系统
ANR/日志/图像。Debug provider受现有DUMP和shell UID约束，Release无此入口。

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
Release 未构建/安装/测试，由用户按本文末尾正式 keystore 命令执行；换签会清 app 数据、
rootfs/home，需重装离线环境。Release smoke 只检查无 probe、非 DEBUGGABLE 等静态项，
不覆盖中文候选、键鼠、切窗、窗口缩放及头显目视。

资料访问2026-10-05：[Android 候选 UI](https://developer.android.com/reference/android/inputmethodservice/InputMethodService)、
[BaseInputConnection Android16](https://github.com/aosp-mirror/platform_frameworks_base/blob/android-16.0.0_r1/core/java/android/view/inputmethod/BaseInputConnection.java)、
[CursorAnchorInfo](https://developer.android.com/reference/android/view/inputmethod/CursorAnchorInfo)、
[InputConnection](https://developer.android.com/reference/android/view/inputmethod/InputConnection#requestCursorUpdates(int))、
[显示请求语义](https://developer.android.com/reference/android/view/inputmethod/InputMethodManager#showSoftInput(android.view.View,%20int))。
PICO 中文官方索引当前声明 OS6.1，TextField 页未提供导出候选列表或嵌入候选 View 接口；
其声明不证明目标 OS6.2 头显的物理键盘候选可见性。

## 媒体自然尺寸的桌面对照环境

2026-10-05：保留现有 Debug APK/rootfs/home 与用户窗口，未安装 APK、重置数据或修改
窗口尺寸配置。现有本地 AArch64 QEMU/PRoot + Weston 桌面已启动，1920×1080，
软件图形；Thunar 测试目录与 imv 的 1280×720 样例经桌面窗口像素确认，mpv
通过同一 Wayland GUI 会话完成160×90样例首帧解码并报告`gpu-next` VO；
未抓取mpv媒体像素，不以VO日志代替最终呈现证据。
用户在该模拟器实测反馈：低分辨率视频使mpv窗口非常小，底部播放控制条难以操作；
高分辨率视频窗口很大，疑似可能超出桌面。此为用户目视证据，未采集逐文件几何值，
不能将“疑似超出”写为测量结论；也不代表所有Linux桌面环境。
与mpv0.41.0默认auto-window-resize及未设置autofit的源码机制一致；该低分辨率
现象不作为SpatialStudio独有窗口缺陷，因此本轮保留尺寸策略。镜像可间接改变mpv
版本/配置、桌面合成器及输出缩放，应用可用autofit-smaller/autofit-larger调整自动
尺寸，Wayland合成器也可通过configure_bounds参与大窗口限制。
依据：[mpv手册](https://mpv.io/manual/stable/#options-autofit-smaller)、
[0.41.0窗口几何](https://github.com/mpv-player/mpv/blob/v0.41.0/video/out/win_state.c#L85)、
[Wayland区域处理](https://github.com/mpv-player/mpv/blob/v0.41.0/video/out/wayland_common.c#L3775)。

两端共同目录为 `/home/spatialdesktop/SpatialStudioTestCases/window-size-comparison`。
含9个6秒/8fps/无音轨的H.264 MP4、同尺寸18张PNG/JPEG及原始160×90 AVI，
横屏尺寸为160×90、320×180、640×360、960×540、1280×720、1920×1080、
2560×1440、3840×2160，另含720×1280竖屏。媒体约30.53MiB；全部28个媒体的
尺寸/编码/首帧解码通过，包含说明与manifest的30个文件在模拟器与真机均通过
SHA-256校验。样例及生成/校验脚本保存在本地测试目录和 `tmp/window-size-analysis/`，
不属于APK发布资产。

本地/真机mpv分别为`1:0.41.0-5`/`1:0.41.0-6`，imv均为`5.0.1-2`，Thunar分别为
`4.20.9-1`/`4.20.10-1`；上游mpv版本相同，包修订和图形环境并非逐字节相同。
未设置geometry/autofit/autofit-smaller或控制条缩放；图片测试必须显式选择相同
查看器，避免默认关联不同。逐个关闭旧播放器后直接打开，再比较空闲窗口拖入；
不先手动缩放。记录默认尺寸、控制条可操作性、大图约束与媒体比例。

复用/传输命令：

```bash
scripts/local-emulator-linux.sh gui
scripts/local-emulator-linux.sh gui-exec /usr/bin/dbus-run-session -- /usr/bin/thunar /home/spatialdesktop/SpatialStudioTestCases/window-size-comparison
scripts/push-test-case-linux.sh device window-size-comparison
```

真机已有Thunar保持运行；本轮自动新窗命令未观察到新的container事件，不能据此声称
真机目录已打开，用户在现有Thunar中按Ctrl+L输入共同目录。当前Weston默认小窗口
及控制条困难已由用户确认；逐文件两端geometry、imv对照、其它桌面合成器的bounds
效果及Release仍未证明，P6-007整体保持开放。此轮未更换APK，Release构建/换签/静态断言及头显
手测命令仍按[现有验证说明](appcenter-direct-links-validation-20261004.md)。

## 本机文件授权与文件系统视图

2026-10-05：PICO Swan / Android16 API36 / PICO OS6.2.0，固件 incremental
`20260929123621`；Debug APK1.0/code1 SHA-256
`6fef3e93779c92092d92265bc1e401b96a5d1ef534160aab0b53568ad32d80f8`，
rootfs基线`20260815`及当前本地应用供给环境；冻结Termux PRoot commit
`894e5789cd982e53d644bb3a13332f1d35e907ac`。本轮覆盖安装，无卸载/清数据。

产品会话增加 `-b /:/mnt/android`，`/mnt/shared` 为指向 `/mnt/android/sdcard` 的
客体软链接。Android根目录仅在独立入口呈现，Linux自身rootfs/home不替换；实际操作
由同一APK真实UID的Android权限决定。宿主绝对软链接经同一根绑定转换；不增加第二个
非对称storage绑定。已有非托管`/mnt/shared`保留并拒绝启动准备，不覆盖用户文件。

系统授权使用公开`ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION`，目标固件解析到
`com.picovr.settings/com.picovr.fragments.ManageAllFilesDialogActivity`，缺失时尝试公开的
全应用授权设置页。启动页及设置“本机文件访问”复用该入口；用户已报告点击授权，
产品`Environment.isExternalStorageManager()`查询为true。状态不保存为偏好，Activity恢复
重新查询；无入口或查询失败给出反馈，拒绝广泛访问不阻止使用已有Linux私有文件。

`test-file-access-linux.sh`通过显式Debug Service和统一GuestAppLauncher运行合成文件Gate，
不是run-as直接运行的旁路PRoot。已验证：

- `/mnt/android/system`、`/mnt/android/etc`可访问；`/mnt/android/data/system`列举被拒绝。
- Documents中ADB创建的合成文件被Linux读取；Linux编辑后的文件从Android侧按hash复核。
- Documents、Download、Pictures之间创建、追加编辑、复制、移动、删除，以及复制到Linux home通过；包括中文和空格文件名。
- `/mnt/shared`与`/mnt/android/sdcard`、`/mnt/android/storage/self/primary`、`/mnt/android/storage/emulated/0`读取同一文件，绝对软链接未落回错误的guest路径。
- `appops ignore`时产品API报告false，读取/追加修改其它来源既有文件返回EACCES；恢复allow后实际操作通过。撤销广泛权限仍可能允许APK创建自身文件，这是Android自身权限范围，不作为越权。
- 强停并重新启动产品会话后，映射及共享文件/Linux副本保留。Gate恢复用户原allow状态，产品API为true；自身共享目录、Guest脚本/副本/回执均已清理。

前置为已有当前候选环境的`/usr/bin/python`；Gate不下载依赖，也不重装APK/rootfs。
操作会临时改变授权并重新进入前台，且显式重启进程，运行前保存/关闭用户应用。
构建、安装和复验命令：

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew assembleDebug test testDebugUnitTest checkModuleBoundaries --console=plain)
scripts/install-linux.sh --configuration Debug
scripts/test-file-access-linux.sh
scripts/smoke-device-linux.sh --configuration Debug --full --quick --loop-count 2
```

主机所有Gradle单测/模块边界通过，包括授权拒绝/变化/入口失败和软链接碰撞不覆盖。
同签名覆盖安装后原allow授权保留，无数据重置；文件专项Gate在上述APK通过。
完整Debug smoke运行144.7秒，G0、Vulkan/Turnip及Zink L1/中心像素、geometry、
多顶层/parent/popup/subsurface、正常关闭/升级及两次开闭循环通过；方向探针指定像素
通过，但全帧hash为`1701418549612244941`，不匹配脚本参考
`13130542287972177165`，因此整体smoke退出1，P6-011未验收。未改参考值来消除失败。

未证明：当前Thunar头显实际浏览/拖放/撤销返回交互、USB/SD挂载及热插拔、SAF-only或云
provider、其它用户/工作资料、权限变化时已打开FD/正在写入的行为、共享存储chmod/chown/
硬链接、当前Release。普通文件管理器若具有额外系统特权，其权限不会自动授予本APK。
所有guest共享真实APK UID；本机映射不是应用间沙箱，也不能替代Android系统隔离。

Release由用户按下方命令构建/换签安装/smoke，再在设置授权，在内置终端进入
`/mnt/shared`及`/mnt/android`，以可丢弃文件验证读写、复制、移动、重命名、删除。
Thunar可用性按管理员确认维护；当前本地来源仅在Debug提供，Android Release来源与交互分别待验。
检查拒绝授权、授权返回、重启以及同签名更新后的状态；Release静态smoke不执行此文件Gate。

## Debug 控制入口与回归范围

目标OS6.2的`dumpsys activity broadcasts`已明确记录CLOSE_WINDOW、READBACK等请求
被`mBroadcastConsumerDeferApply`延迟。完整smoke的关窗、读回、输入、窗口上限和GPU
供给统一走显式RuntimeProbeService，以实际回执和像素断言交付，不依赖广播返回文本。
所有WindowHost操作排到主线程；没有改SDK接口或产品窗口关闭语义。

2026-10-05核对PICO官方[全球英文索引](https://developer.picoxr.com/llmstxt/document/spatial/en/llms.txt)
（语料声明PICO OS6.1）与[WindowContainer生命周期](https://developer.picoxr.com/llmstxt/document/spatial/en/spatial-sdk_spatial-container_manage-windowcontainers_manage-the-lifecycle-and-state-of-a-windowcontainer.md)。
中国大陆中文/全球中文及中国大陆英文索引本轮工具访问失败，全球英文索引可读；生命周期
页面经Linux HTTPS读取。文档描述生命周期与空间焦点/可见性是不同状态，但不能证明
OS6.2的广播交付。本轮延迟结论来自真机，工程BOM保持6.0.0，不进行SDK升级。

方向探针的独立PixelCopy复核为1920×1080，四象限颜色/分界与16px圆角完整。
与独立生成的RGBA参考逐像素比较，仅7个圆角边界像素有alpha254/1等取整差异，
其余2073593像素一致；这是Surface截图证据，不能等同于原始GL读回。
推断全帧hash差异可能与边界采样有关，实际GL差异来源和可复现参考仍待核实，
不宣称完整G3/G5当前回归全绿。仅向本轮新建方向探针发送关闭请求，未向其它窗口发送关闭请求。

## 媒体与性能

Guest mpv 是 Turnip/Vulkan Wayland L1 路径。Host media-bridge 是独立 Android 能力：
Debug 使用 libmpv，Release 使用 framework MediaPlayer；不透明接管其它 Linux 应用。
Host 视频 fit-center、decoder buffer 与布局 resize 解耦，32 次连续 resize 无额外
surfaceChanged；PixelCopy/reference、暂停/Surface 重建/关闭已有 Debug 验证。

framework AVC 最小 Gate、无窗口 Codec2 1080p60 decode-only、HEVC/AAC/reference/共存
稳态分别通过各自基线，不能当作当前 Debug libmpv 的性能结论。
libmpv 的短时 AVC、软件解码、外置字幕和暂停重建已验证；各种格式、实时同步/长稳及
头显仍开放。Guest 60fps 共存性能未达标，驱动采样及限制见 [Phase 4](device-validation-phase4.md)。

当前功能任务在 [Phase 6](../progress/phases/phase-6.md)，逐款审核在
[Phase 6.3](../progress/phases/phase-6.3.md)，不以出窗或单次截图替代完整应用验收。

## 跨空间拖放：系统前置与实现边界

2026-10-05 在 Android 16/API36、PICO OS6.2.0、Spatial SDK BOM6.0.0 上，用独立
Debug APK 的两个 Planar WindowContainer / ComponentActivity / Android View 验证。
APK SHA256：`e772511e0b7f055c559ff66a4a1d042509f646c488b6331be5c25bc4d29fe8b0`。
探针复用产品中央透明frame源码并实际裁切内容，安装未替换产品APK、未重启既有Linux
进程、未改rootfs/home；这是系统输入前置实验，不是Linux应用功能或Release验收。

用户选择鼠标并反馈测试有效；10次启动均获系统接受，9次目标接收，其中同窗3次、
A→B与B→A各3次。跨窗日志包含源EXIT、目标ENTER/LOCATION/DROP与双方ENDED，
拖动期间源/目标焦点可反复切换。一次离开窗口后无DROP，双方ENDED仍为true：
不能用Android `DragEvent.result` 推断Wayland目标已接收。10次系统接管均先发送
原触摸流ACTION_CANCEL，该事件不能在有效拖放会话中提前释放guest按钮。
额外120ms选项没有start_scheduled记录，不能把用户整体反馈当作该路径的日志证明。

实现路线：guest标准data_device请求→稳定dragId/源窗口→Android全局拖放→目标窗口局部
坐标→Smithay MIME/动作协商与FD传输。Android只携带本会话不透明token，不向系统空白处
发布guest文件URI；接收仍由应用决定，不按应用名称或应用中心名单适配。
保护范围只覆盖有效拖放会话；普通失焦继续释放键鼠，真正取消/销毁/断线必须终止并收敛。
正式桥已接入全部Linux窗口，契约见[guest-drag v1](../../protocol/guest-drag-v1.md)。
单seat租约在native started到达时建立，主线程开启系统拖放；DROP/CANCEL只转发一次，
源/当前目标Surface销毁、窗口关闭、会话停止和故障清理均收敛，旧token不能覆盖新会话。
客户端wl_shm图标限制512×512/10Hz并等比显示，不可读的可选图标使用通用文件图形。
JNI使用局部frame，坐标复用去透明frame后的Surface→buffer及native geometry命中变换。

当前产品Debug APK为837540860字节，SHA256
`297becd3865f36ea9c3d95a86927df9220fccd2ffb602dcb7086243dd7133916`。
实现提交`2837a37`；当前APK已核对设备SHA256。
本轮138项JVM测试（包含3项拖放状态回归）、61项Rust window-model/runtime-ipc测试、
JNI导出、模块边界与共同窗口契约检查通过。核心功能版本完整Debug smoke **54项通过**（146.7秒，
`--full --quick --loop-count 1`）：包含Vulkan/Turnip与OpenGL/Zink L1/中心像素、方向hash、
geometry/parent/popup/subsurface、关闭升级及开闭循环。首次运行的popup枚举/关闭升级
两项失败在完整矩阵复跑中通过，不据此宣称已定位其间歇根因。
当前APK只补充启动分阶段诊断日志，安装smoke **8项通过**（15.9秒）；未重复完整GPU/窗口矩阵。
安装未换签、未清除rootfs/home/本机文件授权。
Debug服务在实际Thunar注入pointer按下/移动后，已观测真实client的data_device请求和
native→Host started upcall；Host未接受启动，随后validated=false正常收敛，未伪造成功。
该注入没有物理Android按下流，尚不能确定拒绝发生在源所有权检查还是系统startDragAndDrop，
只证明客户端请求与失败取消链路；物理鼠标系统接管及数据消费仍待测试。
测试后关闭并恢复本轮Thunar窗口，没有批量关闭用户应用。

测试目录`~/SpatialStudio-DnD-Test`只含新生成的AVI；在Thunar中将其拖到空闲mpv，
再到窗口外松开并确认后续点击，用于验实际数据消费和取消恢复。测试文件暂留供用户手测；
结束后只删除该测试目录。临时系统前置探针已卸载并删除源码/APK，取证摘要仅留项目tmp。

Thunar→mpv、其它工具包、异步启动、实际窗口销毁/重建期间拖放、客户端图标最终空间反馈、
手柄/手势和Release仍未证明；上述系统前置与单测不能替代产品数据传输验收。
Release复验命令见下节，用户仍需同一鼠标实测及头显图标/命中确认。

官方依据：[PICO拖放](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_交互_拖放-ui-组件.md)
与[Android View拖放](https://developer.android.com/develop/ui/views/touch-and-input/drag-drop/view)。
访问于2026-10-05；PICO索引声明OS6.1语料，当前OS6.2行为以上述Debug实测为准。

## 复验与 Release

Debug 真机入口（拖放实现验证同时遵守[应用共同契约](../../.agents/skills/spatial-app-deployment/SKILL.md)）：

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew assembleDebug :compositor-host:testDebugUnitTest :spatial-window-host:testDebugUnitTest :app:testDebugUnitTest checkModuleBoundaries --console=plain)
scripts/install-linux.sh --configuration Debug
scripts/smoke-device-linux.sh --configuration Debug --full --quick --loop-count 1
```

Release 未对当前 APK 验收，由用户准备正式 `SpatialStudio/keystore/keystore.properties` 后执行：

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew assembleRelease --console=plain)
scripts/install-linux.sh --configuration Release --allow-data-reset
scripts/smoke-device-linux.sh --configuration Release
```

换签卸载重装会清除应用数据、rootfs 与 Linux home，需要重新安装离线环境。
Release smoke 主要断言 ABI/SDK、无 Debug probe、非 DEBUGGABLE；不覆盖头显画面、
实际输入、编辑保存、音频同步和长稳。机器配置及原始日志只留项目忽略目录。
