# 真机验证 Phase 5：空间多窗口 / 父子 / popup / 可见性（G5）

> 真机：PICO Swan B3110（PICO OS 6.1.0，Android 16），serial `PB331XPGL6150029G`。
> 日期：2026-08-16（产品代码 Step 1–8）+ 2026-08-17（G5 smoke 闭合）。
> 本文件只记录事实与复现；产品结论同步在 roadmap / phase-5 / progress。

## §A 验证命令（已跑）

设备独占。日常档，不跑 100/200 轮全量。

| 脚本 | 参数 | 结果 | 时长 |
| --- | --- | --- | --- |
| `scripts/smoke-phase5.ps1` | Debug `-Quick -LoopCount 3` | ALL PASS（33 项） | 196 s（3.3 min） |
| `scripts/smoke-phase5.ps1` | Debug `-Quick -LoopCount 10` | ALL PASS | 265 s（4.4 min） |
| `scripts/smoke-phase4.ps1` | Debug `-Quick` | ALL PASS | 202 s（3.4 min） |
| `scripts/smoke-phase5-close.ps1` | Debug `-LoopCount 3` | ALL PASS | 251 s（4.2 min） |
| `scripts/bench-phase5.ps1` | `-Seconds 15 -Procs 2` | 跑通但 **window_id 未按本轮过滤**，数字污染 | ~256 s |

未跑（不阻塞 G5 协议矩阵）：Release smoke、100/200 轮全量、干净 4 窗分窗 P50/P95。

## §B 显示方向（沿用 Phase 3/4，勿回退）

设备呈现 GL framebuffer **不翻转**。正确路径 = 每窗口 FBO（逻辑空间 upright）+ 整窗 blit `Transform::Flipped180`。

orient 探针（非对称四象限：TL 红 / TR 绿 / BL 蓝 / BR 白）：

- readback hash = `12731708847954479909`
- `pixel_00` = `Some([0, 0, 255, 255])`（readback 首行 = buffer 底行 = 蓝）

## §C G5 smoke 九段（已验证）

`guest-window-probe` 五模式 + GPU 探针（two-proc）+ 上限/循环：

1. **orient**：方向门 hash + pixel_00。
2. **multi**：同进程双 toplevel、双容器、title `probe-win-a`/`probe-win-b`、双 close ticket、无 escalation。
3. **two-proc**：第一窗关闭后第二窗（vk anim）继续出帧。headset 未入视时 PICO 观察器报 Hidden → 必须 `SET_VISIBILITY` pin 到 focused(2) 再断言出帧。
4. **parent**：`window_parent` upcall；parent 关闭级联两个 ticket；无 escalation。
5. **popup**：configure → 渲染 hash ≠ orient → 外点 dismiss → hash 恢复 orient。
6. **subsurface**：sub2 动画出帧；重叠像素 `pixel_overlap=Some([255, 255, 0, 255])`（黄 = sub1 在上）。
7. **visibility**：pin 0 停帧；再 pin 2 恢复（unpin 依赖 headset sighted，日常档用 pin 恢复避免 flaky）。
8. **cap**：`SET_MAX_WINDOWS 1` → 1 个 `toplevel_created` + 1 个 `window_rejected`。
9. **loop**：N 次开闭收敛；FD 平台期（LoopCount 10 时 app +32）。

## §D popup 出图（2026-08-17 闭合，勿回退）

先前 smoke 两项失败（`popup commit rendered` / `popup rendered (hash differs)`）时：

- **已验证**：guest stdout `probe:popup:mapped`（client 已 ack + attach + commit）；`popup_configured`；外点 `popup_dismissed` reason=`outside_press`。
- **未进 FBO**：readback 仍为裸 orient hash。

根因（产品，不是探针）：

1. `draw_render_elements` 要 **top-first**。`assemble_elements` 把 popup 树 **append 在全屏不透明 toplevel 之后** → popup 被盖住，hash 不变。修复：popup 子树 **先于** toplevel 树。单树内部 subsurface 已在 parent 前，禁止 reverse。
2. 新 buffer 的 `attrs.damage` 被 `on_commit_buffer_handler` 消费；popup 首帧不能只看父窗口 commit 计数。popup 带 buffer 的 commit 必须重绘 owning toplevel。
3. smoke 在 `popup_configured` 之后 `Reset-NativeDelta` 再等 `frame_presented`：静态 popup 只出那一帧，哨兵被推过之后 8s 空等。修复：同一 delta 内匹配 `frame_presented`。

排查路径（2026-08-17，按时间）：

1. 第一次 smoke 31/33：popup 两项失败。当时怀疑 NativeLog 拉取昨天 4MiB×N 日志时
   被截断、FrameCount 冻住、readback 匹配陈旧 hash。修复：只读取
   `events-native-1.jsonl` 和 `events-native-0.jsonl`；哨兵丢失回落**最新一段**，
   禁止回落全历史。
2. `Ensure-ProbeStaged` 曾放在 `START_SESSION` 之前。session start 的 `GuestProvisioner.stageHostFiles()` 用 **APK assets** 覆盖刚 push 的 host 探针。改为 session 之后再 push。
3. 构建进程的 `CARGO_TARGET_DIR` 指向临时目录，资产任务从项目 target 目录拷到 APK
   的是旧二进制（mtime 08-16、602032 字节）。Linux 构建入口现统一固定
   `CARGO_TARGET_DIR=<repo>/native/target`。
4. guest `session-output.log` 有 `probe:popup:mapped` → **client 已 ack+attach+commit**，不是 configure 没到。
5. compositor 已 `popup_configured` + 外点 dismiss 成功 → grab/树跟踪在；hash 仍是 orient → 像素没进 FBO。
6. 根因落在 `assemble_elements` 顺序（上表 1）+ smoke 哨兵（上表 3）。headset 未入视时 two-proc/visibility 会 flaky（观察器报 Hidden），用 pin 2 固定，与 popup 无关。

其它（勿回退）：

- smithay 通常先发 `xdg_popup.configure` 再发 `xdg_surface.configure`；探针必须 ack 后再带 buffer commit。
- `INPUT_INJECT` 的 press **不带坐标**；motion 必须先行。compositor 在 motion/button/axis 后补 `wl_pointer.frame`（与 Activity 路径对齐）。
- blit 保持 `Transform::Flipped180`；单树内部不要 reverse（reverse 会让 toplevel 盖住 subsurface，目视已踩过）。

## §E 可见性 / 上限 / 输入

- PICO 容器观察器会覆盖未 pin 的调试 visibility。`SET_VISIBILITY` 必须走 pin；tracing 字段名是 `visibility_level`（不能叫 `level`，会被 JSONL 当日志级别吞掉）。
- 窗口上限 8（产品默认）；smoke 用 1 测拒绝路径。
- 级联关闭：parent close → children tickets 收敛，不升级 TERM。

## §F bench-phase5（未解决：无干净 4 窗基线）

目标（handoff）：`-Seconds 15 -Procs 2` → 2× `GPU_PROBE vk dual` = 最多 4 个 L1 anim 窗，分窗 `frame_presented.duration_ms` P50/P95。

### 失败 / 污染经过

1. **第一次**（`cat events-native-{6..0}.jsonl`）：设备上当时约 6 段 × 4MiB。宿主侧拉取全量 JSONL **挂死无输出**（~5 min 后中止，exit 非 0）。
2. **第二次**（只 cat 最新两段，~6.5MB）：循环每 2s 再拉一次，同样挂死；已中止。
3. **第三次**（设备侧 `run-as $PKG grep`，无 `sh -c`）：`run-as` 直接 exec `grep` 不在 app PATH，再次挂起；已改为 `run-as $PKG sh -c 'grep -F …'`。
4. **第四次**（设备侧 grep `frame_presented`，exit 0，~256 s）：哨兵是 `tail -n 1` 的**整行**（通常不是 `frame_presented`）。grep 输出里找不到该行 → `LastIndexOf` 失败 → **不过滤**，把 `events-native-0.jsonl` 里当天所有历史窗都算进去。

污染报告特征：上百个 `window_id`，大量 `frames=1`（旧窗/一次性 map）；另有一批 `frames=90–627`、P50≈0–1ms、P95≈1–3ms 的活跃动画窗（来源含本轮 dual **以及** 更早 smoke/phase4 dual/subsurface，无法拆开）。P95 在 `frames=1` 时脚本算成空（`durs[0.95]` 越界显示 `P95=ms`）。

额外限制（即使过滤修好也成立）：`launchGpuProbe` **vk 单飞**——第一个 dual 还活着时第二次 `GPU_PROBE vk dual` 会被拒。`-Procs 2` 不能保证 4 个窗。

### 已改（脚本）

- 禁止把 4MiB×N JSONL `cat` 进 PowerShell；只 `grep` 最新 `events-native-0.jsonl`。
- 关闭路径只关本轮 `$rows` 里出现过的 id（仍可能含历史污染 id）。

### 未证明 / 未解决

- **4 窗共存 L1 P50/P95 基线不存在**。不能引用第四次报告里的任何分窗数字作为 Gate。
- 活跃窗单帧 0–2ms 只是污染样本上的观感；Phase 4 原单窗 P95 6ms 又因
  L1 cache 未刷新复用 buffer 于 2026-08-19 撤回。**未证明**多窗公平性，
  也未在「其它 PICO 窗口/高质量虚拟环境共存」下测（根 AGENTS.md §7）。
- 干净基线还没做：标记本轮 `guest_cmd_launch` 之后的 `window_id`，只统计这些 id；vk 单飞下应 1× dual（2 窗）或 vk+egl 混开。

## §G Debug 复现

```powershell
pwsh -NoProfile -File scripts/smoke-phase5.ps1 -Configuration Debug -Quick -LoopCount 3
pwsh -NoProfile -File scripts/smoke-phase5.ps1 -Configuration Debug -Quick -LoopCount 10
pwsh -NoProfile -File scripts/smoke-phase4.ps1 -Configuration Debug -Quick
pwsh -NoProfile -File scripts/smoke-phase5-close.ps1 -Configuration Debug -LoopCount 3
```

popup 像素断言：hash ≠ `12731708847954479909` 且 dismiss 后相等。guest 旁证：`files/linux/runtime/session-output/session-output.log` 中 `probe:popup:mapped`。

## §H Release（交给用户测，agent 未跑）

Release smoke **没有**九段矩阵：debug receiver 物理不存在，脚本只做 dumpsys 静态项。换装会卸 debug 包并清空 app 数据。

构建（正式 keystore，拒绝 debug 签名冒充）：

```bash
./scripts/bootstrap-linux.sh
source scripts/lib/linux-common.sh
write_local_properties
(cd SpatialStudio && GRADLE_USER_HOME=../tools/gradle-home ./gradlew clean assembleRelease test testDebugUnitTest checkModuleBoundaries)
pwsh.exe -NoProfile -File "$(wslpath -w scripts/install.ps1)" -Configuration Release
```

若 `INSTALL_FAILED`（debug↔release 证书）：脚本会 uninstall 再装；rootfs 需在头显里再走安装/就绪。

静态 smoke（期望 ALL PASS：无 `RuntimeProbeReceiver`/`DevProbeReceiver`、无 `DEBUGGABLE`）：

```powershell
pwsh -NoProfile -File scripts/smoke-phase5.ps1 -Configuration Release
pwsh -NoProfile -File scripts/smoke-phase4.ps1 -Configuration Release
pwsh -NoProfile -File scripts/smoke-phase5-close.ps1 -Configuration Release
```

脚本**不会**覆盖：戴上头显看主窗毛玻璃、Linux 内容窗无毛玻璃、终端/多窗目视、Release 日志只有 INFO+（JSONL 无 DEBUG）。这些只能人测。结果请回写本分册（通过/失败 + 报告路径）。
