# 应用中心服务器

这是与 Android 客户端独立的分发项目。当前已提供本地 **testing 签名集合、只读下载服务与 Debug 真机初步接线**，
首款为 Mousepad；正式 stable 发布、完整应用审核与生产部署仍在 TODO 中。客户端工程仍位于 `../SpatialStudio/`。

- [本地启动/构建与验证范围](docs/local-testing.md)：持续服务、USB真机访问、公开信任和候选包。
- [功能设计与阶段规划](docs/plan.md)：发布、依赖快照、下载、签名、容量和接口责任。
- [服务器 TODO](docs/TODO.md)：服务器工作的唯一勾选清单，阶段 A0～A5。
- [客户端规划](../docs/progress/roadmap.md)：客户端只引用服务契约，不复制服务端任务。
- [TODO 维护规范](../docs/progress/todo-format.md)：两项目共用格式和状态规则。

实施顺序是 A0 契约/快照 → A1 离线发布 → A2 **部署在当前 WSL，提供真机可访问的本地服务**
→ A3 本地安装全旅程 → A4 后续远端部署。没有远端服务器地址不影响本地先行。
服务不承担构建大型应用，
不持有线上签名私钥，不要求用户在头显编译，不设计应用中心界面。

开发者大制品暂存独立在 [ArtifactStore](../ArtifactStore/README.md)，使用用户轻量服务器
和逐开发者密钥，已实现候选文件服务，公网上传/下载/续传通过；详见支线验证。
`AppCenterServer/scripts/prepare-artifacts.sh` 根据介质清单准备本地候选缓存，尚不发布
应用；未来完整 init/update 必须先同步再做 A1 包签名/审核准入，状态见 ART-S2-001。
该远端暂存服务不改变本项目先 WSL 本地分发/设备联调再 A4 远端迁移的顺序。
