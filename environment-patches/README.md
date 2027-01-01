# 环境补丁

每个日期版本使用独立目录，保存本机制作脚本、安装计划、进度分段、许可证、验证材料及最终成品发布清单artifact.json。下载、源码、编译和产物放入被忽略的workspace/；其他开发者使用已发布成品即可构建APK。

新增配方通过scripts/new-environment-patch.py从[增量模板](templates/local-script-v1/)或[完整初始化模板](templates/offline-initialization/)生成；制作和APK装配共用scripts/initial-software/contract.py校验。操作体只负责本次变更与真实后置检查，会话、维护互斥、进度及版本提交由APK执行器统一承担。完整包按来源版本声明初始化或仅补齐保护，初始化目标自动派生逐项安装和保护步骤。

APK 分别通过[通用链](../versions/environment-patches.json)和 [Wine 链](../versions/wine-patches.json)选择补丁及顺序，只编入rootfs国内镜像和补丁成品的下载元数据。设备下载、校验后安装，分卷先校验并按顺序组装。版本、目录和构建规则见[补丁构造与APK构建](../docs/guides/PATCH-AND-APK-BUILD.md)，发布规则见[GitCode制品管理](../docs/guides/GITCODE.md)。

[通用完整包](261214/README.md)从 260815 初始化。[261215 增量](261215/artifact.json)只更新内置 yay、键盘映射与 Mesa 私有驱动，不重新安装软件或替换家目录。[261222 增量](261222/README.md)从 261215 更新终端 sudo 授权，保留自定义策略。历史 [Wine 261215](wine-261215/artifact.json) 仍供已发布客户端从空白或 [261214-1](wine-261214-1/README.md) 升级。制作输入不能依赖其他版本的 workspace。配方存在不代表已经发布，实际下发以 versions 中两份选择清单为准。

[261230 图形增量](261230/README.md)仅从 261222 更新受管的 Mesa 到 26.3.3。[公开成品](261230/artifact.json)已纳入通用链，使用新清单的 APK 在用户确认后更新已有环境。

[通用字体与符号增量 270101](270101/README.md) 从 261230 更新。[公开成品](270101/artifact.json)已完成匿名全量回读并纳入通用链。独立 Wine 扩展的版本与选择不受影响。

[Wine 270101](wine-270101/README.md) 使用同一 Proton 标签的 ARM64 Wine、FEX、DXVK 与 VKD3D-Proton。Debug 和正式版共用此目标，首装和从 261229-1 等既有版本升级均下载这一个完整包，包含网卡与字体修订。
