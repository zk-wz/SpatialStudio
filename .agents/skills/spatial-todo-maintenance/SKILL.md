---
name: spatial-todo-maintenance
description: 更新 SpatialStudio 客户端和 AppCenterServer 的当前阶段 TODO、验收状态、最新进展和依赖；用于实施、验证、回归、阻塞、总结或规划调整。仅聊天解释且无任务变化时不触发。
---

# SpatialStudio TODO 维护

客户端唯一清单为 `docs/progress/phases/phase-*.md`，服务器唯一清单为
`AppCenterServer/docs/TODO.md`。应用审核只在 Phase 6.3 定义，服务器引用原任务ID。
格式见 [TODO规范](../../../docs/progress/todo-format.md)。

## 更新方式

- 按任务读取对应阶段及 `docs/progress/progress.md`；范围变化时再核对 roadmap 或服务器plan。
- 保留有效任务的稳定ID、状态、优先级、依赖、验收、最新进展和证据。
- 进展字段覆盖为最近一次日期、当前结果和剩余工作；不追加多轮日志或修改过程。
- 取消任务直接删除，修正引用和依赖；删除无效设计、脚本、测试及文档引用。
- 验收全部通过才勾选完成；主机、真机、头显和Release分别判断。需要的设备证据缺失时保持进行中。
- 回归时重新打开任务，直接写当前失败及剩余工作。阶段完成须满足全部必需验收。
- 验证说明只保存当前版本、有效结果、限制和必要命令。复用现有文档，不新增停用、迁移或交接记录。
- progress只写当前阶段、当前可用能力与下一项。更新相关设计及退出条件后执行校验：

```bash
python3 .agents/skills/spatial-todo-maintenance/scripts/check_todos.py
```

检查器验证结构和依赖，证据范围仍需人工核实。按根AGENTS主题提交规则本地提交；本skill
不授权设备操作、外部部署或push。
