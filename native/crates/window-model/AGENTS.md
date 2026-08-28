# window-model crate 约定

- 责任：Wayland toplevel ↔ PICO 容器映射的纯状态模型（无 I/O、无锁、无 Android/PICO 依赖）。
- 模型（2026-08-15 评审修正，勿回退线性枚举）：
  - 主生命周期 `Lifecycle`: Creating / Active / Closing{by} / Closed / Failed(detail)；
  - 独立事实：`surface_ready` / `configure_acked` / `has_buffer` / `presented`；
  - 首帧条件 = Creating + 三事实齐（surface+ack+buffer）→ Mapped 事件；实际呈现后
    `mark_presented()` → Active；Active + surface 再就绪 → Remapped。
  - 关闭幂等：任一发起方 → Closing → surface_gone 或 container_close_completed → Closed（单次）。
  - Guest 关闭已经进入终态后，迟到的 container close 只是确认；不得重新打开会升级为
    client-wide disconnect 的关闭事务。
- 字段：windowId / launch_id(Option) / app_id / parent_id / title / visibility；
  `validate_parent` 拒绝 SelfParent/UnknownParent/ParentClosed/Cycle。
- 事件（WindowEvent）只描述动作：OpenContainerRequested / Mapped / Remapped /
  CloseContainerRequested / Closed{by} / Failed{detail}。
- CommitRateLimiter：600 commits/s 滑窗（`record(now)` 单调时间戳）。
- 测试：host 可运行（纯 Rust）；转换表、乱序、双 close、remap、失败回收全在 `#[cfg(test)]`。
