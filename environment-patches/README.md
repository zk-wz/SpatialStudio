# 环境补丁

每个日期版本使用独立目录，保存本机制作脚本、安装计划、进度分段、许可证、验证材料及最终成品发布清单artifact.json。下载、源码、编译和产物放入被忽略的workspace/；其他开发者使用已发布成品即可构建APK。

新增增量配方从[统一模板](templates/local-script-v1/)通过scripts/new-environment-patch.py生成；制作和APK装配共用scripts/initial-software/contract.py校验。操作体只负责本次变更与真实后置检查，会话、维护互斥、进度及版本提交由APK执行器统一承担。入口和填写要求见下述补丁指南。

APK通过[配置文件](../versions/environment-patches.json)选择补丁及顺序，只编入rootfs国内镜像和补丁成品的下载元数据。设备下载、校验后安装，分卷先校验并按顺序组装。版本、目录和构建规则见[补丁构造与APK构建](../docs/guides/PATCH-AND-APK-BUILD.md)，发布规则见[GitCode制品管理](../docs/guides/GITCODE.md)。

当前顺序为260815→[261102-1初始环境](261102-1/README.md)→[261103升级排除](261103/README.md)。后者只为实际已安装的应用、共享定制glycin和libalpm提供包补标准IgnorePkg；已有261102-1环境不重复安装初始环境。
