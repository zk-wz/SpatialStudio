# ArtifactStore（已停用）

2026-10-04用户因带宽按量计费取消该轻量服务器制品暂存方案。它不再是应用中心依赖，
当前应用测试全部在WSL本地目录服务与独立Python HTTPS文件夹中完成。

- 本地开发者密钥/签发副本、known_hosts、锁与旧缓存已删除；远端默认配置/证书已移除。
- 正式上传/同步、部署和管理员入口已禁用；保留实现与完成记录只供历史追溯。
- **远端停服尚未确认**：两次SSH均被服务器关闭，需要用户通过云控制台停用项目服务。

[停用事实与控制台命令](docs/retirement.md)；[历史验证](docs/validation.md)；
[历史与停用TODO](docs/TODO.md)。当前方案见 [应用中心](../AppCenterServer/README.md)。
