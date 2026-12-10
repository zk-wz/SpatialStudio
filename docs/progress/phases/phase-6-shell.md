# Spatial Shell 既有阶段任务与实施追溯

> 更新：2026-11-15
> 阶段状态：进行中

本文件保留P6-100～P6-111既有任务ID及实际证据，不再作为后续所有桌面工作的总入口或持续增加Phase 6范围。其中的“当前实现”“五种布局”等表述只指对应日期的历史版本；该五预设基线已由三状态空间桌面替换，现行操作见[使用指南](../../guides/SPATIAL-SHELL.md)，当前代码职责见[实施映射](../../design/SPATIAL-SHELL-IMPLEMENTATION.md)，目标见[空间桌面产品与交互](../../design/SPATIAL-DESKTOP.md)与[Spatial Shell架构](../../design/SPATIAL-SHELL.md)。渲染性能仍由[原专项](phase-6-rendering.md)维护，不复制清单或改写既有Gate。

当时逻辑窗口由 ShellWorkspace/Controller 持有，SceneController 只承担实例与呈现，逻辑层不持有 ViewModel/Surface；窗口/组 ID 稳定，这套逻辑/呈现分离仍保留。前轮架构验证见[定向验证](../../research/device-validation-phase6.md#spatial-shell破坏性重构与定向验证)，主线整合、输入根因与动态采样见[本轮复验](../../research/device-validation-phase6.md#spatial-shell主线整合与输入租期根因复验)。

## TODO

P6-106～P6-111保留既有ID，状态按当前实现与剩余合同维护，不因源码或历史有限证据批量勾完，也不追加阶段。P6-110的旧五预设及ShellWorkspace/ShellLayout/ShellSnap/ShellWorkspaceOverlay和专属测试已删除，现行职责见[实施映射](../../design/SPATIAL-SHELL-IMPLEMENTATION.md)，仍需完整设备验收，不以删除旧源码单独关闭。

2026-11-07～08 的当前证据只作溯源补充，不改写历史条目：统一审计、649 项主机回归、Debug/模块边界与保留数据安装完成；正常入口/GPU、有限三模式转换与整理导航、共列/跨行、双窗任务解散、park/恢复、Stage 重建和媒体会话已有对应证据。真实失败及修复、最终 APK 摘要、CPU 短样本和明确未验项统一见[本轮真机记录](../../research/device-validation-phase6.md#spatial-shell三状态桌面集成与首轮调试)，逐项覆盖见[实施映射](../../design/SPATIAL-SHELL-IMPLEMENTATION.md)。物理手势/光学、完整入口矩阵、真实键盘、目录/文件 modal、完整帧成本及长期共存没有被主机检查替代，P6-106～P6-111 仍不因代码或文档收口批量勾选。

2026-11-08 用户可用性反馈后的主审定位同模式多选无操作、缺左侧空间架/冻结/缩小交接及控制面和成员抓取问题；普通窗口式工作台、显式建组/合并、真实GPU冻结与任务架、管理操控和确认抓握反馈已有[实施映射](../../design/SPATIAL-SHELL-IMPLEMENTATION.md)与[静态交付记录](../../research/device-validation-phase6.md#空间桌面可用性重构静态交付)。历史结果不由当前新Plan重新验收，原失败仍按实际证据保持待验证，不新开阶段或改写历史事实。

2026-11-10 21点，用户已给出完整二轮交互要求，本轮仅深入调研与正式设计修订，运行代码未改。新会话按[二轮可用性Plan](../SPATIAL-DESKTOP-USABILITY-PLAN.md)实施，既有P6任务仅保留职责/证据追溯，不追加退出范围。用户原操作与Windows ADB只读取证见[分册](../../research/device-validation-phase6.md#空间桌面二轮交互反馈与只读取证)；首次点击仍待定位，区域IME-enable语义错配的现场唯一因果未证明，其余新交互均待实施，不沿用历史注入证据宣称实体手势通过。

- [ ] `P6-100` 窗口操控边框与统一输入所有权
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-039
  - 验收：仅标题/细柄移动、四角缩放、空白四边无抓取、固定窗策略、正文点击、遮挡命中与捕获取消一致；Host/Linux 使用原输入桥，纯视觉不命中。
  - 进展：2026-11-21｜修订正文到同窗四角的鼠标交接，Debug 打包、规格源码、模块边界与仅安装完成，正下方的角标显现和拖动待用户手测。[窗口外壳 Plan](../FULL-SPACE-WINDOW-FRAME-PLAN.md#正文到缩放角的鼠标交接)
  - 证据：[拖动时附加窗口层序](../../research/device-validation-phase6.md#full移动主窗时附加窗口的组内层序)；[模态期间主窗拖缩](../../research/device-validation-phase6.md#full模态附件打开时主窗拖缩静态交付)；[边缘与标题通道](../../research/device-validation-phase6.md#full鼠标边缘与标题栏间隙静态交付)；[半透明窗口命中](../../research/device-validation-phase6.md#full整窗半透明后露出区域命中修订)；[透明边环退役](../../research/device-validation-phase6.md#full窗口透明四边拖动热区退役)；[本轮只读排查](../../research/device-validation-phase6.md#full自由缩放异常只读排查)；[外壳合同](../../design/SPATIAL-DESKTOP.md#chrome)；[用户失败与主审](../../research/device-validation-phase6.md#自由窗外壳与无界多窗可用性审计)；[既有静态交付](../../research/device-validation-phase6.md#自由外壳与无界可用性修复交付)；[边缘碰撞分析](../../research/full-stage-native-hit-plane.md#2026-11-15-边缘鼠标浮离平面)；[细柄闪烁修订](../../research/full-stage-control-input-coverage.md#2026-11-15-标题栏悬停收起与细柄闪烁)；[角标边缘互斥](../../research/full-stage-control-input-coverage.md#2026-11-15-角标接近与边缘高亮互斥)；[连续高亮](../../research/full-stage-control-input-coverage.md#2026-11-15-鼠标边框低延迟连续高亮)；[渐隐交接](../../research/full-stage-control-input-coverage.md#2026-11-15-边缘到角标的渐隐交接)；[单边与标题栏细化](../../research/full-stage-control-input-coverage.md#2026-11-15-单边发现与标题栏贴边细化)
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
- [ ] `P6-104` 真实工具附件分离
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-101
  - 验收：翻译会话可在 Full 一次性分离为普通独立窗，位置连续且不复制正文；源窗移动、收纳、最小化及关闭不影响独立窗，独立窗无额外顶部框或策略控件；模态附件保持约束。
  - 进展：2026-11-05｜旧版附件绑定 VM 独立（四策略已取消，此处保留当时证据）：FLEX 相对源实际呈现、DETACHED 独立、ANCHORED 仅 Stage 坐标锚定、FIXED 回附；真机列表翻译按钮打开640×509面板，共享 INPUT 快捷键 Down/Up 均消费，脱离按钮移交同一 VM identity/19字草稿，Follow 后源组 SPLIT 移动的相对 offset 在1e-7内，组收起/恢复同步，源新开非空可见会话时回附被拒绝且旧草稿保留，关闭源附着面板后回附按钮回到原 VM/draft、工具消失。真实空间位置与观感待用户验收。
  - 当前进展：按用户要求取消分离后四策略及顶部控件，独立窗不记录源窗归属；Debug静态/模块检查及仅安装通过，新行为待用户手测。
  - 证据：[实施映射](../../design/SPATIAL-SHELL-IMPLEMENTATION.md)；[定向验证](../../research/device-validation-phase6.md#spatial-shell破坏性重构与定向验证)
- [ ] `P6-105` 多模态与最终头显验收
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-100、P6-101、P6-102、P6-103、P6-104
  - 验收：最终 Debug 检查 Host/Linux 出图、四边四角、组与任务架、实际近远手/眼手及权限拒绝、遮挡、Stage 重建与 Shared 基线；记录实测与未覆盖项。
  - 进展：2026-11-06｜本轮光标尺寸/节奏与外壳调整通过380项窗口测试、Debug及模块边界并保留数据安装；设备Asleep、应用未启动，新版本运行未验。前轮GPU、重建及射线证据限定对应版本，实体眼手、拖动观感、复杂共存及长稳继续开放，Release/G0～G6不变。2026-11-09 工作台底部新增“注视光标”开关，与设置→功能→空间交互共享持久化值；初次首页纹理真实可见后允许内容输入，不再仅因`switching`丢弃首页点击。运行仍待用户手测。
  - 证据：[前轮定向验证](../../research/device-validation-phase6.md#spatial-shell主线整合与输入租期根因复验)；[当前静态交付](../../research/device-validation-phase6.md#spatial-shell光标节奏与外壳点阵静态交付)

- [ ] `P6-106` 桌面归属、元数据与迁移协调
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-101
  - 验收：三状态与唯一归属成立；类型化窗口扩展、独立布局记忆、统一运动/角色协作不形成双真源；取消、关闭、modal及重建不丢身份，异步尺寸失败真实可解释。
  - 进展：2026-11-09｜保留三状态和唯一归属；真实日志确认首个configure响应取整被误判自主resize、反向覆盖宿主目标，公共ResizeFeedback已区分首响应与后续自主变化。增加有限事务准备/失败诊断，真实Surface/serial/实例认证不放宽，原操作仍待用户复验。同日进一步允许2px合法取整；真实committed尺寸与目标差异更大时立即失败并进入repair，repair先采纳committed几何再重解，避免逻辑几何停在旧目标导致handle永久不可用。
  - 证据：[实施映射](../../design/SPATIAL-SHELL-IMPLEMENTATION.md)；[本轮只读原生日志与静态交付](../../research/device-validation-phase6.md#无界初始朝向抓拖与全窗展开修复)
- [ ] `P6-107` 整数列带与曲面视口求解
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-106
  - 验收：同列同宽、整数高度、产品与应用双重尺寸界限、最大行高、包络间距、后台索引复用与当前行完整映射正确；曲率与阅读朝向独立，行/列增长不绕球重叠。
  - 进展：2026-11-09｜当前行全部非用户最小化成员投影；开放有界深度曲面保留逻辑x/y间隔，精确包络碰撞前作保守范围扫描。后台冷几何复用保留，不沿用旧10,000近邻投影证明新合同的设备性能；真实光学与多窗仍待验证。
  - 证据：[实施映射](../../design/SPATIAL-SHELL-IMPLEMENTATION.md)；[曲面与导航](../../design/SPATIAL-DESKTOP.md#curved-viewport)；[本轮交付](../../research/device-validation-phase6.md#无界初始朝向抓拖与全窗展开修复)
- [ ] `P6-108` 工作区有限呈现集与内容驻留
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-107
  - 验收：当前工作区非用户最小化成员保持全部正文与正常输入，后台Visible/Warm/Parked按保护规则回收且不杀Guest或丢Host会话；相机裁剪不改驻留身份，真实设备证明资源生命周期。
  - 进展：2026-11-09｜按用户明确要求移除当前行32°/55°主动隐藏及无界带回卡，删除旧索引/卡片资源和调用；用户最小化、后台工作区与聚焦任务架保留。Debug及回归源码编译、保留数据不启动安装完成，运行与资源成本仍未验证。
  - 证据：[驻留架构](../../design/SPATIAL-SHELL.md#residency)；[本轮只读证据与静态交付](../../research/device-validation-phase6.md#无界初始朝向抓拖与全窗展开修复)
- [ ] `P6-109` 明确整理与无键鼠导航
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-108
  - 验收：全局与窗口入口作用域清楚；显式移入移出、重排让位与导航一致；头动/hover/程序焦点不滚画布，无界确认点击终态后居中且不丢正文操作；旧命中随角色交接退役。
  - 进展：2026-11-10｜用户再报首次点击和终端焦点后区域不可拖，本轮已按二轮Plan实施：区域纯位姿抓取不再被普通Linux文本输入enable阻止，抓手改由自身GPU认证；非拖动控制Up补齐原路捕获释放；确认点击分类后走既有Center，纯视口导航不再撤正文输入；已有成员真实让位、新成员灰候选；底栏菜单/整理/关闭与下方菜单、区域右侧导航拆分；直立投影与统一首次尺寸；管理四角连续草稿、松手吸附、一次联合提交；眼动高亮阻尼。首次点击唯一根因仍未证明。Debug构建与保留数据不启动安装通过，未运行测试或设备操作，实体手势/光学/手感待用户手测。
  - 证据：[二轮Plan](../SPATIAL-DESKTOP-USABILITY-PLAN.md)；[只读证据](../../research/device-validation-phase6.md#空间桌面二轮交互反馈与只读取证)
- [ ] `P6-110` 多窗口焦点区域与任务互换
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-109
  - 验收：活动任务可含多窗、侧架整组交换及三状态转换正确；自由窗不被擅自搬动，捕获/首帧/附件/尺寸记忆正确；完成后删除旧五预设实现、入口及过时契约。
  - 进展：2026-11-08｜同模式多选显式CreateTask/指定MergeTask、合法真实尺寸方案、全成员投影及任务架互换已实施，保留自由尺寸与唯一归属。Debug/静态检查及不启动安装完成；用户报告的两窗建组后一窗消失保持待验证，不以模型或安装当设备通过。2026-11-10｜聚焦转换复用本轮的 Host 可见性、稳定 chrome、单一工作台预览和 `beginDesktop` 非淡出尺寸准备；foot Linux 窗口切到聚焦完成 1566×951 真实提交，转换 IDLE 无 repair。实体手势、任务架光学和任务互换仍待手测。
  - 证据：[聚焦任务](../../design/SPATIAL-DESKTOP.md#focus-tasks)；[本轮记录](../../research/device-validation-phase6.md#工作台输入外壳几何与桌面尺寸准备修复)
- [ ] `P6-111` 新工作区联合设备验收
  - 状态：待办
  - 优先级：P1
  - 依赖：P6-110
  - 验收：最终Debug的真实头动、键鼠/无键鼠、自由窗与唯一管理区域共存、三状态互转、外壳命中退役、取消/重建及驻留预算通过，不用无限逻辑冒充无限资源。
  - 进展：2026-11-10｜完整DESK/ARCH联合验收未完成；用户二轮完整调整需求已整理为正式设计和新会话Plan，本轮未改运行代码或测试，不补记联合通过。
  - 证据：[产品验收](../../design/SPATIAL-DESKTOP.md#acceptance)；[架构合同](../../design/SPATIAL-SHELL.md#16-架构验收与实施边界)

## 退出条件

P6-100～P6-105的基础验收与证据齐全才关闭对应范围；条件性眼动不可用须记录真实能力边界及可用降级，不虚构通过。主机逻辑、安装、局部纹理与头显最终合成各自限定结论；近远手/眼手、四边四角、分组/附件空间位置及运动观感仍由用户集中验收，不再为计划删除的旧五预设新增产品验收要求。旧版本五布局证据保留在真机分册，不作为新工作区通过依据。Release与G0～G6不在本轮。

P6-106～P6-111 保留已有追溯，不扩大原 Phase 6 退出范围或新增阶段编号。正式产品/架构、三状态源码、正常入口、设置、Debug 与指南已切换，旧五预设及专属测试已删除；最新实现和有限设备证据以[实施映射](../../design/SPATIAL-SHELL-IMPLEMENTATION.md)及[本轮真机记录](../../research/device-validation-phase6.md#spatial-shell三状态桌面集成与首轮调试)为准。未覆盖的物理、入口、输入和帧性能合同保持开放，不以本轮审计、649 项主机回归或安装提升 DESK/ARCH、Release 或 G0～G6 验收。
