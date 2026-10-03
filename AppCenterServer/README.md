# 应用中心签名直链服务

服务器仅发放签名目录与应用的HTTPS直链，**不存储、代理或转发安装包**。
客户端直接下载完整依赖ZIP并校验，再交给既有libalpm安装。终端保持APK内置。

当前本地测试分为两个进程：只发目录的服务，以及独立Python HTTPS包文件夹。
Mousepad 0.7.0-1仍是testing候选；真实GitCode直链需提供后另行验证，不使用旧轻量
服务器、开发者密钥或ArtifactStore同步。

- [本地搭建与使用](docs/local-testing.md)
- [功能设计](docs/plan.md)
- [唯一服务器TODO](docs/TODO.md)
- [客户端路线图](../docs/progress/roadmap.md)
- [真机重构证据](../docs/research/appcenter-direct-links-validation-20261004.md)

代码、公开公钥和参考配置可进Git；安装包、发布私钥、本地TLS私钥、机器TOML与日志不进Git。
未来只部署目录进程，不把local_files/进程或packages/上传轻量服务器。
