# 沉浸空间（Spatial Shell）：系统架构

[空间桌面与窗口](../README.md)

本篇限定在[四层架构](../../ARCHITECTURE.md)的第二层。沉浸空间（Spatial Shell）接管场景内的布局、运动和命中；共享空间（Spatial Window）仍使用系统窗口。两者共用同一套空间图形系统（Spatial Graphics）、空间交互系统（Spatial Interaction）与基础服务（Spatial Services），不让某一布局直接管理 Linux 进程。

## [核心对象、状态归属与引导呈现](ownership.md)

- [1. 定位与架构决策](ownership.md#1-定位与架构决策)
- [Full 窗口的帧时间与图形内存](ownership.md#full-窗口的帧时间与图形内存)
- [2. 核心对象与关系](ownership.md#2-核心对象与关系)
- [3. 状态真源与系统责任](ownership.md#3-状态真源与系统责任)
- [Full 新手引导呈现](ownership.md#full-新手引导呈现)

## [元数据、布局与运动](transitions.md)

- [4. 窗口元数据扩展系统](transitions.md#4-窗口元数据扩展系统)
- [5. 布局策略扩展契约](transitions.md#5-布局策略扩展契约)
- [6. 转换协调与提交语义](transitions.md#6-转换协调与提交语义)
- [7. 统一运动系统](transitions.md#7-统一运动系统)

## [外壳、挂件与模型放置](attachments.md)

- [8. 外壳与挂件系统](attachments.md#8-外壳与挂件系统)
- [模型放置的窗口与场景所有权](attachments.md#模型放置的窗口与场景所有权)

## [系统通知与附件连续性](notifications.md)

- [Stage 系统通知](notifications.md#stage-系统通知)
- [9. 附件关系与业务连续性](notifications.md#9-附件关系与业务连续性)

## [输入、层序、吸附与聚焦](focus.md)

- [10. 输入、焦点与坐标合同](focus.md#10-输入焦点与坐标合同)
- [Linux 复制与系统剪贴板](focus.md#linux-复制与系统剪贴板)
- [Linux 正文的实体鼠标](focus.md#linux-正文的实体鼠标)
- [11. 层序与遮挡](focus.md#11-层序与遮挡)
- [共用的管理窗口遮挡策略](focus.md#共用的管理窗口遮挡策略)
- [自由窗口拖动吸附](focus.md#自由窗口拖动吸附)
- [窗口吸附小容器](focus.md#窗口吸附小容器)
- [共用的落位预览](focus.md#共用的落位预览)
- [窗口返回分派](focus.md#窗口返回分派)
- [小容器退出呈现](focus.md#小容器退出呈现)
- [聚焦窗口收纳与主位](focus.md#聚焦窗口收纳与主位)

## [会话、资源驻留与异常恢复](lifecycle.md)

- [12. 会话与呈现生命周期](lifecycle.md#12-会话与呈现生命周期)
- [Full 窗口召回与位姿所有权](lifecycle.md#full-窗口召回与位姿所有权)
- [13. 有限呈现与资源驻留](lifecycle.md#13-有限呈现与资源驻留)
- [14. 性能与隐私](lifecycle.md#14-性能与隐私)
- [15. 异常与恢复合同](lifecycle.md#15-异常与恢复合同)
- [Linux 会话异常退出后的恢复](lifecycle.md#linux-会话异常退出后的恢复)
- [首次进入 SpatialStudio 的静默运行时准备](lifecycle.md#首次进入-spatialstudio-的静默运行时准备)
- [子进程限制的用户操作指引](lifecycle.md#子进程限制的用户操作指引)
- [16. 架构验收与实施边界](lifecycle.md#16-架构验收与实施边界)

## [穹幕、贴图、侧栏与空间交接](presentation.md)

- [13. 弧形穹幕布局与共享网格](presentation.md#13-弧形穹幕布局与共享网格)
- [Full模式截图与独立贴图](presentation.md#full模式截图与独立贴图)
- [Full Space 窗口右侧功能栏](presentation.md#full-space-窗口右侧功能栏)
- [窗口等比放大与渲染分辨率](presentation.md#窗口等比放大与渲染分辨率)
- [三个穹幕工作区](presentation.md#三个穹幕工作区)
- [Shared 与 Full 的窗口交接](presentation.md#shared-与-full-的窗口交接)
