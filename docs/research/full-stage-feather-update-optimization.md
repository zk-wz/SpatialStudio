# Full Stage遮挡羽化更新优化

更新：2026-11-04；所属P6-039及P6-043/044/045/048。用户确认放大后的Host/Linux动画对照、内容动画和普通窗口移动均流畅，交叠羽化变化时明显卡顿；随后明确反馈本轮优化版全部羽化和遮挡效果消失。优化版未满足效果保持要求，已撤回，不能记为性能改善或功能通过。

## 当前有效实现

ModelContourMask、ModelOcclusion、ModelHitPlanes及ModelControlVisual四个文件恢复到优化前保存的源码快照，并逐字核对。此次恢复不覆盖其它窗口、环境或对照应用的改动。当前继续使用原串行GPU队列及fence等待、原shader绑定方式、原遮挡评估和命中网格路径；新增的shader/绑定缓存、布局/投影复用、矩形碰撞快路、控制叶绘制复用和独立fence等待线程均不在当前实现中。

恢复后的触发及效果沿用原主体优先级、组内排除、35%/30%整窗滞回、0.5目标、720ms过渡、256×224 FP16轮廓、十二方向扩边及43tap模糊。源码恢复只能证明实现与优化前一致，不能代替用户确认实际显示、命中或性能；原交叠更新卡顿仍未解决。

## 静态分析与未证明项

部分交叠变化同时触发主线程真实命中差集和碰撞资源替换、来源轮廓扩边/模糊、Linux接收遮罩投影、Host/控制叶最终合成。原receiver每次创建ModelMaskShader，每个轮廓多边形也重建RuntimeShader；GPU pass的完成回调在同一executor内等待fence，控制叶GPU绘制共用此队列。这些额外工作和等待路径存在，但没有本轮运行证据能量化各项占比或判定唯一瓶颈。

故障版同时修改缓存、评估跳过、GPU完成调度和命中资源表示，静态比对不能把“全部效果消失”归因于某一项；当前仅能确认该组合改动引入用户报告的回归。不得以投影/模糊源码未变或构建成功推断整体行为等价，不将未经验证的缓存和异步发布改动恢复到默认路径。

恢复版随后获用户反馈打开闪退；既有崩溃记录定位到环境预约清理在IO线程访问SDK Entity，当前已修正切换入口及事务的主线程契约并重新构建安装。此问题独立于四个已恢复的羽化文件，启动与羽化效果均待用户复验，见[线程修订](device-validation-phase6.md#full-stage切换清理线程导致闪退静态修订)。

## 后续实施顺序

先由用户手动确认恢复版重新出现整窗透明与局部羽化，且原高优先级窗口的显示和鼠标平面一致。确认前不继续叠加性能改造。随后每次仅实施一项可独立撤回的优化，优先减少shader创建及固定绘制对象分配；布局跳过、命中资源替换和GPU完成调度分别安排，不能与缓存改造同时交付。每批完成静态检查、Debug构建和保留数据--no-launch安装，再由用户手测；用户确认效果保持后才能评价卡顿变化。

保持触发、透明度、扩边、渐变及显示帧节奏，不通过降频、缩小范围、改变滚动物理或删除fence等待伪造性能收益。GPU pass串联、Linux输出资源复用、正文与效果分离、复杂斜边命中网格成本继续开放。实际物理碰撞更新不能用未证实的MeshResource原位替换冒充。

## 资料与交付

锁定Android API36及PICO Spatial SDK BOM6.1.9；官方[RuntimeShader](https://developer.android.com/reference/android/graphics/RuntimeShader)、[SyncFence](https://developer.android.com/reference/android/hardware/SyncFence)及同版[ShapeResource](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs.resource/-shape-resource/index.html)仅用于核对公开接口，不能证明本轮优化的运行正确性。

优化版失败、恢复版摘要与实际构建/安装记录见[交付记录](device-validation-phase6.md#full-stage遮挡羽化更新优化静态交付)。Agent不启动应用、Guest或窗口，不注入输入、截图、采集运行日志或执行测试，Release不在范围；待用户按原操作确认效果恢复，卡顿任务保持开放。
