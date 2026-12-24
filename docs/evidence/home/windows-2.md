# 窗口身份、首帧与尺寸（2）

[首页、窗口与系统协作](README.md)

## 整体界面缩放与首窗尺寸上限

2026-10-07：设置“常规 → 文字大小”提供大150%/中125%/小100%，统一放大
文字、图标、按钮、侧栏和自然窗口。普通root首窗外沿上限小880×600dp、
中1100×750dp、大1320×900dp，管理主窗口仍为880×600dp。Host读取LAUNCHER
小档基准、运行时Spatial density及中央child frame，经启动JSON传递小档内容预算与
initialWindowTransparentEdgePx单侧frame；UiScale先放大外沿再扣除固定frame并
转换为逻辑configure。当前density2、每侧12dp frame，三档外沿上限
1760×1200/2200×1500/2640×1800px，内容预算1712×1152/2152×1452/2592×1752px。
之后可以手动扩大；client min/max和固定窗口要求优先，不用限幅裁切固定对话框。
基准是声明的默认尺寸，不跟随用户手动改大的主窗口。文档格式、系统IME和PICO外框
独立；无倍率修订字段的旧MEDIUM150%迁为LARGE150%，旧EXTRA_LARGE也读取为大，
新设置写入linux.uiScaleRevision=2，偏好保留未知字段。退出应用进程重开后消费设置。

2026-10-06重启功能证据的Debug APK SHA-256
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

### 按字号放大的首窗上限

2026-10-07，PICO Swan / Android16/API36 / OS6.2.0，clientVersion1.0.5、
Spatial density2、单侧透明frame24px。最终Debug APK SHA-256
`4facee95d9703ab94fa72b72751b2d03a65d01d3e9f1809f1c60368d0cd9f868`。
`assembleDebug testDebugUnitTest :app-catalog:test checkModuleBoundaries`通过：
447项JVM无失败/错误/跳过；window-model63项通过，覆盖三档外沿、frame开/关、
不同density、自然比例及client最小/固定尺寸。APK包含工作区并行实现，不能将本轮范围
扩大为那些功能的独立验收。首窗三档实测来自同实现的前序Debug
`da32e5c0dce2c09f92f6f9586631fcfeff578e259c20313065fa172ed7a6aaf9`；
最终APK另修复Activity重建时重新读取旧Intent初始尺寸的问题。

公共launcher逐档启动独立foot，使用`--window-size-pixels=2400x1600`保证自然窗口
触发首窗限幅；不修改用户foot配置。DebugProvider只读取当前有效Surface。

|字号|外沿上限(dp)|内容上限(px)|实际内容(px)|实际外沿(px)|
|---|---|---|---|---|
|小100%|880×600|1712×1152|1712×1132|1760×1180|
|中125%|1100×750|2152×1452|2151×1423|2199×1471|
|大150%|1320×900|2592×1752|2592×1713|2640×1761|

foot按字符网格取整，三档除以各自倍率后的布局空间均不小于小档。应用自然尺寸小于
上限时不强制填满；这里只改变普通root首次configure建议，不重写xdg永久min/max。
管理主窗口仍880×600dp。最终APK的小档foot手动请求3000×2000px后，真实Surface为
3000×2000；Activity/Surface重建和同tag显示后仍为3000×2000，windowId与peer保留。
重建读取Host按WindowId/generation保存的当前尺寸，实际Surface变化同步更新快照；
不再回到旧Intent中的1712×1132首窗。PixelCopy检查3000×2000实际像素，终端标题、
测试行、光标及四角正常；这不能证明PICO最终光学合成。
测试只关闭本轮空白终端；三档与重建检查结束均恢复原MEDIUM125%偏好。
证据位于`tmp/font-window-cap/`及`tmp/spatial-device-debug/20261007-014134-267168-capture/`。

本轮因设备已换成Release，按根约定的Debug验证授权卸载并重装Debug，清除了app数据、
rootfs和Linux home。rootfs/guest-base overlay已重装并验证READY20260815；Vulkan loader
及GPU_PROVISION_REV8标记已恢复。旧home/设置备份未回写。GIMP3.2.6-2经现有签名合集
重新安装，事务Completed、appInstalled=true。完整Debug回归186.3秒、51/54通过；Vulkan/Turnip与EGL/Zink
均实际Mesa26.2.2/L1，EGL确定性中心像素、正常关闭无升级、限时窗口收敛三项失败，
矩阵结束后当前Surface列表为空。方向/自主resize/多窗口/parent/popup/subsurface、
强退进程退出和单次开闭循环均通过。不把尺寸专项扩大为完整GPU Gate或所有旧应用/
个人文件已恢复。完整报告为`tmp/smoke-device-20261007-014146/report.md`。
收尾时并行工作已覆盖为Debug `8fbb13b4df1a5eaa401d3d164f1462525f3654c9cdad6fa3e568b45d66e0a522`，
静态确认包含新首窗预算字段与当前尺寸入口；上述完整回归和重建像素仅证明固定的
`4facee95…`测试APK，不扩大为后续APK的独立验收。

2026-10-07补查管理员“打开时仍为880×600dp”的反馈：设备安装包仍为上述
`8fbb13b4…`，应用中心返回clientVersion1.0.6，检查时偏好为MEDIUM125%。
未覆盖安装APK、未重启会话、未修改字号偏好，保留已有Remmina与Moonlight窗口。
同一安装包上的实际GIMP3.2.6-2结果如下：

|启动路径|实际倍率|Surface内容(px)|含透明frame的外沿(px/dp)|
|---|---|---|---|
|应用中心正式打开路径，使用当前中档偏好|1.25|2151×1219|2199×1267 / 1099.5×633.5|
|公共launcher启动独立GIMP，进程环境显式指定150%|1.5|2592×1469|2640×1517 / 1320×758.5|

两次均核对当前Surface、native的`window_ui_scale`与Host的`container_opened`，
并查看PixelCopy：GIMP欢迎界面、工具栏、侧栏和四角正常。外沿宽度已随倍率放大，
高度按自然窗口比例保留，未强制填满750/900dp上限。大档检查只证明新进程采用150%
后的限幅链，不等于已复验用户在设置中选大并重启的操作；未新建或保存画布。
两个本轮空白GIMP实例均正常关闭，原用户窗口和MEDIUM偏好保留。
证据位于`tmp/window-cap-followup/`与本轮`tmp/spatial-device-debug/`。
管理员随后明确确认“现在比例已经正常”；按当前实际使用确认记录，不推断前一次
880×600dp反馈的根因，也不扩大为全部档位、画布工作流或所有应用验收。管理主窗口
保持880×600dp，已启动进程的倍率不会随偏好热切换。Release未补验。

复现构建、安装与完整Debug矩阵：

```bash
source scripts/lib/linux-common.sh
source tools/activate-host.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew -PappCenterSelection=AppCenterServer/apps/client-versions/1.0.5.json assembleDebug testDebugUnitTest :app-catalog:test checkModuleBoundaries --console=plain)
bash scripts/install-linux.sh --configuration Debug
bash scripts/smoke-device-linux.sh --configuration Debug --full --quick --loop-count 1
```

Android Release未在该范围验证，当前实验使用Debug。



Debug↔Release换签会卸载重装并清除app数据/rootfs/home，须重新准备离线环境和应用。
Release smoke只核对targetSdk/ABI、无probe receiver、非DEBUGGABLE等静态项；不覆盖
头显三档尺寸舒适度、实体拖动/远近清晰度或输入；这些属于平台尺寸策略的独立验收。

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
|首窗上限|Host小档默认dp、实际density与单侧frame；UiScale按字号放大外沿|启动JSON initialWindowMaxWidth/Height及initialWindowTransparentEdgePx→第一次OpenContainerRequested→逻辑configure及物理Host请求|UiScale按自然比例限幅；应用布局；中央frame/圆角、Host实际Surface|预算不设永久max、不用于嵌入child；Activity重建使用当前尺寸，Surface变化更新快照；后续resize不重套首窗策略|2026-10-07 foot三档尺寸及3000×2000 resize/重建/显示；frame开/关及density变更的主机预算测试|

以下三档及应用对照像素来自2026-10-05先行Debug
`f5dadd5f5d8cd3af25598ceb1e9964341117ddcda3e456fb978d768f07b9297b`，当时首窗内容
预算1805×1026；只能证明倍率链，不能作为当前首窗尺寸。通用缩放机制保留，当前档位改为100/125/150%；这些旧截图不能证明2026-10-07按字号放大的首窗上限。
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
当前实验使用Debug；脚本不覆盖头显大小、清晰度、物理点击/拖动和IME观感。

资料核对（2026-10-05）：[GTK3.24.52 Wayland窗口](https://github.com/GNOME/gtk/blob/3.24.52/gdk/wayland/gdkwindow-wayland.c)
确认整数buffer scale与逻辑坐标分离；Chromium来源及机制见
[界面设计](../../research/runtime/application-management-and-terminal.md#整体界面大小与首窗尺寸)。
[PICO官方窗口声明](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_声明-windowcontainer.md)
区分初始尺寸与永久resize边界；索引声明OS6.1、冻结BOM6.0.0，设备实际OS6.2，接口语义
不能冒称当前固件全范围验证。本轮未引入新SDK API。popup约束同时核对固定Smithay源码
`PositionerState::get_unconstrained_geometry`和`get_popup_toplevel_coords`；
[上游xdg-shell规范](https://gitlab.freedesktop.org/wayland/wayland-protocols/-/blob/main/stable/xdg-shell/xdg-shell.xml)
网页访问受防护拒绝，当前实现以项目锁定的上游代码/API和真机菜单验证为依据。

---

[前篇：窗口身份、首帧与尺寸（1）](windows.md) · [后篇：窗口身份、首帧与尺寸（3）](windows-3.md)
