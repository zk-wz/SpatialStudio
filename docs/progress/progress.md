# SpatialDesktop 当前进展

> 更新：2026-10-04；详细状态在各阶段TODO，本页不复制清单。

## 当前阶段与事实

Phase1～5历史基础完成；**Phase6、6.1、6.2、6.3均未完成**。G3-A/G3-B历史L1通过，
G4=L2闭死；通用性能、完整输入/恢复、ARM中断矩阵与最终头显/Release仍开放。

本轮改为签名直链分发：AppCenterServer目录进程只保存元数据，不存/传包；独立Python
HTTPS进程提供`downloads/appcenter/packages/`的ZIP。两个本地进程持续运行，经统一
ADB的两个USB reverse可被真机访问。正式文件宿主计划为GitCode，真实URL尚未提供。

最新Debug已安装，schema v2的Mousepad 0.7.0-1完整依赖ZIP约483MiB；真机直接下载、
安装/列举/离线卸载/缓存重装、7002/7003与基础smoke通过。旧包服务驻留时换源保护拒绝，
重启Debug后安全迁移。本轮没有清设置/rootfs/home或操作模拟器；此前换签重置历史不变，
原个人内容仍未恢复。候选未晋升已验证，本轮没有重测编辑保存/头显或完整G3/G5矩阵。
终端保持APK内置离线应用，不可下载安装/商店卸载。
见[直链重构证据](../research/appcenter-direct-links-validation-20261004.md)。

## 当前交付与下一步

- 原P6.1-013安装管理切片重验；新增P6.1-014、SRV-A1-005、SRV-A2-006～008完成，
  不等同完整阶段。目录流量观测158088字节，完整506616167字节ZIP由独立文件宿主承担。
- 保留Mousepad已安装、双进程与USB转发供用户手测；配置和启动命令见
  [本地说明](../../AppCenterServer/docs/local-testing.md)。用户反馈后收敛P6.3-002/P6.1-009。
- 后续SRV-A3-003用用户真实GitCode直链验匿名/TLS/CDN/失效和安装；P6.1-006/007继续
  下载取消/空间准入/真实中断恢复，SRV-A4-005做元数据保留/失效链接，不恢复服务器存包。
- 旧ArtifactStore支线取消，ART-S2及服务器包配额/GC任务标取消；本地旧密钥/配置/CA已删，
  旧入口禁用。**远端SSH两次关闭连接，停服/密钥撤销未确认**，ART-S3-002阻塞；
  [控制台停用命令](../../ArtifactStore/docs/retirement.md)。当前测试不依赖/访问旧包服务器。

Release本轮未构建/安装，交由用户；正式keystore、换签清数据、构建/安装/静态smoke命令
及未覆盖的头显项见[报告](../research/appcenter-direct-links-validation-20261004.md#复现release交接与清理)。
本地testing/开发CA不进入Release，当前继续保留Debug手测，交付后设备操作等待用户反馈。
