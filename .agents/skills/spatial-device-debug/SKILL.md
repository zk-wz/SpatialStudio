---
name: spatial-device-debug
description: 在 SpatialStudio Debug 真机上定位当前 Linux 空间窗口、抓取并分析实际 Android Surface 像素，以及收集相关 JSONL、session output 和 dumpsys 证据。用于截图分析、黑帧、花屏、缩放、裁边、窗口状态或生命周期等真机诊断；普通实现、Release 验收或创建 benchmark 时不要单独使用。
---

# Spatial Device Debug

当前开发阶段，涉及APK的构建、安装、实验、诊断和回归统一使用Debug；本地testing目录、开发CA及调试入口只用于Debug。除用户当轮明确要求Android Release专项外，不构建、安装、运行Release smoke或在交付中附带Release换装命令。目录releaseId、软件包发布和Guest优化构建不等于Android Release。

## 使用边界

- 只操作项目包 `com.zkwz.spatialstudio` 的 Debug 构建，命令从仓库根目录运行。
- 先列出当前进程真实持有的 Surface，再选择目标；不要从轮转日志重建“当前窗口”，不要猜 ID，也不要自动重试到另一个窗口。
- 截图只证明 Android `SurfaceView` 交给 PixelCopy 的像素，不证明 PICO Shared Space 中的最终合成、空间位置、清晰度或头显目视体验。
- 需要解释 PICO WindowContainer、Shared Space 或生命周期语义时同时使用 `$pico-spatial-sdk`。新增 benchmark 使用 `$spatial-benchmark-builder`。
- 不安装 Release、不关闭用户窗口、不清应用数据。安装或换装 Debug 仍遵守根 `AGENTS.md` 的真机规则。

## 标准流程

进入设备流程前先读[真机验证次数与窗口预算](../../../scripts/AGENTS.md#真机验证次数与窗口预算)，说明本次检查、开窗节奏和停止线。优先复用目标现有窗口；没有有效目标且本轮需要验证启动时，按预算从正常产品入口创建必要窗口。独立用例逐项判断，不短时间批量开窗；减少次数不免除主要调整后的动态复验。截图、日志收集本身不要求新建探针窗口；失败先分析已有证据，只补受影响采样，不连续重跑完整矩阵。

1. 运行预检并取得当前窗口快照：

   ```bash
   python3 .agents/skills/spatial-device-debug/scripts/device_debug.py preflight
   python3 .agents/skills/spatial-device-debug/scripts/device_debug.py windows
   ```

2. 如果只有一个有效目标，直接抓取；有多个目标时显式传入刚刚列出的 `windowId`：

   ```bash
   python3 .agents/skills/spatial-device-debug/scripts/device_debug.py capture
   python3 .agents/skills/spatial-device-debug/scripts/device_debug.py capture --window-id win-00000000-0000-0000-0000-000000000000
   ```

3. 用图像查看工具打开命令输出的绝对 PNG 路径，然后从内容、几何、缩放/裁边、透明或黑帧、刷新残影五类现象分析。不要只凭文件存在判断成功。

   只有验证目标窗口内控件交互、且 PICO 空间射线无法由 ADB 稳定命中时，才按刚取得的精确 `windowId` 注入一次 Debug 点击。坐标是截图对应的 Surface 像素，不含 PICO 透明外框；注入前必须先检查截图，禁止用它试探未知位置：

   ```bash
   python3 .agents/skills/spatial-device-debug/scripts/device_debug.py click --window-id win-00000000-0000-0000-0000-000000000000 --x 320 --y 180
   ```

4. 需要上下文时收集一次有界证据包：

   ```bash
   python3 .agents/skills/spatial-device-debug/scripts/device_debug.py collect
   ```

5. 汇报时分开写：画面直接可见事实、日志/状态证据、推断、仍需头显目视确认的内容。

确认目标应用故障后，在下一次修改、重试或本轮结束前按[问题模板](../../../docs/progress/todo-format.md#应用问题记录)更新进展；按[故障处理流程](../spatial-app-deployment/references/application-troubleshooting.md)依据真机能力与具体机制判断是否兼容，不从黑帧、标题或启动失败直接推导应用专属修复。已明确缺少宿主能力时记录受限并停止该范围的采样；实施修改后仍须动态复验，通过才标“已解决”。纯截图不扩大为应用安装或完整回归。

截图和精确点击的控制入口、并发保护、输出结构和故障分流见 [references/window-capture.md](references/window-capture.md)。只有执行或排查这些操作时才读取该文件。

## 输出与清理

- 所有本地证据写入仓库 `tmp/spatial-device-debug/`，该目录不提交。
- 脚本默认在成功拉回后删除 app cache 中本次 JSON/PNG；只有明确需要后续手工拉取时才使用 `--keep-device-copy`。
- skill、脚本和参考说明属于 `.agents/skills/spatial-device-debug/`，应随 Git 提交；实际截图、日志和设备私有数据不得提交。
