# 命中、遮挡与羽化

[工程约定](../README.md) · [模块职责](../../../SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/immersive/AGENTS.md)

## 命中几何

ModelHitPlanes 统一管理实际 Stage 命中几何：按主体持久优先级及同组附属层序，从低优先级平面扣除投影覆盖区域；系统鼠标悬停平面与点击主体必须一致，不得点击后从 B 改派 A 或拦截 B 聚焦冒充原生命中。Host 原 Attachment 代理 enabled=false，业务/测量/记录保留且 panelVisibility 独立；实际命中实体只向自己的 ComposeView 运输事件，Linux 走原 sink，不调用 performClick 或创建全场输入盒。

部分命中区域沿原精确投影/凸差集裁剪，扇形三角化后以最长边高拆为两个直角三角形，复用 Scene 唯一凸三棱柱和成员私有碰撞叶池；拖动期间只更新正缩放/旋转/平移，不逐帧上传 MeshResource 或替换 StaticMesh。实际射线先命中自己的碰撞叶，输入层只将该叶归一到同一注册主体，不能跨窗口改派；主体失活/注销/Scene 关闭精确释放叶及共享资源。

标题条已固定挂载，其显隐随 Stage tick 更新 ECS 可见性/opacity 和真实命中，不进入 ModelWindowLayout 触发整组 Attachment 重组/布局。

命中平面直接采用 ModelHitPlanes 的完整成员/优先级/观察点/几何快照，不保留旧 family 显式失效、geometryRevision 或第二套碰撞缓存。部分区域以 Scene 共享凸三棱柱和成员私有实例池承接，动态仅更新实例变换；真实射线命中的叶只归一到自己的注册主体，所有输入入口都须经过 canonical。GPU 遮挡失效与碰撞快照独立，不以降低精度/频率或动态上传 Mesh 冒充优化。

公共鼠标射线的距离由 ModelHitPlanes 按实际交互面四角与厚度在 owner 坐标缓存覆盖，再按当前眼位查询，不再固定 16 米；远距离管理菜单下缘和穹幕上方成员必须同样可达。保留原 SDK 最近命中、层序/遮挡差集和捕获，不能通过永久置顶、扩大透明碰撞体或跨目标改派点击修复。

经用户明确允许，[容器控制栏](../../design/desktop/experience/navigation.md#32-窗口底栏与容器菜单操作入口)及[全局导航栏](../../design/desktop/experience/navigation.md#full-space-全局导航栏)在鼠标展开期间共用同一种辅助面，观察控件周围空白处的移动。辅助面避开其他输入面，不裁剪它们，不扩大按钮命中和整组停留区域。两个辅助面重叠时不互相挖空。栏收起、控制面不可用、切换输入来源或退出对应场景时撤销。该例外不适用于其他控件。

## 遮挡与输入

可见交互叶节点及其局部薄平面热区具有碰撞；窗口放定后不持续朝向头显。遮挡目标分为面积阈值触发整窗渐变透明与低优先级前方对象遮住高优先级主体时的整组局部羽化，窗口/附属组件复用稳定 family 关系并排除组内遮挡；原生依据及未闭合输入见[固件静态分析](../../research/graphics/full-stage-native-occlusion.md)。遮挡更新不得重建凸体、重复合成未变内容或通过清零计时绕过预算，未实现/未验不能标作原生 1:1。

Full 窗口大面积遮挡后的 occlusion.alpha 仅为视觉效果，不能乘入 ModelWindow.hitMask 清空全窗命中。露出区域保持正文/标题/附件/角标可点，重叠区沿原投影差集与优先级；desktopAlpha、边缘渐隐、模态/就绪/捕获及键盘独立策略保持，见[设计§8](../../design/desktop/shell/attachments.md#components)。

遮挡统一由 ModelOcclusionRegistry 注册稳定 key/family/parent 及 caster/receiver 能力；同 family 不生成关系，退役句柄不得删除同 key 新实例。

按显示帧合并几何/成员/主体优先级/观察点变更后的最新请求，变更后保留 30 显示帧更新窗口，后台用等价二维截面判定前后投影重叠，只有多来源整窗面积并集用 32×18 有界栅格，结果核对身份、版本和持久 priority；整窗 35%/30% 滞回、0.5 目标及 720ms 曲线，同一来源 family 共享 256×224 GPU 轮廓遮罩，按普通固件十二方向 4～28 纹素扩边、纵横原 43 点权重/21 半径模糊，弃用单圆及圆预算合并。羽化图像不作为命中遮罩，真实命中另按统一优先级做几何差集；Host 局部 DstOut 必须隔离在离屏层。

关系记录区分真正的 occluder/occluded 和效果 affected；高优先级后方窗被遮住时羽化整个低优先级前方主体，不以物理接触为门槛。每个接收成员按完整透视变换采样同一 caster 轮廓。柄/角标使用对应物理足迹的有界 GPU 栅格，碰撞 owner 稳定，hover 只改独立视觉；VISUAL_ONLY 退役碰撞但保留 TITLE 显示父实体。自由 frame 的已提交几何、控件自身 commit 及 BODY 新帧分别认证，失败目标只由新明确请求取代；迟到 handle 不点亮新端点。

灰色缩放预览前移且不深度测试，frameReady 不得提前隐藏 busy 预览。

## 羽化管线

局部羽化关系变化使用新旧遮罩连续渐变；几何变化不重启时间轴，第三关系中断仅一次 GPU 快照，旧纹理到动画完成才释放；Host 与 Linux 正文/附件/控制叶共用进度，普通动画不重跑轮廓模糊。

ModelContourRenderer 只有串行离屏 GPU 队列，源轮廓、扩边、V/H 模糊明确分 pass，三张 scratch 复用，已发布 HardwareBuffer 不可变且等待真实 SyncFence；不回读/CPU 上传像素、不重复模糊同 caster、不重合成 Guest。

Linux 经 v5 onFeatherContours 传共享 caster 代际、完整投影矩阵、新旧 GPU 引用、初始进度和精确目标身份，每侧超过三个来源才完整 GPU 聚合，onFeatherBlend 只更新进度，Host 离屏层 DstOut 后用独立 Stage 材质显示，移除 internal ignoreFeathering 适配器，不反射隐藏 Android 接口/直调固件 ABI。

系统真实 FOV、alpha 孔洞、AGSL/硬件导入和性能未验不得标 1:1，见[当前边界](../../research/graphics/full-stage-contour-feather.md)。接收者与过渡快照仅复用 ModelMaskShader 程序 owner，仍逐次全量绑定纹理/矩阵/uniform；缓存按实际接收者 prune 和关闭释放，不跳过评估或恢复旧独立 fence 线程。

相邻模糊权重仅在两纹素都有效时线性合并，边缘逐点补零，中心/±21 尾项和横向 pow 保持；扩边仍 NEAREST，仅模糊 LINEAR。中间模糊 G 因所有当前接收者只读 R 才省略，不能删除扩边深度搜索或移用于原生深度接口；FP16 舍入及设备收益未验不得标逐位一致。

ModelFeatherMask 持有去重来源图像租约，当前/旧态、在途快照及聚合 raster 分别配对 retain/close；等价新描述释放新租约而复用旧态，不让 Compose 结构相等策略保留已释放的旧对象。Native 只使用进程内单调资源代际，不以指针或日志作身份；生命周期/新旧过渡仍须用户手测。当前四 pass/fence 与整窗效果输出仍存在，不能称最终 Stage 材质已接入。

首次羽化准备复用既有 Stage tick，Scene 共享最多 16 个禁用碰撞备用叶，空闲帧每帧补 1 个；共享遮罩每次只做 1 个 GPU pass，与真实评估共用在途 Job，不能仅凭串行 executor 允许协程交错 scratch。Host 每原目标最多 3 次中性实际合成及 3 种常用程序，不创建新 Surface、不发业务首帧回调、不覆盖真实效果，GraphicsLayer 仍属 Main。暂停/捕获/拖动/惯性/缩放及羽化或标题条动画期间不追加准备，超容量继续真实按需处理，准备失败不得阻止显示/输入；未手测不能标首用性能通过。
