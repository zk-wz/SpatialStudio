# 空间桌面可用性修复与收纳呈现实施 Plan

> 状态：2026-11-08，上一轮已落地代码，但用户认为窗口管理器体验不符预期，暂停该部分设计与实施，等待用户完整调整方案；不要按下文继续扩展桌面。本轮仅修边缘两端渐隐、保持原发现态亮度并叠加抓握增强，以及仅允许真实pinch/改善近手确认触发。历史静态交付见[前轮记录](../research/device-validation-phase6.md#空间桌面可用性重构静态交付)，本轮见[修订记录](../research/device-validation-phase6.md#边缘渐隐亮度基准与pinch触发修订)；本文件本身不授权测试、清数据、Release或提交。

## 1. 目标、权威与边界

产品合同为[空间桌面§3](../design/SPATIAL-DESKTOP.md#entry-points)、[聚焦任务§7](../design/SPATIAL-DESKTOP.md#focus-tasks)、[外壳与抓握§9](../design/SPATIAL-DESKTOP.md#chrome)；架构合同为[组件§8](../design/SPATIAL-SHELL.md#components)、输入§10、[驻留与冻结图§13](../design/SPATIAL-SHELL.md#residency)、[统一运动§7](../design/SPATIAL-SHELL.md#motion)。用户事实与实际只读观察见[审计记录](../research/device-validation-phase6.md#空间桌面可用性反馈与重构审计)。实施前读正文，不以本 Plan 替代设计。

必须交付：可滚动选到末项的普通窗口式工作台；当前已经是 FOCUS 时多选仍能创建一个任务/加入当前任务；同任务全部活动成员共同展开；后台任务有左侧可滚动空间架、真实缩小/展开和适量分辨率的冻结图；管理成员仍能抓取移动、调整尺寸，整组有明确独立抓手；无界桌面的列带、导航、接收与尺寸控件可理解且可操作；注视/近手发现与确认抓握的亮度、光晕、邻域有明确区别，近手抓取不依赖注视。

保留单 Stage、单 PRoot、单 Smithay、真实正文与原输入桥；不换 SDK、不建 WindowContainer 源窗或第二管理器、不用 CPU 截图作为缩略图呈现路径、不顺手重写现有 L1 导入、不加全场 Bloom 后处理。管理面“同样容器”指 Full 内现有 ModelWindow/Host 呈现和外壳公共路径；不是退回 Shared、创建第二 Stage 或重复业务 WindowRecord。

## 2. 已知事实与不得假定的事项

- 规划时工作区为暂存0、未暂存72、未跟踪76，已有所有修改均为基线；执行只核对一次最新归属，不 reset/clean，不擅自提交/push。
- BOM6.1.9，中文官方语料覆盖 OS6.1，最近目标真机 OS6.3.0/Android16。当前 LSP 未配置；若新会话已有可用 LSP，先做语义引用再改导出接口，否则精确检索。
- 只读快照：FOCUS revision10，两窗分属两个单成员任务，一个有正文实例、另一个无当前呈现；不能把它说成同任务求解器已经证实漏窗。正常窗口页把选择动作发成 SwitchMode，同模式会直接 Unchanged，是已找到的入口缺口。
- 审计时空间任务卡仅支持 GHOST/EDGE，聚焦后台只有文字索引，收纳只有左移和淡出；本轮已新增独立 RACK、冻结图和缩放轨道，尚无运行证据。
- 审计现场 provider 为 STOPPED/NOT_IN_FULL_SPACE，无新鲜手部样本；该快照不代表本轮新安装后的状态，本轮不追加动态手势结论。
- Linux CLI doctor 报 PICO_HOME 缺项；项目 SDK/JDK 由 linux-common.sh 独立发现。不得自动 setup、换 SDK 或下载模拟器；CLI/MCP 的依赖缺项未解决前不用它们作版本或能力证据。
- 设备只准既有 `tmp/adb` → `tmp/spatial-shell-adb.py` → Windows 原生 runner 与被忽略的工具配置。禁止 Adb.connect、Linux adb、默认 device_debug CLI；已有机器路径/序列号不写入 Git。

## 3. 主代理先固定公共契约

以下以 `I=SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/immersive` 为简称。新类型和参数由执行时根据实际接口确定，不机械按本 Plan 建同名文件。

1. 控制窗只拥有页签、多选、列表位置、预览操作等 UI 状态；模式、任务归属、尺寸与运动仍由现有 Desktop/Controller/Coordinator 拥有。窗口页和桌面页共用一份多选状态，不把多选和单一输入焦点混为一个字段。
2. 全局切策略、创建一个任务、加入当前任务分别是明确命令。保留 SwitchMode 同模式不变的含义，不能把所有同模式调用偷偷改为建任务；修正正常 UI 的命令选择与作用域展示。
3. 常驻控制窗复用 ModelWindow、Host 栅格、Frame、toolbar、输入与 resize 生命周期，由角色决定不允许的关窗/最小化动作，保留恢复保证，不伪造业务注册记录。
4. 冻结请求至少绑定 WindowId、业务 generation、本次 presenter epoch、内容 revision/尺寸和本次收纳 epoch。成功返回只读 GPU 图像租约、实际像素与认证帧信息；替换/关闭/取消只释放自己的一代，不以 Provider accepted 或经过时间代表完成。
5. 任务架槽位有稳定 TaskId/成员身份、物理几何和共享参考；任务/窗口的业务关系不依赖卡片 Entity。可见卡、冻结缓存和原正文是三类资源，分别计数和退役。
6. 抓握状态由同一确认按压/捕获拥有者产生，Frame 只消费发现、确认、拖动和释放状态；不让视觉近手采样获得输入权，也不保留第二套捕获或帧时钟。

无界仍活动时，选择入口不得绕过既有两策略互斥与全局转换合同；先清楚预览全部管理成员的转换/按列任务分配，进入聚焦后再执行显式合并。当前 CreateTask 对 TILED 的拒绝不通过删除校验“修好”，也不把 SwitchMode 的全局结果伪称只作用于所选两窗。

先把最终接口/文件所有权写到一个会话契约，再派一个 Sonic 批量执行已经确定的 UI/绑定工作；主代理保留 native/GPU、算法、资源和输入仲裁的实施与审计权。

## 4. 第一条竖切：工作台与可选择的真实列表

涉及 `I/ModelWindowList.kt`、`ShellDesktopControls.kt`、`ShellRegionControls.kt`、`ImmersiveWorkspace.kt`、`ModelWindow.kt`、`ShellComponents.kt`、`ModelWindowToolbar.kt` 及已有中英文资源。

- 在现有宿主内把工作台接到普通控制窗外壳。尺寸变更仍走 Host 逻辑 geometry → contentGeometry/LocalDensity → 真实 commit，不以拉伸固定画布模拟正常窗口；管理页/环境页/应用中心与原恢复入口保留。
- 列表页使用一个明确有界的 Lazy 视口；把大量编辑动作放入滚动项目/展开区，固定部分只保留必要模式、选择摘要及应用/取消。不能在无限高度滚动容器中再嵌 weighted LazyColumn；最小合法窗口尺寸下仍能滚到最后一项。
- 多选跨列表滚动与页签保存；候选真正关闭才移出选择，不能因为被 park 或不在可见范围而移除。
- 自由态选择多窗与已在聚焦态选择多窗都显示“创建一个聚焦任务”的明确作用域。加入已有任务为不同动作；新建另一任务必须在预览里说明旧任务入架，不再用同模式 SwitchMode 吞掉用户操作。
- 预览显示全部所选成员及必要真实尺寸变化。任务容量以实际尺寸/附件/阅读范围调查，不直接扩大一个常量碰运气；两窗放不下则给合法可调整方案或明确拒绝，不暗中拆成两个任务。

先证实正常页面的列表/选择/预览/创建闭环，再叠任务架，不用 Debug 命令的成功代替正常 UI 可达。

## 5. 第二条竖切：冻结 GPU 帧与有界低清缓存

主代理负责 `I/ModelHostRaster.kt`、`ModelWindow.kt`、`ShellSceneController.kt`、`ShellResidency.kt`、`LinuxSurfaceSink.kt`、CompositorHost/CompositorNative/JNI 和 native host-renderer 相关边界；修改导出接口先查所有调用者与 fake。

### 5.1 Host

现有生产链为 GraphicsLayer → Main RenderNode/HardwareRenderer → SurfaceRenderTexture/VideoMaterial。复用已记录且真实提交的源，不新建隐藏 Activity/业务组合，不用 View.draw/PixelCopy/Bitmap 抓整窗。Main 内一次缩放录制到独立小 GPU 目标，目标成功就绪后冻结；共享 Compose 记录、提交与节点退役仍属 Main。

必须区分 frame-commit 与 GPU 完成/消费栅栏；不能因收到 callback 就清空仍被 renderer/Stage 使用的根节点。源窗口关闭或变更尺寸时，迟到请求只退自己的目标，不能发布旧图或释放新源。

### 5.2 Guest

已审计 `native/crates/host-renderer/src/backend_impl.rs` 的每窗 FBO 与最后 blit；`tree.rs`/`linear.rs` 的现有 L1 导入含 CPU mmap/upload，不能称为零拷贝。新缩略图从已合成 FBO 之后一次 GPU 降采样到独立小目标，不重新读取 dma-buf，不重做窗口树合成，不改 ui_scale 或 xdg configure，不借缩小目标裁切内容。

在现有 native 渲染线程序列处理，验证原窗口、尺寸和最后一次认证合成，保留现有上下翻转、圆角、alpha 与 fence 约定；复制完成、独立目标可被消费后才发布租约。验证缩小目标是真缩放而非裁切，不能只看 Surface 创建成功。native 控制消息、JNI 签名及所有 sink 实现一次迁移，不加默认为成功的接口实现。

### 5.3 缓存与失败

当前实现长边目标384px、保持比例，SDK输出队列限定2个buffer；低清LRU缓存预约上限32MiB，在途全尺寸冻结图、低清图和Host GPU源scratch合计预约上限96MiB。原32MiB合计预算不足以覆盖两窗全尺寸过渡及Host源，故分开冷缓存与短期在途预算；按256字节行对齐、RGBA及队列上限预约，不冒称vendor实际分配测量，Debug明确allocationMeasured=false。图像方向、冻结消费、实际buffer占用与光学清晰度待真机验证，不把预约值钉成永久测试常量。

一张可见源在收纳前产生一份本次冻结图，停放后不再订阅源 damage、视频帧或 Compose 动画；切回并再次收纳才换帧。关闭、离开 Full、取消和替换精确释放；图片不写磁盘/业务元数据/日志。没有真实源帧的冷成员明确标“预览未就绪”，不伪造截图或唤醒整批后台成员。需要冻结却分配/提交失败时保持旧任务可用并拒绝/解释本次交接，不吞错、不无限重试或改 CPU 路径。

## 6. 第三条竖切：左侧架与真正的收纳/展开

涉及 `I/ShellDesktopPresentation.kt`、`ShellDesktopCards.kt`、`ShellSceneController.kt`、`ShellFrameScheduler.kt`、`ShellMotion.kt` 和 `ShellResidency.kt`。无界 EDGE 与聚焦任务卡是不同语义，不给冷窗口补假的正文 pose。

1. 以当前有效工作参考建立左侧纵架；任务卡可见范围有界、可滚动且覆盖全部任务索引。每卡按组显示冻结成员、标题和数量；明确点击才选择任务，hover 不激活、不更新图像。
2. 为当前卡片定义真实槽位，收纳目标由窗口当前显示位姿通向该槽位，并有尺度变化；不是淡到0后在左边另画一个无关按钮。
3. 目标任务先经现有 ensurePresentation/prepareDesktopSize/真实当前帧准备，旧任务在失败时仍能操作。源帧/动画视觉租约准备后，统一 FrameScheduler 驱动组内成员缩小、平移、同位交接，再退役正文；不每窗起协程。
4. 动画开始时不把384px缩略图放大成全尺寸正文。复用生产者认证并冻结的源帧作为有界在途视觉，降到卡片占比后由小图接替；须证明临时源可冻结且不会继续跟着媒体/正文更新，不把实时 VideoMaterial 重绑当冻结。
5. 恢复沿对应卡槽展开，真实目标帧就绪后同位切换并开输入；缓存图不冒充正文就绪。管理正文 root scale 的现有米制合同保持，临时视觉尺度不写成内容 resize 或元数据新基准。
6. 中途反向选择、成员关闭、Stage退役、尺寸变更和减少动态效果走同一 epoch/租约终态。收纳不是用户最小化，不改用户窗口意图；受保护媒体/IME/捕获仍按既有业务合同处理。

## 7. 第四条竖切：成员操作与清楚的无界桌面

- 管理成员常态可找到真实把手，标题实际就绪前保留合法的发现/等待反馈，不靠一个始终无帧的 handle 阻断所有移动。界定 BODY、成员移动、成员尺寸、整体区域移动和任务架选择的角色/几何。
- FOCUS 的成员拖动从当前呈现接管，在区域约束内提供同位移动或合法目标预览，邻位让开；无解时有明确反馈，取消恢复源布局，松手只提交一次最终真实尺寸。不要只更新内部 dragPoint 而让用户看不到响应。
- TILED 的成员拖动明确显示插列/叠放目标；整理态共享宽高分隔可抓且可取消。整组底部抓手放在实际区域包络边缘，不把独立文字控制面上方一个不易发现的 pill 当完整体验。
- 复用现有 Double 行索引、曲面投影、完整包络和单一位姿写权；无界的目标仍是横向列带/上下工作区，不因笼统反馈改成另一套排列。把当前行/列/窗口和作用域显示清楚，导航带、区域抓手、分隔条和正文滚动彼此分开。
- 删除被替代的重复控制页、幽灵热点、无效别名和旁路驱动，不保留新旧两套长期运行；不按窗口标题/应用名称补特判。

## 8. 第五条竖切：真实近手抓握与加强光晕

先以 BOM6.1.9 的公开交互事件/实际SDK二进制核对远距、近距、确认按压和取消能携带哪些真实目标及设备位姿。HandTrackingProvider 官方只保证关节姿态；当前 ShellHandProximity 仅是发现视觉，不据此自造确认事件。

直接近手必须在视线未指向窗口时也能由真实确认pinch进入同一捕获。只在可见、可操作的局部边缘/角标附近提供物理容错，不将别的真实命中改派到较近窗口，不把无目标 far-pinch 当 near 抓取。若公开事件不能表达所需直接抓握，停止该路径的假实现，记录确切接口/固件缺口，不把靠近高亮说成已支持。

Frame 消费确认按压，而非只消费 beginDrag 后的状态。发现态绘制局部边线和固定格点；确认态立即增强亮度、halo 半径与激活列数/长度，视线移走仍保持；释放/取消过渡回当前发现态。抓握范围变大时格点间距/相位仍相同，不能缩放整张贴片导致格点移动。优先缓存少量状态画笔/形状，在状态/格点边界变化时更新，不逐帧重建 shader、Mesh、Surface 或逐点 Entity；不增加全场 Bloom/3D 灯光。

## 9. 单代理批量分工与集成

主代理先读实际实现，审计状态/算法/生命周期并固定契约，亲自实现 GPU/native、运动交接、输入捕获、布局核心与 Stage集成；不另开 reviewer/审计代理。只有剩余事实确实未知且成批时，给一个新 Scout 合并调查，不为每个小问题开代理；已完成的事实不重扫。

一个 Sonic 工作包可统一负责工作台/选择页/任务架卡片内容/中英文资源/已定角色绑定的成批迁移。任务书列全部允许文件、主代理保留文件、共享 DTO、每个可见状态与作用域、错误边界及实际验收例子；接口未锁前不派，UI/资源文件所有权独占。不把 GPU/并发/算法的未决设计伪装成机械工作交给 Sonic。

子代理跳过 build/lint/test/formatter/ADB；同一工作包利用同一代理上下文与缓存。主代理继续独立工作、接收自动结果，最终逐项亲审，一次集成检查，不为凑并行增加第二个 Scout/Sonic。

## 10. 验证、预算与交付

### 静态与构建

实现后更新现有消费者可见合同：同任务全成员、模式不变但选择操作仍生效、真实尺寸/无解、任务架可见邻域、缓存代际与关闭/取消、冻结后不随源刷新、格点相位与确认/取消捕获。永久测试不钉字号/毫秒/内存初值，不测字符串或转发次数。UI接线用实际程序 smoke，GPU/手势不由 mock 的“成功”证明。

```bash
source scripts/lib/linux-common.sh && configure_java_proxy && bash SpatialStudio/gradlew -p SpatialStudio :app:assembleDebug :spatial-window-host:testDebugUnitTest :app:testDebugUnitTest checkModuleBoundaries --console=plain
python3 scripts/check_todos.py
```

只检查改到的 UI 与真实 PicoTheme 父层、导出/JNI 调用闭合及文档路径/锚点。纯文档交付不触发构建或设备操作。缺少测试授权时仍按根规范完成 Debug 构建和保留数据 no-launch 安装，再交用户运行项；不要自动运行上述带测试任务。

### 载体与运行预算

选择目标真机作为 Full/GPU/收纳/抓握验证载体。既有 Windows PICO 模拟器记录了无 KGSL、Guest/Houdini握手失败、Stage默认面板不渲染和 screencap 只有背景；项目本地 Linux 模拟器只运行 Guest，没有 Android/PICO宿主。仅当版本或能力实际变化、且本轮确需普通UI辅助时再评估模拟器，不先下载/启动来碰碰运气。

新会话须重新取得明确测试授权，先读 scripts/AGENTS.md 的预算。授权后说明一次最终受影响检查，必要时最多一次有针对性的修复复验；正常入口依次开自有 H=Host对照、L=Linux对照、F=文件管理器，最多3业务窗、间隔至少5秒，不使用用户现有窗口。列表溢出通过正常控制窗缩到最小合法尺寸形成，不为了滚动用例批量开应用或伪造业务记录。验证目标如下：

- 正常页滚到最后一项、选择两窗、在已有FOCUS时创建/合并同一任务，真实结构与两份正文GPU输出都存在；不是只发Debug建任务命令。
- 两任务切换一次再切回，保存几个明确动画相位的真实输出/几何，证明缩小到真实槽位和再展开，不以alpha终态或一张静图代替连续动画。
- 小冻结图与实际源内容对应、保持比例/方向/透明度；出架后像素不因源继续运行而变化，实际像素尺寸、buffer数和缓存占用受限；不把元数据分辨率当实际图像证据。
- park后原正文/碰撞/外壳/组合租约确实释放，保留业务/会话；缓存有且仅一代有效源；关闭或离开Stage后的缓存与在途资源精确释放。
- 管理成员标题/尺寸入口、整体抓手、无界导航/分隔/正文滚动沿各自真实命中路径检查，取消不提交；已获权的物理近手/远手能力与几何fixture分别报告，不能用performClick或二维tap冒充XR。
- 始终保持相同正文质量；只检查受影响任务交换/抓握状态的短样本与真实资源，不重跑全应用、完整环境或长稳矩阵，不把30秒样本称为热稳或完整GPU Gate。

失去 Full Space/真实跟踪时停止该段，不造头眼样本、不改系统模式或反复唤醒。实体 pinch 不可自动构造时交接一次集中人眼检查，不中途反复让用户戴设备。

### 完成条件

全部用户项目都有实际实现与证据分类；无旧文字清单冒充空间任务架、无直接消失冒充缩小、无实时高清Surface冒充低清冻结、无虚假近手pinch或无效控制。可自动部分完成，光学/物理手势与性能缺证如实保留；没有完整实现时不标“修复完成”。只清自有窗/结果/探针，保留用户数据和既有修改，不提交、不push、不做Release。
