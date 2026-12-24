# Full Stage鼠标球面拖动、投影遮挡与缩放预览

[空间布局与窗口](README.md)

> 更新：2026-11-04；P6-039；SDK BOM6.1.9。用户要求静态修改后构建安装、交用户手动测试；本轮不启动应用或执行测试，Android Release不在范围。

## 用户反馈与静态依据

| 用户反馈 | 静态发现与当前修订 | 未证明项 |
|---|---|---|
| 第三方应用缩放时原画面区域全透明，灰色预览缺失；Linux原生应用通常正常 | 灰色模型原在正文后2mm且启用深度测试，存在被源内容深度状态遮住的路径；无pendingTarget的frameReady也直接关闭预览。现统一灰色层前移3mm、关闭深度测试/写入，并按缩放状态维护显隐，迟到/重复内容帧不能结束预览 | 未复现具体第三方应用，不称深度为唯一根因；实际灰底和结束恢复待用户手测 |
| 鼠标横拖时窗口不断变远、变小甚至消失，手势较好 | 原鼠标把移动投影到按下切平面，再累加到持续转向观察点的窗口中心；切平面不保持观察距离。当前改为真实绝对Move单流及WorldSpace抓点消费者，去掉额外55ms和固定中心半径，见[鼠标依据](../input/full-stage-mouse-native-motion.md) | 实体鼠标与各视角操作手感未验 |
| 窗口拉远后尺寸变化大于Shared Space | 已恢复WorldSpace普通平面窗口的动态缩放曲线及AUTOMATIC模式解析，ModelDistanceScale改用同一仿射距离关系，以初始尺寸归一，不重配应用buffer | 运行时配置、实际远近观感及尺寸/命中一致性待用户手测 |
| 聚焦后方A时，完全分离的前方B未羽化，透明圆常覆盖不足 | 原条件要求薄矩形相交，漏掉分离的视线遮挡；旧圆以等面积半径缩小，不能包住细长区。现对观察点、聚焦窗口孔径及其它窗口平面作等价二维截面裁剪，识别前方遮挡者；保守圆覆盖截面全部顶点 | 圆心/半径精细设计留后续讨论，当前不宣称原生逐像素复刻 |

没有按应用名称、标题或工具包分支；同一窗口呈现层处理所有来源。以上静态依据不能当作目标设备复验或性能测量。

## 正确的前后遮挡关系

观察点采用HMD位置，不能把Stage脚下世界原点当作眼睛位置。令高优先级窗口A位于自身局部z=0平面，眼睛为h，候选窗口B上的点为p。射线与A平面交点参数为t=h.z/(h.z−p.z)。交点落在A真实矩形内才有投影重叠；t>1表示B在眼睛与A之间，B是需要局部羽化的遮挡者；0<t<1表示A位于B前方，B可以按整窗面积规则处理。相交窗口会自动分成前/后区域，无需单独生成物理碰撞体。

ModelOcclusionProjection把射线约束写成B平面上的六个线性半平面，对B的单位矩形做二维裁剪。D=sign(h.z)×(h.z−p.z)，Nx=sign(h.z)×(h.z×p.x−h.x×p.z)，Ny同理；孔径边界为±Nx≤halfWidth×D、±Ny≤halfHeight×D，另约束D>0和前后深度符号。整个过程没有透视除法、3D锥体、网格或ECS碰撞资源，因此不会在接近平行时外推到无穷远。

每对窗口的关系和单来源面积由凸截面直接给出，细长重叠不会因32×18网格没有命中采样点而漏识别。只有多个普通前景来源的整窗面积并集仍用有界32×18栅格去重；关系与局部轮廓不依赖该栅格。沿用5Hz后台评估和主线程世界轴快照，不重置节流时钟，不积压任务。

关系记录明确区分occluder、occluded、affected及DIM_OCCLUDED/FEATHER_OCCLUDER类型，coverage的分母为affected的面积。前方B遮住聚焦A时，记录为occluder=B、occluded=A、affected=B；不会把效果投到A自己。窗口与Augment继承稳定family，组内排除保持。

当前优先级以[主体持久排序](full-stage-family-priority.md)为准：创建与明确激活提升family排序，悬停/移出不改变排序，正文和全部所属小组件消费同一共享遮罩。

## 当前轮廓羽化

单圆范围近似已弃用，当前采用整组轮廓GPU纹理、固定扩边及纵横模糊，正文和附属件完整透视采样，见[当前实现与参数](../graphics/full-stage-contour-feather.md)。主体持久排序和前后截面关系保持，圆形核不等于一个包围圆。Linux仍复用内容FBO，不增加CPU像素读回；Host在真实离屏层DstOut并屏蔽系统额外羽化。

## 鼠标拖动与距离

鼠标现按[固件底柄专项](../input/full-stage-mouse-native-motion.md)按显示帧消费最新Move绝对点，保持PLANAR抓取锚点及原生事件跟随，松手独立积分速度，不再锁中心半径或补55ms显示差距。15m上限与.45m下限保持，滚轮是显式产品距离调整；缩放继续用按下延展平面。

## 距离尺寸补偿与固件证据边界

用户报告窗口拖远后比Shared Space小很多。静态审阅确认手势、释放惯性及鼠标滚轮均已调用applyDistanceScale，Linux/控件/命中继承root统一倍率，Host独立栅格也同步完整世界scale；没有找到远拖漏调用。原平方根在2.2→8m时只使物理宽高乘约1.907，宽度/距离约剩52.4%，与用户所述明显缩水相符；这说明曲线机制不足，不宣称已动态证明唯一根因。

本轮以REA 6.8.0的IDA/Hex-Rays后端和原ARM64指令交叉核对用户指定20261001 OTA中的WorldSpace。`system.img!/system/priv-app/WorldSpace/WorldSpace.apk` SHA-256为`c722d1dd6b6443865a5ae28fa3efaf3f124ec8264536a8a1b69a59deb93dd8fa`；APK内`lib/arm64-v8a/libworldspace.so`为`b2fb7a7eef0ce947d382d9a9b05b5c1049f48ce6e0ffd87e859eb94c27953bda`。只静态读取，不执行固件或设备测试；REA证据来自自动分析完成的数据库，不证明运行时属性值或目标帧率。

| 原生入口 | 地址 | 已观察行为 | REA Evidence |
|---|---|---|---|
| `ContainerInfo::tryResetToDefault` | `0x27100c` | 普通平面AUTOMATIC解析为DynamicScale | `ev_43eb51c26c34e659fa0a0bf4685b4931c57a804a5014b403d3a897f8fcb3ff56` |
| `WindowContainerRoot::getCurDistance` | `0x31b2f4` | 普通平面使用root中心到头部位置的欧氏距离 | `ev_8cd03086dd84679660b571f118e221eef694b2ba95e9e8a5f13125eb6aa2a8b6` |
| `WindowContainerRoot::calculateDynamicScale` | `0x31b19c` | 距离下限.5m，仿射计算后除配置系数 | `ev_9c3d5a3e12ee6cf965f40d408704ec40c74ae623ed863f27a4934f7b02265aae` |
| `WindowContainerRoot::updateDynamicScale` | `0x31b0a0` | 计算统一XYZ倍率，动态模式和总开关允许才写节点 | `ev_c3804eadfe32274576c7a7d47f8d94e17cec29928ae4bf1c2cb52ffacb7a391d` |
| `WindowContainer::tryUpdateDynamicScale` | `0x30d58c` | 委托上述root更新 | `ev_a124171f8510db9321908a9ccf15e165adc9272ea16970c531706ccb9805a820` |

`WSContainerUtils.assignContainerInfo`的DEX code_item `0x199da8`在`0x19a05c/0x19a068`读取framework的scaleType并写native mScaleMode，`0x19a240`在返回前调用tryResetToDefault。后者将-1/0解析为默认模式：style=2为体积/FixedScale=2，其它普通平面为DynamicScale=1。JNI枚举getter `0x3dd3bc/0x3dd3c4/0x3dd3cc`分别返回AUTOMATIC=0、Dynamic=1、Fixed=2。因此该公式有普通平面默认创建路径，不是仅凭函数名推断。

恢复的绝对倍率为`S(d) = (0.8 × max(d, 0.5) + 0.1) / C`，d单位为米，C来自`space.windowcontainer.adsr.coefficient`，静态全局默认值约.839；C不为正时返回1。原指令`0x31b228–0x31b25c`明确为.5下限、.8乘法、double常量.1及除法，没有平方根或幂律。该属性可覆盖，系统全局动态缩放开关及显式Fixed模式也会影响是否应用；本轮没有读取或改变设备实际开关/属性。

产品以已有窗口的生成基准d0归一：`factor(d) = (0.8 × max(d, 0.5) + 0.1) / (0.8 × max(d0, 0.5) + 0.1)`；同一正系数C在比例中相消。这样保留现有初始物理尺寸和用户手动缩放，只替换距离变化的关系，不把系统绝对单位基准冒称已在Stage逐像素校准。距离仍受产品15m上限约束，参考距离与当前距离使用同样边界；.45～.5m采用原生.5m平台段，位置下限仍为.45m。

| 距离 | 相对2.2m的物理宽高倍率 | 相对2.2m的宽度/距离 |
|---|---:|---:|
| 2.2m | 1.000 | 100% |
| 4m | 1.774 | 97.6% |
| 8m | 3.495 | 96.1% |
| 15m | 6.505 | 95.4% |

宽度/距离是视角大小的近似指标，精确角度还取决于窗口原尺寸和透视。仿射中的.1截距保留少量远近变化；这不是完全恒定角尺寸，也不是实测头显曲线。

ModelDistanceScale保持固定生成基准，重复抓取不重设d0，不把倍率累乘。补偿仅写整个窗口组root的统一显示scale，不改变Guest逻辑尺寸、buffer、解码器或Host测量尺寸；正文、控件、输入逆变换、Host世界三轴及遮挡快照使用同一变换。手势、松手惯性和鼠标滚轮共用该曲线；缩放事务继续冻结，用户resize改变基础geometry，Placement保留基准距离与已应用倍率，放定后不因头部移动持续调整尺寸。

SDK仍为BOM6.1.9，本轮联网核对[官方中文6.1语料](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)及[WindowContainer尺寸说明](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_调整-windowcontainer-的尺寸与材质背景.md)：公开resize接口调整px内容尺寸，不能代替这里的物理倍率。当前实现复用既有公开TransformComponent，无新增隐藏ABI、反射入口或SDK版本变更。

距离曲线、普通平面默认模式及写节点入口已静态回答；[默认生成位置与大小](full-stage-initial-placement.md)补齐基础像素换算和S(1.75)的产品入口，设备当前C/总开关、绝对头显标定、真实视角/画质和性能仍未证明。原始DMM换算、输入径向增益、双手缩放及hover DistanceScale不再作为本函数的替代依据。

## 静态交付与手动确认

最终Debug的assembleDebug、checkModuleBoundaries和spatial-window-host的compileDebugUnitTestKotlin通过；更新固定基准/视角保留规格，补.5m平台段规格，只编译未执行。TODO及diff静态检查通过。APK SHA-256为`96a352848be4c29833182143f3b5e36711023d8d558061e968c99cd5d4ef5e43`，已通过`./scripts/install-linux.sh --configuration Debug --no-launch`保留数据仅安装，使用已有三份已校验Debug静态资源缓存及目标环境261103清单；没有启动应用、运行Guest、开窗、截图或执行主机/设备测试，Android Release不在范围。

交用户手动比较近、中、远位置的窗口尺寸，远推后再拉回应回到原尺度；重复抓取不累积放大，用户手动缩放后再推拉保留其基础尺寸。Linux正文、Host正文及附属控件的可见尺寸与命中/遮挡应同步，鼠标滚轮与松手惯性沿用同一补偿；15m上限及.45～.5m平台段继续有效。实际视角、最终画质、运行配置和性能待用户确认，原问题尚未复验通过。

