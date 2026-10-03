---
name: spatial-todo-maintenance
description: 维护 SpatialStudio 客户端、独立应用分发服务器及开发者制品共享支线的阶段 TODO；用于实施推进、验证完成、回归、阻塞或规划重排后的状态更新，以及用户要求重构或总结计划时。仅聊天解释且无项目进展时不触发。
---

# SpatialStudio 阶段 TODO 维护

让后续实施者从单一清单知道“实际做到了哪里、缺什么证据、下一项是什么”。本 skill 不授权
设备操作、发布或 push，也不把规划任务扩成新的产品功能。

## 使用入口

首次使用完整读取 [TODO 格式与编辑规范](../../../docs/progress/todo-format.md)。
然后只读当前任务所在阶段和 `docs/progress/progress.md`；改范围/依赖时再读 roadmap 或
`AppCenterServer/docs/plan.md`。不要为更新一个条目通读全库。

- 客户端唯一清单：`docs/progress/phases/phase-*.md`，ID `P6.1-001` 等。
- 服务器唯一清单：`AppCenterServer/docs/TODO.md`，ID `SRV-A0-001` 等。
- 开发者制品支线唯一清单：`ArtifactStore/docs/TODO.md`，ID `ART-S0-001` 等。
  SSH 部署、服务器内传输、公网可达和真实应用准入分别验收，不能用其中一项勾完其它项。
- 应用逐款审核只在 Phase 6.3 定义，服务器引用原 ID。
- progress 写摘要与下一项 ID，不另建影子清单。

## 有进展时

1. 找到原 ID，核对条目验收与执行依赖。新增任务生成未使用 ID，不改已有 ID。
2. 用事实编辑六个字段。日期附注写本次结果及剩余；保留失败、撤回和历史版本范围。
   主机通过但所需 ARM/头显未测时保持未勾选。历史已测应用换成新来源/版本不能自动完成。
3. 完成时必须同时 `[x]`、已完成、完成日期和可审查的持久证据。发现同范围回归则重新打开
   原项，保留旧证据与失效原因；延期/取消不得写完成或隐藏未过 Gate。
4. 阶段只有必需 TODO 与退出条件均闭合才能完成。更新受影响设计，精简更新 progress。
   新设备事实入对应 research 分册和索引；普通规划轮不造设备验证事实。
5. 运行下列校验并检查相对链接；按根 AGENTS 的主题提交规则本地 commit。

```bash
python3 .agents/skills/spatial-todo-maintenance/scripts/check_todos.py
```

校验只证明清单结构；证据的版本、来源、范围和真机真实性仍要人工判断。详细日志放证据
文档，条目只附短结论，不把临时路径/凭据/设备 serial 入库。应用审核同时遵守仓库的
spatial-app-deployment skill；PICO 相关实现/实验按对应技能处理。

## 重构规划时

完整读取被替换的现行计划，删除旧的失效设计而非追加相互冲突的新方案。保留事实证据，
用简短迁移说明建立旧编号到新 ID 的对应；重新评估执行依赖，防止客户端/服务器循环。
用户要求功能优先时不增加 UI 设计任务，仍保留完成真实操作所需的输入、保存与恢复验证。
