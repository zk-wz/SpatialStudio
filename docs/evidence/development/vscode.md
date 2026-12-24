# 编辑器安装、终端与字体（1）

[终端、编辑器与开发工具](README.md)

## VS Code、Moonlight 与 Remmina VNC 安装

目标为 Guest Linux 原生 Wayland 应用；成功证据为固定版本签名事务完成、实际 pacman
元信息及程序/依赖存在、应用中心入口与代表性主界面。远程连接与串流、GPU/解码、
头显光学效果及 Android Release 分别记录，不由安装成功推导。

来源与供给：

|应用|版本与来源|当前适配|
|---|---|---|
|Visual Studio Code|微软官方ARM64 Deb 1.140.0-1790759479，当前封装为code 1.140.0-4|保留payload和许可，不执行Deb维护钩子；包内CLI及既有ChromiumLaunch提供Wayland/ANGLE与no-sandbox，Electron沙箱隔离降低|
|Moonlight|Arch Linux ARM签名moonlight-qt 6.1.0-7|qt6-wayland作为必需附加运行包随主包安装，沿用统一Wayland/音频/GPU环境|
|Remmina VNC|Arch Linux ARM签名remmina 1:1.4.43-3|libvncserver随主包安装；只作为VNC客户端，不启动服务端|

上游依据：[微软Linux安装](https://code.visualstudio.com/docs/setup/linux)、
[固定下载版本接口](https://code.visualstudio.com/docs/supporting/faq)、
[Moonlight ARM包与构建要求](https://github.com/moonlight-stream/moonlight-qt)、
[Moonlight ARM包](https://archlinuxarm.org/packages/aarch64/moonlight-qt)、
[Remmina ARM包及VNC可选依赖](https://archlinuxarm.org/packages/aarch64/remmina)、
[Remmina VNC说明](https://remmina.org/remmina-vnc/)。来源、hash及许可由各款版本锁维护。

配方extraPackages冻结供给；installExtraPackages指定其中必需运行组件，由生成的APK
注册表传到CandidateProfiles.installationPackages，再进入StoreController/PackageService的
完整签名事务。已有仅供给的extraPackages不改变安装目标；服务端不下发执行命令。
2026-10-06，Swan/Android16/PICO OS6.2 Debug：clientVersion 1.0.3，
实际APK SHA-256 `c1632817f5c917f004ce9dd5aa9d1e740bcfed37ea79a1c74e94f79a2f7136f7`。
签名发布`vscode-moonlight-remmina-r2-20261006`含361包/724成员，入口规则2.0.5-1；
保留原326包输入的非策略包版本及字节。三款真实客户端事务Completed，实际pacman版本、
受管file来源、主入口及512px APK图标一致；最终完整列表16入口审核通过。
qt6-wayland 6.11.2-1及libvncserver 0.9.15-1随主包实际安装，Qt平台插件libqwayland.so、
Remmina VNC插件与libvncclient.so存在。53项供给测试、完整Gradle构建/单测、模块边界及
最终Debug基础smoke15.8秒通过。三款仍unverified，待管理员确认指定版本及有效配置。

以下代表性内容检查中的VS Code版本为1.140.0-2；当前修订4的安装及CLI项目树证据见[终端命令入口](#vs-code-终端命令入口)。

代表性内容的PixelCopy证据：

|应用与内容|实际Surface|截图SHA-256|
|---|---|---|
|VS Code打开main.c，并在集成终端make/运行成功|1500×1000|`66b5f0596c24e294ffe6b1a23f508738b85147c4d585997531c035defef9eaec`|
|VS Code经Open Folder打开c-hello，显示项目树与Makefile/README|1500×1000|`589caff1237415ce81eeea6a4226a529f025d263bdedce6954760496050ca548`|
|Moonlight Computers主界面|1608×791|`2a29613fe91ecfb34c9abab7b6e6cc46fdce82738c56fc609afce36c5dc1381a`|
|Remmina主界面默认VNC协议，地址为空|841×559|`1efdba765b744b87f54ea475fd0c0f987b2f182fe4291b111b27505c79233044`|

Moonlight实际显示未检测到可用硬件视频解码器；启动能力自检中VAAPI初始化失败、
Turnip设备缺少VK_KHR_video_decode_h264/h265/av1，FFmpeg H.264最终选择yuv420p。
这证明当前探测未获得硬解，不证明串流帧率/时延或Android MediaCodec路径。
未提供远端服务，未建立Moonlight串流或VNC连接，未使用任何连接凭据。
VS Code扩展安装/智能补全/调试、GPU路径及性能、完整共享窗口矩阵和头显输入/光学效果未证明。

临时窗口均正常关闭，源码保留，生成二进制及临时runner清理；未清app数据/rootfs/home。
一次早期覆盖安装前置检查失败而命令继续执行，运行窗口曾中断；随后改为失败即停止，
覆盖安装与换源均要求无Linux窗口且受管会话已停止，最终检查没有遗留测试窗口。

Debug复现（匹配当前1.0.5供给与配置；前述代表性内容证据仍按实际版本记录）：

```bash
python3 AppCenterServer/scripts/service.py start
python3 AppCenterServer/scripts/device.py
python3 scripts/appcenter_device_gate.py --selection AppCenterServer/apps/client-versions/1.0.5.json --mode install --app vscode
python3 scripts/appcenter_device_gate.py --selection AppCenterServer/apps/client-versions/1.0.5.json --mode install --app moonlight
python3 scripts/appcenter_device_gate.py --selection AppCenterServer/apps/client-versions/1.0.5.json --mode install --app remmina
```

Android Release未在该范围验证，当前实验使用Debug。



正式keystore必须存在；Debug与Release签名冲突需卸载后重装，会清除app数据、rootfs及
Linux home，需恢复rootfs/overlay和应用。Release smoke只断言无probe receiver及非
DEBUGGABLE等静态项，不覆盖三个应用的实际功能、远程连接/串流、空间位置、透明边缘、
清晰度或头显输入体验。

## VS Code 终端命令入口

2026-10-07，Swan / Android 16 / PICO OS 6.2.0，Debug、arm64、rootfs/overlay
20260815。客户端清单为1.0.5，发布源为`vscode-cli-20261007`，实际包为
`code 1.140.0-4`及`spatialdesktop-app-entries 2.0.5-3`。
本轮独立保存并在安装后及CLI验证后核对设备APK SHA-256：
`4276779bdeabaab79908f74bc11277eb65ee1a086ca0923dc9ea41e6f5e7264b`。

微软Deb将命令链接创建放在postinst；当前重封装仅保留payload并不执行Deb维护脚本，
因此旧包含`/usr/share/code/bin/code`却缺少`/usr/bin/code`。
[上游CLI说明](https://code.visualstudio.com/docs/configure/command-line)规定Linux终端通过PATH使用`code`。
修订包通过版本锁声明目标与hash，直接提供由pacman管理的`/usr/bin/code`包装入口，
调用原厂CLI并带上现有ChromiumLaunch的Wayland/沙箱/ANGLE适配参数。
用户显式同名选项优先，argv和`--`后的文件参数保持。无需修改shell配置。

已验证：

- 主机66项服务端测试通过，包括真实Deb重封装、安装包内容、PATH运行、argv/选项覆盖、
  目标hash与路径拒绝、冻结依赖及同版本不可覆盖。Gradle `test testDebugUnitTest checkModuleBoundaries`
  与Debug构建通过。2602个原厂payload文件的内容及mode保持，仅增加`usr/bin/code`；
  相对前一部署发布，359个其它包及签名字节不变。
- 全部12个完整依赖合集的成员、hash、gzip及统一签名数据库核验通过。
  同签名Debug覆盖安装未清除应用数据，基础smoke16.5秒通过：arm64/targetSdk 36、
  Debug探针、rootfs READY及离线底座；未执行完整GPU/窗口矩阵。
- 已安装条目的install探针不执行升级，因此通过真实StoreController卸载旧主包、
  重启会话切换发布源后安装新包，签名事务Completed。实际包版本、受管本地来源、
  入口规则包、列表及图标检查通过。保留Linux home、测试项目和`.config/Code`。
- 新建foot终端运行bash，普通用户UID=1000。`command -v code`输出`/usr/sbin/code`
  （Arch的bin/sbin合并路径），`pacman -Qo /usr/bin/code`确认归属`code 1.140.0-4`。
  `code --version`输出1.140.0、commit `07f806f999227108933c2e30515b26eecc1fda74`、arm64；
  `code --help`输出使用说明。进入`~/SpatialStudioTestCases/development/c-hello`执行
  `code .`退出0并创建新的VS Code窗口；这条bash子命令未经过Host的Chromium argv适配。
- PixelCopy实图：foot 1588×973可见命令路径、包归属、版本及退出0；
  VS Code 1500×1000可见c-hello项目树、include/src/Makefile/README和编辑器。
  两张图均有实际内容、四边完整，没有全黑；不据此宣称头显合成或完整GPU Gate通过。
  原厂CLI仍输出`/proc/version`权限提示和Chromium选项转交提示，本次命令及项目启动成功。
- 已关闭本轮两个探针窗口并删除三份专属缓存脚本/日志，修订后的VS Code保留供用户使用。
  原始证据仅留项目忽略目录`tmp/vscode-cli-fix/`与`tmp/spatial-device-debug/`。

复验命令：

```bash
python3 -m unittest discover -s AppCenterServer/tests -v
source tools/activate-host.sh
source scripts/lib/linux-common.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew -PappCenterSelection=AppCenterServer/apps/client-versions/1.0.5.json assembleDebug test testDebugUnitTest checkModuleBoundaries --console=plain)
scripts/install-linux.sh --configuration Debug
scripts/smoke-device-linux.sh --configuration Debug
python3 scripts/appcenter_device_gate.py --selection AppCenterServer/apps/client-versions/1.0.5.json --app vscode --mode install
```

已安装旧包时须从应用中心卸载后重装；切换发布源前关闭窗口并停止Linux会话。
安装检查不会把已安装条目自动升级，也不能在活跃包服务中修改发布源。
终端手测为`command -v code`、`code --version`、`code --help`、在目标目录执行`code .`。

管理员对修订4的应用验收尚未确认，保持unverified；扩展、远程开发、完整GPU/性能、
头显目视及Release中的应用功能未证明。Release安装与静态smoke见[Release构建与安装](#vs-code-修复版本的-release-构建与安装)。



Debug与Release签名冲突需卸载重装，会清除app数据、rootfs及Linux home，须先备份并重新安装环境。
Release smoke只检查ABI/SDK、无Debug探针和非DEBUGGABLE等静态项；不会验证VS Code下载、
终端命令、项目编辑或头显画面/输入，以上仍须用户在Release实际操作确认。

## VS Code 修复版本的 Release 构建与安装

2026-10-07，用户明确要求执行Release构建、安装和smoke。本轮使用已提交且通过Debug验证的
`63f7cdd4c57a230ec26b8a41eac4cceb74ad22f6`建立独立worktree，未纳入工作区正在修改的
输入/应用分类代码。选择清单为`AppCenterServer/apps/client-versions/1.0.5.json`，APK固定候选
注册表锁定`code 1.140.0-4`。独立源码与构建目录已清理，签名APK及回执留项目忽略目录。

已验证：

- `assembleRelease checkModuleBoundaries`成功，Release构建包含原生组件、离线rootfs与guest-base，
  使用既有`scripts/gen-keystore.sh`生成的项目持久RSA2048密钥签名；密钥/配置权限0600且被Git忽略。
  `apksigner verify`成功，APK签名证书hash与该keystore导出公钥证书一致，未使用默认Android Debug签名。
- Release APK SHA-256：`76edabbe0401d01696765ecc416cfe51d8acd988b5e13ecc59f057427de33f55`；
  文件大小815133028字节。构建资产中存在离线底座与rootfs，候选版本与1.0.5清单一致。
- 换签前在停止应用后完整备份Linux home和管理页设置，并实际遍历gzip/tar核验归档可读。
  备份仅保存在忽略目录`tmp/vscode-release/linux-home-and-settings.tar.gz`，不提交个人数据。
- Debug→Release签名冲突实际触发卸载后重装，清除应用数据、rootfs、已安装应用及Linux home。
  安装后和smoke后均核对设备base APK hash与本轮签名制品一致。
- Release静态smoke通过，耗时15.0秒：targetSdk 36、arm64-only、无RuntimeProbeReceiver、
  DevProbeReceiver和BackgroundVideoBenchmarkService、非DEBUGGABLE。APK及实际设备均无DeviceDebugProvider。

边界与恢复：

当前真机为Release，Linux环境尚未重装，备份未回写。
在管理页首页点击“准备应用运行环境”并确认可重新安装离线环境；rootfs READY、foot/yay、
用户文件恢复及Release头显目视尚未验证。换签清除不会由静态smoke自动恢复。
当前代码仅在Debug创建本地测试ProjectRepository并注入配置/开发CA，Release不包含该配置，
因此当前Release不能通过本地测试应用中心重新安装VS Code；公网可信来源接入仍待实现。
本轮没有验证Release的`code`命令、项目编辑、GPU/媒体、输入或空间窗口画面，
前述Debug CLI实图证据不能替代这些功能验收，应用继续保持unverified。

复现命令（使用记录的已提交源码版本及本地正式签名配置）：

以下命令仅在用户再次明确要求该历史Release专项时用于复现，当前Debug实验不执行。

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew -PappCenterSelection=AppCenterServer/apps/client-versions/1.0.5.json assembleRelease checkModuleBoundaries --console=plain)
scripts/install-linux.sh --configuration Release --allow-data-reset
scripts/smoke-device-linux.sh --configuration Release
```

当前keystore需保留以继续使用同一签名更新；缺少正式签名配置时安装入口拒绝回退到Debug签名。
安装与smoke报告、签名校验、制品hash和备份回执均在`tmp/vscode-release/`。

## C源码测试项目与工具来源

2026-10-06，使用项目测试集skill按差量上传六个小文件及Makefile更新，保留已有素材和home。
Guest UID下GCC 16.1.1、GNU Make 4.4.1编译两个C源文件，运行输出：

```text
Hello, SpatialStudio!
19 + 23 = 42
```

readelf确认ELF64/AArch64；主机make run也得到相同输出。Guest测试借助统一启动器和foot
执行，PixelCopy终端截图确认实际内容（1588×973，SHA-256
`91ae84034d32d2c3ddd36f374c78d101794fc98be553320e4fe3f083c58ff61b`）。
临时测试窗口正常关闭，测试runner、日志和生成二进制已精确清理，六份源码留在测试目录。
随后在VS Code实际打开main.c和完整c-hello目录，并在集成Bash终端执行make与./build/hello，
得到相同两行输出；截图见[三款应用](#vs-codemoonlight-与-remmina-vnc-安装)。
未安装C/C++扩展，智能补全/调试与头显输入未证明。

复现：在终端执行以下命令；源码说明与直接gcc编译命令见
[测试项目README](../../../test-cases/development/c-hello/README.md)。

```bash
cd /home/spatialdesktop/SpatialStudioTestCases/development/c-hello
make
./build/hello
make clean
```

来源核对：固定官方rootfs包含Vim/OpenSSH/gcc-libs，没有gcc编译器、make、git、base-devel；
项目guest-base显式安装base-devel和git，GCC/Make由该包组引入。CLI管理边界见
[工具与示例设计](../../research/runtime/application-management-and-terminal.md#常用终端工具与开发示例)。

## VS Code 关闭内部沙箱配置的部署与验证

2026-10-08用户明确接受当前PRoot环境下为VS Code添加`--no-sandbox`，要求同步供给并标记可用。原故障为Electron的SUID沙箱初始化致命退出；宿主普通Android UID及缺失user namespace不能提供原隔离。该配置关闭Electron内部沙箱，未补齐宿主隔离能力；作用域是VS Code配方的GUI结构化入口与包内`/usr/bin/code`命令。Electron对该参数的含义见[官方sandbox说明](https://www.electronjs.org/docs/latest/tutorial/sandbox)。

当前配方为code1.140.0-6，启动profile为vscode-wayland-v3，客户端清单为1.0.14，共享入口数据包为2.0.5-9，签名发布为vscode-nosandbox-r6-20261008。GUI及CLI均使用`--no-sandbox`与Wayland/ANGLE参数；CLI的ANGLE枚举同步为`gles`。微软主ELF摘要为3000558521bd2a69d27f7635a2f7ab19496202ebe2c129ba06074fd760b38e3b，原厂CLI脚本摘要为160a47a7a6a97c94b87eb614bc4f060d8d2252306a19122ee06159fff217c2e3，原程序及脚本保持。

主机验证：7项命令包装检查及25项配方检查通过，实际新包中的命令参数与两项payload摘要核验通过。发布包含368包、12个完整依赖合集、14下载入口；相对glycin-owner-r8-20261008仅code及共享入口数据包改变，其余366包及签名字节保持。运行验证预算为一轮应用中心正常启动、同一窗口项目树及源码、集成终端编译运行；不执行完整共享矩阵。Debug客户端已同签名覆盖安装，未清数据；18.6秒基础smoke通过。实际应用中心事务Completed，安装code1.140.0-6及入口包2.0.5-9，目录与已安装身份匹配。正常“打开”创建一个1500×1000的VS Code窗口，欢迎页、项目树及main.c语法高亮实际Surface通过；CLI由虚拟普通UID1000执行，版本、帮助及复用同一窗口打开项目退出0。集成Bash中通过实际键鼠操作执行make run，生成AArch64 ELF并输出Hello, SpatialStudio!及19 + 23 = 42，进程与窗口持续存活。用户要求按该接受配置收录，当前清单validation=verified，P6.3-024完成。

本地证据位于tmp/vscode-nosandbox，包含构建、发布、客户端生成、包内摘要和保留范围检查；临时功能素材限定为本轮创建的应用私有cache项目，验证结束后核对原素材摘要并精确清理；CLI脚本、帮助、设备日志及编译产物均删除。同一窗口已经出现用户扩展操作，保留当前VS Code窗口与扩展数据，未关闭或重开窗口。

运行证据：应用中心安装结果在tmp/vscode-nosandbox/center-install-9bb29d7c.json，CLI结果在同目录cli-result.log，终端实际ELF检查在terminal-elf.json，APK安装摘要在apk-install.json。欢迎页Surface见tmp/spatial-device-debug/20261008-215327-022857-capture，项目树与源码见20261008-215751-835911-capture，终端编译及执行输出见20261008-220850-117544-capture。实际Android Surface像素与头显最终合成分别判断；扩展市场现场已显示内容，但未验证Remote-SSH连接、扩展调试、GPU性能、长稳或完整Electron内部隔离。

自动按键验证须在一次ADB传输中连续提交同一按键的按下与释放；逐次跨WSL传输会拉长按住时间并触发重复输入。修正测试节奏后，同一终端的编译运行通过；没有为此修改产品键盘路径，也没有重开VS Code窗口。

本轮未安装或验收Android Release。用户可在正式keystore已配置的项目Linux环境中执行以下交接命令；换签卸载会清除rootfs、Linux home、已装应用及设置，先按现有备份流程保存数据。Release不启用Debug本地应用中心来源，这些命令的静态smoke只断言targetSdk/ABI及无probe、非DEBUGGABLE，不能替代VS Code的Release来源准备、重新安装、实际功能或头显目视。

```bash
source tools/activate-host.sh
(cd SpatialStudio && GRADLE_USER_HOME="$PWD/../tools/gradle-home" bash ./gradlew -PappCenterSelection=AppCenterServer/apps/client-versions/1.0.14.json assembleRelease --console=plain)
scripts/install-linux.sh --configuration Release --allow-data-reset
scripts/smoke-device-linux.sh --configuration Release --loop-count 1
```

---

[前篇：Tabby 启动、依赖与配置（2）](tabby-2.md) · [后篇：编辑器安装、终端与字体（2）](vscode-2.md)
