# 空间工作台 Spatial Studio

Android Spatial 应用，目标为 PICO OS 6.3 或更高版本、arm64。请在此目录使用 JDK 17、Android SDK 36 与 Build Tools 35.0.0 执行：

```bash
./gradlew assembleRelease
```

产物位于 `app/build/outputs/apk/release/`，由分发平台签名。应用首次运行需下载 Arch Linux ARM 根文件系统及环境补丁，补丁按应用内清单核对 SHA-256；按需安装的 Linux 应用按下载服务返回的摘要核对。环境使用单一 SRT 和 Smithay，不使用开发机 PRoot 或 Debug 预装缓存。

`provenance.json` 记录开发源码基线 `sourceCommit`、预制物生产基线 `prebuiltCommit`、工具链、上游锁定提交、版本、每个输入的来源与输出摘要。`reproduction/` 包含当前版本清单、原生源码、依赖锁、补丁和许可；Gradle 只读取其中的版本清单。需要重制原生文件时，在 SpatialStudio 开发仓库检出 `prebuiltCommit`，按该版本的 Linux 引导准备 SDK、NDK、Rust、Zig 和交叉工具链，运行 `scripts/spatial-build.sh prepare "$PWD/tmp/rebuilt"`。对应的开发端脚本会重放 Smithay 与 usvg 补丁并生成设备端库和 Guest 组件。该步骤不是云构建前置条件。
