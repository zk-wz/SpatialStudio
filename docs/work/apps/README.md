# 应用审核与兼容问题

[全部维护事项](../README.md) · [接入指南](../../guides/APP-CENTER.md) · [问题记录格式](../../progress/todo-format.md#应用问题记录) · [服务供给](../../../AppCenterServer/docs/TODO.md)

按名称找到应用，在同一条目查包版本、审核进展、未解决问题和已验证的修复。应用中心的分类、安装和启动策略另见[目录与入口](../catalog.md)、[包事务](../packages.md)。

| 类别 | 应用与共用能力 |
|---|---|
| [办公与写作](office.md) | [WPS Office](office.md#wps-office)、LibreOffice Writer / Calc / Impress、Mousepad、Obsidian、Typora |
| [阅读与文献](reading.md) | Evince、Okular、Papers、Zotero |
| [文件与工具](files.md) | 内置文件管理器、Thunar、File Roller、KeePassXC、Transmission |
| [媒体与创作](media.md) | SpatialStudio 播放器、mpv、imv、GIMP、Inkscape、Krita、Audacity、[FilmCraft](media.md#用户安装的视频编辑器)、Blender |
| [浏览器](browsers.md) | Chromium 特供版、Firefox、跨应用兼容与保护复核 |
| [社交与协作](communication.md) | [飞书](communication.md#飞书)、[网易邮箱大师](communication.md#网易邮箱大师)、微信、QQ Linux、Discord、Slack |
| [终端与远程](remote.md) | foot、Termius、Tabby、Moonlight、Remmina |
| [开发工具](development.md) | Visual Studio Code、Geany、Kate、Postman、Codex、DeepSeek Harness |
| [游戏与 Wine](games.md) | osu!、Wine 公共运行时、植物大战僵尸融合版、魔女的夜宴、千恋万花 |

## 如何记录一款应用

1. 复用原 ID；新应用在所属类别新增未勾选条目。优先处理 P0、P1，P2 保留扩展需求。固定来源、版本、许可、runtime、release 与有效 profile，软件包架构只用 aarch64 或 any。按[供给规范](../../../AppCenterServer/apps/README.md)在 `AppCenterServer/apps/<应用>/` 维护构建、版本和补丁理由，产物留在对应 workspace，版本选择生成 APK 安装与启动注册表。依赖包和基础终端命令不单独计入已审核 GUI 应用。
2. 新入口以 `unverified` 接入，写明实际来源、安装与启动配置、代表性操作、结果和限制。旧签名目录及本地 HTTPS 测试结果只覆盖对应版本。当前下载摘要、签名和缓存边界见[制品检查](../../guides/ARTIFACT-VALIDATION.md)。普通 Guest 复用 Wayland 链，不在合成器按应用名修补。安装与普通卸载遵守统一包事务，注明共包影响，保护 home 和文档；内置终端随离线资产维护。
3. 服务供给与客户端部署完成、管理员确认该版本和适配可用、有证据与限制记录，才勾选并同步客户端 `validation=verified`。LibreOffice 各入口分别确认，共享包只存一份。用户停止补测后只完成已授权部署和记录。自动矩阵、平台 GPU、安全、性能、头显及 APK Release 独立验收。
4. 故障先记录触发条件和证据，按[协作约定](../../../AGENTS.md)核对宿主权限、SRT、Guest 公共环境与共享平台后再考虑应用自身。问题表跟随应用；已解决的保留原编号、摘要和证据，共同根因引用同一份分析。能力不足记录实际限制及解除条件，不能绕过保护或把构建成功算作可用。Blender 等可行性失败保留失败及下一实验，必要时延期。新版本、实质适配变化或新故障重新评估受影响项。

## 审核范围

旧配置的十一个可下载入口和内置 foot 曾获管理员确认。复核后客户端 1.0.7 的保护恢复配置重新标为 `unverified`，受影响条目重新开放；旧确认不转授新启动契约。首批要求 P6.3-001～010 和 P6.3-012、017、019 全部满足共同验收，不必等 Blender。首批通过不代表其余应用完成，后续供给与依赖回归见[共存与回归](../performance.md)。
