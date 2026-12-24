# SpatialStudio 图形链路与多窗口容量：Shared Space / Full Space

[图形、羽化与性能](../README.md)

## [窗口与场景的帧成本](cost.md)

- [原始调查结论](cost.md#原始调查结论)
- [一帧从哪来](cost.md#一帧从哪来)
- [读数不能混用](cost.md#读数不能混用)
- [窗口成本](cost.md#窗口成本)
- [场景循环](cost.md#场景循环)
- [为什么先看 Full 主线程](cost.md#为什么先看-full-主线程)

## [隐藏、刷新、Windows 与媒体](content.md)

- [隐藏与恢复](content.md#隐藏与恢复)
- [Shared：可复现的状态倒退](content.md#shared可复现的状态倒退)
- [Full：保温、停放和相邻轨道不是一件事](content.md#full保温停放和相邻轨道不是一件事)
- [内容刷新](content.md#内容刷新)
- [L0：局部文字与整面变化](content.md#l0局部文字与整面变化)
- [L1：分辨率与两段缩放](content.md#l1分辨率与两段缩放)
- [两个同时活动的窗口](content.md#两个同时活动的窗口)
- [公共合成器：值得动哪里](content.md#公共合成器值得动哪里)
- [Windows](content.md#windows)
- [媒体与特殊窗口](content.md#媒体与特殊窗口)
- [内置播放器](content.md#内置播放器)

## [空间切换与优化对照](optimization.md)

- [空间各自的剩余机会](optimization.md#空间各自的剩余机会)
- [Shared 的事件与尺寸](optimization.md#shared-的事件与尺寸)
- [Full 的移动、羽化与环境](optimization.md#full-的移动羽化与环境)
- [切换与回收](optimization.md#切换与回收)
- [优化对照](optimization.md#优化对照)
- [怎么量](optimization.md#怎么量)
- [常规包验收](optimization.md#常规包验收)
- [改动和收益来源](optimization.md#改动和收益来源)
- [为什么保留部分路径](optimization.md#为什么保留部分路径)
- [首轮测试边界](optimization.md#首轮测试边界)

## [复验结果与测量方法](results.md)

- [本轮复验](results.md#本轮复验)
- [前台流畅度与后台成本](results.md#前台流畅度与后台成本)
- [内存与窗口寿命](results.md#内存与窗口寿命)
- [兼容性和验证入口](results.md#兼容性和验证入口)
- [复验方法与决策顺序](results.md#复验方法与决策顺序)
