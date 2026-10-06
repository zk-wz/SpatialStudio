---
name: spatial-todo-maintenance
description: 更新 SpatialStudio 与 AppCenterServer 的当前任务、验收状态、进展和依赖。用于实施、验证、回归或规划调整，纯解释且无任务变化时不触发。
---

# SpatialStudio TODO 维护

客户端任务权威为docs/progress/phases/phase-*.md，逐款应用只在Phase 6.3定义；
服务器任务权威为AppCenterServer/docs/TODO.md，设计在同目录plan.md。
客户端可引用SRV任务ID；服务器仅维护自身任务、内部链接及必要审核摘要。
格式见[TODO规范](../../../docs/progress/todo-format.md)。

## 完成条件

- 普通工程任务按其明确的必需验收完成，主机、真机、头显、APK Release各自判断。
- 应用任务按“供给与客户端部署完成、管理员确认指定版本及有效配置、记录证据和限制”完成。
  同步客户端清单validation=verified；未确认的新应用保持unverified和未勾选。
- 自动功能矩阵、共享模块/GPU Gate、性能和APK Release在所属任务或验证范围独立维护，
  管理员确认不补写这些检查通过。具体功能列表作为代表性工作流记录，按实际证据注明范围。
- 用户要求停止应用补测时保持已确认状态，记录范围与剩余限制，完成已授权的部署和文档。
  新报告的故障或有效配置实质变化重新评估受影响任务，不重置无关应用。
- 阶段完成仍须满足该阶段全部必需任务与退出条件。

## 编辑与校验

按任务读取阶段文件、progress及必要设计，保留稳定ID与依赖。
进展覆盖为最近日期、当前结果和剩余事项；证据记录当前版本、配置、有效结果与限制。
正文直接写有效要求，删除失效任务与引用，调整依赖；版本追溯使用Git。
详细事实放验证文档，TODO只留短结论和链接，progress只留当前阶段、能力和下一项。
文档和审核状态整理不触发应用重测或设备操作。

```bash
python3 .agents/skills/spatial-todo-maintenance/scripts/check_todos.py
```

检查器验证结构、链接和依赖，事实范围由维护者核实。按根AGENTS分主题本地提交。
