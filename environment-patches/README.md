# 环境补丁

每个日期版本使用独立目录，保存本机制作脚本、安装计划、进度分段、许可证、验证材料及最终成品发布清单artifact.json。下载、源码、编译和产物放入被忽略的workspace/；其他开发者使用已发布成品即可构建APK。

新增配方通过scripts/new-environment-patch.py从[增量模板](templates/local-script-v1/)或[完整初始化模板](templates/offline-initialization/)生成；制作和APK装配共用scripts/initial-software/contract.py校验。操作体只负责本次变更与真实后置检查，会话、维护互斥、进度及版本提交由APK执行器统一承担。完整包按来源版本声明初始化或仅补齐保护，初始化目标自动派生逐项安装和保护步骤。

APK通过[配置文件](../versions/environment-patches.json)选择补丁及顺序，只编入rootfs国内镜像和补丁成品的下载元数据。设备下载、校验后安装，分卷先校验并按顺序组装。版本、目录和构建规则见[补丁构造与APK构建](../docs/guides/PATCH-AND-APK-BUILD.md)，发布规则见[GitCode制品管理](../docs/guides/GITCODE.md)。

当前选择[261105完整环境与逐应用升级保护](261105/README.md)后接[261115 Mesa驱动增量](261115/README.md)。后者严格在前者及更早历史补丁已完成的261105状态执行，已有261105只执行增量；初始基线先完成261105再顺序升级。全新260815执行初始化，每个应用安装校验成功后立即添加并验证IgnorePkg；已有261102-1或261103只补齐已安装包的保护并升级环境记录，不重铺环境或恢复主动卸载的软件。基础rootfs仍固定20260815。
