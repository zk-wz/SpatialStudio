# 环境补丁配方

本目录为每个 APK 离线环境补丁保留独立构造目录，存放构建脚本、静态执行/检查脚本、固定输入、预期产物摘要和覆盖验证记录。完整契约与维护步骤见[环境补丁指南](../docs/guides/PATCH-AND-APK-BUILD.md)，APK 选择入口为[配置文件](../versions/environment-patches.json)。

首个真实配方 [000001-initial-software](000001-initial-software/) 固定初始预装软件，普通 APK 构建从 GitCode 下载编译后材料，组装并核对完整补丁摘要，展开为原有初始化资产。已有环境的补丁链执行器尚未启用，进度以[Phase 8](../docs/progress/phases/phase-8.md)为准。
