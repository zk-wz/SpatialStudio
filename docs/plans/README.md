# 实施计划

[文档地图](../README.md) · [设计规格](../design/README.md) · [当前进展](../progress/progress.md) · [维护事项](../work/README.md)

先看该主题的设计，再查需要改动的路径、先后依赖和验证方法。计划中的交付记录对应当时的代码和设备，不能替代最新版本的实测。下表没有先后顺序。

| 处理什么问题 | 实施专题 |
| --- | --- |
| 两种空间切换、窗口尺寸、弧形穹幕与无限多轨 | [工作区与窗口](desktop/README.md) |
| 虚拟场景、透视开口、物品、便签或教学演示 | [沉浸环境与物品](environment/README.md) |
| 首页、导航球、设置、翻译、截图或附件 | [首页、导航与工具](navigation/README.md) |
| 文本焦点、输入法、虚拟键盘和物理键盘 | [输入与编辑](input/README.md) |
| 设置手势、校准、录制与识别反馈 | [手势交互与校准](gestures/README.md) |
| 采集样本、训练与部署不同手势的模型 | [手势模型与样本](models/README.md) |
| 程序装载、用户身份、会话退出与兼容层 | [Linux 会话与 Windows 兼容](runtime/README.md) |
| 软件安装要求、在线目录、打包与分发 | [目录、安装与交付](distribution/README.md) |
| 帧率、显示资源、内存、图像和降耗 | [性能与资源](performance/README.md) |

查已报告的故障和审核结果，从[问题清单](../work/README.md)或[单款应用](../work/apps/README.md)进入。需要复用实验条件时查[设备记录](../evidence/README.md)。
