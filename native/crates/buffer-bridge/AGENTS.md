# buffer-bridge crate 约定

- 责任：guest GPU → host renderer 桥接的**纯类型/策略**：`BufferPath`(L0/L1/L2)、
  `FormatInfo`(fourcc u32 + modifier u64，与 drm_fourcc 无损互转)、
  `FallbackReason`、`GpuCapabilityReport`（启动期能力报告）、`choose_path` 纯函数。
- 不得承担：任何 EGL/GL 上下文与机械导入（在 host-renderer）、协议全局与格式反馈
  （在 wayland-core）。
- 依赖方向：仅 serde；**禁止依赖 smithay/drm-fourcc**，保证普通 host 单测无需
  Wayland/GPU 系统库。
- L1（LINEAR dma-buf mmap/GL 上传）已在 host-renderer 实现并通过真机正确性验证；本 crate 只提供格式集和路径策略，不承担机械导入。
- 字段/枚举变化必须同步：control-schema v1.md 的 gpu 事件组、host-renderer
  `FrameStats`、`gpu-capability.json` 导出与 diagnostics 打包。
