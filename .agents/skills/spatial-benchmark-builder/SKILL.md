---
name: spatial-benchmark-builder
description: 为 SpatialStudio 设计、新增或修改可复现的 Linux/PICO 基准测试及其指标、profile、结果格式和验证环境。适用于 benchmark 套件构建与评审；仅运行既有测试或普通性能诊断时不要使用。
---

# SpatialStudio 基准测试构建

当前开发阶段，涉及APK的构建、安装、实验、诊断和回归统一使用Debug；本地testing目录、开发CA及调试入口只用于Debug。除用户当轮明确要求Android Release专项外，不构建、安装、运行Release smoke或在交付中附带Release换装命令。目录releaseId、软件包发布和Guest优化构建不等于Android Release。

构建能回答明确性能问题、可复现、可审计且不会把模拟环境成绩冒充 PICO 真机事实的基准测试。保留当前项目的 portable guest suite 与 Android/PICO 产品级测试边界。

## 开始前

1. 读取仓库根 `AGENTS.md`、`benchmarks/AGENTS.md`、`docs/research/performance-baseline-suite.md`，以及本次变更实际涉及的当前 phase/progress。不要通读无关研究。
2. 写明一个具体问题、成功证据和停止线。未定义用户价值、指标或比较对象时，不要先选工具。安排设备运行时先读[真机验证次数与窗口预算](../../../scripts/AGENTS.md#真机验证次数与窗口预算)，区分统计样本数、套件执行次数和窗口开闭次数，采用满足指标要求的最少轮数及窗口数。
3. 查阅候选工具和 workload 的当前官方/上游一手资料，记录版本、URL、hash、许可证和访问日期。
4. 若结论依赖 PICO OS 6、Spatial SDK、PICO Emulator、WindowContainer、Surface、KGSL、温度或设备生命周期，同时使用仓库内 `$pico-spatial-sdk`。官方文档只能证明声明的接口/语义；模拟器和 VM 不能证明真机性能。

## 按任务加载参考

- 新增、移动或部署文件时，读取 [文件系统契约](references/filesystem-contract.md)。
- 选择大类、具体 target 或比较口径时，读取 [分类与目标选取](references/benchmark-taxonomy.md)。
- 创建容器/虚拟机、判断同内核或安排真机 Gate 时，读取 [验证矩阵](references/validation-matrix.md)。
- 新增指标、报告字段或判断一次结果是否有效时，读取 [结果契约](references/result-contract.md)。

只读取本次工作真正需要的参考。涉及新 target 时通常需要全部四份；仅调整报告 schema 时不必加载分类文档。

## 构建流程

### 1. 先分类测试层级

- 通用 guest 资源基线放入 `benchmarks/assets/benchmark-kit/`，保持同一 `run.sh` 命令可在 Arch Linux ARM、验证 VM 和 PICO guest 中运行。
- Android/PICO 冷启动、容器、输入到显示、Surface 帧、Shared Space 共存等产品链路使用项目设备脚本或 Android benchmark，不塞入 portable guest kit。
- 网络默认不进入一键全套；只有受控对端、固定拓扑和明确隐私边界时才加入。

### 2. 评审候选 target

按分类参考中的准入表检查覆盖增益、可复现性、AArch64 支持、固定输入、解析稳定性、许可证、资源预算和失败可观测性。以下任一项成立就拒绝进入正式套件：

- 只有不可解释的综合分，或没有原始日志；
- 静默换 renderer、I/O 模式、分辨率、线程策略或 workload；
- 依赖滚动下载但没有版本/hash，或依赖不可控远端服务；
- 不能定义指标单位、方向、样本数和正确性断言；
- 与现有 target 重复且没有新的产品决策价值。

### 3. 实现可移植 target

- 使用稳定的 `分类/target-id`，在分类 `targets.txt` 中显式注册，入口为可执行的 `<target>/run.sh`。
- 复用 `lib/common.sh` 的 profile、`emit_metric`、`skip_target` 和受控目录；共享逻辑只放 `lib/`。
- 写入仅限 `results/`、`work/`、`.cache/`。缺少依赖或真实 backend 时输出 `SKIPPED`；执行错误输出 `FAILED`。
- 固定源码放入现有 vendor 资产策略并校验 SHA-256；安装仍由用户显式以 root 运行完整 `pacman -Syu --needed`，Android UI 不执行包管理器。
- 改动结果 schema 时同步 runner、report、验证器和研究文档，不让旧结果被错误解释为新格式。

### 4. 逐层验证

按验证矩阵执行 V0 至适用的最高层；不得越级推导：

1. V0：布局、注册、权限、Shell/Python 静态检查和结果 schema。
2. V1：现有 AArch64 QEMU user-mode/PRoot 验证安装、AArch64 构建、路由和报告；成绩不可比较。
3. V2：在当前项目内创建同目标内核版本的 AArch64 full-system VM；只有宿主本身满足内核契约时才允许用容器代替。
4. V3：需要跨机器 CPU/内存/I/O 可移植性时使用原生 AArch64 Linux。
5. V4：GPU、PICO Surface、Android/SELinux、温度、生命周期和产品性能必须在目标 PICO 真机验证。

当前 WSL 的容器和 QEMU user-mode 共享 WSL 内核，不能满足 V2。V2 至少核对架构、目标内核基础版本和 4 KiB 页；要声明 `KERNEL_EXACT`，还必须匹配完整 release 与内核 config hash。无法取得 vendor config/内核产物时只能报告 `KERNEL_VERSION_ONLY`，不能把状态改名为 exact。

### 5. 形成证据并收尾

- 保留环境身份、原始输出、TSV、CSV、Markdown 和验证状态；分别写明 `已验证`、`不可比较`、`未证明`。
- 真机 standard profile 至少三个样本，并记录 suite/profile/源码、线程、I/O、分辨率、renderer/backend、其它 PICO 窗口共存情况和目视出图结果。三个样本不要求重跑三套完整矩阵或重开三个窗口；优先复用会话/窗口，只有冷启动或重建指标才按样本开闭。失败先定位并只补无效样本，不重复已有效样本凑更多轮次。
- 运行确定性检查器：

```bash
python3 .agents/skills/spatial-benchmark-builder/scripts/check-layout.py \
  benchmarks/assets/benchmark-kit --git-tree
python3 .agents/skills/spatial-benchmark-builder/scripts/check-results.py \
  <result-directory>
python3 .agents/skills/spatial-benchmark-builder/scripts/check-environment.py \
  --expected-arch aarch64 \
  --expected-kernel-release '<device uname -r>' \
  --expected-page-size 4096 \
  --output <validation-directory>/environment.json
```

- 新 target 依次运行 `run.sh list`、单 target、category、all smoke；再在 V2 执行相同命令。硬件相关 target 在真机执行同一 target 的 guest 命令；只有共享 runner、分类路由或共存行为变化才扩展相关 category/all，不能将 V0/V2 的套件检查顺序自动复制为多轮真机全套测试。
- 更新本轮真实涉及的 research/phase/progress，完成相关检查；benchmark构建与证据同步不自动提交。只有用户明确要求整理工作时才使用[会话整理提交](../spatial-commit-organizer/SKILL.md)，不纳入结果、镜像、缓存、下载或凭据；未明确要求不push。

## 完成判定

只有 source 与 runtime 文件边界正确、目标选择有证据、V0/V1/V2 通过、结果契约有效，且所有硬件相关结论完成 V4 或明确列为未证明时，才称该 benchmark 构建完成。同内核 VM 只证明内核相关行为和脚本有效性，不自动产生可与 Swan 比较的性能数字。
