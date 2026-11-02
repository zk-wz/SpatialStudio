# 环境补丁配方

每个日期版本使用独立构造目录，存放脚本、固定输入、产物摘要、进度分段、恢复约定及验证材料。APK必须通过[配置文件](../versions/environment-patches.json)选择要构造和打包的补丁；正式配置保存在[versions/environment-patch-releases/](../versions/environment-patch-releases/)。

当前初始配方为[261102-1](261102-1/)，以固定官方rootfs和GitCode编译后材料构造离线初始化负载。版本格式、字段、构造步骤与APK门禁见[补丁构造与APK构建](../docs/guides/PATCH-AND-APK-BUILD.md)。
