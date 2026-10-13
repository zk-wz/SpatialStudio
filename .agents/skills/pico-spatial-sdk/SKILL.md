---
name: pico-spatial-sdk
description: 针对 SpatialStudio 中依赖 PICO OS 6 或 PICO Spatial SDK 的调研、实现、评审和诊断，按需联网读取官方 llms.txt 与相关 Markdown/API 页面，并把文档结论与真机证据分开。普通 Android、Linux 或 Wayland 工作若不依赖 PICO 行为则不要使用。
---

# PICO OS 6 / Spatial SDK 官方资料学习

当前开发阶段，涉及APK的构建、安装、实验、诊断和回归统一使用Debug；本地testing目录、开发CA及调试入口只用于Debug。除用户当轮明确要求Android Release专项外，不构建、安装、运行Release smoke或在交付中附带Release换装命令。目录releaseId、软件包发布和Guest优化构建不等于Android Release。

以当前官方资料约束 PICO 相关决策，不把仓库摘要、旧 API 页面、模拟器现象或成功编译误当成目标设备事实。

## 适用边界

在任务涉及以下任一内容时使用本 skill：

- PICO OS 6、Swan、Shared Space 或 Full Space；
- PICO Spatial SDK 的依赖、入口、容器、生命周期、状态、UI 或输入；
- `WindowContainer`、Stage、Surface、空间焦点、恢复、关闭或布局；
- PICO Spatial Plugin、Editor、Emulator、性能与调试；
- SDK 升级、兼容性、官方能力边界或 PICO 专有 API。

仅涉及通用 Android API、guest Linux、PRoot、Wayland、Mesa 或 Smithay，且结论不依赖 PICO 行为时，不要调用本 skill。

## 必须完成的学习任务

1. 先把问题收敛为一个可回答的 PICO 事实，写明需要的证据和停止线。读取仓库根 `AGENTS.md`、当前 phase，以及已被本任务实际用到的真机分册；不要通读无关研究。
2. 本会话首次依赖 PICO 官方事实，或版本/行为可能变化时，联网读取中国大陆中文官方索引：
   `https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt`。
   确认索引声明的 PICO OS / Spatial SDK 语料版本，再按问题进入直接相关页面。不要只引用搜索摘要或未打开的链接。
3. 只学习会改变实现、验证或路线的页面。需要选页时读取 [官方文档路由](references/document-routing.md)；不要批量抓取或把整套官方手册复制进仓库。
4. 版本、升级或兼容问题必须同时核对更新说明与升级文档。精确 API 签名优先核对同版本官方 API/Markdown 和 Maven sources；不得把 `0.11.7` 等旧版 API 页面无说明地当作 `6.0.0` 事实。
5. 将官方结论对照本项目冻结的 BOM、Android 16/API 36、PICO OS 6.1.0、arm64-only、Planar Window 和真机约束。文档与真机冲突时保留失败事实，按仓库权威顺序处理。
6. 开始产品代码前输出或记录：查阅页面、语料/SDK 版本、访问日期、能证明什么、不能证明什么，以及是否需要最小真机实验。只有达到停止线才结束调研。
7. 若结论改变架构、Gate、阶段任务或设备事实，按根 `AGENTS.md` 更新对应 roadmap、phase、progress 或 device-validation 分册；普通查阅不为留痕而修改无关文档。

## 来源与证据纪律

- 目标设备 release 真机证据高于官方资料；官方资料高于可复现社区实现；仓库中的早期 AI 推断只可追溯。
- 官方文档证明接口和声明的语义，不能单独证明真机出图、焦点、Surface 时序、SELinux、性能、热或稳定性。
- Plugin、Editor 和 Emulator 页面只能证明工具工作流；运行时结论需要 SDK 运行时文档或真机证据。
- 构建成功、AAR 可解析、容器创建成功和画面真实提交是不同证据层级，必须分别描述。
- 引用具体页面的直接 URL，并记录实际访问的版本/日期；不要只写“见官方文档”。

## 网络与版本失败处理

中国大陆中文索引失败时，依次尝试全球中文、中国大陆英文或全球英文入口，具体地址见文档路由。每个入口只做一次有界重试，禁止无限抓取。

所有官方入口都不可用时：

1. 检查项目内当前代码、版本清单、已提交研究和已经存在的 Gradle sources；
2. 将“当前官方状态未联网核验”列为未证明，不用旧摘要伪装成最新事实；
3. 如果缺失事实会改变接口、架构或真机安全边界，暂停相关改动并向用户说明阻塞；否则只完成不依赖该事实的工作。

SDK 制品必须由项目 Gradle/Maven 配置解析到项目内缓存。不要手工把 AAR、sources 或官方文档下载到项目外，也不要把动态文档快照提交进 Git。
