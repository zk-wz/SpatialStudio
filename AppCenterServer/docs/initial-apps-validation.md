# 初始环境默认软件供给

客户端1.0.56的`initialApps`只声明Firefox157.0.1-4、imv5.0.1-4及Mousepad0.7.0-1；软件仍使用既有配方、适配、签名包和desktop身份。文件管理器与播放器由APK内置Host能力提供，不添加空壳Linux包。Thunar不再预装，保留可选下载与已有安装。

默认仓库从匹配所选客户端及rootfs/guest-base基线的已签完整合集生成；重叠成员必须完全一致，保留软件包、仓库数据库及原签名。三款软件去重后212包、426成员、653348466字节，清单SHA为`d71562669efad34c1af29cb006a4a18dcf55b0a3391616a796e5be59f43337b6`。快照不带服务URL、TLS信任或私钥；原rootfs和guest-base冻结摘要保持。

配置并发布匹配来源后生成快照：

```bash
python3 AppCenterServer/scripts/initial-apps.py --selection AppCenterServer/apps/client-versions/1.0.56.json --freeze
```

将输出摘要写入该版本文件的`initialAppsSnapshotSha256`。快照保存在`downloads/initial-apps/<摘要>/`，构建校验清单摘要、逐成员大小/SHA、公钥、应用版本及APK基线，再生成main资产。默认包安装由Guest执行真实完整签名事务，库依赖、安装脚本和缓存钩子由包管理器承担。后续新增版本继承并重新锁定initialApps；旧历史清单未声明此能力时不补造默认名单。

当前快照通道为testing，仅用于Debug；资产任务明确拒绝将其用于Android Release。Release正式快照与正式供给独立安排，本轮不构建或部署Release。

主机检查覆盖离线复制与过期成员清理、清单/载荷/公钥篡改、APK基线与应用身份漂移、Release拒绝testing。运行：

```bash
python3 AppCenterServer/scripts/test_initial_apps.py
```

当前35项配方、4项离线快照检查及模块边界通过；469项相关客户端JVM与完整Debug构建通过。独立Debug从ABSENT/IDLE经正式完整签名事务到SUCCEEDED，Firefox、imv与Mousepad可执行，Thunar程序与安装身份均不存在，APK内置文件管理器身份存在。预装不代表各款应用完成审核。

当前清单还声明defaultHandlers，按目标desktop实际MimeType生成默认媒体/文本/目录/网页关联；APK启动环境同时导出为desktopIntegration，文件管理器使用标准desktop时沿用同一配置。系统明确选择和用户HOME配置优先，不能只声明应用可识别而遗漏默认处理器；不以MIME声明代替全格式运行审核。

当前APK默认输入由`apps/defaults.json`共同选择客户端清单与冻结guest-base摘要；公开下载清单保留其历史批次，不再决定当前源码默认版本。初始仓库及入口配置随正常构建自动编入，当前普通Debug与独立初始化均使用同一冻结快照。测试来源仍为testing，不发布Android Release或新公开下载批次。

2026-10-27旧清单的空白环境曾验证Thunar及图片/文本/网页/视频默认打开，仅适用于其原版本。2026-10-30当前1.0.56空白环境验证目录关联指向spatialstudio-files.desktop，真实GIO打开进入APK内置文件管理器，取得浅色实际画面并真实新建目录；本轮独立安装已精确移除，既有验证安装、正常应用和个人数据保留。其它格式继续沿用各自版本证据，不宣告完整矩阵或应用审核完成。

2026-10-30，内置文件管理器新增host-files身份与目录处理器，当前快照的targets和完整依赖均不包含Thunar；当前完整依赖静态核对及实际空白初始化通过，旧版空白初始化证据仅适用于其原清单。
