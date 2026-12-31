# 中国区云构建交付计划

[目录、安装与交付](README.md)

按[开发与发布工程的包名和交付目录约定](../../design/platform/VIBELAB.md#两个工程根)，标准 Debug 构建后保留工具使用的原名，向 `dist/apk/debug/` 导出 `SpatialStudio-debug-<versionName>.apk`。核对成品的包名、启动器名称、版本和 Git 忽略规则。自定义调试包的设置只在对应构建中生效。统一仓库根目录与 Android 模块的构建指引，区分 SBK 默认安装路径和直接使用原生脚本时指定的 Gradle 产物。

2027-01-01，原生 Linux 从仓库根目录构建标准 Debug，模块边界和 APK 环境资源检查通过。确认包名为 `com.zkwz.spatialstudio.debug`，启动器显示「空间工作台调试版」，版本为 2.0.0（版本码 7）。Gradle 与 SBK 保留原名，`dist/apk/debug/SpatialStudio-debug-2.0.0.apk` 已导出并由 Git 忽略。使用公开供给，保留数据安装，未启动。自用版的验收记录见[控制栏与导航栏](../desktop/management/desktop.md#控制栏随面板保持展开)。本次未运行 Docker 或云端构建。

## 独立发布工程

1. 依照[两个工程根](../../design/platform/VIBELAB.md#两个工程根)在 Linux 隔离检出中复原上游、环境和生产输入，使用开发工程聚合生成，不运行应用或使用已装设备数据。
2. 按[自动构建规则](../../guides/VIBELAB.md#github-actions)复用或重建组件，生成独立工程。按[当前 BOM](../../../SpatialStudio/gradle/libs.versions.toml)复核反射签名和 JNI 上行回调，用 JDK 17 独立检出验证标准构建。
3. 按[验收和送审](../../design/platform/VIBELAB.md#验收和送审)检查最终 APK、来源清单及发布提交。云端回执、干净设备初始化和比赛送审由维护者处理，不由导出命令触发。

## 启动优化的取舍

按[启动与常用路径](../../design/platform/VIBELAB.md#启动与常用路径)，从头显启动采样区分首帧和后续重复工作，不把调试分支、临时编译符号或原始采样写入工程。用同一组预制物生成无签名基线和候选，核对混淆后的方法、DEX 分布、画像、包体和构建成本。分开记录画像打包、设备安装、系统编译和实际时延；不清用户数据或已有画像。

ARM 专项对照编译器实际输出和同机交错样本。只有原有设备范围内有稳定收益、结果相同且维护成本低的调整才进入生产。原生改动必须重做预制物，不能沿用对照实验的旧二进制。

