# SpatialDesktop 当前进展

> 更新：2026-10-04；详细状态在各阶段 TODO，本页不复制清单。

## 当前阶段与事实

Phase1～5 历史基础完成；**Phase6、6.1、6.2、6.3 均未完成**。G3-A/G3-B 历史在L1通过，
G4=L2闭死；通用性能、完整输入/恢复、ARM中断矩阵及最终头显/Release仍开放。

本轮按用户新授权仅在ADB真机联调，未操作模拟器。最新Debug已安装；初次签名冲突换装
清除了原设置/rootfs/home，APK离线基础环境恢复READY，原个人文件/额外软件未恢复。
最终基础Debug smoke通过，未跑完整G3/G5/性能矩阵。

`AppCenterServer/` 已在当前WSL持续运行testing只读服务，USB reverse使真机可达。
首款Mousepad 0.7.0-1完整签名集合141包、约483MiB；客户端已接固定来源、验签/缓存、
实际安装索引、安装和离线卸载。真机完整安装管理循环及首屏通过，**仍为candidate，
尚未完成应用审核**。终端始终是APK内置离线应用，不进入下载目录，禁止商店卸载。
详见[首款真机证据](../research/appcenter-first-device-validation-20261004.md)。

独立[ArtifactStore](../../ArtifactStore/README.md) 的轻量服务器密钥上传/下载已验证；
它是开发者制品暂存服务，不代替签名应用分发。目前该新集合没有上传为多人共享制品，
ART-S2 的完整初始化/更新和真实审核准入仍开放。

## 当前交付与下一步

- `P6.1-013` 安装管理功能切片完成：已安装列举、确认安装、离线卸载、缓存重装；
  7002/7003保护通过。bwrap文件冲突、运行中ELF重写与GPG生命周期故障已修复并记录。
- 当前保留Mousepad已安装和一个空白窗口、本地服务/USB转发，交由用户手测中文编辑、
  保存重开、正常关闭以及应用中心卸载重装。USB/ADB断开后重跑
  `python3 AppCenterServer/scripts/device.py`；服务入口见[本地说明](../../AppCenterServer/docs/local-testing.md)。
- 用户反馈后收敛 `P6.3-002`、`P6.1-009`、`SRV-A3-001`；未完成输入保存/头显和全矩阵前
  不标已验证，不切stable。后续可供给imv图片查看器等下一款，终端不改成下载应用。
- 继续补 `P6.1-006/007` 下载取消/空间准入与真实中断恢复、`P6.2-002/003` ARM异常子树
  和原始keyring再升级、服务器stable/切版/配额，再做ART-S2共享与后续A4远端迁移。

本轮Release未构建/安装，仍由用户测；正式keystore、换签清数据与Release静态smoke命令
及不会覆盖的头显项见[验证报告](../research/appcenter-first-device-validation-20261004.md#复现手测与清理)。
当前testing来源不进入Release，请先保留Debug完成本轮手测。后续设备动作等待用户反馈。
