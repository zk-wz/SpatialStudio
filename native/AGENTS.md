# native/ Rust workspace 约定
## 责任
全部原生 Rust 代码唯一入口（workspace = `crates/*`）。
## 不得
不提交 `target/`；不手工放 .so 进源码树；crate 内不写死 Android/PICO 依赖（native-bridge JNI 面除外）。
## 约定
- `rust-toolchain.toml`：1.88.0 + `aarch64-linux-android`；release：opt-level=3/lto=thin/codegen-units=1/panic=abort/strip。
- 新 crate 必须入 workspace members 并登记；JNI 导出名与 Kotlin 全限定名严格对应；`Cargo.lock` 提交。
- usvg使用固定归档及共享CSS补丁；独立Cargo操作前执行`bash scripts/prepare-usvg-linux.sh`，生成`upstream/build/usvg-0.48.1`。Gradle与完整构建已声明准备依赖，不编辑Cargo缓存。
- host 单测必须保持跨平台；Unix 专用导入/实现用 `cfg(unix)` 明确隔离。
- 默认执行静态分析、格式检查、必要编译打包及 Debug 仅安装；主机单测与设备测试交用户执行，只有当前会话明确授权 Agent 测试时才运行。下级模块的验证要求只定义验收证据，不构成自动测试授权，具体边界见[根目录第 4 节](../AGENTS.md#4-修改安装与测试分工)。
- 完整质量门：`cargo fmt --all -- --check` + `cargo test --workspace` + cargo-ndk 4.1.2，统一由 `scripts/build-linux.sh` 执行；包含测试，不作为未授权测试时的默认构建入口。
## 协议镜像
`runtime-ipc`（RUNTIME_IPC_VERSION=**7**，0/1001-1005/2001-2003/3001-3002/4001-4012/5001-5004/6001-6003/7001-7008/7101-7102/7201-7202/7301/9999；7000+ 属 package-schema/v5，不升会话 IPC）与 `crates/guest-init/src/protocol.rs`（PROTOCOL_VERSION=**7**，decode 单点校验）共享 `protocol/golden/*.json`。
## smithay vendoring
`upstream/smithay` 是 git submodule（tag v0.7.0，commit a166cf4c）。补丁
`upstream/patches/smithay/0001-egl-load-libegl-so-on-android.patch`（libEGL.so 优先）与
`upstream/patches/smithay/0002-compositor-as-text-input-ime.patch`（合成器作为 text-input-v3 IME）与
`upstream/patches/smithay/0003-selection-source-send.patch`（公开 `SelectionSource::send`）与
`upstream/patches/smithay/0004-gles-strided-memory-update.patch`（保留同步/格式转换的带 stride 纹理刷新）；
`Cargo.toml` 用 `[patch.crates-io]`。换机运行 `scripts/sync-submodules.sh`；补丁留在
submodule 工作区，不提交进 submodule。
## 关键 crate 语义
- `rootfs-extract`：入口/hardlink 目标拒绝绝对与 `..`；symlink 祖先禁止写入；symlink 目标是数据；hardlink 降级 copy 记 `degraded_copies`（良性）。
- `guest-init`：协议单写者 = 父进程；子进程 fork 后关 socket，execve 失败经 CLOEXEC pipe 上报；root 默认 HOME=/root、USER=root，普通进程由宿主传入实际账户环境；附加组按 UID 解析用户名。
- **execve 铁律**：argv[0] 必须是程序名本身（曾踩坑，已入单测）。
