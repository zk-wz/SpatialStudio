# SpatialStudio 当前进展

> 更新：2026-11-15；当前工作按设计主题组织，历史任务与证据分别以[路线图](roadmap.md)、[已有任务](phases/)和[验证索引](../research/device-validation.md)为准。设计确认、代码完成、构建/安装、设备运行和发布验收分别记录。

## 应用供给

本轮制品策略：仅保留补丁下载后对照APK固定摘要，其余应用制作、上传、目录、缓存、解包及安装的签名/哈希准入已移除；55组路径审计见[P8-013](phases/phase-8.md)和[清理记录](../research/artifact-validation-removal.md)。Wine261112-3独立补丁及融合版4.1-1无签名完整合集已发布；新增osu!后当前目录为28个应用入口，已有来源未重传。Debug和规格源码编译通过，普通版Wine/融合版已获用户完整验证确认，存档已恢复；融合版加载卡顿仍独立开放，Release不在本轮范围。

“SpatialStudio 初始化修复验证”已在授权清空后实测通过通用261105初始化、Wine261112-2按需安装及融合版4.1-1应用中心安装；修复package-service部署顺序、补丁版本入口、PRoot硬链接归档及进度收尾。Wine配置窗久留又定位到QEMU的INT80 TLS ABI错误；261112-3已发布、同包保留数据升级实测通过，全新prefix中配置窗/进程自然结束，最终实际画面已进入关卡。原SpatialStudio保留，游戏窗口保留；启动/新场景性能与完整升级矩阵未提升状态，见[Wine实机记录](../research/wine-capability-delivery.md#首次wine配置窗不结束与int80-abi候选)。

用户存档已分别提取到Git忽略的user-backups/pvz-fusion/持久目录，保留普通版与独立验证版两份来源。普通SpatialStudio Debug已编入Wine261112-3清单，构建/模块检查通过并保留数据--no-launch安装；用户现确认普通版完整验证通过，融合版4.1-1在该Wine组合标verified；原普通版备份已恢复到当前default prefix，覆盖前进度另存持久副本，恢复后未启动游戏。恢复方法随本机备份保存，见[交付](../research/wine-capability-delivery.md#普通debug交用户完整测试)。

- osu!原生ARM64：用户确认流畅且有声；完整安装包已提供到GitCode和应用中心，展示版本缩为2026.1005，包版本2026.1005-2，652289047字节、89包；Debug已保留数据仅安装，正式包安装启动待用户验收，见[P6.3-044](phases/phase-6.3.md)及[供给记录](../../AppCenterServer/docs/osu-release.md)。

- Wine公共运行时：当前采用QEMU/Wine/DXVK/Turnip及GPU同步、原缓冲音频调度、TLS ABI修订，Wine261112-3与融合版4.1-1经用户确认通过；启动/场景加载及内存问题仍开放，未采用的编译、纹理与诊断候选已移出维护树，见[当前能力](../research/wine-windows-compatibility.md)。

- 环境合并包：261105成品保持，当前选择后接独立261115驱动增量；初始应用逐项安装校验后立即写入并验证更新排除；已有完整来源只补保护。新成品已发布并完整核验，旧配方及两个远端旧附件已移除，旧下载链接均404；设备APK也只引用新包。此前Debug/模块、规格源码及仅安装保持，未主动启动或运行测试，覆盖及暂缓交互待用户手测，见[P8-001/002](phases/phase-8.md)与[下架核对](../research/device-validation-phase8.md#旧补丁远端附件下架与唯一新包核对)。

## 当前工作

2026-11-15，按用户反馈优化Full原生界面响应：移除FRAME_DROPPED额外刷新，无羽化/边缘渐隐时复用最终绘制根并保持真实子层同步；补齐输入、源录制、排队、同步及提交回调Trace分段。Debug打包、模块边界、回归源码编译、244项TODO及定向UI样式检查通过，已保留数据仅安装；未启动应用或运行测试，用户随后手动反馈相比之前流畅很多；只读gfxinfo累计10918帧、Janky为0、P95为5ms档位，仅为当前进程View统计，未采Trace、无同场景旧版对照，提升幅度及端到端延迟仍未量化。任务继续归[P6-042/047/049](phases/phase-6-rendering.md)，机制与边界见[渲染分析](../research/full-stage-frame-pipeline.md#2026-11-15-原生界面提交与无遮罩根复用)。

2026-11-15，按用户要求移除沉浸工作区模型实验模块：删除工作台测试页、欢迎页快捷入口、沙盘场景/面板/模拟、实例管理及其焦点/手柄/拖动/生命周期接入，移除对应文案和专用回归用例，取消原任务。Debug打包、窗口模块回归源码编译、模块边界、244项TODO及定向UI样式检查通过；APK的154个DEX/资源/资产文件静态扫描无对应类名、入口和文案，94310556字节APK已保留数据`--no-launch`安装。没有启动应用或执行测试，运行待用户手动确认。

2026-11-15，用户完成新rootfs初始化后授权驱动测试：只读确认20260815/READY、初始化SUCCEEDED、Guest/Host261115一致、26.3.0/rev19及261105→261115已激活。沉浸模式下Vulkan/Turnip26.3.0与Zink/GLES26.3.0两个串行窗口实际出图及Zink一次同窗1600×900缩放通过；两个窗口与进程均清理，保留RUNNING环境。未构建、安装、执行补丁或清数据，原应用/性能/长稳/Release不外推，见[新装后复验](../../environment-patches/261115/validation/upgrade.md#用户重新初始化后的驱动复验)。

2026-11-15，通用Mesa26.3.0升级已交付：在历史补丁已完成的261105环境验证操作体，独立增量261115已发布（8878080字节）并编入Debug；APK正式确认/下载/单PRoot执行及逐包记版成功，Guest/Host到261115、Wine261112-3保持、无pending。Vulkan/Zink两个串行窗口实际26.3.0像素及Zink同窗1600×900缩放通过，均正常关闭；Debug打包、模块边界、43项JNI、5项GPU身份/归档、98项环境回归、23项KGSL边界和4项增量准入检查通过。94310556字节APK已安装；按用户明确要求清空普通应用数据，rootfs/HOME/账本移除、缓存及项目持久备份保留，之后未再启动。用户随后完成欢迎页初始化，新装后图形复验见本轮记录；完整应用矩阵、初始化变体覆盖和Release不外推，见[记录](../../environment-patches/261115/validation/upgrade.md)。

2026-11-15，按用户指定6.3.0-202611131156固件还原system分区并提取九套完整环境：艺术馆、海滨别院、黑独山、马达加斯加岛、极简黑、塞舌尔和阳朔的Bundle SHA-256完全未变，保留原261001-1目录项及直链；仅新增海滩剧院、更新夏塔古道为261113-1，发布scenes-2026-11-15。提取器支持新二进制场景元数据，九景归档/依赖检查通过，Debug构建/模块边界及APK目录静态检查通过，94310556字节APK已保留数据--no-launch安装；未启动应用或执行动态测试，新两景实际加载、画面、选择恢复和性能待用户手测，原P6-040及Release验收边界保留，见[提取与差异](../research/full-stage-system-environments.md#2026-11-15-更新630固件场景)。

2026-11-14，已将`origin/master`（6297701）合入`refactor/spatial-shell`，保留Shell焦点/取消/首帧/尺寸交互，并采用主线供给、Wine和制品策略。回归发现并修复列间拆分接收带被同列重排抢先拦截，另修组合用例重复成员夹具；四项旧摘要准入测试迁移到主线的身份/地址/长度合同。Debug打包、43项JNI导出、模块边界、245项TODO及定向UI样式检查通过；下载29项、包管理78项、环境98项、目录88项、窗口652项及额外能力2项在本轮完成覆盖，失败项修订后只定向复跑通过。APK 96883069字节，已保留数据`--no-launch`安装。没有启动应用、Guest、注入或截图；窗口交互与最终头显光学仍待手测，Release/G0～G6不提升。前两次Shell提交已push，本次合并仅本地提交、未再次push。

2026-11-14，无界桌面整理交互第二轮修复（已提交并push）：新增 `ReorderTiledMember`/`SplitTiledMember` 两个拓扑命令；同列重排只移动 `ShellSlot`，保留各成员高度、锁、共同宽与行焦点；拆列保留原列稳定 ID 与宽度，把被拆成员放进新列并让两侧重新填满各自容量（`stackHeights` 增加 `capacityLimit`，容量取剩余成员的实际标题/附件占用），单成员列拒绝拆列。拖放目标增加 `Reorder`/`Split`：来源列可见包络内按其它成员正文中心上下重排，包络外先判左右外沿与列间插缝，再判其它列的组合/交换；交换阈值从目标宽度四分之一改为越过中心一成宽（最多 10cm），纵向可操作范围改为整条行带。`shellDropFeedback` 改为按“候选是否真的改变内容尺寸”决定暂隐，交换/重排/拆列只给被拖落点线框。缩放改为固定对角：`ShellSpanAnchor` 同时提供草稿位姿与手势局部网格原点，`ShellSpanDraft` 改用真实合法物理范围，只拖一个轴就只动一条边；`ShellSpanSnap` 增加 `keepOriginal`，未编辑轴保持原跨度，编辑后只落偶数格；目标在拖动期间按量化步长选定并缓存，松手只提交已显示的那个 preview。整理落点改为圆角线框加真实标题与目标像素（`outlineOnly`），标题走 `registry.windows` 订阅；缩放期间背景换成以固定对角为原点、范围冻结的平面 8cm 网格。该提交交付时验证：`:app:assembleDebug`、`:spatial-window-host:compileDebugUnitTestKotlin`、`checkModuleBoundaries` 通过；APK 96572265 字节，SHA-256 `29a94562…`，已保留数据不启动安装到 PB331XPGL6150029G。Agent未运行 JVM 测试、未启动应用、未注入输入、未截图；用户随后总体反馈基本符合预期，新增回归用例及逐项手测不据此补记通过。

2026-11-14，无界桌面单工作区整理修复（已提交并push）：`ShellFrameLayout.visibleHorizontalBounds` 从实际绘制的边线/角标轮廓求可见水平范围（含 `.002m` 光晕余量，约 ±`.0533m`），TILED 列宽改为“可见包络与声明跨度取大”，`ShellRect` 不再包含 `.08m` 四角命中预留；普通窗可见间隙由约 `.14m`（框）/`.22m`（正文）回到名义 `.04m`。列间距求解改为“沿中间切向的有序不互穿 + 固定阅读眼点的观察间距（左右居中与中点三种参考，角差×最近眼距 ≥ `.04m`）”，用 `.02m` 前向扫描找首个可行区间再二分到 `.0001m`，无解返回 `NO_FEASIBLE_LAYOUT`；删除假设单调的旧二分与 `segmentDistance`。`ShellTiledRowGeometry.bodyOffsets` 缓存包络中心相对正文中心的偏移，投影与折叠动画共用同一事实。拖动目标改为 `Stack(column,index)`/`Swap(column)`：整行按最近列中心选目标，外侧四分之一交换、中央/近侧组合，纵向 `.04m` 死区加 `.02m` 迟滞，首帧候选直接由已提交计划求解。新增 `StackTiledMember` 与 `stackHeights`（两格步长上的等高 water-fill，尽量用满容量），显式组合会重新分配此前锁定的高度，22+22 格得到 10+10，容量不足明确拒绝。`ShellDragFeedback`（previewId/被拖成员/灰占位/暂隐）取代 `dragGhost` 与无消费者的 `previewMembers`：交换只给被拖落点灰面、其余真实窗让位；组合暂隐目标列正文与外壳（复用既有 `RACK_PREVIEW` 角色退役绘制/命中/遮挡租约，不最小化、不停放、不退役 Surface），双方目标槽显示灰面，应用后灰面保留到事务 IDLE 才退役。用户可见吸附改为两格 `.08m`：新增 `ShellSpanSnap` 由拖角释放与八个菜单按钮共用，`CELL_M`、产品界限、默认列宽与行带高度不变。背景点阵改为 `ShellSnapGrid` 的曲面横竖连续线（相位锚定工作参考、线宽 `.0015m`、采样 ≤`.04m`、16384 quad 预算），`ShellSnapSurface` 按几何键缓存，`ShellGridHighlight.topM` 改为正文顶边。该提交交付时验证：`:spatial-window-host:testDebugUnitTest` 634 项通过，`:app:assembleDebug` 与 `checkModuleBoundaries` 通过；APK 96537985 字节，SHA-256 `2a2734c3…`，已保留数据不启动安装到 PB331XPGL6150029G。未启动应用、未注入输入、未截图；本段只记当时交付，交换阈值、目标线框与尺寸目标已由上面的第二轮修订替代，当前用户总体反馈不追认每项旧待验项通过。

2026-11-14，无界桌面从单行扩展为多工作区折叠行带：新增 `ShellFoldLayout`，以每个工作区最大高度 `H_j` 生成连续分段曲面，焦点行正面，上方行绕下边界向用户倾斜、下方行绕上边界反向倾斜，行 pitch 按固定阅读眼点求解；同一行内窗口共享 pitch，窗口高度/缩放不参与 pitch。`ShellCurvedViewport.foldPoint` 按 `S(θ,t)` 生成位置和 `R_y(-θ)R_x(p)` 姿态；`ShellTilingLayout.reproject` 投影活动行邻域，fold 变化时重算 arcs，相邻行共享整条水平边界，OBB 只检查非相邻行。`ShellRowLanes` 负责可见行与半影标记；纵向渐隐复用横向第二邻列的窗口级 `ModelEdgeFade`（TOP/BOTTOM），行 alpha 保持 1。`ShellSceneController` 用 `ShellFoldBandState` 和 `ShellFrameScheduler.submitFold` 以同一 `ShellScalarMotion` 进度驱动整条行带，快速切换从当前 `foldState()` 接续；`cancelRowMotion`/`cancelFoldMotion` 按身份释放 lease。每行保留独立 focusU，点击相邻行只旋转该行，不换 `activeRow`，也不联动其它行；整理模式使用 `Select(keepActiveRow=true)`，同样禁止纵向移动。行切换复用已提交几何，只改 `activeRow`，避免重新求解尺寸和等待内容准备。区域底栏跟随最低可见行的 fold 下边界，并在绘制栈和遮挡优先级中固定排到业务窗口之前，后方应用不能覆盖或压暗底栏。`ModelHitPlanes` 增加矩形命中掩码：渐隐带只保留仍可见的正文带，整体低于不透明阈值的窗口不建碰撞，渐隐窗口也不再裁切后方窗口；自由窗重叠和底栏遮挡共用同一快速裁剪。window-host 全量单测通过；`:app:assembleDebug checkModuleBoundaries` 通过，Debug APK 96490141 字节、SHA-256 `4eb8eb06…`，已保留数据 `--no-launch` 安装到 PB331XPGL6150029G。未启动应用、未注入输入或截图，真实折叠观感、接缝、快速切换、渐隐亮度、底栏遮挡与实体点击待用户手测。

2026-11-12，用户实测两端合并后的无界桌面：进入整理时边框落在另一个窗口而非输入焦点，点击切换焦点无效，拖动成员闪退且吸附网格未出现。已修复 TILED `Select` 走 `ShellNavigation(center)` 的 viewport-only 计划，由 `submitRow` 动画旋转整行；`Arrange` 改为携带真实 `scene.focused`，仅当属于活动行时采用，避免沿用过期 desktop `selected`。拖动画布路径补齐不可投影槽位/geometry 的空值处理，候选/目标 GHOST 跳过而无有效几何的卡不再创建；`SNAP_GRID` 改为缓存点批 `drawPoints`，避开运行期 AGSL 编译。定向四类测试 74 项通过，`:app:assembleDebug` 与模块边界通过。设备重新连接后已读取 `logcat -b crash -d`：旧包在首张 `SNAP_GRID` 绘制时因 `RuntimeShader.setColorUniform("dotColor")` 抛 `IllegalArgumentException: attempting to set a color uniform using the non-color specific APIs: dotColor 10`，与 PRoot/Guest 无关；当前网格已无 `RuntimeShader`。随后修复 active gesture 被 `frameReady` 曝光变化退役、预览取消回拉直接租约、结构 `Move` 触发 row navigation，以及列宽网格被不透明窗口完全遮挡；网格卡增加四周整格围边。用户继续实测后确认：拖动仍会因方向/目标解析出现直拖、上下组合和交换随机；背景仍是单张切线平面。现已把拖动改为首次明确位移锁定水平/垂直轴：水平命中另一单成员列时执行整列位置交换，只有垂直拖动才插入/叠排列内；拖出行外返回无目标并取消回原槽，不再隐式新建列。`ShellSnapSurface` 用真实 `ShellCurvedViewport` 曲面生成一个四点小面片网格，基础网格 static、高亮单独更新，排在真实窗口之后（background family），不再用 AttachmentPanel 或单一切线平面。列包络固定 frame/corner 预留。全量 window-host 测试 586 项通过；Debug APK 96371225 字节，SHA-256 `25f83e00…`，已保留数据不启动安装（lastUpdateTime 2026-11-13 00:01:12）。未启动应用、未注入或截图；真实曲面显示、水平交换、垂直叠放、行外回弹和窄窗间距均待用户手测。详见[实施映射](../design/SPATIAL-SHELL-IMPLEMENTATION.md#2026-11-12-用户实测修复焦点切换与拖动闪退)和[真机日志](../research/device-validation-phase6.md#整理态拖动-agsl-色值-uniform-崩溃与修复)。

2026-11-13，用户继续实测：拖动方向/目标解析仍出现直拖、上下组合和随机交换，背景仍是单张切线平面。现已改为真实曲面弧坐标拖动：窗口沿 `ShellCurvedViewport` 曲面移动并取切向姿态；接近另一列且高度容量允许时先显示灰色上下组合预览，越过目标列中心后才交换单成员列；行外取消回原槽，不隐式新建列。`ShellSnapSurface` 生成统一曲面上的四点小面片网格，基础 static、高亮单独更新，经 background family 排在真实窗口之后。全量 window-host 测试 586 项通过；Debug APK 96371065 字节，SHA-256 `833e21b5…`，保留数据不启动安装（lastUpdateTime 2026-11-13 00:13:24）。未启动应用、未注入或截图；曲面跟手、组合预览、交换与行外回弹待手测。

2026-11-11，用户要求重构无界桌面整理交互：移除窗口/成员底部与右侧的矩形分隔条；整理态只让焦点成员显示点阵边线与四角，点击成员切焦点；拖动成员跟手并与邻窗平滑换位，目标槽位显示灰色点阵 GHOST；拖动/缩放时按真实 `.04m` 网格显示贴合曲面的吸附点阵并高亮目标格；缩放时邻位按短延迟稳定预览让位；换位/预览使用成员当前实际宽高。已完成代码、设计/指南/进展同步、Debug 构建与保留数据 `--no-launch` 安装；未运行 JVM 测试、未启动应用、未注入输入或截图。实现与未验边界见[实施映射](../design/SPATIAL-SHELL-IMPLEMENTATION.md#2026-11-11-整理交互重构焦点边框拖拽换位与吸附网格)。

2026-11-10 深夜，用户继续手测并明确六组问题：首页同位置反复点击才偶发成功；Firefox缩小后重开正文小而外框仍大；完整模式/工作区/窗口与区域导航仍在右侧；整理时四角时隐时现且可拖对象切换；拖角撞邻窗抽搐、松手不改大小；点击成员没有平滑居中。本轮完成代码修复、Debug构建与保留数据不启动安装，未启动应用、未注入输入、未运行JVM测试。

已确认并修复的公共缺陷：点击分类把像素当米、Guest正常抬手先取消分类、Host Final/Cancel/滚动终态不一致；宿主Surface尺寸被当作正文尺寸且新帧前就发布外框；管理角标无整理作用域且被标题raster/正文busy撤租；尺寸草稿把增量当绝对位移并存在鼠标双通道、草稿覆写正式geometry、释放忽略Apply结果；底部菜单确实只放了三项视口动作而完整导航仍在右侧。实现细节见[实施映射](../design/SPATIAL-SHELL-IMPLEMENTATION.md#2026-11-10-三轮修复点击终态真实绘制边界整理角标与连续尺寸)。

首页首击唯一现场根因仍未证明：本轮不重发点击、不加首击唤醒或固定延时，新增`input_contact`与`desktop_center`有界因果事件（contact_id贯通Down/终态，记录target/门控/投递/取消原因与Center结果，不记坐标、正文或位姿）。用户复现失败时只读该次关联日志，区分SDK目标、投递、Compose消费与启动业务边界。

验证：`:app:assembleDebug`、`:spatial-window-host:compileDebugUnitTestKotlin`、`checkModuleBoundaries`通过，`cargo check -p wayland-core -p native-bridge --target aarch64-linux-android`通过；APK 96289757字节，SHA-256 `3d98ff07…`，已保留数据不启动安装。未运行JVM测试、未启动应用、未注入输入或截图；首击、拖角手感、菜单可读性、居中动画与尺寸一致性均待用户手测，Release/G0～G6不变。

用户随后又要求自由窗底栏改为“靠近才展开”并提供常显开关，指出无界底栏在单窗居中时偏右，并报告三窗同排时最左成员明显偏远。已确认后者来自曲面sag随行宽增长、远端到观察者距离趋近|x|；区域菜单新增可滚动的曲面参数（距离、水平/垂直曲率、恢复默认），修改即时重排并持久化。用户随后要求可见范围至少覆盖 5 列（焦点列+两侧各两列），第一邻列保持实体、第二邻列只在外侧渐隐，并移除窗口顶部动作按钮；已按列距实现五列可见与外侧半幅渐隐，无界成员顶栏只保留标题/拖拽，自由窗顶栏动作与窗口菜单保留，既有 3 个测试失败一并修复。曲面重构为统一旋转面：`S(u,y)`按弧坐标`u`和高度`y`求位姿，`a=d/h`、`ρ(y)=a-f_v(y)`；相邻列按真实三维边缘间隙二分弧步长；行内焦点改为`focusU`驱动的整排刚体旋转，不再逐窗重投影；可见弧段外按32°→60°/22°→45°渐隐并隐藏呈现，复用`ShellResidency`回收。旧双曲尾段与`viewportX`已删除。已实施：自由窗Host底栏按`chromeProgress`在绘制阶段淡入并保留输入门控，工作台新增“底栏常显”开关（默认关闭，持久化）；区域根水平中心改取固定阅读参考而非行坐标包络中心，单窗正对时底栏位于其正下方。

用户此前手测三个成员同排时发现点击不同成员会移动底部条。已确认区域根每次从投影后的成员姿态和最近成员朝向求值，`Center`改变视口后底栏随之平移/转向；现改为按活动行/任务的槽位包络在固定工作参考中求稳定容器根，选择、居中与视口滚动不再移动它，只有布局结构、工作区切换或显式拖动才改变位置。

此前二轮交互交付（96126701字节、`0b8990dc…`）只属当时成品；更早的常驻胶囊、三状态集成与有限GPU证据同样只归对应版本，不提升本轮结论。

用户随后要求彻底隐藏的窗口真正冻结、渐隐窗口保持活跃、四自由窗卡顿修复，并明确“只有视线圆点和窗口边线点阵允许缓动，元素高亮与实际点击不允许延迟”。核对确认冻结链路已存在：`ModelWindow.minimize(true)`经`onVisibility(0)`落到native `VisibilityLevel::Hidden`（停止渲染、扣住frame callback、`Suspended`），恢复时`render_current`重放最后缓冲；渐隐列只受`edgeFade`影响且保持30 Hz。真正的卡顿来自遮挡羽化掩码每帧重算（4窗×4个GPU pass+fence单线程串行）与命中平面按0.5 mm眼位重建：现改为`viewerDrifted` 6 mm眼位门限 + `ModelFeatherSchedule` 66 ms最少间隔、仅在版本/优先级真变化时评估，删除原30帧尾巴；命中平面眼位量化改为4 mm（命中带8 cm）。高亮侧新增`frameHighlightPoint`：角与拖拽抓手永远用原始命中并当帧切换，只有边线点阵读缓动点；`p.alpha`对角/抓手直接赋值。访客档位收敛为`ImmersiveScene.guestTier/syncGuestTier`，焦点切换、整Stage可见性与`minimize`共用，恢复的聚焦窗口不再停在30 Hz。`:spatial-window-host:testDebugUnitTest`（`ModelFamilyFeatherTest`、`ShellFrameHighlightTest`）、`:app:assembleDebug`、`:spatial-window-host:compileDebugUnitTestKotlin`、`checkModuleBoundaries`通过；APK 96348057字节，SHA-256 `00a281ad…`，已保留数据不启动安装，四窗流畅度、冻结档位与高亮手感待用户手测。

## 设计与实施依据

- [空间桌面产品与交互](../design/SPATIAL-DESKTOP.md)：目标体验、双入口、无界列带、曲面导航、聚焦任务、三状态转换与 15 项可演示合同。
- [Spatial Shell架构](../design/SPATIAL-SHELL.md)：状态真源、薄策略契约、类型化元数据、转换协调、统一运动、组件角色、业务会话与有限驻留，包含 9 项架构验收。
- [实施映射](../design/SPATIAL-SHELL-IMPLEMENTATION.md)：当前代码职责、真实边界与待集成/待验证部分；历史任务见[Shell 专项](phases/phase-6-shell.md)。
- 根[协作约定](../../AGENTS.md#35-设计驱动与持续架构重构)要求设计先行、Plan 引用、主代理按阶段调研并组织执行；底座不适配时先重构责任与公共路径，不堆特判或平行真源。

本轮不以旧预设、磁吸成组、组标签或旧动画曲线描述当前操作；这些内容只在历史阶段文档中保持当时版本事实。新桌面实际入口以正式设计和实施映射为准。

## 历史阶段核对

|范围|实际记录|不能写成全部完成的原因|
|---|---|---|
|Phase 1～5|既有底座已完成|完成只覆盖当时基线，不转授新版本Release/长稳|
|Phase 6及6.1/6.2/6.3|进行中，已有可用Debug闭环和部分真实证据|基础验收、ARM故障恢复、完整home恢复及逐款应用审核仍有未闭合项；不只是后来追加设计|
|Phase 7|可选XWayland未开始|产品合成器未启用，G6未通过；可选排除不等于完成|
|Phase 8|进行中|制品/清单/静态交付已有，初始化中断/空间边界和正式Release验收未闭合|
|Phase 9|发布级共存/长稳联合验收未开始|已有局部性能优化不能代替热、共存、长期稳定和最终用户验收|

所以不将1～9批量勾完。与“底座已经做出来”一致的部分保留完成；真实未实施、受限、仅安装和未验证项目仍保持实际状态。详细退出要求见[历史阶段汇总](roadmap.md#6-历史阶段验收概况)，不用旧阶段是否全关决定新设计能否推进。

## 运行基线与仍有效边界

- 最近已知目标系统为PICO OS6.3.0、Android16/API36，Spatial BOM仍为6.1.9；本轮仅安装确认，未重新采集系统build，适用事实见[先前集成记录](../research/device-validation-phase6.md#spatial-shell三状态桌面集成与首轮调试)，不改写旧固件证据。
- 当前独立分支已迁入master至5bcb0fe的共享精确碰撞、窗口预备、三段标题条、置顶/距离例外、滚轮缓动与常驻透视。输入租期中pointerId误占时间戳的根因已修订，真实UI切页/开关/启动有定向证据；物理pinch仍不能由注入替代，见[输入复验](../research/device-validation-phase6.md#spatial-shell主线整合与输入租期根因复验)。
- 菜单米制与固定格点的上一版有限GPU证据保留；本轮进一步实施确认按压增强与局部近手容错，未用旧图或旧回归覆盖新效果，见[本轮静态交付](../research/device-validation-phase6.md#空间桌面可用性重构静态交付)。
- Host/Linux渲染与羽化已有用户认可和有限动态优化证据；原命中Mesh上传等待与标题条布局故障已作对应修订。新窗首用、附件、多窗、热/长稳及最终光学仍按[原渲染专项](phases/phase-6-rendering.md)区分，不由短样本升级Gate。
- 固定基础rootfs仍为20260815及原始摘要；当前通用链为261105→261115，制品已发布；用户新装后的版本及基本图形输出已复验，旧附件下架保持既有核对。最终交付版的更新确认、首次初始化、中断、预取/多卷/共享缓存与空间边界仍按[P8-001/002/008～011](phases/phase-8.md)记录；不自动重装或更新环境。
- SDK6.1.9没有公开的系统当前沉浸比例setter，虚拟回透视重置100%仍受限；不恢复旧重建/闪景尝试，见[能力边界](../research/full-stage-environment-mode.md#切回透视恢复100的接口边界)。
- 应用列表由[defaults.json](../../AppCenterServer/apps/defaults.json)选择1.0.56；供给、部署、管理员确认及GPU/安全/性能各自维护。具体文件、翻译、媒体、IME、ARM恢复及各应用限制见[Phase 6](phases/phase-6.md)、[运行时恢复](phases/phase-6.2.md)、[逐款审核](phases/phase-6.3.md)和[服务任务](../../AppCenterServer/docs/TODO.md)，不在进展页复制流水。

## 下一步

1. 用户手动启动本轮Debug进入沉浸模式，确认工作台只显示窗口、桌面及可用的环境页面；复用已有窗口检查聚焦、拖动、缩放和返回操作。不要自动重放完整窗口或供给矩阵。
2. 用户手测上一轮项：极窄与极宽相邻窗不再互相遮挡且普通宽度间隙一致；三列首尾可直接互换；满高双窗无需先缩小即可上下组合。
3. 用户手测整理入口边框应落在真实输入焦点；点击另一成员应由 `submitRow` 平滑旋转焦点，拖动成员应跟手并出现吸附线网格，不再触发旧 `RuntimeShader` 闪退。
4. 用户手动启动已安装Debug，验证四窗依次聚焦时每个第二邻列窗口的正文与标题栏同步边缘淡出、切走后立即恢复，不再依赖客户端出新帧。
5. 用户手动启动已安装Debug，按原故障顺序验证：首页同位置首击、Firefox缩小后重开正文/外框一致、底部菜单完整项与右侧消失、确认点击居中。
6. 首页若仍失败，只读该次`input_contact`关联日志（target/门控/投递/取消原因）与`desktop_center`结果，区分SDK目标、View投递、Compose消费和业务启动，不重放整套窗口矩阵。
7. 拖角若仍回跳，先读该次`desktop_transition_repair`的committed/viewport字段与`resize_phase`，区分草稿、合法跨度求解与真实首帧失败；不清数据、不自动重试。
8. 本轮主线整合已完成Debug编译、受影响模块JVM回归及保留数据仅安装；合并提交留在当前分支本地，尚未再次push，也未将当前分支合回master。
