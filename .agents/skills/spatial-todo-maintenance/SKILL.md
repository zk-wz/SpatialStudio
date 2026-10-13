---
name: spatial-todo-maintenance
description: 更新 SpatialStudio 与 AppCenterServer 的当前任务、验收状态、进展和依赖。用于实施、验证、回归或规划调整，纯解释且无任务变化时不触发。
---

# SpatialStudio TODO 维护

当前开发阶段，涉及APK的构建、安装、实验、诊断和回归统一使用Debug；本地testing目录、开发CA及调试入口只用于Debug。除用户当轮明确要求Android Release专项外，不构建、安装、运行Release smoke或在交付中附带Release换装命令。目录releaseId、软件包发布和Guest优化构建不等于Android Release。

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
- 用户明确停止某项应用补测时仅停止该范围，保持仍有效的已确认状态，记录剩余限制，完成已授权部署和文档；要求减少次数或开窗频率不等于停止必要动态验证，统一遵守[验证预算](../../../scripts/AGENTS.md#真机验证次数与窗口预算)。安装或静态检查通过不能写为应用可用；未完成实际复验保持待验证。
  新报告的故障或有效配置实质变化重新评估受影响任务，不重置无关应用。
- 阶段完成仍须满足该阶段全部必需任务与退出条件。

## 编辑与校验

按任务读取阶段文件、progress及必要设计，保留稳定ID与依赖。
进展覆盖为最近日期、当前结果和剩余事项；证据记录当前版本、配置、有效结果与限制。
正文直接写有效要求，删除失效任务与引用，调整依赖；版本追溯使用Git。
详细事实放验证文档，TODO只留短结论和链接，progress只留当前阶段、能力和下一项。应用启动失败不自动新增必须修复的目标；按实机支持范围及根因记录可修缺陷、能力受限或已接受的降级。缺少宿主能力时不无限保留兼容尝试；取消的目标与过程删除，只保留当前实现、有效配置、限制及必要验证事实，已解决问题仍按统一格式保留。
应用安装或使用发现故障后，在下一次修改、重试或本轮结束前更新对应Phase 6.3条目的进展和[问题记录](../../../docs/progress/todo-format.md#应用问题记录)。严格使用模板、状态和长度限制；分层建议与详细证据按[故障处理流程](../spatial-app-deployment/references/application-troubleshooting.md)维护。复验通过才标“已解决”，保留原编号、修复方式和证据供审核；不能删除解决记录或用问题解决自动完成应用审核。
文档和审核状态整理不触发应用重测或设备操作。

```bash
python3 .agents/skills/spatial-todo-maintenance/scripts/check_todos.py
```

检查器验证结构、链接和依赖，事实范围由维护者核实。维护TODO与证据不自动提交；只有用户明确要求整理工作时才使用[会话整理提交](../spatial-commit-organizer/SKILL.md)，默认只纳入当前会话尚未提交的改动，同一目标的更新统一整理。
