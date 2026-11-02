# 项目功能规划

- roadmap 管客户端架构/范围/Gate；phases 管唯一 TODO；progress 只写当前和下一项。
- 服务器规划全部在 `../../AppCenterServer/docs/`，这里只引用契约和任务 ID。
- 更新按 [TODO 规范](todo-format.md)维护，并运行 `../../scripts/check_todos.py` 校验；保持状态与证据范围一致。
- 只维护当前功能任务和最新结果；取消项及失效引用直接删除，新版本不继承旧运行结论。默认静态修改、构建并仅安装后交用户手动测试；只有当前会话明确授权 Agent 测试时才自行执行，未执行项保持待验证，不阻止开发交付。
