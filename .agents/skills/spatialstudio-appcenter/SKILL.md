---
name: spatialstudio-appcenter
description: 启动、恢复或查询 SpatialStudio 本地应用中心服务，处理头显“尝试访问应用服务失败”、USB 反向转发和本地应用供给缺包或版本差异。
---

# SpatialStudio 应用中心服务

用户要求开启或恢复应用中心，或反馈头显“尝试访问应用服务失败”时，从项目根目录执行以下命令。

```bash
python3 AppCenterServer/scripts/service.py start
```

该命令可重复执行。已有健康服务继续运行，命令会恢复配置所需的 USB 反向转发及 Windows 到 WSL 的回环转发，从头显检查 HTTP、HTTPS、实际应用目录、版本直链和可用安装包的单字节 Range，并启动断线自动恢复守护。USB 供给以 `device_ready=true` 和守护运行结果作为交付依据。设备离线时，主机服务和守护继续运行，报告脚本给出的具体原因及设备仍待恢复的状态。

头显场景始终使用默认完整命令。只有用户明确只在主机部署或检查时才加 `--host-only`。纯状态查询使用 `python3 AppCenterServer/scripts/service.py status`，查询发现头显链路故障且用户要求恢复时执行完整启动。

启动和状态命令均报告供给统计、缺包及版本差异。最新版按 `AppCenterServer/apps/defaults.json` 选择的项目供给版本说明。缺包只影响对应应用，按用户要求才补下载。部署检查限于服务连通和下载路径，不启动应用、不安装 APK 或触发 Guest 包事务。配置、日志与补包见[应用中心操作指南](../../../docs/guides/APP-CENTER.md)。
