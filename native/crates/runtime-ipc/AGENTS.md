# runtime-ipc

- Rust mirror of Kotlin `:runtime-supervisor-api`: ID types, ErrorCode and `RUNTIME_IPC_VERSION=7` with serde.
- `protocol/control-schema/v1.md` is the sole contract authority. Update Kotlin, Rust, guest-init and documentation together.
- Depend only on serde. No Android or PICO dependencies.
- Test serde round trips and semantic assertions against `protocol/golden/*.json` via `include_str!("../../../../protocol/golden/...")`. Fixtures missing `v` must fail deserialization.
