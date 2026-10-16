# 应用数据归属与清理配置

适用于当前testing目录的14个入口、12款软件或套件。构建配方只声明已核实的默认应用数据范围，生成客户端固定策略；服务不能下发删除命令。应用的配置、缓存、个人资料包括书签、登录状态、扩展、恢复副本等，默认应用数据目录以外的用户文档、图片、下载文件及自定义外部位置不在清理范围。

## 公共规则

普通卸载保留个人数据。已核实策略的入口在卸载旁提供“卸载并清除应用数据”和“重置应用”；两项操作都先提示“应用的配置、缓存、个人资料都会被删除”，只有用户确认才执行。重置保留软件包，下一次正常打开使用初始配置；不自动重新打开应用。共包套件说明对全部入口共同生效，不能声称分别重置各组件。

策略需要固定应用版本、上游依据、实际启动环境和目录归属。目录未出现只代表该设备尚无此处数据，不证明应用从不产生数据。没有完整正确清理方法时不声明能力；不按名称猜目录，不递归删除HOME、共享dconf、xfconf、GTK最近文件、缩略图或密钥库。应用改用自定义外部位置时不扩大删除范围；重定向的策略根和祖先软链接拒绝清理，目录内部的链接只删除链接本身。

路径相对于Guest持久HOME；本平台正常启动没有覆盖XDG配置/缓存/资料根。完整软件包移除仍由既有包事务处理，不删除共享依赖或手工抹除安装树。清除数据只在卸载明确成功后进行；卸载失败或结果未知不清数据。清理失败单独报告，重建列表重试不再次删除数据。运行中的应用、后台helper及正在启动的入口必须先退出。

## 已核实的文件策略

2026-10-08核对配方与固定版本上游机制，并只读检查目标设备已知目录；当前观测到GIMP配置/缓存、VS Code配置/扩展、mpv托管配置存在，其余声明位置未出现。本表的“配置”表示清理范围已核实并写入配方，不表示每款已经登录或全部功能测试通过。

| 软件/入口 | 已核实默认数据位置（相对HOME） | 删除内容及边界 | 策略 |
|---|---|---|---|
| GIMP 3.2.6-2 | `.config/GIMP`、`.cache/gimp`；上游迁移识别的`.gimp-3.2`、`.gimp-3.0`及`.gimp-2.10/2.8/2.6/2.4/2.2/2.0`各独立目录 | 默认个人配置、会话尺寸、自定义资源、插件及独立缓存；保留范围外图片，清理旧式配置避免重新迁移。其他Flatpak/Snap安装及自定义外部资料不属于本供给范围 | 已配置 |
| Chromium 153.0.8010.36-5/-6/-7 | `.config/chromium-host-codec-r2`、`.cache/chromium-host-codec-r2` | 全部默认浏览器profile、书签、历史、cookies、扩展和缓存；下载文件保留 | 已配置 |
| Firefox 157.0-2、157.0.1-2/-3/-4 | `.config/mozilla/firefox`、`.mozilla/firefox`、`.cache/mozilla/firefox` | 当前XDG与旧布局的profile、索引、书签、历史、登录资料、扩展及缓存；不删除整个mozilla目录 | 已配置 |
| VS Code 1.140.0-6/-7 | `.config/Code`、HOME直属`.vscode` | 个人设置、会话、恢复数据、扩展；工程目录及工程内`.vscode`不删除 | 已配置 |
| LibreOffice Writer/Calc/Impress 26.8.0-2、26.8.0-3 | `.config/libreoffice` | 三个入口共用的个人设置、扩展、模板、恢复/备份资料；用户文档保留，重置共同生效 | 已配置，共套件 |
| mpv 1:0.41.0-6 | `.config/mpv`、`.mpv`、`.cache/mpv`、`.local/state/mpv` | 新旧个人配置、脚本、state中的watch_later/播放历史及缓存；系统托管默认及视频文件保留 | 已配置 |
| imv 5.0.1-4 | `.config/imv`、`.imv_config`、`.imv` | 上游三处个人配置搜索位置；未发现应用专属持久图片数据库，图片文件保留 | 已配置 |
| Moonlight 6.1.0-9 | `.config/Moonlight Game Streaming Project/Moonlight.conf`、`.cache/Moonlight Game Streaming Project/Moonlight` | QSettings中的偏好、主机与客户端身份，以及boxart/QML/兼容缓存；不改远端Sunshine资料，portable模式不属于本供给 | 已配置 |

依据：[GIMP环境目录与覆盖](https://github.com/GNOME/gimp/blob/GIMP_3_2_6/libgimpbase/gimpenv.c)、[GIMP个人配置迁移](https://github.com/GNOME/gimp/blob/GIMP_3_2_6/app/core/gimp-user-install.c)、[Chromium配置和缓存规则](https://chromium.googlesource.com/chromium/src/+/HEAD/docs/user_data_dir.md)、[Firefox目录机制](https://github.com/mozilla-firefox/firefox/blob/main/toolkit/xre/nsXREDirProvider.cpp)、[VS Code卸载及数据重置](https://code.visualstudio.com/docs/setup/uninstall)、[LibreOffice个人配置参数](https://help.libreoffice.org/latest/en-US/text/shared/guide/start_parameters.html)、[mpv文件位置](https://mpv.io/manual/stable/#files)、[0.41续播状态路径](https://github.com/mpv-player/mpv/blob/v0.41.0/player/configfiles.c)、[imv配置搜索](https://git.sr.ht/~exec64/imv/tree/v5.0.1/item/src/imv.c)、[Moonlight组织与应用名](https://github.com/moonlight-stream/moonlight-qt/blob/v6.1.0/app/main.cpp)、[主机存储](https://github.com/moonlight-stream/moonlight-qt/blob/v6.1.0/app/backend/computermanager.cpp)、[缓存目录](https://github.com/moonlight-stream/moonlight-qt/blob/v6.1.0/app/path.cpp)、[客户端身份存储](https://github.com/moonlight-stream/moonlight-qt/blob/v6.1.0/app/backend/identitymanager.cpp)。Firefox与imv同时检查固定构建源码，VS Code核对厂商product.json的Code/.vscode身份；上游当前文档不能代替固定供给身份核对。

## 未提供清理能力的入口

| 软件 | 已定位机制/位置 | 未启用原因 |
|---|---|---|
| Mousepad 0.7.0-1 | GSettings中的`/org/xfce/mousepad/`；默认dconf共享库、GTK共享最近文件；自动保存位于`.local/share/Mousepad` | 需要按应用键和最近记录归属清理，并同步设置服务；不能删除整个dconf或共享最近文件 |
| Thunar 4.20.10-1 | `.config/Thunar`、xfconf的`thunar`通道及`.config/xfce4/xfconf/xfce-perchannel-xml/thunar.xml`；书签、历史及缩略图还涉及公共机制 | 需要通道同步与按应用归属处理；直接删XML可能被后台服务写回，不删除全部xfce4或共享缩略图 |
| Remmina 1:1.4.43-3 | `.config/remmina`、`.local/share/remmina`及旧`.remmina`；密码可能通过Secret Service插件进入共享密钥库，连接也可自定义目录 | 仅删文件不能保证清除凭据；需按Remmina的secret schema和连接身份删除，不能清空共享keyring |
| QQ 5:3.2.34_53644-1 | 厂商闭源构建，`.config/QQ`等候选位置本次设备均未出现 | 缺少登录后聊天数据库、附件、缓存及版本迁移的完整归属证据；不登录账号、不猜路径启用 |

依据：[Mousepad设置](https://github.com/xfce-mirror/mousepad/blob/master/mousepad/mousepad-settings-store.c)、[历史及自动保存](https://github.com/xfce-mirror/mousepad/blob/mousepad-0.7.0/mousepad/mousepad-history.c)、[Thunar通道与迁移](https://github.com/xfce-mirror/thunar/blob/master/thunar/thunar-preferences.c)、[Remmina偏好](https://github.com/FreeRDP/Remmina/blob/master/src/remmina_pref.c)、[连接文件](https://github.com/FreeRDP/Remmina/blob/master/src/remmina_file_manager.c)、[凭据插件](https://github.com/FreeRDP/Remmina/blob/master/plugins/secret/src/glibsecret_plugin.c)、[QQ官方供给](https://im.qq.com/linuxqq/index.shtml)。此处“不启用”只指数据清除/重置按钮，不改变原有安装、打开或普通卸载功能。

## 配方字段与生成

`app.json`的`management.dataPolicy`包含schemaVersion=1、packageVersions、homePaths、processPaths、evidence。每项列表1～16项；路径必须是明确、无通配符和穿越的HOME相对应用数据位置，进程路径是固定Guest安装树中的程序或专属目录，evidence为核实来源。生成器拒绝共享数据库、跨应用重叠、重复及非法路径；当前选择在已核实版本中才生成策略，策略保留完整的已核实packageVersions列表，实际安装版本在其中才有能力；其他版本和未配置应用没有能力。确认后的实际版本仍须与确认时一致。套件按软件包只生成一条策略，绑定全部精确desktopId。

策略进入生成的`app-catalog/curated-catalog.json`的applicationDataPolicies，不进入网络分发命令或Linux二进制构建输入。修改策略只需重新构建匹配的客户端；应用二进制与已签合集未变化时不重编、重新签名或覆盖原制品。客户端确认后再次核对安装身份和版本，目录离线不会改为接收远端清理路径。

## 验证范围

主机检查覆盖策略生成、套件范围、版本与身份匹配、非法/共享路径拒绝、清理边界、祖先及根软链接、目录内链接、确认取消/重复/过期、卸载失败/未知结果不清数据和重索引不重复删除。真机采用Debug，在自有临时数据上执行实际Android安全目录操作，再对代表性应用验证产品重置/清除流程和正常启动；不会为验证清空用户资料。结果和设备范围另行记录，不以这份路径核实表宣称全部应用已实机重置。

2026-10-09当前策略的服务器122项检查通过；匹配客户端Debug版本已用实际Android目录夹具覆盖8条策略，并完成imv的取消/过期确认、重置、运行中拒绝、清除卸载与签名重装、普通卸载保留配置及文档、恢复后实际图片显示。测试只操作自建资料，未清空用户profile；这不授予未启用四款清理能力，也不表示逐款实际账号资料全部重置通过。

2026-10-15，Chromium153.0.8010.36-6/-7与Firefox157.0.1-3/-4仅调整默认浏览器安装后策略；逐文件核验主程序与既有配置路径相关payload不变，沿用前修订已核实的清理范围并扩展精确包版本匹配，不清共享mimeapps.list或默认浏览器选择。
