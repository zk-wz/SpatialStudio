# window-model crate 约定

- 责任：Wayland toplevel → 独立 PICO 容器或显式 parent 根容器内合成的纯状态模型
  （无 I/O、无锁、无 Android/PICO 依赖）。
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
- `PresentationMode::ParentEmbedded` 只能由精确 xdg parent 选择；`parent_id` 保存协议请求，`presentation_parent_id` 保存实际呈现归属，`presentation_revision` 标识显示版本。已映射窗口的设父、换父和解除父关系由 wayland-core 在目标帧成功后提交迁移；不得改变 Guest 生命周期、丢弃缓冲区或把旧容器退役当成 Guest close。embedded close 不得产生 host container close。
- 事件（WindowEvent）只描述动作：OpenContainerRequested / Mapped / Remapped /
  CloseContainerRequested / Closed{by} / Failed{detail}。
- CommitRateLimiter：600 commits/s滑窗，超额只要求合并呈现，禁止当作协议错误断连；最多保留601个时间戳，诊断每客户端至多每秒一次，低频后自动恢复。`record(now)`使用单调时间戳。
- 纯 frame pacing 策略：callback 间隔以调度 tick 为基准，绝对 timer 相位不累计
  渲染/维护耗时；迟到跳周期而非连续补发。实际协议队列、visibility 与 flush 由 wayland-core 持有。
  timer 遇到空队列不消耗窗口额度；稍晚的 commit 仍可使用当前 tick，但同一 tick 不可重用。
- 测试：host 可运行（纯 Rust）；转换表、乱序、双 close、remap、失败回收全在 `#[cfg(test)]`。

- UiScale集中定义100/125/150%比例及逻辑/物理逆变换；普通应用首窗限幅消费Host传入的小档内容像素预算及固定透明边缘，先按100/125/150%放大外沿上限再扣除frame，不硬编码Android密度、launcher尺寸或透明frame。首窗建议遵守client min/max及固定窗口，不是永久resize边界；保持自然比例至约束允许的范围。该模块不读proc环境、不依赖Android或执行resize；元数据读取和设备消费在wayland-core。

- ResizeFeedback按每窗最后发送的resize configure序号识别迟到提交，按32位序号回绕比较，不依赖墙钟或超时；最新及更新配置下的自主geometry变化仍交给原策略，不全局禁止客户端调整窗口。实际configure发送/commit序号和资源清理归wayland-core。
