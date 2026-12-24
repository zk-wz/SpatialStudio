# 中国区云构建交付计划

[目录、安装与交付](README.md)

1. 依照[两个工程根](../../design/platform/VIBELAB.md#两个工程根)在 Linux 隔离检出中复原上游、环境和生产输入，使用开发工程聚合生成，不运行应用或使用已装设备数据。
2. 按[自动构建规则](../../guides/VIBELAB.md#github-actions)复用或重建组件，生成独立工程。按[当前 BOM](../../../SpatialStudio/gradle/libs.versions.toml)复核反射签名和 JNI 上行回调，用 JDK 17 独立检出验证标准构建。
3. 按[验收和送审](../../design/platform/VIBELAB.md#验收和送审)检查最终 APK、来源清单及发布提交。云端回执、干净设备初始化和比赛送审由维护者处理，不由导出命令触发。

