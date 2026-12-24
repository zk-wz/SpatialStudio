# QQ、Discord、Postman 与共享字体（1）

[微信、通信与远程连接](README.md)

## QQ Linux 安装验证

2026-10-14，目标PICO Swan B3110、Android 16/API 36、PICO OS 6.2.0、Arch ARM rootfs 20260815，使用Debug客户端1.0.28与本地testing签名发布`qq-nosandbox-20261013-r2`。QQ为Guest Linux应用，应用中心归社交；当前安装`linuxqq 5:3.2.34_53644-3`，入口`qq-wayland-unsandboxed-v4`，审核仍为unverified，等待管理员确认当前版本的登录后使用。

### 来源、供给与安装

[AUR linuxqq固定配方](https://raw.githubusercontent.com/archlinux/aur/986e89bfd4e1b1f969c1f0097696c5657e1b00e9/PKGBUILD)封装[腾讯ARM64 Debian二进制](https://qqdl.gtimg.cn/qqfile/QQNT/9.9.36/beta/9ee04bef/linuxqq_3.2.34-53644_arm64.deb)，厂商版本3.2.34-53644、渠道vendor-beta；不修改或编译QQ源码。厂商Deb为207538924字节，SHA-256为`181b895cb573548e396e54bb0548cca92ffdc1b1a4b018fa4551bb062385fdca`，SHA-512与所选AUR锁值一致，未取得腾讯独立签名。主程序`/opt/QQ/qq`为AArch64 ELF，SHA-256为`082bbf35eba9d6d348ed83b042c3bcefca2e9a772495b88fead57ef58a941da6`；许可证为LicenseRef-QQ。

[应用配方](../../../AppCenterServer/apps/linuxqq/app.json)、[版本锁](../../../AppCenterServer/apps/linuxqq/versions/3.2.34-53644-3.json)与[客户端选择](../../../AppCenterServer/apps/client-versions/1.0.28.json)固定程序、依赖和入口。标准包`linuxqq 5:3.2.34_53644-3`为214382720字节，SHA-256为`671924556db4444063c021435de558e6d111935f6317a064fc959c0d275c7536`；项目OpenPGP签名，四个额外Arch依赖`gjs`、`js140`、`libdicom`、`openslide`均使用锁定hash及Arch官方包签名。标准包保留厂商payload、内置库和qq.desktop，添加pacman元信息，不执行Deb维护钩子。

签名发布包含372个固定包、18个应用入口和16个单应用完整依赖合集；`verify-bundles.py`逐项核对公开合集、签名目录、统一仓库数据库与成员后返回`ok`。Debug客户端同签名覆盖安装未清除应用数据，应用中心刷新显示`clientVersion=1.0.28`、`catalogAvailable=true`；QQ签名更新事务返回`Completed`，之后客户端识别本地安装版本为`5:3.2.34_53644-3`。

### 沙箱降级与启动复验

原始保护的`qq-wayland-v2`在Debug客户端1.0.25下两次从应用中心启动均于约0.75秒和0.59秒退出，未创建QQ窗口；会话输出包含`FATAL:sandbox/linux/suid/client/setuid_sandbox_host.cc:166`，要求`/opt/QQ/chrome-sandbox`由真实root持有且权限4755。目标文件实际属于Android应用UID、权限0755，当前普通UID及已验证的PRoot环境没有可用user/PID namespace；改文件模式或fake-root无法建立真实隔离。[Chromium SUID沙箱说明](https://chromium.googlesource.com/chromium/src/+/e93cf0b8/docs/linux_suid_sandbox_development.md)要求root所有权及4755，[Electron沙箱说明](https://www.electronjs.org/docs/latest/tutorial/sandbox/)说明`--no-sandbox`关闭内部进程沙箱。

用户明确接受仅QQ恢复早期无沙箱方案。中间验证确认只加入`--no-sandbox`已消除SUID致命错误，但当时共享`--use-angle=gles`入口报`EGL_NOT_INITIALIZED`且未产生窗口；同一Debug设备上的QQ专用参数对照一次性采用早期组合`--no-sandbox`、`--disable-gpu-sandbox`、`--use-angle=opengles`、`--ignore-gpu-blocklist`后创建640×575窗口并显示登录界面。由于这组图形参数作为组合测试，没有把单个参数认定为唯一原因；共享启动层仍补齐Wayland、ANGLE和禁用Vulkan参数，不对其它应用关闭沙箱或忽略GPU黑名单。

最终版本`qq-wayland-unsandboxed-v4`由应用中心正常入口启动，QQ主进程实收上述四个专用参数和共享Wayland/ANGLE参数；进程持续运行，640×575 Surface有效，PixelCopy在加载后显示完整QQ扫码登录界面。`Command:TimedOut`是启动命令三秒等待到期且程序继续运行，不代表退出；窗口、进程和像素共同证明原来的秒退故障在当前配置下已解决。Android宿主UID/SELinux隔离保留，但QQ内部沙箱已关闭，不将其记为安全隔离已通过。

当前只验证安装更新、正常入口、进程存活及登录窗口实际像素；未采集账号、聊天或文件内容。登录后聊天、文件、音视频、真实GPU加速与性能、长稳、完整窗口矩阵及头显最终合成仍需各自证据，审核保持unverified；Android Release不在本轮范围。包状态可在高级终端用`pacman -Q linuxqq`与`pacman -Qk linuxqq`复核。

## Electron新应用接入

2026-10-13按用户要求接入Discord、Postman、Obsidian、Slack，仅Debug本地testing供给。用户明确接受与Chromium/VS Code同类的内部沙箱关闭配置；当前Android UID下user/PID/mount namespace与真实setuid不可用，复用已有真机证据，不再反复测试保护失败。Electron官方说明其进程沙箱沿用Chromium且--no-sandbox关闭整个内部沙箱；保留Android宿主UID/SELinux，不能视为Linux浏览器内部隔离已实现。

官方Postman12.32.1提供Linux ARM64 tar.gz，Obsidian1.14.4提供ARM64 tar.gz；主程序摘要与e_machine=183已核验。Obsidian包内btime/get-fonts两个.node为e_machine=62，此上游包差异未修改，当前测试笔记库可打开，涉及这两个模块的功能仍未验证。Discord下载页ARM64选项属于Windows，Linux入口未提供已确认ARM64；Slack Linux下载未提供已确认ARM64。用户已明确接受两款使用标注非官方的ARM64 Electron客户端；Discord采用Vesktop1.6.7社区Deb，Slack采用Slacky1.0.0社区ARM64网页封装，原始Deb版本1.0.0-39。两者保留社区程序，不安装x86主程序，不冒充厂商原版。

新tar.gz封装保持原始资源树及锁定主ELF，映射至包内固定usr/lib目录，提供有界结构化命令和desktop，不执行下载脚本或安装脚本；来源URL/hash、主程序hash、包版本和启动profile入配方。固定根映射、越界/重复及外部链接拒绝主机3项通过。使用说明留空，数据清理策略未核实因此不启用。

上游依据：[Postman官方ARM64下载](https://www.postman.com/downloads/)、[Obsidian官方发行](https://github.com/obsidianmd/obsidian-releases/releases/tag/v1.14.4)、[Discord官方平台下载](https://discord.com/download)、[Slack Linux下载](https://slack.com/downloads/linux)、[Electron进程沙箱](https://www.electronjs.org/docs/latest/tutorial/sandbox)。本轮只做每款一次顺序正常入口检查，最大一个自建测试窗口，确认实际Surface及启动页后关闭自建窗口；明确失败先定位，不进行完整窗口矩阵，不清用户数据或登录。APK Release与账号功能验收不在本轮。

社区来源：[Vesktop1.6.7](https://github.com/Vencord/Vesktop/releases/tag/v1.6.7)、[Slacky1.0.0](https://github.com/andirsun/Slacky/releases/tag/v1.0.0)。两款主ELF已核对e_machine=183及固定摘要，GPL-3.0-only/MIT许可随配方保留；应用中心标题分别为Discord、Slack，简介使用正式产品描述，详情简介下以独立的柔和红色文字标示“该应用为社区客户端”。Slacky仍为网页封装，来源记录在配方元数据而不混入标题或简介。两款采用现有Deb封装，不引入自建浏览器或新的通用Electron运行时。

当前供给electron-apps-20261013-r3与客户端1.0.25匹配，372个冻结包、16个完整合集、18个下载入口。verify-bundles检查签名目录、合集大小/hash、成员表、gzip CRC及统一DB通过，合计9667338022字节；服务器129项、客户端目录/模块边界、app与package-manager单元测试及Debug assembleDebug通过。同签名Debug APK覆盖安装成功，未卸载、未触发数据重置，原有安装记录及登录资料保留。四款应用的商店简介已按正式产品文案核对；真机目录报告Discord/Slack正式名称，图标审计确认Discord、Obsidian、Postman、Slack及新绘制的SpatialStudio播放器均由APK图标资源解码，其中播放器图标为独立原创资源，不再复用mpv。未生成或安装Android Release。

首次从旧版同时升级Vesktop和Slacky时，目标Vesktop合集已完整下载但安装前失败；计划还含Slacky升级，而原校验器仅接受同目录已缓存的其它应用合集。package-manager现于提交前按签名安装回执补齐计划涉及的其它应用完整合集，仍校验目录版本、大小、SHA和成员一致性；主机测试覆盖双应用升级、损坏缓存修复和错误签名回执拒绝。最终Debug从Vesktop更新入口完成同一签名事务，Vesktop1.6.7-2、Slacky1.0.0-2均已安装。两款升级后各从应用中心正常入口打开一次，实际Surface有效且PixelCopy有非单色像素；自建测试窗口逐一关闭。调试同步启动回执仍为Command:TimedOut，不能据此否定实际出图。社区客户端提示的排版由Compose实现并经客户端测试覆盖字段流转，头显颜色与最终合成仍由用户目视验收；账号功能未在本轮读取或验证。

正常入口顺序验证，每款一次安装和打开，最大两个实际Surface：Vesktop关闭首窗后后台再次弹出窗口，与Slacky检查短暂重叠；已按精确窗口ID关闭本轮全部测试窗口。Postman真实Surface显示登录页，点击“Continue without an account”后显示轻量API Client的GET请求编辑界面；Obsidian真实Surface显示中文首次启动页，点击“快速开始”后产生测试Obsidian Vault并显示欢迎笔记及关系图；Vesktop首次设置完成后先显示ERR_CONNECTION_RESET，session output显示https://discord.com/app连接重置，同一进程随后自行显示Discord中文登录页；Slacky真实Surface显示Slack中文工作区登录页。四次调试open同步回执均为Command:TimedOut，但各自创建了有效Surface且实际画面可见，不能把此回执单独判为启动失败。首次Discord连接重置原因未定位，未改网络或应用；账号登录、Postman实际请求、Obsidian扩展与两个x86模块、Discord聊天/语音、Slack消息/通知及头显最终合成均未验证。四款测试窗口关闭后无Surface；稍后另有Thunar窗口出现，未干预。Debug登录资料及Linux文件未主动清理。

| 层级 | 当前处理 | 依据 |
|---|---|---|
| 宿主限制 | 保留现有Android网络与隔离，不作设备控制修改 | 四款主程序均有实际Surface，Discord后续可加载登录页 |
| PRoot | 暂不改 | 未取得可归因于PRoot的失败系统调用 |
| Linux公共环境 | 暂不改 | Postman与Slacky在线页面可见，Discord自行恢复 |
| 共享平台 | 记录调试启动回执超时，按实际窗口判断启动 | 四次回执超时但窗口均显示，原因为未定位 |
| 应用自身 | Vesktop暂不改；登录后功能由用户验证 | 首次连接重置后同进程加载登录页 |

## Discord部分表情显示为空框

2026-10-15用户报告部分图标呈长方形空框，而相似图标在其它位置正常。本轮仅诊断当前已打开的Discord（Vesktop1.6.7-2）Debug窗口，不安装、不重启、不改变字体或启动参数；完整矩阵0次，新建图形窗口0个。一次PixelCopy取得2045×1148实际Surface，频道名及窗口内标题的部分Unicode表情为空框，铃铛、普通按钮图标、消息反应的彩色表情和图片正常；无整窗几何错位、分块花屏或裁切迹象。截图SHA-256为`57b9e2117cd5f53d899531eb72b49c0b4b265d8b18097cfb366bf7f2edcb390b`，不保留截图、频道名、用户资料或消息正文。

同一PRoot会话通过既有普通应用启动入口运行一次无窗口只读检查，实际UID1000；未读取Discord账户配置或聊天数据。Fontconfig2:2.18.3-2、DejaVu2.37+18+g9b5d1b2f-8、文泉驿0.2.0_beta-12已安装，另有Adwaita及Liberation字体。`fc-list :charset=<十六进制码点> --format='%{family}\n'`枚举全部注册字体，不以fc-match返回了某个字体就认定其包含字形。

| 字符 | 全部注册字体的覆盖结果 | 对照意义 |
|---|---|---|
| 📢 U+1F4E2 | 无 | 现场标题同字符为空框 |
| 👍 U+1F44D、💻 U+1F4BB、区域指示符 U+1F1E8 | 均无 | 当前字体覆盖存在公共缺口 |
| 🔔 U+1F514 | Adwaita Mono | 现场频道中的铃铛可以显示 |
| 😀 U+1F600 | DejaVu Sans | 部分普通字体包含少量表情 |
| ✔ U+2714 | 多个普通字体 | 符号支持随字形而异 |

`fc-list`无任何Emoji专用字体，`pacman -Q noto-fonts-emoji`确认该包未安装；`fc-match emoji`与sans-serif均回退到文泉驿微黑，不能提供上述缺失字形。`/etc/fonts/conf.d`已有34条标准规则，与此前VS Code缺失规则的故障不同。公共底座的`scripts/guest-base/build-in-wsl.sh`默认包清单只有DejaVu与文泉驿两项字体，未声明Emoji字体，和设备现状一致。Android字体不会因宿主能显示某表情而自动成为Guest Fontconfig的字体输入。

已确认的事实是字体供给缺口及现场缺字符号相符；最有依据的根因是文字位置缺少Emoji回退字体。消息反应中的彩色表情能显示，与Discord在这些位置使用独立图片资源的机制一致；本轮未附加渲染器调试器读取DOM，因此不把截图内每个正常表情都断言为已核验的img节点。没有证据表明SpatialStudio不支持该类图标或GPU拷贝遗漏特定字符；首次诊断未实施修复，随后补齐字体后的正常入口因果复验已通过，见下节。

Chromium的[Linux表情回退实现说明](https://chromium.googlesource.com/chromium/src.git/+/671511b00e2d6c374a3079c1c379d2d0dfad32fe%5E%21/)明确通过Fontconfig寻找可用Emoji字体，并警告将Emoji字体全局置顶可能改变数字等普通文字；[Noto Emoji官方说明](https://raw.githubusercontent.com/googlefonts/noto-emoji/main/README.md)提供Unicode彩色表情字体及Linux支持说明。建议在共享Linux字体供给补齐固定版本、签名及许可的Emoji字体，保留标准字体回退规则；同时处理存量环境升级和新环境底座，避免给Discord单独替换字符、覆盖CSS或禁用GPU。本轮未生成字体包、未部署此建议，也未证明所有彩色字体格式或所有应用都可用。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：保持现有权限和显示接口 | 当前Surface能显示文字、图标及彩色图片 |
| PRoot | 不改：不增加字符或应用特判 | 同UID字体枚举正常返回，缺少实际字形 |
| Linux公共环境 | 修复：共享字体供给补齐Emoji字体 | 无专用字体，多个缺字符号覆盖为空 |
| 共享平台 | 不改：当前不调整窗口或GPU链路 | 现象与缺字覆盖相符，无传输损坏证据 |
| 应用自身 | 不改：保留当前页面与入口 | 尚无应用资源或文字内容错误证据 |

已达到本轮分析停止线，用户窗口保持打开；设备临时脚本、传输文件和只读检查结果已精确删除，本地截图及含窗口标题的JSON已删除，只保留无用户正文的字体枚举和尺寸/hash摘要。初次诊断未清用户数据、未做字体补齐前后对照；后续修复与复验见下节，头显最终合成和Android Release仍不在本轮范围。

## 共享Emoji字体自动供给与复验

2026-10-15用户要求环境初始化自动获得Emoji字体。实现沿用APK离线基础环境供给：构建阶段自动下载并校验固定版本字体，设备新rootfs安装时写入，已有环境每次会话启动前检查并补齐；设备首次使用无需联网请求字体。独立APK管理目录不受旧冻结overlay覆盖，也不改pacman包拥有的字体文件或ALPM数据库，因此保留当前应用合集与签名基线，未重签或覆盖历史供给。

来源为Google官方[Noto Emoji v2.051](https://github.com/googlefonts/noto-emoji/releases/tag/v2.051)，commit`8998f5dd683424a73e2314a8c1f1e359c19e8742`，OFL-1.1；固定输入见`scripts/fonts/noto-color-emoji.json`。`NotoColorEmoji.ttf`为10673480字节，SHA-256为`72a635cb3d2f3524c51620cdde406b217204e8a6a06c6a096ff8ed4b5fd6e27b`；随附许可4301字节，SHA-256为`6a73f9541c2de74158c0e7cf6b0a58ef774f5a780bf191f2d7ec9cc53efe2bf2`。原始官方字体不做子集化、字形修改或格式转换。

Gradle preBuild调用`scripts/fetch-shared-fonts-linux.sh`及`scripts/fonts/prepare.py`，校验缓存或下载文件的固定大小和摘要后原子发布APK资源；有界重试三次，失败阻止构建。资源与许可一起进入APK。RootfsManager在新安装的provision中调用SharedFontProvisioner，RuntimeSupervisor在启动已有PRoot前调用同一实现，由app组合根注入资源流；目标为`/usr/local/share/fonts/spatialstudio/NotoColorEmoji.ttf`及同目录`LICENSE.txt`。目录及目标文件拒绝符号链接，资源大小和摘要再校验，同目录临时文件fsync后原子替换；已匹配文件不重写，失败清理临时文件并保持旧文件，安装或会话不会伪报成功。会话下次启动可重试，不另建PRoot、后台下载服务或应用名称特判。

保留34条标准Fontconfig规则；没有把彩色字体全局强制置顶，没有改中文、英文、等宽字体、用户CSS或Discord启动参数。字体以共享资源供所有使用标准字体回退的Linux应用发现；不保证应用内置字体引擎、全部组合序列或未来新增字符都自动可用。

主机RootfsManager与字体供给共48项、RuntimeSupervisor84项测试通过，合计132项；新增检查覆盖首次安装在READY前执行供给、已有目录补齐与幂等、错误摘要保留旧文件并重试、目标/祖先链接拒绝及清单路径越界。Debug构建和模块边界检查通过；新rootfs首次安装路径由FakeExtractor单测覆盖，本轮未清设备数据重装整个rootfs。

最终Debug APK SHA-256为`fd856f71a837d58a924dc3664b5c39e2e1b3f90d011f5ba7756d7366e7b05527`，同签名覆盖安装成功，未卸载、dataReset=false，rootfs20260815、Linux home、Discord登录及原频道保留。应用中心clientVersion1.0.38与`deepseek-harness-20261015-r3`供给保持。通过实际应用中心打开Vesktop1.6.7-2一个窗口，启动前共享供给已自动完成；设备目标字体摘要与最终APK资源及上游锁一致。

普通UID1000复查`fc-list`，此前缺失的U+1F4E2、U+1F44D、U+1F4BB、U+1F1E8均有Noto Color Emoji覆盖；U+1F514、U+1F600、U+2714也有该字体覆盖，原有字体仍可枚举。`fc-match emoji`返回Noto Color Emoji，无需专属配置或额外手工执行fc-cache。最终2045×1148实际Surface中原先空框的公告喇叭、电脑及多个频道分类表情恢复为彩色，铃铛、普通图标、中文和布局正常；截图SHA-256为`88d4bfc12e12a638d8086491a97c376ef70cbe5c3461f775fc29f8f41e9d537d`。字体补齐前后的同版本应用画面与覆盖差异完成因果复验，`P6.3-029-I03`标已解决；不改变应用整体审核状态。

本轮只进行一次最终Debug部署和正常入口图形复验，完整窗口/GPU矩阵0次；初始化网络独立性由资源内置与实现路径证明，未额外断网重装设备。窗口保留打开；设备两次无窗口字体检查脚本、传输文件和结果，以及本地包含频道内容的截图、裁片和窗口快照均已精确删除，只保留字体、版本、尺寸与摘要等无用户正文记录。头显最终合成、全部Emoji、语音功能及Android Release不在验证范围。

## Postman卸载后的目录与下载连接恢复

2026-10-16，用户反馈在应用中心普通卸载Postman后条目消失，无法重新下载。设备为既有Debug客户端清单1.0.38，供给deepseek-harness-20261015-r3，Postman包12.32.1-1及原启动配置未变；本轮不构建或安装APK，不清除应用数据，Android Release与应用功能审核不在范围。

故障时设备USB reverse为空，本地目录服务健康检查失败。实际客户端刷新得到catalogAvailable=false、discoverCount=0、installedCount=22，Postman不在已安装列表；APK仍登记Postman，已签服务目录包含21个下载入口及Postman精确身份。共享目录不可达时，客户端仅保留本地已安装入口；因此普通卸载后该入口不再显示，不能据此判断应用下架或不允许下载。未证明本次连接丢失由卸载触发，USB/ADB重连与开发机进程停止的具体时间未取证。

恢复本地目录服务并通过既有device.py建立配置中的USB reverse及Windows回环relay后，客户端真实刷新catalogAvailable=true、discoverCount=21，精确集合与1.0.38客户端清单一致；全部列表恢复21个下载入口及内置播放器。Postman恢复为DOWNLOAD来源、installed=false、action=INSTALL。文件服务冷启动需读取历史471个合集共267.66GiB计算hash，管理脚本45秒健康等待先于实际监听结束，不能将该脚本的超时独自判为文件进程退出；等待原进程完成，不反复重启。

本轮预算为一次故障状态检查、一次恢复刷新及一次Postman重装，零Linux测试窗口，不重跑完整矩阵；达到下载/安装及入口恢复证据后停止。底层建议：该故障属于开发供给服务与连接，暂无PRoot、Linux公共环境或应用补丁依据；保留签名、TLS及目录唯一安装来源，使用现有服务和设备配置入口恢复。

复现与恢复入口（从项目根目录执行）：

```bash
python3 AppCenterServer/scripts/service.py start
python3 AppCenterServer/scripts/device.py
python3 AppCenterServer/scripts/service.py status
```

文件服务完成冷启动后，双服务健康检查通过。对当前全部19个完整合集逐个执行验证证书的HTTPS HEAD，均返回200，Content-Length及ETag分别匹配签名目录的size与sha256，并声明Range支持；这些合集覆盖21个下载入口。通过现有Debug入口调用产品StoreController.requestInstall一次重装Postman，文件服务实际传输676537704字节，与Postman签名合集大小完全相等；签名包事务Completed、error=null、reindexFailed=false，刷新后installed=true、action=OPEN、discoverCount=21、installedCount=23。原故障的目录/下载/安装范围已解决，未打开Linux测试窗口、未清除个人资料；账号、请求工作流与头显体验仍未复验，不授予应用审核完成。

本次仅恢复现有本地开发供给，不修改客户端或服务代码，不切换目录或制品版本。开发机服务与USB/ADB转发仍为当前来源的必要条件；断开后按上述入口恢复，不能把本次恢复描述为已部署独立远端服务。TODO结构校验通过；临时证据与检查脚本位于项目忽略的tmp，设备端调试回执已由公共入口取回并删除。

---

[前篇：公共驱动修订、字体与缩放](fix.md) · [后篇：QQ、Discord、Postman 与共享字体（2）](clients-2.md)
