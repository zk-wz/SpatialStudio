# 基准测试有效性与同内核验证矩阵

在创建容器/虚拟机、验证新 target、判断环境等价性或安排真机 Gate 时读取本文件。

## 1. 先冻结验证契约

从当前目标设备证据读取，不凭记忆硬编码：

- 完整 `uname -r`、`uname -a` 和 `/proc/version`；
- `aarch64`、page size、PREEMPT 状态；
- `/proc/config.gz` 或等价 config 的解压内容 SHA-256；
- 可取得时记录 kernel source/tag/commit、构建 ID 与镜像 hash；
- rootfs asset SHA、guest-base asset SHA、suite version；
- VM/container 类型和 QEMU/container runtime 版本。

项目现有设备记录曾观察到 `6.12.58-android16-6-maybe-dirty-4k`、aarch64、4 KiB page；执行验证时仍应重新读取当前分册或设备，避免固件升级后沿用旧值。

## 2. 验证层级

|层级|环境|必须验证|严禁推导|
|---|---|---|---|
|V0|WSL/host 静态检查|布局、注册、权限、语法、schema、失败状态|运行时与性能|
|V1|AArch64 QEMU user-mode + PRoot|同 userland 资产、安装、AArch64 构建、路由、报告|目标内核语义、CPU/I/O 成绩、GPU|
|V2|AArch64 full-system VM 或满足契约的容器宿主|同内核版本下的 syscall、文件系统、权限、资源限制和脚本行为|PICO vendor 驱动、SELinux 域、硬件性能|
|V3|原生 AArch64 Linux|CPU/内存/I/O 的原生可移植性参考|Swan 等价性|
|V4|目标 PICO 真机|KGSL/Turnip/Zink、Surface、生命周期、温度、共存和产品体验|未实际执行的配置|

V0/V1/V2 是新 portable target 的最低构建验证。只有完全不依赖 Linux 内核运行行为的纯报告变更，才可在说明原因后免除 V2。任何硬件/PICO target 必须增加 V4。

## 3. 容器还是 VM

容器共享宿主内核。只有宿主同时满足目标架构、基础版本、page size，并达到本次声明所需的 config 身份时，容器才可作为 V2。当前 x86_64 WSL 和 QEMU user-mode 都不符合。

否则使用项目内 AArch64 full-system VM：

1. 将下载、工具、磁盘和结果分别放到 `downloads/benchmark-validation/`、`tools/benchmark-validation/` 和 `tmp/benchmark-validation/<id>/`。
2. 固定 QEMU、固件、内核、initramfs/rootfs 的来源、版本和 SHA-256。
3. 启动与当前设备相同基础版本的内核；优先使用匹配的 Android common/vendor source 与 config。
4. VM 内使用与 APK 一致的 rootfs/guest-base；资产不一致时显式记录，不得更新 manifest 来掩盖漂移。
5. 禁用不受控后台工作，记录 vCPU、内存、磁盘后端、文件系统和缓存模式。
6. 保留可重置的干净快照；每个新 target 从已知状态开始。

同版本内核不等于同硬件。VM 结果固定写 `performanceComparable=false`。

### V2 主机入口契约

项目一旦开始新增 portable target，就应提供或补齐统一入口
`scripts/benchmark-kernel-vm-linux.sh`，至少支持：

```text
build                         构建/校验固定 VM、内核和 rootfs
doctor                        输出环境 JSON 并执行内核契约 Gate
smoke                         从干净快照执行全套 smoke
run target <category/target>  在 VM 中执行与真机相同的 guest 命令
shell                         仅用于受控排查
```

`build` 必须可幂等重用匹配 manifest 的资产；任一 kernel/rootfs/guest-base/QEMU hash
变化时重建或拒绝，不能静默沿用。`doctor` 必须调用本 skill 的
`check-environment.py`；`smoke` 必须调用 `check-layout.py` 和 `check-results.py`。
状态写入 `tmp/benchmark-validation/<id>/state.json`，至少记录 schema、所有输入 hash、
VM 参数、`kernelStatus` 和 `performanceComparable=false`。入口缺失或 doctor 未达到本次
要求的内核状态时，新 target 只能标为待验证，不能进入“构建完成”。

## 4. 内核身份状态

- `KERNEL_EXACT`：架构、page size、完整 release、config hash 均匹配；若项目能取得 source/build identity，也必须匹配。
- `KERNEL_VERSION_ONLY`：仅基础版本匹配，完整 release、vendor config/source 或 build identity 未证明。
- `KERNEL_MISMATCH`：架构、page size 或基础内核版本不匹配，或已知 config hash 冲突。

没有 config 不等于 config 相同。无法取得/启动 vendor 内核时可以完成 `KERNEL_VERSION_ONLY` 的 V2 行为验证，但最终报告必须把 exact 列为未证明；需要 exact 的任务应停止而不是降级措辞。

使用 `check-environment.py` 生成机器可读环境证据。`--require-exact` 用于 exact Gate；普通模式在 version-only 时成功退出但明确输出状态，mismatch 始终失败。

## 5. 每个新 target 的验证顺序

1. `check-layout.py`；Shell 用 `bash -n`，Python 用 `py_compile` 或项目既有 Gate。
2. `./run.sh list` 必须只出现一次新 target。
3. `BENCH_PROFILE=smoke ./run.sh target <category>/<target>`。
4. 同分类 smoke；再执行全套 routing/smoke。
5. `check-results.py` 验证 raw、metrics 和 summary 一致性。
6. 失败注入：至少覆盖缺命令；按 target 再覆盖无显示/错误 backend、direct I/O 不支持、只读目录或资源不足。预期结果必须为明确 SKIPPED/FAILED，不能静默换路径。
7. 在 V2 从干净快照执行完全相同的单 target、分类和全套命令，保存环境 JSON 与结果。
8. 需要时在 V3 取得参考；涉及 GPU、PICO、SELinux、生命周期、热或真实成绩时执行 V4。

测试安装幂等性、结果目录互不覆盖、重复部署保留 `results/work/.cache`，以及中断后不会把不完整文件标成成功。

## 6. PICO 真机停止线

PICO 官方性能资料可帮助选择启动、响应、帧、内存、功耗/温度和 Trace 维度；PICO Emulator 官方也明确存在分辨率、FOV、渲染和硬件能力差异。它们不能替代真机证据。

V4 至少要求：

- Debug 设备验证按根 `AGENTS.md` 执行；Release 仍交给用户，除非当轮明确授权；
- standard profile 至少三次，记录其它 PICO 窗口和高质量虚拟环境是否共存；
- 图形测试固定 1920×1080，验证真实 Turnip/Zink、Wayland、FIFO 和目视出图；
- 温度/频率/功耗只使用可信 Android/PICO 采样源，guest 不可读 sysfs 时不推测；
- 报告分别列出 VM 已证明、真机已证明和仍未证明内容。

官方入口：

- https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt
- https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_性能与调试_概览.md
- https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_性能与调试_性能优化.md
- https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-toolkit_pico-emulator_了解-pico-emulator-与真机的差异.md
