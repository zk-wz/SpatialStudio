# 账户文件、目录与操作菜单（1）

[文件、剪贴板与截图](README.md)

## 应用数据清除与重置

2026-10-09，PICO Swan、Android16/API36、PICO OS6.2.0、rootfs20260815；最终同签名Debug客户端1.0.15覆盖安装，未清除Android应用数据、rootfs或Linux home。应用构建/部署skill及默认prompt已同步数据归属核实、确认与测试规则；14入口/12款软件逐款审计，8款固定版本策略覆盖10入口，Thunar、Mousepad、Remmina、QQ未启用，该数据清理策略现已取消，当前规则见[普通卸载与合集契约](../../../AppCenterServer/docs/bundle-contract.md)。

本功能依赖已验证的结构化事务基线及固定数据策略，复用现有P6.1-008包移除/索引实现；该任务的完整共享依赖变更回归仍按原范围开放，不因本功能通过而勾选。

客户端使用APK固定的版本/desktopId/软件包身份及明确HOME相对路径，普通卸载保留数据；新增两项操作使用现有对话框组件和一次性确认，关闭详情取消待确认请求，过期或重复确认不执行。重置保留安装且不自动打开，LibreOffice三个入口共同生效。运行窗口、启动请求及真实Host UID后台进程检查在清理之前执行；共享文件系统实现使用SecureDirectoryStream及NOFOLLOW_LINKS，拒绝重定向根/祖先和共享数据库，内部软链接只解除链接。卸载成功才清数据，失败/未知不清理，清理失败单独报告，重索引不重复删除。

| Debug验证 | 实际结果与范围 |
|---|---|
| 主机模块 | 目录80项、rootfs42项、app99项共221项通过；服务器122项通过，覆盖版本/身份/套件、共享路径及其子路径、链接、后台helper、取消/重复、失败和重索引 |
| Android实际文件系统 | 自有app-cache夹具11项通过，8条策略逐一清除声明路径并保留自有文档；重定向根不删除任何目标、共享数据库拒绝及当前产品UID进程扫描通过 |
| imv重置 | 自建配置经取消与过期确认保留；新确认后Completed，三个声明位置不存在，5.0.1-4安装保留；通过正常应用中心入口启动 |
| 运行中拒绝 | 自有imv窗口存在时确认重置返回Failed，自建marker保留；仅关闭本轮窗口后继续 |
| imv清除卸载 | 取消保留marker，新确认后包卸载Completed、三个声明位置不存在、dataCleanupFailed=false；正常签名安装流程恢复5.0.1-4 |
| 普通卸载 | 另一次普通卸载/缓存重装中自建配置marker及文档正文保持，完成后精确删除自有夹具；不递归清理其他资料 |
| 实际像素 | 恢复安装后经正常入口及imv原生IPC打开480×300自建图片，等待解码尺寸后实际查看1600×900 Surface：红、绿、蓝、黄四块正确，比例居中；两次顺序开窗，无完整矩阵 |
| 恢复与清理 | 最终已安装应用及版本与本轮开始一致，GIMP个人sessionrc与先前已核实摘要一致；自有窗口、配置、文档及ADB staging清理完成，rootfs/home保留 |

本地目录和HTTPS文件服务本轮发现未运行，已启动并通过两项healthz、统一USB reverse及客户端catalogAvailable核验；恢复安装使用同签名目录和已核实缓存。没有变更分发身份、包签名或放宽来源校验。设备操作通过scripts/adb-linux.sh，临时脚本和证据仅位于tmp/app-data-management/及tmp/spatial-device-debug/；可复用的Debug入口为application_data_gate及application_data_request/cancel/confirm/state，只允许现有受控Debug调用者。

验证证明共享清理实现及代表性产品流程，不等于逐款登录后的全部资料实机重置，也不改变应用审核/GPU状态。PICO最终合成和头显中按钮布局/点击未作目视确认；APK Release不在本轮范围。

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
Release未构建、安装或运行，当前实验使用Debug；脚本不覆盖头显鼠标点击、跨窗焦点及系统剪贴板交互。
诊断证据保存在项目`tmp/anr-investigation/`及`tmp/spatial-device-debug/`，不提交原始系统
ANR/日志/图像。Debug provider受现有DUMP和shell UID约束，Release无此入口。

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

当前Debug复验在设置授权后，于内置终端进入/mnt/shared及/mnt/android，以可丢弃文件验证读写、复制、移动、重命名和删除。
Thunar可用性按管理员确认维护；当前本地来源仅在Debug提供，Android Release来源与交互分别待验。
检查拒绝授权、授权返回、重启以及同签名更新后的状态；Release静态smoke不执行此文件Gate。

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
正式桥已接入全部Linux窗口，契约见[guest-drag v1](../../../protocol/guest-drag-v1.md)。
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
当前实验使用Debug，用户仍需同一鼠标实测及头显图标/命中确认。

官方依据：[PICO拖放](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_交互_拖放-ui-组件.md)
与[Android View拖放](https://developer.android.com/develop/ui/views/touch-and-input/drag-drop/view)。
访问于2026-10-05；PICO索引声明OS6.1语料，当前OS6.2行为以上述Debug实测为准。

## 共享文件管理组件与默认文件管理器

2026-10-30，按用户要求将截图另存为、播放器选视频/字幕及默认文件管理器合并为APK内置公共能力；视觉沿用截图工具栏的浅色表面和深色文字。实现及接入说明见[共享组件](../../research/apps/shared-file-manager.md)。固定Spatial BOM6.1.9，目标Swan为OS6.2.0、Android16/API36、arm64；目录客户端1.0.56，文件管理器内置版本1.0.0，仍为unverified，Android Release不在本轮范围。

问题与停止线为：两种原文件选择不再各自维护目录访问和界面，公共子窗实际可操作、取消保留原窗口、保存真实PNG；内置入口能浏览和管理文件并按标准默认应用打开，新的初始环境没有Thunar而有内置目录处理器。独立用例串行，最多两个本轮自有内容窗口；随后启动的一轮公共矩阵因连续图形窗口打扰用户而被明确停止，未宣告该矩阵通过；按用户要求移除常规回归中的批量开窗，不以改名或调整参数继续执行。

调研读取官方中文[llms索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)，语料声明OS6.1；同版[Subwindow API](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/design/com.pico.spatial.ui.design.windows/-subwindow.html)明确其高度随父窗，不能作为小贴图中的固定保存面板。公共FileManagerSubwindow复用原已验证的SpatialDialogAsPopup/Level3，固定540×480dp、无窗口材质并允许越过父窗；独立应用使用file-manager Planar容器，实际默认1600×1120像素，透明边缘及小圆角保留。共享组件的PicoTheme不覆盖原生ColorScheme。

工具预检为CLI0.6.1、插件0.6.1、SDK6.1.9、知识6.1，Emulator/Editor未配置；doctor仍报告Linux PICO_HOME及Android SDK未识别，项目既有全局工具链、Gradle及ADB包装器实际可用。未修改SDK、插件配置或安装另一套工具链。

FileRepository统一Linux home与已授权共享卷的虚拟路径、目录列表、类型/隐藏过滤及文件操作；MediaFileBrowser只转换媒体选择，ScreenshotSaveBrowser只补PNG目标策略。新增HOST_FILES、标准desktop/MIME注册与真实Guest到Host目录启动桥；初始快照只选择Firefox、imv和Mousepad，212包/426成员中不含Thunar。旧安装与用户明确默认选择保留，仅迁移自身托管的精确Thunar目录默认。

最终相关JVM共469项、原生Host启动协议2项、配方35项及离线快照4项通过；完整Linux Debug构建Gate和模块边界通过，同签保留数据部署。没有卸载正常应用、重装其rootfs或清空Linux home。正常内置入口取得浅色实际画面；实际创建目录、复制字节一致、重命名、同home移动、删除确认取消及文件/目录删除通过。确认期间下层浏览与打开动作禁用，目标由不可变请求固定，原来源文件保留。

移动初测在同home返回失败且未删除源文件；官方[Android16实现](https://android.googlesource.com/platform/libcore/+/refs/heads/android16-release/ojluni/src/main/java/sun/nio/fs/UnixFileSystemProvider.java)证明getFileStore统一抛SecurityException，不是内核缺少移动能力。已改为[SecureDirectoryStream原子移动](https://android.googlesource.com/platform/libcore/+/refs/heads/android16-release/ojluni/src/main/java/sun/nio/fs/UnixSecureDirectoryStream.java)，最终Debug实际移动与重命名通过。删除也使用不跟随链接的目录句柄；跨文件系统移动明确失败并保留源文件，不伪报完成。

默认文本打开从内置文件管理器执行原GIO链，实际Mousepad显示本轮sample.txt；测试曾因先前部署中断的本轮moved.txt缓存出现正常恢复提示，选择恢复保留数据后确认目标内容，随后只丢弃该已核实的临时稿并正常关闭。未改Mousepad默认、保护或用户文档。共享存储根取得真实目录画面；run-as域直接访问sdcard被拒绝不作为应用能力结论，媒体验证使用shell准备临时公共素材，再由实际应用UID打开。

播放器从正常内置入口，经新浅色面板分别选择home及共享存储视频，实际解码内容与同时间点reference匹配。首个开场白底帧的content启发式未过但reference已匹配，改用15秒实际场景后两项均通过；未以该开场帧宣布解码失败。字幕面板只列external.srt，选择后实际设置显示该外部字幕；实际Android Back关闭文件子窗并保留播放器。完整媒体性能、头显光学合成及旧整窗alpha问题不因此完成。

截图保存的共享面板实际1080×960像素，取消保留编辑稿、重新打开、写入600×400真实PNG、同名确认替换及原子替换均通过。关闭与迟到detach按实际根身份解绑，重复取消不撤销已接受写入。小贴图中的公共保存窗也实际为1080×960像素，全部按钮位于该独立根内，实际写出600×400 PNG并保持原图尺寸，贴图及播放器均已正常关闭。第三次框选在窗口交接中按原规则因失焦取消，随后使用既有select-fixture完成实际框选与贴图验证，未更改失焦策略；媒体的show-window.focused诊断只检查Linux/贴图，不能用其false值判断播放器真实焦点。未验证部分不继承旧版本结论。

全新环境使用本轮独立Debug包名，保留设备既有的初始化验证安装及正常应用；ABSENT/IDLE起经正式签名包事务到SUCCEEDED，三款可执行程序齐备、Thunar程序及已安装身份均不存在、内置文件管理器有已安装身份。系统目录默认精确指向spatialstudio-files.desktop，真实GIO打开主目录后取得1600×1120浅色文件窗口，并通过共享UI真实新建目录、关闭及根退役。结束仅卸载本轮独立验证包，正常应用与原验证包均保留。

复现命令类别为普通Debug构建/同签安装、app_center_open、files_ui_*真实按钮及InputConnection、media_ui_*选择/画面、RuntimeProbeService媒体命令/实际帧、screenshot-action及window-screenshot-input；JSON回执和PNG仅在本轮忽略的tmp目录，均不代表PICO最终头显光学合成。临时文件、捕获缓存和本轮窗口结束时精确清理；不操作用户其它窗口，不记录正文或凭据。

组件开发P6.1-029按上述实际范围完成，操作说明见[真机应用指南](../../guides/desktop/DEVICE-APPS.md#内置文件管理器与文件选择)；应用管理员审核、头显观感、跨存储移动及播放器既有alpha问题各自保留原范围，不扩大通过结论。收尾仅核对既有证据和文档，没有重复已通过的开窗用例。

---

[后篇：账户文件、目录与操作菜单（2）](file-2.md)
