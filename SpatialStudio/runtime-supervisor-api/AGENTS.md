# :runtime-supervisor-api 模块约定

## 责任
跨进程/跨语言稳定契约：`WindowId`/`LaunchId`/`SessionId`/`GuestPid`（Ids.kt）、
`ErrorCode` 全表（0/1001-1005/2001-2003/3001-3002/4001-4012/9999）、
`IpcVersion`（当前 **7**）、`SessionCtlCodec`（全部消息强制 `v` 字段；缺失 `v` = 协议错误；
`Launch` 含可选成对 `uid`/`gid`，encode 用 `?.let` 包裹——org.json `put(name, null)` 会删键）。

## 契约单一来源
repo 根 `protocol/control-schema/v1.md`。改 ID 格式、码表、IPC 字段：必须升 `IpcVersion`，
同步 Rust `native/crates/runtime-ipc` + `native/crates/guest-init/src/protocol.rs` + 协议文档（四处一致）。

## 不得承担
任何 Android/PICO 依赖、任何业务逻辑。纯 Kotlin JVM 库。

## 测试
JVM 单测：ID 格式、码表一致性、IpcVersion、codec 语义回环（双端共享 `protocol/golden/*.json`，
Kotlin 侧从模块目录 `../../protocol/golden` 读取）。
- v7 Launch 的 protectOnDisconnect 与 Exit 的 treeExited 映射布尔 wire 字段；
  缺省 false，非布尔拒绝。前者由供给消费者显式设置，后者不能由缺省值推断成功。
