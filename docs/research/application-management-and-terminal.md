# 应用目录、包管理与终端设计

> 当前功能方案；执行任务见 [客户端路线图](../progress/roadmap.md) 和
> [服务器设计](../../AppCenterServer/docs/plan.md)。

## 来源与身份

内置 foot 是 APK 离线应用，不能作为商店下载项或被商店卸载。
终端默认初始尺寸为1280×800，字体14pt；配置常量随APK内置，由RootfsManager在新安装及
会话启动时写入受管foot.ini，已有rootfs无需重装或下载foot。用户自有系统配置及HOME配置
保留，默认尺寸不作为固定窗口约束，后续resize仍由foot重排。参数依据为
[foot官方配置](https://codeberg.org/dnkl/foot/raw/branch/master/doc/foot.ini.5.scd)。
可安装范围只来自可信项目发布目录；已安装 desktop 和用户手动入口可离线列举。
AppStream 只作说明元数据，不决定安装权限；未配置项目目录时在线安装关闭。
APK 启动兼容表本身不代表任何包版本已审核，候选只有明确版本的完整验收后才提升。
AUR/yay 为高级终端路径，不能混入正式供给或忽略外部包数据库变化。

appId、desktopId、packageName、LaunchId、WindowId 分开。一个包可有多个 desktop，
一个启动可有多个窗口；包所有权用于卸载，不把删除启动入口等同于删除包。
启动在同一刷新快照内核对精确已安装 desktop，不能用别名或发现项 argv 兜底。

## 应用与辅助入口

软件包安装状态与应用可见性分别管理；依赖仍由 libalpm 正常安装和维护，不以安装原因
隐藏全部依赖包，也不以 NOTE 支持名单限制本地发现。供给固定的共享包
`spatialdesktop-app-entries 2.0.0-1`，随任一 NOTE 候选在同一事务中安装并受保护，
应用卸载不移除共享规则。原始 ARM 应用包与签名不修改。

共享包 `spatialdesktop-app-entries 2.0.0-1` 安装16个 `/usr/local/share/applications`
同 ID 的 `NoDisplay=true` 入口和签名审查清单。默认主入口为 NOTE 九款、内置终端和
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
Host 验签后直接下载完整依赖 ZIP、Range 续传、校验缓存并有界展开。
Guest PackageService 使用固定 file 仓库和 libalpm，与真实基线一起完整求解、验签提交；
不从镜像补缺，不做 partial upgrade，不关闭签名。目录签名不替代包/DB 的 OpenPGP。

Host 与 guest 经 app 私有 Unix socket 使用 [PackageService v5](../../protocol/package-schema/v5.md)，
校验 peer UID、帧/JSON 字节、request/tx/generation/planHash 和完整分页。
准备与确认分离，提交未知只查询原 tx；锁、签名、空间和恢复错误结构化上报。
当前完整 ZIP 在准备前预取；精细进度/取消、空间准入和写入中断恢复仍待验。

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
