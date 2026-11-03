# 沉浸窗口组件与缩放呈现

> 更新：2026-11-02；P6-039；BOM 6.1.9、PICO OS 6.2.0、Android 16/API 36；授权内定向动态已结束，用户现已停止测试；后续仅静态分析与静态检查，头显体验交用户手测。

## 目标与已知问题

2026-11-03，用户报告遮挡后移动窗口严重卡顿，要求整窗面积透明/视线遮挡局部羽化两类行为，以及窗口和Augment共用关系注册。已按用户允许近似的要求实施5Hz关系评估、整窗渐隐与宽软圆，统一组件family及父子排除，移除凸碰撞重建并复用内容FBO；静态依据与近似边界见[固件依据](full-stage-native-occlusion.md)，此前拖缩检查不证明遮挡性能或原生等价。

用户确认移动轨迹接近原生，并要求停止惯性、Host缩放显隐/恢复、终端角标、薄平面热区及Full导航/分类动效。本轮保留原移动响应，适配Host的真实绘制层与像素预算，业务正文保持稳定；缩放将连续几何预览与实际内容尺寸提交分开。保留Shared默认、单PRoot/Smithay、GPU主路径、原两步点击映射及仅可见交互叶节点命中。

原实现每隔约60ms尝试销毁/重建SurfaceRenderTexture、Surface、视频材质和mesh，且下一次尺寸依赖前一目标首帧回调。静态代码足以确认反复分配与等待构成卡顿风险；用户报告的全部光学现象尚未由Agent复现，不把该机制推断写成唯一运行根因。

## 模式适配入口

| 入口 | Shared实现 | Full实现与边界 |
|---|---|---|
| 工作区窗口 | 既有Planar容器 | ModelWindow直接持有Linux GPU目标或原生Host附着面板，稳定WindowId及独立操作/焦点 |
| WorkspaceAugment | 调用SDK Augment | 沿用归一化anchor/alignment、DpOffset3D、Rotation3D及Adaptive/匹配父宽高；挂在所属模型，入退场及隐藏命中由统一注册表管理 |
| WorkspaceTabBar | 调用SDK TabBar | 同一个TabBarScope.item DSL、原图标/文字/选中项、公开TabBarDefaults度量及独立浮动面板；Full固定依附父窗，不能将followViewpoints描述为系统窗口模式的完整等价实现 |
| WorkspaceToolbar | 调用SDK Toolbar | 底部附属工具条、内容RowScope、圆角及通用显隐动效；目前提供当前基本单段调用方式 |
| WorkspaceSubwindow | 调用SDK Subwindow | 左/右及RTL默认侧、360dp宽与父窗内容高度、间隔/偏移/旋转及通用动效 |
| WorkspaceAlertDialog | 调用SDK BasicAlertDialog | 父窗前方的模态附着面板、正常dismiss及统一入退场；不加全场透明遮挡盒 |
| WorkspaceSpatialPopup | 调用SDK SpatialPopup | 沿用PopupPositionProvider、真实源面板坐标、裁界及最小尺寸；嵌套弹层有父key，关闭/退场按所有权收敛 |
| WorkspaceSnackbarHost | 代理SDK当前SnackbarHostState | 自有串行队列、取消/超时/操作回执，提示依附调用窗；消息和正文只保留内存，不记录日志 |
| WorkspaceSnackbarDuration | 默认值代理SDK Default，自定义映射custom | 自有可读时长契约，Full默认4秒；SDK Duration无公开读取接口，不解析toString或私有字段 |
| ModelToast | 模型短暂提示 | 使用相同附属注册表和退场，不取消应用后台任务 |

Shared业务保留系统容器专属的生命周期及复杂交互；Full分支不得创建源PICO窗口再转发点击。应用入口、安装和事务仍走原应用中心。首次迁移通过替换组件导入和局部上下文完成，不引入第二套目录或运行会话。截图/候选气泡的调用入口已适配，不代表整个截图工具或输入法业务在Full已完成验收。

## 附属面板契约

父窗口持有窗口几何；源附着面板持有自己的LayoutCoordinates及实际像素尺寸。Popup锚点以localBoundingBoxOf换算到该源面板，禁止使用Stage根坐标代替；源未就绪时停用弹层。Augment先按父窗物理矩形与归一化对齐求位置，再按本应用像素密度应用dp偏移；Rotation3D通过SDK公开toQuaternion转换，保留旋转pivot。PopupPositionProvider仍在源面板像素空间计算，再通过SDK公开Entity转换进入所属窗口根，嵌套面板不能假设其原点就是主窗原点。

WorkspacePanelMotion统一提供进入/退出时长、初始缩放及轻微位移，默认进入180ms、退出120ms；显隐alpha独立限幅，缩放/位移使用轻阻尼进入响应，初始缩放92%、滑动12dp。Shared保留SDK spatialHoverEffect；Full离屏面板从实际命中叶的局部鼠标位置驱动可录制反馈，顶部导航按原生TopFront/TopCenter/-88dp定位、固定88dp画布内48→72dp裁剪与alpha展开，不通过逐帧尺寸变化替代；具体原生颜色、延迟/曲线和未验边界见[导航对照](full-stage-native-tabbar.md)。dp位移先按源密度转像素再换算物理尺寸。退场内容保留到动画结束，逻辑模态立即退役；相同key重新打开时旧退出不能移除新实例。父弹层退出时同时退役其子弹层。注册条目的生命周期按稳定registry、窗口与调用位置管理，不以父窗几何上下文或展示配置为key。锚点、宽度、偏移、旋转、Popup位置器及模态属性通过ModelPanelPresentation原位更新，保留内容、动画进度与嵌套弹层；更新为模态时只清理一次旧编辑焦点，不重新发布面板。透明度为0时实体停用，未测量完成的面板不参与命中；没有常驻大透明父盒。

原生面板保留SDK输入所有权，不重设CollisionComponent/InteractableComponent，不合成向另一个PICO窗口的点击。父内容和其它可见面板上的按下可驱动点外关闭，并保留嵌套弹层祖先关系；空环境的全局点外事件未证明，不通过透明全场输入层模拟。

## 缩放事务

| 阶段 | 正文 | 窗口几何与资源 |
|---|---|---|
| 正常 | 可见且可交互 | 实际buffer与contentGeometry一致；空间几何与逻辑geometry对应，Host可按明确的栅格/密度变换渲染 |
| 按住下角 | 从当前alpha在120ms内平滑渐隐，正文暂停点击 | 每显示帧应用最新目标，仅更新单层半透明圆角预览与操作几何；不连续请求Guest resize或分配GPU目标 |
| 持续预览 | 正文隐藏 | 原上方对角锚点固定，句柄/角标继续存在；只保留最新目标 |
| 松手/取消 | 保持隐藏；取消回原尺寸 | 松手只提交一次最终内容尺寸；未改变尺寸时复用原有效帧，不额外分配 |
| 等待内容 | 可见底板保留 | Linux保留旧目标直到新目标真实内容帧；Host在实际正文draw中记录内容后关联所在ViewRoot的硬件帧提交，校验revision、手势ticket及目标像素尺寸；不使用根View尺寸推断正文尺寸，也不以无正文关联的根帧恢复 |
| 恢复 | 180ms平滑渐显；完成后恢复点击 | 新目标替换旧目标；旧生产端退役且新帧到达后延后两个显示帧释放旧资源 |
| 长时间无帧 | 不伪造成功、不露出空纹理 | 8秒标记FAILED，保留底板及窗口列表状态；同一有效目标的迟到帧仍可恢复，最小化暂停计时 |

Linux首帧既要匹配当前Surface handle/presentation revision，也要确认实际内容commit已应用当前resize configure序号。单纯Surface出现、收到ack或旧buffer被复制到新目标均不足以解除等待。该门控复用原有ResizeFeedback判断，不新增日志解析、固定延时成功或跨窗口猜测。

Host原生正文在手势期间保持旧buffer尺寸与组合状态，松手才按最终像素尺寸重新布局。SDK6.1.9的AttachmentPanel按key缓存构造尺寸；正文面板使用自适应尺寸并从Compose声明实际像素对应的dp尺寸，不依赖重复传size更新。Host边界限制到SDK的2048dp上限，避免等待SDK不可能提交的尺寸。Host用GraphicsLayer.record持续记录真实正文，再按alpha回放以覆盖Compose与AndroidView/TextureView；代理实体opacity不能代表原生面板显隐。移除零尺寸sentinel，回调关联实际draw尺寸、revision及手势ticket并使非零渲染根失效，关闭时注销。固件V2 ViewLink与Stage共用ViewRoot，legacy ViewAttachment可有独立窗口；只接受当前正文记录后的根硬件帧，不读取CPU位图。正文Attachment key与业务组合稳定，不按最终尺寸替换面板。Host与Linux均只使用同一层无碰撞模型底板，双面透明材质显示灰色外形，底板透明度随正文消退互补渐入，最高58%；尚无真实毛玻璃模糊。正文碰撞在缩放期移除，恢复后按当前真实尺寸恢复稳定矩形；SDK原生附着面板的输入组件不覆盖。

模型初始尺寸、真实buffer尺寸与输入几何分别有明确所有者；正文不可交互期间可以只改变预览几何，恢复前必须使最终逻辑尺寸、物理矩形、实际栅格及输入变换对应一致，不要求Host逻辑像素与栅格像素逐字节同尺寸。实际点击仍保留完整View位置再做平面逆变换；没有固定偏移或按应用补偿。

## Host像素预算与密度

真实设备的未适配首页目标2400×1520，但Host正文受根测量约束只能绘制2400×1440；此时保持等待会阻断恢复。ModelWindow保留逻辑/空间geometry，由实际Stage viewport与SDK上限确定等比栅格系数，contentGeometry记录实际像素及精确物理宽高。正文与附属面板同步LocalDensity和fontScale，SDK挂载以实际像素拟合物理矩形，并校正像素取整造成的纵横微差；Popup/源坐标及dp偏移消费对应栅格和密度，不按应用名称特判。

已验证初始2400×1520→2273×1440、放大3000×2000→2160×1440及还原2200×1300→2200×1300；正文初始化次数始终1，实际尺寸帧后恢复点击。较大Host窗口的可用栅格受系统2D层预算约束，空间尺寸和UI逻辑布局仍按请求变化；头显清晰度和空间观感未验收。此适配不重配播放器解码buffer，不改变Linux的GPU纹理主路径；Debug显式记录层截图才发生GPU读回，产品呈现不使用CPU位图。

## 拖动与指针平面

位置拖动分离输入目标和显示位姿，每显示帧对位置lerp、旋转Quat.slerp；55ms响应参数属于本项目调校，未恢复系统默认参数，不称完整复刻。指针停止超过25ms或松手时，显示速度进入欠阻尼弹簧（频率20rad/s、阻尼比0.55），短距离越过目标后收敛；不继续外推输入目标，重新移动立即回到原随动路径。最终停止后不持续跟随头显；下角缩放不增加轨迹平滑。原生静态依据与边界见[固件拖动分析](full-stage-native-motion.md)。

鼠标位置拖动根据按下时的观察半径和绝对射线方向作球面旋转，显示惯性投回同一球面；仅缩放手势保留按下时的延展平面，不将切平面位移累加到转动窗口。手势期间保留原控制对象并暂停正文指针转发，跨窗hover不能合成新的Guest按下；Stage通过PointerIcon.TYPE_NULL隐藏系统指针，用无碰撞箭头显示同一射线在当前显示窗口平面的交点；松手、取消、后台、最小化及销毁清理并恢复系统指针。没有扩展全场透明碰撞盒；原生SDK面板碰撞仍由SDK管理。系统指针能否在目标固件完全隐藏、捕获跨面板是否持续、指针视觉尺寸与原生手感均待用户头显确认。

角标L形图案由同一个视觉组持有，64×64mm、厚1mm的局部透明碰撞平面包裹约38mm图形；热区不随视觉缩放，鼠标靠近时图形和拖动柄平滑放大至112%。首帧/目标切换只限制操作准备，不再让可缩放窗口的角标消失；新GPU目标首帧到达时重新布局，固定窗口仍尊重真实min/max。

## 原生参考与验证范围

用户提供原生浏览器缩放时渐隐/渐显及系统白名单的信息；本轮未独立证明白名单内部实现。Full Stage不会提高Android/PICO系统权限，本方案在自有渲染与面板生命周期中实现相近效果，不调用未公开白名单接口。用户已明确原生保留半透明或毛玻璃底板；当前半透明方案及原生曲线和时长仍待目视确认，当前120/180ms为可替换的自有策略，不宣称逐帧复刻系统浏览器。

停止前6项缩放状态机、7项面板生命周期及4项拖动定向JVM已通过；覆盖快速松手、迟到帧、超时不冒充成功、最小化暂停、动画中反向操作、退出模态、相同key重开、嵌套归属及展示配置原位更新。Debug构建、模块边界及新增沉浸UI样式检查通过；最终安装及动态结果按[Phase 6分册](device-validation-phase6.md#full-stage拖动随动与缩放透明修订)记录，不将这些检查当成头显体验通过。

此前Host专项因错误比较Stage根尺寸而超时；本轮已确认实际正文像素预算并完成首页、文件管理器及播放器的定向显隐与恢复交互检查。Debug的model_workspace_state返回窗口ID、尺寸、phase、alpha、GPU目标分配数及正文初始化/实际帧等诊断计数，model_workspace_resize复用实际模型缩放事务；这些结果不能替代实体鼠标射线或最终光学体验。用户现已停止动态测试，不继续复验。

## 当前交付与剩余验收

| 要求 | 当前依据 | 尚未证明 |
|---|---|---|
| 恢复首页浮动图标文字导航 | ManagementTabBar继续使用原item内容；WorkspaceTabBar读取SDK公开度量并单独挂载 | 头显中的完整外观及不同视点体验，Full当前固定依附父窗 |
| 现用窗口组件提供近似调用入口 | 上述模式接口及业务导入已编译，Shared仍委托原SDK | 全部复杂业务、窗口flag和系统IME语义不能据此认定完全等价 |
| 附属层显隐与归属 | 独立动画参数、稳定key、嵌套归属和退出生命周期；父窗尺寸更新不重建条目 | 实体命中、空环境点外事件及最终动画观感 |
| 连续缩放避免反复分配 | ModelWindow只合并预览目标，松手一次提交尺寸；底板无碰撞，三个Host入口已完成定向恢复检查 | 实体拖角流畅性及Linux完整缩放回归 |
| 正文渐隐/渐显及保留外形 | 120/180ms状态机、单层半透明预览、目标实际内容帧门控 | 原生浏览器曲线匹配、真实毛玻璃模糊及最终无消失体验 |

最终版本已完成停止前授权的定向检查，范围以[设备分册](device-validation-phase6.md#full-stage拖动随动与缩放透明修订)为准；17项JVM、Debug构建及模块/样式通过，其中包含配置更新保留动画/嵌套归属与模态切换只清焦点一次的两项回归。用户现已停止动态测试，不追加主机或设备运行，P6-039仍保持进行中，不把局部结果写成全目标完成。当前半透明预览与动效均为应用自身实现，不获得系统白名单权限。

## 资料

SDK6.1官方中文[透明度](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_渲染_透明度.md)、[Augment](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_空间窗口类_augment.md)、[语料目录](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)已联网核对。公开接口及本机6.1知识线证明参数语义和可用性，不能替代目标OS6.2的实际效果验收。

当前[鼠标球面、投影遮挡及缩放预览修订](full-stage-orbit-projection.md)已替换物理相交门控：聚焦窗口前方的分离窗口也能成为羽化对象，圆覆盖整个截面；灰色预览在正文前方并关闭深度测试，frameReady不提前结束缩放预览。距离补偿为独立平方根近似，固件公式仍未恢复；上述实际效果待用户手测。

## GPU轮廓羽化与Host独立显示链

当前单圆已弃用，整组可见轮廓经GPU固定扩边和纵横模糊后共享采样。Host正文、附属面板及关闭/最小化真实离屏层通过集中SDK6.1.9 internal适配器屏蔽系统额外羽化，不能仅修改Entity代理；拖动柄/角标可见叶改用64×64 GPU Surface、碰撞和hover owner不变。急停删除欠阻尼弹簧，沿原响应单向追完显示差。实际显示、输入、FOV和性能待手测，参数与部署见[本轮记录](full-stage-contour-feather.md)。

## Host呈现与SDK输入分工

当前Host业务组合仍在原SDK AttachmentPanel中测量和接收选定主体的本地二维原始指针流，可见图像通过HardwareRenderer提交SurfaceRenderTexture，由独立Stage VideoMaterial显示；正文与全部所属面板共用主体depthTest策略。最高主体不再依赖ignoreFeathering控制深度，大小帧确认消费彩色Surface实际commit，尺寸旧目标两帧退役。8米限制及随显示帧/30帧更新结构见[当前说明](full-stage-eight-frame-host.md)，整幅UI、视频与输入效果待用户确认。

当前优先输入、Host最终Canvas合成及当前root保留、TextureView帧通知、附属面板层序和可移动常驻列表见[公共修订](full-stage-priority-input-host.md)。本版仍只进行静态检查、Debug构建和保留数据安装，运行效果交用户手动确认。

当前鼠标落点与点击所属平面的一致性由[原生命中平面](full-stage-native-hit-plane.md)维护；旧Host代理停用命中，窗口/附属叶复用真实碰撞差集，视觉羽化与业务GPU记录继续保留。本版实际行为及性能待用户手动确认。
