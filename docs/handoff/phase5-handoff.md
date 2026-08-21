# Phase 5 交接文档（2026-08-16 会话中断点）

> 接手本阶段前必须重读本文件 + `docs/research/` 全部文档（尤其
> `device-validation.md`、`device-validation-phase4.md`、`technical-route-analysis.md`、
> `x11-wayland-compatibility.md`）+ `docs/progress/{progress,roadmap,phases/phase-5}.md`。
> 证据优先级：真机 release 实测 > 上游官方资料 > 社区实现 > 早期 AI 推断。
> 思考用英文且以 "We need..." 起手；向用户汇报用简体中文。

## 1. Plan 文档

- **权威计划**：本会话的 plan 文件在会话 local 目录：
  `C:/Users/zk-wz/.omp/agent/sessions/--D--Projects-Development-XR-SpatialDesktop--/2026-08-16T11-01-47-803Z_01a00a3c-209c-7000-99a1-c1aa270b8e7d/local/phase5-multiwindow-plan.md`
  （slug `phase5-multiwindow-plan`，已批准）。若新会话无法访问 local://，
  以本文件 + `docs/progress/phases/phase-5.md` 为准；plan 中的架构决策
  （FBO 树渲染 / L1 wrapper / 60-30-0 预算 / 级联关闭 / 窗口上限 8 / 固定
  1920×1080）已全部实现并被真机验证，无需重新决策。

## 2. 完成状态（本会话已实现 + 真机验证）

**Step 1-3（模型 + 协议接线 + Kotlin 管线）— 完成，真机验证**
- `window-model`：ToplevelModel 新增 session_id/pid/title/role/modal/origin/
  container_state/surface_generation/focused/visibility + `validate_parent`
  （SelfParent/UnknownParent/ParentClosed/Cycle）+ `children`；40 条单测绿。
- `wayland-core`：new_toplevel 读 parent/title/modal + 4 参 `on_window_request`；
  `parent_changed`/`title_changed`（250ms 节流）；config 增 session_id/
  max_windows/visible_pace_ms；新 upcall trait（parent/title/rejected）。
- JNI + Kotlin：onWindowRequest 4 参（两边必须同轮改）、registry 增
  appId/title/visibility + update* 方法、CompositorStartConfig 增
  sessionId/maxWindows/visiblePaceMs、SpatialApplication 传 sessionId。
- 真机：smoke-phase4 -Quick 全绿（L1 hash 不变、foot、close 全矩阵）。

**Step 4（渲染树切换）— 完成，真机验证**
- `host-renderer/src/tree.rs`（新）：`L1ImportRenderer` wrapper（Renderer/ImportMem/
  ImportMemWl/ImportDma 全委托；`ImportDmaWl::import_dma_buffer` 覆盖 = L2 可用则
  委托，否则 L1 CPU 上传）+ `L1TextureCache`（32 条，按 wl_buffer 协议 id）。
- `EglBackend::render` → `render_tree`：每窗口 FBO（import_memory 零填充，
  懒建）← `assemble_elements`（toplevel 树 + popup 树）→ clear → 绘制 →
  **blit Transform::Flipped180** → 窗口 surface；`on_commit_buffer_handler`
  在 commit 首行接管 buffer 生命周期（current_buffers/deferred_release 删除）；
  `rendered_commits` 提交计数器解决新 buffer 提交的渲染触发（update_buffer
  消费了 attrs.damage）。
- `linear::upload` 改为 `&mut GlesRenderer` + **flipped=true** 声明。
- `guest-window-probe` 新 crate（静态 musl；wayland-scanner 从最小化
  `wl_subcompositor.xml` 生成 wl_subcompositor/wl_subsurface 绑定——wayland-client
  0.31 核心协议集里没有这两个接口，探针里 `core_extra` 模块解决）。
- `build-guestclient.ps1` 双 crate；`build.ps1` 主机 cargo test 排除新 crate。
- **真机关键事实（实测，勿回退）**：
  - **该设备呈现 GL framebuffer 不翻转**；正确显示要求 framebuffer 内容 =
    buffer 的垂直镜像。即 blit 必须 **Flipped180**（readback 首行 = buffer
    底行；orient 探针正确值：hash=12731708847954479909、
    pixel_00=`Some([0, 0, 255, 255])` 蓝）。会话中途曾改成 Normal——
    **是错的**（用户目视 foot 文字上下颠倒即发现），已改回。
  - L1 导入必须声明 flipped=true（元素系统按 buffer 行序 0=top 处理）；
    Flipped180 blit + flipped=true 组合 = L0/L1 显示都正确。
  - `draw_render_elements` 期望 **top-first** 元素顺序；`render_elements_from_
    surface_tree` 的返回序（subsurface 在前、toplevel 在后）**直接符合**，
    不要再 reverse（会话中加过 reverse，导致 toplevel 最后绘制盖住子面——
    用户目视发现）。
- 真机：orient 方向门 + smoke-phase4 -Quick 全绿 + smoke-phase5-close -Quick 全绿。

**Step 5（popup + subsurface）— 完成，真机验证**
- PopupManager track/commit/grab/reposition + 约束（slide+flip，clamp 1920×1080，
  resize 不做）+ 外点 dismiss（`under_from_surface_tree`）+ 关窗 parent_close
  dismiss + destroyed 清理。
- commit 路由：非 toplevel surface → `owning_window`（popup 走
  `find_popup_root_surface`，subsurface 走 `compositor::get_parent`）；
  `popup_manager.commit` 每 commit 必调。
- **真机关键事实**：smithay 先发 xdg_popup.configure 再发 xdg_surface.configure
  → 客户端必须先 ack 后 commit（探针 `popup_commit_after_ack`）；popup 渲染
  位置、外点 dismiss、销毁全链路验证通过。
- **真机关键事实**：commit 渲染必须用 **toplevel surface** 作树根
  （`self.toplevels.get(&window_id)`），不能用提交中的 subsurface。
- subsurface：wl_subcompositor 全局已由 delegate_compositor 提供（无需额外
  state）；sub2 用 set_desync（sync 子面只在父提交时应用）；z-order
  readback `pixel_overlap`（物理 200,200 → GL(200,879)）= 黄 = sub1 在上，实测通过。

**Step 6（可见性/帧预算/上限/级联）— 完成，真机验证**
- ControlMsg::Visibility/TopologyDump/SetMaxWindows/PinVisibility/UnpinVisibility；
  `handle_visibility` + 三级 pacing（Hidden 持留回调、Visible=32ms、
  Focused=16ms，`callback_pace`）；commit 的 Hidden 快路径（不渲染、持留回调）；
  窗口上限（models.len() >= max_windows → Failed + xdg close +
  `on_window_rejected`）；`cascade_close_children`（handle_close_window + destroyed
  都触发）；`dump_topology`。
- **真机关键事实**：PICO 容器状态观察器（Step 7）会持续上报真实状态，把调试
  广播的 visibility 立即覆盖 → 加了 **pin 机制**（nativePinVisibility/
  nativeUnpinVisibility；SET_VISIBILITY 走 app 级 RuntimeProbeReceiver pin，
  UNPIN_VISIBILITY 解除）。pin 0 → 出帧停摆（2 帧内）+ unpin → 恢复，实测通过。
- **真机关键事实**：tracing 事件字段不能叫 `level`（被 JSONL 格式化器当作日志
  级别吞掉）→ `window_visibility` 事件字段叫 `visibility_level`。
- 上限实测：SET_MAX_WINDOWS 1 + multi = 1 toplevel_created + 1
  window_rejected(window_cap_reached) ✓。

**Step 7（Kotlin 容器状态观察 + 调试广播）— 完成，真机验证**
- LinuxContainerActivity：`getSpatialContainerStateObservable`（**R8 处理过的
  AAR 没有 Kotlin metadata → 必须用反射调 ContextExtKt 静态方法**，直接 import
  会 Unresolved）+ recomputeVisibility（focused∧onstage=2 / sighted=1 / else 0）
  + onDestroy removeObserver（顺序铁律：registry 先于 super）。
- DevProbeReceiver（windowhost debug 源集）：OPEN/CLOSE_TEST_WINDOW +
  INPUT_INJECT（kind 0 motion / 1 press / 2 release / 3 axis；**press 事件不带
  坐标，dismiss 用 last_pointer → smoke 必须 motion 先行**）。
- RuntimeProbeReceiver（app debug）：SET_MAX_WINDOWS / DUMP_TOPOLOGY /
  SET_VISIBILITY(pin) / UNPIN_VISIBILITY。**模块边界**：compositor 访问只能在
  app 级 receiver（windowhost 不依赖 compositor-host）。
- 真机：观察器事件流持续到达（52+ window_visibility 事件）验证。

**Step 8（探针 + 构建链）— 完成，真机验证**
- `guest-window-probe` 五模式：orient / multi / parent / popup / subsurface。
  **探针 stdout 不可见**（supervisor 不采集 guest stdout）→ smoke 全部经
  native/Kotlin 事件断言。
- sub2 动画黑条限制在顶部 100 行（重叠区 (150-250,150-250) 保持确定性
  cyan/yellow，供 z-order 像素断言）。
- build-guestclient.ps1 双 crate；GuestProvisioner stageHostFiles 双二进制；
  app build.gradle.kts 任务输入含新 crate。

## 3. 当前 todo 状态

- [x] Step 1: window-model ToplevelModel + parent validation
- [x] Step 2: wayland-core parent/title wiring + upcalls
- [x] Step 3: Kotlin pipeline registry/JNI/upcall handlers
- [x] Step 4: host-renderer surface-tree + L1 wrapper + FBO
- [x] Step 5: popup + subsurface protocol integration
- [x] Step 6: visibility tiers + frame budget + cap + cascade
- [x] Step 7: Kotlin container state observation + debug broadcasts
- [x] Step 8: guest-window-probe crate + build chain
- [ ] **Step 9: smoke-phase5 + bench-phase5 收尾**（进行中，见 §4）
- [ ] Step 10: 文档同步（见 §4 清单）

## 4. 剩余工作（按序）

### 4.1 smoke-phase5.ps1 收尾（最高优先，脚本 bug 已定位未全部验证）

脚本已写（`scripts/smoke-phase5.ps1`），设备实测 2 轮：第二轮 **33/36 PASS**。
3 个失败全是**脚本问题，不是产品 bug**（产品行为均已人工实测通过）：

1. 根因：RUN_CMD 单飞——前一个探针进程退出有 ~1s 滞后，紧接的 LaunchProbe
   会被拒发（无事件），而 NativeDelta 哨兵被 JSONL 轮转丢掉时会兜底返回全日志
   → WaitNative 匹配到**陈旧事件** → 拿到死窗口 id → 后续断言全空转。
2. 已修的脚本问题（**尚未重跑验证**）：
   - `LaunchProbe`：3 次重试（每次重发 RUN_CMD + 轮询 guest_cmd_launch）。
   - `Readback`：按 window_id 限定匹配 hash 事件（防跨窗口陈旧匹配）。
   - `CloseAndConverge`：按 window_id 匹配全日志（多窗同时关闭时事件可能落在
     哨兵前）。
   - two-proc 段重设计：第二进程改用 GPU_PROBE vk anim（RUN_CMD 单飞不允许
     两个 guest-window-probe 并存；vk anim 持续出帧供隔离断言）。
   - orient/subsurface 像素 needle 修正为 `"pixel_00":"Some([0, 0, 255, 255])"`
     与 `"pixel_overlap":"Some([255, 255, 0, 255])"`（readback_pixel 返回 Option）。
   - popup 段：press 后等待 frame_presented 增量（popup commit 渲染 <1s）再 readback。
3. 下一步：**先做语法检查**（上次检查命令因 bash 引号问题没跑成，用
   `pwsh -NoProfile -Command` + `[System.Management.Automation.Language.Parser]::ParseFile`
   或直接 `pwsh -NoProfile -File scripts/smoke-phase5.ps1 -Configuration Debug -Quick -LoopCount 3`）；
   修复剩余问题后跑 **全量 9 段 + LoopCount 10**（预算 ~7 min，总时长自报）。

### 4.2 回归 Gate（smoke 收尾后必须）

- `scripts/smoke-phase4.ps1 -Configuration Debug -Quick` —— 全绿（L1 hash
  `3300064823994729253`/`12439611807826952997` 不变、foot、close）。
- `scripts/smoke-phase5-close.ps1 -Configuration Debug -Quick` —— 全绿
  （关闭状态机六段矩阵——buffer 生命周期已切换到 smithay 管理，必须回归）。
- `scripts/bench-phase5.ps1 -Seconds 15 -Procs 2` —— 已写、未跑；4 窗口 L1
  （2× GPU_PROBE vk dual）分窗 P50/P95；多窗口共存人工清单进 device-validation。

### 4.3 Release 门

`pwsh scripts/build.ps1 -Configuration Release` → install Release →
`smoke-phase5.ps1 -Configuration Release`（静态项）+ `smoke-phase4.ps1 -Configuration Release`。

### 4.4 Step 10 文档同步（根 AGENTS.md §10 清单）

- `docs/progress/phases/phase-5.md`：标注完成状态 + 真机证据。
- `docs/progress/progress.md`：Phase 5 完成、G5、下一步 Phase 6。
- `docs/progress/roadmap.md`：G5 行 + 已验证事实表。
- 新 `docs/research/device-validation-phase5.md`（真机事实 + 复现步骤；
  素材 = 本文件 §5）+ `device-validation.md` 索引。
- `protocol/control-schema/v1.md`：4 个新/改 upcall + 事件表
  （parent_rejected/window_rejected/window_parent/window_title/
  window_visibility/window_cap_changed/popup_configured/popup_dismissed/
  window_visibility_pin/topology_dump）。
- `scripts/AGENTS.md`：smoke-phase5/bench-phase5 约定 + 本次真机教训
  （Flipped180、元素顺序、ack-before-commit、pin、RUN_CMD 单飞等）。
- 模块 AGENTS.md：wayland-core / host-renderer / window-model /
  spatial-window-host / compositor-host / 新 guest-window-probe/AGENTS.md。

## 5. 本会话真机关键事实（写 device-validation-phase5 的素材）

设备：PICO Swan B3110（PB331XPGL6150029G），Android 16 / PICO OS 6.1.0。

1. **显示方向**：设备呈现 GL framebuffer 不翻转。正确渲染 = FBO（内容 upright
   逻辑空间）+ 整窗 blit `Transform::Flipped180`（readback 首行 = buffer 底行；
   orient 门 hash 12731708847954479909、pixel_00 蓝）。验证方法：headset 目视
   orient 四象限（左上红/右上绿/左下蓝/右下白）+ foot 文字正常（文字在顶部、
   底部空区为深色）。旧 Phase 4 路径的方向实际上依赖同一组合，纯色 hash 无法
   区分，非对称 orient 门首次给了方向证据。
2. **多窗口/父级/级联**：multi 单进程双 toplevel 2 容器 ✓；set_parent 在
   new_toplevel 之后到达 → parent_changed upcall + registry 更新 ✓；关父级联
   双窗收敛（子 Guest 发起）无 escalation ✓；cap=1 → 1 接受 + 1 拒绝 ✓。
3. **popup**：约束 clamp 1920×1080（slide+flip）；创建→configure→渲染→外点
   dismiss→销毁 全链路 ✓；readback 带 popup 的 hash 与裸 orient 不同、
   dismiss 后恢复。smithay 事件序：xdg_popup.configure 先于 xdg_surface.configure。
4. **subsurface**：sync 子面只在父提交时应用（动画用 set_desync）；
   z-order pixel_overlap(物理200,200)=黄（sub1 在 sub2 上）✓；sub2 damage 动画
   frame_presented 持续（Visible 档 ~30fps 级）。
5. **可见性**：PICO 状态观察持续上报（isFocused/isOnstage/isSighted 抖动）；
   pin 机制实现确定性测试：pin 0 → 2s 内出帧 ≤2；unpin → 恢复。
6. **帧预算**：Hidden 持留回调+不渲染；Visible 32ms；Focused 16ms（未单独测
   60fps 档；bench-phase5 会给出实测）。
7. **L1**：flipped=true 声明 + Flipped180 blit 组合正确；L1 solid hash 与
   smoke-phase4 一致（回归通过）；L1 多窗口带宽数字待 bench-phase5。
8. **工具**：RUN_CMD 单飞（两进程需混 RUN_CMD+GPU_PROBE）；INPUT_INJECT press
   不带坐标；tracing 事件字段禁用 `level` 名；AAR R8 元数据缺失 → ContextExtKt
   反射调用；guest 探针 stdout 不可见 → 断言走事件。

## 6. 交接必读代码锚点（改动最密集处）

1. `native/crates/host-renderer/src/backend_impl.rs` — `render_tree`（FBO 遍 +
   Flipped180 blit + readback 三像素）+ `init`。
2. `native/crates/host-renderer/src/tree.rs` — `L1ImportRenderer` / `L1TextureCache`
   / `assemble_elements`（**不要 reverse**）/ `full_damage` / `toplevel_buffer_path`。
3. `native/crates/wayland-core/src/handlers.rs` — `commit`（on_commit_buffer_handler
   首行 + 路由 + hidden 快路径 + rendered_commits）/ `new_toplevel`（cap）/
   `new_popup`/`grab`/`reposition_request`/`destroyed`。
4. `native/crates/wayland-core/src/state.rs` — `handle_visibility`/
   `handle_pin_visibility`/`callback_pace`/`owning_window`/`render_current`/
   `render_tree`/`dismiss_popup_on_outside_press`/`cascade_close_children`。
5. `native/crates/guest-window-probe/src/main.rs` — 五模式 + core_extra 生成 +
   popup ack 序 + sub2 desync/bar 限制。
6. `SpatialStudio/spatial-window-host/.../LinuxContainerActivity.kt` — 反射订阅 +
   recomputeVisibility + onDestroy 顺序。
7. `SpatialStudio/app/src/debug/.../RuntimeProbeReceiver.kt` — pin/max/topology 广播。

## 7. 风险与注意

- **vendored smithay 的临时插桩已还原**：本会话在 `upstream/smithay/src/wayland/
  shell/xdg/mod.rs`（popup commit hook）加过调试日志，最后已还原。接手时
  `git diff upstream/smithay` 应无会话残留（本会话对 smithay 仅此一处触碰）。
- `native/Cargo.lock` 因新 crate（wayland-scanner/bitflags）有变化。
- 未提交的改动很多（含之前 Phase 的历史改动）——本会话改动的文件集中在
  §6 列表 + scripts/ 三文件 + 各模块 AGENTS.md（Step 10 才动）。
- 设备当前状态：cap 已恢复 8；可能有残留窗口/探针（会话末尾的测试窗口已关）。
  跑 smoke 前建议人工清理：SET_MAX_WINDOWS 8 + 关闭残留窗口。
- smoke-phase5 的 `-Quick`/`-LoopCount` 参数已实现；LoopCount 全量 100 留给
  Gate 单跑（scripts/AGENTS.md 预算约定）。
