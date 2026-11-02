# 环境补丁包协作约定

负责单个补丁的构造、确定性归档、固定输入与覆盖证据；只通过versions/environment-patches.json选择进入APK的补丁。契约见[环境补丁指南](../docs/guides/PATCH-AND-APK-BUILD.md)，状态维护在Phase 8。

每个目录的build.sh、apply.sh、verify.sh、patch.json及验证记录进入Git，workspace不提交。发布过的版本身份、配方和预期摘要保留；不为重建失败修改旧摘要。构建器只构建所选目录，并在每次APK构建核对真实产物摘要，失败立即中断。

脚本只处理明确受管组件，设备运行全离线；不接管版本文件写入、不启动额外PRoot/Smithay、不接收服务器命令、不清理用户HOME。版本文件缺失或被修改即退出全部更新，启动供给与恢复不得绕过。覆盖旧补丁必须验证所有已支持来源和中断状态；不以相同目录操作或构建成功代替等价与真机证据。

配方的 GitCode 输入发布、引用与保留范围统一按[GitCode 制品管理](../docs/guides/GITCODE.md)执行。
