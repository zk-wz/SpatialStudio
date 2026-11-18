# Phase 6 Full Stage渲染优化专项 TODO

2026-11-18 Full 进场后双面板移动卡顿已由用户复现。主线程长帧由 ART 分配等待及 GC 主导，优先核查个人录制档案的加载责任。已有羽化和碰撞专项验收继续沿各自证据，见[本次测量](../../research/device-validation-phase6.md#full-进场后手势档案加载与-gc-卡顿)。

> 更新：2026-11-15
> 阶段状态：进行中

用户后续提到“优化full stage的渲染策略”“Full Stage渲染优化”时，从本文继续；所属主任务为[P6-039](phase-6.md)，技术分析见[渲染链路](../../research/full-stage-frame-pipeline.md)及[羽化全链路审查](../../research/full-stage-feather-pipeline-review.md)。本清单是Phase 6专项任务的唯一位置，不在其它文档复制勾选状态。

## 当前验收基线

2026-11-15，用户报告沉浸模式原生主窗口/控制窗口响应明显慢于Linux窗口，授权按Host刷新与提交方向优化，必要时采集日志且交互由用户执行。本轮移除FRAME_DROPPED额外重绘反馈，仅在无mask/旧mask/边缘渐隐时复用同目标、同GraphicsLayer及密度/方向的最终RenderNode；羽化路径继续完整重录与绑定。增加仅Trace开启时有效的输入/源录制/队列/根复用/同步标志/提交回调标记。Debug打包、模块边界、回归源码编译、244项TODO及定向样式检查通过，已保留数据仅安装；用户随后手动确认相比之前流畅很多，记录为主观改善；只读进程View统计10918帧、Janky为0、P95为5ms档位，暂无本版Trace或同场景旧版量化对照，不改变滚轮缓动或Shared/Linux路径，不自动操作窗口。

此前待验问题：用户报告全部Full窗口的底部细柄在鼠标接近时不再展开，本会话aa7707f标题备用/分帧绑定有未提交等待的回归路径。现撤回标题池化、恢复每窗直接绑定与固定owner，保留共享网格和单窗状态隔离；Debug及静态检查通过、保留数据仅安装，展开和原轻顿均保持待验证，不追加Agent实测，见[回归修订](../../research/device-validation-phase6.md#full底部拖动栏悬停展开回归静态修订)。

首用准备仍待验：此前少数新应用窗口首次羽化轻顿，随后顺滑；已沿P6-045/048/049静态加入Scene有界备用叶、共享遮罩分步准备及Host原目标中性合成，Linux避免多余Surface切换。首次GPU执行、Host离屏层或Linux导入各自占比仍未测，不据旧稳态结果认定本次开窗通过，见[初始化分析](../../research/full-stage-feather-pipeline-review.md#新窗口首次羽化的初始化成本)。

2026-11-05，用户确认最新羽化卡顿修复版“不再卡顿”。P6-045/P6-049的本次交叠/周期性长停顿已获验收；剩余缓存优化、SDK帧尾等待、后台遮罩新鲜度和长稳不据此完成。详细原因和30秒量测见[动态定位](../../research/full-stage-feather-pipeline-review.md#2026-11-05运行定位与修复)。

用户确认两类原动画窗口均非常流畅，要求放大并提高卡片密度；原可见路径恢复版也获反馈明显改善、流畅度接近原生；该Debug成品SHA-256为5cb4653078a923e1b14a84fd69bf3ed68ad3bf1a3f5129a2887e3a81c32e18b4。这是用户主观反馈，不是帧率/GPU耗时测量。新增嵌套Compose绘制宿主与帧末提交器曾导致全透明，已撤回；没有证据证明PICO根标记是唯一原因，不再基于此断言重构。

原生Shared使用系统空间绘制及合成；当前Full复用业务Compose，在原业务drawWithContent内记录GraphicsLayer，再经应用HardwareRenderer、SurfaceRenderTexture与Stage VideoMaterial呈现。GraphicsLayer记录指令，常规显示没有CPU截图读回；不把原生内部缓冲/pass数当作已知，不虚构固定拷贝次数或收益百分比。窗口优先级、整组羽化、真实命中平面及Shared默认保持。

## 两类对照窗口

Host与Linux两个对照窗口仅通过Debug常驻控制面板手动打开，启动应用或进入Full均不自动开窗。Host使用首页同类ModelHostedSurface，不引入新绘制宿主；Linux为真实Wayland EGL/GLES客户端，沿既有GPU环境和单PRoot/Smithay启动。两版默认外框接近首页880×600dp，Host复用首页规格并按实际空间密度生成像素尺寸，Linux初始请求1760×1200并接受公共窗口尺寸约束；共用880×600逻辑场景、四列48张卡片、分类及可滚动视口。保留同周期轨道/扫描和Pulse/Pause/Speed，卡片提供持续预览、悬停高亮/图标变化、按压和选中反馈。内容相似不表示字体/工具包及绝对GPU负载相同，不能据主观对照推导定量benchmark。

不在应用中心、搜索或应用分类注册这两个Demo；Debug控制面板入口不进入Release，安装不启动应用或窗口。根环境未就绪时报告真实失败，不自动初始化/升级rootfs。关闭或重新进入均不自动重开；离开Full沿原窗口切换机制清理，不启动第二个Guest会话。持续动画应能暂停，切后台/关闭停止生产。

## 实施顺序与约束

本轮新窗问题已获当前会话动态测试授权，按一次定位和针对修订复验推进；不批量开窗或运行完整矩阵。此前30秒Trace确认P6-045部分命中网格同步上传占Main等待，池化后再定位P6-049标题条显隐触发整组Attachment布局；两项已修复并完成有限回放。最终2154个Main帧平均6.420ms、最长24.237ms、7帧超13.89ms，无运行期Mesh上传或整工作区重组；主体522次射线检查零差错。原周期性70～90ms帧未在本轮再现，用户随后确认“不再卡顿”；多附件、长稳及后台遮罩迟滞仍待验，见[运行证据](../../research/device-validation-phase6.md#full-stage羽化动态定位与命中池修复)。

Surface/材质/网格尺寸不变复用、最新待帧合并、按family共享轮廓及未变轮廓复用已存在，不重复列为新增收益。单队列不等于已证瓶颈，syncAndDraw不等于等待最终显示。缓存有界并尊重GPU纹理/节点所有权；禁止直接删除fence等待或在真实内容前伪造首帧。所有条目默认静态分析、代码修改、Debug构建和--no-launch保留数据安装，再交用户手测；未获当前会话测试授权不执行动态测试，Release不在范围。

## TODO

- [x] `P6-041` Host/Linux渲染对照退役（原两类持续动画对照）
  - 状态：已完成
  - 优先级：P1
  - 依赖：—
  - 验收：按用户最新要求删除Host/Linux入口、界面/Activity/容器注册/启动/专属定位和Guest源码/部署/编译打包，最终APK不含对照类与资产；旧版本验证事实保留，不据删除提升渲染性能Gate。
  - 进展：2026-11-16｜用户明确要求完整移除，已完成代码和供给链退役，Debug/模块边界与定向静态检查通过，APK类/资产残留检查通过，保留数据仅安装；未启动或运行测试。原两类窗口曾获用户确认流畅，证据继续保留，但现版本不再提供对照功能。
  - 证据：[当前UI合同](../../design/HAND-GESTURE-CONTROL.md#10-面板精简与全窗录制提示当前ui合同)；[历史交付](../../research/device-validation-phase6.md#full-stage对照窗口放大与密集卡片静态交付)；[退役说明](../../guides/FULL-STAGE-RENDER-COMPARISON.md)
- [ ] `P6-042` Host完成回调和调度对象复用
  - 状态：进行中
  - 优先级：P2
  - 依赖：P6-041
  - 验收：主线程完成通知只投递一次，复用Handler/Executor，保留目标实例和真实首帧检查。
  - 进展：2026-11-15｜按Android公开合同移除FRAME_DROPPED的额外Compose刷新请求，保留REDRAW_REQUESTED；原Target的Handler/Executor复用保持。增加同步标志与提交回调耗时Trace计数，Debug构建、模块边界及仅安装通过，用户手动反馈明显更流畅；进程View统计为积极信号，缺Trace与同场景旧版对照，实际幅度未量化。
  - 证据：[渲染分析](../../research/full-stage-frame-pipeline.md)
- [ ] `P6-043` 羽化shader输入与矩阵绑定缓存
  - 状态：进行中
  - 优先级：P2
  - 依赖：P6-041
  - 验收：相同遮罩/矩阵只更新blend，来源与接收者shader跨更新复用，输入缓存有界且随图像退役，不改变采样数学。
  - 进展：2026-11-04｜按用户最新要求推送后继续优化，本批仅让每个GPU接收者及过渡快照复用原ModelMaskShader，沿用最多8种程序缓存；仍完整重绑所有纹理/矩阵/uniform。不恢复布局跳过、矩形碰撞快路或独立fence线程，触发/曲线/刷新保持；Debug/模块/规格源码编译、源码及APK静态检查通过，保留数据--no-launch安装，未运行测试；效果和实际收益待用户手测，输入绑定跳过未实施。
  - 证据：[渲染分析](../../research/full-stage-frame-pipeline.md)；[遮挡更新优化](../../research/full-stage-feather-update-optimization.md)；[独立程序复用交付](../../research/device-validation-phase6.md#full-stage羽化接收程序独立复用静态交付)

- [ ] `P6-044` 控件固定路径和离屏层按需复用
  - 状态：进行中
  - 优先级：P2
  - 依赖：P6-041
  - 验收：固定Path/Paint复用；无遮罩省去不必要saveLayer，视觉和命中保持。
  - 进展：2026-11-15｜鼠标连续高亮沿用现有Path/Paint与小纹理，新增每叶渐变/矩阵缓存，以最新显示帧请求连续更新亮度中心，静止后复用提交；Debug、回归源码编译和模块边界通过。未优化无遮罩saveLayer，未运行性能测试，实际成本与手感待用户确认。
  - 证据：[渲染分析](../../research/full-stage-frame-pipeline.md)；[遮挡更新优化](../../research/full-stage-feather-update-optimization.md)；[连续高亮与资源复用](../../research/full-stage-control-input-coverage.md#2026-11-15-鼠标边框低延迟连续高亮)
- [ ] `P6-045` 主体成员顺序与几何不变量缓存
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-041
  - 验收：精确投影差集使用可复用碰撞实例，拖动期不上传新MeshResource；保持视角变换、主体优先级、实体指针平面与关闭释放；成员/priority不变量缓存继续完善。
  - 进展：2026-11-05｜真机确认616次上传累计4.084秒，约92%Sleeping；改为Scene共享六顶点凸三棱柱及成员叶池，三角形按最长边高精确拆分并仅更新正变换。2000组随机几何断言通过，最终回放运行期上传为0，522次主体射线检查零差错；用户确认当前羽化卡顿已消失；用户现补充部分新窗首次羽化轻顿，现静态加入Scene共享最多16个备用碰撞叶，每空闲显示帧补1个，首次差集优先借用，已用叶不跨主体回收，退役销毁，超出仍精确扩容；不在拖动/惯性/缩放/过渡期补池，Debug/模块/规格源码编译及仅安装完成，实际首用收益待用户手测；更多附件、实体手势及复杂成员缓存仍开放。
  - 证据：[全链路审查](../../research/full-stage-feather-pipeline-review.md#2026-11-05运行定位与修复)；[运行记录](../../research/device-validation-phase6.md#full-stage羽化动态定位与命中池修复)
- [ ] `P6-046` 羽化着色的保守范围裁剪
  - 状态：待办
  - 优先级：P2
  - 依赖：P6-043
  - 验收：只裁剪遮罩绘制，范围包含模糊扩边与新旧过渡；投影不确定时完整绘制，不裁掉正文。
  - 进展：2026-11-04｜当前整窗遮罩着色；收益随覆盖率变化，尚未修改。
  - 证据：[渲染分析](../../research/full-stage-frame-pipeline.md)
- [ ] `P6-047` 正文录制与效果更新分离
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-041、P6-049
  - 验收：保持原宿主与真实内容捕获，静止正文不因mask/blend/alpha变化再次录制；内容失效、输入和生命周期完整，明确整窗输出仍有成本。
  - 进展：2026-11-15｜在已有源/效果分离之上，无mask、无旧mask且无边缘渐隐时复用最终绘制根，GraphicsLayer子树仍真实更新并提交；密度/方向、目标或源变化时重录，羽化和中性准备继续原完整路径。Debug构建、模块边界及仅安装通过，用户手动确认流畅度改善；完整更新/缩放/羽化矩阵未验，缺Trace与同场景旧版对照，不量化收益。
  - 证据：[全链路审查](../../research/full-stage-feather-pipeline-review.md)；[静态交付](../../research/device-validation-phase6.md#full-stage羽化链路分离与共享轮廓静态交付)

- [ ] `P6-048` GPU遮罩采样与pass依赖优化
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-041
  - 验收：保持扩边/模糊核及真实GPU依赖；优先减少逐pass CPU完成往返和临时资源，再评估采样；不递归放大采样或提前发布。
  - 进展：2026-11-05｜合并采样版已静态编译、构建及仅安装，像素/收益未验；用户要求转向全链路。现确认caster四pass逐步完成、接收烘焙及整批发布依赖；新窗首次轻顿按用户要求转静态修订：复用占用shader，共享四pass按空闲请求分步准备，与真实评估共用在途Job；Host每目标最多3次真实中性合成、最多3种常用程序，保留Main/commit所有权及原fence。Linux保留已current的同context Surface，未持有才切pbuffer；Debug/模块/规格源码编译、APK静态检查及仅安装通过，未运行测试，首用效果待用户复验，有序GPU图继续开放。
  - 证据：[全链路审查](../../research/full-stage-feather-pipeline-review.md)；[合并采样交付](../../research/device-validation-phase6.md#full-stage羽化模糊合并采样静态交付)

- [ ] `P6-049` 帧时间和RenderNode线程所有权
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-041
  - 验收：源节点更新/同步所有权明确，frame时间有证据，保留无阻塞关闭及真实commit，不改变UI宿主。
  - 进展：2026-11-15｜用户报告原生UI响应慢，新增ss.host.input/source及queue_us/root_reused/sync_flags/commit_callback_us标记；共享节点录制、提交、回调及销毁全部保持Main，保留真实首帧、尺寸代际和两帧退役。Debug打包、模块边界、回归源码编译及仅安装通过，用户手动确认明显更流畅；只读当前gfxinfo及结构化日志，没有新Trace，帧根复用率与端到端时延仍待量化。；2026-11-16按用户换层反馈修订先隐藏后滚动和入场alpha突跳，位姿/透明度共同进度，冷恢复从创建即透明，后台实际隐藏/停放延后分帧，Debug/模块/规格源码及静态检查通过，未运行测试，无本轮Trace或帧耗时证据，不据源码量化收益。
  - 证据：[渲染分析](../../research/full-stage-frame-pipeline.md)；[控件初始化](../../research/device-validation-phase6.md#full新窗瞬时轻顿控件初始化静态交付)；[单窗静态交付](../../research/device-validation-phase6.md#full单窗更新范围收窄静态交付)；[新窗全局卡顿](../../research/device-validation-phase6.md#full新窗全局卡顿动态定位)；[原生绘制崩溃](../../research/device-validation-phase6.md#full-stage持续使用后原生绘制崩溃静态修订)；[换层交接修订](../../research/device-validation-phase6.md#无界换层同步透明度与延后隐藏静态交付)

- [ ] `P6-050` 最终纹理承载的等价替代评估
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-041
  - 验收：公开接口支持视频正文与共享FP16遮罩在最终Stage材质采样，GPU纹理来源、排序/alpha及代际恢复闭合；不可行时明确限制，不以CPU读回替代。
  - 进展：2026-11-05｜公开VideoMaterial确有ShaderGraph挂载，但SurfaceRenderTexture不是TextureResource，FP16 HB纯GPU输入合同未闭合；未接未验材质。先交付可独立减少中转的P6-047/052，最终Stage效果仍待实现。
  - 证据：[全链路审查](../../research/full-stage-feather-pipeline-review.md)

- [ ] `P6-052` Linux共享caster与接收投影直接消费
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-039、P6-049
  - 验收：一般路径最终blit直接消费共享caster与完整投影，矩阵/blend不新增接收HB/EGL导入；超预算完整GPU聚合，新旧过渡、代际及缓存寿命正确。
  - 进展：2026-11-05｜v5共享caster/投影和代际导入已构建仅安装，超预算完整聚合；用户复验原卡顿未解。矩阵中转减少不消除Main碰撞成本或整窗blit/swap；实际分段成本和边缘未测，不标完成。
  - 证据：[全链路审查](../../research/full-stage-feather-pipeline-review.md)；[静态交付](../../research/device-validation-phase6.md#full-stage羽化链路分离与共享轮廓静态交付)

- [ ] `P6-053` 效果发布与显示帧时钟协调
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-047、P6-052
  - 验收：纯效果输出与Stage帧协调，只保留最新有效请求，不因无关接收烘焙阻塞所有成员；保持一致关系、目标代际、真实完成及Guest节流。
  - 进展：2026-11-05｜Stage后发布和Calloop idle合并已构建仅安装；用户复验原卡顿未解。纯效果不等16ms timer，但GPU/Surface仍可能反压，后台评估仍整批发布；未取得本次卡顿帧时间。
  - 证据：[全链路审查](../../research/full-stage-feather-pipeline-review.md)；[静态交付](../../research/device-validation-phase6.md#full-stage羽化链路分离与共享轮廓静态交付)
