# Full Stage 优先点击与 Host 图层修订

[输入与手势](README.md)

日期：2026-11-03。范围为 P6-039，SDK BOM 6.1.9 / SpatialUI 1.2.5；依据为用户反馈、项目源码、匹配 SDK 和已有固件的静态分析及官方接口说明。没有启动应用、设备取证或运行测试，本文不构成故障复验通过记录。

## 用户反馈与静态定位

用户反馈：优先窗口的重叠部分可见但点击落到物理前方窗口；播放器容易没有局部羽化并在大遮挡时整窗消失；文件管理菜单及播放器附属面板与正文重叠时被正文盖住；常驻窗口恢复管理面板变黑。前版安装后用户再次确认：视觉在前而物理在后的 A 仍会点中并聚焦 B，优先点击修订未通过用户复验；本版继续修订实际入口，其他问题未获新增结果，不因编译或安装成功改标已解决。

显示和输入此前有两个排序来源：独立 Stage VideoMaterial 显示可受主体优先级及羽化影响，SDK AttachmentPanel 的原始碰撞仍按物理关系选取，Linux 的旧重投影只覆盖部分已聚焦 Linux 正文；这不足以维持 Host、Linux 与附属 UI 的一致点击归属。SDK 6.1.9 的公开 InteractableComponent、CollisionComponent 没有可直接使用的点击优先级字段。

Host GPU 公共路径还存在确定的生命周期错误：HardwareRenderer.setContentRoot(node) 后在同一帧 commit 立即 discardDisplayList，renderer 却继续持有这份 root。Android 明确说明后续 RenderNode 修改会在下一帧同步；帧提交不是清空当前根的释放边界。后续视频或 hover 重绘可能因此提交空根，静止面板也可能停在空输出。这与黑屏、消失现象相符，尚未运行确认其为唯一原因。依据见 [HardwareRenderer](https://developer.android.com/reference/android/graphics/HardwareRenderer#setContentRoot(android.graphics.RenderNode))。

Full Stage 播放器实际由 HostedModelContent.HostedMediaState 承载，使用 TextureView 和独立解码 Surface，onSurfaceTextureUpdated 原先为空。PICO AndroidView 使用带空间扩展的原生图层；普通 AndroidView 失效不足以静态保证外围 drawWithContent 会重新向另一 HardwareRenderer 提交，也不能假设 PICO GraphicsLayer 的外层 alpha/DstOut 覆盖全部视频图层。问题应按 GPU 生产者与最终合成链修订，不按应用名或窗口标题特判。

## 原生命中与真实输入流

用户对 a7ab40f51e80ee1043f0c7080532b302f2d1e3c176626bde3e7fd92594e14886 的反馈是点击选择 A，但系统鼠标仍在前方 B 平面。当前要求和实现改为[原生命中平面](full-stage-native-hit-plane.md)：低优先级面在覆盖区域扣除真实碰撞几何，鼠标悬停就应落到 A；旧 ModelPriorityInput、跨窗口选目标和聚焦回调拦截已移除。

Host 代理停用旧原生命中但保留 Compose 业务、测量和 GPU 记录，逻辑显隐由 panelVisibility 单独维护。ModelUiInput 只把实际原生命中实体的事件交给其自己的 UI，保持普通捕获及二维组件输入；Linux 继续走原 sink。输入几何、缓存预算、SDK/固件依据和本版手测边界集中在上述记录，不把编译或安装等同于鼠标平面已验证。

## 公共 GPU 输出与同组层序

原Compose宿主中的业务GraphicsLayer只记录真实正文，不在该层施加羽化或整体 alpha。最终普通硬件 Canvas 显式透明清底，需要羽化或整体透明度时在 saveLayer 内回放原始 UI，再执行 DstOut，最后由同一离屏层处理整体透明度；无效果且完全不透明时直接回放，不增加该离屏层；Compose、AndroidView 和视频均送入同一最终 RGBA 输出。TextureView 声明非 opaque，真实帧更新通过通用 LocalModelHostFrameRequest 使所属源绘制失效；不重复解码，不读回 Bitmap，不按显示尺寸重配解码缓冲。

当前renderer根保留至后继root提交或renderer销毁，被合并但未提交的待帧才立即清理，异常不清空仍被使用的根。硬件请求重绘或丢帧时使所属捕获失效；恢复原单Host工作队列及尺寸旧目标两帧退役。新增UI源/帧提交链路引起透明反馈后已撤回，当前显示恢复和未验性能边界见[帧管线](../graphics/frames/README.md)，不以GPU提交成功代替最终像素可见。

VideoComponent实际显示叶使用公开SortAsUIElementComponent。当前普通与置顶共享统一投影槽，普通层带内保留真实远近及聚焦羽化，置顶默认在前并具有明确的近距离例外；正文、控件、附件及实时视觉过渡叶共同注册，具体以[统一层序](../workspace/full-stage-window-stacking.md)为准。全部主体关闭depthTest，环境参考最大实际/虚拟排序距离，同帧同步，见[环境层序](../environment/full-stage-environment-layering.md)。

官方明确该组件支持 VideoComponent/VideoPlayerComponent，正偏置使对象后绘制且更靠前；见[实体与二维 UI 排序](https://developer.picoxr.com/document/spatial-sdk/3d-entity-2d-ui-sort/)。没有给 VideoComponent 添加只覆盖 Model/Particle 的 DrawOrderGroupComponent 冒充修复；匹配普通固件的 DrawOrderGroupSortingSystem 遍历也未包含 Video 查询。

## 常驻管理面板

常驻窗口恢复列表使用独立 workspace-recovery ModelWindow 主体，与可关闭的首页 workspace-management 区分；复用普通移动柄、距离/惯性、优先级及整组羽化，初始位于眼睛高度、首页左侧，并保存已放定位置。固定内容尺寸，不提供缩放、关闭或最小化按钮，Scene 与 ModelWindow 的入口同时禁止关闭和最小化，不列入应用恢复清单自身。首页、应用中心入口和原窗口恢复功能保留。

## 交付与手动验证

交付流程为静态检查、Debug 编译打包、保留数据安装并交用户手动启动；安装使用 ./scripts/install-linux.sh --configuration Debug --no-launch，不执行动态测试。最终构建、安装及摘要记录在[设备记录](../../evidence/pointer/hit.md#full-stage原生命中平面静态修订)。

用户手动检查：聚焦被挡住的 Host/Linux 窗口后，在重叠区点击、右键、滚动及按住跨窗都投递到所见目标；文件管理右键菜单和播放器弹出面板与父窗重叠时显示及点击正确；播放器暂停/播放、大小遮挡及缩放释放后仍显示正确羽化和视频；常驻管理面板静止后不黑屏、可用移动柄拖动且无关闭/最小化入口；普通鼠标与手势拖缩、文本输入及首页恢复不受影响。实际像素、输入体验、GPU 耗时、内存及热预算均未证明。

