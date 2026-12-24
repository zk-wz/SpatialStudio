# 文件关联、多选与软链接

[文件、剪贴板与截图](README.md)

## Thunar首选终端关联

2026-11-01，PICO Swan（型号B3110、系统build6.2.0、Android16/API36），Debug与本地testing，rootfs20260815、Thunar4.20.10-1、exo4.20.0-2、foot1.28.0-2。实际原菜单验证及收尾时的已装APK SHA-256为7aba500ff6f1b878315a2cbecdb68d6263bd838a9ce5c4114f5634f366d248ae，冻结副本单独保存；验证期间另一会话也在构建/部署，不能用随后变化的构建目录APK替代该已装版本。Android Release不在本轮范围，G0～G6、其它功能及应用整体审核不扩展。

用户在Thunar右键文件夹选择“在此处打开终端”，报无法启动TerminalEmulator的首选应用。只读核查确认foot和exo-open真实存在，xfce4-terminal、xfce4-mime-helper、系统及HOME的helpers.rc和foot helper均不存在。对照[Thunar4.20默认菜单](https://github.com/xfce-mirror/thunar/blob/thunar-4.20.0/plugins/thunar-uca/uca.xml.in)与[exo4.20源码](https://github.com/xfce-mirror/exo/blob/exo-4.20.0/exo/exo-execute.c)，此精简环境走exo直接读取HOME配置、查找终端程序的路径；原配置没有候选终端。证据支持公共桌面默认值缺失，无需修改宿主权限、PRoot、合成器或Thunar程序。

公共TerminalDefaults已接入RootfsManager的安装、已有环境恢复及应用准备，在独立的usr/local/share注册foot标准Xfce helper，并只补系统及HOME缺失的TerminalEmulator=foot。名称同时匹配真实二进制和helper ID，不修改上游包，不为Thunar另写固定命令；系统/用户已有选择、其它首选项、自定义helper和原文件权限保留，拒绝链接重定向与过大配置。只补系统配置不能满足当前exo路径，HOME补缺原因及后续完整Xfce兼容见[桌面集成](../../research/runtime/desktop-integration.md#首选终端)。

主机87项rootfs-manager Debug单测、Debug构建和模块边界通过，其中新增7项检查覆盖重复准备、已有选择、其它配置、空值、自定义helper及重定向/大小拒绝。覆盖安装后没有手工补配置，设备自动生成系统/HOME关联与helper；rootfs和持久HOME的目录inode前后保持，无卸载或清数据。

最初验证请求被另一组仪器测试的安装及start/finish instrumentation进程重建打断，另一次服务请求被Android后台启动规则拒绝，均未取得菜单操作结果，不记为产品故障复现。按用户要求等待几分钟，确认无活动仪器测试后，通过正常GUI启动路径打开一个自有Thunar窗口；实际Surface显示测试文件夹，右键选中含中文和空格的子目录，菜单中点击原Open Terminal Here。由该菜单创建的foot实际Surface正常，终端内输入pwd并回车，画面显示当前目录准确等于所选路径；无原首选应用错误，不以窗口枚举或标题代替工作目录验证。额外读取内核proc children接口返回不存在，未据此推断终端失败或继续扩展诊断，最终工作目录依据实际pwd画面。

达到停止线后使用正常Ctrl+D和Ctrl+Q关闭本轮终端与Thunar，收尾Linux窗口0；仅用rmdir移除本轮空测试目录和精确清理自有Debug请求/截图，没有关闭其它应用或改变用户首选项。原始菜单与终端Surface、实际窗口元数据、安装/收尾摘要保存在项目忽略的本轮证据目录；临时上游源码及诊断脚本收尾清理。P6.3-003-I06标已解决，完整Thunar操作与头显体验仍按原任务验收。

## 第三方应用打开浏览器的统一环境入口

2026-10-29，用户报告微信公众号文章选择系统默认浏览器后Firefox标签崩溃，并质疑新应用反复绕过既有修复。首次只读检查保留原微信、文章、Firefox及Zotero窗口：Firefox主进程的父进程确为`xdg-open`，再上层为微信文章辅助程序；实际调用为`/usr/sbin/xdg-open`，不能仅靠PATH前置的新包装入口覆盖。微信、Firefox和Zotero都已继承同一个会话总线地址，本次不是此前缺少共同D-Bus的浏览器复用故障。

当前Firefox157.0.1-4主进程没有五项有效MOZ_DISABLE配置，却有五个变量名带开头双引号、值带结尾双引号的错误环境项。APK生成的标准desktop将环境放在带引号的`env`参数中，GIO按Desktop Entry规范解析时正常；设备xdg-utils1.2.1-2的generic分支却用shell空白切分Exec，不去除这些引号，导致同一desktop在该路径失效。已有公共desktop覆盖因此不等于所有调用方都实际获得了适配；首页GIO修复仅覆盖首页，Codex默认浏览器选择与Zotero会话总线修复各自处理了其它机制，不能继承为本问题通过。

修复位于共享DesktopIntegration的目标程序环境入口：将清单拥有的环境移到版本绑定的可执行启动器，所有主Exec和Action只引用该启动器并保留原argv及占位符；既有GIO和绝对路径xdg-open均消费同一目标配置，不按来源应用名称加例外，不改变用户默认浏览器、Firefox资料、包载荷或保护范围。空调用返回64，不输出环境；真实子程序失败原样返回，参数不交给eval，环境中的空格、单双引号、反斜杠、百分号、美元及反引号保持字面值。包卸载、版本不匹配或清单移除时撤销自身desktop及启动器，拒绝链接重定向和非托管同名文件。该合同覆盖标准desktop启动，不能将同UID程序直接执行其它绝对二进制声称为已强制拦截。

依据[Desktop Exec规范](https://specifications.freedesktop.org/desktop-entry/latest/exec-variables.html)，实现应在传参前撤销引号；设备原`xdg-open`的SHA-256为7d759d54f0d4ce1beeb34ee62c587985b5042374e8de237b0dcb8cd47aa698cf，实际generic分支与该行为存在差异。本轮直接读取设备已安装脚本核对版本，不把在线主干行为代替目标版本；[xdg-open手册](https://man.archlinux.org/man/xdg-open.1.en)亦明确调用结果依赖底层打开器，[GIO启动文档](https://docs.gtk.org/gio/method.AppInfo.launch_uris.html)说明启动回执不能证明被启动程序持续正常运行。

主机78项rootfs测试与模块边界通过，其中9项DesktopIntegration测试覆盖主入口/Action、generic真实exec、字面值、真实失败、空调用、过期撤销及重定向/冲突拒绝。Debug构建成功，APK SHA-256为8cc97d2fdd1317ae23c1ec2b13c141e3386d886c929d658fe3b31067de59bf15，使用当前客户端1.0.51及既有testing供给同签覆盖，dataReset=false；设备APK摘要一致，rootfs/home目录身份与用户mimeapps.list摘要保持。

最终Debug在现有单PRoot中以普通uid1000做一次无窗对照，隔离的临时XDG目录使用同一个固定探针URI与替身目标程序，不写HOME关联、不打开浏览器、不读取文章/聊天或登录链接。原带引号env的desktop经设备`/usr/sbin/xdg-open`得到0项有效及5项畸形环境；新desktop引用实际产品Firefox启动器，经同一xdg-open及GIO分别得到5项有效、0项畸形，URI逐字一致，两侧opener均返回0。这同时证明旧回执0不能代表目标环境正确。

正常应用中心入口重新打开微信；通过原绝对`/usr/sbin/xdg-open`打开公开普通网页补充真实程序检查，只创建一个自有Firefox窗口。实际主进程及子进程五项有效配置齐全、畸形项为0，继承共同会话总线；PixelCopy的2151×1286实际画面显示完整Example Domain网页，非Tab crash reporter，保留既有内部沙箱降级提示，没有增加或隐藏保护选项。图像SHA-256为a8a7a5e8c6b66d947afd259e512534f3f43833b5af1dc83bd3d28b1698a0bed1；公开页在原profile中恢复了已有同站标签，未清除浏览器状态。已请求用户在微信文章中执行原菜单操作，本轮尚未收到该操作结果，不能将公开网页通过写成公众号原故障已解决；两条应用问题均为待验证。

本轮Guest临时XDG目录、替身脚本及主机提取的desktop/xdg脚本已清理，原用户终端和微信保留，未运行完整矩阵、媒体、Cloudflare登录或应用审核。Android Release及G0～G6不在本轮范围；后续只需原文章菜单一次复验，不重复泛用矩阵。

### 调用方旧修复审计与切换默认浏览器回归

2026-10-29，用户要求核对Codex、Zotero此前的浏览器修复是否仍有调用方特判，并验证切换浏览器不重新丢失公共合同。核对两款当前配方、版本锁、共享封装器、rootfs及runtime代码：Codex修订3、Zotero修订1均无浏览器调用源码补丁，没有BROWSER覆盖、按调用方选择Firefox/Chromium或调用方专用xdg-open包装；共享运行代码中的相关名称仅出现在应用图标映射。Codex当时修正的是用户的标准默认关联，并未写进配方形成Chromium强制策略；Zotero的重复调用问题由普通GUI与终端统一共享会话总线处理，旧GTK私有总线已从产品wrapper移除。AppCenterServer协作说明中仍写“独立D-Bus会话”的失效文字已同步为共享会话。

Firefox的既定内部沙箱配置、Chromium的Wayland/ANGLE及既定内部沙箱参数分别属于目标浏览器自身的运行合同，不是Codex、Zotero或微信的打开浏览器特判；本轮不扩大或删除已验证的目标程序运行条件。WebBrowser安装初始化使用同一公共脚本，只补缺并保留有效选择与专用协议；DesktopIntegration也不按浏览器名称选择，消费相同清单中的环境和目标身份。

本轮预算为Debug原安装版本上的Firefox、Chromium各一次冷启动及同窗第二次链接转交，完整矩阵零次，两款串行且最多一个浏览器测试窗口。临时修改普通用户三项标准默认关联，测试后按原字节、权限与SHA精确恢复；不清profile，不提交账号、不测试人机挑战，不触碰其它专用协议。首次夹具将同时出现的其它专项testprobe误计为额外浏览器窗口而停止，默认关联已恢复；这是检查范围错误，不是浏览器失败。修正为按真实浏览器身份筛选后，复用已创建的同一Firefox窗口继续，不重跑冷启动、不操作其它专项窗口。

当前默认HTTP/HTTPS/HTML均为firefox.desktop；真实uid1000无BROWSER覆盖，已接入共享会话总线。设备Codex主ELF、Zotero主ELF及启动脚本、原xdg-open逐项SHA与固定输入一致，未发现任何调用方专用本地命令包装。Firefox经原绝对xdg-open冷启动及第二次转交保持相同窗口/peer，真实2151×1286画面为公开网页，正常关闭。Chromium三项默认切换与xdg解析均正确，第二次调用返回0并保持同一窗口/peer；1712×963截图却全部RGBA=0，不能通过实际网页Gate。该截图SHA-256为c24b5bbbb72b565adc7c514ebf5441269bc78154a54514708e5e6ab4ef784767。正常关闭测试窗并按原字节、权限、SHA恢复默认关联，Guest临时目录已删除。

时序核对见Chromium主窗映射约1.6秒后出现gcr-prompter，主窗在提示窗取得焦点时转tier0、sighted=false，随后没有新的frame_presented；未取得崩溃或配置引号失效证据，不能将全透明直接归为同一浏览器启动故障，也不能仅凭进程名确定密钥环提示的具体操作。本轮据此仅追加一次正常应用中心Chromium启动，最多主窗和其必需提示窗两个，查看提示后停止，不追加参数、不关闭密钥存储保护、不输入或记录口令；该对照用于区分来源路径和目标应用交互条件。

正常应用中心入口同样出现“Choose password for new keyring”，要求用户为Default Keyring创建并确认密码；两输入框当时均为空，提示窗879×360，已查看后删除图片。该对照证实当前Chromium画面检查还需完成普通密钥环初始化，并非只有跨应用路径才失败。已请用户在头显自行设置，密码不得发给Agent；不自动设空密码、不改password-store、不取消保护或另建无资料profile作为修复。主窗及提示窗临时保留供用户完成初始化，原默认Firefox已恢复，后续只在同一窗口确认实页，不继续开窗。当前记录为路由与同实例转交通过、Chromium实页待验，Codex/Zotero原登录按钮及账号认证均未在本轮复验。

本轮设备APK SHA-256为752263f77d3207c30ccbdd5c13b153731ffe05c4275ddbd5b6882eda8199988b，当前客户端1.0.51、Firefox157.0.1-4及Chromium153.0.8010.36-7，未构建、换装或清数据。已删除Guest夹具与临时默认关联备份；应用中心正常入口不依赖本轮临时配置。源代码审计没有发现可删除的调用方浏览器分支，因此本轮没有为声称“清理”而撤回共同会话总线、公共XDG入口或目标浏览器必要运行条件；只清理失效的私有总线说明，并把既有问题记录修正为当前公共责任。Android Release、G0～G6及应用审核结论不变。

## 文件管理粘贴定位与软链接交接

2026-11-01，按用户明确要求仅静态分析、Debug构建和安装，未启动应用、未运行仪器测试或动态功能验证。普通文件菜单移除加入快捷访问；粘贴按实际目的路径高亮全部成功项，刷新后仅在首个新增条目不完全可见时滚动定位；软链接显示名称、括号目标及链接图标，显式打开解析授权内目标，循环、断链或越界如实失败。写入和递归修改仍不跟随链接。

Debug构建与模块边界、TODO及diff静态检查通过；主APK经项目ADB包装器保留数据安装一次，安装摘要与本地固定产物一致：`3034cae2fcef6f2ebec3af57da551b7318f0618feb9ac81c7f16814b8163cf67`。未卸载、未清除rootfs或Linux home，未主动开窗；体验交用户手动确认，问题I27～I29保持处理中，Release及应用审核不在本轮范围。

## 文件管理短暂提示与链接自身删除

2026-11-01，用户复报操作提示常驻、删除SpatialStudioTestCases/temp软链接失败及进入链接后路径被替换。静态定位：上一版只新增链接显示与打开，删除入口和递归预检仍拒绝符号链接；导航回调直接使用解析后的路径。本轮反馈改用既有SDK提示气泡，约1.8秒自动消失，新消息替换旧消息，不抢焦点或接收触摸，长文本有界换行；操作错误不再常驻列表或打开方式对话框。

删除以授权内真实父目录定位末级条目，NOFOLLOW_LINKS属性与安全目录流只移除链接本身；递归删除把链接当叶子，不遍历目标，断链与越界链接亦可仅移除链接。列表与导航保留逻辑路径，进入链接和子目录后不改写为目标路径，返回上级沿逻辑父目录；真实IO仍逐段检查授权目标，复制移动不跟随末级链接，粘贴返回逻辑目的路径保持高亮。

仅静态审查、Debug构建、模块边界、TODO及diff检查；更新了自有夹具测试源码但未运行。通过项目ADB包装器保留数据安装一次，已安装base.apk与固定主APK摘要一致：`1b6867a98ec2d3b17e6e7971c25777b0465da32fcc0d83d420cbf8bdb85afcd3`。未启动应用、未执行用户链接删除、未运行动态测试、仪器测试或smoke，rootfs与Linux home保留；I30～I32交用户手动确认，Release与G0～G6不新增结论。

## 文件管理目录切换条目重叠

2026-11-01，用户保留逐层进入/mnt/shared/Download与返回上级后的叠画现场，并明确只有文件列表条目重叠。仅只读枚举现有文件窗、读取模型及对主窗口做一次PixelCopy：当前目录正确、busy=false、failed=false、无对话框，一个1200×1120主窗口及一个48×80侧栏；窗口自身像素快照当时未捕获叠影。通过项目ADB包装器取得一次1920×1080空间FOV，当前视野未包含文件窗，不能证明空间合成没有叠画；未切换目录或注入输入重现。主机证据在tmp/files-double-ui，设备自有缓存副本已精确移除。

静态定位到所有目录共用同一LazyColumn与animateItem状态，目录整体替换也作为批量增删处理。增加快照listingPath，等待读取时保留旧快照及所属目录，提交新目录时整体替换列表组合、释放旧条目动画层；同目录内增删动效继续保留，并对列表视口显式裁剪。此为列表叠画的针对性修订，不能由正常单帧快照证明是现场唯一根因。

Debug构建、模块边界、TODO与diff静态检查通过；未运行单测或仪器测试。现场取证后按既有只安装约定保留数据安装主Debug一次，已安装base.apk与固定产物SHA-256一致：`ab3cc560df898cdefd933468f4f848f747f8885d7a1a0e53402f5b1b491d0f01`。未主动启动应用、未追加目录切换动态复验，由用户手动确认；I33保持处理中，Release及G0～G6不新增结论。

## 文件管理Delete删除快捷键

2026-11-01，文件管理器的物理键盘与既有全功能键盘非编辑事件共用fileShortcut，无修饰Delete（KEYCODE_FORWARD_DEL）首次按下复用request(delete)，单项、多选及粘贴后高亮项均进入现有确认框；不直接执行删除。忙碌、已有对话框、只读与无选择由原入口拒绝；路径与文件名编辑器保留文字删除，重复按下与抬键不再发起确认。

静态审查、Debug构建、模块边界、TODO及diff检查通过；经项目ADB包装器保留数据安装主Debug一次并核对已安装base.apk，SHA-256为`6a1ad40a328e6bcf64a97b2073812e61eece2fca548c66f0437aea8d1984492d`。按用户既有要求未启动应用、未注入删除或运行动态测试，rootfs和Linux home保留；I34交用户手动确认，Release不在本轮范围。

## 文件管理多选矢量图标修订

2026-11-01，按用户要求替换多选入口与行前选择标记。入口采用双行列表勾选线标；行前使用18×18可见轮廓的圆角方形，未选为空框、选中为实心与真实透明勾形，画布24×24，统一2dp线宽。原始SVG在design-assets/icons，Android VectorDrawable保留相同路径，由SpatialUI Icon着色；入口显示22dp、行标记20dp。整行仍负责Checkbox语义、hover和选择，不创建新的交互控件或修改多选流程。

SVG/XML路径一致性与24×24视口静态检查、Debug构建、模块边界、TODO和diff检查通过；仅通过项目ADB包装器保留数据安装主Debug一次并核对已安装base.apk，SHA-256为`496ed972d30e5df2d89489ffa33d1d3a15e1c74c9c7c0858a6b342aa4d21af22`。未运行动态测试或主动打开窗口，rootfs与Linux home保留；I35交用户手动确认，Release不在范围。

## 文件管理多选取消文案

2026-11-01，多选顶部的“完成/Done”改为“取消/Cancel”，复用原退出并清空选择回调。Debug编译及TODO/diff静态检查通过，项目ADB包装器保留数据安装主Debug一次，已安装摘要与固定APK一致：`f176f136d0fa5ce39ff03ff782d844175b1d2cfc4781e2ee85456fb9133e6b98`；未启动应用或运行动态测试，Release不在范围。

---

[前篇：账户文件、目录与操作菜单（3）](file-3.md) · [后篇：原窗截图、标注与贴图（1）](screenshot.md)
