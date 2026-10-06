# 应用目录、包管理与终端设计

> 当前功能方案；执行任务见 [客户端路线图](../progress/roadmap.md) 和
> [服务器设计](../../AppCenterServer/docs/plan.md)。

## SpatialStudio管理页

主窗口标题为SpatialStudio，首页、应用中心、窗口管理、下载更新四个标签，最右为设置。
顶部标签使用黑色加粗文字，透明背景，选中项以细下划线区分。
首页提供简短介绍；尚未安装环境时可准备运行环境。应用中心客户端是应用供给和安装管理子模块，
不承担主窗口导航、系统OTA或运行时诊断。

应用中心采用左右布局：左侧搜索、全部、办公、图像、影音、工具、社交、开发；右侧卡片/详情。
全部包含可供给应用、内置终端和本机已安装入口，按client-versions清单recommendationOrder
排列；新入口未指定顺序时追加。分类不显示审核状态，终端归开发，即时通讯归社交。
每个供给、内置和本机入口必须至少属于一个具体分类，全部不计入归属；未知分类归工具。
APK清单与desktop身份匹配时，发现与已安装入口使用相同分类。
版本与说明来自本地配置；已装状态按精确desktopId覆盖同入口下载卡，不合并共包的不同入口。
分类导航默认全部；条目为图标加文字的透明小圆角行，选中项显示浅色背景、深色文字和图标。
卡片使用半透明中性底色，操作按钮使用浅色圆角。详情左侧为独立圆形返回栏，右侧顶行
呈现图标、名称、简短描述、分类和主操作；正文依次为简介、非空使用说明、含版本的详细信息、卸载。
简介由各款app.json的description生成，管理员可手动修改。卸载直接执行受保护的包事务，
完成后按desktopId更新当前详情和安装按钮；离线保留说明，不保留失效操作资格。
目录离线时本机已安装软件仍可使用。包事务准备、下载、取消和恢复保持Application级持有，切标签不中断。
事件提示在窗口底部单行覆盖，不挤动页面；启动结果3.5秒、包事务终态4.5秒后自动隐藏，
安装和卸载单次点击执行，取消或恢复操作保留可达。

窗口管理显示全部活跃Linux及Host媒体窗口；关闭发送正常应用关闭意图，强退另需确认。
下载更新为OTA占位“待解锁”。设置只显示文字大小、本机文件访问和应用版本。
设置左侧按常规/文件/关于显示分组标题及功能项，右侧显示选中项；选中状态保留到Activity重建。
文字大小默认中；右侧大150%、中125%、小100%各占一行，重启按钮单独置于下方，说明整体缩放范围和重启生效条件。文件访问显示用途和系统授权状态，
已授权后按行标注设备位置与Linux访问路径：共享存储/mnt/shared、设备文件系统/mnt/android、
外接卷入口/mnt/android/storage。外接入口不代表当前已接入或验证外接卷。
SpatialStudio版本取APK版本，应用中心版本取clientVersion，并用简短文字说明两者含义。

## 来源与身份

内置 foot 是 APK 离线应用，不能作为商店下载项或被商店卸载。
终端默认初始尺寸为1280×800，字体14pt；配置常量随APK内置，由RootfsManager在新安装及
会话启动时写入受管foot.ini，已有rootfs无需重装或下载foot。用户自有系统配置及HOME配置
保留，默认尺寸不作为固定窗口约束，后续resize仍由foot重排。参数依据为
[foot官方配置](https://codeberg.org/dnkl/foot/raw/branch/master/doc/foot.ini.5.scd)。
可安装范围只来自可信项目发布目录；已安装 desktop 和用户手动入口可离线列举。
AppStream 只作说明元数据，不决定安装权限；未配置项目目录时在线安装关闭。
客户端validation默认unverified，管理员确认指定版本及有效适配可用后标记verified。
收录使用当前本地签名目录与HTTPS文件服务；自动功能矩阵、平台Gate及APK发布分别记录。
AUR/yay 为高级终端路径，不能混入正式供给或忽略外部包数据库变化。

appId、desktopId、packageName、LaunchId、WindowId 分开。一个包可有多个 desktop，
一个启动可有多个窗口；包所有权用于卸载，不把删除启动入口等同于删除包。
启动在同一刷新快照内核对精确已安装 desktop，不能用别名或发现项 argv 兜底。

## 文件选择对话框与文件管理器

VS Code的“打开文件夹”使用Electron原生文件/目录选择对话框，属于应用调用的工具包能力，
不能作为独立文件管理器加入预装清单；[Electron接口](https://www.electronjs.org/docs/latest/api/dialog)
与[VS Code调用](https://github.com/microsoft/vscode/blob/main/src/vs/platform/dialogs/electron-main/dialogMainService.ts)
分别说明接口与调用关系。当前设备独立文件管理器只有Thunar 4.20.10-1；安装包含GTK3
1:3.24.52-1，未安装xdg-desktop-portal或Nautilus/Nemo/Dolphin/PCManFM/Caja等其它文件管理器。
该安装状态不证明所有后端行为，也不改变Thunar当前可下载/卸载的供给类型。

imv 5.0.1的上游入口为`imv %F`，用于接收图片参数；应用中心显示禁用的“打开”，
文件管理器的“打开方式”与终端指定图片路径仍可使用。独立打开策略不隐藏desktop关联
或窗口身份，不修改imv可用性审核。全部顺序由recommendationOrder明确维护：Thunar与
Firefox置前，办公和内容应用居中，QQ、Moonlight、Remmina置后。

## 常用终端工具与开发示例

Vim、GCC、SSH、Make等终端shell工具应在应用中心开发栏目中作为仅包管理条目显示，
提供安装和卸载，显示禁用的“打开”按钮；用户在终端或VS Code集成终端中自行使用命令。
GCC对应gcc包，Make对应make，SSH对应openssh，Vim对应vim；状态和版本来自实际pacman
元信息，不依赖desktop或launch profile，Vim的上游desktop也不授予打开动作。
已经随rootfs/overlay安装的工具显示真实已装状态，不能只因预装而归为不可卸载builtin。
卸载遵守完整依赖计划及底座保护，base-devel对gcc/make的依赖须显式处理并说明影响；
安装OpenSSH不自动启动sshd，不删除home或用户配置。

客户端1.0.4的storeOpenPolicies按desktopId与包身份限制应用中心直接打开，Vim已有卡片
显示禁用的“打开”；GCC/Make/SSH没有独立管理卡片。无desktop的仅包管理类型、四款供给
及真实安装/卸载事务仍待P6.1-020与逐款Phase6.3任务完成；不能把禁用按钮等同于全部管理能力。

2026-10-06核对固定rootfs与overlay的pacman元信息：官方rootfs含Vim 9.2.0849-1、
OpenSSH 10.4p1-3及gcc-libs，但无gcc编译器、make、git或base-devel；
项目guest-base通过[scripts/guest-base/build-in-wsl.sh](../../scripts/guest-base/build-in-wsl.sh)
安装base-devel和git。base-devel引入gcc 16.1.1+r12+g301eb08fa2c5-1与make 4.4.1-3。
因此编译器来自项目离线overlay，并非原始镜像或终端程序自动安装。
设备当前签名包事务后的Vim为9.2.1046-1、OpenSSH为10.5p1-1。
一手包组定义：[Arch Linux ARM base-devel](https://archlinuxarm.org/packages/aarch64/base-devel)。

测试源码位于[test-cases/development/c-hello](../../test-cases/development/c-hello/README.md)，
向设备同步后为`/home/spatialdesktop/SpatialStudioTestCases/development/c-hello`。
VS Code打开该目录后可查阅src/include/Makefile；终端执行`make`与`./build/hello`。
源码只有标准C与Make，不依赖扩展、网络、CMake或额外库；智能补全/调试扩展另行安装。
实际编译证据见[设备验证](device-validation-phase6.md#c源码测试项目与工具来源)。

## 整体界面大小与首窗尺寸

设置默认中，提供大150%、中125%、小100%，同时缩放文字、图标、按钮、侧栏和自然窗口。
linux.fontSize存储键保留其它偏好和未知字段；兼容值EXTRA_LARGE读取为LARGE。
公共GuestAppLauncher等待持久设置加载，传递`SPATIAL_UI_SCALE_PERCENT`启动快照，
子进程继承；已运行应用不热改，Office和浏览器应退出全部实例后重新启动，终端也需重开。
保存不改用户HOME、文档格式、Android密度、PICO外框或系统输入法。

无linux.uiScaleRevision的MEDIUM读取为150%，revision=2时MEDIUM为125%；LARGE与
兼容值EXTRA_LARGE均为150%。加载不自动写文件。设置提供“重启应用”，先提醒保存工作，
“确认重启”才执行；保存同步单飞，失败不重启，确认令牌一次性。
StoreController在包维护互斥及supervisor停止准入内取得允许丢弃活跃窗口的原生停止令牌，
暂停新协议派发，结束旧PRoot会话并观察真实退出；finally清理或恢复compositor后才释放
准入。保护中的安装、供给或不明退出仍拒绝；普通停止仍要求无角色，正常close仍保留保存
交互。退出确认后，Host关闭全部登记Linux/媒体窗口并等待销毁，通过Android
`Intent.makeRestartActivityTask`重新建立主窗口，新的DefaultWindowContainer绑定才确认
成功。此处重启Linux运行环境与主窗口，保留Android Application及设置/rootfs/home；
不杀Android进程，不自动重新打开旧应用，不自动重放失败请求。

统一Wayland窗口链从已核对同UID的peer有界读取该标量（最多64KiB，不记录环境正文），
按root保存呈现倍率。geometry/min/max及树布局保持逻辑坐标，Host容器/Surface、渲染
目标、popup/subsurface原点和IME光标锚点转换为物理像素；pointer和触摸滚动按同一比例
逆变换，鼠标滚轮/v120保留单位。恢复沿用窗口快照，真正关闭才清理；缺少该元数据的
底座诊断保持scale1且不套普通首窗策略。

会话最高呈现倍率向上取整为输出整数buffer密度，mode与density同步调整，逻辑桌面
保持1920×1080。支持HiDPI的客户端提供足够像素，1.25/1.5档由2倍buffer采样；
每窗呈现倍率独立，客户端自行选择的低密度buffer按实际细节记录。
GTK3及Chromium实际范围见[整体界面验证](device-validation-phase6.md#整体界面缩放与首窗尺寸上限)。

普通root首次呈现以应用管理中心默认主窗口880×600dp为外沿参考上限。Host从
LAUNCHER定义和实际Spatial density计算像素，扣除中央透明frame，经启动JSON传递
initialWindowMaxWidth/Height内容预算；不在Rust复制Android尺寸常量。当前density2、
每侧12dp frame，对应外沿1760×1200px、内容1712×1152px；frame关闭时预算同步变化。
保留自然长宽比例并向应用发送configure，让内容重新布局。首窗上限不写成
永久max；用户之后可手动放大，parent/modal继续现有嵌入契约。应用最小尺寸或固定窗口
要求优先，超出参考上限时不裁掉控件，不擅自开放固定对话框resize。popup新建及
reposition按root实际可见逻辑区域约束，转换多级parent坐标并执行client声明的
flip/slide/resize，不能沿用虚拟桌面固定范围。

空间窗口大小按PICO正式dp机制声明，渲染和输入再转换为px；不使用全局`wm density`。
距离行为由独立`WorldScale`控制，当前launcher及Linux容器均未覆写系统Automatic。
官方OS6.1资料说明Automatic当前等同Dynamic：远移时增大实际空间尺寸，维持近似恒定
角视场；Fixed才保持世界物理尺寸、随距离改变视角。设计单位dmm是距离无关的角度单位，
系统将面板设计dp转换为dmm，因此不应改用固定米数补偿距离。比较规则为默认dp尺寸、
Spatial density、frame及WorldScale一致，在同一距离和朝向进行头显目视；Android Surface
像素不能证明最终视角或距离补偿。真实推拉行为仍须当前固件头显验证，不能仅据资料认定。
系统预装应用默认尺寸并不统一：浏览器1440×896dp、文件管理器960×600dp；只作对照，
产品初始上限按用户指定的本项目主窗口。相关真机尺寸见[验证](device-validation-phase6.md#整体界面缩放与首窗尺寸上限)。

一手资料（2026-10-06，索引声明OS6.1、项目冻结BOM6.0.0、设备OS6.2）：
[PICO面板单位与动态缩放](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-design_基础_单位.md)、
[PICO窗口声明与WorldScale](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_声明-windowcontainer.md)、
[PICO长度转换](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间数学_长度单位转换.md)。本轮没有新增SDK调用。

一手资料（2026-10-05）：
[GTK3.24.52 Wayland buffer密度](https://github.com/GNOME/gtk/blob/3.24.52/gdk/wayland/gdkwindow-wayland.c)、
[GTK3共享设置](https://docs.gtk.org/gtk3/class.Settings.html)、
[Chromium153 GTK字体比例](https://chromium.googlesource.com/chromium/src/+/153.0.8010.36/ui/gtk/gtk_ui.cc)、
[Chromium153 Wayland窗口比例](https://chromium.googlesource.com/chromium/src/+/153.0.8010.36/ui/ozone/platform/wayland/host/wayland_window.cc)、
[Wayland surface buffer_scale](https://wayland.freedesktop.org/docs/html/apa.html#protocol-spec-wl_surface)。

## 应用与辅助入口

软件包安装状态与应用可见性分别管理；依赖仍由 libalpm 正常安装和维护，不以安装原因
隐藏全部依赖包，也不以供给支持名单限制本地发现。供给固定的共享包
`spatialdesktop-app-entries 2.0.2-1`，随任一下载应用在同一事务中安装并受保护，
应用卸载不移除共享规则。原始 ARM 应用包与签名不修改。

共享包 `spatialdesktop-app-entries 2.0.2-1` 安装16个 `/usr/local/share/applications`
同 ID 的 `NoDisplay=true` 入口和签名审查清单。默认主入口为十个下载入口、内置终端和
独立 TUI 编辑器 Vim；Vim 保持未验证发现项。隐藏范围包含重复 Foot、Foot Client/Server、
Avahi 三浏览器、lstopo、V4L2 两工具、Thunar 设置/批量重命名、关于 Xfce，及当前供给未开放的
LibreOffice Base/Draw/Math/套件启动中心。Base/Draw 是真实应用，批量重命名也可独立运行；
隐藏是当前平台主入口策略，不等于这些软件在通用 Linux 上无法运行。依赖及套件文件保留。

发布构建扫描固定 rootfs、基础 overlay、完整上游依赖包中的所有 applications desktop，
解析包内软链接；每项必须归为公开主入口、明确隐藏入口或上游已隐藏。未分类可见入口
阻断发布；公开项必须有 APK 图标资源。审查结果随共享包签名，不能只审查列举的几个名称。
这是供给审查，不是运行时白名单：未知本地程序仍按实际 desktop 发现，用户 home 同 ID
文件可以覆盖默认规则。pacman 的安装原因仍仅表示包依赖关系，不决定应用卡片资格。

目录同时执行 `NoDisplay`、`Hidden`、当前 SpatialDesktop/PICO 的 `OnlyShowIn/NotShowIn`
及扫描入口的 `TryExec` 存在/执行位；排除入口保留身份，防止低优先级文件重新露出。
已安装策略按精确 desktop 匹配，不把套件内其它入口借用已验证主应用的策略。
APK 为全部供给主入口内置图标；未知本地 desktop 的 `Icon` 保留到快照，支持 guest/home
绝对 PNG/JXL 与用户、hicolor 栅格/pixmaps 有界查找。未提供可解码图标的未知本地应用仍用
通用图形，不因为缺图标删除用户程序；完整 SVG/主题继承不在当前解析范围。

依据：[Desktop Entry 1.5 可见性、Icon、TryExec](https://specifications.freedesktop.org/desktop-entry/latest/recognized-keys.html)、
[目录优先级](https://specifications.freedesktop.org/desktop-entry/latest/file-naming.html)、
[Thunar 批量重命名](https://docs.xfce.org/xfce/thunar/bulk-renamer/start)、
[Vim 官方标识](https://www.vim.org/logos.php)。本轮不提升未知应用的启动兼容或完整 XDG 实现状态。

## 下载与包事务

服务只发签名目录/版本/runtime/profile/HTTPS URL/size/hash，不发命令或脚本。
Host 按应用ID+版本取得签名直链，先读取签名DB生成安装计划，自动只下载所需标准包并校验缓存，支持Range续传。
Guest PackageService 使用固定 file 仓库和 libalpm，与真实基线一起完整求解、验签提交；
不从镜像补缺，不做 partial upgrade，不关闭签名。目录签名不替代包/DB 的 OpenPGP。

Host 与 guest 经 app 私有 Unix socket 使用 [PackageService v5](../../protocol/package-schema/v5.md)，
校验 peer UID、帧/JSON 字节、request/tx/generation/planHash 和完整分页。
准备与确认分离，提交未知只查询原 tx；锁、签名、空间和恢复错误结构化上报。
当前仅DB在准备前预取，标准包在确认后按实际计划下载；精细进度/取消、空间准入和写入中断恢复仍待验。

## 启动与关闭

启动命令、参数、环境和 wrapper 随 APK 发布的版本化 profile 固定。
服务器只声明受支持 profile ID，APK 核对 app/desktop/package/version/runtime/backend。
未知 profile 拒绝，不能接受远端 Exec/env/shell。
已安装 `.desktop` 按 [Desktop Entry 1.5](https://specifications.freedesktop.org/desktop-entry/latest/)
结构化解析 argv，Terminal=true 使用 foot 受控参数，不交给 sh -c。

单 guest session 承载多应用，统一 launcher 管理音频/环境前置，实际 toplevel 进入共同窗口模型。
正常关闭发送客户端 close 意图，允许保存/拒绝；强停、卸载和清 home 为不同操作。
维护使用权和包事务保护覆盖准备到结果收尾，未知 writer 不自动强杀。

## 本机文件与系统授权

本机文件由共享 PRoot 会话统一提供：`/mnt/android` 是 Android 根目录视图，
`/mnt/shared` 软链接到 `/mnt/android/sdcard`；在 Thunar 地址栏输入该路径即可进入。
映射为同一批真实文件，不维护副本；其它卷在 `/mnt/android/storage` 中按实际挂载访问。
Linux `/` 和 home 保留自己的系统/配置/文档，不用 Android 系统树替换 Arch rootfs。
设置“本机文件访问”进入系统授权；授权从 `Environment.isExternalStorageManager()`
读取，Activity 返回时刷新，不把“打开过设置”或持久化偏好当作已授权。
同签名覆盖安装保留系统授权；卸载换签须重建 Linux 环境并重新授权。

`MANAGE_EXTERNAL_STORAGE` 扩展共享存储直接路径权限，不开放其它应用私有数据或系统写权限。
撤销后 APK 自身仍可能创建/访问自己拥有的共享文件；所有 guest 共享真实 APK UID，
假 root/guest UID 1000 不构成 Android 安全边界。普通文件管理器的额外系统特权或
SAF/cloud-only provider 不因目录映射自动获得；USB卷、权限变化期间已打开FD/正在写入
的恢复须分别验收。Android共享存储不承诺Linux chmod/chown/硬链接语义。
2026-10-05 核对 [Android 所有文件访问](https://developer.android.com/training/data-storage/manage-all-files)
及 [PRoot bind](https://proot-me.github.io/)，Android16/目标固件产品UID证据见
[Phase 6 真机验证](device-validation-phase6.md)。

## 上游依据与验证

[pacman](https://man.archlinux.org/man/pacman.8.en)、
[pacman.conf](https://man.archlinux.org/man/pacman.conf.5.en)、
[libalpm callbacks](https://man.archlinux.org/man/libalpm_cb.3.en) 约束事务与签名，
[foot](https://codeberg.org/dnkl/foot) 提供原生 Wayland 终端。
当前候选与设备结果见 [应用中心验证](appcenter-direct-links-validation-20261004.md)；
它只证明安装管理，不证明编辑保存、头显、完整故障和 Release。

## 运行窗口名称

显示身份独立于包安装原因和应用中心可见列表。当前Wayland peer提供app_id/title/pid；
目录命名快照包含有效NoDisplay条目及用户desktop配置。精确app_id/desktopId优先，
有效的直接受监管启动可提供指定名称（Terminal=true的Vim保留指定名称）；唯一Exec/TryExec
可执行文件匹配为补充，歧义不任选。没有目录身份时采用窗口标题；无标题再采用进程basename。
不沿终端进程树继承名称，只对受管PRoot loader读取cmdline的argv[0]，不读取后续参数/env，不将展示身份用于parent/关闭/权限判断。

共享注册表保存applicationName/title/nameSource/peerPid，Android/PICO Activity观察同一快照，
将“应用名 · 窗口标题”绑定到Activity title和TaskDescription label。标题清除控制字符并限制长度；
晚到app_id与标题通过同一JNI元数据回调，250ms合并有尾更新。迟到IO结果须匹配当前窗口元数据。
Swan OS6.2的独立Task及动态label已验证；导航栏最终光学显示与Release仍由头显验收。

## Android 文件剪贴板与文字桥

Android→Linux仅同步已携带的inline文字，UTF-8上限64KiB，长度检查先于正文复制。URI/Intent-only
不做coerceToText，不自动读取文件提供者或转换路径，保留系统剪贴板；文件使用既有授权与标准拖放。
窗口获得焦点或点击时不进行文件I/O，以免大文件文本转换耗尽堆并阻塞全部Activity输入。真实ANR
及修复范围见[Phase 6](device-validation-phase6.md#文件剪贴板触发的-anr)。
