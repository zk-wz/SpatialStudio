# runtime-ipc crate 约定

- 责任：Kotlin `:runtime-supervisor-api` 的 Rust 镜像（ID 类型 / ErrorCode / `RUNTIME_IPC_VERSION`=**6**，serde）。
- 契约单一来源：`protocol/control-schema/v1.md`；Kotlin/Rust/guest-init/文档四处必须同步变更。
- 不得：任何 Android/PICO 依赖。
- 依赖：仅 serde。
- 测试：serde 回环 + `protocol/golden/*.json` 语义断言（`include_str!("../../../../protocol/golden/...")`）；缺 `v` 的 fixture 必须反序列化失败。