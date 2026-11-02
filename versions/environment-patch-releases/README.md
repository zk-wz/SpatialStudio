# 正式APK补丁配置

每个经过实际验证的正式APK在此保存一份以发布标识命名的JSON配置。配置结构与versions/environment-patches.json一致，环境版本统一使用YYMMDD或YYMMDD-N字符串；确认后与对应源码及版本锁一起提交。

这些配置供正式APK复建和新补丁覆盖验证使用。覆盖测试的起点由正式配置决定；配方目录中的实验材料不自动成为支持起点。操作与字段定义见[补丁构造与APK构建](../../docs/guides/PATCH-AND-APK-BUILD.md)。
