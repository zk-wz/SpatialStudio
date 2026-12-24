# 沉浸窗口组件与缩放呈现

[空间布局与窗口](README.md)

> 更新：2026-11-04；P6-039、P6-051～P6-056；SDK BOM 6.1.9、Android API 36。Shell 的逻辑/呈现分层见[实施映射](../../design/desktop/implementation/README.md)，本页维护保留的业务组件、GPU 首帧和输入协议；实际版本与覆盖范围见[设备分册](../../evidence/README.md)。

## 模式适配入口

|入口|Shared|Full 与边界|
|---|---|---|
|工作区窗口|原 Planar 容器|ModelWindow、稳定 WindowId、独立 GPU 内容与 Frame|
|WorkspaceAugment|SDK Augment|归一化 anchor/alignment、DpOffset3D、Rotation3D、父尺寸适配；挂所属模型|
|WorkspaceTabBar|SDK TabBar|同一 item DSL、图标/文字和公开度量；固定依附父窗，不宣称 followViewpoints 完整等价|
|WorkspaceToolbar / Subwindow|SDK 组件|原 RowScope、侧向、尺寸、偏移与通用显隐；不创建源系统窗|
|WorkspaceAlertDialog|SDK BasicAlertDialog|所属模型前的模态面板与输入门控，不加全场透明阻挡盒|
|WorkspaceSpatialPopup|SDK SpatialPopup|真实源坐标、PopupPositionProvider、裁界、最小尺寸及嵌套父 key|
|WorkspaceSnackbarHost / Duration|原 SDK 状态与时长|串行队列、取消/超时/操作回执；独立可读时长，不读私有字段|
|ModelToast|模型反馈|同一附属注册与退出机制，不取消业务任务|

文件管理、媒体、翻译、图片和应用中心复用原内容及业务控制器。Full 不创建 PICO 源窗口再转发点击，不改变目录、安装或 Linux 会话。截图与候选入口已有适配不等于完整截图/IME 业务验收。

应用中心底部消息以事务或启动请求为展示身份，进度、阶段、检查状态和终态只更新当前消息内容，不通过dismiss/show重新入队；后台任务与展示计时独立，包事务终态和启动结果继续按各自计时收起。Full消息使用父窗Bottom与自身BottomCenter对齐、向内16dp的既有placement，按实时窗口及消息尺寸留在窗口内底部；不能复用位于窗外的BOTTOM工具栏锚点。定位及交付见[进度提示原位更新](../../evidence/distribution/repositories.md#应用中心安装进度提示原位更新)，实际Shared/Full动态结果不由静态修订代替。

## 附属面板契约

窗口持有内容几何，源面板持有 LayoutCoordinates 和实际像素尺寸。popup 锚点用 localBoundingBoxOf 转到真正源面板，不以 Stage 根代替；未测量先停用。Augment 先在父物理矩形按 anchor/alignment 求位置，再把 dp 偏移按对应密度转像素和米；旋转使用公开 toQuaternion，保留 pivot。嵌套面板不能假设原点就是主窗原点。

WorkspacePanelMotion 保留现有 180ms 进入、120ms 退出、92% 初始缩放和 12dp 位移策略；它不拥有 Shell 窗口世界位姿。退出保留内容直到动画结束，逻辑模态立即退役。相同 key 重开拒绝旧退出回调，父退出清子项；稳定 registry/window/调用位置决定生命周期，ModelPanelPresentation 原位更新尺寸、锚点和模态属性，不重建内容、嵌套关系或动画进度。

Host 源 SDK 附件保留布局和局部二维输入，实际 Stage 命中由独立可见 GPU 叶的 collider 差集决定；不能重新启用已停用代理碰撞。点外关闭保留祖先关系，空环境全局点外未证明，不加全场透明输入层。透明度为零或未测量的条目不参与命中；父根销毁前先解除附件。

翻译独立工具是原会话的所有权移交，不是正文副本。真实测量先将像素尺寸转本地米再转换端点，首次显示前设置尺寸、位姿与归属；当时版本的 Flex/Detached/Anchored 与 Fixed 回附现已撤销；当前独立窗不保留源窗归属，见[Shell 附件契约](../../design/desktop/implementation/engine.md#工具附件)。

## 缩放事务

|阶段|正文|几何与资源|
|---|---|---|
|正常|可见且可交互|实际 buffer/contentGeometry 对应，逻辑/空间与明确的 Host 栅格比例一致|
|按住任一有效角|约 120ms 渐隐并暂停正文输入|固定对角点，逐帧更新单层半透明预览，不连续分配 GPU 目标或请求 Guest resize|
|持续预览|隐藏，保留业务组合|只保留最新几何；Frame 与单一捕获继续有效|
|松手/取消|等待最终内容；取消回原尺寸|松手一次最终尺寸提交；未变复用有效帧|
|等待内容|保留预览底板|Linux 等真实 configure 对应 commit；Host 等正文实际尺寸/revision/ticket 关联的硬件 commit|
|恢复|约 180ms 渐显，完成后恢复输入|当前有效目标替换旧目标；生产端退役且新帧到达后延迟两显示帧释放|
|长时间无帧|不显示空纹理或伪造成功|8 秒 FAILED，保留预览和诊断；同一有效迟到帧仍能恢复，最小化暂停计时|

Linux 首帧同时核对 Surface handle/presentation revision 与 resize configure 序号；Surface 出现、ack 或复制旧 buffer 都不足以解除等待。Host 手势期保持旧正文 buffer 和组合，释放后按最终栅格布局；AttachmentPanel 业务 key 稳定，使用自适应尺寸和真实 dp 声明，不按尺寸重建业务。

Host GraphicsLayer 记录实际正文，再由独立 HardwareRenderer 提交 GPU Surface；回调关联真实 draw 尺寸、revision 和 ticket，不比较 Stage 根尺寸，不用 CPU 位图。透明预览无 collider、最高约 58% alpha，不是真毛玻璃。正文恢复前物理矩形、实际栅格与输入映射必须一致；不要求逻辑像素与栅格逐字节相同，也不按应用加固定偏移。

## Host像素预算与密度

ModelWindow 将逻辑/空间 geometry 与实际 contentGeometry 分离，按 Stage viewport 和 SDK 2048dp 上限等比约束栅格；正文及附件同步 LocalDensity/fontScale，并校正像素取整带来的物理宽高微差。popup 和 dp 偏移消费对应源密度，不改变 Linux GPU buffer 或播放器解码目标。

既有 2026-11-02 定向证据包含 2400×1520→2273×1440、3000×2000→2160×1440、2200×1300→2200×1300，正文初始化保持 1；这些是对应旧版的像素预算依据，不自动证明本轮四角或全部业务通过。原记录见[拖动与缩放修订](../../evidence/pointer/resize-2.md#full-stage拖动随动与缩放透明修订)。

## 拖动与指针平面

四边和胶囊柄移动、四角缩放由 ShellWindowFrame 管理，视觉与热区分开；正文内部没有大透明移动平面。角缩放使用按下时的延展平面和固定对角点，普通移动保留成熟 ModelSpatialDrag、距离适配与释放惯性；不继续使用已移除的旧鼠标/弹簧实现。

鼠标按最新真实绝对点随显示帧采样，空间手势保留 SDK 角向与独立径向语义；按下后不跨窗口重定向或补发 Guest Down。系统指针隐藏由原路径管理，无碰撞自有箭头显示同一射线交点；终态、失焦、最小化、暂停和移除统一释放。布局 tween 与直接操作分开，任何中途接管从当前显示 SRT 开始。

可见 Frame 采用细边、默认隐藏角标和紧凑中性胶囊，Hover 使用实际 native ray 命中结果；纯视觉反馈不开 collider。当前手感、空间光学尺寸、真实眼手/近远手和跟踪中断仍须相应设备交互证据，不以源码或接口注入推定。

## GPU轮廓羽化与Host独立显示链

来源 family 的可见轮廓通过 GPU 扩边和纵横模糊共享采样，完整透视映射到正文、面板及 Frame；保留既有[轮廓协议](../graphics/full-stage-contour-feather.md)。Host 内容通过 GraphicsLayer→HardwareRenderer→SurfaceRenderTexture→Stage VideoMaterial，SDK 附件承担布局和已选定目标的二维输入；不恢复 internal ignoreFeathering 或旧代理命中。

最高 family 的 depthTest 策略覆盖正文和所有所属叶，新目标继承当前 focus。排序共用 viewer，直接子叶以根 SRT 换算，panel 顺序只在成员或 order 变化时重建。Host 保留 currentRoot 供真实 TextureView 自主更新，直到匹配提交后释放被替代根；尺寸旧目标两帧退役。提交回调只有一次主线程跳转，不提前发布就绪，相关归属风险继续按[帧管线](../graphics/frames/README.md)维护。

ModelHitPlanes 缓存几何/实例/可见性及 owner 世界基底；共同透视投影确定分离才跳过精确差集。维持原 viewer、平面、像素签名精度和真实错误/重试，不用扩大 AABB、降低频率或禁止碰撞掩盖性能。纯 `ss.*` 标记只记录阶段，Debug PixelCopy 只用于已经提交 GPU 输出的取证，不参与生产呈现。

## 原生参考与验证范围

应用自行实现渐隐、预览和非线性布局，不提高 Android/PICO 权限，不调用系统白名单私有接口，不宣称逐帧复刻系统浏览器或房间锚点。当前 120/180ms 内容显隐与 280ms 布局参数可分别调校。

本轮使用 Windows ADB、保留数据的 Debug 安装与已授权定向检查；状态/resize 走真实模型事务，frame-hits 走实际 Stage physics，GPU 截图读取已提交输出。它们分别证明逻辑、内容、碰撞或二维界面，不等于物理手势或完整光学合成。最终证据见[设备记录](../../evidence/README.md)，未覆盖项保持开放。

## 当前交付与剩余验收

Shell 组、布局、任务架、Frame、输入租期与工具策略均有真实实现，主机及设备结果按[专项 TODO](../../work/desktop.md)逐项维护。已验证的像素预算和内容路径不替代最终近远手/眼手、IME、系统恢复、交叉遮挡双眼效果、全应用或 Release 验收；中途不反复要求用户目视，集中交付最后不能自动证明的项目。

## 资料

公开 [Augment](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_空间窗口类_augment.md)、[坐标转换](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间数学_坐标空间转换.md)、[视线追踪](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_追踪_视线追踪.md)及[中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)用于接口语义，真实固件行为以对应版本证据为准。操作见[Spatial Shell 使用](../../guides/desktop/SPATIAL-SHELL.md)。

