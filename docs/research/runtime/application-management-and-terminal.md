# 应用目录、包管理与终端设计

[运行时与平台兼容](README.md)

> 当前入口以[桌面指南](../../guides/desktop/README.md)、[应用中心](../../guides/APP-CENTER.md)和 [SRT 会话约定](../../engineering/runtime/SESSION.md)为准。下列带日期的工具版本、平台资料与设备结果只描述当次核对。

## SpatialStudio管理页

共享空间的主窗口提供首页、应用中心、窗口管理和设置。首次启动按[账户引导](../../design/platform/GUEST-IDENTITY.md#首次使用)完成环境准备。首页可启动应用、打开文件或带着现有窗口进入沉浸空间；沉浸空间通过导航球访问独立功能窗口，不再创建第二个首页。

应用中心的分类、搜索和已安装筛选共同作用于列表。「全部」汇总可下载入口、显式注册的内置应用和仅打开的本地入口。终端归开发，在首页可用，也列在「全部」末尾。未收录但有效的本地 desktop 只在「其他应用」出现，不因名称、安装方法、同包关系或预装状态取得官方身份。

版本与说明来自官方配方；已装状态按精确desktopId及包身份覆盖同入口下载卡，不合并共包不同入口。未知本地应用不套用官方文案、图标或动作策略；本地desktop和用户覆盖保持可发现，Hidden/NoDisplay仍遵守上游语义。

详情页展示应用、简介、非空使用说明、版本和当前允许的操作。安装前先处理[最低环境与组件版本](../../design/platform/APP-CENTER-INSTALL-REQUIREMENTS.md)。卸载需用户确认，取消不创建任务。结果按入口和包身份刷新，不承诺普通卸载必然删除或保留应用自己的所有数据。切换页面不会中断正在准备、下载或提交的任务。

两种空间都从应用中心列表顶部的「检查更新」获取[目录更新](../../design/platform/APP-CENTER-OTA.md)，这不会自动替换已安装软件。通用环境更新在「设置 → 关于」继续，「高级」说明从同一页进入。窗口管理用于找回窗口和后台应用，正常关闭与强制退出分开。

## 来源与身份

终端是内置入口，`foot` 和 terminfo 由初始环境提供，不作为应用中心的下载或卸载项。受管配置在首次准备与会话启动时补齐，保留用户已有配置。初始尺寸不限制后续 resize，内容由 foot 重排。见 [foot 配置](https://codeberg.org/dnkl/foot/raw/branch/master/doc/foot.ini.5.scd)。

应用是否可供下载取决于已应用的目录和客户端能力，AppStream 只提供说明元数据。已安装软件和用户自建入口可离线列举。`verified` 只适用于管理员确认过的版本和适配；自动矩阵、平台验收和 APK 发布状态另记。AUR 和 yay 属于终端用户路径，不能把它们当作受管供给来源。

appId、desktopId、packageName、LaunchId、WindowId 分开。一个包可有多个 desktop，
一个启动可有多个窗口；包所有权用于卸载，不把删除启动入口等同于删除包。
启动在同一刷新快照内核对精确已安装 desktop，不能用别名或发现项 argv 兜底。

## 文件选择对话框与文件管理器

VS Code 的「打开文件夹」调用 [Electron 对话框](https://www.electronjs.org/docs/latest/api/dialog)，参见 [VS Code 的调用](https://github.com/microsoft/vscode/blob/main/src/vs/platform/dialogs/electron-main/dialogMainService.ts)。应用内的文件选择对话框不是一款独立文件管理器。工作台默认使用[内置文件组件](../apps/shared-file-manager.md)，系统截图、播放器和文件管理器共用它。Thunar 可选下载，已有用户关联保留。

早期设备记录：当时单独安装的文件管理器为 Thunar 4.20.10-1，含 GTK3 1:3.24.52-1，未安装 xdg-desktop-portal、Nautilus、Nemo、Dolphin、PCManFM 或 Caja。该快照不证明其他版本的安装状态或全部工具包后端行为。

imv 可从应用中心直接打开，文件关联仍使用上游 `imv %F`。应用中心的打开策略、文件关联和窗口显示身份分别配置。

## 常用终端工具与开发示例

Vim、GCC、SSH、Make等终端命令由rootfs/guest-base提供，用户在终端自行管理，不作为应用中心的下载或仅包管理条目；不为其编写专门展示、分类、图标或禁用打开规则。未被官方供给收录的有效本地desktop入口统一归“其他应用”，由实际desktop解析启动，不借用同包其它入口的分类或审核。

2026-10-06核对固定rootfs与overlay的pacman元信息：官方rootfs含Vim 9.2.0849-1、
OpenSSH 10.4p1-3及gcc-libs，但无gcc编译器、make、git或base-devel；
项目guest-base通过[scripts/guest-base/build-in-wsl.sh](../../../scripts/guest-base/build-in-wsl.sh)
安装base-devel和git。base-devel引入gcc 16.1.1+r12+g301eb08fa2c5-1与make 4.4.1-3。
因此编译器来自项目离线overlay，并非原始镜像或终端程序自动安装。
设备当前签名包事务后的Vim为9.2.1046-1、OpenSSH为10.5p1-1。
一手包组定义：[Arch Linux ARM base-devel](https://archlinuxarm.org/packages/aarch64/base-devel)。

[C 示例](../../../test-cases/development/c-hello/README.md)同步到当前普通账户的 `$HOME/SpatialStudioTestCases/development/c-hello`。用 VS Code 打开该目录，在终端运行 `make` 和 `./build/hello`。示例只依赖标准 C 与 Make，不需要网络或扩展；调试和补全扩展另装。实际编译范围见[设备验证](../../evidence/development/vscode.md#c源码测试项目与工具来源)。

## 整体界面大小与首窗尺寸

设置默认中，提供大150%、中125%、小100%，同时缩放文字、图标、按钮、侧栏和自然窗口。
linux.fontSize只读取当前三档，保存时保留其它偏好和未知字段。
公共GuestAppLauncher等待持久设置加载，传递`SPATIAL_UI_SCALE_PERCENT`启动快照，
子进程继承；已运行应用不热改，Office和浏览器应退出全部实例后重新启动，终端也需重开。
保存不改用户HOME、文档格式、Android密度、PICO外框或系统输入法。

加载偏好不自动改写文件。选择重启时先提醒保存工作，确认后才执行。控制器在包维护互斥和停止准入内暂停协议派发，等待当前 SRT 会话真实退出，清理或恢复合成器后释放准入。仍有受保护的写入、供给或退出状态不明时不能强行重启。普通关闭仍允许保存或取消。确认退出后关闭已登记的 Linux 和媒体窗口，重建主窗口；新容器绑定才表示重启完成。保留 Android Application、设置、rootfs 与 home，不自动重开应用或重放失败请求。

统一Wayland窗口链从已核对同UID的peer有界读取该标量（最多64KiB，不记录环境正文），
按root保存呈现倍率。geometry/min/max及树布局保持逻辑坐标，Host容器/Surface、渲染
目标、popup/subsurface原点和IME光标锚点转换为物理像素；pointer和触摸滚动按同一比例
逆变换，鼠标滚轮/v120保留单位。恢复沿用窗口快照，真正关闭才清理；缺少该元数据的
底座诊断保持scale1且不套普通首窗策略。

会话最高呈现倍率向上取整为输出整数buffer密度，mode与density同步调整，逻辑桌面
保持1920×1080。支持HiDPI的客户端提供足够像素，1.25/1.5档由2倍buffer采样；
每窗呈现倍率独立，客户端自行选择的低密度buffer按实际细节记录。
GTK3及Chromium实际范围见[整体界面验证](../../evidence/home/windows-2.md#整体界面缩放与首窗尺寸上限)。

普通root首次呈现的外沿上限以小档880×600dp为基准，中125%为1100×750dp，
大150%为1320×900dp；管理主窗口默认880×600dp，独立可调范围780×480～1920×1080dp。Host从LAUNCHER定义和实际
Spatial density计算小档内容预算，经启动JSON传递initialWindowMaxWidth/Height及
initialWindowTransparentEdgePx单侧frame；不在Rust复制Android尺寸常量。Native先按
窗口倍率放大外沿，再扣除固定frame。当前density2、每侧12dp frame，对应三档外沿
1760×1200/2200×1500/2640×1800px、内容1712×1152/2152×1452/2592×1752px；
frame关闭时内容预算等于外沿上限。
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
产品初始上限以用户指定的小档尺寸为基准，随中、大档倍率放大。相关真机尺寸见[验证](../../evidence/home/windows-2.md#整体界面缩放与首窗尺寸上限)。

一手资料（2026-10-06，索引声明OS6.1、项目冻结BOM6.0.0、设备OS6.2）：
[PICO面板单位与动态缩放](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-design_基础_单位.md)、
[PICO窗口声明与WorldScale](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_声明-windowcontainer.md)、
[PICO长度转换](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间数学_长度单位转换.md)。2026-10-07复核[PICO运行时窗口尺寸](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_调整-windowcontainer-的尺寸与材质背景.md)：resizeCurrentWindowContainer参数为px，沿用既有接口；官方索引仍声明OS6.1，SDK页面当前6.1.9，项目BOM6.0.0未升级。

一手资料（2026-10-05）：
[GTK3.24.52 Wayland buffer密度](https://github.com/GNOME/gtk/blob/3.24.52/gdk/wayland/gdkwindow-wayland.c)、
[GTK3共享设置](https://docs.gtk.org/gtk3/class.Settings.html)、
[Chromium153 GTK字体比例](https://chromium.googlesource.com/chromium/src/+/153.0.8010.36/ui/gtk/gtk_ui.cc)、
[Chromium153 Wayland窗口比例](https://chromium.googlesource.com/chromium/src/+/153.0.8010.36/ui/ozone/platform/wayland/host/wayland_window.cc)、
[Wayland surface buffer_scale](https://wayland.freedesktop.org/docs/html/apa.html#protocol-spec-wl_surface)。

## 应用与辅助入口

软件包安装状态与应用可见性分别管理；依赖由libalpm正常维护，不以pacman安装原因推断官方收录。共享入口包由当前客户端版本清单固定版本，随下载应用安装并受保护，应用卸载不移除共享规则，原始ARM包与签名保持。

共享包在/usr/local/share/applications提供明确辅助/重复入口的同ID NoDisplay覆盖。隐藏范围包含重复Foot、Avahi浏览器、lstopo、V4L2工具、Thunar设置/批量重命名、关于Xfce及未开放的LibreOffice入口，具体成员以清单为准；这些软件的依赖和套件文件保留。Vim没有专门显示或隐藏规则，其有效原始desktop作为本地应用归其他应用。

发布构建扫描固定rootfs、基础overlay和全部上游依赖的applications desktop，解析包内软链接并记录角色：官方/内置主入口、明确隐藏辅助入口、上游隐藏入口、未收录本地应用。只有官方/内置主入口要求APK图标；未匹配的有效入口记录为local-application，不自动升为官方供给，也不要求为它添加名单。审查数据变更须按配方更新 `entryPolicy.version`，不覆盖已发布的同版本制品。入口审核不是安装包签名。

目录同时执行 `NoDisplay`、`Hidden`、当前 SpatialDesktop/PICO 的 `OnlyShowIn/NotShowIn`
及扫描入口的 `TryExec` 存在/执行位；排除入口保留身份，防止低优先级文件重新露出。
已安装策略按精确 desktop 匹配，不把套件内其它入口借用已验证主应用的策略。
APK 为全部供给主入口内置图标；未知本地 desktop 的 `Icon` 保留到快照，支持 guest/home
绝对 PNG/JXL 与用户、hicolor 栅格/pixmaps 有界查找。未提供可解码图标的未知本地应用仍用
通用图形，不因为缺图标删除用户程序；完整 SVG/主题继承不在当前解析范围。

依据：[Desktop Entry 1.5 可见性、Icon、TryExec](https://specifications.freedesktop.org/desktop-entry/latest/recognized-keys.html)、
[目录优先级](https://specifications.freedesktop.org/desktop-entry/latest/file-naming.html)、
[Thunar 批量重命名](https://docs.xfce.org/xfce/thunar/bulk-renamer/start)。本轮不提升未知应用的启动兼容或完整 XDG 实现状态。

## 下载与包事务

应用入口、版本和下载信息来自 APK 的初始目录或用户已确认应用的 OTA 目录，不从服务端接收可执行命令。仅 Debug 编译时标记的合集走本地 HTTPS。受管安装取得指定应用版本的**完整依赖合集**，不是先下载数据库再按包请求文件。支持断点续传；复用完整缓存和新下载一样，均要在解包前核对随直链提供的分卷与整包 SHA-256。预期摘要缺失或不一致时没有包事务。

Host 安全解包并准备固定的本地 `file` 仓库。Guest 内的 libalpm 对照已安装状态求解，不从公网镜像补包。内部软件包、安装后的文件和数据库不另设摘要或签名门槛。与 APK 固定的环境补丁摘要、Android 签名及上游软件来源核对的区别见[制品检查规则](../../guides/ARTIFACT-VALIDATION.md)。

[PackageService v5](../../../protocol/package-schema/v5.md) 在应用私有 Unix socket 上校验对端、帧、请求身份及分页。确认前必须取得完整计划，提交时复核事务身份、数据库和升级排除策略。断线后只查原事务。修复闲置锁、中断安装和补写保护规则各有独立条件，不能把不确定的提交当作未执行再提交。

## 启动与关闭

启动命令、参数、环境和 wrapper 随 APK 发布的版本化 profile 固定。
服务器只声明受支持 profile ID，APK 核对 app/desktop/package/version/runtime/backend。
未知 profile 拒绝，不能接受远端 Exec/env/shell。
已安装 `.desktop` 按 [Desktop Entry 1.5](https://specifications.freedesktop.org/desktop-entry/latest/)
结构化解析 argv，Terminal=true 使用 foot 受控参数，不交给 sh -c。

一个 SRT 会话承载多个应用。统一启动器准备音频与环境，真实顶层窗口进入同一个窗口模型。正常关闭向客户端表达关闭意图，允许保存或拒绝；强制退出另需确认。维护使用权和包事务保护覆盖准备到结果收尾，状态不明的写进程不能被当作已退出。

## 本机文件与系统授权

SRT 将 Android 根目录映射到 `/mnt/android`，`/mnt/shared` 是指向 `/mnt/android/sdcard` 的软链接。其他卷按实际挂载从 `/mnt/android/storage` 访问。目录映射不制作文件副本，不替换 Linux 的根文件系统或用户主目录。

从「设置 → 文件」进入系统授权页，返回后读取 `Environment.isExternalStorageManager()`。打开过设置页面或曾经保存偏好都不代表当前已授权。升级应保留既有数据；签名冲突时不要直接卸载，卸载会清除应用私有数据。

`MANAGE_EXTERNAL_STORAGE` 扩展共享存储直接路径访问，不开放其他应用私有数据或系统写权限。撤销后应用仍可能访问自己拥有的文件。所有 Guest 进程共享真实 Android UID，模拟 root 和普通账户不构成 Android 安全边界。目录映射不授予 SAF 或云端提供者的专属权限，也不保证 Android 共享存储具备 Linux 的 chmod、chown 或硬链接语义。外接卷和权限变化期间正在读写的文件需分别验收。

**早期资料核对（原运行时）：**
2026-10-05 核对 [Android 所有文件访问](https://developer.android.com/training/data-storage/manage-all-files)
及 [PRoot bind](https://proot-me.github.io/)，Android16/目标固件产品UID证据见
[设备验证](../../evidence/README.md)。

## 上游依据与验证

[pacman](https://man.archlinux.org/man/pacman.8.en)、[pacman.conf](https://man.archlinux.org/man/pacman.conf.5.en) 和 [libalpm callbacks](https://man.archlinux.org/man/libalpm_cb.3.en) 定义上游包事务接口；[foot](https://codeberg.org/dnkl/foot) 提供原生 Wayland 终端。[2026-10-04 的应用中心验证](../delivery/appcenter-direct-links-validation-20261004.md)只证明当时的安装管理，不证明编辑保存、完整故障矩阵或 Release 状态。

## 运行窗口名称

显示身份独立于包安装原因和应用中心可见列表。当前Wayland peer提供app_id/title/pid；
目录命名快照包含有效NoDisplay条目及用户desktop配置。精确app_id/desktopId优先，
有效的直接受监管启动可提供指定名称（Terminal=true的Vim保留指定名称）；唯一Exec/TryExec
可执行文件匹配为补充，歧义不任选。没有目录身份时采用窗口标题；无标题再采用进程basename。
窗口不沿终端进程树继承应用名。[对端名称解析](../../../SpatialStudio/app/src/main/java/com/zkwz/spatialstudio/platform/PeerExecutable.kt)通常取内核可执行文件名；仅当可执行文件是 SRT 装载器 `libspatial_runtime.so` 时，才在 4096 字节内读取 `cmdline` 的第一个 NUL 终止字段，取程序名，不读取后续参数或环境。显示名称不参与父子窗口、关闭或授权判断。
共享注册表保存applicationName/title/nameSource/peerPid，Android/PICO Activity观察同一快照，
将“应用名 · 窗口标题”绑定到Activity title和TaskDescription label。标题清除控制字符并限制长度；
晚到app_id与标题通过同一JNI元数据回调，250ms合并有尾更新。迟到IO结果须匹配当前窗口元数据。
PICO Space Pro（PICO OS 6.2）的独立 Task 及动态 label 已验证；导航栏最终光学显示与Release仍由头显验收。

## Android 文件剪贴板与文字桥

Android→Linux仅同步已携带的inline文字，UTF-8上限64KiB，长度检查先于正文复制。URI/Intent-only
不做coerceToText，不自动读取文件提供者或转换路径，保留系统剪贴板；文件使用既有授权与标准拖放。
窗口获得焦点或点击时不进行文件I/O，以免大文件文本转换耗尽堆并阻塞全部Activity输入。真实ANR
及修复范围见[应用与窗口](../../evidence/tools/file.md#文件剪贴板触发的-anr)。

