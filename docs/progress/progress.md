# SpatialDesktop 当前进展

> 更新：2026-10-04；完整任务状态见阶段 TODO。

## 当前阶段

Phase 1～5 底座已完成；Phase 6、6.1、6.2、6.3 进行中。
G3-A/G3-B 的 L1 路径通过基线验证，G4=L2 在目标设备链路不可用。
完整输入/恢复、ARM 中断矩阵、性能及 Release/头显验收仍开放。

`AppCenterServer/` 的目录进程分发签名元数据和 HTTPS 直链；独立本地 Python HTTPS
进程读取 `downloads/appcenter/packages/`。真机通过两个 USB reverse 访问本地服务。
正式文件宿主计划采用 GitCode，真实 URL 待提供。

NOTE 的九入口已制作为 testing 候选：Mousepad、Thunar、GIMP、mpv、imv、LibreOffice
Writer/Calc/Impress 与 Chromium。当前签名发布 `note-apps-links-20261004`，完整共享 ZIP
约873MiB/323包；七个应用包逐款真机安装/离线卸载/缓存重装通过，LO三入口联动恢复。
APK guest desktop绝对软链接扫描已修，内置512px公开图标/来源许可；imv为项目矢量。
启动期间同入口按钮跨页禁用，真机双提交BUSY与终态恢复通过，只出现一个Mousepad窗口。
内置终端不可下载安装/卸载。Debug基础smoke通过，无清数据；完整应用审核/头显仍开放。
Chromium此前基础网页已证，但实际L0/GPU初始化失败、沙箱禁用，仍未定位；本轮未重做
7002/7003或G3/G5全矩阵。证据见 [应用中心验证](../research/appcenter-direct-links-validation-20261004.md)。

## 下一步

- P6.3-010：定位Chromium 153 GPU初始化失败，再验中文输入/媒体/浏览器下载和头显。
- 用户验证Mousepad编辑保存、正常关闭和空间体验，推进P6.3-002/P6.1-009。
- P6.1-006/007：下载取消、空间准入及实际中断恢复。
- SRV-A3-003：真实 GitCode 直链、匿名访问、TLS/CDN、续传及失效链接。
- SRV-A4-005：元数据保留和直链失效恢复。

本地服务与 NOTE 九入口安装状态保留供手测；配置见
[本地使用](../../AppCenterServer/docs/local-testing.md)。Release 交由用户使用正式 keystore，
命令、换签数据清除和目视验收范围见 [验证说明](../research/appcenter-direct-links-validation-20261004.md)。
