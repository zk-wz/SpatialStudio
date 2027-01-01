# 窗口尺寸、操控与空间切换

[维护事项](README.md) · [清单格式](../progress/todo-format.md)

> 更新：2027-01-01
> 专题状态：进行中

先区分窗口自身的大小、归属和手势问题，还是模式切换时内容与空间环境的恢复问题。窗口命名、首窗尺寸上限与整体界面三档缩放使用公共约定，不按应用单独修补。应用级编组、任务架和附件关系见[桌面管理](desktop.md)，遮挡羽化、帧时间与历史对照见[渲染优化](rendering.md)。

## 窗口身份、尺寸与位置

- [ ] `P6-007` 内容窗口的统一正确性
  - 状态：进行中
  - 优先级：P0
  - 依赖：P6-002
  - 验收：自然尺寸/固定对话框/resize/输入逆变换/中央透明 frame 与小圆角覆盖全部消费者和 Surface 重建；真实窗口首个空提交后显示无文字旋转占位，真实首帧后同窗切换，覆盖失败关闭、父子关系与重建。
  - 进展：2026-10-30｜共享Activated及既有66项证据保留；新增共享Gecko上下文使原插件/设置首映前归父，独立主窗隔离用例通过；旋转占位/圆角及Thunar证据保留，原实体缩放、操作卡顿、最小平面裁剪及头显/Release开放。
  - 证据：[圆角抗锯齿](../evidence/home/windows.md#linux内容圆角抗锯齿)、[旋转占位验证](../evidence/home/windows-3.md#linux窗口旋转占位与首帧切换)、[Thunar尺寸观察](../evidence/office/images.md#thunar窗口宽高反复变化)、[共享激活与辅助窗](../evidence/office/readers-2.md#zotero辅助窗口归属复查)

- [ ] `P6-012` 空间窗口应用名称识别
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-007
  - 验收：应用中心、自装 desktop、终端派生及无 desktop 窗口使用通用身份解析；不同 Task 名称独立，晚到 app_id/连续标题更新、resize/重建/恢复/关闭通过；PICO导航栏头显显示及Release交接闭合。
  - 进展：2026-10-05｜统一命名与Task label绑定已实现；253项JVM、2项Rust、18项真机专项与最终APK完整56项通过，无清数据。最终导航栏目视、最小化、媒体命名与Release开放。
  - 证据：[应用与窗口真机验证](../evidence/README.md)

- [ ] `P6-013` 整体界面缩放与首窗尺寸上限
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-002、P6-007
  - 验收：大150%/中125%/小100%整体缩放文字、图标、按钮及侧栏，旧值兼容与偏好保留；统一Wayland逻辑/物理坐标、高清buffer、popup/parent/IME与输入逆变换一致；普通应用首窗外沿上限小880×600dp、中1100×750dp、大1320×900dp，使用实际Spatial density、先等比放大外沿再扣除固定透明frame，管理主窗口默认880×600dp、可调范围780×480～1920×1080dp，普通Linux应用之后可手动放大，保留client min/max及固定窗口；保存确认后立即重启，取消保留窗口、确认关闭全部Linux/媒体窗口并重开主界面，设置写入/维护忙/重复请求边界可靠；主机、Debug实际像素与头显验证闭合。
  - 进展：2026-10-07｜首窗外沿上限小880×600dp、中1100×750dp、大1320×900dp已装Debug；447项JVM、63项window-model及模块边界通过，foot三档实际尺寸和3000×2000手动resize/重建/显示/像素通过，偏好恢复中档。通用输出初始化、首绑密度/Qt GPU及popup专项证据保留；完整矩阵51/54，EGL中心像素与关闭收敛三项失败。换签后rootfs/overlay、GPU与GIMP恢复；当前1.0.6安装包补查GIMP中档正式启动及150%独立进程，外沿宽1099.5/1320dp，欢迎页像素通过；管理员确认当前比例正常；头显三档/远近、fence超时/闪屏及Release仍开放。
  - 证据：[应用与窗口真机验证](../evidence/README.md)

- [ ] `P6-018` 系统关闭后恢复窗口的空间位置
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-003
  - 验收：核实Shared Space当前UID支持的位姿读取与恢复接口；在支持范围内恢复关闭前空间位置、尺寸及原文档，保存确认继续有效，旧回调不覆盖新端点；不能恢复时明确宿主边界，不伪造完成。
  - 进展：2026-10-09｜确认恢复仅保存身份、尺寸和父关系；冻结SDK及目标设备没有普通UID可用的绝对位姿读写接口，标受限并停止本范围兼容，不伪造位置协议。
  - 证据：[空间恢复诊断](../evidence/home/windows.md#系统关闭后恢复窗口的空间位置)

## 按钮、误触、最小化与置顶

- [ ] `P6-031` 窗口防误触与侧边按钮分组
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-028
  - 验收：单透明Adaptive附属窗口，收起真实24×40dp且箭头原生注视高亮、可点击；鼠标移入自动展开，眼手捏合一次真实展开为64dp宽及功能按钮自然高度，无额外收起按钮或占位。点击展开不由悬停Exit收回，改为从展开点击起最长5秒自动收起；功能按钮触发后截止缩短到不晚于该次点击后1秒，连续点击不得延后或突破5秒上限。鼠标悬停路径移出收回且无计时；移位/退役清理计时，旧任务不影响新一轮展开。左边和纵向中心固定，扩/缩两侧透明硬件帧提交、箭头独立显隐、布局/动画到位才挂载按键和独立圆环、早按晚放拒绝及鼠标新移动重开保持。功能/IME状态准确，无大画布裁切或被动目光监听；实际计时、真实尺寸及实体眼手/头显体验分别取证。
  - 进展：2026-11-02｜按用户要求移除额外收起入口及高度，点击展开改为5秒上限/功能点击后1秒截止，重复操作不延长。窗口201项JVM、Debug构建及样式通过并保留数据安装；最终设备计时与缩窗待验证，实体眼手及圆环待用户确认。
  - 证据：[点击展开与手眼入口](../evidence/home/side.md#侧栏箭头点击展开与手眼入口)；[独立剪裁实验](../evidence/home/side.md#侧栏原生剪裁独立实验)；[单窗口基础重写](../evidence/home/side-2.md#侧栏单窗口基础重写)；[鼠标拖动与应用记忆](../evidence/home/side-2.md#鼠标拖动与统一窗口工具)；[箭头与帧提交](../evidence/home/side-2.md#侧栏箭头与缩窗帧提交)

- [ ] `P6-035` 原生最小化转接系统窗口
  - 状态：进行中
  - 优先级：P0
  - 依赖：P6-007
  - 验收：应用原生最小化只收起对应PICO窗口，保留Guest、文档和尺寸；系统及管理页恢复后实际画面与输入正常，其它独立窗口不受影响，乱序/失效请求不能操作新端点。
  - 进展：2026-10-31｜共享请求已接到系统任务后台，最终Debug的GTK及普通Tabby隐藏/同身份恢复/输入实图通过；ANGLE后端错误已修复，头显与其它窗口矩阵开放。
  - 证据：[最小化与首帧诊断](../evidence/home/activation.md#原生最小化转接系统窗口)

- [ ] `P6-051` Full底部标题操作条与窗口置顶
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-039
  - 验收：默认细柄按系统模式互斥：鼠标仅响应鼠标、眼手获权后注视无需点击展开，两种输入共用较慢展开动画，细柄/过渡/展开标题均能连续抓取，首页切页不误展开；置顶及附件隔离羽化，通常稳定位于普通窗之上；仅普通窗明显更近时按双阈值滞回跨层，多个置顶仍按最近聚焦且双向交换平滑，命中一致，取消后恢复普通效果。
  - 进展：2026-11-15｜按用户要求标题栏共同中心下移约14.4mm，与距正文50mm的网格外缘线对齐，细柄/展开条、热区、附件及占用共用基准。保留标题优先与实际命中退出/重复包修订，Debug/规格源码编译和模块检查通过；对齐、静止悬停不循环及真正离开收起仍待用户手测，未据本次样式调整补记原故障通过。
  - 证据：[收起细柄对齐](../research/input/controls/details.md#2026-11-15-收起细柄与网格外缘对齐)；[静止悬停循环](../research/input/controls/details.md#2026-11-15-静止标题悬停展开收起循环)；[标题覆盖区优先](../research/input/controls/details.md#2026-11-15-展开标题覆盖区优先于网格)；[离开后悬停残留](../research/input/controls/details.md#2026-11-15-标题栏离开后悬停残留)；[覆盖网格与捕获端点](../research/input/controls/hover.md#2026-11-15-标题栏覆盖网格与捕获端点锁定)；[底栏悬停与细柄修订](../research/input/controls/hover.md#2026-11-15-标题栏悬停收起与细柄闪烁)；[角标进入归属](../research/input/controls/routing.md#拖动条优先与重叠角标的进入归属)；[角标交付](../evidence/pointer/resize.md#full-stage重叠角标与拖动条优先静态修订)；[统一层序与距离例外](../research/workspace/full-stage-window-stacking.md)；[组件设计](../research/workspace/immersive-workspace.md#底部标题条与置顶)；[层序交付](../evidence/scene/visibility.md#full-stage置顶统一层序与近距离例外静态修订)；[底条交付](../evidence/pointer/resize.md#full-stage底条统一动画与连续抓取静态修订)

## Shared 与 Full 的内容迁移、沉浸环境

- [x] `P6-037` 自有模型窗口的共享空间与无系统控件调研
  - 状态：已完成
  - 优先级：P1
  - 依赖：—
  - 验收：核对当前SDK下模型呈现、普通应用共存及永久无系统按钮能否同时满足，完成最小Debug证据并明确限制和清理；不替换生产架构。
  - 进展：2026-11-01｜Stage点击/拖动确认但不共存；Volumetric实测共享模式和GPU呈现，但单体积或大体积仍有系统按钮，用户不接受。未找到满足全部条件的公开入口，调研停止，两个探针均已清理；生产架构保持。
  - 证据：[模型窗口可行性](../research/workspace/model-window-feasibility.md)；[最小真机证据](../evidence/environment/prototype-2.md#自有模型窗口最小探针)

- [ ] `P6-038` 默认共享与可选Full Space的真实窗口迁移调研
  - 状态：延期
  - 优先级：P1
  - 依赖：P6-037
  - 验收：保持默认Shared窗口，评估可选Stage模型模式；最小Debug验证Full Stage直接承载真实Linux内容且无源PICO窗口、模型单击/拖动与尺寸一致性、附属UI迁移边界及模式恢复，不实现正式设置或宣称完整迁移。
  - 进展：2026-11-01｜Demo与总结完成，用户明确停止实验，普通Debug已保留数据回装及精确清理。纯Stage直接Linux且零源PICO窗口/SurfaceView；两步位置逆变换修复光标偏移并获用户确认；Mousepad/About依附父窗、启动面板及4个独立模型已有证据，6项JVM与构建/依赖检查通过。正式模式切换/恢复、IME、业务Augment及完整稳定性未证明；保留未闭合验收，用户现已安排正式组件迁移，后续以P6-039的销毁式切换及用户手测为准，不恢复旧无损切换实验。
  - 证据：[全沉浸总结与迁移计划](../research/workspace/model-window-feasibility.md)；[Demo最终结论](../evidence/environment/prototype.md#全沉浸模型demo结束与最终结论)；[两步坐标修复](../evidence/environment/prototype.md#纯full-stage直接linux输出与画板定位)

- [ ] `P6-039` Shared与沉浸工作区切换及可复用模型组件
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-037
  - 验收：切换空间保留应用窗口，退出沉浸时只载入选中窗口，随后可在共享空间通过「窗口」逐个带回仍留在沉浸后台的窗口及其附属对话框。模型直接显示应用，导航/拖缩正确，原生鼠标落点、命中平面与点击所属主体一致，柄旁最小化/关闭及常驻恢复列表可用；遮挡按整组面积透明/低优先级前方遮挡者局部羽化处理，主体持久排序，正文与全部附件共享遮罩，窗口及Augment复用关系注册并排除父子同组；保留Shared默认及单会话，行为由用户手测。 独立环境Demo先确认虚拟环境、系统渐进沉浸及退出恢复可行性。
  - 进展：2027-01-01｜[从窗口管理载入沉浸后台窗口](../plans/desktop/management/handoff.md#从共享窗口管理载入沉浸后台窗口)已完成 Debug 构建、模块检查及保留数据安装，空选退出后列表和按窗显示待用户手测。2026-11-05 用户将最远距离调整为15m，统一修改拖动/手势/惯性/恢复及尺寸补偿共用上限，保留默认1.75m、最小.45m及切向惯性；本轮静态交付与手测边界见[15米修订](../evidence/pointer/resize.md#full-stage最远距离调整为15米静态修订)。此前两轮授权单窗动态确认：旧版保留9个End均启动、6个随后因硬边界全速清零，且存在释放后重组/布局长帧。现触界只去越界法向速度、保留切向衰减并隔离指针状态读取，用户拖动条样式保持；28项定向JVM及Debug/模块检查、保留数据安装通过，用户连续十几次复验均有效后停止。后版保留8个End，7个释放帧约6.7～7.1ms，另1个70ms；未实际触界及环形覆盖早段保持限制，多窗/长稳及Shared全链路仍待验。应用级窗口/组逻辑与Stage呈现分离的重构沿[P6-100～P6-105](desktop.md)管理，本项继续负责空间切换与内容组件。
  - 证据：[鼠标动态修复](../evidence/pointer/mouse.md#full-stage鼠标边界惯性与松手长帧动态修复)；[渲染优化专项TODO](rendering.md)；[鼠标底柄依据](../research/input/full-stage-mouse-native-motion.md)；[持续透明与路径恢复](../evidence/scene/comparison.md#full-stage持续透明与呈现路径恢复)；[面板透明静态修订](../evidence/desktop/workspaces-2.md#full-stage首页与控制面板透明静态修订)；[动画帧管线与路线评估](../research/graphics/frames/README.md)；[默认位置与尺寸](../research/workspace/full-stage-initial-placement.md)；[原生距离尺寸曲线](../research/workspace/full-stage-orbit-projection.md#距离尺寸补偿与固件证据边界)；[系统底柄轨迹与惯性](../research/input/full-stage-native-motion.md)；[组件与手测清单](../research/workspace/immersive-workspace.md)；[拖动与缩放修订](../evidence/pointer/resize-2.md#full-stage拖动随动与缩放透明修订)；[遮挡固件静态依据](../research/graphics/full-stage-native-occlusion.md)；[球面与投影修订](../research/workspace/full-stage-orbit-projection.md)；[整组优先级与手势增益](../research/workspace/full-stage-family-priority.md)；[轮廓、急停及Host适配](../research/graphics/full-stage-contour-feather.md)；[8米、随帧及Host材质](../research/graphics/full-stage-eight-frame-host.md)；[优先输入与Host图层](../research/input/full-stage-priority-input-host.md)；[原生命中平面](../research/input/full-stage-native-hit-plane.md)；[羽化过渡与角标显示](../research/graphics/full-stage-feather-transitions.md)；[原生导航对照](../research/workspace/full-stage-native-tabbar.md)；[离屏配色与动画提交](../research/graphics/full-stage-raster-colors-animation.md)；[控件与被动输入覆盖](../research/input/controls/README.md)；[虚拟环境与沉浸度Demo](../research/environment/full-stage-environment-demo.md)；[固件系统环境提取与Stage验证](../research/environment/system-scenes/README.md)；[切换清理线程崩溃](../evidence/scene/comparison.md#full-stage切换清理线程导致闪退静态修订)；[持续使用原生崩溃](../evidence/scene/comparison.md#full-stage持续使用后原生绘制崩溃静态修订)；[系统玻璃调查](../research/graphics/full-stage-system-glass.md)；[轻透材质交付](../evidence/scene/visibility.md#full面板轻透材质静态交付)；[统一样式增强交付](../evidence/scene/visibility.md#full统一面板样式增强静态交付)；[重复拖动惯性](../evidence/pointer/mouse.md#full-stage鼠标重复拖动惯性静态修订)；[原生释放边界](../evidence/pointer/mouse.md#full-stage鼠标原生释放边界静态修订)

- [ ] `P6-040` Full常驻面板的官方沉浸场景选择与缓存恢复
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-039
  - 验收：保持纯Stage自建工作区，窗口及拖动/缩放控制不挂WindowContainer或依赖系统底柄。返回透视时目标系统当前沉浸度重置100%；当时核对的 SDK 6.1.9 无公开运行时比例写入入口，I09受限且未实现，不能把打开时default=100当成切换时重置。动态锁定尝试已停止。系统0%仍影响全部Stage实体，不将应用过渡当作窗口豁免。APK只固定[当前场景目录](../../versions/spatial-environments.json)及大小，摘要保留为来源记录，不作资源准入，资源用统一缓存；常驻面板首项透视可取消/清除保存，环境独立渐隐到真实透视、完整加载挂载后渐显，成功选择跨退出恢复。选景/清除不关闭或重开Stage、不显示管理窗口，窗口和输入保留；环境及Portal位于所有窗口、附属面板和控件之后，窗口间既有层序/羽化保持。取消或加载失败恢复旧景，部分显示候选先渐隐后释放，保存失败明确未记忆；不增加Guest或窗口容器，实验透视/IBL及最终画面由用户验收，缓存管理见P8-011。
  - 进展：2026-11-15｜从指定6.3.0固件提取九景，七景完整Bundle摘要未变且保留旧链接；海滩剧院新增、夏塔古道更新为261113-1，源场景名及模型/环境光数同步。Debug构建、模块边界、九景APK目录静态检查及保留数据--no-launch安装通过；未启动或执行动态测试，新两景加载/画面/恢复待用户手测。用户停止动态锁定的决定保持；I09受限且自动重置未实现，650ms渐变、I07/I06/I05及原黑屏/高度、Portal层序仍待验。
  - 证据：[系统环境来源与接入边界](../research/environment/system-scenes/README.md)；[用户操作与供给](../guides/desktop/SPATIAL-ENVIRONMENTS.md)；[全黑与首帧修订](../evidence/environment/scenes-2.md#full-stage全黑与面板首帧修订)；[未选场景默认透视](../evidence/environment/scenes.md#full未选择场景时默认透视修订)；[Mixed入口静态修订](../evidence/environment/scenes.md#full未选场景恢复mixed入口静态修订)；[环境与窗口分离Demo](../research/workspace/full-space-container-immersion-demo.md)；[环境观察点高度](../research/environment/full-stage-environment-placement.md)；[环境与窗口层序](../research/environment/full-stage-environment-layering.md)；[加载与画面保留](../research/environment/full-stage-environment-loading.md)；[常驻Stage与渐变](../research/environment/full-stage-environment-mode.md)
