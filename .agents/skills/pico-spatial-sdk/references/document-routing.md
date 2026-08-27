# PICO Spatial SDK 6.0 官方文档路由

仅在需要选择官方页面或入口故障时读取本文件。链接指向 PICO 提供的 LLM 友好 Markdown；先读与问题直接相关的少量页面，再根据页面链接深入。

## 索引入口

|区域与语言|URL|
|---|---|
|中国大陆中文（默认）|https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt|
|全球中文|https://developer.picoxr.com/llmstxt/document/spatial/zh/llms.txt|
|中国大陆英文|https://developer-cn.picoxr.com/llmstxt/document/spatial/en/llms.txt|
|全球英文|https://developer.picoxr.com/llmstxt/document/spatial/en/llms.txt|

官方关于向模型提供资料的说明：
https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_面向-ai-的大语言模型资源.md

## 按问题选页

|问题|先读|必要时再读/搜索词|
|---|---|---|
|平台心智模型|`spatial-sdk_了解-pico-spatial-sdk-和空间应用.md`|`Shared Space`、`Full Space`、`空间应用`|
|Planar/Volumetric/Stage 选择|`spatial-sdk_空间容器_了解空间容器-&-空间状态.md`|`WindowContainer`、`Stage`、`裁剪`|
|项目入口与 Gradle 依赖|`spatial-sdk_项目结构与依赖配置.md`|`SpatialAppScope`、`SpatialLaunchActivity`、`BOM`|
|声明、打开、关闭或恢复窗口|`spatial-sdk_空间容器_管理-windowcontainer_声明-windowcontainer.md`|`打开或关闭 WindowContainer`、`tag`、`restore`|
|容器生命周期、焦点与可见性|`spatial-sdk_空间容器_管理-windowcontainer_管理-windowcontainer-的生命周期和状态.md`|`isFocused`、`isOnstage`、`isSighted`|
|Spatial UI、布局与毛玻璃|`spatial-ui_spatial-ui-概览.md`|`backgroundMaterial`、`毛玻璃`、`窗口约束`|
|输入和交互|`spatial-sdk_交互_3d-物体的基础交互.md`|`手势`、`拖拽`、`hittest`|
|性能、Trace 与高清 UI|`spatial-sdk_性能与调试_概览.md`|`性能优化`、`Trace`、`高清 UI`|
|Plugin、Editor、Emulator|在索引中搜索对应工具名|`与真机的差异`、`Spatial Tools`|
|SDK 升级或行为变化|`spatial-sdk_更新说明.md`|`spatial-sdk_升级-sdk.md`、`迁移 Android 应用`|
|追踪与环境感知|在索引中搜索 `DataProvider` 或具体能力|`手部追踪`、`空间锚点`、`空间网格`|
|空间音视频|先读相应概览|`SpatialAudioTrackExtension`、`VideoComponent`、`VideoPlayerComponent`|

将表中的文件名拼接到默认中文基址：
`https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/`。

## API 与 Maven sources

- API 参考入口：https://developer-cn.picoxr.com/spatial-api/index.html
- 官方 Maven 仓库：https://artifact.bytedance.com/repository/Volcengine
- 当前项目版本源：`SpatialStudio/gradle/libs.versions.toml`
- 当前项目仓库配置：`SpatialStudio/settings.gradle.kts`

API 参考页面可能仍显示旧版本号。先核对页面版本选择器；找不到匹配版本时，以同版本 Markdown、Maven sources 和真机实验共同收敛，不跨版本猜测签名。

## 项目证据入口

- 当前阶段与下一步：`docs/progress/progress.md`
- 架构/Gate：`docs/progress/roadmap.md`
- 真机事实索引：`docs/research/device-validation.md`
- Android/PICO 工具链：`docs/research/development-environment.md`
- 综合路线与官方链接：`docs/research/technical-route-analysis.md`
- PICO 窗口适配器约定：`SpatialStudio/spatial-window-host/AGENTS.md`

只有本任务实际涉及相应内容时才读取这些文件；不要以本路由表替代根 `AGENTS.md` 的按任务阅读规则。
