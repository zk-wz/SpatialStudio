# 初始环境默认软件供给

[应用验证](README.md)

默认客户端由 `apps/defaults.json` 选择。该版本的 `initialApps` 选择 Firefox 157.0.1-4、imv 5.0.1-4 与 Mousepad 0.7.0-1。文件管理器和播放器是 APK 内置应用。Thunar 由应用中心按需安装。

Gradle 使用 `AppCenterServer/scripts/initial-apps.py --selection <客户端清单> --output <项目内输出目录>`，从本机已有或公开下载的合集准备初始软件。依赖及目标包来自所选发布记录。安装以目标包身份、实际依赖和归档结构为依据。开发交付使用 Debug 和 testing。

默认 MIME 关联和标准 desktop 启动环境从应用配方生成。客户端按真实 desktop 的 MimeType 应用 `defaultFileHandler`，系统与用户的明确选择优先。应用中心与标准 desktop 共用配方声明的启动环境。[应用中心上架属性](../../apps/APP-ATTRIBUTES.md)

## 设备验证记录

35 项配方、4项离线快照检查及模块边界通过；469项相关客户端JVM与完整Debug构建通过。独立Debug从ABSENT/IDLE经正式完整签名事务到SUCCEEDED，Firefox、imv与Mousepad可执行，Thunar程序与安装身份均不存在，APK内置文件管理器身份存在。预装不代表各款应用完成审核。

2026-10-27旧清单的空白环境曾验证Thunar及图片/文本/网页/视频默认打开，仅适用于其原版本。2026-10-30当前1.0.56空白环境验证目录关联指向spatialstudio-files.desktop，真实GIO打开进入APK内置文件管理器，取得浅色实际画面并真实新建目录；本轮独立安装已精确移除，既有验证安装、正常应用和个人数据保留。其它格式继续沿用各自版本证据，不宣告完整矩阵或应用审核完成。

2026-10-30，内置文件管理器新增host-files身份与目录处理器，当前快照的targets和完整依赖均不包含Thunar；当前完整依赖静态核对及实际空白初始化通过，旧版空白初始化证据仅适用于其原清单。

2026-11-01，本机自动准备三款默认应用的真实离线资源通过；6项资源回归覆盖无快照、改变载荷、缺包下载、缺失/非法成员、发布包完整性及Release拒绝testing，服务213项检查通过（7跳过），完整Debug总构建通过。独立Debug空白环境真实安装三款默认软件后完整到SUCCEEDED，已保留较新systemd-libs并由完整签名事务补齐缺失运行依赖；文件及包状态通过，未主动打开图形应用，逐款审核不继承。

