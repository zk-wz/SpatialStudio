# SpatialDesktop 当前进展

> 更新：2026-10-04；完整任务状态见阶段 TODO。

## 当前阶段

Phase 1～5 底座已完成；Phase 6、6.1、6.2、6.3 进行中。
G3-A/G3-B 的 L1 路径通过基线验证，G4=L2 在目标设备链路不可用。
完整输入/恢复、ARM 中断矩阵、性能及 Release/头显验收仍开放。

`AppCenterServer/` 的目录进程分发签名元数据和 HTTPS 直链；独立本地 Python HTTPS
进程读取 `downloads/appcenter/packages/`。真机通过两个 USB reverse 访问本地服务。
正式文件宿主计划采用 GitCode，真实 URL 待提供。

Mousepad 0.7.0-1 / Chromium 153.0.8010.36-1 为 testing 候选，schema v2完整依赖ZIP约607MiB。
Chromium Debug真机HTTPS下载、安装、离线卸载/缓存重装、基础网页与正常关闭通过；
实际窗口为L0，GPU初始化失败尚未定位，浏览器沙箱禁用，完整审核未完成。
本轮基础smoke通过，未重复7002/7003或G3/G5全矩阵。
终端为 APK 内置离线应用，不可下载安装或商店卸载。
编辑保存、头显及最新 APK 的完整 G3/G5 矩阵尚未验证。
证据见 [应用中心验证](../research/appcenter-direct-links-validation-20261004.md)。

## 下一步

- P6.3-010：定位Chromium 153 GPU初始化失败，再验中文输入/媒体/浏览器下载和头显。
- 用户验证Mousepad编辑保存、正常关闭和空间体验，推进P6.3-002/P6.1-009。
- P6.1-006/007：下载取消、空间准入及实际中断恢复。
- SRV-A3-003：真实 GitCode 直链、匿名访问、TLS/CDN、续传及失效链接。
- SRV-A4-005：元数据保留和直链失效恢复。

本地服务和Chromium/Mousepad安装状态保留供手测；配置见
[本地使用](../../AppCenterServer/docs/local-testing.md)。Release 交由用户使用正式 keystore，
命令、换签数据清除和目视验收范围见 [验证说明](../research/appcenter-direct-links-validation-20261004.md)。
