# :diagnostics 模块约定

## 责任
统一结构化日志：13 键 JSON schema、`Events` 表、错误码段 2001-2003、JSONL 轮转（4 MiB × 5）、
写前脱敏（FR-064）、诊断导出支持。

## 约定
- 轮转按 **UTF-8 字节**计数；重开文件以磁盘 size 初始化计数（跨进程重启不低估）。
- `span()` 的 `durationMs` 单位是**毫秒**（`monotonicNow` 为纳秒，内部分 1e6）。
- 详细级别跟随构建类型（`:app` 初始化传 minLevel）；不在业务代码散落 `BuildConfig.DEBUG` 守卫。
- 真机 logcat 过滤 INFO+（`persist.log.tag=I`）：smoke 断言只用 INFO+。
- 核心类禁 android.*（时间/pid 注入）；禁 kotlinx-serialization（手写 JSON，R8 友好）。
- 新事件名先入 `Events` 表；禁止用日志文本驱动控制流。
- 不得记录 FR-064 敏感明文。

## 测试
JVM 单测：轮转、重开计数、多字节 UTF-8、脱敏、schema、span 毫秒单位、minLevel 门控；
模式：`RecordingSink` + `runBlocking { awaitDrained() }` + 每测 `StructuredLog.reset()`。
