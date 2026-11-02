# 环境补丁配方协作

配方、目录和目标环境版本统一为YYMMDD或YYMMDD-N字符串。完整契约见[补丁构造与APK构建](../docs/guides/PATCH-AND-APK-BUILD.md)，APK选择入口为versions/environment-patches.json。

每个配方提交固定输入、构造/执行/检查脚本、预期产物摘要、progress及recovery约定；workspace只放下载和产物。每轮APK构建只执行配置所选配方并核对完整摘要，失败中断；正式APK配置保存在versions/environment-patch-releases/。

进度按有明确意义的操作适度分段，begin/done/skip反映真实操作结果，用于初始化和更新进度。执行全离线，限定受管范围，保留用户HOME、配置和非受管内容；版本提交、退出更新与覆盖验证按指南执行。

配方的 GitCode 输入发布、引用与保留范围统一按[GitCode 制品管理](../docs/guides/GITCODE.md)执行。
