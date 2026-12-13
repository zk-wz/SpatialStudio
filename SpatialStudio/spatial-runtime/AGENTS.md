# Spatial Runtime

负责 ARM64 Linux 装载、系统调用转发、身份、挂载、硬链接和会话 IPC，语义见[运行时设计](../../docs/design/LINUX-RUNTIME.md)。产品和独立 Runtime Lab 使用同一份 `libspatial_runtime.so`。会话生命周期由 runtime-supervisor 和 guest-init 管理，测试程序留在 runtime-lab。保持 Android 内核权限和真实失败结果，不按应用名称分派，不改动已有 Guest 数据合同。
