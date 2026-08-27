# 基准测试分类与目标选取

在设计大类、选择/替换具体 target 或决定比较口径时读取本文件。

## 1. Portable guest suite 的稳定大类

|分类|要回答的问题|当前覆盖|
|---|---|---|
|`compute`|单核、多核与代表性计算负载|sysbench prime；Zstd 冷编译单/多核|
|`memory`|持续内存带宽和数据正确性|STREAM Copy/Scale/Add/Triad|
|`io`|顺序吞吐、低队列随机 I/O、同步落盘|fio sequential、4K randrw 70/30 qd1、4K fsync|
|`graphics`|真实图形后端身份和固定场景呈现|gpu-info、glmark2/Zink、vkmark/Turnip|
|`system`|环境身份、持续负载和稳定性关联|uname/lscpu/meminfo/df/sysfs、stress-ng|

持续负载归入 `system`，不要仅为形成第六类而创建 `stability`。网络只有受控对端时才新增；首版不进入默认 `all`。

PICO/Android 产品级指标是另一层：冷启动、session ready、WindowContainer 创建、Wayland commit 到 PICO Surface、输入延迟、多窗口共存、后台节流、内存压力和热体验。它们使用设备脚本、AndroidX Benchmark、Perfetto 或结构化日志，不用通用 Linux microbenchmark 替代。

## 2. 新 target 的准入问题

为候选 target 写一段简短提案，至少回答：

1. 它对应哪个产品决策或回归风险？
2. 现有 target 为什么不能回答？
3. workload、输入、时长、并发和冷/热状态如何固定？
4. 主要指标、单位、方向和正确性断言是什么？
5. AArch64 的官方包或固定源码在哪里？版本、hash、许可证是什么？
6. 需要什么内核、文件系统、显示/GPU 或外部对端？缺失时如何明确跳过？
7. smoke/quick/standard/soak 的运行时间、存储和内存上限是多少？
8. 哪些环境之间可以比较，哪些只能验证脚本？

没有明确答案时先调研或拒绝加入，不用“常见 benchmark”作为理由。

## 3. 选择规则

优先选择：

- 上游维护、输出稳定、非交互、AArch64 可用的工具；
- 固定 workload 可跨 PICO guest、普通 Arch ARM 和验证 VM 执行的目标；
- 一个合成测试配一个接近真实使用的代表负载，例如 prime 加冷编译；
- 能保留原始输出并从中重算指标的工具；
- 能以有限运行时间暴露瓶颈，并能通过 profile 平滑缩放的测试。

拒绝或隔离：

- 不透明的自创综合分；
- 会静默使用 llvmpipe、buffered I/O、不同分辨率或不同线程数的目标；
- 默认访问公网、时间服务器或不受控测试对端的目标；
- 会写系统盘任意位置、耗尽空间、修改系统配置或依赖 systemd/DRM/KMS 的目标；
- 只证明编译、设备枚举或窗口创建，却宣称真实出图/完整链路成功的目标；
- 与既有目标高度相关、但没有新增诊断或决策价值的重复测试。

## 4. 指标设计

每个指标必须提供：

- 稳定的 `metric` 名称；
- 数值 `value` 和明确 `unit`；
- `higher` 或 `lower` 方向；
- `OK`、`SKIPPED` 或 `FAILED` 状态；
- 足够重建 workload 身份的 note；
- 原始日志。

正确性与速度分开。STREAM 必须校验结果；编译测试必须证明目标产物生成；GPU 测试必须记录 renderer/driver/winsys/present mode 并在真机目视确认画面；I/O 必须记录 direct/buffered 实际模式。

不要把 availability=1 当性能值，也不要用退出码 0 替代指标和正确性证据。

## 5. Profile 与比较键

`smoke` 用于路由、依赖和格式；`quick` 用于开发回归；`standard` 用于正式采样；`soak` 用于持续稳定性。新增 target 应复用 `lib/common.sh` 的 profile，不自行创造同名不同义的时长。

只有以下字段兼容时才比较：

- suite version、target ID、profile 和工具/源码版本；
- workload 参数、线程策略、样本策略和冷/热状态；
- fio 模式、块大小、队列深度、文件大小和文件系统；
- 图形分辨率、场景、renderer、driver、winsys 和 present mode；
- 环境类型与 `performanceComparable` 状态。

正式 PICO standard 至少三个独立样本。统计量用于描述分布，不掩盖单次 FAILED、fallback 或热降频。
