# 技术研究与取舍

[文档地图](../README.md) · [四层架构](../design/ARCHITECTURE.md) · [设备实验](../evidence/README.md)

查当前实现，从[四层架构](../design/ARCHITECTURE.md)和[技术路线](runtime/technical-route-analysis.md)进入。专题研究按当时的版本、固件和实验条件解读。PRoot 数据属于早期对照，不能当作 Spatial Runtime（SRT）的启动方式、性能基线或兼容性证明。操作请使用[当前指南](../guides/README.md)。

| 研究方向 | 要回答的问题 |
| --- | --- |
| [运行时与平台兼容](runtime/README.md) | SRT 如何运行 Linux 程序？Android 权限、Wine、X11 与 Wayland 分别处在哪个边界？ |
| [图形、羽化与性能](graphics/README.md) | 一帧从客户端到显示表面经历什么？多窗时开销在哪里？哪些环节不支持直接导入？ |
| [空间布局与窗口](workspace/README.md) | 窗口怎样排布，投影、遮挡和层序如何影响实际操作？ |
| [环境、透视与资源](environment/README.md) | 三维场景从哪里来，换景和透视需要哪些容器与资源？ |
| [输入与手势](input/README.md) | 事件从哪里进入，谁持有捕获，键盘、指针和手势如何协作？ |
| [应用与系统工具](apps/README.md) | 浏览器、播放器、翻译、凭据和开发软件受到哪些平台限制？ |
| [构建、安装与分发](delivery/README.md) | 工具链怎样固定，启动、下载、缓存与更新分别依赖什么？ |

同一现象可能有多个解释。结论若依赖设备权限、驱动或生命周期，请从[原始观察](../evidence/README.md)核对版本和实验范围。代码中有接口、主机编译通过、头显看到了正确画面，分别证明不同的事情。
