# Full Stage鼠标球面拖动、投影遮挡与缩放预览

> 更新：2026-11-03；P6-039；SDK BOM6.1.9。用户要求静态修改后构建安装、交用户手动测试；本轮不启动应用或执行测试，Android Release不在范围。

## 用户反馈与静态依据

| 用户反馈 | 静态发现与当前修订 | 未证明项 |
|---|---|---|
| 第三方应用缩放时原画面区域全透明，灰色预览缺失；Linux原生应用通常正常 | 灰色模型原在正文后2mm且启用深度测试，存在被源内容深度状态遮住的路径；无pendingTarget的frameReady也直接关闭预览。现统一灰色层前移3mm、关闭深度测试/写入，并按缩放状态维护显隐，迟到/重复内容帧不能结束预览 | 未复现具体第三方应用，不称深度为唯一根因；实际灰底和结束恢复待用户手测 |
| 鼠标横拖时窗口不断变远、变小甚至消失，手势较好 | 原鼠标把移动投影到按下切平面，再累加到持续转向观察点的窗口中心；切平面不保持观察距离。现以绝对鼠标射线方向作固定半径球面拖动，显示惯性也约束到该球面；手势自由3D路径保留 | 实体鼠标与各视角操作手感未验 |
| 窗口拉远后尺寸变化大于Shared Space | 已静态调查固件的缩放模式、单位换算与世界矩阵路径，最终距离补偿公式未恢复。现以独立平方根曲线近似，保持原始生成基准，不重配应用buffer | 项目近似与真实Shared Space曲线差异待确认 |
| 聚焦后方A时，完全分离的前方B未羽化，透明圆常覆盖不足 | 原条件要求薄矩形相交，漏掉分离的视线遮挡；旧圆以等面积半径缩小，不能包住细长区。现对观察点、聚焦窗口孔径及其它窗口平面作等价二维截面裁剪，识别前方遮挡者；保守圆覆盖截面全部顶点 | 圆心/半径精细设计留后续讨论，当前不宣称原生逐像素复刻 |

没有按应用名称、标题或工具包分支；同一窗口呈现层处理所有来源。以上静态依据不能当作目标设备复验或性能测量。

## 正确的前后遮挡关系

观察点采用HMD位置，不能把Stage脚下世界原点当作眼睛位置。令高优先级窗口A位于自身局部z=0平面，眼睛为h，候选窗口B上的点为p。射线与A平面交点参数为t=h.z/(h.z−p.z)。交点落在A真实矩形内才有投影重叠；t>1表示B在眼睛与A之间，B是需要局部羽化的遮挡者；0<t<1表示A位于B前方，B可以按整窗面积规则处理。相交窗口会自动分成前/后区域，无需单独生成物理碰撞体。

ModelOcclusionProjection把射线约束写成B平面上的六个线性半平面，对B的单位矩形做二维裁剪。D=sign(h.z)×(h.z−p.z)，Nx=sign(h.z)×(h.z×p.x−h.x×p.z)，Ny同理；孔径边界为±Nx≤halfWidth×D、±Ny≤halfHeight×D，另约束D>0和前后深度符号。整个过程没有透视除法、3D锥体、网格或ECS碰撞资源，因此不会在接近平行时外推到无穷远。

每对窗口的关系和单来源面积由凸截面直接给出，细长重叠不会因32×18网格没有命中采样点而漏识别。只有多个普通前景来源的整窗面积并集仍用有界32×18栅格去重；关系与局部轮廓不依赖该栅格。沿用5Hz后台评估和主线程世界轴快照，不重置节流时钟，不积压任务。

关系记录明确区分occluder、occluded、affected及DIM_OCCLUDED/FEATHER_OCCLUDER类型，coverage的分母为affected的面积。前方B遮住聚焦A时，记录为occluder=B、occluded=A、affected=B；不会把效果投到A自己。窗口与Augment继承稳定family，组内排除保持。

当前优先级以[主体持久排序](full-stage-family-priority.md)为准：创建与明确激活提升family排序，悬停/移出不改变排序，正文和全部所属小组件消费同一共享遮罩。

## 当前轮廓羽化

单圆范围近似已弃用，当前采用整组轮廓GPU纹理、固定扩边及纵横模糊，正文和附属件完整透视采样，见[当前实现与参数](full-stage-contour-feather.md)。主体持久排序和前后截面关系保持，圆形核不等于一个包围圆。Linux仍复用内容FBO，不增加CPU像素读回；Host在真实离屏层DstOut并屏蔽系统额外羽化。

## 鼠标拖动与距离

ModelMouseOrbit保存按下时的观察半径、中心方向与抓取射线方向，以当前绝对鼠标射线的最小旋转更新中心方向；持续横拖不累加切平面的径向位移。ModelDragMotion的显示位置和目标投回同一球面，并去除径向惯性速度；保持移动响应与停止惯性的时钟结构。原无限平面只用于缩放，临时指针仍投到当前显示窗口的延展平面。

横拖半径保持，只有显式滚轮远近调整改变它；11m上限及0.45m鼠标滚轮下限保留。手势自由位置拖动没有换成鼠标球面路径，仍使用原3D输入目标。

## 距离尺寸补偿与固件证据边界

本轮对同一20261001 OTA的native库、SpatialSystemUI及framework做静态调查。REA/IDA接口虽可发现，但实际打开数据库返回上游session/连接错误，已关闭分析会话，没有重复失败导入或修改配置；后续用ELF、Capstone、DEX反汇编。仅在项目临时目录以固定erofs-utils v1.8.6 commit e625150a387e8a5eb2faae649d6454fbe597d404读取镜像，没有执行固件、设备或测试。

| 输入 | SHA-256 |
|---|---|
| libspatial-runtime.so | c14b48ee51b404231d5c2976ad19d0c8af1ea299a69f68904aac2e06e1612233 |
| libspatial.foundation.so | a31ed09e9f362a76c485e7dd66975545581d10f6ec9c65ff49b98056c1be3576 |
| libspatial.eal.fully.so | 18da55817dbdc482b1adcc2d3165ced4eaf61c8491abafdd164fe08226d06173 |
| SpatialSystemUI.apk | 5a74d1417cb0552c7f2e61bbf1da7eedf3a78660e356f247ebfc44065207de61 |

SystemUI DEX code_item0x2cbe34确认scaleType的0/默认为AUTOMATIC、1为DYNAMIC、2为FIXED；这不等于已经知道各模式的距离函数。foundation的GetPixelUnitDMMSizeInMeters位于0x1076678，当前28字节实现只返回两个全局double之比，未读取传入的float；eal.fully的ConvertMatrixUpdateSystem.GetUnscaleFactor位于0x39cd54c，只消费已有worldScale并作单位换算。runtime的0xbf3050/0xbf308c属于拖动输入增益，0xaebe74属于双手缩放；engine的DistanceScale导出属于hover效果，均不作为窗口距离补偿依据。

对eal.fully SceneEntity.SetWorldScale及runtime TransformManager.setWorldScale的可见直调用检查，也只闭合阴影/调试路径；SurfaceContainer世界缩放快照0xc9143c/0xc93240/0xc93f7c的生产者仍未知。最终距离→窗口尺寸公式、指数、默认距离与限幅尚未恢复，不能把下面的平方根称为PICO函数。

当前ModelDistanceScale采用项目近似s(d)=sqrt(clamp(d,0.45,8)/d0)，d0为窗口生成时的观察距离，保存在稳定Placement中，抓取不会重新设置基准。距离从d0变成4d0时，物理宽高乘2，角尺寸约为原来一半，保留远近变化并减轻纯透视的四分之一缩水。平方根只是本轮可替换的近似，后续恢复系统函数时可独立替换。

补偿仅写窗口组root的统一显示scale，不改Guest逻辑尺寸、buffer、解码器或Host测量尺寸；所有子组件、输入逆变换与遮挡快照使用同一最终世界变换。拖动及其惯性期间更新，缩放事务冻结；放定后不会因头显移动持续重设尺寸。原始参考距离和已应用scale随Placement保留，首页重新居前生成时重新建立参考。

## 静态交付与手动确认

Debug构建、模块边界、JNI导出检查及测试源码编译已通过；新增8项回归规格覆盖分离前后遮挡、无重叠、薄截面、交叉深度、鼠标大角度与重复输入、显示惯性半径及距离基准不累积，仅编译未执行。SpatialUI样式与文档检查为静态检查；没有启动应用、运行测试或性能采样。

用户手动确认范围为：第三方应用缩放全过程灰色预览与释放恢复；按住鼠标拖动柄持续横移时距离稳定；聚焦后方A时前方分离B出现覆盖重叠区的软羽化、同family不互遮；将窗口移远/移近时部分维持角尺寸且重复抓取不累积。圆心、半径精细观感与真实帧率不因本轮静态构建标通过。

最终Debug APK SHA-256为`2c6386cfbd3e02ece7d914058f2d2ccebc7cd8ed1f3022001850b4efcf44c596`。`./scripts/install-linux.sh --configuration Debug --no-launch`已确认保留数据安装成功；未启动或运行测试。构建采用assembleDebug、checkModuleBoundaries和compileDebugUnitTestKotlin；测试规格未执行，39项JNI导出匹配及样式0错误/0警告通过。
