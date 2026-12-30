# 空间工作台文档地图

[中文首页](../README.zh-CN.md) · [English](../README.md) · [设计哲学（英文）](../PHILOSOPHY.md) · [版本变化](guides/CHANGELOG.md) · [当前进展](progress/progress.md)

## 我想用它

| 想做的事 | 从这里开始 |
| --- | --- |
| 打开第一款软件、截图或找回一个窗口 | [应用和文件](guides/desktop/DEVICE-APPS.md) |
| 把窗口排成弧面，放便签，调键盘 | [桌面使用指南](guides/desktop/README.md) |
| 在场景里看见真键盘，或者换个房间继续工作 | [环境与透视](guides/desktop/SPATIAL-ENVIRONMENTS.md) |
| 查某个版本的浏览器、编辑器、办公软件或游戏能否工作 | [应用审核和已知问题](work/apps/README.md) |

## 我想参与开发

1. 从[上手指南](../README.zh-CN.md#上手指南)选一个源码入口，按[首次配置](../README.zh-CN.md#首次配置)构建 Debug APK。使用系统工具链或通过 WSL2 连接头显时，另看[本机配置](guides/CONFIGURATION.md)。
2. [跟随一扇编辑器窗口了解四层架构](design/ARCHITECTURE.md)。想看具体实现，按[跨模块调用路径](engineering/README.md)找到代码；准备新增软件，直接看[应用配方](../AppCenterServer/apps/README.md)。
3. 查[设计规格](design/README.md)里的用户预期，核对[实施计划](plans/README.md)与[现存问题](work/README.md)，按[改动类型](guides/DEVELOPMENT.md)选择检查和设备验证。
4. 调整 Linux 运行时或原生服务时，先看[运行边界](design/platform/runtime/README.md)和[原生模块的职责](plans/runtime/NATIVE-OWNERSHIP.md)，再对照[实机交接记录](evidence/runtime/native-handoff.md)。

## 我想核对一个结论

| 问题 | 哪一类记录回答它 |
| --- | --- |
| 现在怎么做？ | [操作指南](guides/README.md)只讲入口、命令和实际效果。 |
| 应该怎样工作？ | [设计](design/README.md)说明用户体验与职责；[范围与验收](progress/roadmap.md)说明哪些结论不能相互替代。 |
| 为什么选这条路线？ | [技术研究](research/README.md)记录平台依据、备选方案与取舍，包括未采用的方案。 |
| 是否在这台设备上跑过？ | [实机与实验记录](evidence/README.md)按问题查固件、版本、操作、结果和未覆盖项。 |
| 哪些问题尚未解决？ | [维护清单](work/README.md)保存任务、依赖和证据；[服务清单](../AppCenterServer/docs/TODO.md)单独跟踪供给。 |
| 哪些东西可以一起分发？ | [源码和第三方材料](guides/SOURCE-DISTRIBUTION.md)区分代码、安装资产、下载附件与本机材料。 |
| 推送源码前要先上传文件吗？ | [Android 自动构建](guides/VIBELAB.md#提交前看改了什么)区分自动生产的组件和锁定的编译输入；[GitCode 制品](guides/GITCODE.md#制品范围)和[应用目录](../AppCenterServer/docs/catalog-ota.md#130-完整目录)单独发布。

文档按问题组织，不需要按时间顺序通读。如果要更新条目，参见[维护约定](maintenance/README.md)和[清单写法](progress/todo-format.md)。
