# 专题工具与官方资料

[协作与维护](README.md)

按任务加载宿主提供的对应 skill 和必要引用，不因普通打开应用或无关操作扩张专项流程。所有子目录 AGENTS、阶段任务、操作指南及插件/skill 中的测试、启动、真机回归与取证要求，均受[交付授权](DELIVERY.md)的当前会话授权边界约束；它们定义验收证据，不授权 Agent 自动执行。未获测试授权时完成静态修改、构建与仅安装，把运行项交用户手动测试，不因 skill 要求验证而自动测试或阻止交付。新建或实质修改 skill 时使用宿主提供的 `skill-creator`，同步引用、UI 元数据和触发规范，不纳入初始化占位内容。

启动、恢复或检查本地应用中心，以及处理头显“尝试访问应用服务失败”时，自动读取并应用[应用中心服务 skill](../../.agents/skills/spatialstudio-appcenter/SKILL.md)。

生成、上传或核对远程应用中心 OTA 目录时，自动读取并应用[OTA 目录发布 skill](../../.agents/skills/spatialstudio-ota-publish/SKILL.md)；目录准备不自动授权远程发布。

处理 PICO 中国区 Space Program / Vibe Lab 源码导出、云构建排障、独立验包、更新 `vibelab` 分支或查询送审提交时，自动读取并应用[Vibe Lab 交付 skill](../../.agents/skills/spatialstudio-vibelab/SKILL.md)。默认由用户手动送审；源码准备不授权 Git 推送，Git 推送不授权上传草稿或提交审核。

## 7.1 PICO 官方资料

涉及 PICO OS 6、Spatial SDK、WindowContainer/Stage、空间模式、Spatial UI、生命周期、焦点、Plugin/Editor/Emulator 或 SDK 兼容时，使用宿主提供的 PICO Spatial skill（如 `spatial-sdk-guideline`、`pico-cli`）。联网读取官方中文 llms.txt 与直接相关页面，核对语料版本和真机证据；网络失败按 skill 有界回退并注明未证明项，不整套复制动态语料。

处理单款软件收录、配方、补丁与审核时使用[应用供给 skill](../../.agents/skills/spatialstudio-app-release/SKILL.md)。应用收录与 Android 正式版发布不共享授权。
