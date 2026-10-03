# Phase 4：Turnip、Zink 与 L1 GPU 路径基线

> 更新：2026-10-03；TODO 格式版本：1
> 阶段状态：已完成

验证范围见对应真机分册；本阶段完成状态只覆盖列出的基础验收。

## 目标与边界

维持已通过的 GPU 路径正确性；L2 受固件边界阻断，连续性能工作转 Phase 6/9，不重新承诺零拷贝。

[维护格式](../todo-format.md)；[总路线图](../roadmap.md)。状态只在本文件维护。

## TODO List

- [x] `P4-001` Turnip KGSL Vulkan 真窗口
  - 状态：已完成
  - 优先级：P0
  - 依赖：P3-004
  - 验收：G3-A 非软件 renderer、真实像素与 Wayland WSI 路径通过。
  - 进展：2026-10-03｜基础验收已通过；新增版本和发布验收按对应阶段执行。
  - 证据：[真机验证索引](../../research/device-validation.md)

- [x] `P4-002` Zink→Turnip OpenGL 真窗口
  - 状态：已完成
  - 优先级：P0
  - 依赖：—
  - 验收：G3-B 经 fd-less Kopper 实际出图，与同一共享会话/窗口链一致。
  - 进展：2026-10-03｜基础验收已通过；新增版本和发布验收按对应阶段执行。
  - 证据：[真机验证索引](../../research/device-validation.md)

- [x] `P4-003` BufferBridge 等级与失败可观测
  - 状态：已完成
  - 优先级：P0
  - 依赖：—
  - 验收：实际报告 L1/L0、格式、fence、fallback；G4=L2 闭死结论保留。
  - 进展：2026-10-03｜基础验收已通过；新增版本和发布验收按对应阶段执行。
  - 证据：[真机验证索引](../../research/device-validation.md)

- [x] `P4-004` Mesa 构建与补丁通道
  - 状态：已完成
  - 优先级：P0
  - 依赖：—
  - 验收：固定资产，源码补丁经 upstream/patches/mesa，现有驱动回归可追溯。
  - 进展：2026-10-03｜基础验收已通过；新增版本和发布验收按对应阶段执行。
  - 证据：[真机验证索引](../../research/device-validation.md)

## 退出条件

阶段基础验收已完成；回归失败时重开对应条目。当前版本 Release、性能和扩展功能按后续阶段验收。
