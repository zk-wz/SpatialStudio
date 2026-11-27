# Full Stage 原生命中平面与优先级

日期：2026-11-03。范围为 P6-039，SDK BOM 6.1.9 / SpatialUI 1.2.5；只做静态分析、代码修改、Debug 编译与保留数据安装，不启动应用或执行动态测试。

## 目标与用户证据

用户对前版 APK a7ab40f51e80ee1043f0c7080532b302f2d1e3c176626bde3e7fd92594e14886 的观察是：点击已能选中 A，但鼠标仍停在物理前方 B 的平面上。这证明点击改派没有满足要求。当前目标是悬停阶段的实际射线、系统鼠标落点与点击所属窗口一致；A 具有更高主体优先级时，B 在相应覆盖区域不参与原生命中。

## 静态接口结论

公开 CollisionComponent、InteractableComponent 和通用组件 JSON 没有找到可设置原生碰撞优先级的入口。实际固件存在内部 effective priority，但 SDK 构造/更新参数没有暴露它；本实现没有调用固件私有 ABI 或反射隐藏 Android 字段。

SpatialGraphicsLayerScope 的 isCollisionEnable 是对应层布尔开关，enableSpatialHittestProvider(false) 向最近的 consumer 传值，不能当作任意子树的区域碰撞遮罩。UiMask bitmap 走绘制资源路径，所查 ViewRegionItem.contains 只检查矩形及圆角，未发现其采样 bitmap alpha。因此不能用视觉羽化或根部一个布尔 Modifier 承诺指针穿透。

使用的公开机制是 [CollisionComponent](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-collision-component/index.html)、[ShapeResource](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs.resource/-shape-resource/index.html) 与 MeshModel / MeshResource：简单区域使用 box，剩余多边形使用 static mesh。SDK 的交互前提是 CollisionComponent 加 InteractableComponent，见[三维对象交互](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_交互_3d-物体的基础交互.md)。所有实体/资源绑定在主线程维护。

## 实际命中几何

ModelHitPlanes 为窗口主体、移动柄、缩放角、左右面板、菜单、关闭/最小化按钮及常驻列表注册实际 Stage 命中面，复用稳定 family 归属。主体按持久优先级比较，同主体按附属层序比较。低优先级接收面位于高优先级来源前方时，将来源在观察点投影到接收面的覆盖区域扣除；其余区域继续正常命中。高优先级来源本来就在前方时由原生最近命中自然选择。

计算使用二维半平面截面及凸多边形差集，不生成三维锥体。来源的世界平面逆基只捕获一次，成对计算使用 CPU 小向量运算，不逐对查询 SDK 变换。每次凸差集将不相交的外部片段留下，剩余内部继续裁剪；单个接收面最终只持有一份剩余网格。网格做成 1mm 薄闭合棱柱，保留正反向射线面；主体位姿、距离补偿和实际显示尺寸继续由原模型管理。

无覆盖时保留简单碰撞体，完整覆盖时移除该接收面的 CollisionComponent，部分覆盖才生成网格。移动柄的无遮挡命中保留原球体，并附加同尺寸 1mm 薄局部平面，使矩形投影热区有实际承接面；缩放角保留原局部薄平面及固定热区。部分覆盖的控制叶使用平面剩余区域，直接手势触碰手感仍需用户确认。

鼠标已选中或捕获的缩放角按自身可命中的热区参与同一差集。普通正文、正文鼠标余量与可缩放附属面板的正文按角标投影让位。角标的位置、薄碰撞厚度和按下入口保持，眼手模式沿原顺序。2026-11-22 核对官方中文 6.2 文档，仍用工程锁定的 SDK BOM 6.1.9 和现有 Stage 射线接口。[官方射线文档](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_物理_基于射线的物体命中检测.md)

## Host 原代理与输入归属

旧 AttachmentPanel 代理实体停用，其 ComposeView、测量、ViewModel、TextureView 与原业务组合保留。显示、羽化注册和生命周期使用独立 panelVisibility，独立 Stage VideoMaterial 的可见性不再读取故意停用的代理 enabled。原生内容链接已有父 enabled 向子 LinkPlaceholder 传播的静态证据；Java 适配层没有移除 View 或设置 GONE。最终 ViewRegion 命中缓存清除与持续 GPU 记录尚未运行验证，不能标作真机已通过。

Host 主体命中体位于实际 ModelWindow root 平面，附属面板的命中体位于其独立 Stage 可见叶上。ModelUiInput 只读取原生返回的实际命中实体 UUID，将事件交给该实体所属的真实 UI；它不比较窗口优先级、不选择另一窗口、不拦截 B 的聚焦回调，也不另画优先级鼠标。旧 ModelPriorityInput、源面板抢占 Modifier 和 Activity 指针归一化入口均已删除。

同一 UI 的按下至松开/取消保持捕获，手柄拖缩继续走 SDK 识别，Linux 继续走原 LinuxSurfaceSink。Host 到自身 ComposeView 的二维运输使用本地 deviceId=0，避开旧空间层 ID 限制，保留当前按钮/工具/轴和可用历史位置时间；固定版本的 getRuntimeDragData 只用于取得实际实体 UUID。控件双重分发由指针消费/捕获归属处理，不能改变已完成的原生射线结果。

## 开销与边界

几何、成员、优先级及观察点未变时不重建；观察点以 0.5mm、世界平面以 0.01mm、剩余边界以四分之一栅格像素抑制无意义重建。完整 box 的尺寸不变时，即使实体移动也复用 shape；完全覆盖没有网格；部分网格只在签名变化时创建。旧资源延后两个显示帧释放，没有 CPU 图像读回、逐像素输入遮罩、鼠标位置轮询或独立固定低频刷新任务。

成对截面判断随参与面数量平方增长，剩余片段数量取决于实际重叠布局；密集窗口或连续头部/窗口运动会触发 SDK static mesh 创建和物理网格处理，这部分在主线程，当前没有目标设备耗时、帧率或内存高水位证据。model_hit_geometry 失败记录限速并保留前一份已发布几何，不伪造成功；失败状态尚需用户提供结果才能定位。该区域表示基于 HMD 观察点，手势/控制器射线偏离该起点及球体边缘是待验边界。

## 交付与手动确认

本轮构建、安装和最终 APK 摘要见[Phase 6 分册](device-validation-phase6.md#full-stage原生命中平面静态修订)。没有授权或执行动态测试、截图、输入注入、Guest 初始化或 Android Release。

用户首先只需悬停确认：A 优先且位于 B 后方时，覆盖区域的系统鼠标应落在 A 的实际平面上；移出该区域后，B 的未覆盖部分仍可正常命中。随后确认点击、菜单、滚轮和按住操作与落点一致，首页/文件管理/播放器持续出图及视频更新正常，移动柄/角标和手势不受破坏，密集重叠移动没有明显卡顿。实际行为保持待用户复验。

## 2026-11-15 边缘鼠标浮离平面

用户报告：进入沉浸模式后，鼠标从窗口正文移到网格状边缘时向前浮起，脱离窗口平面。本轮未运行应用或自行复现；以下为源码确定事实及与反馈吻合的因果判断，不替代头显复验。

工程仍锁定Spatial BOM 6.1.9，项目未发现.pico-env.json；本轮没有使用全局知识语料或升级SDK。联网读取[中文llms索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)时索引已标为6.2，不能套用为6.1.9接口证据；[三维对象基础交互](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_交互_3d-物体的基础交互.md)说明碰撞边界与可见轮廓不同会造成触碰不贴合，仅作为通用机制参考。本轮只复用工程已有的碰撞注册API及默认值。

ShellWindowFrame原先把GRAB_DEPTH_M设为.08m，四边、四角及窗口拖动柄注册时均覆盖ModelHitPlanes默认.001m；区域拖动柄也共用该值。完整矩形由createBox构建，局部裁剪由±.0005m原型沿Z放大80倍，二者都以局部z=0为中心，因此前表面均为+.04m；正文则为+.0005m。即使边缘与正文的实体原点同在z=0，原生射线也先碰到凸出的盒面。边缘视觉另有+.004m的小偏移，与4cm碰撞凸起不是同一量级；本轮保留该绘制值。厚度还令斜射线的交点偏移，不能靠改二维鼠标坐标或重画指针修正真实命中。

修订：删除公共GRAB_DEPTH_M及窗口/区域两处厚度覆盖，全部平面控制沿用ModelHitPlanes的1mm默认厚度，完整矩形和裁剪三角棱柱使用同一规则；保留平面热区、控制所有者、遮挡裁剪、视觉及捕获流程。近手发现仍由ShellHandProximity基于真实掌心/食指尖以9.5cm范围独立驱动，该发现反馈不等于真实DirectPinch目标认证；薄碰撞调整后的近手确认、移动与终态仍需用户复验，不将“发现不变”写成“捏合已通过”。本修订纠正既有平面命中合同，不新增设备能力或改变已确认的操作语义。

本轮`:app:assembleDebug checkModuleBoundaries`、差异静态检查与244项TODO校验通过，Debug APK已保留数据`--no-launch`安装成功；原故障保持待验证。用户手动检查正文到四边/四角的鼠标过渡、边框移动/角缩放、底部及区域抓手，并在眼手模式检查靠近高亮与直接捏合仍可取得真实目标。未运行主机测试，未安排Agent动态测试、截图、输入注入或Android Release。

随后用户确认“现在显示效果正确了”，边缘鼠标浮离平面的显示问题已获用户复验确认；该确认不扩展为近手DirectPinch、全部拖缩或完整光学/设备Gate通过。用户新报告的底条悬停收起与细柄闪烁另见[底条分析](full-stage-control-input-coverage.md#2026-11-15-标题栏悬停收起与细柄闪烁)。
