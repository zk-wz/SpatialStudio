# Full Stage渲染对照窗口

当前入口随Debug APK提供，在Full常驻控制面板点击“Host 对照”或“Linux 对照”分别打开；两个Demo不出现在应用中心、搜索或分类中。Release不提供这些控制按钮或自动打开。Linux版本由APK本轮交叉编译产物提供，实际启动使用已配置Linux环境、单PRoot与单Smithay，不自动初始化或升级环境。

| 应用 | 显示路径 | 使用 |
|---|---|---|
| Host 渲染对照 | 与首页相同的ModelHostedSurface、GraphicsLayer与Host GPU输出 | 比较首页同类渲染和控件反馈 |
| Linux GPU 渲染对照 | 真实Wayland EGL/GLES，既有Zink→Turnip及宿主GPU窗口输出 | 比较普通Linux窗口路径 |

用户启动Debug并进入沉浸后，等待首页真实就绪及切换结束，应用依次打开，每次间隔2.5秒；实际映射后尝试分别摆放在当前视野左、右侧，不持续跟随头部。两窗可用普通拖动柄移动、最小化和关闭；关闭后本次Stage不立即重开，退出再进入会重新安排。控制面板重复点击已有窗口会恢复它；同类窗口正在打开时按钮暂时禁用，防止重复启动。Linux环境未准备时显示提示，需用户先完成原有准备流程。

两版使用960×640逻辑场景，窗口变化时按宽高映射到同一逻辑坐标；扫描线单速4秒一轮，光点按相同正弦轨迹移动，下方13根条形起伏。Host使用原Compose Canvas和SDK按钮，Linux使用GPU shader及固定文字网格；字体、圆角、工具包和绝对GPU负载不等同，不能把主观比较当作定量benchmark或实测FPS。

| 按钮 | 行为 |
|---|---|
| PULSE | 播放约650ms扩散圆环，可连续触发 |
| PAUSE / PLAY | 暂停/继续主运动，鼠标悬停和按压仍可反馈 |
| SPEED 1X / SPEED 2X | 在单速和双速间切换 |

鼠标停留时观察按钮持续高亮，按住/释放时观察反馈；可先暂停主运动，只比较按钮反馈。随后分别拖动窗口、形成遮挡并切换焦点，观察羽化生成/消失与动画是否连续。比较不同修改时保持速度、窗口大小、位置、场景和可见窗口数量一致，避免将负载变化误认作优化收益。

安装流程只部署，不启动应用或窗口。当前交付与已验证范围见[Phase 6分册](../research/device-validation-phase6.md#full-stage两类动画对照应用静态交付)；后续说“优化full stage的渲染策略”时从[专项TODO](../progress/phases/phase-6-rendering.md)继续，原渲染分析见[链路与边界](../research/full-stage-frame-pipeline.md)。
