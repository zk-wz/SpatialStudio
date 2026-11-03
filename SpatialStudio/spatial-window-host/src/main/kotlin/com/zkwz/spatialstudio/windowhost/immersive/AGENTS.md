# 沉浸工作区

- 管理Stage中的窗口几何、GPU呈现、输入捕获、拖动/下角缩放、附属面板及局部遮挡策略；窗口身份和Guest协议仍由既有窗口模型与LinuxSurfaceSink承担。
- 不启动第二个PRoot或Smithay，不创建PICO源窗口，不转发输入到LinuxContainerActivity；View位置保留原点后转换到identity owner，再执行完整平面逆变换。
- ModelHitPlanes统一管理实际Stage命中几何：按主体持久优先级及同组附属层序，从低优先级平面扣除投影覆盖区域；系统鼠标悬停平面与点击主体必须一致，不得点击后从B改派A或拦截B聚焦冒充原生命中。Host原Attachment代理enabled=false，业务/测量/记录保留且panelVisibility独立；实际命中实体只向自己的ComposeView运输事件，Linux走原sink，不调用performClick或创建全场输入盒。
- 可见交互叶节点及其局部薄平面热区具有碰撞；窗口放定后不持续朝向头显。遮挡目标分为面积阈值触发整窗渐变透明与低优先级前方对象遮住高优先级主体时的整组局部羽化，窗口/附属组件复用稳定family关系并排除组内遮挡；原生依据及未闭合输入见[固件静态分析](../../../../../../../../../../docs/research/full-stage-native-occlusion.md)。遮挡更新不得重建凸体、重复合成未变内容或通过清零计时绕过预算，未实现/未验不能标作原生1:1。
- 缩放逐显示帧只更新预览几何，正文渐隐后松手提交一次最终尺寸，真实内容帧确认后渐显；不得用时间经过、旧buffer拷贝或普通ACK代替最终内容commit。附属层统一保留退出生命周期、源面板坐标及稳定key，隐藏时不留透明大盒。
- 默认完成静态检查、Debug构建和安装，再交用户手动启动和测试；安装带--no-launch，不自动启动或执行动态测试，具体按根目录第4.1节。实体注视、命中、遮挡和生命周期由用户手测，未验不标通过。

- 位置拖动的输入目标与显示位姿分离，移动中保持55ms逐帧lerp/slerp，指针停止或松手后单调追完剩余目标差距，不使用跨目标后回拉的弹簧；缩放不另加轨迹平滑。鼠标位置拖动以绝对射线按固定半径作球面旋转，显示惯性保持半径；只有缩放保存按下平面作无限平面求交，临时可视指针无碰撞，退出手势恢复系统指针，不创建跨窗或全场透明命中盒；角标可使用仅包裹本按钮的1mm薄平面。
- Host正文AttachmentPanel保持稳定key并用自适应尺寸，Compose声明最终内容尺寸；构造size只在SDK首次创建生效，最大2048dp。Host在GraphicsLayer记录原始正文，在最终硬件Canvas离屏层统一施加DstOut及整体alpha后提交到SurfaceRenderTexture，以独立Stage VideoMaterial显示，SDK原附件负责尺寸/布局及真实组件内容，输入由实际Stage命中实体交给所属UI；不依赖代理opacity或系统ignoreFeathering旗标修深度。帧确认关联彩色GPU Surface的真实frame-commit和正文draw尺寸/revision/ticket，不能用空Stage ViewRoot帧代替。正文不按尺寸更换Attachment key或重建业务组合。

- Host逻辑geometry与栅格contentGeometry分开；按实际Stage像素预算等比收敛栅格，保留精确物理宽高，正文/附属面板同步LocalDensity，输入、Popup与SDK挂载消费对应像素变换。缩放不重建业务正文或播放器解码buffer；GPU读回仅供显式Debug截图，不作为呈现路径。

- 遮挡统一由ModelOcclusionRegistry注册稳定key/family/parent及caster/receiver能力；同family不生成关系，退役句柄不得删除同key新实例。按显示帧合并几何/成员/主体优先级/观察点变更后的最新请求，变更后保留30显示帧更新窗口，后台用等价二维截面判定前后投影重叠，只有多来源整窗面积并集用32×18有界栅格，结果核对身份、版本和持久priority；整窗35%/30%滞回、0.5目标及720ms曲线，同一来源family共享256×224 GPU轮廓遮罩，按普通固件十二方向4～28纹素扩边、纵横43tap/21半径模糊，弃用单圆及圆预算合并。羽化图像不作为命中遮罩，真实命中另按统一优先级做几何差集；Host局部DstOut必须隔离在离屏层。
- 拖动目标及惯性位置上限8m；移动柄按住时滚轮可调整距离，正文滚动不接管。首页与未保存位置的新窗沿有效HMD水平朝向、眼睛高度前方2.2m生成并朝向用户，有效位姿前不挂载首页附件，去掉固定Stage左偏位置；放定后不跟头移动。

- 关系记录区分真正的occluder/occluded和效果affected，高优先级后方窗被遮住时羽化整个低优先级前方主体，不以物理接触为门槛。每个接收成员用完整透视变换采样同一caster轮廓；排序只比较主体，创建/明确激活提升，悬停及失焦不清除；拖动柄/角标用64×64 GPU视觉叶采样同一轮廓场，原碰撞owner和hover变换保留。灰色缩放预览前移且不深度测试，frameReady不得提前隐藏busy预览。
- 距离尺寸补偿使用独立root统一scale及固定生成基准，当前平方根曲线为项目近似，不能声称固件公式。缩放事务冻结补偿，buffer/Host测量尺寸不随距离重建；Placement保存基准与已应用scale。

- 手势径向用独立ModelHandOrbit消费InputDevicePose与HMD的半径差，按固件恢复的(1+4r)与双指数速度增益控制距离；不把dragAmount再当原始径向重复放大，鼠标保持固定半径。公式与默认常量、整组近似和待验证项见[当前依据](../../../../../../../../../../docs/research/full-stage-family-priority.md)。

- ModelContourRenderer只有串行离屏GPU队列，源轮廓、扩边、V/H模糊明确分pass，三张scratch复用，已发布HardwareBuffer不可变且等待真实SyncFence；不回读/CPU上传像素、不重复模糊同caster、不重合成Guest。Linux经v4 onFeatherTransition传新旧GPU引用、初始进度和精确目标身份，onFeatherBlend只更新进度，Host离屏层DstOut后用独立Stage材质显示，移除internal ignoreFeathering适配器，不反射隐藏Android接口/直调固件ABI。系统真实FOV、alpha孔洞、AGSL/硬件导入和性能未验不得标1:1，见[当前边界](../../../../../../../../../../docs/research/full-stage-contour-feather.md)。

- ModelHostRaster的可见实体直接归Stage owner，逐帧同步SDK附件完整位姿，最高可见family统一关闭材质depthTest；SDK附件保留测量/业务且不重复绘制彩色UI，代理命中停用，实际Stage碰撞决定目标；Video显示叶用公开SortAsUIElementComponent按同组基准距离和子层偏置排序。记录在主线程，提交在串行工作队列，每面板仅一项执行/一项最新待帧，尺寸旧目标延后两显示帧释放，GPU帧确认必须关联目标实例/revision/ticket；开销、输入与像素未验不能标通过，见[当前修订](../../../../../../../../../../docs/research/full-stage-eight-frame-host.md)。

- HardwareRenderer的当前root不能在其自身commit后清空，后继root提交后只清理旧root，异常不得discard仍被持有的节点；销毁renderer后释放保留根。TextureView等GPU内容生产者用LocalModelHostFrameRequest使外围绘制失效，不按固定频率轮询、不CPU读回；最新公共路径及固定SDK输入适配器边界见[当前修订](../../../../../../../../../../docs/research/full-stage-priority-input-host.md)。

- Host输入只使用原生返回的实体UUID，不再读取窗口优先级选另一个目标；窗口/面板退役及暂停取消捕获。禁用SDK代理不等于卸载UI，独立栅格显隐不得再依赖代理enabled；RenderThread记录与原生命中缓存实际行为保持待用户手测。

- 命中几何在姿态/成员/优先级/观察点变更时更新，复用未变box/mesh，旧资源两显示帧退役；不做CPU像素遮罩或读回。部分区域static mesh处理存在主线程成本，未经真机证据不得声称与系统同开销，见[实际命中修订](../../../../../../../../../../docs/research/full-stage-native-hit-plane.md)。

- Full导航按SDK原生TopFront/TopCenter/-88dp定位，固定最大画布内裁剪和alpha展开；选中项采用fillPrimary/labelPrimaryLight，不能由父正文固定深色覆盖前景。原空间RenderNode的hover不会自动进入独立栅格，实际命中叶只向自己的UI发布局部鼠标位置，区域派生状态驱动可录制高亮，退出和隐藏清理。
