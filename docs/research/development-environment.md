# SpatialDesktop 开发环境安装、下载与缓存管理指南

> 2026-08-14 状态补充：用户已完成 Android Studio 2025.1.x、PICO Spatial Plugin、Spatial Editor 与 Emulator 安装。Editor/Emulator 对本项目不是必需依赖，命令行构建、CI 与关键真机 Gate 不得依赖它们；有真机时窗口、Surface、GPU、生命周期和性能结论以真机为准。本文记录的 JBR 21 是当时依据 Gradle/AGP 兼容矩阵给出的推荐，不应覆盖 `SwanTest/` 模板的实际 Gradle JVM 配置；Phase 1 必须先运行项目 wrapper 构建并读取模板/IDE 实际选择，再冻结 JBR 21 或 JDK 17。PICO probe 曾用 Temurin 17 成功构建，这证明 17 可用，但不构成产品必须改成 17。

> 适用平台：Windows + Android Studio + PICO OS 6 / Spatial SDK 6.0.x  
> 编写日期：2026-08-13  
> 目的：所有工具尽量通过 Android Studio、Google、JetBrains/PICO 官方入口安装；大文件放在用户明确选择的位置；项目能重建，缓存能识别、能安全清理。

## 1. 先说结论

本项目需要区分四类东西：

|类别|正规来源|建议位置|是否应提交 Git|
|---|---|---|---|
|Android Studio|Google Android Developers|安装器中手动选择，例如 `D:\Tools\AndroidStudio`|否|
|Android SDK / Build Tools / Platform Tools / NDK|Android Studio 的 SDK Manager|现有 `D:\SDK\Android`|否|
|Gradle 与 Android/PICO 依赖|项目 Gradle Wrapper；Google Maven、Maven Central、Gradle Plugin Portal、PICO Volcengine Maven|Gradle User Home；可预先改到指定数据盘|否|
|项目源码、锁定文件和构建脚本|本仓库|`D:\Projects\Development\XR\SpatialDesktop`|是|

PICO 相关内容又分两部分：

1. **PICO Spatial Plugin** 是 Android Studio 插件，应从 IDE 的 JetBrains Marketplace 安装中国区版本。
2. **PICO Spatial SDK** 是 Gradle 依赖，不需要下载一个来路不明的“SDK 压缩包”。项目同步时从 PICO 官方文档指定的 Volcengine Maven 仓库取得，进入统一的 Gradle 缓存。

JDK 也分两种用途：

- Android Studio 自身使用安装包内置的 JetBrains Runtime，不要为了项目替换 IDE 的运行时。
- AGP 8.8 要求的 JDK 17 是**最低版本**，不是只能使用 17。当前已安装的 Android Studio 2025.1.4 自带完整 JBR 21.0.8，能够运行 Gradle 8.10.2，因此 PICO 工程直接使用该 JBR 21 即可，不需要另外下载 JDK 17。

## 2. 推荐目录规划

下面是示例，不要求目录名一模一样。关键原则是：安装前先决定目录，不让工具静默散落到多个盘。

```text
D:\Tools\AndroidStudio\               Android Studio 程序
D:\SDK\Android\                       Android SDK、平台工具、NDK
D:\DevCache\Gradle\                  可选：统一 Gradle 缓存
D:\DevCache\SpatialDesktop\          可选：rootfs、Mesa 等大体积上游产物缓存
D:\Projects\Development\XR\SpatialDesktop\  项目源码
```

当前电脑已经使用 `D:\SDK\Android`，继续沿用即可，无需重复安装另一份 Android SDK。

### 2.1 是否要迁移 `C:\Users\<用户名>\.gradle`

Gradle 默认把依赖、Wrapper 分发包、编译缓存和日志放在用户目录下的 `.gradle`。这是 Gradle 的标准行为，不是异常垃圾目录。如果你希望把它放到数据盘，最好在**首次打开/同步正式项目之前**设置用户环境变量：

```text
变量名：GRADLE_USER_HOME
变量值：D:\DevCache\Gradle
```

设置方法：Windows“系统属性”→“高级”→“环境变量”→当前用户变量→“新建”。设置后完全退出 Android Studio，再重新打开。

不要在已有缓存仍被 Android Studio 或 Gradle Daemon 使用时直接删除旧 `.gradle`。如果现在迁移：

1. 退出 Android Studio。
2. 确认任务管理器中没有相关 Gradle 构建在运行。
3. 设置 `GRADLE_USER_HOME` 并重新打开项目。
4. 用 `gradlew.bat --version` 确认新的 Gradle User Home 生效，完成一次同步/构建。
5. 确认构建正常后，旧缓存才可以手动删除；否则会造成重复下载，而不是节省空间。

官方说明：[Gradle directory layout](https://docs.gradle.org/current/userguide/directory_layout.html)

## 3. 安装 Android Studio

PICO 当前明确只支持 Android Studio 2025.1.x。即使电脑已有 Android Studio 2026，也不要卸载或降级覆盖；按照 PICO 官方建议并行安装一个 2025.1.x，专门用于本项目。

推荐方法：

1. 从 [JetBrains Toolbox 官方网站](https://www.jetbrains.com/toolbox-app/) 安装 Toolbox，并在设置中先指定明确的工具安装位置。
2. 在 Toolbox 的 Android Studio 条目右侧选择 `More → Other versions`。
3. 安装任一正式发布的 2025.1.x；优先选择该系列最新稳定补丁，不选 Canary/RC。
4. 保留现有 Android Studio 2026，两个版本可以共存；将 2025.1.x 专门用于 SpatialDesktop。
5. 在 2025.1.x 中把 Android SDK Location 指向现有 `D:\SDK\Android`，无需重复下载整套 SDK。
6. 第一次启动时不要急着接受所有可选平台。先进入 SDK Manager，按第 4 节选择本项目实际需要的版本。
7. Android Studio 自身保持使用各自安装包内置的 JetBrains Runtime。除非官方故障排查明确要求，不要修改 `studio64.exe.jdk`、`STUDIO_JDK` 或 IDE 安装目录中的 `jbr`。

如果不希望安装 Toolbox，也可以从 [Android Studio 下载归档](https://developer.android.com/studio/archive) 获取 2025.1.x，把 ZIP 解压到与 2026 不同的明确目录，例如：

```text
D:\Tools\AndroidStudio-2025.1\
D:\Tools\AndroidStudio-2026\
```

不要把旧版解压到现有 2026 安装目录，也不要让两个版本共用同一个程序目录。PICO 官方对第二套 Android Studio 首选 Toolbox；手动 ZIP 并行安装是需要更强目录控制时的备选。

两个 IDE 可以共享 Android SDK、NDK 和 Gradle User Home，但各自使用自己随安装包提供的 JBR，各自的 IDE 设置与插件也独立管理。只在 2025.1.x 中安装 `PICO Spatial (CN)` 插件，并避免同时用两个 IDE 打开同一项目。新版本可能改写 `.idea` 配置，使旧版本不能完全识别；本仓库固定由 2025.1.x 维护，2026 只用于其它项目。

如果现有 Android Studio 本身就是 2025.1.x，则无需再装；如果像当前机器一样是 2026，则保留它并额外安装一套 2025.1.x。

## 4. 用 SDK Manager 安装 Android SDK 和 NDK

打开：

```text
Android Studio → Settings → Languages & Frameworks → Android SDK
```

也可以从欢迎页进入 `More Actions → SDK Manager`。先确认顶部 Android SDK Location 是：

```text
D:\SDK\Android
```

### 4.1 SDK Platforms

在 `SDK Platforms` 页勾选目标项目所需的平台：

- Android API 36 平台；目标 PICO 真机为 Android 16 / API 36。
- Android 36 Sources 可选但推荐，便于源码跳转和调试。

不要为了“可能以后会用”一次勾选所有历史 Android 平台。

### 4.2 SDK Tools

在 `SDK Tools` 页安装：

- Android SDK Platform-Tools：包含 `adb`。
- Android SDK Build-Tools 35.0.0：AGP 8.8.0 的默认/最低兼容基线。
- Android SDK Command-line Tools (latest)。
- NDK (Side by side)：只有开始编译 PRoot、Smithay、Mesa 等原生组件时才需要。
- CMake：只有被选定的原生构建脚本需要时再装，不必预装多个版本。

勾选 `Show Package Details` 可以精确选择 NDK 版本。正式项目必须在 Gradle 中写明 `ndkVersion`，SDK Manager 只安装该版本；不要依赖“latest”在团队机器上碰巧一致。当前技术路线倾向用 NDK 29 构建 Android 16 原生组件，但在真正开始 G0/G2 前会先固定确切 patch 版本，现阶段无需为探针安装多份 NDK。

SDK Manager 安装的 NDK 位于：

```text
D:\SDK\Android\ndk\<版本号>
```

官方说明：[更新 IDE 和 SDK 工具](https://developer.android.com/studio/intro/update?hl=zh-cn)、[安装及配置 NDK 和 CMake](https://developer.android.com/studio/projects/install-ndk?hl=zh-cn)

## 5. Gradle JVM：优先模板配置，JBR 21 为当前候选

打开已有项目后进入：

```text
File → Settings → Build, Execution, Deployment → Build Tools → Gradle
```

在 `Gradle JDK` 下拉框中优先保留模板/IDE 默认的 `GRADLE_LOCAL_JAVA_HOME`；它默认解析到当前 Android Studio 的 JetBrains Runtime。也可以明确选择该 IDE 的 `jbr-21`。本机实际路径和版本是：

```text
D:\WorkTools\Development\AndroidStudio2025\jbr
JBR 21.0.8
```

通常不需要选择 `Download JDK`，也不需要仅为本项目单独安装 JDK 17。创建模板后的最终选择应由 `SwanTest/gradlew --version`、release 构建和 PICO 官方兼容要求共同确定。环境调研时的候选工具链是：

```text
Android Gradle Plugin 8.8.0
Gradle 8.10.2
Gradle runtime: JBR 21.0.8
AGP minimum JDK: 17
```

其中 AGP 文档的 JDK 17 是 minimum/default；JBR 21 在相应 Gradle 支持范围内。Android Studio 2026 内置的 JBR 25 不应未经验证直接用于 Gradle 8.10.2。SpatialDesktop 应从 PICO 支持的 2025.1.x 环境打开，并优先保留模板的 `GRADLE_LOCAL_JAVA_HOME`；若模板或 PICO 文档明确选择 17，则使用 17，不为统一旧指南强行改成 21。

Android Studio 和 Gradle 的 Java 版本是两个概念。目录最少的候选是使用 2025.1.x 随附 JBR；最终版本在 Phase 1 以 `SwanTest/` 实际 release 构建冻结，避免无必要的额外 JDK 与 Gradle Daemon。

为了避免把个人机器路径写入仓库：

- 不在提交的 `gradle.properties` 中写 `org.gradle.java.home=C:\...`。
- IDE 内优先选择 `GRADLE_LOCAL_JAVA_HOME`，不要在仓库硬编码本机 JBR 路径。
- 若需要在 PowerShell 命令行构建，可仅为当前终端临时设置 `JAVA_HOME=D:\WorkTools\Development\AndroidStudio2025\jbr`；不必为了命令行再装一套 JDK。

本机 `.gradle\jdks\eclipse_adoptium-25-amd64-windows.2` 不是 PICO 下载，也不是此前调研遗留。它由普通 Android 工程 `D:\Projects\Development\Android\HelloWorld` 的 `gradle-daemon-jvm.properties` 请求：该工程使用 AGP 9.3.1、Gradle 9.5 和 `toolchainVersion=25`。它与 PICO 工程的 JBR 21/Gradle 8.10.2 可以共存，不要把 HelloWorld 的 JVM 配置复制到 SpatialDesktop。

官方说明：[Android 构建使用的 Java 版本](https://developer.android.com/build/jdks?hl=zh-cn)、[AGP 8.8 兼容性](https://developer.android.com/build/releases/past-releases/agp-8-8-0-release-notes)

## 6. 安装 PICO Spatial Plugin

推荐使用 Android Studio 的正常插件渠道：

```text
File → Settings → Plugins → Marketplace
```

搜索 `PICO Spatial`：

- 中国大陆环境选择 `PICO Spatial (CN)`。
- 海外环境选择 `PICO Spatial (Global)`。

点击 Install，按提示重启 Android Studio。除非 Marketplace 无法使用，不要从网盘、聊天附件或不明仓库安装插件 zip。PICO 官方也提供 `Install Plugin from Disk` 作为离线方案，但 zip 仍应从 PICO 官方下载页取得。

插件与 SDK 的 major.minor 版本应对齐。当前路线基线是 PICO Spatial Plugin 6.0.x + Spatial SDK BOM 6.0.0；创建正式项目时，应以插件生成模板里的版本为第一事实来源。

官方说明：[搭建开发环境](https://developer-cn.picoxr.com/document/spatial-sdk/set-up-development-environment/)、[什么是 PICO Spatial Plugin](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-toolkit_pico-spatial-plugin_什么是-pico-spatial-plugin.md)

## 7. 创建 PICO Spatial 项目与依赖下载

安装插件后，从 Android Studio 的 PICO Spatial 项目模板创建工程。模板生成的 Gradle/AGP/Kotlin 版本不要未经验证就随意改新。Windows 项目至少限制到设备实际 ABI：

```kotlin
android {
    defaultConfig {
        ndk {
            abiFilters += "arm64-v8a"
        }
    }
}
```

Spatial SDK 依赖通过标准 Gradle 仓库解析。PICO 官方仓库配置为：

```kotlin
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven {
            name = "VolcengineMaven"
            url = uri("https://artifact.bytedance.com/repository/Volcengine")
        }
    }
}
```

SDK 使用 BOM 锁定：

```kotlin
dependencies {
    implementation(platform("com.pico.spatial:bom:6.0.0"))
    implementation("com.pico.spatial.core:core")
    implementation("com.pico.spatial.ui:platform")
    implementation("com.pico.spatial.ui:foundation")
}
```

这些 AAR/POM 会进入 Gradle User Home，与普通 AndroidX/Google 依赖一样管理；不会另建一套隐藏的“PICO SDK 安装目录”。

当前 G1 探针使用 AGP 8.8.0 + compileSdk 36 能构建并已在真机通过，但 Android 官方把 AGP 8.8 的最高正式测试 API 标为 35，所以探针存在 `android.suppressUnsupportedCompileSdk=36`。这只说明该探针可用，不代表应把警告长期带入产品。正式项目创建时按以下顺序决定版本：

1. 先采用 PICO Spatial Plugin 6.0.x 当前模板生成的版本。
2. 再核对 Android 官方 AGP/API 兼容表。
3. 若二者仍不一致，保留最小复现并向 PICO 确认，不用“能编过”替代兼容性结论。

官方说明：[创建并运行 Spatial 项目](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_快速开始_第二步：创建并运行-spatial-项目.md)、[项目结构与依赖配置](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_项目结构与依赖配置.md)

## 8. 使用 Gradle Wrapper，不单独安装 Gradle

仓库应该提交：

```text
gradlew
gradlew.bat
gradle\wrapper\gradle-wrapper.jar
gradle\wrapper\gradle-wrapper.properties
```

构建时执行项目自己的 `gradlew.bat`。Wrapper 会下载 `gradle-wrapper.properties` 声明的版本，无需把 Gradle 安装到 `Program Files` 或随意解压到别处。推荐使用体积较小的 `-bin.zip`，并在正式仓库补充 `distributionSha256Sum` 校验。

官方说明：[Gradle Wrapper](https://docs.gradle.org/current/userguide/gradle_wrapper.html)

## 9. Arch Linux ARM、PRoot、Mesa、Smithay 的下载原则

这些不是 Android Studio SDK，不应塞进 `D:\SDK\Android`。

### 9.1 Arch Linux ARM rootfs

需求指定的上游入口是：

```text
http://os.archlinuxarm.org/os/ArchLinuxARM-aarch64-latest.tar.gz
```

正式构建应由可审计脚本下载到明确的大文件缓存，例如：

```text
D:\DevCache\SpatialDesktop\downloads\archlinuxarm\
```

然后完成签名校验、记录最终镜像 URL、SHA-256、下载日期和上游签名 key。不要把未经固定的 `latest` 文件直接提交进 Git，也不要放到 Android SDK 目录。

### 9.2 PRoot、Mesa、Smithay

- PRoot 从 Termux/PRoot 上游源码按固定 commit 构建，最终二进制由 Gradle 打包；不要求安装 Termux App。
- Smithay 使用 Cargo 锁定版本/commit，`Cargo.lock` 提交仓库。
- Mesa/Turnip 使用固定源码版本和可复现构建参数，产物进入项目的 staged runtime，不直接修改电脑系统库。
- 下载缓存可统一放在 `D:\DevCache\SpatialDesktop`；只有许可证、补丁、锁文件、校验清单和构建脚本进入 Git。

正式开始原生构建前，再决定是否将 `CARGO_HOME`、`RUSTUP_HOME` 迁到数据盘。不要现在为了尚未使用的工具预装大套件。

## 10. 项目中哪些目录可以删除

关闭 Android Studio 并确认没有构建运行后：

|目录|含义|可否删除|
|---|---|---|
|项目根目录下 `.gradle\`|项目级 Gradle 状态/缓存|可以；下次同步重建|
|各模块 `build\`|编译产物|可以；下次构建重建|
|项目 `local.properties`|本机 SDK 路径|可重建，但通常保留在本机且不提交|
|`D:\DevCache\Gradle\caches` 或用户 `.gradle\caches`|全局依赖/编译缓存|可以，但会大量重新下载；仅故障排查或腾空间时清理|
|Gradle `wrapper\dists`|Wrapper 下载的 Gradle 分发包|可以，但下次构建会重新下载|
|`D:\SDK\Android` 子目录|SDK/NDK 正式安装|不要手删；从 SDK Manager 取消勾选卸载|
|Android Studio 插件|IDE 插件|从 Plugins → Installed 中卸载|
|指定 JDK 目录|独立 JDK 安装|先在 Gradle 设置中改用别的 JDK，再删除该确切目录|

`gradlew clean` 只清理模块构建输出，不会清理全部全局下载缓存。不要用“一键清空用户目录”式脚本处理开发环境。

## 11. 安装后最小自检

在项目目录的 PowerShell 中运行：

```powershell
.\gradlew.bat --version
adb devices -l
```

第一条应看到项目声明的 Gradle 版本以及模板实际选择的受支持 JVM（当前候选 JBR 21，也允许模板验证通过的 JDK 17）；第二条应看到 PICO 设备为 `device` 状态。再在 Android Studio 中完成一次 Gradle Sync，并检查：

1. `local.properties` 的 `sdk.dir` 指向 `D:\SDK\Android`。
2. `gradle-wrapper.properties` 的 Gradle URL 是项目锁定版本。
3. Gradle JVM 解析到项目明确冻结的 JDK/JBR，不是偶然从 2026 IDE、系统 `Path` 或其它工程找到 JDK 25。
4. 依赖解析只包含 Google、Maven Central、Gradle Plugin Portal 和 PICO 官方 Volcengine 仓库。
5. APK 仅含 `arm64-v8a` 原生库。

## 12. 本轮实际下载与清理审计

### 12.1 正常渠道、保留

- Android Build-Tools 35.0.0：由 Android Gradle Plugin/SDK Manager 安装在现有 `D:\SDK\Android`，保留。
- Gradle 8.10.2：由项目 Gradle Wrapper 下载到标准 Gradle 缓存，保留。
- Android Gradle Plugin、Kotlin 插件和 AndroidX：来自 Google Maven、Maven Central 或 Gradle Plugin Portal，保留标准缓存。
- PICO Spatial SDK 6.0.0 AAR/POM：来自 PICO 官方文档指定的 Volcengine Maven，保留标准 Gradle 缓存。
- G1 探针源码和 Wrapper：属于可复现验证材料，保留在仓库；其项目 `.gradle` 和 `build` 已删除。

### 12.2 非最终安装方式、已经清理

- 在兼容版 Android Studio 尚未安装时，为绕开 2026 IDE 的 JBR 25 与 Gradle 8.10.2 不兼容而临时下载的 Temurin JDK 17：已删除专用目录，共约 303 MiB。现在直接使用 2025.1.4 内置 JBR 21。
- 为临时 SSH 调研安装到独立目录的 Python Paramiko 及其本轮 pip HTTP 缓存：已删除，共约 22 MiB；未清空电脑原有的其它 pip 缓存。
- Termux SSH 临时 key、known_hosts 和辅助脚本：已删除。
- PICO G1 探针生成的项目级 `.gradle`、模块 `build` 和 APK：已删除，约 75 MiB；源码仍可由正规环境重建。
- release 边界探针的临时 `build`、APK、签名 key 与 idsig：已删除；源码和构建脚本保留，可在需要复核时重建。
- 探针的机器专用 `local.properties` 与空 ADB 临时目录：已删除；Android Studio 会按已选择的 SDK 位置重新生成前者。
- 探针中曾硬编码的临时 JDK 路径：已从 `gradle.properties` 移除。

后续不会再为了调研静默安装第二份 JDK 或把大型上游产物散落到用户目录。需要新增 JDK、NDK、Rust、rootfs 或大型源码缓存时，先按本指南选定位置并记录来源。

## 13. 建议的实际安装顺序

1. 确认 Android Studio 与 `D:\SDK\Android` 正常，不重复安装。
2. 若希望移动 Gradle 缓存，先设置 `GRADLE_USER_HOME`，否则接受标准用户 `.gradle` 目录。
3. 在 Android Studio 2025.1.4 中优先保留模板的 `GRADLE_LOCAL_JAVA_HOME`；先用 wrapper 验证实际 JVM，再决定是否需要调整，不为本项目无依据另行下载 JDK。
4. 通过 SDK Manager 只补齐 API 36、Platform-Tools、Build-Tools 35.0.0；NDK 等到 G0/G2 开始时再锁版本安装。
5. 从 Marketplace 安装 `PICO Spatial (CN)`。
6. 用 PICO 模板创建正式工程，对齐 Spatial Plugin/SDK 6.0.x。
7. 运行最小自检；确认路径后再开始下载 rootfs、PRoot/Mesa/Smithay 源码。

这样做可以把 IDE、SDK、JDK、依赖缓存和项目大文件分开管理；任何一层都能单独升级或删除，不需要靠猜测判断某个目录是不是“垃圾”。

## 14. Phase 1 冻结矩阵（2026-08-14 实测）

Phase 1 以 `SpatialStudio/` 模板实际版本构建成功并冻结（`versions/manifest.json` 单一来源）：

|项|值|说明|
|---|---|---|
|Gradle|8.13|wrapper + `distributionSha256Sum` 校验|
|AGP|8.13.2|支持 compileSdk 36，无需 suppress 标志|
|Kotlin|2.0.0|模板值|
|JDK|JBR 21.0.8|`D:\WorkTools\Development\AndroidStudio2025\jbr`；命令行经 `SD_JAVA_HOME` 或脚本默认值|
|compileSdk/targetSdk|36|minSdk 35；G1 已证 SDK 6.0.0 + targetSdk 36 组合真机可用|
|NDK|29.0.13599879|Gradle `ndkVersion` 显式锁定|
|PICO BOM|6.0.0|Volcengine Maven|
|rustc/cargo|1.88.0|`native/rust-toolchain.toml` 锁定 + `aarch64-linux-android` target|
|cargo-ndk|4.1.2|注意 4.x 平台参数是大写 `-P`（旧文档的 `-p` 已废弃）|

命令行管线（`scripts/`，全部 PowerShell 5.1+，不硬编码 serial/密码/个人路径）：

- `build.ps1 -Configuration Debug|Release|Both`：clean + assemble + test + `checkModuleBoundaries` + `llvm-readelf` 校验（AArch64、LOAD 对齐 0x4000）。
- `install.ps1 -Configuration Debug|Release`：安装 + `am start`；Release 强制校验 `SpatialStudio/keystore/keystore.properties` 存在（拒绝 debug 签名冒充）。
- `smoke.ps1 -Configuration Debug|Release`：安装→启动→（Debug）broadcast 驱动占位容器开/关→采集 logcat/dumpsys→断言→`tmp/smoke-<ts>/report.txt` PASS/FAIL。
- `gen-keystore.ps1`：幂等生成 `keystore/spatialdesktop.jks`（RSA 2048, alias spatialdesktop）+ properties；keystore 为 gitignored 本机资产，CI 编译落回 debug 签名但仅限编译。

Rust 约定：产物 `native/target/` 不提交；`libspatial_native.so` 经 Gradle `cargoBuildNative`+`syncNativeJni` 进入 `app/build/rustJniLibs/arm64-v8a/`，不落源码树；`Cargo.lock` 提交。
