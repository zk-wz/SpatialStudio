# Shared / Full Space 帧时间、图形内存与回收对照

[性能与资源](../README.md)

静态分析表保留当时的运行时基线。新一轮归因以[单 SRT 会话](../../../engineering/runtime/SESSION.md)及实际 PipeWire 图为准。旧 PRoot 的 ptrace 停点只解释旧版成本，不能抵作 SRT 的采样结果。

## [管理模式往返、资源归属与采集](measurement.md)

- [Full 管理模式往返](measurement.md#full-管理模式往返)
- [对照范围](measurement.md#对照范围)
- [1. 先把资源归给所有者](measurement.md#1-先把资源归给所有者)
- [2. Windows 采集入口与恢复](measurement.md#2-windows-采集入口与恢复)

## [场景预算、静态分析与实测边界](analysis.md)

- [3. 场景、预算和判断](analysis.md#3-场景预算和判断)
- [3.1 Shared Space 独立对照](analysis.md#31-shared-space-独立对照)
- [4. 分析、取舍与停止线](analysis.md#4-分析取舍与停止线)
- [5. 跨模块静态性能一轮](analysis.md#5-跨模块静态性能一轮)
- [后续取证顺序](analysis.md#后续取证顺序)
- [6. 本轮菜单取证与既有线索复核](analysis.md#6-本轮菜单取证与既有线索复核)
