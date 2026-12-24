# :diagnostics

## Responsibilities

Own structured logging: the 13-key JSON schema, `Events` registry, error codes 2001-2003, JSONL rotation (five 4 MiB files), pre-write redaction (FR-064), and diagnostic export support.

## Rules

- Count UTF-8 bytes for rotation. On reopen, initialize the counter from the file size on disk to avoid undercounting across process restarts.
- `span()` reports `durationMs` in milliseconds. Divide `monotonicNow` nanosecond differences by 1e6.
- `:app` supplies the build-specific `minLevel` at initialization. Do not scatter `BuildConfig.DEBUG` guards through business logic.
- Device logcat filters at INFO+ (`persist.log.tag=I`). Use only INFO+ in smoke assertions.
- Keep `android.*` out of core classes. Inject time and PID. Write JSON by hand for R8 compatibility; do not use kotlinx-serialization.
- Register new event names in `Events` first. Never drive control flow from log text.
- Never log sensitive plaintext covered by FR-064.

## Tests

JVM unit tests cover rotation, counters after reopen, multibyte UTF-8, redaction, schema, span timing in milliseconds, and `minLevel` filtering. Use `RecordingSink`, `runBlocking { awaitDrained() }`, and `StructuredLog.reset()` for each test.
