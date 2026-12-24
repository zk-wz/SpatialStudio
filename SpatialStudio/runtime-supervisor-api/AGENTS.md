# :runtime-supervisor-api

## Stable cross-process and cross-language contracts

- `Ids.kt` defines `WindowId`, `LaunchId`, `SessionId`, and `GuestPid`.
- `ErrorCode` covers 0, 1001-1005, 2001-2003, 3001-3002, 4001-4012, and 9999.
- `IpcVersion` is **7**. `SessionCtlCodec` requires `v` on every message. A missing `v` is a protocol error.
- `Launch` accepts optional `uid` and `gid` as a pair. Use `?.let` when encoding because `org.json` removes a key on `put(name, null)`.
- In v7, `Launch.protectOnDisconnect` and `Exit.treeExited` map to boolean wire fields. Default absent fields to `false` and reject non-booleans. Provisioning consumers explicitly set `protectOnDisconnect`. Never infer success from a defaulted `treeExited`.

## Source of truth

The contract lives at `protocol/control-schema/v1.md` in the repository root. Changes to ID formats, error codes, or IPC fields require an `IpcVersion` bump. Keep this API, Rust `native/crates/runtime-ipc`, `native/crates/guest-init/src/protocol.rs`, and the protocol documentation in sync.

This is a pure Kotlin JVM library. No Android or PICO dependencies and no business logic.

## Tests

JVM unit tests cover ID formats, error table consistency, `IpcVersion`, and semantic codec round trips. Both sides share `protocol/golden/*.json`. Kotlin reads `../../protocol/golden` relative to the module directory.
