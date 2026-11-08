# Spatial Shell 既有阶段任务与实施追溯

> 更新：2026-11-08
> 阶段状态：进行中

本文件保留P6-100～P6-111既有任务ID及实际证据，不再作为后续所有桌面工作的总入口或持续增加Phase 6范围。其中的“当前实现”“五种布局”等表述只指对应日期的历史版本；该五预设基线已由三状态空间桌面替换，现行操作见[使用指南](../../guides/SPATIAL-SHELL.md)，当前代码职责见[实施映射](../../design/SPATIAL-SHELL-IMPLEMENTATION.md)，目标见[空间桌面产品与交互](../../design/SPATIAL-DESKTOP.md)与[Spatial Shell架构](../../design/SPATIAL-SHELL.md)。渲染性能仍由[原专项](phase-6-rendering.md)维护，不复制清单或改写既有Gate。

当时逻辑窗口由 ShellWorkspace/Controller 持有，SceneController 只承担实例与呈现，逻辑层不持有 ViewModel/Surface；窗口/组 ID 稳定，这套逻辑/呈现分离仍保留。前轮架构验证见[定向验证](../../research/device-validation-phase6.md#spatial-shell破坏性重构与定向验证)，主线整合、输入根因与动态采样见[本轮复验](../../research/device-validation-phase6.md#spatial-shell主线整合与输入租期根因复验)。

## TODO

P6-106～P6-111保留既有ID，状态按当前实现与剩余合同维护，不因源码或历史有限证据批量勾完，也不追加阶段。P6-110的旧五预设及ShellWorkspace/ShellLayout/ShellSnap/ShellWorkspaceOverlay和专属测试已删除，现行职责见[实施映射](../../design/SPATIAL-SHELL-IMPLEMENTATION.md)，仍需完整设备验收，不以删除旧源码单独关闭。

2026-11-07～08 的当前证据只作溯源补充，不改写历史条目：统一审计、649 项主机回归、Debug/模块边界与保留数据安装完成；正常入口/GPU、有限三模式转换与整理导航、共列/跨行、双窗任务解散、park/恢复、Stage 重建和媒体会话已有对应证据。真实失败及修复、最终 APK 摘要、CPU 短样本和明确未验项统一见[本轮真机记录](../../research/device-validation-phase6.md#spatial-shell三状态桌面集成与首轮调试)，逐项覆盖见[实施映射](../../design/SPATIAL-SHELL-IMPLEMENTATION.md)。物理手势/光学、完整入口矩阵、真实键盘、目录/文件 modal、完整帧成本及长期共存没有被主机检查替代，P6-106～P6-111 仍不因代码或文档收口批量勾选。

2026-11-08 用户可用性反馈后的主审定位同模式多选无操作、缺左侧空间架/冻结/缩小交接及控制面和成员抓取问题；现已按[引用正式设计的Plan](../SPATIAL-DESKTOP-USABILITY-PLAN.md)实施普通窗口式工作台、显式建组/合并、真实GPU冻结与任务架、管理操控和确认抓握反馈。本轮静态交付及未验项见[记录](../../research/device-validation-phase6.md#空间桌面可用性重构静态交付)，原失败保持待验证，不把源码完成改写为体验通过，不新开阶段或改写历史事实。

当前用户决定：窗口管理器暂停进一步设计/实施，待其完整调整方案；不按旧Plan继续展开桌面工作。本轮只处理独立的边缘渐隐、初始亮度及pinch-only/近手触发，旧运行事实保留，新版未验不补通过。

- [ ] `P6-100` 窗口操控边框与统一输入所有权
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-039
  - 验收：四边移动、四角缩放、固定窗策略、正文点击、遮挡命中与捕获取消一致；Host/Linux 使用原输入桥，纯视觉不命中。
  - 进展：2026-11-08｜用户复验发现态变暗/端部无渐隐，且单指Poke能误抓、近手难触发；已修实际显示范围渐隐、取消额外0.68压暗并叠加抓握增强。控制入口排除Poke/Unknown，近手真实pinch确认即沿原捕获接管，Final pass收尾，正文触碰不变。Debug/静态检查与保留数据不启动安装完成，实体手势/亮度仍待验证。
  - 证据：[外壳合同](../../design/SPATIAL-DESKTOP.md#chrome)；[最新修订](../../research/device-validation-phase6.md#边缘渐隐亮度基准与pinch触发修订)
- [ ] `P6-101` 逻辑窗口组与 Stage 呈现分离
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-100
  - 验收：分组、重组、脱组、解组、组标签整体抓取及成员独立移动保持 WindowId、内容会话和世界位姿；Stage 重绑无悬空捕获。
  - 进展：2026-11-05｜当时版本接入 host 级 ShellWorkspace/Controller 与 Stage 呈现分离、稳定窗口 ID 及 FREE/SPLIT/FOCUS/STACK/ARC 组；真机五布局收敛、activate 不改变主次、promote 才切换，detach/dissolve 保持锚点，ARC 组 Activity.recreate 后应用 PID、全部窗口 ID、组 ID/成员、FLEX 绑定与同一 VM 身份均保持。该证据只属于五预设版本，组与组标签已由三状态桌面替换；逻辑/呈现分离与稳定 WindowId 保留。
  - 证据：[实施映射](../../design/SPATIAL-SHELL-IMPLEMENTATION.md)；[定向验证](../../research/device-validation-phase6.md#spatial-shell破坏性重构与定向验证)
- [ ] `P6-102` 目标布局、磁吸预览与可中断动画
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-101
  - 验收：布局共享目标求解与可中断运动，普通激活不隐式改排版；吸附有稳定候选、迟滞及松手确认；动画中直接抓取无跳位，减少动效可用。新工作区切换后不再要求保留旧布局预设。
  - 进展：2026-11-05｜当时版本实现五种目标布局、280ms smoothstep 与四元数 slerp、从当前呈现姿态重定向及减弱动态即时生效；真机五布局目标与呈现收敛，activate 不改 Focus 主次/targets，Linux targets 保持2。这些布局、自动磁吸与固定 280ms 曲线不属现行入口；当前三状态使用显式预览/提交与统一临界阻尼轨道，有限运行与未验边界见实施映射。
  - 证据：[实施映射](../../design/SPATIAL-SHELL-IMPLEMENTATION.md)；[定向验证](../../research/device-validation-phase6.md#spatial-shell破坏性重构与定向验证)
- [ ] `P6-103` 任务架与整组收纳恢复
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-102
  - 验收：常驻面板可创建和管理组、收纳为任务卡片并恢复原布局；不可见内容不吃键盘，成员进程和身份不变。
  - 进展：2026-11-08｜已实现左侧有界任务架、独立GPU低清冻结、全尺寸过渡到实际槽位及反向展开，统一轨道可重定向；缓存与在途资源分别有界，失败不发布新拓扑。Debug/静态检查及不启动安装完成，冻结像素、连续运动、状态恢复及真实内存尚未在本轮运行验证。
  - 证据：[实施映射](../../design/SPATIAL-SHELL-IMPLEMENTATION.md)；[本轮静态交付](../../research/device-validation-phase6.md#空间桌面可用性重构静态交付)
- [ ] `P6-104` 真实工具附件分离与重新附着
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-101
  - 验收：翻译会话可在 Full 分离并回附存活源窗，位置连续且不复制正文或覆盖另一会话；模态附件保持约束，父窗关闭不误杀已分离工具。
  - 进展：2026-11-05｜附件绑定 VM 独立：FLEX 相对源实际呈现、DETACHED 独立、ANCHORED 仅 Stage 坐标锚定、FIXED 回附；真机列表翻译按钮打开640×509面板，共享 INPUT 快捷键 Down/Up 均消费，脱离按钮移交同一 VM identity/19字草稿，Follow 后源组 SPLIT 移动的相对 offset 在1e-7内，组收起/恢复同步，源新开非空可见会话时回附被拒绝且旧草稿保留，关闭源附着面板后回附按钮回到原 VM/draft、工具消失。真实空间位置与观感待用户验收。
  - 证据：[实施映射](../../design/SPATIAL-SHELL-IMPLEMENTATION.md)；[定向验证](../../research/device-validation-phase6.md#spatial-shell破坏性重构与定向验证)
- [ ] `P6-105` 多模态与最终头显验收
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-100、P6-101、P6-102、P6-103、P6-104
  - 验收：最终 Debug 检查 Host/Linux 出图、四边四角、组与任务架、实际近远手/眼手及权限拒绝、遮挡、Stage 重建与 Shared 基线；记录实测与未覆盖项。
  - 进展：2026-11-06｜本轮光标尺寸/节奏与外壳调整通过380项窗口测试、Debug及模块边界并保留数据安装；设备Asleep、应用未启动，新版本运行未验。前轮GPU、重建及射线证据限定对应版本，实体眼手、拖动观感、复杂共存及长稳继续开放，Release/G0～G6不变。
  - 证据：[前轮定向验证](../../research/device-validation-phase6.md#spatial-shell主线整合与输入租期根因复验)；[当前静态交付](../../research/device-validation-phase6.md#spatial-shell光标节奏与外壳点阵静态交付)

- [ ] `P6-106` 桌面归属、元数据与迁移协调
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-101
  - 验收：三状态与唯一归属成立；类型化窗口扩展、独立布局记忆、统一运动/角色协作不形成双真源；取消、关闭、modal及重建不丢身份，异步尺寸失败真实可解释。
  - 进展：2026-11-08｜三状态、类型化元数据与迁移协调已有源码及有限集成证据，完整合同尚未验收；用户认为当前窗口管理体验不符预期，暂停进一步实施，待完整调整方案。
  - 证据：[实施映射](../../design/SPATIAL-SHELL-IMPLEMENTATION.md)；[前轮集成范围](../../research/device-validation-phase6.md#spatial-shell三状态桌面集成与首轮调试)；[当前暂停](../progress.md#当前工作)
- [ ] `P6-107` 整数列带与曲面视口求解
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-106
  - 验收：同列同宽、整数高度、产品与应用双重尺寸界限、最大行高、包络间距和局部大索引映射正确；曲率与阅读朝向独立，行/列增长不绕球重叠。
  - 进展：2026-11-08｜整数列带、共同约束与曲面局部投影已写入代码，主机及有限设备证据不等于完整物理/光学验收；当前窗口管理器暂停，待用户完整调整方案，不继续按原布局假设扩展。
  - 证据：[实施映射](../../design/SPATIAL-SHELL-IMPLEMENTATION.md)；[曲面与导航](../../design/SPATIAL-DESKTOP.md#curved-viewport)；[当前暂停](../progress.md#当前工作)
- [ ] `P6-108` 工作区有限呈现集与内容驻留
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-107
  - 验收：视口边缘渐隐、不见即不命中，Visible/Warm/Parked有界且不杀Guest或丢Host会话；真实设备证明节流与资源生命周期。
  - 进展：2026-11-08｜park/同ID新呈现、Host会话及有限驻留已实现并有前轮有限证据；低清冻结/实际buffer成本与完整资源矩阵未验收，窗口管理器暂停，不能再写“尚未实施”或将源码当通过。
  - 证据：[驻留架构](../../design/SPATIAL-SHELL.md#residency)；[实施映射](../../design/SPATIAL-SHELL-IMPLEMENTATION.md)；[前轮集成范围](../../research/device-validation-phase6.md#spatial-shell三状态桌面集成与首轮调试)
- [ ] `P6-109` 明确整理与无键鼠导航
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-108
  - 验收：全局布局与窗口整理入口作用域清楚；显式移入移出、重排/让位和上下左右导航一致；普通点击/头动不滚画布，不抢正文输入；成员与区域外壳切换同步退出旧命中。
  - 进展：2026-11-08｜普通窗口式工作台、有界选择列表、区域导航带、成员/整体抓手与无界共享分隔已接入，预览/应用/取消沿统一控制器。静态构建及不启动安装完成；正常入口滚动到末项、物理操作和正文/导航分离待用户验证。
  - 证据：[双入口](../../design/SPATIAL-DESKTOP.md#entry-points)；[本轮静态交付](../../research/device-validation-phase6.md#空间桌面可用性重构静态交付)
- [ ] `P6-110` 多窗口焦点区域与任务互换
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-109
  - 验收：活动任务可含多窗、侧架整组交换及三状态转换正确；自由窗不被擅自搬动，捕获/首帧/附件/尺寸记忆正确；完成后删除旧五预设实现、入口及过时契约。
  - 进展：2026-11-08｜同模式多选显式CreateTask/指定MergeTask、合法真实尺寸方案、全成员投影及任务架互换已实施，保留自由尺寸与唯一归属。Debug/静态检查及不启动安装完成；用户报告的两窗建组后一窗消失保持待验证，不以模型或安装当设备通过。
  - 证据：[聚焦任务](../../design/SPATIAL-DESKTOP.md#focus-tasks)；[本轮静态交付](../../research/device-validation-phase6.md#空间桌面可用性重构静态交付)
- [ ] `P6-111` 新工作区联合设备验收
  - 状态：待办
  - 优先级：P1
  - 依赖：P6-110
  - 验收：最终Debug的真实头动、键鼠/无键鼠、自由窗与唯一管理区域共存、三状态互转、外壳命中退役、取消/重建及驻留预算通过，不用无限逻辑冒充无限资源。
  - 进展：2026-11-08｜完整DESK/ARCH联合验收未完成，前轮有限设备证据不能代替；用户暂停窗口管理器、待完整调整方案，本轮边缘/输入修订只静态交付，不补记联合通过。
  - 证据：[产品验收](../../design/SPATIAL-DESKTOP.md#acceptance)；[架构合同](../../design/SPATIAL-SHELL.md#16-架构验收与实施边界)

## 退出条件

P6-100～P6-105的基础验收与证据齐全才关闭对应范围；条件性眼动不可用须记录真实能力边界及可用降级，不虚构通过。主机逻辑、安装、局部纹理与头显最终合成各自限定结论；近远手/眼手、四边四角、分组/附件空间位置及运动观感仍由用户集中验收，不再为计划删除的旧五预设新增产品验收要求。旧版本五布局证据保留在真机分册，不作为新工作区通过依据。Release与G0～G6不在本轮。

P6-106～P6-111 保留已有追溯，不扩大原 Phase 6 退出范围或新增阶段编号。正式产品/架构、三状态源码、正常入口、设置、Debug 与指南已切换，旧五预设及专属测试已删除；最新实现和有限设备证据以[实施映射](../../design/SPATIAL-SHELL-IMPLEMENTATION.md)及[本轮真机记录](../../research/device-validation-phase6.md#spatial-shell三状态桌面集成与首轮调试)为准。未覆盖的物理、入口、输入和帧性能合同保持开放，不以本轮审计、649 项主机回归或安装提升 DESK/ARCH、Release 或 G0～G6 验收。
