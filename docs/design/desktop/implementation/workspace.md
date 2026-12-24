# 工作区、换位与主线整合

[沉浸空间（Spatial Shell）：源码映射与演进](README.md)

## 2026-11-11 整理交互重构：焦点边框、拖拽换位与吸附网格

按用户要求移除整理态矩形分隔条，改为焦点成员独占点阵边线与四角，并加入跟手换位、目标 GHOST、连续缩放让位和手势期吸附网格。实现与边界：

- `ShellLayoutDividers` 删除，`SHARED_SEPARATOR` 与 `legalWidthCells/legalHeightCells` 一并移除；列宽/高度只由焦点成员四角联合编辑与菜单按钮完成。
- `ShellComponents` 的 `FREE_FRAME`/`MEMBER_RESIZE` 仅对 `selected` 管理成员在整理/捕获中曝光；`ShellWindowFrame` 只改基线 alpha，保留 `26818c8` 的角/DRAG 原始命中当帧切换和边线点阵阻尼。`Arrange` 进入整理时选中当前活动成员或第一个活动成员，整理态确认点击成员切焦点，不再触发居中。
- `Move` 携带来源列宽；新列沿用来源列宽，既有列沿用共同宽度，成员高度保持来源槽位。
- 网格改由场景网格 `ShellSnapSurface` 承担：整条可见行按 `ShellCurvedViewport.rowTransform/surface` 在真实曲面上生成一个由小切向四点面片组成的 `.04m` 网格；基础网格和当前目标高亮各一个 GPU `MeshResource`/`ModelComponent`，不创建 AttachmentPanel、不参与输入，也不使用一张切线平面。基础网格只在 committed plan 变化时重建；手势期只重建目标格高亮，点径不变。它通过 `ModelWindowLayers` 的专用 background family 排在真实窗口之前。
- `ShellDesktopCardContent` 只在 `active` 时组合内容和创建 raster；未活动的 AttachmentPanel 保留挂载但无 preview 内容。设备日志显示手势启动约 80ms 时系统新增/移除一个 1024×896 的 `SpaceWindowInfo`，焦点变化取消 `RAY_BASED_PINCH`；`onWindowFocusChanged` 不再把焦点变化当作 pointer terminal，正在进行的拖动/缩放由 ACTION_CANCEL、生命周期和租约结束，避免预览卡改变焦点时把拖动截断。
- 新增纯 `ShellTiledDragTarget`：输入改为真实曲面弧坐标，不再使用平面屏幕 X/Y。接近另一个列时，若 `heightCapacity` 与共同宽度允许，先返回 `Move(column,index=members.size)` 的上下组合预览；沿弧越过目标列中心后，单成员列对返回 `Swap`，由 `SwapTiledMember` 交换两列位置。拖出行外没有目标，release 取消回原槽，不隐式追加列。`end`/preview 仍共用 `restoreTargets` 与同一 scheduler。
- `ShellSceneController` 的 TILED 直拖姿态改为 `ShellCurvedViewport.rowTransform(focusU).compose(surface(arc,y))`：窗口位置沿曲面、rotation 取切向，不再沿起始切线平面平移；目标判定也使用同一弧坐标。堆叠预览的可用性由真实 facts 的高度容量、共同宽度和当前槽高共同决定。
- `ShellTilingLayout.previewSpan` 用 committed geometry 生成连续宽高 rect，夹到释放合法范围并复用 `reproject`；`SpanEdit` 捕获 facts，`ShellScalarMotion` 阻尼邻位让位，`previewSpan` 仅在平滑值变化超过 `3mm` 时重算；`gridHighlight` 使用 `snapSpanCells` 的整数目标，松手一次提交。
- PICO Spatial SDK 6.1 性能语料核对：90Hz/11ms 帧预算、2D UI 过多 View Attachments/透明效果、Compose 高频状态写入与帧工作争用；因此网格卡仅手势期存在、卡位姿只走 `ShellFrameScheduler`、不新增第二个 drag recognizer。6.1 语料不是目标 6.3 真机通过证据。

验证：`:app:assembleDebug`、`:spatial-window-host:compileDebugUnitTestKotlin`、`checkModuleBoundaries` 通过；Debug APK 96356613 字节，SHA-256 `5ba0e6a3a8686b2f577fa9d209450b1c672347690df7694c2c12921a2dff2530`，已保留数据 `--no-launch` 安装到 PB331XPGL6150029G。未运行 JVM 测试、未启动应用、未注入输入或截图；焦点切换、跟手换位、GHOST 落点、缩放让位、网格高亮与手感均待用户手测，不提升 Release/G0～G6。

## 2026-11-12 用户实测修复：焦点切换与拖动闪退

用户在两端合并后的无界桌面实测发现：整理态点击另一成员只改选中、不触发行焦点刚体旋转；拖动另一成员时应用闪退，且吸附网格未出现。本轮静态原因与修复：

- `ShellDesktopController.Select` 对 TILED 成员不再走 `stateOnly`。同行选择也提交 `ShellNavigation(center=id)` 的 viewport-only 计划，由 `ShellTilingLayout.reproject` 更新 `focusU` 并经 `submitRow` 动画；列宽/高度不重解。跨工作区选择同时切换 `activeRow`，仍立即提交而非留预览。聚焦任务内选择保持 state-only，不因成员点击重排。
- `Arrange` 命令携带 `selected`；`ShellSceneController` 在进入整理时把真实输入焦点 `scene.focused` 传给控制器，控制器仅在其属于活动行时采用，否则回退到既有选中/首个活动成员。边框与当前输入焦点不再依赖可能过期的 desktop `selected`。
- 拖动预览路径补齐可空投影：`shellDesktopEnvelopePose` 在槽位、geometry、position/arc 或曲面投影不可得时返回 null，候选/目标 GHOST 跳过而不是 `checkNotNull` 崩溃；无有效目标卡几何的 spec 不再创建或更新卡片。拖动解析缺失行索引时取消预览而非 `getValue` 抛错。
- 设备崩溃栈已确认：旧包在首张网格卡调用 `RuntimeShader.setColorUniform("dotColor")` 时抛 `IllegalArgumentException: attempting to set a color uniform using the non-color specific APIs: dotColor 10`（`ShellDesktopPreview.kt:157`），所以先看不到网格即闪退。`SNAP_GRID` 已改为 `drawWithCache` 内缓存 `FloatArray` 点批，一次 `drawPoints` 画基准点、一次画高亮带；仍按真实 `.04m` 格距和曲面投影，不建逐点 Entity，也不依赖运行期 AGSL。
- 输入租期与组件曝光分离：`ShellSceneController.ownsFrameGesture` 标记当前物理手势控制的成员/边角；`ImmersiveScene.releaseFramePart` 对该租期直接返回，不因 `frameReady` 在 span 草稿期间下降而取消捏合。预览取消 `restoreTargets(skip=dragged)` 跳过仍在直接租约上的被拖成员，避免其被提交布局回拉；`Move` 不再设置 `navigation`，结构移动不触发整行旋转或重新居中。
- `beginManipulation` 的 TILED 起点改为 `reference.relative(pose)` 的局部 rotation/scale，而不是世界旋转/尺度。直接呈现在每帧都执行 `reference.compose(local)`；旧实现把世界旋转再次作为 local 传入，焦点切换后每次拖动都会叠加一次参考旋转，连续拖动可累计 360°/720°。现在拖动只改变参考系内的平移，不改变窗口自身朝向。新增 `desktop_gesture` DEBUG 生命周期事件（begin/end、span/move、原因），仅手势起止各一条。
- 目标测试新增：同行 TILED `Select` 提交焦点旋转且列宽不变；Move 预览必须能投影目标 GHOST。既有无界测试夹具中无效的零列宽/超容量高度已修正。

- 管理成员矩形现在始终包含固定 `FREE_SIDE_M` 的 frame/corner 预留，不再只按正文宽度决定列宽；窄窗和宽窗的相邻列真实边缘间距保持 `.04m`，避免焦点框在窄窗前互相叠压。该预留只加在水平方向，行高/高度分配合同不变。
- 验证：`:app:assembleDebug`、`checkModuleBoundaries`、`:spatial-window-host:testDebugUnitTest` 全量 **586** 项通过；新增水平交换与窄窗包络间距用例。Debug APK 96371065 字节，SHA-256 `833e21b5fb912f0b09ece19ca8f503e542df9dd5f4578120984ff7e1e5c81145`，已保留数据 `--no-launch` 安装到 PB331XPGL6150029G（lastUpdateTime 2026-11-13 00:13:24）。安装后未启动应用、未注入输入或截图；真实曲面网格、曲面跟手、上下组合预览、越过中心后的水平交换与拖出行外回弹均待用户手测，不提升 Release/G0～G6。

## 2026-11-14 多工作区行带

- `ShellRowLanes` 只负责纵向可见行（活动行、上面两行、下面一行）和半影标记；`ShellFoldLayout` 用工作区最大高度 `H_j` 生成分段折叠：当前行下边界 `-H/2`、pitch 0，上方行从下边界向上递推，下方行从上边界向下递推，行 pitch 按固定眼点求解。相邻行共享整条水平边界；超出合理 pitch 的行标记不舒适并继续由既有隐藏策略处理。`ShellCurvedViewport.foldPoint` 用 `S(θ,t)=(ρ sinθ, y, a-ρ cosθ)` 生成窗口位姿，姿态为 `R_y(-θ)R_x(p)`；同一行内窗口共享 pitch，窗口高度不参与 pitch。
- `ShellTilingLayout.reproject` 投影活动行邻域，按行 fold 计算窗口位姿和横向弧长；每行保留自己的 focusU，点击只旋转目标行。fold 变化时重算所有缓存行 arcs，避免冷行保留旧间距。相邻行共享边界，OBB 只检查非相邻行，避免把有意接缝误判为穿插。`plan` 跳过空行、冷条目写 `visibility=0`，并写 `ShellTiledLayoutMemory.rowOrder`。
- `ShellDesktopController` 的上一/下一工作区走 `rowSwitch`：边缘按需创建一个空工作区，空行至多一个且必须活动；离开时收敛。新工作区插入活动行下方。行切换复用已提交的行几何，只改变 `activeRow`，不重新求解尺寸或等待内容准备。`Center` 允许任意可见行，只旋转该行，不改 `activeRow`。整理模式点击相邻行成员使用 `Select(keepActiveRow=true)`，同样只旋转该行，不改变纵向活动行；复用行在插入/删除后补写 `rowOrder`，FOCUS→TILED 按记忆行序恢复。
- `ShellSceneController.publish` 用 `shellRowFocusChange` 识别唯一行焦点变化，并只对该行调用 `submitRow`；其它行保持自己的焦点。`ShellFrameScheduler.cancelRowMotion(rows)` 按行身份释放 lease。跨工作区切换构造 `ShellFoldBandState`，由 `ShellFrameScheduler.submitFold` 用同一 `ShellScalarMotion` 进度驱动所有行；每帧从同一 anchor/pitches 重算边界，快速切换从当前 `foldState()` 接续。按压冻结集合扩大到所有可见交互成员，并取消行/折叠运动。
- 区域底栏的纵向基准改为最低可见行的 fold 下边界；下面第一行有交互成员时使用该行 fold，否则回退活动行。`ShellRegionPresentation.sync` 只提交区域根目标，`handle/bar/menu` 保持固定局部偏移；以完整 `ShellRegionPlacement` 去重，后台恢复/停放改变下面行交互性时也会更新。区域 family 在绘制栈中固定排到窗口之后，并提升遮挡优先级，后方应用不能覆盖或压暗底栏。
- `ModelHitPlanes` 在平台 raycast 前应用 `ModelHitMask`：`ModelEdgeFade` 的渐隐带被矩形裁掉，管理呈现 `desktopAlpha` 低于阈值时整窗不建碰撞；遮挡视觉 `occlusion.alpha` 不撤销露出区域命中；渐隐窗口也不再作为高优先级遮挡源裁切后方窗口。裁剪只在归一化平面坐标做四次半平面切割，不逐像素查询，也不新增第二套命中状态。
- 菜单复用原有 `PREVIOUS_CONTEXT/NEXT_CONTEXT` 按钮：TILED 显示“工作区”，FOCUS 显示“任务”，删除无实际作用的“区域”文案。
- 回归：`ShellFoldLayoutTest` 三行接缝/pitch/眼点/插值、`ShellRowLanesTest`、`ShellTilingLayoutTest` 五行/空活动行/最大高度、`ShellTiledProjectionTest` 非活动行 Center、`ShellDesktopControllerTest` 空行/插入/行序/整理选择/两行切换、`ShellDesktopTest` 空行 commit、`ShellRowReuseTest` 多行可见、`ShellFrameSchedulerTest` 行取消/折叠动画、`ShellRegionReferenceTest` 最低可见行、`ShellCurvedViewportTest` foldPoint、`ModelHitMaskTest` 渐隐带矩形掩码。`:spatial-window-host:testDebugUnitTest` 全量通过；`:app:assembleDebug checkModuleBoundaries` 通过。Debug APK 96490141 字节，SHA-256 `4eb8eb06560e8ac59de4e23528b507db6a129e95075cb76233de98829599944e`，已保留数据 `--no-launch` 安装到 PB331XPGL6150029G。未启动应用、未注入输入或截图；真实折叠观感、接缝、快速切换、渐隐亮度、底栏遮挡与实体点击待用户手测。

## 2026-11-14 单工作区整理修复

> 更新：2026-11-14。本节记录当前代码职责与真实边界，不是设备通过声明。

可见间距与布局包络：`ShellFrameLayout.visibleHorizontalBounds` 由实际绘制的边线/角标轮廓求可见水平范围，两端加 `.002m` 光晕余量；`ShellTilingLayout.visibleEnvelope` 再并入正文、管理标题与该侧附件，列宽取“可见包络与声明跨度（`widthCells * CELL_M`）的较大者”。TILED 的 `ShellRect` 因此是可见布局包络，四角 `.08m` 命中预留不再计入可见留白；自由窗命中、近手容错与绘制不变，FOCUS 仍用 `ShellWindowFacts.envelopeOffsetX/Y`。`ShellTiledRowGeometry.bodyOffsets` 保存“包络中心减正文中心”，`reproject` 与 `foldMembers` 只读该缓存。

列间距求解：`ShellTilingLayout.arcs` 对每对相邻列求最小正向弧步长，判据为“沿中间切向的有序不互穿”加“固定阅读眼点下的观察间距（左右列居中与中点三种参考，水平角差×最近眼距 ≥ `GAP_M`）”；`.02m` 前向扫描取首个可行区间后二分到 `.0001m`，无解返回 `NO_FEASIBLE_LAYOUT` 与参与成员。折叠行不再假设距离单调，旧 `minEdgeDistance`/`segmentDistance` 路径已删除。名义 `4cm` 是可见外缘目标；不同曲率、附件与眼位的像素间隙只承诺尽量一致。

拖动目标：`ShellTiledDrop.Stack(column,index)` 与 `ShellTiledDrop.Swap(column)` 取代旧 `Move`。`ShellTiledDragTarget.destination` 接收 `arc/y`，按整行最近列中心选目标（不限制相邻列），外侧四分之一交换、中央与近侧组合，纵向 `.04m` 死区与 `.02m` 双向迟滞；判定基线是已提交计划，预览让位不反过来改变目标。`shellDropFeedback` 是灰占位与暂隐的唯一纯函数来源。

组合与呈现：`ShellDesktopCommand.StackTiledMember` 由 `ShellTilingLayout.stackHeights` 在两格步长上等高 water-fill，尽量用满容量；显式组合重新分配此前锁定的高度，容量不足明确拒绝，普通 `Move` 仍保留跨度。`ShellSceneController` 的 `DragFeedback`（previewId/被拖成员/灰占位/暂隐）取代 `dragGhost` 与 `previewMembers`；交换只给被拖落点灰面、其余真实窗让位；组合用既有 `RACK_PREVIEW` 角色暂隐目标列正文与外壳（退役绘制/命中/遮挡租约，不最小化、不停放、不退役 Surface），双方目标槽显示灰面，应用后灰面保留到事务 IDLE 才退役。`ShellTransitionCoordinator.pendingPlan` 让 Apply 后到发布前仍有唯一预览计划。

吸附与背景：`ShellDesktopDefaults.SNAP_CELLS=2`、`SNAP_STEP_M=.08` 只作用于用户编辑；`ShellSpanSnap` 是拖角释放与八个菜单按钮共用的合法候选集合，`CELL_M`、产品界限、默认列宽与行带高度不变。`ShellSnapGrid` 生成曲面横竖连续线（相位锚定工作参考、线宽 `.0015m`、采样 ≤`.04m`、16384 quad 预算），`ShellSnapSurface` 按几何键缓存基础/高亮两份 Mesh，`ShellGridHighlight.topM` 为正文顶边。

未验边界：本轮只做静态检查、Debug 构建与保留数据不启动安装；首次拖动让位、极窄/极宽间隙、首尾直接互换、满高组合、8cm 吸附与线网格光学均待用户手测，不以主机回归或安装提升 Gate。

## 2026-11-14 整理换位、拆列与单角吸附

> 更新：2026-11-14。本节记录当前代码职责与真实边界，不是设备通过声明。

拓扑命令：`ShellDesktopCommand.ReorderTiledMember(id, index)` 的 `index` 是移除本人后成员数组的插入缝，只移动 `ShellSlot`，不改高度、锁、共同宽或行焦点，原位置返回 `Unchanged`；`SplitTiledMember(id, before)` 保留原列稳定 ID 与宽度，把被拆成员放进新列（`before` 为右侧稳定列 ID，null 表示行末），并用 `ShellTilingLayout.stackHeights(facts, capacityLimit)` 让两侧重新填满容量，结果写 `heightLocked=true`。`heightCapacity` 仍按完整成员列表计算（含最小化成员的标题占用），分配只覆盖非最小化成员。整理菜单的“上移/下移/新列”改走这两个命令，通用 `Move` 的保尺寸语义不变。

拖放解析：`ShellTiledDrop` 增加 `Reorder(index)` 与 `Split(before)`。来源列可见包络内按“移除被拖成员后的正文中心”决定上下缝（`.02m` 死区 + 旧缝保持）；包络外先判左右外沿与相邻列之间的插缝（带宽 `.08m`，已选缝保持到 `.10m`），再按整行最近列中心判其它列。交换阈值为 `min(.10m, 目标可见宽×.10)`，`Swap` 保持到阈值−`.02m`、`Stack` 切 `Swap` 要阈值+`.02m`。纵向可操作范围取所属行 `fold.height/2+.10`。`shellDropFeedback(source, candidate, dragged, drop)` 按候选是否真的改变 `content size` 生成暂隐集合，尺寸未变的成员仍以真实正文让位。

尺寸手势：`ShellSpanAnchor` 是草稿位姿与局部网格原点的唯一来源（`anchorShift × startPose.scale`，旋转与缩放取手势起点），`ShellSpanDraft` 接收真实合法物理范围并夹在范围内。`ShellSpanSnap.candidates/nearest` 增加必填 `keepOriginal`：未编辑轴保留原跨度，编辑后只取偶数格，范围无偶数时保留唯一合法值。`SpanEdit` 记录 anchor、修订、edited 轴、搜索键与目标 preview；`updateSpanTarget` 在量化步长变化时选型并缓存，`endSpanEdit` 只提交已显示的那个 preview，取消/无变化/约束变化都清 preview 与草稿。

呈现：`ShellDesktopCardSpec.outlineOnly` 让整理落点只画圆角轮廓与左上角标签（标题订阅 `registry.windows`，第二行为真实目标像素），`shellDesktopDragGhostSpec(preview, id, pixelsPerMeter)` 用正文尺寸而非包络。`ShellSnapSurface.update(..., resizeGrid)` 在缩放手势中把 root 换成固定对角的平面网格（`ShellSnapGrid.lines` + 平面 `ShellRowFold`），范围在开始时冻结，缩放卡以 `reducedMotion` 立即到离散位置。

未验边界：本轮只做静态编译、Debug 构建与保留数据不启动安装；新增的换位/拆列/单角吸附/线框标题回归未执行，全部手感项待用户手测。

## 2026-11-14 主线供给整合

主线`6297701`的Wine独立能力、osu!/融合版供给、非补丁制品策略和L1/Wayland背压修订并入Shell底座。`RemoteEnvironment`保留主线的`assetPath`、`storageKey`、共享传输队列和Wine版本解释，同时保留下载诊断；补丁下载显式启用`verifyDigest`，其它制品沿用主线默认合同。

工作台保留窗口、桌面和环境三个页面，窗口标题读取原有窗口注册表。

本轮本地验证覆盖窗口652、下载29、包管理78、环境98、目录88及额外能力2项；包管理/环境旧摘要合同、组合夹具和拆列边界的失败项修订后仅定向复跑。拆分接收带在来源列外沿的部分优先于同列重排，中央区仍保持纵向重排；Debug构建、JNI与模块边界通过，最终APK保留数据不启动安装，设备运行未验证。具体版本及证据边界见[主线整合交付](../../../evidence/desktop/workspaces.md#shell整理用户反馈与主线整合交付)。

---

[上一节：整理、底栏与曲面几何](interaction.md) · [下一节：验收映射、资料与快捷键](coverage.md)
