# Phase 6 视频与通用呈现性能交接（2026-09-06）

> **本轮收口，按用户要求暂停，后续另行继续。Phase 6 整体未完成，办公共存
> 2560×1440@60 零丢帧目标未通过。不要把交接完成写成性能 Gate 完成。**
>
> 产品与研究基线：`2d3a2b7`、`6a7dc61`；本文提交仅整理交接，不修改运行逻辑。

## 1. 接手先看什么

1. 根 `AGENTS.md` 与 [当前进度](../progress/progress.md)。
2. [Phase 6 计划](../progress/phases/phase-6.md) §13.1。
3. [真机分册](../research/device-validation-phase6.md) 的末两节：
   `2026-09-05 Host libmpv 与通用 Guest 性能分开复核`、
   `2026-09-06：办公共存、焦点、控制栏与预热线索`。
4. 需要修改架构时读 [roadmap](../progress/roadmap.md)；修改具体模块前读其 AGENTS。

旧 [phase6-handoff.md](phase6-handoff.md) 是 8 月归档；其中 mpv sw-WSI wrapper、
Host 解码尚未实现等状态已经过时，不能覆盖本交接与当前代码。

## 2. 用户目标与现场约束

- 优先**所有 Linux 应用共享**的优化，允许架构调整；不能只调 mpv 参数交差。
- 目标包含窗口放大及其它 PICO 窗口、电脑串流、高质量环境共存。用户办公导致的低帧率
  是目标场景失败，不是应剔除的噪声。不能通过抢焦点、关其它软件、关控制栏或禁温控达标。
- 用户原视频约 2100×1000，并希望至少 1440p60 流畅；不要删除 home 内用户视频。
- 用户最后报告第二轮整体较流畅，提出冷启动可能性后出门。**这是假设与体验证据，
  不是已证明根因**。下次先询问佩戴/办公状态；亮屏不等于佩戴、聚焦或办公共存。
- 人工对照时用户要求保留主软件位置：只打开播放器，不要安装/重启主软件后立刻要求
  用户按秒配合。以视频实际出现和输入日志为准，不以发出命令的时刻代替。
- 多人协作；提交使用当前操作者身份，不将个人姓名/邮箱写死进脚本或 Git 配置。
  本轮均本地提交，未 push。

## 3. 当前实际架构

|路径|实际行为|不能混淆的边界|
|---|---|---|
|Guest mpv|`/usr/bin/mpv` 0.41.0，软件解码，gpu-next/Vulkan → Turnip/KGSL → Wayland → L1 → Android Surface|此路径不经过 Zink，未透明使用 Host MediaCodec|
|其它 Guest GL 应用|Zink → Turnip/KGSL → 同一 Wayland/Bridge|通用 callback、L1、输入优化可共享|
|Host 媒体功能|Debug 使用 libmpv，软件与 MediaCodec 解码共用 Host 输出/控制接口|独立功能，不是所有播放器的系统解码兼容层|
|Release Host 媒体|仍为 Android framework MediaPlayer，不打包 Debug libmpv|旧 HEVC Gate 不自动继承到新引擎|

Mesa 当前为 26.1.6 + 项目补丁，`GPU_PROVISION_REV=gpu-rev-4-patch-files`，不是早期
AI 建议中的 26.2/26.3。Smithay 0.7.0；单 PRoot session、单 compositor、多窗口。
L1 仍有 CPU mmap / GL 纹理上传、逐窗 FBO 与整窗 blit，不是零拷贝。Guest-owned L2
在当前固件已闭死；Host-owned AHardwareBuffer 是独立、尚未证明的 PoC，不能混为已打通。

## 4. 已提交并保留的模块

|提交|保留内容|
|---|---|
|`5d2c2fd`|Debug Host libmpv、版本 2 受控控制接口、字幕/速度/重建；见 [架构文档](../research/host-libmpv-architecture.md)|
|`f279f96`|通用 callback 连续相位/及时 flush、suspended；Smithay 0004 带 stride 更新，避免重复压紧|
|`ad37961`|迟到 commit 可消费当前未使用的 callback tick，仍保留逐窗节流和 Hidden hold|
|`aeafb97`|L1 各阶段微秒墙钟耗时、实际 allocation/refresh 计数|
|`2d3a2b7`|原始 PICO focused/onstage/sighted 与 Android window focus 分开记录|
|`0910e20`、`6a7dc61`|架构边界、全部失败/成功样本与后续计划|

关键源码：

- `native/crates/wayland-core/src/{state.rs,handlers.rs,run.rs,config.rs}`：callback、commit、事件循环。
- `native/crates/host-renderer/src/{linear.rs,tree.rs,backend_impl.rs,dmabuf_sync.rs}`：L1、缓存、同步、两遍绘制。
- `upstream/patches/smithay/0004-gles-strided-memory-update.patch`：stride 上传。
- `SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/LinuxContainerActivity.kt`：原始空间/Android 状态。
- `SpatialStudio/media-bridge/`：Host 媒体，**不是本轮 Guest 播放性能的替代答案**。

## 5. 已验证及失败事实

- callback/stride 的早期 2100×1000 短测从约 45.9 次提交/秒提升到约 54；迟到 tick 修正
  三轮约 57～59。后续办公 1440p60 长测仍只有 50.63 次/秒、VO drop=549，不能只引用最好成绩。
- 最近办公修前 30 秒：52.49 次提交/秒、VO drop=220，141 次等满约 5 ms 后无新上传。
  成功刷新帧的纹理 API 平均约 2.46 ms，直接 mmap/munmap 合计约 0.13 ms；均是 CPU
  墙钟计时，不是 GPU 执行时间，不能据此直接论证永久映射收益。
- 第二次人工对照不重启主软件：45 秒约 57.96 次提交/秒，VO drop=85，186 次 fence hold。
  10～20 秒仅改变视线阶段约 59.60 次/秒；实际首次鼠标进入在 25.639 秒，focus 改变在
  26.413 秒，27～40 秒约 57.31 次/秒。没有精确眼动时间或 OSC 可见回执，不能直接归因。
- 自动同进程每 10 秒交替隐藏/显示 OSC，三次显隐：60 秒约 59.60 次提交/秒，drop=39，
  127 次 fence hold；稳定区间约 59.4～59.9。控制栏增加一道 GPU pass，但未复现严重卡顿。
  用户已不办公，且未覆盖连续 hover/tooltip/seek，所以不证明高负载 UI 没有问题。
- 原始状态证明这些播放中段没有 Hidden；`isSighted` 是视野内可见，不是眼睛注视。
  PICO 官方说明高负载可限非焦点窗口，但不能据此断言所有卡顿都由系统限速造成。
- 播放期间只读快照中 Host、PRoot、Guest mpv 均处于 top-app，未见 Guest 留在后台组；
  只有单时刻证据，不代表全部线程和完整切换过程。没有修改 cpuset 或优先级。

**计数纪律**：Host 提交次数 ≠ 纹理更新次数 ≠ 不同视频帧数 ≠ 头显实际显示次数。
decoder drop=0 不足以证明软件解码在所有负载下都无瓶颈；各阶段 P95 不能相加。

### 已撤回，不要误当产品方案

- pacing tick 合并重绘：约 50.13 次/秒、drop=116，未证明收益。
- 上传前提前 callback：三轮未证明收益，未保留。
- Smithay pre-commit acquire blocker：两轮约 34.89/25.82 次/秒；虽消除 5 ms hold，
  整体未改善，可能将 frame permission 串行化到 GPU 完成后。源码已删除，当前没有 `acquire.rs`。
- “只监听最新 buffer 完成后重绘”的草稿未部署，不能记作已验证。
- EGL 时间戳探针：queue/render/latch 有值，display-present 为 INVALID；探针已删除。
  不广告虚假的 presentation/fifo 协议。临时 mpv no-wait 参数未进入产品。

## 6. 下次建议执行顺序

1. 先验证冷/热假设：分别控制 Host 进程/EGL context 重建、Guest mpv 新进程、隔离目录
   的空/热 shader cache、首次与重复 OSC。不得删除用户缓存；明确保持哪些缓存不变。
2. 同一进程先做 UI 显隐，再单独做鼠标 hover/tooltip/拖动；保留实际输入、focus、可见性
   时间线。不能把“20 秒打算操作”当真实事件，也不能将 async OSC request 当生效回执。
3. 再复测办公共存、温控与窗口放大。冻结同素材/长度/尺寸/driver，至少三轮正式样本；
   接近 60 的提交率仍须核对实际新画面与最终目视。
4. 根据证据选**通用**改造：最新 buffer 就绪后重新呈现（不阻塞整条 commit/回调链）、
   减少不必要的全帧复制/合成遍数，之后再考虑渲染线程拆分。方向/圆角/父子树/关闭 drain
   都必须回归。全量重构前先写单一成功证据和停止线。
5. Host-owned buffer 单独 PoC；Direct Freedreno/KGSL 与 Mesa 版本升级独立 A/B。
   不将它们与 CPU 解码、PICO 调度、L1 复制混成一个实验。

Host libmpv 尚余 HEVC 新引擎矩阵、多音轨/旋转/损坏流、长稳、发布许可证/source offer
等工作，见架构与真机分册；跨播放器硬解需要另行评审标准后端与共享帧接口。

## 7. 测试与复现入口

最新完整 Debug smoke：`tmp/smoke-device-20260906-160859/report.md`，108.0 秒全绿；
Turnip/Zink L1、方向与层级像素、resize、popup/subsurface、正常/升级关闭通过。
Gradle Debug 单测/模块边界、共享窗口契约检查和可运行 Rust workspace 测试通过。
wayland-core 直接 host 测试被既有 ndk-sys Android-only 依赖拒绝，不能写为该 crate 单测通过。
**本轮 handoff 仅改文档，不重新安装或跑设备测试。**

在仓库根、项目 Linux 工具链下：

```bash
source scripts/lib/linux-common.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew :app:assembleDebug testDebugUnitTest checkModuleBoundaries --console=plain)
bash scripts/install-linux.sh --configuration Debug
bash scripts/smoke-device-linux.sh --configuration Debug --full --quick --loop-count 1
```

重新取当前窗口使用项目 `spatial-device-debug` skill；设计新对照使用
`spatial-benchmark-builder`；依赖 PICO 状态/API 时使用 `pico-spatial-sdk`。
现有临时分析入口在 `tmp/guest-video-{review,summary,stage-summary,gaze-summary}.py`，
原始证据在 `tmp/guest-video-review/`。它们是本机探索资产、未提交、不是正式 benchmark，
部分旧样本 run_id 不完整；换环境需按分册步骤重建，不假定这些文件一定存在。

Release **仅由用户另行执行**，本轮未跑，须正式 keystore：

```bash
source scripts/lib/linux-common.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew assembleRelease --console=plain)
bash scripts/install-linux.sh --configuration Release --allow-data-reset
bash scripts/smoke-device-linux.sh --configuration Release
```

换签可能卸载并清除 app 数据/rootfs/home，先备份，重装后恢复 rootfs/overlay。
Release smoke 只断言无 probe receiver、非 DEBUGGABLE 等静态项，不证明视频性能、
声画同步、字幕、空间缩放、最终光学清晰度。Debug 功能绿不能替代这些验收。

## 8. 工作区与清理注意

- 交接前顶层产品/文档改动均已提交；`upstream/proot`、`upstream/smithay` 仍显示 dirty。
  保留已有工作区与项目补丁，不 reset、不提交 submodule dirty 内容，不顺带改其它人工作。
- 已知独立供应链核对项：Smithay 0002 文件实际 SHA 为
  `54f8b000a912ae4cd5c49c55fd9bc581cac4dfc1bacfcb64b210f777930edf11`，manifest 仍登记
  `84e2d082e6729a8574281386ff9a3626d09acebe6ed4b4342bf6f9a0dbc6530a`，本轮未修。
  新 0004 的校验不能覆盖这个旧差异；修复须独立审计来源及构建缓存影响。
- 临时 OSC 控制 Lua 和传输暂存文件已核对 hash 后删除，测试 helper 已恢复；
  用户视频、配置、shader cache、rootfs/home 均未清除，所有测试播放器已 EOF 结束。
- 仍保留测试目录中的生成 1440p60 素材、早期媒体/字幕与忽略的原始证据用于后续。
  临时媒体、失败 `.part` 和干净 Smithay 补丁重放树是否仍存在，下次先列出并核对归属；
  不按宽泛 glob 清理，也不要删除用户原视频或已有 2100×1000 夹具。
- 本轮止于交接，不继续部署、播放、性能实验或升级 Mesa。恢复工作时先确认设备现状，
  不沿用历史 windowId、PID、焦点、温度或用户正在办公与否的假设。
